package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppConfig
import com.example.data.AutoLayoutSource
import com.example.data.DetectedGameGenre
import com.example.data.GamepadButtonPressMode
import com.example.data.GamepadFingerCount
import com.example.data.GamepadHapticLevel
import com.example.data.GamepadLayoutMode
import com.example.data.GamepadLayoutPreset
import com.example.data.GamepadStickCurve
import com.example.data.ResolvedAutoGamepadProfile
import com.example.data.SettingsRepository
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import kotlin.math.roundToInt

@Composable
private fun localizedPresetShortLabel(preset: GamepadLayoutPreset): String = when (preset) {
    GamepadLayoutPreset.STANDARD -> stringResource(R.string.gamepad_preset_standard)
    GamepadLayoutPreset.FPS_PRO -> stringResource(R.string.gamepad_preset_fps)
    GamepadLayoutPreset.RACING -> stringResource(R.string.gamepad_preset_racing)
    GamepadLayoutPreset.FIGHTING -> stringResource(R.string.gamepad_preset_fighting)
    GamepadLayoutPreset.SPORTS -> stringResource(R.string.gamepad_preset_sports)
    GamepadLayoutPreset.COMPACT -> stringResource(R.string.gamepad_preset_compact)
}

@Composable
internal fun localizedGenreShortLabel(genre: DetectedGameGenre): String = when (genre) {
    DetectedGameGenre.FPS -> stringResource(R.string.gamepad_preset_fps)
    DetectedGameGenre.ACTION_ADVENTURE -> stringResource(R.string.gamepad_genre_action_adventure)
    DetectedGameGenre.NARRATIVE -> stringResource(R.string.gamepad_genre_narrative)
    DetectedGameGenre.RACING -> stringResource(R.string.gamepad_preset_racing)
    DetectedGameGenre.FIGHTING -> stringResource(R.string.gamepad_preset_fighting)
    DetectedGameGenre.SPORTS -> stringResource(R.string.gamepad_preset_sports)
    DetectedGameGenre.RPG -> stringResource(R.string.gamepad_genre_rpg)
    DetectedGameGenre.STRATEGY -> stringResource(R.string.gamepad_genre_strategy)
    DetectedGameGenre.SIMULATION -> stringResource(R.string.gamepad_genre_simulation)
    DetectedGameGenre.PLATFORMER -> stringResource(R.string.gamepad_genre_platformer)
    DetectedGameGenre.SURVIVAL -> stringResource(R.string.gamepad_genre_survival)
    DetectedGameGenre.HORROR_STEALTH -> stringResource(R.string.gamepad_genre_horror_stealth)
    DetectedGameGenre.STANDARD -> stringResource(R.string.gamepad_preset_standard)
}

/**
 * Mẫu 5 – Popover cạnh nút tay cầm ảo:
 * - Bỏ kích thước cố định; nhận kích thước thích ứng từ VirtualGamepad.
 * - Mặc định gọn, chỉ hiện các mục hay dùng (Cỡ, Độ mờ, Cách bấm) + 2 nút [Thêm] (phụ) và [Xong] (chính xanh).
 * - Các mục ít dùng (đặt lại, tách cụm ABXY/D-Pad, ẩn/xóa, dịch px, ngang·dọc, tổ hợp, vuốt, rung, vùng chết)
 *   xếp gọn trong mục [Thêm].
 * - Mọi thao tác xóa/đặt lại phá hủy đi qua hộp xác nhận chuẩn P1 (AdaptiveConfirmPopupDialog).
 */
