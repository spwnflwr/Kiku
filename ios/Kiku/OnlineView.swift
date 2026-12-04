import SwiftUI
import UIKit

private enum ResultTab {
    case songs, albums, lossless
}

// online page
struct OnlineView: View {
    @AppStorage("name") private var userName = ""
    @State private var query = ""
    @State private var tab = ResultTab.songs
    @State private var order = ResultOrder.bestMatch
    @State private var openAlbum: AlbumGroup?
    @State private var showDownloads = false

    private var net: Soulseek { .shared }

    var body: some View {
        let results = net.results
        let songs = rankSongs(groupSongs(results), query: net.lastQuery, order: order)
        let losslessSongs = rankSongs(groupSongs(results.filter(\.lossless)), query: net.lastQuery, order: order)
        let albums = groupAlbums(results)
        NavigationStack {
            List {
                HStack(spacing: 12) {
                    Image(systemName: "globe")
                        .font(.system(size: 28))
                        .foregroundStyle(Color.kikuAccent)
                    Text("Online")
                        .font(.system(size: 30, weight: .bold))
                        .tracking(-0.6)
                    Spacer(minLength: 0)
                    if net.account != nil {
                        let going = net.downloads.filter(\.active).count
                        GlassChip(label: "Downloads", selected: going > 0, count: going > 0 ? going : nil) { showDownloads = true }
                            .accessibilityLabel(going > 0 ? "Downloads, \(going) on the way" : "Downloads")
                    }
                }
                .plainRow(top: 20, bottom: 4, horizontal: 20)
                if net.account == nil {
                    SignInCard(userName: userName).plainRow(top: 8, bottom: 8)
                } else {
                    SearchField(query: $query, placeholder: "Any song, artist or album") {
                        tab = .songs
                        net.search(query)
                    }
                    .plainRow(top: 12, bottom: 12)
                    SearchHeader(songCount: songs.count, albumCount: albums.count, losslessCount: losslessSongs.count, tab: $tab, order: $order)
                        .plainRow(bottom: 6, horizontal: 20)
                    resultRows(songs: songs, losslessSongs: losslessSongs, albums: albums)
                }
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
            .scrollDismissesKeyboard(.immediately)
            .background { AppBackground() }
            .statusBarFade()
            .toolbar(.hidden, for: .navigationBar)
            .toolbar(.hidden, for: .tabBar)
            .navigationDestination(item: $openAlbum) { AlbumPage(album: $0) }
            .sheet(isPresented: $showDownloads) { DownloadsSheet() }
        }
        .onChange(of: AppUI.shared.onlineSearch) { _, request in
            guard let request else { return }
            query = request
            tab = .songs
            openAlbum = nil
            if net.account != nil { net.search(request) }
            AppUI.shared.onlineSearch = nil
        }
    }

    @ViewBuilder
    private func resultRows(songs: [SongGroup], losslessSongs: [SongGroup], albums: [AlbumGroup]) -> some View {
        if net.searching && net.results.isEmpty {
            ForEach(0..<4, id: \.self) { _ in SkeletonCard().plainRow(top: 5, bottom: 5) }
        }
        if net.lastQuery.isEmpty && net.results.isEmpty {
            EmptyState(message: "Search for any song, and download it straight into your library.", icon: "globe")
                .plainRow()
        }
        if tab == .albums && !albums.isEmpty {
            let pairs = stride(from: 0, to: albums.count, by: 2).map { Array(albums[$0..<min($0 + 2, albums.count)]) }
            ForEach(pairs, id: \.first?.id) { pair in
                HStack(alignment: .top, spacing: 10) {
                    ForEach(pair) { album in
                        AlbumCard(album: album) { openAlbum = album }
                    }
                    if pair.count == 1 { Color.clear.frame(maxWidth: .infinity) }
                }
                .plainRow(top: 5, bottom: 5)
            }
        } else {
            ForEach(tab == .lossless ? losslessSongs : songs) { song in
                SongCard(song: song).plainRow(top: 5, bottom: 5)
            }
        }
    }
}

// name suggestion
private func suggestedName(_ userName: String) -> String {
    let letters = String(userName.lowercased().filter { ("a"..."z").contains($0) }.prefix(12))
    return (letters.isEmpty ? "listener" : letters) + String(Int.random(in: 100..<10_000))
}

// sign up: just a name
private struct SignInCard: View {
    let userName: String
    @State private var haveAccount = false
    @State private var name = ""
    @State private var password = ""
    @FocusState private var focus: Field?

