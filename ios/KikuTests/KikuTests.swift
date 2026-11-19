import Compression
import XCTest
@testable import Kiku

final class KikuTests: XCTestCase {
    // MARK: Lyrics

    func testParsesLrcTimestampsMultiTagsAndSorts() {
        let lrc = "[ar: Someone]\n[00:12.34]Hello\r\n[01:02.5] World \n[00:05.00][00:07.000]Twice\n[00:09.00]\nnot a lyric"
        XCTAssertEqual(parseLrc(lrc), [
            LyricLine(timeMs: 5_000, text: "Twice"),
            LyricLine(timeMs: 7_000, text: "Twice"),
            LyricLine(timeMs: 9_000, text: ""),
            LyricLine(timeMs: 12_340, text: "Hello"),
            LyricLine(timeMs: 62_500, text: "World"),
        ])
    }

    func testSavedLyricsReloadAsTheRightKind() {
        XCTAssertEqual(lyricsFromText("[00:01.00]Line"), .synced([LyricLine(timeMs: 1_000, text: "Line")]))
        XCTAssertEqual(lyricsFromText(" Just words\n"), .plain("Just words"))
    }

    func testLyricsFileNameCantEscapeItsFolder() {
        XCTAssertEqual(lyricsFileName(artist: "AC/DC", title: "T.N.T: Live?"), "AC_DC - T.N.T_ Live_.txt")
        XCTAssertEqual(lyricsFileName(artist: "../..", title: "/evil"), ".._.. - _evil.txt")
    }

    // MARK: Sorting

    private func song(_ title: String, artist: String = "A", album: String = "", added: Double = 0, genre: String = "") -> Song {
        Song(id: "/\(title)", title: title, artist: artist, album: album, durationMs: 0, genre: genre, dateAdded: Date(timeIntervalSince1970: added))
    }

    private func titles(_ songs: [Song], _ order: SongOrder) -> [String] { sortSongs(songs, order).map(\.title) }

    func testSortsTitlesIgnoringCaseAndAccents() {
        let songs = [song("banana"), song("Apple"), song("Éclair"), song("cherry")]
        XCTAssertEqual(titles(songs, .titleAz), ["Apple", "banana", "cherry", "Éclair"])
        XCTAssertEqual(titles(songs, .titleZa), ["Éclair", "cherry", "banana", "Apple"])
    }

    func testSortsByArtistThenAlbumWithUnknownsLast() {
        let songs = [song("No name", artist: unknownArtist), song("Two", artist: "Zed", album: "B"), song("One", artist: "Zed", album: "A"), song("Three", artist: "abba", album: "C")]
        XCTAssertEqual(titles(songs, .artist), ["Three", "One", "Two", "No name"])
    }

    func testSortsByAlbumWithMissingAlbumsLast() {
        XCTAssertEqual(titles([song("Loose"), song("B side", album: "Zebra"), song("A side", album: "Apples")], .album), ["A side", "B side", "Loose"])
    }

    func testSortsByDownloadDateBothWaysWithTiesByTitle() {
        let songs = [song("Middle", added: 200), song("New b", added: 300), song("New a", added: 300), song("Old", added: 100)]
        XCTAssertEqual(titles(songs, .newest), ["New a", "New b", "Middle", "Old"])
        XCTAssertEqual(titles(songs, .oldest), ["Old", "Middle", "New a", "New b"])
    }

    func testSortsByGenreThenArtistWithUnknownGenresLast() {
        let songs = [song("Untagged", artist: "A"), song("Zed song", artist: "Zed", genre: "Pop"), song("Abba song", artist: "Abba", genre: "pop"), song("Loud", artist: "M", genre: "Metal")]
        XCTAssertEqual(titles(songs, .genre), ["Loud", "Abba song", "Zed song", "Untagged"])
    }

    func testGroupsGenresIgnoringCaseWithOtherLast() {
        let groups = genreGroups([song("a"), song("b", genre: "Pop"), song("c", genre: "pop"), song("d", genre: "Metal")])
        XCTAssertEqual(groups.map { $0.name.lowercased() }, ["metal", "pop", "other"])
        XCTAssertEqual(groups.map(\.songs.count), [1, 2, 1])
    }

