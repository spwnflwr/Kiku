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

private const val LOOKUP_PAUSE_MS = 3_200L // ~20 req/min or apple bans our ass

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
private val NOT_GENRES = setOf("unknown", "<unknown>", "other", "others", "none", "genre", "misc", "music", "various")

// clean genre. "Trap; Hip-Hop" ass tags, first one wins
fun cleanGenre(raw: String?): String {
    val whole = raw?.trim().orEmpty().replace(Regex("\\s+"), " ")
    SAME_GENRE[whole.lowercase()]?.let { return it }
    val text = whole.split(';', ',', '/', '|', '\u0000').map { it.trim() }.firstOrNull { it.any(Char::isLetter) } ?: return ""
    if (text.lowercase() in NOT_GENRES) return ""
    SAME_GENRE[text.lowercase()]?.let { return it }
    // fix caps, "dance" and "Dance" bitch please
    return if (text == text.lowercase()) text.split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) } else text
}

// itunes genre lookup, slow on purpose so we dont get banned
object GenreFinder {
    // todo list
    var remaining by mutableIntStateOf(0); private set
    // yes/no/null
    var allowed by mutableStateOf(Store.genreLookup); private set
    private val file get() = File(Folders.data, "genres.json")
    private val found = ConcurrentHashMap<String, String>() // by path, "" = no match

    init {
        runCatching { JSONObject(file.readText()).let { json -> json.keySet().forEach { found[it] = json.getString(it) } } }
    }

    fun foundFor(path: String) = found[path].orEmpty()

    fun answer(yes: Boolean) {
        allowed = yes
        Store.genreLookup = yes
        Store.save()
        if (yes) MusicLibrary.reload() // the looker-upper lol
    }

    // look up missing genres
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
            // offline or rate limited, fuck it, later
        } finally {
            remaining = 0
            publish(apply)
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
                // no artist = title has both
                sameName(result.getString("artistName"), artist ?: song.title) && (artist != null || sameName(result.getString("trackName"), song.title))
            }?.let { cleanGenre(it.getString("primaryGenreName")) }
        }.getOrNull().orEmpty()
    }

    private fun publish(apply: (Map<String, String>) -> Unit) {
        runCatching { file.writeText(JSONObject(found as Map<*, *>).toString()) }
        apply(found.filterValues { it.isNotEmpty() })
    }
}

// whole word match
internal fun sameName(a: String, b: String): Boolean {
    val x = " ${normalized(a)} "
    val y = " ${normalized(b)} "
    return x.isNotBlank() && y.isNotBlank() && (x in y || y in x)
}
