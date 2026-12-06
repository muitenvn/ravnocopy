package com.example

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppLogger
import com.example.data.GamepadFingerCount
import com.example.data.GamepadLayoutMode
import com.example.data.SettingsRepository
import com.example.ui.components.VirtualGamepadOverlay
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w840dp-h390dp-land-xhdpi")
class VirtualGamepadMultiTouchTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class RecordingWebView(context: Context) : WebView(context) {
        val jsLog = mutableListOf<String>()
        override fun evaluateJavascript(script: String, resultCallback: ValueCallback<String>?) {
            jsLog.add(script)
            resultCallback?.onReceiveValue("null")
        }
    }

    /**
     * Simulates Chromium WebView touch behavior underneath VirtualGamepadOverlay:
     * consumes touches and calls requestDisallowInterceptTouchEvent(true) on ACTION_DOWN.
     */
    private class ChromiumLikeTouchView(context: Context) : View(context) {
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            return true
        }
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SettingsRepository.init(context)
        SettingsRepository.updateGamepadLayoutMode(GamepadLayoutMode.AUTO_BY_GAME)
        SettingsRepository.updateGamepadAbxySplitMode(true)
        SettingsRepository.updateGamepadDpadSplitMode(false)
        SettingsRepository.updateGamepadSprintLockEnabled(false)
        SettingsRepository.setFingerCountForGenre("ACTION_ADVENTURE", GamepadFingerCount.fromFingers(4))
        AppLogger.setDetailedLoggingEnabled(false)
        AppLogger.clear()
    }

    @After
    fun tearDown() {
        AppLogger.setDetailedLoggingEnabled(true)
        AppLogger.clear()
    }

    private fun buildMotionEvent(
        downTime: Long,
        eventTime: Long,
        action: Int,
        pointers: List<Pair<Int, Offset>>
    ): MotionEvent {
        val props = Array(pointers.size) { idx ->
            MotionEvent.PointerProperties().apply {
                id = pointers[idx].first
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(pointers.size) { idx ->
            MotionEvent.PointerCoords().apply {
                x = pointers[idx].second.x
                y = pointers[idx].second.y
                pressure = 1f
                size = 1f
            }
        }
        return MotionEvent.obtain(
            downTime,
            eventTime,
            action,
            pointers.size,
            props,
            coords,
            0,
            0,
            1f,
            1f,
            0,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0
        )
    }

    private fun dispatch(
        root: View,
        downTime: Long,
        eventTime: Long,
        action: Int,
        pointers: List<Pair<Int, Offset>>
    ) {
        val ev = buildMotionEvent(downTime, eventTime, action, pointers)
        root.dispatchTouchEvent(ev)
        ev.recycle()
    }

    private fun nodeCenter(label: String): Offset {
        val bounds = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        return Offset(bounds.center.x, bounds.center.y)
    }

    @Test
    fun `hold A and tap every other button dispatches press and release`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recordingWebView = RecordingWebView(context)
        var composeRootView: View? = null

        composeRule.setContent {
            composeRootView = LocalView.current
            Box(modifier = Modifier.size(width = 840.dp, height = 390.dp)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ChromiumLikeTouchView(it) }
                )
                VirtualGamepadOverlay(
                    webView = recordingWebView,
                    gameKey = "where_winds_meet",
                    gameDisplayName = "Where Winds Meet",
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        composeRule.waitForIdle()
        val root = composeRootView!!

        val aPos = nodeCenter("A")
        val pairs = listOf(
            "B" to 1,
            "X" to 2,
            "Y" to 3,
            "LB" to 4,
            "RB" to 5,
            "LT" to 6,
            "RT" to 7,
            "L3" to 10,
            "R3" to 11
        ).map { (label, idx) -> Triple(label, idx, nodeCenter(label)) }

        var t = SystemClock.uptimeMillis()
        val dt = t
        dispatch(root, dt, t, MotionEvent.ACTION_DOWN, listOf(0 to aPos))
        composeRule.waitForIdle()
        assertTrue("Button A press must dispatch", recordingWebView.jsLog.any { it.contains("__cpBtn(0,true") })

        for ((label, btnIdx, pos) in pairs) {
            recordingWebView.jsLog.clear()
            t += 16
            dispatch(
                root,
                dt,
                t,
                MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                listOf(0 to aPos, 1 to pos)
            )
            composeRule.waitForIdle()
            assertTrue("Hold A + tap $label must dispatch press", recordingWebView.jsLog.any { it.contains("__cpBtn($btnIdx,true") })

            t += 16
            dispatch(
                root,
                dt,
                t,
                MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                listOf(0 to aPos, 1 to pos)
            )
            composeRule.waitForIdle()
            assertTrue("Hold A + release $label must dispatch release", recordingWebView.jsLog.any { it.contains("__cpBtn($btnIdx,false") })
        }

        recordingWebView.jsLog.clear()
        t += 16
        dispatch(root, dt, t, MotionEvent.ACTION_UP, listOf(0 to aPos))
        composeRule.waitForIdle()
        assertTrue("Releasing A must dispatch false", recordingWebView.jsLog.any { it.contains("__cpBtn(0,false") })
    }

    @Test
    fun `hold and drag Left Stick while tapping every button repeatedly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recordingWebView = RecordingWebView(context)
        var composeRootView: View? = null

        composeRule.setContent {
            composeRootView = LocalView.current
            Box(modifier = Modifier.size(width = 840.dp, height = 390.dp)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ChromiumLikeTouchView(it) }
                )
                VirtualGamepadOverlay(
                    webView = recordingWebView,
                    gameKey = "where_winds_meet",
                    gameDisplayName = "Where Winds Meet",
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        composeRule.waitForIdle()
        val root = composeRootView!!

        val lCenter = nodeCenter("L")
        val targets = listOf(
            "A" to 0,
            "B" to 1,
            "X" to 2,
            "Y" to 3,
            "LB" to 4,
            "RB" to 5,
            "LT" to 6,
            "RT" to 7,
            "L3" to 10,
            "R3" to 11,
            "▲" to 12
        ).map { (label, idx) -> Triple(label, idx, nodeCenter(label)) }

        var t = SystemClock.uptimeMillis()
        val dt = t
        dispatch(root, dt, t, MotionEvent.ACTION_DOWN, listOf(0 to lCenter))
        composeRule.waitForIdle()

        // Drag L continuously (including outside stick radius) while tapping each button twice
        for ((i, entry) in targets.withIndex()) {
            val (label, btnIdx, pos) = entry
            val lCur = if (i % 2 == 0) {
                Offset(lCenter.x + 28f, lCenter.y - 14f)
            } else {
                Offset(lCenter.x + 150f, lCenter.y - 120f)
            }
            repeat(2) { rep ->
                t += 16
                dispatch(root, dt, t, MotionEvent.ACTION_MOVE, listOf(0 to lCur))
                recordingWebView.jsLog.clear()

                t += 16
                dispatch(
                    root,
                    dt,
                    t,
                    MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    listOf(0 to lCur, 1 to pos)
                )
                composeRule.waitForIdle()
                assertTrue(
                    "Hold L + tap $label (rep $rep) must press idx=$btnIdx",
                    recordingWebView.jsLog.any { it.contains("__cpBtn($btnIdx,true") }
                )

                t += 16
                dispatch(
                    root,
                    dt,
                    t,
                    MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    listOf(0 to lCur, 1 to pos)
                )
                composeRule.waitForIdle()
                assertTrue(
                    "Hold L + release $label (rep $rep) must release idx=$btnIdx",
                    recordingWebView.jsLog.any { it.contains("__cpBtn($btnIdx,false") }
                )
            }
        }

        // Release L returns stick to neutral (0, 0)
        recordingWebView.jsLog.clear()
        t += 16
        dispatch(root, dt, t, MotionEvent.ACTION_UP, listOf(0 to lCenter))
        composeRule.waitForIdle()
        assertTrue("Releasing L must return stick to neutral", recordingWebView.jsLog.any { it.contains("__cpStick(0,0.0,1,0.0)") })
    }

    @Test
    fun `merged ABXY pad and three-finger pointer release order with AndroidView sibling`() {
        SettingsRepository.updateGamepadAbxySplitMode(false)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recordingWebView = RecordingWebView(context)
        var composeRootView: View? = null

        composeRule.setContent {
            composeRootView = LocalView.current
            Box(modifier = Modifier.size(width = 840.dp, height = 390.dp)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ChromiumLikeTouchView(it) }
                )
                VirtualGamepadOverlay(
                    webView = recordingWebView,
                    gameKey = "generic_game",
                    gameDisplayName = "Generic",
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        composeRule.waitForIdle()
        val root = composeRootView!!

        val lPos = nodeCenter("L")
        val aPos = nodeCenter("A")
        val bPos = nodeCenter("B")
        val rtPos = nodeCenter("RT")

        var t = SystemClock.uptimeMillis()
        val dt = t
        // 3-finger: hold L (ptr 0), hold A on merged VirtualAbxyPad (ptr 1), tap RT (ptr 2)
        dispatch(root, dt, t, MotionEvent.ACTION_DOWN, listOf(0 to lPos))
        t += 16
        dispatch(
            root,
            dt,
            t,
            MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            listOf(0 to lPos, 1 to aPos)
        )
        t += 16
        dispatch(
            root,
            dt,
            t,
            MotionEvent.ACTION_POINTER_DOWN or (2 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            listOf(0 to lPos, 1 to aPos, 2 to rtPos)
        )
        composeRule.waitForIdle()
        assertTrue("3-finger hold L + A + tap RT must press A", recordingWebView.jsLog.any { it.contains("__cpBtn(0,true") })
        assertTrue("3-finger hold L + A + tap RT must press RT", recordingWebView.jsLog.any { it.contains("__cpBtn(7,true") })

        // Lift RT (idx 2) and L (idx 0) while A (ptr 1) remains held, then tap B with ptr 0
        t += 16
        dispatch(
            root,
            dt,
            t,
            MotionEvent.ACTION_POINTER_UP or (2 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            listOf(0 to lPos, 1 to aPos, 2 to rtPos)
        )
        t += 16
        dispatch(
            root,
            dt,
            t,
            MotionEvent.ACTION_POINTER_UP or (0 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            listOf(0 to lPos, 1 to aPos)
        )
        composeRule.waitForIdle()

        recordingWebView.jsLog.clear()
        t += 16
        dispatch(
            root,
            dt,
            t,
            MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            listOf(1 to aPos, 0 to bPos)
        )
        composeRule.waitForIdle()
        assertTrue("Hold A + tap B inside merged ABXY pad must press B", recordingWebView.jsLog.any { it.contains("__cpBtn(1,true") })

        t += 16
        dispatch(
            root,
            dt,
            t,
            MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            listOf(1 to aPos, 0 to bPos)
        )
        t += 16
        dispatch(root, dt, t, MotionEvent.ACTION_UP, listOf(1 to aPos))
        composeRule.waitForIdle()
    }

    @Test
    fun `PAD-TOUCH logging respects AppLogger detailed toggle`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recordingWebView = RecordingWebView(context)
        var composeRootView: View? = null

        AppLogger.setDetailedLoggingEnabled(false)
        AppLogger.clear()

        composeRule.setContent {
            composeRootView = LocalView.current
            Box(modifier = Modifier.size(width = 840.dp, height = 390.dp)) {
                VirtualGamepadOverlay(
                    webView = recordingWebView,
                    gameKey = "where_winds_meet",
                    gameDisplayName = "Where Winds Meet",
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        composeRule.waitForIdle()
        val root = composeRootView!!
        val aPos = nodeCenter("A")

        // Tap while detailed logging is OFF -> zero PAD-TOUCH entries
        var t = SystemClock.uptimeMillis()
        dispatch(root, t, t, MotionEvent.ACTION_DOWN, listOf(0 to aPos))
        t += 16
        dispatch(root, t - 16, t, MotionEvent.ACTION_UP, listOf(0 to aPos))
        composeRule.waitForIdle()
        Thread.sleep(350L)
        assertFalse(
            "PAD-TOUCH must stay silent when detailed logging is OFF",
            AppLogger.logs.value.any { it.tag == "PAD-TOUCH" }
        )

        // Enable detailed logging -> DOWN, UP, JS_BATCH logs appear
        AppLogger.setDetailedLoggingEnabled(true)
        t += 32
        dispatch(root, t, t, MotionEvent.ACTION_DOWN, listOf(0 to aPos))
        t += 16
        dispatch(root, t - 16, t, MotionEvent.ACTION_UP, listOf(0 to aPos))
        composeRule.waitForIdle()
        Thread.sleep(350L)

        val padTouchLogs = AppLogger.logs.value.filter { it.tag == "PAD-TOUCH" }
        assertTrue("Expected PAD-TOUCH DOWN log for btn_a, got: $padTouchLogs", padTouchLogs.any { it.message.contains("node=btn_a act=DOWN") })
        assertTrue("Expected PAD-TOUCH UP log for btn_a, got: $padTouchLogs", padTouchLogs.any { it.message.contains("node=btn_a act=UP") })
        assertTrue("Expected PAD-TOUCH JS_BATCH DISPATCH log, got: $padTouchLogs", padTouchLogs.any { it.message.contains("node=JS_BATCH act=DISPATCH") })
    }
}
