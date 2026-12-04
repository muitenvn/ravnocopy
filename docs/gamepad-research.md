# Nghiên cứu Công thái học & Đề xuất Bố cục Tay cầm Ảo theo 13 Thể loại Game (Màn ngang — 2 / 3 / 4 ngón)

> **Phạm vi:** Giai đoạn G2a — Nghiên cứu độc lập cho Ravno (chơi Xbox Cloud Gaming bằng cảm ứng trên Android màn ngang). Không kế thừa file `Ravno-tay-cam-theo-the-loai-v1/v2.json` cũ.
> **Nguyên tắc cứng:** Không ẩn bất kỳ nút Xbox mặc định nào (`hiddenButtons = emptySet()`). Mọi nút bị dời vẫn truy cập được. Nút gộp (`custom_1..4`) dùng nhãn Xbox gốc tự sinh qua `CustomGamepadButtonDef.resolvedBadge()` (không thêm chuỗi UI mới). Màn dọc giữ nguyên (`portraitOffsets = emptyMap()`).

---

## 1. Giới hạn Kỹ thuật & Hệ Tọa độ Hiện có của Ravno

Mọi đề xuất trong tài liệu này đều tuân thủ đúng năng lực thật của bộ vẽ hiện tại (`VirtualGamepad.kt`, `VirtualGamepadStorage.kt`, `SmartGamepadLayoutCatalog.kt`):

- **Hệ tọa độ:** Tâm tuyệt đối chuẩn hóa `(x, y) ∈ [0..1]`, bảo đảm lề an toàn `≥ 8 dp` 4 phía và không đụng thanh hệ thống giữa trên (`__system_bar_guard`: `232 × 34 dp` tại đỉnh giữa, tương đương `x ∈ [0.34..0.66], y ∈ [0.02..0.13]`).
- **Kích thước gốc (`NODE_BASE_SIZES_DP`):**
  - `btn_lt`, `btn_rt`: `68 × 44 dp` | `btn_lb`, `btn_rb`: `60 × 40 dp` | `btn_l3`, `btn_r3`: `48 × 38 dp`
  - `left_stick`, `right_stick`: `122 × 122 dp` | `dpad`: `104 × 104 dp`
  - `btn_a/b/x/y` (khi `abxySplit = true`): `46 × 46 dp`
  - `custom_1..4`: `56 × 40 dp` trong `SmartGamepadLayoutCatalog.kt` (`62 × 36 dp` trong `GamepadGenreFingerProfilesTest.kt` — **lưu ý kỹ thuật:** toàn bộ ma trận kiểm tra hình học bên dưới kiểm trên bao lớn nhất `62 × 40 dp` để an toàn cho cả hai).
- **Biến đổi hình học & hành vi được hỗ trợ sẵn:**
  - `scales` (`0.50..1.80`), `widthScale` & `heightScale` (`0.65..1.65` trong `VirtualGamepad.kt` & `SmartGamepadLayoutCatalog.kt`; tích `cappedControlMultiplier(scale, dimScale)` chặn trần tại `2.15×`).
  - `opacities` (`0.25..1.00`).
  - `GamepadButtonPressMode`: `NORMAL` (bấm-giữ), `TOGGLE_HOLD` (chạm khóa), `TURBO` (5–20 Hz).
  - `analogSwipe: Boolean` cho `btn_lt` và `btn_rt` (vuốt dọc để rà lực 0..1).
  - `customButtons` (tối đa 4 nút, mỗi nút gộp tối đa 3 chỉ số nút Xbox: `0=A, 1=B, 2=X, 3=Y, 4=LB, 5=RB, 6=LT, 7=RT, 10=L3, 11=R3`).

---

## 2. Công thái học Cầm Điện thoại Ngang & Quy chuẩn Thị giác

Tổng hợp từ nghiên cứu Steven Hoober (*UXmatters*), tài liệu **Microsoft Xbox Touch Adaptation Kit (TAK)** và chuẩn HUD của các game di động cạnh tranh:

1. **Vùng cung ngón cái tự nhiên (Landscape Thumb Arc):**
   - Khác với màn dọc, khi cầm ngang hai tay (6.5–6.8 inch, tỉ lệ 20:9 và 16:9), trọng lượng máy tựa lên lòng bàn tay/ngón áp út; hai ngón cái quét theo **hai cung tròn ở góc dưới-trái (`x: 0.05..0.30, y: 0.55..0.92`) và góc dưới-phải (`x: 0.68..0.96, y: 0.45..0.92`)**.
   - **Microsoft TAK** phân chia rõ: *Left/Right Wheels* cho thao tác tần suất cao nhất (di chuyển, hành động chính); *Upper/Lower Slots* cho thao tác phụ (túi đồ, bản đồ, nạp đạn); và **cảnh báo không đặt nút thường dùng ở chính giữa hàng đáy (`center lower slot`)** trên màn ngang vì gây căng khớp ngón cái và che nội dung.
