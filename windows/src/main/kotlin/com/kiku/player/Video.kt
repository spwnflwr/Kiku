package com.kiku.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import org.bytedeco.ffmpeg.avcodec.AVCodec
import org.bytedeco.ffmpeg.avcodec.AVCodecContext
import org.bytedeco.ffmpeg.avcodec.AVPacket
import org.bytedeco.ffmpeg.avformat.AVFormatContext
import org.bytedeco.ffmpeg.avformat.AVStream
import org.bytedeco.ffmpeg.avutil.AVBufferRef
import org.bytedeco.ffmpeg.avutil.AVDictionary
import org.bytedeco.ffmpeg.avutil.AVFrame
import org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_FLAG2_FAST
import org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_HW_CONFIG_METHOD_HW_DEVICE_CTX
import org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_ID_AV1
import org.bytedeco.ffmpeg.global.avcodec.av_packet_alloc
import org.bytedeco.ffmpeg.global.avcodec.av_packet_free
import org.bytedeco.ffmpeg.global.avcodec.av_packet_unref
import org.bytedeco.ffmpeg.global.avcodec.avcodec_alloc_context3
import org.bytedeco.ffmpeg.global.avcodec.avcodec_find_decoder
import org.bytedeco.ffmpeg.global.avcodec.avcodec_find_decoder_by_name
import org.bytedeco.ffmpeg.global.avcodec.avcodec_flush_buffers
import org.bytedeco.ffmpeg.global.avcodec.avcodec_free_context
import org.bytedeco.ffmpeg.global.avcodec.avcodec_get_hw_config
import org.bytedeco.ffmpeg.global.avcodec.avcodec_open2
import org.bytedeco.ffmpeg.global.avcodec.avcodec_parameters_to_context
import org.bytedeco.ffmpeg.global.avcodec.avcodec_receive_frame
import org.bytedeco.ffmpeg.global.avcodec.avcodec_send_packet
import org.bytedeco.ffmpeg.global.avformat.AVSEEK_FLAG_BACKWARD
import org.bytedeco.ffmpeg.global.avformat.AV_DISPOSITION_ATTACHED_PIC
import org.bytedeco.ffmpeg.global.avformat.av_read_frame
import org.bytedeco.ffmpeg.global.avformat.av_seek_frame
import org.bytedeco.ffmpeg.global.avformat.avformat_close_input
import org.bytedeco.ffmpeg.global.avutil.AVERROR_EOF
import org.bytedeco.ffmpeg.global.avutil.AVMEDIA_TYPE_VIDEO
import org.bytedeco.ffmpeg.global.avutil.AV_HWDEVICE_TYPE_D3D11VA
import org.bytedeco.ffmpeg.global.avutil.AV_NOPTS_VALUE
import org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_BGRA
import org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_D3D11
import org.bytedeco.ffmpeg.global.avutil.AV_TIME_BASE
import org.bytedeco.ffmpeg.global.avutil.av_frame_alloc
import org.bytedeco.ffmpeg.global.avutil.av_frame_free
import org.bytedeco.ffmpeg.global.avutil.av_frame_unref
import org.bytedeco.ffmpeg.global.avutil.av_hwdevice_ctx_create
import org.bytedeco.ffmpeg.global.avutil.av_hwframe_transfer_data
import org.bytedeco.ffmpeg.global.avutil.av_q2d
import org.bytedeco.ffmpeg.global.swscale.SWS_AREA
import org.bytedeco.ffmpeg.global.swscale.sws_freeContext
import org.bytedeco.ffmpeg.global.swscale.sws_getCachedContext
import org.bytedeco.ffmpeg.global.swscale.sws_scale
import org.bytedeco.ffmpeg.swscale.SwsContext
import org.bytedeco.ffmpeg.swscale.SwsFilter
import org.bytedeco.javacpp.BytePointer
import org.bytedeco.javacpp.DoublePointer
import org.bytedeco.javacpp.IntPointer
import org.bytedeco.javacpp.PointerPointer
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.swing.SwingUtilities
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.roundToInt

const val MIN_VIDEO_MS = 10_000L
private const val NO_VIDEO = "That file has no video in it"

