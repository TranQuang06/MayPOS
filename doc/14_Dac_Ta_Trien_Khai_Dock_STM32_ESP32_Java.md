# 14. Lịch sử thiết kế và triển khai dock cũ — không dùng làm hợp đồng mới

**ĐÃ BỊ THAY THẾ NGÀY19/11/2026 BỞI [15 — Đặc tả dock đơn giản](15_Dac_Ta_Dock_Don_Gian.md).** Toàn bộ đặc tả, câu “phải/không được”, wire/RPC, hướng dẫn vận hành và prompt ở file14 bên dưới chỉ ghi lại hợp đồng cũ18/11 và lịch sử debug. Không áp chúng cho triển khai mới, đặc biệt pairing/BIND/epoch/lease/đăng ký/hai thẻ READY. Giữ nguyên để tra cứu mã, migration đã apply và bằng chứng cũ, không phải shim tương thích. Dữ liệu hosted cũ vẫn phải bảo toàn; chốt thiết kế mới không cho quyền apply SQL hoặc nạp/reset board.

[Chỉ mục](README.md) · [Hợp đồng dock hiện hành](15_Dac_Ta_Dock_Don_Gian.md) · [Phần cứng chuẩn](06_Dock_The_Rung.md) · [Migration baseline không được replay](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql)

## 1. Phạm vi của hồ sơ lịch sử

Các mục2–20 lưu lại thiết kế cũ và kết quả đã ghi nhận, không phải nguồn chuẩn cho agent code tiếp. Hợp đồng hiện hành, bao gồm RFv4/UARTASCIIv2/hai bảng simple và luồng không pairing, nằm toàn bộ ở15. Không dùng source RFv3 hoặc prompt cũ trong file14 để phục hồi yêu cầu đã bỏ.

**Phạm vi:** đúng một quầy, một Java, một Android bếp, một dock, hai thẻ/khe cố định. Java → Supabase → ESP32 → UART → STM32. Không MQTT, server local, DB sản phẩm thứ hai, Realtime dock, nhận diện RFID, sạc dock, đo pin hoặc cảm biến kẹt. Không sửa Android, firmware loa/TFT, quy tắc ghép tiền hoặc snapshot thanh toán.

**Bảo toàn nghiệp vụ:** thanh toán vẫn `ma_the=NULL`, được nhập đơn mới ngay sau commit; cấp thẻ chỉ là thao tác hậu thanh toán, sau `tien_trinh_bep.bep_nhan_luc` có giá trị. Giao món/hoàn tất giữ RPC hiện hành; không tự hoàn tất vì trả thẻ và không thêm gate trả thẻ vào RPC hoàn tất. Chưa có dock hoặc schema mới vẫn bán hàng theo luồng hiện có, không giả cấp thành công.

## 2. Nguồn đã đối chiếu và hiện trạng thật

- Migration `202610150001_menu_orders_kitchen.sql` là **fresh installation only**. Đã có năm bảng nghiệp vụ, `private.app_roles` chỉ chấp nhận `pos/kitchen/admin`, helper `private.current_app_role()` và `private.require_role(text[])`, bảy RPC. Không chạy lại migration này trên project đang có data.
- `bill.ma_the` và `tien_trinh_bep.ma_the` đã tồn tại nhưng payload thanh toán hiện dùng NULL. Không backfill, không sửa chúng để ghi lần cấp; liên kết dock đặt trong bảng kỹ thuật mới.
- `rpc_bep_nhan_don`/`rpc_bep_lam_xong`/`rpc_hoan_tat_don` khóa bill rồi progress. RPC dock cần giữ cùng thứ tự khóa khi đọc khóa nghiệp vụ.
- `TheRung_v3`: có code/build/native proof cho hai ID, chưa đo board. RF v3 không tương thích demo v2.
- `DockRung_v2/DockRung_v2/DockRung_v2.ioc` dùng CE PA1/CSN PA2/nút PA0,PA3/LED PC13, **không phải pinout dock mới**. Chỉ tham khảo driver và bounded waits; không nạp nguyên demo hoặc lấy `.ioc` cũ làm sơ đồ mới.
- Java tại `MayPos/java-pos`, JDK21/JavaFX21/Maven, JDK HTTP/Jackson. Nguồn tích hợp: `api/SupabaseClient.java`, `ui/PosWindow.java`, `ui/PaymentCoordinator.java`, `core/Domain.java`; package đầy đủ `vn.pos`. Không có LSP Java khả dụng trong lượt đối chiếu này; agent triển khai phải kiểm tra lại symbol/caller bằng LSP nếu server có.
- Proof thanh toán và discovery cũ không chứng minh dock. Không chạy lại tiền thật/happy path đã được người dùng xác nhận chỉ để kiểm tra docs.

## 3. Kiến trúc và chủ sở hữu trạng thái

| Khối | Trách nhiệm duy nhất |
|---|---|
| Java | Chọn vòng thẻ khả dụng, gắn đơn, gửi CAP_THE/GOI_THE/DUNG_THE; UI kết quả và kiểm tra thủ công |
| Supabase | Lưu lệnh/trạng thái gần nhất; Auth/RLS; RPC kiểm điều kiện và danh tính; cấp epoch tăng |
| ESP32 dock | Wi-Fi/HTTPS/Auth/polling; chuyển danh tính lệnh và kết quả; không tự chọn/đẩy lại |
| STM32 dock | Trạng thái vật lý; debounce; servo; dedup UART; sequence RF cho cả nút cục bộ và Java |
| Thẻ STM8 | BIND/CALL/STOP/RELEASE/STATUS; rung/còi tối đa30s; dừng tại nút |

Cloud giữ ý định/kết quả đã nhận, không phải cảm biến. STM32 là chủ duy nhất của sequence RF. ACK UART/HTTP/auto-ACK radio không chứng minh cơ khí hoặc motor thực hoạt động.

Tách các trục: phân bổ, hiện diện khe, cơ cấu, cảnh báo, link, khóa lỗi. Một thẻ đang ở ngoài nhưng đã hết rung vẫn đang được cấp. Chỉ một servo chạy tại một thời điểm; một giao dịch radio trên toàn dock tại một thời điểm, hai thẻ phục vụ theo lượt.

## 4. Phần cứng bắt buộc

| Chức năng STM32 | GPIO/chế độ |
|---|---|
| nRF SPI1 | PA5 SCK, PA6 MISO, PA7 MOSI |
| nRF CSN/CE/IRQ | PA4 HIGH mặc định; PB0 LOW mặc định; PB1 EXTI1 cạnh xuống |
| Nút gọi 1/2 | PA0/PA1 pull-up, nhấn LOW |
| Công tắc khe 1/2 | PB10/PB11 pull-up, có thẻ LOW, COM→GND/NO→input, ngoài khoảng10kΩ lên3,3V |
| LED 1/2 | PB12/PB13, điện trở riêng |
| Buzzer | PA8 qua transistor, **active HIGH bật/LOW tắt** theo người dùng xác nhận khi triển khai; OFF khi reset |
| Servo 1/2 | PB6 TIM4_CH1, PB7 TIM4_CH2, chung chu kỳ20ms, xung độc lập |
| UART | USART1 PA9 TX→ESP32 GPIO16 RX2; PA10 RX←GPIO17 TX2 |
| Nạp | PA13/PA14 SWD, NRST, GND, Vref |

ESP32 classic WROOM-32/DOIT không PSRAM phù hợp chân16/17; đối chiếu module thật, không mặc định WROVER. UART115200/8N1/không flow control, mức3,3V/GND chung. GPIO1/3 UART0 chỉ USB nạp/log, không provisioning và không trộn log vào UART2.

Nguồn servo tính theo dòng stall thực, không lấy GPIO/rail MCU cấp tải; GND chung, tách đường dòng tải, tụ đệm. nRF3,3V có100nF+~10µF sát module, anten tránh servo/ESP32/kim loại. Servo nhận logic3,3V phải kiểm tra. Reset không phát chu kỳ đẩy; PWM chỉ bật sau khởi tạo an toàn và có cấu hình hiệu chuẩn hợp lệ. SWD không bị chiếm.

Thẻ: STM8S103F3P6, PD4 dừng, PD3 chung NPN motor+còi active, PC3 WS2812B, PC5/6/7 SPI, PC4 CSN, PD2 CE, không IRQ. Không thêm ADC. Rail STM8/WS2812B và ngưỡng DATA còn phải đo/đối chiếu trước nạp.

## 5. Danh tính, thứ tự và thời hạn

- `dock_id`: text cố định `DOCK_01`; không nhận dock tùy ý từ ESP32 để vượt quyền.
- `session_id`: UUID phiên vận hành do server tạo sau thao tác bắt đầu/khôi phục có người vận hành.
- `java_boot_id`, `esp_boot_id`: UUID RAM mới mỗi lần process/board boot. `stm_boot_id`:16byte ngẫu nhiên do ESP32 cấp trong bắt tay boot mới, STM32 giữ RAM; không giả STM32 có RNG. ESP32 phải coi mỗi boot của chính nó là phiên hỏng dù STM32 chưa reset.
- Phát hiện STM32 reset bằng boot HELLO chưa cấu hình, heartbeat không còn phiên, hoặc mất liên lạc quá ngưỡng; không phục hồi tự động từ ID do ESP32 nhớ. Không phát lại CONFIG phiên đang hoạt động cho board vừa boot.
- `epoch`: uint32 khác0, server cấp tăng từ sequence kỹ thuật private, NO CYCLE, trần4294967295; không dùng Unix seconds/random/UUID cắt ngắn. Hết miền thì khóa và xử lý thủ công, không wrap.
- `allocation`: uint32 khác0, tăng trong epoch; dùng bộ đếm per-card ở cloud dưới khóa hàng, không tái sử dụng sau lỗi. Mỗi CAP có UUID lệnh làm danh tính nghiệp vụ, allocation là ánh xạ RF. Lần chuẩn bị thẻ cũng tiêu thụ allocation.
- `command_id`: UUID do Java tạo trước RPC; cùng ID khác input bị từ chối, cùng input trả bản ghi cũ **trước** kiểm tra deadline/trạng thái mới. `command_order`: bigint identity server cấp cho thứ tự cloud, không phải sequence RF.
- `sequence`: uint16 do STM32 cấp cho BIND/CALL/STOP/RELEASE, tăng chung trong allocation; không wrap. Retry RF giữ nguyên32byte, kể cả deadline. Khi sequence sắp cạn, khóa gọi mới và chỉ cho kết thúc lần cấp bằng RELEASE trước65535.
- `state_revision`: uint32 STM32 tăng mỗi thay đổi snapshot; trước wrap khóa phiên. Cloud chỉ nhận revision mới hơn đúng phiên/boot; cùng revision chỉ nhận payload giống hệt. Heartbeat không cần đổi revision khi trạng thái không đổi.
- `return_event_id`: UUID do server tạo trong transaction CAP và lưu ở command; ESP32 chuyển nguyên16byte cùng CAP cho STM32. STM32 dùng đúng ID đó khi phát TRA_THE. Mỗi lần cấp tối đa một sự kiện trả; retry không sinh UUID mới.

