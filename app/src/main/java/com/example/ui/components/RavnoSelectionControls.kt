package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.RavnoColors
import com.example.ui.theme.SpaceGroteskFontFamily

/**
 * Single source of truth for the unified "selected" visual state across Ravno:
 * - Selected: dark green fill ([RavnoColors.Selected]) + thicker accent border ([RavnoColors.Accent])
 *   + accent text/icon ([RavnoColors.Accent]).
 * - Unselected: level-2 surface ([RavnoColors.Surface2]) + hairline border ([RavnoColors.Line])
 *   + muted or primary text ([RavnoColors.Muted] / [RavnoColors.Text]).
 */
object RavnoSelectableDefaults {
    val SelectedBorderWidth: Dp = 2.dp
    val UnselectedBorderWidth: Dp = 1.dp

    fun containerColor(selected: Boolean): Color =
        if (selected) RavnoColors.Selected else RavnoColors.Surface2

    fun borderColor(selected: Boolean): Color =
        if (selected) RavnoColors.Accent else RavnoColors.Line

    fun borderStroke(selected: Boolean): BorderStroke = BorderStroke(
        width = if (selected) SelectedBorderWidth else UnselectedBorderWidth,
        color = borderColor(selected)
    )

    fun contentColor(selected: Boolean, unselectedColor: Color = RavnoColors.Muted): Color =
        if (selected) RavnoColors.Accent else unselectedColor
}

/**
 * Pill-shaped filter chip using the unified Ravno selected state.
 */
@Composable
fun RavnoSelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    minHeight: Dp = 36.dp,
    fontSize: TextUnit = 12.5.sp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
    contentDescriptionOverride: String? = null,
    testTagName: String? = null,
    focusRequester: FocusRequester? = null
) {
    val shape = RoundedCornerShape(999.dp)
    Surface(
        shape = shape,
        color = RavnoSelectableDefaults.containerColor(selected),
        border = RavnoSelectableDefaults.borderStroke(selected),
        modifier = modifier
            .defaultMinSize(minHeight = minHeight)
            .clip(shape)
            .gamepadClickable(
                enabled = enabled,
                cornerRadius = 999.dp,
                focusRequester = focusRequester,
                onClick = onClick
            )
            .semantics {
                this.selected = selected
                if (contentDescriptionOverride != null) {
                    contentDescription = contentDescriptionOverride
                }
            }
            .then(if (testTagName != null) Modifier.testTag(testTagName) else Modifier)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(contentPadding)
        ) {
            Text(
                text = label,
                color = RavnoSelectableDefaults.contentColor(selected),
                fontFamily = SpaceGroteskFontFamily,
                fontSize = fontSize,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Rectangular rounded option / segmented control button using the unified Ravno selected state.
 */
@Composable
fun RavnoSelectableSegment(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = 10.dp,
    minHeight: Dp = 40.dp,
    fontSize: TextUnit = 12.5.sp,
    maxLines: Int = 1,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    contentDescriptionOverride: String? = null,
    testTagName: String? = null,
    focusRequester: FocusRequester? = null,
    onStepHorizontal: ((Int) -> Unit)? = null
) {
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        shape = shape,
        color = RavnoSelectableDefaults.containerColor(selected),
        border = RavnoSelectableDefaults.borderStroke(selected),
        modifier = modifier
            .defaultMinSize(minHeight = minHeight)
            .clip(shape)
            .gamepadClickable(
                enabled = enabled,
                cornerRadius = cornerRadius,
                focusRequester = focusRequester,
                onStepHorizontal = onStepHorizontal,
                onClick = onClick
            )
            .semantics {
                this.selected = selected
                if (contentDescriptionOverride != null) {
                    contentDescription = contentDescriptionOverride
                }
            }
            .then(if (testTagName != null) Modifier.testTag(testTagName) else Modifier)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(contentPadding)
        ) {
            Text(
                text = label,
                color = RavnoSelectableDefaults.contentColor(selected),
                fontFamily = SpaceGroteskFontFamily,
                fontSize = fontSize,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Multi-line selectable option card (e.g. title + description) using the unified Ravno selected state.
 */
@Composable
fun RavnoSelectableOptionCard(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = 10.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    contentDescriptionOverride: String? = null,
    testTagName: String? = null,
    focusRequester: FocusRequester? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        shape = shape,
        color = RavnoSelectableDefaults.containerColor(selected),
        border = RavnoSelectableDefaults.borderStroke(selected),
        modifier = modifier
            .clip(shape)
            .gamepadClickable(
                enabled = enabled,
                cornerRadius = cornerRadius,
                focusRequester = focusRequester,
                onClick = onClick
            )
            .semantics {
                this.selected = selected
                if (contentDescriptionOverride != null) {
                    contentDescription = contentDescriptionOverride
                }
            }
            .then(if (testTagName != null) Modifier.testTag(testTagName) else Modifier)
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

/**
 * Vertical navigation rail destination item using the unified Ravno selected state:
 * - Selected: [RavnoColors.Selected] fill + [RavnoSelectableDefaults.SelectedBorderWidth] [RavnoColors.Accent] border + [RavnoColors.Accent] icon/label.
 * - Unselected: transparent container + [RavnoColors.Muted] icon/label.
 */
@Composable
fun RavnoSelectableNavRailItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp,
    testTagName: String? = null,
    focusRequester: FocusRequester? = null,
    badge: (@Composable BoxScope.() -> Unit)? = null
) {
    val shape = RoundedCornerShape(cornerRadius)
    val contentTint = RavnoSelectableDefaults.contentColor(selected)
    Surface(
        shape = shape,
        color = if (selected) RavnoColors.Selected else Color.Transparent,
        border = if (selected) {
            BorderStroke(RavnoSelectableDefaults.SelectedBorderWidth, RavnoColors.Accent)
        } else {
            null
        },
        modifier = modifier
            .defaultMinSize(minWidth = 68.dp, minHeight = 56.dp)
            .clip(shape)
            .gamepadClickable(
                cornerRadius = cornerRadius,
                focusRequester = focusRequester,
                onClick = onClick
            )
            .semantics {
                this.selected = selected
                contentDescription = label
            }
            .then(if (testTagName != null) Modifier.testTag(testTagName) else Modifier)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Box(
                modifier = Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentTint,
                    modifier = Modifier.size(21.dp)
                )
                if (badge != null) {
                    badge()
                }
            }
            Text(
                text = label,
                color = contentTint,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
