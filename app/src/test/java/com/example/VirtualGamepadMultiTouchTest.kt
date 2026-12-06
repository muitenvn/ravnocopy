package com.example

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebView
import com.example.cloudplay.MultiTouchMotionEventNormalizer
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowMotionEvent
import org.robolectric.util.reflector.Direct
import org.robolectric.util.reflector.ForType
import org.robolectric.util.reflector.Reflector.reflector
import java.util.IdentityHashMap

@Implements(MotionEvent::class)
class RawScaledShadowMotionEvent : ShadowMotionEvent() {
    @ForType(MotionEvent::class, direct = true)
    private interface MotionEventDirect {
        @Direct fun getRawX(): Float
        @Direct fun getRawY(): Float
        @Direct fun getRawX(pointerIndex: Int): Float
        @Direct fun getRawY(pointerIndex: Int): Float
    }

    companion object {
        private val rawScaleByEvent = IdentityHashMap<MotionEvent, Float>()
        fun setRawScale(ev: MotionEvent, scale: Float) {
            rawScaleByEvent[ev] = scale
        }
        fun clear(ev: MotionEvent) {
            rawScaleByEvent.remove(ev)
        }
        fun clearAll() {
            rawScaleByEvent.clear()
        }
    }

    @RealObject
    private lateinit var realEvent: MotionEvent

    @Implementation
    fun getRawX(): Float {
        val base = reflector(MotionEventDirect::class.java, realEvent).getRawX()
        val s = rawScaleByEvent[realEvent] ?: return base
        return base * s
    }

    @Implementation
    fun getRawY(): Float {
        val base = reflector(MotionEventDirect::class.java, realEvent).getRawY()
        val s = rawScaleByEvent[realEvent] ?: return base
        return base * s
    }

    @Implementation
    fun getRawX(pointerIndex: Int): Float {
        val base = reflector(MotionEventDirect::class.java, realEvent).getRawX(pointerIndex)
        val s = rawScaleByEvent[realEvent] ?: return base
        return base * s
    }

