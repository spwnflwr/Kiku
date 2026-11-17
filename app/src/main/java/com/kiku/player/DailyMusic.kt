package com.kiku.player

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.telephony.TelephonyManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------- Choosing the song ----------

/** The weather, the genres that suit it, and the colours of its card. */
enum class Weather(val label: String, val moods: Set<String>, val top: Color, val bottom: Color) {
    Clear("Clear", setOf("Pop", "Dance", "Electronic", "K-Pop", "Latin", "Reggae"), Color(0xFF2E6BE6), Color(0xFF123066)),
    Cloudy("Cloudy", setOf("Alternative", "Singer/Songwriter", "Indie Pop", "Pop"), Color(0xFF4A5A78), Color(0xFF1E2636)),
    Rain("Rainy", setOf("R&B/Soul", "Singer/Songwriter", "Jazz", "Alternative", "Instrumental"), Color(0xFF2C3E5C), Color(0xFF111A2B)),
    Storm("Stormy", setOf("Rock", "Hard Rock", "Metal", "Hip-Hop/Rap", "Alternative"), Color(0xFF3A2C5C), Color(0xFF120E24)),
    Snow("Snowy", setOf("Christmas", "Holiday", "Classical", "Jazz", "Singer/Songwriter"), Color(0xFF5B7FA6), Color(0xFF1E2F45)),
}

/** Open-Meteo reports weather as a WMO code. */
internal fun weatherFromCode(code: Int): Weather = when (code) {
    0, 1 -> Weather.Clear
    in 51..67, in 80..82 -> Weather.Rain
    in 71..77, 85, 86 -> Weather.Snow
    in 95..99 -> Weather.Storm
    else -> Weather.Cloudy
}

internal class ChartSong(val title: String, val artist: String, val artUrl: String, val genre: String)

/** Prefers songs whose genre suits the weather. The day number keeps the pick the same all day and different tomorrow. */
internal fun pickForToday(chart: List<ChartSong>, weather: Weather?, day: Long): ChartSong? {
    if (chart.isEmpty()) return null
    val fitting = chart.filter { weather != null && it.genre in weather.moods }.ifEmpty { chart }
    return fitting[day.mod(fitting.size)]
}

data class DailyPick(
    val day: Long,
    val weather: Weather?,
    val isDay: Boolean,
    val temperature: Int?,
    val country: String,
    val title: String,
    val artist: String,
    val artUrl: String,
)

// ---------- Fetching it ----------

/**
 * Music of the Day: today's weather (Open-Meteo, free and with no key to leak) plus what's popular in the person's
 * country (Apple's public chart). It's opt-in, runs once a day, and never stores the location. Only coordinates rounded
 * to about 10 km ever leave the phone.
 */
object DailyMusic {
    var turnedOn by mutableStateOf(false); private set
    var hidden by mutableStateOf(false); private set
    var pick by mutableStateOf<DailyPick?>(null); private set
    var failed by mutableStateOf(false); private set
    private var prefs: SharedPreferences? = null

    fun attach(context: Context) {
        if (prefs != null) return
        val saved = context.getSharedPreferences("kiku", Context.MODE_PRIVATE)
        prefs = saved
        turnedOn = saved.getBoolean("daily_on", false)
        hidden = saved.getBoolean("daily_hidden", false)
        pick = saved.getString("daily_pick", null)?.let { runCatching { decode(it) }.getOrNull() }?.takeIf { it.day == LocalDate.now().toEpochDay() }
    }

    fun turnOn() {
        turnedOn = true
        hidden = false
        prefs?.edit()?.putBoolean("daily_on", true)?.putBoolean("daily_hidden", false)?.apply()
    }

    fun hide() {
        hidden = true
        turnedOn = false
        pick = null
        prefs?.edit()?.putBoolean("daily_on", false)?.putBoolean("daily_hidden", true)?.remove("daily_pick")?.apply()
    }

    fun retry() {
        failed = false
    }

    /** The day changed while Kiku stayed open, so yesterday's song makes way for a new one. */
    fun dropIfOld() {
        if (pick != null && pick?.day != LocalDate.now().toEpochDay()) pick = null
    }

    suspend fun refresh(context: Context) {
        failed = false
        val coordinates = approximateLocation(context)
        val result = withContext(Dispatchers.IO) { runCatching { fetch(context, coordinates) }.getOrNull() }
        pick = result
        failed = result == null
        result?.let { prefs?.edit()?.putString("daily_pick", encode(it))?.apply() }
    }

