package com.example.data

import android.content.Context
import androidx.compose.runtime.Immutable
import com.example.ui.components.CustomGamepadButtonDef
import com.example.ui.components.GamepadButtonBehavior
import com.example.ui.components.parseButtonScales
import com.example.ui.components.serializeButtonBehaviors
import com.example.ui.components.serializeButtonOpacities
import com.example.ui.components.serializeButtonScales
import com.example.ui.components.serializeControlPositionsAndOffsets
import com.example.ui.components.serializeControlRatioOffsets
import com.example.ui.components.serializeCustomButtons
import com.example.ui.components.serializeHiddenButtons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

enum class AutoLayoutSource {
    COMMUNITY_BETTER_XCLOUD,
    AI_GITHUB,
    GENRE_AUTO
}

enum class DetectedGameGenre {
    FPS,
    ACTION_ADVENTURE,
    NARRATIVE,
    RACING,
    FIGHTING,
    SPORTS,
    RPG,
    STRATEGY,
    SIMULATION,
    PLATFORMER,
    SURVIVAL,
    HORROR_STEALTH,
    STANDARD
}

@Immutable
data class ResolvedAutoGamepadProfile(
    val source: AutoLayoutSource,
    val genre: DetectedGameGenre,
    val basePreset: GamepadLayoutPreset,
    val fingerCount: GamepadFingerCount = GamepadFingerCount.TWO,
    val matchedTitle: String = "",
    val author: String = "",
    val schemaVersion: Int = 2,
    val offsets: Map<String, Pair<Float, Float>> = emptyMap(),
    val absolutePositions: Map<String, Pair<Float, Float>> = emptyMap(),
    val portraitOffsets: Map<String, Pair<Float, Float>> = emptyMap(),
    val scales: Map<String, Float> = emptyMap(),
    val opacities: Map<String, Float> = emptyMap(),
    val hiddenButtons: Set<String> = emptySet(),
    val behaviors: Map<String, GamepadButtonBehavior> = emptyMap(),
    val toggleButtons: Set<String> = emptySet(),
    val analogSwipeTriggers: Boolean? = null,
    val abxySplit: Boolean = true,
    val dpadSplit: Boolean = false,
    val customButtons: List<CustomGamepadButtonDef> = emptyList()
) {
    fun buildBehaviorsMap(): Map<String, GamepadButtonBehavior> {
        val map = LinkedHashMap<String, GamepadButtonBehavior>(behaviors)
        for (nodeId in toggleButtons) {
            val prev = map[nodeId] ?: GamepadButtonBehavior()
            map[nodeId] = prev.copy(pressMode = GamepadButtonPressMode.TOGGLE_HOLD)
        }
        if (analogSwipeTriggers != null) {
            val ltPrev = map["btn_lt"] ?: GamepadButtonBehavior()
            if (ltPrev.analogSwipe == null) {
                map["btn_lt"] = ltPrev.copy(analogSwipe = analogSwipeTriggers)
            }
            val rtPrev = map["btn_rt"] ?: GamepadButtonBehavior()
            if (rtPrev.analogSwipe == null) {
                map["btn_rt"] = rtPrev.copy(analogSwipe = analogSwipeTriggers)
            }
        }
        return map
    }

    fun toPerGameSeed(forPortrait: Boolean = false): PerGameGamepadLayout {
        val serializedOffsets = if (forPortrait && portraitOffsets.isNotEmpty()) {
            serializeControlRatioOffsets(portraitOffsets)
        } else if (!forPortrait && absolutePositions.isNotEmpty()) {
            serializeControlPositionsAndOffsets(absolutePositions, offsets)
        } else {
            serializeControlRatioOffsets(offsets)
        }
        return PerGameGamepadLayout(
            offsets = serializedOffsets,
            scales = serializeButtonScales(scales),
            opacities = serializeButtonOpacities(opacities),
            haptics = "",
            behaviors = serializeButtonBehaviors(buildBehaviorsMap()),
            customButtons = serializeCustomButtons(customButtons),
            hiddenButtons = serializeHiddenButtons(hiddenButtons),
            abxySplit = abxySplit,
            dpadSplit = dpadSplit,
            userEdited = false
        )
    }
}

/**
 * Kho hồ sơ tay cầm ảo tự động theo game & thể loại (schemaVersion 2, tương thích ngược v1):
 * - Tải & lưu đệm danh sách tối ưu từng game từ kho `muitenvn/sever-ravno` (`docs/gamepad-layouts.json`).
 * - Hỗ trợ đầy đủ vị trí theo tỉ lệ màn hình (`offsets` / `portraitOffsets`), kích thước (`scales`),
 *   độ mờ (`opacities`), ẩn nút phụ (`hiddenButtons`), nút phím tắt (`customButtons`), hành vi bấm
 *   (`behaviors`), tách cụm `abxySplit` / `dpadSplit`.
 * - Rào chắn an toàn chặt chẽ:
 *   + Scale giới hạn 0.50..1.80, độ mờ 0.25..1.00, tỉ lệ vị trí nằm trong khung màn hình & tránh chồng đè.
 *   + Không bao giờ ẩn nút hệ thống thiết yếu (`btn_menu`, `btn_view`, `btn_xbox`).
 *   + Giới hạn tối đa 4 nút tùy chỉnh & 25 mục nút cấu hình mỗi hồ sơ; tối đa 1.5MB JSON.
 *   + Hồ sơ lỗi/sai cấu trúc bị bỏ qua an toàn và rơi về mặc định thể loại.
 */
object SmartGamepadLayoutCatalog {

    const val SEVER_RAVNO_LAYOUTS_RAW_URL =
        "https://raw.githubusercontent.com/muitenvn/sever-ravno/main/docs/gamepad-layouts.json"
    const val SEVER_RAVNO_LAYOUTS_PAGES_URL =
        "https://muitenvn.github.io/sever-ravno/gamepad-layouts.json"