Hạn bắt đầu cloud mặc định10s cho CAP/GOI/DUNG, tính bằng clock server; RPC claim trả thời gian còn lại. ESP32 trừ thời gian request HTTP bằng đồng hồ monotonic (bảo thủ), rồi trừ thời gian chờ trước encode UART. Dùng uptime STM32 gần nhất làm mốc dưới bảo thủ, tạo `valid_until_stm_ms = last_stm_uptime + remaining_ms`; không cộng bù tuổi heartbeat để tránh gia hạn. Heartbeat phải mới dưới2000ms; hết thời gian thì không gửi thực thi. Frame UART đã encode đóng băng cả deadline, retry nguyên byte, không tính lại TTL từ fetch mới. STM32 kiểm signed modular difference `deadline-now` trong1..10000ms trước bắt đầu, duplicate tra receipt trước expiry. RF deadline độc lập: STATUS lấy uptime thẻ, đặt now+1000ms, không quá5000ms; không truyền deadline cloud thành uptime RF.

Trước bắt đầu servo phải kiểm lại hạn CAP sau BIND (không chỉ lúc nhận UART). Nếu hết hạn sau BIND nhưng trước servo, không đẩy; giữ khóa và RELEASE/đối soát theo6.1. Không cập nhật deadline để cố hoàn thành cấp.

Hết hạn chỉ cấm **bắt đầu**; không cắt servo đã bắt đầu. Thời gian chờ kết quả Java không phải căn cứ kết luận cơ khí thất bại hoặc giải phóng thẻ.

## 6. Mô hình trạng thái và quy tắc thực hiện

### 6.1 Trạng thái phân bổ theo từng thẻ

`LOCKED` → kiểm tra/đăng ký thủ công → `AVAILABLE` → CAP được dành riêng → `RESERVED` → BIND thành công/chạy servo → `OUT` → nhận trả → `RETURN_PENDING` → RELEASE thành công + ACK cloud → `AVAILABLE`.

`UNKNOWN` dùng khi CAP/RF/phiên không đủ bằng chứng; giữ bill/allocation/command liên quan, không chuyển AVAILABLE do timeout. `REJECTED` trước khi có bất kỳ tác dụng BIND/servo chỉ được giải phóng reservation nếu có bằng chứng xác định chưa tác dụng và khe vẫn hợp lệ. Đã BIND nhưng servo chưa chạy: không tự cho khả dụng; phải RELEASE xác định và đối chiếu, nếu không thì khóa.

Trục khe `PRESENT/ABSENT/UNKNOWN`; servo `IDLE/PUSH/HOLD/RETRACT/SETTLE`; alarm `RUNNING/STOPPED/UNKNOWN`; link RF độc lập. Khe công tắc không đọc danh tính, không phân biệt đứt dây với vắng. Không hứa phát hiện sai khe/kẹt bằng phần mềm.

### 6.2 Cấp

1. Java chọn vòng1→2→1, bỏ qua thẻ không AVAILABLE hoặc snapshot quá cũ. Không popup lỗi lặp vì hết thẻ; hiển thị số khả dụng và đơn chưa được cấp.
2. Thu ngân bấm Cấp thẻ tại đơn đã thanh toán và bếp đã nhận; Java gửi đúng card_id. Không tự cấp hàng loạt khi snapshot/reconnect; không tự gọi khi bếp xong.
3. Server khóa bill→progress→hai hàng dock theo card_id tăng; kiểm active session, fresh heartbeat, bill đã trả tiền, `bep_nhan_luc` khácNULL, `ket_thuc_luc` NULL, chưa có lần cấp còn mở cho bill hoặc card. Dành riêng và tạo command trong một transaction. Giữ ma_the ở hai bảng cũ NULL, không sửa payment snapshot.
4. STM32 kiểm phiên, allocation, PRESENT ổn định, servo IDLE, hiệu chuẩn và link; RF BIND thành công mới chạy servo.
5. Một chu kỳ đẩy/giữ/thu/settle, công tắc phải xác nhận PRESENT→ABSENT ổn định sau khi bắt đầu, và cuối chu kỳ vẫn ABSENT. Không công nhận input đã HIGH trước lệnh là cấp thành công. Không công nhận trở lại LOW trong chu kỳ là trả.
6. Chỉ trả `THANH_CONG` sau điều kiện trên; không có feedback góc servo nên chỉ biết đã hoàn thành lịch PWM và cảm biến rời khe, không chứng minh servo đã về vị trí vật lý hoặc khách đã nhận.
7. Bất kỳ tình huống vật lý không rõ: `CHUA_RO_KET_QUA`, giữ khóa, không đẩy lặp/thay thẻ. Không gửi DANG_XU_LY như kết quả cuối; ACK nhận frame vẫn được phép ở tầng UART.

### 6.3 Gọi/dừng và nút

GOI chỉ khi OUT đúng allocation; Java cho gọi chủ động sau bếp xong. Nút PA0/PA1 gọi thẻ tương ứng khi OUT, mỗi cạnh nhấn đã debounce một lệnh; nhấn giữ không phát lặp. STM32 cấp sequence RF cho cả hai nguồn. Gọi dùng duration30000ms, 200/200ms, không kéo dài khi đang chạy. Nút giữ PD4 trên thẻ chặn CALL theo core hiện có.

DUNG được gửi khi CALL đang chờ hoặc alarm UNKNOWN. STOP/RELEASE ưu tiên hơn CALL/STATUS; hoàn thành giao dịch radio ngắn hiện tại rồi phát seq mới lớn hơn. Hủy mọi retry CALL cũ sau khi nhận STOP hoặc trả; reply cũ chỉ cập nhật receipt của lệnh đó, không kéo trạng thái alarm lùi. Không cho nhiều CALL chờ; trả BUSY trước tác dụng. Không có RF reply → CHUA_RO_KET_QUA, không tự suy đã dừng. Nút/hết30s báo qua STATUS, không thu hồi.

### 6.4 Trả và ACK hai chặng

- Chỉ OUT đã biết ABSENT, ngoài toàn bộ chu kỳ servo, nhận ABSENT→PRESENT liên tục30ms mới tạo TRA_THE. Nếu đã PRESENT ở cuối chu kỳ cấp thì UNKNOWN, không tự chế một cạnh trả.
- Ngay khi nhận trả: chặn CALL/STOP cũ, giữ event ID/allocation/bill và snapshot RAM. STOP nghiệp vụ cũ bị chặn; RELEASE nội bộ vẫn được phép.
- RELEASE RF có sequence mới, retry cùng frame hữu hạn; phải có STOPPED và trạng thái assigned=0 đúng phiên/allocation. Chưa rõ thì giữ RETURN_PENDING, không cấp mới.
- ESP32 gửi `rpc_dock_report` với sự kiện và release_confirmed. Cloud chỉ ACK `DA_GHI_NHAN` khi đúng sự kiện/lần cấp và RELEASE xác định; chưa release chỉ lưu trạng thái pending. Sai danh tính trả TU_CHOI và vẫn khóa, không bỏ sự kiện.
- Dedup event **trước so lần cấp hiện tại**. Cloud giữ `last_return_event_id` và receipt trên hàng card kể cả đã sang allocation mới; chỉ hỗ trợ receipt gần nhất. Receipt cũ hơn bộ nhớ này trả STALE, không làm tác dụng, không hứa giữ vô hạn.
- ESP32 đưa ACK đúng event qua UART `RETURN_ACK`; STM32 chỉ mở AVAILABLE sau ACK. Nếu ACK mất, STM32 lặp cùng event; ESP32 gọi report lại lấy receipt và gửi lại ACK. Cloud phải chờ một snapshot STM32 AVAILABLE mới hơn trước cho CAP mới; không cho cấp chỉ vì transaction ACK đã commit.
- Nếu ACK chưa nhận và thẻ bị lấy khỏi khe: giữ khóa/chờ kiểm tra, không bật AVAILABLE khi ACK đến muộn. Trả không expiry trong phiên.

## 7. RF v3: controller phải tương thích nguyên bản

Đọc đầy đủ 07 §12.3 và core thẻ; không gửi struct C trực tiếp. Little-endian, request/reply32byte, magic42 5A/version03/kind01 request,02 reply. STATUS0/BIND1/CALL2/STOP3/RELEASE4. Channel76/1Mbps/0dBm/CRC16 radio/địa chỉ5byte/payload tĩnh/pipe0 auto-ACK; SETUP_RETR0x23. Thẻ1 địa chỉ SPI `45 55 67 30 01`, thẻ2 `45 55 67 30 02`.

Request: byte4 card;5 op;6..9 epoch;10..13 allocation;14..15 seq;16..17 duration;18..21 deadline uptime thẻ;22..31 zero. STATUS seq/duration/deadline0 và đúng epoch/allocation; 0/0 chỉ khám phá thẻ chưa bind. SESSION reply mang phiên/clock hiện tại nhưng không cho quyền tự thay phiên.

Dock TX→TX_DS→PRX nhận application reply; phía thẻ chờ600µs rồi trả. Timeout request100ms, tối đa3 lần gửi cùng byte; STATUS mỗi500ms/card, mất link2000ms. Không chờ vô hạn. Xử lý đúng MAX_RT/FIFO/IRQ và đổi địa chỉ TX_ADDR/RX_ADDR_P0 theo thẻ. Không làm chậm heartbeat bằng delay servo.

Reply: result cached khác flags/clock/event hiện tại; sau RELEASE có thể nhận receipt CALL cũ STARTED nhưng alarm hiện tại OFF. Không lấy result cũ ghi đè alarm/lần mới. Đối chiếu card/op/seq, phiên hiện tại và giao dịch chờ; frame không hợp lệ không refresh link. event counter16bit chỉ trạng thái dừng gần nhất, không lịch sử sự kiện.

Không retry CALL vô hạn, không đổi deadline của request đã gửi. Thẻ có cache4+watermark; eviction không cho phép thực thi lại lệnh cũ nhưng không bảo đảm trả nguyên result vô hạn. Không xác thực mật mã RF, không chống giả mạo; CRC chỉ kiểm lỗi.

### 7.1 Chuẩn bị/khôi phục thẻ không tạo ngõ cụt BIND

Core thẻ từ chối BIND epoch mới nếu còn assigned. Vì vậy **không chỉ tăng epoch rồi BIND**:

