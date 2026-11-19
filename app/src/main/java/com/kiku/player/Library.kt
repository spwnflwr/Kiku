@file:OptIn(ExperimentalFoundationApi::class)

package com.kiku.player

import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.graphics.luminance
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.draw.shadow
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.ui.graphics.Shape
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.delay
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.time.LocalTime

val Bg = Color(0xFF0D0D0F) // the logo's panel colour
/** The colour of what's playing, for words, icons and buttons. See [Tint]. */
val Accent: Color get() = Tint.accent
/** The accent as a gradient, for what has room to show one: buttons, the open page, the chosen chip. */
val AccentBrush: Brush get() = Tint.brush
val Subtle = Color(0xFFA7A7AD)
val Danger = Color(0xFFE5484D)
/** Red for words on Kiku's dark cards, where [Danger] is too dark to read easily. */
val DangerText = Color(0xFFFF6B6B)
val DefaultArtColor = Color(0xFF4A4A52) // a grey: with nothing to go on, Kiku is black, white and grey
const val UNKNOWN_ARTIST = "Unknown artist"

fun Color.darken(f: Float) = lerp(this, Color.Black, f)

/** The colour [at] (0 to 1) along a gradient through these colours. */
fun List<Color>.colorAt(at: Float): Color {
    if (size == 1) return first()
    val x = at.coerceIn(0f, 1f) * (size - 1)
    val i = x.toInt().coerceAtMost(size - 2)
    return lerp(this[i], this[i + 1], x - i)
}

/** Hue (0 to 360), saturation and value (0 to 1). */
private fun Color.hsv(): FloatArray {
    val max = maxOf(red, green, blue)
    val spread = max - minOf(red, green, blue)
    val hue = when {
        spread == 0f -> 0f
        max == red -> 60f * ((green - blue) / spread)
        max == green -> 60f * ((blue - red) / spread + 2f)
        else -> 60f * ((red - green) / spread + 4f)
    }
    return floatArrayOf((hue + 360f) % 360f, if (max == 0f) 0f else spread / max, max)
}

/**
 * Kiku's colours follow the song playing, as on Windows: its cover's own colours, a rainbow for a song with no cover
 * (Kiku's logo stands in for it), and black, white and grey while nothing plays or the cover has no colour of its own.
 */
object Tint {
    val Plain = listOf(Color(0xFFF4F4F6), Color(0xFFA4A4AD), Color(0xFF4E4E57))
    val Rainbow = listOf(Color(0xFFFF5E7E), Color(0xFFFFA94D), Color(0xFFFFE066), Color(0xFF69DB7C), Color(0xFF4DABF7), Color(0xFFB197FC))

    /** The colours gradients run through, the cover's main one first. */
    var colors by mutableStateOf(Plain); private set
    var accent by mutableStateOf(Plain[0]); private set
    var brush: Brush by mutableStateOf(Brush.linearGradient(Plain.take(2))); private set

    /** As each song starts. Until the new cover has loaded, the last song's colours stay, rather than flashing. */
    suspend fun follow(context: Context, song: Song?) {
        val art = song?.let { loadArt(context, it.id, 1024) } // the size the player loads, so the cover is read once
        val next = if (song == null) Plain else if (art == null) Rainbow else gradientOf(art.color, art.palette)
        colors = next
        accent = if (art != null && next !== Plain) readable(art.color) else Plain[0]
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
        val (_, saturation, value) = color.hsv()
        if (saturation < 0.2f || value < 0.12f) return Plain // no colour of its own: black, white and grey
        if (palette.size > 1) return palette
        val (hue, s, v) = palette.first().hsv()
        return listOf(palette.first(), Color.hsv((hue + 25f) % 360f, s, v * 0.8f))
    }

    /** [color]'s hue, made light enough to read on Kiku's dark pages and to carry black words on it. */
    internal fun readable(color: Color): Color {
        val (hue, s, _) = color.hsv()
        var saturation = s.coerceIn(0.3f, 0.75f)
        while (true) {
            val next = Color.hsv(hue, saturation, 1f)
            if (next.luminance() >= 0.3f || saturation <= 0.2f) return next
            saturation -= 0.05f // a deep blue or red only gets light enough paler
        }
    }
}

