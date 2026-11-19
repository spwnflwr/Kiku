package com.kiku.player

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.delay
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skiko.SkiaLayer
import org.junit.Test
import java.awt.Container
import java.io.File

/**
 * Opens Kiku's real main window for about fifteen seconds, starts two silent test songs from KIKU_SHOTS_MUSIC one after
 * the other, and saves what the window drew each time (its own frame, not the screen) to KIKU_PLAYCHECK. KIKU_MAIN_LIVE
 * is "unfixed" to leave out what main() makes first, or "fixed". Settings go to a folder of their own.
 */
class MainLive {
    @Test
    fun theColoursFollowTheSongInARealWindow() {
        val mode = System.getenv("KIKU_MAIN_LIVE") ?: return
        val music = System.getenv("KIKU_SHOTS_MUSIC") ?: return
        val out = System.getenv("KIKU_PLAYCHECK")?.let(::File) ?: return
        val sandbox = File(System.getProperty("java.io.tmpdir"), "kiku-main-live").apply { deleteRecursively(); mkdirs() }
        System.setProperty("kiku.data", File(sandbox, "data").path)
        System.setProperty("kiku.documents", File(sandbox, "documents").path)
        System.setProperty("kiku.music", music)
        Store.name = "Tester"
        Store.termsAccepted = true
        Store.volume = 0f // the songs may be real ones: nobody nearby hears them
        if (mode == "fixed") makeScreenState()
        MusicLibrary.reload()
        val started = System.currentTimeMillis()
        var last = -1
        while (System.currentTimeMillis() - started < 120_000) { // until the library stops growing
            Thread.sleep(1_500)
            val now = MusicLibrary.songs?.size ?: 0
            if (now > 3 && now == last) break
            last = now
        }
        val songs = MusicLibrary.songs.orEmpty()
        // The first song clicked, from Recently added: KIKU_MAIN_LIVE_SONG names it, or the newest.
        val newest = sortSongs(songs, SortOrder.Newest)
        val first = System.getenv("KIKU_MAIN_LIVE_SONG")?.let { t -> newest.firstOrNull { it.title == t } } ?: newest.first()
        fun layerIn(container: Container): SkiaLayer? = container.components.firstNotNullOfOrNull { it as? SkiaLayer ?: (it as? Container)?.let(::layerIn) }
        application(exitProcessOnExit = false) {
            LaunchedEffect(Player.isPlaying) { Spectrum.run(Player.isPlaying) }
            LaunchedEffect(Player.current?.path) { Tint.follow(Player.current) }
            // The other two windows, in Kiku's own order: their first drawing comes before the main window's.
            TrayPanelWindow(onOpen = {}, onQuit = ::exitApplication)
            TaskbarPlayerWindow()
            Window(onCloseRequest = ::exitApplication, state = rememberWindowState(size = DpSize(1280.dp, 820.dp)), title = "Kiku check") {
                KikuApp()
                LaunchedEffect(Unit) {
                    delay(6_000) // past the splash
                    // What the screen's thread is doing over the next seconds, seen from outside it.
                    val edt = Thread.currentThread()
                    kotlin.concurrent.thread(isDaemon = true) {
                        val from = System.nanoTime()
                        var lastTop = ""
                        while (System.nanoTime() - from < 8_000_000_000L) {
                            val stack = edt.stackTrace
                            val ours = stack.firstOrNull { it.className.startsWith("com.kiku") }
                            val top = "${edt.state} ${stack.take(3).joinToString(" < ")} | kiku: $ours"
                            if (top != lastTop) println("EDT +${(System.nanoTime() - from) / 1_000_000} ms: $top")
                            lastTop = top
                            Thread.sleep(100)
                        }
                    }
                    Player.play(newest, newest.indexOf(first), from = "Recently added") // as a click on its card does
                    repeat(16) { // only the colour asked after, which costs nothing, then one picture at the end
                        delay(500)
                        println("MAINLIVE $mode ${first.title} +${(it + 1) * 500} ms: accent ${Tint.accent}")
                    }
                    val frame = layerIn(window)?.screenshot()
                    if (frame != null) {
                        File(out, "live-$mode-end.png").writeBytes(Image.makeFromBitmap(frame).encodeToData(EncodedImageFormat.PNG)!!.bytes)
                        println("MAINLIVE end frame ${frame.width}x${frame.height}")
                    }
                    Player.toggle()
                    exitApplication()
                }
            }
        }
    }
}
