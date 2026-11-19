import AVFoundation
import ImageIO
import Observation
import SwiftUI
import UIKit

// MARK: - Folders

enum Files {
    /// iPhones have no shared music folder like Android's, so Kiku's own one (visible in the Files app) is the library.
    static let documents = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]

    private static func folder(_ url: URL) -> URL {
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    static var music: URL { folder(documents.appendingPathComponent("Music")) }
    static var lyrics: URL { folder(documents.appendingPathComponent("Lyrics")) }
    /// Only what Kiku downloaded lives here, so it's the only thing sharing can ever offer.
    static var downloads: URL { folder(documents.appendingPathComponent("Downloads")) }
    static var partials: URL {
        folder(FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("downloads"))
    }
    static var support: URL {
        folder(FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0])
    }

    static func availableName(for name: String, in folder: URL) -> URL {
        var target = folder.appendingPathComponent(name)
        var copy = 1
        let stem = name.beforeLast(".")
        let fileExtension = name.afterLast(".")
        while FileManager.default.fileExists(atPath: target.path) {
            target = folder.appendingPathComponent("\(stem) (\(copy)).\(fileExtension)")
            copy += 1
        }
        return target
    }
}

let unknownArtist = "Unknown artist"

// MARK: - Songs

struct Song: Identifiable, Hashable {
    /// The file's path inside Kiku's folder. Full paths change whenever iOS updates an app, so they're never kept.
    let id: String
    var title: String
    var artist: String
    var album: String
    var durationMs: Int
    var genre: String
    var dateAdded: Date

    var url: URL { Files.documents.appendingPathComponent(id) }
    var lossless: Bool { ["flac", "wav"].contains(url.pathExtension.lowercased()) }
}

/// What a file says about itself.
struct Tags: Codable {
    var title: String?
    var artist: String?
    var album: String?
    var genre: String?
    var durationMs = 0
    var modified: Double = 0
}

/// Some taggers save UTF-8 text but label it Latin-1, so "Can’t" arrives as "Canâ€™t". If the text turns back into
/// valid UTF-8 bytes, that's what it was meant to be; real accented names like "Beyoncé" don't, and stay as they are.
func fixMojibake(_ text: String) -> String {
    guard text.unicodeScalars.contains(where: { $0.value >= 0x80 }),
          let bytes = text.data(using: .windowsCP1252, allowLossyConversion: false),
          let fixed = String(data: bytes, encoding: .utf8) else { return text }
    return fixed
}

