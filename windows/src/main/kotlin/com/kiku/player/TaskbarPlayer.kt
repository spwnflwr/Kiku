package com.kiku.player

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import java.awt.MouseInfo
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.foundation.layout.width
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.awt.Point

/**
 * The taskbar player's background: a gradient of the album's colours, or of the person's own two [hues] (0 to 1 around
 * the colour wheel), showing over the taskbar as strongly as [strength] says, 0 being the taskbar's own grey. With
 * [cover], the album's cover sits at the right end and the gradient runs into it.
 */
data class TaskbarLook(val strength: Float = 0.6f, val own: Boolean = false, val hues: List<Float> = listOf(0.6f, 0.85f), val cover: Boolean = true)

/** Whether the taskbar player is wanted, and how it looks, as Settings has it. Store itself isn't watched by the screens. */
object TaskbarUi {
    var enabled by mutableStateOf(Store.taskbarPlayer)
    var look by mutableStateOf(Store.taskbarLook)
    /** How far left of its place by the clock the person dragged it, in screen points: 0 is beside the clock. */
    var shift by mutableIntStateOf(Store.taskbarShift); private set
    /** How far it can go before the taskbar's left end, as the taskbar was last found. */
    @Volatile var room = Int.MAX_VALUE
    @Volatile var dragging = false

    /** [save] is false while it's being dragged, so the file is written once, when it's let go. */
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

    /** [save] is false while a slider is being dragged, so the file is written once, when it's let go. */
    fun restyle(next: TaskbarLook, save: Boolean = true) {
        look = next
        Store.taskbarLook = next
        if (save) Store.save()
    }
}

/** A point on the colour wheel, as bright as a cover's colours are made for Kiku. */
internal fun hueColor(hue: Float) = Color.hsv(hue.coerceIn(0f, 1f) * 360f % 360f, 0.7f, 0.9f)

/** How many colours the taskbar player's gradient eases between as the songs change. */
private const val PILL_STOPS = 6

/** The taskbar player's gradient, left to right: the song's colours, or the person's own, over the box's [base] colour. */
internal fun pillColors(look: TaskbarLook, colors: List<Color>, base: Color): List<Color> {
    val picked = if (look.own) look.hues.map(::hueColor) else colors
    return List(PILL_STOPS) { lerp(base, picked.colorAt(it / (PILL_STOPS - 1f)), look.strength) }
}

/** A rectangle in the screen's real pixels, as Windows reports its own windows. */
internal data class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

/** Where the left edge of a [width] wide player goes when nobody has moved it: just left of the icons by the clock. */
internal fun taskbarHome(taskbar: Area, tray: Area?, width: Int, gap: Int): Int {
    val middle = taskbar.left + taskbar.width / 2
    val trayLeft = tray?.left?.takeIf { it in middle..taskbar.right } ?: (taskbar.right - taskbar.height * 6)
    return trayLeft - gap - width
}

/**
 * Where the taskbar player goes, as the top-left corner of a [width] by [height] window: just left of the icons by
 * the clock ([tray]), or [shift] further left where the person dragged it, centred in the taskbar's height. Null when
 * it shouldn't show at all: a taskbar standing along a side of the screen, one hidden away until the pointer reaches
 * the edge, or, left in its own place, no room beside the tray without covering the Start button and the apps.
 */
internal fun taskbarSpot(taskbar: Area, tray: Area?, monitor: Area, width: Int, height: Int, gap: Int, shift: Int = 0): Point? {
    if (taskbar.width <= taskbar.height || height > taskbar.height) return null
    val onScreen = minOf(taskbar.bottom, monitor.bottom) - maxOf(taskbar.top, monitor.top)
    if (onScreen < taskbar.height - 2) return null
    val home = taskbarHome(taskbar, tray, width, gap)
    val y = taskbar.top + (taskbar.height - height) / 2
    // Dragged along by the person, it goes where they put it, kept on the taskbar.
    if (shift > 0) return Point((home - shift).coerceAtLeast(taskbar.left + gap), y)
    // shortcut: Windows 11 draws its app icons itself, out of sight of FindWindow, so this only keeps clear of the
    // middle; a long row of centred apps can reach under the player, which the person can then drag out of the way.
    if (home < taskbar.left + taskbar.width / 2 + taskbar.height) return null
    return Point(home, y)
}

/**
 * Whether a game, a film or a presentation has the whole screen, or the PC is locked. The taskbar steps aside then,
 * and so does Kiku's player.
 */
private fun somethingFullScreen(): Boolean {
    val state = IntByReference()
    if (runCatching { Shell.INSTANCE.SHQueryUserNotificationState(state) }.getOrNull() != 0) return false
    return state.value in setOf(1, 2, 3, 4, 7) // not present, busy, Direct3D full screen, presentation, full-screen app
}

