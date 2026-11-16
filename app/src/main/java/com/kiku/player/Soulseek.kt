package com.kiku.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.security.MessageDigest
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.concurrent.thread
import kotlin.math.min
import kotlin.random.Random

/*
 * "Find music": a client for the Soulseek peer-to-peer network, written from the community protocol documentation at
 * https://nicotine-plus.org/doc/SLSKPROTOCOL.html
 *
 * It is outbound only. There is no listening socket, so nothing on the internet can open a connection to the phone;
 * peers reach us by asking the server to tell us to dial them, the same path every firewalled client uses.
 * Nothing is shared unless the person turns sharing on, and then only what Kiku itself downloaded.
 */

// The documentation reserves major version 177 for new clients; never reuse another client's numbers.
private const val CLIENT_MAJOR = 177
private const val CLIENT_MINOR = 19273

private const val MAX_SERVER_MESSAGE = 16 shl 20
private const val MAX_PEER_MESSAGE = 4 shl 20
private const val MAX_SMALL_MESSAGE = 64 shl 10
private const val MAX_INFLATED_RESULTS = 8 shl 20
private const val MAX_RESULTS_PER_PEER = 25
private const val MAX_RESULTS = 400
private const val MAX_FILE_BYTES = 4L shl 30
private const val MAX_UPLOAD_QUEUE = 20
private const val MAX_UPLOADS_PER_PERSON = 5
private const val MAX_UPLOAD_NANOS = 30 * 60_000_000_000L
private const val SHARE_FOLDER = "Kiku"
/** How much of a song listened to from Online comes in before it starts: a few seconds of a FLAC, more of an MP3. */
private const val LISTEN_AFTER_BYTES = 512L * 1024
/** The player opens a song still arriving by this kind of address, through [ArrivingDataSource]. */
internal const val LISTEN_SCHEME = "kiku-listen"

private const val CODE_LOGIN = 1
private const val CODE_SET_PORT = 2
private const val CODE_PEER_ADDRESS = 3
private const val CODE_CONNECT_TO_PEER = 18
private const val CODE_FILE_SEARCH = 26
private const val CODE_SET_STATUS = 28
private const val CODE_PING = 32
private const val CODE_SHARED_COUNTS = 35
private const val CODE_RELOGGED = 41
private const val CODE_HAVE_NO_PARENT = 71
private const val CODE_ACCEPT_CHILDREN = 100
private const val CODE_POSSIBLE_PARENTS = 102
private const val CODE_SEND_UPLOAD_SPEED = 121
private const val CODE_BRANCH_LEVEL = 126
private const val CODE_BRANCH_ROOT = 127
private const val CODE_RESET_DISTRIBUTED = 130
private const val CODE_EXCLUDED_PHRASES = 160
private const val CODE_CANT_CONNECT = 1001

private const val PEER_GET_SHARED_LIST = 4
private const val PEER_SHARED_LIST = 5
private const val PEER_SEARCH_RESPONSE = 9
private const val PEER_USER_INFO_REQUEST = 15
private const val PEER_USER_INFO = 16
private const val PEER_FOLDER_REQUEST = 36
private const val PEER_FOLDER_CONTENTS = 37
private const val PEER_TRANSFER_REQUEST = 40
private const val PEER_TRANSFER_RESPONSE = 41
private const val PEER_QUEUE_UPLOAD = 43
private const val PEER_QUEUE_PLACE = 44
private const val PEER_UPLOAD_FAILED = 46
private const val PEER_UPLOAD_DENIED = 50
private const val PEER_QUEUE_PLACE_REQUEST = 51

private const val DISTRIB_SEARCH = 3
private const val DISTRIB_BRANCH_LEVEL = 4
private const val DISTRIB_BRANCH_ROOT = 5

/** Bytes map one-to-one to chars, so remote paths survive a round trip: peers match them byte for byte. */
private val RAW: Charset = Charsets.ISO_8859_1

private val AUDIO_EXTENSIONS = setOf("mp3", "flac", "m4a", "aac", "ogg", "opus", "wav")
private val LOSSLESS_EXTENSIONS = setOf("flac", "wav")
private val TRACK_NUMBER = Regex("""^\d{1,3}[ ._-]+""")
private val BRACKETS = Regex("""\s*[(\[{].*?[)\]}]""")
private val NOT_A_WORD = Regex("""[^\p{L}\p{N}]+""")
private val FEATURING = Regex("""(?i)\b(feat|ft|featuring)\b.*""")
private val FILLER_WORDS = setOf("the", "and", "an", "of")
private val SHARE_ROOTS = setOf(
    "music", "mp3", "mp3s", "flac", "audio", "downloads", "download", "soulseek", "share", "shared", "complete",
    "albums", "singles", "various artists", "va",
)

// ---------- Wire format: little-endian integers, length-prefixed strings ----------

internal class Out {
    private val bytes = ByteArrayOutputStream()
    fun u8(v: Int) = apply { bytes.write(v) }
    fun u32(v: Int) = apply { for (shift in 0..24 step 8) bytes.write(v ushr shift) }
    fun u64(v: Long) = apply { for (shift in 0..56 step 8) bytes.write((v ushr shift).toInt()) }
    fun str(s: String) = text(s, Charsets.UTF_8)
    fun raw(s: String) = text(s, RAW)
    fun blob(data: ByteArray) = apply { bytes.write(data) }
    private fun text(s: String, charset: Charset) = apply {
        val encoded = s.toByteArray(charset)
        u32(encoded.size)
        bytes.write(encoded)
    }
    fun toByteArray(): ByteArray = bytes.toByteArray()
}

internal class In(bytes: ByteArray) {
    private val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val remaining get() = buffer.remaining()
    fun u8() = buffer.get().toInt() and 0xFF
    fun u32(): Int = buffer.int
    fun u64(): Long = buffer.long

    /** A list length, refused if the message couldn't possibly hold that many items (it would allocate before failing). */
    fun count(minItemBytes: Int): Int {
        val size = u32()
        if (size < 0 || size > buffer.remaining() / minItemBytes) throw IOException("bad list length")
        return size
    }

    fun str(): String {
        val size = u32()
        if (size < 0 || size > buffer.remaining()) throw IOException("bad string length")
        return ByteArray(size).let {
            buffer.get(it)
            String(it, RAW)
        }
    }
}

private fun message(code: Int, body: Out.() -> Unit = {}): ByteArray {
    val payload = Out().u32(code).apply(body).toByteArray()
    return Out().u32(payload.size).toByteArray() + payload
}

private fun pierceFirewall(token: Int) = Out().u32(5).u8(0).u32(token).toByteArray()

private fun peerInit(user: String, type: String = "P"): ByteArray {
    val payload = Out().u8(1).str(user).str(type).u32(0).toByteArray()
    return Out().u32(payload.size).toByteArray() + payload
}

private fun DataInputStream.u32() = Integer.reverseBytes(readInt())
private fun DataInputStream.bytes(size: Int) = ByteArray(size).also { readFully(it) }
private fun DataInputStream.discard(size: Int) {
    var left = size
    while (left > 0) {
        val skipped = skipBytes(left)
        if (skipped > 0) left -= skipped else {
            readByte()
            left--
        }
    }
}

