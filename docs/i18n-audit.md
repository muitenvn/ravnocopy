# Kiểm kê độ đầy đủ đa ngôn ngữ (12 ngôn ngữ) — Ravno & Ravno Pad

> **Trạng thái:** Chỉ kiểm kê (Giai đoạn I0). Chưa sửa code, chưa ẩn hay xoá bất kỳ ngôn ngữ/file dịch nào.  
> **Phạm vi kiểm tra:** Toàn bộ tài nguyên chuỗi và code UI của app chính (`app/`) và app tay cầm phụ (`pad/`).

---

## 1. Tóm tắt kiến trúc i18n hiện tại (nguyên nhân lệch giữa XML và giao diện thật)

Ứng dụng hiện chứa chuỗi hiển thị ở **4 tầng tách biệt**:

1. **App chính — Android XML (`app/src/main/res/values-*/strings.xml`):** `700` khóa chuỗi cho đủ 12 ngôn ngữ (`values-vi`, `values-en`, `values-es`, `values-pt`, `values-fr`, `values-de`, `values-ja`, `values-ko`, `values-zh`, `values-in`, `values-th`, `values-ru`). Thiếu khóa XML = **0**.
2. **App chính — `config.tr(vi, en)` qua `AppUiTranslator.kt`:** `533` điểm gọi trong Kotlin. `AppUiTranslator` chỉ có từ điển tĩnh `301–320` câu + `12` quy tắc động (`startsWith`/`endsWith`), nên chỉ khớp được **185–192 / 533 (~35%)**; **341–348 điểm gọi còn lại (~65%) rơi về tiếng Anh** với 10 ngôn ngữ ngoài `vi`/`en`.
3. **App chính — nhánh nhị phân `if (isEn)` và `enum.localized*(isEn)`:** `476` nhánh `if (isEn)` + `21` lời gọi `localizedTitle/Short/Desc(isEn)` = **`497` điểm**. Vì `isEnglishUI()` trả về `effectiveLanguageCode() != "vi"`, **100% số điểm này rơi về tiếng Anh** với cả 10 ngôn ngữ ngoài `vi`/`en`. (Ghi chú: chú thích đầu `AppUiTranslator.kt:9-13` từng cố ý giữ `SettingsScreen` song ngữ Việt/Anh, nhưng thực tế `if (isEn)` và `config.tr` chưa có trong từ điển còn lan sang cả `TvSettingsScreen`, `FloatingHud`, `VirtualGamepadPopovers`, `SessionDetailDialog`, `VpnManager`, `AdaptiveQualityManager`...)
4. **Ravno Pad (`pad/src/main/java/com/muitenvn/cloudplay/pad/`):**
   - `PadStrings.kt`: **`127`** hàm dịch đầy đủ cả 12/12 ngôn ngữ (0 thiếu).
   - Gọi inline `PadStrings.tr(lang, vi, en)` **chỉ truyền 2 tham số `vi`/`en`** (bỏ trống 10 ngôn ngữ kia nên mặc định `= en`): **`115`** điểm (`PadControllerSheets.kt`: 79, `PadControllerModels.kt`: 26, `PadMainActivity.kt`: 10). Ngoài ra `PadMainActivity.kt` có 2 chuỗi cứng (`"Ravno Pad"`, `"IP TV (192.168.1.x)"`).

---

## 2. Thống kê độ đầy đủ theo từng ngôn ngữ (12 ngôn ngữ)

> **Quy ước đếm:**
> - **XML (700):** trừ các chuỗi thực sự sót tiếng Anh/Việt (không phạt các từ mượn/quốc tế giống nhau hợp lệ như `RPG`, `FPS`, `PING`, `Auto`, `Global`, `Simulation`, `Controller` trong tiếng Đức, `Guide`/`Saturation` trong tiếng Pháp). Cột `Trùng EN/VI*` ghi riêng tổng số khóa trùng EN/VI (đã lọc từ trung tính hoàn toàn) để reviewer đối chiếu.
> - **App chính (1.730 điểm):** `700` XML + `533` `config.tr` + `497` `if(isEn)`/`localized*(isEn)`.
> - **Ravno Pad (242 điểm):** `127` hàm `PadStrings` + `115` gọi inline `PadStrings.tr(lang, vi, en)`.
> - **Tổng hợp (1.972 điểm):** App chính + Ravno Pad.

