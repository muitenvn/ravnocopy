package com.example.ui.components

import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.example.R
import com.example.data.ApkDownloadState
import com.example.data.UpdateCheckState
import com.example.data.UpdateChecker
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Tách dòng thông tin kỹ thuật (Ngày tạo, Dung lượng APK, Version Code, Commit) ra khỏi nội dung cập nhật
 * để gom thành 1 dòng nhỏ gọn mà KHÔNG bỏ bất kỳ thông tin nào.
 */
private data class ParsedReleaseNotes(
    val techMetaLine: String,
    val bodyNotes: String
)

private fun parseReleaseNotesPreservingAllInfo(rawNotes: String): ParsedReleaseNotes {
    if (rawNotes.isBlank()) return ParsedReleaseNotes("", "")
    val techParts = mutableListOf<String>()
    val bodyLines = mutableListOf<String>()

    for (rawLine in rawNotes.lines()) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue
        val lower = line.lowercase()
        val isTechLine = (lower.contains("dung lượng") || lower.contains("version code") || lower.contains("commit:")) &&
            (line.contains("|") || lower.contains("ngày tạo"))
        if (isTechLine) {
            val segments = line.split("|").map { it.trim() }.filter { it.isNotEmpty() }
            techParts.addAll(segments)
        } else {
            bodyLines.add(line)
        }
    }

    val compactTechLine = techParts.joinToString(" · ")
    val joinedBody = bodyLines.joinToString("\n").ifBlank { rawNotes.trim() }
    return ParsedReleaseNotes(
        techMetaLine = compactTechLine,
        bodyNotes = joinedBody
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
fun UpdateAvailableDialog(
    updateInfo: UpdateCheckState.UpdateAvailable,
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val notesScrollState = rememberScrollState()
    val mirrorChipsScrollState = rememberScrollState()
    val techMetaScrollState = rememberScrollState()
    val portraitOuterScrollState = rememberScrollState()
    val downloadState by UpdateChecker.downloadState.collectAsState()
    val githubReleasesUrl = UpdateChecker.FALLBACK_RELEASES_URL
    var selectedMirrorId by remember { mutableStateOf("auto") }
    val mirrorNodes = remember { UpdateChecker.FAST_MIRROR_NODES.filter { !it.isDirectGitHub } }

    val parsedNotes = remember(updateInfo.releaseNotes) {
        parseReleaseNotesPreservingAllInfo(updateInfo.releaseNotes)
    }

    // Các FocusRequester cho điều hướng D-Pad mượt mà, không kẹt focus
    val fastBtnFocusRequester = remember { FocusRequester() }
    val normalBtnFocusRequester = remember { FocusRequester() }
    val laterBtnFocusRequester = remember { FocusRequester() }
    val openWebBtnFocusRequester = remember { FocusRequester() }
    val installBtnFocusRequester = remember { FocusRequester() }
    val skipMirrorBtnFocusRequester = remember { FocusRequester() }
    val cancelDownloadBtnFocusRequester = remember { FocusRequester() }
    val notesBoxFocusRequester = remember { FocusRequester() }

    val totalChipCount = mirrorNodes.size + 1
    val chipFocusRequesters = remember(totalChipCount) {
        List(totalChipCount) { FocusRequester() }
    }
    val selectedChipIndex = remember(selectedMirrorId, mirrorNodes) {
        if (selectedMirrorId == "auto") {
            0
        } else {
            val idx = mirrorNodes.indexOfFirst { it.id == selectedMirrorId }
            if (idx >= 0) idx + 1 else 0
        }
    }

    val defaultFocusRequester = when (downloadState) {
        is ApkDownloadState.VerifiedReadyToInstall -> installBtnFocusRequester
        is ApkDownloadState.Downloading -> cancelDownloadBtnFocusRequester
        is ApkDownloadState.Verifying -> laterBtnFocusRequester
        else -> fastBtnFocusRequester
    }

    LaunchedEffect(downloadState) {
        if (GamepadUiNavigation.keepFocusVisibleInTvMode || GamepadUiNavigation.isGamepadModeActive) {
            for (attempt in 0..3) {
                delay(if (attempt == 0) 24L else 60L)
                val ok = runCatching {
                    defaultFocusRequester.requestFocus()
                    true
                }.getOrDefault(false)
                if (ok) break
            }
        }
    }

    val selectedNodeName = mirrorNodes.firstOrNull { it.id == selectedMirrorId }?.name
    val startFastDownload: () -> Unit = {
        UpdateChecker.startVerifiedApkDownload(
            context = context,
            updateInfo = updateInfo,
            preferredMirrorId = selectedMirrorId
        )
    }
    val startNormalDownload: () -> Unit = {
        UpdateChecker.startVerifiedApkDownload(
            context = context,
            updateInfo = updateInfo,
            preferredMirrorId = "github_direct"
        )
    }
    val openBrowserAction: () -> Unit = {
        try {
            val targetUrl = updateInfo.releaseUrl.takeIf {
                it.startsWith("https://github.com/muitenvn/Ravno-App/releases") ||
                    it.startsWith("https://github.com/muitenvn/CloudPlay-App/releases")
            } ?: githubReleasesUrl
            com.example.data.AppLogger.info("UI", "Open GitHub Releases in browser")
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            com.example.data.AppLogger.error(
                "UI",
                "Open Releases err: ${com.example.data.AppLogger.shortThrowable(e)}"
            )
        }
    }

    AdaptivePopupFrame(
        onDismissRequest = onDismiss,
        dialogTestTag = "update_available_dialog",
        defaultFocusRequester = defaultFocusRequester,
        wideWidthFraction = 0.94f,
        portraitWidthFraction = 0.92f,
        wideMaxHeightFraction = 0.92f,
        portraitMaxHeightFraction = 0.90f,
        containerColor = PopupColors.Surface,
        borderColor = PopupColors.Line,
        scrimColor = PopupColors.Scrim,
        onBackPress = onDismiss
    ) {
        val smallIconSize = rDp(15f)

        @Composable
        fun HeaderAndTechLineSection() {
            Column(verticalArrangement = Arrangement.spacedBy(gapSmall)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(gapMed)
                ) {
                    Box(
                        modifier = Modifier
                            .size(iconBoxSize)
                            .clip(RoundedCornerShape(sectionCorner))
                            .background(PopupColors.Selected)
                            .border(borderThin, PopupColors.Line, RoundedCornerShape(sectionCorner)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.NewReleases,
                            contentDescription = null,
                            tint = PopupColors.Accent,
                            modifier = Modifier.size(iconSize)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        PopupTitle(
                            text = stringResource(R.string.update_dlg_title),
                            maxLines = 1
                        )
                        Text(
                            text = stringResource(
                                R.string.update_dlg_version_arrow,
                                updateInfo.currentVersion,
                                updateInfo.latestVersion
                            ),
                            color = PopupColors.Accent,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = rSp(if (isTvUiMode) 13f else 12f),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Dòng thông tin kỹ thuật (Ngày tạo, Dung lượng APK, Mã phiên bản, Commit) gom thành 1 dòng nhỏ gọn
                if (parsedNotes.techMetaLine.isNotBlank()) {
                    Surface(
                        color = PopupColors.Surface2,
                        shape = RoundedCornerShape(chipCorner),
                        border = BorderStroke(borderThin, PopupColors.Line),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("update_dialog_tech_meta_line")
                    ) {
                        Text(
                            text = parsedNotes.techMetaLine,
                            color = PopupColors.Muted,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = rSp(10.5f),
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(techMetaScrollState)
                                .padding(horizontal = rDp(10f), vertical = rDp(5f))
                        )
                    }
                }
            }
        }

        @Composable
        fun ReleaseNotesSection(modifier: Modifier = Modifier) {
            if (parsedNotes.bodyNotes.isNotBlank()) {
                var isNotesFocused by remember { mutableStateOf(false) }
                val notesInteraction = remember { MutableInteractionSource() }
                val scrollStepPx = with(density) { rDp(42f).toPx().toInt().coerceAtLeast(24) }
                val showNotesFocus = isNotesFocused && isGamepadDetected

                Surface(
                    color = PopupColors.Surface2,
                    shape = RoundedCornerShape(sectionCorner),
                    border = BorderStroke(
                        width = if (showNotesFocus) borderFocus else borderThin,
                        color = if (showNotesFocus) PopupColors.Accent else PopupColors.Line
                    ),
                    modifier = modifier
                        .fillMaxWidth()
                        .focusRequester(notesBoxFocusRequester)
                        .focusProperties {
                            if (useTwoColumnLayout) {
                                right = defaultFocusRequester
                            } else {
                                down = chipFocusRequesters.getOrElse(selectedChipIndex) { defaultFocusRequester }
                            }
                        }
                        .onFocusChanged { isNotesFocused = it.isFocused }
                        .onKeyEvent { ev ->
                            if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                            when (ev.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                    if (notesScrollState.value < notesScrollState.maxValue) {
                                        scope.launch {
                                            notesScrollState.animateScrollTo(
                                                (notesScrollState.value + scrollStepPx).coerceAtMost(notesScrollState.maxValue)
                                            )
                                        }
                                        true
                                    } else {
                                        false
                                    }
                                }
                                KeyEvent.KEYCODE_DPAD_UP -> {
                                    if (notesScrollState.value > 0) {
                                        scope.launch {
                                            notesScrollState.animateScrollTo(
                                                (notesScrollState.value - scrollStepPx).coerceAtLeast(0)
                                            )
                                        }
                                        true
                                    } else {
                                        false
                                    }
                                }
                                else -> false
                            }
                        }
                        .focusable(interactionSource = notesInteraction)
                        .testTag("update_dialog_whats_new_section")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(notesScrollState)
                            .padding(padInner),
                        verticalArrangement = Arrangement.spacedBy(gapSmall)
                    ) {
                        Text(
                            text = stringResource(R.string.update_dlg_whats_new),
                            color = PopupColors.Accent,
                            fontFamily = SpaceGroteskFontFamily,
                            fontSize = rSp(12.5f),
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = parsedNotes.bodyNotes,
                            color = PopupColors.Text,
                            fontFamily = SpaceGroteskFontFamily,
                            fontSize = rSp(12.5f),
                            lineHeight = rSp(17.5f)
                        )
                    }
                }
            }
        }

        @Composable
        fun DownloadProgressOrStatusSection() {
            when (val dl = downloadState) {
                is ApkDownloadState.Downloading -> {
                    val mbDone = dl.downloadedBytes / (1024f * 1024f)
                    val mbTotal = if (dl.totalBytes > 0) dl.totalBytes / (1024f * 1024f) else -1f
                    val activeNodeLabel = dl.activeMirrorName.ifBlank {
                        if (dl.usingFallbackGitHub) "GitHub Direct" else "Mirror"
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(sectionCorner))
                            .background(PopupColors.Surface2)
                            .border(borderThin, PopupColors.Line, RoundedCornerShape(sectionCorner))
                            .padding(padInner),
                        verticalArrangement = Arrangement.spacedBy(gapSmall)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (dl.usingFallbackGitHub) {
                                    stringResource(
                                        R.string.update_dlg_direct_github_progress,
                                        dl.mirrorIndex,
                                        dl.totalMirrors
                                    )
                                } else {
                                    stringResource(
                                        R.string.update_dlg_mirror_progress,
                                        activeNodeLabel,
                                        dl.mirrorIndex,
                                        dl.totalMirrors
                                    )
                                },
                                color = PopupColors.Cyan,
                                fontFamily = SpaceGroteskFontFamily,
                                fontSize = rSp(12f),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (mbTotal > 0f && dl.progress >= 0f) {
                                    String.format("%.1f / %.1f MB (%.0f%%)", mbDone, mbTotal, dl.progress * 100f)
                                } else {
                                    String.format("%.1f MB", mbDone)
                                },
                                color = PopupColors.Accent,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = rSp(11.5f),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                        if (dl.progress >= 0f) {
                            LinearProgressIndicator(
                                progress = { dl.progress },
                                modifier = Modifier.fillMaxWidth(),
                                color = PopupColors.Accent,
                                trackColor = PopupColors.Line
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = PopupColors.Accent,
                                trackColor = PopupColors.Line
                            )
                        }
                        if (dl.failedMirrors.isNotEmpty()) {
                            Text(
                                text = stringResource(
                                    R.string.update_dlg_failover_notice,
                                    dl.failedMirrors.takeLast(3).joinToString(", ")
                                ),
                                color = PopupColors.Warn,
                                fontFamily = SpaceGroteskFontFamily,
                                fontSize = rSp(11.5f),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("update_dialog_failover_notice")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(gapSmall)
                        ) {
                            if (dl.mirrorIndex < dl.totalMirrors) {
                                PopupButton(
                                    text = stringResource(R.string.update_dlg_next_mirror),
                                    onClick = { UpdateChecker.skipToNextMirror() },
                                    variant = PopupButtonVariant.SECONDARY,
                                    focusRequester = skipMirrorBtnFocusRequester,
                                    testTag = "update_dialog_skip_mirror_btn",
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusProperties {
                                            right = cancelDownloadBtnFocusRequester
                                            down = laterBtnFocusRequester
                                            if (useTwoColumnLayout && parsedNotes.bodyNotes.isNotBlank()) {
                                                left = notesBoxFocusRequester
                                            }
                                        }
                                )
                            }
                            PopupButton(
                                text = stringResource(R.string.update_dlg_cancel_download),
                                onClick = { UpdateChecker.cancelApkDownload() },
                                variant = PopupButtonVariant.DANGER,
                                focusRequester = cancelDownloadBtnFocusRequester,
                                testTag = "update_dialog_cancel_download_btn",
                                modifier = Modifier
                                    .weight(1f)
                                    .focusProperties {
                                        if (dl.mirrorIndex < dl.totalMirrors) {
                                            left = skipMirrorBtnFocusRequester
                                        } else if (useTwoColumnLayout && parsedNotes.bodyNotes.isNotBlank()) {
                                            left = notesBoxFocusRequester
                                        }
                                        down = laterBtnFocusRequester
                                    }
                            )
                        }
                    }
                }

                is ApkDownloadState.Verifying -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(sectionCorner))
                            .background(PopupColors.Surface2)
                            .border(borderThin, PopupColors.Line, RoundedCornerShape(sectionCorner))
                            .padding(padInner),
                        verticalArrangement = Arrangement.spacedBy(gapSmall)
                    ) {
                        Text(
                            text = stringResource(R.string.update_dlg_verifying),
                            color = PopupColors.Accent,
                            fontFamily = SpaceGroteskFontFamily,
                            fontSize = rSp(12.5f),
                            fontWeight = FontWeight.Bold
                        )
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = PopupColors.Accent,
                            trackColor = PopupColors.Line
                        )
                    }
                }

                is ApkDownloadState.VerificationFailed -> {
                    Surface(
                        color = Color(0x28F0706B),
                        shape = RoundedCornerShape(sectionCorner),
                        border = BorderStroke(borderThin, PopupColors.Danger),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("update_dialog_sha_error_box")
                    ) {
                        Text(
                            text = if (isEn) dl.messageEn else dl.messageVi,
                            color = PopupColors.Danger,
                            fontFamily = SpaceGroteskFontFamily,
                            fontSize = rSp(12f),
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(padInner)
                        )
                    }
                }

                is ApkDownloadState.DownloadError -> {
                    Surface(
                        color = Color(0x28E3B341),
                        shape = RoundedCornerShape(sectionCorner),
                        border = BorderStroke(borderThin, PopupColors.Warn),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (isEn) dl.messageEn else dl.messageVi,
                            color = PopupColors.Warn,
                            fontFamily = SpaceGroteskFontFamily,
                            fontSize = rSp(12f),
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(padInner)
                        )
                    }
                }

                is ApkDownloadState.VerifiedReadyToInstall -> {
                    PopupButton(
                        text = stringResource(R.string.update_dlg_verified_install),
                        onClick = { UpdateChecker.launchApkInstaller(context, dl.apkFile) },
                        variant = PopupButtonVariant.PRIMARY,
                        focusRequester = installBtnFocusRequester,
                        testTag = "update_dialog_install_verified_btn",
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusProperties {
                                down = chipFocusRequesters.getOrElse(selectedChipIndex) { fastBtnFocusRequester }
                                if (useTwoColumnLayout && parsedNotes.bodyNotes.isNotBlank()) {
                                    left = notesBoxFocusRequester
                                }
                            }
                    )
                }

                ApkDownloadState.Idle -> {}
            }
        }

        @Composable
        fun MirrorChipsAndDownloadActionsSection() {
            val isBusy = downloadState is ApkDownloadState.Downloading || downloadState is ApkDownloadState.Verifying

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(gapMed)
            ) {
                if (!isBusy) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(gapSmall)
                    ) {
                        Text(
                            text = stringResource(R.string.update_dlg_select_mirror_label, mirrorNodes.size),
                            color = PopupColors.Muted,
                            fontFamily = SpaceGroteskFontFamily,
                            fontSize = rSp(11.5f),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        @Composable
                        fun MirrorChipItem(
                            chipIdx: Int,
                            chipId: String,
                            label: String,
                            isAutoChip: Boolean,
                            testTag: String
                        ) {
                            val isSelected = selectedMirrorId == chipId
                            val accentColor = if (isAutoChip) PopupColors.Accent else PopupColors.Cyan
                            val prevReq = if (chipIdx > 0) {
                                chipFocusRequesters[chipIdx - 1]
                            } else if (useTwoColumnLayout && parsedNotes.bodyNotes.isNotBlank()) {
                                notesBoxFocusRequester
                            } else {
                                chipFocusRequesters[0]
                            }
                            val nextReq = if (chipIdx + 1 < totalChipCount) {
                                chipFocusRequesters[chipIdx + 1]
                            } else {
                                fastBtnFocusRequester
                            }

                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(chipCorner))
                                    .focusProperties {
                                        left = prevReq
                                        right = nextReq
                                        down = fastBtnFocusRequester
                                        if (!useTwoColumnLayout && parsedNotes.bodyNotes.isNotBlank()) {
                                            up = notesBoxFocusRequester
                                        }
                                    }
                                    .gamepadClickable(
                                        cornerRadius = chipCorner,
                                        focusBorderColor = accentColor,
                                        focusRequester = chipFocusRequesters[chipIdx],
                                        onClick = { selectedMirrorId = chipId }
                                    )
                                    .testTag(testTag),
                                shape = RoundedCornerShape(chipCorner),
                                color = if (isSelected) PopupColors.Selected else PopupColors.Surface2,
                                border = BorderStroke(
                                    borderThin,
                                    if (isSelected) accentColor else PopupColors.Line
                                )
                            ) {
                                Text(
                                    text = label,
                                    color = if (isSelected) accentColor else if (isAutoChip) PopupColors.Text else PopupColors.Muted,
                                    fontFamily = if (isAutoChip) SpaceGroteskFontFamily else JetBrainsMonoFontFamily,
                                    fontSize = rSp(11f),
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    modifier = Modifier.padding(
                                        horizontal = rDp(9f),
                                        vertical = rDp(6f)
                                    )
                                )
                            }
                        }

                        val hasExtraBannerInRightCol = downloadState != ApkDownloadState.Idle
                        val useCompactGridForChips = useTwoColumnLayout && !hasExtraBannerInRightCol && (winH / winW.value.coerceAtLeast(1f)).value >= 0.50f

                        if (useCompactGridForChips) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(gapSmall),
                                verticalArrangement = Arrangement.spacedBy(gapSmall)
                            ) {
                                MirrorChipItem(
                                    chipIdx = 0,
                                    chipId = "auto",
                                    label = stringResource(R.string.update_dlg_mirror_auto, mirrorNodes.size),
                                    isAutoChip = true,
                                    testTag = "update_mirror_chip_auto"
                                )
                                mirrorNodes.forEachIndexed { idx, node ->
                                    MirrorChipItem(
                                        chipIdx = idx + 1,
                                        chipId = node.id,
                                        label = "#${idx + 1} ${node.name}",
                                        isAutoChip = false,
                                        testTag = "update_mirror_chip_${node.id}"
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(mirrorChipsScrollState),
                                horizontalArrangement = Arrangement.spacedBy(gapSmall),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MirrorChipItem(
                                    chipIdx = 0,
                                    chipId = "auto",
                                    label = stringResource(R.string.update_dlg_mirror_auto, mirrorNodes.size),
                                    isAutoChip = true,
                                    testTag = "update_mirror_chip_auto"
                                )
                                mirrorNodes.forEachIndexed { idx, node ->
                                    MirrorChipItem(
                                        chipIdx = idx + 1,
                                        chipId = node.id,
                                        label = "#${idx + 1} ${node.name}",
                                        isAutoChip = false,
                                        testTag = "update_mirror_chip_${node.id}"
                                    )
                                }
                            }
                        }
                    }

                    // Nút 1 (Chính - Focus mặc định): Tải nhanh qua máy chủ phụ
                    PopupButton(
                        text = if (selectedNodeName != null) {
                            stringResource(R.string.update_dlg_fast_via_node, selectedNodeName)
                        } else {
                            stringResource(R.string.update_dlg_fast_mirror)
                        },
                        onClick = startFastDownload,
                        variant = PopupButtonVariant.PRIMARY,
                        focusRequester = fastBtnFocusRequester,
                        testTag = "update_dialog_fast_cdn_btn",
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusProperties {
                                up = chipFocusRequesters.getOrElse(selectedChipIndex) { chipFocusRequesters[0] }
                                down = normalBtnFocusRequester
                                if (useTwoColumnLayout && parsedNotes.bodyNotes.isNotBlank()) {
                                    left = notesBoxFocusRequester
                                }
                            }
                    )

                    // Nút 2: Tải thường trực tiếp từ GitHub gốc
                    PopupButton(
                        text = stringResource(R.string.update_dlg_normal_github),
                        onClick = startNormalDownload,
                        variant = PopupButtonVariant.SECONDARY,
                        focusRequester = normalBtnFocusRequester,
                        testTag = "update_dialog_normal_direct_btn",
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusProperties {
                                up = fastBtnFocusRequester
                                down = laterBtnFocusRequester
                                if (useTwoColumnLayout && parsedNotes.bodyNotes.isNotBlank()) {
                                    left = notesBoxFocusRequester
                                }
                            }
                    )
                }

                // Hàng nút phụ: "Để sau" và "Mở web GitHub"
                val upFromBottomRow = when (downloadState) {
                    is ApkDownloadState.Downloading -> cancelDownloadBtnFocusRequester
                    is ApkDownloadState.Verifying -> laterBtnFocusRequester
                    else -> normalBtnFocusRequester
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gapMed)
                ) {
                    PopupButton(
                        text = stringResource(R.string.update_dlg_later),
                        onClick = onDismiss,
                        variant = PopupButtonVariant.SECONDARY,
                        focusRequester = laterBtnFocusRequester,
                        testTag = "update_dialog_later_btn",
                        modifier = Modifier
                            .weight(1f)
                            .focusProperties {
                                up = upFromBottomRow
                                right = openWebBtnFocusRequester
                                if (useTwoColumnLayout && parsedNotes.bodyNotes.isNotBlank()) {
                                    left = notesBoxFocusRequester
                                }
                            }
                    )

                    PopupButton(
                        text = stringResource(R.string.update_dlg_open_github),
                        onClick = openBrowserAction,
                        variant = PopupButtonVariant.SECONDARY,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                tint = PopupColors.Cyan,
                                modifier = Modifier.size(smallIconSize)
                            )
                        },
                        focusRequester = openWebBtnFocusRequester,
                        testTag = "update_dialog_open_browser_btn",
                        modifier = Modifier
                            .weight(1.25f)
                            .focusProperties {
                                up = upFromBottomRow
                                left = laterBtnFocusRequester
                            }
                    )
                }

                PopupHintBar()
            }
        }

        if (useTwoColumnLayout) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gapLarge),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1.06f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(gapMed)
                ) {
                    HeaderAndTechLineSection()
                    ReleaseNotesSection(modifier = Modifier.weight(1f))
                }

                Column(
                    modifier = Modifier.weight(1.0f),
                    verticalArrangement = Arrangement.spacedBy(gapMed)
                ) {
                    DownloadProgressOrStatusSection()
                    MirrorChipsAndDownloadActionsSection()
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(portraitOuterScrollState),
                verticalArrangement = Arrangement.spacedBy(gapMed)
            ) {
                HeaderAndTechLineSection()
                ReleaseNotesSection(
                    modifier = Modifier.heightIn(max = winH * 0.25f)
                )
                DownloadProgressOrStatusSection()
                MirrorChipsAndDownloadActionsSection()
            }
        }
    }
}
