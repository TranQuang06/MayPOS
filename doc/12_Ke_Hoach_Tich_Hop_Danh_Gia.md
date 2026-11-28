# Tiến độ, kế hoạch tích hợp và đánh giá

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Điểm mở](10_Diem_Chua_Chot.md)

**Kế hoạch dock19/11/2026:** source đã triển khai theo [15](15_Dac_Ta_Dock_Don_Gian.md), build/local proof tại15 §11; chưa hosted apply/nạp/nghiệm thu phần cứng. [14](14_Dac_Ta_Trien_Khai_Dock_STM32_ESP32_Java.md) chỉ là lịch sử. Legacy `dock_state`/`dock_commands`, epoch sequence/chín RPC đã hosted apply/provision; người dùng đã thử một thẻ nhưng chưa nghiệm thu. Không lặp lại để “xác nhận”, không chuyển proof legacy thành PASS simple.

Bằng chứng thanh toán giữ ngày10/11 tại [nhật ký §19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026), không lượt PASS mới. Hosted Supabase/Java/Android, năm bảng/bảy RPC nghiệp vụ giữ nguyên. SePay User API v1/UART revision2 đã build/nạp/thử API/audio thật; người dùng xác nhận khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận. §16–18 lịch sử. Ma trận là tiêu chí, không mọi dòng PASS và không yêu cầu chạy lại happy path.

Đã triển khai migration/interface simple, fixture upgrade local có dữ liệu, STM8 RFv4, STM32 UART ASCIIv2/servo/RF và ESP32/Java bỏ caller cũ. Kết quả build/narrow tests/local integration/UI thật tại15 §11. Tiếp theo: review/drift/kế hoạch backup/quyền riêng cho hosted/cutover/nạp → thử phần cứng được phép. Điện/chân giữ [06](06_Dock_The_Rung.md); không tự SQL hosted/COM/flash hoặc ghi đơn thử.

## 18.0 Tiến độ/bằng chứng đã ghi nhận