    func testPlaceholdersArentGenres() {
        for placeholder in [nil, "", "  ", "Unknown", "<unknown>", "other", "17", "(17)", "Music"] as [String?] {
            XCTAssertNil(cleanGenre(placeholder), placeholder ?? "nil")
        }
        XCTAssertEqual(cleanGenre(" pop "), "Pop")
        XCTAssertEqual(cleanGenre("R&B"), "R&B")
        XCTAssertEqual(cleanGenre("Rock; Metal"), "Rock")
        XCTAssertEqual(cleanGenre("(17)Rock"), "Rock")
    }

    func testSpellingsOfOneGenreMeet() {
        for spelling in ["hip hop", "Hip Hop", "hiphop", "Rap", "Hip-Hop/Rap"] {
            XCTAssertEqual(cleanGenre(spelling), "Hip-Hop", spelling)
        }
        XCTAssertEqual(cleanGenre("rnb"), "R&B")
        XCTAssertEqual(cleanGenre("K-pop"), "K-Pop")
        XCTAssertEqual(cleanGenre("Trap; Hip-Hop"), "Trap")
        XCTAssertEqual(cleanGenre("Pop/Rock"), "Pop")
        XCTAssertEqual(cleanGenre("drum and  bass"), "Drum And Bass")
    }

    func testOnlineGenresOnlyCountForTheRightSong() {
        XCTAssertTrue(sameName("The Weeknd feat. Daft Punk", "the weeknd"))
        XCTAssertTrue(sameName("Blinding Lights", "The Weeknd - Blinding Lights"))
        XCTAssertFalse(sameName("Abba", "A"))
        XCTAssertFalse(sameName("Someone Else", "The Weeknd"))
        XCTAssertFalse(sameName("", "The Weeknd"))
    }

    func testReadsNamesFromUntaggedFiles() {
        XCTAssertEqual(nameFromFile("03 - The Weeknd - Blinding Lights").artist, "The Weeknd")
        XCTAssertEqual(nameFromFile("03 - The Weeknd - Blinding Lights").title, "Blinding Lights")
        XCTAssertNil(nameFromFile("01 - Alone Again").artist)
        XCTAssertEqual(nameFromFile("01 - Alone Again").title, "Alone Again")
    }

    func testReadsFlacTagsLengthAndCover() {
        var stream = [UInt8](repeating: 0, count: 18)
        // 44100 Hz (20 bits at byte 10), 88200 samples (36 bits ending at byte 17): two seconds.
        stream[10] = 0x0A; stream[11] = 0xC4; stream[12] = 0x40
        stream[14] = 0x00; stream[15] = 0x01; stream[16] = 0x58; stream[17] = 0x88
        func littleEndian(_ value: Int) -> [UInt8] { (0..<4).map { UInt8(value >> (8 * $0) & 255) } }
        func bigEndian(_ value: Int) -> [UInt8] { (0..<4).reversed().map { UInt8(value >> (8 * $0) & 255) } }
        func block(_ type: UInt8, _ body: [UInt8], last: Bool = false) -> [UInt8] {
            [type | (last ? 0x80 : 0), UInt8(body.count >> 16 & 255), UInt8(body.count >> 8 & 255), UInt8(body.count & 255)] + body
        }
        let comments = ["TITLE=Alone Again", "artist=The Weeknd", "GENRE=R&B"]
        let vorbis = littleEndian(0) + littleEndian(comments.count) + comments.flatMap { littleEndian($0.utf8.count) + Array($0.utf8) }
        let image: [UInt8] = [1, 2, 3]
        let picture = bigEndian(3) + bigEndian(0) + bigEndian(0) + [UInt8](repeating: 0, count: 16) + bigEndian(image.count) + image
        let info = parseFlac(Array("fLaC".utf8) + block(0, stream) + block(4, vorbis) + block(6, picture, last: true))
        XCTAssertEqual(info?.tags["TITLE"], "Alone Again")
        XCTAssertEqual(info?.tags["ARTIST"], "The Weeknd")
        XCTAssertEqual(info?.tags["GENRE"], "R&B")
        XCTAssertEqual(info?.durationMs, 2000)
        XCTAssertEqual(info?.picture.map { [UInt8]($0) }, image)
        XCTAssertNil(parseFlac(Array("nope".utf8) + [0, 0, 0]))
    }

    // MARK: Music of the Day

