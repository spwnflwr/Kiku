@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.kiku.player

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.animation.core.animate
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.material.icons.automirrored.rounded.VolumeMute
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalContext
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.media3.common.Player
import dev.chrisbanes.haze.HazeState
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class PlayerMode { Cover, Visual, Lyrics }

@Composable
fun NowPlaying(
    song: Song,
    art: Art?,
    color: Color,
    ui: PlayerUi,
    player: Player,
    position: State<Long>,
    onClose: () -> Unit,
) {
    var mode by rememberSaveable { mutableStateOf(PlayerMode.Cover) }
    var showSound by rememberSaveable { mutableStateOf(false) }
    val duration = ui.duration.takeIf { it > 0 } ?: song.durationMs

    // No live blur behind the glass here: what's behind it is the cover already blurred, and blurring that again as it
    // turned cost every frame of the music.
    val glass: HazeState? = null
    // A swipe down takes the player away, following the finger; let go before it's gone far and it settles back.
    var pulled by remember { mutableFloatStateOf(0f) }
    val away = with(LocalDensity.current) { 140.dp.toPx() }
    Box(
        Modifier.fillMaxSize()
            .offset { IntOffset(0, pulled.roundToInt()) }
            .draggable(
                rememberDraggableState { pulled = (pulled + it).coerceAtLeast(0f) },
                Orientation.Vertical,
                enabled = !showSound,
                onDragStopped = { velocity ->
                    if (pulled > away || velocity > 2_000f) onClose()
                    else animate(pulled, 0f, animationSpec = spring(dampingRatio = 0.8f, stiffness = 500f)) { value, _ -> pulled = value }
                },
            )
            .pointerInput(Unit) {}, // swallow touches so they don't reach the library underneath
    ) {
        Box(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(color.darken(0.15f), color.darken(0.6f), Bg))),
        ) {
            AmbientArt(art)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(0.1f), Color.Black.copy(0.55f)))))
        }

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).bounceClick(onClose).liquidGlass(CircleShape, glass),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.KeyboardArrowDown, "Close player", Modifier.size(30.dp)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("PLAYING FROM", fontSize = 11.sp, letterSpacing = 1.6.sp, color = Color.White.copy(0.7f))
                    Text(song.online?.source ?: "Your Library", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                // Likes and playlists hold songs from the library, so a song playing from the internet has neither.
                if (song.online != null) Spacer(Modifier.size(44.dp)) else LikeButton(song, glass)
            }

            val live = song.online?.live == true
            AnimatedContent(
                if (live && mode == PlayerMode.Lyrics) PlayerMode.Cover else mode, // a station has no lyrics
                Modifier.weight(1f),
                transitionSpec = { (fadeIn(tween(400, delayMillis = 90)) + scaleIn(tween(450), initialScale = 0.96f)) togetherWith fadeOut(tween(200)) },
                label = "playerMode",
            ) { shown ->
                when (shown) {
                    PlayerMode.Lyrics -> Column {
                        Row(Modifier.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            ArtImage(art, Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)), live = true)
                            Spacer(Modifier.width(14.dp))
                            TitleBlock(song, small = true)
                        }
                        LyricsView(song, position, onSeek = player::seekTo, Modifier.weight(1f))
                    }
                    PlayerMode.Visual -> Column {
                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
                            VisualizerStage(art, color, ui.isPlaying, Modifier.size(minOf(maxWidth, maxHeight)))
                        }
                        Spacer(Modifier.height(24.dp))
                        TitleBlock(song, small = false)
                    }
                    PlayerMode.Cover -> Column {
                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            val scale by animateFloatAsState(if (ui.isPlaying) 1f else 0.84f, spring(dampingRatio = 0.62f, stiffness = 220f), label = "artScale")
                            val side = minOf(maxWidth, maxHeight)
                            // A soft glow behind the cover that swells with the bass.
                            if (!Motion.calm) Canvas(Modifier.size(side)) {
                                val beat = Spectrum.bass()
                                if (beat > 0.02f) {
                                    val radius = size.minDimension * (0.62f + 0.14f * beat)
                                    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.25f + 0.5f * beat), Color.Transparent), center, radius), radius)
                                }
                            }
                            ArtImage(
                                art,
                                Modifier.size(side)
                                    .graphicsLayer {
                                        val pulse = scale * (1f + if (Motion.calm) 0f else Spectrum.bass() * 0.025f) // the cover breathes with the beat
                                        scaleX = pulse
                                        scaleY = pulse
                                    }
                                    .shadow(30.dp, RoundedCornerShape(16.dp))
                                    .clip(RoundedCornerShape(16.dp)),
                                live = true,
                            )
                        }
                        Spacer(Modifier.height(24.dp))
                        TitleBlock(song, small = false)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            if (live) LiveBar() else SeekBar(position, duration, onSeek = player::seekTo)
            Spacer(Modifier.height(10.dp))
            Controls(ui, player, glass)
            Spacer(Modifier.height(10.dp))
            VolumeRow()
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!live) ModePill("Lyrics", Icons.Rounded.Lyrics, mode == PlayerMode.Lyrics, glass, Modifier.weight(1f)) {
                    mode = if (mode == PlayerMode.Lyrics) PlayerMode.Cover else PlayerMode.Lyrics
                }
                ModePill("Visual", Icons.Rounded.GraphicEq, mode == PlayerMode.Visual, glass, Modifier.weight(1f)) {
                    mode = if (mode == PlayerMode.Visual) PlayerMode.Cover else PlayerMode.Visual
                }
                if (Loudness.available || Eq.bandsHz.isNotEmpty()) {
                    GlassPill("Sound", Icons.Rounded.Equalizer, Modifier.weight(1f), glass) { showSound = true }
                }
            }
        }
        SoundPanel(showSound, onClose = { showSound = false })
    }
    BackHandler(onBack = onClose)
    BackHandler(enabled = showSound) { showSound = false } // added last, so Back closes the panel before the player
}

