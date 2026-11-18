package com.kiku.player

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.window.application
import kotlinx.coroutines.delay
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Puts the real taskbar player on this PC's real taskbar for KIKU_TASKBAR_LIVE seconds, so where it sits, whether it
 * stays above the taskbar and how it moves with the beat can be checked from outside. It plays a silent test song from
 * KIKU_SHOTS_MUSIC with a colourful cover, while a made-up song is fed to the visuals in its place. Settings go to a
 * folder of its own.
 */
class TaskbarLive {
    @Test
    fun sitsOnTheRealTaskbar() {
        val seconds = System.getenv("KIKU_TASKBAR_LIVE")?.toLongOrNull() ?: return
        val music = System.getenv("KIKU_SHOTS_MUSIC") ?: return
        val sandbox = File(System.getProperty("java.io.tmpdir"), "kiku-taskbar-live").apply { deleteRecursively(); mkdirs() }
        System.setProperty("kiku.data", File(sandbox, "data").path)
        System.setProperty("kiku.documents", File(sandbox, "documents").path)
        System.setProperty("kiku.music", music)
        MusicLibrary.reload()
        val started = System.currentTimeMillis()
        while ((MusicLibrary.songs?.size ?: 0) < 3 && System.currentTimeMillis() - started < 30_000) Thread.sleep(100)
        Motion.choose(EffectsPreset.Best.effects)
        TaskbarUi.restyle(TaskbarLook(), save = false)
        val song = MusicLibrary.songs.orEmpty().first { it.title == "Levitating" } // the cover with the most colours
        Player.play(listOf(song), 0) // the test songs are silent
        val running = AtomicBoolean(true)
        val feeder = thread(isDaemon = true, name = "made-up song") {
            val made = MadeUpSong()
            val buffer = FloatArray(2048)
            while (running.get()) {
                made.next(buffer, 1024)
                Spectrum.feed(buffer, 1024, System.nanoTime())
                Thread.sleep(1024 * 1000L / OUTPUT_RATE)
            }
        }
        application(exitProcessOnExit = false) {
            LaunchedEffect(Unit) { Spectrum.run(true) }
            TaskbarPlayerWindow()
            LaunchedEffect(Unit) {
                delay(seconds * 1000)
                exitApplication()
            }
        }
        running.set(false)
        feeder.join(1_000)
    }
}
