package com.example.ui.components

import android.content.Context
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.view.InputDevice
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.example.R
import com.example.data.GameOptimizationProfile
import com.example.data.GameOptimizationRepository
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.RavnoColors
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.rememberXboxMotionEnabled

private val ProgressSmoothEasing = CubicBezierEasing(0.3f, 0.6f, 0.3f, 1f)

@Composable
fun InGameLoadingOverlay(
    isLoading: Boolean,
    progress: Float,
    targetServerName: String = "Korea",
    hasGamepad: Boolean = false,
    gameProfile: GameOptimizationProfile = GameOptimizationRepository.getProfileForUrl(""),
    gameTitleOverride: String? = null,
    @Suppress("UNUSED_PARAMETER") gameSubtitleOverride: String? = null,
    gameImageUrl: String? = null,
    portraitGameImageUrl: String? = null,
    @Suppress("UNUSED_PARAMETER") supportsNativeTouch: Boolean? = null,
    targetResolutionTag: String = "1080p",
    targetFps: Int = 60,
    realLatencyMs: Int? = null,
    lowEndDeviceMode: Boolean = false,
    onNavigateHome: () -> Unit = {},
    onSkip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val motionEnabled = rememberXboxMotionEnabled(lowEndDeviceMode = lowEndDeviceMode)

    AnimatedVisibility(
        visible = isLoading,
        enter = fadeIn(tween(if (motionEnabled) 150 else 0)),
        exit = fadeOut(tween(if (motionEnabled) 160 else 0)),
        modifier = modifier
    ) {
        val hubTitle = stringResource(R.string.loading_hub_title)

        val resolvedTitle = remember(gameTitleOverride, gameProfile.gameId, gameProfile.title, hubTitle) {
            gameTitleOverride?.takeIf { it.isNotBlank() }
                ?: gameProfile.title.takeIf { gameProfile.gameId != "generic" && it.isNotBlank() }
                ?: hubTitle
        }
        val resolvedLandscapeUrl = remember(gameImageUrl) {
            gameImageUrl?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
        }
        val resolvedPortraitUrl = remember(portraitGameImageUrl) {
            portraitGameImageUrl?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
        }

        val clampedProgress = progress.coerceIn(0.06f, 1f)
        val isNearlyReady = clampedProgress >= 0.85f
        val currentStep = when {
            clampedProgress < 0.28f -> 1
            clampedProgress < 0.58f -> 2
            clampedProgress < 0.85f -> 3
            else -> 4
        }

        val phaseStatusText = when (currentStep) {
            1 -> stringResource(R.string.loading_phase_connecting)
            2 -> stringResource(R.string.loading_phase_routing, targetServerName)
            3 -> stringResource(R.string.loading_phase_syncing, targetResolutionTag, targetFps)
            else -> stringResource(R.string.loading_phase_ready)
        }

        val hasExternalKbMouse = rememberHasExternalKeyboardOrMouse(enabled = isLoading)
        val controlLabel = when {
            hasGamepad || isPhysicalGamepadConnectedNow() -> stringResource(R.string.loading_ctrl_gamepad)
            hasExternalKbMouse -> stringResource(R.string.loading_ctrl_kb_mouse)
            else -> stringResource(R.string.loading_ctrl_touch)
        }
        val cleanServerLabel = remember(targetServerName) {
            stripLeadingEmojiFlags(targetServerName)
        }
        val metaInfoLine = remember(cleanServerLabel, realLatencyMs, controlLabel) {
            buildList {
                if (cleanServerLabel.isNotBlank()) add(cleanServerLabel)
                if (realLatencyMs != null && realLatencyMs > 0) add("$realLatencyMs ms")
                if (controlLabel.isNotBlank()) add(controlLabel)
            }.joinToString(" · ")
        }

        val highPingWarning = if (realLatencyMs != null && realLatencyMs >= 130) {
            "Ping ${realLatencyMs} ms · ${stringResource(R.string.loading_ping_high)}"
        } else {
            null
        }

        val skipFocusRequester = remember { FocusRequester() }
        val backFocusRequester = remember { FocusRequester() }

        GamepadSurfaceController(
            enabled = isLoading,
            defaultFocusRequester = skipFocusRequester,
            autoRequestDefaultFocus = true,
            onBackPress = onNavigateHome
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(RavnoColors.Bg)
                    .testTag("ingame_loading_overlay")
            ) {
                val density = LocalDensity.current
                val isTvUiMode = GamepadUiNavigation.keepFocusVisibleInTvMode
                val isLandscapeOrWide = isTvUiMode || (maxWidth > maxHeight)
                val viewportWidthPx = remember(maxWidth, density) {
                    with(density) { maxWidth.roundToPx().coerceAtLeast(360) }
                }
                val scope = remember(maxWidth, maxHeight, isTvUiMode, isLandscapeOrWide, density) {
                    AdaptivePopupScope(
                        winW = maxWidth,
                        winH = maxHeight,
                        isTvUiMode = isTvUiMode,
                        isGamepadDetected = GamepadUiNavigation.isGamepadModeActive,
                        useTwoColumnLayout = isLandscapeOrWide,
                        density = density
                    )
                }

                // Prefer landscape cover art for the 16:9 static cover box, fallback to portrait art
                val baseArtworkUrl = remember(resolvedLandscapeUrl, resolvedPortraitUrl) {
                    resolvedLandscapeUrl ?: resolvedPortraitUrl
                }
                val coverArtworkUrl = remember(baseArtworkUrl, viewportWidthPx, lowEndDeviceMode) {
                    baseArtworkUrl?.let { rawUrl ->
                        val targetWidthPx = if (lowEndDeviceMode) 720 else viewportWidthPx.coerceIn(720, 1280)
                        val targetQuality = if (lowEndDeviceMode) 80 else 86
                        upgradeMicrosoftStoreArtworkUrl(rawUrl, targetWidthPx, targetQuality)
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                ) {
                    // Top-left flat icon-only back button
                    BackIconButton(
                        scope = scope,
                        focusRequester = backFocusRequester,
                        nextFocusRequester = skipFocusRequester,
                        onClick = onNavigateHome,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(
                                start = scope.rDp(if (isLandscapeOrWide) 20f else 16f),
                                top = scope.rDp(if (isLandscapeOrWide) 16f else 14f)
                            )
                    )

                    val cardShape = RoundedCornerShape(scope.rDp(16f))
                    val outerPadH = scope.rDp(if (isLandscapeOrWide) 28f else 20f)
                    val cardPad = scope.rDp(if (isLandscapeOrWide) 20f else 18f)

                    if (isLandscapeOrWide) {
                        Surface(
                            shape = cardShape,
                            color = RavnoColors.Surface,
                            border = BorderStroke(1.dp, RavnoColors.Line),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = outerPadH, vertical = scope.rDp(16f))
                                .widthIn(max = 760.dp)
                                .fillMaxWidth(0.88f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(cardPad),
                                horizontalArrangement = Arrangement.spacedBy(scope.rDp(20f)),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StaticCoverArtFrame(
                                    artworkUrl = coverArtworkUrl,
                                    title = resolvedTitle,
                                    cornerRadius = scope.rDp(12f),
                                    modifier = Modifier
                                        .weight(0.46f)
                                        .aspectRatio(16f / 9f)
                                )
                                Column(
                                    modifier = Modifier.weight(0.54f),
                                    verticalArrangement = Arrangement.spacedBy(scope.rDp(12f))
                                ) {
                                    FlatLoadingDetailsBlock(
                                        scope = scope,
                                        title = resolvedTitle,
                                        progress = clampedProgress,
                                        statusText = phaseStatusText,
                                        metaInfoLine = metaInfoLine,
                                        isReady = isNearlyReady,
                                        highPingWarning = highPingWarning,
                                        motionEnabled = motionEnabled,
                                        isLandscape = true
                                    )
                                    LaunchPrimaryButton(
                                        scope = scope,
                                        isReady = isNearlyReady,
                                        focusRequester = skipFocusRequester,
                                        backFocusRequester = backFocusRequester,
                                        fullWidth = true,
                                        onClick = onSkip
                                    )
                                }
                            }
                        }
                    } else {
                        Surface(
                            shape = cardShape,
                            color = RavnoColors.Surface,
                            border = BorderStroke(1.dp, RavnoColors.Line),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = outerPadH)
                                .widthIn(max = 460.dp)
                                .fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(cardPad),
                                verticalArrangement = Arrangement.spacedBy(scope.rDp(14f))
                            ) {
                                StaticCoverArtFrame(
                                    artworkUrl = coverArtworkUrl,
                                    title = resolvedTitle,
                                    cornerRadius = scope.rDp(12f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                )
                                FlatLoadingDetailsBlock(
                                    scope = scope,
                                    title = resolvedTitle,
                                    progress = clampedProgress,
                                    statusText = phaseStatusText,
                                    metaInfoLine = metaInfoLine,
                                    isReady = isNearlyReady,
                                    highPingWarning = highPingWarning,
                                    motionEnabled = motionEnabled,
                                    isLandscape = false
                                )
                                LaunchPrimaryButton(
                                    scope = scope,
                                    isReady = isNearlyReady,
                                    focusRequester = skipFocusRequester,
                                    backFocusRequester = backFocusRequester,
                                    fullWidth = true,
                                    onClick = onSkip
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StaticCoverArtFrame(
    artworkUrl: String?,
    title: String,
    cornerRadius: Dp,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(cornerRadius)
    val monogram = remember(title) {
        title.trim()
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .mapNotNull { it.firstOrNull()?.uppercaseChar() }
            .joinToString("")
            .ifBlank { "RV" }
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(RavnoColors.Surface2, shape)
            .border(1.dp, RavnoColors.Line, shape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = monogram,
            color = RavnoColors.Muted,
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.Bold
        )
        if (artworkUrl != null) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(artworkUrl)
                    .scale(Scale.FILL)
                    .precision(Precision.INEXACT)
                    .crossfade(false)
                    .build(),
                contentDescription = stringResource(R.string.loading_artwork_cd, title),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun FlatLoadingDetailsBlock(
    scope: AdaptivePopupScope,
    title: String,
    progress: Float,
    statusText: String,
    metaInfoLine: String,
    isReady: Boolean,
    highPingWarning: String?,
    motionEnabled: Boolean,
    isLandscape: Boolean,
    modifier: Modifier = Modifier
) {
    val percentValue = (progress * 100f).toInt().coerceIn(0, 100)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(scope.rDp(8f))
    ) {
        Text(
            text = title,
            color = RavnoColors.Text,
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = scope.rSp(if (isLandscape) 20f else 22f),
            lineHeight = scope.rSp(if (isLandscape) 25f else 27f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        FlatSingleProgressBar(
            progress = progress,
            motionEnabled = motionEnabled,
            trackHeight = scope.rDp(6f),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = statusText,
                color = if (isReady) RavnoColors.Accent else RavnoColors.Text,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = if (isReady) FontWeight.Bold else FontWeight.Medium,
                fontSize = scope.rSp(13.5f),
                lineHeight = scope.rSp(18f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = scope.rDp(8f))
            )
            Text(
                text = "$percentValue%",
                color = if (isReady) RavnoColors.Accent else RavnoColors.Muted,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = scope.rSp(12.5f),
                maxLines = 1,
                softWrap = false
            )
        }

        if (metaInfoLine.isNotEmpty()) {
            Text(
                text = metaInfoLine,
                color = RavnoColors.Muted,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = scope.rSp(13f),
                lineHeight = scope.rSp(18f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (highPingWarning != null) {
            Text(
                text = highPingWarning,
                color = RavnoColors.Warning,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = scope.rSp(13f),
                lineHeight = scope.rSp(18f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FlatSingleProgressBar(
    progress: Float,
    motionEnabled: Boolean,
    trackHeight: Dp,
    modifier: Modifier = Modifier
) {
    val targetFraction = progress.coerceIn(0f, 1f)
    val animatedFill by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = if (motionEnabled) {
            tween(durationMillis = 280, easing = ProgressSmoothEasing)
        } else {
            snap()
        },
        label = "flat_loading_progress"
    )
    val shape = RoundedCornerShape(999.dp)

    Box(
        modifier = modifier
            .height(trackHeight)
            .clip(shape)
            .background(RavnoColors.Surface2, shape)
            .border(1.dp, RavnoColors.Line, shape)
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(animatedFill)
                .background(RavnoColors.Accent, shape)
        )
    }
}

@Composable
private fun BackIconButton(
    scope: AdaptivePopupScope,
    focusRequester: FocusRequester,
    nextFocusRequester: FocusRequester,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(scope.rDp(12f))

    Surface(
        onClick = onClick,
        shape = shape,
        color = if (isFocused) RavnoColors.Selected else RavnoColors.Surface,
        border = if (isFocused) {
            BorderStroke(scope.borderFocus, RavnoColors.Accent)
        } else {
            BorderStroke(1.dp, RavnoColors.Line)
        },
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(scope.rDp(48f))
            .focusRequester(focusRequester)
            .focusProperties {
                down = nextFocusRequester
                right = nextFocusRequester
            }
            .onFocusChanged { isFocused = it.isFocused }
            .testTag("loading_home_button")
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.loading_home_btn),
                tint = if (isFocused) RavnoColors.Accent else RavnoColors.Text,
                modifier = Modifier.size(scope.rDp(22f))
            )
        }
    }
}

@Composable
private fun LaunchPrimaryButton(
    scope: AdaptivePopupScope,
    isReady: Boolean,
    focusRequester: FocusRequester,
    backFocusRequester: FocusRequester,
    fullWidth: Boolean,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    val containerColor = if (isReady) RavnoColors.Accent else RavnoColors.Surface2
    val contentColor = if (isReady) RavnoColors.OnAccent else RavnoColors.Text
    val borderStroke = when {
        isFocused && isReady -> BorderStroke(scope.borderFocus, RavnoColors.Text)
        isFocused -> BorderStroke(scope.borderFocus, RavnoColors.Accent)
        !isReady -> BorderStroke(1.dp, RavnoColors.Line)
        else -> null
    }

    val buttonModifier = Modifier
        .then(
            if (fullWidth) {
                Modifier.fillMaxWidth()
            } else {
                Modifier.widthIn(min = scope.rDp(156f))
            }
        )
        .minimumInteractiveComponentSize()
        .defaultMinSize(minHeight = scope.rDp(48f))
        .focusRequester(focusRequester)
        .focusProperties {
            up = backFocusRequester
            left = backFocusRequester
        }
        .onFocusChanged { isFocused = it.isFocused }
        .testTag("loading_skip_button")

    Button(
        onClick = onClick,
        shape = RoundedCornerShape(scope.rDp(12f)),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor
        ),
        border = borderStroke,
        contentPadding = PaddingValues(
            horizontal = scope.rDp(20f),
            vertical = scope.rDp(12f)
        ),
        modifier = buttonModifier
    ) {
        Text(
            text = stringResource(if (isReady) R.string.loading_enter_now else R.string.loading_skip_wait),
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = scope.rSp(14.5f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun rememberHasExternalKeyboardOrMouse(enabled: Boolean): Boolean {
    val context = LocalContext.current
    var connected by remember { mutableStateOf(hasExternalKeyboardOrMouseNow()) }

    DisposableEffect(context, enabled) {
        if (!enabled) {
            return@DisposableEffect onDispose { }
        }
        connected = hasExternalKeyboardOrMouseNow()
        val inputManager = context.getSystemService(Context.INPUT_SERVICE) as? InputManager
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) {
                connected = hasExternalKeyboardOrMouseNow()
            }

            override fun onInputDeviceRemoved(deviceId: Int) {
                connected = hasExternalKeyboardOrMouseNow()
            }

            override fun onInputDeviceChanged(deviceId: Int) {
                connected = hasExternalKeyboardOrMouseNow()
            }
        }
        runCatching { inputManager?.registerInputDeviceListener(listener, null) }
        onDispose {
            runCatching { inputManager?.unregisterInputDeviceListener(listener) }
        }
    }

    return connected
}

private fun hasExternalKeyboardOrMouseNow(): Boolean {
    return runCatching {
        for (id in InputDevice.getDeviceIds()) {
            val dev = InputDevice.getDevice(id) ?: continue
            if (dev.isVirtual) continue
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !dev.isExternal) continue
            val src = dev.sources
            val isMouse = (src and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE ||
                (src and InputDevice.SOURCE_MOUSE_RELATIVE) == InputDevice.SOURCE_MOUSE_RELATIVE
            val isAlphabeticKeyboard = (src and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD &&
                dev.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
            if (isMouse || isAlphabeticKeyboard) {
                return@runCatching true
            }
        }
        false
    }.getOrDefault(false)
}

private fun stripLeadingEmojiFlags(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    var idx = 0
    while (idx < trimmed.length) {
        val cp = trimmed.codePointAt(idx)
        val isRegionalIndicator = cp in 0x1F1E6..0x1F1FF
        val isFlagOrSpace = isRegionalIndicator || cp == 0x200D || cp == 0xFE0F || Character.isWhitespace(cp)
        if (!isFlagOrSpace) break
        idx += Character.charCount(cp)
    }
    return trimmed.substring(idx).trim()
}

private fun upgradeMicrosoftStoreArtworkUrl(
    url: String,
    targetWidthPx: Int,
    quality: Int
): String {
    if (!url.contains("store-images.s-microsoft.com", ignoreCase = true)) {
        return url
    }
    return runCatching {
        val parsed = Uri.parse(url)
        val builder = parsed.buildUpon().clearQuery()
        for (param in parsed.queryParameterNames) {
            if (
                param.equals("w", ignoreCase = true) ||
                param.equals("h", ignoreCase = true) ||
                param.equals("q", ignoreCase = true) ||
                param.equals("mode", ignoreCase = true)
            ) {
                continue
            }
            for (value in parsed.getQueryParameters(param)) {
                builder.appendQueryParameter(param, value)
            }
        }
        builder
            .appendQueryParameter("w", targetWidthPx.toString())
            .appendQueryParameter("q", quality.toString())
            .build()
            .toString()
    }.getOrDefault(url)
}
