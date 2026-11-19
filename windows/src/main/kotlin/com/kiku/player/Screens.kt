package com.kiku.player

import androidx.compose.material.icons.rounded.Pause
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Check
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import kotlinx.coroutines.launch
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.PointerMatcher
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.border
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CallToAction
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Speed
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.onClick
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import com.sun.jna.platform.win32.KnownFolders
import com.sun.jna.platform.win32.Shell32Util
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalTime
import kotlin.system.exitProcess

sealed interface Page {
    data object Home : Page
    data object Library : Page
    data object Playlists : Page
    data object Online : Page
    data class Playlist(val id: String) : Page
    data class Genre(val name: String) : Page
    data class Artist(val name: String) : Page
}

/** What's open, shared by everything that can change it. */
object AppUi {
    var page by mutableStateOf<Page>(Page.Home)
    var showPlayer by mutableStateOf(false)
    var notice by mutableStateOf<String?>(null)
    /** A way to take back what [notice] says was just done; the notice then offers Undo, and stays a little longer. */
    var undo by mutableStateOf<(() -> Unit)?>(null)
    /** The visualizer look chosen last, which the Visual view opens on, after a restart too. */
    var visualStyle by mutableStateOf(VisualStyle.entries.firstOrNull { it.name == Store.visualStyle } ?: VisualStyle.Vinyl); private set

    fun chooseVisual(style: VisualStyle) {
        visualStyle = style
        Store.visualStyle = style.name
        Store.save()
    }

    /** Says what was just done, with an Undo that runs [takeBack]. */
    fun offerUndo(text: String, takeBack: () -> Unit) {
        notice = text
        undo = takeBack
    }
    var songToDelete by mutableStateOf<Song?>(null)
    var songToFile by mutableStateOf<Song?>(null)
    var showSettings by mutableStateOf(false)
    /** Goes up each time the open page is asked to go back to its top. */
    var toTop by mutableIntStateOf(0)
    /** The main window, so Windows' own dialogs can sit on top of it. */
    var windowHandle: Long? = null
    /** Swaps the window for the player in the taskbar; set by whoever owns the windows. */
    var toTaskbar: () -> Unit = {}
    /** How the main window is drawn ("Direct3D", "OpenGL" or "Software"), for Settings to say. */
    var drawing: () -> String? = { null }
    private val history = ArrayDeque<Page>()

    /** Opens a page; asking for the one already open scrolls it back to the top instead. */
    fun open(next: Page) {
        if (next == page && !showPlayer) toTop++
        else if (next != page) {
            history.addLast(page)
            if (history.size > 50) history.removeFirst()
        }
        page = next
        showPlayer = false
    }

    /** Back to the page before this one, past any playlist deleted since, or to Playlists when there's none. */
    fun back() {
        while (true) {
            val before = history.removeLastOrNull() ?: break
            if (before is Page.Playlist && before.id != LIKED_ID && UserLibrary.playlists.none { it.id == before.id }) continue
            page = before
            showPlayer = false
            return
        }
        page = Page.Playlists
        showPlayer = false
    }
}

private val BarHeight = 92.dp

@Composable
fun MainScreen(name: String, onRename: () -> Unit) {
    val songs = MusicLibrary.songs
    val current = Player.current
    val art = rememberArt(current, 512)
    val artColor by animateColorAsState(art?.color ?: DefaultArtColor, tween(900), label = "artColor")
    val glass = remember { HazeState() }
    LaunchedEffect(Unit) { MusicLibrary.reload() }
    // Saved even if the lyrics never open. A station has none to look up.
    LaunchedEffect(current?.path) { current?.takeUnless { it.online?.live == true }?.let { fetchLyrics(it) } }
    LaunchedEffect(Player.problem) { Player.problem?.let { AppUi.notice = it } }
    LaunchedEffect(AppUi.notice, AppUi.undo) {
        if (AppUi.notice != null) {
            delay(if (AppUi.undo != null) 6_000 else 2_600)
            AppUi.notice = null
            AppUi.undo = null
            Player.problem = null
        }
    }
    val bottom = if (current != null) BarHeight + 12.dp else 12.dp

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().glassSource(glass)) {
            AppBackground()
            Row(Modifier.fillMaxSize()) {
                Sidebar(Modifier.padding(start = 12.dp, top = 12.dp, bottom = bottom))
                AnimatedContent(AppUi.page, Modifier.weight(1f).fillMaxHeight(), transitionSpec = { pageTransition(forward = true) }, label = "page") { page ->
                    when (page) {
                        Page.Home -> HomePage(songs, name, bottom)
                        Page.Library -> LibraryPage(songs, bottom)
                        Page.Playlists -> PlaylistsPage(songs.orEmpty(), bottom)
                        Page.Online -> FindMusicScreen(name, null, bottom) {}
                        is Page.Playlist -> PlaylistPage(page.id, songs.orEmpty(), bottom)
                        is Page.Genre -> GenrePage(page.name, songs.orEmpty(), bottom)
                        is Page.Artist -> ArtistPage(page.name, songs.orEmpty(), bottom)
                    }
                }
            }
        }
        AnimatedVisibility(
            current != null && !AppUi.showPlayer,
            Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            current?.let { PlayerBar(it, art, artColor, glass) }
        }
        AnimatedVisibility(
            AppUi.showPlayer && current != null,
            enter = slideInVertically(tween(550, easing = PageEasing)) { it },
            exit = slideOutVertically(tween(350)) { it },
        ) {
            current?.let { NowPlayingScreen(it, art, artColor) }
        }
        AnimatedVisibility(AppUi.notice != null, Modifier.align(Alignment.BottomCenter).padding(bottom = bottom + 8.dp), enter = fadeIn(), exit = fadeOut()) {
            Row(
                Modifier.liquidGlass(RoundedCornerShape(14.dp), tint = Color(0xF21B1B20)).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp), tint = Accent)
                Spacer(Modifier.width(8.dp))
                Text(AppUi.notice.orEmpty(), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                AppUi.undo?.let { takeBack ->
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Undo", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Accent,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).pointerHoverIcon(PointerIcon.Hand).clickable {
                            takeBack()
                            AppUi.undo = null
                            AppUi.notice = null
                        }.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
    AppUi.songToDelete?.let { DeleteDialog(it) }
    AppUi.songToFile?.let { AddToPlaylistDialog(it) }
    if (AppUi.showSettings) SettingsDialog(name, onRename)
}

// ---------- Sidebar ----------

