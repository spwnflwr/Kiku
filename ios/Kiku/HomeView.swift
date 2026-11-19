import SwiftUI

/// The songs played lately, newest first, by their path, kept between runs for the Home page.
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

/// The id of each page's first row, which going back to the top scrolls to.
let listTop = "list-top"

/// A round button that appears once a list is scrolled a way down, and takes it back to the top.
struct BackToTop: View {
    let visible: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: "chevron.up")
                .font(.system(size: 18, weight: .semibold))
                .foregroundStyle(.white)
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

/// Where Kiku opens: a greeting, Music of the Day, then shelves of what was played lately, what's new, the playlists
/// and the genres.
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
                if !all.isEmpty {
                    PillButton(label: "Shuffle everything", icon: "shuffle") { Player.shared.play(all, shuffled: true) }
                        .plainRow(top: 6, bottom: 6)
                }
                DailyCard(songs: all) { song in
                    let list = sortSongs(all, UserLibrary.shared.sortOrder)
                    playOrOpen(list, list.firstIndex(of: song) ?? 0)
                }
                .plainRow(top: 8, bottom: 2)
                if !played.isEmpty {
                    shelf("Jump back in") {
                        ForEach(Array(played.enumerated()), id: \.element.id) { index, song in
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
                            HomeTile(name: group.name, detail: songCount(group.songs.count), songs: group.songs, playlist: nil) {
                                open("g:" + group.name)
                            }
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

    /// A titled row of cards that scrolls sideways.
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

    /// A playlist or genre opens on the Playlists page.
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

/// A playlist or genre on a shelf.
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
