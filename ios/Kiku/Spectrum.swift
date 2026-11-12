import AVFoundation
import SwiftUI
import UIKit

let spectrumBands = 48
let fftSize = 2048
private let hop = fftSize / 2
private let lowestHz: Float = 40
private let highestHz: Float = 16_000

/// In-place radix-2 FFT. Both arrays must be the same power-of-two size.
func fft(_ re: inout [Float], _ im: inout [Float]) {
    let n = re.count
    var j = 0
    for i in 1..<n {
        var bit = n >> 1
        while j & bit != 0 {
            j ^= bit
            bit >>= 1
        }
        j ^= bit
        if i < j {
            re.swapAt(i, j)
            im.swapAt(i, j)
        }
    }
    var length = 2
    while length <= n {
        let angle = -2.0 * Double.pi / Double(length)
        let stepRe = cos(angle), stepIm = sin(angle)
        var start = 0
        while start < n {
            var wRe = 1.0, wIm = 0.0
            for k in 0..<(length / 2) {
                let a = start + k
                let b = a + length / 2
                let tRe = Float(Double(re[b]) * wRe - Double(im[b]) * wIm)
                let tIm = Float(Double(re[b]) * wIm + Double(im[b]) * wRe)
                re[b] = re[a] - tRe
                im[b] = im[a] - tIm
                re[a] += tRe
                im[a] += tIm
                let next = wRe * stepRe - wIm * stepIm
                wIm = wRe * stepIm + wIm * stepRe
                wRe = next
            }
            start += length
        }
        length <<= 1
    }
}

func bandEdgeHz(_ band: Int) -> Float {
    lowestHz * pow(highestHz / lowestHz, Float(band) / Float(spectrumBands))
}

/// Turns `fftSize` mono samples (-1...1) into `spectrumBands` log-spaced levels (0...1).
final class SpectrumAnalyzer {
    private var re = [Float](repeating: 0, count: fftSize)
    private var im = [Float](repeating: 0, count: fftSize)
    private let hann = (0..<fftSize).map { Float(0.5 - 0.5 * cos(2.0 * Double.pi * Double($0) / Double(fftSize - 1))) }

    func analyze(_ samples: [Float], sampleRate: Float, into out: inout [Float]) {
        for i in 0..<fftSize {
            re[i] = samples[i] * hann[i]
            im[i] = 0
        }
        fft(&re, &im)
        let binHz = sampleRate / Float(fftSize)
        let fullScale = Float(fftSize) / 4 // what a full-volume sine peaks at under a Hann window
        for band in 0..<out.count {
            let low = bandEdgeHz(band)
            let high = bandEdgeHz(band + 1)
            let first = max(Int(low / binHz), 1)
            let last = min(max(Int(high / binHz), first), fftSize / 2 - 1)
            var peak: Float = 0
            if first <= last {
                for bin in first...last { peak = max(peak, re[bin] * re[bin] + im[bin] * im[bin]) }
            }
            let decibels = 10 * log10(peak / (fullScale * fullScale) + 1e-12)
            // Music gets quieter going up the scale; tilting about 3 dB per octave keeps the treble bars moving.
            let tilted = decibels + 3 * log2((low * high).squareRoot() / 1000)
            out[band] = min(max((tilted + 55) / 50, 0), 1)
        }
    }
}

/// Live audio levels for the visualizers, read straight from what the engine plays, so no microphone permission is
/// needed. Buffers arrive in bursts, so each analyzed frame is stamped with when to show it and revealed at that moment.
final class Spectrum {
    static let shared = Spectrum()

    /// Current bar heights (0...1). Only touched on the main thread.
    private var levels = [Float](repeating: 0, count: spectrumBands)
    private var lastAdvance: UInt64 = 0
    private var fresh = [Float](repeating: 0, count: spectrumBands)

    // Audio thread only.
    private let analyzer = SpectrumAnalyzer()
    private var block = [Float](repeating: 0, count: fftSize)
    private var filled = 0
    private var showAt: UInt64 = 0

