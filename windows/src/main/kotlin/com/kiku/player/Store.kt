package com.kiku.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sun.jna.platform.win32.KnownFolders
import com.sun.jna.platform.win32.Shell32Util
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.Collator
import java.text.DateFormat
import java.util.Date
import java.util.UUID

/** Windows' own folders, wherever the person moved them (OneDrive often takes Music and Documents). */
object Folders {
    private fun known(id: com.sun.jna.platform.win32.Guid.GUID, fallback: String) =
        runCatching { File(Shell32Util.getKnownFolderPath(id)) }.getOrNull() ?: File(System.getProperty("user.home"), fallback)

    // The kiku.* properties let tests and screenshots use folders of their own, never the person's.
    val music: File by lazy { System.getProperty("kiku.music")?.let(::File) ?: known(KnownFolders.FOLDERID_Music, "Music") }
    val documents: File by lazy { System.getProperty("kiku.documents")?.let(::File) ?: known(KnownFolders.FOLDERID_Documents, "Documents") }
    /** Kiku's own settings, which never leave this PC. */
    val data: File by lazy {
        (System.getProperty("kiku.data")?.let(::File) ?: File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "Kiku")).apply { mkdirs() }
    }
    /** Where downloads are saved: the folder chosen in Settings, or the Kiku folder inside the Music folder. */
    val downloads: File get() = Store.downloadFolder.takeIf { it.isNotBlank() }?.let(::File) ?: File(music, "Kiku")
}

/** Settings and everything the person organises, kept as one small JSON file. A test can point it elsewhere. */
object Store {
    var file = File(Folders.data, "kiku.json")
    var name = ""
    var termsAccepted = false
    var sort = SortOrder.TitleAz
    var eq = emptyList<Float>()
    var folders = emptyList<String>()
    var playlists = emptyList<Playlist>()
    var netUser = ""
    /** Encrypted by Windows for this account: see Secrets. */
    var netPass = ""
    var shareOn = false
    /** Whether Kiku has said once that closing the window leaves it playing in the tray. */
    var toldAboutTray = false
    /** Whether closing the window leaves Kiku playing in the tray, rather than quitting. */
    var closeToTray = true
    /** Whether a small player sits in the taskbar beside the clock while music plays. */
    var taskbarPlayer = true
    /** Paths of the songs played lately, newest first. */
    var recent = emptyList<String>()
    /** How many times each song has been played, by path, for suggestions. */
    var plays = emptyMap<String, Int>()
    /** Draw with Direct3D rather than OpenGL, after OpenGL crashed here. */
    var direct3d = false
    /** When crash reports were last looked for, so each is only counted once. */
    var drawingCheckedAt = 0L
    /** Whether genres the files don't name may be looked up online, or null until the person is asked. */
    var genreLookup: Boolean? = null
    /** Its background colours. */
    var taskbarLook = TaskbarLook()
    /** Kiku's own volume, 0 to 1 as its slider shows it. */
    var volume = 1f
    /** How far a Bluetooth speaker plays behind what Kiku sends it, which the visuals wait for. Windows doesn't say. */
    var bluetoothDelayMs = 200
    /** Kiku's effects as chosen in Settings, or null to go by what the PC can do. */
    var effects: Effects? = null
    /** Where downloads are saved, as chosen in Settings; empty for the Kiku folder inside the Music folder. */
    var downloadFolder = ""
    /** The person's own colour for Kiku, a point on the colour wheel from 0 to 1, or null to take it from the music. */
    var ownHue: Float? = null
    /** How far left of its place by the clock the taskbar player was dragged, in screen points. */
    var taskbarShift = 0
    /** The visualizer look chosen last. */
    var visualStyle = ""
    /** False when the settings file is there but couldn't be read, so nothing gets cleared out on the strength of it. */
    var readable = true; private set

    init {
        load()
    }

