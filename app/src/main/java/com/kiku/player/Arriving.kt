package com.kiku.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile

/** How long the player waits for a song that has stopped arriving before it gives up on it. */
private const val STALL_MS = 60_000L

/**
 * Reads a song listened to from Online while it's still downloading. Where an ordinary file would end, this waits for
 * more to arrive, and it reports the whole song's length from the start, so the player can show it and seek.
 */
@OptIn(UnstableApi::class)
internal class ArrivingDataSource : BaseDataSource(/* isNetwork = */ false) {
    private var file: RandomAccessFile? = null
    private var download: Download? = null
    private var uri: Uri? = null
    private var position = 0L
    private var remaining = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        val path = dataSpec.uri.path ?: throw FileNotFoundException("No song")
        val arriving = Soulseek.arriving(path) ?: throw FileNotFoundException("That song is no longer arriving")
        transferInitializing(dataSpec)
        if (dataSpec.position > arriving.total) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        file = RandomAccessFile(path, "r")
        download = arriving
        uri = dataSpec.uri
        position = dataSpec.position
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else arriving.total - position
        opened = true
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val file = file ?: throw IOException("Not open")
        val download = download ?: throw IOException("Not open")
        var size = file.length()
        var grewAt = System.nanoTime()
        while (size <= position) {
            when {
                // All of it came, so this is its real end, even if another song has since been asked for instead.
                download.stage == Stage.Done -> return C.RESULT_END_OF_INPUT
                download.cancelled || download.stage == Stage.Failed -> throw IOException("The song stopped arriving")
                System.nanoTime() - grewAt > STALL_MS * 1_000_000 -> throw IOException("Nothing more arrived")
            }
            try {
                Thread.sleep(50)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt() // the player is letting go of this song
                throw InterruptedIOException()
            }
            val now = file.length()
            if (now > size) grewAt = System.nanoTime()
            size = now
        }
        file.seek(position)
        val count = file.read(buffer, offset, minOf(length.toLong(), size - position, remaining).toInt())
        if (count <= 0) return C.RESULT_END_OF_INPUT
        position += count
        remaining -= count
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        download = null
        try {
            file?.close()
        } finally {
            file = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }
}

/** Everything the player opens: a song still arriving through [ArrivingDataSource], anything else the usual way. */
@OptIn(UnstableApi::class)
internal class KikuDataSource(private val usual: DataSource) : DataSource {
    private var current: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) = usual.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        val source = if (dataSpec.uri.scheme == LISTEN_SCHEME) ArrivingDataSource() else usual
        current = source
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int) = current?.read(buffer, offset, length) ?: throw IOException("Not open")

    override fun getUri(): Uri? = current?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()

    override fun close() {
        try {
            current?.close()
        } finally {
            current = null
        }
    }
}
