package com.kiku.player

import androidx.compose.runtime.withFrameNanos
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import kotlinx.coroutines.delay

/** Compose-observable snapshot of the player, refreshed on every player event. */
class PlayerUi(private val player: Player) : Player.Listener {
    var mediaId by mutableStateOf<String?>(null); private set
    var isPlaying by mutableStateOf(false); private set
    var shuffle by mutableStateOf(false); private set
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF); private set
    var duration by mutableLongStateOf(0L); private set

    init { sync() }

    override fun onEvents(player: Player, events: Player.Events) = sync()

    private fun sync() {
        mediaId = player.currentMediaItem?.mediaId
        // Count buffering as playing so the button flips the instant it's tapped.
        isPlaying = player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
        shuffle = player.shuffleModeEnabled
        repeat = player.repeatMode
        duration = player.duration.coerceAtLeast(0L) // C.TIME_UNSET is negative
    }
}

@Composable
fun rememberPlayerUi(player: Player): PlayerUi {
    val ui = remember(player) { PlayerUi(player) }
    DisposableEffect(ui) {
        player.addListener(ui)
        onDispose { player.removeListener(ui) }
    }
    return ui
}

/**
 * Where the song is, ten times a second while it plays (five with lighter effects), three while paused. Each change
 * redraws the screen; a progress bar creeping a pixel or two a second looks no smoother more often.
 */
@Composable
fun rememberPosition(player: Player): State<Long> = produceState(player.currentPosition, player) {
    while (true) {
        withFrameNanos { } // only while the screen is drawing: with Kiku out of sight, this rests instead of waking 10 times a second
        value = player.currentPosition
        delay(if (!player.isPlaying) 300 else if (Motion.lighter) 200 else 100)
    }
}

fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id.toString())
    .setUri(uri)
    .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
    .setMediaMetadata(
        MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album)
            // A library song's cover is inside its file; a streamed one's is a picture online, for the lock screen.
            .setArtworkUri(online?.artUrl?.let(Uri::parse))
            .build(),
    )
    .build()

/** Goes up each time someone starts music themselves, as opposed to the next song simply following on. */
@Volatile var playsStarted = 0
    private set

fun Player.playSongs(songs: List<Song>, start: Int, shuffled: Boolean = false) {
    if (songs.isEmpty()) return
    playsStarted++
    shuffleModeEnabled = shuffled
    setMediaItems(songs.map { it.toMediaItem() }, if (shuffled) songs.indices.random() else start, 0L)
    prepare()
    play()
}

fun Player.togglePlay() {
    when {
        isPlaying -> pause()
        playbackState == Player.STATE_ENDED -> { seekToDefaultPosition(0); play() }
        else -> { if (playbackState == Player.STATE_IDLE) prepare(); play() }
    }
}

fun Player.cycleRepeat() {
    repeatMode = when (repeatMode) {
        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
        else -> Player.REPEAT_MODE_OFF
    }
}