@Composable
private fun Sidebar(modifier: Modifier) {
    val page = AppUi.page
    Column(modifier.width(232.dp).fillMaxHeight().liquidGlass(RoundedCornerShape(22.dp)).padding(12.dp)) {
        Row(Modifier.padding(start = 8.dp, top = 6.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            LogoMark(Modifier.width(22.dp))
            Spacer(Modifier.width(12.dp))
            Text("Kiku", fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
        }
        NavItem(Icons.Rounded.Home, "Home", page == Page.Home) { AppUi.open(Page.Home) }
        NavItem(Icons.Rounded.LibraryMusic, "Library", page == Page.Library) { AppUi.open(Page.Library) }
        NavItem(Icons.AutoMirrored.Rounded.QueueMusic, "Playlists", page == Page.Playlists) { AppUi.open(Page.Playlists) }
        NavItem(Icons.Rounded.Favorite, "Liked songs", page == Page.Playlist(LIKED_ID)) { AppUi.open(Page.Playlist(LIKED_ID)) }
        NavItem(Icons.Rounded.Public, "Online", page == Page.Online) { AppUi.open(Page.Online) }
        Text("YOUR PLAYLISTS", fontSize = 11.sp, letterSpacing = 1.2.sp, color = Subtle, modifier = Modifier.padding(start = 12.dp, top = 18.dp, bottom = 6.dp))
        val mine = rememberLazyListState()
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), state = mine) {
                items(UserLibrary.playlists.filter { it.id != LIKED_ID }, key = { it.id }) { playlist ->
                    NavItem(Icons.AutoMirrored.Rounded.QueueMusic, playlist.name, page == Page.Playlist(playlist.id), small = true) {
                        AppUi.open(Page.Playlist(playlist.id))
                    }
                }
            }
            VerticalScrollbar(rememberScrollbarAdapter(mine), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
        NavItem(Icons.Rounded.Settings, "Settings", false) { AppUi.showSettings = true }
    }
}

@Composable
private fun NavItem(icon: ImageVector, label: String, selected: Boolean, small: Boolean = false, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(12.dp))
            .then(if (selected) Modifier.background(AccentBrush, alpha = 0.2f) else Modifier.background(if (hovered) Color.White.copy(alpha = 0.06f) else Color.Transparent))
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = if (small) 8.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(if (small) 18.dp else 22.dp), tint = if (selected) Accent else Color.White.copy(alpha = 0.8f))
        Spacer(Modifier.width(12.dp))
        Text(
            label, fontSize = if (small) 14.sp else 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) Accent else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---------- Pages ----------

