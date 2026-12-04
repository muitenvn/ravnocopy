package com.example.ui.tv

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppConfig
import com.example.ui.components.GamepadUiNavigation
import com.example.ui.components.NoticeCenter
import com.example.ui.components.gamepadClickable
import com.example.ui.tabs.ServerDetailDialog
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.vpn.EndpointPingMeasurement
import com.example.vpn.NetworkMode
import com.example.vpn.RegionUnlockStatus
import com.example.vpn.RegionalProbeTester
import com.example.vpn.RemoteServerCatalog
import com.example.vpn.ServerKind
import com.example.vpn.ServerLocation
import com.example.vpn.ServerPingStatus
import com.example.vpn.VpnManager

@Composable
internal fun TvServersScreen(
    config: AppConfig,
    currentServer: ServerLocation,
    onSelectServer: (ServerLocation) -> Unit,
    isTabActive: Boolean,
    scale: Float,
    defaultFocusRequester: FocusRequester? = null,
    onRememberFocus: (FocusRequester) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activeVpnStateFlow = remember(isTabActive) {
        if (isTabActive) VpnManager.state else VpnManager.dashboardState
    }
    val vpnState by activeVpnStateFlow.collectAsState(initial = VpnManager.state.value)
    val isEn = config.isEnglishUI()

    var selectedCategory by rememberSaveable { mutableStateOf("ALL") }
    var inspectedServerId by rememberSaveable { mutableStateOf(currentServer.id) }
    var detailServer by remember { mutableStateOf<ServerLocation?>(null) }

    val detailPrimaryFocusRequester = remember { FocusRequester() }
    val rowFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }

    val allServers = remember(vpnState.remoteBypassServers) {
        VpnManager.getBypassServers()
    }
    val hasCustomServers = remember(allServers) { allServers.any { it.isCustom } }

    val serverPings = vpnState.serverPings
    val serverMeasurements = vpnState.serverMeasurements
    val isTestingAll = vpnState.isTestingPings
    val isVpnActive = vpnState.mode != NetworkMode.DISCONNECTED

    LaunchedEffect(Unit) {
        VpnManager.syncRemoteCatalogIfNeeded(context = context, force = false)
        if (!VpnManager.wasStartupMaintenanceRecentlyTriggered()) {
            VpnManager.ensureInitialOrGeoUpdatedOptimalServer(context = context, force = false)
            if (serverPings.isEmpty() && !isTestingAll) {
                VpnManager.testAllServers(
                    autoPickBest = false,
                    context = context,
                    forceRefresh = false,
                    reason = "mở tab Máy chủ TV (chưa có dữ liệu ping)"
                )
            }
        } else if (serverPings.isEmpty() && !isTestingAll) {
            VpnManager.testAllServers(
                autoPickBest = false,
                context = context,
                forceRefresh = false,
                reason = "mở tab Máy chủ TV (bổ sung khi rỗng)"
            )
        }
    }

    fun triggerPingTest(autoPickBest: Boolean) {
        VpnManager.testAllServers(
            autoPickBest = autoPickBest,
            context = context,
            forceRefresh = true,
            reason = if (autoPickBest) "Tự chọn máy chủ tốt nhất trên TV" else "Đo lại ping trên TV",
            onPickedBest = { best, bestPing ->
                val distKm = RegionalProbeTester.getServerDistanceKm(
                    server = best,
                    geo = vpnState.detectedGeoIp,
                    allowTimezoneFallback = true
                )
                val distSuffix = if (distKm != null) " • ~${distKm}km" else ""
                val serverLabel = "${best.flag} ${best.name}"
                val msg = if (bestPing > 0) {
                    context.getString(
                        R.string.notice_selected_best_server,
                        serverLabel,
                        "${bestPing}ms$distSuffix"
                    )
                } else {
                    context.getString(
                        R.string.notice_selected_optimal_server,
                        "$serverLabel$distSuffix"
                    )
                }
                NoticeCenter.success(msg)
            }
        )
    }

    val filteredServers = remember(allServers, selectedCategory, serverPings, currentServer.id, vpnState.detectedGeoIp) {
        val base = allServers.filter { srv ->
            when (selectedCategory) {
                "ALL" -> true
                "CUSTOM" -> srv.isCustom
                else -> srv.countryCode.equals(selectedCategory, ignoreCase = true)
            }
        }
        base.sortedWith(
            compareBy<ServerLocation> { it.id != currentServer.id }
                .thenBy {
                    val p = serverPings[it.id] ?: -1
                    if (p in 1..9999) p else Int.MAX_VALUE
                }
                .thenBy {
                    RegionalProbeTester.getServerDistanceKm(
                        server = it,
                        geo = vpnState.detectedGeoIp,
                        allowTimezoneFallback = true
                    ) ?: Int.MAX_VALUE
                }
        )
    }

    val recommendedServerId = remember(allServers, serverPings, vpnState.unlockRecords, vpnState.detectedGeoIp) {
        allServers
            .filter { srv ->
                val unlock = VpnManager.getServerUnlockStatus(srv, vpnState.unlockRecords)
                unlock != RegionUnlockStatus.FAILED && unlock != RegionUnlockStatus.WRONG_REGION
            }
            .minWithOrNull(
                compareBy<ServerLocation> {
                    val p = serverPings[it.id] ?: -1
                    if (p in 1..9999) p else Int.MAX_VALUE
                }.thenBy {
                    RegionalProbeTester.getServerDistanceKm(
                        server = it,
                        geo = vpnState.detectedGeoIp,
                        allowTimezoneFallback = true
                    ) ?: Int.MAX_VALUE
                }
            )?.id
    }

    val inspectedServer = remember(inspectedServerId, filteredServers, currentServer) {
        filteredServers.firstOrNull { it.id == inspectedServerId }
            ?: filteredServers.firstOrNull { it.id == currentServer.id }
            ?: filteredServers.firstOrNull()
            ?: currentServer
    }

    val moveFocusBackToLeftList: () -> Unit = {
        val targetReq = rowFocusRequesters[inspectedServer.id] ?: defaultFocusRequester
        runCatching { targetReq?.requestFocus() }
    }

    // Dữ liệu độ mới & nguồn danh sách máy chủ (S1/S2)
    val tvCatalogAgeMinutes = remember(vpnState.remoteCatalogUpdatedAt, vpnState.lastRemoteCatalogSyncMs) {
        RemoteServerCatalog.getCatalogAgeMinutes(
            vpnState.remoteCatalogUpdatedAt,
            vpnState.lastRemoteCatalogSyncMs
        )
    }
    val tvIsOutdatedCatalog = remember(vpnState.remoteCatalogUpdatedAt, vpnState.lastRemoteCatalogSyncMs) {
        RemoteServerCatalog.isCatalogOutdatedWarning(
            vpnState.remoteCatalogUpdatedAt,
            vpnState.lastRemoteCatalogSyncMs
        )
    }
    val tvRelativeTimeText = when {
        tvCatalogAgeMinutes < 0L -> stringResource(R.string.server_catalog_default_list)
        tvCatalogAgeMinutes < 1L -> stringResource(R.string.server_catalog_age_just_now)
        tvCatalogAgeMinutes < 60L -> stringResource(R.string.server_catalog_age_minutes, tvCatalogAgeMinutes.toInt())
        tvCatalogAgeMinutes < 24L * 60L -> stringResource(R.string.server_catalog_age_hours, (tvCatalogAgeMinutes / 60L).toInt())
        else -> stringResource(R.string.server_catalog_age_days, (tvCatalogAgeMinutes / (24L * 60L)).toInt())
    }
    val tvCatalogSourceText = when (vpnState.remoteCatalogOrigin) {
        com.example.vpn.CatalogDataOrigin.GITHUB -> stringResource(R.string.server_catalog_source_github)
        com.example.vpn.CatalogDataOrigin.LOCAL_CACHE,
        com.example.vpn.CatalogDataOrigin.BUILT_IN -> stringResource(R.string.server_catalog_source_local)
    }
    val tvCatalogMetaLine = stringResource(
        R.string.server_catalog_updated_meta,
        tvRelativeTimeText,
        tvCatalogSourceText
    )

    val categories = buildList {
        add("ALL" to stringResource(R.string.tv_srv_all_count, allServers.size))
        add("JP" to "🇯🇵 ${stringResource(R.string.tv_srv_japan)}")
        add("KR" to "🇰🇷 ${stringResource(R.string.tv_srv_korea)}")
        add("US" to "🇺🇸 ${stringResource(R.string.tv_srv_usa)}")
        if (hasCustomServers) {
            add("CUSTOM" to stringResource(R.string.tv_srv_custom))
        }
    }
    val modeShortName = stringResource(R.string.vpn_mode_bypass)

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("tv_servers_screen"),
        verticalArrangement = Arrangement.spacedBy((12.dp * scale).coerceAtLeast(8.dp))
    ) {
        // 1. Hàng lọc quốc gia + Tự chọn tốt nhất + Bật/Tắt Bypass
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(categories, key = { "tv_srv_cat_${it.first}" }) { (code, label) ->
                    TvChip(
                        text = label,
                        selected = selectedCategory == code,
                        scale = scale,
                        onClick = { selectedCategory = code },
                        modifier = Modifier.testTag("tv_server_category_${code.lowercase()}")
                    )
                }
            }

            Spacer(modifier = Modifier.width((10.dp * scale).coerceAtLeast(6.dp)))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp))
            ) {
                TvChip(
                    text = stringResource(R.string.tv_srv_auto_best),
                    selected = false,
                    scale = scale * 0.94f,
                    onClick = { if (!isTestingAll) triggerPingTest(autoPickBest = true) },
                    modifier = Modifier.testTag("tv_servers_auto_best_btn")
                )

                TvButton(
                    text = if (isVpnActive) {
                        stringResource(R.string.tv_home_turn_off_bypass, modeShortName)
                    } else {
                        stringResource(R.string.tv_home_turn_on_bypass, modeShortName)
                    },
                    variant = if (isVpnActive) TvButtonVariant.DANGER else TvButtonVariant.PRIMARY,
                    scale = scale * 0.92f,
                    heightDp = (34.dp * scale).coerceAtLeast(28.dp),
                    onClick = {
                        if (isVpnActive) VpnManager.disconnect(context) else VpnManager.connect(context)
                    },
                    modifier = Modifier.testTag("tv_servers_vpn_toggle_btn")
                )
            }
        }

        // 2. Hai khung: Trái danh sách máy chủ — Phải chi tiết của dòng đang chọn
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy((16.dp * scale).coerceAtLeast(10.dp))
        ) {
            // KHUNG TRÁI: Danh sách máy chủ
            LazyColumn(
                modifier = Modifier
                    .weight(1.08f)
                    .fillMaxHeight()
                    .testTag("tv_servers_list"),
                verticalArrangement = Arrangement.spacedBy((9.dp * scale).coerceAtLeast(7.dp)),
                contentPadding = PaddingValues(bottom = (10.dp * scale).coerceAtLeast(6.dp))
            ) {
                itemsIndexed(
                    items = filteredServers,
                    key = { _, srv -> "tv_srv_row_${srv.id}" }
                ) { index, srv ->
                    val isActive = srv.id == currentServer.id
                    val isRecommended = srv.id == recommendedServerId
                    val isInspected = srv.id == inspectedServer.id
                    val measuredPing = serverPings[srv.id] ?: -1

                    val rowReq = remember(srv.id) { FocusRequester() }
                    val effectiveReq = if (index == 0 && defaultFocusRequester != null) {
                        defaultFocusRequester
                    } else {
                        rowReq
                    }
                    rowFocusRequesters[srv.id] = effectiveReq

                    TvServerListRow(
                        server = srv,
                        isActive = isActive,
                        isRecommended = isRecommended,
                        isInspected = isInspected,
                        measuredPingMs = measuredPing,
                        isTestingAll = isTestingAll,
                        scale = scale,
                        focusRequester = effectiveReq,
                        onFocused = {
                            inspectedServerId = srv.id
                            onRememberFocus(effectiveReq)
                        },
                        onMoveRightToDetail = {
                            inspectedServerId = srv.id
                            runCatching { detailPrimaryFocusRequester.requestFocus() }
                        },
                        onSelect = {
                            inspectedServerId = srv.id
                            onSelectServer(srv)
                        }
                    )
                }
            }

            // KHUNG PHẢI: Chi tiết dòng đang chọn + nút hành động + thời điểm cập nhật S1
            TvServerDetailPane(
                server = inspectedServer,
                isActive = inspectedServer.id == currentServer.id,
                isRecommended = inspectedServer.id == recommendedServerId,
                measuredPingMs = serverPings[inspectedServer.id] ?: -1,
                measurement = serverMeasurements[inspectedServer.id],
                distanceKm = remember(inspectedServer.id, vpnState.detectedGeoIp) {
                    RegionalProbeTester.getServerDistanceKm(
                        server = inspectedServer,
                        geo = vpnState.detectedGeoIp,
                        allowTimezoneFallback = true
                    )
                },
                unlockStatus = VpnManager.getServerUnlockStatus(inspectedServer, vpnState.unlockRecords),
                isEn = isEn,
                isTestingAll = isTestingAll,
                isSyncingCatalog = vpnState.isSyncingRemoteCatalog,
                displayMetaLine = tvCatalogMetaLine,
                isOutdatedCatalog = tvIsOutdatedCatalog,
                syncDiff = vpnState.lastCatalogSyncDiff,
                scale = scale,
                primaryActionFocusRequester = detailPrimaryFocusRequester,
                onMoveLeftToList = moveFocusBackToLeftList,
                onUseThisServer = { onSelectServer(inspectedServer) },
                onRetestPing = { if (!isTestingAll) triggerPingTest(autoPickBest = false) },
                onUpdateList = {
                    if (!vpnState.isSyncingRemoteCatalog) {
                        VpnManager.syncRemoteCatalogIfNeeded(
                            context = context,
                            force = true,
                            userInitiated = true
                        )
                    }
                },
                onShowFullDetails = { detailServer = inspectedServer },
                onDeleteCustom = if (inspectedServer.isCustom) {
                    { VpnManager.removeCustomServer(inspectedServer.id) }
                } else {
                    null
                },
                modifier = Modifier
                    .weight(0.92f)
                    .fillMaxHeight()
            )
        }
    }

    detailServer?.let { srv ->
        val pingMs = serverPings[srv.id] ?: -1
        val measurement = serverMeasurements[srv.id]
        val unlockStatus = VpnManager.getServerUnlockStatus(srv, vpnState.unlockRecords)
        ServerDetailDialog(
            server = srv,
            measurement = measurement,
            pingMs = pingMs,
            unlockStatus = unlockStatus,
            isEn = isEn,
            onDismiss = { detailServer = null }
        )
    }
}

