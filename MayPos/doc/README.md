# POS Java và Android bếp — hợp đồng triển khai

Bản cập nhật 19/10/2026: giữ bằng chứng một chu kỳ POS–bếp–POS đã được người dùng xác nhận; mở triển khai UART/TFT hướng A theo [file09](09_UART_TFT.md). Quyết định/kế hoạch không là kết quả chạy thật; xem [nhật ký firmware](../../STM32_HienBill/doc/05_Kiem_Chung.md).

## 1. Phạm vi hiện tại

- Java 21 LTS, JavaFX 21.0.7, Maven; Android Kotlin 2.1.20, Jetpack Compose, minSdk 26 và SDK cộng đồng supabase-kt 3.1.4. Phiên bản đầy đủ và cách tích hợp ở [context ứng dụng](POS_Java_App_Context.md).
- Project hosted đã có: `lotjzhpkjjegffhrqvbw`. Người dùng đã chạy migration/gán ba Auth roles/email confirmed; ảnh xác nhận **17 read-only + 25 workflow checks PASS** (JWT login và RPC nghiệp vụ). Cấu hình công khai ở [client-config](../supabase/client-config.json). Java POS triển khai tại [java-pos](../java-pos/README.md); kết quả build/UI và giới hạn Realtime ở [file05](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md), không đồng nhất API PASS với hai app đã nghiệm thu.
- **Người dùng đã xác nhận một chu kỳ UI bình thường thành công:** Java “Xác nhận nhận tiền” → bếp tự động cập nhật đơn → bếp “Làm xong” → Java “Đã giao món, hoàn tất”. Happy path POS–bếp–POS cơ bản đã được chấp nhận, không phải trợ lý chạy lại; không có mã đơn được cung cấp. Xem [file05 §11](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận).
- Android tại [android-kitchen](../android-kitchen/README.md) đã triển khai/build/cài và mở thật. Lượt quan sát trước chu kỳ hoàn chỉnh thấy board đăng nhập, **Trực tiếp**, 2 đơn Đang làm đã nhận và 1 đơn Chờ giao đã xong; giữ lịch sử tại [file05 §9](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#9-triển-khai-android-bếp). Chu kỳ mới ở §11 bổ sung proof happy path, không suy mọi event/reconnect PASS; không gọi unit-test NO-SOURCE là tests PASS.
- Đợt UI Bếp thống nhất xanh ngọc đã build và smoke emulator API36 với fixture RAM:
  **97 kiểm tra PASS** trên phone/tablet/font150%; không Auth/RPC hosted.
  Xem [file05 §12](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#12-thiết-kế-lại-ui-android-bếp-theo-theme-chung);
  không cộng số này vào unit tests hoặc chu kỳ nghiệp vụ người dùng.
- Bằng chứng lịch sử: IntelliJ `Launcher.java` tạo `DH20261015-0002` (7 × Mì tôm, 70.000đ), ảnh tiếp theo `DH20261015-0003` (1 × Mì tôm, 10.000đ) đã thanh toán. Realtime ảnh cũ lỗi HTTP401 đã sửa; hosted POS authenticated join/snapshot signal PASS, 11 tests PASS; [nhật ký mục08](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#8-sửa-lỗi-realtime-và-nhãn-thanh-toán). Không gán các mã này cho chu kỳ mới. Raw event delivery/reconnect vẫn cần kiểm chứng riêng.
- Đúng năm bảng nghiệp vụ `public.danh_muc_mon`, `public.mon`, `public.bill`, `public.chi_tiet_bill`, `public.tien_trinh_bep`; thêm `private.app_roles` **chỉ cho phân quyền kỹ thuật**, không phải bảng nghiệp vụ thứ sáu.
- Supabase Auth email/password với vai trò kỹ thuật `pos`, `kitchen`, `admin`; quản trị menu bằng đăng nhập lại tài khoản admin, thay hoàn toàn “key quản trị” mơ hồ. Không quản lý nhân sự/phân ca.
- REST để đọc có RLS; RPC để ghi nguyên tử. Java gửi snapshot món/tên/giá/lượng, server tính tổng, không so giá menu. `ma_xac_nhan` UUID ổn định chống thanh toán trùng.
- Android đọc projection không tiền, nhận đơn sau khi sẵn sàng hiển thị và làm xong do nhân viên bấm. Postgres Changes chỉ `tien_trinh_bep`; subscribe rồi snapshot khi mở/kết nối lại.
- **UART/TFT được mở riêng từ 19/10/2026**, Java gửi dữ liệu có cấu trúc, STM32 vẽ tiếng Việt. MQTT/dock, RF/thẻ và loa tiếp tục hoãn. Thanh toán vẫn `p_ma_the = null`, không giữ/cấp/trả thẻ, không chờ COM/TFT ACK để bán hoặc hoàn tất.
- Không bán offline, DB nghiệp vụ thứ hai, ghi kép, dashboard doanh thu, tự xác nhận ngân hàng, sửa/hủy đơn đã thanh toán hoặc recovery phân tán.

## 2. Thứ tự đọc

| File | Nội dung |
|---|---|
| [01 — Nguồn và quyết định](01_Huong_Dan_Nguon_Va_Quyet_Dinh.md) | Quyền chọn kỹ thuật, thứ tự nguồn, quyết định bị thay thế |
| [02 — Kiến trúc và phạm vi](02_Tong_Quan_Kien_Truc_Va_Pham_Vi.md) | Kiến trúc Java/Android hiện tại và khối vật lý tương lai |
| [03 — Nghiệp vụ/UI/trạng thái](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md) | §1–7 nghiệp vụ/lifecycle; §8 token chung và Java fullscreen; §9 Kitchen modules/state/grid/accessibility, nguồn KDS và tiêu chí chấp nhận |
| [04 — Dữ liệu/API](04_Du_Lieu_Va_Giao_Tiep.md) | Schema, chữ ký RPC thật, JSON, quyền, thời gian |
| [Context ứng dụng Java/Android](POS_Java_App_Context.md) | SDK pin, source map §4 cho KitchenApp/KitchenTheme/KitchenScreen(state + callbacks), trách nhiệm client/Auth/HTTP/Realtime |
| [05 — Triển khai và kiểm chứng](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md) | Bằng chứng backend/Java/Android, phạm vi đã cho phép và checklist nghiệm thu mobile còn lại |
| [06 — Báo cáo và prompt](06_Huong_Dan_Viet_Bao_Cao_Va_Prompt.md) | Cách ghi bằng chứng, handoff UI §3.1 và prompt tiếp tục Kitchen §7, không mở lại lựa chọn/API |
| [07 — Hợp đồng Supabase](07_Dinh_Huong_Supabase_ServerPos.md) | Cutover, bảo mật và ranh giới trách nhiệm |
| [08 — GitHub và bàn giao](08_GitHub_Va_Ban_Giao_Ung_Dung.md) | Quy trình Git dùng chung, checklist source/config/build/DB cho hai app |
| [09 — UART/TFT](09_UART_TFT.md) | Tích hợp Java, COM7 cấu hình được, vòng đời bill/trạng thái và giới hạn kiểm chứng |
| [Hướng dẫn database](../supabase/README.md) | Migration SQL, tạo hosted project, Auth UUID/gán role, triển khai và kiểm chứng DB |
| [Chạy Java POS](../java-pos/README.md) | Launcher Windows, cấu hình công khai, thao tác bán hàng/menu, phạm vi và ngoại lệ |
| [Chạy Android bếp](../android-kitchen/README.md) | Android Studio, SDK35, Gradle JDK17/21, đăng nhập kitchen riêng tư và trách nhiệm source |

## 3. Nguồn và trạng thái bằng chứng

Quyết định người dùng mới nhất và migration/API thực tế là nguồn ưu tiên. Bộ này và [root doc](../../doc/README.md) / [context hệ thống](../../doc/POS_FB_System_Context.md) được cập nhật đồng bộ cho hợp đồng hiện tại; hạn chế cũ “không sửa root doc” đã hết hiệu lực. Root còn giữ bối cảnh học thuật/phần cứng tương lai. Thiết kế tám bảng, DB thiết bị, key admin cũ hoặc bắt buộc dock không còn điều khiển triển khai.

Repository chung là [TranQuang06/MayPOS](https://github.com/TranQuang06/MayPOS), gốc chứa cả hai bộ tài liệu và module ứng dụng. Tuân thủ [quy trình GitHub chung](../../doc/13_Quy_Trinh_GitHub_Va_Phien_Ban.md) và [checklist bàn giao ứng dụng](08_GitHub_Va_Ban_Giao_Ung_Dung.md); không tạo Git riêng trong module, không coi push là deploy Supabase.

Phải tách ba loại: **quyết định kỹ thuật đã chọn**, **artifact thực sự có trong repo**, **triển khai/kiểm chứng thực sự quan sát**. Bằng chứng DB chỉ lấy từ README database/log tương ứng; kế hoạch kiểm thử trong file 05 không phải kết quả. Việc đọc tài liệu SDK không chứng minh ứng dụng đã build hay Realtime đã kết nối.

Đường đọc cho thiết kế/triển khai UI:

1. **Hợp đồng:** [file03 §8.2](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#82-hệ-thị-giác-thống-nhất-pos-và-kitchen)
   là bảng token MayPos light-jade duy nhất; §8.3 giữ Java fullscreen riêng và
   Android adaptive/rotation/insets, không tạo hai theme xung đột.
2. **Nghiên cứu và spec Kitchen:** [file03 §9](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#9-thiết-kế-android-kitchen-tiếp-nối-pos)
   liên kết nguồn/ảnh Toast, Square, Lightspeed; phân biệt điều học và không áp.
   Đây là mẫu KDS thực đã kiểm tra, **không có chứng cứ xếp hạng “top trending”**.
3. **Source:** [context §4 và source map](POS_Java_App_Context.md#4-công-nghệ-đã-chọn)
   trỏ tới Activity/UI/ViewModel/data/config; renderer KitchenScreen nhận state
   và callbacks, không nhận trách nhiệm API/Auth/receive của ViewModel/repository.
4. **Bằng chứng:** [file05](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md) là nhật ký runtime/
   checklist; [file03 §8.5–8.6](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#85-lịch-sử-smoke-ui-đợt-đầu--bố-cục-cửa-sổ-đã-được-thay-bởi-86)
   giữ lịch sử Java (11 tests, smoke fullscreen42 assertions bằng fixture RAM).
   UI Bếp mới có proof riêng ở [file05 §12](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#12-thiết-kế-lại-ui-android-bếp-theo-theme-chung):
   build và device smoke fixture, không đóng checklist API/lifecycle hosted.

Thứ tự nguồn khi có khác biệt: yêu cầu người dùng mới nhất → nghiệp vụ/API thực
và migration → hợp đồng thiết kế file03 → source hiện có; kết quả chỉ được công bố
từ bằng chứng thực tương ứng, không suy từ thứ tự này. Mẫu hãng ngoài không là
nguồn thay đổi RPC/state machine hoặc thêm phạm vi kinh doanh.

## 4. Phần vật lý tương lai

Mục tiêu đề tài vẫn gồm loa độc lập, TFT, dock và dự kiến 3–5 thẻ. Giai đoạn tương lai giữ Java–dock trực tiếp MQTT và trạng thái phiên RAM; không có bảng/lệnh/ACK thiết bị trong Supabase. `ma_the` chỉ là nhãn lịch sử, không bằng chứng vật lý. Khi thật sự tích hợp mới áp dụng chọn/giữ/cấp/gọi/dừng/trả và đối chiếu sau restart; **không thêm mock dock, cờ “đã trả” giả hoặc gating phần cứng vào giai đoạn này**.

## 5. Tiếp tục với mobile đã có

1. Mở `MayPos/android-kitchen` bằng Android Studio, dùng SDK Platform35/Build Tools35.0.0 và Gradle JDK17 hoặc21; **không tạo project mới hoặc chạy lại migration**.
2. Build từ thư mục đó bằng `.\gradlew.bat :app:assembleDebug`; APK debug ở `app/build/outputs/apk/debug/app-debug.apk`. Đây chưa phải bản release ký để phân phối.
3. Public config lấy từ `MayPos/supabase/client-config.json` lúc build. Sửa URL/key/email phải build và cài lại APK; mật khẩu không nằm trong config.
4. Không yêu cầu đăng nhập lại hoặc lặp chu kỳ đã được người dùng xác nhận để xác minh. Nếu phiên thực sự cần đăng nhập cho công việc mới, nhập mật khẩu riêng trên Android; “Chờ giao” vẫn chỉ là bếp đã xong.
5. Tiếp tục các tình huống còn lại theo [file05 §10](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#10-checklist-nghiệm-thu-phần-mobile-còn-lại), đối chiếu §11. Quyền cũ cho trợ lý nhận/làm xong một đơn nhưng không tự POS complete là lịch sử; người dùng nay đã tự hoàn tất POS. Ghi dữ liệu mới ngoài phạm vi vẫn cần được cho phép.
6. Khi tiếp tục giao diện, dùng [prompt UI file06 §7](06_Huong_Dan_Viet_Bao_Cao_Va_Prompt.md#7-prompt-tiếp-tục-ui-android-theo-hợp-đồng-thống-nhất)
   và [tiêu chí file03 §9.5](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#95-khả-năng-tiếp-cận-và-checklist-triển-khai-hẹp):
   tab dưới840dp hoặc fontScale >1.3; còn lại hai làn, mỗi làn lazy adaptive grid.
   Giữ full-snapshot ready-frame trước auto receive, không gắn nhận đơn vào
   card/viewport và không thay nghiệp vụ vì redesign. Ghi evidence UI mới riêng
   khi thực quan sát; không chạy lại happy path chỉ để xác nhận.

Chi tiết source/lifecycle ở [file02](02_Tong_Quan_Kien_Truc_Va_Pham_Vi.md) và [file03 §7](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#7-vòng-đời-và-lỗi-tối-thiểu-của-android-đã-hiện-thực); cách chạy/cài APK ở [Android README](../android-kitchen/README.md).
