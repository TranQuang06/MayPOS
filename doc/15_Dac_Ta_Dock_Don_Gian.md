# 15. Đặc tả dock đơn giản — hợp đồng triển khai lại

**ĐÃ CHỐT VỚI NGƯỜI DÙNG 19/11/2026; SOURCE/LOCAL PROOF TẠI §11–19. §12 TÁCH SERVO/LẤY THẺ; §13–15 SỬA NETWORK; §16 MỐC TLS/AUTH VÀ PROVISION; §17 UI THEO BILL; §18 CALI SG90; §19 TRẢ THẺ GIẢI PHÓNG LIÊN KẾT KHÔNG CHỜ BILL.** File này là nguồn chuẩn dock; file06 giữ điện/chân, file14/RF/phiên cũ chỉ lịch sử. Phân biệt log/ảnh người dùng, build/local tests với thao tác hosted/nạp và nghiệm thu cơ khí; trợ lý không tự hosted/nạp.

## 1. Những gì người dùng đã chọn

- Giữ đủ **Cấp thẻ bằng servo, Gọi, Dừng**. Java do nhân viên thao tác, không tự gọi khi bếp xong.
- ESP32 chỉ làm cầu nối Supabase↔UART. STM32 điều khiển cảm biến, servo, nRF và hai STM8 ID cố định1/2. Từng thẻ hoạt động độc lập; thiếu thẻ2 không chặn thẻ1.
- **Không pairing, không giữ PD4 để đăng ký, không BIND/RELEASE, không epoch/allocation, không owner lease hoặc phiên cloud, không nút Bắt đầu phiên/Đăng ký/Kích hoạt hai thẻ.** Cấp nguồn là tự kiểm tra liên lạc. PD4 chỉ dùng dừng tải/chặn gọi khi đang giữ.
- Giữ an toàn cốt lõi: ID lệnh chống lặp, ACK và kiểm lỗi truyền, timeout hữu hạn, một servo mỗi lần, hiệu chuẩn thật, nút dừng tại thẻ và hard cap30giây. Không tự đẩy lại vì mất phản hồi/reset.
- Chọn **hai bảng kỹ thuật đơn giản mới**, giữ nguyên dữ liệu dock cũ. Không sửa/xóa năm bảng nghiệp vụ hoặc các RPC thanh toán/bếp/menu. Chốt thiết kế không cấp quyền apply hosted, nạp/reset board hay ghi đơn thử.
- Vẫn dùng Auth/RLS cơ bản và HTTPS; đây là ranh giới bảo vệ database có dữ liệu, không phải thủ tục đăng ký thẻ. Không dùng service_role/mật khẩu DB trên client.

## 2. Phạm vi, baseline và đường triển khai

Java→Supabase→ESP32 dock→UART→STM32 dock→nRF24→STM8. ACK/kết quả/trạng thái đi ngược lại; Java không nối USB trực tiếp dock. ESP32 dock khác ESP32 loa. Không MQTT, server mới, database local, ứng dụng Android mới hoặc thay phần ghép tiền.

Đường source giữ nguyên: `DockRung_v3/DockRung_v3/`, `ESP32_DockRung/`, `TheRung_v3/`, `MayPos/java-pos/`. Tên thư mục v3 không có nghĩa RF vẫn dùng version3. Triển khai thay thế đồng bộ trong các project này, xóa state machine/payload/caller/test hợp đồng cũ đã obsolete; không thêm lớp tương thích giả hoặc tiếp tục start/prepare/activate ở nền.

Baseline thực: năm bảng `danh_muc_mon`, `mon`, `bill`, `chi_tiet_bill`, `tien_trinh_bep` và `private.app_roles` đã có dữ liệu. `dock_state`, `dock_commands`, epoch sequence và chín RPC dock cũ đã được người dùng apply/provision; đã thử một thẻ nhưng chưa nghiệm thu. Các proof build/native/SQL/UI của file14 chỉ thuộc bản cũ, không chứng minh bản đơn giản này đã chạy.

## 3. Trách nhiệm và nghiệp vụ

- Java đọc trạng thái, chọn vòng1→2 giữa các khe đủ điều kiện khi nhân viên bấm Cấp, tạo UUID lệnh trước khi gửi; hiển thị đang chờ/kết quả/chưa rõ. Khi một khe không đủ điều kiện, không khóa khe còn lại.
- Supabase lưu hàng đợi lệnh và trạng thái gần nhất, kiểm tài khoản/quyền và điều kiện liên kết đơn; không điều khiển servo hoặc sở hữu phiên MCU.
- ESP32 polling khoảng1giây, chuyển lệnh mới chưa hết hạn, chuyển nguyên UUID/order/card/op, báo kết quả và trạng thái. Không tự chọn thẻ, tự tạo lệnh Cấp hoặc coi HTTP ACK là cơ khí thành công.
- STM32 sở hữu phần cứng và sequence RF; tự poll từng thẻ. Cảm biến trả, servo và nút xử lý nonblocking, không phụ thuộc Java đang mở. Local CALL1/CALL2 gọi đúng ID1/2, không phụ thuộc Supabase hoặc trạng thái OUT; nhấn giữ không gọi lặp.
- STM8 trả STATUS, nhận CALL/STOP theo ID cố định; không biết bill, cloud, Java, khe hoặc phiên cấp. Motor/còi chung nhịp200ms ON/200ms OFF, tối đa30giây; CALL khi đang rung không gia hạn. STOP/PD4/reset tắt tải.

**Giữ nghiệp vụ đã có:** thanh toán vẫn `ma_the=NULL`; commit xong nhập đơn mới ngay. Cấp nghiệp vụ chỉ cho bill đã thanh toán, chưa kết thúc và bếp đã nhận; Gọi nghiệp vụ do nhân viên bấm sau bếp xong, đúng thẻ đang gắn đơn. Dừng không cần bếp xong. Trả thẻ không tự hoàn tất đơn; hoàn tất không bắt buộc trả thẻ. Không sửa snapshot/UUID thanh toán, Android, TFT, loa/SePay hoặc discovery hai thiết bị hiện có.

Để thử một thẻ không cần tạo bill/thu tiền: panel có **Thử gọi1/2, Dừng1/2** gửi CALL/STOP với billNULL; CALL thử chỉ khi khe đó không gắn đơn khách. Dừng theo ID vẫn dùng được khi có đơn. Không có Cấp thử vô điều kiện: Cấp trong app theo nghiệp vụ trên; hiệu chuẩn cơ khí phải đo riêng trước. CALL/STOP được phép thử khi chưa có snapshot hoặc RF đang DOWN, trả lỗi/chưa rõ nếu không liên lạc được; không dùng RF DOWN để khóa toàn dock.

## 4. Phần cứng và công cụ giữ nguyên

| Khối/chức năng | Chân và cấu hình bắt buộc |
|---|---|
| STM32F103C8T6 nRF/SPI1 | PA5 SCK, PA6 MISO, PA7 MOSI, PA4 CSN HIGH mặc định, PB0 CE LOW mặc định, PB1 IRQ/EXTI1 cạnh xuống |
| STM32 nút/cảm biến | PA0 CALL1, PA1 CALL2 pull-up/nhấnLOW; PB10 khe1, PB11 khe2, có thẻLOW, COM→GND/NO→input, pull-up khoảng10kΩ/3,3V |
| STM32 hiển thị/tải | PB12 LED1, PB13 LED2; PA8 buzzer active HIGH qua transistor, resetOFF; PB6 TIM4_CH1/PB7 CH2 servo, period20ms |
| UART dock | STM PA9 TX→ESP GPIO16 RX2; PA10 RX←GPIO17 TX2; 115200/8N1, không flow control, 3,3V/GND chung |
| STM32 nạp | PA13/PA14 SWD, NRST, GND/Vref; giữ FLASH64KiB/RAM20KiB, không nâng linker để qua build |
| ESP32 dock | Classic WROOM-32/DOIT không PSRAM; đối chiếu module thật; GPIO1/3 UART0 chỉ nạp/log, không trộn với UART2 |
| STM8S103F3P6 | PD4 STOP pull-up/LOW; PD3 HIGH bật chung motor+còi qua một NPN; PC3 DATA WS2812B; PC5 SCK/PC6 MOSI/PC7 MISO, PC4 CSN, PD2 CE; không IRQ; giữ PD1 SWIM/NRST |

Nguồn servo theo dòng stall thực, không lấy từ rail/GPIO MCU; mass chung/tách dòng tải. nRF3,3V có100nF+~10µF sát module, không dùng5V/pin1S trực tiếp. Thẻ pin1S/phần cứng sạc riêng, không thêm ADC. Rail STM8/WS2812B và mức DATA chưa đo thì ghi CHƯA XÁC ĐỊNH, không tự chọn. Giữ driver HSI16MHz/TIM2/WS2812B đã đối chiếu nhưng phải đo timing thực; không lấy TIM4 demo v2 thay timebase thẻ.

ESP32 cấu hình bằng code `include/config_local.h` bị Git ignore; mẫu `config.example.h`. Giữ WIFI_SSID, WIFI_PASSWORD, SUPABASE_URL, SUPABASE_PUBLISHABLE_KEY, DOCK_DEVICE_EMAIL, DOCK_DEVICE_PASSWORD, DOCK_ID. URL gốc đúng `https://lotjzhpkjjegffhrqvbw.supabase.co`, không Dashboard/rest/auth path. Tái sử dụng tài khoản device riêng đã tạo nếu kiểm tra phù hợp, không thêm vào app_roles. Không NVS/web/BLE/provision qua Java và không in secret; binary chứa credentials không được công khai.

Trong bản vận hành, LED dock PB12/PB13 chỉ báo presence: sáng khi khe PRESENT ổn định, tắt khi ABSENT/chưa biết; không dùng LED để xác nhận bill/pairing hoặc servo đã hiệu chuẩn. Buzzer PA8 một tiếng100ms khi chu kỳ CAP/trả được xác nhận, ba tiếng100ms/gap100ms khi một thao tác người dùng bị từ chối/chưa rõ; không kêu lỗi vì khách chưa lấy thẻ, không kêu lặp theo poll/duplicate/thẻ2 vắng. Xử lý nhịp nonblocking; OFF khi reset. Ngoại lệ duy nhất trong image bảo trì§18: PB12 báo PWM khe1 đang bật, không phải presence; PB13/còi tắt.

## 5. Luồng Cấp/Gọi/Dừng/Trả và reset

### 5.1 Cấp

1. Java dùng trạng thái mới≤5giây của **khe đích**: PRESENT, servo đã hiệu chuẩn/IDLE, RF của thẻ đích UP và alarmOFF, không giữ bill/CAP chưa rõ. Chọn vòng, gửi đúng card; server kiểm lại điều kiện và reserve bill/card nguyên tử. Không đòi thẻ còn lại READY/online/có mặt.
2. STM32 kiểm lại cảm biến ổn định30ms, servo/calibration, RF đích mới≤3giây và không có servo nào đang chạy. Không đạt thì FAILED trước tác dụng; không tự đổi sang thẻ khác. Không BIND trước servo.
3. Chỉ một chu kỳ PUSH→HOLD→RETRACT→SETTLE. PUSH đổi xung, hold bao gồm di chuyển+giữ; hết chu kỳ tắt PWM và trả CAP DONE/NONE: **chỉ hoàn tất chu kỳ điều khiển servo, chưa chứng minh người dùng lấy thẻ**. Nhả quyền servo cho khe khác ngay khi chu kỳ xong. Không giữ PWM/đẩy lại trong lúc chờ lấy.
4. Thông số từng khe: calibrated, rest_us, push_us, hold_ms, retract_ms, settle_ms; bỏ exit_timeout_ms. Chưa đo thì calibrated=false, cấm riêng CAP khe đó; vẫn gọi/dừng/STATUS được. Chu kỳ phải dưới29000ms, cộng ngân sách UART/RF dưới timeout kết quả30giây. Không đặt hạn30giây cho người dùng rút thẻ.
5. Người dùng xác nhận: servo đẩy ra nhưng PB10/PB11 **vẫn LOW khi thẻ còn trong khe**, chỉ HIGH khi rút thực sự. Sau CAP, cạnh PRESENT→ABSENT ổn định30ms mới đánh dấu đã lấy bằng UUID CAP hiện tại. CAP DONE nhưng chưa có dấu này là **Chờ lấy thẻ** bình thường, không UNKNOWN/needs_check do chờ lâu. Có thể lấy trong hoặc sau chu kỳ; boot ABSENT không giả thành đã lấy.

### 5.2 Gọi và dừng

Gọi theo ID1/2 qua nút local hoặc Java; không cần chuẩn bị phiên. STM tự STATUS/đồng bộ sequence riêng thẻ rồi CALL; STOP ưu tiên hơn CALL/STATUS, hủy retry CALL cũ. Thẻ đang giữ PD4 từ chối CALL; nhả ổn định20ms mới nhận. Không RF reply: UNKNOWN, không khẳng định tải chưa chạy/đã dừng. Giữ hard cap và PD4 độc lập mạng.

### 5.3 Trả

**Bất kỳ lần đặt thẻ vào khe** (ABSENT→PRESENT ổn định30ms, kể cả lần PRESENT đầu sau boot) đều yêu cầu STOP đúng ID, không cần CAP/bill/cloud hoặc biết thẻ đã ra trước đó. Mỗi cạnh chỉ tạo một ý định STOP, không spam mỗi poll; nếu RF mất thì giữ ý định tới khi liên lạc lại/dừng được, không giả tải đã tắt. Giữ thẻ trong khe không liên tục chặn thao tác Thử gọi có chủ ý sau đó.

