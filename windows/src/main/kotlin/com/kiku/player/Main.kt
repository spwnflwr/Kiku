package com.kiku.player

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import org.jetbrains.skiko.GraphicsApi
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.res.useResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import java.awt.Dimension
import java.awt.TrayIcon
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.FileSystems
import java.nio.file.StandardOpenOption
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

fun main() {
    // ffmpeg dlls go here not ur home folder
    System.setProperty("org.bytedeco.javacpp.cachedir", File(System.getenv("LOCALAPPDATA") ?: Folders.data.path, "Kiku/native").path)
    if (!OneKiku.claim()) return // already running, wake that one up instead
    // error log, so we know what the fuck happened
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        runCatching {
            val log = File(Folders.data, "errors.txt")
            if (log.length() < 1 shl 20) log.appendText("Kiku ${System.getProperty("jpackage.app-version").orEmpty()} at ${java.time.LocalDateTime.now()}, ${thread.name}:\n${error.stackTraceToString()}\n")
        }
    }
    chooseDrawing()
    watchForFreezes()
    makeScreenState()
    // locked file != no playlists. dont nuke everyones pics bc a backup tool is holding the file
    if (Store.readable) Covers.prune(Store.playlists.mapTo(HashSet()) { it.cover })
    Soulseek.attach() // sharing on = sign in now
    application {
        val state = rememberWindowState(size = DpSize(1280.dp, 820.dp), position = WindowPosition(Alignment.Center))
        val icon = remember { BitmapPainter(useResource("kiku.png", ::loadImageBitmap)) }
        var shown by remember { mutableStateOf(true) }
        var raise by remember { mutableIntStateOf(0) }
        fun open() {
            shown = true
            raise++
        }
        LaunchedEffect(Unit) { OneKiku.onAnotherLaunch(::open, ::exitApplication) }
        val tray = rememberKikuTrayIcon(::open)
        fun tellAboutTray() {
            if (tray == null || Store.toldAboutTray) return
            val where = if (TaskbarUi.enabled) "Its player is in the taskbar, and its icon by the clock" else "It's in the tray by the clock. Its icon there"
            tray.displayMessage("Kiku is still playing", "$where has the controls and Quit.", TrayIcon.MessageType.INFO)
            Store.toldAboutTray = true
            Store.save()
        }
        fun toTaskbar() {
            TaskbarUi.switch(true)
            if (tray == null) return // no tray = window is the only way back
            shown = false
            tellAboutTray()
        }
        SideEffect { AppUi.toTaskbar = ::toTaskbar }
        LaunchedEffect(Player.isPlaying) { Spectrum.run(Player.isPlaying) } // lives here so the taskbar thing keeps moving when hidden
        LaunchedEffect(Player.current?.path) { Tint.follow(Player.current) } // same
        LaunchedEffect(Player.current?.path) { SongMeaning.follow(Player.current) } // what the song's about, for the taskbar sparks
        TrayPanelWindow(onOpen = ::open, onQuit = ::exitApplication)
        TaskbarPlayerWindow()
        Window(
            onCloseRequest = {
                when {
                    tray == null || !Store.closeToTray -> exitApplication() // close = quit
                    else -> {
                        shown = false // music keeps going
                        tellAboutTray()
                    }
                }
            },
            visible = shown,
            state = state,
            title = "Kiku",
            icon = icon,
            onKeyEvent = ::shortcut,
        ) {
            LaunchedEffect(Unit) {
                window.minimumSize = Dimension(1000, 660)
                darkTitleBar(window.windowHandle)
                AppUi.windowHandle = window.windowHandle
                AppUi.drawing = {
                    when (window.renderApi) {
                        GraphicsApi.DIRECT3D -> "Direct3D"
                        GraphicsApi.OPENGL -> "OpenGL"
                        GraphicsApi.SOFTWARE_FAST, GraphicsApi.SOFTWARE_COMPAT -> "Software"
                        else -> null
                    }
                }
            }
            // pops in when it comes back from the tray, the taskbar player or minimised
            val entrance = remember { Animatable(1f) }
            suspend fun popIn() {
                entrance.snapTo(0f)
                entrance.animateTo(1f, tween(450, easing = PageEasing))
            }
            LaunchedEffect(raise) {
                if (raise == 0) return@LaunchedEffect
                state.isMinimized = false
                window.toFront()
                window.requestFocus()
                popIn()
            }
            var wasMinimized by remember { mutableStateOf(false) }
            LaunchedEffect(state.isMinimized) {
                if (wasMinimized && !state.isMinimized) popIn()
                wasMinimized = state.isMinimized
            }
            Box(Modifier.fillMaxSize().background(Bg)) { // bg under it or the fade flashes white
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        alpha = entrance.value
                        val grow = 0.97f + 0.03f * entrance.value
                        scaleX = grow
                        scaleY = grow
                    },
                ) { KikuApp() }
            }
        }
    }
}

