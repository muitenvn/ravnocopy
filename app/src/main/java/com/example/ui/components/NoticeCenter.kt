package com.example.ui.components

import android.os.SystemClock
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Thông báo xác nhận ngắn toàn ứng dụng (Loại C - thay thế Toast).
 */
@Immutable
data class ShortNotice(
    val seq: Long,
    val message: String,
    val subtitle: String? = null,
    val severity: NoticeSeverity = NoticeSeverity.INFO,
    val durationMs: Long = DEFAULT_DURATION_MS,
    val postedAtMs: Long = 0L
) {
    companion object {
        const val DEFAULT_DURATION_MS = 2_500L
        const val ERROR_DURATION_MS = 4_000L
        const val DEDUP_WINDOW_MS = 1_000L
    }
}

/**
 * Kênh thông báo xác nhận ngắn dùng chung toàn app (kể cả code ngoài Compose như
 * ZeroLagScreenRecorder). Sự kiện mới thay thế ngay cái đang hiện; trùng nội dung
 * trong vòng 1 giây bị bỏ qua để chống bắn lặp.
 */
object NoticeCenter {
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _activeNotice = MutableStateFlow<ShortNotice?>(null)
    val activeNotice: StateFlow<ShortNotice?> = _activeNotice.asStateFlow()

    private var nextSeq: Long = 1L
    private var lastMessage: String? = null
    private var lastSubtitle: String? = null
    private var lastPostedAtMs: Long = 0L
    private var dismissJob: Job? = null

    fun show(
        message: String,
        severity: NoticeSeverity = NoticeSeverity.INFO,
        subtitle: String? = null,
        durationMs: Long? = null
    ) {
        val cleanMessage = message.trim()
        if (cleanMessage.isEmpty()) return
        val cleanSubtitle = subtitle?.trim()?.takeIf { it.isNotEmpty() }
        val effectiveDurationMs = durationMs ?: if (severity == NoticeSeverity.ERROR) {
            ShortNotice.ERROR_DURATION_MS
        } else {
            ShortNotice.DEFAULT_DURATION_MS
        }
        val nowMs = try {
            SystemClock.elapsedRealtime()
        } catch (_: Throwable) {
            System.currentTimeMillis()
        }

        val posted: ShortNotice
        synchronized(lock) {
            if (
                lastMessage == cleanMessage &&
                lastSubtitle == cleanSubtitle &&
                (nowMs - lastPostedAtMs) in 0L until ShortNotice.DEDUP_WINDOW_MS
            ) {
                return
            }
            lastMessage = cleanMessage
            lastSubtitle = cleanSubtitle
            lastPostedAtMs = nowMs

            val seq = nextSeq++
            posted = ShortNotice(
                seq = seq,
                message = cleanMessage,
                subtitle = cleanSubtitle,
                severity = severity,
                durationMs = effectiveDurationMs,
                postedAtMs = nowMs
            )
            _activeNotice.value = posted
            dismissJob?.cancel()
            dismissJob = scope.launch {
                delay(effectiveDurationMs)
                synchronized(lock) {
                    if (_activeNotice.value?.seq == seq) {
                        _activeNotice.value = null
                    }
                }
            }
        }
    }

    fun info(message: String, subtitle: String? = null) {
        show(message = message, severity = NoticeSeverity.INFO, subtitle = subtitle)
    }

    fun success(message: String, subtitle: String? = null) {
        show(message = message, severity = NoticeSeverity.SUCCESS, subtitle = subtitle)
    }

    fun warning(message: String, subtitle: String? = null) {
        show(message = message, severity = NoticeSeverity.WARNING, subtitle = subtitle)
    }

    fun error(message: String, subtitle: String? = null) {
        show(message = message, severity = NoticeSeverity.ERROR, subtitle = subtitle)
    }

    fun dismiss() {
        synchronized(lock) {
            dismissJob?.cancel()
            dismissJob = null
            _activeNotice.value = null
        }
    }
}

/**
 * Trạng thái đóng dùng chung cho cùng một sự kiện báo lỗi mở khóa vùng giữa
 * ServersScreen (unlock_fail_prompt_card) và khe B trong game (CloudBrowserScreen).
 * Đóng ở một nơi sẽ ẩn luôn nơi còn lại cho sự kiện đó mà không ảnh hưởng sự kiện mới.
 */
object UnlockFailNoticeDismissal {
    private val _dismissedEventKey = MutableStateFlow<String?>(null)
    val dismissedEventKey: StateFlow<String?> = _dismissedEventKey.asStateFlow()

    fun buildEventKey(
        promptServerKey: String?,
        autoSwitchedFromKey: String?,
        consecutiveCount: Int
    ): String? {
        val serverKey = autoSwitchedFromKey ?: promptServerKey ?: return null
        return "$serverKey|$consecutiveCount"
    }

    fun isDismissed(eventKey: String?, dismissedKey: String?): Boolean {
        return eventKey != null && eventKey == dismissedKey
    }

    fun markDismissed(eventKey: String?) {
        if (eventKey != null) {
            _dismissedEventKey.value = eventKey
        }
    }

    fun clearIfEventGone(eventKey: String?) {
        if (eventKey == null && _dismissedEventKey.value != null) {
            _dismissedEventKey.value = null
        }
    }
}