Xác nhận **kết thúc lượt dùng thẻ** độc lập trạng thái bill: phải có CAP hiện tại đã quan sát lấy thực sự rồi đặt lại. STM lặp `returned_cap_id` khớp UUID CAP; chỉ phát sau toàn bộ chu kỳ servo. Nếu lấy rồi đặt lại trong chu kỳ: STOP ngay, hoãn báo trả tới khi chu kỳ xong và vẫn PRESENT; không làm mất cạnh trả. Cloud gỡ mapping khi nhận return khớp CAP, kể cả bỏ lỡ report lấy. Ngoài ra, khi cloud đã lưu proof lấy khớp CAP từ report trước, một report vật lý mới PRESENT/servoIDLE với dấu lấy đã xóa có thể xác nhận trả dù STM mất CAP RAM sau reset; chỉ clear đúng card/CAP đã SENT, ghi last_return_cap_id. Không free từ raw presence đơn lẻ/LOW boot trước lấy/hết rung/CAP DONE. `taken_mask` xóa khi trả/CAP mới/reset; returned UUID lặp tới CAP mới/reset. Không RETURN_ACK/BIND/RELEASE. Trả không hoàn tất bill; bill đang bếp nhận/đã xong/đã hoàn tất hoặc không còn trong danh sách phục vụ đều không gate trả.

### 5.4 Mất mạng/reset/kết quả chưa rõ

- Poll/HTTP lỗi chỉ báo offline và dừng nhận lệnh cloud mới; không khóa toàn bộ STM/RF. Nút local và PD4 tiếp tục hoạt động. Snapshot cũ không được cập nhật last_seen như dữ liệu mới.
- ESP restart: trước nhận lệnh mới, đọc các command SENT của chính dock và report UNKNOWN, không phát lại chúng xuống UART. Thực hiện lặp cùng ID an toàn nếu HTTP mất phản hồi; không chạy lại servo để đối chiếu. QUEUED chưa từng giao chỉ được nhận nếu chưa hết hạn.
- STM32 khởi động ở PWM/tải OFF, sau đó lần lượt đưa các servo đã hiệu chuẩn về `rest_us` rồi tắt PWM; vẫn poll STATUS/STAT, không replay lệnh đã mất RAM hoặc tự gỡ đơn vì boot. ESP đang chờ kết quả phát hiện reset hoặc hết30giây thì UNKNOWN; không tự chạy lại.
- Chỉ CAP đã SENT/chưa rõ mới đặt `needs_check` ở **khe đó**, giữ liên kết để người vận hành kiểm cơ khí; thẻ khác vẫn dùng được. CALL/STOP unknown không khóa dock hoặc biến thẻ thành đã trả.
- Nếu reset làm mất cạnh trả, Java có thao tác ngoại lệ **Xác nhận đã kiểm tra khe** theo từng thẻ, hiển thị bill/CAP cũ và yêu cầu người vận hành thực sự đưa đúng thẻ về/PRESENT, tắt tải, kiểm không còn servo chạy. Đây không phải pairing hoặc bước bắt buộc mỗi boot; server CAS theo CAP hiện tại, không xóa bill/receipt lịch sử. Không tự xác nhận hộ người dùng.
- **Đặt lại dock và hai thẻ** kiểm tra hai khe PRESENT, snapshot mới (0–5 giây), alarm OFF, servo IDLE và đã hiệu chuẩn, không còn lệnh xung đột. Dock nhận HOME, lần lượt đưa hai servo về vị trí nghỉ, không chạy xung đẩy. Chỉ khi dock báo DONE và CAP vẫn khớp thì server gỡ hai liên kết trong một giao dịch. Không giả trạng thái cảm biến, đổi đơn hay xóa lịch sử. Không có phản hồi góc servo: DONE xác nhận chu kỳ điều khiển, không chứng minh cơ cấu không kẹt.

## 6. UART đơn giản v2 — không có phiên

Chọn ASCII theo dòng để dễ quan sát, không JSON parser trên STM32. Tối đa256byte kể cả LF; CRLF được nhận bằng bỏ CR trước LF. Mọi frame có dạng `<body>|<CRC4>\n`; CRC-16/CCITT-FALSE poly1021/initFFFF/xorout0, không reflection, tính trên ASCII body **không gồm dấu | cuối/CRC/LF**. CRC là4hex HOA; UUID là32hex thường không dấu gạch, `0` nghĩa không có ID. Số là decimal không dấu, không khoảng trắng. Parser kiểm số field/miền/length, timeout dòng100ms, tràn thì bỏ tới LF và báo lỗi, không thực thi dòng bị cắt.

| Body | Ngữ nghĩa |
|---|---|
| `CMD\|uuid32\|order\|card\|CAP` hoặc CALL/STOP | order là positive bigint server trong miền1..INT64_MAX, card1/2. HOME logic đi qua ESP32 cũ dưới dạng STOP/card1, với UUID dành riêng `444f434b-xxxx-8xxx-[89ab]xxx-xxxxxxxxxxxx`. Chỉ STM32 mới nhận dạng UUID đó là HOME cho cả hai servo. STOP bình thường giữ nguyên. |
| `ACK\|uuid32\|ACCEPTED` hoặc DUPLICATE/REJECTED | Nhận frame, không chứng minh tác dụng vật lý; REJECTED vẫn có RES/FAILED với reason |
| `RES\|uuid32\|result\|reason` | result DONE/FAILED/UNKNOWN; ví dụ `RES\|uuid32\|DONE\|NONE`; kết quả cuối theo command ID, không theo ACK |
| `RES\|uuid32\|DONE\|HOME_DONE` | STM32 mới báo hoàn tất đưa cả hai servo về vị trí xuất phát. Supabase chỉ dùng xác nhận này để gỡ hai liên kết sau HOME; `DONE\|NONE` từ STOP của STM32 cũ không đủ. |
| `STAT\|uptime\|present_mask\|rf_mask\|alarm_mask\|servo_card\|calibrated_mask\|fault1\|fault2\|cap1\|cap2\|returned1\|returned2\|taken_mask` | Bit0 thẻ1/bit1 thẻ2; mask0..3; servo_card0/1/2; cap/returned UUID32 hoặc0. taken bit chỉ hợp lệ khi cap tương ứng khác0 và đã thấy người dùng rút sau CAP.14 body fields, tối đa256byte/CRC không đổi; không nhận dạng STAT cũ thiếu taken_mask |

STAT đầu tiên chỉ phát sau khi debounce cảm biến khởi tạo xong (ít nhất30ms); trước STAT đầu tiên ESP report statusNULL, không tự dựng mask0 thành ABSENT. Khi rf_mask của một thẻ bằng0, alarm của thẻ đó report UNKNOWN, không suy OFF chỉ từ alarm_mask0; chưa có link không khẳng định module hỏng.

Reason tối thiểu: NONE, NO_CARD, BUSY, NOT_CALIBRATED, RF_TIMEOUT, RF_STALE, RF_FAULT, BUTTON_HELD, UART_TIMEOUT, EXPIRED, BAD_FRAME, SUPERSEDED, MCU_RESET, ESP_RESTART, RESULT_TIMEOUT. Bỏ SENSOR_TIMEOUT do không còn deadline rút thẻ. Không biến mọi lỗi thành CONFLICT/khóa dock. Sai CRC/UUID thì bỏ frame; CRC/UUID hợp lệ nhưng op/miền sai trả REJECTED và FAILED/BAD_FRAME.

ESP giữ cùng UUID/order/op qua retry UART, ACK timeout300ms/tối đa3 lần; không mở vòng gửi mới sau hết ngân sách. Hạn lệnh do ESP kiểm trước mỗi lần gửi, không làm mới từ poll/retry; không giữ lệnh trong queue STM để chạy muộn: BUSY thì từ chối trước tác dụng. Kết quả chờ tối đa30giây, CAP đang chạy vẫn kết thúc một chu kỳ hữu hạn. UART RX ISR/ring, TX queue và main loop nonblocking; network task không chặn UART/STOP. Không malloc trong STM32.

STM cache16 receipt RAM, giữ CAP gần nhất mỗi khe tới CAP tiếp theo; duplicate cùng ID/payload trả receipt, không phát PWM/RF lần nữa. Cùng ID khác nội dung bị từ chối. Giữ order gần nhất per-card/STOP để CALL cũ không chạy sau STOP; không dùng clock cloud đồng bộ với uptime MCU. STAT/ACK không làm evict CAP receipt. UART không log trên đường dữ liệu; USB UART0 ESP chỉ log kỹ thuật không secret.

## 7. RF v4 — fixed ID, tự link, không BIND

Đổi cả STM32 và hai STM8 đồng bộ; không nhận v3/v2 như fallback. Giữ nRF vật lý: channel76, 1Mbps,0dBm (mức phát tối đa nRF24L01+), CRC16 radio, address5byte, payload cố định32byte, pipe0 auto-ACK. Từ26/11: dock SETUP_RETR0x2F (750µs/15 retry), thẻ giữ0x23 (750µs/3 retry); đây là tăng độ bền truyền của dock, không tăng dBm. ID1 `45 55 67 30 01`, ID2 `45 55 67 30 02` theo thứ tự byte SPI. STM8 CARD_ID build riêng1/2; khác ID là nhận diện phần cứng cố định, không phải thủ tục pairing.

Request32byte little-endian, các byte không dùng phải zero:

| Byte | Nội dung |
|---|---|
|0..3|42 5A 04 01 (magic/version4/request)|
|4|card_id1/2|
|5|op0STATUS/1CALL/2STOP|
|6..9|sequence uint32; STATUS=0, CALL/STOP khác0|
|10..11|duration uint16: CALL30000, còn lại0|
|12..31|zero|

Reply32byte:0..2=`42 5A 04`, byte3=02,4card,5op echo,6..9sequence echo;10result (0STATUS_OK/1STARTED/2ALREADY_RUNNING/3STOPPED/4STALE/5BUTTON_HELD/6BAD_REQUEST/7RADIO_FAULT);11alarm0OFF/1ON;12button0/1;13radio_fault0..3;14..17last_processed_seq uint32;18..21remaining_ms uint32≤30000;22..25uptime_ms uint32;26..31zero. STATUS không làm đổi output hoặc sequence và không bị chặn vì chưa từng bind. Frame sai magic/version/card bị bỏ, không trả application reply cho thẻ khác.

STM32 tự poll STATUS khoảng1giây mỗi thẻ kể cả chưa mở app/mất mạng/thiếu thẻ còn lại; link mới≤3giây là UP. Trước CALL/STOP mới, lấy sequence lớn hơn counter đã dùng và last_processed_seq trả về của **thẻ đích**, không dựa counter cloud. Cách tự đồng bộ này xử lý STM reset mà không cần operator đăng ký. Tại UINT32_MAX không wrap để phát lệnh cũ; báo lỗi riêng thẻ, dùng PD4/hard cap và bảo trì có kiểm tra tảiOFF.

STM8 lưu last seq/op/result RAM cho mọi CALL/STOP hợp lệ có seq mới, **kể cả CALL bị từ chối BUTTON_HELD**: retry sau khi nhả nút không được tự trở thành lần gọi mới. Seq bằng last và cùng op trả kết quả cũ với trạng thái hiện tại, không gia hạn rung; thấp hơn trả STALE; cùng seq khác op trả BAD_REQUEST. STOP seq mới thắng CALL cũ. Retry cùng frame tối đa3 lần, timeout100ms/lần; không tạo seq mới cho retry cùng thao tác. Một giao dịch RF toàn dock mỗi lần, STOP ưu tiên. Dock TX→TX_DS hoặc MAX_RT→PRX (vẫn chờ application reply khi mất auto-ACK), ngân sách TX20ms; thẻ đợi khoảng600µs sau auto-ACK rồi PTX reply, trở lại PRX; giữ bounded SPI/TX/FIFO/MAX_RT handling của driver. Auto-ACK radio không phải application reply hoặc đo motor.

Ánh xạ kết quả RF sang RES: STARTED/ALREADY_RUNNING của CALL và STOPPED của STOP → DONE/NONE; BUTTON_HELD → FAILED/BUTTON_HELD; BAD_REQUEST → FAILED/BAD_FRAME; STALE → UNKNOWN/RF_STALE; RADIO_FAULT → UNKNOWN/RF_FAULT; hết ngân sách không reply → UNKNOWN/RF_TIMEOUT. STATUS chỉ cập nhật quan sát, không tạo receipt command cloud.

STM8 boot/reset outputOFF, không khôi phục rung từ flash. Không hứa chống lặp tuyệt đối qua reset RAM của thẻ; phát hiện reset thì dừng retry CALL cũ, báo chưa rõ, chỉ nhận thao tác mới rõ ràng. Giữ LED vàng chờ/chưa link, xanh lá link, xanh dương theo tải, đỏ mất link, tím lỗi radio; không cần phối hợp màu để pair.

## 8. Supabase mới — hai bảng nhỏ, không phá dữ liệu cũ

Đọc skill Supabase trước SQL. Chỉ viết migration tiến mới, không sửa/replay bất kỳ migration đã có; kiểm drift trước hosted apply để biết đã chạy001/002 hay chưa. Dùng đúng project có dữ liệu, không db reset, DROP/TRUNCATE/CASCADE, reseed, sửa ma_don_seq hoặc chép fixture lên hosted. Quyền code không cấp quyền hosted/provision.

### 8.1 Bảng đích

`public.dock_cards_simple`: PK(dock_id,card_id), dock_id=DOCK_01/card1,2; device_user_id UUID FK auth.users; present UNKNOWN/PRESENT/ABSENT, rf_online boolean nullable, alarm UNKNOWN/OFF/ON, servo_busy boolean, servo_calibrated boolean, last_seen_at timestamptz nullable, fault text nullable; current_bill_id UUID nullable FK bill; active_cap_command_id UUID nullable FK bảng lệnh; needs_check boolean defaultfalse; last_return_cap_id UUID nullable; **picked_up_cap_id UUID nullable**, chỉ được khácNULL khi khớp active_cap_command_id hiện tại. updated_at server. Khởi tạo UNKNOWN, không LOCKED/PREPARING/ACTIVE. Migration tiến `202611190002_dock_pickup.sql` thêm proof này sau001, không sửa/replay migration cũ hoặc biến mapping hiện có thành đã lấy.