    private enum Field {
        case name, password
    }

    private var net: Soulseek { .shared }

    var body: some View {
        let ready = !name.trimmed.isEmpty && (!haveAccount || !password.isEmpty) && net.link != .connecting
        VStack(alignment: .leading, spacing: 12) {
            Text(haveAccount ? "Sign in" : "Choose your name")
                .font(.system(size: 22, weight: .bold))
            Text(haveAccount
                ? "Signing in here signs you out anywhere else you use this account."
                : "That's all you need: no email, and no password to think of. Kiku creates a strong one and keeps it encrypted on this phone.")
                .font(.system(size: 14))
                .foregroundStyle(Color.kikuSubtle)
            field(TextField(haveAccount ? "Username" : "Your name online", text: Binding(get: { name }, set: { name = String($0.prefix(30)) })), .name)
                .accessibilityIdentifier("account-name")
            if haveAccount {
                field(SecureField("Password", text: $password), .password)
            }
            if let problem = net.loginError {
                Text(problem).font(.system(size: 13)).foregroundStyle(Color.kikuAmber)
            }
            if net.link == .unreachable {
                Text("Couldn't reach the network. Check your connection.").font(.system(size: 13)).foregroundStyle(Color.kikuAmber)
            }
            PillButton(
                label: net.link == .connecting ? "Connecting…" : "Continue",
                icon: "arrow.right",
                background: ready ? .kikuAccent : Color.white.opacity(0.1),
                foreground: ready ? .black : .white
            ) {
                if ready { net.signIn(user: name.trimmed, password: haveAccount ? password : nil) }
            }
            Text("Music here comes from other people's shared folders over a peer-to-peer network. They can see your IP address, and searches aren't encrypted. Only download music you have the right to.")
                .font(.system(size: 12))
                .foregroundStyle(Color.kikuSubtle)
            Button(haveAccount ? "Create a new one instead" : "I already have an account") {
                withAnimation { haveAccount.toggle() }
            }
            .buttonStyle(.plain)
            .font(.system(size: 14, weight: .medium))
            .foregroundStyle(Color.kikuAccent)
            .padding(.vertical, 6)
        }
        .padding(20)
        .liquidGlass(cornerRadius: 24)
        .onAppear { if name.isEmpty { name = suggestedName(userName) } }
    }

    private func field(_ content: some View, _ which: Field) -> some View {
        content
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .focused($focus, equals: which)
            .padding(.horizontal, 14)
            .frame(height: 52)
            .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .contentShape(Rectangle())
            .onTapGesture { focus = which } // whole box tappable
    }
}

private struct SearchHeader: View {
    let songCount: Int
    let albumCount: Int
    let losslessCount: Int
    @Binding var tab: ResultTab
    @Binding var order: ResultOrder

    private var net: Soulseek { .shared }

    private var status: String? {
        let people = Set(net.results.map(\.user)).count
        switch net.link {
        case .unreachable: return "Couldn't reach the network. Check your connection and search again."
        case .rejected: return net.loginError
        case .signedInElsewhere: return "Your account signed in somewhere else. Search again to use it here."
        default: break
        }
        if !net.results.isEmpty { return "Shared by \(people) \(people == 1 ? "person" : "people")" + (net.searching ? ", still looking…" : "") }
        if net.searching { return "Asking people…" }
        return net.lastQuery.isEmpty ? nil : "Nothing found. Try fewer or different words."
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            if !net.lastQuery.isEmpty {
                Text("Results for “\(net.lastQuery)”")
                    .font(.system(size: 20, weight: .bold))
                    .lineLimit(2)
            }
            if let status {
                Text(status).font(.system(size: 13)).foregroundStyle(Color.kikuSubtle)
            }
            if let fewer = net.alsoTried {
                Text("Nothing had every word, so Kiku also looked for “\(fewer)”.").font(.system(size: 13)).foregroundStyle(Color.kikuSubtle)
            }
            if net.searching {
                ProgressView().progressViewStyle(.linear).tint(Color.kikuAccent).padding(.top, 4)
            }
            if songCount > 0 {
                HStack(spacing: 8) {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            GlassChip(label: "Songs", selected: tab == .songs, count: songCount) { tab = .songs }
                            if albumCount > 0 { GlassChip(label: "Albums", selected: tab == .albums, count: albumCount) { tab = .albums } }
                            if losslessCount > 0 { GlassChip(label: "Lossless", selected: tab == .lossless, count: losslessCount) { tab = .lossless } }
                        }
                        .padding(.vertical, 1)
                    }
                    if tab != .albums { OrderMenu(order: $order) }
                }
                .padding(.top, 8)
            }
        }
    }
}

