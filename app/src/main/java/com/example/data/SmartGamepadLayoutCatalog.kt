package com.example.data

import android.content.Context
import androidx.compose.runtime.Immutable
import com.example.ui.components.CustomGamepadButtonDef
import com.example.ui.components.GamepadButtonBehavior
import com.example.ui.components.serializeButtonBehaviors
import com.example.ui.components.serializeButtonScales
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
    val scales: Map<String, Float> = emptyMap(),
    val hiddenButtons: Set<String> = emptySet(),
    val toggleButtons: Set<String> = emptySet(),
    val analogSwipeTriggers: Boolean? = null,
    val abxySplit: Boolean = false,
    val dpadSplit: Boolean = false,
    val customButtons: List<CustomGamepadButtonDef> = emptyList()
) {
    fun buildBehaviorsMap(): Map<String, GamepadButtonBehavior> {
        val map = mutableMapOf<String, GamepadButtonBehavior>()
        for (nodeId in toggleButtons) {
            map[nodeId] = GamepadButtonBehavior(pressMode = GamepadButtonPressMode.TOGGLE_HOLD)
        }
        if (analogSwipeTriggers != null) {
            val ltPrev = map["btn_lt"] ?: GamepadButtonBehavior()
            map["btn_lt"] = ltPrev.copy(analogSwipe = analogSwipeTriggers)
            val rtPrev = map["btn_rt"] ?: GamepadButtonBehavior()
            map["btn_rt"] = rtPrev.copy(analogSwipe = analogSwipeTriggers)
        }
        return map
    }

    fun toPerGameSeed(): PerGameGamepadLayout {
        return PerGameGamepadLayout(
            offsets = "",
            scales = serializeButtonScales(scales),
            opacities = "",
            haptics = "",
            behaviors = serializeButtonBehaviors(buildBehaviorsMap()),
            customButtons = serializeCustomButtons(customButtons),
            hiddenButtons = serializeHiddenButtons(hiddenButtons),
            abxySplit = abxySplit,
            dpadSplit = dpadSplit
        )
    }
}

