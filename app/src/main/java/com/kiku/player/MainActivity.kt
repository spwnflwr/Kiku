package com.kiku.player

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.Crossfade
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.rounded.Home
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.Code
import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.Player
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Rounded.Home),
    Library("Library", Icons.Rounded.LibraryMusic),
    Playlists("Playlists", Icons.AutoMirrored.Rounded.QueueMusic),
    Online("Online", Icons.Rounded.Public),
}

private val NavHeight = 70.dp // bar + gap
private val MiniPlayerHeight = 78.dp

class MainActivity : ComponentActivity() {
    private lateinit var controllerFuture: ListenableFuture<MediaController>
    private var player by mutableStateOf<Player?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(SystemBarStyle.dark(clear), SystemBarStyle.dark(clear))
        // fake server for tests, NEVER in release or passwords go to the wrong place
        if (BuildConfig.DEBUG) intent.getStringExtra("kiku_server")?.let(Soulseek::useServer)
        Soulseek.attach(this)
        UserLibrary.attach(this)
        Motion.attach(this)
        Spectrum.attach(applicationContext)
        GenreSorter.attach(this)
        DailyMusic.attach(this)
        History.attach(this)
        Tint.attach(this) // made early or snapshot errors. dont fucking move this
        controllerFuture = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        controllerFuture.addListener({ player = runCatching { controllerFuture.get() }.getOrNull() }, ContextCompat.getMainExecutor(this))
        setContent { MusicApp(player) }
    }

    override fun onDestroy() {
        MediaController.releaseFuture(controllerFuture)
        super.onDestroy()
    }
}

@Composable
fun MusicApp(player: Player?) {
    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, onPrimary = Color.Black, background = Bg, surface = Bg)) {
        Surface(color = Bg, contentColor = Color.White) {
            var splashDone by rememberSaveable { mutableStateOf(false) }
            Box(Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    splashDone,
                    enter = fadeIn(tween(700)) + scaleIn(tween(900, easing = FastOutSlowInEasing), initialScale = 0.94f),
                ) { MainScreen(player) }
                AnimatedVisibility(
                    !splashDone,
                    exit = fadeOut(tween(500)) + scaleOut(tween(600, easing = FastOutSlowInEasing), targetScale = 1.3f),
                ) { LogoSplash { splashDone = true } }
            }
        }
    }
}

