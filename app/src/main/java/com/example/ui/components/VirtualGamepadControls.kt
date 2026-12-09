package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.width
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.os.SystemClock
import com.example.data.AppLogger
import com.example.data.GamepadButtonPressMode
import com.example.data.GamepadStickCurve
import com.example.ui.theme.SpaceGroteskFontFamily
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

internal fun padTouchLogRestart(nodeId: String, keySummary: String) {
    if (!AppLogger.isDetailedLoggingEnabled()) return
    val t = SystemClock.uptimeMillis()
    AppLogger.detailLazy("PAD-TOUCH") { "node=$nodeId act=RESTART key=$keySummary t=$t" }
}

internal class PadNodeBoundsHolder {
    var rootX: Int = -1
    var rootY: Int = -1
    var width: Int = 0
    var height: Int = 0
}

internal fun Modifier.capturePadBoundsForLog(holder: PadNodeBoundsHolder): Modifier =
    this.onGloballyPositioned { coords ->
        val pos = coords.positionInRoot()
        holder.rootX = pos.x.roundToInt()
        holder.rootY = pos.y.roundToInt()
        holder.width = coords.size.width
        holder.height = coords.size.height
    }

internal fun padTouchLogDown(
    nodeId: String,
    pointerId: Long,
    activeCount: Int,
    wasConsumed: Boolean,
    posX: Int,
    posY: Int,
    bounds: PadNodeBoundsHolder? = null,
    scale: Float = Float.NaN
) {
    if (!AppLogger.isDetailedLoggingEnabled()) return
    val t = SystemClock.uptimeMillis()
    val boundsPart = if (bounds != null && bounds.width > 0) {
        val scrX = bounds.rootX + posX
        val scrY = bounds.rootY + posY
        " scr=($scrX,$scrY) bounds=(${bounds.rootX},${bounds.rootY},${bounds.width}x${bounds.height})"
    } else {
        ""
    }
    val scalePart = if (scale.isFinite()) {
        " scale=${"%.2f".format(java.util.Locale.US, scale)}"
    } else {
        ""
    }
    AppLogger.detailLazy("PAD-TOUCH") {
        "node=$nodeId act=DOWN ptr=$pointerId active=$activeCount consumed=$wasConsumed pos=($posX,$posY)$boundsPart$scalePart t=$t"
    }
}

internal fun padTouchLogEnd(
    nodeId: String,
    endedNormally: Boolean,
    pointerId: Long,
    activeCount: Int
) {
    if (!AppLogger.isDetailedLoggingEnabled()) return
    val t = SystemClock.uptimeMillis()
    val act = if (endedNormally) "UP" else "CANCEL"
    AppLogger.detailLazy("PAD-TOUCH") {
        "node=$nodeId act=$act ptr=$pointerId active=$activeCount t=$t"
    }
}

// Bảng alpha tối giản tối mờ (tonal flat): giữ nền cực thoáng để đỡ che hình game,
// nhưng viền mảnh & chữ Space Grotesk vẫn đọc rất rõ ngay ở mức độ mờ 25%.
private fun padIdleFillAlpha(opacity: Float): Float = (opacity * 0.38f).coerceIn(0.08f, 0.46f)
private fun padIdleBorderAlpha(opacity: Float): Float = (opacity * 0.42f).coerceIn(0.15f, 0.58f)
private fun padIdleTextAlpha(opacity: Float): Float = (opacity + 0.24f).coerceIn(0.46f, 0.96f)

internal fun cappedControlMultiplier(scale: Float, dimScale: Float): Float =
    (scale * dimScale).coerceIn(0.45f, 2.15f)

internal fun cappedControlDimDp(baseDp: Dp, scale: Float, dimScale: Float): Dp =
    baseDp * cappedControlMultiplier(scale, dimScale)

