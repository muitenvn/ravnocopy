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

    private fun setDims(
        behaviors: MutableMap<String, GamepadButtonBehavior>,
        nodeId: String,
        widthScale: Float,
        heightScale: Float,
        analogSwipe: Boolean? = null
    ) {
        val prev = behaviors[nodeId] ?: GamepadButtonBehavior()
        behaviors[nodeId] = prev.copy(
            widthScale = widthScale.coerceIn(0.60f, 1.80f),
            heightScale = heightScale.coerceIn(0.60f, 1.80f),
            analogSwipe = analogSwipe ?: prev.analogSwipe
        )
    }

    /**
     * Xây dựng hồ sơ bố cục hoàn chỉnh cho cặp (Thể loại × Số ngón 2/3/4/5).
     * - Mọi thể loại đều tách riêng 4 nút A / B / X / Y (abxySplit = true) và SẮP XẾP LẠI TỌA ĐỘ TÂM
     *   (absolutePositions) riêng biệt cho từng nút: Cần L, Cần R, D-Pad, A, B, X, Y, LT, LB, L3, RT, RB, R3
     *   cùng tỉ lệ bề ngang × bề dọc phù hợp cách chơi thật của từng thể loại & số ngón.
     * - Không ẩn bất kỳ nút Xbox nào trong hồ sơ mặc định.
     */
    fun buildProfile(
        genre: DetectedGameGenre,
        fingerCount: GamepadFingerCount = defaultFingerCountFor(genre),
        title: String = ""
    ): ResolvedAutoGamepadProfile {
        val positions = LinkedHashMap<String, Pair<Float, Float>>()
        val scales = LinkedHashMap<String, Float>()
        val opacities = LinkedHashMap<String, Float>()
        val behaviors = LinkedHashMap<String, GamepadButtonBehavior>()
        val customButtons = mutableListOf<CustomGamepadButtonDef>()
        val abxySplit = true
        var analogSwipeTriggers: Boolean? = null

        // Lớp 1: Vị trí nền công thái học + kích thước + tỉ lệ bề ngang × bề dọc riêng từng thể loại
        when (genre) {
            DetectedGameGenre.FPS -> {
                // Bắn súng (COD, Halo, Fortnite, Apex, Doom):
                // - Cần ngắm R phóng to đặt ở tâm ngón cái phải (0.70, 0.75)
                // - Cụm A/B/X/Y xếp thành cung dọc sát mép phải kiểu bắn súng di động:
                //   B (Ngồi/Trượt) dưới cùng, A (Nhảy) ngay trên để nhảy-bắn, X (Nạp đạn) & Y (Đổi súng) vòng cung trên
                scales["left_stick"] = 1.02f
                scales["right_stick"] = 1.10f
                scales["dpad"] = 0.76f
                scales["btn_lt"] = 1.04f
                scales["btn_rt"] = 1.06f
                scales["btn_lb"] = 0.94f
                scales["btn_rb"] = 0.94f
                scales["btn_l3"] = 0.86f
                scales["btn_r3"] = 0.92f
                scales["btn_a"] = 1.02f
                scales["btn_b"] = 1.02f
                scales["btn_x"] = 0.94f
                scales["btn_y"] = 0.90f

                setDims(behaviors, "btn_lt", 1.24f, 1.14f)
                setDims(behaviors, "btn_rt", 1.28f, 1.18f)
                setDims(behaviors, "btn_lb", 1.08f, 0.88f)
                setDims(behaviors, "btn_rb", 1.08f, 0.88f)
                setDims(behaviors, "btn_l3", 1.06f, 0.84f)
                setDims(behaviors, "btn_r3", 1.10f, 0.88f)
                setDims(behaviors, "btn_a", 1.16f, 0.92f)
                setDims(behaviors, "btn_b", 1.18f, 0.92f)
                setDims(behaviors, "btn_x", 1.04f, 0.90f)
                setDims(behaviors, "btn_y", 0.98f, 0.88f)

                opacities["dpad"] = 0.58f
                opacities["btn_l3"] = 0.66f

                positions["left_stick"] = 0.12f to 0.74f
                positions["dpad"] = 0.27f to 0.84f
                positions["right_stick"] = 0.70f to 0.75f
                positions["btn_b"] = 0.92f to 0.86f   // Ngồi / Trượt (dưới phải)
                positions["btn_a"] = 0.92f to 0.67f   // Nhảy (giữa phải)
                positions["btn_x"] = 0.82f to 0.52f   // Nạp đạn (vòng cung trong)
                positions["btn_y"] = 0.93f to 0.48f   // Đổi súng (vòng cung trên phải)
            }

            DetectedGameGenre.RACING -> {
                // Đua xe (Asphalt, Forza, NFS, F1, Grid):
                // - Cần L lái xe to rõ bên trái; Cần R xoay camera thu gọn & đẩy sâu vào trong (0.61, 0.84) khỏi vùng ngón cái phải
                // - Bàn đạp Phanh (LT) & Ga (RT) cao dọc hỗ trợ vuốt analog
                // - Nitro (A), Phanh tay/Drift (B), Sang số/Tua lại (X, Y) xếp thành cung bảng táp-lô đua xe
                analogSwipeTriggers = true
                scales["left_stick"] = 1.06f
                scales["right_stick"] = 0.70f
                scales["dpad"] = 0.74f
                scales["btn_lt"] = 1.02f
                scales["btn_rt"] = 1.04f
                scales["btn_lb"] = 0.90f
                scales["btn_rb"] = 0.90f
                scales["btn_l3"] = 0.78f
                scales["btn_r3"] = 0.78f
                scales["btn_a"] = 1.04f
                scales["btn_b"] = 0.98f
                scales["btn_x"] = 0.96f
                scales["btn_y"] = 0.90f

                setDims(behaviors, "btn_lt", 1.12f, 1.38f, analogSwipe = true)
                setDims(behaviors, "btn_rt", 1.16f, 1.44f, analogSwipe = true)
                setDims(behaviors, "btn_lb", 1.04f, 0.84f)
                setDims(behaviors, "btn_rb", 1.04f, 0.84f)
                setDims(behaviors, "btn_l3", 0.96f, 0.80f)
                setDims(behaviors, "btn_r3", 0.96f, 0.80f)
                setDims(behaviors, "btn_a", 1.24f, 0.92f)
                setDims(behaviors, "btn_b", 1.16f, 0.90f)
                setDims(behaviors, "btn_x", 1.10f, 0.88f)
                setDims(behaviors, "btn_y", 0.98f, 0.86f)

                opacities["right_stick"] = 0.46f
                opacities["dpad"] = 0.54f
                opacities["btn_l3"] = 0.50f
                opacities["btn_r3"] = 0.50f

                positions["left_stick"] = 0.13f to 0.73f
                positions["dpad"] = 0.29f to 0.84f
                positions["right_stick"] = 0.61f to 0.84f
                positions["btn_a"] = 0.85f to 0.85f   // Nitro / Phanh tay chính
                positions["btn_b"] = 0.93f to 0.65f   // Drift / Phanh tay phụ
                positions["btn_x"] = 0.76f to 0.68f   // Về số / Góc nhìn
                positions["btn_y"] = 0.86f to 0.49f   // Tua lại / Đổi cam
            }

            DetectedGameGenre.FIGHTING -> {
                // Đối kháng (Mortal Kombat, Tekken, Street Fighter, Guilty Gear):
                // - ĐẢO VỊ TRÍ: D-Pad phóng lớn đặt ra ngoài cùng bên trái (0.12, 0.74), Cần L thu nhỏ đẩy vào trong (0.29, 0.83)
                // - Cần R thu nhỏ tối đa, đẩy hẳn vào giữa-dưới (0.58, 0.85)
                // - Phải là lưới 6 nút máy thùng (X-Y-RB hàng trên, A-B-RT hàng dưới ở 2/3 ngón; 2×2 nghiêng ở 4/5 ngón)
                scales["dpad"] = 1.14f
                scales["left_stick"] = 0.72f
                scales["right_stick"] = 0.68f
                scales["btn_x"] = 1.04f
                scales["btn_y"] = 1.04f
                scales["btn_a"] = 1.04f
                scales["btn_b"] = 1.04f
                scales["btn_rb"] = 0.98f
                scales["btn_rt"] = 0.98f
                scales["btn_lt"] = 0.92f
                scales["btn_lb"] = 0.92f
                scales["btn_l3"] = 0.76f
                scales["btn_r3"] = 0.76f

                setDims(behaviors, "btn_x", 1.14f, 0.94f)
                setDims(behaviors, "btn_y", 1.14f, 0.94f)
                setDims(behaviors, "btn_a", 1.14f, 0.94f)
                setDims(behaviors, "btn_b", 1.14f, 0.94f)
                setDims(behaviors, "btn_rb", 1.02f, 1.04f)
                setDims(behaviors, "btn_rt", 1.00f, 1.02f)
                setDims(behaviors, "btn_lt", 0.98f, 0.86f)
                setDims(behaviors, "btn_lb", 0.98f, 0.86f)
                setDims(behaviors, "btn_l3", 0.94f, 0.80f)
                setDims(behaviors, "btn_r3", 0.94f, 0.80f)

                opacities["left_stick"] = 0.50f
                opacities["right_stick"] = 0.44f
                opacities["btn_l3"] = 0.48f
                opacities["btn_r3"] = 0.48f

                positions["dpad"] = 0.12f to 0.74f
                positions["left_stick"] = 0.29f to 0.83f
                positions["right_stick"] = 0.58f to 0.85f
                positions["btn_x"] = 0.74f to 0.62f
                positions["btn_y"] = 0.835f to 0.62f
                positions["btn_a"] = 0.74f to 0.82f
                positions["btn_b"] = 0.835f to 0.82f
            }

            DetectedGameGenre.SPORTS -> {
                // Thể thao (EA FC / FIFA, eFootball, NBA 2K, Rocket League):
                // - Quạt nút bóng đá di động: A (Chuyền) to rõ ở góc dưới, B (Sút) ở mép ngoài,
                //   X (Tạt/Chuồi) phía trong và Y (Chọc khe) cung trên
                // - Cần kỹ thuật R thu gọn đẩy vào (0.64, 0.82) để không đụng cụm nút chuyền/sút
                scales["left_stick"] = 1.06f
                scales["right_stick"] = 0.80f
                scales["dpad"] = 0.76f
                scales["btn_rt"] = 1.04f
                scales["btn_lt"] = 0.98f
                scales["btn_lb"] = 0.94f
                scales["btn_rb"] = 0.94f
                scales["btn_a"] = 1.06f
                scales["btn_b"] = 1.04f
                scales["btn_x"] = 0.98f
                scales["btn_y"] = 0.98f
                scales["btn_l3"] = 0.78f
                scales["btn_r3"] = 0.78f

                setDims(behaviors, "btn_rt", 1.22f, 1.06f)
                setDims(behaviors, "btn_lt", 1.12f, 0.94f)
                setDims(behaviors, "btn_lb", 1.08f, 0.88f)
                setDims(behaviors, "btn_rb", 1.08f, 0.88f)
                setDims(behaviors, "btn_l3", 0.96f, 0.80f)
                setDims(behaviors, "btn_r3", 0.96f, 0.80f)
                setDims(behaviors, "btn_a", 1.22f, 0.94f)
                setDims(behaviors, "btn_b", 1.18f, 0.94f)
                setDims(behaviors, "btn_x", 1.08f, 0.92f)
                setDims(behaviors, "btn_y", 1.06f, 0.90f)

                opacities["dpad"] = 0.56f
                opacities["btn_l3"] = 0.52f
                opacities["btn_r3"] = 0.52f

                positions["left_stick"] = 0.12f to 0.74f
                positions["dpad"] = 0.28f to 0.84f
                positions["right_stick"] = 0.64f to 0.82f
                positions["btn_a"] = 0.87f to 0.85f   // Chuyền bóng
                positions["btn_b"] = 0.94f to 0.64f   // Sút
                positions["btn_x"] = 0.77f to 0.72f   // Tạt / Tranh bóng
                positions["btn_y"] = 0.83f to 0.52f   // Chọc khe
            }

            DetectedGameGenre.ACTION_ADVENTURE -> {
                // Hành động / Phiêu lưu (GTA, Assassin's Creed, Jedi, Tomb Raider, Souls):
                // - Cung chiến đấu nghiêng theo độ cong ngón cái: A (Nhảy), B (Né đòn bản rộng mép ngoài),
                //   X (Đánh nhanh phía trong), Y (Đánh nặng/Kỹ năng cung trên)
                scales["left_stick"] = 1.04f
                scales["right_stick"] = 1.00f
                scales["dpad"] = 0.86f
                scales["btn_lt"] = 1.00f
                scales["btn_rt"] = 1.04f
                scales["btn_lb"] = 0.98f
                scales["btn_rb"] = 1.02f
                scales["btn_l3"] = 0.86f
                scales["btn_r3"] = 0.90f
                scales["btn_a"] = 1.02f
                scales["btn_b"] = 1.04f
                scales["btn_x"] = 1.00f
                scales["btn_y"] = 0.96f

                setDims(behaviors, "btn_lt", 1.14f, 1.02f)
                setDims(behaviors, "btn_rt", 1.18f, 1.06f)
                setDims(behaviors, "btn_lb", 1.06f, 0.90f)
                setDims(behaviors, "btn_rb", 1.12f, 0.94f)
                setDims(behaviors, "btn_l3", 1.04f, 0.84f)
                setDims(behaviors, "btn_r3", 1.08f, 0.86f)
                setDims(behaviors, "btn_a", 1.14f, 0.94f)
                setDims(behaviors, "btn_b", 1.20f, 0.94f)
                setDims(behaviors, "btn_x", 1.08f, 0.92f)
                setDims(behaviors, "btn_y", 1.02f, 0.90f)

                opacities["dpad"] = 0.72f

                positions["left_stick"] = 0.12f to 0.75f
                positions["dpad"] = 0.27f to 0.82f
                positions["right_stick"] = 0.69f to 0.78f
                positions["btn_a"] = 0.86f to 0.86f   // Nhảy / Tương tác
                positions["btn_b"] = 0.94f to 0.68f   // Né đòn
                positions["btn_x"] = 0.81f to 0.63f   // Đánh / Tương tác
                positions["btn_y"] = 0.91f to 0.48f   // Đòn nặng / Đặc biệt
            }

            DetectedGameGenre.PLATFORMER -> {
                // Đi cảnh 2D / Metroidvania (Hollow Knight, Ori, Celeste, Cuphead, Dead Cells):
                // - Không cần nhiều Cần R -> thu gọn đẩy vào (0.62, 0.84)
                // - Cặp nút cốt lõi X (Đánh/Lướt) + A (Nhảy) xếp NGANG song song hơi chéo kiểu tay cầm đi cảnh để miết 1 ngón cực mượt
                // - Y (Hồi máu/Bản đồ) & B (Kỹ năng) xếp gọn thành hàng trên
                scales["left_stick"] = 0.98f
                scales["dpad"] = 1.08f
                scales["right_stick"] = 0.70f
                scales["btn_rt"] = 1.00f
                scales["btn_rb"] = 0.98f
                scales["btn_lt"] = 0.94f
                scales["btn_lb"] = 0.94f
                scales["btn_l3"] = 0.78f
                scales["btn_r3"] = 0.78f
                scales["btn_a"] = 1.06f
                scales["btn_x"] = 1.04f
                scales["btn_b"] = 0.96f
                scales["btn_y"] = 0.94f

                setDims(behaviors, "btn_a", 1.24f, 0.96f)
                setDims(behaviors, "btn_x", 1.20f, 0.94f)
                setDims(behaviors, "btn_b", 1.06f, 0.90f)
                setDims(behaviors, "btn_y", 1.02f, 0.88f)
                setDims(behaviors, "btn_rt", 1.18f, 0.96f)
                setDims(behaviors, "btn_rb", 1.10f, 0.90f)
                setDims(behaviors, "btn_lt", 1.04f, 0.88f)
                setDims(behaviors, "btn_lb", 1.02f, 0.86f)

                opacities["right_stick"] = 0.48f
                opacities["btn_l3"] = 0.52f
                opacities["btn_r3"] = 0.52f

                positions["left_stick"] = 0.11f to 0.74f
                positions["dpad"] = 0.27f to 0.77f
                positions["right_stick"] = 0.62f to 0.84f
                positions["btn_x"] = 0.77f to 0.79f   // Đánh / Lướt (trái cặp chính)
                positions["btn_a"] = 0.89f to 0.84f   // Nhảy (phải cặp chính)
                positions["btn_y"] = 0.80f to 0.57f   // Hồi máu / Kỹ năng 2
                positions["btn_b"] = 0.93f to 0.62f   // Kỹ năng / Hủy
            }

            DetectedGameGenre.RPG -> {
                // Nhập vai (Skyrim, Witcher, Persona, Diablo, Elden Ring, Starfield):
                // - D-Pad nâng nhẹ cho vòng đồ/thuốc nhanh; quạt 4 kỹ năng A/X/Y/B mở rộng thoáng bên phải
                // - LB/RB rộng ngang để đảo tab hành trang nhanh
                scales["left_stick"] = 0.96f
                scales["right_stick"] = 0.94f
                scales["dpad"] = 0.96f
                scales["btn_lb"] = 0.98f
                scales["btn_rb"] = 0.98f
                scales["btn_lt"] = 0.98f
                scales["btn_rt"] = 0.98f
                scales["btn_l3"] = 0.84f
                scales["btn_r3"] = 0.84f
                scales["btn_a"] = 1.04f
                scales["btn_b"] = 1.00f
                scales["btn_x"] = 0.98f
                scales["btn_y"] = 0.96f

                setDims(behaviors, "btn_lt", 1.12f, 0.94f)
                setDims(behaviors, "btn_rt", 1.12f, 0.94f)
                setDims(behaviors, "btn_lb", 1.16f, 0.88f)
                setDims(behaviors, "btn_rb", 1.16f, 0.88f)
                setDims(behaviors, "btn_l3", 1.02f, 0.82f)
                setDims(behaviors, "btn_r3", 1.02f, 0.82f)
                setDims(behaviors, "btn_a", 1.16f, 0.94f)
                setDims(behaviors, "btn_b", 1.14f, 0.92f)
                setDims(behaviors, "btn_x", 1.08f, 0.92f)
                setDims(behaviors, "btn_y", 1.04f, 0.90f)

                opacities["btn_l3"] = 0.62f
                opacities["btn_r3"] = 0.62f

                positions["left_stick"] = 0.11f to 0.78f
                positions["dpad"] = 0.26f to 0.78f
                positions["right_stick"] = 0.68f to 0.81f
                positions["btn_a"] = 0.89f to 0.86f   // Xác nhận / Chiêu chính
                positions["btn_x"] = 0.79f to 0.70f   // Chiêu 1
                positions["btn_y"] = 0.84f to 0.51f   // Chiêu 2
                positions["btn_b"] = 0.94f to 0.65f   // Né / Quay lại
            }

            DetectedGameGenre.NARRATIVE -> {
                // Game cốt truyện điện ảnh (Tell Me Why, Life is Strange, Walking Dead, Firewatch):
                // - MỞ TOANG hành lang phụ đề ở giữa-dưới (x: 0.26..0.70 trống hoàn toàn)
                // - 4 nút chọn hội thoại X/Y/B/A xếp gọn sát mép phải dạng vòng chọn hội thoại
                scales["left_stick"] = 0.90f
                scales["right_stick"] = 0.86f
                scales["dpad"] = 0.78f
                scales["btn_lt"] = 0.92f
                scales["btn_rt"] = 0.92f
                scales["btn_lb"] = 0.90f
                scales["btn_rb"] = 0.90f
                scales["btn_l3"] = 0.80f
                scales["btn_r3"] = 0.80f
                scales["btn_a"] = 1.02f
                scales["btn_b"] = 0.98f
                scales["btn_x"] = 0.96f
                scales["btn_y"] = 0.96f

                setDims(behaviors, "btn_lt", 1.06f, 0.82f)
                setDims(behaviors, "btn_rt", 1.06f, 0.82f)
                setDims(behaviors, "btn_lb", 1.00f, 0.80f)
                setDims(behaviors, "btn_rb", 1.00f, 0.80f)
                setDims(behaviors, "btn_l3", 0.96f, 0.78f)
                setDims(behaviors, "btn_r3", 0.96f, 0.78f)
                setDims(behaviors, "btn_a", 1.20f, 0.88f)
                setDims(behaviors, "btn_b", 1.14f, 0.88f)
                setDims(behaviors, "btn_x", 1.06f, 0.88f)
                setDims(behaviors, "btn_y", 1.04f, 0.86f)

                opacities["btn_l3"] = 0.52f
                opacities["btn_r3"] = 0.52f
                opacities["dpad"] = 0.60f

                positions["left_stick"] = 0.09f to 0.78f
                positions["dpad"] = 0.21f to 0.85f
                positions["right_stick"] = 0.74f to 0.84f
                positions["btn_y"] = 0.90f to 0.49f   // Lựa chọn trên
                positions["btn_x"] = 0.83f to 0.67f   // Lựa chọn trái
                positions["btn_b"] = 0.95f to 0.67f   // Lựa chọn phải
                positions["btn_a"] = 0.89f to 0.86f   // Xác nhận / Lựa chọn dưới
            }

            DetectedGameGenre.STRATEGY -> {
                // Chiến thuật / Thẻ bài (Age of Empires, Civilization, Balatro, XCOM, Slay the Spire):
                // - Gom tối đa về 2 góc đáy ngoài để chừa trọn bản đồ / bàn bài ở giữa
                // - Cụm A/B/X/Y xếp dạng bảng lệnh 2×2 gọn gàng sát góc dưới phải
                scales["left_stick"] = 0.90f
                scales["right_stick"] = 0.86f
                scales["dpad"] = 0.88f
                scales["btn_lb"] = 1.00f
                scales["btn_rb"] = 1.00f
                scales["btn_lt"] = 0.92f
                scales["btn_rt"] = 0.92f
                scales["btn_l3"] = 0.82f
                scales["btn_r3"] = 0.82f
                scales["btn_a"] = 1.00f
                scales["btn_b"] = 0.96f
                scales["btn_x"] = 0.94f
                scales["btn_y"] = 0.94f

                setDims(behaviors, "btn_lb", 1.18f, 0.86f)
                setDims(behaviors, "btn_rb", 1.18f, 0.86f)
                setDims(behaviors, "btn_lt", 1.06f, 0.84f)
                setDims(behaviors, "btn_rt", 1.06f, 0.84f)
                setDims(behaviors, "btn_l3", 0.98f, 0.80f)
                setDims(behaviors, "btn_r3", 0.98f, 0.80f)
                setDims(behaviors, "btn_a", 1.16f, 0.88f)
                setDims(behaviors, "btn_b", 1.14f, 0.88f)
                setDims(behaviors, "btn_x", 1.06f, 0.86f)
                setDims(behaviors, "btn_y", 1.06f, 0.86f)

                positions["left_stick"] = 0.09f to 0.82f
                positions["dpad"] = 0.22f to 0.85f
                positions["right_stick"] = 0.72f to 0.84f
                positions["btn_x"] = 0.84f to 0.68f   // Xem thông tin
                positions["btn_y"] = 0.94f to 0.68f   // Bộ bài / Menu
                positions["btn_a"] = 0.84f to 0.87f   // Chọn / Xác nhận
                positions["btn_b"] = 0.94f to 0.87f   // Hủy / Qua lượt
            }

            DetectedGameGenre.SIMULATION -> {
                // Mô phỏng (Flight Sim, Farming Sim, SnowRunner, Cities Skylines, Stardew Valley):
                // - Bảng điều khiển buồng lái 2×2 rõ ràng, nâng cỡ L3/R3 & LB/RB để bấm tổ hợp dễ
                scales["left_stick"] = 0.94f
                scales["right_stick"] = 0.94f
                scales["dpad"] = 0.90f
                scales["btn_lt"] = 0.96f
                scales["btn_rt"] = 0.96f
                scales["btn_lb"] = 0.96f
                scales["btn_rb"] = 0.96f
                scales["btn_l3"] = 0.92f
                scales["btn_r3"] = 0.92f
                scales["btn_a"] = 0.96f
                scales["btn_b"] = 0.96f
                scales["btn_x"] = 0.94f
                scales["btn_y"] = 0.94f

                setDims(behaviors, "btn_lt", 1.08f, 0.90f)
                setDims(behaviors, "btn_rt", 1.08f, 0.90f)
                setDims(behaviors, "btn_lb", 1.10f, 0.86f)
                setDims(behaviors, "btn_rb", 1.10f, 0.86f)
                setDims(behaviors, "btn_l3", 1.08f, 0.86f)
                setDims(behaviors, "btn_r3", 1.08f, 0.86f)
                setDims(behaviors, "btn_a", 1.12f, 0.90f)
                setDims(behaviors, "btn_b", 1.10f, 0.90f)
                setDims(behaviors, "btn_x", 1.06f, 0.88f)
                setDims(behaviors, "btn_y", 1.06f, 0.88f)

                positions["left_stick"] = 0.10f to 0.79f
                positions["dpad"] = 0.24f to 0.83f
                positions["right_stick"] = 0.71f to 0.81f
                positions["btn_x"] = 0.84f to 0.66f
                positions["btn_y"] = 0.94f to 0.66f
                positions["btn_a"] = 0.84f to 0.86f
                positions["btn_b"] = 0.94f to 0.86f
            }

            DetectedGameGenre.SURVIVAL -> {
                // Sinh tồn / Chế tạo (Minecraft, Palworld, ARK, Subnautica, Sea of Thieves):
                // - Cần nhìn R rõ ràng (0.70, 0.76); A (Nhảy) to góc dưới phải; X (Chế tạo/Tương tác) & B (Ngồi/Thả) ngang tầng trên;
                //   Y (Túi đồ) ở đỉnh; LB/RB bản rộng đảo thanh ô đồ nhanh
                scales["left_stick"] = 1.02f
                scales["right_stick"] = 1.04f
                scales["dpad"] = 0.86f
                scales["btn_lb"] = 1.00f
                scales["btn_rb"] = 1.00f
                scales["btn_lt"] = 1.02f
                scales["btn_rt"] = 1.04f
                scales["btn_l3"] = 0.84f
                scales["btn_r3"] = 0.84f
                scales["btn_a"] = 1.02f
                scales["btn_b"] = 0.96f
                scales["btn_x"] = 1.02f
                scales["btn_y"] = 0.96f

                setDims(behaviors, "btn_lb", 1.18f, 0.90f)
                setDims(behaviors, "btn_rb", 1.18f, 0.90f)
                setDims(behaviors, "btn_lt", 1.16f, 1.04f)
                setDims(behaviors, "btn_rt", 1.18f, 1.06f)
                setDims(behaviors, "btn_a", 1.16f, 0.94f)
                setDims(behaviors, "btn_x", 1.14f, 0.92f)
                setDims(behaviors, "btn_b", 1.06f, 0.90f)
                setDims(behaviors, "btn_y", 1.06f, 0.90f)

                positions["left_stick"] = 0.11f to 0.76f
                positions["dpad"] = 0.26f to 0.83f
                positions["right_stick"] = 0.70f to 0.76f
                positions["btn_a"] = 0.91f to 0.85f   // Nhảy
                positions["btn_b"] = 0.82f to 0.64f   // Ngồi / Thả đồ
                positions["btn_x"] = 0.93f to 0.64f   // Chế tạo / Tương tác
                positions["btn_y"] = 0.88f to 0.46f   // Túi đồ
            }

            DetectedGameGenre.HORROR_STEALTH -> {
                // Kinh dị / Lén lút (Resident Evil, Dead Space, Hitman, Alan Wake, Metal Gear):
                // - Cần ngắm qua vai R to rõ (0.71, 0.76); B (Ngồi lén lút) nổi bật mép phải;
                //   A (Tương tác/Hạ gục) dưới phải; X (Nạp đạn) & Y (Đèn pin/Túi) vòng trên; nút phụ giảm mờ giữ bầu không khí tối
                scales["left_stick"] = 1.00f
                scales["right_stick"] = 1.06f
                scales["dpad"] = 0.82f
                scales["btn_lt"] = 1.04f
                scales["btn_rt"] = 1.06f
                scales["btn_lb"] = 0.94f
                scales["btn_rb"] = 0.94f
                scales["btn_l3"] = 0.84f
                scales["btn_r3"] = 0.86f
                scales["btn_a"] = 0.98f
                scales["btn_b"] = 1.02f
                scales["btn_x"] = 0.96f
                scales["btn_y"] = 0.92f

                setDims(behaviors, "btn_lt", 1.20f, 1.10f)
                setDims(behaviors, "btn_rt", 1.22f, 1.12f)
                setDims(behaviors, "btn_lb", 1.06f, 0.88f)
                setDims(behaviors, "btn_rb", 1.06f, 0.88f)
                setDims(behaviors, "btn_a", 1.12f, 0.92f)
                setDims(behaviors, "btn_b", 1.18f, 0.92f)
                setDims(behaviors, "btn_x", 1.08f, 0.90f)
                setDims(behaviors, "btn_y", 0.98f, 0.88f)

                opacities["dpad"] = 0.60f
                opacities["btn_view"] = 0.62f
                opacities["btn_menu"] = 0.62f

                positions["left_stick"] = 0.11f to 0.76f
                positions["dpad"] = 0.26f to 0.84f
                positions["right_stick"] = 0.71f to 0.76f
                positions["btn_a"] = 0.88f to 0.86f   // Tương tác
                positions["btn_b"] = 0.94f to 0.67f   // Ngồi / Lén lút
                positions["btn_x"] = 0.82f to 0.56f   // Nạp đạn
                positions["btn_y"] = 0.93f to 0.48f   // Đèn pin / Túi
            }

            DetectedGameGenre.STANDARD -> {
                // Chuẩn Xbox tách ABXY hình thoi gọn gàng, đều tay, chống chạm mép
                scales["left_stick"] = 1.00f
                scales["right_stick"] = 0.98f
                scales["dpad"] = 0.94f
                scales["btn_lt"] = 1.00f
                scales["btn_rt"] = 1.00f
                scales["btn_lb"] = 0.96f
                scales["btn_rb"] = 0.96f
                scales["btn_l3"] = 0.86f
                scales["btn_r3"] = 0.86f

                setDims(behaviors, "btn_lt", 1.10f, 0.96f)
                setDims(behaviors, "btn_rt", 1.10f, 0.96f)
                setDims(behaviors, "btn_lb", 1.04f, 0.90f)
                setDims(behaviors, "btn_rb", 1.04f, 0.90f)
                setDims(behaviors, "btn_l3", 1.02f, 0.84f)
                setDims(behaviors, "btn_r3", 1.02f, 0.84f)
                setDims(behaviors, "btn_a", 1.10f, 0.96f)
                setDims(behaviors, "btn_b", 1.08f, 0.96f)
                setDims(behaviors, "btn_x", 1.04f, 0.96f)
                setDims(behaviors, "btn_y", 1.04f, 0.96f)

                positions["left_stick"] = 0.11f to 0.76f
                positions["dpad"] = 0.26f to 0.82f
                positions["right_stick"] = 0.71f to 0.80f
                positions["btn_y"] = 0.88f to 0.56f
                positions["btn_x"] = 0.81f to 0.71f
                positions["btn_b"] = 0.95f to 0.71f
                positions["btn_a"] = 0.88f to 0.86f
            }
        }

        // Lớp 2: Sắp xếp lại toàn bộ vùng cò/vai + điều chỉnh cụm hành động theo đúng số ngón (2 / 3 / 4 / 5 ngón)
        applyFingerCountMatrix(
            genre = genre,
            fingerCount = fingerCount,
            positions = positions,
            scales = scales,
            behaviors = behaviors,
            customButtons = customButtons
        )

        val validatedPositions = SmartGamepadLayoutCatalog.sanitizeAndValidateAbsolutePositions(
            rawPositions = positions,
            scales = scales,
            behaviors = behaviors
        )

        val fallbackOffsets = LinkedHashMap<String, Pair<Float, Float>>()
        validatedPositions.forEach { (id, pos) ->
            fallbackOffsets[id] = toOffset(id, pos.first, pos.second)
        }

        return ResolvedAutoGamepadProfile(
            source = AutoLayoutSource.GENRE_AUTO,
            genre = genre,
            basePreset = presetForGenre(genre),
            matchedTitle = title,
            schemaVersion = 2,
            offsets = SmartGamepadLayoutCatalog.sanitizeAndValidateOffsets(fallbackOffsets, scales, behaviors),
            absolutePositions = validatedPositions,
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
     * Áp dụng ma trận vị trí & hình dáng ngang/dọc 2 / 3 / 4 / 5 ngón lên cả hồ sơ mặc định lẫn hồ sơ máy chủ.
     * Mọi hồ sơ máy chủ thiếu tọa độ vị trí riêng cho L/R/D-Pad/A/B/X/Y sẽ tự thừa hưởng đầy đủ bố cục chuẩn thể loại × số ngón.
     */
    fun applyFingerCountToProfile(
        profile: ResolvedAutoGamepadProfile,
        fingerCount: GamepadFingerCount
    ): ResolvedAutoGamepadProfile {
        val base = buildProfile(
            genre = profile.genre,
            fingerCount = fingerCount,
            title = profile.matchedTitle
        )
        val positions = LinkedHashMap<String, Pair<Float, Float>>(base.absolutePositions)
        val scales = LinkedHashMap<String, Float>(base.scales).apply { putAll(profile.scales) }
        val opacities = LinkedHashMap<String, Float>(base.opacities).apply { putAll(profile.opacities) }
        val behaviors = LinkedHashMap<String, GamepadButtonBehavior>(base.behaviors).apply { putAll(profile.behaviors) }
        val customButtons = if (profile.customButtons.isNotEmpty()) {
            profile.customButtons.toMutableList()
        } else {
            base.customButtons.toMutableList()
        }

        // Chỉ giữ dịch chuyển rõ rệt từ hồ sơ cộng đồng/AI nếu không thuộc nhóm vai đang do ma trận số ngón quản lý
        val fingerManagedNodes = setOf("btn_lt", "btn_lb", "btn_l3", "btn_r3", "btn_rb", "btn_rt")
        profile.offsets.forEach { (nodeId, delta) ->
            if (nodeId !in fingerManagedNodes) {
                val anchor = ANCHORS[nodeId]
                if (anchor != null && (kotlin.math.abs(delta.first) >= 0.06f || kotlin.math.abs(delta.second) >= 0.06f)) {
                    positions[nodeId] = (anchor.first + delta.first).coerceIn(0.05f, 0.95f) to
                        (anchor.second + delta.second).coerceIn(0.08f, 0.92f)
                }
            }
        }

        applyFingerCountMatrix(
            genre = profile.genre,
            fingerCount = fingerCount,
            positions = positions,
            scales = scales,
            behaviors = behaviors,
            customButtons = customButtons
        )

        val validatedPositions = SmartGamepadLayoutCatalog.sanitizeAndValidateAbsolutePositions(
            rawPositions = positions,
            scales = scales,
            behaviors = behaviors
        )
        val fallbackOffsets = LinkedHashMap<String, Pair<Float, Float>>()
        validatedPositions.forEach { (id, pos) ->
            fallbackOffsets[id] = toOffset(id, pos.first, pos.second)
        }

        return profile.copy(
            offsets = SmartGamepadLayoutCatalog.sanitizeAndValidateOffsets(fallbackOffsets, scales, behaviors),
            absolutePositions = validatedPositions,
            portraitOffsets = emptyMap(),
            scales = scales,
            opacities = opacities,
            behaviors = behaviors,
            abxySplit = true,
            customButtons = customButtons.take(4)
        )
    }

    private fun applyFingerCountMatrix(
        genre: DetectedGameGenre,
        fingerCount: GamepadFingerCount,
        positions: MutableMap<String, Pair<Float, Float>>,
        scales: MutableMap<String, Float>,
        behaviors: MutableMap<String, GamepadButtonBehavior>,
        customButtons: MutableList<CustomGamepadButtonDef>
    ) {
        val isLeftIndexPrimary = genre == DetectedGameGenre.FPS ||
            genre == DetectedGameGenre.HORROR_STEALTH ||
            genre == DetectedGameGenre.SURVIVAL ||
            genre == DetectedGameGenre.ACTION_ADVENTURE
        val isRacing = genre == DetectedGameGenre.RACING
        val isFighting = genre == DetectedGameGenre.FIGHTING

        fun tuneThumbTrigger(nodeId: String) {
            if (isRacing) return // Đua xe giữ bàn đạp cao dọc để vuốt rà ga/phanh
            val prev = behaviors[nodeId] ?: GamepadButtonBehavior()
            behaviors[nodeId] = prev.copy(
                widthScale = prev.widthScale.coerceAtLeast(1.16f).coerceAtMost(1.30f),
                heightScale = prev.heightScale.coerceAtMost(0.92f)
            )
        }

        fun tuneClawTrigger(nodeId: String) {
            val prev = behaviors[nodeId] ?: GamepadButtonBehavior()
            behaviors[nodeId] = prev.copy(
                widthScale = prev.widthScale.coerceAtLeast(1.22f).coerceAtMost(1.36f),
                heightScale = prev.heightScale.coerceAtLeast(1.16f).coerceAtMost(1.46f)
            )
        }

        when (fingerCount) {
            GamepadFingerCount.TWO -> {
                // 2 NGÓN (Hai ngón cái): kéo cò LT/LB và RT/RB hạ xuống tầm ngón cái để không phải với lên đỉnh màn hình
                positions["btn_lt"] = 0.08f to 0.40f
                positions["btn_lb"] = 0.19f to 0.40f
                positions["btn_l3"] = 0.28f to 0.52f
                tuneThumbTrigger("btn_lt")

                when {
                    isRacing -> {
                        // Đua xe 2 ngón: đưa bàn đạp Ga (RT) xuống đúng góc phải dưới như game đua xe di động,
                        // Nitro (A) / Drift (B) / Sang số (X, Y) xếp gọn ngay cạnh bàn đạp Ga
                        positions["btn_lt"] = 0.08f to 0.39f
                        positions["btn_lb"] = 0.20f to 0.37f
                        positions["btn_l3"] = 0.29f to 0.50f

                        positions["btn_rt"] = 0.92f to 0.74f
                        positions["btn_rb"] = 0.92f to 0.45f
                        positions["btn_r3"] = 0.68f to 0.48f

                        positions["btn_a"] = 0.79f to 0.85f  // Nitro ngay cạnh Ga
                        positions["btn_b"] = 0.79f to 0.64f  // Drift / Phanh tay
                        positions["btn_x"] = 0.69f to 0.72f  // Về số / Đổi góc
                        positions["btn_y"] = 0.81f to 0.45f  // Tua lại
                        positions["right_stick"] = 0.57f to 0.85f
                    }
                    isFighting -> {
                        // Đối kháng 2 ngón: lưới 6 nút máy thùng hoàn chỉnh (X-Y-RB hàng trên, A-B-RT hàng dưới)
                        positions["btn_rb"] = 0.93f to 0.62f
                        positions["btn_rt"] = 0.93f to 0.82f
                        positions["btn_r3"] = 0.72f to 0.42f
                    }
                    genre == DetectedGameGenre.FPS -> {
                        // Bắn súng 2 ngón: hạ RT/RB xuống ngay trên cung hành động phải + thêm nút nhanh Ngắm+Bắn (LT+RT)
                        positions["btn_rt"] = 0.91f to 0.31f
                        positions["btn_rb"] = 0.79f to 0.29f
                        positions["btn_r3"] = 0.66f to 0.52f
                        tuneThumbTrigger("btn_rt")

                        if (customButtons.none { it.id == "custom_1" }) {
                            customButtons.add(
                                CustomGamepadButtonDef(
                                    id = "custom_1",
                                    isRound = false,
                                    targetButtons = setOf(6, 7)
                                )
                            )
                        }
                        positions["custom_1"] = 0.72f to 0.40f
                        scales["custom_1"] = 0.94f
                        setDims(behaviors, "custom_1", 1.12f, 0.88f)
                    }
                    else -> {
                        positions["btn_rt"] = 0.92f to 0.33f
                        positions["btn_rb"] = 0.80f to 0.33f
                        positions["btn_r3"] = 0.71f to 0.48f
                        tuneThumbTrigger("btn_rt")
                    }
                }
            }

            GamepadFingerCount.THREE -> {
                // 3 NGÓN (2 ngón cái + 1 ngón trỏ claw):
                if (isLeftIndexPrimary) {
                    // Ngón trỏ trái giữ cụm góc trên-trái (LT/LB + nút bắn phụ cho FPS); tay phải hạ xuống tầm ngón cái
                    positions["btn_lt"] = 0.09f to 0.16f
                    positions["btn_lb"] = 0.22f to 0.16f
                    positions["btn_l3"] = 0.25f to 0.49f
                    tuneClawTrigger("btn_lt")

                    positions["btn_rt"] = 0.91f to 0.31f
                    positions["btn_rb"] = 0.79f to 0.31f
                    positions["btn_r3"] = 0.70f to 0.48f
                    tuneThumbTrigger("btn_rt")

                    if (genre == DetectedGameGenre.FPS) {
                        if (customButtons.none { it.id == "custom_1" }) {
                            customButtons.add(
                                CustomGamepadButtonDef(
                                    id = "custom_1",
                                    isRound = false,
                                    targetButtons = setOf(7) // Nút bắn RT phụ cho ngón trỏ trái
                                )
                            )
                        }
                        positions["custom_1"] = 0.09f to 0.34f
                        scales["custom_1"] = 1.00f
                        setDims(behaviors, "custom_1", 1.24f, 1.08f)
                    }
                } else {
                    // Ngón trỏ phải giữ cụm góc trên-phải (RT Ga/Chạy nhanh + RB); tay trái giữ LT/LB tầm ngón cái
                    positions["btn_rt"] = 0.91f to 0.17f
                    positions["btn_rb"] = 0.78f to 0.17f
                    positions["btn_r3"] = 0.73f to 0.45f
                    tuneClawTrigger("btn_rt")

                    positions["btn_lt"] = 0.09f to 0.39f
                    positions["btn_lb"] = 0.20f to 0.39f
                    positions["btn_l3"] = 0.28f to 0.52f
                    tuneThumbTrigger("btn_lt")

                    if (isFighting) {
                        // Đối kháng 3 ngón: RB/RT lên trỏ phải nên kéo cụm 4 nút đòn rộng thoáng ra sát phải
                        positions["btn_x"] = 0.78f to 0.62f
                        positions["btn_y"] = 0.90f to 0.58f
                        positions["btn_a"] = 0.78f to 0.83f
                        positions["btn_b"] = 0.90f to 0.80f
                    }
                }
            }

            GamepadFingerCount.FOUR -> {
                // 4 NGÓN (Claw đối xứng chuẩn: 2 ngón cái + 2 ngón trỏ):
                // Hai ngón trỏ chiếm trọn hàng trên-ngoài; L3/R3 đặt chéo phía trong khỏi đụng thanh chạy nhanh L3
                positions["btn_lt"] = 0.09f to (if (isRacing) 0.19f else 0.16f)
                positions["btn_lb"] = 0.22f to 0.16f
                positions["btn_l3"] = 0.24f to 0.34f

                positions["btn_rt"] = 0.91f to (if (isRacing) 0.19f else 0.16f)
                positions["btn_rb"] = 0.78f to 0.16f
                positions["btn_r3"] = 0.76f to 0.34f

                tuneClawTrigger("btn_lt")
                tuneClawTrigger("btn_rt")
                setDims(behaviors, "btn_l3", 1.10f, 0.84f)
                setDims(behaviors, "btn_r3", 1.10f, 0.84f)

                if (isFighting) {
                    // Đối kháng 4 ngón: RB/RT lên trỏ phải, 4 nút đòn xếp kiểu fightpad 2×2 nghiêng cực đã tay
                    positions["btn_x"] = 0.78f to 0.62f
                    positions["btn_y"] = 0.90f to 0.58f
                    positions["btn_a"] = 0.78f to 0.83f
                    positions["btn_b"] = 0.90f to 0.80f
                }
            }

            GamepadFingerCount.FIVE -> {
                // 5 NGÓN (Pro Claw: 2 ngón cái + 2 ngón trỏ + ngón giữa phía trên-trong):
                positions["btn_lt"] = 0.08f to (if (isRacing) 0.18f else 0.15f)
                positions["btn_lb"] = 0.20f to 0.26f
                positions["btn_l3"] = 0.08f to 0.36f

                positions["btn_rt"] = 0.92f to (if (isRacing) 0.18f else 0.15f)
                positions["btn_rb"] = 0.80f to 0.26f
                positions["btn_r3"] = 0.92f to 0.36f

                tuneClawTrigger("btn_lt")
                tuneClawTrigger("btn_rt")
                setDims(behaviors, "btn_l3", 1.08f, 0.84f)
                setDims(behaviors, "btn_r3", 1.08f, 0.84f)

                if (isFighting) {
                    positions["btn_x"] = 0.78f to 0.62f
                    positions["btn_y"] = 0.90f to 0.58f
                    positions["btn_a"] = 0.78f to 0.83f
                    positions["btn_b"] = 0.90f to 0.80f
                }

                val (fifthTargets, sixthTargets) = when (genre) {
                    DetectedGameGenre.FPS,
                    DetectedGameGenre.HORROR_STEALTH -> setOf(1) to setOf(2) // B (Ngồi/Trượt) & X (Nạp đạn)
                    DetectedGameGenre.ACTION_ADVENTURE,
                    DetectedGameGenre.RPG,
                    DetectedGameGenre.SURVIVAL -> setOf(1) to setOf(0) // B (Né) & A (Nhảy/Tương tác)
                    DetectedGameGenre.PLATFORMER -> setOf(0) to setOf(2) // A (Nhảy) & X (Đánh)
                    DetectedGameGenre.FIGHTING -> setOf(2, 3) to setOf(0, 1) // X+Y & A+B
                    DetectedGameGenre.RACING -> setOf(0) to setOf(2) // A (Nitro/Phanh tay) & X (Về số)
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
                            isRound = false,
                            targetButtons = fifthTargets
                        )
                    )
                }
                positions["custom_1"] = 0.70f to 0.16f
                scales["custom_1"] = 0.94f
                setDims(behaviors, "custom_1", 1.08f, 0.92f)

                if (customButtons.none { it.id == "custom_2" }) {
                    customButtons.add(
                        CustomGamepadButtonDef(
                            id = "custom_2",
                            isRound = false,
                            targetButtons = sixthTargets
                        )
                    )
                }
                positions["custom_2"] = 0.30f to 0.16f
                scales["custom_2"] = 0.94f
                setDims(behaviors, "custom_2", 1.08f, 0.92f)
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
