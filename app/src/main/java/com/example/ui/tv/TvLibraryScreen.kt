package com.example.ui.tv

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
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
import com.example.data.GameFilterTab
import com.example.data.GameLibraryRepository
import com.example.ui.components.GamepadUiNavigation
import com.example.ui.components.gamepadActionButton
import com.example.ui.components.gamepadClickable
import com.example.ui.components.gamepadTextFieldFocus
import com.example.ui.tabs.AddGameDialog
import com.example.ui.tabs.SessionHistoryScreen
import com.example.ui.tabs.XboxGameDetailDialog
import com.example.ui.theme.SpaceGroteskFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class TvLibrarySubSection {
    GAMES,
    HISTORY
}

@Composable
internal fun TvLibraryScreen(
    config: AppConfig,
    games: List<GameBookmark>,
    scale: Float,
    focusSearchTrigger: Int,
    favoriteToggleTrigger: Int,
    onLaunchGame: (String) -> Unit,
    defaultFocusRequester: FocusRequester? = null,
    onRememberFocus: (FocusRequester) -> Unit = {},
    onRegisterSubBackHandler: (((() -> Boolean)?)) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val favoriteIds by GameLibraryRepository.favoriteIds.collectAsState()
    val playedGameIds by GameLibraryRepository.playedGameIds.collectAsState()
    val isSyncingCatalog by GameLibraryRepository.isSyncingCatalog.collectAsState()
    val isLoadingInitialCatalog by GameLibraryRepository.isLoadingInitialCatalog.collectAsState()
    val isSearchingLiveXbox by GameLibraryRepository.isSearchingLiveXbox.collectAsState()
    val isEn = config.isEnglishUI()

    var subSection by rememberSaveable { mutableStateOf(TvLibrarySubSection.GAMES) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedTab by rememberSaveable { mutableStateOf(GameFilterTab.ALL) }
    var selectedGenre by rememberSaveable { mutableStateOf("ALL") }
    var showAddDialog by remember { mutableStateOf(false) }
    var selectedDetailGame by remember { mutableStateOf<GameBookmark?>(null) }
    var focusedGameId by rememberSaveable { mutableStateOf<String?>(null) }

    val searchFocusRequester = remember { FocusRequester() }
    val filterRowFocusRequester = remember { FocusRequester() }

    // Khi đang ở Lịch sử, nhấn B lùi về danh sách Game trước khi lùi về thanh trái
    DisposableEffect(subSection) {
        onRegisterSubBackHandler {
            if (subSection == TvLibrarySubSection.HISTORY) {
                subSection = TvLibrarySubSection.GAMES
                true
            } else {
                false
            }
        }
        onDispose {
            onRegisterSubBackHandler(null)
        }
    }

    LaunchedEffect(focusSearchTrigger) {
        if (focusSearchTrigger > 0) {
            if (subSection != TvLibrarySubSection.GAMES) {
                subSection = TvLibrarySubSection.GAMES
                delay(50L)
            }
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    var lastHandledFavTrigger by remember { mutableIntStateOf(favoriteToggleTrigger) }
    LaunchedEffect(favoriteToggleTrigger) {
        if (favoriteToggleTrigger != lastHandledFavTrigger) {
            lastHandledFavTrigger = favoriteToggleTrigger
            val targetId = focusedGameId
            if (!targetId.isNullOrBlank() && subSection == TvLibrarySubSection.GAMES) {
                GameLibraryRepository.toggleFavorite(targetId)
            }
        }
    }

    LaunchedEffect(games.size, isLoadingInitialCatalog) {
        if (!isLoadingInitialCatalog && !isSyncingCatalog && games.size < 120) {
            GameLibraryRepository.syncLiveXboxCatalog(force = true, maxCatalogGames = 600)
        }
    }

    val computedLibraryState by produceState(
        initialValue = Pair(games, intArrayOf(0, 0, 0, 0, 0)),
        games,
        selectedTab,
        selectedGenre,
        searchQuery,
        favoriteIds,
        playedGameIds
    ) {
        value = withContext(Dispatchers.Default) {
            val playedOrderMap = HashMap<String, Int>(playedGameIds.size * 2)
            playedGameIds.forEachIndexed { idx, id ->
                playedOrderMap[id.lowercase()] = idx
            }

            val filtered = games.filter { game ->
                val matchesTab = when (selectedTab) {
                    GameFilterTab.ALL -> true
                    GameFilterTab.CONTINUE_PLAYING -> playedOrderMap.containsKey(game.id.lowercase())
                    GameFilterTab.FAVORITES -> game.id in favoriteIds
                    GameFilterTab.POPULAR -> game.isPopular
                    GameFilterTab.RECENTLY_ADDED -> game.isRecentlyAdded
                    GameFilterTab.FREE_TO_PLAY -> game.freeToPlay
                    GameFilterTab.TOUCH_FRIENDLY -> game.supportsTouch
                    GameFilterTab.GAME_PASS -> !game.freeToPlay
                }
                val matchesGenre = GameLibraryRepository.matchesOfficialGenre(game, selectedGenre)
                val matchesSearch = if (searchQuery.isBlank()) true else {
                    game.title.contains(searchQuery, ignoreCase = true) ||
                        game.category.contains(searchQuery, ignoreCase = true) ||
                        game.categoryEn.contains(searchQuery, ignoreCase = true) ||
                        (game.publisher?.contains(searchQuery, ignoreCase = true) == true)
                }
                matchesTab && matchesGenre && matchesSearch
            }.let { list ->
                if (selectedTab == GameFilterTab.CONTINUE_PLAYING) {
                    list.sortedBy { playedOrderMap[it.id.lowercase()] ?: Int.MAX_VALUE }
                } else {
                    list.sortedByDescending { it.id in favoriteIds }
                }
            }

            var fav = 0
            var pop = 0
            var rec = 0
            var free = 0
            var touch = 0
            for (g in games) {
                if (g.id in favoriteIds) fav++
                if (g.isPopular) pop++
                if (g.isRecentlyAdded) rec++
                if (g.freeToPlay) free++
                if (g.supportsTouch) touch++
            }
            Pair(filtered, intArrayOf(fav, pop, rec, free, touch))
        }
    }

    val filteredGames = computedLibraryState.first
    val counts = computedLibraryState.second
    val favCount = counts[0]
    val popCount = counts[1]
    val recentCount = counts[2]
    val freeCount = counts[3]

    val filterAllLabel = stringResource(R.string.filter_all)
    val filterFavBase = stringResource(R.string.tv_lib_filter_favorites)
    val filterRecentBase = stringResource(R.string.tv_lib_filter_recent)
    val filterFreeBase = stringResource(R.string.filter_free)
    val filterPopBase = stringResource(R.string.tv_lib_filter_popular)
    val filterNewBase = stringResource(R.string.tv_lib_filter_new)
    val freeShortBadge = stringResource(R.string.filter_free)

    val filterOptions: List<Pair<GameFilterTab, String>> = listOf(
        GameFilterTab.ALL to filterAllLabel,
        GameFilterTab.FAVORITES to if (favCount > 0) "$filterFavBase ($favCount)" else filterFavBase,
        GameFilterTab.CONTINUE_PLAYING to if (playedGameIds.isNotEmpty()) "$filterRecentBase (${playedGameIds.size})" else filterRecentBase,
        GameFilterTab.FREE_TO_PLAY to "$filterFreeBase ($freeCount)",
        GameFilterTab.POPULAR to "$filterPopBase ($popCount)",
        GameFilterTab.RECENTLY_ADDED to "$filterNewBase ($recentCount)"
    )

    val genreOptions = listOf(
        "ACTION" to stringResource(R.string.tv_lib_genre_action),
        "SHOOTER" to stringResource(R.string.tv_lib_genre_shooter),
        "RPG" to stringResource(R.string.tv_lib_genre_rpg),
        "FIGHTING" to stringResource(R.string.tv_lib_genre_fighting),
        "STRATEGY" to stringResource(R.string.tv_lib_genre_strategy),
        "SIMULATION" to stringResource(R.string.tv_lib_genre_simulation),
        "INDIE" to "Indie",
        "FAMILY" to stringResource(R.string.tv_lib_genre_family)
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("tv_library_screen"),
        verticalArrangement = Arrangement.spacedBy((12.dp * scale).coerceAtLeast(8.dp))
    ) {
        // Hàng trên: Ô tìm game + chip lọc + chuyển Game/Lịch sử + Đồng bộ + Thêm game
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((10.dp * scale).coerceAtLeast(7.dp))
        ) {
            if (subSection == TvLibrarySubSection.GAMES) {
                val searchCorner = (12.dp * scale).coerceAtLeast(9.dp)
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .width((210.dp * scale).coerceIn(150.dp, 260.dp))
                        .gamepadTextFieldFocus(
                            cornerRadius = searchCorner,
                            focusRequester = searchFocusRequester
                        )
                        .testTag("tv_library_search_input"),
                    placeholder = {
                        Text(
                            text = stringResource(R.string.tv_lib_search_hint),
                            color = TvMuted,
                            fontSize = (12.5f * scale).coerceAtLeast(10.5f).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    textStyle = TextStyle(
                        color = TvInk,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = (13f * scale).coerceAtLeast(11f).sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = TvMuted,
                            modifier = Modifier.size((18.dp * scale).coerceAtLeast(15.dp))
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.gamepadActionButton(
                                    cornerRadius = 14.dp,
                                    onClick = { searchQuery = "" }
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = stringResource(R.string.tv_lib_clear_search),
                                    tint = TvMuted,
                                    modifier = Modifier.size((18.dp * scale).coerceAtLeast(14.dp))
                                )
                            }
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TvAccent,
                        unfocusedBorderColor = TvLine,
                        focusedContainerColor = TvSurface2,
                        unfocusedContainerColor = TvSurface
                    ),
                    shape = RoundedCornerShape(searchCorner),
                    singleLine = true
                )

                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy((8.dp * scale).coerceAtLeast(6.dp)),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(filterOptions, key = { "tv_filter_${it.first.name}" }) { (tab, label) ->
                        val isSelected = selectedTab == tab && selectedGenre == "ALL"
                        val isAnchorFilter = isSelected || (tab == GameFilterTab.ALL && selectedGenre != "ALL")
                        TvChip(
                            text = label,
                            selected = isSelected,
                            scale = scale,
                            focusRequester = if (isAnchorFilter) filterRowFocusRequester else null,
                            onClick = {
                                selectedTab = tab
                                selectedGenre = "ALL"
                            },
                            modifier = Modifier.testTag("tv_filter_tab_${tab.name.lowercase()}")
                        )
                    }
                    items(genreOptions, key = { "tv_genre_${it.first}" }) { (code, label) ->
                        val isSelected = selectedGenre == code
                        TvChip(
                            text = label,
                            selected = isSelected,
                            scale = scale,
                            onClick = {
                                if (selectedGenre == code) {
                                    selectedGenre = "ALL"
                                    selectedTab = GameFilterTab.ALL
                                } else {
                                    selectedTab = GameFilterTab.ALL
                                    selectedGenre = code
                                }
                            },
                            modifier = Modifier.testTag("tv_genre_chip_${code.lowercase()}")
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            TvSegmentedControl(
                options = listOf(
                    stringResource(R.string.tv_lib_tab_games, games.size),
                    stringResource(R.string.tv_lib_tab_history)
                ),
                selectedIndex = if (subSection == TvLibrarySubSection.GAMES) 0 else 1,
                onSelect = { idx ->
                    subSection = if (idx == 0) TvLibrarySubSection.GAMES else TvLibrarySubSection.HISTORY
                },
                scale = scale * 0.92f
            )

            TvChip(
                text = if (isSyncingCatalog) {
                    stringResource(R.string.tv_lib_syncing)
                } else {
                    "↻ ${stringResource(R.string.tv_lib_sync_xbox)}"
                },
                selected = isSyncingCatalog,
                scale = scale * 0.92f,
                onClick = {
                    if (!isSyncingCatalog) {
                        GameLibraryRepository.syncLiveXboxCatalog(force = true, maxCatalogGames = 600)
                    }
                },
                modifier = Modifier.testTag("tv_lib_sync_btn")
            )

            TvChip(
                text = stringResource(R.string.tv_lib_add_game),
                selected = false,
                scale = scale * 0.92f,
                onClick = { showAddDialog = true },
                modifier = Modifier.testTag("tv_lib_add_game_btn")
            )
        }

        if (subSection == TvLibrarySubSection.HISTORY) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                SessionHistoryScreen(onLaunchGame = onLaunchGame)
            }
        } else {
            if (searchQuery.trim().length >= 2) {
                val storeBannerCorner = (11.dp * scale).coerceAtLeast(8.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(storeBannerCorner))
                        .background(Color(0xFF0E2A31))
                        .border(1.dp, TvCyan.copy(alpha = 0.4f), RoundedCornerShape(storeBannerCorner))
                        .gamepadClickable(
                            enabled = !isSearchingLiveXbox,
                            cornerRadius = storeBannerCorner,
                            focusBorderColor = TvCyan,
                            onClick = { GameLibraryRepository.searchMicrosoftXboxCatalog(searchQuery) }
                        )
                        .padding(
                            horizontal = (14.dp * scale).coerceAtLeast(10.dp),
                            vertical = (8.dp * scale).coerceAtLeast(6.dp)
                        ),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isSearchingLiveXbox) {
                            stringResource(R.string.tv_lib_searching_store, searchQuery)
                        } else {
                            stringResource(R.string.tv_lib_search_store_cta, searchQuery)
                        },
                        color = TvCyan,
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = (13.5f * scale).coerceAtLeast(11.5f).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (filteredGames.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy((12.dp * scale).coerceAtLeast(8.dp))
                    ) {
                        Text(
                            text = if (isSyncingCatalog && games.isEmpty()) {
                                stringResource(R.string.tv_lib_loading_catalog)
                            } else {
                                stringResource(R.string.tv_lib_empty_result)
                            },
                            color = TvMuted,
                            fontFamily = SpaceGroteskFontFamily,
                            fontSize = (18f * scale).coerceAtLeast(14f).sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (searchQuery.isNotBlank() || selectedTab != GameFilterTab.ALL || selectedGenre != "ALL") {
                            TvButton(
                                text = stringResource(R.string.tv_lib_clear_filter),
                                scale = scale,
                                focusRequester = defaultFocusRequester,
                                onClick = {
                                    searchQuery = ""
                                    selectedTab = GameFilterTab.ALL
                                    selectedGenre = "ALL"
                                }
                            )
                        }
                    }
                }
            } else {
                val gridState = rememberLazyGridState()
                var visibleLimit by remember(selectedTab, selectedGenre, searchQuery) {
                    mutableIntStateOf(42)
                }
                val displayedGames = remember(filteredGames, visibleLimit) {
                    if (filteredGames.size <= visibleLimit) filteredGames else filteredGames.take(visibleLimit)
                }
                val shouldLoadMore by remember(gridState, displayedGames.size, filteredGames.size) {
                    derivedStateOf {
                        if (displayedGames.size >= filteredGames.size) {
                            false
                        } else {
                            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                            lastVisible >= (displayedGames.size - 10).coerceAtLeast(0)
                        }
                    }
                }
                LaunchedEffect(shouldLoadMore) {
                    if (shouldLoadMore && visibleLimit < filteredGames.size) {
                        visibleLimit = (visibleLimit + 42).coerceAtMost(filteredGames.size)
                    }
                }

                // Lưới ảnh dọc nhiều cột theo bề ngang thật; hàng đầu nhấn ▲ lên hàng lọc
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    val gapDp = (14.dp * scale).coerceAtLeast(10.dp)
                    val targetTileW = (154.dp * scale).coerceIn(118.dp, 192.dp)
                    val columnCount = ((maxWidth.value + gapDp.value) / (targetTileW.value + gapDp.value))
                        .toInt()
                        .coerceIn(4, 7)

                    val restoreTargetIndex = remember(displayedGames, focusedGameId) {
                        val idx = if (!focusedGameId.isNullOrBlank()) {
                            displayedGames.indexOfFirst { it.id == focusedGameId }
                        } else {
                            -1
                        }
                        if (idx >= 0) idx else 0
                    }

                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(columnCount),
                        contentPadding = PaddingValues(
                            top = (6.dp * scale).coerceAtLeast(4.dp),
                            bottom = (14.dp * scale).coerceAtLeast(10.dp),
                            start = (4.dp * scale).coerceAtLeast(3.dp),
                            end = (4.dp * scale).coerceAtLeast(3.dp)
                        ),
                        horizontalArrangement = Arrangement.spacedBy(gapDp),
                        verticalArrangement = Arrangement.spacedBy(gapDp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("tv_library_grid")
                    ) {
                        itemsIndexed(
                            items = displayedGames,
                            key = { _, g -> "tv_lib_${g.id}" },
                            contentType = { _, _ -> "tv_game_portrait_card" }
                        ) { index, game ->
                            val isFav = game.id in favoriteIds
                            val isTopRow = index < columnCount
                            val itemRequester = remember(game.id) { FocusRequester() }
                            val effectiveRequester = if (index == restoreTargetIndex && defaultFocusRequester != null) {
                                defaultFocusRequester
                            } else {
                                itemRequester
                            }

                            TvLibraryPortraitCard(
                                game = game,
                                subtitle = game.localizedCategory(isEn),
                                isFavorite = isFav,
                                freeLabel = if (game.freeToPlay) freeShortBadge else null,
                                scale = scale,
                                focusRequester = effectiveRequester,
                                upFocusRequester = if (isTopRow) filterRowFocusRequester else null,
                                onFocused = {
                                    focusedGameId = game.id
                                    onRememberFocus(effectiveRequester)
                                    if (index >= displayedGames.size - 10 && visibleLimit < filteredGames.size) {
                                        visibleLimit = (visibleLimit + 42).coerceAtMost(filteredGames.size)
                                    }
                                },
                                onClick = { onLaunchGame(game.playUrl) },
                                onOpenDetails = { selectedDetailGame = game }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddGameDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { title, url ->
                GameLibraryRepository.addCustomGame(title, url)
                showAddDialog = false
            },
            onLaunchDirect = { game ->
                showAddDialog = false
                onLaunchGame(game.playUrl)
            }
        )
    }

    selectedDetailGame?.let { detailGame ->
        XboxGameDetailDialog(
            game = detailGame,
            isFavorite = detailGame.id in favoriteIds,
            isImportingCatalog = isSyncingCatalog,
            onToggleFavorite = { GameLibraryRepository.toggleFavorite(detailGame.id) },
            onDismiss = { selectedDetailGame = null },
            onPlay = {
                selectedDetailGame = null
                onLaunchGame(detailGame.playUrl)
            }
        )
    }
}

@Composable
private fun TvLibraryPortraitCard(
    game: GameBookmark,
    subtitle: String,
    isFavorite: Boolean,
    freeLabel: String?,
    scale: Float,
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester?,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onOpenDetails: () -> Unit
) {
    val context = LocalContext.current
    var isFocused by remember { mutableStateOf(false) }
    val showFocus = isFocused && (GamepadUiNavigation.isGamepadModeActive || GamepadUiNavigation.keepFocusVisibleInTvMode)

    val corner = (12.dp * scale).coerceAtLeast(9.dp)
    val cardShape = RoundedCornerShape(corner)

    val artworkUrl = remember(game.id, game.imageUrl, game.heroImageUrl) {
        game.imageUrl?.takeIf { it.isNotBlank() }
            ?: game.heroImageUrl?.takeIf { it.isNotBlank() }
    }
    val imageRequest = remember(artworkUrl) {
        artworkUrl?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(300, 400)
                .allowRgb565(true)
                .crossfade(false)
                .build()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (showFocus) 2f else 0f)
            .graphicsLayer {
                val factor = if (showFocus) 1.04f else 1f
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
            .then(
                if (upFocusRequester != null) {
                    Modifier.focusProperties { up = upFocusRequester }
                } else {
                    Modifier
                }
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
            .testTag("tv_lib_game_card_${game.id}")
    ) {
        // Ảnh bìa dọc (không gradient trang trí; nhãn phẳng có nền tối đọc rõ)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.78f)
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
                    fontSize = (26f * scale).coerceAtLeast(18f).sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            if (freeLabel != null || isFavorite) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding((7.dp * scale).coerceAtLeast(5.dp)),
                    horizontalArrangement = Arrangement.spacedBy((4.dp * scale).coerceAtLeast(3.dp)),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (freeLabel != null) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(TvBg.copy(alpha = 0.86f))
                                .border(1.dp, TvAccent.copy(alpha = 0.65f), CircleShape)
                                .padding(
                                    horizontal = (7.dp * scale).coerceAtLeast(5.dp),
                                    vertical = (2.dp * scale).coerceAtLeast(1.dp)
                                )
                        ) {
                            Text(
                                text = freeLabel,
                                color = TvAccent,
                                fontFamily = SpaceGroteskFontFamily,
                                fontSize = (10.5f * scale).coerceAtLeast(9.5f).sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                    if (isFavorite) {
                        Box(
                            modifier = Modifier
                                .size((22.dp * scale).coerceAtLeast(18.dp))
                                .clip(CircleShape)
                                .background(TvBg.copy(alpha = 0.86f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "★",
                                color = TvWarn,
                                fontSize = (13f * scale).coerceAtLeast(11f).sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }
        }

        // Tên game + thể loại nằm dưới bìa (tên đổi sang xanh accent khi đang chọn)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = (9.dp * scale).coerceAtLeast(7.dp),
                    vertical = (8.dp * scale).coerceAtLeast(6.dp)
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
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
                    color = if (showFocus) TvInk.copy(alpha = 0.82f) else TvMuted,
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = (11.5f * scale).coerceAtLeast(10f).sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width((4.dp * scale).coerceAtLeast(3.dp)))

            // Nút xem chi tiết nhỏ cho cảm ứng/chuột mà không cắt ngang đường di chuyển D-Pad giữa các bìa
            Box(
                modifier = Modifier
                    .size((24.dp * scale).coerceAtLeast(20.dp))
                    .clip(CircleShape)
                    .background(TvSurface2)
                    .clickable(onClick = onOpenDetails),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "ℹ",
                    color = TvMuted,
                    fontSize = (12f * scale).coerceAtLeast(10f).sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