| Mã | Ngôn ngữ | XML đã dịch / 700 (Trùng EN/VI*) | `config.tr` khớp / 533 | `if(isEn)` + enum / 497 | App chính (% đủ) | Ravno Pad (% đủ) | Tổng có / 1.972 | Thiếu / rơi EN-VI | **% đầy đủ chung** |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `vi` | Tiếng Việt | 700 (0*) | 533 | 497 | 1.730 (100,0%) | 242 (100,0%) | **1.972** | 0 | **100,0%** |
| `en` | English | 700 (0*) | 533 | 497 | 1.730 (100,0%) | 242 (100,0%) | **1.972** | 0 | **100,0%** |
| `zh` | 中文 | 700 (1*) | 192 | 0 | 892 (51,6%) | 127 (52,5%) | **1.019** | 953 | **51,7%** |
| `ko` | 한국어 | 700 (5*) | 190 | 0 | 890 (51,4%) | 127 (52,5%) | **1.017** | 955 | **51,6%** |
| `ja` | 日本語 | 699 (8*) | 190 | 0 | 889 (51,4%) | 127 (52,5%) | **1.016** | 956 | **51,5%** |
| `es` | Español | 700 (13*) | 187 | 0 | 887 (51,3%) | 127 (52,5%) | **1.014** | 958 | **51,4%** |
| `th` | ไทย | 700 (4*) | 185 | 0 | 885 (51,2%) | 127 (52,5%) | **1.012** | 960 | **51,3%** |
| `ru` | Русский | 700 (4*) | 185 | 0 | 885 (51,2%) | 127 (52,5%) | **1.012** | 960 | **51,3%** |
| `pt` | Português | 699 (18*) | 185 | 0 | 884 (51,1%) | 127 (52,5%) | **1.011** | 961 | **51,3%** |
| `fr` | Français | 696 (31*) | 185 | 0 | 881 (50,9%) | 127 (52,5%) | **1.008** | 964 | **51,1%** |
| `de` | Deutsch | 696 (44*) | 185 | 0 | 881 (50,9%) | 127 (52,5%) | **1.008** | 964 | **51,1%** |
| `id` (`in`) | Bahasa Indonesia | 689 (26*) | 185 | 0 | 874 (50,5%) | 127 (52,5%) | **1.001** | 971 | **50,8%** |

### Ghi chú lỗi sót cụ thể trong `values-*/strings.xml`
- **`values-in` (Indonesian — tệ nhất ở tầng XML):** sót **11 chuỗi** còn nguyên tiếng Anh hoặc trùng tiếng Việt: `keybind_tab_keyboard_mouse` (`"Keyboard & Mouse"`), `keybind_mouse_label` (`"Mouse"`), `vpn_mode_switched_bypass_toast` (`"✓ Mode: Bypass"`), `loading_ctrl_kb_mouse` (`"Keyboard & mouse"`), `gamepad_auto_badge_community` / `gamepad_auto_badge_ai` (`"Per game · %1$s"`), `gamepad_genre_change_btn` (`"Genre"`), `qs_fps_label` (`"Frame rate (FPS)"`), `vpad_pop_reset_single` (`"Reset"`), `log_filter_detail` (`"Detail [D]"`), `tv_lib_tab_games` (`"Game (%1$d)"`).
- **`values-de`:** sót 4 chuỗi tiếng Anh chưa bản địa hoá (`gamepad_genre_narrative` = `"Story"`, `gamepad_genre_change_btn` = `"Genre"`, `tv_set_cat_controls` = `"Controller & Touch"`, `record_aspect_original` = `"Original 16:9"`).
- **`values-fr`:** một số chuỗi ngắn giữ nguyên tiếng Anh/từ đồng dạng (`log_export_all_meta`, `log_export_version_sessions`, `tv_srv_metric_type`, `tv_srv_stability_good`).
- **`values-ja`:** `qs_xbox_web_ui` = `"Xbox Web UI"`.

---

## 3. Các màn hình và module thiếu dịch nhiều nhất (với 10 ngôn ngữ ngoài `vi`/`en`)

