package com.kiku.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.DpOffset
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Where the song is, updated every frame for whoever draws it. */
@Composable
internal fun rememberPosition(): State<Long> = produceState(Player.positionMs) {
    while (true) withFrameNanos { value = Player.positionMs }
}

// ---------- The bar along the bottom ----------

@Composable
fun PlayerBar(song: Song, art: Art?, color: Color, glass: HazeState) {
    var showSound by remember { mutableStateOf(false) }
    val position = rememberPosition()
    Box(
        Modifier.padding(12.dp).fillMaxWidth().height(80.dp)
            .liquidGlass(RoundedCornerShape(22.dp), glass, tint = color.darken(0.45f).copy(alpha = 0.55f)),
    ) {
        SpectrumBars(Modifier.fillMaxSize(), bars = SPECTRUM_BANDS, brush = SolidColor(Color.White.copy(alpha = 0.07f)))
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                ArtImage(art, Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)).bounceClick { AppUi.showPlayer = true }, live = true)
                Spacer(Modifier.width(12.dp))
                SongChange(song, Modifier.weight(1f, fill = false)) { shown ->
                    Column {
                        Text(shown.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.basicMarquee())
                        Text(shown.artist, fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.width(10.dp))
                Heart(song, 20)
            }
            Column(Modifier.weight(1.3f), horizontalAlignment = Alignment.CenterHorizontally) {
                Controls(compact = true)
                if (song.online?.live == true) LiveBar(compact = true) else SeekBar(position, Player.durationMs, compact = true)
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                VolumeControl()
                Spacer(Modifier.width(4.dp))
                IconLabel(Icons.Rounded.Equalizer, "Sound") { showSound = true }
                IconLabel(Icons.Rounded.PictureInPictureAlt, "Mini player") { AppUi.miniPlayer() }
                Spacer(Modifier.width(2.dp))
                IconLabel(Icons.Rounded.KeyboardArrowUp, "Open the player") { AppUi.showPlayer = true }
            }
        }
    }
    if (showSound) SoundDialog { showSound = false }
}

/** Whether icon buttons say what they do when the pointer rests on them. Off in small windows, which would cut the hint off. */
internal val LocalTooltips = staticCompositionLocalOf { true }

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun IconLabel(icon: ImageVector, label: String, tint: Color = Color.White, onClick: () -> Unit) {
    val button = @Composable { Icon(icon, label, Modifier.size(40.dp).clip(CircleShape).bounceClick(onClick).padding(8.dp), tint = tint) }
    if (!LocalTooltips.current) return button()
    TooltipArea(
        tooltip = {
            Text(
                label, fontSize = 12.sp, color = Color.White,
                modifier = Modifier.shadow(6.dp, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp)).background(Color(0xFF2A2A31)).padding(horizontal = 10.dp, vertical = 5.dp),
            )
        },
        delayMillis = 500,
        tooltipPlacement = TooltipPlacement.ComponentRect(anchor = Alignment.TopCenter, alignment = Alignment.TopCenter, offset = DpOffset(0.dp, (-6).dp)),
    ) { button() }
}

@Composable
private fun Heart(song: Song, size: Int) {
    if (song.passing) return // only heard from Online, not in the library, so there's nothing to keep
    val liked = UserLibrary.isLiked(song)
    val pop by animateFloatAsState(if (liked) 1f else 0.82f, spring(dampingRatio = 0.4f, stiffness = 500f), label = "heart")
    Icon(
        if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
        if (liked) "Remove from Liked songs" else "Like",
        Modifier.size((size + 16).dp).clip(CircleShape).bounceClick { UserLibrary.toggleLiked(song) }.padding(8.dp).graphicsLayer { scaleX = pop; scaleY = pop },
        tint = if (liked) Accent else Color.White,
    )
}

/** Shuffle, back, play, next and repeat. */
@Composable
internal fun Controls(compact: Boolean) {
    val big = if (compact) 38 else 64
    Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 22.dp), verticalAlignment = Alignment.CenterVertically) {
        IconLabel(Icons.Rounded.Shuffle, "Shuffle", if (Player.shuffle) Accent else Color.White.copy(alpha = 0.7f)) { Player.toggleShuffle() }
        IconLabel(Icons.Rounded.SkipPrevious, "Previous") { Player.previous() }
        Box(
            Modifier.size(big.dp).bounceClick { Player.toggle() }.clip(CircleShape).background(Color.White),
            contentAlignment = Alignment.Center,
        ) { PlayPauseIcon(Player.isPlaying, Modifier.size((big * 0.6f).dp), tint = Color.Black) }
        IconLabel(Icons.Rounded.SkipNext, "Next") { Player.next() }
        IconLabel(
            if (Player.repeat == Repeat.One) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Repeat",
            if (Player.repeat == Repeat.Off) Color.White.copy(alpha = 0.7f) else Accent,
        ) { Player.cycleRepeat() }
    }
}