`public.dock_commands_simple`: command_id UUID PK, command_order bigint GENERATED ALWAYS AS IDENTITY unique; dock/card FK bảng mới; op CAP/CALL/STOP; bill_id UUID nullable FK bill; created_by UUID FK auth.users; created_at/expires_at server, TTL10giây; status QUEUED/SENT/DONE/FAILED/UNKNOWN/EXPIRED; sent_at/finished_at nullable; reason bounded text nullable; request_payload canonical JSON≤2KiB và result_payload nullable≤2KiB. Không có session/epoch/allocation/return_event_id. CAP buộc bill khácNULL; CALL/STOP billNULL là thao tác thử/dừng riêng thẻ theo§3.

Index tối thiểu: queue(status,command_order), FK bill_id, unique current_bill_id khi khácNULL. Reserve/clear liên kết chỉ ở RPC; raw presence đơn lẻ không đủ, đối chiếu trả phải có proof CAP khớp theo§5.3. Không thêm index/policy vào bảng nghiệp vụ. Không cần bảng session/device config/epoch sequence mới hoặc log RF dài hạn.

### 8.2 RPC và quyền đọc

Tên/chữ ký cố định, không overload hoặc alias sang RPC cũ:

| RPC | Caller và hợp đồng |
|---|---|
| `rpc_dock_simple_submit(p_command_id uuid,p_card_id integer,p_op text,p_bill_id uuid default null)` | POS/admin; dedup ID+canonical payload trước state, cùng ID khác nội dung reject. CAP khóa bill→progress→card rồi reserve và tạo QUEUED nguyên tử theo§3/5. CALL có bill kiểm liên kết/bếp xong; CALL thử billNULL chỉ khi không gắn đơn. STOP theo ID không đòi bếp/sensor/RF online. STOP làm CALL cũ còn QUEUED của thẻ đó FAILED/SUPERSEDED; không giả kết quả của CALL đã SENT |
| `rpc_dock_simple_fetch()` | Device riêng; suy dock từ auth.uid. Expire QUEUED đã quá hạn, clear reservation CAP chỉ khi chắc chắn chưa SENT. SENT quá60giây chưa receipt được đánh UNKNOWN, giữ mapping/needs_check nếu là CAP; không tự gửi lại. Claim tối đa1 lệnh QUEUED theo STOP trước/order rồi đổi SENT trong cùng transaction, trả command_id/command_order dạng chuỗi/card_id/op/remaining_ms; không trả giá/món. **Không trả SENT để tự thực thi lại**. ESP tiếp tục polling khi có CAP chờ kết quả, có queue UART hữu hạn/slot STOP riêng |
| `rpc_dock_simple_report(p_status jsonb,p_results jsonb,p_returns jsonb)` | Device; status null hoặc cards đúng2 theo§8.3; kết quả≤4/returns≤2. Fresh status mang picked_up_cap_id chỉ lưu proof khi khớp CAP hiện tại đã SENT của đúng dock/card. Null/stale pickup không xóa proof đúng. Receipt idempotent, UNKNOWN CAP giữ needs_check riêng khe; DONE chỉ xong chu kỳ. Return khớp CAP clear mapping/proof, kể cả cloud bỏ lỡ report lấy. Bổ sung đối chiếu từ proof đã lưu trước report + report vật lý mới PRESENT/idle theo§5.3, không phụ thuộc bill, không dùng presence đơn lẻ. Trả ACK cho ESP RAM, không ACK cloud→STM |
| `rpc_dock_simple_confirm_card(p_card_id integer,p_expected_cap_id uuid default null)` | POS/admin, xác nhận ngoại lệ theo§5.4. Khóa/CAS đúng active CAP, PRESENT mới≤5giây, alarmOFF và servoIDLE; từ chối khi còn CAP SENT trong ngân sách30giây. Sau đối chiếu cho clear mapping/needs_check của CAP UNKNOWN, SENT đã quá30giây hoặc CAP DONE bị mất cạnh trả sau reset. Chỉ SENT chưa có receipt mới chuyển UNKNOWN; giữ receipt DONE/UNKNOWN hiện có. Không xóa bill/commands hoặc giả DONE |
| `rpc_dock_simple_reset_cards(p_expected_cap_1 uuid,p_expected_cap_2 uuid,p_command_id uuid)` | POS/admin; tạo hoặc đọc lại một lệnh HOME, `card_id=1`, `bill_id=NULL`. So khớp liên kết hai khe và kiểm tra điều kiện §5.4. Chỉ kết quả HOME DONE hợp lệ mới gỡ cả hai liên kết; lỗi/chưa rõ không xác nhận trả thẻ. |

RPC trả `{code,server_time,...}`; submit trả command record, fetch trả command hoặc null, report trả `results_ack`/`returns_ack`/`rejected_results`, confirm trả card. Dùng OK/EXISTING/EMPTY/REJECTED rõ nghĩa, lỗi SQLSTATE thông thường42501/22023/55000; không biến lỗi một command/schema thành khóa phiên toàn dock. Log RPC/HTTP code và mã lỗi đã lọc, không raw headers/token/body. Kết quả final không tự đổi từ UNKNOWN thành DONE do snapshot muộn; chỉ báo quan sát, không đẩy lại để xác minh.

Claim response HTTP mất có thể khiến command đã SENT nhưng chưa tới MCU: không claim/gửi lại; receipt UI hiển thị chưa rõ. Fetch kế tiếp dọn SENT quá60giây thành UNKNOWN như trên, hoặc người vận hành đối chiếu riêng CAP qua confirm_card; không cần giữ app/owner lease để hệ thống hoạt động. Cùng command_id submit lại không tạo tác dụng mới. ESP mới khởi động SELECT các SENT của own dock và report UNKNOWN trước fetch. Receipt/report timeout giữ dữ liệu RAM để gửi lại đúng ID; không giữ transaction SQL qua UART/mạng. Không hứa exactly-once/durable recovery qua reset.

### 8.3 Dạng status và report

`p_status=null` khi chưa STAT hoặc STAT cũ>3giây. Nếu fresh: `{cards:[{card_id:1,present:"PRESENT",rf_online:true,alarm:"OFF",servo_busy:false,servo_calibrated:false,fault:null,picked_up_cap_id:null},...card2...]}`. picked_up_cap_id là field bắt buộc UUID36/null: ESP lấy cap UUID khi taken bit=1, còn lại null. Không suy đã lấy từ ABSENT đơn thuần. p_results array `{command_id,status:"DONE|FAILED|UNKNOWN",reason}`; p_returns array `{card_id,returned_cap_id}`. Không đổi chữ ký RPC/thêm ACK hoặc gửi bill/món/giá xuống STM.

Server dùng thời điểm nhận để last_seen; chỉ fresh UART mới làm mới snapshot. CAP DONE giữ mapping: chưa picked_up_cap_id khớp thì Chờ lấy thẻ; khớp thì Đã lấy thẻ. Chờ lấy không fault và không bắt confirm sau30giây. CAP FAILED chỉ clear reservation khi chắc chắn chưa tác dụng; RESULT_TIMEOUT/MCU_RESET sau SENT vẫn UNKNOWN. Mọi clear/replace mapping phải clear picked_up_cap_id nguyên tử. Một thẻ ngoài nhưng hết rung vẫn giữ bill.

POST `/rest/v1/rpc/<tên RPC>` dùng JSON phẳng theo đúng tên tham số `p_*` trong chữ ký, không bọc p_request/v1/boot/session. `p_results`/`p_returns` luôn array (có thể rỗng). UUID JSON canonical36ký tự có gạch; chỉ chuyển thành UUID32 ở UART. `command_order` JSON luôn chuỗi decimal, UART order là cùng giá trị; không cast float. Server_time là ISO8601 UTC.

- Submit trả `command:{command_id,command_order,card_id,op,bill_id,status,reason}`; codeOK cho mới, EXISTING cho receipt cùng request.
- Fetch codeOK trả `command:{command_id,command_order,card_id,op,remaining_ms}`; codeEMPTY trả commandNULL. Remaining_ms0..10000 do server tính; ESP trừ thời gian HTTP và thời gian chờ cục bộ trước gửi/retry, không gia hạn. Chỉ claim khi queue RAM còn chỗ, không bỏ command nếu queue đầy.
- Report trả codeOK và ba array: `results_ack:[command_id,...]`, `returns_ack:[{card_id,returned_cap_id,code:"APPLIED" hoặc "STALE"},...]`, `rejected_results:[{command_id,reason},...]`. Receipt final trùng được ACK; receipt final khác bị rejected_results/FINAL_MISMATCH, không sửa lịch sử hoặc làm cả transaction physical status thất bại. ESP giải phóng receipt bị từ chối và báo lỗi cụ thể, không retry vô hạn/không tự tạo tác dụng mới. Identity/quyền sai vẫn reject trước cập nhật.
- Confirm trả codeOK/card row sau CAS; không có CAP hiện tại thì p_expected_cap_id phảiNULL. Không dùng nút này để vượt hiệu chuẩn/RF/cảm biến hoặc xác nhận servo đã đẩy.

HTTP một request in-flight/network worker, timeout5giây và backoff1/2/4/8/16/30giây khi lỗi mạng/429, tôn trọng Retry-After. TLS verify/NTP và refresh Auth dùng cơ chế hiện có; 401 chỉ refresh rồi thử lại một lần, không in secret. UART worker độc lập, heartbeat app/owner không tồn tại.

### 8.4 Auth/RLS và cutover dữ liệu

Chỉ SELECT cần thiết/EXECUTE RPC mới cho authenticated; không client direct write bảng. POS/admin dùng role hiện có, device không có app_roles và chỉ đọc/report own dock, không submit/confirm hay đọc/gọi nghiệp vụ. Kitchen/anon/account khác không được điều khiển dock. SECURITY DEFINER search_path rỗng, qualify schema, revoke PUBLIC/anon, kiểm quyền tại entry point. Giữ TLS verify và token RAM-only; không tái tạo lease/ownership/session dưới tên mới.

Giữ nguyên `dock_state`, `dock_commands`, epoch sequence và định nghĩa RPC cũ như **dữ liệu/hợp đồng lịch sử**, không migrate/replay lệnh cũ sang queue mới. Cutover dừng app/firmware dock cũ trước; review mọi CAP/lệnh cũ chưa rõ và đối soát thực tế, không âm thầm bỏ mapping. Migration mới tạo đúng hai bảng/RPC mới và thu hồi quyền EXECUTE authenticated trên chín RPC dock cũ để client cũ không tiếp tục điều khiển; không đụng bảy RPC nghiệp vụ/helpers/grants/publication cũ. Không drop lịch sử hoặc tạo shim. Tài khoản device sẵn có được provision riêng vào hai hàng mới sau khi duyệt UID/quyền, không hardcode account/secret trong migration.

Phải test upgrade local trên baseline **có dữ liệu và hai bảng dock cũ đã có rows/receipt**, so sánh đủ business rows/schema/RPC/grants/sequence/publication không đổi, dock legacy rows không đổi; kiểm grants mới/old dock RPC bị retire đúng phạm vi. Hosted apply/provision là quyền riêng sau review/read-only drift và kế hoạch backup miễn phí hoặc ngoại lệ mới do user chọn. Ngoại lệ bỏ backup của đợt dock cũ không tự cấp phép mọi migration tương lai. Không bắt mua Pro, không tự ghi có bản sao. Không test tiền/đơn giả trên hosted để chứng minh migration.

## 9. Java và khởi động/vận hành

Mở app không claim owner dock, không tạo phiên, không reset trạng thái thiết bị. Poll status khoảng1giây async/FX-safe; đọc command receipt theo ID, không phát lệnh từ snapshot/menu/Realtime/reconnect. Bỏ cả UI lẫn coordinator/API caller start/prepare/activate/owner heartbeat/invalidate/expected_cards và baseline reservation cũ. Giữ UUID/idempotency cho thao tác người dùng và message theo từng command/thẻ, không hiển thị generic LOCKED cho mọi lỗi.

Java ưu tiên luồng trên từng bill: thẻ dự kiến/đang gắn, Cấp thẻ 1/2, Gọi khách, Dừng thẻ và trạng thái chờ lấy/đã lấy/đã trả. Khi nút bị chặn phải có lý do cùng hướng xử lý ngay tại bill; preview chỉ đọc, không ghi/đổi lượt chọn. Hai ô thẻ đầu trang tóm tắt khả dụng; chi tiết presence/RF/alarm/servo/calibration/age/bill, Thử gọi/Dừng từng ID và đối chiếu ngoại lệ nằm trong Kỹ thuật dock thu gọn. Bấm Gọi1 khi chỉ có thẻ1 phải đi tới RF và trả kết quả độc lập. Cấp nghiệp vụ theo đơn/chọn vòng; nút đối chiếu ngoại lệ chỉ liên quan khe có CAP chưa rõ, không là bước bắt buộc thường ngày. Retry API giữ UUID/payload; chỉ sau xác nhận chưa có tác dụng/đối chiếu mới tạo CAP khác, không tự đổi sang thẻ2 vì timeout. Không hiện retry khi không còn lệnh cần thử lại.

ESP tự Wi-Fi/Auth/poll, UART tự STAT và STM tự RF STATUS khi cấp nguồn; không cần mở Java trước, không CONFIG từ cloud. Một network task và UART worker độc lập, buffer hữu hạn; không delay servo hoặc chặn UART bởi HTTPS. Giữ log USB an toàn; UI phân biệt network/UART/RF và lỗi của từng thẻ. USB dock không thuộc discovery loa/TFT; monitor mở có thể reset ESP, không dùng COM của loa/TFT để test dock.

