package com.kiku.player

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.rounded.PlayArrow
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.content.Context
import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.text.Collator
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal val SheetBg = Color(0xFF1A1A20)

// ---------- Sorting ----------

enum class SortOrder(val label: String) {
    TitleAz("A–Z"),
    TitleZa("Z–A"),
    Artist("Artist"),
    Album("Album"),
    Genre("Genre"),
    Newest("Newest"),
    Oldest("Oldest"),
}

// Ignores case and accents, and sorts letters the way the phone's language does.
internal val collator: Collator = Collator.getInstance().apply { strength = Collator.PRIMARY }

/** Songs missing what's being sorted on go last. Ties fall back to the title, so the order never looks random. */
internal fun sortSongs(songs: List<Song>, order: SortOrder): List<Song> {
    val byTitle = compareBy<Song, String>(collator) { it.title }
    return songs.sortedWith(
        when (order) {
            SortOrder.TitleAz -> byTitle
            SortOrder.TitleZa -> compareByDescending<Song, String>(collator) { it.title }
            SortOrder.Artist -> compareBy<Song> { it.artist == UNKNOWN_ARTIST }
                .thenBy(collator) { it.artist }
                .thenBy(collator) { it.album }
                .then(byTitle)
            SortOrder.Album -> compareBy<Song> { it.album.isEmpty() }
                .thenBy(collator) { it.album }
                .then(byTitle)
            SortOrder.Genre -> compareBy<Song> { it.genre.isEmpty() }
                .thenBy(collator) { it.genre }
                .thenBy(collator) { it.artist }
                .then(byTitle)
            SortOrder.Newest -> compareByDescending<Song> { it.dateAdded }.then(byTitle)
            SortOrder.Oldest -> compareBy<Song> { it.dateAdded }.then(byTitle)
        }
    )
}

internal fun formatDate(epochSeconds: Long): String =
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(epochSeconds * 1000))

/** Each genre and its songs, whatever the capitalisation, with the songs nobody knows about last. */
internal fun genreGroups(songs: List<Song>): List<Pair<String, List<Song>>> =
    songs.groupBy { it.genre.ifEmpty { NO_GENRE }.lowercase() }.values
        .map { it.first().genre.ifEmpty { NO_GENRE } to it }
        .sortedWith(compareBy<Pair<String, List<Song>>> { it.first == NO_GENRE }.thenBy(collator) { it.first })

private val GUESTS = Regex("""\s+\(?(?:feat\.?|ft\.?|featuring)\s+.*""", RegexOption.IGNORE_CASE)

/** The artist a song is filed under: the one named first, without guests ("Joji feat. Clams Casino" is Joji's). */
internal fun primaryArtist(artist: String): String = artist.replace(GUESTS, "").trim().ifEmpty { artist }


// ---------- What the person has organised ----------

/** [cover] names a picture the person chose, kept by [Covers]; empty means the songs' own art makes the cover. */
data class Playlist(val id: String, val name: String, val songPaths: List<String>, val description: String = "", val cover: String = "")

/** A playlist as plain text to share: its name, what it's about, and its songs in order. */
internal fun shareText(playlist: Playlist, songs: List<Song>) = buildString {
    appendLine(playlist.name)
    if (playlist.description.isNotBlank()) appendLine(playlist.description.trim())
    appendLine("${songCount(songs.size)} · ${totalLength(songs)}")
    appendLine()
    songs.forEachIndexed { i, song -> appendLine("${i + 1}. ${song.title} – ${song.artist}") }
}.trimEnd()

/**
 * Pictures people choose for their playlists, copied into Kiku's private storage, cut square and shrunk, so the
 * original can go and a huge photo can't slow Kiku down.
 */
object Covers {
    private lateinit var folder: File
    private val cache = LruCache<String, Art>(12)

    fun attach(context: Context) {
        folder = File(context.filesDir, "covers")
    }

    /** Pictures of playlists deleted earlier: kept for an Undo while Kiku ran, gone at the next start. */
    fun prune(inUse: Set<String>) {
        folder.listFiles()?.filter { it.name !in inUse }?.forEach { it.delete() }
    }

    /** Only a plain name, as Kiku makes them. */
    fun file(name: String): File? = name.takeIf { it.isNotEmpty() && File(it).name == it }?.let { File(folder, it) }

