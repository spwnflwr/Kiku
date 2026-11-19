import Foundation
import Observation

// MARK: - Sorting

enum SongOrder: String, CaseIterable, Identifiable {
    case titleAz, titleZa, artist, album, genre, newest, oldest

    var id: String { rawValue }

    var label: String {
        switch self {
        case .titleAz: return "A–Z"
        case .titleZa: return "Z–A"
        case .artist: return "Artist"
        case .album: return "Album"
        case .genre: return "Genre"
        case .newest: return "Newest"
        case .oldest: return "Oldest"
        }
    }
}

// Ignores case and accents, and sorts letters the way the phone's language does.
private func collate(_ a: String, _ b: String) -> ComparisonResult {
    a.compare(b, options: [.caseInsensitive, .diacriticInsensitive], range: nil, locale: .current)
}

/// Songs missing what's being sorted on go last. Ties fall back to the title, so the order never looks random.
func sortSongs(_ songs: [Song], _ order: SongOrder) -> [Song] {
    func byTitle(_ a: Song, _ b: Song) -> Bool { collate(a.title, b.title) == .orderedAscending }
    func by(_ a: String, _ b: String, then next: () -> Bool) -> Bool {
        let result = collate(a, b)
        return result == .orderedSame ? next() : result == .orderedAscending
    }
    return songs.sorted { a, b in
        switch order {
        case .titleAz:
            return byTitle(a, b)
        case .titleZa:
            return collate(a.title, b.title) == .orderedDescending
        case .artist:
            if (a.artist == unknownArtist) != (b.artist == unknownArtist) { return b.artist == unknownArtist }
            return by(a.artist, b.artist) { by(a.album, b.album) { byTitle(a, b) } }
        case .album:
            if a.album.isEmpty != b.album.isEmpty { return b.album.isEmpty }
            return by(a.album, b.album) { byTitle(a, b) }
        case .genre:
            if a.genre.isEmpty != b.genre.isEmpty { return b.genre.isEmpty }
            return by(a.genre, b.genre) { by(a.artist, b.artist) { byTitle(a, b) } }
        case .newest:
            return a.dateAdded == b.dateAdded ? byTitle(a, b) : a.dateAdded > b.dateAdded
        case .oldest:
            return a.dateAdded == b.dateAdded ? byTitle(a, b) : a.dateAdded < b.dateAdded
        }
    }
}

/// Each genre and its songs, whatever the capitalisation, with the songs nobody knows about last.
func genreGroups(_ songs: [Song]) -> [(name: String, songs: [Song])] {
    let groups = Dictionary(grouping: songs) { ($0.genre.isEmpty ? noGenre : $0.genre).lowercased() }
    return groups.values
        .map { (name: $0[0].genre.isEmpty ? noGenre : $0[0].genre, songs: $0) }
        .sorted { a, b in
            if (a.name == noGenre) != (b.name == noGenre) { return b.name == noGenre }
            return collate(a.name, b.name) == .orderedAscending
        }
}

func songCount(_ count: Int) -> String { "\(count) \(count == 1 ? "song" : "songs")" }

func totalLength(_ songs: [Song]) -> String {
    let minutes = (songs.reduce(0) { $0 + $1.durationMs } + 30_000) / 60_000
    return minutes < 60 ? "\(minutes) min" : "\(minutes / 60) hr \(minutes % 60) min"
}

let likedID = "liked"

func formatTime(ms: Int) -> String {
    let seconds = max(ms, 0) / 1000
    return String(format: "%d:%02d", seconds / 60, seconds % 60)
}

func formatDate(_ date: Date) -> String {
    date.formatted(date: .abbreviated, time: .omitted)
}

// MARK: - What the person has organised

struct Playlist: Identifiable, Codable, Hashable {
    let id: String
    var name: String
    var songPaths: [String]
    var description: String
    /// A picture the person chose, kept by `Covers`; empty means the songs' own art makes the cover.
    var cover: String

    init(id: String, name: String, songPaths: [String], description: String = "", cover: String = "") {
        self.id = id
        self.name = name
        self.songPaths = songPaths
        self.description = description
        self.cover = cover
    }

    // Playlists saved before 1.5 have no description or picture.
    init(from decoder: Decoder) throws {
        let saved = try decoder.container(keyedBy: CodingKeys.self)
        id = try saved.decode(String.self, forKey: .id)
        name = try saved.decode(String.self, forKey: .name)
        songPaths = try saved.decode([String].self, forKey: .songPaths)
        description = try saved.decodeIfPresent(String.self, forKey: .description) ?? ""
        cover = try saved.decodeIfPresent(String.self, forKey: .cover) ?? ""
    }
}

/// A playlist as plain text to share: its name, what it's about, and its songs in order.
func shareText(_ playlist: Playlist, songs: [Song]) -> String {
    var lines = [playlist.name]
    if !playlist.description.trimmed.isEmpty { lines.append(playlist.description.trimmed) }
    lines.append("\(songCount(songs.count)) · \(totalLength(songs))")
    lines.append("")
    for (i, song) in songs.enumerated() { lines.append("\(i + 1). \(song.title) – \(song.artist)") }
    return lines.joined(separator: "\n")
}

