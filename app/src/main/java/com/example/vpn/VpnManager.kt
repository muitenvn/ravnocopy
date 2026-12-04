package com.example.vpn

import android.content.Context
import android.util.Log
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

object VpnManager {

    private const val TAG = "VpnManager"
    private val _state = MutableStateFlow(VpnConnectionState())
    val state: StateFlow<VpnConnectionState> = _state.asStateFlow()

    /**
     * Luồng trạng thái đã tách bỏ cập nhật từng máy chủ của `serverPings`, `serverMeasurements`, `isTestingPings`
     * để DashboardScreen / HomeScreen / SettingsScreen không bị vẽ lại 35+ lần khi đang quét ping ở nền.
     */
    val dashboardState: Flow<VpnConnectionState> = _state
        .map { st ->
            st.copy(
                serverPings = emptyMap(),
                serverMeasurements = emptyMap(),
                isTestingPings = false
            )
        }
        .distinctUntilChanged()

    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private var connectJob: Job? = null
    private var pingJob: Job? = null
    private var batchPingJob: Job? = null
    private var lazyPingJob: Job? = null
    private var ipCheckJob: Job? = null
    private var autoSyncLiveJob: Job? = null
    private var remoteCatalogSyncJob: Job? = null
    private var cachedRemoteProxySources: List<ProxyFeedSource> = RemoteServerCatalog.DEFAULT_PROXY_SOURCES
    private var lastSelectedBypassServer: ServerLocation? = null
    private var lastSelectedProxyServer: ServerLocation? = null
    @Volatile
    private var pendingConnectAfterProxyScan: Boolean = false
    const val AUTO_SYNC_LIVE_INTERVAL_MS = 60L * 60L * 1000L
    private val proxyExecutor = Executors.newSingleThreadExecutor()
    private val proxyOpSeq = java.util.concurrent.atomic.AtomicLong(0L)
    private val mainHandler by lazy {
        runCatching { android.os.Handler(android.os.Looper.getMainLooper()) }.getOrNull()
    }
    private var appContext: Context? = null

    private fun runOnMainThread(action: () -> Unit) {
        val looper = runCatching { android.os.Looper.getMainLooper() }.getOrNull()
        val currentLooper = runCatching { android.os.Looper.myLooper() }.getOrNull()
        if (looper == null || currentLooper == looper) {
            action()
        } else {
            val h = mainHandler
            if (h != null) {
                h.post(action)
            } else {
                action()
            }
        }
    }

    /** Bộ đếm đợt đo (Generation ID) ngăn đợt đo cũ ghi đè kết quả của đợt đo mới */
    private val measurementGeneration = java.util.concurrent.atomic.AtomicLong(1L)

    fun getCurrentMeasurementGeneration(): Long = measurementGeneration.get()

    fun incrementMeasurementGeneration(): Long = measurementGeneration.incrementAndGet()

    fun isDynamicLiveProxy(server: ServerLocation): Boolean {
        return server.id.startsWith("proxy_", ignoreCase = true) ||
            server.id.startsWith("live_", ignoreCase = true)
    }

    /**
     * Chỉ ghi nhận kết quả đo nếu `generationId` khớp với đợt đo hiện hành (chống race condition từ tác vụ cũ).
     */
    @Synchronized
    fun recordMeasurementIfCurrentGeneration(
        generationId: Long,
        serverId: String,
        measurement: EndpointPingMeasurement
    ): Boolean {
        if (generationId != measurementGeneration.get()) {
            return false
        }
        val nextMeas = _state.value.serverMeasurements.toMutableMap()
        nextMeas[serverId] = measurement

        val nextPings = _state.value.serverPings.toMutableMap()
        // Chỉ ghi vào serverPings khi cổng chính phản hồi (MEASURED_PRIMARY) hoặc đánh dấu -1 khi thất bại;
        // tuyệt đối không lấy kết quả cổng phụ (:443/:80) giả làm ping cổng chính.
        when (measurement.status) {
            ServerPingStatus.MEASURED_PRIMARY -> nextPings[serverId] = measurement.rttMs
            ServerPingStatus.MEASURED_FALLBACK_ONLY, ServerPingStatus.UNREACHABLE -> nextPings[serverId] = -1
            ServerPingStatus.UNTESTED, ServerPingStatus.TESTING, ServerPingStatus.EXPIRED -> nextPings.remove(serverId)
        }

        _state.value = _state.value.copy(
            serverMeasurements = nextMeas,
            serverPings = nextPings
        )
        return true
    }

    @Synchronized
    fun recordBatchMeasurementsIfCurrentGeneration(
        generationId: Long,
        batchMeasurements: Map<String, EndpointPingMeasurement>,
        clearStaleTestingIds: Iterable<String> = emptyList()
    ): Boolean {
        if (generationId != measurementGeneration.get()) {
            return false
        }
        val nextMeas = _state.value.serverMeasurements.toMutableMap()
        val nextPings = _state.value.serverPings.toMutableMap()
        var changed = false

        for ((serverId, measurement) in batchMeasurements) {
            if (nextMeas[serverId] != measurement) {
                nextMeas[serverId] = measurement
                changed = true
            }
            when (measurement.status) {
                ServerPingStatus.MEASURED_PRIMARY -> {
                    if (nextPings[serverId] != measurement.rttMs) {
                        nextPings[serverId] = measurement.rttMs
                        changed = true
                    }
                }
                ServerPingStatus.MEASURED_FALLBACK_ONLY, ServerPingStatus.UNREACHABLE -> {
                    if (nextPings[serverId] != -1) {
                        nextPings[serverId] = -1
                        changed = true
                    }
                }
                ServerPingStatus.UNTESTED, ServerPingStatus.TESTING, ServerPingStatus.EXPIRED -> {
                    if (nextPings.remove(serverId) != null) {
                        changed = true
                    }
                }
            }
        }

        for (id in clearStaleTestingIds) {
            if (id !in batchMeasurements && nextMeas[id]?.status == ServerPingStatus.TESTING) {
                nextMeas.remove(id)
                changed = true
            }
        }

        if (changed) {
            _state.value = _state.value.copy(
                serverMeasurements = nextMeas,
                serverPings = nextPings
            )
        }
        return true
    }

    const val IP_FOREGROUND_COOLDOWN_MS = 10_000L
    const val IP_NETWORK_CHANGE_DEBOUNCE_MS = 1_500L
    const val IP_PRE_LAUNCH_MAX_AGE_MS = 60_000L
    const val IP_PRE_LAUNCH_TIMEOUT_MS = 1_800L

    @Volatile
    private var lastRealGeoIp: GeoIpResult? = null

    @Volatile
    private var lastIpCheckTimestampMs: Long = 0L

    @Volatile
    private var isIpInvalidatedByNetworkChange: Boolean = false

    private var networkChangeMonitorJob: Job? = null
    private var networkChangeDebounceJob: Job? = null
    private var lastObservedTransportTag: String = ""
    private var lastObservedNetworkKey: String = ""
    private var lastObservedHasVpnTransport: Boolean? = null

    @Volatile
    private var activeSingleServerPingJob: Job? = null

    @Volatile
    private var activeSinglePingServer: ServerLocation? = null

    @Volatile
    private var lastStartupMaintenanceAtMs: Long = 0L

    fun wasStartupMaintenanceRecentlyTriggered(nowMs: Long = System.currentTimeMillis()): Boolean {
        val last = lastStartupMaintenanceAtMs
        return last > 0L && (nowMs - last) < 15_000L
    }

    private fun logPingResult(
        server: ServerLocation,
        meas: EndpointPingMeasurement,
        logSuccess: Boolean = true
    ) {
        when {
            meas.isPrimaryPortAlive -> {
                if (logSuccess) {
                    com.example.data.AppLogger.success(
                        "PING",
                        "Ping ${server.name} (${server.countryCode}): ${meas.rttMs}ms"
                    )
                }
            }
            meas.isFallbackPortOnly -> {
                com.example.data.AppLogger.warn(
                    "PING",
                    "Ping ${server.name} (${server.countryCode}): fallback :${meas.measuredPort} (${meas.rttMs}ms), primary :${server.port} closed"
                )
            }
            else -> {
                com.example.data.AppLogger.warn(
                    "PING",
                    "Ping ${server.name} (${server.ip}:${server.port}): timeout"
                )
            }
        }
    }

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        lastObservedTransportTag = resolveCurrentNetworkTransportTag(appCtx)
        val initialNetStatus = com.example.cloudplay.NetworkOptimizer.status.value
        lastObservedNetworkKey = initialNetStatus.activeNetworkKey
        lastObservedHasVpnTransport = initialNetStatus.hasVpnTransport
        lastStartupMaintenanceAtMs = System.currentTimeMillis()
        loadPersistedEngineAndSecurityPrefs(appCtx)
        // Không gọi ProxyController.getInstance() đồng bộ trong onCreate để tránh ép nạp sớm Chromium WebView (~700ms trên luồng chính);
        // CloudBrowserScreen đã tự gọi ensureWebViewProxyCleanIfNotProxyEngine() ngay khi mở trình duyệt.
        _state.value = _state.value.copy(
            engine = VpnEngine.SMART_BYPASS,
            isExternalSystemVpnDetected = isExternalSystemVpnActive(appCtx)
        )

        // Nạp JSON danh sách máy chủ & lịch sử mở khóa trên Dispatchers.IO.
        // Nếu Bypass đang bật thì giữ luồng kiểm tra tức thì; nếu đang tắt thì nhường 750ms đầu cho UI & Snapshot Thư viện.
        scope.launch(Dispatchers.IO) {
            loadPersistedServers(appCtx)
            loadPersistedUnlockRecords(appCtx)
            val isVpnAlreadyActive = _state.value.mode != NetworkMode.DISCONNECTED || initialNetStatus.hasVpnTransport
            if (!isVpnAlreadyActive) {
                delay(750L)
            }
            checkCurrentIp(reason = "startup", force = false)
            ensureInitialOrGeoUpdatedOptimalServer(context = appCtx, force = false)
            if (_state.value.serverPings.isEmpty() && _state.value.serverMeasurements.isEmpty()) {
                if (!isVpnAlreadyActive) {
                    delay(600L)
                }
                testAllServers(
                    autoPickBest = false,
                    context = appCtx,
                    forceRefresh = false,
                    reason = "init"
                )
            }
            delay(1_800L)
            if (!isInGameStreamActive) {
                syncRemoteCatalogIfNeeded(context = appCtx, force = false)
            }
            delay(2_000L)
            if (!isInGameStreamActive) {
                GeoIpDetector.downloadDbIpLiteIfPermitted(appCtx, isCellularConfirmedByUser = false)
            }
        }