// make ALL screen state up front or "snapshot error" hell. dont fucking move this
internal fun makeScreenState() {
    Spectrum.reset()
    Motion.calm
    History.recent
    Player.current
    Eq.levels
    Tint.colors
    AppUi.page
    TaskbarUi.look
    TrayUi.panelAt
    MusicLibrary.songs
    UserLibrary.playlists
    GenreFinder.allowed
    FreeMusic.songs
    MusicVideos.byPath
    SongMeaning.read
}

// opengl default. d3d crashed on resize like a bitch
private fun chooseDrawing() {
    runCatching {
        val home = System.getProperty("jpackage.app-path")?.let { File(it).parentFile } ?: return@runCatching
        val crashes = home.listFiles { f -> f.name.startsWith("hs_err_pid") && f.name.endsWith(".log") }.orEmpty()
            .filter { it.lastModified() > Store.drawingCheckedAt }.map { it.readText() }.filter { "skiko" in it }
        // flip away from whatever crashed
        crashes.lastOrNull()?.let { report -> Store.direct3d = "Direct3D" !in report }
        home.listFiles { f -> f.name.startsWith("hs_err_pid") }?.forEach { it.delete() } // read them, delete them, they pile up
        Store.drawingCheckedAt = System.currentTimeMillis()
        Store.save()
    }
    if (System.getProperty("skiko.renderApi") != null) return // user picked
    if (Store.direct3d) System.setProperty("skiko.directx.gpu.priority", "integrated") else System.setProperty("skiko.renderApi", "OPENGL")
}

// one kiku at a time, two players is chaos
object OneKiku {
    private val request get() = File(Folders.data, "open-request")
    // installer wants us gone, bye
    private val quitRequest get() = File(Folders.data, "quit-request")