## 10. Trình tự triển khai lại và nghiệm thu

1. Đọc15→06 phần điện→07 phần UART/RF; source mới đã có, không triển khai lại từ đầu hoặc khôi phục phiên/pairing cũ. Đối chiếu14 chỉ để biết lịch sử. LSP references khi khả dụng trước đổi API; lượt triển khai này không có language server cấu hình.
2. Viết migration/RPC simple và fixture local; chưa hosted. Implement schema/interface thống nhất trước caller. Không chạy fresh migration cũ.
3. Thay core STM8 RFv4 và test ID1/2, PD4,30s, duplicate CALL không kéo dài, STOP chặn CALL cũ, resetOFF. Build STVD/Cosmic hai image ID khác nhau, không tự nạp.
4. Thay STM32 state/protocol, giữ driver/chân/timebase; test riêng1card/2card, mấtcard2, CAP một servo, sensor no-card/khôngrời/trả saucycle, CRC/overflow/duplicate, busy/unknown/reset khôngđẩylại. Không hardcode calibration giả vào production.
5. Thay ESP/API/UART và Java coordinator/UI; bỏ code cũ, không fallbackRFv3/UARTv1/RPCcũ. Test queue claim/expiry/idempotency, HTTP lost response không replaySENT, report fresh/stale, STOP ưu tiên, CALL test không cần bill/pairing, không sửa/thực thi payment để vượt gate.
6. Build từng target, narrow tests/local integration và UI thật với fixture no COM/hosted; báo phần chưa kiểm chứng. Sau review và quyền riêng mới apply/provision/cutover/nạp. Chỉ sửa SQL tiến mới, không đổi migration đã apply.
7. Hardware: nguồn/chân/timing→chỉ một thẻ tự STATUS xanh→Java Thử gọi1/Dừng1/PD4/hardcap; thẻ2 vắng không ảnh hưởng. Sau đó thẻ2; hiệu chuẩnservo thật; thử CAP/return có đơn kiểm thử được phép riêng; cuối cùng loss/reset/duplicate. Không yêu cầu tiền thật hoặc coi ACK/build là motor/servo đã hoạt động.

Tiêu chí: cấp nguồn tự link; không có màn pairing/phiên; một thẻ thử độc lập; CALL/STOP đúngID; rung đúngnhịp/trần/nút; không đẩylặp hay free thẻ vì hết rung; lỗi riêngthẻ không khóa toàn dock; database nghiệp vụ và tiền giữ nguyên. Agent phải hỏi người dùng nếu cần đổi chức năng/chân/luồng tiền ngoài hợp đồng này, không tự thêm khóa/handshake quản trị mới.

## 11. Bàn giao baseline simple — proof trước cập nhật lấy thẻ tại §12

### 11.1 Phạm vi đã thay

- `TheRung_v3/`: RFv4 STATUS/CALL/STOP, fixed ID1/2; PD4 chỉ STOP/chặn CALL, không pairing. Giữ STVD/Cosmic, chân/timebase/WS2812 và mặc định `CARD_ID=2`.
- `DockRung_v3/DockRung_v3/`: ASCIIv2/CRC/UUID, RFv4, input debounce, servo một chu kỳ, CAP/return theo UUID; bỏ state machine phiên/epoch/allocation. Giữ điện/chân và giá trị hiệu chuẩn người dùng, không tự điền số đo.
- `ESP32_DockRung/`: cầu nối hai worker network/UART, flat typed RPC simple; startup SENT→UNKNOWN, không replay UART. Cấu hình Wi-Fi/API/Auth vẫn bằng header code local ignored; không đọc/sửa/in secret trong lượt triển khai.
- `MayPos/java-pos/`: model/transport/coordinator/API simple; panel Thử gọi/Dừng từng ID, Cấp/Gọi/Dừng theo đơn, xác nhận khe ngoại lệ CAS. Không còn Bắt đầu phiên/Đăng ký/Kích hoạt hai thẻ hoặc gửi lệnh từ poll/reconnect. Thanh toán/loa/TFT/discovery/Android không đổi hợp đồng.
- `MayPos/supabase/migrations/202611190001_dock_simple.sql`: hai bảng/bốn RPC mới và retire EXECUTE authenticated đúng chín RPC dock cũ; không sửa hai migration đã apply. `MayPos/supabase/provision_dock.sql` là script riêng có guard đối soát CAP legacy, không nằm trong migration và không tự chạy trên hosted. Hướng dẫn thực thi/biến psql tại `MayPos/supabase/README.md`.

### 11.2 Kiểm chứng đã thực hiện

| Lớp | Kết quả và giới hạn |
|---|---|
| SQL upgrade/security/concurrency | `node MayPos/supabase/tests/dock-smoke.mjs`: PASS159 assertions trên PostgreSQL cô lập có business + legacy rows/receipt; bảo toàn business/schema/RPC/grants/sequence/publication và legacy rows ngoài phạm vi retire đã chốt. Không hosted |
| Java coordinator/package | Maven JDK21 `-Dtest=DockCoordinatorTest package`: BUILD SUCCESS,22 tests PASS; toàn bộ9 test source compile, không phải chạy toàn suite |
| ESP32 target/native | PlatformIO `esp32doit-devkit-v1` SUCCESS; native wire/bridge/RPC/diagnostics-redaction PASS. RAM tĩnh107676/327680B, flash943253/1310720B; không upload hoặc HTTP hosted |
| STM8 RFv4 | Native ID1/2 PASS; Cosmic Release/Debug ID1/2 và default STVD image build thành công. Flash span mỗi ID Release4005B/Debug4197B, RAM tĩnh116B không gồm stack; không đo điện/timing/motor |
| STM32 target/native | Native regressions với actual STM8 ID1/2 cores PASS. Release/Debug và CubeIDE Debug launch consumer build thành công, warning-free; ELF không allocator/stdio/sbrk definitions. Release FLASH11012B/RAM10408B; Debug FLASH12428B/RAM10416B; CubeIDE Debug text17940B+data12B/bss10392B |
| Ghép actual firmware cores | Bridge ESP→byte ASCIIv2→parser/core STM32→RFv4 STM8 cores PASS: thẻ2 vắng, CALL/STOP1, mất ACK CAP rồi retry chỉ PUSH một lần, trả đúng CAP không UART cloud ACK, nút local và hard cap30s.121 trao đổi RF mô phỏng,1 PUSH; GPIO/servo/RF driver/time là fixture, không phần cứng |
| UI Java thật + HTTPS + SQL local | Mở `PosWindow`/login, Thử gọi1→Dừng1→Cấp theo đơn local→bếp xong local→Gọi/Dừng→trả thẻ:5 command DONE, thẻ2 ABSENT, không nút pairing/phiên. Dùng SupabaseClient thật qua adapter HTTPS loopback và RPC SQL thật; Auth/thiết bị/discovery là fixture không COM, không phải GoTrue/PostgREST hosted hoặc proof cơ khí. Đã quan sát ảnh UI |

Fixture/scripts/certificates tạm đã được dọn sau smoke; PostgreSQL/HTTPS local đã đóng sạch. Không mở COM, nạp/reset, hosted apply/provision hoặc giao dịch tiền thật trong lượt này. Binary ESP target chứa cấu hình local thật, không công khai/chia sẻ image đó như fixture.

### 11.3 Artifact và phần còn lại

- STM32: `DockRung_v3/DockRung_v3/build/{Release,Debug}/DockRung_v3.{elf,hex,bin}`; CubeIDE launch dùng `DockRung_v3/DockRung_v3/Debug/DockRung_v3.{elf,hex}`.
- Hai thẻ: `TheRung_v3/{Release,Debug}/therung_v3_card1.{elf,hex,s19,sm8}` và `therung_v3_card2.{elf,hex,s19,sm8}`. STVD default `therung_v3.{elf,s19,sm8}` hiện là CARD_ID2; không nạp cùng default image cho cả hai thẻ.
- Tiếp theo cần quyền riêng: read-only drift/review migration, backup miễn phí hoặc ngoại lệ mới, dừng client/firmware dock cũ và đối soát CAP → apply migration mới → provision đúng hai hàng mới bằng UID thiết bị được duyệt → nâng đồng bộ STM32/ESP32/STM8 RFv4 → thử riêng một thẻ. Không chạy lại baseline/legacy migrations.
- Nạp bản mới phải đồng bộ UARTv2/RFv4/simple API, không trộn với firmware/app cũ. Chỉ có thẻ1 vẫn thử Thử gọi1/Dừng1/PD4/hard cap được, không cần hoàn thiện thẻ2 hoặc hiệu chuẩn servo để gọi.
- Hiệu chuẩn servo production còn theo giá trị người dùng, không giả `calibrated=true`. CAP chỉ được thử sau đo cơ khí/nguồn thật và có quyền dùng đơn kiểm thử; phần cứng/UART điện/RF/WS2812B/nhịp tải/servo/nguồn/chịu lỗi thật chưa nghiệm thu. Không coi source/build/native/UI fixture là physical PASS.

## 12. Cập nhật PB10/PB11 — tách chu kỳ servo và người dùng lấy thẻ

### 12.1 Quyết định người dùng và cutover

- Người dùng xác nhận công tắc vẫn LOW sau servo đẩy khi thẻ còn trong khe, chỉ HIGH khi rút thật; chọn CAP DONE chỉ xong chu kỳ, Chờ lấy thẻ riêng không deadline. Chi tiết hiện hành đã cập nhật trực tiếp tại§5/6/8, thay điều kiện DONE phải ABSENT của baseline§11.
- Đặt thẻ vào khe luôn STOP đúng ID kể cả không CAP/bill/cloud và boot PRESENT. Đây là yêu cầu STOP, không được báo tải đã tắt khi RF chưa xác nhận. Giữ ý định nếu mất link; không spam buzzer/STOP mỗi poll hoặc chặn CALL có chủ ý khi đang giữ thẻ trong khe.
- STM32/ESP32 phải nâng đồng bộ vì STAT thêm taken_mask; Java phải đọc picked_up_cap_id. RFv4/firmware STM8 không đổi ở lượt này; giữ nguyên CARD_ID1 người dùng vừa sửa, không cần nạp lại thẻ chỉ vì thay đổi PB10/PB11.
- SQL mới `MayPos/supabase/migrations/202611190002_dock_pickup.sql` chỉ chạy tiến sau001, thêm proof nullable và thay body bốn RPC hiện có, giữ chữ ký/quyền/RLS/dữ liệu cũ. Không sửa các migration trước. Nếu hosted đã có001 thì chỉ review/apply002; nếu chưa có001 thì review001→002, mỗi file đúng một lần sau quyền riêng. Không tự provision lại/reset mapping.

### 12.2 Kiểm chứng lượt cập nhật

| Lớp | Kết quả thực và phạm vi |
|---|---|
| STM32 | Native regressions PASS cho ID1/2: CAP DONE khi còn PRESENT>30s/không đẩy lại, debounce/lấy/trả trong và sau chu kỳ, boot/insertion STOP không CAP, mất-link/phục hồi STOP, supersede/độc lập/dedup/reset/UART. Release/Debug/CubeIDE launch consumer build warning-free. Release FLASH11048B/RAM10400B; Debug FLASH12424B/RAM10408B; CubeIDE text17976B+data12B/bss10384B |
| ESP32 | Native wire/bridge/RPC và diagnostics PASS; strict14-field STAT/taken-mask/CAP UUID, picked_up_cap_id UUID/null/freshness. PlatformIO SUCCESS, RAM107676B/flash943361B; config_local.h unread/untouched, không upload |
| SQL | `node tests/dock-smoke.mjs` từ MayPos/supabase:194 assertions PASS cô lập, gồm upgrade có dữ liệu simple trước002, giữ business/legacy/mapping/receipt/grants, proof đúng CAP/SENT, stale/null không xóa proof, clear/replace nguyên tử. Không hosted |
| Java | `mvn -Dtest=DockCoordinatorTest package` JDK21:26 tests PASS, package thành công. Chờ lấy thẻ bình thường/Đã lấy thẻ theo proof, không tự ghi lệnh từ poll hoặc giả lấy từ DONE |
| Actual core integration | ESP bridge/wire/JSON report→STM32 parser/core→STM8 ID1/2 cores PASS: chờ PRESENT>30s, mất ACK chỉ1 PUSH, proof đúng UUID khi rút, đặt lại STOP, thẻ2 không CAP đặt vào vẫn STOP mà thẻ1 đang gọi không bị dừng.85 RF exchanges mô phỏng; GPIO/time/servo/RF driver là fixture, không phần cứng |
| Actual UI | PosWindow + SupabaseClient/HTTPS loopback fixture PASS: CAP DONE đã120giây/còn PRESENT hiển thị Chờ lấy thẻ; matching pickup UUID→Đã lấy thẻ; matching return→Chưa gắn thẻ. Card2 độc lập,0 write RPC từ polling; đã quan sát ảnh UI. Không GoTrue/PostgREST hosted/COM hoặc đơn thật; helper chụp ảnh ban đầu thiếu JavaFX Swing, đã sửa dùng pixel reader và smoke cuối PASS |

### 12.3 Bàn giao thử phần cứng

Artifact STM32 được build lại tại đường§11.3; ESP build mới chứa header local thật, không chia sẻ binary như fixture. Không thay giá trị hiệu chuẩn khác; bỏ exit_timeout_ms vì không còn giới hạn lấy thẻ. Header vẫn calibrated=false cho khe chưa đo, không tự điền số.

