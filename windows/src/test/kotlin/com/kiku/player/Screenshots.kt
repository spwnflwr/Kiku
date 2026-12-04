package com.kiku.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Test
import java.io.File

// screenshots, off-screen so nobody's desktop gets spammed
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
        val sunset = File(sandbox, "sunset.png")
        javax.imageio.ImageIO.write(
            java.awt.image.BufferedImage(900, 700, java.awt.image.BufferedImage.TYPE_INT_RGB).apply {
                for (x in 0 until 900) for (y in 0 until 700) setRGB(x, y, java.awt.Color.HSBtoRGB(0.02f + y / 7000f, 0.75f, 1f - x / 2000f))
            },
            "png", sunset,
        )
        val road = UserLibrary.create("Road Trip", songs.map { it.path }, "Windows down, volume up: songs for the long drive home.", Covers.import(sunset)!!)
        UserLibrary.toggleLiked(songs.first { it.title == "Blinding Lights" })

        // home colours
        songs.reversed().forEach(History::played)
        val coverless = songs.first { runBlocking { ArtStore.load(it.path, 512) } == null }
        shot(out, "03a-home-plain") { MainScreen("Tester") {} }
        runBlocking { Tint.follow(songs.first { it.title == "Blinding Lights" }) }
        shot(out, "03b-home-album") { MainScreen("Tester") {} }
        shot(out, "03d-home-whole", height = 1500) { MainScreen("Tester") {} } // every shelf, genres too
        runBlocking { Tint.follow(coverless) }
        shot(out, "03c-home-rainbow") { MainScreen("Tester") {} }
        runBlocking { Tint.follow(null) }

        shot(out, "01-terms") { TermsScreen {} }
        shot(out, "02-name") { NameScreen {} }
        shot(out, "02b-rename") { NameScreen(start = "Tester", onBack = {}) {} }
        shot(out, "03-library") { MainScreen("Tester") {} }
        AppUi.page = Page.Playlists
        shot(out, "04-playlists") { MainScreen("Tester") {} }
        AppUi.page = Page.Playlist(road.id)
        shot(out, "05-playlist") { MainScreen("Tester") {} }
        // shuffle lit while this playlist plays shuffled, paused or not
        Player.play(songsIn(road, songs), 0, shuffled = true, from = road.name) // silent
        Player.toggle()
        shot(out, "05e-playlist-shuffled") { MainScreen("Tester") {} }
        // grab the first song, drop it two rows down
        val first = road.songPaths.first()
        if (dragShot(out, "05d-playlist-drag", x = 700f, y = (System.getenv("KIKU_SHOTS_ROW") ?: "411").toFloat(), dy = 112f) { MainScreen("Tester") {} }) {
            val order = UserLibrary.playlists.first { it.id == road.id }.songPaths
            check(order.indexOf(first) == 2) { "dragged two rows down: $order" }
            UserLibrary.move(road.id, first, order.first()) // back on top for the shots after
            UserLibrary.saveOrder()
        }
        // playlist + artist
        val lateNight = UserLibrary.create("Late Night", listOf(songs.first { it.title == "Blinding Lights" }.path))
        AppUi.page = Page.Playlist(lateNight.id)
        shot(out, "05b-playlist-suggested") { MainScreen("Tester") {} }
        AppUi.page = Page.Artist(songs.first { it.title == "Blinding Lights" }.artist)
        shot(out, "05c-artist", settle = 5_000) { MainScreen("Tester") {} } // sorted first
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
        // busy cover = where the old 16px blur went blocky
        val busy = songs.first { it.title == "Levitating" }
        val busyArt = runBlocking { ArtStore.load(busy.path, 512) }
        shot(out, "07-now-playing-busy-cover", settle = 3_000) { NowPlayingScreen(busy, busyArt, busyArt?.color ?: DefaultArtColor) }
        // no cover: blue stars
        Player.play(listOf(coverless), 0) // silent
        runBlocking { Tint.follow(coverless) }
        shot(out, "07-now-playing-no-cover", settle = 3_000) { NowPlayingScreen(coverless, null, DefaultArtColor) }
        // music video behind the player
        val clip = testVideo(seconds = 12, width = 320, height = 180) { i, x, y ->
            val luma = 60 + (x + y + i * 6) % 140
            luma shl 16 or ((90 + (x * 2 + i * 3) % 120) shl 8) or (170 - (y + i * 2) % 90)
        }
        // a song w/ a cover AND a video, in every view
        Player.play(listOf(song), 0) // silent
        runBlocking { Tint.follow(song) }
        MusicVideos.attach(song, clip)
        for (view in PlayerView.entries) {
            AppUi.chooseView(view, video = true)
            shot(out, "07-view-${view.name.lowercase()}", settle = 4_000) { NowPlayingScreen(song, art, art?.color ?: DefaultArtColor) }
        }
        // lyrics hidden, just the video beside the cover
        AppUi.chooseView(PlayerView.Both, video = true)
        AppUi.showLyrics(false)
        shot(out, "07-view-no-lyrics", settle = 4_000) { NowPlayingScreen(song, art, art?.color ?: DefaultArtColor) }
        AppUi.showLyrics(true)
        AppUi.chooseView(PlayerView.Video, video = true)
        MusicVideos.forget(song.path)
        Player.toggle()
        runBlocking { Tint.follow(null) }
        val flac = song.copy(path = song.path.removeSuffix(".mp3") + ".flac") // name only
        shot(out, "07-lossless", settle = 3_000) { NowPlayingScreen(flac, art, art?.color ?: DefaultArtColor) }
        AppUi.page = Page.Online
        shot(out, "08-online") { MainScreen("Tester") {} }
        AppUi.page = Page.Library
        val edited = UserLibrary.playlists.first { it.id == road.id }
        shot(out, "09-edit-playlist") { PlaylistDialog("Edit details", "Save", edited, songs, {}) { _, _, _ -> } }
        fun download(path: String, stage: Stage, got: Long = 0, note: String? = null) =
            Download(SearchResult("listener", path, 8_000_000, 320, 210, 44_100, 16, true, 2_000_000, 0)).apply {
                this.stage = stage
                received = got
                this.note = note
                if (stage == Stage.Done) saved = File(songs.first { it.title != "Blinding Lights" }.path)
            }
        Soulseek.downloads.addAll(
            listOf(
                download("Music\\The Weeknd - Blinding Lights.mp3", Stage.Downloading, got = 5_200_000),
                download("Music\\Dua Lipa - Levitating.flac", Stage.Queued, note = "Number 3 in line"),
                download("Music\\Daft Punk - One More Time.mp3", Stage.Connecting),
                download("Music\\Adele - Hello.mp3", Stage.Done),
                download("Music\\Coldplay - Yellow.mp3", Stage.Failed, note = "The uploader is offline. Click to try again."),
            ),
        )
        shot(out, "10-downloads", settle = 4_000) { DownloadsDialog {} }
        Soulseek.downloads.removeAll { it.stage == Stage.Queued || it.stage == Stage.Connecting || it.stage == Stage.Failed }
        Soulseek.downloads.add(download("Music\\Dua Lipa - Levitating.flac", Stage.Done).apply { saved = File(songs.first { it.title == "Levitating" }.path) })
        shot(out, "10-downloads-finished", settle = 4_000) { DownloadsDialog {} }
        Soulseek.downloads.clear()
        fun px(dp: androidx.compose.ui.unit.Dp) = dp.value.toInt()
        shot(out, "11-tray-idle", width = px(TrayPanelWidth), height = px(trayPanelHeight(false))) {
            TrayPanel({}, {})
        }
        Player.play(listOf(song), 0) // test songs are silent
        Thread.sleep(400)
        Player.toggle()
        runBlocking { Tint.follow(song) } // song start stuff
        shot(out, "12-tray-playing", width = px(TrayPanelWidth), height = px(trayPanelHeight(true))) {
            TrayPanel({}, {})
        }
        shot(out, "13-licences") { DocumentDialog(listOf("LICENSES.md", "licenses/Apache-2.0.txt", "licenses/LGPL-2.1.txt", "licenses/BSD-3-Clause-Skia.txt")) {} }
        val looks = mapOf(
            "album" to TaskbarLook(),
            "album-full" to TaskbarLook(strength = 1f),
            "none" to TaskbarLook(strength = 0f),
            "mine" to TaskbarLook(own = true),
            "no-cover" to TaskbarLook(cover = false),
        )
        // taskbar 48px
        fun taskbar(name: String, light: Boolean) = shot(out, "14-taskbar-$name-${if (light) "light" else "dark"}", width = 340, height = 48) {
            Box(Modifier.fillMaxSize().background(if (light) Color(0xFFEEF1F5) else Color(0xFF1C1F26)), contentAlignment = Alignment.Center) {
                Box(Modifier.size(TaskbarPlayerSize)) { TaskbarPill(light) {} }
            }
        }
        for ((name, look) in looks) for (light in listOf(false, true)) {
            TaskbarUi.restyle(look, save = false)
            taskbar(name, light)
        }
        Player.play(listOf(songs.first { it.title == "Levitating" }), 0) // colourful cover
        Thread.sleep(400)
        Player.toggle()
        runBlocking { Tint.follow(Player.current) }
        TaskbarUi.restyle(TaskbarLook(), save = false)
        for (light in listOf(false, true)) taskbar("album-many", light)
        Player.play(listOf(coverless), 0)
        Thread.sleep(400)
        Player.toggle()
        runBlocking { Tint.follow(coverless) }
        for (light in listOf(false, true)) taskbar("rainbow", light)
        TaskbarUi.restyle(TaskbarLook(own = true), save = false) // colour rows
        for (page in SettingsPage.entries) {
            if (page == SettingsPage.Sharing) continue // needs account
            shot(out, "15-settings-${page.name.lowercase()}", height = 720) { Box(Modifier.fillMaxSize().background(Bg)) { SettingsDialog("Tester", {}, page) } }
        }
        AppUi.page = Page.Online
        shot(out, "16-online-stream", settle = 8_000) { MainScreen("Tester") {} } // internet, may fail, whatever
        AppUi.page = Page.Library
        shot(out, "17-equalizer") { Box(Modifier.fillMaxSize().background(Bg)) { EqualizerDialog {} } }
        AppUi.songToFile = song
        shot(out, "18-add-to-playlist") { MainScreen("Tester") {} }
        AppUi.songToFile = null
        shot(out, "19-new-playlist") { Box(Modifier.fillMaxSize().background(Bg)) { PlaylistDialog("New playlist", "Create", null, emptyList(), {}) { _, _, _ -> } } }
        shot(out, "20-add-songs") { Box(Modifier.fillMaxSize().background(Bg)) { SongPickerDialog(edited, songs) {} } }
        shot(out, "21-vinyl", width = 560, height = 560, settle = 3_000) { Box(Modifier.fillMaxSize().background(Bg), contentAlignment = Alignment.Center) { VisualizerStage(art, art?.color ?: DefaultArtColor, true, Modifier.size(480.dp)) } }
    }
}

