package com.kiku.player

import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalTime

/** The songs played lately, newest first, by path, kept between runs for the home page. */
object History {
    var recent by mutableStateOf(Store.recent); private set
    /** How many times each song has been played, by path: how popular it is, for suggestions. */
    var plays by mutableStateOf(Store.plays); private set
    private val saving = CoroutineScope(Dispatchers.IO)

    /** Called as each song starts. Songs only passing through from Online aren't kept. */
    fun played(song: Song) {
        if (song.passing) return
        // Never in the way of the song starting: this runs as it opens.
        runCatching {
            plays = plays + (song.path to (plays[song.path] ?: 0) + 1)
            Store.plays = plays
            recent = (listOf(song.path) + recent.filterNot { it == song.path }).take(30)
            Store.recent = recent
            saving.launch { Store.save() }
        }
    }
}

/** Where Kiku opens: a greeting, the songs played lately as tiles, then shelves of what's new, the playlists and the genres. */
@Composable
internal fun HomePage(all: List<Song>?, name: String, bottom: Dp) {
    val songs = all.orEmpty()
    val greeting = remember {
        when (LocalTime.now().hour) {
            in 5..11 -> "Good morning"
            in 12..17 -> "Good afternoon"
            else -> "Good evening"
        }
    }
    val byPath = remember(songs) { songs.associateBy { it.path } }
    val recent = History.recent.mapNotNull { byPath[it] }
    // An album's songs share one cover, so each album shows once, by its latest song, rather than one cover down a row.
    val picks = recent.distinctBy(::albumOf).take(8)
    val newest = remember(songs) { sortSongs(songs, SortOrder.Newest) }
    val added = remember(newest) { newest.distinctBy(::albumOf).take(30) }
    val genres = remember(songs) { genreGroups(songs).filter { it.first != NO_GENRE } }
    val untagged = remember(songs) { songs.count { it.genre.isEmpty() } }
    val playlists = UserLibrary.playlists
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        ScrollsToTop(list)
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(top = 30.dp, bottom = bottom + 12.dp)) {
            item(key = "greeting") {
                Row(Modifier.padding(horizontal = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("$greeting, $name", fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (all == null) "Looking through your music…" else "${songCount(songs.size)} on this PC", color = Subtle, fontSize = 14.sp)
                    }
                    if (songs.isNotEmpty()) PillButton("Shuffle everything", Icons.Rounded.Shuffle, Accent, Color.Black) { Player.play(songs, 0, shuffled = true, from = "Your Library") }
                }
            }
            if (all == null) item(key = "loading") {
                Box(Modifier.fillMaxWidth().padding(top = 80.dp), contentAlignment = Alignment.Center) { KikuLoader(Modifier.size(80.dp)) }
            }
            if (all != null && songs.isEmpty()) {
                item(key = "empty") { EmptyState("No music found yet.\nKiku looks in your Music folder. You can add more folders in Settings.", Icons.Rounded.Shuffle) }
            }
            if (picks.isNotEmpty()) item(key = "picks") {
                Picks(picks) { song -> Player.play(recent, recent.indexOf(song), from = "Recently played") }
            }
            if (added.isNotEmpty()) item(key = "added") {
                Shelf("Recently added", added, { it.path }) { song, width ->
                    SongCard(song, width) { Player.play(newest, newest.indexOf(song), from = "Recently added") }
                }
            }
            if (playlists.isNotEmpty()) item(key = "playlists") {
                Shelf("Your playlists", playlists, { it.id }) { playlist, width ->
                    val inIt = songsIn(playlist, songs)
                    CollectionTile(playlist.name, songCount(inIt.size), inIt, playlist, width, onOpen = { AppUi.open(Page.Playlist(playlist.id)) }) {
                        Player.play(sortSongs(inIt, UserLibrary.sortOrder), 0, from = playlist.name)
                    }
                }
            }
            if (genres.size > 1) item(key = "genres") {
                Shelf("Genres", genres, { it.first }) { (genre, inIt), width ->
                    CollectionTile(genre, songCount(inIt.size), inIt, null, width, onOpen = { AppUi.open(Page.Genre(genre)) }) {
                        Player.play(sortSongs(inIt, UserLibrary.sortOrder), 0, from = genre)
                    }
                }
            }
            if (untagged > 0) item(key = "genreNote") {
                Box(Modifier.padding(start = 28.dp, end = 28.dp, top = 18.dp)) { GenreNote(untagged) }
            }
        }
    }
}

/** Songs from one album count as one; a song with no album stands alone. */
private fun albumOf(song: Song): String = if (song.album.isBlank()) song.path else song.album.lowercase() + "\n" + song.artist.lowercase()

private val TileMin = 250.dp
private val CardMin = 160.dp
/** Around a shelf's cards, so one growing under the pointer isn't cut off at the edge of its row. */
private val Room = 8.dp

