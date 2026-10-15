# Tổng quan, mục tiêu và phạm vi

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Điểm mở](10_Diem_Chua_Chot.md)

Cập nhật 15/10/2026: Java/backend và Android đã có mã; người dùng đã xác nhận một chu kỳ UI POS–bếp–POS bình thường thành công, chưa nghiệm thu mọi UI hoặc phần cứng.

## 3. Bối cảnh và mục tiêu

Đề tài nghiên cứu POS cho quán cà phê/cửa hàng ăn uống tự phục vụ tại quầy. “Tự phục vụ” vẫn có thu ngân xác nhận tiền và giao món. Mục tiêu học thuật giữ POS, mobile bếp, màn hình khách, dock/thẻ rung và loa chuyển khoản độc lập; quy mô một cửa hàng/quầy/bếp, dự kiến 3–5 thẻ ở giai đoạn phần cứng.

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

### 15.3 Tương lai/hoãn

UART Java–STM32–TFT, MQTT Java–dock Mosquitto/HiveMQ, jSerialComm, dock STM32–ESP32, RF nRF24L01+ và thẻ STM8; Java chọn thẻ, cấp sau bếp nhận, thu hồi trước giao món. Giữ quyết định vật lý ở [dock](06_Dock_The_Rung.md), nhưng chỉ quản lý RAM, không bảng/log cloud thiết bị. Không gate dock/thẻ trong ứng dụng hiện tại. Loa ESP32–SePay độc lập cũng hoãn, không tự ghép giao dịch hoặc xác nhận tiền.

### 15.4 Ngoài phạm vi

Sửa/hủy đơn đã thanh toán, tự đối soát/hoàn tiền, kho/nhân sự/nhiều chi nhánh/hóa đơn điện tử, bán offline, cloud logs dock, durable recovery/exactly-once sau restart. Không giám sát pin, sạc dock, nhận diện sai khe hoặc xử lý kẹt cơ khí. Tiền mặt/in bill/QR/cảm ứng chưa có bằng chứng hỗ trợ.

Việc tiếp theo là thu bằng chứng còn thiếu cho reconnect/offline/rotation/retry trùng/gỡ đơn ended, heartbeat và UI admin/lịch sử; không yêu cầu lặp lại chu kỳ đã được người dùng xác nhận. Java Realtime đã sửa HTTP401 Bearer upgrade; hardware vẫn hoãn.
