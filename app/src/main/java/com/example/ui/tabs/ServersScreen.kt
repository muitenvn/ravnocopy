package com.example.ui.tabs

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.example.ui.theme.DirectCyan
import com.example.ui.theme.JapanRed
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.XboxCardBorder
import com.example.ui.theme.XboxGreen
import com.example.ui.theme.XboxNeonGreen
import com.example.ui.theme.XboxSurface
import com.example.ui.theme.XboxSurfaceElevated
import com.example.ui.theme.XboxSurfaceVariant
import com.example.ui.theme.animateXboxIntAsState
import com.example.ui.theme.rememberXboxMotionEnabled
import com.example.ui.theme.xboxPressScale
import com.example.ui.theme.xboxSlideFadeIn
import com.example.data.SettingsRepository
import com.example.ui.components.gamepadActionButton
import com.example.ui.components.gamepadClickable
import com.example.vpn.DEFAULT_SERVERS
import com.example.vpn.EndpointPingMeasurement
import com.example.vpn.PingTester
import com.example.vpn.RegionUnlockStatus
import com.example.vpn.ServerLocation
import com.example.vpn.ServerPingStatus
import com.example.vpn.VpnManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private val IDLE_STREAM_TELEMETRY_FLOW =
    kotlinx.coroutines.flow.MutableStateFlow(com.example.cloudplay.StreamTelemetry())

@androidx.compose.runtime.Immutable
private data class ServerRowPrecomputed(
    val basePing: Int,
    val unlockStatus: RegionUnlockStatus,
    val distanceKm: Int?,
    val isTooFarForAutoSelect: Boolean,
    val subtitleText: String
)

@androidx.compose.runtime.Immutable
private data class ComputedServersUiModel(
    val filteredServers: List<ServerLocation> = emptyList(),
    val precomputedServerMeta: Map<String, ServerRowPrecomputed> = emptyMap(),
    val recommendedServerId: String? = null,
    val fasterServerSuggestion: Pair<ServerLocation, Int>? = null
)

