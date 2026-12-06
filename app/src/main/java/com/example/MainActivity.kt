package com.example

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.cloudplay.StreamController
import com.example.data.GameLibraryRepository
import com.example.data.SettingsRepository
import com.example.ui.CloudBrowserScreen
import com.example.ui.DashboardScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.vpn.VpnManager
import kotlinx.coroutines.launch


sealed class AppScreen {
    data object Dashboard : AppScreen()
    data class Browser(val url: String) : AppScreen()

    companion object {
        val Saver: Saver<AppScreen, String> = Saver(
            save = { screen ->
                when (screen) {
                    is Dashboard -> "DASHBOARD"
                    is Browser -> "BROWSER|${screen.url}"
                }
            },
            restore = { saved ->
                if (saved.startsWith("BROWSER|")) {
                    val url = saved.removePrefix("BROWSER|").ifBlank { "https://www.xbox.com/en-US/play" }
                    val cfg = SettingsRepository.config.value
                    val mode = cfg.xboxWebUiMode
                    val uaMode = if (cfg.forceDesktopUserAgent) "desktop" else "mobile"
                    com.example.data.AppLogger.info(
                        "WEB-UI",
                        "Restore Browser: ${com.example.data.AppLogger.safeUrlHostPath(url)} (mode=${mode.name} ua=$uaMode src=Saver)"
                    )
                    Browser(url)
                } else {
                    Dashboard
                }
            }
        )
    }
}

class MainActivity : ComponentActivity() {

    private lateinit var streamController: StreamController

    override fun onCreate(savedInstanceState: Bundle?) {
        val onCreateStartMs = android.os.SystemClock.elapsedRealtime()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val afterSuperAndEdgeMs = android.os.SystemClock.elapsedRealtime()

        // Keep screen awake while streaming Xbox games
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        )

        val t0 = android.os.SystemClock.elapsedRealtime()
        com.example.data.AppLogger.init(applicationContext)
        com.example.data.AppLogger.installCrashHandler(applicationContext)
        val t1 = android.os.SystemClock.elapsedRealtime()
        SettingsRepository.init(applicationContext)
        val t2 = android.os.SystemClock.elapsedRealtime()
        com.example.cloudplay.NetworkOptimizer.init(applicationContext)
        val t3 = android.os.SystemClock.elapsedRealtime()
        VpnManager.init(applicationContext)
        val t4 = android.os.SystemClock.elapsedRealtime()
        GameLibraryRepository.init(applicationContext)
        val t5 = android.os.SystemClock.elapsedRealtime()
        com.example.data.SessionHistoryRepository.init(applicationContext)
        val t6 = android.os.SystemClock.elapsedRealtime()
        streamController = StreamController(applicationContext)
        val t7 = android.os.SystemClock.elapsedRealtime()
        lockDisplayRefreshRateTo60Hz(false)
        val t8 = android.os.SystemClock.elapsedRealtime()

