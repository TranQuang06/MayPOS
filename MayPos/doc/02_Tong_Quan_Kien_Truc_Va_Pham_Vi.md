# 02. Kiến trúc và phạm vi triển khai

[Chỉ mục](README.md) · [Quyết định](01_Huong_Dan_Nguon_Va_Quyet_Dinh.md) · [Database/setup](../supabase/README.md)

## 1. Bài toán và hai giai đoạn

Khách đặt/nhận món tại quầy, thu ngân nhập bill/giao món; một cửa hàng, một POS, một Android bếp. Nhánh UART/TFT giữ riêng. Hai phương thức có mã Java/ESP32; sau cutover User API v1/UART revision 2, người dùng xác nhận khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận theo nhật ký §19. Không suy mọi reconnect/restart/burst đều đạt; dock/RF và 3–5 thẻ vẫn hoãn.

**Đã có bằng chứng:** Java POS và Android bếp đã triển khai/build/chạy thật; người dùng xác nhận một chu kỳ UI **xác nhận tiền thủ công** → bếp tự cập nhật/nhận → làm xong → POS giao món/hoàn tất. Giữ bằng chứng và giới hạn tại [file05 §11](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận); không coi đây là bằng chứng SePay tự thanh toán. Nhánh Java → UART → STM32 → TFT triển khai theo [file09](09_UART_TFT.md), kết quả thực ghi riêng trong nhật ký firmware.

Tiền mặt giữ nút thu ngân xác nhận; chuyển khoản tự RPC khi một giao dịch mới đúng tài khoản/phiên đủ tổng. Cutover 10/11 dùng **SePay User API v1/account_number và UART revision 2** theo [khối loa](../../doc/08_Loa_Chuyen_Khoan.md)/[giao thức](../../doc/07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1). Source đã có, bằng chứng mới tại nhật ký §19; §16–18 giữ lịch sử. Không dùng proof bản thử độc lập để tuyên bố auto-payment tới bếp.

**Vẫn hoãn:** MQTT/dock/RF/thẻ. Cloud chỉ đơn/menu/bếp; không đẩy lệnh hoặc dữ liệu thiết bị vào database.

## 2. Kiến trúc phần mềm đã triển khai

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

### 2.1. Luồng v1 hiện hành — source và happy path được người dùng xác nhận theo §19

```mermaid
flowchart LR
    BANK["SePay User API v1"]
    ESP["ESP32 loa: Wi-Fi / HTTPS"]
    JAVA["Java POS: phiên và quyết định đủ tiền"]
    RPC["RPC thanh toán hiện có"]
    KITCHEN["Android bếp: luồng hiện có sau commit"]
    AUDIO["MAX98357A I2S + loa"]
    BANK -->|Giao dịch tiền vào| ESP
    ESP -->|USB-UART riêng: transaction| JAVA
    JAVA -->|UART: cấu hình / điều khiển phiên| ESP
    ESP --> AUDIO
    JAVA -->|UUID và snapshot đã khóa| RPC
    RPC -->|Chỉ sau commit| KITCHEN
```

- Chỉ một bill chờ; khóa snapshot món/giá/lượng/ghi chú, tổng và `ma_xac_nhan`. Phương thức, phiên và transaction ID ở client RAM; không thêm schema/RPC/cột phương thức, không tuyên bố server kiểm chứng ngân hàng.
- `TIEN_MAT` giữ nút xác nhận đã nhận tiền và không phụ thuộc loa. `CHUYEN_KHOAN` không có nút đó: ESP32 lấy baseline SePay và mốc mở tin cậy trước khi Java báo sẵn sàng. Loại giao dịch cũ, tiền ra, sai tài khoản/phiên và ID đã xét; một khoản tiền vào mới `>=` tổng mới đủ. Không cộng dồn khoản nhỏ, dùng dư cho bill sau hoặc tự hoàn tiền.
- Không yêu cầu khách nhập mã bill. Session/transaction ID chỉ nội bộ và chống lặp. Người dùng chấp nhận rủi ro tiền người khác đủ lớn trong phiên bị ghép nhầm; so tiền không chứng minh đúng người gửi.
- Java dành riêng transaction cho UUID/snapshot **trước RPC**. RPC unknown giữ cả ba, chặn bill mới/hủy/chuyển tiền mặt; chỉ đối chiếu/retry cùng danh tính. Bếp chỉ nhận đơn sau commit nguyên tử, không theo tiếng loa hoặc ACK UART.
- Sau nhận tiền, kể cả chưa đủ, không hủy/chuyển tiền mặt. Trước nhận tiền phải đóng phiên có kết quả rõ và xử lý sự kiện cạnh tranh; đóng chưa rõ giữ khóa. Khoản đến muộn không được áp bill sau.
- Mất Wi-Fi/UART nhưng còn phiên: giữ bill và đọc bù đúng phiên/ID. Restart mất RAM/đổi boot: chặn auto và kiểm tra thủ công ngoài auto; không dựng lại phiên từ giao dịch mới nhất, không tự thiết kế nút override chuyển khoản hoặc hứa recovery/exactly-once.

