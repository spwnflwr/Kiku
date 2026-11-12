package com.kiku.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** One peaking band of the equalizer (the standard "cookbook" filter), for both channels of interleaved stereo. */
internal class Band(hz: Float, gainDb: Float, q: Float = 0.8f) {
    private val b0: Float
    private val b1: Float
    private val b2: Float
    private val a1: Float
    private val a2: Float
    private val state = FloatArray(4) // two delays per channel

    init {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2 * PI * hz / OUTPUT_RATE
        val alpha = sin(w0) / (2 * q)
        val a0 = 1 + alpha / a
        b0 = ((1 + alpha * a) / a0).toFloat()
        b1 = (-2 * cos(w0) / a0).toFloat()
        b2 = ((1 - alpha * a) / a0).toFloat()
        a1 = b1
        a2 = ((1 - alpha / a) / a0).toFloat()
    }

    fun process(samples: FloatArray, frames: Int) {
        for (channel in 0..1) {
            var z1 = state[channel * 2]
            var z2 = state[channel * 2 + 1]
            var i = channel
            repeat(frames) {
                val x = samples[i]
                val y = b0 * x + z1
                z1 = b1 * x - a1 * y + z2
                z2 = b2 * x - a2 * y
                samples[i] = y
                i += 2
            }
            state[channel * 2] = z1
            state[channel * 2 + 1] = z2
        }
    }
}

/**
 * Keeps a boosted signal under full scale. Loud peaks are pulled down at once and the gain recovers over about a
 * tenth of a second, so it sounds louder rather than distorted.
 */
internal class Limiter {
    private var gain = 1f

    fun process(samples: FloatArray, frames: Int, boost: Float) {
        var peak = 0f
        for (i in 0 until frames * 2) peak = maxOf(peak, abs(samples[i]))
        val wanted = if (peak * boost > CEILING) CEILING / (peak * boost) else 1f
        val start = gain
        val end = if (wanted < gain) wanted else gain + (wanted - gain) * 0.2f
        for (f in 0 until frames) {
            val g = boost * (if (wanted < start) wanted else start + (end - start) * f / frames)
            samples[f * 2] = (samples[f * 2] * g).coerceIn(-1f, 1f)
            samples[f * 2 + 1] = (samples[f * 2 + 1] * g).coerceIn(-1f, 1f)
        }
        gain = end
    }

    private companion object {
        const val CEILING = 0.98f
    }
}

/** The equalizer and loudness boost. Same bands and presets as on the phones. */
object Eq {
    val bandsHz = listOf(60f, 230f, 910f, 3_600f, 14_000f)
    const val MIN_LEVEL = -15f
    const val MAX_LEVEL = 15f
    val presets = listOf(
        "Normal" to listOf(3f, 0f, 0f, 0f, 3f),
        "Classical" to listOf(5f, 3f, -2f, 4f, 4f),
        "Dance" to listOf(6f, 0f, 2f, 4f, 1f),
        "Flat" to listOf(0f, 0f, 0f, 0f, 0f),
        "Folk" to listOf(3f, 0f, 0f, 2f, -1f),
        "Heavy Metal" to listOf(4f, 1f, 9f, 3f, 0f),
        "Hip Hop" to listOf(5f, 3f, 0f, 1f, 3f),
        "Jazz" to listOf(4f, 2f, -2f, 2f, 5f),
        "Pop" to listOf(-1f, 2f, 5f, 1f, -2f),
        "Rock" to listOf(5f, 3f, -1f, 3f, 5f),
    )
    const val MAX_BOOST = 300

    var levels by mutableStateOf(Store.eq.takeIf { it.size == bandsHz.size } ?: List(bandsHz.size) { 0f }); private set
    var activePreset by mutableStateOf<Int?>(null); private set
    /** Resets to 100% each session, so a forgotten boost can't surprise anyone. */
    var boost by mutableIntStateOf(100); private set

    @Volatile private var bands = build(levels)

    private fun build(levels: List<Float>) = bandsHz.zip(levels).filter { it.second != 0f }.map { (hz, db) -> Band(hz, db) }

    fun setBand(band: Int, level: Float) {
        levels = levels.toMutableList().also { it[band] = level.coerceIn(MIN_LEVEL, MAX_LEVEL) }
        activePreset = null
        bands = build(levels)
    }

    fun usePreset(index: Int) {
        levels = presets[index].second
        activePreset = index
        bands = build(levels)
        save()
    }

    fun save() {
        Store.eq = levels
        Store.save()
    }

    fun changeBoost(percent: Int) {
        boost = percent.coerceIn(100, MAX_BOOST)
    }

    /** Kiku's own volume, 0 to 1 as the slider shows it. It's remembered, unlike the boost. */
    var volume by mutableFloatStateOf(Store.volume); private set
    private var beforeMute = 1f
    // Loudness is heard on a curve, so half way along the slider sounds about half as loud.
    @Volatile private var volumeGain = Store.volume * Store.volume
    private var gainHeard = volumeGain

    fun changeVolume(level: Float, remember: Boolean) {
        volume = level.coerceIn(0f, 1f)
        volumeGain = volume * volume
        if (remember) {
            Store.volume = volume
            Store.save()
        }
    }

    fun toggleMute() {
        if (volume > 0f) beforeMute = volume
        changeVolume(if (volume > 0f) 0f else beforeMute.takeIf { it > 0f } ?: 0.5f, remember = true)
    }

    private val limiter = Limiter()

    /** On the audio thread. */
    internal fun process(samples: FloatArray, frames: Int) {
        for (band in bands) band.process(samples, frames)
        limiter.process(samples, frames, boost / 100f)
        val target = volumeGain
        if (target != 1f || gainHeard != 1f) {
            // Glides across the block, so a jump in volume (muting, say) doesn't click.
            for (f in 0 until frames) {
                val g = gainHeard + (target - gainHeard) * f / frames
                samples[f * 2] *= g
                samples[f * 2 + 1] *= g
            }
        }
        gainHeard = target
    }
}
