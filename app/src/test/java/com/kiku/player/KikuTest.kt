package com.kiku.player

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.util.zip.DeflaterOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class KikuTest {
    @Test
    fun theVisualizerAlwaysHasTwoColoursToLightItsStage() {
        val red = androidx.compose.ui.graphics.Color(0xFFE02020)
        val second = stageColors(null, red)[1]
        assertTrue("a cover of one colour gets its neighbour round the wheel: orange from red", second.green > second.blue && second.red > 0.7f)
        val grey = stageColors(null, androidx.compose.ui.graphics.Color(0xFF808080))
        assertTrue("a grey cover gets a lighter grey, not a colour it doesn't have", abs(grey[1].red - grey[1].blue) < 0.02f && grey[1].red > grey[0].red)
    }

    // lyrics

    @Test
    fun parsesLrcTimestampsMultiTagsAndSorts() {
        val lrc = "[ar: Someone]\n[00:12.34]Hello\r\n[01:02.5] World \n[00:05.00][00:07.000]Twice\n[00:09.00]\nnot a lyric"
        assertEquals(
            listOf(
                LyricLine(5_000, "Twice"),
                LyricLine(7_000, "Twice"),
                LyricLine(9_000, ""),
                LyricLine(12_340, "Hello"),
                LyricLine(62_500, "World"),
            ),
            parseLrc(lrc),
        )
    }

    @Test
    fun savedLyricsReloadAsTheRightKind() {
        assertEquals(Lyrics.Synced(listOf(LyricLine(1_000, "Line"))), lyricsFromText("[00:01.00]Line"))
        assertEquals(Lyrics.Plain("Just words"), lyricsFromText(" Just words\n"))
    }

    @Test
    fun lyricsFileNameCantEscapeItsFolder() {
        assertEquals("AC_DC - T.N.T_ Live_.txt", lyricsFileName("AC/DC", "T.N.T: Live?"))
        assertEquals(".._.. - _evil.txt", lyricsFileName("../..", "/evil"))
    }

    // sorting

    private fun song(title: String, artist: String = "A", album: String = "", added: Long = 0, genre: String = "") =
        Song(0, title, artist, album, 0, "audio/mpeg", "/$title", added, genre)

    private fun titles(songs: List<Song>, order: SortOrder) = sortSongs(songs, order).map { it.title }

    @Test
    fun sortsTitlesIgnoringCaseAndAccents() {
        val songs = listOf(song("banana"), song("Apple"), song("Éclair"), song("cherry"))
        assertEquals(listOf("Apple", "banana", "cherry", "Éclair"), titles(songs, SortOrder.TitleAz))
        assertEquals(listOf("Éclair", "cherry", "banana", "Apple"), titles(songs, SortOrder.TitleZa))
    }

    @Test
    fun sortsByArtistThenAlbumWithUnknownsLast() {
        val songs = listOf(
            song("No name", UNKNOWN_ARTIST),
            song("Two", "Zed", "B"),
            song("One", "Zed", "A"),
            song("Three", "abba", "C"),
        )
        assertEquals(listOf("Three", "One", "Two", "No name"), titles(songs, SortOrder.Artist))
    }

    @Test
    fun sortsByAlbumWithMissingAlbumsLast() {
        val songs = listOf(song("Loose"), song("B side", album = "Zebra"), song("A side", album = "Apples"))
        assertEquals(listOf("A side", "B side", "Loose"), titles(songs, SortOrder.Album))
    }

    @Test
    fun sortsByDownloadDateBothWaysWithTiesByTitle() {
        val songs = listOf(song("Middle", added = 200), song("New b", added = 300), song("New a", added = 300), song("Old", added = 100))
        assertEquals(listOf("New a", "New b", "Middle", "Old"), titles(songs, SortOrder.Newest))
        assertEquals(listOf("Old", "Middle", "New a", "New b"), titles(songs, SortOrder.Oldest))
    }

    @Test
    fun sortsByGenreThenArtistWithUnknownGenresLast() {
        val songs = listOf(
            song("Untagged", "A"),
            song("Zed song", "Zed", genre = "Pop"),
            song("Abba song", "Abba", genre = "pop"),
            song("Loud", "M", genre = "Metal"),
        )
        assertEquals(listOf("Loud", "Abba song", "Zed song", "Untagged"), titles(songs, SortOrder.Genre))
    }

    @Test
    fun groupsGenresIgnoringCaseWithOtherLast() {
        val groups = genreGroups(listOf(song("a"), song("b", genre = "Pop"), song("c", genre = "pop"), song("d", genre = "Metal")))
        assertEquals(listOf("Metal", "Pop", NO_GENRE), groups.map { it.first })
        assertEquals(listOf(1, 2, 1), groups.map { it.second.size })
    }

    @Test
    fun placeholdersArentGenres() {
        listOf(null, "", "  ", "Unknown", "<unknown>", "other", "17", "(17)", "Music").forEach { assertNull(it, cleanGenre(it)) }
        assertEquals("Pop", cleanGenre(" pop "))
        assertEquals("R&B", cleanGenre("R&B"))
        assertEquals("Rock", cleanGenre("Rock; Metal"))
        assertEquals("Hip-Hop", cleanGenre("Hip-Hop/Rap"))
        assertEquals("Hip-Hop", cleanGenre("rap"))
        assertEquals("Singer-Songwriter", cleanGenre("Singer/Songwriter"))
    }

    @Test
    fun onlineGenresOnlyCountForTheRightSong() {
        assertTrue(sameName("The Weeknd feat. Daft Punk", "the weeknd"))
        assertTrue(sameName("Blinding Lights", "The Weeknd - Blinding Lights"))
        assertFalse(sameName("Abba", "A"))
        assertFalse(sameName("Someone Else", "The Weeknd"))
        assertFalse(sameName("", "The Weeknd"))
    }

    @Test
    fun aListsLengthReadsNaturally() {
        fun song(minutes: Int) = Song(0, "s", "a", "", minutes * 60_000L, "audio/mpeg", "/s", 0)
        assertEquals("43 min", totalLength(listOf(song(40), song(3))))
        assertEquals("1 hr 12 min", totalLength(listOf(song(60), song(12))))
        assertEquals("0 min", totalLength(emptyList()))
    }

    @Test
    fun likingMakesOneListThatStaysFirstAndTogglesTheSong() {
        val liked = song("Liked one")
        val other = song("Other one")
        UserLibrary.createPlaylist("Mine")
        UserLibrary.toggleLiked(liked)
        UserLibrary.toggleLiked(other)
        assertTrue(UserLibrary.isLiked(liked))
        assertEquals(LIKED_ID, UserLibrary.playlists.first().id)
        UserLibrary.toggleLiked(liked)
        assertFalse(UserLibrary.isLiked(liked))
        assertTrue(UserLibrary.isLiked(other))
        assertEquals(1, UserLibrary.playlists.count { it.id == LIKED_ID })
    }

    // music of the day

    @Test
    fun weatherCodesMeanTheRightSky() {
        val expected = mapOf(
            0 to Weather.Clear, 1 to Weather.Clear, 2 to Weather.Cloudy, 3 to Weather.Cloudy, 45 to Weather.Cloudy,
            51 to Weather.Rain, 67 to Weather.Rain, 80 to Weather.Rain, 71 to Weather.Snow, 86 to Weather.Snow,
            95 to Weather.Storm, 99 to Weather.Storm,
        )
        expected.forEach { (code, weather) -> assertEquals("code $code", weather, weatherFromCode(code)) }
    }

    @Test
    fun todaysSongSuitsTheWeatherAndStaysPutAllDay() {
        fun chartSong(name: String, genre: String) = ChartSong(name, "x", "", genre)
        val chart = listOf(chartSong("Sunny", "Pop"), chartSong("Sad", "R&B/Soul"), chartSong("Loud", "Metal"), chartSong("Soft", "Jazz"))
        val rainy = (0L..6L).mapNotNull { pickForToday(chart, Weather.Rain, it)?.title }
        assertTrue(rainy.all { it == "Sad" || it == "Soft" })
        assertEquals(setOf("Sad", "Soft"), rainy.toSet()) // changes daily
        assertEquals(pickForToday(chart, Weather.Rain, 100), pickForToday(chart, Weather.Rain, 100))
        assertEquals("Sunny", pickForToday(chart.take(1), Weather.Snow, 0)?.title) // still a song
        assertEquals("Soft", pickForToday(chart, null, 3)?.title) // chart only
        assertNull(pickForToday(emptyList(), Weather.Clear, 0))
    }

    // visualizer

    @Test
    fun analyzerPutsASineInTheRightBand() {
        val rate = 44_100
        val sine = FloatArray(FFT_SIZE) { 0.5f * sin(2 * PI * 1000 * it / rate).toFloat() }
        val levels = FloatArray(SPECTRUM_BANDS)
        SpectrumAnalyzer().analyze(sine, rate, levels)
        val loudest = levels.indices.maxBy { levels[it] }
        val expected = levels.indices.first { bandEdgeHz(it + 1) > 1000f }
        assertTrue("loudest band $loudest, expected near $expected", abs(loudest - expected) <= 1)
        assertTrue("sine should be loud, got ${levels[loudest]}", levels[loudest] > 0.7f)
        assertTrue("far band should be quiet, got ${levels[3]}", levels[3] < 0.1f)
    }

    @Test
    fun silenceIsSilent() {
        val levels = FloatArray(SPECTRUM_BANDS) { 1f }
        SpectrumAnalyzer().analyze(FloatArray(FFT_SIZE), 44_100, levels)
        assertTrue(levels.all { it == 0f })
    }

    // network stuff, everything here comes from strangers

    private fun compress(bytes: ByteArray) = ByteArrayOutputStream().also { out ->
        DeflaterOutputStream(out).use { it.write(bytes) }
    }.toByteArray()

    private fun Out.file(path: String, size: Long, vararg attributes: Pair<Int, Int>) = apply {
        u8(1)
        str(path)
        u64(size)
        str("")
        u32(attributes.size)
        attributes.forEach { (code, value) ->
            u32(code)
            u32(value)
        }
    }

    @Test
    fun parsesSearchResponseKeepingOnlyAudioAndTheDialledUser() {
        val body = Out().str("spoofed-name").u32(77).u32(3)
            .file("C:\\Music\\Album\\01 - Song.flac", 30_000_000, 1 to 240, 4 to 44_100, 5 to 16)
            .file("C:\\Music\\Album\\cover.jpg", 100)
            .file("/music/song.mp3", 8_000_000, 0 to 320)
            .u8(1).u32(2_000_000).u32(3)
            .toByteArray()
        val parsed = parseSearchResponse(compress(body), "real-user")
        assertEquals(77, parsed.token)
        assertEquals(listOf("Song", "song"), parsed.results.map { it.title })
        val flac = parsed.results[0]
        assertEquals("real-user", flac.user)
        assertEquals("Album", flac.folder)
        assertEquals("FLAC 16/44", flac.format)
        assertEquals(5, flac.qualityLevel)
        assertEquals(240, flac.seconds)
        assertTrue(flac.slotFree)
        assertEquals(4, flac.speedLevel)
        assertEquals(3, flac.queue)
        assertEquals("MP3 320", parsed.results[1].format)
    }

    @Test(expected = Exception::class)
    fun truncatedSearchResponseThrowsInsteadOfMisreading() {
        val body = Out().str("x").u32(1).u32(5).file("a.mp3", 10).toByteArray()
        parseSearchResponse(compress(body), "x")
    }

    @Test(expected = IOException::class)
    fun absurdListLengthsAreRefusedBeforeAllocating() {
        parseSearchResponse(compress(Out().str("x").u32(1).u32(Int.MAX_VALUE).toByteArray()), "x")
    }

    @Test(expected = IOException::class)
    fun compressionBombsAreRefused() {
        inflate(compress(ByteArray(1 shl 20)), limit = 64 * 1024)
    }

    @Test
    fun remotePathsCantEscapeOrSmuggleOtherFileTypes() {
        assertEquals("evil.mp3", safeAudioFileName("C:\\Music\\..\\..\\evil.mp3"))
        assertEquals("evil.flac", safeAudioFileName("../../../evil.FLAC"))
        assertEquals("a_b.mp3", safeAudioFileName("x\\a:b.mp3"))
        assertEquals("hidden.mp3", safeAudioFileName("..hidden.mp3"))
        assertNull(safeAudioFileName("song.mp3.exe"))
        assertNull(safeAudioFileName(".."))
        assertNull(safeAudioFileName("folder\\.mp3"))
        assertNull(safeAudioFileName("no-extension"))
    }

    @Test
    fun onlyPublicAddressesCanBeDialled() {
        fun ip(a: Int, b: Int, c: Int, d: Int) = InetAddress.getByAddress(byteArrayOf(a.toByte(), b.toByte(), c.toByte(), d.toByte()))
        assertTrue(isPublicAddress(ip(8, 8, 8, 8)))
        assertTrue(isPublicAddress(ip(208, 76, 170, 59)))
        listOf(ip(10, 0, 2, 2), ip(192, 168, 1, 1), ip(172, 16, 0, 1), ip(127, 0, 0, 1), ip(169, 254, 1, 1), ip(224, 0, 0, 1), ip(0, 0, 0, 0))
            .forEach { assertFalse(it.toString(), isPublicAddress(it)) }
    }

    @Test
    fun aDownloadHasToReallyBeAudio() {
        fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
        fun text(value: String) = value.toByteArray(Charsets.ISO_8859_1)
        listOf(
            text("ID3\u0003"), bytes(0xFF, 0xFB, 0x90, 0x00), bytes(0xFF, 0xF1, 0x50, 0x80), text("fLaC\u0000"), text("OggS\u0000"),
            text("RIFF\u0000\u0000\u0000\u0000WAVE"), text("\u0000\u0000\u0000\u0020ftypM4A "),
        ).forEach { assertTrue(String(it, Charsets.ISO_8859_1), looksLikeAudio(it)) }
        listOf(
            text("MZ\u0090\u0000"), text("PK\u0003\u0004"), text("<html>"), bytes(0xFF, 0xD8, 0xFF, 0xE0),
            text("RIFF\u0000\u0000\u0000\u0000AVI "), ByteArray(0),
        ).forEach { assertFalse(String(it, Charsets.ISO_8859_1), looksLikeAudio(it)) }
    }

    @Test
    fun stringsRoundTripByteForByte() {
        val raw = String(byteArrayOf(0xE9.toByte(), 0x41, 0xFF.toByte()), Charsets.ISO_8859_1) // bad utf-8
        val wire = Out().raw(raw).toByteArray()
        assertEquals(raw, In(wire).str())
        assertEquals(raw, readable(raw))
        assertEquals("音楽", readable(In(Out().str("音楽").toByteArray()).str()))
    }

    private fun file(user: String, path: String) = SearchResult(user, path, 1_000_000, 320, 0, 0, 0, true, 100_000, 0)

    @Test
    fun readsSongNamesFromTheCommonWaysPeopleNameFiles() {
        fun check(path: String, artist: String, title: String, album: String) {
            val result = file("u", path)
            assertEquals(path, listOf(artist, title, album), listOf(result.artist, result.title, result.album))
        }
        check("Music\\The Weeknd\\After Hours\\03 - Blinding Lights.flac", "The Weeknd", "Blinding Lights", "After Hours")
        check("@@abcde\\Music\\The Weeknd - After Hours (2020) [FLAC]\\03. Blinding Lights.mp3", "The Weeknd", "Blinding Lights", "After Hours")
        check("D:\\Downloads\\The Weeknd - Blinding Lights.mp3", "The Weeknd", "Blinding Lights", "")
        check("C:\\Music\\Song.mp3", "", "Song", "")
        check("C:\\..\\..\\Song.mp3", "", "Song", "")
        check("song.mp3", "", "song", "")
    }

    @Test
    fun groupsTheSameSongFromManyPeople() {
        val songs = groupSongs(
            listOf(
                file("a", "x\\The Weeknd - Blinding Lights.flac"),
                file("b", "y\\the weeknd - blinding lights!.mp3"),
                file("c", "z\\Levitating.mp3"),
            )
        )
        assertEquals(listOf(2, 1), songs.map { it.sources.size })
        assertEquals("Blinding Lights", songs[0].title)
        assertEquals("a", songs[0].best.user) // order kept
    }

    @Test
    fun aFolderOfSongsIsAnAlbumAndTheFullestCopyWins() {
        val albums = groupAlbums(
            listOf(
                file("a", "The Weeknd\\After Hours\\01 - Alone Again.mp3"),
                file("a", "The Weeknd\\After Hours\\02 - Too Late.mp3"),
                file("b", "The Weeknd\\After Hours\\03 - Hardest To Love.mp3"),
                file("b", "The Weeknd\\After Hours\\02 - Too Late.mp3"),
                file("b", "The Weeknd\\After Hours\\01 - Alone Again.mp3"),
                file("c", "Various\\One Track Folder\\01 - Lonely.mp3"),
            )
        )
        assertEquals(1, albums.size) // 1 match != album
        assertEquals("After Hours", albums[0].title)
        assertEquals("b", albums[0].tracks[0].user)
        assertEquals(listOf("Alone Again", "Too Late", "Hardest To Love"), albums[0].tracks.map { it.title })
        assertEquals(2, albums[0].copies)
    }

    @Test
    fun textSavedWithTheWrongEncodingReadsRight() {
        assertEquals("CAN’T SEE", fixMojibake("CANâ€™T SEE"))
        assertEquals("Café del Mar", fixMojibake("CafÃ© del Mar"))
        assertEquals("Beyoncé", fixMojibake("Beyoncé")) // already fine
        assertEquals("中村レコード", fixMojibake("中村レコード"))
        assertEquals("Plain", fixMojibake("Plain"))
    }

    @Test
    fun searchesLeaveOutWhatFileNamesRarelyHave() {
        assertEquals("ashe stop wedding", networkQuery("Ashe - Stop The Wedding!"))
        assertEquals("calvin harris summer", networkQuery("Calvin Harris – Summer (feat. Someone) [Remastered 2014]"))
        assertEquals("dua lipa levitating", networkQuery("Dua Lipa Levitating ft. DaBaby"))
        assertEquals("simon garfunkel boxer", networkQuery("Simon & Garfunkel - The Boxer"))
        assertEquals("don stop me now", networkQuery("Don't Stop Me Now"))
        assertEquals("left behind", networkQuery("Left Behind")) // ft as its own word only
        assertEquals("愛", networkQuery(" 愛 ")) // as typed
        assertEquals("stop wedding", fewerWords("ashe stop wedding"))
        assertNull(fewerWords("levitating"))
    }

    @Test
    fun anotherSourceIsTheSameSongTheSameKindOfFileFirst() {
        val flac = file("a", "Music\\The Weeknd - Starboy.flac")
        val mp3 = file("b", "Music\\The Weeknd - Starboy.mp3")
        val otherFlac = file("c", "Tapes\\The Weeknd - Starboy.flac")
        val otherSong = file("d", "Music\\The Weeknd - Blinding Lights.flac")
        val all = listOf(flac, mp3, otherFlac, otherSong, mp3)
        assertEquals(listOf(otherFlac, mp3), otherSources(flac, all))
        assertEquals(listOf(flac, otherFlac), otherSources(mp3, all))
        assertTrue(otherSources(otherSong, all).isEmpty())
        val nameless = file("e", "Music\\!!!.mp3")
        assertTrue(otherSources(nameless, listOf(nameless, file("f", "Other\\???.mp3"))).isEmpty()) // no words
    }

    @Test
    fun aSharedFileGivesAwayNothingAboutThePhone() {
        val shared = SharedFile(java.io.File("/storage/emulated/0/Music/Kiku/中村 - Song.mp3"), 5)
        assertEquals("中村 - Song.mp3", readable(shared.name))
        assertEquals("Kiku\\中村 - Song.mp3", readable(shared.path))
        assertFalse("storage" in readable(shared.path))
    }

    @Test
    fun searchesFollowTheNetworksRules() {
        val words = SharedFile(java.io.File("The Weeknd - Blinding Lights.mp3"), 1).words
        fun hit(query: String) = NetworkSearch(query).matches(words)
        assertTrue(hit("weeknd blinding"))
        assertTrue(hit("BLINDING  lights"))
        assertFalse(hit("weeknd starboy"))
        assertFalse(hit("blind")) // whole words
        assertTrue(hit("*inding"))
        assertFalse(hit("blinding -weeknd"))
        assertTrue(hit("blinding -starboy"))
        assertFalse(hit("-starboy")) // nothing asked
        assertFalse(hit(""))
        assertFalse(hit("!!! ???"))
        assertTrue(SharedFile(java.io.File("AC-DC - Thunder.flac"), 1).words.let { NetworkSearch("ac/dc").matches(it) })
    }

    @Test
    fun ourSearchAnswersReadBackThroughOurOwnParser() {
        val files = listOf(SharedFile(java.io.File("A - One.flac"), 300), SharedFile(java.io.File("中村 - Two.mp3"), 400))
        val parsed = parseSearchResponse(deflate(searchResultBody("me", 77, files, true, 1000, 2)), "them")
        assertEquals(77, parsed.token)
        assertEquals(listOf("Kiku\\A - One.flac", "Kiku\\中村 - Two.mp3"), parsed.results.map { readable(it.path) })
        assertEquals(listOf(300L, 400L), parsed.results.map { it.size })
        assertEquals("them", parsed.results[0].user)
        assertTrue(parsed.results[0].slotFree)
        assertEquals(1000, parsed.results[0].speed)
        assertEquals(2, parsed.results[0].queue)
    }

    @Test
    fun theSharedListHasTheLayoutOtherClientsExpect() {
        val r = In(inflate(deflate(sharedListBody(listOf(SharedFile(java.io.File("A - One.flac"), 300)))), 1 shl 20))
        assertEquals(1, r.u32()) // folders
        assertEquals("Kiku", r.str())
        assertEquals(1, r.u32()) // files
        assertEquals(1, r.u8())
        assertEquals("A - One.flac", r.str())
        assertEquals(300L, r.u64())
        assertEquals("", r.str())
        assertEquals(0, r.u32()) // attrs
        assertEquals(0, r.u32())
        assertEquals(0, r.u32()) // private
        assertEquals(0, r.remaining)

        val empty = In(sharedListBody(emptyList()))
        assertEquals(0, empty.u32())
    }

    @Test
    fun onlyTheSharedFolderHasContents() {
        val files = listOf(SharedFile(java.io.File("A - One.flac"), 300))
        val known = In(folderContentsBody(9, "Kiku", files))
        assertEquals(9, known.u32())
        assertEquals("Kiku", known.str())
        assertEquals(1, known.u32())
        val other = In(folderContentsBody(9, "C:\\Windows", files))
        assertEquals(9, other.u32())
        assertEquals("C:\\Windows", other.str())
        assertEquals(0, other.u32()) // they learn nothing from asking, good
        assertEquals(0, other.remaining)
    }

    @Test
    fun compressedDataRoundTrips() {
        val data = ByteArray(100_000) { (it % 7).toByte() }
        assertTrue(inflate(deflate(data), 200_000).contentEquals(data))
    }

    @Test
    fun readyUploadersAndBetterQualityComeFirst() {
        fun result(free: Boolean, ext: String, speed: Int, queue: Int) =
            SearchResult("u", "s.$ext", 1_000_000, 192, 0, 0, 0, free, speed, queue)
        val busyLossless = result(false, "flac", 9_000_000, 9)
        val readyLossy = result(true, "mp3", 100_000, 0)
        val readyLossless = result(true, "flac", 100_000, 0)
        assertEquals(listOf(readyLossless, readyLossy, busyLossless), listOf(busyLossless, readyLossy, readyLossless).sortedWith(BEST_FIRST))
        assertFalse(readyLossy.extension == "flac")
    }

    @Test
    fun theBestMatchComesFirstEvenWhenARemixIsSharedMore() {
        val remix = "Music\\The Weeknd - Blinding Lights (Chromatics Remix).mp3"
        val songs = groupSongs(listOf(file("a", remix), file("b", remix), file("c", remix), file("d", "Music\\The Weeknd - Blinding Lights.mp3")))
        assertEquals("Blinding Lights (Chromatics Remix)", rankSongs(songs, "the weeknd blinding lights", ResultOrder.MostShared).first().title)
        assertEquals(
            listOf("Blinding Lights", "Blinding Lights (Chromatics Remix)"),
            rankSongs(songs, "the weeknd blinding lights", ResultOrder.BestMatch).map { it.title },
        )
        assertEquals("Blinding Lights (Chromatics Remix)", rankSongs(songs, "blinding lights remix", ResultOrder.BestMatch).first().title) // asked for
    }

    @Test
    fun aSharedPlaylistReadsAsAListOfItsSongs() {
        val songs = listOf(
            Song(1, "Blinding Lights", "The Weeknd", "", 200_000, "audio/mpeg", "/a", 0),
            Song(2, "Levitating", "Dua Lipa", "", 203_000, "audio/mpeg", "/b", 0),
        )
        val text = shareText(Playlist("p", "Road Trip", emptyList(), "Songs for the drive"), songs)
        assertEquals("Road Trip\nSongs for the drive\n2 songs · 7 min\n\n1. Blinding Lights – The Weeknd\n2. Levitating – Dua Lipa", text.replace("\r\n", "\n"))
    }

    // free music

    @Test
    fun audiusOffersOnlySongsAnyoneMayHearInFull() {
        val json = """{"data":[
            {"id":"95wro","title":"Stars In The Sky","duration":71,"is_streamable":true,"is_delete":false,"stream_conditions":null,
             "access":{"stream":true},"user":{"name":"Chill Beats"},"artwork":{"480x480":"https://a.example/480.jpg"}},
            {"id":"gated1","title":"For buyers","duration":90,"is_streamable":true,"stream_conditions":{"usdc_purchase":{}},"access":{"stream":false},"user":{"name":"X"}},
            {"id":"wait1","title":"Still processing","duration":90,"is_streamable":false,"stream_conditions":null,"user":{"name":"X"}},
            {"id":"bad/id","title":"Odd","duration":90,"is_streamable":true,"stream_conditions":null,"user":{"name":"X"}},
            {"id":"noart","title":"Plain","duration":5,"is_streamable":true,"stream_conditions":null,"user":{"name":"Y"},"artwork":{"480x480":"http://a.example/x.jpg"}}
        ]}"""
        val tracks = parseAudius(json)
        assertEquals(listOf("audius:95wro", "audius:noart"), tracks.map { it.key })
        val first = tracks.first()
        assertEquals("https://api.audius.co/v1/tracks/95wro/stream?app_name=Kiku", first.streamUrl)
        assertEquals("Chill Beats", first.artist)
        assertEquals(71_000L, first.durationMs)
        assertEquals("https://a.example/480.jpg", first.artUrl)
        assertNull(tracks[1].artUrl) // no http pics, ever
        assertFalse(first.live)
    }

    @Test
    fun openverseSongsCarryTheirLicenceAndSource() {
        val json = """{"results":[
            {"id":"94594ba3-4ba4-4751-af12-6b211ef9b0fe","title":"Keep me Alive","creator":"JekK","url":"https://prod-1.storage.jamendo.com/?trackid=1968662&format=mp32",
             "license":"by-nc-nd","license_version":"3.0","source":"jamendo","duration":164000,"thumbnail":"https://api.openverse.org/v1/audio/x/thumb/",
             "audio_set":{"title":"On The Moon"}},
            {"id":"2","title":"Over http","creator":"A","url":"http://example.com/a.mp3","license":"by","license_version":"4.0","source":"ccmixter"},
            {"id":"3","title":"Commons","creator":null,"url":"https://upload.wikimedia.org/a.ogg","license":"cc0","source":"wikimedia_audio","duration":null}
        ]}"""
        val tracks = parseOpenverse(json)
        assertEquals(2, tracks.size)
        val jamendo = tracks[0]
        assertEquals("Jamendo", jamendo.source)
        assertEquals("CC BY-NC-ND 3.0", jamendo.license)
        assertEquals("On The Moon", jamendo.album)
        assertEquals(164_000L, jamendo.durationMs)
        val commons = tracks[1]
        assertEquals("Wikimedia Commons", commons.source)
        assertEquals("CC0", commons.license)
        assertEquals(UNKNOWN_ARTIST, commons.artist)
        assertEquals(0L, commons.durationMs)
    }

    @Test
    fun licencesAreNamedTheWayTheyNameThemselves() {
        assertEquals("CC BY 4.0", licenseName("by", "4.0"))
        assertEquals("CC BY-SA 3.0", licenseName("BY-SA", "3.0"))
        assertEquals("Public domain", licenseName("pdm", null))
        assertNull(licenseName(null, "1.0"))
    }

    @Test
    fun onlyWorkingEncryptedPlainStreamsBecomeStations() {
        val ok = "\"stationuuid\":\"42dde628-0601-11e8-ae97-52543be04c81\",\"lastcheckok\":1,\"hls\":0"
        val json = """[
            {$ok,"name":"Jazz Radio","url_resolved":"https://jazzradio.example/high.aac","codec":"AAC+","bitrate":64,"tags":"jazz,smooth jazz,lounge","country":"France","favicon":"https://jazzradio.example/icon.png"},
            {"stationuuid":"42dde628-0601-11e8-ae97-52543be04c82","lastcheckok":1,"hls":1,"name":"Segmented","url_resolved":"https://a.example/live.m3u8"},
            {"stationuuid":"42dde628-0601-11e8-ae97-52543be04c83","lastcheckok":1,"hls":0,"name":"Plain http","url_resolved":"http://a.example/stream"},
            {"stationuuid":"42dde628-0601-11e8-ae97-52543be04c84","lastcheckok":0,"hls":0,"name":"Broken","url_resolved":"https://a.example/stream"},
            {"stationuuid":"not-a-uuid","lastcheckok":1,"hls":0,"name":"Odd","url_resolved":"https://a.example/stream"},
            {$ok,"name":"Bare","url_resolved":"https://bare.example/s","codec":"UNKNOWN","bitrate":0,"tags":"","favicon":"http://bare.example/i.png"}
        ]"""
        val stations = parseStations(json)
        assertEquals(listOf("Jazz Radio", "Bare"), stations.map { it.title })
        val jazz = stations[0]
        assertTrue(jazz.live)
        assertEquals(0L, jazz.durationMs)
        assertEquals("Jazz, Smooth jazz", jazz.artist)
        assertEquals("France  ·  AAC+ 64 kbps", jazz.details)
        assertEquals("Live radio", stations[1].artist)
        assertEquals("", stations[1].details)
        assertNull(stations[1].artUrl)
    }

    @Test
    fun freeSongsRankByMatchUnlessShowingWhatsPopular() {
        fun track(title: String) = FreeTrack("k:$title", title, "The Weeknd", "", 1, "https://x", null, "Audius")
        val tracks = listOf(track("Blinding Lights (Slowed)"), track("Blinding Lights"))
        assertEquals("Blinding Lights", rankFree(tracks, "blinding lights").first().title)
        assertEquals(tracks, rankFree(tracks, ""))
    }

    @Test
    fun aStreamedSongNeverSharesAnIdWithTheLibrary() {
        val track = FreeTrack("audius:95wro", "T", "A", "", 1, "https://x", null, "Audius")
        assertTrue(FreeMusic.idOf(track) < 0)
        assertEquals(FreeMusic.idOf(track), FreeMusic.idOf(track.copy(title = "Renamed")))
        assertEquals(FreeMusic.idOf(track), FreeMusic.asSongs(listOf(track)).single().id)
        assertEquals(track, FreeMusic.songOf(FreeMusic.idOf(track))?.online)
    }

    @Test
    fun filesNothingCanOpenAreLeftOutOfTheLibrary() {
        assertFalse(canPlay("/storage/emulated/0/Music/Old/Track.WMA"))
        assertFalse(canPlay("/sdcard/Music/a.aiff"))
        assertFalse(canPlay("/sdcard/Music/a.ape"))
        assertTrue(canPlay("/sdcard/Music/Song.flac"))
        assertTrue(canPlay("/sdcard/Music/Song.m4a")) // alac works now thx ffmpeg
        assertTrue(canPlay("/sdcard/Music/no ending"))
        assertTrue(canPlay("/sdcard/Music.wma/song.mp3")) // ext only
    }

    @Test
    fun aSongThatWontPlaySaysWhy() {
        assertEquals("Couldn't find “Song”. It may have been moved or deleted.", playProblem(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, "Song"))
        assertEquals("This phone couldn't decode “Song”.", playProblem(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, "Song"))
        assertEquals("Couldn't reach the internet to play this song.", playProblem(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, null))
        assertEquals("Couldn't play “Song”.", playProblem(PlaybackException.ERROR_CODE_UNSPECIFIED, "Song"))
    }
    @Test
    fun kikusColoursFollowTheCover() {
        assertTrue("a grey cover gives black, white and grey", Tint.gradientOf(Color(0xFF777777), listOf(Color(0xFF777777))) === Tint.Plain)
        val one = Tint.gradientOf(Color(0xFFC02020), listOf(Color(0xFFE03030)))
        assertTrue("a cover of one colour still gets a gradient", one.size == 2 && one[0] != one[1])
        val two = listOf(Color.Red, Color.Blue)
        assertEquals(two, Tint.gradientOf(Color.Red, two))
        for (dark in listOf(Color(0xFF0A1A60), Color(0xFF500808), Color(0xFF103010))) {
            assertTrue("$dark lightened to read and carry black words", Tint.readable(dark).luminance() >= 0.29f)
        }
        val blue = Tint.readable(Color(0xFF0A1A60))
        assertTrue("keeping its hue", blue.blue > blue.red && blue.blue > blue.green)
        assertEquals(Color.Red, listOf(Color.Red, Color.Blue).colorAt(0f))
        assertEquals(Color.Blue, listOf(Color.Red, Color.Blue).colorAt(1f))
    }

    @Test
    fun songsGroupUnderTheirArtistWithoutTheGuests() {
        assertEquals("Joji", primaryArtist("Joji feat. Clams Casino"))
        assertEquals("Joji", primaryArtist("Joji ft. Shlohmo & D33J"))
        assertEquals("Tyler, The Creator", primaryArtist("Tyler, The Creator"))
        assertEquals("AC/DC", primaryArtist("AC/DC"))
        assertEquals("Simon & Garfunkel", primaryArtist("Simon & Garfunkel"))
        val groups = artistGroups(listOf(song("a", artist = "Joji"), song("b", artist = "joji feat. Someone"), song("c", artist = UNKNOWN_ARTIST), song("d", artist = "Bazzi")))
        assertEquals("the guest gets a page of their own", listOf("Bazzi", "Joji", "Someone", UNKNOWN_ARTIST), groups.map { it.name })
        assertEquals("Joji's own song first, then the one with a guest", listOf("a", "b"), groups[1].songs.map { it.title })
    }

    @Test
    fun aSharedCreditSplitsIntoItsArtistsOnlyWhereTheLibraryKnowsThem() {
        val library = listOf(
            song("Grenade", artist = "Bruno Mars"),
            song("Nothin' on You", artist = "Bruno Mars & B.o.B"),
            song("EARFQUAKE", artist = "Tyler, The Creator"),
            song("See You Again", artist = "Tyler, The Creator & Kali Uchis"),
            song("telepatía", artist = "Kali Uchis"),
            song("The Cave", artist = "Mumford & Sons"),
        )
        val solo = soloNames(library)
        assertEquals(listOf("Bruno Mars", "B.o.B"), artistsOf("Bruno Mars & B.o.B", solo))
        assertEquals(listOf("Tyler, The Creator", "Kali Uchis"), artistsOf("Tyler, The Creator & Kali Uchis", solo))
        assertEquals(listOf("Mumford & Sons"), artistsOf("Mumford & Sons", solo))
        val bruno = artistGroups(library).first { it.name == "Bruno Mars" }
        assertEquals(listOf("Grenade"), bruno.own.map { it.title })
        assertEquals(listOf("Nothin' on You"), bruno.shared.map { it.title })
    }

    @Test
    fun suggestionsFitThePlaylistFirstAndThenFollowWhatsPlayedMost() {
        val playlist = listOf(song("Grenade", artist = "Bruno Mars", genre = "Pop"))
        val others = listOf(
            song("Talking to the Moon", artist = "Bruno Mars", genre = "Pop"),
            song("telepatía", artist = "Kali Uchis", genre = "Pop"),
            song("One", artist = "Metallica", genre = "Metal"),
            song("Nothin' on You", artist = "Bruno Mars & B.o.B", genre = "Pop"),
        )
        val plays = mapOf(others[3].path to 3, others[1].path to 30)
        assertEquals(listOf("Nothin' on You", "Talking to the Moon", "telepatía"), suggestions(playlist, playlist + others, plays, emptySet()).map { it.title })
        assertEquals("the artist played most leads", "Kali Uchis", byPopularity(artistGroups(others), plays, emptySet()).first().name)
    }

    private fun download(stage: Stage, got: Long = 0, total: Long = 8_000_000, note: String? = null) =
        Download(file("listener", "Music/The Weeknd - Blinding Lights.mp3")).apply {
            this.stage = stage
            received = got
            this.total = total
            this.note = note
        }

    @Test
    fun theDownloadsSheetSaysHowFarAlongItIs() {
        assertEquals("Nothing yet.", summarize(emptyList(), speed = 0).title)
        val halfway = summarize(listOf(download(Stage.Downloading, got = 4_000_000), download(Stage.Done)), speed = 0)
        assertEquals("Downloading 1 song", halfway.eyebrow)
        assertEquals("Almost there.", halfway.title)
        assertEquals("50%", halfway.big)
        assertEquals(0.5f, halfway.progress, 0f)
        assertTrue(halfway.moving)
        val finished = summarize(listOf(download(Stage.Done), download(Stage.Done), download(Stage.Failed)), speed = 0)
        assertEquals("2 songs in your library", finished.eyebrow)
        assertEquals("All done.", finished.title)
        assertEquals("all done = the whole logo", 1f, finished.progress, 0f)
        assertEquals("Didn't make it.", summarize(listOf(download(Stage.Failed)), speed = 0).title)
    }

    @Test
    fun eachDownloadSaysWhatItsDoing() {
        assertEquals("Number 3 in line at listener", downloadStatus(download(Stage.Queued, note = "Number 3 in line"), speed = 0))
        assertEquals("Asking listener…", downloadStatus(download(Stage.Connecting), speed = 0))
        val coming = downloadStatus(download(Stage.Downloading, got = 2_097_152, total = 4_194_304), speed = 1_048_576)
        assertEquals(megabytes(2_097_152, 4_194_304) + " · ${speedText(1_048_576)} · 2 s left", coming)
    }
}
