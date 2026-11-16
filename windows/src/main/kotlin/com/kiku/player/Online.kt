package com.kiku.player

import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.material.icons.rounded.Pause
import kotlinx.coroutines.delay
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import java.io.ByteArrayInputStream
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.net.URL
import javax.imageio.ImageIO
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

private val Amber = Color(0xFFFFB74D)
private val Sky = Color(0xFF4FC3F7)

// ---------- Screen ----------

private enum class ResultTab { Songs, Albums, Lossless }

/** Online's three shelves: songs that stream for free, live radio, and music people share for downloading. */
private enum class Shelf(val label: String) { Stream("Stream"), Radio("Radio"), Shared("Shared") }

/**
 * Music from the internet: free songs and radio that play straight away, and other people's shared music to pull into
 * the library. Just music: no chats, rooms or lists of people.
 */
@Composable
fun FindMusicScreen(userName: String, request: String?, bottomPadding: Dp, onRequestHandled: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var shelf by rememberSaveable { mutableStateOf(Shelf.Stream) }
    var tab by rememberSaveable { mutableStateOf(ResultTab.Songs) }
    var openAlbumKey by rememberSaveable { mutableStateOf<String?>(null) }
    var order by rememberSaveable { mutableStateOf(ResultOrder.BestMatch) }
    var showDownloads by remember { mutableStateOf(false) }
    val results = Soulseek.results
    val searched = Soulseek.lastQuery
    val songs = remember(results, order, searched) { rankSongs(groupSongs(results), searched, order) }
    val losslessSongs = remember(results, order, searched) { rankSongs(groupSongs(results.filter { it.lossless }), searched, order) }
    val albums = remember(results) { groupAlbums(results) }
    val resultsList = rememberLazyListState()
    LaunchedEffect(Unit) { FreeMusic.showPopular() }
    // Signing in as the page opens, instead of when the first search is sent, takes that wait out of searching.
    LaunchedEffect(Soulseek.account) { if (Soulseek.account != null) Soulseek.warmUp() }
    fun searchEverywhere(text: String) {
        FreeMusic.search(text)
        if (Soulseek.account != null) Soulseek.search(text)
    }
    LaunchedEffect(request) {
        if (request != null) {
            query = request
            tab = ResultTab.Songs
            openAlbumKey = null
            // A song someone already knows by name is most likely among what people share.
            shelf = if (Soulseek.account != null) Shelf.Shared else Shelf.Stream
            searchEverywhere(request)
            onRequestHandled()
        }
    }

    AnimatedContent(
        openAlbumKey,
        transitionSpec = { pageTransition(forward = targetState != null) },
        label = "albumPage",
    ) { albumKey ->
        val openAlbum = albums.firstOrNull { it.key == albumKey }
        val list = if (albumKey == null) resultsList else rememberLazyListState()
        Box(Modifier.fillMaxSize()) {
            ScrollsToTop(list)
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 12.dp),
                state = list,
                contentPadding = PaddingValues(bottom = bottomPadding + 16.dp),
            ) {
                item(contentType = "title") {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 16.dp, end = 20.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (openAlbum != null) {
                            IconButton({ openAlbumKey = null }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                        } else {
                            Icon(Icons.Rounded.Public, null, Modifier.padding(start = 8.dp, end = 8.dp).size(30.dp), tint = Accent)
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(if (openAlbum != null) "Album" else "Online", fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
                        Spacer(Modifier.weight(1f))
                        if (Soulseek.account != null) DownloadsButton { showDownloads = true }
                    }
                }
                when {
                    openAlbum != null -> {
                        item(contentType = "albumHeader") { AlbumHeader(openAlbum) }
                        items(openAlbum.tracks, key = { it.key }, contentType = { "track" }) { TrackRow(it) }
                    }
                    else -> {
                        item(contentType = "search") {
                            SearchField(
                                query, "Songs, artists or stations", Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth(),
                                onSubmit = {
                                    tab = ResultTab.Songs
                                    searchEverywhere(query)
                                },
                            ) { query = it }
                        }
                        item(contentType = "shelves") { Shelves(shelf) { shelf = it } }
                        when (shelf) {
                            Shelf.Stream -> freeShelf(radio = false)
                            Shelf.Radio -> freeShelf(radio = true)
                            Shelf.Shared -> if (Soulseek.account == null) {
                                item(contentType = "sharedIntro") {
                                    Text(
                                        "Music people share from their own collections, for downloading into your library. " +
                                            "Most well-known songs are here. Choose a name to start.",
                                        color = Subtle, fontSize = 14.sp, lineHeight = 20.sp,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                                    )
                                }
                                item(contentType = "signIn") { SignInCard(userName) }
                            } else {
                                sharedShelf(songs, losslessSongs, albums, tab, order, { order = it }, { tab = it }) { openAlbumKey = it }
                            }
                        }
                    }
                }
            }
            VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(bottom = bottomPadding))
            BackToTop(list, bottomPadding)
        }
    }
    if (showDownloads) DownloadsDialog { showDownloads = false }
}