// render to png
// drags on the scene itself, never the real mouse. shots halfway + after. false = skipped
internal fun dragShot(out: File, name: String, x: Float, y: Float, dy: Float, content: @Composable () -> Unit): Boolean {
    if (System.getenv("KIKU_SHOTS_ONLY")?.split(',')?.any { name.startsWith(it) } == false) return false
    val scene = ImageComposeScene(1280, 820, Density(1f)) {
        MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = SheetBg)) {
            Surface(color = Bg, contentColor = Color.White) { content() }
        }
    }
    val start = System.nanoTime()
    fun render(ms: Long): org.jetbrains.skia.Image {
        var image = scene.render(System.nanoTime() - start)
        val until = System.nanoTime() + ms * 1_000_000
        while (System.nanoTime() < until) {
            Thread.sleep(30) // real time
            image = scene.render(System.nanoTime() - start)
        }
        return image
    }
    fun save(image: org.jetbrains.skia.Image, part: String) = File(out, "$name-$part.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    save(render(2_500), "before")
    val held = PointerButtons(isPrimaryPressed = true)
    scene.sendPointerEvent(PointerEventType.Move, Offset(x, y))
    scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), buttons = held, button = PointerButton.Primary)
    for (i in 1..24) {
        scene.sendPointerEvent(PointerEventType.Move, Offset(x, y + dy * i / 24), buttons = held)
        val image = render(40)
        if (i == 18) save(image, "mid")
    }
    scene.sendPointerEvent(PointerEventType.Release, Offset(x, y + dy), buttons = PointerButtons(), button = PointerButton.Primary)
    save(render(1_500), "after")
    scene.close()
    return true
}

internal fun shot(out: File, name: String, settle: Long = 2_500, width: Int = 1280, height: Int = 820, content: @Composable () -> Unit) {
    if (System.getenv("KIKU_SHOTS_ONLY")?.split(',')?.any { name.startsWith(it) } == false) return // KIKU_SHOTS_ONLY=03,04
    val scene = ImageComposeScene(width, height, Density(1f)) {
        MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = SheetBg)) {
            Surface(color = Bg, contentColor = Color.White) { content() }
        }
    }
    val start = System.nanoTime()
    var image = scene.render(0)
    while (System.nanoTime() - start < settle * 1_000_000) {
        Thread.sleep(30) // real time
        image = scene.render(System.nanoTime() - start)
    }
    File(out, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    scene.close()
}
