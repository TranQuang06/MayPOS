# Kiến trúc và quyền quyết định

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Điểm mở](10_Diem_Chua_Chot.md)

**Cập nhật thiết kế dock 16/11/2026:** đã chốt đúng **2 thẻ con**, chưa triển khai firmware/tích hợp hoặc kiểm chứng cơ khí/RF. App hiện tại vẫn không dock; các proof thanh toán 10/11 và discovery 11/11 giữ nguyên ngày, không phải thử nghiệm mới. [06 — dock/thẻ rung](06_Dock_The_Rung.md) là nguồn chuẩn sơ đồ chân và mạch.

Cập nhật tài liệu 11/11/2026. Kiến trúc không dock, giữ chu kỳ xác nhận tiền thủ công ở §11. SePay User API v1/UART revision 2 đã được kiểm chứng ngày 10/11; **người dùng xác nhận khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn**, theo [nhật ký §19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026). Không có mã đơn/số tiền cho lượt mới, không suy thành bếp xong/hoàn tất hoặc nghiệm thu toàn hệ thống; §16–18 là lịch sử.

## 5. Kiến trúc hệ thống

| Khối | Vai trò/trạng thái | Giao tiếp |
|---|---|---|
| POS Java | JavaFX UI, Auth/refresh, menu/giỏ/thanh toán, tiến độ/hoàn tất, lịch sử, quản trị menu; đã có mã | JDK HttpClient REST/Auth/RPC; JDK WebSocket Realtime |
| Supabase hosted | Project `lotjzhpkjjegffhrqvbw`, database duy nhất; năm bảng nghiệp vụ, RLS/RPC transition nguyên tử | HTTPS API và Postgres Changes `tien_trinh_bep` |
| Một Android bếp | Kotlin/Compose; projection hạn chế, tự nhận sau full ready-frame, xác nhận xong thủ công | Auth/REST/RPC/Realtime SDK; happy path hai app USER-CONFIRMED, lifecycle/reconnect chưa đủ bằng chứng |
| ESP32 loa | DOIT DevKit 4 MB không PSRAM, SePay User API v1/Wi-Fi/NVS/UART revision 2, MAX98357A; account_number chuỗi số giữ số 0 đầu, đọc bù ID hữu hạn, không v2 fallback | HTTPS SePay/TTS, UART0 riêng tới Java; không ghi Supabase; happy path auto tới bếp USER-CONFIRMED |
| Dock hai thẻ — thiết kế 16/11, chưa hiện thực | ESP32 dock riêng loa lấy lệnh từ Supabase; STM32F103C8T6 điều khiển hai servo/công tắc/nút gọi/RF | UART USART1 ↔ ESP UART2; command/Auth/RLS/ACK/retry còn mở, xem [06](06_Dock_The_Rung.md) |

~~~mermaid
flowchart LR
    JAVA["POS Java đã hiện thực"] <-->|"HTTPS Auth / REST / RPC"| SUPA["Supabase hosted: 5 bảng nghiệp vụ"]
    ANDROID["Android bếp: đã có mã"] <-->|"Auth / projection / nhận–xong RPC"| SUPA
    SUPA --> RT["Postgres Changes: tien_trinh_bep"]
    RT -->|"Java: authenticated join / snapshot signal PASS"| JAVA
    RT -.-> ANDROID
    SEPAY["SePay User API v1"] -->|"HTTPS Bearer / account_number"| ESP["ESP32 loa"]
    ESP <-->|"UART0 revision 2 / JSON LF"| JAVA
    ESP -->|"I2S DIN25/BCLK26/LRCLK27"| AMP["MAX98357A / loa"]
~~~

Đường mũi tên Realtime biểu diễn cơ chế được chọn, không bằng chứng giao sự kiện thành công. Java 21.0.9, JavaFX 21.0.7, Maven 3.9.9, Jackson 2.18.3 đã dùng; không JDBC MySQL/Postgres, không server HTTP local hay secret backend JavaServerPos. Ứng dụng Maven/JAR không phải installer đóng gói JRE.

### 5.1 Dữ liệu và xác thực

Năm bảng public: `danh_muc_mon`, `mon`, `bill`, `chi_tiet_bill`, `tien_trinh_bep`; `private.app_roles` kỹ thuật (`pos`, `kitchen`, `admin`). Chi tiết đúng theo [migration](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql). Hiện tại chưa có bảng dock/lệnh/cấu hình phần cứng; không database riêng. Hợp đồng command Supabase tương lai chưa thiết kế, không đổi schema/RPC trong cập nhật này.

