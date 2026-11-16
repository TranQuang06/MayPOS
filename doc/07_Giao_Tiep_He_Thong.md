# Giao tiếp hiện tại và phần cứng tương lai

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Dữ liệu](09_Du_Lieu_Khai_Niem.md)

Cập nhật thiết kế dock 16/11/2026; bằng chứng thanh toán vẫn là cutover 10/11: hosted Supabase và UART/TFT hướng A. Java–ESP32 loa dùng **SePay User API v1/account_number, UART revision 2**; đã nạp firmware, thử API/audio thật và người dùng xác nhận **khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn**. [Nhật ký §19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026) là kết quả hiện hành; §16–18 là lịch sử. Không suy mọi reconnect/restart/lỗi đều PASS. Dock hai thẻ đã duyệt đường Supabase, chưa tích hợp/kiểm chứng vật lý; database không đổi.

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

## 12.3 Dock qua Supabase — thiết kế duyệt 16/11/2026

Đường lệnh đã chọn: **Java/nghiệp vụ → Supabase → ESP32 dock → UART → STM32F103C8T6 dock**. ESP32 dock lấy lệnh đẩy/cấp thẻ từ Supabase rồi chuyển cho STM32 điều khiển cơ khí/RF; đây là board riêng, không phải ESP32 loa chuyển khoản. Thiết kế này thay yêu cầu MQTT/broker/bốn topic cũ, chưa phải firmware hoặc bằng chứng chạy thật. Ứng dụng hiện tại vẫn không dock, không gate thẻ và không đổi năm bảng/RPC.

Hợp đồng Supabase cho lệnh còn phải thiết kế: transport đọc/nhận cập nhật, nơi lưu lệnh nếu cần, xác thực thiết bị/RLS, payload/version, ACK/kết quả, timeout/retry và reconnect. Chưa có bảng/RPC/migration hay wire frame dock được duyệt/hiện thực; không lấy Realtime bếp hoặc UART loa làm hợp đồng dock. **Không đặt `service_role` trên ESP32.** Chủ thể ghi nhận và tuyến ACK logic trả thẻ phải chốt trong hợp đồng này, không mặc định Java ACK RAM hay cloud commit đã tồn tại.

- Java chọn/phân bổ đúng **hai thẻ con**, chỉ cấp sau thanh toán thành công và bếp nhận. Phân bổ/lần cấp/thứ tự/dedup chạy trong RAM, không có durable recovery. Điều này không cấm thiết kế lưu lệnh Supabase trong hợp đồng tương lai; không coi lưu lệnh tương lai là đã có trong schema.
- `CAP_THE` chỉ thành công khi công tắc xác nhận thẻ rời khe; chưa bắt đầu có thể từ chối, kết quả cơ khí chưa rõ phải giữ/chặn thẻ kiểm tra thủ công, không tự cấp lại hoặc đổi thẻ.
- `GOI_THE`: `DA_KICH_HOAT`/`DANG_RUNG` không kéo dài; `DUNG_THE`: `DA_DUNG`. Không RF là chưa rõ, không khẳng định không rung. Từ chối có thể do sai lần cấp, lệnh cũ/hết hiệu lực/xung đột thứ tự, thẻ chưa cấp/đã thu hồi.
- Retry cùng ID/payload/thứ tự; gọi lại chủ động là lệnh mới. Gọi–dừng–gọi lại dùng thứ tự tăng mỗi lần cấp; dừng được khi gọi chờ, kết quả muộn không đè lần mới. Tra dedup RAM trước deadline; deadline giới hạn bắt đầu, không hủy thao tác đã bắt đầu.
- PA0/PA1 chỉ gọi thẻ tương ứng, **không xác nhận trả**. Thẻ đang được cấp, ngoài chu kỳ servo, chuyển ổn định vắng→có tại công tắc khe xác nhận trả, không cần nút thêm. Có thẻ lúc boot không đủ bằng chứng trả hoặc giải phóng phân bổ.
- PB10/PB11: COM xuống GND, NO vào GPIO, kéo lên 3,3 V bằng 10 kΩ, active-low và debounce. Công tắc không nhận diện thẻ và không phân biệt đứt dây với vắng thẻ. Dedup sự kiện trước so lần cấp; trả chặn điều khiển lần cũ, không tự hoàn tất bill.
- Restart mất RAM: không exactly-once, không tự cấp/giải phóng; kiểm tra vật lý thủ công, không recovery engine bắt buộc.