/** People's shared music: songs, albums and lossless copies, each one to download or listen to. */
private fun LazyListScope.sharedShelf(
    songs: List<SongGroup>,
    losslessSongs: List<SongGroup>,
    albums: List<AlbumGroup>,
    tab: ResultTab,
    order: ResultOrder,
    onOrder: (ResultOrder) -> Unit,
    onTab: (ResultTab) -> Unit,
    onOpenAlbum: (String) -> Unit,
) {
    val results = Soulseek.results
    item(contentType = "resultsHeader") {
        SearchHeader(songs.size, albums.size, losslessSongs.size, tab, order, onOrder) { onTab(it) }
    }
    if (Soulseek.lastQuery.isEmpty() && results.isEmpty()) {
        item(contentType = "empty") {
            EmptyState("Search for any song, and download it straight into your library.", Icons.Rounded.Public)
        }
    }
    if (Soulseek.searching && results.isEmpty()) {
        items(4, contentType = { "skeleton" }) { SkeletonCard() }
    }
    if (tab == ResultTab.Albums && albums.isNotEmpty()) {
        items(albums.chunked(4), key = { it.first().key }, contentType = { "albums" }) { row ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { album -> AlbumCard(album, Modifier.weight(1f)) { onOpenAlbum(album.key) } }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    } else {
        items(if (tab == ResultTab.Lossless) losslessSongs else songs, key = { it.key }, contentType = { "song" }) {
            SongCard(it, Modifier.animateItem(fadeInSpec = tween(220), fadeOutSpec = null))
        }
    }
}

// ---------- Free songs and radio ----------

/** Apple's segmented control: the choices in one glass capsule, with a pill that glides to the chosen one. */
@Composable
private fun Shelves(selected: Shelf, onSelect: (Shelf) -> Unit) {
    BoxWithConstraints(
        Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp).widthIn(max = 520.dp).fillMaxWidth().height(42.dp)
            .liquidGlass(RoundedCornerShape(21.dp)).padding(3.dp),
    ) {
        val width = maxWidth / Shelf.entries.size
        val offset by animateDpAsState(
            width * selected.ordinal,
            if (Motion.calm) snap() else spring(dampingRatio = 0.75f, stiffness = 450f),
            label = "shelf",
        )
        Box(Modifier.offset(x = offset).width(width).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(Accent))
        Row(Modifier.fillMaxSize()) {
            Shelf.entries.forEach { shelf ->
                val on = shelf == selected
                val ink by animateColorAsState(if (on) Color.Black else Color.White, tween(200), label = "shelfInk")
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp))
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { onSelect(shelf) }
                        .semantics {
                            this.selected = on
                            role = Role.Tab
                        },
                    contentAlignment = Alignment.Center,
                ) { Text(shelf.label, color = ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1) }
            }
        }
    }
}

/** Free songs or live stations: what's popular until there's a search, then what matches it. */
private fun LazyListScope.freeShelf(radio: Boolean) {
    val tracks = if (radio) FreeMusic.stations else FreeMusic.songs
    val finding = if (radio) FreeMusic.findingStations else FreeMusic.findingSongs
    val unreachable = if (radio) FreeMusic.stationsUnreachable else FreeMusic.songsUnreachable
    item(contentType = "freeHeader") { FreeHeader(radio, tracks, finding, unreachable) }
    if (finding && tracks.isEmpty()) items(4, contentType = { "skeleton" }) { SkeletonCard() }
    itemsIndexed(tracks, key = { _, track -> track.key }, contentType = { _, _ -> "free" }) { index, track ->
        FreeCard(track, Player.current?.path == track.streamUrl, Modifier.animateItem(fadeInSpec = tween(220), fadeOutSpec = null)) {
            when {
                Player.current?.path == track.streamUrl -> AppUi.showPlayer = true
                radio -> {
                    FreeMusic.countPlay(track)
                    Player.play(FreeMusic.asSongs(listOf(track)), 0)
                }
                else -> Player.play(FreeMusic.asSongs(tracks), index) // a song plays on into the ones listed after it, like an album would
            }
        }
    }
}

@Composable
private fun FreeHeader(radio: Boolean, tracks: List<FreeTrack>, finding: Boolean, unreachable: Boolean) {
    val query = FreeMusic.query
    Column(Modifier.padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 6.dp)) {
        Text(
            when {
                !query.isNullOrEmpty() -> "Results for “$query”"
                radio -> "Popular stations"
                else -> "Trending now"
            },
            fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            when {
                unreachable -> "Couldn't reach ${if (radio) "the radio directory" else "the music catalogs"}. Check your connection and search again."
                tracks.isEmpty() && finding -> if (radio) "Tuning in…" else "Looking…"
                tracks.isEmpty() -> "Nothing found. Try other words."
                radio -> "Live, and free to play"
                else -> "Free to play, from " + tracks.map { it.source }.distinct().let { names ->
                    if (names.size == 1) names[0] else names.dropLast(1).joinToString(", ") + " and " + names.last()
                }
            },
            color = Subtle, fontSize = 13.sp,
        )
    }
}