    private fun fetch(context: Context, coordinates: Pair<Double, Double>?): DailyPick? {
        var code = countryCode(context)
        val weather = (coordinates ?: timeZoneCity(code))?.let { (latitude, longitude) ->
            runCatching {
                val json = httpGet("https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude&current=temperature_2m,weather_code,is_day")
                JSONObject(json!!).getJSONObject("current")
            }.getOrNull()
        }
        fun chartFor(country: String) = runCatching { parseChart(httpGet("https://itunes.apple.com/$country/rss/topsongs/limit=25/json")!!) }.getOrNull()
        // An unsupported country gets an error instead of a chart, so fall back to the US one.
        val chart = chartFor(code) ?: chartFor("us").also { code = "us" } ?: return null
        val today = weather?.let { weatherFromCode(it.getInt("weather_code")) }
        val day = LocalDate.now().toEpochDay()
        val song = pickForToday(chart, today, day) ?: return null
        return DailyPick(
            day, today,
            isDay = weather?.optInt("is_day", 1) != 0,
            temperature = weather?.getDouble("temperature_2m")?.roundToInt(),
            country = Locale("", code.uppercase()).displayCountry,
            title = song.title, artist = song.artist, artUrl = song.artUrl,
        )
    }

    private fun parseChart(json: String): List<ChartSong> {
        fun JSONObject.label(key: String) = getJSONObject(key).getString("label")
        val entries = JSONObject(json).getJSONObject("feed").getJSONArray("entry")
        return List(entries.length()) { i ->
            val entry = entries.getJSONObject(i)
            val images = entry.getJSONArray("im:image")
            ChartSong(
                entry.label("im:name"),
                entry.label("im:artist"),
                images.getJSONObject(images.length() - 1).getString("label").replace("170x170", "300x300"),
                entry.getJSONObject("category").getJSONObject("attributes").getString("label"),
            )
        }
    }

    /** The time zone first: a phone's network agrees with it anyway, and it's what emulators with a made-up SIM get right. */
    private fun countryCode(context: Context): String {
        val phone = context.getSystemService(TelephonyManager::class.java)
        val zone = runCatching { android.icu.util.TimeZone.getRegion(TimeZone.getDefault().id) }.getOrNull()
        return listOf(zone, phone?.networkCountryIso, phone?.simCountryIso, Locale.getDefault().country)
            .firstOrNull { it != null && it.length == 2 && it.all(Char::isLetter) }
            ?.lowercase() ?: "us"
    }

    /** With no location to go on (refused, or no fix), the main city of the phone's time zone is close enough for the weather. */
    private fun timeZoneCity(country: String): Pair<Double, Double>? = runCatching {
        val zone = TimeZone.getDefault().id
        if ('/' !in zone || zone.startsWith("Etc/")) return null
        val city = URLEncoder.encode(zone.substringAfterLast('/').replace('_', ' '), "UTF-8")
        val places = JSONObject(httpGet("https://geocoding-api.open-meteo.com/v1/search?name=$city&count=5")!!).getJSONArray("results")
        val place = (0 until places.length()).map(places::getJSONObject).first { it.getString("country_code").equals(country, ignoreCase = true) }
        place.getDouble("latitude") to place.getDouble("longitude")
    }.getOrNull()

    /** Rounded to one decimal, about 10 km: enough for the weather, not enough to say where someone is. */
    private suspend fun approximateLocation(context: Context): Pair<Double, Double>? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        return runCatching {
            val known = manager.getProviders(true).mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }
            val location = known ?: withTimeoutOrNull(6_000) { singleFix(manager) }
            location?.let { (it.latitude * 10).roundToInt() / 10.0 to (it.longitude * 10).roundToInt() / 10.0 }
        }.getOrNull()
    }

    @Suppress("DEPRECATION") // the replacement needs Android 11; this works on every version Kiku supports
    private suspend fun singleFix(manager: LocationManager): Location? = suspendCancellableCoroutine { waiting ->
        val provider = manager.getProviders(true).firstOrNull { it != LocationManager.PASSIVE_PROVIDER }
        if (provider == null) {
            waiting.resume(null)
            return@suspendCancellableCoroutine
        }
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (waiting.isActive) waiting.resume(location)
            }

            // Android 9 and 10 call these and have no default for them.
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }
        manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
        waiting.invokeOnCancellation { manager.removeUpdates(listener) }
    }

    private fun encode(p: DailyPick) = JSONObject()
        .put("day", p.day).put("weather", p.weather?.name).put("isDay", p.isDay).put("temperature", p.temperature)
        .put("country", p.country).put("title", p.title).put("artist", p.artist).put("art", p.artUrl).toString()

    private fun decode(text: String): DailyPick {
        val j = JSONObject(text)
        return DailyPick(
            j.getLong("day"),
            Weather.entries.firstOrNull { it.name == j.optString("weather") },
            j.getBoolean("isDay"),
            if (j.isNull("temperature")) null else j.getInt("temperature"),
            j.getString("country"), j.getString("title"), j.getString("artist"), j.getString("art"),
        )
    }
}

