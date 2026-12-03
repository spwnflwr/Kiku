package com.kiku.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

// downloads, the windows updater look: kiku's logo builds itself on a light card, songs as steps under it
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadsSheet(onClose: () -> Unit) {
    val downloads = Soulseek.downloads.toList()
    val going = downloads.filter { it.stage != Stage.Done }
    val done = downloads.filter { it.stage == Stage.Done }
    val speed = rememberSpeed(Unit) { Soulseek.downloads.filter { it.active }.sumOf { it.received } }
    val summary = summarize(downloads, speed)
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = SheetBg, contentColor = Color.White) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text(summary.eyebrow, fontSize = 13.sp, color = Subtle)
            Text(summary.title, fontSize = 30.sp, letterSpacing = (-0.5).sp, modifier = Modifier.padding(top = 2.dp))
            BuildCard(summary, Modifier.padding(top = 16.dp).fillMaxWidth().heightIn(min = 140.dp))
        }
        LazyColumn(Modifier.heightIn(max = 420.dp).navigationBarsPadding(), contentPadding = PaddingValues(start = 24.dp, end = 12.dp, top = 22.dp, bottom = 16.dp)) {
            if (downloads.isEmpty()) item(key = "empty") {
                Text("Songs you download show up here, with how far along each one is.", fontSize = 14.sp, color = Subtle)
            }
            items(going, key = { System.identityHashCode(it) }, contentType = { "going" }) { DownloadStep(it) }
            if (done.isNotEmpty()) {
                item(key = "library", contentType = "label") {
                    Text(
                        "IN YOUR LIBRARY", fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, color = Color.White.copy(alpha = 0.45f),
                        modifier = Modifier.padding(top = if (going.isEmpty()) 0.dp else 6.dp, bottom = 12.dp),
                    )
                }
                items(done, key = { System.identityHashCode(it) }, contentType = { "done" }) { FinishedStep(it) }
            }
        }
    }
}

// what the sheet says, worked out from the downloads alone so KikuTest can check it
internal data class DownloadsSummary(
    val eyebrow: String,
    val title: String,
    // the light card
    val label: String,
    val big: String,
    val note: String,
    val progress: Float,
    val moving: Boolean,
)

internal fun summarize(downloads: List<Download>, speed: Long): DownloadsSummary {
    val active = downloads.filter { it.active }
    if (active.isNotEmpty()) {
        val got = active.sumOf { it.received }
        val total = active.sumOf { it.total }
        val progress = if (total > 0) got.toFloat() / total else 0f
        return DownloadsSummary(
            eyebrow = "Downloading ${songCount(active.size)}",
            title = "Almost there.",
            label = "Downloading",
            big = "${(progress * 100).toInt()}%",
            note = megabytes(got, total) + if (speed > 0) " · ${speedText(speed)}" else "",
            progress = progress,
            moving = true,
        )
    }
    val done = downloads.count { it.stage == Stage.Done }
    return DownloadsSummary(
        eyebrow = if (done > 0) "${songCount(done)} in your library" else "Downloads",
        title = when {
            done > 0 -> "All done."
            downloads.isNotEmpty() -> "Didn't make it."
            else -> "Nothing yet."
        },
        label = "In your library",
        big = "$done",
        note = when (done) {
            0 -> "Nothing downloaded yet"
            1 -> "song downloaded"
            else -> "songs downloaded"
        },
        // all done = the whole logo
        progress = if (done > 0) 1f else 0f,
        moving = false,
    )
}

// the line under a song on its way
internal fun downloadStatus(download: Download, speed: Long): String {
    val uploader = download.result.uploader
    return when (download.stage) {
        Stage.Downloading -> megabytes(download.received, download.total) +
            if (speed > 0) " · ${speedText(speed)} · ${timeLeft((download.total - download.received) / speed)}" else ""
        Stage.Connecting -> download.note ?: "Asking $uploader…"
        Stage.Queued -> download.note?.let { "$it at $uploader" } ?: "Waiting for $uploader to send it"
        Stage.Failed -> download.note ?: "Couldn't download this one. Tap to try again."
        Stage.Done -> "In your library"
    }
}

internal fun megabytes(got: Long, total: Long) = "%.1f of %.1f MB".format(got / 1_048_576f, total / 1_048_576f)

internal fun speedText(bytesPerSecond: Long) =
    if (bytesPerSecond >= 1_048_576) "%.1f MB/s".format(bytesPerSecond / 1_048_576f) else "${maxOf(1, bytesPerSecond / 1024)} KB/s"

internal fun timeLeft(seconds: Long) = when {
    seconds < 60 -> "${maxOf(1, seconds)} s left"
    seconds < 3_600 -> "${(seconds + 30) / 60} min left"
    else -> "over an hour left"
}

private val CardWhite = Color(0xFFECEEF2)
private val CardInk = Color(0xFF141418)
private val CardMuted = Color(0xFF596070)

