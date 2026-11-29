package com.muitenvn.cloudplay.pad

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File

/**
 * Hộp thoại cập nhật & tự động tải APK cho Ravno Pad (đồng bộ PadAdaptivePopupFrame + PadPopupButton).
 */
@Composable
internal fun PadUpdateDialog(
    lang: PadLanguage,
    @Suppress("UNUSED_PARAMETER") m: PadResponsiveMetrics,
    updateInfo: PadUpdateCheckState.UpdateAvailable,
    downloadState: PadApkDownloadState,
    onStartDownload: () -> Unit,
    onSkipMirror: () -> Unit,
    onInstallApk: (File) -> Unit,
    onOpenGitHub: (String) -> Unit,
    onDismiss: () -> Unit
) {
    PadAdaptivePopupFrame(
        onDismissRequest = onDismiss,
        maxCardWidthDp = 500f,
        dialogTestTag = "pad_update_dialog"
    ) {
        val innerRadius = rDp(12f)
        val innerPad = rDp(12f)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(rDp(10f))
        ) {
            PadPopupTitle(
                text = PadStrings.updateAvailableTitle(lang, updateInfo.latestVersion)
            )

            Text(
                text = PadStrings.updateVersionDiff(lang, updateInfo.currentVersion, updateInfo.latestVersion),
                color = PadPopupColors.Cyan,
                fontFamily = FontFamily.Monospace,
                fontSize = rSp(12.5f),
                fontWeight = FontWeight.Bold
            )

            if (updateInfo.releaseNotes.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = winH * 0.30f)
                        .clip(RoundedCornerShape(innerRadius))
                        .background(PadPopupColors.Surface2)
                        .border(1.dp, PadPopupColors.Line, RoundedCornerShape(innerRadius))
                        .padding(innerPad)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = updateInfo.releaseNotes,
                        color = PadPopupColors.Muted,
                        fontSize = rSp(12.5f),
                        lineHeight = rSp(18f)
                    )
                }
            }

            // Khối trạng thái tự động tải & xác thực SHA-256
            when (downloadState) {
                is PadApkDownloadState.Downloading -> {
                    val pctText = if (downloadState.progress >= 0f) {
                        "${(downloadState.progress * 100f).toInt()}%"
                    } else {
                        "${downloadState.downloadedBytes / 1024L} KB"
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(innerRadius))
                            .background(PadPopupColors.Surface2)
                            .border(1.dp, PadPopupColors.Line, RoundedCornerShape(innerRadius))
                            .padding(innerPad)
                            .testTag("pad_update_progress_box"),
                        verticalArrangement = Arrangement.spacedBy(rDp(6f))
                    ) {
                        Text(
                            text = PadStrings.updateDownloadingStatus(lang, downloadState.activeMirrorName, pctText),
                            color = PadPopupColors.Accent,
                            fontSize = rSp(12.5f),
                            fontWeight = FontWeight.Bold
                        )
                        if (downloadState.progress >= 0f) {
                            LinearProgressIndicator(
                                progress = { downloadState.progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                                color = PadPopupColors.Accent,
                                trackColor = PadPopupColors.Line
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = PadPopupColors.Accent,
                                trackColor = PadPopupColors.Line
                            )
                        }
                    }
                }

                PadApkDownloadState.Verifying -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(innerRadius))
                            .background(PadPopupColors.Surface2)
                            .border(1.dp, PadPopupColors.Cyan, RoundedCornerShape(innerRadius))
                            .padding(innerPad),
                        verticalArrangement = Arrangement.spacedBy(rDp(6f))
                    ) {
                        Text(
                            text = PadStrings.updateVerifyingShaStatus(lang),
                            color = PadPopupColors.Cyan,
                            fontSize = rSp(12.5f),
                            fontWeight = FontWeight.Bold
                        )
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = PadPopupColors.Cyan,
                            trackColor = PadPopupColors.Line
                        )
                    }
                }

                is PadApkDownloadState.VerifiedReadyToInstall -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(innerRadius))
                            .background(PadPopupColors.Selected)
                            .border(1.dp, PadPopupColors.Accent, RoundedCornerShape(innerRadius))
                            .padding(innerPad)
                    ) {
                        Text(
                            text = PadStrings.updateVerifiedReadyStatus(lang),
                            color = PadPopupColors.Accent,
                            fontSize = rSp(12.5f),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                PadApkDownloadState.DownloadError -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(innerRadius))
                            .background(PadPopupColors.Surface2)
                            .border(1.dp, PadPopupColors.Danger, RoundedCornerShape(innerRadius))
                            .padding(innerPad)
                    ) {
                        Text(
                            text = PadStrings.updateDownloadErrorStatus(lang),
                            color = PadPopupColors.Danger,
                            fontSize = rSp(12.5f),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                PadApkDownloadState.Idle -> Unit
            }

            // Hàng nút chính: đồng bộ PadPopupButton (chính xanh / phụ xám)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(rDp(8f))
            ) {
                when (downloadState) {
                    is PadApkDownloadState.VerifiedReadyToInstall -> {
                        PadPopupButton(
                            text = PadStrings.updateInstallNowBtn(lang),
                            onClick = { onInstallApk(downloadState.apkFile) },
                            variant = PadPopupButtonVariant.PRIMARY,
                            testTag = "pad_update_install_btn",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    is PadApkDownloadState.Downloading -> {
                        PadPopupButton(
                            text = PadStrings.updateSkipMirrorBtn(lang),
                            onClick = onSkipMirror,
                            variant = PadPopupButtonVariant.SECONDARY,
                            testTag = "pad_update_skip_mirror_btn",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    PadApkDownloadState.Verifying -> Unit

                    PadApkDownloadState.Idle,
                    PadApkDownloadState.DownloadError -> {
                        PadPopupButton(
                            text = PadStrings.updateDownloadBtn(lang),
                            onClick = onStartDownload,
                            variant = PadPopupButtonVariant.PRIMARY,
                            testTag = "pad_update_download_btn",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                PadPopupButton(
                    text = PadStrings.updateOpenGithubBtn(lang),
                    onClick = { onOpenGitHub(updateInfo.releaseUrl) },
                    variant = PadPopupButtonVariant.SECONDARY,
                    testTag = "pad_update_github_btn",
                    modifier = Modifier.weight(1f)
                )
            }

            PadPopupButton(
                text = PadStrings.updateLaterBtn(lang),
                onClick = onDismiss,
                variant = PadPopupButtonVariant.SECONDARY,
                testTag = "pad_update_later_btn",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * Hộp thoại Điều khoản sử dụng & Quyền riêng tư cho Ravno Pad (đồng bộ PadAdaptivePopupFrame + PadPopupButton, đủ 12 ngôn ngữ).
 */
@Composable
internal fun PadTermsDialog(
    lang: PadLanguage,
    @Suppress("UNUSED_PARAMETER") m: PadResponsiveMetrics,
    requireAgreement: Boolean,
    onOpenFullWeb: () -> Unit,
    onAcceptOrClose: () -> Unit,
    onDeclineExit: () -> Unit
) {
    PadAdaptivePopupFrame(
        onDismissRequest = { if (!requireAgreement) onAcceptOrClose() },
        dismissOnBackPress = !requireAgreement,
        dismissOnClickOutside = !requireAgreement,
        maxCardWidthDp = 500f,
        dialogTestTag = "pad_terms_dialog"
    ) {
        val innerRadius = rDp(12f)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(rDp(10f))
        ) {
            PadPopupTitle(text = PadStrings.termsDialogTitle(lang))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = winH * 0.44f)
                    .clip(RoundedCornerShape(innerRadius))
                    .background(PadPopupColors.Surface2)
                    .border(1.dp, PadPopupColors.Line, RoundedCornerShape(innerRadius))
                    .padding(rDp(12f))
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = PadStrings.termsDialogBody(lang),
                    color = PadPopupColors.Text,
                    fontSize = rSp(13f),
                    lineHeight = rSp(19f)
                )
            }

            PadPopupButton(
                text = PadStrings.termsViewFullWebBtn(lang),
                onClick = onOpenFullWeb,
                variant = PadPopupButtonVariant.SECONDARY,
                testTag = "pad_terms_open_web_btn",
                modifier = Modifier.fillMaxWidth()
            )

            if (requireAgreement) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(rDp(8f))
                ) {
                    PadPopupButton(
                        text = PadStrings.termsDeclineBtn(lang),
                        onClick = onDeclineExit,
                        variant = PadPopupButtonVariant.DANGER,
                        testTag = "pad_terms_decline_btn",
                        modifier = Modifier.weight(1f)
                    )
                    PadPopupButton(
                        text = PadStrings.termsAgreeBtn(lang),
                        onClick = onAcceptOrClose,
                        variant = PadPopupButtonVariant.PRIMARY,
                        testTag = "pad_terms_agree_btn",
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                PadPopupButton(
                    text = PadStrings.closeBtn(lang),
                    onClick = onAcceptOrClose,
                    variant = PadPopupButtonVariant.PRIMARY,
                    testTag = "pad_terms_close_btn",
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
