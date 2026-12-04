import SwiftUI

@main
struct KikuApp: App {
    init() {
        UITabBar.appearance().isHidden = true // own bar
        #if DEBUG
        DebugHooks.apply()
        #endif
        Soulseek.shared.start() // after test server
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .preferredColorScheme(.dark)
        }
    }
}

#if DEBUG
// test server, NEVER in release or passwords go somewhere fucked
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
    @AppStorage("terms_accepted") private var accepted = false

    var body: some View {
        ZStack {
            Color.kikuBg.ignoresSafeArea()
            if !splashDone {
                LogoSplash {
                    withAnimation(.easeOut(duration: 0.6)) { splashDone = true }
                }
                .transition(.opacity.combined(with: .scale(scale: 1.3)))
            } else if !accepted {
                TermsScreen { accepted = true }
                    .transition(.opacity)
            } else if name.isEmpty {
                NameScreen { name = $0 }
                    .transition(.opacity)
            } else {
                MainScreen()
                    .transition(.opacity.combined(with: .scale(scale: 0.94)))
            }
        }
        .animation(.easeOut(duration: 0.5), value: name.isEmpty)
        .animation(.easeOut(duration: 0.5), value: accepted)
        .tint(Color.kikuAccent) // in a view body or it never hears the song change
    }
}

// info line
private struct Fact: View {
    let icon: String
    let title: String
    let detail: String

    var body: some View {
        HStack(alignment: .top, spacing: 14) {
            Image(systemName: icon)
                .font(.system(size: 18))
                .foregroundStyle(Color.kikuAccent)
                .frame(width: 24)
                .padding(.top, 2)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.system(size: 15, weight: .semibold))
                Text(detail).font(.system(size: 13)).foregroundStyle(Color.kikuSubtle)
            }
            Spacer(minLength: 0)
        }
    }
}

// first run
private struct TermsScreen: View {
    let onAccept: () -> Void
    @State private var useLocation = DailyMusic.shared.turnedOn
    @State private var reading = false

    var body: some View {
        VStack(spacing: 0) {
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    LogoMark().frame(width: 52)
                    Text("Before you start")
                        .font(.system(size: 28, weight: .bold))
                        .tracking(-0.5)
                        .padding(.top, 20)
                    Text("Kiku is a free, open-source personal project made by one person. There's no company behind it, and it comes with no warranty.")
                        .font(.system(size: 15))
                        .foregroundStyle(Color.kikuSubtle)
                        .padding(.top, 8)
                    VStack(alignment: .leading, spacing: 16) {
                        Fact(icon: "hand.raised.fill", title: "You're responsible for your use of it", detail: "Use it at your own risk. Only download or share music you have the right to. The laws where you live apply.")
                        Fact(icon: "globe", title: "Online music comes from strangers", detail: "Kiku doesn't host or check what people share. Other people can see your IP address, and nothing on that network is encrypted.")
                        Fact(icon: "exclamationmark.shield.fill", title: "No check catches everything", detail: "Kiku refuses files that aren't real audio, but that isn't a virus scan and it can't promise a file is safe.")
                        Fact(icon: "square.and.arrow.up", title: "Sharing stays off", detail: "Nothing on your phone is shared unless you turn it on in Settings, and Kiku explains what that means first.")
                    }
                    .padding(16)
                    .liquidGlass(cornerRadius: 22)
                    .padding(.top, 18)
                    Toggle(isOn: $useLocation) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Use my location").font(.system(size: 16, weight: .medium))
                            Text("For Music of the Day: a song for today's weather. Your location is rounded to about 10 km and never saved. Change it any time in Settings.")
                                .font(.system(size: 12))
                                .foregroundStyle(Color.kikuSubtle)
                        }
                    }
                    .tint(Color.kikuSwitch)
                    .padding(16)
                    .liquidGlass(cornerRadius: 22)
                    .padding(.top, 10)
                    Button("Read the full terms and privacy notice") { reading = true }
                        .font(.system(size: 15, weight: .medium))
                        .padding(.top, 14)
                }
                .padding(.horizontal, 24)
                .padding(.top, 28)
                .padding(.bottom, 12)
            }
            PillButton(label: "Agree and continue", icon: "arrow.right") {
                if useLocation && !DailyMusic.shared.turnedOn { DailyMusic.shared.turnOn() }
                if !useLocation && DailyMusic.shared.turnedOn { DailyMusic.shared.hide() }
                onAccept()
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 12)
        }
        .sheet(isPresented: $reading) { TermsSheet() }
    }
}

