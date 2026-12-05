package com.example.ui.components

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.cloudplay.RemotePadTvServer
import com.example.data.AppConfig
import com.example.data.CellularOptimizationMode
import com.example.data.ScreenRecordQuality
import com.example.data.SettingsRepository
import com.example.data.StreamFpsCap
import com.example.data.XboxWebUiMode
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.tv.computeTvScale
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Mẫu 3 – Bảng bên Cài đặt nhanh trượt từ cạnh phải (game vẫn hiển thị bên trái):
 * - 1 cột duy nhất chia 4 nhóm: Hình ảnh / Mạng / Điều khiển / Quay màn hình.
 * - Dòng cao đều (44dp, TV dùng đúng hệ co giãn computeTvScale không phóng thêm), viền focus xanh #27d884.
 * - Màn hẹp tự mở rộng gần hết chiều ngang; màn rộng/ngang/TV bám gọn cạnh phải.
 * - Giữ đầy đủ 100% mọi cài đặt hiện có, điều khiển trọn vẹn bằng D-Pad (lên/xuống/trái/phải/A/B) và cảm ứng.
 */
@Composable
internal fun QuickSettingsSheetDialog(
    config: AppConfig,
    onToggleVirtualController: (Boolean) -> Unit,
    onSelectXboxWebUiMode: (XboxWebUiMode) -> Unit,
    onToggleRecording: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val recorderState by com.example.cloudplay.ZeroLagScreenRecorder.state.collectAsState()
    val remotePadServerState by RemotePadTvServer.state.collectAsState()
    val hasRemotePadConnected = remotePadServerState.connectedDeviceId.isNotBlank()
    val isEn = config.isEnglishUI()
    val isTvUiMode = remember(config.appUiMode, context) {
        config.isEffectiveTvMode(context)
    }
    val isGamepadDetected = isTvUiMode ||
        hasRemotePadConnected ||
        GamepadUiNavigation.keepFocusVisibleInTvMode ||
        GamepadUiNavigation.isGamepadModeActive

    val closeFocusRequester = remember { FocusRequester() }

    LaunchedEffect(isTvUiMode, hasRemotePadConnected) {
        if (isTvUiMode || hasRemotePadConnected) {
            GamepadUiNavigation.onGamepadInteraction()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        ConfigureFullScreenDialogWindow(clearSystemDim = true)

        GamepadSurfaceController(
            enabled = true,
            defaultFocusRequester = closeFocusRequester,
            autoRequestDefaultFocus = true,
            attachWindowMotionListener = true,
            onBackPress = onDismiss,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Scrim phẳng bên trái để game vẫn nhìn thấy rõ, chạm ngoài để đóng
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(PopupColors.Scrim)
                        .pointerInput(onDismiss) {
                            detectTapGestures { onDismiss() }
                        }
                )

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    if (event.changes.any { it.pressed && it.type == PointerType.Touch }) {
                                        GamepadUiNavigation.onTouchInteraction()
                                    }
                                }
                            }
                        }
                        .symmetricSafeDialogPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                    val tvScale = if (isTvUiMode) computeTvScale(maxWidth, maxHeight, fontScale) else 1f
                    val uiScale = if (isTvUiMode) tvScale else 1f

                    val isNarrowScreen = maxWidth < 430.dp
                    val panelWidth = when {
                        isNarrowScreen -> (maxWidth * 0.94f).coerceAtMost(360.dp)
                        isTvUiMode -> (360.dp * tvScale).coerceIn(300.dp, maxWidth * 0.46f)
                        else -> (maxWidth * 0.46f).coerceIn(304.dp, 380.dp).coerceAtMost(maxWidth - 16.dp)
                    }
                    val panelCorner = (20.dp * uiScale).coerceAtLeast(14.dp)
                    val rowMinHeight = (if (isTvUiMode) 50.dp else 44.dp) * uiScale
                    val focusStroke = if (isTvUiMode) 3.dp else 2.dp
                    val padH = (14.dp * uiScale).coerceAtLeast(11.dp)
                    val gap = (8.dp * uiScale).coerceAtLeast(6.dp)

                    Surface(
                        modifier = Modifier
                            .width(panelWidth)
                            .fillMaxHeight()
                            .border(1.dp, PopupColors.Line, RoundedCornerShape(panelCorner))
                            .pointerInput(Unit) { detectTapGestures {} }
                            .testTag("in_game_quick_settings_dialog"),
                        shape = RoundedCornerShape(panelCorner),
                        color = PopupColors.Surface,
                        shadowElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Header cố định trên cùng
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = padH, vertical = (12.dp * uiScale).coerceAtLeast(9.dp)),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.qs_title),
                                        color = PopupColors.Text,
                                        fontFamily = SpaceGroteskFontFamily,
                                        fontSize = (17f * uiScale).coerceAtLeast(15f).sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stringResource(R.string.qs_subtitle),
                                        color = PopupColors.Muted,
                                        fontFamily = SpaceGroteskFontFamily,
                                        fontSize = (11.5f * uiScale).coerceAtLeast(10f).sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                SidePanelCloseButton(
                                    onClick = onDismiss,
                                    isGamepadDetected = isGamepadDetected,
                                    focusStroke = focusStroke,
                                    uiScale = uiScale,
                                    focusRequester = closeFocusRequester
                                )
                            }

                            HorizontalDivider(color = PopupColors.Line, thickness = 1.dp)

                            // Nội dung 1 cột cuộn dọc, chia 4 nhóm rõ ràng
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = padH, vertical = (10.dp * uiScale).coerceAtLeast(8.dp)),
                                verticalArrangement = Arrangement.spacedBy(gap)
                            ) {
                                // ── NHÓM 1: HÌNH ẢNH ──────────────────────────────────────────────
                                SidePanelGroupHeader(
                                    title = stringResource(R.string.qs_group_video),
                                    uiScale = uiScale
                                )

                                val modeOptions = listOf(
                                    CellularOptimizationMode.AUTO to stringResource(R.string.qs_res_auto),
                                    CellularOptimizationMode.DATA_SAVER_HIGH_SPEED to "720p",
                                    CellularOptimizationMode.MEDIUM to "900p",
                                    CellularOptimizationMode.HIGH to "1080p",
                                    CellularOptimizationMode.MAX_SPEED_UNCAPPED to "1080p+"
                                )
                                val selectedModeIdx = modeOptions.indexOfFirst { it.first == config.cellularMode }.coerceAtLeast(0)

                                SidePanelSegmentCard(
                                    title = stringResource(R.string.qs_resolution_label),
                                    subtitle = config.cellularMode.localizedSubtitle(isEn),
                                    note = stringResource(R.string.qs_resolution_legend),
                                    options = modeOptions.map { it.second },
                                    selectedIndex = selectedModeIdx,
                                    onSelect = { idx ->
                                        modeOptions.getOrNull(idx)?.let { SettingsRepository.updateCellularMode(it.first) }
                                    },
                                    twoRowSplitAt = 3,
                                    isGamepadDetected = isGamepadDetected,
                                    focusStroke = focusStroke,
                                    uiScale = uiScale
                                )

                                val fpsEntries = StreamFpsCap.entries
                                SidePanelSegmentRow(
                                    title = stringResource(R.string.qs_fps_label),
                                    options = fpsEntries.map { "${it.fps}" },
                                    selectedIndex = fpsEntries.indexOf(config.streamFpsCap).coerceAtLeast(0),
                                    onSelect = { idx ->
                                        fpsEntries.getOrNull(idx)?.let { SettingsRepository.updateStreamFpsCap(it) }
                                    },
                                    minHeight = rowMinHeight,
                                    isGamepadDetected = isGamepadDetected,
                                    focusStroke = focusStroke,
                                    uiScale = uiScale
                                )

                                SidePanelSliderRow(
                                    title = stringResource(R.string.qs_brightness),
                                    valueText = "${config.videoBrightness}%",
                                    value = config.videoBrightness.toFloat(),
                                    valueRange = 80f..130f,
                                    step = 5f,
                                    onValueChange = { SettingsRepository.updateVideoBrightness(it.roundToInt()) },
                                    minHeight = rowMinHeight,
                                    isGamepadDetected = isGamepadDetected,
                                    focusStroke = focusStroke,
                                    uiScale = uiScale
                                )

                                SidePanelSliderRow(
                                    title = stringResource(R.string.qs_contrast),
                                    valueText = "${config.videoContrast}%",
                                    value = config.videoContrast.toFloat(),
                                    valueRange = 80f..140f,
                                    step = 5f,
                                    onValueChange = { SettingsRepository.updateVideoContrast(it.roundToInt()) },
                                    minHeight = rowMinHeight,
                                    isGamepadDetected = isGamepadDetected,
                                    focusStroke = focusStroke,
                                    uiScale = uiScale
                                )

                                SidePanelSliderRow(
                                    title = stringResource(R.string.qs_saturation),
                                    valueText = "${config.videoSaturation}%",
                                    value = config.videoSaturation.toFloat(),
                                    valueRange = 80f..150f,
                                    step = 5f,
                                    onValueChange = { SettingsRepository.updateVideoSaturation(it.roundToInt()) },
                                    minHeight = rowMinHeight,
                                    isGamepadDetected = isGamepadDetected,
                                    focusStroke = focusStroke,
                                    uiScale = uiScale
                                )

                                SidePanelActionButton(
                                    text = stringResource(R.string.qs_reset_video_defaults),
                                    onClick = { SettingsRepository.resetVideoDisplayDefaults() },
                                    variant = PopupButtonVariant.SECONDARY,
                                    minHeight = rowMinHeight,
                                    isGamepadDetected = isGamepadDetected,
                                    focusStroke = focusStroke,
                                    uiScale = uiScale,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                // ── NHÓM 2: MẠNG ──────────────────────────────────────────────────
                                Spacer(modifier = Modifier.height((2.dp * uiScale).coerceAtLeast(2.dp)))
                                SidePanelGroupHeader(
                                    title = stringResource(R.string.qs_group_network),
                                    uiScale = uiScale
                                )

                                SidePanelSwitchRow(
                                    title = stringResource(R.string.qs_low_end_mode),
                                    subtitle = stringResource(R.string.qs_low_end_mode_sub),
                                    checked = config.lowEndDeviceMode,
                                    onCheckedChange = { SettingsRepository.updateLowEndDeviceMode(it) },
                                    minHeight = rowMinHeight,
                                    isGamepadDetected = isGamepadDetected,
                                    focusStroke = focusStroke,
                                    uiScale = uiScale
                                )

                                SidePanelSwitchRow(
                                    title = stringResource(R.string.qs_gpu_reduction),
                                    subtitle = stringResource(R.string.qs_gpu_reduction_sub),
                                    checked = config.gpuLoadReductionEnabled,
                                    onCheckedChange = { SettingsRepository.updateGpuLoadReductionEnabled(it) },
                                    minHeight = rowMinHeight,
                                    isGamepadDetected = isGamepadDetected,
                                    focusStroke = focusStroke,
                                    uiScale = uiScale
                                )

                                SidePanelSegmentCard(
                                    title = stringResource(R.string.qs_xbox_web_ui),
                                    subtitle = null,
                                    note = stringResource(R.string.qs_xbox_web_ui_note),
                                    options = listOf(
                                        stringResource(R.string.qs_xbox_ui_classic),
                                        stringResource(R.string.qs_xbox_ui_new)
                                    ),
                                    selectedIndex = if (config.xboxWebUiMode == XboxWebUiMode.CLASSIC) 0 else 1,
                                    onSelect = { idx ->
                                        onSelectXboxWebUiMode(if (idx == 0) XboxWebUiMode.CLASSIC else XboxWebUiMode.NEW_UI)
                                    },
                                    twoRowSplitAt = null,
                                    isGamepadDetected = isGamepadDetected,
                                    focusStroke = focusStroke,
                                    uiScale = uiScale
                                )

                                SidePanelSwitchRow(
                                    title = stringResource(R.string.qs_translate_ui),
                                    subtitle = null,
                                    checked = config.xcloudTranslateEnabled,
                                    onCheckedChange = { SettingsRepository.updateXcloudTranslate(it) },
                                    minHeight = rowMinHeight,
                                    isGamepadDetected = isGamepadDetected,
                                    focusStroke = focusStroke,
                                    uiScale = uiScale
                                )

                                // ── NHÓM 3: ĐIỀU KHIỂN ────────────────────────────────────────────
                                Spacer(modifier = Modifier.height((2.dp * uiScale).coerceAtLeast(2.dp)))
                                SidePanelGroupHeader(
                                    title = stringResource(R.string.qs_group_controls),
                                    uiScale = uiScale
                                )

                                SidePanelSwitchRow(
                                    title = stringResource(R.string.qs_virtual_gamepad),
                                    subtitle = null,
                                    checked = config.showVirtualController,
                                    onCheckedChange = onToggleVirtualController,
                                    minHeight = rowMinHeight,
                                    isGamepadDetected = isGamepadDetected,
                                    focusStroke = focusStroke,
                                    uiScale = uiScale
                                )

                                // ── NHÓM 4: QUAY MÀN HÌNH ─────────────────────────────────────────
                                Spacer(modifier = Modifier.height((2.dp * uiScale).coerceAtLeast(2.dp)))
                                SidePanelGroupHeader(
                                    title = stringResource(R.string.qs_group_recording),
                                    uiScale = uiScale
                                )

                                val recModes = com.example.data.RecordingCaptureEngine.entries
                                SidePanelSegmentCard(
                                    title = stringResource(R.string.record_mode_title),
                                    subtitle = null,
                                    note = if (config.recordingCaptureEngine == com.example.data.RecordingCaptureEngine.DIRECT_STREAM) {
                                        stringResource(R.string.record_mode_xbox_desc)
                                    } else {
                                        stringResource(R.string.record_mode_screen_desc)
                                    },
                                    options = listOf(
                                        stringResource(R.string.record_mode_screen_title),
                                        stringResource(R.string.record_mode_xbox_title)
                                    ),
                                    selectedIndex = recModes.indexOf(config.recordingCaptureEngine).coerceAtLeast(0),
                                    onSelect = { idx ->
                                        recModes.getOrNull(idx)?.let { SettingsRepository.updateRecordingCaptureEngine(it) }
                                    },
                                    twoRowSplitAt = null,
                                    isGamepadDetected = isGamepadDetected,
                                    focusStroke = focusStroke,
                                    uiScale = uiScale
                                )

                                if (config.recordingCaptureEngine == com.example.data.RecordingCaptureEngine.DIRECT_STREAM) {
                                    val recAspects = com.example.data.RecordingStreamAspect.entries
                                    SidePanelSegmentCard(
                                        title = stringResource(R.string.record_aspect_title),
                                        subtitle = null,
                                        note = null,
                                        options = listOf(
                                            stringResource(R.string.record_aspect_original),
                                            stringResource(R.string.record_aspect_crop),
                                            stringResource(R.string.record_aspect_stretch)
                                        ),
                                        selectedIndex = recAspects.indexOf(config.recordingStreamAspect).coerceAtLeast(0),
                                        onSelect = { idx ->
                                            recAspects.getOrNull(idx)?.let { SettingsRepository.updateRecordingStreamAspect(it) }
                                        },
                                        twoRowSplitAt = null,
                                        isGamepadDetected = isGamepadDetected,
                                        focusStroke = focusStroke,
                                        uiScale = uiScale
                                    )
                                }

                                val recQualities = ScreenRecordQuality.entries
                                SidePanelSegmentCard(
                                    title = stringResource(R.string.qs_record_quality),
                                    subtitle = null,
                                    note = null,
                                    options = recQualities.map { it.id },
                                    selectedIndex = recQualities.indexOf(config.screenRecordQuality).coerceAtLeast(0),
                                    onSelect = { idx ->
                                        recQualities.getOrNull(idx)?.let { SettingsRepository.updateScreenRecordQuality(it) }
                                    },
                                    twoRowSplitAt = null,
                                    isGamepadDetected = isGamepadDetected,
                                    focusStroke = focusStroke,
                                    uiScale = uiScale
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape((12.dp * uiScale).coerceAtLeast(10.dp)))
                                        .background(PopupColors.Surface2)
                                        .border(1.dp, PopupColors.Line, RoundedCornerShape((12.dp * uiScale).coerceAtLeast(10.dp)))
                                        .heightIn(min = rowMinHeight)
                                        .padding(horizontal = (12.dp * uiScale).coerceAtLeast(10.dp), vertical = (6.dp * uiScale).coerceAtLeast(5.dp)),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (recorderState.isRecording) {
                                        val mins = recorderState.elapsedSeconds / 60
                                        val secs = recorderState.elapsedSeconds % 60
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size((8.dp * uiScale).coerceAtLeast(7.dp))
                                                    .clip(CircleShape)
                                                    .background(PopupColors.Danger)
                                            )
                                            Text(
                                                text = stringResource(R.string.qs_recording_active),
                                                color = PopupColors.Text,
                                                fontFamily = SpaceGroteskFontFamily,
                                                fontSize = (13f * uiScale).coerceAtLeast(11.5f).sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "%02d:%02d".format(mins, secs),
                                                color = PopupColors.Danger,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontSize = (12f * uiScale).coerceAtLeast(10.5f).sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = config.screenRecordQuality.localizedShort(isEn),
                                            color = PopupColors.Muted,
                                            fontFamily = SpaceGroteskFontFamily,
                                            fontSize = (12.5f * uiScale).coerceAtLeast(11f).sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(8.dp))

                                    SidePanelActionButton(
                                        text = if (recorderState.isRecording) {
                                            stringResource(R.string.qs_btn_stop)
                                        } else {
                                            stringResource(R.string.qs_btn_record)
                                        },
                                        onClick = onToggleRecording,
                                        variant = if (recorderState.isRecording) PopupButtonVariant.DANGER else PopupButtonVariant.PRIMARY,
                                        minHeight = (if (isTvUiMode) 44.dp else 38.dp) * uiScale,
                                        isGamepadDetected = isGamepadDetected,
                                        focusStroke = focusStroke,
                                        uiScale = uiScale,
                                        modifier = Modifier.testTag("quick_settings_record_button")
                                    )
                                }
                            }

                            // Thanh gợi ý A / B dưới cùng (chỉ hiện trên TV hoặc khi có tay cầm)
                            if (isGamepadDetected) {
                                HorizontalDivider(color = PopupColors.Line, thickness = 1.dp)
                                SidePanelHintFooter(
                                    selectLabel = stringResource(R.string.popup_hint_select),
                                    backLabel = stringResource(R.string.popup_hint_back),
                                    uiScale = uiScale,
                                    modifier = Modifier.padding(horizontal = padH, vertical = (8.dp * uiScale).coerceAtLeast(6.dp))
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SidePanelGroupHeader(
    title: String,
    uiScale: Float
) {
    Text(
        text = title.uppercase(),
        color = PopupColors.Muted,
        fontFamily = SpaceGroteskFontFamily,
        fontSize = (11f * uiScale).coerceAtLeast(10f).sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.7.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 2.dp, top = (4.dp * uiScale).coerceAtLeast(2.dp))
    )
}

@Composable
private fun SidePanelCloseButton(
    onClick: () -> Unit,
    isGamepadDetected: Boolean,
    focusStroke: Dp,
    uiScale: Float,
    focusRequester: FocusRequester
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val showFocus = isFocused && isGamepadDetected
    val size = (44.dp * uiScale).coerceAtLeast(44.dp)
    val corner = (12.dp * uiScale).coerceAtLeast(10.dp)
    val closeDesc = stringResource(R.string.tv_pad_dlg_close)

    val currentOnClick by rememberUpdatedState(onClick)
    val selfClickDispatcher = remember { { currentOnClick() } }

    DisposableEffect(Unit) {
        onDispose {
            if (GamepadUiNavigation.activeFocusedClickHandler === selfClickDispatcher) {
                GamepadUiNavigation.activeFocusedClickHandler = null
            }
        }
    }

    Box(
        modifier = Modifier
            .size(size)
            .focusRequester(focusRequester)
            .onFocusChanged { state ->
                val next = state.isFocused || state.hasFocus
                if (isFocused != next) isFocused = next
                if (next) {
                    GamepadUiNavigation.activeFocusedClickHandler = selfClickDispatcher
                    GamepadUiNavigation.activeHorizontalStepper = null
                    GamepadUiNavigation.activeHorizontalStepperConsumed = null
                } else if (GamepadUiNavigation.activeFocusedClickHandler === selfClickDispatcher) {
                    GamepadUiNavigation.activeFocusedClickHandler = null
                }
            }
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                val code = native.keyCode
                val isConfirm = code == KeyEvent.KEYCODE_DPAD_CENTER ||
                    code == KeyEvent.KEYCODE_BUTTON_A ||
                    code == KeyEvent.KEYCODE_ENTER ||
                    code == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                    code == KeyEvent.KEYCODE_SPACE
                when {
                    isConfirm && event.type == KeyEventType.KeyDown -> {
                        GamepadUiNavigation.onGamepadInteraction()
                        if (native.repeatCount == 0 && !GamepadUiNavigation.shouldIgnoreDuplicateDown(code)) {
                            currentOnClick()
                        }
                        true
                    }
                    isConfirm && event.type == KeyEventType.KeyUp -> true
                    else -> false
                }
            }
            .clip(RoundedCornerShape(corner))
            .background(if (showFocus) PopupColors.Selected else PopupColors.Surface2)
            .border(
                width = if (showFocus) focusStroke else 1.dp,
                color = if (showFocus) PopupColors.Accent else PopupColors.Line,
                shape = RoundedCornerShape(corner)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = PopupColors.Accent),
                role = Role.Button,
                onClick = { currentOnClick() }
            )
            .semantics { contentDescription = closeDesc },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = null,
            tint = if (showFocus) PopupColors.Accent else PopupColors.Text,
            modifier = Modifier.size((19.dp * uiScale).coerceAtLeast(16.dp))
        )
    }
}