    // A short queue of analyzed frames waiting to be shown, guarded by the lock.
    private let lock = NSLock()
    private var queue = [[Float]](repeating: [Float](repeating: 0, count: spectrumBands), count: 128)
    private var queueTimes = [UInt64](repeating: 0, count: 128)
    private var head = 0
    private var tail = 0
    private var lastLooked: UInt64 = 0

    private init() {}

    private func now() -> UInt64 { DispatchTime.now().uptimeNanoseconds }

    func consume(_ buffer: AVAudioPCMBuffer) {
        guard let channels = buffer.floatChannelData else { return }
        let time = now()
        lock.lock()
        let looked = lastLooked
        lock.unlock()
        if time > looked + 1_000_000_000 { return } // nobody's looking: save the battery
        let frames = Int(buffer.frameLength)
        let count = Int(buffer.format.channelCount)
        let rate = Float(buffer.format.sampleRate)
        guard count > 0, rate > 0 else { return }
        let hopTime = UInt64(Double(hop) / Double(rate) * 1e9)
        showAt = max(showAt, time)
        if showAt > time + 500_000_000 { showAt = time + 500_000_000 }
        for frame in 0..<frames {
            var mix: Float = 0
            for channel in 0..<count { mix += channels[channel][frame] }
            block[filled] = mix / Float(count)
            filled += 1
            if filled == fftSize {
                showAt += hopTime
                lock.lock()
                analyzer.analyze(block, sampleRate: rate, into: &queue[head])
                queueTimes[head] = showAt
                head = (head + 1) % queue.count
                if head == tail { tail = (tail + 1) % queue.count }
                lock.unlock()
                block.replaceSubrange(0..<(fftSize - hop), with: block[hop..<fftSize])
                filled = fftSize - hop
            }
        }
    }

    /// Moves the bars on: they jump up instantly and fall gently, like a real level meter. Several views call this each
    /// frame, and only the first counts.
    func advance() {
        let time = now()
        if lastAdvance != 0 && time < lastAdvance + 2_000_000 { return }
        let seconds = lastAdvance == 0 ? 0 : Float(time - lastAdvance) / 1e9
        lastAdvance = time
        for i in 0..<fresh.count { fresh[i] = 0 }
        lock.lock()
        lastLooked = time
        while tail != head && queueTimes[tail] <= time {
            for i in 0..<fresh.count { fresh[i] = max(fresh[i], queue[tail][i]) }
            tail = (tail + 1) % queue.count
        }
        lock.unlock()
        let fall = exp(-seconds / 0.2)
        for i in 0..<levels.count { levels[i] = max(fresh[i], levels[i] * fall) }
    }

    /// How hard the low end is hitting right now (0...1), for things that pulse with the beat.
    func bass() -> Float {
        levels[0..<6].reduce(0, +) / 6
    }

    /// Height of bar `i` of `bars`.
    func band(_ i: Int, of bars: Int) -> Float {
        let first = i * spectrumBands / bars
        let end = max((i + 1) * spectrumBands / bars, first + 1)
        var peak: Float = 0
        for band in first..<end { peak = max(peak, levels[min(band, spectrumBands - 1)]) }
        return peak
    }
}

// MARK: - Drawing

