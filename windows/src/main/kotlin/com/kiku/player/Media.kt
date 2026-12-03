package com.kiku.player

import org.bytedeco.ffmpeg.avcodec.AVCodecContext
import org.bytedeco.ffmpeg.avcodec.AVPacket
import org.bytedeco.ffmpeg.avformat.AVFormatContext
import org.bytedeco.ffmpeg.avformat.AVIOContext
import org.bytedeco.ffmpeg.avformat.AVIOInterruptCB
import org.bytedeco.ffmpeg.avformat.AVStream
import org.bytedeco.ffmpeg.global.avformat.avformat_network_init
import org.bytedeco.ffmpeg.global.avutil.av_dict_free
import org.bytedeco.ffmpeg.global.avutil.av_dict_set
import org.bytedeco.ffmpeg.avformat.Read_packet_Pointer_BytePointer_int
import org.bytedeco.ffmpeg.avformat.Seek_Pointer_long_int
import org.bytedeco.ffmpeg.global.avformat.AVSEEK_FORCE
import org.bytedeco.ffmpeg.global.avformat.AVSEEK_SIZE
import org.bytedeco.ffmpeg.global.avformat.avformat_alloc_context
import org.bytedeco.ffmpeg.global.avformat.avio_alloc_context
import org.bytedeco.ffmpeg.global.avformat.avio_context_free
import org.bytedeco.ffmpeg.global.avutil.AVERROR_EOF
import org.bytedeco.ffmpeg.global.avutil.AVERROR_EXIT
import org.bytedeco.ffmpeg.global.avutil.av_free
import org.bytedeco.ffmpeg.global.avutil.av_malloc
import org.bytedeco.javacpp.Pointer
import java.io.RandomAccessFile
import org.bytedeco.ffmpeg.avutil.AVChannelLayout
import org.bytedeco.ffmpeg.avutil.AVDictionary
import org.bytedeco.ffmpeg.avutil.AVFrame
import org.bytedeco.ffmpeg.global.avcodec.av_packet_alloc
import org.bytedeco.ffmpeg.global.avcodec.av_packet_free
import org.bytedeco.ffmpeg.global.avcodec.av_packet_unref
import org.bytedeco.ffmpeg.global.avcodec.avcodec_alloc_context3
import org.bytedeco.ffmpeg.global.avcodec.avcodec_find_decoder
import org.bytedeco.ffmpeg.global.avcodec.avcodec_flush_buffers
import org.bytedeco.ffmpeg.global.avcodec.avcodec_free_context
import org.bytedeco.ffmpeg.global.avcodec.avcodec_open2
import org.bytedeco.ffmpeg.global.avcodec.avcodec_parameters_to_context
import org.bytedeco.ffmpeg.global.avcodec.avcodec_receive_frame
import org.bytedeco.ffmpeg.global.avcodec.avcodec_send_packet
import org.bytedeco.ffmpeg.global.avformat.AVSEEK_FLAG_BACKWARD
import org.bytedeco.ffmpeg.global.avformat.av_find_best_stream
import org.bytedeco.ffmpeg.global.avformat.av_read_frame
import org.bytedeco.ffmpeg.global.avformat.av_seek_frame
import org.bytedeco.ffmpeg.global.avformat.avformat_close_input
import org.bytedeco.ffmpeg.global.avformat.avformat_find_stream_info
import org.bytedeco.ffmpeg.global.avformat.avformat_open_input
import org.bytedeco.ffmpeg.global.avutil.AVMEDIA_TYPE_AUDIO
import org.bytedeco.ffmpeg.global.avformat.AV_DISPOSITION_ATTACHED_PIC
import org.bytedeco.ffmpeg.global.avutil.AV_LOG_QUIET
import org.bytedeco.ffmpeg.global.avutil.AV_NOPTS_VALUE
import org.bytedeco.ffmpeg.global.avutil.AV_SAMPLE_FMT_FLT
import org.bytedeco.ffmpeg.global.avutil.AV_TIME_BASE
import org.bytedeco.ffmpeg.global.avutil.av_channel_layout_default
import org.bytedeco.ffmpeg.global.avutil.av_dict_get
import org.bytedeco.ffmpeg.global.avutil.av_frame_alloc
import org.bytedeco.ffmpeg.global.avutil.av_frame_free
import org.bytedeco.ffmpeg.global.avutil.av_log_set_level
import org.bytedeco.ffmpeg.global.avutil.av_q2d
import org.bytedeco.ffmpeg.global.swresample.swr_alloc_set_opts2
import org.bytedeco.ffmpeg.global.swresample.swr_convert
import org.bytedeco.ffmpeg.global.swresample.swr_free
import org.bytedeco.ffmpeg.global.swresample.swr_get_out_samples
import org.bytedeco.ffmpeg.global.swresample.swr_init
import org.bytedeco.ffmpeg.swresample.SwrContext
import org.bytedeco.ffmpeg.global.avutil.AV_CHANNEL_ORDER_UNSPEC
import org.bytedeco.javacpp.BytePointer
import org.bytedeco.javacpp.FloatPointer
import org.bytedeco.javacpp.PointerPointer
import java.io.File
import java.io.IOException

