import SwiftUI

private enum Route: Hashable {
    case playlist(String)
    case genre(String)
}

struct PlaylistsView: View {
    @State private var path = [Route]()
    @State private var creating = false
    @State private var newName = ""

    var body: some View {
        let all = MusicLibrary.shared.songs ?? []
        let library = UserLibrary.shared
        NavigationStack(path: $path) {
            List {
                Text("Playlists")
                    .font(.system(size: 30, weight: .bold))
                    .tracking(-0.6)
                    .plainRow(top: 20, bottom: 10, horizontal: 20)
                ActionRow(icon: "plus", label: "New playlist") { creating = true }
                    .plainRow(top: 5, bottom: 5)
                CardRows(items: library.playlists.map { CardItem(name: $0.name, songs: songsIn($0, all: all), route: .playlist($0.id)) }) { path.append($0) }
                Text("By genre")
                    .font(.system(size: 18, weight: .bold))
                    .plainRow(top: 18, bottom: 6, horizontal: 20)
                if GenreSorter.shared.arranged {
                    if GenreSorter.shared.remaining > 0 {
                        Text("Finding genres online, \(GenreSorter.shared.remaining) left…")
                            .font(.system(size: 13))
                            .foregroundStyle(Color.kikuSubtle)
                            .plainRow(bottom: 6, horizontal: 20)
                    }
                    CardRows(items: genreGroups(all).map { CardItem(name: $0.name, songs: $0.songs, route: .genre($0.name)) }) { path.append($0) }
                } else {
                    ActionRow(icon: "square.on.circle.fill", label: "Arrange by genre", detail: "Looks up genres your files don't name online") {
                        GenreSorter.shared.answer(arrange: true)
                    }
                    .plainRow(top: 5, bottom: 5)
                }
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
            .background { AppBackground() }
            .statusBarFade()
            .toolbar(.hidden, for: .navigationBar)
            .toolbar(.hidden, for: .tabBar)
            .navigationDestination(for: Route.self) { route in
                switch route {
                case let .playlist(id):
                    PlaylistPage(playlistID: id)
                case let .genre(name):
                    GenrePage(genre: name)
                }
            }
            .alert("New playlist", isPresented: $creating) {
                TextField("Playlist name", text: $newName)
                Button("Create") {
                    if !newName.trimmed.isEmpty { library.createPlaylist(name: newName.trimmed) }
                    newName = ""
                }
                Button("Cancel", role: .cancel) { newName = "" }
            }
        }
    }
}

/// A row in the overview that does something, rather than opening songs.
private struct ActionRow: View {
    let icon: String
    let label: String
    var detail: String?
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: icon)
                    .font(.system(size: 26))
                    .foregroundStyle(.black)
                    .frame(width: 58, height: 58)
                    .background(Color.kikuGreen, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(label).font(.system(size: 16, weight: .semibold))
                    if let detail {
                        Text(detail).font(.system(size: 13)).foregroundStyle(Color.kikuSubtle)
                    }
                }
                Spacer(minLength: 0)
            }
            .padding(10)
            .liquidGlass(cornerRadius: 22)
            .contentShape(Rectangle())
        }
        .buttonStyle(BounceStyle())
        .accessibilityLabel(label)
    }
}

private struct CardItem: Identifiable {
    let name: String
    let songs: [Song]
    let route: Route
    var id: Route { route }
}

/// Playlists and genres as covers, two to a row, like an album shelf.
private struct CardRows: View {
    let items: [CardItem]
    let open: (Route) -> Void

    var body: some View {
        ForEach(Array(stride(from: 0, to: items.count, by: 2)), id: \.self) { start in
            HStack(alignment: .top, spacing: 10) {
                ForEach(items[start..<min(start + 2, items.count)]) { item in
                    CollectionCard(name: item.name, songs: item.songs) { open(item.route) }
                }
                if start + 1 == items.count { Color.clear.frame(maxWidth: .infinity) }
            }
            .plainRow(top: 5, bottom: 5)
        }
    }
}

private struct CollectionCard: View {
    let name: String
    let songs: [Song]
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 2) {
                PlaylistCover(songs: songs)
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    .padding(.bottom, 8)
                Text(name).font(.system(size: 16, weight: .semibold)).lineLimit(1)
                Text(songCount(songs.count)).font(.system(size: 13)).foregroundStyle(Color.kikuSubtle)
            }
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .liquidGlass(cornerRadius: 22)
            .contentShape(Rectangle())
        }
        .buttonStyle(BounceStyle())
        .accessibilityLabel("\(name), \(songCount(songs.count))")
    }
}

/// A square cover: four songs' art as a mosaic once there are enough, otherwise the first song's.
struct PlaylistCover: View {
    let songs: [Song]

    var body: some View {
        Color.clear
            .aspectRatio(1, contentMode: .fit)
            .overlay {
                if songs.count >= 4 {
                    VStack(spacing: 0) {
                        HStack(spacing: 0) { tile(0); tile(1) }
                        HStack(spacing: 0) { tile(2); tile(3) }
                    }
                } else {
                    ArtImage(song: songs.first)
                }
            }
            .clipped()
    }

    private func tile(_ index: Int) -> some View {
        ArtImage(song: songs[index]).frame(maxWidth: .infinity, maxHeight: .infinity).clipped()
    }
}

/// The top of an open playlist or genre: a big cover, tinted by its first song, and how long it all lasts.
private struct CollectionHeader: View {
    let title: String
    let songs: [Song]
    @State private var tint = Color.kikuDefaultArt