@Composable
private fun SidePanelSwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    minHeight: Dp,
    isGamepadDetected: Boolean,
    focusStroke: Dp,
    uiScale: Float
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val currentChecked by rememberUpdatedState(checked)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
    val selfClickDispatcher = remember { { currentOnCheckedChange(!currentChecked) } }
    val selfStepper = remember {
        { dir: Int ->
            if (dir < 0 && currentChecked) currentOnCheckedChange(false)
            else if (dir > 0 && !currentChecked) currentOnCheckedChange(true)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (GamepadUiNavigation.activeFocusedClickHandler === selfClickDispatcher) {
                GamepadUiNavigation.activeFocusedClickHandler = null
            }
            if (GamepadUiNavigation.activeHorizontalStepper === selfStepper) {
                GamepadUiNavigation.activeHorizontalStepper = null
            }
        }
    }

    val showFocus = isFocused && isGamepadDetected
    val corner = (12.dp * uiScale).coerceAtLeast(10.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { state ->
                val next = state.isFocused || state.hasFocus
                if (isFocused != next) isFocused = next
                if (next) {
                    GamepadUiNavigation.activeFocusedClickHandler = selfClickDispatcher
                    GamepadUiNavigation.activeHorizontalStepper = selfStepper
                    GamepadUiNavigation.activeHorizontalStepperConsumed = null
                } else {
                    if (GamepadUiNavigation.activeFocusedClickHandler === selfClickDispatcher) {
                        GamepadUiNavigation.activeFocusedClickHandler = null
                    }
                    if (GamepadUiNavigation.activeHorizontalStepper === selfStepper) {
                        GamepadUiNavigation.activeHorizontalStepper = null
                    }
                }
            }
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                val code = native.keyCode
                val isToggle = code == KeyEvent.KEYCODE_DPAD_CENTER ||
                    code == KeyEvent.KEYCODE_BUTTON_A ||
                    code == KeyEvent.KEYCODE_ENTER ||
                    code == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                    code == KeyEvent.KEYCODE_SPACE
                val isLeft = code == KeyEvent.KEYCODE_DPAD_LEFT
                val isRight = code == KeyEvent.KEYCODE_DPAD_RIGHT
                when {
                    isToggle && event.type == KeyEventType.KeyDown -> {
                        GamepadUiNavigation.onGamepadInteraction()
                        if (native.repeatCount == 0 && !GamepadUiNavigation.shouldIgnoreDuplicateDown(code)) {
                            currentOnCheckedChange(!currentChecked)
                        }
                        true
                    }
                    isToggle && event.type == KeyEventType.KeyUp -> true
                    isLeft && event.type == KeyEventType.KeyDown -> {
                        GamepadUiNavigation.onGamepadInteraction()
                        if (currentChecked) currentOnCheckedChange(false)
                        true
                    }
                    isRight && event.type == KeyEventType.KeyDown -> {
                        GamepadUiNavigation.onGamepadInteraction()
                        if (!currentChecked) currentOnCheckedChange(true)
                        true
                    }
                    else -> false
                }
            }
            .clip(RoundedCornerShape(corner))
            .background(if (showFocus) PopupColors.Selected else PopupColors.Surface2)
            .border(
                width = if (showFocus) focusStroke else 1.dp,
                color = if (showFocus) PopupColors.Accent else PopupColors.Line,
                shape = RoundedCornerShape(corner)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = PopupColors.Accent),
                role = Role.Switch,
                onClick = { currentOnCheckedChange(!currentChecked) }
            )
            .heightIn(min = minHeight)
            .padding(horizontal = (12.dp * uiScale).coerceAtLeast(10.dp), vertical = (8.dp * uiScale).coerceAtLeast(6.dp)),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = PopupColors.Text,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = (13.5f * uiScale).coerceAtLeast(12f).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = PopupColors.Muted,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (11f * uiScale).coerceAtLeast(10f).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        SidePanelFlatToggle(checked = checked, uiScale = uiScale)
    }
}