    private const val PREFS_NAME = "cloudplay_gamepad_catalog"
    private const val KEY_LAYOUTS_JSON = "remote_gamepad_layouts_json_v1"
    private const val KEY_SYNCED_AT_MS = "remote_gamepad_layouts_synced_at_v1"
    private const val SYNC_INTERVAL_MS = 12L * 60L * 60L * 1000L // 12 giờ
    private const val MAX_JSON_BYTES = 1_500_000
    private const val MAX_CUSTOM_BUTTONS = 4
    private const val MAX_HIDDEN_BUTTONS = 6
    private const val MAX_NODES_PER_PROFILE = 25

    private const val MIN_SCALE = 0.50f
    private const val MAX_SCALE = 1.80f
    private const val MIN_OPACITY = 0.25f
    private const val MAX_OPACITY = 1.00f
    private const val MAX_OFFSET_RATIO = 0.80f
    private const val MIN_MAJOR_NODE_DISTANCE = 0.065f

    private val STANDARD_NODE_IDS = setOf(
        "btn_lt", "btn_lb", "btn_l3", "btn_r3", "btn_rb", "btn_rt",
        "btn_view", "btn_xbox", "btn_menu",
        "left_stick", "right_stick", "dpad",
        "dpad_up", "dpad_down", "dpad_left", "dpad_right",
        "abxy", "btn_a", "btn_b", "btn_x", "btn_y"
    )

    private val CUSTOM_NODE_IDS = setOf(
        "custom_1", "custom_2", "custom_3", "custom_4"
    )

    private val ALLOWED_NODE_IDS = STANDARD_NODE_IDS + CUSTOM_NODE_IDS

    // Tuyệt đối không cho phép hồ sơ tự động ẩn các nút hệ thống thiết yếu
    private val SYSTEM_PROTECTED_NODES = setOf(
        "btn_menu", "btn_view", "btn_xbox"
    )

    // Các nút điều khiển cốt lõi cũng không tự ẩn (riêng abxy chỉ ẩn khi tách cụm)
    private val CORE_PLAY_PROTECTED_NODES = setOf(
        "left_stick", "abxy"
    )

    private val TOGGLE_ELIGIBLE_NODES = setOf(
        "btn_lt", "btn_lb", "btn_l3", "btn_r3", "btn_rb", "btn_rt",
        "btn_a", "btn_b", "btn_x", "btn_y",
        "custom_1", "custom_2", "custom_3", "custom_4"
    )

    private val MAJOR_OVERLAP_CHECK_NODES = setOf(
        "btn_lt", "btn_rt", "left_stick", "right_stick", "dpad", "abxy", "custom_1", "custom_2", "custom_3", "custom_4"
    )

    // Mỏ neo tương đối chuẩn (0..1) của từng nút trên màn hình ngang
    private val DEFAULT_NODE_ANCHORS: Map<String, Pair<Float, Float>> = mapOf(
        "btn_lt" to (0.08f to 0.09f),
        "btn_lb" to (0.17f to 0.09f),
        "btn_l3" to (0.25f to 0.09f),
        "btn_r3" to (0.75f to 0.09f),
        "btn_rb" to (0.83f to 0.09f),
        "btn_rt" to (0.92f to 0.09f),
        "btn_view" to (0.39f to 0.06f),
        "btn_xbox" to (0.48f to 0.06f),
        "btn_menu" to (0.57f to 0.06f),
        "left_stick" to (0.11f to 0.78f),
        "dpad" to (0.26f to 0.80f),
        "dpad_up" to (0.26f to 0.72f),
        "dpad_down" to (0.26f to 0.88f),
        "dpad_left" to (0.21f to 0.80f),
        "dpad_right" to (0.31f to 0.80f),
        "right_stick" to (0.74f to 0.80f),
        "abxy" to (0.89f to 0.78f),
        "btn_y" to (0.89f to 0.66f),
        "btn_a" to (0.89f to 0.90f),
        "btn_x" to (0.83f to 0.78f),
        "btn_b" to (0.95f to 0.78f),
        "custom_1" to (0.50f to 0.50f),
        "custom_2" to (0.50f to 0.50f),
        "custom_3" to (0.50f to 0.50f),
        "custom_4" to (0.50f to 0.50f)
    )

    // Nguồn duy nhất cho kích thước gốc (dp) của nút tùy chỉnh & mọi nút để kiểm tra va chạm đồng nhất giữa runtime/catalog/test
    internal const val CUSTOM_PILL_BASE_WIDTH_DP = 62f
    internal const val CUSTOM_PILL_BASE_HEIGHT_DP = 36f
    internal const val CUSTOM_ROUND_BASE_SIZE_DP = 46f

    internal val NODE_BASE_SIZES_DP: Map<String, Pair<Float, Float>> = mapOf(
        "btn_lt" to (68f to 44f),
        "btn_rt" to (68f to 44f),
        "btn_lb" to (60f to 40f),
        "btn_rb" to (60f to 40f),
        "btn_l3" to (48f to 38f),
        "btn_r3" to (48f to 38f),
        "btn_view" to (62f to 28f),
        "btn_xbox" to (32f to 32f),
        "btn_menu" to (66f to 28f),
        "left_stick" to (122f to 122f),
        "right_stick" to (122f to 122f),
        "dpad" to (104f to 104f),
        "dpad_up" to (38f to 38f),
        "dpad_down" to (38f to 38f),
        "dpad_left" to (38f to 38f),
        "dpad_right" to (38f to 38f),
        "abxy" to (132f to 132f),
        "btn_y" to (46f to 46f),
        "btn_a" to (46f to 46f),
        "btn_x" to (46f to 46f),
        "btn_b" to (46f to 46f),
        "custom_1" to (CUSTOM_PILL_BASE_WIDTH_DP to CUSTOM_PILL_BASE_HEIGHT_DP),
        "custom_2" to (CUSTOM_PILL_BASE_WIDTH_DP to CUSTOM_PILL_BASE_HEIGHT_DP),
        "custom_3" to (CUSTOM_PILL_BASE_WIDTH_DP to CUSTOM_PILL_BASE_HEIGHT_DP),
        "custom_4" to (CUSTOM_PILL_BASE_WIDTH_DP to CUSTOM_PILL_BASE_HEIGHT_DP)
    )

    private val SPLIT_ABXY_NODE_IDS = setOf("btn_a", "btn_b", "btn_x", "btn_y")
    private val SPLIT_DPAD_NODE_IDS = setOf("dpad_up", "dpad_down", "dpad_left", "dpad_right")

