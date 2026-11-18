package com.kiku.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

private const val LOOKUP_PAUSE_MS = 3_200L // Apple's search allows about 20 requests a minute

/** The many ways tags spell one genre, by their lower-case spelling. */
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
private val NOT_GENRES = setOf("unknown", "<unknown>", "other", "others", "none", "genre", "misc", "music", "various")

/**
 * A genre in one readable spelling, or "" for the placeholders taggers leave behind. A tag naming several ("Trap;
 * Hip-Hop", "Hip-Hop/Rap") files the song under its first, and spellings of one genre ("rap", "Hip Hop") meet as one.
 */
fun cleanGenre(raw: String?): String {
    val whole = raw?.trim().orEmpty().replace(Regex("\\s+"), " ")
    SAME_GENRE[whole.lowercase()]?.let { return it }
    val text = whole.split(';', ',', '/', '|', '\u0000').map { it.trim() }.firstOrNull { it.any(Char::isLetter) } ?: return ""
    if (text.lowercase() in NOT_GENRES) return ""
    SAME_GENRE[text.lowercase()]?.let { return it }
    // "dance" and "Dance" are the same genre; all-lower-case tags get capitals so they read like the rest.
    return if (text == text.lowercase()) text.split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) } else text
}

/**
 * Genres for the songs whose files don't name one, looked up on Apple's iTunes search by artist and title once the
 * person agrees, one song every few seconds, and remembered so each is only asked about once.
 */
object GenreFinder {
    /** Songs still to look up, while looking. */
    var remaining by mutableIntStateOf(0); private set
    /** Whether the person said yes, no, or hasn't been asked (null). */
    var allowed by mutableStateOf(Store.genreLookup); private set
    private val file get() = File(Folders.data, "genres.json")
    private val found = ConcurrentHashMap<String, String>() // by file path; "" when nothing matched

    init {
        runCatching { JSONObject(file.readText()).let { json -> json.keySet().forEach { found[it] = json.getString(it) } } }
    }

    fun foundFor(path: String) = found[path].orEmpty()

    fun answer(yes: Boolean) {
        allowed = yes
        Store.genreLookup = yes
        Store.save()
        if (yes) MusicLibrary.reload() // which looks the missing ones up
    }

    /** Looks up the genres [songs] are missing, if the person agreed, handing each batch found to [apply]. */
    suspend fun fillIn(songs: List<Song>, apply: (Map<String, String>) -> Unit) {
        if (allowed != true) return
        val missing = songs.filter { it.genre.isEmpty() && it.online == null && !found.containsKey(it.path) }
        if (missing.isEmpty()) return
        try {
            for ((done, song) in missing.withIndex()) {
                remaining = missing.size - done
                found[song.path] = withContext(Dispatchers.IO) { lookUp(song) }
                if (done % 5 == 4) publish(apply)
                delay(LOOKUP_PAUSE_MS)
            }
        } catch (_: IOException) {
            // Offline or told to slow down: the rest wait for the next look.
        } finally {
            remaining = 0
            publish(apply)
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

    private fun publish(apply: (Map<String, String>) -> Unit) {
        runCatching { file.writeText(JSONObject(found as Map<*, *>).toString()) }
        apply(found.filterValues { it.isNotEmpty() })
    }
}

/** True if one name holds the other as whole words, which allows for extras like "feat. Someone" or "(Remastered)". */
internal fun sameName(a: String, b: String): Boolean {
    val x = " ${normalized(a)} "
    val y = " ${normalized(b)} "
    return x.isNotBlank() && y.isNotBlank() && (x in y || y in x)
}
