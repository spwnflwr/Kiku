import Observation
import SwiftUI
import UIKit

extension Color {
    init(hex: UInt32, alpha: Double = 1) {
        self.init(
            .sRGB,
            red: Double(hex >> 16 & 0xFF) / 255,
            green: Double(hex >> 8 & 0xFF) / 255,
            blue: Double(hex & 0xFF) / 255,
            opacity: alpha
        )
    }

    static let kikuBg = Color(hex: 0x0D0D0F) // logo panel colour
    static let kikuGreen = Color(hex: 0x1ED760)
    static let kikuSubtle = Color(hex: 0xA7A7AD)
    static let kikuDanger = Color(hex: 0xE5484D)
    static let kikuDefaultArt = Color(hex: 0x4A3F6B)
    static let kikuAmber = Color(hex: 0xFFB74D)
    static let kikuSky = Color(hex: 0x4FC3F7)
    static let kikuSheet = Color(hex: 0x1A1A20)
    // the accent, follows the song like windows + android. read it in a body so it updates
    static var kikuAccent: Color { AppUI.shared.accent }
    // switches. their knob is always white so a white accent hid it, go grey instead
    static var kikuSwitch: Color { AppUI.shared.accent == .white ? Color(white: 0.6) : AppUI.shared.accent }

    func darkened(_ amount: Double) -> Color {
        Color(uiColor: UIColor(self).mixed(towards: .black, amount: CGFloat(amount)))
    }
}

extension UIColor {
    func mixed(towards other: UIColor, amount: CGFloat) -> UIColor {
        var r1: CGFloat = 0, g1: CGFloat = 0, b1: CGFloat = 0, a1: CGFloat = 0
        var r2: CGFloat = 0, g2: CGFloat = 0, b2: CGFloat = 0, a2: CGFloat = 0
        getRed(&r1, green: &g1, blue: &b1, alpha: &a1)
        other.getRed(&r2, green: &g2, blue: &b2, alpha: &a2)
        return UIColor(red: r1 + (r2 - r1) * amount, green: g1 + (g2 - g1) * amount, blue: b1 + (b2 - b1) * amount, alpha: a1)
    }
}

// MARK: - Liquid glass

let glassRim = LinearGradient(
    stops: [
        .init(color: Color.white.opacity(0.55), location: 0),
        .init(color: Color.white.opacity(0.08), location: 0.4),
        .init(color: Color.white.opacity(0.05), location: 0.7),
        .init(color: Color.white.opacity(0.3), location: 1),
    ],
    startPoint: .topLeading,
    endPoint: .bottomTrailing
)

private let glassSheen = LinearGradient(
    stops: [
        .init(color: Color.white.opacity(0.16), location: 0),
        .init(color: .clear, location: 0.45),
        .init(color: .clear, location: 0.85),
        .init(color: Color.white.opacity(0.06), location: 1),
    ],
    startPoint: .top,
    endPoint: .bottom
)

// liquid glass, real on ios 26, fake before
private struct LiquidGlass<GlassShape: InsettableShape>: ViewModifier {
    let shape: GlassShape
    let tint: Color?

    func body(content: Content) -> some View {
        if Effects.lighter {
            materialGlass(content, blur: false) // no blur
        } else {
            #if compiler(>=6.2)
            if #available(iOS 26, *) {
                content.glassEffect(Glass.regular.tint(tint), in: shape)
            } else {
                materialGlass(content)
            }
            #else
            materialGlass(content)
            #endif
        }
    }

    private func materialGlass(_ content: Content, blur: Bool = true) -> some View {
        content
            .background {
                ZStack {
                    if blur { shape.fill(.ultraThinMaterial) } else { shape.fill(Color.white.opacity(0.07)) }
                    if let tint { shape.fill(tint) }
                    shape.fill(glassSheen)
                }
            }
            .overlay(shape.strokeBorder(glassRim, lineWidth: 1))
    }
}

extension View {
    func liquidGlass(cornerRadius: CGFloat, tint: Color? = nil) -> some View {
        modifier(LiquidGlass(shape: RoundedRectangle(cornerRadius: cornerRadius, style: .continuous), tint: tint))
    }