// 48k everything, windows mixes at 48 anyway
const val OUTPUT_RATE = 48_000

val AUDIO_EXTENSIONS = setOf("mp3", "flac", "m4a", "aac", "ogg", "opus", "wav", "wma", "aiff", "aif", "alac")

private val quiet by lazy { av_log_set_level(AV_LOG_QUIET) } // shut the fuck up ffmpeg

// utf-8 paths or japanese/accents break
internal fun openFile(file: File, analyse: Boolean = true): AVFormatContext {
    quiet
    val format = AVFormatContext(null)
    if (avformat_open_input(format, BytePointer(file.path, "UTF-8"), null, null) < 0) throw IOException("can't open ${file.name}")
    if (analyse && avformat_find_stream_info(format, null as PointerPointer<*>?) < 0) {
        avformat_close_input(format)
        throw IOException("can't read ${file.name}")
    }
    return format
}

// read a file thats still downloading, cursed but works
class Arriving(private val file: File, private val size: Long, private val coming: () -> Boolean, private val interrupted: () -> Boolean) : AutoCloseable {
    private var position = 0L
    private var input: RandomAccessFile? = null
    private val chunk = ByteArray(BUFFER)
    private var io: AVIOContext? = null
    // keep callbacks alive, only forward. "position" inside is the WRONG one, cost me a day
    private val read = object : Read_packet_Pointer_BytePointer_int() {
        override fun call(opaque: Pointer?, buffer: BytePointer, wanted: Int): Int = readInto(buffer, wanted)
    }
    private val seek = object : Seek_Pointer_long_int() {
        override fun call(opaque: Pointer?, offset: Long, whence: Int): Long = seekTo(offset, whence)
    }

    private fun seekTo(offset: Long, whence: Int): Long = when (whence and AVSEEK_FORCE.inv()) {
        AVSEEK_SIZE -> size
        SEEK_SET -> offset.also { position = it }
        SEEK_CUR -> (position + offset).also { position = it }
        SEEK_END -> (size + offset).also { position = it }
        else -> -1L
    }

    private fun readInto(buffer: BytePointer, wanted: Int): Int {
        while (true) {
            if (position >= size) return AVERROR_EOF
            val more = coming() // ask before measuring
            val have = file.length()
            if (position < have) {
                val reader = input ?: RandomAccessFile(file, "r").also { input = it }
                reader.seek(position)
                val count = reader.read(chunk, 0, minOf(wanted.toLong(), chunk.size.toLong(), have - position).toInt())
                if (count <= 0) return AVERROR_EOF
                buffer.position(0).put(chunk, 0, count)
                position += count
                return count
            }
            if (!more) return AVERROR_EOF
            if (interrupted()) return AVERROR_EXIT
            Thread.sleep(40)
        }
    }

    internal fun open(): AVFormatContext {
        quiet
        val context = avio_alloc_context(BytePointer(av_malloc(BUFFER.toLong())), BUFFER, 0, null, read, null, seek)
        io = context
        val format = avformat_alloc_context()
        format.pb(context)
        // ffmpeg frees on fail
        if (avformat_open_input(format, null as BytePointer?, null, null) < 0) {
            close()
            throw IOException("can't open ${file.name}")
        }
        if (avformat_find_stream_info(format, null as PointerPointer<*>?) < 0) {
            avformat_close_input(format)
            close()
            throw IOException("can't read ${file.name}")
        }
        return format
    }

    override fun close() {
        io?.let {
            av_free(it.buffer()) // free whatever buffer ffmpeg swapped in, sneaky bastard
            avio_context_free(it)
        }
        io = null
        runCatching { input?.close() }
        input = null
    }