Test offline một thẻ sau người vận hành nạp STM32 mới: để thẻ ngoài khe→CALL1→đặt vào làm PB10 LOW30ms→tải thẻ1 dừng; thẻ2/PB11 tương tự, không yêu cầu CAP/Java/database. Test boot có thẻ và mất RF rồi phục hồi. Sau hiệu chuẩn/nguồn/cơ khí: CAP một chu kỳ xong còn LOW vẫn Chờ lấy thẻ>30s, rút thật mới Đã lấy thẻ, đặt lại STOP và trả đúng CAP. Phải đo/quan sát thực tế, không xem local proof như physical PASS.

Không hosted apply/provision, COM/nạp/reset/tiền thật trong lượt này. Harness/certificate/executable tạm đã được dọn; chỉ giữ ảnh proof ngoài repo. Phần còn lại là review/quyền hosted và kiểm chứng phần cứng, không triển khai lại hoặc khôi phục pairing/phiên cũ.

## 13. Sửa panic dock-network — 20/11/2026

**Repro người dùng, không chạy lại để xác nhận:** ESP32 Wi-Fi3→clock ready→auth ready rồi `Stack canary watchpoint triggered (dock-network)`, tự reboot sau khoảng10–15giây; backtrace corrupted, ELF log `cd1e7496d11f97e8`. Đây là lỗi task network, không phải bằng chứng lỗi RF hoặc migration.

Code cũ `Worker::authorized` có `char saved[8193]` trên stack để giữ RPC qua refresh401, nằm cùng đường gọi HTTP/TLS. Đã bỏ bản sao stack này: RPC ở requestBody_ sẵn có; Auth dùng responseBody_ làm scratch gửi trước khi stream response ghi đè chính buffer đó. Sau Auth, parse RPC từ const buffer vào JSON arena rồi mới serialize retry, tránh alias/ghi đè strings. Giữ cùng UUID/payload/receipt và loại status>3giây trước retry; không tăng stack16KiB, không thêm buffer/allocation, không bỏ TLS hoặc replay UART/SENT. config_local.h không đọc/sửa/in.

Kiểm chứng sau sửa:
- PlatformIO espressif32@6.9.0/Arduino2.0.17/esp32doit-devkit-v1 SUCCESS với `PLATFORMIO_BUILD_FLAGS='-std=gnu++17 -fstack-usage'`. RAM107676/327680B không tăng; flash943685/1310720B.
- `test/network_stack_test.py` kiểm báo cáo stack từ compiler Xtensa:18 frame application static, max1872B trong budget4096B/frame; authorized48B/auth64B/request928B. Check này bắt tái xuất hiện bản sao8KiB, không đo peak call chain/TLS stack hoặc runtime high-water.
- Throwaway native ArduinoJson/report buffer smoke PASS: Auth refresh không ghi đè UUID/result RPC, status cũ chuyển null, body GET/fetch `{}` giữ nguyên, token không lọt vào RPC. Đây là proof serialization, không HTTP/Auth hosted hoặc chạy task trên ESP thật.

Chỉ cần người vận hành upload lại **ESP32_DockRung** đã sửa, không STM32/STM8/Java/SQL cho riêng lỗi này. Đóng monitor trước upload, mở lại theo dõi qua clock/auth ready ít nhất1–2phút; chưa được ghi đã hết reboot tới khi user xác nhận. Sau đó kiểm snapshot và Thử gọi1/Dừng1; nếu HTTP/provision lỗi thì xem mã cụ thể, không chạy lại migration theo lỗi stack. Người dùng đã báo chạy migration trước lượt debug; trợ lý không apply/provision/COM/flash/reset/tiền thật trong lượt sửa này. Script/executable smoke tạm đã dọn.

## 14. TLS transport và watchdog IDLE0 — cần log board sau bản chẩn đoán

Người dùng báo firmware ELF `b5a09fbfbbac0310`: Wi-Fi3→clock ready nhưng không auth ready, `start_ssl_client:-1`/HTTP transport-1 lặp rồi task_wdt báo IDLE0, CPU0 dock-network và reboot/corrupted backtrace. Không ghi §13 đã hết mọi reset: lỗi tràn stack cụ thể đã sửa nhưng kết nối TLS/runtime chưa đạt. Chưa có snapshot phù hợp với việc chưa Auth thành công; không từ đó kết luận RF hay database hỏng.

**SDK được kiểm tra trực tiếp:** Arduino2.0.17 ssl_client.cpp có vTaskDelay(2) khi handshake WANT_READ/WANT_WRITE và khi SSL write chờ; không được nói mọi handshake là vòng busy không yield. Mã-1 có nhiều nhánh socket/timeout, chưa đủ phân biệt CA/TCP/handshake. Ba root mặc định parse và self-signature hợp lệ, không phải chứng minh live Supabase chain hoặc mạng trên board. Không đọc config_local.h hoặc probe hosted bằng account thật.

Đã điều chỉnh code:
- Worker network vẫn core0 nhưng priority=tskIDLE_PRIORITY(0), compile-time yêu cầu configUSE_TIME_SLICING=1; CPU-heavy library call có thể được chia lượt với IDLE0 thay vì ưu tiên cao hơn idle. UART core1/priority3 không đổi. Đây là thay đổi scheduling, không xác nhận nguyên nhân gốc TLS hoặc bảo đảm board hết reset.
- Giữ watchdog, TLS verify/CA/SNI, stack16KiB và timeout5giây từng giai đoạn. Không reset/feed/tắt watchdog để che lỗi, không tăng timeout hoặc bỏ xác minh CA.
- Startup log core/priority/stack_min. Trước Auth TLS log epoch/freeheap/largest8bitblock/stack_min; transport failure thêm op AUTH/READ/RPC, elapsed_ms, numeric tls.lastError và mô tả SDK cố định. Stack bytes theo ESP32 port. Không log URL/body/key/password/JWT; format vào buffer256B hữu hạn, không thêm malloc log.

Local verification: PlatformIO SUCCESS, compile-time scheduler invariant đạt; test/network_stack_test.py PASS18 static application frames/max1872B, request1296B. RAM107684/327680B, flash945221/1310720B. Đây không phải thử lỗi TLS/watchdog thật trên board và không được ghi đã Auth/nhận snapshot.

Người vận hành cần đóng monitor→upload lại riêng ESP32_DockRung→mở monitor, gửi toàn bộ log từ `[dock.network]` qua `[dock.tls]`/`[dock.http]` hoặc Auth ready, theo dõi ít nhất60giây. Bản mới phải in priority=0; epoch/heap/largest/stack_min/TLS code dùng khoanh vùng tiếp. Không cần STM32/STM8/Java/SQL cho riêng thay đổi này; chưa thử CALL liên tục hoặc chạy lại migration để xử lý lỗi TLS. Trợ lý chưa mở COM/nạp/hosted, chưa biết nguyên nhân cuối của TLS-1 trên mạng của người dùng.

## 15. HTTPS keep-alive và handshake riêng — sau thử Wi-Fi khác

Người dùng xác nhận đổi mạng vẫn AUTH TLS-1 sau khoảng11672ms; chưa auth ready. Log trước đó không còn reset trong đoạn quan sát, stack_min7804B/heap ổn định. Không kết luận CA/TCP/handshake cụ thể từ generic-1, không yêu cầu đổi mạng tiếp để né sửa firmware.

Phát hiện source: trước đây mỗi request dựng WiFiClientSecure/HTTPClient cục bộ và setReuse(false), ép TLS handshake lại cho từng poll; handshake chỉ5giây. Với network priority0 chia CPU với idle, ngân sách này có thể quá ngắn cho crypto/đường mạng — đây là giả thuyết có cơ sở, không phải phép đo TLS từng giai đoạn trên board.

Đã sửa `ESP32_DockRung/src/dock_network.cpp`:
- Worker giữ client TLS/HTTP cùng vòng đời, enable keep-alive cho cùng origin cấu hình; SDK begin/end giữ socket chỉ khi server cho phép và response đã đọc trọn. Response lỗi đọc/tràn/partial hoặc Wi-Fi mất thì đóng, không reuse phần còn sót.
- Handshake TLS15giây; TCP connect và HTTP I/O vẫn5giây, không hứa tổng request≤5giây. Giữ verify CA/hostname/SNI, watchdog, priority0/stack16KiB, redirect disabled. Không tự replay POST/SENT khi kết nối lỗi.
- Chuẩn bị connection qua HTTPClient::connect của SDK trước khi serialize body. `dock_rpc.h::encodeRequest` kiểm lại status age sau handshake: >3giây thì p_status=null, giữ nguyên receipt/return UUID. Tránh đánh snapshot cũ thành fresh vì handshake lâu. Auth scratch/401 retry vẫn không ghi đè RPC buffer.
- Log `handshake_s=15`, `connected elapsed_ms` khi mở TLS mới; lỗi có `phase=CONNECT` hoặc `phase=HTTP` để phân biệt trước/sau kết nối. Không log URL/token/password/body. config_local.h không đọc/sửa, giữ Wi-Fi người dùng vừa đổi.

Proof thực hiện: native bridge/wire/RPC consumer regressions PASS, thêm case delay12giây/3000–3001ms/wrap/UUID không mất/body không cắt. PlatformIO SUCCESS, target stack guard PASS20 static application frames/max1872B. RAM107972/327680B, flash945817/1310720B. SDK keep-alive/connect contract được đối chiếu source; không có proof HTTP/TLS live hoặc board đã nhận lệnh. Executable native tạm tự dọn sau test; không hosted/COM/nạp/tiền.

Bước người vận hành: upload riêng ESP32_DockRung, log mới phải có handshake_s=15. Chờ connected→auth ready; nếu vẫn lỗi gửi nguyên dòng phase/elapsed/tls/detail và stack/heap. Khi Auth/transport ổn định mới kiểm provisioning/snapshot/Thử gọi1. Không chạy lại SQL hoặc nạp STM32/STM8/Java cho riêng thay đổi này; không ghi đã giải quyết TLS tới khi có quan sát board.

## 16. TLS/Auth đã lên — provision hai hàng qua SQL Editor

### 16.1 Ground truth và quyền riêng

Người dùng gửi log sau§15: TLS connected10339ms→Auth ready→HTTP403/42501/DOCK_DEVICE_FORBIDDEN. Không chạy lại TLS để xác nhận hoặc coi còn lỗi Wi-Fi/firmware tại bước này. Guard SQL đòi device không app_roles và sở hữu đúng hai hàng trong dock_cards_simple.

Người dùng chạy query chỉ đọc: UID `06bdc5cd-5920-483e-a24d-cab2b662f5d8`/`dock@gmail.com`/roleNULL; xác nhận email/password code đúng. dock_cards_simple trả0 hàng; truy vấn UNION active_cap_id legacy và CAP_THE PENDING/CLAIMED/UNKNOWN cũng0 hàng. Đây là bằng chứng thiếu provisioning mới; không phải cần đổi Auth hoặc gán POS/admin cho thiết bị.

Qua form, người dùng cho phép chuẩn bị SQL Editor INSERT đúng DOCK_01/card1,2 cho UID trên, đồng ý bỏ backup **riêng bước provision này**, xác nhận đã dừng toàn bộ client dock cũ. Không tái sử dụng ngoại lệ này cho migration/deployment khác. Người dùng tự chạy; trợ lý chưa ghi hosted.

### 16.2 File và guard

`MayPos/supabase/provision_dock_sql_editor.sql` là bản SQL Editor độc lập, **không phải migration**. Dùng thay bản psql-only `provision_dock.sql`, không chạy cả hai. Một transaction/advisory lock cùng key dock, lock bảng legacy và simple; kiểm Auth UID/email, không app_roles, có cột pickup002, không CAP legacy active/unresolved, hai bảng simple rỗng rồi INSERT đúng hai hàng với defaults UNKNOWN/null. Không sửa schema/RPC/role/account/menu/bill/legacy hoặc reset hàng có sẵn; điều kiện thay đổi/rerun thì abort.

Local smoke dùng bốn migration thật trong PostgreSQL cô lập:17 assertions PASS. Kiểm thiếu/sai Auth, thiếu002, account có role, CAP pending/active đều rollback; thành công hai hàng đúng UID/UNKNOWN/bill-CAP-last_seen-proofNULL; dữ liệu business/legacy/Auth và ACL nguyên vẹn; rerun từ chối không đổi hàng. Harness/cluster/executable tạm đã dọn, không hosted/COM.

### 16.3 Bàn giao

Tạm đóng Java, mở file SQL Editor trên, copy toàn bộ vào Supabase SQL Editor→Run một lần. SELECT cuối phải trả hai hàng; UNKNOWN/last_seenNULL ban đầu đúng vì chưa có quan sát firmware. Sau đó restart ESP32 để thoát cờ authDenied do403, mở Java và đợi snapshot card1, Thử gọi1/Dừng1. Card2 vẫn có hàng metadata nhưng có thể ABSENT/RF DOWN/chưa hoàn thiện; không cần pairing hoặc bill thử. Nếu SQL guard lỗi hoặc vẫn403, gửi kết quả/log; không xóa hàng, chạy lại migration hoặc tự đổi UID/role để vượt guard. Chưa có kết quả chạy script hosted tại thời điểm bàn giao này.

## 17. UI cấp thẻ theo bill — source/local proof 25/11/2026

### Phạm vi và nguyên nhân từ ảnh vận hành

- Ảnh người dùng đã cho thấy hai hàng DOCK_01/card 1–2 đúng UUID thiết bị,
  receipt CALL/STOP DONE và RF thẻ 1 UP. Đây là bằng chứng người dùng cung cấp,
  không phải một lần provision/kiểm tra hosted mới của trợ lý.
- Ảnh bill có bếp nhận nhưng Cấp mờ đồng thời thẻ ABSENT, servo chưa hiệu chuẩn.
  Gate cũ có lý do hợp lệ, nhưng UI không giải thích tại bill và đặt quá nhiều
  thông tin kỹ thuật ở luồng thu ngân. Lần sửa này hoàn thiện Java UI/UX, không
  bỏ gate, không đổi SQL/UART/RF/firmware hoặc tự thực hiện thao tác hosted.