@Composable
private fun MainScreen(player: Player?) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("kiku", Context.MODE_PRIVATE) }
    var accepted by remember { mutableStateOf(prefs.getBoolean("terms_accepted", false)) }
    if (!accepted) {
        TermsScreen {
            prefs.edit().putBoolean("terms_accepted", true).apply()
            accepted = true
        }
        return
    }
    var userName by remember { mutableStateOf(prefs.getString("name", null)) }
    val name = userName
    if (name == null) {
        NameScreen {
            prefs.edit().putString("name", it).apply()
            userName = it
        }
        return
    }

    val permissions = when {
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_AUDIO)
        Build.VERSION.SDK_INT >= 30 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
    fun isGranted() = permissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    var granted by remember { mutableStateOf(isGranted()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted = isGranted() }
    LifecycleResumeEffect(Unit) {
        granted = isGranted() // settings grant
        onPauseOrDispose {}
    }
    LaunchedEffect(Unit) {
        if (!granted && !asked) {
            asked = true
            launcher.launch(permissions)
        }
    }
    if (!granted) {
        PermissionScreen(name) {
            // denied twice → settings, android stops asking after that
            val canAsk = (context as? Activity)?.shouldShowRequestPermissionRationale(permissions.first()) == true || !asked
            if (canAsk) {
                asked = true
                launcher.launch(permissions)
            } else {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            }
        }
        return
    }

    var deletions by remember { mutableIntStateOf(0) }
    val songs by produceState<List<Song>?>(null, Soulseek.libraryVersion, deletions, UserLibrary.editsVersion, GenreSorter.version) {
        value = withContext(Dispatchers.IO) { loadSongs(context) }
    }
    val ui = player?.let { rememberPlayerUi(it) }
    val position = player?.let { rememberPosition(it) }
    val byId = remember(songs) { songs.orEmpty().associateBy { it.id.toString() } }
    val current = ui?.mediaId?.let { byId[it] ?: FreeMusic.songOf(it) }
    val art = rememberArt(current?.id, 1024)
    val artColor by animateColorAsState(art?.color ?: DefaultArtColor, tween(900), label = "artColor")
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    // tab taps
    val toTop = remember { mutableStateListOf(*Array(Tab.entries.size) { 0 }) }
    // open from home
    var openCollection by rememberSaveable { mutableStateOf<String?>(null) }
    var onlineSearch by rememberSaveable { mutableStateOf<String?>(null) }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var songToDelete by remember { mutableStateOf<Song?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    // undo
    var undo by remember { mutableStateOf<(() -> Unit)?>(null) }
    val lastNotice = remember { mutableStateOf("") } // fading
    notice?.let { lastNotice.value = it }
    LaunchedEffect(notice, undo) {
        if (notice != null) {
            delay(if (undo != null) 5_000 else 2_400) // longer w/ undo
            notice = null
            undo = null
        }
    }
    var awaitingConsent by remember { mutableStateOf<Song?>(null) }

    val scope = rememberCoroutineScope()
    val leaving = remember { mutableStateListOf<Long>() }
    fun leave(song: Song, then: () -> Unit) {
        leaving += song.id
        scope.launch {
            delay(300) // folding
            then()
            leaving -= song.id
        }
    }
    fun queuePosition(p: Player, song: Song) = (0 until p.mediaItemCount).firstOrNull { p.getMediaItemAt(it).mediaId == song.id.toString() }
    fun forget(song: Song) {
        player?.let { p -> queuePosition(p, song)?.let(p::removeMediaItem) }
        UserLibrary.forgetSong(song)
        deletions++
    }
    val systemConsent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            awaitingConsent?.let { song ->
                leave(song) { forget(song) }
                notice = "Deleted “${song.title}”"
            }
        }
        awaitingConsent = null
    }
    val actions = SongActions(
        play = { list, i -> if (list.getOrNull(i)?.id == current?.id) showNowPlaying = true else player?.playSongs(list, i) },
        shuffle = { list -> player?.playSongs(list, 0, shuffled = true) },
        delete = { songToDelete = it },
        // update notif quietly
        edited = { song -> player?.let { p -> queuePosition(p, song)?.let { p.replaceMediaItem(it, song.toMediaItem()) } } },
        notify = {
            notice = it
            undo = null
        },
        offerUndo = { text, takeBack ->
            notice = text
            undo = takeBack
        },
        leaving = leaving,
        leave = ::leave,
    )

    LaunchedEffect(ui?.isPlaying) { Spectrum.run(ui?.isPlaying == true) }
    LaunchedEffect(current?.id) { current?.let(History::played) }
    LaunchedEffect(current?.id) { Tint.follow(context, current) } // colours follow song
    // listen start
    val latestPlayer by rememberUpdatedState(player)
    DisposableEffect(Unit) {
        Soulseek.onListenReady = { song -> latestPlayer?.playSongs(listOf(song), 0) }
        onDispose { Soulseek.onListenReady = null }
    }
    // save lyrics even if nobody opens them
    LaunchedEffect(current) { current?.takeUnless { it.online?.live == true }?.let { fetchLyrics(it) } }
    LaunchedEffect(songs?.size, GenreSorter.arranged) {
        if (GenreSorter.arranged) songs?.let { GenreSorter.fillIn(it) }
    }
    // back handler first
    BackHandler(tab != Tab.Home) { tab = Tab.Home }
    // swipe tabs
    val pager = rememberPagerState(initialPage = tab.ordinal) { Tab.entries.size }
    LaunchedEffect(pager.settledPage) { tab = Tab.entries[pager.settledPage] }
    LaunchedEffect(tab) { if (pager.settledPage != tab.ordinal) pager.animateScrollToPage(tab.ordinal) }

    val glass = remember { HazeState() }
    val pages = rememberSaveableStateHolder()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomPadding by animateDpAsState(navBottom + NavHeight + if (current != null) MiniPlayerHeight else 0.dp, label = "pageBottom")
    Box(Modifier.fillMaxSize()) {
        // glow behind the glass or it reblurs every beat and the phone melts
        AppBackground()
        // under the glass
        Box(Modifier.fillMaxSize().glassSource(glass)) {
            // own list per tab, shared one drew over itself like a drunk
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { Tab.entries[it].name }) { index ->
                val page = Tab.entries[index]
                pages.SaveableStateProvider(page.name) {
                    CompositionLocalProvider(LocalToTop provides toTop[index]) {
                        when (page) {
                            Tab.Home -> HomeScreen(
                                songs, name, current?.id, ui?.isPlaying == true, bottomPadding, actions,
                                onToggle = { player?.togglePlay() },
                                onSettings = { showSettings = true },
                                onFindOnline = {
                                    onlineSearch = it
                                    tab = Tab.Online
                                },
                                onOpenCollection = {
                                    openCollection = it
                                    tab = Tab.Playlists
                                },
                            )
                            Tab.Library -> LibraryScreen(
                                songs, current?.id, bottomPadding, actions, onSettings = { showSettings = true },
                                onOpenArtist = {
                                    openCollection = "a:$it"
                                    tab = Tab.Playlists
                                },
                            )
                            Tab.Playlists -> PlaylistsScreen(songs, current?.id, bottomPadding, actions, openCollection) { openCollection = null }
                            Tab.Online -> FindMusicScreen(name, onlineSearch, current?.id, bottomPadding, actions.play) { onlineSearch = null }
                        }
                    }
                }
            }
            // status bar scrim
            Box(
                Modifier.fillMaxWidth().height(WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 14.dp)
                    .background(Brush.verticalGradient(0f to Bg.copy(alpha = 0.95f), 0.7f to Bg.copy(alpha = 0.85f), 1f to Color.Transparent)),
            )
            // no blur before 12, fade instead
            if (Build.VERSION.SDK_INT < 31) {
                val fade = 36.dp
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(bottomPadding + fade)
                        .background(Brush.verticalGradient(0f to Color.Transparent, (fade / (bottomPadding + fade)) to Bg)),
                )
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedVisibility(notice != null) {
                Row(
                    Modifier.padding(bottom = 4.dp).liquidGlass(RoundedCornerShape(16.dp), tint = Color(0xF21B1B20))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp), tint = Accent)
                    Spacer(Modifier.width(8.dp))
                    Text(lastNotice.value, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    undo?.let { takeBack ->
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Undo", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Accent,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                                takeBack()
                                undo = null
                                notice = null
                            }.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            AnimatedVisibility(current != null) {
                if (current != null && player != null && ui != null && position != null) {
                    val duration = ui.duration.takeIf { it > 0 } ?: current.durationMs
                    MiniPlayer(
                        current, art, ui.isPlaying,
                        progress = { if (duration > 0) position.value.toFloat() / duration else 0f },
                        onPrevious = player::seekToPrevious,
                        onToggle = player::togglePlay,
                        onNext = player::seekToNext,
                        onOpen = { showNowPlaying = true },
                    )
                }
            }
            BottomNav(Tab.entries[pager.targetPage], pager.currentPage + pager.currentPageOffsetFraction, glass) { picked ->
                if (picked == tab) toTop[picked.ordinal]++ else tab = picked
            }
        }
        // player grows out of mini, smooth af
        AnimatedVisibility(
            showNowPlaying && current != null,
            enter = slideInVertically(tween(420, easing = PageEasing)) { it / 3 } + fadeIn(tween(220)) +
                scaleIn(tween(420, easing = PageEasing), initialScale = 0.9f, transformOrigin = TransformOrigin(0.5f, 1f)),
            exit = slideOutVertically(tween(280, easing = FastOutLinearInEasing)) { it / 3 } + fadeOut(tween(220, delayMillis = 60)) +
                scaleOut(tween(280), targetScale = 0.9f, transformOrigin = TransformOrigin(0.5f, 1f)),
        ) {
            if (current != null && player != null && ui != null && position != null) {
                NowPlaying(current, art, artColor, ui, player, position, onClose = { showNowPlaying = false })
            }
        }
    }
    if (!GenreSorter.asked && (tab == Tab.Home || tab == Tab.Library) && !showNowPlaying && songs.orEmpty().size >= 2) GenrePrompt()
    songToDelete?.let { song ->
        DeleteSheet(
            song,
            onCancel = { songToDelete = null },
            onConfirm = {
                songToDelete = null
                try {
                    if (deleteSongFile(context, song)) {
                        leave(song) { forget(song) }
                        notice = "Deleted “${song.title}”"
                    } else {
                        notice = "Couldn't delete this song"
                    }
                } catch (e: SecurityException) {
                    // android 11+ wants its own delete prompt, ok boomer
                    if (Build.VERSION.SDK_INT >= 30) {
                        awaitingConsent = song
                        val request = MediaStore.createDeleteRequest(context.contentResolver, listOf(song.uri))
                        systemConsent.launch(IntentSenderRequest.Builder(request.intentSender).build())
                    } else {
                        notice = "Couldn't delete this song"
                    }
                }
            },
        )
    }
    if (showSettings) {
        SettingsSheet(
            name,
            onRename = {
                showSettings = false
                prefs.edit().remove("name").apply()
                userName = null
            },
            onAbout = {
                showSettings = false
                showAbout = true
            },
            onClose = { showSettings = false },
        )
    }
    if (showAbout) AboutDialog(onDismiss = { showAbout = false })
}

