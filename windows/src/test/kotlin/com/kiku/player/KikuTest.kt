package com.kiku.player

import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KikuTest {
    init {
        // Never the person's own folders or settings.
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
    fun lengthsAndFileNamesReadNaturally() {
        assertEquals("7 min", totalLength(listOf(song("a", ms = 180_000), song("b", ms = 240_000))))
        assertEquals("1 hr 14 min", totalLength(listOf(song("a", ms = 61 * 60_000L), song("b", ms = 13 * 60_000L))))
        assertEquals("The Weeknd" to "Blinding Lights", nameFromFile("03 - The Weeknd - Blinding Lights"))
        assertEquals(null to "Levitating", nameFromFile("07. Levitating"))
        assertEquals("", cleanGenre("(17)"))
        assertEquals("", cleanGenre("Unknown"))
        assertEquals("Synthwave", cleanGenre(" Synthwave "))
        assertEquals("Hip Hop", cleanGenre("hip hop"))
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
        Store.playlists = listOf(Playlist("p1", "Road Trip", listOf("C:\\Music\\a.mp3")))
        Store.save()
        Store.name = ""
        Store.playlists = emptyList()
        Store.load()
        assertEquals("Tester", Store.name)
        assertTrue(Store.termsAccepted)
        assertEquals(SortOrder.Genre, Store.sort)
        assertEquals(listOf(1f, 2f, 3f, 4f, 5f), Store.eq)
        assertEquals(listOf("D:\\Songs"), Store.folders)
        assertEquals(listOf(Playlist("p1", "Road Trip", listOf("C:\\Music\\a.mp3"))), Store.playlists)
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
}
