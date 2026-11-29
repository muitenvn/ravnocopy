package com.example.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.stringResource
import com.example.R
import com.example.cloudplay.BannerType
import com.example.cloudplay.GamepadDetector
import com.example.cloudplay.StreamBannerKind
import com.example.cloudplay.StreamController
import com.example.cloudplay.XboxBridge
import com.example.data.SettingsRepository
import com.example.ui.components.FloatingHud
import com.example.ui.components.InGameNoticeHost
import com.example.ui.components.NoticeAction
import com.example.ui.components.NoticeItem
import com.example.ui.components.NoticePriority
import com.example.ui.components.NoticeSeverity
import com.example.ui.components.NoticeSlot
import com.example.ui.components.PopupButtonVariant
import com.example.ui.components.VirtualGamepadOverlay
import com.example.ui.theme.DirectCyan
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.XboxCardBorder
import com.example.ui.theme.XboxNeonGreen
import com.example.ui.theme.XboxSurface
import com.example.vpn.NetworkMode
import com.example.vpn.VpnManager

private const val EDGE_DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36 Edg/135.0.0.0"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CloudBrowserScreen(
    initialUrl: String,
    streamController: StreamController,
    onNavigateBackToDashboard: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val currentServer by remember {
        VpnManager.state.map { it.currentServer }.distinctUntilChanged()
    }.collectAsState(initial = VpnManager.state.value.currentServer)
    val isBypassModeActive by remember {
        VpnManager.state.map { it.mode != NetworkMode.DIRECT_NETWORK }.distinctUntilChanged()
    }.collectAsState(initial = VpnManager.state.value.mode != NetworkMode.DIRECT_NETWORK)
    val hasUnlockFailPrompt by remember {
        VpnManager.state.map { it.unlockFailPromptServer != null }.distinctUntilChanged()
    }.collectAsState(initial = VpnManager.state.value.unlockFailPromptServer != null)
    val config by SettingsRepository.config.collectAsState()
    val streamUiState by remember(streamController) {
        streamController.uiState.distinctUntilChanged { old, new ->
            old.isGameActive == new.isGameActive &&
                old.isStreamConnected == new.isStreamConnected &&
                old.gameTitle == new.gameTitle &&
                old.gameImageUrl == new.gameImageUrl &&
                old.currentUrl == new.currentUrl &&
                old.shortcutVirtualPadOverrideTick == new.shortcutVirtualPadOverrideTick &&
                old.shortcutToggleRecordingTick == new.shortcutToggleRecordingTick
        }
    }.collectAsState(initial = streamController.uiState.value)

    val gamepadDetector = remember { GamepadDetector(context) }
    val gamepadStatus by gamepadDetector.status.collectAsState()

    val activity = remember(context) {
        var ctx = context
        while (ctx is android.content.ContextWrapper) {
            if (ctx is android.app.Activity) break
            ctx = ctx.baseContext
        }
        ctx as? android.app.Activity
    }

    var webViewInstance by remember { mutableStateOf<WebView?>(null) }
    var bridgeInstance by remember { mutableStateOf<XboxBridge?>(null) }
    var pageLoadingProgress by remember { mutableFloatStateOf(0f) }
    var isPageLoading by remember { mutableStateOf(true) }
    var showQuickSettingsDialog by remember { mutableStateOf(false) }
    var showTranslatorDialog by remember { mutableStateOf(false) }
    var expandInGameRecording by rememberSaveable { mutableStateOf(false) }
    var lastXboxUrl by remember { mutableStateOf(initialUrl) }
    var currentMainFrameUrl by remember { mutableStateOf(initialUrl) }
    var showReturnButton by remember { mutableStateOf(false) }
    var webViewSessionKey by remember { mutableStateOf(0) }
    var activeSessionInitialUrl by remember(initialUrl) { mutableStateOf(initialUrl) }
    var exitPreviewArmedAtMs by remember { mutableStateOf(0L) }
    var exitPreviewOptOutStartedAtMs by remember { mutableStateOf(0L) }
    var exitPreviewSavedGameUrl by remember { mutableStateOf("") }
    var exitPreviewSavedGameTitle by remember { mutableStateOf("") }
    var lastVisitedGameUrl by remember(initialUrl) {
        mutableStateOf(
            if (initialUrl.contains("/play/games/", ignoreCase = true) ||
                initialUrl.contains("/products/", ignoreCase = true) ||
                initialUrl.contains("/games/", ignoreCase = true) ||
                initialUrl.contains("/launch/", ignoreCase = true)
            ) initialUrl else ""
        )
    }
    var suppressLoadingOverlayAfterExitPreview by remember { mutableStateOf(false) }
    var bounceTrackedGameKey by remember { mutableStateOf("") }
    var consecutiveClassicBounceCount by remember { mutableStateOf(0) }
    var classicBounceLoopStopped by remember { mutableStateOf(false) }
    var classicAutoRetryUsedThisSession by remember { mutableStateOf(false) }
    var proxyErrorAutoReloadUsedThisSession by remember { mutableStateOf(false) }
    var isClassicBounceBannerDismissed by remember { mutableStateOf(false) }
    var lastSeenWebMarketLocale by remember { mutableStateOf("") }
    var dismissedAtWebMarket by remember { mutableStateOf("") }
    var isAwaitingOrOnClassicSurface by remember { mutableStateOf(false) }
    var lastClassicSwitchElapsedMs by remember { mutableStateOf(0L) }
    var classicSwitchAwaitingClassicStart by remember { mutableStateOf(false) }
    var classicSwitchInitiatedElapsedMs by remember { mutableStateOf(0L) }
    var lastLoggedClassicDecisionKey by remember { mutableStateOf("") }

    val extractXboxUrlMarketLocale: (String) -> String = { rawUrl ->
        try {
            val u = android.net.Uri.parse(rawUrl)
            val seg0 = u.pathSegments?.firstOrNull().orEmpty()
            val localeRegex = Regex("^[a-zA-Z]{2}-[a-zA-Z]{2}$")
            when {
                localeRegex.matches(seg0) -> seg0.lowercase()
                else -> {
                    val qMkt = (u.getQueryParameter("mkt") ?: u.getQueryParameter("locale") ?: u.getQueryParameter("hl")).orEmpty()
                    if (Regex("^[a-zA-Z]{2}(-[a-zA-Z]{2})?$").matches(qMkt)) qMkt.lowercase() else ""
                }
            }
        } catch (_: Exception) {
            ""
        }
    }

    val resolveBounceGameIdentity: (List<String>) -> String = { candidates ->
        var found = ""
        for (raw in candidates) {
            if (raw.isBlank()) continue
            val pid = com.example.data.GameLibraryRepository.extractProductId(raw)
            if (pid.isNotBlank()) {
                found = pid.lowercase()
                break
            }
            val slug = Regex("/play/(?:games|launch)/([^/?#]+)", RegexOption.IGNORE_CASE)
                .find(raw)?.groupValues?.getOrNull(1)?.lowercase().orEmpty()
            if (slug.isNotBlank()) {
                found = slug
                break
            }
            val prodSlug = Regex("/products/([^/?#]+)", RegexOption.IGNORE_CASE)
                .find(raw)?.groupValues?.getOrNull(1)?.lowercase().orEmpty()
            if (prodSlug.isNotBlank()) {
                found = prodSlug
                break
            }
        }
        if (found.isBlank()) {
            found = streamController.uiState.value.gameTitle?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: "xbox_catalog"
        }
        found
    }

    LaunchedEffect(streamUiState.currentUrl) {
        val u = streamUiState.currentUrl
        if (u.contains("/play/games/", ignoreCase = true) ||
            u.contains("/products/", ignoreCase = true) ||
            u.contains("/games/", ignoreCase = true) ||
            u.contains("/launch/", ignoreCase = true)
        ) {
            lastVisitedGameUrl = u
        }
    }

    DisposableEffect(showQuickSettingsDialog, showTranslatorDialog) {
        com.example.ui.components.GamepadUiNavigation.shouldRouteToAppUi =
            showQuickSettingsDialog || showTranslatorDialog
        onDispose {
            com.example.ui.components.GamepadUiNavigation.shouldRouteToAppUi = true
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var isLifecycleResumed by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner, webViewInstance, context) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> {
                    isLifecycleResumed = false
                    try {
                        webViewInstance?.evaluateJavascript(
                            "if (window.__cpGyroClear) window.__cpGyroClear(); if (window.__setAppInBackground) window.__setAppInBackground(true);",
                            null
                        )
                        webViewInstance?.onPause()
                        webViewInstance?.pauseTimers()
                    } catch (_: Exception) {}
                }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    isLifecycleResumed = true
                    try {
                        webViewInstance?.onResume()
                        webViewInstance?.resumeTimers()
                        webViewInstance?.evaluateJavascript(
                            "if (window.__setAppInBackground) window.__setAppInBackground(false);",
                            null
                        )
                    } catch (_: Exception) {}
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        val powerManager = context.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
        val thermalListener = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q && powerManager != null) {
            val l = android.os.PowerManager.OnThermalStatusChangedListener { status ->
                val isHot = status >= android.os.PowerManager.THERMAL_STATUS_MODERATE
                try {
                    webViewInstance?.evaluateJavascript(
                        "if (window.__setDeviceThermalThrottled) window.__setDeviceThermalThrottled($isHot);",
                        null
                    )
                } catch (_: Exception) {}
            }
            try {
                powerManager.addThermalStatusListener(l)
            } catch (_: Exception) {}
            l
        } else null

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q && powerManager != null && thermalListener != null) {
                try {
                    powerManager.removeThermalStatusListener(thermalListener)
                } catch (_: Exception) {}
            }
        }
    }

    LaunchedEffect(initialUrl) {
        VpnManager.resetSessionAutoUnlockBudget("browser-session-open")
        classicAutoRetryUsedThisSession = false
        proxyErrorAutoReloadUsedThisSession = false
    }

    LaunchedEffect(config.smartVpnEnabled, config.autoBypassEnabled) {
        if (!config.smartVpnEnabled || !config.autoBypassEnabled) {
            VpnManager.cancelPendingUnlockAutoSwitch(reason = "auto-toggle-turned-off", consumeBudget = false)
        }
    }

    LaunchedEffect(streamUiState.isStreamConnected, streamUiState.isGameActive, currentMainFrameUrl) {
        val launchingOrPlaying = streamUiState.isStreamConnected ||
            streamUiState.isGameActive ||
            currentMainFrameUrl.contains("/launch/", ignoreCase = true)
        VpnManager.setBrowserLaunchingOrPlaying(launchingOrPlaying)
    }

    DisposableEffect(activity) {
        VpnManager.ensureWebViewProxyCleanIfNotProxyEngine()
        VpnManager.setInGameStreamActive(true)
        (activity as? com.example.MainActivity)?.applyImmersiveFullscreen(true)
        onDispose {
            VpnManager.setBrowserLaunchingOrPlaying(false)
            VpnManager.cancelPendingUnlockAutoSwitch(reason = "browser-disposed", consumeBudget = false)
            VpnManager.setInGameStreamActive(false)
            com.example.cloudplay.ZeroLagScreenRecorder.stopRecording(context)
            gamepadDetector.release()
            bridgeInstance?.release()
            bridgeInstance = null
            streamController.release()
            com.example.cloudplay.QualityAdapter.setWebView(null)
            webViewInstance?.apply {
                stopLoading()
                destroy()
            }
            webViewInstance = null
            (activity as? com.example.MainActivity)?.let { mainAct ->
                mainAct.applyImmersiveFullscreen(false)
                mainAct.resetOrientation()
            }
        }
    }

    var pendingAppNavReason by remember { mutableStateOf<String?>(null) }

    val returnToGame: () -> Unit = {
        val webView = webViewInstance
        if (webView != null) {
            val history = webView.copyBackForwardList()
            val currentIndex = history.currentIndex
            var targetOffset: Int? = null
            var historyTargetUrl: String? = null

            // Tìm mục gần nhất trong lịch sử duyệt có host thuộc xbox.com
            for (i in (currentIndex - 1) downTo 0) {
                val item = history.getItemAtIndex(i)
                val itemUrl = item?.url
                if (XboxBridge.isXboxHost(itemUrl)) {
                    targetOffset = i - currentIndex
                    historyTargetUrl = itemUrl
                    break
                }
            }

            if (targetOffset != null && webView.canGoBackOrForward(targetOffset)) {
                pendingAppNavReason = "return-history($targetOffset -> ${com.example.data.AppLogger.safeUrlHostPath(historyTargetUrl)})"
                com.example.data.AppLogger.info(
                    "RESET",
                    "Return to game (history $targetOffset): ${com.example.data.AppLogger.safeUrlHostPath(historyTargetUrl)} mode=${config.xboxWebUiMode.name}"
                )
                webView.goBackOrForward(targetOffset)
            } else {
                val targetUrl = if (lastXboxUrl.isNotBlank()) lastXboxUrl else initialUrl
                pendingAppNavReason = "return-loadUrl"
                com.example.data.AppLogger.info(
                    "RESET",
                    "Return to game (loadUrl): ${com.example.data.AppLogger.safeUrlHostPath(targetUrl)} mode=${config.xboxWebUiMode.name} src=${if (lastXboxUrl.isNotBlank()) "lastXboxUrl" else "initialUrl"}"
                )
                webView.loadUrl(targetUrl)
            }
        }
        showReturnButton = false
        VpnManager.restoreProxyForGaming()
    }

    val isCellular by remember {
        com.example.cloudplay.NetworkOptimizer.status.map { it.isCellular }.distinctUntilChanged()
    }.collectAsState(initial = com.example.cloudplay.NetworkOptimizer.status.value.isCellular)
    val effectiveBitrateMbps by remember {
        com.example.cloudplay.NetworkOptimizer.status.map { it.effectiveBitrateMbps }.distinctUntilChanged()
    }.collectAsState(initial = com.example.cloudplay.NetworkOptimizer.status.value.effectiveBitrateMbps)

    val effectiveLocale = config.getEffectiveLocale()
    val effectiveTranslate = config.isEffectiveTranslateEnabled()
    var lastAppliedUiMode by remember { mutableStateOf(config.xboxWebUiMode) }

    val isStreamActiveNow: (String) -> Boolean = { urlHint ->
        val st = streamController.uiState.value
        val activeUrl = urlHint.ifBlank { webViewInstance?.url ?: currentMainFrameUrl }
        st.isStreamConnected ||
            st.isGameActive ||
            activeUrl.contains("/play/launch/", ignoreCase = true) ||
            activeUrl.contains("/launch/", ignoreCase = true)
    }

    val computeEffectiveAutoExitJsAllowed: (String) -> Boolean = { urlHint ->
        val liveCfg = SettingsRepository.config.value
        liveCfg.autoExitPreviewHandlerEnabled &&
            liveCfg.xboxWebUiMode == com.example.data.XboxWebUiMode.CLASSIC &&
            !classicBounceLoopStopped &&
            !isStreamActiveNow(urlHint)
    }

    val syncAutoExitJsFlag: (WebView?, String) -> Unit = { targetView, urlHint ->
        val allowed = computeEffectiveAutoExitJsAllowed(urlHint)
        targetView?.evaluateJavascript(
            "if (window.__setAutoExitPreviewEnabled) window.__setAutoExitPreviewEnabled($allowed);",
            null
        )
    }

    val resolveActiveSessionGameClassicUrl: () -> String? = {
        val liveLocale = SettingsRepository.config.value.getEffectiveLocale()
        val curUrl = webViewInstance?.url ?: currentMainFrameUrl
        val liveStreamUrl = streamController.uiState.value.currentUrl
        val bestTitleHint = exitPreviewSavedGameTitle
            .ifBlank { streamController.uiState.value.gameTitle.orEmpty() }
            .ifBlank { webViewInstance?.title.orEmpty() }

        val candidateUrls = listOf(
            exitPreviewSavedGameUrl,
            lastVisitedGameUrl,
            liveStreamUrl,
            curUrl,
            lastXboxUrl,
            initialUrl
        )
        var resolvedGameClassicUrl: String? = null
        for (candidate in candidateUrls) {
            if (candidate.isBlank()) continue
            val isSpecificGameCandidate = candidate.contains("/play/games/", ignoreCase = true) ||
                candidate.contains("/products/", ignoreCase = true) ||
                candidate.contains("/games/", ignoreCase = true) ||
                candidate.contains("/launch/", ignoreCase = true)
            if (!isSpecificGameCandidate) continue
            val directResolved = com.example.data.GameLibraryRepository.resolveClassicGameUrl(
                rawUrl = candidate,
                fallbackTitle = bestTitleHint,
                locale = liveLocale
            )
            if (directResolved != null && directResolved.contains("/play/games/", ignoreCase = true)) {
                resolvedGameClassicUrl = directResolved
                break
            }
            val formatted = SettingsRepository.formatXboxUrlWithLocale(
                candidate,
                liveLocale,
                com.example.data.XboxWebUiMode.CLASSIC
            )
            if (formatted.contains("/play/games/", ignoreCase = true)) {
                resolvedGameClassicUrl = formatted
                break
            }
        }
        resolvedGameClassicUrl
    }

    val resolveTargetGameClassicUrl: () -> String = {
        val liveLocale = SettingsRepository.config.value.getEffectiveLocale()
        resolveActiveSessionGameClassicUrl() ?: "https://www.xbox.com/$liveLocale/play"
    }

    val applyClassicPreviewOptOutCookies: () -> Unit = {
        try {
            val cm = CookieManager.getInstance()
            val domains = listOf("https://www.xbox.com", "https://play.xbox.com", "https://xbox.com")
            for (domainUrl in domains) {
                cm.setCookie(domainUrl, "TakahashiOptOut=true; domain=.xbox.com; path=/; max-age=31536000; SameSite=Lax")
                cm.setCookie(domainUrl, "xcloud_preview_optout=true; domain=.xbox.com; path=/; max-age=31536000; SameSite=Lax")
            }
            cm.flush()
        } catch (_: Exception) {}
    }

    val logClassicDecisionOnce: (String, String, Boolean) -> Unit = { decisionKey, message, isWarn ->
        if (lastLoggedClassicDecisionKey != decisionKey) {
            lastLoggedClassicDecisionKey = decisionKey
            if (isWarn) {
                com.example.data.AppLogger.warn("WEB-UI", message)
            } else {
                com.example.data.AppLogger.info("WEB-UI", message)
            }
        }
    }

    val evaluateAutoSwitchToClassic: (String, String, Boolean) -> Unit = eval@{ targetUrl, source, fromPushback ->
        val liveCfg = SettingsRepository.config.value
        val safePath = com.example.data.AppLogger.safeUrlHostPath(targetUrl)
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        val gameKey = resolveBounceGameIdentity(
            listOf(targetUrl, lastVisitedGameUrl, exitPreviewSavedGameUrl, initialUrl)
        )

        if (liveCfg.xboxWebUiMode != com.example.data.XboxWebUiMode.CLASSIC) {
            logClassicDecisionOnce(
                "skip:mode|$safePath",
                "Auto-switch Classic: SKIP (mode=${liveCfg.xboxWebUiMode.name}, src=$source, url=$safePath)",
                false
            )
            return@eval
        }

        if (isStreamActiveNow(targetUrl)) {
            logClassicDecisionOnce(
                "skip:stream|$safePath",
                "Auto-switch Classic: SKIP (stream-active, src=$source, url=$safePath)",
                false
            )
            return@eval
        }

        if (classicSwitchAwaitingClassicStart && (nowElapsed - classicSwitchInitiatedElapsedMs) <= 5_000L) {
            logClassicDecisionOnce(
                "skip:inflight|$safePath",
                "Auto-switch Classic: WAIT (switch-in-flight, src=$source, url=$safePath)",
                false
            )
            return@eval
        }
        if (classicSwitchAwaitingClassicStart) {
            classicSwitchAwaitingClassicStart = false
        }

        if (!liveCfg.autoExitPreviewHandlerEnabled) {
            syncAutoExitJsFlag(webViewInstance, targetUrl)
            if (fromPushback) {
                classicBounceLoopStopped = true
            }
            logClassicDecisionOnce(
                "skip:toggle|$fromPushback|$safePath",
                "Auto-switch Classic: SKIP (toggle=OFF, pushback=$fromPushback, src=$source, url=$safePath)",
                false
            )
            return@eval
        }

        if (classicAutoRetryUsedThisSession || classicBounceLoopStopped) {
            classicBounceLoopStopped = true
            isClassicBounceBannerDismissed = false
            dismissedAtWebMarket = lastSeenWebMarketLocale
            exitPreviewArmedAtMs = 0L
            exitPreviewOptOutStartedAtMs = 0L
            syncAutoExitJsFlag(webViewInstance, targetUrl)
            logClassicDecisionOnce(
                "skip:budget|$gameKey|$safePath",
                "Auto-switch Classic: SKIP (budget-exhausted 1/1, pushback=$fromPushback, game=$gameKey, src=$source) -> stop & show banner",
                true
            )
            return@eval
        }

        // Thực hiện tự chuyển sang Giao diện cũ TỐI ĐA 1 lần duy nhất trong phiên
        classicAutoRetryUsedThisSession = true
        bounceTrackedGameKey = gameKey
        consecutiveClassicBounceCount = maxOf(consecutiveClassicBounceCount, 1)
        applyClassicPreviewOptOutCookies()
        val retryClassicUrl = resolveTargetGameClassicUrl()
        isAwaitingOrOnClassicSurface = true
        classicSwitchAwaitingClassicStart = true
        classicSwitchInitiatedElapsedMs = nowElapsed
        lastClassicSwitchElapsedMs = nowElapsed
        pendingAppNavReason = "auto-classic-1of1(game=$gameKey)"
        lastXboxUrl = retryClassicUrl
        lastLoggedClassicDecisionKey = ""
        com.example.data.AppLogger.info(
            "WEB-UI",
            "Auto-switch Classic: SWITCH (1/1, pushback=$fromPushback, game=$gameKey, src=$source) -> ${com.example.data.AppLogger.safeUrlHostPath(retryClassicUrl)}"
        )
        val wv = webViewInstance
        wv?.post {
            val latestCfg = SettingsRepository.config.value
            if (!latestCfg.autoExitPreviewHandlerEnabled ||
                latestCfg.xboxWebUiMode != com.example.data.XboxWebUiMode.CLASSIC ||
                classicBounceLoopStopped ||
                isStreamActiveNow(retryClassicUrl)
            ) {
                classicSwitchAwaitingClassicStart = false
                com.example.data.AppLogger.info(
                    "WEB-UI",
                    "Auto-switch Classic: ABORT_POST (toggle=${latestCfg.autoExitPreviewHandlerEnabled} mode=${latestCfg.xboxWebUiMode.name} stopped=$classicBounceLoopStopped)"
                )
                return@post
            }
            val safeTargetJs = org.json.JSONObject.quote(retryClassicUrl)
            wv.evaluateJavascript(
                "if (window.__prepareSwitchToClassicUi) { window.__prepareSwitchToClassicUi($safeTargetJs); 'JS_OK'; } else { 'FALLBACK'; }"
            ) { res ->
                if (res == null || !res.contains("JS_OK")) {
                    if (!classicBounceLoopStopped && !isStreamActiveNow(retryClassicUrl)) {
                        wv.loadUrl(retryClassicUrl)
                    }
                }
            }
        }
    }

    val handleMainFrameNavigation: (String, String) -> Unit = nav@{ targetUrl, callbackSource ->
        val liveCfg = SettingsRepository.config.value
        val oldUrl = currentMainFrameUrl
        val oldSafePath = com.example.data.AppLogger.safeUrlHostPath(oldUrl)
        val newSafePath = com.example.data.AppLogger.safeUrlHostPath(targetUrl)
        val oldUri = try { android.net.Uri.parse(oldUrl) } catch (_: Exception) { null }
        val newUri = try { android.net.Uri.parse(targetUrl) } catch (_: Exception) { null }
        val oldHost = oldUri?.host?.lowercase()
        val newHost = newUri?.host?.lowercase()

        if (newSafePath.isNotBlank() && oldSafePath != newSafePath) {
            val actualSurface = when (newHost) {
                "play.xbox.com" -> "NEW_UI (play.xbox.com)"
                "www.xbox.com", "xbox.com" -> "CLASSIC (www.xbox.com)"
                else -> "OTHER (${newHost ?: "unknown"})"
            }
            val uaMode = if (liveCfg.forceDesktopUserAgent) "desktop" else "mobile"
            val appReason = pendingAppNavReason
            val decisionSource = when {
                oldHost in listOf("www.xbox.com", "xbox.com") && newHost == "play.xbox.com" &&
                    liveCfg.xboxWebUiMode == com.example.data.XboxWebUiMode.CLASSIC -> {
                    "xbox-redirect($callbackSource)"
                }
                oldHost == "play.xbox.com" && newHost in listOf("www.xbox.com", "xbox.com") -> {
                    val isExplicitSwitchToClassic = (appReason != null && appReason.contains("classic", ignoreCase = true)) ||
                        exitPreviewArmedAtMs > 0L ||
                        exitPreviewOptOutStartedAtMs > 0L
                    if (isExplicitSwitchToClassic && liveCfg.xboxWebUiMode != com.example.data.XboxWebUiMode.CLASSIC) {
                        SettingsRepository.updateXboxWebUiMode(com.example.data.XboxWebUiMode.CLASSIC)
                    } else if (!isExplicitSwitchToClassic && liveCfg.xboxWebUiMode == com.example.data.XboxWebUiMode.NEW_UI) {
                        com.example.data.AppLogger.info(
                            "WEB-UI",
                            "Ignore transient play->www redirect while cfg=NEW_UI (keep NEW_UI)"
                        )
                    }
                    "to-classic(${appReason ?: if (isExplicitSwitchToClassic) "exit-preview" else "web-nav"} $callbackSource)"
                }
                appReason != null -> {
                    "app($appReason $callbackSource)"
                }
                else -> {
                    "web($callbackSource)"
                }
            }
            pendingAppNavReason = null
            com.example.data.AppLogger.info(
                "WEB-UI",
                "Nav: ${oldSafePath.ifBlank { "(init)" }} -> $newSafePath | cfg=${liveCfg.xboxWebUiMode.name} autoExit=${liveCfg.autoExitPreviewHandlerEnabled} ua=$uaMode actual=$actualSurface src=$decisionSource"
            )
        }

        // Bỏ qua việc hiện nút khi chuyển hướng http -> https cùng tên miền
        val isHttpToHttpsSameDomain = oldHost != null && oldHost == newHost &&
            oldUri?.scheme?.lowercase() == "http" && newUri?.scheme?.lowercase() == "https"

        val isTrustedDomainHost = XboxBridge.isTrustedDomainHost(newHost)
        val isTrusted = XboxBridge.isTrustedHost(targetUrl)

        // Chỉ lưu URL có host thuộc xbox.com (bỏ login.live.com, microsoftonline.com...)
        if (XboxBridge.isXboxHost(targetUrl)) {
            val detectedMkt = extractXboxUrlMarketLocale(targetUrl)
            if (detectedMkt.isNotBlank() && detectedMkt != lastSeenWebMarketLocale) {
                val prevMkt = lastSeenWebMarketLocale
                lastSeenWebMarketLocale = detectedMkt
                if (classicBounceLoopStopped && isClassicBounceBannerDismissed &&
                    prevMkt.isNotBlank() && !detectedMkt.equals(dismissedAtWebMarket, ignoreCase = true)
                ) {
                    isClassicBounceBannerDismissed = false
                    dismissedAtWebMarket = detectedMkt
                    com.example.data.AppLogger.info(
                        "WEB-UI",
                        "Market changed ($prevMkt -> $detectedMkt) -> re-show New UI banner"
                    )
                }
            }

            if (newHost == "www.xbox.com" || newHost == "xbox.com") {
                classicSwitchAwaitingClassicStart = false
                isAwaitingOrOnClassicSurface = true
                if (targetUrl.contains("/launch/", ignoreCase = true)) {
                    consecutiveClassicBounceCount = 0
                    classicBounceLoopStopped = false
                    isClassicBounceBannerDismissed = false
                }
            } else if (newHost == "play.xbox.com" &&
                classicSwitchAwaitingClassicStart &&
                (callbackSource == "shouldOverride(redirect=true)" ||
                    (callbackSource == "onPageStarted" &&
                        android.os.SystemClock.elapsedRealtime() - classicSwitchInitiatedElapsedMs >= 150L))
            ) {
                // Máy chủ Xbox vừa đẩy yêu cầu Classic ngược về play.xbox.com
                classicSwitchAwaitingClassicStart = false
                isAwaitingOrOnClassicSurface = true
            }

            val prevLastSafe = com.example.data.AppLogger.safeUrlHostPath(lastXboxUrl)
            val isUnwantedPreviewRedirect = newHost == "play.xbox.com" &&
                liveCfg.xboxWebUiMode == com.example.data.XboxWebUiMode.CLASSIC &&
                !targetUrl.contains("/launch/", ignoreCase = true)
            if (!isUnwantedPreviewRedirect) {
                lastXboxUrl = targetUrl
            } else if (prevLastSafe != newSafePath) {
                val uaMode = if (liveCfg.forceDesktopUserAgent) "desktop" else "mobile"
                com.example.data.AppLogger.info(
                    "WEB-UI",
                    "Keep CLASSIC lastXboxUrl ($prevLastSafe), ignore preview redirect: $newSafePath (ua=$uaMode)"
                )
            }
            val isLaunchUrl = targetUrl.contains("/play/launch/", ignoreCase = true) ||
                targetUrl.contains("/launch/", ignoreCase = true)
            val isGameInfoUrl = targetUrl.contains("/play/games/", ignoreCase = true) ||
                targetUrl.contains("/products/", ignoreCase = true) ||
                targetUrl.contains("/games/", ignoreCase = true)
            if (isLaunchUrl || isGameInfoUrl) {
                lastVisitedGameUrl = targetUrl
                com.example.data.GameLibraryRepository.onWebGamePlayedOrDiscovered(
                    rawTitle = webViewInstance?.title,
                    rawUrl = targetUrl,
                    markAsLastPlayed = isLaunchUrl
                )
            }

            // Đánh giá tự chuyển sang Giao diện cũ duy nhất tại onPageFinished của play.xbox.com
            // để tránh race với shouldOverrideUrlLoading/onPageStarted và không cắt ngang chuyển hướng đăng nhập
            if (newHost == "play.xbox.com" && callbackSource == "onPageFinished") {
                val wasPushback = oldHost == "www.xbox.com" || oldHost == "xbox.com" || isAwaitingOrOnClassicSurface
                if (wasPushback) {
                    isAwaitingOrOnClassicSurface = false
                }
                evaluateAutoSwitchToClassic(targetUrl, callbackSource, wasPushback)
            }
        }

        if (isTrusted || isTrustedDomainHost) {
            showReturnButton = false
            VpnManager.restoreProxyForGaming()
            // Khi người dùng thoát về trang danh mục Xbox (ngoài /launch/), nối lại bộ dịch nếu đang bật tiếng Việt và không bật Chế độ máy yếu
            if (XboxBridge.isXboxHost(targetUrl) && !targetUrl.contains("/launch/") && !liveCfg.lowEndDeviceMode && liveCfg.isEffectiveTranslateEnabled()) {
                webViewInstance?.evaluateJavascript(
                    "if (window.__resumeTranslator) window.__resumeTranslator();",
                    null
                )
            }
        } else if (!isHttpToHttpsSameDomain) {
            showReturnButton = true
            VpnManager.pauseProxyForExternalNavigation()
        }

        currentMainFrameUrl = targetUrl
    }

    val switchWebViewToClassicUi: (String) -> Unit = switchClassic@{ reason ->
        if (isStreamActiveNow("")) {
            com.example.data.AppLogger.info("WEB-UI", "Manual switch Classic: SKIP (stream-active, reason=$reason)")
            return@switchClassic
        }
        val liveCfg = SettingsRepository.config.value
        if (liveCfg.xboxWebUiMode != com.example.data.XboxWebUiMode.CLASSIC) {
            lastAppliedUiMode = com.example.data.XboxWebUiMode.CLASSIC
            SettingsRepository.updateXboxWebUiMode(com.example.data.XboxWebUiMode.CLASSIC)
        }
        applyClassicPreviewOptOutCookies()
        val targetClassicUrl = resolveTargetGameClassicUrl()
        val gameKey = resolveBounceGameIdentity(
            listOf(targetClassicUrl, exitPreviewSavedGameUrl, lastVisitedGameUrl, currentMainFrameUrl, initialUrl)
        )
        if (gameKey != bounceTrackedGameKey) {
            bounceTrackedGameKey = gameKey
            consecutiveClassicBounceCount = 0
            classicBounceLoopStopped = false
            isClassicBounceBannerDismissed = false
        }
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        isAwaitingOrOnClassicSurface = true
        classicSwitchAwaitingClassicStart = true
        classicSwitchInitiatedElapsedMs = nowElapsed
        lastClassicSwitchElapsedMs = nowElapsed
        exitPreviewArmedAtMs = 0L
        exitPreviewOptOutStartedAtMs = 0L
        exitPreviewSavedGameUrl = ""
        exitPreviewSavedGameTitle = ""
        pendingAppNavReason = reason
        lastXboxUrl = targetClassicUrl
        lastLoggedClassicDecisionKey = ""
        com.example.data.AppLogger.info(
            "WEB-UI",
            "Switch New -> Classic ($reason): ${com.example.data.AppLogger.safeUrlHostPath(targetClassicUrl)}"
        )
        val wv = webViewInstance
        if (wv != null) {
            val safeTargetJs = org.json.JSONObject.quote(targetClassicUrl)
            wv.evaluateJavascript(
                "if (window.__prepareSwitchToClassicUi) { window.__prepareSwitchToClassicUi($safeTargetJs); 'JS_OK'; } else { 'FALLBACK'; }"
            ) { res ->
                if (res == null || !res.contains("JS_OK")) {
                    wv.loadUrl(targetClassicUrl)
                }
            }
        }
    }

    val commitExitPreviewToClassicUi: (String) -> Unit = commit@{ triggerReason ->
        val liveCfg = SettingsRepository.config.value
        if (!liveCfg.autoExitPreviewHandlerEnabled ||
            liveCfg.xboxWebUiMode != com.example.data.XboxWebUiMode.CLASSIC ||
            classicBounceLoopStopped ||
            isStreamActiveNow("")
        ) {
            exitPreviewArmedAtMs = 0L
            exitPreviewOptOutStartedAtMs = 0L
            com.example.data.AppLogger.info(
                "WEB-UI",
                "Commit exit-preview: SKIP (autoExit=${liveCfg.autoExitPreviewHandlerEnabled} mode=${liveCfg.xboxWebUiMode.name} stopped=$classicBounceLoopStopped stream=${isStreamActiveNow("")} src=$triggerReason)"
            )
            return@commit
        }
        if (exitPreviewArmedAtMs == 0L && exitPreviewOptOutStartedAtMs == 0L) return@commit
        exitPreviewArmedAtMs = 0L
        exitPreviewOptOutStartedAtMs = 0L

        applyClassicPreviewOptOutCookies()

        // Mở thẳng đúng trang chi tiết của tựa game người dùng đang xem ở Giao diện cũ sau khi opt-out
        val targetClassicUrl = resolveTargetGameClassicUrl()
        val gameKey = resolveBounceGameIdentity(
            listOf(targetClassicUrl, exitPreviewSavedGameUrl, lastVisitedGameUrl, currentMainFrameUrl, initialUrl)
        )
        if (gameKey != bounceTrackedGameKey) {
            bounceTrackedGameKey = gameKey
            consecutiveClassicBounceCount = 0
            classicBounceLoopStopped = false
            isClassicBounceBannerDismissed = false
        }
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        classicAutoRetryUsedThisSession = true
        isAwaitingOrOnClassicSurface = true
        classicSwitchAwaitingClassicStart = true
        classicSwitchInitiatedElapsedMs = nowElapsed
        lastClassicSwitchElapsedMs = nowElapsed
        exitPreviewSavedGameUrl = ""
        exitPreviewSavedGameTitle = ""
        lastLoggedClassicDecisionKey = ""

        com.example.data.AppLogger.info(
            "WEB-UI",
            "Commit exit-preview -> Classic: ${com.example.data.AppLogger.safeUrlHostPath(targetClassicUrl)} (src=$triggerReason autoExit=${liveCfg.autoExitPreviewHandlerEnabled})"
        )

        try {
            bridgeInstance?.release()
            bridgeInstance = null
            com.example.cloudplay.QualityAdapter.setWebView(null)
            webViewInstance?.apply {
                stopLoading()
                destroy()
            }
            webViewInstance = null
        } catch (_: Exception) {}

        lastXboxUrl = targetClassicUrl
        currentMainFrameUrl = targetClassicUrl
        activeSessionInitialUrl = targetClassicUrl
        suppressLoadingOverlayAfterExitPreview = true
        pendingAppNavReason = "exit-preview-classic($triggerReason)"
        webViewSessionKey += 1
    }

    LaunchedEffect(config.xboxWebUiMode) {
        if (config.xboxWebUiMode == lastAppliedUiMode) return@LaunchedEffect
        val prevMode = lastAppliedUiMode
        lastAppliedUiMode = config.xboxWebUiMode
        val wv = webViewInstance ?: return@LaunchedEffect
        val curUrl = wv.url ?: currentMainFrameUrl
        val uaMode = if (config.forceDesktopUserAgent) "desktop" else "mobile"
        if (!isStreamActiveNow(curUrl) && XboxBridge.isXboxHost(curUrl)) {
            if (config.xboxWebUiMode == com.example.data.XboxWebUiMode.CLASSIC) {
                switchWebViewToClassicUi("mode-change(${prevMode.name}->CLASSIC)")
            } else {
                val liveLocale = SettingsRepository.config.value.getEffectiveLocale()
                val adapted = SettingsRepository.formatXboxUrlWithLocale(
                    curUrl,
                    liveLocale,
                    config.xboxWebUiMode
                )
                com.example.data.AppLogger.info(
                    "WEB-UI",
                    "UI mode change: ${prevMode.name} -> ${config.xboxWebUiMode.name} ua=$uaMode ${com.example.data.AppLogger.safeUrlHostPath(curUrl)} -> ${com.example.data.AppLogger.safeUrlHostPath(adapted)}"
                )
                if (adapted.isNotBlank() && !adapted.equals(curUrl, ignoreCase = true)) {
                    pendingAppNavReason = "mode-change(${prevMode.name}->${config.xboxWebUiMode.name})"
                    wv.loadUrl(adapted)
                }
            }
        }
    }

    var manualVirtualPadOverrideWithPhys by remember { mutableStateOf(false) }
    LaunchedEffect(gamepadStatus.hasPhysicalController) {
        manualVirtualPadOverrideWithPhys = false
    }
    LaunchedEffect(streamUiState.shortcutVirtualPadOverrideTick) {
        if (streamUiState.shortcutVirtualPadOverrideTick > 0L && gamepadStatus.hasPhysicalController) {
            manualVirtualPadOverrideWithPhys = !manualVirtualPadOverrideWithPhys
        }
    }
    LaunchedEffect(streamUiState.shortcutToggleRecordingTick) {
        if (streamUiState.shortcutToggleRecordingTick > 0L) {
            com.example.cloudplay.ZeroLagScreenRecorder.toggleRecording(context, webViewInstance)
        }
    }

    val isTvMode = remember(config.appUiMode, context) { config.isEffectiveTvMode(context) }
    val isRealTvHardware = remember(context) { com.example.data.isSystemTvDevice(context) }
    val isInActiveGameStream = streamUiState.isStreamConnected ||
        (streamUiState.isGameActive && streamUiState.autoBypassTriggered)

    // Khóa cứng màn ngang trong suốt thời gian đang chơi game;
    // khi thoát game (quay lại danh sách Xbox / ngoài luồng game) thì mở khóa xoay tự do.
    LaunchedEffect(isInActiveGameStream, isTvMode, isRealTvHardware) {
        if (isInActiveGameStream) {
            if (!isRealTvHardware) {
                (activity as? com.example.MainActivity)?.lockLandscapeOrientation()
                com.example.data.AppLogger.info(
                    "UI",
                    "In-game (stream=${streamUiState.isStreamConnected} autoBypass=${streamUiState.autoBypassTriggered}) -> lock landscape"
                )
            }
        } else {
            if (!isTvMode && !isRealTvHardware) {
                (activity as? com.example.MainActivity)?.resetOrientation()
                com.example.data.AppLogger.info("UI", "Not in-game -> unlock orientation")
            }
        }
    }

    val remotePadServerState by com.example.cloudplay.RemotePadTvServer.state.collectAsState()
    val isRemotePadConnected = remotePadServerState.status == com.muitenvn.cloudplay.protocol.TvServiceStatus.HAS_CONTROLLER
    val effectiveShowVirtualController = !isTvMode && config.showVirtualController &&
        (!config.autoHideVirtualOnPhysicalController || !gamepadStatus.hasPhysicalController || manualVirtualPadOverrideWithPhys)
    val effectiveSyntheticGamepadEnabled = effectiveShowVirtualController || isRemotePadConnected

    // Dynamically recompute injectionScript only when structural settings change (bitrate updates go through __updateNetworkProfile)
    val injectionScript = remember(
        config.clarityBoostEnabled,
        config.clarityPreset,
        currentServer,
        isBypassModeActive,
        effectiveLocale,
        effectiveTranslate,
        config.translateLanguage,
        config.preserveGameTitles,
        config.bilingualMode,
        config.hideStreamStatsOverlay,
        config.cellularMode,
        config.networkTuningMode,
        config.wifiSpeedFirstPriority,
        config.lowEndDeviceMode,
        effectiveSyntheticGamepadEnabled,
        config.streamRenderScale,
        config.streamFpsCap,
        config.gpuLoadReductionEnabled,
        isCellular,
        config.physicalGamepadButtonMap,
        config.physLeftStickInnerDeadzone,
        config.physLeftStickOuterDeadzone,
        config.physRightStickInnerDeadzone,
        config.physRightStickOuterDeadzone,
        config.controllerShortcutsEnabled,
        config.shortcutToggleStatsButton,
        config.shortcutToggleVirtualPadButton,
        config.shortcutToggleRecordingButton,
        config.autoExitPreviewHandlerEnabled,
        config.xboxWebUiMode,
        classicBounceLoopStopped
    ) {
        XboxBridge.getInjectionScript(
            clarityBoost = config.clarityBoostEnabled,
            clarityPreset = config.clarityPreset.name,
            targetCountry = currentServer.countryCode,
            targetIp = if (isBypassModeActive) currentServer.ip else "",
            userLocale = effectiveLocale,
            xcloudTranslate = effectiveTranslate,
            preserveTitles = config.preserveGameTitles,
            bilingualMode = config.bilingualMode,
            hideStreamStats = config.hideStreamStatsOverlay,
            cellularMode = config.cellularMode.id,
            networkTuningMode = config.networkTuningMode.id,
            speedFirstPriority = config.wifiSpeedFirstPriority,
            effectiveBitrateMbps = if (config.lowEndDeviceMode) 5 else effectiveBitrateMbps,
            lowEndDeviceMode = config.lowEndDeviceMode,
            virtualGamepadEnabled = effectiveSyntheticGamepadEnabled,
            renderScaleFactor = config.streamRenderScale.scaleFactor,
            fpsCap = config.streamFpsCap.fps,
            gpuLoadReduction = config.gpuLoadReductionEnabled,
            isCellular = isCellular,
            targetAzureEndpoint = currentServer.azureEndpoint,
            bypassEnabled = isBypassModeActive,
            autoExitPreviewAllowed = !classicBounceLoopStopped
        )
    }

    val currentInjectionScript by rememberUpdatedState(injectionScript)

    // Dynamically update active WebView when user changes server, bypass mode, or locale
    LaunchedEffect(currentServer, isBypassModeActive, effectiveLocale) {
        CookieManager.getInstance().setCookie(
            "https://www.xbox.com",
            "MSPC-LOCALE=$effectiveLocale; domain=.xbox.com; path=/"
        )
        val safeCountry = org.json.JSONObject.quote(currentServer.countryCode)
        val safeIp = org.json.JSONObject.quote(if (isBypassModeActive) currentServer.ip else "")
        val safeAzure = org.json.JSONObject.quote(currentServer.azureEndpoint)
        val safeLocale = org.json.JSONObject.quote(effectiveLocale)
        webViewInstance?.evaluateJavascript(
            "if (window.__updateRegionAndLocale) window.__updateRegionAndLocale({ country: $safeCountry, ip: $safeIp, azureEndpoint: $safeAzure, bypassEnabled: $isBypassModeActive, locale: $safeLocale });",
            null
        )
    }

    LaunchedEffect(effectiveTranslate) {
        webViewInstance?.evaluateJavascript(
            "if (window.__toggleXCloudTranslation) window.__toggleXCloudTranslation($effectiveTranslate); if (!$effectiveTranslate && window.__pauseTranslator) window.__pauseTranslator();",
            null
        )
    }

    val activeBrowserPerfScenario = if (streamUiState.isStreamConnected) {
        com.example.data.PerfScenario.STREAM_ACTIVE
    } else {
        com.example.data.PerfScenario.WEBVIEW_BROWSE
    }
    LaunchedEffect(activeBrowserPerfScenario) {
        com.example.data.PerformanceMonitor.setScenario(activeBrowserPerfScenario)
    }
    androidx.compose.runtime.SideEffect {
        com.example.data.PerformanceMonitor.recordRecomposition(activeBrowserPerfScenario)
    }

    // 1. DỪNG BỘ DỊCH KHI ĐANG STREAM (hoặc khi bật Chế độ máy yếu / ngôn ngữ tiếng Anh), NỐI LẠI KHI NGẮT STREAM / THOÁT VỀ TRANG XBOX
    LaunchedEffect(streamUiState.isStreamConnected, streamUiState.isGameActive, currentMainFrameUrl, config.lowEndDeviceMode, effectiveTranslate) {
        val wv = webViewInstance ?: return@LaunchedEffect
        val isOnLaunchPage = currentMainFrameUrl.contains("/launch/")
        if (streamUiState.isStreamConnected || config.lowEndDeviceMode || !effectiveTranslate) {
            wv.evaluateJavascript("if (window.__pauseTranslator) window.__pauseTranslator();", null)
        } else if (!streamUiState.isGameActive && !isOnLaunchPage && XboxBridge.isXboxHost(currentMainFrameUrl)) {
            wv.evaluateJavascript("if (window.__resumeTranslator) window.__resumeTranslator();", null)
        }
    }

    LaunchedEffect(config.cellularMode, config.networkTuningMode, config.wifiSpeedFirstPriority, effectiveBitrateMbps, config.lowEndDeviceMode, isCellular) {
        val targetMbps = if (config.lowEndDeviceMode) 5 else effectiveBitrateMbps
        webViewInstance?.evaluateJavascript(
            "if (window.__updateNetworkProfile) window.__updateNetworkProfile({ cellularMode: '${config.cellularMode.id}', networkTuningMode: '${config.networkTuningMode.id}', speedFirst: ${config.wifiSpeedFirstPriority}, targetBitrate: $targetMbps, lowEndDeviceMode: ${config.lowEndDeviceMode}, isCellular: $isCellular });",
            null
        )
    }

    LaunchedEffect(config.preserveGameTitles, config.bilingualMode, config.hideStreamStatsOverlay) {
        webViewInstance?.evaluateJavascript(
            "if (window.__setXCloudTranslationConfig) window.__setXCloudTranslationConfig({ preserveTitles: ${config.preserveGameTitles}, bilingual: ${config.bilingualMode}, hideStats: ${config.hideStreamStatsOverlay} });",
            null
        )
        webViewInstance?.evaluateJavascript(
            "if (window.__toggleStreamStatsOverlay) window.__toggleStreamStatsOverlay(${config.hideStreamStatsOverlay});",
            null
        )
    }

    // Đồng bộ tức thì trạng thái Tay cầm ảo / Tay cầm từ xa với WebView
    LaunchedEffect(effectiveSyntheticGamepadEnabled, webViewInstance) {
        webViewInstance?.evaluateJavascript(
            "if (window.__setVirtualGamepadEnabled) window.__setVirtualGamepadEnabled($effectiveSyntheticGamepadEnabled);",
            null
        )
    }

    // Đưa trạng thái Tay cầm từ xa (UDP) vào đúng đường chuẩn của XboxBridge (__cpBtn, __cpStick, __cpReleaseAll)
    DisposableEffect(webViewInstance, activity) {
        com.example.cloudplay.RemotePadTvServer.onRemotePadButton = { buttonIndex, pressed, analogValue ->
            com.example.ui.components.GamepadUiNavigation.observeVirtualSelectStartPassively(buttonIndex, pressed)
            if (com.example.ui.components.GamepadUiNavigation.shouldRouteToAppUi) {
                com.example.ui.components.GamepadUiNavigation.dispatchRemotePadButton(buttonIndex, pressed)
            }
            val rv = (analogValue.coerceIn(0f, 1f) * 100f).let { kotlin.math.round(it) / 100f }
            webViewInstance?.evaluateJavascript(
                "if(window.__cpBtn){window.__cpBtn($buttonIndex,$pressed,$rv);}else if(window.dispatchEvent){window.dispatchEvent(new CustomEvent('virtual_gamepad_button',{detail:{index:$buttonIndex,pressed:$pressed,value:$rv}}));}",
                null
            )
        }
        com.example.cloudplay.RemotePadTvServer.onRemotePadStick = { xAxisIndex, xVal, yAxisIndex, yVal ->
            if (xAxisIndex == 0 && yAxisIndex == 1 && com.example.ui.components.GamepadUiNavigation.shouldRouteToAppUi) {
                com.example.ui.components.GamepadUiNavigation.dispatchRemotePadStick(xVal, yVal)
            }
            val rx = (xVal.coerceIn(-1f, 1f) * 100f).let { kotlin.math.round(it) / 100f }
            val ry = (yVal.coerceIn(-1f, 1f) * 100f).let { kotlin.math.round(it) / 100f }
            webViewInstance?.evaluateJavascript(
                "if(window.__cpStick){window.__cpStick($xAxisIndex,$rx,$yAxisIndex,$ry);}else if(window.dispatchEvent){window.dispatchEvent(new CustomEvent('virtual_gamepad_axes_pair',{detail:{xAxis:$xAxisIndex,xVal:$rx,yAxis:$yAxisIndex,yVal:$ry}}));}",
                null
            )
        }
        com.example.cloudplay.RemotePadTvServer.onRemotePadReleaseAll = {
            com.example.ui.components.GamepadUiNavigation.releaseAllRemotePadInputs()
            webViewInstance?.evaluateJavascript(
                "if(window.__cpReleaseAll){window.__cpReleaseAll();}",
                null
            )
        }
        onDispose {
            com.example.ui.components.GamepadUiNavigation.releaseAllRemotePadInputs()
            webViewInstance?.evaluateJavascript(
                "if(window.__cpReleaseAll){window.__cpReleaseAll();}",
                null
            )
            com.example.cloudplay.RemotePadTvServer.onRemotePadButton = { buttonIndex, pressed, _ ->
                com.example.ui.components.GamepadUiNavigation.dispatchRemotePadButton(buttonIndex, pressed)
            }
            com.example.cloudplay.RemotePadTvServer.onRemotePadStick = { xAxisIndex, xVal, yAxisIndex, yVal ->
                if (xAxisIndex == 0 && yAxisIndex == 1) {
                    com.example.ui.components.GamepadUiNavigation.dispatchRemotePadStick(xVal, yVal)
                }
            }
            com.example.cloudplay.RemotePadTvServer.onRemotePadReleaseAll = {
                com.example.ui.components.GamepadUiNavigation.releaseAllRemotePadInputs()
            }
        }
    }

    // Bộ điều khiển Con quay hồi chuyển (Gyroscope) - Mặc định TẮT hoàn toàn:
    // + AIM_RIGHT_STICK: xoay cổ tay điều khiển Cần Phải (R) độ trễ thấp, hỗ trợ giữ ngắm LT.
    // + RACING_STEER: nghiêng trái/phải lái xe trên Cần Trái (L - trục X).
    // + GAME_NATIVE: mở cảm biến gốc trình duyệt cho game hỗ trợ, không giả lập cần tay cầm.
    val currentWebViewForGyro by androidx.compose.runtime.rememberUpdatedState(webViewInstance)
    val currentLifecycleResumedForGyro by androidx.compose.runtime.rememberUpdatedState(isLifecycleResumed)
    val gyroController = remember(context) {
        com.example.cloudplay.GyroscopeController(context) { targetRightStick, outX, outY ->
            val wv = currentWebViewForGyro ?: return@GyroscopeController
            val rx = if (outX.isFinite()) (outX.coerceIn(-1f, 1f) * 1000f).let { kotlin.math.round(it) / 1000f } else 0f
            val ry = if (outY.isFinite()) (outY.coerceIn(-1f, 1f) * 1000f).let { kotlin.math.round(it) / 1000f } else 0f
            wv.post {
                val curCfg = SettingsRepository.config.value
                val allowStick = curCfg.gyroEnabled &&
                    (curCfg.gyroMode == com.example.data.GyroControlMode.AIM_RIGHT_STICK ||
                        curCfg.gyroMode == com.example.data.GyroControlMode.RACING_STEER) &&
                    currentLifecycleResumedForGyro
                if (!allowStick) {
                    wv.evaluateJavascript("if(window.__cpGyroClear)window.__cpGyroClear();", null)
                } else {
                    val isRight = targetRightStick && curCfg.gyroMode == com.example.data.GyroControlMode.AIM_RIGHT_STICK
                    val sendY = if (isRight) ry else 0f
                    val holdLt = isRight && curCfg.gyroHoldLtOnly
                    wv.evaluateJavascript(
                        "if(window.__cpGyro)window.__cpGyro($isRight,$rx,$sendY,$holdLt);",
                        null
                    )
                }
            }
        }
    }

    LaunchedEffect(
        config.gyroEnabled,
        config.gyroMode,
        config.gyroSensitivityX,
        config.gyroSensitivityY,
        config.gyroDeadzone,
        config.gyroInvertX,
        config.gyroInvertY,
        config.gyroHoldLtOnly,
        isLifecycleResumed,
        isPageLoading,
        webViewInstance
    ) {
        val nativeAllowed = config.gyroEnabled &&
            config.gyroMode == com.example.data.GyroControlMode.GAME_NATIVE &&
            isLifecycleResumed
        val stickActive = config.gyroEnabled &&
            (config.gyroMode == com.example.data.GyroControlMode.AIM_RIGHT_STICK ||
                config.gyroMode == com.example.data.GyroControlMode.RACING_STEER) &&
            isLifecycleResumed

        gyroController.setPaused(!isLifecycleResumed)
        gyroController.updateConfiguration(
            enabled = config.gyroEnabled,
            mode = config.gyroMode,
            sensitivityXPercent = kotlin.math.round(config.gyroSensitivityX * 100f).toInt(),
            sensitivityYPercent = kotlin.math.round(config.gyroSensitivityY * 100f).toInt(),
            deadzonePercent = kotlin.math.round(config.gyroDeadzone * 100f).toInt(),
            invertX = config.gyroInvertX,
            invertY = config.gyroInvertY
        )
        webViewInstance?.evaluateJavascript(
            "if(window.__setNativeGyroAllowed)window.__setNativeGyroAllowed($nativeAllowed);",
            null
        )
        if (!stickActive) {
            webViewInstance?.evaluateJavascript("if(window.__cpGyroClear)window.__cpGyroClear();", null)
        } else if (!isPageLoading && webViewInstance != null) {
            gyroController.syncCurrentOutput()
        }
    }

    DisposableEffect(gyroController) {
        onDispose {
            gyroController.stopListening()
            XboxBridge.resetNativeGyroSupport()
            currentWebViewForGyro?.evaluateJavascript(
                "if(window.__cpGyroClear)window.__cpGyroClear();if(window.__setNativeGyroAllowed)window.__setNativeGyroAllowed(false);",
                null
            )
        }
    }

    // Đồng bộ tức thì cấu hình Tay cầm thật (đổi nút, vùng chết trong/ngoài từng cần, tổ hợp phím tắt View + nút)
    LaunchedEffect(
        config.physicalGamepadButtonMap,
        config.physLeftStickInnerDeadzone,
        config.physLeftStickOuterDeadzone,
        config.physRightStickInnerDeadzone,
        config.physRightStickOuterDeadzone,
        config.controllerShortcutsEnabled,
        config.shortcutToggleStatsButton,
        config.shortcutToggleVirtualPadButton,
        config.shortcutToggleRecordingButton,
        webViewInstance
    ) {
        val remapObj = org.json.JSONObject()
        SettingsRepository.parsePhysicalButtonMap(config.physicalGamepadButtonMap).forEach { (src, dst) ->
            remapObj.put(src.toString(), dst)
        }
        webViewInstance?.evaluateJavascript(
            "if (window.__updatePhysicalControllerConfig) window.__updatePhysicalControllerConfig({ buttonMap: ${remapObj}, leftInner: ${config.physLeftStickInnerDeadzone}, leftOuter: ${config.physLeftStickOuterDeadzone}, rightInner: ${config.physRightStickInnerDeadzone}, rightOuter: ${config.physRightStickOuterDeadzone}, shortcutsEnabled: ${config.controllerShortcutsEnabled}, shortcutStatsBtn: ${config.shortcutToggleStatsButton}, shortcutVpadBtn: ${config.shortcutToggleVirtualPadButton}, shortcutRecBtn: ${config.shortcutToggleRecordingButton} });",
            null
        )
    }

    // Đồng bộ tức thì tinh chỉnh đồ họa & giảm tải phần cứng GPU với WebView đang chạy
    LaunchedEffect(
        config.streamRenderScale,
        config.streamFpsCap,
        config.gpuLoadReductionEnabled,
        config.lowEndDeviceMode,
        webViewInstance
    ) {
        webViewInstance?.evaluateJavascript(
            "if (window.__updateGraphicsTuning) window.__updateGraphicsTuning({ renderScale: ${config.streamRenderScale.scaleFactor}, fpsCap: ${config.streamFpsCap.fps}, gpuLoadReduction: ${config.gpuLoadReductionEnabled}, lowEndDeviceMode: ${config.lowEndDeviceMode} });",
            null
        )
    }

    // Đồng bộ tức thì Màu sắc & Độ sáng với WebView đang chạy
    LaunchedEffect(
        config.videoContrast,
        config.videoSaturation,
        config.videoBrightness,
        streamUiState.isStreamConnected,
        webViewInstance
    ) {
        webViewInstance?.evaluateJavascript(
            "if (window.__updateVideoDisplayConfig) window.__updateVideoDisplayConfig({ contrast: ${config.videoContrast}, saturation: ${config.videoSaturation}, brightness: ${config.videoBrightness} });",
            null
        )
    }

    // Đồng bộ tức thì trạng thái Bộ lọc làm nét (Clarity Boost) với WebView đang chạy
    LaunchedEffect(config.clarityBoostEnabled, config.clarityPreset, webViewInstance) {
        val presetName = if (config.clarityBoostEnabled && config.clarityPreset != com.example.data.ClarityPreset.OFF) {
            config.clarityPreset.name
        } else {
            "OFF"
        }
        webViewInstance?.evaluateJavascript(
            "if (window.__setClarityPreset) window.__setClarityPreset('$presetName'); if (window.__toggleClarityBoost) window.__toggleClarityBoost(${config.clarityBoostEnabled});",
            null
        )
    }

    // Đồng bộ tức thì trạng thái Bộ xử lý tự động thoát Giao diện mới (Exit preview) với WebView đang chạy
    LaunchedEffect(
        config.autoExitPreviewHandlerEnabled,
        config.xboxWebUiMode,
        classicBounceLoopStopped,
        streamUiState.isStreamConnected,
        streamUiState.isGameActive,
        webViewInstance
    ) {
        val effectiveAutoExit = computeEffectiveAutoExitJsAllowed("")
        if (!effectiveAutoExit) {
            exitPreviewArmedAtMs = 0L
            exitPreviewOptOutStartedAtMs = 0L
        }
        webViewInstance?.evaluateJavascript(
            "if (window.__setAutoExitPreviewEnabled) window.__setAutoExitPreviewEnabled($effectiveAutoExit);",
            null
        )
    }

    BackHandler {
        if (showReturnButton) {
            returnToGame()
        } else {
            com.example.ui.components.GamepadUiNavigation.triggerHudToggle()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("cloud_browser_screen")
    ) {
        // Main Web View
        androidx.compose.runtime.key(webViewSessionKey) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                object : WebView(ctx) {
                    private var lastUnbufferedMotionDeviceId = -1
                    private var lastHeaderTouchLogElapsedMs = 0L

                    override fun dispatchTouchEvent(event: android.view.MotionEvent?): Boolean {
                        val handled = super.dispatchTouchEvent(event)
                        if (event != null &&
                            event.actionMasked == android.view.MotionEvent.ACTION_UP &&
                            !streamController.uiState.value.isStreamConnected
                        ) {
                            val w = width.coerceAtLeast(1)
                            val h = height.coerceAtLeast(1)
                            val pxX = event.x.toInt()
                            val pxY = event.y.toInt()
                            val isHeaderOrTopRightZone = (pxY <= (h * 0.22f).toInt()) ||
                                (pxX >= (w * 0.65f).toInt() && pxY <= (h * 0.32f).toInt())
                            val nowElapsed = android.os.SystemClock.elapsedRealtime()
                            if (isHeaderOrTopRightZone && nowElapsed - lastHeaderTouchLogElapsedMs >= 250L) {
                                lastHeaderTouchLogElapsedMs = nowElapsed
                                val curUrlSafe = com.example.data.AppLogger.safeUrlHostPath(this.url ?: currentMainFrameUrl)
                                val isDesktopUa = (this.getTag(com.example.R.id.webview_desktop_ua_tag) as? Boolean)
                                    ?: SettingsRepository.config.value.forceDesktopUserAgent
                                val uaLabel = if (isDesktopUa) "desktop" else "mobile"
                                com.example.data.AppLogger.info(
                                    "TOUCH",
                                    "Top touch: ($pxX,$pxY)/${w}x${h} handled=$handled ua=$uaLabel url=$curUrlSafe"
                                )
                                val relX = (event.x / w.toFloat()).coerceIn(0f, 1f)
                                val relY = (event.y / h.toFloat()).coerceIn(0f, 1f)
                                this.postDelayed({
                                    try {
                                        val probeJs = """
                                            (function(){
                                                try {
                                                    var vw = window.innerWidth || 1;
                                                    var vh = window.innerHeight || 1;
                                                    var cx = Math.round($relX * vw);
                                                    var cy = Math.round($relY * vh);
                                                    var hit = document.elementFromPoint(cx, cy);
                                                    function safeDesc(el) {
                                                        if (!el || !el.tagName) return 'null';
                                                        var tag = el.tagName.toLowerCase();
                                                        var role = el.getAttribute('role') || '';
                                                        var tid = el.getAttribute('data-testid') || '';
                                                        var exp = el.getAttribute('aria-expanded') || '';
                                                        var pop = el.getAttribute('aria-haspopup') || '';
                                                        var dis = el.disabled || el.getAttribute('aria-disabled') || '';
                                                        var rawAria = (el.getAttribute('aria-label') || '').toLowerCase();
                                                        var ariaKind = '';
                                                        if (rawAria.indexOf('profile') !== -1 || rawAria.indexOf('hồ sơ') !== -1 || rawAria.indexOf('account') !== -1 || rawAria.indexOf('tài khoản') !== -1) ariaKind = 'profile';
                                                        else if (rawAria.indexOf('setting') !== -1 || rawAria.indexOf('cài đặt') !== -1) ariaKind = 'settings';
                                                        else if (rawAria.indexOf('preview') !== -1 || rawAria.indexOf('xem trước') !== -1) ariaKind = 'preview';
                                                        else if (rawAria.indexOf('menu') !== -1 || rawAria.indexOf('guide') !== -1) ariaKind = 'menu';
                                                        else if (rawAria.length > 0) ariaKind = 'other(' + rawAria.length + ')';
                                                        var hasGamerpic = !!(el.querySelector && el.querySelector('img[src*="xboxlive.com"], img[src*="ssl-images-microsoft.com"], img[alt*="gamerpic" i], [data-testid*="gamerpic" i]'));
                                                        var cs = window.getComputedStyle ? window.getComputedStyle(el) : null;
                                                        var pe = cs ? cs.pointerEvents : '';
                                                        var r = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
                                                        var rectStr = r ? (Math.round(r.left) + ',' + Math.round(r.top) + ' ' + Math.round(r.width) + 'x' + Math.round(r.height)) : '';
                                                        return tag + (tid ? '#' + tid : '') + (role ? '[role=' + role + ']' : '') + (ariaKind ? '[aria=' + ariaKind + ']' : '') + (exp ? '[expanded=' + exp + ']' : '') + (pop ? '[haspopup=' + pop + ']' : '') + (dis ? '[disabled=' + dis + ']' : '') + (hasGamerpic ? '[hasGamerpic=true]' : '') + (pe && pe !== 'auto' ? '[pe=' + pe + ']' : '') + (rectStr ? '@(' + rectStr + ')' : '');
                                                    }
                                                    var btn = hit && hit.closest ? hit.closest('button, a, [role="button"], [role="menuitem"], [data-testid]') : null;
                                                    var menus = document.querySelectorAll('[role="menu"], [role="dialog"], [aria-modal="true"], [popover], [data-state="open"], [class*="Menu" i], [class*="Drawer" i], [class*="Popover" i], [class*="Sheet" i]');
                                                    var openList = [];
                                                    for (var i = 0; i < menus.length && openList.length < 4; i++) {
                                                        var m = menus[i];
                                                        var mcs = window.getComputedStyle ? window.getComputedStyle(m) : null;
                                                        if (mcs && mcs.display !== 'none' && mcs.visibility !== 'hidden' && parseFloat(mcs.opacity || '1') > 0.01) {
                                                            var mr = m.getBoundingClientRect ? m.getBoundingClientRect() : null;
                                                            if (mr && mr.width > 20 && mr.height > 20) {
                                                                openList.push((m.tagName || '').toLowerCase() + '[role=' + (m.getAttribute('role') || '') + ',tid=' + (m.getAttribute('data-testid') || '') + ']@(' + Math.round(mr.left) + ',' + Math.round(mr.top) + ' ' + Math.round(mr.width) + 'x' + Math.round(mr.height) + ',z=' + (mcs.zIndex || '') + ')');
                                                            }
                                                        }
                                                    }
                                                    return 'css=(' + cx + ',' + cy + ')/' + vw + 'x' + vh + ' | hit=' + safeDesc(hit) + ' | interactive=' + safeDesc(btn) + ' | openPopups=' + (openList.length > 0 ? openList.join(';') : 'none');
                                                } catch (e) {
                                                    return 'err=' + (e && e.message ? e.message : String(e));
                                                }
                                            })()
                                        """.trimIndent()
                                        this.evaluateJavascript(probeJs) { jsRes ->
                                            val cleanRes = jsRes?.trim()?.removeSurrounding("\"")?.replace("\\\"", "\"") ?: "null"
                                            com.example.data.AppLogger.info("TOUCH", "Touch DOM (+180ms): $cleanRes")
                                        }
                                    } catch (_: Exception) {}
                                }, 180L)
                            }
                        }
                        return handled
                    }

                    override fun onGenericMotionEvent(event: android.view.MotionEvent?): Boolean {
                        if (event != null) {
                            if ((event.source and android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK ||
                                (event.source and android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD
                            ) {
                                if (event.deviceId != lastUnbufferedMotionDeviceId) {
                                    lastUnbufferedMotionDeviceId = event.deviceId
                                    try {
                                        requestUnbufferedDispatch(event)
                                    } catch (_: Exception) {}
                                }
                            }
                        }
                        return super.onGenericMotionEvent(event)
                    }
                }.apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )

                    // Giữ LAYER_TYPE_NONE để tránh ép WebView vẽ qua bộ đệm phần mềm/lớp trung gian phụ.
                    setLayerType(android.view.View.LAYER_TYPE_NONE, null)
                    keepScreenOn = true
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                    }

                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        cacheMode = WebSettings.LOAD_DEFAULT
                        mediaPlaybackRequiresUserGesture = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        allowFileAccess = false
                        allowContentAccess = false
                        setSupportZoom(false)

                        val initialUa = if (config.forceDesktopUserAgent) {
                            EDGE_DESKTOP_UA
                        } else {
                            settings.userAgentString
                        }
                        userAgentString = initialUa
                    }
                    setTag(com.example.R.id.webview_desktop_ua_tag, config.forceDesktopUserAgent)

                    CookieManager.getInstance().let { cookieManager ->
                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(this, true)
                        cookieManager.setCookie("https://www.xbox.com", "MSPC-LOCALE=$effectiveLocale; domain=.xbox.com; path=/")
                    }

                    // Add JavaScript bridge for stream / launch detection & smart translation
                    val bridge = XboxBridge(streamController)
                    bridge.setWebView(this)
                    bridge.setExitPreviewSignalListener { rawSig ->
                        val nowElapsed = android.os.SystemClock.elapsedRealtime()
                        val curWebUrl = this.url ?: currentMainFrameUrl
                        val sig = rawSig.substringBefore("|").trim().uppercase()
                        val payload = rawSig.substringAfter("|", "")
                        val payloadUrl = payload.substringBefore("||").trim()
                        val payloadTitle = payload.substringAfter("||", "").trim()

                        fun captureActiveGameContext() {
                            if (payloadUrl.isNotBlank()) {
                                exitPreviewSavedGameUrl = payloadUrl
                                lastVisitedGameUrl = payloadUrl
                            } else if (curWebUrl.contains("/products/", ignoreCase = true) ||
                                curWebUrl.contains("/play/games/", ignoreCase = true) ||
                                curWebUrl.contains("/games/", ignoreCase = true)
                            ) {
                                exitPreviewSavedGameUrl = curWebUrl
                                lastVisitedGameUrl = curWebUrl
                            } else if (lastVisitedGameUrl.isNotBlank()) {
                                exitPreviewSavedGameUrl = lastVisitedGameUrl
                            } else if (lastXboxUrl.contains("/products/", ignoreCase = true) ||
                                lastXboxUrl.contains("/play/games/", ignoreCase = true)
                            ) {
                                exitPreviewSavedGameUrl = lastXboxUrl
                            }
                            if (payloadTitle.isNotBlank()) {
                                exitPreviewSavedGameTitle = payloadTitle
                            }
                        }

                        if (sig == "EXIT_PREVIEW_MANUAL_CLICK") {
                            captureActiveGameContext()
                            if (!SettingsRepository.config.value.autoExitPreviewHandlerEnabled) {
                                com.example.data.AppLogger.info(
                                    "WEB-UI",
                                    "Saved game before manual exit-preview (autoExit=OFF): ${com.example.data.AppLogger.safeUrlHostPath(exitPreviewSavedGameUrl)} title=$exitPreviewSavedGameTitle"
                                )
                            }
                            return@setExitPreviewSignalListener
                        }

                        val curCfg = SettingsRepository.config.value
                        if (!curCfg.autoExitPreviewHandlerEnabled ||
                            curCfg.xboxWebUiMode != com.example.data.XboxWebUiMode.CLASSIC ||
                            classicBounceLoopStopped ||
                            isStreamActiveNow(curWebUrl)
                        ) {
                            exitPreviewArmedAtMs = 0L
                            exitPreviewOptOutStartedAtMs = 0L
                            com.example.data.AppLogger.info(
                                "WEB-UI",
                                "Bridge exit-preview ($sig): SKIP (autoExit=${curCfg.autoExitPreviewHandlerEnabled} mode=${curCfg.xboxWebUiMode.name} stopped=$classicBounceLoopStopped stream=${isStreamActiveNow(curWebUrl)})"
                            )
                            return@setExitPreviewSignalListener
                        }

                        when (sig) {
                            "EXIT_PREVIEW_ARMED" -> {
                                exitPreviewArmedAtMs = nowElapsed
                                exitPreviewOptOutStartedAtMs = 0L
                                captureActiveGameContext()
                                com.example.data.AppLogger.info(
                                    "WEB-UI",
                                    "Exit preview clicked -> waiting opt-out (autoExit=${SettingsRepository.config.value.autoExitPreviewHandlerEnabled} game=${com.example.data.AppLogger.safeUrlHostPath(exitPreviewSavedGameUrl)})"
                                )
                            }
                            "EXIT_PREVIEW_OPT_OUT_STARTED" -> {
                                if (exitPreviewArmedAtMs == 0L) exitPreviewArmedAtMs = nowElapsed
                                exitPreviewOptOutStartedAtMs = nowElapsed
                                if (exitPreviewSavedGameUrl.isBlank() || payloadUrl.isNotBlank()) {
                                    captureActiveGameContext()
                                }
                                com.example.data.AppLogger.info(
                                    "WEB-UI",
                                    "Exit preview confirmed -> awaiting Xbox opt-out (~3.6s)"
                                )
                            }
                            "EXIT_PREVIEW_COMMIT" -> {
                                if (exitPreviewSavedGameUrl.isBlank() || payloadUrl.isNotBlank()) {
                                    captureActiveGameContext()
                                }
                                commitExitPreviewToClassicUi("EXIT_PREVIEW_COMMIT(bridge)")
                            }
                        }
                    }
                    bridgeInstance = bridge
                    com.example.cloudplay.QualityAdapter.setWebView(this)
                    bridge.updateCurrentUrl(activeSessionInitialUrl)
                    addJavascriptInterface(bridge, "CloudPlayBridge")

                    var hasDocumentStartScript = false
                    // Inject document start script exclusively on authorized Xbox & Microsoft domains
                    if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
                        try {
                            androidx.webkit.WebViewCompat.addDocumentStartJavaScript(
                                this,
                                currentInjectionScript,
                                setOf(
                                    "https://www.xbox.com",
                                    "https://xbox.com",
                                    "https://play.xbox.com",
                                    "https://login.live.com",
                                    "https://login.microsoftonline.com"
                                )
                            )
                            hasDocumentStartScript = true
                            com.example.data.AppLogger.info("WEBVIEW", "Registered DOCUMENT_START script")
                        } catch (e: Exception) {
                            android.util.Log.w("CloudBrowser", "Document start script not supported", e)
                            com.example.data.AppLogger.warn(
                                "WEBVIEW",
                                "DOCUMENT_START unsupported, fallback onPageStarted: ${com.example.data.AppLogger.shortThrowable(e)}"
                            )
                        }
                    }

                    var injectedForCurrentPage = false
                    var lastLoggedScriptInjectedHostPath = ""

                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            val liveCfg = SettingsRepository.config.value
                            if (url != null &&
                                exitPreviewOptOutStartedAtMs > 0L &&
                                liveCfg.autoExitPreviewHandlerEnabled &&
                                liveCfg.xboxWebUiMode == com.example.data.XboxWebUiMode.CLASSIC &&
                                !classicBounceLoopStopped &&
                                !isStreamActiveNow(url)
                            ) {
                                val optElapsed = android.os.SystemClock.elapsedRealtime() - exitPreviewOptOutStartedAtMs
                                val isMigrateStep = url.contains("/migrate", ignoreCase = true)
                                // Chỉ cho phép cắt dự phòng sau >= 3800ms để không làm đứt Giai đoạn 1 (vòng xoay lưu opt-out ~3.2s)
                                if (optElapsed in 3800L..16000L && !isMigrateStep) {
                                    commitExitPreviewToClassicUi("onPageStarted(${com.example.data.AppLogger.safeUrlHostPath(url)})")
                                    return
                                }
                            }
                            isPageLoading = true
                            XboxBridge.resetNativeGyroSupport()
                            injectedForCurrentPage = hasDocumentStartScript
                            bridge.updateCurrentUrl(url)
                            url?.let {
                                streamController.onUrlChanged(it)
                                handleMainFrameNavigation(it, "onPageStarted")
                            }
                            // Luôn đồng bộ cấu hình vùng/máy chủ mới nhất và ghi đè lại cờ __autoExitPreviewEnabled từ live state (tránh DOCUMENT_START cũ bật lại)
                            if (XboxBridge.isTrustedHost(url)) {
                                injectedForCurrentPage = true
                                view?.evaluateJavascript(currentInjectionScript, null)
                                syncAutoExitJsFlag(view, url.orEmpty())
                                val safeHp = com.example.data.AppLogger.safeUrlHostPath(url)
                                if (safeHp != lastLoggedScriptInjectedHostPath) {
                                    lastLoggedScriptInjectedHostPath = safeHp
                                    com.example.data.AppLogger.info("WEBVIEW", "Inject script: $safeHp")
                                }
                            }
                        }

                        override fun onPageCommitVisible(view: WebView?, url: String?) {
                            if (suppressLoadingOverlayAfterExitPreview) {
                                isPageLoading = false
                            }
                            if (XboxBridge.isTrustedHost(url)) {
                                if (!injectedForCurrentPage) {
                                    injectedForCurrentPage = true
                                    view?.evaluateJavascript(currentInjectionScript, null)
                                    val safeHp = com.example.data.AppLogger.safeUrlHostPath(url)
                                    if (safeHp != lastLoggedScriptInjectedHostPath) {
                                        lastLoggedScriptInjectedHostPath = safeHp
                                        com.example.data.AppLogger.info("WEBVIEW", "Inject script (commit): $safeHp")
                                    }
                                }
                                syncAutoExitJsFlag(view, url.orEmpty())
                            }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            isPageLoading = false
                            suppressLoadingOverlayAfterExitPreview = false
                            bridge.updateCurrentUrl(url)
                            if (XboxBridge.isTrustedHost(url)) {
                                if (!injectedForCurrentPage) {
                                    // Ensure hooks are active on finished page if not already injected at document start
                                    injectedForCurrentPage = true
                                    view?.evaluateJavascript(currentInjectionScript, null)
                                    val safeHp = com.example.data.AppLogger.safeUrlHostPath(url)
                                    if (safeHp != lastLoggedScriptInjectedHostPath) {
                                        lastLoggedScriptInjectedHostPath = safeHp
                                        com.example.data.AppLogger.info("WEBVIEW", "Inject script (finish): $safeHp")
                                    }
                                }
                                syncAutoExitJsFlag(view, url.orEmpty())
                            }
                            url?.let {
                                handleMainFrameNavigation(it, "onPageFinished")
                            }
                        }

                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val isMainFrame = request?.isForMainFrame == true
                            val targetUrl = request?.url?.toString()
                            if (isMainFrame && targetUrl != null) {
                                val liveCfg = SettingsRepository.config.value
                                val isClassicAutoExitActive = liveCfg.autoExitPreviewHandlerEnabled &&
                                    liveCfg.xboxWebUiMode == com.example.data.XboxWebUiMode.CLASSIC &&
                                    !classicBounceLoopStopped &&
                                    !isStreamActiveNow(targetUrl)
                                if (exitPreviewOptOutStartedAtMs > 0L && isClassicAutoExitActive) {
                                    val optElapsed = android.os.SystemClock.elapsedRealtime() - exitPreviewOptOutStartedAtMs
                                    val isMigrateStep = targetUrl.contains("/migrate", ignoreCase = true)
                                    if (optElapsed in 3800L..16000L && !isMigrateStep) {
                                        commitExitPreviewToClassicUi("shouldOverride(${com.example.data.AppLogger.safeUrlHostPath(targetUrl)})")
                                        return true
                                    }
                                }
                                if (isClassicAutoExitActive) {
                                    val prevHost = try { android.net.Uri.parse(currentMainFrameUrl).host?.lowercase() } catch (_: Exception) { null }
                                    val nextUri = try { android.net.Uri.parse(targetUrl) } catch (_: Exception) { null }
                                    val nextHost = nextUri?.host?.lowercase()
                                    val nextPath = nextUri?.path?.trimEnd('/') ?: ""
                                    val isBareClassicRoot = (nextHost == "www.xbox.com" || nextHost == "xbox.com") &&
                                        (nextPath.equals("/play", ignoreCase = true) || Regex("^/[a-zA-Z]{2}-[a-zA-Z]{2}/play$", RegexOption.IGNORE_CASE).matches(nextPath))
                                    val directClassicGameUrl = if (prevHost == "play.xbox.com" && isBareClassicRoot) {
                                        resolveActiveSessionGameClassicUrl()
                                    } else null
                                    if (directClassicGameUrl != null) {
                                        applyClassicPreviewOptOutCookies()
                                        val gameKey = resolveBounceGameIdentity(
                                            listOf(directClassicGameUrl, exitPreviewSavedGameUrl, lastVisitedGameUrl, currentMainFrameUrl, initialUrl)
                                        )
                                        if (gameKey != bounceTrackedGameKey) {
                                            bounceTrackedGameKey = gameKey
                                            consecutiveClassicBounceCount = 0
                                            classicBounceLoopStopped = false
                                            isClassicBounceBannerDismissed = false
                                        }
                                        val nowElapsed = android.os.SystemClock.elapsedRealtime()
                                        isAwaitingOrOnClassicSurface = true
                                        classicSwitchAwaitingClassicStart = true
                                        classicSwitchInitiatedElapsedMs = nowElapsed
                                        lastClassicSwitchElapsedMs = nowElapsed
                                        exitPreviewArmedAtMs = 0L
                                        exitPreviewOptOutStartedAtMs = 0L
                                        exitPreviewSavedGameUrl = ""
                                        exitPreviewSavedGameTitle = ""
                                        pendingAppNavReason = "redirect-game-classic"
                                        lastXboxUrl = directClassicGameUrl
                                        com.example.data.AppLogger.info(
                                            "WEB-UI",
                                            "Redirect bare Classic /play -> active game: ${com.example.data.AppLogger.safeUrlHostPath(directClassicGameUrl)}"
                                        )
                                        view?.loadUrl(directClassicGameUrl)
                                        return true
                                    }
                                }
                                val isRedirect = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                                    request.isRedirect
                                } else {
                                    false
                                }
                                bridge.updateCurrentUrl(targetUrl)
                                streamController.onUrlChanged(targetUrl)
                                handleMainFrameNavigation(targetUrl, "shouldOverride(redirect=$isRedirect)")
                            }
                            return false
                        }

                        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                            super.doUpdateVisitedHistory(view, url, isReload)
                            val liveCfg = SettingsRepository.config.value
                            if (url != null &&
                                exitPreviewOptOutStartedAtMs > 0L &&
                                liveCfg.autoExitPreviewHandlerEnabled &&
                                liveCfg.xboxWebUiMode == com.example.data.XboxWebUiMode.CLASSIC &&
                                !classicBounceLoopStopped &&
                                !isStreamActiveNow(url)
                            ) {
                                val optElapsed = android.os.SystemClock.elapsedRealtime() - exitPreviewOptOutStartedAtMs
                                val isMigrateStep = url.contains("/migrate", ignoreCase = true)
                                if (optElapsed in 3800L..16000L && !isMigrateStep) {
                                    commitExitPreviewToClassicUi("historyUpdate(${com.example.data.AppLogger.safeUrlHostPath(url)})")
                                    return
                                }
                            }
                            bridge.updateCurrentUrl(url)
                            url?.let {
                                streamController.onUrlChanged(it)
                                handleMainFrameNavigation(it, "historyUpdate(reload=$isReload)")
                            }
                        }

                        override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                            val didCrash = detail?.didCrash() == true
                            android.util.Log.w("CloudBrowser", "Render process fallback handled gracefully: didCrash=$didCrash")
                            com.example.data.AppLogger.error(
                                "WEBVIEW",
                                "Renderer gone (didCrash=$didCrash)"
                            )
                            return true
                        }

                        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: android.webkit.WebResourceError?) {
                            super.onReceivedError(view, request, error)
                            if (request?.isForMainFrame == true) {
                                val safeHp = com.example.data.AppLogger.safeUrlHostPath(request.url?.toString())
                                val code = error?.errorCode ?: -1
                                val desc = error?.description?.toString() ?: "Unknown"
                                android.util.Log.w("CloudBrowser", "Page error: $desc")
                                com.example.data.AppLogger.error(
                                    "WEBVIEW",
                                    "Page err ($safeHp): code=$code desc=$desc"
                                )
                                val isProxyErr = desc.contains("ERR_PROXY", ignoreCase = true) ||
                                    desc.contains("ERR_TUNNEL", ignoreCase = true)
                                if (isProxyErr && !proxyErrorAutoReloadUsedThisSession) {
                                    proxyErrorAutoReloadUsedThisSession = true
                                    com.example.data.AppLogger.warn("WEBVIEW", "Proxy error -> clean & auto-reload once (1/1)")
                                    VpnManager.ensureWebViewProxyCleanIfNotProxyEngine()
                                    view?.postDelayed({ view.reload() }, 250L)
                                } else if (isProxyErr) {
                                    com.example.data.AppLogger.warn("WEBVIEW", "Proxy error -> skip auto-reload (1/1 budget already used)")
                                }
                            }
                        }

                        override fun onReceivedHttpError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            errorResponse: android.webkit.WebResourceResponse?
                        ) {
                            super.onReceivedHttpError(view, request, errorResponse)
                            val statusCode = errorResponse?.statusCode ?: return
                            val isMainFrame = request?.isForMainFrame == true
                            val reqUrl = request?.url?.toString() ?: ""
                            val isCriticalApi = reqUrl.contains("/sessions/cloud/", ignoreCase = true) ||
                                reqUrl.contains("xhome.gssv-play", ignoreCase = true) ||
                                reqUrl.contains("uks.gssv-play", ignoreCase = true)
                            if (statusCode >= 400 && (isMainFrame || isCriticalApi)) {
                                val safeHp = com.example.data.AppLogger.safeUrlHostPath(reqUrl)
                                com.example.data.AppLogger.error(
                                    "WEBVIEW",
                                    "HTTP $statusCode (${if (isMainFrame) "main" else "session-api"}): $safeHp"
                                )
                            }
                        }

                        override fun onReceivedSslError(
                            view: WebView?,
                            handler: android.webkit.SslErrorHandler?,
                            error: android.net.http.SslError?
                        ) {
                            handler?.cancel()
                            val safeUrl = com.example.data.AppLogger.safeUrlHostPath(error?.url)
                            val errCode = error?.primaryError ?: -1
                            com.example.data.AppLogger.error(
                                "WEBVIEW",
                                "SSL cert rejected ($safeUrl code=$errCode)"
                            )
                        }
                    }

                    webChromeClient = object : WebChromeClient() {
                        private var lastConsoleErrLogMs = 0L

                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            val nextProgress = newProgress / 100f
                            val curProgress = pageLoadingProgress
                            val crossedThreshold = (curProgress < 0.80f && nextProgress >= 0.80f) ||
                                (curProgress < 0.05f && nextProgress >= 0.05f)
                            if (newProgress >= 100 || newProgress <= 5 || crossedThreshold || kotlin.math.abs(nextProgress - curProgress) >= 0.05f) {
                                pageLoadingProgress = nextProgress
                            }
                            if (!injectedForCurrentPage && newProgress >= 30 && XboxBridge.isTrustedHost(view?.url)) {
                                injectedForCurrentPage = true
                                view?.evaluateJavascript(currentInjectionScript, null)
                            }
                        }

                        override fun onConsoleMessage(consoleMessage: android.webkit.ConsoleMessage?): Boolean {
                            if (consoleMessage != null &&
                                consoleMessage.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR &&
                                !streamController.uiState.value.isStreamConnected
                            ) {
                                val nowMs = android.os.SystemClock.elapsedRealtime()
                                if (nowMs - lastConsoleErrLogMs >= 400L) {
                                    lastConsoleErrLogMs = nowMs
                                    val srcSafe = com.example.data.AppLogger.safeUrlHostPath(consoleMessage.sourceId())
                                    val rawMsg = consoleMessage.message() ?: ""
                                    val cleanMsg = com.example.data.AppLogger.sanitizeMessage(rawMsg).take(220)
                                    com.example.data.AppLogger.warn(
                                        "WEB-UI",
                                        "JS err ($srcSafe:${consoleMessage.lineNumber()}): $cleanMsg"
                                    )
                                }
                            }
                            return super.onConsoleMessage(consoleMessage)
                        }

                        override fun onPermissionRequest(request: PermissionRequest?) {
                            if (request == null) return
                            val originScheme = request.origin?.scheme?.lowercase()
                            val originHost = request.origin?.host?.lowercase() ?: ""
                            val isTrustedOrigin = originScheme == "https" && XboxBridge.isTrustedDomainHost(originHost)
                            if (isTrustedOrigin) {
                                val audioResources = request.resources.filter { it == PermissionRequest.RESOURCE_AUDIO_CAPTURE }.toTypedArray()
                                if (audioResources.isNotEmpty()) {
                                    request.grant(audioResources)
                                } else {
                                    request.deny()
                                }
                            } else {
                                request.deny()
                            }
                        }
                    }

                    val initCfg = SettingsRepository.config.value
                    val initLocale = initCfg.getEffectiveLocale()
                    if (initCfg.xboxWebUiMode == com.example.data.XboxWebUiMode.CLASSIC && initCfg.autoExitPreviewHandlerEnabled) {
                        applyClassicPreviewOptOutCookies()
                    }
                    val formattedInitialUrl = SettingsRepository.formatXboxUrlWithLocale(
                        activeSessionInitialUrl,
                        initLocale,
                        initCfg.xboxWebUiMode
                    )
                    val initHost = try { android.net.Uri.parse(formattedInitialUrl).host?.lowercase() } catch (_: Exception) { null }
                    if (initCfg.xboxWebUiMode == com.example.data.XboxWebUiMode.CLASSIC &&
                        (initHost == "www.xbox.com" || initHost == "xbox.com")
                    ) {
                        isAwaitingOrOnClassicSurface = true
                        lastClassicSwitchElapsedMs = android.os.SystemClock.elapsedRealtime()
                    }
                    val customHeaders = mapOf(
                        "Accept-Language" to "$initLocale,en;q=0.9",
                        "X-Edge-Shopping-Flag" to "0"
                    )
                    val initUaMode = if (initCfg.forceDesktopUserAgent) "desktop" else "mobile"
                    if (pendingAppNavReason == null) {
                        pendingAppNavReason = "init(${com.example.data.AppLogger.safeUrlHostPath(activeSessionInitialUrl)} mode=${initCfg.xboxWebUiMode.name} ua=$initUaMode)"
                    }
                    com.example.data.AppLogger.info(
                        "WEB-UI",
                        "Init WebView (#$webViewSessionKey): ${com.example.data.AppLogger.safeUrlHostPath(formattedInitialUrl)} mode=${initCfg.xboxWebUiMode.name} autoExit=${initCfg.autoExitPreviewHandlerEnabled} ua=$initUaMode mkt=$initLocale"
                    )
                    VpnManager.ensureWebViewProxyCleanIfNotProxyEngine()
                    loadUrl(formattedInitialUrl, customHeaders)
                    webViewInstance = this
                }
            },
            update = { view ->
                // Tránh gọi IPC sang luồng Chromium (WebSettings.getDefaultUserAgent / view.settings.userAgentString)
                // mỗi khi Compose vẽ lại theo nhịp telemetry trong trận.
                val wantDesktopUa = config.forceDesktopUserAgent
                val lastDesktopFlag = view.getTag(com.example.R.id.webview_desktop_ua_tag) as? Boolean
                if (lastDesktopFlag != wantDesktopUa) {
                    view.setTag(com.example.R.id.webview_desktop_ua_tag, wantDesktopUa)
                    val desiredUa = if (wantDesktopUa) EDGE_DESKTOP_UA else WebSettings.getDefaultUserAgent(context)
                    if (view.settings.userAgentString != desiredUa) {
                        view.settings.userAgentString = desiredUa
                        com.example.data.AppLogger.info(
                            "WEB-UI",
                            "Update WebView UA: ua=${if (wantDesktopUa) "desktop" else "mobile"} mode=${config.xboxWebUiMode.name}"
                        )
                    }
                }
            }
        )
        }

        val gameProfile = remember(activeSessionInitialUrl, currentMainFrameUrl) {
            val currentProfile = com.example.data.GameOptimizationRepository.getProfileForUrl(currentMainFrameUrl)
            if (currentProfile.gameId != "generic") currentProfile
            else com.example.data.GameOptimizationRepository.getProfileForUrl(activeSessionInitialUrl)
        }

        // Kích hoạt chế độ Fortnite Arena (tự động chọn bố cục FPS Pro khi bật tay cầm ảo lần đầu trong Fortnite, không ép bộ đệm 8ms gây sụt frame)
        LaunchedEffect(gameProfile.gameId, webViewInstance) {
            val isFn = gameProfile.gameId == "fortnite"
            webViewInstance?.evaluateJavascript(
                "window.__fortniteArenaMode = $isFn;",
                null
            )
            if (isFn && config.gamepadLayoutPreset == com.example.data.GamepadLayoutPreset.STANDARD) {
                SettingsRepository.updateGamepadLayoutPreset(com.example.data.GamepadLayoutPreset.FPS_PRO)
                SettingsRepository.updateGamepadSprintLockEnabled(true)
            }
        }

        val isLoadingOverlayVisible = !suppressLoadingOverlayAfterExitPreview && isPageLoading && pageLoadingProgress < 0.80f
        var isHudOpen by remember { mutableStateOf(false) }
        var isVirtualPadModalOpen by remember { mutableStateOf(false) }
        var isBottomNoticeFocused by remember { mutableStateOf(false) }
        var isMarketFallbackLatched by remember { mutableStateOf(false) }
        LaunchedEffect(effectiveShowVirtualController) {
            if (!effectiveShowVirtualController) isVirtualPadModalOpen = false
        }
        val otherAppUiOpen = isHudOpen || isVirtualPadModalOpen || showQuickSettingsDialog || showTranslatorDialog || isLoadingOverlayVisible
        LaunchedEffect(otherAppUiOpen) {
            if (otherAppUiOpen && isBottomNoticeFocused) {
                isBottomNoticeFocused = false
            }
        }
        LaunchedEffect(hasUnlockFailPrompt, effectiveLocale, streamUiState.isStreamConnected) {
            if (streamUiState.isStreamConnected || effectiveLocale.equals("en-US", ignoreCase = true)) {
                isMarketFallbackLatched = false
            } else if (hasUnlockFailPrompt) {
                isMarketFallbackLatched = true
            }
        }
        val shouldRouteGamepadToAppUi = otherAppUiOpen || isBottomNoticeFocused

        DisposableEffect(webViewInstance) {
            com.example.cloudplay.PhysicalGamepadCaptureBus.attachInGameWebView(webViewInstance)
            onDispose {
                com.example.cloudplay.PhysicalGamepadCaptureBus.attachInGameWebView(null)
            }
        }

        LaunchedEffect(shouldRouteGamepadToAppUi, webViewInstance) {
            com.example.ui.components.GamepadUiNavigation.shouldRouteToAppUi = shouldRouteGamepadToAppUi
            if (shouldRouteGamepadToAppUi) {
                com.example.cloudplay.PhysicalGamepadCaptureBus.releaseAllInGameKeys()
            } else {
                webViewInstance?.requestFocus()
            }
        }

        // Subtle Top Progress Bar when loading dynamically (only when full-screen loading overlay is dismissed)
        if (!isLoadingOverlayVisible && isPageLoading && pageLoadingProgress in 0.05f..0.99f) {
            LinearProgressIndicator(
                progress = { pageLoadingProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter),
                color = XboxNeonGreen,
                trackColor = Color.Transparent
            )
        }

        // Hệ thống thông báo trong game hợp nhất: Khe A (trạng thái trên cùng) & Khe B (nhắc có hành động dưới cùng)
        IsolatedInGameNoticeLayer(
            streamController = streamController,
            isLoadingOverlayVisible = isLoadingOverlayVisible,
            isStreamConnected = streamUiState.isStreamConnected,
            isTvMode = isTvMode,
            isVirtualGamepadVisible = effectiveShowVirtualController && !isLoadingOverlayVisible,
            lowEndDeviceMode = config.lowEndDeviceMode,
            showReturnButton = showReturnButton,
            onReturnToGame = { returnToGame() },
            effectiveLocale = effectiveLocale,
            isMarketFallbackLatched = isMarketFallbackLatched,
            onResetMarketToEnUs = {
                isMarketFallbackLatched = false
                SettingsRepository.resetXboxMarketToDefault()
                VpnManager.dismissUnlockFailPrompt()
                val baseForReset = currentMainFrameUrl.ifBlank { initialUrl }
                val enUsUrl = SettingsRepository.formatXboxUrlWithLocale(baseForReset, "en-US")
                pendingAppNavReason = "banner-reset-en-US"
                com.example.data.AppLogger.info(
                    "RESET",
                    "Reset market -> en-US: ${com.example.data.AppLogger.safeUrlHostPath(baseForReset)} -> ${com.example.data.AppLogger.safeUrlHostPath(enUsUrl)} mode=${config.xboxWebUiMode.name}"
                )
                webViewInstance?.loadUrl(enUsUrl)
            },
            onDismissMarketFallback = {
                isMarketFallbackLatched = false
            },
            onClearMarketFallbackOnServerSwitch = {
                isMarketFallbackLatched = false
            },
            showClassicBounceNotice = classicBounceLoopStopped &&
                !isClassicBounceBannerDismissed &&
                config.xboxWebUiMode == com.example.data.XboxWebUiMode.CLASSIC,
            onRetryClassic = {
                isClassicBounceBannerDismissed = true
                classicBounceLoopStopped = false
                classicAutoRetryUsedThisSession = true
                consecutiveClassicBounceCount = 1
                com.example.data.AppLogger.info("WEB-UI", "Auto-switch Classic: MANUAL_RETRY (src=banner-retry)")
                switchWebViewToClassicUi("banner-retry")
            },
            onContinueNewUi = {
                isClassicBounceBannerDismissed = true
                classicBounceLoopStopped = false
                consecutiveClassicBounceCount = 0
                lastAppliedUiMode = com.example.data.XboxWebUiMode.NEW_UI
                SettingsRepository.updateXboxWebUiMode(com.example.data.XboxWebUiMode.NEW_UI)
                com.example.data.AppLogger.info("WEB-UI", "Banner: keep New UI")
            },
            onDismissClassicBounce = {
                isClassicBounceBannerDismissed = true
                dismissedAtWebMarket = lastSeenWebMarketLocale
                com.example.data.AppLogger.info(
                    "WEB-UI",
                    "Banner: dismiss New UI prompt (mkt=${lastSeenWebMarketLocale.ifBlank { "default" }})"
                )
            },
            webViewInstance = webViewInstance,
            isBottomNoticeFocused = isBottomNoticeFocused,
            otherAppUiOpen = otherAppUiOpen,
            onRequestBottomNoticeFocus = { isBottomNoticeFocused = true },
            onReleaseBottomNoticeFocus = { isBottomNoticeFocused = false },
            modifier = Modifier.fillMaxSize()
        )

        val activeGameKey = remember(currentMainFrameUrl, initialUrl, gameProfile.gameId, streamUiState.gameTitle) {
            when {
                gameProfile.gameId.isNotBlank() && gameProfile.gameId != "generic" -> gameProfile.gameId.lowercase()
                else -> {
                    val urlSlug = Regex("/play/(?:launch|games)/([^/?#]+)", RegexOption.IGNORE_CASE)
                        .find(currentMainFrameUrl.ifBlank { initialUrl })
                        ?.groupValues?.getOrNull(1)
                        ?.lowercase()
                        ?.replace(Regex("[^a-z0-9_-]+"), "_")
                        ?.trim('_')
                        ?.takeIf { it.isNotBlank() }
                    urlSlug ?: streamUiState.gameTitle
                        ?.lowercase()
                        ?.replace(Regex("[^a-z0-9]+"), "_")
                        ?.trim('_')
                        ?.takeIf { it.isNotBlank() }
                }
            }
        }
        val activeGameDisplayName = remember(streamUiState.gameTitle, gameProfile.title, gameProfile.gameId, activeGameKey) {
            streamUiState.gameTitle?.takeIf { it.isNotBlank() }
                ?: gameProfile.title.takeIf { gameProfile.gameId != "generic" && it.isNotBlank() }
                ?: activeGameKey
        }

        val activeGameUrl = currentMainFrameUrl.ifBlank { initialUrl }
        val smartLayoutVersion by com.example.data.SmartGamepadLayoutCatalog.catalogVersion.collectAsState()

        LaunchedEffect(
            activeGameKey,
            activeGameDisplayName,
            activeGameUrl,
            gameProfile.gameId,
            config.gamepadLayoutPreset,
            config.gamepadLayoutMode,
            smartLayoutVersion,
            isRemotePadConnected
        ) {
            val resolvedPreset = if (config.gamepadLayoutMode == com.example.data.GamepadLayoutMode.AUTO_BY_GAME) {
                com.example.data.SmartGamepadLayoutCatalog.resolveAutoProfile(
                    gameKey = activeGameKey,
                    gameDisplayName = activeGameDisplayName,
                    gameUrl = activeGameUrl
                )?.basePreset ?: config.gamepadLayoutPreset
            } else {
                config.gamepadLayoutPreset
            }
            val keyLower = (activeGameKey ?: gameProfile.gameId).lowercase()
            val presetId = when {
                config.gamepadLayoutMode == com.example.data.GamepadLayoutMode.AUTO_BY_GAME -> when (resolvedPreset) {
                    com.example.data.GamepadLayoutPreset.FPS_PRO -> "fps"
                    com.example.data.GamepadLayoutPreset.RACING -> "racing"
                    com.example.data.GamepadLayoutPreset.FIGHTING -> "action"
                    com.example.data.GamepadLayoutPreset.COMPACT -> "action"
                    com.example.data.GamepadLayoutPreset.SPORTS -> "standard"
                    com.example.data.GamepadLayoutPreset.STANDARD -> "standard"
                }
                keyLower.contains("fortnite") || keyLower.contains("halo") || keyLower.contains("call_of_duty") || keyLower.contains("cod") || keyLower.contains("apex") || keyLower.contains("battlefield") -> "fps"
                keyLower.contains("forza") || keyLower.contains("f1") || keyLower.contains("dirt") || keyLower.contains("need_for_speed") || keyLower.contains("asphalt") -> "racing"
                keyLower.contains("starfield") || keyLower.contains("gta") || keyLower.contains("elden") || keyLower.contains("assassin") || keyLower.contains("mortal_kombat") -> "action"
                else -> when (resolvedPreset) {
                    com.example.data.GamepadLayoutPreset.FPS_PRO -> "fps"
                    com.example.data.GamepadLayoutPreset.COMPACT -> "action"
                    com.example.data.GamepadLayoutPreset.FIGHTING -> "action"
                    com.example.data.GamepadLayoutPreset.RACING -> "racing"
                    com.example.data.GamepadLayoutPreset.SPORTS -> "standard"
                    com.example.data.GamepadLayoutPreset.STANDARD -> "standard"
                }
            }
            com.example.cloudplay.RemotePadTvServer.notifyActiveGameChanged(
                gameKey = activeGameKey.orEmpty(),
                gameTitle = activeGameDisplayName.orEmpty(),
                presetName = presetId
            )
        }

        // Virtual Gamepad Overlay (never rendered over the full-screen loading screen)
        if (effectiveShowVirtualController && !isLoadingOverlayVisible) {
            VirtualGamepadOverlay(
                webView = webViewInstance,
                gameKey = activeGameKey,
                gameDisplayName = activeGameDisplayName,
                gameUrl = activeGameUrl,
                onOverlayModalOpenChanged = { isVirtualPadModalOpen = it },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Measure actual <video> top position in WebView ONLY in Portrait mode (0 JS polling overhead in Landscape)
        val configuration = androidx.compose.ui.platform.LocalConfiguration.current
        val isPortraitMode = configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
        var videoTopRatio by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(webViewInstance, streamUiState.isGameActive, isPortraitMode) {
            val wv = webViewInstance ?: return@LaunchedEffect
            if (!isPortraitMode) {
                videoTopRatio = 0f
                return@LaunchedEffect
            }
            var sampleCount = 0
            while (sampleCount < 6) {
                try {
                    wv.evaluateJavascript(
                        "(function(){var v=document.querySelector('video#stream-video,video[data-testid=\"stream-video\"],#segmented-video video,video');var vh=window.innerHeight||1;var vw=window.innerWidth||1;if(!v){return (vh>vw)?(Math.max(0,(vh-(vw*9/16))/2)/vh).toFixed(4):'0';}var r=v.getBoundingClientRect();var aspect=(v.videoWidth>0&&v.videoHeight>0)?(v.videoWidth/v.videoHeight):(16/9);var rh=r.width/aspect;var topPx=r.top;if(r.height>rh+4){topPx=r.top+(r.height-rh)/2;}return Math.max(0,Math.min(0.48,topPx/vh)).toFixed(4);})()"
                    ) { res ->
                        val parsed = res?.trim()?.removeSurrounding("\"")?.toFloatOrNull()
                        if (parsed != null && parsed in 0f..0.48f) {
                            videoTopRatio = parsed
                        }
                    }
                } catch (_: Exception) {}
                sampleCount++
                kotlinx.coroutines.delay(if (videoTopRatio > 0.04f) 5000L else 2000L)
            }
        }

        // In-game Floating HUD Pill (hidden while full-screen loading overlay is visible)
        if (!isLoadingOverlayVisible) {
        IsolatedFloatingHud(
            isGameActive = streamUiState.isGameActive,
            virtualControllerEnabled = effectiveShowVirtualController,
            physicalControllerConnected = gamepadStatus.hasPhysicalController,
            controllerName = gamepadStatus.controllerName,
            onToggleNetwork = {
                if (VpnManager.state.value.mode == NetworkMode.VPN_JAPAN) {
                    streamController.forceSwitchToDirectNetwork()
                } else {
                    VpnManager.connect(context)
                }
            },
            onToggleVirtualController = {
                if (effectiveShowVirtualController) {
                    manualVirtualPadOverrideWithPhys = false
                    SettingsRepository.updateShowVirtualController(false)
                } else {
                    if (gamepadStatus.hasPhysicalController && config.autoHideVirtualOnPhysicalController) {
                        manualVirtualPadOverrideWithPhys = true
                    }
                    SettingsRepository.updateShowVirtualController(true)
                }
            },
            onOpenSettings = {
                com.example.data.AppLogger.info("UI", "Open Quick Settings")
                showQuickSettingsDialog = true
            },
            onNavigateHome = onNavigateBackToDashboard,
            onReloadPage = {
                val curWvUrl = webViewInstance?.url ?: currentMainFrameUrl
                pendingAppNavReason = "hud-reload"
                com.example.data.AppLogger.info(
                    "RESET",
                    "HUD reload: ${com.example.data.AppLogger.safeUrlHostPath(curWvUrl)} mode=${config.xboxWebUiMode.name}"
                )
                webViewInstance?.reload()
            },
            onToggleClarityBoost = { enabled ->
                SettingsRepository.updateClarityBoost(enabled)
                webViewInstance?.evaluateJavascript("if (window.__toggleClarityBoost) window.__toggleClarityBoost($enabled);", null)
            },
            clarityBoostActive = config.clarityBoostEnabled,
            translationActive = effectiveTranslate,
            onToggleTranslation = { enabled ->
                if (config.isEnglishUI() && enabled) {
                    SettingsRepository.updateAppLanguage(com.example.data.AppLanguage.VIETNAMESE)
                }
                SettingsRepository.updateXcloudTranslate(enabled)
                webViewInstance?.evaluateJavascript(
                    "if (window.__toggleXCloudTranslation) window.__toggleXCloudTranslation($enabled);",
                    null
                )
            },
            hideStreamStats = config.hideStreamStatsOverlay,
            onToggleHideStreamStats = { hide ->
                SettingsRepository.updateHideStreamStatsOverlay(hide)
                webViewInstance?.evaluateJavascript(
                    "if (window.__toggleStreamStatsOverlay) window.__toggleStreamStatsOverlay($hide);",
                    null
                )
            },
            onSelectLadderStep = { stepIdx ->
                com.example.cloudplay.AdaptiveQualityManager.setStepManually(stepIdx)
            },
            onToggleAutoAdapting = { enabled ->
                com.example.cloudplay.AdaptiveQualityManager.toggleAutoAdapting(enabled)
            },
            onSelectCellularMode = { mode -> SettingsRepository.updateCellularMode(mode) },
            onToggleWifiSpeedFirst = { enabled -> SettingsRepository.updateWifiSpeedFirstPriority(enabled) },
            gameProfile = gameProfile,
            onOpenTranslator = {
                com.example.data.AppLogger.info("UI", "Open Translator (HUD)")
                showTranslatorDialog = true
            },
            onToggleOrientation = {
                if (isInActiveGameStream && !isRealTvHardware) {
                    com.example.data.AppLogger.info("UI", "HUD flip landscape side")
                    (activity as? com.example.MainActivity)?.flipLockedLandscapeSide()
                } else {
                    com.example.data.AppLogger.info("UI", "HUD toggle orientation")
                    (activity as? com.example.MainActivity)?.toggleOrientation()
                }
            },
            videoTopRatio = videoTopRatio,
            lowEndDeviceMode = config.lowEndDeviceMode,
            onSelectFortniteControlMode = { useVirtualFpsPro ->
                if (useVirtualFpsPro) {
                    SettingsRepository.updateGamepadLayoutPreset(com.example.data.GamepadLayoutPreset.FPS_PRO)
                    SettingsRepository.updateGamepadSprintLockEnabled(true)
                    SettingsRepository.updateShowVirtualController(true)
                    webViewInstance?.evaluateJavascript("if (window.__setVirtualGamepadEnabled) window.__setVirtualGamepadEnabled(true);", null)
                } else {
                    SettingsRepository.updateShowVirtualController(false)
                    val keepSynth = isRemotePadConnected
                    webViewInstance?.evaluateJavascript("if (window.__setVirtualGamepadEnabled) window.__setVirtualGamepadEnabled($keepSynth);", null)
                }
            },
            onToggleRecording = {
                com.example.cloudplay.ZeroLagScreenRecorder.toggleRecording(context, webViewInstance)
            },
            xboxWebUiMode = config.xboxWebUiMode,
            onSelectXboxWebUiMode = { uiMode ->
                val rawCur = webViewInstance?.url ?: currentMainFrameUrl.ifBlank { lastXboxUrl }
                SettingsRepository.updateXboxWebUiMode(uiMode)
                if (uiMode == com.example.data.XboxWebUiMode.CLASSIC) {
                    switchWebViewToClassicUi("chuyển nhanh sang Giao diện cũ (CLASSIC) từ HUD")
                } else {
                    val target = SettingsRepository.formatXboxUrlWithLocale(
                        rawCur,
                        effectiveLocale,
                        uiMode
                    )
                    pendingAppNavReason = "hud-new-ui"
                    com.example.data.AppLogger.info(
                        "WEB-UI",
                        "Quick UI switch: mode=${uiMode.name} ${com.example.data.AppLogger.safeUrlHostPath(rawCur)} -> ${com.example.data.AppLogger.safeUrlHostPath(target)}"
                    )
                    webViewInstance?.loadUrl(target)
                }
                val noticeMsg = if (uiMode == com.example.data.XboxWebUiMode.CLASSIC) {
                    context.getString(R.string.notice_switched_classic_ui)
                } else {
                    context.getString(R.string.notice_switched_new_ui)
                }
                com.example.ui.components.NoticeCenter.success(noticeMsg)
            },
            onHudOpenStateChanged = { open -> isHudOpen = open }
        )
        }

        // Full-screen Game Launch Loading Overlay — rendered ABOVE WebView, VirtualPad, and HUD
        val launchLookupUrl = currentMainFrameUrl.ifBlank { activeSessionInitialUrl }
        val isSpecificGameLaunchUrl = remember(launchLookupUrl, activeSessionInitialUrl) {
            val combined = "$launchLookupUrl $activeSessionInitialUrl"
            combined.contains("/play/games/", ignoreCase = true) ||
                combined.contains("/play/launch/", ignoreCase = true) ||
                combined.contains("/products/", ignoreCase = true) ||
                combined.contains("/games/", ignoreCase = true)
        }
        val libraryGames by com.example.data.GameLibraryRepository.games.collectAsState()
        val matchedLaunchGame = remember(libraryGames, launchLookupUrl, activeSessionInitialUrl, streamUiState.gameTitle) {
            com.example.data.GameLibraryRepository.findGameForLaunch(launchLookupUrl, streamUiState.gameTitle)
                ?: com.example.data.GameLibraryRepository.findGameForLaunch(activeSessionInitialUrl, streamUiState.gameTitle)
        }
        val resolvedLaunchTitle = remember(matchedLaunchGame, streamUiState.gameTitle, gameProfile, isSpecificGameLaunchUrl, launchLookupUrl) {
            matchedLaunchGame?.title?.takeIf { it.isNotBlank() }
                ?: streamUiState.gameTitle?.takeIf {
                    it.isNotBlank() &&
                        !it.equals("Xbox Cloud Game", ignoreCase = true) &&
                        !it.equals("Xbox Game", ignoreCase = true) &&
                        !it.equals("Xbox Cloud Gaming", ignoreCase = true)
                }
                ?: gameProfile.title.takeIf { gameProfile.gameId != "generic" && it.isNotBlank() }
                ?: if (isSpecificGameLaunchUrl) {
                    val slug = com.example.data.GameLibraryRepository.extractSlug(launchLookupUrl)
                        .ifBlank { com.example.data.GameLibraryRepository.extractSlug(activeSessionInitialUrl) }
                    slug.takeIf { it.isNotBlank() }?.split("-", "_")
                        ?.filter { it.isNotBlank() }
                        ?.joinToString(" ") { w -> w.replaceFirstChar { c -> c.uppercaseChar() } }
                } else null
        }
        val resolvedLaunchSubtitle = remember(matchedLaunchGame, config.appLanguage) {
            matchedLaunchGame?.publisher?.takeIf { it.isNotBlank() }
                ?: matchedLaunchGame?.localizedCategory(config.isEnglishUI())?.takeIf { it.isNotBlank() }
        }
        val resolvedLaunchImageUrl = remember(matchedLaunchGame, streamUiState.gameImageUrl, isSpecificGameLaunchUrl) {
            matchedLaunchGame?.heroImageUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: matchedLaunchGame?.imageUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: if (isSpecificGameLaunchUrl) streamUiState.gameImageUrl?.takeIf { it.startsWith("http", ignoreCase = true) } else null
        }
        val resolvedLaunchPortraitImageUrl = remember(matchedLaunchGame, streamUiState.gameImageUrl, isSpecificGameLaunchUrl) {
            matchedLaunchGame?.imageUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: matchedLaunchGame?.heroImageUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: if (isSpecificGameLaunchUrl) streamUiState.gameImageUrl?.takeIf { it.startsWith("http", ignoreCase = true) } else null
        }
        val launchResolutionTag = remember(config.lowEndDeviceMode, config.forceDesktopUserAgent, config.cellularMode) {
            if (config.lowEndDeviceMode || !config.forceDesktopUserAgent || config.cellularMode == com.example.data.CellularOptimizationMode.DATA_SAVER_HIGH_SPEED) {
                "720p"
            } else {
                "1080p"
            }
        }
        IsolatedInGameLoadingOverlay(
            isLoading = isLoadingOverlayVisible,
            progress = pageLoadingProgress,
            hasGamepad = gamepadStatus.hasPhysicalController || isRemotePadConnected,
            gameProfile = gameProfile,
            gameTitleOverride = resolvedLaunchTitle,
            gameSubtitleOverride = resolvedLaunchSubtitle,
            gameImageUrl = resolvedLaunchImageUrl,
            portraitGameImageUrl = resolvedLaunchPortraitImageUrl,
            supportsNativeTouch = matchedLaunchGame?.supportsTouch,
            targetResolutionTag = launchResolutionTag,
            targetFps = config.streamFpsCap.fps,
            lowEndDeviceMode = config.lowEndDeviceMode,
            onNavigateHome = onNavigateBackToDashboard,
            onSkip = { isPageLoading = false },
            modifier = Modifier.fillMaxSize()
        )

        // In-Game Quick Settings Sheet (Opened from "Cài đặt" in Expanded HUD)
        if (showQuickSettingsDialog) {
            com.example.ui.components.QuickSettingsSheetDialog(
                config = config,
                onToggleVirtualController = { enabled ->
                    SettingsRepository.updateShowVirtualController(enabled)
                    val keepSynth = enabled || isRemotePadConnected
                    webViewInstance?.evaluateJavascript(
                        "if (window.__setVirtualGamepadEnabled) window.__setVirtualGamepadEnabled($keepSynth);",
                        null
                    )
                },
                onSelectXboxWebUiMode = { uiMode ->
                    val rawCur = webViewInstance?.url ?: currentMainFrameUrl.ifBlank { lastXboxUrl }
                    SettingsRepository.updateXboxWebUiMode(uiMode)
                    if (uiMode == com.example.data.XboxWebUiMode.CLASSIC) {
                        switchWebViewToClassicUi("quick-settings-classic")
                    } else {
                        val target = SettingsRepository.formatXboxUrlWithLocale(
                            rawCur,
                            effectiveLocale,
                            uiMode
                        )
                        pendingAppNavReason = "quick-settings-new-ui"
                        com.example.data.AppLogger.info(
                            "WEB-UI",
                            "HUD UI switch: mode=${uiMode.name} ${com.example.data.AppLogger.safeUrlHostPath(rawCur)} -> ${com.example.data.AppLogger.safeUrlHostPath(target)}"
                        )
                        webViewInstance?.loadUrl(target)
                    }
                },
                onToggleRecording = {
                    val wasRecording = com.example.cloudplay.ZeroLagScreenRecorder.state.value.isRecording
                    if (!wasRecording) {
                        showQuickSettingsDialog = false
                    }
                    com.example.cloudplay.ZeroLagScreenRecorder.toggleRecording(context, webViewInstance)
                },
                onDismiss = {
                    com.example.data.AppLogger.info("UI", "Close Quick Settings")
                    showQuickSettingsDialog = false
                }
            )
        }

        // Smart Translator Dialog
        if (showTranslatorDialog) {
            com.example.ui.components.SmartTranslatorDialog(
                onDismissRequest = { showTranslatorDialog = false },
                onForceTranslatePage = {
                    webViewInstance?.evaluateJavascript("if (window.__forceTranslateEntirePage) window.__forceTranslateEntirePage();", null)
                }
            )
        }

    }
}

