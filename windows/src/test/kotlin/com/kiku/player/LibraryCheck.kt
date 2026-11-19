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

    /**
     * Songs deleted or added outside Kiku come and go by themselves, and the song playing lets go of its file so it can
     * be deleted. Needs KIKU_WATCH, a folder of silent test songs, copied to a scratch folder first, so nothing of the
     * person's is touched. Run it on its own: the folders are fixed by whichever test reads them first.
     */
    @Test
    fun changesOutsideKikuShowUpAndThePlayingSongLetsGo() {
        val source = System.getenv("KIKU_WATCH")?.let(::File) ?: return
        val sandbox = File(System.getProperty("java.io.tmpdir"), "kiku-watch-check").apply { deleteRecursively(); mkdirs() }
        val music = File(sandbox, "music").apply { mkdirs() }
        source.listFiles { f -> f.extension.lowercase() in AUDIO_EXTENSIONS }!!.forEach { it.copyTo(File(music, it.name)) }
        System.setProperty("kiku.data", File(sandbox, "data").path)
        System.setProperty("kiku.documents", File(sandbox, "documents").path)
        System.setProperty("kiku.music", music.path)
        fun waitFor(what: String, check: () -> Boolean) {
            val started = System.currentTimeMillis()
            while (!check() && System.currentTimeMillis() - started < 10_000) Thread.sleep(100)
            println("WATCH $what: ${check()} after ${System.currentTimeMillis() - started} ms")
            kotlin.test.assertTrue(check(), what)
        }
        MusicLibrary.reload()
        waitFor("the library loads") { (MusicLibrary.songs?.size ?: 0) >= 3 }
        val gone = MusicLibrary.songs!!.first()
        check(File(gone.path).delete())
        waitFor("a song deleted outside Kiku leaves the library") { MusicLibrary.songs!!.none { it.path == gone.path } }
        File(source, File(gone.path).name).copyTo(File(music, "Back again.mp3"))
        waitFor("a song added outside Kiku joins it") { MusicLibrary.songs!!.any { File(it.path).name == "Back again.mp3" } }
        val playing = MusicLibrary.songs!!.first()
        Player.play(listOf(playing), 0)
        Thread.sleep(800)
        Player.toggle() // paused, which still holds the file open
        kotlin.test.assertFalse(File(playing.path).delete(), "Windows won't delete a song that's open")
        Player.remove(playing)
        waitFor("once Kiku lets go of it, it can be deleted") { File(playing.path).delete() || !File(playing.path).exists() }
    }
}