### Hợp đồng triển khai Java

- `DockCoordinator`: `allocationPreview(OrderDetail)` chỉ đọc và dùng cùng điều
  kiện chọn khe với Cấp thật; `cardAllocationIssues(int)` và
  `callBlockReason(OrderDetail)` cung cấp lý do cụ thể. Preview không đổi lượt
  chọn hoặc mở đường cấp khác với nghiệp vụ đã chốt.
- Độ mới của khe lấy từ view `dock_card_status`: Supabase tính tuổi theo giờ server,
  Java cộng thời gian đơn điệu từ lúc bắt đầu đọc. Chỉ tuổi từ 0 đến 5 giây mới
  hợp lệ, không phụ thuộc giờ Windows. Tuổi âm trên server phải chờ snapshot hợp lệ.
- `canRetryBill`, `canRetryCard`, `billActionMessage` chỉ rõ lệnh chưa rõ có thể
  thử lại và giữ phản hồi thành công/lỗi qua poll. Retry giữ nguyên UUID/card/
  op/bill; không hiện nút vô tác dụng khi chưa có lệnh hoặc lệnh đã kết thúc.
- `PosWindow` và `pos.css`: ô bill chứa thẻ dự kiến hoặc liên kết thật, tiến độ
  chờ lấy/đã lấy/đã trả, Cấp/Gọi/Dừng, lý do chặn và phản hồi. Chi tiết lệnh thu
  gọn riêng; chẩn đoán/test/xác nhận khe nằm trong Kỹ thuật dock. Giữ control
  theo bill ID và card ID qua poll/làm mới, không thay node làm mất focus.
- Hoàn tất giao món tách khỏi thao tác dock và giữ điều kiện cũ. Không tự
  CAP/CALL/STOP từ poll, bếp xong, refresh hoặc đóng ứng dụng. Thiếu thẻ 2 không
  cản thẻ 1; DONE của CAP vẫn chỉ xác nhận chu kỳ servo, không thay proof lấy thẻ.

### Bằng chứng và giới hạn

- `mvn -Dtest=DockCoordinatorTest package`: BUILD SUCCESS; 34 test, không lỗi.
- Đã chạy cửa sổ PosWindow thật với UART mô phỏng và HTTPS loopback: kiểm tra lý
  do vắng thẻ/chưa hiệu chuẩn/lệch giờ; card 1 sẵn sàng với card 2 vắng; giữ node
  và focus qua polling; đúng một CAP cho đúng bill/card; chờ lấy/đã lấy; bếp xong
  không tự CALL; bấm CALL/STOP; trả khớp CAP giải phóng liên kết để có thể cấp lại.
  Đã quan sát UI cửa sổ thường và 1000×850.
- Fixture không dùng tài khoản/COM/hosted thật, không thanh toán hoặc hoàn tất
  đơn thật. Không apply migration, provision, flash/reset thiết bị trong lần sửa
  này. Để thử bản Java mới chỉ cần khởi động lại app; không cần SQL/firmware mới
  do thay đổi UI này. PRESENT/hiệu chuẩn/freshness/RF/alarm trên phần cứng thật
  vẫn phải đạt trước Cấp; chưa có bằng chứng nghiệm thu cơ khí từ test local.


## 18. Hiệu chuẩn SG90 vị trí180° cho khe1

### 18.1 Quyết định và phạm vi

Người dùng xác nhận SG90 là servo vị trí180°, chọn bổ sung chế độ bảo trì STM32
bằng PA0/PA1. Không phải servo360°: TIM4 tick1µs, period20000µs/50Hz, CCR chọn vị
trí. `rest_us`/`push_us` là hai vị trí; hold/retract/settle chỉ là thời gian chờ
cơ cấu. Giữ chu kỳ vận hành đã chốt, không thay SQL/ESP32/Java/RF hoặc bỏ gate.

`Core/Inc/dock_servo_config.h` chỉ còn mode0 vận hành và mode1 hiệu chuẩn PWM.
Đợt hiệu chuẩn hiện tại giữ cờ1 người dùng đã chọn; xong đo, khôi phục0 và nạp lại.
Không có chuyển mode từ cloud hoặc bấm nút lúc boot. Không tự ghi Flash/NVS hay
đặt calibrated=true; thông số vận hành hai khe vẫn chưa hiệu chuẩn nếu chưa đo.

**Hiện hành 26/11/2026:** người dùng xác nhận đã xử lý phần cứng và servo đã chạy,
yêu cầu quay lại cali đơn giản, bước100µs. §18.7–18.9 giữ làm lịch sử chẩn đoán,
không còn là chức năng/lệnh build hiện hành; đã gỡ observer, dấu vết đo và mode2.
Thao tác hiện tại theo§18.3 và§18.10, không nạp image đo DC cũ.

Source: `dock_servo_cal.h/.c`; main rẽ nhánh compile-time. Bản bảo trì không gọi
parser UART/dock_tick/RF, không nhận CAP/CALL/STOP hay xuất snapshot cloud. Chỉ
PWM PB6/khe1; PB7/khe2 tắt. Bản vận hành giữ PA0/PA1 là CALL1/CALL2 như trước.

### 18.2 Chuẩn bị an toàn

1. Tạm đóng Java, không gửi lệnh mới; khi tắt nguồn, ngắt UART nối ESP32–STM32
   trong thời gian bảo trì. Không dùng bill/tiền thật để hiệu chuẩn.
2. Ngắt nguồn servo trước khi thay dây/tháo tay đòn. Tháo liên kết đẩy khỏi trục
   để lần phát xung đầu không va vào cơ cấu. Không vặn cưỡng bức trục/bánh răng.
3. SG90 nguồn5V ổn định đủ dòng tải, mass chung STM32; tín hiệu PB6, không lấy
   nguồn servo từ GPIO/rail3,3V MCU. Đối chiếu màu dây/nhãn thực tế, không chỉ dựa
   vào màu. Giữ ST-Link/SWD để nạp và đọc Live Expressions.
4. Cửa sổ1000–2000µs chỉ là giới hạn khởi đầu cho thử không tải, không phải cam
   kết đủ180° hay hai đầu cơ khí an toàn của mọi SG90/clone. Không tự mở rộng
   tới500/2500µs, không ép đầu hành trình. Nếu không đủ hành trình đẩy, kiểm tra
   vị trí tay đòn/tỉ số truyền trước.

### 18.3 Nạp và đọc xung trong STM32CubeIDE

1. Trong `Core/Inc/dock_servo_config.h`, sửa
   `#define DOCK_SERVO_CALIBRATION_MODE 1`. Chọn cấu hình Debug, refresh project
   nếu IDE chưa thấy hai file mới; Clean rồi Build.
2. Debug bằng ST-Link như project hiện tại, chọn ELF Debug vừa build, Resume.
   Dùng Live Expressions khi CPU đang chạy để đọc:
   - `dock_servo_cal_pulse_us`: xung mục tiêu đang chọn, ban đầu1500µs.
   - `dock_servo_cal_output_on`: PWM có đang bật không.
3. Boot/reset không phát PWM. Nhả cả hai nút ít nhất30ms trước thao tác:
   - PA0 nhấn/nối GND: giảm100µs mỗi lần; PA1: tăng100µs. Đây là xung, không phải100°.
   - Không tự lặp khi giữ nút. Nhả đủ30ms trước lần tiếp theo.
   - Lần đầu PA0 chọn1400µs hoặc PA1 chọn1600µs;1500 ban đầu chỉ là giá trị nhớ,
     không phải servo đã được đưa về giữa.
   - Hai nút cùng nhấn: ngắt PWM ngay khi vòng lặp đọc được, không tự về nghỉ.
     Phải nhả cả hai ổn định30ms để chỉnh tiếp.
   - Sau1000ms không có bước chỉnh hợp lệ: tự tắt PWM; mục tiêu vẫn giữ để đọc.
     Đụng giới hạn không gia hạn/bật lại PWM. Muốn phát lại một vị trí, đi một
     bước rồi quay lại, chỉ khi cả hai vị trí đều an toàn.
4. PB12 sáng khi PWM bật, tắt khi ngắt; PB13/còi tắt trong mode này. App không có
   snapshot mới là dự kiến, không sửa DB để giả trạng thái sẵn sàng.

Live Expressions chỉ để đọc. Không chỉnh biến để điều khiển; không đặt breakpoint/
Pause khi servo còn được cấp nguồn: ngắt bằng phần mềm chỉ chạy khi CPU chạy.
Nếu IDE treo/debug bị dừng hoặc cơ cấu kẹt/rè, cắt nguồn servo ngay. Tắt PWM không
đồng nghĩa cắt nguồn hay bảo đảm giữ vị trí; không coi đây là mạch emergency-stop.

### 18.4 Đo hai vị trí và thời gian

1. Thử không tải trước, tăng/giảm từng bước nhỏ để xác nhận chiều chuyển động;
   không quét hết1000–2000 chỉ vì firmware cho phép.
2. Chọn vùng giữa thuận tiện, cắt nguồn rồi lắp tay đòn sao cho cơ cấu ở gần vị
   trí nghỉ mà không chạm cứng. Gắn lại, tiếp tục chỉnh từng bước nhỏ trên cơ
   cấu thật, luôn sẵn sàng cắt nguồn. Ghi xung vị trí nghỉ vào `rest_us`.
3. Chỉnh dần theo chiều đẩy đến mức thẻ nhô đủ để lấy nhưng không ép/kẹt; ghi vào
   `push_us`. Xung đẩy có thể lớn hoặc nhỏ hơn xung nghỉ; không mặc định0°→180°.
   Quay lại vị trí nghỉ và kiểm tra hết cản trước khi thử lặp.
4. Quan sát từng chuyển động có tải: phải đến vị trí và ổn định trước lúc PWM tự
   tắt. Nếu đạt và hết rung rõ ràng trong cửa sổ1giây ở cả hai chiều, có thể dùng
   mốc chờ thử `hold_ms=1000`, `retract_ms=1000`, `settle_ms=100`, rồi kiểm tra
   chu kỳ thực; đây không phải số đã được trợ lý đo. Nếu chưa đạt, không đặt cờ
   hiệu chuẩn; kiểm tra nguồn/cơ cấu thay vì tăng lực/ép đầu hành trình.
5. `hold_ms` bao gồm thời gian đi đến vị trí đẩy và giữ; `retract_ms` chờ thu về;
   `settle_ms` chờ ổn định thêm ở vị trí nghỉ. Các số này không quyết định góc.
   Tổng phải dưới29000ms và chừa ngân sách UART/RF trong timeout30giây.
6. Sau khi đo/kiểm tra trên cơ cấu thật, điền dòng đầu `dock_servo_config[0]`:
   hai xung đo được và các thời gian đã kiểm chứng, mới đặt `calibrated=true`.
   Dòng thứ hai là khe2, giữ false/0 nếu chưa đo. Chưa có số đo thực của người
   dùng thì source phải tiếp tục false/0, không seed giá trị mẫu thành calibration.

### 18.5 Trả về vận hành và thử cấp

Khôi phục `DOCK_SERVO_CALIBRATION_MODE=0`, Clean/Build/nạp lại STM32. Tắt nguồn
rồi nối lại UART/ESP32, bật lại và mở Java. Không cần migration hoặc nạp ESP32/
STM8 do chế độ hiệu chuẩn này. Kiểm tra PB10: có thẻ LOW/PRESENT và LED PB12 sáng,
không tự nhận từ sóng RF. Thẻ1 cần RF UP/alarm OFF/servo IDLE/snapshot mới; không
đòi thẻ2 sẵn sàng. Dùng bill đã thanh toán/bếp nhận khi được phép thử nghiệp vụ,
bấm Cấp thẻ1 một lần: kiểm tra đẩy/thu, PWM tắt, DONE chỉ là xong chu kỳ. Chưa rút
vẫn Chờ lấy; rút thật PB10 HIGH mới Đã lấy; đặt lại tự STOP. Khi có kẹt hoặc kết
quả chưa rõ không bấm Cấp mới liên tục.

Build bằng PowerShell (chỉ build, không nạp, không sửa cờ header):
`./build.ps1 -Configuration Debug -ServoCalibration`.
Image riêng tại `build/ServoCalibration/Debug/DockRung_v3_servo_cal_1.elf`
(kèm HEX/BIN). Bản thường: `./build.ps1 -Configuration Release`, tại
`build/Release/DockRung_v3.elf`, với cờ header phải bằng0. Không dùng image bảo trì
làm bản giao PCB; nếu dùng CubeIDE nạp ELF Debug thì phải build lại mode0 sau đo.

### 18.6 Kiểm chứng local

- `./build.ps1 -NativeTest -Configuration Debug`: core UART ASCII2/RF4 hai ID
  PASS, gồm CAP/DONE/lấy/trả/STOP/gate/timeout cũ. Harness bảo trì mới PASS:
  boot giữ nút không chạy; debounce30ms; giữ không lặp/gia hạn; tắt đúng1000ms;
  cả hai nút ngắt ngay và nhả một nút không chạy; nhả ổn định mới cho chỉnh;
  giới hạn1000–2000µs không tràn/bật lại tại biên; khe2 không phát PWM;
  timeout đúng khi HAL tick uint32 wrap.
- Build ARM bản vận hành Release và bảo trì Debug đều thành công, không warning
  trong output build. Dùng linker FLASH64KiB/RAM20KiB gốc:

| Image local | FLASH linker (byte) | RAM linker (byte) |
|---|---:|---:|
| Vận hành Release | 11048 | 10400 |
| Bảo trì khe1 Debug | 5596 | 8824 |

