import Compression
import Foundation

// The parts of the network protocol that are pure logic: reading and writing messages, and making sense of search
// results. Everything here handles data from strangers, so anything malformed throws instead of guessing.

enum WireError: Error {
    case malformed(String)
}

let audioExtensions: Set<String> = ["mp3", "flac", "m4a", "aac", "wav"] // only what iOS can actually play
private let losslessExtensions: Set<String> = ["flac", "wav"]
private let shareRoots: Set<String> = [
    "music", "mp3", "mp3s", "flac", "audio", "downloads", "download", "soulseek", "share", "shared", "complete",
    "albums", "singles", "various artists", "va",
]
private let maxInflatedResults = 8 << 20
let maxResultsPerPeer = 25
let shareFolder = "Kiku"
let maxFileBytes: Int64 = 4 << 30

extension String {
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }

    func before(_ separator: String) -> String {
        guard let found = range(of: separator) else { return self }
        return String(self[..<found.lowerBound])
    }

    func beforeLast(_ separator: String, orElse fallback: String? = nil) -> String {
        guard let found = range(of: separator, options: .backwards) else { return fallback ?? self }
        return String(self[..<found.lowerBound])
    }

    func afterLast(_ separator: String, orElse fallback: String? = nil) -> String {
        guard let found = range(of: separator, options: .backwards) else { return fallback ?? self }
        return String(self[found.upperBound...])
    }

    func removing(pattern: String) -> String {
        replacingOccurrences(of: pattern, with: "", options: .regularExpression)
    }
}