@Composable
private fun TvServerListRow(
    server: ServerLocation,
    isActive: Boolean,
    isRecommended: Boolean,
    isInspected: Boolean,
    measuredPingMs: Int,
    isTestingAll: Boolean,
    scale: Float,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onMoveRightToDetail: () -> Unit,
    onSelect: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val showFocus = isFocused && (GamepadUiNavigation.isGamepadModeActive || GamepadUiNavigation.keepFocusVisibleInTvMode)
    val corner = (14.dp * scale).coerceAtLeast(10.dp)
    val shape = RoundedCornerShape(corner)

    val rowBg = when {
        showFocus -> TvSel
        isActive -> Color(0xFF11281E)
        isInspected -> TvSurface2
        else -> TvSurface
    }
    val borderColor = when {
        showFocus -> TvAccent
        isActive -> TvAccent.copy(alpha = 0.55f)
        isInspected -> TvLine
        else -> TvLine
    }

    val kindLabel = when {
        server.isCustom -> stringResource(R.string.tv_srv_custom)
        server.kind == ServerKind.BYPASS -> stringResource(R.string.vpn_mode_bypass)
        else -> "Proxy"
    }

    val pingText = when {
        measuredPingMs > 0 -> "$measuredPingMs ms"
        isTestingAll -> "..."
        else -> "--"
    }
    val pingColor = tvPingColor(measuredPingMs.takeIf { it > 0 })

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = (54.dp * scale).coerceAtLeast(44.dp))
            .clip(shape)
            .background(rowBg)
            .border(if (showFocus) TvFocusBorderWidth else 1.dp, borderColor, shape)
            .onFocusChanged { state ->
                isFocused = state.isFocused
                if (state.isFocused) onFocused()
            }
            .gamepadClickable(
                cornerRadius = corner,
                focusBorderColor = TvAccent,
                focusRequester = focusRequester,
                onStepHorizontalConsumed = { dir ->
                    if (dir > 0) {
                        onMoveRightToDetail()
                        true
                    } else {
                        false
                    }
                },
                onClick = onSelect
            )
            .padding(
                horizontal = (14.dp * scale).coerceAtLeast(10.dp),
                vertical = (9.dp * scale).coerceAtLeast(6.dp)
            )
            .testTag("tv_server_row_${server.id}"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((10.dp * scale).coerceAtLeast(7.dp))
        ) {
            // Mã nước + cờ
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape((8.dp * scale).coerceAtLeast(6.dp)))
                    .background(TvSurface2)
                    .border(1.dp, TvLine, RoundedCornerShape((8.dp * scale).coerceAtLeast(6.dp)))
                    .padding(
                        horizontal = (8.dp * scale).coerceAtLeast(6.dp),
                        vertical = (4.dp * scale).coerceAtLeast(3.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${server.flag} ${server.countryCode.uppercase()}",
                    color = TvInk,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = (12.5f * scale).coerceAtLeast(10.5f).sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy((2.dp * scale).coerceAtLeast(1.dp))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp))
                ) {
                    Text(
                        text = server.name,
                        color = if (showFocus) TvAccent else TvInk,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = (15f * scale).coerceAtLeast(12.5f).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isActive) {
                        TvPill(
                            text = stringResource(R.string.server_active),
                            scale = scale * 0.86f,
                            tone = TvPillTone.GREEN
                        )
                    } else if (isRecommended) {
                        TvPill(
                            text = stringResource(R.string.tv_srv_recommended),
                            scale = scale * 0.86f,
                            tone = TvPillTone.CYAN
                        )
                    }
                }
                Text(
                    text = "$kindLabel · ${server.protocol}",
                    color = TvMuted,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (12f * scale).coerceAtLeast(10.5f).sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.width((10.dp * scale).coerceAtLeast(6.dp)))

        Text(
            text = pingText,
            color = pingColor,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = (15.5f * scale).coerceAtLeast(12.5f).sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1
        )
    }
}

