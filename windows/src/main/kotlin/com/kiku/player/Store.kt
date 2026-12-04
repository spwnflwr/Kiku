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

// known folders (onedrive steals music and docs lol)
object Folders {
    private fun known(id: com.sun.jna.platform.win32.Guid.GUID, fallback: String) =
        runCatching { File(Shell32Util.getKnownFolderPath(id)) }.getOrNull() ?: File(System.getProperty("user.home"), fallback)

    // kiku.* props for tests, NEVER the real folders
    val music: File by lazy { System.getProperty("kiku.music")?.let(::File) ?: known(KnownFolders.FOLDERID_Music, "Music") }
    val documents: File by lazy { System.getProperty("kiku.documents")?.let(::File) ?: known(KnownFolders.FOLDERID_Documents, "Documents") }
    // settings
    val data: File by lazy {
        (System.getProperty("kiku.data")?.let(::File) ?: File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "Kiku")).apply { mkdirs() }
    }
    // download folder
    val downloads: File get() = Store.downloadFolder.takeIf { it.isNotBlank() }?.let(::File) ?: File(music, "Kiku")
}

// kiku.json
object Store {
    var file = File(Folders.data, "kiku.json")
    var name = ""
    var termsAccepted = false
    var sort = SortOrder.TitleAz
    var eq = emptyList<Float>()
    var folders = emptyList<String>()
    var playlists = emptyList<Playlist>()
    var netUser = ""
    // encrypted, see Secrets
    var netPass = ""
    var shareOn = false
    // tray hint shown
    var toldAboutTray = false
    // close to tray
    var closeToTray = true
    // taskbar player on
    var taskbarPlayer = true
    // recent
    var recent = emptyList<String>()
    // play counts
    var plays = emptyMap<String, Int>()
    // d3d instead of gl after gl crashed
    var direct3d = false
    // last crash check
    var drawingCheckedAt = 0L
    // genre lookup ok? null = havent asked
    var genreLookup: Boolean? = null
    // bg colours
    var taskbarLook = TaskbarLook()
    // volume
    var volume = 1f
    // bt delay
    var bluetoothDelayMs = 200
    // effects, null = auto
    var effects: Effects? = null
    // download folder, empty = default
    var downloadFolder = ""
    // own hue, null = music
    var ownHue: Float? = null
    // taskbar drag offset
    var taskbarShift = 0
    // last visual
    var visualStyle = ""
    // music videos, song path -> video path
    var videos = emptyMap<String, String>()
    // player view for plain songs / songs w/ a video
    var playerView = ""
    var videoView = ""
    var lyricsShown = true
    // false = unreadable, dont wipe anything you idiot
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
                look.optBoolean("video", fallback.video),
                look.optBoolean("lyrics", fallback.lyrics),
                look.optBoolean("sparks", fallback.sparks),
            )
        } ?: TaskbarLook()
        volume = json.optDouble("volume", 1.0).toFloat().coerceIn(0f, 1f)
        downloadFolder = json.optString("downloadFolder")
        ownHue = if (json.has("ownHue")) json.optDouble("ownHue").toFloat().coerceIn(0f, 1f) else null
        taskbarShift = json.optInt("taskbarShift").coerceAtLeast(0)
        visualStyle = json.optString("visualStyle")
        playerView = json.optString("playerView")
        videoView = json.optString("videoView")
        lyricsShown = json.optBoolean("lyricsShown", true)
        videos = json.optJSONObject("videos")?.let { v -> v.keySet().associateWith { v.optString(it) }.filterValues { it.isNotEmpty() } }.orEmpty()
        bluetoothDelayMs = json.optInt("bluetoothDelayMs", 200).coerceIn(0, MAX_BLUETOOTH_DELAY_MS)
        effects = json.optJSONObject("effects")?.let(Effects::fromJson) ?: when {
            !json.has("lighterEffects") -> null
            // old lighterEffects → Balanced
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

    // write tmp then swap, a crash mid-save wont eat the playlists. one at a time: history saves off-thread and two writers mangled the same .new file
    @Synchronized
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
            .put("genreLookup", genreLookup) // null = skip
            .put("taskbarLook", JSONObject().put("strength", taskbarLook.strength.toDouble()).put("own", taskbarLook.own).put("hues", JSONArray(taskbarLook.hues.map { it.toDouble() })).put("cover", taskbarLook.cover)
                .put("video", taskbarLook.video).put("lyrics", taskbarLook.lyrics).put("sparks", taskbarLook.sparks))
            .put("volume", volume.toDouble())
            .put("downloadFolder", downloadFolder)
            .put("ownHue", ownHue?.toDouble()) // null = skip
            .put("taskbarShift", taskbarShift)
            .put("visualStyle", visualStyle)
            .put("videos", JSONObject(videos))
            .put("playerView", playerView)
            .put("videoView", videoView)
            .put("lyricsShown", lyricsShown)
            .put("bluetoothDelayMs", bluetoothDelayMs)
            .put("effects", effects?.toJson()) // null = skip
            .put("playlists", JSONArray(playlists.map { JSONObject().put("id", it.id).put("name", it.name).put("songs", JSONArray(it.songPaths)).put("description", it.description).put("cover", it.cover) }))
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.path + ".new")
            temp.writeText(json.toString(1))
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
    }
}

