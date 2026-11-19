package com.kiku.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild
import kotlin.math.roundToInt

val Bg = Color(0xFF0D0D0F) // the logo's panel colour
/** The colour of what's playing, for words, icons and buttons. See [Tint]. */
val Accent: Color get() = Tint.accent
/** The accent as a gradient, for what has room to show one: buttons, the open page, the chosen chip. */
val AccentBrush: Brush get() = Tint.brush
val Subtle = Color(0xFFA7A7AD)
val Danger = Color(0xFFE5484D)
/** Red for words on Kiku's dark cards, where [Danger] is too dark to read easily. */
val DangerText = Color(0xFFFF6B6B)
val SheetBg = Color(0xFF1A1A20)

fun Color.darken(f: Float) = lerp(this, Color.Black, f)

/** The colour [at] (0 to 1) along a gradient through these colours. */
fun List<Color>.colorAt(at: Float): Color {
    if (size == 1) return first()
    val x = at.coerceIn(0f, 1f) * (size - 1)
    val i = x.toInt().coerceAtMost(size - 2)
    return lerp(this[i], this[i + 1], x - i)
}

private fun Color.hsb(): FloatArray = java.awt.Color.RGBtoHSB((red * 255).roundToInt(), (green * 255).roundToInt(), (blue * 255).roundToInt(), null)

/**
 * Kiku's colours follow the song playing: its cover's own colours, a rainbow for a song with no cover (Kiku's logo
 * stands in for it), and black, white and grey while nothing plays or the cover has no colour of its own.
 */
object Tint {
    val Plain = listOf(Color(0xFFF4F4F6), Color(0xFFA4A4AD), Color(0xFF4E4E57))
    val Rainbow = listOf(Color(0xFFFF5E7E), Color(0xFFFFA94D), Color(0xFFFFE066), Color(0xFF69DB7C), Color(0xFF4DABF7), Color(0xFFB197FC))

    /** The colours gradients run through, the cover's main one first. */
    var colors by mutableStateOf(Plain); private set
    var accent by mutableStateOf(Plain[0]); private set
    var brush: Brush by mutableStateOf(Brush.linearGradient(Plain.take(2))); private set

    /** The person's own colour, a point on the colour wheel (0 to 1) kept whatever plays; null takes it from the music. */
    var ownHue by mutableStateOf(Store.ownHue); private set
    private var playing: Song? = null
    private var cover: Art? = null

    /** As each song starts. Until the new cover has loaded, the last song's colours stay, rather than flashing. */
    suspend fun follow(song: Song?) {
        cover = song?.let { ArtStore.load(it.path, 512) }
        playing = song
        show()
    }

    /** A colour of the person's own from Settings, or null for the music's again. [save] is false while a slider moves. */
    fun choose(hue: Float?, save: Boolean = true) {
        ownHue = hue
        Store.ownHue = hue
        if (save) Store.save()
        show()
    }

    private fun show() {
        val own = ownHue
        val art = cover
        val next = when {
            own != null -> listOf(hueColor(own), hueColor((own + 0.07f) % 1f))
            playing == null -> Plain
            art == null -> Rainbow
            else -> gradientOf(art.color, art.palette)
        }
        colors = next
        accent = when {
            own != null -> readable(next[0])
            art != null && next !== Plain -> readable(art.color)
            else -> Plain[0]
        }
        brush = Brush.linearGradient(
            when {
                next === Rainbow -> Rainbow
                next === Plain -> Plain.take(2)
                else -> listOf(accent, readable(next[1]))
            }
        )
    }

    /** A cover's colours to run a gradient through. A cover of one colour runs into its neighbour on the colour wheel. */
    internal fun gradientOf(color: Color, palette: List<Color>): List<Color> {
        val (_, saturation, brightness) = color.hsb()
        if (saturation < 0.2f || brightness < 0.12f) return Plain // no colour of its own: black, white and grey
        if (palette.size > 1) return palette
        val (hue, s, b) = palette.first().hsb()
        return listOf(palette.first(), Color.hsv((hue * 360f + 25f) % 360f, s, b * 0.8f))
    }

    /** [color]'s hue, made light enough to read on Kiku's dark pages and to carry black words on it. */
    internal fun readable(color: Color): Color {
        val (hue, s, _) = color.hsb()
        var saturation = s.coerceIn(0.3f, 0.75f)
        while (true) {
            val next = Color.hsv(hue * 360f, saturation, 1f)
            if (next.luminance() >= 0.3f || saturation <= 0.2f) return next
            saturation -= 0.05f // a deep blue or red only gets light enough paler
        }
    }
}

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
 * What the glass above blurs. With the blur off in Settings, the content isn't recorded a second time for it.
 */
fun Modifier.glassSource(state: HazeState): Modifier = if (Motion.effects.glassBlur) haze(state) else this

/**
 * Liquid glass: a see-through surface with a bright rim and a soft sheen along its top, so it reads as curved glass
 * catching the light. Given a [state] it also blurs what's behind it.
 */