    /** The new cover's name, or null if [uri] isn't a picture Kiku can read. */
    fun import(context: Context, uri: Uri): String? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 600) sample *= 2
        val full = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: return null
        val side = minOf(full.width, full.height)
        // shortcut: the photo's rotation tag is ignored, so a sideways phone photo stays sideways; read EXIF if people mind.
        val square = Bitmap.createBitmap(full, (full.width - side) / 2, (full.height - side) / 2, side, side)
        val small = if (side > 600) Bitmap.createScaledBitmap(square, 600, 600, true) else square
        val name = "${UUID.randomUUID()}.jpg"
        folder.mkdirs()
        File(folder, name).outputStream().use { check(small.compress(Bitmap.CompressFormat.JPEG, 88, it)) }
        name
    }.getOrNull()

    fun delete(name: String) {
        file(name)?.delete()
        synchronized(cache) { cache.snapshot().keys.filter { it.startsWith("$name@") }.forEach { cache.remove(it) } }
    }

    fun cached(name: String, sizePx: Int): Art? = synchronized(cache) { cache.get("$name@$sizePx") }

    suspend fun load(name: String, sizePx: Int): Art? {
        cached(name, sizePx)?.let { return it }
        val file = file(name) ?: return null
        return withContext(Dispatchers.IO) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= sizePx) sample *= 2
            val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return@withContext null
            val p = Palette.from(bmp).generate()
            val color = Color(p.vibrantSwatch?.rgb ?: p.dominantSwatch?.rgb ?: DefaultArtColor.toArgb())
            Art(bmp, color, paletteOf(p, color))
        }?.also { synchronized(cache) { cache.put("$name@$sizePx", it) } }
    }
}

/** The picture chosen for a playlist, if there is one. */
@Composable
internal fun rememberCover(playlist: Playlist?, sizePx: Int): Art? {
    val name = playlist?.cover.orEmpty()
    val art by produceState(name.takeIf { it.isNotEmpty() }?.let { Covers.cached(it, sizePx) }, name) {
        value = name.takeIf { it.isNotEmpty() }?.let { Covers.load(it, sizePx) }
    }
    return art
}

internal const val LIKED_ID = "liked"

private data class SongEdit(val title: String, val artist: String, val album: String, val genre: String)

/**
 * Playlists, edited song details and the sort order, saved in the app's private storage. Songs are tracked by file
 * path rather than MediaStore id: ids can be reassigned when the system rebuilds its media index, which would silently
 * put the wrong songs in a playlist. Edits live here too, so the music files themselves are never changed.
 */
object UserLibrary {
    val playlists = mutableStateListOf<Playlist>()
    var sortOrder by mutableStateOf(SortOrder.TitleAz); private set
    /** Goes up whenever an edit changes how songs read, so the library reloads. */
    var editsVersion by mutableIntStateOf(0); private set
    private val edits = ConcurrentHashMap<String, SongEdit>()
    private var prefs: SharedPreferences? = null

    fun attach(context: Context) {
        if (prefs != null) return
        Covers.attach(context)
        val saved = context.getSharedPreferences("kiku", Context.MODE_PRIVATE)
        prefs = saved
        sortOrder = SortOrder.entries.firstOrNull { it.name == saved.getString("sort", null) } ?: SortOrder.TitleAz
        val list = JSONArray(saved.getString("playlists", "[]"))
        for (i in 0 until list.length()) {
            val playlist = list.getJSONObject(i)
            val paths = playlist.getJSONArray("songs")
            playlists += Playlist(playlist.getString("id"), playlist.getString("name"), List(paths.length()) { paths.getString(it) }, playlist.optString("description"), playlist.optString("cover"))
        }
        Covers.prune(playlists.mapTo(HashSet()) { it.cover })
        val allEdits = JSONObject(saved.getString("edits", "{}").orEmpty())
        for (path in allEdits.keys()) {
            val edit = allEdits.getJSONObject(path)
            edits[path] = SongEdit(edit.getString("title"), edit.getString("artist"), edit.getString("album"), edit.optString("genre"))
        }
    }

    fun sortBy(order: SortOrder) {
        sortOrder = order
        prefs?.edit()?.putString("sort", order.name)?.apply()
    }

    fun withEdits(song: Song) = edits[song.path]?.let { song.copy(title = it.title, artist = it.artist, album = it.album, genre = it.genre.ifEmpty { song.genre }) } ?: song

    fun isEdited(song: Song) = edits.containsKey(song.path)

    fun edit(song: Song, title: String, artist: String, album: String, genre: String) {
        edits[song.path] = SongEdit(title, artist.ifEmpty { UNKNOWN_ARTIST }, album, genre)
        saveEdits()
        forgetLyrics(song)
    }

    fun undoEdit(song: Song) {
        edits.remove(song.path)
        saveEdits()
        forgetLyrics(song)
    }

