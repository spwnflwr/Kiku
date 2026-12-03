package com.kiku.player

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.delay
import org.junit.Test
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.io.File

// settings in a real window: the preview + the player bar still control the music. KIKU_PREVIEW_LIVE=<music folder>
class PreviewLive {
    private var underneath = 0

    @Test
    fun clickThePreviewsPause() {
        val music = System.getenv("KIKU_PREVIEW_LIVE") ?: return
        System.getenv("KIKU_PREVIEW_SCALE")?.let { System.setProperty("sun.java2d.uiScale", it) } // like a 125/150% screen
        val sandbox = File(System.getProperty("java.io.tmpdir"), "kiku-preview-live").apply { deleteRecursively(); mkdirs() }
        System.setProperty("kiku.data", File(sandbox, "data").path)
        System.setProperty("kiku.documents", File(sandbox, "documents").path)
        System.setProperty("kiku.music", music)
        Store.volume = 0f
        Store.name = "Tester"
        Store.termsAccepted = true
        makeScreenState()
        MusicLibrary.reload()
        val started = System.currentTimeMillis()
        while ((MusicLibrary.songs?.size ?: 0) < 4 && System.currentTimeMillis() - started < 30_000) Thread.sleep(100)
        Player.play(listOf(MusicLibrary.songs!!.first { it.title == "Blinding Lights" }), 0)
        Thread.sleep(500)
        application(exitProcessOnExit = false) {
            Window({ exitApplication() }, rememberWindowState(position = WindowPosition((-3000).dp, 0.dp), size = DpSize(1280.dp, 820.dp)), title = "preview check") {
                KikuApp() // the real thing: splash, home, player bar
                LaunchedEffect(Unit) {
                    delay(4_000) // splash
                    AppUi.showSettings = true
                    delay(1_000)
                    val layer = window.skiaLayer()!!
                    val canvas = layer.canvas
                    val left = (layer.width - 900) / 2
                    val top = 12 + (layer.height - 12 - 104 - 640) / 2 // panel sits above the player bar now (92 + 12)
                    fun click(x: Int, y: Int, what: String) {
                        val now = System.currentTimeMillis()
                        canvas.dispatchEvent(MouseEvent(canvas, MouseEvent.MOUSE_MOVED, now, 0, x, y, 0, false, MouseEvent.NOBUTTON))
                        canvas.dispatchEvent(MouseEvent(canvas, MouseEvent.MOUSE_PRESSED, now + 1, InputEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1))
                        canvas.dispatchEvent(MouseEvent(canvas, MouseEvent.MOUSE_RELEASED, now + 60, 0, x, y, 1, false, MouseEvent.BUTTON1))
                        canvas.dispatchEvent(MouseEvent(canvas, MouseEvent.MOUSE_CLICKED, now + 61, 0, x, y, 1, false, MouseEvent.BUTTON1))
                        println("PREVIEWLIVE clicked $what at $x,$y")
                    }
                    println("PREVIEWLIVE scale ${window.graphicsConfiguration.defaultTransform.scaleX} layer ${layer.width}x${layer.height}, playing=${Player.isPlaying}, taskbar=${TaskbarUi.enabled}")
                    click(left + 100, top + 191, "the Taskbar player tab")
                    delay(1_000)
                    click(left + 616, top + 100, "pause")
                    delay(800)
                    println("PREVIEWLIVE after pause click: playing=${Player.isPlaying}, clicks that fell thru to the page underneath=$underneath")
                    click(layer.width / 2, layer.height - 63, "the player bar's play/pause, settings still open")
                    delay(800)
                    println("PREVIEWLIVE after bar click: playing=${Player.isPlaying}, settings still open=${AppUi.showSettings}")
                    click(40, 40, "outside the panel")
                    delay(800)
                    println("PREVIEWLIVE after outside click: settings open=${AppUi.showSettings}")
                    if (Player.isPlaying) Player.toggle()
                    exitApplication()
                }
            }
        }
    }
}