// sort dropdown
private struct OrderMenu: View {
    @Binding var order: ResultOrder

    var body: some View {
        Menu {
            Picker("Sort by", selection: $order) {
                ForEach(ResultOrder.allCases) { Text($0.label).tag($0) }
            }
        } label: {
            HStack(spacing: 6) {
                Image(systemName: "arrow.up.arrow.down").font(.system(size: 12, weight: .semibold))
                Text(order.label).font(.system(size: 14, weight: .semibold))
                Image(systemName: "chevron.down").font(.system(size: 10, weight: .bold))
            }
            .lineLimit(1)
            .fixedSize()
            .foregroundStyle(.white)
            .padding(.horizontal, 12)
            .frame(height: 40)
            .liquidGlass(cornerRadius: 14)
        }
        .menuStyle(.button)
        .buttonStyle(.plain)
        .accessibilityLabel("Sort by \(order.label)")
    }
}

// loading card
private struct SkeletonCard: View {
    var body: some View {
        HStack(spacing: 12) {
            Skeleton(cornerRadius: 14).frame(width: 58, height: 58)
            VStack(alignment: .leading, spacing: 7) {
                Skeleton().frame(width: 160, height: 14)
                Skeleton().frame(width: 100, height: 11)
                Skeleton().frame(width: 70, height: 10)
            }
            Spacer(minLength: 0)
            Skeleton(cornerRadius: 19).frame(width: 38, height: 38)
        }
        .padding(10)
        .liquidGlass(cornerRadius: 22)
    }
}

// downloads, the windows updater look: kiku's logo builds itself on a light card, songs as steps under it
private struct DownloadsSheet: View {
    @Environment(\.dismiss) private var dismiss
    @State private var meter = SpeedMeter()

    var body: some View {
        let downloads = Soulseek.shared.downloads
        let going = downloads.filter { $0.stage != .done }
        let done = downloads.filter { $0.stage == .done }
        let got = downloads.filter(\.active).reduce(Int64(0)) { $0 + $1.received }
        let summary = DownloadsSummary(downloads, speed: meter.rate(got))
        NavigationStack {
            List {
                VStack(alignment: .leading, spacing: 2) {
                    Text(summary.eyebrow).font(.system(size: 13)).foregroundStyle(Color.kikuSubtle)
                    Text(summary.title).font(.system(size: 30)).tracking(-0.5)
                }
                .plainRow(top: 4, bottom: 14, horizontal: 24)
                BuildCard(summary: summary)
                    .plainRow(bottom: 20, horizontal: 24)
                if downloads.isEmpty {
                    Text("Songs you download show up here, with how far along each one is.")
                        .font(.system(size: 14))
                        .foregroundStyle(Color.kikuSubtle)
                        .plainRow(horizontal: 24)
                }
                ForEach(going) { DownloadStep(download: $0).plainRow(bottom: 18, horizontal: 24) }
                if !done.isEmpty {
                    Text("IN YOUR LIBRARY")
                        .font(.system(size: 11, weight: .bold))
                        .tracking(1.2)
                        .foregroundStyle(Color.white.opacity(0.45))
                        .plainRow(top: going.isEmpty ? 0 : 6, bottom: 12, horizontal: 24)
                    ForEach(done) { FinishedStep(download: $0).plainRow(bottom: 14, horizontal: 24) }
                }
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
            .navigationTitle("Downloads")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } }
            }
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
        .glassSheet()
    }
}

// what the sheet says, from the downloads alone
private struct DownloadsSummary {
    let eyebrow: String
    let title: String
    // the light card
    let label: String
    let big: String
    let note: String
    let progress: Double
    let moving: Bool

    init(_ downloads: [Download], speed: Int64) {
        let active = downloads.filter(\.active)
        let done = downloads.filter { $0.stage == .done }.count
        if !active.isEmpty {
            let got = active.reduce(Int64(0)) { $0 + $1.received }
            let total = active.reduce(Int64(0)) { $0 + $1.total }
            progress = total > 0 ? Double(got) / Double(total) : 0
            eyebrow = "Downloading \(songCount(active.count))"
            title = "Almost there."
            label = "Downloading"
            big = "\(Int(progress * 100))%"
            note = megabytes(got, total) + (speed > 0 ? " · \(speedText(speed))" : "")
            moving = true
        } else {
            // all done = the whole logo
            progress = done > 0 ? 1 : 0
            eyebrow = done > 0 ? "\(songCount(done)) in your library" : "Downloads"
            title = done > 0 ? "All done." : downloads.isEmpty ? "Nothing yet." : "Didn't make it."
            label = "In your library"
            big = "\(done)"
            note = done == 0 ? "Nothing downloaded yet" : done == 1 ? "song downloaded" : "songs downloaded"
            moving = false
        }
    }
}

