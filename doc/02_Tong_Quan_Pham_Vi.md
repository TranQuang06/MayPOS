# Tổng quan, mục tiêu và phạm vi

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Điểm mở](10_Diem_Chua_Chot.md)

**Cập nhật thiết kế dock 16/11/2026:** đã chốt đúng **2 thẻ con**, chưa triển khai firmware/tích hợp hoặc kiểm chứng cơ khí/RF. App hiện tại vẫn không dock; các proof thanh toán 10/11 và discovery 11/11 giữ nguyên ngày, không phải thử nghiệm mới. [06 — dock/thẻ rung](06_Dock_The_Rung.md) là nguồn chuẩn sơ đồ chân và mạch.

Cập nhật tài liệu 11/11/2026: Java/backend và Android đã có mã; chu kỳ UI xác nhận tiền thủ công giữ riêng ở [nhật ký §11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Sau cutover SePay User API v1/UART revision 2, **người dùng xác nhận khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn**. Kiểm chứng ngày 10/11 và giới hạn tại [§19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026), không phải lần chạy mới ngày cập nhật tài liệu hoặc nghiệm thu mọi UI.

## 3. Bối cảnh và mục tiêu

Đề tài nghiên cứu POS cho quán cà phê/cửa hàng ăn uống tự phục vụ tại quầy. “Tự phục vụ” vẫn có thu ngân chọn phương thức thanh toán và giao món; thiết kế mới giữ xác nhận tiền mặt thủ công, chuyển khoản tự RPC khi Java nhận transaction SePay hợp lệ. Mục tiêu học thuật giữ POS, mobile bếp, màn hình khách, dock/thẻ rung và loa chuyển khoản tích hợp ESP32–Java; quy mô một cửa hàng/quầy/bếp, đúng 2 thẻ con theo thiết kế dock đã chốt.

**Phạm vi triển khai hiện tại:** một POS Java và một Android bếp, ONLINE, hosted Supabase duy nhất, đúng năm bảng nghiệp vụ. Hai ứng dụng đã có mã; xem [Android README](../MayPos/android-kitchen/README.md) và [bằng chứng mục 9](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#9-triển-khai-android-bếp). Không dock và không chờ phần cứng để kiểm chứng luồng ứng dụng.

Luồng hiện tại đã hiện thực và có một chu kỳ UI **USER-CONFIRMED**: thu ngân xác nhận nhận tiền → app bếp tự động cập nhật đơn → nhân viên bếp làm xong → Java “Đã giao món, hoàn tất”. [Bằng chứng chuẩn và giới hạn, mục 11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Thẻ NULL; tạo đơn mới ngay sau thanh toán không chờ nhận bếp, không cấp/gọi/trả.

## 15. Phạm vi và giới hạn

### 15.1 Đã hiện thực trong Java/backend

- Java 21.0.9, JavaFX 21.0.7, Maven 3.9.9, Jackson 2.18.3, JDK HttpClient/WebSocket; đọc REST và ghi RPC qua JWT, không Java HTTP server riêng.
- Auth/refresh, UI bất đồng bộ, menu/danh mục, gộp cùng món, một ghi chú chung, snapshot tên/giá lúc bán.
- Thanh toán với UUID/snapshot ổn định, khóa thao tác pending/kết quả chưa rõ; nháp trước thanh toán ở RAM, paid không sửa/hủy.
- Danh sách tiến độ, hoàn tất thủ công, lịch sử theo ngày Việt Nam; quản trị menu/danh mục hiện/ẩn và ảnh local qua phiên admin tách biệt. Đây là phạm vi mã, không tuyên bố mọi UI đã nghiệm thu.
- Supabase hosted project `lotjzhpkjjegffhrqvbw`, năm bảng public; vai trò kỹ thuật `pos`, `kitchen`, `admin`, RLS/RPC hạn quyền. Không MySQL/SQLite, database thứ hai, ghi kép, offline engine hoặc MQTT bếp.

### 15.2 Bằng chứng đã có và chưa có

Ảnh lịch sử trước chu kỳ/sửa lỗi: người dùng chạy Launcher trong IntelliJ, tạo `DH20261015-0002`, 7 × Mì tôm/70.000đ; chờ bếp nhận, nhận/xong chưa có, Hoàn tất khóa và Realtime báo không kết nối. Không gán đơn này cho chu kỳ thành công mới không có định danh được cung cấp.

Kiểm tra launcher/CartTest/SQL local/hosted workflow ở [kế hoạch](12_Ke_Hoach_Tich_Hop_Danh_Gia.md) chỉ chứng minh lớp tương ứng. Chu kỳ UI mới bổ sung happy path hai app, không phải bằng chứng admin/lịch sử, từng event packet, reconnect/offline/rotation/retry trùng hoặc Android gỡ đơn kết thúc.

### 15.3 UART/TFT mở triển khai; loa đã có mã; dock/thẻ hoãn

UART Java–STM32–TFT giữ hướng A: dữ liệu UTF-8, STM32 vẽ tiếng Việt; source hiện hành [F103 v3/ST7789 240×320](../STM32_HienBill/STM32F103_HienBill_v3/README.md), không F411 cũ. Từ 11/11 Java tự nhận type/UID, không COM cố định. ESP32 dock **riêng với ESP32 loa** lấy lệnh nhả thẻ **từ Supabase**, chuyển UART cho STM32F103C8T6 điều khiển. Hướng này thay MQTT/broker/bốn topic, không giữ chúng làm yêu cầu hiện hành. Hợp đồng command Supabase (transport, Auth/RLS, payload, ACK, retry/reconnect) chưa thiết kế/hiện thực; không nhúng `service_role` trên ESP32. Năm bảng/RPC hiện tại không đổi trong lần cập nhật tài liệu; chưa có bảng/RPC lệnh dock, nhưng không cấm thiết kế lưu lệnh Supabase về sau. Không gate dock/thẻ/TFT trong nghiệp vụ.

**Loa/chuyển khoản hiện hành:** SePay User API v1 → ESP32 DOIT DevKit4 MB không PSRAM → MAX98357A/I2S/loa; UART0 tới Java, không TFT/QR trên loa. Java tự tìm đồng thời loa/TFT bằng query nonce/type/UID, mỗi thiết bị một handle; không chọn COM hoặc tắt TFT để nhường COM7. GUI chỉ cấu hình Wi-Fi/Bearer User API token/account_number cho loa đã nhận dạng. NVS lưu cấu hình/mốc audio; phiên/snapshot/dedup/event ở RAM, Auth Java chỉ RAM. UART/event không đợi phát; TLS API/tải-phát MP3 tuần tự vì giới hạn RAM. Chuẩn tại [08](08_Loa_Chuyen_Khoan.md), [07 §12.6](07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026).

Một bill chờ/tổng/snapshot/UUID khóa, một giao dịch tiền vào có ID số > baseline, đúng tài khoản/phiên và `>=` tổng; không cộng dồn/dùng dư/tự hoàn hoặc xác minh người gửi/nội dung. Baseline latest1 phải đối chiếu được tài khoản; empty không sẵn sàng. Đọc bù `since_id` inclusive trong giới hạn hữu hạn, fail-closed khi bão hòa/tràn. **Không gate bank-date `>= opened_at`**; giờ chỉ audit. Chấp nhận rủi ro tiền người khác hoặc khoản ngân hàng cũ được SePay đồng bộ trễ thành ID mới có thể ghép nhầm. Dành riêng transaction trước RPC; unknown giữ UUID/snapshot/transaction và retry cùng danh tính, có đối chiếu ACK COMMITTED. Chỉ hủy/đổi tiền mặt trước nhận tiền sau `WAIT_CLOSED/NONE`; reconnect đúng phiên, restart mất phiên chặn auto. Không đổi schema/RPC/Android, không device cloud logs. §16–18 là lịch sử v2, không bằng chứng cutover v1.

### 15.4 Ngoài phạm vi

Ngoài phạm vi: sửa/hủy/hoàn tiền paid, tự đối soát người gửi, kho/nhân sự/nhiều chi nhánh/e-invoice/offline/cloud logs dock/durable recovery. Không giám sát pin/sạc dock/nhận diện sai khe/kẹt cơ khí. Hai phương thức có mã và happy path ngân hàng v1 tới bếp đã được người dùng xác nhận ở §19; không suy in bill/QR/cảm ứng hoặc phần cứng dock đã đạt.

Tiếp tục các giới hạn/lỗi chưa có proof, không lặp happy path đã xác nhận. UART/TFT có nhật ký riêng; loa v1/audio và một khoản chuyển mới tự thanh toán tới bếp đã được người dùng xác nhận ở nhật ký §19. Dock/RF/thẻ vẫn hoãn, không suy nghiệm thu vật lý của chúng từ khối loa.
