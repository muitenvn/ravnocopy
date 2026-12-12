package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.cloudplay.XboxBridge
import com.example.data.AppConfig
import com.example.data.GameOptimizationProfile
import com.example.data.GamepadGenreSizeTier
import com.example.data.GamepadLayoutMode
import com.example.data.GyroControlMode
import com.example.data.RecordingCaptureEngine
import com.example.data.RecordingStreamAspect
import com.example.data.ScreenRecordQuality
import com.example.data.SettingsRepository
import com.example.data.XboxWebUiMode
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlin.math.roundToInt

/**
 * Tab "Tay cầm" trong bảng điều khiển trong game thống nhất.
 * Giữ duy nhất 1 chỗ cho Tay cầm ảo, cỡ nút, độ mờ, Gyro và chế độ điều khiển Fortnite.
 */
@Composable
internal fun HudGamepadTabContent(
    config: AppConfig,
    activeGameKey: String? = null,
    virtualControllerEnabled: Boolean,
    gameProfile: GameOptimizationProfile?,
    onInteraction: () -> Unit,
    onToggleVirtualController: () -> Unit,
    onSelectFortniteControlMode: (Boolean) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HudSectionLabel(stringResource(R.string.qs_virtual_gamepad))

        HudSegmentedControl(
            options = listOf(
                config.tr("Hiện", "Show"),
                config.tr("Ẩn", "Hide")
            ),
            selectedIndex = if (virtualControllerEnabled) 0 else 1,
            onSelect = { idx ->
                onInteraction()
                val wantOn = idx == 0
                if (wantOn != virtualControllerEnabled) {
                    onToggleVirtualController()
                }
            },
            tagPrefix = "hud_ctrl_gamepad_seg"
        )

        val effectiveLayoutMode = SettingsRepository.getEffectiveGamepadLayoutMode(activeGameKey, config)
        val effectiveGenreSizeTier = SettingsRepository.getEffectiveGamepadGenreSizeTier(activeGameKey, config)
        if (effectiveLayoutMode == GamepadLayoutMode.AUTO_BY_GAME) {
            val sizeTiers = GamepadGenreSizeTier.entries
            HudSectionLabel(stringResource(R.string.gamepad_button_size_title))
            HudSegmentedControl(
                options = listOf(
                    stringResource(R.string.gamepad_size_tier_small),
                    stringResource(R.string.gamepad_size_tier_medium),
                    stringResource(R.string.gamepad_size_tier_large)
                ),
                selectedIndex = sizeTiers.indexOf(effectiveGenreSizeTier).coerceAtLeast(0),
                onSelect = { idx ->
                    onInteraction()
                    sizeTiers.getOrNull(idx)?.let {
                        SettingsRepository.setPerGameGenreSizeTier(activeGameKey, it)
                    }
                },
                tagPrefix = "hud_ctrl_genre_size_tier"
            )
        } else {
            HudSliderRow(
                label = stringResource(R.string.gamepad_button_size_title),
                valueText = "${(config.gamepadScale * 100).roundToInt()}%",
                value = config.gamepadScale,
                valueRange = 0.75f..1.35f,
                onValueChange = {
                    onInteraction()
                    SettingsRepository.updateGamepadScale(it)
                }
            )
        }

        HudSliderRow(
            label = config.tr("Độ mờ", "Opacity"),
            valueText = "${(config.gamepadOpacity * 100).roundToInt()}%",
            value = config.gamepadOpacity,
            valueRange = 0.25f..0.95f,
            onValueChange = {
                onInteraction()
                SettingsRepository.updateGamepadOpacity(it)
            }
        )

        HudSectionLabel(config.tr("Con quay hồi chuyển (Gyro)", "Gyroscope Motion"))

        HudSwitchRow(
            title = config.tr("Bật con quay hồi chuyển", "Enable Gyroscope"),
            subtitle = config.tr(
                "Mặc định tắt — bật để ngắm Cần Phải, nghiêng lái xe hoặc theo game.",
                "Off by default — turn on for Right Stick aim, racing tilt, or game native."
            ),
            checked = config.gyroEnabled,
            onCheckedChange = { enabled ->
                onInteraction()
                SettingsRepository.updateGyroEnabled(enabled)
                if (enabled && config.gyroMode != GyroControlMode.GAME_NATIVE) {
                    com.example.cloudplay.GyroscopeController.requestRecenterNow()
                }
            }
        )

        if (config.gyroEnabled) {
            val gyroModes = GyroControlMode.entries
            val curGyroIdx = gyroModes.indexOf(config.gyroMode).coerceAtLeast(0)
            HudSegmentedControl(
                options = gyroModes.map { config.tr(it.shortVi, it.shortEn) },
                selectedIndex = curGyroIdx,
                onSelect = { idx ->
                    onInteraction()
                    gyroModes.getOrNull(idx)?.let {
                        SettingsRepository.updateGyroMode(it)
                        if (it != GyroControlMode.GAME_NATIVE) {
                            com.example.cloudplay.GyroscopeController.requestRecenterNow()
                        }
                    }
                },
                tagPrefix = "hud_gyro_mode_seg"
            )

            when (config.gyroMode) {
                GyroControlMode.AIM_RIGHT_STICK -> {
                    HudSwitchRow(
                        title = config.tr("Chỉ bật khi giữ ngắm (LT)", "Only active while holding Aim (LT)"),
                        subtitle = config.tr(
                            "Nhả LT là khóa tâm ngay, tránh chóng mặt khi di chuyển.",
                            "Release LT to lock aim immediately and avoid motion sickness."
                        ),
                        checked = config.gyroHoldLtOnly,
                        onCheckedChange = {
                            onInteraction()
                            SettingsRepository.updateGyroHoldLtOnly(it)
                        }
                    )
                    HudSliderRow(
                        label = config.tr("Độ nhạy ngang (X)", "Horizontal sens (X)"),
                        valueText = "${(config.gyroSensitivityX * 100f).roundToInt()}%",
                        value = config.gyroSensitivityX,
                        valueRange = 0.10f..3.00f,
                        onValueChange = {
                            onInteraction()
                            SettingsRepository.updateGyroSensitivityX(it)
                        }
                    )
                    HudSliderRow(
                        label = config.tr("Độ nhạy dọc (Y)", "Vertical sens (Y)"),
                        valueText = "${(config.gyroSensitivityY * 100f).roundToInt()}%",
                        value = config.gyroSensitivityY,
                        valueRange = 0.10f..3.00f,
                        onValueChange = {
                            onInteraction()
                            SettingsRepository.updateGyroSensitivityY(it)
                        }
                    )
                }

                GyroControlMode.RACING_STEER -> {
                    HudSliderRow(
                        label = config.tr("Độ nhạy lái", "Steer sens"),
                        valueText = "${(config.gyroSensitivityX * 100f).roundToInt()}%",
                        value = config.gyroSensitivityX,
                        valueRange = 0.10f..3.00f,
                        onValueChange = {
                            onInteraction()
                            SettingsRepository.updateGyroSensitivityX(it)
                        }
                    )

                    HudSurfaceRow(
                        minHeight = 36.dp,
                        onClick = {
                            onInteraction()
                            com.example.cloudplay.GyroscopeController.requestRecenterNow()
                        },
                        modifier = Modifier.testTag("hud_gyro_recenter_btn")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            Icon(
                                imageVector = Icons.Default.GpsFixed,
                                contentDescription = null,
                                tint = HudAccent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = config.tr("Đặt lại tâm con quay (0°)", "Recenter Gyro (0°)"),
                                color = HudAccent,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = config.tr("Đặt lại", "Reset"),
                            color = HudCyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                GyroControlMode.GAME_NATIVE -> {
                    val nativeGyroSupported by XboxBridge.nativeGyroSupported.collectAsState()
                    HudSurfaceRow(minHeight = 42.dp) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = if (nativeGyroSupported) {
                                    config.tr(
                                        "● Game hiện tại đang hỗ trợ cảm biến gốc",
                                        "● Native game gyro detected"
                                    )
                                } else {
                                    config.tr(
                                        "○ Chưa phát hiện game hỗ trợ cảm biến gốc",
                                        "○ No native gyro detected in current game"
                                    )
                                },
                                color = if (nativeGyroSupported) HudAccent else HudWarn,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = config.tr(
                                    "Chỉ dùng cảm biến gốc nếu tựa game hỗ trợ; không giả lập cần tay cầm.",
                                    "Only uses native sensors when the game supports it; no stick emulation."
                                ),
                                color = HudFaint,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }

        if (gameProfile?.gameId == "fortnite") {
            HudSectionLabel(config.tr("Điều khiển Fortnite", "Fortnite controls"))
            HudSegmentedControl(
                options = listOf(config.tr("Cảm ứng", "Touch"), config.tr("Tay cầm", "Gamepad")),
                selectedIndex = if (!virtualControllerEnabled) 0 else 1,
                onSelect = { idx ->
                    onInteraction()
                    onSelectFortniteControlMode(idx == 1)
                },
                tagPrefix = "hud_fortnite_mode_seg"
            )
        }
    }
}

/**
 * Tab "Công cụ" trong bảng điều khiển trong game thống nhất.
 * Gộp duy nhất 1 chỗ cho Dịch giao diện Xbox, Giao diện web Xbox, Quay màn hình (đầy đủ chế độ/tỉ lệ/chất lượng),
 * Xoay màn hình, Giao diện TV, Pin/Nhiệt độ máy và Độ mờ nút nổi.
 */
@Composable
internal fun HudToolsTabContent(
    config: AppConfig,
    translationActive: Boolean,
    translatedCount: Int,
    xboxWebUiMode: XboxWebUiMode,
    batteryPercent: Int,
    isBatteryCharging: Boolean,
    isThermalSupported: Boolean,
    thermalStatus: Int,
    recorderState: com.example.cloudplay.ScreenRecorderState,
    onInteraction: () -> Unit,
    onToggleTranslation: (Boolean) -> Unit,
    onOpenTranslator: () -> Unit,
    onSelectXboxWebUiMode: (XboxWebUiMode) -> Unit,
    onToggleRecording: () -> Unit,
    onToggleOrientation: () -> Unit
) {
    val isEn = config.isEnglishUI()

    val batteryVal = if (batteryPercent >= 0) {
        if (isBatteryCharging) {
            config.tr("$batteryPercent% · đang sạc", "$batteryPercent% · charging")
        } else {
            "$batteryPercent%"
        }
    } else {
        "—%"
    }
    val batteryColor = when {
        isBatteryCharging -> HudAccent
        batteryPercent in 0..15 -> HudDanger
        batteryPercent in 16..30 -> HudWarn
        else -> HudInk
    }

    val (thermalText, thermalTier) = when {
        !isThermalSupported -> config.tr("Chưa hỗ trợ", "N/A") to HudTagTier.NEUTRAL
        thermalStatus >= 2 -> config.tr("Nóng", "Hot") to HudTagTier.BAD
        thermalStatus == 1 -> config.tr("Ấm", "Warm") to HudTagTier.MID
        else -> config.tr("Mát", "Cool") to HudTagTier.GOOD
    }
    val (thermalBadge, _) = when {
        !isThermalSupported -> "—" to HudTagTier.NEUTRAL
        thermalStatus >= 2 -> config.tr("Nên hạ", "Lower") to HudTagTier.BAD
        thermalStatus == 1 -> config.tr("Chú ý", "Watch") to HudTagTier.MID
        else -> config.tr("Tốt", "Good") to HudTagTier.GOOD
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Dịch giao diện Xbox (duy nhất 1 chỗ, kèm nút Chi tiết + công tắc)
        HudSurfaceRow(minHeight = 42.dp) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp)
            ) {
                Text(
                    text = stringResource(R.string.qs_translate_ui),
                    color = HudInk,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (translatedCount > 0) {
                    Text(
                        text = config.tr("Đã dịch $translatedCount mục", "$translatedCount items"),
                        color = HudFaint,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HudButton(
                    text = config.tr("Chi tiết", "Open"),
                    onClick = {
                        onInteraction()
                        onOpenTranslator()
                    },
                    minHeight = 30.dp,
                    fontSize = 11.5.sp,
                    modifier = Modifier.testTag("hud_expanded_translator_card")
                )
                HudSwitch(
                    checked = translationActive,
                    onCheckedChange = {
                        onInteraction()
                        onToggleTranslation(it)
                    },
                    contentDescription = stringResource(R.string.qs_translate_ui)
                )
            }
        }

        // Giao diện web Xbox (duy nhất 1 chỗ)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(HudSurface)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = stringResource(R.string.qs_xbox_web_ui),
                color = HudInk,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            HudSegmentedControl(
                options = listOf(
                    stringResource(R.string.qs_xbox_ui_classic),
                    stringResource(R.string.qs_xbox_ui_new)
                ),
                selectedIndex = if (xboxWebUiMode == XboxWebUiMode.CLASSIC) 0 else 1,
                onSelect = { idx ->
                    onInteraction()
                    val next = if (idx == 0) XboxWebUiMode.CLASSIC else XboxWebUiMode.NEW_UI
                    if (next != xboxWebUiMode) {
                        onSelectXboxWebUiMode(next)
                    }
                },
                bgColor = HudSurface2,
                tagPrefix = "hud_ui_mode"
            )
            Text(
                text = stringResource(R.string.qs_xbox_web_ui_note),
                color = HudFaint,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Quay màn hình (gộp đầy đủ chế độ, tỉ lệ, chất lượng và nút Quay/Dừng)
        HudSectionLabel(stringResource(R.string.qs_group_recording))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(HudSurface)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.record_mode_title),
                color = HudInk,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val recModes = RecordingCaptureEngine.entries
            HudSegmentedControl(
                options = listOf(
                    stringResource(R.string.record_mode_screen_title),
                    stringResource(R.string.record_mode_xbox_title)
                ),
                selectedIndex = recModes.indexOf(config.recordingCaptureEngine).coerceAtLeast(0),
                onSelect = { idx ->
                    onInteraction()
                    recModes.getOrNull(idx)?.let { SettingsRepository.updateRecordingCaptureEngine(it) }
                },
                bgColor = HudSurface2,
                tagPrefix = "hud_record_mode_seg"
            )
            Text(
                text = if (config.recordingCaptureEngine == RecordingCaptureEngine.DIRECT_STREAM) {
                    stringResource(R.string.record_mode_xbox_desc)
                } else {
                    stringResource(R.string.record_mode_screen_desc)
                },
                color = HudFaint,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (config.recordingCaptureEngine == RecordingCaptureEngine.DIRECT_STREAM) {
                Text(
                    text = stringResource(R.string.record_aspect_title),
                    color = HudInk,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val aspectEntries = RecordingStreamAspect.entries
                HudSegmentedControl(
                    options = listOf(
                        stringResource(R.string.record_aspect_original),
                        stringResource(R.string.record_aspect_crop),
                        stringResource(R.string.record_aspect_stretch)
                    ),
                    selectedIndex = aspectEntries.indexOf(config.recordingStreamAspect).coerceAtLeast(0),
                    onSelect = { idx ->
                        onInteraction()
                        aspectEntries.getOrNull(idx)?.let { SettingsRepository.updateRecordingStreamAspect(it) }
                    },
                    bgColor = HudSurface2,
                    tagPrefix = "hud_record_aspect_seg"
                )
            }

            Text(
                text = stringResource(R.string.qs_record_quality),
                color = HudInk,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val recQualities = ScreenRecordQuality.entries
            HudSegmentedControl(
                options = recQualities.map { it.id },
                selectedIndex = recQualities.indexOf(config.screenRecordQuality).coerceAtLeast(0),
                onSelect = { idx ->
                    onInteraction()
                    recQualities.getOrNull(idx)?.let { SettingsRepository.updateScreenRecordQuality(it) }
                },
                bgColor = HudSurface2,
                tagPrefix = "hud_record_quality_seg"
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (recorderState.isRecording) {
                    val m = recorderState.elapsedSeconds / 60
                    val s = recorderState.elapsedSeconds % 60
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(HudDanger)
                        )
                        Text(
                            text = stringResource(R.string.qs_recording_active),
                            color = HudInk,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "%02d:%02d".format(m, s),
                            color = HudDanger,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = JetBrainsMonoFontFamily,
                            maxLines = 1
                        )
                    }
                } else {
                    Text(
                        text = config.screenRecordQuality.localizedShort(isEn),
                        color = HudMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    )
                }

                HudButton(
                    text = if (recorderState.isRecording) {
                        stringResource(R.string.qs_btn_stop)
                    } else {
                        stringResource(R.string.qs_btn_record)
                    },
                    onClick = {
                        onInteraction()
                        onToggleRecording()
                    },
                    style = if (recorderState.isRecording) HudButtonStyle.DANGER else HudButtonStyle.MAIN,
                    minHeight = 36.dp,
                    fontSize = 12.sp,
                    modifier = Modifier.testTag("hud_record_button")
                )
            }
        }

        // Hiển thị & chuyển chế độ
        HudSurfaceRow(
            minHeight = 40.dp,
            onClick = {
                onInteraction()
                onToggleOrientation()
            },
            modifier = Modifier.testTag("hud_expanded_rotate_button")
        ) {
            Text(
                text = config.tr("Xoay màn hình", "Rotate screen"),
                color = HudInk,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            HudPanelIconButton(
                icon = Icons.Default.ScreenRotation,
                contentDescription = config.tr("Xoay màn hình", "Rotate screen"),
                onClick = {
                    onInteraction()
                    onToggleOrientation()
                },
                size = 32.dp,
                tint = HudInk,
                enableGamepadFocus = false
            )
        }

        HudSurfaceRow(
            minHeight = 40.dp,
            onClick = {
                onInteraction()
                SettingsRepository.updateAppUiMode(com.example.data.AppUiMode.TV)
            },
            modifier = Modifier.testTag("hud_expanded_switch_tv_ui_button")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Icon(
                    imageVector = Icons.Default.Tv,
                    contentDescription = null,
                    tint = HudCyan,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = config.tr("Chuyển sang Giao diện TV", "Switch to TV UI"),
                    color = HudCyan,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "⇄",
                color = HudCyan,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }

        // Thiết bị (Pin & Nhiệt độ)
        HudSectionLabel(config.tr("Thiết bị", "Device"))

        HudSurfaceRow {
            Text(
                text = config.tr("Pin", "Battery"),
                color = HudInk,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = batteryVal,
                color = batteryColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = JetBrainsMonoFontFamily
            )
        }

        HudSurfaceRow {
            Text(
                text = config.tr("Nhiệt độ máy", "Device temperature"),
                color = HudInk,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = thermalText,
                    color = HudMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (isThermalSupported) {
                    HudTagChip(text = thermalBadge, tier = thermalTier)
                }
            }
        }

        // Nút nổi (độ mờ & kéo thả)
        HudSectionLabel(config.tr("Nút nổi", "Floating button"))

        HudSliderRow(
            label = config.tr("Độ mờ khi không chạm", "Idle opacity"),
            valueText = "${(config.hudIdleOpacity * 100).roundToInt()}%",
            value = config.hudIdleOpacity,
            valueRange = 0.15f..0.90f,
            onValueChange = {
                onInteraction()
                SettingsRepository.updateHudIdleOpacity(it)
            }
        )

        HudSurfaceRow(minHeight = 42.dp) {
            Text(
                text = config.tr("Vị trí", "Position"),
                color = HudInk,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = config.tr("Kéo để di chuyển, thả gần mép để dính", "Drag anywhere, snap near edge"),
                color = HudFaint,
                fontSize = 11.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp)
            )
        }
    }
}