    // Dấu vân tay của các bản gieo tự động v1 cũ (chưa từng chỉnh tay) để tự nâng cấp lên v2
    private val LEGACY_V1_GENRE_SCALE_MAPS: List<Map<String, Float>> = listOf(
        mapOf("btn_lt" to 1.15f, "btn_rt" to 1.18f, "btn_l3" to 1.10f, "btn_r3" to 1.10f),
        mapOf("btn_lt" to 1.22f, "btn_rt" to 1.25f, "left_stick" to 1.14f, "right_stick" to 0.85f, "dpad" to 0.90f),
        mapOf("dpad" to 1.22f, "abxy" to 1.18f, "right_stick" to 0.82f, "btn_l3" to 0.86f, "btn_r3" to 0.86f),
        mapOf("left_stick" to 1.14f, "abxy" to 1.12f, "btn_rt" to 1.14f, "right_stick" to 0.88f),
        mapOf("btn_l3" to 0.90f, "btn_r3" to 0.90f)
    )

    @Volatile
    private var cacheLoaded: Boolean = false

    @Volatile
    private var lastAttemptedSyncMs: Long = 0L

    @Volatile
    private var remoteLookupByKey: Map<String, ResolvedAutoGamepadProfile> = emptyMap()

    private val _catalogVersion = MutableStateFlow(0)
    val catalogVersion: StateFlow<Int> = _catalogVersion.asStateFlow()

    /**
     * Nhận diện bản lưu PerGameGamepadLayout cũ là bản gieo tự động v1 (người dùng chưa chỉnh tay)
     * để tự nâng cấp sang v2 mà không bao giờ ghi đè chỉnh tay thật sự của người dùng.
     */
    fun isUntouchedV1AutoSeed(layout: PerGameGamepadLayout): Boolean {
        if (!layout.userEdited) return true
        if (layout.offsets.isNotBlank() ||
            layout.opacities.isNotBlank() ||
            layout.haptics.isNotBlank() ||
            layout.customButtons.isNotBlank() ||
            layout.hiddenButtons.isNotBlank() ||
            layout.abxySplit ||
            layout.dpadSplit
        ) {
            return false
        }
        val behaviorOk = layout.behaviors.isBlank() ||
            layout.behaviors == "btn_lt:NORMAL|10|1||1.0|1.0|0|1|-1,-1,-1,-1;btn_rt:NORMAL|10|1||1.0|1.0|0|1|-1,-1,-1,-1" ||
            layout.behaviors == "btn_rt:NORMAL|10|1||1.0|1.0|0|1|-1,-1,-1,-1;btn_lt:NORMAL|10|1||1.0|1.0|0|1|-1,-1,-1,-1"
        if (!behaviorOk) return false
        val parsedScales = parseButtonScales(layout.scales)
        if (parsedScales.isEmpty()) return true
        return LEGACY_V1_GENRE_SCALE_MAPS.any { v1Map ->
            v1Map.size == parsedScales.size &&
                v1Map.all { (k, v) ->
                    val actual = parsedScales[k] ?: return@all false
                    abs(actual - v) <= 0.02f
                }
        }
    }

    fun ensureLoadedFromCache(context: Context) {
        if (cacheLoaded) return
        synchronized(this) {
            if (cacheLoaded) return
            try {
                val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val cached = sp.getString(KEY_LAYOUTS_JSON, null)
                if (!cached.isNullOrBlank()) {
                    val parsed = parseCatalogJson(cached)
                    if (parsed.isNotEmpty()) {
                        remoteLookupByKey = parsed
                        _catalogVersion.value = _catalogVersion.value + 1
                    }
                }
            } catch (_: Exception) {
            } finally {
                cacheLoaded = true
            }
        }
    }

    suspend fun ensureSyncedAsync(context: Context, force: Boolean = false) {
        ensureLoadedFromCache(context)
        val appCtx = context.applicationContext
        val now = System.currentTimeMillis()
        if (!force) {
            val sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lastSynced = sp.getLong(KEY_SYNCED_AT_MS, 0L)
            if (now - lastSynced < SYNC_INTERVAL_MS && remoteLookupByKey.isNotEmpty()) return
            if (now - lastAttemptedSyncMs < 15L * 60L * 1000L) return
        }
        lastAttemptedSyncMs = now

        val downloaded = withContext(Dispatchers.IO) {
            val urls = listOf(SEVER_RAVNO_LAYOUTS_RAW_URL, SEVER_RAVNO_LAYOUTS_PAGES_URL)
            for (url in urls) {
                try {
                    val raw = downloadText(url, timeoutMs = 4000) ?: continue
                    val parsed = parseCatalogJson(raw)
                    if (parsed.isNotEmpty()) {
                        return@withContext raw to parsed
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                }
            }
            null
        } ?: return

        val (rawJson, parsedMap) = downloaded
        remoteLookupByKey = parsedMap
        _catalogVersion.value = _catalogVersion.value + 1
        try {
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAYOUTS_JSON, rawJson)
                .putLong(KEY_SYNCED_AT_MS, System.currentTimeMillis())
                .apply()
        } catch (_: Exception) {
        }
    }

    fun defaultFingerCountFor(genre: DetectedGameGenre): GamepadFingerCount {
        return GamepadGenreFingerProfiles.defaultFingerCountFor(genre)
    }

    fun parseGenreCode(raw: String?): DetectedGameGenre {
        return GamepadGenreFingerProfiles.parseGenreCode(raw)
    }

