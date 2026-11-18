package com.kiku.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import kotlin.concurrent.thread

enum class Repeat { Off, All, One }

/**
 * Plays songs: FFmpeg decodes, the equalizer and boost shape the sound, and Java's sound output sends it to Windows.
 * The screen calls in from its own thread; one audio thread owns the decoder and the output.
 */
object Player {
    var current by mutableStateOf<Song?>(null); private set
    var isPlaying by mutableStateOf(false); private set
    var shuffle by mutableStateOf(false); private set
    var repeat by mutableStateOf(Repeat.Off); private set
    var durationMs by mutableLongStateOf(0L); private set
    /** Read every frame by the seek bar, so it isn't observable state. */
    @Volatile var positionMs = 0L; private set
    /** Something to tell the person, such as a song that wouldn't play. */
    var problem by mutableStateOf<String?>(null)
    /** The playlist, genre or library the songs were chosen from, for the player to show; null for one song on its own. */
    var from by mutableStateOf<String?>(null); private set
    /** Goes up each time something new is played, so a song that's slow to arrive can tell it's no longer wanted. */
    @Volatile var plays = 0; private set

    private const val FRAMES = 1024
    private val lock = Object()
    private var queue = emptyList<Song>()
    private var order = emptyList<Int>() // queue positions in play order
    private var at = 0

    // Requests for the audio thread, guarded by the lock.
    private var opening: Song? = null
    private var openAt = 0L
    private var stopping = false
    private var seekTo = -1L
    private var paused = true
    @Volatile private var line: SourceDataLine? = null

    init {
        thread(name = "Kiku audio", isDaemon = true, priority = Thread.MAX_PRIORITY) { run() }
    }

    fun play(songs: List<Song>, start: Int, shuffled: Boolean = false, from: String? = null) {
        if (songs.isEmpty()) return
        synchronized(lock) {
            this.from = from
            queue = songs
            shuffle = shuffled
            val first = if (shuffled) songs.indices.random() else start.coerceIn(songs.indices)
            order = arrange(songs.size, first, shuffled)
            at = order.indexOf(first)
            open(songs[first])
            paused = false
            isPlaying = true
            plays++
            lock.notifyAll()
        }
    }

    /** Play order: the list as it is, or shuffled with the chosen song first. */
    internal fun arrange(size: Int, first: Int, shuffled: Boolean): List<Int> =
        if (shuffled) listOf(first) + (0 until size).filter { it != first }.shuffled() else (0 until size).toList()

    fun toggle() = synchronized(lock) {
        if (current == null) return
        paused = !paused
        isPlaying = !paused
        if (paused) line?.stop() // at once, not after what's already buffered
        lock.notifyAll()
    }

    fun next() = synchronized(lock) { step(1, userAsked = true) }

    /** Back to the start of the song, unless it only just began: then the one before. */
    fun previous() = synchronized(lock) {
        if (positionMs > 3_000 || at == 0 && repeat != Repeat.All) seek(0) else step(-1, userAsked = true)
    }

    fun seek(ms: Long) = synchronized(lock) {
        if (current == null) return
        seekTo = ms.coerceIn(0, durationMs.coerceAtLeast(0))
        positionMs = seekTo
        line?.flush()
        lock.notifyAll()
    }

    fun toggleShuffle() = synchronized(lock) {
        shuffle = !shuffle
        val playing = order.getOrNull(at) ?: return
        order = arrange(queue.size, playing, shuffle)
        at = order.indexOf(playing)
    }

    fun cycleRepeat() {
        repeat = Repeat.entries[(repeat.ordinal + 1) % Repeat.entries.size]
    }

    /** A deleted song leaves the queue; if it was playing, the next one starts. */
    fun remove(song: Song) = synchronized(lock) {
        val index = queue.indexOfFirst { it.path == song.path }
        if (index < 0) return
        val wasPlaying = current?.path == song.path
        val playingIndex = order.getOrNull(at)
        queue = queue.filterIndexed { i, _ -> i != index }
        order = order.filter { it != index }.map { if (it > index) it - 1 else it }
        at = playingIndex?.let { p -> order.indexOf(if (p > index) p - 1 else p) }?.takeIf { it >= 0 } ?: at.coerceAtMost(order.size - 1)
        if (wasPlaying) {
            if (queue.isEmpty()) stop() else open(queue[order[at.coerceIn(order.indices)]])
        }
    }

    private fun stop() {
        stopping = true
        paused = true
        isPlaying = false
        current = null
        queue = emptyList()
        order = emptyList()
        line?.flush()
        lock.notifyAll()
    }

