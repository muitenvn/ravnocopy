package com.example.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

data class XboxLanguage(
    val code: String,
    val displayName: String,
    val nativeName: String,
    val flag: String,
    val displayNameEn: String = nativeName
) {
    fun localizedName(isEn: Boolean): String = if (isEn) displayNameEn else displayName
}

val POPULAR_XBOX_LANGUAGES = listOf(
    XboxLanguage("en-US", "Tiếng Anh (Mỹ)", "English (United States)", "🇺🇸", "English (United States)"),
    XboxLanguage("en-GB", "Tiếng Anh (Anh)", "English (United Kingdom)", "🇬🇧", "English (United Kingdom)"),
    XboxLanguage("es-ES", "Tiếng Tây Ban Nha", "Español (España)", "🇪🇸", "Spanish (Español)"),
    XboxLanguage("es-MX", "Tiếng Tây Ban Nha (Mỹ Latin)", "Español (México)", "🇲🇽", "Spanish (Latinoamérica)"),
    XboxLanguage("pt-BR", "Tiếng Bồ Đào Nha (Brazil)", "Português (Brasil)", "🇧🇷", "Portuguese (Português)"),
    XboxLanguage("fr-FR", "Tiếng Pháp", "Français", "🇫🇷", "French (Français)"),
    XboxLanguage("de-DE", "Tiếng Đức", "Deutsch", "🇩🇪", "German (Deutsch)"),
    XboxLanguage("ja-JP", "Tiếng Nhật", "日本語", "🇯🇵", "Japanese (日本語)"),
    XboxLanguage("ko-KR", "Tiếng Hàn", "한국어", "🇰🇷", "Korean (한국어)"),
    XboxLanguage("zh-TW", "Tiếng Trung (Phồn thể)", "繁體中文", "🇹🇼", "Chinese (繁體中文)"),
    XboxLanguage("it-IT", "Tiếng Ý", "Italiano", "🇮🇹", "Italian (Italiano)"),
    XboxLanguage("pl-PL", "Tiếng Ba Lan", "Polski", "🇵🇱", "Polish (Polski)"),
    XboxLanguage("tr-TR", "Tiếng Thổ Nhĩ Kỳ", "Türkçe", "🇹🇷", "Turkish (Türkçe)")
)

/**
 * Danh sách trắng thị trường Xbox đã xác nhận chơi được ban đầu: chỉ giữ en-US.
 */
val INITIAL_VERIFIED_XBOX_MARKETS: Set<String> = setOf("en-US")

data class TranslateLanguageOption(
    val code: String,
    val titleVi: String,
    val titleEn: String,
    val flag: String
) {
    fun localizedTitle(isEn: Boolean): String = if (isEn) titleEn else titleVi
}

val TRANSLATE_LANGUAGE_OPTIONS = listOf(
    TranslateLanguageOption("OFF", "Tắt dịch giao diện Xbox", "Off (Disable Xbox UI translation)", "✕"),
    TranslateLanguageOption("vi", "Tiếng Việt", "Vietnamese (Tiếng Việt)", "🇻🇳"),
    TranslateLanguageOption("en", "English", "English", "🇺🇸"),
    TranslateLanguageOption("es", "Español", "Spanish (Español)", "🇪🇸"),
    TranslateLanguageOption("pt", "Português", "Portuguese (Português)", "🇧🇷"),
    TranslateLanguageOption("fr", "Français", "French (Français)", "🇫🇷"),
    TranslateLanguageOption("de", "Deutsch", "German (Deutsch)", "🇩🇪"),
    TranslateLanguageOption("ja", "日本語", "Japanese (日本語)", "🇯🇵"),
    TranslateLanguageOption("ko", "한국어", "Korean (한국어)", "🇰🇷"),
    TranslateLanguageOption("zh-CN", "中文", "Chinese (中文)", "🇨🇳"),
    TranslateLanguageOption("id", "Bahasa Indonesia", "Indonesian (Bahasa Indonesia)", "🇮🇩"),
    TranslateLanguageOption("th", "ไทย", "Thai (ไทย)", "🇹🇭"),
    TranslateLanguageOption("ru", "Русский", "Russian (Русский)", "🇷🇺")
)

enum class ClarityPreset(
    val displayName: String,
    val description: String,
    val displayNameEn: String,
    val descriptionEn: String
) {
    OFF("Tắt", "Hình ảnh nguyên bản không can thiệp", "Off", "Original unmodified video stream"),
    BALANCED("Cân Bằng", "Tăng nét nhẹ + 8% tương phản (Khuyên dùng)", "Balanced", "Gentle sharpening + 8% contrast (Recommended)"),
    ULTRA_SHARP("Sắc Nét Cao", "Làm nét cạnh tối đa cho game 3D/FPS", "High Sharpness", "High edge clarity for 3D/FPS games"),
    OLED_PUNCH("OLED Punch", "Màu sắc rực rỡ & độ sâu màu cho màn AMOLED/OLED", "OLED Punch", "Vivid colors & deep contrast for AMOLED/OLED");

    fun localizedName(isEn: Boolean): String = if (isEn) displayNameEn else displayName
    fun localizedDesc(isEn: Boolean): String = if (isEn) descriptionEn else description
}

enum class StreamGraphicsQuality(
    val id: String,
    val title: String,
    val shortLabel: String,
    val subtitle: String,
    val targetBitrateMbps: Int,
    val deviceLoadLabel: String,
    val dataSavingNotice: String,
    val description: String
) {
    AUTO(
        id = "auto",
        title = "Tự Động (Khuyên dùng)",
        shortLabel = "Tự Động",
        subtitle = "Tự chỉnh theo mạng Wi-Fi / 4G",
        targetBitrateMbps = 10,
        deviceLoadLabel = "Tự điều chỉnh theo mạng",
        dataSavingNotice = "Tự đổi giữa 720p và 1080p",
        description = "Tự động hạ độ phân giải khi mạng yếu và tăng lại khi mạng ổn định."
    ),
    DATA_SAVER(
        id = "saver",
        title = "Tiết Kiệm Dung Lượng (Thấp)",
        shortLabel = "Tiết Kiệm (5M)",
        subtitle = "Đỡ tốn data, mát máy, ít hao pin",
        targetBitrateMbps = 5,
        deviceLoadLabel = "Nhẹ máy · Đỡ hao pin",
        dataSavingNotice = "Giới hạn băng thông ~5 Mbps",
        description = "Giảm băng thông truyền tải xuống mức thấp, phù hợp khi dùng dữ liệu di động hoặc máy cấu hình thấp."
    ),
    MEDIUM(
        id = "medium",
        title = "Trung Bình",
        shortLabel = "Trung Bình (9M)",
        subtitle = "Cân bằng độ nét và nhiệt độ máy",
        targetBitrateMbps = 9,
        deviceLoadLabel = "Mức trung bình · ~9 Mbps",
        dataSavingNotice = "Giới hạn băng thông ~9 Mbps",
        description = "Mức cân bằng cho các dòng máy tầm trung, giữ nhiệt độ máy ổn định khi chơi lâu."
    ),
    HIGH(
        id = "high",
        title = "Cao",
        shortLabel = "Cao (14M)",
        subtitle = "Độ phân giải 1080p • 14 Mbps",
        targetBitrateMbps = 14,
        deviceLoadLabel = "Độ phân giải 1080p",
        dataSavingNotice = "Băng thông ~14 Mbps (~4.5GB/giờ)",
        description = "Độ phân giải 1080p cho mạng Wi-Fi ổn định và thiết bị tầm trung trở lên."
    ),
    ULTRA(
        id = "ultra",
        title = "Rất Cao (Tối Đa)",
        shortLabel = "Rất Cao (20M)",
        subtitle = "Mức băng thông cao nhất • 20 Mbps",
        targetBitrateMbps = 20,
        deviceLoadLabel = "Băng thông 20 Mbps",
        dataSavingNotice = "Băng thông ~20 Mbps (~7GB/giờ)",
        description = "Mức bitrate cao nhất của Xbox Cloud Gaming, phù hợp khi dùng mạng Wi-Fi 5GHz ổn định."
    )
}

enum class CellularOptimizationMode(
    val id: String,
    val title: String,
    val shortLabel: String,
    val subtitle: String,
    val resolutionBadge: String,
    val bitrateMbps: Int,
    val deviceLoadBadge: String,
    val description: String,
    val titleEn: String,
    val shortLabelEn: String,
    val subtitleEn: String,
    val resolutionBadgeEn: String,
    val deviceLoadBadgeEn: String,
    val descriptionEn: String,
    val request1080p: Boolean
) {
    AUTO(
        id = "auto",
        title = "Tự động (720p ⇄ 1080p)",
        shortLabel = "Tự động (720p⇄1080p)",
        subtitle = "Tự chỉnh độ nét theo sóng 4G/5G & Wi-Fi",
        resolutionBadge = "Auto 720p⇄1080p",
        bitrateMbps = 12,
        deviceLoadBadge = "Tự động theo mạng",
        description = "Tự động hạ độ nét khi mạng yếu để giữ game mượt, và nâng lại khi mạng ổn định.",
        titleEn = "Auto (720p ⇄ 1080p)",
        shortLabelEn = "Auto (720p⇄1080p)",
        subtitleEn = "Auto-adjusts clarity for 4G/5G & Wi-Fi",
        resolutionBadgeEn = "Auto 720p⇄1080p",
        deviceLoadBadgeEn = "Auto Network Fit",
        descriptionEn = "Automatically lowers resolution when signal is weak to keep gameplay smooth, and restores clarity when stable.",
        request1080p = true
    ),
    DATA_SAVER_HIGH_SPEED(
        id = "saver",
        title = "720p • Thấp",
        shortLabel = "720p • Thấp (5M)",
        subtitle = "Nhẹ mạng, tiết kiệm 4G/5G & mát máy • 5 Mbps",
        resolutionBadge = "720p • Thấp",
        bitrateMbps = 5,
        deviceLoadBadge = "720p Nhẹ & Mát Máy",
        description = "Phù hợp khi sóng 4G yếu hoặc muốn tiết kiệm dữ liệu di động và giữ máy mát.",
        titleEn = "720p • Low",
        shortLabelEn = "720p • Low (5M)",
        subtitleEn = "Saves mobile data & keeps phone cool • 5 Mbps",
        resolutionBadgeEn = "720p • Low",
        deviceLoadBadgeEn = "720p Cool & Light",
        descriptionEn = "Best for weak 4G signal, saving mobile data, and keeping your phone cool.",
        request1080p = false
    ),
    MEDIUM(
        id = "medium",
        title = "900p • Vừa",
        shortLabel = "900p • Vừa (9M)",
        subtitle = "Cân bằng độ nét và độ mượt • 9 Mbps",
        resolutionBadge = "900p • Vừa",
        bitrateMbps = 9,
        deviceLoadBadge = "900p Cân Bằng",
        description = "Hình ảnh rõ vừa phải, chơi ổn định trên cả 4G/5G và Wi-Fi.",
        titleEn = "900p • Med",
        shortLabelEn = "900p • Med (9M)",
        subtitleEn = "Balanced clarity and smoothness • 9 Mbps",
        resolutionBadgeEn = "900p • Med",
        deviceLoadBadgeEn = "900p Balanced",
        descriptionEn = "Balanced clarity and smooth response on 4G/5G and Wi-Fi.",
        request1080p = true
    ),
    HIGH(
        id = "high",
        title = "1080p • Cao",
        shortLabel = "1080p • Cao (14M)",
        subtitle = "Hình ảnh Full HD sắc nét • 14 Mbps",
        resolutionBadge = "1080p • Cao",
        bitrateMbps = 14,
        deviceLoadBadge = "1080p Full HD",
        description = "Hình ảnh Full HD sắc nét cho mạng Wi-Fi ổn định hoặc 5G mạnh.",
        titleEn = "1080p • High",
        shortLabelEn = "1080p • High (14M)",
        subtitleEn = "Crisp Full HD image • 14 Mbps",
        resolutionBadgeEn = "1080p • High",
        deviceLoadBadgeEn = "1080p Full HD",
        descriptionEn = "Sharp Full HD visuals for stable Wi-Fi or strong 5G.",
        request1080p = true
    ),
    MAX_SPEED_UNCAPPED(
        id = "max",
        title = "1080p+ • Rất cao",
        shortLabel = "1080p+ • Rất cao (20M)",
        subtitle = "Độ nét tối đa cho Wi-Fi mạnh • 20 Mbps",
        resolutionBadge = "1080p+ • Rất cao",
        bitrateMbps = 20,
        deviceLoadBadge = "1080p+ Tối Đa",
        description = "Độ nét cao nhất dành cho mạng Wi-Fi 5GHz hoặc 5G tốc độ cao.",
        titleEn = "1080p+ • Very High",
        shortLabelEn = "1080p+ • Very High (20M)",
        subtitleEn = "Maximum clarity for fast Wi-Fi • 20 Mbps",
        resolutionBadgeEn = "1080p+ • Very High",
        deviceLoadBadgeEn = "1080p+ Max",
        descriptionEn = "Highest visual clarity for fast 5GHz Wi-Fi or strong 5G.",
        request1080p = true
    );

    val autoRenderScale: StreamRenderScale
        get() = when (this) {
            AUTO -> StreamRenderScale.NATIVE_100
            DATA_SAVER_HIGH_SPEED -> StreamRenderScale.PERFORMANCE_75
            MEDIUM -> StreamRenderScale.BALANCED_85
            HIGH -> StreamRenderScale.NATIVE_100
            MAX_SPEED_UNCAPPED -> StreamRenderScale.NATIVE_100
        }

    fun localizedTitle(isEn: Boolean): String = if (isEn) titleEn else title
    fun localizedShortLabel(isEn: Boolean): String = if (isEn) shortLabelEn else shortLabel
    fun localizedSubtitle(isEn: Boolean): String = if (isEn) subtitleEn else subtitle
    fun localizedResolutionBadge(isEn: Boolean): String = if (isEn) resolutionBadgeEn else resolutionBadge
    fun localizedBadge(isEn: Boolean): String = if (isEn) deviceLoadBadgeEn else deviceLoadBadge
    fun localizedDesc(isEn: Boolean): String = if (isEn) descriptionEn else description
    fun unifiedChipLabel(isEn: Boolean): String = when (this) {
        AUTO -> if (isEn) "Auto (720p⇄1080p)" else "Tự động (720p⇄1080p)"
        DATA_SAVER_HIGH_SPEED -> if (isEn) "720p • Low" else "720p • Thấp"
        MEDIUM -> if (isEn) "900p • Med" else "900p • Vừa"
        HIGH -> if (isEn) "1080p • High" else "1080p • Cao"
        MAX_SPEED_UNCAPPED -> if (isEn) "1080p+ • Very High" else "1080p+ • Rất cao"
    }
}

enum class NetworkTuningMode(
    val id: String,
    val title: String,
    val subtitle: String,
    val titleEn: String,
    val subtitleEn: String
) {
    AUTO(
        id = "auto",
        title = "Tự Động Theo Điều Kiện Mạng (Khuyên dùng)",
        subtitle = "Tự động điều chỉnh đồ họa & hiệu năng theo Wi-Fi / 4G",
        titleEn = "Auto Network Adaptation (Recommended)",
        subtitleEn = "Automatically tunes graphics & latency for Wi-Fi / 4G"
    ),
    WIFI_SPEED_FIRST(
        id = "wifi_speed",
        title = "Ưu Tiên Độ Trễ Thấp & Mượt 60 FPS",
        subtitle = "Giảm trễ đệm khi mạng yếu và giảm tải GPU",
        titleEn = "Prioritize Low Latency & Smooth 60 FPS",
        subtitleEn = "Reduces buffer bloat on weak links and lowers GPU load"
    ),
    CELLULAR_DATA_SAVER(
        id = "cell_saver",
        title = "Thấp (Tiết Kiệm Dung Lượng)",
        subtitle = "Giới hạn ~5 Mbps để đỡ tốn dữ liệu và mát máy",
        titleEn = "Low (Mobile Data Saver)",
        subtitleEn = "Limits bitrate to ~5 Mbps to save data and keep phone cool"
    ),
    CELLULAR_MAX_SPEED(
        id = "cell_max",
        title = "Rất Cao (20 Mbps)",
        subtitle = "Cho phép mức băng thông tối đa 20 Mbps khi mạng mạnh",
        titleEn = "Very High (20 Mbps)",
        subtitleEn = "Allows up to 20 Mbps bitrate on fast connections"
    );

    fun localizedTitle(isEn: Boolean): String = if (isEn) titleEn else title
    fun localizedSubtitle(isEn: Boolean): String = if (isEn) subtitleEn else subtitle
}

enum class AppLanguage(
    val code: String,
    val title: String,
    val titleEn: String,
    val flag: String,
    val shortBadge: String,
    val translateTargetCode: String,
    val visibleInPicker: Boolean = false
) {
    SYSTEM("system", "Theo hệ thống (Tự động)", "System Default (Auto)", "◈", "AUTO", "", visibleInPicker = true),
    ENGLISH("en", "English", "English", "🇺🇸", "EN", "en", visibleInPicker = true),
    VIETNAMESE("vi", "Tiếng Việt", "Tiếng Việt (Vietnamese)", "🇻🇳", "VI", "vi", visibleInPicker = true),
    SPANISH("es", "Español", "Español (Spanish)", "🇪🇸", "ES", "es", visibleInPicker = false),
    PORTUGUESE("pt", "Português", "Português (Portuguese)", "🇧🇷", "PT", "pt", visibleInPicker = false),
    FRENCH("fr", "Français", "Français (French)", "🇫🇷", "FR", "fr", visibleInPicker = false),
    GERMAN("de", "Deutsch", "Deutsch (German)", "🇩🇪", "DE", "de", visibleInPicker = false),
    JAPANESE("ja", "日本語", "日本語 (Japanese)", "🇯🇵", "JA", "ja", visibleInPicker = false),
    KOREAN("ko", "한국어", "한국어 (Korean)", "🇰🇷", "KO", "ko", visibleInPicker = false),
    CHINESE("zh", "中文", "中文 (Chinese)", "🇨🇳", "ZH", "zh-CN", visibleInPicker = false),
    INDONESIAN("id", "Bahasa Indonesia", "Bahasa Indonesia", "🇮🇩", "ID", "id", visibleInPicker = false),
    THAI("th", "ไทย", "ไทย (Thai)", "🇹🇭", "TH", "th", visibleInPicker = false),
    RUSSIAN("ru", "Русский", "Русский (Russian)", "🇷🇺", "RU", "ru", visibleInPicker = false);

    fun localizedTitle(isEn: Boolean): String = if (isEn) titleEn else title

    fun effectiveLanguageCode(): String {
        if (this != SYSTEM) {
            return if (visibleInPicker) code else ENGLISH.code
        }
        val rawSys = resolveOsSystemLanguage()
        val normalized = if (rawSys == "in") "id" else rawSys
        return entries.firstOrNull {
            it != SYSTEM && it.visibleInPicker && normalized.startsWith(it.code)
        }?.code ?: ENGLISH.code
    }

    companion object {
        val visibleEntries: List<AppLanguage>
            get() = entries.filter { it.visibleInPicker }

        fun resolveOsSystemLanguage(): String {
            return try {
                val sysConf = android.content.res.Resources.getSystem().configuration
                val sysLoc = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N && !sysConf.locales.isEmpty) {
                    sysConf.locales[0]
                } else {
                    @Suppress("DEPRECATION")
                    sysConf.locale
                }
                val lang = sysLoc?.language?.lowercase(Locale.ROOT).orEmpty()
                if (lang.isNotBlank()) lang else Locale.getDefault().language.lowercase(Locale.ROOT)
            } catch (_: Exception) {
                Locale.getDefault().language.lowercase(Locale.ROOT)
            }
        }
    }

    fun effectiveShortBadge(): String {
        if (this != SYSTEM && visibleInPicker) return shortBadge
        val code = effectiveLanguageCode()
        return entries.firstOrNull { it.code == code }?.shortBadge ?: "EN"
    }

    fun effectiveFlag(): String {
        if (this != SYSTEM && visibleInPicker) return flag
        val code = effectiveLanguageCode()
        return entries.firstOrNull { it.code == code }?.flag ?: "🇺🇸"
    }

    fun resolveTranslateTargetCode(): String {
        val eff = effectiveLanguageCode()
        return entries.firstOrNull { it.code == eff }?.translateTargetCode?.ifBlank { "en" } ?: "en"
    }
}

