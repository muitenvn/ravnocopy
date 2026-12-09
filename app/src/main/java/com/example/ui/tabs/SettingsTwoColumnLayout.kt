package com.example.ui.tabs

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppConfig
import com.example.data.SettingsRepository
import com.example.ui.components.RavnoSelectableDefaults
import com.example.ui.components.RavnoSelectableOptionCard
import com.example.ui.components.gamepadActionButton
import com.example.ui.components.gamepadClickable
import com.example.ui.theme.RavnoColors
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.vpn.VpnConnectionState

internal enum class SettingsTwoColCategory(
    val titleVi: String,
    val titleEn: String
) {
    COMMON("Thường dùng", "Common"),
    DISPLAY_NETWORK("Hình ảnh và mạng", "Display & Network"),
    GAMEPAD("Tay cầm", "Controller"),
    AUDIO("Âm thanh", "Audio"),
    LANGUAGE("Ngôn ngữ", "Language"),
    ADVANCED("Nâng cao", "Advanced")
}

/**
 * Bố cục Cài đặt hai cột dành cho màn ngang / máy tính bảng (U2b),
 * kích hoạt cùng điều kiện [useSideNavigationRail].
 * Cột trái: 6 danh mục dùng [RavnoSelectableOptionCard].
 * Cột phải: nội dung tương ứng tái sử dụng các phần Cài đặt hiện có.
 */