    fun createPlaylist(name: String, songPaths: List<String> = emptyList(), description: String = "", cover: String = "") {
        playlists += Playlist(UUID.randomUUID().toString(), name, songPaths, description, cover)
        savePlaylists()
    }

    fun editPlaylist(id: String, name: String, description: String, cover: String) = update(id) { it.copy(name = name, description = description, cover = cover) }

    fun toggleSong(id: String, path: String) = update(id) {
        it.copy(songPaths = if (path in it.songPaths) it.songPaths - path else it.songPaths + path)
    }

    fun isLiked(song: Song) = playlists.firstOrNull { it.id == LIKED_ID }?.let { song.path in it.songPaths } == true

    /** Liked songs is an ordinary playlist that appears with the first like. */
    fun toggleLiked(song: Song) {
        if (playlists.none { it.id == LIKED_ID }) playlists.add(0, Playlist(LIKED_ID, "Liked songs", emptyList()))
        toggleSong(LIKED_ID, song.path)
    }

    /** Its picture stays until Kiku next starts, so an Undo can bring the playlist back whole. */
    fun deletePlaylist(id: String) {
        playlists.removeAll { it.id == id }
        savePlaylists()
    }

    /** A playlist deleted by mistake, back where it was. */
    fun restorePlaylist(playlist: Playlist, at: Int) {
        if (playlists.any { it.id == playlist.id }) return
        playlists.add(at.coerceIn(0, playlists.size), playlist)
        savePlaylists()
    }

    /** A song taken out of a playlist by mistake, back where it was. */
    fun putBack(id: String, path: String, at: Int) = update(id) {
        if (path in it.songPaths) it else it.copy(songPaths = it.songPaths.toMutableList().apply { add(at.coerceIn(0, size), path) })
    }

    /** A deleted file takes its playlist entries and edits with it, so a new file at that path starts clean. */
    fun forgetSong(song: Song) {
        for (i in playlists.indices) playlists[i] = playlists[i].copy(songPaths = playlists[i].songPaths - song.path)
        savePlaylists()
        if (edits.remove(song.path) != null) saveEdits()
        GenreSorter.forget(song.path)
    }

    private fun update(id: String, change: (Playlist) -> Playlist) {
        val index = playlists.indexOfFirst { it.id == id }
        if (index >= 0) {
            playlists[index] = change(playlists[index])
            savePlaylists()
        }
    }

    private fun savePlaylists() {
        val saved = prefs ?: return
        val all = JSONArray()
        for (playlist in playlists) {
            all.put(JSONObject().put("id", playlist.id).put("name", playlist.name).put("songs", JSONArray(playlist.songPaths)).put("description", playlist.description).put("cover", playlist.cover))
        }
        saved.edit().putString("playlists", all.toString()).apply()
    }

    private fun saveEdits() {
        val all = JSONObject()
        for ((path, edit) in edits) {
            all.put(path, JSONObject().put("title", edit.title).put("artist", edit.artist).put("album", edit.album).put("genre", edit.genre))
        }
        prefs?.edit()?.putString("edits", all.toString())?.apply()
        editsVersion++
    }
}

internal fun songsIn(playlist: Playlist, all: List<Song>): List<Song> {
    val byPath = all.associateBy { it.path }
    return playlist.songPaths.mapNotNull { byPath[it] } // a file removed outside Kiku simply stops showing
}

// ---------- The Playlists page ----------