enum class GamepadLayoutMode {
    GLOBAL,
    AUTO_BY_GAME,
    PER_GAME
}

enum class GamepadFingerCount(val fingers: Int) {
    TWO(2),
    THREE(3),
    FOUR(4);

    companion object {
        fun fromFingers(count: Int): GamepadFingerCount = when (count) {
            2 -> TWO
            3 -> THREE
            4, 5 -> FOUR
            else -> TWO
        }
    }
}

enum class GamepadGenreSizeTier(val scaleMultiplier: Float) {
    // 3 mức cỡ nút rõ rệt cho chế độ Theo thể loại (kết hợp bộ tách va chạm thực tế):
    // SMALL (86%) ~40dp gọn màn hình, MEDIUM (108%) ~50dp chuẩn dễ bấm, LARGE (130%) ~60dp to rõ dễ thao tác.
    SMALL(0.86f),
    MEDIUM(1.08f),
    LARGE(1.30f);

    companion object {
        fun fromNameOrDefault(raw: String?): GamepadGenreSizeTier =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MEDIUM
    }
}

enum class GamepadLayoutPreset(
    val titleVi: String,
    val titleEn: String,
    val descVi: String,
    val descEn: String
) {
    STANDARD(
        "Chuẩn Xbox (Standard)",
        "Xbox Standard",
        "Bố cục tay cầm tiêu chuẩn mặc định cho mọi game",
        "Default standard controller layout for general games"
    ),
    FPS_PRO(
        "Bắn Súng (FPS)",
        "FPS / Shooter",
        "Tách A/B/X/Y vòng cung, đưa cò Bắn/Ngắm lên góc trên, mở thoáng vùng xoay tâm",
        "Split ABXY arc, claw-ready Fire/Aim triggers, wide aiming zone"
    ),
    RACING(
        "Đua Xe (Racing)",
        "Racing / Driving",
        "Bàn đạp Ga góc dưới-phải, Phanh góc trái, tách A/B/X/Y hình quạt, thu gọn Cần phải & ẩn L3/R3",
        "Bottom-right Gas pedal, left Brake, fan-split ABXY, tucked Right Stick & hidden L3/R3"
    ),
    FIGHTING(
        "Đối Kháng (Fighting)",
        "Fighting / Combo",
        "D-Pad to góc trái, lưới 6 nút máy thùng Arcade (X-Y-RB / A-B-RT) & ẩn Cần phải",
        "Large left D-Pad, 6-button Arcade grid (X-Y-RB / A-B-RT) & hidden Right Stick"
    ),
    SPORTS(
        "Thể Thao (Sports)",
        "Sports",
        "Cần rê bóng lớn, tách cụm chuyền/sút hình quạt, cò chạy nhanh RT góc dưới-phải & ẩn L3/R3",
        "Large dribble stick, fan-split pass/shoot buttons, bottom-right RT sprint & hidden L3/R3"
    ),
    COMPACT(
        "Gọn Nhẹ (Compact)",
        "Compact / RPG",
        "Kéo gọn sát 2 mép dưới và ẩn L3/R3 để mở rộng tối đa tầm nhìn",
        "Compact edge layout with hidden L3/R3 for maximum screen visibility"
    );

    fun localizedTitle(isEn: Boolean): String = if (isEn) titleEn else titleVi
    fun localizedDesc(isEn: Boolean): String = if (isEn) descEn else descVi
}

enum class GamepadHapticLevel(
    val titleVi: String,
    val titleEn: String,
    val durationMs: Long,
    val amplitude: Int
) {
    OFF("Tắt", "Off", 0L, 0),
    LIGHT("Nhẹ", "Light", 10L, 65),
    MEDIUM("Vừa", "Medium", 18L, 140),
    STRONG("Mạnh", "Strong", 28L, 255);

    fun localizedTitle(isEn: Boolean): String = if (isEn) titleEn else titleVi
}

enum class GamepadButtonPressMode(
    val titleVi: String,
    val titleEn: String
) {
    NORMAL("Bấm thả", "Hold"),
    TOGGLE_HOLD("Chạm khóa", "Toggle"),
    TURBO("Nhấp nhanh", "Turbo");

    fun localizedTitle(isEn: Boolean): String = if (isEn) titleEn else titleVi
}

enum class GamepadStickCurve(
    val titleVi: String,
    val titleEn: String
) {
    STANDARD("Chuẩn", "Standard"),
    PRECISION("Ngắm kỹ", "Precision"),
    LINEAR("Nhạy tức thì", "Linear");

    fun localizedTitle(isEn: Boolean): String = if (isEn) titleEn else titleVi
}

enum class StreamRenderScale(
    val id: String,
    val scaleFactor: Float,
    val targetHeightPx: Int,
    val titleVi: String,
    val titleEn: String,
    val shortVi: String,
    val shortEn: String,
    val descVi: String,
    val descEn: String
) {
    NATIVE_100(
        id = "100",
        scaleFactor = 1.0f,
        targetHeightPx = 1080,
        titleVi = "100% (1080p Chuẩn)",
        titleEn = "100% (1080p Native)",
        shortVi = "100%",
        shortEn = "100%",
        descVi = "Sắc nét tối đa",
        descEn = "Maximum sharpness"
    ),
    BALANCED_85(
        id = "85",
        scaleFactor = 0.85f,
        targetHeightPx = 900,
        titleVi = "85% (900p Cân bằng)",
        titleEn = "85% (900p Balanced)",
        shortVi = "85%",
        shortEn = "85%",
        descVi = "Giảm 25% tải GPU, vẫn rõ nét",
        descEn = "-25% GPU load, stays sharp"
    ),
    PERFORMANCE_75(
        id = "75",
        scaleFactor = 0.75f,
        targetHeightPx = 720,
        titleVi = "75% (720p Mượt)",
        titleEn = "75% (720p Smooth)",
        shortVi = "75%",
        shortEn = "75%",
        descVi = "Giảm 45% tải GPU, chống tụt FPS",
        descEn = "-45% GPU load, prevents frame drops"
    ),
    ULTRA_LIGHT_60(
        id = "60",
        scaleFactor = 0.60f,
        targetHeightPx = 540,
        titleVi = "60% (540p Nhẹ)",
        titleEn = "60% (540p Light)",
        shortVi = "60%",
        shortEn = "60%",
        descVi = "Dành cho máy yếu, mát máy",
        descEn = "For low-end devices, runs cool"
    );

    fun localizedTitle(isEn: Boolean): String = if (isEn) titleEn else titleVi
    fun localizedShort(isEn: Boolean): String = if (isEn) shortEn else shortVi
    fun localizedDesc(isEn: Boolean): String = if (isEn) descEn else descVi
}

enum class StreamFpsCap(
    val fps: Int,
    val titleVi: String,
    val titleEn: String,
    val shortVi: String,
    val shortEn: String,
    val descVi: String,
    val descEn: String
) {
    FPS_30(
        fps = 30,
        titleVi = "30 FPS",
        titleEn = "30 FPS",
        shortVi = "30 FPS",
        shortEn = "30 FPS",
        descVi = "Mát máy, tiết kiệm pin",
        descEn = "Cool & battery saving"
    ),
    FPS_60(
        fps = 60,
        titleVi = "60 FPS",
        titleEn = "60 FPS",
        shortVi = "60 FPS",
        shortEn = "60 FPS",
        descVi = "Mượt tiêu chuẩn",
        descEn = "Standard smooth"
    ),
    FPS_120(
        fps = 120,
        titleVi = "120 FPS",
        titleEn = "120 FPS",
        shortVi = "120 FPS",
        shortEn = "120 FPS",
        descVi = "Màn hình 90Hz/120Hz",
        descEn = "90Hz/120Hz displays"
    );

    fun localizedTitle(isEn: Boolean): String = if (isEn) titleEn else titleVi
    fun localizedShort(isEn: Boolean): String = if (isEn) shortEn else shortVi
    fun localizedDesc(isEn: Boolean): String = if (isEn) descEn else descVi
}

enum class ScreenRecordQuality(
    val id: String,
    val widthPx: Int,
    val heightPx: Int,
    val fps: Int,
    val bitrateBps: Int,
    val titleVi: String,
    val titleEn: String,
    val shortVi: String,
    val shortEn: String,
    val descVi: String,
    val descEn: String
) {
    LIGHT_540P_30(
        id = "540p30",
        widthPx = 960,
        heightPx = 540,
        fps = 30,
        bitrateBps = 2_800_000,
        titleVi = "540p · 30 FPS",
        titleEn = "540p · 30 FPS",
        shortVi = "540p · 30 FPS",
        shortEn = "540p · 30 FPS",
        descVi = "Nhẹ máy, tốn ít bộ nhớ",
        descEn = "Light & compact"
    ),
    BALANCED_720P_30(
        id = "720p30",
        widthPx = 1280,
        heightPx = 720,
        fps = 30,
        bitrateBps = 3_800_000,
        titleVi = "720p · 30 FPS",
        titleEn = "720p · 30 FPS",
        shortVi = "720p · 30 FPS",
        shortEn = "720p · 30 FPS",
        descVi = "Mượt, mát máy & nhẹ dung lượng",
        descEn = "Smooth, cool & compact"
    ),
    SMOOTH_720P_60(
        id = "720p60",
        widthPx = 1280,
        heightPx = 720,
        fps = 60,
        bitrateBps = 7_000_000,
        titleVi = "720p · 60 FPS",
        titleEn = "720p · 60 FPS",
        shortVi = "720p · 60 FPS",
        shortEn = "720p · 60 FPS",
        descVi = "60 FPS cho máy cấu hình khá",
        descEn = "60 FPS for fast devices"
    );

    fun localizedTitle(isEn: Boolean): String = if (isEn) titleEn else titleVi
    fun localizedShort(isEn: Boolean): String = if (isEn) shortEn else shortVi
    fun localizedDesc(isEn: Boolean): String = if (isEn) descEn else descVi
}

enum class RecordingCaptureEngine(
    val id: String,
    val titleVi: String,
    val titleEn: String,
    val shortVi: String,
    val shortEn: String,
    val descVi: String,
    val descEn: String
) {
    HARDWARE_SCREEN(
        id = "HARDWARE_SCREEN",
        titleVi = "Kèm tay cầm ảo",
        titleEn = "With virtual pad",
        shortVi = "Kèm tay cầm",
        shortEn = "With pad",
        descVi = "Ghi cả màn hình và thao tác bấm nút",
        descEn = "Captures screen and button inputs"
    ),
    DIRECT_STREAM(
        id = "DIRECT_STREAM",
        titleVi = "Chỉ hình game Xbox",
        titleEn = "Xbox stream only",
        shortVi = "Ẩn tay cầm",
        shortEn = "Clean Xbox",
        descVi = "Lấy thẳng từ Xbox, ẩn tay cầm ảo và nhẹ máy hơn",
        descEn = "Direct from Xbox, hides virtual pad & lighter"
    );

    fun localizedTitle(isEn: Boolean): String = if (isEn) titleEn else titleVi
    fun localizedShort(isEn: Boolean): String = if (isEn) shortEn else shortVi
    fun localizedDesc(isEn: Boolean): String = if (isEn) descEn else descVi
}

enum class RecordingStreamAspect(
    val id: String
) {
    ORIGINAL_16_9(id = "ORIGINAL_16_9"),
    FULL_SCREEN_CROP(id = "FULL_SCREEN_CROP"),
    FULL_SCREEN_STRETCH(id = "FULL_SCREEN_STRETCH")
}

enum class XboxWebUiMode(
    val id: String,
    val titleVi: String,
    val titleEn: String,
    val shortVi: String,
    val shortEn: String,
    val descVi: String,
    val descEn: String
) {
    CLASSIC(
        id = "CLASSIC",
        titleVi = "Giao diện cũ (Ổn định • Khuyên dùng ở VN)",
        titleEn = "Classic UI (Stable • Best for Region Unlock)",
        shortVi = "Giao diện cũ",
        shortEn = "Classic UI",
        descVi = "Dùng trang xbox.com/play cổ điển, bấm nút nhạy và tương thích tốt nhất khi mở khóa vùng ở Việt Nam",
        descEn = "Uses classic xbox.com/play layout, responsive touch & best compatibility with Smart Region Unlock"
    ),
    NEW_UI(
        id = "NEW_UI",
        titleVi = "Giao diện mới (Dành cho Mỹ/Nhật hoặc VPN ngoài)",
        titleEn = "New UI (For US/JP or External VPN)",
        shortVi = "Giao diện mới",
        shortEn = "New UI",
        descVi = "Dùng trang play.xbox.com mới khi bạn đang ở nước được hỗ trợ (Mỹ, Nhật...) hoặc đã bật VPN ngoài sang đó",
        descEn = "Uses new play.xbox.com dashboard when you are in a supported country or using a full external VPN"
    );

    fun localizedTitle(isEn: Boolean): String = if (isEn) titleEn else titleVi
    fun localizedShort(isEn: Boolean): String = if (isEn) shortEn else shortVi
    fun localizedDesc(isEn: Boolean): String = if (isEn) descEn else descVi
}

enum class AppUiMode(
    val id: String,
    val titleVi: String,
    val titleEn: String
) {
    AUTO("AUTO", "Tự động", "Auto"),
    PHONE("PHONE", "Điện thoại", "Phone"),
    TV("TV", "TV", "TV");

    fun localizedTitle(isEn: Boolean): String = if (isEn) titleEn else titleVi
}

enum class GyroControlMode(
    val id: String,
    val titleVi: String,
    val titleEn: String,
    val shortVi: String,
    val shortEn: String,
    val descVi: String,
    val descEn: String,
    val targetStickIndexPair: Pair<Int, Int>,
    val horizontalOnly: Boolean
) {
    AIM_RIGHT_STICK(
        id = "AIM_RIGHT_STICK",
        titleVi = "Ngắm bắn — Cần Phải (R)",
        titleEn = "Aiming — Right Stick (R)",
        shortVi = "Ngắm (R)",
        shortEn = "Aim (R)",
        descVi = "Xoay máy điều khiển Cần Phải (R) theo tốc độ cổ tay, phản hồi nhanh và dừng tâm gọn.",
        descEn = "Wrist-velocity Right Stick (R) aiming with instant stop and anti-deadzone response.",
        targetStickIndexPair = 2 to 3,
        horizontalOnly = false
    ),
    RACING_STEER(
        id = "RACING_STEER",
        titleVi = "Đua xe — Nghiêng trái/phải (L)",
        titleEn = "Racing — Left/Right Tilt (L)",
        shortVi = "Đua xe (L)",
        shortEn = "Race (L)",
        descVi = "Nghiêng trái/phải như vô-lăng điều khiển Cần Trái (L), khóa trục dọc.",
        descEn = "Tilt left/right like a steering wheel on Left Stick (L), vertical axis locked.",
        targetStickIndexPair = 0 to 1,
        horizontalOnly = true
    ),
    GAME_NATIVE(
        id = "GAME_NATIVE",
        titleVi = "Theo game hỗ trợ gốc",
        titleEn = "Game Native Support",
        shortVi = "Game gốc",
        shortEn = "Native",
        descVi = "Chỉ dùng cảm biến gốc nếu tựa game hỗ trợ; không giả lập cần tay cầm.",
        descEn = "Only uses native sensors when the game supports it; no stick emulation.",
        targetStickIndexPair = -1 to -1,
        horizontalOnly = false
    );

    fun localizedTitle(isEn: Boolean): String = if (isEn) titleEn else titleVi
    fun localizedShort(isEn: Boolean): String = if (isEn) shortEn else shortVi
    fun localizedDesc(isEn: Boolean): String = if (isEn) descEn else descVi
}

fun isSystemTvDevice(context: Context): Boolean {
    return try {
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? android.app.UiModeManager
        val isUiModeTv = uiModeManager?.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
            (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) ==
            android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
        val pm = context.packageManager
        val isLeanback = pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK) ||
            pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEVISION)
        val hasTouchscreen = pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN)
        isUiModeTv || isLeanback || !hasTouchscreen
    } catch (_: Exception) {
        false
    }
}

@androidx.compose.runtime.Immutable
data class PerGameGamepadLayout(
    val offsets: String = "",
    val scales: String = "",
    val opacities: String = "",
    val haptics: String = "",
    val behaviors: String = "",
    val customButtons: String = "",
    val hiddenButtons: String = "",
    val abxySplit: Boolean = true,
    val dpadSplit: Boolean = false,
    val userEdited: Boolean = true
)