    var body: some View {
        VStack(spacing: 0) {
            PlaylistCover(songs: songs)
                .frame(width: 190, height: 190)
                .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
                .shadow(color: .black.opacity(0.5), radius: 24, y: 10)
            Text(title)
                .font(.system(size: 28, weight: .bold))
                .tracking(-0.5)
                .multilineTextAlignment(.center)
                .padding(.top, 18)
            Text(songs.isEmpty ? "No songs yet" : "\(songCount(songs.count)) · \(totalLength(songs))")
                .font(.system(size: 14))
                .foregroundStyle(Color.kikuSubtle)
                .padding(.top, 4)
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 8)
        .background {
            LinearGradient(colors: [tint.opacity(0.45), .clear], startPoint: .top, endPoint: .bottom)
                .padding(.top, -300) // the wash reaches up under the navigation bar
                .padding(.horizontal, -20)
        }
        .task(id: songs.first?.id) {
            guard let first = songs.first, let art = await ArtStore.shared.load(first, size: 160) else { return }
            withAnimation(.easeInOut(duration: 0.6)) { tint = art.color }
        }
    }
}

private struct GenrePage: View {
    let genre: String

    var body: some View {
        let all = MusicLibrary.shared.songs ?? []
        let songs = all.filter { ($0.genre.isEmpty ? noGenre : $0.genre).caseInsensitiveCompare(genre) == .orderedSame }
        SongListPage(songs: songs, loading: false, emptyText: "No songs left in this genre.") {
            CollectionHeader(title: genre, songs: songs)
                .plainRow(horizontal: 20)
        }
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// An open playlist: its cover and length, adding songs, renaming and deleting. Liked songs can only be added to.
private struct PlaylistPage: View {
    let playlistID: String
    @Environment(\.dismiss) private var dismiss
    @State private var renaming = false
    @State private var newName = ""
    @State private var deleting = false
    @State private var picking = false

    var body: some View {
        let all = MusicLibrary.shared.songs ?? []
        if let playlist = UserLibrary.shared.playlists.first(where: { $0.id == playlistID }) {
            let songs = songsIn(playlist, all: all)
            SongListPage(songs: songs, loading: false, emptyText: "This playlist is empty.\nTap Add songs to fill it.", playlist: playlist) {
                CollectionHeader(title: playlist.name, songs: songs)
                    .plainRow(horizontal: 20)
                HStack(spacing: 10) {
                    GlassPill(label: "Add songs", icon: "plus") { picking = true }
                    if playlist.id != likedID {
                        GlassIcon(icon: "pencil", label: "Rename playlist") {
                            newName = playlist.name
                            renaming = true
                        }
                        GlassIcon(icon: "trash", label: "Delete playlist") { deleting = true }
                    }
                }
                .plainRow(top: 14)
            }
            .navigationBarTitleDisplayMode(.inline)
            .sheet(isPresented: $picking) { SongPicker(playlistID: playlist.id, all: all) }
            .alert("Rename playlist", isPresented: $renaming) {
                TextField("Playlist name", text: $newName)
                Button("Save") {
                    if !newName.trimmed.isEmpty { UserLibrary.shared.renamePlaylist(id: playlist.id, name: newName.trimmed) }
                }
                Button("Cancel", role: .cancel) {}
            }
            .alert("Delete this playlist?", isPresented: $deleting) {
                Button("Delete", role: .destructive) {
                    UserLibrary.shared.deletePlaylist(id: playlist.id)
                    dismiss()
                }
                Button("Keep it", role: .cancel) {}
            } message: {
                Text("“\(playlist.name)” will be deleted. The songs stay on your device.")
            }
        }
    }
}

private struct GlassIcon: View {
    let icon: String
    let label: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: icon)
                .font(.system(size: 18))
                .foregroundStyle(.white)
                .frame(width: 48, height: 48)
                .liquidGlass(cornerRadius: 16)
                .contentShape(Rectangle())
        }
        .buttonStyle(BounceStyle())
        .accessibilityLabel(label)
    }
}

private struct SongPicker: View {
    let playlistID: String
    let all: [Song]
    @State private var query = ""

    var body: some View {
        let library = UserLibrary.shared
        let playlist = library.playlists.first { $0.id == playlistID }
        let search = query.trimmed
        let shown = sortSongs(all, library.sortOrder).filter { song in
            search.isEmpty || [song.title, song.artist, song.album].contains { $0.localizedCaseInsensitiveContains(search) }
        }
        NavigationStack {
            List {
                SearchField(query: $query, placeholder: "Find a song")
                    .plainRow(top: 4, bottom: 8)
                ForEach(shown) { song in
                    let added = playlist?.songPaths.contains(song.id) == true
                    Button {
                        library.toggleSong(playlistID: playlistID, path: song.id)
                    } label: {
                        HStack(spacing: 12) {
                            ArtImage(song: song)
                                .frame(width: 48, height: 48)
                                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                            VStack(alignment: .leading, spacing: 2) {
                                Text(song.title).font(.system(size: 15, weight: .medium)).lineLimit(1)
                                Text(song.artist).font(.system(size: 13)).foregroundStyle(Color.kikuSubtle).lineLimit(1)
                            }
                            Spacer(minLength: 0)
                            Image(systemName: added ? "checkmark.circle.fill" : "plus.circle")
                                .foregroundStyle(added ? Color.kikuGreen : Color.kikuSubtle)
                                .contentTransition(.symbolEffect(.replace))
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("\(song.title), \(added ? "in this playlist" : "add to this playlist")")
                    .plainRow(top: 8, bottom: 8, horizontal: 24)
                }
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
            .scrollDismissesKeyboard(.immediately)
            .navigationTitle("Add songs")
            .navigationBarTitleDisplayMode(.inline)
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
        .glassSheet()
    }
}
