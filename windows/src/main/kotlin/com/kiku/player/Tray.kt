package com.kiku.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.res.useResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberDialogState
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import kotlinx.coroutines.delay
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.Point
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BaseMultiResolutionImage
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.math.roundToInt

/** Where the tray panel is open: the screen point that was clicked, or null while it's closed. */
object TrayUi {
    var panelAt by mutableStateOf<Point?>(null)
    @Volatile var closedAt = 0L

    fun close() {
        closedAt = System.currentTimeMillis()
        panelAt = null
    }
}

/** Kiku's icon by the clock. A click with either button opens [TrayPanelWindow], a double-click Kiku itself. Null without a tray. */
@Composable
fun rememberKikuTrayIcon(onOpen: () -> Unit): TrayIcon? {
    val icon = remember { if (SystemTray.isSupported()) TrayIcon(trayImage(), "Kiku") else null }
    val open by rememberUpdatedState(onOpen)
    DisposableEffect(icon) {
        if (icon == null) return@DisposableEffect onDispose {}
        icon.addMouseListener(object : MouseAdapter() {
            override fun mouseReleased(e: MouseEvent) {
                // Pressing the icon while the panel is open has just closed it, as a click outside it, so this release
                // mustn't open it again. The second click of a double-click is the action below's.
                if (e.clickCount < 2 && System.currentTimeMillis() - TrayUi.closedAt > 300) TrayUi.panelAt = e.locationOnScreen
            }
        })
        icon.addActionListener {
            TrayUi.close()
            open()
        }
        runCatching { SystemTray.getSystemTray().add(icon) }
        onDispose { SystemTray.getSystemTray().remove(icon) }
    }
    val song = Player.current
    LaunchedEffect(song) { icon?.toolTip = song?.let { "${it.title} · ${it.artist}".take(120) } ?: "Kiku" }
    return icon
}

/** The logo at each size Windows may want for the tray, as screens zoom from 100% to 300%. */
private fun trayImage(): Image {
    val base = SystemTray.getSystemTray().trayIconSize.width
    val logo = useResource("kiku.png") { ImageIO.read(it) }
    val sizes = listOf(1.0, 1.25, 1.5, 1.75, 2.0, 2.5, 3.0).map { (base * it).roundToInt() }.distinct()
    return BaseMultiResolutionImage(*sizes.map { shrink(logo, it) }.toTypedArray())
}

/** Halves step by step, keeping transparency, so a small icon stays crisp rather than jagged. */
private fun shrink(source: BufferedImage, size: Int): BufferedImage {
    var image = source
    while (true) {
        val next = maxOf(size, image.width / 2)
        val step = BufferedImage(next, next, BufferedImage.TYPE_INT_ARGB)
        step.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            drawImage(image, 0, 0, next, next, null)
            dispose()
        }
        image = step
        if (next == size) return image
    }
}

/** Transparent room around the panel and the mini player, for their shadows. */
internal val ShadowRoom = 14.dp
internal val TrayPanelWidth = 340.dp

/** How tall the tray panel is, playing something or not. Its insides are laid out to fill exactly this. */
internal fun trayPanelHeight(playing: Boolean) = if (playing) 300.dp else 164.dp

/**
 * The panel the tray icon opens, beside it, like Windows' own flyouts by the clock. It goes away at a click anywhere
 * outside it, on Escape, or after choosing something in it.
 */
@Composable
fun TrayPanelWindow(onOpen: () -> Unit, onMini: () -> Unit, onQuit: () -> Unit) {
    val at = TrayUi.panelAt ?: return
    val playing = Player.current != null
    val size = DpSize(TrayPanelWidth + ShadowRoom * 2, trayPanelHeight(playing) + ShadowRoom * 2)
    val corner = remember(at) { panelCorner(at, size) }
    DialogWindow(
        onCloseRequest = TrayUi::close,
        state = rememberDialogState(WindowPosition(corner.x.dp, corner.y.dp), size),
        title = "Kiku",
        undecorated = true,
        transparent = true,
        resizable = false,
        onKeyEvent = {
            val escape = it.type == KeyEventType.KeyDown && it.key == Key.Escape
            if (escape) TrayUi.close()
            escape
        },
    ) {
        LaunchedEffect(Unit) {
            window.isAlwaysOnTop = true
            window.toFront()
            // Windows lets the app that owns a clicked tray icon take the focus, so Escape reaches the panel.
            runCatching { User32.INSTANCE.SetForegroundWindow(WinDef.HWND(Pointer(window.windowHandle))) }
            window.requestFocus()
        }
        // Watches the mouse itself rather than waiting for the panel to lose the focus: after a right-click on the tray,
        // Windows keeps the focus on the taskbar, so the panel would never have had it to lose.
        LaunchedEffect(Unit) { closeOnClickOutside(window.windowHandle, window.graphicsConfiguration.defaultTransform.scaleX, ShadowRoom, TrayUi::close) }
        val shown = remember { MutableTransitionState(false).apply { targetState = true } }
        CompositionLocalProvider(LocalContentColor provides Color.White, LocalTooltips provides false) {
            AnimatedVisibility(
                shown,
                enter = if (Motion.calm) fadeIn(tween(120)) else fadeIn(tween(160)) + slideInVertically(tween(260, easing = PageEasing)) { it / 14 },
            ) {
                TrayPanel(
                    onOpen = {
                        TrayUi.close()
                        onOpen()
                    },
                    onMini = {
                        TrayUi.close()
                        onMini()
                    },
                    onQuit = onQuit,
                    modifier = Modifier.padding(ShadowRoom),
                )
            }
        }
    }
}

