package com.kiku.player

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
 * the colour wheel), showing over the taskbar as strongly as [strength] says, 0 being the taskbar's own grey.
 */
data class TaskbarLook(val strength: Float = 0.6f, val own: Boolean = false, val hues: List<Float> = listOf(0.6f, 0.85f))

/** Whether the taskbar player is wanted, and how it looks, as Settings has it. Store itself isn't watched by the screens. */
object TaskbarUi {
    var enabled by mutableStateOf(Store.taskbarPlayer)
    var look by mutableStateOf(Store.taskbarLook)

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

/** The two colours of the taskbar player's gradient, left and right, laid over the box's own [base] colour. */
internal fun pillColors(look: TaskbarLook, palette: List<Color>, base: Color): List<Color> {
    val picked = if (look.own) look.hues.map(::hueColor) else palette
    val left = picked.first()
    val right = picked.getOrElse(1) { lerp(left, Color.Black, 0.4f) } // a cover of one colour fades into a darker shade of it
    return listOf(left, right).map { lerp(base, it, look.strength) }
}

/** A rectangle in the screen's real pixels, as Windows reports its own windows. */
internal data class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

/**
 * Where the taskbar player goes, as the top-left corner of a [width] by [height] window: just left of the icons by
 * the clock ([tray]), centred in the taskbar's height. Null when it shouldn't show at all: a taskbar standing along
 * a side of the screen, one hidden away until the pointer reaches the edge, or no room beside the tray without
 * covering the Start button and the apps in the middle.
 */
internal fun taskbarSpot(taskbar: Area, tray: Area?, monitor: Area, width: Int, height: Int, gap: Int): Point? {
    if (taskbar.width <= taskbar.height || height > taskbar.height) return null
    val onScreen = minOf(taskbar.bottom, monitor.bottom) - maxOf(taskbar.top, monitor.top)
    if (onScreen < taskbar.height - 2) return null
    val middle = taskbar.left + taskbar.width / 2
    val trayLeft = tray?.left?.takeIf { it in middle..taskbar.right } ?: (taskbar.right - taskbar.height * 6)
    val x = trayLeft - gap - width
    // shortcut: Windows 11 draws its app icons itself, out of sight of FindWindow, so this only keeps clear of the
    // middle; a long row of centred apps can reach under the player. Ask UI Automation for them if that's reported.
    if (x < middle + taskbar.height) return null
    return Point(x, taskbar.top + (taskbar.height - height) / 2)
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
private fun taskbarIsLight() = runCatching {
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
private val HWND_TOPMOST = WinDef.HWND(Pointer.createConstant(-1))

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
    var light by remember { mutableStateOf(taskbarIsLight()) }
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
            val user = User32.INSTANCE
            var tick = 0
            var rounded = false
            while (true) {
                if (Player.current == null) {
                    delay(250)
                    continue
                }
                // Every quarter of a second: the taskbar can move, change size or theme, and it rises over everything
                // whenever it's clicked, so the player has to be put back on top of it. Asking Windows happens off
                // the thread that draws and takes clicks, which it held up for a few milliseconds every time.
                if (tick++ % 8 == 0) light = withContext(Dispatchers.IO) { taskbarIsLight() }
                val scale = window.graphicsConfiguration.defaultTransform.scaleX
                val handle = runCatching { window.windowHandle }.getOrDefault(0L)
                if (handle != 0L && !rounded) rounded = roundCorners(handle).isSuccess // there's a handle once it has shown
                val spot = withContext(Dispatchers.IO) {
                    val found = runCatching {
                        if (somethingFullScreen()) return@runCatching null
                        val (bar, tray, monitor) = readTaskbar() ?: return@runCatching null
                        taskbarSpot(
                            bar, tray, monitor,
                            width = (TaskbarPlayerSize.width.value * scale).toInt(), height = (TaskbarPlayerSize.height.value * scale).toInt(),
                            gap = (8 * scale).toInt(),
                        )
                    }.getOrNull()
                    if (found != null && handle != 0L) runCatching {
                        val hwnd = WinDef.HWND(Pointer(handle))
                        val style = user.GetWindowLong(hwnd, WinUser.GWL_EXSTYLE)
                        val wanted = style or WS_EX_TOOLWINDOW or WS_EX_NOACTIVATE
                        if (wanted != style) user.SetWindowLong(hwnd, WinUser.GWL_EXSTYLE, wanted)
                        user.SetWindowPos(hwnd, HWND_TOPMOST, found.x, found.y, 0, 0, SWP_NOSIZE or SWP_NOACTIVATE)
                    }
                    found
                }
                // Until it has been shown once there's no window handle yet, so the first move is Java's own.
                if (spot != null && !placed) window.setLocation((spot.x / scale).toInt(), (spot.y / scale).toInt())
                placed = spot != null
                delay(250)
            }
        }
        TaskbarPill(light) {
            // A click on the player while the panel is open has just closed it, as a click outside the panel.
            if (System.currentTimeMillis() - TrayUi.closedAt > 300) TrayUi.panelAt = Point(window.x + window.width / 2, window.y)
        }
    }
}

/**
 * What sits in the taskbar: the song, then back, play and next, on a gradient of the album's colours (or the person's
 * own, or none), as Settings has it. Its window is solid, and Windows rounds its corners.
 */
@Composable
internal fun TaskbarPill(light: Boolean, onOpenPanel: () -> Unit) {
    val song = Player.current ?: return
    val art = rememberArt(song, 96)
    val base = if (light) Color(0xFFF8F8F8) else Color(0xFF313131) // Windows 11's search box, on a light or dark taskbar
    val colors = pillColors(TaskbarUi.look, art?.palette ?: listOf(DefaultArtColor), base)
    val left by animateColorAsState(colors[0], tween(450), label = "pillLeft") // with the next song's cover
    val right by animateColorAsState(colors[1], tween(450), label = "pillRight")
    // Black words where the colours are bright, white where they're dark, whichever reads best.
    val ink = if ((colors[0].luminance() + colors[1].luminance()) / 2 > 0.18f) Color(0xFF1A1A1A) else Color.White
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxSize()
            .background(Brush.horizontalGradient(listOf(left, right)))
            .background(ink.copy(alpha = if (hovered) 0.08f else 0f))
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f).fillMaxHeight().hoverable(hover).pointerHoverIcon(PointerIcon.Hand).clickable(onClickLabel = "Show the controls", onClick = onOpenPanel),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(song.title, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1, modifier = Modifier.basicMarquee())
            Text(
                if (song.online?.live == true) "Live radio" else song.artist,
                fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium, color = ink.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        PillIcon("Previous", ink, Player::previous) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(22.dp), tint = ink) }
        PillIcon(if (Player.isPlaying) "Pause" else "Play", ink, Player::toggle) { PlayPauseIcon(Player.isPlaying, Modifier.size(22.dp), tint = ink) }
        PillIcon("Next", ink, Player::next) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(22.dp), tint = ink) }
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
