package com.kiku.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberDialogState
import java.awt.GraphicsEnvironment
import java.awt.Toolkit

/** Whether the mini player is out, and where it was last left. */
object MiniUi {
    var shown by mutableStateOf(false)
    /** Where the person last moved it, so it comes back there while Kiku is running. */
    var position: WindowPosition? = null
}

internal val MiniPlayerSize = DpSize(720.dp, 84.dp)

/**
 * The mini player: Kiku's player bar on its own, floating above other windows, for when the full window is in the
 * way. It can be dragged anywhere by its background.
 */
@Composable
fun MiniPlayerWindow(onExpand: () -> Unit, onClose: () -> Unit) {
    if (!MiniUi.shown) return
    val size = DpSize(MiniPlayerSize.width + ShadowRoom * 2, MiniPlayerSize.height + ShadowRoom * 2)
    val state = rememberDialogState(MiniUi.position ?: miniCorner(size), size)
    DialogWindow(
        onCloseRequest = onClose,
        state = state,
        title = "Kiku",
        undecorated = true,
        transparent = true,
        resizable = false,
        onKeyEvent = {
            if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) {
                onClose()
                true
            } else {
                shortcut(it)
            }
        },
    ) {
        LaunchedEffect(Unit) {
            window.isAlwaysOnTop = true
            window.toFront()
        }
        DisposableEffect(Unit) { onDispose { MiniUi.position = state.position } }
        CompositionLocalProvider(LocalContentColor provides Color.White, LocalTooltips provides false) {
            WindowDraggableArea(Modifier.fillMaxSize().padding(ShadowRoom)) { MiniPlayer(onExpand, onClose) }
        }
    }
}

/** The bottom right of the main screen, just above the taskbar and beside the tray, where Kiku lives when it's hidden. */
private fun miniCorner(size: DpSize): WindowPosition {
    val screen = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
    val insets = Toolkit.getDefaultToolkit().getScreenInsets(screen)
    val right = screen.bounds.x + screen.bounds.width - insets.right
    val bottom = screen.bounds.y + screen.bounds.height - insets.bottom
    return WindowPosition((right - size.width.value).dp, (bottom - size.height.value).dp)
}

@Composable
internal fun MiniPlayer(onExpand: () -> Unit, onClose: () -> Unit) {
    val song = Player.current
    val art = rememberArt(song, 160)
    val color by animateColorAsState(art?.color ?: DefaultArtColor, tween(700), label = "miniColor")
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.size(MiniPlayerSize).shadow(16.dp, shape).clip(shape)
            .background(Brush.horizontalGradient(listOf(color.darken(0.5f), Color(0xFF131316))))
            .border(1.dp, Color.White.copy(alpha = 0.12f), shape),
    ) {
        SpectrumBars(Modifier.fillMaxSize(), bars = SPECTRUM_BANDS, brush = SolidColor(Color.White.copy(alpha = 0.06f)))
        Row(Modifier.fillMaxSize().padding(start = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (song == null) {
                LogoMark(Modifier.width(28.dp))
                Spacer(Modifier.width(14.dp))
                Text("Nothing playing", fontSize = 15.sp, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.weight(1f))
            } else {
                ArtImage(art, Modifier.size(60.dp).clip(RoundedCornerShape(12.dp)).bounceClick(onExpand), live = true)
                Spacer(Modifier.width(12.dp))
                SongChange(song, Modifier.weight(1f)) { shown ->
                    Column {
                        Text(shown.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.basicMarquee())
                        Text(shown.artist, fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.width(260.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Controls(compact = true)
                    if (song.online?.live == true) LiveBar(compact = true) else SeekBar(rememberPosition(), Player.durationMs, compact = true)
                }
                Spacer(Modifier.width(8.dp))
                VolumeControl()
            }
            IconLabel(Icons.Rounded.OpenInFull, "Back to Kiku", onClick = onExpand)
            IconLabel(Icons.Rounded.Close, "Close the mini player", onClick = onClose)
        }
    }
}
