package com.example.ui.tv

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.InputDevice
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.res.stringResource
import com.example.R
import com.example.cloudplay.GamepadDetector
import com.example.cloudplay.RemotePadTvServer
import com.example.cloudplay.TvRemoteRelayStatus
import com.example.ui.components.AdaptiveConfirmPopupDialog
import com.example.ui.components.PopupButtonVariant
import com.example.data.AppConfig
import com.example.data.AppLanguage
import com.example.data.AppLogger
import com.example.data.AppUiMode
import com.example.data.CellularOptimizationMode
import com.example.data.GamepadHapticLevel
import com.example.data.GamepadLayoutMode
import com.example.data.GamepadLayoutPreset
import com.example.data.GyroControlMode
import com.example.data.POPULAR_XBOX_LANGUAGES
import com.example.data.ScreenRecordQuality
import com.example.data.SettingsRepository
import com.example.data.StreamFpsCap
import com.example.data.UpdateCheckState
import com.example.data.UpdateChecker
import com.example.data.XboxWebUiMode
import com.example.ui.components.AppLogDialog
import com.example.ui.components.GuideSection
import com.example.ui.components.WebDownloadPortalDialog
import com.example.ui.components.gamepadActionButton
import com.example.ui.components.gamepadClickable
import com.example.ui.components.gamepadControllerScope
import com.example.ui.tabs.FullTermsInAppDialog
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.vpn.VpnConnectionState
import com.example.vpn.VpnEngine
import com.example.vpn.VpnManager
import kotlin.math.roundToInt

private enum class TvSettingsCategory(val titleResId: Int) {
    GRAPHICS(R.string.tv_set_cat_graphics),
    NETWORK(R.string.tv_set_cat_network),
    CONTROLS(R.string.tv_set_cat_controls),
    LANGUAGE(R.string.tv_set_cat_language),
    RECORDING(R.string.tv_set_cat_recording),
    ADVANCED(R.string.tv_set_cat_advanced),
    INFO(R.string.tv_set_cat_info)
}