// animations off?
object Motion {
    private var animationsOff by mutableStateOf(false)
    // lighter effects for potato phones
    var lighter by mutableStateOf(false); private set
    val calm get() = animationsOff || lighter
    private var prefs: android.content.SharedPreferences? = null

    fun attach(context: Context) {
        // shortcut: read once on start, too lazy to watch it
        animationsOff = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        prefs = context.getSharedPreferences("kiku", Context.MODE_PRIVATE)
        val activity = context.getSystemService(android.app.ActivityManager::class.java)
        val memory = android.app.ActivityManager.MemoryInfo().also { activity?.getMemoryInfo(it) }
        val slow = activity?.isLowRamDevice == true || memory.totalMem in 1 until (4L shl 30) || Runtime.getRuntime().availableProcessors() <= 4
        lighter = prefs?.getBoolean("lighterEffects", slow) ?: slow
    }

    fun switchLighter(on: Boolean) {
        lighter = on
        prefs?.edit()?.putBoolean("lighterEffects", on)?.apply()
    }
}

// bg glow
@Composable
private fun AppBackground() {
    // colour wash
    Crossfade(Tint.colors, Modifier.fillMaxSize(), animationSpec = tween(900), label = "wash") { colors ->
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.horizontalGradient(colors.map { it.darken(0.55f) }))
            drawRect(Brush.verticalGradient(0f to Bg.copy(alpha = 0f), 0.5f to Bg))
        }
    }
    val color = Tint.colors.first()
    // own layer
    if (!Motion.calm) Canvas(Modifier.fillMaxSize().graphicsLayer()) {
        val beat = Spectrum.bass()
        if (beat > 0.02f) {
            val hub = Offset(size.width / 2, 0f)
            val radius = size.width * (0.8f + 0.5f * beat)
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.6f * beat), Color.Transparent), hub, radius), radius, hub)
        }
    }
}