    // true = first instance
    fun claim(): Boolean {
        val lock = runCatching {
            FileChannel.open(File(Folders.data, "kiku.lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).tryLock()
        }.getOrNull()
        if (lock != null) {
            // keep this alive, proguard nuked it once and the lock died. DONT remove lol
            Runtime.getRuntime().addShutdownHook(Thread { runCatching { lock.release() } })
            quitRequest.delete() // leftover junk from an old installer
            return true
        }
        runCatching { Native.load("user32", User32Extra::class.java).AllowSetForegroundWindow(-1) } // allow foreground
        runCatching { request.writeText(System.nanoTime().toString()) }
        return false
    }

    // listen for open/quit requests
    fun onAnotherLaunch(open: () -> Unit, quit: () -> Unit) {
        val watcher = runCatching { FileSystems.getDefault().newWatchService().also { Folders.data.toPath().register(it, ENTRY_CREATE, ENTRY_MODIFY) } }.getOrNull()
            ?: return
        thread(isDaemon = true, name = "Kiku launches") {
            while (true) {
                val key = watcher.take()
                val names = key.pollEvents().map { it.context()?.toString() }
                if (request.name in names) open()
                if (quitRequest.name in names) {
                    quitRequest.delete()
                    SwingUtilities.invokeLater(quit)
                }
                key.reset()
            }
        }
    }
}

internal interface User32Extra : StdCallLibrary {
    @Suppress("FunctionName")
    fun AllowSetForegroundWindow(processId: Int): Boolean

    @Suppress("FunctionName")
    fun SystemParametersInfoW(action: Int, param: Int, value: IntByReference, winIni: Int): Boolean
}

// windows animations off? + freeze.txt when the ui hangs 2s, read that first when shit freezes
private fun watchForFreezes() = thread(isDaemon = true, name = "Kiku freeze watch") {
    while (true) {
        val answered = java.util.concurrent.atomic.AtomicBoolean(false)
        val asked = System.currentTimeMillis()
        SwingUtilities.invokeLater { answered.set(true) }
        Thread.sleep(2_000)
        if (answered.get()) continue
        val threads = Thread.getAllStackTraces().entries.sortedBy { it.key.name != "AWT-EventQueue-0" } // stuck one first
        val report = "Kiku ${System.getProperty("jpackage.app-version") ?: ""} stopped answering at ${java.time.LocalDateTime.now()}\n\n" +
            threads.joinToString("\n\n") { (thread, stack) -> "${thread.name} (${thread.state})\n" + stack.joinToString("\n") { "    at $it" } }
        runCatching { File(Folders.data, "freeze.txt").writeText(report) }
        while (!answered.get()) Thread.sleep(200) // one per freeze
        runCatching { File(Folders.data, "freeze.txt").appendText("\n\nIt answered again after ${(System.currentTimeMillis() - asked) / 1000.0} seconds.\n") }
    }
}

object Motion {
    // shortcut: read once on start, too lazy to watch WM_SETTINGCHANGE
    private val animationsOff: Boolean by lazy {
        runCatching {
            val on = IntByReference(1)
            Native.load("user32", User32Extra::class.java).SystemParametersInfoW(0x1042, 0, on, 0) && on.value == 0 // SPI_GETCLIENTAREAANIMATION
        }.getOrDefault(false)
    }

    // current effects
    var effects by mutableStateOf(Store.effects ?: Machine.read().suits().effects.let { if (animationsOff) it.copy(moving = false) else it }); private set

    // no motion
    val calm get() = !effects.moving

    fun choose(next: Effects) {
        effects = next
        Store.effects = next
        Store.save()
    }

    // preview only
    fun preview(next: Effects) {
        effects = next
    }
}

// keyboard shortcuts. space on typed not keydown or text boxes eat it
internal fun shortcut(event: KeyEvent): Boolean {
    if (event.awtEventOrNull?.id == java.awt.event.KeyEvent.KEY_TYPED) {
        if (event.utf16CodePoint != ' '.code) return false
        Player.toggle()
        return true
    }
    if (event.type != KeyEventType.KeyDown) return false
    when {
        event.isCtrlPressed && event.key == Key.DirectionRight -> Player.next()
        event.isCtrlPressed && event.key == Key.DirectionLeft -> Player.previous()
        event.isAltPressed && event.key == Key.DirectionLeft -> AppUi.back()
        event.key == Key.Escape && AppUi.showSettings -> AppUi.showSettings = false
        event.key == Key.Escape && AppUi.showPlayer -> AppUi.showPlayer = false
        else -> return false
    }
    return true
}

internal interface Dwm : StdCallLibrary {
    @Suppress("FunctionName")
    fun DwmSetWindowAttribute(window: WinDef.HWND, attribute: Int, value: Pointer, size: Int): Int
}

// dark title bar, white strip was ugly as fuck
private fun darkTitleBar(handle: Long) = runCatching {
    val dwm = Native.load("dwmapi", Dwm::class.java)
    val window = WinDef.HWND(Pointer(handle))
    dwm.DwmSetWindowAttribute(window, 20, IntByReference(1).pointer, 4) // dark mode
    dwm.DwmSetWindowAttribute(window, 35, IntByReference(0x000F0D0D).pointer, 4) // 0x00BBGGRR bc windows is backwards
}

// round corners. NO transparent windows ever, rtss freezes them to death
internal fun roundCorners(handle: Long) = runCatching {
    Native.load("dwmapi", Dwm::class.java).DwmSetWindowAttribute(WinDef.HWND(Pointer(handle)), 33, IntByReference(2).pointer, 4) // round
}

// visible scrollbars, the black ones were invisible lol
private val KikuScrollbars = ScrollbarStyle(
    minimalHeight = 40.dp, thickness = 8.dp, shape = RoundedCornerShape(4.dp), hoverDurationMillis = 250,
    unhoverColor = Color.White.copy(alpha = 0.2f), hoverColor = Color.White.copy(alpha = 0.5f),
)

@Composable
fun KikuApp() {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent, onPrimary = Color.Black, background = Bg, surface = SheetBg,
            surfaceContainer = SheetBg, surfaceContainerHigh = SheetBg, onSurface = Color.White,
        ),
    ) {
        CompositionLocalProvider(LocalScrollbarStyle provides KikuScrollbars) {
            Surface(color = Bg, contentColor = Color.White) {
                var splashDone by remember { mutableStateOf(false) }
                var accepted by remember { mutableStateOf(Store.termsAccepted) }
                var name by remember { mutableStateOf(Store.name) }
                var renaming by remember { mutableStateOf(false) } // from settings. old name stays till a new one's in
                val step = when {
                    !splashDone -> 0
                    !accepted -> 1
                    name.isBlank() || renaming -> 2
                    else -> 3
                }
                AnimatedContent(step, transitionSpec = { fadeIn(tween(600)) togetherWith fadeOut(tween(400)) }, label = "firstRun") {
                    when (it) {
                        0 -> LogoSplash { splashDone = true }
                        1 -> TermsScreen {
                            Store.termsAccepted = true
                            Store.save()
                            accepted = true
                        }
                        2 -> NameScreen(start = if (renaming) name else "", onBack = if (renaming) ({ renaming = false }) else null) {
                            Store.name = it
                            Store.save()
                            name = it
                            renaming = false
                        }
                        else -> MainScreen(name) { renaming = true }
                    }
                }
            }
        }
    }
}