// bytes a second over the last few seconds. a class so body can feed it w/o redrawing
private final class SpeedMeter {
    private var samples: [(time: TimeInterval, bytes: Int64)] = []

    func rate(_ bytes: Int64) -> Int64 {
        let now = Date().timeIntervalSince1970
        samples.append((now, bytes))
        samples.removeAll { now - $0.time > 3 }
        guard let first = samples.first, now - first.time > 0.5, bytes > first.bytes else { return 0 }
        return Int64(Double(bytes - first.bytes) / (now - first.time))
    }
}

private func megabytes(_ got: Int64, _ total: Int64) -> String {
    String(format: "%.1f of %.1f MB", Double(got) / 1_048_576, Double(total) / 1_048_576)
}

private func speedText(_ perSecond: Int64) -> String {
    perSecond >= 1_048_576 ? String(format: "%.1f MB/s", Double(perSecond) / 1_048_576) : "\(max(1, perSecond / 1024)) KB/s"
}

private func timeLeft(_ seconds: Int64) -> String {
    if seconds < 60 { return "\(max(1, seconds)) s left" }
    return seconds < 3600 ? "\((seconds + 30) / 60) min left" : "over an hour left"
}

private func facts(_ result: SearchResult) -> String {
    [result.artist.isEmpty ? "Unknown artist" : result.artist, result.format].filter { !$0.isEmpty }.joined(separator: " · ")
}

private let cardWhite = Color(hex: 0xECEEF2)
private let cardInk = Color(hex: 0x141418)
private let cardMuted = Color(hex: 0x596070)

// light card, logo builds w/ progress (50% = half a logo), waves rise behind
private struct BuildCard: View {
    let summary: DownloadsSummary
    @State private var built: CGFloat = 0

    var body: some View {
        HStack(spacing: 24) {
            ZStack {
                LogoMark(color: .black.opacity(0.075))
                LogoMark(progress: built, color: cardInk)
            }
            .frame(width: 58)
            VStack(alignment: .leading, spacing: 0) {
                Text(summary.label).font(.system(size: 12.5)).foregroundStyle(cardMuted)
                Text(summary.big).font(.system(size: 42, weight: .light)).foregroundStyle(cardInk).lineLimit(1)
                Text(summary.note).font(.system(size: 12.5)).foregroundStyle(cardMuted).lineLimit(2)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 22)
        .padding(.vertical, 18)
        .frame(minHeight: 140)
        .background {
            // drift only while something's coming in
            TimelineView(.animation(paused: !summary.moving)) { timeline in
                let drift = summary.moving ? timeline.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 3.6) / 3.6 : 0
                Canvas { context, size in
                    context.fill(wave(size, level: summary.progress, shift: 0.35 - drift, amplitude: 8, lift: 7), with: .color(Color(hex: 0xDCE2EC)))
                    context.fill(wave(size, level: summary.progress, shift: drift, amplitude: 6, lift: 0), with: .color(Color(hex: 0xCBD4E4)))
                }
            }
        }
        .background(cardWhite)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        .onAppear { withAnimation(.easeOut(duration: 0.9)) { built = summary.progress } }
        .onChange(of: summary.progress) { _, next in withAnimation(.easeOut(duration: 0.9)) { built = next } }
    }
}

// wave, level 0..1 from the bottom
private func wave(_ size: CGSize, level: Double, shift: Double, amplitude: CGFloat, lift: CGFloat) -> Path {
    let top = size.height * CGFloat(1 - level) - lift
    var path = Path()
    path.move(to: CGPoint(x: 0, y: size.height))
    for i in 0...48 {
        let x = size.width * CGFloat(i) / 48
        let y = top + amplitude * CGFloat(sin((Double(x / size.width) + shift) * 2 * Double.pi))
        path.addLine(to: CGPoint(x: x, y: y))
    }
    path.addLine(to: CGPoint(x: size.width, y: size.height))
    path.closeSubpath()
    return path
}

// song on its way
private struct DownloadStep: View {
    let download: Download
    @State private var meter = SpeedMeter()