/**
 * Kho hồ sơ tay cầm ảo tự động theo game & thể loại:
 * - Tải & lưu đệm danh sách tối ưu từng game từ kho `muitenvn/sever-ravno` (`docs/gamepad-layouts.json`)
 *   (nguồn cộng đồng Better xCloud MIT + tối ưu trong khung an toàn).
 * - Kiểm duyệt chặt mọi giá trị trước khi áp dụng (giới hạn tỉ lệ nút 0.75..1.40, không ẩn nút hệ thống thiết yếu).
 * - Nếu game chưa có hồ sơ riêng trên máy chủ, tự phân tích thể loại từ danh mục Xbox & từ khóa để chọn bố cục tối ưu.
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

    private val ALLOWED_NODE_IDS = setOf(
        "btn_lt", "btn_lb", "btn_l3", "btn_r3", "btn_rb", "btn_rt",
        "btn_view", "btn_xbox", "btn_menu",
        "left_stick", "right_stick", "dpad",
        "dpad_up", "dpad_down", "dpad_left", "dpad_right",
        "abxy", "btn_a", "btn_b", "btn_x", "btn_y"
    )

    private val PROTECTED_ESSENTIAL_NODES = setOf(
        "btn_menu", "btn_view", "btn_xbox", "left_stick", "abxy"
    )

    private val TOGGLE_ELIGIBLE_NODES = setOf(
        "btn_lt", "btn_lb", "btn_l3", "btn_r3", "btn_rb", "btn_rt",
        "btn_a", "btn_b", "btn_x", "btn_y"
    )

    @Volatile
    private var cacheLoaded: Boolean = false

    @Volatile
    private var lastAttemptedSyncMs: Long = 0L

    @Volatile
    private var remoteLookupByKey: Map<String, ResolvedAutoGamepadProfile> = emptyMap()

    private val _catalogVersion = MutableStateFlow(0)
    val catalogVersion: StateFlow<Int> = _catalogVersion.asStateFlow()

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
                scales = mapOf(
                    "btn_lt" to 1.15f,
                    "btn_rt" to 1.18f,
                    "btn_l3" to 1.10f,
                    "btn_r3" to 1.10f
                )
            )
            DetectedGameGenre.RACING -> ResolvedAutoGamepadProfile(
                source = AutoLayoutSource.GENRE_AUTO,
                genre = DetectedGameGenre.RACING,
                basePreset = GamepadLayoutPreset.RACING,
                matchedTitle = title,
                scales = mapOf(
                    "btn_lt" to 1.22f,
                    "btn_rt" to 1.25f,
                    "left_stick" to 1.14f,
                    "right_stick" to 0.85f,
                    "dpad" to 0.90f
                ),
                analogSwipeTriggers = true
            )
            DetectedGameGenre.FIGHTING -> ResolvedAutoGamepadProfile(
                source = AutoLayoutSource.GENRE_AUTO,
                genre = DetectedGameGenre.FIGHTING,
                basePreset = GamepadLayoutPreset.FIGHTING,
                matchedTitle = title,
                scales = mapOf(
                    "dpad" to 1.22f,
                    "abxy" to 1.18f,
                    "right_stick" to 0.82f,
                    "btn_l3" to 0.86f,
                    "btn_r3" to 0.86f
                )
            )
            DetectedGameGenre.SPORTS -> ResolvedAutoGamepadProfile(
                source = AutoLayoutSource.GENRE_AUTO,
                genre = DetectedGameGenre.SPORTS,
                basePreset = GamepadLayoutPreset.SPORTS,
                matchedTitle = title,
                scales = mapOf(
                    "left_stick" to 1.14f,
                    "abxy" to 1.12f,
                    "btn_rt" to 1.14f,
                    "right_stick" to 0.88f
                )
            )
            DetectedGameGenre.RPG_STRATEGY -> ResolvedAutoGamepadProfile(
                source = AutoLayoutSource.GENRE_AUTO,
                genre = DetectedGameGenre.RPG_STRATEGY,
                basePreset = GamepadLayoutPreset.COMPACT,
                matchedTitle = title,
                scales = mapOf(
                    "btn_l3" to 0.90f,
                    "btn_r3" to 0.90f
                )
            )
            DetectedGameGenre.STANDARD -> ResolvedAutoGamepadProfile(
                source = AutoLayoutSource.GENRE_AUTO,
                genre = DetectedGameGenre.STANDARD,
                basePreset = GamepadLayoutPreset.STANDARD,
                matchedTitle = title
            )
        }
    }

    internal fun parseCatalogJson(rawJson: String): Map<String, ResolvedAutoGamepadProfile> {
        val result = mutableMapOf<String, ResolvedAutoGamepadProfile>()
        val root = try {
            JSONObject(rawJson)
        } catch (_: Exception) {
            return emptyMap()
        }
        val items = root.optJSONArray("games") ?: return emptyMap()
        for (i in 0 until items.length()) {
            val obj = items.optJSONObject(i) ?: continue
            val profile = parseSingleProfile(obj) ?: continue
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

    private fun parseSingleProfile(obj: JSONObject): ResolvedAutoGamepadProfile? {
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

        val scales = mutableMapOf<String, Float>()
        obj.optJSONObject("scales")?.let { sObj ->
            val it = sObj.keys()
            while (it.hasNext()) {
                val nodeId = it.next()
                if (nodeId in ALLOWED_NODE_IDS) {
                    val v = sObj.optDouble(nodeId, Double.NaN)
                    if (!v.isNaN() && v.isFinite()) {
                        scales[nodeId] = v.toFloat().coerceIn(0.75f, 1.40f)
                    }
                }
            }
        }

        val hidden = mutableSetOf<String>()
        obj.optJSONArray("hiddenButtons")?.let { hArr ->
            for (idx in 0 until hArr.length()) {
                val nodeId = hArr.optString(idx, "").trim()
                if (nodeId in ALLOWED_NODE_IDS && nodeId !in PROTECTED_ESSENTIAL_NODES && hidden.size < 6) {
                    hidden.add(nodeId)
                }
            }
        }

        val toggles = mutableSetOf<String>()
        obj.optJSONArray("toggleButtons")?.let { tArr ->
            for (idx in 0 until tArr.length()) {
                val nodeId = tArr.optString(idx, "").trim()
                if (nodeId in TOGGLE_ELIGIBLE_NODES) {
                    toggles.add(nodeId)
                }
            }
        }

        val analogSwipeTriggers: Boolean? = if (obj.has("analogSwipeTriggers") && !obj.isNull("analogSwipeTriggers")) {
            obj.optBoolean("analogSwipeTriggers")
        } else null

        val customButtons = mutableListOf<CustomGamepadButtonDef>()
        obj.optJSONArray("customButtons")?.let { cArr ->
            for (idx in 0 until minOf(cArr.length(), 4)) {
                val cObj = cArr.optJSONObject(idx) ?: continue
                val targets = mutableSetOf<Int>()
                cObj.optJSONArray("buttons")?.let { bArr ->
                    for (bIdx in 0 until bArr.length()) {
                        val b = bArr.optInt(bIdx, -1)
                        if (b in 0..16) targets.add(b)
                    }
                }
                if (targets.isNotEmpty()) {
                    customButtons.add(
                        CustomGamepadButtonDef(
                            id = "custom_${idx + 1}",
                            isRound = cObj.optBoolean("isRound", true),
                            targetButtons = targets
                        )
                    )
                }
            }
        }

        return ResolvedAutoGamepadProfile(
            source = source,
            genre = genre,
            basePreset = basePreset,
            matchedTitle = title,
            author = obj.optString("author", "").trim().take(48),
            scales = scales,
            hiddenButtons = hidden,
            toggleButtons = toggles,
            analogSwipeTriggers = analogSwipeTriggers,
            abxySplit = obj.optBoolean("abxySplit", false),
            dpadSplit = obj.optBoolean("dpadSplit", false),
            customButtons = customButtons
        )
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
                setRequestProperty("User-Agent", "Ravno-Android/1.0")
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
