package com.kiku.player

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import java.awt.MouseInfo
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.foundation.layout.width
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.DisposableEffect
import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import java.awt.event.MouseEvent
import javax.swing.SwingUtilities
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberDialogState
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.skiko.GraphicsApi
import org.jetbrains.skiko.SkiaLayer
import java.awt.Container
import java.awt.Point
import java.io.File
import kotlin.concurrent.thread

// taskbar look. video/lyrics/sparks = the extras, each one switchable
data class TaskbarLook(
    val strength: Float = 0.6f, val own: Boolean = false, val hues: List<Float> = listOf(0.6f, 0.85f), val cover: Boolean = true,
    val video: Boolean = true, val lyrics: Boolean = true, val sparks: Boolean = true,
)

// taskbar settings
object TaskbarUi {
    var enabled by mutableStateOf(Store.taskbarPlayer)
    var look by mutableStateOf(Store.taskbarLook)
    // drag offset, 0 = by the clock
    var shift by mutableIntStateOf(Store.taskbarShift); private set
    // max offset
    @Volatile var room = Int.MAX_VALUE
    @Volatile var dragging = false

    // save on release, not every damn pixel
    fun move(points: Int, save: Boolean) {
        shift = points.coerceIn(0, room)
        Store.taskbarShift = shift
        if (save) Store.save()
    }

    fun switch(on: Boolean) {
        enabled = on
        Store.taskbarPlayer = on
        Store.save()
    }

    // save on release
    fun restyle(next: TaskbarLook, save: Boolean = true) {
        look = next
        Store.taskbarLook = next
        if (save) Store.save()
    }
}

// hue colour
internal fun hueColor(hue: Float) = Color.hsv(hue.coerceIn(0f, 1f) * 360f % 360f, 0.7f, 0.9f)

// gradient steps
private const val PILL_STOPS = 6

// pill gradient
internal fun pillColors(look: TaskbarLook, colors: List<Color>, base: Color): List<Color> {
    val picked = if (look.own) look.hues.map(::hueColor) else colors
    return List(PILL_STOPS) { lerp(base, picked.colorAt(it / (PILL_STOPS - 1f)), look.strength) }
}

// rect, real px
internal data class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

// default spot
internal fun taskbarHome(taskbar: Area, tray: Area?, width: Int, gap: Int): Int {
    val middle = taskbar.left + taskbar.width / 2
    val trayLeft = tray?.left?.takeIf { it in middle..taskbar.right } ?: (taskbar.right - taskbar.height * 6)
    return trayLeft - gap - width
}

// where the pill goes
internal fun taskbarSpot(taskbar: Area, tray: Area?, monitor: Area, width: Int, height: Int, gap: Int, shift: Int = 0): Point? {
    if (taskbar.width <= taskbar.height || height > taskbar.height) return null
    val onScreen = minOf(taskbar.bottom, monitor.bottom) - maxOf(taskbar.top, monitor.top)
    if (onScreen < taskbar.height - 2) return null
    val home = taskbarHome(taskbar, tray, width, gap)
    val y = taskbar.top + (taskbar.height - height) / 2
    // dragged spot
    if (shift > 0) return Point((home - shift).coerceAtLeast(taskbar.left + gap), y)
    // shortcut: cant see win11's centred icons, fuckin microsoft, only avoids the middle
    if (home < taskbar.left + taskbar.width / 2 + taskbar.height) return null
    return Point(home, y)
}

// fullscreen/locked? get out of the way
private fun somethingFullScreen(): Boolean {
    val state = IntByReference()
    if (runCatching { Shell.INSTANCE.SHQueryUserNotificationState(state) }.getOrNull() != 0) return false
    return state.value in setOf(1, 2, 3, 4) // busy states. NOT 7, thats "store app open" and it hid us for every uwp app lol
}

// light/dark taskbar
internal fun taskbarIsLight() = runCatching {
    Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "SystemUsesLightTheme") == 1
}.getOrDefault(false)

private fun WinDef.RECT.area() = Area(left, top, right, bottom)

