package com.kiku.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.concurrent.thread
import kotlin.random.Random
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur

const val SPECTRUM_BANDS = 48
internal const val FFT_SIZE = 2048
private const val HOP = FFT_SIZE / 2
private const val LOWEST_HZ = 40f
private const val HIGHEST_HZ = 16_000f

/** In-place radix-2 FFT. Both arrays must be the same power-of-two size. */
fun fft(re: FloatArray, im: FloatArray) {
    val n = re.size
    var j = 0
    for (i in 1 until n) {
        var bit = n shr 1
        while (j and bit != 0) {
            j = j xor bit
            bit = bit shr 1
        }
        j = j xor bit
        if (i < j) {
            re[i] = re[j].also { re[j] = re[i] }
            im[i] = im[j].also { im[j] = im[i] }
        }
    }
    var len = 2
    while (len <= n) {
        val angle = -2.0 * PI / len
        val stepRe = cos(angle)
        val stepIm = sin(angle)
        for (start in 0 until n step len) {
            var wRe = 1.0
            var wIm = 0.0
            for (k in 0 until len / 2) {
                val a = start + k
                val b = a + len / 2
                val tRe = (re[b] * wRe - im[b] * wIm).toFloat()
                val tIm = (re[b] * wIm + im[b] * wRe).toFloat()
                re[b] = re[a] - tRe
                im[b] = im[a] - tIm
                re[a] += tRe
                im[a] += tIm
                val next = wRe * stepRe - wIm * stepIm
                wIm = wRe * stepIm + wIm * stepRe
                wRe = next
            }
        }
        len = len shl 1
    }
}

internal fun bandEdgeHz(band: Int) = LOWEST_HZ * (HIGHEST_HZ / LOWEST_HZ).pow(band.toFloat() / SPECTRUM_BANDS)

/** Turns [FFT_SIZE] mono samples (-1..1) into [SPECTRUM_BANDS] log-spaced levels (0..1). */
internal class SpectrumAnalyzer {
    private val re = FloatArray(FFT_SIZE)
    private val im = FloatArray(FFT_SIZE)
    private val hann = FloatArray(FFT_SIZE) { (0.5 - 0.5 * cos(2.0 * PI * it / (FFT_SIZE - 1))).toFloat() }

    fun analyze(samples: FloatArray, sampleRate: Int, out: FloatArray) {
        for (i in 0 until FFT_SIZE) {
            re[i] = samples[i] * hann[i]
            im[i] = 0f
        }
        fft(re, im)
        val binHz = sampleRate.toFloat() / FFT_SIZE
        val fullScale = FFT_SIZE / 4f // what a full-volume sine peaks at under a Hann window
        for (band in out.indices) {
            val low = bandEdgeHz(band)
            val high = bandEdgeHz(band + 1)
            val first = (low / binHz).toInt().coerceAtLeast(1)
            val last = (high / binHz).toInt().coerceAtLeast(first).coerceAtMost(FFT_SIZE / 2 - 1)
            var peak = 0f
            for (bin in first..last) peak = max(peak, re[bin] * re[bin] + im[bin] * im[bin])
            val db = 10f * log10(peak / (fullScale * fullScale) + 1e-12f)
            // Music gets quieter going up the scale; tilting about 3 dB per octave keeps the treble bars moving.
            val tilted = db + 3f * log2(sqrt(low * high) / 1000f)
            out[band] = ((tilted + 55f) / 50f).coerceIn(0f, 1f)
        }
    }
}

/**
 * Live audio levels for the visualizers, from the samples the player is about to send to the speakers. They arrive
 * early (they queue ahead of the speaker), so each frame is stamped with when it will actually be heard and only
 * shown at that moment.
 */
object Spectrum {
    /** Current bar heights (0..1). Only touched on the UI thread. */
    private val levels = FloatArray(SPECTRUM_BANDS)
    private val tick = mutableLongStateOf(0L)

    // Audio thread only.
    private val analyzer = SpectrumAnalyzer()
    private val block = FloatArray(FFT_SIZE)
    private var filled = 0
    /** When something on screen last drew the music. Nothing for a moment means nobody's looking. */
    @Volatile private var lastRead = 0L
    /** When the visualizer's stage last drew, as it's the one thing worth 60 frames a second. */
    @Volatile private var lastStage = 0L