// ---------- The card ----------

@Composable
internal fun DailyCard(songs: List<Song>, onPlaySong: (Song) -> Unit, onFindOnline: (String) -> Unit) {
    if (DailyMusic.hidden) return
    val context = LocalContext.current
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { DailyMusic.turnOn() }
    LifecycleResumeEffect(Unit) {
        DailyMusic.dropIfOld()
        onPauseOrDispose {}
    }
    LaunchedEffect(DailyMusic.turnedOn, DailyMusic.pick == null, DailyMusic.failed) {
        if (DailyMusic.turnedOn && DailyMusic.pick == null && !DailyMusic.failed) DailyMusic.refresh(context)
    }
    val pick = DailyMusic.pick
    val shape = RoundedCornerShape(24.dp)
    Box(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp).fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(pick?.weather?.top ?: DefaultArtColor, pick?.weather?.bottom ?: Color(0xFF17161C))))
            .liquidGlass(shape, tint = Color.Transparent),
    ) {
        if (pick != null) WeatherScene(pick.weather, pick.isDay, Modifier.matchParentSize())
        AnimatedContent(
            when {
                !DailyMusic.turnedOn -> "invite"
                pick != null -> "pick"
                DailyMusic.failed -> "failed"
                else -> "loading"
            },
            transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(150)) },
            label = "dailyCard",
        ) { state ->
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("MUSIC OF THE DAY", fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, color = Color.White.copy(alpha = 0.85f))
                Spacer(Modifier.height(8.dp))
                when (state) {
                    "invite" -> {
                        Text("A song for today's weather, from what's popular in your country.", fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(6.dp))
                        Text("Uses your approximate location, rounded to about 10 km and never saved.", fontSize = 12.sp, lineHeight = 17.sp, color = Color.White.copy(alpha = 0.7f))
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            PillButton("Turn on", Icons.Rounded.WbSunny, Color.White, Color.Black, Modifier.width(140.dp)) {
                                askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                            }
                            TextButton(DailyMusic::hide) { Text("Not now", color = Color.White.copy(alpha = 0.8f)) }
                        }
                    }
                    "loading" -> Text("Checking today's weather…", fontSize = 15.sp, color = Color.White.copy(alpha = 0.8f))
                    "failed" -> {
                        Text("Couldn't get today's music.", fontSize = 15.sp, color = Color.White.copy(alpha = 0.8f))
                        Spacer(Modifier.height(10.dp))
                        PillButton("Try again", Icons.Rounded.Refresh, Color.White.copy(alpha = 0.18f), Color.White, Modifier.width(150.dp)) { DailyMusic.retry() }
                    }
                    else -> if (pick != null) PickRow(pick, songs, onPlaySong, onFindOnline)
                }
            }
        }
    }
}

