package com.kiku.player

import org.json.JSONObject
import androidx.compose.material.icons.rounded.Category
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Velocity
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.time.LocalTime

/** The songs played lately, newest first, by file path, kept between runs for the Home page. */
object History {
    var recent by mutableStateOf(emptyList<String>()); private set
    /** How many times each song has been played, by path: how popular it is, for suggestions. */
    var plays by mutableStateOf(emptyMap<String, Int>()); private set
    private var prefs: SharedPreferences? = null

    fun attach(context: Context) {
        if (prefs != null) return
        val saved = context.getSharedPreferences("kiku", Context.MODE_PRIVATE)
        prefs = saved
        recent = runCatching { JSONArray(saved.getString("recent", "[]")).let { a -> List(a.length()) { a.getString(it) } } }.getOrDefault(emptyList())
        plays = runCatching { JSONObject(saved.getString("plays", "{}").orEmpty()).let { o -> o.keys().asSequence().associateWith { o.optInt(it) } } }.getOrDefault(emptyMap())
    }

    fun played(song: Song) {
        if (song.online != null) return // only passing through from Online
        plays = plays + (song.path to (plays[song.path] ?: 0) + 1)
        recent = (listOf(song.path) + recent.filterNot { it == song.path }).take(30)
        prefs?.edit()?.putString("recent", JSONArray(recent).toString())?.putString("plays", JSONObject(plays).toString())?.apply()
    }
}

/** A row that scrolls sideways keeps a sideways swipe to itself: it never turns the page, even at its ends. */
internal val KeepSwipe = object : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = Offset(available.x, 0f)
    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = Velocity(available.x, 0f)
}

/** Goes up each time the open tab is tapped again, asking its list to go back to the top. */
internal val LocalToTop = compositionLocalOf { 0 }

/** Scrolls [list] back to the top when the tab is tapped again; not when the page comes back on screen. */
@Composable
internal fun FollowToTop(list: LazyListState) {
    val asked = LocalToTop.current
    var seen by rememberSaveable { mutableIntStateOf(asked) }
    LaunchedEffect(asked) {
        if (asked == seen) return@LaunchedEffect
        seen = asked
        toTop(list)
    }
}

private suspend fun toTop(list: LazyListState) {
    if (list.firstVisibleItemIndex > 12) list.scrollToItem(8) // a long way: jump most of it, then glide the rest
    list.animateScrollToItem(0)
}

/** A round button that appears once a list is scrolled a way down, and takes it back to the top. */
@Composable
internal fun BoxScope.BackToTop(list: LazyListState, bottomPadding: Dp) {
    val scope = rememberCoroutineScope()
    val far by remember { derivedStateOf { list.firstVisibleItemIndex > 5 } }
    AnimatedVisibility(
        far, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bottomPadding + 12.dp),
        enter = fadeIn() + scaleIn(initialScale = 0.6f), exit = fadeOut() + scaleOut(targetScale = 0.6f),
    ) {
        Box(
            Modifier.size(48.dp).shadow(10.dp, CircleShape).bounceClick { scope.launch { toTop(list) } }.liquidGlass(CircleShape, tint = Color(0xE61B1B20)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.KeyboardArrowUp, "Back to the top", Modifier.size(28.dp)) }
    }
}