// ---------- The full player ----------

private enum class PlayerView { Cover, Visual }

@Composable
fun NowPlayingScreen(song: Song, art: Art?, color: Color) {
    var stage by remember { mutableStateOf(PlayerView.Cover) }
    var showSound by remember { mutableStateOf(false) }
    val position = rememberPosition()
    val glass = remember { HazeState() }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) { // nothing reaches the library underneath
        Box(Modifier.fillMaxSize().haze(glass).background(Brush.verticalGradient(listOf(color.darken(0.15f), color.darken(0.6f), Bg)))) {
            AmbientArt(art)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(0.15f), Color.Black.copy(0.6f)))))
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.Rounded.KeyboardArrowDown, "Close player", 44, glass = glass) { AppUi.showPlayer = false }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("PLAYING FROM", fontSize = 11.sp, letterSpacing = 1.6.sp, color = Color.White.copy(0.7f))
                    Text(song.online?.source ?: if (song.arriving != null) "Online" else "Your Library", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Heart(song, 24)
            }
            Row(Modifier.weight(1f).padding(vertical = 24.dp)) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    val side = minOf(maxWidth, maxHeight)
                    AnimatedContent(stage, transitionSpec = { (fadeIn(tween(400, 90)) + scaleIn(tween(450), 0.96f)) togetherWith fadeOut(tween(200)) }, label = "stage") { shown ->
                        when (shown) {
                            PlayerView.Visual -> VisualizerStage(art, color, Player.isPlaying, Modifier.size(side))
                            PlayerView.Cover -> Box(Modifier.size(side), contentAlignment = Alignment.Center) {
                                val scale by animateFloatAsState(if (Player.isPlaying) 1f else 0.86f, spring(dampingRatio = 0.62f, stiffness = 220f), label = "artScale")
                                if (!Motion.calm) Canvas(Modifier.fillMaxSize()) { // a soft glow that swells with the bass
                                    val beat = Spectrum.bass()
                                    if (beat > 0.02f) {
                                        val radius = size.minDimension * (0.62f + 0.14f * beat)
                                        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.25f + 0.5f * beat), Color.Transparent), center, radius), radius)
                                    }
                                }
                                ArtImage(
                                    art,
                                    Modifier.fillMaxSize(0.9f)
                                        .graphicsLayer {
                                            val pulse = scale * (1f + if (Motion.calm) 0f else Spectrum.bass() * 0.025f) // the cover breathes with the beat
                                            scaleX = pulse
                                            scaleY = pulse
                                        }
                                        .shadow(30.dp, RoundedCornerShape(18.dp))
                                        .clip(RoundedCornerShape(18.dp)),
                                    live = true,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.width(48.dp))
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    SongChange(song) { TitleText(it) }
                    Spacer(Modifier.height(12.dp))
                    if (song.online?.live == true) LiveNote(Modifier.weight(1f)) else LyricsView(song, position, Modifier.weight(1f))
                }
            }
            if (song.online?.live == true) LiveBar(compact = false) else SeekBar(position, Player.durationMs, compact = false)
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth()) {
                Row(Modifier.align(Alignment.CenterStart), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StageChip("Cover", Icons.Rounded.Album, stage == PlayerView.Cover, glass) { stage = PlayerView.Cover }
                    StageChip("Visual", Icons.Rounded.GraphicEq, stage == PlayerView.Visual, glass) { stage = PlayerView.Visual }
                }
                Row(
                    Modifier.align(Alignment.Center).liquidGlass(RoundedCornerShape(44.dp), glass).padding(horizontal = 18.dp, vertical = 8.dp),
                ) { Controls(compact = false) }
                Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                    VolumeControl()
                    Spacer(Modifier.width(10.dp))
                    GlassPill("Sound", Icons.Rounded.Equalizer, state = glass) { showSound = true }
                }
            }
        }
    }
    if (showSound) SoundDialog { showSound = false }
}