Java có URL/key public trong [resource](../MayPos/java-pos/src/main/resources/public-config.json) và [cấu hình dùng chung](../MayPos/supabase/client-config.json). `Config.load` ưu tiên cấu hình ngoài theo working directory rồi resource; `-Dpos.config` chọn file rõ ràng; `POS_SUPABASE_URL`/`POS_SUPABASE_KEY` ghi đè qua môi trường. HTTP đặt `apikey` public key, request nghiệp vụ thêm `Authorization: Bearer` JWT; Auth request có `apikey`. Key không phải mật khẩu admin/`service_role`; mật khẩu và token chỉ RAM.

### 5.2 UART/TFT, loa tích hợp đã có mã và dock tiếp tục hoãn

Java–STM32–TFT giữ hướng A, source [F103C8 v3/ST7789 240×320](../STM32_HienBill/STM32F103_HienBill_v3/README.md), không F411 cũ. Java enumerate/probe COM, xác minh nonce/type/UID/wire rồi trao cùng handle cho TFT binaryv1 hoặc loa JSON-LF2; không hai owner/cổng, COM7 cố định hay tắt TFT. Không gate app hiện tại bởi TFT/dock.

ESP32 dock **riêng với ESP32 loa** lấy lệnh nhả thẻ **từ Supabase**, chuyển UART cho STM32F103C8T6 điều khiển. Hướng này thay MQTT/broker/bốn topic, không giữ chúng làm yêu cầu hiện hành. Hợp đồng command Supabase (transport, Auth/RLS, payload, ACK, retry/reconnect) chưa thiết kế/hiện thực; không nhúng `service_role` trên ESP32. Năm bảng/RPC hiện tại không đổi trong lần cập nhật tài liệu; chưa có bảng/RPC lệnh dock, nhưng không cấm thiết kế lưu lệnh Supabase về sau.

Dock có hai servo độc lập PB6/PB7 (TIM4_CH1/CH2, chung chu kỳ khoảng 50 Hz, cần hiệu chỉnh giới hạn), hai nút PA0/PA1 **gọi thẻ tương ứng, không xác nhận trả**, hai công tắc hành trình PB10/PB11 do thẻ ấn khi cắm (COM→GND, NO→GPIO, kéo lên 10 kΩ/3,3 V, active-low và debounce), LED PB12/PB13 và buzzer PA8/TIM1_CH1 qua transistor. Một nRF24L01+ dùng SPI1 PA5/PA6/PA7, PA4 CSN mặc định cao, PB0 CE mặc định thấp, PB1 IRQ cạnh xuống EXTI1. UART dock: USART1 PA9 TX→ESP32 GPIO16 RX2, PA10 RX←GPIO17 TX2; GND chung, logic 3,3 V, đề xuất 115200/8N1 trên WROOM32/DOIT không PSRAM (WROVER có thể dành GPIO16/17 cho PSRAM); không dùng UART0 GPIO1/3 nạp/debug. Giữ SWD PA13/PA14 và NRST; chi tiết tại [06](06_Dock_The_Rung.md).

Trả thẻ: chuyển ổn định **vắng→có** của công tắc đúng khe, gắn đúng thẻ/lần cấp đang ở ngoài và **ngoài chu kỳ servo**, xác nhận trả không cần nút phụ. Công tắc không nhận diện thẻ và không phân biệt đứt dây với vắng thẻ; nhân viên phải đặt đúng khe. Có thẻ lúc boot không tự suy đã trả/khả dụng. Sự kiện trả giữ ID/lần cấp, dedup RAM trước đối chiếu lần cấp và chặn điều khiển cũ; chủ thể/đường ACK logic còn phải chốt trong hợp đồng Supabase, không tuyên bố Java ACK RAM hay cloud commit đã hiện thực. Trả không tự hoàn tất đơn; restart mất RAM phải kiểm tra thủ công.

**Khối loa hiện hành:** SePay → ESP32 → MAX98357A/I2S/loa; transaction UART0 tới Java để tự RPC. Không TFT/QR trên loa. Hai role loa/TFT được tự nhận và nối đồng thời; GUI hiển thị COM/UID thực, không cho chọn nhầm cổng. Wi-Fi/token/account chỉ gửi loa đã nhận dạng + STATUS hợp lệ; phiên chuyển khoản pin UID, vẫn kiểm boot/session/SYNC khi reconnect. NVS cấu hình/mốc audio, phiên/snapshot/dedup/event và Auth Java RAM-only. Mốc audio không phải receipt. Chuẩn [08](08_Loa_Chuyen_Khoan.md)/[07 §12.6](07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026).