/** One free song or station. Clicking anywhere on it plays it. */
@Composable
private fun FreeCard(track: FreeTrack, playing: Boolean, modifier: Modifier, onPlay: () -> Unit) {
    Row(
        modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().liquidGlass(RoundedCornerShape(22.dp))
            .pointerHoverIcon(PointerIcon.Hand).clickable(onClickLabel = "Play", onClick = onPlay).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WebCover(track.artUrl, track.title, if (track.live) Icons.Rounded.Radio else Icons.Rounded.MusicNote, Modifier.size(58.dp).clip(RoundedCornerShape(14.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (playing) {
                    SpectrumBars(Modifier.size(14.dp), bars = 4, brush = SolidColor(Accent), rest = { RestBars[it] })
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    track.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (playing) Accent else Color.White,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                if (track.live) listOf(track.artist, track.details).filter { it.isNotEmpty() }.joinToString("  ·  ") else track.artist,
                fontSize = 13.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (track.live) "LIVE" else track.source, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (track.live) DangerText else Accent, maxLines = 1)
                val facts = listOfNotNull(track.license, track.durationMs.takeIf { it > 0 }?.let(::formatTime)).joinToString("  ·  ")
                if (facts.isNotEmpty()) Text("  ·  $facts", fontSize = 12.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(if (playing) Accent else Color.White.copy(alpha = 0.1f)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(22.dp), tint = if (playing) Color.Black else Color.White) }
    }
}

private val webPictures = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>) = size > 120
}
private val pictureLoads = Semaphore(4)

/** A free song's cover or a station's logo, fetched from its catalog, or a tile in a colour of its own without one. */
@Composable
private fun WebCover(url: String?, seed: String, icon: ImageVector, modifier: Modifier) {
    val picture by produceState(url?.let { synchronized(webPictures) { webPictures[it] } }, url) {
        if (url != null && value == null) {
            value = pictureLoads.withPermit {
                withContext(Dispatchers.IO) {
                    runCatching {
                        downloadPicture(url)?.let { bytes -> ImageIO.read(ByteArrayInputStream(bytes))?.let { ArtStore.scaled(it, 192).toComposeImageBitmap() } }
                    }.getOrNull()
                }
            }?.also { synchronized(webPictures) { webPictures[url] = it } }
        }
    }
    Crossfade(picture, modifier, animationSpec = tween(350), label = "webCover") { image ->
        if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else PlaceholderTile(seed, icon)
    }
}

/** A result card's shape while people are still answering. */
@Composable
private fun SkeletonCard() {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().liquidGlass(RoundedCornerShape(22.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Skeleton(Modifier.size(58.dp), RoundedCornerShape(14.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Skeleton(Modifier.fillMaxWidth(0.5f).height(14.dp))
            Spacer(Modifier.height(7.dp))
            Skeleton(Modifier.fillMaxWidth(0.3f).height(11.dp))
            Spacer(Modifier.height(7.dp))
            Skeleton(Modifier.fillMaxWidth(0.2f).height(10.dp))
        }
        Skeleton(Modifier.size(38.dp), CircleShape)
    }
}

/** A starting point for the name: letters from the person's own name and a few digits. They still choose it. */
private fun suggestedName(userName: String): String {
    val letters = userName.lowercase().filter { it in 'a'..'z' }.take(12).ifEmpty { "listener" }
    return letters + Random.nextInt(100, 10_000)
}

/**
 * Most people have no account here, so this is one step: choose a name. Kiku makes a strong password itself and keeps
 * it encrypted, which also means nobody can reuse a real password on a network that sends passwords unencrypted.
 */
@Composable
private fun SignInCard(userName: String) {
    var haveAccount by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf(suggestedName(userName)) }
    var password by remember { mutableStateOf("") }
    Column(
        Modifier.padding(16.dp).fillMaxWidth().liquidGlass(RoundedCornerShape(24.dp)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (haveAccount) "Sign in" else "Choose your name", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(
            if (haveAccount) "Signing in here signs you out anywhere else you use this account."
            else "That's all you need: no email, and no password to think of. Kiku creates a strong one and keeps it encrypted on this PC.",
            color = Subtle, fontSize = 14.sp, lineHeight = 20.sp,
        )
        OutlinedTextField(
            name, { name = it.take(30) },
            label = { Text(if (haveAccount) "Username" else "Your name online") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        AnimatedVisibility(haveAccount) {
            OutlinedTextField(
                password, { password = it },
                label = { Text("Password") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Soulseek.loginError?.let { Text(it, color = Amber, fontSize = 13.sp) }
        if (Soulseek.link == Link.Unreachable) Text("Couldn't reach the network. Check your connection.", color = Amber, fontSize = 13.sp)
        val ready = name.isNotBlank() && (!haveAccount || password.isNotEmpty()) && Soulseek.link != Link.Connecting
        PillButton(
            if (Soulseek.link == Link.Connecting) "Connecting…" else "Continue",
            Icons.AutoMirrored.Rounded.ArrowForward,
            if (ready) Accent else Color.White.copy(alpha = 0.1f),
            if (ready) Color.Black else Color.White,
            Modifier.fillMaxWidth(),
        ) { if (ready) Soulseek.signIn(name.trim(), password.takeIf { haveAccount }) }
        Text(
            "Music here comes from other people's shared folders over a peer-to-peer network. They can see your IP address, " +
                "and searches aren't encrypted. Only download music you have the right to.",
            color = Subtle, fontSize = 12.sp, lineHeight = 17.sp,
        )
        TextButton({ haveAccount = !haveAccount }) { Text(if (haveAccount) "Create a new one instead" else "I already have an account") }
    }
}

// ---------- Results header ----------

@Composable
private fun SearchHeader(songCount: Int, albumCount: Int, losslessCount: Int, tab: ResultTab, order: ResultOrder, onOrder: (ResultOrder) -> Unit, onTab: (ResultTab) -> Unit) {
    val results = Soulseek.results
    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp)) {
        if (Soulseek.lastQuery.isNotEmpty()) {
            Text("Results for “${Soulseek.lastQuery}”", fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
        }
        val people = remember(results) { results.distinctBy { it.user }.size }
        val status = when {
            Soulseek.link == Link.Unreachable -> "Couldn't reach the network. Check your connection and search again."
            Soulseek.link == Link.Rejected -> Soulseek.loginError
            Soulseek.link == Link.SignedInElsewhere -> "Your account signed in somewhere else. Search again to use it here."
            results.isNotEmpty() -> "Shared by $people ${if (people == 1) "person" else "people"}" + if (Soulseek.searching) ", still looking…" else ""
            Soulseek.searching -> "Asking people…"
            Soulseek.lastQuery.isNotEmpty() -> "Nothing found. Try fewer or different words."
            else -> null
        }
        status?.let { Text(it, color = Subtle, fontSize = 13.sp) }
        Soulseek.alsoTried?.let { Text("Nothing had every word, so Kiku also looked for “$it”.", color = Subtle, fontSize = 13.sp) }
        if (Soulseek.searching) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                color = Accent, trackColor = Color.White.copy(alpha = 0.1f),
            )
        }
        if (songCount > 0) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Scrolls on a narrow screen, so no chip gets squeezed until its number breaks.
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip("Songs", tab == ResultTab.Songs, songCount) { onTab(ResultTab.Songs) }
                    if (albumCount > 0) GlassChip("Albums", tab == ResultTab.Albums, albumCount) { onTab(ResultTab.Albums) }
                    if (losslessCount > 0) GlassChip("Lossless", tab == ResultTab.Lossless, losslessCount) { onTab(ResultTab.Lossless) }
                }
                if (tab != ResultTab.Albums) SortMenu(order, ResultOrder.entries, { it.label }, onOrder)
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

// ---------- Songs ----------

/** One song. The button grabs the best copy right away; opening the card shows everyone who has it. */
@Composable
private fun SongCard(song: SongGroup, modifier: Modifier = Modifier) {
    var open by rememberSaveable(song.key) { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(250), label = "expand")
    // The button follows whichever copy is downloading, even after moving on to someone else's.
    val mine = Soulseek.downloads.filter { it.result.songKey == song.key }
    val source = (mine.firstOrNull { it.active } ?: mine.firstOrNull())?.result ?: song.best
    Column(modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().liquidGlass(RoundedCornerShape(22.dp))) {
        Row(Modifier.clickable { open = !open }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover("${song.artist} ${song.title}", "song", song.title, Modifier.size(58.dp).clip(RoundedCornerShape(14.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist.ifEmpty { song.best.album.ifEmpty { "Unknown artist" } }, fontSize = 13.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(source.format, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Accent, maxLines = 1)
                    Text(
                        "  ${song.sources.size} ${if (song.sources.size == 1) "source" else "sources"}",
                        fontSize = 12.sp, color = Subtle, maxLines = 1,
                    )
                    Icon(Icons.Rounded.ExpandMore, if (open) "Hide sources" else "Show sources", Modifier.size(18.dp).graphicsLayer { rotationZ = turn }, tint = Subtle)
                }
            }
            ListenControl(source)
            DownloadControl(source)
        }
        if (!open) DownloadNote(source) // when open, the source's own row shows it
        AnimatedVisibility(open) {
            Column(Modifier.padding(bottom = 6.dp)) {
                song.sources.take(25).forEach { SourceRow(it) }
            }
        }
    }
}

/** Who is sharing a copy, and how good and how quick that copy is. */
@Composable
private fun SourceRow(result: SearchResult) {
    val color = uploaderColor(result.user)
    Column(Modifier.padding(horizontal = 10.dp, vertical = 3.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.05f))) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(Brush.linearGradient(listOf(color, color.darken(0.55f)))),
                contentAlignment = Alignment.Center,
            ) { Text(result.uploader.take(1).uppercase(), fontSize = 15.sp, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(result.uploader, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(fileFacts(result), fontSize = 12.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Meter("Quality", result.qualityLevel, Accent)
                    Meter("Speed", result.speedLevel, Sky)
                    Text(
                        if (result.slotFree) "Ready" else "${result.queue} waiting",
                        fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                        color = if (result.slotFree) Accent else Amber,
                    )
                }
            }
            ListenControl(result)
            DownloadControl(result)
        }
        DownloadNote(result)
    }
}

private fun fileFacts(result: SearchResult) = buildString {
    append(result.format)
    append("  ${"%.1f".format(result.size / 1_048_576f)} MB")
    if (result.seconds > 0) append("  ${formatTime(result.seconds * 1000L)}")
}

private fun uploaderColor(user: String) = Color.hsv(user.hashCode().mod(360).toFloat(), 0.55f, 0.9f)

/** A row of five bars, growing like a signal-strength icon. */
@Composable
private fun Meter(label: String, level: Int, color: Color) {
    Row(
        Modifier.semantics { contentDescription = "$label $level out of 5" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, fontSize = 11.sp, color = Subtle)
        Canvas(Modifier.size(22.dp, 11.dp)) {
            val slot = size.width / 5
            val width = slot * 0.7f
            for (i in 0 until 5) {
                val height = size.height * (i + 1) / 5
                drawRoundRect(
                    if (i < level) color else Color.White.copy(alpha = 0.16f),
                    topLeft = Offset(slot * i, size.height - height),
                    size = Size(width, height),
                    cornerRadius = CornerRadius(width / 3),
                )
            }
        }
    }
}

// ---------- Albums ----------

@Composable
private fun AlbumCard(album: AlbumGroup, modifier: Modifier, onOpen: () -> Unit) {
    Column(modifier.bounceClick(onOpen).liquidGlass(RoundedCornerShape(22.dp)).padding(10.dp)) {
        Cover("${album.artist} ${album.title}", "album", album.title, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)))
        Spacer(Modifier.height(8.dp))
        Text(album.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(album.artist.ifEmpty { "Unknown artist" }, fontSize = 12.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text("${album.tracks.size} tracks", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Accent)
    }
}

@Composable
private fun AlbumHeader(album: AlbumGroup) {
    val first = album.tracks.first()
    Column(Modifier.padding(16.dp).fillMaxWidth().liquidGlass(RoundedCornerShape(26.dp)).padding(16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Cover("${album.artist} ${album.title}", "album", album.title, Modifier.size(128.dp).clip(RoundedCornerShape(18.dp)))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(album.title, fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text("by ${album.artist.ifEmpty { "Unknown artist" }}", fontSize = 14.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text("Shared by ${first.uploader}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = uploaderColor(first.user), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FactChip("${album.tracks.size}", "TRACKS")
            FactChip(first.format, "FORMAT")
            if (album.copies > 1) FactChip("${album.copies}", "COPIES")
        }
        Spacer(Modifier.height(12.dp))
        PillButton("Download all", Icons.Rounded.Download, Accent, Color.Black, Modifier.fillMaxWidth()) { Soulseek.download(album.tracks) }
    }
}

@Composable
private fun FactChip(value: String, label: String) {
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.09f)).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Spacer(Modifier.width(5.dp))
        Text(label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp, color = Subtle, maxLines = 1)
    }
}

@Composable
private fun TrackRow(result: SearchResult) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 3.dp).fillMaxWidth().liquidGlass(RoundedCornerShape(18.dp))) {
        Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(result.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(fileFacts(result), fontSize = 12.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            ListenControl(result)
            DownloadControl(result)
        }
        DownloadNote(result)
    }
}

// ---------- Listening and downloading ----------

/** Plays the song as it comes in, without saving it. While it gets ready a spinner shows; click that to give up. */
@Composable
private fun ListenControl(result: SearchResult) {
    val listening = Soulseek.listening?.takeIf { result.key in it.tried }
    val playing = listening != null && Player.current?.arriving === listening
    val waiting = listening != null && !playing && listening.active
    Box(
        Modifier.size(46.dp).clip(CircleShape).clickable {
            when {
                playing -> Player.toggle()
                waiting -> Soulseek.stopListening()
                else -> Soulseek.listen(result)
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        if (waiting) {
            CircularProgressIndicator(
                Modifier.size(30.dp).semantics { contentDescription = "Getting it ready to play. Click to stop." },
                color = Color.White, strokeWidth = 2.5.dp, trackColor = Color.White.copy(alpha = 0.1f),
            )
        } else {
            Box(Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.1f)))
            PlayPauseIcon(playing && Player.isPlaying, Modifier.size(24.dp))
        }
    }
}

@Composable
private fun DownloadControl(result: SearchResult) {
    val download = Soulseek.downloadOf(result)
    Box(
        Modifier.size(46.dp).clip(CircleShape).clickable {
            when (download?.stage) {
                null, Stage.Failed -> Soulseek.download(listOf(result))
                Stage.Done -> Unit
                else -> Soulseek.cancel(download)
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        when (download?.stage) {
            null -> {
                Box(Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.1f)))
                Icon(Icons.Rounded.Download, "Download", Modifier.size(22.dp))
            }
            Stage.Connecting, Stage.Queued -> CircularProgressIndicator(
                Modifier.size(30.dp).semantics { contentDescription = "Waiting. Click to cancel." },
                color = Amber, strokeWidth = 2.5.dp, trackColor = Color.White.copy(alpha = 0.1f),
            )
            Stage.Downloading -> {
                val fraction = if (download.total > 0) download.received.toFloat() / download.total else 0f
                CircularProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.size(38.dp).semantics { contentDescription = "Downloading. Click to cancel." },
                    color = Accent, strokeWidth = 3.dp, trackColor = Color.White.copy(alpha = 0.12f),
                )
                Text("${(fraction * 100).toInt()}", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Stage.Done -> Icon(Icons.Rounded.CheckCircle, "In your library", Modifier.size(30.dp), tint = Accent)
            Stage.Failed -> Icon(Icons.Rounded.Refresh, "Try again", Modifier.size(28.dp), tint = Amber)
        }
    }
}

@Composable
private fun DownloadNote(result: SearchResult) {
    val download = Soulseek.downloadOf(result) ?: Soulseek.listening?.takeIf { result.key in it.tried } ?: return
    val note = download.note ?: return
    Text(
        note,
        fontSize = 12.sp,
        color = if (download.stage == Stage.Failed) Amber else Subtle,
        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
    )
}

/** Opens the downloads panel. While songs are on their way it shows how many, and how far along they are together. */
@Composable
private fun DownloadsButton(onClick: () -> Unit) {
    val going = Soulseek.downloads.filter { it.active }
    val total = going.sumOf { it.total }
    val fraction = if (total > 0) going.sumOf { it.received }.toFloat() / total else 0f
    Row(
        Modifier.bounceClick(onClick).height(44.dp).liquidGlass(RoundedCornerShape(14.dp)).padding(horizontal = 14.dp)
            .semantics { contentDescription = if (going.isEmpty()) "Downloads" else "Downloads, ${going.size} on the way" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
            if (going.isNotEmpty()) {
                CircularProgressIndicator(
                    progress = { fraction }, modifier = Modifier.fillMaxSize(),
                    color = Accent, strokeWidth = 2.5.dp, trackColor = Color.White.copy(alpha = 0.14f),
                )
            }
            Icon(Icons.Rounded.Download, null, Modifier.size(if (going.isEmpty()) 22.dp else 15.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text("Downloads", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        if (going.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(
                "${going.size}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.Black,
                modifier = Modifier.clip(CircleShape).background(Accent).padding(horizontal = 7.dp, vertical = 1.dp),
            )
        }
    }
}

/**
 * Every song downloading or downloaded since Kiku opened, newest first: those on the way with how fast they're coming
 * and how long is left, then those already in the library, to play or find in their folder.
 */
@Composable
internal fun DownloadsDialog(onClose: () -> Unit) {
    val downloads = Soulseek.downloads.toList()
    val going = downloads.filter { it.stage != Stage.Done }
    val done = downloads.filter { it.stage == Stage.Done }
    val active = downloads.filter { it.active }
    val total = active.sumOf { it.total }
    val fraction = if (total > 0) active.sumOf { it.received }.toFloat() / total else 0f
    val shape = RoundedCornerShape(26.dp)
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.width(680.dp).heightIn(max = 720.dp).shadow(30.dp, shape).clip(shape)
                .background(Brush.verticalGradient(0f to Color(0xFF123A27), 0.5f to SheetBg))
                .border(1.dp, Color.White.copy(alpha = 0.1f), shape),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 22.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(58.dp).shadow(14.dp, RoundedCornerShape(15.dp)).clip(RoundedCornerShape(15.dp))
                        .background(Brush.linearGradient(listOf(Accent, Color(0xFF0E9F6E)))),
                    contentAlignment = Alignment.Center,
                ) {
                    if (active.isNotEmpty()) {
                        CircularProgressIndicator(
                            progress = { fraction }, modifier = Modifier.size(42.dp),
                            color = Color.Black, strokeWidth = 3.dp, trackColor = Color.Black.copy(alpha = 0.15f),
                        )
                    }
                    Icon(Icons.Rounded.Download, null, Modifier.size(if (active.isEmpty()) 30.dp else 20.dp), tint = Color.Black)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text("Downloads", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text(
                        listOfNotNull(
                            "${active.size} on the way, ${(fraction * 100).toInt()}% there".takeIf { active.isNotEmpty() },
                            "${songCount(done.size)} in your library".takeIf { done.isNotEmpty() },
                        ).joinToString("  ·  ").ifEmpty { "Nothing yet" },
                        fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f),
                    )
                }
                RoundButton(Icons.Rounded.Close, "Close", 36, onClick = onClose)
            }
            if (downloads.isEmpty()) {
                EmptyState("Songs you download show up here, with how far along each one is.", Icons.Rounded.Download)
            } else {
                val list = rememberLazyListState()
                Box(Modifier.weight(1f, fill = false)) {
                    LazyColumn(state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
                        if (going.isNotEmpty()) {
                            item(contentType = "label") { ShelfLabel("ON THE WAY") }
                            items(going, key = { System.identityHashCode(it) }, contentType = { "going" }) { DownloadCard(it) }
                        }
                        if (done.isNotEmpty()) {
                            item(contentType = "label") { ShelfLabel("IN YOUR LIBRARY") }
                            item(contentType = "done") {
                                Column(Modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(18.dp)).padding(vertical = 6.dp)) {
                                    done.forEachIndexed { i, download ->
                                        if (i > 0) HorizontalDivider(Modifier.padding(start = 70.dp, end = 12.dp), color = Color.White.copy(alpha = 0.06f))
                                        FinishedRow(download)
                                    }
                                }
                            }
                        }
                    }
                    Box(Modifier.matchParentSize()) { VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight()) }
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.07f))
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 12.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                val folder = Soulseek.downloadsFolder()
                Icon(Icons.Rounded.Folder, null, Modifier.size(18.dp), tint = Subtle)
                Spacer(Modifier.width(8.dp))
                Text("Saved to ${folder.path}", fontSize = 12.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                GlassPill("Open folder", Icons.Rounded.FolderOpen) {
                    folder.mkdirs()
                    runCatching { ProcessBuilder("explorer.exe", folder.path).start() }
                }
            }
        }
    }
}

@Composable
private fun ShelfLabel(text: String) {
    Text(
        text, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, color = Color.White.copy(alpha = 0.55f),
        modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 8.dp),
    )
}

/** The file's kind and quality, like FLAC 16/44, picked out in green when nothing was lost making it. */
@Composable
private fun FormatBadge(format: String) {
    if (format.isBlank()) return
    val lossless = format.uppercase().let { f -> listOf("FLAC", "WAV", "ALAC", "AIFF").any { f.startsWith(it) } }
    Box(Modifier.height(18.dp).liquidGlass(RoundedCornerShape(5.dp)).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        Text(format, fontSize = 10.sp, lineHeight = 10.sp, fontWeight = FontWeight.SemiBold, color = if (lossless) Accent else Color.White.copy(alpha = 0.8f), maxLines = 1)
    }
}

/** A song still coming: its progress, speed and time left, or what it's waiting for. */
@Composable
private fun DownloadCard(download: Download) {
    val result = download.result
    val fraction = if (download.total > 0) download.received.toFloat() / download.total else 0f
    Column(Modifier.padding(vertical = 4.dp).fillMaxWidth().liquidGlass(RoundedCornerShape(18.dp)).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cover("${result.artist} ${result.title}", "song", result.title, Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(result.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(result.artist.ifEmpty { "Unknown artist" }, fontSize = 12.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp))
                    FormatBadge(result.format)
                }
            }
            Spacer(Modifier.width(8.dp))
            DownloadControl(result)
        }
        if (download.stage == Stage.Downloading) {
            val speed = rememberSpeed(download)
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.padding(top = 12.dp).fillMaxWidth().height(5.dp).clip(CircleShape),
                color = Accent, trackColor = Color.White.copy(alpha = 0.1f), drawStopIndicator = {},
            )
            Row(Modifier.padding(top = 7.dp)) {
                Text(
                    "%.1f of %.1f MB".format(download.received / 1_048_576f, download.total / 1_048_576f),
                    fontSize = 12.sp, color = Color.White.copy(alpha = 0.75f), modifier = Modifier.weight(1f),
                )
                if (speed > 0) {
                    Text(
                        "${speedText(speed)}  ·  ${timeLeft((download.total - download.received) / speed)}",
                        fontSize = 12.sp, color = Color.White.copy(alpha = 0.75f),
                    )
                }
            }
        } else {
            val status = when (download.stage) {
                Stage.Connecting -> download.note ?: "Asking ${result.uploader}\u2026"
                Stage.Queued -> download.note?.let { "$it at ${result.uploader}" } ?: "Waiting for ${result.uploader} to send it"
                else -> download.note ?: "Couldn't download this one. Click to try again."
            }
            Text(
                status, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (download.stage == Stage.Failed) Amber else Color.White.copy(alpha = 0.75f),
                modifier = Modifier.padding(start = 70.dp, top = 6.dp),
            )
        }
    }
}

