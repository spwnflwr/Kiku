package com.kiku.player

import kotlin.math.ln

// these always split artists no matter what
private val SURE_JOIN = Regex("""\s*[(\[]?\s*\b(?:feat\.?|ft\.?|featuring|with)\s+|\s+[x×]\s+|\s*;\s*""", RegexOption.IGNORE_CASE)

// only split on , or & if one side is a real solo artist (tyler, the creator would get fucked otherwise)
private val MAYBE_JOIN = Regex("""\s*,\s*|\s+&\s+|\s+and\s+|\s+\+\s+""", RegexOption.IGNORE_CASE)

private fun pieces(credit: String): List<String> =
    credit.split(SURE_JOIN).map { it.trim().trim('(', ')', '[', ']').trim() }.filter { it.isNotEmpty() }

// solo names, lowercase
internal fun soloNames(songs: List<Song>): Set<String> {
    val names = HashSet<String>()
    for (song in songs) for (piece in pieces(song.artist)) if (!MAYBE_JOIN.containsMatchIn(piece)) names += piece.lowercase()
    return names
}

// split a credit into artists
internal fun artistsOf(credit: String, solo: Set<String>): List<String> {
    val names = ArrayList<String>()
    for (piece in pieces(credit)) {
        val joins = MAYBE_JOIN.findAll(piece).toList()
        val parts = ArrayList<IntRange>()
        var from = 0
        for (join in joins) {
            parts += from until join.range.first
            from = join.range.last + 1
        }
        parts += from until piece.length
        if (parts.none { piece.substring(it).trim().lowercase() in solo }) {
            names += piece
            continue
        }
        // unknown combos stay glued, not my problem
        var run = -1
        var runEnd = 0
        for (part in parts) {
            val name = piece.substring(part).trim()
            if (name.lowercase() in solo) {
                if (run >= 0) names += piece.substring(run, runEnd).trim()
                run = -1
                names += name
            } else {
                if (run < 0) run = part.first
                runEnd = part.last + 1
            }
        }
        if (run >= 0) names += piece.substring(run, runEnd).trim()
    }
    return names.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.ifEmpty { listOf(credit) }
}

// artist + their songs
internal class ArtistSongs(val name: String, val own: List<Song>, val shared: List<Song>) {
    val songs get() = own + shared
}

// artists a-z, nobody last
internal fun artistGroups(songs: List<Song>): List<ArtistSongs> {
    val solo = soloNames(songs)
    val spelling = LinkedHashMap<String, String>()
    val own = HashMap<String, MutableList<Song>>()
    val shared = HashMap<String, MutableList<Song>>()
    for (song in songs) {
        val names = artistsOf(song.artist, solo)
        for (name in names) {
            val key = name.lowercase()
            spelling.putIfAbsent(key, name)
            (if (names.size == 1) own else shared).getOrPut(key) { ArrayList() } += song
        }
    }
    return spelling.map { (key, name) -> ArtistSongs(name, own[key].orEmpty(), shared[key].orEmpty()) }
        .sortedWith(compareBy<ArtistSongs> { it.name == UNKNOWN_ARTIST }.thenBy(collator) { it.name })
}

// suggestions, best first. dont ask how this works
internal fun suggestions(seed: List<Song>, all: List<Song>, plays: Map<String, Int>, liked: Set<String>, limit: Int = 10): List<Song> {
    val solo = soloNames(all)
    val inSeed = seed.mapTo(HashSet()) { it.path }
    val artists = HashMap<String, Float>()
    val genres = HashMap<String, Float>()
    val albums = HashSet<String>()
    for (song in seed) {
        for (name in artistsOf(song.artist, solo)) if (name != UNKNOWN_ARTIST) artists.merge(name.lowercase(), 1f, Float::plus)
        if (song.genre.isNotEmpty()) genres.merge(song.genre.lowercase(), 1f, Float::plus)
        if (song.album.isNotBlank()) albums += song.album.lowercase()
    }
    val size = seed.size.coerceAtLeast(1).toFloat()
    return all.asSequence()
        .filter { it.path !in inSeed }
        .map { song ->
            val relevance = 3f * artistsOf(song.artist, solo).sumOf { (artists[it.lowercase()] ?: 0f).toDouble() }.toFloat() / size +
                (genres[song.genre.lowercase()] ?: 0f) / size +
                (if (song.album.isNotBlank() && song.album.lowercase() in albums) 0.5f else 0f)
            val popularity = ln(1f + (plays[song.path] ?: 0)) + (if (song.path in liked) 1f else 0f)
            // popular helps but fit wins, sorry drake
            song to if (relevance == 0f && popularity == 0f) 0f else (relevance + 0.1f) * (1f + 0.5f * popularity)
        }
        .filter { it.second > 0f }
        .sortedByDescending { it.second }
        .take(limit)
        .map { it.first }
        .toList()
}

// most played first
internal fun byPopularity(artists: List<ArtistSongs>, plays: Map<String, Int>, liked: Set<String>): List<ArtistSongs> =
    artists.sortedByDescending { artist -> artist.songs.sumOf { (plays[it.path] ?: 0) + if (it.path in liked) 2 else 0 } }
