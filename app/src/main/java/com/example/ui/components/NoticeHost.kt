package com.example.ui.components

import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.rememberXboxMotionEnabled
import com.example.ui.tv.computeTvScale
import kotlinx.coroutines.delay

/**
 * Hai khe cố định cho hệ thống thông báo dùng chung Ravno:
 * - TOP (Loại A - Trạng thái): giữa trên cùng, tự tắt (hoặc hiện khi đang ở trang ngoài), tối đa 1 nút nhỏ.
 * - BOTTOM (Loại B - Nhắc có hành động): giữa dưới cùng, không tự tắt tới khi xử lý hoặc đóng.
 */
enum class NoticeSlot {
    TOP,
    BOTTOM
}

enum class NoticeSeverity {
    INFO,
    SUCCESS,
    WARNING,
    ERROR
}

object NoticePriority {
    // Khe A (Trạng thái - trên cùng)
    const val RETURN_TO_GAME = 90
    const val VPN_COUNTDOWN = 80
    const val VPN_WARNING = 75
    const val CLARITY_AUTO_OFF = 70
    const val STREAM_STATUS = 50

    // Khe B (Nhắc có hành động - dưới cùng): lỗi > không mở khóa vùng > quay về en-US > Xbox đẩy ngược
    const val ERROR = 400
    const val UNLOCK_FAIL = 300
    const val MARKET_FALLBACK = 200
    const val CLASSIC_BOUNCE = 100
}

@Immutable
data class NoticeAction(
    val label: String,
    val variant: PopupButtonVariant = PopupButtonVariant.SECONDARY,
    val testTag: String? = null,
    val onClick: () -> Unit
)

@Immutable
data class NoticeItem(
    val id: String,
    val slot: NoticeSlot,
    val severity: NoticeSeverity,
    val priority: Int,
    val title: String,
    val subtitle: String? = null,
    val actions: List<NoticeAction> = emptyList(),
    val autoDismissMs: Long? = null,
    val onDismiss: (() -> Unit)? = null,
    val testTag: String? = null
)

private data class QueuedNoticeEntry(
    val item: NoticeItem,
    val seq: Long
)

/**
 * Hàng đợi thông báo dùng chung (hỗ trợ cả đẩy sự kiện tức thời lẫn đồng bộ trạng thái khai báo).
 * Mỗi khe chỉ hiển thị 1 thông báo có mức ưu tiên cao nhất; các thông báo chờ hiển thị "+N".
 */
@Stable
class NoticeQueueState {
    private val entries = mutableStateListOf<QueuedNoticeEntry>()
    private var nextSeq by mutableLongStateOf(1L)

    fun post(item: NoticeItem) {
        val idx = entries.indexOfFirst { it.item.id == item.id && it.item.slot == item.slot }
        if (idx >= 0) {
            val prevSeq = entries[idx].seq
            entries[idx] = QueuedNoticeEntry(item = item, seq = prevSeq)
        } else {
            entries.add(QueuedNoticeEntry(item = item, seq = nextSeq++))
        }
    }

    fun remove(id: String, slot: NoticeSlot? = null) {
        entries.removeAll { it.item.id == id && (slot == null || it.item.slot == slot) }
    }

    fun clear(slot: NoticeSlot? = null) {
        if (slot == null) {
            entries.clear()
        } else {
            entries.removeAll { it.item.slot == slot }
        }
    }

    internal fun sortedItemsFor(slot: NoticeSlot, extra: List<NoticeItem>): List<NoticeItem> {
        val merged = LinkedHashMap<String, Pair<NoticeItem, Long>>()
        var orderSeq = 0L
        extra.forEach { item ->
            if (item.slot == slot) {
                merged[item.id] = item to orderSeq++
            }
        }
        entries.forEach { entry ->
            if (entry.item.slot == slot) {
                merged[entry.item.id] = entry.item to (1_000_000L + entry.seq)
            }
        }
        return merged.values
            .sortedWith(
                compareByDescending<Pair<NoticeItem, Long>> { it.first.priority }
                    .thenByDescending { it.second }
            )
            .map { it.first }
    }
}

