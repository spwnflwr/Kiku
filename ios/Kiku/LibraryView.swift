import SwiftUI

func playOrOpen(_ list: [Song], _ index: Int) {
    if list.indices.contains(index), list[index].id == Player.shared.current?.id {
        AppUI.shared.showNowPlaying = true
    } else {
        Player.shared.play(list, start: index)
    }
}

extension View {
    /// Keeps the clock and status icons readable when a list scrolls under them.
    func statusBarFade() -> some View {
        overlay(alignment: .top) {
            GeometryReader { geometry in
                LinearGradient(
                    stops: [
                        .init(color: Color.kikuBg, location: 0),
                        .init(color: Color.kikuBg.opacity(0.97), location: 0.7),
                        .init(color: .clear, location: 1),
                    ],
                    startPoint: .top, endPoint: .bottom
                )
                .frame(height: geometry.safeAreaInsets.top + 14)
                .ignoresSafeArea(edges: .top)
            }
            .allowsHitTesting(false)
        }
    }
}

struct LibraryView: View {
    @AppStorage("name") private var name = ""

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
        NavigationStack {
            SongListPage(
                songs: all,
                loading: songs == nil,
                emptyText: "No music here yet.\nImport songs from Files, or find some on the Online page."
            ) {
                HStack(spacing: 14) {
                    LogoMark().frame(width: 34)
                    VStack(alignment: .leading, spacing: 0) {
                        Text("\(greeting), \(name)")
                            .font(.system(size: 28, weight: .bold))
                            .tracking(-0.6)
                            .lineLimit(2)
                            .minimumScaleFactor(0.8)
                        Text(songs == nil ? "Loading your library…" : "\(songCount(all.count)) on this device")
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
                .plainRow(top: 20, bottom: 8, horizontal: 20)
                DailyCard(songs: all) { song in
                    let list = sortSongs(all, UserLibrary.shared.sortOrder)
                    playOrOpen(list, list.firstIndex(of: song) ?? 0)
                }
                .plainRow(top: 8, bottom: 2)
            } footer: {
                if songs?.isEmpty == true {
                    PillButton(label: "Import songs", icon: "square.and.arrow.down") { AppUI.shared.showImporter = true }
                        .plainRow(bottom: 12, horizontal: 32)
                }
            }
            .toolbar(.hidden, for: .navigationBar)
        }
    }
}

/// A searchable, sortable list of songs, under whatever `header` the page puts on top.
struct SongListPage<Header: View, Footer: View>: View {
    let songs: [Song]
    let loading: Bool
    let emptyText: String
    var playlist: Playlist?
    @ViewBuilder let header: () -> Header
    @ViewBuilder let footer: () -> Footer

    @State private var query = ""

    private enum Row: Identifiable {
        case heading(String)
        case song(Song, Int)

        var id: String {
            switch self {
            case let .heading(name): return "heading:\(name)"
            case let .song(song, _): return song.id
            }
        }
    }

    init(
        songs: [Song], loading: Bool, emptyText: String, playlist: Playlist? = nil,
        @ViewBuilder header: @escaping () -> Header,
        @ViewBuilder footer: @escaping () -> Footer
    ) {
        self.songs = songs
        self.loading = loading
        self.emptyText = emptyText
        self.playlist = playlist
        self.header = header
        self.footer = footer
    }

    // What's typed settles here a moment after the typing stops, so a big library isn't filtered on every keystroke.
    @State private var search = ""

    // shortcut: this sorts on every redraw of the list; keep the result between redraws if huge libraries feel slow.
    private var shown: [Song] {
        let matching = search.isEmpty ? songs : songs.filter { song in
            [song.title, song.artist, song.album, song.genre].contains { $0.localizedCaseInsensitiveContains(search) }
        }
        return sortSongs(matching, UserLibrary.shared.sortOrder)
    }

    private func rows(_ list: [Song]) -> [Row] {
        let grouped = UserLibrary.shared.sortOrder == .genre && Set(list.map { $0.genre.lowercased() }).count > 1
        var out = [Row]()
        for (index, song) in list.enumerated() {
            if grouped && (index == 0 || list[index - 1].genre.lowercased() != song.genre.lowercased()) {
                out.append(.heading(song.genre.isEmpty ? noGenre : song.genre))
            }
            out.append(.song(song, index))
        }
        return out
    }