| Hạng | Màn hình / Thành phần | File chính | `config.tr` trượt (rơi EN) | `if(isEn)` / `localized*` | Tổng rơi EN | Ghi chú |
|---:|---|---|---:|---:|---:|---|
| 1 | **Cài đặt TV** | `ui/tv/TvSettingsScreen.kt` | 94 | 4 | **98** | Chỉ mới chuyển 51 khóa sang `R.string`, còn 94 `config.tr` chưa có trong `AppUiTranslator`. |
| 2 | **Ravno Pad — Sheet chỉnh tay cầm & cài đặt** | `pad/.../PadControllerSheets.kt` | — | 79 (inline 2 ngữ) | **79** | Toàn bộ sheet tùy chỉnh nút, deadzone, độ rung, hình dạng nút rơi EN. |
| 3 | **Cài đặt — Tay cầm & Hệ thống** | `ui/tabs/SettingsGamepadSystemSections.kt` | 5 | 57 | **62** | Phần lớn viết bằng `if (isEn)` và gọi `enum.localizedTitle(isEn)`. |
| 4 | **Thanh nổi trong game — Thông số & Chất lượng** | `ui/components/FloatingHudTelemetryAndQuality.kt` | 49 | 0 | **49** | `0` khóa `R.string`, `49/51` chuỗi `config.tr` trượt sang tiếng Anh. |
| 5 | **Cấu hình & Enum dùng chung** | `data/AppSettings.kt` | 0 | 43 | **43** | Toàn bộ tiêu đề/mô tả enum (`localizedTitle/Short/Desc(isEn)`) chỉ có VI/EN. |
| 6 | **Hộp thoại Dịch thông minh** | `ui/components/SmartTranslatorDialog.kt` | 0 | 42 | **42** | 100% dùng `if (isEn)`. |
| 7 | **Cài đặt — Mạng & VPN & Ngôn ngữ** | `ui/tabs/SettingsNetworkVpnSections.kt` | 6 | 32 | **38** | Phần lớn `if (isEn)`. |
| 8 | **Popover chỉnh nút tay cầm ảo** | `ui/components/VirtualGamepadPopovers.kt` | 37 | 0 | **37** | Có 78 `R.string` nhưng vẫn còn 37 `config.tr` trượt. |
| 9 | **Trạng thái & thông báo VPN** | `vpn/VpnManager.kt` | 0 | 37 | **37** | Thông báo kết nối/lỗi/tự chọn máy chủ rơi EN. |
| 10 | **Thanh nổi trong game — Điều khiển nhanh** | `ui/components/FloatingHudQuickControls.kt` | 36 | 0 | **36** | 36/54 chuỗi `config.tr` trượt sang EN. |
| 11 | **Phân tích giật lag phiên chơi** | `ui/tabs/SessionLagAnalyzer.kt` | 0 | 35 | **35** | 100% `if (isEn)`. |
| 12 | **Tự động điều chỉnh chất lượng** | `cloudplay/AdaptiveQualityManager.kt` | 0 | 30 | **30** | Thông báo đổi chất lượng theo mạng rơi EN. |
| 13 | **Cài đặt chính (khung & nhóm)** | `ui/tabs/SettingsScreen.kt` | 12 | 14 | **26** | Tiêu đề nhóm & trạng thái cài đặt. |
| 14 | **Chi tiết phiên chơi (Lịch sử)** | `ui/tabs/SessionDetailDialog.kt` | 0 | 26 | **26** | 100% `if (isEn)`. |
| 15 | **Ravno Pad — Mô hình nút & Preset** | `pad/.../PadControllerModels.kt` | — | 26 (inline 2 ngữ) | **26** | Tên preset, chế độ bấm, đường cong cần, hình nút rơi EN. |
| 16 | **Thư viện game** | `ui/tabs/GameLibraryScreen.kt` (+ `GameLibraryDialogs.kt`) | 22 | 16 | **38** | Bộ lọc, trạng thái tìm kiếm, hộp thoại game. |
| 17 | **Cảnh báo vùng / GeoIP** | `vpn/GeoIpDetector.kt` | 0 | 22 | **22** | Nhắc vùng/IP rơi EN. |
| 18 | **Hướng dẫn sử dụng & Điều khoản** | `HowToUseGuideDialog.kt` (20) + `UserTermsAgreementDialog.kt` (19) | 20 | 19 | **39** | Nội dung hướng dẫn và điều khoản rơi EN. |
| 19 | **HUD & Hộp thoại TV** | `ui/tv/TvDialogsAndHud.kt` | 19 | 0 | **19** | Hộp thoại xác nhận & HUD TV. |
| 20 | **Thanh nổi chính + Nhật ký lỗi + Stream** | `FloatingHud.kt` (15), `AppLogger.kt` (18), `AppLogDialog.kt` (14), `StreamController.kt` (14) | 15 | 46 | **61** | Toast và nhãn chẩn đoán. |