API v1 đọc since_id bao gồm ID mốc, baseline/cửa sổ hữu hạn; không có phân trang v2. Tràn/chạm giới hạn khi đọc mới/đối chiếu chặn auto. Mốc thời gian và mở/đóng theo nguồn chuẩn; polling 6 giây không phải SLA. Audio/UART/RPC là các kết quả độc lập.

## 3. Dữ liệu và phân quyền

Năm bảng nghiệp vụ: `public.danh_muc_mon`, `public.mon`, `public.bill`, `public.chi_tiet_bill`, `public.tien_trinh_bep`. `private.app_roles(user_id, role)` liên kết `auth.users` chỉ hỗ trợ `pos/kitchen/admin`; không bảng thẻ/cấu hình/lệnh.

- `pos` và `admin`: đọc menu/đơn/chi tiết/tiến trình, RPC thanh toán/hoàn tất; admin thêm quyền RPC menu.
- `kitchen`: đọc tiến trình và `rpc_doc_don_bep`, gọi nhận/xong; không đọc raw bill/chi tiết/menu chứa tiền, không POS/menu writes.
- `anon` hoặc Auth user chưa được gán role: không dữ liệu nghiệp vụ.
- Không client INSERT/UPDATE/DELETE trực tiếp, kể cả admin. Role được quản trị deployment gán qua SQL với UUID Auth thật.

Nháp/hủy trước thanh toán ở Java RAM, chưa có row cloud. Với thiết kế chuyển khoản, chỉ được hủy/đổi tiền mặt trước nhận tiền và sau đóng phiên rõ; đã nhận kể cả chưa đủ hoặc RPC unknown không được dùng hủy để thoát. Thanh toán tạo `bill` + các `chi_tiet_bill` + một `tien_trinh_bep` trong transaction, bắt đầu `DA_THANH_TOAN`. `CHO_THANH_TOAN`/`DA_HUY` nằm trong miền schema nhưng chưa có RPC tạo/hủy row nháp. Bếp nhận không đổi status Bill; xong đổi `BEP_DA_XONG`; hoàn tất đổi `HOAN_TAT` và `ket_thuc_luc` nguyên tử. Hai timestamp bếp chỉ nằm ở tiến trình.

## 4. Hợp đồng mạng hiện tại

- API đọc và RPC qua HTTPS: URL project, publishable/anon key và Bearer JWT; endpoint/chữ ký ở [file 04](04_Du_Lieu_Va_Giao_Tiep.md).
- Realtime WSS chỉ `public.tien_trinh_bep`. Join/rejoin thành công luôn yêu cầu snapshot mới; Android còn đọc snapshot HTTP độc lập khi vào foreground để không phải đợi WSS trước khi hiển thị/nhận đơn. Không replay hoặc merge engine phân tán.
- RLS cho approved roles đọc cả row tiến trình kết thúc, để UPDATE hoàn tất không biến mất trước khi UI nhận. Snapshot/UI lọc `ket_thuc_luc IS NULL`, không áp active-only vào quyền/subscription.
- Request HTTP/Auth lỗi không được báo đã lưu/xong khi chưa có kết quả hoặc readback xác nhận. Realtime mất nhưng REST/RPC còn hoạt động vẫn cho Refresh và thao tác hợp lệ; live badge không đại diện health của API. Không giả thành công hoặc tạo queue offline.
- Commit thanh toán chưa rõ: giữ cùng UUID/payload nháp đóng băng, đọc/gửi lại cùng xác nhận. Java restart tải lại đơn đã lưu, không hứa phục hồi nháp RAM hoặc unknown request mất UUID.

## 5. UI và cấu trúc ứng dụng