// music videos: song path -> video file. the video stays where it is, like the songs
object MusicVideos {
    var byPath by mutableStateOf(Store.videos); private set
    // Swing NOT Main. proguard strips Main's service file in release and the video button threw "Main dispatcher had failed to initialize"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)

    fun of(song: Song): File? = byPath[song.path]?.let(::File)?.takeIf { it.isFile }

    private fun keep(next: Map<String, String>) {
        byPath = next
        Store.videos = next
        Store.save()
    }

    // pick, check, keep
    fun choose(song: Song) {
        scope.launch {
            // changing it = start by the one it has, else windows opens where the last video came from
            val file = pickFile("Choose a music video for “${song.title}”", PickKind.Video, start = of(song)?.parentFile) ?: return@launch
            val problem = withContext(Dispatchers.IO) { videoProblem(file) }
            if (problem != null) {
                AppUi.notice = problem
                return@launch
            }
            attach(song, file)
            AppUi.notice = "“${song.title}” has a music video now"
        }
    }

    // checked already
    fun attach(song: Song, file: File) = keep(byPath + (song.path to file.absolutePath))

    fun remove(song: Song) {
        val was = byPath[song.path] ?: return
        keep(byPath - song.path)
        AppUi.offerUndo("Removed the music video") { keep(byPath + (song.path to was)) }
    }

    // song deleted
    fun forget(path: String) {
        if (path in byPath) keep(byPath - path)
    }
}

// null = good, else why not
internal fun videoProblem(file: File): String? = try {
    VideoFrames.open(file, longest = 64).use { video ->
        when {
            video.durationMs < MIN_VIDEO_MS -> "That video is ${"%.1f".format(video.durationMs / 1000.0).removeSuffix(".0")} seconds long. A music video needs at least 10"
            video.frameAt(0)?.use { true } != true -> "Kiku can't play that video"
            else -> null
        }
    }
} catch (e: Exception) {
    if (e.message == NO_VIDEO) NO_VIDEO else "Kiku can't play that video"
}