    // A short queue of analyzed frames waiting to be heard, guarded by itself.
    private val queue = Array(128) { FloatArray(SPECTRUM_BANDS) }
    private val queueTimes = LongArray(queue.size)
    private var head = 0
    private var tail = 0
    private val fresh = FloatArray(SPECTRUM_BANDS)

    /**
     * True while Windows plays through Bluetooth. The radio link adds a delay Windows doesn't report, so the visuals
     * wait [Store.bluetoothDelayMs] longer to stay with what's heard.
     */
    @Volatile var bluetooth = false; private set // plain, not screen state: other threads set and read it

    init {
        // shortcut: asks Windows every 2 seconds while something draws the music; listen for device changes
        // (IMMNotificationClient) if a switch of speakers needs catching sooner.
        thread(isDaemon = true, name = "Kiku speaker check") {
            while (true) {
                if (System.nanoTime() - lastRead < 2_000_000_000L) bluetooth = speakerIsBluetooth()
                Thread.sleep(2_000)
            }
        }
    }

    /** A new song or a jump: what was queued will never be heard. */
    fun reset() {
        filled = 0
        synchronized(queue) { tail = head }
    }

    /** Interleaved stereo at [OUTPUT_RATE]; the first frame is heard at [heardAt] (System.nanoTime). */
    fun feed(samples: FloatArray, frames: Int, heardAt: Long) {
        if (System.nanoTime() - lastRead > 1_000_000_000L) return // nobody's looking: save the work
        val radio = if (bluetooth) Store.bluetoothDelayMs * 1_000_000L else 0L
        for (f in 0 until frames) {
            block[filled++] = (samples[f * 2] + samples[f * 2 + 1]) * 0.5f
            if (filled == FFT_SIZE) {
                synchronized(queue) {
                    analyzer.analyze(block, OUTPUT_RATE, queue[head])
                    queueTimes[head] = heardAt + radio + f * 1_000_000_000L / OUTPUT_RATE
                    head = (head + 1) % queue.size
                    if (head == tail) tail = (tail + 1) % queue.size
                }
                System.arraycopy(block, HOP, block, 0, FFT_SIZE - HOP)
                filled = FFT_SIZE - HOP
            }
        }
    }

    /**
     * Drives the bars while playing, then a moment longer so they settle, for every window at once: the main one, and
     * the taskbar player while the main one is hidden. Each step redraws whatever window draws the music, so it steps
     * only while one does (with a look every half second in case one has started to), and at most 60 times a second
     * whatever the screen's own rate: a 144 Hz screen otherwise redrew everything 144 times a second. 60 only for the
     * visualizer, with its smooth setting on; the glow and bars elsewhere look the same at 30.
     */
    suspend fun run(playing: Boolean) {
        val stopAt = if (playing) Long.MAX_VALUE else System.nanoTime() + 1_500_000_000L
        var last = 0L
        var lastLook = 0L
        while (System.nanoTime() < stopAt) {
            val unwatched = System.nanoTime() - lastRead > 400_000_000L
            if (unwatched && System.nanoTime() - lastLook < 500_000_000L) {
                last = 0L
                delay(100)
                continue
            }
            if (unwatched) lastLook = System.nanoTime()
            val now = System.nanoTime()
            advance(if (last == 0L) 0f else (now - last) / 1e9f)
            last = now
            delay(if (Motion.effects.smoothVisuals && System.nanoTime() - lastStage < 400_000_000L) 14 else 30)
        }
    }

    private fun advance(seconds: Float) {
        val now = System.nanoTime()
        fresh.fill(0f)
        synchronized(queue) {
            while (tail != head && queueTimes[tail] <= now) {
                val frame = queue[tail]
                for (i in fresh.indices) fresh[i] = max(fresh[i], frame[i])
                tail = (tail + 1) % queue.size
            }
        }
        val fall = exp(-seconds / 0.2f) // bars jump up instantly and fall gently, like a real level meter
        for (i in levels.indices) levels[i] = max(fresh[i], levels[i] * fall)
        // The song's usual bass over the last second or so, from its first sound rather than the silence before it.
        val low = lowEnd()
        usual = if (usual < 0f) (if (low > 0.05f) low else -1f) else usual + (low - usual) * min(1f, seconds / 1.2f)
        tick.longValue = now
    }