/// Redraws every frame while music is playing and the page is on screen, and stops completely otherwise.
struct LiveCanvas: View {
    @Environment(\.pageVisible) private var visible
    let draw: (inout GraphicsContext, CGSize) -> Void

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 60, paused: !visible || !Player.shared.visualsAwake)) { timeline in
            Canvas { context, size in
                _ = timeline.date
                Spectrum.shared.advance()
                draw(&context, size)
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

/// Equalizer bars rising from the bottom edge. Silence draws nothing, unless `rest` gives a bar a height to sit at.
struct SpectrumBars: View {
    let bars: Int
    let color: Color
    var rest: ((Int) -> Float)?
    /// Still bars stay at their resting height instead of following the music.
    var still = calmMotion

    var body: some View {
        LiveCanvas { context, size in
            let slot = size.width / CGFloat(bars)
            let width = slot * 0.62
            for i in 0..<bars {
                let level = still ? (rest?(i) ?? 0) : max(rest?(i) ?? 0, Spectrum.shared.band(i, of: bars))
                let height = size.height * CGFloat(level)
                if height < width { continue } // anything shorter would just be a dot
                let bar = CGRect(x: slot * CGFloat(i) + (slot - width) / 2, y: size.height - height, width: width, height: height)
                context.fill(Path(roundedRect: bar, cornerRadius: width / 2), with: .color(color))
            }
        }
    }
}

private let ringColors = Gradient(colors: [.kikuGreen, Color(hex: 0x4FC3F7), Color(hex: 0xB388FF), Color(hex: 0xFF80AB), .kikuGreen])

/// The live spectrum as a ring: bass at the top, treble at the bottom.
struct SpectrumRing: View {
    var colors = ringColors

    var body: some View {
        LiveCanvas { context, size in
            let side = min(size.width, size.height)
            let hub = CGPoint(x: size.width / 2, y: size.height / 2)
            let small = side < 200
            let spokes = small ? 12 : spectrumBands
            let stroke = side * (small ? 0.03 : 0.011)
            let ring = side * 0.31
            let reach = side * 0.16
            let shading = GraphicsContext.Shading.conicGradient(colors, center: hub, angle: .degrees(-90))
            let style = StrokeStyle(lineWidth: stroke, lineCap: .round)
            for i in 0..<spokes {
                let level = Spectrum.shared.band(i, of: spokes)
                if level < 0.02 { continue }
                let length = stroke + reach * CGFloat(level)
                let angle = Double.pi * (Double(i) + 0.5) / Double(spokes)
                let x = CGFloat(sin(angle)), y = CGFloat(-cos(angle))
                for mirror in [CGFloat(-1), 1] {
                    var spoke = Path()
                    spoke.move(to: CGPoint(x: hub.x + mirror * x * ring, y: hub.y + y * ring))
                    spoke.addLine(to: CGPoint(x: hub.x + mirror * x * (ring + length), y: hub.y + y * (ring + length)))
                    context.stroke(spoke, with: shading, style: style)
                }
            }
        }
    }
}

/// Stands in for missing cover art: the logo ringed by the live spectrum.
struct LiveArt: View {
    var body: some View {
        GeometryReader { geometry in
            ZStack {
                RadialGradient(colors: [Color(hex: 0x2A2440), .kikuBg], center: .center, startRadius: 0, endRadius: geometry.size.width * 0.7)
                SpectrumRing()
                LogoMark().frame(width: geometry.size.width * 0.3)
            }
        }
    }
}

private enum VisualStyle: String, CaseIterable {
    case ring = "Ring", bars = "Bars", waves = "Waves"
}

/// The big visualizer in the player. Tap it to change style.
struct VisualizerStage: View {
    let art: Art?
    let color: Color
    @State private var style = VisualStyle.ring

    var body: some View {
        ZStack(alignment: .bottom) {
            ZStack {
                switch style {
                case .ring: ringView
                case .bars: MirrorBars(colors: colors)
                case .waves: Waves(colors: colors)
                }
            }
            .id(style)
            .transition(.opacity)
            Text("\(style.rawValue)  ·  tap to change")
                .font(.system(size: 12))
                .foregroundStyle(Color.white.opacity(0.7))
                .padding(.bottom, 12)
        }
        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
        .contentShape(Rectangle())
        .onTapGesture {
            let all = VisualStyle.allCases
            withAnimation(.easeInOut(duration: 0.45)) { style = all[(all.firstIndex(of: style)! + 1) % all.count] }
        }
        .accessibilityElement()
        .accessibilityLabel("Visualizer, \(style.rawValue)")
        .accessibilityHint("Tap to change style")
        .accessibilityAddTraits(.isButton)
        .accessibilityIdentifier("visualizer")
    }

    private var tint: Color { Color(uiColor: UIColor(color).mixed(towards: .white, amount: 0.4)) }

    /// The cover's own colours when it has some, otherwise the song's tint lightened towards white.
    private var colors: [Color] {
        if let palette = art?.palette, palette.count > 1 { return palette }
        return [color, tint, .white]
    }

    private var ringView: some View {
        GeometryReader { geometry in
            ZStack {
                RadialGradient(colors: [Color(hex: 0x2A2440), .kikuBg], center: .center, startRadius: 0, endRadius: geometry.size.width * 0.7)
                SpectrumRing(colors: art == nil ? ringColors : Gradient(colors: colors + [colors[0]]))
                if let art {
                    SpinningCover(image: art.image).frame(width: geometry.size.width * 0.5, height: geometry.size.width * 0.5)
                } else {
                    LogoMark().frame(width: geometry.size.width * 0.3)
                }
            }
        }
    }
}

/// The cover turning like a record. Tied to the song's position, so it stops where it is when paused.
private struct SpinningCover: View {
    let image: UIImage

    var body: some View {
        TimelineView(.animation(paused: !Player.shared.isPlaying)) { _ in
            Color.clear
                .overlay(Image(uiImage: image).resizable().scaledToFill())
                .clipShape(Circle())
                .rotationEffect(.degrees(Player.shared.position * 20))
        }
    }
}

private struct MirrorBars: View {
    let colors: [Color]

    var body: some View {
        let gradient = Gradient(colors: colors + colors.reversed().dropFirst()) // the same colours out from the middle both ways
        LiveCanvas { context, size in
            let bars = 36
            let slot = size.width / CGFloat(bars)
            let width = slot * 0.6
            let middle = size.height / 2
            for i in 0..<bars {
                let height = size.height * 0.9 * CGFloat(Spectrum.shared.band(i, of: bars))
                if height < width * 2 { continue } // anything shorter would just be a dot
                let bar = CGRect(x: slot * CGFloat(i) + (slot - width) / 2, y: middle - height / 2, width: width, height: height)
                let shading = GraphicsContext.Shading.linearGradient(gradient, startPoint: CGPoint(x: 0, y: bar.minY), endPoint: CGPoint(x: 0, y: bar.maxY))
                context.fill(Path(roundedRect: bar, cornerRadius: width / 2), with: shading)
            }
        }
    }
}

/// Three soft layers the music stretches away from the centre line, tapering off at both edges.
private struct Waves: View {
    let colors: [Color]

    var body: some View {
        LiveCanvas { context, size in
            let points = 24
            let middle = size.height / 2
            func x(_ i: Int) -> CGFloat { size.width * CGFloat(i) / CGFloat(points) }
            for layer in 0..<3 {
                let color = colors[layer % colors.count]
                let reach = size.height * 0.46 * (1 - CGFloat(layer) * 0.28)
                let offsets = (0...points).map { i -> CGFloat in
                    let level = Spectrum.shared.band((i + layer * 5) % points, of: points)
                    return CGFloat(level) * reach * CGFloat(sin(Double.pi * Double(i) / Double(points)))
                }
                var path = Path()
                path.move(to: CGPoint(x: 0, y: middle))
                for i in 1...points {
                    path.addQuadCurve(
                        to: CGPoint(x: (x(i - 1) + x(i)) / 2, y: middle - (offsets[i - 1] + offsets[i]) / 2),
                        control: CGPoint(x: x(i - 1), y: middle - offsets[i - 1])
                    )
                }
                path.addLine(to: CGPoint(x: size.width, y: middle))
                for i in stride(from: points, through: 1, by: -1) {
                    path.addQuadCurve(
                        to: CGPoint(x: (x(i) + x(i - 1)) / 2, y: middle + (offsets[i] + offsets[i - 1]) / 2),
                        control: CGPoint(x: x(i), y: middle + offsets[i])
                    )
                }
                path.closeSubpath()
                context.fill(path, with: .color(color.opacity(0.35 + Double(layer) * 0.2)))
            }
        }
    }
}