@Composable
private fun LikeButton(song: Song, glass: HazeState?) {
    val liked = UserLibrary.isLiked(song)
    val pop by animateFloatAsState(if (liked) 1f else 0.82f, spring(dampingRatio = 0.4f, stiffness = 500f), label = "heart")
    Box(
        Modifier.size(44.dp).bounceClick { UserLibrary.toggleLiked(song) }.liquidGlass(CircleShape, glass),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            if (liked) "Remove from Liked songs" else "Like",
            Modifier.size(24.dp).graphicsLayer { scaleX = pop; scaleY = pop },
            tint = if (liked) Accent else Color.White,
        )
    }
}

@Composable
private fun ModePill(label: String, icon: ImageVector, selected: Boolean, glass: HazeState?, modifier: Modifier, onClick: () -> Unit) {
    if (selected) PillButton(label, icon, Color.White, Color.Black, modifier, onClick) else GlassPill(label, icon, modifier, glass, onClick)
}

/**
 * Equalizer and loudness boost, with the live spectrum moving behind the band sliders. It rises inside the player
 * instead of as a sheet: a sheet can be dragged, and while it was still sliding open it took drags meant for a slider.
 */
@Composable
private fun BoxScope.SoundPanel(visible: Boolean, onClose: () -> Unit) {
    AnimatedVisibility(visible, Modifier.matchParentSize(), enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).pointerInput(Unit) { detectTapGestures { onClose() } })
    }
    AnimatedVisibility(
        visible,
        Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it },
        exit = slideOutVertically(tween(220)) { it },
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Color(0xFF1A1A20))
                .pointerInput(Unit) { detectTapGestures { } } // a tap beside the sliders stays on the panel
                .navigationBarsPadding().padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 16.dp),
        ) {
            if (Eq.bandsHz.isNotEmpty()) {
                Text("Equalizer", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(Eq.presets) { index, name ->
                        val selected = index == Eq.activePreset
                        Text(
                            name,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) Color.Black else Color.White,
                            modifier = Modifier.bounceClick { Eq.usePreset(index) }
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) Accent else Color.White.copy(alpha = 0.09f))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Box(Modifier.fillMaxWidth().height(180.dp)) {
                    SpectrumBars(Modifier.matchParentSize(), bars = SPECTRUM_BANDS, brush = SolidColor(Color.White.copy(alpha = 0.07f)))
                    Row(Modifier.fillMaxSize()) {
                        val range = (Eq.maxLevel - Eq.minLevel).toFloat()
                        Eq.bandsHz.forEachIndexed { band, hz ->
                            EqSlider(
                                fraction = (Eq.levels[band] - Eq.minLevel) / range,
                                label = "${hzLabel(hz)} hertz",
                                onChange = { Eq.setBand(band, Eq.minLevel + (it * range).roundToInt()) },
                                onCommit = Eq::save,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Eq.bandsHz.forEach { hz ->
                        Text(hzLabel(hz), fontSize = 12.sp, color = Subtle, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
            if (Loudness.available) LoudnessControl()
        }
    }
}

private fun hzLabel(hz: Int) = if (hz < 1000) "$hz" else "%.1f".format(hz / 1000f).removeSuffix(".0") + "k"

/** One equalizer band: drag up to boost, down to cut. The green shows the distance from flat. */
@Composable
private fun EqSlider(fraction: Float, label: String, onChange: (Float) -> Unit, onCommit: () -> Unit, modifier: Modifier) {
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    Canvas(
        modifier.fillMaxHeight().padding(vertical = 12.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                setProgress { value ->
                    change(value)
                    commit()
                    true
                }
            }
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

/** The phone's own media volume, as in Apple Music's player. It follows the volume buttons too. */
@Composable
private fun VolumeRow() {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(AudioManager::class.java) }
    if (audio == null || audio.isVolumeFixed) return // some devices only have a fixed volume
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var level by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    DisposableEffect(Unit) {
        // The system notes every volume change in its settings, so watching them catches the buttons as well.
        val watcher = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                level = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            }
        }
        context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, watcher)
        onDispose { context.contentResolver.unregisterContentObserver(watcher) }
    }
    fun set(fraction: Float) {
        val next = (fraction * max).roundToInt().coerceIn(0, max)
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0) }
        level = next
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Rounded.VolumeMute, null, Modifier.size(18.dp), tint = Color.White.copy(alpha = 0.7f))
        Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            ThinSlider(level / max.toFloat(), "Volume", onDrag = { it?.let(::set) }, onCommit = ::set)
        }
        Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, Modifier.size(18.dp), tint = Color.White.copy(alpha = 0.7f))
    }
}

