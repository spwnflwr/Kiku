package com.kiku.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.awt.Desktop
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import javax.imageio.ImageIO
import kotlin.math.abs

const val UNKNOWN_ARTIST = "Unknown artist"

/** A song on this PC. Its full path is its identity. */
data class Song(
    val path: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val genre: String,
    /** When the file arrived on the PC, in seconds since 1970. */
    val dateAdded: Long,
) {
    val id get() = path
    val lossless get() = path.substringAfterLast('.').lowercase() in setOf("flac", "wav", "aiff", "aif")
}

private val windows1252: Charset = Charset.forName("windows-1252")

/**
 * Some taggers save UTF-8 text but label it Latin-1, so "Can’t" arrives as "Canâ€™t". If the text turns back into
 * valid UTF-8 bytes, that's what it was meant to be; real accented names like "Beyoncé" don't, and stay as they are.
 */
fun fixMojibake(text: String): String {
    if (text.all { it.code < 0x80 }) return text
    val encoder = windows1252.newEncoder()
    if (!encoder.canEncode(text)) return text
    return runCatching {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(encoder.encode(CharBuffer.wrap(text))).toString()
    }.getOrDefault(text)
}

/** Untagged files often carry the names in their file name, like "03 - The Weeknd - Blinding Lights". */
fun nameFromFile(stem: String): Pair<String?, String> {
    val clean = stem.replace(Regex("""^\d{1,3}[ ._-]+"""), "").trim()
    if (" - " in clean) {
        val artist = clean.substringBefore(" - ").trim()
        val title = clean.substringAfterLast(" - ").trim()
        if (artist.isNotEmpty() && title.isNotEmpty()) return artist to title
    }
    return null to clean.ifEmpty { stem }
}

/** The songs in the person's music folders. Tags are read once and remembered, so later starts are quick. */
object MusicLibrary {
    var songs by mutableStateOf<List<Song>?>(null); private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scanning = Mutex()
    private val cacheFile get() = File(Folders.data, "tags.json")

    fun folders(): List<File> = (listOf(Folders.music) + Store.folders.map(::File)).distinctBy { it.absolutePath.lowercase() }

    fun reload() {
        scope.launch { scanning.withLock { scan() } }
    }

    private class Entry(val size: Long, val modified: Long, val created: Long, val tags: Tags)

    private fun readCache(): MutableMap<String, Entry> = runCatching {
        val json = JSONObject(cacheFile.readText())
        json.keySet().associateWith { path ->
            val a = json.getJSONArray(path)
            fun text(i: Int) = a.optString(i).ifEmpty { null }
            Entry(a.getLong(0), a.getLong(1), a.getLong(2), Tags(text(3), text(4), text(5), text(6), a.getLong(7)))
        }.toMutableMap()
    }.getOrElse { mutableMapOf() }

    private fun writeCache(cache: Map<String, Entry>) = runCatching {
        val json = JSONObject()
        cache.forEach { (path, e) ->
            json.put(path, JSONArray(listOf(e.size, e.modified, e.created, e.tags.title ?: "", e.tags.artist ?: "", e.tags.album ?: "", e.tags.genre ?: "", e.tags.durationMs)))
        }
        cacheFile.writeText(json.toString())
    }

    private fun audioFiles(): List<File> = folders().filter { it.isDirectory }.flatMap { folder ->
        runCatching {
            folder.walkTopDown()
                .onEnter { !it.isHidden || it == folder }
                .filter { it.isFile && !it.isHidden && it.extension.lowercase() in AUDIO_EXTENSIONS }
                .toList()
        }.getOrElse { emptyList() }
    }.distinctBy { it.absolutePath.lowercase() }

    private fun song(file: File, entry: Entry): Song {
        val (fileArtist, fileTitle) = nameFromFile(file.nameWithoutExtension)
        return Song(
            path = file.absolutePath,
            title = entry.tags.title?.let(::fixMojibake) ?: fileTitle,
            artist = entry.tags.artist?.let(::fixMojibake) ?: fileArtist ?: UNKNOWN_ARTIST,
            album = entry.tags.album?.let(::fixMojibake).orEmpty(),
            durationMs = entry.tags.durationMs,
            genre = cleanGenre(entry.tags.genre),
            dateAdded = entry.created,
        )
    }