private struct SongEdit: Codable {
    var title: String
    var artist: String
    var album: String
    var genre: String
}

/// Playlists, edited song details and the sort order. Edits live here, so the music files themselves are never changed.
@Observable final class UserLibrary {
    static let shared = UserLibrary()

    private(set) var playlists = [Playlist]()
    private(set) var sortOrder = SongOrder.titleAz
    @ObservationIgnored private var edits = [String: SongEdit]()
    private let defaults = UserDefaults.standard

    private init() {
        sortOrder = defaults.string(forKey: "sort").flatMap(SongOrder.init(rawValue:)) ?? .titleAz
        if let data = defaults.data(forKey: "playlists"), let saved = try? JSONDecoder().decode([Playlist].self, from: data) {
            playlists = saved
            // A deleted playlist's picture was kept for an Undo until now. Only once the playlists were read, never on a guess.
            Covers.prune(keeping: Set(saved.map(\.cover)))
        }
        if let data = defaults.data(forKey: "edits"), let saved = try? JSONDecoder().decode([String: SongEdit].self, from: data) {
            edits = saved
        }
    }

    func sort(by order: SongOrder) {
        sortOrder = order
        defaults.set(order.rawValue, forKey: "sort")
    }

    func withEdits(_ song: Song) -> Song {
        guard let edit = edits[song.id] else { return song }
        var edited = song
        edited.title = edit.title
        edited.artist = edit.artist
        edited.album = edit.album
        if !edit.genre.isEmpty { edited.genre = edit.genre }
        return edited
    }

    func isEdited(_ song: Song) -> Bool { edits[song.id] != nil }

    func edit(_ song: Song, title: String, artist: String, album: String, genre: String) {
        edits[song.id] = SongEdit(title: title, artist: artist.isEmpty ? unknownArtist : artist, album: album, genre: genre)
        saveEdits()
        forgetLyrics(song)
        MusicLibrary.shared.reload()
    }

    func undoEdit(_ song: Song) {
        edits[song.id] = nil
        saveEdits()
        forgetLyrics(song)
        MusicLibrary.shared.reload()
    }

    func createPlaylist(name: String, songPaths: [String] = [], description: String = "", cover: String = "") {
        playlists.append(Playlist(id: UUID().uuidString, name: name, songPaths: songPaths, description: description, cover: cover))
        savePlaylists()
    }

    func editPlaylist(id: String, name: String, description: String, cover: String) {
        update(id) {
            $0.name = name
            $0.description = description
            $0.cover = cover
        }
    }

    func toggleSong(playlistID: String, path: String) {
        update(playlistID) { playlist in
            if let position = playlist.songPaths.firstIndex(of: path) {
                playlist.songPaths.remove(at: position)
            } else {
                playlist.songPaths.append(path)
            }
        }
    }

    func isLiked(_ song: Song) -> Bool {
        playlists.first { $0.id == likedID }?.songPaths.contains(song.id) == true
    }

    /// Liked songs is an ordinary playlist that appears with the first like.
    func toggleLiked(_ song: Song) {
        if !playlists.contains(where: { $0.id == likedID }) { playlists.insert(Playlist(id: likedID, name: "Liked songs", songPaths: []), at: 0) }
        toggleSong(playlistID: likedID, path: song.id)
    }

    /// Its picture stays until Kiku next starts, so an Undo can bring the playlist back whole.
    func deletePlaylist(id: String) {
        playlists.removeAll { $0.id == id }
        savePlaylists()
    }

    /// A playlist deleted by mistake, back where it was.
    func restorePlaylist(_ playlist: Playlist, at index: Int) {
        guard !playlists.contains(where: { $0.id == playlist.id }) else { return }
        playlists.insert(playlist, at: min(max(index, 0), playlists.count))
        savePlaylists()
    }

    /// A song taken out of a playlist by mistake, back where it was.
    func putBack(playlistID: String, path: String, at index: Int) {
        update(playlistID) { playlist in
            if !playlist.songPaths.contains(path) { playlist.songPaths.insert(path, at: min(max(index, 0), playlist.songPaths.count)) }
        }
    }

    /// A deleted file takes its playlist entries and edits with it, so a new file at that path starts clean.
    func forgetSong(_ song: Song) {
        for index in playlists.indices { playlists[index].songPaths.removeAll { $0 == song.id } }
        savePlaylists()
        if edits.removeValue(forKey: song.id) != nil { saveEdits() }
        GenreSorter.shared.forget(song.id)
    }

    private func update(_ id: String, change: (inout Playlist) -> Void) {
        guard let index = playlists.firstIndex(where: { $0.id == id }) else { return }
        change(&playlists[index])
        savePlaylists()
    }

    private func savePlaylists() {
        defaults.set(try? JSONEncoder().encode(playlists), forKey: "playlists")
    }

    private func saveEdits() {
        defaults.set(try? JSONEncoder().encode(edits), forKey: "edits")
    }
}

func songsIn(_ playlist: Playlist, all: [Song]) -> [Song] {
    let byPath = Dictionary(all.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
    return playlist.songPaths.compactMap { byPath[$0] } // a file removed outside Kiku simply stops showing
}
