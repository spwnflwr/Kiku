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
import org.junit.Test
import java.io.File

// main window live test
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
        Store.volume = 0f // silent anyway, nobody hears shit
        if (mode == "fixed") makeScreenState()
        MusicLibrary.reload()
        val started = System.currentTimeMillis()
        var last = -1
        while (System.currentTimeMillis() - started < 120_000) { // wait for library
            Thread.sleep(1_500)
            val now = MusicLibrary.songs?.size ?: 0
            if (now > 3 && now == last) break
            last = now
        }
        val songs = MusicLibrary.songs.orEmpty()
        // first song
        val newest = sortSongs(songs, SortOrder.Newest)
        val first = System.getenv("KIKU_MAIN_LIVE_SONG")?.let { t -> newest.firstOrNull { it.title == t } } ?: newest.first()
        application(exitProcessOnExit = false) {
            LaunchedEffect(Player.isPlaying) { Spectrum.run(Player.isPlaying) }
            LaunchedEffect(Player.current?.path) { Tint.follow(Player.current) }
            // other windows first
            TrayPanelWindow(onOpen = {}, onQuit = ::exitApplication)
            TaskbarPlayerWindow()
            Window(onCloseRequest = ::exitApplication, state = rememberWindowState(size = DpSize(1280.dp, 820.dp)), title = "Kiku check") {
                KikuApp()
                LaunchedEffect(Unit) {
                    delay(6_000) // skip splash
                    // ui thread sampler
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
                    Player.play(newest, newest.indexOf(first), from = "Recently added") // like a card click
                    repeat(16) { // cheap check, one pic at the end. grabbing every frame faked a lag and wasted a whole day
                        delay(500)
                        println("MAINLIVE $mode ${first.title} +${(it + 1) * 500} ms: accent ${Tint.accent}")
                    }
                    val frame = window.skiaLayer()?.screenshot()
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