// light card, logo builds w/ progress (50% = half a logo), waves rise behind
@Composable
private fun BuildCard(summary: DownloadsSummary, modifier: Modifier) {
    val built by animateFloatAsState(summary.progress.coerceIn(0f, 1f), tween(900), label = "build")
    val tint = Tint.colors
    val wave = if (tint === Tint.Plain || tint === Tint.Rainbow) Color(0xFFCBD4E4) else lerp(tint.first(), CardWhite, 0.62f)
    // drift only while something's coming in, its a redraw every frame
    val drift = if (summary.moving && !Motion.calm) {
        rememberInfiniteTransition(label = "wave").animateFloat(0f, 1f, infiniteRepeatable(tween(3600, easing = LinearEasing)), label = "drift")
    } else null
    Box(modifier.clip(RoundedCornerShape(18.dp)).background(CardWhite)) {
        Canvas(Modifier.matchParentSize()) {
            val t = drift?.value ?: 0f
            drawWave(lerp(wave, CardWhite, 0.45f), built, 0.35f - t, 8.dp.toPx(), 7.dp.toPx())
            drawWave(wave, built, t, 6.dp.toPx(), 0f)
        }
        Row(Modifier.padding(horizontal = 22.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(58.dp)) {
                LogoMark(Modifier.fillMaxWidth(), color = Color.Black.copy(alpha = 0.075f))
                LogoMark(Modifier.fillMaxWidth(), progress = built, color = CardInk)
            }
            Spacer(Modifier.width(24.dp))
            Column {
                Text(summary.label, fontSize = 12.5.sp, color = CardMuted)
                Text(summary.big, fontSize = 42.sp, lineHeight = 46.sp, fontWeight = FontWeight.Light, color = CardInk, maxLines = 1)
                Text(summary.note, fontSize = 12.5.sp, color = CardMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// wave, level 0..1 from the bottom
private fun DrawScope.drawWave(color: Color, level: Float, shift: Float, amplitude: Float, lift: Float) {
    val top = size.height * (1f - level) - lift
    val edge = Path().apply {
        moveTo(0f, size.height)
        for (i in 0..48) {
            val x = size.width * i / 48f
            lineTo(x, top + amplitude * sin((x / size.width + shift) * 2f * PI.toFloat()))
        }
        lineTo(size.width, size.height)
        close()
    }
    drawPath(edge, color)
}

// song on its way
@Composable
private fun DownloadStep(download: Download) {
    val result = download.result
    val failed = download.stage == Stage.Failed
    val coming = download.stage == Stage.Downloading
    val speed = rememberSpeed(download) { download.received }
    Row(
        Modifier.fillMaxWidth()
            .then(if (failed) Modifier.clickable { Soulseek.download(listOf(result)) } else Modifier)
            .padding(bottom = 18.dp),
    ) {
        StepMark(download.stage, Modifier.padding(top = 2.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(result.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (coming) Color.White else Color.White.copy(alpha = 0.7f))
            Text(
                listOf(result.artist.ifEmpty { "Unknown artist" }, result.format).filter { it.isNotBlank() }.joinToString(" · "),
                fontSize = 12.5.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(downloadStatus(download, speed), fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (failed) Amber else Subtle, modifier = Modifier.padding(top = 3.dp))
            if (coming) ThinBar(download.fraction, Modifier.padding(top = 10.dp).fillMaxWidth(0.9f))
        }
        if (failed) StepAction(Icons.Rounded.Refresh, "Try again", Amber) { Soulseek.download(listOf(result)) }
        else StepAction(Icons.Rounded.Close, "Cancel", Color.White.copy(alpha = 0.55f)) { Soulseek.cancel(download) }
    }
}

// done row
@Composable
private fun FinishedStep(download: Download) {
    val result = download.result
    Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        StepMark(Stage.Done)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(result.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White.copy(alpha = 0.88f))
            Text(
                listOf(result.artist.ifEmpty { "Unknown artist" }, result.format).filter { it.isNotBlank() }.joinToString(" · "),
                fontSize = 12.5.sp, color = Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

// step marks like the installer: pulse = waiting, dot = coming, tick = done
@Composable
private fun StepMark(stage: Stage, modifier: Modifier = Modifier) {
    val accent = Accent
    val waiting = stage == Stage.Connecting || stage == Stage.Queued
    val pulse = if (waiting && !Motion.calm) {
        rememberInfiniteTransition(label = "ask").animateFloat(0.2f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulse")
    } else null
    Box(modifier.size(18.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val line = 1.5.dp.toPx()
            when (stage) {
                Stage.Done -> drawCircle(accent)
                Stage.Downloading -> {
                    drawCircle(accent, style = Stroke(line))
                    drawCircle(accent, radius = 4.dp.toPx())
                }
                Stage.Failed -> {
                    drawCircle(Amber, style = Stroke(line))
                    drawCircle(Amber, radius = 2.5.dp.toPx())
                }
                else -> {
                    drawCircle(Color.White.copy(alpha = 0.3f), style = Stroke(line))
                    drawCircle(accent, radius = 3.dp.toPx(), alpha = pulse?.value ?: 0.6f)
                }
            }
        }
        if (stage == Stage.Done) Icon(Icons.Rounded.Check, null, Modifier.size(13.dp), tint = Color.Black)
    }
}

// 3dp bar in the accent
@Composable
private fun ThinBar(fraction: Float, modifier: Modifier) {
    val shown by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(400), label = "bar")
    Box(modifier.height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(shown).clip(CircleShape).background(AccentBrush))
    }
}

// small round icon button for a step
@Composable
private fun StepAction(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(20.dp), tint = tint) }
}

// speed, smoothed so it doesnt jump around like crazy
@Composable
private fun rememberSpeed(key: Any, bytes: () -> Long): Long {
    val speed by produceState(0L, key) {
        var lastBytes = bytes()
        var lastTime = System.nanoTime()
        var smooth = -1.0
        while (true) {
            delay(1_000)
            val now = System.nanoTime()
            val read = bytes()
            val rate = (read - lastBytes).coerceAtLeast(0) * 1e9 / (now - lastTime)
            smooth = if (smooth < 0) rate else smooth * 0.6 + rate * 0.4
            value = smooth.toLong()
            lastBytes = read
            lastTime = now
        }
    }
    return speed
}
