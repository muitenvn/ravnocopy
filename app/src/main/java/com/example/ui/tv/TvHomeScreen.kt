package com.example.ui.tv

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.AppConfig
import com.example.data.GameBookmark
import com.example.data.GameLibraryRepository
import com.example.data.SessionHistoryRepository
import com.example.data.SettingsRepository
import com.example.data.XboxWebUiMode
import com.example.ui.components.AdaptiveConfirmPopupDialog
import com.example.ui.components.AdaptiveFlatActionButton
import com.example.ui.components.AdaptivePopupFrame
import com.example.ui.components.GamepadUiNavigation
import com.example.ui.components.GuideSection
import com.example.ui.components.NoticeCenter
import com.example.ui.components.PopupButtonVariant
import com.example.ui.components.PopupColors
import com.example.ui.components.gamepadClickable
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.vpn.NetworkMode
import com.example.vpn.VpnConnectionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun TvHomeScreen(
    config: AppConfig,
    vpnState: VpnConnectionState,
    featuredGames: List<GameBookmark>,
    scale: Float,
    defaultFocusRequester: FocusRequester,
    onRememberFocus: (FocusRequester) -> Unit = {},
    onOpenXboxCloud: () -> Unit,
    onLaunchGame: (String) -> Unit,
    onConnectVpn: () -> Unit,
    onDisconnectVpn: () -> Unit,
    onNavigateToLibrary: () -> Unit,
    onOpenLanguagePicker: () -> Unit,
    onOpenTranslator: () -> Unit,
    onOpenWebPortal: () -> Unit,
    onOpenGuide: (GuideSection) -> Unit,
    onRequestSwitchToPhoneUi: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isEn = config.isEnglishUI()
    val favoriteIds by GameLibraryRepository.favoriteIds.collectAsState()
    val repoLastPlayedId by GameLibraryRepository.lastPlayedId.collectAsState()
    val playedGameIds by GameLibraryRepository.playedGameIds.collectAsState()
    val dismissedPlayedGameIds by GameLibraryRepository.dismissedPlayedGameIds.collectAsState()
    val playedClearedAtMs by GameLibraryRepository.playedClearedAtMs.collectAsState()
    val recentSessions by SessionHistoryRepository.sessions.collectAsState()

    var showMoreDialog by remember { mutableStateOf(false) }
    var showClearListConfirm by remember { mutableStateOf(false) }

    val labelLastPlayed = stringResource(R.string.tv_home_last_played)
    val labelJustNow = stringResource(R.string.tv_home_played_just_now)
    val labelYesterday = stringResource(R.string.tv_home_played_yesterday)

    val initialLists = remember {
        Pair(emptyList<Pair<GameBookmark, String>>(), featuredGames.take(12))
    }

    val computedLists by produceState(
        initialValue = initialLists,
        featuredGames,
        favoriteIds,
        repoLastPlayedId,
        playedGameIds,
        dismissedPlayedGameIds,
        playedClearedAtMs,
        recentSessions,
        config.appLanguage,
        labelLastPlayed,
        labelJustNow,
        labelYesterday
    ) {
        value = withContext(Dispatchers.Default) {
            val playedPairs = ArrayList<Pair<GameBookmark, String>>()
            val seenIds = HashSet<String>()
            val nowMs = System.currentTimeMillis()

            fun timeLabelForGame(game: GameBookmark, isHero: Boolean): String {
                val matchingSession = recentSessions.firstOrNull {
                    it.gameTitle.equals(game.title, ignoreCase = true) ||
                        it.gameTitle.contains(game.title, ignoreCase = true)
                }
                val sessionEndMs = if (matchingSession != null) {
                    matchingSession.startTimeMillis + matchingSession.durationSeconds * 1000L
                } else {
                    0L
                }
                if (sessionEndMs > 0L) {
                    val diffHours = ((nowMs - sessionEndMs).coerceAtLeast(0L) / 3_600_000L).toInt()
                    return when {
                        diffHours < 1 -> labelJustNow
                        diffHours < 24 -> context.getString(R.string.tv_home_played_hours_ago, diffHours)
                        diffHours < 48 -> labelYesterday
                        else -> context.getString(R.string.tv_home_played_days_ago, diffHours / 24)
                    }
                }
                return if (isHero) labelLastPlayed else game.localizedCategory(isEn)
            }

            if (repoLastPlayedId != null) {
                val last = featuredGames.firstOrNull { it.id.equals(repoLastPlayedId, ignoreCase = true) }
                if (last != null && seenIds.add(last.id.lowercase())) {
                    playedPairs.add(last to timeLabelForGame(last, playedPairs.isEmpty()))
                }
            }
            for (pid in playedGameIds) {
                val found = featuredGames.firstOrNull { it.id.equals(pid, ignoreCase = true) }
                if (found != null && seenIds.add(found.id.lowercase())) {
                    playedPairs.add(found to timeLabelForGame(found, playedPairs.isEmpty()))
                }
            }
            for (session in recentSessions) {
                if (playedPairs.size >= 10) break
                val sessionEndMs = session.startTimeMillis + session.durationSeconds * 1000L
                if (playedClearedAtMs > 0L && sessionEndMs <= playedClearedAtMs) continue
                val t = session.gameTitle.trim()
                if (t.isNotBlank()) {
                    val matched = featuredGames.firstOrNull {
                        it.title.equals(t, ignoreCase = true) ||
                            it.title.contains(t, ignoreCase = true) ||
                            t.contains(it.title, ignoreCase = true)
                    }
                    val matchedKey = matched?.id?.lowercase()
                    if (matched != null &&
                        matchedKey != null &&
                        matchedKey !in dismissedPlayedGameIds &&
                        seenIds.add(matchedKey)
                    ) {
                        playedPairs.add(matched to timeLabelForGame(matched, playedPairs.isEmpty()))
                    }
                }
            }

            val topRecommended = if (favoriteIds.isEmpty()) {
                featuredGames.take(12)
            } else {
                val favs = featuredGames.filter { it.id in favoriteIds }
                val others = featuredGames.filter { it.id !in favoriteIds }.take(12)
                (favs + others).take(12)
            }
            Pair(playedPairs.toList(), topRecommended)
        }
    }

    val continuePlayingItems = computedLists.first
    val recommendedGames = computedLists.second
    val heroEntry = continuePlayingItems.firstOrNull()
    val isVpnConnected = vpnState.mode != NetworkMode.DISCONNECTED

    // Hàng "Gần đây": 5 ô ảnh ngang (ưu tiên các game đã chơi còn lại, lấp đủ 5 từ đề xuất)
    val recentRowItems = remember(continuePlayingItems, recommendedGames, isEn) {
        val result = ArrayList<Pair<GameBookmark, String>>(5)
        val usedIds = HashSet<String>()
        heroEntry?.first?.id?.lowercase()?.let { usedIds.add(it) }
        for (item in continuePlayingItems.drop(1)) {
            if (result.size >= 5) break
            if (usedIds.add(item.first.id.lowercase())) {
                result.add(item)
            }
        }
        for (game in recommendedGames) {
            if (result.size >= 5) break
            if (usedIds.add(game.id.lowercase())) {
                result.add(game to game.localizedCategory(isEn))
            }
        }
        result.toList()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("tv_home_screen"),
        verticalArrangement = Arrangement.spacedBy((16.dp * scale).coerceAtLeast(10.dp))
    ) {
        // 1. HERO LỚN (game đang chơi dở hoặc "Chơi Xbox Cloud" nếu chưa có game)
        TvHomeHeroCard(
            heroGame = heroEntry?.first,
            heroTimeLabel = heroEntry?.second,
            isEn = isEn,
            scale = scale,
            primaryFocusRequester = defaultFocusRequester,
            onRememberFocus = onRememberFocus,
            onPrimaryClick = {
                if (heroEntry != null) {
                    onLaunchGame(heroEntry.first.playUrl)
                } else {
                    onOpenXboxCloud()
                }
            },
            onPlayOtherClick = onNavigateToLibrary,
            onMoreClick = { showMoreDialog = true },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1.18f)
        )

        // 2. HÀNG "GẦN ĐÂY" (5 ô ảnh ngang kèm tên + thể loại, liên kết "Xem thư viện", "Xóa danh sách")
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.82f),
            verticalArrangement = Arrangement.spacedBy((10.dp * scale).coerceAtLeast(6.dp))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (continuePlayingItems.isNotEmpty()) {
                        stringResource(R.string.tv_home_recent_title)
                    } else {
                        stringResource(R.string.tv_home_recent_featured_title)
                    },
                    color = TvInk,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (19f * scale).coerceAtLeast(15f).sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp))
                ) {
                    if (continuePlayingItems.isNotEmpty()) {
                        val clearReq = remember { FocusRequester() }
                        TvChip(
                            text = stringResource(R.string.tv_home_btn_clear_list),
                            selected = false,
                            scale = scale * 0.92f,
                            focusRequester = clearReq,
                            onFocused = { onRememberFocus(clearReq) },
                            onClick = { showClearListConfirm = true },
                            modifier = Modifier.testTag("tv_home_clear_recent_btn")
                        )
                    }
                    val viewLibReq = remember { FocusRequester() }
                    TvChip(
                        text = "${stringResource(R.string.tv_home_btn_view_library)} →",
                        selected = false,
                        scale = scale * 0.92f,
                        focusRequester = viewLibReq,
                        onFocused = { onRememberFocus(viewLibReq) },
                        onClick = onNavigateToLibrary,
                        modifier = Modifier.testTag("tv_home_view_library_btn")
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy((12.dp * scale).coerceAtLeast(8.dp)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                recentRowItems.forEach { (game, subLabel) ->
                    val cardReq = remember(game.id) { FocusRequester() }
                    TvHomeRecentCard(
                        game = game,
                        subtitle = subLabel,
                        scale = scale,
                        focusRequester = cardReq,
                        onFocused = { onRememberFocus(cardReq) },
                        onClick = { onLaunchGame(game.playUrl) },
                        modifier = Modifier.weight(1f)
                    )
                }
                // Đệm giữ tỉ lệ 5 cột nếu danh sách chưa đủ 5 mục
                repeat((5 - recentRowItems.size).coerceAtLeast(0)) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }

    if (showClearListConfirm) {
        AdaptiveConfirmPopupDialog(
            title = stringResource(R.string.confirm_clear_continue_title),
            message = stringResource(R.string.confirm_clear_continue_msg),
            confirmText = stringResource(R.string.btn_delete),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                showClearListConfirm = false
                GameLibraryRepository.clearPlayedGames()
                NoticeCenter.success(context.getString(R.string.notice_cleared_continue_list))
            },
            onDismiss = { showClearListConfirm = false },
            dialogTestTag = "tv_home_clear_continue_confirm_dialog",
            confirmButtonTestTag = "tv_home_clear_continue_ok_btn",
            dismissButtonTestTag = "tv_home_clear_continue_cancel_btn",
            confirmVariant = PopupButtonVariant.DANGER,
            defaultFocusOnDismiss = true
        )
    }

    if (showMoreDialog) {
        TvHomeMoreDialog(
            config = config,
            isVpnConnected = isVpnConnected,
            onToggleXboxWebUi = {
                val nextMode = if (config.xboxWebUiMode == XboxWebUiMode.CLASSIC) {
                    XboxWebUiMode.NEW_UI
                } else {
                    XboxWebUiMode.CLASSIC
                }
                SettingsRepository.updateXboxWebUiMode(nextMode)
            },
            onToggleBypass = {
                if (isVpnConnected) onDisconnectVpn() else onConnectVpn()
            },
            onLaunchFortnite = {
                showMoreDialog = false
                onLaunchGame("https://www.xbox.com/en-US/play/games/fortnite/BT5P2X999VH2")
            },
            onOpenXboxCloud = {
                showMoreDialog = false
                onOpenXboxCloud()
            },
            onOpenLanguagePicker = {
                showMoreDialog = false
                onOpenLanguagePicker()
            },
            onOpenTranslator = {
                showMoreDialog = false
                onOpenTranslator()
            },
            onOpenWebPortal = {
                showMoreDialog = false
                onOpenWebPortal()
            },
            onOpenGuide = {
                showMoreDialog = false
                onOpenGuide(GuideSection.QUICK_START)
            },
            onRequestSwitchToPhoneUi = {
                showMoreDialog = false
                onRequestSwitchToPhoneUi()
            },
            onDismiss = { showMoreDialog = false }
        )
    }
}

