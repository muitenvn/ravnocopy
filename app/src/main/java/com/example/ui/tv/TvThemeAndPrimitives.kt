package com.example.ui.tv

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppConfig
import com.example.data.UpdateCheckState
import com.example.data.UpdateChecker
import com.example.ui.DashboardTab
import com.example.ui.components.GamepadUiNavigation
import com.example.ui.components.UnifiedUpdateBadgePill
import com.example.ui.components.gamepadClickable
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.vpn.NetworkMode
import com.example.vpn.VpnConnectionState
import kotlin.math.min

// Bảng màu tonal flat thống nhất cho TV (xem từ xa ~3m, tương phản cao, không glow/blur/bóng đổ)
internal val TvBg = Color(0xFF070B09)
internal val TvSurface = Color(0xFF0D1511)
internal val TvSurface2 = Color(0xFF142019)
internal val TvSel = Color(0xFF16352A)
internal val TvAccent = Color(0xFF27D884)
internal val TvCyan = Color(0xFF3FD8EE)
internal val TvWarn = Color(0xFFE3B341)
internal val TvDanger = Color(0xFFF0706B)
internal val TvDangerBg = Color(0xFF3A1A19)
internal val TvInk = Color(0xFFEAF3EE)
internal val TvMuted = Color(0xFF95AFA2)
internal val TvLine = Color(0xFF1D2B24)
internal val TvOnAccent = Color(0xFF04130B)

internal val TvKeyABg = Color(0xFF1D5E3F)
internal val TvKeyBBg = Color(0xFF6A2D2B)
internal val TvKeyXBg = Color(0xFF1F4F63)
internal val TvKeyYBg = Color(0xFF6B5618)

internal val TvFocusBorderWidth = 3.dp

enum class TvButtonVariant {
    DEFAULT,
    PRIMARY,
    DANGER
}

enum class TvPillTone {
    NEUTRAL,
    GREEN,
    CYAN,
    WARN
}

data class TvKeyHint(
    val badges: List<Pair<String, Color>>,
    val label: String
)

internal fun computeTvScale(maxWidth: Dp, maxHeight: Dp, fontScale: Float): Float {
    val wRatio = maxWidth.value / 1180f
    val hRatio = maxHeight.value / 664f
    val rawScale = min(wRatio, hRatio).coerceIn(0.55f, 0.88f)
    val safeFontDiv = fontScale.coerceIn(0.92f, 1.25f)
    return (rawScale / safeFontDiv).coerceIn(0.54f, 0.86f)
}

internal fun tvPingColor(pingMs: Int?): Color = when {
    pingMs == null || pingMs <= 0 -> TvMuted
    pingMs <= 75 -> TvAccent
    pingMs <= 140 -> TvCyan
    else -> TvWarn
}

