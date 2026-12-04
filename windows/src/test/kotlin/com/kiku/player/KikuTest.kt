package com.kiku.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.KeyEvent
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class KikuTest {
    init {
        // sandbox folders, never the real ones
        val sandbox = File(System.getProperty("java.io.tmpdir"), "kiku-tests").apply { mkdirs() }
        System.setProperty("kiku.data", File(sandbox, "data").path)
        System.setProperty("kiku.music", File(sandbox, "music").apply { mkdirs() }.path)
        System.setProperty("kiku.documents", File(sandbox, "documents").path)
    }

    private fun sine(hz: Double, frames: Int, level: Float = 0.5f) = FloatArray(frames * 2) { i ->
        (sin(2 * PI * hz * (i / 2) / OUTPUT_RATE) * level).toFloat()
    }

    private fun peak(samples: FloatArray, from: Int = samples.size / 2) = (from until samples.size).maxOf { abs(samples[it]) }

    @Test
    fun aBandBoostsItsOwnFrequenciesAndLeavesOthersAlone() {
        val near = sine(910.0, 8_192)
        Band(910f, 12f).process(near, 8_192)
        assertTrue(peak(near) in 1.6f..2.2f, "+12 dB is about four times the level, halved by the 0.5 input: ${peak(near)}")
        val far = sine(14_000.0, 8_192)
        Band(60f, 12f).process(far, 8_192)
        assertTrue(abs(peak(far) - 0.5f) < 0.05f, "a bass boost barely touches 14 kHz: ${peak(far)}")
    }

    @Test
    fun theVisualsHearTheMusicBeforeKikusVolumeTurnsItDown() {
        Eq.usePreset(0)
        Eq.changeVolume(0.05f, remember = false)
        Eq.process(FloatArray(2_048), 1_024) // settle
        val block = sine(440.0, 1_024, level = 0.5f)
        var seen = 0f
        Eq.process(block, 1_024) { seen = peak(block, 0) }
        Eq.changeVolume(1f, remember = false)
        assertTrue(seen > 0.4f, "the bars get the music at full size: $seen")
        assertTrue(peak(block, 0) < 0.01f, "the speakers get it at 5%: ${peak(block, 0)}")
    }

    @Test
    fun theBoostNeverClipsAndQuietMusicPassesUntouched() {
        val loud = sine(440.0, 4_096, level = 0.9f)
        val limiter = Limiter()
        for (block in 0 until 4) limiter.process(loud, 4_096, boost = 3f)
        assertTrue(peak(loud, 0) <= 1f, "nothing goes past full scale")
        val quiet = sine(440.0, 1_024, level = 0.2f)
        val before = quiet.copyOf()
        Limiter().process(quiet, 1_024, boost = 1f)
        assertTrue(quiet.indices.all { abs(quiet[it] - before[it]) < 1e-6f }, "no boost, no change")
    }

    @Test
    fun theLoudnessBoostMakesALoudSongLouderWithoutClipping() {
        Eq.usePreset(0)
        Eq.changeVolume(1f, remember = false)
        Eq.process(FloatArray(2_048), 1_024) // settle
        fun loudBlock() = sine(440.0, 1_024, level = 0.3f).also { it[100] = 1f } // mastered loud as fuck
        fun rms(s: FloatArray) = sqrt(s.map { it * it }.average())
        try {
            Eq.changeBoost(200)
            val boosted = loudBlock().also { Eq.process(it, 1_024) }
            Eq.changeBoost(100)
            val plain = loudBlock().also { Eq.process(it, 1_024) }
            assertTrue(rms(boosted) >= 1.7 * rms(plain), "200% is clearly louder: ${rms(boosted)} against ${rms(plain)}")
            assertTrue(peak(boosted, 0) <= 1f, "and still never past full scale: ${peak(boosted, 0)}")
        } finally {
            Eq.changeBoost(100)
        }
        assertEquals(0.5f, softClip(0.5f), "anything below the knee is left alone")
        assertTrue(softClip(3f) < 1f && softClip(-3f) > -1f && softClip(2f) > softClip(1.5f), "louder stays louder, under full scale")
    }

    @Test
    fun theTaskbarPlayerSitsBesideTheClockOrNowhere() {
        // this pc's taskbar
        val bar = Area(0, 1002, 1680, 1050)
        val screen = Area(0, 0, 1680, 1050)
        assertEquals(java.awt.Point(995, 1006), taskbarSpot(bar, Area(1303, 1002, 1680, 1050), screen, 300, 40, 8))
        assertEquals(1680 - 48 * 6 - 8 - 300, taskbarSpot(bar, null, screen, 300, 40, 8)?.x, "no tray found: a guess at its width")
        assertEquals(1680 - 48 * 6 - 8 - 300, taskbarSpot(bar, Area(0, 1002, 1680, 1050), screen, 300, 40, 8)?.x, "a tray as wide as the taskbar is ignored")
        assertEquals(null, taskbarSpot(Area(0, 0, 48, 1050), null, screen, 300, 40, 8), "a taskbar down the side")
        assertEquals(null, taskbarSpot(Area(0, 1048, 1680, 1096), Area(1303, 1048, 1680, 1096), screen, 300, 40, 8), "a taskbar hidden away")
        assertEquals(null, taskbarSpot(Area(0, 720, 1024, 768), Area(700, 720, 1024, 768), Area(0, 0, 1024, 768), 300, 40, 8), "no room beside the clock")
        assertEquals(1006, taskbarSpot(bar, null, screen, 300, 40, 8)?.y, "centred in the taskbar's height")
        val tray = Area(1303, 1002, 1680, 1050)
        assertEquals(995 - 600, taskbarSpot(bar, tray, screen, 300, 40, 8, shift = 600)?.x, "dragged out of the way, left of the middle too")
        assertEquals(8, taskbarSpot(bar, tray, screen, 300, 40, 8, shift = 5_000)?.x, "but never off the taskbar's left end")
        assertEquals(995, taskbarHome(bar, tray, 300, 8))
        // 0xFFFFFFFF broke everything
        assertEquals(-1L, com.sun.jna.Pointer.nativeValue(HWND_TOPMOST.pointer), "Windows' HWND_TOPMOST is -1 in all 64 bits")
    }

    @Test
    fun thePlayersChipsCombineButNeverAllGoOff() {
        assertEquals(PlayerView.Both, PlayerView.Video.tap(PlayerView.Album), "album over the video")
        assertEquals(PlayerView.VisualVideo, PlayerView.Both.tap(PlayerView.Visual), "the visualizer takes the album's place, the video stays")
        assertEquals(PlayerView.Visual, PlayerView.VisualVideo.tap(PlayerView.Video), "video off, the visualizer stays")
        assertEquals(PlayerView.Video, PlayerView.Video.tap(PlayerView.Video), "the last one on stays on")
        assertEquals(PlayerView.Album, PlayerView.Album.tap(PlayerView.Album), "plain songs always show something")
        assertEquals(PlayerView.Visual, PlayerView.Album.tap(PlayerView.Visual), "and just swap album and visual")
    }

    @Test
    fun genreTagsMeetUnderOneName() {
        assertEquals("Hip-Hop", cleanGenre("Hip-Hop/Rap"))
        assertEquals("Hip-Hop", cleanGenre("rap"))
        assertEquals("Hip-Hop", cleanGenre("Hip Hop"))
        assertEquals("R&B", cleanGenre("R&B/Soul"))
        assertEquals("Trap", cleanGenre("trap; Hip-Hop"), "the first of several")
        assertEquals("Singer-Songwriter", cleanGenre("Singer/Songwriter"), "not cut at its slash")
        assertEquals("", cleanGenre("(17)"), "an old numeric ID3 code")
        assertEquals("", cleanGenre("Unknown"))
        assertEquals("Indie Pop", cleanGenre("indie pop"))
    }

    @Test
    fun theVisualizerAlwaysHasTwoColoursToLightItsStage() {
        val red = Color(0xFFE02020)
        val second = stageColors(null, red)[1]
        assertTrue(second.green > second.blue && second.red > 0.7f, "a cover of one colour gets its neighbour round the wheel: orange from red")
        val grey = stageColors(null, Color(0xFF808080))
        assertTrue(abs(grey[1].red - grey[1].blue) < 0.02f && grey[1].red > grey[0].red, "a grey cover gets a lighter grey, not a colour it doesn't have")
        val turned = Color(0xFF3060E0).turned(0f)
        assertTrue(turned.blue > turned.red && turned.blue > turned.green, "turning by nothing keeps the hue")
    }

    @Test
    fun theTaskbarPlayerTakesTheAlbumsColoursOrYours() {
        val base = Color(0xFF313131)
        val album = listOf(Color.Red, Color.Blue, Color.Green)
        assertTrue(pillColors(TaskbarLook(strength = 0f), album, base).all { it == base }, "none: just the taskbar's grey")
        val full = pillColors(TaskbarLook(strength = 1f), album, base)
        assertTrue(full.first() == Color.Red && full.last() == Color.Green, "from the song's first colour to its last")
        assertTrue(full.subList(2, 4).all { it.blue > it.red && it.blue > it.green }, "through the one in the middle")
        val own = pillColors(TaskbarLook(1f, own = true, hues = listOf(0.1f, 0.4f)), album, base)
        assertTrue(own.first() == hueColor(0.1f) && own.last() == hueColor(0.4f), "or the person's own two")
        assertEquals(hueColor(0f), hueColor(1f), "the wheel comes round to red again")
    }

    @Test
    fun kikusColoursFollowTheCover() {
        assertSame(Tint.Plain, Tint.gradientOf(Color(0xFF777777), listOf(Color(0xFF777777))), "a grey cover gives black, white and grey")
        val one = Tint.gradientOf(Color(0xFFC02020), listOf(Color(0xFFE03030)))
        assertTrue(one.size == 2 && one[0] != one[1], "a cover of one colour still gets a gradient")
        val two = listOf(Color.Red, Color.Blue)
        assertEquals(two, Tint.gradientOf(Color.Red, two), "a colourful cover keeps its own colours")
        for (dark in listOf(Color(0xFF0A1A60), Color(0xFF500808), Color(0xFF103010))) {
            val accent = Tint.readable(dark)
            assertTrue(accent.luminance() >= 0.29f, "$dark is lightened enough to read on the dark pages and carry black words")
        }
        val blue = Tint.readable(Color(0xFF0A1A60))
        assertTrue(blue.blue > blue.red && blue.blue > blue.green, "keeping its hue")
        assertEquals(Color.Red, listOf(Color.Red, Color.Blue).colorAt(0f))
        assertEquals(Color.Blue, listOf(Color.Red, Color.Blue).colorAt(1f))
    }

    @Test
    fun aSongsMeaningComesFromItsTitleAndLyrics() {
        assertEquals(Mood.Love, moodOf("Love Story", ""), "a title word counts triple, enough on its own")
        assertEquals(Mood.Sad, moodOf("Untitled", "I cry alone\nthese tears won't stop\nso lonely"))
        assertEquals(Mood.Love, moodOf("Mahal Kita", ""), "tagalog counts too")
        assertEquals(Mood.Rain, moodOf("Purple Rain", "purple rain, purple rain"))
        assertEquals(Mood.Music, moodOf("Blinding Lights", "one stray night"), "one passing word isn't a meaning")
    }

    @Test
    fun downloadSpeedsAndTimesReadNaturally() {
        assertEquals("512 KB/s", speedText(512 * 1024))
        assertEquals("1 KB/s", speedText(10))
        assertEquals("42 s left", timeLeft(42))
        assertEquals("3 min left", timeLeft(150))
        assertEquals("over an hour left", timeLeft(4_000))
    }

    private fun download(stage: Stage, got: Long = 0, total: Long = 8_000_000, note: String? = null) =
        Download(shared("Music\\The Weeknd - Blinding Lights.mp3", "listener")).apply {
            this.stage = stage
            received = got
            this.total = total
            this.note = note
        }

    @Test
    fun theDownloadsPanelSaysHowFarAlongItIs() {
        val nothing = summarize(emptyList(), speed = 0)
        assertEquals("Nothing yet.", nothing.title)
        assertEquals(0f, nothing.progress)

        val halfway = summarize(listOf(download(Stage.Downloading, got = 4_000_000), download(Stage.Done)), speed = 0)
        assertEquals("Downloading 1 song", halfway.eyebrow)
        assertEquals("Almost there.", halfway.title)
        assertEquals("50%", halfway.big)
        assertEquals(0.5f, halfway.progress)
        assertTrue(halfway.moving)
        assertEquals(megabytes(4_000_000, 8_000_000), halfway.note, "no speed yet, so none shown")

        val finished = summarize(listOf(download(Stage.Done), download(Stage.Done), download(Stage.Failed)), speed = 0)
        assertEquals("2 songs in your library", finished.eyebrow)
        assertEquals("All done.", finished.title)
        assertEquals("2", finished.big)
        assertEquals(1f, finished.progress, "all done = the whole logo")
        assertFalse(finished.moving)

        assertEquals("Didn't make it.", summarize(listOf(download(Stage.Failed)), speed = 0).title)
    }

    @Test
    fun eachDownloadSaysWhatItsDoing() {
        assertEquals("Number 3 in line at listener", downloadStatus(download(Stage.Queued, note = "Number 3 in line"), speed = 0))
        assertEquals("Asking listener…", downloadStatus(download(Stage.Connecting), speed = 0))
        assertEquals("The uploader is offline.", downloadStatus(download(Stage.Failed, note = "The uploader is offline."), speed = 0))
        val coming = downloadStatus(download(Stage.Downloading, got = 2_097_152, total = 4_194_304), speed = 1_048_576)
        assertEquals(megabytes(2_097_152, 4_194_304) + " · ${speedText(1_048_576)} · 2 s left", coming)
    }

    @Test
    fun thePlayOrderKeepsTheListOrShufflesWithTheChosenSongFirst() {
        assertEquals((0 until 5).toList(), Player.arrange(5, 2, shuffled = false))
        val shuffled = Player.arrange(20, 7, shuffled = true)
        assertEquals(7, shuffled.first())
        assertEquals((0 until 20).toSet(), shuffled.toSet())
    }

    private fun song(title: String, artist: String = "A", album: String = "", added: Long = 0, genre: String = "", ms: Long = 0) =
        Song("C:\\Music\\$title.mp3", title, artist, album, ms, genre, added)

    @Test
    fun sortsLikeThePhonesDo() {
        val songs = listOf(song("banana", added = 2), song("Apple", artist = UNKNOWN_ARTIST, added = 3), song("Éclair", artist = "Zed", added = 1))
        assertEquals(listOf("Apple", "banana", "Éclair"), sortSongs(songs, SortOrder.TitleAz).map { it.title })
        assertEquals(listOf("banana", "Éclair", "Apple"), sortSongs(songs, SortOrder.Artist).map { it.title })
        assertEquals(listOf("Apple", "banana", "Éclair"), sortSongs(songs, SortOrder.Newest).map { it.title })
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
            song("Step", artist = "1nonly feat. Ciscaux"),
            song("Slow Dancing", artist = "Joji (feat. Clams Casino)"),
        )
        val solo = soloNames(library)
        assertEquals(listOf("Bruno Mars", "B.o.B"), artistsOf("Bruno Mars & B.o.B", solo))
        assertEquals(listOf("Tyler, The Creator", "Kali Uchis"), artistsOf("Tyler, The Creator & Kali Uchis", solo))
        assertEquals(listOf("Tyler, The Creator"), artistsOf("Tyler, The Creator", solo))
        assertEquals(listOf("Mumford & Sons"), artistsOf("Mumford & Sons", solo), "a band's name isn't two artists")
        assertEquals(listOf("1nonly", "Ciscaux"), artistsOf("1nonly feat. Ciscaux", solo))
        assertEquals(listOf("Joji", "Clams Casino"), artistsOf("Joji (feat. Clams Casino)", solo))
        val artists = artistGroups(library)
        val bruno = artists.first { it.name == "Bruno Mars" }
        assertEquals(listOf("Grenade"), bruno.own.map { it.title }, "their own songs first")
        assertEquals(listOf("Nothin' on You"), bruno.shared.map { it.title }, "then the ones with others")
        assertEquals(listOf("Nothin' on You"), artists.first { it.name == "B.o.B" }.songs.map { it.title }, "a guest has a page too")
        assertTrue(artists.none { it.name.contains("&") && it.name != "Mumford & Sons" }, "no made-up pair of artists")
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
        val picked = suggestions(playlist, playlist + others, plays, liked = emptySet())
        // suggestion order
        assertEquals(listOf("Nothin' on You", "Talking to the Moon", "telepatía"), picked.map { it.title })
        val unrelated = song("Enter Sandman", artist = "Metallica", genre = "Metal")
        assertEquals(listOf("Enter Sandman"), suggestions(playlist, playlist + listOf(others[2], unrelated), mapOf(unrelated.path to 1), emptySet()).map { it.title }, "nothing fits: what's been played, still")
        assertEquals(listOf("telepatía", "Nothin' on You"), suggestions(emptyList(), others, plays, emptySet(), limit = 2).map { it.title }, "an empty playlist starts from what's played most")
    }

    @Test
    fun lengthsAndFileNamesReadNaturally() {
        assertEquals("7 min", totalLength(listOf(song("a", ms = 180_000), song("b", ms = 240_000))))
        assertEquals("1 hr 14 min", totalLength(listOf(song("a", ms = 61 * 60_000L), song("b", ms = 13 * 60_000L))))
        assertEquals("The Weeknd" to "Blinding Lights", nameFromFile("03 - The Weeknd - Blinding Lights"))
        assertEquals(null to "Levitating", nameFromFile("07. Levitating"))
        assertEquals("", cleanGenre("(17)"))
        assertEquals("", cleanGenre("Unknown"))
        assertEquals("Synthwave", cleanGenre(" Synthwave "))
        assertEquals("Hip-Hop", cleanGenre("hip hop"))
        assertEquals("R&B", cleanGenre("R&B"))
    }

    @Test
    fun settingsAndPlaylistsSurviveARestart() {
        Store.file = File.createTempFile("kiku", ".json").apply { deleteOnExit() }
        Store.name = "Tester"
        Store.termsAccepted = true
        Store.sort = SortOrder.Genre
        Store.eq = listOf(1f, 2f, 3f, 4f, 5f)
        Store.folders = listOf("D:\\Songs")
        Store.playlists = listOf(Playlist("p1", "Road Trip", listOf("C:\\Music\\a.mp3"), "Songs for the drive", "cover.jpg"))
        Store.toldAboutTray = true
        Store.downloadFolder = "D:\\Downloads\\Songs"
        Store.ownHue = 0.3f
        Store.taskbarShift = 240
        Store.visualStyle = "Stars"
        Store.plays = mapOf("C:\\Music\\a.mp3" to 4)
        Store.videos = mapOf("C:\\Music\\a.mp3" to "D:\\Videos\\a.mp4")
        Store.playerView = "Visual"
        Store.videoView = "Both"
        Store.save()
        Store.plays = emptyMap()
        Store.videos = emptyMap()
        Store.playerView = ""
        Store.videoView = ""
        Store.downloadFolder = ""
        Store.ownHue = null
        Store.taskbarShift = 0
        Store.visualStyle = ""
        Store.name = ""
        Store.playlists = emptyList()
        Store.toldAboutTray = false
        Store.load()
        assertEquals("Tester", Store.name)
        assertTrue(Store.termsAccepted)
        assertEquals(SortOrder.Genre, Store.sort)
        assertEquals(listOf(1f, 2f, 3f, 4f, 5f), Store.eq)
        assertEquals(listOf("D:\\Songs"), Store.folders)
        assertEquals(listOf(Playlist("p1", "Road Trip", listOf("C:\\Music\\a.mp3"), "Songs for the drive", "cover.jpg")), Store.playlists)
        assertTrue(Store.toldAboutTray)
        assertEquals("D:\\Downloads\\Songs", Store.downloadFolder)
        assertEquals(0.3f, Store.ownHue)
        assertEquals(240, Store.taskbarShift)
        assertEquals("Stars", Store.visualStyle)
        assertEquals(mapOf("C:\\Music\\a.mp3" to 4), Store.plays)
        assertEquals(mapOf("C:\\Music\\a.mp3" to "D:\\Videos\\a.mp4"), Store.videos, "a song keeps its music video")
        assertEquals("Visual" to "Both", Store.playerView to Store.videoView, "the player's view, plain songs and video songs apart")
        Store.ownHue = null
        Store.save()
        Store.load()
        assertEquals(null, Store.ownHue, "no colour of one's own: the music's")
    }

    @Test
    fun everyObjectHoldingScreenStateIsMadeBeforeAnyWindow() {
        val sources = File("src/main/kotlin/com/kiku/player").takeIf { it.isDirectory } ?: File("windows/src/main/kotlin/com/kiku/player")
        val main = File(sources, "Main.kt").readText().replace("\r\n", "\n")
        val startup = main.substringAfter("fun main()").substringBefore("application {") + main.substringAfter("fun makeScreenState()").substringBefore("\n}")
        fun bodyAt(text: String, open: Int): String {
            var depth = 0
            for (i in open until text.length) when (text[i]) {
                '{' -> depth++
                '}' -> if (--depth == 0) return text.substring(open, i)
            }
            return text.substring(open)
        }
        val holders = sources.listFiles { f -> f.extension == "kt" }!!.flatMap { file ->
            val text = file.readText()
            Regex("""^(?:internal |private )?object (\w+)[^\n{]*\{""", RegexOption.MULTILINE).findAll(text)
                .filter { Regex("""mutable\w*StateOf|mutableStateListOf|mutableStateMapOf""").containsMatchIn(bodyAt(text, it.range.last)) }
                .map { it.groupValues[1] }.toList()
        }
        assertTrue(holders.size >= 10, "found the objects: $holders")
        val missing = holders.filterNot { Regex("""\b$it\.""").containsMatchIn(startup) }
        assertTrue(missing.isEmpty(), "made only when first used, their state can turn up in the middle of drawing a screen: $missing")
    }

    @Test
    fun aSettingsFileThatCantBeReadIsNotTakenForAnEmptyOne() {
        Store.file = File.createTempFile("kiku", ".json").apply {
            deleteOnExit()
            writeText("{ not json")
        }
        Store.load()
        assertFalse(Store.readable, "a broken file mustn't let Kiku clear out playlist pictures")
        Store.file = File(Store.file.parentFile, "kiku-missing-${System.nanoTime()}.json")
        Store.load()
        assertTrue(Store.readable, "no file at all is a fresh start")
    }

    @Test
    fun textSavedWithTheWrongEncodingReadsRight() {
        assertEquals("CAN’T SEE", fixMojibake("CANâ€™T SEE"))
        assertEquals("Beyoncé", fixMojibake("Beyoncé"))
        assertEquals("中村", fixMojibake("中村"))
    }

    @Test
    fun likingMakesOneListThatStaysFirstAndTogglesTheSong() {
        Store.file = File.createTempFile("kiku", ".json").apply { deleteOnExit() }
        val other = UserLibrary.create("Mine")
        val liked = song("Loved")
        UserLibrary.toggleLiked(liked)
        assertTrue(UserLibrary.isLiked(liked))
        assertEquals(LIKED_ID, UserLibrary.playlists.first().id)
        UserLibrary.toggleLiked(liked)
        assertFalse(UserLibrary.isLiked(liked))
        assertEquals(1, UserLibrary.playlists.count { it.id == LIKED_ID })
        UserLibrary.delete(other.id)
        UserLibrary.delete(LIKED_ID)
    }

    @Test
    fun aDraggedSongLandsWhereItsDroppedAndStaysThere() {
        Store.file = File.createTempFile("kiku", ".json").apply { deleteOnExit() }
        val list = UserLibrary.create("Order", listOf("a", "b", "c", "d"))
        fun order() = UserLibrary.playlists.first { it.id == list.id }.songPaths
        UserLibrary.move(list.id, "a", "c")
        assertEquals(listOf("b", "c", "a", "d"), order(), "down: takes c's spot, c moves up")
        UserLibrary.move(list.id, "d", "b")
        assertEquals(listOf("d", "b", "c", "a"), order(), "up: takes b's spot")
        UserLibrary.move(list.id, "gone", "b")
        UserLibrary.move(list.id, "a", "gone")
        assertEquals(listOf("d", "b", "c", "a"), order(), "songs that aren't in it change nothing")
        UserLibrary.saveOrder()
        Store.load()
        assertEquals(listOf("d", "b", "c", "a"), Store.playlists.first { it.id == list.id }.songPaths, "saved when dropped")
        UserLibrary.delete(list.id)
    }

    @Test
    fun aGreyCoverTintsWithItsAverageAndAColourfulOneWithItsColour() {
        val grey = java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_RGB).apply {
            for (x in 0 until 16) for (y in 0 until 16) setRGB(x, y, 0x808080)
        }
        val g = ArtStore.vibrantColor(grey)
        assertTrue(abs(g.red - g.blue) < 0.02f, "grey stays grey")
        val red = java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_RGB).apply {
            for (x in 0 until 16) for (y in 0 until 16) setRGB(x, y, if (x < 4) 0xE03030 else 0x202020)
        }
        val r = ArtStore.vibrantColor(red)
        assertTrue(r.red > 0.7f && r.green < 0.3f, "the red patch wins over the dark background: $r")
    }

    private fun picture(width: Int, height: Int, rgb: (Int, Int) -> Int) =
        java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_RGB).apply {
            for (x in 0 until width) for (y in 0 until height) setRGB(x, y, rgb(x, y))
        }

    @Test
    fun theVisualizerTakesTheCoversOwnColours() {
        val palette = ArtStore.paletteOf(picture(16, 16) { x, _ -> if (x < 10) 0xC02020 else 0x2040C0 }, Color.Gray)
        assertEquals(2, palette.size, "red and blue: $palette")
        assertTrue(palette[0].red > 0.6f && palette[0].blue < 0.4f, "the red covering most of it comes first: ${palette[0]}")
        assertTrue(palette[1].blue > 0.6f && palette[1].red < 0.4f, "then the blue: ${palette[1]}")
        assertEquals(listOf(Color.Gray), ArtStore.paletteOf(picture(16, 16) { _, _ -> 0x777777 }, Color.Gray), "a grey cover keeps its tint")
    }

    @Test
    fun aChosenPictureIsCopiedInSquareAndANonPictureIsRefused() {
        val wide = File.createTempFile("kiku-wide", ".png").apply { deleteOnExit() }
        javax.imageio.ImageIO.write(picture(2000, 1200) { x, _ -> if (x < 1000) 0xFF0000 else 0x0000FF }, "png", wide)
        val name = Covers.import(wide)!!
        val copied = javax.imageio.ImageIO.read(Covers.file(name)!!)
        assertEquals(600 to 600, copied.width to copied.height, "cut square from the middle and shrunk")
        Covers.delete(name)
        assertFalse(Covers.file(name)!!.exists())
        val text = File.createTempFile("kiku-notes", ".png").apply { writeText("not a picture"); deleteOnExit() }
        assertEquals(null, Covers.import(text))
        assertEquals(null, Covers.file("..\\..\\Windows\\win.ini"), "only Kiku's own plain names")
    }

    @Test
    fun aSharedPlaylistReadsAsAListOfItsSongs() {
        val playlist = Playlist("p", "Road Trip", emptyList(), "Songs for the drive")
        val text = shareText(playlist, listOf(song("Blinding Lights", "The Weeknd", ms = 200_000), song("Levitating", "Dua Lipa", ms = 203_000)))
        assertEquals("Road Trip\nSongs for the drive\n2 songs · 7 min\n\n1. Blinding Lights – The Weeknd\n2. Levitating – Dua Lipa", text.replace("\r\n", "\n"))
    }

    private fun shared(path: String, user: String) = SearchResult(user, path, 5_000_000, 320, 200, 44_100, 16, true, 1_000_000, 0)

    @Test
    fun theBestMatchComesFirstEvenWhenARemixIsSharedMore() {
        val remix = "Music\\The Weeknd - Blinding Lights (Chromatics Remix).mp3"
        val results = listOf(shared(remix, "a"), shared(remix, "b"), shared(remix, "c"), shared("Music\\The Weeknd - Blinding Lights.mp3", "d"))
        val songs = groupSongs(results)
        assertEquals("Blinding Lights (Chromatics Remix)", rankSongs(songs, "the weeknd blinding lights", ResultOrder.MostShared).first().title)
        assertEquals(
            listOf("Blinding Lights", "Blinding Lights (Chromatics Remix)"),
            rankSongs(songs, "the weeknd blinding lights", ResultOrder.BestMatch).map { it.title },
        )
        assertEquals("Blinding Lights (Chromatics Remix)", rankSongs(songs, "blinding lights remix", ResultOrder.BestMatch).first().title, "asked for")
    }

    // same key conversion
    private val fromWindows = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt").getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)

    // key events
    private fun space(source: java.awt.Component): List<KeyEvent> {
        val now = System.currentTimeMillis()
        return listOf(
            java.awt.event.KeyEvent(source, java.awt.event.KeyEvent.KEY_PRESSED, now, 0, java.awt.event.KeyEvent.VK_SPACE, ' '),
            java.awt.event.KeyEvent(source, java.awt.event.KeyEvent.KEY_TYPED, now, 0, java.awt.event.KeyEvent.VK_UNDEFINED, ' '),
            java.awt.event.KeyEvent(source, java.awt.event.KeyEvent.KEY_RELEASED, now, 0, java.awt.event.KeyEvent.VK_SPACE, ' '),
        ).map { KeyEvent(fromWindows.invoke(null, it)!!) }
    }

    @Test
    fun typingASpaceInATextBoxDoesNotPauseTheMusic() {
        val source = java.awt.Canvas()
        var text by mutableStateOf("")
        val focus = FocusRequester()
        val typing = ImageComposeScene(400, 100) {
            BasicTextField(text, { text = it }, Modifier.focusRequester(focus))
            LaunchedEffect(Unit) { focus.requestFocus() }
        }
        repeat(3) { typing.render(it * 16_000_000L) }
        val reachedShortcuts = space(source).count { !typing.sendKeyEvent(it) && shortcut(it) }
        typing.render(100_000_000L)
        assertEquals(" ", text, "the space was typed")
        assertEquals(0, reachedShortcuts, "and didn't play or pause")
        typing.close()

        val idle = ImageComposeScene(400, 100) { Box(Modifier.fillMaxSize()) }
        idle.render(0)
        assertEquals(1, space(source).count { !idle.sendKeyEvent(it) && shortcut(it) }, "with no text box, space still plays and pauses, once")
        idle.close()
    }

    @Test
    fun windowsOwnFolderPickerTakesItsSettings() {
        // picker options
        val windows = File(System.getenv("WINDIR") ?: "C:\\Windows")
        var failure: Throwable? = null
        kotlin.concurrent.thread {
            failure = runCatching {
                inComApartment {
                    FileOpenDialog.use { dialog ->
                        dialog.options = dialog.options or FileOpenDialog.FOS_PICKFOLDERS
                        assertTrue(dialog.options and FileOpenDialog.FOS_PICKFOLDERS != 0, "it picks folders")
                        dialog.folder = windows
                        assertEquals(windows.canonicalPath.lowercase(), dialog.folder?.canonicalPath?.lowercase(), "and opens where it's told")
                    }
                    // the file picker: types, windows' memory slot, start folder all taken (ok() throws otherwise)
                    FileOpenDialog.use { dialog ->
                        dialog.setUpFile("Choose a music video", PickKind.Video, windows)
                        assertTrue(dialog.options and FileOpenDialog.FOS_FILEMUSTEXIST != 0, "it picks files that are there")
                        assertEquals(windows.canonicalPath.lowercase(), dialog.folder?.canonicalPath?.lowercase(), "and starts by the video it already has")
                    }
                }
            }.exceptionOrNull()
        }.join()
        failure?.let { throw it }
    }

    @Test
    fun aBigCoverIsReadAtAboutTheSizeItsShown() {
        val big = File.createTempFile("kiku-big", ".png").apply { deleteOnExit() }
        javax.imageio.ImageIO.write(picture(3000, 3000) { x, y -> if ((x / 100 + y / 100) % 2 == 0) 0xE0E0E0 else 0x202020 }, "png", big)
        val art = kotlinx.coroutines.runBlocking { ArtStore.loadPicture(big, 120) }!!
        assertEquals(120, minOf(art.image.width, art.image.height))
        val grey = art.color.red
        assertTrue(grey in 0.35f..0.75f, "a checkerboard still averages to grey, so no stripes were skipped wholesale: $grey")
    }

    @Test
    fun erasingDeletesOnlyKikusOwnFiles() {
        val folder = java.nio.file.Files.createTempDirectory("kiku-erase").toFile()
        File(folder, "kiku.json").writeText("{}")
        File(folder, "covers").mkdirs()
        File(folder, "covers/a.jpg").writeText("picture")
        File(folder, "kiku.lock").writeText("")
        eraseKikuData(folder)
        assertEquals(listOf("kiku.lock"), folder.list()!!.toList(), "the lock stays until Kiku closes")
        folder.deleteRecursively()
    }

    @Test
    fun onlyOneKikuRunsAndOpeningItAgainBringsItBack() {
        assertTrue(OneKiku.claim())
        val asked = java.util.concurrent.CountDownLatch(1)
        val quit = java.util.concurrent.CountDownLatch(1)
        OneKiku.onAnotherLaunch({ asked.countDown() }, { quit.countDown() })
        assertFalse(OneKiku.claim(), "a second Kiku stops")
        assertTrue(asked.await(10, java.util.concurrent.TimeUnit.SECONDS), "and the first one is asked to show itself")
        check(Folders.data.canonicalPath.startsWith(File(System.getProperty("java.io.tmpdir")).canonicalPath)) { "not sandboxed" }
        File(Folders.data, "quit-request").writeText("installer")
        assertTrue(quit.await(10, java.util.concurrent.TimeUnit.SECONDS), "the installer can ask it to quit")
    }
}