// ---------- Data ----------

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val mimeType: String,
    val path: String,
    /** When the file arrived on the device, in seconds: for anything downloaded, that's its download date. */
    val dateAdded: Long,
    /** From the file's tags, a lookup or an edit; empty if nobody knows. */
    val genre: String = "",
    /** Set for a song or station playing from the internet, which isn't in the library; its [id] is then negative. */
    val online: FreeTrack? = null,
) {
    val uri: Uri get() = online?.let { Uri.parse(it.streamUrl) } ?: ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, id)
    val lossless get() = "flac" in mimeType || "wav" in mimeType
}

/**
 * Kinds of file nothing in Kiku can open (Windows Media, AIFF, Monkey's Audio, WavPack, DSD, Musepack, MIDI, RealAudio,
 * iTunes' copy-protected .m4p and more). Listing them would only offer songs that fail when tapped.
 */
private val UNPLAYABLE = setOf(
    "wma", "asf", "aif", "aiff", "aifc", "ape", "wv", "dsf", "dff", "mpc", "mp+", "mpp", "mid", "midi", "kar", "rmi", "xmf",
    "mxmf", "imy", "ota", "rtttl", "rtx", "caf", "ra", "rm", "ram", "tta", "tak", "shn", "au", "snd", "voc", "mod", "xm",
    "it", "s3m", "dts", "m4p", "aa", "aax",
)

internal fun canPlay(path: String) = path.substringAfterLast('/').substringAfterLast('.', "").lowercase() !in UNPLAYABLE

/** How many files the last library read left out because Kiku can't play them, by kind ("WMA" to 3). */
var unplayableFiles by mutableStateOf(emptyMap<String, Int>())
    private set

private val windows1252: Charset = Charset.forName("windows-1252")

/**
 * Some taggers save UTF-8 text but label it Latin-1, so "Can’t" arrives as "Canâ€™t". If the text turns back into
 * valid UTF-8 bytes, that's what it was meant to be; real accented names like "Beyoncé" don't, and stay as they are.
 */
internal fun fixMojibake(text: String): String {
    if (text.all { it.code < 0x80 }) return text
    val encoder = windows1252.newEncoder()
    if (!encoder.canEncode(text)) return text
    return runCatching {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(encoder.encode(CharBuffer.wrap(text)))
            .toString()
    }.getOrDefault(text)
}

fun loadSongs(context: Context): List<Song> {
    // Android 11 keeps each song's genre on the song, so one query does; before that it's one query per genre.
    val genreOnSong = Build.VERSION.SDK_INT >= 30
    val projection = arrayOf(Media._ID, Media.TITLE, Media.ARTIST, Media.ALBUM, Media.DURATION, Media.MIME_TYPE, Media.DATA, Media.DATE_ADDED) +
        if (genreOnSong) arrayOf(Media.GENRE) else emptyArray()
    val genres = if (genreOnSong) emptyMap() else loadGenres(context)
    val skipped = mutableMapOf<String, Int>()
    return context.contentResolver.query(
        Media.EXTERNAL_CONTENT_URI, projection, "${Media.IS_MUSIC} != 0", null, "${Media.TITLE} COLLATE NOCASE",
    )?.use { c ->
        buildList {
            while (c.moveToNext()) if (!canPlay(c.getString(6).orEmpty())) {
                val kind = c.getString(6).orEmpty().substringAfterLast('.').uppercase()
                skipped[kind] = (skipped[kind] ?: 0) + 1
            } else add(
                UserLibrary.withEdits(
                    Song(
                        id = c.getLong(0),
                        title = fixMojibake(c.getString(1) ?: "Unknown"),
                        artist = c.getString(2)?.takeUnless { it == MediaStore.UNKNOWN_STRING }?.let(::fixMojibake) ?: UNKNOWN_ARTIST,
                        album = fixMojibake(c.getString(3).orEmpty()),
                        durationMs = c.getLong(4),
                        mimeType = c.getString(5).orEmpty(),
                        path = c.getString(6).orEmpty(),
                        dateAdded = c.getLong(7),
                        genre = (if (genreOnSong) cleanGenre(c.getString(8)) else genres[c.getLong(0)]) ?: GenreSorter.foundFor(c.getString(6).orEmpty()),
                    )
                )
            )
        }
    }.orEmpty().also { unplayableFiles = skipped }
}

/**
 * Permanently deletes a song's file; false if the file couldn't be removed. Before Android 11, removing the library
 * entry can leave the file on disk, so it's deleted directly. From Android 11, this throws SecurityException for files
 * the app didn't create, and the caller has to get the system's consent.
 */
