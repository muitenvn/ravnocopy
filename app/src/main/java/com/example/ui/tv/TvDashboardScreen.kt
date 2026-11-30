package com.example.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.cloudplay.NetworkOptimizer
import com.example.cloudplay.RemotePadTvServer
import com.example.data.AppLogger
import com.example.data.AppUiMode
import com.example.data.GameLibraryRepository
import com.example.data.PerfScenario
import com.example.data.PerformanceMonitor
import com.example.data.SessionHistoryRepository
import com.example.data.SettingsRepository
import com.example.data.UpdateCheckState
import com.example.data.UpdateChecker
import com.example.ui.DashboardTab
import com.example.ui.components.AdaptiveConfirmPopupDialog
import com.example.ui.components.AdaptiveLanguagePickerDialog
import com.example.ui.components.GamepadSurfaceController
import com.example.ui.components.GamepadUiNavigation
import com.example.ui.components.GuideSection
import com.example.ui.components.HowToUseGuideDialog
import com.example.ui.components.NoticeCenter
import com.example.ui.components.SmartTranslatorDialog
import com.example.ui.components.WebDownloadPortalDialog
import com.example.vpn.NetworkMode
import com.example.vpn.ServerLocation
import com.example.vpn.VpnManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
fun TvDashboardScreen(
    onLaunchUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val initialVpnState = remember {
        VpnManager.state.value.copy(
            serverPings = emptyMap(),
            serverMeasurements = emptyMap(),
            isTestingPings = false
        )
    }
    val vpnState by VpnManager.dashboardState.collectAsState(initial = initialVpnState)
    val config by SettingsRepository.config.collectAsState()
    val allGames by GameLibraryRepository.games.collectAsState()
    val recentSessions by SessionHistoryRepository.sessions.collectAsState()
    val updateState by UpdateChecker.state.collectAsState()
    val streamRttMs by remember {
        NetworkOptimizer.telemetry.map { it.rttMs }.distinctUntilChanged()
    }.collectAsState(initial = NetworkOptimizer.telemetry.value.rttMs)

    DisposableEffect(context) {
        GamepadUiNavigation.keepFocusVisibleInTvMode = true
        GamepadUiNavigation.onGamepadInteraction()
        RemotePadTvServer.startServerIfNeeded(context)
        RemotePadTvServer.onRemotePadButton = { buttonIndex, pressed, _ ->
            GamepadUiNavigation.dispatchRemotePadButton(buttonIndex, pressed)
        }
        RemotePadTvServer.onRemotePadStick = { xAxisIndex, xVal, yAxisIndex, yVal ->
            if (xAxisIndex == 0 && yAxisIndex == 1) {
                GamepadUiNavigation.dispatchRemotePadStick(xVal, yVal)
            }
        }
        RemotePadTvServer.onRemotePadReleaseAll = {
            GamepadUiNavigation.releaseAllRemotePadInputs()
        }
        onDispose {
            GamepadUiNavigation.keepFocusVisibleInTvMode = false
            GamepadUiNavigation.releaseAllRemotePadInputs()
        }
    }

    val lastSessionPing = remember(vpnState.currentServer, recentSessions) {
        VpnManager.getLastSessionPingForServer(
            server = vpnState.currentServer,
            sessions = recentSessions
        ).takeIf { it > 0 }
    }
    val measuredPingMs: Int? = streamRttMs.takeIf { it > 0 }
        ?: vpnState.directLatencyMs?.takeIf { it > 0 }
        ?: lastSessionPing

    var currentTab by rememberSaveable { mutableStateOf(DashboardTab.HOME) }
    var isFocusInLeftRail by remember { mutableStateOf(false) }

    var showGuideDialog by remember { mutableStateOf(false) }
    var guideInitialSection by remember { mutableStateOf(GuideSection.QUICK_START) }
    var showTranslatorDialog by remember { mutableStateOf(false) }
    var showWebPortalDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showRemotePadDialog by rememberSaveable { mutableStateOf(false) }
    var showSwitchToPhoneConfirm by remember { mutableStateOf(false) }
    val remotePadServerState by RemotePadTvServer.state.collectAsState()
    var lastHandledPairPromptTick by rememberSaveable { mutableLongStateOf(0L) }

    LaunchedEffect(remotePadServerState.pairPromptTick) {
        val tick = remotePadServerState.pairPromptTick
        if (tick > 0L && tick != lastHandledPairPromptTick) {
            lastHandledPairPromptTick = tick
            showRemotePadDialog = true
        }
    }

    val homePrimaryFocusRequester = remember { FocusRequester() }
    val libraryPrimaryFocusRequester = remember { FocusRequester() }
    val serversPrimaryFocusRequester = remember { FocusRequester() }
    val settingsPrimaryFocusRequester = remember { FocusRequester() }
    val activeRailFocusRequester = remember { FocusRequester() }

    // Ghi nhớ vị trí focus gần nhất bên trong từng tab để phím ▶ từ thanh trái đi đúng lại chỗ cũ
    val rememberedTabFocusRequesters = remember { mutableMapOf<DashboardTab, FocusRequester>() }
    var activeSubBackHandler by remember { mutableStateOf<(() -> Boolean)?>(null) }

    var librarySearchFocusTick by remember { mutableIntStateOf(0) }
    var libraryFavoriteToggleTick by remember { mutableIntStateOf(0) }

    fun primaryRequesterForTab(tab: DashboardTab): FocusRequester = when (tab) {
        DashboardTab.HOME -> homePrimaryFocusRequester
        DashboardTab.LIBRARY -> libraryPrimaryFocusRequester
        DashboardTab.SERVERS -> serversPrimaryFocusRequester
        DashboardTab.SETTINGS -> settingsPrimaryFocusRequester
    }

    fun requestFocusIntoTab(tab: DashboardTab) {
        val remembered = rememberedTabFocusRequesters[tab]
        val restored = if (remembered != null) {
            runCatching { remembered.requestFocus() }.isSuccess
        } else {
            false
        }
        if (!restored) {
            runCatching { primaryRequesterForTab(tab).requestFocus() }
        }
    }

    fun switchTab(newTab: DashboardTab, reason: String = "") {
        GamepadUiNavigation.onGamepadInteraction()
        if (currentTab != newTab) {
            activeSubBackHandler = null
            val nextScenario = when (newTab) {
                DashboardTab.HOME -> PerfScenario.HOME
                DashboardTab.LIBRARY -> PerfScenario.LIBRARY
                DashboardTab.SERVERS -> PerfScenario.SERVERS
                DashboardTab.SETTINGS -> PerfScenario.SETTINGS
            }
            PerformanceMonitor.setScenario(nextScenario)
            val suffix = if (reason.isNotBlank()) " ($reason)" else ""
            AppLogger.info("UI", "TV tab: ${currentTab.name} -> ${newTab.name}$suffix")
            currentTab = newTab
        } else {
            requestFocusIntoTab(newTab)
        }
    }

    val isAnyDialogOpen = showGuideDialog ||
        showTranslatorDialog ||
        showWebPortalDialog ||
        showLanguageDialog ||
        showRemotePadDialog ||
        showSwitchToPhoneConfirm
    val activeTabPrimaryFocusRequester = primaryRequesterForTab(currentTab)

    val isPhonePadConnected = remotePadServerState.connectedDeviceId.isNotBlank() ||
        remotePadServerState.connectedDeviceName.isNotBlank()
    val availableUpdate = updateState as? UpdateCheckState.UpdateAvailable

    val currentTabTitle = when (currentTab) {
        DashboardTab.HOME -> stringResource(R.string.tab_home)
        DashboardTab.LIBRARY -> stringResource(R.string.tab_library)
        DashboardTab.SERVERS -> stringResource(R.string.tab_servers)
        DashboardTab.SETTINGS -> stringResource(R.string.tab_settings)
    }

    GamepadSurfaceController(
        enabled = !isAnyDialogOpen,
        defaultFocusRequester = activeTabPrimaryFocusRequester,
        onPreviousTab = {
            val tabs = DashboardTab.entries
            val prevIdx = (tabs.indexOf(currentTab) - 1 + tabs.size) % tabs.size
            switchTab(tabs[prevIdx], "LB")
        },
        onNextTab = {
            val tabs = DashboardTab.entries
            val nextIdx = (tabs.indexOf(currentTab) + 1) % tabs.size
            switchTab(tabs[nextIdx], "RB")
        },
        onBackPress = {
            // B luôn lùi đúng một cấp: nội bộ tab -> thanh trái -> Trang chủ
            val handledInsideTab = activeSubBackHandler?.invoke() == true
            if (!handledInsideTab) {
                if (!isFocusInLeftRail) {
                    val movedToRail = runCatching { activeRailFocusRequester.requestFocus() }.isSuccess
                    if (!movedToRail && currentTab != DashboardTab.HOME) {
                        switchTab(DashboardTab.HOME, "nút B")
                    }
                } else if (currentTab != DashboardTab.HOME) {
                    switchTab(DashboardTab.HOME, "nút B")
                }
            }
        },
        onSecondaryX = {
            when (currentTab) {
                DashboardTab.HOME -> {
                    // Không gán X bật/tắt VPN ở Trang chủ để tránh bấm nhầm làm đổi mạng
                }
                DashboardTab.LIBRARY -> {
                    librarySearchFocusTick++
                }
                DashboardTab.SERVERS -> {
                    if (!vpnState.isTestingPings) {
                        AppLogger.info("UI", "TV key X: Ping servers")
                        VpnManager.testAllServers(
                            autoPickBest = false,
                            context = context,
                            forceRefresh = true,
                            reason = "phím X tay cầm trên tab Máy chủ (TV)"
                        )
                    }
                }
                DashboardTab.SETTINGS -> {}
            }
        },
        onSecondaryY = {
            when (currentTab) {
                DashboardTab.HOME -> {
                    AppLogger.info("UI", "TV key Y: Open Xbox Cloud")
                    onLaunchUrl(config.targetRegionUrl)
                }
                DashboardTab.LIBRARY -> {
                    libraryFavoriteToggleTick++
                }
                DashboardTab.SERVERS,
                DashboardTab.SETTINGS -> {}
            }
        },
        modifier = modifier
            .fillMaxSize()
            .background(TvBg)
            .testTag("tv_dashboard_screen")
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val scale = computeTvScale(maxWidth, maxHeight, fontScale)
            // Vùng an toàn TV (overscan safe area ~3-4%) tránh bị mép TV cắt
            val safePadH = (28.dp * scale).coerceIn(16.dp, 38.dp)
            val safePadV = (20.dp * scale).coerceIn(12.dp, 28.dp)
            val railGap = (20.dp * scale).coerceIn(12.dp, 26.dp)

            LaunchedEffect(currentTab) {
                GamepadUiNavigation.onGamepadInteraction()
                delay(28)
                requestFocusIntoTab(currentTab)
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = safePadH, vertical = safePadV)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    TvLeftNavigationRail(
                        currentTab = currentTab,
                        config = config,
                        vpnState = vpnState,
                        measuredPingMs = measuredPingMs,
                        scale = scale,
                        activeRailFocusRequester = activeRailFocusRequester,
                        onSelectTab = { switchTab(it) },
                        onMoveRightIntoTab = { requestFocusIntoTab(currentTab) },
                        onRailFocusChanged = { hasFocus -> isFocusInLeftRail = hasFocus },
                        onRequestSwitchToPhoneUi = { showSwitchToPhoneConfirm = true },
                        onVpnChipClick = { switchTab(DashboardTab.SERVERS, "bấm chip VPN") }
                    )

                    Spacer(modifier = Modifier.width(railGap))

                    val onSelectServerStable = remember(context) {
                        { srv: ServerLocation -> VpnManager.selectServer(srv, context) }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        // Đầu trang thống nhất: Tiêu đề màn + MỘT dải trạng thái ở góc phải
                        TvTopStatusHeader(
                            title = currentTabTitle,
                            vpnState = vpnState,
                            measuredPingMs = measuredPingMs,
                            isPhonePadConnected = isPhonePadConnected,
                            availableUpdate = availableUpdate,
                            scale = scale,
                            onOpenServers = { switchTab(DashboardTab.SERVERS, "dải trạng thái") },
                            onToggleBypass = {
                                if (vpnState.mode != NetworkMode.DISCONNECTED) {
                                    VpnManager.disconnect(context)
                                } else {
                                    VpnManager.connect(context)
                                }
                            },
                            onOpenRemotePad = { showRemotePadDialog = true },
                            onRequestSwitchToPhoneUi = { showSwitchToPhoneConfirm = true }
                        )

                        Spacer(modifier = Modifier.height((14.dp * scale).coerceAtLeast(10.dp)))

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            when (currentTab) {
                                DashboardTab.HOME -> {
                                    TvHomeScreen(
                                        config = config,
                                        vpnState = vpnState,
                                        featuredGames = allGames,
                                        scale = scale,
                                        defaultFocusRequester = homePrimaryFocusRequester,
                                        onRememberFocus = { req ->
                                            rememberedTabFocusRequesters[DashboardTab.HOME] = req
                                        },
                                        onOpenXboxCloud = { onLaunchUrl(config.targetRegionUrl) },
                                        onLaunchGame = { rawUrl ->
                                            onLaunchUrl(
                                                SettingsRepository.formatXboxUrlWithLocale(
                                                    rawUrl,
                                                    config.getEffectiveLocale(),
                                                    config.xboxWebUiMode
                                                )
                                            )
                                        },
                                        onConnectVpn = { VpnManager.connect(context) },
                                        onDisconnectVpn = { VpnManager.disconnect(context) },
                                        onNavigateToLibrary = { switchTab(DashboardTab.LIBRARY, "từ Trang chủ TV") },
                                        onOpenLanguagePicker = { showLanguageDialog = true },
                                        onOpenTranslator = { showTranslatorDialog = true },
                                        onOpenWebPortal = { showWebPortalDialog = true },
                                        onOpenGuide = { section ->
                                            guideInitialSection = section
                                            showGuideDialog = true
                                        },
                                        onRequestSwitchToPhoneUi = { showSwitchToPhoneConfirm = true }
                                    )
                                }
                                DashboardTab.LIBRARY -> {
                                    TvLibraryScreen(
                                        config = config,
                                        games = allGames,
                                        scale = scale,
                                        defaultFocusRequester = libraryPrimaryFocusRequester,
                                        focusSearchTrigger = librarySearchFocusTick,
                                        favoriteToggleTrigger = libraryFavoriteToggleTick,
                                        onRememberFocus = { req ->
                                            rememberedTabFocusRequesters[DashboardTab.LIBRARY] = req
                                        },
                                        onRegisterSubBackHandler = { handler ->
                                            activeSubBackHandler = handler
                                        },
                                        onLaunchGame = { rawUrl ->
                                            onLaunchUrl(
                                                SettingsRepository.formatXboxUrlWithLocale(
                                                    rawUrl,
                                                    config.getEffectiveLocale(),
                                                    config.xboxWebUiMode
                                                )
                                            )
                                        }
                                    )
                                }
                                DashboardTab.SERVERS -> {
                                    TvServersScreen(
                                        config = config,
                                        currentServer = vpnState.currentServer,
                                        onSelectServer = onSelectServerStable,
                                        isTabActive = true,
                                        scale = scale,
                                        defaultFocusRequester = serversPrimaryFocusRequester,
                                        onRememberFocus = { req ->
                                            rememberedTabFocusRequesters[DashboardTab.SERVERS] = req
                                        }
                                    )
                                }
                                DashboardTab.SETTINGS -> {
                                    TvSettingsScreen(
                                        config = config,
                                        vpnState = vpnState,
                                        scale = scale,
                                        defaultFocusRequester = settingsPrimaryFocusRequester,
                                        onMoveLeftToRail = {
                                            runCatching { activeRailFocusRequester.requestFocus() }
                                        },
                                        onRememberFocus = { req ->
                                            rememberedTabFocusRequesters[DashboardTab.SETTINGS] = req
                                        },
                                        onRegisterSubBackHandler = { handler ->
                                            activeSubBackHandler = handler
                                        },
                                        onRequestSwitchToPhoneUi = { showSwitchToPhoneConfirm = true },
                                        onOpenGuide = { section ->
                                            guideInitialSection = section
                                            showGuideDialog = true
                                        },
                                        onClearCookies = {
                                            android.webkit.CookieManager.getInstance().removeAllCookies(null)
                                            android.webkit.WebStorage.getInstance().deleteAllData()
                                            NoticeCenter.success(
                                                context.getString(R.string.notice_cleared_xbox_login)
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height((10.dp * scale).coerceAtLeast(6.dp)))

                val hintSelect = stringResource(R.string.tv_hint_select)
                val hintBack = stringResource(R.string.tv_hint_back)
                val hintSwitchTab = stringResource(R.string.tv_hint_switch_tab)
                val hintXboxBrowser = stringResource(R.string.tv_hint_xbox_browser)
                val hintPlay = stringResource(R.string.tv_hint_play)
                val hintSearch = stringResource(R.string.tv_hint_search)
                val hintFavorite = stringResource(R.string.tv_hint_favorite)
                val hintRetestPing = stringResource(R.string.tv_hint_retest_ping)
                val hintSelectToggle = stringResource(R.string.tv_hint_select_toggle)
                val hintAdjust = stringResource(R.string.tv_hint_adjust)

                val bottomHints = remember(
                    currentTab,
                    hintSelect,
                    hintBack,
                    hintSwitchTab,
                    hintXboxBrowser,
                    hintPlay,
                    hintSearch,
                    hintFavorite,
                    hintRetestPing,
                    hintSelectToggle,
                    hintAdjust
                ) {
                    when (currentTab) {
                        DashboardTab.HOME -> listOf(
                            TvKeyHint(listOf("A" to TvKeyABg), hintSelect),
                            TvKeyHint(listOf("B" to TvKeyBBg), hintBack),
                            TvKeyHint(listOf("LB" to TvSurface2, "RB" to TvSurface2), hintSwitchTab),
                            TvKeyHint(listOf("Y" to TvKeyYBg), hintXboxBrowser)
                        )
                        DashboardTab.LIBRARY -> listOf(
                            TvKeyHint(listOf("A" to TvKeyABg), hintPlay),
                            TvKeyHint(listOf("B" to TvKeyBBg), hintBack),
                            TvKeyHint(listOf("LB" to TvSurface2, "RB" to TvSurface2), hintSwitchTab),
                            TvKeyHint(listOf("X" to TvKeyXBg), hintSearch),
                            TvKeyHint(listOf("Y" to TvKeyYBg), hintFavorite)
                        )
                        DashboardTab.SERVERS -> listOf(
                            TvKeyHint(listOf("A" to TvKeyABg), hintSelect),
                            TvKeyHint(listOf("B" to TvKeyBBg), hintBack),
                            TvKeyHint(listOf("LB" to TvSurface2, "RB" to TvSurface2), hintSwitchTab),
                            TvKeyHint(listOf("X" to TvKeyXBg), hintRetestPing)
                        )
                        DashboardTab.SETTINGS -> listOf(
                            TvKeyHint(listOf("A" to TvKeyABg), hintSelectToggle),
                            TvKeyHint(listOf("B" to TvKeyBBg), hintBack),
                            TvKeyHint(listOf("LB" to TvSurface2, "RB" to TvSurface2), hintSwitchTab),
                            TvKeyHint(listOf("←" to TvSurface2, "→" to TvSurface2), hintAdjust)
                        )
                    }
                }

                TvBottomKeyHintBar(
                    hints = bottomHints,
                    scale = scale
                )
            }
        }
    }

    if (showSwitchToPhoneConfirm) {
        AdaptiveConfirmPopupDialog(
            title = stringResource(R.string.confirm_switch_phone_title),
            message = stringResource(R.string.confirm_switch_phone_msg),
            confirmText = stringResource(R.string.confirm_switch_phone_btn),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                showSwitchToPhoneConfirm = false
                AppLogger.info("UI", "TV dashboard: Confirmed switch to Phone UI")
                SettingsRepository.updateAppUiMode(AppUiMode.PHONE)
            },
            onDismiss = { showSwitchToPhoneConfirm = false },
            dialogTestTag = "confirm_switch_phone_dialog",
            confirmButtonTestTag = "confirm_switch_phone_ok_button",
            dismissButtonTestTag = "confirm_switch_phone_cancel_button",
            defaultFocusOnDismiss = true
        )
    }

    if (showLanguageDialog) {
        val isEnUi = config.isEnglishUI()
        AdaptiveLanguagePickerDialog(
            currentLanguage = config.appLanguage,
            isEnUi = isEnUi,
            titleText = stringResource(R.string.menu_app_language_title),
            closeText = stringResource(R.string.notice_btn_dismiss),
            onSelectLanguage = { langOption ->
                showLanguageDialog = false
                SettingsRepository.updateAppLanguage(langOption)
                NoticeCenter.success("✓ ${langOption.flag} ${langOption.title}")
            },
            onDismiss = { showLanguageDialog = false }
        )
    }

    if (showGuideDialog) {
        HowToUseGuideDialog(
            initialSection = guideInitialSection,
            onDismiss = { showGuideDialog = false }
        )
    }

    if (showTranslatorDialog) {
        SmartTranslatorDialog(
            onDismissRequest = { showTranslatorDialog = false }
        )
    }

    if (showWebPortalDialog) {
        WebDownloadPortalDialog(
            onDismiss = { showWebPortalDialog = false }
        )
    }

    if (showRemotePadDialog) {
        TvRemotePadDialog(
            config = config,
            onDismiss = { showRemotePadDialog = false }
        )
    }
}