/** A downloaded song, now in the library: its own cover, a play button and where it is. */
@Composable
private fun FinishedRow(download: Download) {
    val result = download.result
    val saved = download.saved
    val song = saved?.let { file -> MusicLibrary.songs?.firstOrNull { it.path == file.path } }
    val art = rememberArt(song, 120)
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(if (hovered) Color.White.copy(alpha = 0.06f) else Color.Transparent)
            .hoverable(hover).padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val cover = Modifier.size(46.dp).clip(RoundedCornerShape(10.dp))
        if (art != null) ArtImage(art, cover) else Cover("${result.artist} ${result.title}", "song", result.title, cover)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(song?.title ?: result.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, Modifier.size(13.dp), tint = Accent)
                Spacer(Modifier.width(5.dp))
                Text(song?.artist ?: result.artist.ifEmpty { "Unknown artist" }, fontSize = 12.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp))
                FormatBadge(result.format)
            }
        }
        Spacer(Modifier.width(8.dp))
        if (song != null) {
            val playing = Player.current?.path == song.path
            RoundButton(if (playing && Player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Play or pause" else "Play ${song.title}", 34) {
                if (playing) Player.toggle() else Player.play(listOf(song), 0, from = "Downloads")
            }
            Spacer(Modifier.width(6.dp))
        }
        if (saved != null) {
            RoundButton(Icons.Rounded.FolderOpen, "Show in folder", 34, tint = Color.White.copy(alpha = 0.85f)) {
                runCatching { ProcessBuilder("explorer.exe", "/select,", saved.path).start() }
            }
        }
    }
}