@Composable
fun rememberNoticeQueueState(): NoticeQueueState = remember { NoticeQueueState() }

@Immutable
private class NoticeMetrics(
    val winW: Dp,
    val winH: Dp,
    val isTvUiMode: Boolean,
    val isGamepadDetected: Boolean,
    private val density: Density
) {
    private val shortEdge: Dp = if (winW < winH) winW else winH
    private val dpFactor: Float = when {
        isTvUiMode -> (shortEdge.value / 360f).coerceIn(1.06f, 1.28f)
        winW > winH -> (shortEdge.value / 360f).coerceIn(0.90f, 1.12f)
        else -> (shortEdge.value / 360f).coerceIn(0.96f, 1.16f)
    }
    private val fontScaleCompensation: Float =
        (1f / density.fontScale.coerceIn(1f, 1.35f)).coerceIn(0.76f, 1f)

    fun rDp(base: Float): Dp = (base * dpFactor).dp

    fun rSp(base: Float): TextUnit = (base * dpFactor * fontScaleCompensation).sp
}

/**
 * Khung hiển thị thông báo dùng chung trong game:
 * - Khe A (giữa-trên): Trạng thái, tự tắt theo autoDismissMs hoặc điều kiện gọi, tối đa 1 nút nhỏ.
 * - Khe B (giữa-dưới): Nhắc có hành động, gộp thành 1 khe duy nhất xếp theo độ ưu tiên, hiện "+N" khi có mục chờ.
 * - Tonal flat hoàn toàn: không shadowElevation, không blur, không glow, né tay cầm ảo & vùng an toàn TV.
 */