@Composable
private fun TvHomeHeroCard(
    heroGame: GameBookmark?,
    heroTimeLabel: String?,
    isEn: Boolean,
    scale: Float,
    primaryFocusRequester: FocusRequester,
    onRememberFocus: (FocusRequester) -> Unit,
    onPrimaryClick: () -> Unit,
    onPlayOtherClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val heroCorner = (18.dp * scale).coerceAtLeast(12.dp)
    val heroShape = RoundedCornerShape(heroCorner)

    val artworkUrl = remember(heroGame?.id, heroGame?.heroImageUrl, heroGame?.imageUrl) {
        heroGame?.heroImageUrl?.takeIf { it.isNotBlank() }
            ?: heroGame?.imageUrl?.takeIf { it.isNotBlank() }
    }
    val imageRequest = remember(artworkUrl) {
        artworkUrl?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(1280, 720)
                .allowRgb565(true)
                .crossfade(false)
                .build()
        }
    }

    val otherBtnRequester = remember { FocusRequester() }
    val moreBtnRequester = remember { FocusRequester() }

    Box(
        modifier = modifier
            .clip(heroShape)
            .background(TvSurface)
            .border(1.dp, TvLine, heroShape)
            .testTag("tv_home_hero_card")
    ) {
        if (heroGame != null) {
            if (imageRequest != null) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = heroGame.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (heroGame.drawableResId != null) {
                Image(
                    painter = painterResource(id = heroGame.drawableResId),
                    contentDescription = heroGame.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                // Fallback chữ cái khi không có ảnh
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(TvSurface2),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Text(
                        text = heroGame.monogram.ifBlank { heroGame.title.take(2).uppercase() },
                        color = TvAccent.copy(alpha = 0.14f),
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = (110f * scale).coerceAtLeast(72f).sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(end = (36.dp * scale).coerceAtLeast(20.dp))
                    )
                }
            }

            // Lớp phủ tối đọc chữ (gradient DUY NHẤT được giữ trên giao diện TV)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to TvBg.copy(alpha = 0.95f),
                            0.48f to TvBg.copy(alpha = 0.80f),
                            0.80f to TvBg.copy(alpha = 0.36f),
                            1.0f to TvBg.copy(alpha = 0.22f)
                        )
                    )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = (24.dp * scale).coerceAtLeast(16.dp),
                    vertical = (20.dp * scale).coerceAtLeast(14.dp)
                ),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(0.76f),
                verticalArrangement = Arrangement.spacedBy((6.dp * scale).coerceAtLeast(4.dp))
            ) {
                if (heroGame != null) {
                    TvPill(
                        text = stringResource(R.string.tv_home_hero_badge_continue),
                        scale = scale,
                        tone = TvPillTone.GREEN
                    )
                    Text(
                        text = heroGame.title,
                        color = TvInk,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = (28f * scale).coerceAtLeast(21f).sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val genre = heroGame.localizedCategory(isEn)
                    val meta = if (!heroTimeLabel.isNullOrBlank() && heroTimeLabel != genre) {
                        "$genre · $heroTimeLabel"
                    } else {
                        genre
                    }
                    Text(
                        text = meta,
                        color = Color(0xFFC4D7CD),
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = (14.5f * scale).coerceAtLeast(12f).sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = stringResource(R.string.tv_home_hero_default_title),
                        color = TvInk,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = (28f * scale).coerceAtLeast(21f).sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.tv_home_hero_default_subtitle),
                        color = TvMuted,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = (15f * scale).coerceAtLeast(12.5f).sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy((12.dp * scale).coerceAtLeast(8.dp)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvButton(
                    text = if (heroGame != null) {
                        stringResource(R.string.btn_continue_game)
                    } else {
                        stringResource(R.string.btn_play_now)
                    },
                    leadingText = "▶",
                    variant = TvButtonVariant.PRIMARY,
                    scale = scale,
                    focusRequester = primaryFocusRequester,
                    onFocused = { onRememberFocus(primaryFocusRequester) },
                    onClick = onPrimaryClick,
                    modifier = Modifier.testTag("tv_hero_play_now_btn")
                )

                TvButton(
                    text = stringResource(R.string.tv_home_btn_play_other),
                    variant = TvButtonVariant.DEFAULT,
                    scale = scale,
                    focusRequester = otherBtnRequester,
                    onFocused = { onRememberFocus(otherBtnRequester) },
                    onClick = onPlayOtherClick,
                    modifier = Modifier.testTag("tv_hero_play_other_btn")
                )

                TvButton(
                    text = stringResource(R.string.tv_home_btn_more),
                    variant = TvButtonVariant.DEFAULT,
                    scale = scale,
                    focusRequester = moreBtnRequester,
                    onFocused = { onRememberFocus(moreBtnRequester) },
                    onClick = onMoreClick,
                    modifier = Modifier.testTag("tv_hero_more_btn")
                )
            }
        }
    }
}