    func testWeatherCodesMeanTheRightSky() {
        let expected: [Int: Weather] = [
            0: .clear, 1: .clear, 2: .cloudy, 3: .cloudy, 45: .cloudy, 51: .rain, 67: .rain, 80: .rain,
            71: .snow, 86: .snow, 95: .storm, 99: .storm,
        ]
        for (code, weather) in expected { XCTAssertEqual(weatherFromCode(code), weather, "code \(code)") }
    }

    func testTodaysSongSuitsTheWeatherAndStaysPutAllDay() {
        func chartSong(_ name: String, _ genre: String) -> ChartSong { ChartSong(title: name, artist: "x", artURL: "", genre: genre) }
        let chart = [chartSong("Sunny", "Pop"), chartSong("Sad", "R&B/Soul"), chartSong("Loud", "Metal"), chartSong("Soft", "Jazz")]
        let rainy = (0...6).compactMap { pickForToday(chart, weather: .rain, day: $0)?.title }
        XCTAssertEqual(Set(rainy), ["Sad", "Soft"]) // suits the weather, and changes from day to day
        XCTAssertEqual(pickForToday(chart, weather: .rain, day: 100), pickForToday(chart, weather: .rain, day: 100))
        XCTAssertEqual(pickForToday(Array(chart.prefix(1)), weather: .snow, day: 0)?.title, "Sunny") // nothing fits: still a song
        XCTAssertEqual(pickForToday(chart, weather: nil, day: 3)?.title, "Soft") // no weather known: just the chart
        XCTAssertNil(pickForToday([], weather: .clear, day: 0))
    }

    // MARK: Visualizer

    func testAnalyzerPutsASineInTheRightBand() {
        let rate = 44_100
        let sine = (0..<fftSize).map { Float(0.5 * sin(2 * Double.pi * 1000 * Double($0) / Double(rate))) }
        var levels = [Float](repeating: 0, count: spectrumBands)
        SpectrumAnalyzer().analyze(sine, sampleRate: Float(rate), into: &levels)
        let loudest = levels.indices.max { levels[$0] < levels[$1] }!
        let expected = levels.indices.first { bandEdgeHz($0 + 1) > 1000 }!
        XCTAssertLessThanOrEqual(abs(loudest - expected), 1)
        XCTAssertGreaterThan(levels[loudest], 0.7)
        XCTAssertLessThan(levels[3], 0.1)
    }

    func testSilenceIsSilent() {
        var levels = [Float](repeating: 1, count: spectrumBands)
        SpectrumAnalyzer().analyze([Float](repeating: 0, count: fftSize), sampleRate: 44_100, into: &levels)
        XCTAssertTrue(levels.allSatisfy { $0 == 0 })
    }

    // MARK: Network: everything here arrives from strangers

    /// zlib framing around Apple's raw deflate: a header the reader checks, and a trailer it doesn't.
    private func compress(_ bytes: [UInt8]) -> [UInt8] {
        let capacity = bytes.count + 1024
        var out = [UInt8](repeating: 0, count: capacity)
        let count = compression_encode_buffer(&out, capacity, bytes, bytes.count, nil, COMPRESSION_ZLIB)
        return [0x78, 0x9C] + out[0..<count] + [0, 0, 0, 0]
    }

    private func addFile(_ out: Out, _ path: String, _ size: Int64, _ attributes: [(Int, Int)] = []) {
        out.u8(1).str(path).u64(size).str("").u32(attributes.count)
        for (code, value) in attributes { out.u32(code).u32(value) }
    }

    func testParsesSearchResponseKeepingOnlyAudioAndTheDialledUser() throws {
        let body = Out().str("spoofed-name").u32(77).u32(3)
        addFile(body, "C:\\Music\\Album\\01 - Song.flac", 30_000_000, [(1, 240), (4, 44_100), (5, 16)])
        addFile(body, "C:\\Music\\Album\\cover.jpg", 100)
        addFile(body, "/music/song.mp3", 8_000_000, [(0, 320)])
        body.u8(1).u32(2_000_000).u32(3)
        let parsed = try parseSearchResponse(compress(body.bytes), user: "real-user")
        XCTAssertEqual(parsed.token, 77)
        XCTAssertEqual(parsed.results.map(\.title), ["Song", "song"])
        let flac = parsed.results[0]
        XCTAssertEqual(flac.user, "real-user")
        XCTAssertEqual(flac.folder, "Album")
        XCTAssertEqual(flac.format, "FLAC 16/44")
        XCTAssertEqual(flac.qualityLevel, 5)
        XCTAssertEqual(flac.seconds, 240)
        XCTAssertTrue(flac.slotFree)
        XCTAssertEqual(flac.speedLevel, 4)
        XCTAssertEqual(flac.queue, 3)
        XCTAssertEqual(parsed.results[1].format, "MP3 320")
    }

