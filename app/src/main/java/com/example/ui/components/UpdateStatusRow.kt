package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.UpdateCheckState
import com.example.ui.theme.SpaceGroteskFontFamily

/**
 * Dòng trạng thái cập nhật thống nhất (chấm màu + chữ + hành động) cho Home, Settings, TV Settings.
 * Hiển thị đầy đủ trạng thái Có bản mới, Đang dùng bản mới nhất, Đang kiểm tra và Không kiểm tra được (kèm Thử lại).
 */
@Composable
fun UnifiedUpdateStatusRow(
    updateState: UpdateCheckState,
    currentVersionName: String,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    isTv: Boolean = false,
    tvScale: Float = 1f,
    onMoveLeftToCategory: (() -> Unit)? = null,
    statusTextTestTag: String? = null,
    rowTestTag: String? = null
) {
    val isAvailable = updateState is UpdateCheckState.UpdateAvailable
    val isFailed = updateState is UpdateCheckState.CheckFailed
    val isChecking = updateState is UpdateCheckState.Checking

    val dotColor = when (updateState) {
        is UpdateCheckState.UpdateAvailable -> PopupColors.Accent
        is UpdateCheckState.Checking -> PopupColors.Cyan
        is UpdateCheckState.CheckFailed -> PopupColors.Warn
        else -> PopupColors.Muted
    }
    val statusText = when (updateState) {
        is UpdateCheckState.UpdateAvailable -> stringResource(R.string.update_status_available, updateState.latestVersion)
        is UpdateCheckState.UpToDate -> stringResource(R.string.update_status_up_to_date_ver, updateState.currentVersion)
        is UpdateCheckState.Checking -> stringResource(R.string.update_status_checking)
        is UpdateCheckState.CheckFailed -> stringResource(R.string.update_status_failed)
        is UpdateCheckState.Idle -> stringResource(R.string.update_status_current_auto, currentVersionName)
    }
    val actionLabel = when (updateState) {
        is UpdateCheckState.UpdateAvailable -> stringResource(R.string.update_action_update)
        is UpdateCheckState.CheckFailed -> stringResource(R.string.update_action_retry)
        is UpdateCheckState.Checking -> null
        else -> stringResource(R.string.update_action_check_again)
    }

    val containerBg = when {
        isAvailable -> PopupColors.Selected
        isFailed -> PopupColors.Surface
        else -> PopupColors.Surface
    }
    val borderColor = when {
        isAvailable -> PopupColors.Accent.copy(alpha = 0.50f)
        isFailed -> PopupColors.Warn.copy(alpha = 0.45f)
        else -> PopupColors.Line
    }
    val statusColor = when {
        isAvailable -> PopupColors.Accent
        isFailed -> PopupColors.Warn
        isChecking -> PopupColors.Cyan
        else -> PopupColors.Muted
    }
    val actionBg = when {
        isAvailable -> PopupColors.Accent
        isFailed -> PopupColors.Warn.copy(alpha = 0.16f)
        else -> PopupColors.Surface2
    }
    val actionTextColor = when {
        isAvailable -> PopupColors.OnAccent
        isFailed -> PopupColors.Warn
        else -> PopupColors.Text
    }
    val actionBorderColor = when {
        isAvailable -> PopupColors.Accent
        isFailed -> PopupColors.Warn.copy(alpha = 0.50f)
        else -> PopupColors.Line
    }

    val scale = if (isTv) tvScale else 1f
    val corner = if (isTv) (14.dp * scale).coerceAtLeast(10.dp) else 10.dp
    val padH = if (isTv) (16.dp * scale).coerceAtLeast(12.dp) else 12.dp
    val padV = if (isTv) (12.dp * scale).coerceAtLeast(9.dp) else 10.dp
    val dotSize = if (isTv) (9.dp * scale).coerceAtLeast(7.dp) else 8.dp
    val titleFont = if (isTv) (16.5f * scale).coerceAtLeast(13.5f).sp else 14.sp
    val statusFont = if (isTv) (13.5f * scale).coerceAtLeast(11.5f).sp else 12.5.sp
    val actionFont = if (isTv) (13f * scale).coerceAtLeast(11f).sp else 12.sp
    val actionCorner = if (isTv) (9.dp * scale).coerceAtLeast(7.dp) else 8.dp
    val minRowHeight = if (isTv) (48.dp * scale).coerceAtLeast(42.dp) else 48.dp

    val accessibleDesc = buildString {
        if (!title.isNullOrBlank()) {
            append(title)
            append(": ")
        }
        append(statusText)
        if (!actionLabel.isNullOrBlank()) {
            append(" · ")
            append(actionLabel)
        }
    }

    val shape = RoundedCornerShape(corner)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = minRowHeight)
            .clip(shape)
            .background(containerBg, shape)
            .border(1.dp, borderColor, shape)
            .then(
                if (onMoveLeftToCategory != null) {
                    Modifier.onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                            onMoveLeftToCategory()
                            true
                        } else {
                            false
                        }
                    }
                } else {
                    Modifier
                }
            )
            .gamepadClickable(enabled = !isChecking, cornerRadius = corner, onClick = onActionClick)
            .padding(horizontal = padH, vertical = padV)
            .semantics(mergeDescendants = true) {
                contentDescription = accessibleDesc
            }
            .then(if (!rowTestTag.isNullOrBlank()) Modifier.testTag(rowTestTag) else Modifier),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (title != null) 3.dp else 0.dp)
        ) {
            if (!title.isNullOrBlank()) {
                Text(
                    text = title,
                    color = PopupColors.Text,
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = titleFont,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(dotSize)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(
                    text = statusText,
                    color = if (title == null && !isAvailable && !isFailed && !isChecking) PopupColors.Text else statusColor,
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = if (isAvailable || isFailed) FontWeight.Bold else FontWeight.Medium,
                    fontSize = statusFont,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (!statusTextTestTag.isNullOrBlank()) {
                        Modifier.testTag(statusTextTestTag)
                    } else {
                        Modifier
                    }
                )
            }
        }

        if (actionLabel != null) {
            val actionShape = RoundedCornerShape(actionCorner)
            Box(
                modifier = Modifier
                    .clip(actionShape)
                    .background(actionBg, actionShape)
                    .border(1.dp, actionBorderColor, actionShape)
                    .padding(
                        horizontal = if (isTv) (12.dp * scale).coerceAtLeast(9.dp) else 10.dp,
                        vertical = if (isTv) (7.dp * scale).coerceAtLeast(5.dp) else 6.dp
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = actionLabel,
                    color = actionTextColor,
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = actionFont,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Huy hiệu cập nhật gọn (chấm màu + chữ + hành động) cho thanh tiêu đề TV Home.
 */
@Composable
fun UnifiedUpdateBadgePill(
    latestVersion: String,
    tvScale: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val statusText = stringResource(R.string.update_status_available, latestVersion)
    val actionLabel = stringResource(R.string.update_action_update)
    val corner = (999.dp)
    val dotSize = (7.dp * tvScale).coerceAtLeast(6.dp)
    val padH = (12.dp * tvScale).coerceAtLeast(9.dp)
    val padV = (7.dp * tvScale).coerceAtLeast(5.dp)
    val fontSize = (13f * tvScale).coerceAtLeast(11f).sp
    val shape = RoundedCornerShape(corner)

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = (36.dp * tvScale).coerceAtLeast(32.dp))
            .clip(shape)
            .background(PopupColors.Selected, shape)
            .border(1.dp, PopupColors.Accent.copy(alpha = 0.55f), shape)
            .gamepadClickable(cornerRadius = corner, onClick = onClick)
            .padding(horizontal = padH, vertical = padV)
            .semantics(mergeDescendants = true) {
                contentDescription = "$statusText · $actionLabel"
            }
            .testTag("tv_home_update_badge"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((7.dp * tvScale).coerceAtLeast(5.dp))
    ) {
        Box(
            modifier = Modifier
                .size(dotSize)
                .clip(CircleShape)
                .background(PopupColors.Accent)
        )
        Text(
            text = statusText,
            color = PopupColors.Text,
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = fontSize,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = actionLabel,
            color = PopupColors.Accent,
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = fontSize,
            maxLines = 1,
            softWrap = false
        )
    }
}