fun deleteSongFile(context: Context, song: Song): Boolean {
    if (Build.VERSION.SDK_INT < 30 && File(song.path).run { exists() && !delete() }) return false
    context.contentResolver.delete(song.uri, null, null)
    return true
}

/** [palette] is a few of the cover's own colours, for the visualizers. */
class Art(val bitmap: Bitmap, val color: Color, val palette: List<Color> = listOf(color)) {
    val image = bitmap.asImageBitmap()

    /** A tiny copy for the player background. Halving in steps averages the whole cover; one big downscale would only sample a few pixels. */
    val ambient by lazy {
        var small = bitmap
        while (small.width > 16 && small.height > 16) {
            small = Bitmap.createScaledBitmap(small, small.width / 2, small.height / 2, true)
        }
        small.asImageBitmap()
    }
}

private val artCache = object : LruCache<String, Art>(48 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Art) = value.bitmap.byteCount
}

/**
 * Cover art embedded in the file (works on every Android version), or for a song playing from the internet its
 * catalog's picture, plus its palette colour for tinting the UI.
 */
suspend fun loadArt(context: Context, id: Long, sizePx: Int): Art? {
    artCache.get("$id@$sizePx")?.let { return it }
    return withContext(Dispatchers.IO) {
        val bytes = runCatching {
            if (id < 0) return@runCatching FreeMusic.songOf(id)?.online?.artUrl?.let(::downloadPicture)
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, id))
                retriever.embeddedPicture
            } finally {
                retriever.release()
            }
        }.getOrNull() ?: return@withContext null
        // Decode at roughly the size shown; full-size covers can be 3000px+.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return@withContext null
        val p = Palette.from(bmp).generate()
        val color = Color(p.vibrantSwatch?.rgb ?: p.dominantSwatch?.rgb ?: DefaultArtColor.toArgb())
        Art(bmp, color, paletteOf(p, color))
    }?.also { artCache.put("$id@$sizePx", it) }
}

/**
 * Up to four of the cover's own colours, the one covering most of it first, each made bright enough to glow on the
 * dark player. A cover with no real colour in it gives back its [tint].
 */
internal fun paletteOf(palette: Palette, tint: Color): List<Color> = palette.swatches
    .filter { it.hsl[1] > 0.25f && it.hsl[2] > 0.12f }
    .sortedByDescending { it.population }
    .take(4)
    .map { Color(ColorUtils.HSLToColor(floatArrayOf(it.hsl[0], minOf(it.hsl[1], 0.85f), maxOf(it.hsl[2], 0.6f)))) }
    .ifEmpty { listOf(tint) }

/** A grey stand-in, shaped like what's loading, that pulses gently (or sits still when the phone asks for fewer animations). */
@Composable
fun Skeleton(modifier: Modifier, shape: Shape = RoundedCornerShape(6.dp)) {
    val alpha = if (Motion.calm) 0.08f else {
        rememberInfiniteTransition(label = "skeleton").animateFloat(0.05f, 0.13f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "pulse").value
    }
    Box(modifier.clip(shape).background(Color.White.copy(alpha = alpha)))
}

/** A song row's shape while the library is still being read. */
@Composable
private fun SkeletonRow() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Skeleton(Modifier.size(52.dp), RoundedCornerShape(12.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Skeleton(Modifier.fillMaxWidth(0.6f).height(15.dp))
            Spacer(Modifier.height(8.dp))
            Skeleton(Modifier.fillMaxWidth(0.35f).height(12.dp))
        }
    }
}

@Composable
fun rememberArt(id: Long?, sizePx: Int): Art? {
    val context = LocalContext.current
    val art by produceState(id?.let { artCache.get("$it@$sizePx") }, id) {
        value = id?.let { loadArt(context, it, sizePx) }
    }
    return art
}

// ---------- Shared bits ----------

/** The cover, or when a song has none: a live visualizer if it's the song playing ([live]), otherwise Kiku's mark in the rainbow. */
@Composable
fun ArtImage(art: Art?, modifier: Modifier = Modifier, live: Boolean = false) {
    Crossfade(art, modifier, animationSpec = tween(450), label = "art") { a ->
        when {
            a != null -> Image(a.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            live -> SpectrumArt(Modifier.fillMaxSize(), still = Motion.calm)
            else -> Box(
                Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2C2C33), Color(0xFF141417)))),
                contentAlignment = Alignment.Center,
            ) {
                LogoMark(Modifier.fillMaxWidth(0.4f), colors = Tint.Rainbow)
            }
        }
    }
}