---

## 4. Đánh giá nguy cơ cắt chữ (truncation / ellipsis) ở các thanh chọn 3–4 nút

Trên điện thoại dọc bề rộng `360–412 dp`, một thanh chọn ngang 3–4 nút (`Modifier.weight(1f)`, `maxLines = 1`, `fontSize = 10–12 sp`, padding 2 bên) thường chỉ chứa an toàn **~10–13 đơn vị bề rộng Latin** (`~11–14` ký tự Latin hoặc `6–7` ký tự CJK). Chuỗi vượt `>= 15` đơn vị bề rộng trên nút chia 3–4 cột có nguy cơ bị `…` cắt chữ rất cao.

### Bảng chuỗi dài nhất theo 4 nhóm thanh chọn chính

| Ngôn ngữ | Độ nét / Chất lượng (3–5 nút) | Chế độ quay (2 nút) | Khung hình quay Xbox (3 nút) | Thể loại / Bố cục (3–10 nút) | Nguy cơ cắt chữ |
|---|---|---|---|---|---|
| `zh` | `省流模式 (低)` (8 kt) | `仅 Xbox 画面` (9 kt) | `原始 16:9` (7 kt) | `动作冒险` (4 kt) / `按类型` (3 kt) | **Thấp** (ngắn gọn nhất) |
| `ko` | `데이터 절약 (낮음)` (11 kt) | `가상 패드 포함` (8 kt) | `원본 16:9` (7 kt) | `시뮬레이션` (5 kt) / `장르별` (3 kt) | **Thấp** |
| `ja` | `最高画質 (最大)` (9 kt) | `Xbox映像のみ` (8 kt) | `全画面(切抜)` (7 kt) | `2D/ジャンプ` (7 kt) / `シミュレーション` (8 kt trên TV) | **Thấp – TB** (katakana dài ở chip thể loại) |
| `en` | `Auto (Recommended)` (18 kt) | `With virtual pad` (16 kt) | `Full (Stretch)` (14 kt) | `Platformer` (10 kt) / `Per-game` (8 kt) | **Trung bình** |
| `th` | `อัตโนมัติ (แนะนำ)` (17 kt) | `เฉพาะภาพเกม Xbox` (16 kt) | `เต็มจอ (ครอบตัด)` (16 kt) | `เนื้อเรื่อง` (11 kt) / `ใช้ร่วมกัน` (10 kt) | **Trung bình** (dấu thanh xếp dọc, dễ chạm sát viền nút 3 cột) |
| `de` | `Datensparmodus (Niedrig)` (24 kt) | `Nur Xbox-Stream` (15 kt) | `Voll (Zuschnitt)` (16 kt) | `Plattformer` (11 kt) / `Nach Genre` (10 kt) | **Cao** (từ ghép dài ở Độ nét & Khung hình 3 cột) |
| `fr` | `Économie de données (Bas)` (25 kt) | `Avec manette virt.` (18 kt) | `Plein (Rogner)` (14 kt) | `Plateforme` (10 kt) / `Par genre` (9 kt) | **Cao** (Độ nét dài 25 kt, Chế độ quay đã phải viết tắt `virt.`) |
| `es` | `Ahorro de datos (Bajo)` (22 kt) | `Con mando virtual` (17 kt) | `Completo (Recorte)` (18 kt) | `Supervivencia` (13 kt) / `Por género` (10 kt) | **Cao** (`Completo (Recorte)` 18 kt trong thanh 3 cột gần như chắc chắn bị cắt) |
| `pt` | `Economia de Dados (Baixo)` (25 kt) | `Com controle virtual` (20 kt) | `Cheia (Esticar)` (15 kt) | `Sobrevivência` (13 kt) / `Por gênero` (10 kt) | **Rất cao** (dài nhất ở cả Độ nét 25 kt & Chế độ quay 20 kt) |
| `ru` | `Экономия трафика (Низкое)` (25 kt) | `С вирт. геймпадом` (17 kt) | `Весь (Обрезка)` (14 kt) | `Платформер` (10 kt) / `По жанру` (8 kt) | **Rất cao** (chữ Cyrillic rộng + 20–25 kt ở Độ nét) |
| `in` | `Otomatis (Disarankan)` (21 kt) | `Dengan pad virtual` (18 kt) | `Penuh (Potong)` (14 kt) | `Platformer` (10 kt) / `Per genre` (9 kt) | **Cao** (nhãn Độ nét 21 kt dài nhất nhóm 3 cột) |
| `vi` | `Tiết kiệm dữ liệu (Thấp)` (24 kt) / `Tự động (Khuyên dùng)` (21 kt) | `Chỉ hình game Xbox` (18 kt) | `Đầy màn (Giãn)` (14 kt) | `Theo thể loại` (13 kt) / `Cốt truyện` (10 kt) | **Cao** (cần lưu ý rút gọn nhãn `graphics_quality_*` nếu đặt ngang 3–4 cột) |

