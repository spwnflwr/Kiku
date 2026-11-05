package com.kiku.player

import android.content.Context
import android.media.MediaScannerConnection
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
import java.io.OutputStream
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
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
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
 * It only downloads: nothing on the phone is ever shared.
 */

// The documentation reserves major version 177 for new clients; never reuse another client's numbers.
private const val CLIENT_MAJOR = 177
private const val CLIENT_MINOR = 19273

private const val MAX_SERVER_MESSAGE = 16 shl 20
private const val MAX_PEER_MESSAGE = 4 shl 20
private const val MAX_INFLATED_RESULTS = 8 shl 20
private const val MAX_RESULTS_PER_PEER = 25
private const val MAX_RESULTS = 400
private const val MAX_FILE_BYTES = 4L shl 30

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
private const val CODE_EXCLUDED_PHRASES = 160
private const val CODE_CANT_CONNECT = 1001

private const val PEER_SEARCH_RESPONSE = 9
private const val PEER_TRANSFER_REQUEST = 40
private const val PEER_TRANSFER_RESPONSE = 41
private const val PEER_QUEUE_UPLOAD = 43
private const val PEER_QUEUE_PLACE = 44
private const val PEER_UPLOAD_FAILED = 46
private const val PEER_UPLOAD_DENIED = 50
private const val PEER_QUEUE_PLACE_REQUEST = 51

/** Bytes map one-to-one to chars, so remote paths survive a round trip: peers match them byte for byte. */
private val RAW: Charset = Charsets.ISO_8859_1

private val AUDIO_EXTENSIONS = setOf("mp3", "flac", "m4a", "aac", "ogg", "opus", "wav")
private val LOSSLESS_EXTENSIONS = setOf("flac", "wav")
private val TRACK_NUMBER = Regex("""^\d{1,3}[ ._-]+""")
private val BRACKETS = Regex("""\s*[(\[{].*?[)\]}]""")
private val NOT_A_WORD = Regex("""[^\p{L}\p{N}]+""")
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