@Composable
fun PlayPauseIcon(isPlaying: Boolean, modifier: Modifier = Modifier, tint: Color = Color.White) {
    AnimatedContent(
        isPlaying,
        transitionSpec = { (scaleIn(initialScale = 0.6f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.6f) + fadeOut()) },
        label = "playPause",
    ) { playing ->
        Icon(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (playing) "Pause" else "Play",
            tint = tint,
            modifier = modifier,
        )
    }
}

/** Apple-style squish on press instead of a ripple. */
@Composable
fun Modifier.bounceClick(onClick: () -> Unit): Modifier = bounceClick(null, onClick)

/** As [bounceClick], with something to do on a long press too, such as a song's menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.bounceClick(onLongClick: (() -> Unit)?, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.93f else 1f, spring(dampingRatio = 0.5f, stiffness = 600f), label = "press")
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .combinedClickable(interactionSource = source, indication = null, onLongClick = onLongClick, onClick = onClick)
}

@Composable
fun PillButton(label: String, icon: ImageVector, bg: Color, fg: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        // The accent paints as its gradient: the cover's colours, or the rainbow for a song without one.
        modifier.bounceClick(onClick).height(48.dp).clip(RoundedCornerShape(14.dp)).then(if (bg == Accent) Modifier.background(AccentBrush) else Modifier.background(bg)),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = fg)
        Spacer(Modifier.width(6.dp))
        Text(label, color = fg, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
    }
}

@Composable
fun GlassPill(label: String, icon: ImageVector, modifier: Modifier = Modifier, state: HazeState? = null, onClick: () -> Unit) {
    Row(
        modifier.bounceClick(onClick).height(48.dp).liquidGlass(RoundedCornerShape(16.dp), state),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null)
        Spacer(Modifier.width(6.dp))
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
    }
}

@Composable
fun GlassChip(label: String, selected: Boolean, count: Int? = null, onClick: () -> Unit) {
    val on by animateFloatAsState(if (selected) 1f else 0f, tween(220), label = "chip")
    Row(
        Modifier.bounceClick(onClick).semantics { this.selected = selected }.height(40.dp)
            .liquidGlass(RoundedCornerShape(14.dp))
            .drawBehind { drawRect(AccentBrush, alpha = on) }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = lerp(Color.White, Color.Black, on), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, softWrap = false)
        if (count != null) {
            Spacer(Modifier.width(6.dp))
            Text("$count", color = lerp(Subtle, Color.Black.copy(alpha = 0.6f), on), fontSize = 13.sp, maxLines = 1, softWrap = false)
        }
    }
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
        contentKey = { it.id },
    ) { content(it) }
}

fun formatTime(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun SearchField(
    query: String,
    placeholder: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth(),
    onSubmit: () -> Unit = {},
) {
    val focus = LocalFocusManager.current
    Row(
        modifier.height(50.dp)
            .liquidGlass(RoundedCornerShape(18.dp)).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = Subtle)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text(placeholder, color = Subtle, fontSize = 16.sp)
            BasicTextField(
                query, onChange,
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                cursorBrush = SolidColor(Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    focus.clearFocus()
                    onSubmit()
                }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
            )
        }
        if (query.isNotEmpty()) {
            IconButton({ onChange("") }) { Icon(Icons.Rounded.Close, "Clear search", tint = Subtle) }
        }
    }
}

// ---------- Pages ----------

internal val PageEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/** How one page hands over to the next: a quick fade, and a small slide that shows which way you went. */
internal fun pageTransition(forward: Boolean): ContentTransform {
    val way = if (forward) 1 else -1
    // The old page is gone before the new one appears, so two pages' words never show on top of each other.
    return (fadeIn(tween(220, delayMillis = 90)) + slideInHorizontally(tween(360, easing = PageEasing)) { way * it / 8 }) togetherWith
        (fadeOut(tween(90)) + slideOutHorizontally(tween(360, easing = PageEasing)) { -way * it / 8 })
}

/** What can be done to songs on any page. */
internal class SongActions(
    val play: (List<Song>, Int) -> Unit,
    val shuffle: (List<Song>) -> Unit,
    val delete: (Song) -> Unit,
    val edited: (Song) -> Unit,
    val notify: (String) -> Unit,
    /** Rows folding shut before they're removed. */
    val leaving: List<Long>,
    val leave: (Song, () -> Unit) -> Unit,
    /** Says what was just done, with an Undo that runs [takeBack]. */
    val offerUndo: (text: String, takeBack: () -> Unit) -> Unit,
)