@Composable
private fun LibraryPage(songs: List<Song>?, bottom: Dp) {
    SongListPage(
        songs.orEmpty(), songs == null, null, "Your Library", bottom,
        emptyText = "No music found yet.\nKiku looks in your Music folder. You can add more folders in Settings.",
        findArtists = true,
    ) {
        item {
            Column(Modifier.padding(start = 28.dp, top = 30.dp, bottom = 8.dp)) {
                Text("Library", fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)
                Text(if (songs == null) "Looking through your music…" else "${songCount(songs.size)} on this PC", color = Subtle, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun PlaylistsPage(all: List<Song>, bottom: Dp) {
    var creating by remember { mutableStateOf(false) }
    val playlists = UserLibrary.playlists
    val liked = playlists.firstOrNull { it.id == LIKED_ID }?.songPaths.orEmpty()
    val recent = History.recent
    val plays = History.plays
    // The rest of the library that best fits what this person plays and likes.
    val forYou by produceState(emptyList<Song>(), all, recent, plays, liked) {
        value = withContext(Dispatchers.Default) {
            val byPath = all.associateBy { it.path }
            val seed = (recent + liked + plays.entries.sortedByDescending { it.value }.take(20).map { it.key }).distinct().mapNotNull { byPath[it] }
            if (seed.isEmpty()) emptyList() else suggestions(seed, all, plays, liked.toSet(), limit = 20)
        }
    }
    // The artists played and liked most first.
    val artists by produceState(emptyList<ArtistSongs>(), all, plays, liked) {
        value = withContext(Dispatchers.Default) { byPopularity(artistGroups(all).filter { it.name != UNKNOWN_ARTIST }, plays, liked.toSet()) }
    }
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        ScrollsToTop(list)
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(top = 30.dp, bottom = bottom + 12.dp)) {
            item(key = "title") {
                Row(Modifier.padding(start = 28.dp, end = 28.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Playlists", fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)
                        Text(if (playlists.isEmpty()) "None yet" else "${playlists.size} ${if (playlists.size == 1) "playlist" else "playlists"}", color = Subtle, fontSize = 14.sp)
                    }
                    PillButton("New playlist", Icons.Rounded.Add, Accent, Color.Black) { creating = true }
                }
            }
            if (playlists.isEmpty()) {
                item(key = "empty") { EmptyState("Make a playlist, or like a song with the heart beside it.", Icons.AutoMirrored.Rounded.QueueMusic) }
            }
            cardGrid(playlists.map { Card(it.name, songsIn(it, all), Page.Playlist(it.id), it) })
            if (forYou.isNotEmpty()) item(key = "forYou") {
                Shelf("Suggested for you", forYou, { it.path }) { song, width ->
                    SongCard(song, width) { Player.play(forYou, forYou.indexOf(song), from = "Suggested for you") }
                }
            }
            if (artists.isNotEmpty()) item(key = "artists") {
                Shelf("Artists", artists, { it.name.lowercase() }) { artist, width -> ArtistTile(artist, width) }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(bottom = bottom))
        BackToTop(list, bottom)
    }
    if (creating) PlaylistDialog("New playlist", "Create", null, emptyList(), onDismiss = { creating = false }) { name, description, cover ->
        creating = false
        AppUi.open(Page.Playlist(UserLibrary.create(name, description = description, cover = cover).id))
    }
}

private class Card(val name: String, val songs: List<Song>, val page: Page, val playlist: Playlist? = null)

/** Songs whose files name no genre: an offer to look them up, or how far that's got. */
@Composable
internal fun GenreNote(untagged: Int) {
    when {
        GenreFinder.remaining > 0 -> Text("Finding genres online, ${GenreFinder.remaining} left…", color = Subtle, fontSize = 14.sp, modifier = Modifier.padding(bottom = 12.dp))
        untagged > 0 && GenreFinder.allowed == null -> Row(
            Modifier.padding(bottom = 14.dp).fillMaxWidth().liquidGlass(RoundedCornerShape(18.dp)).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Category, null, Modifier.size(26.dp), tint = Accent)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("${songCount(untagged)} ${if (untagged == 1) "has" else "have"} no genre", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("Kiku can look them up by artist and title on Apple's music search, and file them under Pop, Hip-Hop and the rest.", fontSize = 13.sp, color = Subtle)
            }
            Spacer(Modifier.width(12.dp))
            GlassPill("Not now", Icons.Rounded.Close) { GenreFinder.answer(false) }
            Spacer(Modifier.width(8.dp))
            PillButton("Look them up", Icons.Rounded.Search, Accent, Color.Black) { GenreFinder.answer(true) }
        }
    }
}

/** Covers in rows of four, like an album shelf. */
private fun LazyListScope.cardGrid(cards: List<Card>) {
    items(cards.chunked(4)) { row ->
        Row(Modifier.padding(start = 28.dp, end = 28.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            row.forEach { CollectionCard(it, Modifier.weight(1f)) }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun CollectionCard(card: Card, modifier: Modifier) {
    Column(modifier.bounceClick { AppUi.open(card.page) }.liquidGlass(RoundedCornerShape(20.dp)).padding(12.dp)) {
        Box {
            PlaylistCover(card.songs, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)), card.playlist)
            if (card.songs.isNotEmpty()) CardPlayButton(card, Modifier.align(Alignment.BottomEnd).padding(10.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(card.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(songCount(card.songs.size), fontSize = 13.sp, color = Subtle)
    }
}

/**
 * Plays a playlist or genre straight from its card, from the top as its page sorts it, without opening it. While it's
 * what's playing, it pauses instead.
 */
@Composable
private fun CardPlayButton(card: Card, modifier: Modifier) {
    val playing = Player.isPlaying && Player.from == card.name
    Box(
        modifier.size(44.dp).shadow(10.dp, CircleShape).clip(CircleShape).background(AccentBrush)
            .bounceClick { if (playing) Player.toggle() else Player.play(sortSongs(card.songs, UserLibrary.sortOrder), 0, from = card.name) }
            .semantics { contentDescription = if (playing) "Pause ${card.name}" else "Play ${card.name}" },
        contentAlignment = Alignment.Center,
    ) { PlayPauseIcon(playing, Modifier.size(26.dp), tint = Color.Black) }
}

/** A square cover: the picture chosen for [playlist], or else four songs' art as a mosaic once there are enough, otherwise the first song's. */
@Composable
fun PlaylistCover(songs: List<Song>, modifier: Modifier, playlist: Playlist? = null) {
    val chosen = rememberCover(playlist, 400)
    Box(modifier.aspectRatio(1f)) {
        if (!playlist?.cover.isNullOrEmpty()) {
            ArtImage(chosen, Modifier.fillMaxSize())
        } else if (songs.size >= 4) {
            Column(Modifier.fillMaxSize()) {
                for (rowStart in listOf(0, 2)) {
                    Row(Modifier.weight(1f)) {
                        for (i in rowStart..rowStart + 1) ArtImage(rememberArt(songs[i], 200), Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        } else {
            ArtImage(rememberArt(songs.firstOrNull(), 400), Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun PlaylistPage(id: String, all: List<Song>, bottom: Dp) {
    val playlist = UserLibrary.playlists.firstOrNull { it.id == id } ?: Playlist(LIKED_ID, "Liked songs", emptyList()).takeIf { id == LIKED_ID }
    if (playlist == null) {
        LaunchedEffect(Unit) { AppUi.open(Page.Playlists) } // deleted while open
        return
    }
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val songs = songsIn(playlist, all)
    val mine = id != LIKED_ID
    SongListPage(
        songs, false, playlist, playlist.name, bottom,
        emptyText = if (id == LIKED_ID) "Songs you like show up here.\nClick the heart beside one to like it." else "This playlist is empty.\nAdd some songs to fill it.",
        footer = { if (mine) item(key = "suggested") { SuggestedSongs(playlist, songs, all) } },
    ) { shown ->
        item {
            CollectionHeader("PLAYLIST", playlist.name, songs, playlist, onEdit = if (mine) ({ editing = true }) else null) {
                // As the list shows them, sorted or searched, so the first song heard is the top row.
                PillButton("Play", Icons.Rounded.PlayArrow, Accent, Color.Black) { Player.play(shown, 0, from = playlist.name) }
                GlassPill("Shuffle", Icons.Rounded.Shuffle) { Player.play(shown, 0, shuffled = true, from = playlist.name) }
                if (mine) GlassPill("Add songs", Icons.Rounded.Add) { picking = true }
                RoundButton(Icons.Rounded.Share, "Share this playlist", 44) {
                    clipboard.setText(AnnotatedString(shareText(playlist, songs)))
                    AppUi.notice = "Copied “${playlist.name}”. Paste it anywhere to share it."
                }
                if (mine) {
                    RoundButton(Icons.Rounded.Edit, "Edit name, picture and description", 44) { editing = true }
                    RoundButton(Icons.Rounded.Delete, "Delete playlist", 44) { deleting = true }
                }
            }
        }
    }
    if (editing) PlaylistDialog("Edit details", "Save", playlist, songs, onDismiss = { editing = false }) { name, description, cover ->
        editing = false
        UserLibrary.edit(id, name, description, cover)
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            containerColor = SheetBg,
            title = { Text("Delete this playlist?", fontWeight = FontWeight.Bold) },
            text = { Text("“${playlist.name}” will be deleted. The songs stay on your PC.") },
            confirmButton = {
                TextButton({
                    deleting = false
                    val at = UserLibrary.playlists.indexOfFirst { it.id == id }
                    UserLibrary.delete(id)
                    AppUi.open(Page.Playlists)
                    AppUi.offerUndo("Deleted “${playlist.name}”") { UserLibrary.restore(playlist, at) }
                }) { Text("Delete", color = DangerText, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton({ deleting = false }) { Text("Keep it") } },
        )
    }
    if (picking) SongPickerDialog(playlist, all) { picking = false }
}

@Composable
private fun GenrePage(genre: String, all: List<Song>, bottom: Dp) {
    val songs = all.filter { it.genre.ifEmpty { NO_GENRE }.equals(genre, ignoreCase = true) }
    SongListPage(songs, false, null, genre, bottom, emptyText = "No songs left in this genre.", showPlay = false) { shown ->
        item {
            CollectionHeader("GENRE", genre, songs, null, null) {
                PillButton("Play", Icons.Rounded.PlayArrow, Accent, Color.Black) { Player.play(shown, 0, from = genre) }
                GlassPill("Shuffle", Icons.Rounded.Shuffle) { Player.play(shown, 0, shuffled = true, from = genre) }
            }
        }
    }
}

/** Everything an artist is credited on: their own songs, then below them the ones made with other artists. */
@Composable
private fun ArtistPage(name: String, all: List<Song>, bottom: Dp) {
    // Away from the screen's thread: a big library takes a moment to sort into artists.
    val everyone by produceState<List<ArtistSongs>?>(null, all) { value = withContext(Dispatchers.Default) { artistGroups(all) } }
    val artist = everyone?.firstOrNull { it.name.equals(name, ignoreCase = true) }
    val title = artist?.name ?: name
    val songs = remember(artist) { artist?.songs.orEmpty() }
    val sections = remember(artist) {
        artist?.let { it.own.associate { song -> song.path to "Songs" } + it.shared.associate { song -> song.path to "With other artists" } }.orEmpty()
    }
    SongListPage(songs, everyone == null, null, title, bottom, emptyText = "No songs left by $title.", showPlay = false, sectionOf = sections) { shown ->
        item {
            CollectionHeader("ARTIST", title, songs, null, null) {
                PillButton("Play", Icons.Rounded.PlayArrow, Accent, Color.Black) { Player.play(shown, 0, from = title) }
                GlassPill("Shuffle", Icons.Rounded.Shuffle) { Player.play(shown, 0, shuffled = true, from = title) }
            }
        }
    }
}

/**
 * The top of an open playlist or genre: a big cover tinted by its picture or first song, its description, and how long
 * it all lasts. With [onEdit], clicking the cover changes it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CollectionHeader(kind: String, title: String, songs: List<Song>, playlist: Playlist?, onEdit: (() -> Unit)?, actions: @Composable () -> Unit) {
    val picture = rememberCover(playlist, 200)
    val first = rememberArt(songs.firstOrNull(), 200)
    val tint = (picture ?: first)?.color ?: DefaultArtColor
    Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.45f), Color.Transparent)))) {
        Box(Modifier.padding(start = 22.dp, top = 16.dp)) { RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", 40) { AppUi.back() } }
        Row(Modifier.padding(start = 28.dp, end = 28.dp, top = 68.dp, bottom = 18.dp), verticalAlignment = Alignment.Bottom) {
            val cover = Modifier.size(200.dp).shadow(24.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp))
            PlaylistCover(songs, if (onEdit != null) cover.bounceClick(onEdit) else cover, playlist)
            Spacer(Modifier.width(26.dp))
            Column {
                Text(kind, fontSize = 12.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.8f))
                Text(title, fontSize = 46.sp, lineHeight = 52.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                playlist?.description?.takeIf { it.isNotBlank() }?.let {
                    Text(it, fontSize = 14.sp, lineHeight = 20.sp, color = Color.White.copy(alpha = 0.8f), maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp, bottom = 4.dp))
                }
                Text(if (songs.isEmpty()) "No songs yet" else "${songCount(songs.size)} · ${totalLength(songs)}", fontSize = 14.sp, color = Color.White.copy(alpha = 0.75f))
                Spacer(Modifier.height(16.dp))
                // Wraps onto a second line in a narrow window instead of pushing buttons out of sight.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { actions() }
            }
        }
    }
}

// ---------- Song lists ----------

/** A searchable, sortable list of songs, under whatever [header] the page puts on top, and above its [footer]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SongListPage(
    songs: List<Song>,
    loading: Boolean,
    playlist: Playlist?,
    /** What the player says it's playing from. */
    from: String,
    bottom: Dp,
    emptyText: String,
    /** Play and Shuffle beside the search, for a page whose header has none of its own. */
    showPlay: Boolean = playlist == null,
    /** Each song's section, by path: the sections come in the order [songs] reaches them, each under its heading. */
    sectionOf: Map<String, String>? = null,
    /** Artists whose names match what's searched for, above the songs. */
    findArtists: Boolean = false,
    footer: LazyListScope.() -> Unit = {},
    header: LazyListScope.(shown: List<Song>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    // A playlist keeps its own order until another is picked on its page, for that page alone. Sorting one by genre
    // broke it up under headings, so that isn't offered there.
    var playlistOrder by remember { mutableStateOf<SortOrder?>(null) }
    val order = if (playlist != null) playlistOrder else UserLibrary.sortOrder
    // A big library filtered on every keystroke stutters on a slow PC: wait for a pause in the typing, then filter
    // and sort away from the screen's thread. The list on screen stays until the new one is ready.
    var search by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        if (query.isNotBlank()) delay(180)
        search = query.trim()
    }
    val sorted by produceState<List<Song>?>(null, songs, search, order, sectionOf) {
        value = withContext(Dispatchers.Default) {
            val matching = songs.filter { s -> search.isEmpty() || listOf(s.title, s.artist, s.album, s.genre).any { it.contains(search, ignoreCase = true) } }
            val ordered = if (order == null) matching else sortSongs(matching, order)
            if (sectionOf == null) ordered else {
                val sections = songs.map { sectionOf[it.path] }.distinct()
                ordered.sortedBy { sections.indexOf(sectionOf[it.path]) }
            }
        }
    }
    val library = MusicLibrary.songs.orEmpty()
    // Who can be split out of a credit like "Bruno Mars & B.o.B": anyone credited on their own somewhere.
    val solo by produceState(emptySet<String>(), library) { value = withContext(Dispatchers.Default) { soloNames(library) } }
    val everyone by produceState(emptyList<ArtistSongs>(), findArtists, library) {
        if (findArtists) value = withContext(Dispatchers.Default) { artistGroups(library).filter { it.name != UNKNOWN_ARTIST } }
    }
    val artistsFound = remember(everyone, search) { if (search.isEmpty()) emptyList() else everyone.filter { it.name.contains(search, ignoreCase = true) }.take(6) }
    val shown = sorted.orEmpty()
    val byDate = order == SortOrder.Newest || order == SortOrder.Oldest
    val heading: ((Song) -> String)? = when {
        sectionOf != null -> { s -> sectionOf[s.path].orEmpty() }
        order == SortOrder.Genre -> { s -> s.genre.ifEmpty { NO_GENRE } }
        else -> null
    }
    val grouped = remember(shown, order, sectionOf) { heading != null && shown.distinctBy { heading(it).lowercase() }.size > 1 }
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        ScrollsToTop(list)
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = bottom)) {
            header(shown)
            item {
                Row(Modifier.padding(horizontal = 28.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (showPlay) {
                        PillButton("Play", Icons.Rounded.PlayArrow, Accent, Color.Black) { Player.play(shown, 0, from = from) }
                        Spacer(Modifier.width(10.dp))
                        GlassPill("Shuffle", Icons.Rounded.Shuffle) { Player.play(shown, 0, shuffled = true, from = from) }
                        Spacer(Modifier.width(14.dp))
                    }
                    SearchField(query, "Search songs, artists, albums", Modifier.width(320.dp)) { query = it }
                    Spacer(Modifier.width(10.dp))
                    if (playlist != null) {
                        SortMenu(playlistOrder, listOf(null) + SortOrder.entries.filter { it != SortOrder.Genre }, { it?.label ?: "Playlist order" }) { playlistOrder = it }
                    } else {
                        SortMenu(UserLibrary.sortOrder, SortOrder.entries, { it.label }, UserLibrary::sortBy)
                    }
                    Spacer(Modifier.weight(1f))
                }
                if (artistsFound.isNotEmpty()) {
                    FlowRow(
                        Modifier.padding(start = 28.dp, end = 28.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) { artistsFound.forEach { ArtistChip(it) } }
                }
                Row(Modifier.padding(start = 28.dp, end = 28.dp, top = 6.dp, bottom = 6.dp)) {
                    Text("#", fontSize = 12.sp, color = Subtle, modifier = Modifier.width(36.dp))
                    Spacer(Modifier.width(58.dp)) // the cover and its gap, as in each row
                    Text("TITLE", fontSize = 12.sp, letterSpacing = 1.sp, color = Subtle, modifier = Modifier.weight(2f))
                    Text("ALBUM", fontSize = 12.sp, letterSpacing = 1.sp, color = Subtle, modifier = Modifier.weight(1.3f))
                    Text(if (byDate) "ADDED" else "LENGTH", fontSize = 12.sp, letterSpacing = 1.sp, color = Subtle, textAlign = TextAlign.End, modifier = Modifier.width(110.dp))
                    Spacer(Modifier.width(96.dp)) // the heart and the three dots
                }
                HorizontalDivider(Modifier.padding(horizontal = 28.dp), color = Color.White.copy(alpha = 0.08f))
            }
            when {
                loading || sorted == null -> items(8) { SkeletonRow() }
                shown.isEmpty() -> item { EmptyState(if (search.isNotEmpty()) "Nothing matches “$query”" else emptyText, Icons.Rounded.LibraryMusic) }
                else -> itemsIndexed(shown, key = { _, s -> s.path }) { i, song ->
                    Column(Modifier.animateItem()) {
                        if (grouped && heading != null && (i == 0 || !heading(shown[i - 1]).equals(heading(song), ignoreCase = true))) {
                            Text(heading(song), fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 28.dp, top = 16.dp, bottom = 4.dp))
                        }
                        SongRow(song, i + 1, if (byDate) formatDate(song.dateAdded) else formatTime(song.durationMs), playlist, solo) { Player.play(shown, i, from = from) }
                    }
                }
            }
            footer()
        }
        VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(bottom = bottom))
        BackToTop(list, bottom)
    }
}

/** A song row's shape while the library is still being read. */
@Composable
private fun SkeletonRow() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Skeleton(Modifier.size(width = 14.dp, height = 12.dp))
        Spacer(Modifier.width(22.dp))
        Skeleton(Modifier.size(44.dp), RoundedCornerShape(8.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(2f)) {
            Skeleton(Modifier.fillMaxWidth(0.55f).height(14.dp))
            Spacer(Modifier.height(7.dp))
            Skeleton(Modifier.fillMaxWidth(0.3f).height(11.dp))
        }
        Skeleton(Modifier.weight(1.3f).padding(end = 60.dp).height(12.dp))
        Skeleton(Modifier.size(width = 36.dp, height = 12.dp))
        Spacer(Modifier.width(96.dp))
    }
}

/** Takes [list] back to its top when the sidebar's item for this page is clicked again. */
@Composable
internal fun ScrollsToTop(list: LazyListState) {
    var seen by remember { mutableIntStateOf(AppUi.toTop) }
    LaunchedEffect(AppUi.toTop) {
        if (AppUi.toTop != seen) list.animateScrollToItem(0)
        seen = AppUi.toTop
    }
}

/** A round button that floats up once the list has scrolled away from its top, and glides back there. */
@Composable
internal fun BoxScope.BackToTop(list: LazyListState, bottom: Dp) {
    val away by remember { derivedStateOf { list.firstVisibleItemIndex > 2 } }
    val scope = rememberCoroutineScope()
    AnimatedVisibility(
        away,
        Modifier.align(Alignment.BottomEnd).padding(end = 30.dp, bottom = bottom + 14.dp),
        enter = fadeIn(tween(220)) + scaleIn(spring(dampingRatio = 0.6f, stiffness = 500f), initialScale = 0.5f),
        exit = fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.5f),
    ) {
        RoundButton(Icons.Rounded.KeyboardArrowUp, "Back to the top", 48, tint = Color.White) { scope.launch { list.animateScrollToItem(0) } }
    }
}

// A paused song's row still shows which one it is, without looking like a glitch.
internal val RestBars = floatArrayOf(0.25f, 0.45f, 0.3f, 0.55f)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongRow(song: Song, number: Int, detail: String, playlist: Playlist?, solo: Set<String>, onPlay: () -> Unit) {
    val isCurrent = Player.current?.path == song.path
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    var menu by remember { mutableStateOf(false) }
    val art = rememberArt(song, 120)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(12.dp))
            .background(if (hovered) Color.White.copy(alpha = 0.06f) else Color.Transparent)
            .hoverable(hover)
            .onClick(matcher = PointerMatcher.mouse(PointerButton.Secondary)) { menu = true }
            // One click plays it, as a tap does on the phone, and leaves no box behind on the row: the song playing
            // shows as it always has. The one already playing isn't started over, so a double click is safe too.
            .clickable(interactionSource = null, indication = null) { if (!isCurrent) onPlay() else if (!Player.isPlaying) Player.toggle() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(36.dp), contentAlignment = Alignment.CenterStart) {
            when {
                hovered -> Icon(
                    if (isCurrent && Player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (isCurrent && Player.isPlaying) "Pause" else "Play ${song.title}",
                    Modifier.size(22.dp).bounceClick { if (isCurrent) Player.toggle() else onPlay() },
                )
                isCurrent -> SpectrumBars(Modifier.size(16.dp), bars = 4, brush = SolidColor(Accent), rest = { RestBars[it] })
                else -> Text("$number", fontSize = 14.sp, color = Subtle)
            }
        }
        ArtImage(art, Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)), live = isCurrent)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(2f)) {
            Text(song.title, color = if (isCurrent) Accent else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ArtistLinks(song.artist, solo)
        }
        Text(song.album, color = Subtle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1.3f).padding(end = 12.dp))
        Text(detail, color = Subtle, fontSize = 13.sp, textAlign = TextAlign.End, modifier = Modifier.width(110.dp))
        val liked = UserLibrary.isLiked(song)
        Box(Modifier.width(48.dp), contentAlignment = Alignment.CenterEnd) {
            // Always there beside the dots, dim until the pointer is on the row; filled in once liked.
            val pop by animateFloatAsState(if (liked) 1f else 0.85f, spring(dampingRatio = 0.4f, stiffness = 500f), label = "heart")
            Icon(
                if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (liked) "Remove ${song.title} from Liked songs" else "Like ${song.title}",
                Modifier.size(20.dp).graphicsLayer { scaleX = pop; scaleY = pop }.bounceClick { UserLibrary.toggleLiked(song) },
                tint = if (liked) Accent else Color.White.copy(alpha = if (hovered) 0.85f else 0.4f),
            )
        }
        Box(Modifier.width(48.dp), contentAlignment = Alignment.CenterEnd) {
            Icon(Icons.Rounded.MoreHoriz, "More options for ${song.title}", Modifier.size(22.dp).bounceClick { menu = true }, tint = if (hovered || menu) Color.White else Subtle)
            SongMenu(song, playlist, menu, onPlay) { menu = false }
        }
    }
}

/**
 * A song's artists, each opening their own page when clicked; whatever joins them stays as the file has it. Plain
 * clickable words, not text links: in the release build the shrinker broke Compose's text links, crashing the Library.
 */
@Composable
private fun ArtistLinks(credit: String, solo: Set<String>) {
    // The credit cut into the words between names and the names themselves, the names paired with whose page they open.
    val parts = remember(credit, solo) {
        buildList {
            var at = 0
            for (name in artistsOf(credit, solo)) {
                val start = credit.indexOf(name, at, ignoreCase = true)
                if (start < 0 || name == UNKNOWN_ARTIST) continue
                if (start > at) add(credit.substring(at, start) to null)
                add(credit.substring(start, start + name.length) to name)
                at = start + name.length
            }
            if (at < credit.length) add(credit.substring(at) to null)
        }
    }
    Row {
        for ((words, artist) in parts) {
            if (artist == null) {
                Text(words, color = Subtle, fontSize = 13.sp, maxLines = 1, softWrap = false)
                continue
            }
            val hover = remember { MutableInteractionSource() }
            val hovered by hover.collectIsHoveredAsState()
            Text(
                words, color = if (hovered) Color.White else Subtle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textDecoration = if (hovered) TextDecoration.Underline else null,
                modifier = Modifier.weight(1f, fill = false).hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
                    .clickable(interactionSource = null, indication = null, onClickLabel = "Open $artist") { AppUi.open(Page.Artist(artist)) },
            )
        }
    }
}

/** An artist found by a search: their picture, name and how many songs; a click opens their page. */
@Composable
private fun ArtistChip(artist: ArtistSongs) {
    Row(
        Modifier.bounceClick { AppUi.open(Page.Artist(artist.name)) }.height(52.dp).liquidGlass(RoundedCornerShape(26.dp)).padding(start = 6.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtImage(rememberArt(artist.songs.first(), 120), Modifier.size(40.dp).clip(CircleShape))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(artist.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Artist · ${songCount(artist.songs.size)}", fontSize = 12.sp, color = Subtle, maxLines = 1)
        }
    }
}

/** An artist as a round picture, their first song's cover, with their name; a click opens their page. */
@Composable
private fun ArtistTile(artist: ArtistSongs, width: Dp) {
    Column(Modifier.width(width).bounceClick { AppUi.open(Page.Artist(artist.name)) }, horizontalAlignment = Alignment.CenterHorizontally) {
        ArtImage(rememberArt(artist.songs.first(), 340), Modifier.size(width).shadow(10.dp, CircleShape).clip(CircleShape))
        Spacer(Modifier.height(10.dp))
        Text(artist.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text(songCount(artist.songs.size), fontSize = 13.sp, color = Subtle, maxLines = 1)
    }
}

/**
 * Under a playlist: songs from the library that fit it, by the artists, genres and albums already in it and by what's
 * played and liked most, each a click from joining it. One added makes way for the next.
 */
@Composable
private fun SuggestedSongs(playlist: Playlist, songs: List<Song>, all: List<Song>) {
    val liked = UserLibrary.playlists.firstOrNull { it.id == LIKED_ID }?.songPaths.orEmpty()
    val plays = History.plays
    val suggested by produceState(emptyList<Song>(), songs, all, plays, liked) {
        value = withContext(Dispatchers.Default) { suggestions(songs, all, plays, liked.toSet()) }
    }
    if (suggested.isEmpty()) return
    Column(Modifier.padding(top = 30.dp)) {
        Text("Suggested songs", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 28.dp))
        Text(
            if (songs.isEmpty()) "What you play most, to start it off" else "From your library, by what's in this playlist and what you play most",
            fontSize = 13.sp, color = Subtle, modifier = Modifier.padding(start = 28.dp, top = 2.dp, bottom = 10.dp),
        )
        for (song in suggested) {
            SuggestionRow(song, onPlay = { Player.play(suggested, suggested.indexOf(song), from = "Suggested for ${playlist.name}") }) {
                UserLibrary.addSongs(playlist.id, listOf(song.path))
            }
        }
    }
}

@Composable
private fun SuggestionRow(song: Song, onPlay: () -> Unit, onAdd: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val isCurrent = Player.current?.path == song.path
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(12.dp))
            .background(if (hovered) Color.White.copy(alpha = 0.06f) else Color.Transparent)
            .hoverable(hover).clickable(interactionSource = null, indication = null) { if (!isCurrent) onPlay() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(36.dp))
        ArtImage(rememberArt(song, 120), Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)), live = isCurrent)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(2f)) {
            Text(song.title, color = if (isCurrent) Accent else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = Subtle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(song.album, color = Subtle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1.3f).padding(end = 12.dp))
        // As wide as a song row's length, heart and dots, so the albums line up with the playlist's above.
        Box(Modifier.width(206.dp), contentAlignment = Alignment.CenterEnd) {
            Row(
                Modifier.bounceClick(onAdd).height(34.dp).liquidGlass(RoundedCornerShape(17.dp)).padding(horizontal = 14.dp)
                    .semantics { contentDescription = "Add ${song.title}" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Add, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SongMenu(song: Song, playlist: Playlist?, open: Boolean, onPlay: () -> Unit, onClose: () -> Unit) {
    DropdownMenu(open, onClose, containerColor = SheetBg, shape = RoundedCornerShape(14.dp)) {
        MenuItem(Icons.Rounded.PlayArrow, "Play", onClose = onClose, action = onPlay)
        val liked = UserLibrary.isLiked(song)
        MenuItem(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) "Remove from Liked songs" else "Like", onClose = onClose) {
            UserLibrary.toggleLiked(song)
        }
        MenuItem(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to playlist…", onClose = onClose) { AppUi.songToFile = song }
        if (playlist != null) {
            MenuItem(Icons.Rounded.RemoveCircleOutline, "Remove from this playlist", onClose = onClose) {
                val at = playlist.songPaths.indexOf(song.path)
                UserLibrary.toggleSong(playlist.id, song.path)
                AppUi.offerUndo("Removed from ${playlist.name}") { UserLibrary.putBack(playlist.id, song.path, at) }
            }
        }
        MenuItem(Icons.Rounded.FolderOpen, "Show in folder", onClose = onClose) {
            runCatching { ProcessBuilder("explorer.exe", "/select,", song.path).start() }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        MenuItem(Icons.Rounded.Delete, "Delete from this PC", DangerText, onClose) { AppUi.songToDelete = song }
    }
}

@Composable
private fun MenuItem(icon: ImageVector, label: String, tint: Color = Color.White, onClose: () -> Unit, action: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, color = tint) },
        leadingIcon = { Icon(icon, null, tint = tint) },
        onClick = {
            onClose()
            action()
        },
    )
}

// ---------- Dialogs ----------

@Composable
private fun DeleteDialog(song: Song) {
    val art = rememberArt(song, 240)
    Dialog(onDismissRequest = { AppUi.songToDelete = null }) {
        Column(
            Modifier.width(400.dp).clip(RoundedCornerShape(26.dp)).background(SheetBg)
                .background(Brush.verticalGradient(listOf((art?.color ?: DefaultArtColor).copy(alpha = 0.3f), Color.Transparent)))
                .padding(26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ArtImage(art, Modifier.size(110.dp).shadow(18.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)))
            Spacer(Modifier.height(16.dp))
            Text("Delete this song?", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "“${song.title}” will be moved to the Recycle Bin, so you can still get it back from there.",
                color = Subtle, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassPill("Keep it", Icons.Rounded.RemoveCircleOutline, Modifier.weight(1f)) { AppUi.songToDelete = null }
                PillButton("Delete", Icons.Rounded.Delete, Danger, Color.White, Modifier.weight(1f)) {
                    AppUi.songToDelete = null
                    MusicLibrary.delete(song) { gone -> AppUi.notice = if (gone) "Moved “${song.title}” to the Recycle Bin" else "Couldn't delete this song" }
                }
            }
        }
    }
}

/** Adding one song to playlists: each playlist with its cover, ticked once the song is in it. */
@Composable
private fun AddToPlaylistDialog(song: Song) {
    var creating by remember { mutableStateOf(false) }
    val art = rememberArt(song, 160)
    val all = MusicLibrary.songs.orEmpty()
    val playlists = UserLibrary.playlists.filter { it.id != LIKED_ID }
    fun close() {
        AppUi.songToFile = null
    }
    Dialog(onDismissRequest = ::close) {
        PlaylistSheet(art?.color ?: DefaultArtColor, 440.dp) {
            SheetHeader("ADD TO PLAYLIST", song.title, song.artist, ::close) { ArtImage(art, Modifier.fillMaxSize()) }
            SheetRow("Make a new playlist with this song", onClick = { creating = true }) {
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(AccentBrush),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Add, null, Modifier.size(28.dp), tint = Color.Black) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("New playlist", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("Starts with this song", fontSize = 12.sp, color = Subtle)
                }
            }
            if (playlists.isEmpty()) {
                Text(
                    "No playlists yet. Make the first one above.",
                    fontSize = 13.sp, color = Subtle, modifier = Modifier.padding(horizontal = 22.dp, vertical = 18.dp),
                )
            } else {
                Text(
                    "YOUR PLAYLISTS", fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, color = Subtle,
                    modifier = Modifier.padding(start = 22.dp, top = 12.dp, bottom = 4.dp),
                )
                val lists = rememberLazyListState()
                Box(Modifier.heightIn(max = 340.dp)) {
                    LazyColumn(state = lists) {
                        items(playlists, key = { it.id }) { playlist ->
                            val added = song.path in playlist.songPaths
                            val songs = songsIn(playlist, all)
                            SheetRow(if (added) "Take it out of ${playlist.name}" else "Add it to ${playlist.name}", onClick = { UserLibrary.toggleSong(playlist.id, song.path) }) {
                                PlaylistCover(songs, Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)), playlist)
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(playlist.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        if (added) "Added · ${songCount(songs.size)}" else songCount(songs.size),
                                        fontSize = 12.sp, color = if (added) Accent else Subtle, maxLines = 1,
                                    )
                                }
                                AddedMark(added)
                            }
                        }
                    }
                    Box(Modifier.matchParentSize()) { VerticalScrollbar(rememberScrollbarAdapter(lists), Modifier.align(Alignment.CenterEnd).fillMaxHeight()) } // as tall as the list, not the dialog's limit
                }
            }
            SheetFooter("Saved as you tap") { PillButton("Done", Icons.Rounded.Check, Accent, Color.Black, onClick = ::close) }
        }
    }
    if (creating) PlaylistDialog("New playlist", "Create", null, listOf(song), onDismiss = { creating = false }) { name, description, cover ->
        creating = false
        UserLibrary.create(name, listOf(song.path), description, cover)
        AppUi.songToFile = null
        AppUi.notice = "Added to $name"
    }
}

/** The card every playlist dialog sits on: the colour of its music washing down into the dark. */
@Composable
private fun PlaylistSheet(tint: Color, width: Dp, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    val wash by animateColorAsState(tint.darken(0.45f), tween(500), label = "wash")
    Column(
        modifier.width(width).shadow(30.dp, shape).clip(shape)
            .background(Brush.verticalGradient(0f to wash, 0.6f to SheetBg))
            .border(1.dp, Color.White.copy(alpha = 0.1f), shape),
        content = content,
    )
}

/** The top of a playlist dialog: a picture, what the dialog does, what it's about, and a close button. */
@Composable
private fun SheetHeader(caption: String, title: String, detail: String?, onClose: () -> Unit, picture: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 16.dp, top = 20.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(60.dp).shadow(14.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp))) { picture() }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(caption, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, color = Color.White.copy(alpha = 0.6f))
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, fontSize = 13.sp, color = Color.White.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        RoundButton(Icons.Rounded.Close, "Close", 36, onClick = onClose)
    }
}

/** A row to click in a playlist dialog, lit up under the pointer. */
@Composable
private fun SheetRow(label: String, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp).clip(RoundedCornerShape(14.dp))
            .background(if (hovered) Color.White.copy(alpha = 0.07f) else Color.Transparent)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand).clickable(onClickLabel = label, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** The bottom of a playlist dialog: a quiet [note] and its buttons. */
@Composable
private fun SheetFooter(note: String, buttons: @Composable RowScope.() -> Unit) {
    HorizontalDivider(Modifier.padding(top = 10.dp), color = Color.White.copy(alpha = 0.07f))
    Row(
        Modifier.fillMaxWidth().padding(start = 22.dp, end = 18.dp, top = 14.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(note, fontSize = 12.sp, color = Subtle, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        buttons()
    }
}

/** A tick in a green circle once [added], a plus in glass before, with a small pop when it changes. */
@Composable
private fun AddedMark(added: Boolean) {
    val on by animateFloatAsState(if (added) 1f else 0f, tween(180), label = "added")
    val pop = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(added) {
        if (first) {
            first = false
        } else if (!Motion.calm) {
            pop.snapTo(0.7f)
            pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 500f))
        }
    }
    Box(
        Modifier.size(30.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(CircleShape)
            .background(lerp(Color.White.copy(alpha = 0.08f), Accent, on))
            .border(1.dp, Color.White.copy(alpha = 0.2f * (1 - on)), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (added) Icons.Rounded.Check else Icons.Rounded.Add, null, Modifier.size(18.dp), tint = lerp(Color.White, Color.Black, on))
    }
}

/**
 * A playlist's name, picture and description, for a new playlist or one being edited. A chosen picture is copied in
 * straight away so it can be shown, and deleted again if it ends up unused.
 */
@Composable
internal fun PlaylistDialog(
    title: String,
    confirm: String,
    start: Playlist?,
    songs: List<Song>,
    onDismiss: () -> Unit,
    onDone: (name: String, description: String, cover: String) -> Unit,
) {
    var name by remember { mutableStateOf(start?.name.orEmpty()) }
    var description by remember { mutableStateOf(start?.description.orEmpty()) }
    var cover by remember { mutableStateOf(start?.cover.orEmpty()) }
    var problem by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun useCover(next: String) {
        if (cover != start?.cover) Covers.delete(cover) // one chosen in this dialog, now replaced
        cover = next
    }
    fun choose() {
        if (importing) return
        val file = pickPicture() ?: return
        importing = true
        scope.launch {
            val copied = withContext(Dispatchers.IO) { Covers.import(file) }
            importing = false
            problem = if (copied == null) "Kiku couldn't open that picture. Try a JPEG or PNG." else null
            copied?.let(::useCover)
        }
    }
    fun cancel() {
        if (cover != start?.cover) Covers.delete(cover)
        onDismiss()
    }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val picture = rememberCover(Playlist("", "", emptyList(), cover = cover), 120)
    val first = rememberArt(songs.firstOrNull(), 120)
    val naming = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { naming.requestFocus() } }
    fun done() {
        if (name.isBlank()) return
        if (start != null && start.cover != cover) Covers.delete(start.cover) // the picture it had before
        onDone(name.trim(), description.trim(), cover)
    }
    Dialog(onDismissRequest = ::cancel) {
        PlaylistSheet((picture ?: first)?.color ?: DefaultArtColor, 660.dp) {
            Row(Modifier.fillMaxWidth().padding(start = 26.dp, end = 16.dp, top = 20.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("PLAYLIST", fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, color = Color.White.copy(alpha = 0.6f))
                    Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                }
                RoundButton(Icons.Rounded.Close, "Close without saving", 36, onClick = ::cancel)
            }
            Row(Modifier.padding(horizontal = 26.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(190.dp).shadow(22.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).hoverable(hover).bounceClick(::choose)
                            .semantics { contentDescription = if (cover.isEmpty()) "Choose a picture" else "Change the picture" },
                        contentAlignment = Alignment.Center,
                    ) {
                        PlaylistCover(songs, Modifier.fillMaxSize(), Playlist("", name, emptyList(), cover = cover))
                        if (importing) CircularProgressIndicator(Modifier.size(36.dp), color = Color.White, strokeWidth = 3.dp)
                        androidx.compose.animation.AnimatedVisibility(hovered || (cover.isEmpty() && songs.isEmpty()), enter = fadeIn(), exit = fadeOut()) {
                            Column(
                                // Lighter over the empty tile, so it still reads as a picture waiting to be chosen.
                                Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (cover.isEmpty() && songs.isEmpty()) 0.2f else 0.5f)),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(36.dp))
                                Spacer(Modifier.height(6.dp))
                                Text(if (cover.isEmpty()) "Choose a picture" else "Change picture", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (cover.isNotEmpty()) {
                        SmallGlassButton(Icons.Rounded.Delete, "Remove picture") { useCover("") }
                    } else {
                        Text(if (songs.isEmpty()) "Or its songs will make one" else "Made from its songs", fontSize = 12.sp, color = Subtle)
                    }
                }
                Spacer(Modifier.width(24.dp))
                Column(Modifier.weight(1f)) {
                    FieldLabel("Name", "${name.length}/60")
                    GlassField(name, "My playlist", Modifier.height(54.dp), singleLine = true, big = true, focus = naming, onSubmit = ::done) { name = it.take(60) }
                    Spacer(Modifier.height(16.dp))
                    FieldLabel("Description", "${description.length}/300")
                    GlassField(description, "A mood, a trip, a workout", Modifier.height(104.dp), singleLine = false) { description = it.take(300) }
                    problem?.let { Text(it, color = DangerText, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)) }
                }
            }
            Spacer(Modifier.height(10.dp))
            SheetFooter(if (name.isBlank()) "Give it a name first" else "") {
                GlassPill("Cancel", Icons.Rounded.Close, onClick = ::cancel)
                PillButton(confirm, Icons.Rounded.Check, if (name.isBlank()) Accent.copy(alpha = 0.35f) else Accent, Color.Black, onClick = ::done)
            }
        }
    }
}

