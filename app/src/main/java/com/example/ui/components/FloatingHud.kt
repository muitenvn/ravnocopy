package com.example.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppConfig
import com.example.data.AppLogger
import com.example.data.SettingsRepository
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.RavnoColors
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.rememberXboxMotionEnabled
import com.example.ui.theme.xboxPressScale
import com.example.vpn.VpnConnectionState
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

enum class HudMode {
    MINIMIZED,
    COMPACT,
    EXPANDED
}

enum class HudDockedEdge {
    NONE,
    LEFT,
    RIGHT
}

private enum class HudExpandedTab {
    NETWORK,
    IMAGE,
    GAMEPAD,
    TOOLS
}

@Composable
fun FloatingHud(
    vpnState: VpnConnectionState,
    isGameActive: Boolean,
    activeGameKey: String? = null,
    virtualControllerEnabled: Boolean,
    physicalControllerConnected: Boolean,
    @Suppress("UNUSED_PARAMETER") controllerName: String,
    onToggleNetwork: () -> Unit,
    onToggleVirtualController: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenSettings: () -> Unit = {},
    onNavigateHome: () -> Unit,
    onReloadPage: () -> Unit,
    onToggleClarityBoost: (Boolean) -> Unit,
    clarityBoostActive: Boolean,
    translationActive: Boolean = true,
    translatedCount: Int = 0,
    onToggleTranslation: (Boolean) -> Unit = {},
    hideStreamStats: Boolean = true,
    onToggleHideStreamStats: (Boolean) -> Unit = {},
    networkStatus: com.example.cloudplay.NetworkOptimizerStatus = com.example.cloudplay.NetworkOptimizerStatus(),
    telemetry: com.example.cloudplay.StreamTelemetry = com.example.cloudplay.StreamTelemetry(),
    adaptiveQualityState: com.example.cloudplay.AdaptiveQualityState = com.example.cloudplay.AdaptiveQualityState(),
    onSelectLadderStep: (Int) -> Unit = {},
    onToggleAutoAdapting: (Boolean) -> Unit = {},
    onSelectCellularMode: (com.example.data.CellularOptimizationMode) -> Unit = {},
    onToggleWifiSpeedFirst: (Boolean) -> Unit = {},
    gameProfile: com.example.data.GameOptimizationProfile? = null,
    onOpenTranslator: () -> Unit = {},
    onToggleOrientation: () -> Unit = {},
    videoTopRatio: Float = 0f,
    lowEndDeviceMode: Boolean = false,
    onSelectFortniteControlMode: (Boolean) -> Unit = {},
    recorderState: com.example.cloudplay.ScreenRecorderState = com.example.cloudplay.ScreenRecorderState(),
    onToggleRecording: () -> Unit = {},
    xboxWebUiMode: com.example.data.XboxWebUiMode = com.example.data.XboxWebUiMode.CLASSIC,
    onSelectXboxWebUiMode: (com.example.data.XboxWebUiMode) -> Unit = {},
    onHudOpenStateChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var hudMode by rememberSaveable { mutableStateOf(HudMode.MINIMIZED) }
    var activeTab by rememberSaveable { mutableStateOf(HudExpandedTab.NETWORK) }
    var dockedEdge by rememberSaveable { mutableStateOf(HudDockedEdge.NONE) }
    var offsetX by rememberSaveable { mutableFloatStateOf(24f) }
    var offsetY by rememberSaveable { mutableFloatStateOf(24f) }
    var hudWidthPx by remember { mutableIntStateOf(160) }
    var hudHeightPx by remember { mutableIntStateOf(80) }
    var isDragging by remember { mutableStateOf(false) }
    var lastOrientationPortrait by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var showExitConfirmDialog by remember { mutableStateOf(false) }
    var lastInteractionTime by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var isInteracting by remember { mutableStateOf(true) }
    var prevLoggedOpen by remember { mutableStateOf(false) }

    val expandedFirstTabFocusRequester = remember { FocusRequester() }

    val isPanelOpen = hudMode != HudMode.MINIMIZED

    LaunchedEffect(isPanelOpen, showExitConfirmDialog) {
        onHudOpenStateChanged(isPanelOpen || showExitConfirmDialog)
        if (prevLoggedOpen != isPanelOpen) {
            AppLogger.info("UI", "InGamePanel: ${if (isPanelOpen) "OPEN" else "CLOSED"}")
            prevLoggedOpen = isPanelOpen
        }
    }

    val comboTick = GamepadUiNavigation.hudToggleComboTick
    var lastHandledComboTick by remember { mutableIntStateOf(comboTick) }
    LaunchedEffect(comboTick) {
        if (comboTick != lastHandledComboTick) {
            lastHandledComboTick = comboTick
            lastInteractionTime = System.currentTimeMillis()
            isInteracting = true
            if (showExitConfirmDialog) {
                showExitConfirmDialog = false
            } else if (!isPanelOpen) {
                hudMode = HudMode.EXPANDED
            } else {
                hudMode = HudMode.MINIMIZED
            }
        }
    }

    // Back / B button closes the unified right-side panel cleanly
    BackHandler(enabled = isPanelOpen && !showExitConfirmDialog) {
        lastInteractionTime = System.currentTimeMillis()
        isInteracting = true
        hudMode = HudMode.MINIMIZED
    }

    // Theo dõi nhiệt độ máy (API 29+) & pin
    val isThermalSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    var thermalStatus by remember { mutableIntStateOf(0) }
    var batteryPercent by remember { mutableIntStateOf(-1) }
    var isBatteryCharging by remember { mutableStateOf(false) }

    DisposableEffect(context) {
        val powerManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        } else {
            null
        }

        val thermalListener = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            PowerManager.OnThermalStatusChangedListener { newStatus ->
                thermalStatus = newStatus
            }
        } else {
            null
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null && thermalListener != null) {
            try {
                thermalStatus = powerManager.currentThermalStatus
                powerManager.addThermalStatusListener(context.mainExecutor, thermalListener)
            } catch (e: Exception) {
                AppLogger.error("SYSTEM", "Thermal listener err: ${AppLogger.shortThrowable(e)}")
            }
        }

        fun updateBatteryFromIntent(intent: Intent?) {
            if (intent == null) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0) {
                batteryPercent = ((level * 100f) / scale.toFloat()).roundToInt().coerceIn(0, 100)
            }
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            isBatteryCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
        }

        val batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                updateBatteryFromIntent(intent)
            }
        }

        try {
            val stickyIntent = context.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            updateBatteryFromIntent(stickyIntent)
        } catch (e: Exception) {
            AppLogger.error("SYSTEM", "Battery receiver err: ${AppLogger.shortThrowable(e)}")
        }

        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null && thermalListener != null) {
                try {
                    powerManager.removeThermalStatusListener(thermalListener)
                } catch (_: Exception) {}
            }
            try {
                context.unregisterReceiver(batteryReceiver)
            } catch (_: Exception) {}
        }
    }

    val config by SettingsRepository.config.collectAsState()
    val motionEnabled = rememberXboxMotionEnabled(
        lowEndDeviceMode = lowEndDeviceMode || config.lowEndDeviceMode,
        gpuLoadReductionEnabled = config.gpuLoadReductionEnabled
    )

    // Cảnh báo nhỏ tự ẩn sau vài giây (nhiệt độ / pin yếu / đổi mạng)
    var hasShownSevereThermalAlert by rememberSaveable(isGameActive) { mutableStateOf(false) }
    var hasShownLowBatteryAlert by rememberSaveable(isGameActive) { mutableStateOf(false) }
    var lastStreamNetworkIsWifi by rememberSaveable(isGameActive) { mutableStateOf<Boolean?>(null) }
    var autoHudBannerText by remember { mutableStateOf<String?>(null) }
    var autoHudBannerTag by remember { mutableStateOf("hud_transient_alert_banner") }

    LaunchedEffect(isGameActive, isThermalSupported, thermalStatus, batteryPercent, isBatteryCharging, config.appLanguage) {
        if (!isGameActive) {
            hasShownSevereThermalAlert = false
            hasShownLowBatteryAlert = false
            return@LaunchedEffect
        }
        val severeHot = isThermalSupported &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        if (severeHot && !hasShownSevereThermalAlert) {
            hasShownSevereThermalAlert = true
            autoHudBannerTag = "hud_thermal_battery_alert_banner"
            autoHudBannerText = context.getString(R.string.hud_alert_thermal_hot)
        } else if (batteryPercent in 1..15 && !isBatteryCharging && !hasShownLowBatteryAlert) {
            hasShownLowBatteryAlert = true
            autoHudBannerTag = "hud_thermal_battery_alert_banner"
            autoHudBannerText = context.getString(R.string.hud_alert_low_battery, batteryPercent)
        }
    }

    LaunchedEffect(isGameActive, networkStatus.isWifi, networkStatus.isCellular, config.appLanguage) {
        val currentIsWifi: Boolean? = when {
            networkStatus.isWifi -> true
            networkStatus.isCellular -> false
            else -> null
        }
        if (!isGameActive) {
            lastStreamNetworkIsWifi = currentIsWifi
            return@LaunchedEffect
        }
        if (currentIsWifi != null) {
            val previous = lastStreamNetworkIsWifi
            if (previous != null && previous != currentIsWifi) {
                autoHudBannerTag = "hud_network_switch_alert_banner"
                autoHudBannerText = context.getString(R.string.hud_alert_network_switched)
            }
            lastStreamNetworkIsWifi = currentIsWifi
        }
    }

    LaunchedEffect(autoHudBannerText) {
        if (autoHudBannerText != null) {
            delay(4500)
            autoHudBannerText = null
        }
    }

    fun markUserInteraction() {
        lastInteractionTime = System.currentTimeMillis()
        isInteracting = true
    }

    // Tự mờ theo config.hudIdleOpacity sau 3s không chạm khi đang thu gọn
    LaunchedEffect(lastInteractionTime, isPanelOpen) {
        if (!isPanelOpen) {
            delay(3000)
            isInteracting = false
        } else {
            isInteracting = true
        }
    }

    val idleAlpha = config.hudIdleOpacity.coerceIn(0.15f, 0.90f)
    val targetAlpha = if (isInteracting || isDragging || isPanelOpen) 1.0f else idleAlpha
    val hudAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(if (lowEndDeviceMode) 0 else 280),
        label = "hud_alpha"
    )

    val safeInsets = WindowInsets.safeDrawing
    val layoutDirection = LocalLayoutDirection.current

    BoxWithConstraints(
        modifier = modifier.fillMaxSize()
    ) {
        val density = LocalDensity.current
        val screenMaxWidth = maxWidth
        val screenMaxHeight = maxHeight
        val maxWidthPx = with(density) { screenMaxWidth.toPx() }
        val maxHeightPx = with(density) { screenMaxHeight.toPx() }
        val isPortrait = maxHeightPx > maxWidthPx

        val edgeMarginPx = with(density) { 8.dp.toPx() }
        val safeLeftPx = (safeInsets.getLeft(density, layoutDirection).toFloat() + edgeMarginPx).coerceAtLeast(edgeMarginPx)
        val safeTopPx = (safeInsets.getTop(density).toFloat() + edgeMarginPx).coerceAtLeast(edgeMarginPx)
        val safeBottomPx = (safeInsets.getBottom(density).toFloat() + edgeMarginPx).coerceAtLeast(edgeMarginPx)

        val rightScreenEdgeX = (maxWidthPx - hudWidthPx.toFloat()).coerceAtLeast(0f)
        val maxBoundY = (maxHeightPx - safeBottomPx - hudHeightPx.toFloat()).coerceAtLeast(safeTopPx)
        val edgeDockThresholdPx = with(density) { 10.dp.toPx() }
        val restorePaddingPx = with(density) { 12.dp.toPx() }

        val actualVideoTopPx = if (isPortrait) {
            if (videoTopRatio > 0.04f) {
                maxHeightPx * videoTopRatio
            } else {
                ((maxHeightPx - (maxWidthPx * 9f / 16f)) / 2f).coerceAtLeast(safeTopPx)
            }
        } else {
            0f
        }
        val portraitDefaultY = if (isPortrait) {
            (actualVideoTopPx - hudHeightPx.toFloat() - with(density) { 6.dp.toPx() }).coerceIn(safeTopPx, maxBoundY)
        } else {
            safeTopPx
        }

        LaunchedEffect(maxWidthPx, maxHeightPx, hudWidthPx, hudHeightPx, isPortrait) {
            if (maxWidthPx > 0f && maxHeightPx > 0f) {
                val orientationChanged = lastOrientationPortrait != isPortrait
                if (orientationChanged) {
                    val isFirstInit = lastOrientationPortrait == null
                    lastOrientationPortrait = isPortrait
                    if (isFirstInit) {
                        offsetX = (rightScreenEdgeX - edgeMarginPx).coerceAtLeast(safeLeftPx)
                        offsetY = if (isPortrait) portraitDefaultY else safeTopPx
                    } else {
                        offsetX = offsetX.coerceIn(0f, rightScreenEdgeX)
                        offsetY = offsetY.coerceIn(safeTopPx, maxBoundY)
                    }
                } else {
                    offsetX = offsetX.coerceIn(0f, rightScreenEdgeX)
                    offsetY = offsetY.coerceIn(safeTopPx, maxBoundY)
                }
            }
        }

        val animatedOffsetX by animateFloatAsState(
            targetValue = offsetX.coerceIn(0f, rightScreenEdgeX),
            animationSpec = if (isDragging || lowEndDeviceMode) tween(0) else tween(180),
            label = "hud_offset_x"
        )
        val animatedOffsetY by animateFloatAsState(
            targetValue = offsetY.coerceIn(safeTopPx, maxBoundY),
            animationSpec = if (isDragging || lowEndDeviceMode) tween(0) else tween(180),
            label = "hud_offset_y"
        )
        val isAnchoredRight = (offsetX + hudWidthPx / 2f) > (maxWidthPx * 0.5f)
        val isNearEdgeForDock = isDragging && !isPanelOpen &&
            (offsetX <= edgeDockThresholdPx || offsetX >= (rightScreenEdgeX - edgeDockThresholdPx))

        if (!isPanelOpen) {
            // ── MỘT NÚT NỔI DUY NHẤT (thu gọn hoặc dính mép) ───────────────────────
            if (dockedEdge != HudDockedEdge.NONE) {
                val isRight = dockedEdge == HudDockedEdge.RIGHT
                val handleWidth = 22.dp
                val handleHeight = 52.dp
                val handleX = if (isRight) {
                    (maxWidthPx - with(density) { handleWidth.toPx() }).roundToInt().coerceAtLeast(0)
                } else {
                    0
                }
                val handleShape = if (isRight) {
                    RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp)
                } else {
                    RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp)
                }
                Surface(
                    modifier = Modifier
                        .offset { IntOffset(handleX, animatedOffsetY.roundToInt()) }
                        .size(width = handleWidth, height = handleHeight)
                        .graphicsLayer { alpha = hudAlpha }
                        .clip(handleShape)
                        .clickable {
                            markUserInteraction()
                            offsetX = if (isRight) {
                                (rightScreenEdgeX - restorePaddingPx).coerceAtLeast(safeLeftPx)
                            } else {
                                safeLeftPx
                            }
                            dockedEdge = HudDockedEdge.NONE
                            hudMode = HudMode.EXPANDED
                        }
                        .testTag("hud_edge_dock_handle"),
                    shape = handleShape,
                    color = HudPanelBg,
                    border = BorderStroke(1.dp, HudLine),
                    shadowElevation = 0.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isRight) {
                                Icons.AutoMirrored.Filled.KeyboardArrowLeft
                            } else {
                                Icons.AutoMirrored.Filled.KeyboardArrowRight
                            },
                            contentDescription = config.tr("Mở bảng điều khiển", "Open control panel"),
                            tint = HudAccent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            } else {
                val pillShape = RoundedCornerShape(20.dp)
                Column(
                    modifier = Modifier
                        .offset { IntOffset(animatedOffsetX.roundToInt(), animatedOffsetY.roundToInt()) }
                        .onGloballyPositioned { coords ->
                            if (coords.size.width > 0 && coords.size.height > 0) {
                                hudWidthPx = coords.size.width
                                hudHeightPx = coords.size.height
                            }
                        }
                        .graphicsLayer { alpha = if (isNearEdgeForDock) 0.65f else hudAlpha }
                        .pointerInput(maxWidthPx, maxHeightPx, rightScreenEdgeX, safeLeftPx, safeTopPx, maxBoundY, edgeDockThresholdPx) {
                            detectDragGestures(
                                onDragStart = {
                                    isDragging = true
                                    markUserInteraction()
                                },
                                onDragEnd = {
                                    isDragging = false
                                    markUserInteraction()
                                    when {
                                        offsetX <= edgeDockThresholdPx -> {
                                            offsetX = 0f
                                            dockedEdge = HudDockedEdge.LEFT
                                        }
                                        offsetX >= (rightScreenEdgeX - edgeDockThresholdPx) -> {
                                            offsetX = rightScreenEdgeX
                                            dockedEdge = HudDockedEdge.RIGHT
                                        }
                                        else -> {
                                            dockedEdge = HudDockedEdge.NONE
                                            offsetX = offsetX.coerceIn(0f, rightScreenEdgeX)
                                        }
                                    }
                                    offsetY = offsetY.coerceIn(safeTopPx, maxBoundY)
                                },
                                onDragCancel = {
                                    isDragging = false
                                    markUserInteraction()
                                    offsetX = offsetX.coerceIn(0f, rightScreenEdgeX)
                                    offsetY = offsetY.coerceIn(safeTopPx, maxBoundY)
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    markUserInteraction()
                                    offsetX = (offsetX + dragAmount.x).coerceIn(0f, rightScreenEdgeX)
                                    offsetY = (offsetY + dragAmount.y).coerceIn(safeTopPx, maxBoundY)
                                }
                            )
                        },
                    horizontalAlignment = if (isAnchoredRight) Alignment.End else Alignment.Start
                ) {
                    Surface(
                        modifier = Modifier
                            .clip(pillShape)
                            .border(
                                1.dp,
                                if (isNearEdgeForDock) HudAccent else HudLine,
                                pillShape
                            )
                            .testTag("floating_hud_container"),
                        shape = pillShape,
                        color = HudPanelBg,
                        shadowElevation = 0.dp
                    ) {
                        HudMinimizedPill(
                            config = config,
                            telemetry = telemetry,
                            recorderState = recorderState,
                            isAnchoredRight = isAnchoredRight,
                            motionEnabled = motionEnabled,
                            onOpenPanel = {
                                markUserInteraction()
                                hudMode = HudMode.EXPANDED
                            }
                        )
                    }

                    // Banner cảnh báo nhỏ tự ẩn (nhiệt độ / pin yếu / chuyển mạng)
                    val currentBanner = autoHudBannerText
                    if (currentBanner != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        HudNoteCard(
                            text = currentBanner,
                            isWarning = true,
                            onClick = { autoHudBannerText = null },
                            modifier = Modifier
                                .widthIn(max = 270.dp)
                                .testTag(autoHudBannerTag)
                        )
                    }
                }
            }
        } else {
            // ── MỘT BẢNG ĐIỀU KHIỂN THỐNG NHẤT BÊN PHẢI (4 TAB: Mạng, Hình ảnh, Tay cầm, Công cụ) ──
            val panelWidth = (screenMaxWidth * 0.48f)
                .coerceIn(304.dp, 404.dp)
                .coerceAtMost((screenMaxWidth - 16.dp).coerceAtLeast(260.dp))
            val bodyScrollState = rememberScrollState()
            val isThermalWarmOrHot = isThermalSupported && thermalStatus >= 1
            val panelShape = RoundedCornerShape(18.dp)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(HudScrimColor)
                    .pointerInput(Unit) {
                        detectTapGestures {
                            markUserInteraction()
                            hudMode = HudMode.MINIMIZED
                        }
                    }
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                GamepadSurfaceController(
                    enabled = !showExitConfirmDialog,
                    defaultFocusRequester = expandedFirstTabFocusRequester,
                    autoRequestDefaultFocus = true,
                    onPreviousTab = {
                        markUserInteraction()
                        val allTabs = HudExpandedTab.entries
                        val curIdx = allTabs.indexOf(activeTab).coerceAtLeast(0)
                        activeTab = allTabs[(curIdx - 1 + allTabs.size) % allTabs.size]
                    },
                    onNextTab = {
                        markUserInteraction()
                        val allTabs = HudExpandedTab.entries
                        val curIdx = allTabs.indexOf(activeTab).coerceAtLeast(0)
                        activeTab = allTabs[(curIdx + 1) % allTabs.size]
                    },
                    onBackPress = {
                        markUserInteraction()
                        hudMode = HudMode.MINIMIZED
                    }
                ) {
                    Surface(
                        modifier = Modifier
                            .width(panelWidth)
                            .fillMaxHeight()
                            .clip(panelShape)
                            .border(1.dp, RavnoColors.Line, panelShape)
                            .pointerInput(Unit) { detectTapGestures {} }
                            .testTag("floating_hud_container"),
                        shape = panelShape,
                        color = RavnoColors.Surface,
                        shadowElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Header cố định trên cùng: Ping trực tiếp + thời gian quay (nếu có) + nút Đóng
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                HudPingDotIndicator(
                                    pingMs = if (telemetry.rttMs > 0) telemetry.rttMs else null,
                                    hasSample = telemetry.hasStatsSample,
                                    fontSize = 15.sp,
                                    showMsSuffix = true
                                )
                                if (recorderState.isRecording) {
                                    val mins = recorderState.elapsedSeconds / 60
                                    val secs = recorderState.elapsedSeconds % 60
                                    Text(
                                        text = "● %02d:%02d".format(mins, secs),
                                        color = HudDanger,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        maxLines = 1
                                    )
                                }
                                Spacer(modifier = Modifier.weight(1f))
                                HudPanelIconButton(
                                    icon = Icons.Default.Close,
                                    contentDescription = config.tr("Đóng bảng điều khiển", "Close control panel"),
                                    onClick = {
                                        markUserInteraction()
                                        hudMode = HudMode.MINIMIZED
                                    },
                                    size = 38.dp,
                                    modifier = Modifier.testTag("hud_minimize_48dp_button")
                                )
                            }

                            // 4 Tabs thống nhất dùng RavnoSelectableSegment: Mạng | Hình ảnh | Tay cầm | Công cụ
                            val tabs = listOf(
                                HudExpandedTab.NETWORK to config.tr("Mạng", "Net"),
                                HudExpandedTab.IMAGE to config.tr("Hình ảnh", "Image"),
                                HudExpandedTab.GAMEPAD to config.tr("Tay cầm", "Gamepad"),
                                HudExpandedTab.TOOLS to config.tr("Công cụ", "Tools")
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                tabs.forEach { (tab, title) ->
                                    val selected = activeTab == tab
                                    RavnoSelectableSegment(
                                        label = title,
                                        selected = selected,
                                        onClick = {
                                            markUserInteraction()
                                            activeTab = tab
                                        },
                                        cornerRadius = 10.dp,
                                        minHeight = 36.dp,
                                        fontSize = 12.sp,
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                                        testTagName = "hud_tab_${tab.name.lowercase()}",
                                        focusRequester = if (selected) expandedFirstTabFocusRequester else null,
                                        onStepHorizontal = { dir ->
                                            markUserInteraction()
                                            val curIdx = tabs.indexOfFirst { it.first == activeTab }.coerceAtLeast(0)
                                            val nextIdx = (curIdx + dir).coerceIn(0, tabs.lastIndex)
                                            if (nextIdx != curIdx) {
                                                activeTab = tabs[nextIdx].first
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(RavnoColors.Line)
                            )

                            // Nội dung cuộn dọc của tab đang chọn
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(bodyScrollState)
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                when (activeTab) {
                                    HudExpandedTab.NETWORK -> HudNetworkTabContent(
                                        config = config,
                                        vpnState = vpnState,
                                        networkStatus = networkStatus,
                                        telemetry = telemetry,
                                        adaptiveQualityState = adaptiveQualityState,
                                        isThermalWarmOrHot = isThermalWarmOrHot,
                                        onInteraction = ::markUserInteraction,
                                        onToggleWifiSpeedFirst = onToggleWifiSpeedFirst,
                                        onToggleNetwork = onToggleNetwork
                                    )

                                    HudExpandedTab.IMAGE -> HudImageTabContent(
                                        config = config,
                                        clarityBoostActive = clarityBoostActive,
                                        hideStreamStats = hideStreamStats,
                                        networkStatus = networkStatus,
                                        adaptiveQualityState = adaptiveQualityState,
                                        isThermalWarmOrHot = isThermalWarmOrHot,
                                        onInteraction = ::markUserInteraction,
                                        onSelectCellularMode = onSelectCellularMode,
                                        onToggleClarityBoost = onToggleClarityBoost,
                                        onToggleHideStreamStats = onToggleHideStreamStats,
                                        onSelectLadderStep = onSelectLadderStep,
                                        onToggleAutoAdapting = onToggleAutoAdapting
                                    )

                                    HudExpandedTab.GAMEPAD -> HudGamepadTabContent(
                                        config = config,
                                        activeGameKey = activeGameKey,
                                        virtualControllerEnabled = virtualControllerEnabled,
                                        gameProfile = gameProfile,
                                        onInteraction = ::markUserInteraction,
                                        onToggleVirtualController = onToggleVirtualController,
                                        onSelectFortniteControlMode = onSelectFortniteControlMode
                                    )

                                    HudExpandedTab.TOOLS -> HudToolsTabContent(
                                        config = config,
                                        translationActive = translationActive,
                                        translatedCount = translatedCount,
                                        xboxWebUiMode = xboxWebUiMode,
                                        batteryPercent = batteryPercent,
                                        isBatteryCharging = isBatteryCharging,
                                        isThermalSupported = isThermalSupported,
                                        thermalStatus = thermalStatus,
                                        recorderState = recorderState,
                                        onInteraction = ::markUserInteraction,
                                        onToggleTranslation = onToggleTranslation,
                                        onOpenTranslator = onOpenTranslator,
                                        onSelectXboxWebUiMode = onSelectXboxWebUiMode,
                                        onToggleRecording = {
                                            val wasRecording = recorderState.isRecording
                                            if (!wasRecording) {
                                                hudMode = HudMode.MINIMIZED
                                            }
                                            onToggleRecording()
                                        },
                                        onToggleOrientation = onToggleOrientation
                                    )
                                }
                            }

                            // Thanh chân cố định: Tải lại | Trang chủ | Thoát (không lặp nút Cài đặt)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(RavnoColors.Line)
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                HudFooterActionButton(
                                    icon = Icons.Default.Refresh,
                                    label = config.tr("Tải lại", "Reload"),
                                    onClick = {
                                        markUserInteraction()
                                        onReloadPage()
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("hud_expanded_reload_button")
                                )
                                HudFooterActionButton(
                                    icon = Icons.Default.Home,
                                    label = config.tr("Trang chủ", "Home"),
                                    onClick = {
                                        markUserInteraction()
                                        showExitConfirmDialog = true
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("hud_expanded_go_home_card")
                                )
                                HudFooterActionButton(
                                    icon = Icons.AutoMirrored.Filled.ExitToApp,
                                    label = config.tr("Thoát", "Exit"),
                                    isDanger = true,
                                    onClick = {
                                        markUserInteraction()
                                        AppLogger.info("UI", "HUD exit dialog opened")
                                        showExitConfirmDialog = true
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("hud_expanded_home_button")
                                )
                            }

                            // Gợi ý phím tay cầm khi đang dùng tay cầm vật lý / TV
                            if (physicalControllerConnected) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(RavnoColors.Bg)
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "A ${stringResource(R.string.popup_hint_select)} · B ${stringResource(R.string.popup_hint_back)} · LB/RB ${config.tr("Đổi mục", "Tabs")}",
                                        color = RavnoColors.Muted,
                                        fontFamily = SpaceGroteskFontFamily,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Hộp thoại Xác nhận thoát theo khung popup dùng chung (hỗ trợ TV / màn ngang / dọc + gợi ý nút A/B)
    if (showExitConfirmDialog) {
        AdaptiveConfirmPopupDialog(
            title = stringResource(R.string.dialog_exit_title),
            message = stringResource(R.string.dialog_exit_message),
            confirmText = stringResource(R.string.btn_confirm_exit),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                AppLogger.info("UI", "HUD exit confirmed -> Home")
                showExitConfirmDialog = false
                onNavigateHome()
            },
            onDismiss = {
                AppLogger.info("UI", "HUD exit canceled")
                showExitConfirmDialog = false
            },
            dialogTestTag = "hud_exit_confirm_dialog",
            confirmVariant = PopupButtonVariant.DANGER,
            defaultFocusOnDismiss = true
        )
    }
}

@Composable
private fun HudMinimizedPill(
    config: AppConfig,
    telemetry: com.example.cloudplay.StreamTelemetry,
    recorderState: com.example.cloudplay.ScreenRecorderState,
    isAnchoredRight: Boolean,
    motionEnabled: Boolean,
    onOpenPanel: () -> Unit
) {
    val chevIcon = if (isAnchoredRight) {
        Icons.AutoMirrored.Filled.KeyboardArrowLeft
    } else {
        Icons.AutoMirrored.Filled.KeyboardArrowRight
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .height(40.dp)
            .xboxPressScale(enabled = motionEnabled, pressedScale = 0.94f)
            .clickable(onClick = onOpenPanel)
            .padding(
                start = if (isAnchoredRight) 10.dp else 8.dp,
                end = if (isAnchoredRight) 8.dp else 10.dp
            )
            .testTag("hud_minimized_pill")
    ) {
        if (!isAnchoredRight) {
            Icon(
                imageVector = chevIcon,
                contentDescription = config.tr("Mở bảng điều khiển", "Open control panel"),
                tint = HudInk,
                modifier = Modifier.size(18.dp)
            )
        }
        HudPingDotIndicator(
            pingMs = if (telemetry.rttMs > 0) telemetry.rttMs else null,
            hasSample = telemetry.hasStatsSample,
            fontSize = 13.sp,
            showMsSuffix = false
        )
        if (recorderState.isRecording) {
            val m = recorderState.elapsedSeconds / 60
            val s = recorderState.elapsedSeconds % 60
            Text(
                text = "● %02d:%02d".format(m, s),
                color = HudDanger,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = JetBrainsMonoFontFamily,
                maxLines = 1
            )
        }
        if (isAnchoredRight) {
            Icon(
                imageVector = chevIcon,
                contentDescription = config.tr("Mở bảng điều khiển", "Open control panel"),
                tint = HudInk,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun HudFooterActionButton(
    icon: ImageVector,
    label: String,
    isDanger: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (isDanger) HudDangerBg else HudSurface2
    val fg = if (isDanger) HudDanger else HudInk
    Column(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(bg)
            .gamepadClickable(cornerRadius = 13.dp, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = fg,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            color = fg,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
