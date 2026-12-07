package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.AppConfig
import com.example.data.SettingsRepository
import com.example.ui.components.RavnoSelectableNavRailItem
import com.example.ui.components.gamepadClickable
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.RavnoColors
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.vpn.NetworkMode
import com.example.vpn.VpnConnectionState

private val RAIL_LOGO_SHAPE = RoundedCornerShape(12.dp)
private val LANDSCAPE_CHIP_SHAPE = RoundedCornerShape(999.dp)
private val LANDSCAPE_MORE_BTN_SHAPE = RoundedCornerShape(10.dp)

/**
 * Thanh điều hướng dọc bên trái cho màn hình ngang & máy tính bảng (U2a):
 * Logo ở đầu + 4 mục (Trang chủ, Thư viện, Máy chủ, Cài đặt) dùng [RavnoSelectableNavRailItem].
 */
@Composable
internal fun RavnoNavigationRail(
    currentTab: DashboardTab,
    gamesCount: Int,
    isVpnActive: Boolean,
    logoRequest: ImageRequest,
    activeTabFocusRequester: FocusRequester?,
    onSelectTab: (DashboardTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val config by SettingsRepository.config.collectAsState()
    val navItems = remember(config.appLanguage) {
        listOf(
            Triple(DashboardTab.HOME, Icons.Default.Home, config.tr("Trang chủ", "Home")),
            Triple(DashboardTab.LIBRARY, Icons.Default.SportsEsports, config.tr("Thư viện", "Library")),
            Triple(DashboardTab.SERVERS, Icons.Default.Speed, config.tr("Máy chủ", "Servers")),
            Triple(DashboardTab.SETTINGS, Icons.Default.Tune, config.tr("Cài đặt", "Settings"))
        )
    }

    Row(
        modifier = modifier
            .fillMaxHeight()
            .background(RavnoColors.Surface)
            .testTag("side_navigation_rail")
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Vertical + WindowInsetsSides.Start
                    )
                )
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RAIL_LOGO_SHAPE)
                    .background(RavnoColors.Surface2)
                    .border(1.dp, RavnoColors.Line, RAIL_LOGO_SHAPE),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = logoRequest,
                    contentDescription = "Ravno Logo",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            navItems.forEach { (tab, icon, label) ->
                val isSelected = currentTab == tab
                RavnoSelectableNavRailItem(
                    label = label,
                    icon = icon,
                    selected = isSelected,
                    onClick = { onSelectTab(tab) },
                    modifier = Modifier.width(72.dp),
                    testTagName = "nav_tab_${tab.name.lowercase()}",
                    focusRequester = if (isSelected) activeTabFocusRequester else null,
                    badge = {
                        if (tab == DashboardTab.LIBRARY && gamesCount > 0) {
                            Text(
                                text = if (gamesCount > 99) "99+" else "$gamesCount",
                                color = RavnoColors.Accent,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 9.5.sp,
                                lineHeight = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .background(RavnoColors.Selected, CircleShape)
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        } else if (tab == DashboardTab.SERVERS && isVpnActive) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(end = 6.dp, top = 1.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(RavnoColors.Accent)
                            )
                        }
                    }
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(1.dp)
                .background(RavnoColors.Line)
        )
    }
}

/**
 * Thanh trên gọn cho màn hình ngang & máy tính bảng (U2a):
 * Chỉ giữ 3 thành phần: tên trang, trạng thái mạng, nút "Thêm" (⋯).
 */
@Composable
internal fun LandscapeDashboardTopBar(
    pageTitle: String,
    vpnState: VpnConnectionState,
    config: AppConfig,
    onOpenMoreMenu: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDirect = vpnState.mode == NetworkMode.DIRECT_NETWORK
    val statusTone = if (isDirect) RavnoColors.Info else RavnoColors.Accent
    val statusBg = if (isDirect) RavnoColors.InfoSurface else RavnoColors.Selected
    val statusBorder = if (isDirect) RavnoColors.InfoBorder else RavnoColors.OkBorder
    val statusText = when (vpnState.mode) {
        NetworkMode.DIRECT_NETWORK -> config.tr("Mạng trực tiếp", "Direct Network")
        NetworkMode.VPN_JAPAN -> "${vpnState.currentServer.flag} ${vpnState.currentServer.name}"
        NetworkMode.DISCONNECTED -> config.tr("Sẵn sàng", "Ready")
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(RavnoColors.Surface)
            .testTag("landscape_top_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Top + WindowInsetsSides.End
                    )
                )
                .defaultMinSize(minHeight = 52.dp)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = pageTitle,
                color = RavnoColors.Text,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .testTag("landscape_topbar_title")
            )

            Row(
                modifier = Modifier
                    .widthIn(max = 220.dp)
                    .clip(LANDSCAPE_CHIP_SHAPE)
                    .background(statusBg, LANDSCAPE_CHIP_SHAPE)
                    .border(1.dp, statusBorder, LANDSCAPE_CHIP_SHAPE)
                    .padding(horizontal = 11.dp, vertical = 6.dp)
                    .testTag("landscape_topbar_network_status"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(statusTone)
                )
                Text(
                    text = statusText,
                    color = statusTone,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 44.dp)
                    .clip(LANDSCAPE_MORE_BTN_SHAPE)
                    .background(RavnoColors.Surface2, LANDSCAPE_MORE_BTN_SHAPE)
                    .border(1.dp, RavnoColors.Line, LANDSCAPE_MORE_BTN_SHAPE)
                    .gamepadClickable(cornerRadius = 10.dp) { onOpenMoreMenu() }
                    .testTag("topbar_overflow_menu_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.MoreHoriz,
                    contentDescription = stringResource(R.string.menu_more_options),
                    tint = RavnoColors.Text,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(RavnoColors.Line)
        )
    }
}