// taskbar info, null = none
private fun readTaskbar(): Triple<Area, Area?, Area>? {
    val user = User32.INSTANCE
    val bar = user.FindWindow("Shell_TrayWnd", null) ?: return null
    val barRect = WinDef.RECT()
    if (!user.GetWindowRect(bar, barRect)) return null
    val tray = user.FindWindowEx(bar, null, "TrayNotifyWnd", null)?.let { handle ->
        WinDef.RECT().takeIf { user.GetWindowRect(handle, it) }?.area()
    }
    val info = WinUser.MONITORINFO()
    if (!user.GetMonitorInfo(user.MonitorFromWindow(bar, WinUser.MONITOR_DEFAULTTOPRIMARY), info).booleanValue()) return null
    return Triple(barRect.area(), tray, info.rcMonitor.area())
}

private const val WS_EX_TOOLWINDOW = 0x00000080 // no alt+tab
private const val WS_EX_NOACTIVATE = 0x08000000 // no focus stealing, thats rude
private const val SWP_NOSIZE = 0x0001
private const val SWP_NOACTIVATE = 0x0010
// -1L NOT -1. jna masks it to 32 bits and windows says "invalid handle". this fck took days, DONT TOUCH
internal val HWND_TOPMOST = WinDef.HWND(Pointer.createConstant(-1L))

internal val TaskbarPlayerSize = DpSize(300.dp, 40.dp)

private const val EVENT_SYSTEM_FOREGROUND = 3
private const val WINEVENT_OUTOFCONTEXT = 0

// alt-tab/app switch = explorer shoves the taskbar over us. hear it NOW, not on the next poll, or it blinks
private object FrontWatch {
    @Volatile var at = 0L; private set
    @Volatile var raise: (() -> Unit)? = null
    // real class not a lambda, jna reflects on it. keep the ref or the callback gets gc'd and we crash
    private val heard = object : WinUser.WinEventProc {
        override fun callback(hook: WinNT.HANDLE?, event: WinDef.DWORD?, hwnd: WinDef.HWND?, objectId: WinDef.LONG?, childId: WinDef.LONG?, thread: WinDef.DWORD?, time: WinDef.DWORD?) {
            at = System.nanoTime()
            raise?.invoke()
        }
    }

    init {
        thread(isDaemon = true, name = "Kiku front watch") {
            runCatching {
                val user = User32.INSTANCE
                user.SetWinEventHook(EVENT_SYSTEM_FOREGROUND, EVENT_SYSTEM_FOREGROUND, null, heard, 0, 0, WINEVENT_OUTOFCONTEXT) ?: return@runCatching
                val message = WinUser.MSG()
                while (user.GetMessage(message, null, 0, 0) > 0) user.DispatchMessage(message) // hook calls land in here
            }
        }
    }
}

// back on top, at our spot
private fun raiseTo(handle: Long, at: Point) = runCatching {
    val user = User32.INSTANCE
    val hwnd = WinDef.HWND(Pointer(handle))
    val style = user.GetWindowLong(hwnd, WinUser.GWL_EXSTYLE)
    val wanted = style or WS_EX_TOOLWINDOW or WS_EX_NOACTIVATE
    if (wanted != style) user.SetWindowLong(hwnd, WinUser.GWL_EXSTYLE, wanted)
    user.SetWindowPos(hwnd, HWND_TOPMOST, at.x, at.y, 0, 0, SWP_NOSIZE or SWP_NOACTIVATE)
}

// gdi not gpu: rtss cant hook it (its fps box sat right on top of the song) and no gl fighting the main window. set before first show
internal fun Container.drawWithoutGpu() {
    skiaLayer()?.renderApi = GraphicsApi.SOFTWARE_FAST
}

internal fun Container.skiaLayer(): SkiaLayer? = components.firstNotNullOfOrNull { it as? SkiaLayer ?: (it as? Container)?.skiaLayer() }

// explorer eats the pill's mouse-up sometimes. compose then holds that press forever: dark song box + next click dies. give it back
internal class LostRelease(private val window: java.awt.Window) : AWTEventListener {
    @Volatile private var held: MouseEvent? = null

    override fun eventDispatched(event: AWTEvent) {
        val mouse = event as? MouseEvent ?: return
        if (mouse.component !== window && SwingUtilities.getWindowAncestor(mouse.component) !== window) return
        if (mouse.id == MouseEvent.MOUSE_PRESSED) held = mouse
        if (mouse.id == MouseEvent.MOUSE_RELEASED) held = null
    }