fun Modifier.liquidGlass(shape: Shape, state: HazeState? = null, tint: Color = Color.White.copy(alpha = 0.07f)): Modifier =
    clip(shape)
        .then(
            if (state == null || !Motion.effects.glassBlur) Modifier.background(tint) // the blur off in Settings: see-through, without it
            else Modifier.hazeChild(state, HazeStyle(backgroundColor = Bg, tints = listOf(HazeTint(tint)), blurRadius = 28.dp, noiseFactor = 0.05f))
        )
        .drawBehind { drawRect(Sheen) }
        .border(1.dp, Rim, shape)

/**
 * Apple-style squish on press instead of a ripple, and the hand pointer a desktop expects. Reached with Tab, it shows
 * a white ring, so people using the keyboard can see where they are.
 */
@Composable
fun Modifier.bounceClick(onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    // A click focuses the button too, which left the ring on whatever was clicked last; only the keyboard's focus shows it.
    var clicked by remember { mutableStateOf(false) }
    LaunchedEffect(focused) { if (!focused) clicked = false }
    val scale by animateFloatAsState(if (pressed) 0.93f else if (hovered) 1.03f else 1f, spring(dampingRatio = 0.5f, stiffness = 600f), label = "press")
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) clicked = true
            }
        }
        .drawWithContent {
            drawContent()
            if (focused && !clicked) {
                val inset = 1.dp.toPx()
                drawRoundRect(
                    Color.White,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - 2 * inset, size.height - 2 * inset),
                    cornerRadius = CornerRadius(minOf(size.minDimension / 2, 14.dp.toPx())),
                    style = Stroke(2.dp.toPx()),
                )
            }
        }
        .pointerHoverIcon(PointerIcon.Hand)
        .clickable(interactionSource = source, indication = null, onClick = onClick)
}

@Composable
fun PillButton(label: String, icon: ImageVector, bg: Color, fg: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        // The accent paints as its gradient: the cover's colours, or the rainbow for a song without one.
        modifier.bounceClick(onClick).height(44.dp).clip(RoundedCornerShape(14.dp)).then(if (bg == Accent) Modifier.background(AccentBrush) else Modifier.background(bg))
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = fg)
        Spacer(Modifier.width(6.dp))
        Text(label, color = fg, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }
}

@Composable
fun GlassPill(label: String, icon: ImageVector, modifier: Modifier = Modifier, state: HazeState? = null, onClick: () -> Unit) {
    Row(
        modifier.bounceClick(onClick).height(44.dp).liquidGlass(RoundedCornerShape(14.dp), state).padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null)
        Spacer(Modifier.width(6.dp))
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }
}

@Composable
fun GlassChip(label: String, selected: Boolean, count: Int? = null, onClick: () -> Unit) {
    val on by animateFloatAsState(if (selected) 1f else 0f, tween(220), label = "chip")
    Row(
        Modifier.bounceClick(onClick).height(36.dp)
            .liquidGlass(RoundedCornerShape(12.dp))
            .drawBehind { drawRect(AccentBrush, alpha = on) }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = lerp(Color.White, Color.Black, on), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        if (count != null) {
            Spacer(Modifier.width(6.dp))
            Text("$count", color = lerp(Subtle, Color.Black.copy(alpha = 0.6f), on), fontSize = 12.sp)
        }
    }
}

/** A round glass button with an icon, for the player's controls. */
@Composable
fun RoundButton(icon: ImageVector, label: String, size: Int = 40, tint: Color = Color.White, glass: HazeState? = null, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).bounceClick(onClick).liquidGlass(RoundedCornerShape(50), glass),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size((size * 0.55f).dp), tint = tint) }
}

@Composable
fun PlayPauseIcon(isPlaying: Boolean, modifier: Modifier = Modifier, tint: Color = Color.White) {
    AnimatedContent(
        isPlaying,
        transitionSpec = { (scaleIn(initialScale = 0.6f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.6f) + fadeOut()) },
        label = "playPause",
    ) { playing ->
        Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play", modifier, tint = tint)
    }
}

/** The cover, or when a song has none: a live visualizer if it's the song playing ([live]), otherwise Kiku's mark in the rainbow. */
@Composable
fun ArtImage(art: Art?, modifier: Modifier = Modifier, live: Boolean = false) {
    Crossfade(art, modifier, animationSpec = tween(450), label = "art") { a ->
        when {
            a != null -> Image(a.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            live -> SpectrumArt(Modifier.fillMaxSize(), still = Motion.effects.beatGlow == 0f)
            else -> Box(
                Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2C2C33), Color(0xFF141417)))),
                contentAlignment = Alignment.Center,
            ) {
                LogoMark(Modifier.fillMaxWidth(0.4f), colors = Tint.Rainbow)
            }
        }
    }
}

val PageEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/** How one page hands over to the next: a quick fade, and a small slide that shows which way you went. */
fun pageTransition(forward: Boolean): ContentTransform {
    val way = if (forward) 1 else -1
    return (fadeIn(tween(220, delayMillis = 90)) + slideInHorizontally(tween(360, easing = PageEasing)) { way * it / 12 }) togetherWith
        (fadeOut(tween(90)) + slideOutHorizontally(tween(360, easing = PageEasing)) { -way * it / 12 })
}

/** When the song changes, its name slides and fades across instead of snapping. */
@Composable
fun SongChange(song: Song, modifier: Modifier = Modifier, content: @Composable (Song) -> Unit) {
    AnimatedContent(
        song,
        modifier,
        transitionSpec = {
            (fadeIn(tween(300, delayMillis = 80)) + slideInVertically(tween(380, easing = PageEasing)) { it / 3 }) togetherWith
                (fadeOut(tween(140)) + slideOutVertically(tween(260)) { -it / 3 })
        },
        contentAlignment = Alignment.CenterStart,
        label = "songChange",
        contentKey = { it.path },
    ) { content(it) }
}

@Composable
fun SearchField(query: String, placeholder: String, modifier: Modifier = Modifier, onSubmit: (() -> Unit)? = null, onChange: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val glow by animateFloatAsState(if (focused) 1f else 0f, tween(240), label = "searchGlow")
    Row(
        modifier.height(44.dp).liquidGlass(RoundedCornerShape(14.dp))
            .border(1.5.dp, Accent.copy(alpha = 0.75f * glow), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = lerp(Subtle, Accent, glow), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            androidx.compose.animation.AnimatedVisibility(query.isEmpty(), enter = fadeIn(tween(180)), exit = fadeOut(tween(120))) {
                Text(placeholder, color = Subtle, fontSize = 14.sp)
            }
            BasicTextField(
                query, onChange,
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                cursorBrush = SolidColor(Accent),
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.onPreviewKeyEvent {
                    val enter = onSubmit != null && it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.NumPadEnter)
                    if (enter) onSubmit?.invoke()
                    enter
                },
            )
        }
        androidx.compose.animation.AnimatedVisibility(query.isNotEmpty(), enter = fadeIn() + scaleIn(initialScale = 0.6f), exit = fadeOut() + scaleOut(targetScale = 0.6f)) {
            Icon(Icons.Rounded.Close, "Clear search", Modifier.size(18.dp).bounceClick { onChange("") }, tint = Subtle)
        }
    }
}

/** An order to sort by, as one small dropdown, so the list starts sooner than under a row of chips. */
@Composable
fun <T> SortMenu(selected: T, options: List<T>, label: (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.bounceClick { open = true }.height(44.dp).liquidGlass(RoundedCornerShape(14.dp)).padding(start = 12.dp, end = 6.dp)
                .semantics { contentDescription = "Sort by ${label(selected)}" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Rounded.Sort, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label(selected), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            Icon(Icons.Rounded.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }, containerColor = SheetBg, shape = RoundedCornerShape(14.dp)) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(label(option), fontWeight = if (option == selected) FontWeight.Bold else FontWeight.Normal) },
                    trailingIcon = { if (option == selected) Icon(Icons.Rounded.Check, null, tint = Accent) },
                    onClick = {
                        open = false
                        onPick(option)
                    },
                )
            }
        }
    }
}

/** A grey stand-in, shaped like what's loading, that pulses gently (or sits still when Windows asks for fewer animations). */
@Composable
fun Skeleton(modifier: Modifier, shape: Shape = RoundedCornerShape(6.dp)) {
    val alpha = if (Motion.calm) 0.08f else {
        rememberInfiniteTransition(label = "skeleton").animateFloat(0.05f, 0.13f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "pulse").value
    }
    Box(modifier.clip(shape).background(Color.White.copy(alpha = alpha)))
}

@Composable
fun EmptyState(message: String, icon: ImageVector) {
    Column(Modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = Subtle, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(16.dp))
        Text(message, color = Subtle, textAlign = TextAlign.Center, fontSize = 15.sp)
    }
}

/**
 * The colours of what's playing wash down from the top, and glow from there with the beat: it swells and brightens on
 * every kick and settles between them, as strongly as Settings' beat glow says.
 */
@Composable
fun AppBackground() {
    Crossfade(Tint.colors, Modifier.fillMaxSize(), animationSpec = tween(900), label = "wash") { colors ->
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.horizontalGradient(colors.map { it.darken(0.55f) }))
            drawRect(Brush.verticalGradient(0f to Bg.copy(alpha = 0f), 0.55f to Bg))
        }
    }
    val color = Tint.colors.first()
    val strength = Motion.effects.beatGlow
    if (strength > 0f) Canvas(Modifier.fillMaxSize()) {
        val beat = Spectrum.bass() // the bass line's swell
        val kick = Spectrum.kick() // and a flare on every kick
        val hub = androidx.compose.ui.geometry.Offset(size.width / 2, 0f)
        val radius = size.width * (0.55f + 0.2f * beat + 0.25f * kick)
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = strength * (0.08f + 0.3f * beat + 0.55f * kick)), Color.Transparent), hub, radius), radius, hub)
    }
}