/** Windows' own light or dark taskbar, so the player looks like it belongs there. */
internal fun taskbarIsLight() = runCatching {
    Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "SystemUsesLightTheme") == 1
}.getOrDefault(false)

private fun WinDef.RECT.area() = Area(left, top, right, bottom)

/** Where the taskbar, its tray and its screen are, or null if Windows has no taskbar to sit in. */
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

private const val WS_EX_TOOLWINDOW = 0x00000080 // not in Alt+Tab
private const val WS_EX_NOACTIVATE = 0x08000000 // clicking it doesn't take the focus from what you're doing
private const val SWP_NOSIZE = 0x0001
private const val SWP_NOACTIVATE = 0x0010
// -1L, not -1: JNA's Int version keeps only the low 32 bits, which Windows rejects as a window that doesn't exist.
internal val HWND_TOPMOST = WinDef.HWND(Pointer.createConstant(-1L))

internal val TaskbarPlayerSize = DpSize(300.dp, 40.dp)

/**
 * Kiku's player in the taskbar, beside the clock, in the shape of Windows 11's search box: the song with back, play
 * and next. Clicking the song opens the tray panel above it, with the rest of the controls. Windows doesn't let apps
 * put things inside the taskbar, so this is a small window kept just on top of it, out of the way of the focus and of
 * Alt+Tab. It steps aside for full-screen games and films, and while the taskbar is hidden.
 */
