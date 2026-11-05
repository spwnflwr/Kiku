import SwiftUI

@main
struct KikuApp: App {
    init() {
        UITabBar.appearance().isHidden = true // Kiku draws its own bar
        #if DEBUG
        DebugHooks.apply()
        #endif
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .preferredColorScheme(.dark)
                .tint(Color.kikuGreen)
        }
    }
}

#if DEBUG
/// Lets a local test server and test songs stand in for the real thing. Never in release builds: it would redirect passwords.
enum DebugHooks {
    static func apply() {
        let environment = ProcessInfo.processInfo.environment
        if let server = environment["KIKU_SERVER"] { Soulseek.shared.useServer(server) }
        if let folder = environment["KIKU_SEED_DIR"], let names = try? FileManager.default.contentsOfDirectory(atPath: folder) {
            for name in names {
                let source = URL(fileURLWithPath: folder).appendingPathComponent(name)
                let target = Files.music.appendingPathComponent(name)
                if !FileManager.default.fileExists(atPath: target.path) { try? FileManager.default.copyItem(at: source, to: target) }
            }
        }
    }
}
#endif

struct RootView: View {
    @State private var splashDone = false
    @AppStorage("name") private var name = ""

    var body: some View {
        ZStack {
            Color.kikuBg.ignoresSafeArea()
            if !splashDone {
                LogoSplash {
                    withAnimation(.easeOut(duration: 0.6)) { splashDone = true }
                }
                .transition(.opacity.combined(with: .scale(scale: 1.3)))
            } else if name.isEmpty {
                NameScreen { name = $0 }
                    .transition(.opacity)
            } else {
                MainScreen()
                    .transition(.opacity.combined(with: .scale(scale: 0.94)))
            }
        }
        .animation(.easeOut(duration: 0.5), value: name.isEmpty)
    }
}

/// First launch only (the name stays on this device).
private struct NameScreen: View {
    let onDone: (String) -> Void
    @State private var name = ""
    @FocusState private var focused: Bool

    var body: some View {
        let ready = !name.trimmed.isEmpty
        VStack(spacing: 0) {
            LogoMark().frame(width: 76)
            Text("Welcome to Kiku")
                .font(.system(size: 26, weight: .bold))
                .padding(.top, 40)
            Text("What's your name?")
                .font(.system(size: 16))
                .foregroundStyle(Color.kikuSubtle)
                .padding(.top, 8)
            TextField("Your name", text: Binding(get: { name }, set: { name = String($0.prefix(30)) }))
                .textInputAutocapitalization(.words)
                .submitLabel(.done)
                .focused($focused)
                .padding(.horizontal, 16)
                .frame(height: 54)
                .liquidGlass(cornerRadius: 14)
                .contentShape(Rectangle())
                .onTapGesture { focused = true } // the whole box, not only the line of text in its middle
                .padding(.top, 24)
                .onSubmit { if ready { onDone(name.trimmed) } }
                .accessibilityIdentifier("name-field")
            PillButton(
                label: "Continue", icon: "arrow.right",
                background: ready ? .kikuGreen : Color.white.opacity(0.1),
                foreground: ready ? .black : .white
            ) {
                if ready { onDone(name.trimmed) }
            }
            .padding(.top, 16)
        }
        .padding(32)
    }
}

// MARK: - The app's main screen

struct MainScreen: View {
    @Bindable private var ui = AppUI.shared
    @Environment(\.scenePhase) private var scenePhase

    private var player: Player { .shared }
    private var library: MusicLibrary { .shared }

    var body: some View {
        ZStack {
            pages
                .safeAreaInset(edge: .bottom, spacing: 0) { bottomBars }
                .ignoresSafeArea(.keyboard, edges: .bottom)
            if ui.showNowPlaying, let song = player.current {
                NowPlayingView(song: song)
                    .transition(.move(edge: .bottom))
                    .zIndex(1)
            }
            if let toast = ui.toast {
                VStack {
                    Spacer()
                    Text(toast)
                        .font(.system(size: 14, weight: .medium))
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .liquidGlass(cornerRadius: 16)
                        .padding(.bottom, 170)
                }
                .transition(.opacity)
                .zIndex(2)
                .allowsHitTesting(false)
            }
        }
        .animation(.spring(response: 0.5, dampingFraction: 0.9), value: ui.showNowPlaying)
        .animation(.easeInOut(duration: 0.25), value: ui.toast)
        .sheet(isPresented: $ui.showSettings) { SettingsSheet() }
        .fileImporter(isPresented: $ui.showImporter, allowedContentTypes: [.audio], allowsMultipleSelection: true) { result in
            if case let .success(urls) = result { library.importFiles(urls) }
        }
        .onOpenURL { library.importFiles([$0]) }
        .alert("Delete this song?", isPresented: deleting, presenting: ui.songToDelete) { song in
            Button("Delete", role: .destructive) {
                if !library.delete(song) { ui.say("Couldn't delete this song") }
            }
            Button("Keep it", role: .cancel) {}
        } message: { song in
            Text("“\(song.title)” will be permanently deleted from this device. It can't be restored.")
        }
        .alert("Arrange your music by genre?", isPresented: askingAboutGenres) {
            Button("Arrange") { GenreSorter.shared.answer(arrange: true) }
            Button("Not now", role: .cancel) { GenreSorter.shared.answer(arrange: false) }
        } message: {
            Text("Kiku will sort your songs into genres like Pop and Rock. It reads each file's details first, then looks up the rest online by title and artist.")
        }
        .task { library.reload() }
        .task(id: "\(library.songs?.count ?? -1)|\(GenreSorter.shared.arranged)") {
            if GenreSorter.shared.arranged, let songs = library.songs { await GenreSorter.shared.fillIn(songs) }
        }
        .task(id: player.current?.id) {
            guard let song = player.current else {
                ui.artColor = .kikuDefaultArt
                return
            }
            let art = await ArtStore.shared.load(song, size: 1024)
            withAnimation(.easeInOut(duration: 0.9)) { ui.artColor = art?.color ?? .kikuDefaultArt }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { library.reload() } // picks up songs added through the Files app
        }
        .onChange(of: ui.tab) { _, _ in
            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        }
        .onChange(of: player.current?.id) { _, id in
            if id == nil { ui.showNowPlaying = false }
        }
    }

