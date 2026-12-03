package com.kiku.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

// free song or radio station
data class FreeTrack(
    // id like audius:xyz
    val key: String,
    val title: String,
    val artist: String,
    val album: String,
    // 0 = radio, never ends
    val durationMs: Long,
    val streamUrl: String,
    val artUrl: String?,
    // source name
    val source: String,
    // cc licence
    val license: String? = null,
    // station info
    val details: String = "",
) {
    val live get() = key.startsWith("radio:")
}

private const val AUDIUS = "https://api.audius.co/v1"
private const val OPENVERSE = "https://api.openverse.org/v1/audio/"
private const val RADIO = "https://all.api.radio-browser.info/json"
private const val APP_NAME = "Kiku" // audius wants us to say hi
private const val STATION_ORDER = "hidebroken=true&is_https=true&order=clickcount&reverse=true&limit=30"
private val AUDIUS_ID = Regex("[A-Za-z0-9]{1,32}")
private val STATION_ID = Regex("[0-9a-fA-F-]{36}")
private val COUNTRY = Regex("[A-Z]{2}")

// optString returns the string "null" ffs, hence isNull
private fun JSONObject.field(key: String) = if (isNull(key)) null else optString(key).trim().ifEmpty { null }

private fun isHttps(url: String) = url.startsWith("https://")

internal fun parseAudius(json: String): List<FreeTrack> {
    val list = JSONObject(json).optJSONArray("data") ?: return emptyList()
    return (0 until list.length()).mapNotNull { i ->
        val t = list.optJSONObject(i) ?: return@mapNotNull null
        val id = t.field("id")?.takeIf { AUDIUS_ID.matches(it) } ?: return@mapNotNull null
        // only full public songs, no paywalled crap
        val open = t.optBoolean("is_streamable") && !t.optBoolean("is_delete") && t.isNull("stream_conditions") &&
            t.optJSONObject("access")?.optBoolean("stream", true) != false
        if (!open) return@mapNotNull null
        FreeTrack(
            key = "audius:$id",
            title = t.field("title") ?: return@mapNotNull null,
            artist = t.optJSONObject("user")?.field("name") ?: UNKNOWN_ARTIST,
            album = "",
            durationMs = t.optLong("duration") * 1000,
            streamUrl = "$AUDIUS/tracks/$id/stream?app_name=$APP_NAME",
            artUrl = t.optJSONObject("artwork")?.let { it.field("480x480") ?: it.field("150x150") }?.takeIf(::isHttps),
            source = "Audius",
        )
    }
}

internal fun parseOpenverse(json: String): List<FreeTrack> {
    val list = JSONObject(json).optJSONArray("results") ?: return emptyList()
    return (0 until list.length()).mapNotNull { i ->
        val r = list.optJSONObject(i) ?: return@mapNotNull null
        FreeTrack(
            key = "openverse:${r.field("id") ?: return@mapNotNull null}",
            title = r.field("title") ?: return@mapNotNull null,
            artist = r.field("creator") ?: UNKNOWN_ARTIST,
            album = r.optJSONObject("audio_set")?.field("title").orEmpty(),
            durationMs = r.optLong("duration"),
            streamUrl = r.field("url")?.takeIf(::isHttps) ?: return@mapNotNull null,
            artUrl = r.field("thumbnail")?.takeIf(::isHttps),
            source = when (val source = r.field("source") ?: r.field("provider")) {
                "jamendo" -> "Jamendo"
                "ccmixter" -> "ccMixter"
                "wikimedia_audio", "wikimedia" -> "Wikimedia Commons"
                "freesound" -> "Freesound"
                null -> "Openverse"
                else -> source.replaceFirstChar(Char::uppercase)
            },
            license = licenseName(r.field("license"), r.field("license_version")),
        )
    }
}

// licence name
internal fun licenseName(license: String?, version: String?) = when (license?.lowercase()) {
    null -> null
    "cc0" -> "CC0"
    "pdm" -> "Public domain"
    else -> "CC ${license.uppercase()} ${version.orEmpty()}".trim()
}

internal fun parseStations(json: String): List<FreeTrack> {
    val list = JSONArray(json)
    return (0 until list.length()).mapNotNull { i ->
        val s = list.optJSONObject(i) ?: return@mapNotNull null
        // https only, no hls shit
        if (s.optInt("hls") != 0 || s.optInt("lastcheckok", 1) != 1) return@mapNotNull null
        val tags = s.field("tags").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(2)
            .joinToString(", ") { it.replaceFirstChar(Char::uppercase) }
        val bitrate = s.optInt("bitrate")
        val codec = s.field("codec")?.takeUnless { it.equals("unknown", ignoreCase = true) }
        FreeTrack(
            key = "radio:${s.field("stationuuid")?.takeIf { STATION_ID.matches(it) } ?: return@mapNotNull null}",
            title = s.field("name") ?: return@mapNotNull null,
            artist = tags.ifEmpty { "Live radio" },
            album = "",
            durationMs = 0,
            streamUrl = s.field("url_resolved")?.takeIf(::isHttps) ?: return@mapNotNull null,
            artUrl = s.field("favicon")?.takeIf(::isHttps),
            source = "Radio",
            details = listOfNotNull(s.field("country"), codec?.let { if (bitrate > 0) "$it $bitrate kbps" else it }).joinToString("  ·  "),
        )
    }
}

// all catalogs merged
internal fun rankFree(tracks: List<FreeTrack>, query: String) =
    if (query.isBlank()) tracks else tracks.sortedByDescending { relevance(it.title, it.artist, query) }

