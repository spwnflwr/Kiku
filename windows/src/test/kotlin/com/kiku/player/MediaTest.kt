package com.kiku.player

import com.sun.net.httpserver.HttpServer
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// real ffmpeg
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
    fun aSongPlaysStraightFromAWebAddress() {
        val song = wav(2.0).readBytes()
        // loopback server
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/song.wav") { exchange ->
            exchange.sendResponseHeaders(200, song.size.toLong())
            exchange.responseBody.use { it.write(song) }
        }
        server.start()
        try {
            Decoder.open(Remote("http://127.0.0.1:${server.address.port}/song.wav") { false }).use { decoder ->
                assertTrue(abs(decoder.durationMs - 2_000) < 50, "its length is known: ${decoder.durationMs} ms")
                val chunk = FloatArray(2048)
                var frames = 0L
                var peak = 0f
                while (true) {
                    val got = decoder.read(chunk)
                    if (got == 0) break
                    frames += got
                    for (i in 0 until got * 2) peak = maxOf(peak, abs(chunk[i]))
                }
                assertTrue(abs(frames - 2 * OUTPUT_RATE) < 400, "all of it plays, got $frames frames")
                assertTrue(peak > 0.3f, "and it's the real sound, peak $peak")
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun aServerThatNeverAnswersGivesWayAsSoonAsSomethingElseIsAsked() {
        // stalls on purpose like a shitty radio
        ServerSocket(0, 5, InetAddress.getLoopbackAddress()).use { silent ->
            val asked = AtomicBoolean(false)
            thread(isDaemon = true) {
                Thread.sleep(600)
                asked.set(true) // user skips
            }
            val started = System.nanoTime()
            val failed = runCatching { Decoder.open(Remote("http://127.0.0.1:${silent.localPort}/live") { asked.get() }) }.isFailure
            val waited = (System.nanoTime() - started) / 1_000_000
            assertTrue(failed, "nothing opened")
            assertTrue(waited < 5_000, "it let go after $waited ms, not after the 20-second timeout")
        }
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

    // growing file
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

    // silent output
    @Test
    fun aSongActuallyPlaysThroughTheSpeakers() {
        if (javax.sound.sampled.AudioSystem.getMixerInfo().isEmpty()) return // no audio device on this machine lol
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

    // stream test
    @Test
    fun aSongFromTheInternetPlaysThroughThePlayer() {
        if (javax.sound.sampled.AudioSystem.getMixerInfo().isEmpty()) return
        val bytes = silentMp3(300).readBytes()
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/silence.mp3") { exchange ->
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val track = FreeTrack("test:silence", "Silence online", UNKNOWN_ARTIST, "", 7_800, "http://127.0.0.1:${server.address.port}/silence.mp3", null, "Test")
            Player.play(FreeMusic.asSongs(listOf(track)), 0)
            Thread.sleep(2_000)
            val position = Player.positionMs
            val playing = Player.current
            Player.toggle()
            assertEquals(track, playing?.online)
            assertTrue(position in 1_000..3_000, "about two seconds in, got $position ms")
        } finally {
            server.stop(0)
        }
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

    private fun grey(image: org.jetbrains.skia.Image): Int {
        val bitmap = org.jetbrains.skia.Bitmap().apply { allocPixels(image.imageInfo) }
        image.readPixels(bitmap)
        return bitmap.getColor(image.width / 2, image.height / 2) shr 16 and 255
    }

    @Test
    fun aVideosLightnessSaysWhetherItsWhiteOrDark() {
        fun lightness(y: Int) = VideoFrames.open(testVideo(seconds = 1) { _, _, _ -> y shl 16 or (128 shl 8) or 128 }, longest = 32).use { video ->
            video.frameAt(0)!!.close()
            video.lightness()
        }
        assertTrue(lightness(250) > 0.9f, "white: the taskbar logo goes black on it")
        assertTrue(lightness(10) < 0.1f, "dark: the logo stays white")
    }

    @Test
    fun theGpuShowsTheSameFramesAsTheCpuAndResizesWithoutANewOne() {
        val clip = testVideo(seconds = 12, width = 320, height = 192, h264 = true) { i, _, _ -> 16 + i shl 16 or (128 shl 8) or 128 }
        val cpu = VideoFrames.open(clip, longest = 160, gpu = false).use { video ->
            assertFalse(video.gpu)
            video.frameAt(5_000)!!.use { grey(it) }
        }
        VideoFrames.open(clip, longest = 160).use { video ->
            println("test video decoded on the ${if (video.gpu) "gpu" else "cpu, no gpu here"}")
            video.frameAt(5_000)!!.use { assertTrue(abs(grey(it) - cpu) <= 3, "gpu ${grey(it)} vs cpu $cpu") }
            assertTrue(video.resize(320), "the full player opened: bigger")
            assertFalse(video.resize(320), "same size again is no change")
            video.again()!!.use {
                assertEquals(320, it.width)
                assertTrue(abs(grey(it) - cpu) <= 3, "same frame, just bigger")
            }
            assertNull(video.frameAt(5_030), "and the next one isn't due yet")
        }
    }

    @Test
    fun aMusicVideoFollowsTheSongsClockAndLoops() {
        val clip = testVideo(seconds = 12) { i, _, _ -> 16 + i shl 16 or (128 shl 8) or 128 } // frame i is grey 16 + i
        assertNull(videoProblem(clip), "12 seconds is long enough")
        VideoFrames.open(clip, longest = 32).use { video ->
            assertTrue(abs(video.durationMs - 12_000) <= 100, "length ${video.durationMs}")
            assertEquals(32, video.width, "shrunk once to the size asked for")
            assertEquals(100L, video.step)
            fun frameNumber(ms: Long) = video.frameAt(ms)!!.use { grey(it) - 16 }
            assertTrue(abs(frameNumber(0)) <= 3, "first frame")
            assertTrue(abs(frameNumber(5_000) - 50) <= 3, "five seconds in, skipping ahead")
            assertNull(video.frameAt(5_030), "same frame till the next is due")
            assertTrue(abs(frameNumber(1_000) - 10) <= 3, "looped round to the start")
            assertTrue(abs(frameNumber(11_950) - 119) <= 3, "the very end")
        }
        val short = videoProblem(testVideo(seconds = 5) { _, _, _ -> 128 shl 16 or (128 shl 8) or 128 }).orEmpty()
        assertTrue(short.startsWith("That video is 4.9 seconds") || short.startsWith("That video is 5 seconds"), short)
        assertTrue(short.endsWith("needs at least 10"), short)
        assertEquals("That file has no video in it", videoProblem(wav(1.0)))
        assertEquals("Kiku can't play that video", videoProblem(File.createTempFile("kiku-test", ".mp4").apply { deleteOnExit(); writeText("nope") }))
    }
}