private fun peerInit(user: String): ByteArray {
    val payload = Out().u8(1).str(user).str("P").u32(0).toByteArray()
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

/** A safe local name for a remote path, or null if it isn't audio. Peers choose these names: never trust their folders. */
internal fun safeAudioFileName(remotePath: String): String? {
    val name = cleanFileName(readable(remotePath).substringAfterLast('\\').substringAfterLast('/')).trimStart('.')
    val extension = name.substringAfterLast('.', "").lowercase()
    val base = name.substringBeforeLast('.', "").trim()
    if (extension !in AUDIO_EXTENSIONS || base.isEmpty()) return null
    return "${base.take(120).trim()}.$extension"
}

// ---------- Downloads ----------

enum class Stage { Connecting, Queued, Downloading, Done, Failed }

class Download(val result: SearchResult) {
    var stage by mutableStateOf(Stage.Connecting)
    var note by mutableStateOf<String?>(null)
    var received by mutableLongStateOf(0L)
    var total by mutableLongStateOf(result.size)
    @Volatile var cancelled = false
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
    val downloads = mutableStateListOf<Download>()
    /** Goes up whenever a finished download reaches the music library. */
    var libraryVersion by mutableIntStateOf(0); private set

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
    @Volatile private var searchUntil = 0L
    private var lastSearchAt = 0L

    /** Popular searches trigger hundreds of peers at once; past this limit the extras are simply declined. */
    private val searchPeers = ThreadPoolExecutor(24, 24, 20, TimeUnit.SECONDS, ArrayBlockingQueue(64)).apply {
        allowCoreThreadTimeOut(true)
    }

    fun attach(context: Context) {
        app = context.applicationContext
        // Anything saved by an older version moves to encrypted storage. It can't be replaced: there's no password reset.
        prefs().getString("net_pass", null)?.let { old ->
            runCatching { prefs().edit().putString("net_pass_enc", Secrets.encrypt(old)).remove("net_pass").apply() }
        }
        account = prefs().getString("net_user", null)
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
        runCatching { server?.close() }
        prefs().edit().remove("net_user").remove("net_pass_enc").remove("net_pass").apply()
        account = null
        link = Link.Offline
        loginError = null
        results = emptyList()
        lastQuery = ""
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
            out.write(message(CODE_SHARED_COUNTS) { u32(0); u32(0) })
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
                    CODE_PEER_ADDRESS, CODE_CONNECT_TO_PEER, CODE_EXCLUDED_PHRASES -> handleServer(code, In(input.bytes(size)))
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
            // Waiting downloads can only start if the server can tell us to dial, so stay connected for them.
            if (!relogged) {
                while (server == null && downloads.any { it.active }) {
                    Thread.sleep(30_000)
                    connect()
                }
            }
        }
    }

    private fun keepAlive(socket: Socket) {
        while (server === socket) {
            Thread.sleep(60_000)
            val idleMinutes = (System.nanoTime() - lastUsed) / 60_000_000_000L
            if (idleMinutes >= 10 && downloads.none { it.active }) {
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
        }
    }

    private fun ipAddress(ip: Int) = InetAddress.getByAddress(
        byteArrayOf((ip ushr 24).toByte(), (ip ushr 16).toByte(), (ip ushr 8).toByte(), ip.toByte())
    )

    private fun mayDial(ip: InetAddress) = allowPrivatePeers || isPublicAddress(ip)

    private fun declineDial(token: Int, user: String) = send(message(CODE_CANT_CONNECT) { u32(token); raw(user) })

    private fun hasActiveDownload(user: String) = downloads.any { it.active && it.result.user == user }

    /** The server says a peer wants to reach us. We only dial when it's for a search or a download of ours. */
    private fun onDialRequest(user: String, type: String, ip: InetAddress, port: Int, token: Int) {
        val forDownload = hasActiveDownload(user)
        when {
            !mayDial(ip) -> declineDial(token, user)
            type == "F" && forDownload -> thread(isDaemon = true) { receiveFile(user, ip, port, token) }
            type == "P" && forDownload -> thread(isDaemon = true) { answerPeer(user, ip, port, token) }
            type == "P" && System.nanoTime() < searchUntil -> try {
                searchPeers.execute { answerPeer(user, ip, port, token) }
            } catch (_: RejectedExecutionException) {
                declineDial(token, user)
            }
            else -> declineDial(token, user)
        }
    }

    private fun dial(address: InetSocketAddress) = Socket().apply {
        soTimeout = 20_000
        connect(address, 6_000)
    }

    private fun answerPeer(user: String, ip: InetAddress, port: Int, token: Int) {
        val socket = try {
            dial(InetSocketAddress(ip, port))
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
        val out = socket.getOutputStream()
        while (true) {
            val size = input.u32() - 4
            val code = input.u32()
            if (size !in 0..MAX_PEER_MESSAGE) return
            when (code) {
                PEER_SEARCH_RESPONSE -> {
                    addResults(input.bytes(size), user)
                    if (!hasActiveDownload(user)) return // done with this peer: free the slot
                }
                PEER_TRANSFER_REQUEST -> onTransferRequest(user, In(input.bytes(size)), out)
                PEER_QUEUE_PLACE -> {
                    val r = In(input.bytes(size))
                    findDownload(user, r.str())?.note = "Number ${r.u32()} in line"
                }
                PEER_UPLOAD_FAILED -> findDownload(user, In(input.bytes(size)).str())?.fail("The upload stopped. Tap to try again.")
                PEER_UPLOAD_DENIED -> {
                    val r = In(input.bytes(size))
                    findDownload(user, r.str())?.fail("The uploader declined: ${readable(r.str())}")
                }
                else -> input.discard(size)
            }
        }
    }

    private fun findDownload(user: String, path: String) =
        downloads.firstOrNull { it.active && it.result.user == user && it.result.path == path }

    // ----- Searching -----

    fun search(query: String) {
        val text = query.trim()
        val now = System.nanoTime()
        if (text.isEmpty() || now - lastSearchAt < 2_000_000_000L) return // be gentle with a shared network
        lastSearchAt = now
        lastUsed = now
        val token = Random.nextInt(1, Int.MAX_VALUE)
        searchToken = token
        incoming.clear()
        results = emptyList()
        lastQuery = text
        searching = true
        searchUntil = now + 30_000_000_000L
        thread(isDaemon = true) {
            if (!connect()) {
                searching = false
                return@thread
            }
            send(message(CODE_FILE_SEARCH) {
                u32(token)
                str(text)
            })
            // Answers trickle in from many peers: refresh in batches so the list doesn't thrash.
            while (searchToken == token && System.nanoTime() < searchUntil) {
                Thread.sleep(400)
                publishResults()
            }
            if (searchToken == token) {
                publishResults()
                searching = false
            }
        }
    }

    private fun addResults(compressed: ByteArray, user: String) {
        val response = parseSearchResponse(compressed, user)
        if (response.token != searchToken) return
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

    private fun publishResults() {
        if (incomingChanged) {
            incomingChanged = false
            results = incoming.values.sortedWith(BEST_FIRST)
        }
    }

    // ----- Downloading -----

    // shortcut: downloads run in the app's process, so Android may stop them if the app sits in the background with
    // no music playing; move them to a foreground service if long background downloads matter.
    fun download(results: List<SearchResult>) {
        lastUsed = System.nanoTime()
        // A whole album from one person shares one connection: the protocol allows only one per peer.
        results.groupBy { it.user }.values.forEach { files ->
            val batch = files.mapNotNull { result ->
                val existing = downloads.firstOrNull { it.result.key == result.key }
                if (existing?.active == true || existing?.stage == Stage.Done) return@mapNotNull null
                if (existing != null) downloads.remove(existing)
                Download(result).also { downloads.add(0, it) }
            }
            if (batch.isNotEmpty()) thread(isDaemon = true) { requestFiles(batch) }
        }
    }

    fun cancel(download: Download) {
        download.cancelled = true
        downloads.remove(download)
        partFile(download).delete()
    }

    private fun requestFiles(batch: List<Download>) {
        fun failAll(reason: String) = batch.forEach { it.fail(reason) }
        val user = batch.first().result.user
        if (!connect()) return failAll("Couldn't reach the network. Tap to try again.")
        val reply = CompletableFuture<InetSocketAddress?>()
        addressWaiters[user] = reply
        send(message(CODE_PEER_ADDRESS) { raw(user) })
        val address = runCatching { reply.get(10, TimeUnit.SECONDS) }.getOrNull()
        addressWaiters.remove(user, reply)
        if (address == null) return failAll("The uploader is offline. Tap to try again.")
        val socket = try {
            dial(address)
        } catch (_: IOException) {
            return failAll("Couldn't reach the uploader. Tap to try again.")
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
    }

    private fun onTransferRequest(user: String, r: In, out: OutputStream) {
        val direction = r.u32()
        val token = r.u32()
        val download = findDownload(user, r.str())
        if (direction == 1 && download != null) {
            val size = r.u64()
            if (size in 1..MAX_FILE_BYTES) {
                download.total = size
                transfers[token] = download
                out.write(message(PEER_TRANSFER_RESPONSE) {
                    u32(token)
                    u8(1)
                })
                return
            }
        }
        out.write(message(PEER_TRANSFER_RESPONSE) {
            u32(token)
            u8(0)
            str("Cancelled")
        })
    }

    private fun partFile(download: Download) =
        File(app.cacheDir, "downloads").apply { mkdirs() }.resolve("${download.result.key.hashCode()}.part")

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
                if (!current.cancelled) saveToLibrary(current, part)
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
            }
        }
    }

    private fun saveToLibrary(download: Download, part: File) {
        val name = safeAudioFileName(download.result.path) ?: return download.fail("That file can't be saved.")
        try {
            // The name is whatever the sender says it is, so look at what the file really contains before keeping it.
            val header = ByteArray(12)
            val read = part.inputStream().use { it.read(header) }
            if (!looksLikeAudio(header.copyOf(read.coerceAtLeast(0)))) {
                part.delete()
                return download.fail("That file isn't really music, so it wasn't saved.")
            }
            val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Kiku").apply { mkdirs() }
            var target = File(folder, name)
            var copy = 1
            while (target.exists()) target = File(folder, "${name.substringBeforeLast('.')} (${copy++}).${name.substringAfterLast('.')}")
            part.copyTo(target)
            part.delete()
            download.received = download.total
            download.stage = Stage.Done
            MediaScannerConnection.scanFile(app, arrayOf(target.path), null) { _, _ -> libraryVersion++ }
        } catch (_: IOException) {
            download.fail("Couldn't save the file. Is the phone full?")
        }
    }
}