@OptIn(FlowPreview::class)
@Composable
fun ServersScreen(
    currentServer: ServerLocation,
    onSelectServer: (ServerLocation) -> Unit,
    isTabActive: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activeVpnStateFlow = remember(isTabActive) {
        if (isTabActive) VpnManager.state else VpnManager.dashboardState
    }
    val vpnState by activeVpnStateFlow.collectAsState(initial = VpnManager.state.value)
    val networkStatus by com.example.cloudplay.NetworkOptimizer.status.collectAsState()
    val activeTelemetryFlow = remember(networkStatus.isLowLatencyStreamActive) {
        if (networkStatus.isLowLatencyStreamActive) {
            com.example.cloudplay.NetworkOptimizer.telemetry
        } else {
            IDLE_STREAM_TELEMETRY_FLOW
        }
    }
    val streamTelemetry by activeTelemetryFlow.collectAsState()
    val config by SettingsRepository.config.collectAsState()
    val isEn = config.isEnglishUI()
    val motionEnabled = rememberXboxMotionEnabled(
        lowEndDeviceMode = config.lowEndDeviceMode,
        gpuLoadReductionEnabled = config.gpuLoadReductionEnabled
    )
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var selectedCategory by remember { mutableStateOf("ALL") }
    var detailServer by remember { mutableStateOf<ServerLocation?>(null) }

    val jpLabel = stringResource(R.string.cat_japan)
    val krLabel = stringResource(R.string.cat_korea)
    val usLabel = stringResource(R.string.cat_usa)
    val allLabel = stringResource(R.string.filter_all)

    val allServers = remember(vpnState.remoteBypassServers) {
        VpnManager.getBypassServers()
    }

    val serverPings = vpnState.serverPings
    val serverMeasurements = vpnState.serverMeasurements
    val isTestingAll = vpnState.isTestingPings
    val recentSessions by com.example.data.SessionHistoryRepository.sessions.collectAsState()
    val isSmartBypassEngine = true
    val userNeedsVpn = VpnManager.needsVpnToPlay()

    // Bước nâng cấp v1.3.0 + đồng bộ danh sách máy chủ Bypass từ GitHub + tự động chọn vùng mặc định bằng probe ngắn
    LaunchedEffect(Unit) {
        VpnManager.syncRemoteCatalogIfNeeded(context = context, force = false)
        if (!VpnManager.wasStartupMaintenanceRecentlyTriggered()) {
            VpnManager.ensureInitialOrGeoUpdatedOptimalServer(context = context, force = false)
            if (serverPings.isEmpty() && !isTestingAll) {
                VpnManager.testAllServers(
                    autoPickBest = false,
                    context = context,
                    forceRefresh = false,
                    reason = "mở tab Máy chủ (chưa có dữ liệu ping)"
                )
            }
        } else if (serverPings.isEmpty() && !isTestingAll) {
            VpnManager.testAllServers(
                autoPickBest = false,
                context = context,
                forceRefresh = false,
                reason = "mở tab Máy chủ (bổ sung khi rỗng)"
            )
        }
    }

    // A4: Globalping tắt mặc định; khi bật trong Cài đặt thì hiển thị ước lượng từ trạm gần nhất cho máy chủ đang chọn
    val activeProbeEstimate = remember(currentServer.id, config.enableGlobalpingProbe, vpnState.selectedServerProbeEstimate) {
        if (!config.enableGlobalpingProbe) null
        else vpnState.selectedServerProbeEstimate ?: com.example.vpn.RegionalProbeTester.getCachedEstimateForServer(currentServer)
    }

    fun testAllServers(
        autoPickBest: Boolean = false,
        forceRefresh: Boolean = true,
        reason: String = "thủ công trên tab Máy chủ"
    ) {
        VpnManager.testAllServers(
            autoPickBest = autoPickBest,
            context = context,
            forceRefresh = forceRefresh,
            reason = reason,
            onPickedBest = { best, bestPing ->
                val distKm = com.example.vpn.RegionalProbeTester.getServerDistanceKm(
                    server = best,
                    geo = vpnState.detectedGeoIp,
                    allowTimezoneFallback = true
                )
                val distSuffix = if (distKm != null) " • ~${distKm}km" else ""
                val serverLabel = "${best.flag} ${best.name}"
                if (bestPing > 0) {
                    com.example.ui.components.NoticeCenter.success(
                        context.getString(
                            R.string.notice_selected_best_server,
                            serverLabel,
                            "${bestPing}ms$distSuffix"
                        )
                    )
                } else if (isSmartBypassEngine) {
                    com.example.ui.components.NoticeCenter.success(
                        context.getString(
                            R.string.notice_selected_optimal_server,
                            "$serverLabel$distSuffix"
                        )
                    )
                } else {
                    com.example.ui.components.NoticeCenter.error(
                        context.getString(R.string.notice_no_proxy_ping_measured)
                    )
                }
            }
        )
    }

    val allServersSnapshot = allServers
    val (jpServerCount, krServerCount, usServerCount, customServerCount) = remember(allServersSnapshot) {
        var jp = 0
        var kr = 0
        var us = 0
        var custom = 0
        for (srv in allServersSnapshot) {
            when (srv.countryCode) {
                "JP" -> jp++
                "KR" -> kr++
                "US" -> us++
            }
            if (srv.isCustom) custom++
        }
        listOf(jp, kr, us, custom)
    }
    val initialServersModel = remember(selectedCategory, allServersSnapshot) {
        val quickList = when (selectedCategory) {
            "ALL" -> allServersSnapshot
            "CUSTOM" -> allServersSnapshot.filter { it.isCustom }
            else -> allServersSnapshot.filter { it.countryCode.equals(selectedCategory, ignoreCase = true) }
        }
        ComputedServersUiModel(filteredServers = quickList)
    }

    val stableOrderCache = remember {
        java.util.concurrent.atomic.AtomicReference<Pair<String, List<String>>?>(null)
    }

    val computedUiModel by androidx.compose.runtime.produceState(
        initialValue = initialServersModel,
        selectedCategory,
        allServersSnapshot,
        serverPings,
        serverMeasurements,
        vpnState.unlockRecords,
        vpnState.detectedGeoIp,
        vpnState.engine,
        recentSessions,
        config.hideUnreachableDynamicServers,
        config.autoBypassEnabled,
        currentServer,
        isTestingAll,
        userNeedsVpn,
        isEn
    ) {
        while (listState.isScrollInProgress && value.filteredServers.isNotEmpty()) {
            kotlinx.coroutines.delay(48)
        }
        val isScrolledDown = listState.isScrollInProgress || listState.firstVisibleItemIndex > 1
        val filterEpochKey = "$selectedCategory|${allServersSnapshot.size}|${vpnState.engine}|${config.hideUnreachableDynamicServers}|${config.autoBypassEnabled}"
        val sortEpochKey = "$filterEpochKey|${VpnManager.getCurrentMeasurementGeneration()}"
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val rawFiltered = when (selectedCategory) {
                "ALL" -> allServersSnapshot
                "CUSTOM" -> allServersSnapshot.filter { it.isCustom }
                else -> allServersSnapshot.filter { it.countryCode.equals(selectedCategory, ignoreCase = true) }
            }.filter { srv ->
                if (!config.hideUnreachableDynamicServers || srv.id == currentServer.id || !VpnManager.isDynamicLiveProxy(srv)) {
                    true
                } else {
                    val m = serverMeasurements[srv.id]
                    val p = serverPings[srv.id]
                    m?.status != ServerPingStatus.UNREACHABLE && p != -1
                }
            }

            val fullSorted = VpnManager.sortServersByUnlockAndPing(
                servers = rawFiltered,
                pingMap = serverPings,
                records = vpnState.unlockRecords,
                engine = vpnState.engine,
                sessions = recentSessions,
                measurementsMap = serverMeasurements,
                prioritizeDistanceForAutoBypass = config.autoBypassEnabled,
                geo = vpnState.detectedGeoIp
            )

            // Khi người dùng đang cuộn ở giữa danh sách, giữ nguyên thứ tự các dòng hiện tại
            // (kể cả khi đang đo ping nền isTestingAll) để danh sách không bị đảo/nhảy gây giật khung hình.
            val prevOrderPair = stableOrderCache.get()
            val sortedFiltered = if (isScrolledDown && prevOrderPair != null && prevOrderPair.first.startsWith(filterEpochKey)) {
                val byId = rawFiltered.associateBy { it.id }
                val preserved = ArrayList<ServerLocation>(rawFiltered.size)
                val seen = HashSet<String>(rawFiltered.size * 2)
                for (id in prevOrderPair.second) {
                    val item = byId[id]
                    if (item != null && seen.add(id)) {
                        preserved.add(item)
                    }
                }
                for (item in fullSorted) {
                    if (seen.add(item.id)) {
                        preserved.add(item)
                    }
                }
                preserved
            } else {
                stableOrderCache.set(sortEpochKey to fullSorted.map { it.id })
                fullSorted
            }

            val userCoordsFallback = com.example.vpn.RegionalProbeTester.resolveUserCoordinatesWithTimezoneFallback(vpnState.detectedGeoIp)
            val minCountryDistFallback = if (userCoordsFallback != null) {
                com.example.vpn.RegionalProbeTester.computeMinSupportedCountryDistanceKm(
                    userCoordsFallback.first,
                    userCoordsFallback.second,
                    allServersSnapshot
                )
            } else {
                null
            }

            val metaMap = HashMap<String, ServerRowPrecomputed>(sortedFiltered.size)
            for (server in sortedFiltered) {
                val basePing = VpnManager.getEffectiveServerPing(
                    server = server,
                    engine = vpnState.engine,
                    pingMap = serverPings,
                    sessions = recentSessions
                )
                val unlockStatus = VpnManager.getServerUnlockStatus(server, vpnState.unlockRecords)
                val distanceKm = com.example.vpn.RegionalProbeTester.getServerDistanceKm(
                    server = server,
                    geo = vpnState.detectedGeoIp,
                    allowTimezoneFallback = true
                )
                val isTooFar = !com.example.vpn.RegionalProbeTester.isWithinAutoSelectDistanceLimit(
                    server = server,
                    servers = allServersSnapshot,
                    geo = vpnState.detectedGeoIp,
                    allowTimezoneFallback = true,
                    precomputedUserCoords = userCoordsFallback,
                    precomputedMinCountryDistKm = minCountryDistFallback
                )
                val distLabel = if (distanceKm != null) " • ~${distanceKm}km" else ""
                val regionSessionStats = com.example.data.SessionHistoryRepository.getRegionSessionStats(
                    serverName = server.name,
                    countryCode = server.countryCode,
                    sessionsList = recentSessions
                )
                val directPingNote = if (regionSessionStats != null && regionSessionStats.sampleCount > 0) {
                    if (isEn) {
                        " • Session ~${regionSessionStats.avgRttMs}ms"
                    } else {
                        " • Phiên ~${regionSessionStats.avgRttMs}ms"
                    }
                } else {
                    ""
                }
                val subtitleText = "${server.localizedDescription(isEn)}$distLabel$directPingNote • ${server.ip}"

                metaMap[server.id] = ServerRowPrecomputed(
                    basePing = basePing,
                    unlockStatus = unlockStatus,
                    distanceKm = distanceKm,
                    isTooFarForAutoSelect = isTooFar,
                    subtitleText = subtitleText
                )
            }

            val recId = fullSorted.firstOrNull { server ->
                val measuredPing = serverPings[server.id] ?: -1
                val m = serverMeasurements[server.id]
                val isPrimaryOk = m == null || m.status == ServerPingStatus.MEASURED_PRIMARY
                val meta = metaMap[server.id]
                val st = meta?.unlockStatus ?: VpnManager.getServerUnlockStatus(server, vpnState.unlockRecords)
                val withinDistLimit = selectedCategory != "ALL" || !(meta?.isTooFarForAutoSelect ?: false)
                measuredPing > 0 && isPrimaryOk && st == RegionUnlockStatus.UNLOCKED && withinDistLimit
            }?.id

            val suggestion: Pair<ServerLocation, Int>? = if (!userNeedsVpn || isTestingAll) {
                null
            } else {
                val isCurrentTooFar = !com.example.vpn.RegionalProbeTester.isWithinAutoSelectDistanceLimit(
                    server = currentServer,
                    servers = allServersSnapshot,
                    geo = vpnState.detectedGeoIp,
                    allowTimezoneFallback = true,
                    precomputedUserCoords = userCoordsFallback,
                    precomputedMinCountryDistKm = minCountryDistFallback
                )
                val currentMeasuredPing = serverPings[currentServer.id] ?: -1
                if (currentMeasuredPing <= 0 && !isCurrentTooFar) {
                    null
                } else {
                    val currentStatus = VpnManager.getServerUnlockStatus(currentServer, vpnState.unlockRecords)
                    val hasAnyUnlockedNearbyServer = allServersSnapshot.any {
                        com.example.vpn.RegionalProbeTester.isWithinAutoSelectDistanceLimit(
                            server = it,
                            servers = allServersSnapshot,
                            geo = vpnState.detectedGeoIp,
                            allowTimezoneFallback = true,
                            precomputedUserCoords = userCoordsFallback,
                            precomputedMinCountryDistKm = minCountryDistFallback
                        ) && VpnManager.getServerUnlockStatus(it, vpnState.unlockRecords) == RegionUnlockStatus.UNLOCKED
                    }
                    val allowUntestedFallback = isCurrentTooFar || (currentStatus != RegionUnlockStatus.UNLOCKED && !hasAnyUnlockedNearbyServer)

                    allServersSnapshot
                        .asSequence()
                        .filter { it.id != currentServer.id }
                        .filter { candidate ->
                            com.example.vpn.RegionalProbeTester.isWithinAutoSelectDistanceLimit(
                                server = candidate,
                                servers = allServersSnapshot,
                                geo = vpnState.detectedGeoIp,
                                allowTimezoneFallback = true,
                                precomputedUserCoords = userCoordsFallback,
                                precomputedMinCountryDistKm = minCountryDistFallback
                            )
                        }
                        .filter { candidate ->
                            val m = serverMeasurements[candidate.id]
                            m == null || m.status == ServerPingStatus.MEASURED_PRIMARY
                        }
                        .filter { candidate ->
                            val st = VpnManager.getServerUnlockStatus(candidate, vpnState.unlockRecords)
                            st == RegionUnlockStatus.UNLOCKED || (allowUntestedFallback && st == RegionUnlockStatus.UNTESTED)
                        }
                        .map { candidate -> candidate to (serverPings[candidate.id] ?: -1) }
                        .filter { (_, ping) ->
                            ping > 0 && (isCurrentTooFar || (currentMeasuredPing - ping) >= 30)
                        }
                        .minWithOrNull(
                            Comparator { a, b ->
                                val stA = VpnManager.getServerUnlockStatus(a.first, vpnState.unlockRecords)
                                val stB = VpnManager.getServerUnlockStatus(b.first, vpnState.unlockRecords)
                                val rankA = if (stA == RegionUnlockStatus.UNLOCKED) 0 else 1
                                val rankB = if (stB == RegionUnlockStatus.UNLOCKED) 0 else 1
                                if (rankA != rankB) rankA.compareTo(rankB) else a.second.compareTo(b.second)
                            }
                        )
                }
            }

            ComputedServersUiModel(
                filteredServers = sortedFiltered,
                precomputedServerMeta = metaMap,
                recommendedServerId = recId,
                fasterServerSuggestion = suggestion
            )
        }
    }

    val filteredServers = computedUiModel.filteredServers
    val precomputedServerMeta = computedUiModel.precomputedServerMeta
    val recommendedServerId = computedUiModel.recommendedServerId
    val fasterServerSuggestion = computedUiModel.fasterServerSuggestion

    // A8: Đo lười (lazy viewport probing) chỉ kích hoạt sau khi người dùng dừng thao tác cuộn 300ms,
    // không đọc visibleItemsInfo hay lọc 105 máy chủ trên mỗi pixel cuộn để giữ 60-120fps mượt mà.
    LaunchedEffect(listState, filteredServers, isTabActive) {
        if (!isTabActive) return@LaunchedEffect
        var lastRecordedScrollIndex = -1
        snapshotFlow {
            listState.isScrollInProgress to listState.firstVisibleItemIndex
        }
            .distinctUntilChanged()
            .debounce { (scrolling, _) -> if (scrolling) 0L else 320L }
            .collect { (scrolling, firstIndex) ->
                if (scrolling) {
                    if (firstIndex != lastRecordedScrollIndex) {
                        lastRecordedScrollIndex = firstIndex
                        com.example.data.PerformanceMonitor.recordScrollActivity(com.example.data.PerfScenario.SERVERS)
                    }
                } else if (!vpnState.isTestingPings && filteredServers.isNotEmpty()) {
                    val visibleKeys = listState.layoutInfo.visibleItemsInfo
                        .mapNotNull { it.key as? String }
                        .toSet()
                    if (visibleKeys.isNotEmpty()) {
                        val visibleServers = filteredServers.filter { it.id in visibleKeys }
                        if (visibleServers.isNotEmpty()) {
                            VpnManager.probeVisibleServersLazily(visibleServers)
                        }
                    }
                }
            }
    }

    val bannerShape = remember { RoundedCornerShape(12.dp) }
    val headerCardShape = remember { RoundedCornerShape(14.dp) }
    val modeChipShape = remember { RoundedCornerShape(8.dp) }
    val filterPillShape = remember { RoundedCornerShape(10.dp) }

    val dismissedUnlockFailKey by com.example.ui.components.UnlockFailNoticeDismissal.dismissedEventKey.collectAsState()
    val unlockFailEventKey = com.example.ui.components.UnlockFailNoticeDismissal.buildEventKey(
        promptServerKey = vpnState.unlockFailPromptServer?.addressPortKey,
        autoSwitchedFromKey = vpnState.unlockFailAutoSwitchedFromServer?.addressPortKey,
        consecutiveCount = vpnState.unlockFailConsecutiveCount
    )
    LaunchedEffect(unlockFailEventKey) {
        com.example.ui.components.UnlockFailNoticeDismissal.clearIfEventGone(unlockFailEventKey)
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        if (fasterServerSuggestion != null) {
            val (fasterServer, fasterPing) = fasterServerSuggestion
            val fasterUnlockStatus = VpnManager.getServerUnlockStatus(fasterServer, vpnState.unlockRecords)
            item(key = "faster_server_suggestion_banner") {
                val untestedNote = if (fasterUnlockStatus == RegionUnlockStatus.UNTESTED) {
                    androidx.compose.ui.res.stringResource(R.string.servers_untested_suffix)
                } else {
                    ""
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(bannerShape)
                        .background(Color(0xFF0A1912), bannerShape)
                        .border(1.dp, XboxNeonGreen.copy(alpha = 0.65f), bannerShape)
                        .padding(horizontal = 11.dp, vertical = 8.dp)
                        .testTag("faster_server_suggestion_card"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = androidx.compose.ui.res.stringResource(
                            R.string.servers_faster_banner,
                            "${fasterServer.flag} ${fasterServer.name}",
                            fasterPing,
                            untestedNote
                        ),
                        color = XboxNeonGreen,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    )
                    Button(
                        onClick = { onSelectServer(fasterServer) },
                        colors = ButtonDefaults.buttonColors(containerColor = XboxGreen),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .gamepadActionButton(cornerRadius = 8.dp) { onSelectServer(fasterServer) }
                            .testTag("select_faster_server_button")
                    ) {
                        Text(
                            text = androidx.compose.ui.res.stringResource(R.string.servers_select_btn),
                            color = Color.White,
                            fontFamily = SpaceGroteskFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
        val showUnlockFailCard = (vpnState.unlockFailPromptServer != null || vpnState.unlockFailAutoSwitchedFromServer != null) &&
            !com.example.ui.components.UnlockFailNoticeDismissal.isDismissed(unlockFailEventKey, dismissedUnlockFailKey)
        if (showUnlockFailCard) {
            item(key = "unlock_fail_prompt_banner") {
                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                androidx.compose.foundation.layout.BoxWithConstraints(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val unit = maxWidth * 0.01f
                    val padH = unit * 3.0f
                    val padV = unit * 2.2f
                    val gap = unit * 2.0f
                    val btnRadius = unit * 2.0f
                    val borderStroke = unit * 0.25f
                    val chipPadH = unit * 2.6f
                    val chipPadV = unit * 1.4f
                    val titleFontSp = with(density) { (unit * 3.1f).toSp() }
                    val subFontSp = with(density) { (unit * 2.85f).toSp() }
                    val actionFontSp = with(density) { (unit * 2.9f).toSp() }

                    val autoSwitchedFrom = vpnState.unlockFailAutoSwitchedFromServer
                    val promptSrv = vpnState.unlockFailPromptServer
                    val suggestedSrv = vpnState.unlockFailSuggestedServer
                    val pingSuffix = vpnState.unlockFailSuggestedPingMs?.takeIf { it > 0 }?.let { " · $it ms" } ?: ""

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(bannerShape)
                            .background(XboxSurface, bannerShape)
                            .border(borderStroke, XboxCardBorder, bannerShape)
                            .padding(horizontal = padH, vertical = padV)
                            .testTag("unlock_fail_prompt_card")
                    ) {
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(gap),
                            verticalArrangement = Arrangement.spacedBy(gap),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f, fill = true)
                                    .align(Alignment.CenterVertically),
                                verticalArrangement = Arrangement.spacedBy(unit * 0.6f)
                            ) {
                                if (autoSwitchedFrom != null) {
                                    Text(
                                        text = androidx.compose.ui.res.stringResource(
                                            R.string.notice_unlock_fail_title,
                                            "${autoSwitchedFrom.flag} ${autoSwitchedFrom.name}".trim()
                                        ),
                                        color = JapanRed,
                                        fontFamily = SpaceGroteskFontFamily,
                                        fontSize = titleFontSp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    val targetSrv = suggestedSrv ?: currentServer
                                    Text(
                                        text = androidx.compose.ui.res.stringResource(
                                            R.string.notice_unlock_fail_auto_switched_sub,
                                            "${targetSrv.flag} ${targetSrv.name}$pingSuffix".trim()
                                        ),
                                        color = TextPrimary,
                                        fontSize = subFontSp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                } else if (promptSrv != null) {
                                    Text(
                                        text = if (vpnState.unlockFailLikelyNonServerCause) {
                                            androidx.compose.ui.res.stringResource(R.string.notice_unlock_fail_non_server_title)
                                        } else {
                                            androidx.compose.ui.res.stringResource(
                                                R.string.notice_unlock_fail_title,
                                                "${promptSrv.flag} ${promptSrv.name}".trim()
                                            )
                                        },
                                        color = if (vpnState.unlockFailLikelyNonServerCause) Color(0xFFE3B341) else JapanRed,
                                        fontFamily = SpaceGroteskFontFamily,
                                        fontSize = titleFontSp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = when {
                                            vpnState.unlockFailLikelyNonServerCause ->
                                                androidx.compose.ui.res.stringResource(R.string.notice_unlock_fail_non_server_sub)
                                            suggestedSrv != null ->
                                                androidx.compose.ui.res.stringResource(
                                                    R.string.notice_unlock_fail_suggested_sub,
                                                    "${suggestedSrv.flag} ${suggestedSrv.name}$pingSuffix".trim()
                                                )
                                            else ->
                                                androidx.compose.ui.res.stringResource(R.string.notice_unlock_fail_generic_sub)
                                        },
                                        color = TextPrimary,
                                        fontSize = subFontSp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(gap),
                                modifier = Modifier.align(Alignment.CenterVertically)
                            ) {
                                if (autoSwitchedFrom == null && promptSrv != null) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(btnRadius))
                                            .background(XboxGreen)
                                            .gamepadActionButton(cornerRadius = btnRadius) {
                                                com.example.ui.components.UnlockFailNoticeDismissal.markDismissed(unlockFailEventKey)
                                                val switched = VpnManager.confirmSwitchToNextBestServer(context)
                                                if (switched != null) {
                                                    onSelectServer(switched)
                                                }
                                            }
                                            .padding(horizontal = chipPadH, vertical = chipPadV)
                                            .testTag("confirm_switch_best_server_button"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = androidx.compose.ui.res.stringResource(R.string.notice_btn_switch_server),
                                            color = Color.White,
                                            fontSize = actionFontSp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(btnRadius))
                                        .border(borderStroke, XboxCardBorder, RoundedCornerShape(btnRadius))
                                        .gamepadActionButton(cornerRadius = btnRadius) {
                                            com.example.ui.components.UnlockFailNoticeDismissal.markDismissed(unlockFailEventKey)
                                            VpnManager.dismissUnlockFailPrompt()
                                        }
                                        .padding(horizontal = chipPadH, vertical = chipPadV),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = androidx.compose.ui.res.stringResource(R.string.notice_btn_dismiss),
                                        color = TextSecondary,
                                        fontSize = actionFontSp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        item(key = "servers_compact_header_panel") {
            val isGameActiveOnSelected = networkStatus.isLowLatencyStreamActive &&
                vpnState.activeStreamServerId == currentServer.id
            val currentMeasurement = serverMeasurements[currentServer.id]
            val hasTriedCurrentPing = serverPings.containsKey(currentServer.id)
            val currentPingMs = if (isGameActiveOnSelected) {
                if (streamTelemetry.rttMs > 0) streamTelemetry.rttMs else -1
            } else {
                VpnManager.getEffectiveServerPing(
                    server = currentServer,
                    engine = vpnState.engine,
                    pingMap = serverPings,
                    sessions = recentSessions
                )
            }
            val currentUnlockStatus = VpnManager.getServerUnlockStatus(currentServer, vpnState.unlockRecords)
            val currentUnlockText = when (currentUnlockStatus) {
                RegionUnlockStatus.UNLOCKED -> androidx.compose.ui.res.stringResource(R.string.servers_status_unlocked)
                RegionUnlockStatus.FAILED -> androidx.compose.ui.res.stringResource(R.string.servers_status_failed)
                RegionUnlockStatus.UNTESTED -> androidx.compose.ui.res.stringResource(R.string.servers_status_ready)
                RegionUnlockStatus.WRONG_REGION -> androidx.compose.ui.res.stringResource(R.string.servers_status_wrong_region)
            }
            val currentUnlockColor = when (currentUnlockStatus) {
                RegionUnlockStatus.UNLOCKED -> XboxNeonGreen
                RegionUnlockStatus.FAILED -> JapanRed
                RegionUnlockStatus.UNTESTED -> DirectCyan
                RegionUnlockStatus.WRONG_REGION -> WarningAmber
            }
            val currentPingText = when {
                isGameActiveOnSelected -> {
                    if (streamTelemetry.rttMs > 0) "RTT: ${streamTelemetry.rttMs}ms" else "RTT: --"
                }
                currentMeasurement != null && currentMeasurement.status != ServerPingStatus.UNTESTED -> {
                    currentMeasurement.formatDisplayBadge(isEn, showPort = false)
                }
                hasTriedCurrentPing && currentPingMs > 0 -> "${currentPingMs}ms"
                isTestingAll -> androidx.compose.ui.res.stringResource(R.string.servers_ping_testing)
                hasTriedCurrentPing && currentPingMs <= 0 -> androidx.compose.ui.res.stringResource(R.string.servers_ping_offline)
                isSmartBypassEngine && currentPingMs > 0 -> "${currentPingMs}ms"
                else -> androidx.compose.ui.res.stringResource(R.string.servers_ping_untested)
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 1. Top Current-Server Card (Flag + Name + Status + Ping Bars, then 2 buttons: Chọn tối ưu + Đo ping)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(headerCardShape)
                        .background(XboxSurface, headerCardShape)
                        .border(1.dp, XboxCardBorder, headerCardShape)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val selectionReasonText = remember(
                        currentServer.id,
                        isEn,
                        vpnState.detectedGeoIp,
                        serverMeasurements[currentServer.id],
                        serverPings[currentServer.id],
                        recentSessions,
                        vpnState.userManuallySelectedServer
                    ) {
                        VpnManager.buildServerSelectionReasonText(
                            server = currentServer,
                            isEn = isEn,
                            geo = vpnState.detectedGeoIp,
                            measurementsMap = serverMeasurements,
                            pingMap = serverPings,
                            sessions = recentSessions
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(modeChipShape)
                            .gamepadClickable(cornerRadius = 8.dp) { detailServer = currentServer }
                            .testTag("header_selected_server_pill"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = currentServer.flag,
                            color = TextPrimary,
                            fontSize = 20.sp
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = currentServer.name,
                                color = TextPrimary,
                                fontFamily = SpaceGroteskFontFamily,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "$currentUnlockText · $selectionReasonText",
                                color = TextSecondary,
                                fontFamily = SpaceGroteskFontFamily,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .testTag("selected_server_reason_label")
                                    .semantics { contentDescription = selectionReasonText }
                            )
                            if (config.enableGlobalpingProbe && activeProbeEstimate != null) {
                                Text(
                                    text = activeProbeEstimate.formatLabel(isEn),
                                    color = WarningAmber,
                                    fontFamily = SpaceGroteskFontFamily,
                                    fontSize = 10.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("globalping_estimate_label")
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val currentBars = when {
                                currentPingMs <= 0 -> 3
                                currentPingMs < 70 -> 4
                                currentPingMs < 120 -> 3
                                currentPingMs < 180 -> 2
                                else -> 1
                            }
                            SignalBarsIndicator(activeBars = currentBars, activeColor = currentUnlockColor)
                            Text(
                                text = currentPingText,
                                color = currentUnlockColor,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // 2 Equal-Width Buttons: Chọn tối ưu (Green) + Đo ping (Secondary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(XboxNeonGreen, RoundedCornerShape(10.dp))
                                .gamepadClickable(enabled = !isTestingAll, cornerRadius = 10.dp) {
                                    com.example.data.AppLogger.info("UI", "Servers: Auto-pick best")
                                    testAllServers(
                                        autoPickBest = true,
                                        forceRefresh = true,
                                        reason = "bấm nút Chọn tối ưu (trên tab Máy chủ)"
                                    )
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                                .testTag("auto_pick_best_server_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            if (isTestingAll) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    color = Color(0xFF03140B),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = config.tr("Đang chọn...", "Selecting..."),
                                    color = Color(0xFF03140B),
                                    fontFamily = SpaceGroteskFontFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Text(
                                    text = config.tr("Chọn tối ưu", "Auto Best"),
                                    color = Color(0xFF03140B),
                                    fontFamily = SpaceGroteskFontFamily,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(XboxSurfaceVariant, RoundedCornerShape(10.dp))
                                .border(1.dp, XboxCardBorder, RoundedCornerShape(10.dp))
                                .gamepadClickable(enabled = !isTestingAll, cornerRadius = 10.dp) {
                                    com.example.data.AppLogger.info("UI", "Servers: Ping test")
                                    testAllServers(
                                        autoPickBest = false,
                                        forceRefresh = true,
                                        reason = "bấm nút Đo ping (trên tab Máy chủ)"
                                    )
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                                .testTag("ping_test_all_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            if (isTestingAll) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    color = TextPrimary,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = config.tr("Đang đo...", "Pinging..."),
                                    color = TextPrimary,
                                    fontFamily = SpaceGroteskFontFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Text(
                                    text = config.tr("Đo ping", "Ping Test"),
                                    color = TextPrimary,
                                    fontFamily = SpaceGroteskFontFamily,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // 2. Smart Bypass default mode banner (app uses Bypass exclusively and auto-disables in supported regions)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(XboxSurface, RoundedCornerShape(8.dp))
                        .border(1.dp, XboxCardBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag("vpn_mode_security_note"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF16352A), RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.vpn_mode_bypass),
                            color = XboxNeonGreen,
                            fontFamily = SpaceGroteskFontFamily,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Text(
                        text = stringResource(R.string.vpn_mode_bypass_desc),
                        color = TextSecondary,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item(key = "servers_region_filter_row") {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val categories = listOf(
                    "JP" to "🇯🇵 ${config.tr("Nhật Bản", "Japan")}",
                    "KR" to "🇰🇷 ${config.tr("Hàn Quốc", "Korea")}",
                    "US" to "🇺🇸 ${config.tr("Hoa Kỳ", "USA")}",
                    "ALL" to "$allLabel (${allServersSnapshot.size})"
                )

                items(categories) { (code, title) ->
                    val isSelected = selectedCategory == code
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (isSelected) Color(0xFF0F2C1D) else XboxSurface,
                                RoundedCornerShape(999.dp)
                            )
                            .border(
                                1.dp,
                                if (isSelected) XboxNeonGreen else XboxCardBorder,
                                RoundedCornerShape(999.dp)
                            )
                            .gamepadClickable(cornerRadius = 999.dp) { selectedCategory = code }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = title,
                            color = if (isSelected) XboxNeonGreen else TextSecondary,
                            fontFamily = SpaceGroteskFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                item(key = "manual_sync_public_proxies_chip") {
                    val isBusy = vpnState.isSyncingRemoteCatalog
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(XboxSurface, RoundedCornerShape(999.dp))
                            .border(1.dp, XboxCardBorder, RoundedCornerShape(999.dp))
                            .gamepadClickable(
                                enabled = !isBusy,
                                cornerRadius = 999.dp
                            ) {
                                com.example.data.AppLogger.info("UI", "Servers: Sync GitHub catalog")
                                VpnManager.syncRemoteCatalogIfNeeded(
                                    context = context,
                                    force = true,
                                    userInitiated = true
                                )
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("manual_sync_public_proxies_chip"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudDownload,
                            contentDescription = null,
                            tint = XboxNeonGreen,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (isBusy) {
                                config.tr("Đang cập nhật...", "Updating...")
                            } else {
                                stringResource(R.string.vpn_github_sync_btn)
                            },
                            color = XboxNeonGreen,
                            fontFamily = SpaceGroteskFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        item(key = "servers_catalog_updated_meta") {
            val catalogAgeMinutes = remember(vpnState.remoteCatalogUpdatedAt, vpnState.lastRemoteCatalogSyncMs) {
                com.example.vpn.RemoteServerCatalog.getCatalogAgeMinutes(
                    vpnState.remoteCatalogUpdatedAt,
                    vpnState.lastRemoteCatalogSyncMs
                )
            }
            val isOutdatedCatalog = remember(vpnState.remoteCatalogUpdatedAt, vpnState.lastRemoteCatalogSyncMs) {
                com.example.vpn.RemoteServerCatalog.isCatalogOutdatedWarning(
                    vpnState.remoteCatalogUpdatedAt,
                    vpnState.lastRemoteCatalogSyncMs
                )
            }
            val relativeTimeText = when {
                catalogAgeMinutes < 0L -> stringResource(R.string.server_catalog_default_list)
                catalogAgeMinutes < 1L -> stringResource(R.string.server_catalog_age_just_now)
                catalogAgeMinutes < 60L -> stringResource(R.string.server_catalog_age_minutes, catalogAgeMinutes.toInt())
                catalogAgeMinutes < 24L * 60L -> stringResource(R.string.server_catalog_age_hours, (catalogAgeMinutes / 60L).toInt())
                else -> stringResource(R.string.server_catalog_age_days, (catalogAgeMinutes / (24L * 60L)).toInt())
            }
            val sourceText = when (vpnState.remoteCatalogOrigin) {
                com.example.vpn.CatalogDataOrigin.GITHUB -> stringResource(R.string.server_catalog_source_github)
                com.example.vpn.CatalogDataOrigin.LOCAL_CACHE,
                com.example.vpn.CatalogDataOrigin.BUILT_IN -> stringResource(R.string.server_catalog_source_local)
            }
            val syncDiff = vpnState.lastCatalogSyncDiff
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp)
                    .testTag("servers_catalog_updated_meta"),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.server_catalog_updated_meta, relativeTimeText, sourceText),
                    color = if (isOutdatedCatalog) Color(0xFFE3B341) else TextSecondary,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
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
                        color = if (syncDiff.hasChanges) XboxNeonGreen else TextSecondary,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (isOutdatedCatalog) {
                    Text(
                        text = stringResource(R.string.server_catalog_outdated_hint),
                        color = Color(0xFFE3B341),
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Servers list: Huy hiệu "★ ĐỀ XUẤT" chỉ dành riêng cho máy chủ nằm trong giới hạn khoảng cách (<= 5.500 km), đã mở khóa thành công (UNLOCKED) và có ping thật trên cổng chính (MEASURED_PRIMARY)
        items(
            items = filteredServers,
            key = { it.id },
            contentType = { "server_row_card" }
        ) { server ->
            val isSelected = server.id == currentServer.id
            val isGameActiveOnThisServer = networkStatus.isLowLatencyStreamActive &&
                vpnState.activeStreamServerId == server.id
            val measurement = serverMeasurements[server.id]
            val hasTriedPing = serverPings.containsKey(server.id)
            val meta = precomputedServerMeta[server.id]
            val ping = if (isGameActiveOnThisServer) {
                if (streamTelemetry.rttMs > 0) streamTelemetry.rttMs else -1
            } else {
                meta?.basePing ?: VpnManager.getEffectiveServerPing(
                    server = server,
                    engine = com.example.vpn.VpnEngine.SMART_BYPASS,
                    pingMap = serverPings,
                    sessions = recentSessions
                )
            }
            val unlockStatus = meta?.unlockStatus ?: VpnManager.getServerUnlockStatus(server, vpnState.unlockRecords)
            val isRecommended = server.id == recommendedServerId
            val distanceKm = meta?.distanceKm
            val isTooFarForAutoSelect = meta?.isTooFarForAutoSelect ?: false

            val isSecurityBlocked = false

            val onClickStable = remember(server, onSelectServer) {
                { onSelectServer(server) }
            }
            val onUnblockStable: (() -> Unit)? = null
            val onDeleteStable: (() -> Unit)? = null

            ServerCard(
                server = server,
                isSelected = isSelected,
                isRecommended = isRecommended && !isSecurityBlocked,
                pingMs = ping,
                measurement = measurement,
                hasTriedPing = hasTriedPing,
                isSmartBypass = isSmartBypassEngine,
                isGameActiveNow = isGameActiveOnThisServer,
                isTestingPings = isTestingAll,
                unlockStatus = unlockStatus,
                distanceKm = distanceKm,
                isTooFarForAutoSelect = isTooFarForAutoSelect,
                precomputedSubtitle = meta?.subtitleText,
                isEn = isEn,
                isSecurityBlocked = isSecurityBlocked,
                onUnblockSecurity = onUnblockStable,
                onClick = onClickStable,
                onDelete = onDeleteStable
            )
        }

        item {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    detailServer?.let { srv ->
        val srvMeasurement = serverMeasurements[srv.id]
        val srvPing = serverPings[srv.id] ?: -1
        val srvUnlock = VpnManager.getServerUnlockStatus(srv, vpnState.unlockRecords)
        ServerDetailDialog(
            server = srv,
            measurement = srvMeasurement,
            pingMs = srvPing,
            unlockStatus = srvUnlock,
            isEn = isEn,
            onDismiss = { detailServer = null }
        )
    }
}


