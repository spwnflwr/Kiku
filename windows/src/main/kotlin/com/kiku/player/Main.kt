package com.kiku.player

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
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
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
    // FFmpeg's DLLs unpack here on first use, instead of into a folder in the person's home.
    System.setProperty("org.bytedeco.javacpp.cachedir", File(System.getenv("LOCALAPPDATA") ?: Folders.data.path, "Kiku/native").path)
    if (!OneKiku.claim()) return // Kiku is already running, maybe in the tray: that one comes back instead
    // What goes wrong out of sight, on any thread or in any window, is written down beside the settings to be found later.
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        runCatching {
            val log = File(Folders.data, "errors.txt")
            if (log.length() < 1 shl 20) log.appendText("Kiku ${System.getProperty("jpackage.app-version").orEmpty()} at ${java.time.LocalDateTime.now()}, ${thread.name}:\n${error.stackTraceToString()}\n")
        }
    }
    chooseDrawing()
    watchForFreezes()
    makeScreenState()
    // A file locked by a backup tool reads as no playlists at all, which mustn't cost every playlist its picture.
    if (Store.readable) Covers.prune(Store.playlists.mapTo(HashSet()) { it.cover })
    Soulseek.attach() // with sharing on, it signs in straight away so people can reach what's shared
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
            if (tray == null) return // the window is the only way back to Kiku without a tray icon
            shown = false
            tellAboutTray()
        }
        SideEffect { AppUi.toTaskbar = ::toTaskbar }
        LaunchedEffect(Player.isPlaying) { Spectrum.run(Player.isPlaying) } // here, not in a window: the taskbar player moves while the window's hidden
        LaunchedEffect(Player.current?.path) { Tint.follow(Player.current) } // the same: its colours change with the song
        TrayPanelWindow(onOpen = ::open, onQuit = ::exitApplication)
        TaskbarPlayerWindow()
        Window(
            onCloseRequest = {
                when {
                    tray == null || !Store.closeToTray -> exitApplication() // with no tray to come back from, or if the person chose so, closing quits
                    else -> {
                        shown = false // the music keeps going; Quit in the tray panel is what ends Kiku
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
            LaunchedEffect(raise) {
                if (raise == 0) return@LaunchedEffect
                state.isMinimized = false
                window.toFront()
                window.requestFocus()
            }
            KikuApp()
        }
    }
}

/**
 * Makes every object holding screen state, before any window or thread. Made later, by the audio thread (the
 * equalizer, the play history), a library scan (genres), a cover loading (free music) or whichever window drew first
 * (the colours), its state could turn up in the middle of drawing a screen and stop it with "Reading a state that was
 * created after the snapshot was taken": the screen stopped changing as a song started. Reading one value makes each.
 */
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
}

/**
 * How Kiku's windows are drawn, set before the first one opens. OpenGL: with Direct3D, Kiku crashed inside the drawing
 * library ("skiko") as a window changed size on a laptop whose separate graphics card sleeps and wakes, and OpenGL
 * also measured lighter. If Kiku crashes while drawing anyway, the Java runtime leaves a report beside Kiku.exe, and the
 * next start switches to the other way: Direct3D, on the graphics built into the processor.
 */
private fun chooseDrawing() {
    runCatching {
        val home = System.getProperty("jpackage.app-path")?.let { File(it).parentFile } ?: return@runCatching
        val crashes = home.listFiles { f -> f.name.startsWith("hs_err_pid") && f.name.endsWith(".log") }.orEmpty()
            .filter { it.lastModified() > Store.drawingCheckedAt }.map { it.readText() }.filter { "skiko" in it }
        // Away from whichever way the newest crash was drawing, as the report's stack names it.
        crashes.lastOrNull()?.let { report -> Store.direct3d = "Direct3D" !in report }
        home.listFiles { f -> f.name.startsWith("hs_err_pid") }?.forEach { it.delete() } // read: they'd only pile up
        Store.drawingCheckedAt = System.currentTimeMillis()
        Store.save()
    }
    if (System.getProperty("skiko.renderApi") != null) return // chosen by hand
    if (Store.direct3d) System.setProperty("skiko.directx.gpu.priority", "integrated") else System.setProperty("skiko.renderApi", "OPENGL")
}

/**
 * One Kiku at a time. Closing the window leaves it in the tray, so opening Kiku again from the Start menu would
 * otherwise start a second player, and the second sign-in would sign the first one out.
 */
object OneKiku {
    private val request get() = File(Folders.data, "open-request")
    /** Written by the installer, which can't replace Kiku's files while it runs. */
    private val quitRequest get() = File(Folders.data, "quit-request")