/** How fast a download is coming in, in bytes a second, evened out over the last few seconds. 0 until it's known. */
@Composable
private fun rememberSpeed(download: Download): Long {
    val speed by produceState(0L, download) {
        var lastBytes = download.received
        var lastTime = System.nanoTime()
        var smooth = -1.0
        while (true) {
            delay(1_000)
            val now = System.nanoTime()
            val bytes = download.received
            val rate = (bytes - lastBytes).coerceAtLeast(0) * 1e9 / (now - lastTime)
            smooth = if (smooth < 0) rate else smooth * 0.6 + rate * 0.4
            value = smooth.toLong()
            lastBytes = bytes
            lastTime = now
        }
    }
    return speed
}

internal fun speedText(bytesPerSecond: Long) =
    if (bytesPerSecond >= 1_048_576) "%.1f MB/s".format(bytesPerSecond / 1_048_576f) else "${maxOf(1, bytesPerSecond / 1024)} KB/s"

internal fun timeLeft(seconds: Long) = when {
    seconds < 60 -> "${maxOf(1, seconds)} s left"
    seconds < 3_600 -> "${(seconds + 30) / 60} min left"
    else -> "over an hour left"
}

// ---------- Cover art ----------

// Search results are only files, so covers are looked up by name on iTunes' free search API.
private val covers = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>) = size > 120
}
private val noCover = ConcurrentHashMap.newKeySet<String>()
private val coverLookups = Semaphore(3) // it allows about 20 lookups a minute: only what's on screen, a few at a time
// The same song can be on screen twice at once (a result and its download): both wait for the one lookup.
private val lookingUp = ConcurrentHashMap<String, Deferred<ImageBitmap?>>()
private val lookupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private suspend fun loadCover(term: String, entity: String): ImageBitmap? {
    val key = "$entity:$term"
    if (term.isBlank() || key in noCover) return null
    synchronized(covers) { covers[key] }?.let { return it }
    val lookup = lookingUp.computeIfAbsent(key) { lookupScope.async { fetchCover(term, entity, key) } }
    return try {
        lookup.await()
    } finally {
        lookingUp.remove(key, lookup)
    }
}