**UART dock đề xuất:** STM32 USART1 PA9 TX → ESP32 GPIO16 RX2, PA10 RX ← GPIO17 TX2; GND chung, logic 3,3 V, 115200/8N1. Áp dụng ESP32 classic WROOM-32/DOIT không PSRAM; WROVER có thể dùng GPIO16/17 cho PSRAM, phải đối chiếu module trước đấu. Tránh GPIO1/3 UART0 của ESP32 dock để tách nạp/debug khỏi UART vận hành; không nối mức RS-232/5 V. Framing, kiểm lỗi và timeout UART dock chưa chốt.

Phân biệt ba đường độc lập: **loa UART0 GPIO1/3 ↔ Java USB–UART** (JSON-LF revision 2); **TFT USART2 PA2/PA3 ↔ Java USB–UART** (binary v1); **dock USART1 PA9/PA10 ↔ ESP32 dock UART2 GPIO16/17** (chưa chốt frame). Discovery hai role ở §12.6 không tự bao gồm dock. Pin/cơ khí chuẩn tại [06](06_Dock_The_Rung.md).

## 12.4 UART/TFT đang triển khai; RF/dock mới duyệt thiết kế

Firmware TFT hiện hành theo dự án người dùng chỉ định là [STM32F103_HienBill_v3](../STM32_HienBill/STM32F103_HienBill_v3/README.md), **STM32F103C8/ST7789 240×320**, không dùng sơ đồ F411/172×320 cũ để nạp. USART2 PA2 TX/PA3 RX, USB–UART logic3,3 V/GND chung; ST-Link dùng SWD để nạp, không thay UART. Nghiệp vụ giữ binary v1/115200/8N1: JSON UTF-8 trong frame sequence/length/CRC16, ACK sau ghi SPI. Không coi ACK là ảnh vật lý hoặc xác nhận tiền.

CRC TFT là **CRC-16/CCITT-FALSE**: poly`0x1021`, init`0xFFFF`, không phản chiếu bit, xorout`0x0000`; vector ASCII`123456789` phải ra`0x29B1`. CRC bao phủ version/type/sequence/length/payload, không gồm syncA5 5A; CRC truyền little-endian. Cả Java và C phải đạt vector chuẩn độc lập; tự encode/decode bằng cùng hàm sai không chứng minh tương thích. Lỗi11/11 dùng poly`0x0142` ở TFT đã sửa, xem nhật ký Java §21; nhận dạng ASCII thành công không chứng minh SCREEN/ACK.

Bill TFT **dọc cao320/rộng240 px**, WIDTH240/HEIGHT320/ROTATION2; không xoay ngang vì cách gọi “320×240”. Nội dung chi tiết **28 code point sau NFC/dòng,10 dòng/trang**, title/status/total40; font8×16/lề8 px cho224 px/28 ô. Java và C parser đã đồng bộ28, renderer compile-time guard khớp vùng vẽ, không tăng RAM stripe/đổi CRC. Cần nâng cả Java và TFT (bản cũ còn giới hạn20), ESP32 không đổi. Kết quả Java–C/render host ở nhật ký §22, chưa chứng minh panel thật.

Java tự quét/nhận dạng cả **STM32_TFT** và **ESP32_SPEAKER** theo §12.6, rồi trao đúng handle đang mở cho mỗi consumer. Hai khối luôn được bật, mỗi thiết bị một cổng vật lý, **không giữ COM7 cố định, không chọn COM hoặc tắt TFT để thử loa**. Chỉ sau xác minh nhận dạng mới gửi SCREEN hoặc HELLO/STATUS của loa. Dock/RF/thẻ đã duyệt thiết kế 16/11 nhưng chưa tích hợp; không đổi schema/RPC/nghiệp vụ tiền mặt hay chuyển khoản.

## 12.5 Java–ESP32 loa: hợp đồng UART v2 cho SePay v1

Cutover theo yêu cầu người dùng 10/11/2026: **SePay User API v1, giao thức UART revision 2**; hai số phiên bản thuộc hai miền khác nhau. Java và firmware phải nâng cùng nhau, không hỗ trợ song song wire v1 hoặc field bank_account_id cũ. Đặc tả nghiệp vụ theo [08](08_Loa_Chuyen_Khoan.md); kết quả từng lớp theo nhật ký Java. Các lượt §16–18 là lịch sử triển khai v2 ngân hàng/wire v1, không phải nghiệm thu cutover mới.