1. Người vận hành kiểm tra đúng thẻ/đơn, đưa đúng thẻ về khe và xác nhận xử lý đơn cũ. Đưa tải về OFF bằng nút thẻ; không reset hàng loạt để né đối soát.
2. STATUS khám phá và đọc epoch/allocation/watermark thực tế. Nếu assigned cũ, trong chế độ recovery có người xác nhận, gửi STOP/RELEASE đúng phiên cũ với seq>watermark và deadline mới. Cạn seq hoặc không thể xác định phiên thì dừng và yêu cầu thao tác reset thẻ đã đối soát; không wrap sequence.
3. Sau unassigned, giữ PD4 và BIND epoch mới/allocation chuẩn bị. BIND xong thì RELEASE cùng allocation bằng seq tiếp theo. Đây là đăng ký kỹ thuật tại khe, không CAP/không chạy servo/không gắn bill.
4. Chỉ xác nhận READY khi cả hai thẻ đã đăng ký/release, PRESENT ổn định và STM32/ESP32 đã nhận phiên. Lần CAP sau dùng allocation lớn hơn, không cần giữ nút trong cùng epoch. Chỉ giữ nút khi BIND epoch mới, không yêu cầu giữ nút mỗi lần cấp.
5. Restart riêng một thẻ khi đang OUT: khóa card/lần cấp, alarm UNKNOWN; không tự BIND hoặc báo AVAILABLE. Phiên dock không cần tự reset toàn bộ nhưng phải recovery có người vận hành trước cấp tiếp.

## 8. UART dock v1 — hợp đồng triển khai

Nhị phân, không JSON, không log. Tất cả số nhiều byte little-endian; UUID16byte đúng thứ tự RFC/network byte array, không gửi layout GUID Windows hoặc struct padding. Frame:

| Offset | Field |
|---|---|
|0..1|sync D4 4B|
|2|version01|
|3|type|
|4..5|payload_length uint16,0..192|
|6..21|message_id16byte|
|22..(21+N)|payload N byte|
|22+N..23+N|CRC16 little-endian|

CRC-16/CCITT-FALSE poly1021/initFFFF/refin=false/refout=false/xorout0000; bao phủ byte2..21+N, không sync; vector ASCII123456789→29B1. Tổng tối đa216byte. Parser ring RX512byte, timeout frame100ms; sai length/CRC/version bỏ frame và tìm sync tiếp hữu hạn. ISR chỉ đưa byte vào ring, không chạy servo/RF. Overflow báo lỗi/khóa cấp, không silently drop rồi giả success.

Type: HELLO01, CONFIG02, HEARTBEAT03, SESSION_LOCK04, COMMAND10, RX_ACK11, RESULT12, SNAPSHOT20, RETURN_EVENT21, RETURN_ACK22, RECOVERY30. Đặc tả payload cố định theo thứ tự sau; không thêm field ngầm:

- HELLO STM→ESP: stm_boot_id16 (zero khi chưa CONFIG), session_id16 (zero khi chưa cấu hình), epoch u32, protocol_capabilities u16. ESP nhận HELLO chưa cấu hình khi đang hoạt động phải invalidation, không cấu hình lại phiên cũ.
- CONFIG ESP→STM: session16, stm_boot16, epoch u32, allocation_counter_card1 u32/card2 u32. Chỉ chấp nhận trong LOCKED lúc chuẩn bị thủ công. ACK không mở servo/cấp thẻ. Counter gồm mọi allocation đã tiêu thụ, không reset trong phiên.
- HEARTBEAT hai chiều: session16, stm_boot16, uptime u32, network_fresh u8. ESP→STM đặt network_fresh=1 chỉ khi fetch thành công trong10s và cloud còn cho hoạt động, ngược lại0; STM→ESP đặt0 (không có thẩm quyền mạng). Dù mất Internet, ESP vẫn gửi heartbeat UART để phân biệt mạng hỏng với MCU reset; field này chỉ chặn CAP mới, không chặn nút gọi OUT hợp lệ. ESP giữ riêng esp_boot và Java owner ở cloud, không gửi credentials tới STM32.
- COMMAND: session16, stm_boot16, epoch u32, card u8, op u8 (1CAP/2GOI/3DUNG), allocation u32, valid_until_stm_ms u32, return_event_id16 (CAP khác0; op khác0 toàn bộ), duration_ms u16 (GOI30000, op khác0). message_id=command_id cloud; không gửi bill/món/tiền tới STM32. Lần cấp/bill mapping giữ tại cloud/ESP32.
- RX_ACK: reply_to16, code u8 (0ACCEPTED/1DUPLICATE/2INVALID/3BUSY/4STALE/5CONFLICT). ACK chỉ truyền thông, không kết quả cấp.
- RESULT: session16, stm_boot16, reply_to16, card u8, allocation u32, result u8, reason u8, revision u32. result0THANH_CONG(CAP hoặc RECOVERY),1TU_CHOI,2CHUA_RO_KET_QUA,3DA_KICH_HOAT,4DANG_RUNG,5DA_DUNG. reason0NONE,1SESSION,2ALLOCATION,3EXPIRED,4BUSY,5NO_CARD,6RF_UNKNOWN,7SENSOR_TIMEOUT,8CONFLICT,9LOCKED,10BUTTON,11NOT_CALIBRATED,12STALE,13RETURN_PENDING. Mapping result/op không hợp lệ phải từ chối.
- SNAPSHOT: session16, stm_boot16, revision u32, sau đó hai record theo card1,2: card u8, allocation u32, phase u8, present u8, servo u8, alarm u8, rf_link u8, rf_watermark u16, fault u8. phase0LOCKED/1AVAILABLE/2RESERVED/3OUT/4RETURN_PENDING/5UNKNOWN; present0UNKNOWN/1PRESENT/2ABSENT; servo0IDLE/1PUSH/2HOLD/3RETRACT/4SETTLE; alarm0UNKNOWN/1STOPPED/2RUNNING; rf_link0UNKNOWN/1UP/2DOWN; fault dùng reason ở trên. Snapshot không chứa bill/token.
- SESSION_LOCK (type04): session16, stm_boot16, reason u8 theo bảng reason; được nhận trong ACTIVE/PREPARING đúng phiên, idempotent. Chặn ngay thao tác mới, hủy retry CALL chưa bắt đầu, không tự RELEASE/giải phóng thẻ hoặc cắt servo giữa chu kỳ. Servo đang chạy kết thúc một chu kỳ hữu hạn rồi giữ khóa; sau đó phát SNAPSHOT. ESP dùng frame này khi cloud invalidated/owner mất, không lạm dụng CONFIG hoặc RECOVERY chỉ cho PREPARING để khóa ACTIVE. Bắt tay phiên mới chỉ sau kiểm tra thủ công; không mở lại bằng heartbeat.
- RETURN_EVENT: session16, stm_boot16, event_id16, card u8, allocation u32, release_confirmed u8(0/1), revision u32. message_id giữ nguyên khi retry cùng payload; khi release_confirmed chuyển0→1 dùng message_id mới nhưng giữ event_id, revision tăng. Không đổi payload dưới cùng message_id.
- RETURN_ACK: session16, stm_boot16, event_id16, card u8, allocation u32, code u8(0DA_GHI_NHAN/1TU_CHOI). ACK cloud chỉ chuyển qua sau RPC thành công; không ACK từ ESP RAM thay cloud.
- RECOVERY: session16, stm_boot16, action u8(1ENROLL/2COMMIT_READY), card u8(1/2 cho ENROLL,0 cho COMMIT_READY), allocation u32(ENROLL khác0, COMMIT_READY0). Chỉ trong phiên PREPARING đã được người vận hành xác nhận; không phải lệnh từ nút gọi. Dùng message_id riêng và RX_ACK, RESULT; ENROLL thực hiện quy trình7.1, không servo; RESULT THANH_CONG chỉ khi đăng ký+release xong. COMMIT_READY chỉ mở hoạt động khi cả hai card đủ điều kiện.

Heartbeat UART500ms, im lặng2000ms: khóa cấp mới, không tự chặn nút dừng trên thẻ. Servo đang chạy kết thúc một chu kỳ hữu hạn rồi khóa kết quả; không tự đẩy lại. ESP mất STM heartbeat phải invalidation cloud khi liên lạc lại. Cache STM32 16 command receipt,2 lệnh active (mỗi card tối đa1, STOP có thể supersede CALL),2 sự kiện trả; giữ CAP receipt cho allocation hiện tại tới khi trả, không evict nó vì STATUS. Ngoài cache: watermark command_order tương ứng cần được ESP32 giữ và không đưa lại command đã xử lý; STM32 từ chối allocation cũ/đã OUT/đã trả thay vì đẩy lại. Không bảo đảm nguyên result vô hạn.

UART ACK timeout300ms, tối đa3 lần cùng ID/payload; RESULT có thể trễ theo servo. Khi cả hai bên còn RAM, reconnect đối chiếu receipt; không tạo command mới vì mất ACK. Chỉ một COMMAND CAP/GOI đang truyền chờ ACK, nhưng STOP có slot ưu tiên; tối đa2 pending result/card để giữ CALL và STOP riêng. RESULT/SNAPSHOT/RETURN_EVENT TX hàng đợi cố định; đầy khóa cấp và báo lỗi, không bỏ mất kết quả CAP/return.

## 9. Supabase — thiết kế bổ sung tối thiểu

### 9.1 Hai bảng kỹ thuật public, không thay năm bảng nghiệp vụ

Đây là **schema đích**, chưa tồn tại theo migration đã đọc. Dùng CHECK text thay enum toàn cục. Tạo bằng migration mới, không sửa migration cũ.

`public.dock_state`: đúng2 hàng, PK(dock_id text,card_id smallint CHECK IN(1,2)). Mỗi hàng gồm:

- `device_user_id uuid REFERENCES auth.users(id) ON DELETE RESTRICT`: account dock, giống nhau ở hai hàng; không do ESP tự gán.
- `session_id uuid NULL`, `java_boot_id uuid NULL`, `esp_boot_id uuid NULL`, `stm_boot_id uuid NULL`, `epoch bigint` miền0..4294967295, `session_phase text` LOCKED/PREPARING/ACTIVE. Field cấp dock phải cập nhật đồng thời cả2 hàng dưới khóa, kiểm nhất quán ở RPC.
- `allocation bigint` và `allocation_counter bigint` miền0..4294967295; `bill_id uuid NULL REFERENCES public.bill(id) ON DELETE RESTRICT`; `active_cap_id uuid NULL` (liên kết UUID command, thêm FK sau khi có hai bảng nếu cần).
- `phase text` theo6.1, `present/servo/alarm/rf_link` theo8, `fault text NULL` giới hạn64ký tự, `state_revision bigint` miền uint32, `last_seen_at timestamptz NULL`, `updated_at timestamptz` server.
- `pending_return_event_id uuid NULL`, `pending_return_allocation bigint NULL`, `release_confirmed boolean NOT NULL DEFAULT false`, `last_return_event_id uuid NULL`, `last_return_allocation bigint NULL`, `last_return_result text NULL`. Không xóa receipt gần nhất khi cấp lại.
- Khi AVAILABLE bắt buộc PRESENT/IDLE, bill_id và active_cap_id NULL, không pending_return; cloud còn yêu cầu snapshot mới sau ACK. Có thể thêm `awaiting_ready_revision bigint NULL` để không cho tạo CAP giữa cloud ACK và STM32 mở AVAILABLE. Không suy READY chỉ từ phase cloud.