    func liquidGlassCircle(tint: Color? = nil) -> some View {
        modifier(LiquidGlass(shape: Circle(), tint: tint))
    }

    // sheet glass pre 26
    @ViewBuilder func glassSheet() -> some View {
        if Effects.lighter {
            presentationBackground(Color.kikuBg.opacity(0.94)) // faded bg
        } else {
            if #available(iOS 26, *) {
                self
            } else {
                presentationBackground(.ultraThinMaterial)
            }
        }
    }

    // plain row
    func plainRow(top: CGFloat = 0, bottom: CGFloat = 0, horizontal: CGFloat = 16) -> some View {
        listRowInsets(EdgeInsets(top: top, leading: horizontal, bottom: bottom, trailing: horizontal))
            .listRowSeparator(.hidden)
            .listRowBackground(Color.clear)
    }
}

// MARK: - Shared state

private struct PageVisibleKey: EnvironmentKey {
    static let defaultValue = true
}

extension EnvironmentValues {
    // no anim offscreen, battery
    var pageVisible: Bool {
        get { self[PageVisibleKey.self] }
        set { self[PageVisibleKey.self] = newValue }
    }
}

// symbol missing on old ios, draws nothing, cool apple
private let libraryIcon = UIImage(systemName: "music.note.square.stack.fill") != nil ? "music.note.square.stack.fill" : "rectangle.stack.fill"

enum AppTab: Int, CaseIterable, Identifiable {
    case home, library, playlists, online

    var id: Int { rawValue }

    var label: String {
        switch self {
        case .home: return "Home"
        case .library: return "Library"
        case .playlists: return "Playlists"
        case .online: return "Online"
        }
    }

    var icon: String {
        switch self {
        case .home: return "house.fill"
        case .library: return libraryIcon
        case .playlists: return "music.note.list"
        case .online: return "globe"
        }
    }
}

// nav state
@Observable final class AppUI {
    static let shared = AppUI()

    var tab = AppTab.home
    // retap counter
    var toTop = 0
    // open from home
    var openCollection: String?
    var onlineSearch: String?
    var showNowPlaying = false
    var showSettings = false
    var showImporter = false
    var songToDelete: Song?
    var artColor = Color.kikuDefaultArt
    // white when nothing plays or the cover's grey, never green
    private(set) var accent = Color.white
    // own colour instead of the cover's, nil = follow the music
    private(set) var ownHue = UserDefaults.standard.object(forKey: "ownHue") as? Double
    @ObservationIgnored private var cover: Color?
    private(set) var toast: String?
    // undo
    private(set) var undo: (() -> Void)?

    @ObservationIgnored private var toastWork: DispatchWorkItem?

    private init() {
        showAccent()
    }

    func follow(cover: Color?) {
        self.cover = cover
        showAccent()
    }

    func choose(hue: Double?, save: Bool = true) {
        ownHue = hue
        if save { UserDefaults.standard.set(hue, forKey: "ownHue") } // nil removes it
        showAccent()
    }

    private func showAccent() {
        if let ownHue { accent = readableAccent(hueColor(ownHue)) } else if let cover { accent = readableAccent(cover) } else { accent = .white }
    }

    func say(_ message: String, undo: (() -> Void)? = nil) {
        toast = message
        self.undo = undo
        toastWork?.cancel()
        let work = DispatchWorkItem { [weak self] in
            self?.toast = nil
            self?.undo = nil
        }
        toastWork = work
        DispatchQueue.main.asyncAfter(deadline: .now() + (undo == nil ? 2.5 : 5), execute: work) // longer w/ undo
    }

    func takeBack() {
        let action = undo
        toastWork?.cancel()
        toast = nil
        undo = nil
        action?()
    }

    func findOnline(_ query: String) {
        onlineSearch = query
        tab = .online
    }
}

// MARK: - Controls

// squish click
struct BounceStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.93 : 1)
            .animation(.spring(response: 0.25, dampingFraction: 0.5), value: configuration.isPressed)
    }
}