    var body: some View {
        let order = UserLibrary.shared.sortOrder
        let list = shown
        List {
            header()
            HStack(spacing: 10) {
                SearchField(query: $query, placeholder: "Songs, artists, albums")
                SortMenu(order: order)
            }
            .task(id: query) {
                if !query.trimmed.isEmpty { try? await Task.sleep(nanoseconds: 180_000_000) }
                if !Task.isCancelled { search = query.trimmed }
            }
            .plainRow(top: 12, bottom: 12)
            HStack(spacing: 10) {
                PillButton(label: "Play", icon: "play.fill") { if !list.isEmpty { playOrOpen(list, 0) } }
                GlassPill(label: "Shuffle", icon: "shuffle") { Player.shared.play(list, shuffled: true) }
            }
            .plainRow(top: 4, bottom: 4)
            if order == .genre && GenreSorter.shared.remaining > 0 {
                Text("Finding genres online, \(GenreSorter.shared.remaining) left…")
                    .font(.system(size: 13))
                    .foregroundStyle(Color.kikuSubtle)
                    .plainRow(top: 4, horizontal: 20)
            }
            if loading {
                ForEach(0..<8, id: \.self) { _ in SkeletonRow().plainRow(top: 8, bottom: 8) }
            }
            if !loading {
                if list.isEmpty {
                    EmptyState(message: query.trimmed.isEmpty ? emptyText : "Nothing matches “\(query)”")
                        .plainRow()
                    footer()
                } else {
                    ForEach(rows(list)) { row in
                        switch row {
                        case let .heading(name):
                            Text(name)
                                .font(.system(size: 18, weight: .bold))
                                .plainRow(top: 14, bottom: 4, horizontal: 20)
                        case let .song(song, index):
                            SongRow(song: song, detail: detail(song, order), playlist: playlist) { playOrOpen(list, index) }
                                .plainRow(top: 7, bottom: 7, horizontal: 16)
                        }
                    }
                }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .scrollDismissesKeyboard(.immediately)
        .animation(.spring(response: 0.4, dampingFraction: 0.85), value: list.map(\.id))
        .background { AppBackground() }
        .statusBarFade()
        .toolbar(.hidden, for: .tabBar)
    }

    private func detail(_ song: Song, _ order: SongOrder) -> String {
        order == .newest || order == .oldest ? formatDate(song.dateAdded) : formatTime(ms: song.durationMs)
    }
}

extension SongListPage where Footer == EmptyView {
    init(songs: [Song], loading: Bool, emptyText: String, playlist: Playlist? = nil, @ViewBuilder header: @escaping () -> Header) {
        self.init(songs: songs, loading: loading, emptyText: emptyText, playlist: playlist, header: header, footer: { EmptyView() })
    }
}

/// The sort order as one small dropdown beside the search, so the songs start sooner.
private struct SortMenu: View {
    let order: SongOrder

    var body: some View {
        Menu {
            Picker("Sort by", selection: Binding(get: { order }, set: { next in withAnimation { UserLibrary.shared.sort(by: next) } })) {
                ForEach(SongOrder.allCases) { Text($0.label).tag($0) }
            }
        } label: {
            HStack(spacing: 6) {
                Image(systemName: "arrow.up.arrow.down").font(.system(size: 13, weight: .semibold))
                Text(order.label).font(.system(size: 14, weight: .semibold))
                Image(systemName: "chevron.down").font(.system(size: 10, weight: .bold))
            }
            .lineLimit(1)
            .foregroundStyle(.white)
            .padding(.horizontal, 14)
            .frame(height: 50)
            .liquidGlass(cornerRadius: 18)
            .fixedSize()
        }
        .menuStyle(.button)
        .buttonStyle(.plain) // in a list row, only the pill itself opens it, never a tap on the search beside it
        .accessibilityLabel("Sort by \(order.label)")
        .accessibilityIdentifier("sort-menu")
    }
}

/// A song row's shape while the library is still being read.
private struct SkeletonRow: View {
    var body: some View {
        HStack(spacing: 14) {
            Skeleton(cornerRadius: 12).frame(width: 52, height: 52)
            VStack(alignment: .leading, spacing: 8) {
                Skeleton().frame(width: 180, height: 15)
                Skeleton().frame(width: 110, height: 12)
            }
            Spacer(minLength: 0)
        }
    }
}

// A paused song's row still shows which one it is, without looking like a glitch.
private let restBars: [Float] = [0.25, 0.45, 0.3, 0.55]

private struct SongRow: View {
    let song: Song
    let detail: String
    let playlist: Playlist?
    let onPlay: () -> Void

    var body: some View {
        let isCurrent = Player.shared.current?.id == song.id
        HStack(spacing: 4) {
            Button(action: onPlay) {
                HStack(spacing: 14) {
                    ArtImage(song: song, live: isCurrent)
                        .frame(width: 54, height: 54)
                        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                    VStack(alignment: .leading, spacing: 3) {
                        HStack(spacing: 8) {
                            if isCurrent {
                                SpectrumBars(bars: 4, color: .kikuGreen, rest: { restBars[$0] })
                                    .frame(width: 16, height: 16)
                            }
                            Text(song.title)
                                .font(.system(size: 16, weight: .medium))
                                .foregroundStyle(isCurrent ? Color.kikuGreen : Color.white)
                                .lineLimit(1)
                        }
                        Text("\(song.artist) • \(detail)")
                            .font(.system(size: 13))
                            .foregroundStyle(Color.kikuSubtle)
                            .lineLimit(1)
                    }
                    Spacer(minLength: 0)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("\(song.title), \(song.artist), \(detail)")
            SongMenu(song: song, playlist: playlist)
        }
        // Inside a playlist a swipe only takes the song out of it. Anywhere else it asks before deleting the file.
        .swipeActions(edge: .trailing) {
            if let playlist {
                Button {
                    UserLibrary.shared.toggleSong(playlistID: playlist.id, path: song.id)
                    AppUI.shared.say("Removed from \(playlist.name)")
                } label: {
                    Label("Remove", systemImage: "minus.circle")
                }
                .tint(Color(hex: 0x4A4A55))
            } else {
                Button {
                    AppUI.shared.songToDelete = song
                } label: {
                    Label("Delete", systemImage: "trash")
                }
                .tint(Color.kikuDanger)
            }
        }
    }
}

/// What the three dots on a song open: add it to a playlist, edit its details, remove or delete it.
private struct SongMenu: View {
    let song: Song
    let playlist: Playlist?
    @State private var editing = false
    @State private var creating = false

    var body: some View {
        let library = UserLibrary.shared
        Menu {
            Menu("Add to playlist") {
                Button("New playlist…") { creating = true }
                ForEach(library.playlists) { item in
                    Button {
                        library.toggleSong(playlistID: item.id, path: song.id)
                    } label: {
                        Label(item.name, systemImage: item.songPaths.contains(song.id) ? "checkmark.circle.fill" : "music.note.list")
                    }
                }
            }
            Button {
                library.toggleLiked(song)
            } label: {
                Label(library.isLiked(song) ? "Remove from Liked songs" : "Like", systemImage: library.isLiked(song) ? "heart.slash" : "heart")
            }
            Button("Edit song details") { editing = true }
            if let playlist {
                Button("Remove from this playlist") { library.toggleSong(playlistID: playlist.id, path: song.id) }
            }
            Button("Delete from device", role: .destructive) { AppUI.shared.songToDelete = song }
        } label: {
            Image(systemName: "ellipsis")
                .rotationEffect(.degrees(90))
                .foregroundStyle(Color.kikuSubtle)
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .accessibilityLabel("More options for \(song.title)")
        .sheet(isPresented: $editing) { EditSongSheet(song: song) }
        .sheet(isPresented: $creating) {
            PlaylistDetailsSheet(start: nil, songs: [song]) { name, description, cover in
                library.createPlaylist(name: name, songPaths: [song.id], description: description, cover: cover)
            }
        }
    }
}

/// Fixes a song's details everywhere in Kiku. Lyrics are looked up again with the new names, which also fixes wrong lyrics.
private struct EditSongSheet: View {
    let song: Song
    @State private var title: String
    @State private var artist: String
    @State private var album: String
    @State private var genre: String
    @Environment(\.dismiss) private var dismiss

    init(song: Song) {
        self.song = song
        _title = State(initialValue: song.title)
        _artist = State(initialValue: song.artist == unknownArtist ? "" : song.artist)
        _album = State(initialValue: song.album)
        _genre = State(initialValue: song.genre)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Title", text: $title)
                    TextField("Artist", text: $artist)
                    TextField("Album", text: $album)
                    TextField("Genre", text: $genre)
                } footer: {
                    Text("Changes show in Kiku. The music file itself isn't changed.")
                }
                if UserLibrary.shared.isEdited(song) {
                    Button("Undo my edits") {
                        UserLibrary.shared.undoEdit(song)
                        dismiss()
                    }
                }
            }
            .scrollContentBackground(.hidden)
            .navigationTitle("Edit song details")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        UserLibrary.shared.edit(song, title: title.trimmed, artist: artist.trimmed, album: album.trimmed, genre: cleanGenre(genre) ?? "")
                        dismiss()
                    }
                    .disabled(title.trimmed.isEmpty)
                }
            }
        }
        .glassSheet()
    }
}
