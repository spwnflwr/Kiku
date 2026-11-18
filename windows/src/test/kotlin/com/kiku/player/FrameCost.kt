package com.kiku.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import java.lang.management.ManagementFactory
import javax.swing.SwingUtilities

/**
 * What playing costs the PC on each screen: Kiku's real screens in a real window, placed off every monitor, with a
 * silent test song playing, and the process's CPU time measured over [seconds] on each. Runs only when KIKU_COST gives
 * the seconds and KIKU_SHOTS_MUSIC a folder of test songs; KIKU_COST_LIGHTER=1 measures with lighter effects.
 */
class FrameCost {
    @Test
    fun measure() {
        val seconds = System.getenv("KIKU_COST")?.toLongOrNull() ?: return
        if (System.getenv("KIKU_COST_FPS") == "1") System.setProperty("skiko.fps.enabled", "true") // skiko prints the frame rate
        val music = System.getenv("KIKU_SHOTS_MUSIC") ?: return
        val sandbox = File(System.getProperty("java.io.tmpdir"), "kiku-frame-cost").apply { deleteRecursively(); mkdirs() }
        System.setProperty("kiku.data", File(sandbox, "data").path)
        System.setProperty("kiku.documents", File(sandbox, "documents").path)
        System.setProperty("kiku.music", music)
        Store.name = "Tester"
        Store.termsAccepted = true
        // KIKU_COST_PRESET picks the effects by name (Best, Balanced, Lightest); KIKU_COST_LIGHTER=1 is Lightest.
        val preset = System.getenv("KIKU_COST_PRESET")?.let { EffectsPreset.valueOf(it) } ?: if (System.getenv("KIKU_COST_LIGHTER") == "1") EffectsPreset.Lightest else EffectsPreset.Best
        Motion.choose(preset.effects)
        MusicLibrary.reload()
        val started = System.currentTimeMillis()
        while ((MusicLibrary.songs?.size ?: 0) < 3 && System.currentTimeMillis() - started < 30_000) Thread.sleep(100)
        val song = MusicLibrary.songs.orEmpty().first { it.title == "Blinding Lights" }
        val art = runBlocking { ArtStore.load(song.path, 512) }
        Player.play(listOf(song), 0) // silent
        var screen by mutableIntStateOf(0)
        lateinit var window: ComposeWindow
        SwingUtilities.invokeAndWait {
            window = ComposeWindow()
            window.isUndecorated = true
            window.type = java.awt.Window.Type.UTILITY // kept out of the taskbar
            window.setBounds(-3000, 100, 1280, 820)
            window.setContent {
                MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = SheetBg)) {
                    Surface(color = Bg, contentColor = Color.White) {
                        LaunchedEffect(Unit) { Spectrum.run(true) } // as Kiku runs it, for every window
                        // The full player opens over the library, as in Kiku.
                        if (screen < 2) MainScreen("Tester") {} else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            VisualizerStage(art, art?.color ?: DefaultArtColor, true, Modifier.size(600.dp))
                        }
                    }
                }
            }
            window.isVisible = true
        }
        val cpu = ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean
        val results = listOf("library and player bar", "full player", "visualizer").mapIndexed { i, name ->
            screen = i
            AppUi.showPlayer = i == 1
            println("PHASE $name")
            Thread.sleep(3_000) // settle: pictures load, the music reaches the visuals
            val before = cpu.processCpuTime
            val wall = System.nanoTime()
            // KIKU_COST_PROFILE=1: what the window's thread is doing, sampled every 3 ms, by the innermost Kiku or
            // Compose call it's in.
            val counts = HashMap<String, Int>()
            val edt = Thread.getAllStackTraces().keys.first { it.name.startsWith("AWT-EventQueue") }
            val until = System.nanoTime() + seconds * 1_000_000_000L
            if (System.getenv("KIKU_COST_PROFILE") == "1") {
                while (System.nanoTime() < until) {
                    for ((thread, stack) in Thread.getAllStackTraces()) {
                        if (thread.state != Thread.State.RUNNABLE || stack.isEmpty() || thread == Thread.currentThread()) continue
                        val top = "${stack[0].className.substringAfterLast('.')}.${stack[0].methodName}"
                        if (top.contains("socketAccept") || top.contains("readBytes") || top.contains("Poll") || top.contains("accept")) continue
                        val mine = stack.firstOrNull { it.className.startsWith("com.kiku") }?.let { "${it.className.substringAfterLast('.')}.${it.methodName}" } ?: ""
                        counts.merge("${thread.name}: $top  [$mine]", 1, Int::plus)
                    }
                    Thread.sleep(3)
                }
                counts.entries.sortedByDescending { it.value }.take(14).forEach { println("PROFILE $name ${it.value}: ${it.key}") }
            } else {
                Thread.sleep(seconds * 1000)
            }
            val share = (cpu.processCpuTime - before).toDouble() / (System.nanoTime() - wall)
            "%s: %.0f%% of one core".format(name, share * 100)
        }
        SwingUtilities.invokeAndWait { window.dispose() }
        Player.toggle()
        println("FRAME COST (${preset.label}): " + results.joinToString("; "))
    }
}