/** What a text box is for, with how much of it is used on the right. */
@Composable
private fun FieldLabel(label: String, used: String) {
    Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, bottom = 6.dp)) {
        Text(
            label.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
            color = Color.White.copy(alpha = 0.6f), modifier = Modifier.weight(1f),
        )
        Text(used, fontSize = 11.sp, color = Subtle)
    }
}

/** A small glass button with an icon and a few words, in red for taking something away. */
@Composable
private fun SmallGlassButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.bounceClick(onClick).height(32.dp).liquidGlass(RoundedCornerShape(10.dp)).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = DangerText)
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = DangerText)
    }
}

/** A text box in glass, showing [placeholder] while it's empty. */
@Composable
private fun GlassField(
    value: String,
    placeholder: String,
    modifier: Modifier,
    singleLine: Boolean,
    big: Boolean = false,
    focus: FocusRequester? = null,
    onSubmit: (() -> Unit)? = null,
    onChange: (String) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val ring by animateColorAsState(if (focused) Accent.copy(alpha = 0.8f) else Color.Transparent, tween(160), label = "ring")
    val size = if (big) 20.sp else 15.sp
    val weight = if (big) FontWeight.SemiBold else FontWeight.Normal
    Box(
        modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(14.dp)).border(1.5.dp, ring, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = if (singleLine) 0.dp else 12.dp),
        contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
    ) {
        if (value.isEmpty()) Text(placeholder, color = Subtle, fontSize = size, fontWeight = weight)
        BasicTextField(
            value, onChange,
            singleLine = singleLine,
            textStyle = TextStyle(color = Color.White, fontSize = size, lineHeight = if (big) 26.sp else 21.sp, fontWeight = weight),
            cursorBrush = SolidColor(Accent),
            modifier = (if (singleLine) Modifier.fillMaxWidth() else Modifier.fillMaxSize())
                .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent {
                    val enter = onSubmit != null && it.type == KeyEventType.KeyDown && it.key == Key.Enter
                    if (enter) onSubmit?.invoke()
                    enter
                },
        )
    }
}