// video frames as skia images at a song time. ONE thread only, like Decoder
class VideoFrames private constructor(
    private val format: AVFormatContext,
    private val stream: AVStream,
    private val codec: AVCodecContext,
    longest: Int,
    val gpu: Boolean,
) : AutoCloseable {
    val durationMs: Long = when {
        stream.duration() > 0 -> (stream.duration() * av_q2d(stream.time_base()) * 1000).toLong()
        format.duration() != AV_NOPTS_VALUE -> format.duration() * 1000 / AV_TIME_BASE
        else -> 0L
    }
    // ms per frame
    val step: Long = (stream.avg_frame_rate().takeIf { it.num() > 0 && it.den() > 0 } ?: stream.r_frame_rate())
        .let { if (it.num() > 0 && it.den() > 0) (1000L * it.den() / it.num()) else 33L }.coerceIn(8, 200)
    var width = 0; private set
    var height = 0; private set

    private val packet: AVPacket = av_packet_alloc()
    private val frame = av_frame_alloc()
    private val copied = av_frame_alloc() // gpu frame pulled down to ram
    private var source: AVFrame = frame // what the last image came from
    private var scaler: SwsContext? = null
    private var pixels = BytePointer(1L)
    private val planes = PointerPointer<BytePointer>(1)
    private val strides = IntPointer(1)
    private var bytes = ByteArray(0)
    private val start = stream.start_time().takeIf { it != AV_NOPTS_VALUE } ?: 0L
    private val timeBase = av_q2d(stream.time_base())

    private var held = false // frame has one not shown yet
    private var heldMs = 0L
    private var shownMs = -1L // -1 = nothing since the last jump
    private var drained = false

    init {
        resize(longest)
    }

    // ms the next frame's due, 30fps tops
    val dueMs: Long get() = max(if (held) heldMs else shownMs + step, shownMs + 33)

    // shrunk here, not per draw. 4k for a dimmed background = cpu on fire. true = new size
    fun resize(longest: Int): Boolean {
        val scale = minOf(1.0, longest.toDouble() / maxOf(codec.width(), codec.height()))
        val w = (codec.width() * scale).roundToInt().coerceAtLeast(1)
        val h = (codec.height() * scale).roundToInt().coerceAtLeast(1)
        if (w == width && h == height) return false
        width = w
        height = h
        pixels.close()
        pixels = BytePointer(w.toLong() * h * 4)
        planes.put(0, pixels)
        strides.put(0L, w * 4) // 0L. put(0, x) is the vararg one and writes past the end
        bytes = ByteArray(w * h * 4)
        return true
    }

    // last frame again at the new size, a paused player wont send another
    fun again(): Image? = source.takeIf { it.width() > 0 }?.let(::scale)

    // newest frame at or before ms (or the first one after a jump). null = nothing new
    fun frameAt(ms: Long): Image? {
        if (ms + 500 < shownMs || ms > heldMs + 3_000) jumpTo(ms) // looped or seeked. decoding thru 3s of video is slower than a seek
        var image: Image? = null
        while (held || decodeNext()) {
            held = true
            if (heldMs > ms && shownMs >= 0) break // early, keep it for then
            // skip converting frames we fly past
            if (heldMs >= ms - step) {
                image?.close()
                image = convert()
            }
            shownMs = heldMs
            held = false
            if (heldMs >= ms) break
        }
        return image
    }

    // 0..1 how light the last frame was, off a 16x9 grid of it. bgra
    fun lightness(): Float {
        var sum = 0f
        for (row in 0 until 9) for (column in 0 until 16) {
            val i = (height * (2 * row + 1) / 18 * width + width * (2 * column + 1) / 32) * 4
            sum += 0.0722f * (bytes[i].toInt() and 255) + 0.7152f * (bytes[i + 1].toInt() and 255) + 0.2126f * (bytes[i + 2].toInt() and 255)
        }
        return sum / (144 * 255f)
    }

    private fun decodeNext(packets: Int = Int.MAX_VALUE): Boolean {
        var left = packets
        while (true) {
            val got = avcodec_receive_frame(codec, frame)
            if (got == 0) {
                val pts = frame.best_effort_timestamp()
                heldMs = if (pts == AV_NOPTS_VALUE) heldMs + step else ((pts - start) * timeBase * 1000).toLong()
                return true
            }
            if (got == AVERROR_EOF || drained || left-- == 0) return false
            if (av_read_frame(format, packet) < 0) {
                avcodec_send_packet(codec, null as AVPacket?) // end, flush what's left
                drained = true
                continue
            }
            if (packet.stream_index() == stream.index()) avcodec_send_packet(codec, packet)
            av_packet_unref(packet)
        }
    }

    private fun jumpTo(ms: Long) {
        av_seek_frame(format, stream.index(), start + (ms / 1000.0 / timeBase).toLong(), AVSEEK_FLAG_BACKWARD)
        avcodec_flush_buffers(codec)
        held = false
        drained = false
        shownMs = -1
        heldMs = ms
    }

    private fun convert(): Image {
        source = frame
        if (frame.format() == AV_PIX_FMT_D3D11) {
            // same buffer every time, a fresh 12mb one per 4k frame = page faults all day
            if (copied.width() != frame.width() || copied.height() != frame.height()) av_frame_unref(copied)
            if (av_hwframe_transfer_data(copied, frame, 0) < 0) throw IOException("can't copy the frame off the gpu")
            source = copied
        }
        return scale(source)
    }

    // area not bilinear, 4k shrinks in 2/3 the time
    private fun scale(from: AVFrame): Image {
        val context = sws_getCachedContext(scaler, from.width(), from.height(), from.format(), width, height, AV_PIX_FMT_BGRA, SWS_AREA, null as SwsFilter?, null as SwsFilter?, null as DoublePointer?)
            ?: throw IOException("can't convert the video")
        scaler = context
        sws_scale(context, from.data(), from.linesize(), 0, from.height(), planes, strides)
        pixels.position(0).get(bytes)
        return Image.makeRaster(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), bytes, width * 4)
    }

    // the gpu said yes, but the first frame says if it really decodes there. limit so a gpu w/o av1 doesnt read the whole file first
    private fun firstOnGpu(): Boolean {
        held = decodeNext(packets = 300)
        return held && frame.format() == AV_PIX_FMT_D3D11
    }

    override fun close() {
        av_packet_free(packet)
        av_frame_free(frame)
        av_frame_free(copied)
        scaler?.let { sws_freeContext(it) }
        avcodec_free_context(codec)
        avformat_close_input(format)
        pixels.close()
        planes.close()
        strides.close()
    }

    companion object {
        // gpu first (d3d11). 4k av1 on the cpu was half the pc at 2fps. cpu if the gpu cant
        fun open(file: File, longest: Int = 1280, gpu: Boolean = true): VideoFrames {
            if (gpu) runCatching { make(file, longest, onGpu = true) }.getOrNull()?.let { video ->
                if (video.firstOnGpu()) return video
                video.close()
            }
            return make(file, longest, onGpu = false)
        }

        private fun make(file: File, longest: Int, onGpu: Boolean): VideoFrames {
            val format = openFile(file)
            try {
                // cover art counts as a "video stream" in ffmpeg, its not one
                val stream = (0 until format.nb_streams()).map { format.streams(it) }
                    .firstOrNull { it.codecpar().codec_type() == AVMEDIA_TYPE_VIDEO && it.disposition() and AV_DISPOSITION_ATTACHED_PIC == 0 }
                    ?: throw IOException(NO_VIDEO)
                val id = stream.codecpar().codec_id()
                // ffmpeg's own av1 decoder is gpu only. the default one (libaom) is the slow cpu one
                val decoder = (if (onGpu && id == AV_CODEC_ID_AV1) avcodec_find_decoder_by_name("av1") else avcodec_find_decoder(id))
                    ?: throw IOException("can't decode this video")
                val codec = avcodec_alloc_context3(decoder)
                if (onGpu) {
                    val device = AVBufferRef()
                    if (!d3d11(decoder) || av_hwdevice_ctx_create(device, AV_HWDEVICE_TYPE_D3D11VA, null as String?, null as AVDictionary?, 0) < 0) {
                        avcodec_free_context(codec)
                        throw IOException("no gpu for this one")
                    }
                    codec.hw_device_ctx(device) // codec owns it now, freed with it
                    codec.thread_count(1) // gpu does the work
                } else {
                    codec.thread_count(0) // all the cores, ffmpeg decides
                    codec.flags2(codec.flags2() or AV_CODEC_FLAG2_FAST)
                }
                if (avcodec_parameters_to_context(codec, stream.codecpar()) < 0 || avcodec_open2(codec, decoder, null as PointerPointer<*>?) < 0 || codec.width() <= 0) {
                    avcodec_free_context(codec)
                    throw IOException("can't decode this video")
                }
                return VideoFrames(format, stream, codec, longest, onGpu)
            } catch (e: Exception) {
                avformat_close_input(format)
                throw e
            }
        }

        private fun d3d11(decoder: AVCodec) = generateSequence(0) { it + 1 }.map { avcodec_get_hw_config(decoder, it) }.takeWhile { it != null }
            .any { it.device_type() == AV_HWDEVICE_TYPE_D3D11VA && it.methods() and AV_CODEC_HW_CONFIG_METHOD_HW_DEVICE_CTX != 0 }
    }
}