// nav bar
@Composable
private fun BottomNav(tab: Tab, at: Float, glass: HazeState, onSelect: (Tab) -> Unit) {
    BoxWithConstraints(
        Modifier.padding(start = 8.dp, end = 8.dp, bottom = 6.dp).fillMaxWidth().height(64.dp)
            .liquidGlass(RoundedCornerShape(24.dp), glass),
    ) {
        val slot = maxWidth / Tab.entries.size
        Box(
            Modifier.offset { IntOffset((at * slot.toPx()).roundToInt(), 0) }.width(slot).fillMaxHeight()
                .padding(6.dp).clip(RoundedCornerShape(18.dp)).background(AccentBrush, alpha = 0.2f),
        )
        Row(Modifier.fillMaxSize().selectableGroup()) {
            Tab.entries.forEach { item ->
                val selected = item == tab
                val tint by animateColorAsState(if (selected) Accent else Color.White.copy(alpha = 0.72f), tween(220), label = "navTint")
                Column(
                    Modifier.weight(1f).fillMaxHeight()
                        .selectable(selected, interactionSource = null, indication = null, role = Role.Tab) { onSelect(item) },
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(item.icon, null, Modifier.size(24.dp), tint = tint)
                    Spacer(Modifier.height(2.dp))
                    Text(item.label, color = tint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(name: String, onRename: () -> Unit, onAbout: () -> Unit, onClose: () -> Unit) {
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { DailyMusic.turnOn() }
    var signingOut by remember { mutableStateOf(false) }
    var askingToShare by remember { mutableStateOf(false) }
    var readingTerms by remember { mutableStateOf(false) }
    var readingLicences by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetBg,
        contentColor = Color.White,
    ) {
        // same order as windows: you, music, appearance, online, about
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp).verticalScroll(rememberScrollState())) {
            Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 24.dp, bottom = 8.dp))
            SettingsHeader("General")
            MenuRow(Icons.Rounded.Person, "Your name: $name", onClick = onRename)
            BluetoothDelayRow()
            SettingsHeader("Music")
            ToggleRow(Icons.Rounded.WbSunny, "Music of the Day", "A song for today's weather and your country", DailyMusic.turnedOn) { on ->
                if (on) askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION) else DailyMusic.hide()
            }
            ToggleRow(Icons.Rounded.Category, "Arrange by genre", "Looks up genres your files don't name online", GenreSorter.arranged, GenreSorter::answer)
            SettingsHeader("Appearance")
            val own = Tint.ownHue
            ToggleRow(
                Icons.Rounded.Palette, "Colours from the music",
                if (own == null) "Each song's cover colours Kiku, and a song without one plays in a rainbow" else "Kiku stays in your own colour, whatever plays",
                own == null,
            ) { on -> Tint.choose(if (on) null else 0.75f) }
            if (own != null) HueRow(own)
            ToggleRow(
                Icons.Rounded.Speed, "Lighter effects",
                "Smoother on slower phones: no blur behind the glass and nothing moving on its own",
                Motion.lighter, Motion::switchLighter,
            )
            UsageRow()
            Soulseek.account?.let { account ->
                SettingsHeader("Online")
                val sending = Soulseek.sendingNow
                ToggleRow(
                    Icons.Rounded.IosShare, "Share my downloads",
                    when {
                        !Soulseek.sharing -> "Let others download the songs Kiku saved for you"
                        !Soulseek.shareRunning -> "Paused: Kiku only shares on Wi-Fi"
                        sending != null -> "Sending “$sending” to someone"
                        else -> "${Soulseek.sharedCount} ${if (Soulseek.sharedCount == 1) "song" else "songs"} shared. Wi-Fi only, while Kiku is running"
                    },
                    Soulseek.sharing,
                ) { on -> if (on) askingToShare = true else Soulseek.switchSharing(false) }
                MenuRow(Icons.AutoMirrored.Rounded.Logout, "Sign out of Online ($account)") { signingOut = true }
            }
            SettingsHeader("About")
            MenuRow(Icons.Rounded.Info, "About Kiku", onClick = onAbout)
            MenuRow(Icons.Rounded.Gavel, "Terms and privacy") { readingTerms = true }
            MenuRow(Icons.Rounded.Code, "Open-source licences") { readingLicences = true }
        }
    }
    if (askingToShare) {
        ShareSheet(onCancel = { askingToShare = false }) {
            askingToShare = false
            Soulseek.switchSharing(true)
        }
    }
    if (readingTerms) TermsSheet { readingTerms = false }
    if (readingLicences) {
        DocumentSheet(listOf("LICENSES.md", "licenses/Apache-2.0.txt", "licenses/LGPL-2.1.txt", "licenses/GPL-3.0.txt", "licenses/BSD-3-Clause-Skia.txt")) { readingLicences = false }
    }
    if (signingOut) {
        ConfirmDialog(
            "Sign out?",
            "If Kiku created this account, its password exists only on this phone, so signing out loses the account for good. You can always create a new one.",
            "Sign out", "Stay signed in",
            onCancel = { signingOut = false },
        ) {
            signingOut = false
            Soulseek.signOut()
        }
    }
}