### Đường truyền và nhận diện

- USB–UART0 loa: TX0 GPIO1, RX0 GPIO3, GND chung, logic **3,3 V**, 115200/8N1, không flow control. Cổng do discovery xác minh tự động, COM7 chỉ là lịch sử máy đã thử. Một owner/handle; đóng POS/monitor trước nạp. Không cố đóng/mở lại hoặc probe cổng đang có lease chỉ để làm mới danh sách.
- Sau bắt tay nhận dạng ASCII theo §12.6, nghiệp vụ dùng JSON UTF-8 kết thúc LF, tối đa4096 byte gồm LF, xuống dòng trong chuỗi phải escape. Frame quá dài/sai JSON/version bị từ chối, không thực hiện lệnh. Không trộn log vào UART; ASCII nhận dạng là ngoại lệ có định dạng riêng, được tiêu thụ trước khi giao handle cho decoder JSON.
- Envelope phẳng, không bọc `payload`: `v=2`, `type`, `message_id` UUID, `boot_id` UUID; phản hồi thêm `reply_to`; phiên có `session_id` UUID (null khi ngoài phiên). `boot_id` đổi khi tiến trình/ESP32 restart. `account_number` là chuỗi 1–64 chữ số, giữ số 0 đầu; không JSON number/UUID/khoảng trắng. Transaction ID SePay v1 là chuỗi số dương tối đa 64 chữ số; firmware chuẩn hóa số 0 đầu, so độ dài phần có nghĩa rồi so từ điển, không cast32/float. Java giữ định danh chuỗi và đọc bù theo thứ tự ID số tăng dần.
- `session_id` là định danh nội bộ Java tạo, không mã bill đưa vào nội dung chuyển khoản. Snapshot và UUID RPC nằm ở Java, ESP32 không cần tên món/mã bill.

### Các thông điệp

| Loại | Chiều và dữ liệu chính |
|---|---|
| `HELLO` / `STATUS` | ESP32 trả wifi, api_ready, audio_ready; session_id, opened_at, account_number, session_state, error không secret. State IDLE/OPENING/WAITING/INSUFFICIENT/RESERVED/CLOSING/LOST |
| `CONFIG_WIFI` | Java → ESP32: `ssid`, `password`, `save=true`; `RESULT` lưu cấu hình tách biệt trạng thái Wi-Fi. Không đổi cấu hình khi có phiên |
| `CONFIG_SEPAY` | Java gửi token, account_number chuỗi chữ số giữ số 0 đầu, save=true. Không nhận UUID/ID tài khoản nội bộ. Sai dạng trả INVALID_ACCOUNT_NUMBER trước ghi NVS; cấu hình v2 cũ phải nhập lại chủ động. Không trả/log token; chờ provisioning trước kết thúc mới gửi lệnh tiếp |
| `TEST_AUDIO` | Chẩn đoán khi không có phiên/worker rảnh: `amount=0` tone offline, số tiền dương TTS. RESULT QUEUED chỉ nhận lệnh; STATUS thêm `audio_test_state=IDLE/QUEUED/RUNNING/OK/ERROR`. Không sinh TRANSACTION, không cập nhật checkpoint giao dịch hoặc gọi RPC; chưa có nút GUI riêng |
| `OPEN_WAIT` / `WAIT_READY` | Java gửi session_id, total nguyên VND; RESULT PENDING chưa cho chuyển tiền. Sau baseline ID/tài khoản/giờ tin cậy, WAIT_READY trả reply_to, session_id, opened_at, account_number; baseline nội bộ không phải mã khách nhập |
| `TRANSACTION` | session hoặc null, transaction_id chuỗi số, account_number, transaction_date ISO8601 UTC do firmware chuẩn hóa từ giờ Việt Nam v1, amount_in nguyên VND trong 1–999.999.999.999, transfer_type=in; không gửi nội dung chuyển khoản. Date phải hợp lệ nhưng **không là ngưỡng so với opened_at**; eligibility theo ID số > baseline/đúng tài khoản/phiên |
| `EVENT_ACK` | Java → ESP32: `reply_to`, transaction/session và kết quả `IGNORED`, `INSUFFICIENT`, `RESERVED`, `COMMITTED`; không đồng nhất các kết quả này |
| `SYNC_WAIT` | Java gửi cùng `session_id`, `opened_at`; ESP32 kiểm tra boot/phiên, đọc chồng cửa sổ và gửi sự kiện đọc bù **trước** `RESULT ok=true, code=SYNCED, reply_to=<lệnh sync>`. Java chưa tự xử lý tiền đọc bù cho tới kết quả sync cuối thành công; STATUS không thay kết quả này |
| `CLOSE_WAIT` / `WAIT_CLOSED` | Java gửi `session_id`, `reason=CANCEL/CHANGE_METHOD`; có thể trả PENDING. Sau đối chiếu, gửi sự kiện trước `WAIT_CLOSED` gồm `session_id`, `closed_at`, `received_state=NONE/INSUFFICIENT/SUFFICIENT`. Chỉ NONE mới đóng; đã nhận kể cả thiếu thì giữ phiên, không hủy/đổi tiền mặt |
| `RESULT` / `ERROR` | Trả kết quả lệnh qua `reply_to`, mã lỗi và trạng thái; xác nhận nhận lệnh không tự chứng minh đã có Wi-Fi/nhận tiền/commit cloud |