`public.dock_commands`:

- `command_id uuid PRIMARY KEY`, `command_order bigint GENERATED ALWAYS AS IDENTITY UNIQUE`, `dock_id text`, `card_id smallint`, FK(dock_id,card_id)→dock_state ON DELETE RESTRICT.
- `session_id uuid`, `epoch bigint CHECK uint32 khác0`, `allocation bigint CHECK uint32 khác0`, `bill_id uuid REFERENCES bill(id) ON DELETE RESTRICT`, `op text CHECK IN('CAP_THE','GOI_THE','DUNG_THE')`.
- `return_event_id uuid NULL` chỉ CAP khácNULL, `created_by uuid REFERENCES auth.users(id) ON DELETE RESTRICT`, `created_at/expires_at timestamptz` server; deadline cố định created_at+10s.
- `status text`: PENDING/CLAIMED/SUCCEEDED/REJECTED/UNKNOWN/EXPIRED/CANCELLED. `result_code/reason text NULL` có giới hạn, `claimed_by_boot uuid NULL`, `finished_at timestamptz NULL`. CLAIMED chỉ có nghĩa đã giao cho ESP, không chứng minh thực thi.
- `request_payload jsonb` canonical input có version1 để dedup cùng ID; không token, món, số tiền hoặc raw RF logs. `result_payload jsonb NULL` tối đa2KiB cho receipt, không ghi heartbeat vào commands.

Index tối thiểu: FK bill_id ở bảng mới; (dock_id,session_id,command_order) WHERE status IN(PENDING,CLAIMED) cho poll; unique partial bill_id trên dock_state WHERE bill_id IS NOT NULL để một bill không giữ hai card. Hai hàng card khóa bảo vệ một card/đơn, RPC chặn CAP thứ hai. Không thêm index/policy vào năm bảng cũ để phục vụ dock.

`private.dock_epoch_seq` mới, bigint NO CYCLE MINVALUE1 MAXVALUE4294967295. Không cấp quyền sequence cho authenticated. Không thêm bảng private mới để map thiết bị: device_user_id ở hai hàng dock_state là allowlist; tài khoản này **không được thêm vào private.app_roles**. Như vậy không sửa CHECK hiện có hoặc cấp role POS cho thiết bị.

### 9.2 Quyền

- Enable RLS cả hai bảng mới, revoke mọi quyền mặc định từ PUBLIC/anon/authenticated; chỉ grant SELECT cần thiết + EXECUTE RPC mới cho authenticated, không direct INSERT/UPDATE/DELETE.
- POS/admin đọc trạng thái và lệnh qua RLS theo helper role hiện có. Kitchen/anon/account Auth không được gán quyền không được đọc dock. Device chỉ thấy đúng dock có device_user_id=auth.uid(); firmware dùng RPC fetch chỉ nhận payload tối thiểu không bill details/giá/tên món.
- RPC device tự suy dock từ auth.uid(), không tin p_dock_id để đổi owner. RPC POS kiểm role trong server, không giấu nút thay quyền.
- SECURITY DEFINER `SET search_path=''`, qualify schema mọi object, revoke EXECUTE PUBLIC/anon, kiểm vai trò/danh tính đầu mỗi entry point. Không helper exposed có thể bị gọi để tự gán thiết bị/quyền.
- Không `service_role`, mật khẩu DB hoặc JWT POS trên firmware. Device không có row app_roles nên các RPC/bảng nghiệp vụ hiện có vẫn từ chối theo quyền cũ.
- Không ALTER publication/replica identity để thêm dock; Realtime bếp hiện có giữ nguyên. Không revoke/grant ALL ON ALL TABLES/SCHEMA hoặc sửa helper quyền cũ.

### 9.3 RPC mới — tên/chữ ký đích

Dùng một `p_request jsonb` với field version1 và strict field/type/size validation; trả JSON object version1, `server_time`, `code`. Không overload tên hàm. Lỗi quyền SQLSTATE42501; input22023; state55000; lỗi transport không chuyển thành success. Các ID/miền số kiểm ở cả client và server.

| Hàm | Caller và input chính | Hiệu ứng |
|---|---|---|
| `rpc_dock_start_session(p_request jsonb)` | POS/admin; request_id UUID, java_boot_id, dock_id, acknowledged_manual_check=true | Idempotent theo request_id/session_id (dùng request_id làm session_id), khóa2hàng, chấm dứt phiên cũ/lệnh chưa bắt đầu, tăng epoch, PREPARING/LOCKED. Không tự AVAILABLE, không xóa bill cũ trước khi lưu thông tin đối soát trong kết quả phiên/lệnh cũ |
| `rpc_dock_attach_device(p_request jsonb)` | Device; session_id, esp_boot_id, stm_boot_id | Đăng ký boot vào phiên PREPARING đúng device owner; trả epoch/counters và yêu cầu chuẩn bị; ACTIVE khác boot chỉ khóa, không tự attach lại |
| `rpc_dock_prepare_card(p_request jsonb)` | POS/admin; session_id, card_id, request_id | Dành allocation chuẩn bị dưới khóa và đặt yêu cầu ENROLL trong trạng thái (prepare_request_id/prepare_allocation/prepare_status); ESP poll nhận yêu cầu này; idempotent, không tạo command CAP giả |
| `rpc_dock_activate(p_request jsonb)` | POS/admin; session_id, java_boot_id | Chỉ sau device report cả2 ENROLL thành công/PRESENT/release, heartbeat fresh; ghi yêu cầu COMMIT_READY; ACTIVE chỉ sau report STM32 xác nhận COMMIT_READY, không từ nút Java đơn lẻ |
| `rpc_dock_create_command(p_request jsonb)` | POS/admin; command_id,session_id,java_boot_id,card_id,bill_id,allocation (CAP bỏ field này),op | Dedup trước state; CAP reserve+allocate+return_event_id; GOI/DUNG đúng lần cấp; GOI đòi bếp xong; DUNG cho phép khi GOI pending/unknown; server cấp deadline/order |
| `rpc_dock_fetch(p_request jsonb)` | Device; session_id,esp_boot_id,stm_boot_id | Claim tối đa4 command theo order, STOP ưu tiên trong phạm vi card; kèm yêu cầu recovery/return ACK; không mở transaction chờ UART. Re-fetch CLAIMED chỉ đúng boot/phiên, không expiry refresh |
| `rpc_dock_report(p_request jsonb)` | Device; session/boots, bounded results/snapshot/return event | Transaction ghi receipt/snapshot/event theo revision; dedup event trước allocation. Trả ACK event, không nhận giả cấp chỉ từ ESP nhận lệnh. Một report tối đa4 results+2 events+snapshot2cards, body tối đa8KiB |
| `rpc_dock_owner_heartbeat(p_request jsonb)` | POS/admin đúng java_boot_id | Cập nhật owner_seen_at hai hàng; không tự giành ownership/đổi boot |
| `rpc_dock_invalidate(p_request jsonb)` | POS owner hoặc device owner | Khóa phiên do boot đổi/mất heartbeat; command chưa rõ giữ UNKNOWN, chưa bắt đầu CANCELLED; không giải phóng card |

Các field điều phối bổ sung trên dock_state: `owner_seen_at timestamptz NULL`, `prepare_request_id uuid NULL`, `prepare_allocation bigint NULL` miền uint32, `prepare_status text NOT NULL DEFAULT 'NONE'` trong NONE/PENDING/READY/UNKNOWN, `activate_requested boolean NOT NULL DEFAULT false`; session_phase/phase khởi tạo LOCKED, counter/revision0. Thuộc hai bảng đã chọn, không thêm queue recovery/bảng thứ ba. Device fetch trong PREPARING chỉ trả recovery, không trả CAP/GOI/DUNG. Java đọc SELECT RLS cho snapshot/receipt của command ID; không cần RPC read riêng.

`start_session` không được xóa dấu allocation cũ đang ngoài mà chưa có xác nhận manual. Request phải kèm hai bản đối soát card/old bill/old allocation hiện tại và expected revision; sai snapshot phải reject, không boolean đơn lẻ xóa liên kết. Giữ thông tin trước reset trong receipt của command cũ và kết quả xác nhận vận hành; không dựng durable recovery engine.

RPC khoá theo thứ tự bill→progress (nếu liên quan)→dock_state card1→card2→command, thống nhất toàn bộ hàm. Không giữ transaction qua mạng. Tránh nhánh report khóa command rồi mới card gây deadlock. Race create/report/start_session/return phải kiểm session/boot/revision sau khóa.

Receipt final immutable; lặp cùng result trả receipt, khác result cùng command báo CONFLICT. UNKNOWN là kết quả cuối của thao tác chờ đã hết ngân sách, không sửa thành SUCCEEDED dựa snapshot muộn; có thể giữ quan sát muộn riêng trong state đúng revision để người vận hành đối soát, không mở lại cơ khí. Bản report final cũ sau session mới được trả stale receipt/STALE_SESSION, không cập nhật state mới.

Không hết expires_at rồi tự giải phóng CLAIMED: PENDING chưa claim có thể EXPIRED và rollback reservation an toàn vì chưa gửi tới device; CLAIMED có thể đã chạy, quá hạn chỉ cấm bắt đầu mới. Server/Java hết thời gian chờ chỉ hiển thị đang chờ/chưa rõ, không ghi final UNKNOWN thay một device result chưa tới. UNKNOWN final chỉ do device kết thúc ngân sách xử lý hoặc invalidation mất phiên; khi invalidation, CLAIMED thành UNKNOWN và giữ khóa. Retry fetch CLAIMED cùng boot sau deadline chỉ dùng đối chiếu receipt, không cho bắt đầu thực thi mới.

`rpc_dock_report` không chép đè toàn bộ dock_state từ snapshot: reservation/bill/command/quyền ACTIVE do server sở hữu; snapshot AVAILABLE cũ trong lúc CAP đang PENDING không được giải phóng reservation. Chỉ transition hợp lệ đúng command/allocation/boot/revision mới đổi phân bổ; kết quả UNKNOWN hoặc session LOCKED thắng snapshot AVAILABLE. Snapshot cùng revision có thể lặp cùng dữ liệu vật lý, không có quyền đổi state nghiệp vụ. Event trả phải mang đúng return_event_id đã cấp trong command, không nhận UUID do device tự chế.

### 9.4 Polling và phiên mạng

ESP32 fetch+report khoảng1s/vòng, chỉ một HTTP request in-flight để thứ tự rõ; request timeout5s, backoff1/2/4/8/16/30s+jitter khi lỗi/429, tôn trọng Retry-After. Clock TLS đồng bộ, xác minh root certificate; không setInsecure. Auth refresh trước hết hạn, 401 refresh một lần; mất quyền thì khóa không lặp login dồn. Log không chứa bearer/password/body secret.

