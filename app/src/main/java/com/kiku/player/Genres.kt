package com.kiku.player

import android.content.Context
import android.content.SharedPreferences
import android.provider.MediaStore.Audio.Genres
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** What a song with no known genre is filed under. */
internal const val NO_GENRE = "Other"

private const val LOOKUP_PAUSE_MS = 3_200L // Apple's search allows about 20 requests a minute
private val NOT_GENRES = setOf("unknown", "<unknown>", "other", "none", "genre", "misc", "music")

/** The many ways tags spell one genre, by their lower-case spelling, as on Windows. */
private val SAME_GENRE = mapOf(
    "hip hop" to "Hip-Hop", "hip-hop" to "Hip-Hop", "hiphop" to "Hip-Hop", "rap" to "Hip-Hop", "hip-hop/rap" to "Hip-Hop", "rap/hip hop" to "Hip-Hop",
    "r&b" to "R&B", "rnb" to "R&B", "r'n'b" to "R&B", "r & b" to "R&B", "rhythm and blues" to "R&B", "r&b/soul" to "R&B",
    "electronica" to "Electronic", "electro" to "Electronic", "edm" to "Electronic",
    "alt" to "Alternative", "alt rock" to "Alternative", "alt-rock" to "Alternative", "alternative rock" to "Alternative",
    "kpop" to "K-Pop", "k pop" to "K-Pop", "k-pop" to "K-Pop", "jpop" to "J-Pop", "j pop" to "J-Pop", "j-pop" to "J-Pop",
    "lofi" to "Lo-Fi", "lo fi" to "Lo-Fi", "lo-fi" to "Lo-Fi",
    "ost" to "Soundtrack", "original soundtrack" to "Soundtrack", "soundtracks" to "Soundtrack", "score" to "Soundtrack",
    "singer/songwriter" to "Singer-Songwriter", "singer-songwriter" to "Singer-Songwriter", "singer songwriter" to "Singer-Songwriter",
)

/**
 * A genre in one readable spelling, or null for the placeholders that tagging tools leave behind. A tag naming several
 * ("Trap; Hip-Hop", "Hip-Hop/Rap") files the song under its first, and spellings of one genre ("rap", "Hip Hop") meet.
 */
internal fun cleanGenre(raw: String?): String? {
    val whole = raw.orEmpty().trim().replace(Regex("\\s+"), " ")
    SAME_GENRE[whole.lowercase()]?.let { return it }
    val genre = whole.split(';', ',', '/', '|').map { it.trim() }.firstOrNull { part -> part.any { it.isLetter() } } ?: return null
    if (genre.lowercase() in NOT_GENRES) return null
    SAME_GENRE[genre.lowercase()]?.let { return it }
    return if (genre == genre.lowercase()) genre.split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) } else genre
}

/** True if one name holds the other as whole words, which allows for extras like "feat. Someone" or "(Remastered)". */
internal fun sameName(a: String, b: String): Boolean {
    val x = " ${normalized(a)} "
    val y = " ${normalized(b)} "
    return x.isNotBlank() && y.isNotBlank() && (x in y || y in x)
}

/** The genres the files themselves name, by song id. A device without the table simply has none to offer. */
internal fun loadGenres(context: Context): Map<Long, String> = runCatching {
    val songGenres = HashMap<Long, String>()
    context.contentResolver.query(Genres.EXTERNAL_CONTENT_URI, arrayOf(Genres._ID, Genres.NAME), null, null, null)?.use { genres ->
        while (genres.moveToNext()) {
            val name = cleanGenre(genres.getString(1)) ?: continue
            val members = Genres.Members.getContentUri("external", genres.getLong(0))
            context.contentResolver.query(members, arrayOf(Genres.Members.AUDIO_ID), null, null, null)?.use { songs ->
                while (songs.moveToNext()) songGenres[songs.getLong(0)] = name
            }
        }
    }
    songGenres
}.getOrDefault(emptyMap())

/**
 * Arranging the library by genre. Most genres come from the files; once the person agrees, the rest are looked up on
 * Apple's iTunes search, one song at a time, and remembered so each song is only ever asked about once.
 */
