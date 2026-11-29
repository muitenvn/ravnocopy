package com.example.data

import android.content.Context
import androidx.compose.runtime.Immutable
import com.example.ui.components.CustomGamepadButtonDef
import com.example.ui.components.GamepadButtonBehavior
import com.example.ui.components.parseButtonScales
import com.example.ui.components.serializeButtonBehaviors
import com.example.ui.components.serializeButtonOpacities
import com.example.ui.components.serializeButtonScales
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
    RACING,
    FIGHTING,
    SPORTS,
    RPG_STRATEGY,
    STANDARD
}

@Immutable
data class ResolvedAutoGamepadProfile(
    val source: AutoLayoutSource,
    val genre: DetectedGameGenre,
    val basePreset: GamepadLayoutPreset,
    val matchedTitle: String = "",
    val author: String = "",
    val schemaVersion: Int = 2,
    val offsets: Map<String, Pair<Float, Float>> = emptyMap(),
    val portraitOffsets: Map<String, Pair<Float, Float>> = emptyMap(),
    val scales: Map<String, Float> = emptyMap(),
    val opacities: Map<String, Float> = emptyMap(),
    val hiddenButtons: Set<String> = emptySet(),
    val behaviors: Map<String, GamepadButtonBehavior> = emptyMap(),
    val toggleButtons: Set<String> = emptySet(),
    val analogSwipeTriggers: Boolean? = null,
    val abxySplit: Boolean = false,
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
        val chosenOffsets = if (forPortrait && portraitOffsets.isNotEmpty()) portraitOffsets else offsets
        return PerGameGamepadLayout(
            offsets = serializeControlRatioOffsets(chosenOffsets),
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
        "btn_lt", "btn_rt", "left_stick", "right_stick", "dpad", "abxy", "custom_1", "custom_2"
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

    fun resolveAutoProfile(
        gameKey: String?,
        gameDisplayName: String?,
        gameUrl: String?
    ): ResolvedAutoGamepadProfile? {
        val normKey = SettingsRepository.normalizeGameLayoutKey(gameKey)
        val productId = GameLibraryRepository.extractProductId(gameUrl).uppercase(Locale.ROOT)
        val normTitle = SettingsRepository.normalizeGameLayoutKey(gameDisplayName)
        if (normKey.isEmpty() && productId.isEmpty() && normTitle.isEmpty()) return null

        val lookup = remoteLookupByKey
        if (lookup.isNotEmpty()) {
            val candidates = buildList {
                if (productId.isNotEmpty()) add(productId.lowercase(Locale.ROOT))
                if (normKey.isNotEmpty()) add(normKey)
                if (normTitle.isNotEmpty()) add(normTitle)
            }
            for (cand in candidates) {
                lookup[cand]?.let { return it }
            }
        }

        val genre = detectGameGenre(normKey, gameDisplayName, gameUrl)
        return buildDefaultGenreProfile(genre, gameDisplayName.orEmpty())
    }

    fun detectGameGenre(
        normKey: String,
        gameDisplayName: String?,
        gameUrl: String?
    ): DetectedGameGenre {
        val combined = buildString {
            append(normKey.lowercase(Locale.ROOT))
            append(' ')
            append(gameDisplayName.orEmpty().lowercase(Locale.ROOT))
            append(' ')
            append(gameUrl.orEmpty().lowercase(Locale.ROOT))
        }

        // 1. Tín hiệu từ khóa rõ ràng cho Đua xe / Thể thao / Đối kháng / Bắn súng / Nhập vai-Chiến thuật
        if (matchesAny(combined, RACING_KEYWORDS)) return DetectedGameGenre.RACING
        if (matchesAny(combined, FIGHTING_KEYWORDS)) return DetectedGameGenre.FIGHTING
        if (matchesAny(combined, SPORTS_KEYWORDS)) return DetectedGameGenre.SPORTS
        if (matchesAny(combined, FPS_KEYWORDS)) return DetectedGameGenre.FPS
        if (matchesAny(combined, RPG_STRATEGY_KEYWORDS)) return DetectedGameGenre.RPG_STRATEGY

        // 2. Tra thể loại chính thức từ danh mục Xbox đã lưu đệm trong máy
        val matchedBookmark = runCatching {
            GameLibraryRepository.findGameForLaunch(gameUrl, gameDisplayName)
        }.getOrNull()
        if (matchedBookmark != null) {
            val catCombined = "${matchedBookmark.category} ${matchedBookmark.categoryEn}".lowercase(Locale.ROOT)
            if (catCombined.contains("racing") || catCombined.contains("đua xe")) return DetectedGameGenre.RACING
            if (catCombined.contains("sport") || catCombined.contains("thể thao")) return DetectedGameGenre.SPORTS
            if (GameLibraryRepository.matchesOfficialGenre(matchedBookmark, "FIGHTING")) return DetectedGameGenre.FIGHTING
            if (GameLibraryRepository.matchesOfficialGenre(matchedBookmark, "SHOOTER")) return DetectedGameGenre.FPS
            if (GameLibraryRepository.matchesOfficialGenre(matchedBookmark, "STRATEGY") ||
                GameLibraryRepository.matchesOfficialGenre(matchedBookmark, "RPG") ||
                GameLibraryRepository.matchesOfficialGenre(matchedBookmark, "SIMULATION")
            ) {
                return DetectedGameGenre.RPG_STRATEGY
            }
        }

        return DetectedGameGenre.STANDARD
    }

    fun buildProfileForPreset(
        preset: GamepadLayoutPreset,
        title: String = ""
    ): ResolvedAutoGamepadProfile {
        val genre = when (preset) {
            GamepadLayoutPreset.FPS_PRO -> DetectedGameGenre.FPS
            GamepadLayoutPreset.RACING -> DetectedGameGenre.RACING
            GamepadLayoutPreset.FIGHTING -> DetectedGameGenre.FIGHTING
            GamepadLayoutPreset.SPORTS -> DetectedGameGenre.SPORTS
            GamepadLayoutPreset.COMPACT -> DetectedGameGenre.RPG_STRATEGY
            GamepadLayoutPreset.STANDARD -> DetectedGameGenre.STANDARD
        }
        return buildDefaultGenreProfile(genre, title)
    }

    /**
     * Bố cục công thái học chuẩn Xbox Cloud Gaming TAK & game di động cho từng thể loại:
     * - Tách cụm A/B/X/Y theo vòng cung ngón cái hoặc lưới 6 nút Arcade để giữa màn hình trống thoáng.
     * - Dời vị trí thật (tỉ lệ màn hình 0..1) của Ga/Phanh/Bắn/Ngắm/D-Pad/Cần phụ.
     * - Ẩn nút phụ ít dùng (không bao giờ ẩn Menu/View/Guide/Cần trái).
     */
    fun buildDefaultGenreProfile(
        genre: DetectedGameGenre,
        title: String = ""
    ): ResolvedAutoGamepadProfile {
        return when (genre) {
            DetectedGameGenre.FPS -> ResolvedAutoGamepadProfile(
                source = AutoLayoutSource.GENRE_AUTO,
                genre = DetectedGameGenre.FPS,
                basePreset = GamepadLayoutPreset.FPS_PRO,
                matchedTitle = title,
                schemaVersion = 2,
                offsets = mapOf(
                    // Hai cò Ngắm (LT) & Bắn (RT) thuận ngón trỏ (claw 3-4 ngón)
                    "btn_lt" to (0.01f to 0.15f),
                    "btn_rt" to (-0.01f to 0.15f),
                    "btn_lb" to (0.03f to 0.06f),
                    "btn_rb" to (-0.04f to 0.06f),
                    // Mở rộng vùng xoay tâm ngắm (R) thoáng không bị đè
                    "right_stick" to (-0.02f to -0.05f),
                    "dpad" to (-0.02f to 0.04f),
                    // Tách A/B/X/Y thành vòng cung dọc mép phải quanh Cần ngắm
                    "btn_a" to (0.03f to -0.05f),
                    "btn_b" to (-0.02f to -0.10f),
                    "btn_x" to (0.06f to -0.26f),
                    "btn_y" to (-0.08f to -0.22f),
                    // Nút tổ hợp Ngắm+Bắn gọn ngay trên Cần phải cho người chơi 2 ngón
                    "custom_1" to (0.22f to 0.02f)
                ),
                portraitOffsets = mapOf(
                    "btn_lt" to (0.01f to 0.10f),
                    "btn_rt" to (-0.01f to 0.10f),
                    "right_stick" to (-0.03f to -0.04f),
                    "btn_a" to (0.02f to -0.03f),
                    "btn_b" to (-0.02f to -0.08f),
                    "btn_x" to (0.04f to -0.16f),
                    "btn_y" to (-0.06f to -0.14f),
                    "custom_1" to (0.20f to 0.06f)
                ),
                scales = mapOf(
                    "btn_lt" to 1.28f,
                    "btn_rt" to 1.34f,
                    "right_stick" to 1.18f,
                    "left_stick" to 1.12f,
                    "dpad" to 0.78f,
                    "btn_a" to 1.10f,
                    "btn_b" to 1.04f,
                    "btn_x" to 1.00f,
                    "btn_y" to 0.94f,
                    "btn_lb" to 0.94f,
                    "btn_rb" to 0.94f,
                    "btn_r3" to 1.08f,
                    "custom_1" to 0.96f
                ),
                opacities = mapOf(
                    "dpad" to 0.62f,
                    "btn_view" to 0.72f,
                    "btn_menu" to 0.72f
                ),
                hiddenButtons = setOf("btn_l3"),
                abxySplit = true,
                behaviors = mapOf(
                    "btn_lt" to GamepadButtonBehavior(widthScale = 1.18f, heightScale = 1.16f),
                    "btn_rt" to GamepadButtonBehavior(widthScale = 1.20f, heightScale = 1.20f)
                ),
                customButtons = listOf(
                    CustomGamepadButtonDef(
                        id = "custom_1",
                        isRound = false,
                        targetButtons = setOf(6, 7) // LT + RT Ngắm & Bắn nhanh
                    )
                )
            )

            DetectedGameGenre.RACING -> ResolvedAutoGamepadProfile(
                source = AutoLayoutSource.GENRE_AUTO,
                genre = DetectedGameGenre.RACING,
                basePreset = GamepadLayoutPreset.RACING,
                matchedTitle = title,
                schemaVersion = 2,
                offsets = mapOf(
                    // Trái: Cần lái to ở dưới-trái, Phanh (LT) dạng bàn đạp ngay phía trên mép trái
                    "btn_lt" to (0.01f to 0.34f),
                    "btn_lb" to (-0.09f to 0.00f),
                    "dpad" to (-0.07f to -0.60f),
                    // Phải: Ga (RT) bàn đạp dọc lớn tại góc dưới-phải đúng điểm nghỉ ngón cái
                    "btn_rt" to (0.00f to 0.69f),
                    "btn_rb" to (0.09f to 0.00f),
                    // Tách A/B/X/Y hình quạt ôm quanh chân ga (Nitro, Phanh tay, Sang số, Góc nhìn)
                    "btn_a" to (-0.12f to -0.06f),
                    "btn_b" to (-0.14f to -0.14f),
                    "btn_x" to (0.03f to -0.32f),
                    "btn_y" to (0.04f to -0.36f),
                    // Giữ cần phải xoay camera nhưng thu nhỏ và dời gọn lên góc trên-phải
                    "right_stick" to (-0.02f to -0.58f)
                ),
                portraitOffsets = mapOf(
                    "btn_lt" to (0.01f to 0.24f),
                    "btn_rt" to (0.00f to 0.56f),
                    "btn_a" to (-0.14f to -0.04f),
                    "btn_b" to (-0.16f to -0.11f),
                    "btn_x" to (0.02f to -0.22f),
                    "btn_y" to (0.02f to -0.24f),
                    "dpad" to (-0.06f to -0.38f),
                    "right_stick" to (-0.03f to -0.38f)
                ),
                scales = mapOf(
                    "btn_lt" to 1.28f,
                    "btn_rt" to 1.38f,
                    "left_stick" to 1.22f,
                    "right_stick" to 0.66f,
                    "btn_a" to 1.16f,
                    "btn_b" to 1.10f,
                    "btn_x" to 0.98f,
                    "btn_y" to 0.90f,
                    "dpad" to 0.72f,
                    "btn_lb" to 0.84f,
                    "btn_rb" to 0.84f
                ),
                opacities = mapOf(
                    "right_stick" to 0.55f,
                    "dpad" to 0.55f,
                    "btn_lb" to 0.68f,
                    "btn_rb" to 0.68f,
                    "btn_y" to 0.78f
                ),
                hiddenButtons = setOf("btn_l3", "btn_r3"),
                abxySplit = true,
                behaviors = mapOf(
                    "btn_lt" to GamepadButtonBehavior(
                        analogSwipe = true,
                        widthScale = 1.12f,
                        heightScale = 1.38f
                    ),
                    "btn_rt" to GamepadButtonBehavior(
                        analogSwipe = true,
                        widthScale = 1.15f,
                        heightScale = 1.48f
                    )
                ),
                analogSwipeTriggers = true
            )

            DetectedGameGenre.FIGHTING -> ResolvedAutoGamepadProfile(
                source = AutoLayoutSource.GENRE_AUTO,
                genre = DetectedGameGenre.FIGHTING,
                basePreset = GamepadLayoutPreset.FIGHTING,
                matchedTitle = title,
                schemaVersion = 2,
                offsets = mapOf(
                    // Trái: D-Pad phóng to dời ra góc dưới-trái làm điều hướng chính; Cần trái thu gọn dời lên trên
                    "dpad" to (-0.14f to -0.04f),
                    "left_stick" to (0.02f to -0.50f),
                    // Phải: Lưới 6 nút máy thùng Arcade (Hàng trên: X-Y-RB, Hàng dưới: A-B-RT)
                    "btn_x" to (-0.11f to -0.14f),
                    "btn_y" to (-0.07f to -0.02f),
                    "btn_rb" to (0.09f to 0.55f),
                    "btn_a" to (-0.17f to -0.06f),
                    "btn_b" to (-0.13f to 0.06f),
                    "btn_rt" to (0.00f to 0.75f),
                    // 1 nút tổ hợp Tuyệt chiêu / Vật (X+Y) gọn ngay trên lưới 6 nút
                    "custom_1" to (0.37f to -0.06f)
                ),
                portraitOffsets = mapOf(
                    "dpad" to (-0.12f to -0.02f),
                    "left_stick" to (0.02f to -0.34f),
                    "btn_x" to (-0.12f to -0.10f),
                    "btn_y" to (-0.06f to -0.02f),
                    "btn_rb" to (0.08f to 0.44f),
                    "btn_a" to (-0.16f to -0.04f),
                    "btn_b" to (-0.12f to 0.04f),
                    "btn_rt" to (0.00f to 0.62f),
                    "custom_1" to (0.32f to -0.02f)
                ),
                scales = mapOf(
                    "dpad" to 1.34f,
                    "btn_x" to 1.16f,
                    "btn_y" to 1.16f,
                    "btn_a" to 1.16f,
                    "btn_b" to 1.16f,
                    "btn_rb" to 1.14f,
                    "btn_rt" to 1.14f,
                    "left_stick" to 0.68f,
                    "btn_lt" to 0.86f,
                    "btn_lb" to 0.86f,
                    "custom_1" to 1.00f
                ),
                opacities = mapOf(
                    "left_stick" to 0.52f,
                    "btn_lt" to 0.68f,
                    "btn_lb" to 0.68f
                ),
                hiddenButtons = setOf("btn_l3", "btn_r3", "right_stick"),
                abxySplit = true,
                behaviors = mapOf(
                    "btn_rb" to GamepadButtonBehavior(widthScale = 0.92f, heightScale = 1.15f),
                    "btn_rt" to GamepadButtonBehavior(widthScale = 0.92f, heightScale = 1.15f)
                ),
                customButtons = listOf(
                    CustomGamepadButtonDef(
                        id = "custom_1",
                        isRound = false,
                        targetButtons = setOf(2, 3) // X + Y tổ hợp đòn đặc biệt
                    )
                )
            )

            DetectedGameGenre.SPORTS -> ResolvedAutoGamepadProfile(
                source = AutoLayoutSource.GENRE_AUTO,
                genre = DetectedGameGenre.SPORTS,
                basePreset = GamepadLayoutPreset.SPORTS,
                matchedTitle = title,
                schemaVersion = 2,
                offsets = mapOf(
                    // Trái: Cần trái mượt rê bóng, LT che chắn bên trên, D-Pad chiến thuật dời gọn lên góc trên
                    "btn_lt" to (0.01f to 0.20f),
                    "btn_lb" to (-0.09f to 0.00f),
                    "dpad" to (-0.07f to -0.60f),
                    // Phải: Chạy nước rút (RT) góc dưới-phải + cụm chuyền/sút A/B/X/Y tách hình quạt EA FC Mobile
                    "btn_rt" to (0.00f to 0.69f),
                    "btn_rb" to (0.09f to 0.00f),
                    "btn_a" to (-0.11f to -0.04f),
                    "btn_b" to (-0.14f to -0.14f),
                    "btn_x" to (0.05f to -0.32f),
                    "btn_y" to (0.04f to -0.38f),
                    "right_stick" to (-0.06f to -0.14f)
                ),
                portraitOffsets = mapOf(
                    "btn_lt" to (0.01f to 0.14f),
                    "btn_rt" to (0.00f to 0.56f),
                    "btn_a" to (-0.13f to -0.03f),
                    "btn_b" to (-0.15f to -0.10f),
                    "btn_x" to (0.04f to -0.20f),
                    "btn_y" to (0.03f to -0.24f),
                    "dpad" to (-0.06f to -0.38f),
                    "right_stick" to (-0.05f to -0.10f)
                ),
                scales = mapOf(
                    "left_stick" to 1.18f,
                    "btn_rt" to 1.28f,
                    "btn_lt" to 1.12f,
                    "btn_a" to 1.16f,
                    "btn_b" to 1.16f,
                    "btn_x" to 1.04f,
                    "btn_y" to 1.00f,
                    "btn_rb" to 0.94f,
                    "btn_lb" to 0.94f,
                    "dpad" to 0.74f,
                    "right_stick" to 0.82f
                ),
                opacities = mapOf(
                    "dpad" to 0.56f,
                    "right_stick" to 0.72f
                ),
                hiddenButtons = setOf("btn_l3", "btn_r3"),
                abxySplit = true,
                behaviors = mapOf(
                    "btn_rt" to GamepadButtonBehavior(widthScale = 1.08f, heightScale = 1.32f),
                    "btn_lt" to GamepadButtonBehavior(widthScale = 1.10f)
                )
            )

            DetectedGameGenre.RPG_STRATEGY -> ResolvedAutoGamepadProfile(
                source = AutoLayoutSource.GENRE_AUTO,
                genre = DetectedGameGenre.RPG_STRATEGY,
                basePreset = GamepadLayoutPreset.COMPACT,
                matchedTitle = title,
                schemaVersion = 2,
                offsets = mapOf(
                    "left_stick" to (-0.03f to 0.05f),
                    "abxy" to (0.03f to 0.05f),
                    "right_stick" to (0.03f to 0.04f),
                    "dpad" to (-0.03f to 0.04f),
                    "btn_view" to (-0.03f to 0.02f),
                    "btn_menu" to (0.03f to 0.02f)
                ),
                portraitOffsets = mapOf(
                    "left_stick" to (-0.02f to 0.03f),
                    "abxy" to (0.02f to 0.03f),
                    "btn_view" to (-0.02f to 0.02f),
                    "btn_menu" to (0.02f to 0.02f)
                ),
                scales = mapOf(
                    "left_stick" to 0.86f,
                    "right_stick" to 0.82f,
                    "abxy" to 0.88f,
                    "dpad" to 0.92f,
                    "btn_lt" to 0.84f,
                    "btn_rt" to 0.84f,
                    "btn_lb" to 0.88f,
                    "btn_rb" to 0.88f,
                    "btn_view" to 1.04f,
                    "btn_menu" to 1.04f
                ),
                opacities = mapOf(
                    "btn_lt" to 0.68f,
                    "btn_rt" to 0.68f,
                    "right_stick" to 0.70f,
                    "dpad" to 0.74f
                ),
                hiddenButtons = setOf("btn_l3", "btn_r3")
            )

            DetectedGameGenre.STANDARD -> ResolvedAutoGamepadProfile(
                source = AutoLayoutSource.GENRE_AUTO,
                genre = DetectedGameGenre.STANDARD,
                basePreset = GamepadLayoutPreset.STANDARD,
                matchedTitle = title,
                schemaVersion = 2
            )
        }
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
        val genre = when (genreRaw) {
            "FPS", "SHOOTER" -> DetectedGameGenre.FPS
            "RACING", "DRIVING" -> DetectedGameGenre.RACING
            "FIGHTING" -> DetectedGameGenre.FIGHTING
            "SPORTS" -> DetectedGameGenre.SPORTS
            "RPG", "STRATEGY", "RPG_STRATEGY", "SIMULATION", "COMPACT" -> DetectedGameGenre.RPG_STRATEGY
            else -> DetectedGameGenre.STANDARD
        }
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
                    val customId = "custom_${customButtons.size + 1}"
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
        val offsets = sanitizeAndValidateOffsets(rawOffsets)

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
        val portraitOffsets = sanitizeAndValidateOffsets(rawPortraitOffsets)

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
            offsets = sanitizeAndValidateOffsets(mergedOffsets),
            portraitOffsets = sanitizeAndValidateOffsets(mergedPortraitOffsets),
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
     * và không để 2 cụm điều khiển lớn chồng đè khít lên nhau.
     */
    internal fun sanitizeAndValidateOffsets(
        rawOffsets: Map<String, Pair<Float, Float>>
    ): Map<String, Pair<Float, Float>> {
        if (rawOffsets.isEmpty()) return emptyMap()
        val safe = LinkedHashMap<String, Pair<Float, Float>>()
        val placedMajorPositions = mutableListOf<Pair<String, Pair<Float, Float>>>()

        for ((nodeId, pair) in rawOffsets) {
            val anchor = DEFAULT_NODE_ANCHORS[nodeId] ?: continue
            var dx = pair.first.coerceIn(-MAX_OFFSET_RATIO, MAX_OFFSET_RATIO)
            var dy = pair.second.coerceIn(-MAX_OFFSET_RATIO, MAX_OFFSET_RATIO)

            // Ràng buộc tâm nút luôn nằm trong màn hình [0.04..0.96]
            val targetX = (anchor.first + dx).coerceIn(0.04f, 0.96f)
            val targetY = (anchor.second + dy).coerceIn(0.04f, 0.96f)
            dx = targetX - anchor.first
            dy = targetY - anchor.second

            if (nodeId in MAJOR_OVERLAP_CHECK_NODES) {
                val collides = placedMajorPositions.any { (_, pos) ->
                    hypot((targetX - pos.first).toDouble(), (targetY - pos.second).toDouble()) < MIN_MAJOR_NODE_DISTANCE
                }
                if (collides) {
                    continue
                }
                placedMajorPositions.add(nodeId to (targetX to targetY))
            }

            if (abs(dx) >= 0.004f || abs(dy) >= 0.004f) {
                safe[nodeId] = dx to dy
            }
        }
        return safe
    }

    private fun presetForGenre(genre: DetectedGameGenre): GamepadLayoutPreset = when (genre) {
        DetectedGameGenre.FPS -> GamepadLayoutPreset.FPS_PRO
        DetectedGameGenre.RACING -> GamepadLayoutPreset.RACING
        DetectedGameGenre.FIGHTING -> GamepadLayoutPreset.FIGHTING
        DetectedGameGenre.SPORTS -> GamepadLayoutPreset.SPORTS
        DetectedGameGenre.RPG_STRATEGY -> GamepadLayoutPreset.COMPACT
        DetectedGameGenre.STANDARD -> GamepadLayoutPreset.STANDARD
    }

    private fun matchesAny(text: String, keywords: List<String>): Boolean {
        for (kw in keywords) {
            if (text.contains(kw)) return true
        }
        return false
    }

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

    private val RACING_KEYWORDS = listOf(
        "forza", "need_for_speed", "need for speed", "nfs", "dirt", "f1_", "f1 ", "f1-",
        "grid", "wreckfest", "burnout", "asphalt", "hot_wheels", "hot wheels",
        "motogp", "snowrunner", "mudrunner", "the_crew", "the crew", "rally", "drift",
        "racing", "motorsport", "nascar", "gran_turismo", "assetto", "carx"
    )

    private val FIGHTING_KEYWORDS = listOf(
        "mortal_kombat", "mortal kombat", "street_fighter", "street fighter", "tekken",
        "injustice", "killer_instinct", "killer instinct", "guilty_gear", "guilty gear",
        "fighterz", "soulcalibur", "king_of_fighters", "brawlhalla", "fighting",
        "boxing", "ufc", "wwe"
    )

    private val SPORTS_KEYWORDS = listOf(
        "fifa", "ea_sports_fc", "ea sports fc", "fc_24", "fc_25", "fc_26", "fc 24", "fc 25", "fc 26",
        "nba_2k", "nba 2k", "madden", "nhl_", "nhl ", "mlb_", "mlb ", "pga_tour", "pga tour",
        "rocket_league", "rocket league", "efootball", "football", "soccer", "tennis", "golf",
        "descenders", "riders_republic", "riders republic", "skate", "steep"
    )

    private val FPS_KEYWORDS = listOf(
        "fortnite", "halo", "call_of_duty", "call of duty", "warzone", "black_ops", "modern_warfare",
        "battlefield", "doom", "apex", "overwatch", "rainbow_six", "rainbow six", "sniper",
        "far_cry", "far cry", "gears", "destiny", "titanfall", "wolfenstein", "borderlands",
        "pubg", "crysis", "metro", "stalker", "payday", "insurgency", "hell_let_loose",
        "hell let loose", "valorant", "counter_strike", "shooter", "quake", "atomic_heart",
        "deathloop", "prey", "dishonored", "high_on_life", "robocop", "the_finals"
    )

    private val RPG_STRATEGY_KEYWORDS = listOf(
        "starfield", "skyrim", "oblivion", "persona", "diablo", "octopath", "age_of_empires",
        "age of empires", "civilization", "cities_skylines", "cities: skylines", "stellaris",
        "football_manager", "football manager", "baldur", "sea_of_stars", "sea of stars",
        "final_fantasy", "final fantasy", "metaphor", "expedition_33", "expedition 33",
        "slay_the_spire", "slay the spire", "vampire_survivors", "balatro", "stardew",
        "dragon_age", "dragon age", "mass_effect", "mass effect", "witcher", "fallout",
        "pillars_of_eternity", "wasteland", "xcom", "frostpunk", "crusader_kings", "manor_lords",
        "chained_echoes", "pentiment", "citizen_sleeper", "monster_train"
    )
}
