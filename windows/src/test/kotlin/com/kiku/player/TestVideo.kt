package com.kiku.player

import org.bytedeco.ffmpeg.avcodec.AVCodec
import org.bytedeco.ffmpeg.avformat.AVFormatContext
import org.bytedeco.ffmpeg.avformat.AVIOContext
import org.bytedeco.ffmpeg.avformat.AVOutputFormat
import org.bytedeco.ffmpeg.avutil.AVDictionary
import org.bytedeco.ffmpeg.avutil.AVFrame
import org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_FLAG_GLOBAL_HEADER
import org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_FLAG_QSCALE
import org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_ID_MJPEG
import org.bytedeco.ffmpeg.global.avcodec.av_packet_alloc
import org.bytedeco.ffmpeg.global.avcodec.av_packet_free
import org.bytedeco.ffmpeg.global.avcodec.av_packet_rescale_ts
import org.bytedeco.ffmpeg.global.avcodec.avcodec_alloc_context3
import org.bytedeco.ffmpeg.global.avcodec.avcodec_find_encoder
import org.bytedeco.ffmpeg.global.avcodec.avcodec_find_encoder_by_name
import org.bytedeco.ffmpeg.global.avcodec.avcodec_free_context
import org.bytedeco.ffmpeg.global.avcodec.avcodec_open2
import org.bytedeco.ffmpeg.global.avcodec.avcodec_parameters_from_context
import org.bytedeco.ffmpeg.global.avcodec.avcodec_receive_packet
import org.bytedeco.ffmpeg.global.avcodec.avcodec_send_frame
import org.bytedeco.ffmpeg.global.avformat.AVIO_FLAG_WRITE
import org.bytedeco.ffmpeg.global.avformat.av_interleaved_write_frame
import org.bytedeco.ffmpeg.global.avformat.av_write_trailer
import org.bytedeco.ffmpeg.global.avformat.avformat_alloc_output_context2
import org.bytedeco.ffmpeg.global.avformat.avformat_free_context
import org.bytedeco.ffmpeg.global.avformat.avformat_new_stream
import org.bytedeco.ffmpeg.global.avformat.avformat_write_header
import org.bytedeco.ffmpeg.global.avformat.avio_closep
import org.bytedeco.ffmpeg.global.avformat.avio_open
import org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_YUV420P
import org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_YUVJ420P
import org.bytedeco.ffmpeg.global.avutil.FF_QP2LAMBDA
import org.bytedeco.ffmpeg.global.avutil.av_frame_alloc
import org.bytedeco.ffmpeg.global.avutil.av_frame_free
import org.bytedeco.ffmpeg.global.avutil.av_frame_get_buffer
import org.bytedeco.ffmpeg.global.avutil.av_frame_make_writable
import org.bytedeco.ffmpeg.global.avutil.av_make_q
import org.bytedeco.javacpp.PointerPointer
import java.io.File

// made-up mjpeg video for tests, h264 = one the gpu decodes. yuv packs y shl 16, u shl 8, v
internal fun testVideo(seconds: Int, fps: Int = 10, width: Int = 64, height: Int = 64, h264: Boolean = false, yuv: (frame: Int, x: Int, y: Int) -> Int): File {
    val file = File.createTempFile("kiku-video", ".mkv").apply { deleteOnExit() }
    val format = AVFormatContext(null)
    check(avformat_alloc_output_context2(format, null as AVOutputFormat?, "matroska", file.path) >= 0)
    val encoder = (if (h264) avcodec_find_encoder_by_name("libopenh264") else avcodec_find_encoder(AV_CODEC_ID_MJPEG))!!
    val stream = avformat_new_stream(format, null as AVCodec?)
    val codec = avcodec_alloc_context3(encoder).apply {
        width(width)
        height(height)
        pix_fmt(if (h264) AV_PIX_FMT_YUV420P else AV_PIX_FMT_YUVJ420P)
        time_base(av_make_q(1, fps))
        framerate(av_make_q(fps, 1))
        if (h264) {
            bit_rate(2_000_000)
            gop_size(fps * 2)
            flags(flags() or AV_CODEC_FLAG_GLOBAL_HEADER) // mkv wants the sps up front
        } else {
            flags(flags() or AV_CODEC_FLAG_QSCALE)
            global_quality(FF_QP2LAMBDA * 2)
        }
    }
    check(avcodec_open2(codec, encoder, null as PointerPointer<*>?) >= 0)
    avcodec_parameters_from_context(stream.codecpar(), codec)
    stream.time_base(codec.time_base())
    val io = AVIOContext(null)
    check(avio_open(io, file.path, AVIO_FLAG_WRITE) >= 0)
    format.pb(io)
    check(avformat_write_header(format, null as AVDictionary?) >= 0)
    val frame = av_frame_alloc().apply {
        format(if (h264) AV_PIX_FMT_YUV420P else AV_PIX_FMT_YUVJ420P)
        width(width)
        height(height)
    }
    check(av_frame_get_buffer(frame, 0) >= 0)
    val packet = av_packet_alloc()
    fun drain() {
        while (avcodec_receive_packet(codec, packet) == 0) {
            av_packet_rescale_ts(packet, codec.time_base(), stream.time_base())
            packet.stream_index(stream.index())
            av_interleaved_write_frame(format, packet)
        }
    }
    for (i in 0 until seconds * fps) {
        av_frame_make_writable(frame)
        for (plane in 0..2) {
            val w = if (plane == 0) width else width / 2
            val h = if (plane == 0) height else height / 2
            val row = ByteArray(w)
            for (y in 0 until h) {
                for (x in 0 until w) row[x] = (yuv(i, if (plane == 0) x else x * 2, if (plane == 0) y else y * 2) shr (16 - plane * 8) and 255).toByte()
                frame.data(plane).position(y.toLong() * frame.linesize(plane)).put(row, 0, w)
            }
        }
        frame.pts(i.toLong())
        avcodec_send_frame(codec, frame)
        drain()
    }
    avcodec_send_frame(codec, null as AVFrame?)
    drain()
    av_write_trailer(format)
    avio_closep(io)
    av_packet_free(packet)
    av_frame_free(frame)
    avcodec_free_context(codec)
    avformat_free_context(format)
    return file
}