@Composable
internal fun PlaylistsScreen(songs: List<Song>?, currentId: Long?, bottomPadding: Dp, actions: SongActions, request: String? = null, onRequestTaken: () -> Unit = {}) {
    // What's open: "p:" and a playlist's id, "g:" and a genre, or null for the overview.
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    // One picked on the Home page.
    LaunchedEffect(request) {
        if (request != null) {
            open = request
            onRequestTaken()
        }
    }
    val overview = rememberLazyListState()
    val all = songs.orEmpty()
    BackHandler(open != null) { open = null }
    AnimatedContent(open, transitionSpec = { pageTransition(forward = targetState != null) }, label = "playlistPage") { page ->
        val playlist = UserLibrary.playlists.firstOrNull { "p:" + it.id == page }
        val genre = page?.takeIf { it.startsWith("g:") }?.drop(2)
        val artist = page?.takeIf { it.startsWith("a:") }?.drop(2)
        when {
            page == null -> PlaylistsOverview(all, overview, bottomPadding, actions, onPlay = { actions.play(sortSongs(it, UserLibrary.sortOrder), 0) }) { open = it }
            playlist != null -> {
                val inPlaylist = remember(all, playlist) { songsIn(playlist, all) }
                SongListPage(
                    inPlaylist, songs == null, "This playlist is empty.\nTap Add songs to fill it.", playlist, currentId, bottomPadding, actions,
                    footer = { if (playlist.id != LIKED_ID) item(contentType = "suggested") { SuggestedSongs(playlist, inPlaylist, all, actions) } },
                ) {
                    item(contentType = "header") { PlaylistHeader(playlist, inPlaylist, all, actions.offerUndo, onBack = { open = null }) }
                }
            }
            genre != null -> {
                val inGenre = remember(all, genre) { all.filter { it.genre.ifEmpty { NO_GENRE }.equals(genre, ignoreCase = true) } }
                SongListPage(inGenre, songs == null, "No songs left in this genre.", null, currentId, bottomPadding, actions) {
                    item(contentType = "header") { CollectionHeader(genre, inGenre, onBack = { open = null }) }
                }
            }
            artist != null -> {
                // Their own songs, then below them the ones made with other artists, as on an artist's page on Spotify.
                // Away from the screen's thread: a big library takes a moment to sort into artists.
                val everyone by produceState<List<ArtistSongs>?>(null, all) { value = withContext(Dispatchers.Default) { artistGroups(all) } }
                val group = everyone?.firstOrNull { it.name.equals(artist, ignoreCase = true) }
                val byArtist = remember(group) { group?.songs.orEmpty() }
                val sections = remember(group) {
                    group?.let { g -> g.own.associate { it.path to "Songs" } + g.shared.associate { it.path to "With other artists" } }.orEmpty()
                }
                SongListPage(byArtist, songs == null || everyone == null, "No songs left by this artist.", null, currentId, bottomPadding, actions, sectionOf = sections) {
                    item(contentType = "header") { CollectionHeader(group?.name ?: artist, byArtist, onBack = { open = null }) }
                }
            }
        }
    }
}

