import MediaPlayer
import SwiftUI
import UIKit

private enum PlayerMode {
    case cover, visual, lyrics
}

struct NowPlayingView: View {
    let song: Song
    @State private var mode = PlayerMode.cover
    @State private var showSound = false
    @State private var art: Art? = nil
    @State private var drag: CGFloat = 0

    private var color: Color { AppUI.shared.artColor }

    private var closeGesture: some Gesture {
        DragGesture(minimumDistance: 16)
            .onChanged { drag = max($0.translation.height, 0) }
            .onEnded { value in
                if value.translation.height > 140 { AppUI.shared.showNowPlaying = false }
                withAnimation(.spring(response: 0.35, dampingFraction: 0.85)) { drag = 0 }
            }
    }

    var body: some View {
        ZStack {
            AmbientBackground(art: art, color: color)
            VStack(spacing: 0) {
                topBar.gesture(closeGesture)
                modeContent
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .animation(.easeInOut(duration: 0.3), value: mode)
                SeekBar().padding(.top, 14)
                TransportControls().padding(.top, 10)
                VolumeRow().padding(.top, 6)
                pills.padding(.vertical, 12)
            }
            .padding(.horizontal, 24)
        }
        .offset(y: drag)
        .task(id: song.id) { art = await ArtStore.shared.load(song, size: 1024) }
        .sheet(isPresented: $showSound) { SoundSheet() }
    }

    private var topBar: some View {
        ZStack {
            VStack(spacing: 2) {
                Text("PLAYING FROM").font(.system(size: 11)).tracking(1.6).foregroundStyle(Color.white.opacity(0.7))
                Text("Your Library").font(.system(size: 13, weight: .bold))
            }
            HStack {
                Button {
                    AppUI.shared.showNowPlaying = false
                } label: {
                    Image(systemName: "chevron.down")
                        .font(.system(size: 18, weight: .semibold))
                        .frame(width: 44, height: 44)
                        .liquidGlassCircle()
                        .contentShape(Circle())
                }
                .buttonStyle(BounceStyle())
                .accessibilityLabel("Close player")
                Spacer()
                let liked = UserLibrary.shared.isLiked(song)
                Button {
                    UserLibrary.shared.toggleLiked(song)
                } label: {
                    Image(systemName: liked ? "heart.fill" : "heart")
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundStyle(liked ? Color.kikuGreen : .white)
                        .contentTransition(.symbolEffect(.replace))
                        .frame(width: 44, height: 44)
                        .liquidGlassCircle()
                        .contentShape(Circle())
                }
                .buttonStyle(BounceStyle())
                .sensoryFeedback(.impact(weight: .light), trigger: liked)
                .accessibilityLabel(liked ? "Remove from Liked songs" : "Like")
                .accessibilityIdentifier("like")
            }
        }
        .padding(.top, 8)
        .contentShape(Rectangle())
    }

    @ViewBuilder private var modeContent: some View {
        switch mode {
        case .lyrics:
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 14) {
                    ArtImage(song: song, size: 1024, live: true)
                        .frame(width: 56, height: 56)
                        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                    TitleBlock(song: song, small: true)
                }
                .padding(.vertical, 16)
                LyricsView(song: song)
            }
            .transition(.opacity)
        case .visual:
            VStack(alignment: .leading, spacing: 24) {
                GeometryReader { geometry in
                    let side = min(geometry.size.width, geometry.size.height)
                    VisualizerStage(art: art, color: color)
                        .frame(width: side, height: side)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
                .padding(.top, 12)
                TitleBlock(song: song, small: false)
            }
            .transition(.opacity)
        case .cover:
            VStack(alignment: .leading, spacing: 24) {
                GeometryReader { geometry in
                    let side = min(geometry.size.width, geometry.size.height)
                    BreathingCover(song: song, side: side)
                        .background { if !calmMotion { BeatGlow(color: color).frame(width: side * 1.6, height: side * 1.6) } }
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .contentShape(Rectangle())
                        .gesture(closeGesture)
                }
                .padding(.top, 12)
                TitleBlock(song: song, small: false)
            }
            .transition(.opacity)
        }
    }

    private var pills: some View {
        HStack(spacing: 10) {
            modePill("Lyrics", "quote.bubble.fill", .lyrics)
            modePill("Visual", "waveform", .visual)
            GlassPill(label: "Sound", icon: "slider.vertical.3") { showSound = true }
        }
    }

    @ViewBuilder private func modePill(_ label: String, _ icon: String, _ target: PlayerMode) -> some View {
        if mode == target {
            PillButton(label: label, icon: icon, background: .white, foreground: .black) { mode = .cover }
        } else {
            GlassPill(label: label, icon: icon) { mode = target }
        }
    }
}