- Chưa mở COM/ST-Link, chưa nạp/reset hay điều khiển servo thật; không ghi
  Supabase/đơn/tiền. Chưa có số đo nghỉ/đẩy của SG90 người dùng: mặc định mode0,
  hai khe vẫn calibrated=false với số0. Native/build không chứng minh góc, nguồn,
  dòng kẹt, độ rộng xung vật lý hay cơ khí; người vận hành thực hiện§18.2–18.5.

### 18.7 Không có oscilloscope: đọc lại mức logic PB6 trong mode bảo trì

Người dùng báo đã thay đổi mục tiêu1000–2000µs, LED sáng nhưng SG90 không chuyển
động, không có oscilloscope. Đủ loại trừ giải thích bước10µs quá nhỏ; chưa đủ
kết luận servo hỏng hoặc PWM vật lý đúng. Không yêu cầu quét lại toàn dải.

Đã bổ sung quan sát chỉ trong nhánh bảo trì: đọc `GPIOB->IDR` bit6 trong mỗi vòng
lặp, đo cạnh bằng DWT CYCCNT tại HSI8MHz hiện hành. Không lấy kết quả từ CCR hay
mục tiêu đặt; chỉ công bố sau một chu kỳ lên→xuống→lên đầy đủ. Bỏ xung đang dở
khi bắt đầu, reset kết quả mỗi bước chỉnh hợp lệ, giữ số đo cuối sau tự tắt PWM.
Không thêm dây loopback, không đổi mode GPIO/chân, không tự chuyển động hoặc
thay gate vận hành. Giữ nguyên cờ mode1 hiện do người dùng chọn trong header.

Sau khi người dùng build/nạp lại image bảo trì mới, Resume CPU, thêm Live
Expressions:

- `dock_servo_cal_pulse_us`: mục tiêu, không phải số đo.
- `dock_servo_cal_measured_high_us`: độ rộng HIGH đã quan sát.
- `dock_servo_cal_measured_period_us`: chu kỳ đã quan sát.
- `dock_servo_cal_measured_cycles`: số chu kỳ đầy đủ từ bước chỉnh vừa rồi.

Nhả nút, nhấn–nhả một nút theo chiều còn trong giới hạn; tại2000 dùng PA0, tại
1000 dùng PA1, vì nhấn vượt biên cố ý không bật PWM. Từ boot1500, một PA1 hợp lệ
chọn1510. Đợi tự tắt sau1giây rồi đọc số vẫn còn lưu; không cần Pause CPU.
Mong đợi khi có PWM: cycles>0, period gần20000µs, HIGH gần mục tiêu. Polling/IRQ
có sai số lấy mẫu, không dùng để chứng nhận độ chính xác hay hiệu chuẩn đồng hồ.

- Mục tiêu đổi/LED sáng nhưng cycles=0 sau cả burst: chưa quan sát đủ cạnh PB6;
  không được báo PWM đã đúng. Gửi cả ba số đo để khoanh timer/GPIO/đọc mức.
- Period/HIGH sai nhiều: kiểm tra clock/timer/tín hiệu, không tăng góc ép servo.
- Period/HIGH gần đúng: chỉ xác nhận mức logic tại buffer input của PB6, không
  đo biên độ/độ sạch tín hiệu hay chứng minh xung tới đầu nối servo. Tiếp theo
  đo nguồn ngay servo trong lúc kích nếu có đồng hồ, hoặc thử servo bằng bộ
  test/servo khác đã biết tốt. Chưa tự đổi mức logic3,3V→5V hoặc kết luận hỏng.

Phép đo không thay oscilloscope, không phát hiện mọi nhiễu/mất xung giữa các lần
lấy mẫu, và cần CPU chạy liên tục. Không Pause/breakpoint khi servo còn cấp nguồn.
Vẫn tháo liên kết đẩy khi thử, cắt nguồn ngay nếu kẹt/rè. Source không tự ghi DB,
Flash calibration hay đặt calibrated=true.

Kiểm chứng bổ sung local: native core/bảo trì đều PASS; test đo tín hiệu phân
biệt mục tiêu1510µs với tín hiệu mẫu1600µs/20000µs, bỏ HIGH dở/không giả số đo
cho mức hằng, reset mỗi bước/giữ sau OFF, đúng qua DWT wrap. Build ARM bảo trì
Debug mới thành công: FLASH5776byte, RAM8840byte theo linker gốc64KiB/20KiB.
Image vẫn tại `build/ServoCalibration/Debug/DockRung_v3_servo_cal_1.elf` kèm
HEX/BIN. Đây là kiểm chứng thuật toán bằng mẫu và build, chưa đọc PB6 trên board
người dùng, chưa nạp/reset/đo nguồn hoặc xác nhận nguyên nhân servo đứng.

### 18.8 Timer đúng cấu hình nhưng chưa thấy chu kỳ PB6

Ảnh người dùng tiếp theo: PSC7, ARR19999, CNT thay đổi; cấu hình PB6=11,
TIM4 remap=0, CCMR1=26728/0x6868, CCR1=1510 khớp mục tiêu. Số đo vẫn0.
Đây là bằng chứng thanh ghi/bộ đếm, chưa chứng minh đầu ra bật hoặc servo hỏng.
Không tự suy từ ảnh rằng đã tháo tín hiệu servo hoặc đã đo nguồn có tải.

Bổ sung ba dấu vết chỉ ở image bảo trì, giữ sau tự tắt để không cần chụp trong
cửa sổ1giây:

- `dock_servo_cal_probe_calls`: tăng mỗi lần gọi observer, kể cả PWM đang tắt.
  Khi CPU đang chạy phải thay đổi. Nếu vẫn0/đứng, kiểm tra image/symbol/debug Run
  và đường gọi hàm trước, không quy kết timer/servo dựa vào các số đo0.
- `dock_servo_cal_ccer_on`: main đọc TIM4->CCER ngay sau khi có bước chỉnh mới
  bật PWM, giữ nguyên sau OFF. Bit0 phải1; trong image chỉ khe1 này mong đợi
  giá trị1. Nếu bit0=0 sau bước chỉnh có LED sáng, chưa xác nhận kênh thực bật.
- `dock_servo_cal_pb6_levels`: bit0 đã thấy LOW, bit1 đã thấy HIGH khi PWM bật.
  Reset mỗi bước, giữ sau OFF:0 chưa lấy mẫu hoạt động;1 chỉ LOW;2 chỉ HIGH;
  3 thấy cả hai, nhưng vẫn cần measured_cycles>0 để chứng minh chu kỳ đầy đủ.

Chọn đúng ELF đã build `build/ServoCalibration/Debug/DockRung_v3_servo_cal_1.elf`
ở mục C/C++ Application của Debug Configuration và dùng chính ELF đó cho cả nạp/
symbols. Không chỉ đổi symbol file rồi tiếp tục chạy image cũ. Resume, nhả hai
nút rồi nhấn–nhả một nút trong giới hạn. Đọc/gửi ba dấu vết cùng measured_cycles.
Không yêu cầu quét lại1000–2000µs, không giữ PWM vô hạn hoặc tự chạy servo.
Không thêm tham số vận hành hay thay chân/SQL/ESP/RF. Các dấu vết chỉ là phần mềm/
đọc thanh ghi và mức logic, không đo biên độ, dòng tải hoặc đường dây bên ngoài.

Kiểm chứng bổ sung§18.8: native core/bảo trì PASS, gồm mask2 cho HIGH hằng,
mask3 khi thấy cả hai mức nhưng chưa đủ chu kỳ, mask1 cho LOW hằng và không đổi
mask bởi tín hiệu sau khi đã OFF. Build ARM bảo trì Debug thành công:
FLASH5884byte/RAM8848byte, linker gốc64KiB/20KiB. Chưa xác minh latch CCER hay
mức PB6 trên board thật; không tự nạp/reset, không xác nhận servo đã chạy.

Ảnh người dùng sau khi bổ sung§18.8: `probe_calls=857577`, `ccer_on=1`,
`pb6_levels=2`, mục tiêu/CCR1=1510, measured_cycles/HIGH/period vẫn0.
Observer đã được gọi và đọc thấy bit bật kênh; trong cửa sổ lấy mẫu PB6 chỉ
ghi HIGH, chưa ghi LOW/chu kỳ đầy đủ. Không còn chỉ dựa vào cờ output_on hay
giả định observer chưa chạy. Chưa có xác nhận bằng lời rằng ảnh này được chụp
khi dây SIG servo đã tháo khỏi PB6; không yêu cầu lặp lại phép thử nếu đã tháo.
Trước khi thêm phép thử GPIO LOW/HIGH thay alternate-function, cần xác nhận
tách tải và được người dùng cho phép: đó là chế độ chẩn đoán khác, không tự
đổi chân/định tuyến, không sửa góc hoặc quy kết servo/MCU hỏng từ ảnh hiện có.

### 18.9 Đo DC PB6 bằng đồng hồ — mode2 được người dùng đồng ý

Người dùng xác nhận ảnh§18.8 chụp khi đã tháo SIG servo, đồng ý kiểm tra GPIO
LOW/HIGH bằng đồng hồ. Bổ sung mode2 riêng, không coi là sửa xong PWM/servo.
Giữ nguyên giá trị mode1 người dùng đang chọn trong header; build script
`-ServoPinTest` override2 và xuất image riêng, không tự sửa/nạp/reset thiết bị.

Mode2 tắt cả kênh TIM4 và dừng bộ đếm, đặt trước latch PB6 LOW rồi chuyển PB6
từ alternate-function sang GPIO output push-pull tốc độ thấp. Không phục vụ
UART/cloud/RF, không ghi calibration/DB; PB7 không bật PWM. Nhấn giữ PA1 và không
nhấn PA0: PB6 HIGH, LED PB12 sáng; nhả PA1 hoặc nhấn PA0/cả hai: PB6 LOW, LED
PB12 tắt. Mức DC giữ theo trạng thái nút, không quét/xung/timeout1giây. Không
được nối servo SIG vào khi mode2 còn đang chạy. Reset mode2 mặc định LOW nếu
không giữ PA1; không dùng image này làm bản vận hành.

#### Chuẩn bị đồng hồ và kiểm tra chập

1. Tắt nguồn STM32/servo/ESP32 và ngắt ST-Link nếu ST-Link đang cấp nguồn. Giữ
   dây SIG servo tháo khỏi PB6. Kiểm tra board không còn điện trước thangΩ.
2. Đồng hồ: que đen COM, que đỏ V/Ω, không cắm cổng A/mA. Khi board đã mất điện,
   có thể kiểm tra PB6 với GND và với3,3V: nếu điện trở gần0Ω/tiếng thông mạch
   liên tục, dừng kiểm tra drive và xử lý chập trước. Tiếng ngắn do tụ/linh kiện
   không tự chứng minh chập; không đoΩ/thông mạch trên board đang cấp nguồn.
3. Chuyển sang V⎓/DCV, thang20V nếu không tự chọn. Không dùng thang dòng điện
   hoặc để que đỏ ở cổng A/mA khi đo giữa PB6–GND.

#### Nạp image và đo

Build local: `./build.ps1 -Configuration Debug -ServoPinTest`.
Chọn ELF `build/ServoPinTest/Debug/DockRung_v3_servo_pin_test_1.elf` cho cả nạp
và symbols trong CubeIDE Debug Configuration→Main→C/C++ Application, Resume.
Nếu tự build bằng CubeIDE thay vì image riêng, đổi tạm cờ header thành2,
Clean/Build/nạp đúng ELF mới; xong phép đo phải khôi phục1 hoặc0 tương ứng.

Cấp nguồn STM32 như bình thường, giữ servo SIG rời. Que đen vào GND STM32,
que đỏ chạm PB6/đầu SIG dock, tránh chạm lan chân lân cận. Đo lần lượt:

| Thao tác trong mode2 | LED PB12 | Điện áp PB6–GND mong đợi |
|---|---|---|
| Không nhấn nút | Tắt | Gần0V |
| Giữ riêng PA1 khoảng2–3giây | Sáng | Gần3,3V |
| Nhả PA1 | Tắt | Gần0V |
| Giữ PA1 rồi nhấn thêm PA0 | Tắt | Gần0V |

Không mong đợi5V trên PB6. Nếu đo gần5V hoặc có nóng/bất thường, tắt nguồn và
dừng, kiểm tra nguồn/đường nối ngoài trước. Các biến cal/measured của mode1 có
thể không còn symbol trong ELF mode2; không dùng chúng để kết luận DC test lỗi.

#### Đọc kết quả và rời mode2

- Cả LOW≈0V và HIGH≈3,3V: đường GPIO tại điểm đo thay đổi được; chưa chứng minh
  chế độ alternate-function/TIM4 phát PWM đúng hoặc xung tới servo đúng tải.
- Không đổi dù LED đổi: gửi hai điện áp cụ thể và ảnh mã chip/vị trí đo. Chưa
  tự quy kết hỏng MCU, đổi chân hoặc nâng tín hiệu lên5V.
- Chưa đo thực thì không suy kết quả từ LED/harness. Trợ lý không tự điều khiển
  chân trên board thật; người dùng thực hiện phép đo được cho phép.

Tắt nguồn trước khi nối lại dây. Không nối lại servo cho tới khi đã nạp mode1
(hiệu chuẩn PWM) hoặc mode0 (vận hành); cả hai dùng lại cấu hình PB6 PWM khi
khởi động. Phép đo DC không thay hai xung/timing đã đo hoặc đặt calibrated=true.
Không cần migration/nạp lại ESP32/STM8/app Java cho phép kiểm tra này.