@Composable
private fun PlaylistsOverview(all: List<Song>, state: LazyListState, bottomPadding: Dp, actions: SongActions, onPlay: (List<Song>) -> Unit, onOpen: (String) -> Unit) {
    val liked = UserLibrary.playlists.firstOrNull { it.id == LIKED_ID }?.songPaths.orEmpty()
    val recent = History.recent
    val plays = History.plays
    // The rest of the library that best fits what this person plays and likes.
    val forYou by produceState(emptyList<Song>(), all, recent, plays, liked) {
        value = withContext(Dispatchers.Default) {
            val byPath = all.associateBy { it.path }
            val seed = (recent + liked + plays.entries.sortedByDescending { it.value }.take(20).map { it.key }).distinct().mapNotNull { byPath[it] }
            if (seed.isEmpty()) emptyList() else suggestions(seed, all, plays, liked.toSet(), limit = 20)
        }
    }
    // Everyone credited, a song two artists share under both; the ones played and liked most first.
    val artists by produceState(emptyList<ArtistSongs>(), all, plays, liked) {
        value = withContext(Dispatchers.Default) { byPopularity(artistGroups(all).filter { it.name != UNKNOWN_ARTIST }, plays, liked.toSet()) }
    }
    var menuSong by remember { mutableStateOf<Song?>(null) }
    FollowToTop(state)
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = bottomPadding + 16.dp)) {
        item(contentType = "title") {
            Text(
                "Playlists", fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp,
                modifier = Modifier.statusBarsPadding().padding(start = 20.dp, top = 24.dp, bottom = 10.dp),
            )
        }
        item(contentType = "action") { NewPlaylistRow() }
        items(UserLibrary.playlists.chunked(2), key = { it.first().id }, contentType = { "cards" }) { pair ->
            CardRow(Modifier.animateItem(fadeOutSpec = null)) {
                pair.forEach { playlist ->
                    CollectionCard(playlist.name, songsIn(playlist, all), Modifier.weight(1f), playlist, onPlay) { onOpen("p:" + playlist.id) }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (forYou.isNotEmpty()) shelf("Suggested for you") {
            items(forYou, key = { "s" + it.path }) { song -> SongCard(song, onMenu = { menuSong = song }) { actions.play(forYou, forYou.indexOf(song)) } }
        }
        if (artists.isNotEmpty()) shelf("Artists") {
            items(artists, key = { "a:" + it.name.lowercase() }) { artist -> ArtistTile(artist) { onOpen("a:" + artist.name) } }
        }
    }
    BackToTop(state, bottomPadding)
    }
    menuSong?.let { song ->
        SongMenu(song, null, actions.edited, onDelete = { actions.delete(song) }, onClose = { menuSong = null }, offerUndo = actions.offerUndo)
    }
}

/** An artist as a round picture, their first song's cover, with their name; a tap opens their page. */
@Composable
private fun ArtistTile(artist: ArtistSongs, onOpen: () -> Unit) {
    Column(Modifier.width(112.dp).bounceClick(onOpen), horizontalAlignment = Alignment.CenterHorizontally) {
        ArtImage(rememberArt(artist.songs.first().id, 240), Modifier.size(112.dp).shadow(8.dp, CircleShape).clip(CircleShape))
        Spacer(Modifier.height(8.dp))
        Text(artist.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text(songCount(artist.songs.size), fontSize = 12.sp, color = Subtle, maxLines = 1)
    }
}

/**
 * Under a playlist: songs from the library that fit it, by the artists, genres and albums already in it and by what's
 * played and liked most, each a tap from joining it. One added makes way for the next.
 */
@Composable
private fun SuggestedSongs(playlist: Playlist, songs: List<Song>, all: List<Song>, actions: SongActions) {
    val liked = UserLibrary.playlists.firstOrNull { it.id == LIKED_ID }?.songPaths.orEmpty()
    val plays = History.plays
    val suggested by produceState(emptyList<Song>(), songs, all, plays, liked) {
        value = withContext(Dispatchers.Default) { suggestions(songs, all, plays, liked.toSet()) }
    }
    if (suggested.isEmpty()) return
    Column(Modifier.padding(top = 22.dp)) {
        Text("Suggested songs", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 20.dp))
        Text(
            if (songs.isEmpty()) "What you play most, to start it off" else "By what's in this playlist and what you play most",
            fontSize = 13.sp, color = Subtle, modifier = Modifier.padding(start = 20.dp, top = 2.dp, bottom = 4.dp),
        )
        for (song in suggested) {
            Row(
                Modifier.fillMaxWidth().clickable { actions.play(suggested, suggested.indexOf(song)) }.padding(start = 16.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArtImage(rememberArt(song.id, 160), Modifier.size(54.dp).clip(RoundedCornerShape(8.dp)))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, color = Subtle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton({ UserLibrary.toggleSong(playlist.id, song.path) }) {
                    Icon(Icons.Rounded.AddCircleOutline, "Add ${song.title} to ${playlist.name}", tint = Color.White.copy(alpha = 0.85f))
                }
            }
        }
    }
}

@Composable
private fun CardRow(modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

/** A row in the overview that does something, rather than opening songs. */
@Composable
internal fun ActionRow(icon: ImageVector, label: String, detail: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().bounceClick(onClick)
            .liquidGlass(RoundedCornerShape(22.dp)).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(58.dp).clip(RoundedCornerShape(14.dp)).background(Accent), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(30.dp), tint = Color.Black)
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (detail != null) Text(detail, fontSize = 13.sp, lineHeight = 17.sp, color = Subtle)
        }
    }
}

@Composable
private fun NewPlaylistRow() {
    var creating by remember { mutableStateOf(false) }
    ActionRow(Icons.Rounded.Add, "New playlist") { creating = true }
    if (creating) {
        PlaylistDialog("New playlist", "Create", null, emptyList(), onCancel = { creating = false }) { name, description, cover ->
            UserLibrary.createPlaylist(name, description = description, cover = cover)
            creating = false
        }
    }
}

/** A playlist's cover: the picture chosen for it, or its first four songs' art as a grid, or the one cover when it has fewer. */
@Composable
internal fun PlaylistCover(songs: List<Song>, modifier: Modifier, playlist: Playlist? = null) {
    if (!playlist?.cover.isNullOrEmpty()) {
        ArtImage(rememberCover(playlist, 320), modifier)
    } else if (songs.size < 4) {
        ArtImage(rememberArt(songs.firstOrNull()?.id, 320), modifier)
    } else {
        Column(modifier) {
            songs.take(4).chunked(2).forEach { row ->
                Row(Modifier.weight(1f)) {
                    row.forEach { ArtImage(rememberArt(it.id, 160), Modifier.weight(1f).fillMaxHeight()) }
                }
            }
        }
    }
}