Java polling dock1s, owner heartbeat2s; không chặn FX thread. Cloud coi device/owner stale sau10s kể từ server timestamp, chặn lệnh mới; poll báo trạng thái cũ rõ. ESP32 luôn duy trì heartbeat UART500ms và đặt network_fresh theo kết quả fetch; cloud unreachable quá10s thì network_fresh=0, STM32 không bắt đầu CAP mới. Nút gọi cục bộ vẫn được khi OUT đúng allocation và hai MCU còn phiên; không phụ thuộc cloud online. Khi cloud thông báo session đã invalidated thì chuyển LOCKED qua luồng điều khiển, không tự khôi phục bằng network_fresh=1. Mất UART/đổi boot khóa điều khiển cục bộ mới; nút dừng trên thẻ luôn độc lập.

Khi owner heartbeat hết hạn: server chuyển phiên LOCKED, không tự ACTIVE khi Java cũ quay lại; cần manual start_session mới. Khoảng mất mạng ngắn chưa invalidated, không đổi boot/phiên thì đối chiếu receipt cùng ID, không auto replay ngoài TTL. Không dùng durable command cloud để tự hồi phục sau restart.

## 10. Migration an toàn trên Supabase đã có data

Project duy nhất `lotjzhpkjjegffhrqvbw`; đã có đơn/menu/Auth thực. **Người dùng chốt thiết kế không đồng nghĩa cho phép chạy migration hosted hoặc ghi thử đơn.** Agent triển khai có thể viết migration/test local; chỉ apply hosted khi người dùng cho phép riêng sau review.

**Ngoại lệ được người dùng cho phép19/11/2026:** bỏ qua bước backup cho đợt nâng cấp dock này do người dùng lựa chọn. Không có bản sao khôi phục đã xác minh; không bảo đảm khôi phục dữ liệu nếu xảy ra sự cố. Ngoại lệ chỉ bỏ gate backup, không bỏ kiểm drift/schema/quyền, review SQL, transaction hoặc yêu cầu được phép riêng trước apply/provision. Không coi gói Pro là điều kiện bắt buộc, cũng không coi quyền bỏ backup là quyền ghi hosted.

Quy trình bắt buộc:

1. Đọc skill Supabase trước SQL. Đọc migration cũ và schema live **chỉ đọc khi được quyền truy cập**: columns/types/constraints/RLS/grants/RPC signatures/publication/schema migrations. Ghi rõ local source không chứng minh hosted không drift. Không xin secret trong chat; dùng secret store/env cục bộ do người vận hành cung cấp.
2. Không chạy `supabase db reset`, test bootstrap/Auth fixture, fresh migration cũ, DROP/TRUNCATE/CASCADE, xóa/reseed data, sửa sequence mã đơn, đổi role cũ hoặc sửa public-config để trỏ project khác. Không tự dùng `db push --include-all` để sửa lịch sử migration.
3. Viết migration **mới có version lớn hơn version thực tế đã áp dụng**, additive: hai bảng public mới, sequence/helper/RPC dock private mới, grants/RLS/index chỉ object mới. Không ALTER/DML năm bảng nghiệp vụ, không CREATE OR REPLACE RPC cũ. Không IF NOT EXISTS mù quáng che schema trùng tên: gặp object dock có sẵn phải kiểm tương thích hoặc abort.
4. Test trên PostgreSQL local tạm với fixture trước: cài baseline cũ, seed dữ liệu đại diện, lấy snapshot rows/constraint/function/policy/grant/publication/sequence nghiệp vụ, apply migration mới, đối chiếu baseline không đổi; test cài bổ sung vào DB đã có data, không chỉ fresh install.
5. Backup/snapshot đã xác minh là mặc định khuyến nghị; đợt dock này áp dụng ngoại lệ bỏ backup do người dùng cho phép19/11/2026 ở đầu§10. Không khẳng định có backup hoặc bảo đảm phục hồi. Vẫn review SQL và diff object/permissions; transaction với lock_timeout ngắn5s, statement_timeout60s cho migration nhỏ. Không giữ khóa lâu ở giờ đang bán; timeout thì rollback cả transaction, không chạy từng đoạn bỏ lỗi.
6. Khi được duyệt, apply đúng migration một lần bằng migration runner theo lịch sử thực; verify read-only object mới và baseline. Không test payment/kitchen workflow hosted để chứng minh schema mới. Mọi smoke tạo command/Auth/thiết bị là ghi dữ liệu, cần được phép riêng và chỉ dùng đúng dữ liệu đã chỉ định.
7. Provision device Auth user và gán device_user_id là thao tác quản trị **riêng**, không seed mật khẩu/email/UUID cứng vào migration. Init đúng2hàng LOCKED bằng bước quản trị đã duyệt, không tạo dummy bill hoặc sample orders. Không tự đặt device vào app_roles. Tạo account không đồng nghĩa firmware đã đăng nhập/được RLS đúng.
8. Nếu lỗi sau phát hành: khóa dock, giữ bán hàng luồng cũ; sửa bằng migration tiến mới đã review, không drop bảng có receipt/không replay migration cũ. Rollback ứng dụng không đụng data; restore toàn DB có thể mất đơn mới nên không tự restore. Không dọn lệnh cũ tự động trong bản đầu; việc lưu/lọc lệnh không đồng nghĩa log RF lịch sử.

RLS test tối thiểu: anon/kitchen/auth-no-role bị chặn; POS không giả device report; device không tạo lệnh/tăng epoch/gán user; device không đọc tiền/menu hay gọi RPC thanh toán; giả dock/session/boot/revision bị chặn; direct writes bị chặn; idempotency/concurrency không tạo cấp đôi; quyền và dữ liệu năm bảng cũ không thay đổi.

## 11. Firmware triển khai

### STM32

Project người dùng chỉ định `DockRung_v3/DockRung_v3/`, HAL STM32F1/CubeIDE/ARM GCC từ template F103C8; không sửa demo v2. Giữ giới hạn flash64KiB/RAM20KiB theo chip thực, không nâng linker thành128KiB để qua build. HSI có thể thử, clock/timer/UART tính theo cấu hình thật, không giữ nguyên giả định8MHz nếu đổi PLL. TIM4 hai PWM chung50Hz; timebase ms monotonic nonblocking; UART RX ring ISR; RF IRQ chỉ đặt cờ, xử lý hữu hạn ở main loop. Không malloc hoặc delay theo hành trình servo.

Module tối thiểu: app state; UART codec; RF controller/driver; inputs/debounce; servo sequencer; indicators. Không thêm RTOS chỉ để chạy hai thẻ. Servo parameters mỗi khe: rest_us/push_us/hold_ms/retract_ms/settle_ms/exit_timeout_ms. **Người dùng chốt hiệu chuẩn bằng header code từng khe + cờ đã hiệu chuẩn**, không thêm giao thức/công cụ bảo trì điều chỉnh runtime. Chưa hiệu chuẩn thì `NOT_CALIBRATED`, cấm CAP; không chọn một xung bất kỳ rồi gọi là an toàn. Không lưu phân bổ/dedup xuống flash.

### ESP32

Project người dùng chỉ định `ESP32_DockRung/`, PlatformIO board esp32doit-devkit-v1; có thể dùng toolchain Arduino ESP322.0.17/espressif32 6.9.0 như project loa nhưng không copy audio/token SePay hoặc pin loa. **Cập nhật theo người dùng18/11: cấu hình Wi-Fi/API trực tiếp bằng code trước khi build/nạp**, không CLI provisioning, web portal, BLE hoặc màn hình cấu hình Java. Dùng `include/config_local.h` do người vận hành tạo và bị Git ignore; repository chỉ chứa `include/config.example.h` không có bí mật thật. Các trường: WIFI_SSID, WIFI_PASSWORD, SUPABASE_URL, SUPABASE_PUBLISHABLE_KEY, DOCK_DEVICE_EMAIL, DOCK_DEVICE_PASSWORD, DOCK_ID. Build thiếu file/trường bắt buộc phải báo lỗi rõ, không fallback sang credentials mẫu hoặc project khác. API ở đây là Supabase HTTPS/Auth/RPC, không phải SePay; DOCK_ID phải khớp allowlist server.

Task UART độc lập HTTPS để timeout mạng không làm mất event/heartbeat MCU. Queues/buffers cố định theo8, parse JSON hữu hạn: body fetch tối đa8KiB, tối đa4 commands; overflow báo fault và chặn cấp, không cắt bỏ command. Không share mutable buffer giữa task. TLS/refresh không block UART; một network worker giữ thứ tự fetch/report. ESP boot luôn LOCKED, không nạp lại session cũ từ cloud để tiếp tục.

Không triển khai lưu/đọc cấu hình ứng dụng trong NVS; cấu hình từ header lúc build là nguồn duy nhất. Không lưu session/epoch/allocation/receipt xuống flash; access/refresh token Auth chỉ RAM. Không dùng cấu hình Wi-Fi cũ do SDK lưu làm fallback; nếu SDK có persistence thì tắt/không sử dụng cho cấu hình này. Đổi SSID/mật khẩu/API/account cần sửa header local, build và nạp lại; thao tác nạp/reset chỉ khi đã đối soát lần cấp/đơn đang dùng và được phép. Thông tin trong header sẽ nằm trong firmware binary: không coi đây là secret storage an toàn, không log/readback secret, không commit header thật hoặc công khai firmware chứa credentials. Không bao giờ cấu hình service_role/mật khẩu DB/JWT POS trong header. UART0 chỉ nạp/log, không nhận lệnh provisioning hoặc điều khiển servo.

### LED/buzzer

LED per-card: AVAILABLE sáng liên tục, OUT tắt, RESERVED/RETURN_PENDING nháy500/500ms, LOCKED/UNKNOWN nháy100/100ms. Buzzer một tiếng100ms khi cấp/thu hồi được xác nhận hoàn tất; ba tiếng100ms/gap100ms khi thao tác từ chối/cần kiểm tra, không lặp mỗi poll/duplicate và không kêu liên tục mất mạng. Buzzer passive cần PWM carrier đúng linh kiện; đây khác nhịp cảnh báo, không mặc định active. Debounce ban đầu30ms cho nút/công tắc, phải thử nhiễu cơ khí trước nghiệm thu.

## 12. Tích hợp Java

Thêm coordinator dock riêng (đề xuất `vn.pos.dock.DockCoordinator` + model/transport RPC); không nhét state machine vào PaymentCoordinator hoặc serial loa. Reuse SupabaseClient HTTP/Auth/async/error patterns; exported API thay đổi phải tìm references bằng LSP khi khả dụng. Không tạo Auth thứ hai cho POS, không cho Java dùng device credentials.