@Composable
private fun TvServerDetailPane(
    server: ServerLocation,
    isActive: Boolean,
    isRecommended: Boolean,
    measuredPingMs: Int,
    measurement: EndpointPingMeasurement?,
    distanceKm: Int?,
    unlockStatus: RegionUnlockStatus,
    isEn: Boolean,
    isTestingAll: Boolean,
    isSyncingCatalog: Boolean,
    displayMetaLine: String,
    isOutdatedCatalog: Boolean,
    syncDiff: com.example.vpn.ServerCatalogSyncDiff?,
    scale: Float,
    primaryActionFocusRequester: FocusRequester,
    onMoveLeftToList: () -> Unit,
    onUseThisServer: () -> Unit,
    onRetestPing: () -> Unit,
    onUpdateList: () -> Unit,
    onShowFullDetails: () -> Unit,
    onDeleteCustom: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val panelCorner = (16.dp * scale).coerceAtLeast(12.dp)
    val panelShape = RoundedCornerShape(panelCorner)

    val pingDisplay = when {
        measuredPingMs > 0 -> "$measuredPingMs ms"
        isTestingAll -> "..."
        else -> "--"
    }
    val pingColor = tvPingColor(measuredPingMs.takeIf { it > 0 })

    val (stabilityText, stabilitySub, stabilityColor) = when {
        measurement == null -> Triple(stringResource(R.string.tv_srv_stability_untested), null, TvMuted)
        measurement.status == ServerPingStatus.UNREACHABLE -> Triple(
            stringResource(R.string.tv_srv_stability_unreachable),
            null,
            TvDanger
        )
        measurement.isUnstable -> Triple(
            stringResource(R.string.tv_srv_stability_unstable),
            if (measurement.minRttMs > 0 && measurement.maxRttMs > measurement.minRttMs) {
                "${measurement.minRttMs}–${measurement.maxRttMs}ms"
            } else null,
            TvWarn
        )
        measurement.isFallbackPortOnly -> Triple(
            stringResource(R.string.tv_srv_stability_fallback),
            null,
            TvCyan
        )
        measurement.isPrimaryPortAlive -> Triple(
            stringResource(R.string.tv_srv_stability_good),
            if (measurement.minRttMs > 0 && measurement.maxRttMs > measurement.minRttMs) {
                "${measurement.minRttMs}–${measurement.maxRttMs}ms"
            } else null,
            TvAccent
        )
        else -> Triple(stringResource(R.string.tv_srv_stability_untested), null, TvMuted)
    }

    val kindLabel = when {
        server.isCustom -> stringResource(R.string.tv_srv_custom)
        server.kind == ServerKind.BYPASS -> stringResource(R.string.vpn_mode_bypass)
        else -> "Proxy"
    }

    val stepLeftHandler: (Int) -> Boolean = { dir ->
        if (dir < 0) {
            onMoveLeftToList()
            true
        } else {
            false
        }
    }

    Column(
        modifier = modifier
            .clip(panelShape)
            .background(TvSurface)
            .border(1.dp, TvLine, panelShape)
            .verticalScroll(rememberScrollState())
            .padding((18.dp * scale).coerceAtLeast(13.dp))
            .testTag("tv_server_detail_pane"),
        verticalArrangement = Arrangement.spacedBy((12.dp * scale).coerceAtLeast(8.dp))
    ) {
        // Tiêu đề máy chủ đang xem
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy((4.dp * scale).coerceAtLeast(2.dp))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(5.dp))
                ) {
                    Text(
                        text = "${server.flag} ${server.name}",
                        color = TvInk,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = (20f * scale).coerceAtLeast(16f).sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = server.countryCode.uppercase(),
                        color = TvMuted,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = (12.5f * scale).coerceAtLeast(10.5f).sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                val distSuffix = if (distanceKm != null && distanceKm > 0) " · ~${distanceKm} km" else ""
                Text(
                    text = "${server.localizedDescription(isEn)}$distSuffix",
                    color = TvMuted,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (13f * scale).coerceAtLeast(11f).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isActive) {
                TvPill(
                    text = stringResource(R.string.server_active),
                    scale = scale,
                    tone = TvPillTone.GREEN
                )
            } else if (isRecommended) {
                TvPill(
                    text = stringResource(R.string.tv_srv_recommended),
                    scale = scale,
                    tone = TvPillTone.CYAN
                )
            }
        }

        // 3 chỉ số chính: Ping / Ổn định / Loại
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp))
        ) {
            TvServerMetricTile(
                label = stringResource(R.string.tv_srv_metric_ping),
                value = pingDisplay,
                subValue = null,
                valueColor = pingColor,
                scale = scale,
                modifier = Modifier.weight(1f)
            )
            TvServerMetricTile(
                label = stringResource(R.string.tv_srv_metric_stability),
                value = stabilityText,
                subValue = stabilitySub,
                valueColor = stabilityColor,
                scale = scale,
                modifier = Modifier.weight(1f)
            )
            TvServerMetricTile(
                label = stringResource(R.string.tv_srv_metric_type),
                value = kindLabel,
                subValue = server.protocol,
                valueColor = TvInk,
                scale = scale,
                modifier = Modifier.weight(1f)
            )
        }

        // Trạng thái mở khóa vùng (nếu đã kiểm tra)
        if (unlockStatus != RegionUnlockStatus.UNTESTED) {
            val (unlockLabel, unlockTone) = when (unlockStatus) {
                RegionUnlockStatus.UNLOCKED -> stringResource(R.string.tv_srv_unlock_unlocked) to TvPillTone.GREEN
                RegionUnlockStatus.FAILED -> stringResource(R.string.tv_srv_unlock_failed) to TvPillTone.WARN
                RegionUnlockStatus.WRONG_REGION -> stringResource(R.string.tv_srv_unlock_wrong_region) to TvPillTone.WARN
                RegionUnlockStatus.UNTESTED -> "" to TvPillTone.NEUTRAL
            }
            TvPill(
                text = unlockLabel,
                scale = scale,
                tone = unlockTone
            )
        }

        // Ghi chú ngắn: chỉ đổi đường đi mạng, không ép/chặn vùng
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape((10.dp * scale).coerceAtLeast(8.dp)))
                .background(TvSurface2)
                .border(1.dp, TvLine, RoundedCornerShape((10.dp * scale).coerceAtLeast(8.dp)))
                .padding((11.dp * scale).coerceAtLeast(8.dp))
        ) {
            Text(
                text = stringResource(R.string.tv_srv_route_note),
                color = TvMuted,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = (12.5f * scale).coerceAtLeast(10.5f).sp,
                fontWeight = FontWeight.Medium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Nút chính: Dùng máy chủ này
        TvButton(
            text = if (isActive) {
                stringResource(R.string.tv_srv_in_use)
            } else {
                stringResource(R.string.tv_srv_use_this)
            },
            variant = if (isActive) TvButtonVariant.DEFAULT else TvButtonVariant.PRIMARY,
            scale = scale,
            focusRequester = primaryActionFocusRequester,
            onStepHorizontalConsumed = stepLeftHandler,
            onClick = onUseThisServer,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tv_srv_use_this_btn")
        )

        // Hai nút hành động: Đo lại ping + Cập nhật danh sách
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp))
        ) {
            TvButton(
                text = if (isTestingAll) {
                    stringResource(R.string.tv_srv_updating_list)
                } else {
                    stringResource(R.string.tv_srv_retest_ping)
                },
                variant = TvButtonVariant.DEFAULT,
                scale = scale * 0.94f,
                onStepHorizontalConsumed = stepLeftHandler,
                onClick = onRetestPing,
                modifier = Modifier
                    .weight(1f)
                    .testTag("tv_servers_retest_ping_btn")
            )

            TvButton(
                text = if (isSyncingCatalog) {
                    stringResource(R.string.tv_srv_updating_list)
                } else {
                    stringResource(R.string.tv_srv_update_list)
                },
                variant = TvButtonVariant.DEFAULT,
                scale = scale * 0.94f,
                onClick = onUpdateList,
                modifier = Modifier
                    .weight(1f)
                    .testTag("tv_server_github_sync_chip")
            )
        }

        // Nút phụ: Chi tiết kỹ thuật (+ Xóa nếu là máy chủ tùy chỉnh)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp))
        ) {
            TvButton(
                text = stringResource(R.string.tv_srv_details_btn),
                variant = TvButtonVariant.DEFAULT,
                scale = scale * 0.92f,
                heightDp = (34.dp * scale).coerceAtLeast(30.dp),
                onStepHorizontalConsumed = stepLeftHandler,
                onClick = onShowFullDetails,
                modifier = Modifier
                    .weight(1f)
                    .testTag("tv_srv_open_detail_dialog_btn")
            )

            if (onDeleteCustom != null) {
                TvButton(
                    text = stringResource(R.string.btn_delete),
                    variant = TvButtonVariant.DANGER,
                    scale = scale * 0.92f,
                    heightDp = (34.dp * scale).coerceAtLeast(30.dp),
                    onClick = onDeleteCustom,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("tv_srv_delete_custom_btn")
                )
            }
        }

        Spacer(modifier = Modifier.height((2.dp * scale).coerceAtLeast(1.dp)))

        // Độ mới & nguồn danh sách máy chủ (S1/S2)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tv_servers_catalog_updated_meta"),
            verticalArrangement = Arrangement.spacedBy((3.dp * scale).coerceAtLeast(2.dp))
        ) {
            Text(
                text = displayMetaLine,
                color = if (isOutdatedCatalog) TvWarn else TvMuted,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = (12f * scale).coerceAtLeast(10.5f).sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (syncDiff != null) {
                val diffLine = if (syncDiff.hasChanges) {
                    stringResource(
                        R.string.server_catalog_diff_summary,
                        syncDiff.addedCount,
                        syncDiff.changedCount,
                        syncDiff.removedCount
                    )
                } else {
                    stringResource(R.string.server_catalog_diff_unchanged)
                }
                Text(
                    text = diffLine,
                    color = if (syncDiff.hasChanges) TvAccent else TvMuted,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (11.5f * scale).coerceAtLeast(10f).sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isOutdatedCatalog) {
                Text(
                    text = stringResource(R.string.server_catalog_outdated_hint),
                    color = TvWarn,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (11.5f * scale).coerceAtLeast(10f).sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TvServerMetricTile(
    label: String,
    value: String,
    subValue: String?,
    valueColor: Color,
    scale: Float,
    modifier: Modifier = Modifier
) {
    val corner = (10.dp * scale).coerceAtLeast(8.dp)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .background(TvSurface2)
            .border(1.dp, TvLine, RoundedCornerShape(corner))
            .padding(
                horizontal = (10.dp * scale).coerceAtLeast(8.dp),
                vertical = (9.dp * scale).coerceAtLeast(7.dp)
            ),
        verticalArrangement = Arrangement.spacedBy((3.dp * scale).coerceAtLeast(2.dp))
    ) {
        Text(
            text = label,
            color = TvMuted,
            fontFamily = SpaceGroteskFontFamily,
            fontSize = (11.5f * scale).coerceAtLeast(10f).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            color = valueColor,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = (14.5f * scale).coerceAtLeast(12f).sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!subValue.isNullOrBlank()) {
            Text(
                text = subValue,
                color = TvMuted,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = (10.5f * scale).coerceAtLeast(9.5f).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
