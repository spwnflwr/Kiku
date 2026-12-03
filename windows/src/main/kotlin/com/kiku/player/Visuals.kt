package com.kiku.player

import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// visual looks
enum class VisualStyle(val label: String) { Vinyl("Vinyl"), Orb("Orb"), Halo("Halo"), Stars("Stars"), Bars("Bars"), Waves("Waves") }

// visualizer stage. glow = wide faint strokes, no blur (blur is slow af)
@Composable
fun VisualizerStage(art: Art?, color: Color, playing: Boolean, modifier: Modifier = Modifier, start: VisualStyle? = null) {
    // remembered look
    var fixed by remember { mutableStateOf(start) }
    val style = fixed ?: AppUi.visualStyle
    fun show(next: VisualStyle) {
        if (start != null) fixed = next else AppUi.chooseVisual(next)
    }
    val colors = remember(art, color) { stageColors(art, color) }
    val hover = remember { MutableInteractionSource() }
    val near by hover.collectIsHoveredAsState()
    Box(
        modifier.clip(RoundedCornerShape(24.dp)).hoverable(hover).clickable(interactionSource = null, indication = null, onClickLabel = "Next visualizer") {
            show(VisualStyle.entries[(style.ordinal + 1) % VisualStyle.entries.size])
        },
        contentAlignment = Alignment.Center,
    ) {
        StageLight(colors, Modifier.fillMaxSize())
        // look transition, one glide not a muddy mess
        AnimatedContent(
            style, Modifier.fillMaxSize(), label = "visualStyle",
            transitionSpec = {
                (fadeIn(tween(420, delayMillis = 140)) + scaleIn(tween(640, delayMillis = 140, easing = PageEasing), initialScale = 0.86f)) togetherWith
                    (fadeOut(tween(220)) + scaleOut(tween(320), targetScale = 1.08f))
            },
        ) { current ->
            val fill = Modifier.fillMaxSize()
            when (current) {
                VisualStyle.Vinyl -> Vinyl(art, colors, playing, fill)
                VisualStyle.Orb -> Orb(colors, fill)
                VisualStyle.Halo -> Halo(art, colors, fill)
                VisualStyle.Stars -> Stars(colors, fill)
                VisualStyle.Bars -> Bars(colors, fill)
                VisualStyle.Waves -> Waves(colors, fill)
            }
        }
        LookPicker(style, near, ::show, Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp))
    }
}

// look picker
@Composable
private fun LookPicker(style: VisualStyle, near: Boolean, onPick: (VisualStyle) -> Unit, modifier: Modifier) {
    val slot = 50.dp
    val line by animateDpAsState(slot * style.ordinal, spring(dampingRatio = 0.8f, stiffness = 400f), label = "lookLine")
    val shown by animateFloatAsState(if (near) 1f else 0.45f, tween(260), label = "lookPicker")
    Box(modifier.graphicsLayer { alpha = shown }) {
        Row {
            for (look in VisualStyle.entries) {
                val bright by animateFloatAsState(if (look == style) 1f else 0.6f, tween(260), label = "lookName")
                Text(
                    look.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp, textAlign = TextAlign.Center,
                    color = Color.White.copy(alpha = bright),
                    // text shadow
                    style = LocalTextStyle.current.copy(shadow = Shadow(Color.Black.copy(alpha = 0.7f), blurRadius = 8f)),
                    modifier = Modifier.width(slot).pointerHoverIcon(PointerIcon.Hand)
                        .clickable(interactionSource = null, indication = null, onClickLabel = "Show ${look.label}") { onPick(look) }
                        .padding(top = 6.dp, bottom = 9.dp),
                )
            }
        }
        Box(Modifier.align(Alignment.BottomStart).offset(x = line + (slot - 14.dp) / 2).size(14.dp, 2.dp).clip(CircleShape).background(Color.White))
    }
}

// stage colours
internal fun stageColors(art: Art?, color: Color): List<Color> {
    val palette = art?.palette.orEmpty()
    if (palette.size > 1) return palette
    val first = palette.firstOrNull() ?: color
    val grey = maxOf(first.red, first.green, first.blue) - minOf(first.red, first.green, first.blue) < 0.06f
    return listOf(first, if (grey) lerp(first, Color.White, 0.45f) else first.turned(32f))
}

