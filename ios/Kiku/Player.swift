import AVFoundation
import MediaPlayer
import Observation
import UIKit

enum RepeatMode {
    case off, all, one
}

private enum PlayerProblem: Error {
    case noAudioOutput
}

/// Plays the queue through AVAudioEngine, which is what makes the equalizer, the boost and the visualizers possible.
/// Keeps going with the screen off, with lock-screen and headphone controls.
@Observable final class Player {
    static let shared = Player()

    private(set) var current: Song?
    private(set) var isPlaying = false
    private(set) var shuffle = false
    private(set) var repeatMode = RepeatMode.off
    private(set) var duration: Double = 0
    /// True while there's anything for the visualizers to draw, including a moment after pausing so they can settle.
    private(set) var visualsAwake = false

    @ObservationIgnored private var queue = [Song]()
    @ObservationIgnored private var order = [Int]()
    @ObservationIgnored private var orderIndex = 0
    @ObservationIgnored private var failures = 0

    private let engine = AVAudioEngine()
    private let node = AVAudioPlayerNode()
    private let input = AVAudioMixerNode() // converts any file's format to the fixed one the effects run in
    private let eq = AVAudioUnitEQ(numberOfBands: Eq.bandsHz.count)
    private let limiter = AVAudioUnitEffect(audioComponentDescription: AudioComponentDescription(
        componentType: kAudioUnitType_Effect,
        componentSubType: kAudioUnitSubType_PeakLimiter,
        componentManufacturer: kAudioUnitManufacturer_Apple,
        componentFlags: 0,
        componentFlagsMask: 0
    ))
    @ObservationIgnored private var graphBuilt = false
    @ObservationIgnored private var nodeConnected = false
    @ObservationIgnored private var needsReschedule = false
    @ObservationIgnored private var file: AVAudioFile?
    @ObservationIgnored private var startFrame: AVAudioFramePosition = 0
    @ObservationIgnored private var idlePosition: Double = 0
    @ObservationIgnored private var generation = 0 // stale "finished" callbacks from stopped segments are ignored
    @ObservationIgnored private var sleepWork: DispatchWorkItem?

    private init() {
        for (band, hz) in Eq.bandsHz.enumerated() {
            let filter = eq.bands[band]
            filter.filterType = .parametric
            filter.frequency = hz
            filter.bandwidth = 1.5
            filter.bypass = false
        }
        applySound()
        observeSystem()
        setUpRemoteControls()
    }

    // MARK: Position

    var position: Double {
        guard isPlaying, let file, let rendered = node.lastRenderTime, let time = node.playerTime(forNodeTime: rendered) else {
            return idlePosition
        }
        let frames = Double(startFrame) + max(0, Double(time.sampleTime))
        return min(duration, frames / file.processingFormat.sampleRate)
    }

    // MARK: Controls

    func play(_ songs: [Song], start: Int = 0, shuffled: Bool = false) {
        guard !songs.isEmpty else { return }
        queue = songs
        shuffle = shuffled
        let first = shuffled ? Int.random(in: 0..<songs.count) : min(max(start, 0), songs.count - 1)
        rebuildOrder(startingWith: first)
        failures = 0
        load(queue[order[0]], autoplay: true)
    }

    func togglePlay() {
        if isPlaying { pause() } else { resume() }
    }

    func pause() {
        idlePosition = position
        node.pause()
        engine.pause()
        setPlaying(false)
    }

    func resume() {
        guard let current else { return }
        guard let file else { return load(current, from: idlePosition, autoplay: true) }
        do {
            try AVAudioSession.sharedInstance().setActive(true)
            if needsReschedule {
                startFrame = frame(idlePosition, in: file)
                reschedule()
                needsReschedule = false
            }
            if !engine.isRunning { try engine.start() }
            node.play()
            setPlaying(true)
        } catch {
            couldntPlay()
        }
    }

    func seek(to seconds: Double) {
        guard let file else { return }
        startFrame = frame(seconds, in: file)
        idlePosition = seconds
        reschedule()
        if isPlaying { node.play() }
        publishNowPlaying()
    }

