package com.kiku.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.res.useResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import java.awt.Dimension
import java.io.File

fun main() {
    // FFmpeg's DLLs unpack here on first use, instead of into a folder in the person's home.
    System.setProperty("org.bytedeco.javacpp.cachedir", File(System.getenv("LOCALAPPDATA") ?: Folders.data.path, "Kiku/native").path)
    Soulseek.attach() // with sharing on, it signs in straight away so people can reach what's shared
    application {
        val state = rememberWindowState(size = DpSize(1280.dp, 820.dp), position = WindowPosition(Alignment.Center))
        Window(
            onCloseRequest = ::exitApplication,
            state = state,
            title = "Kiku",
            icon = BitmapPainter(useResource("kiku.png", ::loadImageBitmap)),
            onKeyEvent = ::shortcut,
        ) {
            LaunchedEffect(Unit) {
                window.minimumSize = Dimension(1000, 660)
                darkTitleBar(window.windowHandle)
            }
            KikuApp()
        }
    }
}

/** Space plays and pauses, Ctrl+arrows skip, Escape closes the player. Keys a text box uses never get here. */
private fun shortcut(event: KeyEvent): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    when {
        event.key == Key.Spacebar -> Player.toggle()
        event.isCtrlPressed && event.key == Key.DirectionRight -> Player.next()
        event.isCtrlPressed && event.key == Key.DirectionLeft -> Player.previous()
        event.key == Key.Escape && AppUi.showPlayer -> AppUi.showPlayer = false
        else -> return false
    }
    return true
}

internal interface Dwm : StdCallLibrary {
    @Suppress("FunctionName")
    fun DwmSetWindowAttribute(window: WinDef.HWND, attribute: Int, value: Pointer, size: Int): Int
}

/** A dark title bar in Kiku's colour, so the window doesn't wear a white strip. Windows 10 gets plain dark. */
private fun darkTitleBar(handle: Long) = runCatching {
    val dwm = Native.load("dwmapi", Dwm::class.java)
    val window = WinDef.HWND(Pointer(handle))
    dwm.DwmSetWindowAttribute(window, 20, IntByReference(1).pointer, 4) // immersive dark mode
    dwm.DwmSetWindowAttribute(window, 35, IntByReference(0x000F0D0D).pointer, 4) // caption colour, as 0x00BBGGRR
}

@Composable
fun KikuApp() {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent, onPrimary = Color.Black, background = Bg, surface = SheetBg,
            surfaceContainer = SheetBg, surfaceContainerHigh = SheetBg, onSurface = Color.White,
        ),
    ) {
        Surface(color = Bg, contentColor = Color.White) {
            var splashDone by remember { mutableStateOf(false) }
            var accepted by remember { mutableStateOf(Store.termsAccepted) }
            var name by remember { mutableStateOf(Store.name) }
            val step = when {
                !splashDone -> 0
                !accepted -> 1
                name.isBlank() -> 2
                else -> 3
            }
            AnimatedContent(step, transitionSpec = { fadeIn(tween(600)) togetherWith fadeOut(tween(400)) }, label = "firstRun") {
                when (it) {
                    0 -> LogoSplash { splashDone = true }
                    1 -> TermsScreen {
                        Store.termsAccepted = true
                        Store.save()
                        accepted = true
                    }
                    2 -> NameScreen {
                        Store.name = it
                        Store.save()
                        name = it
                    }
                    else -> MainScreen(name) {
                        Store.name = ""
                        Store.save()
                        name = ""
                    }
                }
            }
        }
    }
}

@Composable
private fun Fact(icon: ImageVector, title: String, detail: String) {
    Row(Modifier.padding(bottom = 14.dp)) {
        Icon(icon, null, Modifier.padding(top = 2.dp).size(22.dp), tint = Accent)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(detail, color = Subtle, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

/** Shown once, before anything else. */
@Composable
internal fun TermsScreen(onAccept: () -> Unit) {
    var reading by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 620.dp).fillMaxSize().padding(horizontal = 32.dp, vertical = 28.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                LogoMark(Modifier.width(48.dp))
                Spacer(Modifier.height(20.dp))
                Text("Before you start", fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Kiku is a free, open-source personal project made by one person. There's no company behind it, and it comes with no warranty.",
                    color = Subtle, fontSize = 15.sp, lineHeight = 21.sp,
                )
                Spacer(Modifier.height(18.dp))
                Column(Modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(22.dp)).padding(18.dp)) {
                    Fact(Icons.Rounded.VolunteerActivism, "You're responsible for your use of it", "Use it at your own risk, and only play music you have the right to. The laws where you live apply.")
                    Fact(Icons.Rounded.Public, "Lyrics come from the internet", "The first time a song plays, its title, artist, album and length go to LRCLIB to find its lyrics. Nothing else about you leaves this PC.")
                    Fact(Icons.Rounded.Security, "Your music stays yours", "Kiku only reads your music folders. It never changes your files, and deleting a song moves it to the Recycle Bin.")
                    Fact(Icons.Rounded.Public, "Online music comes from strangers", "Kiku doesn't host or check what people share. Other people can see your IP address, and nothing on that network is encrypted. Only download or share music you have the right to.")
                    Fact(Icons.Rounded.WarningAmber, "No check catches everything", "Kiku refuses downloads that aren't real audio, but that isn't a virus scan and it can't promise a file is safe. Sharing stays off unless you turn it on.")
                }
                TextButton({ reading = true }, Modifier.padding(top = 6.dp)) { Text("Read the full terms and privacy notice") }
            }
            PillButton("Agree and continue", Icons.AutoMirrored.Rounded.ArrowForward, Accent, Color.Black, Modifier.padding(top = 8.dp).fillMaxWidth(), onAccept)
        }
    }
    if (reading) TermsDialog { reading = false }
}

/** First launch only. The name stays on this PC. */
@Composable
internal fun NameScreen(onDone: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val ready = name.isNotBlank()
    fun submit() {
        if (ready) onDone(name.trim())
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(420.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            LogoMark(Modifier.width(76.dp))
            Spacer(Modifier.height(40.dp))
            Text("Welcome to Kiku", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("What's your name?", color = Subtle, fontSize = 16.sp)
            Spacer(Modifier.height(24.dp))
            Box(Modifier.fillMaxWidth().height(52.dp).liquidGlass(RoundedCornerShape(14.dp)).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                if (name.isEmpty()) Text("Your name", color = Subtle, fontSize = 16.sp)
                BasicTextField(
                    name, { name = it.take(30) },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                    cursorBrush = SolidColor(Accent),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).onKeyEvent {
                        if (it.type == KeyEventType.KeyDown && it.key == Key.Enter) submit()
                        false
                    },
                )
            }
            Spacer(Modifier.height(16.dp))
            PillButton(
                "Continue", Icons.AutoMirrored.Rounded.ArrowForward,
                if (ready) Accent else Color.White.copy(alpha = 0.1f), if (ready) Color.Black else Color.White,
                Modifier.fillMaxWidth(),
            ) { submit() }
        }
    }
}