/// Untagged files often carry the names in their file name, like "03 - The Weeknd - Blinding Lights".
func nameFromFile(_ stem: String) -> (artist: String?, title: String) {
    let clean = stem.removing(pattern: #"^\d{1,3}[ ._-]+"#).trimmed
    if clean.contains(" - ") {
        let artist = clean.before(" - ").trimmed
        let title = clean.afterLast(" - ").trimmed
        if !artist.isEmpty && !title.isEmpty { return (artist, title) }
    }
    return (nil, clean.isEmpty ? stem : clean)
}

/// The parts of a FLAC file's header that matter here. Apple's readers don't reliably see FLAC tags.
struct FlacInfo {
    var tags = [String: String]()
    var durationMs: Int?
    var picture: Data?
}

func parseFlac(_ bytes: [UInt8]) -> FlacInfo? {
    guard bytes.count > 4, Array(bytes[0..<4]) == Array("fLaC".utf8) else { return nil }
    var info = FlacInfo()
    var at = 4
    func bigEndian(_ start: Int, _ count: Int) -> Int {
        guard start + count <= bytes.count else { return 0 }
        return bytes[start..<(start + count)].reduce(0) { $0 << 8 | Int($1) }
    }
    func littleEndian(_ start: Int) -> Int {
        guard start + 4 <= bytes.count else { return 0 }
        return Int(bytes[start]) | Int(bytes[start + 1]) << 8 | Int(bytes[start + 2]) << 16 | Int(bytes[start + 3]) << 24
    }
    while at + 4 <= bytes.count {
        let last = bytes[at] & 0x80 != 0
        let type = bytes[at] & 0x7F
        let size = bigEndian(at + 1, 3)
        let body = at + 4
        let complete = body + size <= bytes.count
        if type == 0 && complete && size >= 18 {
            let sampleRate = bigEndian(body + 10, 3) >> 4
            let samples = (Int(bytes[body + 13]) & 0x0F) << 32 | bigEndian(body + 14, 4)
            if sampleRate > 0 && samples > 0 { info.durationMs = samples * 1000 / sampleRate }
        } else if type == 4 && complete {
            var cursor = body + 4 + littleEndian(body)
            let count = littleEndian(cursor)
            cursor += 4
            for _ in 0..<min(count, 512) {
                let length = littleEndian(cursor)
                cursor += 4
                guard length >= 0, cursor + length <= body + size else { break }
                if let comment = String(bytes: bytes[cursor..<(cursor + length)], encoding: .utf8), comment.contains("=") {
                    info.tags[comment.before("=").uppercased()] = String(comment[comment.index(after: comment.firstIndex(of: "=")!)...])
                }
                cursor += length
            }
        } else if type == 6 && complete && info.picture == nil {
            var cursor = body + 4
            cursor += 4 + bigEndian(cursor, 4) // mime type
            cursor += 4 + bigEndian(cursor, 4) // description
            cursor += 16 // width, height, colour depth, palette size
            let length = bigEndian(cursor, 4)
            cursor += 4
            if length > 0 && cursor + length <= body + size { info.picture = Data(bytes[cursor..<(cursor + length)]) }
        }
        at = body + size
        if last { break }
    }
    return info
}

private func flacHeader(_ url: URL, limit: Int) -> [UInt8]? {
    guard let file = try? FileHandle(forReadingFrom: url) else { return nil }
    defer { try? file.close() }
    guard let data = try? file.read(upToCount: limit) else { return nil }
    return [UInt8](data)
}

private func readTags(_ url: URL) async -> Tags {
    var tags = Tags()
    if url.pathExtension.lowercased() == "flac", let header = flacHeader(url, limit: 512 * 1024), let flac = parseFlac(header) {
        tags.title = flac.tags["TITLE"]
        tags.artist = flac.tags["ARTIST"]
        tags.album = flac.tags["ALBUM"]
        tags.genre = cleanGenre(flac.tags["GENRE"])
        tags.durationMs = flac.durationMs ?? 0
    }
    let asset = AVURLAsset(url: url)
    if tags.durationMs == 0, let duration = try? await asset.load(.duration), duration.isNumeric {
        tags.durationMs = Int(CMTimeGetSeconds(duration) * 1000)
    }
    let common = (try? await asset.load(.commonMetadata)) ?? []
    let all = (try? await asset.load(.metadata)) ?? []
    func text(_ items: [AVMetadataItem], _ identifier: AVMetadataIdentifier) async -> String? {
        guard let item = AVMetadataItem.metadataItems(from: items, filteredByIdentifier: identifier).first else { return nil }
        return (try? await item.load(.stringValue))?.trimmed
    }
    if tags.title == nil { tags.title = await text(common, .commonIdentifierTitle) }
    if tags.artist == nil { tags.artist = await text(common, .commonIdentifierArtist) }
    if tags.album == nil { tags.album = await text(common, .commonIdentifierAlbumName) }
    if tags.genre == nil {
        for identifier in [AVMetadataIdentifier.id3MetadataContentType, .iTunesMetadataUserGenre, .quickTimeMetadataGenre] {
            if let genre = cleanGenre(await text(all, identifier)) {
                tags.genre = genre
                break
            }
        }
    }
    return tags
}

/// All the songs in Kiku's folder. A file's tags are only read once, unless the file changes.
@Observable final class MusicLibrary {
    static let shared = MusicLibrary()

    /// nil until the first look through the folder finishes.
    private(set) var songs: [Song]?

    @ObservationIgnored private var scanning = false
    @ObservationIgnored private var scanAgain = false
    @ObservationIgnored private var known = [String: Tags]()

    private var cacheFile: URL { Files.support.appendingPathComponent("tags.json") }

    private init() {
        if let data = try? Data(contentsOf: cacheFile), let saved = try? JSONDecoder().decode([String: Tags].self, from: data) {
            known = saved
        }
    }

    func reload() {
        if scanning {
            scanAgain = true
            return
        }
        scanning = true
        let cache = known
        Task.detached(priority: .userInitiated) {
            let found = await Self.scan(known: cache)
            await MainActor.run { self.finish(found) }
        }
    }

    private struct Found {
        let path: String
        let tags: Tags
        let added: Date
    }

    private static func scan(known: [String: Tags]) async -> [Found] {
        let root = Files.documents.resolvingSymlinksInPath().path + "/"
        let keys: [URLResourceKey] = [.isRegularFileKey, .contentModificationDateKey, .creationDateKey]
        let urls = FileManager.default.enumerator(at: Files.documents, includingPropertiesForKeys: keys, options: [.skipsHiddenFiles])?.allObjects as? [URL] ?? []
        var found = [Found]()
        for url in urls where audioExtensions.contains(url.pathExtension.lowercased()) {
            let values = try? url.resourceValues(forKeys: Set(keys))
            guard values?.isRegularFile == true else { continue }
            let full = url.resolvingSymlinksInPath().path
            guard full.hasPrefix(root) else { continue }
            let path = String(full.dropFirst(root.count))
            let modified = values?.contentModificationDate?.timeIntervalSince1970 ?? 0
            var tags: Tags
            if let cached = known[path], cached.modified == modified {
                tags = cached
            } else {
                tags = await readTags(url)
                tags.modified = modified
            }
            found.append(Found(path: path, tags: tags, added: values?.creationDate ?? Date.distantPast))
        }
        return found
    }

    private func finish(_ found: [Found]) {
        known = Dictionary(found.map { ($0.path, $0.tags) }, uniquingKeysWith: { first, _ in first })
        let cache = known
        Task.detached(priority: .utility) {
            if let data = try? JSONEncoder().encode(cache) { try? data.write(to: self.cacheFile, options: .atomic) }
        }
        let loaded = found.map { item -> Song in
            let stem = (item.path as NSString).lastPathComponent.beforeLast(".")
            let fromName = nameFromFile(stem)
            let tagTitle = item.tags.title.flatMap { $0.isEmpty ? nil : fixMojibake($0) }
            let tagArtist = item.tags.artist.flatMap { $0.isEmpty ? nil : fixMojibake($0) }
            return UserLibrary.shared.withEdits(Song(
                id: item.path,
                title: tagTitle ?? fromName.title,
                artist: tagArtist ?? (tagTitle == nil ? fromName.artist : nil) ?? unknownArtist,
                album: item.tags.album.map(fixMojibake) ?? "",
                durationMs: item.tags.durationMs,
                genre: item.tags.genre ?? GenreSorter.shared.foundFor(item.path),
                dateAdded: item.added
            ))
        }
        songs = loaded
        Player.shared.sync(with: loaded)
        scanning = false
        if scanAgain {
            scanAgain = false
            reload()
        }
    }

    /// Permanently deletes a song's file.
    func delete(_ song: Song) -> Bool {
        do {
            try FileManager.default.removeItem(at: song.url)
        } catch {
            return false
        }
        Player.shared.remove(song)
        UserLibrary.shared.forgetSong(song)
        ArtStore.shared.forget(song)
        reload()
        return true
    }

    /// Copies songs in from wherever the person picked them, such as Files or iCloud Drive.
    func importFiles(_ urls: [URL]) {
        Task.detached(priority: .userInitiated) {
            for url in urls where audioExtensions.contains(url.pathExtension.lowercased()) {
                let scoped = url.startAccessingSecurityScopedResource()
                defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                try? FileManager.default.copyItem(at: url, to: Files.availableName(for: url.lastPathComponent, in: Files.music))
            }
            await MainActor.run { self.reload() }
        }
    }
}

// MARK: - Cover art

final class Art {
    let image: UIImage
    let ambient: UIImage
    let color: Color
    /// A few of the cover's own colours, for the visualizers.
    let palette: [Color]

    init(image: UIImage, ambient: UIImage, color: Color, palette: [Color] = []) {
        self.image = image
        self.ambient = ambient
        self.color = color
        self.palette = palette.isEmpty ? [color] : palette
    }
}

/// Cover art embedded in the files, plus a colour from each for tinting the screens.
final class ArtStore {
    static let shared = ArtStore()

    private final class Entry {
        let art: Art?
        init(_ art: Art?) { self.art = art }
    }

    private let cache = NSCache<NSString, Entry>()

    private init() { cache.countLimit = 160 }

    func cached(_ song: Song, size: Int) -> Art? {
        cache.object(forKey: "\(song.id)@\(size)" as NSString)?.art
    }

    func forget(_ song: Song) {
        for size in [160, 1024] { cache.removeObject(forKey: "\(song.id)@\(size)" as NSString) }
    }

    func load(_ song: Song, size: Int) async -> Art? {
        let key = "\(song.id)@\(size)" as NSString
        if let entry = cache.object(forKey: key) { return entry.art }
        let url = song.url
        let art = await Task.detached(priority: .userInitiated) { () -> Art? in
            guard let data = await Self.pictureData(url), let image = Self.decode(data, size: size) else { return nil }
            let (color, palette) = Self.colours(image)
            return Art(image: image, ambient: Self.tiny(image), color: color, palette: palette)
        }.value
        cache.setObject(Entry(art), forKey: key)
        return art
    }

    /// A picture file of its own, such as the one chosen for a playlist.
    func loadPicture(_ url: URL, size: Int) async -> Art? {
        let key = "\(url.path)@\(size)" as NSString
        if let entry = cache.object(forKey: key) { return entry.art }
        let art = await Task.detached(priority: .userInitiated) { () -> Art? in
            guard let data = try? Data(contentsOf: url), let image = Self.decode(data, size: size) else { return nil }
            let (color, palette) = Self.colours(image)
            return Art(image: image, ambient: Self.tiny(image), color: color, palette: palette)
        }.value
        cache.setObject(Entry(art), forKey: key)
        return art
    }

    func forgetPicture(_ url: URL) {
        for size in [160, 400] { cache.removeObject(forKey: "\(url.path)@\(size)" as NSString) }
    }

    private static func pictureData(_ url: URL) async -> Data? {
        if url.pathExtension.lowercased() == "flac", let header = flacHeader(url, limit: 24 << 20), let picture = parseFlac(header)?.picture {
            return picture
        }
        let common = (try? await AVURLAsset(url: url).load(.commonMetadata)) ?? []
        guard let item = AVMetadataItem.metadataItems(from: common, filteredByIdentifier: .commonIdentifierArtwork).first else { return nil }
        return try? await item.load(.dataValue)
    }

    private static func decode(_ data: Data, size: Int) -> UIImage? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil) else { return nil }
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceThumbnailMaxPixelSize: size,
            kCGImageSourceCreateThumbnailWithTransform: true,
        ]
        guard let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        return UIImage(cgImage: image)
    }

    /// A tiny copy for the player's background: stretching it across the screen does the blurring, at almost no cost.
    private static func tiny(_ image: UIImage) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: CGSize(width: 24, height: 24), format: format).image { _ in
            image.draw(in: CGRect(x: 0, y: 0, width: 24, height: 24))
        }
    }

    /// The most colourful part of the cover, for tinting, and up to four of its own colours for the visualizers: the one
    /// covering most of it first, each made bright enough to glow on the dark player. A grey cover gives back its tint.
    private static func colours(_ image: UIImage) -> (Color, [Color]) {
        let tint = vibrantColor(image)
        guard let cgImage = image.cgImage else { return (tint, [tint]) }
        let side = 16
        var pixels = [UInt8](repeating: 0, count: side * side * 4)
        let drawn = pixels.withUnsafeMutableBytes { buffer -> Bool in
            guard let context = CGContext(
                data: buffer.baseAddress, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4,
                space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            ) else { return false }
            context.draw(cgImage, in: CGRect(x: 0, y: 0, width: side, height: side))
            return true
        }
        guard drawn else { return (tint, [tint]) }
        var buckets = [Int: (count: Int, red: CGFloat, green: CGFloat, blue: CGFloat)]()
        for i in stride(from: 0, to: pixels.count, by: 4) {
            let red = CGFloat(pixels[i]) / 255, green = CGFloat(pixels[i + 1]) / 255, blue = CGFloat(pixels[i + 2]) / 255
            var hue: CGFloat = 0, saturation: CGFloat = 0, value: CGFloat = 0
            UIColor(red: red, green: green, blue: blue, alpha: 1).getHue(&hue, saturation: &saturation, brightness: &value, alpha: nil)
            guard saturation > 0.25, value > 0.2 else { continue }
            let bucket = Int(hue * 12) % 12
            var sum = buckets[bucket] ?? (0, 0, 0, 0)
            sum.count += 1
            sum.red += red
            sum.green += green
            sum.blue += blue
            buckets[bucket] = sum
        }
        let enough = side * side / 40 // a speck of colour isn't the cover's colour
        let palette = buckets.values.filter { $0.count >= enough }.sorted { $0.count > $1.count }.prefix(4).map { sum -> Color in
            let n = CGFloat(sum.count)
            var hue: CGFloat = 0, saturation: CGFloat = 0, value: CGFloat = 0
            UIColor(red: sum.red / n, green: sum.green / n, blue: sum.blue / n, alpha: 1).getHue(&hue, saturation: &saturation, brightness: &value, alpha: nil)
            return Color(uiColor: UIColor(hue: hue, saturation: min(saturation, 0.85), brightness: max(value, 0.8), alpha: 1))
        }
        return (tint, palette.isEmpty ? [tint] : Array(palette))
    }

    private static func vibrantColor(_ image: UIImage) -> Color {
        guard let cgImage = image.cgImage else { return Color.kikuDefaultArt }
        let side = 16
        var pixels = [UInt8](repeating: 0, count: side * side * 4)
        let drawn = pixels.withUnsafeMutableBytes { buffer -> Bool in
            guard let context = CGContext(
                data: buffer.baseAddress, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4,
                space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            ) else { return false }
            context.draw(cgImage, in: CGRect(x: 0, y: 0, width: side, height: side))
            return true
        }
        guard drawn else { return Color.kikuDefaultArt }
        var best = (score: -1.0, red: 0.29, green: 0.25, blue: 0.42)
        for i in stride(from: 0, to: pixels.count, by: 4) {
            let red = Double(pixels[i]) / 255, green = Double(pixels[i + 1]) / 255, blue = Double(pixels[i + 2]) / 255
            let high = max(red, green, blue), low = min(red, green, blue)
            let saturation = high > 0 ? (high - low) / high : 0
            let score = saturation * (high > 0.25 ? high : 0)
            if score > best.score { best = (score, red, green, blue) }
        }
        return Color(.sRGB, red: best.red, green: best.green, blue: best.blue)
    }
}