@Composable
internal fun SettingsTwoColumnLayout(
    config: AppConfig,
    vpnState: VpnConnectionState,
    isEn: Boolean,
    onOpenAppLog: () -> Unit,
    onOpenWebPortal: () -> Unit,
    onOpenFullTerms: () -> Unit,
    onClearCookies: () -> Unit,
    onRequestResetGamepadConfirm: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedCategory by rememberSaveable { mutableStateOf(SettingsTwoColCategory.COMMON) }
    val detailListState = rememberLazyListState()

    LaunchedEffect(selectedCategory) {
        detailListState.scrollToItem(0)
    }

    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("settings_two_column_layout"),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(
            modifier = Modifier
                .width(188.dp)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .testTag("settings_category_column"),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SettingsTwoColCategory.entries.forEach { category ->
                val isSelected = selectedCategory == category
                val label = config.tr(category.titleVi, category.titleEn)
                RavnoSelectableOptionCard(
                    selected = isSelected,
                    onClick = { selectedCategory = category },
                    cornerRadius = 12.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    contentDescriptionOverride = label,
                    testTagName = "settings_category_${category.name.lowercase()}",
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = label,
                            color = RavnoSelectableDefaults.contentColor(isSelected, RavnoColors.Muted),
                            fontFamily = SpaceGroteskFontFamily,
                            fontSize = 13.5.sp,
                            lineHeight = 18.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }

        LazyColumn(
            state = detailListState,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .testTag("settings_detail_column"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (selectedCategory) {
                SettingsTwoColCategory.COMMON -> {
                    item(key = "common_graphics") {
                        SettingsGraphicsFpsSection(
                            config = config,
                            isEn = isEn,
                            expandGraphics = true,
                            onToggleExpand = {}
                        )
                    }
                    item(key = "common_info_card") {
                        SettingsInfoListCard(
                            config = config,
                            isEn = isEn,
                            onOpenAppLog = onOpenAppLog,
                            onOpenWebPortal = onOpenWebPortal,
                            onOpenFullTerms = onOpenFullTerms,
                            onClearCookies = onClearCookies
                        )
                    }
                    item(key = "common_update_terms") {
                        SettingsUpdateAndTermsGroup(
                            config = config,
                            isEn = isEn,
                            expanded = true,
                            onToggle = {}
                        )
                    }
                }

                SettingsTwoColCategory.DISPLAY_NETWORK -> {
                    item(key = "dn_graphics") {
                        SettingsGraphicsFpsSection(
                            config = config,
                            isEn = isEn,
                            expandGraphics = true,
                            onToggleExpand = {}
                        )
                    }
                    item(key = "dn_network") {
                        SettingsNetworkVpnSection(
                            config = config,
                            vpnState = vpnState,
                            isEn = isEn,
                            expandNetwork = true,
                            onToggleExpand = {}
                        )
                    }
                    item(key = "dn_recording") {
                        SettingsScreenRecordingSection(
                            config = config,
                            isEn = isEn,
                            expandRecording = true,
                            onToggleExpand = {}
                        )
                    }
                }

                SettingsTwoColCategory.GAMEPAD -> {
                    item(key = "gamepad_touch") {
                        SettingsGamepadTouchSection(
                            config = config,
                            isEn = isEn,
                            expandControls = true,
                            onToggleExpand = {},
                            onRequestResetGamepadConfirm = onRequestResetGamepadConfirm
                        )
                    }
                }

                SettingsTwoColCategory.AUDIO -> {
                    item(key = "audio_transition") {
                        SettingsCard(title = config.tr("Âm thanh", "Audio")) {
                            SettingToggleRow(
                                title = stringResource(R.string.settings_transition_sound_title),
                                subtitle = stringResource(R.string.settings_transition_sound_desc),
                                checked = config.transitionSoundEnabled,
                                onCheckedChange = { SettingsRepository.updateTransitionSoundEnabled(it) },
                                switchTestTag = "settings_switch_transition_sound"
                            )
                            Text(
                                text = config.tr(
                                    "Âm lượng trong game sử dụng mức âm lượng phương tiện của thiết bị và trình đơn âm thanh của Xbox Cloud.",
                                    "In-game audio follows your device media volume and Xbox Cloud audio controls."
                                ),
                                color = RavnoColors.Muted,
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }

                SettingsTwoColCategory.LANGUAGE -> {
                    item(key = "language_basic") {
                        SettingsLanguageBasicSection(
                            config = config,
                            isEn = isEn,
                            expandLanguage = true,
                            onToggleExpand = {}
                        )
                    }
                }

                SettingsTwoColCategory.ADVANCED -> {
                    item(key = "advanced_all") {
                        SettingsAdvancedSection(
                            config = config,
                            vpnState = vpnState,
                            isEn = isEn,
                            expandAdvanced = true,
                            onToggleExpand = {},
                            onOpenAppLog = onOpenAppLog
                        )
                    }
                }
            }

            item(key = "detail_bottom_spacer") {
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}

/**
 * Thẻ danh sách Thông tin (5 mục: Nhật ký, Kiểm tra cập nhật, QR & Chia sẻ, Điều khoản, Xóa phiên Xbox).
 * Dùng chung giữa màn dọc và bố cục hai cột màn ngang.
 */
@Composable
internal fun SettingsInfoListCard(
    config: AppConfig,
    isEn: Boolean,
    onOpenAppLog: () -> Unit,
    onOpenWebPortal: () -> Unit,
    onOpenFullTerms: () -> Unit,
    onClearCookies: () -> Unit
) {
    val context = LocalContext.current
    val updateState by com.example.data.UpdateChecker.state.collectAsState()
    val currentVersionName = remember { com.example.data.UpdateChecker.getCurrentVersionName(context) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, RavnoColors.Line, RoundedCornerShape(16.dp)),
        shape = RoundedCornerShape(16.dp),
        color = RavnoColors.Surface
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Mục 1: Nhật ký hệ thống
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .gamepadClickable(cornerRadius = 12.dp) {
                        com.example.data.AppLogger.info("UI", "Open AppLog dialog")
                        onOpenAppLog()
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .semantics {
                        contentDescription = if (isEn) "View System Activity Log" else "Xem nhật ký hệ thống"
                    }
                    .testTag("open_app_log_settings_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = config.tr("Nhật ký hệ thống", "System Activity Log"),
                        color = RavnoColors.Text,
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = config.tr("Theo dõi ứng dụng và trạm đo", "Track app events and server probes"),
                        color = RavnoColors.Muted,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
                Text(
                    text = "›",
                    color = RavnoColors.Muted,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            HorizontalDivider(color = RavnoColors.Line, thickness = 1.dp)

            // Mục 2: Kiểm tra bản cập nhật
            com.example.ui.components.UnifiedUpdateStatusRow(
                updateState = updateState,
                currentVersionName = currentVersionName,
                title = stringResource(R.string.update_section_title),
                onActionClick = {
                    if (updateState is com.example.data.UpdateCheckState.UpdateAvailable) {
                        com.example.data.UpdateChecker.openUpdateDialog()
                    } else {
                        com.example.data.UpdateChecker.checkNowManual(context)
                    }
                },
                statusTextTestTag = "update_check_status_text",
                rowTestTag = "check_update_now_btn",
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
            )

            HorizontalDivider(color = RavnoColors.Line, thickness = 1.dp)

            // Mục 3: Mã QR và chia sẻ
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .gamepadClickable(cornerRadius = 12.dp) { onOpenWebPortal() }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .semantics {
                        contentDescription = if (isEn) "Open Share and QR code dialog" else "Mở hộp thoại Mã QR và Chia sẻ"
                    }
                    .testTag("open_web_portal_settings_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = config.tr("Mã QR và chia sẻ", "QR Code & Share"),
                        color = RavnoColors.Text,
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = config.tr("Quét mã hoặc gửi liên kết tải cho bạn bè", "Scan QR code or send download link to friends"),
                        color = RavnoColors.Muted,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
                Text(
                    text = "›",
                    color = RavnoColors.Muted,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            HorizontalDivider(color = RavnoColors.Line, thickness = 1.dp)

            // Mục 4: Điều khoản và quyền riêng tư
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .gamepadClickable(cornerRadius = 12.dp) { onOpenFullTerms() }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .semantics {
                        contentDescription = if (isEn) "View Terms and Privacy Policy" else "Xem điều khoản và quyền riêng tư"
                    }
                    .testTag("settings_view_full_terms_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = config.tr("Điều khoản và quyền riêng tư", "Terms & Privacy Policy"),
                        color = RavnoColors.Text,
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = config.tr("Đọc đầy đủ 15 mục trong ứng dụng hoặc trên web", "Read all 15 sections in-app or on the web"),
                        color = RavnoColors.Muted,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
                Text(
                    text = "›",
                    color = RavnoColors.Muted,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            HorizontalDivider(color = RavnoColors.Line, thickness = 1.dp)

            // Mục 5: Xóa phiên và đăng nhập lại Xbox
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .gamepadClickable(cornerRadius = 12.dp) { onClearCookies() }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .semantics {
                        contentDescription = if (isEn) "Sign Out and Clear Login Session" else "Xóa phiên và đăng nhập lại Xbox"
                    }
                    .testTag("clear_xbox_cookies_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = config.tr("Xóa phiên và đăng nhập lại Xbox", "Sign Out & Clear Xbox Session"),
                        color = RavnoColors.Danger,
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = config.tr("Làm mới toàn bộ dữ liệu đăng nhập WebView", "Clear all saved WebView cookies and login data"),
                        color = RavnoColors.Muted,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
                Text(
                    text = "›",
                    color = RavnoColors.Muted,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/**
 * Nhóm tùy chọn tự kiểm tra bản mới & mở lại hộp thoại đồng ý Điều khoản.
 */
@Composable
internal fun SettingsUpdateAndTermsGroup(
    config: AppConfig,
    isEn: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    CollapsibleSettingsGroup(
        title = if (isEn) "Update & Terms Options" else "Tùy chọn Cập nhật & Đồng ý Điều khoản",
        subtitle = if (isEn) {
            "Auto-check toggle & re-open terms consent dialog"
        } else {
            "Bật/tắt tự kiểm tra bản mới và mở lại hộp đồng ý điều khoản"
        },
        icon = Icons.Default.Shield,
        expanded = expanded,
        onToggle = onToggle,
        testTag = "settings_group_terms_privacy"
    ) {
        SettingToggleRow(
            title = if (isEn) "Check for updates on launch" else "Kiểm tra bản mới khi mở app",
            subtitle = if (isEn) {
                "Automatically checks GitHub every time you open the app"
            } else {
                "Tự kiểm tra ngầm mỗi lần mở ứng dụng"
            },
            checked = config.autoCheckUpdatesOnLaunch,
            onCheckedChange = { SettingsRepository.updateAutoCheckUpdatesOnLaunch(it) },
            activeColor = RavnoColors.Accent,
            switchTestTag = "auto_check_updates_switch"
        )

        Button(
            onClick = { SettingsRepository.updateUserAcceptedTerms(false) },
            modifier = Modifier
                .fillMaxWidth()
                .gamepadActionButton(cornerRadius = 10.dp) {
                    SettingsRepository.updateUserAcceptedTerms(false)
                }
                .semantics {
                    contentDescription = if (isEn) {
                        "Review or revoke Terms of Use agreement"
                    } else {
                        "Mở lại hộp thoại đồng ý Điều khoản sử dụng"
                    }
                }
                .testTag("settings_reopen_terms_consent_btn"),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = RavnoColors.Surface2,
                contentColor = RavnoColors.Text
            )
        ) {
            Text(
                text = config.tr("Mở lại hộp thoại Đồng ý Điều khoản", "Re-open Terms Consent Dialog"),
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
        }
    }
}
