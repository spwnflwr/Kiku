package com.kiku.player

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sin
import kotlin.random.Random

// what a song's about, read off its title + lyrics. picks what the taskbar player shoots out of the cover
enum class Mood { Love, Sad, Night, Party, Fire, Money, Sea, Rain, Snow, Bloom, Music }

// words per mood. english + a lil tagalog and spanish
private val MOOD_WORDS = mapOf(
    Mood.Love to setOf("love", "lover", "loving", "heart", "hearts", "kiss", "darling", "honey", "romance", "valentine", "mahal", "puso", "pag-ibig", "amor", "corazón", "corazon"),
    Mood.Sad to setOf("cry", "crying", "tears", "tear", "alone", "lonely", "goodbye", "broken", "pain", "sad", "hurt", "sorry", "luha", "iyak", "lungkot", "llorar", "triste"),
    Mood.Night to setOf("night", "moon", "stars", "star", "dream", "dreams", "midnight", "galaxy", "gabi", "buwan", "bituin", "noche", "luna"),
    Mood.Party to setOf("party", "dance", "dancing", "club", "tonight", "shots", "celebrate", "sayaw", "fiesta", "bailar", "baila"),
    Mood.Fire to setOf("fire", "burn", "burning", "flame", "flames", "blaze", "apoy", "fuego"),
    Mood.Money to setOf("money", "cash", "rich", "diamond", "diamonds", "gold", "dollar", "dollars", "pera", "dinero"),
    Mood.Sea to setOf("ocean", "sea", "waves", "beach", "summer", "sunshine", "island", "dagat", "playa", "verano"),
    Mood.Rain to setOf("rain", "raining", "storm", "thunder", "lightning", "ulan", "bagyo", "lluvia"),
    Mood.Snow to setOf("snow", "winter", "frozen", "christmas", "december", "nieve", "pasko"),
    Mood.Bloom to setOf("flower", "flowers", "rose", "roses", "bloom", "garden", "spring", "petals", "bulaklak", "rosas", "flor", "flores"),
)
private val WORD = Regex("""[\p{L}'-]+""")

// the mood w/ the most hits. the title counts triple, its named that for a reason. too few hits = just notes
internal fun moodOf(title: String, lyrics: String): Mood {
    val score = mutableMapOf<Mood, Int>()
    fun count(text: String, weight: Int) {
        for (match in WORD.findAll(text.lowercase())) {
            val word = match.value.trim('\'', '-')
            for ((mood, words) in MOOD_WORDS) if (word in words) score.merge(mood, weight, Int::plus)
        }
    }
    count(title, 3)
    count(lyrics, 1)
    val best = score.maxByOrNull { it.value } ?: return Mood.Music
    return if (best.value >= 3) best.key else Mood.Music
}

// the playing song's mood
object SongMeaning {
    // path + mood of the last song read
    var read by mutableStateOf<Pair<String, Mood>?>(null); internal set

    // null = still reading this one
    fun moodFor(song: Song): Mood? = read?.takeIf { it.first == song.path }?.second

    // same cached lookup the lyrics page uses. radio has no lyrics
    suspend fun follow(song: Song?) {
        if (song == null) return
        val lyrics = if (song.online?.live == true) null else fetchLyrics(song)
        val text = when (lyrics) {
            is Lyrics.Synced -> lyrics.lines.joinToString("\n") { it.text }
            is Lyrics.Plain -> lyrics.text
            else -> ""
        }
        val mood = withContext(Dispatchers.Default) { moodOf(song.title, text) }
        read = song.path to mood
    }
}

// how a mood moves: how many shoot on a kick, one every `trickle` s between, the pull, the sway, how fast the shot eases off
private class Style(val burst: Int, val trickle: Float, val gravity: Dp, val wobble: Dp, val drag: Float = 0f)

private fun styleOf(mood: Mood) = when (mood) {
    // the pill's only 40dp tall, anything w/ real up/down speed is gone in a blink
    Mood.Love -> Style(4, 0.6f, (-6).dp, 2.dp, drag = 1.4f)
    Mood.Sad -> Style(2, 0.35f, 20.dp, 0.dp)
    Mood.Night -> Style(3, 0.4f, 0.dp, 0.dp)
    Mood.Party -> Style(9, 0.5f, 18.dp, 0.dp, drag = 1.3f)
    Mood.Fire -> Style(3, 0.2f, (-10).dp, 2.5.dp)
    Mood.Money -> Style(4, 0.7f, 50.dp, 0.dp, drag = 0.8f)
    Mood.Sea -> Style(2, 0.35f, (-6).dp, 3.dp)
    Mood.Rain -> Style(3, 0.08f, 40.dp, 0.dp)
    Mood.Snow -> Style(2, 0.25f, 4.dp, 3.dp)
    Mood.Bloom -> Style(4, 0.5f, 8.dp, 2.dp, drag = 1.0f)
    Mood.Music -> Style(3, 0.6f, (-4).dp, 2.5.dp, drag = 1.2f)
}