@androidx.compose.runtime.Immutable
data class AppConfig(
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val smartVpnEnabled: Boolean = true,
    val autoBypassEnabled: Boolean = true,
    val autoBypassDelaySeconds: Int = 2,
    val autoReconnectOnMenu: Boolean = true,
    val forceDesktopUserAgent: Boolean = true,
    val clarityBoostEnabled: Boolean = false,
    val clarityPreset: ClarityPreset = ClarityPreset.BALANCED,
    val maxBitrateMbps: Int = 15,
    val hudIdleOpacity: Float = 0.35f, // 0.15f .. 0.90f
    val showVirtualController: Boolean = false,
    val autoHideVirtualOnPhysicalController: Boolean = true,
    val gamepadScale: Float = 1.0f, // 0.75f .. 1.35f
    val gamepadGenreSizeTier: GamepadGenreSizeTier = GamepadGenreSizeTier.MEDIUM,
    val gamepadOpacity: Float = 0.70f, // 0.25f .. 0.95f
    val leftStickInnerDeadzone: Float = 0.08f, // 0.00f .. 0.30f
    val leftStickOuterDeadzone: Float = 0.95f, // 0.70f .. 1.00f
    val rightStickInnerDeadzone: Float = 0.08f, // 0.00f .. 0.30f
    val rightStickOuterDeadzone: Float = 0.95f, // 0.70f .. 1.00f
    val physLeftStickInnerDeadzone: Float = 0.0f, // 0.00f .. 0.30f (default 0.0 = untouched)
    val physLeftStickOuterDeadzone: Float = 1.0f, // 0.70f .. 1.00f (default 1.0 = untouched)
    val physRightStickInnerDeadzone: Float = 0.0f, // 0.00f .. 0.30f (default 0.0 = untouched)
    val physRightStickOuterDeadzone: Float = 1.0f, // 0.70f .. 1.00f (default 1.0 = untouched)
    val gamepadSensitivity: Float = 1.0f, // 0.60f .. 1.60f
    val leftStickSensitivity: Float = 1.0f, // 0.60f .. 1.60f
    val rightStickSensitivity: Float = 1.0f, // 0.60f .. 1.60f
    val leftStickCurve: GamepadStickCurve = GamepadStickCurve.STANDARD,
    val rightStickCurve: GamepadStickCurve = GamepadStickCurve.STANDARD,
    val gamepadLayoutPreset: GamepadLayoutPreset = GamepadLayoutPreset.STANDARD,
    val gamepadHapticLevel: GamepadHapticLevel = GamepadHapticLevel.MEDIUM,
    val gameRumbleLevel: GamepadHapticLevel = GamepadHapticLevel.MEDIUM,
    val gamepadSprintLockEnabled: Boolean = true,
    val gamepadCustomOffsets: String = "",
    val gamepadButtonScales: String = "",
    val gamepadButtonOpacities: String = "",
    val gamepadButtonHaptics: String = "",
    val gamepadButtonBehaviors: String = "",
    val gamepadCustomButtons: String = "",
    val gamepadHiddenButtons: String = "",
    val gamepadAbxySplitMode: Boolean = true,
    val gamepadDpadSplitMode: Boolean = false,
    val gamepadLayoutMode: GamepadLayoutMode = GamepadLayoutMode.PER_GAME,
    val usePerGameGamepadLayout: Boolean = true,
    val perGameLayoutsJson: String = "{}",
    val gamepadGenreFingerCountsJson: String = "{}",
    val gamepadPerGameFingerCountsJson: String = "{}",
    val gamepadPerGameGenresJson: String = "{}",
    val gamepadPerGameLayoutModesJson: String = "{}",
    val gamepadPerGameSizeTiersJson: String = "{}",
    val physicalGamepadButtonMap: String = "",
    val physicalCustomKeyMap: String = "",
    val controllerShortcutsEnabled: Boolean = true,
    val shortcutToggleStatsButton: Int = 3, // Y
    val shortcutToggleVirtualPadButton: Int = 1, // B
    val shortcutToggleRecordingButton: Int = 5, // RB
    val gyroEnabled: Boolean = false, // Mặc định TẮT hoàn toàn
    val gyroMode: GyroControlMode = GyroControlMode.AIM_RIGHT_STICK,
    val gyroSensitivityX: Float = 1.0f, // 0.10f .. 3.00f
    val gyroSensitivityY: Float = 1.0f, // 0.10f .. 3.00f
    val gyroDeadzone: Float = 0.03f, // 0.00f .. 0.20f
    val gyroInvertX: Boolean = false,
    val gyroInvertY: Boolean = false,
    val gyroHoldLtOnly: Boolean = false,
    val useSystemLanguage: Boolean = true,
    val customLocale: String = "en-US",
    val xcloudTranslateEnabled: Boolean = true,
    val translateLanguage: String = "vi",
    val preserveGameTitles: Boolean = true,
    val bilingualMode: Boolean = false,
    val hideStreamStatsOverlay: Boolean = true,
    val cellularMode: CellularOptimizationMode = CellularOptimizationMode.AUTO,
    val networkTuningMode: NetworkTuningMode = NetworkTuningMode.AUTO,
    val wifiSpeedFirstPriority: Boolean = true,
    val lowEndDeviceMode: Boolean = false,
    val streamRenderScale: StreamRenderScale = StreamRenderScale.NATIVE_100,
    val streamFpsCap: StreamFpsCap = StreamFpsCap.FPS_60,
    val gpuLoadReductionEnabled: Boolean = true,
    val screenRecordQuality: ScreenRecordQuality = ScreenRecordQuality.BALANCED_720P_30,
    val recordingCaptureEngine: RecordingCaptureEngine = RecordingCaptureEngine.HARDWARE_SCREEN,
    val recordingStreamAspect: RecordingStreamAspect = RecordingStreamAspect.ORIGINAL_16_9,
    val videoContrast: Int = 100, // 80 .. 140 (%)
    val videoSaturation: Int = 100, // 80 .. 150 (%)
    val videoBrightness: Int = 100, // 80 .. 130 (%)
    val customApkDownloadUrl: String = "https://github.com/muitenvn/Ravno-App/releases/latest",
    val publicWebPortalUrl: String = "https://muitenvn.github.io/Ravno-App/",
    val githubRepoSlug: String = "muitenvn/Ravno-App",
    val userAcceptedTerms: Boolean = false,
    val autoCheckUpdatesOnLaunch: Boolean = true,
    val enableGlobalpingProbe: Boolean = false, // A4: Mặc định TẮT đo qua trạm Globalping bên thứ ba
    val hideUnreachableDynamicServers: Boolean = false, // A8: Tùy chọn ẩn máy chủ động không đo được
    val enableGeoIpHttpsFallback: Boolean = true,
    val allowDbIpCellularDownload: Boolean = false,
    val allowCellularLiveProxySync: Boolean = false,
    val xboxWebUiMode: XboxWebUiMode = XboxWebUiMode.CLASSIC,
    val autoExitPreviewHandlerEnabled: Boolean = true,
    val appUiMode: AppUiMode = AppUiMode.AUTO,
    val detailedLoggingEnabled: Boolean = true,
    val transitionSoundEnabled: Boolean = true
) {
    fun isEffectiveTvMode(context: Context): Boolean {
        return when (appUiMode) {
            AppUiMode.TV -> true
            AppUiMode.PHONE -> false
            AppUiMode.AUTO -> isSystemTvDevice(context)
        }
    }

    val targetRegionUrl: String
        get() = if (xboxWebUiMode == XboxWebUiMode.NEW_UI) {
            "https://play.xbox.com/"
        } else {
            "https://www.xbox.com/${getEffectiveLocale()}/play"
        }

    fun getEffectiveLocale(): String {
        return if (useSystemLanguage) {
            SettingsRepository.resolveSystemXboxLocale()
        } else {
            customLocale.ifBlank { "en-US" }
        }
    }

    fun isEnglishUI(): Boolean {
        return appLanguage.effectiveLanguageCode() != "vi"
    }

    /**
     * Dùng cho màn hình Cài đặt (`SettingsScreen`):
     * Trả về `true` cho mọi ngôn ngữ khác Tiếng Việt (`en`, `de`, `ko`, `ja`, `zh`, `es`, `pt`, `fr`, `id`, `th`, `ru`)
     * để kết hợp cùng `AppUiTranslator` dịch sang ngôn ngữ đã chọn và không bao giờ bị rơi về Tiếng Việt.
     */
    fun isSettingsEnglishUI(): Boolean {
        return appLanguage.effectiveLanguageCode() != "vi"
    }

    /**
     * Dịch nhanh chuỗi giao diện ứng dụng (ngoài màn hình Cài đặt) sang bất kỳ ngôn ngữ nào trong 12 ngôn ngữ.
     */
    fun tr(vi: String, en: String): String {
        val code = appLanguage.effectiveLanguageCode()
        if (code == "vi") return vi
        if (code == "en") return en
        return AppUiTranslator.translateUi(vi = vi, en = en, rawLangCode = code)
    }

    fun isVietnameseUI(): Boolean {
        return appLanguage.effectiveLanguageCode() == "vi"
    }

    /**
     * Trả về mã ngôn ngữ đích cho bộ dịch giao diện Xbox.
     * Đảm bảo KHÔNG BAO GIỜ trả về chuỗi rỗng ("") để tránh lỗi API dịch;
     * nơi gọi phải kiểm tra [isEffectiveTranslateEnabled] trước khi gọi bộ dịch.
     */
    fun getTargetTranslateLanguageCode(): String {
        val trimmed = translateLanguage.trim()
        if (trimmed.isNotEmpty() && !trimmed.equals("OFF", ignoreCase = true)) {
            return trimmed
        }
        return appLanguage.resolveTranslateTargetCode().ifBlank { "vi" }
    }

    fun isEffectiveTranslateEnabled(): Boolean {
        if (lowEndDeviceMode) return false
        val trimmed = translateLanguage.trim()
        if (trimmed.equals("OFF", ignoreCase = true)) return false
        return xcloudTranslateEnabled && getTargetTranslateLanguageCode().isNotBlank()
    }
}

object SettingsRepository {
    const val TRANSLATE_LANG_OFF = "OFF"
    val INITIAL_VERIFIED_XBOX_MARKETS: Set<String> = setOf("en-US")

    private var prefs: SharedPreferences? = null
    private val _config = MutableStateFlow(AppConfig())
    val config: StateFlow<AppConfig> = _config.asStateFlow()

    private const val CURRENT_SETTINGS_MIGRATION_VERSION = 1

    fun init(context: Context) {
        val sp = context.getSharedPreferences("cloudplay_settings_store", Context.MODE_PRIVATE)
        prefs = sp

        var effectiveSmartVpn = sp.getBoolean("smart_vpn_enabled", true)
        val effectiveAutoBypass = sp.getBoolean("auto_bypass_enabled", true)
        val effectiveLowEnd = sp.getBoolean("low_end_device_mode", false)
        var effectiveGpuReduction = sp.getBoolean("gpu_load_reduction_enabled", true)

        val resolvedAppLanguage = try {
            AppLanguage.valueOf(sp.getString("app_language", AppLanguage.SYSTEM.name) ?: AppLanguage.SYSTEM.name)
        } catch (_: Exception) { AppLanguage.SYSTEM }

        val savedMigrationVersion = sp.getInt("settings_migration_version", 0)
        if (savedMigrationVersion < CURRENT_SETTINGS_MIGRATION_VERSION) {
            val hasMigratedUnifiedSwitches = sp.getBoolean("migrated_unified_switches_v1", false)
            val hasMigratedXboxMarket = sp.getBoolean("migrated_xbox_market_en_us_v1", false)
            val hasMigratedTranslateLang = sp.getBoolean("migrated_translate_lang_v1", false)

            val editor = sp.edit()
            if (!hasMigratedUnifiedSwitches) {
                effectiveSmartVpn = effectiveSmartVpn || effectiveAutoBypass
                // Phản biện mục 1: gpu_load_reduction_enabled mặc định là true cho mọi máy, nếu dùng phép HOẶC sẽ ép mọi thiết bị bật lowEndDeviceMode (khóa 5 Mbps, 720p, tắt dịch). Do đó lấy theo rawLowEnd.
                effectiveGpuReduction = effectiveLowEnd
                editor
                    .putBoolean("smart_vpn_enabled", effectiveSmartVpn)
                    .putBoolean("auto_bypass_enabled", effectiveAutoBypass)
                    .putBoolean("low_end_device_mode", effectiveLowEnd)
                    .putBoolean("gpu_load_reduction_enabled", effectiveGpuReduction)
                    .putBoolean("migrated_unified_switches_v1", true)
            }

            if (!hasMigratedXboxMarket) {
                val savedLocale = sp.getString("custom_locale", "en-US") ?: "en-US"
                val savedUseSystem = sp.getBoolean("use_system_language", true)
                if (!savedUseSystem || !savedLocale.equals("en-US", ignoreCase = true)) {
                    editor
                        .putBoolean("use_system_language", true)
                        .putString("custom_locale", "en-US")
                }
                editor.putBoolean("migrated_xbox_market_en_us_v1", true)
            }

            if (!hasMigratedTranslateLang) {
                val isExistingUser = sp.contains("xcloud_translate") || sp.contains("app_language") || (sp.contains("smart_vpn_enabled") && hasMigratedUnifiedSwitches)
                if (isExistingUser && (sp.contains("xcloud_translate") || sp.contains("app_language"))) {
                    val oldEnabled = sp.getBoolean("xcloud_translate", true)
                    val targetLang = sp.getString("translate_language", null)?.ifBlank { "vi" } ?: "vi"
                    editor
                        .putBoolean("xcloud_translate", oldEnabled)
                        .putString("translate_language", targetLang)
                } else {
                    val effAppCode = resolvedAppLanguage.effectiveLanguageCode()
                    if (effAppCode == "en") {
                        editor
                            .putBoolean("xcloud_translate", false)
                            .putString("translate_language", "OFF")
                    } else {
                        val defaultTarget = resolvedAppLanguage.resolveTranslateTargetCode().ifBlank { "vi" }
                        editor
                            .putBoolean("xcloud_translate", true)
                            .putString("translate_language", defaultTarget)
                    }
                }
                editor.putBoolean("migrated_translate_lang_v1", true)
            }

            editor.putInt("settings_migration_version", CURRENT_SETTINGS_MIGRATION_VERSION).apply()
        }

        val loaded = AppConfig(
            appLanguage = resolvedAppLanguage,
            useSystemLanguage = sp.getBoolean("use_system_language", true),
            customLocale = sp.getString("custom_locale", "en-US") ?: "en-US",
            smartVpnEnabled = effectiveSmartVpn,
            autoBypassEnabled = effectiveAutoBypass,
            autoBypassDelaySeconds = sp.getInt("auto_bypass_delay", 2),
            forceDesktopUserAgent = sp.getBoolean("force_desktop_ua", true),
            clarityBoostEnabled = sp.getBoolean("clarity_boost_enabled_v2", false),
            clarityPreset = try {
                ClarityPreset.valueOf(sp.getString("clarity_preset", ClarityPreset.BALANCED.name) ?: ClarityPreset.BALANCED.name)
            } catch (_: Exception) { ClarityPreset.BALANCED },
            maxBitrateMbps = sp.getInt("max_bitrate", 15),
            hudIdleOpacity = sp.getFloat("hud_idle_opacity", 0.35f).coerceIn(0.15f, 0.90f),
            showVirtualController = sp.getBoolean("show_virtual_controller", false),
            autoHideVirtualOnPhysicalController = sp.getBoolean("auto_hide_virtual_on_phys", true),
            gamepadScale = sp.getFloat("gamepad_scale", 1.0f).coerceIn(0.75f, 1.35f),
            gamepadGenreSizeTier = GamepadGenreSizeTier.fromNameOrDefault(
                sp.getString("gamepad_genre_size_tier", GamepadGenreSizeTier.MEDIUM.name)
            ),
            gamepadOpacity = sp.getFloat("gamepad_opacity", 0.70f).coerceIn(0.25f, 0.95f),
            leftStickInnerDeadzone = sp.getFloat("left_stick_inner_deadzone", sp.getFloat("gamepad_deadzone", 0.08f)).coerceIn(0.00f, 0.30f),
            leftStickOuterDeadzone = sp.getFloat("left_stick_outer_deadzone", 0.95f).coerceIn(0.70f, 1.00f),
            rightStickInnerDeadzone = sp.getFloat("right_stick_inner_deadzone", sp.getFloat("gamepad_deadzone", 0.08f)).coerceIn(0.00f, 0.30f),
            rightStickOuterDeadzone = sp.getFloat("right_stick_outer_deadzone", 0.95f).coerceIn(0.70f, 1.00f),
            physLeftStickInnerDeadzone = sp.getFloat("phys_left_stick_inner_deadzone", 0.0f).coerceIn(0.00f, 0.30f),
            physLeftStickOuterDeadzone = sp.getFloat("phys_left_stick_outer_deadzone", 1.0f).coerceIn(0.70f, 1.00f),
            physRightStickInnerDeadzone = sp.getFloat("phys_right_stick_inner_deadzone", 0.0f).coerceIn(0.00f, 0.30f),
            physRightStickOuterDeadzone = sp.getFloat("phys_right_stick_outer_deadzone", 1.0f).coerceIn(0.70f, 1.00f),
            gamepadSensitivity = sp.getFloat("gamepad_sensitivity", 1.0f).coerceIn(0.60f, 1.60f),
            leftStickSensitivity = sp.getFloat("left_stick_sensitivity", sp.getFloat("gamepad_sensitivity", 1.0f)).coerceIn(0.60f, 1.60f),
            rightStickSensitivity = sp.getFloat("right_stick_sensitivity", sp.getFloat("gamepad_sensitivity", 1.0f)).coerceIn(0.60f, 1.60f),
            leftStickCurve = try {
                GamepadStickCurve.valueOf(sp.getString("left_stick_curve", GamepadStickCurve.STANDARD.name) ?: GamepadStickCurve.STANDARD.name)
            } catch (_: Exception) { GamepadStickCurve.STANDARD },
            rightStickCurve = try {
                GamepadStickCurve.valueOf(sp.getString("right_stick_curve", GamepadStickCurve.STANDARD.name) ?: GamepadStickCurve.STANDARD.name)
            } catch (_: Exception) { GamepadStickCurve.STANDARD },
            gamepadLayoutPreset = try {
                GamepadLayoutPreset.valueOf(sp.getString("gamepad_layout_preset", GamepadLayoutPreset.STANDARD.name) ?: GamepadLayoutPreset.STANDARD.name)
            } catch (_: Exception) { GamepadLayoutPreset.STANDARD },
            gamepadHapticLevel = try {
                GamepadHapticLevel.valueOf(sp.getString("gamepad_haptic_level", GamepadHapticLevel.MEDIUM.name) ?: GamepadHapticLevel.MEDIUM.name)
            } catch (_: Exception) { GamepadHapticLevel.MEDIUM },
            gameRumbleLevel = try {
                GamepadHapticLevel.valueOf(sp.getString("game_rumble_level", GamepadHapticLevel.MEDIUM.name) ?: GamepadHapticLevel.MEDIUM.name)
            } catch (_: Exception) { GamepadHapticLevel.MEDIUM },
            gamepadSprintLockEnabled = sp.getBoolean("gamepad_sprint_lock", true),
            gamepadCustomOffsets = sp.getString("gamepad_custom_offsets", "") ?: "",
            gamepadButtonScales = sp.getString("gamepad_button_scales", "") ?: "",
            gamepadButtonOpacities = sp.getString("gamepad_button_opacities", "") ?: "",
            gamepadButtonHaptics = sp.getString("gamepad_button_haptics", "") ?: "",
            gamepadButtonBehaviors = sp.getString("gamepad_button_behaviors", "") ?: "",
            gamepadCustomButtons = sp.getString("gamepad_custom_buttons", "") ?: "",
            gamepadHiddenButtons = sp.getString("gamepad_hidden_buttons", "") ?: "",
            gamepadAbxySplitMode = sp.getBoolean("gamepad_abxy_split_mode", true),
            gamepadDpadSplitMode = sp.getBoolean("gamepad_dpad_split_mode", false),
            gamepadLayoutMode = run {
                val rawMode = sp.getString("gamepad_layout_mode", null)
                if (!rawMode.isNullOrBlank()) {
                    try {
                        GamepadLayoutMode.valueOf(rawMode)
                    } catch (_: Exception) {
                        if (sp.getBoolean("use_per_game_gamepad_layout", true)) GamepadLayoutMode.PER_GAME else GamepadLayoutMode.GLOBAL
                    }
                } else {
                    if (sp.getBoolean("use_per_game_gamepad_layout", true)) GamepadLayoutMode.PER_GAME else GamepadLayoutMode.GLOBAL
                }
            },
            usePerGameGamepadLayout = run {
                val rawMode = sp.getString("gamepad_layout_mode", null)
                if (!rawMode.isNullOrBlank()) {
                    try {
                        GamepadLayoutMode.valueOf(rawMode) != GamepadLayoutMode.GLOBAL
                    } catch (_: Exception) {
                        sp.getBoolean("use_per_game_gamepad_layout", true)
                    }
                } else {
                    sp.getBoolean("use_per_game_gamepad_layout", true)
                }
            },
            perGameLayoutsJson = sp.getString("per_game_layouts_json", "{}") ?: "{}",
            gamepadGenreFingerCountsJson = sp.getString("gamepad_genre_finger_counts_json", "{}") ?: "{}",
            gamepadPerGameFingerCountsJson = sp.getString("gamepad_per_game_finger_counts_json", "{}") ?: "{}",
            gamepadPerGameGenresJson = sp.getString("gamepad_per_game_genres_json", "{}") ?: "{}",
            gamepadPerGameLayoutModesJson = sp.getString("gamepad_per_game_layout_modes_json", "{}") ?: "{}",
            gamepadPerGameSizeTiersJson = sp.getString("gamepad_per_game_size_tiers_json", "{}") ?: "{}",
            physicalGamepadButtonMap = sp.getString("physical_gamepad_button_map", "") ?: "",
            physicalCustomKeyMap = sp.getString("physical_custom_key_map", "") ?: "",
            controllerShortcutsEnabled = sp.getBoolean("controller_shortcuts_enabled", true),
            shortcutToggleStatsButton = sp.getInt("shortcut_toggle_stats_btn", 3).coerceIn(-1, 16),
            shortcutToggleVirtualPadButton = sp.getInt("shortcut_toggle_vpad_btn", 1).coerceIn(-1, 16),
            shortcutToggleRecordingButton = sp.getInt("shortcut_toggle_rec_btn", 5).coerceIn(-1, 16),
            gyroEnabled = sp.getBoolean("gyro_enabled", false),
            gyroMode = try {
                GyroControlMode.valueOf(
                    sp.getString("gyro_control_mode", GyroControlMode.AIM_RIGHT_STICK.name)
                        ?: GyroControlMode.AIM_RIGHT_STICK.name
                )
            } catch (_: Exception) { GyroControlMode.AIM_RIGHT_STICK },
            gyroSensitivityX = sp.getFloat("gyro_sensitivity_x", 1.0f).coerceIn(0.10f, 3.00f),
            gyroSensitivityY = sp.getFloat("gyro_sensitivity_y", 1.0f).coerceIn(0.10f, 3.00f),
            gyroDeadzone = sp.getFloat("gyro_deadzone", 0.03f).coerceIn(0.00f, 0.20f),
            gyroInvertX = sp.getBoolean("gyro_invert_x", false),
            gyroInvertY = sp.getBoolean("gyro_invert_y", false),
            gyroHoldLtOnly = sp.getBoolean("gyro_hold_lt_only", false),
            xcloudTranslateEnabled = sp.getBoolean("xcloud_translate", true),
            translateLanguage = sp.getString("translate_language", "vi") ?: "vi",
            preserveGameTitles = sp.getBoolean("preserve_titles", true),
            bilingualMode = sp.getBoolean("bilingual_mode", false),
            hideStreamStatsOverlay = sp.getBoolean("hide_stream_stats", true),
            cellularMode = try {
                CellularOptimizationMode.valueOf(
                    sp.getString("graphics_quality_mode_v2", CellularOptimizationMode.AUTO.name)
                        ?: CellularOptimizationMode.AUTO.name
                )
            } catch (_: Exception) { CellularOptimizationMode.AUTO },
            networkTuningMode = try {
                NetworkTuningMode.valueOf(sp.getString("network_tuning_mode", NetworkTuningMode.AUTO.name) ?: NetworkTuningMode.AUTO.name)
            } catch (_: Exception) { NetworkTuningMode.AUTO },
            wifiSpeedFirstPriority = sp.getBoolean("wifi_speed_first", true),
            lowEndDeviceMode = effectiveLowEnd,
            streamRenderScale = try {
                StreamRenderScale.valueOf(
                    sp.getString("stream_render_scale", StreamRenderScale.NATIVE_100.name)
                        ?: StreamRenderScale.NATIVE_100.name
                )
            } catch (_: Exception) { StreamRenderScale.NATIVE_100 },
            streamFpsCap = try {
                StreamFpsCap.valueOf(
                    sp.getString("stream_fps_cap", StreamFpsCap.FPS_60.name)
                        ?: StreamFpsCap.FPS_60.name
                )
            } catch (_: Exception) { StreamFpsCap.FPS_60 },
            gpuLoadReductionEnabled = effectiveGpuReduction,
            screenRecordQuality = try {
                ScreenRecordQuality.valueOf(
                    sp.getString("screen_record_quality", ScreenRecordQuality.BALANCED_720P_30.name)
                        ?: ScreenRecordQuality.BALANCED_720P_30.name
                )
            } catch (_: Exception) { ScreenRecordQuality.BALANCED_720P_30 },
            recordingCaptureEngine = try {
                RecordingCaptureEngine.valueOf(
                    sp.getString("recording_capture_engine_v3", RecordingCaptureEngine.HARDWARE_SCREEN.name)
                        ?: RecordingCaptureEngine.HARDWARE_SCREEN.name
                )
            } catch (_: Exception) { RecordingCaptureEngine.HARDWARE_SCREEN },
            recordingStreamAspect = try {
                RecordingStreamAspect.valueOf(
                    sp.getString("recording_stream_aspect", RecordingStreamAspect.ORIGINAL_16_9.name)
                        ?: RecordingStreamAspect.ORIGINAL_16_9.name
                )
            } catch (_: Exception) { RecordingStreamAspect.ORIGINAL_16_9 },
            videoContrast = sp.getInt("video_contrast_v2", 100).coerceIn(80, 140),
            videoSaturation = sp.getInt("video_saturation_v2", 100).coerceIn(80, 150),
            videoBrightness = sp.getInt("video_brightness", 100).coerceIn(80, 130),
            customApkDownloadUrl = (sp.getString(
                "custom_apk_download_url_v2",
                "https://github.com/muitenvn/Ravno-App/releases/latest"
            ) ?: "https://github.com/muitenvn/Ravno-App/releases/latest")
                .replace("CloudPlay-App", "Ravno-App"),
            publicWebPortalUrl = (sp.getString(
                "public_web_portal_url_v2",
                "https://muitenvn.github.io/Ravno-App/"
            ) ?: "https://muitenvn.github.io/Ravno-App/")
                .replace("CloudPlay-App", "Ravno-App"),
            githubRepoSlug = (sp.getString(
                "github_repo_slug_v2",
                "muitenvn/Ravno-App"
            ) ?: "muitenvn/Ravno-App")
                .replace("CloudPlay-App", "Ravno-App"),
            userAcceptedTerms = sp.getBoolean("user_accepted_terms_v2", false),
            autoCheckUpdatesOnLaunch = sp.getBoolean("auto_check_updates_on_launch", true),
            enableGlobalpingProbe = sp.getBoolean("enable_globalping_probe", false),
            hideUnreachableDynamicServers = sp.getBoolean("hide_unreachable_dynamic_servers", false),
            enableGeoIpHttpsFallback = sp.getBoolean("enable_geoip_https_fallback", true),
            allowDbIpCellularDownload = sp.getBoolean("allow_dbip_cellular_download", false),
            allowCellularLiveProxySync = sp.getBoolean("allow_cellular_live_proxy_sync", false),
            xboxWebUiMode = try {
                XboxWebUiMode.valueOf(
                    sp.getString("xbox_web_ui_mode", XboxWebUiMode.CLASSIC.name)
                        ?: XboxWebUiMode.CLASSIC.name
                )
            } catch (_: Exception) { XboxWebUiMode.CLASSIC },
            autoExitPreviewHandlerEnabled = sp.getBoolean("auto_exit_preview_handler_enabled", true),
            appUiMode = try {
                AppUiMode.valueOf(
                    sp.getString("app_ui_mode", AppUiMode.AUTO.name) ?: AppUiMode.AUTO.name
                )
            } catch (_: Exception) { AppUiMode.AUTO },
            detailedLoggingEnabled = sp.getBoolean("detailed_logging_enabled", true),
            transitionSoundEnabled = sp.getBoolean("transition_sound_enabled", true)
        )
        // Đồng bộ tự động độ phân giải theo mức chất lượng đồ họa đã chọn; giữ nguyên lựa chọn User-Agent của người dùng
        val synced = loaded.copy(
            streamRenderScale = if (loaded.lowEndDeviceMode) StreamRenderScale.PERFORMANCE_75 else loaded.cellularMode.autoRenderScale
        )
        _config.value = synced
        AppLogger.setDetailedLoggingEnabled(synced.detailedLoggingEnabled)
        AppLogger.info(
            "WEB-UI",
            "Init Xbox UI: mode=${synced.xboxWebUiMode.name} ua=${if (synced.forceDesktopUserAgent) "desktop" else "mobile"} mkt=${synced.getEffectiveLocale()} url=${AppLogger.safeUrlHostPath(synced.targetRegionUrl)}"
        )
    }