    func next() {
        guard !order.isEmpty else { return }
        failures = 0
        if orderIndex + 1 < order.count {
            orderIndex += 1
        } else {
            orderIndex = 0 // the skip button always goes somewhere
        }
        load(queue[order[orderIndex]], autoplay: isPlaying || order.count > 1)
    }

    func previous() {
        if position > 3 { return seek(to: 0) }
        guard !order.isEmpty else { return }
        failures = 0
        orderIndex = orderIndex > 0 ? orderIndex - 1 : order.count - 1
        load(queue[order[orderIndex]], autoplay: isPlaying)
    }

    func toggleShuffle() {
        shuffle.toggle()
        let playing = order.isEmpty ? 0 : order[orderIndex]
        rebuildOrder(startingWith: playing)
    }

    func cycleRepeat() {
        switch repeatMode {
        case .off: repeatMode = .all
        case .all: repeatMode = .one
        case .one: repeatMode = .off
        }
    }

    private func rebuildOrder(startingWith first: Int) {
        if shuffle {
            order = [first] + queue.indices.filter { $0 != first }.shuffled()
            orderIndex = 0
        } else {
            order = Array(queue.indices)
            orderIndex = first
        }
    }

    // MARK: Library changes

    /// Keeps the queue and the lock screen up to date when a song is renamed, without interrupting the music.
    func sync(with songs: [Song]) {
        let byID = Dictionary(songs.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        queue = queue.map { byID[$0.id] ?? $0 }
        if let id = current?.id, let updated = byID[id], updated != current {
            current = updated
            publishNowPlaying()
        }
    }

    /// A deleted song leaves the queue, and if it was the one playing, the next one takes over.
    func remove(_ song: Song) {
        let wasCurrent = current?.id == song.id
        let playingID = current?.id
        let wasPlaying = isPlaying
        queue.removeAll { $0.id == song.id }
        guard !queue.isEmpty else { return stop() }
        let anchor = queue.firstIndex { $0.id == playingID } ?? min(order.isEmpty ? 0 : order[orderIndex], queue.count - 1)
        rebuildOrder(startingWith: anchor)
        if wasCurrent { load(queue[order[orderIndex]], autoplay: wasPlaying) }
    }

    private func stop() {
        generation += 1
        node.stop()
        if engine.isRunning { engine.pause() }
        file = nil
        current = nil
        order = []
        idlePosition = 0
        setPlaying(false)
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
    }

    // MARK: Loading and scheduling

    private func buildGraph() throws {
        if graphBuilt { return }
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(.playback, mode: .default)
        try session.setActive(true)
        // Touching a format with no output device behind it would crash the app rather than throw.
        let hardware = engine.outputNode.outputFormat(forBus: 0)
        guard hardware.sampleRate > 0, hardware.channelCount > 0,
              let stereo = AVAudioFormat(standardFormatWithSampleRate: hardware.sampleRate, channels: 2) else {
            throw PlayerProblem.noAudioOutput
        }
        engine.attach(node)
        engine.attach(input)
        engine.attach(eq)
        engine.attach(limiter)
        engine.connect(input, to: eq, format: stereo)
        engine.connect(eq, to: limiter, format: stereo)
        engine.connect(limiter, to: engine.mainMixerNode, format: stereo)
        engine.mainMixerNode.installTap(onBus: 0, bufferSize: 2048, format: nil) { buffer, _ in
            Spectrum.shared.consume(buffer)
        }
        graphBuilt = true
    }

    private func load(_ song: Song, from seconds: Double = 0, autoplay: Bool) {
        generation += 1
        current = song
        idlePosition = seconds
        duration = Double(song.durationMs) / 1000
        do {
            try buildGraph()
            let opened = try AVAudioFile(forReading: song.url)
            node.stop()
            if nodeConnected { engine.disconnectNodeOutput(node) }
            engine.connect(node, to: input, format: opened.processingFormat)
            nodeConnected = true
            file = opened
            duration = Double(opened.length) / opened.processingFormat.sampleRate
            startFrame = frame(seconds, in: opened)
            schedule()
            needsReschedule = false
            if !engine.isRunning {
                engine.prepare()
                try engine.start()
            }
            if autoplay {
                node.play()
                failures = 0
                setPlaying(true)
            } else {
                engine.pause()
                setPlaying(false)
            }
        } catch {
            couldntPlay()
        }
    }

    /// A corrupt or unsupported file shouldn't freeze the player: move on, but give up if nothing in the queue plays.
    private func couldntPlay() {
        AppUI.shared.say("Couldn't play this song")
        file = nil
        setPlaying(false)
        failures += 1
        if failures < queue.count && orderIndex + 1 < order.count {
            orderIndex += 1
            load(queue[order[orderIndex]], autoplay: true)
        }
    }

    private func frame(_ seconds: Double, in file: AVAudioFile) -> AVAudioFramePosition {
        let wanted = AVAudioFramePosition(max(seconds, 0) * file.processingFormat.sampleRate)
        return min(wanted, max(file.length - 1, 0))
    }

    private func reschedule() {
        generation += 1
        node.stop()
        schedule()
    }

    private func schedule() {
        guard let file else { return }
        let frames = file.length - startFrame
        guard frames > 0 else { return }
        let token = generation
        node.scheduleSegment(
            file, startingFrame: startFrame, frameCount: AVAudioFrameCount(frames), at: nil,
            completionCallbackType: .dataPlayedBack
        ) { [weak self] _ in
            DispatchQueue.main.async {
                guard let self, self.generation == token else { return }
                self.finishedTrack()
            }
        }
    }

    private func finishedTrack() {
        if repeatMode == .one, let current { return load(current, autoplay: true) }
        if orderIndex + 1 < order.count {
            orderIndex += 1
            load(queue[order[orderIndex]], autoplay: true)
        } else if repeatMode == .all, !order.isEmpty {
            orderIndex = 0
            load(queue[order[0]], autoplay: true)
        } else {
            // The end of the queue: stay on the last song, back at its start.
            idlePosition = 0
            startFrame = 0
            reschedule()
            engine.pause()
            setPlaying(false)
        }
    }

    private func setPlaying(_ playing: Bool) {
        isPlaying = playing
        sleepWork?.cancel()
        if playing {
            visualsAwake = true
        } else {
            let work = DispatchWorkItem { [weak self] in self?.visualsAwake = false }
            sleepWork = work
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.5, execute: work)
        }
        publishNowPlaying()
    }