    private var deleting: Binding<Bool> {
        Binding(get: { ui.songToDelete != nil }, set: { if !$0 { ui.songToDelete = nil } })
    }

    private var askingAboutGenres: Binding<Bool> {
        Binding(
            get: { !GenreSorter.shared.asked && ui.tab == .library && !ui.showNowPlaying && (library.songs?.count ?? 0) >= 2 },
            set: { _ in }
        )
    }

    /// A real tab view underneath, because it keeps each page's place while taking the others fully off the screen, out
    /// of reach of screen readers. Kiku draws its own bar, so the system's stays hidden.
    private var pages: some View {
        TabView(selection: $ui.tab) {
            ForEach(AppTab.allCases) { page in
                Group {
                    switch page {
                    case .library: LibraryView()
                    case .playlists: PlaylistsView()
                    case .online: OnlineView()
                    }
                }
                .modifier(PageReveal(page: page))
                .environment(\.pageVisible, ui.tab == page)
                .toolbar(.hidden, for: .tabBar)
                .tag(page)
            }
        }
    }

    private var bottomBars: some View {
        VStack(spacing: 0) {
            if let song = player.current {
                MiniPlayer(song: song)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }
            BottomNav()
        }
        .background {
            // Liquid glass is so clear that words in the list would read straight through it. They fade out behind it instead.
            LinearGradient(
                stops: [.init(color: .clear, location: 0), .init(color: Color.kikuBg.opacity(0.98), location: 0.35)],
                startPoint: .top, endPoint: .bottom
            )
            .padding(.top, -36)
            .ignoresSafeArea(edges: .bottom)
            .allowsHitTesting(false)
        }
        .animation(.spring(response: 0.4, dampingFraction: 0.85), value: player.current == nil)
    }
}

/// The old page is gone before the new one appears, so two pages' words never show on top of each other, and a small
/// slide shows which way you went.
private struct PageReveal: ViewModifier {
    let page: AppTab
    @State private var revealed = false

    func body(content: Content) -> some View {
        content
            .offset(x: revealed ? 0 : (page.rawValue > AppUI.shared.previousTab.rawValue ? 40 : -40))
            .opacity(revealed ? 1 : 0)
            .onAppear {
                withAnimation(.timingCurve(0.16, 1, 0.3, 1, duration: 0.36)) { revealed = true }
            }
            .onDisappear { revealed = false }
    }
}

/// The floating glass bar for moving between pages. A soft pill glides to whichever one is open.
private struct BottomNav: View {
    @Namespace private var pill

