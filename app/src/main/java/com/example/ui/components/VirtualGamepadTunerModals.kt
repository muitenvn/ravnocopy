package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppConfig
import com.example.ui.theme.SpaceGroteskFontFamily

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddOrManageButtonsModal(
    config: AppConfig,
    hiddenButtons: Set<String>,
    customButtons: List<CustomGamepadButtonDef>,
    abxySplitMode: Boolean,
    dpadSplitMode: Boolean,
    onAddBlankCustomButton: () -> Unit,
    onSelectCustomButton: (String) -> Unit,
    onDeleteCustomButton: (String) -> Unit,
    onToggleButtonVisibility: (String) -> Unit,
    onRestoreAll: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var pendingDeleteCustomId by remember { mutableStateOf<String?>(null) }

    pendingDeleteCustomId?.let { targetId ->
        AdaptiveConfirmPopupDialog(
            title = stringResource(R.string.vpad_confirm_delete_custom_title),
            message = stringResource(R.string.vpad_confirm_delete_custom_msg),
            confirmText = stringResource(R.string.vpad_pop_delete_btn),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                pendingDeleteCustomId = null
                onDeleteCustomButton(targetId)
            },
            onDismiss = { pendingDeleteCustomId = null },
            confirmVariant = PopupButtonVariant.DANGER,
            defaultFocusOnDismiss = true
        )
    }

    val activeNodes = remember(abxySplitMode, dpadSplitMode) {
        ALL_GAMEPAD_NODES.filter { node ->
            when (node.id) {
                "abxy" -> !abxySplitMode
                "btn_a", "btn_b", "btn_x", "btn_y" -> abxySplitMode
                "dpad" -> !dpadSplitMode
                "dpad_up", "dpad_down", "dpad_left", "dpad_right" -> dpadSplitMode
                else -> true
            }
        }
    }
    val isEn = config.isSettingsEnglishUI()

    BoxWithConstraints(contentAlignment = Alignment.Center) {
        val modalMaxH = (maxHeight * 0.88f).coerceAtLeast(240.dp)
        Surface(
            modifier = modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 460.dp)
                .heightIn(max = modalMaxH)
                .testTag("virtual_gamepad_add_button_modal"),
            shape = RoundedCornerShape(20.dp),
            color = PopupColors.Surface,
            border = BorderStroke(1.dp, PopupColors.Line),
            shadowElevation = 0.dp
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.vpad_modal_title),
                        color = PopupColors.Text,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (hiddenButtons.isNotEmpty()) {
                            HudButton(
                                text = stringResource(R.string.vpad_modal_show_all),
                                onClick = onRestoreAll,
                                minHeight = 36.dp,
                                fontSize = 12.sp,
                                containerOverride = PopupColors.Selected,
                                contentOverride = PopupColors.Accent
                            )
                        }
                        HudButton(
                            text = stringResource(R.string.vpad_pop_done),
                            onClick = onClose,
                            minHeight = 36.dp,
                            fontSize = 12.sp,
                            containerOverride = PopupColors.Surface2,
                            contentOverride = PopupColors.Text
                        )
                    }
                }

                // Nút tạo nút trống tùy chỉnh (xanh phẳng đồng bộ chuẩn nút chính)
                HudButton(
                    text = stringResource(R.string.vpad_modal_add_blank_btn),
                    onClick = onAddBlankCustomButton,
                    style = HudButtonStyle.MAIN,
                    minHeight = 44.dp,
                    fontSize = 13.sp,
                    containerOverride = PopupColors.Accent,
                    contentOverride = PopupColors.OnAccent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("virtual_gamepad_create_blank_button")
                )

                if (customButtons.isNotEmpty()) {
                    HudSectionLabel(
                        text = stringResource(R.string.vpad_modal_custom_hint, customButtons.size)
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        customButtons.forEach { customDef ->
                            val badge = customDef.resolvedBadge(isEn)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = PopupColors.Surface2,
                                border = BorderStroke(1.dp, PopupColors.Cyan),
                                shadowElevation = 0.dp
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                                ) {
                                    Text(
                                        text = badge,
                                        color = PopupColors.Cyan,
                                        fontFamily = SpaceGroteskFontFamily,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.clickable { onSelectCustomButton(customDef.id) }
                                    )
                                    Text(
                                        text = "✕",
                                        color = PopupColors.Danger,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clickable { pendingDeleteCustomId = customDef.id }
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.vpad_modal_standard_hint),
                    color = PopupColors.Muted,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = 12.sp
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    activeNodes.forEach { node ->
                        val isHidden = node.id in hiddenButtons
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isHidden) Color(0x28F0706B) else PopupColors.Selected,
                            border = BorderStroke(1.dp, if (isHidden) PopupColors.Danger else PopupColors.Accent),
                            modifier = Modifier.clickable { onToggleButtonVisibility(node.id) },
                            shadowElevation = 0.dp
                        ) {
                            Text(
                                text = if (isHidden) "＋ ${node.shortBadge}" else "✓ ${node.shortBadge}",
                                color = if (isHidden) PopupColors.Danger else PopupColors.Accent,
                                fontFamily = SpaceGroteskFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