    var body: some View {
        let result = download.result
        let failed = download.stage == .failed
        let coming = download.stage == .downloading
        HStack(alignment: .top, spacing: 14) {
            StepMark(stage: download.stage).padding(.top, 2)
            VStack(alignment: .leading, spacing: 3) {
                Text(result.title)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(coming ? Color.white : Color.white.opacity(0.7))
                    .lineLimit(1)
                Text(facts(result)).font(.system(size: 12.5)).foregroundStyle(Color.kikuSubtle).lineLimit(1)
                Text(status(speed: meter.rate(download.received)))
                    .font(.system(size: 12.5))
                    .foregroundStyle(failed ? Color.kikuAmber : Color.kikuSubtle)
                    .lineLimit(2)
                if coming {
                    ThinBar(fraction: download.total > 0 ? Double(download.received) / Double(download.total) : 0).padding(.top, 7)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Button {
                if failed { Soulseek.shared.download([result]) } else { Soulseek.shared.cancel(download) }
            } label: {
                Image(systemName: failed ? "arrow.clockwise" : "xmark")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(failed ? Color.kikuAmber : Color.white.opacity(0.55))
                    .frame(width: 40, height: 40)
                    .contentShape(Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(failed ? "Try again" : "Cancel")
        }
    }

    private func status(speed: Int64) -> String {
        let uploader = download.result.uploader
        switch download.stage {
        case .downloading:
            let line = megabytes(download.received, download.total)
            guard speed > 0 else { return line }
            return line + " · \(speedText(speed)) · \(timeLeft((download.total - download.received) / speed))"
        case .connecting: return download.note ?? "Asking \(uploader)…"
        case .queued: return download.note.map { "\($0) at \(uploader)" } ?? "Waiting for \(uploader) to send it"
        case .failed: return download.note ?? "Couldn't download this one. Tap to try again."
        case .done: return "In your library"
        }
    }
}

// done row
private struct FinishedStep: View {
    let download: Download

    var body: some View {
        HStack(spacing: 14) {
            StepMark(stage: .done)
            VStack(alignment: .leading, spacing: 2) {
                Text(download.result.title)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(Color.white.opacity(0.88))
                    .lineLimit(1)
                Text(facts(download.result)).font(.system(size: 12.5)).foregroundStyle(Color.kikuSubtle).lineLimit(1)
            }
            Spacer(minLength: 0)
        }
    }
}

// step marks like the installer: pulse = waiting, dot = coming, tick = done
private struct StepMark: View {
    let stage: Stage
    @State private var pulse = false

    var body: some View {
        ZStack {
            switch stage {
            case .done:
                Circle().fill(Color.white)
                Image(systemName: "checkmark").font(.system(size: 9, weight: .heavy)).foregroundStyle(.black)
            case .downloading:
                Circle().stroke(Color.white, lineWidth: 1.5)
                Circle().fill(Color.white).frame(width: 8, height: 8)
            case .failed:
                Circle().stroke(Color.kikuAmber, lineWidth: 1.5)
                Circle().fill(Color.kikuAmber).frame(width: 5, height: 5)
            case .connecting, .queued:
                Circle().stroke(Color.white.opacity(0.3), lineWidth: 1.5)
                Circle().fill(Color.white).frame(width: 6, height: 6)
                    .opacity(pulse ? 1 : 0.2)
                    .onAppear { withAnimation(.easeInOut(duration: 0.7).repeatForever()) { pulse = true } }
            }
        }
        .frame(width: 18, height: 18)
        .accessibilityHidden(true)
    }
}

// 3pt bar
private struct ThinBar: View {
    let fraction: Double

    var body: some View {
        GeometryReader { geometry in
            ZStack(alignment: .leading) {
                Capsule().fill(Color.white.opacity(0.12))
                Capsule().fill(Color.white).frame(width: geometry.size.width * CGFloat(min(max(fraction, 0), 1)))
            }
        }
        .frame(height: 3)
        .animation(.easeOut(duration: 0.4), value: fraction)
    }
}

private func uploaderColor(_ user: String) -> Color {
    let hash = user.utf8.reduce(0) { ($0 &* 31 &+ Int($1)) & 0xFFFFFF }
    return Color(hue: Double(hash % 360) / 360, saturation: 0.55, brightness: 0.9)
}

private func fileFacts(_ result: SearchResult) -> String {
    var facts = "\(result.format)  \(String(format: "%.1f", Double(result.size) / 1_048_576)) MB"
    if result.seconds > 0 { facts += "  \(formatTime(ms: result.seconds * 1000))" }
    return facts
}

// MARK: - Songs

// song card
private struct SongCard: View {
    let song: SongGroup
    @State private var open = false

    var body: some View {
        // follows the active download
        let mine = Soulseek.shared.downloads.filter { $0.result.songKey == song.id }
        let source = (mine.first { $0.active } ?? mine.first)?.result ?? song.best
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 12) {
                Button {
                    withAnimation(.easeInOut(duration: 0.25)) { open.toggle() }
                } label: {
                    HStack(spacing: 12) {
                        CoverImage(term: "\(song.artist) \(song.title)", entity: "song", seed: song.title)
                            .frame(width: 58, height: 58)
                            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                        VStack(alignment: .leading, spacing: 2) {
                            Text(song.title).font(.system(size: 15, weight: .medium)).lineLimit(1)
                            Text(song.artist.isEmpty ? (song.best.album.isEmpty ? unknownArtist : song.best.album) : song.artist)
                                .font(.system(size: 13))
                                .foregroundStyle(Color.kikuSubtle)
                                .lineLimit(1)
                            HStack(spacing: 4) {
                                Text(source.format).fontWeight(.semibold).foregroundStyle(Color.kikuAccent)
                                Text("\(song.sources.count) \(song.sources.count == 1 ? "source" : "sources")").foregroundStyle(Color.kikuSubtle)
                                Image(systemName: "chevron.down")
                                    .font(.system(size: 10, weight: .semibold))
                                    .foregroundStyle(Color.kikuSubtle)
                                    .rotationEffect(.degrees(open ? 180 : 0))
                            }
                            .font(.system(size: 12))
                            .lineLimit(1)
                        }
                        Spacer(minLength: 0)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("\(song.title), \(song.artist), \(open ? "hide" : "show") sources")
                DownloadControl(result: source)
            }
            .padding(10)
            if !open { DownloadNote(result: source) }
            if open {
                VStack(spacing: 6) {
                    ForEach(song.sources.prefix(25)) { SourceRow(result: $0) }
                }
                .padding(.horizontal, 10)
                .padding(.bottom, 10)
                .transition(.opacity)
            }
        }
        .liquidGlass(cornerRadius: 22)
    }
}

// source row
private struct SourceRow: View {
    let result: SearchResult

    var body: some View {
        let color = uploaderColor(result.user)
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 10) {
                Text(String(result.uploader.prefix(1)).uppercased())
                    .font(.system(size: 15, weight: .bold))
                    .frame(width: 36, height: 36)
                    .background(LinearGradient(colors: [color, color.darkened(0.55)], startPoint: .topLeading, endPoint: .bottomTrailing), in: Circle())
                VStack(alignment: .leading, spacing: 3) {
                    Text(result.uploader).font(.system(size: 13, weight: .semibold)).foregroundStyle(color).lineLimit(1)
                    Text(fileFacts(result)).font(.system(size: 12)).foregroundStyle(Color.kikuSubtle).lineLimit(1)
                    HStack(spacing: 10) {
                        Meter(label: "Quality", level: result.qualityLevel, color: .kikuAccent)
                        Meter(label: "Speed", level: result.speedLevel, color: .kikuSky)
                        Text(result.slotFree ? "Ready" : "\(result.queue) waiting")
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundStyle(result.slotFree ? Color.kikuAccent : Color.kikuAmber)
                    }
                }
                Spacer(minLength: 0)
                DownloadControl(result: result)
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 8)
            DownloadNote(result: result)
        }
        .background(Color.white.opacity(0.05), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}

// signal bars
private struct Meter: View {
    let label: String
    let level: Int
    let color: Color

    var body: some View {
        HStack(spacing: 4) {
            Text(label).font(.system(size: 11)).foregroundStyle(Color.kikuSubtle)
            HStack(alignment: .bottom, spacing: 1) {
                ForEach(0..<5, id: \.self) { i in
                    RoundedRectangle(cornerRadius: 1)
                        .fill(i < level ? color : Color.white.opacity(0.16))
                        .frame(width: 3, height: 11 * CGFloat(i + 1) / 5)
                }
            }
            .frame(height: 11, alignment: .bottom)
        }
        .accessibilityElement()
        .accessibilityLabel("\(label) \(level) out of 5")
    }
}

// MARK: - Albums

private struct AlbumCard: View {
    let album: AlbumGroup
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 2) {
                CoverImage(term: "\(album.artist) \(album.title)", entity: "album", seed: album.title)
                    .aspectRatio(1, contentMode: .fit)
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    .padding(.bottom, 6)
                Text(album.title).font(.system(size: 14, weight: .semibold)).lineLimit(1)
                Text(album.artist.isEmpty ? unknownArtist : album.artist).font(.system(size: 12)).foregroundStyle(Color.kikuSubtle).lineLimit(1)
                Text("\(album.tracks.count) tracks").font(.system(size: 11, weight: .semibold)).foregroundStyle(Color.kikuAccent).padding(.top, 2)
            }
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .liquidGlass(cornerRadius: 22)
            .contentShape(Rectangle())
        }
        .buttonStyle(BounceStyle())
        .accessibilityLabel("\(album.title), \(album.artist), \(album.tracks.count) tracks")
    }
}

private struct AlbumPage: View {
    let album: AlbumGroup

