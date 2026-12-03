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
import kotlin.math.tanh

// eq band, biquad cookbook, copied like everyone else
internal class Band(hz: Float, gainDb: Float, q: Float = 0.8f) {
    private val b0: Float
    private val b1: Float
    private val b2: Float
    private val a1: Float
    private val a2: Float
    private val state = FloatArray(4) // delays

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

// limiter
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

// soft clip, way less nasty than hard clipping
internal fun softClip(x: Float): Float {
    val size = abs(x)
    if (size <= SOFT_KNEE) return x
    val bent = SOFT_KNEE + (1f - SOFT_KNEE) * tanh((size - SOFT_KNEE) / (1f - SOFT_KNEE))
    return if (x < 0) -bent else bent
}

private const val SOFT_KNEE = 0.6f

// sound preset
class Preset(val name: String, val levels: List<Float>)

private fun tone(name: String, vararg db: Float) = Preset(name, db.toList())

// eq + boost
object Eq {
    val bandsHz = listOf(60f, 230f, 910f, 3_600f, 14_000f)
    const val MIN_LEVEL = -15f
    const val MAX_LEVEL = 15f
    val presets = listOf(
        tone("Flat", 0f, 0f, 0f, 0f, 0f),
        tone("Normal", 3f, 0f, 0f, 0f, 3f),
        tone("Bass Booster", 5f, 3f, 0.5f, 0f, 0f),
        tone("Bass Reducer", -5f, -3f, -0.5f, 0f, 0f),
        tone("Treble Booster", 0f, 0f, 0.5f, 3f, 5f),
        tone("Treble Reducer", 0f, 0f, -0.5f, -3f, -5f),
        tone("Vocal Booster", -2f, 0f, 3.5f, 2.5f, -1f),
        tone("Spoken Word", -2f, 0.5f, 4f, 4.5f, 1f),
        tone("Loudness", 5f, 0f, -1f, -3f, 3f),
        tone("Late Night", 3f, 1f, -1f, 1.5f, 2f),
        tone("Small Speakers", 5f, 2.5f, 0.5f, -2f, -4f),
    )
    const val MAX_BOOST = 300

    var levels by mutableStateOf(Store.eq.takeIf { it.size == bandsHz.size } ?: List(bandsHz.size) { 0f }); private set
    // match preset
    var activePreset by mutableStateOf(presets.indexOfFirst { it.levels == levels }.takeIf { it >= 0 }); private set
    // boost resets each run so nobody blows their ears out
    var boost by mutableIntStateOf(100); private set

    @Volatile private var bands = build(levels)

    private fun build(levels: List<Float>) = bandsHz.zip(levels).filter { it.second != 0f }.map { (hz, db) -> Band(hz, db) }

    fun setBand(band: Int, level: Float) {
        levels = levels.toMutableList().also { it[band] = level.coerceIn(MIN_LEVEL, MAX_LEVEL) }
        activePreset = null
        bands = build(levels)
    }

    fun usePreset(index: Int) {
        levels = presets[index].levels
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

    // volume
    var volume by mutableFloatStateOf(Store.volume); private set
    private var beforeMute = 1f
    // curve, ears are logarithmic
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

    // audio thread. beforeVolume = visuals hear it BEFORE the volume or they go flat at 5%
    internal fun process(samples: FloatArray, frames: Int, beforeVolume: () -> Unit = {}) {
        for (band in bands) band.process(samples, frames)
        val raise = boost / 100f
        if (raise > 1f) {
            // tanh soft clip. the old limiter killed the boost on every loud song, fuck that
            for (i in 0 until frames * 2) samples[i] = softClip(samples[i] * raise)
        } else {
            limiter.process(samples, frames, 1f) // eq clip guard
        }
        beforeVolume()
        val target = volumeGain
        if (target != 1f || gainHeard != 1f) {
            // ramp so muting doesnt click like shit
            for (f in 0 until frames) {
                val g = gainHeard + (target - gainHeard) * f / frames
                samples[f * 2] *= g
                samples[f * 2 + 1] *= g
            }
        }
        gainHeard = target
    }
}
