package com.kiku.player

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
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

const val SPECTRUM_BANDS = 48
internal const val FFT_SIZE = 2048
private const val HOP = FFT_SIZE / 2
private const val LOWEST_HZ = 40f
private const val HIGHEST_HZ = 16_000f

// fft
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

// bands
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
        val fullScale = FFT_SIZE / 4f // hann sine peak
        for (band in out.indices) {
            val low = bandEdgeHz(band)
            val high = bandEdgeHz(band + 1)
            val first = (low / binHz).toInt().coerceAtLeast(1)
            val last = (high / binHz).toInt().coerceAtLeast(first).coerceAtMost(FFT_SIZE / 2 - 1)
            var peak = 0f
            for (bin in first..last) peak = max(peak, re[bin] * re[bin] + im[bin] * im[bin])
            val db = 10f * log10(peak / (fullScale * fullScale) + 1e-12f)
            // +3db/oct tilt
            val tilted = db + 3f * log2(sqrt(low * high) / 1000f)
            out[band] = ((tilted + 55f) / 50f).coerceIn(0f, 1f)
        }
    }
}

// visualizer levels
object Spectrum {
    // ui thread only
    private val levels = FloatArray(SPECTRUM_BANDS)
    private val tick = mutableLongStateOf(0L)

    // audio thread only, dont touch from ui
    private val analyzer = SpectrumAnalyzer()
    private val block = FloatArray(FFT_SIZE)
    private var filled = 0
    // last drawn
    @Volatile private var lastRead = 0L
    // stage last drawn
    @Volatile private var lastStage = 0L

    // frame queue
    private val queue = Array(128) { FloatArray(SPECTRUM_BANDS) }
    private val queueTimes = LongArray(queue.size)
    private var head = 0
    private var tail = 0
    private val fresh = FloatArray(SPECTRUM_BANDS)

    // bluetooth delay, windows doesnt tell us shit
    @Volatile var bluetooth = false; private set // plain var, threads touch it

    init {
        // shortcut: polls every 2s, IMMNotificationClient if anyone cares
        thread(isDaemon = true, name = "Kiku speaker check") {
            while (true) {
                if (System.nanoTime() - lastRead < 2_000_000_000L) bluetooth = speakerIsBluetooth()
                Thread.sleep(2_000)
            }
        }
    }

    // flush
    fun reset() {
        filled = 0
        synchronized(queue) { tail = head }
    }

    // feed
    fun feed(samples: FloatArray, frames: Int, heardAt: Long) {
        if (System.nanoTime() - lastRead > 1_000_000_000L) return // nobodys watching, save the cpu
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

    // bars clock, runs for all windows even hidden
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
        val fall = exp(-seconds / 0.2f) // fast up slow down like a real meter
        for (i in levels.indices) levels[i] = max(fresh[i], levels[i] * fall)
        // avg bass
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

    // kick 0..1, bass above its own avg
    fun kick(): Float {
        tick.longValue
        lastRead = System.nanoTime()
        return if (usual < 0f) 0f else ((lowEnd() - usual - 0.03f) / 0.3f).coerceIn(0f, 1f)
    }

    // tick
    fun pace(): Long = tick.longValue

    // stage bass
    fun stageBass(): Float {
        lastStage = System.nanoTime()
        return bass()
    }

    // bass 0..1
    fun bass(): Float {
        tick.longValue
        lastRead = System.nanoTime()
        var sum = 0f
        for (band in 0 until 6) sum += levels[band]
        return sum / 6f
    }

    // bar height, draw only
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

// bars
@Composable
fun SpectrumBars(modifier: Modifier, bars: Int, brush: Brush, rest: (Int) -> Float = { 0f }, still: Boolean = Motion.effects.beatGlow == 0f) {
    Canvas(modifier) {
        val slot = size.width / bars
        val width = slot * 0.62f
        for (i in 0 until bars) {
            val height = size.height * if (still) rest(i) else max(rest(i), Spectrum.band(i, bars))
            if (height < width) continue // min height or its a dot
            drawRoundRect(
                brush,
                topLeft = Offset(slot * i + (slot - width) / 2, size.height - height),
                size = Size(width, height),
                cornerRadius = CornerRadius(width / 2),
            )
        }
    }
}