    // MARK: Sound

    /// Volume past the system maximum is amplified here; the limiter after it stops the peaks clipping harshly.
    func applySound() {
        for (band, level) in Eq.shared.levels.enumerated() { eq.bands[band].gain = level }
        eq.globalGain = 20 * log10(Float(Loudness.shared.percent) / 100)
    }

    // MARK: The system

    private func observeSystem() {
        let center = NotificationCenter.default
        center.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] note in
            guard let self, let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
                  let type = AVAudioSession.InterruptionType(rawValue: raw) else { return }
            if type == .began {
                self.idlePosition = self.position
                self.needsReschedule = true
                self.setPlaying(false)
            } else if let options = note.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt,
                      AVAudioSession.InterruptionOptions(rawValue: options).contains(.shouldResume) {
                self.resume()
            }
        }
        // Pulling out headphones pauses, instead of suddenly playing out loud.
        center.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] note in
            guard let raw = note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt,
                  AVAudioSession.RouteChangeReason(rawValue: raw) == .oldDeviceUnavailable,
                  self?.isPlaying == true else { return }
            self?.pause()
        }
        // Switching outputs stops the engine; carry on from the same spot.
        center.addObserver(forName: .AVAudioEngineConfigurationChange, object: engine, queue: .main) { [weak self] _ in
            guard let self, let file = self.file else { return }
            let wasPlaying = self.isPlaying
            self.idlePosition = self.position
            self.startFrame = self.frame(self.idlePosition, in: file)
            self.reschedule()
            guard wasPlaying else {
                self.needsReschedule = false
                return
            }
            do {
                try self.engine.start()
                self.node.play()
            } catch {
                self.couldntPlay()
            }
        }
    }

    private func setUpRemoteControls() {
        let center = MPRemoteCommandCenter.shared()
        center.playCommand.addTarget { [weak self] _ in
            self?.resume()
            return .success
        }
        center.pauseCommand.addTarget { [weak self] _ in
            self?.pause()
            return .success
        }
        center.togglePlayPauseCommand.addTarget { [weak self] _ in
            self?.togglePlay()
            return .success
        }
        center.nextTrackCommand.addTarget { [weak self] _ in
            self?.next()
            return .success
        }
        center.previousTrackCommand.addTarget { [weak self] _ in
            self?.previous()
            return .success
        }
        center.changePlaybackPositionCommand.addTarget { [weak self] event in
            guard let event = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            self?.seek(to: event.positionTime)
            return .success
        }
    }

    private func publishNowPlaying() {
        guard let song = current else { return }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: song.title,
            MPMediaItemPropertyArtist: song.artist,
            MPMediaItemPropertyAlbumTitle: song.album,
            MPMediaItemPropertyPlaybackDuration: duration,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: position,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying ? 1.0 : 0.0,
        ]
        if let image = ArtStore.shared.cached(song, size: 1024)?.image {
            info[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize: image.size) { _ in image }
        } else {
            Task { @MainActor [weak self] in
                if await ArtStore.shared.load(song, size: 1024) != nil, self?.current?.id == song.id { self?.publishNowPlaying() }
            }
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }
}

