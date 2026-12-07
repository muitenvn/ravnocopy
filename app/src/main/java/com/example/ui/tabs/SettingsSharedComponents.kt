package com.example.ui.tabs

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.focus.focusProperties
import com.example.data.SettingsRepository
import com.example.ui.components.gamepadClickable
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.RavnoColors
import com.example.ui.theme.SpaceGroteskFontFamily

@Composable
internal fun CollapsibleSettingsGroup(
    title: String,
    subtitle: String,
    icon: ImageVector,
    expanded: Boolean,
    onToggle: () -> Unit,
    testTag: String,
    content: @Composable () -> Unit
) {
    val config = SettingsRepository.config.value
    val isEnGroup = config.isSettingsEnglishUI()
    val displayTitle = config.tr(title, title)
    val displaySubtitle = config.tr(subtitle, subtitle)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .border(
                    1.dp,
                    if (expanded) RavnoColors.Accent else RavnoColors.Line,
                    RoundedCornerShape(12.dp)
                )
                .gamepadClickable(cornerRadius = 12.dp) { onToggle() }
                .semantics {
                    contentDescription = if (expanded) {
                        if (isEnGroup) "$displayTitle, expanded, tap to collapse" else "$displayTitle, đang mở, bấm để thu gọn"
                    } else {
                        if (isEnGroup) "$displayTitle, collapsed, tap to expand" else "$displayTitle, đang thu gọn, bấm để mở rộng"
                    }
                }
                .testTag(testTag),
            color = RavnoColors.Surface
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (expanded) RavnoColors.Accent else RavnoColors.Muted,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = displayTitle,
                        color = RavnoColors.Text,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (displaySubtitle.isNotBlank()) {
                        Text(
                            text = displaySubtitle,
                            color = RavnoColors.Muted,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) {
                            if (isEnGroup) "Collapse section" else "Thu gọn nhóm"
                        } else {
                            if (isEnGroup) "Expand section" else "Mở rộng nhóm"
                        },
                        tint = if (expanded) RavnoColors.Accent else RavnoColors.Muted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        if (expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                content()
            }
        }
    }
}

@Composable
internal fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    activeColor: Color = RavnoColors.Accent,
    switchTestTag: String? = null
) {
    val config = SettingsRepository.config.value
    val displayTitle = config.tr(title, title)
    val displaySubtitle = config.tr(subtitle, subtitle)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .gamepadClickable(cornerRadius = 10.dp) {
                onCheckedChange(!checked)
            }
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = displayTitle,
                color = RavnoColors.Text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (displaySubtitle.isNotBlank()) {
                Text(
                    text = displaySubtitle,
                    color = RavnoColors.Muted,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = RavnoColors.OnAccent,
                checkedTrackColor = activeColor,
                uncheckedThumbColor = RavnoColors.Muted,
                uncheckedTrackColor = RavnoColors.Surface2,
                uncheckedBorderColor = RavnoColors.Line
            ),
            modifier = Modifier
                .focusProperties { canFocus = false }
                .then(if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier)
        )
    }
}

@Composable
internal fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    accentColor: Color,
    stepDelta: Float = 0f
) {
    val config = SettingsRepository.config.value
    val displayLabel = config.tr(label, label)
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.01f)
    val effectiveStep = if (stepDelta > 0f) {
        stepDelta
    } else if (span >= 10f) {
        2f
    } else if (span >= 0.5f) {
        0.05f
    } else {
        0.01f
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .gamepadClickable(
                cornerRadius = 10.dp,
                onStepHorizontal = { dir ->
                    val next = (value + dir * effectiveStep)
                        .coerceIn(valueRange.start, valueRange.endInclusive)
                    onValueChange(next)
                },
                onClick = {}
            )
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = displayLabel,
                color = RavnoColors.Muted,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Text(
                text = valueText,
                color = accentColor,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = RavnoColors.Line
            ),
            modifier = Modifier.focusProperties { canFocus = false }
        )
    }
}

@Composable
internal fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    val config = SettingsRepository.config.value
    val displayTitle = config.tr(title, title)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, RavnoColors.Line, RoundedCornerShape(12.dp)),
        colors = CardDefaults.cardColors(containerColor = RavnoColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (displayTitle.isNotBlank()) {
                Text(
                    text = displayTitle,
                    color = RavnoColors.Muted,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            content()
        }
    }
}
