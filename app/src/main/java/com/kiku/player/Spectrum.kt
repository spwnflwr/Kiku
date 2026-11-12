package com.kiku.player

import androidx.annotation.OptIn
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
import androidx.compose.runtime.withFrameNanos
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
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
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

const val SPECTRUM_BANDS = 48
internal const val FFT_SIZE = 2048
private const val HOP = FFT_SIZE / 2
private const val LOWEST_HZ = 40f
private const val HIGHEST_HZ = 16_000f

/** In-place radix-2 FFT. Both arrays must be the same power-of-two size. */
internal fun fft(re: FloatArray, im: FloatArray) {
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
 * Live audio levels for the visualizers. ExoPlayer hands over every buffer it plays, so unlike Android's Visualizer
 * API this needs no microphone permission. Buffers arrive early (they queue ahead of the speaker), so each frame is
 * stamped with when it will actually be heard and only shown at that moment.
 */
@OptIn(UnstableApi::class)
object Spectrum : TeeAudioProcessor.AudioBufferSink {
    /** Current bar heights (0..1). Only touched on the main thread. */
    private val levels = FloatArray(SPECTRUM_BANDS)
    private val tick = mutableLongStateOf(0L)

    // Audio thread only.
    private val analyzer = SpectrumAnalyzer()
    private val block = FloatArray(FFT_SIZE)
    private var filled = 0
    private var sampleRate = 44_100
    private var channels = 2
    private var pcm16 = true
    private var heardAt = 0L
    private var lastWrite = Long.MAX_VALUE
    @Volatile private var lastUiFrame = 0L

    // A short queue of analyzed frames waiting to be heard, guarded by itself.
    private val queue = Array(128) { FloatArray(SPECTRUM_BANDS) }
    private val queueTimes = LongArray(queue.size)
    private var head = 0
    private var tail = 0
    private val fresh = FloatArray(SPECTRUM_BANDS)

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        sampleRate = sampleRateHz
        channels = channelCount
        pcm16 = encoding == C.ENCODING_PCM_16BIT
        filled = 0
        heardAt = 0L
        lastWrite = Long.MAX_VALUE
        synchronized(queue) { tail = head }
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        val now = System.nanoTime()
        if (!pcm16 || now - lastUiFrame > 1_000_000_000L) return // nobody's looking: save the battery
        // After a pause, what's written now plays once the 250ms+ already queued in the audio track has gone out.
        if (now - lastWrite > 200_000_000L) heardAt = now + 250_000_000L
        lastWrite = now
        val samples = buffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        while (samples.remaining() >= channels) {
            var mix = 0
            repeat(channels) { mix += samples.get() }
            block[filled++] = mix / (channels * 32768f)
            if (filled == FFT_SIZE) {
                publish(now)
                System.arraycopy(block, HOP, block, 0, FFT_SIZE - HOP)
                filled = FFT_SIZE - HOP
            }
        }
    }

    private fun publish(now: Long) {
        // Audio plays at a steady rate, so each hop is heard one hop after the last. Clamped to what the track can hold.
        heardAt = (heardAt + HOP * 1_000_000_000L / sampleRate).coerceIn(now, now + 750_000_000L)
        synchronized(queue) {
            analyzer.analyze(block, sampleRate, queue[head])
            queueTimes[head] = heardAt
            head = (head + 1) % queue.size
            if (head == tail) tail = (tail + 1) % queue.size
        }
    }

    /** Drives the bars while playing, then a moment longer so they settle. */
    suspend fun run(playing: Boolean) {
        val stopAt = if (playing) Long.MAX_VALUE else System.nanoTime() + 1_500_000_000L
        var last = 0L
        while (System.nanoTime() < stopAt) {
            withFrameNanos { frame ->
                advance(if (last == 0L) 0f else (frame - last) / 1e9f)
                last = frame
            }
        }
    }

    private fun advance(seconds: Float) {
        val now = System.nanoTime()
        lastUiFrame = now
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
        tick.longValue = now
    }

    /** How hard the low end is hitting right now (0..1), for things that pulse with the beat. */
    fun bass(): Float {
        tick.longValue
        var sum = 0f
        for (band in 0 until 6) sum += levels[band]
        return sum / 6f
    }

    /** Height of bar [i] of [bars]. Reading this in a draw block redraws every frame without recomposing. */
    fun band(i: Int, bars: Int): Float {
        tick.longValue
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
fun SpectrumBars(modifier: Modifier, bars: Int, brush: Brush, rest: (Int) -> Float = { 0f }, still: Boolean = Motion.calm) {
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

private enum class VisualStyle(val label: String) { Ring("Ring"), Bars("Bars"), Waves("Waves") }

/** The big visualizer in the player. Tap it to change style. */
@Composable
fun VisualizerStage(art: Art?, color: Color, playing: Boolean, modifier: Modifier = Modifier) {
    var style by rememberSaveable { mutableStateOf(VisualStyle.Ring) }
    val colors = art?.palette?.takeIf { it.size > 1 } ?: listOf(color, lerp(color, Color.White, 0.4f), Color.White)
    Box(
        modifier.clip(RoundedCornerShape(24.dp)).clickable(interactionSource = null, indication = null, onClickLabel = "Change visualizer") {
            style = VisualStyle.entries[(style.ordinal + 1) % VisualStyle.entries.size]
        },
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(style, Modifier.fillMaxSize(), animationSpec = tween(450), label = "visualStyle") { current ->
            when (current) {
                VisualStyle.Ring -> SpectrumArt(Modifier.fillMaxSize(), if (art != null) Brush.sweepGradient(colors + colors.first()) else ringBrush) {
                    if (art != null) SpinningCover(art, playing) else LogoMark(Modifier.fillMaxWidth(0.3f))
                }
                VisualStyle.Bars -> MirrorBars(colors, Modifier.fillMaxSize())
                VisualStyle.Waves -> Waves(colors, Modifier.fillMaxSize())
            }
        }
        Text(
            "${style.label}  ·  tap to change",
            fontSize = 12.sp, color = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
        )
    }
}

/** The cover turning like a record while the music plays, stopping where it is when paused. */
@Composable
private fun SpinningCover(art: Art, playing: Boolean) {
    val turn = remember { Animatable(0f) }
    LaunchedEffect(playing) {
        while (playing) turn.animateTo(turn.value + 360f, tween(18_000, easing = LinearEasing))
    }
    Image(
        art.image, null, contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(0.5f).graphicsLayer { rotationZ = turn.value }.clip(CircleShape),
    )
}

@Composable
private fun MirrorBars(colors: List<Color>, modifier: Modifier) {
    val brush = remember(colors) { Brush.verticalGradient(colors + colors.reversed().drop(1)) } // the same colours out from the middle both ways
    Canvas(modifier) {
        val bars = 36
        val slot = size.width / bars
        val width = slot * 0.6f
        for (i in 0 until bars) {
            val height = size.height * 0.9f * Spectrum.band(i, bars)
            if (height < width * 2) continue // anything shorter would just be a dot
            drawRoundRect(
                brush,
                topLeft = Offset(slot * i + (slot - width) / 2, this.center.y - height / 2),
                size = Size(width, height),
                cornerRadius = CornerRadius(width / 2),
            )
        }
    }
}

/** Three soft layers the music stretches away from the centre line, tapering off at both edges. */
@Composable
private fun Waves(colors: List<Color>, modifier: Modifier) {
    val layers = List(3) { colors[it % colors.size] }
    Canvas(modifier) {
        val points = 24
        val middle = this.center.y
        val path = Path()
        for ((layer, layerColor) in layers.withIndex()) {
            val reach = size.height * 0.46f * (1f - layer * 0.28f)
            val offsets = FloatArray(points + 1) { i ->
                Spectrum.band((i + layer * 5) % points, points) * reach * sin(PI * i / points).toFloat()
            }
            fun x(i: Int) = size.width * i / points
            path.reset()
            path.moveTo(0f, middle)
            for (i in 1..points) {
                path.quadraticBezierTo(x(i - 1), middle - offsets[i - 1], (x(i - 1) + x(i)) / 2, middle - (offsets[i - 1] + offsets[i]) / 2)
            }
            path.lineTo(size.width, middle)
            for (i in points downTo 1) {
                path.quadraticBezierTo(x(i), middle + offsets[i], (x(i) + x(i - 1)) / 2, middle + (offsets[i] + offsets[i - 1]) / 2)
            }
            path.close()
            drawPath(path, layerColor, alpha = 0.35f + layer * 0.2f)
        }
    }
}
