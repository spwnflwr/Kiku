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
                ForEach(library.playlists) { playlist in
                    SongGroupRow(name: playlist.name, songs: songsIn(playlist, all: all)) { path.append(.playlist(playlist.id)) }
                        .plainRow(top: 5, bottom: 5)
                }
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
                    ForEach(genreGroups(all), id: \.name) { group in
                        SongGroupRow(name: group.name, songs: group.songs) { path.append(.genre(group.name)) }
                            .plainRow(top: 5, bottom: 5)
                    }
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

private struct SongGroupRow: View {
    let name: String
    let songs: [Song]
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                ArtImage(song: songs.first)
                    .frame(width: 58, height: 58)
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(name).font(.system(size: 16, weight: .semibold)).lineLimit(1)
                    Text(songCount(songs.count)).font(.system(size: 13)).foregroundStyle(Color.kikuSubtle)
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").foregroundStyle(Color.kikuSubtle)
            }
            .padding(10)
            .liquidGlass(cornerRadius: 22)
            .contentShape(Rectangle())
        }
        .buttonStyle(BounceStyle())
        .accessibilityLabel("\(name), \(songCount(songs.count))")
    }
}

private struct GenrePage: View {
    let genre: String

    var body: some View {
        let all = MusicLibrary.shared.songs ?? []
        let songs = all.filter { ($0.genre.isEmpty ? noGenre : $0.genre).caseInsensitiveCompare(genre) == .orderedSame }
        SongListPage(songs: songs, loading: false, emptyText: "No songs left in this genre.") {
            Text(songCount(songs.count))
                .font(.system(size: 13))
                .foregroundStyle(Color.kikuSubtle)
                .plainRow(top: 4, horizontal: 20)
        }
        .navigationTitle(genre)
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// An open playlist: its name, and adding songs, renaming and deleting.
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
                Text(songCount(songs.count))
                    .font(.system(size: 13))
                    .foregroundStyle(Color.kikuSubtle)
                    .plainRow(top: 4, horizontal: 20)
                HStack(spacing: 10) {
                    GlassPill(label: "Add songs", icon: "plus") { picking = true }
                    GlassIcon(icon: "pencil", label: "Rename playlist") {
                        newName = playlist.name
                        renaming = true
                    }
                    GlassIcon(icon: "trash", label: "Delete playlist") { deleting = true }
                }
                .plainRow(top: 10)
            }
            .navigationTitle(playlist.name)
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

    var body: some View {
        let library = UserLibrary.shared
        let playlist = library.playlists.first { $0.id == playlistID }
        NavigationStack {
            List(sortSongs(all, library.sortOrder)) { song in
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
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("\(song.title), \(added ? "in this playlist" : "add to this playlist")")
                .plainRow(top: 8, bottom: 8, horizontal: 24)
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
            .navigationTitle("Add songs")
            .navigationBarTitleDisplayMode(.inline)
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
        .presentationBackground(.ultraThinMaterial)
    }
}
