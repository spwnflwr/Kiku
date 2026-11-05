package com.kiku.player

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
import android.widget.Toast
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class Tab(val label: String, val icon: ImageVector) {
    Library("Library", Icons.Rounded.LibraryMusic),
    Playlists("Playlists", Icons.AutoMirrored.Rounded.QueueMusic),
    Online("Online", Icons.Rounded.Public),
}

private val NavHeight = 70.dp // the bar and the gap below it
private val MiniPlayerHeight = 78.dp

class MainActivity : ComponentActivity() {
    private lateinit var controllerFuture: ListenableFuture<MediaController>
    private var player by mutableStateOf<Player?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(SystemBarStyle.dark(clear), SystemBarStyle.dark(clear))
        Soulseek.attach(this)
        UserLibrary.attach(this)
        GenreSorter.attach(this)
        DailyMusic.attach(this)
        // Lets a local test server stand in for the real network. Never in release builds: it would redirect passwords.
        if (BuildConfig.DEBUG) intent.getStringExtra("kiku_server")?.let(Soulseek::useServer)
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
        granted = isGranted() // picks up a grant made in system Settings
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
            // After a second refusal Android stops showing the dialog, so send them to Settings instead.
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
    val current = ui?.mediaId?.let { byId[it] }
    val art = rememberArt(current?.id, 1024)
    val artColor by animateColorAsState(art?.color ?: DefaultArtColor, tween(900), label = "artColor")
    var tab by rememberSaveable { mutableStateOf(Tab.Library) }
    var onlineSearch by rememberSaveable { mutableStateOf<String?>(null) }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var songToDelete by remember { mutableStateOf<Song?>(null) }
    var awaitingConsent by remember { mutableStateOf<Song?>(null) }

    fun queuePosition(p: Player, song: Song) = (0 until p.mediaItemCount).firstOrNull { p.getMediaItemAt(it).mediaId == song.id.toString() }
    fun forget(song: Song) {
        player?.let { p -> queuePosition(p, song)?.let(p::removeMediaItem) }
        UserLibrary.forgetSong(song)
        deletions++
    }
    val systemConsent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) awaitingConsent?.let { forget(it) }
        awaitingConsent = null
    }
    val actions = SongActions(
        play = { list, i -> if (list.getOrNull(i)?.id == current?.id) showNowPlaying = true else player?.playSongs(list, i) },
        shuffle = { list -> player?.playSongs(list, 0, shuffled = true) },
        delete = { songToDelete = it },
        // Updates the notification and lock screen too, without interrupting the music.
        edited = { song -> player?.let { p -> queuePosition(p, song)?.let { p.replaceMediaItem(it, song.toMediaItem()) } } },
    )

    LaunchedEffect(ui?.isPlaying) { Spectrum.run(ui?.isPlaying == true) }
    LaunchedEffect(current) { current?.let { fetchLyrics(it) } } // so they're saved even if the lyrics view never opens
    LaunchedEffect(songs?.size, GenreSorter.arranged) {
        if (GenreSorter.arranged) songs?.let { GenreSorter.fillIn(it) }
    }
    // Before the pages below, so anything open inside a page gets the back button first.
    BackHandler(tab != Tab.Library) { tab = Tab.Library }

    val glass = remember { HazeState() }
    val pages = rememberSaveableStateHolder()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomPadding by animateDpAsState(navBottom + NavHeight + if (current != null) MiniPlayerHeight else 0.dp, label = "pageBottom")
    Box(Modifier.fillMaxSize()) {
        // Everything in here shows through the glass at the bottom.
        Box(Modifier.fillMaxSize().haze(glass)) {
            AppBackground(artColor)
            // Each tab is its own page with its own list. Sharing one list let rows recycled from one tab draw over the other.
            AnimatedContent(tab, transitionSpec = { pageTransition(forward = targetState > initialState) }, label = "tab") { page ->
                pages.SaveableStateProvider(page.name) {
                    when (page) {
                        Tab.Library -> LibraryScreen(
                            songs, name, current?.id, bottomPadding, actions,
                            onSettings = { showSettings = true },
                            onFindOnline = {
                                onlineSearch = it
                                tab = Tab.Online
                            },
                        )
                        Tab.Playlists -> PlaylistsScreen(songs, current?.id, bottomPadding, actions)
                        Tab.Online -> FindMusicScreen(name, onlineSearch, bottomPadding) { onlineSearch = null }
                    }
                }
            }
            // Keeps the clock and status icons readable when a list scrolls under them.
            Box(
                Modifier.fillMaxWidth().height(WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 14.dp)
                    .background(Brush.verticalGradient(0f to Bg.copy(alpha = 0.95f), 0.7f to Bg.copy(alpha = 0.85f), 1f to Color.Transparent)),
            )
            // Nothing can blur before Android 12, so words would read straight through the glass. They fade out behind it instead.
            if (Build.VERSION.SDK_INT < 31) {
                val fade = 36.dp
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(bottomPadding + fade)
                        .background(Brush.verticalGradient(0f to Color.Transparent, (fade / (bottomPadding + fade)) to Bg)),
                )
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) {
            AnimatedVisibility(current != null) {
                if (current != null && player != null && ui != null && position != null) {
                    val duration = ui.duration.takeIf { it > 0 } ?: current.durationMs
                    MiniPlayer(
                        current, art, artColor, ui.isPlaying, glass,
                        progress = { if (duration > 0) position.value.toFloat() / duration else 0f },
                        onToggle = player::togglePlay,
                        onNext = player::seekToNext,
                        onOpen = { showNowPlaying = true },
                    )
                }
            }
            BottomNav(tab, glass) { tab = it }
        }
        AnimatedVisibility(
            showNowPlaying && current != null,
            enter = slideInVertically(tween(550, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f))) { it },
            exit = slideOutVertically(tween(350, easing = FastOutLinearInEasing)) { it },
        ) {
            if (current != null && player != null && ui != null && position != null) {
                NowPlaying(current, art, artColor, ui, player, position, onClose = { showNowPlaying = false })
            }
        }
    }
    if (!GenreSorter.asked && tab == Tab.Library && !showNowPlaying && songs.orEmpty().size >= 2) GenrePrompt()
    songToDelete?.let { song ->
        DeleteDialog(
            song,
            onCancel = { songToDelete = null },
            onConfirm = {
                songToDelete = null
                try {
                    if (deleteSongFile(context, song)) {
                        forget(song)
                    } else {
                        Toast.makeText(context, "Couldn't delete this song", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: SecurityException) {
                    // Android 11+ only lets an app silently delete files it created. For the rest, it shows its own prompt.
                    if (Build.VERSION.SDK_INT >= 30) {
                        awaitingConsent = song
                        val request = MediaStore.createDeleteRequest(context.contentResolver, listOf(song.uri))
                        systemConsent.launch(IntentSenderRequest.Builder(request.intentSender).build())
                    } else {
                        Toast.makeText(context, "Couldn't delete this song", Toast.LENGTH_SHORT).show()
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

/** The colour of what's playing washes down from the top, and swells with the bass. */
@Composable
private fun AppBackground(color: Color) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to color.darken(0.35f), 0.5f to Bg)))
    Canvas(Modifier.fillMaxSize()) {
        val beat = Spectrum.bass()
        if (beat > 0.02f) {
            val hub = Offset(size.width / 2, 0f)
            val radius = size.width * (0.8f + 0.5f * beat)
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.6f * beat), Color.Transparent), hub, radius), radius, hub)
        }
    }
}