// MARK: - Equalizer and boost

/// Unlike the boost, the equalizer stays how you left it.
@Observable final class Eq {
    static let shared = Eq()
    static let bandsHz: [Float] = [60, 230, 910, 3600, 14000]
    static let minLevel: Float = -15
    static let maxLevel: Float = 15
    /// Presets for the sound itself, the same as Kiku's on Windows; the genre ones were taken out.
    static let presets: [(name: String, levels: [Float])] = [
        ("Flat", [0, 0, 0, 0, 0]),
        ("Normal", [3, 0, 0, 0, 3]),
        ("Bass Booster", [5, 3, 0.5, 0, 0]),
        ("Bass Reducer", [-5, -3, -0.5, 0, 0]),
        ("Treble Booster", [0, 0, 0.5, 3, 5]),
        ("Treble Reducer", [0, 0, -0.5, -3, -5]),
        ("Vocal Booster", [-2, 0, 3.5, 2.5, -1]),
        ("Spoken Word", [-2, 0.5, 4, 4.5, 1]),
        ("Loudness", [5, 0, -1, -3, 3]),
        ("Late Night", [3, 1, -1, 1.5, 2]),
        ("Small Speakers", [5, 2.5, 0.5, -2, -4]),
    ]

    private(set) var levels: [Float]
    private(set) var activePreset: Int?

    private init() {
        let saved = UserDefaults.standard.array(forKey: "eq") as? [Float]
        levels = saved?.count == Eq.bandsHz.count ? saved! : [Float](repeating: 0, count: Eq.bandsHz.count)
    }

    func setBand(_ band: Int, level: Float) {
        levels[band] = min(max(level, Eq.minLevel), Eq.maxLevel)
        activePreset = nil
        Player.shared.applySound()
    }

    func usePreset(_ index: Int) {
        levels = Eq.presets[index].levels
        activePreset = index
        Player.shared.applySound()
        save()
    }

    func save() {
        UserDefaults.standard.set(levels, forKey: "eq")
    }
}

/// Deliberately not saved: starting each session at 100% means a forgotten boost can't blast a new pair of headphones.
@Observable final class Loudness {
    static let shared = Loudness()
    static let maxPercent = 300
    private(set) var percent = 100

    private init() {}

    func set(_ value: Int) {
        percent = min(max(value, 100), Loudness.maxPercent)
        Player.shared.applySound()
    }
}
