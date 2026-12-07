package com.example.ui.tabs

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppConfig
import com.example.data.CellularOptimizationMode
import com.example.data.RecordingCaptureEngine
import com.example.data.RecordingStreamAspect
import com.example.data.SettingsRepository
import com.example.ui.components.RavnoSelectableDefaults
import com.example.ui.components.RavnoSelectableOptionCard
import com.example.ui.components.RavnoSelectableSegment
import com.example.ui.components.gamepadActionButton
import com.example.ui.theme.RavnoColors

@Composable
internal fun SettingsGraphicsFpsSection(
    config: AppConfig,
    isEn: Boolean,
    expandGraphics: Boolean,
    onToggleExpand: () -> Unit
) {
    val resShortLabel = when (config.cellularMode) {
        CellularOptimizationMode.AUTO -> config.tr("Tự động", "Auto")
        CellularOptimizationMode.DATA_SAVER_HIGH_SPEED -> "720p"
        CellularOptimizationMode.MEDIUM -> "900p"
        CellularOptimizationMode.HIGH -> "1080p"
        CellularOptimizationMode.MAX_SPEED_UNCAPPED -> "1080p+"
    }
    CollapsibleSettingsGroup(
        title = config.tr("Độ phân giải và FPS", "Resolution & FPS"),
        subtitle = "$resShortLabel · ${config.streamFpsCap.fps} FPS",
        icon = Icons.Default.Speed,
        expanded = expandGraphics,
        onToggle = onToggleExpand,
        testTag = "settings_group_graphics"
    ) {
        SettingsCard(title = "") {
            Text(
                text = config.tr("Độ phân giải", "Resolution"),
                color = RavnoColors.Muted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )

            val selectedMode = config.cellularMode
            val resolutionItems = listOf(
                Triple(CellularOptimizationMode.AUTO, config.tr("Tự động", "Auto"), "settings_graphics_mode_auto"),
                Triple(CellularOptimizationMode.DATA_SAVER_HIGH_SPEED, "720p", "settings_graphics_mode_${CellularOptimizationMode.DATA_SAVER_HIGH_SPEED.id}"),
                Triple(CellularOptimizationMode.MEDIUM, "900p", "settings_graphics_mode_${CellularOptimizationMode.MEDIUM.id}"),
                Triple(CellularOptimizationMode.HIGH, "1080p", "settings_graphics_mode_${CellularOptimizationMode.HIGH.id}"),
                Triple(CellularOptimizationMode.MAX_SPEED_UNCAPPED, "1080p+", "settings_graphics_mode_${CellularOptimizationMode.MAX_SPEED_UNCAPPED.id}")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                resolutionItems.forEach { (mode, label, tag) ->
                    RavnoSelectableSegment(
                        label = label,
                        selected = selectedMode == mode,
                        onClick = { SettingsRepository.updateCellularMode(mode) },
                        cornerRadius = 999.dp,
                        minHeight = 38.dp,
                        fontSize = 11.5.sp,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        testTagName = tag,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Text(
                text = config.tr(
                    "Tự động giữ ổn định khi mạng yếu.",
                    "Auto keeps stream stable on weak networks."
                ),
                color = RavnoColors.Muted,
                fontSize = 13.sp,
                lineHeight = 18.sp
            )

            Text(
                text = config.tr("Tốc độ khung hình (FPS)", "Frame Rate (FPS)"),
                color = RavnoColors.Muted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                com.example.data.StreamFpsCap.entries.forEach { fpsCap ->
                    RavnoSelectableSegment(
                        label = "${fpsCap.fps}",
                        selected = config.streamFpsCap == fpsCap,
                        onClick = { SettingsRepository.updateStreamFpsCap(fpsCap) },
                        cornerRadius = 10.dp,
                        minHeight = 40.dp,
                        fontSize = 13.sp,
                        testTagName = "settings_fps_cap_${fpsCap.fps}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            SettingToggleRow(
                title = config.tr("Tăng độ nét", "Sharpen Image"),
                subtitle = "",
                checked = config.clarityBoostEnabled,
                onCheckedChange = { SettingsRepository.updateClarityBoost(it) },
                switchTestTag = "settings_switch_clarity_boost"
            )

            SettingToggleRow(
                title = config.tr("Ưu tiên phản hồi mượt", "Prioritize Smooth Response"),
                subtitle = "",
                checked = config.wifiSpeedFirstPriority,
                onCheckedChange = { SettingsRepository.updateWifiSpeedFirstPriority(it) },
                switchTestTag = "settings_switch_smooth_response"
            )

            SettingToggleRow(
                title = config.tr("Giảm tải GPU", "Reduce GPU Load"),
                subtitle = "",
                checked = config.gpuLoadReductionEnabled,
                onCheckedChange = { SettingsRepository.updateGpuLoadReductionEnabled(it) },
                switchTestTag = "settings_switch_gpu_reduction"
            )

            Text(
                text = config.tr("Giao diện web Xbox", "Xbox Web Interface"),
                color = RavnoColors.Muted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                com.example.data.XboxWebUiMode.entries.forEach { uiMode ->
                    RavnoSelectableSegment(
                        label = config.tr(uiMode.shortVi, uiMode.shortEn),
                        selected = config.xboxWebUiMode == uiMode,
                        onClick = { SettingsRepository.updateXboxWebUiMode(uiMode) },
                        cornerRadius = 10.dp,
                        minHeight = 40.dp,
                        fontSize = 12.5.sp,
                        testTagName = "settings_xbox_ui_mode_${uiMode.id}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Text(
                text = config.tr(config.xboxWebUiMode.descVi, config.xboxWebUiMode.descEn),
                color = RavnoColors.Muted,
                fontSize = 13.sp,
                lineHeight = 18.sp
            )

            SettingToggleRow(
                title = config.tr("Tự động xử lý thoát Giao diện mới", "Auto-Exit New UI Handler"),
                subtitle = "",
                checked = config.autoExitPreviewHandlerEnabled,
                onCheckedChange = { SettingsRepository.updateAutoExitPreviewHandlerEnabled(it) },
                switchTestTag = "settings_switch_auto_exit_preview"
            )
        }
    }
}

/**
 * Thẻ chỉnh Màu sắc hình ảnh (3 thanh Tương phản, Tươi màu, Độ sáng) & Chế độ máy yếu,
 * được đặt trong mục "Nâng cao" (Tầng 2).
 */
@Composable
internal fun SettingsAdvancedVideoColorsAndPerfCard(
    config: AppConfig,
    isEn: Boolean
) {
    val context = LocalContext.current
    val resetColorsBtnLabel = config.tr("Đặt lại màu sắc mặc định", "Reset Colors to Default")
    val resetVideoAction: () -> Unit = {
        SettingsRepository.resetVideoDisplayDefaults()
        com.example.ui.components.NoticeCenter.success(
            context.getString(com.example.R.string.notice_video_colors_reset)
        )
    }
    SettingsCard(title = config.tr("Màu sắc hình ảnh & Hiệu năng máy yếu", "Image Colors & Low-End Performance")) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(RavnoColors.Surface2)
                .border(1.dp, RavnoColors.Line, RoundedCornerShape(12.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            LabeledSlider(
                label = config.tr("Độ tương phản", "Contrast"),
                valueText = "${config.videoContrast}%",
                value = config.videoContrast.toFloat(),
                onValueChange = { SettingsRepository.updateVideoContrast(it.toInt()) },
                valueRange = 80f..140f,
                accentColor = RavnoColors.Accent
            )
            LabeledSlider(
                label = config.tr("Độ tươi màu", "Color Saturation"),
                valueText = "${config.videoSaturation}%",
                value = config.videoSaturation.toFloat(),
                onValueChange = { SettingsRepository.updateVideoSaturation(it.toInt()) },
                valueRange = 80f..150f,
                accentColor = RavnoColors.Info
            )
            LabeledSlider(
                label = config.tr("Độ sáng", "Brightness"),
                valueText = "${config.videoBrightness}%",
                value = config.videoBrightness.toFloat(),
                onValueChange = { SettingsRepository.updateVideoBrightness(it.toInt()) },
                valueRange = 80f..130f,
                accentColor = RavnoColors.Accent
            )
        }

        OutlinedButton(
            onClick = resetVideoAction,
            modifier = Modifier
                .fillMaxWidth()
                .gamepadActionButton(cornerRadius = 10.dp, onClick = resetVideoAction)
                .semantics {
                    contentDescription = resetColorsBtnLabel
                }
                .testTag("advanced_reset_video_defaults_btn"),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, RavnoColors.Line)
        ) {
            Text(
                text = resetColorsBtnLabel,
                color = RavnoColors.Info,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        SettingToggleRow(
            title = config.tr("Chế độ máy yếu & Tiết kiệm pin", "Low-End & Battery Saver Mode"),
            subtitle = config.tr(
                "Dùng mức 720p nhẹ và tắt hiệu ứng thừa giúp máy mát, đỡ hao pin",
                "Light 720p stream & reduced effects to keep phone cool"
            ),
            checked = config.lowEndDeviceMode && config.gpuLoadReductionEnabled,
            onCheckedChange = { enabled ->
                SettingsRepository.updateLowEndDeviceMode(enabled)
                SettingsRepository.updateGpuLoadReductionEnabled(enabled)
            },
            switchTestTag = "settings_low_end_device_mode_switch"
        )
    }
}

@Composable
internal fun SettingsScreenRecordingSection(
    config: AppConfig,
    isEn: Boolean,
    expandRecording: Boolean,
    onToggleExpand: () -> Unit
) {
    val activeModeLabel = if (config.recordingCaptureEngine == RecordingCaptureEngine.DIRECT_STREAM) {
        stringResource(R.string.record_mode_xbox_title)
    } else {
        stringResource(R.string.record_mode_screen_title)
    }
    CollapsibleSettingsGroup(
        title = stringResource(R.string.qs_group_recording),
        subtitle = "$activeModeLabel · ${config.screenRecordQuality.localizedShort(isEn)}",
        icon = Icons.Default.Videocam,
        expanded = expandRecording,
        onToggle = onToggleExpand,
        testTag = "settings_group_recording"
    ) {
        SettingsCard(title = stringResource(R.string.record_mode_title)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val modes = listOf(
                    Triple(
                        RecordingCaptureEngine.HARDWARE_SCREEN,
                        stringResource(R.string.record_mode_screen_title),
                        stringResource(R.string.record_mode_screen_desc)
                    ),
                    Triple(
                        RecordingCaptureEngine.DIRECT_STREAM,
                        stringResource(R.string.record_mode_xbox_title),
                        stringResource(R.string.record_mode_xbox_desc)
                    )
                )
                modes.forEach { (engine, title, desc) ->
                    val isSelected = config.recordingCaptureEngine == engine
                    RavnoSelectableOptionCard(
                        selected = isSelected,
                        onClick = { SettingsRepository.updateRecordingCaptureEngine(engine) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        testTagName = "settings_record_mode_${engine.id}",
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = title,
                                color = RavnoSelectableDefaults.contentColor(isSelected, RavnoColors.Text),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = desc,
                                color = RavnoColors.Muted,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        if (config.recordingCaptureEngine == RecordingCaptureEngine.DIRECT_STREAM) {
            SettingsCard(title = stringResource(R.string.record_aspect_title)) {
                val aspects = listOf(
                    RecordingStreamAspect.ORIGINAL_16_9 to stringResource(R.string.record_aspect_original),
                    RecordingStreamAspect.FULL_SCREEN_CROP to stringResource(R.string.record_aspect_crop),
                    RecordingStreamAspect.FULL_SCREEN_STRETCH to stringResource(R.string.record_aspect_stretch)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    aspects.forEach { (aspect, label) ->
                        RavnoSelectableSegment(
                            label = label,
                            selected = config.recordingStreamAspect == aspect,
                            onClick = { SettingsRepository.updateRecordingStreamAspect(aspect) },
                            cornerRadius = 10.dp,
                            minHeight = 48.dp,
                            fontSize = 12.sp,
                            maxLines = 2,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                            testTagName = "settings_record_aspect_${aspect.id}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.record_aspect_note),
                    color = RavnoColors.Muted,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            }
        }

        SettingsCard(title = stringResource(R.string.qs_record_quality)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                com.example.data.ScreenRecordQuality.entries.forEach { recQuality ->
                    val isSelected = config.screenRecordQuality == recQuality
                    RavnoSelectableOptionCard(
                        selected = isSelected,
                        onClick = { SettingsRepository.updateScreenRecordQuality(recQuality) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        testTagName = "settings_record_quality_${recQuality.id}",
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = recQuality.localizedTitle(isEn),
                                color = RavnoSelectableDefaults.contentColor(isSelected, RavnoColors.Text),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = config.tr(recQuality.descVi, recQuality.descEn),
                                color = RavnoColors.Muted,
                                fontSize = 13.sp,
                                lineHeight = 17.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Text(
                text = config.tr(
                    "Tạm giảm hiệu ứng chuyển động nền khi đang quay để đỡ nặng máy.",
                    "Reduces background animations while recording to save battery."
                ),
                color = RavnoColors.Muted,
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
        }
    }
}
