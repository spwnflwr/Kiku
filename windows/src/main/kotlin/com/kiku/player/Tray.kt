package com.kiku.player

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PowerSettingsNew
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
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberDialogState
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.Point
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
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
                // Clicking the icon while the panel is open closes it by taking the focus, and mustn't open it again.
                if (System.currentTimeMillis() - TrayUi.closedAt > 300) TrayUi.panelAt = e.locationOnScreen
            }
        })
        icon.addActionListener { open() }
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

/**
 * The panel the tray icon opens, beside it, in black and white like Kiku's logo. It goes away when Kiku loses the
 * focus, on Escape, or after choosing something in it.
 */
@Composable
fun TrayPanelWindow(onOpen: () -> Unit, onQuit: () -> Unit) {
    val at = TrayUi.panelAt ?: return
    val size = DpSize(360.dp, if (Player.current != null) 320.dp else 200.dp)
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
            window.addWindowFocusListener(object : WindowAdapter() {
                override fun windowLostFocus(e: WindowEvent?) = TrayUi.close()
            })
            window.toFront()
            // Windows lets the app that owns a clicked tray icon take the focus, which is what closes the panel later.
            runCatching { User32.INSTANCE.SetForegroundWindow(WinDef.HWND(Pointer(window.windowHandle))) }
            window.requestFocus()
        }
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            TrayPanel(
                onOpen = {
                    TrayUi.close()
                    onOpen()
                },
                onQuit = onQuit,
            )
        }
    }
}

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
    val x = (at.x - width / 2).coerceIn(left + 8, maxOf(left + 8, right - width - 8))
    val y = (if (at.y > (top + bottom) / 2) at.y - height - 12 else at.y + 12).coerceIn(top + 8, maxOf(top + 8, bottom - height - 8))
    return Point(x, y)
}

/** What the tray panel shows: the song and its controls when something's playing, then Open Kiku and Quit. */
@Composable
internal fun TrayPanel(onOpen: () -> Unit, onQuit: () -> Unit) {
    val song = Player.current
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxSize().clip(shape).background(Color(0xF7101012)).border(1.dp, Color.White.copy(alpha = 0.16f), shape).padding(vertical = 12.dp),
    ) {
        if (song != null) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                ArtImage(rememberArt(song, 160), Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)), live = true)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp)) {
                SeekBar(rememberPosition(), Player.durationMs, compact = true, active = Color.White)
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconLabel(Icons.Rounded.SkipPrevious, "Previous") { Player.previous() }
                Box(Modifier.size(46.dp).bounceClick { Player.toggle() }.clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                    PlayPauseIcon(Player.isPlaying, Modifier.size(28.dp), tint = Color.Black)
                }
                IconLabel(Icons.Rounded.SkipNext, "Next") { Player.next() }
            }
            VolumeControl(Modifier.padding(start = 10.dp, end = 20.dp, top = 2.dp), active = Color.White, wide = true)
        } else {
            Row(Modifier.padding(horizontal = 18.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                LogoMark(Modifier.width(30.dp))
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("Kiku", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("Nothing playing", fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f))
                }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Color.White.copy(alpha = 0.1f))
        PanelLine(Icons.AutoMirrored.Rounded.OpenInNew, "Open Kiku", onOpen)
        PanelLine(Icons.Rounded.PowerSettingsNew, "Quit Kiku", onQuit)
    }
}

@Composable
private fun PanelLine(icon: ImageVector, label: String, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp))
            .background(if (hovered) Color.White.copy(alpha = 0.09f) else Color.Transparent)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, fontSize = 14.sp)
    }
}