// rotate hue
internal fun Color.turned(degrees: Float): Color {
    val max = maxOf(red, green, blue)
    val spread = max - minOf(red, green, blue)
    val hue = when {
        spread == 0f -> 0f
        max == red -> 60f * (((green - blue) / spread) % 6f)
        max == green -> 60f * ((blue - red) / spread + 2f)
        else -> 60f * ((red - green) / spread + 4f)
    }
    val saturation = if (max == 0f) 0f else spread / max
    return Color.hsv(((hue + degrees) % 360f + 360f) % 360f, saturation.coerceIn(0.35f, 0.85f), max.coerceAtLeast(0.8f))
}

// look clock
private class LookClock {
    var seconds = 0f
        private set
    private var last = 0L

    // advance
    fun tick(): Float {
        val now = System.nanoTime()
        val step = if (last == 0L) 0f else ((now - last) / 1e9f).coerceIn(0f, 0.1f)
        last = now
        seconds += step
        return step
    }
}

// stage bg
@Composable
private fun StageLight(colors: List<Color>, modifier: Modifier) {
    val clock = remember { LookClock() }
    Canvas(modifier) {
        val beat = Spectrum.stageBass()
        clock.tick()
        val t = clock.seconds
        drawRect(lerp(colors[0], Color.Black, 0.9f))
        val reach = size.maxDimension
        fun light(color: Color, x: Float, y: Float, strength: Float, radius: Float) {
            val at = Offset(size.width * x, size.height * y)
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = strength), color.copy(alpha = strength * 0.35f), Color.Transparent), at, radius), radius, at)
        }
        val kick = Spectrum.kick() // kick flare
        light(colors[0], 0.22f + 0.08f * sin(t * 0.21f), 0.2f + 0.06f * cos(t * 0.17f), 0.36f + 0.16f * beat + 0.35f * kick, reach * (0.8f + 0.1f * kick))
        light(colors[1], 0.82f + 0.06f * cos(t * 0.19f), 0.84f + 0.05f * sin(t * 0.23f), 0.26f + 0.12f * beat + 0.25f * kick, reach * 0.85f)
        drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)), center, reach * 0.78f))
    }
}

// glow line
private fun DrawScope.lightLine(path: Path, brush: Brush, width: Float, glow: Boolean, alpha: Float = 1f) {
    fun round(w: Float) = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
    if (glow) {
        drawPath(path, brush, alpha = 0.1f * alpha, style = round(width * 6f), blendMode = BlendMode.Plus)
        drawPath(path, brush, alpha = 0.22f * alpha, style = round(width * 2.6f), blendMode = BlendMode.Plus)
    }
    drawPath(path, brush, alpha = 0.95f * alpha, style = round(width))
    drawPath(path, Color.White, alpha = 0.45f * alpha, style = round(width * 0.4f), blendMode = BlendMode.Plus)
}

// smooth closed path
private fun Path.smoothLoop(xs: FloatArray, ys: FloatArray, count: Int) {
    reset()
    moveTo((xs[count - 1] + xs[0]) / 2, (ys[count - 1] + ys[0]) / 2)
    for (i in 0 until count) {
        val j = (i + 1) % count
        quadraticBezierTo(xs[i], ys[i], (xs[i] + xs[j]) / 2, (ys[i] + ys[j]) / 2)
    }
    close()
}

// smooth open path
private fun Path.smoothLine(xs: FloatArray, ys: FloatArray, count: Int) {
    reset()
    moveTo(xs[0], ys[0])
    for (i in 1 until count - 1) quadraticBezierTo(xs[i], ys[i], (xs[i] + xs[i + 1]) / 2, (ys[i] + ys[i + 1]) / 2)
    lineTo(xs[count - 1], ys[count - 1])
}

// interp values
private fun sampled(values: FloatArray, at: Float): Float {
    val i = at.toInt().coerceIn(0, values.size - 1)
    val j = min(i + 1, values.size - 1)
    val f = (at - i).coerceIn(0f, 1f)
    return values[i] * (1 - f) + values[j] * f
}

// cover circle
private fun DrawScope.coverCircle(image: ImageBitmap, hub: Offset, radius: Float) {
    val side = min(image.width, image.height)
    clipPath(Path().apply { addOval(Rect(hub, radius)) }) {
        drawImage(
            image, IntOffset((image.width - side) / 2, (image.height - side) / 2), IntSize(side, side),
            dstOffset = IntOffset((hub.x - radius).roundToInt(), (hub.y - radius).roundToInt()),
            dstSize = IntSize((radius * 2).roundToInt(), (radius * 2).roundToInt()),
            filterQuality = FilterQuality.Medium,
        )
    }
}