    private fun persist(c: AppConfig) {
        prefs?.edit()?.apply {
            putString("app_language", c.appLanguage.name)
            putBoolean("use_system_language", c.useSystemLanguage)
            putString("custom_locale", c.customLocale)
            putBoolean("smart_vpn_enabled", c.smartVpnEnabled)
            putBoolean("auto_bypass_enabled", c.autoBypassEnabled)
            putInt("auto_bypass_delay", c.autoBypassDelaySeconds)
            putBoolean("force_desktop_ua", c.forceDesktopUserAgent)
            putBoolean("clarity_boost_enabled_v2", c.clarityBoostEnabled)
            putBoolean("clarity_boost_enabled", c.clarityBoostEnabled)
            putString("clarity_preset", c.clarityPreset.name)
            putInt("max_bitrate", c.maxBitrateMbps)
            putFloat("hud_idle_opacity", c.hudIdleOpacity)
            putBoolean("show_virtual_controller", c.showVirtualController)
            putBoolean("auto_hide_virtual_on_phys", c.autoHideVirtualOnPhysicalController)
            putFloat("gamepad_scale", c.gamepadScale)
            putString("gamepad_genre_size_tier", c.gamepadGenreSizeTier.name)
            putFloat("gamepad_opacity", c.gamepadOpacity)
            putFloat("left_stick_inner_deadzone", c.leftStickInnerDeadzone)
            putFloat("left_stick_outer_deadzone", c.leftStickOuterDeadzone)
            putFloat("right_stick_inner_deadzone", c.rightStickInnerDeadzone)
            putFloat("right_stick_outer_deadzone", c.rightStickOuterDeadzone)
            putFloat("phys_left_stick_inner_deadzone", c.physLeftStickInnerDeadzone)
            putFloat("phys_left_stick_outer_deadzone", c.physLeftStickOuterDeadzone)
            putFloat("phys_right_stick_inner_deadzone", c.physRightStickInnerDeadzone)
            putFloat("phys_right_stick_outer_deadzone", c.physRightStickOuterDeadzone)
            putFloat("gamepad_sensitivity", c.gamepadSensitivity)
            putFloat("left_stick_sensitivity", c.leftStickSensitivity)
            putFloat("right_stick_sensitivity", c.rightStickSensitivity)
            putString("left_stick_curve", c.leftStickCurve.name)
            putString("right_stick_curve", c.rightStickCurve.name)
            putString("gamepad_layout_preset", c.gamepadLayoutPreset.name)
            putString("gamepad_haptic_level", c.gamepadHapticLevel.name)
            putString("game_rumble_level", c.gameRumbleLevel.name)
            putBoolean("gamepad_sprint_lock", c.gamepadSprintLockEnabled)
            putString("gamepad_custom_offsets", c.gamepadCustomOffsets)
            putString("gamepad_button_scales", c.gamepadButtonScales)
            putString("gamepad_button_opacities", c.gamepadButtonOpacities)
            putString("gamepad_button_haptics", c.gamepadButtonHaptics)
            putString("gamepad_button_behaviors", c.gamepadButtonBehaviors)
            putString("gamepad_custom_buttons", c.gamepadCustomButtons)
            putString("gamepad_hidden_buttons", c.gamepadHiddenButtons)
            putBoolean("gamepad_abxy_split_mode", c.gamepadAbxySplitMode)
            putBoolean("gamepad_dpad_split_mode", c.gamepadDpadSplitMode)
            putString("gamepad_layout_mode", c.gamepadLayoutMode.name)
            putBoolean("use_per_game_gamepad_layout", c.gamepadLayoutMode != GamepadLayoutMode.GLOBAL)
            putString("per_game_layouts_json", c.perGameLayoutsJson)
            putString("gamepad_genre_finger_counts_json", c.gamepadGenreFingerCountsJson)
            putString("gamepad_per_game_finger_counts_json", c.gamepadPerGameFingerCountsJson)
            putString("gamepad_per_game_genres_json", c.gamepadPerGameGenresJson)
            putString("gamepad_per_game_layout_modes_json", c.gamepadPerGameLayoutModesJson)
            putString("gamepad_per_game_size_tiers_json", c.gamepadPerGameSizeTiersJson)
            putString("physical_gamepad_button_map", c.physicalGamepadButtonMap)
            putString("physical_custom_key_map", c.physicalCustomKeyMap)
            putBoolean("controller_shortcuts_enabled", c.controllerShortcutsEnabled)
            putInt("shortcut_toggle_stats_btn", c.shortcutToggleStatsButton)
            putInt("shortcut_toggle_vpad_btn", c.shortcutToggleVirtualPadButton)
            putInt("shortcut_toggle_rec_btn", c.shortcutToggleRecordingButton)
            putBoolean("gyro_enabled", c.gyroEnabled)
            putString("gyro_control_mode", c.gyroMode.name)
            putFloat("gyro_sensitivity_x", c.gyroSensitivityX)
            putFloat("gyro_sensitivity_y", c.gyroSensitivityY)
            putFloat("gyro_deadzone", c.gyroDeadzone)
            putBoolean("gyro_invert_x", c.gyroInvertX)
            putBoolean("gyro_invert_y", c.gyroInvertY)
            putBoolean("gyro_hold_lt_only", c.gyroHoldLtOnly)
            putBoolean("xcloud_translate", c.xcloudTranslateEnabled)
            putString("translate_language", c.translateLanguage)
            putBoolean("preserve_titles", c.preserveGameTitles)
            putBoolean("bilingual_mode", c.bilingualMode)
            putBoolean("hide_stream_stats", c.hideStreamStatsOverlay)
            putString("cellular_mode", c.cellularMode.name)
            putString("graphics_quality_mode_v2", c.cellularMode.name)
            putString("network_tuning_mode", c.networkTuningMode.name)
            putBoolean("wifi_speed_first", c.wifiSpeedFirstPriority)
            putBoolean("low_end_device_mode", c.lowEndDeviceMode)
            putString("stream_render_scale", c.streamRenderScale.name)
            putString("stream_fps_cap", c.streamFpsCap.name)
            putBoolean("gpu_load_reduction_enabled", c.gpuLoadReductionEnabled)
            putString("screen_record_quality", c.screenRecordQuality.name)
            putString("recording_capture_engine_v3", c.recordingCaptureEngine.name)
            putString("recording_capture_engine", c.recordingCaptureEngine.name)
            putString("recording_stream_aspect", c.recordingStreamAspect.name)
            putInt("video_contrast_v2", c.videoContrast)
            putInt("video_saturation_v2", c.videoSaturation)
            putInt("video_contrast", c.videoContrast)
            putInt("video_saturation", c.videoSaturation)
            putInt("video_brightness", c.videoBrightness)
            putString("custom_apk_download_url_v2", c.customApkDownloadUrl)
            putString("public_web_portal_url_v2", c.publicWebPortalUrl)
            putString("github_repo_slug_v2", c.githubRepoSlug)
            putBoolean("user_accepted_terms", c.userAcceptedTerms)
            putBoolean("user_accepted_terms_v2", c.userAcceptedTerms)
            putBoolean("auto_check_updates_on_launch", c.autoCheckUpdatesOnLaunch)
            putBoolean("enable_globalping_probe", c.enableGlobalpingProbe)
            putBoolean("hide_unreachable_dynamic_servers", c.hideUnreachableDynamicServers)
            putBoolean("enable_geoip_https_fallback", c.enableGeoIpHttpsFallback)
            putBoolean("allow_dbip_cellular_download", c.allowDbIpCellularDownload)
            putBoolean("allow_cellular_live_proxy_sync", c.allowCellularLiveProxySync)
            putString("xbox_web_ui_mode", c.xboxWebUiMode.name)
            putBoolean("auto_exit_preview_handler_enabled", c.autoExitPreviewHandlerEnabled)
            putString("app_ui_mode", c.appUiMode.name)
            putBoolean("detailed_logging_enabled", c.detailedLoggingEnabled)
            putBoolean("transition_sound_enabled", c.transitionSoundEnabled)
            apply()
        }
    }

    /**
     * Mục 7a & 7c: Tách ngôn ngữ giao diện app khỏi thị trường Xbox.
     * Mặc định luôn trả về "en-US" (danh sách trắng ban đầu chỉ gồm en-US) để tránh chuyển hướng
     * sang thị trường chưa hỗ trợ xCloud hoặc chưa xác minh.
     */
    fun resolveSystemXboxLocale(): String {
        return "en-US"
    }

    /**
     * Extracts and validates locale codes from user input such as "xbox.com/en-US", "en-US", "ko-KR", etc.
     */
    fun parseLocaleFromInput(input: String): String {
        val trimmed = input.trim()
        val match = Regex("""([a-zA-Z]{2})[-_]([a-zA-Z]{2})""").find(trimmed)
        if (match != null) {
            val l = match.groupValues[1].lowercase()
            val r = match.groupValues[2].uppercase()
            return "$l-$r"
        }
        if (trimmed.length == 2 && trimmed.all { it.isLetter() }) {
            return when (trimmed.lowercase()) {
                "en" -> "en-US"
                "ja" -> "ja-JP"
                "ko" -> "ko-KR"
                "fr" -> "fr-FR"
                "de" -> "de-DE"
                "es" -> "es-ES"
                "pt" -> "pt-BR"
                "it" -> "it-IT"
                "zh" -> "zh-TW"
                else -> "en-US"
            }
        }
        return if (trimmed.isNotBlank()) trimmed else "en-US"
    }