    func testTruncatedSearchResponseThrowsInsteadOfMisreading() {
        let body = Out().str("x").u32(1).u32(5)
        addFile(body, "a.mp3", 10)
        XCTAssertThrowsError(try parseSearchResponse(compress(body.bytes), user: "x"))
    }

    func testAbsurdListLengthsAreRefusedBeforeAllocating() {
        let body = Out().str("x").u32(1).u32(Int(Int32.max))
        XCTAssertThrowsError(try parseSearchResponse(compress(body.bytes), user: "x"))
    }

    func testCompressionBombsAreRefused() {
        XCTAssertThrowsError(try inflate(compress([UInt8](repeating: 0, count: 1 << 20)), limit: 64 * 1024))
    }

    func testGarbageIsntMistakenForCompressedData() {
        XCTAssertThrowsError(try inflate(Array("this is not zlib".utf8), limit: 1024))
    }

    func testRemotePathsCantEscapeOrSmuggleOtherFileTypes() {
        XCTAssertEqual(safeAudioFileName("C:\\Music\\..\\..\\evil.mp3"), "evil.mp3")
        XCTAssertEqual(safeAudioFileName("../../../evil.FLAC"), "evil.flac")
        XCTAssertEqual(safeAudioFileName("x\\a:b.mp3"), "a_b.mp3")
        XCTAssertEqual(safeAudioFileName("..hidden.mp3"), "hidden.mp3")
        XCTAssertNil(safeAudioFileName("song.mp3.exe"))
        XCTAssertNil(safeAudioFileName(".."))
        XCTAssertNil(safeAudioFileName("folder\\.mp3"))
        XCTAssertNil(safeAudioFileName("no-extension"))
    }

    func testOnlyPublicAddressesCanBeDialled() {
        XCTAssertTrue(isPublicAddress(8, 8, 8, 8))
        XCTAssertTrue(isPublicAddress(208, 76, 170, 59))
        XCTAssertTrue(isPublicAddress(172, 32, 0, 1))
        for address in [(10, 0, 2, 2), (192, 168, 1, 1), (172, 16, 0, 1), (127, 0, 0, 1), (169, 254, 1, 1), (224, 0, 0, 1), (0, 0, 0, 0)] {
            XCTAssertFalse(isPublicAddress(address.0, address.1, address.2, address.3), "\(address)")
        }
    }

    func testADownloadHasToReallyBeAudio() {
        func text(_ value: String) -> [UInt8] { Array(value.data(using: .isoLatin1)!) }
        let audio: [[UInt8]] = [
            text("ID3\u{3}"), [0xFF, 0xFB, 0x90, 0x00], [0xFF, 0xF1, 0x50, 0x80], text("fLaC\u{0}"),
            text("RIFF\u{0}\u{0}\u{0}\u{0}WAVE"), text("\u{0}\u{0}\u{0}\u{20}ftypM4A "),
        ]
        for file in audio { XCTAssertTrue(looksLikeAudio(file), "\(file)") }
        let notAudio: [[UInt8]] = [
            text("MZ\u{90}\u{0}"), text("PK\u{3}\u{4}"), text("<html>"), [0xFF, 0xD8, 0xFF, 0xE0],
            text("RIFF\u{0}\u{0}\u{0}\u{0}AVI "), [],
        ]
        for file in notAudio { XCTAssertFalse(looksLikeAudio(file), "\(file)") }
    }

    func testStringsRoundTripByteForByte() throws {
        let raw = String(bytes: [0xE9, 0x41, 0xFF], encoding: .isoLatin1)! // not valid UTF-8
        XCTAssertEqual(try In(Out().raw(raw).bytes).str(), raw)
        XCTAssertEqual(readable(raw), raw)
        XCTAssertEqual(readable(try In(Out().str("音楽").bytes).str()), "音楽")
    }