@Composable
private fun CollectionCard(name: String, songs: List<Song>, modifier: Modifier, playlist: Playlist? = null, onPlay: (List<Song>) -> Unit, onOpen: () -> Unit) {
    Column(modifier.bounceClick(onOpen).liquidGlass(RoundedCornerShape(22.dp)).padding(10.dp)) {
        Box {
            PlaylistCover(songs, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)), playlist)
            if (songs.isNotEmpty()) CardPlayButton(name, Modifier.align(Alignment.BottomEnd).padding(8.dp)) { onPlay(songs) }
        }
        Spacer(Modifier.height(8.dp))
        Text(name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(songCount(songs.size), fontSize = 12.sp, color = Subtle)
    }
}

/** Plays a playlist or genre straight from its card, from the top as its page sorts it, without opening it. */
@Composable
private fun CardPlayButton(name: String, modifier: Modifier, onPlay: () -> Unit) {
    Box(
        modifier.size(42.dp).shadow(8.dp, CircleShape).clip(CircleShape).background(Accent).bounceClick(onPlay)
            .semantics { contentDescription = "Play $name" },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(26.dp), tint = Color.Black) }
}

internal fun songCount(count: Int) = "$count ${if (count == 1) "song" else "songs"}"

/** How long a list of songs runs, like "43 min" or "1 hr 12 min". */
internal fun totalLength(songs: List<Song>): String {
    val minutes = (songs.sumOf { it.durationMs } + 30_000) / 60_000
    return if (minutes < 60) "$minutes min" else "${minutes / 60} hr ${minutes % 60} min"
}

/** The top of an opened page: a way back, its big cover with its colour washing down the page, its name and how long it runs. */
@Composable
private fun CollectionHeader(title: String, songs: List<Song>, onBack: () -> Unit, playlist: Playlist? = null) {
    val tint = (rememberCover(playlist, 160) ?: rememberArt(songs.firstOrNull()?.id, 160))?.color ?: DefaultArtColor
    Column(
        Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.45f), Color.Transparent)))
            .statusBarsPadding().padding(bottom = 6.dp),
    ) {
        IconButton(onBack, Modifier.padding(start = 8.dp, top = 4.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        PlaylistCover(
            songs,
            Modifier.align(Alignment.CenterHorizontally).size(190.dp).shadow(24.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp)),
            playlist,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            title, fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        )
        playlist?.description?.takeIf { it.isNotBlank() }?.let {
            Text(
                it, fontSize = 14.sp, lineHeight = 19.sp, color = Color.White.copy(alpha = 0.8f), maxLines = 3, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 4.dp),
            )
        }
        Text(
            if (songs.isEmpty()) songCount(0) else "${songCount(songs.size)} · ${totalLength(songs)}",
            fontSize = 13.sp, color = Subtle, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        )
    }
}

/** An open playlist's header, with adding songs, renaming and deleting. Liked songs can only be added to. */
@Composable
private fun PlaylistHeader(playlist: Playlist, songs: List<Song>, all: List<Song>, offerUndo: (String, () -> Unit) -> Unit, onBack: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Column {
        CollectionHeader(playlist.name, songs, onBack, playlist)
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassPill("Add songs", Icons.Rounded.Add, Modifier.weight(1f)) { picking = true }
            GlassIcon(Icons.Rounded.Share, "Share this playlist") {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText(playlist, songs))
                context.startActivity(Intent.createChooser(send, "Share ${playlist.name}"))
            }
            if (playlist.id != LIKED_ID) {
                GlassIcon(Icons.Rounded.Edit, "Edit name, picture and description") { editing = true }
                GlassIcon(Icons.Rounded.Delete, "Delete playlist") { deleting = true }
            }
        }
    }
    if (editing) {
        PlaylistDialog("Edit details", "Save", playlist, songs, onCancel = { editing = false }) { name, description, cover ->
            UserLibrary.editPlaylist(playlist.id, name, description, cover)
            editing = false
        }
    }
    if (deleting) {
        ConfirmDialog(
            "Delete this playlist?",
            "“${playlist.name}” will be deleted. The songs stay on your device.",
            "Delete", "Keep it",
            onCancel = { deleting = false },
        ) {
            deleting = false
            val at = UserLibrary.playlists.indexOfFirst { it.id == playlist.id }
            UserLibrary.deletePlaylist(playlist.id)
            offerUndo("Deleted “${playlist.name}”") { UserLibrary.restorePlaylist(playlist, at) }
            onBack()
        }
    }
    if (picking) SongPickerSheet(playlist.id, all, onClose = { picking = false })
}