/// Apple Music-style living background: a tiny copy of the cover stretched across the screen, turning slowly.
private struct AmbientBackground: View {
    let art: Art?
    let color: Color
    @State private var turned = false

    var body: some View {
        ZStack {
            LinearGradient(colors: [color.darkened(0.15), color.darkened(0.6), .kikuBg], startPoint: .top, endPoint: .bottom)
            if let art {
                GeometryReader { geometry in
                    let side = hypot(geometry.size.width, geometry.size.height) * 1.05
                    Image(uiImage: art.ambient)
                        .resizable()
                        .interpolation(.high)
                        .frame(width: side, height: side)
                        .blur(radius: 24)
                        .drawingGroup()
                        .rotationEffect(.degrees(turned ? 360 : 0))
                        .opacity(0.7)
                        .position(x: geometry.size.width / 2, y: geometry.size.height / 2)
                }
                .transition(.opacity)
            }
            LinearGradient(colors: [Color.black.opacity(0.1), Color.black.opacity(0.55)], startPoint: .top, endPoint: .bottom)
        }
        .clipped()
        .ignoresSafeArea()
        .animation(.easeInOut(duration: 0.9), value: art == nil)
        .onAppear {
            guard !calmMotion else { return }
            withAnimation(.linear(duration: 50).repeatForever(autoreverses: false)) { turned = true }
        }
    }
}

/// The phone's own volume, as in Apple Music's player. It's iOS's own slider, so the volume buttons move it too.
private struct VolumeRow: View {
    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: "speaker.fill").font(.system(size: 12)).foregroundStyle(Color.white.opacity(0.7))
            SystemVolume().frame(height: 34)
            Image(systemName: "speaker.wave.3.fill").font(.system(size: 12)).foregroundStyle(Color.white.opacity(0.7))
        }
    }
}

private struct SystemVolume: UIViewRepresentable {
    func makeUIView(context: Context) -> MPVolumeView {
        let view = MPVolumeView(frame: .zero)
        view.tintColor = .white
        return view
    }

    func updateUIView(_ view: MPVolumeView, context: Context) {}
}

/// A soft glow behind the cover that swells with the bass.
private struct BeatGlow: View {
    let color: Color

    var body: some View {
        LiveCanvas { context, size in
            let beat = CGFloat(Spectrum.shared.bass())
            guard beat > 0.02 else { return }
            let hub = CGPoint(x: size.width / 2, y: size.height / 2)
            let radius = min(size.width, size.height) / 2 * (0.78 + 0.22 * beat)
            context.fill(
                Path(ellipseIn: CGRect(x: hub.x - radius, y: hub.y - radius, width: radius * 2, height: radius * 2)),
                with: .radialGradient(Gradient(colors: [color.opacity(0.25 + 0.5 * Double(beat)), .clear]), center: hub, startRadius: 0, endRadius: radius)
            )
        }
    }
}

/// The cover settles back when paused, and breathes with the beat while playing.
private struct BreathingCover: View {
    let song: Song
    let side: CGFloat

    var body: some View {
        let playing = Player.shared.isPlaying
        // 30 frames a second is plenty for a breath, where a ProMotion screen would redraw it 120 times.
        TimelineView(.animation(minimumInterval: 1.0 / 30, paused: !Player.shared.visualsAwake || calmMotion)) { _ in
            let pulse = beatScale()
            ArtImage(song: song, size: 1024, live: true)
                .frame(width: side, height: side)
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .shadow(color: Color.black.opacity(0.4), radius: 22, y: 12)
                .scaleEffect(pulse)
        }
        .scaleEffect(playing ? 1 : 0.84)
        .animation(.spring(response: 0.5, dampingFraction: 0.62), value: playing)
    }

    private func beatScale() -> CGFloat {
        Spectrum.shared.advance()
        return calmMotion ? 1 : 1 + CGFloat(Spectrum.shared.bass()) * 0.025
    }
}