        setContent {
            val config by SettingsRepository.config.collectAsState()
            val targetLocale: java.util.Locale = remember(config.appLanguage) {
                val langCode = config.appLanguage.effectiveLanguageCode()
                java.util.Locale.forLanguageTag(langCode)
            }

            val baseContext = androidx.compose.ui.platform.LocalContext.current
            val currentOrientation = baseContext.resources.configuration.orientation
            val currentUiMode = baseContext.resources.configuration.uiMode
            val (localizedConfiguration, localizedWrapper) = remember(targetLocale, currentOrientation, currentUiMode) {
                val conf = android.content.res.Configuration(baseContext.resources.configuration)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    conf.setLocales(android.os.LocaleList(targetLocale))
                } else {
                    @Suppress("DEPRECATION")
                    conf.setLocale(targetLocale)
                }
                conf.setLayoutDirection(targetLocale)
                val localizedCtx = baseContext.createConfigurationContext(conf)
                val wrapper = object : android.content.ContextWrapper(this@MainActivity), androidx.activity.result.ActivityResultRegistryOwner {
                    override fun getResources(): android.content.res.Resources = localizedCtx.resources
                    override fun getAssets(): android.content.res.AssetManager = localizedCtx.assets
                    override fun getTheme(): android.content.res.Resources.Theme = localizedCtx.theme
                    override val activityResultRegistry: androidx.activity.result.ActivityResultRegistry
                        get() = this@MainActivity.activityResultRegistry
                }
                Pair(localizedCtx.resources.configuration, wrapper)
            }

            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalConfiguration provides localizedConfiguration,
                androidx.compose.ui.platform.LocalContext provides localizedWrapper,
                androidx.activity.compose.LocalActivityResultRegistryOwner provides this@MainActivity
            ) {
                MyApplicationTheme {
                    MainContent(
                        activity = this@MainActivity,
                        streamController = streamController,
                        onConnectVpnRequested = { handleVpnConnect() }
                    )
                }
            }
        }
        val t9 = android.os.SystemClock.elapsedRealtime()
        val totalOnCreateMs = (t9 - onCreateStartMs).coerceAtLeast(0L)
        val breakdown = "super+edge=${afterSuperAndEdgeMs - onCreateStartMs}ms, " +
            "AppLogger=${t1 - t0}ms, Settings=${t2 - t1}ms, NetOpt=${t3 - t2}ms, " +
            "Vpn=${t4 - t3}ms, GameLib=${t5 - t4}ms, History=${t6 - t5}ms, " +
            "StreamCtrl=${t7 - t6}ms, RefreshRate=${t8 - t7}ms, setContent=${t9 - t8}ms"
        com.example.data.PerformanceMonitor.recordStartupInitSummary(
            totalOnCreateMs = totalOnCreateMs,
            breakdown = breakdown,
            onCreateStartElapsedMs = onCreateStartMs
        )
        com.example.data.AppLogger.detailLazy("SYSTEM") {
            val dm = resources.displayMetrics
            val cfg = resources.configuration
            val am = getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            val memInfo = android.app.ActivityManager.MemoryInfo()
            runCatching { am?.getMemoryInfo(memInfo) }
            val totalMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(0L)
            val availMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(0L)
            val uiMode = SettingsRepository.config.value.appUiMode.name
            val isTv = SettingsRepository.config.value.isEffectiveTvMode(applicationContext)
            "Device init: ${Build.MANUFACTURER} ${Build.MODEL} | API ${Build.VERSION.SDK_INT} | " +
                "screen=${dm.widthPixels}x${dm.heightPixels}@${"%.2f".format(java.util.Locale.US, dm.density)} " +
                "(${cfg.screenWidthDp}x${cfg.screenHeightDp}dp ori=${cfg.orientation}) | " +
                "RAM=${availMb}/${totalMb}MB | uiMode=$uiMode(tv=$isTv) | onCreate=${totalOnCreateMs}ms"
        }
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
            runCatching { com.example.cloudplay.XboxBridge.queryHardwareCodecSupport() }
        }
    }

    override fun onStart() {
        super.onStart()
        com.example.data.AppLogger.info("SYSTEM", "App foreground")
        com.example.data.PerformanceMonitor.onAppStart()
        com.example.cloudplay.NetworkOptimizer.setAppForeground(true)
        VpnManager.onAppForeground()
        if (SettingsRepository.config.value.userAcceptedTerms && !isBrowserScreenActive) {
            com.example.data.UpdateChecker.checkOnAppLaunchIfNeeded(this)
            com.example.data.TvTransitionVideoCache.syncIfNeededAsync(applicationContext) {
                isBrowserScreenActive
            }
        }
    }

    override fun onResume() {
        super.onResume()
        com.example.data.AppLogger.detail("SYSTEM", "Activity resumed (browser=$isBrowserScreenActive)")
    }

    override fun onPause() {
        com.example.data.AppLogger.detail("SYSTEM", "Activity paused (browser=$isBrowserScreenActive)")
        com.example.cloudplay.PhysicalGamepadCaptureBus.releaseAllInGameKeys()
        com.example.cloudplay.RemotePadTvServer.forceReleaseAllInputsToNeutral()
        super.onPause()
    }

    override fun onStop() {
        com.example.cloudplay.PhysicalGamepadCaptureBus.releaseAllInGameKeys()
        com.example.cloudplay.RemotePadTvServer.forceReleaseAllInputsToNeutral()
        com.example.cloudplay.NetworkOptimizer.setAppForeground(false)
        VpnManager.onAppBackground()
        com.example.data.AppLogger.info("SYSTEM", "App background")
        com.example.data.PerformanceMonitor.onAppStop()
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            com.example.data.AppLogger.warn("SYSTEM", "Memory pressure high: trimLevel=$level (browser=$isBrowserScreenActive)")
        } else {
            com.example.data.AppLogger.detail("SYSTEM", "Memory trim: level=$level (browser=$isBrowserScreenActive)")
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        com.example.data.AppLogger.detail(
            "SYSTEM",
            "Config changed: ori=${newConfig.orientation} screen=${newConfig.screenWidthDp}x${newConfig.screenHeightDp}dp (browser=$isBrowserScreenActive)"
        )
    }

    override fun onDestroy() {
        com.example.data.AppLogger.detail("SYSTEM", "Activity destroyed")
        super.onDestroy()
        if (::streamController.isInitialized) {
            streamController.release()
        }
    }

    @Volatile
    private var isBrowserScreenActive = false

    internal fun isBrowserOrStreamActive(): Boolean = isBrowserScreenActive

    @Volatile
    internal var isTvTransitionOverlayActive: Boolean = false
    @Volatile
    internal var tvTransitionStartedAtMs: Long = 0L
    @Volatile
    internal var onSkipTvTransition: (() -> Unit)? = null
    private var swallowKeyUpCode: Int = -1
    private var swallowKeyUpUntilMs: Long = 0L
    private var swallowTouchUntilUp: Boolean = false

    private fun isTvTransitionSkipKey(keyCode: Int): Boolean {
        return keyCode == android.view.KeyEvent.KEYCODE_BACK ||
            keyCode == android.view.KeyEvent.KEYCODE_ESCAPE ||
            keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP ||
            keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN ||
            keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT ||
            keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT ||
            keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
            keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER ||
            keyCode == android.view.KeyEvent.KEYCODE_SPACE ||
            android.view.KeyEvent.isGamepadButton(keyCode)
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val nowMs = android.os.SystemClock.elapsedRealtime()
        if (isTvTransitionOverlayActive) {
            val code = event.keyCode
            if (code == android.view.KeyEvent.KEYCODE_VOLUME_UP ||
                code == android.view.KeyEvent.KEYCODE_VOLUME_DOWN ||
                code == android.view.KeyEvent.KEYCODE_VOLUME_MUTE
            ) {
                return super.dispatchKeyEvent(event)
            }
            if (event.action == android.view.KeyEvent.ACTION_DOWN &&
                event.repeatCount == 0 &&
                (nowMs - tvTransitionStartedAtMs) >= 150L &&
                isTvTransitionSkipKey(code)
            ) {
                swallowKeyUpCode = code
                swallowKeyUpUntilMs = nowMs + 500L
                isTvTransitionOverlayActive = false
                onSkipTvTransition?.invoke()
            }
            return true
        }
        if (swallowKeyUpCode != -1) {
            if (nowMs > swallowKeyUpUntilMs) {
                swallowKeyUpCode = -1
            } else if (event.action == android.view.KeyEvent.ACTION_UP && event.keyCode == swallowKeyUpCode) {
                swallowKeyUpCode = -1
                return true
            }
        }
        if (!isBrowserScreenActive && com.example.cloudplay.PhysicalGamepadCaptureBus.handleKeyEvent(event)) {
            return true
        }
        val routeToAppUi = !isBrowserScreenActive || com.example.ui.components.GamepadUiNavigation.effectiveShouldRouteToAppUi
        if (!routeToAppUi) {
            if (com.example.cloudplay.PhysicalGamepadCaptureBus.handleInGameKeyEvent(event)) {
                return true
            }
        } else if (event.action == android.view.KeyEvent.ACTION_DOWN &&
            com.example.ui.components.GamepadUiNavigation.isFromGamepadOrKeyboard(event)
        ) {
            com.example.ui.components.GamepadUiNavigation.onGamepadInteraction()
        }
        com.example.ui.components.GamepadUiNavigation.observeKeyEventPassively(event)
        val handled = super.dispatchKeyEvent(event)
        if (!handled && routeToAppUi) {
            if (com.example.ui.components.GamepadUiNavigation.handleActivityKeyEvent(event)) {
                return true
            }
        }
        return handled
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent?): Boolean {
        if (isTvTransitionOverlayActive) {
            if (ev != null &&
                ev.actionMasked == android.view.MotionEvent.ACTION_DOWN &&
                (android.os.SystemClock.elapsedRealtime() - tvTransitionStartedAtMs) >= 180L
            ) {
                swallowTouchUntilUp = true
                isTvTransitionOverlayActive = false
                onSkipTvTransition?.invoke()
            }
            return true
        }
        if (swallowTouchUntilUp) {
            if (ev == null ||
                ev.actionMasked == android.view.MotionEvent.ACTION_UP ||
                ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL
            ) {
                swallowTouchUntilUp = false
            }
            return true
        }
        if (ev != null && isBrowserScreenActive && !com.example.ui.components.GamepadUiNavigation.effectiveShouldRouteToAppUi) {
            if (com.example.cloudplay.PhysicalGamepadCaptureBus.handleInGameMouseEvent(ev)) {
                return true
            }
        }
        if (ev != null && ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            com.example.ui.components.GamepadUiNavigation.onTouchInteraction()
        }
        val normalizedEv = if (ev != null) {
            com.example.cloudplay.MultiTouchMotionEventNormalizer.normalizeIfRawScaled(ev)
        } else {
            null
        }
        if (ev != null && isBrowserScreenActive && com.example.data.AppLogger.isDetailedLoggingEnabled()) {
            val act = ev.actionMasked
            if (act == android.view.MotionEvent.ACTION_DOWN ||
                act == android.view.MotionEvent.ACTION_POINTER_DOWN ||
                act == android.view.MotionEvent.ACTION_POINTER_UP ||
                act == android.view.MotionEvent.ACTION_UP ||
                act == android.view.MotionEvent.ACTION_CANCEL
            ) {
                val actName = when (act) {
                    android.view.MotionEvent.ACTION_DOWN -> "ACT_DOWN"
                    android.view.MotionEvent.ACTION_POINTER_DOWN -> "ACT_PTR_DOWN"
                    android.view.MotionEvent.ACTION_POINTER_UP -> "ACT_PTR_UP"
                    android.view.MotionEvent.ACTION_UP -> "ACT_UP"
                    else -> "ACT_CANCEL"
                }
                val ptrCount = ev.pointerCount
                val idx = ev.actionIndex.coerceIn(0, (ptrCount - 1).coerceAtLeast(0))
                val ptrId = if (ptrCount > 0) ev.getPointerId(idx) else -1
                val px = if (ptrCount > 0) ev.getX(idx).toInt() else -1
                val py = if (ptrCount > 0) ev.getY(idx).toInt() else -1
                val rawX = if (ptrCount > 0) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ev.getRawX(idx).toInt() else ev.rawX.toInt()
                } else -1
                val rawY = if (ptrCount > 0) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ev.getRawY(idx).toInt() else ev.rawY.toInt()
                } else -1
                val p0Info = if (ptrCount >= 2) {
                    val x0 = ev.getX(0).toInt()
                    val y0 = ev.getY(0).toInt()
                    val wasNorm = normalizedEv != null
                    if (wasNorm) {
                        val (dxErr, dyErr) = com.example.cloudplay.MultiTouchMotionEventNormalizer.measureMaxRawLocalDelta(ev)
                        " p0=($x0,$y0) norm=true dRaw=(${dxErr.toInt()},${dyErr.toInt()})"
                    } else {
                        " p0=($x0,$y0) norm=false"
                    }
                } else {
                    ""
                }
                val src = ev.source
                val t = android.os.SystemClock.uptimeMillis()
                com.example.data.AppLogger.detailLazy("PAD-TOUCH") {
                    "node=ACTIVITY act=$actName ptr=$ptrId idx=$idx active=$ptrCount pos=($px,$py) raw=($rawX,$rawY)$p0Info src=0x${src.toString(16)} t=$t"
                }
            }
        }
        return if (normalizedEv != null) {
            try {
                super.dispatchTouchEvent(normalizedEv)
            } finally {
                normalizedEv.recycle()
            }
        } else {
            super.dispatchTouchEvent(ev)
        }
    }

    override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent?): Boolean {
        if (isTvTransitionOverlayActive) {
            return true
        }
        if (ev != null && !isBrowserScreenActive && com.example.cloudplay.PhysicalGamepadCaptureBus.handleGenericMotionEvent(ev)) {
            return true
        }
        val routeToAppUi = !isBrowserScreenActive || com.example.ui.components.GamepadUiNavigation.effectiveShouldRouteToAppUi
        if (ev != null && !routeToAppUi) {
            if (com.example.cloudplay.PhysicalGamepadCaptureBus.handleInGameMouseEvent(ev)) {
                return true
            }
        }
        if (ev != null && routeToAppUi) {
            if (com.example.ui.components.GamepadUiNavigation.handleGenericMotionEvent(ev)) {
                return true
            }
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            com.example.cloudplay.PhysicalGamepadCaptureBus.releaseAllInGameKeys()
        } else if (isBrowserScreenActive) {
            applyImmersiveFullscreen(true)
        }
    }

    fun applyImmersiveFullscreen(enable: Boolean) {
        if (!enable) {
            com.example.cloudplay.PhysicalGamepadCaptureBus.releaseAllInGameKeys()
            com.example.ui.components.GamepadUiNavigation.shouldRouteToAppUi = true
        }
        if (!enable && !isBrowserScreenActive) return
        isBrowserScreenActive = enable
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        if (enable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            lockDisplayRefreshRateTo60Hz(true)
            WindowCompat.setDecorFitsSystemWindows(window, false)
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            lockDisplayRefreshRateTo60Hz(false)
            WindowCompat.setDecorFitsSystemWindows(window, false)
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            insetsController.show(WindowInsetsCompat.Type.systemBars())
            resetOrientation()
        }
    }

    /**
     * Khóa tần số quét màn hình ở 60Hz khi đang trong phiên chơi Cloud Gaming để khớp nhịp 60fps của WebRTC,
     * triệt tiêu hiện tượng lệch pha VSync (micro-stuttering trên màn 90Hz/120Hz) và giảm 3-4°C nhiệt độ máy.
     * Khi thoát game (lock60Hz = false), khôi phục về tần số quét mặc định của hệ thống.
     */
    private fun lockDisplayRefreshRateTo60Hz(lock60Hz: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    this.display
                } else {
                    @Suppress("DEPRECATION")
                    windowManager.defaultDisplay
                }
                val supportedModes = display?.supportedModes ?: return
                val lp = window.attributes
                if (lock60Hz) {
                    val currentMode = display.mode
                    val sameResModes = supportedModes.filter {
                        it.physicalWidth == currentMode.physicalWidth && it.physicalHeight == currentMode.physicalHeight
                    }.ifEmpty { supportedModes.toList() }
                    val mode60Hz = sameResModes.minByOrNull { kotlin.math.abs(it.refreshRate - 60f) }
                    if (mode60Hz != null && lp.preferredDisplayModeId != mode60Hz.modeId) {
                        lp.preferredDisplayModeId = mode60Hz.modeId
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            lp.preferredRefreshRate = 60f
                        }
                        window.attributes = lp
                    }
                } else {
                    val alreadyDefault = lp.preferredDisplayModeId == 0 &&
                        (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || lp.preferredRefreshRate == 0f)
                    if (!alreadyDefault) {
                        lp.preferredDisplayModeId = 0
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            lp.preferredRefreshRate = 0f
                        }
                        window.attributes = lp
                    }
                }
            }
        } catch (e: Exception) {
            com.example.data.AppLogger.error(
                "SYSTEM",
                "Refresh rate lock err (lock60Hz=$lock60Hz): ${com.example.data.AppLogger.shortThrowable(e)}"
            )
        }
    }

    private fun getCurrentDisplayRotation(): Int {
        val currentDisplay = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        }
        return currentDisplay?.rotation ?: android.view.Surface.ROTATION_0
    }

    fun lockLandscapeOrientation() {
        if (requestedOrientation == android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE ||
            requestedOrientation == android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        ) {
            return
        }
        requestedOrientation = if (getCurrentDisplayRotation() == android.view.Surface.ROTATION_270) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        } else {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
    }

    fun flipLockedLandscapeSide() {
        val currentlyReverse = requestedOrientation == android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE ||
            (requestedOrientation != android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE &&
                getCurrentDisplayRotation() == android.view.Surface.ROTATION_270)
        requestedOrientation = if (currentlyReverse) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        } else {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        }
    }

    fun toggleOrientation() {
        requestedOrientation = if (resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        } else {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    fun resetOrientation() {
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    private fun handleVpnConnect() {
        VpnManager.connect(this)
    }
}

@Composable
fun MainContent(
    activity: MainActivity,
    streamController: StreamController,
    onConnectVpnRequested: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current

    var currentScreen by rememberSaveable(stateSaver = AppScreen.Saver) {
        mutableStateOf<AppScreen>(AppScreen.Dashboard)
    }

    // Runtime POST_NOTIFICATIONS permission request for Android 13+ (TIRAMISU / API 33+)
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        android.util.Log.d("MainActivity", "POST_NOTIFICATIONS permission granted: $isGranted")
    }

    val config by SettingsRepository.config.collectAsState()
    val updateState by com.example.data.UpdateChecker.state.collectAsState()
    val showUpdateDialog by com.example.data.UpdateChecker.showUpdateDialog.collectAsState()

    if (!config.userAcceptedTerms) {
        com.example.ui.components.UserTermsAgreementDialog(
            isDismissible = false,
            onAccept = {
                SettingsRepository.updateUserAcceptedTerms(true)
            },
            onDecline = {
                VpnManager.disconnect(context)
                activity.finishAndRemoveTask()
                activity.finishAffinity()
            }
        )
    }

    LaunchedEffect(config.userAcceptedTerms, config.autoCheckUpdatesOnLaunch) {
        if (config.userAcceptedTerms && config.autoCheckUpdatesOnLaunch) {
            kotlinx.coroutines.delay(1_000L)
            com.example.data.UpdateChecker.checkOnAppLaunchIfNeeded(context)
        }
    }
    LaunchedEffect(config.userAcceptedTerms, currentScreen) {
        if (config.userAcceptedTerms && currentScreen is AppScreen.Dashboard) {
            kotlinx.coroutines.delay(1_500L)
            if (!activity.isBrowserOrStreamActive()) {
                com.example.data.TvTransitionVideoCache.syncIfNeededAsync(context) {
                    activity.isBrowserOrStreamActive()
                }
            }
        }
    }
    val availableUpdate = updateState as? com.example.data.UpdateCheckState.UpdateAvailable
    if (config.userAcceptedTerms && showUpdateDialog && availableUpdate != null) {
        com.example.ui.components.UpdateAvailableDialog(
            updateInfo = availableUpdate,
            isEn = config.isEnglishUI(),
            onDismiss = { com.example.data.UpdateChecker.dismissUpdateDialog() }
        )
    }

    LaunchedEffect(config.userAcceptedTerms) {
        if (config.userAcceptedTerms && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val isTvUiMode = remember(config.appUiMode, context) { config.isEffectiveTvMode(context) }
    val isRealTvHardware = remember(context) { com.example.data.isSystemTvDevice(context) }
    var showTvTransitionVideo by remember { mutableStateOf(false) }
    val swallowRemotePadBtn = remember { intArrayOf(-1) }

    androidx.compose.runtime.DisposableEffect(showTvTransitionVideo) {
        activity.isTvTransitionOverlayActive = showTvTransitionVideo
        activity.onSkipTvTransition = if (showTvTransitionVideo) {
            {
                activity.runOnUiThread {
                    showTvTransitionVideo = false
                }
            }
        } else {
            null
        }
        onDispose {
            activity.isTvTransitionOverlayActive = false
            activity.onSkipTvTransition = null
        }
    }

    // Fullscreen Immersive Mode & TV Landscape controller for Cloud Gaming vs Dashboard
    LaunchedEffect(currentScreen, isTvUiMode) {
        val isBrowser = currentScreen is AppScreen.Browser
        activity.applyImmersiveFullscreen(isBrowser)
        if (isTvUiMode) {
            com.example.ui.components.GamepadUiNavigation.onGamepadInteraction()
            if (!isBrowser && !isRealTvHardware) {
                activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        } else if (!isBrowser) {
            activity.resetOrientation()
        }
    }

    // Gắn điều khiển giao diện cho Ravno Pad (UDP) trên cả màn hình Điện thoại và TV khi ở Trang chủ
    androidx.compose.runtime.DisposableEffect(currentScreen, context) {
        if (currentScreen is AppScreen.Dashboard) {
            com.example.cloudplay.RemotePadTvServer.startServerIfNeeded(context)
            com.example.cloudplay.RemotePadTvServer.onRemotePadButton = { buttonIndex, pressed, _ ->
                if (activity.isTvTransitionOverlayActive) {
                    val nowMs = android.os.SystemClock.elapsedRealtime()
                    if (pressed && (nowMs - activity.tvTransitionStartedAtMs) >= 150L) {
                        swallowRemotePadBtn[0] = buttonIndex
                        activity.isTvTransitionOverlayActive = false
                        activity.onSkipTvTransition?.invoke()
                    }
                } else if (!pressed && swallowRemotePadBtn[0] == buttonIndex) {
                    swallowRemotePadBtn[0] = -1
                } else {
                    com.example.ui.components.GamepadUiNavigation.dispatchRemotePadButton(buttonIndex, pressed)
                }
            }
            com.example.cloudplay.RemotePadTvServer.onRemotePadStick = { xAxisIndex, xVal, yAxisIndex, yVal ->
                if (!activity.isTvTransitionOverlayActive && xAxisIndex == 0 && yAxisIndex == 1) {
                    com.example.ui.components.GamepadUiNavigation.dispatchRemotePadStick(xVal, yVal)
                }
            }
            com.example.cloudplay.RemotePadTvServer.onRemotePadReleaseAll = {
                swallowRemotePadBtn[0] = -1
                com.example.ui.components.GamepadUiNavigation.releaseAllRemotePadInputs()
            }
        }
        onDispose {
            swallowRemotePadBtn[0] = -1
            com.example.ui.components.GamepadUiNavigation.releaseAllRemotePadInputs()
        }
    }

    val lastLaunchTriggerAtMs = remember { longArrayOf(0L) }
    val launchXboxUrl: (String) -> Unit = { url ->
        val nowMs = android.os.SystemClock.elapsedRealtime()
        if (currentScreen !is AppScreen.Browser && (nowMs - lastLaunchTriggerAtMs[0]) >= 600L) {
            lastLaunchTriggerAtMs[0] = nowMs
            val latestConfig = SettingsRepository.config.value
            if (latestConfig.smartVpnEnabled) {
                VpnManager.autoTurnOnForLaunch(context)
            } else {
                if (VpnManager.state.value.mode == com.example.vpn.NetworkMode.DISCONNECTED) {
                    VpnManager.connect(context)
                }
            }
            val currentLocale = latestConfig.getEffectiveLocale()
            val finalUrl = SettingsRepository.formatXboxUrlWithLocale(url, currentLocale)
            val uaMode = if (latestConfig.forceDesktopUserAgent) "desktop" else "mobile"
            com.example.data.AppLogger.info(
                "WEB-UI",
                "Open Xbox: ${com.example.data.AppLogger.safeUrlHostPath(finalUrl)} (mode=${latestConfig.xboxWebUiMode.name} ua=$uaMode mkt=$currentLocale)"
            )
            currentScreen = AppScreen.Browser(finalUrl)
        }
    }

    androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxSize()) {
        when (val screen = currentScreen) {
            is AppScreen.Dashboard -> {
                if (isTvUiMode) {
                    com.example.ui.tv.TvDashboardScreen(
                        onLaunchUrl = launchXboxUrl,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    DashboardScreen(
                        onLaunchUrl = launchXboxUrl,
                        onConfirmedSwitchToTv = {
                            if (com.example.ui.components.shouldPlayTvTransitionVideo(context)) {
                                activity.tvTransitionStartedAtMs = android.os.SystemClock.elapsedRealtime()
                                activity.isTvTransitionOverlayActive = true
                                showTvTransitionVideo = true
                            }
                            SettingsRepository.updateAppUiMode(com.example.data.AppUiMode.TV)
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            is AppScreen.Browser -> {
                CloudBrowserScreen(
                    initialUrl = screen.url,
                    streamController = streamController,
                    onNavigateBackToDashboard = {
                        com.example.data.AppLogger.info("UI", "Exit browser -> Home")
                        currentScreen = AppScreen.Dashboard
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (currentScreen !is AppScreen.Browser) {
            com.example.ui.components.GlobalShortNoticeHost(
                isTvUiMode = isTvUiMode,
                lowEndDeviceMode = config.lowEndDeviceMode
            )
        }

        if (showTvTransitionVideo) {
            com.example.ui.components.TvTransitionVideoOverlay(
                activity = activity,
                isRealTvHardware = isRealTvHardware,
                transitionSoundEnabled = config.transitionSoundEnabled,
                onFinished = {
                    activity.isTvTransitionOverlayActive = false
                    showTvTransitionVideo = false
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    val vpnSecurityState by VpnManager.state.collectAsState()
    val activeSecurityAlert = vpnSecurityState.securityBlockAlert
    if (activeSecurityAlert != null) {
        com.example.ui.components.VpnSecurityKillSwitchDialog(
            alert = activeSecurityAlert,
            onDismiss = { VpnManager.dismissSecurityBlockAlert() }
        )
    }
}