struct PillButton: View {
    let label: String
    let icon: String
    var background = Color.kikuAccent
    var foreground = Color.black
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: icon)
                Text(label).fontWeight(.semibold)
            }
            .font(.system(size: 16))
            .foregroundStyle(foreground)
            .frame(maxWidth: .infinity)
            .frame(height: 48)
            .background(background, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(BounceStyle())
        .accessibilityLabel(label)
    }
}

struct GlassPill: View {
    let label: String
    let icon: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: icon)
                Text(label).fontWeight(.semibold)
            }
            .font(.system(size: 16))
            .foregroundStyle(.white)
            .frame(maxWidth: .infinity)
            .frame(height: 48)
            .liquidGlass(cornerRadius: 16)
            .contentShape(Rectangle())
        }
        .buttonStyle(BounceStyle())
        .accessibilityLabel(label)
    }
}

struct GlassChip: View {
    let label: String
    let selected: Bool
    var count: Int?
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Text(label).font(.system(size: 14, weight: .semibold))
                if let count {
                    Text("\(count)")
                        .font(.system(size: 13))
                        .monospacedDigit()
                        .foregroundStyle(selected ? Color.black.opacity(0.6) : Color.kikuSubtle)
                }
            }
            .lineLimit(1)
            .fixedSize() // scroll not squeeze
            .foregroundStyle(selected ? Color.black : Color.white)
            .padding(.horizontal, 14)
            .frame(height: 40)
            .liquidGlass(cornerRadius: 14, tint: selected ? Color.kikuAccent : nil)
            .animation(.easeInOut(duration: 0.22), value: selected)
        }
        .buttonStyle(BounceStyle())
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

struct SearchField: View {
    @Binding var query: String
    let placeholder: String
    var onSubmit: () -> Void = {}
    @FocusState private var focused: Bool

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass").foregroundStyle(Color.kikuSubtle)
            TextField("", text: $query, prompt: Text(placeholder).foregroundStyle(Color.kikuSubtle))
                .font(.system(size: 16))
                .autocorrectionDisabled()
                .submitLabel(.search)
                .onSubmit(onSubmit)
                .accessibilityLabel(placeholder)
                .accessibilityIdentifier("search-field")
                .focused($focused)
            if !query.isEmpty {
                Button {
                    query = ""
                } label: {
                    Image(systemName: "xmark.circle.fill").foregroundStyle(Color.kikuSubtle)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Clear search")
            }
        }
        .padding(.horizontal, 14)
        .frame(height: 50)
        .liquidGlass(cornerRadius: 18)
        .contentShape(Rectangle())
        .onTapGesture { focused = true } // whole box tappable
    }
}

struct EmptyState: View {
    let message: String
    var icon = libraryIcon

    var body: some View {
        VStack(spacing: 16) {
            Image(systemName: icon).font(.system(size: 48)).foregroundStyle(Color.kikuSubtle)
            Text(message)
                .font(.system(size: 15))
                .foregroundStyle(Color.kikuSubtle)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 48)
        .padding(.horizontal, 32)
    }
}

// bg glow + reduce motion
var calmMotion: Bool { UIAccessibility.isReduceMotionEnabled || Effects.lighter }

// lighter effects
enum Effects {
    static var lighter: Bool {
        get { UserDefaults.standard.object(forKey: "lighterEffects") as? Bool ?? (ProcessInfo.processInfo.physicalMemory < 4 << 30) }
        set { UserDefaults.standard.set(newValue, forKey: "lighterEffects") }
    }
}

// rainbow slider colour, same as windows + android
func hueColor(_ hue: Double) -> Color {
    Color(hue: min(max(hue, 0), 1), saturation: 0.7, brightness: 0.9)
}

// cover colour → accent black words can sit on. greys stay white. port of Tint.readable
func readableAccent(_ color: Color) -> Color {
    var hue: CGFloat = 0, saturation: CGFloat = 0, brightness: CGFloat = 0
    UIColor(color).getHue(&hue, saturation: &saturation, brightness: &brightness, alpha: nil)
    if saturation < 0.2 || brightness < 0.12 { return .white }
    var chosen = min(max(saturation, 0.3), 0.75)
    // paler for dark blues/reds or u cant read shit
    while chosen > 0.2 && luminance(UIColor(hue: hue, saturation: chosen, brightness: 1, alpha: 1)) < 0.3 { chosen -= 0.05 }
    return Color(uiColor: UIColor(hue: hue, saturation: chosen, brightness: 1, alpha: 1))
}