private struct TitleBlock: View {
    let song: Song
    let small: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(song.title)
                .font(.system(size: small ? 17 : 24, weight: .bold))
                .tracking(-0.3)
                .lineLimit(1)
            HStack(spacing: 8) {
                Text(song.artist)
                    .font(.system(size: small ? 14 : 17))
                    .foregroundStyle(Color.white.opacity(0.7))
                    .lineLimit(1)
                if song.lossless {
                    Text("Lossless")
                        .font(.system(size: 11, weight: .bold))
                        .padding(.horizontal, 8)
                        .padding(.vertical, 2)
                        .liquidGlass(cornerRadius: 8)
                }
            }
        }
        .id(song.id)
        .transition(.opacity.combined(with: .offset(y: 10)))
        .animation(.easeInOut(duration: 0.3), value: song.id)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

// MARK: - Controls

/// A thin slider that thickens while dragged. `onDrag` reports the live position (nil when let go), `onCommit` the final one.
struct ThinSlider: View {
    let fraction: Double
    let label: String
    let onDrag: (Double?) -> Void
    let onCommit: (Double) -> Void
    @State private var dragging = false

    var body: some View {
        GeometryReader { geometry in
            let thickness: CGFloat = dragging ? 10 : 5
            ZStack(alignment: .leading) {
                Capsule().fill(Color.white.opacity(0.25)).frame(height: thickness)
                Capsule()
                    .fill(Color.white.opacity(dragging ? 1 : 0.9))
                    .frame(width: geometry.size.width * min(max(fraction, 0), 1), height: thickness)
            }
            .frame(maxHeight: .infinity)
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { value in
                        dragging = true
                        onDrag(min(max(value.location.x / geometry.size.width, 0), 1))
                    }
                    .onEnded { value in
                        dragging = false
                        onDrag(nil)
                        onCommit(min(max(value.location.x / geometry.size.width, 0), 1))
                    }
            )
        }
        .frame(height: 28)
        .animation(.easeOut(duration: 0.15), value: dragging)
        .accessibilityElement()
        .accessibilityLabel(label)
        .accessibilityValue("\(Int(fraction * 100)) percent")
        .accessibilityAdjustableAction { direction in
            onCommit(min(max(fraction + (direction == .increment ? 0.05 : -0.05), 0), 1))
        }
    }
}

private struct SeekBar: View {
    @State private var dragFraction: Double?

    var body: some View {
        let player = Player.shared
        TimelineView(.periodic(from: .now, by: 0.25)) { _ in
            let duration = player.duration
            let fraction = dragFraction ?? (duration > 0 ? min(player.position / duration, 1) : 0)
            let now = fraction * duration
            VStack(spacing: 0) {
                ThinSlider(fraction: fraction, label: "Song position", onDrag: { dragFraction = $0 }, onCommit: { player.seek(to: $0 * duration) })
                HStack {
                    Text(formatTime(ms: Int(now * 1000)))
                    Spacer()
                    Text("-" + formatTime(ms: Int((duration - now) * 1000)))
                }
                .font(.system(size: 12))
                .foregroundStyle(Color.white.opacity(0.6))
            }
        }
    }
}

/// The transport controls, floating in one glass capsule.
private struct TransportControls: View {
    var body: some View {
        let player = Player.shared
        HStack {
            button("shuffle", "Shuffle", size: 20, tint: player.shuffle ? .kikuGreen : Color.white.opacity(0.7)) { player.toggleShuffle() }
            Spacer()
            button("backward.fill", "Previous", size: 30) { player.previous() }
            Spacer()
            Button {
                player.togglePlay()
            } label: {
                Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                    .contentTransition(.symbolEffect(.replace))
                    .font(.system(size: 30))
                    .foregroundStyle(.black)
                    .frame(width: 68, height: 68)
                    .background(Color.white, in: Circle())
                    .contentShape(Circle())
            }
            .buttonStyle(BounceStyle())
            .accessibilityLabel(player.isPlaying ? "Pause" : "Play")
            Spacer()
            button("forward.fill", "Next", size: 30) { player.next() }
            Spacer()
            button(
                player.repeatMode == .one ? "repeat.1" : "repeat", "Repeat", size: 20,
                tint: player.repeatMode == .off ? Color.white.opacity(0.7) : .kikuGreen
            ) { player.cycleRepeat() }
        }
        .padding(.horizontal, 10)
        .frame(height: 88)
        .liquidGlass(cornerRadius: 44)
    }