// same docs as repo
private struct TermsSheet: View {
    var body: some View { DocumentSheet(files: [("TERMS", "md"), ("PRIVACY", "md")]) }
}

// docs viewer
struct DocumentSheet: View {
    private let lines: [String]

    init(files: [(String, String)]) {
        lines = files.flatMap { file -> [String] in
            let (name, kind) = file
            guard let url = Bundle.main.url(forResource: name, withExtension: kind), let text = try? String(contentsOf: url, encoding: .utf8) else { return [] }
            if kind != "txt" { return text.components(separatedBy: "\n") }
            let paragraphs = text.trimmed
                .replacingOccurrences(of: "\n[ \t]*\n", with: "\u{1}", options: .regularExpression)
                .components(separatedBy: "\u{1}")
                .map { $0.components(separatedBy: "\n").map { $0.trimmed }.joined(separator: " ") }
            guard let first = paragraphs.first else { return [] }
            return ["# " + first] + paragraphs.dropFirst().flatMap { [$0, ""] }
        }
    }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                ForEach(Array(lines.enumerated()), id: \.offset) { _, line in
                    row(line).frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            .padding(24)
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
        .glassSheet()
    }

    @ViewBuilder private func row(_ line: String) -> some View {
        if line.hasPrefix("# ") {
            Text(String(line.dropFirst(2))).font(.system(size: 24, weight: .bold)).padding(.top, 18).padding(.bottom, 4)
        } else if line.hasPrefix("## ") {
            Text(String(line.dropFirst(3))).font(.system(size: 17, weight: .semibold)).padding(.top, 16).padding(.bottom, 4)
        } else if line.hasPrefix("- ") {
            Text("•  " + line.dropFirst(2)).font(.system(size: 14)).foregroundStyle(Color.kikuSubtle).padding(.bottom, 6)
        } else if !line.trimmed.isEmpty {
            Text(line).font(.system(size: 14)).foregroundStyle(Color.kikuSubtle).padding(.bottom, 8)
        }
    }
}

// sharing warning
private struct ShareSheet: View {
    let onAccept: () -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text("Share your downloads?").font(.system(size: 22, weight: .bold))
                Text("Some people only send music to those who share back, so this can mean fewer refusals. It helps others find songs, but doesn't make your downloads faster.")
                    .font(.system(size: 14))
                    .foregroundStyle(Color.kikuSubtle)
                    .padding(.top, 6)
                VStack(alignment: .leading, spacing: 14) {
                    Fact(icon: "folder.fill", title: "Only what Kiku downloaded", detail: "Anyone on the network can see and download the songs in Kiku's Downloads folder. Nothing else on your phone is shared.")
                    Fact(icon: "eye.fill", title: "People can see it's you", detail: "They see your online name, your IP address and the names of those songs. An IP address can show roughly where you are.")
                    Fact(icon: "lock.open.fill", title: "It isn't encrypted", detail: "This network has no encryption, so your internet provider can see what you send. Only a VPN hides that.")
                    Fact(icon: "hand.raised.fill", title: "What you share is on you", detail: "Only share music you have the right to. Sharing copyrighted music without permission is against the law in many countries, and people have been sued for it.")
                    Fact(icon: "wifi", title: "Wi-Fi only", detail: "One upload at a time, and only while Kiku is open or playing music. Turn it off in Settings whenever you like.")
                }
                .padding(.top, 16)
                HStack(spacing: 10) {
                    GlassPill(label: "Keep it off", icon: "xmark") { dismiss() }
                    PillButton(label: "Share", icon: "square.and.arrow.up") {
                        onAccept()
                        dismiss()
                    }
                    .accessibilityIdentifier("confirm-share")
                }
                .padding(.top, 20)
            }
            .padding(24)
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
        .glassSheet()
    }
}

// delete sheet
private struct DeleteSheet: View {
    let song: Song
    @Environment(\.dismiss) private var dismiss
    @State private var tint = Color.kikuDefaultArt