private func luminance(_ color: UIColor) -> CGFloat {
    var red: CGFloat = 0, green: CGFloat = 0, blue: CGFloat = 0
    color.getRed(&red, green: &green, blue: &blue, alpha: nil)
    func linear(_ c: CGFloat) -> CGFloat { c <= 0.04045 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4) }
    return 0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue)
}

// kiku's cpu share of the whole phone, like the meter in windows' settings
enum Usage {
    private static var last: (cpu: Double, wall: Double)?

    static func sample() -> Double {
        var usage = rusage()
        getrusage(RUSAGE_SELF, &usage)
        // small steps, swift chokes on long maths
        let user = Double(usage.ru_utime.tv_sec) + Double(usage.ru_utime.tv_usec) / 1e6
        let system = Double(usage.ru_stime.tv_sec) + Double(usage.ru_stime.tv_usec) / 1e6
        let cpu = user + system
        let wall = ProcessInfo.processInfo.systemUptime
        let previous = last
        last = (cpu, wall)
        guard let previous, wall > previous.wall else { return 0 } // first one just starts the count
        let share = (cpu - previous.cpu) / (wall - previous.wall) / Double(ProcessInfo.processInfo.activeProcessorCount)
        return min(max(share, 0), 1)
    }
}

// skeleton
struct Skeleton: View {
    var cornerRadius: CGFloat = 6
    @State private var bright = false

    var body: some View {
        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
            .fill(Color.white.opacity(bright ? 0.13 : 0.05))
            .onAppear {
                guard !calmMotion else { return }
                withAnimation(.easeInOut(duration: 0.85).repeatForever()) { bright = true }
            }
    }
}

struct AppBackground: View {
    var body: some View {
        let color = AppUI.shared.artColor
        ZStack {
            LinearGradient(stops: [.init(color: color.darkened(0.35), location: 0), .init(color: .kikuBg, location: 0.5)], startPoint: .top, endPoint: .bottom)
            if !calmMotion { LiveCanvas { context, size in
                let beat = CGFloat(Spectrum.shared.bass())
                if beat > 0.02 {
                    let hub = CGPoint(x: size.width / 2, y: 0)
                    let radius = size.width * (0.8 + 0.5 * beat)
                    context.fill(
                        Path(ellipseIn: CGRect(x: hub.x - radius, y: hub.y - radius, width: radius * 2, height: radius * 2)),
                        with: .radialGradient(Gradient(colors: [color.opacity(0.6 * Double(beat)), .clear]), center: hub, startRadius: 0, endRadius: radius)
                    )
                }
            } }
        }
        .ignoresSafeArea()
        .animation(.easeInOut(duration: 0.9), value: color)
    }
}

// cover or fallback
struct ArtImage: View {
    let song: Song?
    var size = 160
    var live = false
    @State private var art: Art? = nil

    var body: some View {
        ZStack {
            if let art {
                Color.clear
                    .overlay(Image(uiImage: art.image).resizable().scaledToFill())
                    .clipped()
                    .transition(.opacity)
            } else if live {
                LiveArt().transition(.opacity)
            } else {
                ZStack {
                    LinearGradient(colors: [Color(hex: 0x3B3552), Color(hex: 0x17161C)], startPoint: .topLeading, endPoint: .bottomTrailing)
                    Image(systemName: "music.note").foregroundStyle(Color.white.opacity(0.45))
                }
                .transition(.opacity)
            }
        }
        .task(id: song?.id) {
            guard let song else {
                art = nil
                return
            }
            let loaded = await ArtStore.shared.load(song, size: size)
            withAnimation(.easeInOut(duration: 0.45)) { art = loaded }
        }
        .accessibilityHidden(true)
    }
}
