package com.example.ui.components

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.data.DetectedGameGenre
import com.example.data.GamepadFingerCount
import com.example.data.GamepadHapticLevel
import com.example.data.GamepadLayoutMode
import com.example.data.GamepadLayoutPreset
import com.example.data.SettingsRepository
import com.example.data.SmartGamepadLayoutCatalog
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VirtualGamepadOverlay(
    webView: WebView?,
    opacity: Float? = null,
    gameKey: String? = null,
    gameDisplayName: String? = null,
    gameUrl: String? = null,
    onOverlayModalOpenChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val config by SettingsRepository.config.collectAsState()

    LaunchedEffect(Unit) {
        SmartGamepadLayoutCatalog.ensureLoadedFromCache(context)
        SmartGamepadLayoutCatalog.ensureSyncedAsync(context)
    }
    val smartCatalogVersion by SmartGamepadLayoutCatalog.catalogVersion.collectAsState()

    val normGameKey = remember(gameKey) { SettingsRepository.normalizeGameLayoutKey(gameKey) }

    var isEditPositionMode by remember { mutableStateOf(false) }
    var isPositionLocked by remember { mutableStateOf(false) }
    var activePopoverNodeId by remember { mutableStateOf<String?>(null) }
    var selectedButtonId by remember { mutableStateOf<String?>(null) }
    var showAddButtonModal by remember { mutableStateOf(false) }
    var showEditGrid by remember { mutableStateOf(true) }
    var leftStickIsTouching by remember { mutableStateOf(false) }
    var leftStickIsAutoSprinting by remember { mutableStateOf(false) }
    var leftStickUpProgress by remember { mutableFloatStateOf(0f) }

    var rootSizePx by remember { mutableStateOf(IntSize.Zero) }
    var rootPosInWindow by remember { mutableStateOf(Offset.Zero) }
    val nodeBoundsMap = remember { mutableStateMapOf<String, Rect>() }

    val isPortraitViewport = rootSizePx.height > rootSizePx.width && rootSizePx.width > 0

    // Nhận diện thể loại tự động + ghi đè thủ công theo từng game
    val autoDetectedGenre = remember(normGameKey, gameDisplayName, gameUrl) {
        SmartGamepadLayoutCatalog.detectGameGenre(normGameKey, gameDisplayName, gameUrl)
    }
    val manualGenreOverride = remember(normGameKey, config.gamepadPerGameGenresJson) {
        if (normGameKey.isNotEmpty()) {
            SettingsRepository.getPerGameGenreOverride(normGameKey, config)
                ?.let { SmartGamepadLayoutCatalog.parseGenreCode(it) }
        } else null
    }
    val effectiveLayoutMode = remember(
        normGameKey,
        config.gamepadLayoutMode,
        config.gamepadPerGameLayoutModesJson
    ) {
        SettingsRepository.getEffectiveGamepadLayoutMode(normGameKey, config)
    }
    val effectiveGenreSizeTier = remember(
        normGameKey,
        config.gamepadGenreSizeTier,
        config.gamepadPerGameSizeTiersJson
    ) {
        SettingsRepository.getEffectiveGamepadGenreSizeTier(normGameKey, config)
    }
    val baseGenreForFingers = remember(
        effectiveLayoutMode,
        config.gamepadLayoutPreset,
        manualGenreOverride,
        autoDetectedGenre
    ) {
        if (effectiveLayoutMode == GamepadLayoutMode.AUTO_BY_GAME) {
            manualGenreOverride ?: autoDetectedGenre
        } else {
            SmartGamepadLayoutCatalog.buildProfileForPreset(config.gamepadLayoutPreset).genre
        }
    }

    // Số ngón tay chơi: ưu tiên riêng từng game -> nhớ theo thể loại -> mặc định của thể loại
    val perGameFingerOverride = remember(normGameKey, config.gamepadPerGameFingerCountsJson) {
        if (normGameKey.isNotEmpty()) {
            SettingsRepository.getPerGameFingerCount(normGameKey, config)
        } else null
    }
    val genreSavedFinger = remember(baseGenreForFingers, config.gamepadGenreFingerCountsJson) {
        SettingsRepository.getFingerCountForGenre(baseGenreForFingers.name, config)
    }
    val effectiveFingerCount = perGameFingerOverride
        ?: genreSavedFinger
        ?: SmartGamepadLayoutCatalog.defaultFingerCountFor(baseGenreForFingers)

    val activeAutoProfile = remember(
        effectiveLayoutMode,
        normGameKey,
        gameKey,
        gameDisplayName,
        gameUrl,
        manualGenreOverride,
        effectiveFingerCount,
        smartCatalogVersion
    ) {
        if (effectiveLayoutMode == GamepadLayoutMode.AUTO_BY_GAME &&
            (manualGenreOverride != null || normGameKey.isNotEmpty() || !gameDisplayName.isNullOrBlank() || !gameUrl.isNullOrBlank())
        ) {
            SmartGamepadLayoutCatalog.resolveAutoProfile(
                gameKey = normGameKey.ifEmpty { gameKey },
                gameDisplayName = gameDisplayName,
                gameUrl = gameUrl,
                genreOverride = manualGenreOverride,
                fingerCount = effectiveFingerCount
            )
        } else {
            null
        }
    }

    val effectiveGenre = manualGenreOverride ?: activeAutoProfile?.genre ?: baseGenreForFingers

    val effectivePreset = if (effectiveLayoutMode == GamepadLayoutMode.AUTO_BY_GAME && activeAutoProfile != null) {
        activeAutoProfile.basePreset
    } else {
        config.gamepadLayoutPreset
    }

    val effectiveOpacity = (opacity ?: config.gamepadOpacity).coerceIn(0.25f, 0.95f)
    val presetScaleMultiplier = when (effectivePreset) {
        GamepadLayoutPreset.STANDARD -> 1.0f
        GamepadLayoutPreset.FPS_PRO -> 1.04f
        GamepadLayoutPreset.RACING -> 1.02f
        GamepadLayoutPreset.FIGHTING -> 1.06f
        GamepadLayoutPreset.SPORTS -> 1.02f
        GamepadLayoutPreset.COMPACT -> 0.88f
    }
    val requestedScale = if (effectiveLayoutMode == GamepadLayoutMode.AUTO_BY_GAME) {
        effectiveGenreSizeTier.scaleMultiplier
    } else {
        (config.gamepadScale * presetScaleMultiplier).coerceIn(0.70f, 1.45f)
    }

    val rawPerGameLayout = remember(normGameKey, effectiveLayoutMode, config.perGameLayoutsJson) {
        if (effectiveLayoutMode != GamepadLayoutMode.GLOBAL && normGameKey.isNotEmpty()) {
            SettingsRepository.getPerGameLayout(normGameKey, config)
        } else null
    }
    val isUntouchedLegacyAutoSeed = remember(effectiveLayoutMode, rawPerGameLayout) {
        effectiveLayoutMode == GamepadLayoutMode.AUTO_BY_GAME &&
            rawPerGameLayout != null &&
            SmartGamepadLayoutCatalog.isUntouchedV1AutoSeed(rawPerGameLayout)
    }
    LaunchedEffect(normGameKey, isUntouchedLegacyAutoSeed) {
        if (isUntouchedLegacyAutoSeed && normGameKey.isNotEmpty()) {
            SettingsRepository.useGlobalLayoutForGame(normGameKey)
        }
    }

    val perGameLayout = if (isUntouchedLegacyAutoSeed) null else rawPerGameLayout
    val usingPortraitAutoSeed = effectiveLayoutMode == GamepadLayoutMode.AUTO_BY_GAME &&
        perGameLayout == null &&
        isPortraitViewport &&
        activeAutoProfile?.portraitOffsets?.isNotEmpty() == true
    val autoSeed = remember(activeAutoProfile, perGameLayout, effectiveLayoutMode, usingPortraitAutoSeed) {
        if (effectiveLayoutMode == GamepadLayoutMode.AUTO_BY_GAME && perGameLayout == null) {
            activeAutoProfile?.toPerGameSeed(forPortrait = usingPortraitAutoSeed)
        } else null
    }
    val legacyPresetSeed = remember(
        effectiveLayoutMode,
        config.gamepadLayoutPreset,
        config.gamepadCustomOffsets,
        config.gamepadButtonScales,
        config.gamepadButtonBehaviors,
        config.gamepadHiddenButtons,
        config.gamepadAbxySplitMode,
        effectiveFingerCount,
        activeAutoProfile,
        perGameLayout,
        isPortraitViewport
    ) {
        val noCustomGlobal = config.gamepadCustomOffsets.isBlank() &&
            config.gamepadButtonScales.isBlank() &&
            config.gamepadButtonBehaviors.isBlank() &&
            config.gamepadHiddenButtons.isBlank()
        if (activeAutoProfile == null &&
            perGameLayout == null &&
            noCustomGlobal
        ) {
            SmartGamepadLayoutCatalog.buildProfileForPreset(
                preset = config.gamepadLayoutPreset,
                fingerCount = effectiveFingerCount
            ).toPerGameSeed(forPortrait = false).copy(
                abxySplit = config.gamepadAbxySplitMode
            )
        } else null
    }
    val activeLayer = perGameLayout ?: autoSeed ?: legacyPresetSeed

    val effectiveOffsetsRaw = activeLayer?.offsets ?: config.gamepadCustomOffsets
    val effectiveScalesRaw = activeLayer?.scales ?: config.gamepadButtonScales
    val effectiveOpacitiesRaw = activeLayer?.opacities ?: config.gamepadButtonOpacities
    val effectiveHapticsRaw = activeLayer?.haptics ?: config.gamepadButtonHaptics
    val effectiveHiddenRaw = activeLayer?.hiddenButtons ?: config.gamepadHiddenButtons
    val effectiveBehaviorsRaw = activeLayer?.behaviors ?: config.gamepadButtonBehaviors
    val effectiveCustomButtonsRaw = activeLayer?.customButtons ?: config.gamepadCustomButtons
    val abxySplitMode = activeLayer?.abxySplit ?: config.gamepadAbxySplitMode
    val dpadSplitMode = activeLayer?.dpadSplit ?: config.gamepadDpadSplitMode

    // Giữ MỘT instance customOffsets ổn định suốt vòng đời overlay để cử chỉ kéo nút ở lần thứ 2+ không bị bám vào map cũ
    val customOffsets = remember { mutableStateMapOf<String, ControlOffsetValue>() }
    var activeDraggingNodeId by remember { mutableStateOf<String?>(null) }
    val lastSyncedOffsetsKeyHolder = remember { arrayOfNulls<String>(1) }
    val currentOffsetsSyncKey = "$normGameKey|$effectiveLayoutMode|$smartCatalogVersion|$effectiveOffsetsRaw"
    if (activeDraggingNodeId == null && lastSyncedOffsetsKeyHolder[0] != currentOffsetsSyncKey) {
        val parsed = parseControlOffsetValues(effectiveOffsetsRaw)
        customOffsets.clear()
        customOffsets.putAll(parsed)
        parsed["left_shoulder"]?.let { v ->
            if (v.x != 0f || v.y != 0f) {
                if (!customOffsets.containsKey("btn_lt")) customOffsets["btn_lt"] = v
                if (!customOffsets.containsKey("btn_lb")) customOffsets["btn_lb"] = v
                if (!customOffsets.containsKey("btn_l3")) customOffsets["btn_l3"] = v
            }
        }
        parsed["right_shoulder"]?.let { v ->
            if (v.x != 0f || v.y != 0f) {
                if (!customOffsets.containsKey("btn_r3")) customOffsets["btn_r3"] = v
                if (!customOffsets.containsKey("btn_rb")) customOffsets["btn_rb"] = v
                if (!customOffsets.containsKey("btn_rt")) customOffsets["btn_rt"] = v
            }
        }
        parsed["center_bar"]?.let { v ->
            if (v.x != 0f || v.y != 0f) {
                if (!customOffsets.containsKey("btn_view")) customOffsets["btn_view"] = v
                if (!customOffsets.containsKey("btn_xbox")) customOffsets["btn_xbox"] = v
                if (!customOffsets.containsKey("btn_menu")) customOffsets["btn_menu"] = v
            }
        }
        lastSyncedOffsetsKeyHolder[0] = currentOffsetsSyncKey
    }

    val customButtonScales = remember(effectiveScalesRaw, normGameKey, effectiveLayoutMode, smartCatalogVersion) {
        mutableStateMapOf<String, Float>().apply {
            putAll(parseButtonScales(effectiveScalesRaw))
        }
    }

    val customButtonOpacities = remember(effectiveOpacitiesRaw, normGameKey, effectiveLayoutMode, smartCatalogVersion) {
        mutableStateMapOf<String, Float>().apply {
            putAll(parseButtonOpacities(effectiveOpacitiesRaw))
        }
    }

    val customButtonHaptics = remember(effectiveHapticsRaw, normGameKey, effectiveLayoutMode, smartCatalogVersion) {
        mutableStateMapOf<String, GamepadHapticLevel>().apply {
            putAll(parseButtonHaptics(effectiveHapticsRaw))
        }
    }

    val customButtonBehaviors = remember(effectiveBehaviorsRaw, normGameKey, effectiveLayoutMode, smartCatalogVersion) {
        mutableStateMapOf<String, GamepadButtonBehavior>().apply {
            putAll(parseButtonBehaviors(effectiveBehaviorsRaw))
        }
    }

    val customButtonsList = remember(effectiveCustomButtonsRaw, normGameKey, effectiveLayoutMode, smartCatalogVersion) {
        mutableStateListOf<CustomGamepadButtonDef>().apply {
            addAll(parseCustomButtons(effectiveCustomButtonsRaw))
        }
    }

    val hiddenButtons = remember(effectiveHiddenRaw, normGameKey, effectiveLayoutMode, smartCatalogVersion) {
        parseHiddenButtons(effectiveHiddenRaw)
    }

    fun rawNodeScaleMult(nodeId: String): Float {
        val rawMult = customButtonScales[nodeId] ?: 1.0f
        return if (isPortraitViewport && perGameLayout == null) {
            rawMult.coerceIn(0.80f, 1.08f)
        } else {
            rawMult.coerceIn(0.50f, 2.00f)
        }
    }

    fun nodeDimScales(nodeId: String): Pair<Float, Float> {
        val b = customButtonBehaviors[nodeId]
        val w = (b?.widthScale ?: 1.0f).coerceIn(0.65f, 1.65f)
        val h = (b?.heightScale ?: 1.0f).coerceIn(0.65f, 1.65f)
        return w to h
    }

    fun computeSplitAbxyGeom(baseScale: Float): SplitDiamondClusterGeometry {
        fun btnSize(id: String): Pair<Float, Float> {
            val s = (baseScale * rawNodeScaleMult(id)).coerceIn(0.45f, 2.50f)
            val (w, h) = nodeDimScales(id)
            return (46f * cappedControlMultiplier(s, w)) to (46f * cappedControlMultiplier(s, h))
        }
        val (wY, hY) = btnSize("btn_y")
        val (wA, hA) = btnSize("btn_a")
        val (wX, hX) = btnSize("btn_x")
        val (wB, hB) = btnSize("btn_b")
        return VirtualGamepadLayoutSolver.computeDiamondClusterGeometry(
            wTop = wY, hTop = hY,
            wBottom = wA, hBottom = hA,
            wLeft = wX, hLeft = hX,
            wRight = wB, hRight = hB,
            minGapDp = (7f * baseScale).coerceAtLeast(5f)
        )
    }

    fun computeSplitDpadGeom(baseScale: Float): SplitDiamondClusterGeometry {
        fun btnSize(id: String): Pair<Float, Float> {
            val s = (baseScale * rawNodeScaleMult(id)).coerceIn(0.45f, 2.50f)
            val (w, h) = nodeDimScales(id)
            return (38f * cappedControlMultiplier(s, w)) to (38f * cappedControlMultiplier(s, h))
        }
        val (wU, hU) = btnSize("dpad_up")
        val (wD, hD) = btnSize("dpad_down")
        val (wL, hL) = btnSize("dpad_left")
        val (wR, hR) = btnSize("dpad_right")
        return VirtualGamepadLayoutSolver.computeDiamondClusterGeometry(
            wTop = wU, hTop = hU,
            wBottom = wD, hBottom = hD,
            wLeft = wL, hLeft = hL,
            wRight = wR, hRight = hR,
            minGapDp = (6f * baseScale).coerceAtLeast(4f)
        )
    }

    // Tự co tỉ lệ chống chồng đè nút theo kích thước thực tế (scale × bề ngang × bề dọc) ở cả màn dọc và ngang
    val viewportWidthDp = remember(rootSizePx.width, density) {
        if (rootSizePx.width > 0) with(density) { rootSizePx.width.toDp() } else 0.dp
    }
    val viewportHeightDp = remember(rootSizePx.height, density) {
        if (rootSizePx.height > 0) with(density) { rootSizePx.height.toDp() } else 0.dp
    }

    val portraitTriggerBoost = if (effectiveFingerCount.fingers >= 3) 1.05f else 1.0f
    val unscaledPortraitShoulderW = (
        (if ("btn_lt" !in hiddenButtons) 68f * cappedControlMultiplier(rawNodeScaleMult("btn_lt") * portraitTriggerBoost, nodeDimScales("btn_lt").first) else 0f) +
            (if ("btn_lb" !in hiddenButtons) 60f * cappedControlMultiplier(rawNodeScaleMult("btn_lb"), nodeDimScales("btn_lb").first) else 0f) +
            (if ("btn_l3" !in hiddenButtons) 48f * cappedControlMultiplier(rawNodeScaleMult("btn_l3"), nodeDimScales("btn_l3").first) else 0f) +
            (if ("btn_r3" !in hiddenButtons) 48f * cappedControlMultiplier(rawNodeScaleMult("btn_r3"), nodeDimScales("btn_r3").first) else 0f) +
            (if ("btn_rb" !in hiddenButtons) 60f * cappedControlMultiplier(rawNodeScaleMult("btn_rb"), nodeDimScales("btn_rb").first) else 0f) +
            (if ("btn_rt" !in hiddenButtons) 68f * cappedControlMultiplier(rawNodeScaleMult("btn_rt") * portraitTriggerBoost, nodeDimScales("btn_rt").first) else 0f)
        ).coerceAtLeast(260f)
    val unscaledPortraitShoulderMaxH = maxOf(
        if ("btn_lt" !in hiddenButtons) 44f * cappedControlMultiplier(rawNodeScaleMult("btn_lt") * portraitTriggerBoost, nodeDimScales("btn_lt").second) else 0f,
        if ("btn_rt" !in hiddenButtons) 44f * cappedControlMultiplier(rawNodeScaleMult("btn_rt") * portraitTriggerBoost, nodeDimScales("btn_rt").second) else 0f,
        if ("btn_lb" !in hiddenButtons) 40f * cappedControlMultiplier(rawNodeScaleMult("btn_lb"), nodeDimScales("btn_lb").second) else 0f,
        if ("btn_rb" !in hiddenButtons) 40f * cappedControlMultiplier(rawNodeScaleMult("btn_rb"), nodeDimScales("btn_rb").second) else 0f,
        44f
    )

    val portraitShoulderScale = if (viewportWidthDp > 0.dp) {
        ((viewportWidthDp.value - 44f) / unscaledPortraitShoulderW).coerceIn(0.56f, 0.96f)
    } else 0.84f
    val portraitSystemScale = if (viewportWidthDp > 0.dp) {
        ((viewportWidthDp.value - 24f) / 316f).coerceIn(0.76f, 1.00f)
    } else 0.90f
    val landscapeTopBarScale = if (viewportWidthDp > 0.dp) {
        ((viewportWidthDp.value - 44f) / 600f).coerceIn(0.68f, 1.06f)
    } else 1.0f

    val abxyUnscaledGeom = if (abxySplitMode) computeSplitAbxyGeom(1.0f) else null
    val dpadUnscaledGeom = if (dpadSplitMode) computeSplitDpadGeom(1.0f) else null
    val abxyUnscaledW = abxyUnscaledGeom?.boxWidthDp ?: (132f * rawNodeScaleMult("abxy"))
    val abxyUnscaledH = abxyUnscaledGeom?.boxHeightDp ?: (132f * rawNodeScaleMult("abxy"))
    val dpadUnscaledW = dpadUnscaledGeom?.boxWidthDp ?: (104f * rawNodeScaleMult("dpad"))
    val dpadUnscaledH = dpadUnscaledGeom?.boxHeightDp ?: (104f * rawNodeScaleMult("dpad"))
    val lStickUnscaled = 122f * rawNodeScaleMult("left_stick")
    val rStickUnscaled = 122f * rawNodeScaleMult("right_stick")

    val safeScaleCap = if (viewportWidthDp > 0.dp && viewportHeightDp > 0.dp) {
        if (isPortraitViewport) {
            val lowerDeckMaxHDp = (viewportHeightDp.value * 0.56f).coerceAtLeast(260f)
            val customRowReserve = if (customButtonsList.isNotEmpty()) 50f else 0f
            val headerReserve = 34f + (unscaledPortraitShoulderMaxH * portraitShoulderScale) + customRowReserve + 32f
            val row3UnscaledW = lStickUnscaled + abxyUnscaledW + 18f
            val row4UnscaledW = dpadUnscaledW + rStickUnscaled + 26f
            val deckUnscaledH = maxOf(lStickUnscaled, abxyUnscaledH) + maxOf(dpadUnscaledH, rStickUnscaled) + 14f
            val widthCap = (viewportWidthDp.value - 28f) / maxOf(row3UnscaledW, row4UnscaledW, 250f)
            val heightCap = (lowerDeckMaxHDp - headerReserve) / deckUnscaledH.coerceAtLeast(220f)
            minOf(widthCap, heightCap).coerceIn(0.56f, 1.14f)
        } else if (effectiveLayoutMode == GamepadLayoutMode.AUTO_BY_GAME && perGameLayout == null) {
            // Bố cục Theo thể loại màn ngang dùng tọa độ độc lập + bộ tách va chạm thực tế -> cho phép mức Lớn (130%) bung đủ cỡ
            val autoWidthCap = viewportWidthDp.value / 560f
            val autoHeightCap = viewportHeightDp.value / 270f
            minOf(autoWidthCap, autoHeightCap).coerceIn(0.76f, 1.40f)
        } else {
            val leftGroupW = lStickUnscaled + dpadUnscaledW + 14f
            val rightGroupW = rStickUnscaled + abxyUnscaledW + 14f
            val landscapeMaxBottomH = maxOf(lStickUnscaled, dpadUnscaledH, rStickUnscaled, abxyUnscaledH)
            val widthCap = (viewportWidthDp.value - 32f) / (leftGroupW + rightGroupW + 52f).coerceAtLeast(500f)
            val heightCap = (viewportHeightDp.value - 72f) / (landscapeMaxBottomH + 64f).coerceAtLeast(210f)
            minOf(widthCap, heightCap).coerceIn(0.64f, 1.36f)
        }
    } else {
        1.35f
    }

    val effectiveScale = minOf(requestedScale, safeScaleCap)
    val isScaleAutoClamped = rootSizePx.width > 0 && (requestedScale > effectiveScale + 0.025f)
    val rightStickBaseScale = if (effectivePreset == GamepadLayoutPreset.FPS_PRO) {
        minOf(effectiveScale * 1.12f, safeScaleCap * 1.06f).coerceAtMost(1.42f)
    } else {
        effectiveScale
    }

    fun releaseAllVirtualInputs() {
        webView?.evaluateJavascript(
            "if(window.__cpReleaseAll){window.__cpReleaseAll();}",
            null
        )
    }

    LaunchedEffect(isEditPositionMode) {
        if (isEditPositionMode) {
            releaseAllVirtualInputs()
        }
    }

    // Bảo toàn đối xứng nhấn/nhả khi xoay màn hình, đổi thể loại, đổi số ngón hoặc đổi chế độ bố cục
    LaunchedEffect(isPortraitViewport, effectiveGenre, effectiveFingerCount, effectiveLayoutMode) {
        releaseAllVirtualInputs()
    }

    val isOverlayModalOpen = showAddButtonModal || activePopoverNodeId != null || isEditPositionMode

    LaunchedEffect(isOverlayModalOpen) {
        onOverlayModalOpenChanged(isOverlayModalOpen)
    }

    BackHandler(enabled = isOverlayModalOpen) {
        when {
            showAddButtonModal -> showAddButtonModal = false
            activePopoverNodeId != null -> activePopoverNodeId = null
            isEditPositionMode -> {
                isEditPositionMode = false
                selectedButtonId = null
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onOverlayModalOpenChanged(false)
            releaseAllVirtualInputs()
        }
    }

    fun ensureAutoSeedBeforeEdit() {
        val seed = autoSeed
        if (effectiveLayoutMode == GamepadLayoutMode.AUTO_BY_GAME &&
            perGameLayout == null &&
            seed != null &&
            normGameKey.isNotEmpty()
        ) {
            SettingsRepository.seedPerGameLayoutIfMissing(normGameKey, seed)
        }
    }

    fun saveCustomOffsets() {
        ensureAutoSeedBeforeEdit()
        val serialized = serializeControlOffsetValues(customOffsets)
        lastSyncedOffsetsKeyHolder[0] = "$normGameKey|$effectiveLayoutMode|$smartCatalogVersion|$serialized"
        SettingsRepository.updateGamepadCustomOffsets(serialized, normGameKey)
    }

    fun saveButtonScales() {
        ensureAutoSeedBeforeEdit()
        SettingsRepository.updateGamepadButtonScales(serializeButtonScales(customButtonScales), normGameKey)
    }

    fun saveButtonOpacities() {
        ensureAutoSeedBeforeEdit()
        SettingsRepository.updateGamepadButtonOpacities(serializeButtonOpacities(customButtonOpacities), normGameKey)
    }

    fun saveButtonHaptics() {
        ensureAutoSeedBeforeEdit()
        SettingsRepository.updateGamepadButtonHaptics(serializeButtonHaptics(customButtonHaptics), normGameKey)
    }

    fun saveButtonBehaviors() {
        ensureAutoSeedBeforeEdit()
        SettingsRepository.updateGamepadButtonBehaviors(serializeButtonBehaviors(customButtonBehaviors), normGameKey)
    }

    fun saveCustomButtonsList() {
        ensureAutoSeedBeforeEdit()
        SettingsRepository.updateGamepadCustomButtons(serializeCustomButtons(customButtonsList), normGameKey)
    }

    fun setButtonScale(nodeId: String, newMultiplier: Float) {
        val clamped = newMultiplier.coerceIn(0.50f, 2.00f)
        customButtonScales[nodeId] = clamped
        saveButtonScales()
    }

    fun setButtonOpacity(nodeId: String, newOpacity: Float) {
        val clamped = newOpacity.coerceIn(0.20f, 1.00f)
        customButtonOpacities[nodeId] = clamped
        saveButtonOpacities()
    }

    fun setButtonHaptic(nodeId: String, level: GamepadHapticLevel) {
        customButtonHaptics[nodeId] = level
        saveButtonHaptics()
    }

    fun setButtonBehavior(nodeId: String, behavior: GamepadButtonBehavior) {
        customButtonBehaviors[nodeId] = behavior
        saveButtonBehaviors()
    }

    fun updateCustomButtonDef(updatedDef: CustomGamepadButtonDef) {
        val idx = customButtonsList.indexOfFirst { it.id == updatedDef.id }
        if (idx >= 0) {
            customButtonsList[idx] = updatedDef
            saveCustomButtonsList()
        }
    }

    fun addBlankCustomButton() {
        var nextIndex = 1
        val existingIds = customButtonsList.map { it.id }.toSet()
        while ("custom_$nextIndex" in existingIds) {
            nextIndex++
        }
        val newId = "custom_$nextIndex"
        val staggerX = (((nextIndex - 1) % 5) - 2) * 38f
        val staggerY = (((nextIndex - 1) / 5) % 3 - 1) * 36f
        if (staggerX != 0f || staggerY != 0f) {
            customOffsets[newId] = ControlOffsetValue(staggerX, staggerY, isRatio = false)
            saveCustomOffsets()
        }
        customButtonsList.add(
            CustomGamepadButtonDef(
                id = newId,
                isRound = true,
                targetButtons = setOf(0)
            )
        )
        saveCustomButtonsList()
        showAddButtonModal = false
        selectedButtonId = newId
        activePopoverNodeId = newId
    }

    fun removeCustomButton(nodeId: String) {
        customButtonsList.removeAll { it.id == nodeId }
        customOffsets.remove(nodeId)
        customButtonScales.remove(nodeId)
        customButtonOpacities.remove(nodeId)
        customButtonHaptics.remove(nodeId)
        customButtonBehaviors.remove(nodeId)
        nodeBoundsMap.remove(nodeId)
        saveCustomButtonsList()
        saveCustomOffsets()
        saveButtonScales()
        saveButtonOpacities()
        saveButtonHaptics()
        saveButtonBehaviors()
    }

    fun deleteButton(nodeId: String) {
        if (isCustomNodeId(nodeId)) {
            removeCustomButton(nodeId)
            return
        }
        ensureAutoSeedBeforeEdit()
        val updated = hiddenButtons.toMutableSet()
        updated.add(nodeId)
        SettingsRepository.updateGamepadHiddenButtons(serializeHiddenButtons(updated), normGameKey)
    }

    fun restoreButton(nodeId: String) {
        ensureAutoSeedBeforeEdit()
        val updated = hiddenButtons.toMutableSet()
        updated.remove(nodeId)
        SettingsRepository.updateGamepadHiddenButtons(serializeHiddenButtons(updated), normGameKey)
        selectedButtonId = nodeId
    }

    fun resetSingleButton(nodeId: String) {
        customOffsets.remove(nodeId)
        customButtonScales.remove(nodeId)
        customButtonOpacities.remove(nodeId)
        customButtonHaptics.remove(nodeId)
        customButtonBehaviors.remove(nodeId)
        if (isCustomNodeId(nodeId)) {
            val idx = customButtonsList.indexOfFirst { it.id == nodeId }
            if (idx >= 0) {
                customButtonsList[idx] = CustomGamepadButtonDef(
                    id = nodeId,
                    isRound = true,
                    targetButtons = setOf(0)
                )
                saveCustomButtonsList()
            }
        }
        saveCustomOffsets()
        saveButtonScales()
        saveButtonOpacities()
        saveButtonHaptics()
        saveButtonBehaviors()
    }

    fun resetAllCustomizations() {
        customOffsets.clear()
        customButtonScales.clear()
        customButtonOpacities.clear()
        customButtonHaptics.clear()
        customButtonBehaviors.clear()
        customButtonsList.clear()
        SettingsRepository.resetGamepadCustomOffsets(normGameKey)
    }

    fun switchCurrentGameToGlobalLayout() {
        SettingsRepository.useGlobalLayoutForGame(normGameKey)
    }

    fun nodeScale(nodeId: String, baseScale: Float = effectiveScale): Float {
        val rawMult = customButtonScales[nodeId] ?: 1.0f
        val mult = if (isPortraitViewport && perGameLayout == null) {
            rawMult.coerceIn(0.80f, 1.08f)
        } else {
            rawMult
        }
        return (baseScale * mult).coerceIn(0.45f, 2.50f)
    }

    fun nodeOpacity(nodeId: String, baseOpacity: Float = effectiveOpacity): Float {
        return (customButtonOpacities[nodeId] ?: baseOpacity).coerceIn(0.20f, 1.00f)
    }

    fun nodeHaptic(nodeId: String): GamepadHapticLevel {
        return customButtonHaptics[nodeId] ?: config.gamepadHapticLevel
    }

    fun nodeBehavior(nodeId: String): GamepadButtonBehavior {
        return customButtonBehaviors[nodeId] ?: GamepadButtonBehavior()
    }

    fun vibrateWithLevel(level: GamepadHapticLevel, stronger: Boolean = false) {
        if (level == GamepadHapticLevel.OFF) return
        try {
            val dur = if (stronger) (level.durationMs + 10L) else level.durationMs
            val amp = if (stronger) (level.amplitude + 50).coerceAtMost(255) else level.amplitude
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                val vib = vm?.defaultVibrator
                if (vib != null && vib.hasVibrator()) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val effect = when {
                            stronger -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
                            level == GamepadHapticLevel.LIGHT -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                            else -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                        }
                        vib.vibrate(effect)
                    } else if (amp > 0) {
                        vib.vibrate(VibrationEffect.createOneShot(dur, amp))
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (v != null && v.hasVibrator()) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val effect = when {
                            stronger -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
                            level == GamepadHapticLevel.LIGHT -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                            else -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                        }
                        v.vibrate(effect)
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && amp > 0) {
                        v.vibrate(VibrationEffect.createOneShot(dur, amp))
                    } else {
                        v.vibrate(dur)
                    }
                }
            }
        } catch (_: Exception) {
            try {
                @Suppress("DEPRECATION")
                val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                v?.vibrate(level.durationMs.coerceAtLeast(10L))
            } catch (_: Exception) {}
        }
    }

    fun vibrate(nodeId: String? = null, stronger: Boolean = false) {
        val level = if (nodeId != null) nodeHaptic(nodeId) else config.gamepadHapticLevel
        vibrateWithLevel(level, stronger)
    }

    fun dispatchRawButtonJs(buttonIndex: Int, pressed: Boolean, analogValue: Float? = null) {
        GamepadUiNavigation.observeVirtualSelectStartPassively(buttonIndex, pressed)
        val v = analogValue ?: if (pressed) 1f else 0f
        val rv = (v * 100f).roundToInt() / 100f
        webView?.evaluateJavascript(
            "window.__cpBtn&&window.__cpBtn($buttonIndex,$pressed,$rv)",
            null
        )
    }

    fun sendButtonEvent(
        buttonIndex: Int,
        pressed: Boolean,
        analogValue: Float? = null,
        nodeId: String? = null
    ) {
        val extraTargets = if (nodeId != null) nodeBehavior(nodeId).extraButtons else emptySet()
        val anyHeavy = buttonIndex in setOf(6, 7, 10, 11) || extraTargets.any { it in setOf(6, 7, 10, 11) }
        if (pressed) vibrate(nodeId = nodeId, stronger = anyHeavy)
        dispatchRawButtonJs(buttonIndex, pressed, analogValue)
        extraTargets.forEach { extraIdx ->
            if (extraIdx != buttonIndex && extraIdx in 0..16) {
                dispatchRawButtonJs(extraIdx, pressed, if (pressed) 1f else 0f)
            }
        }
    }

    fun sendDirectionButtonEvent(dirButtonIndex: Int, pressed: Boolean, sourceNodeId: String) {
        if (dirButtonIndex !in 0..16) return
        if (pressed) vibrate(nodeId = sourceNodeId, stronger = dirButtonIndex in setOf(6, 7, 10, 11))
        dispatchRawButtonJs(dirButtonIndex, pressed, if (pressed) 1f else 0f)
    }

    fun sendCustomButtonEvent(customDef: CustomGamepadButtonDef, pressed: Boolean) {
        val targets = customDef.targetButtons.filter { it in 0..16 }
        if (targets.isEmpty()) return
        val anyHeavy = targets.any { it in setOf(6, 7, 10, 11) }
        if (pressed) vibrate(nodeId = customDef.id, stronger = anyHeavy)
        targets.forEach { targetIdx ->
            dispatchRawButtonJs(targetIdx, pressed, if (pressed) 1f else 0f)
        }
    }

    fun sendStickAxesPair(xAxisIndex: Int, xVal: Float, yAxisIndex: Int, yVal: Float) {
        val rx = (xVal.coerceIn(-1f, 1f) * 100f).roundToInt() / 100f
        val ry = (yVal.coerceIn(-1f, 1f) * 100f).roundToInt() / 100f
        webView?.evaluateJavascript(
            "window.__cpStick&&window.__cpStick($xAxisIndex,$rx,$yAxisIndex,$ry)",
            null
        )
    }

    fun Modifier.trackNodeBounds(key: String): Modifier = this.onGloballyPositioned { coords ->
        if (activeDraggingNodeId != null) return@onGloballyPositioned
        if (!isEditPositionMode && activePopoverNodeId == null && key != "left_stick" && key != "all") {
            return@onGloballyPositioned
        }
        val pos = coords.positionInWindow() - rootPosInWindow
        val next = Rect(pos.x, pos.y, pos.x + coords.size.width, pos.y + coords.size.height)
        val old = nodeBoundsMap[key]
        if (old == null ||
            abs(old.left - next.left) > 1.5f ||
            abs(old.top - next.top) > 1.5f ||
            abs(old.width - next.width) > 1.5f ||
            abs(old.height - next.height) > 1.5f
        ) {
            nodeBoundsMap[key] = next
        }
    }

    // Tính sẵn khung tọa độ gốc chính xác từng pixel của các nút màn ngang (khớp 1:1 với Compose Row/Box bên dưới)
    val landscapeBaseSpecs: List<LandscapeLayoutNodeSpec> = remember(
        isPortraitViewport,
        rootSizePx,
        density,
        effectiveScalesRaw,
        effectiveBehaviorsRaw,
        effectiveCustomButtonsRaw,
        hiddenButtons,
        abxySplitMode,
        dpadSplitMode,
        effectiveScale,
        rightStickBaseScale,
        landscapeTopBarScale
    ) {
        if (isPortraitViewport || rootSizePx.width <= 0 || rootSizePx.height <= 0) {
            emptyList()
        } else {
            val vw = rootSizePx.width.toFloat()
            val vh = rootSizePx.height.toFloat()
            fun dpPx(v: Float): Float = with(density) { v.dp.toPx() }
            val shoulderBase = minOf(effectiveScale.coerceIn(0.78f, 1.32f), (landscapeTopBarScale * 1.26f).coerceIn(0.90f, 1.32f))
            val systemBase = minOf(1.0f, landscapeTopBarScale)

            fun measuredSizePx(nodeId: String, baseW: Float, baseH: Float, baseScale: Float): Pair<Float, Float> {
                val s = nodeScale(nodeId, baseScale)
                val (ws, hs) = nodeDimScales(nodeId)
                return dpPx(baseW * cappedControlMultiplier(s, ws)) to dpPx(baseH * cappedControlMultiplier(s, hs))
            }

            val specs = mutableListOf<LandscapeLayoutNodeSpec>()

            // Chướng ngại vật cố định cho thanh hệ thống ở giữa trên (View, Ravno Guide, Menu, Cài đặt)
            val sysW = dpPx(232f * systemBase)
            val sysH = dpPx(34f * systemBase)
            specs.add(
                LandscapeLayoutNodeSpec(
                    id = "__system_bar_guard",
                    baseLeftPx = (vw - sysW) * 0.5f,
                    baseTopPx = dpPx(10f),
                    widthPx = sysW,
                    heightPx = sysH,
                    rawOffsetX = 0f,
                    rawOffsetY = 0f,
                    mobility = 0f
                )
            )

            // Hàng vai trên (LT/LB/L3 bên trái, R3/RB/RT bên phải)
            val topPadH = dpPx(18f)
            val topPadV = dpPx(10f)
            val topGap = dpPx(8f)
            val leftShoulderMeta = listOf(
                Triple("btn_lt", 68f, 44f),
                Triple("btn_lb", 60f, 40f),
                Triple("btn_l3", 48f, 38f)
            ).filter { it.first !in hiddenButtons }
            val rightShoulderMeta = listOf(
                Triple("btn_r3", 48f, 38f),
                Triple("btn_rb", 60f, 40f),
                Triple("btn_rt", 68f, 44f)
            ).filter { it.first !in hiddenButtons }

            val allShoulderSizes = (leftShoulderMeta + rightShoulderMeta).associate { (id, bw, bh) ->
                id to measuredSizePx(id, bw, bh, shoulderBase)
            }
            val topRowMaxH = allShoulderSizes.values.maxOfOrNull { it.second } ?: dpPx(44f * shoulderBase)

            var curLeftX = topPadH
            leftShoulderMeta.forEach { (id, _, _) ->
                val (w, h) = allShoulderSizes[id] ?: return@forEach
                specs.add(
                    LandscapeLayoutNodeSpec(
                        id = id,
                        baseLeftPx = curLeftX,
                        baseTopPx = topPadV + (topRowMaxH - h) * 0.5f,
                        widthPx = w,
                        heightPx = h,
                        rawOffsetX = 0f,
                        rawOffsetY = 0f,
                        mobility = 1.0f
                    )
                )
                curLeftX += w + topGap
            }

            var curRightEdge = vw - topPadH
            rightShoulderMeta.asReversed().forEach { (id, _, _) ->
                val (w, h) = allShoulderSizes[id] ?: return@forEach
                curRightEdge -= w
                specs.add(
                    LandscapeLayoutNodeSpec(
                        id = id,
                        baseLeftPx = curRightEdge,
                        baseTopPx = topPadV + (topRowMaxH - h) * 0.5f,
                        widthPx = w,
                        heightPx = h,
                        rawOffsetX = 0f,
                        rawOffsetY = 0f,
                        mobility = 1.0f
                    )
                )
                curRightEdge -= topGap
            }

            // Cụm dưới trái: Cần trái + D-Pad
            val edgePad = dpPx(16f)
            val pairGap = dpPx(14f)
            var leftBottomX = edgePad
            if ("left_stick" !in hiddenButtons) {
                val ls = dpPx(122f * nodeScale("left_stick", effectiveScale))
                specs.add(
                    LandscapeLayoutNodeSpec(
                        id = "left_stick",
                        baseLeftPx = leftBottomX,
                        baseTopPx = vh - edgePad - ls,
                        widthPx = ls,
                        heightPx = ls,
                        rawOffsetX = 0f,
                        rawOffsetY = 0f,
                        mobility = 0.35f
                    )
                )
                leftBottomX += ls + pairGap
            }
            if (!dpadSplitMode) {
                if ("dpad" !in hiddenButtons) {
                    val ds = dpPx(104f * nodeScale("dpad", effectiveScale))
                    specs.add(
                        LandscapeLayoutNodeSpec(
                            id = "dpad",
                            baseLeftPx = leftBottomX,
                            baseTopPx = vh - edgePad - ds,
                            widthPx = ds,
                            heightPx = ds,
                            rawOffsetX = 0f,
                            rawOffsetY = 0f,
                            mobility = 0.75f
                        )
                    )
                }
            } else {
                val dGeom = computeSplitDpadGeom(effectiveScale)
                val boxTop = vh - edgePad - dpPx(dGeom.boxHeightDp)
                listOf(
                    "dpad_up" to dGeom.topPos,
                    "dpad_down" to dGeom.bottomPos,
                    "dpad_left" to dGeom.leftPos,
                    "dpad_right" to dGeom.rightPos
                ).forEach { (id, pos) ->
                    if (id !in hiddenButtons) {
                        val (w, h) = measuredSizePx(id, 38f, 38f, effectiveScale)
                        specs.add(
                            LandscapeLayoutNodeSpec(
                                id = id,
                                baseLeftPx = leftBottomX + dpPx(pos.first),
                                baseTopPx = boxTop + dpPx(pos.second),
                                widthPx = w,
                                heightPx = h,
                                rawOffsetX = 0f,
                                rawOffsetY = 0f,
                                mobility = 0.85f
                            )
                        )
                    }
                }
            }

            // Cụm dưới phải: Cần phải + ABXY (gộp hoặc 4 nút tách rời theo hình thoi động)
            val abxyBoxW: Float
            val abxyBoxH: Float
            val splitAbxyGeom = if (abxySplitMode) computeSplitAbxyGeom(effectiveScale) else null
            if (splitAbxyGeom != null) {
                abxyBoxW = dpPx(splitAbxyGeom.boxWidthDp)
                abxyBoxH = dpPx(splitAbxyGeom.boxHeightDp)
            } else if ("abxy" !in hiddenButtons) {
                val s = dpPx(132f * nodeScale("abxy", effectiveScale))
                abxyBoxW = s
                abxyBoxH = s
            } else {
                abxyBoxW = 0f
                abxyBoxH = 0f
            }

            val abxyBaseLeft = vw - edgePad - abxyBoxW
            val abxyBaseTop = vh - edgePad - abxyBoxH

            if ("right_stick" !in hiddenButtons) {
                val rs = dpPx(122f * nodeScale("right_stick", rightStickBaseScale))
                val rBaseLeft = if (abxyBoxW > 0f) abxyBaseLeft - pairGap - rs else vw - edgePad - rs
                specs.add(
                    LandscapeLayoutNodeSpec(
                        id = "right_stick",
                        baseLeftPx = rBaseLeft,
                        baseTopPx = vh - edgePad - rs,
                        widthPx = rs,
                        heightPx = rs,
                        rawOffsetX = 0f,
                        rawOffsetY = 0f,
                        mobility = 0.35f
                    )
                )
            }

            if (splitAbxyGeom != null) {
                listOf(
                    "btn_y" to splitAbxyGeom.topPos,
                    "btn_a" to splitAbxyGeom.bottomPos,
                    "btn_x" to splitAbxyGeom.leftPos,
                    "btn_b" to splitAbxyGeom.rightPos
                ).forEach { (id, pos) ->
                    if (id !in hiddenButtons) {
                        val (w, h) = measuredSizePx(id, 46f, 46f, effectiveScale)
                        specs.add(
                            LandscapeLayoutNodeSpec(
                                id = id,
                                baseLeftPx = abxyBaseLeft + dpPx(pos.first),
                                baseTopPx = abxyBaseTop + dpPx(pos.second),
                                widthPx = w,
                                heightPx = h,
                                rawOffsetX = 0f,
                                rawOffsetY = 0f,
                                mobility = 0.90f
                            )
                        )
                    }
                }
            } else if ("abxy" !in hiddenButtons) {
                specs.add(
                    LandscapeLayoutNodeSpec(
                        id = "abxy",
                        baseLeftPx = abxyBaseLeft,
                        baseTopPx = abxyBaseTop,
                        widthPx = abxyBoxW,
                        heightPx = abxyBoxH,
                        rawOffsetX = 0f,
                        rawOffsetY = 0f,
                        mobility = 0.70f
                    )
                )
            }

            // Nút phím tắt tùy chỉnh (neo giữa màn hình)
            customButtonsList.forEach { customDef ->
                val baseW = if (customDef.isRound) {
                    SmartGamepadLayoutCatalog.CUSTOM_ROUND_BASE_SIZE_DP
                } else {
                    SmartGamepadLayoutCatalog.CUSTOM_PILL_BASE_WIDTH_DP
                }
                val baseH = if (customDef.isRound) {
                    SmartGamepadLayoutCatalog.CUSTOM_ROUND_BASE_SIZE_DP
                } else {
                    SmartGamepadLayoutCatalog.CUSTOM_PILL_BASE_HEIGHT_DP
                }
                val (w, h) = measuredSizePx(customDef.id, baseW, baseH, effectiveScale)
                specs.add(
                    LandscapeLayoutNodeSpec(
                        id = customDef.id,
                        baseLeftPx = (vw - w) * 0.5f,
                        baseTopPx = (vh - h) * 0.5f,
                        widthPx = w,
                        heightPx = h,
                        rawOffsetX = 0f,
                        rawOffsetY = 0f,
                        mobility = 1.0f
                    )
                )
            }

            specs
        }
    }

    val landscapeBaseRectMap: Map<String, LandscapeLayoutNodeSpec> = remember(landscapeBaseSpecs) {
        landscapeBaseSpecs.associateBy { it.id }
    }

    fun resolveRawNodeOffsetPx(key: String): Pair<Float, Float> {
        val rawVal = customOffsets[key] ?: return 0f to 0f
        val w = rootSizePx.width
        val h = rootSizePx.height
        if (rawVal.isAbsolute) {
            // Trên màn hình dọc, bộ khung cầm tay nửa dưới tự xếp sẵn vị trí không va chạm -> bỏ qua tọa độ màn ngang
            if (isPortraitViewport && !usingPortraitAutoSeed) return 0f to 0f
            if (w <= 0 || h <= 0) return 0f to 0f
            val baseSpec = landscapeBaseRectMap[key] ?: return 0f to 0f
            val targetCenterX = rawVal.x.coerceIn(0.03f, 0.97f) * w.toFloat()
            val targetCenterY = rawVal.y.coerceIn(0.03f, 0.97f) * h.toFloat()
            val baseCenterX = baseSpec.baseLeftPx + baseSpec.widthPx * 0.5f
            val baseCenterY = baseSpec.baseTopPx + baseSpec.heightPx * 0.5f
            return (targetCenterX - baseCenterX) to (targetCenterY - baseCenterY)
        }
        if (rawVal.isRatio) {
            // Trên màn hình dọc, bộ khung cầm tay nửa dưới tự xếp sẵn vị trí không va chạm -> bỏ qua offset màn ngang
            if (isPortraitViewport && !usingPortraitAutoSeed) return 0f to 0f
            if (w <= 0 || h <= 0) return 0f to 0f
            val pxX = (rawVal.x * w.toFloat()).coerceIn(-w * 0.85f, w * 0.85f)
            val pxY = (rawVal.y * h.toFloat()).coerceIn(-h * 0.85f, h * 0.85f)
            return pxX to pxY
        }
        return if (w > 0 && h > 0) {
            rawVal.x.coerceIn(-w * 0.85f, w * 0.85f) to rawVal.y.coerceIn(-h * 0.85f, h * 0.85f)
        } else {
            rawVal.x to rawVal.y
        }
    }

    // Bộ tách va chạm tự động thời gian thực trên màn hình ngang cho bố cục tự động (tính đúng scale × ngang × dọc)
    val landscapeCollisionDeltaPx: Map<String, Pair<Float, Float>> = remember(
        isPortraitViewport,
        isEditPositionMode,
        perGameLayout,
        rootSizePx,
        density,
        effectiveOffsetsRaw,
        landscapeBaseSpecs
    ) {
        if (isPortraitViewport || isEditPositionMode || perGameLayout != null || landscapeBaseSpecs.isEmpty() || rootSizePx.width <= 0 || rootSizePx.height <= 0) {
            emptyMap()
        } else {
            val vw = rootSizePx.width.toFloat()
            val vh = rootSizePx.height.toFloat()
            fun dpPx(v: Float): Float = with(density) { v.dp.toPx() }
            val resolvedSpecs = landscapeBaseSpecs.map { spec ->
                if (spec.mobility <= 0f) {
                    spec
                } else {
                    val (ox, oy) = resolveRawNodeOffsetPx(spec.id)
                    spec.copy(rawOffsetX = ox, rawOffsetY = oy)
                }
            }
            VirtualGamepadLayoutSolver.resolveLandscapeCollisions(
                nodes = resolvedSpecs,
                viewportW = vw,
                viewportH = vh,
                minGapPx = dpPx(6f),
                marginPx = dpPx(8f)
            )
        }
    }

    fun resolveNodeOffsetPx(key: String): Pair<Float, Float> {
        val (baseX, baseY) = resolveRawNodeOffsetPx(key)
        val adj = landscapeCollisionDeltaPx[key]
        return if (adj != null) {
            (baseX + adj.first) to (baseY + adj.second)
        } else {
            baseX to baseY
        }
    }

    fun applyNodeOffsetDeltaPx(key: String, dxPx: Float, dyPx: Float) {
        val cur = customOffsets[key]
        val w = rootSizePx.width
        val h = rootSizePx.height
        if (isPortraitViewport && !usingPortraitAutoSeed) {
            val baseX = if (cur != null && !cur.isRatio) cur.x else 0f
            val baseY = if (cur != null && !cur.isRatio) cur.y else 0f
            customOffsets[key] = ControlOffsetValue(baseX + dxPx, baseY + dyPx, isRatio = false, isAbsolute = false)
            return
        }
        if (cur != null && cur.isAbsolute && w > 0 && h > 0) {
            val nextX = (cur.x + dxPx / w.toFloat()).coerceIn(0.03f, 0.97f)
            val nextY = (cur.y + dyPx / h.toFloat()).coerceIn(0.03f, 0.97f)
            customOffsets[key] = ControlOffsetValue(nextX, nextY, isRatio = true, isAbsolute = true)
        } else if (cur != null && cur.isRatio && w > 0 && h > 0) {
            val nextX = (cur.x + dxPx / w.toFloat()).coerceIn(-0.80f, 0.80f)
            val nextY = (cur.y + dyPx / h.toFloat()).coerceIn(-0.80f, 0.80f)
            customOffsets[key] = ControlOffsetValue(nextX, nextY, isRatio = true, isAbsolute = false)
        } else if (cur == null && activeAutoProfile != null && perGameLayout == null && w > 0 && h > 0) {
            val nextX = (dxPx / w.toFloat()).coerceIn(-0.80f, 0.80f)
            val nextY = (dyPx / h.toFloat()).coerceIn(-0.80f, 0.80f)
            customOffsets[key] = ControlOffsetValue(nextX, nextY, isRatio = true, isAbsolute = false)
        } else {
            val baseX = cur?.x ?: 0f
            val baseY = cur?.y ?: 0f
            customOffsets[key] = ControlOffsetValue(baseX + dxPx, baseY + dyPx, isRatio = false, isAbsolute = false)
        }
    }

    val latestIsPositionLockedState = rememberUpdatedState(isPositionLocked)
    val latestApplyNodeOffsetDeltaState = rememberUpdatedState { k: String, dx: Float, dy: Float ->
        applyNodeOffsetDeltaPx(k, dx, dy)
    }
    val latestSaveCustomOffsetsState = rememberUpdatedState { saveCustomOffsets() }
    val latestOnEditNodeTapState = rememberUpdatedState { k: String ->
        vibrate(k)
        selectedButtonId = k
    }
    val latestOnEditNodeDoubleTapState = rememberUpdatedState { k: String ->
        vibrate(k)
        selectedButtonId = k
        activePopoverNodeId = k
        showAddButtonModal = false
    }

    fun Modifier.draggableGamepadNode(key: String): Modifier {
        val isSelected = isEditPositionMode && (selectedButtonId == key || activePopoverNodeId == key)
        // Đọc offset trong pha layout (.offset { ... }) để kéo nút KHÔNG kích hoạt recompose cả overlay ở mỗi khung hình
        val base = this
            .offset {
                val offsetPair = resolveNodeOffsetPx(key)
                IntOffset(offsetPair.first.roundToInt(), offsetPair.second.roundToInt())
            }
            .trackNodeBounds(key)

        return if (!isEditPositionMode) {
            base
        } else {
            val editOutlineModifier = if (isSelected) {
                base
                    .border(2.dp, HudAccent, RoundedCornerShape(14.dp))
                    .background(HudAccent.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
            } else {
                base.drawBehind {
                    val strokePx = 1.8.dp.toPx()
                    val dashPx = 6.dp.toPx()
                    val gapPx = 4.dp.toPx()
                    val radiusPx = 14.dp.toPx()
                    drawRoundRect(
                        color = HudAccent.copy(alpha = 0.80f),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(
                            width = strokePx,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashPx, gapPx), 0f)
                        )
                    )
                }
            }

            // Gộp chạm/chạm đúp và kéo vào MỘT pointerInput duy nhất + rememberUpdatedState để kéo lần 1, 2, N đều mượt đều
            editOutlineModifier.pointerInput(key, isEditPositionMode) {
                var lastTapUpMs = 0L
                val dragSlopPx = (viewConfiguration.touchSlop * 0.65f).coerceAtLeast(4f)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var dragged = false
                    var pendingDrag = Offset.Zero
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (dragged) {
                                    change.consume()
                                }
                                break
                            }
                            val delta = change.positionChange()
                            if (!dragged) {
                                pendingDrag += delta
                                if (!latestIsPositionLockedState.value && pendingDrag.getDistance() >= dragSlopPx) {
                                    dragged = true
                                    activeDraggingNodeId = key
                                    selectedButtonId = key
                                    change.consume()
                                    latestApplyNodeOffsetDeltaState.value(key, pendingDrag.x, pendingDrag.y)
                                }
                            } else if (delta != Offset.Zero) {
                                change.consume()
                                latestApplyNodeOffsetDeltaState.value(key, delta.x, delta.y)
                            }
                        }
                    } finally {
                        if (dragged) {
                            if (activeDraggingNodeId == key) {
                                activeDraggingNodeId = null
                            }
                            latestSaveCustomOffsetsState.value()
                            lastTapUpMs = 0L
                        }
                    }
                    if (!dragged) {
                        val nowMs = SystemClock.uptimeMillis()
                        if (nowMs - lastTapUpMs <= viewConfiguration.doubleTapTimeoutMillis) {
                            lastTapUpMs = 0L
                            latestOnEditNodeDoubleTapState.value(key)
                        } else {
                            lastTapUpMs = nowMs
                            latestOnEditNodeTapState.value(key)
                        }
                    }
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                rootSizePx = coords.size
                val nextPos = coords.positionInWindow()
                if (abs(rootPosInWindow.x - nextPos.x) > 1f || abs(rootPosInWindow.y - nextPos.y) > 1f) {
                    rootPosInWindow = nextPos
                }
            }
            .testTag("virtual_gamepad_overlay")
    ) {
        // Alignment Grid & Center Crosshair when editing button positions
        if (isEditPositionMode && showEditGrid) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("virtual_gamepad_alignment_grid")
            ) {
                drawRect(color = Color(0x40070B09))
                val stepPx = 32.dp.toPx().coerceAtLeast(16f)
                val gridColor = Color.White.copy(alpha = 0.07f)
                val centerColor = HudAccent.copy(alpha = 0.35f)

                var x = stepPx
                while (x < size.width) {
                    drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += stepPx
                }
                var y = stepPx
                while (y < size.height) {
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += stepPx
                }

                val midX = size.width / 2f
                val midY = size.height / 2f
                drawLine(centerColor, Offset(midX, 0f), Offset(midX, size.height), strokeWidth = 1.5f)
                drawLine(centerColor, Offset(0f, midY), Offset(size.width, midY), strokeWidth = 1.5f)
            }
        }

        val renderLt: @Composable (Float) -> Unit = { baseScale ->
            if ("btn_lt" !in hiddenButtons) {
                val ltBehavior = nodeBehavior("btn_lt")
                val ltAnalogDrag = ltBehavior.analogSwipe
                    ?: (effectivePreset == GamepadLayoutPreset.RACING)
                Box(modifier = Modifier.draggableGamepadNode("btn_lt")) {
                    GamepadTriggerButton(
                        label = "LT",
                        buttonIndex = 6,
                        scale = nodeScale("btn_lt", baseScale),
                        opacity = nodeOpacity("btn_lt"),
                        widthScale = ltBehavior.widthScale,
                        heightScale = ltBehavior.heightScale,
                        analogDragMode = ltAnalogDrag,
                        pressMode = ltBehavior.pressMode,
                        turboHz = ltBehavior.turboHz,
                        isEditMode = isEditPositionMode,
                        onStateChange = { pressed, analogVal ->
                            sendButtonEvent(6, pressed, analogVal, nodeId = "btn_lt")
                        }
                    )
                }
            }
        }

        val renderLb: @Composable (Float) -> Unit = { baseScale ->
            if ("btn_lb" !in hiddenButtons) {
                val lbBehavior = nodeBehavior("btn_lb")
                Box(modifier = Modifier.draggableGamepadNode("btn_lb")) {
                    GamepadShoulderButton(
                        label = "LB",
                        buttonIndex = 4,
                        scale = nodeScale("btn_lb", baseScale),
                        opacity = nodeOpacity("btn_lb"),
                        widthScale = lbBehavior.widthScale,
                        heightScale = lbBehavior.heightScale,
                        pressMode = lbBehavior.pressMode,
                        turboHz = lbBehavior.turboHz,
                        directionalSwipe = lbBehavior.directionalSwipe,
                        swipeIncludeShoulder = lbBehavior.swipeIncludeShoulder,
                        swipeUpBtn = lbBehavior.swipeUpBtn,
                        swipeDownBtn = lbBehavior.swipeDownBtn,
                        swipeLeftBtn = lbBehavior.swipeLeftBtn,
                        swipeRightBtn = lbBehavior.swipeRightBtn,
                        isEditMode = isEditPositionMode,
                        onStateChange = { sendButtonEvent(4, it, nodeId = "btn_lb") },
                        onDirectionButtonChange = { dirBtnIdx, pressed ->
                            sendDirectionButtonEvent(dirBtnIdx, pressed, "btn_lb")
                        }
                    )
                }
            }
        }

        val renderL3: @Composable (Float) -> Unit = { baseScale ->
            if ("btn_l3" !in hiddenButtons) {
                val l3Behavior = nodeBehavior("btn_l3")
                Box(modifier = Modifier.draggableGamepadNode("btn_l3")) {
                    GamepadThumbClickMiniButton(
                        label = "L3",
                        buttonIndex = 10,
                        scale = nodeScale("btn_l3", baseScale),
                        opacity = nodeOpacity("btn_l3"),
                        widthScale = l3Behavior.widthScale,
                        heightScale = l3Behavior.heightScale,
                        pressMode = l3Behavior.pressMode,
                        turboHz = l3Behavior.turboHz,
                        isEditMode = isEditPositionMode,
                        onStateChange = { sendButtonEvent(10, it, nodeId = "btn_l3") }
                    )
                }
            }
        }

        val renderR3: @Composable (Float) -> Unit = { baseScale ->
            if ("btn_r3" !in hiddenButtons) {
                val r3Behavior = nodeBehavior("btn_r3")
                Box(modifier = Modifier.draggableGamepadNode("btn_r3")) {
                    GamepadThumbClickMiniButton(
                        label = "R3",
                        buttonIndex = 11,
                        scale = nodeScale("btn_r3", baseScale),
                        opacity = nodeOpacity("btn_r3"),
                        widthScale = r3Behavior.widthScale,
                        heightScale = r3Behavior.heightScale,
                        pressMode = r3Behavior.pressMode,
                        turboHz = r3Behavior.turboHz,
                        isEditMode = isEditPositionMode,
                        onStateChange = { sendButtonEvent(11, it, nodeId = "btn_r3") }
                    )
                }
            }
        }

        val renderRb: @Composable (Float) -> Unit = { baseScale ->
            if ("btn_rb" !in hiddenButtons) {
                val rbBehavior = nodeBehavior("btn_rb")
                Box(modifier = Modifier.draggableGamepadNode("btn_rb")) {
                    GamepadShoulderButton(
                        label = "RB",
                        buttonIndex = 5,
                        scale = nodeScale("btn_rb", baseScale),
                        opacity = nodeOpacity("btn_rb"),
                        widthScale = rbBehavior.widthScale,
                        heightScale = rbBehavior.heightScale,
                        pressMode = rbBehavior.pressMode,
                        turboHz = rbBehavior.turboHz,
                        directionalSwipe = rbBehavior.directionalSwipe,
                        swipeIncludeShoulder = rbBehavior.swipeIncludeShoulder,
                        swipeUpBtn = rbBehavior.swipeUpBtn,
                        swipeDownBtn = rbBehavior.swipeDownBtn,
                        swipeLeftBtn = rbBehavior.swipeLeftBtn,
                        swipeRightBtn = rbBehavior.swipeRightBtn,
                        isEditMode = isEditPositionMode,
                        onStateChange = { sendButtonEvent(5, it, nodeId = "btn_rb") },
                        onDirectionButtonChange = { dirBtnIdx, pressed ->
                            sendDirectionButtonEvent(dirBtnIdx, pressed, "btn_rb")
                        }
                    )
                }
            }
        }

        val renderRt: @Composable (Float) -> Unit = { baseScale ->
            if ("btn_rt" !in hiddenButtons) {
                val rtBehavior = nodeBehavior("btn_rt")
                val rtAnalogDrag = rtBehavior.analogSwipe
                    ?: (effectivePreset == GamepadLayoutPreset.RACING)
                Box(modifier = Modifier.draggableGamepadNode("btn_rt")) {
                    GamepadTriggerButton(
                        label = "RT",
                        buttonIndex = 7,
                        scale = nodeScale("btn_rt", baseScale),
                        opacity = nodeOpacity("btn_rt"),
                        widthScale = rtBehavior.widthScale,
                        heightScale = rtBehavior.heightScale,
                        analogDragMode = rtAnalogDrag,
                        pressMode = rtBehavior.pressMode,
                        turboHz = rtBehavior.turboHz,
                        isEditMode = isEditPositionMode,
                        onStateChange = { pressed, analogVal ->
                            sendButtonEvent(7, pressed, analogVal, nodeId = "btn_rt")
                        }
                    )
                }
            }
        }

        val renderSystemBar: @Composable (Float) -> Unit = { sysScale ->
            if ("btn_view" !in hiddenButtons) {
                val viewBehavior = nodeBehavior("btn_view")
                Box(modifier = Modifier.draggableGamepadNode("btn_view")) {
                    GamepadSmallButton(
                        label = "⧉ View",
                        index = 8,
                        scale = nodeScale("btn_view", sysScale),
                        opacity = nodeOpacity("btn_view"),
                        widthScale = viewBehavior.widthScale,
                        heightScale = viewBehavior.heightScale,
                        pressMode = viewBehavior.pressMode,
                        turboHz = viewBehavior.turboHz,
                        isEditMode = isEditPositionMode
                    ) { sendButtonEvent(8, it, nodeId = "btn_view") }
                }
            }
            if ("btn_xbox" !in hiddenButtons) {
                val xboxBehavior = nodeBehavior("btn_xbox")
                Box(modifier = Modifier.draggableGamepadNode("btn_xbox")) {
                    GamepadXboxNexusButton(
                        scale = nodeScale("btn_xbox", sysScale),
                        opacity = nodeOpacity("btn_xbox"),
                        widthScale = xboxBehavior.widthScale,
                        heightScale = xboxBehavior.heightScale,
                        pressMode = xboxBehavior.pressMode,
                        turboHz = xboxBehavior.turboHz,
                        isEditMode = isEditPositionMode
                    ) { sendButtonEvent(16, it, nodeId = "btn_xbox") }
                }
            }
            if ("btn_menu" !in hiddenButtons) {
                val menuBehavior = nodeBehavior("btn_menu")
                Box(modifier = Modifier.draggableGamepadNode("btn_menu")) {
                    GamepadSmallButton(
                        label = "☰ Menu",
                        index = 9,
                        scale = nodeScale("btn_menu", sysScale),
                        opacity = nodeOpacity("btn_menu"),
                        widthScale = menuBehavior.widthScale,
                        heightScale = menuBehavior.heightScale,
                        pressMode = menuBehavior.pressMode,
                        turboHz = menuBehavior.turboHz,
                        isEditMode = isEditPositionMode
                    ) { sendButtonEvent(9, it, nodeId = "btn_menu") }
                }
            }
            // Mỏ neo bố cục cho nút Cài đặt tay cầm (luôn vẽ nổi trên cùng)
            Spacer(
                modifier = Modifier
                    .size(width = 38.dp, height = 30.dp)
                    .trackNodeBounds("all")
            )
        }

        val renderLeftStick: @Composable (Float) -> Unit = { stickBaseScale ->
            if ("left_stick" !in hiddenButtons) {
                val leftStickScale = nodeScale("left_stick", stickBaseScale)
                val leftStickBehavior = nodeBehavior("left_stick")
                val leftStickRect = nodeBoundsMap["left_stick"]
                val effectiveLeftSprintDist = remember(
                    leftStickBehavior.sprintTriggerDistance,
                    leftStickRect,
                    leftStickScale,
                    density
                ) {
                    val configured = leftStickBehavior.sprintTriggerDistance
                        .coerceIn(MIN_SPRINT_TRIGGER_DISTANCE, MAX_SPRINT_TRIGGER_DISTANCE)
                    if (leftStickRect != null && leftStickRect.height > 10f) {
                        val maxRad = (leftStickRect.height * (44f / 122f)).coerceAtLeast(24f)
                        val barHalfH = with(density) { (24.dp * leftStickScale).coerceIn(20.dp, 30.dp).toPx() } / 2f
                        val topSafe = with(density) { 10.dp.toPx() } + barHalfH
                        val maxReachable = ((leftStickRect.center.y - topSafe) / maxRad).coerceAtLeast(1.15f)
                        configured.coerceAtMost(maxReachable)
                    } else {
                        configured
                    }
                }
                Box(modifier = Modifier.draggableGamepadNode("left_stick")) {
                    VirtualAnalogStick(
                        opacity = nodeOpacity("left_stick"),
                        scale = leftStickScale,
                        innerDeadzone = config.leftStickInnerDeadzone,
                        outerDeadzone = config.leftStickOuterDeadzone,
                        sensitivity = config.leftStickSensitivity,
                        responseCurve = config.leftStickCurve,
                        label = "L",
                        enableAutoSprintL3 = config.gamepadSprintLockEnabled,
                        sprintTriggerDistance = effectiveLeftSprintDist,
                        isEditMode = isEditPositionMode,
                        onSprintStateChange = { sprinting ->
                            sendButtonEvent(10, sprinting, nodeId = "left_stick")
                        },
                        onTouchVisualStateChange = { touching, sprinting, progress ->
                            leftStickIsTouching = touching
                            leftStickIsAutoSprinting = sprinting
                            leftStickUpProgress = progress
                        },
                        onMove = { x, y ->
                            sendStickAxesPair(0, x, 1, y)
                        }
                    )
                }
            }
        }

        val renderDpad: @Composable (Float) -> Unit = { padBaseScale ->
            if (!dpadSplitMode) {
                if ("dpad" !in hiddenButtons) {
                    Box(modifier = Modifier.draggableGamepadNode("dpad")) {
                        VirtualDpadCross(
                            opacity = nodeOpacity("dpad"),
                            scale = nodeScale("dpad", padBaseScale),
                            isEditMode = isEditPositionMode,
                            onButton = { index, pressed -> sendButtonEvent(index, pressed, nodeId = "dpad") }
                        )
                    }
                }
            } else {
                val geom = computeSplitDpadGeom(padBaseScale)
                Box(modifier = Modifier.size(width = geom.boxWidthDp.dp, height = geom.boxHeightDp.dp)) {
                    if ("dpad_up" !in hiddenButtons) {
                        val b = nodeBehavior("dpad_up")
                        Box(
                            modifier = Modifier
                                .offset(x = geom.topPos.first.dp, y = geom.topPos.second.dp)
                                .draggableGamepadNode("dpad_up")
                        ) {
                            StandaloneDpadButton(
                                symbol = "▲",
                                buttonIndex = 12,
                                scale = nodeScale("dpad_up", padBaseScale),
                                opacity = nodeOpacity("dpad_up"),
                                widthScale = b.widthScale,
                                heightScale = b.heightScale,
                                pressMode = b.pressMode,
                                turboHz = b.turboHz,
                                isEditMode = isEditPositionMode,
                                onButton = { sendButtonEvent(12, it, nodeId = "dpad_up") }
                            )
                        }
                    }
                    if ("dpad_down" !in hiddenButtons) {
                        val b = nodeBehavior("dpad_down")
                        Box(
                            modifier = Modifier
                                .offset(x = geom.bottomPos.first.dp, y = geom.bottomPos.second.dp)
                                .draggableGamepadNode("dpad_down")
                        ) {
                            StandaloneDpadButton(
                                symbol = "▼",
                                buttonIndex = 13,
                                scale = nodeScale("dpad_down", padBaseScale),
                                opacity = nodeOpacity("dpad_down"),
                                widthScale = b.widthScale,
                                heightScale = b.heightScale,
                                pressMode = b.pressMode,
                                turboHz = b.turboHz,
                                isEditMode = isEditPositionMode,
                                onButton = { sendButtonEvent(13, it, nodeId = "dpad_down") }
                            )
                        }
                    }
                    if ("dpad_left" !in hiddenButtons) {
                        val b = nodeBehavior("dpad_left")
                        Box(
                            modifier = Modifier
                                .offset(x = geom.leftPos.first.dp, y = geom.leftPos.second.dp)
                                .draggableGamepadNode("dpad_left")
                        ) {
                            StandaloneDpadButton(
                                symbol = "◀",
                                buttonIndex = 14,
                                scale = nodeScale("dpad_left", padBaseScale),
                                opacity = nodeOpacity("dpad_left"),
                                widthScale = b.widthScale,
                                heightScale = b.heightScale,
                                pressMode = b.pressMode,
                                turboHz = b.turboHz,
                                isEditMode = isEditPositionMode,
                                onButton = { sendButtonEvent(14, it, nodeId = "dpad_left") }
                            )
                        }
                    }
                    if ("dpad_right" !in hiddenButtons) {
                        val b = nodeBehavior("dpad_right")
                        Box(
                            modifier = Modifier
                                .offset(x = geom.rightPos.first.dp, y = geom.rightPos.second.dp)
                                .draggableGamepadNode("dpad_right")
                        ) {
                            StandaloneDpadButton(
                                symbol = "▶",
                                buttonIndex = 15,
                                scale = nodeScale("dpad_right", padBaseScale),
                                opacity = nodeOpacity("dpad_right"),
                                widthScale = b.widthScale,
                                heightScale = b.heightScale,
                                pressMode = b.pressMode,
                                turboHz = b.turboHz,
                                isEditMode = isEditPositionMode,
                                onButton = { sendButtonEvent(15, it, nodeId = "dpad_right") }
                            )
                        }
                    }
                }
            }
        }

        val renderRightStick: @Composable (Float) -> Unit = { stickBaseScale ->
            if ("right_stick" !in hiddenButtons) {
                Box(modifier = Modifier.draggableGamepadNode("right_stick")) {
                    VirtualAnalogStick(
                        opacity = nodeOpacity("right_stick", effectiveOpacity * 0.92f),
                        scale = nodeScale("right_stick", stickBaseScale),
                        innerDeadzone = config.rightStickInnerDeadzone,
                        outerDeadzone = config.rightStickOuterDeadzone,
                        sensitivity = config.rightStickSensitivity,
                        responseCurve = config.rightStickCurve,
                        label = "R",
                        enableAutoSprintL3 = false,
                        isEditMode = isEditPositionMode,
                        onSprintStateChange = {},
                        onMove = { x, y ->
                            sendStickAxesPair(2, x, 3, y)
                        }
                    )
                }
            }
        }

        val renderAbxy: @Composable (Float) -> Unit = { padBaseScale ->
            if (!abxySplitMode) {
                if ("abxy" !in hiddenButtons) {
                    Box(modifier = Modifier.draggableGamepadNode("abxy")) {
                        VirtualAbxyPad(
                            opacity = nodeOpacity("abxy"),
                            scale = nodeScale("abxy", padBaseScale),
                            isEditMode = isEditPositionMode,
                            onButton = { index, pressed ->
                                sendButtonEvent(index, pressed, nodeId = "abxy")
                            }
                        )
                    }
                }
            } else {
                val geom = computeSplitAbxyGeom(padBaseScale)
                Box(modifier = Modifier.size(width = geom.boxWidthDp.dp, height = geom.boxHeightDp.dp)) {
                    if ("btn_y" !in hiddenButtons) {
                        val b = nodeBehavior("btn_y")
                        Box(
                            modifier = Modifier
                                .offset(x = geom.topPos.first.dp, y = geom.topPos.second.dp)
                                .draggableGamepadNode("btn_y")
                        ) {
                            StandaloneAbxyButton(
                                label = "Y",
                                accentColor = PadYColor,
                                buttonIndex = 3,
                                scale = nodeScale("btn_y", padBaseScale),
                                opacity = nodeOpacity("btn_y"),
                                widthScale = b.widthScale,
                                heightScale = b.heightScale,
                                pressMode = b.pressMode,
                                turboHz = b.turboHz,
                                isEditMode = isEditPositionMode,
                                onButton = { sendButtonEvent(3, it, nodeId = "btn_y") }
                            )
                        }
                    }
                    if ("btn_a" !in hiddenButtons) {
                        val b = nodeBehavior("btn_a")
                        Box(
                            modifier = Modifier
                                .offset(x = geom.bottomPos.first.dp, y = geom.bottomPos.second.dp)
                                .draggableGamepadNode("btn_a")
                        ) {
                            StandaloneAbxyButton(
                                label = "A",
                                accentColor = PadAColor,
                                buttonIndex = 0,
                                scale = nodeScale("btn_a", padBaseScale),
                                opacity = nodeOpacity("btn_a"),
                                widthScale = b.widthScale,
                                heightScale = b.heightScale,
                                pressMode = b.pressMode,
                                turboHz = b.turboHz,
                                isEditMode = isEditPositionMode,
                                onButton = { sendButtonEvent(0, it, nodeId = "btn_a") }
                            )
                        }
                    }
                    if ("btn_x" !in hiddenButtons) {
                        val b = nodeBehavior("btn_x")
                        Box(
                            modifier = Modifier
                                .offset(x = geom.leftPos.first.dp, y = geom.leftPos.second.dp)
                                .draggableGamepadNode("btn_x")
                        ) {
                            StandaloneAbxyButton(
                                label = "X",
                                accentColor = PadXColor,
                                buttonIndex = 2,
                                scale = nodeScale("btn_x", padBaseScale),
                                opacity = nodeOpacity("btn_x"),
                                widthScale = b.widthScale,
                                heightScale = b.heightScale,
                                pressMode = b.pressMode,
                                turboHz = b.turboHz,
                                isEditMode = isEditPositionMode,
                                onButton = { sendButtonEvent(2, it, nodeId = "btn_x") }
                            )
                        }
                    }
                    if ("btn_b" !in hiddenButtons) {
                        val b = nodeBehavior("btn_b")
                        Box(
                            modifier = Modifier
                                .offset(x = geom.rightPos.first.dp, y = geom.rightPos.second.dp)
                                .draggableGamepadNode("btn_b")
                        ) {
                            StandaloneAbxyButton(
                                label = "B",
                                accentColor = PadBColor,
                                buttonIndex = 1,
                                scale = nodeScale("btn_b", padBaseScale),
                                opacity = nodeOpacity("btn_b"),
                                widthScale = b.widthScale,
                                heightScale = b.heightScale,
                                pressMode = b.pressMode,
                                turboHz = b.turboHz,
                                isEditMode = isEditPositionMode,
                                onButton = { sendButtonEvent(1, it, nodeId = "btn_b") }
                            )
                        }
                    }
                }
            }
        }

        if (isPortraitViewport) {
            // Bố cục màn hình dọc riêng: chừa trống hoàn toàn nửa trên cho hình game 16:9 & nút Xbox góc trên,
            // xếp gọn toàn bộ tay cầm ở nửa dưới theo dạng máy cầm tay, chống đè nút tuyệt đối.
            val portraitTriggerScale = if (effectiveFingerCount.fingers >= 3) {
                (portraitShoulderScale * 1.05f).coerceAtMost(1.02f)
            } else {
                portraitShoulderScale
            }
            val portraitDeckRowGap = if (viewportHeightDp > 0.dp && viewportHeightDp < 680.dp) 5.dp else 8.dp
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(portraitDeckRowGap)
            ) {
                // Hàng 1: Thanh hệ thống gọn (View, Ravno Guide, Menu, Cài đặt) ngay dưới khung hình game
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    renderSystemBar(portraitSystemScale)
                }

                // Hàng phụ: Nút phím tắt thêm (nếu có — ví dụ bố cục 2/3/4 ngón hoặc nút người dùng tự tạo)
                if (customButtonsList.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        customButtonsList.forEach { customDef ->
                            val customBehavior = nodeBehavior(customDef.id)
                            Box(modifier = Modifier.draggableGamepadNode(customDef.id)) {
                                CustomVirtualGamepadButton(
                                    badge = customDef.resolvedBadge(),
                                    isRound = customDef.isRound,
                                    scale = nodeScale(customDef.id, portraitShoulderScale),
                                    opacity = nodeOpacity(customDef.id),
                                    widthScale = customBehavior.widthScale,
                                    heightScale = customBehavior.heightScale,
                                    pressMode = customBehavior.pressMode,
                                    turboHz = customBehavior.turboHz,
                                    isEditMode = isEditPositionMode,
                                    onStateChange = { pressed ->
                                        sendCustomButtonEvent(customDef, pressed)
                                    }
                                )
                            }
                        }
                    }
                }

                // Hàng 2: Cò vai & L3/R3 trải ngang không va chạm
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        renderLt(portraitTriggerScale)
                        renderLb(portraitShoulderScale)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        renderL3(portraitShoulderScale)
                        renderR3(portraitShoulderScale)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        renderRb(portraitShoulderScale)
                        renderRt(portraitTriggerScale)
                    }
                }

                // Hàng 3: Tầng trên — Cần trái L (hoặc D-Pad ưu tiên cho Đối kháng) & cụm ABXY tách 2 bên mép
                val isPortraitFighting = effectiveGenre == DetectedGameGenre.FIGHTING
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isPortraitFighting) {
                        renderDpad(effectiveScale)
                    } else {
                        renderLeftStick(effectiveScale)
                    }
                    renderAbxy(effectiveScale)
                }

                // Hàng 4: Tầng dưới — D-Pad (hoặc Cần L với Đối kháng) & Cần phải R tách thoáng ở phía trong
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isPortraitFighting) {
                        renderLeftStick(effectiveScale)
                    } else {
                        renderDpad(effectiveScale)
                    }
                    renderRightStick(rightStickBaseScale)
                }
            }
        } else {
            // Bố cục màn hình ngang: tối ưu theo ma trận 13 thể loại × 2/3/4 ngón
            val landscapeShoulderBase = minOf(effectiveScale.coerceIn(0.78f, 1.32f), (landscapeTopBarScale * 1.26f).coerceIn(0.90f, 1.32f))
            val landscapeSystemBase = minOf(1.0f, landscapeTopBarScale)

            // Top Shoulder Triggers & L3/R3 Individual Draggable Buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    renderLt(landscapeShoulderBase)
                    renderLb(landscapeShoulderBase)
                    renderL3(landscapeShoulderBase)
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    renderR3(landscapeShoulderBase)
                    renderRb(landscapeShoulderBase)
                    renderRt(landscapeShoulderBase)
                }
            }

            // Center Top System Bar: View, Ravno Guide, Menu + Tune ⚙ Icon Anchor
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                renderSystemBar(landscapeSystemBase)
            }

            // Left Controls: Left Analog Stick & D-Pad
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                renderLeftStick(effectiveScale)
                renderDpad(effectiveScale)
            }

            // Right Controls: Right Analog Stick & ABXY
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                renderRightStick(rightStickBaseScale)
                renderAbxy(effectiveScale)
            }

            // Unlimited User-Created & Finger-Profile Custom Buttons
            customButtonsList.forEach { customDef ->
                val customBehavior = nodeBehavior(customDef.id)
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .draggableGamepadNode(customDef.id)
                ) {
                    CustomVirtualGamepadButton(
                        badge = customDef.resolvedBadge(),
                        isRound = customDef.isRound,
                        scale = nodeScale(customDef.id),
                        opacity = nodeOpacity(customDef.id),
                        widthScale = customBehavior.widthScale,
                        heightScale = customBehavior.heightScale,
                        pressMode = customBehavior.pressMode,
                        turboHz = customBehavior.turboHz,
                        isEditMode = isEditPositionMode,
                        onStateChange = { pressed ->
                            sendCustomButtonEvent(customDef, pressed)
                        }
                    )
                }
            }
        }

        // Thanh kích hoạt chạy nhanh L3 nổi phía trên cần trái L (nằm dưới thanh công cụ sửa để không che nút Xong)
        val leftStickOverlayRect = nodeBoundsMap["left_stick"]
        if ("left_stick" !in hiddenButtons &&
            config.gamepadSprintLockEnabled &&
            leftStickOverlayRect != null &&
            leftStickOverlayRect.height > 10f &&
            rootSizePx.width > 0 &&
            rootSizePx.height > 0
        ) {
            val leftBehavior = nodeBehavior("left_stick")
            val isLeftSelectedInEdit = isEditPositionMode &&
                (selectedButtonId == "left_stick" || activePopoverNodeId == "left_stick")
            FloatingL3SprintZoneOverlay(
                stickRect = leftStickOverlayRect,
                rootWidthPx = rootSizePx.width,
                rootHeightPx = rootSizePx.height,
                scale = nodeScale("left_stick"),
                opacity = nodeOpacity("left_stick"),
                sprintTriggerDistance = leftBehavior.sprintTriggerDistance,
                isEditMode = isEditPositionMode,
                isStickSelected = isLeftSelectedInEdit,
                isPositionLocked = isPositionLocked,
                isStickTouching = leftStickIsTouching,
                isAutoSprinting = leftStickIsAutoSprinting,
                upProgress = leftStickUpProgress,
                barContentDescription = stringResource(R.string.gamepad_l3_bar_cd),
                onSelectStick = {
                    if (selectedButtonId != "left_stick") {
                        vibrate("left_stick")
                    }
                    selectedButtonId = "left_stick"
                },
                onDistanceChange = { nextDist ->
                    val cur = nodeBehavior("left_stick")
                    customButtonBehaviors["left_stick"] = cur.copy(
                        sprintTriggerDistance = nextDist.coerceIn(
                            MIN_SPRINT_TRIGGER_DISTANCE,
                            MAX_SPRINT_TRIGGER_DISTANCE
                        )
                    )
                },
                onDistanceDragFinished = {
                    saveButtonBehaviors()
                }
            )
        }

        // Compact Edit Mode Toolbar (.edit-bar: hint, + Thêm nút, # Lưới, Khóa vị trí, ✓ Xong)
        if (isEditPositionMode) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = if (isPortraitViewport) 14.dp else 52.dp, start = 12.dp, end = 12.dp)
                    .widthIn(max = 420.dp)
                    .testTag("virtual_gamepad_edit_toolbar"),
                shape = RoundedCornerShape(16.dp),
                color = HudPanelBg,
                border = BorderStroke(1.dp, HudLine),
                shadowElevation = 0.dp
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = config.tr(
                            "Kéo để di chuyển · nhấn đúp để chỉnh riêng",
                            "Drag to move · double-tap to customize"
                        ),
                        color = HudDialogBody,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val hiddenCount = hiddenButtons.size
                        HudButton(
                            text = if (hiddenCount > 0) {
                                config.tr("＋ Thêm nút ($hiddenCount)", "＋ Add ($hiddenCount)")
                            } else {
                                config.tr("＋ Thêm nút", "＋ Buttons")
                            },
                            onClick = {
                                vibrate()
                                showAddButtonModal = !showAddButtonModal
                                if (showAddButtonModal) activePopoverNodeId = null
                            },
                            minHeight = 34.dp,
                            fontSize = 11.5.sp,
                            containerOverride = if (showAddButtonModal) HudSelBg else HudSurface2,
                            contentOverride = if (showAddButtonModal) HudAccent else HudInk,
                            modifier = Modifier.testTag("virtual_gamepad_add_button")
                        )

                        HudButton(
                            text = config.tr("# Lưới", "# Grid"),
                            onClick = {
                                vibrate()
                                showEditGrid = !showEditGrid
                            },
                            minHeight = 34.dp,
                            fontSize = 11.5.sp,
                            containerOverride = if (showEditGrid) HudSelBg else HudSurface2,
                            contentOverride = if (showEditGrid) HudAccent else HudMuted,
                            modifier = Modifier.testTag("virtual_gamepad_grid_toggle")
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { isPositionLocked = !isPositionLocked }
                                .padding(horizontal = 4.dp)
                        ) {
                            Text(
                                text = config.tr("Khóa vị trí", "Lock"),
                                color = HudInk,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            HudSwitch(
                                checked = isPositionLocked,
                                onCheckedChange = { isPositionLocked = it },
                                contentDescription = config.tr("Khóa vị trí", "Lock Position")
                            )
                        }

                        HudButton(
                            text = config.tr("✓ Xong", "✓ Done"),
                            onClick = {
                                vibrate()
                                saveCustomOffsets()
                                saveButtonBehaviors()
                                isEditPositionMode = false
                                showAddButtonModal = false
                                activePopoverNodeId = null
                                selectedButtonId = null
                            },
                            style = HudButtonStyle.MAIN,
                            minHeight = 34.dp,
                            fontSize = 11.5.sp
                        )
                    }
                }
            }
        }

        // Bottom Toast Hint in Edit Mode (.toast) when no popover/modal is open
        if (isEditPositionMode && activePopoverNodeId == null && !showAddButtonModal) {
            val editHintText = if (selectedButtonId == "left_stick" && config.gamepadSprintLockEnabled) {
                stringResource(R.string.gamepad_l3_bar_drag_hint)
            } else {
                config.tr(
                    "Nhấn đúp một nút để chỉnh riêng nút đó",
                    "Double-tap any button to customize it"
                )
            }
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 44.dp, start = 16.dp, end = 16.dp),
                shape = RoundedCornerShape(12.dp),
                color = HudPanelBg,
                border = BorderStroke(1.dp, HudLine),
                shadowElevation = 0.dp
            ) {
                Text(
                    text = editHintText,
                    color = HudMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // Modal Drawer to Add / Restore or Hide Any Button + Add Unlimited Blank Custom Buttons
        if (showAddButtonModal) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(PopupColors.Scrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { showAddButtonModal = false },
                contentAlignment = Alignment.Center
            ) {
                AddOrManageButtonsModal(
                    config = config,
                    hiddenButtons = hiddenButtons,
                    customButtons = customButtonsList,
                    abxySplitMode = abxySplitMode,
                    dpadSplitMode = dpadSplitMode,
                    onAddBlankCustomButton = {
                        vibrate()
                        addBlankCustomButton()
                    },
                    onSelectCustomButton = { customId ->
                        vibrate(customId)
                        showAddButtonModal = false
                        selectedButtonId = customId
                        activePopoverNodeId = customId
                    },
                    onDeleteCustomButton = { customId ->
                        vibrate(customId, stronger = true)
                        removeCustomButton(customId)
                    },
                    onToggleButtonVisibility = { nodeId ->
                        vibrate(nodeId)
                        if (nodeId in hiddenButtons) {
                            restoreButton(nodeId)
                        } else {
                            deleteButton(nodeId)
                        }
                    },
                    onRestoreAll = {
                        vibrate()
                        SettingsRepository.updateGamepadHiddenButtons("", normGameKey)
                    },
                    onClose = { showAddButtonModal = false },
                    modifier = Modifier
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                )
            }
        }

        // Floating Contextual Popover (.pop) anchored beside double-tapped node or ⚙ icon
        val popNodeId = activePopoverNodeId
        if (popNodeId != null) {
            val anchorRect = nodeBoundsMap[popNodeId]
            val viewportWDp = with(density) { rootSizePx.width.coerceAtLeast(1).toDp() }
            val viewportHDp = with(density) { rootSizePx.height.coerceAtLeast(1).toDp() }
            val isWideViewport = viewportWDp > viewportHDp
            val popWidthDp = if (isWideViewport) {
                (viewportWDp * 0.44f).coerceIn(264.dp, 352.dp)
            } else {
                (viewportWDp - 20.dp).coerceIn(248.dp, 344.dp)
            }
            val popMaxHeightDp = (viewportHDp * 0.82f).coerceIn(240.dp, 470.dp)
            val popWidthPx = with(density) { popWidthDp.toPx() }
            val popMaxHeightPx = with(density) { popMaxHeightDp.toPx() }
            val marginPx = with(density) { 10.dp.toPx() }
            val viewportW = rootSizePx.width.toFloat().coerceAtLeast(popWidthPx + marginPx * 2f)
            val viewportH = rootSizePx.height.toFloat().coerceAtLeast(popMaxHeightPx + marginPx * 2f)

            val tuneAnchorRect = nodeBoundsMap["all"]
            val (popX, popY) = remember(popNodeId, anchorRect, tuneAnchorRect, viewportW, viewportH, popWidthPx, popMaxHeightPx, isPortraitViewport) {
                if (anchorRect == null) {
                    ((viewportW - popWidthPx) / 2f).roundToInt() to ((viewportH - popMaxHeightPx) / 2f).roundToInt()
                } else if (popNodeId == "all") {
                    val cx = anchorRect.center.x - popWidthPx / 2f
                    val clampedX = cx.coerceIn(marginPx, (viewportW - popWidthPx - marginPx).coerceAtLeast(marginPx))
                    val rawY = if (isPortraitViewport) {
                        (viewportH - popMaxHeightPx) * 0.28f
                    } else {
                        anchorRect.bottom + marginPx
                    }
                    val clampedY = rawY.coerceIn(marginPx, (viewportH - popMaxHeightPx - marginPx).coerceAtLeast(marginPx))
                    clampedX.roundToInt() to clampedY.roundToInt()
                } else {
                    var x = anchorRect.right + marginPx
                    if (x + popWidthPx > viewportW - marginPx) {
                        x = anchorRect.left - popWidthPx - marginPx
                    }
                    if (x < marginPx) {
                        x = anchorRect.center.x - popWidthPx / 2f
                    }
                    val clampedX = x.coerceIn(marginPx, (viewportW - popWidthPx - marginPx).coerceAtLeast(marginPx))
                    val rawY = anchorRect.top - marginPx
                    var clampedY = rawY.coerceIn(marginPx, (viewportH - popMaxHeightPx - marginPx).coerceAtLeast(marginPx))
                    if (tuneAnchorRect != null) {
                        val overlapsTuneX = clampedX < tuneAnchorRect.right + 4f && (clampedX + popWidthPx) > tuneAnchorRect.left - 4f
                        val overlapsTuneY = clampedY < tuneAnchorRect.bottom + 4f && (clampedY + popMaxHeightPx) > tuneAnchorRect.top - 4f
                        if (overlapsTuneX && overlapsTuneY) {
                            val shiftedY = tuneAnchorRect.bottom + marginPx
                            if (shiftedY + 120f <= viewportH - marginPx) {
                                clampedY = shiftedY.coerceIn(marginPx, (viewportH - popMaxHeightPx - marginPx).coerceAtLeast(marginPx))
                            }
                        }
                    }
                    clampedX.roundToInt() to clampedY.roundToInt()
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { activePopoverNodeId = null }
            ) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(popX, popY) }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                ) {
                    val activeCustomDef = customButtonsList.firstOrNull { it.id == popNodeId }
                    GamepadNodePopover(
                        modifier = Modifier
                            .width(popWidthDp)
                            .heightIn(max = popMaxHeightDp),
                        nodeId = popNodeId,
                        config = config,
                        isEditPositionMode = isEditPositionMode,
                        hasActiveGameKey = normGameKey.isNotEmpty(),
                        hasPerGameCustomLayout = perGameLayout != null,
                        gameDisplayName = gameDisplayName,
                        activeAutoProfile = activeAutoProfile,
                        effectivePreset = effectivePreset,
                        effectiveLayoutMode = effectiveLayoutMode,
                        effectiveGenreSizeTier = effectiveGenreSizeTier,
                        effectiveGenre = effectiveGenre,
                        autoDetectedGenre = autoDetectedGenre,
                        isManualGenreOverride = manualGenreOverride != null,
                        effectiveFingerCount = effectiveFingerCount,
                        isPerGameFingerOverride = perGameFingerOverride != null,
                        isScaleAutoClamped = isScaleAutoClamped,
                        nodeOffset = resolveNodeOffsetPx(popNodeId),
                        nodeScaleMult = customButtonScales[popNodeId] ?: 1.0f,
                        nodeOpacity = nodeOpacity(popNodeId),
                        nodeHaptic = nodeHaptic(popNodeId),
                        nodeBehavior = nodeBehavior(popNodeId),
                        customButtonDef = activeCustomDef,
                        abxySplitMode = abxySplitMode,
                        dpadSplitMode = dpadSplitMode,
                        onSelectLayoutMode = { chosenMode ->
                            vibrate()
                            releaseAllVirtualInputs()
                            SettingsRepository.setPerGameLayoutMode(normGameKey.ifEmpty { null }, chosenMode)
                        },
                        onSelectGenreSizeTier = { chosenTier ->
                            vibrate()
                            SettingsRepository.setPerGameGenreSizeTier(normGameKey.ifEmpty { null }, chosenTier)
                        },
                        onSelectPreset = { preset ->
                            vibrate()
                            releaseAllVirtualInputs()
                            SettingsRepository.updateGamepadLayoutPreset(
                                preset = preset,
                                gameKey = normGameKey.ifEmpty { null },
                                forPortrait = isPortraitViewport,
                                fingerCount = effectiveFingerCount
                            )
                        },
                        onSelectGenreOverride = { chosenGenre ->
                            vibrate()
                            releaseAllVirtualInputs()
                            if (normGameKey.isNotEmpty()) {
                                SettingsRepository.setPerGameGenreOverride(normGameKey, chosenGenre?.name)
                                if (effectiveLayoutMode == GamepadLayoutMode.AUTO_BY_GAME && perGameLayout != null) {
                                    SettingsRepository.useGlobalLayoutForGame(normGameKey)
                                }
                            }
                        },
                        onSelectFingerCount = { chosenFingers, applyToGameOnly ->
                            vibrate()
                            releaseAllVirtualInputs()
                            if (applyToGameOnly && normGameKey.isNotEmpty()) {
                                SettingsRepository.setPerGameFingerCount(normGameKey, chosenFingers)
                            } else {
                                SettingsRepository.setFingerCountForGenre(effectiveGenre.name, chosenFingers)
                                if (normGameKey.isNotEmpty() && perGameFingerOverride != null) {
                                    SettingsRepository.setPerGameFingerCount(normGameKey, null)
                                }
                            }
                            when (effectiveLayoutMode) {
                                GamepadLayoutMode.AUTO_BY_GAME -> {
                                    if (normGameKey.isNotEmpty() && perGameLayout != null) {
                                        SettingsRepository.useGlobalLayoutForGame(normGameKey)
                                    }
                                }
                                GamepadLayoutMode.GLOBAL -> {
                                    SettingsRepository.updateGamepadLayoutPreset(
                                        preset = config.gamepadLayoutPreset,
                                        gameKey = null,
                                        forPortrait = isPortraitViewport,
                                        fingerCount = chosenFingers
                                    )
                                }
                                GamepadLayoutMode.PER_GAME -> {
                                    if (normGameKey.isNotEmpty()) {
                                        SettingsRepository.updateGamepadLayoutPreset(
                                            preset = effectivePreset,
                                            gameKey = normGameKey,
                                            forPortrait = isPortraitViewport,
                                            fingerCount = chosenFingers
                                        )
                                    }
                                }
                            }
                        },
                        onToggleFingerScope = { useGameOnly ->
                            vibrate()
                            if (normGameKey.isNotEmpty()) {
                                if (useGameOnly) {
                                    SettingsRepository.setPerGameFingerCount(normGameKey, effectiveFingerCount)
                                } else {
                                    SettingsRepository.setPerGameFingerCount(normGameKey, null)
                                }
                            }
                        },
                        onScaleChange = { setButtonScale(popNodeId, it) },
                        onOpacityChange = { setButtonOpacity(popNodeId, it) },
                        onHapticChange = {
                            vibrateWithLevel(it)
                            setButtonHaptic(popNodeId, it)
                        },
                        onBehaviorChange = { nextBehavior ->
                            setButtonBehavior(popNodeId, nextBehavior)
                        },
                        onCustomButtonDefChange = { nextCustomDef ->
                            updateCustomButtonDef(nextCustomDef)
                        },
                        onNudge = { dx, dy ->
                            vibrate(popNodeId)
                            applyNodeOffsetDeltaPx(popNodeId, dx, dy)
                            saveCustomOffsets()
                        },
                        onHideOrDeleteNode = {
                            vibrate(popNodeId, stronger = true)
                            deleteButton(popNodeId)
                            if (selectedButtonId == popNodeId) selectedButtonId = null
                            activePopoverNodeId = null
                        },
                        onResetNode = {
                            vibrate(popNodeId)
                            resetSingleButton(popNodeId)
                        },
                        onToggleAbxySplit = {
                            vibrate(popNodeId)
                            val nextSplit = !abxySplitMode
                            val childIds = listOf("btn_a", "btn_b", "btn_x", "btn_y")
                            if (nextSplit) {
                                customButtonOpacities["abxy"]?.let { clusterOp ->
                                    childIds.forEach { cid ->
                                        if (!customButtonOpacities.containsKey(cid)) {
                                            customButtonOpacities[cid] = clusterOp
                                        }
                                    }
                                    saveButtonOpacities()
                                }
                                customButtonHaptics["abxy"]?.let { clusterHap ->
                                    childIds.forEach { cid ->
                                        if (!customButtonHaptics.containsKey(cid)) {
                                            customButtonHaptics[cid] = clusterHap
                                        }
                                    }
                                    saveButtonHaptics()
                                }
                            } else {
                                if (!customButtonOpacities.containsKey("abxy")) {
                                    childIds.firstNotNullOfOrNull { customButtonOpacities[it] }?.let { op ->
                                        customButtonOpacities["abxy"] = op
                                        saveButtonOpacities()
                                    }
                                }
                                if (!customButtonHaptics.containsKey("abxy")) {
                                    childIds.firstNotNullOfOrNull { customButtonHaptics[it] }?.let { hap ->
                                        customButtonHaptics["abxy"] = hap
                                        saveButtonHaptics()
                                    }
                                }
                            }
                            ensureAutoSeedBeforeEdit()
                            SettingsRepository.updateGamepadAbxySplitMode(nextSplit, normGameKey)
                            val nextId = if (nextSplit) "btn_a" else "abxy"
                            selectedButtonId = nextId
                            activePopoverNodeId = nextId
                        },
                        onToggleDpadSplit = {
                            vibrate(popNodeId)
                            val nextSplit = !dpadSplitMode
                            val childIds = listOf("dpad_up", "dpad_down", "dpad_left", "dpad_right")
                            if (nextSplit) {
                                customButtonOpacities["dpad"]?.let { clusterOp ->
                                    childIds.forEach { cid ->
                                        if (!customButtonOpacities.containsKey(cid)) {
                                            customButtonOpacities[cid] = clusterOp
                                        }
                                    }
                                    saveButtonOpacities()
                                }
                                customButtonHaptics["dpad"]?.let { clusterHap ->
                                    childIds.forEach { cid ->
                                        if (!customButtonHaptics.containsKey(cid)) {
                                            customButtonHaptics[cid] = clusterHap
                                        }
                                    }
                                    saveButtonHaptics()
                                }
                            } else {
                                if (!customButtonOpacities.containsKey("dpad")) {
                                    childIds.firstNotNullOfOrNull { customButtonOpacities[it] }?.let { op ->
                                        customButtonOpacities["dpad"] = op
                                        saveButtonOpacities()
                                    }
                                }
                                if (!customButtonHaptics.containsKey("dpad")) {
                                    childIds.firstNotNullOfOrNull { customButtonHaptics[it] }?.let { hap ->
                                        customButtonHaptics["dpad"] = hap
                                        saveButtonHaptics()
                                    }
                                }
                            }
                            ensureAutoSeedBeforeEdit()
                            SettingsRepository.updateGamepadDpadSplitMode(nextSplit, normGameKey)
                            val nextId = if (nextSplit) "dpad_up" else "dpad"
                            selectedButtonId = nextId
                            activePopoverNodeId = nextId
                        },
                        onEnterEditMode = {
                            vibrate()
                            isEditPositionMode = !isEditPositionMode
                            if (!isEditPositionMode) {
                                showAddButtonModal = false
                                selectedButtonId = null
                            }
                            activePopoverNodeId = null
                        },
                        onUseGlobalLayout = {
                            vibrate()
                            switchCurrentGameToGlobalLayout()
                        },
                        onShowAll = {
                            vibrate()
                            ensureAutoSeedBeforeEdit()
                            SettingsRepository.updateGamepadHiddenButtons("", normGameKey)
                        },
                        onResetAll = {
                            vibrate()
                            resetAllCustomizations()
                            activePopoverNodeId = null
                        },
                        onClose = { activePopoverNodeId = null }
                    )
                }
            }
        }

        // Topmost Tune ⚙ Icon Button: always drawn above all buttons, sticks, clusters, edit bar, modals, and popovers
        val isAllOpen = activePopoverNodeId == "all"
        val tuneDesc = config.tr("Tinh chỉnh tay cầm ảo", "Virtual gamepad settings")
        val tuneRect = nodeBoundsMap["all"]
        var lastTuneOpenUptimeMs by remember { mutableStateOf(0L) }
        val tunePositionModifier = if (tuneRect != null) {
            Modifier.offset {
                IntOffset(tuneRect.left.roundToInt(), tuneRect.top.roundToInt())
            }
        } else {
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
        }

        Box(
            modifier = tunePositionModifier
                .zIndex(1000f)
                .size(width = 38.dp, height = 30.dp)
                .alpha(if (isEditPositionMode && !isAllOpen) 0.85f else 1f)
                .clip(RoundedCornerShape(10.dp))
                .background(if (isAllOpen) HudSelBg else PadBtnBg)
                .border(
                    1.dp,
                    if (isAllOpen) HudAccent else PadBtnBorder,
                    RoundedCornerShape(10.dp)
                )
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        var movedOutside = false
                        val slopPx = 14.dp.toPx()
                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach { ch ->
                                ch.consume()
                                if (ch.id == down.id && ch.pressed) {
                                    if (ch.position.x < -slopPx ||
                                        ch.position.x > size.width + slopPx ||
                                        ch.position.y < -slopPx ||
                                        ch.position.y > size.height + slopPx
                                    ) {
                                        movedOutside = true
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })

                        if (!movedOutside) {
                            val now = SystemClock.uptimeMillis()
                            vibrate()
                            if (activePopoverNodeId != "all") {
                                activePopoverNodeId = "all"
                                lastTuneOpenUptimeMs = now
                            } else if (now - lastTuneOpenUptimeMs >= 320L) {
                                activePopoverNodeId = null
                            }
                            showAddButtonModal = false
                        }
                    }
                }
                .semantics { contentDescription = tuneDesc }
                .testTag("virtual_gamepad_tune_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Tune,
                contentDescription = tuneDesc,
                tint = if (isAllOpen) HudAccent else PadBtnText,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