@Composable
private fun PickRow(pick: DailyPick, songs: List<Song>, onPlaySong: (Song) -> Unit, onFindOnline: (String) -> Unit) {
    val cover by produceState<ImageBitmap?>(null, pick.artUrl) {
        value = withContext(Dispatchers.IO) {
            runCatching { URL(pick.artUrl).openStream().use { BitmapFactory.decodeStream(it) }!!.asImageBitmap() }.getOrNull()
        }
    }
    val owned = remember(songs, pick) { songs.firstOrNull { normalized(it.title) == normalized(pick.title) && normalized(it.artist) == normalized(pick.artist) } }
    val forecast = listOfNotNull(pick.weather?.label, pick.temperature?.let { "$it°" }).joinToString("  ·  ")
    if (forecast.isNotEmpty()) {
        Text(forecast, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            val image = cover
            if (image != null) Image(image, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            else Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.5f))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(pick.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(pick.artist, fontSize = 14.sp, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Popular in ${pick.country}", fontSize = 12.sp, color = Color.White.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Spacer(Modifier.height(12.dp))
    if (owned != null) {
        PillButton("Play", Icons.Rounded.PlayArrow, Color.White, Color.Black, Modifier.fillMaxWidth()) { onPlaySong(owned) }
    } else {
        PillButton("Find online", Icons.Rounded.Public, Color.White, Color.Black, Modifier.fillMaxWidth()) { onFindOnline("${pick.artist} ${pick.title}") }
    }
}

// ---------- The animated sky behind it ----------

@Composable
private fun WeatherScene(weather: Weather?, isDay: Boolean, modifier: Modifier) {
    // A gentle 20 frames a second: this sits on the home screen and shouldn't work the phone hard.
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Motion.calm) {
        val start = System.nanoTime()
        while (!Motion.calm) { // with lighter effects or no animations, the sky stands still
            time.floatValue = (System.nanoTime() - start) / 1e9f
            delay(50)
        }
    }
    Canvas(modifier) {
        val t = time.floatValue
        when (weather) {
            Weather.Clear -> if (isDay) sun(t) else stars(t)
            Weather.Cloudy -> clouds(t, 0.2f)
            Weather.Rain -> {
                clouds(t, 0.14f)
                rain(t, drops = 36, speed = 1f)
            }
            Weather.Storm -> {
                clouds(t, 0.1f)
                rain(t, drops = 60, speed = 1.5f)
                // A flash every few seconds.
                val flash = (t % 5f)
                if (flash < 0.12f) drawRect(Color.White.copy(alpha = 0.2f * (1f - flash / 0.12f)))
            }
            Weather.Snow -> {
                clouds(t, 0.12f)
                snow(t)
            }
            null -> Unit
        }
    }
}

private fun DrawScope.sun(t: Float) {
    val hub = Offset(size.width * 0.86f, size.height * 0.14f)
    val radius = size.minDimension * 0.15f
    drawCircle(Brush.radialGradient(listOf(Color(0x66FFD54F), Color.Transparent), hub, radius * 3.4f), radius * 3.4f, hub)
    drawCircle(Color(0xFFFFD54F), radius, hub)
    for (ray in 0 until 12) {
        val angle = ray * (PI / 6) + t * 0.25
        val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
        drawLine(Color(0xAAFFD54F), hub + direction * (radius * 1.3f), hub + direction * (radius * 1.8f), 3.dp.toPx(), StrokeCap.Round)
    }
}

private fun DrawScope.stars(t: Float) {
    for (star in 0 until 26) {
        val x = (star * 137.5f % 100f) / 100f
        val y = (star * 61.8f % 100f) / 100f
        val twinkle = 0.35f + 0.65f * ((sin(t * 1.4f + star) + 1f) / 2f)
        drawCircle(Color.White.copy(alpha = 0.7f * twinkle), 1.4.dp.toPx(), Offset(size.width * x, size.height * y * 0.7f))
    }
}

private fun DrawScope.clouds(t: Float, alpha: Float) {
    for (cloud in 0 until 3) {
        val span = size.width * 1.4f
        val x = ((t * (9f + cloud * 5f) + cloud * span / 3f) % span) - size.width * 0.2f
        val y = size.height * (0.1f + cloud * 0.12f)
        val puff = size.minDimension * (0.15f - cloud * 0.02f)
        val color = Color.White.copy(alpha = alpha)
        drawCircle(color, puff, Offset(x, y))
        drawCircle(color, puff * 0.8f, Offset(x + puff * 1.1f, y + puff * 0.15f))
        drawCircle(color, puff * 0.7f, Offset(x - puff * 1.0f, y + puff * 0.2f))
    }
}

private fun DrawScope.rain(t: Float, drops: Int, speed: Float) {
    for (drop in 0 until drops) {
        val x = (drop * 73.1f % 100f) / 100f * size.width
        val fall = (t * speed * (0.55f + (drop % 5) * 0.08f) + drop * 0.37f) % 1f
        val y = fall * size.height
        drawLine(Color.White.copy(alpha = 0.28f), Offset(x, y), Offset(x - 2.dp.toPx(), y + 10.dp.toPx()), 1.2.dp.toPx(), StrokeCap.Round)
    }
}

private fun DrawScope.snow(t: Float) {
    for (flake in 0 until 30) {
        val fall = (t * (0.08f + (flake % 4) * 0.02f) + flake * 0.41f) % 1f
        val x = (flake * 59.3f % 100f) / 100f * size.width + sin(t + flake) * 6.dp.toPx()
        drawCircle(Color.White.copy(alpha = 0.6f), (1.2f + flake % 3).dp.toPx(), Offset(x, fall * size.height))
    }
}
