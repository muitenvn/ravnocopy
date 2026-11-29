package com.example.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.cloudplay.RemotePadTvServer
import com.example.cloudplay.TvPadTransportMode
import com.example.cloudplay.TvRemotePadServerState
import com.example.cloudplay.TvRemoteRelayStatus
import com.example.data.AppConfig
import com.example.ui.components.AdaptiveConfirmPopupDialog
import com.example.ui.components.AdaptivePopupFrame
import com.example.ui.components.AdaptivePopupScope
import com.example.ui.components.NoticeCenter
import com.example.ui.components.PopupButton
import com.example.ui.components.PopupButtonVariant
import com.example.ui.components.PopupColors
import com.example.ui.components.PopupHintBar
import com.example.ui.components.PopupTitle
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import com.muitenvn.cloudplay.protocol.TvServiceStatus

/**
 * Màn hình TV "Dùng điện thoại làm tay cầm" đồng bộ khung AdaptivePopupFrame + PopupButton:
 * - Ưu tiên hiển thị MÃ GHÉP ĐÔI 4 SỐ to rõ ở chính giữa, đọc được từ xa trên TV không cần cuộn.
 * - Hướng dẫn 3 bước thu gọn thành hàng chip nhỏ gọn ở dưới, có thể bấm mở rộng chi tiết khi cần.
 * - Chip tên TV và địa chỉ IP tự động co giãn / xuống dòng (FlowRow), không bao giờ bị cắt chữ.
 * - Màn "Điện thoại đã sẵn sàng" gọn gàng, hỗ trợ Thử rung, Ngắt kết nối, Quên thiết bị, Đóng bằng D-Pad/A/B.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TvRemotePadDialog(
    config: AppConfig,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val serverState by RemotePadTvServer.state.collectAsState()
    val defaultFocusRequester = remember { FocusRequester() }
    var showRemoteMode by rememberSaveable { mutableStateOf(serverState.remoteRelayEnabled) }
    var showEnableRemoteConfirmDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        RemotePadTvServer.onPairingScreenOpened(context)
    }

    LaunchedEffect(serverState.remoteRelayEnabled) {
        if (!serverState.remoteRelayEnabled) {
            showRemoteMode = false
        }
    }

    AdaptivePopupFrame(
        onDismissRequest = onDismiss,
        dialogTestTag = "tv_remote_pad_dialog",
        defaultFocusRequester = defaultFocusRequester,
        wideWidthFraction = 0.94f,
        portraitWidthFraction = 0.94f,
        wideMaxHeightFraction = 0.94f,
        portraitMaxHeightFraction = 0.92f,
        containerColor = PopupColors.Surface,
        borderColor = PopupColors.Line,
        scrimColor = PopupColors.Scrim,
        onBackPress = onDismiss
    ) {
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val scale = computeTvScale(winW, winH, fontScale)
        val cardCorner = (16.dp * scale).coerceAtLeast(12.dp)

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // 1. Thanh đầu trang: Tiêu đề + Chip Tên TV & Địa chỉ IP tự xuống dòng không cắt chữ
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp))
            ) {
                PopupTitle(
                    text = stringResource(R.string.tv_pad_dlg_title),
                    maxLines = 2
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp)),
                    verticalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp))
                ) {
                    val tvName = serverState.tvDisplayName.ifBlank { "Ravno TV" }
                    val ipLabel = serverState.localIpAddress.ifBlank { "Wi-Fi / LAN" }
                    TvFlexibleInfoChip(
                        leadingDotColor = PopupColors.Accent,
                        text = tvName,
                        scale = scale
                    )
                    TvFlexibleInfoChip(
                        leadingDotColor = PopupColors.Cyan,
                        text = "IP: $ipLabel",
                        scale = scale
                    )
                }
            }

            // 2. Thân chính: Chờ ghép đôi (Mã 4 số to chính giữa) hoặc Điện thoại đã sẵn sàng
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                if (serverState.status == TvServiceStatus.HAS_CONTROLLER && serverState.connectedDeviceName.isNotBlank()) {
                    TvRemotePadConnectedBody(
                        serverState = serverState,
                        scale = scale,
                        cardCorner = cardCorner,
                        defaultFocusRequester = defaultFocusRequester,
                        onTestRumble = {
                            val sent = RemotePadTvServer.sendRumbleToPhone()
                            if (sent) {
                                NoticeCenter.success(context.getString(R.string.notice_rumble_sent_phone))
                            } else {
                                NoticeCenter.error(context.getString(R.string.notice_rumble_send_failed))
                            }
                        },
                        onDisconnect = {
                            RemotePadTvServer.disconnectActivePhone()
                        },
                        onForgetDevice = {
                            RemotePadTvServer.forgetDevice(serverState.connectedDeviceId)
                            NoticeCenter.success(context.getString(R.string.notice_device_forgotten))
                        },
                        onClose = onDismiss
                    )
                } else {
                    TvRemotePadPairingBody(
                        config = config,
                        serverState = serverState,
                        showRemoteMode = showRemoteMode && serverState.remoteRelayEnabled,
                        scale = scale,
                        cardCorner = cardCorner,
                        defaultFocusRequester = defaultFocusRequester,
                        onSelectLanMode = { showRemoteMode = false },
                        onSelectRemoteMode = {
                            if (serverState.remoteRelayEnabled) {
                                showRemoteMode = true
                            } else {
                                showEnableRemoteConfirmDialog = true
                            }
                        },
                        onRegeneratePin = { RemotePadTvServer.regeneratePin() },
                        onRegenerateRemoteCode = { RemotePadTvServer.regenerateRemoteCode() },
                        onDisableRemoteMode = {
                            RemotePadTvServer.disableRemoteRelay()
                            showRemoteMode = false
                        },
                        onForgetAllRemembered = {
                            RemotePadTvServer.forgetDevice(null)
                            NoticeCenter.success(context.getString(R.string.notice_all_phones_forgotten))
                        },
                        onClose = onDismiss
                    )
                }
            }

            // 3. Thanh gợi ý phím dưới cùng
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(gapSmall)
            ) {
                val bottomNotice = when {
                    serverState.status == TvServiceStatus.HAS_CONTROLLER ->
                        stringResource(R.string.remote_pad_bottom_connected)
                    showRemoteMode && serverState.remoteRelayEnabled ->
                        stringResource(R.string.remote_pad_bottom_notice_remote)
                    else ->
                        stringResource(R.string.remote_pad_bottom_pairing)
                }
                Text(
                    text = bottomNotice,
                    color = PopupColors.Muted,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (12f * scale).coerceAtLeast(10f).sp
                )
                PopupHintBar()
            }
        }
    }

    if (showEnableRemoteConfirmDialog) {
        AdaptiveConfirmPopupDialog(
            title = stringResource(R.string.remote_pad_confirm_title),
            message = stringResource(R.string.remote_pad_confirm_desc),
            confirmText = stringResource(R.string.remote_pad_confirm_enable),
            dismissText = stringResource(R.string.remote_pad_confirm_cancel),
            onConfirm = {
                showEnableRemoteConfirmDialog = false
                RemotePadTvServer.enableRemoteRelay(context)
                showRemoteMode = true
            },
            onDismiss = { showEnableRemoteConfirmDialog = false },
            dialogTestTag = "tv_dialog_enable_remote_pad",
            confirmButtonTestTag = "tv_dialog_enable_remote_pad_confirm_btn",
            dismissButtonTestTag = "tv_dialog_enable_remote_pad_cancel_btn",
            confirmVariant = PopupButtonVariant.PRIMARY,
            defaultFocusOnDismiss = true
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdaptivePopupScope.TvRemotePadPairingBody(
    config: AppConfig,
    serverState: TvRemotePadServerState,
    showRemoteMode: Boolean,
    scale: Float,
    cardCorner: Dp,
    defaultFocusRequester: FocusRequester,
    onSelectLanMode: () -> Unit,
    onSelectRemoteMode: () -> Unit,
    onRegeneratePin: () -> Unit,
    onRegenerateRemoteCode: () -> Unit,
    onDisableRemoteMode: () -> Unit,
    onForgetAllRemembered: () -> Unit,
    onClose: () -> Unit
) {
    var showExpandedGuide by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy((12.dp * scale).coerceAtLeast(8.dp), Alignment.CenterVertically)
    ) {
        // Thanh chuyển chế độ ngay tại màn hình mã: Cùng Wi-Fi (LAN) <-> Khác Wi-Fi (Nâng cao)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp), Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tv_remote_pad_mode_switcher")
        ) {
            TvChip(
                text = stringResource(R.string.remote_pad_tab_lan),
                selected = !showRemoteMode,
                scale = scale * 0.95f,
                onClick = onSelectLanMode,
                modifier = Modifier.testTag("tv_remote_pad_tab_lan")
            )
            TvChip(
                text = stringResource(R.string.remote_pad_tab_remote),
                selected = showRemoteMode,
                scale = scale * 0.95f,
                onClick = onSelectRemoteMode,
                modifier = Modifier.testTag("tv_remote_pad_tab_remote")
            )
        }

        if (showRemoteMode) {
            Text(
                text = stringResource(R.string.remote_pad_enter_code_prompt),
                color = PopupColors.Muted,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = (15f * scale).coerceAtLeast(12f).sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )

            val isRemoteLocked = serverState.remoteLockoutRemainingSec > 0 ||
                serverState.remoteRelayStatus == TvRemoteRelayStatus.LOCKED_OUT
            val rawCode = serverState.remotePairingCode.ifBlank { "----- -----" }
            val parts = rawCode.split("-", " ").filter { it.isNotBlank() }
            val leftPart = if (isRemoteLocked) "–––––" else parts.getOrElse(0) { "-----" }
            val rightPart = if (isRemoteLocked) "–––––" else parts.getOrElse(1) { "-----" }
            val codeBorder = when {
                isRemoteLocked || serverState.remoteRelayStatus == TvRemoteRelayStatus.ERROR -> PopupColors.Danger
                serverState.remoteRelayStatus == TvRemoteRelayStatus.READY -> PopupColors.Cyan
                else -> PopupColors.Line
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy((10.dp * scale).coerceAtLeast(8.dp)),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.testTag("tv_remote_pad_10digit_code_box")
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(cardCorner))
                        .background(PopupColors.Surface2)
                        .border(1.5.dp, codeBorder, RoundedCornerShape(cardCorner))
                        .padding(
                            horizontal = (22.dp * scale).coerceAtLeast(14.dp),
                            vertical = (16.dp * scale).coerceAtLeast(12.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$leftPart – $rightPart",
                        color = if (isRemoteLocked) PopupColors.Muted else PopupColors.Text,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = (36f * scale).coerceAtLeast(21f).sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (2.0f * scale).sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            val remoteStatusDot = when (serverState.remoteRelayStatus) {
                TvRemoteRelayStatus.READY -> PopupColors.Cyan
                TvRemoteRelayStatus.CONNECTED -> PopupColors.Accent
                TvRemoteRelayStatus.CONNECTING -> PopupColors.Warn
                TvRemoteRelayStatus.LOCKED_OUT, TvRemoteRelayStatus.ERROR -> PopupColors.Danger
                TvRemoteRelayStatus.OFF -> PopupColors.Muted
            }
            val remoteStatusText = when (serverState.remoteRelayStatus) {
                TvRemoteRelayStatus.CONNECTING -> stringResource(R.string.remote_pad_status_connecting)
                TvRemoteRelayStatus.READY -> stringResource(R.string.remote_pad_status_ready)
                TvRemoteRelayStatus.CONNECTED -> stringResource(R.string.remote_pad_status_connected, serverState.connectedDeviceName)
                TvRemoteRelayStatus.ERROR -> stringResource(R.string.remote_pad_status_error)
                TvRemoteRelayStatus.LOCKED_OUT -> {
                    val mins = serverState.remoteLockoutRemainingSec / 60
                    val secs = serverState.remoteLockoutRemainingSec % 60
                    stringResource(R.string.remote_pad_status_locked, "%d:%02d".format(mins, secs))
                }
                TvRemoteRelayStatus.OFF -> stringResource(R.string.remote_pad_status_connecting)
            }

            TvFlexibleInfoChip(
                leadingDotColor = remoteStatusDot,
                text = remoteStatusText,
                textColor = if (remoteStatusDot == PopupColors.Cyan || remoteStatusDot == PopupColors.Accent) PopupColors.Text else remoteStatusDot,
                scale = scale
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy((10.dp * scale).coerceAtLeast(8.dp), Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp)),
                modifier = Modifier.fillMaxWidth()
            ) {
                PopupButton(
                    text = stringResource(R.string.remote_pad_btn_new_code),
                    onClick = onRegenerateRemoteCode,
                    variant = PopupButtonVariant.PRIMARY,
                    focusRequester = defaultFocusRequester,
                    testTag = "tv_remote_pad_regenerate_remote_btn",
                    modifier = Modifier.widthIn(min = (132.dp * scale).coerceAtLeast(100.dp))
                )
                PopupButton(
                    text = stringResource(R.string.remote_pad_btn_turn_off),
                    onClick = onDisableRemoteMode,
                    variant = PopupButtonVariant.DANGER,
                    testTag = "tv_remote_pad_disable_remote_btn",
                    modifier = Modifier.widthIn(min = (132.dp * scale).coerceAtLeast(100.dp))
                )
                PopupButton(
                    text = stringResource(R.string.tv_pad_dlg_close),
                    onClick = onClose,
                    variant = PopupButtonVariant.SECONDARY,
                    testTag = "tv_remote_pad_close_btn",
                    modifier = Modifier.widthIn(min = (120.dp * scale).coerceAtLeast(92.dp))
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp), Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp)),
                modifier = Modifier.fillMaxWidth()
            ) {
                TvStepCompactChip(
                    stepNumber = "1",
                    text = stringResource(R.string.tv_pad_dlg_step_open_pad),
                    scale = scale
                )
                TvStepCompactChip(
                    stepNumber = "2",
                    text = stringResource(R.string.remote_pad_step_2_remote),
                    scale = scale
                )
                TvStepCompactChip(
                    stepNumber = "3",
                    text = stringResource(R.string.remote_pad_step_3_remote),
                    scale = scale
                )
            }
            return@Column
        }

        Text(
            text = stringResource(R.string.tv_pad_dlg_enter_pin),
            color = PopupColors.Muted,
            fontFamily = SpaceGroteskFontFamily,
            fontSize = (15.5f * scale).coerceAtLeast(12.5f).sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )

        // 4 ô số PIN cực lớn ở vị trí trung tâm nổi bật nhất
        val digits = serverState.currentPin.padEnd(4, '0').take(4)
        val isLocked = serverState.lockoutRemainingSec > 0
        val hasFailedAttempts = serverState.failedPinAttempts > 0
        val boxW = (84.dp * scale).coerceAtLeast(58.dp)
        val boxH = (106.dp * scale).coerceAtLeast(74.dp)
        val boxCorner = (16.dp * scale).coerceAtLeast(12.dp)

        Row(
            horizontalArrangement = Arrangement.spacedBy((12.dp * scale).coerceAtLeast(8.dp)),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.testTag("tv_remote_pad_pin_boxes")
        ) {
            for (i in 0 until 4) {
                val borderColor = when {
                    isLocked -> PopupColors.Danger
                    hasFailedAttempts -> PopupColors.Warn
                    else -> PopupColors.Line
                }
                val digitColor = when {
                    isLocked -> Color(0xFF4D6156)
                    hasFailedAttempts -> PopupColors.Danger
                    else -> PopupColors.Text
                }
                Box(
                    modifier = Modifier
                        .size(width = boxW, height = boxH)
                        .clip(RoundedCornerShape(boxCorner))
                        .background(PopupColors.Surface2)
                        .border(1.5.dp, borderColor, RoundedCornerShape(boxCorner)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isLocked) "–" else digits[i].toString(),
                        color = digitColor,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = (54f * scale).coerceAtLeast(34f).sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }

        // Chip trạng thái chờ ngắn gọn ngay dưới mã PIN
        val versionNotice = when (serverState.versionMismatchResult) {
            com.muitenvn.cloudplay.protocol.VersionCheckResult.NEED_UPDATE_CLOUDPLAY ->
                stringResource(
                    R.string.remote_pad_version_mismatch_tv,
                    com.muitenvn.cloudplay.protocol.RemotePadProtocol.PROTOCOL_VERSION,
                    serverState.versionMismatchClientVersion
                )
            com.muitenvn.cloudplay.protocol.VersionCheckResult.NEED_UPDATE_PAD ->
                stringResource(
                    R.string.remote_pad_version_mismatch_pad,
                    com.muitenvn.cloudplay.protocol.RemotePadProtocol.PROTOCOL_VERSION,
                    serverState.versionMismatchClientVersion
                )
            else -> config.tr(serverState.versionMismatchNoticeVi, serverState.versionMismatchNoticeEn)
        }
        val statusDotColor = when {
            versionNotice.isNotBlank() || isLocked -> PopupColors.Danger
            hasFailedAttempts -> PopupColors.Warn
            else -> PopupColors.Accent
        }
        val statusText = when {
            versionNotice.isNotBlank() -> versionNotice
            isLocked -> {
                val mins = serverState.lockoutRemainingSec / 60
                val secs = serverState.lockoutRemainingSec % 60
                val timeStr = "%d:%02d".format(mins, secs)
                stringResource(R.string.remote_pad_status_locked, timeStr)
            }
            hasFailedAttempts -> {
                val rem = (3 - serverState.failedPinAttempts).coerceAtLeast(1)
                stringResource(R.string.remote_pad_status_wrong_pin, rem)
            }
            else -> stringResource(R.string.remote_pad_status_waiting)
        }

        TvFlexibleInfoChip(
            leadingDotColor = statusDotColor,
            text = statusText,
            textColor = if (statusDotColor == PopupColors.Accent) PopupColors.Text else statusDotColor,
            scale = scale
        )

        // Hàng nút chính: Đổi mã + Đóng (+ Quên thiết bị đã lưu nếu có)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy((10.dp * scale).coerceAtLeast(8.dp), Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp)),
            modifier = Modifier.fillMaxWidth()
        ) {
            PopupButton(
                text = stringResource(R.string.tv_pad_dlg_new_code),
                onClick = onRegeneratePin,
                variant = PopupButtonVariant.PRIMARY,
                focusRequester = defaultFocusRequester,
                testTag = "tv_remote_pad_regenerate_pin_btn",
                modifier = Modifier.widthIn(min = (132.dp * scale).coerceAtLeast(100.dp))
            )
            PopupButton(
                text = stringResource(R.string.tv_pad_dlg_close),
                onClick = onClose,
                variant = PopupButtonVariant.SECONDARY,
                testTag = "tv_remote_pad_close_btn",
                modifier = Modifier.widthIn(min = (120.dp * scale).coerceAtLeast(92.dp))
            )
            if (serverState.rememberedDevices.isNotEmpty()) {
                PopupButton(
                    text = stringResource(R.string.tv_pad_dlg_forget_devices, serverState.rememberedDevices.size),
                    onClick = onForgetAllRemembered,
                    variant = PopupButtonVariant.DANGER,
                    testTag = "tv_remote_pad_forget_remembered_btn"
                )
            }
        }

        // Hướng dẫn 3 bước thu gọn thành 1 hàng chip gọn gàng
        val tvNameShort = serverState.tvDisplayName.ifBlank { "TV" }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp), Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp)),
            modifier = Modifier.fillMaxWidth()
        ) {
            TvStepCompactChip(
                stepNumber = "1",
                text = stringResource(R.string.tv_pad_dlg_step_open_pad),
                scale = scale
            )
            TvStepCompactChip(
                stepNumber = "2",
                text = stringResource(R.string.tv_pad_dlg_step_select_tv, tvNameShort),
                scale = scale
            )
            TvStepCompactChip(
                stepNumber = "3",
                text = stringResource(R.string.tv_pad_dlg_step_enter_code),
                scale = scale
            )
            TvChip(
                text = if (showExpandedGuide) {
                    stringResource(R.string.tv_pad_dlg_hide_details)
                } else {
                    stringResource(R.string.tv_pad_dlg_show_details)
                },
                selected = showExpandedGuide,
                scale = scale * 0.9f,
                onClick = { showExpandedGuide = !showExpandedGuide },
                modifier = Modifier.testTag("tv_remote_pad_toggle_guide_btn")
            )
        }

        if (showExpandedGuide) {
            Column(
                modifier = Modifier
                    .widthIn(max = (680.dp * scale).coerceAtLeast(420.dp))
                    .clip(RoundedCornerShape(cardCorner))
                    .background(PopupColors.Surface2)
                    .border(1.dp, PopupColors.Line, RoundedCornerShape(cardCorner))
                    .padding((14.dp * scale).coerceAtLeast(10.dp)),
                verticalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp))
            ) {
                Text(
                    text = stringResource(R.string.tv_pad_dlg_detail_step1),
                    color = PopupColors.Text,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (12.5f * scale).coerceAtLeast(10.5f).sp
                )
                Text(
                    text = stringResource(
                        R.string.tv_pad_dlg_detail_step2,
                        tvNameShort,
                        serverState.localIpAddress.ifBlank { "LAN" }
                    ),
                    color = PopupColors.Text,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (12.5f * scale).coerceAtLeast(10.5f).sp
                )
                Text(
                    text = stringResource(R.string.tv_pad_dlg_detail_step3),
                    color = PopupColors.Text,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (12.5f * scale).coerceAtLeast(10.5f).sp
                )
                if (serverState.rememberedDevices.isNotEmpty()) {
                    val names = serverState.rememberedDevices.joinToString(", ") { it.deviceName }
                    Text(
                        text = stringResource(
                            R.string.tv_pad_dlg_detail_remembered,
                            serverState.rememberedDevices.size,
                            names
                        ),
                        color = PopupColors.Cyan,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = (12f * scale).coerceAtLeast(10f).sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdaptivePopupScope.TvRemotePadConnectedBody(
    serverState: TvRemotePadServerState,
    scale: Float,
    cardCorner: Dp,
    defaultFocusRequester: FocusRequester,
    onTestRumble: () -> Unit,
    onDisconnect: () -> Unit,
    onForgetDevice: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .widthIn(max = (620.dp * scale).coerceAtLeast(380.dp))
            .clip(RoundedCornerShape(cardCorner))
            .background(PopupColors.Surface2)
            .border(1.dp, PopupColors.Line, RoundedCornerShape(cardCorner))
            .padding((24.dp * scale).coerceAtLeast(16.dp)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy((12.dp * scale).coerceAtLeast(8.dp), Alignment.CenterVertically)
    ) {
        // Biểu tượng điện thoại nổi bật
        Box(
            modifier = Modifier
                .size((56.dp * scale).coerceAtLeast(42.dp))
                .clip(RoundedCornerShape((14.dp * scale).coerceAtLeast(10.dp)))
                .background(PopupColors.Selected)
                .border(1.dp, PopupColors.Accent, RoundedCornerShape((14.dp * scale).coerceAtLeast(10.dp))),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Smartphone,
                contentDescription = null,
                tint = PopupColors.Accent,
                modifier = Modifier.size((28.dp * scale).coerceAtLeast(22.dp))
            )
        }

        // Tên điện thoại (tự xuống dòng, không bao giờ cắt chữ)
        Text(
            text = serverState.connectedDeviceName,
            color = PopupColors.Text,
            fontFamily = SpaceGroteskFontFamily,
            fontSize = (24f * scale).coerceAtLeast(18f).sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center
        )

        // Chip trạng thái kết nối + nhãn LAN / Kết nối từ xa
        val isRemoteTransport = serverState.activeTransportMode == TvPadTransportMode.REMOTE_RELAY
        val transportBadge = if (isRemoteTransport) {
            stringResource(R.string.remote_pad_badge_remote)
        } else {
            stringResource(R.string.remote_pad_badge_lan)
        }
        TvFlexibleInfoChip(
            leadingDotColor = if (isRemoteTransport) PopupColors.Cyan else PopupColors.Accent,
            text = "${stringResource(R.string.tv_pad_dlg_connected)} · $transportBadge · #${serverState.connectedPlayerIndex}",
            textColor = if (isRemoteTransport) PopupColors.Cyan else PopupColors.Accent,
            scale = scale
        )

        Text(
            text = stringResource(R.string.tv_pad_dlg_connected_desc),
            color = PopupColors.Muted,
            fontFamily = SpaceGroteskFontFamily,
            fontSize = (13f * scale).coerceAtLeast(10.5f).sp,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height((4.dp * scale).coerceAtLeast(2.dp)))

        // Hàng nút điều khiển D-Pad
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy((10.dp * scale).coerceAtLeast(8.dp), Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp)),
            modifier = Modifier.fillMaxWidth()
        ) {
            PopupButton(
                text = stringResource(R.string.tv_pad_dlg_disconnect),
                onClick = onDisconnect,
                variant = PopupButtonVariant.PRIMARY,
                focusRequester = defaultFocusRequester,
                testTag = "tv_remote_pad_disconnect_btn",
                modifier = Modifier.widthIn(min = (136.dp * scale).coerceAtLeast(104.dp))
            )
            PopupButton(
                text = stringResource(R.string.tv_pad_dlg_forget_device),
                onClick = onForgetDevice,
                variant = PopupButtonVariant.DANGER,
                testTag = "tv_remote_pad_forget_device_btn",
                modifier = Modifier.widthIn(min = (136.dp * scale).coerceAtLeast(104.dp))
            )
            PopupButton(
                text = stringResource(R.string.tv_pad_dlg_test_rumble),
                onClick = onTestRumble,
                variant = PopupButtonVariant.SECONDARY,
                testTag = "tv_remote_pad_test_rumble_btn",
                modifier = Modifier.widthIn(min = (120.dp * scale).coerceAtLeast(94.dp))
            )
            PopupButton(
                text = stringResource(R.string.tv_pad_dlg_close),
                onClick = onClose,
                variant = PopupButtonVariant.SECONDARY,
                testTag = "tv_remote_pad_connected_close_btn",
                modifier = Modifier.widthIn(min = (110.dp * scale).coerceAtLeast(86.dp))
            )
        }
    }
}

/**
 * Thẻ nổi góc trên phải khi đang trong game mà có điện thoại yêu cầu ghép đôi (Màn 8 trong bản mẫu).
 * Không tự động cướp focus của game; người dùng có thể bấm nút hoặc đóng bằng nút B / chạm.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TvInGamePairingToast(
    config: AppConfig,
    serverState: TvRemotePadServerState,
    onRegeneratePin: () -> Unit,
    onOpenFullDialog: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val digits = serverState.currentPin.padEnd(4, '0').take(4)
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val scale = (1f / fontScale.coerceIn(0.95f, 1.25f)).coerceIn(0.78f, 1.0f)
    val corner = (14.dp * scale).coerceAtLeast(10.dp)
    val boxW = (38.dp * scale).coerceAtLeast(30.dp)
    val boxH = (48.dp * scale).coerceAtLeast(38.dp)
    val boxCorner = (9.dp * scale).coerceAtLeast(7.dp)

    Column(
        modifier = modifier
            .widthIn(min = 220.dp, max = 310.dp)
            .clip(RoundedCornerShape(corner))
            .background(TvSurface.copy(alpha = 0.96f))
            .border(1.5.dp, TvAccent, RoundedCornerShape(corner))
            .padding((12.dp * scale).coerceAtLeast(9.dp))
            .testTag("tv_in_game_pairing_toast"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp))
            ) {
                Icon(
                    imageVector = Icons.Default.Smartphone,
                    contentDescription = null,
                    tint = TvAccent,
                    modifier = Modifier.size((15.dp * scale).coerceAtLeast(13.dp))
                )
                Text(
                    text = config.tr("Điện thoại muốn ghép", "Phone wants to pair"),
                    color = TvInk,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (13f * scale).coerceAtLeast(11f).sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = serverState.localIpAddress.ifBlank { "LAN" },
                color = TvCyan,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = (10.5f * scale).coerceAtLeast(9f).sp,
                fontWeight = FontWeight.Bold
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in 0 until 4) {
                Box(
                    modifier = Modifier
                        .size(width = boxW, height = boxH)
                        .clip(RoundedCornerShape(boxCorner))
                        .background(TvSurface2)
                        .border(1.dp, TvLine, RoundedCornerShape(boxCorner)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = digits[i].toString(),
                        color = TvAccent,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = (22f * scale).coerceAtLeast(17f).sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp), Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp))
        ) {
            TvButton(
                text = config.tr("Đổi mã", "New Code"),
                variant = TvButtonVariant.PRIMARY,
                scale = scale * 0.85f,
                onClick = onRegeneratePin,
                modifier = Modifier.testTag("tv_in_game_toast_regenerate_btn")
            )
            TvButton(
                text = config.tr("Mở rộng", "Expand"),
                variant = TvButtonVariant.DEFAULT,
                scale = scale * 0.85f,
                onClick = onOpenFullDialog,
                modifier = Modifier.testTag("tv_in_game_toast_expand_btn")
            )
            TvButton(
                text = config.tr("Đóng (B)", "Close (B)"),
                variant = TvButtonVariant.DEFAULT,
                scale = scale * 0.85f,
                onClick = onDismiss,
                modifier = Modifier.testTag("tv_in_game_toast_close_btn")
            )
        }
    }
}

@Composable
private fun TvFlexibleInfoChip(
    leadingDotColor: Color,
    text: String,
    scale: Float,
    textColor: Color = PopupColors.Muted
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(PopupColors.Surface2)
            .border(1.dp, PopupColors.Line, RoundedCornerShape(99.dp))
            .padding(
                horizontal = (11.dp * scale).coerceAtLeast(8.dp),
                vertical = (5.dp * scale).coerceAtLeast(3.5.dp)
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp))
    ) {
        Box(
            modifier = Modifier
                .size((7.dp * scale).coerceAtLeast(5.dp))
                .clip(CircleShape)
                .background(leadingDotColor)
        )
        Text(
            text = text,
            color = textColor,
            fontFamily = SpaceGroteskFontFamily,
            fontSize = (12.5f * scale).coerceAtLeast(10f).sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun TvStepCompactChip(
    stepNumber: String,
    text: String,
    scale: Float
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(PopupColors.Surface2)
            .border(1.dp, PopupColors.Line, RoundedCornerShape(99.dp))
            .padding(
                horizontal = (11.dp * scale).coerceAtLeast(8.dp),
                vertical = (4.5.dp * scale).coerceAtLeast(3.dp)
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = buildAnnotatedString {
                withStyle(
                    SpanStyle(
                        color = PopupColors.Cyan,
                        fontWeight = FontWeight.ExtraBold
                    )
                ) {
                    append(stepNumber)
                    append(" ")
                }
                withStyle(
                    SpanStyle(
                        color = PopupColors.Muted,
                        fontWeight = FontWeight.Medium
                    )
                ) {
                    append(text)
                }
            },
            fontFamily = SpaceGroteskFontFamily,
            fontSize = (12f * scale).coerceAtLeast(9.5f).sp
        )
    }
}

/**
 * Thẻ hiển thị mã kết nối 10 chữ số ngay trong tab Chế độ nâng cao của Cài đặt TV.
 * Đầy đủ trạng thái, nút Đổi mã mới, Mở màn ghép đôi và Tắt khác mạng (điều khiển D-Pad/A/B).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TvRemotePadAdvancedCodeCard(
    serverState: TvRemotePadServerState,
    scale: Float,
    onRegenerateCode: () -> Unit,
    onOpenPairingDialog: () -> Unit,
    onTurnOff: () -> Unit
) {
    val corner = (14.dp * scale).coerceAtLeast(10.dp)
    val isLocked = serverState.remoteLockoutRemainingSec > 0 ||
        serverState.remoteRelayStatus == TvRemoteRelayStatus.LOCKED_OUT
    val displayCode = when {
        isLocked -> "––––– – –––––"
        serverState.remotePairingCode.isNotBlank() -> serverState.remotePairingCode.replace("-", " – ")
        else -> "----- – -----"
    }
    val statusDotColor = when (serverState.remoteRelayStatus) {
        TvRemoteRelayStatus.READY -> TvCyan
        TvRemoteRelayStatus.CONNECTED -> TvAccent
        TvRemoteRelayStatus.CONNECTING -> TvWarn
        TvRemoteRelayStatus.LOCKED_OUT, TvRemoteRelayStatus.ERROR -> TvDanger
        TvRemoteRelayStatus.OFF -> TvMuted
    }
    val statusLabel = when (serverState.remoteRelayStatus) {
        TvRemoteRelayStatus.CONNECTING -> stringResource(R.string.remote_pad_status_connecting)
        TvRemoteRelayStatus.READY -> stringResource(R.string.remote_pad_status_ready)
        TvRemoteRelayStatus.CONNECTED -> stringResource(R.string.remote_pad_status_connected, serverState.connectedDeviceName)
        TvRemoteRelayStatus.ERROR -> stringResource(R.string.remote_pad_status_error)
        TvRemoteRelayStatus.LOCKED_OUT -> {
            val mins = serverState.remoteLockoutRemainingSec / 60
            val secs = serverState.remoteLockoutRemainingSec % 60
            stringResource(R.string.remote_pad_status_locked, "%d:%02d".format(mins, secs))
        }
        TvRemoteRelayStatus.OFF -> stringResource(R.string.remote_pad_status_connecting)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(corner))
            .background(TvSurface)
            .border(1.dp, if (serverState.remoteRelayStatus == TvRemoteRelayStatus.READY) TvCyan else TvLine, RoundedCornerShape(corner))
            .padding((16.dp * scale).coerceAtLeast(12.dp))
            .testTag("tv_adv_remote_pad_code_card"),
        verticalArrangement = Arrangement.spacedBy((10.dp * scale).coerceAtLeast(8.dp))
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp))
        ) {
            Text(
                text = stringResource(R.string.remote_pad_enter_code_prompt),
                color = TvMuted,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = (13f * scale).coerceAtLeast(11f).sp,
                fontWeight = FontWeight.SemiBold
            )
            TvFlexibleInfoChip(
                leadingDotColor = statusDotColor,
                text = statusLabel,
                textColor = if (statusDotColor == TvCyan || statusDotColor == TvAccent) TvInk else statusDotColor,
                scale = scale * 0.92f
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape((12.dp * scale).coerceAtLeast(9.dp)))
                .background(TvSurface2)
                .border(1.dp, TvLine, RoundedCornerShape((12.dp * scale).coerceAtLeast(9.dp)))
                .padding(vertical = (12.dp * scale).coerceAtLeast(9.dp), horizontal = (16.dp * scale).coerceAtLeast(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = displayCode,
                color = if (isLocked) TvMuted else TvInk,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = (26f * scale).coerceAtLeast(19f).sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (1.6f * scale).sp,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag("tv_adv_remote_pad_code_text")
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp)),
            verticalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp))
        ) {
            TvButton(
                text = stringResource(R.string.remote_pad_btn_new_code),
                variant = TvButtonVariant.PRIMARY,
                scale = scale * 0.9f,
                onClick = onRegenerateCode,
                modifier = Modifier.testTag("tv_adv_remote_pad_new_code_btn")
            )
            TvButton(
                text = stringResource(R.string.remote_pad_btn_open_dialog),
                variant = TvButtonVariant.DEFAULT,
                scale = scale * 0.9f,
                onClick = onOpenPairingDialog,
                modifier = Modifier.testTag("tv_adv_remote_pad_open_dialog_btn")
            )
            TvButton(
                text = stringResource(R.string.remote_pad_btn_turn_off),
                variant = TvButtonVariant.DANGER,
                scale = scale * 0.9f,
                onClick = onTurnOff,
                modifier = Modifier.testTag("tv_adv_remote_pad_turn_off_btn")
            )
        }
    }
}