@Composable
private fun SidePanelFlatToggle(
    checked: Boolean,
    uiScale: Float
) {
    val trackW = (42.dp * uiScale).coerceAtLeast(38.dp)
    val trackH = (24.dp * uiScale).coerceAtLeast(22.dp)
    val thumbSize = (18.dp * uiScale).coerceAtLeast(16.dp)
    Box(
        modifier = Modifier
            .size(width = trackW, height = trackH)
            .clip(CircleShape)
            .background(if (checked) PopupColors.Accent else PopupColors.Surface)
            .border(1.dp, if (checked) PopupColors.Accent else PopupColors.Line, CircleShape)
            .padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .size(thumbSize)
                .clip(CircleShape)
                .background(if (checked) PopupColors.OnAccent else PopupColors.Muted)
        )
    }
}

@Composable
private fun SidePanelSegmentRow(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    minHeight: Dp,
    isGamepadDetected: Boolean,
    focusStroke: Dp,
    uiScale: Float
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentOptionsSize by rememberUpdatedState(options.size)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val selfClickDispatcher = remember {
        {
            if (currentOptionsSize > 0) {
                currentOnSelect((currentSelectedIndex + 1) % currentOptionsSize)
            }
        }
    }
    val selfStepper = remember {
        { dir: Int ->
            if (currentOptionsSize > 0) {
                val next = (currentSelectedIndex + dir).coerceIn(0, currentOptionsSize - 1)
                if (next != currentSelectedIndex) currentOnSelect(next)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (GamepadUiNavigation.activeFocusedClickHandler === selfClickDispatcher) {
                GamepadUiNavigation.activeFocusedClickHandler = null
            }
            if (GamepadUiNavigation.activeHorizontalStepper === selfStepper) {
                GamepadUiNavigation.activeHorizontalStepper = null
            }
        }
    }

    val showFocus = isFocused && isGamepadDetected
    val corner = (12.dp * uiScale).coerceAtLeast(10.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { state ->
                val next = state.isFocused || state.hasFocus
                if (isFocused != next) isFocused = next
                if (next) {
                    GamepadUiNavigation.activeFocusedClickHandler = selfClickDispatcher
                    GamepadUiNavigation.activeHorizontalStepper = selfStepper
                    GamepadUiNavigation.activeHorizontalStepperConsumed = null
                } else {
                    if (GamepadUiNavigation.activeFocusedClickHandler === selfClickDispatcher) {
                        GamepadUiNavigation.activeFocusedClickHandler = null
                    }
                    if (GamepadUiNavigation.activeHorizontalStepper === selfStepper) {
                        GamepadUiNavigation.activeHorizontalStepper = null
                    }
                }
            }
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                val code = native.keyCode
                val isConfirm = code == KeyEvent.KEYCODE_DPAD_CENTER ||
                    code == KeyEvent.KEYCODE_BUTTON_A ||
                    code == KeyEvent.KEYCODE_ENTER ||
                    code == KeyEvent.KEYCODE_NUMPAD_ENTER
                if (event.type == KeyEventType.KeyUp) {
                    return@onPreviewKeyEvent isConfirm
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (code) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        GamepadUiNavigation.onGamepadInteraction()
                        selfStepper(-1)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        GamepadUiNavigation.onGamepadInteraction()
                        selfStepper(1)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        GamepadUiNavigation.onGamepadInteraction()
                        if (native.repeatCount == 0 && !GamepadUiNavigation.shouldIgnoreDuplicateDown(code)) {
                            selfClickDispatcher()
                        }
                        true
                    }
                    else -> false
                }
            }
            .focusable(interactionSource = interactionSource)
            .clip(RoundedCornerShape(corner))
            .background(if (showFocus) PopupColors.Selected else PopupColors.Surface2)
            .border(
                width = if (showFocus) focusStroke else 1.dp,
                color = if (showFocus) PopupColors.Accent else PopupColors.Line,
                shape = RoundedCornerShape(corner)
            )
            .heightIn(min = minHeight)
            .padding(horizontal = (12.dp * uiScale).coerceAtLeast(10.dp), vertical = (6.dp * uiScale).coerceAtLeast(5.dp)),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = PopupColors.Text,
            fontFamily = SpaceGroteskFontFamily,
            fontSize = (13.5f * uiScale).coerceAtLeast(12f).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(PopupColors.Surface)
                .border(1.dp, PopupColors.Line, RoundedCornerShape(9.dp))
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            options.forEachIndexed { idx, label ->
                val selected = idx == selectedIndex
                Box(
                    modifier = Modifier
                        .focusProperties { canFocus = false }
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (selected) PopupColors.Selected else Color.Transparent)
                        .border(
                            width = 1.dp,
                            color = if (selected) PopupColors.Accent else Color.Transparent,
                            shape = RoundedCornerShape(7.dp)
                        )
                        .clickable { onSelect(idx) }
                        .padding(horizontal = (9.dp * uiScale).coerceAtLeast(7.dp), vertical = (6.dp * uiScale).coerceAtLeast(5.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (selected) PopupColors.Accent else PopupColors.Muted,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = (12f * uiScale).coerceAtLeast(11f).sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun SidePanelSegmentCard(
    title: String,
    subtitle: String?,
    note: String?,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    twoRowSplitAt: Int?,
    isGamepadDetected: Boolean,
    focusStroke: Dp,
    uiScale: Float
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentOptionsSize by rememberUpdatedState(options.size)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val selfClickDispatcher = remember {
        {
            if (currentOptionsSize > 0) {
                currentOnSelect((currentSelectedIndex + 1) % currentOptionsSize)
            }
        }
    }
    val selfStepper = remember {
        { dir: Int ->
            if (currentOptionsSize > 0) {
                val next = (currentSelectedIndex + dir).coerceIn(0, currentOptionsSize - 1)
                if (next != currentSelectedIndex) currentOnSelect(next)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (GamepadUiNavigation.activeFocusedClickHandler === selfClickDispatcher) {
                GamepadUiNavigation.activeFocusedClickHandler = null
            }
            if (GamepadUiNavigation.activeHorizontalStepper === selfStepper) {
                GamepadUiNavigation.activeHorizontalStepper = null
            }
        }
    }

    val showFocus = isFocused && isGamepadDetected
    val corner = (12.dp * uiScale).coerceAtLeast(10.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { state ->
                val next = state.isFocused || state.hasFocus
                if (isFocused != next) isFocused = next
                if (next) {
                    GamepadUiNavigation.activeFocusedClickHandler = selfClickDispatcher
                    GamepadUiNavigation.activeHorizontalStepper = selfStepper
                    GamepadUiNavigation.activeHorizontalStepperConsumed = null
                } else {
                    if (GamepadUiNavigation.activeFocusedClickHandler === selfClickDispatcher) {
                        GamepadUiNavigation.activeFocusedClickHandler = null
                    }
                    if (GamepadUiNavigation.activeHorizontalStepper === selfStepper) {
                        GamepadUiNavigation.activeHorizontalStepper = null
                    }
                }
            }
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                val code = native.keyCode
                val isConfirm = code == KeyEvent.KEYCODE_DPAD_CENTER ||
                    code == KeyEvent.KEYCODE_BUTTON_A ||
                    code == KeyEvent.KEYCODE_ENTER ||
                    code == KeyEvent.KEYCODE_NUMPAD_ENTER
                if (event.type == KeyEventType.KeyUp) {
                    return@onPreviewKeyEvent isConfirm
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (code) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        GamepadUiNavigation.onGamepadInteraction()
                        selfStepper(-1)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        GamepadUiNavigation.onGamepadInteraction()
                        selfStepper(1)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        GamepadUiNavigation.onGamepadInteraction()
                        if (native.repeatCount == 0 && !GamepadUiNavigation.shouldIgnoreDuplicateDown(code)) {
                            selfClickDispatcher()
                        }
                        true
                    }
                    else -> false
                }
            }
            .focusable(interactionSource = interactionSource)
            .clip(RoundedCornerShape(corner))
            .background(if (showFocus) PopupColors.Selected else PopupColors.Surface2)
            .border(
                width = if (showFocus) focusStroke else 1.dp,
                color = if (showFocus) PopupColors.Accent else PopupColors.Line,
                shape = RoundedCornerShape(corner)
            )
            .padding(horizontal = (12.dp * uiScale).coerceAtLeast(10.dp), vertical = (9.dp * uiScale).coerceAtLeast(7.dp)),
        verticalArrangement = Arrangement.spacedBy((6.dp * uiScale).coerceAtLeast(5.dp))
    ) {
        Text(
            text = title,
            color = PopupColors.Text,
            fontFamily = SpaceGroteskFontFamily,
            fontSize = (13.5f * uiScale).coerceAtLeast(12f).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        @Composable
        fun OptionRow(indices: IntRange) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (idx in indices) {
                    val label = options[idx]
                    val selected = idx == selectedIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .focusProperties { canFocus = false }
                            .heightIn(min = (34.dp * uiScale).coerceAtLeast(32.dp))
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) PopupColors.Selected else PopupColors.Surface)
                            .border(
                                width = 1.dp,
                                color = if (selected) PopupColors.Accent else PopupColors.Line,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable { onSelect(idx) }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (selected) PopupColors.Accent else PopupColors.Muted,
                            fontFamily = SpaceGroteskFontFamily,
                            fontSize = (11.5f * uiScale).coerceAtLeast(10.5f).sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (twoRowSplitAt != null && twoRowSplitAt in 1 until options.size) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OptionRow(0 until twoRowSplitAt)
                OptionRow(twoRowSplitAt until options.size)
            }
        } else {
            OptionRow(options.indices)
        }

        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                color = PopupColors.Cyan,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = (11.5f * uiScale).coerceAtLeast(10f).sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        if (!note.isNullOrBlank()) {
            Text(
                text = note,
                color = PopupColors.Muted,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = (11f * uiScale).coerceAtLeast(9.5f).sp,
                lineHeight = (14.5f * uiScale).coerceAtLeast(13f).sp
            )
        }
    }
}

@Composable
private fun SidePanelSliderRow(
    title: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    step: Float,
    onValueChange: (Float) -> Unit,
    minHeight: Dp,
    isGamepadDetected: Boolean,
    focusStroke: Dp,
    uiScale: Float
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val selfStepper = remember {
        { dir: Int ->
            currentOnValueChange((currentValue + dir * step).coerceIn(valueRange.start, valueRange.endInclusive))
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (GamepadUiNavigation.activeHorizontalStepper === selfStepper) {
                GamepadUiNavigation.activeHorizontalStepper = null
            }
        }
    }

    val showFocus = isFocused && isGamepadDetected
    val corner = (12.dp * uiScale).coerceAtLeast(10.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { state ->
                val next = state.isFocused || state.hasFocus
                if (isFocused != next) isFocused = next
                if (next) {
                    GamepadUiNavigation.activeFocusedClickHandler = null
                    GamepadUiNavigation.activeHorizontalStepper = selfStepper
                    GamepadUiNavigation.activeHorizontalStepperConsumed = null
                } else if (GamepadUiNavigation.activeHorizontalStepper === selfStepper) {
                    GamepadUiNavigation.activeHorizontalStepper = null
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        GamepadUiNavigation.onGamepadInteraction()
                        selfStepper(-1)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        GamepadUiNavigation.onGamepadInteraction()
                        selfStepper(1)
                        true
                    }
                    else -> false
                }
            }
            .focusable(interactionSource = interactionSource)
            .clip(RoundedCornerShape(corner))
            .background(if (showFocus) PopupColors.Selected else PopupColors.Surface2)
            .border(
                width = if (showFocus) focusStroke else 1.dp,
                color = if (showFocus) PopupColors.Accent else PopupColors.Line,
                shape = RoundedCornerShape(corner)
            )
            .heightIn(min = minHeight)
            .padding(horizontal = (12.dp * uiScale).coerceAtLeast(10.dp), vertical = (6.dp * uiScale).coerceAtLeast(5.dp))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = PopupColors.Text,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = (13f * uiScale).coerceAtLeast(11.5f).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = valueText,
                color = PopupColors.Accent,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = (12f * uiScale).coerceAtLeast(10.5f).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = PopupColors.Accent,
                activeTrackColor = PopupColors.Accent,
                inactiveTrackColor = PopupColors.Line
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height((28.dp * uiScale).coerceAtLeast(24.dp))
                .focusProperties { canFocus = false }
        )
    }
}