    fun resolveAutoProfile(
        gameKey: String?,
        gameDisplayName: String?,
        gameUrl: String?,
        genreOverride: DetectedGameGenre? = null,
        fingerCount: GamepadFingerCount? = null
    ): ResolvedAutoGamepadProfile? {
        val normKey = SettingsRepository.normalizeGameLayoutKey(gameKey)
        val productId = GameLibraryRepository.extractProductId(gameUrl).uppercase(Locale.ROOT)
        val normTitle = SettingsRepository.normalizeGameLayoutKey(gameDisplayName)
        if (genreOverride == null && normKey.isEmpty() && productId.isEmpty() && normTitle.isEmpty()) return null

        // 1. Nếu người dùng tự chọn thể loại riêng cho game này -> ưu tiên tuyệt đối
        if (genreOverride != null) {
            val resolvedFingers = fingerCount ?: defaultFingerCountFor(genreOverride)
            return buildDefaultGenreProfile(
                genre = genreOverride,
                title = gameDisplayName.orEmpty(),
                fingerCount = resolvedFingers
            )
        }

        val detectedGenre = detectGameGenre(normKey, gameDisplayName, gameUrl)

        // 2. Tra cứu hồ sơ cộng đồng / AI từ máy chủ sever-ravno (tương thích ngược)
        val lookup = remoteLookupByKey
        if (lookup.isNotEmpty()) {
            val candidates = buildList {
                if (productId.isNotEmpty()) add(productId.lowercase(Locale.ROOT))
                if (normKey.isNotEmpty()) add(normKey)
                if (normTitle.isNotEmpty()) add(normTitle)
            }
            for (cand in candidates) {
                val remote = lookup[cand] ?: continue
                val effectiveGenre = if (remote.genre == DetectedGameGenre.STANDARD && detectedGenre != DetectedGameGenre.STANDARD) {
                    detectedGenre
                } else {
                    remote.genre
                }
                val resolvedFingers = fingerCount ?: defaultFingerCountFor(effectiveGenre)
                return if (remote.source == AutoLayoutSource.GENRE_AUTO) {
                    buildDefaultGenreProfile(
                        genre = effectiveGenre,
                        title = remote.matchedTitle.ifBlank { gameDisplayName.orEmpty() },
                        fingerCount = resolvedFingers
                    )
                } else {
                    // Giữ tinh chỉnh cộng đồng/AI nhưng không ẩn nút và luôn ghép đủ bố cục vị trí theo thể loại × số ngón
                    val baseRemote = remote.copy(
                        genre = effectiveGenre,
                        fingerCount = resolvedFingers,
                        hiddenButtons = emptySet()
                    )
                    GamepadGenreFingerProfiles.applyFingerCountToProfile(baseRemote, resolvedFingers)
                        .copy(fingerCount = resolvedFingers)
                }
            }
        }

        val resolvedFingers = fingerCount ?: defaultFingerCountFor(detectedGenre)
        return buildDefaultGenreProfile(
            genre = detectedGenre,
            title = gameDisplayName.orEmpty(),
            fingerCount = resolvedFingers
        )
    }

    fun detectGameGenre(
        normKey: String,
        gameDisplayName: String?,
        gameUrl: String?
    ): DetectedGameGenre {
        return GamepadGenreFingerProfiles.detectGenre(normKey, gameDisplayName, gameUrl)
    }

    fun buildProfileForPreset(
        preset: GamepadLayoutPreset,
        title: String = "",
        fingerCount: GamepadFingerCount? = null
    ): ResolvedAutoGamepadProfile {
        val genre = when (preset) {
            GamepadLayoutPreset.FPS_PRO -> DetectedGameGenre.FPS
            GamepadLayoutPreset.RACING -> DetectedGameGenre.RACING
            GamepadLayoutPreset.FIGHTING -> DetectedGameGenre.FIGHTING
            GamepadLayoutPreset.SPORTS -> DetectedGameGenre.SPORTS
            GamepadLayoutPreset.COMPACT -> DetectedGameGenre.RPG
            GamepadLayoutPreset.STANDARD -> DetectedGameGenre.STANDARD
        }
        return buildDefaultGenreProfile(
            genre = genre,
            title = title,
            fingerCount = fingerCount ?: defaultFingerCountFor(genre)
        )
    }

    fun buildDefaultGenreProfile(
        genre: DetectedGameGenre,
        title: String = "",
        fingerCount: GamepadFingerCount = defaultFingerCountFor(genre)
    ): ResolvedAutoGamepadProfile {
        return GamepadGenreFingerProfiles.buildProfile(
            genre = genre,
            fingerCount = fingerCount,
            title = title
        ).copy(fingerCount = fingerCount)
    }

    internal fun parseCatalogJson(rawJson: String): Map<String, ResolvedAutoGamepadProfile> {
        if (rawJson.isBlank() || rawJson.length > MAX_JSON_BYTES) return emptyMap()
        val result = mutableMapOf<String, ResolvedAutoGamepadProfile>()
        val root = try {
            JSONObject(rawJson)
        } catch (_: Exception) {
            return emptyMap()
        }
        val schemaVersion = root.optInt("schemaVersion", 1).coerceIn(1, 2)
        val items = root.optJSONArray("games") ?: return emptyMap()
        for (i in 0 until items.length()) {
            val obj = items.optJSONObject(i) ?: continue
            val profile = runCatching { parseSingleProfile(obj, schemaVersion) }.getOrNull() ?: continue
            val keysArray = obj.optJSONArray("keys") ?: JSONArray()
            for (kIdx in 0 until keysArray.length()) {
                val rawKey = keysArray.optString(kIdx, "").trim().lowercase(Locale.ROOT)
                val normalized = SettingsRepository.normalizeGameLayoutKey(rawKey)
                if (rawKey.isNotEmpty()) result[rawKey] = profile
                if (normalized.isNotEmpty()) result[normalized] = profile
            }
            val pid = obj.optString("productId", "").trim().lowercase(Locale.ROOT)
            if (pid.isNotEmpty()) result[pid] = profile
            val titleKey = SettingsRepository.normalizeGameLayoutKey(profile.matchedTitle)
            if (titleKey.isNotEmpty()) result[titleKey] = profile
        }
        return result
    }