@Composable
fun InGameNoticeHost(
    topNotices: List<NoticeItem>,
    bottomNotices: List<NoticeItem>,
    isTvUiMode: Boolean,
    isVirtualGamepadVisible: Boolean,
    lowEndDeviceMode: Boolean,
    isBottomNoticeFocused: Boolean,
    onReleaseBottomNoticeFocus: () -> Unit,
    onDismissFocusedBottomNotice: () -> Unit,
    modifier: Modifier = Modifier,
    queueState: NoticeQueueState = rememberNoticeQueueState()
) {
    val density = LocalDensity.current
    val motionEnabled = rememberXboxMotionEnabled(lowEndDeviceMode = lowEndDeviceMode)
    val isGamepadDetected = remember(isTvUiMode, GamepadUiNavigation.isGamepadModeActive) {
        isTvUiMode || GamepadUiNavigation.isGamepadModeActive || isPhysicalGamepadConnectedNow()
    }

    val sortedTop = queueState.sortedItemsFor(NoticeSlot.TOP, topNotices)
    val activeTop = sortedTop.firstOrNull()
    val topPendingCount = (sortedTop.size - 1).coerceAtLeast(0)

    val sortedBottom = queueState.sortedItemsFor(NoticeSlot.BOTTOM, bottomNotices)
    val activeBottom = sortedBottom.firstOrNull()
    val bottomPendingCount = (sortedBottom.size - 1).coerceAtLeast(0)
    val activeShortNotice by NoticeCenter.activeNotice.collectAsState()

    // Tự động tắt cho các thông báo đẩy qua NoticeQueueState hoặc khai báo có autoDismissMs
    LaunchedEffect(activeTop?.id, activeTop?.autoDismissMs) {
        val ms = activeTop?.autoDismissMs ?: return@LaunchedEffect
        if (ms > 0L) {
            delay(ms)
            activeTop.onDismiss?.invoke()
            queueState.remove(activeTop.id, NoticeSlot.TOP)
        }
    }

    LaunchedEffect(activeBottom?.id, activeBottom?.autoDismissMs, isBottomNoticeFocused) {
        val ms = activeBottom?.autoDismissMs ?: return@LaunchedEffect
        if (ms > 0L && !isBottomNoticeFocused) {
            delay(ms)
            activeBottom.onDismiss?.invoke()
            queueState.remove(activeBottom.id, NoticeSlot.BOTTOM)
        }
    }

    val firstBottomActionFocusRequester = remember { FocusRequester() }

    val layoutDirection = LocalLayoutDirection.current
    val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    val safeH = maxOf(
        safeInsets.calculateStartPadding(layoutDirection),
        safeInsets.calculateEndPadding(layoutDirection)
    )
    val safeTop = safeInsets.calculateTopPadding()
    val safeBottom = safeInsets.calculateBottomPadding()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(start = safeH, end = safeH, top = safeTop, bottom = safeBottom)
    ) {
        val metrics = remember(maxWidth, maxHeight, isTvUiMode, isGamepadDetected, density) {
            NoticeMetrics(
                winW = maxWidth,
                winH = maxHeight,
                isTvUiMode = isTvUiMode,
                isGamepadDetected = isGamepadDetected,
                density = density
            )
        }

        val isLandscapePhone = !isTvUiMode && maxWidth > maxHeight
        val topMargin = if (isTvUiMode) {
            maxOf(metrics.rDp(22f), maxHeight * 0.04f)
        } else {
            metrics.rDp(10f)
        }
        val topSideMargin = when {
            isTvUiMode -> maxOf(metrics.rDp(36f), maxWidth * 0.045f)
            isVirtualGamepadVisible && isLandscapePhone -> maxOf(metrics.rDp(16f), maxWidth * 0.14f)
            else -> metrics.rDp(12f)
        }
        val topMaxWidth = if (isTvUiMode) {
            minOf(maxWidth - topSideMargin * 2, metrics.rDp(780f))
        } else {
            minOf(maxWidth - topSideMargin * 2, metrics.rDp(540f))
        }

        val bottomMargin = when {
            isTvUiMode -> maxOf(metrics.rDp(26f), maxHeight * 0.05f)
            isVirtualGamepadVisible -> metrics.rDp(58f)
            else -> metrics.rDp(14f)
        }
        val bottomSideMargin = if (isTvUiMode) {
            maxOf(metrics.rDp(36f), maxWidth * 0.045f)
        } else {
            metrics.rDp(12f)
        }
        val bottomMaxWidth = if (isTvUiMode) {
            minOf(maxWidth - bottomSideMargin * 2, metrics.rDp(860f))
        } else {
            minOf(maxWidth - bottomSideMargin * 2, metrics.rDp(620f))
        }

        val topEnter: EnterTransition = if (motionEnabled) {
            slideInVertically(animationSpec = tween(150), initialOffsetY = { -it / 2 }) +
                fadeIn(animationSpec = tween(140))
        } else {
            EnterTransition.None
        }
        val topExit: ExitTransition = if (motionEnabled) {
            slideOutVertically(animationSpec = tween(110), targetOffsetY = { -it / 2 }) +
                fadeOut(animationSpec = tween(100))
        } else {
            ExitTransition.None
        }

        val bottomEnter: EnterTransition = if (motionEnabled) {
            slideInVertically(animationSpec = tween(160), initialOffsetY = { it / 2 }) +
                fadeIn(animationSpec = tween(150))
        } else {
            EnterTransition.None
        }
        val bottomExit: ExitTransition = if (motionEnabled) {
            slideOutVertically(animationSpec = tween(110), targetOffsetY = { it / 2 }) +
                fadeOut(animationSpec = tween(100))
        } else {
            ExitTransition.None
        }

        // KHE A: Thông báo trạng thái (giữa-trên)
        AnimatedVisibility(
            visible = activeTop != null,
            enter = topEnter,
            exit = topExit,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = topMargin, start = topSideMargin, end = topSideMargin)
                .widthIn(max = topMaxWidth)
        ) {
            activeTop?.let { notice ->
                NoticeCard(
                    notice = notice,
                    pendingCount = topPendingCount,
                    metrics = metrics,
                    isFocusedContainer = false,
                    showHoldViewHint = false,
                    firstActionFocusRequester = null,
                    onAfterAction = null
                )
            }
        }

        // KHE B: Nhắc có hành động (giữa-dưới, một khe duy nhất; tạm nhường chỗ khi có xác nhận ngắn loại C)
        AnimatedVisibility(
            visible = activeBottom != null && activeShortNotice == null,
            enter = bottomEnter,
            exit = bottomExit,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomMargin, start = bottomSideMargin, end = bottomSideMargin)
                .widthIn(max = bottomMaxWidth)
        ) {
            activeBottom?.let { notice ->
                val canFocusOnGamepad = (isTvUiMode || isGamepadDetected) && notice.actions.isNotEmpty()
                GamepadSurfaceController(
                    enabled = isBottomNoticeFocused && canFocusOnGamepad,
                    defaultFocusRequester = firstBottomActionFocusRequester,
                    autoRequestDefaultFocus = true,
                    onBackPress = onDismissFocusedBottomNotice
                ) {
                    NoticeCard(
                        notice = notice,
                        pendingCount = bottomPendingCount,
                        metrics = metrics,
                        isFocusedContainer = isBottomNoticeFocused && canFocusOnGamepad,
                        showHoldViewHint = canFocusOnGamepad && !isBottomNoticeFocused,
                        firstActionFocusRequester = if (canFocusOnGamepad) firstBottomActionFocusRequester else null,
                        onAfterAction = {
                            if (isBottomNoticeFocused) {
                                onReleaseBottomNoticeFocus()
                            }
                        }
                    )
                }
            }
        }

        // KHE C (trong game): Xác nhận ngắn tạm thế chỗ khe dưới, tự tắt rồi trả lại khe B
        val tvScale = remember(maxWidth, maxHeight, density.fontScale) {
            computeTvScale(maxWidth, maxHeight, density.fontScale)
        }
        val shortMaxWidth = if (isTvUiMode) {
            minOf(maxWidth - bottomSideMargin * 2, (540.dp * tvScale).coerceAtLeast(280.dp))
        } else {
            minOf(maxWidth - bottomSideMargin * 2, 460.dp)
        }
        AnimatedVisibility(
            visible = activeShortNotice != null,
            enter = bottomEnter,
            exit = bottomExit,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomMargin, start = bottomSideMargin, end = bottomSideMargin)
                .widthIn(max = shortMaxWidth)
        ) {
            activeShortNotice?.let { shortNotice ->
                ShortNoticePill(
                    notice = shortNotice,
                    isTvUiMode = isTvUiMode,
                    tvScale = tvScale
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoticeCard(
    notice: NoticeItem,
    pendingCount: Int,
    metrics: NoticeMetrics,
    isFocusedContainer: Boolean,
    showHoldViewHint: Boolean,
    firstActionFocusRequester: FocusRequester?,
    onAfterAction: (() -> Unit)?
) {
    val dotColor = when (notice.severity) {
        NoticeSeverity.INFO -> PopupColors.Cyan
        NoticeSeverity.SUCCESS -> PopupColors.Accent
        NoticeSeverity.WARNING -> PopupColors.Warn
        NoticeSeverity.ERROR -> PopupColors.Danger
    }
    val severityLabel = when (notice.severity) {
        NoticeSeverity.INFO -> stringResource(R.string.notice_severity_info)
        NoticeSeverity.SUCCESS -> stringResource(R.string.notice_severity_success)
        NoticeSeverity.WARNING -> stringResource(R.string.notice_severity_warning)
        NoticeSeverity.ERROR -> stringResource(R.string.notice_severity_error)
    }
    val pendingCd = if (pendingCount > 0) {
        stringResource(R.string.notice_queue_more_cd, pendingCount)
    } else {
        ""
    }
    val cardA11yDescription = buildString {
        append(severityLabel)
        append(": ")
        append(notice.title)
        if (!notice.subtitle.isNullOrBlank()) {
            append(". ")
            append(notice.subtitle)
        }
        if (pendingCd.isNotBlank()) {
            append(". ")
            append(pendingCd)
        }
    }

    val corner = metrics.rDp(if (metrics.isTvUiMode) 18f else 14f)
    val borderWidth = if (isFocusedContainer) {
        metrics.rDp(if (metrics.isTvUiMode) 2.5f else 1.8f)
    } else {
        metrics.rDp(1f)
    }
    val borderColor = if (isFocusedContainer) PopupColors.Accent else PopupColors.Line
    val dotSize = metrics.rDp(if (metrics.isTvUiMode) 11f else 8f)
    val padStart = metrics.rDp(if (metrics.isTvUiMode) 16f else 12f)
    val padEnd = metrics.rDp(if (metrics.isTvUiMode) 12f else 8f)
    val padV = metrics.rDp(if (metrics.isTvUiMode) 10f else 7f)
    val itemGap = metrics.rDp(if (metrics.isTvUiMode) 12f else 8f)

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(corner))
            .background(PopupColors.Surface.copy(alpha = 0.96f))
            .border(borderWidth, borderColor, RoundedCornerShape(corner))
            .padding(start = padStart, end = padEnd, top = padV, bottom = padV)
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = cardA11yDescription
            }
            .then(if (!notice.testTag.isNullOrBlank()) Modifier.testTag(notice.testTag) else Modifier)
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(itemGap),
            verticalArrangement = Arrangement.spacedBy(metrics.rDp(6f))
        ) {
            // Chấm màu loại + nội dung chữ (luôn kèm chữ, không dựa vào màu đơn thuần)
            Row(
                horizontalArrangement = Arrangement.spacedBy(metrics.rDp(if (metrics.isTvUiMode) 12f else 9f)),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .padding(end = metrics.rDp(2f))
            ) {
                Box(
                    modifier = Modifier
                        .size(dotSize)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(metrics.rDp(1.5f))
                ) {
                    Text(
                        text = notice.title,
                        color = PopupColors.Text,
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = metrics.rSp(if (metrics.isTvUiMode) 15.5f else 13f),
                        lineHeight = metrics.rSp(if (metrics.isTvUiMode) 20f else 17f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!notice.subtitle.isNullOrBlank()) {
                        Text(
                            text = notice.subtitle,
                            color = PopupColors.Muted,
                            fontFamily = SpaceGroteskFontFamily,
                            fontWeight = FontWeight.Normal,
                            fontSize = metrics.rSp(if (metrics.isTvUiMode) 13f else 11.5f),
                            lineHeight = metrics.rSp(if (metrics.isTvUiMode) 17f else 15f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (pendingCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterVertically)
                        .clip(RoundedCornerShape(metrics.rDp(8f)))
                        .background(PopupColors.Surface2)
                        .padding(
                            horizontal = metrics.rDp(if (metrics.isTvUiMode) 9f else 7f),
                            vertical = metrics.rDp(if (metrics.isTvUiMode) 4f else 2.5f)
                        )
                        .semantics { contentDescription = pendingCd }
                        .testTag("notice_queue_count_${notice.slot.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "+$pendingCount",
                        color = PopupColors.Muted,
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = metrics.rSp(if (metrics.isTvUiMode) 12.5f else 11f),
                        maxLines = 1
                    )
                }
            }

            if (notice.actions.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(metrics.rDp(if (metrics.isTvUiMode) 8f else 6f)),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.align(Alignment.CenterVertically)
                ) {
                    notice.actions.forEachIndexed { idx, action ->
                        NoticeActionButton(
                            action = action,
                            metrics = metrics,
                            focusRequester = if (idx == 0) firstActionFocusRequester else null,
                            onInvoke = {
                                action.onClick()
                                onAfterAction?.invoke()
                            }
                        )
                    }
                }
            }

            if (showHoldViewHint) {
                Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                    NoticeKeyCapChip(
                        label = stringResource(R.string.notice_tv_hold_view_hint),
                        metrics = metrics,
                        testTag = "notice_tv_hold_view_hint"
                    )
                }
            } else if (isFocusedContainer) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(metrics.rDp(8f)),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.align(Alignment.CenterVertically)
                ) {
                    NoticeKeyHintPair(
                        keyCap = "A",
                        label = stringResource(R.string.popup_hint_select),
                        metrics = metrics
                    )
                    NoticeKeyHintPair(
                        keyCap = "B",
                        label = stringResource(R.string.notice_btn_dismiss),
                        metrics = metrics
                    )
                }
            }
        }
    }
}