    private var usual = -1f
    private fun lowEnd(): Float {
        var sum = 0f
        for (band in 0 until 6) sum += levels[band]
        return sum / 6f
    }

    /**
     * How hard a kick is landing right now (0..1): the bass standing out above the song's own usual bass, so a pulse
     * shows on every beat whether the recording is quiet or loud. A steady bass line alone stays at 0.
     */
    fun kick(): Float {
        tick.longValue
        lastRead = System.nanoTime()
        return if (usual < 0f) 0f else ((lowEnd() - usual - 0.03f) / 0.3f).coerceIn(0f, 1f)
    }

    /**
     * When the bars last moved, for something that only moves along with them, such as the turning background:
     * reading it redraws with each of their frames, without asking for frames of its own or keeping them going.
     */
    fun pace(): Long = tick.longValue

    /** For the visualizer's stage: [bass], asking for the smoother pace while it's drawn. */
    fun stageBass(): Float {
        lastStage = System.nanoTime()
        return bass()
    }

    /** How hard the low end is hitting right now (0..1), for things that pulse with the beat. */
    fun bass(): Float {
        tick.longValue
        lastRead = System.nanoTime()
        var sum = 0f
        for (band in 0 until 6) sum += levels[band]
        return sum / 6f
    }

    /** Height of bar [i] of [bars]. Reading this in a draw block redraws every frame without recomposing. */
    fun band(i: Int, bars: Int): Float {
        tick.longValue
        lastRead = System.nanoTime()
        var peak = 0f
        for (b in i * SPECTRUM_BANDS / bars until max((i + 1) * SPECTRUM_BANDS / bars, i * SPECTRUM_BANDS / bars + 1)) {
            peak = max(peak, levels[min(b, SPECTRUM_BANDS - 1)])
        }
        return peak
    }
}

/**
 * Equalizer bars rising from the bottom edge. Silence draws nothing, unless [rest] gives a bar a height to sit at.
 * [still] bars stay at that height instead of following the music.
 */
@Composable
fun SpectrumBars(modifier: Modifier, bars: Int, brush: Brush, rest: (Int) -> Float = { 0f }, still: Boolean = Motion.effects.beatGlow == 0f) {
    Canvas(modifier) {
        val slot = size.width / bars
        val width = slot * 0.62f
        for (i in 0 until bars) {
            val height = size.height * if (still) rest(i) else max(rest(i), Spectrum.band(i, bars))
            if (height < width) continue // anything shorter would just be a dot
            drawRoundRect(
                brush,
                topLeft = Offset(slot * i + (slot - width) / 2, size.height - height),
                size = Size(width, height),
                cornerRadius = CornerRadius(width / 2),
            )
        }
    }
}

private val ringBrush = Brush.sweepGradient(listOf(Accent, Color(0xFF4FC3F7), Color(0xFFB388FF), Color(0xFFFF80AB), Accent))

/** Stands in for missing cover art: [center] ringed by the live spectrum, bass at the top, treble at the bottom. */
@Composable
fun SpectrumArt(
    modifier: Modifier = Modifier,
    brush: Brush = ringBrush,
    still: Boolean = false,
    center: @Composable BoxScope.() -> Unit = { LogoMark(Modifier.fillMaxWidth(0.3f)) },
) {
    Box(modifier.background(Brush.radialGradient(listOf(Color(0xFF2A2440), Bg))), contentAlignment = Alignment.Center) {
        if (!still) Canvas(Modifier.fillMaxSize()) {
            val side = size.minDimension
            val small = side < 200.dp.toPx()
            val spokes = if (small) 12 else SPECTRUM_BANDS
            val stroke = side * (if (small) 0.03f else 0.011f)
            val ring = side * 0.31f
            val reach = side * 0.16f
            for (i in 0 until spokes) {
                val level = Spectrum.band(i, spokes)
                if (level < 0.02f) continue
                val length = stroke + reach * level
                val angle = PI * (i + 0.5) / spokes
                val x = sin(angle).toFloat()
                val y = -cos(angle).toFloat()
                for (mirror in floatArrayOf(-1f, 1f)) {
                    drawLine(
                        brush,
                        start = this.center + Offset(mirror * x * ring, y * ring),
                        end = this.center + Offset(mirror * x * (ring + length), y * (ring + length)),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
        center()
    }
}