    var body: some View {
        let first = album.tracks[0]
        List {
            VStack(alignment: .leading, spacing: 12) {
                HStack(alignment: .top, spacing: 14) {
                    CoverImage(term: "\(album.artist) \(album.title)", entity: "album", seed: album.title)
                        .frame(width: 128, height: 128)
                        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                    VStack(alignment: .leading, spacing: 4) {
                        Text(album.title).font(.system(size: 24, weight: .bold)).tracking(-0.4).lineLimit(3)
                        Text("by \(album.artist.isEmpty ? unknownArtist : album.artist)").font(.system(size: 14)).foregroundStyle(Color.kikuSubtle).lineLimit(1)
                        Text("Shared by \(first.uploader)").font(.system(size: 12, weight: .semibold)).foregroundStyle(uploaderColor(first.user)).lineLimit(1)
                    }
                }
                HStack(spacing: 8) {
                    FactChip(value: "\(album.tracks.count)", label: "TRACKS")
                    FactChip(value: first.format, label: "FORMAT")
                    if album.copies > 1 { FactChip(value: "\(album.copies)", label: "COPIES") }
                }
                PillButton(label: "Download all", icon: "arrow.down.to.line") { Soulseek.shared.download(album.tracks) }
            }
            .padding(16)
            .liquidGlass(cornerRadius: 26)
            .plainRow(top: 8, bottom: 8)
            ForEach(album.tracks) { TrackRow(result: $0).plainRow(top: 3, bottom: 3) }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background { AppBackground() }
        .toolbar(.hidden, for: .tabBar)
        .navigationTitle("Album")
        .navigationBarTitleDisplayMode(.inline)
    }
}

private struct FactChip: View {
    let value: String
    let label: String