    /** True if no other Kiku is running. Otherwise it asks that one to show its window. */
    fun claim(): Boolean {
        val lock = runCatching {
            FileChannel.open(File(Folders.data, "kiku.lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).tryLock()
        }.getOrNull()
        if (lock != null) {
            // Held until Kiku quits, and Windows lets go if it crashes. A field holding it was stripped from the release
            // build as unused, after which the lock was collected and released; the hook keeps it in use.
            Runtime.getRuntime().addShutdownHook(Thread { runCatching { lock.release() } })
            quitRequest.delete() // left over from an installer while an older Kiku, which ignored it, was running
            return true
        }
        runCatching { Native.load("user32", User32Extra::class.java).AllowSetForegroundWindow(-1) } // so that Kiku may come to the front
        runCatching { request.writeText(System.nanoTime().toString()) }
        return false
    }

    /**
     * Calls [open] each time another launch asks this Kiku to show itself, and [quit] when the installer asks it to go.
     * Watching has begun by the time it returns.
     */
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

/**
 * Whether Windows has "Animation effects" turned off, which people do on slow PCs and when motion bothers them. Kiku
 * then stops what moves on its own every frame: the glow behind the pages, the bars in the player bar, the turning
 * background. The visualizer still moves, since showing it is a choice.
 */
/**
 * When the window stops answering for two seconds, writes what every part of Kiku was doing to freeze.txt in its data
 * folder, replacing the last one, so a hang someone meets can be found afterwards. The file never leaves the PC.
 */
private fun watchForFreezes() = thread(isDaemon = true, name = "Kiku freeze watch") {
    while (true) {
        val answered = java.util.concurrent.atomic.AtomicBoolean(false)
        val asked = System.currentTimeMillis()
        SwingUtilities.invokeLater { answered.set(true) }
        Thread.sleep(2_000)
        if (answered.get()) continue
        val threads = Thread.getAllStackTraces().entries.sortedBy { it.key.name != "AWT-EventQueue-0" } // the stuck one first
        val report = "Kiku ${System.getProperty("jpackage.app-version") ?: ""} stopped answering at ${java.time.LocalDateTime.now()}\n\n" +
            threads.joinToString("\n\n") { (thread, stack) -> "${thread.name} (${thread.state})\n" + stack.joinToString("\n") { "    at $it" } }
        runCatching { File(Folders.data, "freeze.txt").writeText(report) }
        while (!answered.get()) Thread.sleep(200) // one report for each freeze
        runCatching { File(Folders.data, "freeze.txt").appendText("\n\nIt answered again after ${(System.currentTimeMillis() - asked) / 1000.0} seconds.\n") }
    }
}

object Motion {
    // shortcut: read once when Kiku starts; watch WM_SETTINGCHANGE if people expect it to follow the setting live.
    private val animationsOff: Boolean by lazy {
        runCatching {
            val on = IntByReference(1)
            Native.load("user32", User32Extra::class.java).SystemParametersInfoW(0x1042, 0, on, 0) && on.value == 0 // SPI_GETCLIENTAREAANIMATION
        }.getOrDefault(false)
    }

    /**
     * The effects in use, as chosen in Settings. Until something is chosen, whatever suits this PC, with nothing moving
     * on its own if Windows' own animations are off.
     */
    var effects by mutableStateOf(Store.effects ?: Machine.read().suits().effects.let { if (animationsOff) it.copy(moving = false) else it }); private set

    /** Nothing moving on its own, as chosen in Settings. */
    val calm get() = !effects.moving

    fun choose(next: Effects) {
        effects = next
        Store.effects = next
        Store.save()
    }

    /** Shows [next] without keeping it, while a slider is dragged. */
    fun preview(next: Effects) {
        effects = next
    }
}

/**
 * Space plays and pauses, Ctrl+arrows skip, Escape closes the player. Space counts when it's typed, not when the key
 * goes down: a text box takes in the typed space, so typing one there never pauses the music.
 */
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
        event.key == Key.Escape && AppUi.showPlayer -> AppUi.showPlayer = false
        else -> return false
    }
    return true
}

internal interface Dwm : StdCallLibrary {
    @Suppress("FunctionName")
    fun DwmSetWindowAttribute(window: WinDef.HWND, attribute: Int, value: Pointer, size: Int): Int
}

/** A dark title bar in Kiku's colour, so the window doesn't wear a white strip. Windows 10 gets plain dark. */
private fun darkTitleBar(handle: Long) = runCatching {
    val dwm = Native.load("dwmapi", Dwm::class.java)
    val window = WinDef.HWND(Pointer(handle))
    dwm.DwmSetWindowAttribute(window, 20, IntByReference(1).pointer, 4) // immersive dark mode
    dwm.DwmSetWindowAttribute(window, 35, IntByReference(0x000F0D0D).pointer, 4) // caption colour, as 0x00BBGGRR
}

/**
 * Windows 11 rounds [handle]'s corners itself. Kiku's small windows used to be see-through to look rounded, but a
 * see-through window's frames could get stuck on their way to the screen (with RivaTuner's overlay running, at least),
 * and every window waited behind it: the whole of Kiku froze while the music played on.
 */
internal fun roundCorners(handle: Long) = runCatching {
    Native.load("dwmapi", Dwm::class.java).DwmSetWindowAttribute(WinDef.HWND(Pointer(handle)), 33, IntByReference(2).pointer, 4) // corner preference: round
}

/** Compose's own scrollbars are black, which can't be seen on Kiku's dark pages. */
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
                val step = when {
                    !splashDone -> 0
                    !accepted -> 1
                    name.isBlank() -> 2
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
                        2 -> NameScreen {
                            Store.name = it
                            Store.save()
                            name = it
                        }
                        else -> MainScreen(name) {
                            Store.name = ""
                            Store.save()
                            name = ""
                        }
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

/** Shown once, before anything else. */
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

/** First launch only. The name stays on this PC. */
@Composable
internal fun NameScreen(onDone: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val ready = name.isNotBlank()
    fun submit() {
        if (ready) onDone(name.trim())
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(420.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            LogoMark(Modifier.width(76.dp))
            Spacer(Modifier.height(40.dp))
            Text("Welcome to Kiku", fontSize = 28.sp, fontWeight = FontWeight.Bold)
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