    private fun parseSingleProfile(
        obj: JSONObject,
        catalogSchemaVersion: Int
    ): ResolvedAutoGamepadProfile? {
        val title = obj.optString("title", "").trim().take(80)
        val sourceRaw = obj.optString("source", "").trim().lowercase(Locale.ROOT)
        val source = when (sourceRaw) {
            "community_better_xcloud", "community" -> AutoLayoutSource.COMMUNITY_BETTER_XCLOUD
            "ai_github", "gemini", "ai" -> AutoLayoutSource.AI_GITHUB
            else -> AutoLayoutSource.GENRE_AUTO
        }
        val genreRaw = obj.optString("genre", "STANDARD").trim().uppercase(Locale.ROOT)
        val genre = GamepadGenreFingerProfiles.parseGenreCode(genreRaw)
        val presetRaw = obj.optString("basePreset", "").trim().uppercase(Locale.ROOT)
        val basePreset = try {
            if (presetRaw.isNotEmpty()) GamepadLayoutPreset.valueOf(presetRaw) else presetForGenre(genre)
        } catch (_: Exception) {
            presetForGenre(genre)
        }

        val abxySplit = obj.optBoolean("abxySplit", false)
        val dpadSplit = obj.optBoolean("dpadSplit", false)

        val customButtons = mutableListOf<CustomGamepadButtonDef>()
        val customInlineOffsets = mutableMapOf<String, Pair<Float, Float>>()
        val customInlineScales = mutableMapOf<String, Float>()
        val seenCombos = mutableSetOf<Set<Int>>()
        obj.optJSONArray("customButtons")?.let { cArr ->
            for (idx in 0 until minOf(cArr.length(), MAX_CUSTOM_BUTTONS)) {
                val cObj = cArr.optJSONObject(idx) ?: continue
                val targets = mutableSetOf<Int>()
                cObj.optJSONArray("buttons")?.let { bArr ->
                    for (bIdx in 0 until bArr.length()) {
                        val b = bArr.optInt(bIdx, -1)
                        if (b in 0..16 && targets.size < 3) targets.add(b)
                    }
                }
                if (targets.isNotEmpty() && seenCombos.add(targets.toSet())) {
                    val requestedId = cObj.optString("id", "").trim()
                    val customId = if (requestedId in CUSTOM_NODE_IDS && customButtons.none { it.id == requestedId }) {
                        requestedId
                    } else {
                        (1..MAX_CUSTOM_BUTTONS)
                            .map { "custom_$it" }
                            .firstOrNull { cid -> customButtons.none { it.id == cid } }
                            ?: "custom_${customButtons.size + 1}"
                    }
                    customButtons.add(
                        CustomGamepadButtonDef(
                            id = customId,
                            isRound = cObj.optBoolean("isRound", true),
                            targetButtons = targets
                        )
                    )
                    parseOffsetEntry(cObj.opt("offset"))?.let { customInlineOffsets[customId] = it }
                    val inlineScale = cObj.optDouble("scale", Double.NaN)
                    if (!inlineScale.isNaN() && inlineScale.isFinite()) {
                        customInlineScales[customId] = inlineScale.toFloat().coerceIn(MIN_SCALE, MAX_SCALE)
                    }
                }
            }
        }
        val activeCustomIds = customButtons.map { it.id }.toSet()

        val scales = LinkedHashMap<String, Float>()
        customInlineScales.forEach { (k, v) -> scales[k] = v }
        obj.optJSONObject("scales")?.let { sObj ->
            val it = sObj.keys()
            while (it.hasNext() && scales.size < MAX_NODES_PER_PROFILE) {
                val nodeId = it.next()
                if (isAllowedNodeId(nodeId, activeCustomIds)) {
                    val v = sObj.optDouble(nodeId, Double.NaN)
                    if (!v.isNaN() && v.isFinite()) {
                        scales[nodeId] = v.toFloat().coerceIn(MIN_SCALE, MAX_SCALE)
                    }
                }
            }
        }

        val opacities = LinkedHashMap<String, Float>()
        obj.optJSONObject("opacities")?.let { oObj ->
            val it = oObj.keys()
            while (it.hasNext() && opacities.size < MAX_NODES_PER_PROFILE) {
                val nodeId = it.next()
                if (isAllowedNodeId(nodeId, activeCustomIds)) {
                    val v = oObj.optDouble(nodeId, Double.NaN)
                    if (!v.isNaN() && v.isFinite()) {
                        opacities[nodeId] = v.toFloat().coerceIn(MIN_OPACITY, MAX_OPACITY)
                    }
                }
            }
        }

        val behaviors = LinkedHashMap<String, GamepadButtonBehavior>()
        obj.optJSONObject("behaviors")?.let { bObj ->
            val it = bObj.keys()
            while (it.hasNext() && behaviors.size < MAX_NODES_PER_PROFILE) {
                val nodeId = it.next()
                if (!isAllowedNodeId(nodeId, activeCustomIds)) continue
                val entry = bObj.optJSONObject(nodeId) ?: continue
                parseBehaviorEntry(entry)?.let { b ->
                    if (!b.isDefault()) behaviors[nodeId] = b
                }
            }
        }

        val rawOffsets = LinkedHashMap<String, Pair<Float, Float>>()
        customInlineOffsets.forEach { (k, v) -> rawOffsets[k] = v }
        obj.optJSONObject("offsets")?.let { offObj ->
            val it = offObj.keys()
            while (it.hasNext() && rawOffsets.size < MAX_NODES_PER_PROFILE) {
                val nodeId = it.next()
                if (isAllowedNodeId(nodeId, activeCustomIds)) {
                    parseOffsetEntry(offObj.opt(nodeId))?.let { rawOffsets[nodeId] = it }
                }
            }
        }
        val offsets = sanitizeAndValidateOffsets(rawOffsets, scales, behaviors)

        val rawPortraitOffsets = LinkedHashMap<String, Pair<Float, Float>>()
        obj.optJSONObject("portraitOffsets")?.let { pOffObj ->
            val it = pOffObj.keys()
            while (it.hasNext() && rawPortraitOffsets.size < MAX_NODES_PER_PROFILE) {
                val nodeId = it.next()
                if (isAllowedNodeId(nodeId, activeCustomIds)) {
                    parseOffsetEntry(pOffObj.opt(nodeId))?.let { rawPortraitOffsets[nodeId] = it }
                }
            }
        }
        val portraitOffsets = sanitizeAndValidateOffsets(rawPortraitOffsets, scales, behaviors)

        val hidden = LinkedHashSet<String>()
        obj.optJSONArray("hiddenButtons")?.let { hArr ->
            for (idx in 0 until hArr.length()) {
                val nodeId = hArr.optString(idx, "").trim()
                val protectedCore = nodeId in CORE_PLAY_PROTECTED_NODES && !(nodeId == "abxy" && abxySplit)
                if (nodeId in STANDARD_NODE_IDS &&
                    nodeId !in SYSTEM_PROTECTED_NODES &&
                    !protectedCore &&
                    hidden.size < MAX_HIDDEN_BUTTONS
                ) {
                    hidden.add(nodeId)
                }
            }
        }

        val toggles = LinkedHashSet<String>()
        obj.optJSONArray("toggleButtons")?.let { tArr ->
            for (idx in 0 until tArr.length()) {
                val nodeId = tArr.optString(idx, "").trim()
                if (nodeId in TOGGLE_ELIGIBLE_NODES && isAllowedNodeId(nodeId, activeCustomIds)) {
                    toggles.add(nodeId)
                }
            }
        }

        val analogSwipeTriggers: Boolean? = if (obj.has("analogSwipeTriggers") && !obj.isNull("analogSwipeTriggers")) {
            obj.optBoolean("analogSwipeTriggers")
        } else null

        val profileSchemaVersion = obj.optInt("schemaVersion", catalogSchemaVersion).coerceIn(1, 2)
        val hasV2RichData = offsets.isNotEmpty() ||
            portraitOffsets.isNotEmpty() ||
            opacities.isNotEmpty() ||
            behaviors.isNotEmpty() ||
            abxySplit ||
            dpadSplit

        // Tương thích ngược v1 -> v2: nếu hồ sơ từ tệp v1 cũ chưa có vị trí/hành vi v2,
        // tự ghép nền thể loại v2 ở dưới và giữ nguyên các tinh chỉnh riêng của hồ sơ đó ở trên.
        val parsed = ResolvedAutoGamepadProfile(
            source = source,
            genre = genre,
            basePreset = basePreset,
            matchedTitle = title,
            author = obj.optString("author", "").trim().take(48),
            schemaVersion = profileSchemaVersion,
            offsets = offsets,
            portraitOffsets = portraitOffsets,
            scales = scales,
            opacities = opacities,
            hiddenButtons = hidden,
            behaviors = behaviors,
            toggleButtons = toggles,
            analogSwipeTriggers = analogSwipeTriggers,
            abxySplit = abxySplit,
            dpadSplit = dpadSplit,
            customButtons = customButtons
        )

        return if (!hasV2RichData && genre != DetectedGameGenre.STANDARD) {
            if (source == AutoLayoutSource.GENRE_AUTO) {
                buildDefaultGenreProfile(genre, title)
            } else {
                mergeWithV2GenreBaseline(parsed)
            }
        } else {
            parsed
        }
    }