// vinyl, my favourite
@Composable
private fun Vinyl(art: Art?, colors: List<Color>, playing: Boolean, modifier: Modifier) {
    val clock = remember { LookClock() }
    val turn = remember { FloatArray(1) }
    val arm by animateFloatAsState(if (playing) 1f else 0f, tween(700, easing = FastOutSlowInEasing), label = "tonearm")
    Canvas(modifier) {
        val beat = Spectrum.bass()
        val step = clock.tick()
        if (playing) turn[0] = (turn[0] + step * 90f) % 360f
        val hub = center
        val record = size.minDimension * 0.38f
        // backlight
        val halo = record * (1.32f + 0.06f * beat)
        drawCircle(
            Brush.radialGradient(0.7f to colors[0].copy(alpha = 0.5f + 0.35f * beat), 0.86f to colors[1].copy(alpha = 0.16f), 1f to Color.Transparent, center = hub, radius = halo),
            halo, hub,
        )
        // vinyl grooves
        drawCircle(Color(0xFF0B0B0D), record, hub)
        var groove = record * 0.42f
        var k = 0
        while (groove < record * 0.97f) {
            drawCircle(Color.White.copy(alpha = if (k % 4 == 0) 0.075f else 0.03f), groove, hub, style = Stroke(1f))
            groove += record * 0.022f
            k++
        }
        drawCircle(
            Brush.sweepGradient(
                0f to Color.Transparent, 0.08f to Color.White.copy(alpha = 0.11f), 0.17f to Color.Transparent,
                0.5f to Color.Transparent, 0.58f to Color.White.copy(alpha = 0.08f), 0.67f to Color.Transparent, 1f to Color.Transparent,
                center = hub,
            ),
            record, hub,
        )
        drawCircle(Brush.sweepGradient(listOf(colors[0], colors[1], colors[0]), hub), record, hub, alpha = 0.6f, style = Stroke(1.5.dp.toPx()))
        val label = record * 0.36f
        rotate(turn[0], hub) {
            if (art != null) coverCircle(art.image, hub, label)
            else drawCircle(Brush.linearGradient(listOf(colors[0], colors[1]), hub - Offset(label, label), hub + Offset(label, label)), label, hub)
        }
        drawCircle(Color.Black.copy(alpha = 0.35f), label, hub, style = Stroke(label * 0.05f))
        drawCircle(Color(0xFF16161A), record * 0.035f, hub)
        drawCircle(Color.White.copy(alpha = 0.35f), record * 0.035f, hub, style = Stroke(1f))
        tonearm(hub, record, arm)
    }
}

// tonearm, took way too long
private fun DrawScope.tonearm(hub: Offset, record: Float, down: Float) {
    val pivot = hub + Offset(record * 0.98f, -record * 0.98f)
    val degrees = 83f + 25f * down
    val way = Offset(cos(degrees * PI.toFloat() / 180f), sin(degrees * PI.toFloat() / 180f))
    val needle = pivot + way * (record * 0.8f)
    val width = record * 0.035f
    val lift = Offset(-width, width * 1.5f) // shadow
    drawLine(Color.Black.copy(alpha = 0.35f), pivot + lift, needle + lift, width * 1.2f, StrokeCap.Round)
    drawLine(Brush.linearGradient(listOf(Color(0xFFEDEDF2), Color(0xFF9A9AA3)), pivot, needle), pivot - way * (record * 0.16f), needle, width, StrokeCap.Round)
    drawLine(Color(0xFF55555C), pivot - way * (record * 0.2f), pivot - way * (record * 0.11f), width * 2.2f, StrokeCap.Round) // counterweight
    val head = (degrees + 28f) * PI.toFloat() / 180f // headshell
    drawLine(Color(0xFFD8D8DE), needle, needle + Offset(cos(head), sin(head)) * (record * 0.13f), width * 1.9f, StrokeCap.Round)
    drawCircle(Color(0xFF2A2A30), record * 0.085f, pivot)
    drawCircle(Brush.radialGradient(listOf(Color(0xFFBDBDC6), Color(0xFF55555C)), pivot, record * 0.055f), record * 0.055f, pivot)
}