@Composable
private fun Fact(icon: ImageVector, title: String, detail: String) {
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
internal fun TermsScreen(onAccept: () -> Unit) {
    var reading by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 620.dp).fillMaxSize().padding(horizontal = 32.dp, vertical = 28.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                LogoMark(Modifier.width(48.dp))
                Spacer(Modifier.height(20.dp))
                Text("Before you start", fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Kiku is a free, open-source personal project made by one person. There's no company behind it, and it comes with no warranty.",
                    color = Subtle, fontSize = 15.sp, lineHeight = 21.sp,
                )
                Spacer(Modifier.height(18.dp))
                Column(Modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(22.dp)).padding(18.dp)) {
                    Fact(Icons.Rounded.VolunteerActivism, "You're responsible for your use of it", "Use it at your own risk, and only play music you have the right to. The laws where you live apply.")
                    Fact(Icons.Rounded.Public, "Lyrics come from the internet", "The first time a song plays, its title, artist, album and length go to LRCLIB to find its lyrics. Nothing else about you leaves this PC.")
                    Fact(Icons.Rounded.Security, "Your music stays yours", "Kiku only reads your music folders. It never changes your files, and deleting a song moves it to the Recycle Bin.")
                    Fact(Icons.Rounded.Public, "Online music comes from strangers", "Kiku doesn't host or check what people share. Other people can see your IP address, and nothing on that network is encrypted. Only download or share music you have the right to.")
                    Fact(Icons.Rounded.WarningAmber, "No check catches everything", "Kiku refuses downloads that aren't real audio, but that isn't a virus scan and it can't promise a file is safe. Sharing stays off unless you turn it on.")
                }
                TextButton({ reading = true }, Modifier.padding(top = 6.dp)) { Text("Read the full terms and privacy notice") }
            }
            PillButton("Agree and continue", Icons.AutoMirrored.Rounded.ArrowForward, Accent, Color.Black, Modifier.padding(top = 8.dp).fillMaxWidth(), onAccept)
        }
    }
    if (reading) TermsDialog { reading = false }
}

// name, local only
@Composable
internal fun NameScreen(start: String = "", onBack: (() -> Unit)? = null, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(start) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val ready = name.isNotBlank()
    fun submit() {
        if (ready) onDone(name.trim())
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // only when changing it from settings, first run has nowhere to go back to
        if (onBack != null) Box(Modifier.align(Alignment.TopStart).padding(24.dp)) { RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", 44, onClick = onBack) }
        Column(Modifier.width(420.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            LogoMark(Modifier.width(76.dp))
            Spacer(Modifier.height(40.dp))
            Text(if (onBack != null) "Change your name" else "Welcome to Kiku", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("What's your name?", color = Subtle, fontSize = 16.sp)
            Spacer(Modifier.height(24.dp))
            Box(Modifier.fillMaxWidth().height(52.dp).liquidGlass(RoundedCornerShape(14.dp)).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                if (name.isEmpty()) Text("Your name", color = Subtle, fontSize = 16.sp)
                BasicTextField(
                    name, { name = it.take(30) },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                    cursorBrush = SolidColor(Accent),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).onKeyEvent {
                        if (it.type == KeyEventType.KeyDown && it.key == Key.Enter) submit()
                        if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) onBack?.invoke()
                        false
                    },
                )
            }
            Spacer(Modifier.height(16.dp))
            PillButton(
                "Continue", Icons.AutoMirrored.Rounded.ArrowForward,
                if (ready) Accent else Color.White.copy(alpha = 0.1f), if (ready) Color.Black else Color.White,
                Modifier.fillMaxWidth(),
            ) { submit() }
        }
    }
}