@Composable
internal fun LibraryScreen(
    songs: List<Song>?,
    currentId: Long?,
    bottomPadding: Dp,
    actions: SongActions,
    onSettings: () -> Unit,
    onOpenArtist: (String) -> Unit,
) {
    val all = songs.orEmpty()
    SongListPage(all, songs == null, "No music on this device yet.\nOpen Online to find some.", null, currentId, bottomPadding, actions, onArtist = onOpenArtist) {
        item(contentType = "header") {
            Row(
                Modifier.statusBarsPadding().fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 24.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Library", fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
                    Text(
                        if (songs == null) "Loading your library…" else "${songCount(songs.size)} on this device",
                        color = Subtle, fontSize = 13.sp,
                    )
                    // Said once here, so nobody wonders where those files went.
                    val skipped = unplayableFiles
                    if (songs != null && skipped.isNotEmpty()) {
                        val count = skipped.values.sum()
                        val kinds = skipped.keys.sorted().let { if (it.size == 1) it[0] else it.dropLast(1).joinToString(", ") + " and " + it.last() }
                        Text(
                            "$count $kinds ${if (count == 1) "file" else "files"} hidden: Kiku can't play ${if (count == 1) "it" else "them"}",
                            color = Subtle, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onSettings) { Icon(Icons.Rounded.Settings, "Settings") }
            }
        }
    }
}

/** A searchable, sortable list of songs, under whatever [header] the page puts on top. */
@Composable
internal fun SongListPage(
    songs: List<Song>,
    loading: Boolean,
    emptyText: String,
    openPlaylist: Playlist?,
    currentId: Long?,
    bottomPadding: Dp,
    actions: SongActions,
    /** Each song's section, by path: the sections come in the order [songs] reaches them, each under its heading. */
    sectionOf: Map<String, String>? = null,
    /** Opens an artist's page; given, artists whose names match the search show above the songs. */
    onArtist: ((String) -> Unit)? = null,
    footer: LazyListScope.() -> Unit = {},
    header: LazyListScope.() -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var menuSong by remember { mutableStateOf<Song?>(null) }
    // A playlist keeps its own order until another is picked on its page, for that page alone. Sorting one by genre
    // broke it up under headings, so that isn't offered there.
    var playlistOrder by rememberSaveable { mutableStateOf<SortOrder?>(null) }
    val order = if (openPlaylist != null) playlistOrder else UserLibrary.sortOrder
    // A big library filtered on every keystroke stutters on an old phone: wait for a pause in the typing, then filter
    // and sort away from the screen's thread. The list on screen stays until the new one is ready.
    var search by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        if (query.isNotBlank()) delay(180)
        search = query.trim()
    }
    val sorted by produceState<List<Song>?>(null, songs, search, order, sectionOf) {
        value = withContext(Dispatchers.Default) {
            val matching = songs.filter { s -> search.isEmpty() || listOf(s.title, s.artist, s.album, s.genre).any { it.contains(search, ignoreCase = true) } }
            val ordered = if (order == null) matching else sortSongs(matching, order)
            if (sectionOf == null) ordered else {
                val sections = songs.map { sectionOf[it.path] }.distinct()
                ordered.sortedBy { sections.indexOf(sectionOf[it.path]) }
            }
        }
    }
    val everyone by produceState(emptyList<ArtistSongs>(), onArtist != null, songs) {
        if (onArtist != null) value = withContext(Dispatchers.Default) { artistGroups(songs).filter { it.name != UNKNOWN_ARTIST } }
    }
    val artistsFound = remember(everyone, search) { if (search.isEmpty()) emptyList() else everyone.filter { it.name.contains(search, ignoreCase = true) }.take(8) }
    val shown = sorted.orEmpty()
    // An artist's page has its sections; sorted by genre or by artist, the songs come under a heading for each.
    val heading: ((Song) -> String)? = when {
        sectionOf != null -> { s -> sectionOf[s.path].orEmpty() }
        order == SortOrder.Genre -> { s -> s.genre.ifEmpty { NO_GENRE } }
        order == SortOrder.Artist -> { s -> primaryArtist(s.artist) }
        else -> null
    }
    val grouped = remember(shown, order, sectionOf) { heading != null && shown.distinctBy { heading(it).lowercase() }.size > 1 }
    val list = rememberLazyListState()
    FollowToTop(list)
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize().imePadding(), state = list, contentPadding = PaddingValues(bottom = bottomPadding + 16.dp)) {
        header()
        item(contentType = "search") {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                SearchField(query, "Songs, artists, albums", { query = it }, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                if (openPlaylist != null) {
                    SortMenu(playlistOrder, listOf(null) + SortOrder.entries.filter { it != SortOrder.Genre }, { it?.label ?: "Playlist order" }) { playlistOrder = it }
                } else {
                    SortMenu(UserLibrary.sortOrder, SortOrder.entries, { it.label }, UserLibrary::sortBy)
                }
            }
        }
        if (onArtist != null && artistsFound.isNotEmpty()) item(contentType = "artists") {
            LazyRow(Modifier.nestedScroll(KeepSwipe), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(artistsFound, key = { it.name.lowercase() }) { artist -> ArtistChip(artist) { onArtist(artist.name) } }
            }
        }
        item(contentType = "play") {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Play", Icons.Rounded.PlayArrow, Accent, Color.Black, Modifier.weight(1f)) { if (shown.isNotEmpty()) actions.play(shown, 0) }
                GlassPill("Shuffle", Icons.Rounded.Shuffle, Modifier.weight(1f)) { actions.shuffle(shown) }
            }
        }
        if (order == SortOrder.Genre && GenreSorter.remaining > 0) {
            item(contentType = "note") {
                Text("Finding genres online, ${GenreSorter.remaining} left…", color = Subtle, fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, top = 4.dp))
            }
        }
        when {
            loading || sorted == null -> items(8, contentType = { "skeleton" }) { SkeletonRow() }
            shown.isEmpty() -> item(contentType = "empty") { EmptyState(if (search.isNotEmpty()) "Nothing matches “$query”" else emptyText) }
            else -> itemsIndexed(shown, key = { _, s -> s.id }, contentType = { _, _ -> "song" }) { i, s ->
                val detail = if (order == SortOrder.Newest || order == SortOrder.Oldest) formatDate(s.dateAdded) else formatTime(s.durationMs)
                Column(Modifier.animateItem(fadeOutSpec = null)) {
                    // Folding shut carries everything below up with it, where a fade would let the next row slide over this one.
                    AnimatedVisibility(s.id !in actions.leaving, exit = shrinkVertically(tween(300)) + fadeOut(tween(180))) {
                    Column {
                    if (grouped && heading != null && (i == 0 || !heading(shown[i - 1]).equals(heading(s), ignoreCase = true))) {
                        Text(
                            heading(s), fontSize = 18.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp),
                        )
                    }
                    // No swiping: a sideways swipe turns to the next tab, and one swipe too far used to offer to delete the song.
                    SongRow(s, s.id == currentId, detail, onMenu = { menuSong = s }) { actions.play(shown, i) }
                    }
                    }
                }
            }
        }
        footer()
    }
    BackToTop(list, bottomPadding)
    }
    menuSong?.let { song ->
        SongMenu(song, openPlaylist, actions.edited, onDelete = { actions.delete(song) }, onClose = { menuSong = null }, offerUndo = actions.offerUndo)
    }
}