    private companion object {
        const val BUFFER = 32 * 1024
        const val SEEK_SET = 0
        const val SEEK_CUR = 1
        const val SEEK_END = 2
    }
}

private val network by lazy { avformat_network_init() }

// stream from url, interruptible so stalls dont hang us
class Remote(private val url: String, private val interrupted: () -> Boolean) : AutoCloseable {
    // keep alive
    private val check = object : AVIOInterruptCB.Callback_Pointer() {
        override fun call(opaque: Pointer?): Int = shouldStop()
    }

    private fun shouldStop() = if (interrupted()) 1 else 0

    internal fun open(): AVFormatContext {
        quiet
        network
        val format = avformat_alloc_context()
        format.interrupt_callback().callback(check)
        val options = AVDictionary(null)
        av_dict_set(options, "user_agent", USER_AGENT, 0)
        av_dict_set(options, "rw_timeout", "20000000", 0) // 20s timeout
        av_dict_set(options, "reconnect", "1", 0) // reconnect radio when it drops
        av_dict_set(options, "reconnect_streamed", "1", 0)
        try {
            // ffmpeg frees on fail
            if (avformat_open_input(format, BytePointer(url, "UTF-8"), null, options) < 0) throw IOException("can't open the stream")
        } finally {
            av_dict_free(options)
        }
        if (avformat_find_stream_info(format, null as PointerPointer<*>?) < 0) {
            avformat_close_input(format)
            throw IOException("can't read the stream")
        }
        return format
    }

    override fun close() = Unit // closes with song
}

// tags
data class Tags(
    val title: String?,
    val artist: String?,
    val album: String?,
    val genre: String?,
    val durationMs: Long,
)

private fun AVDictionary?.tag(key: String): String? =
    this?.let { av_dict_get(it, key, null, 0) }?.value()?.getString("UTF-8")?.trim()?.ifEmpty { null }

// tags on file or stream
fun readTags(file: File): Tags? = runCatching {
    val format = openFile(file)
    try {
        val audio = (0 until format.nb_streams()).map { format.streams(it) }.firstOrNull { it.codecpar().codec_type() == AVMEDIA_TYPE_AUDIO }
            ?: return@runCatching null
        fun tag(vararg keys: String) = keys.firstNotNullOfOrNull { format.metadata().tag(it) ?: audio.metadata().tag(it) }
        val duration = when {
            format.duration() != AV_NOPTS_VALUE -> format.duration() * 1000 / AV_TIME_BASE
            audio.duration() != AV_NOPTS_VALUE -> (audio.duration() * av_q2d(audio.time_base()) * 1000).toLong()
            else -> 0L
        }
        Tags(tag("title"), tag("artist", "album_artist"), tag("album"), tag("genre"), duration)
    } finally {
        avformat_close_input(format)
    }
}.getOrNull()

// embedded cover
fun readPicture(file: File): ByteArray? = runCatching {
    val format = openFile(file, analyse = false)
    try {
        (0 until format.nb_streams()).map { format.streams(it) }
            .firstOrNull { it.disposition() and AV_DISPOSITION_ATTACHED_PIC != 0 }
            ?.attached_pic()
            ?.takeIf { it.size() > 0 }
            ?.let { packet -> ByteArray(packet.size()).also { packet.data().get(it) } }
    } finally {
        avformat_close_input(format)
    }
}.getOrNull()