**Điểm đáng chú ý về cắt chữ:**
- Thanh chọn **Cỡ nút thể loại 3 nút** (`Nhỏ / Vừa / Lớn` — `gamepad_size_tier_*`) **an toàn trên cả 12 ngôn ngữ** (dài nhất chỉ 7 ký tự: `Pequeño`, `Pequeno`, `Средний`).
- Thanh chọn **Khung hình quay Xbox 3 nút** (`record_aspect_*`) dễ cắt chữ nhất ở `es` (`Completo (Recorte)` — 18 kt), `de` (`Voll (Zuschnitt)` — 16 kt), `th` (`เต็มจอ (ครอบตัด)` — 16 kt), `pt` (`Cheia (Esticar)` — 15 kt).
- Thanh chọn **Chất lượng đồ họa** (`graphics_quality_*`) có nhãn dài 18–25 ký tự ở 8/12 ngôn ngữ (`pt`, `fr`, `ru`, `de`, `vi`, `es`, `in`, `en`) — nếu render ngang 3–4 nút trên màn hình hẹp bắt buộc phải dùng nhãn ngắn hoặc xuống dòng 2 hàng.

---

## 5. Đề xuất giữ hay tạm ẩn ngôn ngữ & cách ẩn không xoá file dịch

### 5.1. Đề xuất phân loại

| Quyết định đề xuất | Ngôn ngữ | Lý do |
|---|---|---|
| **Giữ hiển thị ngay** | `vi` (Tiếng Việt), `en` (English) | Duy nhất 2 ngôn ngữ đạt **100%** ở cả app chính (1.730/1.730) lẫn Ravno Pad (242/242). Trải nghiệm đồng nhất, không bị trộn nửa ngôn ngữ này nửa tiếng Anh. |
| **Tạm ẩn khỏi bộ chọn ngôn ngữ ứng dụng (ưu tiên mở lại Đợt 1)** | `zh`, `ja`, `ko` | Hiện mới đạt **51,5% – 51,7%** (thiếu ~955 chuỗi Kotlin + Pad). Tuy nhiên XML đã sạch 99,9–100% và chuỗi rất ngắn, **nguy cơ cắt chữ thấp nhất** — khi gom xong `TvSettingsScreen`, `FloatingHud`, `Settings`, `PadControllerSheets` sẽ là 3 ngôn ngữ dễ đạt chất lượng cao nhất đầu tiên. |
| **Tạm ẩn khỏi bộ chọn ngôn ngữ ứng dụng (mở lại Đợt 2)** | `es`, `th`, `ru`, `pt`, `fr`, `de`, `id` | Hiện mới đạt **50,8% – 51,4%**; riêng `id` còn sót 11 khóa XML tiếng Anh/Việt, còn `pt`/`ru`/`fr`/`de`/`es`/`in` có **nguy cơ cắt chữ cao** ở các thanh chọn 3–4 nút, cần vừa dịch đủ phần Kotlin + Pad vừa rút gọn nhãn nút ngắn trước khi mở lại. |

> **Lưu ý tách biệt:** Tính năng **Dịch giao diện trang Xbox** (`translateOptions` trong `SettingsNetworkVpnSections.kt:188`) dịch trực tiếp giao diện web Xbox qua từ điển riêng (`XboxTranslator`), **không phụ thuộc** vào ngôn ngữ giao diện app. Nếu chủ dự án muốn, vẫn có thể giữ đủ 12 ngôn ngữ cho mục "Dịch trang Xbox", chỉ tạm ẩn 10 ngôn ngữ chưa đủ ở mục **"Ngôn ngữ ứng dụng"** (và trên Ravno Pad).