    var body: some View {
        HStack(spacing: 5) {
            Text(value).font(.system(size: 13, weight: .bold)).lineLimit(1)
            Text(label).font(.system(size: 10, weight: .semibold)).tracking(0.6).foregroundStyle(Color.kikuSubtle).lineLimit(1)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 6)
        .background(Color.white.opacity(0.09), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
    }
}

private struct TrackRow: View {
    let result: SearchResult

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(result.title).font(.system(size: 15, weight: .medium)).lineLimit(1)
                    Text(fileFacts(result)).font(.system(size: 12)).foregroundStyle(Color.kikuSubtle).lineLimit(1)
                }
                Spacer(minLength: 0)
                DownloadControl(result: result)
            }
            .padding(.leading, 14)
            .padding(.trailing, 8)
            .padding(.vertical, 8)
            DownloadNote(result: result)
        }
        .liquidGlass(cornerRadius: 18)
    }
}

// MARK: - Downloading

private struct DownloadControl: View {
    let result: SearchResult

    var body: some View {
        let net = Soulseek.shared
        let download = net.downloadOf(result)
        Button {
            switch download?.stage {
            case nil, .failed: net.download([result])
            case .done: break
            default:
                if let download { net.cancel(download) }
            }
        } label: {
            ZStack {
                switch download?.stage {
                case nil:
                    Circle().fill(Color.white.opacity(0.1)).frame(width: 38, height: 38)
                    Image(systemName: "arrow.down.to.line").font(.system(size: 17, weight: .semibold))
                case .connecting, .queued:
                    ProgressView().tint(Color.kikuAmber)
                case .downloading:
                    let fraction = download.map { $0.total > 0 ? Double($0.received) / Double($0.total) : 0 } ?? 0
                    Circle().stroke(Color.white.opacity(0.12), lineWidth: 3).frame(width: 36, height: 36)
                    Circle()
                        .trim(from: 0, to: fraction)
                        .stroke(Color.kikuAccent, style: StrokeStyle(lineWidth: 3, lineCap: .round))
                        .rotationEffect(.degrees(-90))
                        .frame(width: 36, height: 36)
                    Text("\(Int(fraction * 100))").font(.system(size: 11, weight: .bold))
                case .done:
                    Image(systemName: "checkmark.circle.fill").font(.system(size: 26)).foregroundStyle(Color.kikuAccent)
                case .failed:
                    Image(systemName: "arrow.clockwise").font(.system(size: 22, weight: .semibold)).foregroundStyle(Color.kikuAmber)
                }
            }
            .frame(width: 46, height: 46)
            .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label(download?.stage))
    }

