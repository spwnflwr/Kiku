package com.kiku.player

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlin.math.log10

private val OUTPUT_ERRORS = setOf(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED, PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED)

/** Owns the player so music keeps going with the screen off, with lock-screen and notification controls. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_notification) })
        // Every audio buffer also passes through Spectrum, which powers the visualizers.
        val renderers = object : DefaultRenderersFactory(this) {
            init {
                setEnableDecoderFallback(true) // a decoder that won't start makes way for another one on the phone
                // FFmpeg's decoders go first. They read Apple Lossless, Dolby and DTS, which phones mostly can't, and they
                // behave the same on every phone. Anything they don't know still goes to the phone's own decoders.
                setExtensionRendererMode(EXTENSION_RENDERER_MODE_PREFER)
            }

            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(TeeAudioProcessor(Spectrum)))
                    .build()
        }
        val usual = DefaultDataSource.Factory(this)
        val player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DataSource.Factory { KikuDataSource(usual.createDataSource()) }))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        Loudness.attach(player.audioSessionId)
        Eq.attach(this, player.audioSessionId)
        // A corrupt or unsupported file shouldn't freeze the player: move on, but give up if nothing in the queue plays.
        player.addListener(object : Player.Listener {
            private var failures = 0
            private var outputRetries = 0

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    failures = 0
                    outputRetries = 0
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // The sound output can fail for a moment (another app takes it, the speakers change). That's no fault of
                // the song, so it gets another go from where it was, instead of every song being skipped in turn.
                if (error.errorCode in OUTPUT_ERRORS && outputRetries++ < 3) {
                    player.prepare()
                    return
                }
                Toast.makeText(this@PlaybackService, playProblem(error.errorCode, player.currentMediaItem?.mediaMetadata?.title), Toast.LENGTH_LONG).show()
                if (++failures < player.mediaItemCount && player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.prepare()
                }
            }
        })
        session = MediaSession.Builder(this, player)
            .setCallback(object : MediaSession.Callback {
                // Controllers don't send the playable URI across, so it travels in requestMetadata.
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
                    mediaItems.map { item ->
                        item.requestMetadata.mediaUri?.let { item.buildUpon().setUri(it).build() } ?: item
                    }.toMutableList()
                )
            })
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player ?: return
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        Loudness.release()
        Eq.release()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}

/** Why a song didn't play, in words that say what to do about it, so a problem with one file can be told from another. */
internal fun playProblem(errorCode: Int, title: CharSequence?): String {
    val name = title?.let { "“$it”" } ?: "this song"
    return when (errorCode) {
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "Couldn't find $name. It may have been moved or deleted."
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION, PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED -> "Kiku isn't allowed to open $name."
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            "Couldn't reach the internet to play $name."
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE ->
            "The site playing $name isn't sending it right now. Try again later."
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ->
            "Couldn't read $name. The file may be damaged, or a kind Kiku can't open."
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED, PlaybackException.ERROR_CODE_DECODING_FAILED ->
            "This phone couldn't decode $name."
        else -> "Couldn't play $name."
    }
}

/**
 * Volume past the system maximum, using the platform's LoudnessEnhancer (it limits peaks instead of hard-clipping).
 * Deliberately not saved: starting each session at 100% means a forgotten boost can't blast a new pair of headphones.
 */
object Loudness {
    const val MAX_PERCENT = 300
    private var enhancer: LoudnessEnhancer? = null
    var percent by mutableIntStateOf(100); private set
    var available by mutableStateOf(false); private set

    fun attach(audioSessionId: Int) {
        enhancer = runCatching { LoudnessEnhancer(audioSessionId) }.getOrNull() // not every device or emulator has it
        available = enhancer != null
    }

    fun set(value: Int) {
        percent = value.coerceIn(100, MAX_PERCENT)
        enhancer?.run {
            setTargetGain((2000 * log10(percent / 100.0)).toInt()) // millibels of amplitude gain
            enabled = percent > 100
        }
    }

    fun release() {
        enhancer?.release()
        enhancer = null
        available = false
        percent = 100
    }
}

/** Preset names phones give their equalizers for kinds of music, in lower case. */
private val GENRE_PRESETS = setOf(
    "classical", "dance", "folk", "heavy metal", "hip hop", "hip-hop", "jazz", "pop", "rock", "r&b", "latin", "electronic",
    "acoustic", "blues", "country", "reggae", "lounge", "piano", "metal", "soul", "rap", "edm", "k-pop",
)

/** The platform's equalizer on the player's audio. Unlike the boost, it stays how you left it. */
object Eq {
    private var equalizer: Equalizer? = null
    private var prefs: SharedPreferences? = null
    /** Centre frequency of each band in Hz. Empty when the device has no equalizer. */
    var bandsHz by mutableStateOf(emptyList<Int>()); private set
    var presets by mutableStateOf(emptyList<String>()); private set
    private var presetIds = emptyList<Short>() // the phone's own number for each of [presets]
    var activePreset by mutableIntStateOf(-1); private set
    /** Each band's level in millibels. */
    val levels = mutableStateListOf<Int>()
    var minLevel = -1500; private set
    var maxLevel = 1500; private set

    fun attach(context: Context, audioSessionId: Int) {
        val eq = runCatching { Equalizer(0, audioSessionId) }.getOrNull() ?: return
        equalizer = eq
        prefs = context.getSharedPreferences("kiku", Context.MODE_PRIVATE)
        val bands = eq.numberOfBands.toInt()
        minLevel = eq.bandLevelRange[0].toInt()
        maxLevel = eq.bandLevelRange[1].toInt()
        bandsHz = List(bands) { eq.getCenterFreq(it.toShort()) / 1000 }
        // Only presets for the sound itself (Normal, Flat, bass and the like): the genre ones were taken out.
        val kept = (0 until eq.numberOfPresets).map { it.toShort() }.filter { eq.getPresetName(it).lowercase() !in GENRE_PRESETS }
        presetIds = kept
        presets = kept.map { eq.getPresetName(it) }
        val saved = prefs?.getString("eq", null)?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == bands }
        levels.clear()
        levels.addAll(saved ?: List(bands) { 0 })
        levels.forEachIndexed { band, level -> eq.setBandLevel(band.toShort(), level.coerceIn(minLevel, maxLevel).toShort()) }
        eq.enabled = levels.any { it != 0 }
    }

    fun setBand(band: Int, level: Int) {
        val eq = equalizer ?: return
        levels[band] = level.coerceIn(minLevel, maxLevel)
        activePreset = -1
        eq.setBandLevel(band.toShort(), levels[band].toShort())
        eq.enabled = levels.any { it != 0 }
    }

    fun usePreset(index: Int) {
        val eq = equalizer ?: return
        eq.usePreset(presetIds.getOrNull(index) ?: return)
        for (band in levels.indices) levels[band] = eq.getBandLevel(band.toShort()).toInt()
        activePreset = index
        eq.enabled = levels.any { it != 0 }
        save()
    }

    fun save() {
        prefs?.edit()?.putString("eq", levels.joinToString(","))?.apply()
    }

    fun release() {
        equalizer?.release()
        equalizer = null
        bandsHz = emptyList()
        presets = emptyList()
        activePreset = -1
        levels.clear()
    }
}