// playlists + sorting

// custom cover, empty = song art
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

// playlists etc, files never touched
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

    // keep pic for undo
    fun delete(id: String) = changed(playlists.filterNot { it.id == id })

    // undo delete
    fun restore(playlist: Playlist, at: Int) {
        if (playlists.none { it.id == playlist.id }) changed(playlists.toMutableList().apply { add(at.coerceIn(0, size), playlist) })
    }

    // undo remove
    fun putBack(id: String, path: String, at: Int) = changed(
        playlists.map { if (it.id != id || path in it.songPaths) it else it.copy(songPaths = it.songPaths.toMutableList().apply { add(at.coerceIn(0, size), path) }) }
    )

    fun toggleSong(id: String, path: String) = changed(
        playlists.map { if (it.id != id) it else it.copy(songPaths = if (path in it.songPaths) it.songPaths - path else it.songPaths + path) }
    )

    fun addSongs(id: String, paths: List<String>) = changed(
        playlists.map { if (it.id != id) it else it.copy(songPaths = it.songPaths + paths.filterNot { p -> p in it.songPaths }) }
    )

    // drag n drop: path lands where target is. live while dragging, saved on drop
    fun move(id: String, path: String, target: String) {
        playlists = playlists.map { list ->
            if (list.id != id) list else list.copy(songPaths = list.songPaths.toMutableList().apply {
                val to = indexOf(target)
                if (to >= 0 && remove(path)) add(to, path)
            })
        }
    }

    fun saveOrder() = changed(playlists)

    fun isLiked(song: Song) = playlists.firstOrNull { it.id == LIKED_ID }?.let { song.path in it.songPaths } == true

    // liked songs, always first
    fun toggleLiked(song: Song) {
        if (playlists.none { it.id == LIKED_ID }) changed(listOf(Playlist(LIKED_ID, "Liked songs", emptyList())) + playlists)
        toggleSong(LIKED_ID, song.path)
    }

    // deleted file clears its entries
    fun forget(song: Song) = changed(playlists.map { it.copy(songPaths = it.songPaths - song.path) })
}

fun songsIn(playlist: Playlist, all: List<Song>): List<Song> {
    val byPath = all.associateBy { it.path }
    return playlist.songPaths.mapNotNull { byPath[it] } // gone outside kiku, poof
}

// locale sort
internal val collator: Collator = Collator.getInstance().apply { strength = Collator.PRIMARY }

// blanks last, title tiebreak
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

// genres
fun genreGroups(songs: List<Song>): List<Pair<String, List<Song>>> = songs.groupBy { it.genre.ifEmpty { NO_GENRE }.lowercase() }.values
    .map { it.first().genre.ifEmpty { NO_GENRE } to it }
    .sortedWith(compareBy<Pair<String, List<Song>>> { it.first == NO_GENRE }.thenBy(collator) { it.first })

// wipe everything kiku keeps. NOT the music, calm down
fun eraseKikuData(folder: File = Folders.data) {
    folder.listFiles()?.filter { it.name != "kiku.lock" }?.forEach { it.deleteRecursively() } // lock busy till kiku closes
}

// playlist as text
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