/** Slide past the phone's own maximum volume. */
@Composable
private fun LoudnessControl() {
    val range = Loudness.MAX_PERCENT - 100f
    fun apply(fraction: Float) = Loudness.set(100 + (fraction * range).roundToInt())
    Column(Modifier.padding(bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Loudness boost", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text("${Loudness.percent}%", fontSize = 13.sp, color = if (Loudness.percent > 100) Accent else Color.White.copy(alpha = 0.7f))
        }
        ThinSlider((Loudness.percent - 100) / range, "Loudness boost", onDrag = { it?.let(::apply) }, onCommit = ::apply)
        Text(
            "Going above 100% can distort the sound, and long listening at high volume can damage your hearing.",
            fontSize = 11.sp, lineHeight = 15.sp, color = Color.White.copy(alpha = 0.6f),
        )
    }
}

/**
 * Apple Music-style living background: a tiny copy of the cover stretched across the screen, turning slowly.
 * The upscaling does the blurring, so it looks the same on every Android version and costs almost nothing.
 */
@Composable
private fun AmbientArt(art: Art?) {
    // A turn every 50 seconds, moved on in the frames the beat's glow already draws rather than asking for frames of
    // its own, which kept a 120 Hz phone redrawing the whole screen 120 times a second. Read only where it's drawn,
    // so the turning redraws the picture without rebuilding the screen.
    val spin = !Motion.calm
    // Clipped because the scaled image overflows the screen, which would show above the player as it slides up.
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val cover = hypot(maxWidth.value, maxHeight.value) / 140f * 1.05f
        Crossfade(art, Modifier.fillMaxSize(), animationSpec = tween(900), label = "ambient") { a ->
            // Full-size box: the crossfade's alpha layer clips to its child's bounds.
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (a != null) Image(
                    a.ambient, null, contentScale = ContentScale.Crop, alpha = 0.7f,
                    modifier = Modifier.size(140.dp).graphicsLayer { rotationZ = if (spin) Spectrum.pace() / 1e9f * 7.2f % 360f else 0f; scaleX = cover; scaleY = cover },
                )
            }
        }
    }
}