UI theo dõi đơn thêm card label từ dock_state, nút Cấp thẻ/Gọi/Dừng và vùng hai khe: presence, allocation phase, alarm, network/RF, lý do khóa, thời điểm snapshot. Nút Cấp chỉ khi bếp nhận, bill active chưa giữ thẻ và dock READY/fresh; Gọi sau bếp xong và OUT; Dừng cho OUT khi gọi pending/unknown. Server lặp lại các gate, không tin disabled UI. Có màn hình bắt đầu phiên/đối soát thủ công hai thẻ và đăng ký bằng giữ nút; không nút “bỏ qua lỗi và cấp lại”.

Java chọn vòng nhưng mỗi command chỉ định rõ card; nếu race card bị giữ, hiển thị từ chối, không tự gửi command cho card khác. Cùng click/timeout giữ command_id; không tạo CAP mới khi UNKNOWN. Bảng commands lưu receipt nhưng Java restart không replay để đẩy. Không tự gắn thẻ vào đơn cũ khi đọc lại snapshot lịch sử. Bill label lấy liên kết kỹ thuật, không sửa `Domain.PaymentResult` hoặc thay p_ma_the của request thanh toán đã pending/commit.

Lifecycle: coordinator hoạt động cùng phiên POS, polling1s/heartbeat2s, callback FX thread qua cơ chế sẵn có; dispose/logout hủy scheduled tasks và báo invalidation khi có thể. Java boot mới chỉ xem trạng thái LOCKED/needs manual reconciliation, không chiếm session cũ. Trước logout/restart phải cảnh báo các lần cấp chưa đối soát; không tự gọi thanh toán/đóng phiên SePay để mở dock. Admin menu re-auth không biến thành phiên owner POS mới hoặc chuyển command sang user khác.

Không thay discovery COM TFT/loa: dock không nối trực tiếp USB Java ở nghiệp vụ, không thêm role dock vào UartDiscovery. Không bật/tắt loa/TFT để nhường COM. Supabase dock offline chỉ khóa thao tác dock, không chặn giỏ mới/tiền mặt/chuyển khoản/nhận bếp/hoàn tất hiện có. Thẻ ngoài vẫn có nút dừng và hard cap30s; cảnh báo vận hành trung thực, không giả data.

## 13. Reset/reconnect và các giới hạn phải hiện rõ

- Boot mới của Java/ESP32/STM32 hoặc owner lease hết: khóa session, không tự ACTIVE; start_session thủ công, epoch mới, recovery7.1. Device phát hiện reset/mất UART phải dừng nhận CAP ngay cả khi cloud chưa nhận invalidation. Cloud stale gate chặn khi mất mạng.
- Sau reset cloud có thể vẫn lưu CLAIMED/SUCCEEDED, không được dùng để khẳng định trạng thái vật lý hiện tại hoặc tự AVAILABLE. Snapshot/cảm biến boot không thay đối soát người vận hành.
- Mất mạng ngắn, RAM/boot/lease còn nguyên: retry cùng ID/receipt, không gọi mới; command đã hết TTL không bắt đầu. Đã chạy servo thì kết thúc đúng một chu kỳ và lưu receipt RAM dù HTTP timeout.
- STOP qua cloud không tức thời, có thể trễ/mất mạng. Không hứa từ Java stop được khi Internet mất. Nút PD4 trên thẻ và hard cap độc lập.
- Return pending không mất khi đọc lại công tắc, chỉ mất nếu reset; reset phải đối soát, không tự dựng event từ LOW.
- CRC/RF ID/UID là kiểm lỗi/định tuyến, không xác thực mật mã; cơ khí vẫn có hạn chế đứt dây/sai khe/servo không feedback. Không exactly-once/durable recovery qua reset, dù cloud có command rows.

## 14. Trình tự triển khai và bằng chứng bắt buộc

1. Đọc file này →06 →07 RF v3 → migration baseline → source core thẻ. Kiểm repo đang có phần triển khai mới chưa; không ghi đè thay đổi người dùng.
2. Viết migration bổ sung và contract RPC/test local trên baseline có data; không apply hosted. Chốt một bộ envelope/type/code dùng chung firmware/Java, không hai version ngầm.
3. Xây core STM32/UART/RF dùng host harness và thẻ core thật: CAP đúng/mất cảm biến, BIND fail, duplicate, STOP supersede CALL, return+ACK mất, boot/recovery, wrap/timeouts. Build target đúng pin/timer, không nạp tự động.
4. ESP32 build + HTTPS/Auth/UART fixture: fragmented frame, CRC chuẩn độc lập, malformed/overflow, 401/429, bounded polling/report, boot change, no secret logs. Kiểm network timeout không chặn UART/STOP.
5. Java implement UI/coordinator; tests cụ thể cho consumer-visible race/dedup/unknown, HTTP fixture và UART mô phỏng end-to-end. Chạy UI thật với fixture hiển thị rõ là mô phỏng, không gọi hosted.
6. Chạy local tích hợp Java→RPC→ESP/UART→STM/RF→core thẻ hoặc harness; test report/returnACK và session reset. Không coi echo wiring hoặc chỉ source regex là bằng chứng hành vi.
7. Review SQL/backup và xin phép hosted apply riêng theo10; provision Auth riêng. Thử phần cứng chỉ khi người dùng cho phép: hiệu chuẩn servo, đo nguồn/PD3/PWM/debounce/RF hai thẻ, cắm/rút/reset theo tình huống an toàn, không dùng đơn đang có tiền chưa đối chiếu làm test.
8. Ghi kết quả riêng: build, local DB/RLS, host/harness, UI fixture, hosted migration read-only, RF/cơ khí thực và quan sát người dùng. Chưa chạy thì ghi CHƯA KIỂM CHỨNG, không ghi PASS hoặc nghiệm thu cả hệ thống.

Tiêu chí cốt lõi: không đẩy sai thẻ/đẩy lặp; không cấp khi BIND chưa xác định; một card/bill; không free vì hết rung/LOW lúc boot; không mất return do ACK thất lạc; không áp reply/snapshot cũ vào allocation mới; reset không replay; device không có quyền nghiệp vụ; năm bảng và RPC cũ/dữ liệu thanh toán không đổi.

## 15. Prompt giao việc cho AI agent

> Triển khai dock theo `doc/14_Dac_Ta_Trien_Khai_Dock_STM32_ESP32_Java.md` đã được người dùng duyệt18/11/2026. Đọc nguồn chuẩn chân06/RF v3 ở07/core thẻ, không dùng pinout/payload demo v2. Tạo firmware STM32/ESP32 dock riêng và tích hợp Java; không sửa Android/loa/TFT/ghép tiền/payment RPC. STM32 sở hữu sequence RF; BIND trước servo; chỉ một servo; trả cảm biến+RELEASE+cloud ACK+STM READY mới tái cấp. HTTPS polling/Auth device riêng không role POS/service_role. Viết migration additive hai bảng kỹ thuật+RPC/epoch mới, không chạy fresh migration cũ, không ALTER/DML năm bảng nghiệp vụ hoặc apply hosted trong quyền viết code. Database đã có data: kiểm drift/backup/review/quyền apply riêng; không fixture/test nghiệp vụ lên cloud. Boot/lease mất phải khóa và đối soát, không durable recovery. Hoàn thành từng lớp bằng chứng thật, không lấy build/native thay physical PASS. Không nạp/reset thiết bị hoặc thao tác tiền khi chưa được phép. Chi tiết wire/RPC/ACK/TTL/return/recovery/verification theo file14, không tự cắt phạm vi hoặc làm fake fallback.

## 16. Chi tiết đã được người dùng chốt khi bắt đầu triển khai

- Buzzer dock PA8 active, HIGH bật/LOW tắt; không phải buzzer passive.
- Hiệu chuẩn servo qua header code từng khe và cờ đã hiệu chuẩn. PUSH chỉ đổi xung sang vị trí đẩy rồi chuyển HOLD ngay; `hold_ms` bao gồm thời gian di chuyển và giữ. Không thêm `push_ms`, không tự chèn20ms di chuyển. RETRACT/SETTLE theo thông số đã đo.
- UART: command không ACK sau300ms×tối đa3 lần hoặc không RESULT cuối sau30giây → khóa/invalidate phiên, yêu cầu đối soát. Không mở vòng retry thực thi mới, không tự đẩy lại hoặc báo chắc chắn thao tác chưa chạy. Servo đã bắt đầu vẫn kết thúc một chu kỳ hữu hạn. Timeout RESULT là cấu hình code ESP32 mặc định30000ms, phải lớn hơn tổng thời gian chu kỳ servo thực đã hiệu chuẩn.
- Người dùng cho phép chuẩn hóa tên/biểu diễn JSON RPC theo các trường/ngữ nghĩa đã chốt; không cho tự thay nghiệp vụ, phần cứng hoặc quyền dữ liệu.

### 16.1 Envelope JSON chung

POST `/rest/v1/rpc/rpc_dock_*`, body `{"p_request":{"v":1,...}}`; response `{"v":1,"code":"...","server_time":"UTC ISO8601",...}`. UUID canonical string, uint32 JSON integer, `command_order` chuỗi số thập phân. NULL là JSON null, không chuỗi rỗng. Các enum dùng đúng tên chữ hoa trong §6/§9; reject field lạ/kiểu sai. Code chung `LOCKED` có thể trả từ mọi RPC phát hiện lease/session mất hiệu lực: commit khóa trước khi trả, caller không coi là thành công. Sai quyền/input vẫn trả lỗi SQLSTATE theo§9.

Các trường JSON tối thiểu dùng chung:

| RPC | Các field trong p_request ngoài v |
|---|---|
| start_session | request_id,java_boot_id,dock_id,acknowledged_manual_check,expected_cards |
| prepare_card | session_id,java_boot_id,card_id,request_id |
| activate | session_id,java_boot_id |
| create_command | command_id,session_id,java_boot_id,card_id,bill_id,op; allocation chỉ với GOI/DUNG |
| owner_heartbeat | session_id,java_boot_id |
| invalidate POS | session_id,java_boot_id,reason |
| invalidate device | session_id,esp_boot_id,stm_boot_id,reason |
| attach_device | session_id,esp_boot_id,stm_boot_id |
| fetch | session_id,esp_boot_id,stm_boot_id; session/stm NULL chỉ khám phá chuẩn bị, không claim lệnh |
| report | session_id,esp_boot_id,stm_boot_id,results,snapshot,return_events,recovery_results |

`expected_cards` đúng2record `{card_id,bill_id,allocation,state_revision,session_id}` lấy từ snapshot gần nhất. start_session dùng request_id làm session_id và lưu receipt/payload để idempotent, không tạo epoch mới vì retry.

fetch trả `dock_id,session_id,epoch,allocation_counters:[n1,n2],commands,recovery,return_acks` cùng envelope. Mỗi command chỉ gồm `command_id,command_order,card_id,op,epoch,allocation,return_event_id,remaining_ms`, không món/tiền/bill detail. `remaining_ms=0` của CLAIMED chỉ phục vụ đối chiếu receipt, không bắt đầu thực thi. Bootstrap fetch không phiên không được claim command; ACTIVE sai boot thì khóa, không attach ngầm.