    fun formatXboxUrlWithLocale(
        url: String,
        targetLocale: String,
        uiMode: XboxWebUiMode = _config.value.xboxWebUiMode
    ): String {
        if (!url.contains("xbox.com", ignoreCase = true)) return url
        if (url.contains("/migration/clear", ignoreCase = true)) return url

        val effectiveUiMode = uiMode

        // Nếu đang ở chế độ Giao diện cũ (CLASSIC) mà URL là play.xbox.com, chuyển về www.xbox.com/<locale>/play...
        val playSubdomainPattern = Regex("""https?://play\.xbox\.com(?:/([a-zA-Z]{2}-[a-zA-Z]{2}))?(/.*)?""", RegexOption.IGNORE_CASE)
        val playSubMatch = playSubdomainPattern.find(url)
        if (playSubMatch != null) {
            val rawRest = playSubMatch.groupValues[2].ifBlank { "" }.substringBefore("?").substringBefore("#")
            return if (effectiveUiMode == XboxWebUiMode.CLASSIC) {
                val isLaunch = rawRest.contains("/launch/", ignoreCase = true)
                val resolvedClassicGame = GameLibraryRepository.resolveClassicGameUrl(url, locale = targetLocale)
                if (resolvedClassicGame != null) {
                    return if (isLaunch) {
                        resolvedClassicGame.replace("/play/games/", "/play/launch/")
                    } else {
                        resolvedClassicGame
                    }
                }
                val normalizedPath = when {
                    rawRest.isBlank() || rawRest == "/" -> "/play"
                    rawRest.startsWith("/play") -> rawRest
                    else -> "/play$rawRest"
                }
                "https://www.xbox.com/$targetLocale$normalizedPath"
            } else {
                val cleanRest = if (rawRest.isBlank() || rawRest == "/") "/" else rawRest
                "https://play.xbox.com$cleanRest"
            }
        }

        val localePattern = Regex("""(https?://(?:www\.)?xbox\.com)/([a-zA-Z]{2}-[a-zA-Z]{2})(/.*)?""")
        val match = localePattern.find(url)
        if (match != null) {
            val domain = match.groupValues[1]
            val rest = match.groupValues[3] ?: ""
            if (effectiveUiMode == XboxWebUiMode.NEW_UI && (rest.isBlank() || rest == "/play" || rest == "/play/")) {
                return "https://play.xbox.com/"
            }
            return "$domain/$targetLocale$rest"
        }

        val noLocalePattern = Regex("""(https?://(?:www\.)?xbox\.com)(/play.*)?""")
        val noLocaleMatch = noLocalePattern.find(url)
        if (noLocaleMatch != null) {
            val domain = noLocaleMatch.groupValues[1]
            val rest = noLocaleMatch.groupValues[2] ?: "/play"
            if (effectiveUiMode == XboxWebUiMode.NEW_UI && (rest == "/play" || rest == "/play/")) {
                return "https://play.xbox.com/"
            }
            return "$domain/$targetLocale$rest"
        }

        return url
    }

    fun getUrlForCountry(countryCode: String): String {
        return _config.value.targetRegionUrl
    }

    fun adaptPlayUrl(url: String, countryCode: String? = null): String {
        val effectiveLocale = _config.value.getEffectiveLocale()
        return formatXboxUrlWithLocale(url, effectiveLocale, _config.value.xboxWebUiMode)
    }

    private val lastSliderLogTsBySetting = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun logSettingChange(name: String, oldVal: Any?, newVal: Any?, throttleMs: Long = 0L) {
        if (oldVal == newVal) return
        if (throttleMs > 0L) {
            val now = System.currentTimeMillis()
            val prev = lastSliderLogTsBySetting[name] ?: 0L
            if (now - prev < throttleMs) return
            lastSliderLogTsBySetting[name] = now
        }
        AppLogger.info("UI", "Setting $name: $oldVal -> $newVal")
    }

    fun updateXboxWebUiMode(mode: XboxWebUiMode) {
        val cur = _config.value
        val old = cur.xboxWebUiMode
        val uaMode = if (cur.forceDesktopUserAgent) "desktop" else "mobile"
        if (old == mode) {
            AppLogger.info("WEB-UI", "Xbox UI mode unchanged: ${mode.name} ua=$uaMode")
            return
        }
        _config.update { it.copy(xboxWebUiMode = mode) }
        persist(_config.value)
        logSettingChange("xboxWebUiMode", old.name, mode.name)
        AppLogger.info("WEB-UI", "Xbox UI mode: ${old.name} -> ${mode.name} ua=$uaMode")
    }

    fun updateAutoExitPreviewHandlerEnabled(enabled: Boolean) {
        val old = _config.value.autoExitPreviewHandlerEnabled
        if (old == enabled) return
        _config.update { it.copy(autoExitPreviewHandlerEnabled = enabled) }
        persist(_config.value)
        logSettingChange("autoExitNewUi", old, enabled)
        AppLogger.info("WEB-UI", "Auto-exit New UI: $old -> $enabled")
    }

    fun updateAppUiMode(mode: AppUiMode) {
        val old = _config.value.appUiMode
        if (old == mode) return
        _config.update { it.copy(appUiMode = mode) }
        persist(_config.value)
        logSettingChange("appUiMode", old.name, mode.name)
    }

    fun update(newConfig: AppConfig) {
        _config.update { newConfig }
        persist(newConfig)
    }

    fun updateAppLanguage(language: AppLanguage) {
        val old = _config.value.appLanguage
        // Mục 7a: Không đụng tới thị trường Xbox (customLocale / useSystemLanguage) khi đổi ngôn ngữ giao diện app.
        _config.update {
            it.copy(
                appLanguage = language
            )
        }
        persist(_config.value)
        logSettingChange("appLanguage", old.code, language.code)
    }

    fun updateTranslateLanguage(langCode: String) {
        val old = _config.value.translateLanguage
        val normalized = langCode.trim().ifBlank { "OFF" }
        val isOff = normalized.equals("OFF", ignoreCase = true)
        val nextVal = if (isOff) "OFF" else normalized
        _config.update {
            it.copy(
                translateLanguage = nextVal,
                xcloudTranslateEnabled = !isOff
            )
        }
        persist(_config.value)
        logSettingChange("xboxTranslateLang", old, nextVal)
    }

    fun resetXboxMarketToDefault() {
        val old = _config.value.getEffectiveLocale()
        _config.update {
            it.copy(
                customLocale = "en-US",
                useSystemLanguage = true
            )
        }
        persist(_config.value)
        AppLogger.info("UI", "Reset Xbox market: $old -> en-US")
    }

    fun updateUseSystemLanguage(useSystem: Boolean) {
        val old = _config.value.useSystemLanguage
        _config.update { it.copy(useSystemLanguage = useSystem) }
        persist(_config.value)
        logSettingChange("useSystemLocale", old, useSystem)
    }

    fun updateCustomLocale(locale: String) {
        val old = _config.value.customLocale
        val parsed = parseLocaleFromInput(locale)
        _config.update {
            it.copy(
                customLocale = parsed,
                useSystemLanguage = false
            )
        }
        persist(_config.value)
        logSettingChange("xboxMarket", old, parsed)
    }

    fun updateSmartVpnEnabled(enabled: Boolean) {
        val old = _config.value.smartVpnEnabled
        _config.update { it.copy(smartVpnEnabled = enabled) }
        persist(_config.value)
        logSettingChange("smartVpnAutoOn", old, enabled)
    }

    fun updateAutoBypass(enabled: Boolean) {
        val old = _config.value.autoBypassEnabled
        _config.update { it.copy(autoBypassEnabled = enabled) }
        persist(_config.value)
        logSettingChange("autoDisconnectVpnInGame", old, enabled)
    }

    fun updateAutoBypassDelay(seconds: Int) {
        val old = _config.value.autoBypassDelaySeconds
        _config.update { it.copy(autoBypassDelaySeconds = seconds) }
        persist(_config.value)
        logSettingChange("autoDisconnectDelay", "${old}s", "${seconds}s")
    }

    fun updateDesktopUserAgent(enabled: Boolean) {
        val old = _config.value.forceDesktopUserAgent
        _config.update { it.copy(forceDesktopUserAgent = enabled) }
        persist(_config.value)
        logSettingChange("desktopUA", old, enabled)
        if (old != enabled) {
            AppLogger.info(
                "WEB-UI",
                "UA: ${if (old) "desktop" else "mobile"} -> ${if (enabled) "desktop" else "mobile"} mode=${_config.value.xboxWebUiMode.name}"
            )
        }
    }

    fun updateClarityBoost(enabled: Boolean) {
        val old = _config.value.clarityBoostEnabled
        _config.update {
            it.copy(
                clarityBoostEnabled = enabled,
                clarityPreset = if (enabled && it.clarityPreset == ClarityPreset.OFF) ClarityPreset.BALANCED else it.clarityPreset
            )
        }
        persist(_config.value)
        logSettingChange("clarityBoost", old, enabled)
    }

    fun updateClarityPreset(preset: ClarityPreset) {
        val old = _config.value.clarityPreset
        _config.update {
            it.copy(
                clarityPreset = preset,
                clarityBoostEnabled = if (preset == ClarityPreset.OFF) false else it.clarityBoostEnabled
            )
        }
        persist(_config.value)
        logSettingChange("clarityPreset", old.name, preset.name)
    }

    fun updateMaxBitrate(mbps: Int) {
        val old = _config.value.maxBitrateMbps
        _config.update { it.copy(maxBitrateMbps = mbps) }
        persist(_config.value)
        logSettingChange("bitrateCap", "${old}Mbps", "${mbps}Mbps")
    }

    fun updateShowVirtualController(enabled: Boolean) {
        val old = _config.value.showVirtualController
        _config.update { it.copy(showVirtualController = enabled) }
        persist(_config.value)
        logSettingChange("showVirtualGamepad", old, enabled)
    }

    fun updateXcloudTranslate(enabled: Boolean) {
        val old = _config.value.xcloudTranslateEnabled
        _config.update {
            val nextLang = if (enabled && it.translateLanguage.equals("OFF", ignoreCase = true)) {
                it.appLanguage.resolveTranslateTargetCode().ifBlank { "vi" }
            } else {
                it.translateLanguage
            }
            it.copy(
                xcloudTranslateEnabled = enabled,
                translateLanguage = nextLang
            )
        }
        persist(_config.value)
        logSettingChange("autoTranslateXbox", old, enabled)
    }

    fun updatePreserveGameTitles(enabled: Boolean) {
        val old = _config.value.preserveGameTitles
        _config.update { it.copy(preserveGameTitles = enabled) }
        persist(_config.value)
        logSettingChange("keepOriginalGameNames", old, enabled)
    }

    fun updateBilingualMode(enabled: Boolean) {
        val old = _config.value.bilingualMode
        _config.update { it.copy(bilingualMode = enabled) }
        persist(_config.value)
        logSettingChange("bilingualDisplay", old, enabled)
    }

    fun updateHideStreamStatsOverlay(hide: Boolean) {
        val old = _config.value.hideStreamStatsOverlay
        _config.update { it.copy(hideStreamStatsOverlay = hide) }
        persist(_config.value)
        logSettingChange("hideXboxStatsOverlay", old, hide)
    }

    fun updateCellularMode(mode: CellularOptimizationMode) {
        val prev = _config.value
        val old = prev.cellularMode
        val oldUa = prev.forceDesktopUserAgent
        _config.update {
            val nextLowEnd = if (mode != CellularOptimizationMode.DATA_SAVER_HIGH_SPEED) false else it.lowEndDeviceMode
            it.copy(
                cellularMode = mode,
                lowEndDeviceMode = nextLowEnd,
                streamRenderScale = if (nextLowEnd) StreamRenderScale.PERFORMANCE_75 else mode.autoRenderScale,
                maxBitrateMbps = mode.bitrateMbps
            )
        }
        persist(_config.value)
        logSettingChange("qualityMode", old.name, mode.name)
        val newUa = _config.value.forceDesktopUserAgent
        if (old != mode || oldUa != newUa) {
            AppLogger.info(
                "WEB-UI",
                "Quality ${old.name} -> ${mode.name}: ua=${if (oldUa) "desktop" else "mobile"} -> ${if (newUa) "desktop" else "mobile"} (1080p=${mode.request1080p})"
            )
        }
    }

    fun updateNetworkTuningMode(mode: NetworkTuningMode) {
        val old = _config.value.networkTuningMode
        _config.update { it.copy(networkTuningMode = mode) }
        persist(_config.value)
        logSettingChange("networkAdaptMode", old.name, mode.name)
    }

    fun updateWifiSpeedFirstPriority(enabled: Boolean) {
        val old = _config.value.wifiSpeedFirstPriority
        _config.update { it.copy(wifiSpeedFirstPriority = enabled) }
        persist(_config.value)
        logSettingChange("wifiLowLatencyPriority", old, enabled)
    }

    fun updateTargetRegionUrl(url: String) {
        val match = Regex("""xbox\.com/([a-zA-Z]{2}-[a-zA-Z]{2})""").find(url)
        if (match != null) {
            updateCustomLocale(match.groupValues[1])
        }
    }

    fun updateUserAcceptedTerms(accepted: Boolean) {
        val old = _config.value.userAcceptedTerms
        _config.update { it.copy(userAcceptedTerms = accepted) }
        persist(_config.value)
        logSettingChange("termsAccepted", old, accepted)
    }

    fun updateLowEndDeviceMode(enabled: Boolean) {
        val old = _config.value.lowEndDeviceMode
        _config.update {
            it.copy(
                lowEndDeviceMode = enabled,
                streamRenderScale = if (enabled) StreamRenderScale.PERFORMANCE_75 else it.cellularMode.autoRenderScale
            )
        }
        persist(_config.value)
        logSettingChange("lowEndMode", old, enabled)
    }

    fun updateWebPortalSettings(
        apkDownloadUrl: String,
        webPortalUrl: String,
        githubRepo: String
    ) {
        _config.update {
            it.copy(
                customApkDownloadUrl = apkDownloadUrl.trim().ifBlank {
                    "https://github.com/muitenvn/Ravno-App/releases/latest"
                },
                publicWebPortalUrl = webPortalUrl.trim().ifBlank {
                    "https://muitenvn.github.io/Ravno-App/"
                },
                githubRepoSlug = githubRepo.trim().ifBlank {
                    "muitenvn/Ravno-App"
                }
            )
        }
        persist(_config.value)
        AppLogger.info("UI", "Repo slug updated: ${_config.value.githubRepoSlug}")
    }

    fun updateAutoHideVirtualOnPhysicalController(enabled: Boolean) {
        val old = _config.value.autoHideVirtualOnPhysicalController
        _config.update { it.copy(autoHideVirtualOnPhysicalController = enabled) }
        persist(_config.value)
        logSettingChange("autoHideVirtualPad", old, enabled)
    }

    fun updateGamepadScale(scale: Float) {
        val old = _config.value.gamepadScale
        val next = scale.coerceIn(0.75f, 1.35f)
        _config.update { it.copy(gamepadScale = next) }
        persist(_config.value)
        logSettingChange("virtualPadScale", "${(old * 100).toInt()}%", "${(next * 100).toInt()}%", throttleMs = 400L)
    }

    fun updateGamepadGenreSizeTier(tier: GamepadGenreSizeTier) {
        val old = _config.value.gamepadGenreSizeTier
        if (old == tier) return
        _config.update { it.copy(gamepadGenreSizeTier = tier) }
        persist(_config.value)
        logSettingChange("virtualPadGenreSizeTier", old.name, tier.name)
    }

    fun updateGamepadOpacity(opacity: Float) {
        val old = _config.value.gamepadOpacity
        val next = opacity.coerceIn(0.25f, 0.95f)
        _config.update { it.copy(gamepadOpacity = next) }
        persist(_config.value)
        logSettingChange("virtualPadOpacity", "${(old * 100).toInt()}%", "${(next * 100).toInt()}%", throttleMs = 400L)
    }

    fun updateVirtualStickDeadzones(
        leftInner: Float = _config.value.leftStickInnerDeadzone,
        leftOuter: Float = _config.value.leftStickOuterDeadzone,
        rightInner: Float = _config.value.rightStickInnerDeadzone,
        rightOuter: Float = _config.value.rightStickOuterDeadzone
    ) {
        val prev = _config.value
        val li = leftInner.coerceIn(0.00f, 0.30f)
        val lo = leftOuter.coerceIn(0.70f, 1.00f)
        val ri = rightInner.coerceIn(0.00f, 0.30f)
        val ro = rightOuter.coerceIn(0.70f, 1.00f)
        _config.update {
            it.copy(
                leftStickInnerDeadzone = li,
                leftStickOuterDeadzone = lo,
                rightStickInnerDeadzone = ri,
                rightStickOuterDeadzone = ro
            )
        }
        persist(_config.value)
        logSettingChange(
            "virtualStickDeadzone",
            "L(${(prev.leftStickInnerDeadzone * 100).toInt()}-${(prev.leftStickOuterDeadzone * 100).toInt()}%) R(${(prev.rightStickInnerDeadzone * 100).toInt()}-${(prev.rightStickOuterDeadzone * 100).toInt()}%)",
            "L(${(li * 100).toInt()}-${(lo * 100).toInt()}%) R(${(ri * 100).toInt()}-${(ro * 100).toInt()}%)",
            throttleMs = 400L
        )
    }

    fun updatePhysicalStickDeadzones(
        leftInner: Float = _config.value.physLeftStickInnerDeadzone,
        leftOuter: Float = _config.value.physLeftStickOuterDeadzone,
        rightInner: Float = _config.value.physRightStickInnerDeadzone,
        rightOuter: Float = _config.value.physRightStickOuterDeadzone
    ) {
        val prev = _config.value
        val li = leftInner.coerceIn(0.00f, 0.30f)
        val lo = leftOuter.coerceIn(0.70f, 1.00f)
        val ri = rightInner.coerceIn(0.00f, 0.30f)
        val ro = rightOuter.coerceIn(0.70f, 1.00f)
        _config.update {
            it.copy(
                physLeftStickInnerDeadzone = li,
                physLeftStickOuterDeadzone = lo,
                physRightStickInnerDeadzone = ri,
                physRightStickOuterDeadzone = ro
            )
        }
        persist(_config.value)
        logSettingChange(
            "physStickDeadzone",
            "L(${(prev.physLeftStickInnerDeadzone * 100).toInt()}-${(prev.physLeftStickOuterDeadzone * 100).toInt()}%) R(${(prev.physRightStickInnerDeadzone * 100).toInt()}-${(prev.physRightStickOuterDeadzone * 100).toInt()}%)",
            "L(${(li * 100).toInt()}-${(lo * 100).toInt()}%) R(${(ri * 100).toInt()}-${(ro * 100).toInt()}%)",
            throttleMs = 400L
        )
    }

    fun resetPhysicalStickDeadzones() {
        updatePhysicalStickDeadzones(0.0f, 1.0f, 0.0f, 1.0f)
        AppLogger.info("UI", "Reset physical stick deadzones (0%-100%)")
    }

    fun updateGamepadSensitivity(sensitivity: Float) {
        val old = _config.value.gamepadSensitivity
        val next = sensitivity.coerceIn(0.60f, 1.60f)
        _config.update {
            it.copy(
                gamepadSensitivity = next,
                leftStickSensitivity = next,
                rightStickSensitivity = next
            )
        }
        persist(_config.value)
        logSettingChange("virtualStickSens", "${(old * 100).toInt()}%", "${(next * 100).toInt()}%", throttleMs = 400L)
    }

    fun updateLeftStickSensitivity(sensitivity: Float) {
        val old = _config.value.leftStickSensitivity
        val next = sensitivity.coerceIn(0.60f, 1.60f)
        _config.update { it.copy(leftStickSensitivity = next, gamepadSensitivity = next) }
        persist(_config.value)
        logSettingChange("leftStickSens", "${(old * 100).toInt()}%", "${(next * 100).toInt()}%", throttleMs = 400L)
    }