// one decoder per video, the player + the taskbar share its frames. one each was 2x the cpu for the same picture
private class VideoFeed(private val file: File) {
    // one per MusicVideo on screen
    class Viewer {
        @Volatile var longest = 1280
        @Volatile var onLightness: ((Float) -> Unit)? = null
        val drawn = AtomicLong(System.nanoTime())
        var feed by mutableStateOf<VideoFeed?>(null)
    }

    private val viewers = CopyOnWriteArrayList<Viewer>()
    private val running = AtomicBoolean(true)
    var shown by mutableStateOf<Image?>(null); private set
    val probe = mutableIntStateOf(0)

    private fun decode() = VideoFrames.open(file, viewers.maxOfOrNull { it.longest } ?: 1280).use { video ->
        var lastTarget = -1L
        while (running.get()) {
            val started = System.nanoTime()
            // only what got drawn lately. a minimized player shouldnt keep the taskbar's frames big
            val seen = viewers.filter { started - it.drawn.get() < 1_000_000_000L }
            // window hidden: nothing draws. dont decode, just poke now and then to see if its back
            if (seen.isEmpty()) {
                SwingUtilities.invokeLater { probe.intValue++ }
                Thread.sleep(500)
                continue
            }
            val resized = video.resize(seen.maxOf { it.longest })
            val target = Player.clockMs() % video.durationMs.coerceAtLeast(1)
            // paused and not seeked = same frame
            if (!Player.isPlaying && target == lastTarget && !resized) {
                Thread.sleep(50)
                continue
            }
            lastTarget = target
            (video.frameAt(target) ?: if (resized) video.again() else null)?.let { image ->
                val lightness = if (seen.any { it.onLightness != null }) video.lightness() else 0f // here, the next frame overwrites the pixels
                SwingUtilities.invokeLater {
                    if (!running.get()) return@invokeLater image.close()
                    shown?.close() // ui thread only, a recorded frame still holds its own ref
                    shown = image
                    for (viewer in viewers) viewer.onLightness?.invoke(lightness)
                }
            }
            // wake when the next frame's due. a flat sleep on top of the work dropped frames
            Thread.sleep((video.dueMs - target - (System.nanoTime() - started) / 1_000_000).coerceIn(10, 100))
        }
    }

