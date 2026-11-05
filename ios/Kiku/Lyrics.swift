import Foundation

struct LyricLine: Equatable, Identifiable {
    let timeMs: Int
    let text: String
    var id: String { "\(timeMs)|\(text)" }
}

enum Lyrics: Equatable {
    case loading, notFound, failed
    case synced([LyricLine])
    case plain(String)
}

private let store = LyricsStore()

/// The lyrics for a song: from memory, else the song's .txt file, else lrclib.net (free, no key), which then gets saved
/// as that .txt. Timed lyrics keep their timestamps in the file, so they still scroll along offline.
func fetchLyrics(_ song: Song) async -> Lyrics { await store.lyrics(for: song) }

/// After a song is renamed its old lyrics may be wrong, so they're looked up again under the new name.
func forgetLyrics(_ song: Song) {
    Task { await store.forget(song) }
}

private actor LyricsStore {
    private var cache = [String: Lyrics]()
    private var running = [String: Task<Lyrics, Never>]()

    func forget(_ song: Song) { cache[song.id] = nil }

    func lyrics(for song: Song) async -> Lyrics {
        if let known = cache[song.id] { return known }
        if let task = running[song.id] { return await task.value } // two screens asking mustn't download it twice
        let task = Task { await load(song) }
        running[song.id] = task
        let result = await task.value
        running[song.id] = nil
        if result != .failed { cache[song.id] = result } // failures stay uncached so they retry next time
        return result
    }

    private func load(_ song: Song) async -> Lyrics {
        let file = Files.lyrics.appendingPathComponent(lyricsFileName(artist: song.artist, title: song.title))
        if let saved = try? String(contentsOf: file, encoding: .utf8), !saved.trimmed.isEmpty {
            return lyricsFromText(saved)
        }
        return await download(song, to: file)
    }

    private func download(_ song: Song, to file: URL) async -> Lyrics {
        let title = song.title.removing(pattern: #"\s*[(\[].*?[)\]]"#).trimmed
        let shortTitle = title.isEmpty ? song.title : title
        let artist = song.artist == unknownArtist ? nil : song.artist
        var queries = [String]()
        if let artist {
            queries.append("get?track_name=\(encoded(song.title))&artist_name=\(encoded(artist))&album_name=\(encoded(song.album))&duration=\(song.durationMs / 1000)")
            queries.append("search?track_name=\(encoded(shortTitle))&artist_name=\(encoded(artist))")
        }
        queries.append("search?q=\(encoded([shortTitle, artist].compactMap { $0 }.joined(separator: " ")))")
        do {
            for query in queries {
                guard let body = try await httpGet("https://lrclib.net/api/\(query)") else { continue }
                if let text = pickLyrics(body, seconds: Double(song.durationMs) / 1000) {
                    try? text.write(to: file, atomically: true, encoding: .utf8) // a failed save only means downloading again next time
                    return lyricsFromText(text)
                }
            }
            return .notFound
        } catch {
            return .failed
        }
    }
}

func lyricsFileName(artist: String, title: String) -> String {
    String(cleanFileName("\(artist) - \(title)").prefix(150)).trimmed + ".txt"
}

func lyricsFromText(_ text: String) -> Lyrics {
    let lines = parseLrc(text)
    return lines.isEmpty ? .plain(text.trimmed) : .synced(lines)
}

/// The `get` endpoint returns one object; `search` returns a list, where timed lyrics of the right length win.
private func pickLyrics(_ body: String, seconds: Double) -> String? {
    guard let data = body.data(using: .utf8), let json = try? JSONSerialization.jsonObject(with: data) else { return nil }
    func text(_ item: [String: Any], _ key: String) -> String? {
        guard let value = item[key] as? String, !value.trimmed.isEmpty else { return nil }
        return value
    }
    func lyrics(_ item: [String: Any]) -> String? {
        text(item, "syncedLyrics") ?? text(item, "plainLyrics") ?? (item["instrumental"] as? Bool == true ? "♪ Instrumental ♪" : nil)
    }
    if let single = json as? [String: Any] { return lyrics(single) }
    guard let all = json as? [[String: Any]] else { return nil }
    let near = all.filter { abs(($0["duration"] as? Double ?? 0) - seconds) < 5 }
    let close = near.isEmpty ? all : near
    return close.first { text($0, "syncedLyrics") != nil }.flatMap(lyrics) ?? close.lazy.compactMap(lyrics).first
}

private let timeTag = try! NSRegularExpression(pattern: #"\[(\d+):(\d{1,2})(?:[.:](\d{1,3}))?]"#)

/// Parses LRC text ("[01:02.50]line"); a line may carry several time tags. Non-timed lines are dropped.
func parseLrc(_ lrc: String) -> [LyricLine] {
    var out = [LyricLine]()
    for rawLine in lrc.components(separatedBy: .newlines) {
        let line = rawLine as NSString
        let tags = timeTag.matches(in: rawLine, range: NSRange(location: 0, length: line.length))
        guard let lastTag = tags.last else { continue }
        let text = line.substring(from: lastTag.range.location + lastTag.range.length).trimmed
        for tag in tags {
            let minutes = Int(line.substring(with: tag.range(at: 1))) ?? 0
            let seconds = Int(line.substring(with: tag.range(at: 2))) ?? 0
            var fraction = 0
            if tag.range(at: 3).location != NSNotFound {
                let digits = line.substring(with: tag.range(at: 3))
                fraction = Int(digits.padding(toLength: 3, withPad: "0", startingAt: 0)) ?? 0
            }
            out.append(LyricLine(timeMs: minutes * 60_000 + seconds * 1000 + fraction, text: text))
        }
    }
    return out.enumerated().sorted { a, b in
        a.element.timeMs == b.element.timeMs ? a.offset < b.offset : a.element.timeMs < b.element.timeMs
    }.map(\.element)
}