    fun updateRightStickSensitivity(sensitivity: Float) {
        val old = _config.value.rightStickSensitivity
        val next = sensitivity.coerceIn(0.60f, 1.60f)
        _config.update { it.copy(rightStickSensitivity = next) }
        persist(_config.value)
        logSettingChange("rightStickSens", "${(old * 100).toInt()}%", "${(next * 100).toInt()}%", throttleMs = 400L)
    }

    fun updateLeftStickCurve(curve: GamepadStickCurve) {
        val old = _config.value.leftStickCurve
        _config.update { it.copy(leftStickCurve = curve) }
        persist(_config.value)
        logSettingChange("leftStickCurve", old.name, curve.name)
    }

    fun updateRightStickCurve(curve: GamepadStickCurve) {
        val old = _config.value.rightStickCurve
        _config.update { it.copy(rightStickCurve = curve) }
        persist(_config.value)
        logSettingChange("rightStickCurve", old.name, curve.name)
    }

    fun updateGamepadLayoutPreset(
        preset: GamepadLayoutPreset,
        gameKey: String? = null,
        forPortrait: Boolean = false,
        fingerCount: GamepadFingerCount? = null
    ) {
        val old = _config.value.gamepadLayoutPreset
        val baseGenre = SmartGamepadLayoutCatalog.buildProfileForPreset(preset).genre
        val resolvedFinger = fingerCount ?: getFingerCountForGenre(baseGenre.name)
        val resolvedProfile = SmartGamepadLayoutCatalog.buildProfileForPreset(
            preset = preset,
            fingerCount = resolvedFinger
        )
        val seed = resolvedProfile.toPerGameSeed(forPortrait = forPortrait)
        val normKey = normalizeGameLayoutKey(gameKey)
        val effectiveMode = getEffectiveGamepadLayoutMode(normKey)
        if (effectiveMode == GamepadLayoutMode.AUTO_BY_GAME && normKey.isNotEmpty()) {
            _config.update { it.copy(gamepadLayoutPreset = preset) }
            setPerGameGenreOverride(normKey, resolvedProfile.genre.name)
            // Khi người dùng chủ động chọn mẫu bố cục mới, gỡ bản lưu cũ của game để bố cục mới hiện ngay lập tức
            if (getPerGameLayout(normKey) != null) {
                useGlobalLayoutForGame(normKey)
            }
            logSettingChange("virtualPadPreset($normKey)", old.name, preset.name)
            return
        }
        if (effectiveMode != GamepadLayoutMode.GLOBAL && normKey.isNotEmpty()) {
            _config.update { it.copy(gamepadLayoutPreset = preset) }
            savePerGameLayout(normKey, seed.copy(userEdited = preset != GamepadLayoutPreset.STANDARD))
            logSettingChange("virtualPadPreset($normKey)", old.name, preset.name)
            return
        }
        _config.update {
            it.copy(
                gamepadLayoutPreset = preset,
                gamepadCustomOffsets = seed.offsets,
                gamepadButtonScales = seed.scales,
                gamepadButtonOpacities = seed.opacities,
                gamepadButtonBehaviors = seed.behaviors,
                gamepadCustomButtons = seed.customButtons,
                gamepadHiddenButtons = seed.hiddenButtons,
                gamepadAbxySplitMode = seed.abxySplit,
                gamepadDpadSplitMode = seed.dpadSplit
            )
        }
        persist(_config.value)
        logSettingChange("virtualPadPreset", old.name, preset.name)
    }

    fun updateGamepadHapticLevel(level: GamepadHapticLevel) {
        val old = _config.value.gamepadHapticLevel
        _config.update { it.copy(gamepadHapticLevel = level) }
        persist(_config.value)
        logSettingChange("virtualPadHaptic", old.name, level.name)
    }

    fun updateGameRumbleLevel(level: GamepadHapticLevel) {
        val old = _config.value.gameRumbleLevel
        _config.update { it.copy(gameRumbleLevel = level) }
        persist(_config.value)
        logSettingChange("gameRumble", old.name, level.name)
    }

    fun updateGamepadSprintLockEnabled(enabled: Boolean) {
        val old = _config.value.gamepadSprintLockEnabled
        _config.update { it.copy(gamepadSprintLockEnabled = enabled) }
        persist(_config.value)
        logSettingChange("sprintLock", old, enabled)
    }

    fun updateHudIdleOpacity(opacity: Float) {
        val old = _config.value.hudIdleOpacity
        val next = opacity.coerceIn(0.15f, 0.90f)
        _config.update { it.copy(hudIdleOpacity = next) }
        persist(_config.value)
        logSettingChange("hudIdleOpacity", "${(old * 100).toInt()}%", "${(next * 100).toInt()}%", throttleMs = 400L)
    }

    private fun currentPerGameSeed(cfg: AppConfig = _config.value): PerGameGamepadLayout = PerGameGamepadLayout(
        offsets = cfg.gamepadCustomOffsets,
        scales = cfg.gamepadButtonScales,
        opacities = cfg.gamepadButtonOpacities,
        haptics = cfg.gamepadButtonHaptics,
        behaviors = cfg.gamepadButtonBehaviors,
        customButtons = cfg.gamepadCustomButtons,
        hiddenButtons = cfg.gamepadHiddenButtons,
        abxySplit = cfg.gamepadAbxySplitMode,
        dpadSplit = cfg.gamepadDpadSplitMode
    )

    fun updateGamepadCustomOffsets(offsets: String, gameKey: String? = null) {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (getEffectiveGamepadLayoutMode(normKey) != GamepadLayoutMode.GLOBAL && normKey.isNotEmpty()) {
            val current = getPerGameLayout(normKey) ?: currentPerGameSeed()
            savePerGameLayout(normKey, current.copy(offsets = offsets, userEdited = true))
            logSettingChange("padOffsets($normKey)", current.offsets.length, offsets.length, throttleMs = 600L)
            return
        }
        val old = _config.value.gamepadCustomOffsets
        _config.update { it.copy(gamepadCustomOffsets = offsets) }
        persist(_config.value)
        logSettingChange("padOffsets", "${old.length}c", "${offsets.length}c", throttleMs = 600L)
    }

    fun updateGamepadButtonScales(scales: String, gameKey: String? = null) {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (getEffectiveGamepadLayoutMode(normKey) != GamepadLayoutMode.GLOBAL && normKey.isNotEmpty()) {
            val current = getPerGameLayout(normKey) ?: currentPerGameSeed()
            savePerGameLayout(normKey, current.copy(scales = scales, userEdited = true))
            logSettingChange("padScales($normKey)", current.scales, scales, throttleMs = 500L)
            return
        }
        val old = _config.value.gamepadButtonScales
        _config.update { it.copy(gamepadButtonScales = scales) }
        persist(_config.value)
        logSettingChange("padScales", old, scales, throttleMs = 500L)
    }

    fun updateGamepadButtonOpacities(opacities: String, gameKey: String? = null) {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (getEffectiveGamepadLayoutMode(normKey) != GamepadLayoutMode.GLOBAL && normKey.isNotEmpty()) {
            val current = getPerGameLayout(normKey) ?: currentPerGameSeed()
            savePerGameLayout(normKey, current.copy(opacities = opacities, userEdited = true))
            logSettingChange("padOpacities($normKey)", current.opacities, opacities, throttleMs = 500L)
            return
        }
        val old = _config.value.gamepadButtonOpacities
        _config.update { it.copy(gamepadButtonOpacities = opacities) }
        persist(_config.value)
        logSettingChange("padOpacities", old, opacities, throttleMs = 500L)
    }

    fun updateGamepadButtonHaptics(haptics: String, gameKey: String? = null) {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (getEffectiveGamepadLayoutMode(normKey) != GamepadLayoutMode.GLOBAL && normKey.isNotEmpty()) {
            val current = getPerGameLayout(normKey) ?: currentPerGameSeed()
            savePerGameLayout(normKey, current.copy(haptics = haptics, userEdited = true))
            logSettingChange("padHaptics($normKey)", current.haptics, haptics)
            return
        }
        val old = _config.value.gamepadButtonHaptics
        _config.update { it.copy(gamepadButtonHaptics = haptics) }
        persist(_config.value)
        logSettingChange("padHaptics", old, haptics)
    }

    fun updateGamepadButtonBehaviors(behaviors: String, gameKey: String? = null) {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (getEffectiveGamepadLayoutMode(normKey) != GamepadLayoutMode.GLOBAL && normKey.isNotEmpty()) {
            val current = getPerGameLayout(normKey) ?: currentPerGameSeed()
            savePerGameLayout(normKey, current.copy(behaviors = behaviors, userEdited = true))
            logSettingChange("padBehaviors($normKey)", current.behaviors, behaviors, throttleMs = 500L)
            return
        }
        val old = _config.value.gamepadButtonBehaviors
        _config.update { it.copy(gamepadButtonBehaviors = behaviors) }
        persist(_config.value)
        logSettingChange("padBehaviors", old, behaviors, throttleMs = 500L)
    }

    fun updateGamepadCustomButtons(customButtons: String, gameKey: String? = null) {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (getEffectiveGamepadLayoutMode(normKey) != GamepadLayoutMode.GLOBAL && normKey.isNotEmpty()) {
            val current = getPerGameLayout(normKey) ?: currentPerGameSeed()
            savePerGameLayout(normKey, current.copy(customButtons = customButtons, userEdited = true))
            logSettingChange("padCustomBtns($normKey)", current.customButtons, customButtons)
            return
        }
        val old = _config.value.gamepadCustomButtons
        _config.update { it.copy(gamepadCustomButtons = customButtons) }
        persist(_config.value)
        logSettingChange("padCustomBtns", old, customButtons)
    }

    fun updateGamepadHiddenButtons(hidden: String, gameKey: String? = null) {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (getEffectiveGamepadLayoutMode(normKey) != GamepadLayoutMode.GLOBAL && normKey.isNotEmpty()) {
            val current = getPerGameLayout(normKey) ?: currentPerGameSeed()
            savePerGameLayout(normKey, current.copy(hiddenButtons = hidden, userEdited = true))
            logSettingChange("padHiddenBtns($normKey)", current.hiddenButtons.ifBlank { "none" }, hidden.ifBlank { "none" })
            return
        }
        val old = _config.value.gamepadHiddenButtons
        _config.update { it.copy(gamepadHiddenButtons = hidden) }
        persist(_config.value)
        logSettingChange("padHiddenBtns", old.ifBlank { "none" }, hidden.ifBlank { "none" })
    }

    fun updateGamepadAbxySplitMode(split: Boolean, gameKey: String? = null) {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (getEffectiveGamepadLayoutMode(normKey) != GamepadLayoutMode.GLOBAL && normKey.isNotEmpty()) {
            val current = getPerGameLayout(normKey) ?: currentPerGameSeed()
            savePerGameLayout(normKey, current.copy(abxySplit = split, userEdited = true))
            logSettingChange("abxySplit($normKey)", current.abxySplit, split)
            return
        }
        val old = _config.value.gamepadAbxySplitMode
        _config.update { it.copy(gamepadAbxySplitMode = split) }
        persist(_config.value)
        logSettingChange("abxySplit", old, split)
    }

    fun updateGamepadDpadSplitMode(split: Boolean, gameKey: String? = null) {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (getEffectiveGamepadLayoutMode(normKey) != GamepadLayoutMode.GLOBAL && normKey.isNotEmpty()) {
            val current = getPerGameLayout(normKey) ?: currentPerGameSeed()
            savePerGameLayout(normKey, current.copy(dpadSplit = split, userEdited = true))
            logSettingChange("dpadSplit($normKey)", current.dpadSplit, split)
            return
        }
        val old = _config.value.gamepadDpadSplitMode
        _config.update { it.copy(gamepadDpadSplitMode = split) }
        persist(_config.value)
        logSettingChange("dpadSplit", old, split)
    }

    fun resetGamepadCustomOffsets(gameKey: String? = null) {
        val normKey = normalizeGameLayoutKey(gameKey)
        val effectiveMode = getEffectiveGamepadLayoutMode(normKey)
        if (effectiveMode == GamepadLayoutMode.AUTO_BY_GAME && normKey.isNotEmpty()) {
            useGlobalLayoutForGame(normKey)
            AppLogger.info("UI", "Reset virtual gamepad layout to auto profile (game=$normKey)")
            return
        }
        if (effectiveMode != GamepadLayoutMode.GLOBAL && normKey.isNotEmpty()) {
            savePerGameLayout(normKey, PerGameGamepadLayout())
            AppLogger.info("UI", "Reset virtual gamepad layout (game=$normKey)")
            return
        }
        _config.update {
            it.copy(
                gamepadLayoutPreset = GamepadLayoutPreset.STANDARD,
                gamepadCustomOffsets = "",
                gamepadButtonScales = "",
                gamepadButtonOpacities = "",
                gamepadButtonHaptics = "",
                gamepadButtonBehaviors = "",
                gamepadCustomButtons = "",
                gamepadHiddenButtons = "",
                gamepadAbxySplitMode = true,
                gamepadDpadSplitMode = false
            )
        }
        persist(_config.value)
        AppLogger.info("UI", "Reset virtual gamepad layout (global)")
    }

    fun updateGamepadLayoutMode(mode: GamepadLayoutMode) {
        val old = _config.value.gamepadLayoutMode
        _config.update {
            it.copy(
                gamepadLayoutMode = mode,
                usePerGameGamepadLayout = mode != GamepadLayoutMode.GLOBAL
            )
        }
        persist(_config.value)
        logSettingChange("gamepadLayoutMode", old.name, mode.name)
    }

    fun updateUsePerGameGamepadLayout(enabled: Boolean) {
        updateGamepadLayoutMode(if (enabled) GamepadLayoutMode.PER_GAME else GamepadLayoutMode.GLOBAL)
    }

    fun seedPerGameLayoutIfMissing(gameKey: String?, seed: PerGameGamepadLayout) {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (normKey.isEmpty() || getEffectiveGamepadLayoutMode(normKey) == GamepadLayoutMode.GLOBAL) return
        if (getPerGameLayout(normKey) == null) {
            savePerGameLayout(normKey, seed)
        }
    }

    internal fun parseFlatStringMapJson(rawJson: String): MutableMap<String, String> {
        val out = LinkedHashMap<String, String>()
        if (rawJson.isBlank()) return out
        return try {
            val reader = com.squareup.moshi.JsonReader.of(okio.Buffer().writeUtf8(rawJson))
            reader.beginObject()
            while (reader.hasNext()) {
                val k = reader.nextName()
                if (reader.peek() == com.squareup.moshi.JsonReader.Token.STRING) {
                    out[k] = reader.nextString()
                } else {
                    reader.skipValue()
                }
            }
            reader.endObject()
            out
        } catch (_: Exception) {
            out
        }
    }

    internal fun serializeFlatStringMapJson(map: Map<String, String>): String {
        val buffer = okio.Buffer()
        val writer = com.squareup.moshi.JsonWriter.of(buffer)
        writer.beginObject()
        for ((k, v) in map) {
            writer.name(k).value(v)
        }
        writer.endObject()
        writer.flush()
        return buffer.readUtf8()
    }

    fun getPerGameLayoutMode(
        gameKey: String?,
        cfg: AppConfig = _config.value
    ): GamepadLayoutMode? {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (normKey.isEmpty() || cfg.gamepadPerGameLayoutModesJson.isBlank()) return null
        return try {
            val raw = parseFlatStringMapJson(cfg.gamepadPerGameLayoutModesJson)[normKey]?.trim().orEmpty()
            if (raw.isEmpty()) null else GamepadLayoutMode.valueOf(raw)
        } catch (_: Exception) {
            null
        }
    }

    fun getEffectiveGamepadLayoutMode(
        gameKey: String?,
        cfg: AppConfig = _config.value
    ): GamepadLayoutMode {
        return getPerGameLayoutMode(gameKey, cfg) ?: cfg.gamepadLayoutMode
    }

    fun setPerGameLayoutMode(gameKey: String?, mode: GamepadLayoutMode) {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (normKey.isEmpty()) {
            updateGamepadLayoutMode(mode)
            return
        }
        try {
            val map = parseFlatStringMapJson(_config.value.gamepadPerGameLayoutModesJson)
            map[normKey] = mode.name
            val nextJson = serializeFlatStringMapJson(map)
            _config.update { it.copy(gamepadPerGameLayoutModesJson = nextJson) }
            persist(_config.value)
            AppLogger.info("UI", "Gamepad per-game layout mode ($normKey) -> ${mode.name}")
        } catch (e: Exception) {
            AppLogger.error("UI", "Save per-game layout mode err ($normKey): ${AppLogger.shortThrowable(e)}")
        }
    }

    fun getPerGameGenreSizeTier(
        gameKey: String?,
        cfg: AppConfig = _config.value
    ): GamepadGenreSizeTier? {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (normKey.isEmpty() || cfg.gamepadPerGameSizeTiersJson.isBlank()) return null
        return try {
            val raw = parseFlatStringMapJson(cfg.gamepadPerGameSizeTiersJson)[normKey]?.trim().orEmpty()
            if (raw.isEmpty()) null else GamepadGenreSizeTier.fromNameOrDefault(raw)
        } catch (_: Exception) {
            null
        }
    }

    fun getEffectiveGamepadGenreSizeTier(
        gameKey: String?,
        cfg: AppConfig = _config.value
    ): GamepadGenreSizeTier {
        return getPerGameGenreSizeTier(gameKey, cfg) ?: cfg.gamepadGenreSizeTier
    }

    fun setPerGameGenreSizeTier(gameKey: String?, tier: GamepadGenreSizeTier) {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (normKey.isEmpty()) {
            updateGamepadGenreSizeTier(tier)
            return
        }
        try {
            val map = parseFlatStringMapJson(_config.value.gamepadPerGameSizeTiersJson)
            map[normKey] = tier.name
            val nextJson = serializeFlatStringMapJson(map)
            _config.update { it.copy(gamepadPerGameSizeTiersJson = nextJson) }
            persist(_config.value)
            AppLogger.info("UI", "Gamepad per-game size tier ($normKey) -> ${tier.name}")
        } catch (e: Exception) {
            AppLogger.error("UI", "Save per-game size tier err ($normKey): ${AppLogger.shortThrowable(e)}")
        }
    }

    fun normalizeGameLayoutKey(rawKey: String?): String {
        if (rawKey.isNullOrBlank()) return ""
        val trimmed = rawKey.trim().lowercase(Locale.ROOT)
        if (trimmed == "generic" || trimmed == "xbox cloud game" || trimmed == "xbox game") return ""
        return trimmed.replace(Regex("[^a-z0-9_-]"), "_").trim('_').take(64)
    }

    fun getPerGameLayout(gameKey: String?, cfg: AppConfig = _config.value): PerGameGamepadLayout? {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (normKey.isEmpty() || cfg.perGameLayoutsJson.isBlank()) return null
        return try {
            val root = org.json.JSONObject(cfg.perGameLayoutsJson)
            val obj = root.optJSONObject(normKey) ?: return null
            PerGameGamepadLayout(
                offsets = obj.optString("offsets", ""),
                scales = obj.optString("scales", ""),
                opacities = obj.optString("opacities", ""),
                haptics = obj.optString("haptics", ""),
                behaviors = obj.optString("behaviors", ""),
                customButtons = obj.optString("customButtons", ""),
                hiddenButtons = obj.optString("hidden", ""),
                abxySplit = obj.optBoolean("abxySplit", false),
                dpadSplit = obj.optBoolean("dpadSplit", false),
                userEdited = obj.optBoolean("userEdited", true)
            )
        } catch (e: Exception) {
            AppLogger.error("UI", "Load per-game layout err ($normKey): ${AppLogger.shortThrowable(e)}")
            null
        }
    }

