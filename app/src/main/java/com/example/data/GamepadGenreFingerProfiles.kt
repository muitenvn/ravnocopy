package com.example.data

import com.example.ui.components.CustomGamepadButtonDef
import com.example.ui.components.GamepadButtonBehavior
import java.util.Locale

/**
 * Bộ nhận diện đủ 12 thể loại game Xbox (+ Chuẩn Xbox) và ma trận bố cục công thái học 2 / 3 / 4 / 5 ngón.
 *
 * Nguyên tắc an toàn:
 * - Không bao giờ ẩn bất kỳ nút Xbox nào trong hồ sơ mặc định (tránh tình trạng game thiếu nút L3/R3/Cần R).
 *   Các nút ít dùng theo thể loại chỉ được thu gọn nhẹ và giảm độ mờ.
 * - Mọi tọa độ đều quy đổi từ vị trí đích tuyệt đối trên màn ngang (0..1) sang offset tương đối
 *   theo mỏ neo chuẩn nên không bao giờ chồng đè.
 * - Trên màn dọc, VirtualGamepad dùng riêng bộ khung cầm tay nửa dưới nên portraitOffsets mặc định rỗng
 *   để chống va chạm tuyệt đối.
 */
internal object GamepadGenreFingerProfiles {

    private val ANCHORS: Map<String, Pair<Float, Float>> = mapOf(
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

    private fun toOffset(nodeId: String, targetX: Float, targetY: Float): Pair<Float, Float> {
        val anchor = ANCHORS[nodeId] ?: return 0f to 0f
        return (targetX - anchor.first) to (targetY - anchor.second)
    }

    fun defaultFingerCountFor(genre: DetectedGameGenre): GamepadFingerCount = when (genre) {
        DetectedGameGenre.FPS -> GamepadFingerCount.FOUR
        DetectedGameGenre.ACTION_ADVENTURE,
        DetectedGameGenre.HORROR_STEALTH,
        DetectedGameGenre.SURVIVAL -> GamepadFingerCount.THREE
        DetectedGameGenre.NARRATIVE,
        DetectedGameGenre.RACING,
        DetectedGameGenre.FIGHTING,
        DetectedGameGenre.SPORTS,
        DetectedGameGenre.RPG,
        DetectedGameGenre.STRATEGY,
        DetectedGameGenre.SIMULATION,
        DetectedGameGenre.PLATFORMER,
        DetectedGameGenre.STANDARD -> GamepadFingerCount.TWO
    }

    fun presetForGenre(genre: DetectedGameGenre): GamepadLayoutPreset = when (genre) {
        DetectedGameGenre.FPS -> GamepadLayoutPreset.FPS_PRO
        DetectedGameGenre.RACING -> GamepadLayoutPreset.RACING
        DetectedGameGenre.FIGHTING -> GamepadLayoutPreset.FIGHTING
        DetectedGameGenre.SPORTS -> GamepadLayoutPreset.SPORTS
        DetectedGameGenre.RPG,
        DetectedGameGenre.STRATEGY,
        DetectedGameGenre.NARRATIVE,
        DetectedGameGenre.SIMULATION -> GamepadLayoutPreset.COMPACT
        DetectedGameGenre.ACTION_ADVENTURE,
        DetectedGameGenre.PLATFORMER,
        DetectedGameGenre.SURVIVAL,
        DetectedGameGenre.HORROR_STEALTH,
        DetectedGameGenre.STANDARD -> GamepadLayoutPreset.STANDARD
    }

    fun parseGenreCode(raw: String?): DetectedGameGenre {
        return when (raw?.trim()?.uppercase(Locale.ROOT).orEmpty()) {
            "FPS", "SHOOTER" -> DetectedGameGenre.FPS
            "ACTION", "ACTION_ADVENTURE", "ADVENTURE", "OPEN_WORLD" -> DetectedGameGenre.ACTION_ADVENTURE
            "NARRATIVE", "STORY", "INTERACTIVE" -> DetectedGameGenre.NARRATIVE
            "RACING", "DRIVING" -> DetectedGameGenre.RACING
            "FIGHTING" -> DetectedGameGenre.FIGHTING
            "SPORTS" -> DetectedGameGenre.SPORTS
            "RPG", "RPG_STRATEGY", "ROLE_PLAYING" -> DetectedGameGenre.RPG
            "STRATEGY", "CARD", "TACTICS" -> DetectedGameGenre.STRATEGY
            "SIMULATION", "SIM", "COMPACT" -> DetectedGameGenre.SIMULATION
            "PLATFORMER", "PLATFORM", "2D", "INDIE", "FAMILY" -> DetectedGameGenre.PLATFORMER
            "SURVIVAL", "SANDBOX", "CRAFTING" -> DetectedGameGenre.SURVIVAL
            "HORROR", "STEALTH", "HORROR_STEALTH" -> DetectedGameGenre.HORROR_STEALTH
            else -> DetectedGameGenre.STANDARD
        }
    }

    fun detectGenre(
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

        // 1. Khớp từ khóa đặc trưng theo độ cụ thể cao nhất trước
        if (matchesAny(combined, NARRATIVE_KEYWORDS)) return DetectedGameGenre.NARRATIVE
        if (matchesAny(combined, RACING_KEYWORDS)) return DetectedGameGenre.RACING
        if (matchesAny(combined, FIGHTING_KEYWORDS)) return DetectedGameGenre.FIGHTING
        if (matchesAny(combined, SPORTS_KEYWORDS)) return DetectedGameGenre.SPORTS
        if (matchesAny(combined, HORROR_STEALTH_KEYWORDS)) return DetectedGameGenre.HORROR_STEALTH
        if (matchesAny(combined, PLATFORMER_KEYWORDS)) return DetectedGameGenre.PLATFORMER
        if (matchesAny(combined, SURVIVAL_KEYWORDS)) return DetectedGameGenre.SURVIVAL
        if (matchesAny(combined, STRATEGY_KEYWORDS)) return DetectedGameGenre.STRATEGY
        if (matchesAny(combined, SIMULATION_KEYWORDS)) return DetectedGameGenre.SIMULATION
        if (matchesAny(combined, FPS_KEYWORDS)) return DetectedGameGenre.FPS
        if (matchesAny(combined, RPG_KEYWORDS)) return DetectedGameGenre.RPG
        if (matchesAny(combined, ACTION_ADVENTURE_KEYWORDS)) return DetectedGameGenre.ACTION_ADVENTURE

        // 2. Tra danh mục thể loại chính thức Xbox Cloud Gaming đã lưu đệm trong máy
        val matchedBookmark = runCatching {
            GameLibraryRepository.findGameForLaunch(gameUrl, gameDisplayName)
        }.getOrNull()
        if (matchedBookmark != null) {
            val catCombined = "${matchedBookmark.category} ${matchedBookmark.categoryEn} ${matchedBookmark.title}".lowercase(Locale.ROOT)
            if (matchesAny(catCombined, NARRATIVE_KEYWORDS) || catCombined.contains("narrative") || catCombined.contains("cốt truyện")) {
                return DetectedGameGenre.NARRATIVE
            }
            if (catCombined.contains("racing") || catCombined.contains("đua xe")) return DetectedGameGenre.RACING
            if (catCombined.contains("sport") || catCombined.contains("thể thao")) return DetectedGameGenre.SPORTS
            if (catCombined.contains("horror") || catCombined.contains("kinh dị") || catCombined.contains("stealth")) {
                return DetectedGameGenre.HORROR_STEALTH
            }
            if (catCombined.contains("platform") || catCombined.contains("đi cảnh")) return DetectedGameGenre.PLATFORMER
            if (catCombined.contains("survival") || catCombined.contains("sinh tồn") || catCombined.contains("sandbox")) {
                return DetectedGameGenre.SURVIVAL
            }
            if (GameLibraryRepository.matchesOfficialGenre(matchedBookmark, "FIGHTING")) return DetectedGameGenre.FIGHTING
            if (GameLibraryRepository.matchesOfficialGenre(matchedBookmark, "SHOOTER")) return DetectedGameGenre.FPS
            if (GameLibraryRepository.matchesOfficialGenre(matchedBookmark, "STRATEGY")) return DetectedGameGenre.STRATEGY
            if (GameLibraryRepository.matchesOfficialGenre(matchedBookmark, "SIMULATION")) return DetectedGameGenre.SIMULATION
            if (GameLibraryRepository.matchesOfficialGenre(matchedBookmark, "RPG")) return DetectedGameGenre.RPG
            if (GameLibraryRepository.matchesOfficialGenre(matchedBookmark, "FAMILY")) return DetectedGameGenre.PLATFORMER
            if (GameLibraryRepository.matchesOfficialGenre(matchedBookmark, "ACTION")) return DetectedGameGenre.ACTION_ADVENTURE
            if (GameLibraryRepository.matchesOfficialGenre(matchedBookmark, "INDIE")) return DetectedGameGenre.ACTION_ADVENTURE
        }

        return DetectedGameGenre.STANDARD
    }

    /**
     * Xây dựng hồ sơ bố cục hoàn chỉnh cho cặp (Thể loại × Số ngón 2/3/4/5).
     */
    fun buildProfile(
        genre: DetectedGameGenre,
        fingerCount: GamepadFingerCount = defaultFingerCountFor(genre),
        title: String = ""
    ): ResolvedAutoGamepadProfile {
        val offsets = LinkedHashMap<String, Pair<Float, Float>>()
        val scales = LinkedHashMap<String, Float>()
        val opacities = LinkedHashMap<String, Float>()
        val behaviors = LinkedHashMap<String, GamepadButtonBehavior>()
        val customButtons = mutableListOf<CustomGamepadButtonDef>()
        var abxySplit = false
        var analogSwipeTriggers: Boolean? = null

        // Lớp 1: Điều chỉnh đặc thù theo từng thể loại (nhấn mạnh nút chính, thu nhẹ nút phụ — KHÔNG ẩn nút)
        when (genre) {
            DetectedGameGenre.FPS -> {
                abxySplit = true
                scales["btn_lt"] = 1.18f
                scales["btn_rt"] = 1.24f
                scales["left_stick"] = 1.08f
                scales["right_stick"] = 1.14f
                scales["dpad"] = 0.80f
                scales["btn_a"] = 1.06f
                scales["btn_b"] = 1.02f
                scales["btn_x"] = 0.98f
                scales["btn_y"] = 0.94f
                scales["btn_l3"] = 0.84f
                scales["btn_r3"] = 0.96f
                opacities["dpad"] = 0.62f
                opacities["btn_l3"] = 0.68f
                offsets["right_stick"] = toOffset("right_stick", 0.72f, 0.78f)
                offsets["btn_a"] = toOffset("btn_a", 0.91f, 0.86f)
                offsets["btn_b"] = toOffset("btn_b", 0.94f, 0.71f)
                offsets["btn_x"] = toOffset("btn_x", 0.83f, 0.64f)
                offsets["btn_y"] = toOffset("btn_y", 0.90f, 0.56f)
                behaviors["btn_lt"] = GamepadButtonBehavior(widthScale = 1.14f, heightScale = 1.12f)
                behaviors["btn_rt"] = GamepadButtonBehavior(widthScale = 1.18f, heightScale = 1.16f)
            }

            DetectedGameGenre.ACTION_ADVENTURE -> {
                abxySplit = false
                scales["left_stick"] = 1.08f
                scales["right_stick"] = 1.06f
                scales["abxy"] = 1.06f
                scales["dpad"] = 0.86f
                scales["btn_lt"] = 1.08f
                scales["btn_rt"] = 1.12f
                scales["btn_lb"] = 1.04f
                scales["btn_rb"] = 1.08f
                scales["btn_l3"] = 0.86f
                scales["btn_r3"] = 0.88f
                opacities["dpad"] = 0.72f
            }

            DetectedGameGenre.NARRATIVE -> {
                // Game cốt truyện (Tell Me Why, Life is Strange, Walking Dead...):
                // Thoáng hình điện ảnh, ABXY chọn hội thoại tách rõ, cò và L3/R3 gọn nhẹ ở rìa.
                abxySplit = false
                scales["left_stick"] = 0.94f
                scales["right_stick"] = 0.92f
                scales["abxy"] = 1.06f
                scales["dpad"] = 0.80f
                scales["btn_lt"] = 0.90f
                scales["btn_rt"] = 0.94f
                scales["btn_lb"] = 0.88f
                scales["btn_rb"] = 0.92f
                scales["btn_l3"] = 0.78f
                scales["btn_r3"] = 0.78f
                opacities["btn_l3"] = 0.55f
                opacities["btn_r3"] = 0.55f
                opacities["dpad"] = 0.64f
                offsets["left_stick"] = toOffset("left_stick", 0.09f, 0.82f)
                offsets["dpad"] = toOffset("dpad", 0.23f, 0.84f)
                offsets["right_stick"] = toOffset("right_stick", 0.77f, 0.84f)
                offsets["abxy"] = toOffset("abxy", 0.91f, 0.82f)
            }

            DetectedGameGenre.RACING -> {
                abxySplit = false
                analogSwipeTriggers = true
                scales["left_stick"] = 1.18f
                scales["btn_lt"] = 1.20f
                scales["btn_rt"] = 1.26f
                scales["abxy"] = 0.98f
                scales["right_stick"] = 0.74f
                scales["dpad"] = 0.76f
                scales["btn_l3"] = 0.76f
                scales["btn_r3"] = 0.76f
                opacities["right_stick"] = 0.54f
                opacities["dpad"] = 0.58f
                opacities["btn_l3"] = 0.52f
                opacities["btn_r3"] = 0.52f
                behaviors["btn_lt"] = GamepadButtonBehavior(analogSwipe = true, widthScale = 1.12f, heightScale = 1.30f)
                behaviors["btn_rt"] = GamepadButtonBehavior(analogSwipe = true, widthScale = 1.15f, heightScale = 1.36f)
            }

            DetectedGameGenre.FIGHTING -> {
                // D-Pad lớn vị trí chính ngón cái trái, 6 nút đòn (X-Y-RB / A-B-RT), giữ Cần R nhỏ gọn ở rìa (không ẩn)
                abxySplit = true
                scales["dpad"] = 1.24f
                scales["left_stick"] = 0.74f
                scales["right_stick"] = 0.70f
                scales["btn_x"] = 1.12f
                scales["btn_y"] = 1.12f
                scales["btn_a"] = 1.12f
                scales["btn_b"] = 1.12f
                scales["btn_rb"] = 1.08f
                scales["btn_rt"] = 1.08f
                scales["btn_l3"] = 0.74f
                scales["btn_r3"] = 0.74f
                opacities["left_stick"] = 0.54f
                opacities["right_stick"] = 0.48f
                opacities["btn_l3"] = 0.50f
                opacities["btn_r3"] = 0.50f
                offsets["dpad"] = toOffset("dpad", 0.12f, 0.78f)
                offsets["left_stick"] = toOffset("left_stick", 0.25f, 0.80f)
                offsets["right_stick"] = toOffset("right_stick", 0.65f, 0.82f)
                offsets["btn_x"] = toOffset("btn_x", 0.76f, 0.68f)
                offsets["btn_y"] = toOffset("btn_y", 0.85f, 0.68f)
                offsets["btn_a"] = toOffset("btn_a", 0.76f, 0.84f)
                offsets["btn_b"] = toOffset("btn_b", 0.85f, 0.84f)
            }

            DetectedGameGenre.SPORTS -> {
                abxySplit = true
                scales["left_stick"] = 1.16f
                scales["right_stick"] = 0.86f
                scales["dpad"] = 0.76f
                scales["btn_rt"] = 1.20f
                scales["btn_lt"] = 1.08f
                scales["btn_a"] = 1.12f
                scales["btn_b"] = 1.12f
                scales["btn_x"] = 1.02f
                scales["btn_y"] = 1.00f
                scales["btn_l3"] = 0.76f
                scales["btn_r3"] = 0.76f
                opacities["dpad"] = 0.58f
                opacities["btn_l3"] = 0.54f
                opacities["btn_r3"] = 0.54f
                offsets["btn_a"] = toOffset("btn_a", 0.87f, 0.87f)
                offsets["btn_b"] = toOffset("btn_b", 0.94f, 0.76f)
                offsets["btn_x"] = toOffset("btn_x", 0.82f, 0.72f)
                offsets["btn_y"] = toOffset("btn_y", 0.89f, 0.61f)
            }

            DetectedGameGenre.RPG -> {
                abxySplit = false
                scales["left_stick"] = 0.96f
                scales["right_stick"] = 0.94f
                scales["dpad"] = 0.96f
                scales["abxy"] = 0.98f
                scales["btn_lb"] = 0.96f
                scales["btn_rb"] = 0.96f
                scales["btn_l3"] = 0.82f
                scales["btn_r3"] = 0.82f
                opacities["btn_l3"] = 0.64f
                opacities["btn_r3"] = 0.64f
                offsets["left_stick"] = toOffset("left_stick", 0.10f, 0.81f)
                offsets["dpad"] = toOffset("dpad", 0.24f, 0.82f)
                offsets["right_stick"] = toOffset("right_stick", 0.76f, 0.82f)
                offsets["abxy"] = toOffset("abxy", 0.90f, 0.81f)
            }

            DetectedGameGenre.STRATEGY -> {
                // Chiến thuật & thẻ bài: sát mép mở rộng bản đồ/bàn bài, ưu tiên A/B và LB/RB chuyển thẻ/nhóm
                abxySplit = false
                scales["left_stick"] = 0.94f
                scales["right_stick"] = 0.92f
                scales["dpad"] = 0.94f
                scales["abxy"] = 0.96f
                scales["btn_lb"] = 1.04f
                scales["btn_rb"] = 1.04f
                scales["btn_lt"] = 0.92f
                scales["btn_rt"] = 0.92f
                scales["btn_l3"] = 0.82f
                scales["btn_r3"] = 0.82f
                offsets["left_stick"] = toOffset("left_stick", 0.09f, 0.82f)
                offsets["dpad"] = toOffset("dpad", 0.23f, 0.84f)
                offsets["right_stick"] = toOffset("right_stick", 0.77f, 0.84f)
                offsets["abxy"] = toOffset("abxy", 0.91f, 0.82f)
            }

            DetectedGameGenre.SIMULATION -> {
                // Mô phỏng: giữ rõ đủ 100% nút (kể cả L3/R3/D-Pad) nhưng gọn sát hai mép
                abxySplit = false
                scales["left_stick"] = 0.94f
                scales["right_stick"] = 0.94f
                scales["dpad"] = 0.92f
                scales["abxy"] = 0.94f
                scales["btn_lt"] = 0.96f
                scales["btn_rt"] = 0.96f
                scales["btn_lb"] = 0.94f
                scales["btn_rb"] = 0.94f
                scales["btn_l3"] = 0.90f
                scales["btn_r3"] = 0.90f
                offsets["left_stick"] = toOffset("left_stick", 0.09f, 0.82f)
                offsets["dpad"] = toOffset("dpad", 0.23f, 0.83f)
                offsets["right_stick"] = toOffset("right_stick", 0.77f, 0.83f)
                offsets["abxy"] = toOffset("abxy", 0.91f, 0.82f)
            }

            DetectedGameGenre.PLATFORMER -> {
                // Đi cảnh 2D: D-Pad + Cần trái dễ dùng, ABXY rộng chắc tay, RT/RB lướt nhạy
                abxySplit = false
                scales["left_stick"] = 1.04f
                scales["dpad"] = 1.12f
                scales["abxy"] = 1.10f
                scales["right_stick"] = 0.78f
                scales["btn_rt"] = 1.10f
                scales["btn_rb"] = 1.06f
                scales["btn_l3"] = 0.78f
                scales["btn_r3"] = 0.78f
                opacities["right_stick"] = 0.56f
                opacities["btn_l3"] = 0.54f
                opacities["btn_r3"] = 0.54f
            }

            DetectedGameGenre.SURVIVAL -> {
                abxySplit = false
                scales["left_stick"] = 1.06f
                scales["right_stick"] = 1.08f
                scales["abxy"] = 1.02f
                scales["dpad"] = 0.90f
                scales["btn_lb"] = 1.06f
                scales["btn_rb"] = 1.06f
                scales["btn_lt"] = 1.10f
                scales["btn_rt"] = 1.12f
            }

            DetectedGameGenre.HORROR_STEALTH -> {
                abxySplit = false
                scales["left_stick"] = 1.04f
                scales["right_stick"] = 1.08f
                scales["abxy"] = 0.96f
                scales["dpad"] = 0.86f
                scales["btn_lt"] = 1.12f
                scales["btn_rt"] = 1.14f
                scales["btn_lb"] = 1.02f
                scales["btn_rb"] = 1.02f
                opacities["dpad"] = 0.64f
                opacities["btn_view"] = 0.66f
                opacities["btn_menu"] = 0.66f
            }

            DetectedGameGenre.STANDARD -> {
                // Chuẩn Xbox cân đối sạch sẽ
            }
        }

        // Lớp 2: Sắp xếp công thái học theo đúng số ngón tay (2 / 3 / 4 / 5 ngón)
        applyFingerCountMatrix(
            genre = genre,
            fingerCount = fingerCount,
            offsets = offsets,
            scales = scales,
            customButtons = customButtons
        )

        return ResolvedAutoGamepadProfile(
            source = AutoLayoutSource.GENRE_AUTO,
            genre = genre,
            basePreset = presetForGenre(genre),
            matchedTitle = title,
            schemaVersion = 2,
            offsets = SmartGamepadLayoutCatalog.sanitizeAndValidateOffsets(offsets),
            portraitOffsets = emptyMap(), // Màn dọc dùng khung cầm tay nửa dưới chuyên biệt chống đè nút
            scales = scales,
            opacities = opacities,
            hiddenButtons = emptySet(),
            behaviors = behaviors,
            analogSwipeTriggers = analogSwipeTriggers,
            abxySplit = abxySplit,
            dpadSplit = false,
            customButtons = customButtons
        )
    }

    /**
     * Áp dụng ma trận vị trí 2 / 3 / 4 / 5 ngón lên cả hồ sơ mặc định lẫn hồ sơ máy chủ.
     */
    fun applyFingerCountToProfile(
        profile: ResolvedAutoGamepadProfile,
        fingerCount: GamepadFingerCount
    ): ResolvedAutoGamepadProfile {
        val offsets = LinkedHashMap<String, Pair<Float, Float>>(profile.offsets)
        val scales = LinkedHashMap<String, Float>(profile.scales)
        val customButtons = profile.customButtons.toMutableList()
        applyFingerCountMatrix(
            genre = profile.genre,
            fingerCount = fingerCount,
            offsets = offsets,
            scales = scales,
            customButtons = customButtons
        )
        return profile.copy(
            offsets = SmartGamepadLayoutCatalog.sanitizeAndValidateOffsets(offsets),
            portraitOffsets = emptyMap(),
            scales = scales,
            customButtons = customButtons.take(4)
        )
    }

    private fun applyFingerCountMatrix(
        genre: DetectedGameGenre,
        fingerCount: GamepadFingerCount,
        offsets: MutableMap<String, Pair<Float, Float>>,
        scales: MutableMap<String, Float>,
        customButtons: MutableList<CustomGamepadButtonDef>
    ) {
        val isLeftIndexPrimary = genre == DetectedGameGenre.FPS ||
            genre == DetectedGameGenre.HORROR_STEALTH ||
            genre == DetectedGameGenre.SURVIVAL ||
            genre == DetectedGameGenre.ACTION_ADVENTURE

        when (fingerCount) {
            GamepadFingerCount.TWO -> {
                // 2 NGÓN (Hai ngón cái): kéo cò LT/LB và RT/RB hạ thấp vào vòng cung tầm với ngón cái
                offsets["btn_lt"] = toOffset("btn_lt", 0.08f, 0.44f)
                offsets["btn_lb"] = toOffset("btn_lb", 0.18f, 0.44f)
                offsets["btn_l3"] = toOffset("btn_l3", 0.26f, 0.54f)

                if (genre == DetectedGameGenre.FIGHTING) {
                    // Đối kháng 2 ngón: đưa RB và RT sát cụm 6 nút máy thùng ngay tầm ngón cái phải
                    offsets["btn_rb"] = toOffset("btn_rb", 0.94f, 0.68f)
                    offsets["btn_rt"] = toOffset("btn_rt", 0.94f, 0.84f)
                    offsets["btn_r3"] = toOffset("btn_r3", 0.74f, 0.50f)
                } else {
                    offsets["btn_rt"] = toOffset("btn_rt", 0.92f, 0.44f)
                    offsets["btn_rb"] = toOffset("btn_rb", 0.82f, 0.44f)
                    offsets["btn_r3"] = toOffset("btn_r3", 0.74f, 0.54f)
                }

                // Bắn súng 2 ngón: thêm 1 nút phụ Ngắm+Bắn nhanh (LT+RT) ngay tầm ngón cái phải
                if (genre == DetectedGameGenre.FPS && customButtons.none { it.id == "custom_1" }) {
                    customButtons.add(
                        CustomGamepadButtonDef(
                            id = "custom_1",
                            isRound = false,
                            targetButtons = setOf(6, 7)
                        )
                    )
                    offsets["custom_1"] = toOffset("custom_1", 0.74f, 0.42f)
                    scales["custom_1"] = 0.94f
                }
            }

            GamepadFingerCount.THREE -> {
                // 3 NGÓN (2 ngón cái + 1 ngón trỏ):
                if (isLeftIndexPrimary) {
                    // Ngón trỏ trái giữ góc trên-trái (LT + LB + nút bắn nhanh RT bên trái cho FPS)
                    offsets["btn_lt"] = toOffset("btn_lt", 0.09f, 0.16f)
                    offsets["btn_lb"] = toOffset("btn_lb", 0.20f, 0.16f)
                    offsets["btn_l3"] = toOffset("btn_l3", 0.24f, 0.52f)
                    scales["btn_lt"] = (scales["btn_lt"] ?: 1.0f).coerceAtLeast(1.16f)

                    // Bên phải hạ gọn trong tầm ngón cái phải
                    offsets["btn_rt"] = toOffset("btn_rt", 0.92f, 0.42f)
                    offsets["btn_rb"] = toOffset("btn_rb", 0.82f, 0.42f)
                    offsets["btn_r3"] = toOffset("btn_r3", 0.74f, 0.52f)

                    if (genre == DetectedGameGenre.FPS && customButtons.none { it.id == "custom_1" }) {
                        customButtons.add(
                            CustomGamepadButtonDef(
                                id = "custom_1",
                                isRound = false,
                                targetButtons = setOf(7) // Nút bắn RT phụ cho ngón trỏ trái
                            )
                        )
                        offsets["custom_1"] = toOffset("custom_1", 0.09f, 0.30f)
                        scales["custom_1"] = 1.08f
                    }
                } else {
                    // Ngón trỏ phải giữ góc trên-phải (RT Ga/Chạy/Lướt + RB)
                    offsets["btn_rt"] = toOffset("btn_rt", 0.91f, 0.16f)
                    offsets["btn_rb"] = toOffset("btn_rb", 0.80f, 0.16f)
                    offsets["btn_r3"] = toOffset("btn_r3", 0.76f, 0.52f)
                    scales["btn_rt"] = (scales["btn_rt"] ?: 1.0f).coerceAtLeast(1.16f)

                    // Bên trái hạ gọn tầm ngón cái trái
                    offsets["btn_lt"] = toOffset("btn_lt", 0.08f, 0.44f)
                    offsets["btn_lb"] = toOffset("btn_lb", 0.18f, 0.44f)
                    offsets["btn_l3"] = toOffset("btn_l3", 0.26f, 0.54f)
                }
            }

            GamepadFingerCount.FOUR -> {
                // 4 NGÓN (Claw tiêu chuẩn: 2 ngón cái + 2 ngón trỏ)
                offsets["btn_lt"] = toOffset("btn_lt", 0.09f, 0.16f)
                offsets["btn_lb"] = toOffset("btn_lb", 0.20f, 0.16f)
                offsets["btn_l3"] = toOffset("btn_l3", 0.09f, 0.32f)

                offsets["btn_rt"] = toOffset("btn_rt", 0.91f, 0.16f)
                offsets["btn_rb"] = toOffset("btn_rb", 0.80f, 0.16f)
                offsets["btn_r3"] = toOffset("btn_r3", 0.91f, 0.32f)

                scales["btn_lt"] = (scales["btn_lt"] ?: 1.0f).coerceAtLeast(1.14f)
                scales["btn_rt"] = (scales["btn_rt"] ?: 1.0f).coerceAtLeast(1.18f)
            }

            GamepadFingerCount.FIVE -> {
                // 5 NGÓN (Chuyên sâu: 2 cái + 2 trỏ + 1 ngón giữa phía trên-trong)
                offsets["btn_lt"] = toOffset("btn_lt", 0.08f, 0.15f)
                offsets["btn_lb"] = toOffset("btn_lb", 0.18f, 0.24f)
                offsets["btn_l3"] = toOffset("btn_l3", 0.08f, 0.32f)

                offsets["btn_rt"] = toOffset("btn_rt", 0.92f, 0.15f)
                offsets["btn_rb"] = toOffset("btn_rb", 0.82f, 0.24f)
                offsets["btn_r3"] = toOffset("btn_r3", 0.92f, 0.32f)

                scales["btn_lt"] = (scales["btn_lt"] ?: 1.0f).coerceAtLeast(1.14f)
                scales["btn_rt"] = (scales["btn_rt"] ?: 1.0f).coerceAtLeast(1.18f)

                // Cụm phím nhanh dành riêng cho ngón giữa ở vùng trên-trong (không chạm thanh hệ thống)
                val (fifthTargets, sixthTargets) = when (genre) {
                    DetectedGameGenre.FPS,
                    DetectedGameGenre.HORROR_STEALTH -> setOf(1) to setOf(2) // B (Ngồi/Trượt) & X (Nạp đạn)
                    DetectedGameGenre.ACTION_ADVENTURE,
                    DetectedGameGenre.RPG,
                    DetectedGameGenre.SURVIVAL -> setOf(1) to setOf(0) // B (Né) & A (Nhảy/Tương tác)
                    DetectedGameGenre.PLATFORMER -> setOf(0) to setOf(2) // A (Nhảy) & X (Đánh)
                    DetectedGameGenre.FIGHTING -> setOf(2, 3) to setOf(0, 1) // X+Y & A+B
                    DetectedGameGenre.RACING -> setOf(0) to setOf(2) // A (Phanh tay) & X (Về số)
                    DetectedGameGenre.SPORTS -> setOf(1) to setOf(0) // B (Sút/Chuồi) & A (Chuyền)
                    DetectedGameGenre.STRATEGY,
                    DetectedGameGenre.SIMULATION,
                    DetectedGameGenre.NARRATIVE,
                    DetectedGameGenre.STANDARD -> setOf(0) to setOf(1) // A (Chọn) & B (Hủy)
                }

                if (customButtons.none { it.id == "custom_1" }) {
                    customButtons.add(
                        CustomGamepadButtonDef(
                            id = "custom_1",
                            isRound = true,
                            targetButtons = fifthTargets
                        )
                    )
                }
                offsets["custom_1"] = toOffset("custom_1", 0.72f, 0.16f)
                scales["custom_1"] = 0.98f

                if (customButtons.none { it.id == "custom_2" }) {
                    customButtons.add(
                        CustomGamepadButtonDef(
                            id = "custom_2",
                            isRound = true,
                            targetButtons = sixthTargets
                        )
                    )
                }
                offsets["custom_2"] = toOffset("custom_2", 0.28f, 0.16f)
                scales["custom_2"] = 0.96f
            }
        }
    }

    private fun matchesAny(text: String, keywords: List<String>): Boolean {
        for (kw in keywords) {
            if (text.contains(kw)) return true
        }
        return false
    }

    private val NARRATIVE_KEYWORDS = listOf(
        "tell_me_why", "tell me why", "life_is_strange", "life is strange", "as_dusk_falls", "as dusk falls",
        "walking_dead", "walking dead", "firewatch", "road_96", "road 96", "pentiment", "citizen_sleeper",
        "citizen sleeper", "still_wakes_the_deep", "still wakes the deep", "hellblade", "telltale",
        "wolf_among_us", "wolf among us", "detroit", "heavy_rain", "beyond_two_souls", "what_remains",
        "edith_finch", "oxenfree", "coffee_talk", "kentucky_route", "return_to_grace", "open_roads",
        "harold_halibut", "dordogne", "venba", "a_short_hike", "unpacking", "gris", "soma"
    )

    private val RACING_KEYWORDS = listOf(
        "forza", "need_for_speed", "need for speed", "nfs", "dirt", "f1_", "f1 ", "f1-",
        "grid", "wreckfest", "burnout", "asphalt", "hot_wheels", "hot wheels",
        "motogp", "the_crew", "the crew", "rally", "drift", "racing", "motorsport",
        "nascar", "gran_turismo", "assetto", "carx", "f1_2", "wrc", "art_of_rally"
    )

    private val FIGHTING_KEYWORDS = listOf(
        "mortal_kombat", "mortal kombat", "street_fighter", "street fighter", "tekken",
        "injustice", "killer_instinct", "killer instinct", "guilty_gear", "guilty gear",
        "fighterz", "soulcalibur", "king_of_fighters", "brawlhalla", "fighting",
        "boxing", "ufc", "wwe", "gang_beasts", "party_animals", "multiversus", "sifu"
    )

    private val SPORTS_KEYWORDS = listOf(
        "fifa", "ea_sports_fc", "ea sports fc", "fc_24", "fc_25", "fc_26", "fc 24", "fc 25", "fc 26",
        "nba_2k", "nba 2k", "madden", "nhl_", "nhl ", "mlb_", "mlb ", "pga_tour", "pga tour",
        "rocket_league", "rocket league", "efootball", "football", "soccer", "tennis", "golf",
        "descenders", "riders_republic", "riders republic", "skate", "steep", "rematch", "topspin"
    )

    private val HORROR_STEALTH_KEYWORDS = listOf(
        "resident_evil", "resident evil", "dead_space", "dead space", "outlast", "amnesia",
        "hitman", "splinter_cell", "splinter cell", "metal_gear", "metal gear", "alan_wake",
        "alan wake", "silent_hill", "silent hill", "alien_isolation", "alien isolation",
        "plague_tale", "plague tale", "evil_within", "evil within", "phasmophobia", "dead_by_daylight",
        "dead by daylight", "texas_chain_saw", "little_nightmares", "little nightmares", "scorn",
        "signalis", "bramble", "layers_of_fear", "aragami", "thief", "dishonored"
    )

    private val PLATFORMER_KEYWORDS = listOf(
        "hollow_knight", "hollow knight", "ori_and", "ori ", "celeste", "dead_cells", "dead cells",
        "cuphead", "crash_bandicoot", "crash bandicoot", "spyro", "limbo", "inside", "rayman",
        "sonic", "psychonauts", "super_meat_boy", "super lucky", "banjo", "shovel_knight",
        "blasphemous", "nine_sols", "prince_of_persia_the_lost_crown", "neon_white", "hi-fi_rush",
        "hi fi rush", "it_takes_two", "it takes two", "split_fiction", "unravel", "human_fall_flat",
        "gang_beasts", "fall_guys", "minecraft_dungeons", "lego_", "lego "
    )

    private val SURVIVAL_KEYWORDS = listOf(
        "minecraft", "palworld", "ark_", "ark:", "ark ", "sea_of_thieves", "sea of thieves",
        "grounded", "valheim", "subnautica", "no_man_s_sky", "no mans sky", "state_of_decay",
        "state of decay", "dayz", "rust", "7_days", "7 days", "terraria", "dont_starve",
        "don't starve", "core_keeper", "core keeper", "raft", "conan_exiles", "stranded_deep",
        "green_hell", "the_long_dark", "the long dark", "medieval_dynasty", "astroneer", "deep_rock"
    )

    private val STRATEGY_KEYWORDS = listOf(
        "age_of_empires", "age of empires", "age_of_mythology", "age of mythology", "halo_wars",
        "halo wars", "civilization", "stellaris", "frostpunk", "crusader_kings", "crusader kings",
        "manor_lords", "manor lords", "xcom", "balatro", "slay_the_spire", "slay the spire",
        "monster_train", "monster train", "football_manager", "football manager", "gears_tactics",
        "wargroove", "into_the_breach", "wildfrost", "inscryption", "wartales", "total_war",
        "company_of_heroes", "command_&_conquer", "dungeon_of_the_endless", "darkest_dungeon"
    )

    private val SIMULATION_KEYWORDS = listOf(
        "flight_simulator", "flight simulator", "farming_simulator", "farming simulator",
        "cities_skylines", "cities: skylines", "cities skylines", "powerwash", "house_flipper",
        "house flipper", "two_point", "two point", "the_sims", "the sims", "snowrunner",
        "mudrunner", "expeditions", "lawn_mowing", "car_mechanic", "train_sim", "bus_simulator",
        "stardew", "coral_island", "my_time_at", "slime_rancher", "slime rancher", "goat_simulator",
        "goat simulator", "jurassic_world_evolution", "planet_coaster", "planet_zoo", "f1_manager"
    )

    private val FPS_KEYWORDS = listOf(
        "fortnite", "halo", "call_of_duty", "call of duty", "warzone", "black_ops", "modern_warfare",
        "battlefield", "doom", "apex", "overwatch", "rainbow_six", "rainbow six", "sniper",
        "far_cry", "far cry", "gears", "destiny", "titanfall", "wolfenstein", "borderlands",
        "pubg", "crysis", "metro", "stalker", "payday", "insurgency", "hell_let_loose",
        "hell let loose", "valorant", "counter_strike", "shooter", "quake", "atomic_heart",
        "deathloop", "prey", "high_on_life", "robocop", "the_finals", "remnant", "back_4_blood",
        "left_4_dead", "world_war_z", "zombie_army", "ready_or_not", "star_wars_battlefront"
    )

    private val RPG_KEYWORDS = listOf(
        "starfield", "skyrim", "oblivion", "morrowind", "persona", "diablo", "octopath",
        "baldur", "sea_of_stars", "sea of stars", "final_fantasy", "final fantasy", "metaphor",
        "expedition_33", "expedition 33", "dragon_age", "dragon age", "mass_effect", "mass effect",
        "witcher", "fallout", "pillars_of_eternity", "wasteland", "chained_echoes", "avowed",
        "outer_worlds", "outer worlds", "cyberpunk", "elden_ring", "elden ring", "dark_souls",
        "dark souls", "lies_of_p", "lies of p", "lords_of_the_fallen", "monster_hunter",
        "monster hunter", "ni_no_kuni", "tales_of", "yakuza_like_a_dragon", "kingdom_come",
        "dragons_dogma", "hogwarts_legacy", "hogwarts legacy", "mount_&_blade", "fable"
    )

    private val ACTION_ADVENTURE_KEYWORDS = listOf(
        "grand_theft_auto", "gta", "red_dead", "red dead", "assassin", "tomb_raider", "tomb raider",
        "batman", "watch_dogs", "watch dogs", "control", "star_wars_jedi", "jedi", "indiana_jones",
        "indiana jones", "yakuza", "like_a_dragon", "mafia", "saints_row", "just_cause", "sleeping_dogs",
        "hades", "devil_may_cry", "ninja_gaiden", "sekiro", "shadow_of_war", "shadow_of_mordor",
        "quantum_break", "sunset_overdrive", "immortals_fenyx", "south_of_midnight", "atlas_fallen",
        "evil_west", "gotham_knights", "guardians_of_the_galaxy", "marvel", "vampire_survivors"
    )
}
