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
        // Bluetooth headphones and AirPods play a little behind what the phone sends them, and iOS says by how much.
        let latency = UInt64(max(AVAudioSession.sharedInstance().outputLatency, 0) * 1e9)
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
                queueTimes[head] = showAt + latency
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

/// Redraws while music is playing and the page is on screen, and stops completely otherwise. `fps` frames a second at
/// most, whatever the screen's own rate: 60 for the visualizer, and 30 for the glow and bars elsewhere, which look the
/// same at 30 and would otherwise redraw a 120 Hz screen 120 times a second. Lighter effects keep everything to 30.
struct LiveCanvas: View {
    @Environment(\.pageVisible) private var visible
    var fps: Double = 30
    let draw: (inout GraphicsContext, CGSize) -> Void

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / (Effects.lighter ? min(fps, 30) : fps), paused: !visible || !Player.shared.visualsAwake)) { timeline in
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


// MARK: - The visualizer

/// The looks of the full player's Visual view. A tap moves on to the next.
private enum VisualStyle: String, CaseIterable {
    case vinyl = "Vinyl", orb = "Orb", halo = "Halo", stars = "Stars", bars = "Bars", waves = "Waves"
}

/// The big visualizer in the player: a dark stage lit by the cover's colours, and on it one of the looks, drawn as lines
/// of light. The glow is each line drawn again, wider and fainter, never a blur, so a slow phone keeps up. Lighter
/// effects draw fewer lines and no glow, but the looks still move: watching them is the point.
struct VisualizerStage: View {
    let art: Art?
    let color: Color
    @State private var style = VisualStyle.vinyl

    var body: some View {
        ZStack(alignment: .bottom) {
            StageLight(colors: colors)
            ZStack {
                switch style {
                case .vinyl: Vinyl(image: art?.image, colors: colors)
                case .orb: Orb(colors: colors)
                case .halo: Halo(image: art?.image, colors: colors)
                case .stars: Stars(colors: colors)
                case .bars: Bars(colors: colors)
                case .waves: Waves(colors: colors)
                }
            }
            .id(style)
            .transition(.opacity)
            VStack(spacing: 7) {
                HStack(spacing: 5) {
                    ForEach(VisualStyle.allCases, id: \.self) { look in
                        Circle().fill(Color.white.opacity(look == style ? 0.9 : 0.28)).frame(width: 5, height: 5)
                    }
                }
                Text("\(style.rawValue)  ·  tap to change")
                    .font(.system(size: 12))
                    .foregroundStyle(Color.white.opacity(0.7))
            }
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

    /// Two or more of the cover's colours to light the stage with. A cover of one colour gets a neighbouring hue as its
    /// second, and a grey one a lighter grey, so there's always a pair to blend.
    private var colors: [Color] {
        if let palette = art?.palette, palette.count > 1 { return palette }
        let first = art?.palette.first ?? color
        var hue: CGFloat = 0, saturation: CGFloat = 0, brightness: CGFloat = 0, alpha: CGFloat = 0
        _ = UIColor(first).getHue(&hue, saturation: &saturation, brightness: &brightness, alpha: &alpha)
        if saturation < 0.06 { return [first, Color(uiColor: UIColor(first).mixed(towards: .white, amount: 0.45))] }
        let turned = Color(hue: Double((hue + 32.0 / 360).truncatingRemainder(dividingBy: 1)), saturation: Double(min(max(saturation, 0.35), 0.85)), brightness: Double(max(brightness, 0.8)))
        return [first, turned]
    }
}

/// How far a look's own movement has got. It moves on only while the look is drawn, which is while the music plays, so
/// everything rests when the music does, and never jumps more than a tenth of a second.
private final class LookClock {
    private(set) var seconds: Double = 0
    private var last: UInt64 = 0

    /// Moves on to now and says by how much, in seconds.
    @discardableResult func tick() -> Double {
        let now = DispatchTime.now().uptimeNanoseconds
        let step = last == 0 || now < last ? 0 : min(Double(now - last) / 1e9, 0.1)
        last = now
        seconds += step
        return step
    }
}

private func circle(_ hub: CGPoint, _ radius: CGFloat) -> Path {
    Path(ellipseIn: CGRect(x: hub.x - radius, y: hub.y - radius, width: radius * 2, height: radius * 2))
}

/// A line of light: wide and faint underneath when `glow`, then its colour, then a thin white-hot core.
private func lightLine(_ context: GraphicsContext, _ path: Path, _ shading: GraphicsContext.Shading, width: CGFloat, glow: Bool, opacity: Double = 1) {
    func style(_ lineWidth: CGFloat) -> StrokeStyle { StrokeStyle(lineWidth: lineWidth, lineCap: .round, lineJoin: .round) }
    var light = context
    light.blendMode = .plusLighter
    if glow {
        light.opacity = 0.1 * opacity
        light.stroke(path, with: shading, style: style(width * 6))
        light.opacity = 0.22 * opacity
        light.stroke(path, with: shading, style: style(width * 2.6))
    }
    var line = context
    line.opacity = 0.95 * opacity
    line.stroke(path, with: shading, style: style(width))
    light.opacity = 0.45 * opacity
    light.stroke(path, with: .color(.white), style: style(width * 0.4))
}

private func middle(_ a: CGPoint, _ b: CGPoint) -> CGPoint { CGPoint(x: (a.x + b.x) / 2, y: (a.y + b.y) / 2) }

/// A closed outline through the middle of each pair of neighbouring points, curving at them, so it has no corners.
private func smoothLoop(_ points: [CGPoint]) -> Path {
    var path = Path()
    path.move(to: middle(points[points.count - 1], points[0]))
    for i in 0..<points.count { path.addQuadCurve(to: middle(points[i], points[(i + 1) % points.count]), control: points[i]) }
    path.closeSubpath()
    return path
}

/// An open line made the same way, from the first point to the last.
private func smoothLine(_ points: [CGPoint]) -> Path {
    var path = Path()
    path.move(to: points[0])
    for i in 1..<(points.count - 1) { path.addQuadCurve(to: middle(points[i], points[i + 1]), control: points[i]) }
    path.addLine(to: points[points.count - 1])
    return path
}

/// `values` read in between their entries, so a few bands make a smooth outline.
private func sampled(_ values: [Float], _ at: Float) -> Float {
    let i = min(max(Int(at), 0), values.count - 1)
    let j = min(i + 1, values.count - 1)
    let f = min(max(at - Float(i), 0), 1)
    return values[i] * (1 - f) + values[j] * f
}

/// The square middle of a cover, filling a circle.
private func drawCover(_ context: GraphicsContext, _ image: UIImage, hub: CGPoint, radius: CGFloat) {
    var clipped = context
    clipped.clip(to: circle(hub, radius))
    let width = image.size.width, height = image.size.height
    let scale = radius * 2 / max(min(width, height), 1)
    clipped.draw(Image(uiImage: image), in: CGRect(x: hub.x - width * scale / 2, y: hub.y - height * scale / 2, width: width * scale, height: height * scale))
}

/// The stage: near black, lit by two soft lights in the cover's colours that drift slowly and brighten on the beat.
private struct StageLight: View {
    let colors: [Color]
    @State private var clock = LookClock()

    var body: some View {
        LiveCanvas(fps: 60) { context, size in
            let beat = Double(Spectrum.shared.bass())
            clock.tick()
            let t = clock.seconds
            let all = Path(CGRect(origin: .zero, size: size))
            context.fill(all, with: .color(colors[0].darkened(0.9)))
            let reach = max(size.width, size.height)
            func light(_ color: Color, _ x: Double, _ y: Double, _ strength: Double, _ radius: CGFloat) {
                let at = CGPoint(x: size.width * CGFloat(x), y: size.height * CGFloat(y))
                context.fill(all, with: .radialGradient(Gradient(colors: [color.opacity(strength), color.opacity(strength * 0.35), .clear]), center: at, startRadius: 0, endRadius: radius))
            }
            light(colors[0], 0.22 + 0.08 * sin(t * 0.21), 0.2 + 0.06 * cos(t * 0.17), 0.42 + 0.25 * beat, reach * 0.8)
            light(colors[1], 0.82 + 0.06 * cos(t * 0.19), 0.84 + 0.05 * sin(t * 0.23), 0.3 + 0.18 * beat, reach * 0.85)
            context.fill(all, with: .radialGradient(Gradient(colors: [.clear, .black.opacity(0.55)]), center: CGPoint(x: size.width / 2, y: size.height / 2), startRadius: 0, endRadius: reach * 0.78))
        }
    }
}

private final class Turntable {
    let clock = LookClock()
    var angle: Double = 0
    var arm: Double = 1 // 1 on the record, 0 lifted clear of it
}

/// A record with the cover for its label, turning while the music plays. The arm lifts off when it's paused.
private struct Vinyl: View {
    let image: UIImage?
    let colors: [Color]
    @State private var deck = Turntable()

    var body: some View {
        LiveCanvas(fps: 60) { context, size in
            let beat = CGFloat(Spectrum.shared.bass())
            let step = deck.clock.tick()
            let playing = Player.shared.isPlaying
            if playing { deck.angle = (deck.angle + step * 90).truncatingRemainder(dividingBy: 360) }
            deck.arm += ((playing ? 1 : 0) - deck.arm) * min(1, step * 5)
            let hub = CGPoint(x: size.width / 2, y: size.height / 2)
            let record = min(size.width, size.height) * 0.38
            // Light from behind the record, swelling with the bass.
            let halo = record * (1.32 + 0.06 * beat)
            context.fill(circle(hub, halo), with: .radialGradient(Gradient(stops: [
                .init(color: colors[0].opacity(0.5 + 0.35 * Double(beat)), location: 0.7),
                .init(color: colors[1].opacity(0.16), location: 0.86),
                .init(color: .clear, location: 1),
            ]), center: hub, startRadius: 0, endRadius: halo))
            // Black vinyl with fine grooves, and two bands of light that stay put while it turns, as on a real one.
            let disc = circle(hub, record)
            context.fill(disc, with: .color(Color(red: 0.043, green: 0.043, blue: 0.051)))
            var groove = record * 0.42
            var k = 0
            while groove < record * 0.97 {
                context.stroke(circle(hub, groove), with: .color(.white.opacity(k % 4 == 0 ? 0.075 : 0.03)), lineWidth: 1)
                groove += record * 0.022
                k += 1
            }
            context.fill(disc, with: .conicGradient(Gradient(stops: [
                .init(color: .clear, location: 0), .init(color: .white.opacity(0.11), location: 0.08), .init(color: .clear, location: 0.17),
                .init(color: .clear, location: 0.5), .init(color: .white.opacity(0.08), location: 0.58), .init(color: .clear, location: 0.67),
                .init(color: .clear, location: 1),
            ]), center: hub))
            var rim = context
            rim.opacity = 0.6
            rim.stroke(disc, with: .conicGradient(Gradient(colors: [colors[0], colors[1], colors[0]]), center: hub), lineWidth: 1.5)
            let label = record * 0.36
            var spun = context
            spun.translateBy(x: hub.x, y: hub.y)
            spun.rotate(by: .degrees(deck.angle))
            spun.translateBy(x: -hub.x, y: -hub.y)
            if let image {
                drawCover(spun, image, hub: hub, radius: label)
            } else {
                spun.fill(circle(hub, label), with: .linearGradient(Gradient(colors: [colors[0], colors[1]]), startPoint: CGPoint(x: hub.x - label, y: hub.y - label), endPoint: CGPoint(x: hub.x + label, y: hub.y + label)))
            }
            context.stroke(circle(hub, label), with: .color(.black.opacity(0.35)), lineWidth: label * 0.05)
            context.fill(circle(hub, record * 0.035), with: .color(Color(red: 0.086, green: 0.086, blue: 0.1)))
            context.stroke(circle(hub, record * 0.035), with: .color(.white.opacity(0.35)), lineWidth: 1)
            tonearm(context, hub: hub, record: record, down: deck.arm)
        }
    }
}

/// A tonearm pivoting off the top right of the record: resting on it at `down` 1, swung clear of it at 0.
private func tonearm(_ context: GraphicsContext, hub: CGPoint, record: CGFloat, down: Double) {
    let pivot = CGPoint(x: hub.x + record * 0.98, y: hub.y - record * 0.98)
    let degrees = 83 + 25 * down
    let way = CGPoint(x: cos(degrees * Double.pi / 180), y: sin(degrees * Double.pi / 180))
    func along(_ from: CGPoint, _ distance: CGFloat) -> CGPoint { CGPoint(x: from.x + way.x * distance, y: from.y + way.y * distance) }
    func line(_ a: CGPoint, _ b: CGPoint, _ shading: GraphicsContext.Shading, _ width: CGFloat) {
        var path = Path()
        path.move(to: a)
        path.addLine(to: b)
        context.stroke(path, with: shading, style: StrokeStyle(lineWidth: width, lineCap: .round))
    }
    let needle = along(pivot, record * 0.8)
    let width = record * 0.035
    let lift = CGPoint(x: -width, y: width * 1.5) // its shadow falls a little down and to the left
    line(CGPoint(x: pivot.x + lift.x, y: pivot.y + lift.y), CGPoint(x: needle.x + lift.x, y: needle.y + lift.y), .color(.black.opacity(0.35)), width * 1.2)
    let metal = Gradient(colors: [Color(red: 0.93, green: 0.93, blue: 0.95), Color(red: 0.6, green: 0.6, blue: 0.64)])
    line(along(pivot, -record * 0.16), needle, .linearGradient(metal, startPoint: pivot, endPoint: needle), width)
    line(along(pivot, -record * 0.2), along(pivot, -record * 0.11), .color(Color(red: 0.33, green: 0.33, blue: 0.36)), width * 2.2) // the counterweight
    let head = (degrees + 28) * Double.pi / 180 // the headshell, turned in a little
    line(needle, CGPoint(x: needle.x + CGFloat(cos(head)) * record * 0.13, y: needle.y + CGFloat(sin(head)) * record * 0.13), .color(Color(red: 0.85, green: 0.85, blue: 0.87)), width * 1.9)
    context.fill(circle(pivot, record * 0.085), with: .color(Color(red: 0.165, green: 0.165, blue: 0.19)))
    let knob = Gradient(colors: [Color(red: 0.74, green: 0.74, blue: 0.78), Color(red: 0.33, green: 0.33, blue: 0.36)])
    context.fill(circle(pivot, record * 0.055), with: .radialGradient(knob, center: pivot, startRadius: 0, endRadius: record * 0.055))
}

private final class OrbState {
    let clock = LookClock()
    var ripples: [Double] = [-9, -9, -9, -9] // when each ripple set off, in the clock's seconds
    var lastBeat: Float = 0
    var lastKick: Double = -9
}

/// A glowing core inside two outlines of light the music pushes out, sending ripples off on the kicks.
private struct Orb: View {
    let colors: [Color]
    @State private var orb = OrbState()

    var body: some View {
        LiveCanvas(fps: 60) { context, size in
            let beat = Spectrum.shared.bass()
            orb.clock.tick()
            let t = orb.clock.seconds
            let side = min(size.width, size.height)
            let hub = CGPoint(x: size.width / 2, y: size.height / 2)
            let levels = (0..<24).map { Spectrum.shared.band($0, of: 24) }
            if beat > 0.45 && beat - orb.lastBeat > 0.08 && t - orb.lastKick > 0.3 { // the bass jumping up: a kick
                if let oldest = orb.ripples.indices.min(by: { orb.ripples[$0] < orb.ripples[$1] }) { orb.ripples[oldest] = t }
                orb.lastKick = t
            }
            orb.lastBeat = beat
            let core = side * 0.15 * (1 + 0.25 * CGFloat(beat))
            var light = context
            light.blendMode = .plusLighter
            for start in orb.ripples {
                let age = (t - start) / 1.6
                guard age >= 0 && age <= 1 else { continue }
                let fade = (1 - age) * (1 - age)
                light.opacity = 0.45 * fade
                light.stroke(circle(hub, core * 1.5 + side * 0.32 * CGFloat(age)), with: .color(colors[1]), lineWidth: 1.5 + 3 * CGFloat(fade))
            }
            let glow = core * 2.4
            context.fill(circle(hub, glow), with: .radialGradient(Gradient(stops: [
                .init(color: .white.opacity(0.95), location: 0), .init(color: colors[0].opacity(0.9), location: 0.22),
                .init(color: colors[0].opacity(0.28), location: 0.55), .init(color: .clear, location: 1),
            ]), center: hub, startRadius: 0, endRadius: glow))
            let shading = GraphicsContext.Shading.conicGradient(Gradient(colors: [colors[0], colors[1], colors[0]]), center: hub)
            let points = Effects.lighter ? 48 : 72
            let half = points / 2
            for layer in 0..<2 {
                let base = core * (layer == 0 ? 1.45 : 1.25)
                let reach = side * (layer == 0 ? 0.17 : 0.1)
                let spin = t * (layer == 0 ? 0.18 : -0.26)
                let outline = (0..<points).map { i -> CGPoint in
                    // Mirrored, bass at the bottom and treble at the top on both sides.
                    let level = CGFloat(sampled(levels, Float(i < half ? i : points - 1 - i) / Float(half) * Float(levels.count - 1)))
                    let wobble = CGFloat(sin(Double(i) * 6 * Double.pi / Double(points) + t * 0.9 + Double(layer) * 2)) * side * 0.008
                    let angle = Double.pi / 2 + 2 * Double.pi * Double(i) / Double(points) + spin
                    let radius = base + reach * level + wobble
                    return CGPoint(x: hub.x + CGFloat(cos(angle)) * radius, y: hub.y + CGFloat(sin(angle)) * radius)
                }
                lightLine(context, smoothLoop(outline), shading, width: layer == 0 ? 2.2 : 1.4, glow: !Effects.lighter, opacity: layer == 0 ? 1 : 0.7)
            }
        }
    }
}

/// The cover in a circle, ringed by fine bars of the music: bass at the bottom, rising both sides to the treble at the top.
private struct Halo: View {
    let image: UIImage?
    let colors: [Color]

    var body: some View {
        LiveCanvas(fps: 60) { context, size in
            let beat = CGFloat(Spectrum.shared.bass())
            let side = min(size.width, size.height)
            let hub = CGPoint(x: size.width / 2, y: size.height / 2)
            let bars = Effects.lighter ? 64 : 96
            let half = bars / 2
            let levels = (0..<half).map { CGFloat(Spectrum.shared.band($0, of: half)) }
            let inner = side * 0.285
            let reach = side * 0.16
            let width = max(1.5, side * 0.006)
            let shading = GraphicsContext.Shading.conicGradient(Gradient(colors: [colors[0], colors[1], colors[0]]), center: hub)
            context.fill(circle(hub, inner * 1.6), with: .radialGradient(Gradient(colors: [colors[0].opacity(0.35 + 0.3 * Double(beat)), .clear]), center: hub, startRadius: 0, endRadius: inner * 1.6))
            var glow = context
            glow.blendMode = .plusLighter
            glow.opacity = 0.16
            for i in 0..<bars {
                let k = i < half ? i : bars - 1 - i
                let level = (levels[max(k - 1, 0)] + 2 * levels[k] + levels[min(k + 1, half - 1)]) / 4
                let angle = Double.pi / 2 + 2 * Double.pi * (Double(i) + 0.5) / Double(bars)
                let way = CGPoint(x: cos(angle), y: sin(angle))
                let end = inner + width + reach * level
                var spoke = Path()
                spoke.move(to: CGPoint(x: hub.x + way.x * inner, y: hub.y + way.y * inner))
                spoke.addLine(to: CGPoint(x: hub.x + way.x * end, y: hub.y + way.y * end))
                if !Effects.lighter { glow.stroke(spoke, with: shading, style: StrokeStyle(lineWidth: width * 3, lineCap: .round)) }
                context.stroke(spoke, with: shading, style: StrokeStyle(lineWidth: width, lineCap: .round))
            }
            let cover = side * 0.25 * (1 + 0.03 * beat)
            let corner = CGPoint(x: hub.x - cover, y: hub.y - cover)
            if let image {
                drawCover(context, image, hub: hub, radius: cover)
            } else {
                context.fill(circle(hub, cover), with: .linearGradient(Gradient(colors: [colors[0], colors[1]]), startPoint: corner, endPoint: CGPoint(x: hub.x + cover, y: hub.y + cover)))
            }
            context.fill(circle(hub, cover), with: .linearGradient(Gradient(colors: [.white.opacity(0.16), .clear]), startPoint: corner, endPoint: hub))
            var rim = context
            rim.opacity = 0.85
            rim.stroke(circle(hub, cover), with: shading, lineWidth: 1.5)
        }
    }
}

private final class StarField {
    let clock = LookClock()
    var angles: [Double]
    var depths: [Double] // 0 in the middle, 1 at the edge
    var usual: Double = -1 // the bass over the last second or so; -1 until there is some

    init(count: Int) {
        angles = (0..<count).map { _ in Double.random(in: 0..<(2 * .pi)) }
        depths = (0..<count).map { _ in Double.random(in: 0..<1) }
    }
}

/// Flying through stars: they drift out of a nebula in the cover's colours, and streak past when a kick stands out.
private struct Stars: View {
    let colors: [Color]
    @State private var field = StarField(count: Effects.lighter ? 80 : 150)

    var body: some View {
        let tints = colors.map { Color(uiColor: UIColor($0).mixed(towards: .white, amount: 0.78)) }
        LiveCanvas(fps: 60) { context, size in
            let beat = Double(Spectrum.shared.bass())
            let step = field.clock.tick()
            let t = field.clock.seconds
            let side = min(size.width, size.height)
            let hub = CGPoint(x: size.width / 2, y: size.height / 2)
            let nebula = side * (0.36 + 0.08 * CGFloat(beat))
            context.fill(circle(hub, nebula), with: .radialGradient(Gradient(colors: [colors[0].opacity(0.32 + 0.3 * beat), colors[1].opacity(0.08), .clear]), center: hub, startRadius: 0, endRadius: nebula))
            // A steady bass line only sets the pace; a kick standing out above it surges into warp. Measured against the
            // song's own usual bass, so quiet and loud recordings both do it, from the first sound, not the silence before.
            if field.usual < 0 {
                if beat > 0.05 { field.usual = beat }
            } else {
                field.usual += (beat - field.usual) * min(1, step / 1.2)
            }
            let rise = field.usual < 0 ? 0 : min(max((beat - field.usual - 0.05) / 0.3, 0), 1)
            let surge = rise * rise
            let speed = 0.12 + 0.3 * max(field.usual, 0) + 1.4 * surge
            let reach = max(size.width, size.height) * 0.72
            for i in 0..<field.depths.count {
                field.depths[i] += step * speed * (0.35 + field.depths[i]) // quicker as they come closer
                if field.depths[i] > 1 {
                    field.depths[i] = 0.03 + Double.random(in: 0..<0.05)
                    field.angles[i] = Double.random(in: 0..<(2 * .pi))
                }
                let depth = field.depths[i]
                let way = CGPoint(x: cos(field.angles[i]), y: sin(field.angles[i]))
                let far = CGFloat(depth * depth) * reach // squared, so they gather in the distance like real perspective
                let trail = far * 0.32 * CGFloat(surge) // points of light, streaking only on the surge
                let radius = 0.5 + 1.8 * CGFloat(depth)
                let twinkle = Effects.lighter ? 1 : 0.7 + 0.3 * sin(t * 4 + Double(i) * 1.7)
                let tint = tints[i % tints.count].opacity(min(max((depth - 0.04) * 2.2, 0), 1) * twinkle) // born faint in the middle
                let tip = CGPoint(x: hub.x + way.x * far, y: hub.y + way.y * far)
                if trail < radius * 1.5 {
                    context.fill(circle(tip, radius), with: .color(tint))
                } else {
                    var streak = Path()
                    streak.move(to: CGPoint(x: hub.x + way.x * (far - trail), y: hub.y + way.y * (far - trail)))
                    streak.addLine(to: tip)
                    context.stroke(streak, with: .color(tint), style: StrokeStyle(lineWidth: radius * 2, lineCap: .round))
                }
            }
        }
    }
}

private final class BarPeaks {
    let clock = LookClock()
    var peaks: [CGFloat]

    init(count: Int) { peaks = [CGFloat](repeating: 0, count: count) }
}

/// A skyline of bars on a glossy floor, each with a cap that hangs on at its peak and then drops.
private struct Bars: View {
    let colors: [Color]
    @State private var memory = BarPeaks(count: Effects.lighter ? 28 : 40)

    var body: some View {
        LiveCanvas(fps: 60) { context, size in
            let step = CGFloat(memory.clock.tick())
            let count = memory.peaks.count
            let raw = (0..<count).map { CGFloat(Spectrum.shared.band($0, of: count)) }
            let floor = size.height * 0.64
            let tallest = size.height * 0.5
            let left = size.width * 0.05
            let slot = (size.width - 2 * left) / CGFloat(count)
            let width = slot * 0.62
            let top = Color(uiColor: UIColor(colors[1]).mixed(towards: .white, amount: 0.35))
            let paint = GraphicsContext.Shading.linearGradient(Gradient(colors: [top, colors[1], colors[0]]), startPoint: CGPoint(x: 0, y: floor - tallest), endPoint: CGPoint(x: 0, y: floor))
            let mirror = GraphicsContext.Shading.linearGradient(Gradient(colors: [colors[0].opacity(0.32), .clear]), startPoint: CGPoint(x: 0, y: floor), endPoint: CGPoint(x: 0, y: floor + tallest * 0.45))
            var baseline = Path()
            baseline.move(to: CGPoint(x: left, y: floor + 1))
            baseline.addLine(to: CGPoint(x: size.width - left, y: floor + 1))
            context.stroke(baseline, with: .color(.white.opacity(0.12)), lineWidth: 1)
            var glow = context
            glow.blendMode = .plusLighter
            glow.opacity = 0.12
            for i in 0..<count {
                let level = (raw[max(i - 1, 0)] + 2 * raw[i] + raw[min(i + 1, count - 1)]) / 4
                let height = max(width, tallest * level)
                let x = left + slot * CGFloat(i) + (slot - width) / 2
                if !Effects.lighter {
                    glow.fill(Path(roundedRect: CGRect(x: x - width * 0.6, y: floor - height - width * 0.3, width: width * 2.2, height: height + width * 0.3), cornerRadius: width), with: paint)
                }
                context.fill(Path(roundedRect: CGRect(x: x, y: floor - height, width: width, height: height), cornerRadius: width / 2), with: paint)
                context.fill(Path(roundedRect: CGRect(x: x, y: floor + 3, width: width, height: height * 0.45), cornerRadius: width / 2), with: mirror)
                memory.peaks[i] = max(memory.peaks[i] - step * 0.45, level)
                let cap = CGRect(x: x, y: floor - tallest * memory.peaks[i] - width * 0.9, width: width, height: width * 0.45)
                context.fill(Path(roundedRect: cap, cornerRadius: width * 0.22), with: .color(.white.opacity(0.85)))
            }
        }
    }
}

private final class WaveState {
    let clock = LookClock()
    var phases = [Double](repeating: 0, count: 4)
}

/// Ribbons of light flowing across the stage, each following its own part of the music, tapering off at the edges.
private struct Waves: View {
    let colors: [Color]
    @State private var flow = WaveState()

    var body: some View {
        LiveCanvas(fps: 60) { context, size in
            let beat = Double(Spectrum.shared.bass())
            let step = flow.clock.tick()
            let ribbons = Effects.lighter ? 3 : 4
            let points = Effects.lighter ? 40 : 64
            let middle = size.height / 2
            let side = min(size.width, size.height)
            for k in 0..<ribbons {
                var level: Float = 0 // its share of the music: the bass for the first, then up the scale
                for part in 0..<4 { level = max(level, Spectrum.shared.band(k * 4 + part, of: 16)) }
                flow.phases[k] += step * (1.1 + 0.5 * Double(k)) * (0.5 + 2.2 * beat) * (k % 2 == 0 ? 1 : -1)
                let amplitude = side * 0.26 * (0.12 + CGFloat(level)) * (1 - 0.12 * CGFloat(k))
                let waves = 1.3 + 0.45 * Double(k)
                let phase = flow.phases[k]
                let line = (0..<points).map { i -> CGPoint in
                    let x = Double(i) / Double(points - 1)
                    let taper = pow(max(sin(Double.pi * x), 0), 1.6) // sin(π) comes out a hair below 0, and a power of that is NaN
                    let y = sin(2 * Double.pi * waves * x + phase) + 0.35 * sin(2 * Double.pi * waves * 2.1 * x - phase * 1.3 + Double(k))
                    return CGPoint(x: size.width * CGFloat(x), y: middle + CGFloat(taper * y) * amplitude)
                }
                let a = colors[k % colors.count], b = colors[(k + 1) % colors.count]
                let shading = GraphicsContext.Shading.linearGradient(Gradient(colors: [b.opacity(0), a, b, a.opacity(0)]), startPoint: .zero, endPoint: CGPoint(x: size.width, y: 0))
                lightLine(context, smoothLine(line), shading, width: 2.4 - 0.35 * CGFloat(k), glow: !Effects.lighter, opacity: 1 - 0.15 * Double(k))
            }
        }
    }
}