    var body: some View {
        let ui = AppUI.shared
        HStack(spacing: 0) {
            ForEach(AppTab.allCases) { item in
                let selected = ui.tab == item
                Button {
                    withAnimation(.spring(response: 0.35, dampingFraction: 0.72)) { ui.tab = item }
                } label: {
                    VStack(spacing: 2) {
                        Image(systemName: item.icon).font(.system(size: 20))
                        Text(item.label).font(.system(size: 11, weight: .semibold))
                    }
                    .foregroundStyle(selected ? Color.kikuGreen : Color.white.opacity(0.72))
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background {
                        if selected {
                            RoundedRectangle(cornerRadius: 18, style: .continuous)
                                .fill(Color.kikuGreen.opacity(0.16))
                                .padding(6)
                                .matchedGeometryEffect(id: "pill", in: pill)
                        }
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(item.label)
                .accessibilityIdentifier("tab-\(item.label)")
                .accessibilityAddTraits(selected ? .isSelected : [])
            }
        }
        .frame(height: 64)
        .liquidGlass(cornerRadius: 24)
        .padding(.horizontal, 8)
        .padding(.bottom, 6)
    }
}

private struct MiniPlayer: View {
    let song: Song

    var body: some View {
        let player = Player.shared
        ZStack(alignment: .bottom) {
            SpectrumBars(bars: spectrumBands, color: Color.white.opacity(0.09))
            HStack(spacing: 12) {
                ArtImage(song: song, live: true)
                    .frame(width: 46, height: 46)
                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(song.title).font(.system(size: 14, weight: .semibold)).lineLimit(1)
                    Text(song.artist).font(.system(size: 12)).foregroundStyle(Color.white.opacity(0.7)).lineLimit(1)
                }
                .id(song.id)
                .transition(.opacity.combined(with: .offset(y: 8)))
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityIdentifier("mini-player")
                Button {
                    player.togglePlay()
                } label: {
                    Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                        .contentTransition(.symbolEffect(.replace))
                        .font(.system(size: 24))
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(player.isPlaying ? "Pause" : "Play")
                Button {
                    player.next()
                } label: {
                    Image(systemName: "forward.fill")
                        .font(.system(size: 22))
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Next")
            }
            .padding(.horizontal, 8)
            .frame(maxHeight: .infinity)
            TimelineView(.periodic(from: .now, by: 0.25)) { _ in
                GeometryReader { geometry in
                    let duration = player.duration
                    let fraction = duration > 0 ? min(player.position / duration, 1) : 0
                    ZStack(alignment: .leading) {
                        Capsule().fill(Color.white.opacity(0.2))
                        Capsule().fill(Color.white).frame(width: geometry.size.width * fraction)
                    }
                }
                .frame(height: 2)
                .padding(.horizontal, 18)
                .padding(.bottom, 2)
            }
            .allowsHitTesting(false)
            .accessibilityHidden(true)
        }
        .frame(height: 66)
        .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
        .liquidGlass(cornerRadius: 22, tint: AppUI.shared.artColor.darkened(0.45).opacity(0.5))
        .contentShape(Rectangle())
        .onTapGesture { AppUI.shared.showNowPlaying = true }
        .animation(.easeInOut(duration: 0.3), value: song.id)
        .padding(.horizontal, 8)
        .padding(.vertical, 6)
    }
}

// MARK: - Settings

private struct SettingsSheet: View {
    @AppStorage("name") private var name = ""
    @State private var signingOut = false
    @State private var showAbout = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                row("person.fill", "Your name: \(name)") {
                    dismiss()
                    name = ""
                }
                row("square.and.arrow.down", "Import songs from Files") {
                    dismiss()
                    AppUI.shared.showImporter = true
                }
                Toggle(isOn: Binding(
                    get: { DailyMusic.shared.turnedOn },
                    set: { if $0 { DailyMusic.shared.turnOn() } else { DailyMusic.shared.hide() } }
                )) {
                    toggleLabel("sun.max.fill", "Music of the Day", "A song for today's weather and your country")
                }
                .plainRow(top: 8, bottom: 8, horizontal: 24)
                Toggle(isOn: Binding(
                    get: { GenreSorter.shared.arranged },
                    set: { GenreSorter.shared.answer(arrange: $0) }
                )) {
                    toggleLabel("square.on.circle.fill", "Arrange by genre", "Looks up genres your files don't name online")
                }
                .plainRow(top: 8, bottom: 8, horizontal: 24)
                if let account = Soulseek.shared.account {
                    row("rectangle.portrait.and.arrow.right", "Sign out of Online (\(account))") { signingOut = true }
                }
                row("info.circle.fill", "About Kiku") { showAbout = true }
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.inline)
            .sheet(isPresented: $showAbout) { AboutSheet() }
            .alert("Sign out?", isPresented: $signingOut) {
                Button("Sign out", role: .destructive) { Soulseek.shared.signOut() }
                Button("Stay signed in", role: .cancel) {}
            } message: {
                Text("If Kiku created this account, its password exists only on this phone, so signing out loses the account for good. You can always create a new one.")
            }
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .glassSheet()
    }

    private func row(_ icon: String, _ label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 16) {
                Image(systemName: icon).frame(width: 24)
                Text(label).font(.system(size: 16, weight: .medium))
                Spacer(minLength: 0)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .plainRow(top: 12, bottom: 12, horizontal: 24)
    }

    private func toggleLabel(_ icon: String, _ title: String, _ detail: String) -> some View {
        HStack(spacing: 16) {
            Image(systemName: icon).frame(width: 24)
            VStack(alignment: .leading, spacing: 1) {
                Text(title).font(.system(size: 16, weight: .medium))
                Text(detail).font(.system(size: 12)).foregroundStyle(Color.kikuSubtle)
            }
        }
    }
}

private struct AboutSheet: View {
    var body: some View {
        VStack(spacing: 18) {
            LogoMark().frame(width: 56)
            Text("Kiku").font(.system(size: 24, weight: .bold))
            Text("Made by hyewonn777")
            Text("Free and open source under the MIT License.")
            Text("Lyrics come from LRCLIB and are saved in Kiku's Lyrics folder, in the Files app. Downloaded music goes in its Music folder.")
            Text("Weather data by Open-Meteo.com. Charts and genres from Apple's iTunes.")
        }
        .font(.system(size: 15))
        .multilineTextAlignment(.center)
        .padding(28)
        .presentationDetents([.medium])
        .presentationDragIndicator(.visible)
        .glassSheet()
    }
}
