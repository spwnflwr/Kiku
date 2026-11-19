package com.kiku.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Test
import java.io.File

/**
 * Starts songs from Home with the pointer, the way a click does, while the main window, the taskbar player and the
 * app's own effects all draw at once as they do in Kiku, and fails on anything thrown as they draw. Needs KIKU_PLAYCHECK
 * (a folder for its pictures and scratch data) and KIKU_SHOTS_MUSIC (songs, only read). Run it on its own: the folders
 * are fixed by whichever test reads them first.
 */
class PlayCheck {
    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun startingASongKeepsEveryWindowDrawing() {
        val out = System.getenv("KIKU_PLAYCHECK")?.let(::File) ?: return
        val music = System.getenv("KIKU_SHOTS_MUSIC") ?: return
        val sandbox = File(out, "sandbox").apply { deleteRecursively(); mkdirs() }
        System.setProperty("kiku.data", File(sandbox, "data").path)
        System.setProperty("kiku.documents", File(sandbox, "documents").path)
        System.setProperty("kiku.music", music)
        // As main() does before any window.
        Spectrum.reset()
        Motion.calm
        History.recent
        Store.name = "Tester"
        Motion.preview(EffectsPreset.Best.effects) // the person's own
        Eq.changeVolume(0f, remember = false) // real songs: they play without a sound, so nobody nearby hears them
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
        println("PLAYCHECK library ${songs.size} songs")
        songs.shuffled(java.util.Random(7)).take(12).forEach(History::played)

        val app = ImageComposeScene(8, 8) {
            LaunchedEffect(Player.isPlaying) { Spectrum.run(Player.isPlaying) }
            LaunchedEffect(Player.current?.path) { Tint.follow(Player.current) }
        }
        val main = ImageComposeScene(1246, 803, Density(1f)) {
            MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = SheetBg)) {
                Surface(color = Bg, contentColor = Color.White) { MainScreen("Tester") {} }
            }
        }
        val taskbar = ImageComposeScene(340, 48, Density(1f)) { Box(Modifier.size(TaskbarPlayerSize)) { TaskbarPill(false) {} } }
        val start = System.nanoTime()
        var frames = 0
        fun run(ms: Long) {
            val until = System.nanoTime() + ms * 1_000_000
            while (System.nanoTime() < until) {
                val t = System.nanoTime() - start
                app.render(t)
                main.render(t)
                taskbar.render(t)
                frames++
            }
        }
        fun at(x: Float, y: Float) = Offset(x, y)
        run(2_000)
        File(out, "playcheck-before.png").writeBytes(main.render(System.nanoTime() - start).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        // The pointer over each tile of Jump back in in turn, clicking it, as someone trying songs does.
        val tiles = listOf(at(420f, 200f), at(740f, 200f), at(1060f, 200f), at(420f, 276f), at(740f, 276f), at(1060f, 276f))
        for ((i, tile) in tiles.withIndex()) {
            main.sendPointerEvent(PointerEventType.Move, tile)
            run(300)
            main.sendPointerEvent(PointerEventType.Press, tile)
            run(80)
            main.sendPointerEvent(PointerEventType.Release, tile)
            println("PLAYCHECK clicked tile $i: now ${Player.current?.title}, playing ${Player.isPlaying}")
            run(1_500)
        }
        // Down the page and back, which brings the shelves further down into view.
        repeat(6) {
            main.sendPointerEvent(PointerEventType.Scroll, at(700f, 500f), scrollDelta = Offset(0f, 3f))
            run(150)
        }
        repeat(6) {
            main.sendPointerEvent(PointerEventType.Scroll, at(700f, 500f), scrollDelta = Offset(0f, -3f))
            run(150)
        }
        // And a card on the Recently added shelf.
        main.sendPointerEvent(PointerEventType.Move, at(360f, 470f))
        run(300)
        main.sendPointerEvent(PointerEventType.Press, at(360f, 470f))
        run(80)
        main.sendPointerEvent(PointerEventType.Release, at(360f, 470f))
        println("PLAYCHECK clicked a card: now ${Player.current?.title}")
        run(2_500)
        File(out, "playcheck-last.png").writeBytes(main.render(System.nanoTime() - start).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        File(out, "playcheck-taskbar.png").writeBytes(taskbar.render(System.nanoTime() - start).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        println("PLAYCHECK drew $frames frames of each without a problem")
        if (Player.isPlaying) Player.toggle()
        app.close()
        main.close()
        taskbar.close()
    }
}