// section title, same as windows' cards
@Composable
private fun SettingsHeader(title: String) = Text(
    title.uppercase(), fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold, color = Subtle,
    modifier = Modifier.padding(start = 24.dp, top = 18.dp, bottom = 2.dp),
)

// own colour, the rainbow slider from windows
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HueRow(hue: Float) {
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 4.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Rounded.Circle, null, tint = hueColor(hue))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text("Your colour", fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text("Slide along the rainbow", fontSize = 12.sp, lineHeight = 16.sp, color = Subtle)
            Slider(
                hue,
                onValueChange = { Tint.choose(it, save = false) }, // live while dragging
                onValueChangeFinished = { Tint.choose(Tint.ownHue) },
                colors = SliderDefaults.colors(thumbColor = hueColor(hue)),
                track = { Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Brush.horizontalGradient(List(7) { hueColor(it / 6f) }))) },
            )
        }
    }
}

// kiku's cpu share of the whole phone, like the meter in windows' settings
object Usage {
    private var lastCpu = 0L
    private var lastWall = 0L

    fun sample(): Float {
        val cpu = android.os.Process.getElapsedCpuTime() // ms, every thread
        val wall = android.os.SystemClock.elapsedRealtime()
        val share = if (lastWall == 0L || wall <= lastWall) 0f else ((cpu - lastCpu).toFloat() / (wall - lastWall) / Runtime.getRuntime().availableProcessors()).coerceIn(0f, 1f)
        lastCpu = cpu
        lastWall = wall
        return share
    }
}

