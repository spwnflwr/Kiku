package com.kiku.player

import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Real files through the real FFmpeg, so the bundled DLLs and the decoding are checked together. */
class MediaTest {
    private fun wav(seconds: Double, rate: Int = 44_100, hz: Double = 440.0): File {
        val frames = (seconds * rate).toInt()
        val data = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(frames) {
            val s = (sin(2 * PI * hz * it / rate) * 16_000).toInt().toShort()
            data.putShort(s).putShort(s)
        }
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + frames * 4).put("WAVE".toByteArray())
            .put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(rate).putInt(rate * 4).putShort(4).putShort(16)
            .put("data".toByteArray()).putInt(frames * 4)
        return File.createTempFile("kiku-test", " é 中.wav").apply {
            deleteOnExit()
            writeBytes(header.array() + data.array())
        }
    }

    private fun silentMp3(frames: Int) = File.createTempFile("kiku-test", ".mp3").apply {
        deleteOnExit()
        val frame = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00) + ByteArray(413)
        writeBytes(ByteArray(0).let { var all = it; repeat(frames) { all += frame }; all })
    }

    private fun decodeAll(file: File): FloatArray {
        val out = ArrayList<Float>()
        Decoder.open(file).use { decoder ->
            val chunk = FloatArray(2048)
            while (true) {
                val frames = decoder.read(chunk)
                if (frames == 0) break
                for (i in 0 until frames * 2) out += chunk[i]
            }
        }
        return out.toFloatArray()
    }

    @Test
    fun aWavFileComesOutAsStereoAt48kHz() {
        val samples = decodeAll(wav(1.0))
        val frames = samples.size / 2
        assertTrue(abs(frames - OUTPUT_RATE) < 200, "about a second of sound, got $frames frames")
        val peak = samples.maxOf { abs(it) }
        assertTrue(peak in 0.4f..0.55f, "the level survives conversion, peak $peak")
    }

    @Test
    fun tagsGiveTheLength() {
        val tags = assertNotNull(readTags(wav(2.0)))
        assertTrue(abs(tags.durationMs - 2000) < 50, "length ${tags.durationMs}")
        assertNull(tags.title)
        assertNull(readPicture(wav(0.2)))
    }

    @Test
    fun anMp3Decodes() {
        val samples = decodeAll(silentMp3(200))
        assertTrue(samples.size / 2 > OUTPUT_RATE * 4, "200 frames of 26 ms is over 5 seconds")
    }

    @Test
    fun seekingLandsWhereAsked() {
        Decoder.open(wav(3.0)).use { decoder ->
            decoder.seek(2_000)
            val chunk = FloatArray(2 * OUTPUT_RATE)
            var frames = 0
            while (true) {
                val got = decoder.read(chunk)
                if (got == 0) break
                frames += got
            }
            assertTrue(abs(frames - OUTPUT_RATE) < OUTPUT_RATE / 10, "about the last second is left, got $frames frames")
        }
    }

    private fun countFrames(decoder: Decoder): Int {
        val chunk = FloatArray(2048)
        var frames = 0
        while (true) {
            val read = decoder.read(chunk)
            if (read == 0) return frames
            frames += read
        }
    }

    /** A song read while it's still being written, as one listened to from Online is. */
    @Test
    fun aSongStillArrivingDecodesToTheEnd() {
        val whole = wav(2.0)
        val bytes = whole.readBytes()
        val growing = File.createTempFile("kiku-test", ".listen").apply { deleteOnExit() }
        val done = AtomicBoolean(false)
        val writer = thread {
            growing.outputStream().use { out ->
                var at = 0
                while (at < bytes.size) {
                    val count = minOf(16_384, bytes.size - at)
                    out.write(bytes, at, count)
                    at += count
                    Thread.sleep(5)
                }
            }
            done.set(true)
        }
        val frames = Decoder.open(growing, Arriving(growing, bytes.size.toLong(), { !done.get() }, { false })).use(::countFrames)
        writer.join()
        assertEquals(decodeAll(whole).size / 2, frames, "every frame, none lost to reading ahead of the writer")
    }

    @Test
    fun waitingForMoreGivesWayWhenThePlayerAsks() {
        val bytes = wav(2.0).readBytes()
        val half = File.createTempFile("kiku-test", ".listen").apply {
            deleteOnExit()
            writeBytes(bytes.copyOf(bytes.size / 2))
        }
        val asked = AtomicBoolean(false)
        thread {
            Thread.sleep(500)
            asked.set(true)
        }
        val started = System.nanoTime()
        val frames = Decoder.open(half, Arriving(half, bytes.size.toLong(), { true }, { asked.get() })).use(::countFrames)
        assertTrue(frames in OUTPUT_RATE * 9 / 10..OUTPUT_RATE * 11 / 10, "the second that arrived plays, got $frames frames")
        assertTrue(System.nanoTime() - started < 5_000_000_000L, "and then it stops waiting")
    }

    /** Silence through the real sound output: proves the whole chain without making a sound. */
    @Test
    fun aSongActuallyPlaysThroughTheSpeakers() {
        if (javax.sound.sampled.AudioSystem.getMixerInfo().isEmpty()) return // a machine with no sound output at all
        val file = silentMp3(300)
        val song = Song(file.path, "Silence", UNKNOWN_ARTIST, "", 7_800, "", 0)
        Player.play(listOf(song), 0)
        Thread.sleep(2_000)
        val position = Player.positionMs
        Player.toggle()
        assertTrue(position in 1_000..3_000, "about two seconds in, got $position ms")
        assertTrue(Player.durationMs in 7_000..8_500, "the decoder's length wins: ${Player.durationMs}")
        assertTrue(!Player.isPlaying)
    }

    @Test
    fun anEmbeddedCoverComesOutAsTheImageItWas() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(40) { it.toByte() }
        fun frame(id: String, data: ByteArray) = id.toByteArray() + byteArrayOf(0, 0, (data.size shr 8).toByte(), data.size.toByte(), 0, 0) + data
        val body = frame("TIT2", byteArrayOf(0) + "Covered".toByteArray()) + frame("APIC", byteArrayOf(0) + "image/png".toByteArray() + byteArrayOf(0, 3, 0) + png)
        val size = body.size
        val id3 = "ID3".toByteArray() + byteArrayOf(3, 0, 0, (size shr 21 and 127).toByte(), (size shr 14 and 127).toByte(), (size shr 7 and 127).toByte(), (size and 127).toByte()) + body
        val file = silentMp3(50).apply { writeBytes(id3 + readBytes()) }
        assertEquals(png.toList(), readPicture(file)?.toList())
        assertEquals("Covered", readTags(file)?.title)
    }

    @Test
    fun notMusicIsRefused() {
        val text = File.createTempFile("kiku-test", ".mp3").apply {
            deleteOnExit()
            writeText("this is not music at all")
        }
        assertNull(readTags(text)?.takeIf { it.durationMs > 0 })
        assertEquals(true, runCatching { Decoder.open(text).use { it.read(FloatArray(64)) } }.let { it.isFailure || it.getOrNull() == 0 })
    }
}
