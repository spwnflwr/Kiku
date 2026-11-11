package com.kiku.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/** Covers the whole window, wherever in the screen the dialog was asked for. */
private object WholeWindow : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) = IntOffset.Zero
}

/**
 * Kiku's dialogs open inside the window, the backdrop fading in as the card grows into place, rather than as separate
 * windows that simply appear. Escape or a click beside the card closes it.
 */
@Composable
fun Dialog(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    val appear = remember { MutableTransitionState(false) }.apply { targetState = true }
    val focus = remember { FocusRequester() }
    Popup(popupPositionProvider = WholeWindow, onDismissRequest = onDismissRequest, properties = PopupProperties(focusable = true)) {
        AnimatedVisibility(appear, enter = fadeIn(tween(200))) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
                    .pointerInput(Unit) { detectTapGestures { onDismissRequest() } }
                    .focusRequester(focus).focusable()
                    .onKeyEvent {
                        val escape = it.type == KeyEventType.KeyDown && it.key == Key.Escape
                        if (escape) onDismissRequest()
                        escape
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.animateEnterExit(enter = scaleIn(tween(340, easing = PageEasing), initialScale = 0.9f))
                        .pointerInput(Unit) { detectTapGestures { } }, // clicks on the card stay on the card
                ) { content() }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** A short question or message, in the same animated dialog. */
@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    containerColor: Color = SheetBg,
) {
    Dialog(onDismissRequest) {
        Column(
            Modifier.width(440.dp).clip(RoundedCornerShape(26.dp)).background(containerColor).padding(24.dp),
            horizontalAlignment = if (icon != null) Alignment.CenterHorizontally else Alignment.Start,
        ) {
            icon?.let {
                it()
                Spacer(Modifier.height(16.dp))
            }
            title?.let {
                ProvideTextStyle(TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)) { it() }
                Spacer(Modifier.height(12.dp))
            }
            text?.let {
                ProvideTextStyle(TextStyle(fontSize = 14.sp, lineHeight = 20.sp, color = Color.White.copy(alpha = 0.8f))) { it() }
                Spacer(Modifier.height(20.dp))
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                dismissButton?.invoke()
                confirmButton()
            }
        }
    }
}