// colours that read on the pill, darker ones on a light taskbar
private fun paletteOf(mood: Mood, onLight: Boolean): List<Color> = when (mood) {
    Mood.Love -> listOf(Color(0xFFFF4D7D), Color(0xFFFF85A8), Color(0xFFFF2E63))
    Mood.Sad -> if (onLight) listOf(Color(0xFF3D7FD6), Color(0xFF5B95E0)) else listOf(Color(0xFF7CC4FF), Color(0xFFA9D8FF))
    Mood.Night -> if (onLight) listOf(Color(0xFFE0A800), Color(0xFF6B7FD6)) else listOf(Color.White, Color(0xFFFFF3B0))
    Mood.Party -> listOf(Color(0xFFFF5E7E), Color(0xFFFFD166), Color(0xFF06D6A0), Color(0xFF4DABF7), Color(0xFFB197FC))
    Mood.Fire -> listOf(Color(0xFFFF7A1A), Color(0xFFFFC845), Color(0xFFFF3D00))
    Mood.Money -> listOf(Color(0xFFFFD45A), Color(0xFFFFC21A))
    Mood.Sea -> if (onLight) listOf(Color(0xFF1C9CC2), Color(0xFF3DB7D9)) else listOf(Color(0xFF9EEBFF), Color(0xFFCFF6FF))
    Mood.Rain -> if (onLight) listOf(Color(0xFF4A6FA8)) else listOf(Color(0xFFA9C7FF))
    Mood.Snow -> if (onLight) listOf(Color(0xFF8FB4D9), Color(0xFFA8C6E6)) else listOf(Color.White, Color(0xFFE3F0FF))
    Mood.Bloom -> listOf(Color(0xFFFFB3C7), Color(0xFFFF8FB1), if (onLight) Color(0xFFE88FB0) else Color(0xFFFFD6E2))
    Mood.Music -> if (onLight) listOf(Color(0xFF3A3A44), Color(0xFF6B6B78)) else listOf(Color.White, Color(0xFFD6D6E0))
}

private class Spark(
    var x: Float, var y: Float, var vx: Float, var vy: Float,
    var turn: Float, val spin: Float, val life: Float, val side: Float, val color: Color, val diamond: Boolean,
) {
    var age = 0f
}

// the pill's sparks + clock. mutated while drawing, never compose state
private class Sparks {
    val alive = ArrayList<Spark>()
    var song: String? = null
    var searching = true
    var last = 0L
    var lastKick = 0f
    var sinceTrickle = 0f
    var sweep = 0f
}

private const val MAX_SPARKS = 28

// shoots the song's mood out of the cover on every kick. each new song gets a light sweeping the pill first, thats it reading the meaning
@Composable
internal fun MoodSparks(song: String, mood: Mood?, playing: Boolean, onLight: Boolean, coverWidth: Dp, modifier: Modifier = Modifier) {
    val sparks = remember { Sparks() }
    Canvas(modifier) {
        val kick = Spectrum.kick() // also the clock: redrawn every beat-clock tick
        val now = System.nanoTime()
        val dt = if (sparks.last == 0L) 0f else ((now - sparks.last) / 1e9f).coerceIn(0f, 0.1f)
        sparks.last = now
        if (song != sparks.song) {
            sparks.song = song
            sparks.searching = true
            sparks.sweep = 0f
            sparks.alive.clear()
        }
        if (!playing) {
            sparks.alive.clear()
            return@Canvas
        }
        if (sparks.searching) {
            // always one full pass, cached lyrics come back so fast u'd never see it
            sparks.sweep += dt / 1.4f
            if (sparks.sweep >= 1f) {
                sparks.sweep = 0f
                sparks.searching = mood == null
            }
            val band = 26.dp.toPx()
            val at = -band + (size.width + 2 * band) * sparks.sweep
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.26f), Color.Transparent), at - band, at + band), blendMode = BlendMode.Plus)
            return@Canvas
        }
        val style = styleOf(mood ?: return@Canvas)
        val cover = coverWidth.toPx()
        // kicks often peak ~0.4, 0.5 barely ever fired
        if (kick > 0.25f && sparks.lastKick <= 0.25f) repeat(style.burst) { spawn(sparks.alive, mood, cover, onLight) }
        sparks.lastKick = kick
        sparks.sinceTrickle += dt
        if (sparks.sinceTrickle >= style.trickle) {
            sparks.sinceTrickle = 0f
            spawn(sparks.alive, mood, cover, onLight)
        }
        val pull = style.gravity.toPx()
        val sway = style.wobble.toPx() * 6f
        val each = sparks.alive.iterator()
        while (each.hasNext()) {
            val s = each.next()
            s.age += dt
            if (s.age >= s.life) {
                each.remove()
                continue
            }
            s.vx *= 1f - (style.drag * dt).coerceAtMost(1f)
            s.vy += pull * dt
            s.x += (s.vx + sway * sin(s.age * 6f + s.spin)) * dt
            s.y += s.vy * dt
            s.turn += s.spin * dt
            val t = s.age / s.life
            val twinkle = if (mood == Mood.Night) 0.55f + 0.45f * sin(s.age * 9f + s.spin) else 1f
            val alpha = (t / 0.12f).coerceAtMost(1f) * ((1f - t) / 0.45f).coerceAtMost(1f) * twinkle
            drawSpark(mood, s, alpha.coerceIn(0f, 1f))
        }
    }
}