@Composable
private fun NoticeActionButton(
    action: NoticeAction,
    metrics: NoticeMetrics,
    focusRequester: FocusRequester?,
    onInvoke: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val showFocusRing = isFocused && metrics.isGamepadDetected

    val minHeight = metrics.rDp(if (metrics.isTvUiMode) 44f else 34f)
    val focusStroke = metrics.rDp(if (metrics.isTvUiMode) 3f else 2f)
    val focusGap = metrics.rDp(2f)
    val innerCorner = metrics.rDp(if (metrics.isTvUiMode) 12f else 10f)
    val outerCorner = innerCorner + focusGap + focusStroke * 0.5f

    val bgColor = when {
        action.variant == PopupButtonVariant.PRIMARY -> PopupColors.Accent
        action.variant == PopupButtonVariant.DANGER -> PopupColors.Danger
        showFocusRing -> PopupColors.Selected
        else -> PopupColors.Surface2
    }
    val textColor = when (action.variant) {
        PopupButtonVariant.PRIMARY -> PopupColors.OnAccent
        PopupButtonVariant.DANGER -> PopupColors.OnDanger
        PopupButtonVariant.SECONDARY -> PopupColors.Text
    }
    val focusRingColor = when {
        !showFocusRing -> Color.Transparent
        action.variant == PopupButtonVariant.DANGER -> PopupColors.Danger
        else -> PopupColors.Accent
    }
    val rippleColor = when (action.variant) {
        PopupButtonVariant.PRIMARY -> PopupColors.OnAccent
        PopupButtonVariant.DANGER -> PopupColors.OnDanger
        PopupButtonVariant.SECONDARY -> PopupColors.Accent
    }

    Box(
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { isFocused = it.isFocused }
            .onKeyEvent { event ->
                val code = event.nativeKeyEvent.keyCode
                val isConfirm = code == KeyEvent.KEYCODE_DPAD_CENTER ||
                    code == KeyEvent.KEYCODE_BUTTON_A ||
                    code == KeyEvent.KEYCODE_ENTER ||
                    code == KeyEvent.KEYCODE_NUMPAD_ENTER
                when {
                    isConfirm && event.type == KeyEventType.KeyUp -> {
                        GamepadUiNavigation.onGamepadInteraction()
                        onInvoke()
                        true
                    }
                    isConfirm && event.type == KeyEventType.KeyDown -> {
                        GamepadUiNavigation.onGamepadInteraction()
                        true
                    }
                    else -> false
                }
            }
            .focusable(interactionSource = interactionSource)
            .border(focusStroke, focusRingColor, RoundedCornerShape(outerCorner))
            .padding(focusGap)
            .clip(RoundedCornerShape(innerCorner))
            .background(bgColor)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = rippleColor),
                role = Role.Button,
                onClick = onInvoke
            )
            .heightIn(min = minHeight)
            .padding(
                horizontal = metrics.rDp(if (metrics.isTvUiMode) 16f else 11f),
                vertical = metrics.rDp(if (metrics.isTvUiMode) 7f else 5f)
            )
            .then(if (!action.testTag.isNullOrBlank()) Modifier.testTag(action.testTag) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = action.label,
            color = textColor,
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = if (action.variant == PopupButtonVariant.SECONDARY) FontWeight.SemiBold else FontWeight.Bold,
            fontSize = metrics.rSp(if (metrics.isTvUiMode) 14f else 12f),
            lineHeight = metrics.rSp(if (metrics.isTvUiMode) 17.5f else 15f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun NoticeKeyCapChip(
    label: String,
    metrics: NoticeMetrics,
    testTag: String? = null
) {
    val capCorner = metrics.rDp(6f)
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(capCorner))
            .background(PopupColors.Surface2)
            .border(metrics.rDp(1f), PopupColors.KeyCapBorder, RoundedCornerShape(capCorner))
            .padding(
                horizontal = metrics.rDp(if (metrics.isTvUiMode) 9f else 7f),
                vertical = metrics.rDp(if (metrics.isTvUiMode) 4f else 2.5f)
            )
            .then(if (!testTag.isNullOrBlank()) Modifier.testTag(testTag) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = PopupColors.Text,
            style = TextStyle(
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = metrics.rSp(if (metrics.isTvUiMode) 12.5f else 10.5f),
                lineHeight = metrics.rSp(if (metrics.isTvUiMode) 15f else 13f),
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            ),
            maxLines = 1
        )
    }
}

