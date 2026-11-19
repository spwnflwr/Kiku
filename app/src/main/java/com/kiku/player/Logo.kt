package com.kiku.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot

private const val CENTER = 512f
private const val BAR_WIDTH = 52f
private const val LEFT = 246f
private const val TOP = 202f
private const val MARK_WIDTH = 532f
private const val MARK_HEIGHT = 620f

/** One stroke of the mark, as a centre line on the 1024 grid of docs/logo.svg. It draws outward from its point nearest the middle. */
private class Bar(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
    private val originX = CENTER.coerceIn(x0, x1)
    private val originY = CENTER.coerceIn(y0, y1)
    private val start = hypot(originX - CENTER, originY - CENTER) / 240f * 0.4f // the centre bar leads, the outer ones finish last

    fun x(end: Float, drawn: Float) = originX + (end - originX) * drawn
    fun y(end: Float, drawn: Float) = originY + (end - originY) * drawn
    fun drawn(progress: Float) = ((progress - start) / 0.6f).coerceIn(0f, 1f)
}

private val BARS = listOf(
    Bar(512f, 202f, 512f, 822f), // centre
    Bar(392f, 307f, 392f, 468f), // inner, above and below the sliders
    Bar(392f, 556f, 392f, 717f),
    Bar(632f, 307f, 632f, 468f),
    Bar(632f, 556f, 632f, 717f),
    Bar(316f, 512f, 468f, 512f), // sliders
    Bar(556f, 512f, 708f, 512f),
    Bar(272f, 387f, 272f, 637f), // outer
    Bar(752f, 387f, 752f, 637f),
)

/**
 * The Kiku mark. [progress] < 1 draws each bar only part of the way, so the mark forms from the centre out. Given
 * [colors], the bars take them left to right instead of [color].
 */
@Composable
fun LogoMark(modifier: Modifier = Modifier, progress: Float = 1f, color: Color = Color.White, colors: List<Color>? = null) {
    Canvas(modifier.aspectRatio(MARK_WIDTH / MARK_HEIGHT)) {
        val k = size.width / MARK_WIDTH
        withTransform({ scale(k, k, pivot = Offset.Zero); translate(-LEFT, -TOP) }) {
            for (bar in BARS) {
                val drawn = bar.drawn(progress)
                if (drawn > 0f) {
                    drawLine(
                        colors?.colorAt(((bar.x0 + bar.x1) / 2 - LEFT) / MARK_WIDTH) ?: color,
                        start = Offset(bar.x(bar.x0, drawn), bar.y(bar.y0, drawn)),
                        end = Offset(bar.x(bar.x1, drawn), bar.y(bar.y1, drawn)),
                        strokeWidth = BAR_WIDTH,
                    )
                }
            }
        }
    }
}

/** Launch animation: the strokes draw themselves in as the mark swings level, then the name and credit fade up. */
@Composable
fun LogoSplash(onFinished: () -> Unit) {
    val draw = remember { Animatable(0f) }
    val turn = remember { Animatable(-60f) }
    val grow = remember { Animatable(0.6f) }
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { turn.animateTo(0f, tween(1300, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f))) }
        launch { grow.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessVeryLow)) }
        launch {
            delay(1000)
            reveal.animateTo(1f, tween(450))
        }
        draw.animateTo(1f, tween(1300, easing = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)))
        delay(650)
        onFinished()
    }
    Box(Modifier.fillMaxSize().background(Bg), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            LogoMark(
                progress = draw.value,
                modifier = Modifier.width(118.dp).graphicsLayer {
                    rotationZ = turn.value
                    scaleX = grow.value
                    scaleY = grow.value
                    alpha = (draw.value * 4f).coerceAtMost(1f)
                },
            )
            Spacer(Modifier.height(30.dp))
            Text(
                stringResource(R.string.app_name),
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
                color = Color.White,
                modifier = Modifier.graphicsLayer {
                    alpha = reveal.value
                    translationY = (1f - reveal.value) * 28f
                },
            )
        }
        Text(
            "Made by ${stringResource(R.string.creator)}",
            fontSize = 13.sp,
            color = Subtle,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 44.dp)
                .graphicsLayer { alpha = reveal.value },
        )
    }
}