@Composable
private fun StageChip(label: String, icon: ImageVector, selected: Boolean, glass: HazeState, onClick: () -> Unit) {
    if (selected) PillButton(label, icon, Color.White, Color.Black, onClick = onClick) else GlassPill(label, icon, state = glass, onClick = onClick)
}

@Composable
private fun TitleText(song: Song) {
    Column {
        Text(song.title, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, maxLines = 1, modifier = Modifier.basicMarquee())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOf(song.artist, song.album).filter { it.isNotEmpty() }.joinToString("  ·  "),
                fontSize = 17.sp, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (song.lossless) {
                Spacer(Modifier.width(10.dp))
                Text("Lossless", fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.liquidGlass(RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 2.dp))
            }
        }
        // Creative Commons music asks to be credited where it plays, so its source and licence show; a station shows where it's from.
        val credit = song.online?.let { track -> if (track.live) track.details else track.license?.let { "${track.source}  ·  $it" } }
        if (!credit.isNullOrEmpty()) Text(credit, fontSize = 13.sp, color = Color.White.copy(alpha = 0.5f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Where the seek bar goes while a station plays: radio has no beginning or end to move between. */
@Composable
internal fun LiveBar(compact: Boolean) {
    val glow = if (Motion.calm) 1f else rememberInfiniteTransition(label = "live").animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "liveDot").value
    Row(Modifier.fillMaxWidth().height(if (compact) 24.dp else 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Box(Modifier.size(8.dp).graphicsLayer { alpha = glow }.clip(CircleShape).background(DangerText))
        Spacer(Modifier.width(8.dp))
        Text("LIVE", fontSize = if (compact) 11.sp else 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp, color = Color.White.copy(alpha = 0.85f))
    }
}

/** Where lyrics would be: a station plays whatever it plays, so there are none to look up. */
@Composable
private fun LiveNote(modifier: Modifier) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text("Live radio. Songs come as the station plays them.", fontSize = 15.sp, color = Color.White.copy(alpha = 0.6f), textAlign = TextAlign.Center)
    }
}

/**
 * Apple Music-style living background: a tiny copy of the cover stretched across the window, turning slowly. The
 * upscaling does the blurring, so it costs almost nothing.
 */
@Composable
private fun AmbientArt(art: Art?) {
    val spin = if (Motion.calm) 0f else rememberInfiniteTransition(label = "bg").animateFloat(0f, 360f, infiniteRepeatable(tween(50_000, easing = LinearEasing)), label = "spin").value
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val cover = hypot(maxWidth.value, maxHeight.value) / 140f * 1.05f
        Crossfade(art, Modifier.fillMaxSize(), animationSpec = tween(900), label = "ambient") { a ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (a != null) Image(
                    a.ambient, null, contentScale = ContentScale.Crop, alpha = 0.7f,
                    modifier = Modifier.size(140.dp).graphicsLayer { rotationZ = spin; scaleX = cover; scaleY = cover },
                )
            }
        }
    }
}

// ---------- Sliders ----------

/**
 * A thin slider that thickens under the pointer, filling with [active] while it's used. [onDrag] reports the live
 * position (null when let go), [onCommit] the final one.
 */
@Composable
internal fun ThinSlider(fraction: Float, label: String, onDrag: (Float?) -> Unit, onCommit: (Float) -> Unit, active: Color = Accent) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    val thickness by animateDpAsState(if (dragging || hovered) 8.dp else 4.dp, label = "sliderThickness")
    val drag by rememberUpdatedState(onDrag)
    val commit by rememberUpdatedState(onCommit)
    Box(
        Modifier.fillMaxWidth().height(22.dp).hoverable(hover).pointerHoverIcon(PointerIcon.Hand)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(fraction.coerceIn(0f, 1f), 0f..1f)
                setProgress { value ->
                    commit(value.coerceIn(0f, 1f))
                    true
                }
            }
            .pointerInput(Unit) { detectTapGestures { commit((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                var last = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        last = (it.x / size.width).coerceIn(0f, 1f)
                        dragging = true
                        drag(last)
                    },
                    onDragEnd = {
                        dragging = false
                        drag(null)
                        commit(last)
                    },
                    onDragCancel = {
                        dragging = false
                        drag(null)
                    },
                ) { change, _ ->
                    change.consume()
                    last = (change.position.x / size.width).coerceIn(0f, 1f)
                    drag(last)
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(thickness).clip(CircleShape).background(Color.White.copy(alpha = 0.25f)))
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(thickness).clip(CircleShape).background(if (dragging || hovered) active else Color.White))
    }
}

