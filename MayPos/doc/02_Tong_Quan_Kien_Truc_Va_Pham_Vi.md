# 02. Kiến trúc và phạm vi triển khai

[Chỉ mục](README.md) · [Quyết định](01_Huong_Dan_Nguon_Va_Quyet_Dinh.md) · [Database/setup](../supabase/README.md)

## 1. Bài toán và hai giai đoạn

Khách tự đến quầy đặt/nhận món; thu ngân vẫn nhập bill, tự đối chiếu chuyển khoản và hoàn tất. Một cửa hàng, một POS, một Android ở bếp. Mục tiêu đề tài còn có loa/TFT/dock và dự kiến 3–5 thẻ, **không phải phần cứng đã chế tạo**.

**Hiện tại:** Java POS và Android bếp đã triển khai/build/chạy thật. Người dùng xác nhận **một chu kỳ UI bình thường hoàn tất**: Java “Xác nhận nhận tiền” → bếp tự động cập nhật đơn → bếp “Làm xong” → Java “Đã giao món, hoàn tất”. Happy path POS–bếp–POS cơ bản đã được chấp nhận; không phải trợ lý chạy lại, không có mã đơn được cung cấp. [File05 §11](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận) ghi bằng chứng và giới hạn; quan sát board ở §9 là lịch sử trước chu kỳ này. Không MQTT/dock/UART/RF runtime.

**Tương lai:** tích hợp thiết bị thật, vẫn giữ cloud chỉ đơn/menu/bếp. Việc tạm hoãn không xóa mục tiêu phần cứng và không cho phép đẩy dữ liệu/lệnh thiết bị lên database.

## 2. Kiến trúc hiện tại

```mermaid
flowchart LR
    POS[Java 21 / JavaFX POS]
    AND[Android Kotlin / Compose bếp]
    AUTH[Supabase Auth]
    API[PostgREST đọc / RPC ghi]
    DB[(PostgreSQL: 5 bảng nghiệp vụ + private app_roles)]
    RT[Postgres Changes: tien_trinh_bep]
    POS -->|Email/password| AUTH
    AND -->|Email/password| AUTH
    POS <-->|HTTPS + JWT| API
    AND <-->|Projection và RPC bếp + JWT| API
    API <--> DB
    DB --> RT
    RT -->|WSS + JWT| POS
    RT -->|WSS + JWT| AND
```

Project hosted `lotjzhpkjjegffhrqvbw` có hosted 17 read-only + 25 workflow checks PASS theo ảnh người dùng (JWT/RPC). Ảnh IntelliJ `DH20261015-0002` và lỗi Realtime là bằng chứng lịch sử trước sửa HTTP401; hosted POS authenticated join/snapshot signal sau sửa PASS. Chu kỳ UI thành công mới không có định danh, không gán cho mã đơn cũ. Raw INSERT/UPDATE/ended, reconnect dài hạn và mọi tình huống hai app chưa được suy ra từ happy path; giữ các kiểm chứng còn lại tại file05 §10.

| Thành phần | Trách nhiệm hiện tại |
|---|---|
| Java POS | Menu, nháp RAM, snapshot thanh toán, Auth/re-auth admin, theo dõi bếp, hoàn tất, lịch sử |
| Android bếp | Đọc projection không tiền; sẵn hiển thị mới nhận; nhân viên bấm Xong |
| Auth | Đăng nhập email/password, JWT/refresh; danh tính kỹ thuật, không nhân sự |
| PostgREST | REST đọc theo RLS, gọi RPC theo EXECUTE + kiểm tra role |
| PostgreSQL | Ràng buộc/transaction/idempotency; tổng server; lưu trạng thái đơn/bếp |
| Realtime | Tín hiệu thay đổi tiến trình, không ACK bếp và không queue bền vững |

ServerPos là trách nhiệm trong Java, không một HTTP server/process riêng. Java gọi API trực tiếp bằng JDK HttpClient/WebSocket; Android dùng SDK cộng đồng supabase-kt. Không app kết nối PostgreSQL bằng database password.

## 3. Dữ liệu và phân quyền

Năm bảng nghiệp vụ: `public.danh_muc_mon`, `public.mon`, `public.bill`, `public.chi_tiet_bill`, `public.tien_trinh_bep`. `private.app_roles(user_id, role)` liên kết `auth.users` chỉ hỗ trợ `pos/kitchen/admin`; không bảng thẻ/cấu hình/lệnh.

- `pos` và `admin`: đọc menu/đơn/chi tiết/tiến trình, RPC thanh toán/hoàn tất; admin thêm quyền RPC menu.
- `kitchen`: đọc tiến trình và `rpc_doc_don_bep`, gọi nhận/xong; không đọc raw bill/chi tiết/menu chứa tiền, không POS/menu writes.
- `anon` hoặc Auth user chưa được gán role: không dữ liệu nghiệp vụ.
- Không client INSERT/UPDATE/DELETE trực tiếp, kể cả admin. Role được quản trị deployment gán qua SQL với UUID Auth thật.

Nháp/hủy trước thanh toán ở Java RAM, chưa có row cloud. Thanh toán tạo `bill` + các `chi_tiet_bill` + một `tien_trinh_bep` trong transaction, bắt đầu `DA_THANH_TOAN`. `CHO_THANH_TOAN`/`DA_HUY` nằm trong miền schema nhưng chưa có RPC tạo/hủy row nháp. Bếp nhận không đổi status Bill; xong đổi `BEP_DA_XONG`; hoàn tất đổi `HOAN_TAT` và `ket_thuc_luc` nguyên tử. Hai timestamp bếp chỉ nằm ở tiến trình.

## 4. Hợp đồng mạng hiện tại