        // Theo dõi sự kiện đổi mạng mặc định hoặc bật/tắt cờ TRANSPORT_VPN từ NetworkOptimizer
        if (networkChangeMonitorJob == null) {
            networkChangeMonitorJob = scope.launch(Dispatchers.IO) {
                com.example.cloudplay.NetworkOptimizer.status.collect { netStatus ->
                    val newTag = when {
                        netStatus.isWifi -> "WIFI"
                        netStatus.isCellular -> "CELLULAR"
                        netStatus.physicalType == com.example.cloudplay.PhysicalNetworkType.ETHERNET -> "ETHERNET"
                        else -> ""
                    }
                    val newNetKey = netStatus.activeNetworkKey
                    val newHasVpn = netStatus.hasVpnTransport
                    if (_state.value.isExternalSystemVpnDetected != newHasVpn) {
                        _state.value = _state.value.copy(isExternalSystemVpnDetected = newHasVpn)
                    }

                    val isInternalSmartBypassVpn = _state.value.engine == VpnEngine.SMART_BYPASS &&
                        (_state.value.mode == NetworkMode.VPN_JAPAN || _state.value.isConnecting)

                    val transportChanged = newTag.isNotBlank() &&
                        lastObservedTransportTag.isNotBlank() &&
                        newTag != lastObservedTransportTag
                    val networkKeyChanged = newNetKey.isNotBlank() &&
                        lastObservedNetworkKey.isNotBlank() &&
                        newNetKey != lastObservedNetworkKey
                    val vpnChanged = lastObservedHasVpnTransport != null &&
                        newHasVpn != lastObservedHasVpnTransport &&
                        !isInternalSmartBypassVpn

                    if (newTag.isNotBlank()) {
                        lastObservedTransportTag = newTag
                    }
                    if (newNetKey.isNotBlank()) {
                        lastObservedNetworkKey = newNetKey
                    }
                    lastObservedHasVpnTransport = newHasVpn

                    if (transportChanged || networkKeyChanged || vpnChanged) {
                        val reason = if (vpnChanged) "VPN bật-tắt" else "mạng đổi"
                        invalidateIpForNetworkChange(reason)
                        if (!isInGameStreamActive && !netStatus.isLowLatencyStreamActive) {
                            networkChangeDebounceJob?.cancel()
                            networkChangeDebounceJob = scope.launch(Dispatchers.IO) {
                                delay(IP_NETWORK_CHANGE_DEBOUNCE_MS)
                                if (isInGameStreamActive || com.example.cloudplay.NetworkOptimizer.status.value.isLowLatencyStreamActive) {
                                    return@launch
                                }
                                com.example.data.AppLogger.info(
                                    "VPN_NET",
                                    "Net change ($reason tag=$newTag vpn=$newHasVpn) -> recheck IP & optimal server"
                                )
                                checkCurrentIp(reason = reason, force = true)
                                ensureInitialOrGeoUpdatedOptimalServer(context = appCtx, force = true)
                            }
                        }
                    }
                }
            }
        }
    }

    fun isWifiConnected(context: Context?): Boolean {
        val netStatus = com.example.cloudplay.NetworkOptimizer.status.value
        if (netStatus.isWifi) return true
        val ctx = context ?: appContext ?: return false
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return false
            val activeNet = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(activeNet) ?: return false
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
        } catch (_: Exception) {
            false
        }
    }

    fun isCellularConnected(context: Context?): Boolean {
        val netStatus = com.example.cloudplay.NetworkOptimizer.status.value
        if (netStatus.isCellular) return true
        val ctx = context ?: appContext ?: return false
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return false
            val activeNet = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(activeNet) ?: return false
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)
        } catch (_: Exception) {
            false
        }
    }

    private fun resolveCurrentNetworkTransportTag(context: Context? = appContext): String {
        return when {
            isWifiConnected(context) -> "WIFI"
            isCellularConnected(context) -> "CELLULAR"
            else -> "UNKNOWN"
        }
    }

    /**
     * Kiểm tra xem thiết bị Android hiện có đang bật VPN hệ thống (Warp, Proton, VPN Android...) hay không.
     */
    fun isExternalSystemVpnActive(context: Context? = appContext): Boolean {
        if (com.example.cloudplay.NetworkOptimizer.status.value.hasVpnTransport) return true
        val ctx = context ?: appContext ?: return false
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return false
            val activeNet = cm.activeNetwork
            val activeCaps = activeNet?.let { cm.getNetworkCapabilities(it) }
            if (activeCaps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true) {
                return true
            }
            cm.allNetworks.any { net ->
                cm.getNetworkCapabilities(net)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Mở trang Cài đặt VPN của hệ điều hành Android để người dùng tự bật VPN máy.
     * Nếu thiết bị/TV không hỗ trợ màn hình này, trả về false nhẹ nhàng và không gây crash.
     */
    fun openDeviceVpnSettings(context: Context): Boolean {
        return try {
            val intent = android.content.Intent(android.provider.Settings.ACTION_VPN_SETTINGS).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun hasActiveInternetConnection(context: Context?): Boolean {
        val netStatus = com.example.cloudplay.NetworkOptimizer.status.value
        if (netStatus.isWifi || netStatus.isCellular || netStatus.physicalType == com.example.cloudplay.PhysicalNetworkType.ETHERNET) {
            return true
        }
        val ctx = context ?: appContext ?: return true
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return true
            val activeNet = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(activeNet) ?: return false
            caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            true
        }
    }

    /**
     * Tải danh sách máy chủ tách biệt (Bypass + Proxy seeds + nguồn quét Proxy) từ GitHub `docs/servers.json`
     * và lưu đệm vào máy để lần sau mở app dùng ngay.
     * - Chọn nguồn mới nhất theo updatedAt (qua RemoteServerCatalog.fetchFromGitHubDetailed).
     * - Khi lỗi: giữ nguyên danh sách đang có, thử lại tối đa 1 lần sau 3,5 giây; nếu do người dùng bấm thì báo NoticeCenter.
     */
    fun syncRemoteCatalogIfNeeded(
        context: Context? = null,
        force: Boolean = false,
        userInitiated: Boolean = false
    ) {
        if (isInGameStreamActive) return
        val currentState = _state.value
        if (currentState.isSyncingRemoteCatalog) return
        val now = System.currentTimeMillis()
        val isCachedStale = RemoteServerCatalog.isCatalogStale(
            currentState.remoteCatalogUpdatedAt,
            currentState.lastRemoteCatalogSyncMs,
            now
        )
        val effectiveCooldownMs = if (isCachedStale) {
            RemoteServerCatalog.STALE_RETRY_COOLDOWN_MS
        } else {
            RemoteServerCatalog.AUTO_SYNC_CATALOG_INTERVAL_MS
        }
        if (!force &&
            currentState.lastRemoteCatalogSyncMs > 0L &&
            (now - currentState.lastRemoteCatalogSyncMs) < effectiveCooldownMs &&
            currentState.remoteBypassServers.isNotEmpty()
        ) {
            return
        }
        val ctx = context ?: appContext
        if (!hasActiveInternetConnection(ctx)) {
            com.example.data.AppLogger.warn("VPN_CATALOG", "Skip catalog sync: no active internet connection (manual=$userInitiated)")
            if (userInitiated && ctx != null) {
                com.example.ui.components.NoticeCenter.error(
                    ctx.getString(com.example.R.string.notice_catalog_sync_no_network)
                )
            }
            return
        }

        remoteCatalogSyncJob?.cancel()
        _state.value = _state.value.copy(isSyncingRemoteCatalog = true)
        remoteCatalogSyncJob = scope.launch(Dispatchers.IO) {
            try {
                val bustCache = force || userInitiated
                var result = RemoteServerCatalog.fetchFromGitHubDetailed(bustCache = bustCache)
                if (result is CatalogFetchResult.Failure && !isInGameStreamActive) {
                    if (hasActiveInternetConnection(ctx)) {
                        com.example.data.AppLogger.warn(
                            "VPN_CATALOG",
                            "Catalog sync attempt 1/2 failed (${result.reason}); retrying once in 3.5s"
                        )
                        delay(3_500L)
                        if (!isInGameStreamActive && hasActiveInternetConnection(ctx)) {
                            result = RemoteServerCatalog.fetchFromGitHubDetailed(bustCache = true)
                        } else if (!hasActiveInternetConnection(ctx)) {
                            result = CatalogFetchResult.Failure(CatalogFetchFailureReason.NO_NETWORK)
                        }
                    } else {
                        result = CatalogFetchResult.Failure(CatalogFetchFailureReason.NO_NETWORK)
                    }
                }

                when (val finalRes = result) {
                    is CatalogFetchResult.Success -> {
                        val rawJson = finalRes.rawJson
                        val catalog = finalRes.catalog
                        val prevState = _state.value
                        val shouldKeepExisting = RemoteServerCatalog.shouldKeepExistingOverIncoming(
                            existingUpdatedAtIso = prevState.remoteCatalogUpdatedAt,
                            incomingUpdatedAtIso = catalog.updatedAt,
                            existingCount = prevState.remoteBypassServers.size,
                            incomingCount = catalog.bypassServers.size
                        )

                        val syncedAtNow = System.currentTimeMillis()
                        val computedDiff: ServerCatalogSyncDiff

                        if (shouldKeepExisting) {
                            val totalBypass = prevState.remoteBypassServers.size.takeIf { it > 0 } ?: getBypassServers().size
                            computedDiff = ServerCatalogSyncDiff(
                                totalCount = totalBypass,
                                addedCount = 0,
                                changedCount = 0,
                                removedCount = 0,
                                syncedAtMs = syncedAtNow,
                                sourceLabel = prevState.remoteCatalogSourceLabel.orEmpty()
                            )
                            val nextSyncAttemptMs = if (
                                RemoteServerCatalog.parseUpdatedAtEpochMs(prevState.remoteCatalogUpdatedAt) > 0L
                            ) {
                                syncedAtNow
                            } else {
                                prevState.lastRemoteCatalogSyncMs
                            }
                            _state.value = prevState.copy(
                                lastRemoteCatalogSyncMs = nextSyncAttemptMs,
                                lastCatalogSyncDiff = computedDiff,
                                isSyncingRemoteCatalog = false
                            )
                            val rollbackReason = if (catalog.bypassServers.isEmpty()) "empty_list" else "older_updatedAt"
                            com.example.data.AppLogger.warn(
                                RemoteServerCatalog.LOG_TAG_SERVER_CATALOG,
                                "Rollback detected ($rollbackReason) from ${catalog.sourceLabel}: remote updatedAt=${catalog.updatedAt.ifBlank { "none" }} (${catalog.bypassServers.size}) vs local updatedAt=${prevState.remoteCatalogUpdatedAt.orEmpty().ifBlank { "none" }} (${prevState.remoteBypassServers.size}); keeping local catalog"
                            )
                        } else {
                            val prevList = prevState.remoteBypassServers.ifEmpty { getBypassServers() }
                            val prevByKey = prevList.associateBy { it.addressPortKey.lowercase(java.util.Locale.ROOT) }
                            val newByKey = catalog.bypassServers.associateBy { it.addressPortKey.lowercase(java.util.Locale.ROOT) }

                            var added = 0
                            var changed = 0
                            for ((key, nextSrv) in newByKey) {
                                val oldSrv = prevByKey[key]
                                if (oldSrv == null) {
                                    added++
                                } else if (oldSrv.name != nextSrv.name ||
                                    oldSrv.description != nextSrv.description ||
                                    oldSrv.countryCode != nextSrv.countryCode ||
                                    oldSrv.azureEndpoint != nextSrv.azureEndpoint
                                ) {
                                    changed++
                                }
                            }
                            var removed = 0
                            for (oldKey in prevByKey.keys) {
                                if (oldKey !in newByKey) removed++
                            }

                            val totalBypass = catalog.bypassServers.size.takeIf { it > 0 } ?: getBypassServers().size
                            computedDiff = ServerCatalogSyncDiff(
                                totalCount = totalBypass,
                                addedCount = added,
                                changedCount = changed,
                                removedCount = removed,
                                syncedAtMs = syncedAtNow,
                                sourceLabel = catalog.sourceLabel
                            )

                            cachedRemoteProxySources = catalog.proxySources.ifEmpty { RemoteServerCatalog.DEFAULT_PROXY_SOURCES }
                            if (ctx != null) {
                                RemoteServerCatalog.saveCachedCatalog(ctx, rawJson, catalog.sourceLabel)
                            }
                            _state.value = prevState.copy(
                                remoteBypassServers = catalog.bypassServers,
                                remoteProxySeeds = catalog.proxyServers,
                                remoteCatalogSourceLabel = catalog.sourceLabel,
                                remoteCatalogOrigin = CatalogDataOrigin.GITHUB,
                                remoteCatalogUpdatedAt = catalog.updatedAt.takeIf { it.isNotBlank() } ?: prevState.remoteCatalogUpdatedAt,
                                lastRemoteCatalogSyncMs = syncedAtNow,
                                lastCatalogSyncDiff = computedDiff,
                                isSyncingRemoteCatalog = false
                            )
                            com.example.data.AppLogger.success(
                                "VPN_CATALOG",
                                "GitHub sync (${catalog.sourceLabel}): total=$totalBypass (+$added, ~$changed, -$removed) proxySeed=${catalog.proxyServers.size} updatedAt=${catalog.updatedAt.ifBlank { "-" }}"
                            )
                        }
                        if (userInitiated && ctx != null) {
                            if (computedDiff.hasChanges) {
                                com.example.ui.components.NoticeCenter.success(
                                    ctx.getString(
                                        com.example.R.string.notice_catalog_sync_diff,
                                        computedDiff.addedCount,
                                        computedDiff.changedCount,
                                        computedDiff.removedCount,
                                        computedDiff.totalCount
                                    )
                                )
                            } else {
                                val stamp = RemoteServerCatalog.formatUpdatedAtForDisplay(
                                    _state.value.remoteCatalogUpdatedAt,
                                    _state.value.lastRemoteCatalogSyncMs
                                ) ?: ctx.getString(com.example.R.string.server_catalog_default_list)
                                com.example.ui.components.NoticeCenter.info(
                                    ctx.getString(
                                        com.example.R.string.notice_catalog_sync_up_to_date,
                                        computedDiff.totalCount,
                                        stamp
                                    )
                                )
                            }
                        }
                    }
                    is CatalogFetchResult.Failure -> {
                        // Giữ nguyên danh sách đang có, tuyệt đối không xóa
                        _state.value = _state.value.copy(isSyncingRemoteCatalog = false)
                        com.example.data.AppLogger.warn(
                            "VPN_CATALOG",
                            "Catalog sync failed after retry (reason=${finalRes.reason}, manual=$userInitiated); keeping existing list"
                        )
                        if (userInitiated && ctx != null) {
                            val errResId = if (finalRes.reason == CatalogFetchFailureReason.NO_NETWORK) {
                                com.example.R.string.notice_catalog_sync_no_network
                            } else {
                                com.example.R.string.notice_catalog_sync_failed
                            }
                            com.example.ui.components.NoticeCenter.error(ctx.getString(errResId))
                        }
                    }
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                _state.value = _state.value.copy(isSyncingRemoteCatalog = false)
                throw ce
            } catch (e: Exception) {
                Log.w(TAG, "syncRemoteCatalogIfNeeded failed", e)
                _state.value = _state.value.copy(isSyncingRemoteCatalog = false)
                if (userInitiated && ctx != null) {
                    com.example.ui.components.NoticeCenter.error(
                        ctx.getString(com.example.R.string.notice_catalog_sync_failed)
                    )
                }
            }
        }
    }

    /**
     * Tự động quét và xác minh bắt tay **Proxy thật** (HTTP CONNECT / SOCKS5 tới Xbox) rồi lưu riêng vào máy:
     * - Tuyệt đối không lấy máy chủ Bypass hay VPNGate OpenVPN giả danh proxy.
     * - Khi chạy tự động (`force = false`): chỉ chạy khi Wi-Fi (hoặc được bật di động), chu kỳ 60 phút.
     * - Khi người dùng bấm quét hoặc vừa chuyển sang Proxy khi chưa có proxy nào (`force = true`): chạy ngay lập tức.
     */
    fun autoSyncPublicProxiesIfNeeded(
        context: Context? = null,
        countryFilter: String = "ALL",
        force: Boolean = false
    ) {
        // Ứng dụng hiện chạy duy nhất chế độ Smart Bypass; không quét proxy công cộng.
        return
    }

    @Suppress("unused")
    private fun legacyAutoSyncPublicProxiesDisabled(
        context: Context? = null,
        countryFilter: String = "ALL",
        force: Boolean = false
    ) {
        if (isInGameStreamActive) return
        val now = System.currentTimeMillis()
        val currentState = _state.value
        if (currentState.isAutoSyncingLiveProxies) return
        if (!force) {
            val allowCellular = try {
                com.example.data.SettingsRepository.config.value.allowCellularLiveProxySync
            } catch (_: Exception) {
                false
            }
            if (!isWifiConnected(context) && !allowCellular) {
                return
            }
            if (currentState.lastAutoSyncTimestampMs > 0L &&
                (now - currentState.lastAutoSyncTimestampMs) < AUTO_SYNC_LIVE_INTERVAL_MS &&
                currentState.liveVerifiedServers.isNotEmpty()
            ) {
                return
            }
        }

        autoSyncLiveJob?.cancel()
        _state.value = _state.value.copy(isAutoSyncingLiveProxies = true)

        autoSyncLiveJob = scope.launch(Dispatchers.IO) {
            try {
                // Nếu chưa đồng bộ catalog GitHub, thử tải nhanh trước để có nguồn & seed Proxy mới nhất
                if (_state.value.remoteProxySeeds.isEmpty() && _state.value.lastRemoteCatalogSyncMs == 0L) {
                    val fetched = RemoteServerCatalog.fetchFromGitHub(timeoutMs = 2800)
                    if (fetched != null) {
                        val (rawJson, catalog) = fetched
                        val prevState = _state.value
                        val keepExisting = RemoteServerCatalog.shouldKeepExistingOverIncoming(
                            existingUpdatedAtIso = prevState.remoteCatalogUpdatedAt,
                            incomingUpdatedAtIso = catalog.updatedAt,
                            existingCount = prevState.remoteBypassServers.size,
                            incomingCount = catalog.bypassServers.size
                        )
                        if (keepExisting) {
                            com.example.data.AppLogger.warn(
                                RemoteServerCatalog.LOG_TAG_SERVER_CATALOG,
                                "Quick sync skipped rollback from ${catalog.sourceLabel} (updatedAt=${catalog.updatedAt.ifBlank { "none" }})"
                            )
                        } else {
                            cachedRemoteProxySources = catalog.proxySources.ifEmpty { RemoteServerCatalog.DEFAULT_PROXY_SOURCES }
                            (context ?: appContext)?.let { RemoteServerCatalog.saveCachedCatalog(it, rawJson, catalog.sourceLabel) }
                            _state.value = prevState.copy(
                                remoteBypassServers = catalog.bypassServers,
                                remoteProxySeeds = catalog.proxyServers,
                                remoteCatalogSourceLabel = catalog.sourceLabel,
                                remoteCatalogOrigin = CatalogDataOrigin.GITHUB,
                                remoteCatalogUpdatedAt = catalog.updatedAt.takeIf { it.isNotBlank() } ?: prevState.remoteCatalogUpdatedAt,
                                lastRemoteCatalogSyncMs = System.currentTimeMillis()
                            )
                        }
                    }
                }

                val syncResult = LiveProxyFetcher.fetchAndCheckPublicProxies(
                    countryCode = countryFilter,
                    extraSeeds = _state.value.remoteProxySeeds,
                    remoteSources = cachedRemoteProxySources,
                    blockedServerKeys = _state.value.securityBlockedServerKeys
                )
                val customKeys = _state.value.customServers
                    .map { it.addressPortKey.lowercase() }
                    .toSet()
                val bypassKeys = getBypassServers()
                    .map { it.addressPortKey.lowercase() }
                    .toSet()
                val records = _state.value.unlockRecords
                val measurements = _state.value.serverMeasurements
                val blockedKeys = _state.value.securityBlockedServerKeys

                // Giữ lại các Proxy thật cũ đã lưu nếu vẫn hợp lệ và chưa bị chặn bảo mật
                val healthyExistingLive = _state.value.liveVerifiedServers.filter { srv ->
                    val unlockSt = getServerUnlockStatus(srv, records)
                    val meas = measurements[srv.id]
                    val isDead = meas?.status == ServerPingStatus.UNREACHABLE || meas?.status == ServerPingStatus.MEASURED_FALLBACK_ONLY
                    srv.kind == ServerKind.PROXY &&
                        !isServerSecurityBlocked(srv, blockedKeys) &&
                        unlockSt != RegionUnlockStatus.FAILED &&
                        unlockSt != RegionUnlockStatus.WRONG_REGION &&
                        !isDead
                }

                val mergedLive = (syncResult.verifiedServers + healthyExistingLive)
                    .map { it.copy(kind = ServerKind.PROXY) }
                    .filter {
                        val key = it.addressPortKey.lowercase()
                        key !in customKeys && key !in bypassKeys && !isServerSecurityBlocked(it, blockedKeys)
                    }
                    .distinctBy { it.addressPortKey.lowercase() }
                    .sortedWith(
                        compareBy<ServerLocation> { it.lastPingMs ?: Int.MAX_VALUE }
                            .thenByDescending { it.trustScore }
                    )

                if (mergedLive.isNotEmpty()) {
                    preCheckProxiesBatch(mergedLive)
                }

                val totalFilteredErrors = _state.value.autoFilteredOutErrorCount + syncResult.filteredOutErrorCount
                val stNow = _state.value
                val isEnScan = try {
                    com.example.data.SettingsRepository.config.value.isEnglishUI()
                } catch (_: Exception) {
                    false
                }
                val shouldSwitchToVerifiedProxy =
                    stNow.engine == VpnEngine.PROXY_TUNNEL &&
                        (stNow.currentServer.kind != ServerKind.PROXY || isServerSecurityBlocked(stNow.currentServer, blockedKeys)) &&
                        mergedLive.isNotEmpty()
                val nextCurrent = if (shouldSwitchToVerifiedProxy) mergedLive.first() else stNow.currentServer
                if (shouldSwitchToVerifiedProxy) {
                    lastSelectedProxyServer = nextCurrent
                }

                val scanStatusMessage = if (stNow.engine == VpnEngine.PROXY_TUNNEL) {
                    if (mergedLive.isNotEmpty()) {
                        val best = nextCurrent
                        val pingLabel = best.lastPingMs?.let { " • ${it}ms" }.orEmpty()
                        if (isEnScan) {
                            "✓ Found ${mergedLive.size} TLS-verified proxies (${best.name}$pingLabel)"
                        } else {
                            "✓ Tìm thấy ${mergedLive.size} Proxy đạt chuẩn TLS Xbox (${best.name}$pingLabel)"
                        }
                    } else {
                        if (isEnScan) {
                            "Checked ${syncResult.testedCandidateCount} public proxies (${syncResult.sourcesSucceededCount} sources): none passed Xbox TLS speed check. Retry or add custom proxy."
                        } else {
                            "Đã kiểm tra ${syncResult.testedCandidateCount} proxy công cộng (${syncResult.sourcesSucceededCount} nguồn): chưa có proxy nào vượt qua chuẩn TLS Xbox. Hãy thử quét lại hoặc thêm proxy riêng."
                        }
                    }
                } else {
                    stNow.statusMessage
                }

                _state.value = stNow.copy(
                    currentServer = nextCurrent,
                    liveVerifiedServers = mergedLive,
                    isAutoSyncingLiveProxies = false,
                    lastAutoSyncTimestampMs = System.currentTimeMillis(),
                    autoFilteredOutErrorCount = totalFilteredErrors,
                    statusMessage = scanStatusMessage
                )
                persistLiveVerifiedServers(context ?: appContext, mergedLive)

                com.example.data.AppLogger.success(
                    "VPN_AUTO",
                    "Proxy scan done (src=${syncResult.sourcesSucceededCount} tested=${syncResult.testedCandidateCount}): tlsOk=${mergedLive.size} (+${syncResult.verifiedServers.size} drop=${syncResult.filteredOutErrorCount})"
                )

                val shouldAutoConnect = pendingConnectAfterProxyScan &&
                    _state.value.engine == VpnEngine.PROXY_TUNNEL &&
                    mergedLive.isNotEmpty()
                pendingConnectAfterProxyScan = false
                if (shouldAutoConnect) {
                    val connectCtx = context ?: appContext
                    if (connectCtx != null) {
                        connect(connectCtx, nextCurrent)
                    }
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                pendingConnectAfterProxyScan = false
                Log.w(TAG, "autoSyncPublicProxiesIfNeeded failed", e)
                com.example.data.AppLogger.error(
                    "VPN_AUTO",
                    "Proxy scan err: ${com.example.data.AppLogger.shortThrowable(e)}"
                )
            } finally {
                _state.value = _state.value.copy(
                    isAutoSyncingLiveProxies = false,
                    lastAutoSyncTimestampMs = System.currentTimeMillis()
                )
            }
        }
    }

    private fun loadPersistedUnlockRecords(context: Context) {
        try {
            val sp = context.getSharedPreferences("cloudplay_servers", Context.MODE_PRIVATE)
            val jsonStr = sp.getString("unlock_records_json", null) ?: return
            val array = org.json.JSONArray(jsonStr)
            val now = System.currentTimeMillis()
            val map = mutableMapOf<String, ServerUnlockRecord>()
            var hadExpired = false
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val key = obj.optString("serverKey", "")
                if (key.isBlank()) continue
                val statusStr = obj.optString("status", RegionUnlockStatus.UNTESTED.name)
                val status = try {
                    RegionUnlockStatus.valueOf(statusStr)
                } catch (_: Exception) {
                    RegionUnlockStatus.UNTESTED
                }
                val ts = obj.optLong("timestampMs", now)
                val country = obj.optString("detectedCountryCode", "").ifBlank { null }
                val record = ServerUnlockRecord(
                    serverKey = key,
                    status = status,
                    timestampMs = ts,
                    detectedCountryCode = country
                )
                if (record.isExpired(now) ||
                    (status == RegionUnlockStatus.WRONG_REGION && (country == null || country.equals("ALL", ignoreCase = true) || country.equals("CUSTOM", ignoreCase = true)))
                ) {
                    hadExpired = true
                } else {
                    map[key] = record
                }
            }
            _state.value = _state.value.copy(unlockRecords = map)
            if (hadExpired) {
                persistUnlockRecords(context, map)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not load persisted unlock records", e)
            com.example.data.AppLogger.error(
                "VPN",
                "Load unlock records err: ${com.example.data.AppLogger.shortThrowable(e)}"
            )
        }
    }

    private fun persistUnlockRecords(context: Context?, records: Map<String, ServerUnlockRecord>) {
        val ctx = context ?: appContext ?: return
        try {
            val sp = ctx.getSharedPreferences("cloudplay_servers", Context.MODE_PRIVATE)
            val array = org.json.JSONArray()
            val now = System.currentTimeMillis()
            for ((_, rec) in records) {
                if (rec.isExpired(now)) continue
                val obj = org.json.JSONObject().apply {
                    put("serverKey", rec.serverKey)
                    put("status", rec.status.name)
                    put("timestampMs", rec.timestampMs)
                    if (rec.detectedCountryCode != null) {
                        put("detectedCountryCode", rec.detectedCountryCode)
                    }
                }
                array.put(obj)
            }
            sp.edit().putString("unlock_records_json", array.toString()).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Could not persist unlock records", e)
            com.example.data.AppLogger.error(
                "VPN",
                "Save unlock records err: ${com.example.data.AppLogger.shortThrowable(e)}"
            )
        }
    }

    fun getServerUnlockStatus(
        server: ServerLocation,
        records: Map<String, ServerUnlockRecord> = _state.value.unlockRecords
    ): RegionUnlockStatus {
        val key = server.addressPortKey
        val rec = records[key]
        if (rec != null) {
            val eff = rec.effectiveStatus()
            if (eff != RegionUnlockStatus.UNTESTED) {
                return eff
            }
        }
        val code = server.countryCode.trim().uppercase()
        if (code.isNotBlank() && !GeoIpDetector.SUPPORTED_COUNTRIES.contains(code)) {
            return RegionUnlockStatus.WRONG_REGION
        }
        return RegionUnlockStatus.UNTESTED
    }

    private fun saveServerUnlockRecord(
        server: ServerLocation,
        status: RegionUnlockStatus,
        detectedCountryCode: String? = null
    ) {
        val key = server.addressPortKey
        val record = ServerUnlockRecord(
            serverKey = key,
            status = status,
            timestampMs = System.currentTimeMillis(),
            detectedCountryCode = detectedCountryCode
        )
        val updated = _state.value.unlockRecords.toMutableMap()
        updated[key] = record
        _state.value = _state.value.copy(unlockRecords = updated)
        persistUnlockRecords(appContext, updated)
    }

    /**
     * 1. KIỂM TRA TRƯỚC (siêu nhanh): khi chọn hoặc cập nhật proxy, kiểm tra ngay tính an toàn của IP
     * và tra cứu quốc gia qua bộ nhớ đệm / bảng nhị phân DB-IP (< 0.1ms) trước khi dùng truy vấn mạng nhẹ (≤ 1.2s).
     */
    fun preCheckProxyRegion(server: ServerLocation) {
        if (GeoIpDetector.isPrivateOrLoopbackIp(server.ip)) {
            saveServerUnlockRecord(server, RegionUnlockStatus.FAILED, server.countryCode)
            return
        }
        val declaredCode = server.countryCode.trim().uppercase()
        if (declaredCode.isNotBlank() && !GeoIpDetector.SUPPORTED_COUNTRIES.contains(declaredCode)) {
            saveServerUnlockRecord(server, RegionUnlockStatus.WRONG_REGION, declaredCode)
            return
        }
        // Kiểm tra tức thì trong bảng nhị phân DB-IP / Seed Table (0ms, không tốn mạng)
        val fastLocalCode = GeoIpDetector.resolveIpCountryCode(server.ip, allowNetworkFallback = false)
        if (fastLocalCode.isNotBlank()) {
            if (!GeoIpDetector.SUPPORTED_COUNTRIES.contains(fastLocalCode)) {
                saveServerUnlockRecord(server, RegionUnlockStatus.WRONG_REGION, fastLocalCode)
            } else if (getServerUnlockStatus(server) == RegionUnlockStatus.WRONG_REGION) {
                saveServerUnlockRecord(server, RegionUnlockStatus.UNTESTED, fastLocalCode)
            }
            return
        }
        if (isInGameStreamActive) return
        scope.launch(Dispatchers.IO) {
            try {
                val detectedCountry = queryIpCountryLight(server.ip)
                if (!detectedCountry.isNullOrBlank()) {
                    val cleanCode = detectedCountry.trim().uppercase()
                    GeoIpDetector.cacheResolvedIpCountry(server.ip, cleanCode)
                    if (!GeoIpDetector.SUPPORTED_COUNTRIES.contains(cleanCode)) {
                        saveServerUnlockRecord(server, RegionUnlockStatus.WRONG_REGION, cleanCode)
                    } else {
                        val existing = getServerUnlockStatus(server)
                        if (existing == RegionUnlockStatus.WRONG_REGION) {
                            saveServerUnlockRecord(server, RegionUnlockStatus.UNTESTED, cleanCode)
                        }
                    }
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (_: Exception) {
            }
        }
    }

    fun preCheckProxiesBatch(servers: List<ServerLocation>) {
        if (isInGameStreamActive || servers.isEmpty()) return
        val needsRemoteCheck = mutableListOf<ServerLocation>()
        servers.forEach { server ->
            if (GeoIpDetector.isPrivateOrLoopbackIp(server.ip)) {
                saveServerUnlockRecord(server, RegionUnlockStatus.FAILED, server.countryCode)
                return@forEach
            }
            val declaredCode = server.countryCode.trim().uppercase()
            if (declaredCode.isNotBlank() && !GeoIpDetector.SUPPORTED_COUNTRIES.contains(declaredCode)) {
                saveServerUnlockRecord(server, RegionUnlockStatus.WRONG_REGION, declaredCode)
                return@forEach
            }
            val localCode = GeoIpDetector.resolveIpCountryCode(server.ip, allowNetworkFallback = false)
            if (localCode.isNotBlank()) {
                if (!GeoIpDetector.SUPPORTED_COUNTRIES.contains(localCode)) {
                    saveServerUnlockRecord(server, RegionUnlockStatus.WRONG_REGION, localCode)
                }
            } else if (getServerUnlockStatus(server) == RegionUnlockStatus.UNTESTED) {
                needsRemoteCheck.add(server)
            }
        }
        if (needsRemoteCheck.isEmpty() || isInGameStreamActive) return
        scope.launch(Dispatchers.IO) {
            needsRemoteCheck.take(8).map { server ->
                async {
                    if (isInGameStreamActive) return@async
                    val detectedCountry = queryIpCountryLight(server.ip)
                    if (!detectedCountry.isNullOrBlank()) {
                        val cleanCode = detectedCountry.trim().uppercase()
                        GeoIpDetector.cacheResolvedIpCountry(server.ip, cleanCode)
                        if (!GeoIpDetector.SUPPORTED_COUNTRIES.contains(cleanCode)) {
                            saveServerUnlockRecord(server, RegionUnlockStatus.WRONG_REGION, cleanCode)
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private fun queryIpCountryLight(ip: String): String? {
        val cleanIp = ip.trim()
        if (cleanIp.isBlank() || GeoIpDetector.isPrivateOrLoopbackIp(cleanIp)) return null
        val cachedOrLocal = GeoIpDetector.resolveIpCountryCode(cleanIp, allowNetworkFallback = false)
        if (cachedOrLocal.isNotBlank()) return cachedOrLocal
        return try {
            val url = java.net.URL("https://api.country.is/$cleanIp")
            val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 1200
                readTimeout = 1200
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            if (conn.responseCode == 200) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val json = org.json.JSONObject(body)
                json.optString("country", "").ifBlank { null }?.also { cc ->
                    GeoIpDetector.cacheResolvedIpCountry(cleanIp, cc)
                }
            } else {
                conn.disconnect()
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    @Volatile
    private var lastUnlockFailServerKey: String = ""

    @Volatile
    private var consecutiveUnlockFailCount: Int = 0

    @Volatile
    private var sessionAutoUnlockSwitchCount: Int = 0

    @Volatile
    private var isBrowserLaunchingOrPlaying: Boolean = false

    private var unlockAutoSwitchCountdownJob: Job? = null

    private const val MAX_SESSION_AUTO_UNLOCK_SWITCHES = 1
    private const val AUTO_UNLOCK_SWITCH_COUNTDOWN_SECONDS = 3

    fun resetSessionAutoUnlockBudget(reason: String) {
        cancelPendingUnlockAutoSwitch(reason = "budget-reset:$reason", consumeBudget = false)
        val prev = sessionAutoUnlockSwitchCount
        sessionAutoUnlockSwitchCount = 0
        lastUnlockFailServerKey = ""
        consecutiveUnlockFailCount = 0
        if (prev > 0) {
            com.example.data.AppLogger.info("UNLOCK", "Reset session auto-switch budget ($prev -> 0, reason=$reason)")
        }
    }

    fun setBrowserLaunchingOrPlaying(active: Boolean) {
        isBrowserLaunchingOrPlaying = active
        if (active && unlockAutoSwitchCountdownJob?.isActive == true) {
            cancelPendingUnlockAutoSwitch(reason = "user-launching-game", consumeBudget = false)
        }
    }

    fun cancelPendingUnlockAutoSwitch(reason: String, consumeBudget: Boolean = false) {
        val hadPending = unlockAutoSwitchCountdownJob?.isActive == true ||
            _state.value.unlockFailPendingAutoSwitchServer != null ||
            _state.value.unlockFailCountdownSeconds != null
        unlockAutoSwitchCountdownJob?.cancel()
        unlockAutoSwitchCountdownJob = null
        if (consumeBudget && sessionAutoUnlockSwitchCount < MAX_SESSION_AUTO_UNLOCK_SWITCHES) {
            sessionAutoUnlockSwitchCount = MAX_SESSION_AUTO_UNLOCK_SWITCHES
        }
        if (hadPending) {
            com.example.data.AppLogger.info(
                "UNLOCK",
                "Cancel auto-switch countdown (reason=$reason consumeBudget=$consumeBudget used=$sessionAutoUnlockSwitchCount/$MAX_SESSION_AUTO_UNLOCK_SWITCHES)"
            )
            _state.value = _state.value.copy(
                unlockFailPendingAutoSwitchServer = null,
                unlockFailPendingAutoSwitchPingMs = null,
                unlockFailCountdownSeconds = null
            )
        }
    }

    private fun subnetPrefix24(ip: String): String {
        val parts = ip.trim().split('.')
        return if (parts.size == 4) "${parts[0]}.${parts[1]}.${parts[2]}" else ip.trim()
    }

    private fun defaultCityForCountry(countryCode: String): String {
        return when (countryCode.trim().uppercase(java.util.Locale.ROOT)) {
            "JP" -> "Tokyo"
            "KR" -> "Seoul"
            "US" -> "San Jose"
            "CA" -> "Toronto"
            "AU" -> "Sydney"
            "NZ" -> "Auckland"
            "GB" -> "London"
            "IE" -> "Dublin"
            "DE" -> "Frankfurt"
            "FR" -> "Paris"
            "NL" -> "Amsterdam"
            "BR" -> "São Paulo"
            "MX" -> "Mexico City"
            "SE" -> "Stockholm"
            "PL" -> "Warsaw"
            "ES" -> "Madrid"
            "IT" -> "Milan"
            else -> GeoIpDetector.getCountryDisplayName(countryCode, isEn = true)
        }
    }

    private suspend fun findBestMeasuredAlternativeServer(
        failedServer: ServerLocation
    ): Pair<ServerLocation, Int>? = withContext(Dispatchers.IO) {
        val records = _state.value.unlockRecords
        val all = getAllServers()
        val eligible = all.filter {
            !it.addressPortKey.equals(failedServer.addressPortKey, ignoreCase = true) &&
                getServerUnlockStatus(it, records) != RegionUnlockStatus.FAILED &&
                getServerUnlockStatus(it, records) != RegionUnlockStatus.WRONG_REGION
        }
        val distanceLimited = filterServersWithinDistanceLimit(
            servers = eligible,
            geo = _state.value.detectedGeoIp,
            allowTimezoneFallback = true
        )
        val failedSubnet = subnetPrefix24(failedServer.ip)
        val diversePool = distanceLimited.filter { subnetPrefix24(it.ip) != failedSubnet }
            .ifEmpty { distanceLimited }
        val currentPings = _state.value.serverPings
        val currentMeas = _state.value.serverMeasurements

        val alreadyMeasured = diversePool.filter { srv ->
            val p = currentPings[srv.id]
            val m = currentMeas[srv.id]
            p != null && p > 0 && (m == null || m.isReachableAnyPort)
        }
        if (alreadyMeasured.isNotEmpty()) {
            val best = sortServersByUnlockAndPing(alreadyMeasured, currentPings, records).firstOrNull()
            if (best != null) {
                val pingVal = currentPings[best.id]
                if (pingVal != null) return@withContext best to pingVal
            }
        }

        // Nếu chưa có máy chủ khác dải /24 nào đã đo thật, đo song song nhanh 4 ứng viên đa dạng dải mạng
        val seenSubnets = HashSet<String>()
        val probeTargets = sortServersByUnlockAndPing(diversePool, currentPings, records)
            .filter { seenSubnets.add(subnetPrefix24(it.ip)) }
            .take(4)
            .ifEmpty { sortServersByUnlockAndPing(distanceLimited, currentPings, records).take(4) }
        if (probeTargets.isEmpty()) return@withContext null
        val gen = measurementGeneration.get()
        val batchMap = HashMap<String, EndpointPingMeasurement>()
        probeTargets.map { srv ->
            async {
                val m = PingTester.measureServerEndpoint(srv, timeoutMs = 650, useCache = true)
                synchronized(batchMap) {
                    batchMap[srv.id] = m
                }
            }
        }.awaitAll()
        recordBatchMeasurementsIfCurrentGeneration(gen, batchMap)
        val updatedPings = _state.value.serverPings
        val newlyMeasured = probeTargets.filter { srv ->
            val m = batchMap[srv.id]
            m != null && m.isReachableAnyPort && updatedPings[srv.id] != null
        }
        val bestProbed = sortServersByUnlockAndPing(newlyMeasured, updatedPings, _state.value.unlockRecords).firstOrNull()
            ?: return@withContext null
        val bestPing = updatedPings[bestProbed.id] ?: return@withContext null
        bestProbed to bestPing
    }

    /**
     * 2. HỌC TỪ THỰC TẾ: nhận tín hiệu UNLOCK_OK hoặc UNLOCK_FAIL từ XboxBridge
     * Lưu kết quả theo từng máy chủ (khóa theo địa chỉ + cổng), kèm thời điểm.
     * Chỉ đánh dấu FAILED và xóa khỏi danh sách đã kiểm chứng khi chắc chắn lỗi do máy chủ (không phải NEW_UI / tài khoản / thị trường).
     */
    fun onUnlockSignalReceived(
        signal: String,
        source: String = "",
        pageHost: String = "",
        uiHint: String = "",
        hasAuthHeader: Boolean? = null
    ) {
        val currentServer = _state.value.currentServer
        val cfg = com.example.data.SettingsRepository.config.value
        val isEn = cfg.isEnglishUI()
        when (signal.trim().uppercase()) {
            "UNLOCK_OK" -> {
                cancelPendingUnlockAutoSwitch(reason = "unlock-ok", consumeBudget = false)
                lastUnlockFailServerKey = ""
                consecutiveUnlockFailCount = 0
                com.example.data.AppLogger.success("UNLOCK", "Region unlocked: ${currentServer.name} (${currentServer.countryCode})")
                saveServerUnlockRecord(currentServer, RegionUnlockStatus.UNLOCKED, currentServer.countryCode)
                _state.value = _state.value.copy(
                    unlockFailPromptServer = null,
                    unlockFailSuggestedServer = null,
                    unlockFailSuggestedPingMs = null,
                    unlockFailConsecutiveCount = 0,
                    unlockFailAutoSwitchedFromServer = null,
                    unlockFailPendingAutoSwitchServer = null,
                    unlockFailPendingAutoSwitchPingMs = null,
                    unlockFailCountdownSeconds = null,
                    unlockFailLikelyNonServerCause = false,
                    isBypassActiveInBrowser = true,
                    statusMessage = if (isEn) {
                        "✓ Region unlocked successfully: ${currentServer.name} ${currentServer.flag}"
                    } else {
                        "✓ Đã mở khóa vùng thành công: ${currentServer.name} ${currentServer.flag}"
                    }
                )
            }
            "UNLOCK_FAIL" -> {
                val srvKey = currentServer.addressPortKey.lowercase()
                val count = if (srvKey == lastUnlockFailServerKey) {
                    consecutiveUnlockFailCount + 1
                } else {
                    lastUnlockFailServerKey = srvKey
                    1
                }
                consecutiveUnlockFailCount = count

                val isNewUiContext = cfg.xboxWebUiMode == com.example.data.XboxWebUiMode.NEW_UI ||
                    pageHost.equals("play.xbox.com", ignoreCase = true) ||
                    uiHint.equals("NEW_UI", ignoreCase = true)
                val isUnauthenticated403 = source.equals("LOGIN_HTTP_403", ignoreCase = true) && hasAuthHeader == false
                val isBypassCurrentlyOn = _state.value.mode == NetworkMode.VPN_JAPAN
                val isConfirmedServerFailure = !isNewUiContext && isBypassCurrentlyOn && !isUnauthenticated403
                val autoSwitchToggleOn = cfg.smartVpnEnabled && cfg.autoBypassEnabled
                val isManual = _state.value.userManuallySelectedServer || currentServer.isCustom

                com.example.data.AppLogger.warn(
                    "UNLOCK",
                    "Unlock fail (#$count): srv=${currentServer.name} src=${source.ifBlank { "unknown" }} host=${pageHost.ifBlank { "-" }} ui=${cfg.xboxWebUiMode.name} auth=$hasAuthHeader serverFault=$isConfirmedServerFailure autoToggle=$autoSwitchToggleOn manual=$isManual used=$sessionAutoUnlockSwitchCount/$MAX_SESSION_AUTO_UNLOCK_SWITCHES"
                )

                val prunedLive = if (isConfirmedServerFailure) {
                    saveServerUnlockRecord(currentServer, RegionUnlockStatus.FAILED, currentServer.countryCode)
                    val filtered = _state.value.liveVerifiedServers.filterNot {
                        it.addressPortKey.equals(currentServer.addressPortKey, ignoreCase = true)
                    }
                    if (filtered.size != _state.value.liveVerifiedServers.size) {
                        persistLiveVerifiedServers(appContext, filtered)
                    }
                    filtered
                } else {
                    com.example.data.AppLogger.info(
                        "UNLOCK",
                        "Keep server ${currentServer.name} healthy (not marked FAILED): newUi=$isNewUiContext bypassOn=$isBypassCurrentlyOn unauth403=$isUnauthenticated403"
                    )
                    _state.value.liveVerifiedServers
                }

                // Tìm ứng viên gợi ý đo thật sẵn có (chỉ dùng để gợi ý cho người dùng hoặc đếm ngược nếu đủ điều kiện)
                val existingPings = _state.value.serverPings
                val existingMeas = _state.value.serverMeasurements
                val failedSubnet = subnetPrefix24(currentServer.ip)
                val immediateCandidates = filterServersWithinDistanceLimit(
                    servers = getAllServers().filter {
                        !it.addressPortKey.equals(currentServer.addressPortKey, ignoreCase = true) &&
                            getServerUnlockStatus(it, _state.value.unlockRecords) != RegionUnlockStatus.FAILED &&
                            getServerUnlockStatus(it, _state.value.unlockRecords) != RegionUnlockStatus.WRONG_REGION &&
                            existingPings[it.id] != null &&
                            (existingMeas[it.id]?.isReachableAnyPort != false)
                    },
                    geo = _state.value.detectedGeoIp,
                    allowTimezoneFallback = true
                )
                val immediatePool = immediateCandidates.filter { subnetPrefix24(it.ip) != failedSubnet }
                    .ifEmpty { immediateCandidates }
                val immediateSuggested = sortServersByUnlockAndPing(
                    immediatePool,
                    existingPings,
                    _state.value.unlockRecords
                ).firstOrNull()
                val immediatePing = immediateSuggested?.let { existingPings[it.id] }

                _state.value = _state.value.copy(
                    liveVerifiedServers = prunedLive,
                    unlockFailPromptServer = currentServer,
                    unlockFailSuggestedServer = immediateSuggested,
                    unlockFailSuggestedPingMs = immediatePing,
                    unlockFailConsecutiveCount = count,
                    unlockFailAutoSwitchedFromServer = null,
                    unlockFailLikelyNonServerCause = !isConfirmedServerFailure,
                    statusMessage = if (isEn) {
                        "! Region unlock failed — choose Retry or Switch Server."
                    } else {
                        "! Chưa mở khóa được vùng — chọn Thử lại hoặc Đổi máy chủ."
                    }
                )

                scope.launch {
                    val measuredPair = findBestMeasuredAlternativeServer(currentServer)
                    val suggestedSrv = measuredPair?.first
                    val suggestedPing = measuredPair?.second

                    // Cập nhật máy chủ gợi ý cho banner nhắc khe B (nếu vẫn đang ở cùng sự kiện lỗi)
                    if (_state.value.unlockFailPromptServer?.addressPortKey == currentServer.addressPortKey) {
                        _state.value = _state.value.copy(
                            unlockFailSuggestedServer = suggestedSrv ?: _state.value.unlockFailSuggestedServer,
                            unlockFailSuggestedPingMs = suggestedPing ?: _state.value.unlockFailSuggestedPingMs,
                            unlockFailConsecutiveCount = count
                        )
                    }

                    // Kiểm tra chặt chẽ mọi điều kiện trước khi cho phép đếm ngược tự thử (tối đa 1 lần/phiên)
                    val latestCfg = com.example.data.SettingsRepository.config.value
                    val latestAutoOn = latestCfg.smartVpnEnabled && latestCfg.autoBypassEnabled
                    val latestManual = _state.value.userManuallySelectedServer || currentServer.isCustom
                    val skipReason = when {
                        !isConfirmedServerFailure -> "non-server-or-new-ui"
                        !latestAutoOn -> "auto-toggle-off"
                        latestManual -> "manual-server"
                        isBrowserLaunchingOrPlaying -> "user-launching-or-playing"
                        sessionAutoUnlockSwitchCount >= MAX_SESSION_AUTO_UNLOCK_SWITCHES ->
                            "budget-exhausted($sessionAutoUnlockSwitchCount/$MAX_SESSION_AUTO_UNLOCK_SWITCHES)"
                        unlockAutoSwitchCountdownJob?.isActive == true -> "countdown-already-active"
                        suggestedSrv == null || suggestedPing == null -> "no-measured-alternative"
                        _state.value.currentServer.addressPortKey != currentServer.addressPortKey -> "server-already-changed"
                        else -> null
                    }

                    if (skipReason != null) {
                        com.example.data.AppLogger.info(
                            "UNLOCK",
                            "Auto-switch skipped (reason=$skipReason, srv=${currentServer.name}, suggested=${suggestedSrv?.name ?: "none"})"
                        )
                        return@launch
                    }

                    val targetSrv = suggestedSrv!!
                    val targetPing = suggestedPing!!
                    val attemptNo = sessionAutoUnlockSwitchCount + 1
                    com.example.data.AppLogger.info(
                        "UNLOCK",
                        "Schedule auto-switch countdown (${AUTO_UNLOCK_SWITCH_COUNTDOWN_SECONDS}s, attempt $attemptNo/$MAX_SESSION_AUTO_UNLOCK_SWITCHES): ${currentServer.name} -> ${targetSrv.name} (${targetPing}ms)"
                    )

                    unlockAutoSwitchCountdownJob?.cancel()
                    unlockAutoSwitchCountdownJob = scope.launch {
                        try {
                            for (sec in AUTO_UNLOCK_SWITCH_COUNTDOWN_SECONDS downTo 1) {
                                val tickCfg = com.example.data.SettingsRepository.config.value
                                if (!tickCfg.smartVpnEnabled || !tickCfg.autoBypassEnabled ||
                                    _state.value.userManuallySelectedServer ||
                                    isBrowserLaunchingOrPlaying ||
                                    _state.value.currentServer.addressPortKey != currentServer.addressPortKey
                                ) {
                                    com.example.data.AppLogger.info("UNLOCK", "Abort countdown mid-way (guard changed at ${sec}s)")
                                    _state.value = _state.value.copy(
                                        unlockFailPendingAutoSwitchServer = null,
                                        unlockFailPendingAutoSwitchPingMs = null,
                                        unlockFailCountdownSeconds = null
                                    )
                                    return@launch
                                }
                                _state.value = _state.value.copy(
                                    unlockFailPendingAutoSwitchServer = targetSrv,
                                    unlockFailPendingAutoSwitchPingMs = targetPing,
                                    unlockFailCountdownSeconds = sec
                                )
                                delay(1000L)
                            }

                            val finalCfg = com.example.data.SettingsRepository.config.value
                            if (!finalCfg.smartVpnEnabled || !finalCfg.autoBypassEnabled ||
                                _state.value.userManuallySelectedServer ||
                                isBrowserLaunchingOrPlaying ||
                                sessionAutoUnlockSwitchCount >= MAX_SESSION_AUTO_UNLOCK_SWITCHES ||
                                _state.value.currentServer.addressPortKey != currentServer.addressPortKey
                            ) {
                                com.example.data.AppLogger.info("UNLOCK", "Abort auto-switch at 0s (guard changed)")
                                _state.value = _state.value.copy(
                                    unlockFailPendingAutoSwitchServer = null,
                                    unlockFailPendingAutoSwitchPingMs = null,
                                    unlockFailCountdownSeconds = null
                                )
                                return@launch
                            }

                            sessionAutoUnlockSwitchCount++
                            com.example.data.AppLogger.info(
                                "UNLOCK",
                                "Execute auto-switch ($sessionAutoUnlockSwitchCount/$MAX_SESSION_AUTO_UNLOCK_SWITCHES): ${currentServer.name} -> ${targetSrv.name} (${targetSrv.ip}:${targetSrv.port} ${targetPing}ms)"
                            )
                            lastUnlockFailServerKey = ""
                            consecutiveUnlockFailCount = 0
                            selectServer(targetSrv, appContext, isManualSelection = false)
                            _state.value = _state.value.copy(
                                unlockFailPromptServer = currentServer,
                                unlockFailSuggestedServer = targetSrv,
                                unlockFailSuggestedPingMs = targetPing,
                                unlockFailConsecutiveCount = count,
                                unlockFailAutoSwitchedFromServer = currentServer,
                                unlockFailPendingAutoSwitchServer = null,
                                unlockFailPendingAutoSwitchPingMs = null,
                                unlockFailCountdownSeconds = null,
                                unlockFailLikelyNonServerCause = false
                            )
                        } finally {
                            unlockAutoSwitchCountdownJob = null
                        }
                    }
                }
            }
        }
    }

    fun dismissUnlockFailPrompt() {
        cancelPendingUnlockAutoSwitch(reason = "user-dismiss-prompt", consumeBudget = false)
        _state.value = _state.value.copy(
            unlockFailPromptServer = null,
            unlockFailSuggestedServer = null,
            unlockFailSuggestedPingMs = null,
            unlockFailAutoSwitchedFromServer = null,
            unlockFailPendingAutoSwitchServer = null,
            unlockFailPendingAutoSwitchPingMs = null,
            unlockFailCountdownSeconds = null,
            unlockFailLikelyNonServerCause = false
        )
    }

    // ==================== HẰNG SỐ CHẤM ĐIỂM & CHỌN MÁY CHỦ (MỤC 4, 5, 6) ====================
    /** Khi bật Tự động tắt VPN (`autoBypassEnabled = true`): RTT lịch sử phiên chơi trực tiếp chiếm 75% */
    const val WEIGHT_SESSION_RTT_AUTO_BYPASS = 0.75
    /** Khi bật Tự động tắt VPN (`autoBypassEnabled = true`): RTT mở khóa qua VPN chiếm 25% (và là thành phần chính 100% khi vùng chưa có lịch sử) */
    const val WEIGHT_UNLOCK_RTT_AUTO_BYPASS = 0.25
    /** Khi giữ kết nối VPN suốt lúc chơi (`autoBypassEnabled = false`): RTT qua VPN chiếm 75% */
    const val WEIGHT_VPN_RTT_KEEP_TUNNEL = 0.75
    /** Khi giữ kết nối VPN suốt lúc chơi (`autoBypassEnabled = false`): RTT lịch sử phiên chơi chiếm 25% */
    const val WEIGHT_SESSION_RTT_KEEP_TUNNEL = 0.25

    /** Điểm phạt (tương đương ms) cho mỗi 1 lần đứng hình/phút (`freezeCount / durationMinutes`) */
    const val PENALTY_PER_FREEZE_PER_MIN = 35.0
    /** Điểm phạt (tương đương ms) cho mỗi 1% khung hình bị rớt (`(framesDropped / framesDecoded) * 100`) */
    const val PENALTY_PER_PERCENT_FRAME_DROP = 8.0
    /** Điểm phạt nặng khi máy chủ bị `RegionUnlockStatus.FAILED` hoặc `RegionUnlockStatus.WRONG_REGION` */
    const val PENALTY_UNLOCK_FAILED_OR_WRONG_REGION = 10000.0
    /** Điểm phạt nặng khi máy chủ không phản hồi (`ServerPingStatus.UNREACHABLE`) */
    const val PENALTY_PING_UNREACHABLE = 15000.0
    /** Điểm phạt khi máy chủ chỉ mở cổng phụ (:443/:80) mà đóng cổng proxy chính (`ServerPingStatus.MEASURED_FALLBACK_ONLY`) */
    const val PENALTY_PING_FALLBACK_PORT_ONLY = 1500.0
    /** Điểm phạt khi độ trễ cổng chính dao động mạnh (`measurement.isUnstable == true`) */
    const val PENALTY_PING_UNSTABLE = 45.0
    /** Điểm phạt khi máy chủ chưa từng đo được RTT cổng chính (tránh lấy lịch sử vùng làm máy chủ chưa đo/đã chết thắng máy chủ đo thật đang sống) */
    const val PENALTY_PING_UNMEASURED = 600.0
    /** Điểm phạt nhẹ khi máy chủ chưa xác minh mở khóa (`RegionUnlockStatus.UNTESTED`) so với `RegionUnlockStatus.UNLOCKED` */
    const val PENALTY_UNLOCK_UNTESTED = 12.0

    /** Hệ số ước tính ban đầu theo khoảng cách địa lý (ms/km) — CHỈ dùng khi chưa có cả RTT đo thật lẫn lịch sử phiên chơi */
    const val DISTANCE_INITIAL_ESTIMATE_MS_PER_KM = 0.022
    /** Hệ số phân định cực nhỏ theo khoảng cách địa lý khi hai máy chủ có điểm số ngang nhau */
    const val DISTANCE_TIE_BREAKER_PER_KM = 0.001

    /** Ngưỡng chống nhảy máy chủ (Hysteresis): ứng viên mới phải cải thiện điểm số tối thiểu 15% */
    const val HYSTERESIS_MIN_IMPROVEMENT_RATIO = 0.15
    /** Ngưỡng chống nhảy máy chủ (Hysteresis): ứng viên mới phải cải thiện tối thiểu 10ms (điểm tương đương ms) */
    const val HYSTERESIS_MIN_DELTA_SCORE_MS = 10.0
    /** Thời hạn lưu kết quả tự chọn máy chủ: 6 giờ */
    const val AUTO_SELECT_CACHE_TTL_MS = 6L * 60L * 60L * 1000L

    private const val PREF_USER_MANUALLY_SELECTED = "user_manually_selected_server"
    private const val PREF_LAST_AUTO_SELECT_TS = "last_auto_select_timestamp_ms"
    private const val PREF_LAST_AUTO_SELECT_NET_TYPE = "last_auto_select_network_type"
    private const val PREF_LAST_AUTO_SELECT_COUNTRY = "last_auto_select_user_country"
    private const val PREF_SELECTED_VPN_ENGINE = "selected_vpn_engine_v2"
    private const val PREF_PREFERRED_VPN_SUB_ENGINE = "preferred_vpn_sub_engine_v2"
    private const val PREF_SECURITY_BLOCKED_SERVERS = "security_blocked_proxy_keys_v1"

    /** Danh sách tên miền Xbox cốt lõi được phép đi qua Proxy trong app (khi thiết bị hỗ trợ reverse bypass) */
    private val IN_APP_PROXY_XBOX_DOMAINS = listOf(
        "xbox.com",
        "*.xbox.com",
        "*.xboxlive.com",
        "*.xboxservices.com",
        "*.gamepass.com",
        "*.playfabapi.com"
    )

    /** Các tên miền và địa chỉ nội bộ luôn loại trừ khỏi Proxy trong app để bảo vệ đăng nhập và mạng cục bộ */
    private val IN_APP_PROXY_SENSITIVE_BYPASS_RULES = listOf(
        "<local>",
        "localhost",
        "127.0.0.1",
        "[::1]",
        "10.*",
        "192.168.*",
        "172.16.*",
        "172.17.*",
        "172.18.*",
        "172.19.*",
        "172.20.*",
        "172.21.*",
        "172.22.*",
        "172.23.*",
        "172.24.*",
        "172.25.*",
        "172.26.*",
        "172.27.*",
        "172.28.*",
        "172.29.*",
        "172.30.*",
        "172.31.*",
        "login.live.com",
        "*.login.live.com",
        "login.microsoftonline.com",
        "*.login.microsoftonline.com",
        "account.microsoft.com",
        "account.live.com",
        "commerce.microsoft.com",
        "paymentinstruments.mp.microsoft.com",
        "*.msauth.net",
        "*.msftauth.net"
    )

    /** Các tên miền HTTPS tin cậy được phép điều hướng khung chính khi Proxy trong app đang hoạt động */
    private val ALLOWED_IN_APP_PROXY_NAV_DOMAINS = listOf(
        "xbox.com",
        "xboxlive.com",
        "xboxservices.com",
        "gamepass.com",
        "playfabapi.com",
        "live.com",
        "live.net",
        "microsoft.com",
        "microsoftonline.com",
        "msauth.net",
        "msftauth.net",
        "msftidentity.com",
        "microsoftazuread-sso.com",
        "microsoftonline-p.com"
    )

    fun isServerSecurityBlocked(
        server: ServerLocation,
        blockedKeys: Set<String> = _state.value.securityBlockedServerKeys
    ): Boolean {
        return server.addressPortKey.lowercase() in blockedKeys
    }

    fun isInAppProxySecurityGuardActive(): Boolean {
        return false
    }

    /**
     * Kiểm tra URL điều hướng khung chính có nằm trong phạm vi HTTPS tin cậy của ứng dụng hay không.
     * Mọi giao thức ngoài HTTPS (http, file, content, intent, market, tel, sms...) hoặc tên miền lạ đều bị chặn.
     */
    fun isUrlAllowedUnderInAppProxy(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val trimmed = url.trim()
        if (trimmed.equals("about:blank", ignoreCase = true)) return true
        val parsed = runCatching { android.net.Uri.parse(trimmed) }.getOrNull() ?: return false
        val scheme = parsed.scheme?.lowercase() ?: return false
        if (scheme != "https") return false
        val host = parsed.host?.lowercase()?.trimEnd('.') ?: return false
        if (host.isBlank()) return false
        return ALLOWED_IN_APP_PROXY_NAV_DOMAINS.any { domain ->
            host == domain || host.endsWith(".$domain")
        }
    }

    private fun loadPersistedEngineAndSecurityPrefs(context: Context) {
        try {
            // Ứng dụng chạy duy nhất Smart Bypass: tự động di chuyển người dùng nâng cấp từ Proxy/VPN ngoài về SMART_BYPASS
            persistEnginePrefs(VpnEngine.SMART_BYPASS, VpnEngine.SMART_BYPASS)
            _state.value = _state.value.copy(
                engine = VpnEngine.SMART_BYPASS,
                preferredVpnSubEngine = VpnEngine.SMART_BYPASS,
                securityBlockAlert = null
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load persisted engine/security prefs", e)
        }
    }

    private fun persistEnginePrefs(engine: VpnEngine, preferredSub: VpnEngine) {
        val ctx = appContext ?: return
        try {
            ctx.getSharedPreferences("cloudplay_servers", Context.MODE_PRIVATE)
                .edit()
                .putString(PREF_SELECTED_VPN_ENGINE, engine.name)
                .putString(PREF_PREFERRED_VPN_SUB_ENGINE, preferredSub.name)
                .apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist engine prefs", e)
        }
    }

    private fun persistSecurityBlockedKeys(keys: Set<String>) {
        val ctx = appContext ?: return
        try {
            ctx.getSharedPreferences("cloudplay_servers", Context.MODE_PRIVATE)
                .edit()
                .putStringSet(PREF_SECURITY_BLOCKED_SERVERS, HashSet(keys))
                .apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist security blocked keys", e)
        }
    }

    /**
     * Cầu dao bảo mật (Kill-Switch): Khi phát hiện Proxy trong app gây lỗi SSL hoặc cố chuyển hướng/tác động ra ngoài,
     * lập tức ngắt Proxy, dừng dịch vụ, khóa vĩnh viễn máy chủ proxy đó và đưa ứng dụng về chế độ Bypass an toàn.
     */
    fun triggerSecurityKillSwitch(
        context: Context,
        violationType: VpnSecurityViolationType,
        detail: String
    ) {
        val curState = _state.value
        val offendingServer = curState.currentServer
        val serverKey = offendingServer.addressPortKey.lowercase()
        val safeDetail = detail.trim().take(120).ifBlank { "unknown" }

        connectJob?.cancel()
        connectJob = null
        pendingConnectAfterProxyScan = false
        isProxyPausedForExternal = false
        isProxyPausedForBackground = false
        clearWebViewProxy(force = true)
        XboxCloudVpnService.stopVpn(context)

        val updatedBlocked = if (curState.engine == VpnEngine.PROXY_TUNNEL && serverKey.isNotBlank()) {
            curState.securityBlockedServerKeys + serverKey
        } else {
            curState.securityBlockedServerKeys
        }
        persistSecurityBlockedKeys(updatedBlocked)
        persistEnginePrefs(VpnEngine.SMART_BYPASS, curState.preferredVpnSubEngine)

        val safeBypassServer = lastSelectedBypassServer ?: getBypassServers().firstOrNull() ?: DEFAULT_SERVERS.first()
        val nextMode = if (needsVpnToPlay()) NetworkMode.DISCONNECTED else NetworkMode.DIRECT_NETWORK
        val alert = VpnSecurityAlert(
            serverKey = serverKey,
            serverName = offendingServer.name,
            violationType = violationType,
            detail = safeDetail
        )
        _state.value = curState.copy(
            mode = nextMode,
            engine = VpnEngine.SMART_BYPASS,
            currentServer = safeBypassServer,
            isConnecting = false,
            isBypassActiveInBrowser = false,
            securityBlockedServerKeys = updatedBlocked,
            securityBlockAlert = alert,
            lastError = safeDetail
        )
        com.example.data.AppLogger.error(
            "VPN_SECURITY",
            "KILL-SWITCH (${violationType.name}): blocked ${offendingServer.name} ($serverKey) detail=$safeDetail"
        )
    }

    fun dismissSecurityBlockAlert() {
        if (_state.value.securityBlockAlert != null) {
            _state.value = _state.value.copy(securityBlockAlert = null)
        }
    }

    fun unblockSecurityBlockedServer(serverKey: String) {
        val normalized = serverKey.trim().lowercase()
        if (normalized.isBlank()) return
        val cur = _state.value.securityBlockedServerKeys
        if (normalized !in cur) return
        val updated = cur - normalized
        _state.value = _state.value.copy(securityBlockedServerKeys = updated)
        persistSecurityBlockedKeys(updated)
        com.example.data.AppLogger.info("VPN_SECURITY", "Unblocked server $normalized")
    }

    fun getLastSessionPingForServer(
        server: ServerLocation,
        sessions: List<com.example.data.PlaySessionRecord> = com.example.data.SessionHistoryRepository.sessions.value
    ): Int {
        val sameCountryNames = getAllServers()
            .filter { it.countryCode.equals(server.countryCode, ignoreCase = true) }
            .map { it.name }
            .toSet()
        return com.example.data.SessionHistoryRepository.getAverageRttForServerOrRegion(
            serverName = server.name,
            countryCode = server.countryCode,
            sameRegionServerNames = sameCountryNames,
            sessionsList = sessions
        )
    }

    fun getEffectiveServerPing(
        server: ServerLocation,
        engine: VpnEngine = _state.value.engine,
        pingMap: Map<String, Int> = _state.value.serverPings,
        sessions: List<com.example.data.PlaySessionRecord> = com.example.data.SessionHistoryRepository.sessions.value
    ): Int {
        val measured = pingMap[server.id]
        if (measured != null) {
            return measured
        }
        return if (engine == VpnEngine.SMART_BYPASS) {
            getLastSessionPingForServer(server, sessions)
        } else {
            -1
        }
    }

    /**
     * Hàm tính điểm số duy nhất cho máy chủ/vùng (Mục 4):
     * - Điểm càng THẤP càng TỐT (đơn vị tương đương ms).
     * - Thành phần chính là RTT đo thật (trung vị của các mẫu đo từ `EndpointPingMeasurement`) kết hợp với RTT lịch sử phiên chơi:
     *   + Khi bật Tự động tắt VPN (`autoBypassEnabled = true`): 75% RTT lịch sử phiên chơi trực tiếp + 25% RTT mở khóa qua VPN;
     *     nếu vùng chưa có lịch sử phiên chơi thì RTT mở khóa qua VPN là thành phần chính (100%).
     *   + Khi giữ VPN suốt lúc chơi (`autoBypassEnabled = false`): 75% RTT qua VPN + 25% RTT lịch sử phiên chơi (hoặc 100% RTT qua VPN nếu chưa có lịch sử).
     * - Cộng điểm phạt từ lịch sử phiên chơi gần đây (đã tính trọng số thời gian `RECENCY_DECAY_FACTOR = 0.75`):
     *   + Số lần đứng hình/phút (`weightedFreezePerMin * PENALTY_PER_FREEZE_PER_MIN`).
     *   + Tỉ lệ phần trăm rớt khung hình (`weightedFrameDropPercent * PENALTY_PER_PERCENT_FRAME_DROP`).
     * - Cộng điểm phạt trạng thái mở khóa (`RegionUnlockStatus`) và trạng thái cổng (`ServerPingStatus`).
     * - Khoảng cách địa lý CHỈ dùng khi chưa có bất kỳ số đo/lịch sử nào, hoặc làm hệ số phân định cực nhỏ khi điểm số bằng nhau.
     * - Tuyệt đối KHÔNG sử dụng `server.speedMbps`.
     */
    internal fun calculateServerSelectionScore(
        server: ServerLocation,
        measurement: EndpointPingMeasurement?,
        fallbackPingMs: Int?,
        unlockStatus: RegionUnlockStatus,
        sessionStats: com.example.data.SessionHistoryRepository.RegionSessionStats?,
        autoBypassEnabled: Boolean,
        distanceKm: Int?
    ): Double {
        val measuredRttMs = when {
            measurement != null &&
                (measurement.status == ServerPingStatus.MEASURED_PRIMARY ||
                    measurement.status == ServerPingStatus.MEASURED_FALLBACK_ONLY) &&
                measurement.rttMs > 0 -> measurement.rttMs
            fallbackPingMs != null && fallbackPingMs > 0 -> fallbackPingMs
            else -> -1
        }
        val sessionRttMs = if (sessionStats != null && sessionStats.sampleCount > 0 && sessionStats.avgRttMs > 0) {
            sessionStats.avgRttMs
        } else {
            -1
        }

        val hasMeasuredRtt = measuredRttMs > 0
        val hasSessionRtt = sessionRttMs > 0

        val baseRttScore = when {
            hasMeasuredRtt && hasSessionRtt -> {
                if (autoBypassEnabled) {
                    (WEIGHT_SESSION_RTT_AUTO_BYPASS * sessionRttMs.toDouble()) +
                        (WEIGHT_UNLOCK_RTT_AUTO_BYPASS * measuredRttMs.toDouble())
                } else {
                    (WEIGHT_VPN_RTT_KEEP_TUNNEL * measuredRttMs.toDouble()) +
                        (WEIGHT_SESSION_RTT_KEEP_TUNNEL * sessionRttMs.toDouble())
                }
            }
            hasMeasuredRtt -> measuredRttMs.toDouble()
            hasSessionRtt -> sessionRttMs.toDouble()
            else -> {
                // Chưa có cả số đo RTT lẫn lịch sử phiên chơi -> dùng khoảng cách địa lý làm ước tính ban đầu
                val safeDistKm = (distanceKm ?: 4000).coerceAtLeast(100)
                500.0 + (safeDistKm.toDouble() * DISTANCE_INITIAL_ESTIMATE_MS_PER_KM)
            }
        }

        val freezePenalty = if (sessionStats != null && sessionStats.sampleCount > 0) {
            sessionStats.weightedFreezePerMin.coerceAtLeast(0.0) * PENALTY_PER_FREEZE_PER_MIN
        } else {
            0.0
        }

        val frameDropPenalty = if (sessionStats != null && sessionStats.sampleCount > 0) {
            sessionStats.weightedFrameDropPercent.coerceAtLeast(0.0) * PENALTY_PER_PERCENT_FRAME_DROP
        } else {
            0.0
        }

        val unlockPenalty = when (unlockStatus) {
            RegionUnlockStatus.UNLOCKED -> 0.0
            RegionUnlockStatus.UNTESTED -> PENALTY_UNLOCK_UNTESTED
            RegionUnlockStatus.FAILED, RegionUnlockStatus.WRONG_REGION -> PENALTY_UNLOCK_FAILED_OR_WRONG_REGION
        }

        val isExplicitlyUnreachable = measurement?.status == ServerPingStatus.UNREACHABLE ||
            (measurement == null && fallbackPingMs != null && fallbackPingMs < 0)
        val reachabilityPenalty = when {
            isExplicitlyUnreachable -> PENALTY_PING_UNREACHABLE + (if (isDynamicLiveProxy(server)) 2000.0 else 0.0)
            measurement?.status == ServerPingStatus.MEASURED_FALLBACK_ONLY -> PENALTY_PING_FALLBACK_PORT_ONLY
            !hasMeasuredRtt -> PENALTY_PING_UNMEASURED
            measurement?.isUnstable == true -> PENALTY_PING_UNSTABLE
            else -> 0.0
        }

        val securityBlockPenalty = if (isServerSecurityBlocked(server)) 100000.0 else 0.0

        val tieBreaker = ((distanceKm ?: 4000).coerceAtLeast(0).toDouble() * DISTANCE_TIE_BREAKER_PER_KM) +
            (if (isDynamicLiveProxy(server)) 0.5 else 0.0)

        return baseRttScore + freezePenalty + frameDropPenalty + unlockPenalty + reachabilityPenalty + securityBlockPenalty + tieBreaker
    }

    /**
     * Kiểm tra điều kiện tự động chuyển sang máy chủ ứng viên mới (Mục 5):
     * - Bảo vệ lựa chọn thủ công (`userManuallySelected == true`): không bao giờ tự động ghi đè trừ khi người dùng bấm "Chọn tối ưu" (`forcePickBest == true`)
     *   hoặc máy chủ đang chọn bị lỗi mở khóa (`FAILED` / `WRONG_REGION`) hay chết kết nối (`UNREACHABLE`).
     * - Ngưỡng chống nhảy máy chủ (Hysteresis): chỉ tự đổi khi ứng viên mới có điểm số tốt hơn ít nhất 15% VÀ cải thiện ít nhất 10ms.
     */
    internal fun shouldAutoSwitchServer(
        currentServer: ServerLocation,
        candidateServer: ServerLocation,
        currentScore: Double,
        candidateScore: Double,
        currentMeasurement: EndpointPingMeasurement?,
        currentUnlockStatus: RegionUnlockStatus,
        userManuallySelected: Boolean,
        forcePickBest: Boolean
    ): Boolean {
        if (currentServer.id == candidateServer.id) return false
        if (forcePickBest) return true

        val isCurrentFailedOrUnreachable =
            currentUnlockStatus == RegionUnlockStatus.FAILED ||
                currentUnlockStatus == RegionUnlockStatus.WRONG_REGION ||
                currentMeasurement?.status == ServerPingStatus.UNREACHABLE ||
                currentMeasurement?.status == ServerPingStatus.MEASURED_FALLBACK_ONLY

        if (userManuallySelected && !isCurrentFailedOrUnreachable) {
            return false
        }

        if (isCurrentFailedOrUnreachable) {
            return candidateScore < currentScore
        }

        if (currentScore <= 0.0 || candidateScore >= currentScore) return false
        val deltaScoreMs = currentScore - candidateScore
        val improvementRatio = deltaScoreMs / currentScore
        return deltaScoreMs >= HYSTERESIS_MIN_DELTA_SCORE_MS &&
            improvementRatio >= HYSTERESIS_MIN_IMPROVEMENT_RATIO
    }

    /**
     * Tạo chuỗi giải thích lý do chọn máy chủ/vùng hoàn toàn từ số liệu thật (Mục 7):
     * Ví dụ: "Gần: ~3.000 km • đo 76ms • 5 phiên gần nhất" (hoặc bỏ bớt phần chưa có dữ liệu).
     */
    fun buildServerSelectionReasonText(
        server: ServerLocation = _state.value.currentServer,
        isEn: Boolean = com.example.data.SettingsRepository.config.value.isEnglishUI(),
        geo: GeoIpResult? = _state.value.detectedGeoIp,
        measurementsMap: Map<String, EndpointPingMeasurement> = _state.value.serverMeasurements,
        pingMap: Map<String, Int> = _state.value.serverPings,
        sessions: List<com.example.data.PlaySessionRecord> = com.example.data.SessionHistoryRepository.sessions.value
    ): String {
        val parts = mutableListOf<String>()

        val distKm = RegionalProbeTester.getServerDistanceKm(
            server = server,
            geo = geo,
            allowTimezoneFallback = true
        )
        if (distKm != null && distKm > 0) {
            val roundedKm = ((distKm + 50) / 100) * 100
            val formattedKm = if (roundedKm >= 1000) {
                val thousands = roundedKm / 1000
                val hundreds = roundedKm % 1000
                val sep = if (isEn) "," else "."
                String.format(java.util.Locale.US, "%d%s%03d", thousands, sep, hundreds)
            } else {
                roundedKm.toString()
            }
            parts.add(if (isEn) "Near: ~${formattedKm} km" else "Gần: ~${formattedKm} km")
        }

        val meas = measurementsMap[server.id]
        val measuredPing = when {
            meas != null && meas.isPrimaryPortAlive -> meas.rttMs
            else -> pingMap[server.id] ?: -1
        }
        if (measuredPing > 0) {
            parts.add(if (isEn) "measured ${measuredPing}ms" else "đo ${measuredPing}ms")
        }

        val sameCountryNames = getAllServers()
            .filter { it.countryCode.equals(server.countryCode, ignoreCase = true) }
            .map { it.name }
            .toSet()
        val sessionStats = com.example.data.SessionHistoryRepository.getRegionSessionStats(
            serverName = server.name,
            countryCode = server.countryCode,
            sameCountryServerNames = sameCountryNames,
            maxRecentSessions = 5,
            sessionsList = sessions
        )
        if (sessionStats != null && sessionStats.sampleCount > 0) {
            val sessionPart = if (measuredPing <= 0) {
                if (isEn) {
                    "~${sessionStats.avgRttMs}ms • last ${sessionStats.sampleCount} sessions"
                } else {
                    "~${sessionStats.avgRttMs}ms • ${sessionStats.sampleCount} phiên gần nhất"
                }
            } else {
                if (isEn) {
                    "last ${sessionStats.sampleCount} sessions (~${sessionStats.avgRttMs}ms)"
                } else {
                    "${sessionStats.sampleCount} phiên gần nhất (~${sessionStats.avgRttMs}ms)"
                }
            }
            parts.add(sessionPart)
        }

        if (parts.isEmpty()) {
            return if (isEn) "No data yet" else "Chưa có dữ liệu"
        }
        return parts.joinToString(" • ")
    }

    /**
     * Lọc danh sách máy chủ nằm trong giới hạn khoảng cách tự chọn (<= 5.500 km và chênh lệch <= 2.500 km so với vùng gần nhất).
     * Nếu tất cả máy chủ đều vượt giới hạn (ví dụ danh sách chỉ chứa máy chủ của vùng xa do người dùng lọc thủ công), giữ nguyên danh sách.
     */
    fun filterServersWithinDistanceLimit(
        servers: List<ServerLocation>,
        geo: GeoIpResult? = _state.value.detectedGeoIp,
        allowTimezoneFallback: Boolean = true
    ): List<ServerLocation> {
        val withinLimit = servers.filter { srv ->
            RegionalProbeTester.isWithinAutoSelectDistanceLimit(
                server = srv,
                servers = servers,
                geo = geo,
                allowTimezoneFallback = allowTimezoneFallback
            )
        }
        return if (withinLimit.isNotEmpty()) withinLimit else servers
    }

    /**
     * Sắp xếp danh sách máy chủ dựa trên hàm tính điểm thống nhất `calculateServerSelectionScore` (Mục 4):
     * - Kết hợp RTT đo thật, lịch sử phiên chơi (RTT, freezeCount/phút, tỉ lệ framesDropped/framesDecoded có trọng số thời gian),
     *   và trạng thái mở khóa vùng.
     * - Khoảng cách địa lý chỉ đóng vai trò lọc vùng quá xa (> 5.500 km) và làm giá trị ước tính ban đầu khi chưa có số đo.
     */
    fun sortServersByUnlockAndPing(
        servers: List<ServerLocation>,
        pingMap: Map<String, Int> = _state.value.serverPings,
        records: Map<String, ServerUnlockRecord> = _state.value.unlockRecords,
        engine: VpnEngine = _state.value.engine,
        sessions: List<com.example.data.PlaySessionRecord> = com.example.data.SessionHistoryRepository.sessions.value,
        measurementsMap: Map<String, EndpointPingMeasurement> = if (pingMap === _state.value.serverPings) _state.value.serverMeasurements else emptyMap(),
        prioritizeDistanceForAutoBypass: Boolean = com.example.data.SettingsRepository.config.value.autoBypassEnabled,
        geo: GeoIpResult? = _state.value.detectedGeoIp
    ): List<ServerLocation> {
        if (servers.size <= 1) return servers
        val currentGeo = geo
        val namesByCountry = servers
            .groupBy { it.countryCode.trim().uppercase() }
            .mapValues { (_, list) -> list.map { it.name }.toSet() }

        val userCoordsStrict = RegionalProbeTester.resolveUserCoordinatesOrNull(currentGeo)
        val minCountryDistStrict = if (userCoordsStrict != null) {
            RegionalProbeTester.computeMinSupportedCountryDistanceKm(userCoordsStrict.first, userCoordsStrict.second, servers)
        } else {
            null
        }

        val regionStatsByCountry = namesByCountry.keys.associateWith { cc ->
            com.example.data.SessionHistoryRepository.getRegionSessionStats(
                serverName = "",
                countryCode = cc,
                sameCountryServerNames = namesByCountry[cc] ?: emptySet(),
                maxRecentSessions = 5,
                sessionsList = sessions
            )
        }

        val tierByServerId = HashMap<String, Int>(servers.size)
        val withinDistByServerId = HashMap<String, Boolean>(servers.size)
        val scoreByServerId = HashMap<String, Double>(servers.size)
        val exactDistRankByCountry = HashMap<String, Int>(4)
        val countryTierByCountry = HashMap<String, Int>(4)

        for (cc in namesByCountry.keys) {
            exactDistRankByCountry[cc] = RegionalProbeTester.getExactCountryDistanceRank(
                serverCountryCode = cc,
                servers = servers,
                geo = currentGeo,
                allowTimezoneFallback = false
            )
            countryTierByCountry[cc] = RegionalProbeTester.getNearestSupportedCountryTier(
                serverCountryCode = cc,
                servers = servers,
                geo = currentGeo,
                precomputedUserCoords = userCoordsStrict,
                precomputedMinCountryDistKm = minCountryDistStrict
            )
        }

        for (srv in servers) {
            val cc = srv.countryCode.trim().uppercase()
            val unlockStatus = getServerUnlockStatus(srv, records)
            tierByServerId[srv.id] = unlockEligibilityTier(unlockStatus)
            withinDistByServerId[srv.id] = RegionalProbeTester.isWithinAutoSelectDistanceLimit(
                server = srv,
                servers = servers,
                geo = currentGeo,
                allowTimezoneFallback = false,
                precomputedUserCoords = userCoordsStrict,
                precomputedMinCountryDistKm = minCountryDistStrict
            )
            val meas = measurementsMap[srv.id]
            val fallbackPing = pingMap[srv.id]
            val distKm = RegionalProbeTester.getServerDistanceKm(srv, currentGeo, allowTimezoneFallback = false)
                ?: RegionalProbeTester.getServerDistanceKm(srv, currentGeo, allowTimezoneFallback = true)
            val serverSpecificStats = com.example.data.SessionHistoryRepository.getRegionSessionStats(
                serverName = srv.name,
                countryCode = cc,
                sameCountryServerNames = namesByCountry[cc] ?: emptySet(),
                maxRecentSessions = 5,
                sessionsList = sessions
            ) ?: regionStatsByCountry[cc]
            scoreByServerId[srv.id] = calculateServerSelectionScore(
                server = srv,
                measurement = meas,
                fallbackPingMs = fallbackPing,
                unlockStatus = unlockStatus,
                sessionStats = serverSpecificStats,
                autoBypassEnabled = prioritizeDistanceForAutoBypass,
                distanceKm = distKm
            )
        }

        return servers.sortedWith(
            Comparator { a, b ->
                val tierA = tierByServerId[a.id] ?: 0
                val tierB = tierByServerId[b.id] ?: 0
                if (tierA != tierB) {
                    return@Comparator tierA.compareTo(tierB)
                }

                // Không để máy chủ quá xa (> 5.500 km như Mỹ từ Châu Á) vượt lên trên máy chủ trong phạm vi hợp lệ (KR/JP)
                val withinDistA = withinDistByServerId[a.id] ?: true
                val withinDistB = withinDistByServerId[b.id] ?: true
                if (withinDistA != withinDistB) {
                    return@Comparator if (withinDistA) -1 else 1
                }

                val scoreA = scoreByServerId[a.id] ?: Double.MAX_VALUE
                val scoreB = scoreByServerId[b.id] ?: Double.MAX_VALUE
                val scoreCmp = scoreA.compareTo(scoreB)
                if (scoreCmp != 0) {
                    return@Comparator scoreCmp
                }

                val ccA = a.countryCode.trim().uppercase()
                val ccB = b.countryCode.trim().uppercase()
                val exactDistRankA = exactDistRankByCountry[ccA] ?: 99
                val exactDistRankB = exactDistRankByCountry[ccB] ?: 99
                if (exactDistRankA != exactDistRankB) {
                    return@Comparator exactDistRankA.compareTo(exactDistRankB)
                }

                val countryTierA = countryTierByCountry[ccA] ?: 3
                val countryTierB = countryTierByCountry[ccB] ?: 3
                countryTierA.compareTo(countryTierB)
            }
        )
    }

    private fun unlockEligibilityTier(status: RegionUnlockStatus): Int {
        return when (status) {
            RegionUnlockStatus.UNLOCKED, RegionUnlockStatus.UNTESTED -> 0
            RegionUnlockStatus.FAILED -> 1
            RegionUnlockStatus.WRONG_REGION -> 2
        }
    }

    private fun unlockSortRank(status: RegionUnlockStatus): Int {
        return when (status) {
            RegionUnlockStatus.UNLOCKED -> 0
            RegionUnlockStatus.UNTESTED -> 1
            RegionUnlockStatus.FAILED -> 2
            RegionUnlockStatus.WRONG_REGION -> 3
        }
    }

    /**
     * Chọn tập máy chủ cho Bước 1 để thăm dò sơ bộ, ưu tiên các quốc gia gần người dùng nhất trước.
     * Trên mạng di động (`maxPerCountry = 1`, `maxCountries = 2`), chỉ lấy ít đại diện để tiết kiệm dữ liệu và pin.
     */
    fun selectStep1RepresentativeServers(
        allServers: List<ServerLocation>,
        records: Map<String, ServerUnlockRecord> = _state.value.unlockRecords,
        maxPerCountry: Int = 3,
        maxCountries: Int = Int.MAX_VALUE
    ): List<ServerLocation> {
        val valid = allServers.filter {
            val st = getServerUnlockStatus(it, records)
            st != RegionUnlockStatus.FAILED && st != RegionUnlockStatus.WRONG_REGION
        }
        val orderedCountries = RegionalProbeTester.getNearestSupportedCountriesForUser(
            servers = valid.ifEmpty { allServers },
            geo = _state.value.detectedGeoIp
        ).ifEmpty { listOf("KR", "JP", "US") }

        val byCountry = valid.groupBy { it.countryCode.trim().uppercase() }
        val orderedKeys = (orderedCountries + byCountry.keys).distinct().take(maxCountries)
        return orderedKeys.flatMap { code ->
            val listInCountry = byCountry[code].orEmpty()
            listInCountry
                .sortedWith(
                    compareBy<ServerLocation> { unlockSortRank(getServerUnlockStatus(it, records)) }
                        .thenBy { isDynamicLiveProxy(it) }
                )
                .take(maxPerCountry)
        }
    }

    /**
     * Đo lười (Lazy Viewport Probing — A8):
     * Chỉ đo các máy chủ đang hiển thị trên màn hình (hoặc được truyền vào) mà chưa có kết quả hợp lệ trong cache 5 phút.
     * Các máy chủ ngoài danh sách hiển thị giữ nguyên trạng thái "Chưa đo" (UNTESTED).
     */
    fun probeVisibleServersLazily(
        visibleServers: List<ServerLocation>,
        customProbeExecutor: (suspend (String, Int, Int) -> Pair<Int, String>)? = null
    ) {
        if (visibleServers.isEmpty() || (isInGameStreamActive && customProbeExecutor == null)) return
        if (_state.value.isTestingPings && customProbeExecutor == null) return

        val currentGen = measurementGeneration.get()
        // Nếu có customProbeExecutor (trong unit test chạy đồng bộ), giữ khả năng cập nhật nhanh
        if (customProbeExecutor != null) {
            val now = System.currentTimeMillis()
            val currentMeas = _state.value.serverMeasurements.toMutableMap()
            val currentPings = _state.value.serverPings.toMutableMap()
            val needNetworkProbe = mutableListOf<ServerLocation>()
            var cacheChanged = false

            for (srv in visibleServers) {
                val existing = currentMeas[srv.id]
                if (existing != null && !existing.isExpired(now) &&
                    existing.status != ServerPingStatus.UNTESTED &&
                    existing.status != ServerPingStatus.EXPIRED
                ) {
                    continue
                }
                val cached = PingTester.getCachedMeasurement(srv, now)
                if (cached != null && cached.status != ServerPingStatus.EXPIRED) {
                    currentMeas[srv.id] = cached
                    cacheChanged = true
                    if (cached.isPrimaryPortAlive) {
                        currentPings[srv.id] = cached.rttMs
                    } else if (cached.status == ServerPingStatus.UNREACHABLE || cached.isFallbackPortOnly) {
                        currentPings[srv.id] = -1
                    }
                } else {
                    needNetworkProbe.add(srv)
                }
            }
            if (cacheChanged) {
                _state.value = _state.value.copy(
                    serverMeasurements = currentMeas,
                    serverPings = currentPings
                )
            }
            if (needNetworkProbe.isEmpty() || _state.value.isTestingPings) return
            lazyPingJob?.cancel()
            lazyPingJob = scope.launch(Dispatchers.IO) {
                val batch = needNetworkProbe.take(8)
                val collected = java.util.concurrent.ConcurrentHashMap<String, EndpointPingMeasurement>()
                kotlinx.coroutines.withTimeoutOrNull(5000L) {
                    val jobs = batch.map { server ->
                        async {
                            val meas = PingTester.measureServerEndpoint(
                                server = server,
                                timeoutMs = 850,
                                useCache = true,
                                customProbeExecutor = customProbeExecutor
                            )
                            collected[server.id] = meas
                        }
                    }
                    jobs.awaitAll()
                }
                if (collected.isNotEmpty()) {
                    recordBatchMeasurementsIfCurrentGeneration(
                        generationId = currentGen,
                        batchMeasurements = collected,
                        clearStaleTestingIds = batch.map { it.id }
                    )
                }
            }
            return
        }

        lazyPingJob?.cancel()
        lazyPingJob = scope.launch(Dispatchers.IO) {
            if (isInGameStreamActive || _state.value.isTestingPings) return@launch
            val now = System.currentTimeMillis()
            val snapMeas = _state.value.serverMeasurements
            val needNetworkProbe = mutableListOf<ServerLocation>()
            val cachedUpdates = LinkedHashMap<String, EndpointPingMeasurement>()

            for (srv in visibleServers) {
                val existing = snapMeas[srv.id]
                if (existing != null && !existing.isExpired(now) &&
                    existing.status != ServerPingStatus.UNTESTED &&
                    existing.status != ServerPingStatus.EXPIRED
                ) {
                    continue
                }
                val cached = PingTester.getCachedMeasurement(srv, now)
                if (cached != null && cached.status != ServerPingStatus.EXPIRED) {
                    cachedUpdates[srv.id] = cached
                } else {
                    needNetworkProbe.add(srv)
                }
            }

            if (cachedUpdates.isNotEmpty()) {
                recordBatchMeasurementsIfCurrentGeneration(
                    generationId = currentGen,
                    batchMeasurements = cachedUpdates
                )
            }

            if (needNetworkProbe.isEmpty() || _state.value.isTestingPings || isInGameStreamActive) return@launch

            val batch = needNetworkProbe.take(6)
            val collected = java.util.concurrent.ConcurrentHashMap<String, EndpointPingMeasurement>()

            // Thời hạn cho một bước đo lười <= 5 giây; gom toàn bộ kết quả trong batch thành 1 lần phát StateFlow duy nhất
            // để tránh giật và nhảy thứ tự danh sách khi người dùng đang cuộn.
            kotlinx.coroutines.withTimeoutOrNull(5000L) {
                val jobs = batch.map { server ->
                    async {
                        val meas = PingTester.measureServerEndpoint(
                            server = server,
                            timeoutMs = 850,
                            useCache = true,
                            customProbeExecutor = null
                        )
                        collected[server.id] = meas
                    }
                }
                jobs.awaitAll()
            }

            if (collected.isNotEmpty()) {
                recordBatchMeasurementsIfCurrentGeneration(
                    generationId = currentGen,
                    batchMeasurements = collected,
                    clearStaleTestingIds = batch.map { it.id }
                )
            }
        }
    }

    /**
     * Đo ping theo 2 bước chịu tải danh sách lớn (A8):
     * - Bước 1 (thời hạn <= 5 giây): Đo 2–3 máy chủ đại diện mỗi vùng/quốc gia để tạo thứ tự ưu tiên sơ bộ.
     * - Bước 2 (thời hạn <= 5 giây): Đo các ứng viên tốt từ các vùng phản hồi + máy chủ đang chọn + đầu bảng.
     * - Các máy chủ còn lại trong danh sách lớn giữ nguyên trạng thái "Chưa đo" (UNTESTED) và được đo lười khi người dùng cuộn tới.
     * - Khi bấm "Đo ping" (`forceRefresh = true`), tăng `measurementGeneration`, xóa cache cần làm mới và chặn tác vụ cũ ghi đè.
     */
    fun testAllServers(
        autoPickBest: Boolean = false,
        context: Context? = null,
        forceRefresh: Boolean = true,
        visibleServerIds: Set<String> = emptySet(),
        reason: String = "thủ công",
        onPickedBest: ((ServerLocation, Int) -> Unit)? = null
    ) {
        if (isInGameStreamActive || com.example.cloudplay.NetworkOptimizer.status.value.isLowLatencyStreamActive) return
        batchPingJob?.cancel()
        lazyPingJob?.cancel()

        if (autoPickBest) {
            setManualSelectionFlag(context ?: appContext, false)
        }

        val myGeneration = if (forceRefresh) {
            PingTester.clearCache()
            incrementMeasurementGeneration()
        } else {
            measurementGeneration.get()
        }

        _state.value = _state.value.copy(
            isTestingPings = true,
            serverPings = if (forceRefresh) emptyMap() else _state.value.serverPings,
            serverMeasurements = if (forceRefresh) emptyMap() else _state.value.serverMeasurements
        )

        batchPingJob = scope.launch(Dispatchers.IO) {
            try {
                val allServers = getAllServers()
                val currentEngine = _state.value.engine
                val records = _state.value.unlockRecords
                val currentSrv = _state.value.currentServer
                val isCellularLightMode = isCellularConnected(context) && !forceRefresh && !autoPickBest

                // BƯỚC 1 (Thời hạn <= 5 giây): Đo đại diện mỗi vùng/quốc gia (trên mạng di động chỉ đo 1 đại diện cho 2 nước gần nhất)
                val step1Reps = selectStep1RepresentativeServers(
                    allServers = allServers,
                    records = records,
                    maxPerCountry = if (isCellularLightMode) 1 else 3,
                    maxCountries = if (isCellularLightMode) 2 else Int.MAX_VALUE
                )
                val step1Targets = (step1Reps + currentSrv).distinctBy { it.id }

                com.example.data.AppLogger.info(
                    "PING",
                    "Batch #$myGeneration ($reason) S1: probe ${step1Targets.size}/${allServers.size} (max 5s, ${PingTester.MAX_CONCURRENT_SOCKETS} sockets)"
                )

                runMeasurementStepWithDeadline(
                    generationId = myGeneration,
                    targets = step1Targets,
                    stepDeadlineMs = if (isCellularLightMode) 3000L else 5000L,
                    useCache = !forceRefresh
                )

                if (myGeneration != measurementGeneration.get() || isInGameStreamActive) return@launch

                // Đánh giá sơ bộ các vùng có phản hồi từ Bước 1
                val step1Meas = _state.value.serverMeasurements
                val countryBestRtt = allServers
                    .map { it.countryCode.trim().uppercase() }
                    .distinct()
                    .associateWith { code ->
                        step1Targets
                            .filter { it.countryCode.equals(code, ignoreCase = true) }
                            .mapNotNull { srv -> step1Meas[srv.id]?.takeIf { it.isReachableAnyPort }?.rttMs }
                            .minOrNull() ?: Int.MAX_VALUE
                    }

                val orderedCountries = countryBestRtt.entries
                    .sortedWith(
                        Comparator { a, b ->
                            val withinA = RegionalProbeTester.isCountryWithinAutoSelectDistanceLimit(
                                a.key,
                                allServers,
                                _state.value.detectedGeoIp,
                                allowTimezoneFallback = true
                            )
                            val withinB = RegionalProbeTester.isCountryWithinAutoSelectDistanceLimit(
                                b.key,
                                allServers,
                                _state.value.detectedGeoIp,
                                allowTimezoneFallback = true
                            )
                            if (withinA != withinB) {
                                if (withinA) -1 else 1
                            } else {
                                a.value.compareTo(b.value)
                            }
                        }
                    )
                    .map { it.key }

                // BƯỚC 2 (Thời hạn <= 5 giây): Đo các ứng viên tốt từ các vùng + các mục đang hiển thị trên màn hình (tiết kiệm trên mạng di động khi quét nền)
                val testedIds = step1Targets.map { it.id }.toSet()
                val visibleTargets = allServers.filter { it.id in visibleServerIds && it.id !in testedIds }
                val regionalCandidates = if (isCellularLightMode) {
                    emptyList()
                } else {
                    orderedCountries.flatMap { code ->
                        allServers
                            .filter {
                                it.countryCode.equals(code, ignoreCase = true) &&
                                    it.id !in testedIds &&
                                    !isDynamicLiveProxy(it)
                            }
                            .take(10)
                    }
                }
                val step2Targets = (visibleTargets + regionalCandidates)
                    .distinctBy { it.id }
                    .take(if (isCellularLightMode) 6 else 24)

                if (step2Targets.isNotEmpty() && myGeneration == measurementGeneration.get() && !isInGameStreamActive) {
                    com.example.data.AppLogger.info(
                        "PING",
                        "Batch #$myGeneration S2: measure ${step2Targets.size} candidates (max 5s)"
                    )
                    runMeasurementStepWithDeadline(
                        generationId = myGeneration,
                        targets = step2Targets,
                        stepDeadlineMs = 5000L,
                        useCache = !forceRefresh
                    )
                }

                if (myGeneration != measurementGeneration.get()) return@launch

                // Nếu công tắc Globalping được bật và có GeoIP thật, đo tham khảo đơn lẻ cho máy chủ đang chọn
                val probeEst = if (com.example.data.SettingsRepository.config.value.enableGlobalpingProbe) {
                    RegionalProbeTester.measureSelectedServerEstimateViaProbe(_state.value.currentServer)
                } else {
                    null
                }

                val finalPings = _state.value.serverPings
                val finalMeas = _state.value.serverMeasurements
                val primaryAliveCount = finalMeas.values.count { it.isPrimaryPortAlive }
                val fallbackOnlyCount = finalMeas.values.count { it.isFallbackPortOnly }
                val untestedCount = (allServers.size - finalMeas.size).coerceAtLeast(0)

                com.example.data.AppLogger.success(
                    "PING",
                    "Batch #$myGeneration done: primary=$primaryAliveCount fallback=$fallbackOnlyCount untested=$untestedCount"
                )

                _state.value = _state.value.copy(
                    selectedServerProbeEstimate = probeEst,
                    isTestingPings = false
                )

                val autoBypassMode = com.example.data.SettingsRepository.config.value.autoBypassEnabled
                val currentSrvStatus = getServerUnlockStatus(currentSrv, records)
                val currentSrvPing = finalPings[currentSrv.id] ?: -1
                val isCurrentSrvTooFar = !currentSrv.isCustom &&
                    !RegionalProbeTester.isWithinAutoSelectDistanceLimit(
                        server = currentSrv,
                        servers = allServers,
                        geo = _state.value.detectedGeoIp,
                        allowTimezoneFallback = true
                    )

                val validPool = allServers.filter {
                    val st = getServerUnlockStatus(it, records)
                    st != RegionUnlockStatus.FAILED && st != RegionUnlockStatus.WRONG_REGION
                }
                val distanceLimitedPool = filterServersWithinDistanceLimit(
                    servers = validPool,
                    geo = _state.value.detectedGeoIp,
                    allowTimezoneFallback = true
                )
                val sessions = com.example.data.SessionHistoryRepository.sessions.value
                val candidates = sortServersByUnlockAndPing(
                    servers = distanceLimitedPool,
                    pingMap = finalPings,
                    records = records,
                    engine = currentEngine,
                    sessions = sessions,
                    measurementsMap = finalMeas,
                    prioritizeDistanceForAutoBypass = autoBypassMode
                )

                val best = candidates.firstOrNull { cand ->
                    val candMeas = finalMeas[cand.id]
                    val candPrimaryPing = if (candMeas != null) {
                        if (candMeas.isPrimaryPortAlive) candMeas.rttMs else -1
                    } else {
                        finalPings[cand.id] ?: -1
                    }
                    candPrimaryPing > 0
                } ?: if (currentEngine == VpnEngine.SMART_BYPASS) {
                    candidates.firstOrNull { getLastSessionPingForServer(it, sessions) > 0 }
                        ?: candidates.firstOrNull()
                } else {
                    candidates.firstOrNull()
                }

                if (best != null) {
                    val currentScore = computeSingleServerScore(currentSrv, allServers, finalMeas, finalPings, records, sessions, autoBypassMode)
                    val bestScore = computeSingleServerScore(best, allServers, finalMeas, finalPings, records, sessions, autoBypassMode)
                    val allowSwitch = shouldAutoSwitchServer(
                        currentServer = currentSrv,
                        candidateServer = best,
                        currentScore = currentScore,
                        candidateScore = bestScore,
                        currentMeasurement = finalMeas[currentSrv.id],
                        currentUnlockStatus = currentSrvStatus,
                        userManuallySelected = _state.value.userManuallySelectedServer,
                        forcePickBest = autoPickBest || isCurrentSrvTooFar
                    )

                    val measuredBest = finalPings[best.id] ?: -1
                    val bestPing = if (measuredBest > 0) {
                        measuredBest
                    } else if (currentEngine == VpnEngine.SMART_BYPASS) {
                        getLastSessionPingForServer(best, sessions)
                    } else {
                        -1
                    }

                    if (allowSwitch || autoPickBest) {
                        val reasonVi = buildServerSelectionReasonText(
                            server = best,
                            isEn = false,
                            geo = _state.value.detectedGeoIp,
                            measurementsMap = finalMeas,
                            pingMap = finalPings,
                            sessions = sessions
                        )
                        com.example.data.AppLogger.success(
                            "VPN",
                            "Auto-pick (${best.countryCode} • $reasonVi): ${best.name}"
                        )
                        withContext(Dispatchers.Main) {
                            selectServer(best, context ?: appContext, isManualSelection = false)
                            if (autoPickBest) {
                                onPickedBest?.invoke(best, bestPing)
                            }
                        }
                    }
                } else if (autoPickBest) {
                    withContext(Dispatchers.Main) {
                        onPickedBest?.invoke(_state.value.currentServer, currentSrvPing)
                    }
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.w(TAG, "testAllServers interrupted", e)
                com.example.data.AppLogger.error(
                    "PING",
                    "Batch #$myGeneration err: ${com.example.data.AppLogger.shortThrowable(e)}"
                )
            } finally {
                if (myGeneration == measurementGeneration.get()) {
                    _state.value = _state.value.copy(isTestingPings = false)
                }
            }
        }
    }

    private fun computeSingleServerScore(
        server: ServerLocation,
        allServers: List<ServerLocation>,
        measurementsMap: Map<String, EndpointPingMeasurement>,
        pingMap: Map<String, Int>,
        records: Map<String, ServerUnlockRecord>,
        sessions: List<com.example.data.PlaySessionRecord>,
        autoBypassEnabled: Boolean
    ): Double {
        val currentGeo = _state.value.detectedGeoIp
        val sameCountryNames = allServers
            .filter { it.countryCode.equals(server.countryCode, ignoreCase = true) }
            .map { it.name }
            .toSet()
        val sessionStats = com.example.data.SessionHistoryRepository.getRegionSessionStats(
            serverName = server.name,
            countryCode = server.countryCode,
            sameCountryServerNames = sameCountryNames,
            maxRecentSessions = 5,
            sessionsList = sessions
        )
        val distKm = RegionalProbeTester.getServerDistanceKm(server, currentGeo, allowTimezoneFallback = false)
            ?: RegionalProbeTester.getServerDistanceKm(server, currentGeo, allowTimezoneFallback = true)
        return calculateServerSelectionScore(
            server = server,
            measurement = measurementsMap[server.id],
            fallbackPingMs = pingMap[server.id],
            unlockStatus = getServerUnlockStatus(server, records),
            sessionStats = sessionStats,
            autoBypassEnabled = autoBypassEnabled,
            distanceKm = distKm
        )
    }

    private suspend fun runMeasurementStepWithDeadline(
        generationId: Long,
        targets: List<ServerLocation>,
        stepDeadlineMs: Long,
        useCache: Boolean
    ) {
        if (targets.isEmpty() || generationId != measurementGeneration.get()) return

        // Đánh dấu TESTING cho các máy chủ trong bước này
        synchronized(this) {
            if (generationId == measurementGeneration.get()) {
                val markTesting = _state.value.serverMeasurements.toMutableMap()
                for (srv in targets) {
                    markTesting[srv.id] = EndpointPingMeasurement(
                        rttMs = -1,
                        configuredPort = srv.port,
                        measuredPort = srv.port,
                        resolvedIp = srv.ip,
                        measurementType = PingMeasurementType.NONE,
                        status = ServerPingStatus.TESTING
                    )
                }
                _state.value = _state.value.copy(serverMeasurements = markTesting)
            }
        }

        val stepCollected = java.util.concurrent.ConcurrentHashMap<String, EndpointPingMeasurement>()
        val lastFlushElapsedMs = java.util.concurrent.atomic.AtomicLong(android.os.SystemClock.elapsedRealtime())

        kotlinx.coroutines.withTimeoutOrNull(stepDeadlineMs) {
            val deferreds = targets.map { server ->
                scope.async(Dispatchers.IO) {
                    if (generationId != measurementGeneration.get()) return@async
                    val meas = PingTester.measureServerEndpoint(
                        server = server,
                        timeoutMs = 850,
                        useCache = useCache
                    )
                    if (generationId == measurementGeneration.get()) {
                        stepCollected[server.id] = meas
                        logPingResult(server, meas, logSuccess = false)
                        // Gom các kết quả hoàn thành sát nhau trong cửa sổ 400ms thành 1 lần phát StateFlow duy nhất
                        // để tránh làm ServersScreen vẽ lại 8-10 lần liên tiếp trong cùng 100-200ms.
                        val nowElapsed = android.os.SystemClock.elapsedRealtime()
                        val prevFlush = lastFlushElapsedMs.get()
                        if (nowElapsed - prevFlush >= 400L &&
                            lastFlushElapsedMs.compareAndSet(prevFlush, nowElapsed)
                        ) {
                            recordBatchMeasurementsIfCurrentGeneration(
                                generationId = generationId,
                                batchMeasurements = HashMap(stepCollected)
                            )
                        }
                    }
                }
            }
            deferreds.awaitAll()
        }

        // Phát toàn bộ kết quả của bước và dọn các mục hết hạn stepDeadlineMs trong đúng 1 lần cập nhật StateFlow
        synchronized(this) {
            if (generationId == measurementGeneration.get()) {
                for (srv in targets) {
                    if (!stepCollected.containsKey(srv.id)) {
                        com.example.data.AppLogger.warn(
                            "PING",
                            "Ping ${srv.name} (${srv.countryCode}): step timeout (${stepDeadlineMs}ms)"
                        )
                    }
                }
                recordBatchMeasurementsIfCurrentGeneration(
                    generationId = generationId,
                    batchMeasurements = stepCollected,
                    clearStaleTestingIds = targets.map { it.id }
                )
            }
        }
    }

    /**
     * 5. TỰ CHUYỂN: khi người dùng xác nhận thông báo "Máy chủ này không mở khóa được, đổi sang máy chủ khác?",
     * ưu tiên chuyển sang máy chủ đã đo thật (`unlockFailSuggestedServer`), không chọn máy chủ "Không mở khóa" hoặc "Sai vùng".
     */
    fun confirmSwitchToNextBestServer(context: Context? = null): ServerLocation? {
        val current = _state.value.currentServer
        val records = _state.value.unlockRecords
        val preSuggested = _state.value.unlockFailSuggestedServer?.takeIf {
            !it.addressPortKey.equals(current.addressPortKey, ignoreCase = true) &&
                getServerUnlockStatus(it, records) != RegionUnlockStatus.FAILED &&
                getServerUnlockStatus(it, records) != RegionUnlockStatus.WRONG_REGION
        }
        val all = getAllServers()

        // Lọc bỏ máy chủ đang lỗi, các máy chủ "Không mở khóa" / "Sai vùng", và giới hạn khoảng cách (<= 5.500 km)
        val eligibleAnySupported = all.filter {
            it.addressPortKey != current.addressPortKey &&
                getServerUnlockStatus(it, records) != RegionUnlockStatus.FAILED &&
                getServerUnlockStatus(it, records) != RegionUnlockStatus.WRONG_REGION
        }
        val distanceLimitedEligible = filterServersWithinDistanceLimit(
            servers = eligibleAnySupported,
            geo = _state.value.detectedGeoIp,
            allowTimezoneFallback = true
        )

        val currentPings = _state.value.serverPings
        val measuredEligible = distanceLimitedEligible.filter { currentPings[it.id] != null }
        val sortedPool = sortServersByUnlockAndPing(
            if (measuredEligible.isNotEmpty()) measuredEligible else distanceLimitedEligible,
            currentPings,
            records
        )
        val bestNext = preSuggested ?: sortedPool.firstOrNull() ?: return null
        val wasManual = _state.value.userManuallySelectedServer

        cancelPendingUnlockAutoSwitch(reason = "manual-confirm-switch", consumeBudget = false)
        lastUnlockFailServerKey = ""
        consecutiveUnlockFailCount = 0

        com.example.data.AppLogger.info(
            "UNLOCK",
            "User confirmed switch server: ${current.name} -> ${bestNext.name} (${bestNext.ip}:${bestNext.port})"
        )
        val isEn = com.example.data.SettingsRepository.config.value.isEnglishUI()
        _state.value = _state.value.copy(
            currentServer = bestNext,
            unlockFailPromptServer = null,
            unlockFailSuggestedServer = null,
            unlockFailSuggestedPingMs = null,
            unlockFailConsecutiveCount = 0,
            unlockFailAutoSwitchedFromServer = null,
            unlockFailPendingAutoSwitchServer = null,
            unlockFailPendingAutoSwitchPingMs = null,
            unlockFailCountdownSeconds = null,
            unlockFailLikelyNonServerCause = false,
            statusMessage = if (isEn) {
                "Switched to next best server: ${bestNext.name} ${bestNext.flag}"
            } else {
                "Đã chuyển sang máy chủ tốt nhất kế tiếp: ${bestNext.name} ${bestNext.flag}"
            }
        )
        selectServer(bestNext, context ?: appContext, isManualSelection = wasManual)
        return bestNext
    }

    private const val PREF_V130_SMART_ROUTING_UPGRADED = "upgraded_v1_3_0_smart_routing_step"

    fun isV130SmartRoutingUpgraded(context: Context? = appContext): Boolean {
        val ctx = context ?: appContext ?: return false
        return try {
            val sp = ctx.getSharedPreferences("cloudplay_servers", Context.MODE_PRIVATE)
            sp.getBoolean(PREF_V130_SMART_ROUTING_UPGRADED, false)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Kiểm tra kết quả tự chọn máy chủ trong cache 6 giờ còn hợp lệ hay không (Mục 6):
     * - Hết hạn sau 6 giờ (`AUTO_SELECT_CACHE_TTL_MS`).
     * - Hết hạn khi đổi loại mạng (`WIFI` <-> `CELLULAR`).
     * - Hết hạn khi vị trí quốc gia `detectedGeoIp` thay đổi.
     */
    fun isAutoSelectionCacheFresh(
        context: Context? = appContext,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val ctx = context ?: appContext ?: return false
        return try {
            val sp = ctx.getSharedPreferences("cloudplay_servers", Context.MODE_PRIVATE)
            val savedServerId = sp.getString("selected_server_id", null)
            if (savedServerId.isNullOrBlank()) return false
            val lastTs = sp.getLong(PREF_LAST_AUTO_SELECT_TS, 0L)
            if (lastTs <= 0L || (nowMs - lastTs) >= AUTO_SELECT_CACHE_TTL_MS) return false

            val savedNet = sp.getString(PREF_LAST_AUTO_SELECT_NET_TYPE, "").orEmpty()
            val curNet = resolveCurrentNetworkTransportTag(ctx)
            if (savedNet.isNotBlank() && curNet != "UNKNOWN" && savedNet != curNet) return false

            val savedCountry = sp.getString(PREF_LAST_AUTO_SELECT_COUNTRY, "").orEmpty()
            val curCountry = _state.value.detectedGeoIp?.takeIf { !it.isFromWebView }?.countryCode.orEmpty()
            if (savedCountry.isNotBlank() && curCountry.isNotBlank() && !savedCountry.equals(curCountry, ignoreCase = true)) {
                return false
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun recordAutoSelectionMetadata(context: Context? = appContext) {
        val ctx = context ?: appContext ?: return
        val now = System.currentTimeMillis()
        _state.value = _state.value.copy(
            userManuallySelectedServer = false,
            lastAutoSelectTimestampMs = now
        )
        try {
            val sp = ctx.getSharedPreferences("cloudplay_servers", Context.MODE_PRIVATE)
            val curCountry = _state.value.detectedGeoIp?.takeIf { !it.isFromWebView }?.countryCode.orEmpty()
            sp.edit()
                .putBoolean(PREF_USER_MANUALLY_SELECTED, false)
                .putLong(PREF_LAST_AUTO_SELECT_TS, now)
                .putString(PREF_LAST_AUTO_SELECT_NET_TYPE, resolveCurrentNetworkTransportTag(ctx))
                .putString(PREF_LAST_AUTO_SELECT_COUNTRY, curCountry)
                .apply()
        } catch (_: Exception) {
        }
    }

    private fun setManualSelectionFlag(context: Context? = appContext, isManual: Boolean) {
        _state.value = _state.value.copy(userManuallySelectedServer = isManual)
        val ctx = context ?: appContext ?: return
        try {
            ctx.getSharedPreferences("cloudplay_servers", Context.MODE_PRIVATE)
                .edit()
                .putBoolean(PREF_USER_MANUALLY_SELECTED, isManual)
                .apply()
        } catch (_: Exception) {
        }
    }

    /**
     * Chọn vùng/máy chủ mặc định có thuật toán (Mục 3 & Mục 6):
     * - Khi mở app lần đầu, khi vị trí GeoIP thay đổi, hoặc khi kết quả tự chọn đã quá 6 giờ:
     *   1. Xếp các nước thuộc `SUPPORTED_COUNTRIES` theo khoảng cách địa lý (chỉ làm thứ tự ưu tiên ban đầu).
     *   2. Đo ping thật ngắn (`PingTester.measureServerEndpoint`, timeout ngắn, ít mẫu) tới máy chủ đại diện của vài nước đứng đầu.
     *   3. Chấm điểm bằng `calculateServerSelectionScore` và chọn máy chủ tốt nhất.
     *   4. `DEFAULT_SERVERS[0]` chỉ là phương án dự phòng cuối cùng khi mọi phép đo đều thất bại và chưa có dữ liệu.
     */
    suspend fun ensureInitialOrGeoUpdatedOptimalServer(
        context: Context? = appContext,
        force: Boolean = false
    ): ServerLocation? = withContext(Dispatchers.IO) {
        if (isInGameStreamActive || com.example.cloudplay.NetworkOptimizer.status.value.isLowLatencyStreamActive) {
            return@withContext null
        }
        val ctx = context ?: appContext
        val currentSrv = _state.value.currentServer
        if (!force && (_state.value.userManuallySelectedServer || currentSrv.isCustom)) {
            return@withContext null
        }
        if (!force && isAutoSelectionCacheFresh(ctx)) {
            return@withContext null
        }

        val allServers = getAllServers()
        val records = _state.value.unlockRecords
        val validPool = allServers.filter {
            val st = getServerUnlockStatus(it, records)
            st != RegionUnlockStatus.FAILED && st != RegionUnlockStatus.WRONG_REGION
        }
        val distanceLimitedPool = filterServersWithinDistanceLimit(
            servers = validPool,
            geo = _state.value.detectedGeoIp,
            allowTimezoneFallback = true
        )

        val isCellular = isCellularConnected(ctx)
        val probeTargets = selectStep1RepresentativeServers(
            allServers = distanceLimitedPool,
            records = records,
            maxPerCountry = if (isCellular) 1 else 2,
            maxCountries = 2
        )

        val currentGen = measurementGeneration.get()
        val unmeasuredTargets = probeTargets.filter { srv ->
            val existing = _state.value.serverMeasurements[srv.id]
            existing == null || existing.status == ServerPingStatus.UNTESTED || existing.status == ServerPingStatus.EXPIRED
        }

        if (unmeasuredTargets.isNotEmpty() && !isInGameStreamActive) {
            kotlinx.coroutines.withTimeoutOrNull(if (isCellular) 2200L else 3000L) {
                unmeasuredTargets.map { srv ->
                    async(Dispatchers.IO) {
                        val meas = PingTester.measureServerEndpoint(
                            server = srv,
                            timeoutMs = if (isCellular) 750 else 850,
                            useCache = !force
                        )
                        recordMeasurementIfCurrentGeneration(currentGen, srv.id, meas)
                    }
                }.awaitAll()
            }
        }

        return@withContext runV130SmartRoutingUpgradeStep(context = ctx, force = true)
    }

    /**
     * Bước chọn máy chủ theo thuật toán điểm số thống nhất (Mục 3, 4, 5):
     * - Không dùng số giả định ("~70ms"), không ghi đè lựa chọn thủ công của người dùng khi `force = false`.
     */
    fun runV130SmartRoutingUpgradeStep(
        context: Context? = appContext,
        force: Boolean = false
    ): ServerLocation? {
        val ctx = context ?: appContext
        val currentSrv = _state.value.currentServer
        if (!force) {
            val cfg = com.example.data.SettingsRepository.config.value
            if (!cfg.smartVpnEnabled || !cfg.autoBypassEnabled) {
                com.example.data.AppLogger.info("SmartSelect", "Skip auto-pick upgrade (auto toggle OFF)")
                return null
            }
            if (_state.value.userManuallySelectedServer || currentSrv.isCustom) {
                return null
            }
            if (ctx != null && isV130SmartRoutingUpgraded(ctx) && isAutoSelectionCacheFresh(ctx)) {
                return null
            }
        }

        val autoBypass = com.example.data.SettingsRepository.config.value.autoBypassEnabled
        val allServers = getAllServers()
        val records = _state.value.unlockRecords
        val validPool = allServers.filter {
            val st = getServerUnlockStatus(it, records)
            st != RegionUnlockStatus.FAILED && st != RegionUnlockStatus.WRONG_REGION
        }
        val distanceLimitedPool = filterServersWithinDistanceLimit(
            servers = validPool,
            geo = _state.value.detectedGeoIp,
            allowTimezoneFallback = true
        )
        val sessions = com.example.data.SessionHistoryRepository.sessions.value
        val measurements = _state.value.serverMeasurements
        val pings = _state.value.serverPings

        val sorted = sortServersByUnlockAndPing(
            servers = distanceLimitedPool,
            pingMap = pings,
            records = records,
            engine = _state.value.engine,
            sessions = sessions,
            measurementsMap = measurements,
            prioritizeDistanceForAutoBypass = autoBypass
        )
        val targetBest = sorted.firstOrNull() ?: DEFAULT_SERVERS.firstOrNull() ?: return null

        val isFirstSelection = ctx?.getSharedPreferences("cloudplay_servers", Context.MODE_PRIVATE)
            ?.getString("selected_server_id", null) == null
        val isCurrentTooFar = !currentSrv.isCustom &&
            !RegionalProbeTester.isWithinAutoSelectDistanceLimit(
                server = currentSrv,
                servers = allServers,
                geo = _state.value.detectedGeoIp,
                allowTimezoneFallback = true
            )

        val currentScore = computeSingleServerScore(currentSrv, allServers, measurements, pings, records, sessions, autoBypass)
        val candidateScore = computeSingleServerScore(targetBest, allServers, measurements, pings, records, sessions, autoBypass)
        val shouldSwitch = shouldAutoSwitchServer(
            currentServer = currentSrv,
            candidateServer = targetBest,
            currentScore = currentScore,
            candidateScore = candidateScore,
            currentMeasurement = measurements[currentSrv.id],
            currentUnlockStatus = getServerUnlockStatus(currentSrv, records),
            userManuallySelected = _state.value.userManuallySelectedServer,
            forcePickBest = force || isFirstSelection || isCurrentTooFar
        )

        if (ctx != null) {
            try {
                ctx.getSharedPreferences("cloudplay_servers", Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(PREF_V130_SMART_ROUTING_UPGRADED, true)
                    .apply()
            } catch (_: Exception) {
            }
        }
        recordAutoSelectionMetadata(ctx)

        if (targetBest.id != currentSrv.id && shouldSwitch) {
            selectServer(targetBest, ctx, isManualSelection = false)
            val reasonText = buildServerSelectionReasonText(
                server = targetBest,
                isEn = false,
                geo = _state.value.detectedGeoIp,
                measurementsMap = measurements,
                pingMap = pings,
                sessions = sessions
            )
            com.example.data.AppLogger.success(
                "VPN",
                "Auto-pick (${targetBest.countryCode} • $reasonText): ${targetBest.name}"
            )
        }
        return if (shouldSwitch) targetBest else currentSrv
    }

    private fun loadPersistedServers(context: Context) {
        try {
            val sp = context.getSharedPreferences("cloudplay_servers", Context.MODE_PRIVATE)

            // 0. Khôi phục danh sách Bypass & Proxy seed đã tải từ GitHub lưu sẵn trong máy
            val cachedCatalogPair = RemoteServerCatalog.loadCachedCatalog(context)
            val cachedRemoteBypass = cachedCatalogPair?.first?.bypassServers ?: emptyList()
            val cachedRemoteProxySeeds = cachedCatalogPair?.first?.proxyServers ?: emptyList()
            if (cachedCatalogPair != null) {
                cachedRemoteProxySources = cachedCatalogPair.first.proxySources.ifEmpty {
                    RemoteServerCatalog.DEFAULT_PROXY_SOURCES
                }
            }
            val bypassKeys = (cachedRemoteBypass + DEFAULT_SERVERS)
                .map { "${it.ip.trim().lowercase()}:${it.port}" }
                .toSet()

            // 1. Khôi phục danh sách máy chủ Proxy cá nhân do người dùng tự thêm (customServers)
            val customList = mutableListOf<ServerLocation>()
            val customJsonStr = sp.getString("custom_servers_json", null)
            if (!customJsonStr.isNullOrBlank()) {
                val array = org.json.JSONArray(customJsonStr)
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val id = obj.getString("id")
                    val cc = obj.optString("countryCode", "JP")
                    val ip = obj.getString("ip")
                    val port = obj.getInt("port")
                    val key = "${ip.trim().lowercase()}:$port"
                    if (id.startsWith("live_all_", ignoreCase = true) ||
                        cc.equals("ALL", ignoreCase = true) ||
                        cc.equals("CUSTOM", ignoreCase = true) ||
                        key in bypassKeys
                    ) {
                        continue
                    }
                    customList.add(
                        ServerLocation(
                            id = id,
                            name = obj.getString("name"),
                            flag = obj.optString("flag", "◈"),
                            ip = ip,
                            port = port,
                            protocol = obj.optString("protocol", "http"),
                            countryCode = cc,
                            azureEndpoint = obj.optString("azureEndpoint", "japaneast.cloudapp.azure.com"),
                            description = obj.optString("description", "Proxy cá nhân"),
                            speedMbps = obj.optInt("speedMbps", 0),
                            lastPingMs = null,
                            isCustom = true,
                            kind = ServerKind.PROXY
                        )
                    )
                }
            }

            // 2. Khôi phục danh sách máy chủ Proxy thật đã xác minh HTTP CONNECT / SOCKS5 lưu riêng trên máy
            val customKeys = customList.map { "${it.ip.trim().lowercase()}:${it.port}" }.toSet()
            val liveList = mutableListOf<ServerLocation>()
            val liveJsonStr = sp.getString("verified_proxy_servers_json", null)
            if (!liveJsonStr.isNullOrBlank()) {
                val liveArray = org.json.JSONArray(liveJsonStr)
                for (i in 0 until liveArray.length()) {
                    val obj = liveArray.getJSONObject(i)
                    val id = obj.optString("id", "")
                    val cc = obj.optString("countryCode", "").trim().uppercase()
                    val ip = obj.optString("ip", "").trim()
                    val port = obj.optInt("port", 0)
                    val key = "${ip.lowercase()}:$port"
                    if (id.isBlank() ||
                        !LiveProxyFetcher.isValidPublicEndpoint(ip, port) ||
                        !GeoIpDetector.SUPPORTED_COUNTRIES.contains(cc) ||
                        key in bypassKeys ||
                        key in customKeys
                    ) {
                        continue
                    }
                    val rawDesc = obj.optString("description", "Proxy đã kiểm tra")
                    liveList.add(
                        ServerLocation(
                            id = id,
                            name = obj.optString("name", "${GeoIpDetector.getFlagEmoji(cc)} $ip"),
                            flag = obj.optString("flag", GeoIpDetector.getFlagEmoji(cc)),
                            ip = ip,
                            port = port,
                            protocol = obj.optString("protocol", "http"),
                            countryCode = cc,
                            azureEndpoint = obj.optString("azureEndpoint", GeoIpDetector.getAzureEndpointForCountry(cc)),
                            description = rawDesc,
                            speedMbps = 0,
                            lastPingMs = obj.optInt("lastPingMs", -1).takeIf { it > 0 },
                            isCustom = false,
                            isVerified = true,
                            trustScore = obj.optInt("trustScore", 90),
                            safetyBadge = "Đã kiểm tra kết nối",
                            kind = ServerKind.PROXY
                        )
                    )
                }
            }

            val savedManual = sp.getBoolean(PREF_USER_MANUALLY_SELECTED, false)
            val savedAutoTs = sp.getLong(PREF_LAST_AUTO_SELECT_TS, 0L)

            val loadedOrigin = if (cachedCatalogPair != null && cachedRemoteBypass.isNotEmpty()) {
                CatalogDataOrigin.LOCAL_CACHE
            } else {
                CatalogDataOrigin.BUILT_IN
            }
            _state.value = _state.value.copy(
                customServers = customList,
                liveVerifiedServers = liveList,
                remoteBypassServers = cachedRemoteBypass,
                remoteProxySeeds = cachedRemoteProxySeeds,
                remoteCatalogSourceLabel = cachedCatalogPair?.first?.sourceLabel,
                remoteCatalogOrigin = loadedOrigin,
                remoteCatalogUpdatedAt = cachedCatalogPair?.first?.updatedAt?.takeIf { it.isNotBlank() },
                lastRemoteCatalogSyncMs = cachedCatalogPair?.second ?: 0L,
                userManuallySelectedServer = savedManual,
                lastAutoSelectTimestampMs = savedAutoTs
            )

            val bypassPool = getBypassServers()
            val proxyPool = getProxyServers()
            val lastBypassId = sp.getString("selected_bypass_server_id", null) ?: sp.getString("selected_server_id", null)
            val lastProxyId = sp.getString("selected_proxy_server_id", null)

            lastSelectedBypassServer = bypassPool.find { it.id == lastBypassId } ?: bypassPool.firstOrNull()
            lastSelectedProxyServer = proxyPool.find { it.id == lastProxyId } ?: proxyPool.firstOrNull()

            val activePool = getBypassServers()
            val desiredCurrent = lastSelectedBypassServer ?: activePool.firstOrNull()
            if (desiredCurrent != null) {
                _state.value = _state.value.copy(
                    engine = VpnEngine.SMART_BYPASS,
                    currentServer = desiredCurrent
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not load persisted servers", e)
            com.example.data.AppLogger.error(
                "VPN",
                "Load saved servers err: ${com.example.data.AppLogger.shortThrowable(e)}"
            )
        }
    }

    private fun persistLiveVerifiedServers(context: Context?, liveServers: List<ServerLocation>) {
        val ctx = context ?: appContext ?: return
        try {
            val sp = ctx.getSharedPreferences("cloudplay_servers", Context.MODE_PRIVATE)
            val array = org.json.JSONArray()
            // Lưu tối đa 40 máy chủ Proxy thật tốt nhất để bộ nhớ ứng dụng luôn gọn và nhanh
            for (s in liveServers.filter { it.kind == ServerKind.PROXY }.take(40)) {
                val obj = org.json.JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("flag", s.flag)
                    put("ip", s.ip)
                    put("port", s.port)
                    put("protocol", s.protocol)
                    put("countryCode", s.countryCode)
                    put("description", s.description)
                    put("speedMbps", s.speedMbps)
                    put("azureEndpoint", s.azureEndpoint)
                    put("trustScore", s.trustScore)
                    put("safetyBadge", s.safetyBadge)
                    if (s.lastPingMs != null && s.lastPingMs > 0) {
                        put("lastPingMs", s.lastPingMs)
                    }
                }
                array.put(obj)
            }
            sp.edit()
                .putString("verified_proxy_servers_json", array.toString())
                .apply()
        } catch (e: Exception) {
            Log.w(TAG, "Could not persist live verified servers", e)
            com.example.data.AppLogger.error(
                "VPN",
                "Save live proxies err: ${com.example.data.AppLogger.shortThrowable(e)}"
            )
        }
    }

    private fun persistCustomServers(context: Context?, servers: List<ServerLocation>, selectedServer: ServerLocation?) {
        val ctx = context ?: appContext ?: return
        try {
            val sp = ctx.getSharedPreferences("cloudplay_servers", Context.MODE_PRIVATE)
            val array = org.json.JSONArray()
            for (s in servers) {
                val obj = org.json.JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("flag", s.flag)
                    put("ip", s.ip)
                    put("port", s.port)
                    put("protocol", s.protocol)
                    put("countryCode", s.countryCode)
                    put("description", s.description)
                    put("speedMbps", s.speedMbps)
                    put("azureEndpoint", s.azureEndpoint)
                }
                array.put(obj)
            }
            val editor = sp.edit()
                .putString("custom_servers_json", array.toString())
                .putString("selected_server_id", selectedServer?.id)
            if (selectedServer != null) {
                if (selectedServer.kind == ServerKind.PROXY) {
                    editor.putString("selected_proxy_server_id", selectedServer.id)
                } else {
                    editor.putString("selected_bypass_server_id", selectedServer.id)
                }
            }
            editor.apply()
        } catch (e: Exception) {
            Log.w(TAG, "Could not persist servers", e)
            com.example.data.AppLogger.error(
                "VPN",
                "Save selected server err: ${com.example.data.AppLogger.shortThrowable(e)}"
            )
        }
    }

    fun activateBypassMode(context: Context? = null) {
        setEngine(VpnEngine.SMART_BYPASS, context)
    }

    fun activateVpnMode(context: Context? = null, subEngine: VpnEngine? = null) {
        // Ứng dụng chỉ dùng Smart Bypass; mọi lời gọi cũ đều đưa về SMART_BYPASS
        setEngine(VpnEngine.SMART_BYPASS, context)
    }

    fun setEngine(engine: VpnEngine, context: Context? = null) {
        val wasConnected = _state.value.mode == NetworkMode.VPN_JAPAN
        val effectiveCtx = context ?: appContext

        connectJob?.cancel()
        connectJob = null
        pendingConnectAfterProxyScan = false
        isProxyPausedForBackground = false
        isProxyPausedForExternal = false
        clearWebViewProxy(force = true)

        val bypassPool = getBypassServers()
        val prevCurrent = _state.value.currentServer
        if (prevCurrent.kind == ServerKind.BYPASS) {
            lastSelectedBypassServer = prevCurrent
        }
        val nextCurrentServer = lastSelectedBypassServer?.takeIf { candidate ->
            bypassPool.any { it.id == candidate.id }
        } ?: bypassPool.firstOrNull() ?: DEFAULT_SERVERS.first()

        _state.value = _state.value.copy(
            engine = VpnEngine.SMART_BYPASS,
            preferredVpnSubEngine = VpnEngine.SMART_BYPASS,
            currentServer = nextCurrentServer,
            isExternalSystemVpnDetected = isExternalSystemVpnActive(effectiveCtx)
        )
        persistEnginePrefs(VpnEngine.SMART_BYPASS, VpnEngine.SMART_BYPASS)

        if (wasConnected && effectiveCtx != null) {
            connect(effectiveCtx, _state.value.currentServer)
        }
    }

    /**
     * Vô hiệu hóa ngay kết quả IP cũ khi vừa đổi mạng hoặc bật/tắt VPN,
     * đảm bảo app không dùng lại `detectedGeoIp` cũ trong lúc đang xác định lại IP mới.
     */
    fun invalidateIpForNetworkChange(reason: String = "mạng đổi") {
        isIpInvalidatedByNetworkChange = true
        lastRealGeoIp = null
        lastIpCheckTimestampMs = 0L
        com.example.data.AppLogger.info("VPN", "Invalidate GeoIP ($reason)")
        if (isInGameStreamActive || com.example.cloudplay.NetworkOptimizer.status.value.isLowLatencyStreamActive) {
            return
        }
        val isEn = com.example.data.SettingsRepository.config.value.isEnglishUI()
        val checkingDecision = SmartVpnDecision(
            checked = false,
            needsVpn = true,
            userCountryCode = "...",
            userCountryName = if (isEn) "Checking IP..." else "Đang xác định IP...",
            isSupportedRegion = false,
            message = if (isEn) {
                "Network/VPN changed ($reason). Re-checking IP location..."
            } else {
                "Phát hiện thay đổi mạng/VPN ($reason). Đang xác định lại vị trí IP..."
            },
            actionSummary = if (isEn) "Checking IP..." else "Đang xác định IP..."
        )
        _state.value = _state.value.copy(
            detectedGeoIp = null,
            smartDecision = checkingDecision,
            statusMessage = if (isEn) "Checking IP..." else "Đang xác định IP..."
        )
    }

    fun isIpInvalidatedOrChecking(): Boolean = isIpInvalidatedByNetworkChange

    fun isIpStaleForLaunch(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (isIpInvalidatedByNetworkChange) return true
        val realGeo = _state.value.detectedGeoIp?.takeIf { !it.isFromWebView } ?: lastRealGeoIp
        if (realGeo == null) return true
        val checkedAt = if (lastIpCheckTimestampMs > 0L) lastIpCheckTimestampMs else realGeo.timestamp
        return (nowMs - checkedAt) > IP_PRE_LAUNCH_MAX_AGE_MS
    }

    fun onAppForeground() {
        isAppInForeground = true
        val extVpnNow = isExternalSystemVpnActive(appContext)
        if (_state.value.isExternalSystemVpnDetected != extVpnNow) {
            _state.value = _state.value.copy(isExternalSystemVpnDetected = extVpnNow)
        }
        if (isProxyPausedForBackground) {
            isProxyPausedForBackground = false
            val st = _state.value
            if (st.engine == VpnEngine.PROXY_TUNNEL &&
                st.mode == NetworkMode.VPN_JAPAN &&
                !isProxyPausedForExternal &&
                !isServerSecurityBlocked(st.currentServer)
            ) {
                applyMultiServerProxy(st.currentServer)
                com.example.data.AppLogger.info("VPN_SECURITY", "Restore in-app proxy (foreground)")
            }
        }
        if (latencyMonitoringRequested && pingJob?.isActive != true) {
            startLatencyMonitoring()
        }
        if (isInGameStreamActive || com.example.cloudplay.NetworkOptimizer.status.value.isLowLatencyStreamActive) {
            return
        }
        // Nếu đợt kiểm tra IP lúc khởi động vẫn đang chạy và mạng chưa bị đánh dấu thay đổi, không hủy để gọi lặp lần 2
        if (!isIpInvalidatedByNetworkChange && ipCheckJob?.isActive == true) {
            return
        }
        val now = System.currentTimeMillis()
        val hasValidIp = !isIpInvalidatedByNetworkChange && (_state.value.detectedGeoIp != null || lastRealGeoIp != null)
        if (hasValidIp && lastIpCheckTimestampMs > 0L && (now - lastIpCheckTimestampMs) < IP_FOREGROUND_COOLDOWN_MS) {
            return
        }
        checkCurrentIp(reason = "foreground", force = true)
    }

    fun onAppBackground() {
        isAppInForeground = false
        if (_state.value.engine == VpnEngine.PROXY_TUNNEL && isWebViewProxyOverrideActive) {
            isProxyPausedForBackground = true
            clearWebViewProxy()
            com.example.data.AppLogger.info("VPN_SECURITY", "Detach in-app proxy (background)")
        }
        pingJob?.cancel()
        pingJob = null
    }

    fun checkCurrentIp(reason: String = "startup", force: Boolean = false) {
        if (isInGameStreamActive || com.example.cloudplay.NetworkOptimizer.status.value.isLowLatencyStreamActive) {
            return
        }
        val now = System.currentTimeMillis()
        if (!force && !isIpInvalidatedByNetworkChange) {
            if (ipCheckJob?.isActive == true) {
                return
            }
            if (lastIpCheckTimestampMs > 0L &&
                (now - lastIpCheckTimestampMs) < IP_FOREGROUND_COOLDOWN_MS &&
                (_state.value.detectedGeoIp != null || lastRealGeoIp != null)
            ) {
                return
            }
        }
        com.example.data.AppLogger.info("VPN", "Check IP ($reason)")
        ipCheckJob?.cancel()
        ipCheckJob = scope.launch(Dispatchers.IO) {
            if (isInGameStreamActive || com.example.cloudplay.NetworkOptimizer.status.value.isLowLatencyStreamActive) {
                return@launch
            }
            val result = GeoIpDetector.checkCurrentIp()
            if (isInGameStreamActive || com.example.cloudplay.NetworkOptimizer.status.value.isLowLatencyStreamActive) {
                return@launch
            }
            val isEn = com.example.data.SettingsRepository.config.value.isEnglishUI()
            if (result != null) {
                isIpInvalidatedByNetworkChange = false
                lastRealGeoIp = result
                lastIpCheckTimestampMs = System.currentTimeMillis()
                com.example.data.AppLogger.success(
                    "VPN",
                    "IP ok: ${result.countryCode} (${result.countryName}) xCloud=${result.isXboxSupported}"
                )
                updateSmartDecision(result)
            } else {
                isIpInvalidatedByNetworkChange = false
                com.example.data.AppLogger.warn("VPN", "IP check failed (offline/GeoIP timeout)")
                val offlineDecision = SmartVpnDecision(
                    checked = true,
                    needsVpn = false,
                    userCountryCode = "--",
                    userCountryName = if (isEn) "Unknown / Offline" else "Không xác định / Ngoại tuyến",
                    isSupportedRegion = false,
                    message = if (isEn) {
                        "Could not detect network IP (Offline or DNS blocked). You can enable Bypass or select a Server manually."
                    } else {
                        "Không xác định được địa chỉ IP mạng (Mất kết nối hoặc chặn DNS). Bạn có thể bật Bypass hoặc chọn Server thủ công."
                    },
                    actionSummary = if (isEn) "Manual: Select preferred server" else "Thủ công: Chọn máy chủ theo ý muốn"
                )
                _state.value = _state.value.copy(
                    detectedGeoIp = null,
                    smartDecision = offlineDecision,
                    smartVpnPhase = SmartVpnPhase.IDLE,
                    statusMessage = if (isEn) "Offline / Unknown IP" else "Chưa kết nối mạng / Không rõ IP"
                )
            }
        }
    }

    fun updateSmartDecision(geo: GeoIpResult?) {
        val currentGeo = geo ?: _state.value.detectedGeoIp
        val isEn = com.example.data.SettingsRepository.config.value.isEnglishUI()
        if (currentGeo == null) {
            val offlineDecision = SmartVpnDecision(
                checked = true,
                needsVpn = false,
                userCountryCode = "--",
                userCountryName = if (isEn) "Unknown / Offline" else "Không xác định / Ngoại tuyến",
                isSupportedRegion = false,
                message = if (isEn) {
                    "Network IP not yet detected. You can enable Bypass or select a Server manually."
                } else {
                    "Chưa xác định được IP mạng. Bạn có thể bật Bypass hoặc chọn Server thủ công."
                },
                actionSummary = if (isEn) "Manual: Select preferred server" else "Thủ công: Chọn máy chủ theo ý muốn"
            )
            _state.value = _state.value.copy(smartDecision = offlineDecision)
            return
        }

        if (!currentGeo.isFromWebView) {
            isIpInvalidatedByNetworkChange = false
            lastRealGeoIp = currentGeo
            lastIpCheckTimestampMs = currentGeo.timestamp
        }

        val isSupported = currentGeo.isXboxSupported
        val needsVpn = !isSupported
        val decision = SmartVpnDecision(
            checked = true,
            needsVpn = needsVpn,
            userCountryCode = currentGeo.countryCode,
            userCountryName = currentGeo.countryName,
            isSupportedRegion = isSupported,
            message = if (needsVpn) {
                if (isEn) {
                    "! Detected IP ${currentGeo.ip} in ${currentGeo.countryName} ${currentGeo.flagEmoji} (xCloud unsupported). Smart VPN will AUTO TURN ON at launch & AUTO TURN OFF in-game!"
                } else {
                    "! Phát hiện IP ${currentGeo.ip} tại ${currentGeo.countryName} ${currentGeo.flagEmoji} (Chưa hỗ trợ xCloud). Smart VPN sẽ TỰ ĐỘNG BẬT khi mở game & TỰ ĐỘNG TẮT khi vào trận!"
                }
            } else {
                if (isEn) {
                    "✓ Detected IP ${currentGeo.ip} in ${currentGeo.countryName} ${currentGeo.flagEmoji} (xCloud supported). NO VPN NEEDED! Keeping Direct ISP for lowest ping."
                } else {
                    "✓ Phát hiện IP ${currentGeo.ip} tại ${currentGeo.countryName} ${currentGeo.flagEmoji} ĐÃ HỖ TRỢ xCloud. KHÔNG CẦN BẬT VPN! Luôn giữ Direct ISP để đạt Ping thấp nhất."
                }
            },
            actionSummary = if (needsVpn) {
                if (isEn) "Auto: ON at launch ➔ OFF in-game" else "Tự động: BẬT lúc mở game ➔ TẮT khi vào trận"
            } else {
                if (isEn) "Auto: Keep direct network" else "Tự động: Giữ mạng trực tiếp"
            }
        )

        // Khi vùng của người dùng đã được Xbox hỗ trợ (!currentGeo.isFromWebView && isSupported):
        // mặc định đi mạng trực tiếp, không tự bật VPN.
        val isRealSupportedRegion = isSupported && !currentGeo.isFromWebView
        if (isRealSupportedRegion && _state.value.mode != NetworkMode.VPN_JAPAN) {
            clearWebViewProxy()
        }

        // Cập nhật detectedGeoIp trước khi chấm điểm ứng viên để sortServersByUnlockAndPing dùng đúng vị trí mới
        _state.value = _state.value.copy(detectedGeoIp = currentGeo)

        // Tự động chuyển sang quốc gia hỗ trợ Xbox gần người dùng nhất nếu server hiện tại
        // vượt quá giới hạn khoảng cách (> 5.500 km như server Mỹ khi người dùng ở Việt Nam)
        // hoặc chưa xác nhận mở khóa và chưa bị khóa bởi lựa chọn thủ công.
        var updatedCurrentServer = _state.value.currentServer
        val records = _state.value.unlockRecords
        val currentServerStatus = getServerUnlockStatus(updatedCurrentServer, records)
        if (!currentGeo.isFromWebView && !updatedCurrentServer.isCustom) {
            val allServers = getAllServers()
            val isCurrentExceedingDistanceLimit = !RegionalProbeTester.isWithinAutoSelectDistanceLimit(
                server = updatedCurrentServer,
                servers = allServers,
                geo = currentGeo,
                allowTimezoneFallback = true
            )
            val currentCountryTier = RegionalProbeTester.getNearestSupportedCountryTier(
                serverCountryCode = updatedCurrentServer.countryCode,
                servers = allServers,
                geo = currentGeo
            )
            val cfg = com.example.data.SettingsRepository.config.value
            val autoToggleOn = cfg.smartVpnEnabled && cfg.autoBypassEnabled
            val canAutoSwitch = autoToggleOn &&
                !_state.value.userManuallySelectedServer &&
                !updatedCurrentServer.isCustom

            if (canAutoSwitch && (isCurrentExceedingDistanceLimit || (currentServerStatus != RegionUnlockStatus.UNLOCKED && currentCountryTier > 0))) {
                val nearestCountryCandidates = sortServersByUnlockAndPing(
                    servers = allServers.filter {
                        val st = getServerUnlockStatus(it, records)
                        RegionalProbeTester.isWithinAutoSelectDistanceLimit(it, allServers, currentGeo, allowTimezoneFallback = true) &&
                            RegionalProbeTester.getNearestSupportedCountryTier(it.countryCode, allServers, currentGeo) == 0 &&
                            st != RegionUnlockStatus.FAILED && st != RegionUnlockStatus.WRONG_REGION
                    }
                )
                val bestInNearestCountry = nearestCountryCandidates.firstOrNull()
                if (bestInNearestCountry != null && bestInNearestCountry.id != updatedCurrentServer.id) {
                    val prevCode = updatedCurrentServer.countryCode
                    updatedCurrentServer = bestInNearestCountry
                    persistCustomServers(null, _state.value.customServers, bestInNearestCountry)
                    com.example.data.AppLogger.info(
                        "SmartSelect",
                        "Auto-switch $prevCode -> ${bestInNearestCountry.countryCode}: ${bestInNearestCountry.name} (autoToggle=ON)"
                    )
                }
            } else if (!canAutoSwitch && (isCurrentExceedingDistanceLimit || currentServerStatus == RegionUnlockStatus.FAILED)) {
                com.example.data.AppLogger.info(
                    "SmartSelect",
                    "Keep server ${updatedCurrentServer.name} (autoToggle=$autoToggleOn manual=${_state.value.userManuallySelectedServer})"
                )
            }
        }

        val nextPhase = when {
            isSupported -> SmartVpnPhase.DIRECT_SUPPORTED_REGION
            _state.value.mode == NetworkMode.VPN_JAPAN -> SmartVpnPhase.BYPASS_ACTIVE
            _state.value.mode == NetworkMode.DIRECT_NETWORK -> SmartVpnPhase.DIRECT_GAMING
            else -> SmartVpnPhase.IDLE
        }

        _state.value = _state.value.copy(
            currentServer = updatedCurrentServer,
            detectedGeoIp = currentGeo,
            smartDecision = decision,
            smartVpnPhase = nextPhase,
            statusMessage = if (isSupported) {
                if (isEn) {
                    "✓ Valid IP: ${currentGeo.countryName} ${currentGeo.flagEmoji} · No VPN needed (Direct ISP)"
                } else {
                    "✓ IP hợp lệ: ${currentGeo.countryName} ${currentGeo.flagEmoji} · Không cần VPN (Mạng Trực Tiếp)"
                }
            } else {
                if (isEn) {
                    "Smart VPN ready: Auto ON/OFF for IP ${currentGeo.countryName} ${currentGeo.flagEmoji}"
                } else {
                    "Smart VPN sẵn sàng: Tự động Bật/Tắt cho IP ${currentGeo.countryName} ${currentGeo.flagEmoji}"
                }
            }
        )
    }

    /**
     * Determines whether the player actually needs VPN to pass Xbox region check.
     * Ignores spoofed in-WebView GeoIP results so Smart VPN always activates for launch
     * and auto-disconnects once inside the game.
     */
    fun needsVpnToPlay(): Boolean {
        if (isIpInvalidatedByNetworkChange) {
            return true
        }
        val geo = _state.value.detectedGeoIp
        if (geo != null && !geo.isFromWebView) {
            return !geo.isXboxSupported
        }
        val realGeo = lastRealGeoIp
        if (realGeo != null && !realGeo.isFromWebView) {
            return !realGeo.isXboxSupported
        }
        return _state.value.smartDecision.needsVpn
    }

    /**
     * Smart VPN Lifecycle: Auto Turn ON when launching game or opening catalog.
     * Nếu kết quả IP đã cũ hơn ngưỡng `IP_PRE_LAUNCH_MAX_AGE_MS` hoặc vừa có sự kiện đổi mạng/VPN,
     * kiểm tra lại IP trước (với timeout ngắn `IP_PRE_LAUNCH_TIMEOUT_MS`) rồi mới quyết định bật VPN hay đi mạng trực tiếp.
     */
    fun autoTurnOnForLaunch(context: Context) {
        val appCtx = context.applicationContext
        if (isIpStaleForLaunch() && !com.example.cloudplay.NetworkOptimizer.status.value.isLowLatencyStreamActive) {
            if (!isIpInvalidatedByNetworkChange) {
                invalidateIpForNetworkChange("pre-launch")
            }
            com.example.data.AppLogger.info("VPN", "Check IP (pre-launch)")
            ipCheckJob?.cancel()
            ipCheckJob = scope.launch {
                val freshGeo = kotlinx.coroutines.withTimeoutOrNull(IP_PRE_LAUNCH_TIMEOUT_MS) {
                    withContext(Dispatchers.IO) {
                        GeoIpDetector.checkCurrentIp()
                    }
                }
                if (freshGeo != null) {
                    isIpInvalidatedByNetworkChange = false
                    lastRealGeoIp = freshGeo
                    lastIpCheckTimestampMs = System.currentTimeMillis()
                    com.example.data.AppLogger.success(
                        "VPN",
                        "Pre-launch IP ok: ${freshGeo.countryCode} xCloud=${freshGeo.isXboxSupported}"
                    )
                    updateSmartDecision(freshGeo)
                } else {
                    isIpInvalidatedByNetworkChange = false
                    com.example.data.AppLogger.warn(
                        "VPN",
                        "Pre-launch IP timeout (${IP_PRE_LAUNCH_TIMEOUT_MS}ms) -> fallback"
                    )
                }
                applyLaunchNetworkDecision(appCtx)
            }
            return
        }
        applyLaunchNetworkDecision(appCtx)
    }

    private fun applyLaunchNetworkDecision(context: Context) {
        if (!needsVpnToPlay()) {
            ensureDirectNetwork()
            return
        }
        val isEn = com.example.data.SettingsRepository.config.value.isEnglishUI()
        if (_state.value.mode != NetworkMode.VPN_JAPAN) {
            connect(context, _state.value.currentServer)
            _state.value = _state.value.copy(
                mode = NetworkMode.VPN_JAPAN,
                autoBypassTriggered = false,
                smartVpnPhase = SmartVpnPhase.BYPASS_ACTIVE,
                statusMessage = if (isEn) {
                    "Smart VPN: AUTO TURNED ON to unlock game region..."
                } else {
                    "Smart VPN: Đã TỰ ĐỘNG BẬT để mở khóa vùng vào game..."
                }
            )
        } else {
            _state.value = _state.value.copy(
                autoBypassTriggered = false,
                smartVpnPhase = SmartVpnPhase.BYPASS_ACTIVE
            )
        }
    }

    /**
     * Smart VPN Lifecycle: Keep Direct Network if user is in supported region
     */
    fun ensureDirectNetwork() {
        clearWebViewProxy(force = true)
        val isEn = com.example.data.SettingsRepository.config.value.isEnglishUI()
        _state.value = _state.value.copy(
            mode = NetworkMode.DIRECT_NETWORK,
            smartVpnPhase = SmartVpnPhase.DIRECT_SUPPORTED_REGION,
            statusMessage = if (isEn) {
                "Smart VPN: Supported region, keeping Direct ISP"
            } else {
                "Smart VPN: Vị trí hợp lệ, giữ Mạng Trực Tiếp"
            }
        )
    }

    fun setSmartVpnPhase(phase: SmartVpnPhase) {
        if (_state.value.smartVpnPhase == phase) return
        _state.value = _state.value.copy(smartVpnPhase = phase)
    }

    fun onWebViewIpDetected(ip: String, countryCode: String, countryName: String? = null, city: String? = null) {
        GeoIpDetector.onWebViewReported(ip, countryCode, countryName, city)
        val currentGeo = GeoIpDetector.currentGeoIp.value
        if (currentGeo != null && _state.value.engine == VpnEngine.PROXY_TUNNEL && _state.value.mode == NetworkMode.VPN_JAPAN) {
            if (!currentGeo.isXboxSupported) {
                saveServerUnlockRecord(_state.value.currentServer, RegionUnlockStatus.WRONG_REGION, currentGeo.countryCode)
            }
        }
        updateSmartDecision(currentGeo)
    }

    fun onRegionBypassed(info: String) {
        Log.d(TAG, "Xbox Region bypassed via In-WebView Interceptor: $info")
        val currentServer = _state.value.currentServer
        val isEn = com.example.data.SettingsRepository.config.value.isEnglishUI()
        saveServerUnlockRecord(currentServer, RegionUnlockStatus.UNLOCKED, currentServer.countryCode)
        val spoofGeo = GeoIpResult(
            ip = currentServer.ip,
            countryCode = currentServer.countryCode,
            countryName = GeoIpDetector.getCountryDisplayName(currentServer.countryCode),
            city = defaultCityForCountry(currentServer.countryCode),
            flagEmoji = currentServer.flag,
            isXboxSupported = true,
            isFromWebView = true
        )
        lastUnlockFailServerKey = ""
        consecutiveUnlockFailCount = 0
        _state.value = _state.value.copy(
            isBypassActiveInBrowser = true,
            unlockFailPromptServer = null,
            unlockFailSuggestedServer = null,
            unlockFailSuggestedPingMs = null,
            unlockFailConsecutiveCount = 0,
            unlockFailAutoSwitchedFromServer = null,
            detectedGeoIp = spoofGeo,
            smartVpnPhase = SmartVpnPhase.BYPASS_ACTIVE,
            statusMessage = if (isEn) {
                "✓ Xbox Region unlocked! Region: ${currentServer.name} ${currentServer.flag}"
            } else {
                "✓ Đã vượt rào Xbox thành công! Khu vực: ${currentServer.name} ${currentServer.flag}"
            }
        )
    }

    fun connect(context: Context, server: ServerLocation = _state.value.currentServer) {
        connectJob?.cancel()
        connectJob = null
        val bypassTarget = if (server.kind == ServerKind.BYPASS) {
            server
        } else {
            lastSelectedBypassServer ?: getBypassServers().firstOrNull() ?: DEFAULT_SERVERS.first()
        }
        lastSelectedBypassServer = bypassTarget
        preCheckProxyRegion(bypassTarget)
        val isEn = com.example.data.SettingsRepository.config.value.isEnglishUI()
        com.example.data.AppLogger.info(
            "VPN",
            "Connect SMART_BYPASS: ${bypassTarget.name} (${bypassTarget.countryCode} ${bypassTarget.ip}:${bypassTarget.port})"
        )
        _state.value = _state.value.copy(
            engine = VpnEngine.SMART_BYPASS,
            isConnecting = true,
            currentServer = bypassTarget,
            unlockFailPromptServer = null,
            unlockFailSuggestedServer = null,
            unlockFailSuggestedPingMs = null,
            unlockFailAutoSwitchedFromServer = null,
            lastError = null,
            statusMessage = if (isEn) "Connecting to ${bypassTarget.name} ${bypassTarget.flag}..." else "Đang kết nối tới ${bypassTarget.name} ${bypassTarget.flag}..."
        )

        connectJob = scope.launch {
            val isEnNow = com.example.data.SettingsRepository.config.value.isEnglishUI()
            clearWebViewProxy(force = true)

            val targetGeo = GeoIpResult(
                ip = bypassTarget.ip,
                countryCode = bypassTarget.countryCode,
                countryName = GeoIpDetector.getCountryDisplayName(bypassTarget.countryCode),
                city = defaultCityForCountry(bypassTarget.countryCode),
                flagEmoji = bypassTarget.flag,
                isXboxSupported = true,
                isFromWebView = true
            )

            XboxCloudVpnService.startVpn(context, bypassTarget)

            _state.value = _state.value.copy(
                engine = VpnEngine.SMART_BYPASS,
                mode = NetworkMode.VPN_JAPAN,
                currentServer = bypassTarget,
                isConnecting = false,
                autoBypassTriggered = false,
                isBypassActiveInBrowser = true,
                detectedGeoIp = targetGeo,
                statusMessage = if (isEnNow) {
                    "✓ Smart Bypass Active · ${bypassTarget.name} (${bypassTarget.ip})"
                } else {
                    "✓ Đã kích hoạt Smart Bypass · ${bypassTarget.name} (${bypassTarget.ip})"
                }
            )
            com.example.data.AppLogger.success(
                "VPN",
                "Smart Bypass active: ${bypassTarget.name} (${bypassTarget.countryCode})"
            )

            startLatencyMonitoring()
        }
    }

    fun disconnect(context: Context) {
        connectJob?.cancel()
        connectJob = null
        pendingConnectAfterProxyScan = false
        val prevMode = _state.value.mode
        val prevSrv = _state.value.currentServer
        clearWebViewProxy(force = true)
        XboxCloudVpnService.stopVpn(context)
        val isEn = com.example.data.SettingsRepository.config.value.isEnglishUI()
        val nextMode = if (needsVpnToPlay()) NetworkMode.DISCONNECTED else NetworkMode.DIRECT_NETWORK
        _state.value = _state.value.copy(
            mode = nextMode,
            isConnecting = false,
            isBypassActiveInBrowser = false,
            smartVpnPhase = if (needsVpnToPlay()) SmartVpnPhase.IDLE else SmartVpnPhase.DIRECT_SUPPORTED_REGION,
            statusMessage = if (isEn) "Disconnected" else "Đã ngắt kết nối"
        )
        com.example.data.AppLogger.info("VPN", "Disconnect (${prevSrv.name}): ${prevMode.name} -> ${nextMode.name}")
        checkCurrentIp(reason = "vpn-toggle", force = true)
    }

    /**
     * Cycles to the next backup server in the same country if current server fails or loads slowly.
     * Skips servers marked "Không mở khóa" (FAILED) or "Sai vùng" (WRONG_REGION).
     */
    fun switchNextBackupServer(context: Context) {
        val next = confirmSwitchToNextBestServer(context)
        if (next == null) {
            val allServers = getAllServers()
            val fallback = allServers.firstOrNull { it.id != _state.value.currentServer.id } ?: _state.value.currentServer
            selectServer(fallback, context)
        }
    }

    /**
     * Finds and connects to the best valid server in the selected country.
     * Không tự chọn máy chủ "Không mở khóa" (FAILED) hoặc "Sai vùng" (WRONG_REGION).
     * Nếu vùng người dùng đã hỗ trợ Xbox (needsVpnToPlay() == false), giữ mạng trực tiếp.
     */
    fun autoSelectBestServer(countryCode: String, context: Context) {
        if (isInGameStreamActive || com.example.cloudplay.NetworkOptimizer.status.value.isLowLatencyStreamActive) return
        if (!needsVpnToPlay()) {
            ensureDirectNetwork()
            return
        }
        scope.launch {
            val isEn = com.example.data.SettingsRepository.config.value.isEnglishUI()
            val currentEngine = _state.value.engine
            _state.value = _state.value.copy(
                isConnecting = true,
                statusMessage = if (isEn) "Finding optimal $countryCode server..." else "Đang tìm máy chủ $countryCode tối ưu..."
            )

            val records = _state.value.unlockRecords
            val allInCountry = getAllServers().filter { it.countryCode.equals(countryCode, ignoreCase = true) }
            val eligible = allInCountry.filter {
                val st = getServerUnlockStatus(it, records)
                st != RegionUnlockStatus.FAILED && st != RegionUnlockStatus.WRONG_REGION
            }

            if (currentEngine == VpnEngine.SMART_BYPASS) {
                val sortedCandidates = sortServersByUnlockAndPing(
                    servers = eligible,
                    pingMap = emptyMap(),
                    records = records,
                    engine = VpnEngine.SMART_BYPASS
                )
                val best = sortedCandidates.firstOrNull()
                if (best != null) {
                    val lastPlayPing = getLastSessionPingForServer(best)
                    val pingSuffix = if (lastPlayPing > 0) " (${lastPlayPing}ms)" else ""
                    _state.value = _state.value.copy(
                        currentServer = best,
                        statusMessage = if (isEn) "Selected server: ${best.name}$pingSuffix" else "Đã chọn máy chủ: ${best.name}$pingSuffix"
                    )
                    connect(context, best)
                } else {
                    _state.value = _state.value.copy(
                        isConnecting = false,
                        statusMessage = if (isEn) "! No valid unlock server found in $countryCode" else "! Không tìm thấy máy chủ mở khóa hợp lệ trong vùng $countryCode"
                    )
                }
                return@launch
            }

            val tested: List<Pair<ServerLocation, Int>> = kotlinx.coroutines.coroutineScope {
                eligible.map { s ->
                    async(Dispatchers.IO) {
                        val ping = PingTester.testServerPing(s, 1200)
                        Pair(s, ping)
                    }
                }.awaitAll()
            }

            val pingMap = tested.toMap().mapKeys { it.key.id }
            val updatedServerPings = _state.value.serverPings.toMutableMap().apply { putAll(pingMap) }
            _state.value = _state.value.copy(serverPings = updatedServerPings)

            val responsive = tested.filter { it.second > 0 }.map { it.first }
            val sortedCandidates = sortServersByUnlockAndPing(
                servers = responsive,
                pingMap = pingMap,
                records = records,
                engine = currentEngine
            )
            val best: ServerLocation? = sortedCandidates.firstOrNull()
            if (best != null) {
                val bestPing = pingMap[best.id] ?: -1
                _state.value = _state.value.copy(
                    currentServer = best,
                    statusMessage = if (isEn) "Selected best server: ${best.name} (${bestPing}ms)" else "Đã chọn máy chủ tốt nhất: ${best.name} (${bestPing}ms)"
                )
                connect(context, best)
            } else {
                _state.value = _state.value.copy(
                    isConnecting = false,
                    statusMessage = if (isEn) "! No reachable proxy server found in $countryCode" else "! Không đo được proxy phản hồi trong vùng $countryCode"
                )
            }
        }
    }

    private suspend fun findFirstResponsiveServer(countryCode: String): ServerLocation? = withContext(Dispatchers.IO) {
        val records = _state.value.unlockRecords
        val blockedKeys = _state.value.securityBlockedServerKeys
        val isProxyMode = _state.value.engine == VpnEngine.PROXY_TUNNEL
        val pool = if (isProxyMode) getProxyServers() else getBypassServers()
        val rawSameCountry = pool.filter {
            it.countryCode.equals(countryCode, ignoreCase = true) &&
                !isServerSecurityBlocked(it, blockedKeys) &&
                getServerUnlockStatus(it, records) != RegionUnlockStatus.FAILED &&
                getServerUnlockStatus(it, records) != RegionUnlockStatus.WRONG_REGION
        }
        val rawFallbackPool = if (rawSameCountry.isNotEmpty() || !isProxyMode) {
            rawSameCountry
        } else {
            // Ở chế độ Proxy, nếu quốc gia đang chọn chưa có proxy sống thì thử các quốc gia hỗ trợ Xbox khác
            pool.filter {
                !isServerSecurityBlocked(it, blockedKeys) &&
                    getServerUnlockStatus(it, records) != RegionUnlockStatus.FAILED &&
                    getServerUnlockStatus(it, records) != RegionUnlockStatus.WRONG_REGION
            }
        }
        val candidates = sortServersByUnlockAndPing(rawFallbackPool, _state.value.serverPings, records)
        for (server in candidates.take(8)) {
            if (isProxyMode) {
                if (PingTester.verifyRealProxyEndpoint(server.ip, server.port, server.protocol, 1800).ok) {
                    return@withContext server
                }
            } else {
                if (PingTester.isHostReachable(server.ip, server.port, 800)) {
                    return@withContext server
                }
            }
        }
        if (isProxyMode) null else candidates.firstOrNull()
    }

    /**
     * Auto-Bypass Trigger:
     * Disconnects VPN / Clears Proxy to revert to user's direct ISP network
     * WITHOUT page reload, keeping the WebRTC stream uninterrupted!
     */
    fun switchToDirectNetwork(context: Context, triggerSource: String = "Game stream detected") {
        if (_state.value.mode == NetworkMode.DIRECT_NETWORK) return

        // Only clear WebView proxy if PROXY_TUNNEL actually applied a ProxyConfig override;
        // do NOT stop XboxCloudVpnService so Android maintains foreground CPU/Network scheduling priority during gameplay.
        clearWebViewProxy(force = true)

        val isEn = com.example.data.SettingsRepository.config.value.isEnglishUI()
        _state.value = _state.value.copy(
            mode = NetworkMode.DIRECT_NETWORK,
            isConnecting = false,
            autoBypassTriggered = true,
            smartVpnPhase = SmartVpnPhase.DIRECT_GAMING,
            statusMessage = if (isEn) {
                "Smart VPN: AUTO DISCONNECTED VPN ($triggerSource)! Streaming directly via ISP (Lowest Ping)."
            } else {
                "Smart VPN: Đã TỰ ĐỘNG TẮT VPN ($triggerSource)! Đang truyền trực tiếp qua mạng ISP (Ping thấp nhất)."
            }
        )
        com.example.data.AppLogger.success(
            "VPN",
            "Auto-disconnect VPN on game launch ($triggerSource) -> Direct ISP"
        )

        scope.launch(Dispatchers.IO) {
            val directPing = PingTester.measureDirectLatency()
            _state.value = _state.value.copy(
                directLatencyMs = if (directPing > 0) directPing else null
            )
            startLatencyMonitoring()
        }
    }

    fun selectServer(
        server: ServerLocation,
        context: Context? = null,
        isManualSelection: Boolean = true
    ) {
        val oldServer = _state.value.currentServer
        val prevPingServer = activeSinglePingServer
        if (activeSingleServerPingJob?.isActive == true && prevPingServer != null && prevPingServer.id != server.id) {
            activeSingleServerPingJob?.cancel()
            activeSingleServerPingJob = null
            activeSinglePingServer = null
            com.example.data.AppLogger.warn(
                "PING",
                "Cancel ping ${prevPingServer.name} (${prevPingServer.countryCode}) -> ${server.name}"
            )
        }

        val wasConnected = _state.value.mode == NetworkMode.VPN_JAPAN
        val cachedProbe = RegionalProbeTester.getCachedEstimateForServer(server)
        if (server.kind == ServerKind.PROXY) {
            lastSelectedProxyServer = server
        } else {
            lastSelectedBypassServer = server
        }
        if (isManualSelection) {
            cancelPendingUnlockAutoSwitch(reason = "manual-server-select", consumeBudget = false)
        }
        _state.value = _state.value.copy(
            currentServer = server,
            unlockFailPromptServer = null,
            unlockFailPendingAutoSwitchServer = null,
            unlockFailPendingAutoSwitchPingMs = null,
            unlockFailCountdownSeconds = null,
            unlockFailLikelyNonServerCause = false,
            selectedServerProbeEstimate = cachedProbe,
            userManuallySelectedServer = isManualSelection
        )
        if (isManualSelection) {
            sessionAutoUnlockSwitchCount = 0
            setManualSelectionFlag(context ?: appContext, true)
        } else {
            recordAutoSelectionMetadata(context ?: appContext)
        }
        val modeLabel = if (isManualSelection) "manual" else "auto"
        if (oldServer.id != server.id) {
            com.example.data.AppLogger.info(
                "UI",
                "Server ($modeLabel): ${oldServer.name} (${oldServer.countryCode}) -> ${server.name} (${server.countryCode} ${server.ip}:${server.port})"
            )
        } else {
            com.example.data.AppLogger.info(
                "UI",
                "Server reselect ($modeLabel): ${server.name} (${server.countryCode} ${server.ip}:${server.port})"
            )
        }
        persistCustomServers(context, _state.value.customServers, server)
        preCheckProxyRegion(server)
        if (!isInGameStreamActive && !com.example.cloudplay.NetworkOptimizer.status.value.isLowLatencyStreamActive) {
            val gen = measurementGeneration.get()
            activeSinglePingServer = server
            activeSingleServerPingJob = scope.launch(Dispatchers.IO) {
                try {
                    com.example.data.AppLogger.info("PING", "Ping ${server.name} (${server.countryCode}): start")
                    val meas = if (server.kind == ServerKind.PROXY) {
                        val hs = PingTester.verifyRealProxyEndpoint(
                            host = server.ip,
                            port = server.port,
                            protocol = server.protocol,
                            timeoutMs = 2200
                        )
                        if (hs.ok && hs.rttMs > 0) {
                            EndpointPingMeasurement(
                                rttMs = hs.rttMs,
                                minRttMs = hs.rttMs,
                                maxRttMs = hs.rttMs,
                                configuredPort = server.port,
                                measuredPort = server.port,
                                resolvedIp = server.ip,
                                measurementType = PingMeasurementType.TCP_PRIMARY_PORT,
                                status = ServerPingStatus.MEASURED_PRIMARY,
                                isUnstable = hs.rttMs >= 1400
                            )
                        } else {
                            EndpointPingMeasurement(
                                rttMs = -1,
                                configuredPort = server.port,
                                measuredPort = server.port,
                                resolvedIp = server.ip,
                                measurementType = PingMeasurementType.NONE,
                                status = ServerPingStatus.UNREACHABLE,
                                isUnstable = false
                            )
                        }
                    } else {
                        PingTester.measureServerEndpoint(server, timeoutMs = 950, useCache = true)
                    }
                    if (recordMeasurementIfCurrentGeneration(gen, server.id, meas)) {
                        logPingResult(server, meas)
                    }
                    if (com.example.data.SettingsRepository.config.value.enableGlobalpingProbe) {
                        val est = RegionalProbeTester.measureSelectedServerEstimateViaProbe(server)
                        if (est != null && _state.value.currentServer.id == server.id) {
                            _state.value = _state.value.copy(selectedServerProbeEstimate = est)
                        }
                    }
                } finally {
                    if (activeSinglePingServer?.id == server.id) {
                        activeSinglePingServer = null
                    }
                }
            }
        }
        if (wasConnected && context != null) {
            connect(context, server)
        }
    }

    fun addCustomServer(server: ServerLocation) {
        if (GeoIpDetector.isPrivateOrLoopbackIp(server.ip)) {
            com.example.data.AppLogger.error("UI", "Reject private/loopback proxy IP: ${server.ip}:${server.port}")
            return
        }
        val resolvedCc = server.countryCode.trim().uppercase().ifBlank {
            GeoIpDetector.resolveIpCountryCode(server.ip, allowNetworkFallback = false)
        }
        val normalizedServer = server.copy(
            countryCode = resolvedCc,
            flag = GeoIpDetector.getFlagEmoji(resolvedCc),
            azureEndpoint = server.azureEndpoint.trim().ifBlank { GeoIpDetector.getAzureEndpointForCountry(resolvedCc) },
            isCustom = true,
            kind = ServerKind.PROXY
        )
        val updated = _state.value.customServers + normalizedServer
        lastSelectedProxyServer = normalizedServer
        val isProxyModeNow = _state.value.engine == VpnEngine.PROXY_TUNNEL
        val nextCurrent = if (isProxyModeNow) normalizedServer else _state.value.currentServer
        _state.value = _state.value.copy(
            customServers = updated,
            currentServer = nextCurrent,
            unlockFailPromptServer = if (isProxyModeNow) null else _state.value.unlockFailPromptServer
        )
        persistCustomServers(appContext, updated, nextCurrent)
        com.example.data.AppLogger.success("UI", "Add custom proxy: ${normalizedServer.name} (${normalizedServer.countryCode} ${normalizedServer.ip}:${normalizedServer.port})")
        preCheckProxyRegion(normalizedServer)
    }

    fun removeCustomServer(serverId: String) {
        val removed = _state.value.customServers.firstOrNull { it.id == serverId }
        val updated = _state.value.customServers.filterNot { it.id == serverId }
        val newCurrent = if (_state.value.currentServer.id == serverId) {
            if (_state.value.engine == VpnEngine.PROXY_TUNNEL) {
                (updated + _state.value.liveVerifiedServers).firstOrNull()
                    ?: getBypassServers().firstOrNull()
                    ?: DEFAULT_SERVERS[0]
            } else {
                getBypassServers().firstOrNull() ?: DEFAULT_SERVERS[0]
            }
        } else {
            _state.value.currentServer
        }
        _state.value = _state.value.copy(customServers = updated, currentServer = newCurrent)
        persistCustomServers(appContext, updated, newCurrent)
        com.example.data.AppLogger.info("UI", "Remove custom proxy: ${removed?.name ?: serverId}")
    }

    /**
     * Danh sách máy chủ dành riêng cho chế độ Bypass (tải từ GitHub + 9 máy chủ dự phòng tích hợp).
     */
    fun getBypassServers(): List<ServerLocation> {
        val st = _state.value
        val source = if (st.remoteBypassServers.isNotEmpty()) {
            st.remoteBypassServers + DEFAULT_SERVERS
        } else {
            DEFAULT_SERVERS
        }
        return source
            .map { if (it.kind == ServerKind.BYPASS) it else it.copy(kind = ServerKind.BYPASS) }
            .distinctBy { it.addressPortKey.lowercase() }
    }

    /**
     * Danh sách máy chủ dành riêng cho chế độ Proxy (CHỈ gồm Proxy cá nhân + Proxy thật đã vượt qua kiểm tra TLS Xbox).
     * Tuyệt đối KHÔNG trộn máy chủ Bypass hay hạt giống chưa kiểm tra vào danh sách này.
     */
    fun getProxyServers(): List<ServerLocation> {
        val st = _state.value
        val bypassKeys = getBypassServers().map { it.addressPortKey.lowercase() }.toSet()
        return (st.customServers + st.liveVerifiedServers)
            .map { if (it.kind == ServerKind.PROXY) it else it.copy(kind = ServerKind.PROXY) }
            .filter { it.isCustom || it.addressPortKey.lowercase() !in bypassKeys }
            .distinctBy { it.addressPortKey.lowercase() }
    }

    fun getServersForEngine(engine: VpnEngine = _state.value.engine): List<ServerLocation> {
        return getBypassServers()
    }

    fun getAllServers(): List<ServerLocation> {
        return getBypassServers()
    }

    private fun applyMultiServerProxy(primaryServer: ServerLocation) {
        // Ứng dụng chạy duy nhất Smart Bypass — tuyệt đối không gắn Proxy override lên WebView
        clearWebViewProxy(force = true)
    }

    @Volatile
    private var isWebViewProxyOverrideActive: Boolean = false

    @Volatile
    private var isProxyPausedForBackground: Boolean = false

    /**
     * Đảm bảo gỡ sạch Proxy khỏi WebView trên đúng Main Thread.
     */
    private fun clearWebViewProxy(force: Boolean = false) {
        if (!force && !isWebViewProxyOverrideActive) return
        val seq = proxyOpSeq.incrementAndGet()
        runOnMainThread {
            if (seq != proxyOpSeq.get()) return@runOnMainThread
            val supported = runCatching {
                WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
            }.getOrDefault(false)
            if (supported) {
                try {
                    ProxyController.getInstance().clearProxyOverride(proxyExecutor) {
                        Log.d(TAG, "WebView proxy cleared (force=$force)")
                    }
                    isWebViewProxyOverrideActive = false
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to clear WebView proxy", e)
                    com.example.data.AppLogger.error(
                        "VPN",
                        "Clear WebView proxy err: ${com.example.data.AppLogger.shortThrowable(e)}"
                    )
                }
            } else {
                isWebViewProxyOverrideActive = false
            }
        }
    }

    /**
     * Bảo đảm WebView luôn sạch, không dính Proxy override cũ.
     */
    fun ensureWebViewProxyCleanIfNotProxyEngine() {
        isProxyPausedForExternal = false
        isProxyPausedForBackground = false
        clearWebViewProxy(force = true)
    }

    @Volatile
    private var isProxyPausedForExternal: Boolean = false

    fun pauseProxyForExternalNavigation() {
        isProxyPausedForExternal = false
        clearWebViewProxy(force = false)
    }

    fun restoreProxyForGaming() {
        isProxyPausedForExternal = false
        clearWebViewProxy(force = false)
    }

    @Volatile
    private var isInGameStreamActive: Boolean = false

    @Volatile
    private var isAppInForeground: Boolean = true

    @Volatile
    private var latencyMonitoringRequested: Boolean = false

    fun isStreamActive(): Boolean = isInGameStreamActive

    /**
     * Khi bước vào game (`active = true`), lập tức hủy mọi tiến trình quét VPN, đo ping hàng loạt,
     * kiểm tra IP nền và đồng bộ thư viện để nhường 100% CPU + băng thông mạng cho bộ giải mã video phần cứng (Hardware Decoder).
     */
    fun setInGameStreamActive(active: Boolean) {
        isInGameStreamActive = active
        try {
            com.example.data.GameLibraryRepository.setStreamActive(active)
        } catch (_: Exception) {
        }
        if (active) {
            autoSyncLiveJob?.cancel()
            batchPingJob?.cancel()
            lazyPingJob?.cancel()
            ipCheckJob?.cancel()
            networkChangeDebounceJob?.cancel()
            _state.value = _state.value.copy(
                activeStreamServerId = _state.value.currentServer.id,
                isAutoSyncingLiveProxies = false,
                isTestingPings = false
            )
        } else {
            _state.value = _state.value.copy(
                activeStreamServerId = null
            )
            if (isIpInvalidatedByNetworkChange) {
                checkCurrentIp(reason = "net-change", force = true)
            }
        }
        com.example.data.AppLogger.info(
            "STREAM",
            if (active) {
                "Stream start: server=${_state.value.currentServer.name} (bg updates paused)"
            } else {
                "Stream end"
            }
        )
    }

    private fun startLatencyMonitoring() {
        latencyMonitoringRequested = true
        pingJob?.cancel()
        if (!isAppInForeground) {
            pingJob = null
            return
        }
        pingJob = scope.launch(Dispatchers.IO) {
            while (isActive && isAppInForeground) {
                val cur = _state.value
                val isDirect = cur.mode == NetworkMode.DIRECT_NETWORK
                val currentEngine = cur.engine
                val liveWebRtcRtt = com.example.cloudplay.NetworkOptimizer.telemetry.value.rttMs

                if (liveWebRtcRtt > 0) {
                    // Chỉ ghi lại state và cấp phát danh sách pingHistory mới khi độ trễ thực sự thay đổi
                    val prevRtt = if (isDirect) cur.directLatencyMs else cur.latencyMs
                    val lastSample = cur.pingHistory.lastOrNull()
                    if (prevRtt != liveWebRtcRtt || lastSample != liveWebRtcRtt) {
                        val newHistory = (cur.pingHistory + liveWebRtcRtt).takeLast(16)
                        if (isDirect) {
                            _state.value = cur.copy(directLatencyMs = liveWebRtcRtt, pingHistory = newHistory)
                        } else {
                            _state.value = cur.copy(latencyMs = liveWebRtcRtt, pingHistory = newHistory)
                        }
                    }
                } else if (!isInGameStreamActive) {
                    if (isDirect) {
                        val tcpPing = PingTester.measureDirectLatency()
                        if (tcpPing > 0 && _state.value.directLatencyMs != tcpPing) {
                            _state.value = _state.value.copy(directLatencyMs = tcpPing)
                        }
                    } else if (currentEngine == VpnEngine.PROXY_TUNNEL) {
                        val srv = _state.value.currentServer
                        val tcpPing = PingTester.measureServerLatency(srv)
                        if (tcpPing > 0 && (_state.value.latencyMs != tcpPing || _state.value.serverPings[srv.id] != tcpPing)) {
                            val updatedMap = _state.value.serverPings.toMutableMap()
                            updatedMap[srv.id] = tcpPing
                            _state.value = _state.value.copy(latencyMs = tcpPing, serverPings = updatedMap)
                        }
                    }
                }
                delay(if (isInGameStreamActive || liveWebRtcRtt > 0) 10000L else 5000L)
            }
        }
    }
}