    fun savePerGameLayout(gameKey: String, layout: PerGameGamepadLayout) {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (normKey.isEmpty()) return
        try {
            val root = try {
                org.json.JSONObject(_config.value.perGameLayoutsJson)
            } catch (_: Exception) {
                org.json.JSONObject()
            }
            val obj = org.json.JSONObject().apply {
                put("offsets", layout.offsets)
                put("scales", layout.scales)
                put("opacities", layout.opacities)
                put("haptics", layout.haptics)
                put("behaviors", layout.behaviors)
                put("customButtons", layout.customButtons)
                put("hidden", layout.hiddenButtons)
                put("abxySplit", layout.abxySplit)
                put("dpadSplit", layout.dpadSplit)
                put("userEdited", layout.userEdited)
            }
            root.put(normKey, obj)
            val nextJson = root.toString()
            _config.update { it.copy(perGameLayoutsJson = nextJson) }
            persist(_config.value)
        } catch (e: Exception) {
            AppLogger.error("UI", "Save per-game layout err ($normKey): ${AppLogger.shortThrowable(e)}")
        }
    }

    fun useGlobalLayoutForGame(gameKey: String?) {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (normKey.isEmpty()) return
        try {
            val root = org.json.JSONObject(_config.value.perGameLayoutsJson)
            if (root.has(normKey)) {
                root.remove(normKey)
                val nextJson = root.toString()
                _config.update { it.copy(perGameLayoutsJson = nextJson) }
                persist(_config.value)
                AppLogger.info("UI", "Game $normKey -> global gamepad layout")
            }
        } catch (e: Exception) {
            AppLogger.error("UI", "Delete per-game layout err ($normKey): ${AppLogger.shortThrowable(e)}")
        }
    }

    fun resetAllPerGameLayouts() {
        _config.update {
            it.copy(
                perGameLayoutsJson = "{}",
                gamepadPerGameLayoutModesJson = "{}",
                gamepadPerGameSizeTiersJson = "{}"
            )
        }
        persist(_config.value)
        AppLogger.info("UI", "Cleared all per-game gamepad layouts, modes, and size tiers")
    }

    fun getFingerCountForGenre(
        genreName: String,
        cfg: AppConfig = _config.value
    ): GamepadFingerCount? {
        val key = genreName.trim().uppercase(Locale.ROOT)
        if (key.isEmpty() || cfg.gamepadGenreFingerCountsJson.isBlank()) return null
        return try {
            val root = org.json.JSONObject(cfg.gamepadGenreFingerCountsJson)
            if (!root.has(key)) return null
            val raw = root.optInt(key, -1)
            if (raw in 2..5) GamepadFingerCount.fromFingers(raw) else null
        } catch (_: Exception) {
            null
        }
    }

    fun setFingerCountForGenre(genreName: String, fingers: GamepadFingerCount) {
        val key = genreName.trim().uppercase(Locale.ROOT)
        if (key.isEmpty()) return
        try {
            val root = try {
                org.json.JSONObject(_config.value.gamepadGenreFingerCountsJson)
            } catch (_: Exception) {
                org.json.JSONObject()
            }
            root.put(key, fingers.fingers)
            val nextJson = root.toString()
            _config.update { it.copy(gamepadGenreFingerCountsJson = nextJson) }
            persist(_config.value)
            AppLogger.info("UI", "Gamepad finger count for genre $key -> ${fingers.fingers}")
        } catch (e: Exception) {
            AppLogger.error("UI", "Save genre finger count err ($key): ${AppLogger.shortThrowable(e)}")
        }
    }

    fun getPerGameFingerCount(
        gameKey: String?,
        cfg: AppConfig = _config.value
    ): GamepadFingerCount? {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (normKey.isEmpty() || cfg.gamepadPerGameFingerCountsJson.isBlank()) return null
        return try {
            val root = org.json.JSONObject(cfg.gamepadPerGameFingerCountsJson)
            if (!root.has(normKey)) return null
            val raw = root.optInt(normKey, -1)
            if (raw in 2..5) GamepadFingerCount.fromFingers(raw) else null
        } catch (_: Exception) {
            null
        }
    }

    fun setPerGameFingerCount(gameKey: String?, fingers: GamepadFingerCount?) {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (normKey.isEmpty()) return
        try {
            val root = try {
                org.json.JSONObject(_config.value.gamepadPerGameFingerCountsJson)
            } catch (_: Exception) {
                org.json.JSONObject()
            }
            if (fingers == null) {
                if (!root.has(normKey)) return
                root.remove(normKey)
            } else {
                root.put(normKey, fingers.fingers)
            }
            val nextJson = root.toString()
            _config.update { it.copy(gamepadPerGameFingerCountsJson = nextJson) }
            persist(_config.value)
            AppLogger.info("UI", "Gamepad per-game finger count ($normKey) -> ${fingers?.fingers ?: "genre_default"}")
        } catch (e: Exception) {
            AppLogger.error("UI", "Save per-game finger count err ($normKey): ${AppLogger.shortThrowable(e)}")
        }
    }

    fun getPerGameGenreOverride(
        gameKey: String?,
        cfg: AppConfig = _config.value
    ): String? {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (normKey.isEmpty() || cfg.gamepadPerGameGenresJson.isBlank()) return null
        return try {
            val root = org.json.JSONObject(cfg.gamepadPerGameGenresJson)
            val raw = root.optString(normKey, "").trim().uppercase(Locale.ROOT)
            raw.ifEmpty { null }
        } catch (_: Exception) {
            null
        }
    }

    fun setPerGameGenreOverride(gameKey: String?, genreName: String?) {
        val normKey = normalizeGameLayoutKey(gameKey)
        if (normKey.isEmpty()) return
        try {
            val root = try {
                org.json.JSONObject(_config.value.gamepadPerGameGenresJson)
            } catch (_: Exception) {
                org.json.JSONObject()
            }
            val cleanGenre = genreName?.trim()?.uppercase(Locale.ROOT).orEmpty()
            if (cleanGenre.isEmpty()) {
                if (!root.has(normKey)) return
                root.remove(normKey)
            } else {
                root.put(normKey, cleanGenre)
            }
            val nextJson = root.toString()
            _config.update { it.copy(gamepadPerGameGenresJson = nextJson) }
            persist(_config.value)
            AppLogger.info("UI", "Gamepad per-game genre ($normKey) -> ${cleanGenre.ifEmpty { "auto" }}")
        } catch (e: Exception) {
            AppLogger.error("UI", "Save per-game genre err ($normKey): ${AppLogger.shortThrowable(e)}")
        }
    }

    const val PHYS_STICK_L_UP = 17
    const val PHYS_STICK_L_DOWN = 18
    const val PHYS_STICK_L_LEFT = 19
    const val PHYS_STICK_L_RIGHT = 20
    const val PHYS_STICK_R_UP = 21
    const val PHYS_STICK_R_DOWN = 22
    const val PHYS_STICK_R_LEFT = 23
    const val PHYS_STICK_R_RIGHT = 24
    const val PHYS_INPUT_MAX_CODE = 24

    fun parsePhysicalButtonMap(raw: String = _config.value.physicalGamepadButtonMap): Map<Int, Int> {
        if (raw.isBlank()) return emptyMap()
        val map = mutableMapOf<Int, Int>()
        raw.split(",").forEach { pair ->
            val parts = pair.trim().split(":")
            if (parts.size == 2) {
                val src = parts[0].toIntOrNull()
                val dst = parts[1].toIntOrNull()
                if (src != null && dst != null && src in 0..PHYS_INPUT_MAX_CODE && dst in 0..PHYS_INPUT_MAX_CODE && src != dst) {
                    map[src] = dst
                }
            }
        }
        return map
    }

    fun serializePhysicalButtonMap(map: Map<Int, Int>): String {
        return map.entries
            .filter { it.key in 0..PHYS_INPUT_MAX_CODE && it.value in 0..PHYS_INPUT_MAX_CODE && it.key != it.value }
            .sortedBy { it.key }
            .joinToString(",") { "${it.key}:${it.value}" }
    }

    fun updatePhysicalButtonMapping(sourceButton: Int, targetButton: Int) {
        updatePhysicalInputMapping(sourceButton, targetButton, swapWithExisting = false)
    }

    fun updatePhysicalInputMapping(
        sourceCode: Int,
        targetCode: Int,
        swapWithExisting: Boolean = false
    ) {
        if (sourceCode !in 0..PHYS_INPUT_MAX_CODE || targetCode !in 0..PHYS_INPUT_MAX_CODE) return
        val current = parsePhysicalButtonMap().toMutableMap()
        val prevTarget = current[sourceCode] ?: sourceCode
        if (swapWithExisting && targetCode != prevTarget) {
            val existingOwner = (0..PHYS_INPUT_MAX_CODE).firstOrNull { k ->
                k != sourceCode && (current[k] ?: k) == targetCode
            }
            if (sourceCode == targetCode) {
                current.remove(sourceCode)
            } else {
                current[sourceCode] = targetCode
            }
            if (existingOwner != null) {
                if (existingOwner == prevTarget) {
                    current.remove(existingOwner)
                } else {
                    current[existingOwner] = prevTarget
                }
            }
        } else {
            if (sourceCode == targetCode) {
                current.remove(sourceCode)
            } else {
                current[sourceCode] = targetCode
            }
        }
        val serialized = serializePhysicalButtonMap(current)
        _config.update { it.copy(physicalGamepadButtonMap = serialized) }
        persist(_config.value)
        logSettingChange(
            "remapPhys(${getGamepadButtonShortLabel(sourceCode)})",
            getGamepadButtonShortLabel(prevTarget),
            getGamepadButtonShortLabel(targetCode)
        )
    }

    fun isPhysicalAxisInverted(map: Map<Int, Int>, negCode: Int, posCode: Int): Boolean {
        return (map[negCode] ?: negCode) == posCode && (map[posCode] ?: posCode) == negCode
    }

    fun togglePhysicalAxisInvert(negCode: Int, posCode: Int) {
        if (negCode !in 0..PHYS_INPUT_MAX_CODE || posCode !in 0..PHYS_INPUT_MAX_CODE) return
        val current = parsePhysicalButtonMap().toMutableMap()
        val inverted = isPhysicalAxisInverted(current, negCode, posCode)
        if (inverted) {
            current.remove(negCode)
            current.remove(posCode)
        } else {
            current[negCode] = posCode
            current[posCode] = negCode
        }
        val serialized = serializePhysicalButtonMap(current)
        _config.update { it.copy(physicalGamepadButtonMap = serialized) }
        persist(_config.value)
        AppLogger.info(
            "UI",
            "Invert axis (${getGamepadButtonShortLabel(negCode)}<->${getGamepadButtonShortLabel(posCode)}): ${!inverted}"
        )
    }

    fun arePhysicalSticksSwapped(map: Map<Int, Int>): Boolean {
        return (map[PHYS_STICK_L_UP] ?: PHYS_STICK_L_UP) == PHYS_STICK_R_UP &&
            (map[PHYS_STICK_L_DOWN] ?: PHYS_STICK_L_DOWN) == PHYS_STICK_R_DOWN &&
            (map[PHYS_STICK_L_LEFT] ?: PHYS_STICK_L_LEFT) == PHYS_STICK_R_LEFT &&
            (map[PHYS_STICK_L_RIGHT] ?: PHYS_STICK_L_RIGHT) == PHYS_STICK_R_RIGHT &&
            (map[PHYS_STICK_R_UP] ?: PHYS_STICK_R_UP) == PHYS_STICK_L_UP &&
            (map[PHYS_STICK_R_DOWN] ?: PHYS_STICK_R_DOWN) == PHYS_STICK_L_DOWN &&
            (map[PHYS_STICK_R_LEFT] ?: PHYS_STICK_R_LEFT) == PHYS_STICK_L_LEFT &&
            (map[PHYS_STICK_R_RIGHT] ?: PHYS_STICK_R_RIGHT) == PHYS_STICK_L_RIGHT
    }

    fun togglePhysicalSticksSwap() {
        val current = parsePhysicalButtonMap().toMutableMap()
        val swapped = arePhysicalSticksSwapped(current)
        val pairs = listOf(
            PHYS_STICK_L_UP to PHYS_STICK_R_UP,
            PHYS_STICK_L_DOWN to PHYS_STICK_R_DOWN,
            PHYS_STICK_L_LEFT to PHYS_STICK_R_LEFT,
            PHYS_STICK_L_RIGHT to PHYS_STICK_R_RIGHT
        )
        if (swapped) {
            pairs.forEach { (l, r) ->
                current.remove(l)
                current.remove(r)
            }
        } else {
            pairs.forEach { (l, r) ->
                current[l] = r
                current[r] = l
            }
        }
        val serialized = serializePhysicalButtonMap(current)
        _config.update { it.copy(physicalGamepadButtonMap = serialized) }
        persist(_config.value)
        AppLogger.info("UI", "Swap L/R sticks: ${!swapped}")
    }

    fun parseSlotKeyBindings(raw: String = _config.value.physicalCustomKeyMap): Map<Int, List<KeySequenceStep>> {
        return KeySequenceCodec.parseSlotBindings(raw)
    }

    fun parsePhysicalCustomKeyMap(raw: String = _config.value.physicalCustomKeyMap): Map<Int, Int> {
        if (raw.isBlank()) return emptyMap()
        val map = mutableMapOf<Int, Int>()
        KeySequenceCodec.parseSlotBindings(raw).forEach { (slot, steps) ->
            if (steps.size == 1 && KeySequenceCodec.isKeyboardCode(steps[0].code)) {
                map[steps[0].code] = slot
            }
        }
        return map
    }

    fun serializePhysicalCustomKeyMap(map: Map<Int, Int>): String {
        return map.entries
            .filter { it.key > 0 && it.value in 0..PHYS_INPUT_MAX_CODE }
            .sortedBy { it.key }
            .joinToString(",") { "${it.key}:${it.value}" }
    }

    fun updateSlotKeyBinding(
        targetSlot: Int,
        steps: List<KeySequenceStep>,
        replaceConflictSlot: Int? = null
    ) {
        if (targetSlot !in 0..PHYS_INPUT_MAX_CODE) return
        val current = KeySequenceCodec.parseSlotBindings(_config.value.physicalCustomKeyMap).toMutableMap()
        if (replaceConflictSlot != null && replaceConflictSlot != targetSlot) {
            current.remove(replaceConflictSlot)
        }
        val normalized = KeySequenceCodec.normalizeSteps(steps.filter { KeySequenceCodec.isValidCode(it.code) })
        if (normalized.isEmpty()) {
            current.remove(targetSlot)
        } else {
            current[targetSlot] = normalized
        }
        val serialized = KeySequenceCodec.serializeSlotBindings(current)
        _config.update { it.copy(physicalCustomKeyMap = serialized) }
        persist(_config.value)
        AppLogger.info(
            "UI",
            "Bind slot ${getGamepadButtonShortLabel(targetSlot)}: ${KeySequenceCodec.formatCompactBadge(normalized) ?: "empty"}"
        )
    }

    fun clearSlotAllBindings(targetSlot: Int) {
        if (targetSlot !in 0..PHYS_INPUT_MAX_CODE) return
        val nextButtonMap = parsePhysicalButtonMap().toMutableMap()
        nextButtonMap.remove(targetSlot)
        val nextKeyBindings = KeySequenceCodec.parseSlotBindings(_config.value.physicalCustomKeyMap).toMutableMap()
        nextKeyBindings.remove(targetSlot)
        _config.update {
            it.copy(
                physicalGamepadButtonMap = serializePhysicalButtonMap(nextButtonMap),
                physicalCustomKeyMap = KeySequenceCodec.serializeSlotBindings(nextKeyBindings)
            )
        }
        persist(_config.value)
        AppLogger.info("UI", "Clear slot binding: ${getGamepadButtonShortLabel(targetSlot)}")
    }

    fun bindPhysicalCustomKey(androidKeyCode: Int, targetSlot: Int) {
        if (androidKeyCode <= 0 || targetSlot !in 0..PHYS_INPUT_MAX_CODE) return
        val current = KeySequenceCodec.parseSlotBindings(_config.value.physicalCustomKeyMap).toMutableMap()
        // Gỡ phím đơn trùng nếu đã gán ở slot khác
        val duplicateSlot = current.entries.firstOrNull { (slot, steps) ->
            slot != targetSlot && steps.size == 1 && steps[0].code == androidKeyCode
        }?.key
        if (duplicateSlot != null) {
            current.remove(duplicateSlot)
        }
        current[targetSlot] = listOf(KeySequenceStep(code = androidKeyCode, delayAfterTenths = 0))
        val serialized = KeySequenceCodec.serializeSlotBindings(current)
        _config.update { it.copy(physicalCustomKeyMap = serialized) }
        persist(_config.value)
        AppLogger.info(
            "UI",
            "Bind key (${getHardwareKeyShortLabel(androidKeyCode)}) -> ${getGamepadButtonShortLabel(targetSlot)}"
        )
    }

    fun clearPhysicalCustomKeysForSlot(targetSlot: Int) {
        val current = KeySequenceCodec.parseSlotBindings(_config.value.physicalCustomKeyMap).toMutableMap()
        val removed = current.remove(targetSlot) != null
        if (!removed) return
        val serialized = KeySequenceCodec.serializeSlotBindings(current)
        _config.update { it.copy(physicalCustomKeyMap = serialized) }
        persist(_config.value)
    }

    fun getHardwareKeyShortLabel(androidKeyCode: Int): String = when (androidKeyCode) {
        android.view.KeyEvent.KEYCODE_SPACE -> "SPC"
        android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER -> "ENT"
        android.view.KeyEvent.KEYCODE_TAB -> "TAB"
        android.view.KeyEvent.KEYCODE_SHIFT_LEFT -> "LSH"
        android.view.KeyEvent.KEYCODE_SHIFT_RIGHT -> "RSH"
        android.view.KeyEvent.KEYCODE_CTRL_LEFT -> "LCT"
        android.view.KeyEvent.KEYCODE_CTRL_RIGHT -> "RCT"
        android.view.KeyEvent.KEYCODE_ALT_LEFT -> "LAL"
        android.view.KeyEvent.KEYCODE_ALT_RIGHT -> "RAL"
        android.view.KeyEvent.KEYCODE_VOLUME_UP -> "VOL+"
        android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> "VOL-"
        android.view.KeyEvent.KEYCODE_DEL -> "BSP"
        android.view.KeyEvent.KEYCODE_FORWARD_DEL -> "DEL"
        android.view.KeyEvent.KEYCODE_DPAD_CENTER -> "OK"
        android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "PLAY"
        android.view.KeyEvent.KEYCODE_CHANNEL_UP -> "CH+"
        android.view.KeyEvent.KEYCODE_CHANNEL_DOWN -> "CH-"
        in android.view.KeyEvent.KEYCODE_A..android.view.KeyEvent.KEYCODE_Z -> {
            ('A'.code + (androidKeyCode - android.view.KeyEvent.KEYCODE_A)).toChar().toString()
        }
        in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 -> {
            ('0'.code + (androidKeyCode - android.view.KeyEvent.KEYCODE_0)).toChar().toString()
        }
        in android.view.KeyEvent.KEYCODE_F1..android.view.KeyEvent.KEYCODE_F12 -> {
            "F${androidKeyCode - android.view.KeyEvent.KEYCODE_F1 + 1}"
        }
        else -> {
            val rawName = runCatching { android.view.KeyEvent.keyCodeToString(androidKeyCode) }
                .getOrNull()
                ?.removePrefix("KEYCODE_")
                ?.removePrefix("BUTTON_")
                ?.replace("_", "")
                ?.take(5)
                .orEmpty()
            rawName.ifBlank { "K$androidKeyCode" }
        }
    }