// orb
@Composable
private fun Orb(colors: List<Color>, modifier: Modifier) {
    val lighter = !Motion.effects.visualGlow
    val points = if (lighter) 48 else 72
    val clock = remember { LookClock() }
    val xs = remember(points) { FloatArray(points) }
    val ys = remember(points) { FloatArray(points) }
    val levels = remember { FloatArray(24) }
    val ripples = remember { FloatArray(4) { -9f } } // ripple times
    val kick = remember { FloatArray(2) } // last bass
    val outline = remember { Path() }
    Canvas(modifier) {
        val beat = Spectrum.bass()
        clock.tick()
        val t = clock.seconds
        val side = size.minDimension
        val hub = center
        for (i in levels.indices) levels[i] = Spectrum.band(i, levels.size)
        if (beat > 0.45f && beat - kick[0] > 0.08f && t - kick[1] > 0.3f) { // kick
            ripples[ripples.indices.minBy { ripples[it] }] = t
            kick[1] = t
        }
        kick[0] = beat
        val core = side * 0.15f * (1f + 0.25f * beat)
        for (start in ripples) {
            val age = (t - start) / 1.6f
            if (age !in 0f..1f) continue
            val fade = (1f - age) * (1f - age)
            drawCircle(colors[1], core * 1.5f + side * 0.32f * age, hub, alpha = 0.45f * fade, style = Stroke((1.5f + 3f * fade).dp.toPx()), blendMode = BlendMode.Plus)
        }
        drawCircle(
            Brush.radialGradient(0f to Color.White.copy(alpha = 0.95f), 0.22f to colors[0].copy(alpha = 0.9f), 0.55f to colors[0].copy(alpha = 0.28f), 1f to Color.Transparent, center = hub, radius = core * 2.4f),
            core * 2.4f, hub,
        )
        val brush = Brush.sweepGradient(listOf(colors[0], colors[1], colors[0]), hub)
        for (layer in 0..1) {
            val base = core * (if (layer == 0) 1.45f else 1.25f)
            val reach = side * (if (layer == 0) 0.17f else 0.1f)
            val spin = t * (if (layer == 0) 0.18f else -0.26f)
            val half = points / 2
            for (i in 0 until points) {
                // mirrored
                val level = sampled(levels, (if (i < half) i else points - 1 - i).toFloat() / half * (levels.size - 1))
                val wobble = sin(i * 6f * PI.toFloat() / points + t * 0.9f + layer * 2f) * side * 0.008f
                val angle = PI.toFloat() / 2 + 2f * PI.toFloat() * i / points + spin
                val radius = base + reach * level + wobble
                xs[i] = hub.x + cos(angle) * radius
                ys[i] = hub.y + sin(angle) * radius
            }
            outline.smoothLoop(xs, ys, points)
            lightLine(outline, brush, (if (layer == 0) 2.2f else 1.4f).dp.toPx(), glow = !lighter, alpha = if (layer == 0) 1f else 0.7f)
        }
    }
}

// halo
@Composable
private fun Halo(art: Art?, colors: List<Color>, modifier: Modifier) {
    val lighter = !Motion.effects.visualGlow
    val bars = if (lighter) 64 else 96
    val levels = remember(bars) { FloatArray(bars / 2) }
    Canvas(modifier) {
        val beat = Spectrum.bass()
        val side = size.minDimension
        val hub = center
        val half = bars / 2
        for (i in 0 until half) levels[i] = Spectrum.band(i, half)
        val inner = side * 0.285f
        val reach = side * 0.16f
        val brush = Brush.sweepGradient(listOf(colors[0], colors[1], colors[0]), hub)
        val width = max(1.5.dp.toPx(), side * 0.006f)
        drawCircle(Brush.radialGradient(listOf(colors[0].copy(alpha = 0.35f + 0.3f * beat), Color.Transparent), hub, inner * 1.6f), inner * 1.6f, hub)
        for (i in 0 until bars) {
            val k = if (i < half) i else bars - 1 - i
            val level = (levels[max(k - 1, 0)] + 2 * levels[k] + levels[min(k + 1, half - 1)]) / 4f
            val angle = PI.toFloat() / 2 + 2 * PI.toFloat() * (i + 0.5f) / bars
            val way = Offset(cos(angle), sin(angle))
            val from = hub + way * inner
            val to = hub + way * (inner + width + reach * level)
            if (!lighter) drawLine(brush, from, to, width * 3f, StrokeCap.Round, alpha = 0.16f, blendMode = BlendMode.Plus)
            drawLine(brush, from, to, width, StrokeCap.Round)
        }
        val cover = side * 0.25f * (1f + 0.03f * beat)
        if (art != null) coverCircle(art.image, hub, cover)
        else drawCircle(Brush.linearGradient(listOf(colors[0], colors[1]), hub - Offset(cover, cover), hub + Offset(cover, cover)), cover, hub)
        drawCircle(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent), hub - Offset(cover, cover), hub), cover, hub)
        drawCircle(brush, cover, hub, alpha = 0.85f, style = Stroke(1.5.dp.toPx()))
    }
}