/// Lower case, with everything that isn't a letter or digit reduced to single spaces.
func normalized(_ text: String) -> String {
    text.lowercased().replacingOccurrences(of: #"[^\p{L}\p{N}]+"#, with: " ", options: .regularExpression).trimmed
}

private let fillerWords: Set<String> = ["the", "and", "an", "of"]

/// What a search sends. People's apps only answer when every word is in a file's path, so the extras file names rarely
/// carry (brackets, "feat.", punctuation, "the" and "and", which can be "&") only lose results.
func networkQuery(_ text: String) -> String {
    let cleaned = text.removing(pattern: #"\s*[(\[{].*?[)\]}]"#).removing(pattern: #"(?i)\b(feat|ft|featuring)\b.*"#)
    let words = normalized(cleaned).split(separator: " ").map(String.init).filter { $0.count > 1 && !fillerWords.contains($0) }
    return words.isEmpty ? text.trimmed : words.joined(separator: " ")
}

/// The second try when nothing has every word: without the first one, usually the artist, whose spelling varies most.
func fewerWords(_ query: String) -> String? {
    let rest = query.split(separator: " ").dropFirst().joined(separator: " ")
    return rest.isEmpty ? nil : rest
}

/// Tags and remote names can't be trusted not to contain path separators.
func cleanFileName(_ name: String) -> String {
    name.replacingOccurrences(of: #"[\\/:*?"<>|\p{Cc}]"#, with: "_", options: .regularExpression).trimmed
}

// MARK: - Little-endian integers and length-prefixed strings

final class Out {
    private(set) var bytes = [UInt8]()

    @discardableResult func u8(_ value: Int) -> Out {
        bytes.append(UInt8(truncatingIfNeeded: value))
        return self
    }

    @discardableResult func u32(_ value: Int) -> Out {
        for shift in stride(from: 0, through: 24, by: 8) { bytes.append(UInt8(truncatingIfNeeded: value >> shift)) }
        return self
    }

    @discardableResult func u64(_ value: Int64) -> Out {
        for shift in stride(from: 0, through: 56, by: 8) { bytes.append(UInt8(truncatingIfNeeded: value >> Int64(shift))) }
        return self
    }

    @discardableResult func str(_ text: String) -> Out { sized(Array(text.utf8)) }

    /// Remote paths have to go back byte for byte, whatever encoding they arrived in.
    @discardableResult func raw(_ text: String) -> Out { sized(Array(text.data(using: .isoLatin1) ?? Data())) }

    @discardableResult func blob(_ data: [UInt8]) -> Out {
        bytes += data
        return self
    }

    private func sized(_ encoded: [UInt8]) -> Out {
        u32(encoded.count)
        bytes += encoded
        return self
    }
}

final class In {
    private let bytes: [UInt8]
    private var at = 0

    init(_ bytes: [UInt8]) { self.bytes = bytes }

    var remaining: Int { bytes.count - at }

    private func need(_ count: Int) throws {
        if count > remaining { throw WireError.malformed("message ended early") }
    }

    func u8() throws -> Int {
        try need(1)
        at += 1
        return Int(bytes[at - 1])
    }

    func u32() throws -> Int {
        try need(4)
        var value = 0
        for i in 0..<4 { value |= Int(bytes[at + i]) << (8 * i) }
        at += 4
        return value
    }

    func u64() throws -> Int64 {
        try need(8)
        var value: UInt64 = 0
        for i in 0..<8 { value |= UInt64(bytes[at + i]) << UInt64(8 * i) }
        at += 8
        return Int64(truncatingIfNeeded: value)
    }

    /// A list length, refused if the message couldn't possibly hold that many items (it would allocate before failing).
    func count(minItemBytes: Int) throws -> Int {
        let size = try u32()
        if size > remaining / minItemBytes { throw WireError.malformed("bad list length") }
        return size
    }

    /// Bytes map one-to-one to characters, so remote paths survive a round trip.
    func str() throws -> String {
        let size = try u32()
        try need(size)
        at += size
        return String(bytes: bytes[(at - size)..<at], encoding: .isoLatin1) ?? ""
    }
}

/// Inflates peer data with a hard ceiling, so a tiny malicious message can't expand to fill the phone's memory.
func inflate(_ data: [UInt8], limit: Int) throws -> [UInt8] {
    // Apple's decoder takes raw deflate, so the two byte zlib header is checked here and skipped.
    guard data.count > 2, data[0] & 0x0F == 8, (Int(data[0]) << 8 | Int(data[1])) % 31 == 0, data[1] & 0x20 == 0 else {
        throw WireError.malformed("not zlib data")
    }
    let placeholder = UnsafeMutablePointer<UInt8>.allocate(capacity: 1)
    defer { placeholder.deallocate() }
    var stream = compression_stream(dst_ptr: placeholder, dst_size: 0, src_ptr: UnsafePointer(placeholder), src_size: 0, state: nil)
    guard compression_stream_init(&stream, COMPRESSION_STREAM_DECODE, COMPRESSION_ZLIB) != COMPRESSION_STATUS_ERROR else {
        throw WireError.malformed("couldn't start decoder")
    }
    defer { compression_stream_destroy(&stream) }

    let chunkSize = 8192
    let chunk = UnsafeMutablePointer<UInt8>.allocate(capacity: chunkSize)
    defer { chunk.deallocate() }
    var out = [UInt8]()
    return try data[2...].withUnsafeBufferPointer { source -> [UInt8] in
        guard let base = source.baseAddress else { throw WireError.malformed("empty") }
        stream.src_ptr = base
        stream.src_size = source.count
        while true {
            stream.dst_ptr = chunk
            stream.dst_size = chunkSize
            let status = compression_stream_process(&stream, Int32(COMPRESSION_STREAM_FINALIZE.rawValue))
            if status == COMPRESSION_STATUS_ERROR { throw WireError.malformed("corrupt data") }
            let produced = chunkSize - stream.dst_size
            out.append(contentsOf: UnsafeBufferPointer(start: chunk, count: produced))
            if out.count > limit { throw WireError.malformed("search response too large") }
            if status == COMPRESSION_STATUS_END { return out }
            if produced == 0 && stream.src_size == 0 { throw WireError.malformed("data ended early") }
        }
    }
}

/// The network's zlib. Apple's encoder makes raw deflate, so the two byte header and the Adler-32 checksum are added here.
func deflate(_ data: [UInt8]) -> [UInt8] {
    guard !data.isEmpty else { return [0x78, 0x9C, 0x03, 0x00, 0x00, 0x00, 0x00, 0x01] }
    var out = [UInt8](repeating: 0, count: data.count + data.count / 16 + 1024) // more than deflate can ever need
    let written = data.withUnsafeBufferPointer { source in
        out.withUnsafeMutableBufferPointer { target in
            compression_encode_buffer(target.baseAddress!, target.count, source.baseAddress!, source.count, nil, COMPRESSION_ZLIB)
        }
    }
    let check = adler32(data)
    var wrapped: [UInt8] = [0x78, 0x9C]
    wrapped += out[0..<written]
    wrapped += [UInt8(check >> 24), UInt8(check >> 16 & 255), UInt8(check >> 8 & 255), UInt8(check & 255)]
    return wrapped
}

func adler32(_ data: [UInt8]) -> UInt32 {
    var a: UInt32 = 1
    var b: UInt32 = 0
    for byte in data {
        a = (a + UInt32(byte)) % 65521
        b = (b + a) % 65521
    }
    return b << 16 | a
}

// MARK: - Results

/// Old Windows clients send Latin-1, so anything that isn't valid UTF-8 stays as it arrived.
func readable(_ raw: String) -> String {
    guard let bytes = raw.data(using: .isoLatin1) else { return raw }
    return String(data: bytes, encoding: .utf8) ?? raw
}

private func isShareRoot(_ folder: String) -> Bool {
    folder.isEmpty || folder.hasPrefix("@@") || folder.contains(":") || shareRoots.contains(folder.lowercased())
}

/// One shared file. `user` and `path` are raw wire text, to be echoed back exactly. There are no tags on the network, so
/// the song's name, artist and album are read from the usual ways people name their files and folders.
struct SearchResult: Hashable, Identifiable {
    let user: String
    let path: String
    let size: Int64
    let bitrate: Int
    let seconds: Int
    let sampleRate: Int
    let bitDepth: Int
    let slotFree: Bool
    let speed: Int
    let queue: Int

    let key: String
    let uploader: String
    let fileName: String
    let folder: String
    let fileExtension: String
    let title: String
    let artist: String
    let album: String
    let songKey: String

    var id: String { key }

    init(user: String, path: String, size: Int64, bitrate: Int, seconds: Int, sampleRate: Int, bitDepth: Int, slotFree: Bool, speed: Int, queue: Int) {
        self.user = user
        self.path = path
        self.size = size
        self.bitrate = bitrate
        self.seconds = seconds
        self.sampleRate = sampleRate
        self.bitDepth = bitDepth
        self.slotFree = slotFree
        self.speed = speed
        self.queue = queue

        let parts = readable(path)
            .split(whereSeparator: { $0 == "\\" || $0 == "/" })
            .map(String.init)
            .filter { !$0.trimmed.isEmpty && $0 != "." && $0 != ".." }
        let last = parts.last ?? ""
        let parent = parts.count >= 2 ? parts[parts.count - 2] : ""
        let grandparent = parts.count >= 3 ? parts[parts.count - 3] : ""
        let stem = last.beforeLast(".").removing(pattern: #"^\d{1,3}[ ._-]+"#).trimmed
        let cleanFolder = parent.removing(pattern: #"\s*[(\[{].*?[)\]}]"#).trimmed

        key = "\(user)|\(path)"
        uploader = readable(user)
        fileName = last
        folder = parent
        fileExtension = last.afterLast(".", orElse: "").lowercased()
        title = stem.afterLast(" - ").trimmed
        if stem.contains(" - ") {
            artist = stem.before(" - ").trimmed
        } else if cleanFolder.contains(" - ") {
            artist = cleanFolder.before(" - ").trimmed
        } else {
            artist = isShareRoot(grandparent) ? "" : grandparent
        }
        album = isShareRoot(cleanFolder) ? "" : cleanFolder.afterLast(" - ").trimmed
        songKey = normalized("\(artist) \(title)")
    }

    var lossless: Bool { losslessExtensions.contains(fileExtension) }

    private var knownBitrate: Int {
        if bitrate > 0 { return bitrate }
        return seconds > 0 ? Int(size * 8 / 1000 / Int64(seconds)) : 0
    }

    var format: String {
        let name = fileExtension.uppercased()
        if lossless && bitDepth > 0 && sampleRate > 0 { return "\(name) \(bitDepth)/\(sampleRate / 1000)" }
        if !lossless && knownBitrate > 0 { return "\(name) \(knownBitrate)" }
        return name
    }

    /// 1 to 5, for the quality meter.
    var qualityLevel: Int {
        if lossless { return 5 }
        switch knownBitrate {
        case 256...: return 4
        case 192...: return 3
        case 128...: return 2
        default: return 1
        }
    }

    /// 1 to 5, for the speed meter.
    var speedLevel: Int {
        switch speed {
        case 5_000_000...: return 5
        case 1_000_000...: return 4
        case 256_000...: return 3
        case 64_000...: return 2
        default: return 1
        }
    }

    static func == (a: SearchResult, b: SearchResult) -> Bool { a.key == b.key }
    func hash(into hasher: inout Hasher) { hasher.combine(key) }
}

func bestFirst(_ a: SearchResult, _ b: SearchResult) -> Bool {
    if a.slotFree != b.slotFree { return a.slotFree }
    if a.qualityLevel != b.qualityLevel { return a.qualityLevel > b.qualityLevel }
    if a.queue != b.queue { return a.queue < b.queue }
    return a.speed > b.speed
}

/// Groups in the order each group first appears.
private func orderedGroups<Item, Key: Hashable>(_ items: [Item], by key: (Item) -> Key) -> [[Item]] {
    var positions = [Key: Int]()
    var groups = [[Item]]()
    for item in items {
        let itemKey = key(item)
        if let position = positions[itemKey] {
            groups[position].append(item)
        } else {
            positions[itemKey] = groups.count
            groups.append([item])
        }
    }
    return groups
}

struct SongGroup: Identifiable {
    let title: String
    let artist: String
    let sources: [SearchResult]
    var id: String { sources[0].songKey }
    var best: SearchResult { sources[0] }
}

/// The same song from many people becomes one row, with its sources inside. Expects results already sorted best-first.
func groupSongs(_ results: [SearchResult]) -> [SongGroup] {
    orderedGroups(results) { $0.songKey }
        .map { SongGroup(title: $0[0].title, artist: $0[0].artist, sources: $0) }
        .sorted { $0.sources.count > $1.sources.count }
}

/// Words in a title that mean another take on the song, unless the search asked for them.
private let otherTakes: Set<String> = [
    "remix", "live", "cover", "karaoke", "instrumental", "acoustic", "edit", "mix", "version", "slowed", "reverb", "sped",
    "nightcore", "remastered", "demo", "extended", "mashup", "bootleg",
]

/// How well a song's name matches what was searched. Each word found in its title or artist counts; title words nobody
/// asked for cost a little, and ones that make it another take, like a remix or a live recording, cost more.
func relevance(title: String, artist: String, query: String) -> Int {
    func words(_ text: String) -> [String] {
        normalized(text).split(separator: " ").map(String.init).filter { !$0.isEmpty && !fillerWords.contains($0) }
    }
    let wanted = Set(words(query))
    let titleWords = words(title)
    let artistWords = Set(words(artist))
    let extra = titleWords.filter { !wanted.contains($0) }
    let found = wanted.filter { titleWords.contains($0) || artistWords.contains($0) }.count
    return 10 * found - extra.count - 6 * extra.filter { otherTakes.contains($0) }.count
}

enum ResultOrder: String, CaseIterable, Identifiable {
    case bestMatch, mostShared, quality, fastest

    var id: String { rawValue }

    var label: String {
        switch self {
        case .bestMatch: return "Best match"
        case .mostShared: return "Most shared"
        case .quality: return "Best quality"
        case .fastest: return "Fastest"
        }
    }
}

/// Search results in the chosen order. Sorting is stable, so ties keep the most shared first, the order `groupSongs` gives.
func rankSongs(_ songs: [SongGroup], query: String, order: ResultOrder) -> [SongGroup] {
    switch order {
    case .bestMatch:
        let scored = songs.map { ($0, relevance(title: $0.title, artist: $0.artist, query: query)) }
        return scored.sorted { $0.1 > $1.1 }.map { $0.0 }
    case .mostShared:
        return songs
    case .quality:
        return songs.sorted { ($0.sources.map(\.qualityLevel).max() ?? 0) > ($1.sources.map(\.qualityLevel).max() ?? 0) }
    case .fastest:
        func best(_ song: SongGroup) -> Int { song.sources.map { $0.slotFree ? $0.speed : 0 }.max() ?? 0 }
        return songs.sorted { best($0) > best($1) }
    }
}

struct AlbumGroup: Identifiable, Hashable {
    let title: String
    let artist: String
    let tracks: [SearchResult]
    let copies: Int
    var id: String { "\(tracks[0].user)|\(tracks[0].folder)" }
}

/// One person's folder of two or more matching songs is an album; when several people have it, the fullest copy wins.
func groupAlbums(_ results: [SearchResult]) -> [AlbumGroup] {
    let folders = orderedGroups(results.filter { !$0.album.isEmpty }) { "\($0.user)|\($0.folder)" }.filter { $0.count >= 2 }
    return orderedGroups(folders) { "\($0[0].artist) \($0[0].album)".lowercased() }
        .map { copies -> AlbumGroup in
            let fullest = copies.max { $0.count < $1.count } ?? copies[0]
            return AlbumGroup(title: fullest[0].album, artist: fullest[0].artist, tracks: fullest.sorted { $0.fileName < $1.fileName }, copies: copies.count)
        }
        .sorted { $0.tracks.count > $1.tracks.count }
}

/// Everyone else with the same song. The same kind of file comes first, so a refused FLAC only becomes an MP3 if no other FLAC exists.
func otherSources(_ chosen: SearchResult, all: [SearchResult]) -> [SearchResult] {
    guard !chosen.songKey.isEmpty else { return [] }
    var seen: Set<String> = [chosen.key]
    let same = all.filter { $0.songKey == chosen.songKey && seen.insert($0.key).inserted }
    return same.filter { $0.lossless == chosen.lossless } + same.filter { $0.lossless != chosen.lossless }
}

struct PeerResults {
    let token: Int
    let results: [SearchResult]
}

/// Parses a compressed search response. `user` is who the server said we dialled, never the name inside the message,
/// which the sender controls. Only playable audio survives; anything malformed throws.
func parseSearchResponse(_ compressed: [UInt8], user: String) throws -> PeerResults {
    struct SharedFile {
        let path: String
        let size: Int64
        let attributes: [Int: Int]
    }
    let reader = In(try inflate(compressed, limit: maxInflatedResults))
    _ = try reader.str() // the sender's claimed name
    let token = try reader.u32()
    var files = [SharedFile]()
    for _ in 0..<(try reader.count(minItemBytes: 21)) {
        _ = try reader.u8()
        let path = try reader.str()
        let size = try reader.u64()
        _ = try reader.str() // extension, blank from most clients
        var attributes = [Int: Int]()
        for _ in 0..<(try reader.count(minItemBytes: 8)) {
            let code = try reader.u32()
            attributes[code] = try reader.u32()
        }
        files.append(SharedFile(path: path, size: size, attributes: attributes))
    }
    let slotFree = try reader.u8() != 0
    let speed = try reader.u32()
    let queue = try reader.u32()
    let results = files
        .filter { (1...maxFileBytes).contains($0.size) && safeAudioFileName($0.path) != nil }
        .prefix(maxResultsPerPeer)
        .map {
            SearchResult(
                user: user, path: $0.path, size: $0.size,
                bitrate: $0.attributes[0] ?? 0, seconds: $0.attributes[1] ?? 0,
                sampleRate: $0.attributes[4] ?? 0, bitDepth: $0.attributes[5] ?? 0,
                slotFree: slotFree, speed: speed > Int(Int32.max) ? 0 : speed, queue: queue > Int(Int32.max) ? 0 : queue
            )
        }
    return PeerResults(token: token, results: Array(results))
}

// MARK: - Sharing: what's offered, and how it's described to the network

/// A file offered to others. Its `path` is the only name peers ever see, so nothing about the phone's folders gets out.
struct SharedFile {
    let url: URL
    let size: Int64
    /// Raw wire text, like everything peers send back to us.
    let name: String
    let path: String
    let words: Set<String>

    init(url: URL, size: Int64) {
        self.url = url
        self.size = size
        name = String(bytes: Array(url.lastPathComponent.utf8), encoding: .isoLatin1) ?? ""
        path = "\(shareFolder)\\\(name)"
        words = Set(normalized(url.lastPathComponent).split(separator: " ").map(String.init))
    }
}

/// The network's search rules: every word must be there, "-word" must not be, and "*ending" matches the end of a word.
struct NetworkSearch {
    private struct Term {
        let excluded: Bool
        let ending: Bool
        let parts: [String]
    }

    private let terms: [Term]

    init(_ query: String) {
        terms = query.split(separator: " ").map(String.init)
            .filter { $0.contains { $0.isLetter || $0.isNumber } }
            .map { text in
                Term(
                    excluded: text.hasPrefix("-"),
                    ending: text.drop { $0 == "-" }.hasPrefix("*"),
                    parts: normalized(text).split(separator: " ").map(String.init)
                )
            }
    }

    func matches(_ words: Set<String>) -> Bool {
        terms.contains { !$0.excluded } && terms.allSatisfy { term in
            let found = term.ending ? words.contains { $0.hasSuffix(term.parts.joined()) } : term.parts.allSatisfy(words.contains)
            return found != term.excluded
        }
    }
}

// shortcut: listings carry no bitrate or length, so peers can't filter on them; add them from the files' tags if that matters.
private extension Out {
    @discardableResult func fileEntry(_ name: String, _ size: Int64) -> Out { u8(1).raw(name).u64(size).raw("").u32(0) }

    @discardableResult func shareFolderEntry(_ files: [SharedFile]) -> Out {
        raw(shareFolder).u32(files.count)
        for file in files { fileEntry(file.name, file.size) }
        return self
    }
}

func sharedListBody(_ files: [SharedFile]) -> [UInt8] {
    let out = Out().u32(files.isEmpty ? 0 : 1)
    if !files.isEmpty { out.shareFolderEntry(files) }
    return out.u32(0).u32(0).bytes // an always-zero field, then no private folders
}

func folderContentsBody(token: Int, folder: String, files: [SharedFile]) -> [UInt8] {
    let out = Out().u32(token).raw(folder).u32(folder == shareFolder ? 1 : 0)
    if folder == shareFolder { out.shareFolderEntry(files) }
    return out.bytes
}

func searchResultBody(me: String, token: Int, files: [SharedFile], slotFree: Bool, speed: Int, queue: Int) -> [UInt8] {
    let out = Out().str(me).u32(token).u32(files.count)
    for file in files { out.fileEntry(file.path, file.size) }
    return out.u8(slotFree ? 1 : 0).u32(speed).u32(queue).u32(0).bytes
}

// MARK: - Checks on what strangers send

/// True if a file's first bytes match a format Kiku plays, whatever its name claims.
/// shortcut: an MP3 with junk before its first frame is refused; scan further in if real files turn up like that.
func looksLikeAudio(_ header: [UInt8]) -> Bool {
    func has(_ text: String, at offset: Int = 0) -> Bool {
        let wanted = Array(text.utf8)
        return header.count >= offset + wanted.count && Array(header[offset..<(offset + wanted.count)]) == wanted
    }
    let mpegSync = header.count >= 2 && header[0] == 0xFF && header[1] & 0xE0 == 0xE0
    return mpegSync || has("ID3") || has("fLaC") || has("ADIF") || has("ftyp", at: 4) || (has("RIFF") && has("WAVE", at: 8))
}

/// Peers are strangers on the internet. Refusing anything else stops a bad message pointing Kiku at the person's router or devices.
func isPublicAddress(_ a: Int, _ b: Int, _ c: Int, _ d: Int) -> Bool {
    switch (a, b) {
    case (0, _), (10, _), (127, _), (169, 254), (192, 168): return false
    case (172, 16...31): return false
    case (224..., _): return false
    default: return true
    }
}

/// A safe local name for a remote path, or nil if it isn't audio. Peers choose these names: never trust their folders.
func safeAudioFileName(_ remotePath: String) -> String? {
    var name = cleanFileName(readable(remotePath).afterLast("\\").afterLast("/"))
    while name.hasPrefix(".") { name.removeFirst() }
    let fileExtension = name.afterLast(".", orElse: "").lowercased()
    let base = name.beforeLast(".", orElse: "").trimmed
    if !audioExtensions.contains(fileExtension) || base.isEmpty { return nil }
    return "\(String(base.prefix(120)).trimmed).\(fileExtension)"
}