    func testTheBestMatchComesFirstEvenWhenARemixIsSharedMore() {
        let remix = "Music\\The Weeknd - Blinding Lights (Chromatics Remix).mp3"
        let songs = groupSongs([file("a", remix), file("b", remix), file("c", remix), file("d", "Music\\The Weeknd - Blinding Lights.mp3")])
        XCTAssertEqual(rankSongs(songs, query: "the weeknd blinding lights", order: .mostShared).first?.title, "Blinding Lights (Chromatics Remix)")
        XCTAssertEqual(rankSongs(songs, query: "the weeknd blinding lights", order: .bestMatch).map(\.title), ["Blinding Lights", "Blinding Lights (Chromatics Remix)"])
        XCTAssertEqual(rankSongs(songs, query: "blinding lights remix", order: .bestMatch).first?.title, "Blinding Lights (Chromatics Remix)", "asked for")
    }

    func testOldPlaylistsLoadWithoutAPictureOrDescription() throws {
        let old = try JSONDecoder().decode(Playlist.self, from: Data(#"{"id":"p","name":"Road Trip","songPaths":["a"]}"#.utf8))
        XCTAssertEqual([old.description, old.cover], ["", ""])
        let saved = try JSONEncoder().encode(Playlist(id: "p", name: "n", songPaths: [], description: "d", cover: "c.jpg"))
        let kept = try JSONDecoder().decode(Playlist.self, from: saved)
        XCTAssertEqual([kept.description, kept.cover], ["d", "c.jpg"])
    }

    private func file(_ user: String, _ path: String) -> SearchResult {
        SearchResult(user: user, path: path, size: 1_000_000, bitrate: 320, seconds: 0, sampleRate: 0, bitDepth: 0, slotFree: true, speed: 100_000, queue: 0)
    }

    func testReadsSongNamesFromTheCommonWaysPeopleNameFiles() {
        func check(_ path: String, _ artist: String, _ title: String, _ album: String) {
            let result = file("u", path)
            XCTAssertEqual([result.artist, result.title, result.album], [artist, title, album], path)
        }
        check("Music\\The Weeknd\\After Hours\\03 - Blinding Lights.flac", "The Weeknd", "Blinding Lights", "After Hours")
        check("@@abcde\\Music\\The Weeknd - After Hours (2020) [FLAC]\\03. Blinding Lights.mp3", "The Weeknd", "Blinding Lights", "After Hours")
        check("D:\\Downloads\\The Weeknd - Blinding Lights.mp3", "The Weeknd", "Blinding Lights", "")
        check("C:\\Music\\Song.mp3", "", "Song", "")
        check("C:\\..\\..\\Song.mp3", "", "Song", "")
        check("song.mp3", "", "song", "")
    }

    func testGroupsTheSameSongFromManyPeople() {
        let songs = groupSongs([
            file("a", "x\\The Weeknd - Blinding Lights.flac"),
            file("b", "y\\the weeknd - blinding lights!.mp3"),
            file("c", "z\\Levitating.mp3"),
        ])
        XCTAssertEqual(songs.map(\.sources.count), [2, 1])
        XCTAssertEqual(songs[0].title, "Blinding Lights")
        XCTAssertEqual(songs[0].best.user, "a") // keeps the incoming best-first order
    }

    func testAFolderOfSongsIsAnAlbumAndTheFullestCopyWins() {
        let albums = groupAlbums([
            file("a", "The Weeknd\\After Hours\\01 - Alone Again.mp3"),
            file("a", "The Weeknd\\After Hours\\02 - Too Late.mp3"),
            file("b", "The Weeknd\\After Hours\\03 - Hardest To Love.mp3"),
            file("b", "The Weeknd\\After Hours\\02 - Too Late.mp3"),
            file("b", "The Weeknd\\After Hours\\01 - Alone Again.mp3"),
            file("c", "Various\\One Track Folder\\01 - Lonely.mp3"),
        ])
        XCTAssertEqual(albums.count, 1) // a single match isn't an album
        XCTAssertEqual(albums[0].title, "After Hours")
        XCTAssertEqual(albums[0].tracks[0].user, "b")
        XCTAssertEqual(albums[0].tracks.map(\.title), ["Alone Again", "Too Late", "Hardest To Love"])
        XCTAssertEqual(albums[0].copies, 2)
    }

    // MARK: Other sources and sharing

    func testTextSavedWithTheWrongEncodingReadsRight() {
        XCTAssertEqual(fixMojibake("CANâ€™T SEE"), "CAN’T SEE")
        XCTAssertEqual(fixMojibake("CafÃ© del Mar"), "Café del Mar")
        XCTAssertEqual(fixMojibake("Beyoncé"), "Beyoncé") // already right: left alone
        XCTAssertEqual(fixMojibake("中村レコード"), "中村レコード")
        XCTAssertEqual(fixMojibake("Plain"), "Plain")
    }

    func testSearchesLeaveOutWhatFileNamesRarelyHave() {
        XCTAssertEqual(networkQuery("Ashe - Stop The Wedding!"), "ashe stop wedding")
        XCTAssertEqual(networkQuery("Calvin Harris – Summer (feat. Someone) [Remastered 2014]"), "calvin harris summer")
        XCTAssertEqual(networkQuery("Dua Lipa Levitating ft. DaBaby"), "dua lipa levitating")
        XCTAssertEqual(networkQuery("Simon & Garfunkel - The Boxer"), "simon garfunkel boxer")
        XCTAssertEqual(networkQuery("Don't Stop Me Now"), "don stop me now")
        XCTAssertEqual(networkQuery("Left Behind"), "left behind") // "ft" only counts as a word of its own
        XCTAssertEqual(networkQuery(" 愛 "), "愛") // nothing would be left, so it goes as typed
        XCTAssertEqual(fewerWords("ashe stop wedding"), "stop wedding")
        XCTAssertNil(fewerWords("levitating"))
    }

    func testAnotherSourceIsTheSameSongTheSameKindOfFileFirst() {
        let flac = file("a", "Music\\The Weeknd - Starboy.flac")
        let mp3 = file("b", "Music\\The Weeknd - Starboy.mp3")
        let otherFlac = file("c", "Tapes\\The Weeknd - Starboy.flac")
        let otherSong = file("d", "Music\\The Weeknd - Blinding Lights.flac")
        let all = [flac, mp3, otherFlac, otherSong, mp3]
        XCTAssertEqual(otherSources(flac, all: all).map(\.user), ["c", "b"])
        XCTAssertEqual(otherSources(mp3, all: all).map(\.user), ["a", "c"])
        XCTAssertTrue(otherSources(otherSong, all: all).isEmpty)
        let nameless = file("e", "Music\\!!!.mp3")
        XCTAssertTrue(otherSources(nameless, all: [nameless, file("f", "Other\\???.mp3")]).isEmpty) // no words to compare
    }

    private func shared(_ name: String, _ size: Int64 = 1) -> SharedFile {
        SharedFile(url: URL(fileURLWithPath: "/var/mobile/Containers/Data/Documents/Downloads/\(name)"), size: size)
    }

    func testASharedFileGivesAwayNothingAboutThePhone() {
        let file = shared("中村 - Song.mp3", 5)
        XCTAssertEqual(readable(file.name), "中村 - Song.mp3")
        XCTAssertEqual(readable(file.path), "Kiku\\中村 - Song.mp3")
        XCTAssertFalse(readable(file.path).contains("Containers"))
    }

    func testSearchesFollowTheNetworksRules() {
        let words = shared("The Weeknd - Blinding Lights.mp3").words
        func hit(_ query: String) -> Bool { NetworkSearch(query).matches(words) }
        XCTAssertTrue(hit("weeknd blinding"))
        XCTAssertTrue(hit("BLINDING  lights"))
        XCTAssertFalse(hit("weeknd starboy"))
        XCTAssertFalse(hit("blind")) // whole words only
        XCTAssertTrue(hit("*inding"))
        XCTAssertFalse(hit("blinding -weeknd"))
        XCTAssertTrue(hit("blinding -starboy"))
        XCTAssertFalse(hit("-starboy")) // nothing actually asked for
        XCTAssertFalse(hit(""))
        XCTAssertFalse(hit("!!! ???"))
        XCTAssertTrue(NetworkSearch("ac/dc").matches(shared("AC-DC - Thunder.flac").words))
    }

    func testOurSearchAnswersReadBackThroughOurOwnParser() throws {
        let files = [shared("A - One.flac", 300), shared("中村 - Two.mp3", 400)]
        let parsed = try parseSearchResponse(deflate(searchResultBody(me: "me", token: 77, files: files, slotFree: true, speed: 1000, queue: 2)), user: "them")
        XCTAssertEqual(parsed.token, 77)
        XCTAssertEqual(parsed.results.map { readable($0.path) }, ["Kiku\\A - One.flac", "Kiku\\中村 - Two.mp3"])
        XCTAssertEqual(parsed.results.map(\.size), [300, 400])
        XCTAssertEqual(parsed.results[0].user, "them")
        XCTAssertTrue(parsed.results[0].slotFree)
        XCTAssertEqual(parsed.results[0].speed, 1000)
        XCTAssertEqual(parsed.results[0].queue, 2)
    }

    func testTheSharedListHasTheLayoutOtherClientsExpect() throws {
        let reader = In(try inflate(deflate(sharedListBody([shared("A - One.flac", 300)])), limit: 1 << 20))
        XCTAssertEqual(try reader.u32(), 1) // folders
        XCTAssertEqual(try reader.str(), "Kiku")
        XCTAssertEqual(try reader.u32(), 1) // files
        XCTAssertEqual(try reader.u8(), 1)
        XCTAssertEqual(try reader.str(), "A - One.flac")
        XCTAssertEqual(try reader.u64(), 300)
        XCTAssertEqual(try reader.str(), "")
        XCTAssertEqual(try reader.u32(), 0) // attributes
        XCTAssertEqual(try reader.u32(), 0)
        XCTAssertEqual(try reader.u32(), 0) // private folders
        XCTAssertEqual(reader.remaining, 0)
        XCTAssertEqual(try In(sharedListBody([])).u32(), 0)
    }

    func testOnlyTheSharedFolderHasContents() throws {
        let files = [shared("A - One.flac", 300)]
        let known = In(folderContentsBody(token: 9, folder: "Kiku", files: files))
        XCTAssertEqual(try known.u32(), 9)
        XCTAssertEqual(try known.str(), "Kiku")
        XCTAssertEqual(try known.u32(), 1)
        let other = In(folderContentsBody(token: 9, folder: "C:\\Windows", files: files))
        XCTAssertEqual(try other.u32(), 9)
        XCTAssertEqual(try other.str(), "C:\\Windows")
        XCTAssertEqual(try other.u32(), 0) // they learn nothing from asking
        XCTAssertEqual(other.remaining, 0)
    }

    func testCompressedDataRoundTripsWithARealChecksum() throws {
        let data = (0..<100_000).map { UInt8($0 % 7) }
        XCTAssertEqual(try inflate(deflate(data), limit: 200_000), data)
        XCTAssertEqual(adler32(Array("Wikipedia".utf8)), 0x11E6_0398)
    }

    // MARK: Playlists

    func testAListsLengthReadsNaturally() {
        func song(minutes: Int) -> Song { Song(id: "/s", title: "s", artist: "a", album: "", durationMs: minutes * 60_000, genre: "", dateAdded: Date()) }
        XCTAssertEqual(totalLength([]), "0 min")
        XCTAssertEqual(totalLength([song(minutes: 3), song(minutes: 4)]), "7 min")
        XCTAssertEqual(totalLength([song(minutes: 61), song(minutes: 13)]), "1 hr 14 min")
    }

    func testLikingMakesOneListThatStaysFirstAndTogglesTheSong() {
        let library = UserLibrary.shared
        let liked = song("A liked one")
        defer { library.deletePlaylist(id: likedID) } // the tour runs on this same simulator afterwards
        XCTAssertFalse(library.isLiked(liked))
        library.toggleLiked(liked)
        XCTAssertTrue(library.isLiked(liked))
        XCTAssertEqual(library.playlists.first?.id, likedID)
        library.toggleLiked(liked)
        XCTAssertFalse(library.isLiked(liked))
        XCTAssertEqual(library.playlists.filter { $0.id == likedID }.count, 1)
    }

    func testReadyUploadersAndBetterQualityComeFirst() {
        func result(_ free: Bool, _ fileExtension: String, _ speed: Int, _ queue: Int) -> SearchResult {
            SearchResult(user: "u", path: "s.\(fileExtension)", size: 1_000_000, bitrate: 192, seconds: 0, sampleRate: 0, bitDepth: 0, slotFree: free, speed: speed, queue: queue)
        }
        let busyLossless = result(false, "flac", 9_000_000, 9)
        let readyLossy = result(true, "mp3", 100_000, 0)
        let readyLossless = result(true, "flac", 100_000, 0)
        XCTAssertEqual([busyLossless, readyLossy, readyLossless].sorted(by: bestFirst).map(\.fileExtension), ["flac", "mp3", "flac"])
        XCTAssertTrue([busyLossless, readyLossy, readyLossless].sorted(by: bestFirst)[0].slotFree)
    }
}