// cover pic, https + not huge or memory dies
internal fun downloadPicture(url: String): ByteArray? {
    if (!isHttps(url)) return null
    val conn = URL(url).openConnection() as HttpURLConnection
    return try {
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("User-Agent", "Kiku/${BuildConfig.VERSION_NAME} (Android)")
        if (conn.responseCode != 200) return null
        conn.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(chunk)
                if (count < 0) break
                out.write(chunk, 0, count)
                if (out.size() > 6 shl 20) return null
            }
            out.toByteArray()
        }
    } finally {
        conn.disconnect()
    }
}

// free music search
object FreeMusic {
    // current query
    var query by mutableStateOf<String?>(null); private set
    var songs by mutableStateOf<List<FreeTrack>>(emptyList()); private set
    var stations by mutableStateOf<List<FreeTrack>>(emptyList()); private set
    var findingSongs by mutableStateOf(false); private set
    var findingStations by mutableStateOf(false); private set
    // everything offline, rip
    var songsUnreachable by mutableStateOf(false); private set
    var stationsUnreachable by mutableStateOf(false); private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    // search counter so old slow answers dont fuck up new ones
    @Volatile private var generation = 0
    // songs by media id
    private val playing = ConcurrentHashMap<String, Song>()

    // empty = popular
    fun search(text: String) = start(text.trim())

    // popular stuff
    fun showPopular() {
        if (query == null || (query == "" && songsUnreachable && stationsUnreachable)) start("")
    }

    private fun start(q: String) {
        job?.cancel()
        val mine = synchronized(this) { ++generation }
        query = q
        songs = emptyList()
        stations = emptyList()
        findingSongs = true
        findingStations = true
        songsUnreachable = false
        stationsUnreachable = false
        val songSources: List<() -> List<FreeTrack>> =
            if (q.isEmpty()) listOf(::audiusTrending) else listOf({ audiusSearch(q) }, { openverseSearch(q) })
        val stationSources: List<() -> List<FreeTrack>> =
            if (q.isEmpty()) listOf(::popularStations) else listOf({ stationsNamed(q) }, { stationsTagged(q) })
        job = scope.launch {
            gather(mine, songSources, { rankFree(it, q) }) { found, done, unreachable ->
                songs = found
                if (done) {
                    findingSongs = false
                    songsUnreachable = unreachable
                }
            }
            // name match first
            gather(mine, stationSources, { it.distinctBy(FreeTrack::key) }) { found, done, unreachable ->
                stations = found
                if (done) {
                    findingStations = false
                    stationsUnreachable = unreachable
                }
            }
        }
    }

    // ask everyone at once, show whoever answers first
    private fun CoroutineScope.gather(
        search: Int,
        sources: List<() -> List<FreeTrack>>,
        arrange: (List<FreeTrack>) -> List<FreeTrack>,
        publish: (found: List<FreeTrack>, done: Boolean, unreachable: Boolean) -> Unit,
    ) {
        val answers = arrayOfNulls<List<FreeTrack>>(sources.size)
        var answered = 0
        var failed = 0
        sources.forEachIndexed { index, source ->
            launch {
                val got = runCatching(source).getOrNull()
                synchronized(this@FreeMusic) {
                    if (!isActive || search != generation) return@launch // newer search took over, fuck this one
                    answers[index] = got.orEmpty()
                    answered++
                    if (got == null) failed++
                    publish(arrange(answers.filterNotNull().flatten()), answered == sources.size, failed == sources.size)
                }
            }
        }
    }

    private fun fetch(url: String) = httpGet(url) ?: throw IOException("Not found")
    private fun enc(text: String) = URLEncoder.encode(text, "UTF-8")

    private fun audiusSearch(q: String) = parseAudius(fetch("$AUDIUS/tracks/search?query=${enc(q)}&app_name=$APP_NAME&limit=25"))
    private fun audiusTrending() = parseAudius(fetch("$AUDIUS/tracks/trending?app_name=$APP_NAME&limit=25"))
    private fun openverseSearch(q: String) = parseOpenverse(fetch("$OPENVERSE?q=${enc(q)}&category=music&page_size=20"))
    private fun stationsNamed(q: String) = parseStations(fetch("$RADIO/stations/search?name=${enc(q)}&$STATION_ORDER"))
    private fun stationsTagged(q: String) = parseStations(fetch("$RADIO/stations/search?tag=${enc(q.lowercase())}&$STATION_ORDER"))

    // local stations first
    private fun popularStations(): List<FreeTrack> {
        val country = Locale.getDefault().country.takeIf { COUNTRY.matches(it) }
        val local = country?.let { runCatching { parseStations(fetch("$RADIO/stations/search?countrycode=$it&$STATION_ORDER")) }.getOrNull() }.orEmpty()
        return if (local.size >= 10) local else local + parseStations(fetch("$RADIO/stations/search?$STATION_ORDER"))
    }

    // negative id so it never clashes with a library song
    fun idOf(track: FreeTrack) = UUID.nameUUIDFromBytes(track.key.toByteArray()).mostSignificantBits or Long.MIN_VALUE

    // remember tracks
    fun asSongs(tracks: List<FreeTrack>): List<Song> = tracks.map { track ->
        Song(
            id = idOf(track),
            title = track.title,
            artist = track.artist,
            album = track.album,
            durationMs = track.durationMs,
            mimeType = "",
            path = track.streamUrl,
            dateAdded = 0,
            online = track,
        ).also { playing[it.id.toString()] = it }
    }

    fun songOf(mediaId: String?): Song? = mediaId?.let { playing[it] }
    fun songOf(id: Long): Song? = playing[id.toString()]

    // radio-browser wants a click count, fine
    fun countPlay(track: FreeTrack) {
        if (track.live) scope.launch { runCatching { httpGet("$RADIO/url/${track.key.removePrefix("radio:")}") } }
    }
}