/** Where Kiku opens: a greeting, Music of the Day, then shelves of what was played lately, what's new, the playlists and the genres. */
@Composable
internal fun HomeScreen(
    songs: List<Song>?,
    userName: String,
    bottomPadding: Dp,
    actions: SongActions,
    onSettings: () -> Unit,
    onFindOnline: (String) -> Unit,
    onOpenCollection: (String) -> Unit,
) {
    val all = songs.orEmpty()
    val greeting = remember {
        when (LocalTime.now().hour) {
            in 5..11 -> "Good morning"
            in 12..17 -> "Good afternoon"
            else -> "Good evening"
        }
    }
    val byPath = remember(all) { all.associateBy { it.path } }
    val played = History.recent.mapNotNull { byPath[it] }.take(12)
    val added = remember(all) { sortSongs(all, SortOrder.Newest).take(12) }
    val genres = remember(all) { genreGroups(all).filter { it.first != NO_GENRE }.take(12) }
    val list = rememberLazyListState()
    var menuSong by remember { mutableStateOf<Song?>(null) }
    FollowToTop(list)
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = bottomPadding + 16.dp)) {
            item(contentType = "header") {
                Row(Modifier.statusBarsPadding().fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 24.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    LogoMark(Modifier.width(34.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("$greeting, $userName", fontSize = 28.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(if (songs == null) "Loading your library…" else "${songCount(all.size)} on this device", color = Subtle, fontSize = 13.sp)
                    }
                    IconButton(onSettings) { Icon(Icons.Rounded.Settings, "Settings") }
                }
            }
            if (all.isNotEmpty()) item(contentType = "shuffle") {
                PillButton("Shuffle everything", Icons.Rounded.Shuffle, Accent, Color.Black, Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth()) { actions.shuffle(all) }
            }
            item(contentType = "daily") {
                DailyCard(all, onFindOnline = onFindOnline, onPlaySong = { song ->
                    val order = sortSongs(all, UserLibrary.sortOrder)
                    actions.play(order, order.indexOf(song))
                })
            }
            if (played.isNotEmpty()) shelf("Jump back in") {
                items(played, key = { "p" + it.path }) { song -> SongCard(song, onMenu = { menuSong = song }) { actions.play(played, played.indexOf(song)) } }
            }
            if (added.isNotEmpty()) shelf("Recently added") {
                items(added, key = { "a" + it.path }) { song -> SongCard(song, onMenu = { menuSong = song }) { actions.play(added, added.indexOf(song)) } }
            }
            if (UserLibrary.playlists.isNotEmpty()) shelf("Your playlists") {
                items(UserLibrary.playlists.toList(), key = { "l" + it.id }) { playlist ->
                    val inIt = songsIn(playlist, all)
                    CollectionTile(playlist.name, songCount(inIt.size), inIt, playlist) { onOpenCollection("p:" + playlist.id) }
                }
            }
            if (genres.size > 1) shelf("Genres") {
                items(genres, key = { "g" + it.first }) { (genre, inIt) ->
                    CollectionTile(genre, songCount(inIt.size), inIt, null) { onOpenCollection("g:$genre") }
                }
            }
            // Here beside the genres now, rather than on the Playlists tab.
            if (all.isNotEmpty() && !GenreSorter.arranged) item(contentType = "action") {
                Box(Modifier.padding(top = 14.dp)) {
                    ActionRow(Icons.Rounded.Category, "Arrange by genre", "Looks up genres your files don't name online") { GenreSorter.answer(true) }
                }
            } else if (GenreSorter.remaining > 0) item(contentType = "note") {
                Text("Finding genres online, ${GenreSorter.remaining} left…", color = Subtle, fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, top = 10.dp))
            }
        }
        BackToTop(list, bottomPadding)
    }
    menuSong?.let { song ->
        SongMenu(song, null, actions.edited, onDelete = { actions.delete(song) }, onClose = { menuSong = null }, offerUndo = actions.offerUndo)
    }
}

/** A titled row of cards that scrolls sideways. */
internal fun LazyListScope.shelf(title: String, cards: LazyListScope.() -> Unit) {
    item(key = "shelf $title", contentType = "shelf") {
        Column(Modifier.padding(top = 22.dp)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 20.dp, bottom = 10.dp))
            LazyRow(Modifier.nestedScroll(KeepSwipe), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), content = cards)
        }
    }
}

private val CardSide = 140.dp

/** A song as a cover with its name under it: a tap plays it, a long press opens its menu. */
@Composable
internal fun SongCard(song: Song, onMenu: () -> Unit, onPlay: () -> Unit) {
    Column(Modifier.width(CardSide).bounceClick(onMenu, onPlay)) {
        ArtImage(rememberArt(song.id, 320), Modifier.size(CardSide).shadow(8.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)))
        Spacer(Modifier.height(8.dp))
        Text(song.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(song.artist, fontSize = 12.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CollectionTile(name: String, detail: String, songs: List<Song>, playlist: Playlist?, onOpen: () -> Unit) {
    Column(Modifier.width(CardSide).bounceClick(onOpen)) {
        PlaylistCover(songs, Modifier.size(CardSide).shadow(8.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)), playlist)
        Spacer(Modifier.height(8.dp))
        Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(detail, fontSize = 12.sp, color = Subtle, maxLines = 1)
    }
}