    var body: some View {
        VStack(spacing: 0) {
            ArtImage(song: song)
                .frame(width: 104, height: 104)
                .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                .shadow(color: .black.opacity(0.45), radius: 18, y: 8)
            Text("Delete this song?")
                .font(.system(size: 22, weight: .bold))
                .padding(.top, 16)
            Text("“\(song.title)” will be permanently deleted from this device. It can't be restored.")
                .font(.system(size: 14))
                .foregroundStyle(Color.kikuSubtle)
                .multilineTextAlignment(.center)
                .padding(.top, 6)
            HStack(spacing: 10) {
                GlassPill(label: "Keep it", icon: "xmark") { dismiss() }
                PillButton(label: "Delete", icon: "trash", background: .kikuDanger, foreground: .white) {
                    dismiss()
                    UINotificationFeedbackGenerator().notificationOccurred(.warning)
                    AppUI.shared.say(MusicLibrary.shared.delete(song) ? "Deleted “\(song.title)”" : "Couldn't delete this song")
                }
                .accessibilityIdentifier("confirm-delete")
            }
            .padding(.top, 20)
        }
        .padding(24)
        .frame(maxWidth: .infinity)
        .background {
            LinearGradient(colors: [tint.opacity(0.35), .clear], startPoint: .top, endPoint: .bottom).ignoresSafeArea()
        }
        .task {
            if let art = await ArtStore.shared.load(song, size: 160) { withAnimation(.easeInOut(duration: 0.5)) { tint = art.color } }
        }
        .presentationDetents([.height(380)])
        .presentationDragIndicator(.visible)
        .glassSheet()
    }
}