@Composable
private fun TitleBlock(song: Song, small: Boolean) {
    SongChange(song) { TitleText(it, small) }
}

@Composable
private fun TitleText(song: Song, small: Boolean) {
    Column {
        Text(
            song.title, fontSize = if (small) 17.sp else 24.sp, fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp, maxLines = 1, modifier = Modifier.basicMarquee(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                song.artist, fontSize = if (small) 14.sp else 17.sp, color = Color.White.copy(alpha = 0.7f),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            if (song.lossless) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "Lossless",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.liquidGlass(RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        // Creative Commons music asks to be credited where it plays, so its source and licence show; a station shows where it's from.
        val credit = song.online?.let { track -> if (track.live) track.details else track.license?.let { "${track.source}  ·  $it" } }
        if (!small && !credit.isNullOrEmpty()) {
            Text(credit, fontSize = 12.sp, color = Color.White.copy(alpha = 0.5f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** In place of the seek bar while a station plays: radio has no beginning or end to move between. */
@Composable
private fun LiveBar() {
    val glow = if (Motion.calm) 1f else {
        rememberInfiniteTransition(label = "live").animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "liveDot").value
    }
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Box(Modifier.size(8.dp).graphicsLayer { alpha = glow }.clip(CircleShape).background(DangerText))
        Spacer(Modifier.width(8.dp))
        Text("LIVE", fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp, color = Color.White.copy(alpha = 0.85f))
    }
}

/** A thin slider that thickens while dragged. [onDrag] reports the live position (null when let go), [onCommit] the final one. */
@Composable
private fun ThinSlider(fraction: Float, label: String, onDrag: (Float?) -> Unit, onCommit: (Float) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    val thickness by animateDpAsState(if (dragging) 10.dp else 5.dp, label = "sliderThickness")
    val drag by rememberUpdatedState(onDrag)
    val commit by rememberUpdatedState(onCommit)
    Box(
        Modifier.fillMaxWidth().height(28.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                setProgress { value ->
                    commit(value)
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
        Box(
            Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(thickness).clip(CircleShape)
                .background(Color.White.copy(alpha = if (dragging) 1f else 0.9f)),
        )
    }
}

@Composable
private fun SeekBar(position: State<Long>, duration: Long, onSeek: (Long) -> Unit) {
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val fraction = dragFraction ?: if (duration > 0) (position.value.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Column {
        ThinSlider(fraction, "Song position", onDrag = { dragFraction = it }, onCommit = { onSeek((it * duration).toLong()) })
        Row {
            val now = (fraction * duration).toLong()
            Text(formatTime(now), fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f))
            Spacer(Modifier.weight(1f))
            Text("-" + formatTime(duration - now), fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f))
        }
    }
}

/** The transport controls, floating in one glass capsule. */
@Composable
private fun Controls(ui: PlayerUi, player: Player, glass: HazeState?) {
    Row(
        Modifier.fillMaxWidth().height(88.dp).liquidGlass(RoundedCornerShape(44.dp), glass).padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton({ player.shuffleModeEnabled = !ui.shuffle }) {
            Icon(Icons.Rounded.Shuffle, "Shuffle", tint = if (ui.shuffle) Accent else Color.White.copy(alpha = 0.7f))
        }
        IconButton(player::seekToPrevious, Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(40.dp)) }
        Box(
            Modifier.size(68.dp).bounceClick { player.togglePlay() }.clip(CircleShape).background(Color.White),
            contentAlignment = Alignment.Center,
        ) { PlayPauseIcon(ui.isPlaying, Modifier.size(40.dp), tint = Color.Black) }
        IconButton(player::seekToNext, Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(40.dp)) }
        IconButton(player::cycleRepeat) {
            Icon(
                if (ui.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                "Repeat",
                tint = if (ui.repeat == Player.REPEAT_MODE_OFF) Color.White.copy(alpha = 0.7f) else Accent,
            )
        }
    }
}

// ---------- Lyrics ----------

@Composable
private fun LyricsView(song: Song, position: State<Long>, onSeek: (Long) -> Unit, modifier: Modifier) {
    val lyrics by produceState<Lyrics>(Lyrics.Loading, song) { // the whole song: editing its name should look again
        value = Lyrics.Loading
        value = fetchLyrics(song)
    }
    Box(
        modifier.fillMaxWidth()
            // Fade lines out at the top and bottom edges.
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.verticalGradient(0f to Color.Transparent, 0.1f to Color.Black, 0.85f to Color.Black, 1f to Color.Transparent),
                    blendMode = BlendMode.DstIn,
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        when (val l = lyrics) {
            Lyrics.Loading -> {
                val pulse = if (Motion.calm) null else rememberInfiniteTransition(label = "pulse").animateFloat(
                    0.35f, 0.9f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulseAlpha",
                )
                LyricsMessage("Searching for lyrics…", Modifier.graphicsLayer { alpha = pulse?.value ?: 0.6f })
            }
            Lyrics.NotFound -> LyricsMessage("No lyrics found for this song")
            Lyrics.Failed -> LyricsMessage("Couldn’t reach the lyrics service.\nCheck your connection.")
            is Lyrics.Plain -> Text(
                l.text, fontSize = 24.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 40.dp),
            )
            is Lyrics.Synced -> SyncedLyrics(l.lines, position, onSeek)
        }
    }
}

@Composable
private fun LyricsMessage(text: String, modifier: Modifier = Modifier) {
    Text(text, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.6f), modifier = modifier)
}

@Composable
private fun SyncedLyrics(lines: List<LyricLine>, position: State<Long>, onSeek: (Long) -> Unit) {
    // Highlight a beat early; it reads as "on time".
    val active by remember(lines) { derivedStateOf { lines.indexOfLast { it.timeMs <= position.value + 250 } } }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = max(active, 0))
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    var lastDrag by remember { mutableLongStateOf(0L) }
    LaunchedEffect(dragged) {
        if (dragged) lastDrag = Long.MAX_VALUE else if (lastDrag == Long.MAX_VALUE) lastDrag = SystemClock.uptimeMillis()
    }
    LaunchedEffect(active) {
        // Let the user browse; resume following 3s after they let go.
        if (active < 0 || SystemClock.uptimeMillis() - lastDrag < 3_000) return@LaunchedEffect
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == active }
        if (item != null) listState.animateScrollBy(item.offset.toFloat(), tween(700, easing = FastOutSlowInEasing))
        else listState.animateScrollToItem(active)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = maxHeight * 0.22f, bottom = maxHeight * 0.7f),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(lines) { i, line ->
                LyricLineText(line.text, i - active, sharp = dragged) { onSeek(line.timeMs) }
            }
        }
    }
}

@Composable
private fun LyricLineText(text: String, distance: Int, sharp: Boolean, onClick: () -> Unit) {
    val isActive = distance == 0
    val alpha by animateFloatAsState(if (isActive) 1f else 0.36f, tween(450), label = "lineAlpha")
    val scale by animateFloatAsState(if (isActive) 1f else 0.94f, spring(dampingRatio = 0.8f, stiffness = 200f), label = "lineScale")
    // Apple-style depth: lines further from the current one get softer (Android 12+; ignored on older versions). Not
    // with lighter effects: every blurred line is blurred again each time the screen draws.
    val blur by animateDpAsState(if (isActive || sharp || Motion.lighter) 0.dp else (min(abs(distance), 4) * 0.7f).dp, label = "lineBlur")
    Text(
        text.ifBlank { "♪" },
        fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp, color = Color.White,
        modifier = Modifier.fillMaxWidth()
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