/**
 * Calls [close] as soon as a mouse button goes down anywhere outside the window [windowHandle], whichever app has the
 * focus. [inset] is the transparent room around what's drawn, where a click passes through to whatever is behind;
 * [scale] is the display's zoom, to turn it into real pixels.
 */
internal suspend fun closeOnClickOutside(windowHandle: Long, scale: Double, inset: Dp, close: () -> Unit) {
    val handle = WinDef.HWND(Pointer(windowHandle))
    val room = (inset.value * scale).roundToInt()
    var wasDown = true // a button still held from the click that opened it doesn't count
    while (true) {
        delay(30)
        val down = mouseButtonDown()
        if (down && !wasDown && !cursorOver(handle, room)) return close()
        wasDown = down
    }
}

private fun mouseButtonDown() = runCatching { listOf(0x01, 0x02, 0x04).any { User32.INSTANCE.GetAsyncKeyState(it) < 0 } }.getOrDefault(false)

/** Both in the screen's real pixels, so it holds at any display scaling. When either can't be read, it counts as inside. */
private fun cursorOver(window: WinDef.HWND, room: Int): Boolean = runCatching {
    val cursor = WinDef.POINT()
    val box = WinDef.RECT()
    if (!User32.INSTANCE.GetCursorPos(cursor) || !User32.INSTANCE.GetWindowRect(window, box)) return@runCatching true
    cursor.x in box.left + room until box.right - room && cursor.y in box.top + room until box.bottom - room
}.getOrDefault(true)

/** Above the click when the taskbar is at the bottom (and below it when it's at the top), kept on that screen. */
private fun panelCorner(at: Point, size: DpSize): Point {
    val screens = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration }
    val screen = screens.firstOrNull { it.bounds.contains(at) } ?: screens.first()
    val insets = Toolkit.getDefaultToolkit().getScreenInsets(screen)
    val left = screen.bounds.x + insets.left
    val top = screen.bounds.y + insets.top
    val right = screen.bounds.x + screen.bounds.width - insets.right
    val bottom = screen.bounds.y + screen.bounds.height - insets.bottom
    val width = size.width.value.roundToInt()
    val height = size.height.value.roundToInt()
    val x = (at.x - width / 2).coerceIn(left, maxOf(left, right - width))
    val y = (if (at.y > (top + bottom) / 2) at.y - height - 4 else at.y + 4).coerceIn(top, maxOf(top, bottom - height))
    return Point(x, y)
}

/**
 * What the tray panel shows: the song with its cover's colour washing down from the top, where it's up to, its
 * controls and the volume; underneath, the mini player, Kiku itself and quitting.
 */
@Composable
internal fun TrayPanel(onOpen: () -> Unit, onMini: () -> Unit, onQuit: () -> Unit, modifier: Modifier = Modifier) {
    val song = Player.current
    val art = rememberArt(song, 160)
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier.size(TrayPanelWidth, trayPanelHeight(song != null)).shadow(18.dp, shape).clip(shape)
            .background(Brush.verticalGradient(listOf((art?.color ?: DefaultArtColor).darken(0.62f), Color(0xFF111114))))
            .border(1.dp, Color.White.copy(alpha = 0.12f), shape),
    ) {
        if (song != null) {
            Row(Modifier.padding(start = 18.dp, end = 18.dp, top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                ArtImage(art, Modifier.size(60.dp).shadow(10.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)), live = true)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.basicMarquee())
                    Text(song.artist, fontSize = 13.sp, color = Color.White.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp).height(42.dp)) {
                if (song.online?.live == true) LiveBar(compact = false) else SeekBar(rememberPosition(), Player.durationMs, compact = false, active = Color.White)
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconLabel(Icons.Rounded.Shuffle, "Shuffle", if (Player.shuffle) Accent else Color.White.copy(alpha = 0.6f)) { Player.toggleShuffle() }
                IconLabel(Icons.Rounded.SkipPrevious, "Previous") { Player.previous() }
                Box(Modifier.size(52.dp).bounceClick { Player.toggle() }.clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                    PlayPauseIcon(Player.isPlaying, Modifier.size(30.dp), tint = Color.Black)
                }
                IconLabel(Icons.Rounded.SkipNext, "Next") { Player.next() }
                IconLabel(
                    if (Player.repeat == Repeat.One) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Repeat",
                    if (Player.repeat == Repeat.Off) Color.White.copy(alpha = 0.6f) else Accent,
                ) { Player.cycleRepeat() }
            }
            VolumeControl(Modifier.padding(start = 8.dp, end = 18.dp), active = Color.White, wide = true)
        } else {
            Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                LogoMark(Modifier.width(34.dp))
                Spacer(Modifier.width(16.dp))
                Column {
                    Text("Kiku", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text("Nothing playing. Open Kiku to choose some music.", fontSize = 13.sp, color = Color.White.copy(alpha = 0.65f))
                }
            }
        }
        Spacer(Modifier.weight(1f))
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (song != null) FooterButton(Icons.Rounded.PictureInPictureAlt, "Mini player", Modifier.weight(1f), onMini)
            FooterButton(Icons.AutoMirrored.Rounded.OpenInNew, "Open Kiku", Modifier.weight(1f), onOpen)
            FooterButton(Icons.Rounded.PowerSettingsNew, "Quit", Modifier.weight(1f), onQuit)
        }
    }
}

@Composable
private fun FooterButton(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Row(
        modifier.height(40.dp).clip(RoundedCornerShape(12.dp))
            .background(if (hovered) Color.White.copy(alpha = 0.09f) else Color.Transparent)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(17.dp), tint = Color.White.copy(alpha = 0.85f))
        Spacer(Modifier.width(7.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