2. **Phân vai 3 kiểu cầm tay (2 / 3 / 4 ngón):**
   - **2 ngón (2 ngón cái):** Cả hai ngón cái đảm nhiệm toàn bộ. Nút cò/vai (`LT/LB`, `RT/RB`) **phải hạ xuống vùng giữa màn (`y ~ 0.32..0.44`)** hoặc xuống thẳng cung ngón cái (như `RT` bàn đạp ga Đua xe, `RB/RT` lưới 6 nút Đối kháng). Với hành động phải giữ liên tục cùng lúc bấm mặt (chạy nhanh `RT` ở Thể thao), bắt buộc hỗ trợ `TOGGLE_HOLD` hoặc nút gộp (`LT+RT` ở FPS).
   - **3 ngón (2 ngón cái + 1 ngón trỏ claw bất đối xứng):**
     - *Nhóm Ngắm/Khám phá 3D* (`FPS`, `ACTION_ADVENTURE`, `SURVIVAL`, `HORROR_STEALTH`): **Ngón trỏ trái** chiếm góc trên-trái (`y ~ 0.16`) để bắn/ngắm (`RT`/`LT`) hoặc dùng kỹ năng (`LB`), giải phóng ngón cái phải tập trung xoay camera (`RS`) liên tục — đúng chuẩn 3-ngón của CODM/PUBG Mobile.
     - *Nhóm Ga/Chạy/Đòn phải* (`RACING`, `FIGHTING`, `SPORTS`, `PLATFORMER`, `RPG`, `STRATEGY`, `SIMULATION`, `NARRATIVE`, `STANDARD`): **Ngón trỏ phải** chiếm góc trên-phải (`y ~ 0.16..0.21`) để giữ ga (`RT`), chạy nước rút (`RT`), lướt (`RT`), hoặc tung đòn nặng (`RB/RT`), giải phóng ngón cái phải cho cụm `ABXY`.
   - **4 ngón (Claw đối xứng — 2 ngón cái + 2 ngón trỏ):** Hai ngón trỏ giữ hai góc trên ngoài (`LT/LB` trên-trái, `RT/RB` trên-phải, `y ~ 0.16..0.21`), `L3/R3` đặt chéo vào trong (`y ~ 0.31..0.35`); hai ngón cái rảnh tay hoàn toàn cho hai cần analog và cụm `ABXY`/D-Pad.