@Composable
internal fun GamepadNodePopover(
    nodeId: String,
    config: AppConfig,
    isEditPositionMode: Boolean,
    hasActiveGameKey: Boolean,
    hasPerGameCustomLayout: Boolean,
    gameDisplayName: String?,
    activeAutoProfile: ResolvedAutoGamepadProfile? = null,
    effectivePreset: GamepadLayoutPreset = config.gamepadLayoutPreset,
    effectiveGenre: DetectedGameGenre = DetectedGameGenre.STANDARD,
    effectiveLayoutMode: GamepadLayoutMode = config.gamepadLayoutMode,
    effectiveGenreSizeTier: com.example.data.GamepadGenreSizeTier = config.gamepadGenreSizeTier,
    autoDetectedGenre: DetectedGameGenre = DetectedGameGenre.STANDARD,
    isManualGenreOverride: Boolean = false,
    effectiveFingerCount: GamepadFingerCount = GamepadFingerCount.TWO,
    isPerGameFingerOverride: Boolean = false,
    isScaleAutoClamped: Boolean = false,
    nodeOffset: Pair<Float, Float>,
    nodeScaleMult: Float,
    nodeOpacity: Float,
    nodeHaptic: GamepadHapticLevel,
    nodeBehavior: GamepadButtonBehavior,
    customButtonDef: CustomGamepadButtonDef?,
    abxySplitMode: Boolean,
    dpadSplitMode: Boolean,
    onSelectLayoutMode: (GamepadLayoutMode) -> Unit = { SettingsRepository.updateGamepadLayoutMode(it) },
    onSelectGenreSizeTier: (com.example.data.GamepadGenreSizeTier) -> Unit = { SettingsRepository.updateGamepadGenreSizeTier(it) },
    onSelectPreset: (GamepadLayoutPreset) -> Unit = { SettingsRepository.updateGamepadLayoutPreset(it) },
    onSelectGenreOverride: (DetectedGameGenre?) -> Unit = {},
    onSelectFingerCount: (GamepadFingerCount, Boolean) -> Unit = { _, _ -> },
    onToggleFingerScope: (Boolean) -> Unit = {},
    onScaleChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onHapticChange: (GamepadHapticLevel) -> Unit,
    onBehaviorChange: (GamepadButtonBehavior) -> Unit,
    onCustomButtonDefChange: (CustomGamepadButtonDef) -> Unit,
    onNudge: (Float, Float) -> Unit,
    onHideOrDeleteNode: () -> Unit,
    onResetNode: () -> Unit,
    onToggleAbxySplit: () -> Unit,
    onToggleDpadSplit: () -> Unit,
    onEnterEditMode: () -> Unit,
    onUseGlobalLayout: () -> Unit,
    onShowAll: () -> Unit,
    onResetAll: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showResetAllConfirm by remember { mutableStateOf(false) }
    var showResetToAutoConfirm by remember { mutableStateOf(false) }
    var showDeleteCustomConfirm by remember(nodeId) { mutableStateOf(false) }
    var showMoreOptions by remember(nodeId) { mutableStateOf(false) }

    if (showResetAllConfirm) {
        AdaptiveConfirmPopupDialog(
            title = stringResource(R.string.confirm_reset_gamepad_title),
            message = stringResource(R.string.confirm_reset_gamepad_msg_all),
            confirmText = stringResource(R.string.confirm_reset_gamepad_btn),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                showResetAllConfirm = false
                onResetAll()
            },
            onDismiss = { showResetAllConfirm = false },
            confirmButtonTestTag = "tuner_confirm_reset_positions_btn",
            dismissButtonTestTag = "tuner_cancel_reset_positions_btn",
            confirmVariant = PopupButtonVariant.DANGER,
            defaultFocusOnDismiss = true
        )
    }

    if (showResetToAutoConfirm) {
        AdaptiveConfirmPopupDialog(
            title = stringResource(R.string.confirm_reset_to_auto_title),
            message = stringResource(R.string.confirm_reset_to_auto_msg),
            confirmText = stringResource(R.string.gamepad_auto_reset_to_auto_btn),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                showResetToAutoConfirm = false
                onUseGlobalLayout()
            },
            onDismiss = { showResetToAutoConfirm = false },
            confirmButtonTestTag = "tuner_confirm_reset_to_auto_btn",
            dismissButtonTestTag = "tuner_cancel_reset_to_auto_btn",
            confirmVariant = PopupButtonVariant.DANGER,
            defaultFocusOnDismiss = true
        )
    }

    if (showDeleteCustomConfirm && customButtonDef != null) {
        AdaptiveConfirmPopupDialog(
            title = stringResource(R.string.vpad_confirm_delete_custom_title),
            message = stringResource(R.string.vpad_confirm_delete_custom_msg),
            confirmText = stringResource(R.string.vpad_pop_delete_btn),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                showDeleteCustomConfirm = false
                onHideOrDeleteNode()
            },
            onDismiss = { showDeleteCustomConfirm = false },
            confirmButtonTestTag = "virtual_gamepad_confirm_delete_custom_btn",
            dismissButtonTestTag = "virtual_gamepad_cancel_delete_custom_btn",
            confirmVariant = PopupButtonVariant.DANGER,
            defaultFocusOnDismiss = true
        )
    }

    val isEnUi = config.isSettingsEnglishUI()
    val nodeInfo = remember(nodeId) { ALL_GAMEPAD_NODES.find { it.id == nodeId } }
    val title = when {
        nodeId == "all" -> stringResource(R.string.vpad_pop_all_title)
        customButtonDef != null -> {
            val badge = customButtonDef.resolvedBadge(isEnUi)
            stringResource(R.string.vpad_pop_custom_title, badge)
        }
        nodeInfo != null -> config.tr(nodeInfo.labelVi, nodeInfo.labelEn)
        else -> nodeId
    }

    Surface(
        modifier = modifier
            .widthIn(min = 236.dp, max = 356.dp)
            .testTag(if (nodeId == "all") "virtual_gamepad_tuner_panel" else "virtual_gamepad_node_popover"),
        shape = RoundedCornerShape(16.dp),
        color = PopupColors.Surface,
        border = BorderStroke(1.dp, PopupColors.Line),
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header phẳng theo Mẫu 5: Tên nút + nhãn trạng thái "Đang sửa"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    color = PopupColors.Text,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.vpad_pop_editing),
                    color = PopupColors.Cyan,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }

            // Nội dung cuộn gọn gàng
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (nodeId == "all") {
                    GlobalPopoverBody(
                        config = config,
                        effectiveLayoutMode = effectiveLayoutMode,
                        effectiveGenreSizeTier = effectiveGenreSizeTier,
                        isEnUi = isEnUi,
                        isEditPositionMode = isEditPositionMode,
                        hasActiveGameKey = hasActiveGameKey,
                        hasPerGameCustomLayout = hasPerGameCustomLayout,
                        gameDisplayName = gameDisplayName,
                        activeAutoProfile = activeAutoProfile,
                        effectiveGenre = effectiveGenre,
                        autoDetectedGenre = autoDetectedGenre,
                        isManualGenreOverride = isManualGenreOverride,
                        effectiveFingerCount = effectiveFingerCount,
                        isPerGameFingerOverride = isPerGameFingerOverride,
                        isScaleAutoClamped = isScaleAutoClamped,
                        showMoreOptions = showMoreOptions,
                        onSelectLayoutMode = onSelectLayoutMode,
                        onSelectGenreSizeTier = onSelectGenreSizeTier,
                        onSelectPreset = onSelectPreset,
                        onSelectGenreOverride = onSelectGenreOverride,
                        onSelectFingerCount = onSelectFingerCount,
                        onToggleFingerScope = onToggleFingerScope,
                        onEnterEditMode = onEnterEditMode,
                        onUseGlobalLayout = onUseGlobalLayout,
                        onRequestResetToAuto = { showResetToAutoConfirm = true },
                        onShowAll = onShowAll,
                        onRequestResetAll = { showResetAllConfirm = true }
                    )
                } else {
                    SingleNodePopoverBody(
                        nodeId = nodeId,
                        config = config,
                        effectivePreset = effectivePreset,
                        nodeInfo = nodeInfo,
                        nodeOffset = nodeOffset,
                        nodeScaleMult = nodeScaleMult,
                        nodeOpacity = nodeOpacity,
                        nodeHaptic = nodeHaptic,
                        nodeBehavior = nodeBehavior,
                        customButtonDef = customButtonDef,
                        abxySplitMode = abxySplitMode,
                        dpadSplitMode = dpadSplitMode,
                        showMoreOptions = showMoreOptions,
                        onScaleChange = onScaleChange,
                        onOpacityChange = onOpacityChange,
                        onHapticChange = onHapticChange,
                        onBehaviorChange = onBehaviorChange,
                        onCustomButtonDefChange = onCustomButtonDefChange,
                        onNudge = onNudge,
                        onToggleAbxySplit = onToggleAbxySplit,
                        onToggleDpadSplit = onToggleDpadSplit,
                        onRequestHideOrDeleteNode = {
                            if (customButtonDef != null) {
                                showDeleteCustomConfirm = true
                            } else {
                                onHideOrDeleteNode()
                            }
                        },
                        onResetNode = onResetNode
                    )
                }
            }

            // Hàng 2 nút chuẩn Mẫu 5: [Thêm] (phụ) + [Xong] (chính xanh)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val moreText = if (showMoreOptions) {
                    stringResource(R.string.vpad_pop_less)
                } else {
                    stringResource(R.string.vpad_pop_more)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (showMoreOptions) PopupColors.Selected else PopupColors.Surface2)
                        .border(
                            1.dp,
                            if (showMoreOptions) PopupColors.Accent else PopupColors.Line,
                            RoundedCornerShape(11.dp)
                        )
                        .clickable(role = Role.Button) { showMoreOptions = !showMoreOptions }
                        .semantics { contentDescription = moreText }
                        .testTag("virtual_gamepad_popover_more_btn")
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = moreText,
                        color = if (showMoreOptions) PopupColors.Accent else PopupColors.Text,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val doneText = stringResource(R.string.vpad_pop_done)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(PopupColors.Accent)
                        .clickable(role = Role.Button) { onClose() }
                        .semantics { contentDescription = doneText }
                        .testTag("virtual_gamepad_popover_close")
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = doneText,
                        color = PopupColors.OnAccent,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlobalPopoverBody(
    config: AppConfig,
    effectiveLayoutMode: GamepadLayoutMode,
    effectiveGenreSizeTier: com.example.data.GamepadGenreSizeTier,
    isEnUi: Boolean,
    isEditPositionMode: Boolean,
    hasActiveGameKey: Boolean,
    hasPerGameCustomLayout: Boolean,
    gameDisplayName: String?,
    activeAutoProfile: ResolvedAutoGamepadProfile?,
    effectiveGenre: DetectedGameGenre,
    autoDetectedGenre: DetectedGameGenre,
    isManualGenreOverride: Boolean,
    effectiveFingerCount: GamepadFingerCount,
    isPerGameFingerOverride: Boolean,
    isScaleAutoClamped: Boolean,
    showMoreOptions: Boolean,
    onSelectLayoutMode: (GamepadLayoutMode) -> Unit,
    onSelectGenreSizeTier: (com.example.data.GamepadGenreSizeTier) -> Unit,
    onSelectPreset: (GamepadLayoutPreset) -> Unit,
    onSelectGenreOverride: (DetectedGameGenre?) -> Unit,
    onSelectFingerCount: (GamepadFingerCount, Boolean) -> Unit,
    onToggleFingerScope: (Boolean) -> Unit,
    onEnterEditMode: () -> Unit,
    onUseGlobalLayout: () -> Unit,
    onRequestResetToAuto: () -> Unit,
    onShowAll: () -> Unit,
    onRequestResetAll: () -> Unit
) {
    var showGenrePicker by remember { mutableStateOf(false) }

    // Các mục hay dùng luôn hiển thị ngay
    HudSectionLabel(text = stringResource(R.string.gamepad_layout_mode_title))
    HudSegmentedControl(
        options = listOf(
            stringResource(R.string.gamepad_layout_mode_global),
            stringResource(R.string.gamepad_layout_mode_auto),
            stringResource(R.string.gamepad_layout_mode_per_game)
        ),
        selectedIndex = when (effectiveLayoutMode) {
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
            onSelectLayoutMode(mode)
        },
        bgColor = PopupColors.Surface2,
        minButtonHeight = 32.dp,
        fontSize = 10.5.sp
    )

    val genreName = localizedGenreShortLabel(effectiveGenre)

    when (effectiveLayoutMode) {
        GamepadLayoutMode.AUTO_BY_GAME -> {
            if (hasActiveGameKey || activeAutoProfile != null) {
                val badgeText = when {
                    isManualGenreOverride -> stringResource(R.string.gamepad_genre_manual_badge, genreName)
                    activeAutoProfile?.source == AutoLayoutSource.COMMUNITY_BETTER_XCLOUD -> stringResource(
                        R.string.gamepad_auto_badge_community,
                        activeAutoProfile.author.ifBlank { genreName }
                    )
                    activeAutoProfile?.source == AutoLayoutSource.AI_GITHUB -> stringResource(
                        R.string.gamepad_auto_badge_ai,
                        genreName
                    )
                    else -> stringResource(R.string.gamepad_auto_badge_genre, genreName)
                }
                val badgeColor = when {
                    isManualGenreOverride -> PopupColors.Cyan
                    activeAutoProfile?.source == AutoLayoutSource.AI_GITHUB -> PopupColors.Cyan
                    else -> PopupColors.Accent
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = PopupColors.Surface2,
                    border = BorderStroke(1.dp, PopupColors.Line),
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = gameDisplayName?.takeIf { it.isNotBlank() }
                                        ?: activeAutoProfile?.matchedTitle?.takeIf { it.isNotBlank() }
                                        ?: stringResource(R.string.gamepad_current_game_fallback),
                                    color = PopupColors.Text,
                                    fontFamily = SpaceGroteskFontFamily,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = badgeText,
                                    color = badgeColor,
                                    fontFamily = SpaceGroteskFontFamily,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("tuner_auto_layout_source_label")
                                )
                            }
                            if (hasActiveGameKey) {
                                Spacer(modifier = Modifier.width(6.dp))
                                val changeLabel = stringResource(R.string.gamepad_genre_change_btn)
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 32.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (showGenrePicker) PopupColors.Selected else PopupColors.Surface)
                                        .border(
                                            1.dp,
                                            if (showGenrePicker) PopupColors.Accent else PopupColors.Line,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable(role = Role.Button) { showGenrePicker = !showGenrePicker }
                                        .semantics { contentDescription = changeLabel }
                                        .testTag("tuner_change_genre_btn")
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = changeLabel,
                                        color = if (showGenrePicker) PopupColors.Accent else PopupColors.Text,
                                        fontFamily = SpaceGroteskFontFamily,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        if (showGenrePicker && hasActiveGameKey) {
                            val autoName = localizedGenreShortLabel(autoDetectedGenre)
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                // Tùy chọn quay lại tự nhận diện
                                val autoSelected = !isManualGenreOverride
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (autoSelected) PopupColors.Selected else PopupColors.Surface,
                                    border = BorderStroke(
                                        1.dp,
                                        if (autoSelected) PopupColors.Cyan else PopupColors.Line
                                    ),
                                    modifier = Modifier
                                        .clickable(role = Role.Button) {
                                            onSelectGenreOverride(null)
                                            showGenrePicker = false
                                        }
                                        .testTag("tuner_genre_chip_auto"),
                                    shadowElevation = 0.dp
                                ) {
                                    Text(
                                        text = stringResource(R.string.gamepad_genre_auto_option, autoName),
                                        color = if (autoSelected) PopupColors.Cyan else PopupColors.Muted,
                                        fontFamily = SpaceGroteskFontFamily,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                    )
                                }

                                DetectedGameGenre.entries.forEach { g ->
                                    val selected = isManualGenreOverride && effectiveGenre == g
                                    val gLabel = localizedGenreShortLabel(g)
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (selected) PopupColors.Selected else PopupColors.Surface,
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) PopupColors.Accent else PopupColors.Line
                                        ),
                                        modifier = Modifier
                                            .clickable(role = Role.Button) {
                                                onSelectGenreOverride(g)
                                                showGenrePicker = false
                                            }
                                            .testTag("tuner_genre_chip_${g.name.lowercase()}"),
                                        shadowElevation = 0.dp
                                    ) {
                                        Text(
                                            text = gLabel,
                                            color = if (selected) PopupColors.Accent else PopupColors.Text,
                                            fontFamily = SpaceGroteskFontFamily,
                                            fontSize = 10.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (hasPerGameCustomLayout) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.gamepad_auto_customized_note),
                                    color = PopupColors.Muted,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                HudButton(
                                    text = stringResource(R.string.gamepad_auto_reset_to_auto_btn),
                                    onClick = onRequestResetToAuto,
                                    minHeight = 30.dp,
                                    fontSize = 10.5.sp,
                                    containerOverride = PopupColors.Surface,
                                    contentOverride = PopupColors.Cyan,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("tuner_reset_to_auto_layout_btn")
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.gamepad_auto_lobby_hint),
                    color = PopupColors.Muted,
                    fontSize = 11.sp
                )
            }
        }

        GamepadLayoutMode.PER_GAME -> {
            if (hasActiveGameKey) {
                HudSurfaceRow(minHeight = 34.dp, bgColor = PopupColors.Surface2) {
                    Text(
                        text = gameDisplayName?.takeIf { it.isNotBlank() } ?: config.tr("Game hiện tại", "Current game"),
                        color = if (hasPerGameCustomLayout) PopupColors.Accent else PopupColors.Muted,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (hasPerGameCustomLayout) {
                        Spacer(modifier = Modifier.width(6.dp))
                        HudButton(
                            text = stringResource(R.string.gamepad_layout_mode_global),
                            onClick = onUseGlobalLayout,
                            minHeight = 28.dp,
                            fontSize = 10.5.sp,
                            containerOverride = PopupColors.Surface,
                            contentOverride = PopupColors.Cyan,
                            modifier = Modifier.testTag("tuner_use_global_layout_btn")
                        )
                    }
                }
            } else {
                Text(
                    text = config.tr(
                        "Đang ở sảnh Xbox — vào một game cụ thể để lưu bố cục riêng.",
                        "In Xbox hub — launch a game to store a per-game layout."
                    ),
                    color = PopupColors.Muted,
                    fontSize = 11.sp
                )
            }
        }

        GamepadLayoutMode.GLOBAL -> Unit
    }

    // Chọn nhanh số ngón chơi (2 / 3 / 4 ngón) + phạm vi nhớ (theo thể loại / riêng game này)
    HudSectionLabel(text = stringResource(R.string.gamepad_fingers_title))
    val fingerOptions = GamepadFingerCount.entries
    HudSegmentedControl(
        options = fingerOptions.map { stringResource(R.string.gamepad_fingers_option, it.fingers) },
        selectedIndex = fingerOptions.indexOf(effectiveFingerCount).coerceAtLeast(0),
        onSelect = { idx ->
            fingerOptions.getOrNull(idx)?.let { chosen ->
                onSelectFingerCount(chosen, isPerGameFingerOverride && hasActiveGameKey)
            }
        },
        bgColor = PopupColors.Surface2,
        minButtonHeight = 32.dp,
        fontSize = 10.5.sp
    )
    if (hasActiveGameKey) {
        HudSegmentedControl(
            options = listOf(
                stringResource(R.string.gamepad_fingers_scope_genre, genreName),
                stringResource(R.string.gamepad_fingers_scope_game)
            ),
            selectedIndex = if (isPerGameFingerOverride) 1 else 0,
            onSelect = { idx ->
                onToggleFingerScope(idx == 1)
            },
            bgColor = PopupColors.Surface2,
            minButtonHeight = 28.dp,
            fontSize = 9.8.sp
        )
    }

    if (effectiveLayoutMode == GamepadLayoutMode.AUTO_BY_GAME) {
        val sizeTiers = com.example.data.GamepadGenreSizeTier.entries
        HudSectionLabel(text = stringResource(R.string.gamepad_button_size_title))
        HudSegmentedControl(
            options = listOf(
                stringResource(R.string.gamepad_size_tier_small),
                stringResource(R.string.gamepad_size_tier_medium),
                stringResource(R.string.gamepad_size_tier_large)
            ),
            selectedIndex = sizeTiers.indexOf(effectiveGenreSizeTier).coerceAtLeast(0),
            onSelect = { idx ->
                sizeTiers.getOrNull(idx)?.let { onSelectGenreSizeTier(it) }
            },
            bgColor = PopupColors.Surface2,
            minButtonHeight = 32.dp,
            fontSize = 10.5.sp,
            tagPrefix = "tuner_genre_size_tier"
        )
    } else {
        HudSliderRow(
            label = stringResource(R.string.vpad_pop_size),
            valueText = "${(config.gamepadScale * 100).roundToInt()}%",
            value = config.gamepadScale,
            valueRange = 0.75f..1.35f,
            onValueChange = { SettingsRepository.updateGamepadScale(it) },
            bgColor = PopupColors.Surface2
        )
    }
    if (isScaleAutoClamped) {
        Text(
            text = stringResource(R.string.gamepad_scale_auto_fit_note),
            color = PopupColors.Cyan,
            fontFamily = SpaceGroteskFontFamily,
            fontSize = 10.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .testTag("tuner_scale_auto_fit_note")
        )
    }

    HudSliderRow(
        label = stringResource(R.string.vpad_pop_opacity),
        valueText = "${(config.gamepadOpacity * 100).roundToInt()}%",
        value = config.gamepadOpacity,
        valueRange = 0.25f..0.95f,
        onValueChange = { SettingsRepository.updateGamepadOpacity(it) },
        bgColor = PopupColors.Surface2
    )

    HudButton(
        text = if (isEditPositionMode) {
            stringResource(R.string.vpad_pop_done_editing)
        } else {
            stringResource(R.string.vpad_pop_edit_buttons)
        },
        onClick = onEnterEditMode,
        style = HudButtonStyle.DEFAULT,
        minHeight = 36.dp,
        fontSize = 12.sp,
        containerOverride = PopupColors.Selected,
        contentOverride = PopupColors.Accent,
        modifier = Modifier.fillMaxWidth()
    )

    // Mục ít dùng mở rộng khi bấm [Thêm]
    if (showMoreOptions) {
        HorizontalDivider(color = PopupColors.Line, thickness = 1.dp)

        HudSectionLabel(text = config.tr("Kiểu có sẵn", "Preset"))
        val row1Presets = listOf(
            GamepadLayoutPreset.STANDARD,
            GamepadLayoutPreset.FPS_PRO,
            GamepadLayoutPreset.RACING
        )
        val row2Presets = listOf(
            GamepadLayoutPreset.FIGHTING,
            GamepadLayoutPreset.SPORTS,
            GamepadLayoutPreset.COMPACT
        )
        HudSegmentedControl(
            options = row1Presets.map { localizedPresetShortLabel(it) },
            selectedIndex = row1Presets.indexOf(config.gamepadLayoutPreset),
            onSelect = { idx ->
                row1Presets.getOrNull(idx)?.let { onSelectPreset(it) }
            },
            bgColor = PopupColors.Surface2,
            minButtonHeight = 28.dp,
            fontSize = 10.sp
        )
        HudSegmentedControl(
            options = row2Presets.map { localizedPresetShortLabel(it) },
            selectedIndex = row2Presets.indexOf(config.gamepadLayoutPreset),
            onSelect = { idx ->
                row2Presets.getOrNull(idx)?.let { onSelectPreset(it) }
            },
            bgColor = PopupColors.Surface2,
            minButtonHeight = 28.dp,
            fontSize = 10.sp
        )

        val hapticLabels = remember(isEnUi, config.appLanguage) {
            GamepadHapticLevel.entries.map { config.tr(it.titleVi, it.titleEn) }
        }

        HudSectionLabel(text = config.tr("Rung nút mặc định", "Button Haptics"))
        HudSegmentedControl(
            options = hapticLabels,
            selectedIndex = GamepadHapticLevel.entries.indexOf(config.gamepadHapticLevel).coerceAtLeast(0),
            onSelect = { idx ->
                GamepadHapticLevel.entries.getOrNull(idx)?.let {
                    SettingsRepository.updateGamepadHapticLevel(it)
                }
            },
            bgColor = PopupColors.Surface2,
            minButtonHeight = 30.dp,
            fontSize = 11.sp
        )

        HudSectionLabel(text = config.tr("Rung từ game", "Game Rumble"))
        HudSegmentedControl(
            options = hapticLabels,
            selectedIndex = GamepadHapticLevel.entries.indexOf(config.gameRumbleLevel).coerceAtLeast(0),
            onSelect = { idx ->
                GamepadHapticLevel.entries.getOrNull(idx)?.let {
                    SettingsRepository.updateGameRumbleLevel(it)
                }
            },
            bgColor = PopupColors.Surface2,
            minButtonHeight = 30.dp,
            fontSize = 11.sp
        )

        HudSwitchRow(
            title = config.tr("Tự chạy nhanh (L3)", "Auto Sprint (L3)"),
            checked = config.gamepadSprintLockEnabled,
            onCheckedChange = { SettingsRepository.updateGamepadSprintLockEnabled(it) },
            bgColor = PopupColors.Surface2
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            HudButton(
                text = stringResource(R.string.vpad_modal_show_all),
                onClick = onShowAll,
                minHeight = 36.dp,
                fontSize = 11.5.sp,
                containerOverride = PopupColors.Surface2,
                contentOverride = PopupColors.Text,
                modifier = Modifier.weight(1f)
            )
            HudButton(
                text = stringResource(R.string.vpad_pop_reset_all),
                onClick = onRequestResetAll,
                minHeight = 36.dp,
                fontSize = 11.5.sp,
                containerOverride = PopupColors.Surface2,
                contentOverride = PopupColors.Danger,
                modifier = Modifier
                    .weight(1f)
                    .testTag("tuner_reset_default_layout_btn")
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SingleNodePopoverBody(
    nodeId: String,
    config: AppConfig,
    effectivePreset: GamepadLayoutPreset,
    nodeInfo: GamepadEditableNodeInfo?,
    nodeOffset: Pair<Float, Float>,
    nodeScaleMult: Float,
    nodeOpacity: Float,
    nodeHaptic: GamepadHapticLevel,
    nodeBehavior: GamepadButtonBehavior,
    customButtonDef: CustomGamepadButtonDef?,
    abxySplitMode: Boolean,
    dpadSplitMode: Boolean,
    showMoreOptions: Boolean,
    onScaleChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onHapticChange: (GamepadHapticLevel) -> Unit,
    onBehaviorChange: (GamepadButtonBehavior) -> Unit,
    onCustomButtonDefChange: (CustomGamepadButtonDef) -> Unit,
    onNudge: (Float, Float) -> Unit,
    onToggleAbxySplit: () -> Unit,
    onToggleDpadSplit: () -> Unit,
    onRequestHideOrDeleteNode: () -> Unit,
    onResetNode: () -> Unit
) {
    val isStick = nodeId == "left_stick" || nodeId == "right_stick"
    val isCluster = nodeId == "abxy" || nodeId == "dpad"

    var showComboSelector by remember(nodeId) { mutableStateOf(nodeBehavior.extraButtons.isNotEmpty()) }

    // ── MỤC HAY DÙNG (luôn hiện mặc định theo Mẫu 5) ──────────────────────────────────────
    // 1. Cỡ nút
    HudSurfaceRow(minHeight = 38.dp, bgColor = PopupColors.Surface2) {
        Text(
            text = stringResource(R.string.vpad_pop_size),
            color = PopupColors.Text,
            fontFamily = SpaceGroteskFontFamily,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold
        )
        HudStepperControl(
            valueText = "${(nodeScaleMult * 100).roundToInt()}%",
            onDecrement = { onScaleChange(nodeScaleMult - 0.10f) },
            onIncrement = { onScaleChange(nodeScaleMult + 0.10f) },
            btnBg = PopupColors.Surface,
            decTag = "virtual_gamepad_btn_scale_minus",
            incTag = "virtual_gamepad_btn_scale_plus"
        )
    }

    // 1b. Bề ngang & Bề dọc trực tiếp cho từng nút đơn (không giấu sâu trong [Thêm])
    if (!isStick && !isCluster) {
        val wPct = (nodeBehavior.widthScale * 100).roundToInt()
        val hPct = (nodeBehavior.heightScale * 100).roundToInt()
        val hasCustomDim = nodeBehavior.hasCustomDimensions()

        HudSliderRow(
            label = stringResource(R.string.vpad_pop_width),
            valueText = "$wPct%",
            value = nodeBehavior.widthScale.coerceIn(0.65f, 1.65f),
            valueRange = 0.65f..1.65f,
            onValueChange = { nextW ->
                val snappedW = ((nextW.coerceIn(0.65f, 1.65f) * 20f).roundToInt() / 20f).coerceIn(0.65f, 1.65f)
                onBehaviorChange(nodeBehavior.copy(widthScale = snappedW))
            },
            bgColor = PopupColors.Surface2
        )

        HudSliderRow(
            label = stringResource(R.string.vpad_pop_height),
            valueText = "$hPct%",
            value = nodeBehavior.heightScale.coerceIn(0.65f, 1.65f),
            valueRange = 0.65f..1.65f,
            onValueChange = { nextH ->
                val snappedH = ((nextH.coerceIn(0.65f, 1.65f) * 20f).roundToInt() / 20f).coerceIn(0.65f, 1.65f)
                onBehaviorChange(nodeBehavior.copy(heightScale = snappedH))
            },
            bgColor = PopupColors.Surface2
        )

        if (hasCustomDim) {
            HudButton(
                text = stringResource(R.string.vpad_pop_reset_dims),
                onClick = {
                    onBehaviorChange(nodeBehavior.copy(widthScale = 1.0f, heightScale = 1.0f))
                },
                minHeight = 28.dp,
                fontSize = 11.sp,
                containerOverride = PopupColors.Surface2,
                contentOverride = PopupColors.Cyan,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("virtual_gamepad_reset_dims_btn")
            )
        }
    }

    // Nếu cụm ABXY đang bị gộp, cho tách thành 4 nút A/B/X/Y ngay ở màn chỉnh chính
    if (nodeId == "abxy" && !abxySplitMode) {
        HudButton(
            text = config.tr("⇄ Tách A/B/X/Y", "⇄ Split A/B/X/Y"),
            onClick = onToggleAbxySplit,
            minHeight = 34.dp,
            fontSize = 12.sp,
            containerOverride = PopupColors.Selected,
            contentOverride = PopupColors.Accent,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("virtual_gamepad_split_abxy_toggle")
        )
    }

    // 2. Độ mờ
    HudSliderRow(
        label = stringResource(R.string.vpad_pop_opacity),
        valueText = "${(nodeOpacity * 100).roundToInt()}%",
        value = nodeOpacity,
        valueRange = 0.20f..1.00f,
        onValueChange = onOpacityChange,
        bgColor = PopupColors.Surface2
    )

    // 3. Cách bấm (cho nút đơn) hoặc Độ nhạy cần (cho Analog Stick) + gán nút Xbox nếu là nút trống tùy chỉnh
    if (isStick) {
        val isLeft = nodeId == "left_stick"
        val stickSens = if (isLeft) config.leftStickSensitivity else config.rightStickSensitivity
        val stickCurve = if (isLeft) config.leftStickCurve else config.rightStickCurve

        HudSliderRow(
            label = if (isLeft) {
                config.tr("Độ nhạy cần trái", "Left Stick Sens")
            } else {
                config.tr("Độ nhạy cần phải", "Right Stick Sens")
            },
            valueText = "${(stickSens * 100).roundToInt()}%",
            value = stickSens,
            valueRange = 0.60f..1.60f,
            onValueChange = { next ->
                if (isLeft) {
                    SettingsRepository.updateLeftStickSensitivity(next)
                } else {
                    SettingsRepository.updateRightStickSensitivity(next)
                }
            },
            bgColor = PopupColors.Surface2
        )

        val curveOptions = remember(config.appLanguage) {
            GamepadStickCurve.entries.map { config.tr(it.titleVi, it.titleEn) }
        }
        HudSectionLabel(text = config.tr("Cảm giác phản hồi", "Response Curve"))
        HudSegmentedControl(
            options = curveOptions,
            selectedIndex = GamepadStickCurve.entries.indexOf(stickCurve).coerceAtLeast(0),
            onSelect = { idx ->
                GamepadStickCurve.entries.getOrNull(idx)?.let { nextCurve ->
                    if (isLeft) {
                        SettingsRepository.updateLeftStickCurve(nextCurve)
                    } else {
                        SettingsRepository.updateRightStickCurve(nextCurve)
                    }
                }
            },
            bgColor = PopupColors.Surface2,
            minButtonHeight = 30.dp,
            fontSize = 11.sp
        )
    } else {
        if (customButtonDef != null) {
            HudSectionLabel(
                text = config.tr(
                    "Gán nút Xbox (chọn 1 hoặc nhiều):",
                    "Assign Xbox Buttons (1 or multiple):"
                )
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                XBOX_TARGET_BUTTON_CHOICES.forEach { choice ->
                    val selected = choice.index in customButtonDef.targetButtons
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected) PopupColors.Selected else PopupColors.Surface2,
                        border = BorderStroke(1.dp, if (selected) PopupColors.Accent else PopupColors.Line),
                        modifier = Modifier.clickable {
                            val nextSet = customButtonDef.targetButtons.toMutableSet()
                            if (selected) nextSet.remove(choice.index) else nextSet.add(choice.index)
                            onCustomButtonDefChange(customButtonDef.copy(targetButtons = nextSet))
                        },
                        shadowElevation = 0.dp
                    ) {
                        Text(
                            text = choice.badge,
                            color = if (selected) PopupColors.Accent else PopupColors.Muted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        if (!isCluster) {
            val pressModeLabels = remember(config.appLanguage) {
                GamepadButtonPressMode.entries.map { config.tr(it.titleVi, it.titleEn) }
            }
            HudSectionLabel(text = stringResource(R.string.vpad_pop_press_mode))
            HudSegmentedControl(
                options = pressModeLabels,
                selectedIndex = GamepadButtonPressMode.entries.indexOf(nodeBehavior.pressMode).coerceAtLeast(0),
                onSelect = { idx ->
                    GamepadButtonPressMode.entries.getOrNull(idx)?.let { mode ->
                        onBehaviorChange(nodeBehavior.copy(pressMode = mode))
                    }
                },
                bgColor = PopupColors.Surface2,
                minButtonHeight = 32.dp,
                fontSize = 11.sp
            )

            if (nodeBehavior.pressMode == GamepadButtonPressMode.TURBO) {
                HudSliderRow(
                    label = config.tr("Tốc độ nhấp", "Turbo Speed"),
                    valueText = "${nodeBehavior.turboHz} /s",
                    value = nodeBehavior.turboHz.toFloat(),
                    valueRange = 5f..20f,
                    onValueChange = { onBehaviorChange(nodeBehavior.copy(turboHz = it.roundToInt().coerceIn(5, 20))) },
                    bgColor = PopupColors.Surface2
                )
            }
        }
    }

    // ── MỤC ÍT DÙNG (chỉ hiện khi bấm nút [Thêm]) ──────────────────────────────────────────
    if (!showMoreOptions) return

    HorizontalDivider(color = PopupColors.Line, thickness = 1.dp)

    // Vi chỉnh tọa độ X/Y từng 2px
    val coordX = nodeOffset.first.roundToInt()
    val coordY = nodeOffset.second.roundToInt()
    val xSign = if (coordX > 0) "+$coordX" else "$coordX"
    val ySign = if (coordY > 0) "+$coordY" else "$coordY"
    HudSurfaceRow(minHeight = 36.dp, bgColor = PopupColors.Surface2) {
        Text(
            text = "X:$xSign Y:$ySign",
            color = PopupColors.Muted,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.testTag("virtual_gamepad_live_coords")
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(
                Triple("◀", -2f, 0f),
                Triple("▲", 0f, -2f),
                Triple("▼", 0f, 2f),
                Triple("▶", 2f, 0f)
            ).forEach { (sym, dx, dy) ->
                Surface(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .clickable { onNudge(dx, dy) },
                    shape = RoundedCornerShape(7.dp),
                    color = PopupColors.Surface,
                    border = BorderStroke(1.dp, PopupColors.Line),
                    shadowElevation = 0.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(sym, color = PopupColors.Text, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (isStick) {
        val isLeft = nodeId == "left_stick"
        val innerDz = if (isLeft) config.leftStickInnerDeadzone else config.rightStickInnerDeadzone
        val outerDz = if (isLeft) config.leftStickOuterDeadzone else config.rightStickOuterDeadzone

        HudSliderRow(
            label = config.tr("Vùng chết trong", "Inner Deadzone"),
            valueText = "${(innerDz * 100).roundToInt()}%",
            value = innerDz,
            valueRange = 0.00f..0.30f,
            onValueChange = { next ->
                if (isLeft) {
                    SettingsRepository.updateVirtualStickDeadzones(leftInner = next)
                } else {
                    SettingsRepository.updateVirtualStickDeadzones(rightInner = next)
                }
            },
            bgColor = PopupColors.Surface2
        )

        HudSliderRow(
            label = config.tr("Vùng chết ngoài", "Outer Deadzone"),
            valueText = "${(outerDz * 100).roundToInt()}%",
            value = outerDz,
            valueRange = 0.70f..1.00f,
            onValueChange = { next ->
                if (isLeft) {
                    SettingsRepository.updateVirtualStickDeadzones(leftOuter = next)
                } else {
                    SettingsRepository.updateVirtualStickDeadzones(rightOuter = next)
                }
            },
            bgColor = PopupColors.Surface2
        )

        if (isLeft) {
            HudSwitchRow(
                title = config.tr("Tự chạy nhanh (L3)", "Auto Sprint (L3)"),
                subtitle = stringResource(R.string.gamepad_l3_zone_subtitle),
                checked = config.gamepadSprintLockEnabled,
                onCheckedChange = { SettingsRepository.updateGamepadSprintLockEnabled(it) },
                bgColor = PopupColors.Surface2
            )
            if (config.gamepadSprintLockEnabled) {
                val distPct = (((nodeBehavior.sprintTriggerDistance - MIN_SPRINT_TRIGGER_DISTANCE) /
                    (MAX_SPRINT_TRIGGER_DISTANCE - MIN_SPRINT_TRIGGER_DISTANCE)) * 100f)
                    .roundToInt()
                    .coerceIn(0, 100)
                HudSliderRow(
                    label = stringResource(R.string.gamepad_l3_zone_distance_label),
                    valueText = "$distPct%",
                    value = nodeBehavior.sprintTriggerDistance,
                    valueRange = MIN_SPRINT_TRIGGER_DISTANCE..MAX_SPRINT_TRIGGER_DISTANCE,
                    onValueChange = { nextDist ->
                        onBehaviorChange(
                            nodeBehavior.copy(
                                sprintTriggerDistance = nextDist.coerceIn(
                                    MIN_SPRINT_TRIGGER_DISTANCE,
                                    MAX_SPRINT_TRIGGER_DISTANCE
                                )
                            )
                        )
                    },
                    bgColor = PopupColors.Surface2
                )
            }
        }
    } else {
        // Hình dáng nút (nút trống tùy chỉnh)
        if (customButtonDef != null) {
            val shapeSelectedIdx = when {
                nodeBehavior.hasCustomDimensions() -> 2
                customButtonDef.isRound -> 0
                else -> 1
            }
            HudSectionLabel(text = config.tr("Hình dáng nút", "Button Shape"))
            HudSegmentedControl(
                options = listOf(
                    config.tr("Tròn", "Round"),
                    config.tr("Viên thuốc", "Pill"),
                    config.tr("Tự chỉnh", "Custom")
                ),
                selectedIndex = shapeSelectedIdx,
                onSelect = { idx ->
                    when (idx) {
                        0 -> {
                            onCustomButtonDefChange(customButtonDef.copy(isRound = true))
                            if (nodeBehavior.hasCustomDimensions()) {
                                onBehaviorChange(nodeBehavior.copy(widthScale = 1.0f, heightScale = 1.0f))
                            }
                        }
                        1 -> {
                            onCustomButtonDefChange(customButtonDef.copy(isRound = false))
                            if (nodeBehavior.hasCustomDimensions()) {
                                onBehaviorChange(nodeBehavior.copy(widthScale = 1.0f, heightScale = 1.0f))
                            }
                        }
                        2 -> {
                            if (!nodeBehavior.hasCustomDimensions()) {
                                onBehaviorChange(nodeBehavior.copy(widthScale = 1.24f, heightScale = 0.88f))
                            }
                        }
                    }
                },
                bgColor = PopupColors.Surface2,
                minButtonHeight = 30.dp,
                fontSize = 11.sp
            )
        }

        if (!isCluster) {
            // Vuốt chỉnh lực cò cho LT / RT
            if (nodeId == "btn_lt" || nodeId == "btn_rt") {
                val effectiveAnalog = nodeBehavior.analogSwipe
                    ?: (effectivePreset == GamepadLayoutPreset.RACING)
                HudSwitchRow(
                    title = config.tr("Vuốt chỉnh lực cò", "Analog Trigger Swipe"),
                    subtitle = config.tr("Vuốt xuống để rà ga/phanh 0–100%", "Swipe down for 0–100% throttle/brake"),
                    checked = effectiveAnalog,
                    onCheckedChange = { enabled ->
                        onBehaviorChange(nodeBehavior.copy(analogSwipe = enabled))
                    },
                    bgColor = PopupColors.Surface2
                )
            }

            // Vuốt theo hướng cho LB / RB
            if (nodeId == "btn_lb" || nodeId == "btn_rb") {
                HudSwitchRow(
                    title = config.tr("Vuốt theo hướng", "Directional Swipe"),
                    subtitle = config.tr(
                        "Vuốt lên/xuống/trái/phải trên nút vai để bấm nhanh nút khác",
                        "Swipe up/down/left/right on bumper to trigger another button"
                    ),
                    checked = nodeBehavior.directionalSwipe,
                    onCheckedChange = { enabled ->
                        onBehaviorChange(nodeBehavior.copy(directionalSwipe = enabled))
                    },
                    bgColor = PopupColors.Surface2
                )

                if (nodeBehavior.directionalSwipe) {
                    var activeDirPicker by remember(nodeId) { mutableStateOf<String?>(null) }
                    val primaryIdx = nodeInfo?.primaryButtonIndex ?: -1
                    val directionRows = listOf(
                        Triple("up", config.tr("↑ Lên", "↑ Up"), nodeBehavior.swipeUpBtn),
                        Triple("down", config.tr("↓ Xuống", "↓ Down"), nodeBehavior.swipeDownBtn),
                        Triple("left", config.tr("← Trái", "← Left"), nodeBehavior.swipeLeftBtn),
                        Triple("right", config.tr("→ Phải", "→ Right"), nodeBehavior.swipeRightBtn)
                    )

                    directionRows.forEach { (dirKey, dirLabel, currentBtnIdx) ->
                        val currentBadge = XBOX_TARGET_BUTTON_CHOICES.firstOrNull { it.index == currentBtnIdx }?.badge
                            ?: config.tr("Không", "None")
                        val isExpanded = activeDirPicker == dirKey

                        HudSurfaceRow(
                            minHeight = 32.dp,
                            bgColor = if (isExpanded) PopupColors.Selected else PopupColors.Surface2,
                            onClick = { activeDirPicker = if (isExpanded) null else dirKey }
                        ) {
                            Text(
                                text = dirLabel,
                                color = PopupColors.Text,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = if (currentBtnIdx in 0..16) PopupColors.Selected else PopupColors.Surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (currentBtnIdx in 0..16) PopupColors.Accent else PopupColors.Line
                                ),
                                shadowElevation = 0.dp
                            ) {
                                Text(
                                    text = if (isExpanded) "$currentBadge ▾" else "$currentBadge ▸",
                                    color = if (currentBtnIdx in 0..16) PopupColors.Accent else PopupColors.Muted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        if (isExpanded) {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                val noneSelected = currentBtnIdx !in 0..16
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (noneSelected) PopupColors.Selected else PopupColors.Surface2,
                                    border = BorderStroke(1.dp, if (noneSelected) PopupColors.Accent else PopupColors.Line),
                                    modifier = Modifier.clickable {
                                        val updated = when (dirKey) {
                                            "up" -> nodeBehavior.copy(swipeUpBtn = -1)
                                            "down" -> nodeBehavior.copy(swipeDownBtn = -1)
                                            "left" -> nodeBehavior.copy(swipeLeftBtn = -1)
                                            else -> nodeBehavior.copy(swipeRightBtn = -1)
                                        }
                                        onBehaviorChange(updated)
                                        activeDirPicker = null
                                    },
                                    shadowElevation = 0.dp
                                ) {
                                    Text(
                                        text = config.tr("Không", "None"),
                                        color = if (noneSelected) PopupColors.Accent else PopupColors.Muted,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                    )
                                }

                                XBOX_TARGET_BUTTON_CHOICES.filter { it.index != primaryIdx }.forEach { choice ->
                                    val selected = currentBtnIdx == choice.index
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (selected) PopupColors.Selected else PopupColors.Surface2,
                                        border = BorderStroke(1.dp, if (selected) PopupColors.Accent else PopupColors.Line),
                                        modifier = Modifier.clickable {
                                            val updated = when (dirKey) {
                                                "up" -> nodeBehavior.copy(swipeUpBtn = choice.index)
                                                "down" -> nodeBehavior.copy(swipeDownBtn = choice.index)
                                                "left" -> nodeBehavior.copy(swipeLeftBtn = choice.index)
                                                else -> nodeBehavior.copy(swipeRightBtn = choice.index)
                                            }
                                            onBehaviorChange(updated)
                                            activeDirPicker = null
                                        },
                                        shadowElevation = 0.dp
                                    ) {
                                        Text(
                                            text = choice.badge,
                                            color = if (selected) PopupColors.Accent else PopupColors.Muted,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HudSwitchRow(
                        title = config.tr("Gửi kèm nút vai", "Include Shoulder Button"),
                        subtitle = if (nodeBehavior.swipeIncludeShoulder) {
                            config.tr(
                                "Giữ nút vai trong lúc vuốt (ra tổ hợp)",
                                "Hold shoulder button while swiping (combo)"
                            )
                        } else {
                            config.tr(
                                "Vuốt chỉ gửi nút hướng; chạm rồi nhấc mới gửi nút vai",
                                "Swipe sends direction only; tap & release sends bumper"
                            )
                        },
                        checked = nodeBehavior.swipeIncludeShoulder,
                        onCheckedChange = { include ->
                            onBehaviorChange(nodeBehavior.copy(swipeIncludeShoulder = include))
                        },
                        bgColor = PopupColors.Surface2
                    )
                }
            }

            // Gán nút bấm kèm (tổ hợp)
            if (customButtonDef == null && nodeInfo?.primaryButtonIndex != null) {
                val primaryIdx = nodeInfo.primaryButtonIndex
                val comboCount = nodeBehavior.extraButtons.size
                HudButton(
                    text = if (comboCount > 0) {
                        val names = nodeBehavior.extraButtons.sorted().mapNotNull { idx ->
                            XBOX_TARGET_BUTTON_CHOICES.find { it.index == idx }?.badge
                        }.joinToString("+")
                        config.tr("＋ Bấm kèm: $names", "＋ Combo: $names")
                    } else {
                        config.tr("＋ Gán nút bấm kèm (tổ hợp)", "＋ Add Combo Button")
                    },
                    onClick = { showComboSelector = !showComboSelector },
                    minHeight = 32.dp,
                    fontSize = 11.5.sp,
                    containerOverride = if (comboCount > 0) PopupColors.Selected else PopupColors.Surface2,
                    contentOverride = if (comboCount > 0) PopupColors.Accent else PopupColors.Muted,
                    modifier = Modifier.fillMaxWidth()
                )

                if (showComboSelector) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        XBOX_TARGET_BUTTON_CHOICES.filter { it.index != primaryIdx }.forEach { choice ->
                            val selected = choice.index in nodeBehavior.extraButtons
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) PopupColors.Selected else PopupColors.Surface2,
                                border = BorderStroke(1.dp, if (selected) PopupColors.Accent else PopupColors.Line),
                                modifier = Modifier.clickable {
                                    val nextExtras = nodeBehavior.extraButtons.toMutableSet()
                                    if (selected) nextExtras.remove(choice.index) else nextExtras.add(choice.index)
                                    onBehaviorChange(nodeBehavior.copy(extraButtons = nextExtras))
                                },
                                shadowElevation = 0.dp
                            ) {
                                Text(
                                    text = choice.badge,
                                    color = if (selected) PopupColors.Accent else PopupColors.Muted,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Rung khi bấm
        val hapticLabels = remember(config.appLanguage) {
            GamepadHapticLevel.entries.map { config.tr(it.titleVi, it.titleEn) }
        }
        HudSectionLabel(text = config.tr("Rung khi bấm", "Haptic on Press"))
        HudSegmentedControl(
            options = hapticLabels,
            selectedIndex = GamepadHapticLevel.entries.indexOf(nodeHaptic).coerceAtLeast(0),
            onSelect = { idx ->
                GamepadHapticLevel.entries.getOrNull(idx)?.let(onHapticChange)
            },
            bgColor = PopupColors.Surface2,
            minButtonHeight = 30.dp,
            fontSize = 11.sp
        )

        if (abxySplitMode && (nodeId == "abxy" || nodeId in setOf("btn_a", "btn_b", "btn_x", "btn_y"))) {
            HudButton(
                text = config.tr("⇄ Gộp ABXY", "⇄ Merge ABXY"),
                onClick = onToggleAbxySplit,
                minHeight = 34.dp,
                fontSize = 12.sp,
                containerOverride = PopupColors.Surface2,
                contentOverride = PopupColors.Accent,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("virtual_gamepad_split_abxy_toggle")
            )
        }

        if (nodeId == "dpad" || nodeId in setOf("dpad_up", "dpad_down", "dpad_left", "dpad_right")) {
            HudButton(
                text = if (dpadSplitMode) {
                    config.tr("⇄ Gộp D‑Pad", "⇄ Merge D-Pad")
                } else {
                    config.tr("⇄ Tách D‑Pad", "⇄ Split D-Pad")
                },
                onClick = onToggleDpadSplit,
                minHeight = 34.dp,
                fontSize = 12.sp,
                containerOverride = PopupColors.Surface2,
                contentOverride = if (dpadSplitMode) PopupColors.Accent else PopupColors.Text,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("virtual_gamepad_split_dpad_toggle")
            )
        }
    }

    // Ẩn/Xóa nút & Đặt lại nút này
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        HudButton(
            text = if (customButtonDef != null) {
                stringResource(R.string.vpad_pop_delete_btn)
            } else {
                stringResource(R.string.vpad_pop_hide_btn)
            },
            onClick = onRequestHideOrDeleteNode,
            minHeight = 36.dp,
            fontSize = 11.5.sp,
            containerOverride = PopupColors.Surface2,
            contentOverride = if (customButtonDef != null) PopupColors.Danger else PopupColors.Text,
            modifier = Modifier
                .weight(1f)
                .testTag("virtual_gamepad_delete_button")
        )
        HudButton(
            text = stringResource(R.string.vpad_pop_reset_single),
            onClick = onResetNode,
            minHeight = 36.dp,
            fontSize = 11.5.sp,
            containerOverride = PopupColors.Surface2,
            contentOverride = PopupColors.Text,
            modifier = Modifier
                .weight(1f)
                .testTag("virtual_gamepad_reset_single_button")
        )
    }
}