    // ui thread. button's up but we never got it. release where it went down, the taskbar sat on that exact spot
    fun mend() {
        val press = held ?: return
        if (mouseButtonDown()) return
        held = null
        press.component.dispatchEvent(MouseEvent(press.component, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, press.x, press.y, 1, false, press.button))
    }
}

// taskbar player
@Composable
fun TaskbarPlayerWindow() {
    // made early, creating the window freezes shit for like 0.5s
    if (!TaskbarUi.enabled) return
    var placed by remember { mutableStateOf(false) }
    var light by remember { mutableStateOf(false) } // load user32 off this thread, jna is slow as balls the first time
    DialogWindow(
        onCloseRequest = {},
        state = rememberDialogState(WindowPosition(0.dp, 0.dp), TaskbarPlayerSize),
        visible = placed && Player.current != null,
        title = "Kiku",
        undecorated = true,
        resizable = false,
        focusable = false,
    ) {
        remember { window.drawWithoutGpu() }
        val mender = remember { LostRelease(window) }
        DisposableEffect(Unit) {
            Toolkit.getDefaultToolkit().addAWTEventListener(mender, AWTEvent.MOUSE_EVENT_MASK)
            onDispose { Toolkit.getDefaultToolkit().removeAWTEventListener(mender) }
        }
        LaunchedEffect(Unit) {
            var tick = 0
            var rounded = false
            var spot: Point? = null
            var misses = 0
            var handle = 0L
            try { while (true) {
                if (Player.current == null) {
                    FrontWatch.raise = null
                    delay(250)
                    continue
                }
                mender.mend()
                // win32 calls off the ui thread
                if (tick % 16 == 0) light = withContext(Dispatchers.IO) { taskbarIsLight() }
                val scale = window.graphicsConfiguration.defaultTransform.scaleX
                // once. asking jawt 8x a sec froze the ui for 2s+ (freeze.txt, 28 nov)
                if (handle == 0L && window.isDisplayable) handle = runCatching { window.windowHandle }.getOrDefault(0L)
                // reposition every 250ms, hide only after 1s of misses or it blinks like crazy
                if (tick++ % 2 == 0 || TaskbarUi.dragging) {
                    val found = withContext(Dispatchers.IO) {
                        if (handle != 0L && !rounded) rounded = roundCorners(handle).isSuccess // handle after first show
                        runCatching {
                            if (somethingFullScreen()) return@runCatching null
                            val (bar, tray, monitor) = readTaskbar() ?: return@runCatching null
                            val width = (TaskbarPlayerSize.width.value * scale).toInt()
                            val gap = (8 * scale).toInt()
                            TaskbarUi.room = ((taskbarHome(bar, tray, width, gap) - bar.left - gap) / scale).toInt().coerceAtLeast(0)
                            taskbarSpot(
                                bar, tray, monitor,
                                width = width, height = (TaskbarPlayerSize.height.value * scale).toInt(),
                                gap = gap, shift = (TaskbarUi.shift * scale).toInt(),
                            )
                        }.getOrNull()
                    }
                    misses = if (found == null) misses + 1 else 0
                    if (found != null) spot = found else if (misses >= 4) spot = null
                    // no handle yet, java moves it first
                    if (spot != null && !placed) window.setLocation((spot!!.x / scale).toInt(), (spot!!.y / scale).toInt())
                    placed = spot != null
                }
                // re-raise or the taskbar buries it, bitch. right away on app switches, then fast for a bit bc explorer raises itself late
                val at = spot
                FrontWatch.raise = if (at != null && handle != 0L) ({ raiseTo(handle, at) }) else null
                if (at != null && handle != 0L) withContext(Dispatchers.IO) { raiseTo(handle, at) }
                val switching = System.nanoTime() - FrontWatch.at < 700_000_000L
                delay(if (TaskbarUi.dragging || switching) 16 else 125) // smooth drag
            } } finally {
                FrontWatch.raise = null // windows reuses dead handles, dont go raising some other app's window
            }
        }
        TaskbarPill(light, movable = true) { TrayUi.open(Point(window.x + window.width / 2, window.y)) }
    }
}