Java giữ một bill chờ với snapshot/tổng/UUID khóa. Baseline latest1 phải đối chiếu đúng tài khoản; empty → `API_ACCOUNT_UNVERIFIED`. Ứng viên tiền vào đúng account/session, ID số > baseline và >= tổng; thứ tự ID số, không bank-date/lexicographic. Không gate giờ ngân hàng >= opened_at; giờ Việt Nam → UTC chỉ audit, clock vẫn phục vụ TLS/mốc phiên. Chấp nhận tiền người khác hoặc khoản ngân hàng cũ mới đồng bộ thành ID sau baseline có thể ghép nhầm; không xác minh người gửi/nội dung. Không cộng dồn/dùng dư/tự hoàn. Reserve-before-RPC; unknown giữ UUID/snapshot/transaction, retry cùng danh tính và COMMITTED ACK recovery. Reconnect đọc bù `since_id` inclusive, limit64, baseline phiên cố định, fail-closed khi bão hòa/body/event tràn. Restart mất phiên chặn auto. Không thêm cột/bảng/log cloud hoặc đổi RPC/Android.

**Biên tài nguyên:** mutex tuần tự hóa TLS API và tải/giải mã/phát MP3. Scratch chung 24.576 byte làm body API (tối đa 24.575 byte) hoặc prefix MP3, JSON heap 8.192 byte tái sử dụng; MP3 dư theo trang 4.096 byte tới tổng cap96.000, giữ guard48.000. UART/event không đợi playback, poll mặc định 6 giây không là SLA. Root bundle xác minh TLS/dechunking, decoder ESP8266Audio 1.9.7 từ nguồn hữu hạn, không LittleFS; chi tiết và giới hạn ở 08/§19.

## 6. Quyền quyết định và dữ liệu chính

- Supabase giữ dữ liệu có thẩm quyền; REST đọc có RLS, RPC ghi nguyên tử và kiểm tra quyền/transition; UI/Realtime không nguồn dữ liệu thứ hai.
- Theo thiết kế 04/11, thu ngân chọn `TIEN_MAT` xác nhận bằng nút hoặc `CHUYEN_KHOAN` không nút xác nhận tiền; Java quyết định transaction hợp lệ và tự RPC. Sau thành công mới nhập đơn mới, không chờ bếp nhận, `ma_the` NULL; thu ngân vẫn chủ động giao món/hoàn tất sau bếp xong.
- Snapshot/UUID giữ nguyên khi pending/unknown, cùng transaction đã dành riêng; không request mới hoặc bill mới để xử lý mơ hồ, không hủy/chuyển tiền mặt sau nhận tiền hoặc khi kết quả chưa rõ. Chỉ hủy/chuyển tiền mặt trước nhận tiền với kết quả đóng phiên rõ; tiền đến muộn sau đóng không gán bill khác. [Luồng 05](05_Luong_Nghiep_Vu_Trang_Thai_Don.md).
- Android projection không tiền/giá/secret, full ready-frame mới tự RPC nhận, nhân viên xác nhận RPC xong; không UPDATE trực tiếp/đổi paid. Hai mốc chỉ `tien_trinh_bep`. Một chu kỳ UI đã được người dùng xác nhận đến Java hoàn tất; [mục 11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không biến bằng chứng hành vi thành trace kiểm chứng riêng từng cơ chế.
- Subscribe INSERT/UPDATE chỉ tiến trình, gồm ended; snapshot mở/reconnect thay UI, không active-only filter/replay/exactly-once.

## Bằng chứng hiện tại

Ảnh lịch sử `DH20261015-0002` ghi REST tạo đơn thành công trong khi Realtime lỗi. HTTP401 Bearer WebSocket upgrade sau đó đã sửa, giữ public key URL/`apikey`, JWT join/access_token và REST JWT; hosted authenticated join/`SNAPSHOT_SIGNAL`, unsubscribe/logout exit 0 đã ghi nhận, không ghi nghiệp vụ. **Chu kỳ thủ công lịch sử USER-CONFIRMED (§11):** Java xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp làm xong → Java “Đã giao món, hoàn tất”. Không có định danh đơn mới được cung cấp cho chu kỳ này. Happy path UI đó không chứng minh từng packet INSERT/UPDATE/ended, reconnect/offline/rotation/retry trùng, gỡ đơn Android, admin/lịch sử hoặc dock/RF/thẻ.

Riêng happy path auto v1 ở §19: kiểm chứng ngày 10/11 gồm 22 tests Java, native core, build/nạp COM7, API/tone/hai câu TTS cùng boot; người dùng nghe âm thanh và xác nhận chuyển mới → loa → Java tự thanh toán → bếp nhận đơn. Không có order ID/số tiền mới; không suy bếp đã xong/đã giao, không gán số liệu khoản cũ hoặc coi đây là đo độ trễ/heap/stack tối thiểu. Chưa đủ proof reconnect/restart/burst/tiền trễ/quota; không chạy lại happy path đã xác nhận.