@Composable
private fun UsageRow() {
    var usage by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(Unit) {
        Usage.sample() // first one just starts the count
        while (true) {
            delay(1_500)
            usage = Usage.sample()
        }
    }
    val share = usage ?: 0f
    val percent = share * 100
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Rounded.Memory, null)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    usage == null -> "Measuring what Kiku uses…"
                    percent < 1f -> "Kiku is using under 1% of the processor"
                    else -> "Kiku is using ${percent.roundToInt()}% of the processor"
                },
                fontSize = 16.sp, fontWeight = FontWeight.Medium,
            )
            Text("Of this whole phone. Lighter effects brings it down", fontSize = 12.sp, lineHeight = 16.sp, color = Subtle)
            Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth((share * 4).coerceIn(0.02f, 1f)).clip(CircleShape).background(if (percent < 10) Accent else DangerText))
            }
        }
    }
}

// bt delay, headphones lag behind
@Composable
private fun BluetoothDelayRow() {
    var delay by remember { mutableIntStateOf(Spectrum.bluetoothDelayMs) }
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Rounded.Bluetooth, null)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text("Bluetooth delay", fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(
                "Visuals wait $delay ms for Bluetooth headphones to catch up" + if (Spectrum.bluetooth) ". Connected now" else "",
                fontSize = 12.sp, lineHeight = 16.sp, color = Subtle,
            )
            Slider(
                delay.toFloat(),
                onValueChange = {
                    delay = (it / 10).roundToInt() * 10
                    Spectrum.bluetoothDelayMs = delay // live while dragging
                },
                valueRange = 0f..500f,
                onValueChangeFinished = Spectrum::saveDelay,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Accent),
            )
        }
    }
}

@Composable
private fun ToggleRow(icon: ImageVector, label: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(detail, fontSize = 12.sp, lineHeight = 16.sp, color = Subtle)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = Color.Black))
    }
}

