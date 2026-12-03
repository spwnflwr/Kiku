import SwiftUI

// recently played
@Observable final class History {
    static let shared = History()

    private(set) var recent: [String]

    private init() {
        recent = UserDefaults.standard.stringArray(forKey: "recent") ?? []
    }

    func played(_ song: Song) {
        let next = Array(([song.id] + recent.filter { $0 != song.id }).prefix(30))
        guard next != recent else { return }
        recent = next
        UserDefaults.standard.set(next, forKey: "recent")
    }
}

// first row ids
let listTop = "list-top"

// back to top
struct BackToTop: View {
    let visible: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: "chevron.up")
                .font(.system(size: 18, weight: .semibold))
                .foregroundStyle(Color.white)
                .frame(width: 48, height: 48)
                .liquidGlassCircle()
                .contentShape(Circle())
        }
        .buttonStyle(BounceStyle())
        .accessibilityLabel("Back to the top")
        .opacity(visible ? 1 : 0)
        .scaleEffect(visible ? 1 : 0.6)
        .allowsHitTesting(visible)
        .accessibilityHidden(!visible)
        .animation(.spring(response: 0.35, dampingFraction: 0.8), value: visible)
        .padding(.trailing, 16)
        .padding(.bottom, 12)
    }
}

// home
struct HomeView: View {
    @AppStorage("name") private var name = ""
    @Environment(\.pageVisible) private var visible
    @State private var atTop = true

    private var greeting: String {
        switch Calendar.current.component(.hour, from: Date()) {
        case 5...11: return "Good morning"
        case 12...17: return "Good afternoon"
        default: return "Good evening"
        }
    }

    var body: some View {
        let songs = MusicLibrary.shared.songs
        let all = songs ?? []
        let byID = Dictionary(all.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        let played = Array(History.shared.recent.compactMap { byID[$0] }.prefix(12))
        let added = Array(sortSongs(all, .newest).prefix(12))
        let genres = Array(genreGroups(all).filter { $0.name != noGenre }.prefix(12))
        let playlists = UserLibrary.shared.playlists
        ScrollViewReader { proxy in
            List {
                header(count: all.count, loading: songs == nil)
                    .plainRow(top: 20, bottom: 8, horizontal: 20)
                    .id(listTop)
                    .onAppear { atTop = true }
                    .onDisappear { atTop = false }
                // last song = big card, the rest go in jump back in. no repeats
                if let last = played.first {
                    Hero(song: last) { playOrOpen(played, 0) }
                        .plainRow(top: 8, bottom: 6)
                }
                if !all.isEmpty {
                    PillButton(label: "Shuffle everything", icon: "shuffle") { Player.shared.play(all, shuffled: true) }
                        .plainRow(top: 6, bottom: 6)
                }
                DailyCard(songs: all) { song in
                    let list = sortSongs(all, UserLibrary.shared.sortOrder)
                    playOrOpen(list, list.firstIndex(of: song) ?? 0)
                }
                .plainRow(top: 8, bottom: 2)
                if played.count > 1 {
                    shelf("Jump back in") {
                        ForEach(Array(played.enumerated()).dropFirst(), id: \.element.id) { index, song in
                            HomeSongCard(song: song) { playOrOpen(played, index) }
                        }
                    }
                }
                if !added.isEmpty {
                    shelf("Recently added") {
                        ForEach(Array(added.enumerated()), id: \.element.id) { index, song in
                            HomeSongCard(song: song) { playOrOpen(added, index) }
                        }
                    }
                }
                if !playlists.isEmpty {
                    shelf("Your playlists") {
                        ForEach(playlists) { playlist in
                            let inIt = songsIn(playlist, all: all)
                            HomeTile(name: playlist.name, detail: songCount(inIt.count), songs: inIt, playlist: playlist) {
                                open("p:" + playlist.id)
                            }
                        }
                    }
                }
                if genres.count > 1 {
                    shelf("Genres") {
                        ForEach(genres, id: \.name) { group in
                            GenreTile(name: group.name, songs: group.songs) { open("g:" + group.name) }
                        }
                    }
                }
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
            .overlay(alignment: .bottomTrailing) {
                BackToTop(visible: !atTop) { withAnimation { proxy.scrollTo(listTop, anchor: .top) } }
            }
            .onChange(of: AppUI.shared.toTop) { _, _ in
                if visible { withAnimation { proxy.scrollTo(listTop, anchor: .top) } }
            }
        }
        .background { AppBackground() }
        .statusBarFade()
    }

    private func header(count: Int, loading: Bool) -> some View {
        HStack(spacing: 14) {
            LogoMark().frame(width: 34)
            VStack(alignment: .leading, spacing: 0) {
                Text("\(greeting), \(name)")
                    .font(.system(size: 28, weight: .bold))
                    .tracking(-0.6)
                    .lineLimit(2)
                    .minimumScaleFactor(0.8)
                Text(loading ? "Loading your library…" : "\(songCount(count)) on this device")
                    .font(.system(size: 13))
                    .foregroundStyle(Color.kikuSubtle)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Button {
                AppUI.shared.showSettings = true
            } label: {
                Image(systemName: "gearshape.fill")
                    .font(.system(size: 22))
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Settings")
        }
    }

    // shelf
    private func shelf<Cards: View>(_ title: String, @ViewBuilder cards: () -> Cards) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(title)
                .font(.system(size: 20, weight: .bold))
                .padding(.horizontal, 20)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(alignment: .top, spacing: 12) { cards() }
                    .padding(.horizontal, 16)
            }
        }
        .plainRow(top: 22, horizontal: 0)
    }

    // opens in playlists
    private func open(_ collection: String) {
        AppUI.shared.openCollection = collection
        withAnimation(.spring(response: 0.35, dampingFraction: 0.72)) { AppUI.shared.tab = .playlists }
    }
}

private struct HomeSongCard: View {
    let song: Song
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 2) {
                ArtImage(song: song, size: 320)
                    .frame(width: 140, height: 140)
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    .padding(.bottom, 6)
                Text(song.title).font(.system(size: 14, weight: .semibold)).lineLimit(1)
                Text(song.artist).font(.system(size: 12)).foregroundStyle(Color.kikuSubtle).lineLimit(1)
            }
            .frame(width: 140, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(BounceStyle())
        .accessibilityLabel("\(song.title), \(song.artist)")
    }
}

