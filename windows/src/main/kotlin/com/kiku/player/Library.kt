package com.kiku.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.sun.nio.file.ExtendedWatchEventModifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runInterruptible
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
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_DELETE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID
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
    /** Set while the song is still coming in from Online, to be heard before (or without) downloading it. */
    val arriving: Download? = null,
    /** Set for a song or station playing from the internet, whose [path] is then its https address. */
    val online: FreeTrack? = null,
) {
    val id get() = path
    val lossless get() = online == null && path.substringAfterLast('.').lowercase() in setOf("flac", "wav", "aiff", "aif")
    /** Neither in the library nor going to be: heard from Online only, so there's nothing to like or file away. */
    val passing get() = arriving != null || online != null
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

    fun folders(): List<File> {
        val chosen = listOf(Folders.music) + Store.folders.map(::File)
        // Downloads join the library too, wherever they're saved, unless that's inside one of its folders already.
        val downloads = Folders.downloads
        val inside = chosen.any { folder -> (downloads.absolutePath + File.separator).lowercase().startsWith(folder.absolutePath.lowercase() + File.separator) }
        return (if (inside) chosen else chosen + downloads).distinctBy { it.absolutePath.lowercase() }
    }

    private val lookingUp = Mutex()

    fun reload() {
        watch(folders())
        scope.launch {
            scanning.withLock { scan() }
            // Then the genres the files don't name, if the person agreed: a few seconds a song, so not under the lock.
            if (lookingUp.tryLock()) try {
                GenreFinder.fillIn(songs.orEmpty()) { known ->
                    songs = songs?.map { song -> if (song.genre.isEmpty()) known[song.path]?.let { song.copy(genre = it) } ?: song else song }
                }
            } finally {
                lookingUp.unlock()
            }
        }
    }

    private var watched = emptyList<File>()
    private var watcher: Job? = null
    /** What changes beside music without being music: Windows' own notes, lyrics, pictures and unfinished downloads. */
    private val notMusic = setOf("ini", "db", "txt", "lrc", "jpg", "jpeg", "png", "json", "part", "tmp", "crdownload")

    /** Songs added or deleted outside Kiku, in Explorer say, come and go by themselves a moment later. */
    private fun watch(folders: List<File>) {
        synchronized(this) {
            if (folders == watched) return
            watched = folders
            watcher?.cancel()
            watcher = scope.launch {
                FileSystems.getDefault().newWatchService().use { service ->
                    // Each folder's whole tree, which Windows can watch in one go.
                    for (folder in folders) runCatching { folder.toPath().register(service, arrayOf(ENTRY_CREATE, ENTRY_DELETE, ENTRY_MODIFY), ExtendedWatchEventModifier.FILE_TREE) }
                    while (isActive) {
                        val key = runInterruptible { service.take() }
                        val changed = key.pollEvents().any { (it.context() as? Path)?.fileName?.toString()?.substringAfterLast('.', "")?.lowercase() !in notMusic }
                        key.reset()
                        if (!changed) continue
                        delay(1_500) // a copy of many songs settles first, then one look at them all
                        var more = service.poll()
                        while (more != null) {
                            more.pollEvents()
                            more.reset()
                            more = service.poll()
                        }
                        scanning.withLock { scan() }
                    }
                }
            }
        }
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
            genre = cleanGenre(entry.tags.genre).ifEmpty { GenreFinder.foundFor(file.absolutePath) },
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
        val forgot = cache.keys.retainAll(paths)
        if (fresh.isNotEmpty() || forgot) writeCache(cache)
        if (found != songs) songs = found.toList() // a look that found nothing new leaves the screens alone
    }

    /**
     * Moves a song to the Recycle Bin, so a mistake can still be undone from there, then tells [done] whether it went.
     * The song playing is let go of first: its file stays open even while paused, and Windows won't move an open file.
     */
    fun delete(song: Song, done: (Boolean) -> Unit) {
        val holding = Player.current?.path == song.path
        if (holding) Player.remove(song)
        scope.launch {
            val file = File(song.path)
            var tries = if (holding) 20 else 1 // the audio thread lets go of it within moments
            var gone = false
            while (!gone && tries-- > 0) {
                gone = runCatching { Desktop.getDesktop().moveToTrash(file) }.getOrDefault(false) || !file.exists()
                if (!gone && tries > 0) delay(100)
            }
            if (gone) {
                Player.remove(song)
                UserLibrary.forget(song)
                ArtStore.forget(song)
                songs = songs?.filterNot { it.path == song.path }
            }
            done(gone)
        }
    }
}

// ---------- Cover art ----------

/** [palette] is a few of the cover's own colours, for the visualizers. */
class Art(val image: ImageBitmap, val ambient: ImageBitmap, val color: Color, val palette: List<Color> = listOf(color))

val DefaultArtColor = Color(0xFF4A4A52) // a grey: with nothing to go on, Kiku is black, white and grey