// stars
@Composable
private fun Stars(colors: List<Color>, modifier: Modifier) {
    val lighter = !Motion.effects.visualGlow
    val count = if (lighter) 80 else 150
    val clock = remember { LookClock() }
    val angles = remember(count) { FloatArray(count) { Random.nextFloat() * 2 * PI.toFloat() } }
    val depths = remember(count) { FloatArray(count) { Random.nextFloat() } } // 0 center 1 edge
    val tints = remember(colors) { colors.map { lerp(Color.White, it, 0.22f) } }
    val usual = remember { FloatArray(1) { -1f } } // avg bass, -1 till known
    Canvas(modifier) {
        val beat = Spectrum.bass()
        val step = clock.tick()
        val t = clock.seconds
        val side = size.minDimension
        val nebula = side * (0.36f + 0.08f * beat)
        drawCircle(
            Brush.radialGradient(listOf(colors[0].copy(alpha = 0.32f + 0.3f * beat), colors[1].copy(alpha = 0.08f), Color.Transparent), center, nebula),
            nebula, center,
        )
        val reach = size.maxDimension * 0.72f
        // warp on kicks only
        if (usual[0] < 0f) { if (beat > 0.05f) usual[0] = beat } else usual[0] += (beat - usual[0]) * min(1f, step / 1.2f) // from first sound
        val surge = if (usual[0] < 0f) 0f else ((beat - usual[0] - 0.05f) / 0.3f).coerceIn(0f, 1f).let { it * it }
        val speed = 0.12f + 0.3f * max(usual[0], 0f) + 1.4f * surge // never below rest pace or the stars fly backwards into the middle and vanish lmao
        val unit = 1.dp.toPx()
        for (i in 0 until count) {
            depths[i] += step * speed * (0.35f + depths[i]) // faster when close
            if (depths[i] > 1f) {
                depths[i] = 0.03f + Random.nextFloat() * 0.05f
                angles[i] = Random.nextFloat() * 2 * PI.toFloat()
            }
            val depth = depths[i]
            val way = Offset(cos(angles[i]), sin(angles[i]))
            val far = depth * depth * reach // squared for fake perspective, looks legit
            val trail = far * 0.32f * surge // streak on surge
            val radius = unit * (0.5f + 1.8f * depth)
            val twinkle = if (lighter) 1f else 0.7f + 0.3f * sin(t * 4f + i * 1.7f)
            val alpha = ((depth - 0.04f) * 2.2f).coerceIn(0f, 1f) * twinkle // spawn faint
            val tip = center + way * far
            val tint = tints[i % tints.size]
            if (trail < radius * 1.5f) drawCircle(tint, radius, tip, alpha = alpha)
            else drawLine(tint, center + way * (far - trail), tip, strokeWidth = radius * 2f, cap = StrokeCap.Round, alpha = alpha)
        }
    }
}

// no cover: kiku logo on a blue night sky. the playing song gets stars behind it, flying w/ the beat
@Composable
fun NoCoverArt(
    modifier: Modifier,
    live: Boolean,
    moving: Boolean = live && Player.isPlaying && Motion.effects.beatGlow > 0f,
    logo: Modifier = Modifier.fillMaxWidth(0.32f),
    middle: Modifier = Modifier.fillMaxSize(),
) {
    // logo + stars share a middle. the taskbar one sits right of its buttons, the stars were flying out of thin air beside the logo
    Box(modifier.background(NightSky), contentAlignment = Alignment.CenterEnd) {
        Box(middle, contentAlignment = Alignment.Center) {
            if (moving) Stars(Tint.Night, Modifier.fillMaxSize()) else if (live) StillStars(Modifier.fillMaxSize())
            LogoMark(logo)
        }
    }
}

internal val NightSky = Brush.linearGradient(listOf(Color(0xFF0E2266), Color(0xFF050A1F)))

// fixed sky for thumbnails, no clock, costs nothing
private val SKY = Random(7).let { r -> List(48) { floatArrayOf(r.nextFloat(), r.nextFloat(), r.nextFloat()) } }