Các tên/field trên có trong [SpeakerProtocol/SpeakerService](../MayPos/java-pos/src/main/java/vn/pos/serial/SpeakerService.java), [PaymentCoordinator](../MayPos/java-pos/src/main/java/vn/pos/ui/PaymentCoordinator.java) và [firmware main](../ESP32_LoaThongBao/src/main.cpp). Không gửi JWT/mật khẩu Supabase qua UART; Wi-Fi/token SePay provisioning được phép qua kênh loa nhưng không log/commit secret. Tiền kiểm tra nguyên/dương/đúng tài khoản trước dùng; log “đã nhận” không phải frame giao dịch.

### Retry, mất kết nối và tính nguyên tử

- Java đọc `STATUS` mỗi 3 giây; 10 giây không phản hồi hợp lệ coi mất UART. Timeout lệnh điều khiển 3 giây, gửi lại tối đa 3 lần **cùng ID/payload**; thao tác API mở/đóng có trạng thái đang chờ, không tạo session mới vì một ACK trễ.
- Dedup lệnh cùng ID trong RAM; cùng ID khác payload bị từ chối trong cửa sổ cache còn giữ. Cache hữu hạn: 12 command, 16 retired-session/commit tombstone; giữ pending/phiên hoạt động và loại completed cũ. Không hứa dedup vô hạn cả uptime. Baseline ID cố định + account/session/boot giữ ranh giới phiên; **không lọc bank date**. Java chỉ hủy/đổi tiền mặt sau đóng rõ `received_state=NONE` và xử lý hết sự kiện gửi trước kết quả đóng.
- `TRANSACTION` chưa ACK gửi lại cùng ID sau 3 giây khi còn kết nối; Java dedup theo tài khoản + ID giao dịch trước kiểm tra trạng thái bill. `RESERVED` chỉ là Java dành giao dịch cho một snapshot; `COMMITTED` chỉ sau RPC được xác nhận thành công. Duplicate không tạo UUID/RPC mới.
- Nếu COMMITTED bị mất, Java nhắc lại chính ACK đã có receipt RPC thành công khi STATUS còn RESERVED đúng boot/phiên, kể cả đã nhập nháp tiếp. Không phát lại RPC, không gửi COMMITTED cho unknown hoặc boot/phiên khác.
- Không chờ âm thanh phát xong hoặc ACK UART để nhận bếp. Chỉ RPC thành công mới tạo nguồn đơn cho bếp. RPC unknown giữ nguyên UUID/snapshot/transaction đã dành riêng.
- Mất UART nhưng hai bên giữ boot/session: handshake rồi SYNC cùng phiên. Đổi boot ID hoặc mất phiên: không phục hồi tự động bằng gán vào giỏ mới, báo cần kiểm tra thủ công theo 08.
- Hàng đợi/khung đọc API có giới hạn theo RAM: API limit64 gồm mốc since_id inclusive, chạm limit là tràn dù có dòng trùng/tiền ra; 32 event/phiên và 64 seen ID. Đầy/body quá lớn/không đọc bù đủ phải báo lỗi/chặn auto, không âm thầm bỏ giao dịch. [08 §9](08_Loa_Chuyen_Khoan.md#9-tài-nguyên-và-giới-hạn-hiện-hành) ghi giới hạn; nhật ký §19 ghi build/thử thật. Java chỉ mở phiên chuyển khoản kế tiếp sau STATUS cho biết ESP32 đã kết thúc phiên trước; **Đơn mới sau commit** không chờ ACK loa để bắt đầu nhập nháp.
- Không hứa exactly-once qua restart. Luồng loa không thêm log cloud/bảng thiết bị hoặc durable recovery; NVS cấu hình/mốc audio không phục hồi phân bổ/dedup RAM của dock, cũng không thay hợp đồng lệnh Supabase tương lai.

## 12.6 Tự nhận dạng và phân cổng UART — 11/11/2026

Discovery dùng chung đường dây 115200/8N1 trước hai giao thức nghiệp vụ khác nhau:

```text
Java → thiết bị: POS_IDENTIFY <nonce>\n
Thiết bị → Java: POS_DEVICE 1 <nonce> <type> <device_id> <wire>\n
```

`\n` trên sơ đồ là **byte LF**, không hai ký tự dấu gạch chéo và n. Nonce mới gồm đúng32 ký tự `0-9a-f`, một dấu cách mỗi trường, không CR/trường dư; Java có thể đặt một LF trước query để đồng bộ đầu dòng. Reply tối đa128 byte kể cả LF. Java chỉ tin phản hồi đúng nonce hiện tại, phiên bản nhận dạng1, type/UID/wire hợp lệ; không nhận diện bằng COM7 hoặc tên CP210x/CH340.

| Type | ID ổn định của từng board | Wire nghiệp vụ |
|---|---|---|
| `ESP32_SPEAKER` | 12 hex hoa từ EFuse base MAC, giữ số0 đầu | JSON-LF revision2 |
| `STM32_TFT` | 24 hex hoa từ UID96, word0→word1→word2, mỗi word8 ký tự | Binary v1/CRC16 |

ID vật lý khác boot_id/message_id/session_id UUID của loa và không thay các kiểm tra phiên thanh toán. Đây là nhận dạng định tuyến trên dây tin cậy, **không xác thực mật mã**. ESP32 trả lời trước kiểm tra JSON/ownerBoot; query không gây mất phiên, đổi baseline/cấu hình/NVS hoặc gửi ACK tiền. TFT chỉ nhận query ngoài frame nhị phân; byte giống query trong payload/CRC không tạo nhận dạng, không render hoặc kéo dài tuổi SCREEN. Parser/buffer/TX hữu hạn.

Một bộ discovery là nơi duy nhất enumerate/mở native COM; cổng đã xác minh chuyển **cùng handle** cho đúng role, không mở lại sau probe. Cổng lạ/bận/sai nonce/sai wire được nhả hoặc không nhận; không thử SCREEN/CONFIG lên cổng chưa biết. Có nhiều ứng viên cùng role thì báo mơ hồ, không chọn theo thứ tự COM; rút thiết bị trùng vai trò thay vì tự chuyển qua lại. Không probe lại lease đang nối. Quét có deadline, giới hạn dòng/byte/số cổng và nghỉ giữa lượt; không SLA nhận dạng hoặc polling ngân hàng.

Mất kết nối thì tìm lại trên COM mới. Khi phiên loa còn hoạt động, khóa **UID vật lý đã nhận**, không đưa lệnh hoặc secret đang chờ sang ESP khác; cùng UID vẫn phải qua boot/session/SYNC như §12.5. Boot thay hoặc mất snapshot vẫn fail-closed, không ghép lại tiền. Cấu hình Wi-Fi/token/account chỉ nhắm loa đã nhận dạng và có STATUS hợp lệ; người dùng không chọn COM trung gian.

Java hạ DTR/RTS trước mở, không chủ động reset/flush luồng nghiệp vụ để dò. Driver/adapter vẫn có thể reset khi mở cổng; không hứa miễn reset tuyệt đối. Đóng app/monitor và đối soát mọi khoản tiền trước nạp hoặc debug thật. Firmware cũ không có reply nhận dạng **không được fallback bằng chọn COM**: cần nạp cả hai firmware mới. Người dùng chọn thử/nạp phần cứng sau; kết quả build/mô phỏng không tự là PASS cắm/rút thật.