// where it starts, how fast, how big, how long. dp numbers, scaled here
private fun DrawScope.spawn(alive: MutableList<Spark>, mood: Mood, cover: Float, onLight: Boolean) {
    if (alive.size >= MAX_SPARKS) return
    val r = Random
    fun pick(a: Float, b: Float) = a + r.nextFloat() * (b - a)
    val dp = density
    val open = (size.width - cover).coerceAtLeast(size.width * 0.5f)
    val start = when (mood) {
        Mood.Sad, Mood.Rain, Mood.Snow -> Offset(r.nextFloat() * open, -6 * dp) // fall from the top
        Mood.Fire, Mood.Sea -> Offset(r.nextFloat() * open, size.height + 6 * dp) // rise from the bottom
        Mood.Night -> Offset(r.nextFloat() * open, pick(4f, 36f) * dp) // twinkle anywhere
        else -> Offset(size.width - cover * 0.55f, size.height / 2 + pick(-6f, 6f) * dp) // shot out of the cover
    }
    val (vx, vy) = when (mood) {
        Mood.Love -> pick(-160f, -90f) to pick(-12f, 4f)
        Mood.Sad -> pick(-10f, -4f) to pick(25f, 40f)
        Mood.Night -> pick(-16f, -6f) to 0f
        Mood.Party -> pick(-220f, -70f) to pick(-22f, 12f)
        Mood.Fire -> pick(-30f, -8f) to pick(-45f, -25f)
        Mood.Money -> pick(-140f, -80f) to pick(-40f, -22f)
        Mood.Sea -> pick(-12f, -2f) to pick(-30f, -15f)
        Mood.Rain -> pick(-30f, -20f) to pick(110f, 150f)
        Mood.Snow -> pick(-10f, -2f) to pick(12f, 22f)
        Mood.Bloom -> pick(-130f, -60f) to pick(-10f, 5f)
        Mood.Music -> pick(-140f, -80f) to pick(-12f, 2f)
    }
    val side = when (mood) {
        Mood.Rain -> 9f
        Mood.Snow, Mood.Fire -> pick(2.4f, 4f)
        Mood.Party -> pick(5f, 6.5f)
        Mood.Night -> pick(4.5f, 7f)
        else -> pick(6.5f, 9f)
    }
    val life = when (mood) {
        Mood.Night -> 2.2f
        Mood.Rain -> 0.5f
        Mood.Sad, Mood.Snow, Mood.Sea, Mood.Fire -> 1.6f
        else -> 1.5f
    } * pick(0.85f, 1.15f)
    val palette = paletteOf(mood, onLight)
    val diamond = mood == Mood.Money && r.nextFloat() < 0.3f
    alive += Spark(
        start.x, start.y, vx * dp, vy * dp,
        turn = pick(0f, 360f), spin = pick(-180f, 180f), life = life, side = side * dp,
        color = if (diamond) Color(0xFF9FE8FF) else palette[r.nextInt(palette.size)], diamond = diamond,
    )
}

