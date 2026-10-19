# Giao tiếp hiện tại và phần cứng tương lai

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Dữ liệu](09_Du_Lieu_Khai_Niem.md)

Cập nhật 19/10/2026: hosted Supabase và happy path Java–Android giữ nguyên; mở UART/TFT hướng A, MQTT/dock/RF/loa tiếp tục hoãn.

## 12.1 Auth, REST và RPC hiện tại

Java dùng JDK HttpClient, Jackson, Supabase Auth/refresh; đọc REST qua RLS, ghi RPC nguyên tử theo [migration](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql). HTTP gửi `apikey` publishable key, nghiệp vụ thêm Bearer JWT người dùng. Vai trò `pos`, `kitchen`, `admin` ở `private.app_roles`; không `service_role`/mật khẩu database trong client. JavaServerPos không server HTTP local hoặc database riêng. Mật khẩu/accessToken/refreshToken/phiên chỉ RAM.

Public key/URL có trong [client-config.json](../MayPos/supabase/client-config.json) và [public-config.json](../MayPos/java-pos/src/main/resources/public-config.json); không phải key quản trị menu. Cấu hình ngoài được ưu tiên theo working directory rồi resource, có `-Dpos.config` hoặc `POS_SUPABASE_URL`/`POS_SUPABASE_KEY` override.

| Nghiệp vụ | Hợp đồng hiện tại |
|---|---|
| Java thanh toán | Bill/chi tiết snapshot và một tiến trình bếp cùng transaction; `ma_the` NULL; UUID ổn định/idempotent |
| Android nhận | Đọc đủ projection/full ready-frame rồi tự RPC nhận; happy path UI đã được người dùng xác nhận, không phải trace readiness riêng |
| Android xong | Nhân viên xác nhận RPC xong, tiến trình/bill nguyên tử; người dùng đã báo bếp làm xong trong chu kỳ thành công |
| Java hoàn tất | Kiểm tra bếp xong, thu ngân chủ động giao món/hoàn tất; bill/dấu kết thúc nguyên tử |
| Quản trị menu | Auth admin tách biệt, RPC quyền hạn; không giấu nút thay quyền backend |

Không giữ transaction chờ app/thiết bị. Snapshot giá/tên Java gửi giữ nguyên, không refetch giá bắt buộc. Pending/unknown giữ `ma_xac_nhan` và snapshot, không request thanh toán danh tính mới. Hủy nháp chỉ UI RAM, không RPC hủy paid.

## 12.2 Realtime: đã sửa upgrade, join/snapshot signal PASS

Postgres Changes chỉ `tien_trinh_bep`, INSERT/UPDATE gồm dấu kết thúc; không Bill tiền/all-table/lệnh dock, không active-only subscription làm mất ended. Hai mốc nhận/xong chỉ bảng này; Android đọc món/ghi chú qua projection hạn chế không tiền/giá/secret.

Java dùng JDK WebSocket, subscription rồi snapshot mở/reconnect thay UI, không queue/replay/exactly-once/ACK bếp. Một chu kỳ UI đã được người dùng xác nhận; chưa có bằng chứng riêng từng packet, reconnect/heartbeat hoặc Android gỡ đơn ended.

**Ảnh trước fix:** Java tạo `DH20261015-0002` thành công qua Auth/REST/RPC, nhưng sidebar báo “Không kết nối được cập nhật trực tiếp. Đang thử lại...”. `PrivateRealtimeDiagnosis` dùng `SupabaseClient` với tài khoản POS thực: Auth thành công nhưng WebSocket upgrade HTTP 401 khi gửi user JWT trong HTTP `Authorization`; transport chỉ public key và anonymous join thành công. `RealtimeSubscription` đã bỏ riêng `Authorization` khỏi upgrade, giữ publishable key ở URL/`apikey`; JWT vẫn trong `phx_join`/`access_token`, REST JWT không đổi. Không đổi key, nới RLS hay migration.

**Kết quả sau fix đã ghi nhận:** `PrivateRealtimeRetry` bằng POS thực Auth thành công, authenticated `subscription.join` được chấp nhận, nhận `SNAPSHOT_SIGNAL`, unsubscribe/logout exit 0, không ghi dữ liệu nghiệp vụ. `mvn verify`: 11 tests PASS (8 giỏ + 3 loopback WebSocket thật), gồm gateway từ chối Bearer upgrade HTTP 401; initial snapshot/INSERT/UPDATE ended/bỏ binding lạ; join bị từ chối không ready/snapshot; lỗi HTTP 401 an toàn không lộ secret. Loopback không phải bằng chứng hosted INSERT/UPDATE/ended.