/** Kiku's own volume: the speaker mutes and unmutes, and the mouse wheel works anywhere over it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun VolumeControl(modifier: Modifier = Modifier, active: Color = Accent, wide: Boolean = false) {
    val level = Eq.volume
    Row(
        modifier.onPointerEvent(PointerEventType.Scroll) { event ->
            Eq.changeVolume(level - event.changes.first().scrollDelta.y * 0.05f, remember = true)
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconLabel(
            when {
                level == 0f -> Icons.AutoMirrored.Rounded.VolumeOff
                level < 0.5f -> Icons.AutoMirrored.Rounded.VolumeDown
                else -> Icons.AutoMirrored.Rounded.VolumeUp
            },
            if (level == 0f) "Unmute" else "Mute",
        ) { Eq.toggleMute() }
        Box(if (wide) Modifier.weight(1f) else Modifier.width(96.dp)) {
            ThinSlider(level, "Volume", onDrag = { it?.let { f -> Eq.changeVolume(f, remember = false) } }, onCommit = { Eq.changeVolume(it, remember = true) }, active = active)
        }
    }
}

@Composable
internal fun SeekBar(position: State<Long>, duration: Long, compact: Boolean, active: Color = Accent) {
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val fraction = dragFraction ?: if (duration > 0) (position.value.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val now = (fraction * duration).toLong()
    if (compact) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(formatTime(now), fontSize = 11.sp, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.width(40.dp), textAlign = TextAlign.End)
            Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                ThinSlider(fraction, "Song position", onDrag = { dragFraction = it }, onCommit = { Player.seek((it * duration).toLong()) }, active = active)
            }
            Text(formatTime(duration), fontSize = 11.sp, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.width(40.dp))
        }
    } else {
        Column {
            ThinSlider(fraction, "Song position", onDrag = { dragFraction = it }, onCommit = { Player.seek((it * duration).toLong()) }, active = active)
            Row {
                Text(formatTime(now), fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f))
                Spacer(Modifier.weight(1f))
                Text("-" + formatTime(duration - now), fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f))
            }
        }
    }
}

// ---------- Equalizer and loudness ----------

private fun hzLabel(hz: Float) = if (hz < 1000) "${hz.toInt()}" else "%.1f".format(hz / 1000f).removeSuffix(".0") + "k"

/** Equalizer and loudness boost, with the live spectrum moving behind the band sliders. */
@Composable
private fun SoundDialog(onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.width(560.dp).clip(RoundedCornerShape(26.dp)).background(SheetBg).padding(26.dp)) {
            Text("Equalizer", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(Eq.presets) { index, (name, _) -> GlassChip(name, index == Eq.activePreset) { Eq.usePreset(index) } }
            }
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().height(200.dp)) {
                SpectrumBars(Modifier.matchParentSize(), bars = SPECTRUM_BANDS, brush = SolidColor(Color.White.copy(alpha = 0.07f)))
                Row(Modifier.fillMaxSize()) {
                    val range = Eq.MAX_LEVEL - Eq.MIN_LEVEL
                    Eq.bandsHz.forEachIndexed { band, _ ->
                        EqSlider(
                            fraction = (Eq.levels[band] - Eq.MIN_LEVEL) / range,
                            onChange = { Eq.setBand(band, (Eq.MIN_LEVEL + it * range).roundToInt().toFloat()) },
                            onCommit = Eq::save,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Eq.bandsHz.forEach { hz -> Text(hzLabel(hz), fontSize = 12.sp, color = Subtle, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Loudness boost", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text("${Eq.boost}%", fontSize = 14.sp, color = if (Eq.boost > 100) Accent else Color.White.copy(alpha = 0.7f))
            }
            val range = Eq.MAX_BOOST - 100f
            ThinSlider((Eq.boost - 100) / range, "Loudness boost", onDrag = { it?.let { f -> Eq.changeBoost(100 + (f * range).roundToInt()) } }, onCommit = { Eq.changeBoost(100 + (it * range).roundToInt()) })
            Text(
                "Going above 100% can distort the sound, and long listening at high volume can damage your hearing. It goes back to 100% each time Kiku starts.",
                fontSize = 12.sp, lineHeight = 16.sp, color = Color.White.copy(alpha = 0.6f),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClose) { Text("Done", color = Accent, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

/** One equalizer band: drag up to boost, down to cut. The green shows the distance from flat. */
@Composable
private fun EqSlider(fraction: Float, onChange: (Float) -> Unit, onCommit: () -> Unit, modifier: Modifier) {
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    Canvas(
        modifier.fillMaxHeight().padding(vertical = 12.dp).pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(Unit) {
                detectTapGestures {
                    change(1f - (it.y / size.height).coerceIn(0f, 1f))
                    commit()
                }
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(onDragEnd = { commit() }) { pointer, _ ->
                    pointer.consume()
                    change(1f - (pointer.position.y / size.height).coerceIn(0f, 1f))
                }
            },
    ) {
        val x = size.width / 2
        val y = size.height * (1f - fraction)
        val width = 6.dp.toPx()
        drawLine(Color.White.copy(alpha = 0.16f), Offset(x, 0f), Offset(x, size.height), width, StrokeCap.Round)
        drawLine(Accent, Offset(x, size.height / 2), Offset(x, y), width, StrokeCap.Round)
        drawCircle(Color.White, 10.dp.toPx(), Offset(x, y))
    }
}

// ---------- Lyrics ----------

@Composable
private fun LyricsView(song: Song, position: State<Long>, modifier: Modifier) {
    val lyrics by produceState<Lyrics>(Lyrics.Loading, song) {
        value = Lyrics.Loading
        value = fetchLyrics(song)
    }
    Box(
        modifier.fillMaxWidth()
            // Lines fade out at the top and bottom edges.
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.1f to Color.Black, 0.85f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        when (val l = lyrics) {
            Lyrics.Loading -> {
                val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(0.35f, 0.9f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulseAlpha")
                LyricsMessage("Searching for lyrics…", Modifier.graphicsLayer { alpha = pulse })
            }
            Lyrics.NotFound -> LyricsMessage("No lyrics found for this song")
            Lyrics.Failed -> LyricsMessage("Couldn’t reach the lyrics service.\nCheck your connection.")
            is Lyrics.Plain -> Text(
                l.text, fontSize = 24.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 40.dp),
            )
            is Lyrics.Synced -> SyncedLyrics(l.lines, position)
        }
    }
}

@Composable
private fun LyricsMessage(text: String, modifier: Modifier = Modifier) {
    Text(text, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.6f), modifier = modifier)
}

@Composable
private fun SyncedLyrics(lines: List<LyricLine>, position: State<Long>) {
    // Highlight a beat early; it reads as "on time".
    val active by remember(lines) { derivedStateOf { lines.indexOfLast { it.timeMs <= position.value + 250 } } }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = max(active, 0))
    var userScrolledAt by remember { mutableLongStateOf(0L) }
    var autoScrolling by remember { mutableStateOf(false) }
    // A scroll Kiku didn't start is the person reading ahead: stop following them around for a few seconds.
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && !autoScrolling) userScrolledAt = System.currentTimeMillis()
    }
    LaunchedEffect(active) {
        if (active < 0 || System.currentTimeMillis() - userScrolledAt < 3_000) return@LaunchedEffect
        autoScrolling = true
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == active }
        if (item != null) listState.animateScrollBy(item.offset.toFloat(), tween(700, easing = FastOutSlowInEasing)) else listState.animateScrollToItem(active)
        autoScrolling = false
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LazyColumn(state = listState, contentPadding = PaddingValues(top = maxHeight * 0.22f, bottom = maxHeight * 0.7f), modifier = Modifier.fillMaxSize()) {
            // Before the first line, the first one is in focus rather than everything blurred.
            itemsIndexed(lines) { i, line -> LyricLineText(line.text, i - max(active, 0)) { Player.seek(line.timeMs) } }
        }
    }
}

@Composable
private fun LyricLineText(text: String, distance: Int, onClick: () -> Unit) {
    val isActive = distance == 0
    val alpha by animateFloatAsState(if (isActive) 1f else 0.36f, tween(450), label = "lineAlpha")
    val scale by animateFloatAsState(if (isActive) 1f else 0.94f, spring(dampingRatio = 0.8f, stiffness = 200f), label = "lineScale")
    // Apple-style depth: lines further from the current one get softer.
    val blur by animateDpAsState(if (isActive) 0.dp else (min(abs(distance), 4) * 0.7f).dp, label = "lineBlur")
    Text(
        text.ifBlank { "♪" },
        fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp, color = Color.White,
        modifier = Modifier.fillMaxWidth()
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .padding(vertical = 12.dp)
            .graphicsLayer {
                this.alpha = alpha
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .blur(blur, BlurredEdgeTreatment.Unbounded),
    )
}