// sharing warning
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareSheet(onCancel: () -> Unit, onAccept: () -> Unit) {
    ModalBottomSheet(onCancel, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = SheetBg, contentColor = Color.White) {
        Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 20.dp)) {
            Text("Share your downloads?", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Some people only send music to those who share back, so this can mean fewer refusals. It helps others find songs, but doesn't make your downloads faster.",
                color = Subtle, fontSize = 14.sp, lineHeight = 20.sp,
            )
            Spacer(Modifier.height(16.dp))
            ShareFact(Icons.Rounded.FolderOpen, "Only what Kiku downloaded", "Anyone on the network can see and download the songs in Music/Kiku. Nothing else on your phone is shared.")
            ShareFact(Icons.Rounded.Visibility, "People can see it's you", "They see your online name, your IP address and the names of those songs. An IP address can show roughly where you are.")
            ShareFact(Icons.Rounded.LockOpen, "It isn't encrypted", "This network has no encryption, so your internet provider can see what you send. Only a VPN hides that.")
            ShareFact(Icons.Rounded.Gavel, "What you share is on you", "Only share music you have the right to. Sharing copyrighted music without permission is against the law in many countries, and people have been sued for it.")
            ShareFact(Icons.Rounded.Wifi, "Wi-Fi only", "One upload at a time, only while Kiku is running. Turn it off in Settings whenever you like.")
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

// first run
@Composable
private fun TermsScreen(onAccept: () -> Unit) {
    var useLocation by rememberSaveable { mutableStateOf(DailyMusic.turnedOn) }
    var reading by rememberSaveable { mutableStateOf(false) }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        DailyMusic.turnOn()
        onAccept()
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 28.dp, bottom = 12.dp)) {
            LogoMark(Modifier.width(52.dp))
            Spacer(Modifier.height(20.dp))
            Text("Before you start", fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
            Spacer(Modifier.height(8.dp))
            Text(
                "Kiku is a free, open-source personal project made by one person. There's no company behind it, and it comes with no warranty.",
                color = Subtle, fontSize = 15.sp, lineHeight = 21.sp,
            )
            Spacer(Modifier.height(18.dp))
            Column(Modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(22.dp)).padding(16.dp)) {
                ShareFact(Icons.Rounded.Gavel, "You're responsible for your use of it", "Use it at your own risk. Only download or share music you have the right to. The laws where you live apply.")
                ShareFact(Icons.Rounded.Public, "Shared music comes from strangers", "Kiku doesn't host or check what people share. Other people can see your IP address, and nothing on that network is encrypted.")
                ShareFact(Icons.Rounded.Info, "No check catches everything", "Kiku refuses files that aren't real audio, but that isn't a virus scan and it can't promise a file is safe.")
                ShareFact(Icons.Rounded.IosShare, "Sharing stays off", "Nothing on your phone is shared unless you turn it on in Settings, and Kiku explains what that means first.")
            }
            Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(22.dp))) {
                ToggleRow(
                    Icons.Rounded.WbSunny, "Use my location",
                    "For Music of the Day: a song for today's weather. Your location is rounded to about 10 km and never saved. Change it any time in Settings.",
                    useLocation,
                ) { useLocation = it }
            }
            TextButton({ reading = true }, Modifier.padding(top = 6.dp)) { Text("Read the full terms and privacy notice") }
        }
        PillButton("Agree and continue", Icons.AutoMirrored.Rounded.ArrowForward, Accent, Color.Black, Modifier.padding(top = 8.dp, bottom = 16.dp).fillMaxWidth()) {
            when {
                useLocation && !DailyMusic.turnedOn -> askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                else -> {
                    if (!useLocation && DailyMusic.turnedOn) DailyMusic.hide()
                    onAccept()
                }
            }
        }
    }
    if (reading) TermsSheet { reading = false }
}

// same docs as repo
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TermsSheet(onClose: () -> Unit) = DocumentSheet(listOf("TERMS.md", "PRIVACY.md"), onClose)