@Composable
private fun NoticeKeyHintPair(
    keyCap: String,
    label: String,
    metrics: NoticeMetrics
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(metrics.rDp(5f)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NoticeKeyCapChip(label = keyCap, metrics = metrics)
        Text(
            text = label,
            color = PopupColors.Muted,
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = metrics.rSp(if (metrics.isTvUiMode) 12.5f else 11f),
            maxLines = 1
        )
    }
}

/**
 * Host duy nhất cho thông báo xác nhận ngắn (Loại C) đặt ở gốc giao diện (ngoài màn hình game).
 * Trong game, InGameNoticeHost dùng lại khe dưới nên hai host không bao giờ chồng lên nhau.
 */
@Composable
fun GlobalShortNoticeHost(
    isTvUiMode: Boolean,
    lowEndDeviceMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val activeShortNotice by NoticeCenter.activeNotice.collectAsState()
    val motionEnabled = rememberXboxMotionEnabled(lowEndDeviceMode = lowEndDeviceMode)
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    val safeH = maxOf(
        safeInsets.calculateStartPadding(layoutDirection),
        safeInsets.calculateEndPadding(layoutDirection)
    )
    val safeTop = safeInsets.calculateTopPadding()
    val safeBottom = safeInsets.calculateBottomPadding()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(start = safeH, end = safeH, top = safeTop, bottom = safeBottom)
    ) {
        val tvScale = remember(maxWidth, maxHeight, density.fontScale) {
            computeTvScale(maxWidth, maxHeight, density.fontScale)
        }
        val isPortraitPhone = !isTvUiMode && maxHeight >= maxWidth && maxWidth < 600.dp
        val bottomMargin = when {
            isTvUiMode -> maxOf((24.dp * tvScale).coerceAtLeast(18.dp), maxHeight * 0.045f)
            isPortraitPhone -> 74.dp
            else -> 18.dp
        }
        val sideMargin = if (isTvUiMode) {
            maxOf((36.dp * tvScale).coerceAtLeast(24.dp), maxWidth * 0.045f)
        } else {
            14.dp
        }
        val maxPillWidth = if (isTvUiMode) {
            minOf(maxWidth - sideMargin * 2, (540.dp * tvScale).coerceAtLeast(280.dp))
        } else {
            minOf(maxWidth - sideMargin * 2, 460.dp)
        }

        val enterAnim: EnterTransition = if (motionEnabled) {
            slideInVertically(animationSpec = tween(150), initialOffsetY = { it / 2 }) +
                fadeIn(animationSpec = tween(140))
        } else {
            EnterTransition.None
        }
        val exitAnim: ExitTransition = if (motionEnabled) {
            slideOutVertically(animationSpec = tween(110), targetOffsetY = { it / 2 }) +
                fadeOut(animationSpec = tween(100))
        } else {
            ExitTransition.None
        }

        AnimatedVisibility(
            visible = activeShortNotice != null,
            enter = enterAnim,
            exit = exitAnim,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomMargin, start = sideMargin, end = sideMargin)
                .widthIn(max = maxPillWidth)
        ) {
            activeShortNotice?.let { notice ->
                ShortNoticePill(
                    notice = notice,
                    isTvUiMode = isTvUiMode,
                    tvScale = tvScale
                )
            }
        }
    }
}