| Lớp | Kết quả và giới hạn |
|---|---|
| Mã Java | Java 21.0.9/JavaFX 21.0.7/Maven 3.9.9/Jackson 2.18.3/JDK HTTP–WebSocket; Auth/refresh, async UI, menu/giỏ/thanh toán, tiến độ/hoàn tất, lịch sử, admin menu, hai phương thức và UART loa đã hiện thực. Không có nghĩa mọi UI được nghiệm thu |
| Kiểm tra Java trước đây | Launcher build SUCCESS, 8 `CartTest` PASS; login stage đã mở (mật khẩu rỗng/kitchen-email guard quan sát), launcher mở/đóng exit 0; config health 200/exit 0. Không WSS delivery hoặc UI hai app proof |
| SQL local | 37 assertion hành vi/bảo mật PASS trên PostgreSQL 18.4 UTF-8 với Auth fixture; không nghiệm thu hosted/UI |
| Hosted API/workflow | Ảnh người dùng 17 chỉ đọc + 25 workflow PASS: JWT/quyền/ghi/idempotency/projection bếp/tiền/ẩn/nhận–xong–hoàn tất backend. Đơn test `DH20261015-0001` complete, menu test hidden; không xóa dữ liệu |
| **Java người dùng/ảnh lịch sử trước chu kỳ** | IntelliJ chạy Launcher, thu ngân `thungan@gmail.com` tạo/hiển thị `DH20261015-0002`, 05:00 15/10/2026, 7 × Mì tôm/70.000đ/không ghi chú; chờ bếp nhận, nhận/xong chưa có, Hoàn tất khóa; không gán đơn này cho chu kỳ mới |
| **Realtime chẩn đoán/sửa lỗi trước chu kỳ** | HTTP401 Bearer upgrade đã sửa, giữ JWT join/refresh; hosted authenticated join/snapshot signal PASS/exit 0, không ghi nghiệp vụ; 11 Java tests PASS đã ghi nhận, không phải packet/reconnect proof |
| **Android build/khởi động trước chu kỳ** | Kotlin/Compose BUILD SUCCESSFUL, APK cài, login Android16/API36 emulator đã quan sát; `testDebugUnitTest` ban đầu NO-SOURCE, không tests PASS |
| **Chu kỳ UI thủ công USER-CONFIRMED** | Java xác nhận nhận tiền thủ công → bếp tự động cập nhật đơn → bếp làm xong → Java “Đã giao món, hoàn tất”; [§11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không có order ID/thời điểm/thiết bị/số đo mới; không phải proof SePay |
| **Lịch sử Java/ESP32 §16–18** | Source/build/local smoke, chẩn đoán UART/audio và lỗi/sửa v2 trước cutover giữ phạm vi/phiên bản gốc. Không đổi tên thành proof v1 hoặc giữ v2 như lựa chọn hiện hành |
| **Cutover Java/native ngày 10/11** | Theo §19: 22 Java tests PASS (5 protocol + 17 coordinator), gồm rounded earlier bank date, numeric-ID order, leading-zero account, no-sum, unknown/ACK recovery; native Zig C++17 core PASS. Không chứng minh mọi lỗi live |
| **Firmware cuối/API/audio thật ngày 10/11** | Build/nạp DOIT ESP32 DevKit V1 COM7/hash verified/giữ NVS: RAM tĩnh 119.216/327.680 byte, flash 1.135.813/3.145.728 byte. API → tone → TTS150000 → TTS10000 cùng boot, 33 frame/không lỗi/panic/reboot ghi nhận; người dùng nghe cả ba. Smoke trợ lý có 0 event tiền, không đo heap/stack tối thiểu |
| **Chu kỳ auto USER-CONFIRMED mới** | §19: người dùng chủ động thử khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận. Không có mã đơn/số tiền mới, không gán khoản cũ; **không** suy bếp đã làm xong hoặc POS hoàn tất trong lượt này |

Hai mốc USER-CONFIRMED khác phạm vi: thủ công cũ đủ chu kỳ POS–bếp–POS, tự thanh toán mới tới bếp nhận. Không phải trợ lý chuyển tiền/gọi RPC hosted. Còn UI admin/lịch sử, packet INSERT/UPDATE/ended riêng, reconnect/heartbeat, offline/rotation/process death/retry trùng/gỡ đơn ended và các lỗi/tải loa. Không chạy lại chu kỳ hoặc SQL/workflow để xác nhận.

## 18.1 Trình tự tiếp theo

1. Giữ riêng hai kết quả USER-CONFIRMED §11/§19; không đưa happy path đã xác nhận trở lại việc chưa làm, không gán định danh/tiền đơn cũ hoặc trạng thái bếp xong/hoàn tất cho lượt auto mới.
2. Khi được thực hiện riêng, kiểm chứng packet tiến trình INSERT/UPDATE/ended, reconnect/snapshot UI, heartbeat dài hạn và Android gỡ đơn hoàn tất; happy path không thay các quan sát này.
3. Kiểm chứng offline/mất mạng, background/rotation/process death, pending/unknown/retry trùng; không suy ra từ một chu kỳ thành công. Không gửi password/JWT hoặc tự ghi dữ liệu mới ngoài quyền được cấp.
4. Kiểm chứng UI Java còn lại khi nghiệm thu: admin/menu/danh mục/hiện–ẩn/ảnh local, lịch sử/ngày Việt Nam/chi tiết, giữ draft khi chuyển tiến độ, pending/unknown/idempotency.
5. TFT hiện hành F103C8 v3/ST7789 240×320 theo [source/README](../STM32_HienBill/STM32F103_HienBill_v3/README.md); không F411/172×320. Từ11/11 Java tự nhận TFT/loa bằng nonce/type/UID/wire, mỗi role một handle trên COM bất kỳ; không chọn COM7 hoặc tắt TFT. Người dùng chọn thử/nạp board sau, không lấy ACK/ELF/mô phỏng làm ảnh panel hay PASS cắm-rút thật.
6. Giữ cutover SePay User API v1/account_number và UART revision 2 theo [08](08_Loa_Chuyen_Khoan.md)/[07](07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1); §19 là nguồn bằng chứng hiện hành, §16–18 chỉ lịch sử. Không reset/nạp khi phiên đã có tiền chưa được đối chiếu an toàn. Kế hoạch còn lại là lỗi/giới hạn trong ma trận, không yêu cầu thử lại API/audio/happy path đã xác nhận; fixture không thay live.
7. Triển khai dock đúng15: CAP servo/CALL/STOP, Java gọi thủ công, hai fixed ID tự link độc lập. Hai bảng/bốn RPC simple mới, không pairing/epoch/allocation/lease/phiên. Giữ legacy rows, không replay SENT/lệnh cũ; confirm CAS chỉ ngoại lệ CAP unknown riêng khe, không mandatory boot. Không thêm gate vào thanh toán/hoàn tất.

Năm bảng và RPC thực tế đã có, không bắt đầu lại kế hoạch “thiết kế tám bảng/chọn hosted/Auth/client”. Nguồn: [migration](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql).

## 18.2 Tình huống ứng dụng cần bằng chứng

| Tình huống | Kết quả mong đợi | Cần quan sát |
|---|---|---|
| Thanh toán, bếp chưa nhận | Bill/chi tiết/tiến trình nguyên tử, thẻ NULL; được nhập đơn mới ngay | Dữ liệu/API và UI hai đơn |
| Hủy nháp trước thanh toán | Xóa RAM, không bill hủy cloud | Giỏ UI/dữ liệu |
| Giá/ẩn menu thay đổi | Paid giữ snapshot Java đã gửi | Chi tiết/history UI, không refetch giá bắt buộc |
| Pending/unknown/nhấn lặp | Cùng UUID/snapshot, không thanh toán/đơn trùng | Request định danh/dữ liệu/UI khóa |
| Android hiển thị ready | Tự nhận sau đọc đủ/sẵn hiển thị, không nút nhận/ACK vì commit | UI Android/projection/mốc nhận |
| Android xong | RPC tiến trình/bill nguyên tử, Java thấy đúng đơn, không đổi draft | Hai UI/mốc xong |
| Thu ngân hoàn tất | Chỉ sau bếp xong/giao món + thao tác thu ngân; không trả thẻ gate | Hai UI/bill/ended |
| Realtime INSERT/UPDATE/ended | Event tới client, dấu kết thúc không active-only lọc mất | WSS/log làm sạch/UI/dữ liệu |
| Reconnect/mất event | Snapshot thay UI theo trạng thái chính, không replay/exactly-once | Snapshot/UI trước–sau |
| REST được/WSS lỗi | Báo trạng thái trực tiếp trung thực; không fake success WSS hoặc kết luận REST chết | Hai trạng thái kết nối và hành vi thật |
| Quyền pos/kitchen/admin | Đúng phạm vi RLS/RPC, không client secret/giấu nút thay API quyền | Backend/API và UI tương ứng |

## 18.3 Ma trận hai phương thức — kết quả thực theo §19, không mặc định mọi dòng PASS

Java hai phương thức, một bill chờ/UUID/snapshot, tiền mặt thủ công/chuyển khoản tự RPC từ event ESP32; không đổi schema/RPC/Android. [§19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026) ghi 22 tests Java/native/build/nạp/API/audio và USER-CONFIRMED auto tới bếp nhận. Bảng dưới là tiêu chí cần proof riêng khi được giao, **không** bảng toàn bộ PASS và không yêu cầu chạy lại happy path. Hợp đồng hiện hành là [07](07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1)/[08](08_Loa_Chuyen_Khoan.md), không kết quả local lịch sử §16.

Khi được giao kiểm chứng riêng, ghi đầu vào, mốc mở/đóng phiên, session ID nội bộ, transaction ID, snapshot/tổng/UUID, event UART, lần gọi RPC/kết quả có thẩm quyền và trạng thái UI trước–sau. Che thông tin tài khoản nhạy cảm, không đưa token/WiFi password/JWT vào bằng chứng; không tạo bảng/log cloud phần cứng. Ví dụ tổng 100.000đ dưới đây chỉ là dữ liệu tình huống, không phải benchmark/ngưỡng hiệu năng đã đạt.

| Tình huống dự kiến | Kết quả mong đợi | Quan sát cần thu thập khi được thực hiện |
|---|---|---|
| Tiền mặt | Chỉ nút xác nhận đã nhận tiền gọi RPC; bill tạo một lần với UUID/snapshot đã khóa, không chờ SePay | UI chọn phương thức/nút, request và bill/chi tiết/tiến trình |
| Chuyển khoản chờ bình thường | Không có nút xác nhận tiền; khóa tổng/snapshot/UUID và không mở bill chờ thứ hai | UI, session ID/UUID trước–sau, số bill chờ |
| Baseline lỗi/chưa lấy xong/empty | Latest `limit=1` phải đối chiếu `account_number` và lấy cutoff ID trước WAIT_READY; không phát/gán lịch sử. Empty → API_ACCOUNT_UNVERIFIED, không báo sẵn sàng hoặc yêu cầu chuyển tiền để vượt chặn | Response/account đã che, baseline/ready/UI và không có RPC; newest row là giả định API, không snapshot nguyên tử ngân hàng |
| Account/API/wire | Bearer User API token v1, account_number chuỗi chữ số giữ số 0 đầu, không bank_account_id UUID; UART0 JSON-LF/115200/8N1 revision 2, khác số phiên bản API | Sai tài khoản/UUID/sai wire không được trả bill; không log token/password/account nhạy cảm, không fallback v2 |
| Clock/bank-date làm tròn | Clock cho TLS/mốc/boot vẫn cần hợp lệ; **không** gate bank date >= opened_at. ID mới đúng phiên có thể trả dù ngân hàng22:05:00/UI mở22:05:15; Việt Nam → UTC chỉ audit | Tests rounded date đã có; khi có kiểm chứng live riêng ghi baseline/ID/account/session/date, không suy độ chính xác mọi ngân hàng |
| Thứ tự ID/tiền chính xác | ID so số nguyên dạng chuỗi, không lexicographic/cast32/ngày; nhiều ứng viên xét ID tăng dần. Tiền `.00` → VND nguyên chính xác, không float/làm tròn | ID9/10 hoặc ID lớn và bank date đảo thứ tự; hai ID cùng giờ vẫn riêng; tiền không nguyên không được biến thành đủ tổng. Local tests không thay burst live |
| Một khoản đúng tổng: 100.000đ | Transaction tiền vào mới trong phiên được dành riêng; Java tự RPC đúng một bill, không bấm xác nhận tiền | Transaction ID/thời gian/chiều tiền, UUID/snapshot, RPC và UI/bill |
| Một khoản lớn hơn: 120.000đ | Thanh toán bill 100.000đ; 20.000đ dư không trả bill sau, không tự hoàn | Giá trị bill, transaction dành riêng và bill kế tiếp không được coi đã trả |
| Một khoản nhỏ: 60.000đ | Không RPC, bill giữ chờ/đã nhận chưa đủ; không hủy/chuyển tiền mặt sau nhận tiền | UI khóa, event và số request; UUID/snapshot không đổi |
| Nhiều khoản nhỏ: 60.000đ + 40.000đ | Không cộng dồn thành đủ tiền; vẫn chờ một giao dịch mới tự đủ tổng. Nếu sau đó có một khoản 100.000đ hợp lệ thì chỉ khoản đó được dành riêng để RPC | Danh sách transaction/amount, trạng thái sau từng event, transaction được dành riêng |
| Event lặp/cùng transaction ID | Không dùng lại transaction trong cùng bill hoặc bill sau; không tạo lần thanh toán mới | ID từ SePay/UART/reconnect, số request có phân biệt retry cùng UUID và số bill thực |
| Hai transaction ID khác nhau cùng thời gian | Không gộp hoặc loại nhầm chỉ do cùng `transaction_date`; xử lý từng ID và chỉ dành riêng một khoản đủ tiền cho bill chờ | ID/thời gian, dedup và transaction được dành riêng |
| ID trước baseline, tiền ra, tiền cũ sync muộn | ID <= baseline/tiền ra không trả bill. ID > baseline đúng tài khoản/phiên có thể trả dù bank date cũ theo lựa chọn đã chốt; không người gửi/nội dung đối chiếu | Baseline/ID/account/session/ACK; ghi rõ **rủi ro tiền thực tế cũ đồng bộ thành ID mới có thể bị ghép**, không coi ID mới là proof khách vừa chuyển |
| Burst/cửa sổ v1/saturation | `since_id` bao gồm mốc, baseline phiên cố định, limit64; đọc lại toàn cửa sổ và loại mốc/trùng, không transactions[0]/page/per_page. Chạm64 dòng kể cả mốc/tiền ra, body vượt24.575 byte hoặc tràn32 event phải fail-closed, không nâng cursor/bỏ tiền âm thầm | ID/baseline/cửa sổ/lỗi, UI chặn auto và không RPC từ batch chưa đầy đủ; không hứa đọc đủ ngoài RAM/cửa sổ giới hạn |
| Mất Wi-Fi khi chờ | Giữ bill/UUID/snapshot/phiên nếu boot còn; báo gián đoạn, reconnect đọc bù đúng phiên, không mở bill mới hoặc lấy latest row trả bill | UI mất/kết nối lại, toàn bộ ID bỏ lỡ, kết quả SYNC cuối và không tự resume khi chưa đọc bù đủ |
| Mất USB-UART khi chờ/có event | Chỉ tìm lại đúng UID loa đã pin, dù COM đổi; không gửi lệnh/secret sang ESP khác. Cùng boot/phiên thì handshake/SYNC, event trước SYNCED và không auto trước kết quả cuối | UID/COM/boot/session/ID trước–sau; hai role đồng thời, không hai owner/cổng. Mô phỏng không thay cắm-rút thật |
| Restart Java/ESP32 mất phiên hoặc đổi boot | Chặn auto/reassignment, kiểm tra thủ công ngoài auto; không dựng phiên từ latest SePay. NVS cấu hình/audio không khôi phục snapshot/session/dedup thanh toán RAM | UI boot/session LOST, không RPC mới; không replay khoản cũ hoặc yêu cầu khách chuyển lại để vượt chặn |
| Reserve/RPC pending hoặc unknown | Dành riêng transaction trước RPC; giữ chính UUID/snapshot/transaction qua timeout/response mất, khóa bill mới/hủy/tiền mặt; đối chiếu/retry cùng danh tính tới kết quả có thẩm quyền | ACK RESERVED trước RPC, request trước–sau, UI khóa và một bill thực; tiếng loa không là receipt |
| COMMITTED ACK thất lạc | Chỉ receipt RPC thành công cho phép COMMITTED; gửi lại ACK cùng boot/phiên khi STATUS vẫn RESERVED kể cả đang nhập nháp tiếp, không phát RPC mới. Unknown/boot khác không được fake COMMITTED | Receipt/request/ACK/STATUS trước–sau; tests local đã có, còn fault-injection live riêng |
| Hủy/chuyển tiền mặt trước nhận tiền | Chỉ sau WAIT_CLOSED received_state=NONE và xử lý hết event trước kết quả; đóng pending/unknown vẫn khóa, không mở phiên khác/xác nhận tiền mặt | Thứ tự close/event/kết quả, UI không thoát khi chưa rõ; close race không bỏ khoản đã nhận |
| Hủy/chuyển tiền mặt sau nhận tiền | Bị chặn kể cả tiền chưa đủ hoặc RPC chưa rõ; không xóa snapshot/UUID/transaction | UI thao tác bị khóa, phiên và tiền đã nhận còn nguyên |
| Chuyển khoản đến muộn sau đóng phiên | Không chủ động mang tiền phiên cũ sang bill mới; khoản đã biết/ngoài phiên không tự áp bill khác, không phân loại chắc thì kiểm tra thủ công. Close không chứng minh ngân hàng hết sync trễ; khoản cũ thành ID mới vẫn có rủi ro ghép theo chính sách đã chấp nhận | Phiên cũ/mới/baseline/ID và ranh giới nhận; không hứa loại được mọi late-sync bằng bank date hoặc đóng phiên |
| Khoản tiền người khác đủ lớn, không mã bill | Có thể ghép bill chờ nếu đúng điều kiện; đây là **rủi ro đã chấp nhận**, không đối soát đúng khách/nội dung | Giới hạn trên UI/tài liệu và điều kiện ghép; session ID chỉ nội bộ, không mã khách phải nhập |
| Lỗi audio/TTS hoặc loa không phát | Event vẫn gửi Java độc lập, không đợi đọc xong; đủ điều kiện thì RPC không bị chặn bởi tiếng loa. Audio lỗi/đọc được không chứng minh có/không receipt cloud | Audio/ID/UART/Java/RPC riêng; TEST_AUDIO không tạo transaction/checkpoint tiền/RPC; tone offline khác TTS online thật |
| Cấu hình/NVS/nguồn/chân | DOIT ESP32 4 MB không PSRAM, DIN25/BCLK26/LRCLK27, MAX98357A+5 V/GND chung, loa VO+/VO− không VO− xuống GND; không TFT/QR. NVS giữ Wi-Fi/token/account/audio marker, không phiên thanh toán | Cấu hình tồn tại sau reboot nhưng không auto-rematch phiên mất; nguồn/âm lượng chưa đo, không lộ secret; audio marker sau phát/drain có thể đọc lặp khi cúp nguồn ranh giới |
| TLS/MP3/RAM hữu hạn | Root bundle xác minh TLS/dechunk, ESP8266Audio1.9.7 nguồn MP3 hữu hạn, không LittleFS. Mutex xuyên TLS API và tải/phát MP3; scratch chung24.576/API body24.575/JSON heap8.192 tái dùng/MP3 cap96.000 trang4.096 guard48.000 | Lỗi TLS/mạng/queue/MP3 quá cỡ/heap/decoder/checkpoint; UART/event không đợi audio, API poll có thể trễ. Chuỗi tone+hai TTS đã có không thay tải kéo dài/heap-stack minima |
| Discovery hai role | Chỉ nonce mới + đúng type/UID/wire mới cấp lease, giữ cùng handle; TFT1 và loa2 không gửi nhầm protocol, không chọn COM | Đổi thứ tự COM, cổng bận/lạ/noisy, sai nonce/wire/UID, đồng thời SCREEN/STATUS và mỗi handle một owner |
| Trùng role hoặc thay ESP trong phiên | Nhiều ứng viên không tự chọn; phiên đang hoạt động pin UID, ESP khác không nhận CONFIG/OPEN/ACK chờ của board cũ | Danh sách lease/UID, outbound thực, trạng thái thiếu/mơ hồ; cùng UID nhưng boot mới vẫn chặn auto |
| Query nhận dạng trong frame TFT | Không xử lý query-looking payload/CRC thành identity, không render/ACK vì query; binary hợp lệ sau lỗi/timeout vẫn hoạt động | Native parser thật với fragmented/malformed/NUL/overlong/CRC/timeout/reset/tick wrap; sau đó cần thử UART thật riêng |

Đối chiếu [07](07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1)/[08](08_Loa_Chuyen_Khoan.md)/[điểm mở10](10_Diem_Chua_Chot.md); kết quả có thẩm quyền ở [§19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026). API/audio v2 lịch sử không chứng minh cutover; fixture không thay board/ngân hàng, Test_LoaESP32 không là toàn bộ ghép bill. Không dùng `.ino` cũ transactions[0]/dedup ngày/stream TTS làm chuẩn hoặc mặc định mọi dòng PASS.

## 18.4 Ma trận dock đơn giản — local proof theo15 §11, phần cứng chưa PASS

Baseline/proof cũ giữ tại14: source STM32/ESP32/Java/SQL, native/build/local UI; legacy hosted đã apply/provision/user thử một thẻ, chưa nghiệm thu. Thẻ18/11 RFv3: native C ID1/2 kiểm nhịp/hard cap/duplicate/deadline/wrap/nút/release/cache/mất link/reset, Cosmic HEX/S19/ELF bốn tổ hợp ID/config; card1 Debug flash span4992byte, Release4755byte, RAM tĩnh228byte không gồm stack. Đây chỉ là lịch sử RFv3, không chứng minh RFv4/simple hay timing/motor thật.

Ma trận nghiệm thu theo [15 §10](15_Dac_Ta_Dock_Don_Gian.md); đối chiếu local proof thực tại15 §11, không coi toàn bảng hoặc phần cứng PASS. Chỉ thử hosted/phần cứng khi có quyền riêng; không giả thẻ2 hoặc tạo tiền/đơn hosted để vượt gate:

| Tình huống dự kiến | Kết quả/bằng chứng cần thu |
|---|---|
| Upgrade SQL local có dữ liệu | Tạo đúng dock_cards_simple/dock_commands_simple và bốn RPC simple; business rows/schema/bảy RPC/grants/sequence/publication và legacy rows/definitions không đổi. Chín RPC dock cũ chỉ bị retire EXECUTE authenticated trong migration cutover; không replay/copy command cũ |
| Auth/RLS | POS/admin submit/confirm đúng quyền; device own dock fetch/report/SELECT, không app_roles/business access; kitchen/anon không điều khiển. Không raw write/service_role, không lease/session mới |
| Queue/HTTP mất phản hồi | UUID/canonical payload idempotent, TTL10giây không làm mới; STOP ưu tiên, không replay SENT kể cả ESP restart/claim HTTP lost. Report lặp đúng receipt; CAP unknown giữ mapping riêng khe |
| Cấp nguồn/chỉ thẻ1 | STM tự STATUS ID1/2, thẻ1 link và Java Thử gọi1/Dừng1 tới RF dù thẻ2 vắng; không start/prepare/activate/pairing/giữ PD4 đăng ký |
| Java nghiệp vụ | Cấp paid/chưa ended/bếp nhận, chọn vòng giữa khe đủ điều kiện; Gọi thủ công sau bếp xong, Dừng không đòi bếp xong. Thử gọi billNULL chỉ khi không gắn khách; không sửa payment/Android để thử |
| Nút local PA0/PA1 | Gọi đúng fixed ID không đòi cloud/OUT, giữ không gọi lặp; STOP/PD4 ưu tiên. Không làm trả/free/bill complete |
| Servo/CAP/lấy | calibrated=false chỉ chặn CAP khe đó; một chu kỳ/tắtPWM/DONE ngay cả còn PRESENT. Chờ>30s không SENSOR_TIMEOUT/đẩy lại; thực sự rút30ms mới proof đúng CAP. Mọi đặt/boot PRESENT STOP không cần CAP; lấy+đặt trong chu kỳ STOP ngay/báo return hoãn. Đo xung/nguồn/switch thực tế, local proof không physical PASS |
| CAP timeout/reset | Không tự đẩy lại/đổi thẻ; SENT chưa rõ thành UNKNOWN và needs_check khe đó. Thẻ còn lại tiếp tục; CALL/STOP unknown không khóa toàn dock. Không khẳng định exactly-once qua mất RAM |
| Return/confirm ngoại lệ | ABSENT→PRESENT30ms sau CAP rời khe, ngoài toàn chu kỳ; STAT UUID CAP lặp, server clear đúng CAP hiện tại, stale return không clear CAP mới. Không RETURN_ACK xuống STM. BootLOW không tựfree; confirm CAS sau kiểm thực tế chỉ ngoại lệ, không bắt buộc mọi boot |
| UART ASCIIv2 | USART1 PA9/10↔ESP GPIO16/17, 115200/8N1/3,3V; CRC/field/length256/timeout100ms/overflow, UUID duplicate/conflict/cache16, ACK retry300ms×3/kết quả30s, STOP không bị HTTPS chặn. UART0 chỉ log/nạp |
| RFv4 fixed ID | Không fallback v3/BIND/RELEASE; STATUS tự link, sequence per-card lấy last_processed_seq, không wrapUINT32_MAX. Retry cùng frame100ms×3, STOP thắng CALL cũ; CALL từ chối vì giữ PD4 vẫn tiêu thụ sequence để không tự bật khi retry sau nhả. Auto-ACK không thay application reply/motor |
| Thẻ reset/nút/nhịp | PD3OFF lúc boot/reset; ON200/OFF200ms tối đa30s từ kích hoạt đầu, CALL đang chạy không gia hạn; PD4 giữ chặn CALL/nhả20ms không tự bật, SWIM/NRST dùng được. Reset phát hiện thì ngừng retry CALL cũ/báo unknown |
| Freshness/mất mạng | p_status=null khi STAT quá3s/chưa có, không fake last_seen từ HTTP; CAP cần snapshot≤5s/RFđích≤3s. Mất cloud không chặn local/PD4; UI tách network/UART/RF từng thẻ |
| Điện/LED/timebase | Giữ TIM2/HSI/driver/chân06, đo WS2812B/rail/DATA/nguồn RF/motor/còi; không chọn rail chưa đo. Đo stall servo/sụt áp/nhiễu/bounce, không dùng nguồn MCU cho servo |
| Cutover/hardware được phép | Dừng dock cũ, đối soát lệnh/CAP cũ, review/backup miễn phí hoặc ngoại lệ mới và quyền hosted/nạp riêng. Thử một thẻ→thẻ2→hiệu chuẩnservo→CAP/return có đơn thử được phép→loss/reset/duplicate; không bắt tiền thật |

Trả/dừng/hết rung không tự hoàn tất; hoàn tất không gate trả. TFT/loa/SePay và proof§19 giữ riêng, không bị dock cutover thay đổi. Không đưa kết quả dự kiến thành PASS.

## 18.5 Đo lường khi được thực hiện

Tách commit→Android hiển thị/nhận, bếp xong→Java, reconnect→snapshot; chuyển khoản tách mở phiên→baseline/ready, SePay→ESP32→UART→Java→RPC và phục hồi. Audio riêng commit, poll6giây không SLA; TLS/MP3 tuần tự có thể trễ. Discovery đo cắm→identity→STATUS/ACK/reconnect khi được thử thật. Dock simple cần đo riêng poll→UART→RF, CAP→cảm biến và return, không suy từ proof legacy. Chưa số đo độ trễ/tỷ lệ/ngưỡng toàn mô hình/minima heap-stack; build/local UI không benchmark hoặc physical PASS. Không tự chạy tiền/SQL/COM thật hay lặp USER-CONFIRMED để xác minh.