**Bằng chứng mới và bước tiếp:** người dùng xác nhận MỘT chu kỳ Java xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp làm xong → Java “Đã giao món, hoàn tất”; [mục 11 chuẩn](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không yêu cầu đăng nhập/lặp lại happy path để chứng minh lại. Còn kiểm chứng riêng INSERT/UPDATE/ended, reconnect/heartbeat, offline/rotation/retry trùng và gỡ đơn ended. Android SDK quản lý Phoenix/heartbeat; public apikey upgrade, JWT join và chặn reconnect sau stop. Không suy ra manual refresh không xảy ra ở Java hoặc độ trễ cụ thể; chỉ cập nhật bếp tự động là quan sát được báo. Không gửi password/JWT/secret vào chat.

## 12.3 MQTT dock — tương lai, không cloud logs

Chỉ Java–ESP32 dock qua Mosquitto/HiveMQ MQTT Client, JSON/QoS 1/no retained; không đường/topic bếp hoặc fallback MQTT bếp. QoS không thay kết quả ứng dụng/cơ khí/RF. Broker/version/bảo mật và heartbeat/Last Will chưa chốt.

| Topic | Chiều |
|---|---|
| `pos/dock/01/lenh` | Java → dock: `CAP_THE`, `GOI_THE`, `DUNG_THE` |
| `pos/dock/01/phanhoi` | Dock → Java: `PHAN_HOI_LENH` |
| `pos/dock/01/sukien` | Dock → Java: `TRA_THE` |
| `pos/dock/01/xacnhan` | Java → dock: `XAC_NHAN_SU_KIEN` |

Envelope tương lai có ID/loại/nguồn/đích, bill khi áp dụng, mã thẻ/lần cấp, thời điểm/hiệu lực, thứ tự và payload; `phan_hoi_cho` liên kết gốc. Chi tiết field/version/timeout/retry còn mở. Trạng thái/lệnh/dedup/sự kiện/kết quả chỉ RAM trong phiên, không Supabase/bảng/log cloud/database riêng.

- Chỉ kết quả cuối, không `DANG_XU_LY`; Java biết chờ kết quả. `CAP_THE`: `THANH_CONG` sau cảm biến rời khe, `TU_CHOI` chưa bắt đầu, `CHUA_RO_KET_QUA` giữ/chặn thẻ kiểm tra thủ công, không tự cấp lại/thay thẻ.
- `GOI_THE` thành công `DA_KICH_HOAT`/`DANG_RUNG` không kéo dài; `DUNG_THE` là `DA_DUNG`. Không RF là chưa rõ, không khẳng định không rung.
- Từ chối gọi/dừng có thể `SAI_LAN_CAP`, `LENH_CU`, `HET_HIEU_LUC`, `XUNG_DOT_THU_TU`, `THE_CHUA_CAP`, `THE_DA_THU_HOI`.
- Retry cùng ID/payload/thứ tự; gọi lại chủ động là lệnh mới. Gọi/dừng/gọi lại chung thứ tự tăng mỗi lần cấp; dừng được khi gọi chờ; kết quả muộn không đè lần mới. Tra kết quả RAM trước deadline, deadline chỉ giới hạn bắt đầu, không hủy đã bắt đầu.
- Trả cần cảm biến + nhân viên + đúng lần cấp, chặn điều khiển lần cũ; sự kiện không expiry trong phiên. Dedup RAM trước so lần cấp, Java ghi nhận RAM rồi ACK `DA_GHI_NHAN`/`TU_CHOI`; không RPC dock/ACK sau cloud commit.
- Restart mất RAM: không durable/exactly-once, không tự cấp/giải phóng; kiểm tra vật lý thủ công. Không `DONG_BO_DOCK` hoặc recovery engine bắt buộc.

## 12.4 UART/TFT đang triển khai; RF/loa hoãn

Java–STM32–TFT dùng UART 115200/8N1, dữ liệu JSON UTF-8 trong frame nhị phân v1 có sequence/length/CRC16, ACK sau cập nhật trang qua SPI. Hợp đồng duy nhất tại [02_Giao_Thuc_UART.md](../STM32_HienBill/doc/02_Giao_Thuc_UART.md); pin/clock tại [cấu hình phần cứng](../STM32_HienBill/doc/01_Cau_Hinh_Phan_Cung.md). Java phân trang bill đầy đủ, STM32 vẽ font tiếng Việt, xóa dữ liệu cũ khi mất kết nối. COM7 được người dùng nối, ST-Link dùng nạp/debug; không hardcode rải rác hoặc coi ACK là xác nhận tiền/visual PASS. ESP32 dock MQTT, UART nội bộ dock và RF STM8/nRF24L01+ tiếp tục hoãn.

Loa ESP32–SePay độc lập, không dữ liệu ngân hàng sang Java/Supabase. Không gate phần cứng trong app hiện tại. Nguồn cơ chế: [Realtime](https://supabase.com/docs/guides/realtime/subscribing-to-database-changes), [Securing your API](https://supabase.com/docs/guides/api/securing-your-api); không số đo hiệu năng hoặc bằng chứng mô hình từ các URL này.