// name, local only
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
                .onTapGesture { focused = true } // whole box tappable not just the tiny text
                .padding(.top, 24)
                .onSubmit { if ready { onDone(name.trimmed) } }
                .accessibilityIdentifier("name-field")
            PillButton(
                label: "Continue", icon: "arrow.right",
                background: ready ? .kikuAccent : Color.white.opacity(0.1),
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
                    HStack(spacing: 4) {
                        Text(toast).font(.system(size: 14, weight: .medium)).lineLimit(1)
                        if ui.undo != nil {
                            Button {
                                ui.takeBack()
                            } label: {
                                Text("Undo")
                                    .font(.system(size: 14, weight: .bold))
                                    .foregroundStyle(Color.kikuAccent)
                                    .padding(.horizontal, 10)
                                    .frame(minHeight: 44)
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.leading, 16)
                    .padding(.trailing, ui.undo == nil ? 16 : 6)
                    .padding(.vertical, ui.undo == nil ? 10 : 0)
                    .liquidGlass(cornerRadius: 16)
                    .padding(.bottom, 170)
                }
                .transition(.opacity)
                .zIndex(2)
                .allowsHitTesting(ui.undo != nil) // undo only, touches pass thru
            }
        }
        .animation(.spring(response: 0.5, dampingFraction: 0.9), value: ui.showNowPlaying)
        .animation(.easeInOut(duration: 0.25), value: ui.toast)
        .sheet(isPresented: $ui.showSettings) { SettingsSheet() }
        .fileImporter(isPresented: $ui.showImporter, allowedContentTypes: [.audio], allowsMultipleSelection: true) { result in
            if case let .success(urls) = result { library.importFiles(urls) }
        }
        .onOpenURL { library.importFiles([$0]) }
        .sheet(item: $ui.songToDelete) { DeleteSheet(song: $0) }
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
                ui.follow(cover: nil)
                return
            }
            let art = await ArtStore.shared.load(song, size: 1024)
            withAnimation(.easeInOut(duration: 0.9)) {
                ui.artColor = art?.color ?? .kikuDefaultArt
                ui.follow(cover: art?.color) // accent follows the song, like the other two
            }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { library.reload() } // files app adds
        }
        .onChange(of: ui.tab) { _, _ in
            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        }
        .onChange(of: player.current?.id) { _, id in
            if id == nil { ui.showNowPlaying = false }
            if let song = player.current { History.shared.played(song) }
        }
    }

    private var askingAboutGenres: Binding<Bool> {
        Binding(
            get: { !GenreSorter.shared.asked && (ui.tab == .home || ui.tab == .library) && !ui.showNowPlaying && (library.songs?.count ?? 0) >= 2 },
            set: { _ in }
        )
    }

    // swipe pages like android
    private var pages: some View {
        TabView(selection: $ui.tab) {
            ForEach(AppTab.allCases) { page in
                Group {
                    switch page {
                    case .home: HomeView()
                    case .library: LibraryView()
                    case .playlists: PlaylistsView()
                    case .online: OnlineView()
                    }
                }
                .environment(\.pageVisible, ui.tab == page)
                .tag(page)
            }
        }
        .tabViewStyle(.page(indexDisplayMode: .never))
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
            // fade under the glass, its too clear lol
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

// nav bar
private struct BottomNav: View {
    @Namespace private var pill

    var body: some View {
        let ui = AppUI.shared
        HStack(spacing: 0) {
            ForEach(AppTab.allCases) { item in
                let selected = ui.tab == item
                Button {
                    if selected {
                        ui.toTop += 1 // retap = top
                    } else {
                        withAnimation(.spring(response: 0.35, dampingFraction: 0.72)) { ui.tab = item }
                    }
                } label: {
                    VStack(spacing: 2) {
                        Image(systemName: item.icon).font(.system(size: 20))
                        Text(item.label).font(.system(size: 11, weight: .semibold))
                    }
                    .foregroundStyle(selected ? Color.kikuAccent : Color.white.opacity(0.72))
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background {
                        if selected {
                            RoundedRectangle(cornerRadius: 18, style: .continuous)
                                .fill(Color.kikuAccent.opacity(0.16))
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
        // no bars, they smeared thru the glass like shit
        ZStack(alignment: .bottom) {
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
    @State private var askingToShare = false
    @State private var readingTerms = false
    @State private var readingLicences = false
    @State private var lighter = Effects.lighter
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            // same order as windows + android: you, music, appearance, online, about
            List {
                header("General")
                row("person.fill", "Your name: \(name)") {
                    dismiss()
                    name = ""
                }
                header("Music")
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
                .tint(Color.kikuSwitch)
                .plainRow(top: 8, bottom: 8, horizontal: 24)
                Toggle(isOn: Binding(
                    get: { GenreSorter.shared.arranged },
                    set: { GenreSorter.shared.answer(arrange: $0) }
                )) {
                    toggleLabel("square.on.circle.fill", "Arrange by genre", "Looks up genres your files don't name online")
                }
                .tint(Color.kikuSwitch)
                .plainRow(top: 8, bottom: 8, horizontal: 24)
                header("Appearance")
                Toggle(isOn: Binding(
                    get: { AppUI.shared.ownHue == nil },
                    set: { AppUI.shared.choose(hue: $0 ? nil : 0.75) }
                )) {
                    toggleLabel(
                        "paintpalette.fill", "Colours from the music",
                        AppUI.shared.ownHue == nil ? "Each song's cover colours Kiku" : "Kiku stays in your own colour, whatever plays"
                    )
                }
                .tint(Color.kikuSwitch)
                .plainRow(top: 8, bottom: 8, horizontal: 24)
                if let hue = AppUI.shared.ownHue {
                    HueRow(hue: hue).plainRow(top: 4, bottom: 8, horizontal: 24)
                }
                Toggle(isOn: Binding(
                    get: { lighter },
                    set: {
                        lighter = $0
                        Effects.lighter = $0
                    }
                )) {
                    toggleLabel("speedometer", "Lighter effects", "Smoother on slower phones: no blur behind the glass and nothing moving on its own")
                }
                .tint(Color.kikuSwitch)
                .plainRow(top: 8, bottom: 8, horizontal: 24)
                UsageRow().plainRow(top: 12, bottom: 12, horizontal: 24)
                if let account = Soulseek.shared.account {
                    header("Online")
                    Toggle(isOn: Binding(
                        get: { Soulseek.shared.sharing },
                        set: { if $0 { askingToShare = true } else { Soulseek.shared.switchSharing(false) } }
                    )) {
                        toggleLabel("square.and.arrow.up", "Share my downloads", shareDetail)
                    }
                    .accessibilityIdentifier("share-toggle")
                    .tint(Color.kikuSwitch)
                    .plainRow(top: 8, bottom: 8, horizontal: 24)
                    .sheet(isPresented: $askingToShare) { ShareSheet { Soulseek.shared.switchSharing(true) } }
                    row("rectangle.portrait.and.arrow.right", "Sign out of Online (\(account))") { signingOut = true }
                }
                header("About")
                row("info.circle.fill", "About Kiku") { showAbout = true }
                row("doc.text.fill", "Terms and privacy") { readingTerms = true }
                    .sheet(isPresented: $readingTerms) { TermsSheet() }
                row("chevron.left.forwardslash.chevron.right", "Open-source licences") { readingLicences = true }
                    .sheet(isPresented: $readingLicences) {
                        DocumentSheet(files: [("LICENSES", "md"), ("Apache-2.0", "txt"), ("LGPL-2.1", "txt"), ("BSD-3-Clause-Skia", "txt")])
                    }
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

    private var shareDetail: String {
        let net = Soulseek.shared
        if !net.sharing { return "Let others download the songs Kiku saved for you" }
        if !net.shareRunning { return "Paused: Kiku only shares on Wi-Fi" }
        if let sending = net.sendingNow { return "Sending “\(sending)” to someone" }
        return "\(songCount(net.sharedCount)) shared. Wi-Fi only, while Kiku is open or playing"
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

    // section title, same as windows' cards
    private func header(_ title: String) -> some View {
        Text(title.uppercased())
            .font(.system(size: 11, weight: .semibold))
            .tracking(1.2)
            .foregroundStyle(Color.kikuSubtle)
            .accessibilityAddTraits(.isHeader)
            .plainRow(top: 18, bottom: 2, horizontal: 24)
    }
}

// own colour, the rainbow slider from windows + android
private struct HueRow: View {
    let hue: Double

    var body: some View {
        HStack(alignment: .top, spacing: 16) {
            Image(systemName: "circle.fill").foregroundStyle(hueColor(hue)).frame(width: 24)
            VStack(alignment: .leading, spacing: 8) {
                VStack(alignment: .leading, spacing: 1) {
                    Text("Your colour").font(.system(size: 16, weight: .medium))
                    Text("Slide along the rainbow").font(.system(size: 12)).foregroundStyle(Color.kikuSubtle)
                }
                GeometryReader { box in
                    let room = max(box.size.width - 22, 1)
                    ZStack(alignment: .leading) {
                        Capsule()
                            .fill(LinearGradient(colors: (0...6).map { hueColor(Double($0) / 6) }, startPoint: .leading, endPoint: .trailing))
                            .frame(height: 6)
                        Circle().fill(hueColor(hue)).overlay(Circle().stroke(Color.white, lineWidth: 2)).frame(width: 22, height: 22)
                            .offset(x: CGFloat(hue) * room)
                    }
                    .frame(maxHeight: .infinity)
                    .contentShape(Rectangle())
                    .gesture(
                        DragGesture(minimumDistance: 0)
                            .onChanged { AppUI.shared.choose(hue: Double(min(max(($0.location.x - 11) / room, 0), 1)), save: false) } // live while dragging
                            .onEnded { _ in AppUI.shared.choose(hue: AppUI.shared.ownHue) }
                    )
                }
                .frame(height: 28)
                .accessibilityElement()
                .accessibilityLabel("Your colour")
                .accessibilityValue("\(Int((hue * 100).rounded())) percent along the rainbow")
                .accessibilityAdjustableAction { direction in
                    AppUI.shared.choose(hue: min(max(hue + (direction == .increment ? 0.05 : -0.05), 0), 1))
                }
            }
        }
    }
}

// kiku's cpu, like the meter in windows' settings
private struct UsageRow: View {
    @State private var usage: Double?

    var body: some View {
        let share: Double = usage ?? 0
        let percent: Double = share * 100
        let title: String = usage == nil ? "Measuring what Kiku uses…" : percent < 1 ? "Kiku is using under 1% of the processor" : "Kiku is using \(Int(percent.rounded()))% of the processor"
        HStack(alignment: .top, spacing: 16) {
            Image(systemName: "cpu").frame(width: 24)
            VStack(alignment: .leading, spacing: 1) {
                Text(title).font(.system(size: 16, weight: .medium))
                Text("Of this whole phone. Lighter effects brings it down").font(.system(size: 12)).foregroundStyle(Color.kikuSubtle)
                GeometryReader { box in
                    ZStack(alignment: .leading) {
                        Capsule().fill(Color.white.opacity(0.12))
                        Capsule().fill(percent < 10 ? Color.kikuAccent : Color.kikuDanger).frame(width: box.size.width * CGFloat(min(max(share * 4, 0.02), 1)))
                    }
                }
                .frame(height: 6)
                .padding(.top, 8)
            }
        }
        .accessibilityElement(children: .combine)
        .task {
            _ = Usage.sample() // first one just starts the count
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 1_500_000_000)
                usage = Usage.sample()
            }
        }
    }
}

private struct AboutSheet: View {
    var body: some View {
        VStack(spacing: 18) {
            LogoMark().frame(width: 56)
            Text("Kiku").font(.system(size: 24, weight: .bold))
            Text("Made by hannya-man")
            Text("A personal project: free, open source under the MIT License, and offered as is, with no warranty.")
            Text("Lyrics come from LRCLIB and are saved in Kiku's Lyrics folder, in the Files app. Downloaded music goes in its Downloads folder.")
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