3. **Vùng cấm che khuất (Occlusion & Sightlines):**
   - **Vùng ngắm / đường chân trời trung tâm:** `x ∈ [0.35..0.65], y ∈ [0.16..0.58]` — tuyệt đối không có nút nào xâm phạm.
   - **Hành lang phụ đề (Narrative) & thanh bài/hotbar đáy (Strategy/Survival):** `x ∈ [0.28..0.66], y ∈ [0.74..0.96]` cần giữ thoáng nhất có thể.
   - **Kích thước chạm & độ mờ (Fitts's Law):** Đầu ngón tay trung bình 10–12 mm (~44–48 dp); nút chính cần `≥ 46 dp` (thường phóng `1.02..1.25×`), khoảng hở giữa nút `≥ 4–6 dp` để tránh bấm nhầm. Nút ít dùng hạ `scale` (`0.64..0.82`) và `opacity` (`0.38..0.58`) thay vì ẩn đi.

---

## 3. Điểm chung Đã Kiểm chứng từ Các Game Cảm ứng Hàng đầu theo Thể loại

| Thể loại | Game di động / xCloud tham chiếu | Điểm chung đã kiểm chứng về bố cục nút cảm ứng |
| :--- | :--- | :--- |
| **FPS** | Call of Duty: Mobile, PUBG Mobile, Xbox TAK (Halo) | Cần di chuyển dưới-trái, vùng ngắm/cần phải rộng rãi; cung nút dọc mép phải (`Ngồi/Trượt` dưới cùng → `Nhảy` giữa → `Nạp đạn`/`Đổi súng` cung trên). 2-ngón cần nút gộp 1-chạm Ngắm+Bắn; 3-ngón đưa Bắn (`RT`) lên ngón trỏ góc trên-trái; 4-ngón tách Ngắm (trỏ trái) & Bắn (trỏ phải). |
| **RACING** | Asphalt 9/Unite, Real Racing 3, GRID Autosport | Nguyên tắc vàng #1: tách hướng lái (trái) khỏi ga/phanh (phải hoặc 2 mép). Game arcade (Asphalt) đặt Nitro/Drift lớn ở góc dưới-phải; game sim-cade/sim (Real Racing, GRID) dùng **bàn đạp dọc dạng thanh trượt (analog slider)** cho Ga/Phanh để rà lực, tránh bó phanh/quay bánh. Camera phải (`RS`) gần như không dùng. |
| **FIGHTING** | Street Fighter IV CE, Skullgirls Mobile, Fightpad | D-Pad lớn, nhạy vuốt vòng cung ở vị trí ưu tiên ngoài cùng bên trái (thay chỗ Cần L). Bên phải là **lưới 6 nút máy thùng** (hàng trên Đấm/Nhẹ-Vừa-Nặng `X-Y-RB`, hàng dưới Đá/Nhẹ-Vừa-Nặng `A-B-RT`). **Bắt buộc có nút macro gộp 2 nút cùng khung hình** (Ném `LP+LK` = `X+A`, Parry/Focus `MP+MK` = `Y+B`) vì màn cảm ứng không bấm trùng khung bằng 1 ngón cái được. |
| **SPORTS** | EA FC Mobile, eFootball Mobile, NBA 2K Mobile | Quạt 4 nút quanh góc dưới-phải: **Chuyền (`A`)** to nhất ở đáy, **Sút (`B`)** ở mép ngoài phải, **Tạt/Chuồi (`X`)** phía trong, **Chọc khe (`Y`)** cung trên. Nút **Chạy nhanh (`RT`)** là điểm nghẽn lớn nhất của 2-ngón vì không thể vừa giữ `RT` vừa bấm Chuyền/Sút → cần cơ chế giữ khóa (`TOGGLE_HOLD`) ở 2-ngón hoặc giao cho trỏ phải ở 3/4-ngón. |
| **ACTION_ADVENTURE** | Genshin Impact, Wuthering Waves, GTA Mobile | Cần camera (`RS`) + cung chiến đấu nghiêng theo độ cong ngón cái phải: `Né đòn (B)` & `Nhảy (A)` ở vùng dễ quét nhất, `Đánh nhẹ (X)` ở trong, `Đánh nặng/Kỹ năng (Y)` cung trên. Cần giữ `R3` (khóa mục tiêu) và `LB/RB` (đỡ/đánh) dễ bấm. |
| **PLATFORMER** | Dead Cells Mobile, Hollow Knight/Celeste TAK | Cặp nút cốt lõi **Đánh/Lướt (`X`) + Nhảy (`A`)** xếp ngang/hơi chéo cạnh nhau để 1 ngón cái miết qua lại tức thì (thumb-roll). Cần `RT/RB` (Lướt/Bám tường) dễ với. `RS`, `L3`, `R3` gần như không dùng → thu nhỏ & làm mờ tối đa. |
| **RPG** | Diablo Immortal, Genshin Impact, Xbox TAK (Persona/Skyrim) | Nút chính (`A` Tương tác/Xác nhận/Đánh chính) lớn nhất ở góc đáy phải, các chiêu phụ quạt xung quanh. Khác FPS/Racing, **D-Pad (vòng thuốc/vũ khí nhanh)** và **`LB/RB` (đảo tab hành trang)** dùng cực nhiều → phải giữ rõ và rộng ngang. |
| **NARRATIVE** | Life is Strange (xCloud), Telltale Walking Dead | Bố cục tối giản, độ mờ thấp để giữ khung hình điện ảnh. **Mở toang hành lang phụ đề đáy giữa** (`x: 0.28..0.66`). Giữ nguyên hình **thoi chuẩn `Y/X/B/A`** để khớp trực giác chọn 4 hướng hội thoại tính giờ. |
| **STRATEGY** | XCOM 2, Civilization VI, Balatro, Slay the Spire | Đẩy gọn toàn bộ nút sát 2 mép ngoài đáy để lộ trọn bản đồ trung tâm và hàng thẻ bài/thanh lệnh ở đáy giữa. `A/B/X/Y` xếp lưới lệnh 2×2 gọn; ưu tiên `LB/RB` (chuyển đơn vị/thành phố/tab) và `D-Pad` (chọn ô/lá bài). |
| **SIMULATION** | Microsoft Flight Simulator, Farming Simulator (xCloud) | Đặc trưng là điều chỉnh lực liên tục (ga máy kéo, ga/cánh lái máy bay, vòi phun áp lực) qua **`LT/RT` dạng thanh trượt dọc analog sát 2 mép ngoài** để không che bảng đồng hồ buồng lái ở giữa; đồng thời giữ `LB/RB` và `L3/R3` rõ ràng vì nhiều tổ hợp phím chức năng. |
| **SURVIVAL** | Minecraft Bedrock Mobile, ARK Mobile | Kết hợp góc nhìn 3D (`LS + RS`) + khai thác/đặt khối (`RT/LT`) + **đổi thanh đồ nhanh liên tục (`LB/RB`)**. Tách khoảng cách rõ giữa `X` (Tương tác/Chế tạo) và `B` (Ngồi/Thả đồ) để tránh thả nhầm vật phẩm lúc chiến đấu. |
| **HORROR_STEALTH** | Dead by Daylight Mobile, Alien: Isolation Mobile | Không gian tối → **giảm độ mờ tổng thể các nút phụ** để không che kẻ địch trong bóng tối. Tăng kích thước vùng chạm (Fitts's Law) cho nút sống còn lúc hoảng loạn: `LT` (Ngắm/Máy dò), `RT` (Bắn), `B` (Ngồi lén lút), `A` (Tương tác/Vượt chướng ngại). |
| **STANDARD** | Microsoft Xbox TAK Standard Controller | Cân bằng đối xứng, hình thoi `ABXY` chuẩn Xbox, không thiên vị thể loại nào, làm điểm tựa quen tay cho mọi game chưa phân loại. |

---

## 4. Ánh xạ Nút Xbox Thật & Bảng Tóm tắt Đề xuất 13 Thể loại

> **Kiểm chứng hình học:** Toàn bộ `13 thể loại × 3 kiểu ngón = 39 cấu hình` bên dưới đã được chạy kiểm tra AABB thực tế trên **cả 2 khung màn hình `860×390 dp` (20:9) và `720×405 dp` (16:9)** với kích thước bao worst-case (`custom = 62×40 dp`): **0 va chạm (mọi cặp nút hở ≥ 4 dp trước cả khi chạy solver), 0 tràn viền (lề ≥ 8 dp), 0 chạm thanh hệ thống trên giữa, 0 nút xâm phạm vùng nhìn trung tâm `[0.35..0.65] × [0.16..0.58]`**.

### Bảng tóm tắt 13 thể loại

| # | Thể loại (`DetectedGameGenre`) | Mặc định | Nút Xbox dùng nhiều nhất | Nút ít dùng (thu nhỏ + mờ) | Đặc điểm bố cục & hành vi nổi bật |
| :-: | :--- | :-: | :--- | :--- | :--- |
| 1 | `FPS` | 4 ngón | `LS`, `RS`, `LT`(ADS), `RT`(Bắn), `B`(Trượt), `A`(Nhảy), `X`(Nạp), `L3`(Chạy), `R3`(Cận chiến) | `D-Pad` (`0.74`, `α=0.55`) | Cung dọc mép phải (`B→A→X/Y`). 2-ngón có nút gộp `custom_1 = LT+RT` (`[6,7]`); 3-ngón đưa `custom_1 = RT` (`[7]`) lên **góc trên-trái (trỏ trái)** và `LT` ngay bên cạnh — chuẩn CODM/PUBG. Không làm mờ `L3`. |
| 2 | `RACING` | 2 ngón | `LS`(Lái), `RT`(Ga), `LT`(Phanh), `A`(Nitro/Phanh tay), `B`(Drift), `Y`(Tua lại) | `RS` (`0.68`, `α=0.42`), `D-Pad` (`0.72`, `α=0.50`), `L3/R3` (`0.76`, `α=0.46`) | `LS` phóng lớn (`1.10`). **`LT`/`RT` là bàn đạp cao dọc (`h=1.48/1.54`) bật `analogSwipe=true`**. 2-ngón hạ `RT` xuống góc dưới-phải `(0.93, 0.72)`, xếp `A/B/X/Y` ngay cạnh để miết Nitro/Drift. |
| 3 | `FIGHTING` | 2 ngón | `D-Pad`, `X/Y/RB`(Đấm), `A/B/RT`(Đá), **`X+A`**(Ném), **`Y+B`**(Parry/Focus) | `LS` (`0.70`, `α=0.45`), `RS` (`0.64`, `α=0.40`), `L3/R3` (`0.74`, `α=0.44`) | **Đảo `D-Pad` (`1.16`) ra ngoài cùng bên trái `(0.12, 0.74)`**. 2-ngón dùng **lưới 6 nút máy thùng** (`X-Y-RB` / `A-B-RT`). Thêm 2 nút macro **`custom_3 = X+A` (`[2,0]`)** và **`custom_4 = Y+B` (`[3,1]`)** ngay hàng trên cụm đòn ở cả 2/3/4 ngón. |
| 4 | `SPORTS` | 2 ngón | `LS`, `RT`(Chạy nhanh), `A`(Chuyền), `B`(Sút), `X`(Tạt/Chuồi), `Y`(Chọc khe), `LB/RB` | `D-Pad` (`0.74`, `α=0.52`), `L3/R3` (`0.78`, `α=0.48`) | Quạt nút kiểu EA FC Mobile (`A` đáy, `B` ngoài, `X` trong, `Y` trên). **`RT` bật `TOGGLE_HOLD` ở 2-ngón** và hạ xuống `(0.92, 0.41)` để bật/tắt chạy mà vẫn bấm Chuyền/Sút; ở 3/4-ngón giao `RT` (`NORMAL`) cho ngón trỏ phải. `RS` giữ vừa (`0.82`, `α=0.78`) cho động tác kỹ thuật. |
| 5 | `ACTION_ADVENTURE` | 3 ngón | `LS`, `RS`, `B`(Né), `A`(Nhảy), `X`(Đánh), `RB/RT`, `LT/LB`(Đỡ/Ngắm), `R3`(Khóa mục tiêu) | `D-Pad` (`0.84`, `α=0.70`), `L3` (`0.86`, `α=0.75`) | Cung chiến đấu nghiêng theo ngón cái phải, nổi bật `B` (Né) và `RB/RT`. Giữ `R3` rõ (`0.90`, `α=0.85`) cho khóa mục tiêu (Souls/Jedi/AC). 3-ngón: trỏ trái giữ `LT/LB`. |
| 6 | `PLATFORMER` | 2 ngón | `D-Pad` / `LS`, `A`(Nhảy), `X`(Đánh/Lướt), `RT/RB`(Lướt/Bám tường), `B`, `Y` | `RS` (`0.68`, `α=0.44`), `L3/R3` (`0.76`, `α=0.48`) | Cặp **`X` + `A` đặt ngang hơi chéo** `(0.77, 0.80)` & `(0.89, 0.85)` để miết 1 ngón cái; `D-Pad` (`1.06`) và `LS` (`0.96`) đều thoáng. 2-ngón hạ `RT` xuống `(0.92, 0.42)` cho thao tác lướt/bám tường; 3-ngón đưa `RT/RB` lên trỏ phải. |
| 7 | `RPG` | 2 ngón | `LS`, `RS`, `A`(Tương tác/Đánh), `B`(Né/Hủy), `X/Y`, **`D-Pad`**(Đồ/Thuốc), **`LB/RB`**(Tab) | `L3/R3` (`0.84`, `α=0.60`) | Giữ `D-Pad` gần nguyên cỡ (`0.96`, `α=0.92`) cho vòng thuốc/vũ khí và `LB/RB` rộng ngang (`w=1.16`) cho đảo tab hành trang. Cụm `A/X/Y/B` mở rộng thoáng bên phải, không sát `RS`. |
| 8 | `NARRATIVE` | 2 ngón | `A/B/X/Y` (hội thoại hình thoi), `LS`, `RS`, `LT/RT` | `D-Pad` (`0.74`, `α=0.45`), `L3/R3` (`0.76`, `α=0.40`), `LB/RB` (`α=0.58`) | Giữ **hình thoi `Y/X/B/A` chuẩn** sát mép phải; hạ độ mờ phụ tổng thể (`LS/RS α=0.72`, `LT/RT α=0.68`) để xem cốt truyện; **hành lang phụ đề đáy trống `x ∈ [0.29..0.65]`** ngay cả trên màn 16:9. |
| 9 | `STRATEGY` | 2 ngón | `LS`(Con trỏ), `D-Pad`(Ô/Bài), `A`(Chọn), `B`(Hủy), **`LB/RB`**(Chuyển đơn vị/Tab), `X/Y` | `L3/R3` (`0.80`, `α=0.48`), `LT/RT` (`0.92`, `α=0.62`) | Gom gọn toàn bộ về 2 góc đáy ngoài, giữ trọn bản đồ & hàng bài giữa màn. `ABXY` xếp bảng lệnh 2×2 gọn; tăng rõ `LB/RB` (`1.02`, `w=1.18`) và `D-Pad` (`0.90`). |
| 10 | `SIMULATION` | 2 ngón | `LS`, `RS`, **`LT/RT`**(Ga/Phanh/Lực lái/Phun), **`LB/RB`**(Phím tổ hợp), `L3/R3`, `ABXY` | Không ẩn; giảm nhẹ `α` viền (`0.72..0.82`) giữ thoáng bảng đồng hồ | **`LT` & `RT` đổi thành thanh dọc hẹp sát 2 mép ngoài** (`x=0.06 / 0.94`, `w=0.86, h=1.58`, **`analogSwipe=true`**) giúp rà lực mượt mà không che buồng lái. `LB/RB` rộng (`w=1.14`), `L3/R3` giữ to (`0.90`), `ABXY` lưới 2×2 gọn. |
| 11 | `SURVIVAL` | 3 ngón | `LS`, `RS`, `RT`(Đào/Đánh), `LT`(Đặt/Ngắm), **`LB/RB`**(Đổi ô đồ), `A`(Nhảy), `X`(Tương tác), `Y`(Túi) | `D-Pad` (`0.84`, `α=0.68`), `L3/R3` (`0.84`, `α=0.64`) | `LB/RB` rộng (`1.02`, `w=1.18`) đổi hotbar liên tục; tách rõ `B` (Ngồi/Thả, `0.82, 0.64`) khỏi `X` (Chế tạo/Tương tác, `0.93, 0.64`) tránh thả nhầm đồ. 3-ngón: trỏ trái giữ `LT/LB`. |
| 12 | `HORROR_STEALTH` | 3 ngón | `LS`, `RS`(Ngắm qua vai), `LT`(Ngắm/Máy dò), `RT`(Bắn), `B`(Ngồi lén), `A`(Tương tác), `X`(Nạp) | `D-Pad` (`0.82`, `α=0.55`), `L3/R3` (`α=0.55`), `View/Menu` (`α=0.58`), `LB/RB` (`α=0.68`) | **Chủ đạo độ mờ tối ưu cảnh tối** (nút phụ giảm sâu, nút sống còn `LT/RT/B/A` giữ `α=0.84..0.90` và kích thước rộng chống bấm nhầm khi hoảng loạn). 3-ngón: trỏ trái giữ `LT/LB`. |
| 13 | `STANDARD` | 2 ngón | Đều tay toàn bộ nút Xbox | Không hạ mờ mạnh | Hình thoi `ABXY` chuẩn, cân đối, đẩy nhẹ `right_stick` sang `0.68` để hở sạch với `btn_x (0.82)` trên màn 16:9. |

---

## 5. Chi tiết Ma trận Tọa độ Đề xuất theo 2 / 3 / 4 Ngón

### 5.1. Lớp nền từng thể loại (Cụm dưới: `LS`, `D-Pad`, `RS`, `A/B/X/Y` & `custom`)

| Thể loại | `left_stick` (x, y / s) | `dpad` (x, y / s) | `right_stick` (x, y / s) | `btn_a` | `btn_b` | `btn_x` | `btn_y` | Nút gộp / Hành vi đặc biệt |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `FPS` | `0.12, 0.75` / `1.02` | `0.28, 0.84` / `0.74` | `0.70, 0.77` / `1.08` | `0.92, 0.67` | `0.92, 0.86` | `0.82, 0.52` | `0.93, 0.48` | 2f: `custom_1=[6,7]` (`LT+RT`) tại `0.73, 0.42`; 3f: `custom_1=[7]` (`RT`) tại `0.09, 0.16` |
| `RACING` | `0.13, 0.73` / `1.10` | `0.30, 0.84` / `0.72` | `0.59, 0.85` / `0.68` | `0.85, 0.85` | `0.93, 0.65` | `0.76, 0.68` | `0.86, 0.49` | `LT/RT analogSwipe=true` (`w/h=1.04×1.48 / 1.08×1.54`). 2f: dời `A(0.79,0.85), B(0.80,0.64), X(0.69,0.72), Y(0.80,0.45), RS(0.56,0.85)` nhường góc phải dưới cho bàn đạp `RT(0.93,0.72)` |
| `FIGHTING` | `0.29, 0.83` / `0.70` | `0.12, 0.74` / `1.16` | `0.57, 0.85` / `0.64` | `0.73, 0.84` | `0.83, 0.84` | `0.73, 0.64` | `0.83, 0.64` | `custom_3=[2,0]` (`X+A`) tại `0.76, 0.45`; `custom_4=[3,1]` (`Y+B`) tại `0.90, 0.45`. 2f: `RB(0.93,0.64), RT(0.93,0.84)` tạo lưới 6 nút. 3f/4f: mở cụm đòn `X(0.77,0.64), Y(0.90,0.60), A(0.77,0.84), B(0.90,0.81)` + `custom_3(0.76,0.44), custom_4(0.90,0.41)` |
| `SPORTS` | `0.12, 0.74` / `1.06` | `0.28, 0.84` / `0.74` | `0.63, 0.82` / `0.82` | `0.87, 0.85` | `0.94, 0.64` | `0.77, 0.72` | `0.82, 0.52` | 2f: `btn_rt` bật `TOGGLE_HOLD` tại `0.92, 0.41`; 3f/4f: `btn_rt` `NORMAL` tại góc trỏ phải `0.91, 0.16` |
| `ACTION_ADV` | `0.12, 0.75` / `1.04` | `0.28, 0.82` / `0.84` | `0.68, 0.78` / `1.00` | `0.86, 0.86` | `0.94, 0.68` | `0.81, 0.62` | `0.91, 0.48` | `R3` giữ rõ (`0.90, α=0.85`), 3f dùng trỏ trái |
| `PLATFORMER` | `0.11, 0.74` / `0.96` | `0.28, 0.77` / `1.06` | `0.61, 0.84` / `0.68` | `0.89, 0.85` | `0.93, 0.63` | `0.77, 0.80` | `0.80, 0.58` | 2f hạ `RT(0.92,0.42)` & `RB(0.79,0.40)` gần tầm ngón cái; 3f dùng trỏ phải |
| `RPG` | `0.11, 0.77` / `0.96` | `0.27, 0.78` / `0.96` | `0.67, 0.81` / `0.94` | `0.89, 0.86` | `0.94, 0.65` | `0.80, 0.70` | `0.84, 0.51` | `LB/RB` rộng `w=1.16`, `D-Pad` rõ `α=0.92`, 3f dùng trỏ phải |
| `NARRATIVE` | `0.09, 0.78` / `0.88` | `0.24, 0.85` / `0.74` | `0.72, 0.84` / `0.80` | `0.90, 0.86` | `0.95, 0.67` | `0.84, 0.67` | `0.90, 0.49` | Thoi hội thoại chuẩn, độ mờ phụ thấp (`α=0.40..0.72`), hành lang phụ đề đáy trống `x ∈ [0.29..0.65]` |
| `STRATEGY` | `0.09, 0.80` / `0.88` | `0.25, 0.84` / `0.90` | `0.71, 0.84` / `0.84` | `0.84, 0.87` | `0.94, 0.87` | `0.84, 0.68` | `0.94, 0.68` | Bảng lệnh 2×2 sát mép phải, `LB/RB` nổi (`1.02, w=1.18`), mờ nhẹ `LT/RT/L3/R3` |
| `SIMULATION` | `0.13, 0.79` / `0.92` | `0.28, 0.83` / `0.88` | `0.69, 0.81` / `0.92` | `0.83, 0.86` | `0.93, 0.86` | `0.83, 0.66` | `0.93, 0.66` | **`LT/RT` thanh dọc sát mép (`w=0.86, h=1.58`, `analogSwipe=true`)**: 2f tại `0.06,0.43` & `0.94,0.39`; 3f `RT` lên `0.94,0.21`; 4f cả hai lên `y=0.21` |
| `SURVIVAL` | `0.11, 0.76` / `1.02` | `0.27, 0.83` / `0.84` | `0.68, 0.78` / `1.02` | `0.91, 0.85` | `0.82, 0.64` | `0.93, 0.64` | `0.88, 0.46` | `LB/RB` rộng `w=1.18`, tách `B` và `X`, 3f dùng trỏ trái |
| `HORROR_ST` | `0.11, 0.76` / `1.00` | `0.27, 0.84` / `0.82` | `0.69, 0.78` / `1.04` | `0.88, 0.86` | `0.94, 0.67` | `0.82, 0.55` | `0.93, 0.48` | Giảm `α` nút phụ (`0.55..0.68`) cho khung cảnh tối, giữ to `LT/RT/B/A`, 3f dùng trỏ trái |
| `STANDARD` | `0.11, 0.76` / `1.00` | `0.27, 0.82` / `0.92` | `0.68, 0.80` / `0.96` | `0.89, 0.86` | `0.95, 0.71` | `0.82, 0.71` | `0.89, 0.56` | Chuẩn Xbox đối xứng, hở sạch 16:9 |

### 5.2. Lớp ma trận vai/cò theo số ngón (`LT`, `LB`, `L3`, `R3`, `RB`, `RT`)

- **2 ngón (mặc định chung cho thể loại thường):** `LT (0.08, 0.40)`, `LB (0.21, 0.40)`, `L3 (0.29, 0.53)` | `RT (0.92, 0.33)`, `RB (0.79, 0.33)`, `R3 (0.70, 0.49)`.
  - Ngoại lệ chuyên biệt: `RACING` (`RT` bàn đạp đáy phải `0.93, 0.72`, `RB 0.92, 0.41`), `FIGHTING` (`RB 0.93, 0.64`, `RT 0.93, 0.84`, `R3 0.70, 0.32`), `SPORTS` (`RT` Toggle `0.92, 0.41`, `RB 0.79, 0.35`), `PLATFORMER` (`RT 0.92, 0.42`, `RB 0.79, 0.40`), `SIMULATION` (`LT 0.06, 0.43`, `LB 0.19, 0.40`, `RT 0.94, 0.39`, `RB 0.81, 0.38`), `FPS` (`custom_1=LT+RT` tại `0.73, 0.42`, `R3 0.69, 0.54`).
- **3 ngón:**
  - *Nhóm trỏ trái (`FPS`, `ACTION_ADVENTURE`, `SURVIVAL`, `HORROR_STEALTH`):* `LT (0.09, 0.16)`, `LB (0.23, 0.16)`, `L3 (0.26, 0.50)` | `RT (0.91, 0.32)`, `RB (0.78, 0.31)`, `R3 (0.70, 0.49)`. Riêng `FPS`: `custom_1 (RT Bắn)` chiếm góc trên-trái `(0.09, 0.16)`, `LT (ADS)` ngay cạnh `(0.23, 0.16)`, `LB` xuống `(0.10, 0.36)`, `L3 (0.24, 0.46)`.
  - *Nhóm trỏ phải (9 thể loại còn lại):* `RT (0.91, 0.16)` (`0.18` ở Racing, `0.94, 0.21` ở Sim), `RB (0.77, 0.16)` (`0.81, 0.16` ở Sim), `R3 (0.71, 0.46)` (`0.70, 0.31` ở Fighting) | `LT (0.08, 0.40)` (`0.06, 0.43` ở Sim), `LB (0.21, 0.40)`, `L3 (0.29, 0.53)`.
- **4 ngón (Claw đối xứng):**
  - `LT (0.09, 0.16)` (`0.19` Racing; `0.06, 0.21` Sim), `LB (0.23, 0.16)` (`0.19, 0.16` Sim), `L3 (0.25, 0.35)`
  - `RT (0.91, 0.16)` (`0.19` Racing; `0.94, 0.21` Sim), `RB (0.77, 0.16)` (`0.81, 0.16` Sim), `R3 (0.75, 0.35)` (`0.70, 0.31` Fighting).

---

## 6. Đối chiếu với Bản Hiện tại (`GamepadGenreFingerProfiles.kt`)

Đọc trực tiếp `GamepadGenreFingerProfiles.kt` (dòng 183–1015) và chạy kiểm tra hình học trên màn 16:9 (`720×405`), kết quả đối chiếu từng thể loại:

| Thể loại | Mức độ thay đổi | Đánh giá bản hiện tại & Lý do nên giữ / nên đổi |
| :--- | :---: | :--- |
| **`SIMULATION`** | **Đổi lớn** | Hiện tại (dòng 574–609) quá chung chung (gần giống `STANDARD` thu nhỏ), `LT/RT` là nút ngang thường (`1.08×0.90`), không có `analogSwipe`, `opacities` rỗng. **Cần đổi** sang `LT/RT` thanh dọc sát 2 mép (`0.86×1.58`, `analogSwipe=true`) và mở rộng `LB/RB`. |
| **`FIGHTING`** | **Đổi lớn** | Nền đảo `D-Pad` trái + lưới 6 nút 2-ngón (dòng 285–327) rất đúng hướng, nhưng **thiếu hoàn toàn 2 nút macro bắt buộc `custom_3 = X+A` (`[2,0]`) và `custom_4 = Y+B` (`[3,1]`)**. Cần thêm và tinh chỉnh `R3` lên `(0.70, 0.31..0.32)` tránh vùng nhìn giữa. |
| **`SPORTS`** | **Đổi lớn** | Quạt `A/B/X/Y` (dòng 329–370) đã khớp EA FC Mobile, nhưng **thiếu `TOGGLE_HOLD` cho `RT` (Chạy nhanh)** và để `RT` ở `y=0.33` quá cao ở 2-ngón. Cần bật `TOGGLE_HOLD` ở 2-ngón + hạ `RT` xuống `(0.92, 0.41)`. |
| **`FPS`** | **Đổi vừa** | Cung dọc mép phải tốt (dòng 198–238), nhưng 3 điểm yếu: (1) ở 3-ngón đặt `custom_1(RT)` dưới `LT` (`y=0.34` vs `0.16`) ngược thói quen CODM/PUBG — nên đưa `custom_1(RT)` lên góc trên-trái `(0.09, 0.16)`; (2) `L3` bị mờ quá mức (`0.66`); (3) `btn_r3` + `custom_1` sát nhau ở 2-ngón 16:9 và hơi lấn vào trung tâm. |
| **`RACING`** | **Tinh chỉnh nhẹ** | Bản hiện tại (dòng 240–283, 868–884) **đã rất tốt** (có `analogSwipe`, bàn đạp dọc, 2-ngón hạ `RT` xuống góc đáy phải). Chỉ tăng nhẹ `LS` (`1.06 → 1.10`), làm bàn đạp hẹp-cao hơn (`1.04×1.48 / 1.08×1.54`) cho cảm giác trượt dọc rõ hơn, và dịch `R3` sang `x=0.70` tránh lấn giữa. |
| **`NARRATIVE`** | **Tinh chỉnh vừa** | Giữ tốt thoi hội thoại & khoảng phụ đề (dòng 494–534), nhưng **va chạm nhẹ trên màn 16:9** (`left_stick` + `dpad` và `right_stick` + `btn_x` bị solver đẩy) và chưa hạ độ mờ các nút phụ `LB/RB/LT/RT/LS/RS`. Cần chỉnh tọa độ + giảm độ mờ phụ để giữ không gian điện ảnh. |
| **`STRATEGY`** | **Tinh chỉnh vừa** | Bảng 2×2 gọn (dòng 536–572), nhưng `opacities` đang rỗng hoàn toàn và `left_stick` + `dpad` (`0.09` vs `0.22`) chạm nhau nhẹ trên 16:9. Cần nới `dpad` sang `0.25` và giảm độ mờ `L3/R3/LT/RT`. |
| **`PLATFORMER`** | **Tinh chỉnh nhẹ** | Cặp `X+A` ngang chéo và thu nhỏ `RS` (dòng 412–451) **nên giữ**. Chỉ hạ `RT/RB` ở 2-ngón xuống `y=0.42/0.40` (dễ lướt/bám tường hơn `y=0.33`). |
| **`HORROR_STEALTH`** | **Tinh chỉnh nhẹ** | Bố cục tốt (dòng 647–685), chỉ mở rộng giảm độ mờ thêm cho `L3/R3/LB/RB` phù hợp cảnh tối và tách nhẹ `right_stick (0.69, 0.78)` khỏi `btn_x (0.82, 0.55)` cho 16:9. |
| **`SURVIVAL`** | **Giữ + sửa 16:9** | Bố cục tốt (dòng 611–645), chỉ dịch nhẹ `right_stick (0.68, 0.78)` để không chạm `btn_b` trên màn 16:9 và giảm nhẹ độ mờ `D-Pad/L3/R3`. |
| **`RPG`** | **Giữ + tinh chỉnh nhẹ** | Bố cục cân bằng (dòng 453–492), chỉ đẩy nhẹ `right_stick` sang `0.67` và `btn_x` sang `0.80` cho thoáng tay. |
| **`ACTION_ADVENTURE`** | **Giữ + tinh chỉnh nhẹ** | Bố cục ổn (dòng 372–410), giữ nguyên khung chính, tăng nhẹ độ rõ `R3` (khóa mục tiêu) và nới `dpad` sang `0.28`. |
| **`STANDARD`** | **Giữ + sửa 16:9** | Giữ thoi Xbox chuẩn (dòng 687–717), chỉ dịch nhẹ `right_stick (0.71 → 0.68)` và `btn_x (0.81 → 0.82)` để hết chạm nhẹ trên 16:9 (`ox = 4.5 dp`). |

**Các lỗi kỹ thuật nền phát hiện khi đối chiếu (nên xử lý ở giai đoạn G2b):**
1. Nhiều comment cũ trong `GamepadGenreFingerProfiles.kt` (dòng 8, 177, 289, 720, 762) và `VirtualGamepad.kt` (dòng 1817) vẫn ghi `"5 ngón"`.
2. Kích thước gốc của `custom_1..4` đang lệch giữa `SmartGamepadLayoutCatalog.kt` (`56×40 dp`) và `GamepadGenreFingerProfilesTest.kt` (`62×36 dp`), và test chưa khai báo `custom_3`, `custom_4` trong `baseSizesDp`.
3. `scripts/build_gamepad_layouts.py` vẫn đang dùng bộ 6 thể loại cũ (`FPS`, `RACING`, `FIGHTING`, `SPORTS`, `RPG_STRATEGY`, `STANDARD`), vẫn cho phép ẩn nút (`hiddenButtons`) và sinh `portraitOffsets`.

---

## 7. Danh sách Nguồn Đã Kiểm chứng

1. **Microsoft Learn — Xbox Game Development Kit (GDK): Touch Adaptation Kit (TAK) Layout & Ergonomics Guidelines** (nguyên tắc *Left/Right Wheels*, *Upper/Lower Slots*, cảnh báo không dùng *lower-center slot* trên màn ngang, độ trong suốt và phản hồi trạng thái): `learn.microsoft.com` (Gaming → GDK → Touch Adaptation Kit).
2. **Steven Hoober — *How Do Users Really Hold Mobile Devices?* (2013) & *Design for Fingers, Touch, and People*** (*UXmatters*): phân tích vùng cung ngón cái (Thumb Zone), sự dịch chuyển sang 2 tay sát mép ở màn ngang, kích thước tiếp xúc đầu ngón tay (~10–12 mm).
3. **Better xCloud — Custom Touch Control Layouts & Wiki** (`github.com/redphx/better-xcloud`, `wiki/How-to-create-custom-touch-control-layout`): kinh nghiệm ánh xạ tay cầm cảm ứng thực tế cho game Xbox Cloud Gaming.
4. **Phân tích HUD & điều khiển cảm ứng các tựa game di động tiêu biểu:**
   - *FPS:* Call of Duty: Mobile & PUBG Mobile (hướng dẫn 2/3/4-ngón claw: tách ngón trỏ trái bắn/ngắm, tách vùng ngắm và cung nút phải).
   - *Racing:* Asphalt, Real Racing 3, GRID Autosport (tách lái/ga, thanh trượt analog chống quay bánh/bó phanh).
   - *Fighting:* Street Fighter IV Champion Edition Mobile (lưới 6 nút máy thùng, nút macro bắt buộc `LP+LK` Ném và `MP+MK` Focus/Parry, D-Pad vuốt cung).
   - *Sports:* EA FC Mobile (`fifauteam.com`), eFootball Mobile (`efootballlab.com`), NBA 2K Mobile (quạt nút chuyền/sút/chọc khe và bài toán nút chạy nước rút).
   - *Action-RPG / Platformer / Survival / Horror / Sim / Strategy / Narrative:* Genshin Impact, Wuthering Waves, Diablo Immortal, Dead Cells Mobile, Minecraft Bedrock (`minecraft.net` — tách chạm nút khỏi xoay camera), ARK Mobile, Dead by Daylight Mobile (Fitts's Law cho nút phản xạ), Alien: Isolation Mobile, Microsoft Flight Simulator & Farming Simulator & XCOM & Civilization & Life is Strange trên Xbox Cloud Gaming (`xbox.com`, `clouddosage.com`, `flightsimulator.com`).

---

## 8. Những Điểm Còn Không Chắc — Cần Hỏi Chủ Dự án Trước Khi Code (G2b)

1. **Đua xe (`RACING`) 2 ngón — Vị trí phanh `LT`:**
   - *Phương án A (đề xuất trên):* Giữ `LT` (Phanh) ở mép trái trên Cần L (`0.08, 0.39`), `RT` (Ga) ở góc dưới-phải (`0.93, 0.72`). Ưu điểm: tách 2 bên dễ nhớ; nhược điểm: khó vừa đánh lái vừa rà phanh cùng 1 ngón cái trái.
   - *Phương án B (kiểu Real Racing 3 / GRID 2-bàn-đạp phải):* Đặt cả `LT` (Phanh) và `RT` (Ga) cạnh nhau ở góc dưới-phải để ngón cái trái chuyên đánh lái 100%, ngón cái phải chuyển qua lại giữa Phanh và Ga. Chủ dự án thích A hay B?
2. **Đi cảnh (`PLATFORMER`) — Ưu tiên `LS` hay `D-Pad` ngoài cùng bên trái?**
   - Danh sách `PLATFORMER` trong app có cả game 2D chuộng D-Pad (Hollow Knight, Celeste, Dead Cells) lẫn 3D chuộng Cần L (Crash Bandicoot, Ori, It Takes Two). Nên giữ `LS` ngoài trái + `D-Pad` to ở trong (như hiện tại), hay đảo `D-Pad` ra ngoài giống `FIGHTING`?
3. **Thể thao (`SPORTS`) — `RT` (Chạy nhanh) dạng `TOGGLE_HOLD`:**
   - Nên bật `TOGGLE_HOLD` **chỉ ở 2 ngón** (3/4 ngón giữ `NORMAL` vì ngón trỏ phải giữ `RT` trực tiếp rất mượt và ngắt tốc tức thì), hay bật `TOGGLE_HOLD` cho **cả 2/3/4 ngón**?
4. **Bắn súng (`FPS`) 3 ngón — Ngón trỏ trái bắn `RT` hay ngắm `LT`?**
   - Đa số người chơi CODM/PUBG 3-ngón dùng trỏ trái bấm **Bắn (`RT` qua `custom_1`)** ở góc ngoài cùng `(0.09, 0.16)` và `LT` (Ngắm) ở `(0.23, 0.16)`; bản hiện tại đặt `LT` ngoài cùng trên `(0.09, 0.16)` và `custom_1(RT)` bên dưới `(0.09, 0.34)`. Chủ dự án xác nhận đổi sang đưa `RT` lên góc ngoài cùng trên không?
5. **Bắn súng (`FPS`) 2 ngón — Chế độ `LT` (Ngắm):**
   - Ngoài nút gộp `custom_1 = LT+RT`, có nên đặt `btn_lt` ở 2-ngón sang `TOGGLE_HOLD` (chạm 1 lần giữ ống ngắm cho sniper/ngắm xa) hay giữ `NORMAL`?
6. **Đối kháng (`FIGHTING`) — Nút gộp `custom_3` & `custom_4`:**
   - Dùng ID `custom_3` (`X+A`) và `custom_4` (`Y+B`) như dự kiến ban đầu hay đánh số liên tục `custom_1` (`X+A`) và `custom_2` (`Y+B`) vì 5 ngón đã bị bỏ hẳn? (Lưu ý: trong `SmartGamepadLayoutCatalog.parseSingleProfile` dòng 543, parser JSON từ server tự đánh số tuần tự `custom_1`, `custom_2`… nên dùng `custom_1`/`custom_2` sẽ đồng nhất 100% giữa app và `sever-ravno`!).
7. **Mô phỏng (`SIMULATION`) — Chế độ `analogSwipe` & `LB/RB`:**
   - Xác nhận thanh dọc mép ngoài cho `LT/RT` (`w=0.86, h=1.58`, `analogSwipe=true`) ở cả 2/3/4 ngón, và giữ `LB/RB` ở chế độ `NORMAL` (tránh làm hỏng game đổi ô đồ bằng 1 bấm như Stardew Valley / Cities: Skylines)?