/** The floating glass bar for moving between pages. A soft pill glides to whichever one is open. */
@Composable
private fun BottomNav(tab: Tab, glass: HazeState, onSelect: (Tab) -> Unit) {
    val at by animateFloatAsState(tab.ordinal.toFloat(), spring(dampingRatio = 0.72f, stiffness = 420f), label = "navPill")
    BoxWithConstraints(
        Modifier.padding(start = 8.dp, end = 8.dp, bottom = 6.dp).fillMaxWidth().height(64.dp)
            .liquidGlass(RoundedCornerShape(24.dp), glass),
    ) {
        val slot = maxWidth / Tab.entries.size
        Box(
            Modifier.offset { IntOffset((at * slot.toPx()).roundToInt(), 0) }.width(slot).fillMaxHeight()
                .padding(6.dp).clip(RoundedCornerShape(18.dp)).background(Accent.copy(alpha = 0.16f)),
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
    ModalBottomSheet(
        onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetBg,
        contentColor = Color.White,
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp).verticalScroll(rememberScrollState())) {
            Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 24.dp, bottom = 8.dp))
            MenuRow(Icons.Rounded.Person, "Your name: $name", onClick = onRename)
            ToggleRow(Icons.Rounded.WbSunny, "Music of the Day", "A song for today's weather and your country", DailyMusic.turnedOn) { on ->
                if (on) askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION) else DailyMusic.hide()
            }
            ToggleRow(Icons.Rounded.Category, "Arrange by genre", "Looks up genres your files don't name online", GenreSorter.arranged, GenreSorter::answer)
            Soulseek.account?.let { account ->
                MenuRow(Icons.AutoMirrored.Rounded.Logout, "Sign out of Online ($account)") { signingOut = true }
            }
            MenuRow(Icons.Rounded.Info, "About Kiku", onClick = onAbout)
        }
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

/** First launch only (the name stays on this device). */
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

@Composable
private fun DeleteDialog(song: Song, onCancel: () -> Unit, onConfirm: () -> Unit) {
    ConfirmDialog(
        "Delete this song?",
        "“${song.title}” will be permanently deleted from this device. It can't be restored.",
        "Delete", "Keep it", onCancel, onConfirm,
    )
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
                    "Free and open source under the MIT License.\n\n" +
                    "Lyrics come from LRCLIB and are saved in Documents/Kiku/Lyrics. Downloaded music is saved in Music/Kiku.\n\n" +
                    "Weather data by Open-Meteo.com. Charts and genres from Apple's iTunes.",
                textAlign = TextAlign.Center,
            )
        },
        confirmButton = { TextButton(onDismiss) { Text("Close") } },
    )
}
