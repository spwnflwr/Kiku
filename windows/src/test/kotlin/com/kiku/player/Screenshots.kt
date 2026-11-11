package com.kiku.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Test
import java.io.File

/**
 * Draws the real screens off-screen into PNGs, so the design can be checked without opening a window on anyone's
 * desktop. Runs only when KIKU_SHOTS names an output folder and KIKU_SHOTS_MUSIC a folder of test songs.
 */
class Screenshots {
    @Test
    fun drawTheScreens() {
        val out = System.getenv("KIKU_SHOTS")?.let(::File) ?: return
        val music = System.getenv("KIKU_SHOTS_MUSIC") ?: return
        val sandbox = File(out, "sandbox").apply { deleteRecursively(); mkdirs() }
        System.setProperty("kiku.data", File(sandbox, "data").path)
        System.setProperty("kiku.documents", File(sandbox, "documents").path)
        System.setProperty("kiku.music", music)
        Store.name = "Tester"
        Store.termsAccepted = true
        MusicLibrary.reload()
        val started = System.currentTimeMillis()
        while ((MusicLibrary.songs?.size ?: 0) < 4 && System.currentTimeMillis() - started < 30_000) Thread.sleep(100)
        val songs = MusicLibrary.songs.orEmpty()
        check(songs.size >= 4) { "test songs didn't load: ${songs.size}" }
        val road = UserLibrary.create("Road Trip", songs.map { it.path })
        UserLibrary.toggleLiked(songs.first { it.title == "Blinding Lights" })

        shot(out, "01-terms") { TermsScreen {} }
        shot(out, "02-name") { NameScreen {} }
        shot(out, "03-library") { MainScreen("Tester") {} }
        AppUi.page = Page.Playlists
        shot(out, "04-playlists") { MainScreen("Tester") {} }
        AppUi.page = Page.Playlist(road.id)
        shot(out, "05-playlist") { MainScreen("Tester") {} }
        AppUi.page = Page.Library
        val song = songs.first { it.title == "Blinding Lights" }
        val art = runBlocking { ArtStore.load(song.path, 512) }
        shot(out, "06-bar") {
            Box(Modifier.fillMaxSize()) {
                MainScreen("Tester") {}
                Box(Modifier.align(Alignment.BottomCenter)) { PlayerBar(song, art, art?.color ?: DefaultArtColor, HazeState()) }
            }
        }
        shot(out, "07-now-playing", settle = 6_000) { NowPlayingScreen(song, art, art?.color ?: DefaultArtColor) }
        AppUi.page = Page.Online
        shot(out, "08-online") { MainScreen("Tester") {} }
        AppUi.page = Page.Library
    }
}

/** Draws [content] off-screen into out/name.png, letting it run for [settle] ms of real time first. */
internal fun shot(out: File, name: String, settle: Long = 2_500, content: @Composable () -> Unit) {
    val scene = ImageComposeScene(1280, 820, Density(1f)) {
        MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = SheetBg)) {
            Surface(color = Bg, contentColor = Color.White) { content() }
        }
    }
    val start = System.nanoTime()
    var image = scene.render(0)
    while (System.nanoTime() - start < settle * 1_000_000) {
        Thread.sleep(30) // real time, so pictures and lyrics finish loading
        image = scene.render(System.nanoTime() - start)
    }
    File(out, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    scene.close()
}