    @Implementation
    fun getRawY(pointerIndex: Int): Float {
        val base = reflector(MotionEventDirect::class.java, realEvent).getRawY(pointerIndex)
        val s = rawScaleByEvent[realEvent] ?: return base
        return base * s
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [36],
    qualifiers = "w840dp-h390dp-land-xhdpi",
    shadows = [RawScaledShadowMotionEvent::class]
)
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
        RawScaledShadowMotionEvent.clearAll()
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
        assertTrue("Expected PAD-TOUCH DOWN log to include root/size bounds, got: $padTouchLogs", padTouchLogs.any { it.message.contains("node=btn_a act=DOWN") && it.message.contains("root=(") && it.message.contains("size=(") })
        assertTrue("Expected PAD-TOUCH UP log for btn_a, got: $padTouchLogs", padTouchLogs.any { it.message.contains("node=btn_a act=UP") })
        assertTrue("Expected PAD-TOUCH JS_BATCH DISPATCH log, got: $padTouchLogs", padTouchLogs.any { it.message.contains("node=JS_BATCH act=DISPATCH") })
    }

    /**
     * Builds a MotionEvent whose local getX/Y(i) match [pointers] while getRawX/Y(i) are
     * scaled by [rawScale] (authentically reproducing Android 12-15 / OEM mRawTransform
     * display compatibility downscaling such as 0.90x).
     */
    private fun buildRawScaledMotionEvent(
        downTime: Long,
        eventTime: Long,
        action: Int,
        pointers: List<Pair<Int, Offset>>,
        rawScale: Float
    ): MotionEvent {
        val ev = buildMotionEvent(downTime, eventTime, action, pointers)
        RawScaledShadowMotionEvent.setRawScale(ev, rawScale)
        return ev
    }

    private fun recycleScaled(ev: MotionEvent) {
        RawScaledShadowMotionEvent.clear(ev)
        ev.recycle()
    }

    private fun parseDownPosAndBounds(logMessage: String): Triple<Pair<Int, Int>, Pair<Int, Int>, Pair<Int, Int>>? {
        val posMatch = Regex("""pos=\((-?\d+),(-?\d+)\)""").find(logMessage) ?: return null
        val rootMatch = Regex("""root=\((-?\d+),(-?\d+)\)""").find(logMessage) ?: return null
        val sizeMatch = Regex("""size=\((\d+)x(\d+)\)""").find(logMessage) ?: return null
        return Triple(
            posMatch.groupValues[1].toInt() to posMatch.groupValues[2].toInt(),
            rootMatch.groupValues[1].toInt() to rootMatch.groupValues[2].toInt(),
            sizeMatch.groupValues[1].toInt() to sizeMatch.groupValues[2].toInt()
        )
    }

    @Test
    fun `raw-scaled 0_90x multi-touch misses without normalizer and hits exact center with normalizer`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recordingWebView = RecordingWebView(context)
        var composeRootView: View? = null
        AppLogger.setDetailedLoggingEnabled(true)
        AppLogger.clear()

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
        val xCenter = nodeCenter("X")
        val rbCenter = nodeCenter("RB")
        val ltCenter = nodeCenter("LT")

        // Verify normalizer is a zero-op on single pointer and unscaled 1.0x multi-touch
        val singleEv = buildRawScaledMotionEvent(100L, 100L, MotionEvent.ACTION_DOWN, listOf(0 to lCenter), 0.90f)
        assertNull("Single-pointer event must not be normalized", MultiTouchMotionEventNormalizer.normalizeIfRawScaled(singleEv))
        recycleScaled(singleEv)

        val unscaledMulti = buildMotionEvent(
            100L,
            116L,
            MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            listOf(0 to lCenter, 1 to xCenter)
        )
        assertNull("Unscaled 1.0x multi-touch event must not be normalized", MultiTouchMotionEventNormalizer.normalizeIfRawScaled(unscaledMulti))
        unscaledMulti.recycle()

        // 1) Prove exact real-device bug: 0.90x raw-scaled ACTION_POINTER_DOWN on X center while holding L
        var t = SystemClock.uptimeMillis()
        val dt = t
        val downL = buildRawScaledMotionEvent(dt, t, MotionEvent.ACTION_DOWN, listOf(0 to lCenter), 0.90f)
        root.dispatchTouchEvent(downL)
        recycleScaled(downL)
        composeRule.waitForIdle()

        recordingWebView.jsLog.clear()
        t += 16
        val unfixedX = buildRawScaledMotionEvent(
            dt,
            t,
            MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            listOf(0 to lCenter, 1 to xCenter),
            0.90f
        )
        // Confirm test event truly has 0.90x raw-vs-local ratio
        val expectedRawDeltaX = 0.90f * (unfixedX.getX(1) - unfixedX.getX(0))
        val actualRawDeltaX = unfixedX.getRawX(1) - unfixedX.getRawX(0)
        assertTrue(
            "Expected 0.90x raw delta (~$expectedRawDeltaX) vs actual $actualRawDeltaX",
            abs(actualRawDeltaX - expectedRawDeltaX) <= 2f
        )
        val normalizedProbe = MultiTouchMotionEventNormalizer.normalizeIfRawScaled(unfixedX)
        assertNotNull("0.90x raw-scaled multi-touch must trigger normalizer", normalizedProbe)
        normalizedProbe!!.recycle()

        // Dispatch WITHOUT normalizer -> Compose 1.7.0 shifts ptr 1 left toward L and MISSES btn_x
        root.dispatchTouchEvent(unfixedX)
        recycleScaled(unfixedX)
        t += 16
        val upUnfixedX = buildRawScaledMotionEvent(
            dt,
            t,
            MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            listOf(0 to lCenter, 1 to xCenter),
            0.90f
        )
        root.dispatchTouchEvent(upUnfixedX)
        recycleScaled(upUnfixedX)
        composeRule.waitForIdle()
        assertFalse(
            "Without normalizer, 0.90x raw-scaled center tap on X while holding L reproduces the miss",
            recordingWebView.jsLog.any { it.contains("__cpBtn(2,true") }
        )

        // 2) Dispatch WITH normalizer for EVERY button center while holding L -> all must hit at exact center!
        val targets = listOf(
            Triple("A", "btn_a", 0),
            Triple("B", "btn_b", 1),
            Triple("X", "btn_x", 2),
            Triple("Y", "btn_y", 3),
            Triple("LB", "btn_lb", 4),
            Triple("RB", "btn_rb", 5),
            Triple("LT", "btn_lt", 6),
            Triple("RT", "btn_rt", 7),
            Triple("L3", "btn_l3", 10),
            Triple("R3", "btn_r3", 11)
        )
        for ((label, nodeId, btnIdx) in targets) {
            val center = nodeCenter(label)
            recordingWebView.jsLog.clear()
            AppLogger.clear()
            t += 16
            val rawDown = buildRawScaledMotionEvent(
                dt,
                t,
                MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                listOf(0 to lCenter, 1 to center),
                0.90f
            )
            val fixedDown = MultiTouchMotionEventNormalizer.normalizeIfRawScaled(rawDown) ?: rawDown
            root.dispatchTouchEvent(fixedDown)
            if (fixedDown !== rawDown) fixedDown.recycle()
            recycleScaled(rawDown)
            composeRule.waitForIdle()
            Thread.sleep(50L)

            assertTrue(
                "Normalized 0.90x hold L + center tap $label must press idx=$btnIdx",
                recordingWebView.jsLog.any { it.contains("__cpBtn($btnIdx,true") }
            )
            val downLog = AppLogger.logs.value.lastOrNull {
                it.tag == "PAD-TOUCH" && it.message.contains("node=$nodeId act=DOWN")
            }
            assertNotNull("Expected PAD-TOUCH DOWN for $nodeId", downLog)
            val parsed = parseDownPosAndBounds(downLog!!.message)
            assertNotNull("Expected pos/root/size in ${downLog.message}", parsed)
            val (localPos, _, size) = parsed!!
            assertTrue(
                "Expected $nodeId hit near center (${size.first / 2},${size.second / 2}), got $localPos",
                abs(localPos.first - size.first / 2) <= 3 && abs(localPos.second - size.second / 2) <= 3
            )

            t += 16
            val rawUp = buildRawScaledMotionEvent(
                dt,
                t,
                MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                listOf(0 to lCenter, 1 to center),
                0.90f
            )
            val fixedUp = MultiTouchMotionEventNormalizer.normalizeIfRawScaled(rawUp) ?: rawUp
            root.dispatchTouchEvent(fixedUp)
            if (fixedUp !== rawUp) fixedUp.recycle()
            recycleScaled(rawUp)
            composeRule.waitForIdle()
        }

        // Release L
        t += 16
        val upL = buildRawScaledMotionEvent(dt, t, MotionEvent.ACTION_UP, listOf(0 to lCenter), 0.90f)
        root.dispatchTouchEvent(upL)
        recycleScaled(upL)
        composeRule.waitForIdle()

        // 3) Reverse direction: hold RB (right) and tap LT (left) under 0.90x scaling
        t += 32
        val dt2 = t
        val downRb = buildRawScaledMotionEvent(dt2, t, MotionEvent.ACTION_DOWN, listOf(0 to rbCenter), 0.90f)
        root.dispatchTouchEvent(downRb)
        recycleScaled(downRb)
        composeRule.waitForIdle()

        recordingWebView.jsLog.clear()
        AppLogger.clear()
        t += 16
        val rawDownLt = buildRawScaledMotionEvent(
            dt2,
            t,
            MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            listOf(0 to rbCenter, 1 to ltCenter),
            0.90f
        )
        val fixedDownLt = MultiTouchMotionEventNormalizer.normalizeIfRawScaled(rawDownLt)
        assertNotNull("Reverse RB->LT 0.90x event must be normalized", fixedDownLt)
        root.dispatchTouchEvent(fixedDownLt!!)
        fixedDownLt.recycle()
        recycleScaled(rawDownLt)
        composeRule.waitForIdle()
        Thread.sleep(50L)

        assertTrue("Normalized reverse hold RB + tap LT must press LT", recordingWebView.jsLog.any { it.contains("__cpBtn(6,true") })
        val ltDown = AppLogger.logs.value.lastOrNull { it.tag == "PAD-TOUCH" && it.message.contains("node=btn_lt act=DOWN") }
        assertNotNull("Expected PAD-TOUCH DOWN for btn_lt", ltDown)
        val (ltLocal, _, ltSize) = parseDownPosAndBounds(ltDown!!.message)!!
        assertTrue(
            "Expected btn_lt hit near center (${ltSize.first / 2},${ltSize.second / 2}), got $ltLocal",
            abs(ltLocal.first - ltSize.first / 2) <= 3 && abs(ltLocal.second - ltSize.second / 2) <= 3
        )
    }

    @Test
    fun `visual layout bounds equal hit bounds before and during holding L`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recordingWebView = RecordingWebView(context)
        var composeRootView: View? = null
        AppLogger.setDetailedLoggingEnabled(true)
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
        Thread.sleep(100L)
        val root = composeRootView!!

        assertTrue(
            "Expected OVERLAY_LAYOUT RELAYOUT log on initial measure",
            AppLogger.logs.value.any { it.tag == "PAD-TOUCH" && it.message.contains("node=OVERLAY_LAYOUT act=RELAYOUT") }
        )

        val buttonLabels = listOf(
            "A" to "btn_a",
            "B" to "btn_b",
            "X" to "btn_x",
            "Y" to "btn_y",
            "LB" to "btn_lb",
            "RB" to "btn_rb",
            "LT" to "btn_lt",
            "RT" to "btn_rt",
            "L3" to "btn_l3",
            "R3" to "btn_r3"
        )
        val boundsBefore = buttonLabels.associate { (label, _) ->
            label to composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        }

        // Hold and drag L
        val lCenter = nodeCenter("L")
        var t = SystemClock.uptimeMillis()
        val dt = t
        dispatch(root, dt, t, MotionEvent.ACTION_DOWN, listOf(0 to lCenter))
        t += 16
        val lDragged = Offset(lCenter.x + 60f, lCenter.y - 45f)
        dispatch(root, dt, t, MotionEvent.ACTION_MOVE, listOf(0 to lDragged))
        composeRule.waitForIdle()

        // Verify zero visual bounds drift and exact center hits while L is held
        for ((label, nodeId) in buttonLabels) {
            val before = boundsBefore.getValue(label)
            val during = composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertEquals("$label left must not drift while holding L", before.left, during.left, 1f)
            assertEquals("$label top must not drift while holding L", before.top, during.top, 1f)
            assertEquals("$label width must not drift while holding L", before.width, during.width, 1f)
            assertEquals("$label height must not drift while holding L", before.height, during.height, 1f)

            AppLogger.clear()
            t += 16
            dispatch(
                root,
                dt,
                t,
                MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                listOf(0 to lDragged, 1 to Offset(during.center.x, during.center.y))
            )
            composeRule.waitForIdle()
            Thread.sleep(50L)

            val downLog = AppLogger.logs.value.lastOrNull {
                it.tag == "PAD-TOUCH" && it.message.contains("node=$nodeId act=DOWN")
            }
            assertNotNull("Expected PAD-TOUCH DOWN for $nodeId while holding L", downLog)
            val parsed = parseDownPosAndBounds(downLog!!.message)
            assertNotNull("Expected pos/root/size in ${downLog.message}", parsed)
            val (localPos, loggedRoot, loggedSize) = parsed!!
            val expectedLocalX = (during.center.x - loggedRoot.first).roundToInt()
            val expectedLocalY = (during.center.y - loggedRoot.second).roundToInt()
            assertTrue(
                "$nodeId hit local $localPos must match visual center offset ($expectedLocalX,$expectedLocalY) (size=$loggedSize)",
                abs(localPos.first - expectedLocalX) <= 2 && abs(localPos.second - expectedLocalY) <= 2
            )

            t += 16
            dispatch(
                root,
                dt,
                t,
                MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                listOf(0 to lDragged, 1 to Offset(during.center.x, during.center.y))
            )
            composeRule.waitForIdle()
        }

        t += 16
        dispatch(root, dt, t, MotionEvent.ACTION_UP, listOf(0 to lDragged))
        composeRule.waitForIdle()
    }
}