private val CoverWidth = 76.dp
// the cover's bit right of the next button. logos centre in here
private val CoverFree = CoverWidth - 22.dp

// pill content
@Composable
internal fun TaskbarPill(light: Boolean, movable: Boolean = false, onOpenPanel: () -> Unit) {
    val song = Player.current ?: return
    val art = rememberArt(song, 160)
    val look = TaskbarUi.look
    val base = if (light) Color(0xFFF8F8F8) else Color(0xFF313131) // search box look
    // song colours, easing
    val stops = pillColors(look, Tint.colors.reversed(), base).mapIndexed { i, stop -> animateColorAsState(stop, tween(450), label = "pillStop$i").value }
    val right = stops.last()
    val shine by animateColorAsState(if (look.own) hueColor(look.hues[1]) else Tint.colors.getOrElse(1) { Tint.colors[0] }, tween(450), label = "pillShine")
    // black/white text, whichever doesnt suck
    val ink = if (stops.take(4).map { it.luminance() }.average() > 0.18) Color(0xFF1A1A1A) else Color.White
    val beats = Motion.effects.taskbarBeat && look.strength > 0f
    val strip = look.cover // the cover, or kiku's logo when the song has none
    val video = remember(song.path, MusicVideos.byPath) { MusicVideos.of(song) }?.takeIf { strip && look.video }
    val sung = if (look.lyrics && song.online?.live != true) rememberSungLine(song) else null
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Box(
        Modifier.fillMaxSize()
            // whole pill opens the controls, not just the text. the cover strip + padding round the buttons were dead
            .clickable(hover, indication = null, onClickLabel = "Show the controls", onClick = onOpenPanel)
            .pointerHoverIcon(PointerIcon.Hand)
            .then(if (movable) Modifier.pointerInput(Unit) { dragAlongTaskbar() } else Modifier)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // gradient stops at the cover
            drawRect(Brush.horizontalGradient(stops, endX = if (strip) size.width - CoverWidth.toPx() else size.width))
            // shine + shade
            drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.14f * look.strength), 0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.16f * look.strength)))
        }
        if (strip) Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(CoverWidth)) {
            // the video, else the cover, else kiku's logo
            Crossfade(video ?: art, Modifier.fillMaxSize(), animationSpec = tween(300), label = "pillArt") { shown ->
                if (shown is File) PillVideo(shown, logo = art == null)
                else if (shown !is Art) NoCoverArt(Modifier.fillMaxSize(), live = true, moving = beats && Player.isPlaying, logo = Modifier.width(17.dp), middle = Modifier.fillMaxHeight().width(CoverFree))
                else Canvas(Modifier.fillMaxSize()) {
                    val image = shown.image
                    val zoom = if (beats) 1f + 0.1f * Spectrum.kick() else 1f // lean in on kicks
                    val tall = min(image.height.toFloat(), image.width * size.height / size.width) / zoom
                    val wide = tall * size.width / size.height
                    drawImage(
                        image, IntOffset(((image.width - wide) / 2).roundToInt(), ((image.height - tall) / 2).roundToInt()), IntSize(wide.roundToInt(), tall.roundToInt()),
                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Medium,
                    )
                }
            }
            // fade in from the colours. overlay not blend, DstIn had a hard ugly edge on the real window
            Canvas(Modifier.fillMaxSize()) { drawRect(Brush.horizontalGradient(0f to right, 0.15f to right.copy(alpha = 0.85f), 0.75f to right.copy(alpha = 0f))) }
        }
        Canvas(Modifier.fillMaxSize()) {
            if (beats) {
                // kick flare
                val kick = Spectrum.kick()
                drawRect(shine.copy(alpha = look.strength * 0.35f * kick), blendMode = BlendMode.Plus)
                val at = Offset(size.width * (0.42f + 0.28f * sin(Spectrum.pace() / 1e9f * 0.7f)), size.height / 2)
                val reach = size.height * (1.8f + 2.6f * kick)
                drawCircle(Brush.radialGradient(listOf(shine.copy(alpha = look.strength * (0.12f + 0.8f * kick)), Color.Transparent), at, reach), reach, at, blendMode = BlendMode.Plus)
            }
            if (hovered) drawRect(ink.copy(alpha = 0.08f))
        }
        // what the song's about, shot out of the cover on the beat. a video plays instead
        MoodSparks(
            song.path, SongMeaning.moodFor(song), playing = beats && Player.isPlaying && look.sparks && video == null, onLight = ink != Color.White,
            coverWidth = if (strip) CoverWidth else 0.dp, modifier = Modifier.fillMaxSize(),
        )
        Row(
            Modifier.fillMaxSize().padding(start = 12.dp, end = if (strip) CoverFree else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier.weight(1f).fillMaxHeight().hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
                    .clickable(hover, indication = null, onClickLabel = "Show the controls", onClick = onOpenPanel), // no dark press box, the hover wash is enough
                verticalArrangement = Arrangement.Center,
            ) {
                Text(song.title, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, modifier = Modifier.basicMarquee())
                // the line being sung takes the artist's spot, back to the artist between lines
                Crossfade(sung ?: if (song.online?.live == true) "Live radio" else song.artist, animationSpec = tween(250), label = "pillLine") { line ->
                    Text(
                        line, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, color = ink.copy(alpha = 0.75f), maxLines = 1,
                        overflow = if (line == sung) TextOverflow.Clip else TextOverflow.Ellipsis,
                        modifier = if (line == sung) Modifier.basicMarquee(initialDelayMillis = 500, velocity = 45.dp) else Modifier, // long lines scroll quick, the next one's coming
                    )
                }
            }
            PillIcon("Previous", ink, Player::previous) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(24.dp), tint = ink) }
            PillIcon(if (Player.isPlaying) "Pause" else "Play", ink, Player::toggle) { PlayPauseIcon(Player.isPlaying, Modifier.size(24.dp), tint = ink) }
            PillIcon("Next", ink, Player::next) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(24.dp), tint = ink) }
        }
    }
}