    // Callers hold the lock.
    private fun open(song: Song, startMs: Long = 0) {
        if (current?.path != song.path) History.played(song)
        current = song
        opening = song
        openAt = startMs
        positionMs = startMs
        durationMs = song.durationMs
        line?.flush()
        lock.notifyAll()
    }

    /** Moves along the queue. At the end it wraps with repeat-all, and otherwise stops (or, when asked, starts over paused). */
    private fun step(direction: Int, userAsked: Boolean) {
        if (order.isEmpty()) return
        if (!userAsked && repeat == Repeat.One) return open(queue[order[at]])
        var next = at + direction
        if (next !in order.indices) {
            if (repeat == Repeat.All || userAsked) {
                next = (next + order.size) % order.size
            } else {
                at = 0
                open(queue[order[0]])
                paused = true
                isPlaying = false
                return
            }
        }
        at = next
        open(queue[order[at]])
    }

    /** True when the person has asked for something the audio thread hasn't got to yet. */
    private fun hasRequest() = synchronized(lock) { opening != null || stopping || seekTo >= 0 }

    private fun outputLine(): SourceDataLine? = line ?: runCatching {
        val format = AudioFormat(OUTPUT_RATE.toFloat(), 16, 2, true, false)
        AudioSystem.getSourceDataLine(format).apply { open(format, OUTPUT_RATE * 4 / 5) } // about 200 ms, so pausing feels instant
    }.onFailure { problem = "Kiku couldn't find a speaker or headphones to play through." }.getOrNull()?.also { line = it }

    private fun run() {
        val samples = FloatArray(FRAMES * 2)
        val pcm = ByteArray(FRAMES * 4)
        var decoder: Decoder? = null
        var baseMs = 0L
        var baseFrame = 0L
        while (true) {
            var next: Song?
            var startMs: Long
            var stopNow: Boolean
            var seek: Long
            synchronized(lock) {
                while (opening == null && !stopping && seekTo < 0 && (paused || decoder == null)) lock.wait()
                next = opening
                startMs = openAt
                opening = null
                stopNow = stopping
                stopping = false
                seek = seekTo
                seekTo = -1
            }
            if (stopNow) {
                decoder?.close()
                decoder = null
                continue
            }
            val output = outputLine()
            if (output == null) {
                synchronized(lock) {
                    paused = true
                    isPlaying = false
                }
                continue
            }
            val song = next
            if (song != null) {
                decoder?.close()
                val opened = runCatching {
                    val online = song.online
                    if (online != null) {
                        Decoder.open(Remote(online.streamUrl, ::hasRequest))
                    } else {
                        Decoder.open(File(song.path), song.arriving?.let { download -> Arriving(File(song.path), download.total, { download.active }, ::hasRequest) })
                    }
                }.getOrNull()
                decoder = opened
                if (opened == null) {
                    // Not when it was only cut short to make way for something else.
                    if (!hasRequest()) problem = if (song.online != null) "“${song.title}” couldn't be reached. Try again in a moment." else "“${song.title}” couldn't be played."
                    synchronized(lock) { if (opening == null) step(1, userAsked = false) }
                    continue
                }
                if (startMs > 0) opened.seek(startMs)
                opened.durationMs.takeIf { it > 0 }?.let { durationMs = it }
                baseMs = startMs
                baseFrame = output.longFramePosition
                Spectrum.reset()
            }
            if (seek >= 0) {
                decoder?.seek(seek)
                output.flush()
                baseMs = seek
                baseFrame = output.longFramePosition
                Spectrum.reset()
            }
            val playing = decoder ?: continue
            if (synchronized(lock) { paused }) {
                output.stop()
                continue
            }
            if (!output.isRunning) output.start()
            val frames = playing.read(samples)
            if (frames == 0) {
                if (hasRequest()) continue // a song still arriving stopped waiting for more to make way for this; it hasn't ended
                output.drain() // shortcut: songs end with a short gap; read the next one ahead if gapless albums matter
                playing.close()
                decoder = null
                synchronized(lock) { if (opening == null && seekTo < 0) step(1, userAsked = false) }
                continue
            }
            Eq.process(samples, frames)
            // What's written now is heard once everything already queued for the speakers has played.
            val queuedNanos = (output.bufferSize - output.available()) / 4 * 1_000_000_000L / OUTPUT_RATE
            Spectrum.feed(samples, frames, System.nanoTime() + queuedNanos)
            for (i in 0 until frames * 2) {
                val v = (samples[i] * 32_767f).toInt()
                pcm[i * 2] = v.toByte()
                pcm[i * 2 + 1] = (v shr 8).toByte()
            }
            output.write(pcm, 0, frames * 4) // blocks while the buffer is full, which paces this loop
            positionMs = baseMs + (output.longFramePosition - baseFrame) * 1000 / OUTPUT_RATE
        }
    }
}