@Composable
private fun StillStars(modifier: Modifier) {
    Canvas(modifier) {
        val glow = size.minDimension * 0.62f
        drawCircle(Brush.radialGradient(listOf(Tint.Night[1].copy(alpha = 0.32f), Color.Transparent), center, glow), glow, center)
        val unit = size.minDimension / 100f
        for ((x, y, z) in SKY) drawCircle(lerp(Tint.Night[0], Color.White, z), unit * (0.3f + 1.2f * z * z), Offset(x * size.width, y * size.height), alpha = 0.3f + 0.7f * z)
    }
}

// bars
@Composable
private fun Bars(colors: List<Color>, modifier: Modifier) {
    val lighter = !Motion.effects.visualGlow
    val count = if (lighter) 28 else 40
    val clock = remember { LookClock() }
    val raw = remember(count) { FloatArray(count) }
    val peaks = remember(count) { FloatArray(count) }
    Canvas(modifier) {
        val step = clock.tick()
        for (i in 0 until count) raw[i] = Spectrum.band(i, count)
        val floor = size.height * 0.64f
        val tallest = size.height * 0.5f
        val left = size.width * 0.05f
        val slot = (size.width - 2 * left) / count
        val width = slot * 0.62f
        val body = Brush.verticalGradient(listOf(lerp(colors[1], Color.White, 0.35f), colors[1], colors[0]), floor - tallest, floor)
        val mirror = Brush.verticalGradient(listOf(colors[0].copy(alpha = 0.32f), Color.Transparent), floor, floor + tallest * 0.45f)
        drawLine(Color.White.copy(alpha = 0.12f), Offset(left, floor + 1), Offset(size.width - left, floor + 1), 1f)
        for (i in 0 until count) {
            val level = (raw[max(i - 1, 0)] + 2 * raw[i] + raw[min(i + 1, count - 1)]) / 4f
            val height = max(width, tallest * level)
            val x = left + slot * i + (slot - width) / 2
            if (!lighter) {
                drawRoundRect(body, Offset(x - width * 0.6f, floor - height - width * 0.3f), Size(width * 2.2f, height + width * 0.3f), CornerRadius(width), alpha = 0.12f, blendMode = BlendMode.Plus)
            }
            drawRoundRect(body, Offset(x, floor - height), Size(width, height), CornerRadius(width / 2))
            drawRoundRect(mirror, Offset(x, floor + 3f), Size(width, height * 0.45f), CornerRadius(width / 2))
            peaks[i] = max(peaks[i] - step * 0.45f, level)
            drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(x, floor - tallest * peaks[i] - width * 0.9f), Size(width, width * 0.45f), CornerRadius(width * 0.22f))
        }
    }
}

// waves
@Composable
private fun Waves(colors: List<Color>, modifier: Modifier) {
    val lighter = !Motion.effects.visualGlow
    val ribbons = if (lighter) 3 else 4
    val points = if (lighter) 40 else 64
    val clock = remember { LookClock() }
    val phases = remember { FloatArray(4) }
    val xs = remember(points) { FloatArray(points) }
    val ys = remember(points) { FloatArray(points) }
    val line = remember { Path() }
    Canvas(modifier) {
        val beat = Spectrum.bass()
        val step = clock.tick()
        val middle = size.height * 0.5f
        val side = size.minDimension
        for (k in 0 until ribbons) {
            var level = 0f // band share
            for (b in 0 until 4) level = max(level, Spectrum.band(k * 4 + b, 16))
            phases[k] += step * (1.1f + 0.5f * k) * (0.5f + 2.2f * beat) * (if (k % 2 == 0) 1f else -1f)
            val amplitude = side * 0.26f * (0.12f + level) * (1f - 0.12f * k)
            val waves = 1.3f + 0.45f * k
            for (i in 0 until points) {
                val x = i / (points - 1f)
                val taper = sin(PI.toFloat() * x).coerceAtLeast(0f).pow(1.6f) // sin(π) is a hair below 0 → pow = NaN → whole path gone. DONT remove the coerce, i lost hours to this shit
                xs[i] = size.width * x
                ys[i] = middle + taper * amplitude * (sin(2 * PI.toFloat() * waves * x + phases[k]) + 0.35f * sin(2 * PI.toFloat() * waves * 2.1f * x - phases[k] * 1.3f + k))
            }
            line.smoothLine(xs, ys, points)
            val a = colors[k % colors.size]
            val b = colors[(k + 1) % colors.size]
            lightLine(line, Brush.horizontalGradient(listOf(b.copy(alpha = 0f), a, b, a.copy(alpha = 0f))), (2.4f - 0.35f * k).dp.toPx(), glow = !lighter, alpha = 1f - 0.15f * k)
        }
    }
}
