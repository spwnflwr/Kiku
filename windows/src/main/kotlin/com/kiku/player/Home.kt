package com.kiku.player

import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
    private val saving = CoroutineScope(Dispatchers.IO)

    /** Called as each song starts. Songs only passing through from Online aren't kept. */
    fun played(song: Song) {
        if (song.passing) return
        // Never in the way of the song starting: this runs as it opens.
        runCatching {
            val next = (listOf(song.path) + recent.filterNot { it == song.path }).take(30)
            if (next == recent) return
            recent = next
            Store.recent = next
            saving.launch { Store.save() }
        }
    }
}

/** Where Kiku opens: a greeting, then what was played lately, what's new, the playlists and the genres, each a shelf. */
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
    val played = History.recent.mapNotNull { byPath[it] }.take(12)
    val added = remember(songs) { sortSongs(songs, SortOrder.Newest).take(12) }
    val genres = remember(songs) { genreGroups(songs).filter { it.first != NO_GENRE }.take(12) }
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        ScrollsToTop(list)
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(top = 30.dp, bottom = bottom + 12.dp)) {
            item {
                Row(Modifier.padding(horizontal = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("$greeting, $name", fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (all == null) "Looking through your music…" else "${songCount(songs.size)} on this PC", color = Subtle, fontSize = 14.sp)
                    }
                    if (songs.isNotEmpty()) PillButton("Shuffle everything", Icons.Rounded.Shuffle, Accent, Color.Black) { Player.play(songs, 0, shuffled = true, from = "Your Library") }
                }
            }
            if (all != null && songs.isEmpty()) {
                item { EmptyState("No music found yet.\nKiku looks in your Music folder. You can add more folders in Settings.", Icons.Rounded.Shuffle) }
            }
            if (played.isNotEmpty()) shelf("Jump back in") {
                items(played, key = { "p" + it.path }) { song -> SongCard(song) { Player.play(played, played.indexOf(song), from = "Recently played") } }
            }
            if (added.isNotEmpty()) shelf("Recently added") {
                items(added, key = { "a" + it.path }) { song -> SongCard(song) { Player.play(added, added.indexOf(song), from = "Recently added") } }
            }
            val playlists = UserLibrary.playlists
            if (playlists.isNotEmpty()) shelf("Your playlists") {
                items(playlists, key = { "l" + it.id }) { playlist ->
                    val inIt = songsIn(playlist, songs)
                    CollectionTile(playlist.name, songCount(inIt.size), inIt, playlist, onOpen = { AppUi.open(Page.Playlist(playlist.id)) }) {
                        Player.play(sortSongs(inIt, UserLibrary.sortOrder), 0, from = playlist.name)
                    }
                }
            }
            if (genres.size > 1) shelf("Genres") {
                items(genres, key = { "g" + it.first }) { (genre, inIt) ->
                    CollectionTile(genre, songCount(inIt.size), inIt, null, onOpen = { AppUi.open(Page.Genre(genre)) }) {
                        Player.play(sortSongs(inIt, UserLibrary.sortOrder), 0, from = genre)
                    }
                }
            }
        }
    }
}

/** A titled row of cards that scrolls sideways. */
private fun androidx.compose.foundation.lazy.LazyListScope.shelf(title: String, cards: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    item(key = "shelf $title") {
        Column(Modifier.padding(top = 28.dp)) {
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 28.dp, bottom = 12.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 28.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), content = cards)
        }
    }
}

private val CardSide = 168.dp

/** A song as a cover with its name under it; clicking plays it. The play button shows while the pointer is over it. */
@Composable
private fun SongCard(song: Song, onPlay: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val playing = Player.current?.path == song.path && Player.isPlaying
    Column(Modifier.width(CardSide).hoverable(hover).bounceClick(if (playing) Player::toggle else onPlay)) {
        Box {
            ArtImage(rememberArt(song, 340), Modifier.size(CardSide).shadow(10.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)), live = playing)
            if (hovered || playing) RoundPlay(playing, "Play ${song.title}", Modifier.align(Alignment.BottomEnd).padding(10.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(song.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (playing) Accent else Color.White)
        Text(song.artist, fontSize = 13.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A playlist or genre as its cover: clicking opens it, the play button plays it from the top. */
@Composable
private fun CollectionTile(name: String, detail: String, songs: List<Song>, playlist: Playlist?, onOpen: () -> Unit, onPlay: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Column(Modifier.width(CardSide).hoverable(hover).bounceClick(onOpen)) {
        Box {
            Box(Modifier.size(CardSide).shadow(10.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))) { PlaylistCover(songs, Modifier.fillMaxSize(), playlist) }
            if (hovered && songs.isNotEmpty()) Box(Modifier.align(Alignment.BottomEnd).padding(10.dp).bounceClick(onPlay)) { RoundPlay(false, "Play $name", Modifier) }
        }
        Spacer(Modifier.height(10.dp))
        Text(name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(detail, fontSize = 13.sp, color = Subtle, maxLines = 1)
    }
}

@Composable
private fun RoundPlay(playing: Boolean, label: String, modifier: Modifier) {
    Box(
        modifier.size(44.dp).shadow(10.dp, CircleShape).clip(CircleShape).background(Brush.linearGradient(listOf(Accent, Accent.copy(alpha = 0.85f))))
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { PlayPauseIcon(playing, Modifier.size(26.dp), tint = Color.Black) }
}