@Composable
fun TaskbarPlayerWindow() {
    // Made when Kiku starts and only shown once a song is on: making the window held everything up for half a second,
    // right after the click that started the first song.
    if (!TaskbarUi.enabled) return
    var placed by remember { mutableStateOf(false) }
    var light by remember { mutableStateOf(false) } // read off this thread before it first shows: loading Windows' functions is slow
    DialogWindow(
        onCloseRequest = {},
        state = rememberDialogState(WindowPosition(0.dp, 0.dp), TaskbarPlayerSize),
        visible = placed && Player.current != null,
        title = "Kiku",
        undecorated = true,
        resizable = false,
        focusable = false,
    ) {
        LaunchedEffect(Unit) {
            var tick = 0
            var rounded = false
            var spot: Point? = null
            var misses = 0
            while (true) {
                if (Player.current == null) {
                    delay(250)
                    continue
                }
                // Asking Windows happens off the thread that draws and takes clicks, which it held up for a few
                // milliseconds every time.
                if (tick % 16 == 0) light = withContext(Dispatchers.IO) { taskbarIsLight() }
                val scale = window.graphicsConfiguration.defaultTransform.scaleX
                val handle = runCatching { window.windowHandle }.getOrDefault(0L)
                // Where it goes, every quarter of a second: the taskbar can move or change size. A second of misses in
                // a row hides it; a single one, as when Windows briefly reports a busy screen, used to make it blink.
                if (tick++ % 2 == 0 || TaskbarUi.dragging) {
                    val found = withContext(Dispatchers.IO) {
                        if (handle != 0L && !rounded) rounded = roundCorners(handle).isSuccess // there's a handle once it has shown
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
                    // Until it has been shown once there's no window handle yet, so the first move is Java's own.
                    if (spot != null && !placed) window.setLocation((spot!!.x / scale).toInt(), (spot!!.y / scale).toInt())
                    placed = spot != null
                }
                // Back on top every eighth of a second: the taskbar rises over everything when it's clicked, and the
                // player stayed hidden under it until the next check.
                val at = spot
                if (at != null && handle != 0L) withContext(Dispatchers.IO) {
                    runCatching {
                        val user = User32.INSTANCE
                        val hwnd = WinDef.HWND(Pointer(handle))
                        val style = user.GetWindowLong(hwnd, WinUser.GWL_EXSTYLE)
                        val wanted = style or WS_EX_TOOLWINDOW or WS_EX_NOACTIVATE
                        if (wanted != style) user.SetWindowLong(hwnd, WinUser.GWL_EXSTYLE, wanted)
                        user.SetWindowPos(hwnd, HWND_TOPMOST, at.x, at.y, 0, 0, SWP_NOSIZE or SWP_NOACTIVATE)
                    }
                }
                delay(if (TaskbarUi.dragging) 16 else 125) // following the pointer smoothly while it's dragged
            }
        }
        TaskbarPill(light, movable = true) {
            // A click on the player while the panel is open has just closed it, as a click outside the panel.
            if (System.currentTimeMillis() - TrayUi.closedAt > 300) TrayUi.panelAt = Point(window.x + window.width / 2, window.y)
        }
    }
}

private val CoverWidth = 76.dp

/**
 * What sits in the taskbar: the song, then back, play and next, on a gradient of the song's colours (or the person's
 * own, or none) that runs into the album's cover at the right end, as Settings has it. With the beat on, a light in
 * the album's colour drifts along it and swells on every beat, and the cover leans in. Its window is solid, and Windows
 * rounds its corners.
 */
@Composable
internal fun TaskbarPill(light: Boolean, movable: Boolean = false, onOpenPanel: () -> Unit) {
    val song = Player.current ?: return
    val art = rememberArt(song, 160)
    val look = TaskbarUi.look
    val base = if (light) Color(0xFFF8F8F8) else Color(0xFF313131) // Windows 11's search box, on a light or dark taskbar
    // The song's colours (the cover's, the rainbow without one, or greys), easing across as the next song starts. The
    // cover's main colour comes last, beside the cover, so the two run together without a seam.
    val stops = pillColors(look, Tint.colors.reversed(), base).mapIndexed { i, stop -> animateColorAsState(stop, tween(450), label = "pillStop$i").value }
    val right = stops.last()
    val shine by animateColorAsState(if (look.own) hueColor(look.hues[1]) else Tint.colors.getOrElse(1) { Tint.colors[0] }, tween(450), label = "pillShine")
    // Black words where the colours under them are bright, white where they're dark, whichever reads best.
    val ink = if (stops.take(4).map { it.luminance() }.average() > 0.18) Color(0xFF1A1A1A) else Color.White
    val beats = Motion.effects.taskbarBeat && look.strength > 0f
    val cover = if (look.cover) art else null
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Box(Modifier.fillMaxSize().then(if (movable) Modifier.pointerInput(Unit) { dragAlongTaskbar() } else Modifier)) {
        Canvas(Modifier.fillMaxSize()) {
            // The gradient ends where the cover begins, so the cover can fade in from exactly that colour.
            drawRect(Brush.horizontalGradient(stops, endX = if (cover != null) size.width - CoverWidth.toPx() else size.width))
            // Light along the top and shade along the bottom, so it reads as one rounded piece rather than a flat strip.
            drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.14f * look.strength), 0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.16f * look.strength)))
        }
        if (cover != null) {
            // The middle of the cover, under a fade from the gradient's last colour, so the colours run into it. An
            // overlay rather than a blend: on Windows' own windows the blend drew the cover with a hard edge.
            Canvas(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(CoverWidth)) {
                val image = cover.image
                val zoom = if (beats) 1f + 0.1f * Spectrum.kick() else 1f // leaning in on each kick
                val tall = min(image.height.toFloat(), image.width * size.height / size.width) / zoom
                val wide = tall * size.width / size.height
                drawImage(
                    image, IntOffset(((image.width - wide) / 2).roundToInt(), ((image.height - tall) / 2).roundToInt()), IntSize(wide.roundToInt(), tall.roundToInt()),
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Medium,
                )
                drawRect(Brush.horizontalGradient(0f to right, 0.15f to right.copy(alpha = 0.85f), 0.75f to right.copy(alpha = 0f)))
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            if (beats) {
                // On every kick the colours flare and a light in the album's colour swells where it's drifted to.
                val kick = Spectrum.kick()
                drawRect(shine.copy(alpha = look.strength * 0.35f * kick), blendMode = BlendMode.Plus)
                val at = Offset(size.width * (0.42f + 0.28f * sin(Spectrum.pace() / 1e9f * 0.7f)), size.height / 2)
                val reach = size.height * (1.8f + 2.6f * kick)
                drawCircle(Brush.radialGradient(listOf(shine.copy(alpha = look.strength * (0.12f + 0.8f * kick)), Color.Transparent), at, reach), reach, at, blendMode = BlendMode.Plus)
            }
            if (hovered) drawRect(ink.copy(alpha = 0.08f))
        }
        Row(
            Modifier.fillMaxSize().padding(start = 12.dp, end = if (cover != null) CoverWidth - 22.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier.weight(1f).fillMaxHeight().hoverable(hover).pointerHoverIcon(PointerIcon.Hand).clickable(onClickLabel = "Show the controls", onClick = onOpenPanel),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(song.title, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, modifier = Modifier.basicMarquee())
                Text(
                    if (song.online?.live == true) "Live radio" else song.artist,
                    fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, color = ink.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            PillIcon("Previous", ink, Player::previous) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(24.dp), tint = ink) }
            PillIcon(if (Player.isPlaying) "Pause" else "Play", ink, Player::toggle) { PlayPauseIcon(Player.isPlaying, Modifier.size(24.dp), tint = ink) }
            PillIcon("Next", ink, Player::next) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(24.dp), tint = ink) }
        }
    }
}

/**
 * Dragging the player sideways moves it along the taskbar, out of the way of the apps there, and it stays put. Measured
 * on the screen rather than in the window, which moves along under the pointer.
 */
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
    Box(
        Modifier.size(30.dp).clip(CircleShape).background(if (hovered) ink.copy(alpha = 0.12f) else Color.Transparent)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand).clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}