private fun DrawScope.drawSpark(mood: Mood, s: Spark, alpha: Float) {
    val at = Offset(s.x, s.y)
    val r = s.side
    when (mood) {
        Mood.Love -> drawPath(heart(at, r), s.color, alpha)
        Mood.Sad -> {
            drawCircle(s.color, r * 0.55f, at, alpha)
            drawPath(polygon(at.x - r * 0.5f, at.y - r * 0.1f, at.x, at.y - r * 1.3f, at.x + r * 0.5f, at.y - r * 0.1f), s.color, alpha)
        }
        Mood.Night -> drawPath(sparkle(at, r), s.color, alpha)
        Mood.Party -> rotate(s.turn, at) { drawRect(s.color, Offset(at.x - r * 0.4f, at.y - r * 0.9f), Size(r * 0.8f, r * 1.8f), alpha) }
        Mood.Fire -> {
            drawCircle(s.color, r * 1.8f, at, alpha * 0.3f, blendMode = BlendMode.Plus)
            drawCircle(s.color, r, at, alpha)
        }
        Mood.Money -> if (s.diamond) {
            drawPath(polygon(at.x, at.y - r, at.x + r * 0.7f, at.y, at.x, at.y + r, at.x - r * 0.7f, at.y), s.color, alpha)
        } else {
            drawCircle(s.color, r * 0.8f, at, alpha)
            drawCircle(Color(0xFFB8860B), r * 0.5f, at, alpha, style = Stroke(r * 0.18f))
        }
        Mood.Sea -> {
            drawCircle(s.color, r * 0.8f, at, alpha, style = Stroke(r * 0.2f))
            drawCircle(s.color, r * 0.18f, Offset(at.x - r * 0.3f, at.y - r * 0.3f), alpha)
        }
        Mood.Rain -> drawLine(s.color, at, Offset(at.x + s.vx * 0.04f, at.y + s.vy * 0.04f), r * 0.25f, alpha = alpha * 0.8f)
        Mood.Snow -> drawCircle(s.color, r, at, alpha)
        Mood.Bloom -> rotate(s.turn, at) {
            // pointy ends, ovals looked like eggs
            drawPath(Path().apply {
                moveTo(at.x, at.y - r * 0.85f)
                quadraticBezierTo(at.x + r * 0.75f, at.y, at.x, at.y + r * 0.85f)
                quadraticBezierTo(at.x - r * 0.75f, at.y, at.x, at.y - r * 0.85f)
                close()
            }, s.color, alpha)
        }
        Mood.Music -> rotate(-20f, at) {
            // head, stem, flag. addOval not drawOval, proguard has already eaten one compose api it hadnt seen
            drawPath(Path().apply { addOval(Rect(at.x - r * 0.55f, at.y - r * 0.4f, at.x + r * 0.55f, at.y + r * 0.4f)) }, s.color, alpha)
            drawLine(s.color, Offset(at.x + r * 0.48f, at.y), Offset(at.x + r * 0.48f, at.y - r * 1.9f), r * 0.2f, alpha = alpha)
            drawLine(s.color, Offset(at.x + r * 0.48f, at.y - r * 1.9f), Offset(at.x + r * 1.1f, at.y - r * 1.4f), r * 0.2f, alpha = alpha)
        }
    }
}

// quads only, same reason as addOval
private fun heart(at: Offset, r: Float) = Path().apply {
    val x = at.x
    val y = at.y
    moveTo(x, y + r * 0.75f)
    quadraticBezierTo(x - r, y + r * 0.05f, x - r * 0.95f, y - r * 0.35f)
    quadraticBezierTo(x - r * 0.9f, y - r * 0.95f, x - r * 0.45f, y - r * 0.95f)
    quadraticBezierTo(x - r * 0.05f, y - r * 0.95f, x, y - r * 0.5f)
    quadraticBezierTo(x + r * 0.05f, y - r * 0.95f, x + r * 0.45f, y - r * 0.95f)
    quadraticBezierTo(x + r * 0.9f, y - r * 0.95f, x + r * 0.95f, y - r * 0.35f)
    quadraticBezierTo(x + r, y + r * 0.05f, x, y + r * 0.75f)
    close()
}

// 4 point twinkle
private fun sparkle(at: Offset, r: Float): Path {
    val k = r * 0.28f
    return polygon(at.x, at.y - r, at.x + k, at.y - k, at.x + r, at.y, at.x + k, at.y + k, at.x, at.y + r, at.x - k, at.y + k, at.x - r, at.y, at.x - k, at.y - k)
}

// x,y pairs
private fun polygon(vararg xy: Float) = Path().apply {
    moveTo(xy[0], xy[1])
    for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1])
    close()
}