@Composable
internal fun TvSettingsScreen(
    config: AppConfig,
    vpnState: VpnConnectionState,
    scale: Float,
    defaultFocusRequester: FocusRequester? = null,
    onMoveLeftToRail: (() -> Unit)? = null,
    onRememberFocus: (FocusRequester) -> Unit = {},
    onRegisterSubBackHandler: (((() -> Boolean)?)) -> Unit = {},
    onRequestSwitchToPhoneUi: () -> Unit = { SettingsRepository.updateAppUiMode(AppUiMode.PHONE) },
    onOpenGuide: (GuideSection) -> Unit,
    onClearCookies: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isEn = config.isSettingsEnglishUI()
    var selectedCat by rememberSaveable { mutableStateOf(TvSettingsCategory.GRAPHICS) }
    var isFocusInRightPane by remember { mutableStateOf(false) }
    val categoryFocusRequesters = remember {
        TvSettingsCategory.entries.associateWith { FocusRequester() }
    }
    val firstPaneItemFocusRequester = remember { FocusRequester() }
    val moveFocusToCategory: () -> Unit = {
        val catReq = categoryFocusRequesters[selectedCat]
        val moved = runCatching { catReq?.requestFocus() }.isSuccess
        if (!moved) {
            runCatching { defaultFocusRequester?.requestFocus() }
        }
    }

    // Nhấn B khi đang ở cột phải sẽ lùi về nhóm đang chọn bên trái trước khi về thanh điều hướng
    DisposableEffect(selectedCat) {
        onRegisterSubBackHandler {
            if (isFocusInRightPane) {
                moveFocusToCategory()
                true
            } else {
                false
            }
        }
        onDispose {
            onRegisterSubBackHandler(null)
        }
    }

    var showWebPortalDialog by remember { mutableStateOf(false) }
    var showAppLogDialog by remember { mutableStateOf(false) }
    var showFullTermsDialog by remember { mutableStateOf(false) }
    var showResetAdvancedConfirmDialog by remember { mutableStateOf(false) }
    var showResetGamepadConfirmDialog by remember { mutableStateOf(false) }
    var showClearCookiesConfirmDialog by remember { mutableStateOf(false) }
    var showEnableRemotePadConfirmDialog by remember { mutableStateOf(false) }
    var showRemotePadDialog by rememberSaveable { mutableStateOf(false) }
    var activeRemapSourceBtn by remember { mutableStateOf<Int?>(null) }
    var showVisualControllerMapper by remember { mutableStateOf(false) }
    var activeShortcutTargetAction by remember { mutableStateOf<String?>(null) }

    val gamepadDetector = remember(context) { GamepadDetector(context) }
    DisposableEffect(gamepadDetector) {
        RemotePadTvServer.startServerIfNeeded(context)
        onDispose { gamepadDetector.release() }
    }
    val gamepadStatus by gamepadDetector.status.collectAsState()
    val remotePadServerState by RemotePadTvServer.state.collectAsState()
    val updateState by UpdateChecker.state.collectAsState()
    val currentVersionName = remember { UpdateChecker.getCurrentVersionName(context) }

    fun triggerControllerTestRumble() {
        try {
            var vibratedGamepad = false
            for (id in InputDevice.getDeviceIds()) {
                val dev = InputDevice.getDevice(id) ?: continue
                val isPad = (dev.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                    (dev.sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                if (isPad && !dev.isVirtual) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val vm = dev.vibratorManager
                        if (vm.vibratorIds.isNotEmpty()) {
                            vm.defaultVibrator.vibrate(VibrationEffect.createOneShot(140L, 220))
                            vibratedGamepad = true
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        val v = dev.vibrator
                        if (v.hasVibrator()) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                v.vibrate(VibrationEffect.createOneShot(140L, 220))
                            } else {
                                @Suppress("DEPRECATION")
                                v.vibrate(140L)
                            }
                            vibratedGamepad = true
                        }
                    }
                }
            }
            if (!vibratedGamepad) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                    val vib = vm?.defaultVibrator
                    if (vib != null && vib.hasVibrator()) {
                        vib.vibrate(VibrationEffect.createOneShot(120L, 210))
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                    if (v != null && v.hasVibrator()) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            v.vibrate(VibrationEffect.createOneShot(120L, 210))
                        } else {
                            @Suppress("DEPRECATION")
                            v.vibrate(120L)
                        }
                    }
                }
            }
            com.example.ui.components.NoticeCenter.success(
                context.getString(R.string.notice_vibration_test_sent)
            )
        } catch (_: Exception) {}
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("tv_settings_screen"),
        verticalArrangement = Arrangement.spacedBy((12.dp * scale).coerceAtLeast(8.dp))
    ) {
        // 1. Thanh chọn nhanh chế độ giao diện (an toàn: chuyển sang Điện thoại luôn qua xác nhận)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val uiModes = AppUiMode.entries
            val selectedUiIdx = uiModes.indexOf(config.appUiMode).coerceAtLeast(0)
            val uiModeLabels = listOf(
                stringResource(R.string.tv_set_ui_mode_auto),
                stringResource(R.string.tv_set_ui_mode_phone),
                stringResource(R.string.tv_set_ui_mode_tv)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp))
            ) {
                Text(
                    text = stringResource(R.string.tv_set_interface_label),
                    color = TvMuted,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (13f * scale).coerceAtLeast(11f).sp,
                    fontWeight = FontWeight.SemiBold
                )
                TvSegmentedControl(
                    options = uiModes.mapIndexed { i, mode ->
                        uiModeLabels.getOrElse(i) { config.tr(mode.titleVi, mode.titleEn) }
                    },
                    selectedIndex = selectedUiIdx,
                    onSelect = { idx ->
                        val picked = uiModes.getOrNull(idx) ?: return@TvSegmentedControl
                        if (picked == AppUiMode.PHONE && config.appUiMode != AppUiMode.PHONE) {
                            onRequestSwitchToPhoneUi()
                        } else {
                            SettingsRepository.updateAppUiMode(picked)
                        }
                    },
                    scale = scale * 0.94f,
                    modifier = Modifier.testTag("tv_settings_header_ui_mode_segment")
                )
            }
        }

        // 2. Hai cột: Trái danh sách nhóm — Phải dòng cài đặt cao đều, viền xanh dày khi chọn
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy((16.dp * scale).coerceAtLeast(10.dp))
        ) {
            val catWidth = (206.dp * scale).coerceIn(154.dp, 240.dp)
            Column(
                modifier = Modifier
                    .width(catWidth)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .testTag("tv_settings_categories_column"),
                verticalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp))
            ) {
                TvSettingsCategory.entries.forEach { cat ->
                    val isCurrent = selectedCat == cat
                    var isFocused by remember { mutableStateOf(false) }
                    val showFocus = isFocused &&
                        (com.example.ui.components.GamepadUiNavigation.isGamepadModeActive ||
                            com.example.ui.components.GamepadUiNavigation.keepFocusVisibleInTvMode)
                    val itemCorner = (11.dp * scale).coerceAtLeast(8.dp)
                    val itemShape = RoundedCornerShape(itemCorner)
                    val catRequester = categoryFocusRequesters.getValue(cat)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = (46.dp * scale).coerceAtLeast(38.dp))
                            .clip(itemShape)
                            .background(
                                when {
                                    isCurrent -> TvSel
                                    showFocus -> TvSurface2
                                    else -> TvSurface
                                }
                            )
                            .border(
                                width = if (showFocus) TvFocusBorderWidth else 1.dp,
                                color = when {
                                    showFocus -> TvAccent
                                    isCurrent -> TvAccent.copy(alpha = 0.5f)
                                    else -> TvLine
                                },
                                shape = itemShape
                            )
                            .focusRequester(catRequester)
                            .onFocusChanged { state ->
                                isFocused = state.isFocused
                                if (state.isFocused) onRememberFocus(catRequester)
                            }
                            .gamepadClickable(
                                cornerRadius = itemCorner,
                                focusBorderColor = TvAccent,
                                focusRequester = if (isCurrent) defaultFocusRequester else null,
                                onFocused = { selectedCat = cat },
                                onStepHorizontalConsumed = { dir ->
                                    if (dir > 0) {
                                        selectedCat = cat
                                        runCatching { firstPaneItemFocusRequester.requestFocus() }
                                        true
                                    } else if (dir < 0 && onMoveLeftToRail != null) {
                                        onMoveLeftToRail()
                                        true
                                    } else {
                                        false
                                    }
                                },
                                onClick = {
                                    selectedCat = cat
                                    runCatching { firstPaneItemFocusRequester.requestFocus() }
                                }
                            )
                            .padding(
                                horizontal = (12.dp * scale).coerceAtLeast(9.dp),
                                vertical = (8.dp * scale).coerceAtLeast(6.dp)
                            )
                            .testTag("tv_settings_cat_${cat.name.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp))
                    ) {
                        Box(
                            modifier = Modifier
                                .width((3.dp * scale).coerceAtLeast(2.5.dp))
                                .height((18.dp * scale).coerceAtLeast(14.dp))
                                .clip(CircleShape)
                                .background(if (isCurrent) TvAccent else Color.Transparent)
                        )
                        Text(
                            text = stringResource(cat.titleResId),
                            color = if (isCurrent || showFocus) TvInk else TvMuted,
                            fontFamily = SpaceGroteskFontFamily,
                            fontSize = (14.5f * scale).coerceAtLeast(12f).sp,
                            fontWeight = if (isCurrent || showFocus) FontWeight.Bold else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Right Settings Pane (.set-pane)
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onFocusChanged { state -> isFocusInRightPane = state.hasFocus }
                    .testTag("tv_settings_pane_${selectedCat.name.lowercase()}"),
                verticalArrangement = Arrangement.spacedBy((9.dp * scale).coerceAtLeast(6.dp)),
                contentPadding = PaddingValues(bottom = (12.dp * scale).coerceAtLeast(8.dp))
            ) {
                when (selectedCat) {
                    TvSettingsCategory.GRAPHICS -> {
                        item(key = "tv_set_quick_remote_pad") {
                            val isPhoneConnected = remotePadServerState.connectedDeviceName.isNotBlank()
                            TvSettingActionRow(
                                title = config.tr("Dùng điện thoại làm tay cầm", "Use Phone as Controller"),
                                subtitle = if (isPhoneConnected) {
                                    config.tr(
                                        "Đang kết nối: ${remotePadServerState.connectedDeviceName} (Tay cầm 1) · Bấm để quản lý",
                                    "Connected: ${remotePadServerState.connectedDeviceName} (Controller 1) · Tap to manage"
                                    )
                                } else {
                                    config.tr(
                                        "Bấm vào đây để hiện mã 4 chữ số ghép đôi với ứng dụng Ravno Pad.",
                                        "Tap here to show the 4-digit pairing code for Ravno Pad."
                                    )
                                },
                                actionLabel = if (isPhoneConnected) {
                                    config.tr("Đang kết nối", "Connected")
                                } else {
                                    config.tr("Hiện mã 4 số", "Show 4-Digit PIN")
                                },
                                scale = scale,
                                focusRequester = firstPaneItemFocusRequester,
                                onMoveLeftToCategory = moveFocusToCategory,
                                onClick = { showRemotePadDialog = true },
                                testTag = "tv_setting_quick_remote_pad_row"
                            )
                        }

                        item(key = "tv_set_res") {
                            val resModes = listOf(
                                CellularOptimizationMode.AUTO to config.tr("Tự động", "Auto"),
                                CellularOptimizationMode.DATA_SAVER_HIGH_SPEED to "720p",
                                CellularOptimizationMode.MEDIUM to "900p",
                                CellularOptimizationMode.HIGH to "1080p",
                                CellularOptimizationMode.MAX_SPEED_UNCAPPED to "1080p+"
                            )
                            val curIdx = resModes.indexOfFirst { it.first == config.cellularMode }.coerceAtLeast(0)
                            TvSettingSegmentRow(
                                title = config.tr("Độ phân giải mục tiêu", "Target Resolution"),
                                subtitle = config.tr(
                                    "Tự động giảm khi mạng yếu để tránh đứng hình.",
                                    "Auto lowers resolution on weak networks to prevent stutter."
                                ),
                                options = resModes.map { it.second },
                                selectedIndex = curIdx,
                                onSelect = { idx ->
                                    resModes.getOrNull(idx)?.let { (mode, _) ->
                                        SettingsRepository.updateCellularMode(mode)
                                    }
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_resolution_row"
                            )
                        }

                        item(key = "tv_set_fps") {
                            val fpsList = StreamFpsCap.entries
                            val curIdx = fpsList.indexOf(config.streamFpsCap).coerceAtLeast(0)
                            TvSettingSegmentRow(
                                title = config.tr("Giới hạn khung hình (FPS)", "Frame Rate Limit (FPS)"),
                                subtitle = config.tr(
                                    "60 FPS là mức chuẩn cho Xbox Cloud trên TV.",
                                    "60 FPS is standard for Xbox Cloud on TV."
                                ),
                                options = fpsList.map { "${it.fps}" },
                                selectedIndex = curIdx,
                                onSelect = { idx ->
                                    fpsList.getOrNull(idx)?.let { SettingsRepository.updateStreamFpsCap(it) }
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_fps_row"
                            )
                        }

                        item(key = "tv_set_clarity") {
                            TvSettingToggleRow(
                                title = config.tr("Làm nét hình ảnh", "Sharpen Image"),
                                subtitle = config.tr(
                                    "Tăng độ chi tiết trên màn hình lớn mà không tốn băng thông.",
                                    "Enhances detail on big screens without using extra bandwidth."
                                ),
                                checked = config.clarityBoostEnabled,
                                onCheckedChange = { SettingsRepository.updateClarityBoost(it) },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_clarity_row"
                            )
                        }

                        item(key = "tv_set_smooth_resp") {
                            TvSettingToggleRow(
                                title = config.tr("Ưu tiên phản hồi mượt", "Prioritize Smooth Response"),
                                subtitle = config.tr(
                                    "Giảm độ trễ khung hình khi điều khiển bằng tay cầm.",
                                    "Reduces frame buffer latency for controller input."
                                ),
                                checked = config.wifiSpeedFirstPriority,
                                onCheckedChange = { SettingsRepository.updateWifiSpeedFirstPriority(it) },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_smooth_response_row"
                            )
                        }

                        item(key = "tv_set_gpu_reduce") {
                            TvSettingToggleRow(
                                title = config.tr("Giảm tải GPU", "Reduce GPU Load"),
                                subtitle = config.tr(
                                    "Tắt hiệu ứng nền phụ để giữ tốc độ giải mã ổn định trên TV Box.",
                                    "Disables extra visual effects for stable decoding on TV boxes."
                                ),
                                checked = config.gpuLoadReductionEnabled,
                                onCheckedChange = { SettingsRepository.updateGpuLoadReductionEnabled(it) },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_gpu_reduction_row"
                            )
                        }

                        item(key = "tv_set_xbox_webui") {
                            val uiModes = XboxWebUiMode.entries
                            val curIdx = uiModes.indexOf(config.xboxWebUiMode).coerceAtLeast(0)
                            TvSettingSegmentRow(
                                title = config.tr("Giao diện web Xbox", "Xbox Web Interface"),
                                subtitle = config.tr(
                                    "Chọn giao diện Cũ (xbox.com/play) hoặc Mới (play.xbox.com).",
                                    "Choose between Classic (xbox.com/play) or New (play.xbox.com)."
                                ),
                                options = uiModes.map { config.tr(it.shortVi, it.shortEn) },
                                selectedIndex = curIdx,
                                onSelect = { idx ->
                                    uiModes.getOrNull(idx)?.let { SettingsRepository.updateXboxWebUiMode(it) }
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_xbox_web_ui_row"
                            )
                        }

                        item(key = "tv_set_auto_exit_preview") {
                            TvSettingToggleRow(
                                title = config.tr("Tự động xử lý thoát Giao diện mới", "Auto-Exit New UI Handler"),
                                subtitle = config.tr(
                                    "Tự động đồng bộ về Giao diện cũ khi bấm Thoát xem trước trên trang Xbox.",
                                    "Automatically syncs back to Classic UI when opting out of preview."
                                ),
                                checked = config.autoExitPreviewHandlerEnabled,
                                onCheckedChange = { SettingsRepository.updateAutoExitPreviewHandlerEnabled(it) },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_auto_exit_preview_row"
                            )
                        }
                    }

                    TvSettingsCategory.NETWORK -> {
                        item(key = "tv_set_auto_vpn") {
                            val autoVpnOn = config.smartVpnEnabled && config.autoBypassEnabled
                            TvSettingToggleRow(
                                title = config.tr("Tự bật VPN khi mở game ➔ Tự tắt khi vào chơi", "Auto VPN (Unlock on launch ➔ Off in-game)"),
                                subtitle = config.tr(
                                    "Bật VPN để qua kiểm tra vùng lúc mở game, sau đó chuyển sang mạng trực tiếp ping thấp.",
                                    "Connects VPN for region check, then switches to low-ping direct network."
                                ),
                                checked = autoVpnOn,
                                onCheckedChange = { enabled ->
                                    SettingsRepository.updateSmartVpnEnabled(enabled)
                                    SettingsRepository.updateAutoBypass(enabled)
                                },
                                scale = scale,
                                focusRequester = firstPaneItemFocusRequester,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_auto_vpn_row"
                            )
                        }

                        item(key = "tv_set_vpn_delay") {
                            TvSettingSliderRow(
                                title = config.tr("Thời gian chờ tự tắt VPN", "Auto VPN Disconnect Delay"),
                                subtitle = config.tr(
                                    "Số giây giữ VPN sau khi luồng game bắt đầu (1 – 8 giây).",
                                    "Seconds to hold VPN after stream starts (1 – 8s)."
                                ),
                                valueText = config.tr("${config.autoBypassDelaySeconds} giây", "${config.autoBypassDelaySeconds}s"),
                                fraction = ((config.autoBypassDelaySeconds - 1) / 7f).coerceIn(0f, 1f),
                                onStep = { dir ->
                                    val next = (config.autoBypassDelaySeconds + dir).coerceIn(1, 8)
                                    SettingsRepository.updateAutoBypassDelay(next)
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_vpn_delay_row"
                            )
                        }
                    }

                    TvSettingsCategory.CONTROLS -> {
                        item(key = "tv_set_controller_status") {
                            val statusSub = if (gamepadStatus.hasPhysicalController) {
                                "${gamepadStatus.controllerBrand} • ${gamepadStatus.connectionTransport}"
                            } else {
                                config.tr(
                                    "Hỗ trợ Xbox, PlayStation, Nintendo, 8BitDo, GameSir, điều khiển TV",
                                    "Supports Xbox, PlayStation, Nintendo, 8BitDo, GameSir, TV remote"
                                )
                            }
                            TvSettingActionRow(
                                title = if (gamepadStatus.hasPhysicalController) {
                                    gamepadStatus.controllerName
                                } else {
                                    config.tr("Chưa kết nối tay cầm Bluetooth / USB", "No physical controller detected")
                                },
                                subtitle = statusSub,
                                actionLabel = config.tr("Thử rung", "Test Rumble"),
                                scale = scale,
                                focusRequester = firstPaneItemFocusRequester,
                                onMoveLeftToCategory = moveFocusToCategory,
                                onClick = {
                                    gamepadDetector.checkControllers()
                                    triggerControllerTestRumble()
                                },
                                testTag = "tv_setting_test_rumble_row"
                            )
                        }

                        item(key = "tv_set_visual_controller_mapper") {
                            val remappedCount = remember(config.physicalGamepadButtonMap, config.physicalCustomKeyMap) {
                                SettingsRepository.parsePhysicalButtonMap(config.physicalGamepadButtonMap).size +
                                    SettingsRepository.parseSlotKeyBindings(config.physicalCustomKeyMap).size
                            }
                            TvSettingActionRow(
                                title = config.tr("Sơ đồ chỉnh nút tay cầm", "Controller Button Mapper"),
                                subtitle = if (remappedCount > 0) {
                                    config.tr(
                                        "Đã đổi $remappedCount nút/hướng cần · Bấm A để mở hình tay cầm và gán lại hoặc đảo trục.",
                                        "$remappedCount bindings active · Press A to open visual controller diagram."
                                    )
                                } else {
                                    config.tr(
                                        "Mở hình tay cầm đầy đủ nút & 4 hướng cần L/R, bấm trực tiếp trên tay cầm thật để gán hoặc đảo ngược trục.",
                                        "Open full controller diagram (buttons & L/R sticks), press physical buttons to bind or invert axes."
                                    )
                                },
                                actionLabel = if (remappedCount > 0) {
                                    "${config.tr("Chỉnh", "Edit")} ($remappedCount)"
                                } else {
                                    config.tr("Mở sơ đồ", "Open Map")
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                onClick = { showVisualControllerMapper = true },
                                testTag = "tv_setting_visual_controller_mapper_row"
                            )
                        }

                        item(key = "tv_set_remote_pad") {
                            val isPhoneConnected = remotePadServerState.connectedDeviceName.isNotBlank()
                            val remoteSub = if (isPhoneConnected) {
                                config.tr(
                                    "Đang kết nối: ${remotePadServerState.connectedDeviceName} (Tay cầm 1) · Bấm A để quản lý",
                                    "Connected: ${remotePadServerState.connectedDeviceName} (Controller 1) · Press A to manage"
                                )
                            } else if (remotePadServerState.rememberedDevices.isNotEmpty()) {
                                val rememberedNames = remotePadServerState.rememberedDevices.joinToString(", ") { it.deviceName }
                                config.tr(
                                    "Đã nhớ: $rememberedNames · Bấm A để lấy mã 4 số hoặc quản lý thiết bị",
                                    "Remembered: $rememberedNames · Press A for 4-digit code or device management"
                                )
                            } else {
                                config.tr(
                                    "Kết nối ứng dụng Ravno Pad qua mạng Wi-Fi / LAN bằng mã 4 chữ số.",
                                    "Connect Ravno Pad over Wi-Fi / LAN with a 4-digit pairing code."
                                )
                            }
                            TvSettingActionRow(
                                title = config.tr("Dùng điện thoại làm tay cầm", "Use Phone as Controller"),
                                subtitle = remoteSub,
                                actionLabel = if (isPhoneConnected) {
                                    config.tr("Đang kết nối", "Connected")
                                } else {
                                    config.tr("Ghép đôi", "Pair Phone")
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                onClick = { showRemotePadDialog = true },
                                testTag = "tv_setting_remote_pad_row"
                            )
                        }

                        item(key = "tv_set_gyro_enabled") {
                            TvSettingToggleRow(
                                title = config.tr(
                                    "Con quay hồi chuyển (Cần R / Đua xe)",
                                    "Gyroscope (Right Stick / Racing)"
                                ),
                                subtitle = config.tr(
                                    "Mặc định tắt — bật để ngắm Cần Phải, nghiêng lái xe hoặc theo game.",
                                    "Off by default — turn on for Right Stick aim, racing tilt, or game native."
                                ),
                                checked = config.gyroEnabled,
                                onCheckedChange = { enabled ->
                                    SettingsRepository.updateGyroEnabled(enabled)
                                    if (enabled && config.gyroMode != GyroControlMode.GAME_NATIVE) {
                                        com.example.cloudplay.GyroscopeController.requestRecenterNow()
                                    }
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_gyro_enabled_row"
                            )
                        }

                        if (config.gyroEnabled) {
                            item(key = "tv_set_gyro_mode") {
                                val modes = GyroControlMode.entries
                                val curIdx = modes.indexOf(config.gyroMode).coerceAtLeast(0)
                                TvSettingSegmentRow(
                                    title = config.tr("Chế độ con quay hồi chuyển", "Gyroscope Mode"),
                                    subtitle = config.tr(modes[curIdx].descVi, modes[curIdx].descEn),
                                    options = modes.map { config.tr(it.shortVi, it.shortEn) },
                                    selectedIndex = curIdx,
                                    onSelect = { idx ->
                                        modes.getOrNull(idx)?.let {
                                            SettingsRepository.updateGyroMode(it)
                                            if (it != GyroControlMode.GAME_NATIVE) {
                                                com.example.cloudplay.GyroscopeController.requestRecenterNow()
                                            }
                                        }
                                    },
                                    scale = scale,
                                    onMoveLeftToCategory = moveFocusToCategory,
                                    testTag = "tv_setting_gyro_mode_row"
                                )
                            }

                            if (config.gyroMode == GyroControlMode.AIM_RIGHT_STICK) {
                                item(key = "tv_set_gyro_hold_lt") {
                                    TvSettingToggleRow(
                                        title = config.tr("Chỉ bật khi giữ ngắm (LT)", "Only active while holding Aim (LT)"),
                                        subtitle = config.tr(
                                            "Nhả LT là khóa tâm ngay, tránh chóng mặt khi di chuyển.",
                                            "Release LT to lock aim immediately and avoid motion sickness."
                                        ),
                                        checked = config.gyroHoldLtOnly,
                                        onCheckedChange = { SettingsRepository.updateGyroHoldLtOnly(it) },
                                        scale = scale,
                                        onMoveLeftToCategory = moveFocusToCategory,
                                        testTag = "tv_setting_gyro_hold_lt_row"
                                    )
                                }

                                item(key = "tv_set_gyro_sens_x") {
                                    val pctX = (config.gyroSensitivityX * 100).roundToInt()
                                    TvSettingSliderRow(
                                        title = config.tr(
                                            "Độ nhạy ngang (Trái / Phải)",
                                            "Horizontal Sensitivity (Left / Right)"
                                        ),
                                        subtitle = config.tr(
                                            "Tốc độ xoay ngang khi ngắm bằng Cần Phải (10% – 300%).",
                                            "Horizontal wrist-aim speed on Right Stick (10% – 300%)."
                                        ),
                                        valueText = "$pctX%",
                                        fraction = ((config.gyroSensitivityX - 0.10f) / 2.90f).coerceIn(0f, 1f),
                                        onStep = { dir ->
                                            val next = (config.gyroSensitivityX + dir * 0.10f).coerceIn(0.10f, 3.00f)
                                            SettingsRepository.updateGyroSensitivityX(next)
                                        },
                                        scale = scale,
                                        onMoveLeftToCategory = moveFocusToCategory,
                                        testTag = "tv_setting_gyro_sens_x_row"
                                    )
                                }

                                item(key = "tv_set_gyro_sens_y") {
                                    val pctY = (config.gyroSensitivityY * 100).roundToInt()
                                    TvSettingSliderRow(
                                        title = config.tr(
                                            "Độ nhạy dọc (Lên / Xuống)",
                                            "Vertical Sensitivity (Up / Down)"
                                        ),
                                        subtitle = config.tr(
                                            "Tốc độ xoay dọc khi ngắm bằng Cần Phải (10% – 300%).",
                                            "Vertical wrist-aim speed on Right Stick (10% – 300%)."
                                        ),
                                        valueText = "$pctY%",
                                        fraction = ((config.gyroSensitivityY - 0.10f) / 2.90f).coerceIn(0f, 1f),
                                        onStep = { dir ->
                                            val next = (config.gyroSensitivityY + dir * 0.10f).coerceIn(0.10f, 3.00f)
                                            SettingsRepository.updateGyroSensitivityY(next)
                                        },
                                        scale = scale,
                                        onMoveLeftToCategory = moveFocusToCategory,
                                        testTag = "tv_setting_gyro_sens_y_row"
                                    )
                                }

                                item(key = "tv_set_gyro_invert_x") {
                                    TvSettingToggleRow(
                                        title = config.tr("Đảo chiều ngang (Trái ↔ Phải)", "Invert Horizontal Axis"),
                                        subtitle = config.tr(
                                            "Đảo ngược hướng nghiêng trái / phải",
                                            "Reverse left / right tilt direction"
                                        ),
                                        checked = config.gyroInvertX,
                                        onCheckedChange = { SettingsRepository.updateGyroInvertX(it) },
                                        scale = scale,
                                        onMoveLeftToCategory = moveFocusToCategory,
                                        testTag = "tv_setting_gyro_invert_x_row"
                                    )
                                }

                                item(key = "tv_set_gyro_invert_y") {
                                    TvSettingToggleRow(
                                        title = config.tr("Đảo chiều dọc (Lên ↔ Xuống)", "Invert Vertical Axis"),
                                        subtitle = config.tr(
                                            "Đảo ngược hướng nghiêng lên / xuống",
                                            "Reverse up / down pitch direction"
                                        ),
                                        checked = config.gyroInvertY,
                                        onCheckedChange = { SettingsRepository.updateGyroInvertY(it) },
                                        scale = scale,
                                        onMoveLeftToCategory = moveFocusToCategory,
                                        testTag = "tv_setting_gyro_invert_y_row"
                                    )
                                }
                            } else if (config.gyroMode == GyroControlMode.RACING_STEER) {
                                item(key = "tv_set_gyro_sens_x") {
                                    val pctX = (config.gyroSensitivityX * 100).roundToInt()
                                    TvSettingSliderRow(
                                        title = config.tr(
                                            "Độ nhạy nghiêng vô-lăng (Trái / Phải)",
                                            "Steering Sensitivity (Left / Right)"
                                        ),
                                        subtitle = config.tr(
                                            "Tốc độ nghiêng trái/phải khi đánh lái đua xe (10% – 300%).",
                                            "Left/right steering speed for racing games (10% – 300%)."
                                        ),
                                        valueText = "$pctX%",
                                        fraction = ((config.gyroSensitivityX - 0.10f) / 2.90f).coerceIn(0f, 1f),
                                        onStep = { dir ->
                                            val next = (config.gyroSensitivityX + dir * 0.10f).coerceIn(0.10f, 3.00f)
                                            SettingsRepository.updateGyroSensitivityX(next)
                                        },
                                        scale = scale,
                                        onMoveLeftToCategory = moveFocusToCategory,
                                        testTag = "tv_setting_gyro_sens_x_row"
                                    )
                                }

                                item(key = "tv_set_gyro_invert_x") {
                                    TvSettingToggleRow(
                                        title = config.tr("Đảo chiều ngang (Trái ↔ Phải)", "Invert Horizontal Axis"),
                                        subtitle = config.tr(
                                            "Đảo ngược hướng nghiêng trái / phải",
                                            "Reverse left / right tilt direction"
                                        ),
                                        checked = config.gyroInvertX,
                                        onCheckedChange = { SettingsRepository.updateGyroInvertX(it) },
                                        scale = scale,
                                        onMoveLeftToCategory = moveFocusToCategory,
                                        testTag = "tv_setting_gyro_invert_x_row"
                                    )
                                }
                            }
                        }

                        item(key = "tv_set_layout_preset") {
                            val presets = GamepadLayoutPreset.entries
                            val curIdx = presets.indexOf(config.gamepadLayoutPreset).coerceAtLeast(0)
                            TvSettingSegmentRow(
                                title = config.tr("Bố cục nút bấm (Chuẩn Xbox / Đảo nút)", "Button Layout Preset"),
                                subtitle = presets[curIdx].localizedDesc(isEn),
                                options = presets.map { it.localizedTitle(isEn) },
                                selectedIndex = curIdx,
                                onSelect = { idx ->
                                    presets.getOrNull(idx)?.let { SettingsRepository.updateGamepadLayoutPreset(it) }
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_layout_preset_row"
                            )
                        }

                        item(key = "tv_set_phys_l_inner") {
                            val pct = (config.physLeftStickInnerDeadzone * 100).roundToInt()
                            TvSettingSliderRow(
                                title = config.tr("Cần trái thật · Vùng chết trong", "Physical Left Stick · Inner Deadzone"),
                                subtitle = config.tr("Tăng nhẹ nếu cần analog tay cầm bị trôi (0% – 30%).", "Increase slightly if stick drifts (0% – 30%)."),
                                valueText = "$pct%",
                                fraction = (config.physLeftStickInnerDeadzone / 0.30f).coerceIn(0f, 1f),
                                onStep = { dir ->
                                    val next = (config.physLeftStickInnerDeadzone + dir * 0.02f).coerceIn(0f, 0.30f)
                                    SettingsRepository.updatePhysLeftStickInnerDeadzone(next)
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_phys_l_inner_row"
                            )
                        }

                        item(key = "tv_set_phys_r_inner") {
                            val pct = (config.physRightStickInnerDeadzone * 100).roundToInt()
                            TvSettingSliderRow(
                                title = config.tr("Cần phải thật · Vùng chết trong", "Physical Right Stick · Inner Deadzone"),
                                subtitle = config.tr("Chống trôi tâm ngắm cho cần phải (0% – 30%).", "Prevents camera drift on right stick (0% – 30%)."),
                                valueText = "$pct%",
                                fraction = (config.physRightStickInnerDeadzone / 0.30f).coerceIn(0f, 1f),
                                onStep = { dir ->
                                    val next = (config.physRightStickInnerDeadzone + dir * 0.02f).coerceIn(0f, 0.30f)
                                    SettingsRepository.updatePhysRightStickInnerDeadzone(next)
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_phys_r_inner_row"
                            )
                        }

                        item(key = "tv_set_virtual_pad") {
                            TvSettingToggleRow(
                                title = config.tr("Bật tay cầm ảo (Khi dùng trên màn hình cảm ứng)", "Show Virtual Gamepad (Touchscreen)"),
                                subtitle = config.tr(
                                    "Tự động tắt khi đang ở chế độ giao diện TV.",
                                    "Automatically hidden while in TV UI mode."
                                ),
                                checked = config.showVirtualController,
                                onCheckedChange = { SettingsRepository.updateShowVirtualController(it) },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_virtual_pad_row"
                            )
                        }

                        item(key = "tv_set_auto_hide_virtual") {
                            TvSettingToggleRow(
                                title = config.tr("Tự ẩn tay cầm ảo khi cắm tay cầm thật", "Auto-Hide Virtual Gamepad on Controller"),
                                subtitle = config.tr(
                                    "Ẩn nút cảm ứng ngay khi phát hiện tay cầm Bluetooth hoặc USB.",
                                    "Hides on-screen buttons when a Bluetooth/USB controller connects."
                                ),
                                checked = config.autoHideVirtualOnPhysicalController,
                                onCheckedChange = { SettingsRepository.updateAutoHideVirtualOnPhysicalController(it) },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_auto_hide_virtual_row"
                            )
                        }

                        item(key = "tv_set_per_game_layout") {
                            val modeSubtitle = when (config.gamepadLayoutMode) {
                                GamepadLayoutMode.GLOBAL -> stringResource(R.string.gamepad_layout_mode_global_desc)
                                GamepadLayoutMode.AUTO_BY_GAME -> stringResource(R.string.gamepad_layout_mode_auto_desc)
                                GamepadLayoutMode.PER_GAME -> stringResource(R.string.gamepad_layout_mode_per_game_desc)
                            }
                            TvSettingSegmentRow(
                                title = stringResource(R.string.gamepad_layout_mode_title),
                                subtitle = modeSubtitle,
                                options = listOf(
                                    stringResource(R.string.gamepad_layout_mode_global),
                                    stringResource(R.string.gamepad_layout_mode_auto),
                                    stringResource(R.string.gamepad_layout_mode_per_game)
                                ),
                                selectedIndex = when (config.gamepadLayoutMode) {
                                    GamepadLayoutMode.GLOBAL -> 0
                                    GamepadLayoutMode.AUTO_BY_GAME -> 1
                                    GamepadLayoutMode.PER_GAME -> 2
                                },
                                onSelect = { idx ->
                                    val mode = when (idx) {
                                        0 -> GamepadLayoutMode.GLOBAL
                                        1 -> GamepadLayoutMode.AUTO_BY_GAME
                                        else -> GamepadLayoutMode.PER_GAME
                                    }
                                    SettingsRepository.updateGamepadLayoutMode(mode)
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_per_game_layout_row"
                            )
                        }

                        item(key = "tv_set_auto_sprint") {
                            TvSettingToggleRow(
                                title = config.tr("Đẩy kịch cần trái để chạy nhanh", "Push Left Stick to Auto-Sprint"),
                                subtitle = config.tr(
                                    "Tự kích hoạt L3 khi đẩy cần trái lên hết cỡ.",
                                    "Automatically triggers L3 when pushing left stick fully forward."
                                ),
                                checked = config.gamepadSprintLockEnabled,
                                onCheckedChange = { SettingsRepository.updateGamepadSprintLockEnabled(it) },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_auto_sprint_row"
                            )
                        }

                        item(key = "tv_set_reset_pad_layout") {
                            TvSettingActionRow(
                                title = config.tr("Đặt lại bố cục tay cầm mặc định", "Reset Gamepad Layout to Default"),
                                subtitle = config.tr(
                                    "Khôi phục vị trí và kích thước nút cảm ứng về mặc định.",
                                    "Restores virtual button positions and sizes to default."
                                ),
                                actionLabel = config.tr("Đặt lại", "Reset"),
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                onClick = { showResetGamepadConfirmDialog = true },
                                testTag = "tv_setting_reset_gamepad_row"
                            )
                        }
                    }

                    TvSettingsCategory.LANGUAGE -> {
                        item(key = "tv_set_auto_translate") {
                            TvSettingToggleRow(
                                title = config.tr("Tự động dịch giao diện trang Xbox", "Auto-translate Xbox Interface"),
                                subtitle = config.tr(
                                    "Dịch menu và thông báo trên trang Xbox Cloud sang ngôn ngữ đã chọn.",
                                    "Translates Xbox Cloud menus and prompts into your target language."
                                ),
                                checked = config.isEffectiveTranslateEnabled(),
                                onCheckedChange = { SettingsRepository.updateXcloudTranslate(it) },
                                scale = scale,
                                focusRequester = firstPaneItemFocusRequester,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_auto_translate_row"
                            )
                        }

                        item(key = "tv_set_translate_target") {
                            val translateOptions = listOf(
                                SettingsRepository.TRANSLATE_LANG_OFF to config.tr("Tắt", "Off"),
                                "vi" to "🇻🇳 Tiếng Việt",
                                "es" to "🇪🇸 Español",
                                "pt" to "🇧🇷 Português",
                                "fr" to "🇫🇷 Français",
                                "de" to "🇩🇪 Deutsch",
                                "ja" to "🇯🇵 日本語",
                                "ko" to "🇰🇷 한국어",
                                "zh-CN" to "🇨🇳 中文"
                            )
                            val curCode = if (config.isEffectiveTranslateEnabled()) {
                                config.getTargetTranslateLanguageCode()
                            } else {
                                SettingsRepository.TRANSLATE_LANG_OFF
                            }
                            val curIdx = translateOptions.indexOfFirst { it.first.equals(curCode, ignoreCase = true) }.coerceAtLeast(0)
                            TvSettingSliderRow(
                                title = config.tr("Ngôn ngữ dịch giao diện Xbox", "Xbox Translation Language"),
                                subtitle = config.tr("Dùng ◀ ▶ hoặc bấm A để đổi ngôn ngữ dịch.", "Use ◀ ▶ or press A to cycle translation language."),
                                valueText = translateOptions[curIdx].second,
                                fraction = curIdx.toFloat() / translateOptions.lastIndex.coerceAtLeast(1).toFloat(),
                                onStep = { dir ->
                                    val next = (curIdx + dir + translateOptions.size) % translateOptions.size
                                    SettingsRepository.updateTranslateLanguage(translateOptions[next].first)
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_translate_lang_row"
                            )
                        }

                        item(key = "tv_set_app_language") {
                            val appLangs = AppLanguage.visibleEntries
                            val effectiveLang = if (config.appLanguage.visibleInPicker) config.appLanguage else AppLanguage.ENGLISH
                            val curIdx = appLangs.indexOf(effectiveLang).coerceAtLeast(0)
                            TvSettingSliderRow(
                                title = config.tr("Ngôn ngữ ứng dụng Ravno", "Ravno App Language"),
                                subtitle = config.tr("Dùng ◀ ▶ hoặc bấm A để đổi ngôn ngữ hiển thị của ứng dụng.", "Use ◀ ▶ or press A to switch app language."),
                                valueText = "${effectiveLang.effectiveFlag()} ${effectiveLang.localizedTitle(isEn)}",
                                fraction = curIdx.toFloat() / appLangs.lastIndex.coerceAtLeast(1).toFloat(),
                                onStep = { dir ->
                                    val next = (curIdx + dir + appLangs.size) % appLangs.size
                                    SettingsRepository.updateAppLanguage(appLangs[next])
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_app_language_row"
                            )
                        }
                    }

                    TvSettingsCategory.RECORDING -> {
                        item(key = "tv_set_record_mode") {
                            val modes = com.example.data.RecordingCaptureEngine.entries
                            val curIdx = modes.indexOf(config.recordingCaptureEngine).coerceAtLeast(0)
                            TvSettingSegmentRow(
                                title = stringResource(R.string.record_mode_title),
                                subtitle = if (config.recordingCaptureEngine == com.example.data.RecordingCaptureEngine.DIRECT_STREAM) {
                                    stringResource(R.string.record_mode_xbox_desc)
                                } else {
                                    stringResource(R.string.record_mode_screen_desc)
                                },
                                options = listOf(
                                    stringResource(R.string.record_mode_screen_title),
                                    stringResource(R.string.record_mode_xbox_title)
                                ),
                                selectedIndex = curIdx,
                                onSelect = { idx ->
                                    modes.getOrNull(idx)?.let { SettingsRepository.updateRecordingCaptureEngine(it) }
                                },
                                scale = scale,
                                focusRequester = firstPaneItemFocusRequester,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_record_mode_row"
                            )
                        }

                        if (config.recordingCaptureEngine == com.example.data.RecordingCaptureEngine.DIRECT_STREAM) {
                            item(key = "tv_set_record_aspect") {
                                val aspects = com.example.data.RecordingStreamAspect.entries
                                val curIdx = aspects.indexOf(config.recordingStreamAspect).coerceAtLeast(0)
                                TvSettingSegmentRow(
                                    title = stringResource(R.string.record_aspect_title),
                                    subtitle = stringResource(R.string.record_aspect_note),
                                    options = listOf(
                                        stringResource(R.string.record_aspect_original),
                                        stringResource(R.string.record_aspect_crop),
                                        stringResource(R.string.record_aspect_stretch)
                                    ),
                                    selectedIndex = curIdx,
                                    onSelect = { idx ->
                                        aspects.getOrNull(idx)?.let { SettingsRepository.updateRecordingStreamAspect(it) }
                                    },
                                    scale = scale,
                                    onMoveLeftToCategory = moveFocusToCategory,
                                    testTag = "tv_setting_record_aspect_row"
                                )
                            }
                        }

                        item(key = "tv_set_record_quality") {
                            val qualities = ScreenRecordQuality.entries
                            val curIdx = qualities.indexOf(config.screenRecordQuality).coerceAtLeast(0)
                            TvSettingSegmentRow(
                                title = stringResource(R.string.qs_record_quality),
                                subtitle = config.tr(
                                    "Quay trực tiếp luồng video WebRTC không làm tụt FPS khi chơi.",
                                    "Records the WebRTC video stream directly without dropping in-game FPS."
                                ),
                                options = qualities.map { it.localizedShort(isEn) },
                                selectedIndex = curIdx,
                                onSelect = { idx ->
                                    qualities.getOrNull(idx)?.let { SettingsRepository.updateScreenRecordQuality(it) }
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_setting_record_quality_row"
                            )
                        }
                    }

                    TvSettingsCategory.ADVANCED -> {
                        // 1. Giao diện: Tự động / Điện thoại / TV (Yêu cầu Đợt 2 & Đợt 5)
                        item(key = "tv_adv_ui_mode") {
                            val modes = AppUiMode.entries
                            val curIdx = modes.indexOf(config.appUiMode).coerceAtLeast(0)
                            TvSettingSegmentRow(
                                title = config.tr("Giao diện", "Interface"),
                                subtitle = config.tr(
                                    "Tự động nhận biết TV hoặc chuyển thủ công ngay lập tức giữa Điện thoại và TV.",
                                    "Auto-detect TV or switch immediately between Phone and TV interface."
                                ),
                                options = modes.map { config.tr(it.titleVi, it.titleEn) },
                                selectedIndex = curIdx,
                                onSelect = { idx ->
                                    modes.getOrNull(idx)?.let { SettingsRepository.updateAppUiMode(it) }
                                },
                                scale = scale,
                                focusRequester = firstPaneItemFocusRequester,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_adv_setting_ui_mode_row"
                            )
                        }

                        item(key = "tv_adv_transition_sound") {
                            TvSettingToggleRow(
                                title = stringResource(R.string.settings_transition_sound_title),
                                subtitle = stringResource(R.string.settings_transition_sound_desc),
                                checked = config.transitionSoundEnabled,
                                onCheckedChange = { SettingsRepository.updateTransitionSoundEnabled(it) },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_adv_transition_sound_row"
                            )
                        }

                        // 1b. Kết nối Ravno Pad không cần chung Wi-Fi (mặc định tắt, mã 10 chữ số mã hóa hai đầu)
                        item(key = "tv_adv_remote_pad_toggle") {
                            TvSettingToggleRow(
                                title = stringResource(R.string.remote_pad_adv_title),
                                subtitle = stringResource(R.string.remote_pad_adv_desc),
                                checked = remotePadServerState.remoteRelayEnabled,
                                onCheckedChange = { wantEnable ->
                                    if (wantEnable) {
                                        showEnableRemotePadConfirmDialog = true
                                    } else {
                                        RemotePadTvServer.disableRemoteRelay()
                                    }
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_adv_remote_pad_toggle_row"
                            )
                        }

                        if (remotePadServerState.remoteRelayEnabled) {
                            item(key = "tv_adv_remote_pad_code_card") {
                                TvRemotePadAdvancedCodeCard(
                                    serverState = remotePadServerState,
                                    scale = scale,
                                    onRegenerateCode = { RemotePadTvServer.regenerateRemoteCode() },
                                    onOpenPairingDialog = { showRemotePadDialog = true },
                                    onTurnOff = { RemotePadTvServer.disableRemoteRelay() }
                                )
                            }
                        }

                        // 2. Màu sắc hình ảnh (Độ tương phản, Độ tươi màu, Độ sáng) + Đặt lại màu
                        item(key = "tv_adv_contrast") {
                            TvSettingSliderRow(
                                title = config.tr("Độ tương phản hình ảnh", "Video Contrast"),
                                subtitle = config.tr("Chỉnh độ sâu vùng sáng/tối (80% – 140%).", "Adjust light/dark contrast (80% – 140%)."),
                                valueText = "${config.videoContrast}%",
                                fraction = ((config.videoContrast - 80) / 60f).coerceIn(0f, 1f),
                                onStep = { dir ->
                                    SettingsRepository.updateVideoContrast((config.videoContrast + dir * 5).coerceIn(80, 140))
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_adv_contrast_row"
                            )
                        }

                        item(key = "tv_adv_saturation") {
                            TvSettingSliderRow(
                                title = config.tr("Độ tươi màu", "Color Saturation"),
                                subtitle = config.tr("Tăng độ rực rỡ màu sắc trên màn hình TV (80% – 150%).", "Boost color vibrancy on TV (80% – 150%)."),
                                valueText = "${config.videoSaturation}%",
                                fraction = ((config.videoSaturation - 80) / 70f).coerceIn(0f, 1f),
                                onStep = { dir ->
                                    SettingsRepository.updateVideoSaturation((config.videoSaturation + dir * 5).coerceIn(80, 150))
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_adv_saturation_row"
                            )
                        }

                        item(key = "tv_adv_brightness") {
                            TvSettingSliderRow(
                                title = config.tr("Độ sáng hình ảnh", "Video Brightness"),
                                subtitle = config.tr("Làm sáng các cảnh tối trong game (80% – 130%).", "Brighten dark scenes in game (80% – 130%)."),
                                valueText = "${config.videoBrightness}%",
                                fraction = ((config.videoBrightness - 80) / 50f).coerceIn(0f, 1f),
                                onStep = { dir ->
                                    SettingsRepository.updateVideoBrightness((config.videoBrightness + dir * 5).coerceIn(80, 130))
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_adv_brightness_row"
                            )
                        }

                        item(key = "tv_adv_reset_colors") {
                            TvSettingActionRow(
                                title = config.tr("Đặt lại màu sắc mặc định", "Reset Video Colors to Default"),
                                subtitle = config.tr("Đưa Tương phản, Tươi màu và Độ sáng về 100%.", "Restore Contrast, Saturation, and Brightness to 100%."),
                                actionLabel = config.tr("Đặt lại 100%", "Reset 100%"),
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                onClick = {
                                    SettingsRepository.resetVideoDisplayDefaults()
                                    com.example.ui.components.NoticeCenter.success(
                                        context.getString(R.string.notice_video_colors_reset)
                                    )
                                },
                                testTag = "tv_adv_reset_colors_row"
                            )
                        }

                        item(key = "tv_adv_low_end") {
                            TvSettingToggleRow(
                                title = config.tr("Chế độ máy yếu & Tiết kiệm pin", "Low-End & Battery Saver Mode"),
                                subtitle = config.tr(
                                    "Dùng mức 720p nhẹ và tắt hiệu ứng phụ cho TV Box cấu hình thấp.",
                                    "Uses lightweight 720p stream and reduced effects for low-spec TV boxes."
                                ),
                                checked = config.lowEndDeviceMode && config.gpuLoadReductionEnabled,
                                onCheckedChange = { enabled ->
                                    SettingsRepository.updateLowEndDeviceMode(enabled)
                                    SettingsRepository.updateGpuLoadReductionEnabled(enabled)
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_adv_low_end_row"
                            )
                        }

                        // 3. Đổi nút tay cầm thật (Remap) & Tổ hợp phím tắt View + nút
                        item(key = "tv_adv_remap_header") {
                            val activeButtonMap = remember(config.physicalGamepadButtonMap) {
                                SettingsRepository.parsePhysicalButtonMap(config.physicalGamepadButtonMap)
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape((16.dp * scale).coerceAtLeast(12.dp)))
                                    .background(TvSurface)
                                    .padding((18.dp * scale).coerceAtLeast(12.dp)),
                                verticalArrangement = Arrangement.spacedBy((10.dp * scale).coerceAtLeast(8.dp))
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = config.tr("Đổi nút cho tay cầm thật (Remap)", "Physical Controller Button Remapping"),
                                            color = TvInk,
                                            fontFamily = SpaceGroteskFontFamily,
                                            fontSize = (17.5f * scale).coerceAtLeast(14f).sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = config.tr("Bấm A vào nút bất kỳ để gán sang tín hiệu nút Xbox khác.", "Press A on any button to map it to another Xbox button."),
                                            color = TvMuted,
                                            fontSize = (13.5f * scale).coerceAtLeast(11f).sp
                                        )
                                    }
                                    TvChip(
                                        text = config.tr("Đặt lại", "Reset"),
                                        selected = false,
                                        scale = scale * 0.85f,
                                        onClick = {
                                            SettingsRepository.resetPhysicalGamepadButtonMap()
                                            com.example.ui.components.NoticeCenter.success(
                                                context.getString(R.string.notice_physical_remap_reset)
                                            )
                                        }
                                    )
                                }

                                SettingsRepository.STANDARD_GAMEPAD_BUTTONS.chunked(4).forEach { rowButtons ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp))
                                    ) {
                                        rowButtons.forEachIndexed { colIdx, (btnIdx, shortName, _) ->
                                            val mappedTarget = activeButtonMap[btnIdx] ?: btnIdx
                                            val targetLabel = SettingsRepository.getGamepadButtonShortLabel(mappedTarget)
                                            val isRemapped = mappedTarget != btnIdx
                                            val btnCorner = (10.dp * scale).coerceAtLeast(8.dp)
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(btnCorner))
                                                    .background(if (isRemapped) TvSel else TvSurface2)
                                                    .gamepadClickable(
                                                        cornerRadius = btnCorner,
                                                        onStepHorizontalConsumed = if (colIdx == 0) {
                                                            { dir ->
                                                                if (dir < 0) {
                                                                    moveFocusToCategory()
                                                                    true
                                                                } else {
                                                                    false
                                                                }
                                                            }
                                                        } else null,
                                                        onClick = { activeRemapSourceBtn = btnIdx }
                                                    )
                                                    .padding(vertical = (8.dp * scale).coerceAtLeast(6.dp), horizontal = (6.dp * scale).coerceAtLeast(4.dp)),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Text(
                                                    text = shortName,
                                                    color = TvMuted,
                                                    fontSize = (12f * scale).coerceAtLeast(10f).sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = if (isRemapped) "→ $targetLabel" else targetLabel,
                                                    color = if (isRemapped) TvAccent else TvInk,
                                                    fontSize = (14f * scale).coerceAtLeast(11.5f).sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                        repeat(4 - rowButtons.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "tv_adv_shortcuts_toggle") {
                            TvSettingToggleRow(
                                title = config.tr("Tổ hợp phím tắt trên tay cầm (Giữ View + nút)", "Controller Combo Shortcuts (Hold View + Button)"),
                                subtitle = config.tr(
                                    "Giữ View 400ms + bấm nút phụ để bật/tắt thông số luồng hoặc quay màn hình.",
                                    "Hold View 400ms + press trigger button to toggle stream stats or recording."
                                ),
                                checked = config.controllerShortcutsEnabled,
                                onCheckedChange = { SettingsRepository.updateControllerShortcutsEnabled(it) },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_adv_controller_shortcuts_row"
                            )
                        }

                        if (config.controllerShortcutsEnabled) {
                            item(key = "tv_adv_shortcut_stats") {
                                val btnShort = SettingsRepository.getGamepadButtonShortLabel(config.shortcutToggleStatsButton)
                                TvSettingActionRow(
                                    title = config.tr("Phím tắt: Ẩn / hiện thông số luồng", "Shortcut: Show / Hide Stream Stats"),
                                    subtitle = config.tr("Bấm A để đổi nút kích hoạt.", "Press A to change trigger button."),
                                    actionLabel = "View + $btnShort",
                                    scale = scale,
                                    onMoveLeftToCategory = moveFocusToCategory,
                                    onClick = { activeShortcutTargetAction = "toggle_stats" },
                                    testTag = "tv_adv_shortcut_stats_row"
                                )
                            }
                            item(key = "tv_adv_shortcut_record") {
                                val btnShort = SettingsRepository.getGamepadButtonShortLabel(config.shortcutToggleRecordingButton)
                                TvSettingActionRow(
                                    title = config.tr("Phím tắt: Bật / tắt quay màn hình", "Shortcut: Start / Stop Recording"),
                                    subtitle = config.tr("Bấm A để đổi nút kích hoạt.", "Press A to change trigger button."),
                                    actionLabel = "View + $btnShort",
                                    scale = scale,
                                    onMoveLeftToCategory = moveFocusToCategory,
                                    onClick = { activeShortcutTargetAction = "toggle_recording" },
                                    testTag = "tv_adv_shortcut_record_row"
                                )
                            }
                        }

                        // 4. Song ngữ & Thị trường Xbox Cloud
                        item(key = "tv_adv_bilingual") {
                            TvSettingToggleRow(
                                title = config.tr("Chế độ dịch song ngữ (Bản dịch + Gốc)", "Bilingual Translation Mode"),
                                subtitle = config.tr(
                                    "Hiện kèm từ gốc tiếng Anh trong ngoặc đơn.",
                                    "Displays original text in parentheses alongside translation."
                                ),
                                checked = config.bilingualMode,
                                onCheckedChange = { SettingsRepository.updateBilingualMode(it) },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_adv_bilingual_row"
                            )
                        }

                        item(key = "tv_adv_market") {
                            val marketOptions = listOf("en-US" to "🇺🇸 en-US (Mặc định)") +
                                POPULAR_XBOX_LANGUAGES.filter { !it.code.equals("en-US", ignoreCase = true) }
                                    .map { it.code to "${it.flag} ${it.code}" }
                            val effectiveMarket = config.getEffectiveLocale()
                            val curIdx = marketOptions.indexOfFirst { it.first.equals(effectiveMarket, ignoreCase = true) }.coerceAtLeast(0)
                            TvSettingSliderRow(
                                title = config.tr("Thị trường trang Xbox Cloud", "Xbox Storefront Market"),
                                subtitle = config.tr(
                                    "Khuyên dùng en-US để tránh lỗi chuyển hướng vùng.",
                                    "Recommended: en-US to prevent unsupported region redirects."
                                ),
                                valueText = marketOptions[curIdx].second,
                                fraction = curIdx.toFloat() / marketOptions.lastIndex.coerceAtLeast(1).toFloat(),
                                onStep = { dir ->
                                    val next = (curIdx + dir + marketOptions.size) % marketOptions.size
                                    val chosen = marketOptions[next].first
                                    if (chosen.equals("en-US", ignoreCase = true)) {
                                        SettingsRepository.resetXboxMarketToDefault()
                                    } else {
                                        SettingsRepository.updateCustomLocale(chosen)
                                    }
                                },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_adv_market_row"
                            )
                        }

                        // 5. Công tắc mạng kỹ thuật
                        item(key = "tv_adv_globalping") {
                            TvSettingToggleRow(
                                title = config.tr("Ước lượng độ trễ qua trạm Globalping", "Estimate Ping via Globalping Probe"),
                                subtitle = config.tr(
                                    "Đo tham khảo từ trạm gần nhất cho máy chủ đang chọn.",
                                    "Reference probe from nearest station for selected server."
                                ),
                                checked = config.enableGlobalpingProbe,
                                onCheckedChange = { SettingsRepository.updateEnableGlobalpingProbe(it) },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_adv_globalping_row"
                            )
                        }

                        item(key = "tv_adv_geoip_https") {
                            TvSettingToggleRow(
                                title = config.tr("Dịch vụ tra IP dự phòng qua HTTPS", "Fallback HTTPS IP Lookup"),
                                subtitle = config.tr(
                                    "Chỉ gọi khi IP chưa có trong cơ sở dữ liệu DB-IP Lite trên máy.",
                                    "Used only when an IP is not in local DB-IP Lite database."
                                ),
                                checked = config.enableGeoIpHttpsFallback,
                                onCheckedChange = { SettingsRepository.updateEnableGeoIpHttpsFallback(it) },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_adv_geoip_https_row"
                            )
                        }

                        item(key = "tv_adv_copy_diag") {
                            TvSettingActionRow(
                                title = config.tr("Sao chép báo cáo chẩn đoán", "Copy Diagnostic Report"),
                                subtitle = config.tr(
                                    "Sao chép thông tin cấu hình & mạng vào bộ nhớ tạm.",
                                    "Copies configuration and network report to clipboard."
                                ),
                                actionLabel = config.tr("Sao chép", "Copy"),
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                onClick = {
                                    val reportText = AppLogger.buildDiagnosticReport(
                                        context = context,
                                        config = config,
                                        vpnState = vpnState
                                    )
                                    try {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        clipboard?.setPrimaryClip(ClipData.newPlainText("Ravno Diagnostic Report", reportText))
                                        com.example.ui.components.NoticeCenter.success(
                                            context.getString(R.string.notice_diagnostic_copied)
                                        )
                                    } catch (_: Exception) {}
                                },
                                testTag = "tv_adv_copy_diag_row"
                            )
                        }

                        item(key = "tv_adv_restore_defaults") {
                            TvSettingActionRow(
                                title = config.tr("Khôi phục mặc định (Mục Nâng cao)", "Restore Defaults (Advanced Only)"),
                                subtitle = config.tr(
                                    "Đặt lại các tùy chỉnh nâng cao, giữ nguyên đăng nhập Xbox và lịch sử chơi.",
                                    "Resets advanced options while keeping Xbox login and play history."
                                ),
                                actionLabel = config.tr("Khôi phục", "Restore"),
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                onClick = { showResetAdvancedConfirmDialog = true },
                                testTag = "tv_adv_restore_defaults_row"
                            )
                        }
                    }

                    TvSettingsCategory.INFO -> {
                        item(key = "tv_info_log") {
                            TvSettingActionRow(
                                title = config.tr("Nhật ký hệ thống", "System Activity Log"),
                                subtitle = config.tr("Theo dõi sự kiện ứng dụng, mạng và trạm đo.", "View app, network, and server probe logs."),
                                actionLabel = config.tr("Mở nhật ký", "Open Log"),
                                scale = scale,
                                focusRequester = firstPaneItemFocusRequester,
                                onMoveLeftToCategory = moveFocusToCategory,
                                onClick = { showAppLogDialog = true },
                                testTag = "tv_info_log_row"
                            )
                        }

                        item(key = "tv_info_detailed_log_toggle") {
                            TvSettingToggleRow(
                                title = stringResource(R.string.log_detailed_toggle_title),
                                subtitle = stringResource(R.string.log_detailed_toggle_desc),
                                checked = config.detailedLoggingEnabled,
                                onCheckedChange = { SettingsRepository.updateDetailedLoggingEnabled(it) },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_info_detailed_log_row"
                            )
                        }

                        item(key = "tv_info_update") {
                            com.example.ui.components.UnifiedUpdateStatusRow(
                                updateState = updateState,
                                currentVersionName = currentVersionName,
                                title = stringResource(R.string.update_section_title),
                                isTv = true,
                                tvScale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                onActionClick = {
                                    if (updateState is UpdateCheckState.UpdateAvailable) {
                                        UpdateChecker.openUpdateDialog()
                                    } else {
                                        UpdateChecker.checkNowManual(context)
                                    }
                                },
                                rowTestTag = "tv_info_update_row"
                            )
                        }

                        item(key = "tv_info_auto_update_toggle") {
                            TvSettingToggleRow(
                                title = config.tr("Tự kiểm tra bản mới khi mở app", "Auto-check for Updates on Launch"),
                                subtitle = config.tr("Tự kiểm tra ngầm mỗi lần mở ứng dụng.", "Automatically checks in the background every time you open the app."),
                                checked = config.autoCheckUpdatesOnLaunch,
                                onCheckedChange = { SettingsRepository.updateAutoCheckUpdatesOnLaunch(it) },
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                testTag = "tv_info_auto_update_row"
                            )
                        }

                        item(key = "tv_info_qr") {
                            TvSettingActionRow(
                                title = config.tr("Mã QR và chia sẻ", "QR Code & Share"),
                                subtitle = config.tr("Quét mã QR bằng điện thoại để mở trang tải xuống.", "Scan QR code with your phone to open download page."),
                                actionLabel = config.tr("Hiện mã QR", "Show QR"),
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                onClick = { showWebPortalDialog = true },
                                testTag = "tv_info_qr_row"
                            )
                        }

                        item(key = "tv_info_guide") {
                            TvSettingActionRow(
                                title = config.tr("Hướng dẫn sử dụng", "User Guide"),
                                subtitle = config.tr("Cách dùng VPN mở khóa vùng, tay cầm và menu nổi.", "How to use region unlock VPN, controller, and quick menu."),
                                actionLabel = config.tr("Xem hướng dẫn", "Open Guide"),
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                onClick = { onOpenGuide(GuideSection.QUICK_START) },
                                testTag = "tv_info_guide_row"
                            )
                        }

                        item(key = "tv_info_terms") {
                            TvSettingActionRow(
                                title = config.tr("Điều khoản và quyền riêng tư", "Terms & Privacy Policy"),
                                subtitle = config.tr("Đọc đầy đủ 15 mục điều khoản ngay trong ứng dụng.", "Read all 15 sections in-app."),
                                actionLabel = config.tr("Xem 15 mục", "Read Terms"),
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                onClick = { showFullTermsDialog = true },
                                testTag = "tv_info_terms_row"
                            )
                        }

                        item(key = "tv_info_clear_cookies") {
                            TvSettingActionRow(
                                title = config.tr("Xóa phiên và đăng nhập lại Xbox", "Sign Out & Clear Xbox Session"),
                                subtitle = config.tr("Xóa cookie đăng nhập WebView để đổi tài khoản Microsoft/Xbox.", "Clear saved WebView cookies to switch Microsoft/Xbox account."),
                                actionLabel = config.tr("Xóa phiên", "Sign Out"),
                                titleColor = TvDanger,
                                scale = scale,
                                onMoveLeftToCategory = moveFocusToCategory,
                                onClick = { showClearCookiesConfirmDialog = true },
                                testTag = "tv_info_clear_cookies_row"
                            )
                        }
                    }
                }
            }
        }
    }

    if (showWebPortalDialog) {
        WebDownloadPortalDialog(onDismiss = { showWebPortalDialog = false })
    }

    if (showRemotePadDialog) {
        TvRemotePadDialog(
            config = config,
            onDismiss = { showRemotePadDialog = false }
        )
    }

    if (showAppLogDialog) {
        AppLogDialog(isEn = isEn, onDismiss = { showAppLogDialog = false })
    }

    if (showFullTermsDialog) {
        FullTermsInAppDialog(
            isEn = config.isEnglishUI(),
            onOpenExternalBrowser = {
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://muitenvn.github.io/Ravno-App/terms.html")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                } catch (_: Exception) {}
            },
            onDismiss = { showFullTermsDialog = false }
        )
    }

    if (showResetAdvancedConfirmDialog) {
        AdaptiveConfirmPopupDialog(
            title = stringResource(R.string.confirm_reset_advanced_title),
            message = stringResource(R.string.confirm_reset_advanced_msg_tv),
            confirmText = stringResource(R.string.confirm_reset_advanced_btn),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                SettingsRepository.resetAdvancedSettingsOnly()
                showResetAdvancedConfirmDialog = false
                com.example.ui.components.NoticeCenter.success(
                    context.getString(R.string.notice_advanced_restored)
                )
            },
            onDismiss = { showResetAdvancedConfirmDialog = false },
            dialogTestTag = "tv_reset_advanced_dialog",
            confirmButtonTestTag = "tv_reset_advanced_dialog_confirm_btn",
            dismissButtonTestTag = "tv_reset_advanced_dialog_cancel_btn",
            confirmVariant = PopupButtonVariant.DANGER,
            defaultFocusOnDismiss = true
        )
    }

    if (showResetGamepadConfirmDialog) {
        AdaptiveConfirmPopupDialog(
            title = stringResource(R.string.confirm_reset_gamepad_title),
            message = stringResource(R.string.confirm_reset_gamepad_msg_tv),
            confirmText = stringResource(R.string.confirm_reset_gamepad_btn),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                SettingsRepository.clearAllPerGameLayouts()
                SettingsRepository.resetGamepadCustomOffsets()
                showResetGamepadConfirmDialog = false
                com.example.ui.components.NoticeCenter.success(
                    context.getString(R.string.notice_gamepad_layouts_reset)
                )
            },
            onDismiss = { showResetGamepadConfirmDialog = false },
            dialogTestTag = "tv_reset_gamepad_dialog",
            confirmButtonTestTag = "tv_reset_gamepad_dialog_confirm_btn",
            dismissButtonTestTag = "tv_reset_gamepad_dialog_cancel_btn",
            confirmVariant = PopupButtonVariant.DANGER,
            defaultFocusOnDismiss = true
        )
    }

    if (showClearCookiesConfirmDialog) {
        AdaptiveConfirmPopupDialog(
            title = stringResource(R.string.confirm_clear_cookies_title),
            message = stringResource(R.string.confirm_clear_cookies_msg),
            confirmText = stringResource(R.string.confirm_clear_cookies_btn),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                showClearCookiesConfirmDialog = false
                onClearCookies()
            },
            onDismiss = { showClearCookiesConfirmDialog = false },
            dialogTestTag = "tv_clear_cookies_dialog",
            confirmButtonTestTag = "tv_clear_cookies_dialog_confirm_btn",
            dismissButtonTestTag = "tv_clear_cookies_dialog_cancel_btn",
            confirmVariant = PopupButtonVariant.DANGER,
            defaultFocusOnDismiss = true
        )
    }

    if (showEnableRemotePadConfirmDialog) {
        AdaptiveConfirmPopupDialog(
            title = stringResource(R.string.remote_pad_confirm_title),
            message = stringResource(R.string.remote_pad_confirm_desc),
            confirmText = stringResource(R.string.remote_pad_confirm_enable),
            dismissText = stringResource(R.string.remote_pad_confirm_cancel),
            onConfirm = {
                showEnableRemotePadConfirmDialog = false
                RemotePadTvServer.enableRemoteRelay(context)
            },
            onDismiss = { showEnableRemotePadConfirmDialog = false },
            dialogTestTag = "tv_enable_remote_pad_dialog",
            confirmButtonTestTag = "tv_enable_remote_pad_dialog_confirm_btn",
            dismissButtonTestTag = "tv_enable_remote_pad_dialog_cancel_btn",
            confirmVariant = PopupButtonVariant.PRIMARY,
            defaultFocusOnDismiss = true
        )
    }

    if (showVisualControllerMapper) {
        com.example.ui.components.VisualControllerMapperDialog(
            config = config,
            controllerName = gamepadStatus.controllerName,
            hasPhysicalController = gamepadStatus.hasPhysicalController,
            onDismiss = { showVisualControllerMapper = false }
        )
    }

    if (activeRemapSourceBtn != null) {
        val srcIdx = activeRemapSourceBtn ?: 0
        com.example.ui.components.AdaptiveGamepadRemapDialog(
            srcIdx = srcIdx,
            isEn = isEn,
            physicalGamepadButtonMap = config.physicalGamepadButtonMap,
            onSelectDestButton = { dstIdx ->
                SettingsRepository.updatePhysicalGamepadSingleButtonMap(srcIdx, dstIdx)
            },
            onDismiss = { activeRemapSourceBtn = null }
        )
    }

    if (activeShortcutTargetAction != null) {
        val actionKey = activeShortcutTargetAction ?: ""
        com.example.ui.components.AdaptiveGamepadShortcutDialog(
            isEn = isEn,
            onSelectButton = { btnIdx ->
                when (actionKey) {
                    "toggle_stats" -> SettingsRepository.updateShortcutToggleStatsButton(btnIdx)
                    "toggle_virtual_pad" -> SettingsRepository.updateShortcutToggleVirtualPadButton(btnIdx)
                    "toggle_recording" -> SettingsRepository.updateShortcutToggleRecordingButton(btnIdx)
                }
            },
            onDismiss = { activeShortcutTargetAction = null }
        )
    }
}

@Composable
private fun TvSettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    scale: Float,
    focusRequester: FocusRequester? = null,
    onMoveLeftToCategory: (() -> Unit)? = null,
    testTag: String
) {
    val corner = (12.dp * scale).coerceAtLeast(9.dp)
    val rowShape = RoundedCornerShape(corner)
    var isFocused by remember { mutableStateOf(false) }
    val showFocus = isFocused &&
        (com.example.ui.components.GamepadUiNavigation.isGamepadModeActive ||
            com.example.ui.components.GamepadUiNavigation.keepFocusVisibleInTvMode)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = (58.dp * scale).coerceAtLeast(48.dp))
            .clip(rowShape)
            .background(if (showFocus) TvSel else TvSurface)
            .border(
                width = if (showFocus) TvFocusBorderWidth else 1.dp,
                color = if (showFocus) TvAccent else TvLine,
                shape = rowShape
            )
            .let { mod -> if (focusRequester != null) mod.focusRequester(focusRequester) else mod }
            .onFocusChanged { isFocused = it.isFocused }
            .gamepadClickable(
                cornerRadius = corner,
                focusBorderColor = TvAccent,
                onStepHorizontalConsumed = { dir ->
                    if (dir < 0) {
                        if (checked) {
                            onCheckedChange(false)
                            true
                        } else if (onMoveLeftToCategory != null) {
                            onMoveLeftToCategory()
                            true
                        } else {
                            false
                        }
                    } else {
                        if (!checked) {
                            onCheckedChange(true)
                        }
                        true
                    }
                },
                onClick = { onCheckedChange(!checked) }
            )
            .padding(
                horizontal = (16.dp * scale).coerceAtLeast(12.dp),
                vertical = (10.dp * scale).coerceAtLeast(8.dp)
            )
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy((3.dp * scale).coerceAtLeast(2.dp))
        ) {
            Text(
                text = title,
                color = if (showFocus) TvAccent else TvInk,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = (15f * scale).coerceAtLeast(12.5f).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = if (showFocus) TvInk.copy(alpha = 0.85f) else TvMuted,
                    fontSize = (12.5f * scale).coerceAtLeast(10.5f).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width((12.dp * scale).coerceAtLeast(8.dp)))
        TvSwitch(checked = checked, scale = scale)
    }
}

@Composable
private fun TvSettingSegmentRow(
    title: String,
    subtitle: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    scale: Float,
    focusRequester: FocusRequester? = null,
    onMoveLeftToCategory: (() -> Unit)? = null,
    testTag: String
) {
    val corner = (12.dp * scale).coerceAtLeast(9.dp)
    val rowShape = RoundedCornerShape(corner)
    var isFocused by remember { mutableStateOf(false) }
    val showFocus = isFocused &&
        (com.example.ui.components.GamepadUiNavigation.isGamepadModeActive ||
            com.example.ui.components.GamepadUiNavigation.keepFocusVisibleInTvMode)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = (58.dp * scale).coerceAtLeast(48.dp))
            .clip(rowShape)
            .background(if (showFocus) TvSel else TvSurface)
            .border(
                width = if (showFocus) TvFocusBorderWidth else 1.dp,
                color = if (showFocus) TvAccent else TvLine,
                shape = rowShape
            )
            .let { mod -> if (focusRequester != null) mod.focusRequester(focusRequester) else mod }
            .onFocusChanged { isFocused = it.isFocused }
            .gamepadClickable(
                cornerRadius = corner,
                focusBorderColor = TvAccent,
                onStepHorizontalConsumed = { dir ->
                    if (dir < 0 && selectedIndex <= 0) {
                        if (onMoveLeftToCategory != null) {
                            onMoveLeftToCategory()
                            true
                        } else {
                            false
                        }
                    } else {
                        val next = (selectedIndex + dir).coerceIn(0, options.lastIndex)
                        if (next != selectedIndex) onSelect(next)
                        true
                    }
                },
                onClick = {
                    val next = (selectedIndex + 1) % options.size
                    onSelect(next)
                }
            )
            .padding(
                horizontal = (16.dp * scale).coerceAtLeast(12.dp),
                vertical = (10.dp * scale).coerceAtLeast(8.dp)
            )
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy((3.dp * scale).coerceAtLeast(2.dp))
        ) {
            Text(
                text = title,
                color = if (showFocus) TvAccent else TvInk,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = (15f * scale).coerceAtLeast(12.5f).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = if (showFocus) TvInk.copy(alpha = 0.85f) else TvMuted,
                    fontSize = (12.5f * scale).coerceAtLeast(10.5f).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width((12.dp * scale).coerceAtLeast(8.dp)))
        TvSegmentedControl(
            options = options,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            scale = scale,
            containerColor = TvSurface2,
            focusableItems = false
        )
    }
}

@Composable
private fun TvSettingSliderRow(
    title: String,
    subtitle: String,
    valueText: String,
    fraction: Float,
    onStep: (Int) -> Unit,
    scale: Float,
    focusRequester: FocusRequester? = null,
    onMoveLeftToCategory: (() -> Unit)? = null,
    testTag: String
) {
    val corner = (12.dp * scale).coerceAtLeast(9.dp)
    val rowShape = RoundedCornerShape(corner)
    var isFocused by remember { mutableStateOf(false) }
    val showFocus = isFocused &&
        (com.example.ui.components.GamepadUiNavigation.isGamepadModeActive ||
            com.example.ui.components.GamepadUiNavigation.keepFocusVisibleInTvMode)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = (58.dp * scale).coerceAtLeast(48.dp))
            .clip(rowShape)
            .background(if (showFocus) TvSel else TvSurface)
            .border(
                width = if (showFocus) TvFocusBorderWidth else 1.dp,
                color = if (showFocus) TvAccent else TvLine,
                shape = rowShape
            )
            .let { mod -> if (focusRequester != null) mod.focusRequester(focusRequester) else mod }
            .onFocusChanged { isFocused = it.isFocused }
            .gamepadClickable(
                cornerRadius = corner,
                focusBorderColor = TvAccent,
                onStepHorizontalConsumed = { dir ->
                    if (dir < 0 && fraction <= 0.001f && onMoveLeftToCategory != null) {
                        onMoveLeftToCategory()
                        true
                    } else {
                        onStep(dir)
                        true
                    }
                },
                onClick = { onStep(1) }
            )
            .padding(
                horizontal = (16.dp * scale).coerceAtLeast(12.dp),
                vertical = (10.dp * scale).coerceAtLeast(8.dp)
            )
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy((3.dp * scale).coerceAtLeast(2.dp))
        ) {
            Text(
                text = title,
                color = if (showFocus) TvAccent else TvInk,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = (15f * scale).coerceAtLeast(12.5f).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = if (showFocus) TvInk.copy(alpha = 0.85f) else TvMuted,
                    fontSize = (12.5f * scale).coerceAtLeast(10.5f).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width((12.dp * scale).coerceAtLeast(8.dp)))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(5.dp))
        ) {
            Box(
                modifier = Modifier
                    .width((96.dp * scale).coerceIn(68.dp, 130.dp))
                    .height((8.dp * scale).coerceAtLeast(6.dp))
                    .clip(CircleShape)
                    .background(Color(0xFF233029))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fraction.coerceIn(0.05f, 1f))
                        .clip(CircleShape)
                        .background(TvAccent)
                )
            }
            Text(
                text = valueText,
                color = TvInk,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = (13f * scale).coerceAtLeast(11f).sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TvSettingActionRow(
    title: String,
    subtitle: String,
    actionLabel: String,
    scale: Float,
    titleColor: Color = TvInk,
    focusRequester: FocusRequester? = null,
    onMoveLeftToCategory: (() -> Unit)? = null,
    onClick: () -> Unit,
    testTag: String
) {
    val corner = (12.dp * scale).coerceAtLeast(9.dp)
    val rowShape = RoundedCornerShape(corner)
    var isFocused by remember { mutableStateOf(false) }
    val showFocus = isFocused &&
        (com.example.ui.components.GamepadUiNavigation.isGamepadModeActive ||
            com.example.ui.components.GamepadUiNavigation.keepFocusVisibleInTvMode)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = (58.dp * scale).coerceAtLeast(48.dp))
            .clip(rowShape)
            .background(if (showFocus) TvSel else TvSurface)
            .border(
                width = if (showFocus) TvFocusBorderWidth else 1.dp,
                color = if (showFocus) (if (titleColor == TvDanger) TvDanger else TvAccent) else TvLine,
                shape = rowShape
            )
            .let { mod -> if (focusRequester != null) mod.focusRequester(focusRequester) else mod }
            .onFocusChanged { isFocused = it.isFocused }
            .gamepadClickable(
                cornerRadius = corner,
                focusBorderColor = if (titleColor == TvDanger) TvDanger else TvAccent,
                onStepHorizontalConsumed = { dir ->
                    if (dir < 0 && onMoveLeftToCategory != null) {
                        onMoveLeftToCategory()
                        true
                    } else {
                        false
                    }
                },
                onClick = onClick
            )
            .padding(
                horizontal = (16.dp * scale).coerceAtLeast(12.dp),
                vertical = (10.dp * scale).coerceAtLeast(8.dp)
            )
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy((3.dp * scale).coerceAtLeast(2.dp))
        ) {
            Text(
                text = title,
                color = if (showFocus && titleColor == TvInk) TvAccent else titleColor,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = (15f * scale).coerceAtLeast(12.5f).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = if (showFocus) TvInk.copy(alpha = 0.85f) else TvMuted,
                    fontSize = (12.5f * scale).coerceAtLeast(10.5f).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width((12.dp * scale).coerceAtLeast(8.dp)))
        TvPill(
            text = actionLabel,
            scale = scale * 0.94f,
            tone = if (titleColor == TvDanger) TvPillTone.WARN else TvPillTone.GREEN
        )
    }
}