@Composable
private fun SidePanelActionButton(
    text: String,
    onClick: () -> Unit,
    variant: PopupButtonVariant,
    minHeight: Dp,
    isGamepadDetected: Boolean,
    focusStroke: Dp,
    uiScale: Float,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val currentOnClick by rememberUpdatedState(onClick)
    val selfClickDispatcher = remember { { currentOnClick() } }

    DisposableEffect(Unit) {
        onDispose {
            if (GamepadUiNavigation.activeFocusedClickHandler === selfClickDispatcher) {
                GamepadUiNavigation.activeFocusedClickHandler = null
            }
        }
    }

    val showFocus = isFocused && isGamepadDetected
    val corner = (12.dp * uiScale).coerceAtLeast(10.dp)

    val bgColor = when {
        variant == PopupButtonVariant.PRIMARY -> PopupColors.Accent
        variant == PopupButtonVariant.DANGER -> PopupColors.Danger
        showFocus -> PopupColors.Selected
        else -> PopupColors.Surface2
    }
    val textColor = when (variant) {
        PopupButtonVariant.PRIMARY -> PopupColors.OnAccent
        PopupButtonVariant.DANGER -> PopupColors.OnDanger
        PopupButtonVariant.SECONDARY -> PopupColors.Text
    }
    val borderColor = when {
        showFocus && variant == PopupButtonVariant.DANGER -> PopupColors.Danger
        showFocus -> PopupColors.Accent
        variant == PopupButtonVariant.SECONDARY -> PopupColors.Line
        else -> Color.Transparent
    }

    Box(
        modifier = modifier
            .onFocusChanged { state ->
                val next = state.isFocused || state.hasFocus
                if (isFocused != next) isFocused = next
                if (next) {
                    GamepadUiNavigation.activeFocusedClickHandler = selfClickDispatcher
                    GamepadUiNavigation.activeHorizontalStepper = null
                    GamepadUiNavigation.activeHorizontalStepperConsumed = null
                } else if (GamepadUiNavigation.activeFocusedClickHandler === selfClickDispatcher) {
                    GamepadUiNavigation.activeFocusedClickHandler = null
                }
            }
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                val code = native.keyCode
                val isConfirm = code == KeyEvent.KEYCODE_DPAD_CENTER ||
                    code == KeyEvent.KEYCODE_BUTTON_A ||
                    code == KeyEvent.KEYCODE_ENTER ||
                    code == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                    code == KeyEvent.KEYCODE_SPACE
                when {
                    isConfirm && event.type == KeyEventType.KeyDown -> {
                        GamepadUiNavigation.onGamepadInteraction()
                        if (native.repeatCount == 0 && !GamepadUiNavigation.shouldIgnoreDuplicateDown(code)) {
                            currentOnClick()
                        }
                        true
                    }
                    isConfirm && event.type == KeyEventType.KeyUp -> true
                    else -> false
                }
            }
            .clip(RoundedCornerShape(corner))
            .background(bgColor)
            .border(
                width = if (showFocus) focusStroke else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(corner)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = if (variant == PopupButtonVariant.SECONDARY) PopupColors.Accent else textColor),
                role = Role.Button,
                onClick = { currentOnClick() }
            )
            .heightIn(min = minHeight)
            .padding(horizontal = (14.dp * uiScale).coerceAtLeast(12.dp), vertical = (6.dp * uiScale).coerceAtLeast(5.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontFamily = SpaceGroteskFontFamily,
            fontSize = (13f * uiScale).coerceAtLeast(11.5f).sp,
            fontWeight = if (variant == PopupButtonVariant.SECONDARY) FontWeight.SemiBold else FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SidePanelHintFooter(
    selectLabel: String,
    backLabel: String,
    uiScale: Float,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy((12.dp * uiScale).coerceAtLeast(10.dp), Alignment.End),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SidePanelKeyCap(keyLabel = "A", actionLabel = selectLabel, uiScale = uiScale)
        SidePanelKeyCap(keyLabel = "B", actionLabel = backLabel, uiScale = uiScale)
    }
}

@Composable
private fun SidePanelKeyCap(
    keyLabel: String,
    actionLabel: String,
    uiScale: Float
) {
    val capCorner = (6.dp * uiScale).coerceAtLeast(5.dp)
    Row(
        horizontalArrangement = Arrangement.spacedBy((5.dp * uiScale).coerceAtLeast(4.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(capCorner))
                .background(PopupColors.Surface2)
                .border(1.dp, PopupColors.KeyCapBorder, RoundedCornerShape(capCorner))
                .padding(horizontal = (7.dp * uiScale).coerceAtLeast(6.dp), vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = keyLabel,
                color = PopupColors.Text,
                style = TextStyle(
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = (11f * uiScale).coerceAtLeast(10f).sp,
                    lineHeight = (13f * uiScale).coerceAtLeast(12f).sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                ),
                maxLines = 1
            )
        }
        Text(
            text = actionLabel,
            color = PopupColors.Muted,
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = (11.5f * uiScale).coerceAtLeast(10f).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