// shelf card
private struct HomeTile: View {
    let name: String
    let detail: String
    let songs: [Song]
    let playlist: Playlist?
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 2) {
                PlaylistCover(songs: songs, playlist: playlist)
                    .frame(width: 140, height: 140)
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    .padding(.bottom, 6)
                Text(name).font(.system(size: 14, weight: .semibold)).lineLimit(1)
                Text(detail).font(.system(size: 12)).foregroundStyle(Color.kikuSubtle).lineLimit(1)
            }
            .frame(width: 140, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(BounceStyle())
        .accessibilityLabel("\(name), \(detail)")
    }
}

// big last-played card, its cover blurred behind. grows w/ big text, no fixed height
private struct Hero: View {
    let song: Song
    let action: () -> Void

    var body: some View {
        let player = Player.shared
        let current = player.current?.id == song.id
        let playing = current && player.isPlaying
        HStack(spacing: 16) {
            ArtImage(song: song, size: 320, live: playing)
                .frame(width: 124, height: 124)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                .shadow(color: .black.opacity(0.4), radius: 12, y: 6)
            VStack(alignment: .leading, spacing: 2) {
                Text(current ? "NOW PLAYING" : "LAST PLAYED")
                    .font(.system(size: 11, weight: .semibold))
                    .tracking(1.3)
                    .foregroundStyle(Color.white.opacity(0.75))
                Text(song.title)
                    .font(.system(size: 21, weight: .heavy))
                    .foregroundStyle(Color.white)
                    .lineLimit(2)
                    // own label or the tour's tap on the mini player's title lands here instead
                    .accessibilityLabel(current ? "Now playing: \(song.title)" : "Last played: \(song.title)")
                Text(song.artist)
                    .font(.system(size: 13))
                    .foregroundStyle(Color.white.opacity(0.8))
                    .lineLimit(1)
                PillButton(label: playing ? "Pause" : "Play", icon: playing ? "pause.fill" : "play.fill") {
                    if current { player.togglePlay() } else { action() }
                }
                .frame(width: 118)
                .padding(.top, 10)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(16)
        .frame(minHeight: 156)
        .background {
            ZStack {
                LinearGradient(colors: [Color(hex: 0x0E2266), Color(hex: 0x050A1F)], startPoint: .topLeading, endPoint: .bottomTrailing)
                ArtImage(song: song, size: 160).blur(radius: 28).opacity(0.9)
                // words stay readable on any cover
                LinearGradient(colors: [.black.opacity(0.62), .black.opacity(0.18)], startPoint: .leading, endPoint: .trailing)
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Color.white.opacity(0.12), lineWidth: 1))
    }
}

// genre card spotify-browse style, cover tilted in the corner
private struct GenreTile: View {
    let name: String
    let songs: [Song]
    let action: () -> Void
    @State private var base = Color.kikuDefaultArt

    var body: some View {
        Button(action: action) {
            ZStack(alignment: .topLeading) {
                base
                LinearGradient(colors: [.black.opacity(0.1), .black.opacity(0.62)], startPoint: .topLeading, endPoint: .bottomTrailing)
                ArtImage(song: songs.first, size: 160)
                    .frame(width: 62, height: 62)
                    .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
                    .shadow(color: .black.opacity(0.4), radius: 6, y: 3)
                    .rotationEffect(.degrees(24))
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
                    .offset(x: 14, y: 6)
                VStack(alignment: .leading, spacing: 2) {
                    Text(name).font(.system(size: 17, weight: .bold)).foregroundStyle(Color.white).lineLimit(2)
                    Text(songCount(songs.count)).font(.system(size: 12)).foregroundStyle(Color.white.opacity(0.75))
                }
                .padding(12)
            }
            .frame(width: 156, height: 96)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(BounceStyle())
        .accessibilityLabel("\(name), \(songCount(songs.count))")
        .task(id: songs.first?.id) {
            guard let first = songs.first, let art = await ArtStore.shared.load(first, size: 160) else { return }
            withAnimation(.easeInOut(duration: 0.45)) { base = art.color }
        }
    }
}