// docs viewer
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocumentSheet(names: List<String>, onClose: () -> Unit) {
    val context = LocalContext.current
    val lines = remember(names) {
        names.flatMap { name ->
            val text = context.assets.open(name).bufferedReader().use { it.readText() }
            if (!name.endsWith(".txt")) return@flatMap text.lines()
            val paragraphs = text.trim().split(Regex("\\n\\s*\\n")).map { block -> block.lines().joinToString(" ") { it.trim() } }
            listOf("# " + paragraphs.first()) + paragraphs.drop(1).flatMap { listOf(it, "") }
        }
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = SheetBg, contentColor = Color.White) {
        LazyColumn(Modifier.navigationBarsPadding().padding(horizontal = 24.dp)) {
            items(lines) { line ->
                when {
                    line.startsWith("# ") -> Text(line.drop(2), fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
                    line.startsWith("## ") -> Text(line.drop(3), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
                    line.startsWith("- ") -> Text("•  " + line.drop(2), color = Subtle, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(bottom = 6.dp))
                    line.isNotBlank() -> Text(line, color = Subtle, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(bottom = 8.dp))
                }
            }
        }
    }
}

// name, stays on the phone
@Composable
private fun NameScreen(onDone: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val ready = name.isNotBlank()
    val submit = { if (ready) onDone(name.trim()) }
    Column(
        Modifier.fillMaxSize().imePadding().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LogoMark(Modifier.width(76.dp))
        Spacer(Modifier.height(40.dp))
        Text("Welcome to ${stringResource(R.string.app_name)}", fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text("What's your name?", color = Subtle, fontSize = 16.sp)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            name, { name = it.take(30) },
            placeholder = { Text("Your name") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(16.dp))
        PillButton(
            "Continue", Icons.AutoMirrored.Rounded.ArrowForward,
            if (ready) Accent else Color.White.copy(alpha = 0.1f),
            if (ready) Color.Black else Color.White,
            Modifier.fillMaxWidth(),
        ) { submit() }
    }
}

@Composable
private fun PermissionScreen(name: String, onAllow: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LogoMark(Modifier.width(76.dp))
        Spacer(Modifier.height(40.dp))
        Text("Nice to meet you, $name", fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(
            "Allow access to the audio files on this device to build your library. " +
                "Only a song's title, artist, album and length are sent online, to look up its lyrics.",
            color = Subtle, fontSize = 15.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))
        PillButton("Allow access", Icons.Rounded.LibraryMusic, Accent, Color.Black, Modifier.fillMaxWidth(), onAllow)
    }
}

// delete sheet
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeleteSheet(song: Song, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val art = rememberArt(song.id, 320)
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun slideAwayThen(next: () -> Unit) {
        scope.launch { sheet.hide() }.invokeOnCompletion { next() }
    }
    ModalBottomSheet(onCancel, sheetState = sheet, containerColor = SheetBg, contentColor = Color.White, dragHandle = null) {
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf((art?.color ?: DefaultArtColor).copy(alpha = 0.28f), Color.Transparent)))
                .navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BottomSheetDefaults.DragHandle() // wash to the edge
            ArtImage(art, Modifier.size(104.dp).shadow(18.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)))
            Spacer(Modifier.height(16.dp))
            Text("Delete this song?", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "“${song.title}” will be permanently deleted from this device. It can't be restored.",
                color = Subtle, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassPill("Keep it", Icons.Rounded.Close, Modifier.weight(1f)) { slideAwayThen(onCancel) }
                PillButton("Delete", Icons.Rounded.Delete, Danger, Color.White, Modifier.weight(1f)) { slideAwayThen(onConfirm) }
            }
        }
    }
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1B1B20),
        icon = { LogoMark(Modifier.width(56.dp)) },
        title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) },
        text = {
            Text(
                "Made by ${stringResource(R.string.creator)}\n\n" +
                    "A personal project: free, open source under the MIT License, and offered as is, with no warranty.\n\n" +
                    "Lyrics come from LRCLIB and are saved in Documents/Kiku/Lyrics. Downloaded music is saved in Music/Kiku.\n\n" +
                    "Free songs from Audius and, through Openverse, Jamendo, ccMixter, Wikimedia Commons and Freesound. " +
                    "Radio stations listed by radio-browser.info.\n\n" +
                    "Weather data by Open-Meteo.com. Charts and genres from Apple's iTunes.",
                textAlign = TextAlign.Center,
            )
        },
        confirmButton = { TextButton(onDismiss) { Text("Close") } },
    )
}
