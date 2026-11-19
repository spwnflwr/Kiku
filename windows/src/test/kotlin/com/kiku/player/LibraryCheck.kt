package com.kiku.player

import org.junit.Test
import java.io.File

/**
 * Opens every audio file under KIKU_CHECK (folders separated by ';') with Kiku's own decoder, reads its start, jumps to
 * its middle and reads again, and prints the ones that fail and why. Reads only.
 */
class LibraryCheck {
    @Test
    fun everySongPlays() {
        val folders = System.getenv("KIKU_CHECK")?.split(';')?.filter { it.isNotBlank() } ?: return
        val files = folders.flatMap { File(it).walkTopDown().filter { f -> f.isFile && f.extension.lowercase() in AUDIO_EXTENSIONS }.toList() }
        val buffer = FloatArray(8192)
        var bad = 0
        for (file in files) {
            val why = runCatching {
                Decoder.open(file).use { decoder ->
                    var got = 0
                    repeat(40) { got += decoder.read(buffer).coerceAtLeast(0) }
                    check(got > 0) { "no sound at its start" }
                    if (decoder.durationMs > 4_000) {
                        decoder.seek(decoder.durationMs / 2)
                        var after = 0
                        repeat(40) { after += decoder.read(buffer).coerceAtLeast(0) }
                        check(after > 0) { "no sound after a jump to its middle" }
                    }
                }
            }.exceptionOrNull()
            if (why != null) {
                bad++
                println("CHECK FAIL ${file.name}: ${why::class.simpleName}: ${why.message}")
            }
        }
        println("CHECK DONE ${files.size} files, $bad failed")
    }

    /** A song started really plays, and lands in the play history. Needs KIKU_SHOTS_MUSIC, a folder of silent test songs. */
    @Test
    fun aSongPlaysAndIsRemembered() {
        val music = System.getenv("KIKU_SHOTS_MUSIC") ?: return
        val sandbox = File(System.getProperty("java.io.tmpdir"), "kiku-play-check").apply { deleteRecursively(); mkdirs() }
        System.setProperty("kiku.data", File(sandbox, "data").path)
        System.setProperty("kiku.documents", File(sandbox, "documents").path)
        System.setProperty("kiku.music", music)
        MusicLibrary.reload()
        val started = System.currentTimeMillis()
        while ((MusicLibrary.songs?.size ?: 0) < 3 && System.currentTimeMillis() - started < 30_000) Thread.sleep(100)
        val songs = MusicLibrary.songs.orEmpty().filter { it.durationMs > 60_000 }
        for (song in songs.take(2)) {
            Player.play(listOf(song), 0)
            Thread.sleep(1_500)
            println("PLAY ${song.title}: playing=${Player.isPlaying} at ${Player.positionMs} ms, problem=${Player.problem}, history first=${History.recent.firstOrNull()?.let { File(it).name }}")
            kotlin.test.assertTrue(Player.isPlaying && Player.positionMs > 500, "${song.title} plays")
            kotlin.test.assertEquals(song.path, History.recent.first())
        }
        Player.toggle()
    }
}