/** Windows' own file picker, for a picture. Null if the person closes it without choosing one. */
private fun pickPicture(): File? {
    val dialog = FileDialog(null as Frame?, "Choose a picture for this playlist", FileDialog.LOAD)
    dialog.directory = runCatching { Shell32Util.getKnownFolderPath(KnownFolders.FOLDERID_Pictures) }.getOrNull()
    dialog.file = "*.jpg;*.jpeg;*.png;*.gif;*.bmp" // on Windows this is the picker's file type filter
    dialog.isVisible = true // waits here until the picker closes
    return dialog.files.firstOrNull()
}

/** Adding songs to an open playlist: search the library and tick songs in or out. */
@Composable
internal fun SongPickerDialog(playlist: Playlist, all: List<Song>, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val current = UserLibrary.playlists.firstOrNull { it.id == playlist.id } ?: playlist
    val before = remember { current.songPaths.toSet() }
    val inList = songsIn(current, all)
    val shown = remember(all, query) {
        sortSongs(all.filter { s -> query.isBlank() || listOf(s.title, s.artist, s.album).any { it.contains(query.trim(), ignoreCase = true) } }, SortOrder.TitleAz)
    }
    val picture = rememberCover(current, 120)
    val first = rememberArt(inList.firstOrNull(), 120)
    val addedNow = current.songPaths.count { it !in before }
    Dialog(onDismissRequest = onClose) {
        PlaylistSheet((picture ?: first)?.color ?: DefaultArtColor, 580.dp, Modifier.heightIn(max = 700.dp)) {
            SheetHeader("ADD SONGS TO", current.name, "${songCount(inList.size)} · ${totalLength(inList)}", onClose) {
                PlaylistCover(inList, Modifier.fillMaxSize(), current)
            }
            SearchField(query, "Find a song, artist or album", Modifier.padding(start = 22.dp, end = 22.dp, bottom = 10.dp).fillMaxWidth()) { query = it }
            if (shown.isEmpty()) {
                Text(
                    if (all.isEmpty()) "Your library is empty. Add some music first." else "No songs match \u201c${query.trim()}\u201d.",
                    fontSize = 13.sp, color = Subtle, modifier = Modifier.padding(horizontal = 22.dp, vertical = 18.dp),
                )
            }
            val picks = rememberLazyListState()
            Box(Modifier.weight(1f, fill = false)) {
                LazyColumn(state = picks) {
                    items(shown, key = { it.path }) { song ->
                        val added = song.path in current.songPaths
                        SheetRow(if (added) "Take ${song.title} out" else "Add ${song.title}", onClick = { UserLibrary.toggleSong(playlist.id, song.path) }) {
                            ArtImage(rememberArt(song, 120), Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    song.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (added) Accent else Color.White,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    listOf(song.artist, song.album).filter { it.isNotBlank() }.joinToString(" · "),
                                    fontSize = 12.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(formatTime(song.durationMs), fontSize = 12.sp, color = Subtle, modifier = Modifier.padding(horizontal = 12.dp))
                            AddedMark(added)
                        }
                    }
                }
                Box(Modifier.matchParentSize()) { VerticalScrollbar(rememberScrollbarAdapter(picks), Modifier.align(Alignment.CenterEnd).fillMaxHeight()) } // as tall as the list, not the dialog's limit
            }
            SheetFooter(if (addedNow > 0) "Added ${songCount(addedNow)}" else "Tap a song to add it") {
                PillButton("Done", Icons.Rounded.Check, Accent, Color.Black, onClick = onClose)
            }
        }
    }
}

/** What turning sharing on really means, said plainly before it happens. It's off until someone says yes here. */
@Composable
internal fun ShareDialog(onCancel: () -> Unit, onAccept: () -> Unit) {
    Dialog(onDismissRequest = onCancel) {
        Column(Modifier.width(560.dp).clip(RoundedCornerShape(26.dp)).background(SheetBg).padding(26.dp)) {
            Text("Share your downloads?", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Some people only send music to those who share back, so this can mean fewer refusals. It helps others find songs, but doesn't make your downloads faster.",
                color = Subtle, fontSize = 14.sp, lineHeight = 20.sp,
            )
            Spacer(Modifier.height(16.dp))
            ShareFact(Icons.Rounded.FolderOpen, "Only what Kiku downloaded", "Anyone on the network can see and download the songs in Music\\Kiku. Nothing else on your PC is shared.")
            ShareFact(Icons.Rounded.Visibility, "People can see it's you", "They see your online name, your IP address and the names of those songs. An IP address can show roughly where you are.")
            ShareFact(Icons.Rounded.LockOpen, "It isn't encrypted", "This network has no encryption, so your internet provider can see what you send. Only a VPN hides that.")
            ShareFact(Icons.Rounded.Gavel, "What you share is on you", "Only share music you have the right to. Sharing copyrighted music without permission is against the law in many countries, and people have been sued for it.")
            ShareFact(Icons.Rounded.Schedule, "Only while Kiku is open", "One upload at a time. Turn it off in Settings whenever you like.")
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassPill("Keep it off", Icons.Rounded.Close, Modifier.weight(1f), onClick = onCancel)
                PillButton("Share", Icons.Rounded.IosShare, Accent, Color.Black, Modifier.weight(1f), onAccept)
            }
        }
    }
}