    private fun mergeWithV2GenreBaseline(profile: ResolvedAutoGamepadProfile): ResolvedAutoGamepadProfile {
        val base = buildDefaultGenreProfile(profile.genre, profile.matchedTitle)
        val mergedScales = LinkedHashMap<String, Float>(base.scales).apply {
            putAll(profile.scales)
        }
        val mergedHidden = LinkedHashSet<String>(base.hiddenButtons).apply {
            addAll(profile.hiddenButtons)
            removeAll(SYSTEM_PROTECTED_NODES)
        }.take(MAX_HIDDEN_BUTTONS).toSet()
        val mergedBehaviors = LinkedHashMap<String, GamepadButtonBehavior>(base.behaviors).apply {
            putAll(profile.behaviors)
        }
        val mergedToggles = LinkedHashSet<String>(base.toggleButtons).apply {
            addAll(profile.toggleButtons)
        }
        val mergedCustoms = if (profile.customButtons.isNotEmpty()) profile.customButtons else base.customButtons
        val mergedOffsets = LinkedHashMap<String, Pair<Float, Float>>(base.offsets).apply {
            putAll(profile.offsets)
            val activeCustomIds = mergedCustoms.map { it.id }.toSet()
            keys.retainAll { isAllowedNodeId(it, activeCustomIds) }
        }
        val mergedPortraitOffsets = LinkedHashMap<String, Pair<Float, Float>>(base.portraitOffsets).apply {
            putAll(profile.portraitOffsets)
            val activeCustomIds = mergedCustoms.map { it.id }.toSet()
            keys.retainAll { isAllowedNodeId(it, activeCustomIds) }
        }
        return profile.copy(
            schemaVersion = 2,
            offsets = sanitizeAndValidateOffsets(mergedOffsets, mergedScales, mergedBehaviors),
            portraitOffsets = sanitizeAndValidateOffsets(mergedPortraitOffsets, mergedScales, mergedBehaviors),
            scales = mergedScales,
            opacities = if (profile.opacities.isNotEmpty()) profile.opacities else base.opacities,
            hiddenButtons = mergedHidden,
            behaviors = mergedBehaviors,
            toggleButtons = mergedToggles,
            analogSwipeTriggers = profile.analogSwipeTriggers ?: base.analogSwipeTriggers,
            abxySplit = profile.abxySplit || base.abxySplit,
            dpadSplit = profile.dpadSplit || base.dpadSplit,
            customButtons = mergedCustoms
        )
    }

    private fun isAllowedNodeId(nodeId: String, activeCustomIds: Set<String>): Boolean {
        return nodeId in STANDARD_NODE_IDS || nodeId in activeCustomIds
    }

    private fun parseOffsetEntry(raw: Any?): Pair<Float, Float>? {
        val (dx, dy) = when (raw) {
            is JSONArray -> {
                if (raw.length() < 2) return null
                raw.optDouble(0, Double.NaN) to raw.optDouble(1, Double.NaN)
            }
            is JSONObject -> {
                raw.optDouble("x", Double.NaN) to raw.optDouble("y", Double.NaN)
            }
            else -> return null
        }
        if (dx.isNaN() || dy.isNaN() || !dx.isFinite() || !dy.isFinite()) return null
        val cx = dx.toFloat().coerceIn(-MAX_OFFSET_RATIO, MAX_OFFSET_RATIO)
        val cy = dy.toFloat().coerceIn(-MAX_OFFSET_RATIO, MAX_OFFSET_RATIO)
        return cx to cy
    }