    fun load() {
        val read = runCatching { JSONObject(file.readText()) }
        readable = read.isSuccess || !file.exists()
        val json = read.getOrElse { JSONObject() }
        name = json.optString("name")
        termsAccepted = json.optBoolean("termsAccepted")
        sort = SortOrder.entries.firstOrNull { it.name == json.optString("sort") } ?: SortOrder.TitleAz
        eq = json.optJSONArray("eq")?.let { array -> List(array.length()) { array.getDouble(it).toFloat() } }.orEmpty()
        folders = json.optJSONArray("folders")?.let { array -> List(array.length()) { array.getString(it) } }.orEmpty()
        netUser = json.optString("netUser")
        netPass = json.optString("netPass")
        shareOn = json.optBoolean("shareOn")
        toldAboutTray = json.optBoolean("toldAboutTray")
        closeToTray = json.optBoolean("closeToTray", true)
        taskbarPlayer = json.optBoolean("taskbarPlayer", true)
        recent = json.optJSONArray("recent")?.let { array -> List(array.length()) { array.getString(it) } }.orEmpty()
        plays = json.optJSONObject("plays")?.let { counts -> counts.keys().asSequence().associateWith { counts.optInt(it) } }.orEmpty()
        direct3d = json.optBoolean("direct3d")
        drawingCheckedAt = json.optLong("drawingCheckedAt")
        genreLookup = if (json.has("genreLookup")) json.optBoolean("genreLookup") else null
        taskbarLook = json.optJSONObject("taskbarLook")?.let { look ->
            val fallback = TaskbarLook()
            val hues = look.optJSONArray("hues")
            TaskbarLook(
                look.optDouble("strength", fallback.strength.toDouble()).toFloat().coerceIn(0f, 1f),
                look.optBoolean("own"),
                fallback.hues.mapIndexed { i, hue -> (hues?.optDouble(i, hue.toDouble()) ?: hue.toDouble()).toFloat().coerceIn(0f, 1f) },
                look.optBoolean("cover", fallback.cover),
            )
        } ?: TaskbarLook()
        volume = json.optDouble("volume", 1.0).toFloat().coerceIn(0f, 1f)
        downloadFolder = json.optString("downloadFolder")
        ownHue = if (json.has("ownHue")) json.optDouble("ownHue").toFloat().coerceIn(0f, 1f) else null
        taskbarShift = json.optInt("taskbarShift").coerceAtLeast(0)
        visualStyle = json.optString("visualStyle")
        bluetoothDelayMs = json.optInt("bluetoothDelayMs", 200).coerceIn(0, MAX_BLUETOOTH_DELAY_MS)
        effects = json.optJSONObject("effects")?.let(Effects::fromJson) ?: when {
            !json.has("lighterEffects") -> null
            // The one switch there was before: on, it meant no blur and nothing moving, the beat's glow included. Its
            // nearest is Balanced, which keeps the blur off but lets the beat glow again.
            json.optBoolean("lighterEffects") -> EffectsPreset.Balanced.effects
            else -> EffectsPreset.Best.effects
        }
        playlists = json.optJSONArray("playlists")?.let { array ->
            List(array.length()) { i ->
                val p = array.getJSONObject(i)
                val paths = p.getJSONArray("songs")
                Playlist(p.getString("id"), p.getString("name"), List(paths.length()) { paths.getString(it) }, p.optString("description"), p.optString("cover"))
            }
        }.orEmpty()
    }

