# Tổng quan, mục tiêu và phạm vi

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Điểm mở](10_Diem_Chua_Chot.md)

**Dock chốt lại 19/11/2026:** [15 — Dock đơn giản](15_Dac_Ta_Dock_Don_Gian.md) là nguồn chuẩn duy nhất cho hành vi mới; [06](06_Dock_The_Rung.md) giữ điện/chân. Giữ Cấp servo/Gọi/Dừng, Gọi thủ công từ Java; ESP32 Supabase↔UART, STM32↔hai STM8 fixed ID1/2 độc lập, không pairing/lease/phiên cloud/global READY. Hai bảng/RPC dock legacy đã apply/provision và thử một thẻ nhưng chưa nghiệm thu; bản15 có source/build/local proof tại15 §11, chưa hosted apply/nạp. [14](14_Dac_Ta_Trien_Khai_Dock_STM32_ESP32_Java.md) toàn bộ là lịch sử, không hợp đồng triển khai tiếp.

Cập nhật tài liệu 11/11/2026: Java/backend và Android đã có mã; chu kỳ UI xác nhận tiền thủ công giữ riêng ở [nhật ký §11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Sau cutover SePay User API v1/UART revision 2, **người dùng xác nhận khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn**. Kiểm chứng ngày 10/11 và giới hạn tại [§19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026), không phải lần chạy mới ngày cập nhật tài liệu hoặc nghiệm thu mọi UI.

## 3. Bối cảnh và mục tiêu

Đề tài nghiên cứu POS cho quán cà phê/cửa hàng ăn uống tự phục vụ tại quầy. “Tự phục vụ” vẫn có thu ngân chọn phương thức thanh toán và giao món; thiết kế mới giữ xác nhận tiền mặt thủ công, chuyển khoản tự RPC khi Java nhận transaction SePay hợp lệ. Mục tiêu học thuật giữ POS, mobile bếp, màn hình khách, dock/thẻ rung và loa chuyển khoản tích hợp ESP32–Java; quy mô một cửa hàng/quầy/bếp, đúng 2 thẻ con theo thiết kế dock đã chốt.

**Baseline ứng dụng:** một POS Java và một Android bếp, ONLINE, hosted Supabase duy nhất, đúng năm bảng nghiệp vụ và `private.app_roles`. Hai ứng dụng đã có mã; xem [Android README](../MayPos/android-kitchen/README.md) và [bằng chứng mục9](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#9-triển-khai-android-bếp). Luồng tiền/bếp không chờ dock hoặc TFT.

Luồng không dock đã có một chu kỳ UI **USER-CONFIRMED**: thu ngân xác nhận nhận tiền → app bếp tự động cập nhật đơn → nhân viên bếp làm xong → Java “Đã giao món, hoàn tất”. [Bằng chứng chuẩn và giới hạn, mục11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Đây là proof lịch sử riêng, không proof dock. Đích15 vẫn thanh toán `ma_the=NULL`, nhập đơn mới ngay sau commit; Cấp/Gọi/Dừng là thao tác riêng, hoàn tất không bắt trả thẻ và trả không tự hoàn tất.

## 15. Phạm vi và giới hạn

### 15.1 Đã hiện thực trong Java/backend

- Java 21.0.9, JavaFX 21.0.7, Maven 3.9.9, Jackson 2.18.3, JDK HttpClient/WebSocket; đọc REST và ghi RPC qua JWT, không Java HTTP server riêng.
- Auth/refresh, UI bất đồng bộ, menu/danh mục, gộp cùng món, một ghi chú chung, snapshot tên/giá lúc bán.
- Thanh toán với UUID/snapshot ổn định, khóa thao tác pending/kết quả chưa rõ; nháp trước thanh toán ở RAM, paid không sửa/hủy.
- Danh sách tiến độ, hoàn tất thủ công, lịch sử theo ngày Việt Nam; quản trị menu/danh mục hiện/ẩn và ảnh local qua phiên admin tách biệt. Đây là phạm vi mã, không tuyên bố mọi UI đã nghiệm thu.
- Supabase hosted project `lotjzhpkjjegffhrqvbw`, năm bảng public nghiệp vụ; vai trò kỹ thuật `pos`, `kitchen`, `admin`, RLS/RPC hạn quyền. Không MySQL/SQLite, database thứ hai, ghi kép, offline engine hoặc MQTT bếp. Bảng/RPC dock kỹ thuật legacy đã có không làm thay đổi số bảng nghiệp vụ; hai bảng simple mới là đích chưa apply.

### 15.2 Bằng chứng đã có và chưa có

Ảnh lịch sử trước chu kỳ/sửa lỗi: người dùng chạy Launcher trong IntelliJ, tạo `DH20261015-0002`, 7 × Mì tôm/70.000đ; chờ bếp nhận, nhận/xong chưa có, Hoàn tất khóa và Realtime báo không kết nối. Không gán đơn này cho chu kỳ thành công mới không có định danh được cung cấp.

Kiểm tra launcher/CartTest/SQL local/hosted workflow ở [kế hoạch](12_Ke_Hoach_Tich_Hop_Danh_Gia.md) chỉ chứng minh lớp tương ứng. Chu kỳ UI mới bổ sung happy path hai app, không phải bằng chứng admin/lịch sử, từng event packet, reconnect/offline/rotation/retry trùng hoặc Android gỡ đơn kết thúc.

### 15.3 UART/TFT và loa giữ nguyên; dock triển khai lại theo15

UART Java–STM32–TFT giữ hướng A: UTF-8, STM32 vẽ tiếng Việt; source [F103 v3/ST7789 240×320](../STM32_HienBill/STM32F103_HienBill_v3/README.md), không F411 cũ. Từ11/11 Java tự nhận type/UID, không COM cố định. Khối dock riêng không thuộc discovery USB loa/TFT và không gate thanh toán.

**Dock đã có mã theo15, chưa nghiệm thu phần cứng:** Java gửi UUID lệnh qua Supabase; ESP32 dock riêng loa polling khoảng1giây/chuyển UART ASCIIv2; STM32 sở hữu cảm biến/servo/nRF, tự STATUS hai STM8 RFv4 fixed ID1/2. Thiếu thẻ2 không chặn thẻ1. Không MQTT/BIND/RELEASE/epoch/allocation/owner lease/start–prepare–activate hoặc gate cả hai READY. Cấp nghiệp vụ sau bill paid/chưa kết thúc/bếp nhận và đủ điều kiện khe đích; Gọi do nhân viên bấm sau bếp xong, Dừng không cần bếp xong. Có Thử gọi/Dừng từng ID billNULL theo15; chưa hiệu chuẩn chỉ cấm Cấp khe liên quan. Giữ an toàn UUID/ACK/CRC/timeout, một servo/lần, PD4/hard cap30s; không tự đẩy lại vì timeout/reset.

Đích dùng đúng `dock_cards_simple`, `dock_commands_simple` và bốn RPC typed tại15 §8; Auth/RLS/HTTPS vẫn bắt buộc, không client `service_role`. Giữ nguyên `dock_state`, `dock_commands`, epoch sequence/chín RPC cũ như lịch sử; cutover retire quyền/caller dock cũ đúng15, không replay lệnh hoặc sửa dữ liệu nghiệp vụ. Không tự apply/provision/nạp/reset/mở COM; proof cũ không nghiệm thu target.

**Loa/chuyển khoản hiện hành:** SePay User API v1 → ESP32 DOIT DevKit4 MB không PSRAM → MAX98357A/I2S/loa; UART0 tới Java, không TFT/QR trên loa. Java tự tìm đồng thời loa/TFT bằng query nonce/type/UID, mỗi thiết bị một handle; không chọn COM hoặc tắt TFT để nhường COM7. GUI chỉ cấu hình Wi-Fi/Bearer User API token/account_number cho loa đã nhận dạng. NVS lưu cấu hình/mốc audio; phiên/snapshot/dedup/event ở RAM, Auth Java chỉ RAM. UART/event không đợi phát; TLS API/tải-phát MP3 tuần tự vì giới hạn RAM. Chuẩn tại [08](08_Loa_Chuyen_Khoan.md), [07 §12.6](07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026).

Một bill chờ/tổng/snapshot/UUID khóa, một giao dịch tiền vào có ID số > baseline, đúng tài khoản/phiên và `>=` tổng; không cộng dồn/dùng dư/tự hoàn hoặc xác minh người gửi/nội dung. Baseline latest1 phải đối chiếu được tài khoản; empty không sẵn sàng. Đọc bù `since_id` inclusive hữu hạn, fail-closed khi tràn. Không gate bank-date `>= opened_at`; giờ chỉ audit. Chấp nhận tiền người khác/khoản ngân hàng cũ đồng bộ trễ thành ID mới có thể ghép nhầm. Reserve transaction trước RPC; unknown giữ UUID/snapshot/transaction và retry cùng danh tính, có ACK COMMITTED. Chỉ hủy/đổi tiền mặt trước nhận tiền sau `WAIT_CLOSED/NONE`; reconnect đúng phiên, restart chặn auto. Không đổi schema/RPC thanh toán/Android hoặc thêm device cloud logs loa. §16–18 nhật ký loa là lịch sử v2, không proof cutover v1; các phiên này không phải pairing/lease dock.

### 15.4 Ngoài phạm vi

Ngoài phạm vi: sửa/hủy/hoàn tiền paid, tự đối soát người gửi, kho/nhân sự/nhiều chi nhánh/e-invoice/offline hoặc durable recovery/exactly-once qua mất RAM. Dock chỉ có queue/receipt/trạng thái simple đúng15, không thêm session/config/epoch table hoặc log RF dài hạn; không giám sát pin/sạc dock/nhận diện sai khe/kẹt cơ khí. Hai phương thức và happy path ngân hàng v1 tới bếp đã có proof §19; không suy in bill/QR/cảm ứng hoặc nghiệm thu dock.

Tiếp tục phần chưa có proof, không lặp happy path đã xác nhận. UART/TFT có nhật ký riêng; loa v1/audio/khoản chuyển mới tự thanh toán tới bếp có bằng chứng §19. Dock legacy đã hosted và thử một thẻ; bản15 có source/build/local proof tại15 §11 nhưng chưa hosted apply/nạp và cần nghiệm thu phần cứng riêng, không suy từ loa hoặc build/test legacy.