@Composable
private fun IsolatedInGameLoadingOverlay(
    isLoading: Boolean,
    progress: Float,
    hasGamepad: Boolean,
    gameProfile: com.example.data.GameOptimizationProfile,
    gameTitleOverride: String? = null,
    gameSubtitleOverride: String? = null,
    gameImageUrl: String? = null,
    portraitGameImageUrl: String? = null,
    supportsNativeTouch: Boolean? = null,
    targetResolutionTag: String = "1080p",
    targetFps: Int = 60,
    lowEndDeviceMode: Boolean,
    onNavigateHome: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val vpnSnapshot = if (isLoading) {
        val liveVpn by VpnManager.state.collectAsState()
        liveVpn
    } else {
        remember { VpnManager.state.value }
    }
    com.example.ui.components.InGameLoadingOverlay(
        isLoading = isLoading,
        progress = progress,
        targetServerName = "${vpnSnapshot.currentServer.flag} ${vpnSnapshot.currentServer.name}",
        hasGamepad = hasGamepad,
        gameProfile = gameProfile,
        gameTitleOverride = gameTitleOverride,
        gameSubtitleOverride = gameSubtitleOverride,
        gameImageUrl = gameImageUrl,
        portraitGameImageUrl = portraitGameImageUrl,
        supportsNativeTouch = supportsNativeTouch,
        targetResolutionTag = targetResolutionTag,
        targetFps = targetFps,
        realLatencyMs = if (vpnSnapshot.mode == NetworkMode.DIRECT_NETWORK) vpnSnapshot.directLatencyMs else vpnSnapshot.latencyMs,
        lowEndDeviceMode = lowEndDeviceMode,
        onNavigateHome = onNavigateHome,
        onSkip = onSkip,
        modifier = modifier
    )
}

