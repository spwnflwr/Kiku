package com.kiku.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CallToAction
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Monitor
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.MouseInfo
import kotlin.math.roundToInt
import kotlin.system.exitProcess

// you → your music → how it looks → the taskbar → online → about. phones use the same order
internal enum class SettingsPage(val label: String, val icon: ImageVector) {
    General("General", Icons.Rounded.Tune),
    Music("Music library", Icons.Rounded.LibraryMusic),
    Effects("Appearance", Icons.Rounded.AutoAwesome), // colours, effects, this pc
    Taskbar("Taskbar player", Icons.Rounded.CallToAction),
    Sharing("Sharing", Icons.Rounded.IosShare),
    About("About", Icons.Rounded.Info),
}

// settings window, win11 style
@Composable
internal fun SettingsDialog(name: String, onRename: () -> Unit, start: SettingsPage = SettingsPage.General, bottom: Dp = 0.dp) {
    var page by remember { mutableStateOf(start) }
    fun close() {
        AppUi.showSettings = false
    }
    // a panel NOT a Dialog: the dialog ate every click outside it, so you couldnt even pause. now the player bar sits on top and works. esc = Main.kt
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { close() } }) {
        AnimatedVisibility(shown, enter = fadeIn(tween(200))) { Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))) }
        Box(Modifier.fillMaxSize().padding(top = 12.dp, bottom = bottom), contentAlignment = Alignment.Center) {
            AnimatedVisibility(shown, enter = fadeIn(tween(220)) + scaleIn(tween(380, easing = PageEasing), initialScale = 0.94f)) {
        Row(Modifier.width(900.dp).heightIn(max = 640.dp).fillMaxHeight().clip(RoundedCornerShape(26.dp)).background(SheetBg).pointerInput(Unit) { detectTapGestures { } }) {
            Column(Modifier.width(230.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.03f)).padding(14.dp)) {
                Text("Settings", fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, modifier = Modifier.padding(start = 10.dp, top = 6.dp, bottom = 18.dp))
                for (each in SettingsPage.entries) {
                    if (each == SettingsPage.Sharing && Soulseek.account == null) continue // need sign in
                    SettingsTab(each, each == page) { page = each }
                }
                Spacer(Modifier.weight(1f))
                UsageMeter()
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(Modifier.fillMaxWidth().padding(start = 30.dp, end = 16.dp, top = 18.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(page.label, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    RoundButton(Icons.Rounded.Close, "Close settings", 36) { close() }
                }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                    when (page) {
                        SettingsPage.General -> GeneralSettings(name) {
                            close()
                            onRename()
                        }
                        SettingsPage.Music -> MusicFolderSettings()
                        SettingsPage.Taskbar -> TaskbarSettings()
                        SettingsPage.Effects -> EffectsSettings()
                        SettingsPage.Sharing -> SharingSettings()
                        SettingsPage.About -> AboutSettings()
                    }
                }
            }
        }
            }
        }
    }
}