Recovery record `{request_id,action,card_id,allocation}`: action ENROLL dùng request_id của prepare, card1/2; COMMIT_READY dùng session_id làm request_id ổn định, card0/allocation0. CONFIG/heartbeat dùng message UUID riêng; không lẫn receipt các loại message.

report luôn có các array (rỗng khi không có) và snapshot null hoặc object. `results` tối đa4 record `{command_id,card_id,allocation,result_code,reason,state_revision}`. `snapshot` là `{state_revision,cards:[...]}`, đúng2card, mỗi card có `card_id,allocation,phase,present,servo,alarm,rf_link,rf_watermark,fault`. `return_events` tối đa2 record `{event_id,card_id,allocation,release_confirmed,state_revision}`. `recovery_results` tối đa2 record `{request_id,action,card_id,allocation,result_code,reason,state_revision}`.

report trả `return_acks,results_ack,recovery_ack`; hai array ACK cuối chứa ID receipt đã ghi nhận, không chứng minh thực thi thành công. return_ack record `{event_id,card_id,allocation,code}` với DA_GHI_NHAN/TU_CHOI, fetch replay cùng dạng. Sự kiện cũ hơn receipt gần nhất trả TU_CHOI, không có tác dụng như ngữ nghĩa STALE. Không tự sinh ACK cloud tại ESP32.

Các field nội bộ receipt trên hai hàng dock_state (`start_request_payload/start_receipt/physical_snapshot/prepare_result_payload/commit_result_payload`) được dùng để giữ canonical input, kết quả bất biến và so cùng revision; không chứa bí mật, không tạo bảng thứ ba. Đây là cách biểu diễn triển khai, không recovery engine hoặc thay schema nghiệp vụ.

## 17. Nhật ký triển khai local18/11/2026

Các kết quả dưới đây là kiểm tra mới trong lượt triển khai, không lấy proof thanh toán cũ làm proof dock:

- Java: `mvn -Dtest=DockCoordinatorTest test` BUILD SUCCESS,7tests/0failures/0errors. Các trường hợp gồm ID ổn định khi timeout, không cấp lại UNKNOWN, snapshot không phát lệnh, đổi boot/mất lease/tài khoản cần đối soát, CAS hai thẻ và LOCKED không thành công.
- JavaFX: đã mở **PosWindow thật**, đăng nhập qua HTTPS fixture local rồi bấm luồng đối soát/start→đăng ký1/2→activate→CAP→GOI→DUNG; PASS,14lượt đọc snapshot. Đã quan sát screenshot1920×1017; nút/receipt hiện trên màn hình Đơn phục vụ. Đây là UI+HTTP fixture, không server Supabase thật hoặc servo/RF; backend fixture cố ý trả503 cho Realtime và không có COM/native board.
- Lần đầu harness UI bị lỗi do gọi modal trong animation callback; đã sửa callback của **harness tạm**, không sửa product để né lỗi. Lượt sau PASS. Harness/certificate thử đã xóa; không chứa mật khẩu/API thật.
- Supabase local: migration bổ sung `MayPos/supabase/migrations/202611180001_dock_control.sql`, provisioning quản trị riêng `MayPos/supabase/provision_dock.sql`, runner `node MayPos/supabase/tests/dock-smoke.mjs` → **PASS148assertion**. Kiểm nâng cấp trên baseline có dữ liệu, RLS/quyền, race CAP/claim/expiry, receipt, boot/lease, return ACK và snapshot. Đối chiếu đầy đủ rows/catalog/ACL/policy/RPC/sequence/publication của năm bảng cũ không đổi sau migration và thao tác dock.
- Kiểm SQL ban đầu phát hiện lỗi harness chuyển sequence trực tiếp thành composite JSON; sửa lấy từng trường. Tiếp theo phát hiện timestamp owner_seen_at dùng clock_timestamp từng hàng khiến hai khe không đồng nhất; production migration và fixture lease đã sửa dùng statement_timestamp chung cho cùng statement. Runner cuối PASS; không nới assertion hay quyền để qua kiểm tra.
- STM32: ARM GCC/CubeIDE build **Release và Debug thành công**, có ELF/HEX/BIN dưới `DockRung_v3/DockRung_v3/build/<Configuration>/`. Native core/parser đã chạy với **hai core thẻ thật `TheRung_v3/card_core.h`** biên dịch riêng ID1/2: PASS; GPIO/RF timing/motor vật lý không được mô phỏng tập lệnh hoặc đo board.
- ESP32: PlatformIO espressif32@6.9.0/Arduino2.0.17/ArduinoJson6.21.5 build thành công. Chỉ dùng header compile fixture riêng trong thư mục tạm, endpoint `https://example.invalid` và credentials giả không thể dùng thực tế; không tạo config_local.h production và không kết nối mạng/API thật. Lượt triển khai bị gián đoạn trước cleanup; ELF/BIN fixture còn sót đã được xác định và xóa ở lượt phục hồi§18, không được dùng để nạp.
- Native ESP bridge/wire: PASS với `-UNDEBUG -Wall -Wextra -Werror`; các ca deadline bất biến, ACK/receipt, STOP, reset/recovery và timeout. Zig phát cảnh báo libunwind Windows từ thư viện toolchain trong lần cache đầu; không gọi đây là build hoàn toàn không warning.
- Cross-firmware smoke tạm: **ESP Bridge + UART codec thật → parser/core STM32 thật → hai core thẻ RF v3 thật**, qua ENROLL/COMMIT_READY/CAP/CALL/STOP/RELEASE/RETURN_ACK: PASS, đúng1 lần đẩy mô phỏng, chỉ thẻ1 cảnh báo,21giao dịch RF mô phỏng. GPIO/servo và ACK cloud là fixture, không Supabase HTTPS hoặc radio vật lý; kiểm RPC/database riêng bằng runner148assertion ở trên.
- Smoke liên thông phát hiện lỗi CAP đầu tiên có thể đến STM32 trước heartbeat network_fresh=1 sau ACTIVE. Đã sửa ESP phát heartbeat ngay khi giá trị network_fresh thay đổi **trước dispatch command**, thêm regression `freshNetworkPrecedesFirstCap`; native/target/cross smoke sau sửa PASS. Không thêm delay giả hoặc nới gate STM32 để né lỗi.
- Build đầu phát hiện quá DRAM tĩnh ESP32; đã dùng **một arena JSON heap16384byte cấp một lần/tái sử dụng** giữa pha serialize request và parse response, giữ nguyên cap body8KiB, queue và thời hạn. Không tăng linker RAM/flash hay giảm giới hạn kiểm tra. PowerShell runner STM32 đã sửa đọc ExitCode qua process .NET trực tiếp; native bắt buộc `-UNDEBUG` để assertion thực sự chạy.
- Không apply hosted, không tạo Auth user, không chạy giao dịch tiền, không nạp/reset/mở COM board. Không có số đo tầm RF/nguồn/PWM/latency/heap-stack tối thiểu runtime. Build/native/local DB/UI không thay nghiệm thu phần cứng.

| Image cuối | Flash linker/image (byte) | RAM linker tĩnh hoặc vùng reserve (byte) |
|---|---:|---:|
| STM32 Release | 12624 / 65536 | 10552 / 20480 |
| STM32 Debug | 15724 / 65536 | 10552 / 20480 |
| ESP32 compile fixture | 953781 / 1310720 | 109012 / 327680 |

RAM STM32 gồm reserve heap/stack linker, không phải stack runtime đo được; ESP32 không gồm arena JSON heap16384byte và heap TLS runtime.

### 17.1 Tiếp nhận và cấu hình trước thử board

1. STM32: đo từng khe rồi điền `dock_servo_config[2]` trong `Core/Inc/dock_servo_config.h`; chỉ đặt calibrated=true khi có thông số thật. Mặc định false/zero, CAP bị từ chối NOT_CALIBRATED; ENROLL không tạo PWM vẫn thực hiện được.
2. ESP32: tự tạo `include/config_local.h` từ `config.example.h`, điền Wi-Fi/Supabase public key/tài khoản Auth dock riêng; không commit hoặc gửi secret vào chat. Build production thiếu/empty config phải lỗi, không dùng fixture để nạp.
3. Lệnh STM32: `powershell -NoProfile -ExecutionPolicy Bypass -File DockRung_v3/DockRung_v3/build.ps1 -Configuration Release` (hoặc Debug); thêm `-NativeTest` dùng clang/GCC hoặc Python+ziglang đã cài, không nạp.
4. Lệnh ESP32: `pio run -d ESP32_DockRung -e esp32doit-devkit-v1` sau khi có config thật. Native bridge: C++17, include `ESP32_DockRung/include`, compile `src/dock_bridge.cpp` cùng `test/bridge_wire_test.cpp`, **thêm -UNDEBUG**, chạy executable local.
5. Java: trong `MayPos/java-pos`, `mvn -Dtest=DockCoordinatorTest test`; chạy app theo launcher hiện có sau khi schema/device được provision hợp lệ. Chưa schema thì dock offline/khóa, bán hàng cũ không bị chặn.
6. SQL: review migration mới và provisioning riêng theo§10; kiểm drift/lịch sử và xin phép apply hosted riêng. Backup áp dụng ngoại lệ người dùng19/11 tại§10, không tự ghi nhận có bản sao. Không chạy baseline fresh migration hoặc runner fixture trên hosted. Các bước vật lý/cấu hình này là điều kiện vận hành, không tính là đã thử trong lượt code.

## 18. Kiểm tra phục hồi sau gián đoạn — 18/11/2026, 23:38–23:42

Theo yêu cầu người dùng: đối chiếu tài liệu/source/artifact, build app và debug local để xác định đang triển khai tới đâu. Không khởi tạo lại hoặc ghi đè các project; không sửa nghiệp vụ mới.

**Kết luận:** cả bốn khối đã có source triển khai; phần còn dở ở lượt trước là cleanup và bàn giao, không phải đang viết dở firmware/Java. Cấu hình vận hành và kiểm chứng phần cứng/hosted vẫn chưa thực hiện.

