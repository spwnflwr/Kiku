import Foundation
import Observation

// unknown genre
let noGenre = "Other"

private let lookupPauseNanoseconds: UInt64 = 3_200_000_000 // ~20 req/min or apple gets mad
private let notGenres: Set<String> = ["unknown", "<unknown>", "other", "none", "genre", "misc", "music"]

// genre spellings
private let sameGenre: [String: String] = [
    "hip hop": "Hip-Hop", "hip-hop": "Hip-Hop", "hiphop": "Hip-Hop", "rap": "Hip-Hop", "hip-hop/rap": "Hip-Hop", "rap/hip hop": "Hip-Hop",
    "r&b": "R&B", "rnb": "R&B", "r'n'b": "R&B", "r & b": "R&B", "rhythm and blues": "R&B", "r&b/soul": "R&B",
    "electronica": "Electronic", "electro": "Electronic", "edm": "Electronic",
    "alt": "Alternative", "alt rock": "Alternative", "alt-rock": "Alternative", "alternative rock": "Alternative",
    "kpop": "K-Pop", "k pop": "K-Pop", "k-pop": "K-Pop", "jpop": "J-Pop", "j pop": "J-Pop", "j-pop": "J-Pop",
    "lofi": "Lo-Fi", "lo fi": "Lo-Fi", "lo-fi": "Lo-Fi",
    "ost": "Soundtrack", "original soundtrack": "Soundtrack", "soundtracks": "Soundtrack", "score": "Soundtrack",
    "singer/songwriter": "Singer-Songwriter", "singer-songwriter": "Singer-Songwriter", "singer songwriter": "Singer-Songwriter",
]

// clean genre
func cleanGenre(_ raw: String?) -> String? {
    let whole = (raw ?? "").removing(pattern: #"^\s*\(\d+\)"#).replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression).trimmed
    if let same = sameGenre[whole.lowercased()] { return same }
    let parts = whole.split(whereSeparator: { ";,/|".contains($0) }).map { String($0).trimmed }
    guard let genre = parts.first(where: { $0.contains(where: \.isLetter) }), !notGenres.contains(genre.lowercased()) else { return nil }
    if let same = sameGenre[genre.lowercased()] { return same }
    guard genre == genre.lowercased() else { return genre }
    return genre.split(separator: " ").map { $0.prefix(1).uppercased() + String($0.dropFirst()) }.joined(separator: " ")
}

// whole word match
func sameName(_ a: String, _ b: String) -> Bool {
    let x = normalized(a)
    let y = normalized(b)
    if x.isEmpty || y.isEmpty { return false }
    return " \(y) ".contains(" \(x) ") || " \(x) ".contains(" \(y) ")
}

// plain request, nil = 404
func httpGet(_ address: String) async throws -> String? {
    guard let url = URL(string: address) else { return nil }
    var request = URLRequest(url: url, timeoutInterval: 10)
    request.setValue("Kiku/1.0 (iOS)", forHTTPHeaderField: "User-Agent")
    let (data, response) = try await URLSession.shared.data(for: request)
    switch (response as? HTTPURLResponse)?.statusCode {
    case 200: return String(data: data, encoding: .utf8)
    case 404: return nil
    default: throw URLError(.badServerResponse)
    }
}

func encoded(_ text: String) -> String {
    var allowed = CharacterSet.urlQueryAllowed
    allowed.remove(charactersIn: "&=+?/")
    return text.addingPercentEncoding(withAllowedCharacters: allowed) ?? text
}

// genre lookup
@Observable final class GenreSorter {
    static let shared = GenreSorter()

    private(set) var asked = false
    private(set) var arranged = false
    // todo
    private(set) var remaining = 0

    @ObservationIgnored private var found = [String: String]() // by path, empty = no match
    private let defaults = UserDefaults.standard

    private init() {
        asked = defaults.bool(forKey: "genre_asked")
        arranged = defaults.bool(forKey: "genre_arranged")
        found = defaults.dictionary(forKey: "genre_found") as? [String: String] ?? [:]
    }

    func answer(arrange: Bool) {
        asked = true
        arranged = arrange
        defaults.set(true, forKey: "genre_asked")
        defaults.set(arrange, forKey: "genre_arranged")
        if arrange {
            UserLibrary.shared.sort(by: .genre)
        } else if UserLibrary.shared.sortOrder == .genre {
            UserLibrary.shared.sort(by: .titleAz)
        }
    }

    func foundFor(_ path: String) -> String { found[path] ?? "" }

    func forget(_ path: String) {
        if found.removeValue(forKey: path) != nil { defaults.set(found, forKey: "genre_found") }
    }

    @MainActor func fillIn(_ songs: [Song]) async {
        let missing = songs.filter { $0.genre.isEmpty && found[$0.id] == nil }
        if missing.isEmpty { return }
        defer {
            remaining = 0
            publish()
        }
        for (done, song) in missing.enumerated() {
            remaining = missing.count - done
            guard let genre = try? await lookUp(song) else { return } // later
            found[song.id] = genre
            if done % 10 == 9 { publish() }
            do {
                try await Task.sleep(nanoseconds: lookupPauseNanoseconds)
            } catch {
                return
            }
        }
    }

    private func lookUp(_ song: Song) async throws -> String {
        let artist = song.artist == unknownArtist ? nil : song.artist
        let term = encoded([artist, song.title].compactMap { $0 }.joined(separator: " "))
        guard let body = try await httpGet("https://itunes.apple.com/search?media=music&entity=song&limit=5&term=\(term)"),
              let data = body.data(using: .utf8),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let results = json["results"] as? [[String: Any]] else { return "" }
        // strict match
        let match = results.first { result in
            let foundArtist = result["artistName"] as? String ?? ""
            let foundTitle = result["trackName"] as? String ?? ""
            // no artist = title has both
            return sameName(foundArtist, artist ?? song.title) && (artist != nil || sameName(foundTitle, song.title))
        }
        return cleanGenre(match?["primaryGenreName"] as? String) ?? ""
    }

    private func publish() {
        defaults.set(found, forKey: "genre_found")
        MusicLibrary.shared.reload()
    }
}
