import PhotosUI
import SwiftUI

private enum Route: Hashable {
    case playlist(String)
    case genre(String)
}

struct PlaylistsView: View {
    @State private var path = [Route]()
    @State private var creating = false
    @State private var atTop = true
    @Environment(\.pageVisible) private var visible

    var body: some View {
        let all = MusicLibrary.shared.songs ?? []
        let library = UserLibrary.shared
        NavigationStack(path: $path) {
            ScrollViewReader { proxy in
                List {
                    Text("Playlists")
                        .font(.system(size: 30, weight: .bold))
                        .tracking(-0.6)
                        .plainRow(top: 20, bottom: 10, horizontal: 20)
                        .id(listTop)
                        .onAppear { atTop = true }
                        .onDisappear { atTop = false }
                    ActionRow(icon: "plus", label: "New playlist") { creating = true }
                        .plainRow(top: 5, bottom: 5)
                    CardRows(items: library.playlists.map { CardItem(name: $0.name, songs: songsIn($0, all: all), route: .playlist($0.id), playlist: $0) }) { path.append($0) }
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
                .overlay(alignment: .bottomTrailing) {
                    BackToTop(visible: !atTop) { withAnimation { proxy.scrollTo(listTop, anchor: .top) } }
                }
                // retap: back then top
                .onChange(of: AppUI.shared.toTop) { _, _ in
                    guard visible else { return }
                    if path.isEmpty { withAnimation { proxy.scrollTo(listTop, anchor: .top) } } else { path.removeAll() }
                }
            }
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
            .sheet(isPresented: $creating) {
                PlaylistDetailsSheet(start: nil, songs: []) { name, description, cover in
                    library.createPlaylist(name: name, description: description, cover: cover)
                }
            }
        }
        // from home
        .task(id: AppUI.shared.openCollection) {
            guard let picked = AppUI.shared.openCollection else { return }
            let id = String(picked.dropFirst(2))
            if picked.hasPrefix("p:") { path = [.playlist(id)] } else if picked.hasPrefix("g:") { path = [.genre(id)] }
            AppUI.shared.openCollection = nil
        }
    }
}

// action row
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
                    .background(Color.kikuAccent, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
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
    var playlist: Playlist?
    var id: Route { route }
}

// cover grid
private struct CardRows: View {
    let items: [CardItem]
    let open: (Route) -> Void

    var body: some View {
        ForEach(Array(stride(from: 0, to: items.count, by: 2)), id: \.self) { start in
            HStack(alignment: .top, spacing: 16) {
                ForEach(items[start..<min(start + 2, items.count)]) { item in
                    CollectionCard(name: item.name, songs: item.songs, playlist: item.playlist) { open(item.route) }
                }
                if start + 1 == items.count { Color.clear.frame(maxWidth: .infinity) }
            }
            .plainRow(top: 9, bottom: 9, horizontal: 20)
        }
    }
}

// playlist tile, bare like home's. tap = open, the button = play
private struct CollectionCard: View {
    let name: String
    let songs: [Song]
    var playlist: Playlist?
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 2) {
                PlaylistCover(songs: songs, playlist: playlist)
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    .shadow(color: .black.opacity(0.35), radius: 10, y: 5)
                    .padding(.bottom, 10)
                Text(name).font(.system(size: 16, weight: .semibold)).lineLimit(1)
                Text(songCount(songs.count)).font(.system(size: 13)).foregroundStyle(Color.kikuSubtle).lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(BounceStyle())
        .accessibilityLabel("\(name), \(songCount(songs.count))")
        .overlay {
            // play button on top
            if !songs.isEmpty {
                GeometryReader { geometry in
                    let side = geometry.size.width
                    CardPlayButton(name: name, songs: songs).position(x: side - 29, y: side - 29)
                }
            }
        }
    }
}

// play from card
private struct CardPlayButton: View {
    let name: String
    let songs: [Song]

    var body: some View {
        Button {
            Player.shared.play(sortSongs(songs, UserLibrary.shared.sortOrder), start: 0)
        } label: {
            Image(systemName: "play.fill")
                .font(.system(size: 17, weight: .bold))
                .foregroundStyle(.black)
                .offset(x: 1)
                .frame(width: 42, height: 42)
                .background(Circle().fill(Color.kikuAccent))
                .shadow(color: .black.opacity(0.35), radius: 6, y: 3)
        }
        .buttonStyle(BounceStyle())
        .accessibilityLabel("Play \(name)")
    }
}

// playlist cover
struct PlaylistCover: View {
    let songs: [Song]
    var playlist: Playlist?

