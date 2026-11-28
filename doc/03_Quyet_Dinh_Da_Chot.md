# Sổ quyết định đã chốt và ranh giới triển khai

[Chỉ mục](README.md) · [Context](POS_FB_System_Context.md) · [Điểm mở](10_Diem_Chua_Chot.md)

**Quyết định dock hiện hành 19/11/2026 — nguồn chuẩn duy nhất:** [15 — Dock đơn giản](15_Dac_Ta_Dock_Don_Gian.md). Người dùng giữ Cấp bằng servo/Gọi/Dừng, Gọi thủ công từ Java, hai STM8 fixed ID1/2 độc lập. Không pairing/BIND/RELEASE/epoch/allocation/owner lease/phiên cloud/start–prepare–activate/global READY. Giữ UUID chống lặp, ACK/CRC/timeout, một servo/lần, hiệu chuẩn thật, PD4 và cap30s. [14](14_Dac_Ta_Trien_Khai_Dock_STM32_ESP32_Java.md) toàn bộ là lịch sử, không yêu cầu tương thích.

**Baseline legacy khác bản15:** `dock_state`, `dock_commands`, epoch sequence/chín RPC cũ đã apply/provision; người dùng đã thử một thẻ nhưng chưa nghiệm thu. Build/native/SQL/UI cũ không chứng minh RFv4/UART ASCIIv2/simple API đã chạy. Bản15 đã có source/build/local proof riêng tại15 §11, chưa hosted apply/nạp; dùng đúng hai bảng simple mới/bốn RPC typed, giữ dữ liệu legacy và nghiệp vụ.

**Phần cứng giữ nguyên:** [06](06_Dock_The_Rung.md) chuẩn điện/chân;15 chuẩn hành vi. STM8 giữ driver HSI16MHz/TIM2/WS2812B đã đối chiếu, vẫn cần đo rail/logic/timing/tải/RF. Không giữ STOP để đăng ký sau reset; PD4 chỉ dừng/chặn CALL khi giữ, nhả ổn định20ms. Thay RFv3 cũ đồng bộ bằng RFv4, không fallback; chưa cho phép tự hosted apply/provision/nạp/reset/mở COM.

Cập nhật tài liệu 11/11/2026. SePay User API v1/UART revision 2 là thiết kế duy nhất hiện hành. Kiểm chứng ngày 10/11 và **người dùng xác nhận khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn** ở [nhật ký §19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026). Không có mã đơn/số tiền mới được cung cấp, không suy thành bếp xong/Java hoàn tất hoặc mọi tình huống PASS. Giữ schema/RPC năm bảng và Android; §16–18 là lịch sử, không proof hiện hành.

## Quyết định hiện hành