/** The songs played lately as small tiles: two rows of as many as fit across, up to four. */
@Composable
private fun Picks(picks: List<Song>, onPlay: (Song) -> Unit) {
    Column(Modifier.padding(start = 28.dp, end = 28.dp, top = 30.dp)) {
        Text("Jump back in", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 14.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 12.dp
            val columns = ((maxWidth + gap) / (TileMin + gap)).toInt().coerceIn(1, 4)
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                picks.take(columns * 2).chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEach { song -> PickTile(song, Modifier.weight(1f)) { onPlay(song) } }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickTile(song: Song, modifier: Modifier, onPlay: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val current = Player.current?.path == song.path
    val playing = current && Player.isPlaying
    Row(
        modifier.height(64.dp).hoverable(hover).bounceClick(if (current) Player::toggle else onPlay)
            .liquidGlass(RoundedCornerShape(12.dp), tint = Color.White.copy(alpha = if (hovered) 0.13f else 0.07f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtImage(rememberArt(song, 160), Modifier.size(64.dp), live = playing)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(song.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (current) Accent else Color.White)
            Text(song.artist, fontSize = 13.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (hovered || current) RoundPlay(playing, "Play ${song.title}", Modifier.padding(end = 12.dp), 36.dp)
    }
}

/**
 * A titled row of cards, as many as fit across, with arrows to page through the rest. Shift with the mouse wheel, or
 * a touchpad, scrolls it too.
 */
@Composable
internal fun <T> Shelf(title: String, items: List<T>, key: (T) -> Any, card: @Composable (T, Dp) -> Unit) {
    val row = rememberLazyListState()
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 28.dp - Room, end = 28.dp - Room, top = 30.dp - Room)) {
        val gap = 18.dp
        val inner = maxWidth - Room * 2
        val columns = ((inner + gap) / (CardMin + gap)).toInt().coerceAtLeast(2)
        val width = (inner - gap * (columns - 1)) / columns // whole cards: none cut off at the edge
        Column {
            Row(Modifier.fillMaxWidth().padding(start = Room, end = Room, bottom = 14.dp - Room), verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (items.size > columns) {
                    PageArrow(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Back", row.canScrollBackward) {
                        scope.launch { row.animateScrollToItem((row.firstVisibleItemIndex - columns).coerceAtLeast(0)) }
                    }
                    Spacer(Modifier.width(8.dp))
                    PageArrow(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "More", row.canScrollForward) {
                        scope.launch { row.animateScrollToItem((row.firstVisibleItemIndex + columns).coerceAtMost(items.lastIndex)) }
                    }
                }
            }
            LazyRow(state = row, contentPadding = PaddingValues(Room), horizontalArrangement = Arrangement.spacedBy(gap)) {
                items(items, key = key) { card(it, width) }
            }
        }
    }
}

@Composable
private fun PageArrow(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).graphicsLayer { alpha = if (enabled) 1f else 0.35f }
            .then(if (enabled) Modifier.bounceClick(onClick) else Modifier)
            .liquidGlass(CircleShape)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(22.dp)) }
}

/** A song as a cover with its name under it; clicking plays it. The play button shows while the pointer is over it. */
@Composable
internal fun SongCard(song: Song, width: Dp, onPlay: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val playing = Player.current?.path == song.path && Player.isPlaying
    Column(Modifier.width(width).hoverable(hover).bounceClick(if (playing) Player::toggle else onPlay)) {
        Box {
            ArtImage(rememberArt(song, 340), Modifier.size(width).shadow(10.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)), live = playing)
            if (hovered || playing) RoundPlay(playing, "Play ${song.title}", Modifier.align(Alignment.BottomEnd).padding(10.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(song.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (playing) Accent else Color.White)
        Text(song.artist, fontSize = 13.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A playlist or genre as its cover: clicking opens it, the play button plays it from the top. */
@Composable
private fun CollectionTile(name: String, detail: String, songs: List<Song>, playlist: Playlist?, width: Dp, onOpen: () -> Unit, onPlay: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Column(Modifier.width(width).hoverable(hover).bounceClick(onOpen)) {
        Box {
            Box(Modifier.size(width).shadow(10.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp))) { PlaylistCover(songs, Modifier.fillMaxSize(), playlist) }
            if (hovered && songs.isNotEmpty()) Box(Modifier.align(Alignment.BottomEnd).padding(10.dp).bounceClick(onPlay)) { RoundPlay(false, "Play $name", Modifier) }
        }
        Spacer(Modifier.height(10.dp))
        Text(name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(detail, fontSize = 13.sp, color = Subtle, maxLines = 1)
    }
}

/** A play button in the colour of what's playing. */
@Composable
private fun RoundPlay(playing: Boolean, label: String, modifier: Modifier, size: Dp = 44.dp) {
    Box(
        modifier.size(size).shadow(10.dp, CircleShape).clip(CircleShape).background(AccentBrush)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { PlayPauseIcon(playing, Modifier.size(size * 0.6f), tint = Color.Black) }
}