// the song's video where the cover goes. no cover = kiku's logo on it, black on a light video, white on the rest
@Composable
private fun PillVideo(file: File, logo: Boolean) {
    var light by remember(file) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        MusicVideo(file, Modifier.fillMaxSize(), longest = 192, onLightness = { light = if (light) it > 0.5f else it > 0.62f }) // gap so it doesnt flicker
        if (logo) Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(CoverFree), contentAlignment = Alignment.Center) {
            val ink by animateColorAsState(if (light) Color.Black else Color.White, tween(400), label = "pillLogo")
            LogoMark(Modifier.width(17.dp), color = ink)
        }
    }
}

// the line being sung now. null between lines + for songs w/o synced lyrics
@Composable
private fun rememberSungLine(song: Song): String? {
    val lyrics by produceState<Lyrics?>(null, song.path) { value = fetchLyrics(song) }
    val lines = (lyrics as? Lyrics.Synced)?.lines ?: return null
    val position = rememberPosition()
    val at by remember(lines) { derivedStateOf { lines.indexOfLast { it.timeMs <= position.value + 250 } } } // a beat early, same as the lyrics page
    return lines.getOrNull(at)?.text?.takeIf { it.isNotBlank() }
}

// drag it along the taskbar
private suspend fun PointerInputScope.dragAlongTaskbar() {
    var fromX = 0
    var fromShift = 0
    fun done() {
        TaskbarUi.dragging = false
        TaskbarUi.move(TaskbarUi.shift, save = true)
    }
    detectHorizontalDragGestures(
        onDragStart = {
            fromX = MouseInfo.getPointerInfo().location.x
            fromShift = TaskbarUi.shift
            TaskbarUi.dragging = true
        },
        onDragEnd = ::done,
        onDragCancel = ::done,
    ) { change, _ ->
        change.consume()
        TaskbarUi.move(fromShift + fromX - MouseInfo.getPointerInfo().location.x, save = false)
    }
}

@Composable
private fun PillIcon(label: String, ink: Color, onClick: () -> Unit, content: @Composable () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val pressed by hover.collectIsPressedAsState()
    Box(
        Modifier.size(30.dp).clip(CircleShape).background(ink.copy(alpha = if (pressed) 0.22f else if (hovered) 0.12f else 0f))
            // no default indication, its 30% black press box was the ugly dark block
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand).clickable(hover, indication = null, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}