// MARK: - Pictures chosen for playlists

/// Pictures people choose for their playlists, copied into Kiku's own storage, cut square and shrunk, so the original
/// can go and a huge photo can't slow Kiku down.
enum Covers {
    private static var folder: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("Kiku/covers", isDirectory: true)
    }

    /// Only a plain name, as Kiku makes them.
    static func url(_ name: String) -> URL? {
        guard !name.isEmpty, (name as NSString).lastPathComponent == name else { return nil }
        return folder.appendingPathComponent(name)
    }

    /// The new cover's name, or nil if `data` isn't a picture.
    static func importPicture(_ data: Data) -> String? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceThumbnailMaxPixelSize: 1200,
            kCGImageSourceCreateThumbnailWithTransform: true, // a sideways phone photo comes out the right way up
        ]
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let cgImage = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        let image = UIImage(cgImage: cgImage)
        let side = min(image.size.width, image.size.height)
        let out: CGFloat = 600
        let scale = out / side
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let square = UIGraphicsImageRenderer(size: CGSize(width: out, height: out), format: format).image { _ in
            let origin = CGPoint(x: -(image.size.width - side) / 2 * scale, y: -(image.size.height - side) / 2 * scale)
            image.draw(in: CGRect(origin: origin, size: CGSize(width: image.size.width * scale, height: image.size.height * scale)))
        }
        guard let jpeg = square.jpegData(compressionQuality: 0.88) else { return nil }
        let name = UUID().uuidString + ".jpg"
        do {
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            try jpeg.write(to: folder.appendingPathComponent(name), options: .atomic)
        } catch {
            return nil
        }
        return name
    }

    static func delete(_ name: String) {
        guard let url = url(name) else { return }
        try? FileManager.default.removeItem(at: url)
        ArtStore.shared.forgetPicture(url)
    }

    /// Clears out the pictures no playlist uses any more.
    static func prune(keeping inUse: Set<String>) {
        guard let names = try? FileManager.default.contentsOfDirectory(atPath: folder.path) else { return }
        for name in names where !inUse.contains(name) { try? FileManager.default.removeItem(at: folder.appendingPathComponent(name)) }
    }
}
