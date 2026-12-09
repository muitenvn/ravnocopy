package com.example.ui.tabs

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.cloudplay.GamepadStatus
import com.example.data.SessionHistoryRepository
import com.example.data.SettingsRepository
import com.example.ui.components.RavnoSelectableChip
import com.example.ui.components.gamepadActionButton
import com.example.ui.components.gamepadClickable
import com.example.ui.theme.DirectCyan
import com.example.ui.theme.EpicBlue
import com.example.ui.theme.GoldStar
import com.example.ui.theme.JapanRed
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.RavnoColors
import com.example.ui.theme.SpaceGroteskFontFamily
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.XboxCardBorder
import com.example.ui.theme.XboxGreen
import com.example.ui.theme.XboxNeonGreen
import com.example.ui.theme.XboxSurface
import com.example.ui.theme.XboxSurfaceElevated
import com.example.ui.theme.XboxSurfaceVariant
import com.example.vpn.NetworkMode
import com.example.vpn.VpnConnectionState

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity

private val HERO_CARD_SHAPE = RoundedCornerShape(16.dp)
private val HERO_BTN_SHAPE = RoundedCornerShape(12.dp)
private val HERO_BADGE_SHAPE = RoundedCornerShape(999.dp)
private val COCKPIT_CARD_SHAPE = RoundedCornerShape(12.dp)
private val COCKPIT_PILL_SHAPE = RoundedCornerShape(8.dp)
private val COCKPIT_BTN_SHAPE = RoundedCornerShape(8.dp)