    private fun parseBehaviorEntry(entry: JSONObject): GamepadButtonBehavior? {
        val rawMode = (entry.optString("pressMode", "").ifBlank { entry.optString("mode", "") })
            .trim()
            .uppercase(Locale.ROOT)
        val pressMode = when (rawMode) {
            "TOGGLE", "TOGGLE_HOLD", "HOLD" -> GamepadButtonPressMode.TOGGLE_HOLD
            "TURBO" -> GamepadButtonPressMode.TURBO
            "", "NORMAL" -> GamepadButtonPressMode.NORMAL
            else -> GamepadButtonPressMode.NORMAL
        }
        val turboHz = entry.optInt("turboHz", 10).coerceIn(5, 20)
        val analogSwipe: Boolean? = if (entry.has("analogSwipe") && !entry.isNull("analogSwipe")) {
            entry.optBoolean("analogSwipe")
        } else null
        val wRaw = entry.optDouble("widthScale", 1.0)
        val hRaw = entry.optDouble("heightScale", 1.0)
        val wScale = if (wRaw.isFinite()) wRaw.toFloat().coerceIn(0.60f, 1.80f) else 1.0f
        val hScale = if (hRaw.isFinite()) hRaw.toFloat().coerceIn(0.60f, 1.80f) else 1.0f
        return GamepadButtonBehavior(
            pressMode = pressMode,
            turboHz = turboHz,
            analogSwipe = analogSwipe,
            widthScale = wScale,
            heightScale = hScale
        )
    }

    /**
     * Bảo đảm mọi vị trí theo tỉ lệ nằm gọn trong khung màn hình [0.04..0.96]
     * và kiểm tra va chạm hình chữ nhật (AABB) theo đúng kích thước thực tế (scale × bề ngang × bề dọc)
     * cho tất cả nút (kể cả ABXY tách rời, cò vai, L3/R3, nút tùy chỉnh). Nếu bị chồng, tự đẩy nhẹ tách ra.
     */
    internal fun sanitizeAndValidateOffsets(
        rawOffsets: Map<String, Pair<Float, Float>>,
        scales: Map<String, Float> = emptyMap(),
        behaviors: Map<String, GamepadButtonBehavior> = emptyMap()
    ): Map<String, Pair<Float, Float>> {
        if (rawOffsets.isEmpty()) return emptyMap()

        val refW = 800f
        val refH = 390f
        val gapX = 8f / refW
        val gapY = 8f / refH

        data class PlacedNode(
            val id: String,
            var cx: Float,
            var cy: Float,
            val halfW: Float,
            val halfH: Float
        )

        fun areMutuallyExclusive(a: String, b: String): Boolean {
            if ((a == "abxy" && b in SPLIT_ABXY_NODE_IDS) || (b == "abxy" && a in SPLIT_ABXY_NODE_IDS)) return true
            if ((a == "dpad" && b in SPLIT_DPAD_NODE_IDS) || (b == "dpad" && a in SPLIT_DPAD_NODE_IDS)) return true
            return false
        }

        val safe = LinkedHashMap<String, Pair<Float, Float>>()
        val placed = mutableListOf<PlacedNode>()

        for ((nodeId, pair) in rawOffsets) {
            val anchor = DEFAULT_NODE_ANCHORS[nodeId] ?: continue
            val baseSize = NODE_BASE_SIZES_DP[nodeId] ?: (46f to 46f)
            val nodeScale = (scales[nodeId] ?: 1.0f).coerceIn(MIN_SCALE, MAX_SCALE)
            val beh = behaviors[nodeId]
            val wScale = (beh?.widthScale ?: 1.0f).coerceIn(0.65f, 1.65f)
            val hScale = (beh?.heightScale ?: 1.0f).coerceIn(0.65f, 1.65f)

            val effW = (nodeScale * wScale).coerceIn(0.45f, 2.15f)
            val effH = (nodeScale * hScale).coerceIn(0.45f, 2.15f)
            val halfW = ((baseSize.first * effW) / refW) * 0.5f
            val halfH = ((baseSize.second * effH) / refH) * 0.5f
            val minX = (0.04f + halfW).coerceAtMost(0.45f)
            val maxX = (0.96f - halfW).coerceAtLeast(0.55f)
            val minY = (0.04f + halfH).coerceAtMost(0.45f)
            val maxY = (0.96f - halfH).coerceAtLeast(0.55f)

            val clampedDx = pair.first.coerceIn(-MAX_OFFSET_RATIO, MAX_OFFSET_RATIO)
            val clampedDy = pair.second.coerceIn(-MAX_OFFSET_RATIO, MAX_OFFSET_RATIO)
            var cx = (anchor.first + clampedDx).coerceIn(minX, maxX)
            var cy = (anchor.second + clampedDy).coerceIn(minY, maxY)

            // Đẩy nhẹ nếu đè lên bất kỳ nút nào đã đặt trước đó (tối đa 4 vòng hội tụ)
            repeat(4) {
                var nudged = false
                for (other in placed) {
                    if (areMutuallyExclusive(nodeId, other.id)) continue
                    val reqX = halfW + other.halfW + gapX
                    val reqY = halfH + other.halfH + gapY
                    val distX = cx - other.cx
                    val distY = cy - other.cy
                    val overlapX = reqX - abs(distX)
                    val overlapY = reqY - abs(distY)
                    if (overlapX > 0.001f && overlapY > 0.001f) {
                        if (overlapX < overlapY) {
                            val dir = if (distX >= 0f) 1f else -1f
                            cx = (cx + dir * (overlapX + 0.002f)).coerceIn(minX, maxX)
                        } else {
                            val dir = if (distY >= 0f) 1f else -1f
                            cy = (cy + dir * (overlapY + 0.002f)).coerceIn(minY, maxY)
                        }
                        nudged = true
                    }
                }
                if (!nudged) return@repeat
            }

            placed.add(PlacedNode(nodeId, cx, cy, halfW, halfH))

            val finalDx = (cx - anchor.first).coerceIn(-MAX_OFFSET_RATIO, MAX_OFFSET_RATIO)
            val finalDy = (cy - anchor.second).coerceIn(-MAX_OFFSET_RATIO, MAX_OFFSET_RATIO)
            if (abs(finalDx) >= 0.004f || abs(finalDy) >= 0.004f) {
                safe[nodeId] = finalDx to finalDy
            }
        }
        return safe
    }