@Composable
private fun ShareFact(icon: ImageVector, title: String, detail: String) {
    Row(Modifier.padding(bottom = 14.dp)) {
        Icon(icon, null, Modifier.padding(top = 2.dp).size(22.dp), tint = Accent)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(detail, color = Subtle, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

/** The same documents as in the repository, so what people read in the app can't drift from what's published. */
@Composable
fun TermsDialog(onClose: () -> Unit) = DocumentDialog(listOf("TERMS.md", "PRIVACY.md"), onClose)

/** Shows the documents shipped with Kiku. Plain-text licences are reflowed into paragraphs under their own title. */
@Composable
fun DocumentDialog(names: List<String>, onClose: () -> Unit) {
    val lines = remember(names) {
        names.flatMap { name ->
            val text = Thread.currentThread().contextClassLoader.getResourceAsStream(name)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (!name.endsWith(".txt")) return@flatMap text.lines()
            val paragraphs = text.trim().split(Regex("""\n\s*\n""")).map { block -> block.lines().joinToString(" ") { it.trim() } }
            listOf("# " + paragraphs.first()) + paragraphs.drop(1).flatMap { listOf(it, "") }
        }
    }
    Dialog(onDismissRequest = onClose) {
        Box(Modifier.width(640.dp).heightIn(max = 720.dp).clip(RoundedCornerShape(24.dp)).background(SheetBg)) {
            val list = rememberLazyListState()
            LazyColumn(state = list, contentPadding = PaddingValues(28.dp)) {
                items(lines) { line ->
                    when {
                        line.startsWith("# ") -> Text(line.drop(2), fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
                        line.startsWith("## ") -> Text(line.drop(3), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
                        line.startsWith("- ") -> Text("•  " + line.drop(2), color = Subtle, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(bottom = 6.dp))
                        line.isNotBlank() -> Text(line, color = Subtle, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(bottom = 8.dp))
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(onClose) { Text("Close", color = Accent, fontWeight = FontWeight.Bold) }
                    }
                }
            }
            VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}