    private func label(_ stage: Stage?) -> String {
        switch stage {
        case nil: return "Download"
        case .connecting, .queued: return "Waiting. Tap to cancel."
        case .downloading: return "Downloading. Tap to cancel."
        case .done: return "In your library"
        case .failed: return "Try again"
        }
    }
}

private struct DownloadNote: View {
    let result: SearchResult

    var body: some View {
        if let download = Soulseek.shared.downloadOf(result), let note = download.note {
            Text(note)
                .font(.system(size: 12))
                .foregroundStyle(download.stage == .failed ? Color.kikuAmber : Color.kikuSubtle)
                .padding(.horizontal, 14)
                .padding(.bottom, 8)
        }
    }
}

// MARK: - Cover art

// itunes covers
private actor CoverStore {
    static let shared = CoverStore()

    private var images = [String: UIImage]()
    private var misses = Set<String>()
    private var running = 0
    private var waiting = [CheckedContinuation<Void, Never>]()
    // share the lookup
    private var lookingUp = [String: Task<UIImage?, Never>]()

    func load(term: String, entity: String) async -> UIImage? {
        let key = "\(entity):\(term)"
        if term.trimmed.isEmpty || misses.contains(key) { return nil }
        if let known = images[key] { return known }
        if let lookup = lookingUp[key] { return await lookup.value }
        let lookup = Task { await throttledFetch(term: term, entity: entity) }
        lookingUp[key] = lookup
        let image = await lookup.value
        lookingUp[key] = nil
        if let image {
            images[key] = image
        } else {
            misses.insert(key) // no retries
        }
        return image
    }

    // 20/min, only on screen
    private func throttledFetch(term: String, entity: String) async -> UIImage? {
        if running >= 3 { await withCheckedContinuation { waiting.append($0) } }
        running += 1
        let image = await fetch(term: term, entity: entity)
        running -= 1
        if !waiting.isEmpty { waiting.removeFirst().resume() }
        return image
    }

    private func fetch(term: String, entity: String) async -> UIImage? {
        guard let body = try? await httpGet("https://itunes.apple.com/search?media=music&limit=1&entity=\(entity)&term=\(encoded(term))"),
              let data = body.data(using: .utf8),
              let json = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let first = (json["results"] as? [[String: Any]])?.first,
              let art = (first["artworkUrl100"] as? String)?.replacingOccurrences(of: "100x100", with: "300x300"),
              art.hasPrefix("https://"), let url = URL(string: art),
              let (bytes, _) = try? await URLSession.shared.data(from: url) else { return nil }
        return UIImage(data: bytes)
    }
}

// album cover
private struct CoverImage: View {
    let term: String
    let entity: String
    let seed: String
    @State private var image: UIImage? = nil

    var body: some View {
        ZStack {
            if let image {
                Color.clear
                    .overlay(Image(uiImage: image).resizable().scaledToFill())
                    .clipped()
                    .transition(.opacity)
            } else {
                let hue = Double(seed.utf8.reduce(0) { ($0 &* 31 &+ Int($1)) & 0xFFFFFF } % 360) / 360
                LinearGradient(
                    colors: [Color(hue: hue, saturation: 0.5, brightness: 0.55), Color(hue: (hue + 0.14).truncatingRemainder(dividingBy: 1), saturation: 0.6, brightness: 0.2)],
                    startPoint: .topLeading, endPoint: .bottomTrailing
                )
                Image(systemName: entity == "album" ? "opticaldisc.fill" : "music.note").foregroundStyle(Color.white.opacity(0.55))
            }
        }
        .task(id: term) {
            let loaded = await CoverStore.shared.load(term: term, entity: entity)
            withAnimation(.easeInOut(duration: 0.35)) { image = loaded }
        }
        .accessibilityHidden(true)
    }
}