    fun resetPhysicalButtonMap() {
        _config.update { it.copy(physicalGamepadButtonMap = "", physicalCustomKeyMap = "") }
        persist(_config.value)
        AppLogger.info("UI", "Reset physical gamepad & key bindings")
    }

    fun updateControllerShortcutsEnabled(enabled: Boolean) {
        val old = _config.value.controllerShortcutsEnabled
        _config.update { it.copy(controllerShortcutsEnabled = enabled) }
        persist(_config.value)
        logSettingChange("controllerShortcuts", old, enabled)
    }

    fun updateControllerShortcutButtons(
        toggleStatsBtn: Int = _config.value.shortcutToggleStatsButton,
        toggleVirtualPadBtn: Int = _config.value.shortcutToggleVirtualPadButton,
        toggleRecordingBtn: Int = _config.value.shortcutToggleRecordingButton
    ) {
        val prev = _config.value
        val sStats = toggleStatsBtn.coerceIn(-1, 16)
        val sPad = toggleVirtualPadBtn.coerceIn(-1, 16)
        val sRec = toggleRecordingBtn.coerceIn(-1, 16)
        _config.update {
            it.copy(
                shortcutToggleStatsButton = sStats,
                shortcutToggleVirtualPadButton = sPad,
                shortcutToggleRecordingButton = sRec
            )
        }
        persist(_config.value)
        logSettingChange(
            "controllerShortcutKeys",
            "Stats=${prev.shortcutToggleStatsButton},Pad=${prev.shortcutToggleVirtualPadButton},Rec=${prev.shortcutToggleRecordingButton}",
            "Stats=$sStats,Pad=$sPad,Rec=$sRec"
        )
    }

    val STANDARD_GAMEPAD_BUTTONS: List<Triple<Int, String, String>> = listOf(
        Triple(0, "A", "A (Cross)"),
        Triple(1, "B", "B (Circle)"),
        Triple(2, "X", "X (Square)"),
        Triple(3, "Y", "Y (Triangle)"),
        Triple(4, "LB", "LB (L1)"),
        Triple(5, "RB", "RB (R1)"),
        Triple(6, "LT", "LT (L2)"),
        Triple(7, "RT", "RT (R2)"),
        Triple(8, "View", "View (Back)"),
        Triple(9, "Menu", "Menu (Start)"),
        Triple(10, "L3", "L3 (Left Stick)"),
        Triple(11, "R3", "R3 (Right Stick)"),
        Triple(12, "D-Up", "D-Pad Up"),
        Triple(13, "D-Down", "D-Pad Down"),
        Triple(14, "D-Left", "D-Pad Left"),
        Triple(15, "D-Right", "D-Pad Right"),
        Triple(16, "Nexus", "Xbox Guide")
    )

    val PHYSICAL_GAMEPAD_STICK_DIRECTIONS: List<Triple<Int, String, String>> = listOf(
        Triple(PHYS_STICK_L_UP, "L↑", "Left Stick Up"),
        Triple(PHYS_STICK_L_DOWN, "L↓", "Left Stick Down"),
        Triple(PHYS_STICK_L_LEFT, "L←", "Left Stick Left"),
        Triple(PHYS_STICK_L_RIGHT, "L→", "Left Stick Right"),
        Triple(PHYS_STICK_R_UP, "R↑", "Right Stick Up"),
        Triple(PHYS_STICK_R_DOWN, "R↓", "Right Stick Down"),
        Triple(PHYS_STICK_R_LEFT, "R←", "Right Stick Left"),
        Triple(PHYS_STICK_R_RIGHT, "R→", "Right Stick Right")
    )

    val PHYSICAL_GAMEPAD_ALL_INPUTS: List<Triple<Int, String, String>> =
        STANDARD_GAMEPAD_BUTTONS + PHYSICAL_GAMEPAD_STICK_DIRECTIONS

    fun getGamepadButtonShortLabel(btnIndex: Int): String {
        return PHYSICAL_GAMEPAD_ALL_INPUTS.firstOrNull { it.first == btnIndex }?.second ?: "Btn $btnIndex"
    }

    fun getGamepadButtonLabel(btnIndex: Int, isEn: Boolean): String {
        if (!isEn) {
            return when (btnIndex) {
                PHYS_STICK_L_UP -> "Cần trái Lên (L↑)"
                PHYS_STICK_L_DOWN -> "Cần trái Xuống (L↓)"
                PHYS_STICK_L_LEFT -> "Cần trái Trái (L←)"
                PHYS_STICK_L_RIGHT -> "Cần trái Phải (L→)"
                PHYS_STICK_R_UP -> "Cần phải Lên (R↑)"
                PHYS_STICK_R_DOWN -> "Cần phải Xuống (R↓)"
                PHYS_STICK_R_LEFT -> "Cần phải Trái (R←)"
                PHYS_STICK_R_RIGHT -> "Cần phải Phải (R→)"
                16 -> "Guide (Nút giữa)"
                else -> STANDARD_GAMEPAD_BUTTONS.firstOrNull { it.first == btnIndex }?.third ?: "Nút $btnIndex"
            }
        }
        return PHYSICAL_GAMEPAD_ALL_INPUTS.firstOrNull { it.first == btnIndex }?.third ?: "Button $btnIndex"
    }

    fun updateLeftStickInnerDeadzone(value: Float) {
        updateVirtualStickDeadzones(leftInner = value)
    }

    fun updateLeftStickOuterDeadzone(value: Float) {
        updateVirtualStickDeadzones(leftOuter = value)
    }

    fun updateRightStickInnerDeadzone(value: Float) {
        updateVirtualStickDeadzones(rightInner = value)
    }

    fun updateRightStickOuterDeadzone(value: Float) {
        updateVirtualStickDeadzones(rightOuter = value)
    }

    fun resetVirtualStickDeadzones() {
        updateVirtualStickDeadzones(0.08f, 0.95f, 0.08f, 0.95f)
        AppLogger.info("UI", "Reset virtual stick deadzones (8%-95%)")
    }

    fun updatePhysLeftStickInnerDeadzone(value: Float) {
        updatePhysicalStickDeadzones(leftInner = value)
    }

    fun updatePhysLeftStickOuterDeadzone(value: Float) {
        updatePhysicalStickDeadzones(leftOuter = value)
    }

    fun updatePhysRightStickInnerDeadzone(value: Float) {
        updatePhysicalStickDeadzones(rightInner = value)
    }

    fun updatePhysRightStickOuterDeadzone(value: Float) {
        updatePhysicalStickDeadzones(rightOuter = value)
    }

    fun parseAllPerGameLayouts(rawJson: String = _config.value.perGameLayoutsJson): Map<String, PerGameGamepadLayout> {
        if (rawJson.isBlank()) return emptyMap()
        val result = mutableMapOf<String, PerGameGamepadLayout>()
        try {
            val root = org.json.JSONObject(rawJson)
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val obj = root.optJSONObject(k) ?: continue
                result[k] = PerGameGamepadLayout(
                    offsets = obj.optString("offsets", ""),
                    scales = obj.optString("scales", ""),
                    opacities = obj.optString("opacities", ""),
                    haptics = obj.optString("haptics", ""),
                    behaviors = obj.optString("behaviors", ""),
                    customButtons = obj.optString("customButtons", ""),
                    hiddenButtons = obj.optString("hidden", ""),
                    abxySplit = obj.optBoolean("abxySplit", false),
                    dpadSplit = obj.optBoolean("dpadSplit", false),
                    userEdited = obj.optBoolean("userEdited", true)
                )
            }
        } catch (e: Exception) {
            AppLogger.error("UI", "List per-game layouts err: ${AppLogger.shortThrowable(e)}")
        }
        return result
    }

    fun clearAllPerGameLayouts() {
        resetAllPerGameLayouts()
    }

    fun updatePhysicalGamepadSingleButtonMap(sourceButton: Int, targetButton: Int) {
        updatePhysicalButtonMapping(sourceButton, targetButton)
    }

    fun resetPhysicalGamepadButtonMap() {
        resetPhysicalButtonMap()
    }

    fun updateShortcutToggleStatsButton(btnIdx: Int) {
        updateControllerShortcutButtons(toggleStatsBtn = btnIdx)
    }

    fun updateShortcutToggleVirtualPadButton(btnIdx: Int) {
        updateControllerShortcutButtons(toggleVirtualPadBtn = btnIdx)
    }

    fun updateShortcutToggleRecordingButton(btnIdx: Int) {
        updateControllerShortcutButtons(toggleRecordingBtn = btnIdx)
    }

    fun resetControllerShortcuts() {
        _config.update {
            it.copy(
                controllerShortcutsEnabled = true,
                shortcutToggleStatsButton = 3, // Y
                shortcutToggleVirtualPadButton = 1, // B
                shortcutToggleRecordingButton = 5 // RB
            )
        }
        persist(_config.value)
        AppLogger.info("UI", "Reset controller shortcuts (View+Y/B/RB)")
    }

    fun updateStreamRenderScale(scale: StreamRenderScale) {
        val old = _config.value.streamRenderScale
        _config.update { it.copy(streamRenderScale = scale) }
        persist(_config.value)
        logSettingChange("renderScale", old.name, scale.name)
    }

    fun updateStreamFpsCap(cap: StreamFpsCap) {
        val old = _config.value.streamFpsCap
        _config.update { it.copy(streamFpsCap = cap) }
        persist(_config.value)
        logSettingChange("fpsCap", "${old.fps}fps", "${cap.fps}fps")
    }

    fun updateGpuLoadReductionEnabled(enabled: Boolean) {
        val old = _config.value.gpuLoadReductionEnabled
        _config.update { it.copy(gpuLoadReductionEnabled = enabled) }
        persist(_config.value)
        logSettingChange("gpuOffload", old, enabled)
    }

    fun updateScreenRecordQuality(quality: ScreenRecordQuality) {
        val old = _config.value.screenRecordQuality
        _config.update { it.copy(screenRecordQuality = quality) }
        persist(_config.value)
        logSettingChange("recordQuality", old.name, quality.name)
    }

    fun updateRecordingCaptureEngine(engine: RecordingCaptureEngine) {
        val old = _config.value.recordingCaptureEngine
        _config.update { it.copy(recordingCaptureEngine = engine) }
        persist(_config.value)
        logSettingChange("captureEngine", old.name, engine.name)
    }

    fun updateRecordingStreamAspect(aspect: RecordingStreamAspect) {
        val old = _config.value.recordingStreamAspect
        _config.update { it.copy(recordingStreamAspect = aspect) }
        persist(_config.value)
        logSettingChange("recordAspect", old.name, aspect.name)
    }

    fun updateVideoContrast(contrast: Int) {
        val old = _config.value.videoContrast
        val next = contrast.coerceIn(80, 140)
        _config.update { it.copy(videoContrast = next) }
        persist(_config.value)
        logSettingChange("videoContrast", "${old}%", "${next}%", throttleMs = 400L)
    }

    fun updateVideoSaturation(saturation: Int) {
        val old = _config.value.videoSaturation
        val next = saturation.coerceIn(80, 150)
        _config.update { it.copy(videoSaturation = next) }
        persist(_config.value)
        logSettingChange("videoSaturation", "${old}%", "${next}%", throttleMs = 400L)
    }

    fun updateVideoBrightness(brightness: Int) {
        val old = _config.value.videoBrightness
        val next = brightness.coerceIn(80, 130)
        _config.update { it.copy(videoBrightness = next) }
        persist(_config.value)
        logSettingChange("videoBrightness", "${old}%", "${next}%", throttleMs = 400L)
    }

    fun resetVideoDisplayDefaults() {
        _config.update {
            it.copy(
                videoContrast = 100,
                videoSaturation = 100,
                videoBrightness = 100
            )
        }
        persist(_config.value)
        AppLogger.info("UI", "Reset video color & brightness (100%)")
    }

    fun updateAutoCheckUpdatesOnLaunch(enabled: Boolean) {
        val old = _config.value.autoCheckUpdatesOnLaunch
        _config.update { it.copy(autoCheckUpdatesOnLaunch = enabled) }
        persist(_config.value)
        logSettingChange("autoCheckUpdates", old, enabled)
    }

    fun updateEnableGlobalpingProbe(enabled: Boolean) {
        val old = _config.value.enableGlobalpingProbe
        _config.update { it.copy(enableGlobalpingProbe = enabled) }
        persist(_config.value)
        logSettingChange("globalpingProbe", old, enabled)
    }

    fun updateHideUnreachableDynamicServers(hide: Boolean) {
        val old = _config.value.hideUnreachableDynamicServers
        _config.update { it.copy(hideUnreachableDynamicServers = hide) }
        persist(_config.value)
        logSettingChange("hideUnreachableServers", old, hide)
    }

    fun updateEnableGeoIpHttpsFallback(enabled: Boolean) {
        val old = _config.value.enableGeoIpHttpsFallback
        _config.update { it.copy(enableGeoIpHttpsFallback = enabled) }
        persist(_config.value)
        logSettingChange("remoteGeoIpFallback", old, enabled)
    }

    fun updateAllowDbIpCellularDownload(allowed: Boolean) {
        val old = _config.value.allowDbIpCellularDownload
        _config.update { it.copy(allowDbIpCellularDownload = allowed) }
        persist(_config.value)
        logSettingChange("cellularGeoDbDownload", old, allowed)
    }

    fun updateAllowCellularLiveProxySync(allowed: Boolean) {
        val old = _config.value.allowCellularLiveProxySync
        _config.update { it.copy(allowCellularLiveProxySync = allowed) }
        persist(_config.value)
        logSettingChange("cellularServerSync", old, allowed)
    }

    /**
     * Chỉ khôi phục mặc định các cài đặt nằm trong mục "Nâng cao".
     * KHÔNG xóa phiên đăng nhập Xbox, lịch sử phiên, danh sách game, điều khoản hay các cài đặt Cơ bản.
     */
    fun resetAdvancedSettingsOnly() {
        _config.update { current ->
            current.copy(
                videoContrast = 100,
                videoSaturation = 100,
                videoBrightness = 100,
                lowEndDeviceMode = false,
                gpuLoadReductionEnabled = true,
                streamRenderScale = current.cellularMode.autoRenderScale,
                leftStickInnerDeadzone = 0.08f,
                leftStickOuterDeadzone = 0.95f,
                rightStickInnerDeadzone = 0.08f,
                rightStickOuterDeadzone = 0.95f,
                physLeftStickInnerDeadzone = 0.0f,
                physLeftStickOuterDeadzone = 1.0f,
                physRightStickInnerDeadzone = 0.0f,
                physRightStickOuterDeadzone = 1.0f,
                gamepadLayoutPreset = GamepadLayoutPreset.STANDARD,
                physicalGamepadButtonMap = "",
                physicalCustomKeyMap = "",
                controllerShortcutsEnabled = true,
                shortcutToggleStatsButton = 3, // Y
                shortcutToggleVirtualPadButton = 1, // B
                shortcutToggleRecordingButton = 5, // RB
                bilingualMode = false,
                useSystemLanguage = true,
                customLocale = "en-US",
                autoBypassDelaySeconds = 2,
                allowCellularLiveProxySync = false,
                enableGlobalpingProbe = false,
                enableGeoIpHttpsFallback = true,
                allowDbIpCellularDownload = false,
                appUiMode = AppUiMode.AUTO,
                detailedLoggingEnabled = true,
                transitionSoundEnabled = true
            )
        }
        AppLogger.setDetailedLoggingEnabled(true)
        persist(_config.value)
        AppLogger.info(
            "RESET",
            "Reset all Advanced settings (mode=${_config.value.xboxWebUiMode.name} mkt=${_config.value.getEffectiveLocale()})"
        )
    }

    fun updateDetailedLoggingEnabled(enabled: Boolean) {
        val old = _config.value.detailedLoggingEnabled
        _config.update { it.copy(detailedLoggingEnabled = enabled) }
        AppLogger.setDetailedLoggingEnabled(enabled)
        persist(_config.value)
        logSettingChange("detailedLogging", old, enabled)
    }

    fun updateTransitionSoundEnabled(enabled: Boolean) {
        val old = _config.value.transitionSoundEnabled
        _config.update { it.copy(transitionSoundEnabled = enabled) }
        persist(_config.value)
        logSettingChange("transitionSound", old, enabled)
    }

    fun updateGyroEnabled(enabled: Boolean) {
        val old = _config.value.gyroEnabled
        _config.update { it.copy(gyroEnabled = enabled) }
        persist(_config.value)
        logSettingChange("gyroAim", old, enabled)
    }

    fun updateGyroMode(mode: GyroControlMode) {
        val old = _config.value.gyroMode
        _config.update { it.copy(gyroMode = mode) }
        persist(_config.value)
        logSettingChange("gyroAimMode", old.name, mode.name)
    }

    fun updateGyroSensitivityX(sens: Float) {
        val next = sens.coerceIn(0.10f, 3.00f)
        _config.update { it.copy(gyroSensitivityX = next) }
        persist(_config.value)
    }

    fun updateGyroSensitivityY(sens: Float) {
        val next = sens.coerceIn(0.10f, 3.00f)
        _config.update { it.copy(gyroSensitivityY = next) }
        persist(_config.value)
    }

    fun updateGyroDeadzone(dz: Float) {
        val next = dz.coerceIn(0.00f, 0.20f)
        _config.update { it.copy(gyroDeadzone = next) }
        persist(_config.value)
    }

    fun updateGyroInvertX(invert: Boolean) {
        _config.update { it.copy(gyroInvertX = invert) }
        persist(_config.value)
    }

    fun updateGyroInvertY(invert: Boolean) {
        _config.update { it.copy(gyroInvertY = invert) }
        persist(_config.value)
    }

    fun updateGyroHoldLtOnly(ltOnly: Boolean) {
        _config.update { it.copy(gyroHoldLtOnly = ltOnly) }
        persist(_config.value)
    }

    fun resetGyroDefaults() {
        _config.update {
            it.copy(
                gyroMode = GyroControlMode.AIM_RIGHT_STICK,
                gyroSensitivityX = 1.0f,
                gyroSensitivityY = 1.0f,
                gyroDeadzone = 0.03f,
                gyroInvertX = false,
                gyroInvertY = false,
                gyroHoldLtOnly = false
            )
        }
        persist(_config.value)
    }
}