Kiểm chứng local mode2: đã chạy chính nhánh main.c với IO host mô phỏng, assert
bật: tắt PWM trước khi chuyển GPIO, boot LOW, PA1 giữ HIGH, nhả/PA0/cả hai LOW;
không gọi dịch vụ cloud/RF. Build ARM image DC Debug thành công, FLASH4048byte/
RAM2616byte theo linker64KiB/20KiB gốc. main.c mode0 và mode1 compile ARM với
`-Wall -Wextra -Werror` thành công; không chạy lại full build hai mode này.
Chưa nạp/reset/đo điện áp trên board người dùng. Harness tạm được xóa sau proof,
không thêm test wiring vào suite, không lấy mức logic mô phỏng làm số đo điện áp.

### 18.10 Khôi phục cali đơn giản, bước100µs — 26/11/2026

- USER-CONFIRMED: servo đã chạy sau người dùng khắc phục phần cứng. Không chạy
  lại phép thử để xác nhận báo cáo này, không gán việc sửa phần cứng cho patch.
- Giữ mode1 hiệu chuẩn khe1, PB6 PWM50Hz, cửa sổ1000–2000µs. Bước từ10 lên100µs:
  PA0 giảm, PA1 tăng, nhấn–nhả từng lần; giữ không lặp, hai nút ngắt, nhả ổn định
  30ms mới chỉnh tiếp; tự tắt PWM sau1giây không có bước hợp lệ. Boot PWM OFF.
- Gỡ toàn bộ mode2/`-ServoPinTest`, đọc lại PB6 bằng DWT, `measured_*`,
  `probe_calls`, `pb6_levels`, `ccer_on` và test chỉ dành cho chẩn đoán đã gỡ.
  Không giữ shim/alias; các phần§18.7–18.9 chỉ là nhật ký cũ.
- Chỉ cần đọc `dock_servo_cal_pulse_us` và `dock_servo_cal_output_on` trong Live
  Expressions. Xóa các expression cũ đã không còn symbol. Cờ hiệu chuẩn thực
  và các thông số vị trí hai khe không tự đổi; vẫn false/0 nếu chưa đo.
- Build: `./build.ps1 -Configuration Debug -ServoCalibration`; chọn đúng
  `build/ServoCalibration/Debug/DockRung_v3_servo_cal_1.elf` cho nạp/debug.
  Hoặc giữ cờ1 trong header, Clean/Build/nạp bằng CubeIDE. Tắt nguồn trước khi
  nối SIG servo về PB6 sau phép đo DC; chỉ nối lại khi đã nạp đúng image PWM.
- Thử không tải trước vì bước100µs lớn hơn trước; khi gắn cơ cấu, dừng trước
  vị trí cấn/kẹt. Ghi rest_us/push_us thực, kiểm chứng thời gian, chỉ sau đó mới
  đặt calibrated=true và chuyển mode0 để vận hành. Không sửa SQL/ESP/STM8/Java.

Kiểm chứng§18.10: native core/RF4/UART2 và bộ cali đơn giản đều PASS; kiểm tra
bước100µs với PA0 từ1500→1400→1300, PA1 từ1500→1600, biên1000/2000 không bật lại,
giữ không lặp/gia hạn, hai nút dừng và timeout qua tick wrap. Build ARM hiệu chuẩn
Debug thành công: FLASH5596byte/RAM8824byte, linker gốc64KiB/20KiB. Không tự
nạp/reset hoặc chạy lại phần cứng đã được người dùng xác nhận; image DC tạm
được dọn để tránh nạp nhầm. Không thay SQL/ESP32/STM8/Java.


## 19. Trả thẻ giải phóng liên kết, không chờ bill — 26/11/2026

### 19.1 Triệu chứng và phạm vi sửa

USER-REPORTED: đã đặt thẻ1 vào khe nhưng Java vẫn Đã lấy thẻ, đang giữ liên kết
bill cũ ngoài danh sách phục vụ, chặn Cấp cho bill mới. Không coi ảnh là bằng
chứng riêng về giá trị PB10; dữ liệu vật lý phải thực sự báo PRESENT.

Luồng STM đã có lấy→đặt lại, STOP và returned CAP; ESP gửi picked_up_cap_id và
p_returns. RPC002 xử lý return khớp UUID không có gate bill, nhưng không tự khép
chu kỳ từ proof lấy đã lưu và quan sát PRESENT mới khi mất dấu return/CAP RAM.
Java trước đây ưu tiên proof lấy nên vẫn ghi Đã lấy dù physical PRESENT.

Sửa tối thiểu ở Java và migration tiến mới:
`MayPos/supabase/migrations/202611260001_dock_return_reconciliation.sql`.
Không sửa/replay001/002, không tạo session/bảng mới, không đổi firmware hay
cấu hình servo đã hoạt động; không tự apply/provision/flash hoặc ghi đơn thật.

### 19.2 Luồng hiện hành

- Gắn bill chỉ trong lượt dùng thẻ. Trả xác nhận xong sẽ clear current_bill_id,
  active_cap_command_id, picked_up_cap_id, needs_check và lưu last_return_cap_id
  cho đúng CAP. Không sửa bill/progress/chi tiết, trạng thái hay lịch sử receipt.
- Explicit return khớp CAP tiếp tục hoạt động và được ưu tiên. Fallback chỉ từ
  trạng thái vật lý trong report mới, PRESENT/servo không bận/picked_up_cap_id null, với proof lấy
  cùng card/CAP đã SENT được cloud lưu từ trước; không lấy và trả bằng một mẫu
  mới chưa có bằng chứng, không dùng stored presence cũ trong report chỉ receipt.
- Bill cũ còn paid/bếp nhận, đã hoàn tất hoặc không được render đều không chặn
  kết thúc lượt thẻ. Thẻ trả xong được cấp cho bill đủ điều kiện khác. Không tự
  đánh dấu bill đã giao món hoặc phát CAP/CALL/STOP khi poll.
- Nếu PRESENT và proof đã lấy còn gắn CAP, Java hiển thị Đã đặt vào khe · chờ
  xác nhận trả (hoặc chờ chu kỳ servo), không Đã lấy thẻ. Vẫn chặn Cấp trong lúc
  backend chưa xác nhận clear, không fake mapping trống để né lỗi.
- Khi last_return_cap_id đã xác nhận, local command cũ được đối chiếu, không
  giữ unresolved/chặn CAP vì receipt muộn. Receipt lịch sử vẫn xem được; không
  để receipt cũ phá liên kết mới.
- Nếu thiết bị vẫn báo ABSENT khi thẻ đang nằm trong khe, cần sửa cảm biến/cơ
  cấu PB10/PB11; không giả PRESENT hoặc xóa mapping trực tiếp trong SQL để che lỗi.

### 19.3 Bằng chứng Java/UI và giới hạn triển khai

- Maven `-Dtest=DockCoordinatorTest package`: BUILD SUCCESS, 36 test không lỗi.
- PosWindow thật dùng HTTPS loopback và UART mô phỏng đã qua Cấp bill cũ → lấy →
  đặt lại (hiển thị chờ xác nhận, không tự Cấp) → server clear → Cấp bill mới bằng
  UUID khác. Bill cũ vẫn paid/bếp nhận, bị loại khỏi danh sách trả về cho màn hình,
  không có thao tác hoàn tất bill. Thẻ2 vắng không chặn; focus/nút giữ qua poll.
  Đã quan sát ảnh UI chờ trả và sẵn sàng cấp bill mới.
- Đây không phải thao tác hosted/COM/servo thật. Không thay firmware; không yêu
  cầu nạp lại STM32/ESP32 cho lần sửa này. SQL bổ sung chỉ có hiệu lực hosted
  sau khi được phép apply; cập nhật Java đơn lẻ chỉ sửa hiển thị/đối chiếu local.

### 19.4 SQL local và triển khai cần quyền riêng

`node tests/dock-smoke.mjs` trên PostgreSQL/Auth fixture cô lập: **PASS227
upgrade/security/concurrency assertions**. Kiểm nâng cấp có dữ liệu trước đó,
giữ rows business/legacy/simple, command history/Auth/schema/RLS/grants/
publication/sequence và OID/signature/security RPC; chỉ report đổi body.
Kiểm trả khi bill còn paid/bếp nhận và đã hoàn tất; reset/null proof; không free
từ PRESENT chưa lấy hoặc proof đầu tiên cùng report; busy chờ idle; proof sai/
nonnull không gỡ replacement; explicit return vẫn xử lý khi cloud bỏ lỡ lấy.

Migration mới **chưa apply hosted**. Sau read-only drift/review và quyền apply
riêng, nếu001/002 đã có thì chỉ chạy nguyên file
`202611260001_dock_return_reconciliation.sql` trong SQL Editor; không replay
001/002, provision hoặc xóa mapping/bill. Apply chỉ thay function, không tự sửa
rows tại thời điểm chạy: ESP32 đang hoạt động phải gửi report vật lý mới để
đối chiếu. Sau đó restart Java bản mới; không cần nạp firmware cho lần sửa này.
Nếu gặp lỗi SQL/điều kiện không đúng, dừng và gửi lỗi, không tự reset database.

Kiểm tra chỉ đọc khi người vận hành được phép:

```sql
select card_id, present, servo_busy, current_bill_id, active_cap_command_id,
       picked_up_cap_id, last_return_cap_id, last_seen_at
from public.dock_cards_simple
where dock_id = 'DOCK_01'
order by card_id;
```

Sau trả hợp lệ, mapping/proof null, last_return_cap_id giữ CAP cũ; bill không
thay trạng thái. Chưa có proof trên cloud thì không giả trả từ PRESENT đơn lẻ;
đối chiếu ngoại lệ từng khe như§5.4 vẫn còn cho tình huống đó.


## 20. Độ bền RF dock và tự phục hồi radio — 26/11/2026

- USER-REPORTED: mất tín hiệu RF rồi tìm lại liên kết khó; yêu cầu dock mạnh hơn,
  thẻ giữ chế độ thường. Cả hai source trước sửa đã RF_SETUP0x06: 1Mbps/0dBm,
  tức mức RF_PWR cao nhất của nRF24L01+. Không có mức dBm cao hơn bằng firmware;
  không tự hạ công suất thẻ hoặc đổi250kbps (phải đổi PHY cả hai đầu).
- Dock giữ0dBm, tăng auto-retry phần cứng3→15 (SETUP_RETR0x2F), TX timeout10→20ms.
  Application retry vẫn3×100ms/cùng sequence. MAX_RT cũng chuyển PRX để nhận
  phản hồi ứng dụng có thể đến dù auto-ACK bị mất; không coi MAX_RT là đã dừng tải.
- Lỗi thật trong source: dock chỉ configure khi `!spi_failed`, nên sau lỗi SPI
  không bao giờ thử lại; STM8 giữ radio_fault tới reset. Hai đầu nay thử khởi tạo
  lại radio/SPI tối đa1Hz, không reset MCU/core/sequence/receipt/servo hoặc gọi lại.
  Thẻ vẫn phục vụ PD4/timebase/hard cap trong đợi hữu hạn; kiểm CONFIG/RF_SETUP/
  RF_CH mỗi1giây để phát hiện radio-only brownout dù FIFO_STATUS còn hợp lệ.
- Đây không phải tăng công suất vật lý hoặc bằng chứng tăng tầm xa. Module
  PA/LNA ngoài cần xác định phần cứng/nguồn riêng; chiều thẻ→dock vẫn cần đủ tín
  hiệu cho auto-ACK/application reply. Giữ nguồn3,3V/tụ sát module theo06.
- Nạp để dùng sửa phục hồi cần STM32 và đúng image STM8 CARD_ID1/2; không cần
  SQL/ESP32/Java. Giữ nguyên cấu hình mode0 và số hiệu chuẩn servo người dùng.
  Không tự nạp/reset/mở COM hoặc chạm hosted trong lượt sửa này.

### Kiểm chứng local và thao tác nạp

- Native core dock/RFv4 hai ID, UART/pickup/return/STOP khi mất link và cali
  PASS. Native core STM8 ID1/2 PASS. Fixture driver mới
  `DockRung_v3/DockRung_v3/tests/radio_driver_test.py` compile/chạy chính hàm
  state machine production với SPI/thời gian mô phỏng: PASS lỗi lặp/phục hồi,
  giới hạn1Hz, MAX_RT vẫn nhận reply, brownout radio thẻ, giữ sequence,
  PD4/hard cap trong reinit và uint32 wrap. Không mô phỏng truyền sóng/nguồn.
  Hai lần compile fixture ban đầu thiếu dependency/unused symbol đã sửa;
  lần chạy cuối cả dock/card đều PASS, executable/temp tự dọn.
- STM32 build mode0 Release/Debug thành công, không warning trong output:
  Release FLASH11072B/RAM10400B; Debug FLASH12428B/RAM10408B, linker64KiB/20KiB.
  Image ở `DockRung_v3/DockRung_v3/build/{Release,Debug}/DockRung_v3.{elf,hex,bin}`.
  Không nhầm với ELF cũ tại thư mục `Debug/` riêng của CubeIDE: nếu dùng đường
  đó, Clean/Build lại project trước nạp.
- Cosmic STM8 Debug/Release cho CARD_ID1 và2 đều thành công. Image tại
  `TheRung_v3/{Debug,Release}/therung_v3_card1.hex` hoặc `therung_v3_card2.hex`;
  chọn đúng ID, không nạp cùng image cho hai thẻ.
- Chưa kiểm chứng tầm xa, nhiễu, mất/khôi phục sóng hoặc sụt áp trên board.
  Sau người vận hành nạp: một thẻ tự link→Thử gọi/Dừng→đưa ra ngoài vùng RF
  rồi đưa lại, kiểm RF UP tự trở lại không reset/đăng ký; thẻ2 vắng không chặn.
  Thử đang rung rồi đặt vào khe trong lúc mất link: khi nối lại phải STOP,
  không tự CALL lại/gia hạn. Không dùng tiền/bill thật để thử RF.