    private fun scan() {
        val cache = readCache()
        val files = audioFiles()
        val found = ArrayList<Song>(files.size)
        val fresh = ArrayList<File>()
        for (file in files) {
            val known = cache[file.absolutePath]
            if (known != null && known.size == file.length() && known.modified == file.lastModified()) found += song(file, known) else fresh += file
        }
        if (fresh.isNotEmpty() || songs == null) songs = found.toList() // what's already known shows straight away
        var lastShown = System.nanoTime()
        for (file in fresh) {
            val tags = readTags(file)?.takeIf { it.durationMs > 0 } ?: continue // not playable: leave it out
            val created = runCatching { Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).creationTime().toMillis() / 1000 }
                .getOrElse { file.lastModified() / 1000 }
            val entry = Entry(file.length(), file.lastModified(), created, tags)
            cache[file.absolutePath] = entry
            found += song(file, entry)
            if (System.nanoTime() - lastShown > 700_000_000L) {
                songs = found.toList()
                lastShown = System.nanoTime()
            }
        }
        val paths = files.mapTo(HashSet()) { it.absolutePath }
        cache.keys.retainAll(paths)
        writeCache(cache)
        songs = found.toList()
    }

    /** Moves a song to the Recycle Bin, so a mistake can still be undone from there. */
    fun delete(song: Song): Boolean {
        val file = File(song.path)
        val gone = runCatching { Desktop.getDesktop().moveToTrash(file) }.getOrDefault(false) || !file.exists()
        if (gone) {
            Player.remove(song)
            UserLibrary.forget(song)
            ArtStore.forget(song)
            songs = songs?.filterNot { it.path == song.path }
        }
        return gone
    }
}

/** Genre tags are often junk: blank, "Unknown", or an old numeric ID3 code. */
fun cleanGenre(raw: String?): String {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty() || text.equals("unknown", true) || text.equals("<unknown>", true) || text.equals("other", true) || text.equals("music", true)) return ""
    if (text.removeSurrounding("(", ")").all(Char::isDigit)) return ""
    // "dance" and "Dance" are the same genre; all-lower-case tags get capitals so they read like the rest.
    return if (text == text.lowercase()) text.split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) } else text
}

// ---------- Cover art ----------

class Art(val image: ImageBitmap, val ambient: ImageBitmap, val color: Color)

val DefaultArtColor = Color(0xFF4A3F6B)

/** Covers embedded in the files, or a cover image beside them, plus a colour from each for tinting the screens. */
object ArtStore {
    private val cache = object : LinkedHashMap<String, Art?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Art?>) = size > 400
    }
    private val folderNames = listOf("cover", "folder", "front", "album")

    fun cached(path: String, size: Int): Art? = synchronized(cache) { cache["$path@$size"] }

    fun forget(song: Song) = synchronized(cache) { cache.keys.removeAll { it.startsWith(song.path + "@") } }

    suspend fun load(path: String, size: Int): Art? {
        val key = "$path@$size"
        synchronized(cache) { if (cache.containsKey(key)) return cache[key] }
        val art = withContext(Dispatchers.IO) { picture(File(path))?.let { decode(it, size) } }
        synchronized(cache) { cache[key] = art }
        return art
    }

    private fun picture(file: File): ByteArray? = readPicture(file) ?: file.parentFile?.listFiles()
        ?.filter { it.extension.lowercase() in setOf("jpg", "jpeg", "png") }
        ?.firstOrNull { image -> folderNames.any { image.nameWithoutExtension.equals(it, true) } || image.name.startsWith("AlbumArt", true) }
        ?.let { runCatching { it.readBytes() }.getOrNull() }

    private fun decode(bytes: ByteArray, size: Int): Art? {
        val source = runCatching { ImageIO.read(ByteArrayInputStream(bytes)) }.getOrNull() ?: return null
        val image = scaled(source, size)
        val tiny = scaled(image, 16)
        return Art(image.toComposeImageBitmap(), tiny.toComposeImageBitmap(), vibrantColor(tiny))
    }

    /** Halving in steps averages the whole picture; one big jump would only sample a few pixels. */
    private fun scaled(source: BufferedImage, size: Int): BufferedImage {
        var image = source
        while (minOf(image.width, image.height) > size) {
            val w = maxOf(image.width / 2, if (image.width <= image.height) size else size * image.width / image.height)
            val h = maxOf(image.height / 2, if (image.height <= image.width) size else size * image.height / image.width)
            val next = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
            next.createGraphics().apply {
                setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                drawImage(image, 0, 0, w, h, null)
                dispose()
            }
            image = next
        }
        return image
    }

    /** The most colourful part of the cover, for tinting; a grey cover gives its average instead. */
    internal fun vibrantColor(image: BufferedImage): Color {
        val hsb = FloatArray(3)
        val scored = ArrayList<Pair<Float, Int>>(image.width * image.height)
        for (y in 0 until image.height) for (x in 0 until image.width) {
            val rgb = image.getRGB(x, y)
            java.awt.Color.RGBtoHSB(rgb shr 16 and 255, rgb shr 8 and 255, rgb and 255, hsb)
            scored += hsb[1] * hsb[2] * (1f - abs(hsb[2] - 0.75f)) to rgb
        }
        val top = scored.sortedByDescending { it.first }.take(maxOf(1, scored.size / 10))
        val pool = if (top.first().first < 0.08f) scored else top
        fun channel(shift: Int) = pool.sumOf { it.second shr shift and 255 } / pool.size
        return Color(channel(16), channel(8), channel(0))
    }
}

@Composable
fun rememberArt(song: Song?, size: Int): Art? {
    val art by produceState(song?.let { ArtStore.cached(it.path, size) }, song?.path) {
        value = song?.let { ArtStore.load(it.path, size) }
    }
    return art
}
