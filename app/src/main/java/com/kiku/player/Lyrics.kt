package com.kiku.player

import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class LyricLine(val timeMs: Long, val text: String)

sealed interface Lyrics {
    data object Loading : Lyrics
    data object NotFound : Lyrics
    data object Failed : Lyrics
    data class Synced(val lines: List<LyricLine>) : Lyrics
    data class Plain(val text: String) : Lyrics
}

private val cache = ConcurrentHashMap<Long, Lyrics>()
private val lookup = Mutex() // one at a time, so two screens asking for a song can't download or write it twice

/**
 * The lyrics for a song: from memory, else the song's .txt file, else lrclib.net (free, no key), which then gets
 * saved as that .txt. Timed lyrics keep their timestamps in the file, so they still scroll along offline.
 */
suspend fun fetchLyrics(song: Song): Lyrics = cache[song.id] ?: lookup.withLock {
    cache[song.id] ?: withContext(Dispatchers.IO) {
        val file = lyricsFile(song)
        // shortcut: after a reinstall on Android 11+ the old .txt belongs to the old install and can't be read or
        // replaced, so that song re-downloads each launch until the file is deleted; use MediaStore if that matters.
        val saved = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
        saved?.let(::lyricsFromText) ?: downloadLyrics(song, file)
    }.also { if (it != Lyrics.Failed) cache[song.id] = it } // failures stay uncached so they retry next time
}

/** After a song is renamed its old lyrics may be wrong, so they're looked up again under the new name. */
fun forgetLyrics(song: Song) {
    cache.remove(song.id)
}

private fun lyricsFile(song: Song) = File(
    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
    "Kiku/Lyrics/${lyricsFileName(song.artist, song.title)}",
)

/** Tags come from the music file, so they can't be trusted not to contain path separators. */
internal fun cleanFileName(name: String) = name.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").trim()

internal fun lyricsFileName(artist: String, title: String) = cleanFileName("$artist - $title").take(150).trim() + ".txt"

internal fun lyricsFromText(text: String): Lyrics =
    parseLrc(text).takeIf { it.isNotEmpty() }?.let { Lyrics.Synced(it) } ?: Lyrics.Plain(text.trim())

private fun downloadLyrics(song: Song, file: File): Lyrics {
    val title = song.title.replace(Regex("""\s*[(\[].*?[)\]]"""), "").trim().ifEmpty { song.title }
    val artist = song.artist.takeUnless { it == UNKNOWN_ARTIST }
    val queries = buildList {
        if (artist != null) {
            add("get?track_name=${enc(song.title)}&artist_name=${enc(artist)}&album_name=${enc(song.album)}&duration=${song.durationMs / 1000}")
            add("search?track_name=${enc(title)}&artist_name=${enc(artist)}")
        }
        add("search?q=${enc(listOfNotNull(title, artist).joinToString(" "))}")
    }
    return try {
        val text = queries.firstNotNullOfOrNull { query ->
            httpGet("https://lrclib.net/api/$query")?.let { pickLyrics(it, song.durationMs / 1000.0) }
        } ?: return Lyrics.NotFound
        // A failed save only means downloading again next time.
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(text)
        }
        lyricsFromText(text)
    } catch (e: IOException) {
        Lyrics.Failed
    } catch (e: JSONException) {
        Lyrics.Failed
    }
}

/** The `get` endpoint returns one object; `search` returns a list, where timed lyrics of the right length win. */
private fun pickLyrics(body: String, seconds: Double): String? {
    if (!body.trimStart().startsWith("[")) return JSONObject(body).lyricsText()
    val all = JSONArray(body).let { list -> List(list.length()) { list.getJSONObject(it) } }
    val close = all.filter { abs(it.optDouble("duration", 0.0) - seconds) < 5 }.ifEmpty { all }
    return close.firstOrNull { it.text("syncedLyrics") != null }?.lyricsText() ?: close.firstNotNullOfOrNull { it.lyricsText() }
}

internal fun httpGet(url: String): String? {
    val conn = URL(url).openConnection() as HttpURLConnection
    try {
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("User-Agent", "Kiku/${BuildConfig.VERSION_NAME} (Android)")
        return when (conn.responseCode) {
            200 -> conn.inputStream.bufferedReader().use { reader ->
                // Every answer Kiku asks for is small; one that isn't is cut off rather than read into memory whole.
                val text = StringBuilder()
                val chunk = CharArray(8 * 1024)
                while (true) {
                    val count = reader.read(chunk)
                    if (count < 0) break
                    text.append(chunk, 0, count)
                    if (text.length > 4 shl 20) throw IOException("Answer too large")
                }
                text.toString()
            }
            404 -> null
            else -> throw IOException("HTTP ${conn.responseCode}")
        }
    } finally {
        conn.disconnect()
    }
}

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

// org.json's optString turns JSON null into the string "null", hence isNull.
private fun JSONObject.text(key: String) = if (isNull(key)) null else getString(key).ifBlank { null }

private fun JSONObject.lyricsText() = text("syncedLyrics") ?: text("plainLyrics")
    ?: if (optBoolean("instrumental")) "♪ Instrumental ♪" else null

private val timeTag = Regex("""\[(\d+):(\d{1,2})(?:[.:](\d{1,3}))?]""")

/** Parses LRC text ("[01:02.50]line"); a line may carry several time tags. Non-timed lines are dropped. */
fun parseLrc(lrc: String): List<LyricLine> = lrc.lineSequence().flatMap { line ->
    val tags = timeTag.findAll(line).toList()
    if (tags.isEmpty()) return@flatMap emptySequence()
    val text = line.substring(tags.last().range.last + 1).trim()
    tags.asSequence().map { tag ->
        val (min, sec, frac) = tag.destructured
        val ms = if (frac.isEmpty()) 0 else frac.padEnd(3, '0').toInt()
        LyricLine(min.toLong() * 60_000 + sec.toLong() * 1_000 + ms, text)
    }
}.sortedBy { it.timeMs }.toList()