@Composable
internal fun HeroConsolePlayDeck(
    vpnState: VpnConnectionState,
    @Suppress("UNUSED_PARAMETER") gamepadStatus: GamepadStatus,
    onOpenXboxCloud: () -> Unit,
    onConnectVpn: () -> Unit = {},
    onDisconnectVpn: () -> Unit = {},
    onNavigateToSettings: () -> Unit,
    onOpenGuide: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val config by SettingsRepository.config.collectAsState()

    val heroBannerRequest = remember(context) {
        coil.request.ImageRequest.Builder(context)
            .data(R.drawable.gamepass_hub_banner_1791394609676)
            .size(640, 360)
            .allowRgb565(true)
            .crossfade(false)
            .build()
    }

    val isVpnConnected = vpnState.mode != NetworkMode.DISCONNECTED
    val xboxUiBarLabel = stringResource(R.string.home_xbox_ui_label)
    val currentXboxUiLabel = if (config.xboxWebUiMode == com.example.data.XboxWebUiMode.CLASSIC) {
        stringResource(R.string.home_xbox_ui_classic)
    } else {
        stringResource(R.string.home_xbox_ui_new)
    }
    val modeShortName = stringResource(R.string.vpn_mode_bypass)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .clip(HERO_CARD_SHAPE)
                .background(RavnoColors.Surface, HERO_CARD_SHAPE)
                .border(1.dp, RavnoColors.Line, HERO_CARD_SHAPE)
                .testTag("hero_console_play_deck")
        ) {
            val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val effectiveWidthDp = maxWidth.value / fontScale
            val isNarrow = maxWidth < 340.dp || effectiveWidthDp < 300f

            coil.compose.AsyncImage(
                model = heroBannerRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.20f,
                modifier = Modifier
                    .fillMaxWidth()
                    .matchParentSize()
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = config.tr("Chơi Xbox Cloud", "Play Xbox Cloud"),
                            color = RavnoColors.Text,
                            fontFamily = SpaceGroteskFontFamily,
                            fontSize = if (isNarrow) 20.sp else 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = config.tr(
                                "Hàng trăm game console, mở chơi ngay trên thiết bị.",
                                "Hundreds of console games, ready to play instantly."
                            ),
                            color = RavnoColors.Muted,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(RavnoColors.Surface2, CircleShape)
                            .border(1.dp, RavnoColors.Line, CircleShape)
                            .gamepadClickable(cornerRadius = 18.dp) { onOpenGuide() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                            contentDescription = stringResource(R.string.guide_button),
                            tint = RavnoColors.Muted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // U3: Chỉ một nút chính lớn "Chơi ngay"
                Button(
                    onClick = onOpenXboxCloud,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 50.dp)
                        .gamepadActionButton(cornerRadius = 12.dp, onClick = onOpenXboxCloud)
                        .testTag("hero_launch_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RavnoColors.Accent,
                        contentColor = RavnoColors.OnAccent
                    ),
                    shape = HERO_BTN_SHAPE,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = RavnoColors.OnAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = config.tr("Chơi ngay", "Play Now"),
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = RavnoColors.OnAccent,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // U3: Lối tắt gọn cho Giao diện cũ/mới (chuyển vào Cài đặt -> Nâng cao) + công tắc nhanh Bypass
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("home_web_ui_mode_bar"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RavnoSelectableChip(
                label = "$xboxUiBarLabel: $currentXboxUiLabel",
                selected = true,
                onClick = onNavigateToSettings,
                minHeight = 36.dp,
                fontSize = 12.sp,
                contentDescriptionOverride = "$xboxUiBarLabel: $currentXboxUiLabel",
                testTagName = "home_xbox_ui_shortcut_chip",
                modifier = Modifier.weight(1f, fill = false)
            )
            RavnoSelectableChip(
                label = if (isVpnConnected) {
                    "${config.tr("Tắt", "Off")} $modeShortName"
                } else {
                    modeShortName
                },
                selected = isVpnConnected,
                onClick = {
                    if (isVpnConnected) onDisconnectVpn() else onConnectVpn()
                },
                minHeight = 36.dp,
                fontSize = 12.sp,
                testTagName = "quick_vpn_toggle_button"
            )
        }
    }
}

@Composable
private fun HeroStatusPillText(
    vpnState: VpnConnectionState,
    readyLabel: String,
    directLabel: String,
    bypassLabel: String
) {
    val recentSessions by SessionHistoryRepository.sessions.collectAsState()
    val streamRttMs by remember {
        com.example.cloudplay.NetworkOptimizer.telemetry.map { it.rttMs }.distinctUntilChanged()
    }.collectAsState(initial = com.example.cloudplay.NetworkOptimizer.telemetry.value.rttMs)

    val lastSessionPing = remember(vpnState.currentServer, recentSessions) {
        com.example.vpn.VpnManager.getLastSessionPingForServer(
            server = vpnState.currentServer,
            sessions = recentSessions
        ).takeIf { it > 0 }
    }
    val pingMs = streamRttMs.takeIf { it > 0 }
        ?: vpnState.directLatencyMs?.takeIf { it > 0 }
        ?: lastSessionPing
    val pingSuffix = if (pingMs != null && pingMs > 0) " · $pingMs ms" else ""
    val statusText = when (vpnState.mode) {
        NetworkMode.DIRECT_NETWORK -> "$directLabel$pingSuffix"
        NetworkMode.VPN_JAPAN -> "$bypassLabel · ${vpnState.currentServer.name}$pingSuffix"
        NetworkMode.DISCONNECTED -> "$readyLabel · ${vpnState.currentServer.name}$pingSuffix"
    }

    Text(
        text = statusText,
        color = TextPrimary,
        fontFamily = SpaceGroteskFontFamily,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
internal fun QuickNetworkCockpitCard(
    vpnState: VpnConnectionState,
    onConnectVpn: () -> Unit,
    onDisconnectVpn: () -> Unit,
    onNavigateToServers: () -> Unit = {}
) {
    val config by SettingsRepository.config.collectAsState()
    val isConnected = vpnState.mode != NetworkMode.DISCONNECTED
    val optimizerStatus by com.example.cloudplay.NetworkOptimizer.status.collectAsState()
    val streamTelemetry by com.example.cloudplay.NetworkOptimizer.telemetry.collectAsState()
    val recentSessions by SessionHistoryRepository.sessions.collectAsState()
    val isStreaming = optimizerStatus.isLowLatencyStreamActive &&
        vpnState.activeStreamServerId == vpnState.currentServer.id &&
        streamTelemetry.rttMs > 0
    val lastSessionPing: Int? = com.example.vpn.VpnManager.getLastSessionPingForServer(
        server = vpnState.currentServer,
        sessions = recentSessions
    ).takeIf { it > 0 }

    val directPing: Int? = if (isStreaming) {
        streamTelemetry.rttMs.takeIf { it > 0 }
    } else {
        vpnState.directLatencyMs?.takeIf { it > 0 } ?: lastSessionPing
    }
    val hasPing = directPing != null && directPing > 0
    val activeBars = when {
        !hasPing -> 0
        directPing < 65 -> 4
        directPing < 120 -> 3
        directPing < 200 -> 2
        else -> 1
    }
    val signalTint = when {
        !hasPing -> TextSecondary
        activeBars >= 3 -> XboxNeonGreen
        activeBars == 2 -> WarningAmber
        else -> JapanRed
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(COCKPIT_CARD_SHAPE)
            .background(XboxSurface, COCKPIT_CARD_SHAPE)
            .border(1.dp, XboxCardBorder, COCKPIT_CARD_SHAPE)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(COCKPIT_BTN_SHAPE)
                .gamepadClickable(cornerRadius = 8.dp) { onNavigateToServers() }
                .padding(vertical = 2.dp, horizontal = 2.dp)
                .testTag("network_cockpit_card"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Flag
            Text(
                text = vpnState.currentServer.flag,
                color = TextPrimary,
                fontSize = 20.sp
            )

            // Server Name + Change Server Subtitle
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = vpnState.currentServer.name,
                    color = TextPrimary,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = config.tr("Đổi máy chủ", "Change server"),
                    color = TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Signal Bars + Ping
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .width(15.dp)
                        .height(13.dp)
                ) {
                    val barW = 2.6.dp.toPx()
                    val gap = 1.5.dp.toPx()
                    val cr = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                    for (bar in 1..4) {
                        val barH = (3.5f + bar * 2.2f).dp.toPx()
                        val x = (bar - 1) * (barW + gap)
                        val y = size.height - barH
                        drawRoundRect(
                            color = if (bar <= activeBars) signalTint else Color(0xFF284237),
                            topLeft = Offset(x, y),
                            size = Size(barW, barH),
                            cornerRadius = cr
                        )
                    }
                }
                if (hasPing) {
                    Text(
                        text = "$directPing ms",
                        color = signalTint,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        // Compact VPN Toggle Button
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = 38.dp)
                .clip(COCKPIT_BTN_SHAPE)
                .background(
                    if (isConnected) Color(0xFF0F2C1D) else XboxSurfaceVariant,
                    COCKPIT_BTN_SHAPE
                )
                .border(
                    width = 1.dp,
                    color = if (isConnected) XboxNeonGreen else XboxCardBorder,
                    shape = COCKPIT_BTN_SHAPE
                )
                .gamepadClickable(cornerRadius = 8.dp) {
                    if (isConnected) onDisconnectVpn() else onConnectVpn()
                }
                .padding(horizontal = 12.dp, vertical = 7.dp)
                .testTag("quick_vpn_toggle_button"),
            contentAlignment = Alignment.Center
        ) {
            val modeShortName = androidx.compose.ui.res.stringResource(com.example.R.string.vpn_mode_bypass)
            Text(
                text = if (isConnected) "${config.tr("Tắt", "Off")} $modeShortName" else modeShortName,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (isConnected) XboxNeonGreen else TextPrimary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
internal fun SignalBarsIndicator(
    activeBars: Int,
    activeColor: Color = XboxNeonGreen
) {
    Canvas(
        modifier = Modifier
            .width(15.dp)
            .height(13.dp)
    ) {
        val barW = 2.6.dp.toPx()
        val gap = 1.5.dp.toPx()
        val cr = CornerRadius(1.dp.toPx(), 1.dp.toPx())
        for (bar in 1..4) {
            val barH = (3.5f + bar * 2.2f).dp.toPx()
            val x = (bar - 1) * (barW + gap)
            val y = size.height - barH
            drawRoundRect(
                color = if (bar <= activeBars) activeColor else Color(0xFF284237),
                topLeft = Offset(x, y),
                size = Size(barW, barH),
                cornerRadius = cr
            )
        }
    }
}

