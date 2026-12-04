package com.kiku.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberDialogState
import kotlinx.coroutines.delay
import org.junit.Test
import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import javax.swing.SwingUtilities
import kotlin.test.assertEquals

// pill loses a mouse-up → compose eats the next click, LostRelease gives it back. KIKU_PILL_CLICK=1, one window off-screen, real mouse untouched
class PillClickCheck {
    @Test
    fun aLostReleaseDoesntEatTheNextClick() {
        if (System.getenv("KIKU_PILL_CLICK") == null) return
        var clicks = 0
        var lost = -1
        var mended = -1
        application(exitProcessOnExit = false) {
            DialogWindow({}, rememberDialogState(WindowPosition((-3000).dp, (-3000).dp), DpSize(300.dp, 40.dp)), title = "pill", undecorated = true, focusable = false) {
                val mender = remember { LostRelease(window) }
                DisposableEffect(Unit) {
                    Toolkit.getDefaultToolkit().addAWTEventListener(mender, AWTEvent.MOUSE_EVENT_MASK)
                    onDispose { Toolkit.getDefaultToolkit().removeAWTEventListener(mender) }
                }
                // same stack as the pill: drag on the whole thing, a button on top
                Box(Modifier.fillMaxSize().pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> change.consume() } }) {
                    Box(Modifier.size(30.dp).clickable(null, indication = null) { clicks++ })
                }
                LaunchedEffect(Unit) {
                    delay(1_000)
                    val target = SwingUtilities.getDeepestComponentAt(window.contentPane, 15, 15)
                    suspend fun send(id: Int) {
                        val held = if (id == MouseEvent.MOUSE_PRESSED) InputEvent.BUTTON1_DOWN_MASK else 0
                        target.dispatchEvent(MouseEvent(target, id, System.currentTimeMillis(), held, 15, 15, 1, false, MouseEvent.BUTTON1))
                        delay(150)
                    }
                    // a press whose up went to the taskbar, then a whole click
                    send(MouseEvent.MOUSE_PRESSED)
                    send(MouseEvent.MOUSE_PRESSED)
                    send(MouseEvent.MOUSE_RELEASED)
                    lost = clicks
                    clicks = 0
                    // same, but the loop mends it in between
                    send(MouseEvent.MOUSE_PRESSED)
                    mender.mend()
                    delay(150)
                    send(MouseEvent.MOUSE_PRESSED)
                    send(MouseEvent.MOUSE_RELEASED)
                    mended = clicks
                    exitApplication()
                }
            }
        }
        println("PILLCLICK lost-release clicks: $lost of 2, mended: $mended of 2")
        assertEquals(1, lost, "without the mend compose should eat one click (else the theory's wrong)")
        assertEquals(2, mended)
    }
}