@Composable
internal fun ShortNoticePill(
    notice: ShortNotice,
    isTvUiMode: Boolean,
    tvScale: Float,
    modifier: Modifier = Modifier
) {
    val dotColor = when (notice.severity) {
        NoticeSeverity.INFO -> PopupColors.Cyan
        NoticeSeverity.SUCCESS -> PopupColors.Accent
        NoticeSeverity.WARNING -> PopupColors.Warn
        NoticeSeverity.ERROR -> PopupColors.Danger
    }
    val borderColor = when (notice.severity) {
        NoticeSeverity.ERROR -> PopupColors.Danger.copy(alpha = 0.45f)
        NoticeSeverity.WARNING -> PopupColors.Warn.copy(alpha = 0.40f)
        NoticeSeverity.SUCCESS -> PopupColors.Accent.copy(alpha = 0.35f)
        NoticeSeverity.INFO -> PopupColors.Line
    }
    val severityLabel = when (notice.severity) {
        NoticeSeverity.INFO -> stringResource(R.string.notice_severity_info)
        NoticeSeverity.SUCCESS -> stringResource(R.string.notice_severity_success)
        NoticeSeverity.WARNING -> stringResource(R.string.notice_severity_warning)
        NoticeSeverity.ERROR -> stringResource(R.string.notice_severity_error)
    }
    val accessibleDesc = buildString {
        append(severityLabel)
        append(": ")
        append(notice.message)
        if (!notice.subtitle.isNullOrBlank()) {
            append(". ")
            append(notice.subtitle)
        }
    }

    val corner = if (isTvUiMode) (10.dp * tvScale).coerceAtLeast(8.dp) else 10.dp
    val padH = if (isTvUiMode) (14.dp * tvScale).coerceAtLeast(10.dp) else 14.dp
    val padV = if (isTvUiMode) (9.dp * tvScale).coerceAtLeast(7.dp) else 9.dp
    val dotSize = if (isTvUiMode) (8.dp * tvScale).coerceAtLeast(6.dp) else 7.dp
    val gap = if (isTvUiMode) (9.dp * tvScale).coerceAtLeast(7.dp) else 8.dp
    val msgFontSp = if (isTvUiMode) (14f * tvScale).coerceAtLeast(11.5f).sp else 12.5.sp
    val msgLineSp = if (isTvUiMode) (18f * tvScale).coerceAtLeast(15f).sp else 16.sp
    val subFontSp = if (isTvUiMode) (12f * tvScale).coerceAtLeast(10f).sp else 11.sp
    val subLineSp = if (isTvUiMode) (15.5f * tvScale).coerceAtLeast(13f).sp else 14.sp

    val shape = RoundedCornerShape(corner)
    Row(
        modifier = modifier
            .clip(shape)
            .background(PopupColors.Surface, shape)
            .border(1.dp, borderColor, shape)
            .padding(horizontal = padH, vertical = padV)
            .semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
                contentDescription = accessibleDesc
            }
            .testTag("short_notice_pill"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        Box(
            modifier = Modifier
                .size(dotSize)
                .clip(CircleShape)
                .background(dotColor)
        )
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = notice.message,
                color = PopupColors.Text,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = msgFontSp,
                lineHeight = msgLineSp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!notice.subtitle.isNullOrBlank()) {
                Text(
                    text = notice.subtitle,
                    color = PopupColors.Muted,
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = subFontSp,
                    lineHeight = subLineSp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