### 5.2. Cơ chế ẩn tạm KHÔNG xoá bất kỳ file dịch nào

Để không làm mất công dịch 700 khóa XML × 10 ngôn ngữ, từ điển `AppUiTranslator.kt` hay 127 hàm trong `PadStrings.kt`, và tuyệt đối không gây crash khi nâng cấp từ bản cũ:

1. **Giữ nguyên 100% tài nguyên & enum:**
   - KHÔNG xoá thư mục `app/src/main/res/values-*/strings.xml`.
   - KHÔNG xoá nhánh trong `AppUiTranslator.kt` hay `PadStrings.kt`.
   - KHÔNG xoá hằng số trong `enum class AppLanguage` (`AppSettings.kt`) và `enum class PadLanguage` (`PadStrings.kt`) để dữ liệu lưu cũ (`SharedPreferences` / `AppLanguage.valueOf(...)`) không bao giờ văng `IllegalArgumentException`.
2. **Thêm cờ hiển thị tập trung (`visibleInPicker: Boolean`):**
   - Trong `AppLanguage`: thêm thuộc tính `val visibleInPicker: Boolean` (mặc định `true` cho `SYSTEM`, `VIETNAMESE`, `ENGLISH`; `false` cho các ngôn ngữ đang tạm ẩn) và helper `companion object { fun selectableEntries(): List<AppLanguage> = entries.filter { it.visibleInPicker } }`.
   - Trong `PadLanguage`: tương tự thêm `val visibleInPicker: Boolean` và `selectableEntries()`.
3. **Lọc tại đúng 4 điểm chọn ngôn ngữ hiện có:**
   - `AdaptiveLanguagePickerDialog` (`app/.../ui/components/AdaptivePopupFrame.kt:1138`): đổi `AppLanguage.entries` → `AppLanguage.selectableEntries()`.
   - `SettingsLanguageBasicSection` (`app/.../ui/tabs/SettingsNetworkVpnSections.kt:311`): lọc `worldLanguages.filter { it.visibleInPicker }` (nếu danh sách rỗng thì ẩn luôn khối nút phụ bên dưới 3 nút Hệ thống / Tiếng Việt / English).
   - `TvSettingsScreen` (`app/.../ui/tv/TvSettingsScreen.kt:1059`): đổi `AppLanguage.entries` → `AppLanguage.selectableEntries()`.
   - `PadNetworkClient.cycleLanguage` (`pad/.../PadNetworkClient.kt:226`): đổi `PadLanguage.entries` → `PadLanguage.selectableEntries()`.
4. **Xử lý tương thích ngược khi máy người dùng đang lưu ngôn ngữ bị ẩn hoặc cài ngôn ngữ hệ thống thuộc nhóm bị ẩn:**
   - Chế độ `SYSTEM`: trong `effectiveLanguageCode()` (`AppSettings.kt`) và `effectiveCode()` (`PadStrings.kt`), chỉ map sang ngôn ngữ có `visibleInPicker == true`; nếu hệ thống máy dùng ngôn ngữ đang ẩn → tự động rơi sạch về `"en"` (tránh nửa dịch nửa tiếng Anh).
   - Trường hợp người dùng cũ đã chọn tay một ngôn ngữ đang bị ẩn: cần chủ dự án chọn 1 trong 2 hành vi khi triển khai:
     - *(Phương án A — khuyến nghị)*: Tự quy về `ENGLISH` khi nạp cấu hình để đảm bảo không ai gặp UI chắp vá, vẫn giữ nguyên code gốc để mở lại sau.
     - *(Phương án B)*: Cho người dùng cũ tiếp tục dùng bình thường, chỉ ẩn khỏi picker để người dùng mới không chọn nhầm.

---

## 6. Điểm chưa kiểm chứng trên máy thật

- Nguy cơ cắt chữ ở Mục 4 được ước lượng tĩnh từ độ dài ký tự và trọng số bề rộng glyph (`Latin` / `CJK` / `Thai` / `Cyrillic`), chưa đo render thực tế từng font size với `Space Grotesk` trên máy màn hình hẹp `360dp` hoặc cỡ chữ hệ thống `1.3x`.
- Chưa chạy kiểm thử giao diện trực quan cho 10 ngôn ngữ trên emulator/thiết bị thật (theo phạm vi I0 chỉ kiểm kê tĩnh, không sửa code).