Giữ UI đã triển khai: menu theo danh mục, bill một ghi chú, đơn phục vụ, lịch sử, menu quản trị; bếp danh sách/chi tiết với Nhận tự động và Xong thủ công. Thiết kế 04/11 bổ sung chọn tiền mặt/chuyển khoản, trạng thái phiên và cấu hình cổng loa/Wi-Fi (SePay); UI Java thật đã được kiểm tra local tại [file05 §16](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#16-triển-khai-java-và-esp32-ngày-04112026). Không màn hình thẻ/broker/COM giả, không bảng doanh thu hay ngoại lệ.

Java tách UI → dịch vụ nghiệp vụ → Auth/API/Realtime. Network async không chặn JavaFX Application Thread; kết quả cập nhật bằng `Platform.runLater`, đối chiếu mã đơn/UUID để không ghi đè nháp mới. Android dùng ViewModel/coroutines/StateFlow, SDK Auth/Postgrest/Realtime; không Room hoặc DB nghiệp vụ cục bộ.

Android source và cách mở Android Studio/SDK35/Gradle JDK17 hoặc21: [Android README](../android-kitchen/README.md). [MainActivity.kt](../android-kitchen/app/src/main/java/vn/maypos/kitchen/MainActivity.kt) nối lifecycle và Compose; [KitchenApp.kt](../android-kitchen/app/src/main/java/vn/maypos/kitchen/ui/KitchenApp.kt) dựng login/phone tab/tablet từ840dp hai cột; [KitchenViewModel.kt](../android-kitchen/app/src/main/java/vn/maypos/kitchen/ui/KitchenViewModel.kt) giữ StateFlow, phiên/pending/version/foreground và ready-frame; [KitchenRepository.kt](../android-kitchen/app/src/main/java/vn/maypos/kitchen/data/KitchenRepository.kt) giữ Auth/REST/RPC/Realtime; [KitchenModels.kt](../android-kitchen/app/src/main/java/vn/maypos/kitchen/data/KitchenModels.kt) chứa projection không tiền; [KitchenConfig.kt](../android-kitchen/app/src/main/java/vn/maypos/kitchen/config/KitchenConfig.kt) đọc public assets. Token chỉ RAM, SDK log tắt. SDK sở hữu Phoenix/heartbeat; guard transport SDK3.1.4 chặn reconnect tách rời sau stop, không protocol engine thứ hai.

Admin re-auth mở phiên quản trị menu rõ ràng; logout kết thúc admin, trở về phiên POS hợp lệ hoặc yêu cầu POS đăng nhập lại, không xóa nháp. Không lưu master key hoặc tự admin lần mở sau. SDK versions/pin đầy đủ tại [context](POS_Java_App_Context.md).

## 6. Kiến trúc thiết bị — TFT hiện có, loa tích hợp đã duyệt, dock/thẻ hoãn

| Khối | Vai trò/ranh giới |
|---|---|
| Mosquitto + HiveMQ MQTT Client | Tương lai: MQTT Java–ESP32 dock trực tiếp, không Android bếp |
| Dock STM32–ESP32 | Tương lai: cấp đúng thẻ Java chọn; sensor/nhân viên xác nhận; gọi/dừng RF |
| Thẻ STM8–nRF24L01+ | Tương lai: rung/còi/nút dừng, vẫn nhận RF lúc rung; dừng không đồng nghĩa trả |
| STM32–TFT + jSerialComm | F103C8 v3/ST7789 240×320, USART2/binary1; Java tự nhận `STM32_TFT`/UID96/nonce trên COM bất kỳ, [hợp đồng](09_UART_TFT.md). Mất TFT không khóa nghiệp vụ, không COM7 cố định/tắt màn để dùng loa |
| ESP32 loa–SePay + USB-UART riêng + MAX98357A | SePay User API v1, account_number, UART revision 2; không Supabase/bếp trực tiếp, không TFT/QR khối loa. Kết quả cutover theo nhật ký §19, không gán proof v2 cũ sang v1 |

Java tương lai giữ khả dụng/ánh xạ/lần cấp/vòng chọn/cache/thứ tự trong RAM. Không lưu thiết bị lên Supabase, không RPC CAP/GOI/DUNG/TRA. `ma_the` chỉ nhãn, hiện `NULL`; không dựng mapping từ lịch sử. MQTT QoS 1/không retained không bảo đảm exactly-once qua restart. Lắp nguồn/đấu dây/khe/cảm biến/nút/RF/firmware/timeout chưa triển khai và không do bộ này tự chọn.

Một discovery Java tự tìm hai role `STM32_TFT` và `ESP32_SPEAKER`, xác minh nonce/UID/wire rồi trao mỗi handle cho đúng consumer, không chọn COM. Lệnh Wi-Fi/token/account chỉ nhắm loa đã nhận dạng/STATUS hợp lệ; phiên tiền pin UID, reconnect vẫn kiểm boot/session/SYNC, không đưa secret/lệnh cũ sang ESP khác. NVS ESP32 lưu cấu hình/mốc audio; phiên/dedup/event và Auth Java RAM-only; không log/đưa token vào Supabase/bếp hoặc dùng marker audio làm receipt. Model/chân đã chốt theo [root08](../../doc/08_Loa_Chuyen_Khoan.md)/[TFT v3](../../STM32_HienBill/STM32F103_HienBill_v3/README.md); quota dài hạn/mất mạng/ảnh panel/nhận dạng vật lý mới còn cần proof riêng, người dùng chọn thử board sau.

## 7. Ngoài phạm vi

Không mở nhiều quầy/bếp/chi nhánh, nhân sự/kho/doanh thu/e-invoice/voucher/QR/in bill, hủy/hoàn sau thanh toán, đối soát người gửi/mã bill nội dung, offline/local DB thứ hai hoặc recovery phân tán. Tiền mặt/chuyển khoản đã có mã và happy path v1 tới bếp USER-CONFIRMED (§19); discovery11/11 có proof build/fixture riêng (§20), chưa nạp/cắm-rút thật theo lựa chọn người dùng. Các tình huống lỗi/tải còn cần nghiệm thu riêng, không gọi toàn bộ khối chưa triển khai hoặc mọi trường hợp đều đạt. Dock/RF/thẻ tương lai không sạc dock/giám sát pin/xử lý kẹt cơ khí.