    /** Written to a new file then swapped in, so a crash mid-save can't lose the playlists. */
    fun save() {
        val json = JSONObject()
            .put("name", name)
            .put("termsAccepted", termsAccepted)
            .put("sort", sort.name)
            .put("eq", JSONArray(eq.map { it.toDouble() }))
            .put("folders", JSONArray(folders))
            .put("netUser", netUser)
            .put("netPass", netPass)
            .put("shareOn", shareOn)
            .put("toldAboutTray", toldAboutTray)
            .put("closeToTray", closeToTray)
            .put("taskbarPlayer", taskbarPlayer)
            .put("recent", JSONArray(recent))
            .put("plays", JSONObject(plays))
            .put("direct3d", direct3d)
            .put("drawingCheckedAt", drawingCheckedAt)
            .put("genreLookup", genreLookup) // null leaves it out
            .put("taskbarLook", JSONObject().put("strength", taskbarLook.strength.toDouble()).put("own", taskbarLook.own).put("hues", JSONArray(taskbarLook.hues.map { it.toDouble() })).put("cover", taskbarLook.cover))
            .put("volume", volume.toDouble())
            .put("downloadFolder", downloadFolder)
            .put("ownHue", ownHue?.toDouble()) // null leaves it out
            .put("taskbarShift", taskbarShift)
            .put("visualStyle", visualStyle)
            .put("bluetoothDelayMs", bluetoothDelayMs)
            .put("effects", effects?.toJson()) // null leaves it out
            .put("playlists", JSONArray(playlists.map { JSONObject().put("id", it.id).put("name", it.name).put("songs", JSONArray(it.songPaths)).put("description", it.description).put("cover", it.cover) }))
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.path + ".new")
            temp.writeText(json.toString(1))
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
    }
}

// ---------- Playlists and sorting ----------

/** [cover] names a picture the person chose, kept by [Covers]; empty means the songs' own art makes the cover. */
data class Playlist(val id: String, val name: String, val songPaths: List<String>, val description: String = "", val cover: String = "")

const val LIKED_ID = "liked"
const val MAX_BLUETOOTH_DELAY_MS = 500

enum class SortOrder(val label: String) {
    TitleAz("A–Z"),
    TitleZa("Z–A"),
    Artist("Artist"),
    Album("Album"),
    Genre("Genre"),
    Newest("Newest"),
    Oldest("Oldest"),
}

/** What the person has organised. The music files themselves are never changed. */
object UserLibrary {
    var playlists by mutableStateOf(Store.playlists); private set
    var sortOrder by mutableStateOf(Store.sort); private set

    private fun changed(next: List<Playlist>) {
        playlists = next
        Store.playlists = next
        Store.save()
    }

    fun sortBy(order: SortOrder) {
        sortOrder = order
        Store.sort = order
        Store.save()
    }

    fun create(name: String, songPaths: List<String> = emptyList(), description: String = "", cover: String = ""): Playlist =
        Playlist(UUID.randomUUID().toString(), name, songPaths, description, cover).also { changed(playlists + it) }

    fun edit(id: String, name: String, description: String, cover: String) =
        changed(playlists.map { if (it.id == id) it.copy(name = name, description = description, cover = cover) else it })

    /** Its picture stays until Kiku next starts, so an Undo can bring the playlist back whole. */
    fun delete(id: String) = changed(playlists.filterNot { it.id == id })

    /** A playlist deleted by mistake, back where it was. */
    fun restore(playlist: Playlist, at: Int) {
        if (playlists.none { it.id == playlist.id }) changed(playlists.toMutableList().apply { add(at.coerceIn(0, size), playlist) })
    }

    /** A song taken out of a playlist by mistake, back where it was. */
    fun putBack(id: String, path: String, at: Int) = changed(
        playlists.map { if (it.id != id || path in it.songPaths) it else it.copy(songPaths = it.songPaths.toMutableList().apply { add(at.coerceIn(0, size), path) }) }
    )

    fun toggleSong(id: String, path: String) = changed(
        playlists.map { if (it.id != id) it else it.copy(songPaths = if (path in it.songPaths) it.songPaths - path else it.songPaths + path) }
    )

    fun addSongs(id: String, paths: List<String>) = changed(
        playlists.map { if (it.id != id) it else it.copy(songPaths = it.songPaths + paths.filterNot { p -> p in it.songPaths }) }
    )

    fun isLiked(song: Song) = playlists.firstOrNull { it.id == LIKED_ID }?.let { song.path in it.songPaths } == true