@Composable
private fun TvHomeRecentCard(
    game: GameBookmark,
    subtitle: String,
    scale: Float,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var isFocused by remember { mutableStateOf(false) }
    val showFocus = isFocused && (GamepadUiNavigation.isGamepadModeActive || GamepadUiNavigation.keepFocusVisibleInTvMode)
    val corner = (12.dp * scale).coerceAtLeast(9.dp)
    val cardShape = RoundedCornerShape(corner)

    val artworkUrl = remember(game.id, game.heroImageUrl, game.imageUrl) {
        game.heroImageUrl?.takeIf { it.isNotBlank() }
            ?: game.imageUrl?.takeIf { it.isNotBlank() }
    }
    val imageRequest = remember(artworkUrl) {
        artworkUrl?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(480, 270)
                .allowRgb565(true)
                .crossfade(false)
                .build()
        }
    }

    Column(
        modifier = modifier
            .zIndex(if (showFocus) 2f else 0f)
            .graphicsLayer {
                val factor = if (showFocus) 1.035f else 1f
                scaleX = factor
                scaleY = factor
            }
            .clip(cardShape)
            .background(if (showFocus) TvSel else TvSurface)
            .border(
                width = if (showFocus) TvFocusBorderWidth else 1.dp,
                color = if (showFocus) TvAccent else TvLine,
                shape = cardShape
            )
            .onFocusChanged { state ->
                isFocused = state.isFocused
                if (state.isFocused) onFocused()
            }
            .gamepadClickable(
                cornerRadius = corner,
                focusBorderColor = TvAccent,
                focusRequester = focusRequester,
                onClick = onClick
            )
            .testTag("tv_home_game_card_${game.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(TvSurface2),
            contentAlignment = Alignment.Center
        ) {
            if (imageRequest != null) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = game.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (game.drawableResId != null) {
                Image(
                    painter = painterResource(id = game.drawableResId),
                    contentDescription = game.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = game.monogram.ifBlank { game.title.take(2).uppercase() },
                    color = TvAccent,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (22f * scale).coerceAtLeast(16f).sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = (10.dp * scale).coerceAtLeast(8.dp),
                    vertical = (8.dp * scale).coerceAtLeast(6.dp)
                ),
            verticalArrangement = Arrangement.spacedBy((2.dp * scale).coerceAtLeast(1.dp))
        ) {
            Text(
                text = game.title,
                color = if (showFocus) TvAccent else TvInk,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = (13.5f * scale).coerceAtLeast(11.5f).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = if (showFocus) TvInk.copy(alpha = 0.85f) else TvMuted,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = (12f * scale).coerceAtLeast(10.5f).sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TvHomeMoreDialog(
    config: AppConfig,
    isVpnConnected: Boolean,
    onToggleXboxWebUi: () -> Unit,
    onToggleBypass: () -> Unit,
    onLaunchFortnite: () -> Unit,
    onOpenXboxCloud: () -> Unit,
    onOpenLanguagePicker: () -> Unit,
    onOpenTranslator: () -> Unit,
    onOpenWebPortal: () -> Unit,
    onOpenGuide: () -> Unit,
    onRequestSwitchToPhoneUi: () -> Unit,
    onDismiss: () -> Unit
) {
    val firstActionFocus = remember { FocusRequester() }
    val bypassShortName = stringResource(R.string.vpn_mode_bypass)
    val webUiText = if (config.xboxWebUiMode == XboxWebUiMode.CLASSIC) {
        stringResource(R.string.tv_home_xbox_ui_classic)
    } else {
        stringResource(R.string.tv_home_xbox_ui_new)
    }
    val bypassText = if (isVpnConnected) {
        stringResource(R.string.tv_home_turn_off_bypass, bypassShortName)
    } else {
        stringResource(R.string.tv_home_turn_on_bypass, bypassShortName)
    }
    val translateText = if (config.isEffectiveTranslateEnabled()) {
        stringResource(R.string.tv_home_translate_on)
    } else {
        stringResource(R.string.tv_home_translate_off)
    }
    val langText = "${stringResource(R.string.menu_app_language_title)}: ${config.appLanguage.effectiveFlag()} ${config.appLanguage.effectiveShortBadge()}"

    AdaptivePopupFrame(
        onDismissRequest = onDismiss,
        dialogTestTag = "tv_home_more_dialog",
        defaultFocusRequester = firstActionFocus,
        maxCardWidth = { rDp(700f) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(gapMed)
        ) {
            Text(
                text = stringResource(R.string.tv_home_more_title),
                color = PopupColors.Text,
                fontFamily = SpaceGroteskFontFamily,
                fontSize = rSp(18f),
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            @Composable
            fun ActionItem(
                label: String,
                onClick: () -> Unit,
                isDanger: Boolean = false,
                isAccent: Boolean = false,
                focusRequester: FocusRequester? = null,
                testTag: String
            ) {
                AdaptiveFlatActionButton(
                    onClick = onClick,
                    focusRequester = focusRequester,
                    containerColor = when {
                        isDanger -> TvDangerBg
                        isAccent -> TvSel
                        else -> PopupColors.Surface2
                    },
                    contentColor = when {
                        isDanger -> TvDanger
                        isAccent -> TvAccent
                        else -> PopupColors.Text
                    },
                    borderColor = when {
                        isDanger -> TvDanger.copy(alpha = 0.5f)
                        isAccent -> TvAccent.copy(alpha = 0.5f)
                        else -> PopupColors.Line
                    },
                    focusedBorderColor = if (isDanger) TvDanger else PopupColors.Accent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(testTag)
                ) {
                    Text(
                        text = label,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = rSp(13.5f),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (useTwoColumnLayout) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gapMed)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(gapMed)
                    ) {
                        ActionItem(
                            label = webUiText,
                            onClick = onToggleXboxWebUi,
                            focusRequester = firstActionFocus,
                            testTag = "tv_hero_web_ui_mode_btn"
                        )
                        ActionItem(
                            label = bypassText,
                            onClick = onToggleBypass,
                            isDanger = isVpnConnected,
                            isAccent = !isVpnConnected,
                            testTag = "tv_hero_vpn_toggle_btn"
                        )
                        ActionItem(
                            label = "Fortnite",
                            onClick = onLaunchFortnite,
                            testTag = "tv_hero_fortnite_btn"
                        )
                        ActionItem(
                            label = stringResource(R.string.tv_hint_xbox_browser),
                            onClick = onOpenXboxCloud,
                            testTag = "tv_more_xbox_browser_btn"
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(gapMed)
                    ) {
                        ActionItem(
                            label = langText,
                            onClick = onOpenLanguagePicker,
                            testTag = "tv_more_language_btn"
                        )
                        ActionItem(
                            label = translateText,
                            onClick = onOpenTranslator,
                            isAccent = config.isEffectiveTranslateEnabled(),
                            testTag = "tv_more_translate_btn"
                        )
                        ActionItem(
                            label = stringResource(R.string.tv_home_qr_share),
                            onClick = onOpenWebPortal,
                            testTag = "tv_more_qr_btn"
                        )
                        ActionItem(
                            label = stringResource(R.string.menu_guide),
                            onClick = onOpenGuide,
                            testTag = "tv_more_guide_btn"
                        )
                    }
                }
            } else {
                ActionItem(webUiText, onToggleXboxWebUi, focusRequester = firstActionFocus, testTag = "tv_hero_web_ui_mode_btn")
                ActionItem(bypassText, onToggleBypass, isDanger = isVpnConnected, isAccent = !isVpnConnected, testTag = "tv_hero_vpn_toggle_btn")
                ActionItem("Fortnite", onLaunchFortnite, testTag = "tv_hero_fortnite_btn")
                ActionItem(stringResource(R.string.tv_hint_xbox_browser), onOpenXboxCloud, testTag = "tv_more_xbox_browser_btn")
                ActionItem(langText, onOpenLanguagePicker, testTag = "tv_more_language_btn")
                ActionItem(translateText, onOpenTranslator, isAccent = config.isEffectiveTranslateEnabled(), testTag = "tv_more_translate_btn")
                ActionItem(stringResource(R.string.tv_home_qr_share), onOpenWebPortal, testTag = "tv_more_qr_btn")
                ActionItem(stringResource(R.string.menu_guide), onOpenGuide, testTag = "tv_more_guide_btn")
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gapMed)
            ) {
                AdaptiveFlatActionButton(
                    onClick = onRequestSwitchToPhoneUi,
                    containerColor = PopupColors.Surface2,
                    contentColor = TvCyan,
                    borderColor = TvCyan.copy(alpha = 0.45f),
                    focusedBorderColor = TvCyan,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("tv_more_switch_phone_btn")
                ) {
                    Text(
                        text = stringResource(R.string.tv_rail_phone_ui),
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = rSp(13.5f),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                AdaptiveFlatActionButton(
                    onClick = onDismiss,
                    gamepadHint = "B",
                    modifier = Modifier
                        .weight(1f)
                        .testTag("tv_more_close_btn")
                ) {
                    Text(
                        text = stringResource(R.string.notice_btn_dismiss),
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = rSp(13.5f),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