/** An order to sort by, as one small dropdown beside the search, so the songs start sooner. */
@Composable
internal fun <T> SortMenu(selected: T, options: List<T>, label: (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.bounceClick { open = true }.height(50.dp).liquidGlass(RoundedCornerShape(18.dp)).padding(start = 12.dp, end = 6.dp)
                .semantics { contentDescription = "Sort by ${label(selected)}" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Rounded.Sort, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label(selected), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            Icon(Icons.Rounded.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }, containerColor = SheetBg, shape = RoundedCornerShape(16.dp)) {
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

// A paused song's row still shows which one it is, without looking like a glitch.
internal val RestBars = floatArrayOf(0.25f, 0.45f, 0.3f, 0.55f)

/** A song in a list. A long press opens its menu, as the three dots do. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongRow(song: Song, isCurrent: Boolean, detail: String, onMenu: () -> Unit, onClick: () -> Unit) {
    val art = rememberArt(song.id, 160)
    Row(
        Modifier.fillMaxWidth().combinedClickable(onLongClick = onMenu, onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtImage(art, Modifier.size(54.dp).clip(RoundedCornerShape(8.dp)), live = isCurrent)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isCurrent) {
                    SpectrumBars(Modifier.size(16.dp), bars = 4, brush = SolidColor(Accent), rest = { RestBars[it] })
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    song.title, color = if (isCurrent) Accent else Color.White, fontSize = 16.sp,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                "${song.artist} • $detail", color = Subtle, fontSize = 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        val liked = UserLibrary.isLiked(song)
        IconButton({ UserLibrary.toggleLiked(song) }) {
            Icon(
                if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (liked) "Remove ${song.title} from Liked songs" else "Like ${song.title}",
                Modifier.size(20.dp), tint = if (liked) Accent else Subtle,
            )
        }
        IconButton(onMenu) { Icon(Icons.Rounded.MoreVert, "More options for ${song.title}", tint = Subtle) }
    }
}

/** An artist found by a search: their picture, name and how many songs; a tap opens their page. */
@Composable
private fun ArtistChip(artist: ArtistSongs, onOpen: () -> Unit) {
    Row(
        Modifier.bounceClick(onOpen).height(56.dp).liquidGlass(RoundedCornerShape(28.dp)).padding(start = 6.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtImage(rememberArt(artist.songs.first().id, 120), Modifier.size(44.dp).clip(CircleShape))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(artist.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Artist · ${songCount(artist.songs.size)}", fontSize = 12.sp, color = Subtle, maxLines = 1)
        }
    }
}

@Composable
internal fun EmptyState(message: String, icon: ImageVector = Icons.Rounded.LibraryMusic) {
    Column(Modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = Subtle, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(16.dp))
        Text(message, color = Subtle, textAlign = TextAlign.Center, fontSize = 15.sp)
    }
}

// ---------- Mini player ----------

private val MiniCover = 72.dp
private val MiniBase = Color(0xFF26262B)

/**
 * The song playing, along the bottom, in the Windows taskbar player's design: the song's colours as a gradient that
 * runs into its cover at the right end, the song, then back, play and next. A tap anywhere else opens the player.
 */
@Composable
fun MiniPlayer(
    song: Song,
    art: Art?,
    isPlaying: Boolean,
    progress: () -> Float,
    onPrevious: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onOpen: () -> Unit,
) {
    // The cover's main colour comes last, beside the cover, so the two run together. Each eases to the next song's.
    val colors = Tint.colors.reversed()
    val stops = List(5) { lerp(MiniBase, colors.colorAt(it / 4f), 0.62f) }
        .mapIndexed { i, stop -> animateColorAsState(stop, tween(450), label = "miniStop$i").value }
    val right = stops.last()
    // Black words where the colours under them are bright, white where they're dark, whichever reads best.
    val ink = if (stops.take(3).map { it.luminance() }.average() > 0.18) Color(0xFF1A1A1A) else Color.White
    Box(
        Modifier.padding(horizontal = 8.dp, vertical = 6.dp).fillMaxWidth().height(66.dp)
            .shadow(12.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onOpen),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.horizontalGradient(stops, endX = if (art != null) size.width - MiniCover.toPx() else size.width))
            // Light along the top and shade along the bottom, so it reads as one rounded piece.
            drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.12f), 0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.16f)))
        }
        if (art != null) {
            Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(MiniCover)) {
                Image(art.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                // From exactly the gradient's last colour, so there's no edge where the cover begins.
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to right, 0.15f to right.copy(alpha = 0.85f), 0.75f to right.copy(alpha = 0f))))
            }
        }
        Row(
            Modifier.fillMaxSize().padding(start = 14.dp, end = if (art != null) MiniCover - 20.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SongChange(song, Modifier.weight(1f)) { shown ->
                Column {
                    Text(shown.title, color = ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.basicMarquee())
                    Text(shown.artist, color = ink.copy(alpha = 0.75f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onPrevious) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(26.dp), tint = ink) }
            IconButton(onToggle) { PlayPauseIcon(isPlaying, Modifier.size(30.dp), tint = ink) }
            IconButton(onNext) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(26.dp), tint = ink) }
        }
        Box(
            Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 14.dp, bottom = 3.dp).fillMaxWidth().height(2.dp)
                .clip(CircleShape).background(ink.copy(alpha = 0.22f))
                .drawBehind { drawRect(ink, size = size.copy(width = size.width * progress().coerceIn(0f, 1f))) },
        )
    }
}
