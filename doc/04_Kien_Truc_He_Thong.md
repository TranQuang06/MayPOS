# Kiến trúc và quyền quyết định

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Điểm mở](10_Diem_Chua_Chot.md)

Cập nhật 15/10/2026. Kiến trúc hiện tại không dock; một chu kỳ UI POS–bếp–POS đã được người dùng xác nhận thành công, không phải nghiệm thu toàn hệ thống.

## 5. Kiến trúc hệ thống

| Khối | Vai trò/trạng thái | Giao tiếp |
|---|---|---|
| POS Java | JavaFX UI, Auth/refresh, menu/giỏ/thanh toán, tiến độ/hoàn tất, lịch sử, quản trị menu; đã có mã | JDK HttpClient REST/Auth/RPC; JDK WebSocket Realtime |
| Supabase hosted | Project `lotjzhpkjjegffhrqvbw`, database duy nhất; năm bảng nghiệp vụ, RLS/RPC transition nguyên tử | HTTPS API và Postgres Changes `tien_trinh_bep` |
| Một Android bếp | Kotlin/Compose; projection hạn chế, tự nhận sau full ready-frame, xác nhận xong thủ công | Auth/REST/RPC/Realtime SDK; happy path hai app USER-CONFIRMED, lifecycle/reconnect chưa đủ bằng chứng |

~~~mermaid
flowchart LR
    JAVA["POS Java đã hiện thực"] <-->|"HTTPS Auth / REST / RPC"| SUPA["Supabase hosted: 5 bảng nghiệp vụ"]
    ANDROID["Android bếp: đã có mã"] <-->|"Auth / projection / nhận–xong RPC"| SUPA
    SUPA --> RT["Postgres Changes: tien_trinh_bep"]
    RT -->|"Java: authenticated join / snapshot signal PASS"| JAVA
    RT -.-> ANDROID
~~~

Đường mũi tên Realtime biểu diễn cơ chế được chọn, không bằng chứng giao sự kiện thành công. Java 21.0.9, JavaFX 21.0.7, Maven 3.9.9, Jackson 2.18.3 đã dùng; không JDBC MySQL/Postgres, không server HTTP local hay secret backend JavaServerPos. Ứng dụng Maven/JAR không phải installer đóng gói JRE.

### 5.1 Dữ liệu và xác thực

Năm bảng public: `danh_muc_mon`, `mon`, `bill`, `chi_tiet_bill`, `tien_trinh_bep`; `private.app_roles` kỹ thuật (`pos`, `kitchen`, `admin`). Chi tiết đúng theo [migration](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql). Không bảng dock/lệnh/cấu hình nghiệp vụ phần cứng hoặc database riêng.

Java có URL/key public trong [resource](../MayPos/java-pos/src/main/resources/public-config.json) và [cấu hình dùng chung](../MayPos/supabase/client-config.json). `Config.load` ưu tiên cấu hình ngoài theo working directory rồi resource; `-Dpos.config` chọn file rõ ràng; `POS_SUPABASE_URL`/`POS_SUPABASE_KEY` ghi đè qua môi trường. HTTP đặt `apikey` public key, request nghiệp vụ thêm `Authorization: Bearer` JWT; Auth request có `apikey`. Key không phải mật khẩu admin/`service_role`; mật khẩu và token chỉ RAM.

### 5.2 Nhánh hiển thị UART/TFT và phần cứng tiếp tục hoãn

Java–STM32–TFT qua UART/jSerialComm được triển khai riêng từ 19/10/2026; [kiến trúc firmware](../STM32_HienBill/doc/03_Kien_Truc_Firmware.md). Java–Mosquitto–ESP32 dock qua MQTT/HiveMQ, STM32 dock cơ cấu/cảm biến/RF và thẻ STM8–nRF24L01+ tiếp tục hoãn. Không gate thanh toán/đơn mới/hoàn tất bởi TFT hoặc dock. Trạng thái phân bổ/lệnh/dedup/ACK thiết bị chỉ RAM, không cloud logs/database thiết bị.

Loa SePay → ESP32 → module âm thanh → thu ngân nghe/đối chiếu, độc lập POS/Supabase; cũng là tương lai. Không tự xác nhận/ghép ngân hàng với bill.

## 6. Quyền quyết định và dữ liệu chính

- Supabase giữ dữ liệu có thẩm quyền; REST đọc có RLS, RPC ghi nguyên tử và kiểm tra quyền/transition; UI/Realtime không nguồn dữ liệu thứ hai.
- Thu ngân xác nhận tiền, nhập đơn mới ngay sau thành công và chủ động hoàn tất sau bếp xong/giao món. Không chờ bếp nhận để bán đơn tiếp theo, `ma_the` NULL.
- Snapshot Java gửi giữ tên/giá lúc bán. UUID `ma_xac_nhan` và snapshot giữ nguyên khi pending/unknown; không request thanh toán mới để xử lý sự mơ hồ.
- Android projection không tiền/giá/secret, full ready-frame mới tự RPC nhận, nhân viên xác nhận RPC xong; không UPDATE trực tiếp/đổi paid. Hai mốc chỉ `tien_trinh_bep`. Một chu kỳ UI đã được người dùng xác nhận đến Java hoàn tất; [mục 11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không biến bằng chứng hành vi thành trace kiểm chứng riêng từng cơ chế.
- Subscribe INSERT/UPDATE chỉ tiến trình, gồm ended; snapshot mở/reconnect thay UI, không active-only filter/replay/exactly-once.

## Bằng chứng hiện tại

Ảnh lịch sử `DH20261015-0002` ghi REST tạo đơn thành công trong khi Realtime lỗi. HTTP401 Bearer WebSocket upgrade sau đó đã sửa, giữ public key URL/`apikey`, JWT join/access_token và REST JWT; hosted authenticated join/`SNAPSHOT_SIGNAL`, unsubscribe/logout exit 0 đã ghi nhận, không ghi nghiệp vụ. Bằng chứng mới **USER-CONFIRMED**: Java xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp làm xong → Java “Đã giao món, hoàn tất”. Không có định danh đơn/thiết bị/số đo mới được cung cấp. Đây là happy path UI, không chứng minh từng packet INSERT/UPDATE/ended, reconnect/offline/rotation/retry trùng, gỡ đơn Android, admin/lịch sử hoặc hardware.