- ONLINE, một POS Java + một Android bếp; **hosted Supabase project `lotjzhpkjjegffhrqvbw` là database nghiệp vụ duy nhất**. Không MySQL/SQLite/local backend DB, offline engine, ghi kép hoặc MQTT bếp.
- Năm bảng public nghiệp vụ `danh_muc_mon`, `mon`, `bill`, `chi_tiet_bill`, `tien_trinh_bep`; `private.app_roles` kỹ thuật, không bảng nghiệp vụ thứ sáu. [Migration nghiệp vụ](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql) giữ nguyên. Hai bảng dock legacy đã có và hai bảng simple đích không đổi số bảng nghiệp vụ.
- Đọc REST có RLS, ghi RPC nguyên tử/idempotent kiểm tra quyền/transition ở server. Supabase Auth/JWT với vai trò `pos`, `kitchen`, `admin`; key publishable không phải secret hoặc quyền admin.
- Thanh toán vẫn `ma_the=NULL`, thành công cho phép đơn mới ngay không đợi bếp/dock/TFT; hoàn tất sau bếp xong + thu ngân chủ động giao món, không gate trả thẻ. Cấp/Gọi/Dừng là thao tác riêng theo15, không thay RPC tiền/bếp.
- Nháp chỉ RAM, hủy nháp không bill hủy cloud; paid không sửa/không RPC hủy paid. Giữ snapshot giá/tên Java gửi, không bắt refetch giá. UUID `ma_xac_nhan` đóng băng; pending/unknown giữ UUID/snapshot và transaction SePay đã dành riêng, retry cùng danh tính, không bill mới/hủy/chuyển tiền mặt khi đã nhận tiền hoặc kết quả chưa rõ. Hủy/chuyển tiền mặt chỉ trước nhận tiền với kết quả đóng phiên rõ, tiền muộn không áp bill khác.
- Android Kotlin/Compose đã hiện thực projection hạn chế, tự RPC nhận sau full ready-frame và xác nhận xong thủ công. Một chu kỳ UI bình thường đã được người dùng xác nhận thành công đến Java hoàn tất; [mục 11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Hai mốc nhận/xong chỉ `tien_trinh_bep`, không `bill`; không suy ra đã kiểm tra riêng packet/readiness/lifecycle.
- Postgres Changes chỉ `tien_trinh_bep`, INSERT/UPDATE kể cả kết thúc; không active-only subscription. Snapshot mở/reconnect là đối chiếu, không replay/exactly-once.
- Java dùng JavaFX/Maven/Jackson/JDK HTTP và WebSocket; JavaServerPos là vai trò app, không HTTP server trung gian. Mật khẩu/accessToken/refreshToken/phiên ở RAM. Quản trị menu đăng nhập admin tách biệt, không key quản trị tự chế thay Auth.
- Ranh giới lưu trữ loa: NVS chỉ Wi-Fi/token User API/account_number và mốc audio; session/snapshot/dedup/event ở RAM. Không transaction database thiết bị hoặc log cloud; mốc audio không phải receipt RPC. TLS API và tải/phát MP3 dùng mutex/scratch RAM chung hữu hạn, UART/event không chờ playback; poll 6 giây không là SLA. Không thêm schema/RPC/Android hoặc durable recovery.

## Truy vết D01–D23

| Mã | Nội dung và phạm vi hiện nay |
|---|---|
| D01 | Java UI điều phối; hosted Supabase-only, năm bảng nghiệp vụ giữ nguyên; dock theo15 có source/local proof §11, chưa hosted apply/nạp |
| D02 | Thu ngân tạo/thu tiền/theo dõi/giao món/hoàn tất; chủ động Cấp/Gọi/Dừng, không tự Gọi khi bếp xong |
| D03 | TFT hiện hành **STM32F103C8/ST7789 240×320**, source [v3](../STM32_HienBill/STM32F103_HienBill_v3/README.md). UART USART2/115200/8N1, binaryv1/UTF-8/CRC/ACK/phân trang; Java tự nhận `STM32_TFT`/UID96 trên COM bất kỳ. Không dùng F411/172×320 hoặc COM7 cố định cũ |
| D04 | SePay User API v1 → DOIT ESP32 DevKit4 MB không PSRAM → MAX98357A/I2S/loa; UART0/wire2 tới Java. account_number chuỗi chữ số giữ số0 đầu, không UUID/v2 fallback. DIN25/BCLK26/LRCLK27, +5 V/GND chung, loa cầu BTL. Java tự nhận `ESP32_SPEAKER`/EFuse UID cùng lúc TFT, không chọn COM/tắt TFT; phiên tiền pin đúng UID. Hợp đồng [08](08_Loa_Chuyen_Khoan.md)/[discovery](07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026); proof tiền v1 §19, không tự là proof discovery |
| D05 | Tiền mặt giữ nút xác nhận; chuyển khoản tự RPC hiện có sau **một** transaction tiền vào đúng tài khoản/phiên, ID số > baseline và >= tổng. Baseline latest1 phải xác minh được account; empty không sẵn sàng, đọc bù hữu hạn fail-closed khi tràn. Không bank-date >= opened_at gate; giờ Việt Nam → UTC chỉ audit, thứ tự theo ID số. Chấp nhận tiền người khác và khoản ngân hàng cũ đồng bộ trễ thành ID mới có thể ghép nhầm; không xác minh người gửi/nội dung. Một bill, no-sum/no-dư/no-refund; reserve-before-RPC, unknown retry cùng UUID/snapshot/transaction, COMMITTED recovery; restart mất phiên chặn auto. [Luồng](05_Luong_Nghiep_Vu_Trang_Thai_Don.md)/[08](08_Loa_Chuyen_Khoan.md) |
| D06 | Android bếp qua projection + RPC nhận/xong; một chu kỳ UI POS–bếp–POS đã được người dùng xác nhận |
| D07 | ESP32 dock chỉ cầu nối HTTPS Supabase↔UART ASCIIv2; không MQTT, không tự chọn thẻ/tạo CAP |
| D08 | STM32 sở hữu servo/cảm biến/nút/nRF và tự poll từng STM8 RFv4 fixed ID1/2; không pairing hoặc global READY |
| D09 | ESP32 dock riêng loa; USART1 PA9/PA10 ↔ ESP GPIO16/17 UART2, 115200/8N1/3,3V; chân/mạch theo06 |
| D10 | Đúng hai thẻ/khe cố định; thiếu thẻ2 không chặn thẻ1; nhân viên đặt đúng, công tắc không nhận diện thẻ |
| D11 | Khi bấm Cấp, Java chọn vòng1→2 trong các khe đủ điều kiện; server reserve bill/card nguyên tử, không tự đổi thẻ vì timeout |
| D12 | Dock không sạc; pin1S/phần cứng sạc riêng, không thêm ADC |
| D13 | CAP DONE chỉ hoàn tất một chu kỳ servo/tắt PWM; Chờ lấy thẻ riêng không deadline. PB10/PB11 vẫn đóng khi servo đẩy, chỉ hở khi người dùng rút; cạnh30ms mới đánh dấu đã lấy theo CAP |
| D14 | Mọi đặt thẻ vào khe, kể cả boot PRESENT/không CAP, đều STOP đúng ID. Clear mapping trả chỉ sau lấy rồi đặt lại, ngoài chu kỳ; STAT mang UUID CAP/taken_mask, không RETURN_ACK/RELEASE |
| D15 | STM8S103F3P6/nRF24L01+, PD4 STOP, PD3 NPN chung motor/còi active; WS2812B PC3; SPI PC5/6/7, CSN PC4, CE PD2, IRQ không nối; PD1/SWIM/NRST/GND/Vref giữ nguyên; proof firmware cũ không nghiệm thu RFv4 |
| D16 | ON200ms/OFF200ms, cap30s từ kích hoạt đầu; CALL đang rung không kéo dài; STOP/PD4/reset tắt tải. Màu LED theo15 §7, không màu/thao tác pairing |
| D17 | Java Dừng từng ID qua dock, không đòi bếp xong/RF online/sensor; PD4 và nút local độc lập cloud; có Thử gọi/Dừng billNULL theo15 §3 |
| D18 | Cấp nghiệp vụ chỉ khi bill paid/chưa kết thúc/bếp nhận và khe đích đủ điều kiện; servo hiệu chuẩn thật, chỉ một servo/lần; không cản nhập đơn mới sau thanh toán |
| D19 | Hủy nháp RAM, không bill hủy cloud; phiên CK chỉ hủy/chuyển tiền mặt trước nhận tiền và sau kết quả đóng rõ; không khi đã nhận tiền/RPC unknown, tiền muộn không gán bill sau |
| D20 | Paid khóa món/số lượng/giá/ghi chú |
| D21 | Bếp xong + thu ngân hoàn tất; không bắt trả thẻ trước giao món/hoàn tất, trả không tự hoàn tất |
| D22 | Không giám sát pin/kẹt cơ khí trong firmware; thẻ pin sạc1S, phần cứng báo pin; không thêm ADC/sạc/báo pin |
| D23 | Một thẻ một bill, một bill một thẻ; lỗi/needs_check riêng khe không khóa toàn dock; panel hiển thị trạng thái từng ID thay LOCKED tổng |

## Ngữ nghĩa dock hiện hành và lưu trữ simple

Hành vi chi tiết duy nhất tại15; không áp lại nghĩa vụ phiên hoặc “chưa có cloud persistence” của thiết kế cũ. Hai bảng đích `dock_cards_simple`, `dock_commands_simple` chưa apply. Bốn RPC typed và chữ ký cố định tại15 §8.2: `rpc_dock_simple_submit`, `rpc_dock_simple_fetch`, `rpc_dock_simple_report`, `rpc_dock_simple_confirm_card`; đọc SELECT RLS, không direct write hoặc alias RPC cũ. POS/admin điều khiển; device riêng chỉ own dock, không app_roles/quyền nghiệp vụ; kitchen/anon không điều khiển dock.

Giữ chân/mạch06: servo PB6/PB7 TIM4_CH1/2 period20ms; CALL1/2 PA0/PA1; công tắc PB10/PB11 active-low, COM→GND/NO→GPIO/pull-up10kΩ3,3V; LED PB12/PB13, buzzer PA8 qua transistor; nRF SPI1 PA5/6/7, CSN PA4 HIGH, CE PB0 LOW, IRQ PB1 EXTI1; UART PA9/10↔GPIO16/17, SWD PA13/14/NRST. Servo chưa hiệu chuẩn cấm riêng CAP khe đó, không đoán góc/xung hoặc lấy nguồn từ MCU. Cấu hình ESP header local bị ignore theo15 §4, không provision qua Java/NVS/web/BLE; bí mật không vào repo/log.

Giữ UUID/payload khi retry, receipt RAM có giới hạn và sequence RF riêng thẻ tự đồng bộ STATUS; STOP ưu tiên/chặn CALL cũ, timeout hữu hạn. Không hứa exactly-once sau reset RAM. Không replay SENT: ESP restart report UNKNOWN trước fetch; STM reset tải/PWM OFF, tự STATUS/STAT, không đẩy lại. CAP đã SENT/chưa rõ giữ mapping/needs_check riêng khe để đối chiếu, CALL/STOP unknown không tự free hoặc khóa dock.

Java Cấp theo bill đủ điều kiện; Gọi nghiệp vụ thủ công sau bếp xong, Dừng không cần bếp xong. Thử gọi1/2 không bill chỉ khi thẻ không gắn đơn; Dừng theo ID vẫn dùng khi có đơn. CALL/STOP thử được khi chưa snapshot hoặc RF DOWN, phải báo kết quả/chưa rõ chứ không khóa toàn dock; local CALL1/2 không phụ thuộc cloud/OUT.

Đặt thẻ vào khe luôn STOP độc lập CAP/cloud. Trả theo đơn cần đúng cạnh lấy rồi đặt lại sau CAP; nếu trong chu kỳ thì STOP ngay nhưng hoãn báo trả tới cuối chu kỳ khi vẫn PRESENT. STAT lặp returned_cap_id, cloud chỉ gỡ CAP khớp; không free từ LOW boot/hết rung/DONE. picked_up_cap_id là proof rút hiện tại, không xóa bởi null/stale status. Xác nhận kiểm khe vẫn là ngoại lệ CAS sau kiểm thật, không pairing hoặc bước bắt buộc mỗi boot/chờ lấy.

Giữ nguyên dữ liệu `dock_state`, `dock_commands`, epoch sequence và định nghĩa RPC cũ như lịch sử; cutover dừng client/firmware cũ, đối chiếu lệnh chưa rõ và retire quyền EXECUTE chín RPC dock cũ đúng15 §8.4. Không migrate/replay queue cũ, không shim, không đụng bảy RPC nghiệp vụ/helpers/grants/publication. Apply/provision/nạp cần quyền riêng; lượt tài liệu không thực hiện.

## Trạng thái bằng chứng

Ảnh trước fix `DH20261015-0002` (7 Mì tôm/70.000đ, Realtime lỗi) và ảnh `DH20261015-0003` (1 Mì tôm/10.000đ) là bằng chứng lịch sử trước chu kỳ. HTTP401 do Bearer upgrade đã sửa, giữ public key URL/`apikey`, JWT join/refresh và REST JWT; hosted authenticated join/`SNAPSHOT_SIGNAL`, unsubscribe/logout exit 0 đã ghi nhận, không ghi nghiệp vụ. **Chu kỳ thủ công lịch sử USER-CONFIRMED:** Java xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp làm xong → Java “Đã giao món, hoàn tất”. Không cung cấp order ID cho chu kỳ này. [Mục 11 — bằng chứng và giới hạn](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Packet INSERT/UPDATE/ended riêng, reconnect/heartbeat, offline/rotation/retry trùng, gỡ đơn Android và admin/lịch sử vẫn cần bằng chứng riêng. Phần cứng/API/âm thanh và happy path auto v1 đã có bằng chứng §19 nêu ở đầu tài liệu, không suy chúng chứng minh dock/thẻ.