@Composable
internal fun TvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    scale: Float = 1f,
    variant: TvButtonVariant = TvButtonVariant.DEFAULT,
    leadingText: String? = null,
    focusRequester: FocusRequester? = null,
    onStepHorizontalConsumed: ((Int) -> Boolean)? = null,
    onFocused: (() -> Unit)? = null,
    heightDp: Dp = (42.dp * scale).coerceAtLeast(36.dp)
) {
    var isFocused by remember { mutableStateOf(false) }
    val showFocus = isFocused && (GamepadUiNavigation.isGamepadModeActive || GamepadUiNavigation.keepFocusVisibleInTvMode)

    val bgColor = when (variant) {
        TvButtonVariant.PRIMARY -> TvAccent
        TvButtonVariant.DANGER -> if (showFocus) Color(0xFF4F2220) else TvDangerBg
        TvButtonVariant.DEFAULT -> if (showFocus) TvSel else TvSurface2
    }
    val fgColor = when (variant) {
        TvButtonVariant.PRIMARY -> TvOnAccent
        TvButtonVariant.DANGER -> TvDanger
        TvButtonVariant.DEFAULT -> if (showFocus) TvAccent else TvInk
    }
    val borderColor = when {
        showFocus && variant == TvButtonVariant.PRIMARY -> TvInk
        showFocus && variant == TvButtonVariant.DANGER -> TvDanger
        showFocus -> TvAccent
        variant == TvButtonVariant.DEFAULT -> TvLine
        else -> Color.Transparent
    }
    val borderWidth = if (showFocus) TvFocusBorderWidth else 1.dp
    val corner = (11.dp * scale).coerceAtLeast(8.dp)

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = heightDp)
            .clip(RoundedCornerShape(corner))
            .background(bgColor)
            .border(borderWidth, borderColor, RoundedCornerShape(corner))
            .onFocusChanged { state ->
                isFocused = state.isFocused
                if (state.isFocused) onFocused?.invoke()
            }
            .gamepadClickable(
                cornerRadius = corner,
                focusBorderColor = if (variant == TvButtonVariant.PRIMARY) TvInk else if (variant == TvButtonVariant.DANGER) TvDanger else TvAccent,
                focusRequester = focusRequester,
                onStepHorizontalConsumed = onStepHorizontalConsumed,
                onClick = onClick
            )
            .padding(
                horizontal = (16.dp * scale).coerceAtLeast(11.dp),
                vertical = (6.dp * scale).coerceAtLeast(5.dp)
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (!leadingText.isNullOrBlank()) {
            Text(
                text = leadingText,
                color = fgColor,
                fontSize = (14f * scale).coerceAtLeast(11.5f).sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(modifier = Modifier.width((7.dp * scale).coerceAtLeast(5.dp)))
        }
        Text(
            text = text,
            color = fgColor,
            fontFamily = SpaceGroteskFontFamily,
            fontSize = (14.5f * scale).coerceAtLeast(12f).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun TvChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    scale: Float = 1f,
    focusRequester: FocusRequester? = null,
    onStepHorizontalConsumed: ((Int) -> Boolean)? = null,
    onFocused: (() -> Unit)? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    val showFocus = isFocused && (GamepadUiNavigation.isGamepadModeActive || GamepadUiNavigation.keepFocusVisibleInTvMode)

    val bgColor = when {
        showFocus -> TvSel
        selected -> TvSel
        else -> TvSurface
    }
    val fgColor = when {
        showFocus -> TvInk
        selected -> TvAccent
        else -> TvMuted
    }
    val borderColor = when {
        showFocus -> TvAccent
        selected -> TvAccent.copy(alpha = 0.55f)
        else -> TvLine
    }
    val borderWidth = if (showFocus) TvFocusBorderWidth else 1.dp
    val heightDp = (34.dp * scale).coerceAtLeast(28.dp)

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = heightDp)
            .clip(CircleShape)
            .background(bgColor)
            .border(borderWidth, borderColor, CircleShape)
            .onFocusChanged { state ->
                isFocused = state.isFocused
                if (state.isFocused) onFocused?.invoke()
            }
            .gamepadClickable(
                cornerRadius = 99.dp,
                focusBorderColor = TvAccent,
                focusRequester = focusRequester,
                onStepHorizontalConsumed = onStepHorizontalConsumed,
                onClick = onClick
            )
            .padding(
                horizontal = (13.dp * scale).coerceAtLeast(10.dp),
                vertical = (4.dp * scale).coerceAtLeast(3.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = fgColor,
            fontFamily = SpaceGroteskFontFamily,
            fontSize = (13f * scale).coerceAtLeast(11f).sp,
            fontWeight = if (selected || showFocus) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun TvPill(
    text: String,
    modifier: Modifier = Modifier,
    scale: Float = 1f,
    tone: TvPillTone = TvPillTone.NEUTRAL,
    onClick: (() -> Unit)? = null
) {
    val (bgColor, fgColor) = when (tone) {
        TvPillTone.GREEN -> Color(0xFF10301F) to TvAccent
        TvPillTone.CYAN -> Color(0xFF0E2A31) to TvCyan
        TvPillTone.WARN -> Color(0xFF33290C) to TvWarn
        TvPillTone.NEUTRAL -> TvSurface2 to TvMuted
    }
    val minH = (26.dp * scale).coerceAtLeast(22.dp)

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = minH)
            .clip(CircleShape)
            .background(bgColor)
            .then(
                if (onClick != null) {
                    Modifier.gamepadClickable(cornerRadius = 99.dp, focusBorderColor = TvAccent, onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(
                horizontal = (10.dp * scale).coerceAtLeast(8.dp),
                vertical = (3.dp * scale).coerceAtLeast(2.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = fgColor,
            fontFamily = SpaceGroteskFontFamily,
            fontSize = (12f * scale).coerceAtLeast(10.5f).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun TvSwitch(
    checked: Boolean,
    scale: Float = 1f,
    modifier: Modifier = Modifier
) {
    val trackW = (44.dp * scale).coerceAtLeast(36.dp)
    val trackH = (25.dp * scale).coerceAtLeast(20.dp)
    val knobSize = (19.dp * scale).coerceAtLeast(15.dp)
    val pad = (3.dp * scale).coerceAtLeast(2.dp)

    Box(
        modifier = modifier
            .size(width = trackW, height = trackH)
            .clip(CircleShape)
            .background(if (checked) TvAccent else Color(0xFF243029))
            .padding(horizontal = pad),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .size(knobSize)
                .clip(CircleShape)
                .background(if (checked) TvOnAccent else Color(0xFF8AA096))
        )
    }
}

@Composable
internal fun TvSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    scale: Float = 1f,
    containerColor: Color = TvSurface,
    focusableItems: Boolean = true
) {
    val corner = (10.dp * scale).coerceAtLeast(7.dp)
    val itemCorner = (8.dp * scale).coerceAtLeast(6.dp)
    val itemMinH = (30.dp * scale).coerceAtLeast(26.dp)

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .background(containerColor)
            .border(1.dp, TvLine, RoundedCornerShape(corner))
            .padding((3.dp * scale).coerceAtLeast(2.dp)),
        horizontalArrangement = Arrangement.spacedBy((3.dp * scale).coerceAtLeast(2.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            var isFocused by remember { mutableStateOf(false) }
            val showFocus = focusableItems && isFocused &&
                (GamepadUiNavigation.isGamepadModeActive || GamepadUiNavigation.keepFocusVisibleInTvMode)

            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = itemMinH)
                    .clip(RoundedCornerShape(itemCorner))
                    .background(if (selected) TvSel else Color.Transparent)
                    .then(
                        if (showFocus) {
                            Modifier.border(2.5.dp, TvAccent, RoundedCornerShape(itemCorner))
                        } else {
                            Modifier
                        }
                    )
                    .then(
                        if (focusableItems) {
                            Modifier
                                .onFocusChanged { isFocused = it.isFocused }
                                .gamepadClickable(
                                    cornerRadius = itemCorner,
                                    focusBorderColor = TvAccent,
                                    onStepHorizontalConsumed = { dir ->
                                        val next = (selectedIndex + dir).coerceIn(0, options.lastIndex)
                                        if (next != selectedIndex) {
                                            onSelect(next)
                                            true
                                        } else {
                                            false
                                        }
                                    },
                                    onClick = { onSelect(idx) }
                                )
                        } else {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSelect(idx) }
                            )
                        }
                    )
                    .padding(
                        horizontal = (12.dp * scale).coerceAtLeast(9.dp),
                        vertical = (4.dp * scale).coerceAtLeast(2.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = if (selected || showFocus) TvAccent else TvMuted,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (13f * scale).coerceAtLeast(10.5f).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Thanh tiêu đề + MỘT dải trạng thái thống nhất ở góc phải cho toàn bộ màn hình TV:
 * - Trái: Tiêu đề màn hình (+ tùy chọn phụ nhỏ nếu màn cần).
 * - Phải: 1 dải trạng thái gọn (Sẵn sàng/Mạng, máy chủ + ping, Bypass, 2 nút nhỏ Tay cầm & Điện thoại).
 */
@Composable
internal fun TvTopStatusHeader(
    title: String,
    vpnState: VpnConnectionState,
    measuredPingMs: Int?,
    isPhonePadConnected: Boolean,
    availableUpdate: UpdateCheckState.UpdateAvailable?,
    scale: Float,
    onOpenServers: () -> Unit,
    onToggleBypass: () -> Unit,
    onOpenRemotePad: () -> Unit,
    onRequestSwitchToPhoneUi: () -> Unit,
    modifier: Modifier = Modifier
) {
    val stripCorner = (12.dp * scale).coerceAtLeast(9.dp)
    val itemCorner = (9.dp * scale).coerceAtLeast(7.dp)
    val isVpnActive = vpnState.mode != NetworkMode.DISCONNECTED

    val statusDotColor = when (vpnState.mode) {
        NetworkMode.DIRECT_NETWORK -> TvCyan
        NetworkMode.VPN_JAPAN -> TvAccent
        NetworkMode.DISCONNECTED -> TvAccent
    }
    val statusLabel = when (vpnState.mode) {
        NetworkMode.DIRECT_NETWORK -> stringResource(R.string.tv_status_direct)
        NetworkMode.VPN_JAPAN -> stringResource(R.string.tv_status_vpn_on)
        NetworkMode.DISCONNECTED -> stringResource(R.string.tv_status_ready)
    }
    val bypassLabel = if (isVpnActive) {
        stringResource(R.string.tv_status_bypass_on)
    } else {
        stringResource(R.string.tv_status_bypass_off)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("tv_top_status_header"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = TvInk,
            fontFamily = SpaceGroteskFontFamily,
            fontSize = (24f * scale).coerceAtLeast(18f).sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )

        Spacer(modifier = Modifier.width((12.dp * scale).coerceAtLeast(8.dp)))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp))
        ) {
            if (availableUpdate != null) {
                UnifiedUpdateBadgePill(
                    latestVersion = availableUpdate.latestVersion,
                    tvScale = scale,
                    onClick = { UpdateChecker.openUpdateDialog() }
                )
            }

            // MỘT dải trạng thái thống nhất ở góc phải
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(stripCorner))
                    .background(TvSurface)
                    .border(1.dp, TvLine, RoundedCornerShape(stripCorner))
                    .padding(
                        horizontal = (6.dp * scale).coerceAtLeast(4.dp),
                        vertical = (4.dp * scale).coerceAtLeast(3.dp)
                    )
                    .testTag("tv_unified_status_strip"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((5.dp * scale).coerceAtLeast(4.dp))
            ) {
                // 1. Trạng thái mạng + máy chủ + ping (bấm đi tới tab Máy chủ)
                var netFocused by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(itemCorner))
                        .background(if (netFocused) TvSel else Color.Transparent)
                        .onFocusChanged { netFocused = it.isFocused }
                        .gamepadClickable(
                            cornerRadius = itemCorner,
                            focusBorderColor = TvAccent,
                            onClick = onOpenServers
                        )
                        .padding(
                            horizontal = (9.dp * scale).coerceAtLeast(7.dp),
                            vertical = (5.dp * scale).coerceAtLeast(4.dp)
                        )
                        .testTag("tv_status_strip_server_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp))
                ) {
                    Box(
                        modifier = Modifier
                            .size((8.dp * scale).coerceAtLeast(6.dp))
                            .clip(CircleShape)
                            .background(statusDotColor)
                    )
                    Text(
                        text = statusLabel,
                        color = if (isVpnActive) TvAccent else TvInk,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = (12.5f * scale).coerceAtLeast(10.5f).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = "·",
                        color = TvMuted,
                        fontSize = (12f * scale).coerceAtLeast(10f).sp
                    )
                    Text(
                        text = vpnState.currentServer.name,
                        color = TvInk,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = (12.5f * scale).coerceAtLeast(10.5f).sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (measuredPingMs != null && measuredPingMs > 0) {
                        Text(
                            text = "${measuredPingMs}ms",
                            color = tvPingColor(measuredPingMs),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = (12f * scale).coerceAtLeast(10.5f).sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1
                        )
                    }
                }

                // Đường chia mảnh
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height((18.dp * scale).coerceAtLeast(14.dp))
                        .background(TvLine)
                )

                // 2. Chế độ Bypass (bật/tắt nhanh)
                var bypassFocused by remember { mutableStateOf(false) }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(itemCorner))
                        .background(
                            when {
                                bypassFocused -> TvSel
                                isVpnActive -> Color(0xFF10301F)
                                else -> TvSurface2
                            }
                        )
                        .onFocusChanged { bypassFocused = it.isFocused }
                        .gamepadClickable(
                            cornerRadius = itemCorner,
                            focusBorderColor = TvAccent,
                            onClick = onToggleBypass
                        )
                        .padding(
                            horizontal = (9.dp * scale).coerceAtLeast(7.dp),
                            vertical = (5.dp * scale).coerceAtLeast(4.dp)
                        )
                        .testTag("tv_status_strip_bypass_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = bypassLabel,
                        color = if (isVpnActive || bypassFocused) TvAccent else TvMuted,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = (12f * scale).coerceAtLeast(10.5f).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }

                // Đường chia mảnh
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height((18.dp * scale).coerceAtLeast(14.dp))
                        .background(TvLine)
                )

                // 3. Nút nhỏ Tay cầm (Ravno Pad)
                TvHeaderCompactIconButton(
                    icon = Icons.Default.Smartphone,
                    label = stringResource(R.string.tv_header_pad),
                    accentTint = if (isPhonePadConnected) TvAccent else TvInk,
                    highlightBg = isPhonePadConnected,
                    scale = scale,
                    corner = itemCorner,
                    onClick = onOpenRemotePad,
                    testTag = "tv_home_remote_pad_pill"
                )

                // 4. Nút nhỏ Giao diện Điện thoại (luôn qua hộp thoại xác nhận)
                TvHeaderCompactIconButton(
                    icon = Icons.Default.PhoneAndroid,
                    label = stringResource(R.string.tv_header_phone_ui),
                    accentTint = TvCyan,
                    highlightBg = false,
                    scale = scale,
                    corner = itemCorner,
                    onClick = onRequestSwitchToPhoneUi,
                    testTag = "tv_home_switch_phone_ui_pill"
                )
            }
        }
    }
}

@Composable
private fun TvHeaderCompactIconButton(
    icon: ImageVector,
    label: String,
    accentTint: Color,
    highlightBg: Boolean,
    scale: Float,
    corner: Dp,
    onClick: () -> Unit,
    testTag: String
) {
    var isFocused by remember { mutableStateOf(false) }
    val showFocus = isFocused && (GamepadUiNavigation.isGamepadModeActive || GamepadUiNavigation.keepFocusVisibleInTvMode)

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(corner))
            .background(
                when {
                    showFocus -> TvSel
                    highlightBg -> Color(0xFF10301F)
                    else -> TvSurface2
                }
            )
            .onFocusChanged { isFocused = it.isFocused }
            .gamepadClickable(
                cornerRadius = corner,
                focusBorderColor = TvAccent,
                onClick = onClick
            )
            .padding(
                horizontal = (9.dp * scale).coerceAtLeast(7.dp),
                vertical = (5.dp * scale).coerceAtLeast(4.dp)
            )
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((5.dp * scale).coerceAtLeast(4.dp))
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (showFocus) TvAccent else accentTint,
            modifier = Modifier.size((15.dp * scale).coerceAtLeast(13.dp))
        )
        Text(
            text = label,
            color = if (showFocus) TvInk else accentTint,
            fontFamily = SpaceGroteskFontFamily,
            fontSize = (12f * scale).coerceAtLeast(10.5f).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
internal fun TvLeftNavigationRail(
    currentTab: DashboardTab,
    config: AppConfig,
    vpnState: VpnConnectionState,
    measuredPingMs: Int?,
    scale: Float,
    activeRailFocusRequester: FocusRequester?,
    onSelectTab: (DashboardTab) -> Unit,
    onMoveRightIntoTab: (() -> Unit)? = null,
    onRailFocusChanged: ((Boolean) -> Unit)? = null,
    onRequestSwitchToPhoneUi: () -> Unit,
    onVpnChipClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val railWidth = (176.dp * scale).coerceIn(132.dp, 204.dp)
    val navItems: List<Triple<DashboardTab, ImageVector, String>> = listOf(
        Triple(DashboardTab.HOME, Icons.Default.Home, stringResource(R.string.tab_home)),
        Triple(DashboardTab.LIBRARY, Icons.Default.SportsEsports, stringResource(R.string.tab_library)),
        Triple(DashboardTab.SERVERS, Icons.Default.Dns, stringResource(R.string.tab_servers)),
        Triple(DashboardTab.SETTINGS, Icons.Default.Tune, stringResource(R.string.tab_settings))
    )

    Column(
        modifier = modifier
            .width(railWidth)
            .fillMaxHeight()
            .onFocusChanged { state -> onRailFocusChanged?.invoke(state.hasFocus) }
            .testTag("tv_left_navigation_rail"),
        verticalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp))
    ) {
        // Brand Header (.brand)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = (12.dp * scale).coerceAtLeast(8.dp)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((9.dp * scale).coerceAtLeast(6.dp))
        ) {
            Image(
                painter = painterResource(id = R.drawable.cloudplay_launcher_icon_1791392788421),
                contentDescription = stringResource(R.string.app_name),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size((30.dp * scale).coerceAtLeast(24.dp))
                    .clip(RoundedCornerShape((8.dp * scale).coerceAtLeast(6.dp)))
                    .border(1.dp, TvLine, RoundedCornerShape((8.dp * scale).coerceAtLeast(6.dp)))
            )
            Text(
                text = stringResource(R.string.app_name),
                color = TvInk,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = (18f * scale).coerceAtLeast(14.5f).sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // 4 Navigation Items: mục đang ở có nền xanh đậm (TvSel), mục đang chọn có viền xanh dày
        navItems.forEach { (tab, icon, label) ->
            val isCurrent = currentTab == tab
            var isFocused by remember { mutableStateOf(false) }
            val showFocus = isFocused && (GamepadUiNavigation.isGamepadModeActive || GamepadUiNavigation.keepFocusVisibleInTvMode)
            val itemCorner = (11.dp * scale).coerceAtLeast(8.dp)
            val itemShape = RoundedCornerShape(itemCorner)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = (44.dp * scale).coerceAtLeast(36.dp))
                    .clip(itemShape)
                    .background(
                        when {
                            isCurrent -> TvSel
                            showFocus -> TvSurface2
                            else -> Color.Transparent
                        }
                    )
                    .border(
                        width = if (showFocus) TvFocusBorderWidth else if (isCurrent) 1.dp else 0.dp,
                        color = when {
                            showFocus -> TvAccent
                            isCurrent -> TvAccent.copy(alpha = 0.45f)
                            else -> Color.Transparent
                        },
                        shape = itemShape
                    )
                    .onFocusChanged { isFocused = it.isFocused }
                    .gamepadClickable(
                        cornerRadius = itemCorner,
                        focusBorderColor = TvAccent,
                        focusRequester = if (isCurrent) activeRailFocusRequester else null,
                        onStepHorizontalConsumed = { dir ->
                            if (dir > 0 && onMoveRightIntoTab != null) {
                                if (tab != currentTab) {
                                    onSelectTab(tab)
                                } else {
                                    onMoveRightIntoTab()
                                }
                                true
                            } else {
                                false
                            }
                        },
                        onClick = { onSelectTab(tab) }
                    )
                    .padding(
                        horizontal = (11.dp * scale).coerceAtLeast(8.dp),
                        vertical = (7.dp * scale).coerceAtLeast(5.dp)
                    )
                    .testTag("tv_nav_tab_${tab.name.lowercase()}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((9.dp * scale).coerceAtLeast(6.dp))
            ) {
                Box(
                    modifier = Modifier
                        .width((3.dp * scale).coerceAtLeast(2.5.dp))
                        .height((18.dp * scale).coerceAtLeast(14.dp))
                        .clip(CircleShape)
                        .background(if (isCurrent) TvAccent else Color.Transparent)
                )
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (isCurrent || showFocus) TvAccent else TvMuted,
                    modifier = Modifier.size((18.dp * scale).coerceAtLeast(15.dp))
                )
                Text(
                    text = label,
                    color = if (isCurrent || showFocus) TvInk else TvMuted,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (15f * scale).coerceAtLeast(12.5f).sp,
                    fontWeight = if (isCurrent || showFocus) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // Nút chuyển sang Giao diện Điện thoại (luôn qua xác nhận an toàn)
        val switchCorner = (10.dp * scale).coerceAtLeast(8.dp)
        var switchFocused by remember { mutableStateOf(false) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = (36.dp * scale).coerceAtLeast(30.dp))
                .clip(RoundedCornerShape(switchCorner))
                .background(if (switchFocused) TvSel else TvSurface2)
                .border(
                    width = if (switchFocused) TvFocusBorderWidth else 1.dp,
                    color = if (switchFocused) TvAccent else TvLine,
                    shape = RoundedCornerShape(switchCorner)
                )
                .onFocusChanged { switchFocused = it.isFocused }
                .gamepadClickable(
                    cornerRadius = switchCorner,
                    focusBorderColor = TvAccent,
                    onStepHorizontalConsumed = { dir ->
                        if (dir > 0 && onMoveRightIntoTab != null) {
                            onMoveRightIntoTab()
                            true
                        } else {
                            false
                        }
                    },
                    onClick = onRequestSwitchToPhoneUi
                )
                .padding(
                    horizontal = (11.dp * scale).coerceAtLeast(8.dp),
                    vertical = (6.dp * scale).coerceAtLeast(4.dp)
                )
                .testTag("tv_rail_switch_phone_ui_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((7.dp * scale).coerceAtLeast(5.dp))
        ) {
            Icon(
                imageVector = Icons.Default.PhoneAndroid,
                contentDescription = stringResource(R.string.tv_rail_phone_ui),
                tint = TvCyan,
                modifier = Modifier.size((15.dp * scale).coerceAtLeast(13.dp))
            )
            Text(
                text = stringResource(R.string.tv_rail_phone_ui),
                color = TvCyan,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = (12.5f * scale).coerceAtLeast(10.5f).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Bottom VPN / Server Status Chip
        val isVpnActive = vpnState.mode != NetworkMode.DISCONNECTED
        val dotColor = when (vpnState.mode) {
            NetworkMode.DIRECT_NETWORK -> TvCyan
            NetworkMode.VPN_JAPAN -> TvAccent
            NetworkMode.DISCONNECTED -> TvAccent
        }
        val statusText = when (vpnState.mode) {
            NetworkMode.DIRECT_NETWORK -> stringResource(R.string.tv_status_direct)
            NetworkMode.VPN_JAPAN -> stringResource(R.string.tv_status_vpn_on)
            NetworkMode.DISCONNECTED -> stringResource(R.string.tv_status_ready)
        }
        val pingSuffix = if (measuredPingMs != null && measuredPingMs > 0) " · ${measuredPingMs}ms" else ""
        val chipCorner = (10.dp * scale).coerceAtLeast(8.dp)
        var chipFocused by remember { mutableStateOf(false) }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(chipCorner))
                .background(if (chipFocused) TvSel else TvSurface)
                .border(
                    width = if (chipFocused) TvFocusBorderWidth else 1.dp,
                    color = if (chipFocused) TvAccent else TvLine,
                    shape = RoundedCornerShape(chipCorner)
                )
                .onFocusChanged { chipFocused = it.isFocused }
                .gamepadClickable(
                    cornerRadius = chipCorner,
                    focusBorderColor = TvAccent,
                    onStepHorizontalConsumed = { dir ->
                        if (dir > 0 && onMoveRightIntoTab != null) {
                            onMoveRightIntoTab()
                            true
                        } else {
                            false
                        }
                    },
                    onClick = onVpnChipClick
                )
                .padding(
                    horizontal = (10.dp * scale).coerceAtLeast(8.dp),
                    vertical = (8.dp * scale).coerceAtLeast(6.dp)
                )
                .testTag("tv_rail_vpn_chip"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((7.dp * scale).coerceAtLeast(5.dp))
        ) {
            Box(
                modifier = Modifier
                    .size((8.dp * scale).coerceAtLeast(6.dp))
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = vpnState.currentServer.name,
                    color = TvInk,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (12.5f * scale).coerceAtLeast(11f).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$statusText$pingSuffix",
                    color = if (isVpnActive) TvAccent else TvMuted,
                    fontSize = (11.5f * scale).coerceAtLeast(10f).sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun TvBottomKeyHintBar(
    hints: List<TvKeyHint>,
    scale: Float,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height((28.dp * scale).coerceAtLeast(22.dp))
            .testTag("tv_bottom_key_hint_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((16.dp * scale).coerceAtLeast(10.dp))
    ) {
        hints.forEach { hint ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((3.dp * scale).coerceAtLeast(2.dp))
                ) {
                    hint.badges.forEach { (badgeText, badgeBg) ->
                        Box(
                            modifier = Modifier
                                .defaultMinSize(
                                    minWidth = (20.dp * scale).coerceAtLeast(17.dp),
                                    minHeight = (20.dp * scale).coerceAtLeast(17.dp)
                                )
                                .clip(CircleShape)
                                .background(badgeBg)
                                .padding(horizontal = (5.dp * scale).coerceAtLeast(3.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = badgeText,
                                color = TvInk,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = (11f * scale).coerceAtLeast(9.5f).sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1
                            )
                        }
                    }
                }
                Text(
                    text = hint.label,
                    color = TvMuted,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (12.5f * scale).coerceAtLeast(10.5f).sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