    private func button(_ icon: String, _ label: String, size: CGFloat, tint: Color = .white, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon)
                .font(.system(size: size))
                .foregroundStyle(tint)
                .frame(width: 48, height: 48)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

// MARK: - Sound

/// Equalizer and loudness boost, with the live spectrum moving behind the band sliders. The sheet can't be dragged:
/// while it was still sliding open, it took drags meant for a slider, moving the whole sheet instead. Done closes it.
private struct SoundSheet: View {
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let eq = Eq.shared
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text("Equalizer").font(.system(size: 22, weight: .bold))
                Spacer(minLength: 0)
                Button("Done") { dismiss() }
                    .font(.system(size: 16, weight: .bold))
                    .foregroundStyle(Color.kikuGreen)
            }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(Eq.presets.indices, id: \.self) { index in
                        let selected = index == eq.activePreset
                        Button(Eq.presets[index].name) { eq.usePreset(index) }
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(selected ? Color.black : Color.white)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 10)
                            .background(selected ? Color.kikuGreen : Color.white.opacity(0.09), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                            .buttonStyle(BounceStyle())
                    }
                }
            }
            .padding(.top, 12)
            ZStack {
                SpectrumBars(bars: spectrumBands, color: Color.white.opacity(0.07))
                HStack(spacing: 0) {
                    ForEach(Eq.bandsHz.indices, id: \.self) { band in
                        EqSlider(band: band).frame(maxWidth: .infinity)
                    }
                }
            }
            .frame(height: 180)
            .padding(.top, 16)
            HStack(spacing: 0) {
                ForEach(Eq.bandsHz, id: \.self) { hz in
                    Text(hzLabel(hz))
                        .font(.system(size: 12))
                        .foregroundStyle(Color.kikuSubtle)
                        .frame(maxWidth: .infinity)
                }
            }
            .padding(.top, 6)
            LoudnessControl().padding(.top, 24)
            Spacer(minLength: 0)
        }
        .padding(24)
        .presentationDetents([.height(500)])
        .presentationDragIndicator(.hidden)
        .interactiveDismissDisabled()
        .glassSheet()
    }

    private func hzLabel(_ hz: Float) -> String {
        hz < 1000 ? "\(Int(hz))" : String(format: "%.1f", hz / 1000).replacingOccurrences(of: ".0", with: "") + "k"
    }
}

/// One equalizer band: drag up to boost, down to cut. The green shows the distance from flat.
private struct EqSlider: View {
    let band: Int

    var body: some View {
        let eq = Eq.shared
        let range = Eq.maxLevel - Eq.minLevel
        let fraction = CGFloat((eq.levels[band] - Eq.minLevel) / range)
        GeometryReader { geometry in
            let x = geometry.size.width / 2
            let height = geometry.size.height
            let y = height * (1 - fraction)
            ZStack {
                Capsule().fill(Color.white.opacity(0.16)).frame(width: 6).position(x: x, y: height / 2)
                Path { path in
                    path.move(to: CGPoint(x: x, y: height / 2))
                    path.addLine(to: CGPoint(x: x, y: y))
                }
                .stroke(Color.kikuGreen, style: StrokeStyle(lineWidth: 6, lineCap: .round))
                Circle().fill(Color.white).frame(width: 20, height: 20).position(x: x, y: y)
            }
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { value in
                        let share = 1 - min(max(value.location.y / height, 0), 1)
                        eq.setBand(band, level: Eq.minLevel + Float(share) * range)
                    }
                    .onEnded { _ in eq.save() }
            )
        }
        .padding(.vertical, 12)
        .accessibilityElement()
        .accessibilityLabel("\(Int(Eq.bandsHz[band])) hertz")
        .accessibilityValue("\(Int(eq.levels[band])) decibels")
        .accessibilityAdjustableAction { direction in
            eq.setBand(band, level: eq.levels[band] + (direction == .increment ? 1 : -1))
            eq.save()
        }
    }
}

/// Slide past the phone's own maximum volume.
private struct LoudnessControl: View {
    var body: some View {
        let loudness = Loudness.shared
        let range = Double(Loudness.maxPercent - 100)
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text("Loudness boost").font(.system(size: 13, weight: .semibold))
                Spacer()
                Text("\(loudness.percent)%")
                    .font(.system(size: 13))
                    .foregroundStyle(loudness.percent > 100 ? Color.kikuGreen : Color.white.opacity(0.7))
            }
            ThinSlider(
                fraction: Double(loudness.percent - 100) / range,
                label: "Loudness boost",
                onDrag: { share in
                    if let share { loudness.set(100 + Int((share * range).rounded())) }
                },
                onCommit: { loudness.set(100 + Int(($0 * range).rounded())) }
            )
            Text("Going above 100% can distort the sound, and long listening at high volume can damage your hearing.")
                .font(.system(size: 11))
                .foregroundStyle(Color.white.opacity(0.6))
        }
    }
}