/** Inflates peer data with a hard ceiling, so a tiny malicious message can't expand to fill the phone's memory. */
internal fun inflate(data: ByteArray, limit: Int): ByteArray {
    val inflater = Inflater()
    try {
        inflater.setInput(data)
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        while (!inflater.finished()) {
            val count = inflater.inflate(chunk)
            if (count == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
            out.write(chunk, 0, count)
            if (out.size() > limit) throw IOException("search response too large")
        }
        return out.toByteArray()
    } finally {
        inflater.end()
    }
}

internal fun deflate(data: ByteArray): ByteArray {
    val deflater = Deflater()
    try {
        deflater.setInput(data)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        while (!deflater.finished()) out.write(chunk, 0, deflater.deflate(chunk))
        return out.toByteArray()
    } finally {
        deflater.end()
    }
}

// ---------- Results ----------

internal fun readable(raw: String): String {
    val utf8 = String(raw.toByteArray(RAW), Charsets.UTF_8)
    return if ('\uFFFD' in utf8) raw else utf8 // old Windows clients send Latin-1
}

private fun isShareRoot(folder: String) =
    folder.isEmpty() || folder.startsWith("@@") || ':' in folder || folder.lowercase() in SHARE_ROOTS

/**
 * One shared file. [user] and [path] are raw wire text, to be echoed back exactly. There are no tags on the network,
 * so the song's name, artist and album are read from the usual ways people name their files and folders.
 */
data class SearchResult(
    val user: String,
    val path: String,
    val size: Long,
    val bitrate: Int,
    val seconds: Int,
    val sampleRate: Int,
    val bitDepth: Int,
    val slotFree: Boolean,
    val speed: Int,
    val queue: Int,
) {
    private val pathParts = readable(path).split('\\', '/').filter { it.isNotBlank() && it != "." && it != ".." }
    private val fileStem = pathParts.lastOrNull().orEmpty().substringBeforeLast('.').replace(TRACK_NUMBER, "").trim()
    private val cleanFolder = pathParts.getOrElse(pathParts.size - 2) { "" }.replace(BRACKETS, "").trim()
    val key = "$user|$path"
    val uploader = readable(user)
    val fileName = pathParts.lastOrNull().orEmpty()
    val folder = pathParts.getOrElse(pathParts.size - 2) { "" }
    val extension = fileName.substringAfterLast('.', "").lowercase()
    val title = fileStem.substringAfterLast(" - ").trim()
    val artist = when {
        " - " in fileStem -> fileStem.substringBefore(" - ").trim()
        " - " in cleanFolder -> cleanFolder.substringBefore(" - ").trim()
        else -> pathParts.getOrElse(pathParts.size - 3) { "" }.takeUnless(::isShareRoot).orEmpty()
    }
    val album = cleanFolder.takeUnless(::isShareRoot).orEmpty().substringAfterLast(" - ").trim()
    val songKey = "$artist $title".lowercase().replace(NOT_A_WORD, " ").trim()

    val lossless get() = extension in LOSSLESS_EXTENSIONS

    private val knownBitrate get() = if (bitrate > 0) bitrate else if (seconds > 0) (size * 8 / 1000 / seconds).toInt() else 0

    val format: String
        get() = extension.uppercase() + when {
            extension in LOSSLESS_EXTENSIONS && bitDepth > 0 && sampleRate > 0 -> " $bitDepth/${sampleRate / 1000}"
            extension !in LOSSLESS_EXTENSIONS && knownBitrate > 0 -> " $knownBitrate"
            else -> ""
        }

    /** 1 to 5, for the quality meter. */
    val qualityLevel: Int
        get() = when {
            extension in LOSSLESS_EXTENSIONS -> 5
            knownBitrate >= 256 -> 4
            knownBitrate >= 192 -> 3
            knownBitrate >= 128 -> 2
            else -> 1
        }

    /** 1 to 5, for the speed meter. */
    val speedLevel: Int
        get() = when {
            speed >= 5_000_000 -> 5
            speed >= 1_000_000 -> 4
            speed >= 256_000 -> 3
            speed >= 64_000 -> 2
            else -> 1
        }
}

internal val BEST_FIRST = compareByDescending<SearchResult> { it.slotFree }
    .thenByDescending { it.qualityLevel }
    .thenBy { it.queue }
    .thenByDescending { it.speed }

internal class SongGroup(val title: String, val artist: String, val sources: List<SearchResult>) {
    val key = sources.first().songKey
    val best = sources.first()
}

/** The same song from many people becomes one row, with its sources inside. Expects results already sorted best-first. */
internal fun groupSongs(results: List<SearchResult>) = results.groupBy { it.songKey }.values
    .map { SongGroup(it.first().title, it.first().artist, it) }
    .sortedByDescending { it.sources.size }

/** Words in a title that mean another take on the song, unless the search asked for them. */
private val OTHER_TAKES = setOf(
    "remix", "live", "cover", "karaoke", "instrumental", "acoustic", "edit", "mix", "version", "slowed", "reverb", "sped",
    "nightcore", "remastered", "demo", "extended", "mashup", "bootleg",
)

/**
 * How well a song's name matches what was searched. Each word found in its title or artist counts; title words nobody
 * asked for cost a little, and ones that make it another take, like a remix or a live recording, cost more.
 */
internal fun relevance(title: String, artist: String, query: String): Int {
    fun words(text: String) = normalized(text).split(' ').filter { it.isNotEmpty() && it !in FILLER_WORDS }
    val wanted = words(query).toSet()
    val titleWords = words(title)
    val artistWords = words(artist).toSet()
    val extra = titleWords.filter { it !in wanted }
    return 10 * wanted.count { it in titleWords || it in artistWords } - extra.size - 6 * extra.count { it in OTHER_TAKES }
}

enum class ResultOrder(val label: String) { BestMatch("Best match"), MostShared("Most shared"), Quality("Best quality"), Fastest("Fastest") }

/** Search results in the chosen order. Ties keep the most shared first, the order [groupSongs] gives. */
internal fun rankSongs(songs: List<SongGroup>, query: String, order: ResultOrder): List<SongGroup> = when (order) {
    ResultOrder.BestMatch -> {
        val score = songs.associateWith { relevance(it.title, it.artist, query) }
        songs.sortedByDescending { score.getValue(it) }
    }
    ResultOrder.MostShared -> songs
    ResultOrder.Quality -> songs.sortedByDescending { song -> song.sources.maxOf { it.qualityLevel } }
    ResultOrder.Fastest -> songs.sortedByDescending { song -> song.sources.maxOf { if (it.slotFree) it.speed else 0 } }
}

internal class AlbumGroup(val title: String, val artist: String, val tracks: List<SearchResult>, val copies: Int) {
    val key = "${tracks.first().user}|${tracks.first().folder}"
}

/** One person's folder of two or more matching songs is an album; when several people have it, the fullest copy wins. */
internal fun groupAlbums(results: List<SearchResult>) = results.filter { it.album.isNotEmpty() }
    .groupBy { it.user to it.folder }.values
    .filter { it.size >= 2 }
    .groupBy { "${it.first().artist} ${it.first().album}".lowercase() }.values
    .map { copies ->
        val fullest = copies.maxBy { it.size }
        AlbumGroup(fullest.first().album, fullest.first().artist, fullest.sortedBy { it.fileName }, copies.size)
    }
    .sortedByDescending { it.tracks.size }

/** Everyone else with the same song. The same kind of file comes first, so a refused FLAC only becomes an MP3 if no other FLAC exists. */
internal fun otherSources(chosen: SearchResult, all: List<SearchResult>) = all
    .filter { it.songKey == chosen.songKey && it.key != chosen.key && it.songKey.isNotEmpty() }
    .distinctBy { it.key }
    .sortedByDescending { it.lossless == chosen.lossless } // a stable sort, so each kind stays in the order it came

internal class PeerResults(val token: Int, val results: List<SearchResult>)

/**
 * Parses a compressed search response. [user] is who the server said we dialled, never the name inside the message,
 * which the sender controls. Only playable audio survives; anything malformed throws.
 */
internal fun parseSearchResponse(compressed: ByteArray, user: String): PeerResults {
    val r = In(inflate(compressed, MAX_INFLATED_RESULTS))
    r.str() // sender's claimed name
    val token = r.u32()
    class File(val path: String, val size: Long, val attributes: Map<Int, Int>)
    val files = List(r.count(minItemBytes = 21)) {
        r.u8()
        val path = r.str()
        val size = r.u64()
        r.str() // extension, blank from most clients
        val attributes = buildMap { repeat(r.count(minItemBytes = 8)) { put(r.u32(), r.u32()) } }
        File(path, size, attributes)
    }
    val slotFree = r.u8() != 0
    val speed = r.u32().coerceAtLeast(0)
    val queue = r.u32().coerceAtLeast(0)
    val results = files.asSequence()
        .filter { it.size in 1..MAX_FILE_BYTES && safeAudioFileName(it.path) != null }
        .take(MAX_RESULTS_PER_PEER)
        .map {
            SearchResult(
                user, it.path, it.size,
                bitrate = it.attributes[0] ?: 0,
                seconds = it.attributes[1] ?: 0,
                sampleRate = it.attributes[4] ?: 0,
                bitDepth = it.attributes[5] ?: 0,
                slotFree, speed, queue,
            )
        }
        .toList()
    return PeerResults(token, results)
}

/**
 * True if a file's first bytes match a format Kiku plays, whatever its name claims.
 * shortcut: an MP3 with junk before its first frame is refused; scan further in if real files turn up like that.
 */
internal fun looksLikeAudio(header: ByteArray): Boolean {
    fun has(text: String, at: Int = 0) =
        header.size >= at + text.length && text.indices.all { header[at + it] == text[it].code.toByte() }
    val mpegSync = header.size >= 2 && header[0] == 0xFF.toByte() && header[1].toInt() and 0xE0 == 0xE0
    return mpegSync || has("ID3") || has("fLaC") || has("OggS") || has("ADIF") || has("ftyp", 4) || (has("RIFF") && has("WAVE", 8))
}

/** Peers are strangers on the internet. Refusing anything else stops a bad message pointing Kiku at the person's router or devices. */
internal fun isPublicAddress(ip: InetAddress) =
    !(ip.isAnyLocalAddress || ip.isLoopbackAddress || ip.isLinkLocalAddress || ip.isSiteLocalAddress || ip.isMulticastAddress)

internal fun normalized(text: String) = text.lowercase().replace(NOT_A_WORD, " ").trim()

/**
 * What a search sends. People's apps only answer when every word is in a file's path, so the extras file names rarely
 * carry (brackets, "feat.", punctuation, "the" and "and", which can be "&") only lose results.
 */
internal fun networkQuery(text: String) = normalized(text.replace(BRACKETS, " ").replace(FEATURING, " "))
    .split(' ')
    .filter { it.length > 1 && it !in FILLER_WORDS }
    .joinToString(" ")
    .ifEmpty { text.trim() }

/** The second try when nothing has every word: without the first one, usually the artist, whose spelling varies most. */
internal fun fewerWords(query: String) = query.split(' ').drop(1).joinToString(" ").ifEmpty { null }

/** A safe local name for a remote path, or null if it isn't audio. Peers choose these names: never trust their folders. */
internal fun safeAudioFileName(remotePath: String): String? {
    val name = cleanFileName(readable(remotePath).substringAfterLast('\\').substringAfterLast('/')).trimStart('.')
    val extension = name.substringAfterLast('.', "").lowercase()
    val base = name.substringBeforeLast('.', "").trim()
    if (extension !in AUDIO_EXTENSIONS || base.isEmpty()) return null
    return "${base.take(120).trim()}.$extension"
}

// ---------- Sharing: what's offered, and how it's described to the network ----------

/** A file offered to others. Its [path] is the only name peers ever see, so nothing about the phone's folders gets out. */
internal class SharedFile(val file: File, val size: Long = file.length()) {
    val name: String = String(file.name.toByteArray(), RAW)
    val path = "$SHARE_FOLDER\\$name"
    val words = normalized(file.name).split(' ').toSet()
}

/** The network's search rules: every word must be there, "-word" must not be, and "*ending" matches the end of a word. */
internal class NetworkSearch(query: String) {
    private class Term(text: String) {
        val excluded = text.startsWith('-')
        val ending = text.trimStart('-').startsWith('*')
        val parts = normalized(text).split(' ')
        fun isIn(words: Set<String>) = if (ending) words.any { it.endsWith(parts.joinToString("")) } else parts.all { it in words }
    }

    private val terms = query.split(' ').filter { it.any(Char::isLetterOrDigit) }.map(::Term)

    fun matches(words: Set<String>) = terms.any { !it.excluded } && terms.all { it.isIn(words) != it.excluded }
}

// shortcut: listings carry no bitrate or length, so peers can't filter on them; add them from the library's tags if that matters.
private fun Out.fileEntry(name: String, size: Long) = u8(1).raw(name).u64(size).raw("").u32(0)

private fun Out.shareFolder(files: List<SharedFile>) = apply {
    raw(SHARE_FOLDER).u32(files.size)
    files.forEach { fileEntry(it.name, it.size) }
}

internal fun sharedListBody(files: List<SharedFile>) = Out().apply {
    u32(if (files.isEmpty()) 0 else 1)
    if (files.isNotEmpty()) shareFolder(files)
    u32(0) // always 0 in other clients
    u32(0) // no private folders
}.toByteArray()

internal fun folderContentsBody(token: Int, folder: String, files: List<SharedFile>) = Out().u32(token).raw(folder).apply {
    u32(if (folder == SHARE_FOLDER) 1 else 0)
    if (folder == SHARE_FOLDER) shareFolder(files)
}.toByteArray()

internal fun searchResultBody(me: String, token: Int, files: List<SharedFile>, slotFree: Boolean, speed: Int, queue: Int) =
    Out().str(me).u32(token).u32(files.size).apply {
        files.forEach { fileEntry(it.path, it.size) }
        u8(if (slotFree) 1 else 0).u32(speed).u32(queue).u32(0)
    }.toByteArray()

// ---------- Downloads ----------

enum class Stage { Connecting, Queued, Downloading, Done, Failed }

/** [forListening] is a song played as it arrives: it isn't saved to the library and goes once something else plays. */
class Download(first: SearchResult, val others: List<SearchResult> = emptyList(), val forListening: Boolean = false) {
    /** Whose copy this is. It changes if that person can't send it and someone else has the song. */
    var result by mutableStateOf(first)
    /** Every copy asked for so far, so the screen can follow the download and nobody gets asked twice. */
    var tried by mutableStateOf(setOf(first.key))
    var stage by mutableStateOf(Stage.Connecting)
    var note by mutableStateOf<String?>(null)
    var received by mutableLongStateOf(0L)
    var total by mutableLongStateOf(first.size)
    @Volatile var cancelled = false
    @Volatile var heardBack = false
    @Volatile var refused = false
    val active get() = !cancelled && stage != Stage.Done && stage != Stage.Failed

    fun fail(reason: String) {
        if (stage != Stage.Done) {
            stage = Stage.Failed
            note = reason
        }
    }
}

enum class Link { Offline, Connecting, Online, Rejected, Unreachable, SignedInElsewhere }

// ---------- Client ----------

object Soulseek {
    var account by mutableStateOf<String?>(null); private set
    var link by mutableStateOf(Link.Offline); private set
    var loginError by mutableStateOf<String?>(null); private set
    var searching by mutableStateOf(false); private set
    var lastQuery by mutableStateOf(""); private set
    var results by mutableStateOf<List<SearchResult>>(emptyList()); private set
    /** What Kiku searched for as well, when nothing had every word. */
    var alsoTried by mutableStateOf<String?>(null); private set
    val downloads = mutableStateListOf<Download>()
    /** The song being listened to from Online, before or without downloading it. */
    var listening by mutableStateOf<Download?>(null); private set
    /** Whether [listening] has had enough arrive to start playing. */
    var listenStarted by mutableStateOf(false); private set
    private var playsWhenAsked = 0
    /** Plays a song that's ready to listen to; set by the screen that holds the player, and called on the main thread. */
    @Volatile var onListenReady: ((Song) -> Unit)? = null
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val everyDownload get() = listOfNotNull(listening) + downloads
    /** Goes up whenever a finished download reaches the music library. */
    var libraryVersion by mutableIntStateOf(0); private set
    /** The person's choice. Off until they turn it on, and it only runs on a connection without data charges. */
    var sharing by mutableStateOf(false); private set
    /** False while sharing is switched on but waiting for Wi-Fi. */
    var shareRunning by mutableStateOf(false); private set
    var sharedCount by mutableIntStateOf(0); private set
    var sendingNow by mutableStateOf<String?>(null); private set

    private lateinit var app: Context
    private var endpoints = listOf("server.slsknet.org" to 2242, "server.slsknet.org" to 2416)
    private var allowPrivatePeers = false

    private val loginLock = Any()
    @Volatile private var server: Socket? = null
    @Volatile private var myName = ""
    @Volatile private var lastUsed = 0L
    @Volatile private var excludedPhrases = emptyList<String>()

    private val addressWaiters = ConcurrentHashMap<String, CompletableFuture<InetSocketAddress?>>()
    private val transfers = ConcurrentHashMap<Int, Download>()
    private val incoming = ConcurrentHashMap<String, SearchResult>()
    @Volatile private var incomingChanged = false
    @Volatile private var searchToken = 0
    @Volatile private var retryToken = 0
    @Volatile private var searchUntil = 0L
    private var lastSearchAt = 0L
    private val reconnecting = AtomicBoolean(false)

    private val shareLock = Any()
    @Volatile private var announced = 0
    @Volatile private var index = emptyList<SharedFile>()
    @Volatile private var indexedAt = 0L
    @Volatile private var lastSpeed = 0
    private class Upload(val user: String, val shared: SharedFile)
    private val uploadQueue = ArrayList<Upload>()
    private var uploaderRunning = false
    private val uploadReplies = ConcurrentHashMap<Int, CompletableFuture<Boolean>>()
    @Volatile private var uploadSocket: Socket? = null
    @Volatile private var parent: Socket? = null
    private val parentLock = Any()
    private val parentTries = AtomicInteger(0)
    private val stuckWrites by lazy {
        ScheduledThreadPoolExecutor(1) { work -> Thread(work).apply { isDaemon = true } }.apply { removeOnCancelPolicy = true }
    }

    /** Popular searches trigger hundreds of peers at once; past this limit the extras are simply declined. */
    private val searchPeers = ThreadPoolExecutor(48, 48, 20, TimeUnit.SECONDS, ArrayBlockingQueue(128)).apply {
        allowCoreThreadTimeOut(true)
    }
    @Volatile private var lastWarmUp = 0L

    fun attach(context: Context) {
        val firstTime = !::app.isInitialized
        app = context.applicationContext
        // Anything saved by an older version moves to encrypted storage. It can't be replaced: there's no password reset.
        prefs().getString("net_pass", null)?.let { old ->
            runCatching { prefs().edit().putString("net_pass_enc", Secrets.encrypt(old)).remove("net_pass").apply() }
        }
        account = prefs().getString("net_user", null)
        sharing = account != null && prefs().getBoolean("share_on", false)
        if (firstTime) {
            // Sharing pauses by itself on mobile data and picks up again back on Wi-Fi.
            app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = networkChanged()
                override fun onLost(network: Network) = networkChanged()
            })
            networkChanged()
        }
    }

    private fun networkChanged() {
        if (sharing) thread(isDaemon = true) { syncShare() }
    }

    /** Debug builds only: "host:port" of a local test server to use instead of the real network. */
    fun useServer(hostAndPort: String) {
        endpoints = listOf(hostAndPort.substringBefore(':') to hostAndPort.substringAfter(':').toInt())
        allowPrivatePeers = true
    }

    private fun prefs() = app.getSharedPreferences("kiku", Context.MODE_PRIVATE)

    // ----- Account and server connection -----

    /**
     * With no [password], Kiku makes a strong one and a free name becomes a new account: most people have no account and
     * shouldn't have to invent a password. A person still chooses the name, because the network's rules disallow
     * automatically created accounts. It's only saved once the server accepts it.
     */
    fun signIn(user: String, password: String?) {
        thread(isDaemon = true) {
            val secret = password ?: Secrets.newPassword()
            // Before signing in: a new account whose password can't be kept would be lost the moment Kiku closes.
            val sealed = runCatching { Secrets.encrypt(secret) }.getOrNull()
            if (sealed == null) {
                loginError = "This phone couldn't store your account safely."
            } else if (login(user, secret, creating = password == null)) {
                prefs().edit().putString("net_user", user).putString("net_pass_enc", sealed).apply()
                account = user
            }
        }
    }

    fun signOut() {
        switchSharing(false) // it was agreed to for this account: a new one gets asked again
        runCatching { server?.close() }
        prefs().edit().remove("net_user").remove("net_pass_enc").remove("net_pass").apply()
        account = null
        link = Link.Offline
        loginError = null
        results = emptyList()
        lastQuery = ""
    }

    /**
     * Signs in ahead of a search, as the Online page opens, so the search itself doesn't wait for it. Not after a refused
     * sign-in or when the account was taken over elsewhere, and at most every 30 seconds.
     */
    fun warmUp() {
        val now = System.nanoTime()
        if (server != null || account == null || !mayConnectAlone || now - lastWarmUp < 30_000_000_000L) return
        lastWarmUp = now
        lastUsed = now // the idle sign-out counts from here
        thread(isDaemon = true) { connect() }
    }

    private fun connect(): Boolean {
        if (server != null) return true
        val user = prefs().getString("net_user", null) ?: return false
        val password = prefs().getString("net_pass_enc", null)?.let(Secrets::decrypt) ?: prefs().getString("net_pass", null)
        if (password == null) {
            signOut() // the keystore lost its key, so this login can never work again
            return false
        }
        return login(user, password, creating = false)
    }

    private fun login(user: String, password: String, creating: Boolean): Boolean = synchronized(loginLock) {
        if (server != null) return true
        link = Link.Connecting
        loginError = null
        val socket = openServerSocket()
        if (socket == null) {
            link = Link.Unreachable
            return false
        }
        try {
            socket.soTimeout = 20_000
            socket.keepAlive = true
            val out = socket.getOutputStream()
            val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
            val checksum = MessageDigest.getInstance("MD5").digest((user + password).toByteArray())
                .joinToString("") { "%02x".format(it) }
            out.write(message(CODE_LOGIN) {
                str(user)
                str(password)
                u32(CLIENT_MAJOR)
                str(checksum)
                u32(CLIENT_MINOR)
            })
            val size = input.u32() - 4
            if (input.u32() != CODE_LOGIN || size !in 1..MAX_PEER_MESSAGE) throw IOException("unexpected login reply")
            val reply = In(input.bytes(size))
            if (reply.u8() != 1) {
                val reason = reply.str()
                loginError = loginMessage(reason, if (reply.remaining > 0) readable(reply.str()) else "", creating)
                link = Link.Rejected
                socket.close()
                return false
            }
            // We never accept connections, so this advertised port stays closed and peers fall back to asking us to dial.
            out.write(message(CODE_SET_PORT) { u32(2234) })
            out.write(message(CODE_SET_STATUS) { u32(2) })
            announced = if (sharingNow) shareIndex(fresh = true).size else 0
            out.write(message(CODE_SHARED_COUNTS) { u32(if (announced > 0) 1 else 0); u32(announced) })
            out.write(message(CODE_HAVE_NO_PARENT) { u8(1) })
            out.write(message(CODE_ACCEPT_CHILDREN) { u8(0) })
            myName = user
            server = socket
            lastUsed = System.nanoTime()
            link = Link.Online
            thread(isDaemon = true) { readServer(socket, input) }
            thread(isDaemon = true) { keepAlive(socket) }
            true
        } catch (e: Exception) {
            runCatching { socket.close() }
            link = Link.Unreachable
            false
        }
    }

    private fun loginMessage(reason: String, detail: String, creating: Boolean) = when (reason) {
        "INVALIDPASS" -> if (creating) "That name is taken. Try another." else "That name or password is wrong."
        "INVALIDUSERNAME" -> "That name isn't allowed. $detail".trim()
        "EMPTYPASSWORD" -> "Please enter a password."
        "SVRFULL" -> "The network is full right now. Try again soon."
        else -> "The network refused the sign-in ($reason)."
    }

    private fun openServerSocket(): Socket? {
        // A debug build with sharing on would sign in by itself at launch. Without a test server it must never reach the real network.
        if (BuildConfig.DEBUG && !allowPrivatePeers) return null
        for ((host, port) in endpoints) {
            try {
                return Socket().apply { connect(InetSocketAddress(host, port), 10_000) }
            } catch (_: IOException) {
                // try the next port
            }
        }
        return null
    }

    private fun send(bytes: ByteArray) {
        val socket = server ?: return // offline: whoever is waiting on the reply times out
        try {
            synchronized(socket) { socket.getOutputStream().write(bytes) }
        } catch (_: IOException) {
            runCatching { socket.close() } // wakes readServer, which cleans up
        }
    }

    private fun readServer(socket: Socket, input: DataInputStream) {
        var relogged = false
        try {
            socket.soTimeout = 5 * 60_000
            while (true) {
                val size = input.u32() - 4
                val code = input.u32()
                if (size !in 0..MAX_SERVER_MESSAGE) throw IOException("bad server message size")
                when (code) {
                    CODE_RELOGGED -> {
                        relogged = true
                        return
                    }
                    CODE_PEER_ADDRESS, CODE_CONNECT_TO_PEER, CODE_EXCLUDED_PHRASES, CODE_POSSIBLE_PARENTS, CODE_RESET_DISTRIBUTED, CODE_FILE_SEARCH ->
                        handleServer(code, In(input.bytes(size)))
                    else -> input.discard(size)
                }
            }
        } catch (_: Exception) {
            // dropped connection: handled below
        } finally {
            runCatching { socket.close() }
            if (server === socket) {
                server = null
                link = if (relogged) Link.SignedInElsewhere else Link.Offline
            }
            addressWaiters.values.forEach { it.complete(null) }
            runCatching { parent?.close() } // a new login starts the search tree over
            if (!relogged) stayConnected()
        }
    }

    /** Waiting downloads and sharing both depend on the server, the only way anyone can reach the phone. */
    private fun stayConnected() {
        if (!reconnecting.compareAndSet(false, true)) return
        try {
            while (server == null && (everyDownload.any { it.active } || (sharingNow && mayConnectAlone))) {
                Thread.sleep(30_000)
                connect()
            }
        } finally {
            reconnecting.set(false)
        }
    }

    /** A refused login won't fix itself, and taking the account back from another device isn't Kiku's call to make. */
    private val mayConnectAlone get() = link != Link.Rejected && link != Link.SignedInElsewhere

    private fun keepAlive(socket: Socket) {
        while (server === socket) {
            Thread.sleep(60_000)
            val idleMinutes = (System.nanoTime() - lastUsed) / 60_000_000_000L
            if (idleMinutes >= 10 && everyDownload.none { it.active } && !sharingNow) {
                runCatching { socket.close() } // don't sit online for no reason
                return
            }
            send(message(CODE_PING))
        }
    }

    private fun handleServer(code: Int, r: In) {
        when (code) {
            CODE_PEER_ADDRESS -> {
                val user = r.str()
                val ip = r.u32()
                val port = r.u32()
                val address = ipAddress(ip)
                addressWaiters.remove(user)?.complete(if (port == 0 || !mayDial(address)) null else InetSocketAddress(address, port))
            }
            CODE_CONNECT_TO_PEER -> {
                val user = r.str()
                val type = r.str()
                val ip = r.u32()
                val port = r.u32()
                val token = r.u32()
                onDialRequest(user, type, ipAddress(ip), port, token)
            }
            CODE_EXCLUDED_PHRASES -> excludedPhrases = List(r.count(minItemBytes = 4)) { readable(r.str()).lowercase() }
            CODE_POSSIBLE_PARENTS -> {
                val offers = List(r.count(minItemBytes = 12)) {
                    r.str()
                    ipAddress(r.u32()) to r.u32()
                }.take(10)
                if (sharingNow && parent == null) tryParents(offers)
            }
            CODE_RESET_DISTRIBUTED -> runCatching { parent?.close() }
            CODE_FILE_SEARCH -> {
                val user = r.str()
                val token = r.u32()
                onNetworkSearch(user, token, r.str())
            }
        }
    }

    private fun ipAddress(ip: Int) = InetAddress.getByAddress(
        byteArrayOf((ip ushr 24).toByte(), (ip ushr 16).toByte(), (ip ushr 8).toByte(), ip.toByte())
    )

    private fun mayDial(ip: InetAddress) = allowPrivatePeers || isPublicAddress(ip)

    private fun declineDial(token: Int, user: String) = send(message(CODE_CANT_CONNECT) { u32(token); raw(user) })

    private fun hasActiveDownload(user: String) = everyDownload.any { it.active && it.result.user == user }

    /** The server says a peer wants to reach us. We only dial for a search or download of ours, or when sharing is on. */
    private fun onDialRequest(user: String, type: String, ip: InetAddress, port: Int, token: Int) {
        val forDownload = hasActiveDownload(user)
        when {
            !mayDial(ip) -> declineDial(token, user)
            type == "F" && forDownload -> thread(isDaemon = true) { receiveFile(user, ip, port, token) }
            type == "P" && forDownload -> thread(isDaemon = true) { answerPeer(user, ip, port, token) }
            // Someone answering a search is waiting for us right now, so one who can't be reached in 3 seconds won't be.
            type == "P" && (System.nanoTime() < searchUntil || sharingNow) -> try {
                searchPeers.execute { answerPeer(user, ip, port, token, connectMs = 3_000) }
            } catch (_: RejectedExecutionException) {
                declineDial(token, user)
            }
            else -> declineDial(token, user)
        }
    }

    private fun dial(address: InetSocketAddress, connectMs: Int = 6_000) = Socket().apply {
        soTimeout = 20_000
        connect(address, connectMs)
    }

    private fun answerPeer(user: String, ip: InetAddress, port: Int, token: Int, connectMs: Int = 6_000) {
        val socket = try {
            dial(InetSocketAddress(ip, port), connectMs)
        } catch (_: IOException) {
            declineDial(token, user)
            return
        }
        runCatching { // a misbehaving peer only ever costs its own connection
            socket.use {
                it.getOutputStream().write(pierceFirewall(token))
                talkToPeer(user, it)
            }
        }
    }

    private fun talkToPeer(user: String, socket: Socket) {
        val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
        while (true) {
            val size = input.u32() - 4
            val code = input.u32()
            if (size !in 0..MAX_PEER_MESSAGE) return
            // Only search results are ever big. Setting aside megabytes for anything else, on a stranger's say-so, would be a free way to exhaust memory.
            if (size > MAX_SMALL_MESSAGE && code != PEER_SEARCH_RESPONSE) {
                input.discard(size)
                continue
            }
            when (code) {
                PEER_SEARCH_RESPONSE -> {
                    addResults(input.bytes(size), user)
                    if (!hasActiveDownload(user)) return // done with this peer: free the slot
                }
                PEER_TRANSFER_REQUEST -> onTransferRequest(user, In(input.bytes(size)), socket)
                PEER_QUEUE_PLACE -> {
                    val r = In(input.bytes(size))
                    findDownload(user, r.str())?.let {
                        it.heardBack = true
                        it.note = "Number ${r.u32()} in line"
                    }
                }
                PEER_UPLOAD_FAILED -> findDownload(user, In(input.bytes(size)).str())?.let { moveOn(it, "The upload stopped. Tap to try again.") }
                PEER_UPLOAD_DENIED -> {
                    val r = In(input.bytes(size))
                    findDownload(user, r.str())?.let {
                        it.refused = true
                        moveOn(it, "The uploader declined: ${readable(r.str())}")
                    }
                }
                PEER_TRANSFER_RESPONSE -> {
                    val r = In(input.bytes(size))
                    uploadReplies[r.u32()]?.complete(r.u8() != 0)
                }
                PEER_GET_SHARED_LIST -> {
                    input.discard(size)
                    if (sharingNow) socket.writeOrDrop(message(PEER_SHARED_LIST) { blob(deflate(sharedListBody(shareIndex()))) })
                }
                PEER_FOLDER_REQUEST -> {
                    val r = In(input.bytes(size))
                    val token = r.u32()
                    val folder = r.str()
                    if (sharingNow) socket.writeOrDrop(message(PEER_FOLDER_CONTENTS) { blob(deflate(folderContentsBody(token, folder, shareIndex()))) })
                }
                PEER_USER_INFO_REQUEST -> {
                    input.discard(size)
                    if (sharingNow) socket.writeOrDrop(message(PEER_USER_INFO) {
                        str("")
                        u8(0) // no picture
                        u32(1)
                        u32(synchronized(uploadQueue) { uploadQueue.size })
                        u8(if (sendingNow == null) 1 else 0)
                    })
                }
                PEER_QUEUE_UPLOAD -> onQueueUpload(user, In(input.bytes(size)).str(), socket)
                PEER_QUEUE_PLACE_REQUEST -> {
                    val path = In(input.bytes(size)).str()
                    val place = synchronized(uploadQueue) { uploadQueue.indexOfFirst { it.user == user && it.shared.path == path } + 1 }
                    if (place > 0) socket.writeOrDrop(message(PEER_QUEUE_PLACE) { raw(path); u32(place) })
                }
                else -> input.discard(size)
            }
        }
    }

    private fun findDownload(user: String, path: String) =
        everyDownload.firstOrNull { it.active && it.result.user == user && it.result.path == path }

    // ----- Searching -----

    fun search(query: String) {
        val text = query.trim()
        val now = System.nanoTime()
        if (text.isEmpty() || now - lastSearchAt < 2_000_000_000L) return // be gentle with a shared network
        lastSearchAt = now
        lastUsed = now
        val token = Random.nextInt(1, Int.MAX_VALUE)
        searchToken = token
        retryToken = 0
        incoming.clear()
        results = emptyList()
        lastQuery = text
        alsoTried = null
        searching = true
        searchUntil = now + 45_000_000_000L // some people's apps take a while to answer
        val words = networkQuery(text)
        thread(isDaemon = true) {
            if (!connect()) {
                searching = false
                return@thread
            }
            send(message(CODE_FILE_SEARCH) {
                u32(token)
                str(words)
            })
            val sent = System.nanoTime()
            var lastNews = sent
            var retried = false
            // Answers trickle in from many peers: refresh in batches so the list doesn't thrash.
            while (searchToken == token && System.nanoTime() < searchUntil) {
                Thread.sleep(400)
                val time = System.nanoTime()
                if (publishResults()) lastNews = time
                // "Still looking" ends once answers dry up, or after 20 seconds. Latecomers still join the list until the end.
                if (searching && (time - sent > 20_000_000_000L || (incoming.isNotEmpty() && time - lastNews > 5_000_000_000L))) searching = false
                if (!retried && incoming.isEmpty() && time - sent > 8_000_000_000L) {
                    retried = true
                    fewerWords(words)?.let { fewer ->
                        val second = Random.nextInt(1, Int.MAX_VALUE)
                        retryToken = second
                        alsoTried = fewer
                        send(message(CODE_FILE_SEARCH) {
                            u32(second)
                            str(fewer)
                        })
                    }
                }
            }
            if (searchToken == token) {
                publishResults()
                searching = false
            }
        }
    }

    private fun addResults(compressed: ByteArray, user: String) {
        val response = parseSearchResponse(compressed, user)
        if (response.token != searchToken && (retryToken == 0 || response.token != retryToken)) return
        for (result in response.results) {
            if (incoming.size >= MAX_RESULTS) return
            // The network publishes phrases that must not appear in search results.
            val path = readable(result.path).lowercase()
            if (excludedPhrases.none { it in path }) {
                incoming[result.key] = result
                incomingChanged = true
            }
        }
    }

    /** True when there was anything new to show. */
    private fun publishResults(): Boolean {
        if (!incomingChanged) return false
        incomingChanged = false
        results = incoming.values.sortedWith(BEST_FIRST)
        return true
    }

    // ----- Downloading -----

    // shortcut: downloads run in the app's process, so Android may stop them if the app sits in the background with
    // no music playing; move them to a foreground service if long background downloads matter.
    fun download(results: List<SearchResult>) {
        lastUsed = System.nanoTime()
        // A whole album from one person shares one connection: the protocol allows only one per peer.
        results.groupBy { it.user }.values.forEach { files ->
            val batch = synchronized(downloads) {
                files.mapNotNull { result ->
                    val existing = downloadOf(result)
                    if (existing?.active == true || existing?.stage == Stage.Done) return@mapNotNull null
                    if (existing != null) downloads.remove(existing)
                    Download(result, otherSources(result, this.results)).also { downloads.add(0, it) }
                }
            }
            if (batch.isNotEmpty()) thread(isDaemon = true) { requestFiles(batch) }
        }
    }

    /** This copy's download, even if it has since moved on to someone else's copy. */
    fun downloadOf(result: SearchResult) = downloads.firstOrNull { result.key in it.tried }

    /**
     * One person not sending a song isn't the end of it: someone else usually has it. A null [reason] means they've only
     * gone quiet, which isn't a refusal, so with nobody else to ask it keeps waiting for them.
     */
    private fun moveOn(download: Download, reason: String?) {
        val next = synchronized(downloads) {
            if (!download.active) return
            // Results still arriving count too: more people may have answered since the download started.
            otherSources(download.result, download.others + results).firstOrNull { other -> downloads.none { other.key in it.tried } }?.also {
                partFile(download).delete() // half of one person's copy can't be finished from another's
                download.result = it
                download.tried += it.key
            }
        }
        if (next == null) {
            if (reason != null) {
                val shareBack = if (download.refused && !sharing) " Some people only send to those who share back: you can turn that on in Settings." else ""
                download.fail((if (download.tried.size > 1) "Nobody who has this could send it. Tap to try again." else reason) + shareBack)
            }
            return
        }
        download.heardBack = false
        download.stage = Stage.Connecting
        download.note = "Trying another source…"
        download.received = 0
        download.total = next.size
        // shortcut: a whole album moving on opens one connection per song, not one per person; group them if peers object.
        thread(isDaemon = true) { requestFiles(listOf(download)) }
    }

    fun cancel(download: Download) {
        download.cancelled = true
        downloads.remove(download)
        partFile(download).delete()
    }

    /**
     * Plays [result] as it arrives, without adding it to the library. What's playing now carries on until enough has
     * come in to start, unless the person plays something else first.
     */
    fun listen(result: SearchResult) {
        stopListening()
        // Songs listened to before. One the player still has open stays readable until it's closed.
        File(app.cacheDir, "downloads").listFiles { file -> ".listen." in file.name }?.forEach { it.delete() }
        lastUsed = System.nanoTime()
        val download = Download(result, otherSources(result, results), forListening = true)
        synchronized(downloads) {
            listenStarted = false
            playsWhenAsked = playsStarted
            listening = download
        }
        thread(isDaemon = true) { requestFiles(listOf(download)) }
    }

    fun stopListening() {
        val download = synchronized(downloads) { listening.also { listening = null; listenStarted = false } } ?: return
        cancel(download)
    }

    /** Starts the song once there's enough to play without stalling: a few seconds of most files, or all of a small one. */
    private fun startListening(download: Download, received: Long) {
        if (received < minOf(LISTEN_AFTER_BYTES, download.total)) return
        val start = synchronized(downloads) {
            if (listening !== download || listenStarted) return
            listenStarted = true
            playsStarted == playsWhenAsked
        }
        if (!start) return stopListening() // the person has moved on to other music
        val result = download.result
        val song = FreeMusic.asSongs(listOf(FreeTrack(
            key = "listen:${result.key}",
            title = result.title.ifEmpty { result.fileName },
            artist = result.artist.ifEmpty { UNKNOWN_ARTIST },
            album = result.album,
            durationMs = result.seconds * 1000L,
            streamUrl = Uri.Builder().scheme(LISTEN_SCHEME).path(partFile(download).path).build().toString(),
            artUrl = null,
            source = "Shared by ${result.uploader}",
        ))).first()
        main.post { onListenReady?.invoke(song) ?: stopListening() }
    }

    /** The song listened to whose file is at [path], for the player reading it as it grows. */
    internal fun arriving(path: String): Download? = listening?.takeIf { partFile(it).path == path }

    private fun peerAddress(user: String): InetSocketAddress? {
        val mine = CompletableFuture<InetSocketAddress?>()
        val reply = addressWaiters.putIfAbsent(user, mine) ?: mine.also { send(message(CODE_PEER_ADDRESS) { raw(user) }) }
        return runCatching { reply.get(10, TimeUnit.SECONDS) }.getOrNull().also { addressWaiters.remove(user, reply) }
    }

    private fun requestFiles(batch: List<Download>) {
        val user = batch.first().result.user
        // Our own connection is the problem here, so nobody else could send it either.
        if (!connect()) return batch.forEach { it.fail("Couldn't reach the network. Tap to try again.") }
        val address = peerAddress(user) ?: return batch.forEach { moveOn(it, "The uploader is offline. Tap to try again.") }
        val socket = try {
            dial(address)
        } catch (_: IOException) {
            return batch.forEach { moveOn(it, "Couldn't reach the uploader. Tap to try again.") }
        }
        // If the line goes quiet the peer can still start the transfer later by asking the server to have us dial.
        runCatching {
            socket.use {
                val out = it.getOutputStream()
                out.write(peerInit(myName))
                for (download in batch) {
                    out.write(message(PEER_QUEUE_UPLOAD) { raw(download.result.path) })
                    out.write(message(PEER_QUEUE_PLACE_REQUEST) { raw(download.result.path) })
                    if (download.stage == Stage.Connecting) download.stage = Stage.Queued
                }
                talkToPeer(user, it)
            }
        }
        // Some people block others without a word. Silence isn't a refusal, but someone else may simply send it.
        batch.filter { it.stage == Stage.Queued && !it.heardBack && it.result.user == user }.forEach { moveOn(it, null) }
    }

    private fun onTransferRequest(user: String, r: In, socket: Socket) {
        val direction = r.u32()
        val token = r.u32()
        val download = findDownload(user, r.str())
        if (direction == 1 && download != null) {
            val size = r.u64()
            if (size in 1..MAX_FILE_BYTES) {
                download.heardBack = true
                download.total = size
                transfers[token] = download
                socket.writeOrDrop(message(PEER_TRANSFER_RESPONSE) {
                    u32(token)
                    u8(1)
                })
                return
            }
        }
        socket.writeOrDrop(message(PEER_TRANSFER_RESPONSE) {
            u32(token)
            u8(0)
            str("Cancelled")
        })
    }

    // A song listened to keeps its own ending, which tells the player what kind of file it is before it has all of it.
    private fun partFile(download: Download) = File(app.cacheDir, "downloads").apply { mkdirs() }.resolve(
        "${download.result.key.hashCode()}." + if (download.forListening) "listen.${download.result.extension}" else "part",
    )

    private fun receiveFile(user: String, ip: InetAddress, port: Int, dialToken: Int) {
        val socket = try {
            dial(InetSocketAddress(ip, port))
        } catch (_: IOException) {
            declineDial(dialToken, user)
            return
        }
        var download: Download? = null
        try {
            socket.use {
                it.soTimeout = 30_000
                val out = it.getOutputStream()
                out.write(pierceFirewall(dialToken))
                val input = DataInputStream(BufferedInputStream(it.getInputStream(), 64 * 1024))
                // Only a transfer we agreed to, from the person we agreed it with, gets to write anything.
                val current = transfers.remove(input.u32())?.takeIf { d -> d.active && d.result.user == user } ?: return
                download = current
                val part = partFile(current)
                if (part.length() > current.total) part.delete()
                val offset = part.length() // anything already here from an interrupted attempt is kept
                out.write(Out().u64(offset).toByteArray())
                current.stage = Stage.Downloading
                current.note = null
                current.received = offset
                FileOutputStream(part, true).use { file -> copyFile(input, file, current, offset) }
                when {
                    current.cancelled -> Unit
                    current.forListening -> {
                        current.received = current.total
                        current.stage = Stage.Done
                        startListening(current, current.total)
                    }
                    else -> saveToLibrary(current, part)
                }
            }
        } catch (_: Exception) {
            download?.fail("The connection dropped. Tap to resume.")
        }
    }

    private fun copyFile(input: DataInputStream, file: FileOutputStream, download: Download, offset: Long) {
        val chunk = ByteArray(64 * 1024)
        var got = offset
        var lastUpdate = 0L
        // Stops at the agreed size, whatever the peer tries to send.
        while (got < download.total && !download.cancelled) {
            val count = input.read(chunk, 0, min(chunk.size.toLong(), download.total - got).toInt())
            if (count < 0) throw EOFException()
            file.write(chunk, 0, count)
            got += count
            val now = System.nanoTime()
            if (now - lastUpdate > 150_000_000L) {
                download.received = got
                lastUpdate = now
                if (download.forListening) startListening(download, got)
            }
        }
    }

    private fun saveToLibrary(download: Download, part: File) {
        val name = safeAudioFileName(download.result.path) ?: return download.fail("That file can't be saved.")
        try {
            // The name is whatever the sender says it is, so look at what the file really contains before keeping it.
            val header = ByteArray(12)
            val read = part.inputStream().use { it.read(header) }
            if (!looksLikeAudio(header.copyOf(read.coerceAtLeast(0))) || !holdsRealAudio(part)) {
                part.delete()
                return moveOn(download, "That file isn't really music, so it wasn't saved.")
            }
            val folder = downloadsFolder().apply { mkdirs() }
            var target = File(folder, name)
            var copy = 1
            while (target.exists()) target = File(folder, "${name.substringBeforeLast('.')} (${copy++}).${name.substringAfterLast('.')}")
            part.copyTo(target)
            part.delete()
            download.received = download.total
            download.stage = Stage.Done
            MediaScannerConnection.scanFile(app, arrayOf(target.path), null) { _, _ -> libraryVersion++ }
            indexedAt = 0
            if (sharing) syncShare()
        } catch (_: IOException) {
            download.fail("Couldn't save the file. Is the phone full?")
        }
    }

    /** First bytes are easy to fake, so Android's own media parser has to find real audio inside too. This isn't a virus scan. */
    private fun holdsRealAudio(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.path)
            (0 until extractor.trackCount).any { track ->
                extractor.getTrackFormat(track).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true && run {
                    extractor.selectTrack(track)
                    extractor.sampleTrackIndex == track && extractor.sampleSize > 0
                }
            }
        } catch (_: Exception) {
            false
        } finally {
            extractor.release()
        }
    }

    private fun downloadsFolder() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Kiku")

    // ----- Sharing -----
    //
    // Still no listening socket: peers ask the server to have us dial them, and we dial out to deliver a file. So people
    // whose own connection accepts nothing can't receive from a phone, which is the price of keeping every door closed.

    private val sharingNow get() = sharing && !app.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    fun switchSharing(on: Boolean) {
        sharing = on
        prefs().edit().putBoolean("share_on", on).apply()
        indexedAt = 0
        thread(isDaemon = true) { syncShare() }
    }

    /** Brings what the network is told, and what's running, into line with the switch and the current connection. */
    private fun syncShare(): Unit = synchronized(shareLock) {
        val on = sharingNow
        if (!on && shareRunning) {
            synchronized(uploadQueue) { uploadQueue.clear() }
            runCatching { uploadSocket?.close() }
            runCatching { parent?.close() }
        }
        val wasRunning = shareRunning
        shareRunning = on
        if (on && mayConnectAlone && !connect()) {
            thread(isDaemon = true) { stayConnected() }
            return
        }
        val count = if (on) shareIndex().size else 0
        sharedCount = count
        if (count != announced) {
            announced = count
            send(message(CODE_SHARED_COUNTS) { u32(if (count > 0) 1 else 0); u32(count) })
        }
        if (on && !wasRunning && parent == null) send(message(CODE_HAVE_NO_PARENT) { u8(1) })
    }

    /** Only what Kiku itself downloaded, never the rest of the phone. */
    private fun shareIndex(fresh: Boolean = false): List<SharedFile> {
        val now = System.nanoTime()
        if (fresh || indexedAt == 0L || now - indexedAt > 60_000_000_000L) {
            index = downloadsFolder().listFiles().orEmpty()
                .filter { it.isFile && it.length() > 0 && it.extension.lowercase() in AUDIO_EXTENSIONS }
                .sortedBy { it.name }
                .map { SharedFile(it) }
            indexedAt = now
        }
        return index
    }

    /** Sockets have no write timeout, so a peer that stops reading would otherwise hold this thread for ever. */
    private fun Socket.writeOrDrop(bytes: ByteArray, count: Int = bytes.size) {
        val guard = stuckWrites.schedule({ runCatching { close() } }, 60, TimeUnit.SECONDS)
        try {
            val out = getOutputStream()
            synchronized(out) { out.write(bytes, 0, count) }
        } finally {
            guard.cancel(false)
        }
    }

    /** What a peer asks for is only ever compared with the list Kiku gave out. It's never opened as a path. */
    private fun onQueueUpload(user: String, path: String, socket: Socket) {
        val shared = if (sharingNow) shareIndex().firstOrNull { it.path == path && it.file.isFile } else null
        if (shared == null) return socket.writeOrDrop(message(PEER_UPLOAD_DENIED) { raw(path); str("File not shared.") })
        val place = synchronized(uploadQueue) {
            val waiting = uploadQueue.indexOfFirst { it.user == user && it.shared.path == path }
            when {
                waiting >= 0 -> waiting + 1
                uploadQueue.size >= MAX_UPLOAD_QUEUE || uploadQueue.count { it.user == user } >= MAX_UPLOADS_PER_PERSON -> 0
                else -> {
                    uploadQueue.add(Upload(user, shared))
                    if (!uploaderRunning) {
                        uploaderRunning = true
                        thread(isDaemon = true) { runUploads() }
                    }
                    uploadQueue.size
                }
            }
        }
        socket.writeOrDrop(
            if (place == 0) message(PEER_UPLOAD_DENIED) { raw(path); str("Too many files") }
            else message(PEER_QUEUE_PLACE) { raw(path); u32(place) }
        )
    }

    /** One at a time, however many people are waiting: this is a phone. */
    private fun runUploads() {
        while (true) {
            val next = synchronized(uploadQueue) {
                uploadQueue.firstOrNull() ?: run {
                    uploaderRunning = false
                    return
                }
            }
            runCatching { upload(next) }
            synchronized(uploadQueue) { uploadQueue.remove(next) }
        }
    }

    private fun upload(item: Upload) {
        val address = peerAddress(item.user) ?: return
        val token = Random.nextInt(1, Int.MAX_VALUE)
        val answer = CompletableFuture<Boolean>()
        uploadReplies[token] = answer
        val talk = dial(address)
        thread(isDaemon = true) { runCatching { talk.use { talkToPeer(item.user, it) } } }
        try {
            talk.writeOrDrop(peerInit(myName))
            talk.writeOrDrop(message(PEER_TRANSFER_REQUEST) { u32(1); u32(token); raw(item.shared.path); u64(item.shared.size) })
            if (answer.get(60, TimeUnit.SECONDS)) sendFile(item, address, token)
        } catch (_: Exception) {
            runCatching { talk.writeOrDrop(message(PEER_UPLOAD_FAILED) { raw(item.shared.path) }) }
        } finally {
            uploadReplies.remove(token)
        }
    }

    private fun sendFile(item: Upload, address: InetSocketAddress, token: Int) {
        dial(address).use { socket ->
            uploadSocket = socket
            socket.soTimeout = 30_000
            socket.writeOrDrop(peerInit(myName, "F"))
            socket.writeOrDrop(Out().u32(token).toByteArray())
            val size = item.shared.size
            val offset = java.lang.Long.reverseBytes(DataInputStream(socket.getInputStream()).readLong())
            if (offset !in 0..size) throw IOException("bad offset") // also the -1 that old clients send
            val started = System.nanoTime()
            sendingNow = item.shared.file.nameWithoutExtension
            try {
                item.shared.file.inputStream().use { file ->
                    var toSkip = offset
                    while (toSkip > 0) toSkip -= file.skip(toSkip).also { if (it <= 0) throw EOFException() }
                    val chunk = ByteArray(64 * 1024)
                    var sent = offset
                    while (sent < size) {
                        if (System.nanoTime() - started > MAX_UPLOAD_NANOS) throw IOException("too slow") // one person can't hold the only slot
                        val count = file.read(chunk, 0, min(chunk.size.toLong(), size - sent).toInt())
                        if (count < 0) throw EOFException()
                        socket.writeOrDrop(chunk, count)
                        sent += count
                    }
                }
            } finally {
                sendingNow = null
            }
            val seconds = ((System.nanoTime() - started) / 1_000_000_000L).coerceAtLeast(1)
            lastSpeed = ((size - offset) / seconds).toInt()
            send(message(CODE_SEND_UPLOAD_SPEED) { u32(lastSpeed) })
            runCatching { socket.getInputStream().read() } // the downloader closes first once it has everything
        }
    }

    /** Joins the network's search tree as a leaf, so searches can find what's shared. The first offer to send a search stays. */
    private fun tryParents(offers: List<Pair<InetAddress, Int>>) {
        if (!parentTries.compareAndSet(0, offers.size)) return
        offers.forEach { (ip, port) ->
            thread(isDaemon = true) {
                runCatching { listenToParent(ip, port) }
                if (parentTries.decrementAndGet() == 0 && parent == null && sharingNow) {
                    Thread.sleep(60_000) // nobody stayed: ask for more, gently
                    send(message(CODE_HAVE_NO_PARENT) { u8(1) })
                }
            }
        }
    }

    private fun listenToParent(ip: InetAddress, port: Int) {
        if (!mayDial(ip)) return
        dial(InetSocketAddress(ip, port)).use { socket ->
            socket.writeOrDrop(peerInit(myName, "D"))
            val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
            var level = -1
            var root: String? = null
            try {
                while (shareRunning && (parent == null || parent === socket)) {
                    val size = input.u32()
                    if (size !in 1..MAX_PEER_MESSAGE) return
                    val r = In(input.bytes(size))
                    when (r.u8()) {
                        DISTRIB_BRANCH_LEVEL -> level = r.u32()
                        DISTRIB_BRANCH_ROOT -> root = r.str()
                        DISTRIB_SEARCH -> {
                            r.u32()
                            val user = r.str()
                            val token = r.u32()
                            val query = r.str()
                            if (adoptParent(socket, level, root)) onNetworkSearch(user, token, query)
                        }
                    }
                }
            } finally {
                if (parent === socket) {
                    parent = null
                    send(message(CODE_HAVE_NO_PARENT) { u8(1) })
                    send(message(CODE_BRANCH_ROOT) { str(myName) })
                    send(message(CODE_BRANCH_LEVEL) { u32(0) })
                }
            }
        }
    }

    private fun adoptParent(socket: Socket, level: Int, root: String?): Boolean = synchronized(parentLock) {
        if (parent != null) return parent === socket
        if (level < 0 || root == null) return false
        parent = socket
        socket.soTimeout = 5 * 60_000
        send(message(CODE_HAVE_NO_PARENT) { u8(0) })
        send(message(CODE_BRANCH_ROOT) { raw(root) })
        send(message(CODE_BRANCH_LEVEL) { u32(level + 1) })
        true
    }

    private fun onNetworkSearch(user: String, token: Int, query: String) {
        if (!shareRunning || user == myName) return
        val search = NetworkSearch(readable(query))
        val hits = shareIndex().asSequence()
            .filter { file -> search.matches(file.words) && excludedPhrases.none { it in file.file.name.lowercase() } }
            .take(MAX_RESULTS_PER_PEER)
            .toList()
        if (hits.isEmpty()) return
        try {
            searchPeers.execute { runCatching { sendResults(user, token, hits) } }
        } catch (_: RejectedExecutionException) {
            // too busy: this search simply goes unanswered
        }
    }

    private fun sendResults(user: String, token: Int, hits: List<SharedFile>) {
        val address = peerAddress(user) ?: return
        dial(address).use { socket ->
            socket.writeOrDrop(peerInit(myName))
            val waiting = synchronized(uploadQueue) { uploadQueue.size }
            socket.writeOrDrop(message(PEER_SEARCH_RESPONSE) { blob(deflate(searchResultBody(myName, token, hits, waiting == 0, lastSpeed, waiting))) })
            talkToPeer(user, socket) // they often ask for the file straight away, on this same connection
        }
    }
}
