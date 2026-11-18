package com.kiku.player

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild

private val Rim = Brush.linearGradient(
    0f to Color.White.copy(alpha = 0.55f),
    0.4f to Color.White.copy(alpha = 0.08f),
    0.7f to Color.White.copy(alpha = 0.05f),
    1f to Color.White.copy(alpha = 0.3f),
)
private val Sheen = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.16f),
    0.45f to Color.Transparent,
    0.85f to Color.Transparent,
    1f to Color.White.copy(alpha = 0.06f),
)

/**
 * What the glass above blurs. Where there's no blur (before Android 12, or with lighter effects) the content isn't
 * recorded a second time for it.
 */
fun Modifier.glassSource(state: HazeState): Modifier = if (Build.VERSION.SDK_INT < 31 || Motion.lighter) this else haze(state)

/**
 * Liquid glass: a see-through surface with a bright rim and a soft sheen along its top, so it reads as curved glass
 * catching the light. Given a [state] it also blurs what's behind it on Android 12+, unless effects are lighter: then
 * it stays see-through, as on older Android. Surfaces over the app's soft gradients have nothing to blur, so they skip
 * the state.
 */
fun Modifier.liquidGlass(shape: Shape, state: HazeState? = null, tint: Color = Color.White.copy(alpha = 0.07f)): Modifier =
    clip(shape)
        .then(
            if (state == null || Build.VERSION.SDK_INT < 31 || Motion.lighter) {
                Modifier.background(tint)
            } else {
                Modifier.hazeChild(
                    state,
                    HazeStyle(backgroundColor = Bg, tints = listOf(HazeTint(tint)), blurRadius = 28.dp, noiseFactor = 0.05f),
                )
            }
        )
        .drawBehind { drawRect(Sheen) }
        .border(1.dp, Rim, shape)