    /** Liked songs is an ordinary playlist that appears with the first like, always first. */
    fun toggleLiked(song: Song) {
        if (playlists.none { it.id == LIKED_ID }) changed(listOf(Playlist(LIKED_ID, "Liked songs", emptyList())) + playlists)
        toggleSong(LIKED_ID, song.path)
    }

    /** A deleted file takes its playlist entries with it, so a new file at that path starts clean. */
    fun forget(song: Song) = changed(playlists.map { it.copy(songPaths = it.songPaths - song.path) })
}

fun songsIn(playlist: Playlist, all: List<Song>): List<Song> {
    val byPath = all.associateBy { it.path }
    return playlist.songPaths.mapNotNull { byPath[it] } // a file removed outside Kiku simply stops showing
}

// Ignores case and accents, and sorts letters the way the PC's language does.
internal val collator: Collator = Collator.getInstance().apply { strength = Collator.PRIMARY }

/** Songs missing what's being sorted on go last. Ties fall back to the title, so the order never looks random. */
fun sortSongs(songs: List<Song>, order: SortOrder): List<Song> {
    val byTitle = compareBy<Song, String>(collator) { it.title }
    return songs.sortedWith(
        when (order) {
            SortOrder.TitleAz -> byTitle
            SortOrder.TitleZa -> compareByDescending<Song, String>(collator) { it.title }
            SortOrder.Artist -> compareBy<Song> { it.artist == UNKNOWN_ARTIST }.thenBy(collator) { it.artist }.thenBy(collator) { it.album }.then(byTitle)
            SortOrder.Album -> compareBy<Song> { it.album.isEmpty() }.thenBy(collator) { it.album }.then(byTitle)
            SortOrder.Genre -> compareBy<Song> { it.genre.isEmpty() }.thenBy(collator) { it.genre }.thenBy(collator) { it.artist }.then(byTitle)
            SortOrder.Newest -> compareByDescending<Song> { it.dateAdded }.then(byTitle)
            SortOrder.Oldest -> compareBy<Song> { it.dateAdded }.then(byTitle)
        }
    )
}

const val NO_GENRE = "Other"

/** Each genre and its songs, whatever the capitalisation, with the songs nobody knows about last. */
fun genreGroups(songs: List<Song>): List<Pair<String, List<Song>>> = songs.groupBy { it.genre.ifEmpty { NO_GENRE }.lowercase() }.values
    .map { it.first().genre.ifEmpty { NO_GENRE } to it }
    .sortedWith(compareBy<Pair<String, List<Song>>> { it.first == NO_GENRE }.thenBy(collator) { it.first })

/**
 * Deletes everything Kiku keeps about the person on this PC: settings, playlists and their pictures, remembered tags
 * and the saved sign-in. Their music, Kiku's downloads and the lyrics files are theirs, and stay.
 */
fun eraseKikuData(folder: File = Folders.data) {
    folder.listFiles()?.filter { it.name != "kiku.lock" }?.forEach { it.deleteRecursively() } // the lock is in use until Kiku closes
}

/** A playlist as plain text to paste into a message: its name, what it's about, and its songs in order. */
fun shareText(playlist: Playlist, songs: List<Song>) = buildString {
    appendLine(playlist.name)
    if (playlist.description.isNotBlank()) appendLine(playlist.description.trim())
    appendLine("${songCount(songs.size)} · ${totalLength(songs)}")
    appendLine()
    songs.forEachIndexed { i, song -> appendLine("${i + 1}. ${song.title} – ${song.artist}") }
}.trimEnd()

fun songCount(count: Int) = "$count ${if (count == 1) "song" else "songs"}"

fun totalLength(songs: List<Song>): String {
    val minutes = (songs.sumOf { it.durationMs } + 30_000) / 60_000
    return if (minutes < 60) "$minutes min" else "${minutes / 60} hr ${minutes % 60} min"
}

fun formatTime(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

fun formatDate(epochSeconds: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(epochSeconds * 1000))