/** Covers embedded in the files, or a cover image beside them, plus a colour from each for tinting the screens. */
object ArtStore {
    private val cache = object : LinkedHashMap<String, Art?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Art?>) = size > 400
    }
    private val folderNames = listOf("cover", "folder", "front", "album")

    fun cached(path: String, size: Int): Art? = synchronized(cache) { cache["$path@$size"] }

    fun forget(song: Song) = synchronized(cache) { cache.keys.removeAll { it.startsWith(song.path + "@") } }

    /** A song from the internet has its catalog's picture instead of a file to look in. */
    suspend fun load(path: String, size: Int): Art? = remembered(path, size) {
        val online = FreeMusic.songOf(path)?.online
        if (online != null) online.artUrl?.let(::downloadPicture) else picture(File(path))
    }

    /** A picture file of its own, such as the one chosen for a playlist. */
    suspend fun loadPicture(file: File, size: Int): Art? = remembered(file.path, size) { runCatching { file.readBytes() }.getOrNull() }

    private suspend fun remembered(path: String, size: Int, bytes: () -> ByteArray?): Art? {
        val key = "$path@$size"
        synchronized(cache) { if (cache.containsKey(key)) return cache[key] }
        val art = withContext(Dispatchers.IO) { bytes()?.let { decode(it, size) } }
        synchronized(cache) { cache[key] = art }
        return art
    }

    private fun picture(file: File): ByteArray? = readPicture(file) ?: file.parentFile?.listFiles()
        ?.filter { it.extension.lowercase() in setOf("jpg", "jpeg", "png") }
        ?.firstOrNull { image -> folderNames.any { image.nameWithoutExtension.equals(it, true) } || image.name.startsWith("AlbumArt", true) }
        ?.let { runCatching { it.readBytes() }.getOrNull() }

    private fun decode(bytes: ByteArray, size: Int): Art? {
        val source = runCatching { readAtLeast(bytes, size * 2) }.getOrNull() ?: return null
        val image = scaled(source, size)
        val tiny = scaled(image, 16)
        val color = vibrantColor(tiny)
        return Art(image.toComposeImageBitmap(), tiny.toComposeImageBitmap(), color, paletteOf(tiny, color))
    }

    /**
     * Reads only every few pixels of a big picture, keeping at least [pixels] across, so a 3000-pixel cover shown at 44
     * isn't decoded whole first. The halving in [scaled] then smooths it.
     */
    private fun readAtLeast(bytes: ByteArray, pixels: Int): BufferedImage? = ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use { input ->
        val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: return null
        try {
            reader.input = input
            val step = maxOf(1, minOf(reader.getWidth(0), reader.getHeight(0)) / pixels)
            reader.read(0, reader.defaultReadParam.apply { setSourceSubsampling(step, step, 0, 0) })
        } finally {
            reader.dispose()
        }
    }

    /** Halving in steps averages the whole picture; one big jump would only sample a few pixels. */
    internal fun scaled(source: BufferedImage, size: Int): BufferedImage {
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

    /**
     * Up to four of the cover's own colours, the one covering most of it first, each made bright enough to glow on the
     * dark player. A cover with no real colour in it gives back its [tint].
     */
    internal fun paletteOf(image: BufferedImage, tint: Color): List<Color> {
        val hsb = FloatArray(3)
        val hues = HashMap<Int, MutableList<Int>>()
        for (y in 0 until image.height) for (x in 0 until image.width) {
            val rgb = image.getRGB(x, y)
            java.awt.Color.RGBtoHSB(rgb shr 16 and 255, rgb shr 8 and 255, rgb and 255, hsb)
            if (hsb[1] > 0.25f && hsb[2] > 0.2f) hues.getOrPut((hsb[0] * 12).toInt() % 12) { mutableListOf() } += rgb
        }
        val enough = image.width * image.height / 40 // a speck of colour isn't the cover's colour
        return hues.values.filter { it.size >= enough }.sortedByDescending { it.size }.take(4).map { pixels ->
            fun channel(shift: Int) = pixels.sumOf { it shr shift and 255 } / pixels.size
            java.awt.Color.RGBtoHSB(channel(16), channel(8), channel(0), hsb)
            Color(java.awt.Color.HSBtoRGB(hsb[0], hsb[1].coerceAtMost(0.85f), hsb[2].coerceAtLeast(0.8f)))
        }.ifEmpty { listOf(tint) }
    }
}

/**
 * Pictures people choose for their playlists. Each one is copied in, cut square and shrunk, so moving or deleting the
 * original can't break the cover, and a huge photo can't slow Kiku down.
 */
object Covers {
    private val folder get() = File(Folders.data, "covers")

    /** Only a plain name, as Kiku makes them, so an edited settings file can't point anywhere else on the PC. */
    fun file(name: String): File? = name.takeIf { it.isNotEmpty() && File(it).name == it }?.let { File(folder, it) }

    /** The new cover's name, or null if [source] isn't a picture Kiku can read. */
    fun import(source: File): String? = runCatching {
        if (source.length() > 50L shl 20) return null
        val image = ImageIO.read(source) ?: return null
        val side = minOf(image.width, image.height)
        val square = ArtStore.scaled(image.getSubimage((image.width - side) / 2, (image.height - side) / 2, side, side), 600)
        val flat = BufferedImage(square.width, square.height, BufferedImage.TYPE_INT_RGB) // JPEG has no transparency
        flat.createGraphics().apply {
            drawImage(square, 0, 0, null)
            dispose()
        }
        val name = "${UUID.randomUUID()}.jpg"
        folder.mkdirs()
        check(ImageIO.write(flat, "jpg", File(folder, name)))
        name
    }.getOrNull()

    fun delete(name: String) {
        file(name)?.delete()
    }

    /** Pictures of playlists deleted earlier: kept for an Undo while Kiku ran, gone at the next start. */
    fun prune(inUse: Set<String>) {
        folder.listFiles()?.filter { it.name !in inUse }?.forEach { it.delete() }
    }
}

@Composable
fun rememberArt(song: Song?, size: Int): Art? {
    val art by produceState(song?.let { ArtStore.cached(it.path, size) }, song?.path) {
        value = song?.let { ArtStore.load(it.path, size) }
    }
    return art
}

/** The picture chosen for a playlist, if there is one. */
@Composable
fun rememberCover(playlist: Playlist?, size: Int): Art? {
    val file = playlist?.cover?.let(Covers::file)
    val art by produceState(file?.let { ArtStore.cached(it.path, size) }, file?.path) {
        value = file?.let { ArtStore.loadPicture(it, size) }
    }
    return art
}