- Java: chạy mới `mvn --batch-mode -Dtest=DockCoordinatorTest package` → **BUILD SUCCESS**,7tests/0failures/0errors; sinh `MayPos/java-pos/target/java-pos-1.0.0.jar`. Đây là JAR Maven thông thường, chưa installer/JRE bundled.
- Debug UI mới: mở PosWindow thật với Auth/HTTPS fixture chỉ localhost và backend UART không có cổng. Bấm đăng nhập→đối soát CAS/start→đăng ký1/2→activate→CAP→GOI→DUNG, ghi trace RPC và kiểm đúng ba lệnh,13lượt đọc state → PASS; đóng app có invalidate. Đã quan sát screenshot1920×1017. Realtime fixture cố ý503, không proof hosted; không mở native COM hoặc tương tác đơn thật.
- Native firmware mới: chạy lại bộ core STM32 và hai core thẻ thật, bộ ESP wire/bridge và cross-firmware smoke → đều PASS;21giao dịch RF mô phỏng,1lần đẩy mô phỏng, chỉ đúng thẻ cảnh báo. Không build lại target STM32/ESP32 trong lượt phục hồi; ELF/HEX/BIN STM32 Debug/Release và log linker từ§17 vẫn còn, khớp số liệu đã ghi nhận.
- SQL: source migration additive/provisioning/test vẫn có; PASS148assertion là kết quả đã ghi nhận ở§17, **không chạy lại SQL hoặc truy cập Supabase trong lượt này**. Chưa kiểm lịch sử migration/schema drift/backup live; chưa apply hosted.
- Phát hiện artifact ESP32 vẫn tham chiếu header `dock_verify_rnxov5_j/config_local.h` trong dependency file: xác nhận đây là compile fixture còn sót, không cấu hình production. Đã xóa đúng `firmware.bin`/`firmware.elf` fixture và harness/header/object/executable thử của lượt trước; không xóa source hoặc artifact STM32. Harness/certificate/class thử UI mới cũng đã dọn sau PASS; ảnh quan sát giữ ngoài repository.

### 18.1 Điều kiện để chuyển sang vận hành thật

1. Điền Wi-Fi/Supabase/device Auth trong header local ESP32, không commit/không gửi secret vào chat; production thiếu file hiện sẽ lỗi compile đúng thiết kế.
2. Đo và nhập thông số servo từng khe. `dock_servo_config` hiện calibrated=false/zero, chủ động cấm CAP thay vì đoán hành trình.
3. Review SQL, kiểm drift/lịch sử và được người dùng cho phép riêng trước apply/provision trên hosted có data; gate backup được bỏ cho đợt dock theo ngoại lệ19/11 tại§10.
4. Chỉ nạp/đo nguồn/PWM/debounce/RF/cơ khí và thử chu kỳ vật lý khi được cho phép. Không gọi các điều kiện vận hành này là code bị thiếu, cũng không gọi local PASS là nghiệm thu board.

## 19. Debug phiên chuẩn bị thực tế và sửa allocation/baseline — 19/11/2026

### 19.1 Bằng chứng người dùng cung cấp

- Người dùng tự apply migration dock qua SQL Editor sau khi cho phép riêng; xác nhận hai bảng rỗng, RLS2, RPC9 và epoch sequence tồn tại. Sau đó tự tạo Auth device riêng và provision đúng hai dòng DOCK_01/card1,2/cùng device_user_id, LOCKED, bill NULL. Đây là bằng chứng người dùng, agent không truy cập/ghi hosted để chạy lại.
- Người dùng báo đã nạp STM32/ESP32/thẻ; trạng thái mới nhất chỉ thẻ1 hoàn thiện để thử. Không coi thẻ2 đã sẵn sàng. Đã từng có snapshot thực đi STM32→ESP32→cloud→Java; receipt ENROLL có TU_CHOI/NO_CARD, physical allocation0/ABSENT. Không được suy receipt này thành BIND/RF đã chạy hoặc tự giả PRESENT.
- Phiên9 có esp/stm identity đã attach, state_revision0, last_seen_atNULL, sau đó LOCKED/CONFLICT; prepare1UNKNOWN/payloadNULL. updated_at chỉ sau owner_seen_at khoảng1,2s, không phải bằng chứng OWNER_EXPIRED. Snapshot NULL có thể do report bị từ chối trước commit, không chỉ do thiết bị chưa gửi.

### 19.2 Hai lỗi source và bản sửa không đổi hosted SQL

1. STM32 CONFIG epoch mới giữ allocation logic của epoch cũ trong snapshot, trong khi cloud reset allocation/counter về0. Probe offline trước sửa: epoch10 allocation1/1 → SESSION_LOCK → CONFIG epoch11 counters0/0 → snapshot vẫn1/1, không phát PWM. Snapshot này vi phạm guard DOCK_SNAPSHOT_UNALLOCATED. Đã reset **allocation logic về0** khi CONFIG được chấp nhận; giữ counters đúng payload và RF identity cũ để recovery khám phá/RELEASE đúng phiên cũ.
2. Java trước đây cho prepare ngay sau start/attach, khi cloud chưa commit snapshot đầu phiên. prepare cấp allocation1; snapshot vật lý0 với previous snapshotNULL bị guard DOCK_SNAPSHOT_ALLOCATION từ chối. ESP gom lỗi hợp đồng/HTTP4xx thành CONFLICT rồi invalidate. Đã chặn tại DockCoordinator.prepare **trước khi tạo request ID/reservation**: phải có snapshot fresh thuộc đúng owned session/java boot, PREPARING, hai device boot IDs; riêng khe đích phải PRESENT/servoIDLE. Không yêu cầu RF UP trước ENROLL và không yêu cầu khe2 có thẻ để đăng ký khe1.

Đợi snapshot là prerequisite, không tự ENROLL khi snapshot tới; người vận hành phải giữ PD4 và bấm lại. Không giả allocation trong report, không xóa dòng thẻ2, không bỏ gate hai thẻ READY trước ACTIVE. RPC/backend vẫn giữ nguyên: caller mới trong tương lai cũng phải giữ thứ tự baseline→prepare; muốn mở hợp đồng prepare trước baseline phải review và xin phép bản sửa DB riêng. Không sửa/reapply migration đã chạy trên hosted để né lỗi.

Hai đường lỗi trên đã xác định từ source; lỗi giữ allocation đã có probe offline. **Chưa có HTTP error response của phiên9 để khẳng định chính xác phiên đó đi nhánh nào.** Không gọi bản sửa local là nghiệm thu board/RF hoặc đã sửa trực tiếp database.

### 19.3 Kiểm chứng và tiếp tục thử

- STM32 native core + hai core thẻ thật: PASS, có regression đổi epoch không reset MCU, kiểm snapshot allocation0, giữ RF identity cũ và đăng ký lại bằng PD4 không tạo PWM. Lượt regression đầu fixture chưa giữ lại PD4 nên bị từ chối đúng quy tắc; đã sửa đầu vào fixture giữ nút theo tài liệu, không nới assertion hoặc code BIND.
- STM32 Release build mới PASS: FLASH12628/65536B, RAM linker10552/20480B. Image mới tại `DockRung_v3/DockRung_v3/build/Release/DockRung_v3.hex` (cùng ELF/BIN). Không build Debug trong lượt sửa này; không dùng Debug cũ thay image mới.
- Java `mvn --batch-mode -Dtest=DockCoordinatorTest package`: BUILD SUCCESS, **8tests/0failures/0errors**. Regression chặn ENROLL khi snapshot chưa có/cũ hoặc khe đích ABSENT; sau baseline fresh cho đăng ký thẻ1 khi khe2 ABSENT, retry giữ nguyên request.
- Đã render vùng Đơn đang phục vụ/dock của PosWindow thật bằng fixture local với backend COM mô phỏng rỗng và URL loopback đóng; quan sát thông báo chưa gửi đăng ký khi thiếu baseline, xác nhận0 ENROLL RPC. Đây là kiểm surface/coordinator, không đăng nhập Auth production, không full HTTP end-to-end, không COM/hosted/RF. JavaFX có warning classpath unnamed module; không ghi là runtime không warning.
- Không thay source ESP32/thẻ hoặc SQL, không chạy lại DB smoke, không flash/reset thiết bị. Chỉ cần người dùng nạp lại image STM32 Release và mở Java source/build mới sau khi an toàn thanh toán. Bắt đầu phiên thủ công, **đợi snapshot mới không NULL**, giữ khe1 PRESENT và PD4 rồi đăng ký1. Chưa kích hoạt hai thẻ hoặc CAP khi thiếu thẻ2/calibration. Nếu lỗi còn, giữ nguyên phiên và lấy lý do/HTTP lỗi cụ thể, không lặp tăng epoch để thử mù.

## 20. Log ESP32 để khoanh vùng snapshot vẫn NULL — 19/11/2026

Sau bản sửa§19, người dùng gửi ảnh Java vẫn có hai khe LOCKED/UNKNOWN, allocation0, prepareNONE, snapshotNULL. Chưa có bằng chứng xác định bước bắt tay/report hiện tại bị dừng ở đâu; không suy lỗi RF/cảm biến từ ảnh này và không coi bản sửa local trước đó là đã giải quyết toàn bộ board thật.

- Thêm log chỉ trên USB/UART0 ở115200: marker boot `[dock] diagnostics=1`, thay đổi Wi-Fi status, clock ready, Auth ready, fetch epoch/phase, attach cloud accepted và thay đổi view `attach_needed/snapshot/invalidate/reason`. `phase` cloud0LOCKED/1PREPARING/2ACTIVE; `snapshot=1` là ESP đã giữ snapshot UART, **không tự chứng minh cloud đã commit**. Không log mỗi heartbeat/snapshot revision và không thêm log vào UART2 nhị phân.
- HTTP lỗi ghi đường dẫn cố định, status và identifier đã lọc; lỗi envelope/schema/ACK có nhãn theo RPC. Không in URL cấu hình, SSID, email, password, API key, JWT, headers hoặc raw response/body. `dock_diagnostics.h` chỉ cho SQLSTATE/PostgREST identifier có giới hạn và token lỗi DOCK_ chữ hoa/số/underscore; thông báo tự do, field suffix hoặc dữ liệu không phù hợp thành REDACTED. Không bật debug HTTP/TLS verbose.
- Dùng lại arena JSON có sẵn để đọc identifier ở response lỗi; không thêm arena hoặc đổi retry/deadline/quyền/luồng kinh doanh. Không đổi SQL, STM32, thẻ hoặc Java trong lượt thêm log này.
- PlatformIO target build mới SUCCESS: FLASH955473/1310720B, RAM tĩnh109012/327680B; chưa nạp/reset/mở COM qua công cụ agent.
- Native `diagnostics_test.cpp` chạy với assertion bật và `-Wall -Wextra -Werror`: PASS cho mã lỗi hợp lệ, redaction null/email/key/bearer/newline/field suffix và chuỗi quá dài. Đã quan sát executable in mẫu DOCK_SNAPSHOT_ALLOCATION và mẫu Auth bị REDACTED; đây là kiểm format/filter local, **không phải log HTTP thực từ board**.
- Lấy bằng chứng tiếp: bảo đảm không có thanh toán chưa đối soát, đóng Java, người dùng Upload ESP32 mới, mở Serial Monitor115200 và giữ monitor mở; thao tác mở cổng/nạp có thể reset ESP và làm phiên cũ mất hiệu lực. Sau đó mở Java, đối soát/bắt đầu đúng một phiên thủ công, chưa ENROLL; gửi log từ boot tới khoảng20s sau start. Monitor giữ cổng dock giúp tránh Java discovery probe/reset USB dock trong lượt thử; không tắt loa/TFT hoặc đổi COM của chúng. Không gửi config_local.h, không sửa dữ liệu/ép READY và không tạo phiên liên tục để thử mù.