private data class UnlockFailBannerSlice(
    val promptServer: com.example.vpn.ServerLocation?,
    val suggestedServer: com.example.vpn.ServerLocation?,
    val suggestedPingMs: Int?,
    val consecutiveCount: Int,
    val autoSwitchedFromServer: com.example.vpn.ServerLocation?,
    val pendingAutoSwitchServer: com.example.vpn.ServerLocation?,
    val pendingAutoSwitchPingMs: Int?,
    val countdownSeconds: Int?,
    val likelyNonServerCause: Boolean,
    val currentServer: com.example.vpn.ServerLocation
)

@Composable
private fun IsolatedInGameNoticeLayer(
    streamController: StreamController,
    isLoadingOverlayVisible: Boolean,
    isStreamConnected: Boolean,
    isTvMode: Boolean,
    isVirtualGamepadVisible: Boolean,
    lowEndDeviceMode: Boolean,
    showReturnButton: Boolean,
    onReturnToGame: () -> Unit,
    effectiveLocale: String,
    isMarketFallbackLatched: Boolean,
    onResetMarketToEnUs: () -> Unit,
    onDismissMarketFallback: () -> Unit,
    onClearMarketFallbackOnServerSwitch: () -> Unit,
    showClassicBounceNotice: Boolean,
    onRetryClassic: () -> Unit,
    onContinueNewUi: () -> Unit,
    onDismissClassicBounce: () -> Unit,
    webViewInstance: WebView?,
    isBottomNoticeFocused: Boolean,
    otherAppUiOpen: Boolean,
    onRequestBottomNoticeFocus: () -> Unit,
    onReleaseBottomNoticeFocus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val streamUiState by streamController.uiState.collectAsState()
    val vpnMode by remember {
        VpnManager.state.map { it.mode }.distinctUntilChanged()
    }.collectAsState(initial = VpnManager.state.value.mode)

    val unlockSlice by remember {
        VpnManager.state.map { s ->
            UnlockFailBannerSlice(
                promptServer = s.unlockFailPromptServer,
                suggestedServer = s.unlockFailSuggestedServer,
                suggestedPingMs = s.unlockFailSuggestedPingMs,
                consecutiveCount = s.unlockFailConsecutiveCount,
                autoSwitchedFromServer = s.unlockFailAutoSwitchedFromServer,
                pendingAutoSwitchServer = s.unlockFailPendingAutoSwitchServer,
                pendingAutoSwitchPingMs = s.unlockFailPendingAutoSwitchPingMs,
                countdownSeconds = s.unlockFailCountdownSeconds,
                likelyNonServerCause = s.unlockFailLikelyNonServerCause,
                currentServer = s.currentServer
            )
        }.distinctUntilChanged()
    }.collectAsState(
        initial = VpnManager.state.value.let { s ->
            UnlockFailBannerSlice(
                promptServer = s.unlockFailPromptServer,
                suggestedServer = s.unlockFailSuggestedServer,
                suggestedPingMs = s.unlockFailSuggestedPingMs,
                consecutiveCount = s.unlockFailConsecutiveCount,
                autoSwitchedFromServer = s.unlockFailAutoSwitchedFromServer,
                pendingAutoSwitchServer = s.unlockFailPendingAutoSwitchServer,
                pendingAutoSwitchPingMs = s.unlockFailPendingAutoSwitchPingMs,
                countdownSeconds = s.unlockFailCountdownSeconds,
                likelyNonServerCause = s.unlockFailLikelyNonServerCause,
                currentServer = s.currentServer
            )
        }
    )

    val autoSwitchedFrom = unlockSlice.autoSwitchedFromServer
    val promptServer = unlockSlice.promptServer
    val pendingAutoSrv = unlockSlice.pendingAutoSwitchServer
    val pendingCountdownSec = unlockSlice.countdownSeconds
    val dismissedUnlockFailKey by com.example.ui.components.UnlockFailNoticeDismissal.dismissedEventKey.collectAsState()
    val unlockFailEventKey = com.example.ui.components.UnlockFailNoticeDismissal.buildEventKey(
        promptServerKey = promptServer?.addressPortKey,
        autoSwitchedFromKey = autoSwitchedFrom?.addressPortKey,
        consecutiveCount = unlockSlice.consecutiveCount
    )
    LaunchedEffect(unlockFailEventKey) {
        com.example.ui.components.UnlockFailNoticeDismissal.clearIfEventGone(unlockFailEventKey)
    }

    // Chỉ tải lại WebView đúng 1 lần sau khi đếm ngược tự thử kết thúc (và không đang vào/chơi game).
    LaunchedEffect(autoSwitchedFrom?.id, unlockSlice.currentServer.id, webViewInstance) {
        val currentUrl = webViewInstance?.url.orEmpty()
        if (autoSwitchedFrom != null &&
            webViewInstance != null &&
            autoSwitchedFrom.id != unlockSlice.currentServer.id &&
            !isStreamConnected &&
            !currentUrl.contains("/launch/", ignoreCase = true)
        ) {
            com.example.data.AppLogger.info(
                "UNLOCK",
                "Reload WebView after auto-switch: ${autoSwitchedFrom.name} -> ${unlockSlice.currentServer.name}"
            )
            val safeCountry = org.json.JSONObject.quote(unlockSlice.currentServer.countryCode)
            val safeIp = org.json.JSONObject.quote(unlockSlice.currentServer.ip)
            val safeAzure = org.json.JSONObject.quote(unlockSlice.currentServer.azureEndpoint)
            val safeLocale = org.json.JSONObject.quote(effectiveLocale)
            webViewInstance.evaluateJavascript(
                "window.__lastUnlockSignal = null; if (window.__updateRegionAndLocale) window.__updateRegionAndLocale({ country: $safeCountry, ip: $safeIp, azureEndpoint: $safeAzure, bypassEnabled: true, locale: $safeLocale }); location.reload();",
                null
            )
        }
    }

    // ---- KHE A: Thông báo trạng thái (giữa-trên) ----
    val topNotices = buildList {
        if (!isLoadingOverlayVisible && !isStreamConnected && pendingAutoSrv != null && pendingCountdownSec != null) {
            val pendingPingSuffix = unlockSlice.pendingAutoSwitchPingMs?.takeIf { it > 0 }?.let { " · $it ms" } ?: ""
            add(
                NoticeItem(
                    id = "unlock_fail_auto_switch_countdown",
                    slot = NoticeSlot.TOP,
                    severity = NoticeSeverity.WARNING,
                    priority = NoticePriority.VPN_COUNTDOWN,
                    title = stringResource(R.string.notice_unlock_auto_switch_countdown, pendingCountdownSec),
                    subtitle = "${pendingAutoSrv.flag} ${pendingAutoSrv.name}$pendingPingSuffix".trim(),
                    actions = listOf(
                        NoticeAction(
                            label = stringResource(R.string.btn_cancel),
                            variant = PopupButtonVariant.SECONDARY,
                            testTag = "cancel_unlock_auto_switch_btn",
                            onClick = {
                                VpnManager.cancelPendingUnlockAutoSwitch(reason = "user-cancel-countdown", consumeBudget = true)
                            }
                        )
                    ),
                    testTag = "unlock_fail_countdown_banner"
                )
            )
        }

        if (showReturnButton) {
            add(
                NoticeItem(
                    id = "return_to_game",
                    slot = NoticeSlot.TOP,
                    severity = NoticeSeverity.INFO,
                    priority = NoticePriority.RETURN_TO_GAME,
                    title = stringResource(R.string.notice_external_page_title),
                    actions = listOf(
                        NoticeAction(
                            label = stringResource(R.string.notice_return_to_game_btn),
                            variant = PopupButtonVariant.PRIMARY,
                            testTag = "return_to_game_button",
                            onClick = onReturnToGame
                        )
                    ),
                    testTag = "return_to_game_notice"
                )
            )
        }

        if (!isLoadingOverlayVisible && streamUiState.showBanner) {
            val resolvedTitle = when (streamUiState.bannerKind) {
                StreamBannerKind.AUTO_VPN_LAUNCH -> stringResource(R.string.notice_auto_vpn_launch)
                StreamBannerKind.LAUNCHING_WILL_BYPASS -> stringResource(R.string.notice_launching_will_bypass)
                StreamBannerKind.MANUAL_VPN_DISCONNECT -> stringResource(R.string.notice_manual_vpn_disconnect)
                StreamBannerKind.DIRECT_CONNECTED -> stringResource(R.string.notice_direct_connected)
                StreamBannerKind.EXITED_GAME_REENABLE_VPN -> stringResource(R.string.notice_exited_game_reenable_vpn)
                StreamBannerKind.KEPT_VPN -> stringResource(R.string.notice_kept_vpn)
                StreamBannerKind.COUNTDOWN_AUTO_BYPASS -> {
                    val sec = streamUiState.countdownRemainingSeconds ?: 1
                    stringResource(R.string.notice_countdown_auto_bypass, sec)
                }
                StreamBannerKind.AUTO_BYPASS_DONE -> stringResource(R.string.notice_auto_bypass_done)
                StreamBannerKind.SHORTCUT_STATS_HIDDEN -> stringResource(R.string.notice_shortcut_stats_hidden)
                StreamBannerKind.SHORTCUT_STATS_SHOWN -> stringResource(R.string.notice_shortcut_stats_shown)
                StreamBannerKind.SHORTCUT_VPAD_ON -> stringResource(R.string.notice_shortcut_vpad_on)
                StreamBannerKind.SHORTCUT_VPAD_OFF -> stringResource(R.string.notice_shortcut_vpad_off)
                StreamBannerKind.NONE -> streamUiState.bannerMessage
            }
            val severity = when (streamUiState.bannerType) {
                BannerType.SUCCESS -> NoticeSeverity.SUCCESS
                BannerType.WARNING -> NoticeSeverity.WARNING
                BannerType.COUNTDOWN, BannerType.INFO -> NoticeSeverity.INFO
            }
            val priority = when (streamUiState.bannerType) {
                BannerType.COUNTDOWN -> NoticePriority.VPN_COUNTDOWN
                BannerType.WARNING -> NoticePriority.VPN_WARNING
                BannerType.SUCCESS, BannerType.INFO -> NoticePriority.STREAM_STATUS
            }
            val actions = when {
                streamUiState.bannerType == BannerType.COUNTDOWN -> listOf(
                    NoticeAction(
                        label = stringResource(R.string.btn_cancel),
                        variant = PopupButtonVariant.SECONDARY,
                        testTag = "cancel_bypass_button",
                        onClick = { streamController.cancelAutoBypass() }
                    )
                )
                streamUiState.bannerType == BannerType.WARNING && vpnMode == NetworkMode.VPN_JAPAN -> listOf(
                    NoticeAction(
                        label = stringResource(R.string.notice_btn_disconnect_vpn),
                        variant = PopupButtonVariant.PRIMARY,
                        testTag = "disconnect_vpn_banner_button",
                        onClick = { streamController.forceSwitchToDirectNetwork() }
                    )
                )
                else -> emptyList()
            }
            add(
                NoticeItem(
                    id = "stream_status_banner",
                    slot = NoticeSlot.TOP,
                    severity = severity,
                    priority = priority,
                    title = resolvedTitle,
                    actions = actions,
                    testTag = "status_banner"
                )
            )
        }

        if (!isLoadingOverlayVisible && streamUiState.clarityAutoDisabledActive) {
            add(
                NoticeItem(
                    id = "clarity_auto_disabled",
                    slot = NoticeSlot.TOP,
                    severity = NoticeSeverity.WARNING,
                    priority = NoticePriority.CLARITY_AUTO_OFF,
                    title = stringResource(R.string.notice_clarity_auto_disabled_title),
                    subtitle = stringResource(R.string.notice_clarity_auto_disabled_sub),
                    testTag = "clarity_auto_disabled_banner"
                )
            )
        }
    }

    // ---- KHE B: Nhắc có hành động (giữa-dưới, một khe duy nhất theo ưu tiên) ----
    val dismissLabel = stringResource(R.string.notice_btn_dismiss)
    val bottomNotices = buildList {
        if (!isLoadingOverlayVisible && !isStreamConnected) {
            val showUnlockFailNotice = pendingAutoSrv == null &&
                (promptServer != null || autoSwitchedFrom != null) &&
                !com.example.ui.components.UnlockFailNoticeDismissal.isDismissed(unlockFailEventKey, dismissedUnlockFailKey)
            if (showUnlockFailNotice) {
                val pingSuffix = unlockSlice.suggestedPingMs?.takeIf { it > 0 }?.let { " · $it ms" } ?: ""
                val failedSrv = autoSwitchedFrom ?: promptServer!!
                val failedLabel = "${failedSrv.flag} ${failedSrv.name}".trim()
                val titleText = if (unlockSlice.likelyNonServerCause && autoSwitchedFrom == null) {
                    stringResource(R.string.notice_unlock_fail_non_server_title)
                } else {
                    stringResource(R.string.notice_unlock_fail_title, failedLabel)
                }
                val subtitleText = if (autoSwitchedFrom != null) {
                    val targetSrv = unlockSlice.suggestedServer ?: unlockSlice.currentServer
                    val targetLabel = "${targetSrv.flag} ${targetSrv.name}".trim()
                    stringResource(R.string.notice_unlock_fail_auto_switched_sub, "$targetLabel$pingSuffix")
                } else if (unlockSlice.likelyNonServerCause) {
                    stringResource(R.string.notice_unlock_fail_non_server_sub)
                } else {
                    val suggested = unlockSlice.suggestedServer
                    if (suggested != null) {
                        val suggestedLabel = "${suggested.flag} ${suggested.name}".trim()
                        stringResource(R.string.notice_unlock_fail_suggested_sub, "$suggestedLabel$pingSuffix")
                    } else {
                        stringResource(R.string.notice_unlock_fail_generic_sub)
                    }
                }
                val dismissUnlockFailNotice: () -> Unit = {
                    com.example.ui.components.UnlockFailNoticeDismissal.markDismissed(unlockFailEventKey)
                    VpnManager.dismissUnlockFailPrompt()
                }
                val actions = buildList {
                    if (autoSwitchedFrom == null && promptServer != null) {
                        add(
                            NoticeAction(
                                label = stringResource(R.string.notice_btn_retry),
                                variant = if (unlockSlice.likelyNonServerCause) PopupButtonVariant.PRIMARY else PopupButtonVariant.SECONDARY,
                                testTag = "webview_unlock_fail_retry_btn",
                                onClick = {
                                    com.example.ui.components.UnlockFailNoticeDismissal.markDismissed(unlockFailEventKey)
                                    VpnManager.dismissUnlockFailPrompt()
                                    com.example.data.AppLogger.info("UNLOCK", "User manual retry on ${promptServer.name}")
                                    webViewInstance?.evaluateJavascript(
                                        "window.__lastUnlockSignal = null; location.reload();",
                                        null
                                    )
                                }
                            )
                        )
                        add(
                            NoticeAction(
                                label = stringResource(R.string.notice_btn_switch_server),
                                variant = if (unlockSlice.likelyNonServerCause) PopupButtonVariant.SECONDARY else PopupButtonVariant.PRIMARY,
                                testTag = "webview_unlock_fail_switch_btn",
                                onClick = {
                                    com.example.ui.components.UnlockFailNoticeDismissal.markDismissed(unlockFailEventKey)
                                    onClearMarketFallbackOnServerSwitch()
                                    val nextServer = VpnManager.confirmSwitchToNextBestServer(context)
                                    if (nextServer != null && webViewInstance != null) {
                                        val safeCountry = org.json.JSONObject.quote(nextServer.countryCode)
                                        val safeIp = org.json.JSONObject.quote(nextServer.ip)
                                        val safeAzure = org.json.JSONObject.quote(nextServer.azureEndpoint)
                                        val safeLocale = org.json.JSONObject.quote(effectiveLocale)
                                        webViewInstance.evaluateJavascript(
                                            "window.__lastUnlockSignal = null; if (window.__updateRegionAndLocale) window.__updateRegionAndLocale({ country: $safeCountry, ip: $safeIp, azureEndpoint: $safeAzure, bypassEnabled: true, locale: $safeLocale }); location.reload();",
                                            null
                                        )
                                    }
                                }
                            )
                        )
                    }
                    add(
                        NoticeAction(
                            label = dismissLabel,
                            variant = PopupButtonVariant.SECONDARY,
                            testTag = "webview_unlock_fail_dismiss_btn",
                            onClick = dismissUnlockFailNotice
                        )
                    )
                }
                add(
                    NoticeItem(
                        id = "unlock_fail_reminder",
                        slot = NoticeSlot.BOTTOM,
                        severity = if (autoSwitchedFrom == null && !unlockSlice.likelyNonServerCause) NoticeSeverity.ERROR else NoticeSeverity.WARNING,
                        priority = NoticePriority.UNLOCK_FAIL,
                        title = titleText,
                        subtitle = subtitleText,
                        actions = actions,
                        onDismiss = dismissUnlockFailNotice,
                        testTag = "webview_unlock_fail_reminder_banner"
                    )
                )
            }

            if (isMarketFallbackLatched && !effectiveLocale.equals("en-US", ignoreCase = true)) {
                add(
                    NoticeItem(
                        id = "market_fallback_en_us",
                        slot = NoticeSlot.BOTTOM,
                        severity = NoticeSeverity.WARNING,
                        priority = NoticePriority.MARKET_FALLBACK,
                        title = stringResource(R.string.notice_market_fallback_title, effectiveLocale),
                        subtitle = stringResource(R.string.notice_market_fallback_sub),
                        actions = listOf(
                            NoticeAction(
                                label = stringResource(R.string.notice_btn_return_en_us),
                                variant = PopupButtonVariant.PRIMARY,
                                testTag = "reset_market_to_en_us_banner_btn",
                                onClick = onResetMarketToEnUs
                            ),
                            NoticeAction(
                                label = dismissLabel,
                                variant = PopupButtonVariant.SECONDARY,
                                testTag = "market_fallback_dismiss_btn",
                                onClick = onDismissMarketFallback
                            )
                        ),
                        onDismiss = onDismissMarketFallback,
                        testTag = "market_fallback_en_us_banner"
                    )
                )
            }

            if (showClassicBounceNotice) {
                add(
                    NoticeItem(
                        id = "classic_bounce_reminder",
                        slot = NoticeSlot.BOTTOM,
                        severity = NoticeSeverity.WARNING,
                        priority = NoticePriority.CLASSIC_BOUNCE,
                        title = stringResource(R.string.notice_classic_bounce_title),
                        subtitle = stringResource(R.string.notice_classic_bounce_sub),
                        actions = listOf(
                            NoticeAction(
                                label = stringResource(R.string.notice_btn_retry),
                                variant = PopupButtonVariant.PRIMARY,
                                testTag = "classic_bounce_retry_btn",
                                onClick = onRetryClassic
                            ),
                            NoticeAction(
                                label = stringResource(R.string.notice_btn_use_new_ui),
                                variant = PopupButtonVariant.SECONDARY,
                                testTag = "classic_bounce_continue_new_ui_btn",
                                onClick = onContinueNewUi
                            ),
                            NoticeAction(
                                label = dismissLabel,
                                variant = PopupButtonVariant.SECONDARY,
                                testTag = "classic_bounce_dismiss_btn",
                                onClick = onDismissClassicBounce
                            )
                        ),
                        onDismiss = onDismissClassicBounce,
                        testTag = "classic_bounce_reminder_banner"
                    )
                )
            }
        }
    }

    val activeBottomNotice = bottomNotices.maxByOrNull { it.priority }
    val hasFocusableBottom = activeBottomNotice != null && activeBottomNotice.actions.isNotEmpty() && !otherAppUiOpen

    LaunchedEffect(hasFocusableBottom) {
        com.example.ui.components.GamepadUiNavigation.hasFocusableBottomNotice = hasFocusableBottom
        if (!hasFocusableBottom && isBottomNoticeFocused) {
            onReleaseBottomNoticeFocus()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            com.example.ui.components.GamepadUiNavigation.hasFocusableBottomNotice = false
        }
    }

    val noticeFocusTick = com.example.ui.components.GamepadUiNavigation.noticeFocusRequestTick
    var lastHandledNoticeFocusTick by remember { mutableStateOf(noticeFocusTick) }
    LaunchedEffect(noticeFocusTick, hasFocusableBottom) {
        if (noticeFocusTick != lastHandledNoticeFocusTick) {
            lastHandledNoticeFocusTick = noticeFocusTick
            if (hasFocusableBottom) {
                onRequestBottomNoticeFocus()
            }
        }
    }

    BackHandler(enabled = isBottomNoticeFocused) {
        activeBottomNotice?.onDismiss?.invoke()
        onReleaseBottomNoticeFocus()
    }

    InGameNoticeHost(
        topNotices = topNotices,
        bottomNotices = bottomNotices,
        isTvUiMode = isTvMode,
        isVirtualGamepadVisible = isVirtualGamepadVisible,
        lowEndDeviceMode = lowEndDeviceMode,
        isBottomNoticeFocused = isBottomNoticeFocused,
        onReleaseBottomNoticeFocus = onReleaseBottomNoticeFocus,
        onDismissFocusedBottomNotice = {
            activeBottomNotice?.onDismiss?.invoke()
            onReleaseBottomNoticeFocus()
        },
        modifier = modifier
    )
}

