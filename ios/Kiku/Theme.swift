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

    static let kikuBg = Color(hex: 0x0D0D0F) // the logo's panel colour
    static let kikuGreen = Color(hex: 0x1ED760)
    static let kikuSubtle = Color(hex: 0xA7A7AD)
    static let kikuDanger = Color(hex: 0xE5484D)
    static let kikuDefaultArt = Color(hex: 0x4A3F6B)
    static let kikuAmber = Color(hex: 0xFFB74D)
    static let kikuSky = Color(hex: 0x4FC3F7)
    static let kikuSheet = Color(hex: 0x1A1A20)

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

/// Liquid glass: Apple's real material on iOS 26, and before that a live blur with a bright rim and a soft sheen along
/// its top, so it still reads as curved glass catching the light.
private struct LiquidGlass<GlassShape: InsettableShape>: ViewModifier {
    let shape: GlassShape
    let tint: Color?

    func body(content: Content) -> some View {
        if Effects.lighter {
            materialGlass(content, blur: false) // still see-through, without the live blur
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

    /// Sheets are real glass by themselves on iOS 26. Before that they'd be solid without this.
    @ViewBuilder func glassSheet() -> some View {
        if Effects.lighter {
            presentationBackground(Color.kikuBg.opacity(0.94)) // the content behind faded, not blurred
        } else {
            if #available(iOS 26, *) {
                self
            } else {
                presentationBackground(.ultraThinMaterial)
            }
        }
    }

    /// A list row with nothing around it: the page's background shows through, and the row is drawn edge to edge.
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
    /// Pages that aren't showing shouldn't spend battery animating.
    var pageVisible: Bool {
        get { self[PageVisibleKey.self] }
        set { self[PageVisibleKey.self] = newValue }
    }
}

/// Apple's stack-with-a-note symbol doesn't exist on the oldest iOS versions Kiku runs on, and a missing symbol draws nothing.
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

/// What's open on screen, shared by everything that can change it.
@Observable final class AppUI {
    static let shared = AppUI()

    var tab = AppTab.home
    /// Goes up each time the open tab is tapped again, asking its page to go back to the top.
    var toTop = 0
    /// A playlist ("p:" and its id) or genre ("g:" and its name) picked on Home, for the Playlists page to open.
    var openCollection: String?
    var onlineSearch: String?
    var showNowPlaying = false
    var showSettings = false
    var showImporter = false
    var songToDelete: Song?
    var artColor = Color.kikuDefaultArt
    private(set) var toast: String?
    /// Takes back what the toast says was just done, such as a song taken out of a playlist by mistake.
    private(set) var undo: (() -> Void)?

    @ObservationIgnored private var toastWork: DispatchWorkItem?

    private init() {}

    func say(_ message: String, undo: (() -> Void)? = nil) {
        toast = message
        self.undo = undo
        toastWork?.cancel()
        let work = DispatchWorkItem { [weak self] in
            self?.toast = nil
            self?.undo = nil
        }
        toastWork = work
        DispatchQueue.main.asyncAfter(deadline: .now() + (undo == nil ? 2.5 : 5), execute: work) // longer with something to take back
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

/// Apple-style squish on press.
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
    var background = Color.kikuGreen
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
            .fixedSize() // a narrow screen scrolls the row rather than squeezing a chip until its number breaks
            .foregroundStyle(selected ? Color.black : Color.white)
            .padding(.horizontal, 14)
            .frame(height: 40)
            .liquidGlass(cornerRadius: 14, tint: selected ? Color.kikuGreen : nil)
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
        .onTapGesture { focused = true } // the whole box, not only the line of text in its middle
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

/// The colour of what's playing washes down from the top, and swells with the bass.
/// Whether the phone asks for fewer animations (Reduce Motion), as people do on slow phones and when motion bothers them.
/// Kiku then stops what moves on its own every frame: the glow behind the pages, the pulsing cover, the turning background.
/// The visualizer still moves, since showing it is a choice.
var calmMotion: Bool { UIAccessibility.isReduceMotionEnabled || Effects.lighter }

/// Lighter effects, for slower phones: no live blur behind the glass, nothing moving on its own, and the visualizer drawn
/// half as often. On by itself on phones with less than 4 GB of memory; Settings can change it.
enum Effects {
    static var lighter: Bool {
        get { UserDefaults.standard.object(forKey: "lighterEffects") as? Bool ?? (ProcessInfo.processInfo.physicalMemory < 4 << 30) }
        set { UserDefaults.standard.set(newValue, forKey: "lighterEffects") }
    }
}

/// A grey stand-in, shaped like what's loading, that pulses gently (or sits still with Reduce Motion on).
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

/// The cover, or when a song has none: a live visualizer if it's the song playing, otherwise a music note.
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