private suspend fun fetchCover(term: String, entity: String, key: String): ImageBitmap? {
    synchronized(covers) { covers[key] }?.let { return it }
    return coverLookups.withPermit {
        withContext(Dispatchers.IO) {
            runCatching {
                val json = httpGet("https://itunes.apple.com/search?media=music&limit=1&entity=$entity&term=${URLEncoder.encode(term, "UTF-8")}")
                val art = JSONObject(json!!).getJSONArray("results").getJSONObject(0).getString("artworkUrl100").replace("100x100", "300x300")
                require(art.startsWith("https://"))
                ImageIO.read(URL(art))!!.toComposeImageBitmap()
            }.getOrNull()
        }
    }.also { if (it != null) synchronized(covers) { covers[key] = it } else noCover.add(key) } // a miss isn't retried: it would only burn the rate limit
}

/** The album's cover, or a tile in a colour of its own while there isn't one. */
@Composable
private fun Cover(term: String, entity: String, seed: String, modifier: Modifier) {
    val cover by produceState(synchronized(covers) { covers["$entity:$term"] }, term) { value = loadCover(term, entity) }
    Crossfade(cover, modifier, animationSpec = tween(350), label = "cover") { image ->
        if (image != null) {
            Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            PlaceholderTile(seed, if (entity == "album") Icons.Rounded.Album else Icons.Rounded.MusicNote)
        }
    }
}

@Composable
private fun PlaceholderTile(seed: String, icon: ImageVector) {
    val hue = seed.hashCode().mod(360).toFloat()
    Box(
        Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color.hsv(hue, 0.5f, 0.55f), Color.hsv((hue + 50f) % 360f, 0.6f, 0.2f)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.fillMaxSize(0.42f))
    }
}