@Composable
private fun IsolatedFloatingHud(
    isGameActive: Boolean,
    virtualControllerEnabled: Boolean,
    physicalControllerConnected: Boolean,
    controllerName: String,
    onToggleNetwork: () -> Unit,
    onToggleVirtualController: () -> Unit,
    onOpenSettings: () -> Unit,
    onNavigateHome: () -> Unit,
    onReloadPage: () -> Unit,
    onToggleClarityBoost: (Boolean) -> Unit,
    clarityBoostActive: Boolean,
    translationActive: Boolean,
    onToggleTranslation: (Boolean) -> Unit,
    hideStreamStats: Boolean,
    onToggleHideStreamStats: (Boolean) -> Unit,
    onSelectLadderStep: (Int) -> Unit,
    onToggleAutoAdapting: (Boolean) -> Unit,
    onSelectCellularMode: (com.example.data.CellularOptimizationMode) -> Unit,
    onToggleWifiSpeedFirst: (Boolean) -> Unit,
    gameProfile: com.example.data.GameOptimizationProfile?,
    onOpenTranslator: () -> Unit,
    onToggleOrientation: () -> Unit,
    videoTopRatio: Float,
    lowEndDeviceMode: Boolean,
    onSelectFortniteControlMode: (Boolean) -> Unit,
    onToggleRecording: () -> Unit,
    xboxWebUiMode: com.example.data.XboxWebUiMode = com.example.data.XboxWebUiMode.CLASSIC,
    onSelectXboxWebUiMode: (com.example.data.XboxWebUiMode) -> Unit = {},
    onHudOpenStateChanged: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val config by SettingsRepository.config.collectAsState()
    val isTvMode = remember(config.appUiMode, context) {
        config.isEffectiveTvMode(context)
    }

    var isHudOpenInternal by remember { mutableStateOf(false) }
    val needFullLiveHudState = isHudOpenInternal || (isTvMode && !hideStreamStats)

    val networkStatus by remember {
        com.example.cloudplay.NetworkOptimizer.status.distinctUntilChanged { old, new ->
            old.isWifi == new.isWifi &&
                old.isCellular == new.isCellular &&
                old.hasVpnTransport == new.hasVpnTransport &&
                old.wifiRssiDbm == new.wifiRssiDbm &&
                old.wifiFrequencyMhz == new.wifiFrequencyMhz
        }
    }.collectAsState(initial = com.example.cloudplay.NetworkOptimizer.status.value)

    val recorderState by com.example.cloudplay.ZeroLagScreenRecorder.state.collectAsState()

    val vpnState = if (needFullLiveHudState) {
        val liveVpn by VpnManager.state.collectAsState()
        liveVpn
    } else {
        remember { VpnManager.state.value }
    }

    val translatedCount = if (needFullLiveHudState) {
        val liveTrans by XboxBridge.translationInfo.collectAsState()
        liveTrans.translatedCount
    } else {
        0
    }

    val adaptiveQualityState = if (needFullLiveHudState) {
        val liveAdaptive by com.example.cloudplay.AdaptiveQualityManager.state.collectAsState()
        liveAdaptive
    } else {
        remember { com.example.cloudplay.AdaptiveQualityManager.state.value }
    }

    val telemetry = if (needFullLiveHudState) {
        val liveTelemetry by com.example.cloudplay.NetworkOptimizer.telemetry.collectAsState()
        liveTelemetry
    } else {
        val minimalPingPair by remember {
            com.example.cloudplay.NetworkOptimizer.telemetry
                .map { it.rttMs to it.hasStatsSample }
                .distinctUntilChanged()
        }.collectAsState(
            initial = com.example.cloudplay.NetworkOptimizer.telemetry.value.let { it.rttMs to it.hasStatsSample }
        )
        remember(minimalPingPair.first, minimalPingPair.second) {
            com.example.cloudplay.StreamTelemetry(
                rttMs = minimalPingPair.first,
                hasStatsSample = minimalPingPair.second
            )
        }
    }

    val handleHudOpenChanged: (Boolean) -> Unit = { open ->
        isHudOpenInternal = open
        onHudOpenStateChanged(open)
    }

    if (isTvMode) {
        com.example.ui.tv.TvInGameFloatingHud(
            config = config,
            vpnState = vpnState,
            telemetry = telemetry,
            clarityBoostActive = clarityBoostActive,
            translationActive = translationActive,
            hideStreamStats = hideStreamStats,
            recorderState = recorderState,
            xboxWebUiMode = xboxWebUiMode,
            onToggleClarityBoost = onToggleClarityBoost,
            onToggleTranslation = onToggleTranslation,
            onToggleHideStreamStats = onToggleHideStreamStats,
            onToggleRecording = onToggleRecording,
            onToggleNetwork = onToggleNetwork,
            onSelectXboxWebUiMode = onSelectXboxWebUiMode,
            onReloadPage = onReloadPage,
            onOpenQuickSettings = onOpenSettings,
            onNavigateHome = onNavigateHome,
            onHudOpenStateChanged = handleHudOpenChanged
        )
    } else {
        FloatingHud(
            vpnState = vpnState,
            isGameActive = isGameActive,
            virtualControllerEnabled = virtualControllerEnabled,
            physicalControllerConnected = physicalControllerConnected,
            controllerName = controllerName,
            onToggleNetwork = onToggleNetwork,
            onToggleVirtualController = onToggleVirtualController,
            onOpenSettings = onOpenSettings,
            onNavigateHome = onNavigateHome,
            onReloadPage = onReloadPage,
            onToggleClarityBoost = onToggleClarityBoost,
            clarityBoostActive = clarityBoostActive,
            translationActive = translationActive,
            translatedCount = translatedCount,
            onToggleTranslation = onToggleTranslation,
            hideStreamStats = hideStreamStats,
            onToggleHideStreamStats = onToggleHideStreamStats,
            networkStatus = networkStatus,
            telemetry = telemetry,
            adaptiveQualityState = adaptiveQualityState,
            onSelectLadderStep = onSelectLadderStep,
            onToggleAutoAdapting = onToggleAutoAdapting,
            onSelectCellularMode = onSelectCellularMode,
            onToggleWifiSpeedFirst = onToggleWifiSpeedFirst,
            gameProfile = gameProfile,
            onOpenTranslator = onOpenTranslator,
            onToggleOrientation = onToggleOrientation,
            videoTopRatio = videoTopRatio,
            lowEndDeviceMode = lowEndDeviceMode,
            onSelectFortniteControlMode = onSelectFortniteControlMode,
            recorderState = recorderState,
            onToggleRecording = onToggleRecording,
            xboxWebUiMode = xboxWebUiMode,
            onSelectXboxWebUiMode = onSelectXboxWebUiMode,
            onHudOpenStateChanged = handleHudOpenChanged
        )
    }
}






