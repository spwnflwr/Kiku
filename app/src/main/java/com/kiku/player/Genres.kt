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

// unknown genre
internal const val NO_GENRE = "Other"

private const val LOOKUP_PAUSE_MS = 3_200L // ~20 req/min or apple bans us
private val NOT_GENRES = setOf("unknown", "<unknown>", "other", "none", "genre", "misc", "music")

// all the dumbass ways tags spell one genre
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

// clean genre, "Hip-Hop/Rap; Trap" ass tags
internal fun cleanGenre(raw: String?): String? {
    val whole = raw.orEmpty().trim().replace(Regex("\\s+"), " ")
    SAME_GENRE[whole.lowercase()]?.let { return it }
    val genre = whole.split(';', ',', '/', '|').map { it.trim() }.firstOrNull { part -> part.any { it.isLetter() } } ?: return null
    if (genre.lowercase() in NOT_GENRES) return null
    SAME_GENRE[genre.lowercase()]?.let { return it }
    return if (genre == genre.lowercase()) genre.split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) } else genre
}

// whole word match
internal fun sameName(a: String, b: String): Boolean {
    val x = " ${normalized(a)} "
    val y = " ${normalized(b)} "
    return x.isNotBlank() && y.isNotBlank() && (x in y || y in x)
}

// file genres by id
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

// genre lookup
object GenreSorter {
    var asked by mutableStateOf(false); private set
    var arranged by mutableStateOf(false); private set
    // todo
    var remaining by mutableIntStateOf(0); private set
    // bump to reload
    var version by mutableIntStateOf(0); private set
    private val found = ConcurrentHashMap<String, String>() // by path, empty = no match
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
            // offline or throttled, try later
        } finally {
            remaining = 0
            publish()
        }
    }

    private fun lookUp(song: Song): String {
        val artist = song.artist.takeUnless { it == UNKNOWN_ARTIST }
        val term = URLEncoder.encode(listOfNotNull(artist, song.title).joinToString(" "), "UTF-8")
        val body = httpGet("https://itunes.apple.com/search?media=music&entity=song&limit=5&term=$term") ?: return ""
        // strict match, a wrong genre is worse than none
        return runCatching {
            val results = JSONObject(body).getJSONArray("results")
            (0 until results.length()).map(results::getJSONObject).firstOrNull { result ->
                // no artist = title has both, filename tags are a mess
                sameName(result.getString("artistName"), artist ?: song.title) && (artist != null || sameName(result.getString("trackName"), song.title))
            }?.let { cleanGenre(it.getString("primaryGenreName")) }
        }.getOrNull().orEmpty()
    }

    private fun publish() {
        prefs?.edit()?.putString("genre_found", JSONObject(found as Map<*, *>).toString())?.apply()
        version++
    }
}

// ask once and shut up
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
