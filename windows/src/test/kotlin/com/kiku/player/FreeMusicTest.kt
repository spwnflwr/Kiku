package com.kiku.player

import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// free catalogs test
class FreeMusicTest {
    init {
        // sandbox folders, never the real ones
        val sandbox = File(System.getProperty("java.io.tmpdir"), "kiku-tests").apply { mkdirs() }
        System.setProperty("kiku.data", File(sandbox, "data").path)
        System.setProperty("kiku.music", File(sandbox, "music").apply { mkdirs() }.path)
        check(Folders.data.canonicalPath.startsWith(File(System.getProperty("java.io.tmpdir")).canonicalPath)) { "not sandboxed" }
    }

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
        assertEquals("https://api.audius.co/v1/tracks/95wro/stream?app_name=Kiku", tracks[0].streamUrl)
        assertEquals(71_000L, tracks[0].durationMs)
        assertNull(tracks[1].artUrl, "never a picture over plain http")
    }

    @Test
    fun openverseSongsCarryTheirLicenceAndSource() {
        val json = """{"results":[
            {"id":"9459","title":"Keep me Alive","creator":"JekK","url":"https://prod-1.storage.jamendo.com/?trackid=1968662&format=mp32",
             "license":"by-nc-nd","license_version":"3.0","source":"jamendo","duration":164000,"audio_set":{"title":"On The Moon"}},
            {"id":"2","title":"Over http","creator":"A","url":"http://example.com/a.mp3","license":"by","license_version":"4.0","source":"ccmixter"},
            {"id":"3","title":"Commons","creator":null,"url":"https://upload.wikimedia.org/a.ogg","license":"cc0","source":"wikimedia_audio","duration":null}
        ]}"""
        val tracks = parseOpenverse(json)
        assertEquals(listOf("Jamendo", "Wikimedia Commons"), tracks.map { it.source })
        assertEquals("CC BY-NC-ND 3.0", tracks[0].license)
        assertEquals("On The Moon", tracks[0].album)
        assertEquals("CC0", tracks[1].license)
        assertEquals(UNKNOWN_ARTIST, tracks[1].artist)
    }

    @Test
    fun onlyWorkingEncryptedPlainStreamsBecomeStations() {
        val ok = "\"stationuuid\":\"42dde628-0601-11e8-ae97-52543be04c81\",\"lastcheckok\":1,\"hls\":0"
        val json = """[
            {$ok,"name":"Jazz Radio","url_resolved":"https://jazzradio.example/high.aac","codec":"AAC+","bitrate":64,"tags":"jazz,smooth jazz,lounge","country":"France"},
            {"stationuuid":"42dde628-0601-11e8-ae97-52543be04c82","lastcheckok":1,"hls":1,"name":"Segmented","url_resolved":"https://a.example/live.m3u8"},
            {"stationuuid":"42dde628-0601-11e8-ae97-52543be04c83","lastcheckok":1,"hls":0,"name":"Plain http","url_resolved":"http://a.example/stream"},
            {"stationuuid":"42dde628-0601-11e8-ae97-52543be04c84","lastcheckok":0,"hls":0,"name":"Broken","url_resolved":"https://a.example/stream"}
        ]"""
        val stations = parseStations(json)
        assertEquals(listOf("Jazz Radio"), stations.map { it.title })
        assertTrue(stations[0].live)
        assertEquals("Jazz, Smooth jazz", stations[0].artist)
        assertEquals("France  ·  AAC+ 64 kbps", stations[0].details)
    }

    @Test
    fun freeSongsRankByMatchUnlessShowingWhatsPopular() {
        fun track(title: String) = FreeTrack("k:$title", title, "The Weeknd", "", 1, "https://x/$title", null, "Audius")
        val tracks = listOf(track("Blinding Lights (Slowed)"), track("Blinding Lights"))
        assertEquals("Blinding Lights", rankFree(tracks, "blinding lights").first().title)
        assertEquals(tracks, rankFree(tracks, ""))
    }

    @Test
    fun aStreamedSongIsFoundByItsAddressAndIsNeverKept() {
        val track = FreeTrack("audius:95wro", "T", "A", "", 1_000, "https://api.audius.co/v1/tracks/95wro/stream?app_name=Kiku", null, "Audius")
        val song = FreeMusic.asSongs(listOf(track)).single()
        assertEquals(track.streamUrl, song.path)
        assertEquals(song, FreeMusic.songOf(track.streamUrl))
        assertTrue(song.passing, "nothing to like or put in a playlist")
        assertFalse(song.lossless)
        assertNull(FreeMusic.songOf("C:\\Music\\song.mp3"))
    }

    @Test
    fun theTaskbarPlayerChoiceIsRemembered() {
        val saved = Store.file
        Store.file = File.createTempFile("kiku-store", ".json").apply { deleteOnExit() }
        try {
            Store.load()
            assertTrue(Store.taskbarPlayer, "on until someone turns it off")
            Store.taskbarPlayer = false
            Store.save()
            Store.load()
            assertFalse(Store.taskbarPlayer)
            assertEquals(TaskbarLook(), Store.taskbarLook, "the album's colours, until someone picks otherwise")
            Store.taskbarLook = TaskbarLook(strength = 0.25f, own = true, hues = listOf(0.1f, 0.4f), video = false, lyrics = false, sparks = false)
            Store.lyricsShown = false
            Store.save()
            Store.load()
            assertEquals(TaskbarLook(0.25f, true, listOf(0.1f, 0.4f), video = false, lyrics = false, sparks = false), Store.taskbarLook, "every switch kept")
            assertFalse(Store.lyricsShown, "lyrics hidden beside the player stay hidden")
        } finally {
            Store.file = saved
            Store.load()
        }
    }
}