- API đọc và RPC qua HTTPS: URL project, publishable/anon key và Bearer JWT; endpoint/chữ ký ở [file 04](04_Du_Lieu_Va_Giao_Tiep.md).
- Realtime WSS chỉ `public.tien_trinh_bep`. Join/rejoin thành công luôn yêu cầu snapshot mới; Android còn đọc snapshot HTTP độc lập khi vào foreground để không phải đợi WSS trước khi hiển thị/nhận đơn. Không replay hoặc merge engine phân tán.
- RLS cho approved roles đọc cả row tiến trình kết thúc, để UPDATE hoàn tất không biến mất trước khi UI nhận. Snapshot/UI lọc `ket_thuc_luc IS NULL`, không áp active-only vào quyền/subscription.
- Request HTTP/Auth lỗi không được báo đã lưu/xong khi chưa có kết quả hoặc readback xác nhận. Realtime mất nhưng REST/RPC còn hoạt động vẫn cho Refresh và thao tác hợp lệ; live badge không đại diện health của API. Không giả thành công hoặc tạo queue offline.
- Commit thanh toán chưa rõ: giữ cùng UUID/payload nháp đóng băng, đọc/gửi lại cùng xác nhận. Java restart tải lại đơn đã lưu, không hứa phục hồi nháp RAM hoặc unknown request mất UUID.

## 5. UI và cấu trúc ứng dụng

Giữ UI tối thiểu: menu theo danh mục, bill một ghi chú, đơn phục vụ, lịch sử, menu quản trị; bếp danh sách/chi tiết với Nhận tự động và Xong thủ công. Không màn hình thẻ/broker/COM giả, không bảng doanh thu hay ngoại lệ.

Java tách UI → dịch vụ nghiệp vụ → Auth/API/Realtime. Network async không chặn JavaFX Application Thread; kết quả cập nhật bằng `Platform.runLater`, đối chiếu mã đơn/UUID để không ghi đè nháp mới. Android dùng ViewModel/coroutines/StateFlow, SDK Auth/Postgrest/Realtime; không Room hoặc DB nghiệp vụ cục bộ.

Android source và cách mở Android Studio/SDK35/Gradle JDK17 hoặc21: [Android README](../android-kitchen/README.md). [MainActivity.kt](../android-kitchen/app/src/main/java/vn/maypos/kitchen/MainActivity.kt) nối lifecycle và Compose; [KitchenApp.kt](../android-kitchen/app/src/main/java/vn/maypos/kitchen/ui/KitchenApp.kt) dựng login/phone tab/tablet từ840dp hai cột; [KitchenViewModel.kt](../android-kitchen/app/src/main/java/vn/maypos/kitchen/ui/KitchenViewModel.kt) giữ StateFlow, phiên/pending/version/foreground và ready-frame; [KitchenRepository.kt](../android-kitchen/app/src/main/java/vn/maypos/kitchen/data/KitchenRepository.kt) giữ Auth/REST/RPC/Realtime; [KitchenModels.kt](../android-kitchen/app/src/main/java/vn/maypos/kitchen/data/KitchenModels.kt) chứa projection không tiền; [KitchenConfig.kt](../android-kitchen/app/src/main/java/vn/maypos/kitchen/config/KitchenConfig.kt) đọc public assets. Token chỉ RAM, SDK log tắt. SDK sở hữu Phoenix/heartbeat; guard transport SDK3.1.4 chặn reconnect tách rời sau stop, không protocol engine thứ hai.

Admin re-auth mở phiên quản trị menu rõ ràng; logout kết thúc admin, trở về phiên POS hợp lệ hoặc yêu cầu POS đăng nhập lại, không xóa nháp. Không lưu master key hoặc tự admin lần mở sau. SDK versions/pin đầy đủ tại [context](POS_Java_App_Context.md).

## 6. Kiến trúc thiết bị tương lai — không prerequisite hiện tại

| Khối tương lai | Vai trò/ranh giới giữ lại |
|---|---|
| Mosquitto + HiveMQ MQTT Client | MQTT Java–ESP32 dock trực tiếp, không Android bếp |
| Dock STM32–ESP32 | Cấp đúng thẻ Java chọn; sensor/nhân viên xác nhận; gọi/dừng RF |
| Thẻ STM8–nRF24L01+ | Rung/còi/nút dừng, vẫn nhận RF lúc rung; dừng không đồng nghĩa trả |
| STM32–TFT + jSerialComm | UART hiển thị bill/thông tin thanh toán |
| ESP32 loa–SePay | Đọc tiền độc lập; không giao dịch vào Java/MQTT/Supabase |

Java tương lai giữ khả dụng/ánh xạ/lần cấp/vòng chọn/cache/thứ tự trong RAM. Không lưu thiết bị lên Supabase, không RPC CAP/GOI/DUNG/TRA. `ma_the` chỉ nhãn, hiện `NULL`; không dựng mapping từ lịch sử. MQTT QoS 1/không retained không bảo đảm exactly-once qua restart. Lắp nguồn/đấu dây/khe/cảm biến/nút/RF/firmware/timeout chưa triển khai và không do bộ này tự chọn.

## 7. Ngoài phạm vi

Không nhiều quầy/bếp/chi nhánh, nhân sự/phân ca, kho/nguyên liệu, dashboard/doanh thu, e-invoice, voucher/giảm giá, QR/in bill/tiền mặt chưa duyệt, hủy/hoàn tiền sau thanh toán, tự ghép ngân hàng, bán offline, local DB thứ hai hoặc recovery phân tán. Phần vật lý tương lai không có sạc dock, giám sát pin, xử lý kẹt cơ khí hoặc tự nhận diện đặt sai khe.