@Composable
private fun SettingsTab(page: SettingsPage, selected: Boolean, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) Accent.copy(alpha = 0.16f) else if (hovered) Color.White.copy(alpha = 0.06f) else Color.Transparent)
            .hoverable(hover).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(page.icon, null, Modifier.size(20.dp), tint = if (selected) Accent else Color.White.copy(alpha = 0.8f))
        Spacer(Modifier.width(12.dp))
        Text(page.label, fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, color = if (selected) Accent else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// pages

@Composable
private fun GeneralSettings(name: String, onRename: () -> Unit) {
    var closeToTray by remember { mutableStateOf(Store.closeToTray) }
    SettingsGroup(null) {
        SettingsRow(Icons.Rounded.Person, "Your name", name, chevron = true, onClick = onRename)
    }
    SettingsGroup("Playback") {
        ToggleLine(
            Icons.Rounded.Schedule, "Keep playing when closed",
            if (closeToTray) "The music carries on, and Kiku waits in the tray by the clock" else "Closing the window quits Kiku",
            closeToTray,
        ) { on ->
            closeToTray = on
            Store.closeToTray = on
            Store.save()
        }
        SettingsDivider()
        var radio by remember { mutableIntStateOf(Store.bluetoothDelayMs) }
        fun pick(fraction: Float) {
            radio = (fraction * MAX_BLUETOOTH_DELAY_MS / 10).roundToInt() * 10
            Store.bluetoothDelayMs = radio // live while dragging
        }
        SliderLine(
            Icons.Rounded.Bluetooth, "Bluetooth delay", "$radio ms",
            "How long the visuals wait for Bluetooth headphones to catch up" + if (Spectrum.bluetooth) ". Playing through Bluetooth now" else "",
            radio / MAX_BLUETOOTH_DELAY_MS.toFloat(), onDrag = ::pick,
        ) {
            pick(it)
            Store.save()
        }
    }
}

@Composable
private fun MusicFolderSettings() {
    var folders by remember { mutableStateOf(Store.folders) }
    val scope = rememberCoroutineScope()
    fun keep(next: List<String>) {
        folders = next
        Store.folders = next
        Store.save()
        MusicLibrary.reload()
    }
    SettingsGroup("Folders") {
        SettingsRow(Icons.Rounded.LibraryMusic, Folders.music.path, "Your Music folder, always included")
        folders.forEach { folder ->
            SettingsDivider()
            SettingsRow(
                Icons.Rounded.FolderOpen, folder,
                trailing = { IconLabel(Icons.Rounded.RemoveCircleOutline, "Stop playing music from this folder", DangerText) { keep(folders - folder) } },
            )
        }
        SettingsDivider()
        SettingsRow(Icons.Rounded.Add, "Add a music folder", tint = Accent) {
            scope.launch {
                val path = pickFolder("Choose a folder with music in it", Folders.music, AppUi.windowHandle)?.absolutePath ?: return@launch
                if (path !in folders) keep(folders + path)
            }
        }
    }
    SettingsGroup("Songs") {
        SettingsRow(Icons.Rounded.Refresh, "Look for new music now", "Kiku also notices songs you add in File Explorer") {
            MusicLibrary.reload()
            AppUi.notice = "Looking for new music"
        }
        SettingsDivider()
        ToggleLine(
            Icons.Rounded.Category, "Find missing genres online",
            if (GenreFinder.remaining > 0) "Looking, ${GenreFinder.remaining} left" else "For songs whose files name none, by artist and title on Apple's music search",
            GenreFinder.allowed == true,
        ) { GenreFinder.answer(it) }
    }
    var downloads by remember { mutableStateOf(Store.downloadFolder) }
    fun saveTo(path: String) {
        downloads = path
        Store.downloadFolder = path
        Store.save()
        MusicLibrary.reload() // outside folder joins
    }
    SettingsGroup("Downloads") {
        SettingsRow(
            Icons.Rounded.Download, Folders.downloads.path,
            if (downloads.isBlank()) "Where songs from Online are saved: Kiku's folder in your Music folder" else "Where songs from Online are saved, as you chose",
            trailing = { if (downloads.isNotBlank()) IconLabel(Icons.Rounded.Restore, "Save them in the Music folder again") { saveTo("") } },
        )
        SettingsDivider()
        SettingsRow(Icons.Rounded.FolderOpen, "Choose where downloads go", tint = Accent) {
            scope.launch {
                val path = pickFolder("Choose where Kiku saves downloads", Folders.downloads.takeIf { it.isDirectory } ?: Folders.music, AppUi.windowHandle)?.absolutePath
                    ?: return@launch
                saveTo(path)
            }
        }
    }
}

@Composable
private fun TaskbarSettings() {
    // taskbar preview
    if (Player.current != null) {
        val light = remember { taskbarIsLight() }
        Box(
            Modifier.padding(horizontal = 24.dp, vertical = 10.dp).fillMaxWidth().height(64.dp).clip(RoundedCornerShape(16.dp))
                .background(if (light) Color(0xFFEEF1F5) else Color(0xFF1C1F26)),
            contentAlignment = Alignment.Center,
        ) {
            // live like the real one: buttons, drag moves it, the song opens the panel
            Box(Modifier.size(TaskbarPlayerSize).clip(RoundedCornerShape(8.dp))) { TaskbarPill(light, movable = true) { TrayUi.open(MouseInfo.getPointerInfo().location) } }
        }
        Text(
            "Try it here: play, pause and skip, click the song for the rest, or drag it along the taskbar",
            fontSize = 12.sp, color = Subtle, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        )
    }
    SettingsGroup(null) {
        ToggleLine(
            Icons.Rounded.CallToAction, "Player in the taskbar",
            "The song, play and skip beside the clock while music plays. Click the song for the rest",
            TaskbarUi.enabled,
        ) { on -> TaskbarUi.switch(on) }
    }
    if (!TaskbarUi.enabled) return
    val look = TaskbarUi.look
    val effects = Motion.effects
    SettingsGroup("On the player") {
        ToggleLine(Icons.Rounded.Image, "Album cover", "At the right end, fading into the colours. Kiku's logo when a song has none", look.cover) { TaskbarUi.restyle(look.copy(cover = it)) }
        if (look.cover) {
            SettingsDivider()
            ToggleLine(Icons.Rounded.SmartDisplay, "Music video", "Plays where the cover goes when a song has one", look.video) { TaskbarUi.restyle(look.copy(video = it)) }
        }
        SettingsDivider()
        ToggleLine(Icons.Rounded.Lyrics, "Lyrics", "The line being sung, where the artist's name goes", look.lyrics) { TaskbarUi.restyle(look.copy(lyrics = it)) }
    }
    SettingsGroup("Colours") {
        SliderLine(
            Icons.Rounded.Gradient, "Strength", if (look.strength == 0f) "None" else "${(look.strength * 100).roundToInt()}%",
            if (look.strength == 0f) "It matches the taskbar" else "How strongly ${if (look.own) "your colours" else "each album's colours"} show, as a gradient",
            look.strength, onDrag = { TaskbarUi.restyle(look.copy(strength = it), save = false) },
        ) { TaskbarUi.restyle(look.copy(strength = it)) }
        SettingsDivider()
        ToggleLine(Icons.Rounded.Palette, "Choose my own colours", "Two colours of your own instead of each album's", look.own) { TaskbarUi.restyle(look.copy(own = it)) }
        if (look.own) look.hues.forEachIndexed { i, hue ->
            fun pick(fraction: Float, save: Boolean) = TaskbarUi.restyle(look.copy(hues = look.hues.mapIndexed { j, h -> if (j == i) fraction else h }), save)
            SettingsDivider()
            SliderLine(
                Icons.Rounded.Circle, if (i == 0) "Left colour" else "Right colour", "", "Slide along the rainbow",
                hue, onDrag = { pick(it, save = false) }, iconTint = hueColor(hue), active = hueColor(hue),
                track = Brush.horizontalGradient(List(7) { hueColor(it / 6f) }),
            ) { pick(it, save = true) }
        }
    }
    SettingsGroup("Motion") {
        ToggleLine(
            Icons.Rounded.GraphicEq, "Moves with the beat",
            "The colours swell and a light sweeps along with the music",
            effects.taskbarBeat,
        ) { Motion.choose(effects.copy(taskbarBeat = it)) }
        if (effects.taskbarBeat) {
            SettingsDivider()
            ToggleLine(
                Icons.Rounded.AutoAwesome, "What the song's about",
                "Reads the title and lyrics, then shoots hearts, rain, confetti and more out of the cover on the beat. Not while a video plays",
                look.sparks,
            ) { TaskbarUi.restyle(look.copy(sparks = it)) }
        }
    }
    SettingsGroup("Where it sits") {
        SettingsRow(
            Icons.Rounded.OpenWith, if (TaskbarUi.shift == 0) "Beside the clock" else "Where you moved it",
            "Drag the player along the taskbar to move it out of the way of your apps",
            trailing = { if (TaskbarUi.shift != 0) PillButton("Put it back", Icons.Rounded.Restore, Accent, Color.Black) { TaskbarUi.move(0, save = true) } },
        )
    }
}

@Composable
private fun EffectsSettings() {
    val effects = Motion.effects
    val machine = remember { Machine.read() }
    val drawing = remember { AppUi.drawing() }
    val suits = machine.suits(drawing)
    SettingsGroup("Colours") {
        val own = Tint.ownHue
        ToggleLine(
            Icons.Rounded.Palette, "Colours from the music",
            if (own == null) "Each song's cover colours Kiku, and a song without one plays in blue" else "Kiku stays in your own colour, whatever plays",
            own == null,
        ) { on -> Tint.choose(if (on) null else 0.75f) }
        if (own != null) {
            SettingsDivider()
            SliderLine(
                Icons.Rounded.Circle, "Your colour", "", "Slide along the rainbow",
                own, onDrag = { Tint.choose(it, save = false) }, iconTint = hueColor(own), active = hueColor(own),
                track = Brush.horizontalGradient(List(7) { hueColor(it / 6f) }),
            ) { Tint.choose(it) }
        }
    }
    SettingsGroup("Effects") {
        PresetCards(effects, suits)
        SettingsDivider()
        ToggleLine(Icons.Rounded.BlurOn, "Glass blur", "A live blur behind the glass panels: the effect that costs the most", effects.glassBlur) {
            Motion.choose(effects.copy(glassBlur = it))
        }
        SettingsDivider()
        SliderLine(
            Icons.Rounded.GraphicEq, "Beat glow", if (effects.beatGlow == 0f) "Off" else "${(effects.beatGlow * 100).roundToInt()}%",
            "The glow behind the pages, the cover's pulse and the player bar's bars, moving with the beat",
            effects.beatGlow, onDrag = { Motion.preview(effects.copy(beatGlow = it)) },
        ) { Motion.choose(effects.copy(beatGlow = (it * 20).roundToInt() / 20f)) }
        SettingsDivider()
        ToggleLine(Icons.Rounded.Animation, "Moving backgrounds", "The full player's turning background, and pulses while things load", effects.moving) {
            Motion.choose(effects.copy(moving = it))
        }
        SettingsDivider()
        ToggleLine(Icons.Rounded.Subtitles, "Lyrics in depth", "The lines around the current one softly out of focus", effects.lyricDepth) {
            Motion.choose(effects.copy(lyricDepth = it))
        }
        SettingsDivider()
        ToggleLine(Icons.Rounded.Speed, "Smooth visualizer", "60 frames a second instead of 30", effects.smoothVisuals) {
            Motion.choose(effects.copy(smoothVisuals = it))
        }
        SettingsDivider()
        ToggleLine(Icons.Rounded.AutoAwesome, "Glowing visualizer", "The visualizer's lines glow, in full detail", effects.visualGlow) {
            Motion.choose(effects.copy(visualGlow = it))
        }
    }
    // specs last, the choices come first. what kiku uses lives in the nav now
    SettingsGroup("This PC") {
        SettingsRow(Icons.Rounded.Memory, machine.processor, "${machine.threads} threads · ${machine.memoryGb} GB of memory")
        SettingsDivider()
        SettingsRow(
            Icons.Rounded.Monitor, machine.graphics.joinToString(", ").ifEmpty { "Graphics unknown" },
            "${machine.refreshHz} Hz screen" + (drawing?.let { " · Kiku drawn with $it" } ?: ""),
        )
        SettingsDivider()
        SettingsRow(
            Icons.Rounded.Computer,
            when (suits) {
                EffectsPreset.Best -> "This PC runs every effect easily"
                EffectsPreset.Balanced -> "This PC runs best with Balanced"
                EffectsPreset.Lightest -> "This PC runs best with Lightest"
            },
            if (effects == suits.effects) "That's what Kiku is using" else "${suits.label}: ${suits.detail.replaceFirstChar(Char::lowercase)}",
            trailing = { if (effects != suits.effects) PillButton("Use ${suits.label}", Icons.Rounded.CheckCircle, Accent, Color.Black) { Motion.choose(suits.effects) } },
        )
    }
}

// presets
@Composable
private fun PresetCards(effects: Effects, suits: EffectsPreset) {
    val chosen = EffectsPreset.of(effects)
    Column(Modifier.padding(14.dp)) {
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (preset in EffectsPreset.entries) {
                val selected = preset == chosen
                val shape = RoundedCornerShape(14.dp)
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(shape)
                        .background(if (selected) Accent.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.04f))
                        .border(if (selected) 2.dp else 1.dp, if (selected) Accent else Color.White.copy(alpha = 0.08f), shape)
                        .pointerHoverIcon(PointerIcon.Hand).clickable { Motion.choose(preset.effects) }
                        .padding(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(preset.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (selected) Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp), tint = Accent)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(preset.detail, fontSize = 12.sp, lineHeight = 16.sp, color = Subtle)
                    if (preset == suits) {
                        Spacer(Modifier.weight(1f))
                        Text("Suits this PC", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Accent, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
        if (chosen == null) Text("Custom: your own mix of the effects below", fontSize = 12.sp, color = Subtle, modifier = Modifier.padding(start = 4.dp, top = 10.dp))
    }
}

// kiku's cpu, live, bottom of the nav. on every page so an effects change shows right away
@Composable
private fun UsageMeter() {
    var usage by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { Usage.sample() } // first one just starts the count
        while (true) {
            delay(1_500)
            usage = withContext(Dispatchers.IO) { Usage.sample() }
        }
    }
    val share = usage ?: 0f
    val percent = share * 100
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Speed, null, Modifier.size(18.dp), tint = Color.White.copy(alpha = 0.8f))
            Spacer(Modifier.width(10.dp))
            Text("Kiku is using", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        // number on its own line, "under 1%" got chopped in the sidebar
        Text(
            when {
                usage == null -> "Measuring…"
                percent < 1f -> "under 1%"
                else -> "${percent.roundToInt()}%"
            },
            fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(start = 28.dp, top = 2.dp),
        )
        Text("of the processor, as Task Manager counts it", fontSize = 11.sp, lineHeight = 14.sp, color = Subtle, modifier = Modifier.padding(start = 28.dp, top = 2.dp))
        Box(Modifier.padding(start = 28.dp, top = 8.dp).fillMaxWidth().height(6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((share * 4).coerceIn(0.02f, 1f)).clip(CircleShape).background(if (percent < 10) Accent else DangerText))
        }
    }
}

@Composable
private fun SharingSettings() {
    val account = Soulseek.account ?: return
    var askingToShare by remember { mutableStateOf(false) }
    var signingOut by remember { mutableStateOf(false) }
    SettingsGroup(null) {
        val sending = Soulseek.sendingNow
        ToggleLine(
            Icons.Rounded.IosShare, "Share my downloads",
            when {
                !Soulseek.sharing -> "Let others download the songs Kiku saved for you"
                sending != null -> "Sending “$sending” to someone"
                else -> "${songCount(Soulseek.sharedCount)} shared, while Kiku is open"
            },
            Soulseek.sharing,
        ) { on -> if (on) askingToShare = true else Soulseek.switchSharing(false) }
        SettingsDivider()
        SettingsRow(Icons.AutoMirrored.Rounded.Logout, "Sign out", "Signed in as $account") { signingOut = true }
    }
    if (askingToShare) ShareDialog(onCancel = { askingToShare = false }) {
        askingToShare = false
        Soulseek.switchSharing(true)
    }
    if (signingOut) {
        AlertDialog(
            onDismissRequest = { signingOut = false },
            title = { Text("Sign out?") },
            text = { Text("If Kiku created this account, its password exists only on this PC, so signing out loses the account for good. You can always create a new one.") },
            confirmButton = {
                TextButton({
                    signingOut = false
                    Soulseek.signOut()
                }) { Text("Sign out", color = DangerText, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton({ signingOut = false }) { Text("Stay signed in") } },
        )
    }
}

@Composable
private fun AboutSettings() {
    var reading by remember { mutableStateOf(false) }
    var licences by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    var erasing by remember { mutableStateOf(false) }
    SettingsGroup(null) {
        SettingsRow(Icons.Rounded.Info, "About Kiku", chevron = true) { about = true }
        SettingsDivider()
        SettingsRow(Icons.Rounded.Category, "Terms and privacy", chevron = true) { reading = true }
        SettingsDivider()
        SettingsRow(Icons.Rounded.Gavel, "Open-source licences", chevron = true) { licences = true }
    }
    SettingsGroup(null) {
        SettingsRow(Icons.Rounded.DeleteForever, "Erase Kiku's data", "Settings, playlists and sign-in. Your music stays", tint = DangerText) { erasing = true }
    }
    if (reading) TermsDialog { reading = false }
    if (licences) DocumentDialog(listOf("LICENSES.md", "licenses/Apache-2.0.txt", "licenses/LGPL-2.1.txt", "licenses/BSD-3-Clause-Skia.txt")) { licences = false }
    if (erasing) {
        AlertDialog(
            onDismissRequest = { erasing = false },
            title = { Text("Erase Kiku's data?") },
            text = {
                Text(
                    "Kiku's settings, playlists and their pictures, Liked songs, remembered song details and saved Online sign-in " +
                        "are deleted from this PC, and Kiku closes. Your music, the songs Kiku downloaded and the lyrics files stay.",
                )
            },
            confirmButton = {
                TextButton({
                    if (Soulseek.account != null) Soulseek.signOut()
                    eraseKikuData()
                    exitProcess(0)
                }) { Text("Erase and close", color = DangerText, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton({ erasing = false }) { Text("Keep it") } },
        )
    }
    if (about) Dialog(onDismissRequest = { about = false }) {
        // pops in, and the logo draws itself like on launch
        val seen = remember { MutableTransitionState(false).apply { targetState = true } }
        val draw = remember { Animatable(0f) }
        LaunchedEffect(Unit) { draw.animateTo(1f, tween(1100, delayMillis = 150, easing = CubicBezierEasing(0.65f, 0f, 0.35f, 1f))) }
        AnimatedVisibility(seen, enter = fadeIn(tween(200)) + scaleIn(tween(380, easing = PageEasing), initialScale = 0.9f)) {
            Column(
                Modifier.width(380.dp).clip(RoundedCornerShape(26.dp)).background(SheetBg).padding(horizontal = 26.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LogoMark(Modifier.width(48.dp), progress = draw.value)
                Spacer(Modifier.height(14.dp))
                Text("Kiku", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text(
                    "Made by hannya-man\n\n" +
                        "A personal project: free, open source under the MIT License, and offered as is, with no warranty.\n\n" +
                        "Lyrics come from LRCLIB and are saved in Documents\\Kiku\\Lyrics.\n\n" +
                        "Free songs from Audius and, through Openverse, Jamendo, ccMixter, Wikimedia Commons and Freesound. " +
                        "Radio stations listed by radio-browser.info.\n\n" +
                        "Plays audio with FFmpeg, used under the LGPL 2.1.",
                    fontSize = 14.sp, lineHeight = 20.sp, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center,
                )
                TextButton({ about = false }, Modifier.align(Alignment.End).padding(top = 8.dp)) { Text("Close") }
            }
        }
    }
}

// building blocks

// settings card
@Composable
private fun SettingsGroup(title: String?, content: @Composable ColumnScope.() -> Unit) {
    if (title != null) {
        Text(title.uppercase(), fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold, color = Subtle, modifier = Modifier.padding(start = 38.dp, top = 22.dp, bottom = 8.dp))
    } else {
        Spacer(Modifier.height(14.dp))
    }
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.padding(horizontal = 24.dp).fillMaxWidth().clip(shape).background(Color.White.copy(alpha = 0.05f)).border(1.dp, Color.White.copy(alpha = 0.06f), shape),
        content = content,
    )
}

// divider
@Composable
private fun SettingsDivider() = HorizontalDivider(Modifier.padding(start = 54.dp), color = Color.White.copy(alpha = 0.07f))

// link row
@Composable
private fun SettingsRow(
    icon: ImageVector,
    label: String,
    detail: String? = null,
    tint: Color = Color.White,
    chevron: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth()
            .then(
                if (onClick == null) Modifier
                else Modifier.background(if (hovered) Color.White.copy(alpha = 0.05f) else Color.Transparent).hoverable(hover)
                    .pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick),
            )
            .padding(start = 16.dp, end = if (trailing != null) 6.dp else 14.dp, top = 13.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (tint == Color.White) Color.White.copy(alpha = 0.85f) else tint)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, fontSize = 12.sp, color = Subtle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
        if (chevron) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Subtle)
    }
}

// switch row
@Composable
private fun ToggleLine(icon: ImageVector, label: String, detail: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { onChange(!checked) } else Modifier)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .padding(start = 16.dp, end = 14.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = Color.White.copy(alpha = 0.85f))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(detail, fontSize = 12.sp, color = Subtle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked, onCheckedChange = null, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = Color.Black))
    }
}

// slider row
@Composable
private fun SliderLine(
    icon: ImageVector,
    label: String,
    value: String,
    detail: String,
    fraction: Float,
    onDrag: (Float) -> Unit,
    iconTint: Color? = null,
    active: Color = Accent,
    track: Brush? = null,
    onCommit: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 20.dp, top = 12.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(22.dp), tint = iconTint ?: Color.White.copy(alpha = 0.85f))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(detail, fontSize = 12.sp, color = Subtle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (value.isNotEmpty()) Text(value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.85f), modifier = Modifier.padding(start = 12.dp))
        }
        Box(Modifier.padding(start = 38.dp, top = 4.dp)) {
            ThinSlider(fraction, label, onDrag = { it?.let(onDrag) }, onCommit = onCommit, active = active, track = track)
        }
    }
}
