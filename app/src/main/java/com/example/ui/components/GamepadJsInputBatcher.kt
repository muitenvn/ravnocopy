package com.example.ui.components

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Choreographer
import android.webkit.WebView
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.data.AppLogger
import com.example.data.GamepadHapticLevel
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Trạng thái hiển thị thanh chạy nhanh L3 tách riêng khỏi tầng VirtualGamepadOverlay.
 * Nhờ đọc state chỉ bên trong FloatingL3SprintZoneOverlay, việc đẩy cần trái (L) ở 60–120Hz
 * KHÔNG còn ép Compose vẽ lại toàn bộ 20+ nút tay cầm ảo.
 */
@Stable
internal class LeftStickSprintVisualState {
    var isTouching by mutableStateOf(false)
    var isAutoSprinting by mutableStateOf(false)
    var upProgress by mutableFloatStateOf(0f)

    fun update(touching: Boolean, sprinting: Boolean, progress: Float) {
        if (isTouching != touching) isTouching = touching
        if (isAutoSprinting != sprinting) isAutoSprinting = sprinting
        if (abs(upProgress - progress) >= 0.01f || (progress == 0f && upProgress != 0f)) {
            upProgress = progress
        }
    }
}

/**
 * Cache Vibrator + trạng thái hasVibrator + VibrationEffect cố định một lần cho mỗi Context.
 * Tránh gọi đồng bộ getSystemService() và hasVibrator() qua Binder IPC trên luồng UI ở mỗi lần bấm nút.
 */
internal class CachedGamepadVibrator(context: Context) {
    private val vibrator: Vibrator?
    private val supported: Boolean
    private val tickEffect: VibrationEffect?
    private val clickEffect: VibrationEffect?
    private val heavyClickEffect: VibrationEffect?

    init {
        val vib: Vibrator? = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Exception) {
            null
        }
        vibrator = vib
        supported = try {
            vib?.hasVibrator() == true
        } catch (_: Exception) {
            false
        }
        if (supported && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tickEffect = try {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
            } catch (_: Exception) {
                null
            }
            clickEffect = try {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
            } catch (_: Exception) {
                null
            }
            heavyClickEffect = try {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
            } catch (_: Exception) {
                null
            }
        } else {
            tickEffect = null
            clickEffect = null
            heavyClickEffect = null
        }
    }

    fun vibrate(level: GamepadHapticLevel, stronger: Boolean = false) {
        if (!supported || level == GamepadHapticLevel.OFF) return
        val vib = vibrator ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val predefined = when {
                    stronger -> heavyClickEffect
                    level == GamepadHapticLevel.LIGHT -> tickEffect
                    else -> clickEffect
                }
                if (predefined != null) {
                    vib.vibrate(predefined)
                    return
                }
            }
            val dur = if (stronger) (level.durationMs + 10L) else level.durationMs
            val amp = if (stronger) (level.amplitude + 50).coerceAtMost(255) else level.amplitude
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && amp > 0) {
                vib.vibrate(VibrationEffect.createOneShot(dur, amp))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(dur.coerceAtLeast(10L))
            }
        } catch (_: Exception) {
            // Bỏ qua lỗi phần cứng rung để không gián đoạn luồng bấm game
        }
    }
}

/**
 * Bộ gộp tín hiệu tay cầm ảo sang WebView không cấp phát rác (Zero-Allocation Fixed Buffer, ~1KB RAM cố định):
 * - Nút bấm & combo (A+X, B+Y, extraButtons) được gom vào MỘT lệnh evaluateJavascript duy nhất và gửi NGAY (0ms trễ).
 * - Chuyển động liên tục của cần trái L, cần phải R và cò analog LT/RT trong cùng khung hình được gộp theo nhịp
 *   vsync (Choreographer) thành MỘT lệnh duy nhất mỗi khung hình thay vì bắn 120–180 lệnh IPC/giây.
 * - Nhả cần về (0, 0) gửi ngay lập tức để không bao giờ trôi nhân vật / trễ dừng camera.
 * - Vẫn gọi đúng hook window.__cpBtn và window.__cpStick hiện có (tương thích ngược 100%).
 */