    companion object {
        private val feeds = HashMap<File, VideoFeed>() // ui thread only

        fun join(file: File, viewer: Viewer) {
            val feed = feeds[file] ?: VideoFeed(file).also { feeds[file] = it }
            feed.viewers += viewer
            viewer.feed = feed
            if (feed.viewers.size == 1) thread(isDaemon = true, name = "Kiku video", priority = Thread.NORM_PRIORITY - 1) { runCatching { feed.decode() } }
        }

        fun leave(file: File, viewer: Viewer) {
            val feed = viewer.feed ?: return
            viewer.feed = null
            feed.viewers -= viewer
            if (feed.viewers.isNotEmpty()) return
            feeds.remove(file)
            feed.running.set(false)
            feed.shown?.close()
            feed.shown = null
        }
    }
}

// the video behind the player, spotify canvas style. runs on the song's clock, loops when shorter. tiny ones (the taskbar) decode smaller
@Composable
fun MusicVideo(file: File, modifier: Modifier, longest: Int = 1280, onLightness: ((Float) -> Unit)? = null) {
    val viewer = remember(file) { VideoFeed.Viewer() }
    // plain fields, before join below starts the decoder at this size
    viewer.longest = longest
    viewer.onLightness = onLightness
    DisposableEffect(file) {
        VideoFeed.join(file, viewer)
        onDispose { VideoFeed.leave(file, viewer) }
    }
    Canvas(modifier) {
        val feed = viewer.feed ?: return@Canvas
        feed.probe.intValue
        viewer.drawn.set(System.nanoTime())
        val image = feed.shown ?: return@Canvas
        // crop to fill
        val zoom = max(size.width / image.width, size.height / image.height)
        val w = size.width / zoom
        val h = size.height / zoom
        drawIntoCanvas {
            it.nativeCanvas.drawImageRect(image, Rect.makeXYWH((image.width - w) / 2, (image.height - h) / 2, w, h), Rect.makeWH(size.width, size.height), SamplingMode.LINEAR, null, true)
        }
    }
}

// add/change/remove, top right of the player
@Composable
internal fun VideoButton(song: Song, has: Boolean) {
    if (song.passing) return // online songs, nothing to keep it on
    var menu by remember { mutableStateOf(false) }
    Box {
        IconLabel(Icons.Rounded.VideoLibrary, if (has) "Music video" else "Add a music video") { if (has) menu = true else MusicVideos.choose(song) }
        DropdownMenu(menu, { menu = false }, containerColor = SheetBg, shape = RoundedCornerShape(14.dp)) {
            DropdownMenuItem(
                text = { Text("Choose another video…") },
                leadingIcon = { Icon(Icons.Rounded.VideoLibrary, null) },
                onClick = {
                    menu = false
                    MusicVideos.choose(song)
                },
            )
            DropdownMenuItem(
                text = { Text("Remove the video", color = DangerText) },
                leadingIcon = { Icon(Icons.Rounded.VideocamOff, null, tint = DangerText) },
                onClick = {
                    menu = false
                    MusicVideos.remove(song)
                },
            )
        }
    }
}