    var body: some View {
        Color.clear
            .aspectRatio(1, contentMode: .fit)
            .overlay {
                if let name = playlist?.cover, !name.isEmpty {
                    PlaylistPicture(name: name)
                } else if playlist?.id == likedID {
                    LikedCover()
                } else if songs.count >= 4 {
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

let likedBlue = [Color(hex: 0x7CC4FF), Color(hex: 0x2F4BD8), Color(hex: 0x16206E)]

// liked = blue + heart, not some random album
private struct LikedCover: View {
    var body: some View {
        GeometryReader { geometry in
            ZStack {
                LinearGradient(colors: likedBlue, startPoint: .topLeading, endPoint: .bottomTrailing)
                Image(systemName: "heart.fill")
                    .font(.system(size: geometry.size.width * 0.36))
                    .foregroundStyle(.white)
            }
        }
    }
}

// playlist pic
private struct PlaylistPicture: View {
    let name: String
    @State private var art: Art?

    var body: some View {
        Color.clear
            .overlay {
                if let art {
                    Image(uiImage: art.image).resizable().scaledToFill()
                } else {
                    LinearGradient(colors: [Color(hex: 0x3B3552), Color(hex: 0x17161C)], startPoint: .topLeading, endPoint: .bottomTrailing)
                }
            }
            .clipped()
            .task(id: name) {
                guard let url = Covers.url(name) else { return }
                art = await ArtStore.shared.loadPicture(url, size: 400)
            }
    }
}

// collection header
private struct CollectionHeader: View {
    let title: String
    let songs: [Song]
    var playlist: Playlist?
    @State private var tint = Color.kikuDefaultArt

    var body: some View {
        VStack(spacing: 0) {
            PlaylistCover(songs: songs, playlist: playlist)
                .frame(width: 190, height: 190)
                .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
                .shadow(color: .black.opacity(0.5), radius: 24, y: 10)
            Text(title)
                .font(.system(size: 28, weight: .bold))
                .tracking(-0.5)
                .multilineTextAlignment(.center)
                .padding(.top, 18)
            if let description = playlist?.description.trimmed, !description.isEmpty {
                Text(description)
                    .font(.system(size: 14))
                    .foregroundStyle(Color.white.opacity(0.8))
                    .multilineTextAlignment(.center)
                    .lineLimit(3)
                    .padding(.horizontal, 12)
                    .padding(.top, 6)
            }
            Text(songs.isEmpty ? "No songs yet" : "\(songCount(songs.count)) · \(totalLength(songs))")
                .font(.system(size: 14))
                .foregroundStyle(Color.kikuSubtle)
                .padding(.top, 4)
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 8)
        .background {
            LinearGradient(colors: [tint.opacity(0.45), .clear], startPoint: .top, endPoint: .bottom)
                .padding(.top, -300) // wash under nav bar
                .padding(.horizontal, -20)
        }
        .task(id: "\(playlist?.cover ?? "")|\(songs.first?.id ?? "")") {
            if playlist?.id == likedID, (playlist?.cover ?? "").isEmpty {
                withAnimation(.easeInOut(duration: 0.6)) { tint = likedBlue[1] }
                return
            }
            var art: Art?
            if let name = playlist?.cover, let url = Covers.url(name) { art = await ArtStore.shared.loadPicture(url, size: 160) }
            if art == nil, let first = songs.first { art = await ArtStore.shared.load(first, size: 160) }
            guard let art else { return }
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
                .id(listTop)
        }
        .navigationBarTitleDisplayMode(.inline)
    }
}

// playlist page
private struct PlaylistPage: View {
    let playlistID: String
    @Environment(\.dismiss) private var dismiss
    @State private var editing = false
    @State private var deleting = false
    @State private var picking = false

    var body: some View {
        let all = MusicLibrary.shared.songs ?? []
        if let playlist = UserLibrary.shared.playlists.first(where: { $0.id == playlistID }) {
            let songs = songsIn(playlist, all: all)
            SongListPage(songs: songs, loading: false, emptyText: "This playlist is empty.\nTap Add songs to fill it.", playlist: playlist) {
                CollectionHeader(title: playlist.name, songs: songs, playlist: playlist)
                    .plainRow(horizontal: 20)
                    .id(listTop)
                HStack(spacing: 10) {
                    GlassPill(label: "Add songs", icon: "plus") { picking = true }
                    ShareLink(item: shareText(playlist, songs: songs)) {
                        Image(systemName: "square.and.arrow.up")
                            .font(.system(size: 18))
                            .foregroundStyle(.white)
                            .frame(width: 48, height: 48)
                            .liquidGlass(cornerRadius: 16)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(BounceStyle())
                    .accessibilityLabel("Share this playlist")
                    if playlist.id != likedID {
                        GlassIcon(icon: "pencil", label: "Edit name, picture and description") { editing = true }
                        GlassIcon(icon: "trash", label: "Delete playlist") { deleting = true }
                    }
                }
                .plainRow(top: 14)
            }
            .navigationBarTitleDisplayMode(.inline)
            .sheet(isPresented: $picking) { SongPicker(playlistID: playlist.id, all: all) }
            .sheet(isPresented: $editing) {
                PlaylistDetailsSheet(start: playlist, songs: songs) { name, description, cover in
                    UserLibrary.shared.editPlaylist(id: playlist.id, name: name, description: description, cover: cover)
                }
            }
            .alert("Delete this playlist?", isPresented: $deleting) {
                Button("Delete", role: .destructive) {
                    let at = UserLibrary.shared.playlists.firstIndex { $0.id == playlist.id } ?? 0
                    UserLibrary.shared.deletePlaylist(id: playlist.id)
                    AppUI.shared.say("Deleted “\(playlist.name)”") { UserLibrary.shared.restorePlaylist(playlist, at: at) }
                    dismiss()
                }
                Button("Keep it", role: .cancel) {}
            } message: {
                Text("“\(playlist.name)” will be deleted. The songs stay on your device.")
            }
        }
    }
}

// playlist editor
struct PlaylistDetailsSheet: View {
    let start: Playlist?
    let songs: [Song]
    let onDone: (String, String, String) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var name: String
    @State private var description: String
    @State private var cover: String
    @State private var pick: PhotosPickerItem?
    @State private var importing = false
    @State private var problem: String?

    init(start: Playlist?, songs: [Song], onDone: @escaping (String, String, String) -> Void) {
        self.start = start
        self.songs = songs
        self.onDone = onDone
        _name = State(initialValue: start?.name ?? "")
        _description = State(initialValue: start?.description ?? "")
        _cover = State(initialValue: start?.cover ?? "")
    }

    private func useCover(_ next: String) {
        if cover != (start?.cover ?? "") { Covers.delete(cover) } // replaced pick
        cover = next
    }

    private func cancel() {
        if cover != (start?.cover ?? "") { Covers.delete(cover) }
        dismiss()
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    PhotosPicker(selection: $pick, matching: .images) {
                        ZStack {
                            PlaylistCover(songs: songs, playlist: Playlist(id: "", name: name, songPaths: [], cover: cover))
                                .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                            if importing {
                                ProgressView().tint(.white)
                            } else if cover.isEmpty {
                                Image(systemName: "photo.badge.plus").font(.system(size: 30)).foregroundStyle(.white)
                            }
                        }
                        .frame(width: 160, height: 160)
                        .shadow(color: .black.opacity(0.4), radius: 18, y: 8)
                    }
                    .buttonStyle(BounceStyle())
                    .accessibilityLabel(cover.isEmpty ? "Choose a picture" : "Change the picture")
                    if !cover.isEmpty {
                        Button("Remove picture", role: .destructive) { useCover("") }
                    }
                    TextField("Playlist name", text: $name)
                        .textFieldStyle(.plain)
                        .padding(14)
                        .liquidGlass(cornerRadius: 14)
                        .accessibilityIdentifier("playlist-name")
                    TextField("Description (optional)", text: $description, axis: .vertical)
                        .lineLimit(2...5)
                        .textFieldStyle(.plain)
                        .padding(14)
                        .liquidGlass(cornerRadius: 14)
                    if let problem {
                        Text(problem).font(.system(size: 13)).foregroundStyle(Color.kikuDanger)
                    }
                }
                .padding(24)
            }
            .scrollDismissesKeyboard(.immediately)
            .navigationTitle(start == nil ? "New playlist" : "Edit details")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel", action: cancel) }
                ToolbarItem(placement: .confirmationAction) {
                    Button(start == nil ? "Create" : "Save") {
                        if let start, start.cover != cover { Covers.delete(start.cover) } // old pic
                        onDone(name.trimmed, description.trimmed, cover)
                        dismiss()
                    }
                    .disabled(name.trimmed.isEmpty)
                    .accessibilityIdentifier("playlist-done")
                }
            }
        }
        .onChange(of: pick) { _, item in
            guard let item else { return }
            importing = true
            Task {
                let data = try? await item.loadTransferable(type: Data.self)
                let copied = data.flatMap { Covers.importPicture($0) }
                importing = false
                problem = copied == nil ? "Kiku couldn't open that picture." : nil
                if let copied { useCover(copied) }
                pick = nil
            }
        }
        .interactiveDismissDisabled() // cancel/create only, no leftover pics
        .presentationDetents([.large])
        .glassSheet()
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
                                .foregroundStyle(added ? Color.kikuAccent : Color.kikuSubtle)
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