    /**
     * Bảo đảm mọi tọa độ tâm tuyệt đối (0..1) nằm gọn trong khung màn hình ngang,
     * tránh thanh hệ thống trên giữa (View / Ravno Guide / Menu / Cài đặt)
     * và không va chạm AABB theo kích thước thực tế (scale × widthScale × heightScale).
     */
    internal fun sanitizeAndValidateAbsolutePositions(
        rawPositions: Map<String, Pair<Float, Float>>,
        scales: Map<String, Float> = emptyMap(),
        behaviors: Map<String, GamepadButtonBehavior> = emptyMap()
    ): Map<String, Pair<Float, Float>> {
        if (rawPositions.isEmpty()) return emptyMap()

        val refW = 800f
        val refH = 390f
        val gapX = 8f / refW
        val gapY = 8f / refH

        data class PlacedNode(
            val id: String,
            var cx: Float,
            var cy: Float,
            val halfW: Float,
            val halfH: Float,
            val minX: Float,
            val maxX: Float,
            val minY: Float,
            val maxY: Float,
            val fixed: Boolean = false
        )

        fun areMutuallyExclusive(a: String, b: String): Boolean {
            if ((a == "abxy" && b in SPLIT_ABXY_NODE_IDS) || (b == "abxy" && a in SPLIT_ABXY_NODE_IDS)) return true
            if ((a == "dpad" && b in SPLIT_DPAD_NODE_IDS) || (b == "dpad" && a in SPLIT_DPAD_NODE_IDS)) return true
            return false
        }

        val placed = mutableListOf<PlacedNode>()
        // Vùng cấm của thanh hệ thống giữa trên (View / Ravno / Menu / ⚙)
        placed.add(
            PlacedNode(
                id = "__system_bar_guard",
                cx = 0.50f,
                cy = 0.075f,
                halfW = 0.155f,
                halfH = 0.055f,
                minX = 0.34f,
                maxX = 0.66f,
                minY = 0.02f,
                maxY = 0.14f,
                fixed = true
            )
        )

        for ((nodeId, pos) in rawPositions) {
            val baseSize = NODE_BASE_SIZES_DP[nodeId] ?: (46f to 46f)
            val nodeScale = (scales[nodeId] ?: 1.0f).coerceIn(MIN_SCALE, MAX_SCALE)
            val beh = behaviors[nodeId]
            val wScale = (beh?.widthScale ?: 1.0f).coerceIn(0.65f, 1.65f)
            val hScale = (beh?.heightScale ?: 1.0f).coerceIn(0.65f, 1.65f)

            val effW = (nodeScale * wScale).coerceIn(0.45f, 2.15f)
            val effH = (nodeScale * hScale).coerceIn(0.45f, 2.15f)
            val halfW = ((baseSize.first * effW) / refW) * 0.5f
            val halfH = ((baseSize.second * effH) / refH) * 0.5f
            val minX = (0.025f + halfW).coerceAtMost(0.45f)
            val maxX = (0.975f - halfW).coerceAtLeast(0.55f)
            val minY = (0.04f + halfH).coerceAtMost(0.45f)
            val maxY = (0.96f - halfH).coerceAtLeast(0.55f)

            val cx = pos.first.coerceIn(minX, maxX)
            val cy = pos.second.coerceIn(minY, maxY)
            placed.add(PlacedNode(nodeId, cx, cy, halfW, halfH, minX, maxX, minY, maxY, fixed = false))
        }

        repeat(8) {
            var anyMoved = false
            for (i in 1 until placed.size) {
                val a = placed[i]
                for (j in 0 until i) {
                    val b = placed[j]
                    if (!b.fixed && areMutuallyExclusive(a.id, b.id)) continue
                    val reqX = a.halfW + b.halfW + gapX
                    val reqY = a.halfH + b.halfH + gapY
                    val distX = a.cx - b.cx
                    val distY = a.cy - b.cy
                    val overlapX = reqX - abs(distX)
                    val overlapY = reqY - abs(distY)
                    if (overlapX > 0.001f && overlapY > 0.001f) {
                        val moveA = if (b.fixed) 1.0f else 0.55f
                        val moveB = if (b.fixed) 0.0f else 0.45f
                        if (overlapX < overlapY) {
                            val dir = if (distX >= 0f) 1f else -1f
                            val push = overlapX + 0.002f
                            a.cx = (a.cx + dir * push * moveA).coerceIn(a.minX, a.maxX)
                            if (!b.fixed) b.cx = (b.cx - dir * push * moveB).coerceIn(b.minX, b.maxX)
                        } else {
                            val dir = if (distY >= 0f) 1f else -1f
                            val push = overlapY + 0.002f
                            a.cy = (a.cy + dir * push * moveA).coerceIn(a.minY, a.maxY)
                            if (!b.fixed) b.cy = (b.cy - dir * push * moveB).coerceIn(b.minY, b.maxY)
                        }
                        anyMoved = true
                    }
                }
            }
            if (!anyMoved) return@repeat
        }

        val safe = LinkedHashMap<String, Pair<Float, Float>>()
        for (i in 1 until placed.size) {
            val n = placed[i]
            safe[n.id] = n.cx.coerceIn(0.03f, 0.97f) to n.cy.coerceIn(0.03f, 0.97f)
        }
        return safe
    }

    private fun presetForGenre(genre: DetectedGameGenre): GamepadLayoutPreset =
        GamepadGenreFingerProfiles.presetForGenre(genre)

    private fun downloadText(urlStr: String, timeoutMs: Int): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = (timeoutMs + 1000).coerceAtMost(6000)
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "Ravno-Android/2.0")
            }
            if (conn.responseCode != 200) return null
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                val sb = StringBuilder()
                val buf = CharArray(4096)
                var total = 0
                while (true) {
                    val read = reader.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_JSON_BYTES) return null
                    sb.append(buf, 0, read)
                }
                sb.toString()
            }
        } catch (_: Exception) {
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }
}