// MARK: - Lyrics

private struct LyricsView: View {
    let song: Song
    @State private var lyrics = Lyrics.loading
    @State private var pulsing = false

    var body: some View {
        Group {
            switch lyrics {
            case .loading:
                message("Searching for lyrics…")
                    .opacity(pulsing ? 0.9 : 0.35)
                    .onAppear {
                        guard !calmMotion else { return } // held still: it would otherwise redraw every frame while it searches
                        withAnimation(.easeInOut(duration: 0.9).repeatForever(autoreverses: true)) { pulsing = true }
                    }
            case .notFound:
                message("No lyrics found for this song")
            case .failed:
                message("Couldn’t reach the lyrics service.\nCheck your connection.")
            case let .plain(text):
                ScrollView(showsIndicators: false) {
                    Text(text)
                        .font(.system(size: 24, weight: .bold))
                        .foregroundStyle(Color.white.opacity(0.9))
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.vertical, 40)
                }
            case let .synced(lines):
                SyncedLyrics(lines: lines)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        // Fade lines out at the top and bottom edges.
        .mask {
            LinearGradient(
                stops: [
                    .init(color: .clear, location: 0),
                    .init(color: .black, location: 0.1),
                    .init(color: .black, location: 0.85),
                    .init(color: .clear, location: 1),
                ],
                startPoint: .top, endPoint: .bottom
            )
        }
        .task(id: song) { // the whole song: editing its name should look again
            lyrics = .loading
            lyrics = await fetchLyrics(song)
        }
    }

    private func message(_ text: String) -> some View {
        Text(text)
            .font(.system(size: 22, weight: .bold))
            .foregroundStyle(Color.white.opacity(0.6))
            .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct SyncedLyrics: View {
    let lines: [LyricLine]

    var body: some View {
        TimelineView(.periodic(from: .now, by: 0.2)) { _ in
            // Highlight a beat early; it reads as "on time".
            let now = Int(Player.shared.position * 1000) + 250
            LyricLines(lines: lines, active: lines.lastIndex { $0.timeMs <= now } ?? -1)
        }
    }
}

private struct LyricLines: View {
    let lines: [LyricLine]
    let active: Int
    @State private var lastDrag = Date.distantPast

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView(showsIndicators: false) {
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(lines.indices, id: \.self) { index in
                        lineView(index).id(index)
                    }
                }
                .padding(.top, 120)
                .padding(.bottom, 320)
            }
            .simultaneousGesture(DragGesture(minimumDistance: 4).onChanged { _ in lastDrag = Date() })
            .onChange(of: active) { _, line in
                // Let the person browse; resume following 3s after they let go.
                guard line >= 0, Date().timeIntervalSince(lastDrag) > 3 else { return }
                withAnimation(.easeInOut(duration: 0.7)) { proxy.scrollTo(line, anchor: UnitPoint(x: 0, y: 0.25)) }
            }
            .onAppear {
                if active >= 0 { proxy.scrollTo(active, anchor: UnitPoint(x: 0, y: 0.25)) }
            }
        }
    }

    private func lineView(_ index: Int) -> some View {
        // Before the first line starts it's the one in focus, so the screen isn't all blur.
        let distance = abs(index - max(active, 0))
        let isActive = index == active
        return Text(lines[index].text.isEmpty ? "♪" : lines[index].text)
            .font(.system(size: 30, weight: .heavy))
            .tracking(-0.3)
            .foregroundStyle(.white)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.vertical, 12)
            .opacity(isActive ? 1 : 0.36)
            .scaleEffect(isActive ? 1 : 0.94, anchor: .leading)
            // Apple-style depth: lines further from the current one get softer. Not with lighter effects: every blurred
            // line is blurred again each time the screen draws.
            .blur(radius: Effects.lighter ? 0 : CGFloat(min(distance, 4)) * 0.7)
            .animation(.easeInOut(duration: 0.45), value: isActive)
            .contentShape(Rectangle())
            .onTapGesture { Player.shared.seek(to: Double(lines[index].timeMs) / 1000) }
    }
}