@Composable
private fun GlassIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.bounceClick(onClick).size(48.dp).liquidGlass(RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongPickerSheet(playlistId: String, all: List<Song>, onClose: () -> Unit) {
    val playlist = UserLibrary.playlists.firstOrNull { it.id == playlistId } ?: return
    var query by remember { mutableStateOf("") }
    val search = query.trim()
    val sorted = remember(all, UserLibrary.sortOrder, search) {
        sortSongs(all.filter { s -> search.isEmpty() || s.title.contains(search, ignoreCase = true) || s.artist.contains(search, ignoreCase = true) }, UserLibrary.sortOrder)
    }
    ModalBottomSheet(
        onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetBg,
        contentColor = Color.White,
    ) {
        Text("Add songs", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 24.dp))
        SearchField(query, "Songs, artists", { query = it })
        LazyColumn(Modifier.fillMaxHeight(0.85f).navigationBarsPadding()) {
            items(sorted, key = { it.path }) { song ->
                val added = song.path in playlist.songPaths
                Row(
                    Modifier.fillMaxWidth().clickable { UserLibrary.toggleSong(playlistId, song.path) }.padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ArtImage(rememberArt(song.id, 160), Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artist, fontSize = 13.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(
                        if (added) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                        if (added) "In this playlist" else "Add to this playlist",
                        tint = if (added) Accent else Subtle,
                    )
                }
            }
        }
    }
}

// ---------- A song's menu ----------

private enum class MenuPage { Actions, AddToPlaylist, Edit }

/** What the three dots on a song open: add it to a playlist, edit its details, remove or delete it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SongMenu(song: Song, openPlaylist: Playlist?, onEdited: (Song) -> Unit, onDelete: () -> Unit, onClose: () -> Unit, offerUndo: (String, () -> Unit) -> Unit = { _, _ -> }) {
    var page by remember { mutableStateOf(MenuPage.Actions) }
    when (page) {
        MenuPage.Actions -> ModalBottomSheet(onClose, containerColor = SheetBg, contentColor = Color.White) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
                Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp)) {
                    Text(song.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, fontSize = 14.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val liked = UserLibrary.isLiked(song)
                MenuRow(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) "Remove from Liked songs" else "Like", if (liked) Accent else Color.White) {
                    UserLibrary.toggleLiked(song)
                    onClose()
                }
                MenuRow(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to playlist") { page = MenuPage.AddToPlaylist }
                MenuRow(Icons.Rounded.Edit, "Edit song details") { page = MenuPage.Edit }
                if (openPlaylist != null) {
                    MenuRow(Icons.Rounded.RemoveCircleOutline, "Remove from this playlist") {
                        val at = openPlaylist.songPaths.indexOf(song.path)
                        UserLibrary.toggleSong(openPlaylist.id, song.path)
                        offerUndo("Removed from ${openPlaylist.name}") { UserLibrary.putBack(openPlaylist.id, song.path, at) }
                        onClose()
                    }
                }
                MenuRow(Icons.Rounded.DeleteForever, "Delete from device", DangerText) {
                    onClose()
                    onDelete()
                }
            }
        }
        MenuPage.AddToPlaylist -> AddToPlaylistSheet(song, onClose)
        MenuPage.Edit -> EditSongDialog(song, onEdited, onClose)
    }
}

@Composable
internal fun MenuRow(icon: ImageVector, label: String, tint: Color = Color.White, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint)
        Spacer(Modifier.width(16.dp))
        Text(label, color = tint, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddToPlaylistSheet(song: Song, onClose: () -> Unit) {
    var creating by remember { mutableStateOf(false) }
    ModalBottomSheet(onClose, containerColor = SheetBg, contentColor = Color.White) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp).verticalScroll(rememberScrollState())) {
            Text("Add to playlist", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 24.dp, bottom = 8.dp))
            MenuRow(Icons.Rounded.Add, "New playlist", Accent) { creating = true }
            UserLibrary.playlists.forEach { playlist ->
                val added = song.path in playlist.songPaths
                MenuRow(if (added) Icons.Rounded.CheckCircle else Icons.AutoMirrored.Rounded.QueueMusic, playlist.name, if (added) Accent else Color.White) {
                    UserLibrary.toggleSong(playlist.id, song.path)
                }
            }
        }
    }
    if (creating) {
        PlaylistDialog("New playlist", "Create", null, listOf(song), onCancel = { creating = false }) { name, description, cover ->
            UserLibrary.createPlaylist(name, listOf(song.path), description, cover)
            creating = false
        }
    }
}

/** Fixes a song's details everywhere in Kiku. Lyrics are looked up again with the new names, which also fixes wrong lyrics. */
@Composable
private fun EditSongDialog(song: Song, onEdited: (Song) -> Unit, onClose: () -> Unit) {
    var title by rememberSaveable { mutableStateOf(song.title) }
    var artist by rememberSaveable { mutableStateOf(song.artist.takeUnless { it == UNKNOWN_ARTIST }.orEmpty()) }
    var album by rememberSaveable { mutableStateOf(song.album) }
    var genre by rememberSaveable { mutableStateOf(song.genre) }
    val ready = title.isNotBlank()
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = SheetBg,
        title = { Text("Edit song details", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailField("Title", title) { title = it }
                DetailField("Artist", artist) { artist = it }
                DetailField("Album", album) { album = it }
                DetailField("Genre", genre) { genre = it }
                Text("Changes show in Kiku. The music file itself isn't changed.", fontSize = 12.sp, lineHeight = 16.sp, color = Subtle)
                if (UserLibrary.isEdited(song)) {
                    TextButton({
                        UserLibrary.undoEdit(song)
                        onClose()
                    }) { Text("Undo my edits") }
                }
            }
        },
        confirmButton = {
            TextButton(
                {
                    val newTitle = title.trim()
                    val newArtist = artist.trim()
                    val newAlbum = album.trim()
                    val newGenre = cleanGenre(genre).orEmpty()
                    UserLibrary.edit(song, newTitle, newArtist, newAlbum, newGenre)
                    onEdited(song.copy(title = newTitle, artist = newArtist.ifEmpty { UNKNOWN_ARTIST }, album = newAlbum, genre = newGenre))
                    onClose()
                },
                enabled = ready,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

@Composable
private fun DetailField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, { onChange(it.take(200)) },
        label = { Text(label) },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        modifier = Modifier.fillMaxWidth(),
    )
}

// ---------- Dialogs ----------

/**
 * A playlist's name, picture and description, for a new playlist or one being edited. A chosen picture is copied in
 * straight away so it can be shown, and deleted again if it ends up unused.
 */
@Composable
private fun PlaylistDialog(
    title: String,
    confirm: String,
    start: Playlist?,
    songs: List<Song>,
    onCancel: () -> Unit,
    onDone: (name: String, description: String, cover: String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(start?.name.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(start?.description.orEmpty()) }
    var cover by rememberSaveable { mutableStateOf(start?.cover.orEmpty()) }
    var importing by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun useCover(next: String) {
        if (cover != start?.cover) Covers.delete(cover) // one chosen in this dialog, now replaced
        cover = next
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            importing = true
            scope.launch {
                val copied = withContext(Dispatchers.IO) { Covers.import(context, uri) }
                importing = false
                problem = if (copied == null) "Kiku couldn't open that picture." else null
                copied?.let(::useCover)
            }
        }
    }
    fun choose() = pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    fun cancel() {
        if (cover != start?.cover) Covers.delete(cover)
        onCancel()
    }
    AlertDialog(
        onDismissRequest = ::cancel,
        containerColor = SheetBg,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(84.dp).clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = if (cover.isEmpty()) "Choose a picture" else "Change the picture") { choose() },
                        contentAlignment = Alignment.Center,
                    ) {
                        PlaylistCover(songs, Modifier.fillMaxSize(), Playlist("", name, emptyList(), cover = cover))
                        if (importing) CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp)
                        else if (cover.isEmpty()) Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(30.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        TextButton(::choose) { Text(if (cover.isEmpty()) "Choose a picture" else "Change picture") }
                        if (cover.isNotEmpty()) TextButton({ useCover("") }) { Text("Remove picture", color = DangerText) }
                    }
                }
                OutlinedTextField(
                    name, { name = it.take(60) },
                    placeholder = { Text("Playlist name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    description, { description = it.take(300) },
                    placeholder = { Text("Description (optional)") },
                    minLines = 2, maxLines = 4,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                problem?.let { Text(it, color = DangerText, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            TextButton(
                {
                    if (start != null && start.cover != cover) Covers.delete(start.cover) // the picture it had before
                    onDone(name.trim(), description.trim(), cover)
                },
                enabled = name.isNotBlank(),
            ) { Text(confirm) }
        },
        dismissButton = { TextButton(::cancel) { Text("Cancel") } },
    )
}

@Composable
internal fun ConfirmDialog(title: String, message: String, confirm: String, cancel: String, onCancel: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = Color(0xFF1B1B20),
        icon = { Icon(Icons.Rounded.DeleteForever, null, tint = Danger) },
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = { Text(message, textAlign = TextAlign.Center) },
        confirmButton = { TextButton(onConfirm) { Text(confirm, color = DangerText, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onCancel) { Text(cancel) } },
    )
}