@Composable
internal fun VirtualAnalogStick(
    opacity: Float,
    scale: Float,
    innerDeadzone: Float,
    outerDeadzone: Float = 0.95f,
    sensitivity: Float,
    responseCurve: GamepadStickCurve = GamepadStickCurve.STANDARD,
    label: String,
    enableAutoSprintL3: Boolean,
    sprintTriggerDistance: Float = DEFAULT_SPRINT_TRIGGER_DISTANCE,
    isEditMode: Boolean,
    nodeId: String = label,
    onSprintStateChange: (Boolean) -> Unit,
    onTouchVisualStateChange: (Boolean, Boolean, Float) -> Unit = { _, _, _ -> },
    onMove: (Float, Float) -> Unit
) {
    val density = LocalDensity.current
    val outerSizeDp: Dp = (122.dp * scale)
    val knobSizeDp: Dp = (50.dp * scale)
    val maxRadiusPx = remember(density, scale) {
        with(density) { (44.dp * scale).toPx() }.coerceAtLeast(24f)
    }

    var stickX by remember { mutableFloatStateOf(0f) }
    var stickY by remember { mutableFloatStateOf(0f) }
    var isTouching by remember { mutableStateOf(false) }
    var isAutoSprinting by remember { mutableStateOf(false) }

    val currentInnerDeadzone by rememberUpdatedState(innerDeadzone)
    val currentOuterDeadzone by rememberUpdatedState(outerDeadzone)
    val currentSensitivity by rememberUpdatedState(sensitivity)
    val currentCurve by rememberUpdatedState(responseCurve)
    val currentAutoSprint by rememberUpdatedState(enableAutoSprintL3)
    val currentSprintDist by rememberUpdatedState(
        sprintTriggerDistance.coerceIn(1.15f, MAX_SPRINT_TRIGGER_DISTANCE)
    )
    val currentOnMove by rememberUpdatedState(onMove)
    val currentOnSprintChange by rememberUpdatedState(onSprintStateChange)
    val currentOnTouchVisualChange by rememberUpdatedState(onTouchVisualStateChange)

    LaunchedEffect(isEditMode) {
        if (isEditMode) {
            if (isTouching || stickX != 0f || stickY != 0f) {
                isTouching = false
                stickX = 0f
                stickY = 0f
                currentOnMove(0f, 0f)
            }
            if (isAutoSprinting) {
                isAutoSprinting = false
                currentOnSprintChange(false)
            }
            currentOnTouchVisualChange(false, false, 0f)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (isTouching || stickX != 0f || stickY != 0f) {
                currentOnMove(0f, 0f)
            }
            if (isAutoSprinting) {
                currentOnSprintChange(false)
            }
            currentOnTouchVisualChange(false, false, 0f)
        }
    }

    fun applyDeadzoneAndCurve(rawNorm: Float): Float {
        val absVal = abs(rawNorm)
        val effInner = currentInnerDeadzone.coerceIn(0f, 0.30f)
        val effOuter = currentOuterDeadzone.coerceIn((effInner + 0.10f).coerceAtMost(1f), 1f)
        if (absVal <= effInner) return 0f
        val rescaled = ((absVal - effInner) / (effOuter - effInner)).coerceIn(0f, 1f)
        val sens = currentSensitivity.coerceIn(0.6f, 1.6f)
        val baseExp = when (currentCurve) {
            GamepadStickCurve.LINEAR -> (1f / sens).coerceIn(0.65f, 1.45f)
            GamepadStickCurve.STANDARD -> (1.12f / sens).coerceIn(0.55f, 1.75f)
            GamepadStickCurve.PRECISION -> (1.58f / sens).coerceIn(0.85f, 2.25f)
        }
        return sign(rawNorm) * rescaled.pow(baseExp)
    }

    val idleBorder = Color.White.copy(alpha = padIdleBorderAlpha(opacity))
    val outerBgAlpha = (opacity * 0.28f).coerceIn(0.05f, 0.36f)
    val knobBgAlpha = (opacity * 0.40f).coerceIn(0.10f, 0.50f)
    val knobBorderAlpha = (opacity * 0.52f).coerceIn(0.20f, 0.70f)

    val boundsHolder = remember { PadNodeBoundsHolder() }
    val currentScaleForLog by rememberUpdatedState(scale)

    Box(
        modifier = Modifier
            .size(outerSizeDp)
            .capturePadBoundsForLog(boundsHolder)
            .clip(CircleShape)
            .background(HudBg.copy(alpha = outerBgAlpha))
            .border(
                width = if (isTouching) 1.5.dp else 1.dp,
                color = when {
                    isAutoSprinting -> HudCyan
                    isTouching -> HudAccent
                    else -> idleBorder
                },
                shape = CircleShape
            )
            .then(
                if (isEditMode) {
                    Modifier
                } else {
                    Modifier.pointerInput(maxRadiusPx) {
                        padTouchLogRestart(nodeId, "r=${maxRadiusPx.roundToInt()}")
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = true)
                            padTouchLogDown(
                                nodeId = nodeId,
                                pointerId = down.id.value,
                                activeCount = currentEvent.changes.count { it.pressed },
                                wasConsumed = down.isConsumed,
                                posX = down.position.x.roundToInt(),
                                posY = down.position.y.roundToInt(),
                                bounds = boundsHolder,
                                scale = currentScaleForLog
                            )
                            down.consume()
                            isTouching = true
                            var endedNormally = false
                            var lastActiveCount = currentEvent.changes.count { it.pressed }
                            val centerX = size.width / 2f
                            val centerY = size.height / 2f
                            var lastSentX = 0f
                            var lastSentY = 0f
                            var lastSentAtMs = 0L
                            var lastVisualTouching = false
                            var lastVisualSprinting = false
                            var lastVisualProgress = -1f

                            fun reportVisualIfChanged(touching: Boolean, sprinting: Boolean, progress: Float) {
                                if (touching != lastVisualTouching ||
                                    sprinting != lastVisualSprinting ||
                                    abs(progress - lastVisualProgress) >= 0.03f ||
                                    (progress == 0f && lastVisualProgress != 0f)
                                ) {
                                    lastVisualTouching = touching
                                    lastVisualSprinting = sprinting
                                    lastVisualProgress = progress
                                    currentOnTouchVisualChange(touching, sprinting, progress)
                                }
                            }

                            fun updateFromPos(pos: Offset, forceImmediate: Boolean = false) {
                                val dx = pos.x - centerX
                                val dy = pos.y - centerY
                                val dist = sqrt(dx * dx + dy * dy)
                                val nextStickX: Float
                                val nextStickY: Float
                                if (dist <= maxRadiusPx) {
                                    nextStickX = dx
                                    nextStickY = dy
                                } else if (dist > 0.001f) {
                                    nextStickX = (dx / dist) * maxRadiusPx
                                    nextStickY = (dy / dist) * maxRadiusPx
                                } else {
                                    nextStickX = 0f
                                    nextStickY = 0f
                                }
                                if (abs(nextStickX - stickX) >= 0.4f || abs(nextStickY - stickY) >= 0.4f) {
                                    stickX = nextStickX
                                    stickY = nextStickY
                                }
                                val rawX = (nextStickX / maxRadiusPx).coerceIn(-1f, 1f)
                                val rawY = (nextStickY / maxRadiusPx).coerceIn(-1f, 1f)
                                val curvedX = applyDeadzoneAndCurve(rawX)
                                val curvedY = applyDeadzoneAndCurve(rawY)

                                val deltaX = abs(curvedX - lastSentX)
                                val deltaY = abs(curvedY - lastSentY)
                                if (deltaX >= 0.012f || deltaY >= 0.012f || (curvedX == 0f && curvedY == 0f && (lastSentX != 0f || lastSentY != 0f))) {
                                    val nowMs = android.os.SystemClock.uptimeMillis()
                                    val isFastFlickOrZero = forceImmediate ||
                                        (curvedX == 0f && curvedY == 0f) ||
                                        deltaX >= 0.14f ||
                                        deltaY >= 0.14f
                                    if (isFastFlickOrZero || (nowMs - lastSentAtMs) >= 16L) {
                                        lastSentX = curvedX
                                        lastSentY = curvedY
                                        lastSentAtMs = nowMs
                                        currentOnMove(curvedX, curvedY)
                                    }
                                }

                                // Auto-Sprint L3: kích hoạt khi ngón tay kéo thẳng lên chạm vạch L3 phía trên cần,
                                // giữ L3 khi cần còn đẩy lên trên (-60% Y) và nhả sạch khi hạ xuống hoặc thả tay.
                                if (currentAutoSprint) {
                                    val rawUnclampedX = dx / maxRadiusPx
                                    val rawUnclampedY = dy / maxRadiusPx
                                    val triggerY = (currentSprintDist - 0.12f).coerceAtLeast(1.10f)
                                    val shouldSprint = if (!isAutoSprinting) {
                                        rawUnclampedY <= -triggerY && abs(rawUnclampedX) < 0.72f
                                    } else {
                                        rawY < -0.60f && abs(rawX) < 0.72f
                                    }
                                    if (shouldSprint != isAutoSprinting) {
                                        isAutoSprinting = shouldSprint
                                        currentOnSprintChange(shouldSprint)
                                    }
                                    val upProgress = ((-rawUnclampedY - 0.80f) / (triggerY - 0.80f).coerceAtLeast(0.25f))
                                        .coerceIn(0f, 1f)
                                    reportVisualIfChanged(true, isAutoSprinting, upProgress)
                                } else {
                                    if (isAutoSprinting) {
                                        isAutoSprinting = false
                                        currentOnSprintChange(false)
                                    }
                                    reportVisualIfChanged(true, false, 0f)
                                }
                            }

                            try {
                                updateFromPos(down.position, forceImmediate = true)

                                do {
                                    val event = awaitPointerEvent()
                                    lastActiveCount = event.changes.count { it.pressed }
                                    val activeChange = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                    if (activeChange != null && activeChange.pressed) {
                                        activeChange.consume()
                                        updateFromPos(activeChange.position, forceImmediate = false)
                                    }
                                } while (event.changes.any { it.pressed })
                                endedNormally = true
                            } finally {
                                padTouchLogEnd(nodeId, endedNormally, down.id.value, lastActiveCount)
                                isTouching = false
                                stickX = 0f
                                stickY = 0f
                                lastSentX = 0f
                                lastSentY = 0f
                                currentOnMove(0f, 0f)
                                if (isAutoSprinting) {
                                    isAutoSprinting = false
                                    currentOnSprintChange(false)
                                }
                                currentOnTouchVisualChange(false, false, 0f)
                            }
                        }
                    }
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        // Tối giản: 4 vạch định hướng mảnh quanh rìa + đường hướng chỉ hiện khi đang đẩy cần
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val rimR = (size.minDimension / 2f) - 2.dp.toPx()
            val tickLen = 4.5.dp.toPx()
            val tickColor = if (isTouching) {
                (if (isAutoSprinting) HudCyan else HudAccent).copy(alpha = 0.55f)
            } else {
                Color.White.copy(alpha = padIdleBorderAlpha(opacity) * 0.75f)
            }
            val tickW = 1.dp.toPx()
            drawLine(tickColor, Offset(c.x, c.y - rimR), Offset(c.x, c.y - rimR + tickLen), strokeWidth = tickW, cap = StrokeCap.Round)
            drawLine(tickColor, Offset(c.x, c.y + rimR - tickLen), Offset(c.x, c.y + rimR), strokeWidth = tickW, cap = StrokeCap.Round)
            drawLine(tickColor, Offset(c.x - rimR, c.y), Offset(c.x - rimR + tickLen, c.y), strokeWidth = tickW, cap = StrokeCap.Round)
            drawLine(tickColor, Offset(c.x + rimR - tickLen, c.y), Offset(c.x + rimR, c.y), strokeWidth = tickW, cap = StrokeCap.Round)

            if (isEditMode) {
                drawCircle(
                    color = HudCyan.copy(alpha = 0.28f),
                    radius = maxRadiusPx * currentInnerDeadzone.coerceIn(0.0f, 0.35f),
                    center = c,
                    style = Stroke(width = 1.dp.toPx())
                )
            }
            if (isTouching && (abs(stickX) > 2f || abs(stickY) > 2f)) {
                drawLine(
                    color = (if (isAutoSprinting) HudCyan else HudAccent).copy(alpha = 0.75f),
                    start = c,
                    end = Offset(c.x + stickX, c.y + stickY),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        // Tâm cần tối giản phẳng (dùng graphicsLayer để dịch chuyển thuần GPU, không chạy lại layout mỗi frame)
        Box(
            modifier = Modifier
                .graphicsLayer {
                    translationX = stickX
                    translationY = stickY
                }
                .size(knobSizeDp)
                .clip(CircleShape)
                .background(
                    when {
                        isAutoSprinting -> Color(0xFF10313A).copy(alpha = 0.82f)
                        isTouching -> HudSelBg.copy(alpha = 0.84f)
                        else -> HudSurface2.copy(alpha = knobBgAlpha)
                    }
                )
                .border(
                    width = if (isTouching) 1.5.dp else 1.dp,
                    color = when {
                        isAutoSprinting -> HudCyan
                        isTouching -> HudAccent
                        else -> Color.White.copy(alpha = knobBorderAlpha)
                    },
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = when {
                    isAutoSprinting -> HudCyan
                    isTouching -> HudAccent
                    else -> PadBtnText.copy(alpha = padIdleTextAlpha(opacity))
                },
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = (12f * scale).sp
            )
        }
    }
}

@Composable
internal fun FloatingL3SprintZoneOverlay(
    stickRect: Rect,
    rootWidthPx: Int,
    rootHeightPx: Int,
    scale: Float,
    opacity: Float,
    sprintTriggerDistance: Float,
    isEditMode: Boolean,
    isStickSelected: Boolean,
    isPositionLocked: Boolean,
    sprintState: LeftStickSprintVisualState,
    barContentDescription: String,
    onSelectStick: () -> Unit,
    onDistanceChange: (Float) -> Unit,
    onDistanceDragFinished: () -> Unit
) {
    val isStickTouching = sprintState.isTouching
    val isAutoSprinting = sprintState.isAutoSprinting
    val upProgress = sprintState.upProgress
    val showInPlay = !isEditMode && (isStickTouching || isAutoSprinting)
    if (!isEditMode && !showInPlay) return

    val density = LocalDensity.current
    val maxRadiusPx = remember(stickRect.height) {
        (stickRect.height * (44f / 122f)).coerceAtLeast(24f)
    }
    val barVisualWidthDp = (74.dp * scale).coerceIn(58.dp, 108.dp)
    val barVisualHeightDp = (24.dp * scale).coerceIn(20.dp, 30.dp)
    val touchBoxWidthDp = barVisualWidthDp.coerceAtLeast(80.dp)
    val touchBoxHeightDp = 48.dp

    val barVisualHeightPx = with(density) { barVisualHeightDp.toPx() }
    val touchBoxWidthPx = with(density) { touchBoxWidthDp.toPx() }
    val touchBoxHeightPx = with(density) { touchBoxHeightDp.toPx() }
    val topSafeMarginPx = with(density) { 10.dp.toPx() }
    val minGapAboveStickPx = with(density) { 4.dp.toPx() }

    val stickCenterX = stickRect.center.x
    val stickCenterY = stickRect.center.y
    val maxBarCenterY = (stickRect.top - barVisualHeightPx / 2f - minGapAboveStickPx).coerceAtLeast(topSafeMarginPx)
    val minBarCenterY = (topSafeMarginPx + barVisualHeightPx / 2f).coerceAtMost(maxBarCenterY)
    val desiredBarCenterY = stickCenterY - maxRadiusPx * sprintTriggerDistance
    val barCenterY = desiredBarCenterY.coerceIn(minBarCenterY, maxBarCenterY)

    val maxAllowedDist = ((stickCenterY - minBarCenterY) / maxRadiusPx)
        .coerceIn(MIN_SPRINT_TRIGGER_DISTANCE, MAX_SPRINT_TRIGGER_DISTANCE)

    val guideTopY = barCenterY + barVisualHeightPx / 2f
    val guideBottomY = stickRect.top
    val guideHeightPx = (guideBottomY - guideTopY).coerceAtLeast(0f)

    val currentDist by rememberUpdatedState(sprintTriggerDistance)
    val currentMaxAllowedDist by rememberUpdatedState(maxAllowedDist)
    val currentOnDistanceChange by rememberUpdatedState(onDistanceChange)
    val currentOnDragFinished by rememberUpdatedState(onDistanceDragFinished)
    val currentOnSelectStick by rememberUpdatedState(onSelectStick)

    // Đường dẫn dọc nối từ đỉnh cần L lên thanh L3 (tonal flat, không blur/glow)
    if (guideHeightPx > 2f && (isStickSelected || showInPlay)) {
        val lineColor = when {
            isAutoSprinting -> HudCyan.copy(alpha = 0.85f)
            isEditMode && isStickSelected -> HudCyan.copy(alpha = 0.65f)
            else -> HudAccent.copy(alpha = (0.28f + upProgress * 0.48f).coerceIn(0.25f, 0.78f))
        }
        val guideWidthDp = 4.dp
        val guideWidthPx = with(density) { guideWidthDp.toPx() }
        Canvas(
            modifier = Modifier
                .offset {
                    IntOffset(
                        (stickCenterX - guideWidthPx / 2f).roundToInt(),
                        guideTopY.roundToInt()
                    )
                }
                .width(guideWidthDp)
                .height(with(density) { guideHeightPx.toDp() })
        ) {
            val cx = size.width / 2f
            if (isAutoSprinting) {
                drawLine(
                    color = lineColor,
                    start = Offset(cx, 0f),
                    end = Offset(cx, size.height),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            } else {
                drawLine(
                    color = lineColor,
                    start = Offset(cx, 0f),
                    end = Offset(cx, size.height),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()), 0f)
                )
            }
        }
    }

    val boxLeftPx = (stickCenterX - touchBoxWidthPx / 2f)
        .coerceIn(4f, (rootWidthPx - touchBoxWidthPx - 4f).coerceAtLeast(4f))
    val boxTopPx = (barCenterY - touchBoxHeightPx / 2f)
        .coerceIn(0f, (rootHeightPx - touchBoxHeightPx).coerceAtLeast(0f))

    val pillBg = when {
        isAutoSprinting -> Color(0xFF10313A).copy(alpha = opacity.coerceAtLeast(0.88f))
        isEditMode && isStickSelected -> HudSelBg.copy(alpha = 0.94f)
        isEditMode -> HudSurface.copy(alpha = 0.62f)
        else -> HudSurface.copy(alpha = (opacity * 0.78f).coerceIn(0.32f, 0.86f))
    }
    val pillBorder = when {
        isAutoSprinting -> HudCyan
        isEditMode && isStickSelected -> HudCyan
        isEditMode -> HudAccent.copy(alpha = 0.55f)
        upProgress > 0.55f -> HudCyan.copy(alpha = 0.80f)
        else -> Color.White.copy(alpha = (opacity * 0.45f).coerceIn(0.18f, 0.60f))
    }
    val pillTextColor = when {
        isAutoSprinting -> HudCyan
        isEditMode && isStickSelected -> HudCyan
        isEditMode -> PadBtnText.copy(alpha = 0.72f)
        upProgress > 0.55f -> HudCyan
        else -> PadBtnText.copy(alpha = opacity.coerceIn(0.45f, 0.92f))
    }
    val barLabel = when {
        isAutoSprinting -> "» L3"
        isEditMode && isStickSelected && !isPositionLocked -> "↕ L3"
        isEditMode -> "▲ L3"
        else -> "▲ L3"
    }

    val interactionModifier = if (!isEditMode) {
        Modifier
    } else {
        Modifier
            .pointerInput(isStickSelected) {
                detectTapGestures(onTap = { currentOnSelectStick() })
            }
            .then(
                if (isPositionLocked) {
                    Modifier
                } else {
                    Modifier.pointerInput(maxRadiusPx, isPositionLocked) {
                        detectVerticalDragGestures(
                            onDragStart = { currentOnSelectStick() },
                            onDragEnd = { currentOnDragFinished() },
                            onDragCancel = { currentOnDragFinished() },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                currentOnSelectStick()
                                val nextDist = (currentDist - dragAmount / maxRadiusPx)
                                    .coerceIn(MIN_SPRINT_TRIGGER_DISTANCE, currentMaxAllowedDist)
                                currentOnDistanceChange(nextDist)
                            }
                        )
                    }
                }
            )
    }

    Box(
        modifier = Modifier
            .offset { IntOffset(boxLeftPx.roundToInt(), boxTopPx.roundToInt()) }
            .size(width = touchBoxWidthDp, height = touchBoxHeightDp)
            .then(interactionModifier)
            .semantics { contentDescription = barContentDescription }
            .testTag("virtual_gamepad_l3_sprint_bar"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = barVisualWidthDp, height = barVisualHeightDp)
                .clip(RoundedCornerShape(999.dp))
                .background(pillBg)
                .border(
                    width = if (isAutoSprinting || (isEditMode && isStickSelected)) 1.6.dp else 1.dp,
                    color = pillBorder,
                    shape = RoundedCornerShape(999.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = barLabel,
                color = pillTextColor,
                fontSize = (10f * scale).coerceIn(9f, 13f).sp,
                fontWeight = FontWeight.Black,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun VirtualDpadCross(
    opacity: Float,
    scale: Float,
    isEditMode: Boolean,
    nodeId: String = "dpad",
    onButton: (Int, Boolean) -> Unit
) {
    // 8-Way Continuous Slide D-Pad: Up=12, Down=13, Left=14, Right=15
    val dpadSize: Dp = (104.dp * scale)
    val btnSize: Dp = (34.dp * scale)
    var upPressed by remember { mutableStateOf(false) }
    var downPressed by remember { mutableStateOf(false) }
    var leftPressed by remember { mutableStateOf(false) }
    var rightPressed by remember { mutableStateOf(false) }
    val currentOnButton by rememberUpdatedState(onButton)

    fun updateDirections(newUp: Boolean, newDown: Boolean, newLeft: Boolean, newRight: Boolean) {
        if (newUp != upPressed) {
            upPressed = newUp
            currentOnButton(12, newUp)
        }
        if (newDown != downPressed) {
            downPressed = newDown
            currentOnButton(13, newDown)
        }
        if (newLeft != leftPressed) {
            leftPressed = newLeft
            currentOnButton(14, newLeft)
        }
        if (newRight != rightPressed) {
            rightPressed = newRight
            currentOnButton(15, newRight)
        }
    }

    LaunchedEffect(isEditMode) {
        if (isEditMode) {
            updateDirections(false, false, false, false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            updateDirections(false, false, false, false)
        }
    }

    val boundsHolder = remember { PadNodeBoundsHolder() }
    val currentScaleForLog by rememberUpdatedState(scale)

    // Bỏ khung vuông đặc nặng nề để 4 góc quanh chữ thập trong suốt hoàn toàn, đỡ che hình game
    Box(
        modifier = Modifier
            .size(dpadSize)
            .capturePadBoundsForLog(boundsHolder)
            .then(
                if (isEditMode) {
                    Modifier
                } else {
                    Modifier.pointerInput(scale) {
                        padTouchLogRestart(nodeId, "s=${(scale * 100f).roundToInt()}")
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = true)
                            var lastActiveCount = currentEvent.changes.count { it.pressed }
                            padTouchLogDown(
                                nodeId = nodeId,
                                pointerId = down.id.value,
                                activeCount = lastActiveCount,
                                wasConsumed = down.isConsumed,
                                posX = down.position.x.roundToInt(),
                                posY = down.position.y.roundToInt(),
                                bounds = boundsHolder,
                                scale = currentScaleForLog
                            )
                            down.consume()
                            var endedNormally = false
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val minDeadRadius = size.width * 0.12f

                            fun evaluatePosition(pos: Offset) {
                                val dx = pos.x - cx
                                val dy = pos.y - cy
                                val dist = sqrt(dx * dx + dy * dy)
                                if (dist < minDeadRadius) {
                                    updateDirections(false, false, false, false)
                                    return
                                }
                                val deg = atan2(dy, dx) * (180f / PI.toFloat())
                                val u = deg in -157.5f..-22.5f
                                val d = deg in 22.5f..157.5f
                                val r = deg in -67.5f..67.5f
                                val l = deg <= -112.5f || deg >= 112.5f
                                updateDirections(u, d, l, r)
                            }

                            try {
                                evaluatePosition(down.position)
                                do {
                                    val event = awaitPointerEvent()
                                    lastActiveCount = event.changes.count { it.pressed }
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                    if (change != null && change.pressed) {
                                        change.consume()
                                        evaluatePosition(change.position)
                                    }
                                } while (event.changes.any { it.pressed })
                                endedNormally = true
                            } finally {
                                padTouchLogEnd(nodeId, endedNormally, down.id.value, lastActiveCount)
                                updateDirections(false, false, false, false)
                            }
                        }
                    }
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        DpadVisualKey(Modifier.align(Alignment.TopCenter), "▲", btnSize, upPressed, opacity)
        DpadVisualKey(Modifier.align(Alignment.BottomCenter), "▼", btnSize, downPressed, opacity)
        DpadVisualKey(Modifier.align(Alignment.CenterStart), "◀", btnSize, leftPressed, opacity)
        DpadVisualKey(Modifier.align(Alignment.CenterEnd), "▶", btnSize, rightPressed, opacity)

        Box(
            modifier = Modifier
                .size((10.dp * scale))
                .clip(CircleShape)
                .background(
                    if (upPressed || downPressed || leftPressed || rightPressed) {
                        HudAccent
                    } else {
                        Color.White.copy(alpha = padIdleBorderAlpha(opacity))
                    }
                )
        )
    }
}

/**
 * Shared state + gesture controller supporting:
 * - NORMAL ("Bấm thả"): active while finger is touching
 * - TOGGLE_HOLD ("Chạm khóa"): single tap latches on/off
 * - TURBO ("Nhấp nhanh"): rapid pulse at [turboHz] while finger is touching
 */
@Composable
private fun rememberPressModeController(
    pressMode: GamepadButtonPressMode,
    turboHz: Int,
    isEditMode: Boolean,
    onOutputState: (Boolean) -> Unit
): Pair<Boolean, () -> Unit> {
    var fingerDown by remember { mutableStateOf(false) }
    var latched by remember { mutableStateOf(false) }
    var emittedState by remember { mutableStateOf(false) }
    val currentOnOutput by rememberUpdatedState(onOutputState)

    fun emit(next: Boolean) {
        if (emittedState != next) {
            emittedState = next
            currentOnOutput(next)
        }
    }

    LaunchedEffect(isEditMode, pressMode) {
        if (isEditMode) {
            fingerDown = false
            latched = false
            emit(false)
        } else if (pressMode != GamepadButtonPressMode.TOGGLE_HOLD && latched) {
            latched = false
            if (!fingerDown) emit(false)
        }
    }

    LaunchedEffect(fingerDown, pressMode, turboHz, isEditMode) {
        if (isEditMode) return@LaunchedEffect
        if (pressMode == GamepadButtonPressMode.TURBO && fingerDown) {
            val halfPeriodMs = (500L / turboHz.coerceIn(5, 20)).coerceAtLeast(22L)
            while (fingerDown) {
                emit(true)
                delay(halfPeriodMs)
                emit(false)
                delay(halfPeriodMs)
            }
            emit(false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (emittedState) {
                currentOnOutput(false)
            }
        }
    }

    val isVisualActive = when (pressMode) {
        GamepadButtonPressMode.NORMAL -> fingerDown
        GamepadButtonPressMode.TOGGLE_HOLD -> latched
        GamepadButtonPressMode.TURBO -> fingerDown || emittedState
    }

    val onPointerEvent: (Boolean) -> Unit = { down ->
        if (!isEditMode) {
            when (pressMode) {
                GamepadButtonPressMode.NORMAL -> {
                    fingerDown = down
                    emit(down)
                }
                GamepadButtonPressMode.TOGGLE_HOLD -> {
                    if (down && !fingerDown) {
                        fingerDown = true
                        latched = !latched
                        emit(latched)
                    } else if (!down) {
                        fingerDown = false
                    }
                }
                GamepadButtonPressMode.TURBO -> {
                    fingerDown = down
                    if (!down) emit(false)
                }
            }
        }
    }

    return isVisualActive to {
        // Not used directly, we expose gesture modifier below
        onPointerEvent(false)
    }
}

@Composable
internal fun StandaloneDpadButton(
    symbol: String,
    buttonIndex: Int,
    scale: Float,
    opacity: Float,
    widthScale: Float = 1.0f,
    heightScale: Float = 1.0f,
    pressMode: GamepadButtonPressMode = GamepadButtonPressMode.NORMAL,
    turboHz: Int = 10,
    isEditMode: Boolean,
    nodeId: String = "dpad_$buttonIndex",
    onButton: (Boolean) -> Unit
) {
    GamepadConfigurableButtonBox(
        widthDp = cappedControlDimDp(38.dp, scale, widthScale),
        heightDp = cappedControlDimDp(38.dp, scale, heightScale),
        shape = RoundedCornerShape(10.dp),
        opacity = opacity,
        accentColor = HudAccent,
        pressMode = pressMode,
        turboHz = turboHz,
        isEditMode = isEditMode,
        nodeId = nodeId,
        onStateChange = onButton
    ) { isActive, isLatched ->
        Text(
            text = if (isLatched) "$symbol•" else symbol,
            color = if (isActive) HudAccent else PadBtnText.copy(alpha = opacity.coerceIn(0.25f, 1.0f)),
            fontSize = (13f * scale * minOf(widthScale, heightScale).coerceIn(0.76f, 1.25f)).sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
internal fun DpadVisualKey(
    modifier: Modifier,
    symbol: String,
    sizeDp: Dp,
    isPressed: Boolean,
    opacity: Float
) {
    val bgAlpha = padIdleFillAlpha(opacity)
    val borderAlpha = padIdleBorderAlpha(opacity)

    Box(
        modifier = modifier
            .size(sizeDp)
            .padding(1.5.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (isPressed) {
                    HudSelBg.copy(alpha = 0.80f)
                } else {
                    HudBg.copy(alpha = bgAlpha)
                }
            )
            .border(
                width = if (isPressed) 1.4.dp else 1.dp,
                color = if (isPressed) HudAccent else Color.White.copy(alpha = borderAlpha),
                shape = RoundedCornerShape(8.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            color = if (isPressed) HudAccent else PadBtnText.copy(alpha = padIdleTextAlpha(opacity)),
            fontFamily = SpaceGroteskFontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
internal fun GamepadTriggerButton(
    label: String,
    buttonIndex: Int,
    scale: Float,
    opacity: Float,
    widthScale: Float = 1.0f,
    heightScale: Float = 1.0f,
    analogDragMode: Boolean,
    pressMode: GamepadButtonPressMode = GamepadButtonPressMode.NORMAL,
    turboHz: Int = 10,
    isEditMode: Boolean,
    nodeId: String = label,
    onStateChange: (Boolean, Float) -> Unit
) {
    var fingerDown by remember { mutableStateOf(false) }
    var latched by remember { mutableStateOf(false) }
    var analogLevel by remember { mutableFloatStateOf(0f) }
    var emittedPressed by remember { mutableStateOf(false) }
    val currentOnStateChange by rememberUpdatedState(onStateChange)

    fun emit(pressed: Boolean, level: Float) {
        emittedPressed = pressed
        currentOnStateChange(pressed, if (pressed) level.coerceIn(0.1f, 1f) else 0f)
    }

    LaunchedEffect(isEditMode, pressMode) {
        if (isEditMode) {
            if (fingerDown || latched || emittedPressed) {
                fingerDown = false
                latched = false
                analogLevel = 0f
                emit(false, 0f)
            }
        } else if (pressMode != GamepadButtonPressMode.TOGGLE_HOLD && latched) {
            latched = false
            analogLevel = 0f
            emit(false, 0f)
        }
    }

    LaunchedEffect(fingerDown, pressMode, turboHz, isEditMode) {
        if (isEditMode) return@LaunchedEffect
        if (pressMode == GamepadButtonPressMode.TURBO && fingerDown) {
            val halfPeriodMs = (500L / turboHz.coerceIn(5, 20)).coerceAtLeast(22L)
            try {
                while (fingerDown) {
                    val lvl = if (analogDragMode && analogLevel > 0f) analogLevel else 1f
                    emit(true, lvl)
                    delay(halfPeriodMs)
                    emit(false, 0f)
                    delay(halfPeriodMs)
                }
            } finally {
                emit(false, 0f)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (emittedPressed) {
                currentOnStateChange(false, 0f)
            }
        }
    }

    val isPressedVisual = when (pressMode) {
        GamepadButtonPressMode.NORMAL -> fingerDown
        GamepadButtonPressMode.TOGGLE_HOLD -> latched
        GamepadButtonPressMode.TURBO -> fingerDown || emittedPressed
    }

    val bgAlpha = padIdleFillAlpha(opacity)
    val borderAlpha = padIdleBorderAlpha(opacity)

    val boundsHolder = remember { PadNodeBoundsHolder() }
    val currentScaleForLog by rememberUpdatedState(scale)

    Box(
        modifier = Modifier
            .size(
                width = cappedControlDimDp(68.dp, scale, widthScale),
                height = cappedControlDimDp(44.dp, scale, heightScale)
            )
            .capturePadBoundsForLog(boundsHolder)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isPressedVisual) {
                    HudSelBg.copy(alpha = 0.80f)
                } else {
                    HudBg.copy(alpha = bgAlpha)
                }
            )
            .border(
                width = if (isPressedVisual) 1.5.dp else 1.dp,
                color = when {
                    latched -> HudCyan
                    isPressedVisual -> HudAccent
                    else -> Color.White.copy(alpha = borderAlpha)
                },
                shape = RoundedCornerShape(14.dp)
            )
            .then(
                if (isEditMode) {
                    Modifier
                } else {
                    Modifier.pointerInput(buttonIndex, analogDragMode, pressMode, turboHz) {
                        padTouchLogRestart(nodeId, "idx=$buttonIndex,drag=$analogDragMode,m=$pressMode")
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = true)
                            var lastActiveCount = currentEvent.changes.count { it.pressed }
                            padTouchLogDown(
                                nodeId = nodeId,
                                pointerId = down.id.value,
                                activeCount = lastActiveCount,
                                wasConsumed = down.isConsumed,
                                posX = down.position.x.roundToInt(),
                                posY = down.position.y.roundToInt(),
                                bounds = boundsHolder,
                                scale = currentScaleForLog
                            )
                            down.consume()
                            var endedNormally = false
                            fingerDown = true
                            val initLevel = if (analogDragMode) 0.35f else 1f
                            analogLevel = initLevel

                            try {
                                when (pressMode) {
                                    GamepadButtonPressMode.NORMAL -> emit(true, initLevel)
                                    GamepadButtonPressMode.TOGGLE_HOLD -> {
                                        latched = !latched
                                        if (latched) {
                                            analogLevel = 1f
                                            emit(true, 1f)
                                        } else {
                                            analogLevel = 0f
                                            emit(false, 0f)
                                        }
                                    }
                                    GamepadButtonPressMode.TURBO -> {}
                                }

                                do {
                                    val event = awaitPointerEvent()
                                    lastActiveCount = event.changes.count { it.pressed }
                                    val ch = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                    if (ch != null && ch.pressed && analogDragMode) {
                                        ch.consume()
                                        val dy = (ch.position.y - down.position.y).coerceIn(0f, 80f)
                                        val computed = (0.35f + (dy / 80f) * 0.65f).coerceIn(0.2f, 1f)
                                        analogLevel = computed
                                        if (pressMode == GamepadButtonPressMode.NORMAL || (pressMode == GamepadButtonPressMode.TOGGLE_HOLD && latched)) {
                                            emit(true, computed)
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                                endedNormally = true
                            } finally {
                                padTouchLogEnd(nodeId, endedNormally, down.id.value, lastActiveCount)
                                fingerDown = false
                                if (pressMode != GamepadButtonPressMode.TOGGLE_HOLD) {
                                    analogLevel = 0f
                                    emit(false, 0f)
                                }
                            }
                        }
                    }
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (analogDragMode && isPressedVisual) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .fillMaxWidth(analogLevel.coerceIn(0f, 1f))
                    .background(HudAccent.copy(alpha = 0.22f))
            )
        }
        val displayText = when {
            analogDragMode && isPressedVisual -> "$label ${(analogLevel * 100).roundToInt()}%"
            latched -> "$label •"
            else -> label
        }
        Text(
            text = displayText,
            color = when {
                latched -> HudCyan
                isPressedVisual -> HudAccent
                else -> PadBtnText.copy(alpha = padIdleTextAlpha(opacity))
            },
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (11.5f * scale * minOf(widthScale, heightScale).coerceIn(0.76f, 1.25f)).sp,
            maxLines = 1
        )
    }
}

private enum class ShoulderSwipeDir {
    NONE, UP, DOWN, LEFT, RIGHT
}

private fun shortDirectionBadge(buttonIndex: Int): String? {
    if (buttonIndex !in 0..16) return null
    return XBOX_TARGET_BUTTON_CHOICES.firstOrNull { it.index == buttonIndex }?.badge
}

@Composable
internal fun GamepadShoulderButton(
    label: String,
    buttonIndex: Int,
    scale: Float,
    opacity: Float,
    widthScale: Float = 1.0f,
    heightScale: Float = 1.0f,
    pressMode: GamepadButtonPressMode = GamepadButtonPressMode.NORMAL,
    turboHz: Int = 10,
    directionalSwipe: Boolean = false,
    swipeIncludeShoulder: Boolean = true,
    swipeUpBtn: Int = -1,
    swipeDownBtn: Int = -1,
    swipeLeftBtn: Int = -1,
    swipeRightBtn: Int = -1,
    isEditMode: Boolean,
    nodeId: String = label,
    onStateChange: (Boolean) -> Unit,
    onDirectionButtonChange: (Int, Boolean) -> Unit = { _, _ -> }
) {
    if (!directionalSwipe) {
        GamepadConfigurableButtonBox(
            widthDp = cappedControlDimDp(60.dp, scale, widthScale),
            heightDp = cappedControlDimDp(40.dp, scale, heightScale),
            shape = RoundedCornerShape(11.dp),
            opacity = opacity,
            accentColor = HudAccent,
            pressMode = pressMode,
            turboHz = turboHz,
            isEditMode = isEditMode,
            nodeId = nodeId,
            onStateChange = onStateChange
        ) { isActive, isLatched ->
            Text(
                text = if (isLatched) "$label •" else label,
                color = when {
                    isLatched -> HudCyan
                    isActive -> HudAccent
                    else -> PadBtnText.copy(alpha = padIdleTextAlpha(opacity))
                },
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = (11.5f * scale * minOf(widthScale, heightScale).coerceIn(0.76f, 1.25f)).sp,
                maxLines = 1
            )
        }
        return
    }

    var fingerDown by remember { mutableStateOf(false) }
    var latched by remember { mutableStateOf(false) }
    var emittedShoulder by remember { mutableStateOf(false) }
    var activeDir by remember { mutableStateOf(ShoulderSwipeDir.NONE) }
    var emittedDirBtn by remember { mutableStateOf(-1) }
    var tapPulseSeq by remember { mutableStateOf(0) }

    val currentOnStateChange by rememberUpdatedState(onStateChange)
    val currentOnDirectionButtonChange by rememberUpdatedState(onDirectionButtonChange)

    fun emitShoulder(next: Boolean) {
        if (emittedShoulder != next) {
            emittedShoulder = next
            currentOnStateChange(next)
        }
    }

    fun emitDirection(nextDir: ShoulderSwipeDir) {
        activeDir = nextDir
        val rawBtn = when (nextDir) {
            ShoulderSwipeDir.UP -> swipeUpBtn
            ShoulderSwipeDir.DOWN -> swipeDownBtn
            ShoulderSwipeDir.LEFT -> swipeLeftBtn
            ShoulderSwipeDir.RIGHT -> swipeRightBtn
            ShoulderSwipeDir.NONE -> -1
        }
        val validBtn = if (rawBtn in 0..16) rawBtn else -1
        if (emittedDirBtn != validBtn) {
            if (emittedDirBtn in 0..16) {
                currentOnDirectionButtonChange(emittedDirBtn, false)
            }
            emittedDirBtn = validBtn
            if (validBtn in 0..16) {
                currentOnDirectionButtonChange(validBtn, true)
            }
        }
    }

    LaunchedEffect(isEditMode, pressMode, directionalSwipe) {
        if (isEditMode) {
            fingerDown = false
            latched = false
            emitDirection(ShoulderSwipeDir.NONE)
            emitShoulder(false)
        } else if (pressMode != GamepadButtonPressMode.TOGGLE_HOLD && latched) {
            latched = false
            if (!fingerDown) emitShoulder(false)
        }
    }

    LaunchedEffect(fingerDown, pressMode, turboHz, swipeIncludeShoulder, isEditMode) {
        if (isEditMode) return@LaunchedEffect
        if (pressMode == GamepadButtonPressMode.TURBO && swipeIncludeShoulder && fingerDown) {
            val halfPeriodMs = (500L / turboHz.coerceIn(5, 20)).coerceAtLeast(22L)
            try {
                while (fingerDown && swipeIncludeShoulder) {
                    emitShoulder(true)
                    delay(halfPeriodMs)
                    emitShoulder(false)
                    delay(halfPeriodMs)
                }
            } finally {
                emitShoulder(false)
            }
        }
    }

    LaunchedEffect(tapPulseSeq, isEditMode) {
        if (isEditMode || tapPulseSeq <= 0) return@LaunchedEffect
        try {
            emitShoulder(true)
            delay(65L)
        } finally {
            if (!fingerDown || !swipeIncludeShoulder) {
                emitShoulder(false)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (emittedDirBtn in 0..16) {
                currentOnDirectionButtonChange(emittedDirBtn, false)
            }
            if (emittedShoulder) {
                currentOnStateChange(false)
            }
        }
    }

    val isShoulderVisualActive = when (pressMode) {
        GamepadButtonPressMode.NORMAL -> (swipeIncludeShoulder && fingerDown) || emittedShoulder
        GamepadButtonPressMode.TOGGLE_HOLD -> latched
        GamepadButtonPressMode.TURBO -> (swipeIncludeShoulder && fingerDown) || emittedShoulder
    }
    val isAnyVisualActive = isShoulderVisualActive || activeDir != ShoulderSwipeDir.NONE

    val bgAlpha = padIdleFillAlpha(opacity)
    val borderAlpha = padIdleBorderAlpha(opacity)
    val shape = RoundedCornerShape(11.dp)

    val upBadge = shortDirectionBadge(swipeUpBtn)
    val downBadge = shortDirectionBadge(swipeDownBtn)
    val leftBadge = shortDirectionBadge(swipeLeftBtn)
    val rightBadge = shortDirectionBadge(swipeRightBtn)

    val boundsHolder = remember { PadNodeBoundsHolder() }
    val currentScaleForLog by rememberUpdatedState(scale)

    Box(
        modifier = Modifier
            .size(
                width = cappedControlDimDp(60.dp, scale, widthScale),
                height = cappedControlDimDp(40.dp, scale, heightScale)
            )
            .capturePadBoundsForLog(boundsHolder)
            .clip(shape)
            .background(
                if (isAnyVisualActive) {
                    HudSelBg.copy(alpha = 0.80f)
                } else {
                    HudBg.copy(alpha = bgAlpha)
                }
            )
            .border(
                width = if (isAnyVisualActive) 1.5.dp else 1.dp,
                color = when {
                    activeDir != ShoulderSwipeDir.NONE -> HudCyan
                    latched -> HudCyan
                    isAnyVisualActive -> HudAccent
                    else -> Color.White.copy(alpha = borderAlpha)
                },
                shape = shape
            )
            .then(
                if (isEditMode) {
                    Modifier
                } else {
                    Modifier.pointerInput(
                        pressMode,
                        turboHz,
                        swipeIncludeShoulder,
                        swipeUpBtn,
                        swipeDownBtn,
                        swipeLeftBtn,
                        swipeRightBtn,
                        scale
                    ) {
                        padTouchLogRestart(nodeId, "m=$pressMode,s=${(scale * 100f).roundToInt()}")
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = true)
                            var lastActiveCount = currentEvent.changes.count { it.pressed }
                            padTouchLogDown(
                                nodeId = nodeId,
                                pointerId = down.id.value,
                                activeCount = lastActiveCount,
                                wasConsumed = down.isConsumed,
                                posX = down.position.x.roundToInt(),
                                posY = down.position.y.roundToInt(),
                                bounds = boundsHolder,
                                scale = currentScaleForLog
                            )
                            down.consume()
                            val pointerId = down.id
                            val startPos = down.position
                            val enterThresholdPx = (14.dp * scale.coerceIn(0.85f, 1.25f)).toPx()
                            val exitThresholdPx = enterThresholdPx * 0.72f
                            var hasSwipedOut = false
                            var completedNormally = false

                            fingerDown = true
                            emitDirection(ShoulderSwipeDir.NONE)

                            try {
                                if (swipeIncludeShoulder) {
                                    when (pressMode) {
                                        GamepadButtonPressMode.NORMAL -> emitShoulder(true)
                                        GamepadButtonPressMode.TOGGLE_HOLD -> {
                                            latched = !latched
                                            emitShoulder(latched)
                                        }
                                        GamepadButtonPressMode.TURBO -> {}
                                    }
                                }

                                do {
                                    val event = awaitPointerEvent()
                                    lastActiveCount = event.changes.count { it.pressed }
                                    val ch = event.changes.firstOrNull { it.id == pointerId }
                                    if (ch != null && ch.pressed) {
                                        ch.consume()
                                        val dx = ch.position.x - startPos.x
                                        val dy = ch.position.y - startPos.y
                                        val dist = sqrt(dx * dx + dy * dy)
                                        val threshold = if (activeDir == ShoulderSwipeDir.NONE) {
                                            enterThresholdPx
                                        } else {
                                            exitThresholdPx
                                        }
                                        if (dist >= threshold) {
                                            hasSwipedOut = true
                                            val nextDir = if (abs(dx) >= abs(dy)) {
                                                if (dx > 0f) ShoulderSwipeDir.RIGHT else ShoulderSwipeDir.LEFT
                                            } else {
                                                if (dy > 0f) ShoulderSwipeDir.DOWN else ShoulderSwipeDir.UP
                                            }
                                            emitDirection(nextDir)
                                        } else {
                                            emitDirection(ShoulderSwipeDir.NONE)
                                        }
                                    }
                                } while (event.changes.any { it.id == pointerId && it.pressed })

                                completedNormally = true
                            } finally {
                                padTouchLogEnd(nodeId, completedNormally, down.id.value, lastActiveCount)
                                fingerDown = false
                                emitDirection(ShoulderSwipeDir.NONE)

                                if (swipeIncludeShoulder) {
                                    if (pressMode != GamepadButtonPressMode.TOGGLE_HOLD) {
                                        emitShoulder(false)
                                    }
                                } else if (completedNormally && !hasSwipedOut) {
                                    when (pressMode) {
                                        GamepadButtonPressMode.TOGGLE_HOLD -> {
                                            latched = !latched
                                            emitShoulder(latched)
                                        }
                                        GamepadButtonPressMode.NORMAL, GamepadButtonPressMode.TURBO -> {
                                            tapPulseSeq++
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (upBadge != null) {
            Text(
                text = upBadge,
                color = if (activeDir == ShoulderSwipeDir.UP) HudCyan else HudMuted.copy(alpha = (opacity * 0.78f).coerceIn(0.25f, 0.9f)),
                fontSize = (7.5f * scale).sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 1.dp)
            )
        }
        if (downBadge != null) {
            Text(
                text = downBadge,
                color = if (activeDir == ShoulderSwipeDir.DOWN) HudCyan else HudMuted.copy(alpha = (opacity * 0.78f).coerceIn(0.25f, 0.9f)),
                fontSize = (7.5f * scale).sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 1.dp)
            )
        }
        if (leftBadge != null) {
            Text(
                text = leftBadge,
                color = if (activeDir == ShoulderSwipeDir.LEFT) HudCyan else HudMuted.copy(alpha = (opacity * 0.78f).coerceIn(0.25f, 0.9f)),
                fontSize = (7.5f * scale).sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 3.dp)
            )
        }
        if (rightBadge != null) {
            Text(
                text = rightBadge,
                color = if (activeDir == ShoulderSwipeDir.RIGHT) HudCyan else HudMuted.copy(alpha = (opacity * 0.78f).coerceIn(0.25f, 0.9f)),
                fontSize = (7.5f * scale).sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 3.dp)
            )
        }

        val activeDirBadge = when (activeDir) {
            ShoulderSwipeDir.UP -> upBadge
            ShoulderSwipeDir.DOWN -> downBadge
            ShoulderSwipeDir.LEFT -> leftBadge
            ShoulderSwipeDir.RIGHT -> rightBadge
            ShoulderSwipeDir.NONE -> null
        }
        val centerText = when {
            activeDirBadge != null && swipeIncludeShoulder -> "$label+$activeDirBadge"
            activeDirBadge != null -> activeDirBadge
            latched -> "$label •"
            else -> label
        }
        Text(
            text = centerText,
            color = when {
                activeDir != ShoulderSwipeDir.NONE -> HudCyan
                latched -> HudCyan
                isShoulderVisualActive -> HudAccent
                else -> PadBtnText.copy(alpha = opacity.coerceIn(0.25f, 1.0f))
            },
            fontWeight = FontWeight.Bold,
            fontSize = (11.5f * scale * minOf(widthScale, heightScale).coerceIn(0.76f, 1.25f)).sp
        )
    }
}

@Composable
internal fun GamepadThumbClickMiniButton(
    label: String,
    buttonIndex: Int,
    scale: Float,
    opacity: Float,
    widthScale: Float = 1.0f,
    heightScale: Float = 1.0f,
    pressMode: GamepadButtonPressMode = GamepadButtonPressMode.NORMAL,
    turboHz: Int = 10,
    isEditMode: Boolean,
    nodeId: String = label,
    onStateChange: (Boolean) -> Unit
) {
    GamepadConfigurableButtonBox(
        widthDp = cappedControlDimDp(48.dp, scale, widthScale),
        heightDp = cappedControlDimDp(38.dp, scale, heightScale),
        shape = RoundedCornerShape(999.dp),
        opacity = opacity,
        accentColor = HudAccent,
        pressMode = pressMode,
        turboHz = turboHz,
        isEditMode = isEditMode,
        nodeId = nodeId,
        onStateChange = onStateChange
    ) { isActive, isLatched ->
        Text(
            text = if (isLatched) "$label•" else label,
            color = when {
                isLatched -> HudCyan
                isActive -> HudAccent
                else -> PadBtnText.copy(alpha = padIdleTextAlpha(opacity))
            },
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (10f * scale * minOf(widthScale, heightScale).coerceIn(0.76f, 1.25f)).sp,
            maxLines = 1
        )
    }
}

@Composable
internal fun GamepadSmallButton(
    label: String,
    index: Int,
    scale: Float,
    opacity: Float,
    widthScale: Float = 1.0f,
    heightScale: Float = 1.0f,
    pressMode: GamepadButtonPressMode = GamepadButtonPressMode.NORMAL,
    turboHz: Int = 10,
    isEditMode: Boolean,
    nodeId: String = "btn_$index",
    onButton: (Boolean) -> Unit
) {
    val hasCustomDim = abs(widthScale - 1.0f) >= 0.02f || abs(heightScale - 1.0f) >= 0.02f
    GamepadConfigurableButtonBox(
        widthDp = if (hasCustomDim) cappedControlDimDp(60.dp, scale, widthScale) else null,
        heightDp = if (hasCustomDim) cappedControlDimDp(28.dp, scale, heightScale) else null,
        shape = RoundedCornerShape(999.dp),
        opacity = opacity,
        accentColor = HudAccent,
        pressMode = pressMode,
        turboHz = turboHz,
        isEditMode = isEditMode,
        nodeId = nodeId,
        innerPaddingH = if (hasCustomDim) 4.dp else (8.dp * scale),
        innerPaddingV = if (hasCustomDim) 2.dp else (5.dp * scale),
        onStateChange = onButton
    ) { isActive, isLatched ->
        Text(
            text = if (isLatched) "$label •" else label,
            color = when {
                isLatched -> HudCyan
                isActive -> HudAccent
                else -> PadBtnText.copy(alpha = padIdleTextAlpha(opacity))
            },
            fontFamily = SpaceGroteskFontFamily,
            fontSize = (10.5f * scale).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
internal fun GamepadXboxNexusButton(
    scale: Float,
    opacity: Float,
    widthScale: Float = 1.0f,
    heightScale: Float = 1.0f,
    pressMode: GamepadButtonPressMode = GamepadButtonPressMode.NORMAL,
    turboHz: Int = 10,
    isEditMode: Boolean,
    nodeId: String = "btn_xbox",
    onButton: (Boolean) -> Unit
) {
    // Biểu tượng Guide hình học riêng của Ravno (hình thoi xoay + chấm tâm tối giản, không dùng logo Xbox hay 4 ô vuông)
    GamepadConfigurableButtonBox(
        widthDp = cappedControlDimDp(32.dp, scale, widthScale),
        heightDp = cappedControlDimDp(32.dp, scale, heightScale),
        shape = RoundedCornerShape(percent = 50),
        opacity = opacity,
        accentColor = HudAccent,
        idleBorderOverride = HudAccent.copy(alpha = (opacity * 0.55f).coerceIn(0.26f, 0.85f)),
        pressMode = pressMode,
        turboHz = turboHz,
        isEditMode = isEditMode,
        nodeId = nodeId,
        onStateChange = onButton
    ) { isActive, isLatched ->
        val glyphColor = when {
            isLatched -> HudCyan
            isActive -> Color.White
            else -> HudAccent.copy(alpha = padIdleTextAlpha(opacity))
        }
        Canvas(modifier = Modifier.size((15.dp * scale).coerceIn(11.dp, 22.dp))) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val r = size.minDimension * 0.44f
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(cx, cy - r)
                lineTo(cx + r, cy)
                lineTo(cx, cy + r)
                lineTo(cx - r, cy)
                close()
            }
            drawPath(
                path = path,
                color = glyphColor,
                style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
            )
            drawCircle(
                color = glyphColor,
                radius = size.minDimension * 0.13f,
                center = Offset(cx, cy)
            )
        }
    }
}

@Composable
internal fun StandaloneAbxyButton(
    label: String,
    accentColor: Color,
    buttonIndex: Int,
    scale: Float,
    opacity: Float,
    widthScale: Float = 1.0f,
    heightScale: Float = 1.0f,
    pressMode: GamepadButtonPressMode = GamepadButtonPressMode.NORMAL,
    turboHz: Int = 10,
    isEditMode: Boolean,
    nodeId: String = label,
    onButton: (Boolean) -> Unit
) {
    GamepadConfigurableButtonBox(
        widthDp = cappedControlDimDp(46.dp, scale, widthScale),
        heightDp = cappedControlDimDp(46.dp, scale, heightScale),
        shape = RoundedCornerShape(percent = 50),
        opacity = opacity,
        accentColor = accentColor,
        idleBorderOverride = accentColor.copy(alpha = (opacity * 0.48f).coerceIn(0.18f, 0.65f)),
        pressMode = pressMode,
        turboHz = turboHz,
        isEditMode = isEditMode,
        nodeId = nodeId,
        onStateChange = onButton
    ) { isActive, isLatched ->
        Text(
            text = if (isLatched) "$label•" else label,
            color = when {
                isLatched -> HudCyan
                isActive -> Color.White
                else -> accentColor.copy(alpha = padIdleTextAlpha(opacity))
            },
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (15.5f * scale * minOf(widthScale, heightScale).coerceIn(0.76f, 1.25f)).sp,
            maxLines = 1
        )
    }
}

@Composable
internal fun CustomVirtualGamepadButton(
    badge: String,
    isRound: Boolean,
    scale: Float,
    opacity: Float,
    widthScale: Float = 1.0f,
    heightScale: Float = 1.0f,
    pressMode: GamepadButtonPressMode,
    turboHz: Int,
    isEditMode: Boolean,
    nodeId: String = "custom_$badge",
    onStateChange: (Boolean) -> Unit
) {
    val shape = if (isRound) RoundedCornerShape(percent = 50) else RoundedCornerShape(12.dp)
    val baseW = if (isRound) {
        com.example.data.SmartGamepadLayoutCatalog.CUSTOM_ROUND_BASE_SIZE_DP.dp
    } else {
        com.example.data.SmartGamepadLayoutCatalog.CUSTOM_PILL_BASE_WIDTH_DP.dp
    }
    val baseH = if (isRound) {
        com.example.data.SmartGamepadLayoutCatalog.CUSTOM_ROUND_BASE_SIZE_DP.dp
    } else {
        com.example.data.SmartGamepadLayoutCatalog.CUSTOM_PILL_BASE_HEIGHT_DP.dp
    }
    val widthDp = cappedControlDimDp(baseW, scale, widthScale)
    val heightDp = cappedControlDimDp(baseH, scale, heightScale)

    GamepadConfigurableButtonBox(
        widthDp = widthDp,
        heightDp = heightDp,
        shape = shape,
        opacity = opacity,
        accentColor = HudCyan,
        idleBorderOverride = HudCyan.copy(alpha = (opacity * 0.45f).coerceIn(0.15f, 0.70f)),
        pressMode = pressMode,
        turboHz = turboHz,
        isEditMode = isEditMode,
        nodeId = nodeId,
        innerPaddingH = 4.dp,
        innerPaddingV = 2.dp,
        onStateChange = onStateChange
    ) { isActive, isLatched ->
        Text(
            text = if (isLatched) "$badge•" else badge,
            color = when {
                isLatched -> HudAccent
                isActive -> Color.White
                else -> HudCyan.copy(alpha = opacity.coerceIn(0.35f, 1.0f))
            },
            fontWeight = FontWeight.ExtraBold,
            fontSize = ((if (badge.length > 3) 10.5f else 13f) * scale * minOf(widthScale, heightScale).coerceIn(0.76f, 1.25f)).sp,
            maxLines = 1
        )
    }
}

@Composable
private fun GamepadConfigurableButtonBox(
    widthDp: Dp?,
    heightDp: Dp?,
    minWidthDp: Dp? = null,
    shape: androidx.compose.ui.graphics.Shape,
    opacity: Float,
    accentColor: Color,
    idleBorderOverride: Color? = null,
    pressMode: GamepadButtonPressMode,
    turboHz: Int,
    isEditMode: Boolean,
    nodeId: String = "btn",
    innerPaddingH: Dp = 0.dp,
    innerPaddingV: Dp = 0.dp,
    onStateChange: (Boolean) -> Unit,
    content: @Composable (isActive: Boolean, isLatched: Boolean) -> Unit
) {
    var fingerDown by remember { mutableStateOf(false) }
    var latched by remember { mutableStateOf(false) }
    var emittedState by remember { mutableStateOf(false) }
    val currentOnStateChange by rememberUpdatedState(onStateChange)

    fun emit(next: Boolean) {
        if (emittedState != next) {
            emittedState = next
            currentOnStateChange(next)
        }
    }

    LaunchedEffect(isEditMode, pressMode) {
        if (isEditMode) {
            fingerDown = false
            latched = false
            emit(false)
        } else if (pressMode != GamepadButtonPressMode.TOGGLE_HOLD && latched) {
            latched = false
            if (!fingerDown) emit(false)
        }
    }

    LaunchedEffect(fingerDown, pressMode, turboHz, isEditMode) {
        if (isEditMode) return@LaunchedEffect
        if (pressMode == GamepadButtonPressMode.TURBO && fingerDown) {
            val halfPeriodMs = (500L / turboHz.coerceIn(5, 20)).coerceAtLeast(22L)
            try {
                while (fingerDown) {
                    emit(true)
                    delay(halfPeriodMs)
                    emit(false)
                    delay(halfPeriodMs)
                }
            } finally {
                emit(false)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (emittedState) {
                currentOnStateChange(false)
            }
        }
    }

    val isVisualActive = when (pressMode) {
        GamepadButtonPressMode.NORMAL -> fingerDown
        GamepadButtonPressMode.TOGGLE_HOLD -> latched
        GamepadButtonPressMode.TURBO -> fingerDown || emittedState
    }

    val bgAlpha = padIdleFillAlpha(opacity)
    val borderAlpha = padIdleBorderAlpha(opacity)

    val boundsHolder = remember { PadNodeBoundsHolder() }

    Box(
        modifier = Modifier
            .then(
                when {
                    widthDp != null && heightDp != null -> Modifier.size(width = widthDp, height = heightDp)
                    heightDp != null && minWidthDp != null -> Modifier.defaultMinSize(minWidth = minWidthDp).height(heightDp)
                    else -> Modifier
                }
            )
            .capturePadBoundsForLog(boundsHolder)
            .clip(shape)
            .background(
                if (isVisualActive) {
                    HudSelBg.copy(alpha = 0.78f)
                } else {
                    HudBg.copy(alpha = bgAlpha)
                }
            )
            .border(
                width = if (isVisualActive) 1.5.dp else 1.dp,
                color = when {
                    latched -> HudCyan
                    isVisualActive -> accentColor
                    else -> idleBorderOverride ?: Color.White.copy(alpha = borderAlpha)
                },
                shape = shape
            )
            .then(
                if (isEditMode) {
                    Modifier
                } else {
                    Modifier.pointerInput(pressMode, turboHz) {
                        padTouchLogRestart(nodeId, "m=$pressMode,hz=$turboHz")
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = true)
                            var lastActiveCount = currentEvent.changes.count { it.pressed }
                            padTouchLogDown(
                                nodeId = nodeId,
                                pointerId = down.id.value,
                                activeCount = lastActiveCount,
                                wasConsumed = down.isConsumed,
                                posX = down.position.x.roundToInt(),
                                posY = down.position.y.roundToInt(),
                                bounds = boundsHolder
                            )
                            down.consume()
                            var endedNormally = false
                            fingerDown = true
                            try {
                                when (pressMode) {
                                    GamepadButtonPressMode.NORMAL -> emit(true)
                                    GamepadButtonPressMode.TOGGLE_HOLD -> {
                                        latched = !latched
                                        emit(latched)
                                    }
                                    GamepadButtonPressMode.TURBO -> {}
                                }
                                do {
                                    val event = awaitPointerEvent()
                                    lastActiveCount = event.changes.count { it.pressed }
                                    event.changes.forEach { if (it.pressed) it.consume() }
                                } while (event.changes.any { it.pressed })
                                endedNormally = true
                            } finally {
                                padTouchLogEnd(nodeId, endedNormally, down.id.value, lastActiveCount)
                                fingerDown = false
                                if (pressMode != GamepadButtonPressMode.TOGGLE_HOLD) {
                                    emit(false)
                                }
                            }
                        }
                    }
                }
            )
            .padding(horizontal = innerPaddingH, vertical = innerPaddingV),
        contentAlignment = Alignment.Center
    ) {
        content(isVisualActive, latched)
    }
}

@Composable
internal fun VirtualAbxyPad(
    opacity: Float,
    scale: Float,
    isEditMode: Boolean,
    nodeId: String = "abxy",
    onButton: (Int, Boolean) -> Unit
) {
    // Slide & Multi-Button Combo ABXY Pad: A=0 (Bottom), B=1 (Right), X=2 (Left), Y=3 (Top)
    val padSize: Dp = (132.dp * scale)
    val buttonSize: Dp = (46.dp * scale)

    var aPressed by remember { mutableStateOf(false) }
    var bPressed by remember { mutableStateOf(false) }
    var xPressed by remember { mutableStateOf(false) }
    var yPressed by remember { mutableStateOf(false) }
    val currentOnButton by rememberUpdatedState(onButton)

    fun updateAbxyState(newA: Boolean, newB: Boolean, newX: Boolean, newY: Boolean) {
        if (newA != aPressed) {
            aPressed = newA
            currentOnButton(0, newA)
        }
        if (newB != bPressed) {
            bPressed = newB
            currentOnButton(1, newB)
        }
        if (newX != xPressed) {
            xPressed = newX
            currentOnButton(2, newX)
        }
        if (newY != yPressed) {
            yPressed = newY
            currentOnButton(3, newY)
        }
    }

    LaunchedEffect(isEditMode) {
        if (isEditMode) {
            updateAbxyState(false, false, false, false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            updateAbxyState(false, false, false, false)
        }
    }

    val boundsHolder = remember { PadNodeBoundsHolder() }
    val currentScaleForLog by rememberUpdatedState(scale)

    // Bỏ đĩa nền tròn mờ nặng phía sau cụm ABXY để hình ảnh game hiện rõ qua các khe hở
    Box(
        modifier = Modifier
            .size(padSize)
            .capturePadBoundsForLog(boundsHolder)
            .then(
                if (isEditMode) {
                    Modifier
                } else {
                    Modifier.pointerInput(scale) {
                        padTouchLogRestart(nodeId, "s=${(scale * 100f).roundToInt()}")
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = true)
                            var lastActiveCount = currentEvent.changes.count { it.pressed }
                            padTouchLogDown(
                                nodeId = nodeId,
                                pointerId = down.id.value,
                                activeCount = lastActiveCount,
                                wasConsumed = down.isConsumed,
                                posX = down.position.x.roundToInt(),
                                posY = down.position.y.roundToInt(),
                                bounds = boundsHolder,
                                scale = currentScaleForLog
                            )
                            down.consume()
                            var endedNormally = false

                            fun evaluateTouchPoints(points: List<Offset>) {
                                val w = size.width.toFloat()
                                val h = size.height.toFloat()
                                val hitRadius = w * 0.28f
                                val posY = Offset(w * 0.50f, h * 0.18f) // Top (Y=3)
                                val posA = Offset(w * 0.50f, h * 0.82f) // Bottom (A=0)
                                val posX = Offset(w * 0.18f, h * 0.50f) // Left (X=2)
                                val posB = Offset(w * 0.82f, h * 0.50f) // Right (B=1)

                                var hitA = false
                                var hitB = false
                                var hitX = false
                                var hitY = false

                                for (pt in points) {
                                    if (hypotDist(pt, posA) <= hitRadius) hitA = true
                                    if (hypotDist(pt, posB) <= hitRadius) hitB = true
                                    if (hypotDist(pt, posX) <= hitRadius) hitX = true
                                    if (hypotDist(pt, posY) <= hitRadius) hitY = true
                                }
                                updateAbxyState(hitA, hitB, hitX, hitY)
                            }

                            try {
                                evaluateTouchPoints(listOf(down.position))

                                do {
                                    val event = awaitPointerEvent()
                                    lastActiveCount = event.changes.count { it.pressed }
                                    val pressedPoints = event.changes.filter { it.pressed }.map {
                                        it.consume()
                                        it.position
                                    }
                                    if (pressedPoints.isNotEmpty()) {
                                        evaluateTouchPoints(pressedPoints)
                                    }
                                } while (event.changes.any { it.pressed })
                                endedNormally = true
                            } finally {
                                padTouchLogEnd(nodeId, endedNormally, down.id.value, lastActiveCount)
                                updateAbxyState(false, false, false, false)
                            }
                        }
                    }
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        AbxyVisualButton(Modifier.align(Alignment.TopCenter), "Y", PadYColor, buttonSize, yPressed, opacity)
        AbxyVisualButton(Modifier.align(Alignment.BottomCenter), "A", PadAColor, buttonSize, aPressed, opacity)
        AbxyVisualButton(Modifier.align(Alignment.CenterStart), "X", PadXColor, buttonSize, xPressed, opacity)
        AbxyVisualButton(Modifier.align(Alignment.CenterEnd), "B", PadBColor, buttonSize, bPressed, opacity)
    }
}

internal fun hypotDist(a: Offset, b: Offset): Float {
    val dx = a.x - b.x
    val dy = a.y - b.y
    return sqrt(dx * dx + dy * dy)
}

@Composable
internal fun AbxyVisualButton(
    modifier: Modifier,
    label: String,
    accentColor: Color,
    sizeDp: Dp,
    isPressed: Boolean,
    opacity: Float
) {
    val bgAlpha = padIdleFillAlpha(opacity)
    val borderColor = if (isPressed) {
        accentColor
    } else {
        accentColor.copy(alpha = (opacity * 0.48f).coerceIn(0.18f, 0.65f))
    }

    Box(
        modifier = modifier
            .size(sizeDp)
            .padding(2.dp)
            .clip(CircleShape)
            .background(
                if (isPressed) {
                    HudSelBg.copy(alpha = 0.80f)
                } else {
                    HudBg.copy(alpha = bgAlpha)
                }
            )
            .border(
                width = if (isPressed) 1.5.dp else 1.dp,
                color = borderColor,
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (isPressed) Color.White else accentColor.copy(alpha = padIdleTextAlpha(opacity)),
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 15.5.sp,
            maxLines = 1
        )
    }
}
