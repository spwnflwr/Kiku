package com.kiku.player

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.imageio.ImageIO
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/**
 * Draws each visualizer look off-screen, over made-up covers, while a made-up song (kick, snare, hi-hats, bass, chords
 * and a tune) is fed to the real analyser, so the looks can be judged without a sound device. Three moments a fifth of
 * a second apart go side by side in one picture per look and cover. Runs only when KIKU_VISUALS names an output folder;
 * KIKU_VISUALS_ONLY can list some looks by name, and KIKU_VISUALS_LIGHTER=1 draws them with lighter effects.
 */
class VisualShots {
    @Test
    fun drawTheLooks() {
        val out = System.getenv("KIKU_VISUALS")?.let(::File) ?: return
        val sandbox = File(out, "sandbox").apply { deleteRecursively(); mkdirs() }
        System.setProperty("kiku.data", File(sandbox, "data").path)
        System.setProperty("kiku.documents", File(sandbox, "documents").path)
        System.setProperty("kiku.music", File(sandbox, "music").apply { mkdirs() }.path)
        Motion.choose(if (System.getenv("KIKU_VISUALS_LIGHTER") == "1") EffectsPreset.Lightest.effects else EffectsPreset.Best.effects)
        val covers = mapOf(
            "neon" to coverFile(sandbox, "neon") { x, y ->
                val spots = listOf(Triple(0.28f, 0.3f, 0xF046AA), Triple(0.74f, 0.26f, 0xFABE3C), Triple(0.3f, 0.78f, 0x3C5AE6), Triple(0.78f, 0.74f, 0x28D2BE))
                spots.firstOrNull { (cx, cy, _) -> (x - cx) * (x - cx) + (y - cy) * (y - cy) < 0.07f }?.third ?: 0x1E0C3C
            },
            "sunset" to coverFile(sandbox, "sunset") { x, y -> java.awt.Color.HSBtoRGB(0.98f + 0.1f * y, 0.8f, 1f - 0.55f * x) },
        ).mapValues { (_, file) -> runBlocking { ArtStore.loadPicture(file, 1024) }!! }
        val running = AtomicBoolean(true)
        val feeder = thread(isDaemon = true, name = "made-up song") {
            val song = MadeUpSong()
            val frames = 1024
            val buffer = FloatArray(frames * 2)
            while (running.get()) {
                song.next(buffer, frames)
                Spectrum.feed(buffer, frames, System.nanoTime())
                Thread.sleep(frames * 1000L / OUTPUT_RATE)
            }
        }
        val only = System.getenv("KIKU_VISUALS_ONLY")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
        val looks = VisualStyle.entries.filter { only == null || it.name in only }
        try {
            for (look in looks) for ((name, art) in covers) {
                val strip = filmstrip(listOf(2_000L, 2_200L, 2_400L)) {
                    VisualizerStage(art, art.color, true, Modifier.fillMaxSize(), start = look)
                    LaunchedEffect(Unit) { Spectrum.run(true) }
                }
                ImageIO.write(strip, "png", File(out, "${look.name.lowercase()}-$name.png"))
            }
        } finally {
            running.set(false)
            feeder.join(1_000)
        }
    }
}

/**
 * The taskbar player as the beat moves it: six moments a fifth of a second apart, one under the other, with the
 * brightness of its middle printed for each, so a pill that doesn't move shows up as six equal numbers. Runs only when
 * KIKU_VISUALS names an output folder and KIKU_SHOTS_MUSIC a folder of test songs.
 */
class TaskbarBeatShots {
    @Test
    fun drawTheTaskbarPlayerMoving() {
        val out = System.getenv("KIKU_VISUALS")?.let(::File) ?: return
        val music = System.getenv("KIKU_SHOTS_MUSIC") ?: return
        val sandbox = File(out, "sandbox-taskbar").apply { deleteRecursively(); mkdirs() }
        System.setProperty("kiku.data", File(sandbox, "data").path)
        System.setProperty("kiku.documents", File(sandbox, "documents").path)
        System.setProperty("kiku.music", music)
        MusicLibrary.reload()
        val started = System.currentTimeMillis()
        while ((MusicLibrary.songs?.size ?: 0) < 3 && System.currentTimeMillis() - started < 30_000) Thread.sleep(100)
        Motion.choose(EffectsPreset.Best.effects)
        TaskbarUi.restyle(TaskbarLook(), save = false)
        Player.play(listOf(MusicLibrary.songs.orEmpty().first { it.title == "Levitating" }), 0) // silent
        val running = AtomicBoolean(true)
        val feeder = thread(isDaemon = true) {
            val song = MadeUpSong()
            val buffer = FloatArray(2048)
            while (running.get()) {
                song.next(buffer, 1024)
                Spectrum.feed(buffer, 1024, System.nanoTime())
                Thread.sleep(1024 * 1000L / OUTPUT_RATE)
            }
        }
        try {
            val strip = filmstrip(listOf(2_000L, 2_150L, 2_300L, 2_450L, 2_600L, 2_750L), width = 300, height = 40, across = false) {
                TaskbarPill(false) {}
                LaunchedEffect(Unit) { Spectrum.run(true) }
            }
            ImageIO.write(strip, "png", File(out, "taskbar-beat.png"))
            for (k in 0 until 6) {
                var sum = 0L
                for (y in k * 48 + 4 until k * 48 + 36) for (x in 100 until 230) { val c = strip.getRGB(x, y); sum += (c shr 16 and 255) + (c shr 8 and 255) + (c and 255) }
                println("TASKBAR BEAT frame $k brightness ${sum / (32 * 130 * 3)}")
            }
        } finally {
            running.set(false)
            feeder.join(1_000)
            Player.toggle()
        }
    }
}