internal class GamepadJsInputBatcher(
    private val dispatchJs: (String) -> Unit,
    private val scheduleFrame: (() -> Unit) -> Unit = defaultChoreographerScheduler,
    private val cancelFrame: () -> Unit = {}
) {
    private val pendingAxes = FloatArray(4)
    private val lastSentAxes = FloatArray(4) { Float.NaN }
    private val stickPairDirty = BooleanArray(2) // 0 = L (axes 0,1), 1 = R (axes 2,3)

    private val btnDirty = BooleanArray(17)
    private val btnPressed = BooleanArray(17)
    private val btnAnalog = FloatArray(17)

    private val jsBuilder = StringBuilder(256)
    private var frameScheduled = false
    private var attachedWebView: WebView? = null
    private var choreographerCallback: Choreographer.FrameCallback? = null

    constructor(webViewProvider: () -> WebView?) : this(
        dispatchJs = { js -> webViewProvider()?.evaluateJavascript(js, null) },
        scheduleFrame = { },
        cancelFrame = { }
    ) {
        useAndroidChoreographer = true
    }

    private var useAndroidChoreographer = false

    // B3: Tóm tắt JS_BATCH tối đa 1 dòng/giây cho chuyển động cần/cò liên tục, vẫn ghi ngay khi có nhấn/nhả nút.
    private var jsBatchLogWinStartMs: Long = 0L
    private var jsBatchLogTotalInWin: Int = 0
    private var jsBatchLogStickInWin: Int = 0
    private var jsBatchLogBtnInWin: Int = 0

    fun updateWebView(webView: WebView?) {
        attachedWebView = webView
    }

    fun queueButton(buttonIndex: Int, pressed: Boolean, analogValue: Float) {
        if (buttonIndex !in 0..16) return
        val clamped = analogValue.coerceIn(0f, 1f)
        val rounded = (clamped * 100f).roundToInt() / 100f
        btnPressed[buttonIndex] = pressed
        btnAnalog[buttonIndex] = rounded
        btnDirty[buttonIndex] = true
    }

    fun queueButtonAndMaybeFlush(buttonIndex: Int, pressed: Boolean, analogValue: Float, coalesceContinuousAnalog: Boolean) {
        queueButton(buttonIndex, pressed, analogValue)
        val isMidAnalogSwipe = coalesceContinuousAnalog && pressed && analogValue > 0.01f && analogValue < 0.99f
        if (isMidAnalogSwipe) {
            scheduleFlushIfNeeded()
        } else {
            flushNow()
        }
    }

    fun queueStickPair(xAxisIndex: Int, xVal: Float, yAxisIndex: Int, yVal: Float) {
        val pairSlot = when {
            xAxisIndex == 0 && yAxisIndex == 1 -> 0
            xAxisIndex == 2 && yAxisIndex == 3 -> 1
            else -> return
        }
        val rx = (xVal.coerceIn(-1f, 1f) * 100f).roundToInt() / 100f
        val ry = (yVal.coerceIn(-1f, 1f) * 100f).roundToInt() / 100f
        val isReturnToNeutral = (rx == 0f && ry == 0f)
        if (!stickPairDirty[pairSlot] &&
            lastSentAxes[xAxisIndex] == rx &&
            lastSentAxes[yAxisIndex] == ry
        ) {
            return
        }
        pendingAxes[xAxisIndex] = rx
        pendingAxes[yAxisIndex] = ry
        stickPairDirty[pairSlot] = true

        if (isReturnToNeutral) {
            flushNow()
        } else {
            scheduleFlushIfNeeded()
        }
    }

    fun flushNow() {
        cancelScheduledFrame()
        val js = buildPendingJsAndClear() ?: return
        dispatchJsWithLog(js, immediate = true)
    }

    private fun dispatchJsWithLog(js: String, immediate: Boolean) {
        if (AppLogger.isDetailedLoggingEnabled()) {
            val t = SystemClock.uptimeMillis()
            val hasButtonEvent = js.contains("__cpBtn(")
            val hasStickEvent = js.contains("__cpStick(")
            if (jsBatchLogWinStartMs == 0L) {
                jsBatchLogWinStartMs = t
            }
            jsBatchLogTotalInWin++
            if (hasStickEvent) jsBatchLogStickInWin++
            if (hasButtonEvent) jsBatchLogBtnInWin++

            if (hasButtonEvent) {
                val mode = if (immediate) "NOW" else "VSYNC"
                AppLogger.detailLazy("PAD-TOUCH") { "node=JS_BATCH act=BTN mode=$mode t=$t js=$js" }
            }
            val elapsed = t - jsBatchLogWinStartMs
            if (elapsed >= 1000L && jsBatchLogTotalInWin > 0) {
                val tot = jsBatchLogTotalInWin
                val stk = jsBatchLogStickInWin
                val btn = jsBatchLogBtnInWin
                jsBatchLogWinStartMs = t
                jsBatchLogTotalInWin = 0
                jsBatchLogStickInWin = 0
                jsBatchLogBtnInWin = 0
                AppLogger.detailLazy("PAD-TOUCH") {
                    "node=JS_BATCH act=SUMMARY winMs=$elapsed total=$tot stick=$stk btn=$btn t=$t"
                }
            }
        }
        dispatchJs(js)
    }

    fun clearPending() {
        cancelScheduledFrame()
        if (AppLogger.isDetailedLoggingEnabled() && jsBatchLogTotalInWin > 0) {
            val t = SystemClock.uptimeMillis()
            val elapsed = (t - jsBatchLogWinStartMs).coerceAtLeast(0L)
            val tot = jsBatchLogTotalInWin
            val stk = jsBatchLogStickInWin
            val btn = jsBatchLogBtnInWin
            AppLogger.detailLazy("PAD-TOUCH") {
                "node=JS_BATCH act=SUMMARY winMs=$elapsed total=$tot stick=$stk btn=$btn t=$t"
            }
        }
        jsBatchLogWinStartMs = 0L
        jsBatchLogTotalInWin = 0
        jsBatchLogStickInWin = 0
        jsBatchLogBtnInWin = 0
        stickPairDirty[0] = false
        stickPairDirty[1] = false
        for (i in 0 until 4) {
            lastSentAxes[i] = Float.NaN
        }
        for (i in 0 until 17) {
            btnDirty[i] = false
        }
    }

    private fun scheduleFlushIfNeeded() {
        if (frameScheduled) return
        frameScheduled = true
        if (useAndroidChoreographer) {
            try {
                val cb = choreographerCallback ?: Choreographer.FrameCallback {
                    frameScheduled = false
                    val js = buildPendingJsAndClear() ?: return@FrameCallback
                    dispatchJsWithLog(js, immediate = false)
                }.also { choreographerCallback = it }
                Choreographer.getInstance().postFrameCallback(cb)
            } catch (_: Exception) {
                frameScheduled = false
                flushNow()
            }
        } else {
            scheduleFrame {
                frameScheduled = false
                val js = buildPendingJsAndClear() ?: return@scheduleFrame
                dispatchJsWithLog(js, immediate = false)
            }
        }
    }

    private fun cancelScheduledFrame() {
        if (!frameScheduled) return
        frameScheduled = false
        if (useAndroidChoreographer) {
            try {
                choreographerCallback?.let { Choreographer.getInstance().removeFrameCallback(it) }
            } catch (_: Exception) {}
        } else {
            cancelFrame()
        }
    }

    internal fun buildPendingJsAndClear(): String? {
        var hasStick = false
        var hasBtn = false
        if (stickPairDirty[0] || stickPairDirty[1]) hasStick = true
        for (i in 0 until 17) {
            if (btnDirty[i]) {
                hasBtn = true
                break
            }
        }
        if (!hasStick && !hasBtn) return null

        jsBuilder.setLength(0)
        if (hasStick) {
            jsBuilder.append("if(window.__cpStick){")
            if (stickPairDirty[0]) {
                val lx = pendingAxes[0]
                val ly = pendingAxes[1]
                stickPairDirty[0] = false
                lastSentAxes[0] = lx
                lastSentAxes[1] = ly
                jsBuilder.append("window.__cpStick(0,").append(lx).append(",1,").append(ly).append(");")
            }
            if (stickPairDirty[1]) {
                val rx = pendingAxes[2]
                val ry = pendingAxes[3]
                stickPairDirty[1] = false
                lastSentAxes[2] = rx
                lastSentAxes[3] = ry
                jsBuilder.append("window.__cpStick(2,").append(rx).append(",3,").append(ry).append(");")
            }
            jsBuilder.append('}')
        }
        if (hasBtn) {
            jsBuilder.append("if(window.__cpBtn){")
            for (i in 0 until 17) {
                if (btnDirty[i]) {
                    btnDirty[i] = false
                    jsBuilder.append("window.__cpBtn(")
                        .append(i).append(',')
                        .append(btnPressed[i]).append(',')
                        .append(btnAnalog[i]).append(");")
                }
            }
            jsBuilder.append('}')
        }
        return jsBuilder.toString()
    }

    companion object {
        private val defaultChoreographerScheduler: (() -> Unit) -> Unit = { block -> block() }
    }
}