object GenreSorter {
    var asked by mutableStateOf(false); private set
    var arranged by mutableStateOf(false); private set
    /** Songs still to look up, while looking. */
    var remaining by mutableIntStateOf(0); private set
    /** Goes up as lookups finish, so the library reloads with what was found. */
    var version by mutableIntStateOf(0); private set
    private val found = ConcurrentHashMap<String, String>() // by file path; empty when nothing matched
    private var prefs: SharedPreferences? = null

    fun attach(context: Context) {
        if (prefs != null) return
        val saved = context.getSharedPreferences("kiku", Context.MODE_PRIVATE)
        prefs = saved
        asked = saved.getBoolean("genre_asked", false)
        arranged = saved.getBoolean("genre_arranged", false)
        val all = JSONObject(saved.getString("genre_found", "{}").orEmpty())
        for (path in all.keys()) found[path] = all.getString(path)
    }

    fun answer(arrange: Boolean) {
        asked = true
        arranged = arrange
        prefs?.edit()?.putBoolean("genre_asked", true)?.putBoolean("genre_arranged", arrange)?.apply()
        if (arrange) UserLibrary.sortBy(SortOrder.Genre)
        else if (UserLibrary.sortOrder == SortOrder.Genre) UserLibrary.sortBy(SortOrder.TitleAz)
    }

    fun foundFor(path: String) = found[path].orEmpty()

    fun forget(path: String) {
        if (found.remove(path) != null) publish()
    }

    suspend fun fillIn(songs: List<Song>) {
        val missing = songs.filter { it.genre.isEmpty() && !found.containsKey(it.path) }
        if (missing.isEmpty()) return
        try {
            for ((done, song) in missing.withIndex()) {
                remaining = missing.size - done
                found[song.path] = withContext(Dispatchers.IO) { lookUp(song) }
                if (done % 10 == 9) publish()
                delay(LOOKUP_PAUSE_MS)
            }
        } catch (_: IOException) {
            // Offline or told to slow down: the rest wait for the next launch.
        } finally {
            remaining = 0
            publish()
        }
    }

    private fun lookUp(song: Song): String {
        val artist = song.artist.takeUnless { it == UNKNOWN_ARTIST }
        val term = URLEncoder.encode(listOfNotNull(artist, song.title).joinToString(" "), "UTF-8")
        val body = httpGet("https://itunes.apple.com/search?media=music&entity=song&limit=5&term=$term") ?: return ""
        // A search also returns things that are merely similar, and a wrong genre is worse than none.
        return runCatching {
            val results = JSONObject(body).getJSONArray("results")
            (0 until results.length()).map(results::getJSONObject).firstOrNull { result ->
                // With no artist, the title has to name both, like a file called "The Weeknd - Blinding Lights".
                sameName(result.getString("artistName"), artist ?: song.title) && (artist != null || sameName(result.getString("trackName"), song.title))
            }?.let { cleanGenre(it.getString("primaryGenreName")) }
        }.getOrNull().orEmpty()
    }

    private fun publish() {
        prefs?.edit()?.putString("genre_found", JSONObject(found as Map<*, *>).toString())?.apply()
        version++
    }
}

/** Asked once, when there's a library to arrange. Saying no can be changed later in Settings or on the Playlists page. */
@Composable
internal fun GenrePrompt() {
    AlertDialog(
        onDismissRequest = { GenreSorter.answer(false) },
        containerColor = Color(0xFF1B1B20),
        icon = { Icon(Icons.Rounded.Category, null, tint = Accent) },
        title = { Text("Arrange your music by genre?", fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) },
        text = {
            Text(
                "Kiku will sort your songs into genres like Pop and Rock. It reads each file's details first, " +
                    "then looks up the rest online by title and artist.",
                textAlign = TextAlign.Center,
            )
        },
        confirmButton = { TextButton({ GenreSorter.answer(true) }) { Text("Arrange", color = Accent, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton({ GenreSorter.answer(false) }) { Text("Not now") } },
    )
}