/** Renders [content] in real time and puts the frames at [moments] (ms from the start) side by side, or one under the other. */
private fun filmstrip(moments: List<Long>, width: Int = 420, height: Int = width, across: Boolean = true, content: @androidx.compose.runtime.Composable () -> Unit): BufferedImage {
    val side = width
    val scene = ImageComposeScene(width, height, Density(1f)) {
        MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = SheetBg)) {
            Surface(color = Bg, contentColor = Color.White) { content() }
        }
    }
    val strip = if (across) BufferedImage(side * moments.size + 8 * (moments.size - 1), height, BufferedImage.TYPE_INT_RGB)
    else BufferedImage(width, height * moments.size + 8 * (moments.size - 1), BufferedImage.TYPE_INT_RGB)
    val start = System.nanoTime()
    // KIKU_VISUALS_TRACE=1: where the drawing thread spends its time, sampled every 5 ms.
    val renderer = Thread.currentThread()
    val counts = HashMap<String, Int>()
    val sampler = if (System.getenv("KIKU_VISUALS_TRACE") != "1") null else thread(isDaemon = true) {
        while (!Thread.currentThread().isInterrupted) {
            val frames = renderer.stackTrace.take(14).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}" }
            counts.merge(frames, 1, Int::plus)
            try { Thread.sleep(5) } catch (e: InterruptedException) { break }
        }
    }
    var next = 0
    while (next < moments.size) {
        val elapsed = System.nanoTime() - start
        val began = System.nanoTime()
        val image = scene.render(elapsed)
        if (System.getenv("KIKU_VISUALS_TRACE") == "1") println("render %d ms at %d ms".format((System.nanoTime() - began) / 1_000_000, elapsed / 1_000_000))
        if (elapsed >= moments[next] * 1_000_000) {
            val frame = ImageIO.read(image.encodeToData(EncodedImageFormat.PNG)!!.bytes.inputStream())
            if (across) strip.graphics.drawImage(frame, next * (side + 8), 0, null) else strip.graphics.drawImage(frame, 0, next * (height + 8), null)
            next++
        }
        Thread.sleep(16)
    }
    scene.close()
    sampler?.interrupt()
    sampler?.join()
    counts.entries.sortedByDescending { it.value }.take(12).forEach { println("sample ${it.value}: ${it.key}") }
    return strip
}

private fun coverFile(folder: File, name: String, pixel: (Float, Float) -> Int): File {
    val image = BufferedImage(600, 600, BufferedImage.TYPE_INT_RGB)
    for (y in 0 until 600) for (x in 0 until 600) image.setRGB(x, y, pixel(x / 600f, y / 600f))
    return File(folder, "$name.png").also { ImageIO.write(image, "png", it) }
}

/** 120 beats a minute: a kick on every beat, a snare on two and four, hi-hats on the eighths, a bass, chords and a tune. */
internal class MadeUpSong {
    private var n = 0L
    private val noise = java.util.Random(7)
    private var lastNoise = 0f
    private val roots = doubleArrayOf(55.0, 49.0, 65.41, 61.74) // a bar each
    private val tune = intArrayOf(0, 3, 5, 7, 10, 7, 5, 3, 12, 10, 7, 5, 3, 5, 7, 0)

    fun next(out: FloatArray, frames: Int) {
        for (f in 0 until frames) {
            val t = n++.toDouble() / OUTPUT_RATE
            val beat = t / 0.5
            val sinceBeat = (beat - floor(beat)) * 0.5
            val beatNumber = floor(beat).toInt()
            val eighth = t / 0.25
            val sinceEighth = (eighth - floor(eighth)) * 0.25
            val root = roots[(beatNumber / 4) % roots.size]
            val white = noise.nextFloat() * 2 - 1
            val bright = white - lastNoise // differenced noise: only the top end
            lastNoise = white
            val kick = sin(2 * PI * (50 * sinceBeat + 70 * 0.03 * (1 - exp(-sinceBeat / 0.03)))) * exp(-sinceBeat / 0.16)
            val snare = if (beatNumber % 2 == 1) white * exp(-sinceBeat / 0.07) * 0.45 + sin(2 * PI * 190 * sinceBeat) * exp(-sinceBeat / 0.05) * 0.3 else 0.0
            val hat = bright * exp(-sinceEighth / 0.02) * 0.22
            val bass = sin(2 * PI * root * t) * 0.32 * (0.6 + 0.4 * exp(-sinceBeat / 0.3))
            val pad = (sin(2 * PI * root * 4 * t) + sin(2 * PI * root * 5 * t) + sin(2 * PI * root * 6 * t)) * 0.05
            val note = 440.0 * 2.0.pow(tune[floor(eighth).toInt() % tune.size] / 12.0)
            val lead = (sin(2 * PI * note * t) + 0.4 * sin(4 * PI * note * t)) * exp(-sinceEighth / 0.15) * 0.14
            val mix = (kick * 0.85 + snare + hat + bass + pad + lead).toFloat().coerceIn(-1f, 1f)
            out[f * 2] = mix
            out[f * 2 + 1] = mix
        }
    }
}