// decoder. NOT thread safe, one thread only
class Decoder private constructor(
    private val format: AVFormatContext,
    private val stream: AVStream,
    private val codec: AVCodecContext,
    // arriving/remote source
    private val source: AutoCloseable?,
) : AutoCloseable {
    private var resampler: SwrContext? = null
    private val packet: AVPacket = av_packet_alloc()
    private val frame: AVFrame = av_frame_alloc()
    private var outBytes = BytePointer(64 * 1024)
    private val outPointer = PointerPointer<BytePointer>(1)
    private var pending = FloatArray(0)
    private var pendingAt = 0
    private var pendingCount = 0
    private var draining = false // draining
    private var done = false

    val durationMs: Long = when {
        format.duration() != AV_NOPTS_VALUE -> format.duration() * 1000 / AV_TIME_BASE
        stream.duration() != AV_NOPTS_VALUE -> (stream.duration() * av_q2d(stream.time_base()) * 1000).toLong()
        else -> 0L
    }

    init {
        val stereo = AVChannelLayout()
        av_channel_layout_default(stereo, 2)
        // guess layout
        val input = codec.ch_layout().takeIf { it.order() != AV_CHANNEL_ORDER_UNSPEC }
            ?: AVChannelLayout().also { av_channel_layout_default(it, codec.ch_layout().nb_channels().coerceAtLeast(1)) }
        val context = SwrContext(null)
        if (swr_alloc_set_opts2(context, stereo, AV_SAMPLE_FMT_FLT, OUTPUT_RATE, input, codec.sample_fmt(), codec.sample_rate(), 0, null) < 0 ||
            swr_init(context) < 0
        ) {
            close()
            throw IOException("can't convert this audio")
        }
        resampler = context
    }

    // fill stereo frames
    fun read(out: FloatArray): Int {
        var written = 0
        val wanted = out.size / 2
        while (written < wanted) {
            if (pendingAt < pendingCount) {
                val frames = minOf(wanted - written, (pendingCount - pendingAt) / 2)
                System.arraycopy(pending, pendingAt, out, written * 2, frames * 2)
                pendingAt += frames * 2
                written += frames
            } else if (!decodeMore()) {
                break
            }
        }
        return written
    }

    // decode until samples
    private fun decodeMore(): Boolean {
        while (!done) {
            if (avcodec_receive_frame(codec, frame) == 0) {
                convert(frame.nb_samples(), frame.extended_data())
                if (pendingCount > 0) return true
                continue
            }
            if (draining) {
                done = true
                convert(0, null) // resampler leftovers
                return pendingCount > 0
            }
            if (av_read_frame(format, packet) < 0) {
                draining = true
                avcodec_send_packet(codec, null as AVPacket?)
                continue
            }
            // bad packet, skip it, next one's fine
            if (packet.stream_index() == stream.index()) avcodec_send_packet(codec, packet)
            av_packet_unref(packet)
        }
        return false
    }

    private fun convert(samples: Int, input: PointerPointer<*>?) {
        val resampler = resampler ?: return
        val room = swr_get_out_samples(resampler, samples).coerceAtLeast(0) + 32
        if (outBytes.capacity() < room * 8L) outBytes = BytePointer(room * 8L)
        outPointer.put(0, outBytes)
        val made = swr_convert(resampler, outPointer, room, input, samples).coerceAtLeast(0)
        if (pending.size < made * 2) pending = FloatArray(made * 2)
        FloatPointer(outBytes).get(pending, 0, made * 2)
        pendingAt = 0
        pendingCount = made * 2
    }

    // seek. shortcut: nearest frame before, nobody can tell
    fun seek(ms: Long) {
        av_seek_frame(format, -1, ms * (AV_TIME_BASE / 1000), AVSEEK_FLAG_BACKWARD)
        avcodec_flush_buffers(codec)
        pendingAt = 0
        pendingCount = 0
        draining = false
        done = false
        if (source != null) format.pb()?.error(0) // interrupted read isnt a broken file
    }

    override fun close() {
        av_packet_free(packet)
        av_frame_free(frame)
        resampler?.let { swr_free(it) }
        avcodec_free_context(codec)
        avformat_close_input(format)
        source?.close()
    }

    companion object {
        // arriving = still downloading
        fun open(file: File, arriving: Arriving? = null): Decoder = from(arriving?.open() ?: openFile(file), file.name, arriving)

        // internet song
        fun open(remote: Remote): Decoder = from(remote.open(), "the stream", remote)

        private fun from(format: AVFormatContext, name: String, source: AutoCloseable?): Decoder {
            val index = av_find_best_stream(format, AVMEDIA_TYPE_AUDIO, -1, -1, null as PointerPointer<*>?, 0)
            if (index < 0) {
                avformat_close_input(format)
                source?.close()
                throw IOException("no sound in $name")
            }
            val stream = format.streams(index)
            val decoder = avcodec_find_decoder(stream.codecpar().codec_id())
            val codec = avcodec_alloc_context3(decoder)
            if (decoder == null || avcodec_parameters_to_context(codec, stream.codecpar()) < 0 || avcodec_open2(codec, decoder, null as PointerPointer<*>?) < 0) {
                avcodec_free_context(codec)
                avformat_close_input(format)
                source?.close()
                throw IOException("can't decode $name")
            }
            return Decoder(format, stream, codec, source)
        }
    }
}
