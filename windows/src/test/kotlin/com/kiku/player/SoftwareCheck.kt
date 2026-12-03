package com.kiku.player

import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberDialogState
import kotlinx.coroutines.delay
import org.junit.Test

// small windows draw w/o the gpu or rtss hooks them. KIKU_SOFTWARE_CHECK=1, opens 2 windows off-screen
class SoftwareCheck {
    @Test
    fun smallWindowsDrawWithoutTheGpu() {
        if (System.getenv("KIKU_SOFTWARE_CHECK") == null) return
        application(exitProcessOnExit = false) {
            var later by remember { mutableStateOf(false) }
            // like the tray panel: shown straight away
            DialogWindow({}, rememberDialogState(WindowPosition((-3000).dp, (-3000).dp), DpSize(200.dp, 100.dp)), title = "now", undecorated = true) {
                remember { window.drawWithoutGpu() }
                Text("now")
                LaunchedEffect(Unit) {
                    delay(1_500)
                    println("SOFTWARECHECK shown-at-once: ${window.skiaLayer()?.renderApi} ${window.skiaLayer()?.renderInfo?.lines()?.firstOrNull()}")
                }
            }
            // like the taskbar player: hidden first, shown later
            DialogWindow({}, rememberDialogState(WindowPosition((-3000).dp, (-2800).dp), DpSize(200.dp, 100.dp)), visible = later, title = "later", undecorated = true, focusable = false) {
                remember { window.drawWithoutGpu() }
                Text("later")
                LaunchedEffect(Unit) {
                    delay(500)
                    later = true
                    delay(1_500)
                    println("SOFTWARECHECK shown-later: ${window.skiaLayer()?.renderApi} ${window.skiaLayer()?.renderInfo?.lines()?.firstOrNull()}")
                    delay(500)
                    exitApplication()
                }
            }
        }
    }
}
