# Dock/thẻ rung — cấu hình phần cứng hai thẻ

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Giao tiếp](07_Giao_Tiep_He_Thong.md) · [Bản ghi Supabase](../MayPos/doc/07_Dinh_Huong_Supabase_ServerPos.md)

**Hợp đồng hiện hành chốt19/11/2026:** [15 — Dock đơn giản](15_Dac_Ta_Dock_Don_Gian.md) là chuẩn hành vi; source/build/local proof tại15 §11, **chưa hosted apply/nạp/nghiệm thu phần cứng bản mới**. File này giữ chuẩn chân/điện/cơ khí. Giữ Cấp bằng servo, Gọi và Dừng; ESP32 chuyển Supabase↔UART, STM32 quản lý hai STM8 ID cố định1/2 độc lập, không pairing/BIND/RELEASE/epoch/allocation hoặc gate hai thẻ READY.

Baseline: năm bảng nghiệp vụ và `private.app_roles` có dữ liệu phải bảo toàn. Hai bảng dock cũ, epoch sequence và chín RPC cũ đã apply/provision; người dùng đã thử một thẻ, chưa nghiệm thu. [14](14_Dac_Ta_Trien_Khai_Dock_STM32_ESP32_Java.md) chỉ là lịch sử thiết kế/source/proof cũ, không phải hợp đồng cần tương thích. Bản mới chọn hai bảng kỹ thuật simple mới, giữ dữ liệu legacy; chốt tài liệu không cấp quyền apply hosted/nạp board.

ESP32 dock riêng ESP32 loa chuyển khoản; giữ nguyên [08](08_Loa_Chuyen_Khoan.md), UART loa revision2/SePay v1, TFT binary1 và discovery. Không dùng NVS/phiên loa để suy recovery dock. Source `TheRung_v3/`, `DockRung_v3/DockRung_v3/`, `ESP32_DockRung/` hiện thuộc bản cũ, phải thay đồng bộ RFv4/UARTv2 theo15; proof cũ không chứng minh bản mới đã chạy.

## 8. Cấu hình phần cứng đã chốt

### 8.1 Thành phần và phân công

- STM32F103C8T6: đọc bốn input cơ khí, điều khiển hai LED, một buzzer và hai servo; giao tiếp một nRF24L01+ để gọi/dừng và nhận phản hồi của hai thẻ.
- Hai nút nhấn riêng là **nút gọi thẻ 1/thẻ 2**, không phải nút xác nhận trả.
- Hai công tắc hành trình riêng: thẻ trượt vào khe sẽ đè công tắc; công tắc xác nhận hiện diện/trả theo điều kiện ở §10.2.
- Hai servo đẩy thẻ khỏi hai khe; mỗi servo một dây điều khiển PWM.
- ESP32 dock nhận lệnh đẩy thẻ từ Supabase rồi chuyển UART tới STM32; không dùng UART nạp code cho đường nội bộ này.
- Người dùng tự thiết kế nguồn phù hợp; không chọn sạc trong dock, RFID/NFC hoặc đo pin/motor.

### 8.2 Bảng chân STM32

Tên dưới đây là tên GPIO, không phải số chân vật lý trên vỏ LQFP48. Dùng SPI1, USART1 và timer mặc định, không cần remap.

| Khối | Tín hiệu | GPIO STM32 | Cấu hình |
|---|---|---|---|
| nRF24L01+ | SCK | PA5 | SPI1_SCK |
| nRF24L01+ | MISO | PA6 | SPI1_MISO |
| nRF24L01+ | MOSI | PA7 | SPI1_MOSI |
| nRF24L01+ | CSN | PA4 | Output push-pull, mặc định HIGH |
| nRF24L01+ | CE | PB0 | Output push-pull, mặc định LOW |
| nRF24L01+ | IRQ | PB1 | Input EXTI1, cạnh xuống |
| Nút gọi thẻ 1 | CALL1 | PA0 | Input pull-up, nhấn nối GND |
| Nút gọi thẻ 2 | CALL2 | PA1 | Input pull-up, nhấn nối GND |
| Công tắc khe 1 | PRESENT1 | PB10 | Input pull-up, có thẻ LOW; EXTI10 nếu dùng ngắt |
| Công tắc khe 2 | PRESENT2 | PB11 | Input pull-up, có thẻ LOW; EXTI11 nếu dùng ngắt |
| LED thẻ 1 | LED1 | PB12 | Output push-pull, điện trở hạn dòng riêng |
| LED thẻ 2 | LED2 | PB13 | Output push-pull, điện trở hạn dòng riêng |
| Buzzer active | BUZZER | PA8 | GPIO HIGH bật/LOW tắt qua transistor; reset OFF |
| Servo khe 1 | SERVO1 | PB6 | PWM TIM4_CH1 |
| Servo khe 2 | SERVO2 | PB7 | PWM TIM4_CH2 |
| UART tới ESP32 | TX | PA9 | USART1_TX |
| UART từ ESP32 | RX | PA10 | USART1_RX |
| Nạp/debug | SWDIO | PA13 | Giữ riêng cho ST-Link |
| Nạp/debug | SWCLK | PA14 | Giữ riêng cho ST-Link |
| Reset | NRST | NRST | Header nạp và nút reset |

Hai servo dùng chung chu kỳ TIM4 20ms, độ rộng xung mỗi kênh độc lập. Buzzer active PA8 không cần PWM tạo âm và không chiếm timer servo. PB10/PB11 chung nhóm IRQ EXTI10–15 nhưng đọc và xử lý riêng từng công tắc. Giữ STM32 FLASH64KiB/RAM20KiB, không nâng linker để qua build.

### 8.3 UART nội bộ, tách cổng nạp ESP32

Với ESP32-WROOM-32/DOIT DevKit V1 thường, không PSRAM:

| STM32 | ESP32 dock |
|---|---|
| PA9 / USART1_TX | GPIO16 / UART2_RX |
| PA10 / USART1_RX | GPIO17 / UART2_TX |
| GND | GND |

Logic3,3V, GND chung, 115200baud/8N1, không flow control. Giữ GPIO1/TX0 và GPIO3/RX0 cho USB nạp/log. GPIO16/17 có thể bị PSRAM chiếm trên WROVER; đối chiếu module thật trước PCB, không áp cho mọi dòng ESP32.

UART dock dùng ASCII dòng revision2/CRC theo [07 §12.3](07_Giao_Tiep_He_Thong.md#123-dock-đơn-giản--hợp-đồng-chốt-19112026)/[15 §6](15_Dac_Ta_Dock_Don_Gian.md#6-uart-đơn-giản-v2--không-có-phiên), độc lập USART2 PA2/PA3 TFT và UART0 loa; không dùng framing/phiên của chúng cho dock.

### 8.4 Đấu nối và yêu cầu điện/cơ khí

- Nút gọi/công tắc: COM → GND, NO → input, pull-up ngoài khoảng10kΩ lên3,3V; tác động LOW. Lọc cảm biến ổn định30ms theo15, vẫn phải kiểm chứng chống dội cơ cấu thật. Đấu NO không phân biệt đứt dây với không có thẻ.
- Servo: PB6/PB7 chỉ là tín hiệu. Nguồn theo điện áp và dòng kẹt/stall của servo thực tế, GND chung; không cấp servo từ GPIO hoặc mặc định lấy từ nguồn 3,3 V MCU. Tách đường dòng tải khỏi mass nhỏ của MCU/RF, có tụ đệm gần đầu nối.
- Servo hiện dùng SG90 vị trí180°, không phải servo quay liên tục. Chu kỳ20ms/50Hz, hai độ rộng xung xác định vị trí nghỉ/đẩy; thời gian chỉ chờ di chuyển/giữ/ổn định, không tính góc bằng thời gian quay. Phải đo trên cơ cấu thật, không đoán góc/xung hoặc đặt calibrated=true giả; chưa hiệu chuẩn cấm riêng Cấp khe đó, vẫn Gọi/Dừng/STATUS. Chế độ bảo trì STM32 riêng để đo khe1 bằng PA0/PA1 được người dùng chọn, hướng dẫn tại [15 §18](15_Dac_Ta_Dock_Don_Gian.md#18-hiệu-chuẩn-sg90-vị-trí180-cho-khe1). Trong bản vận hành, reset PWM OFF, không đẩy ngoài ý muốn. Kiểm tra mức tín hiệu3,3V, thêm chuyển mức nếu cần.
- Buzzer **active HIGH bật/LOW tắt** qua NPN/MOSFET và điện trở phù hợp, reset OFF; không chọn lại passive/PWM tạo âm. Bảo vệ tải theo còi thực tế, không mặc định mọi piezo cần diode dập xung.
- LED có điện trở hạn dòng riêng; dòng báo thông thường khoảng2–5mA là định hướng thiết kế. Trong bản vận hành: PB12/PB13 sáng khi khe tương ứng PRESENT ổn định, tắt khi ABSENT/chưa biết, không là xác nhận bill/calibration/pairing. Image bảo trì mode1 dùng PB12 báo PWM đang bật. Mode2 đo DC đã gỡ sau khi người dùng khắc phục phần cứng; cali hiện hành bước100µs tại15 §18.3/18.10, không dùng image đo DC lịch sử. Buzzer và nhịp nonblocking theo15 §4; không báo lỗi lặp vì poll/duplicate/thẻ2 vắng.
- STM32: 100 nF sát từng cặp nguồn và tụ tổng gần MCU; đấu đủ VDD/VSS, VDDA/VSSA, VBAT theo cấu hình không pin backup. BOOT0 kéo xuống, PB2/BOOT1 có trạng thái xác định; header SWD gồm PA13/PA14/NRST/GND/Vref 3,3 V. HSI có thể dùng khi thử; HSE 8 MHz là lựa chọn khuyến nghị, chưa là linh kiện bắt buộc đã chốt.
- nRF24L01+: VCC 3,3 V, không cấp 5 V; bố trí 100 nF và khoảng 10 µF sát đầu nguồn module. Pull-down CE, pull-up CSN để reset an toàn; SPI ngắn, anten tránh đồng/kim loại/dây tải và tránh đặt sát anten ESP32.
- Đầu nối nên phân cực, ghi rõ khe/thẻ 1–2; đánh số cố định vì công tắc không nhận diện danh tính thẻ.

Nguồn tham chiếu thiết kế: [ST STM32F103x8/xB](https://www.st.com/resource/en/datasheet/stm32f103c8.pdf), [Nordic nRF24L01+](https://devzone.nordicsemi.com/cfs-file/__key/communityserver-discussions-components-files/4/nRF24L01P_5F00_PS_5F00_v1.0.pdf). Tham chiếu linh kiện không thay bằng chứng đo/kiểm chứng trên board.

### 8.5 Phần cứng thẻ con — chốt 18/11/2026

Áp dụng cho cả hai thẻ; không nhầm với bảng chân STM32 dock tại §8.2.

| Thành phần/tín hiệu | Chân STM8S103F3P6 | Hợp đồng phần cứng |
|---|---|---|
| Nút dừng | PD4 | Input pull-up; nhấn nối GND, active-low |
| Motor rung + còi active | PD3 | HIGH bật, LOW tắt qua một transistor NPN; hai tải song song, hoạt động chung nhịp |
| LED ARGB | PC3 | DATA tới đúng một WS2812B; thay vai trò LED trạng thái PB5 của demo |
| nRF24 SCK | PC5 | SPI clock |
| nRF24 MOSI | PC6 | STM8 → nRF24 |
| nRF24 MISO | PC7 | nRF24 → STM8 |
| nRF24 CSN | PC4 | Output, mặc định HIGH |
| nRF24 CE | PD2 | Output, mặc định LOW |
| nRF24 IRQ | Không nối | Firmware polling, không cần chân IRQ trên thẻ |
| Nạp/debug | PD1/SWIM, NRST, GND, Vref | Giữ riêng trên đầu nạp |
| Nguồn | Pin sạc 1S | Phần cứng xử lý sạc/báo pin; firmware không đo pin, không thêm ADC/chân báo pin |

- Còi active chỉ cần cấp bật/tắt; không phát PWM tạo tần số âm thanh. Nhịp cảnh báo 200 ms ON/200 ms OFF ở §11 là nhịp chung motor/còi, không phải sóng kích còi passive. Không có chế độ bật riêng motor hoặc còi.
- PD3 phải LOW trước khi bật output và trong boot/reset; không tự khôi phục cảnh báo sau reset. NPN cần chịu tổng dòng tải kể cả dòng khởi động motor, có điện trở base và kéo base xuống để OFF khi reset. Diode dập xung motor: cathode về nguồn dương motor, anode về collector. GPIO không cấp trực tiếp dòng tải.
- GND chung, tách/lọc đường dòng motor khỏi MCU/RF; nRF24 dùng 3,3 V, tụ 100 nF và khoảng 10 µF sát module, CE kéo xuống/CSN kéo lên. Không cấp nRF24 trực tiếp từ pin 1S.
- **Chưa xác định điện áp rail STM8 và WS2812B**; pin 1S không tự xác định điện áp DATA/VDD. Phải đối chiếu phiên bản/datasheet LED thực tế và ngưỡng logic trước đấu/nạp. Nếu MCU 3,3 V và LED 5 V, dùng chuyển mức phù hợp khi cần; không mặc định DATA 3,3 V bảo đảm hợp lệ. Không mở lại lựa chọn pin hoặc thiết kế lại bộ sạc/báo pin.
- Không yêu cầu PB5 làm LED trạng thái nữa; không giữ hai quy ước LED song song. WS2812B là LED địa chỉ một dây, không áp quy tắc điện trở hạn dòng LED rời của dock cho các kênh màu bên trong nó.


## 9. Điều phối hai thẻ độc lập

Hợp đồng đầy đủ tại [15](15_Dac_Ta_Dock_Don_Gian.md); frame tại [07 §12.3](07_Giao_Tiep_He_Thong.md#123-dock-đơn-giản--hợp-đồng-chốt-19112026). Java chọn vòng1→2 giữa khe đủ điều kiện khi nhân viên bấm Cấp, tạo UUID trước gửi. ESP32 không chọn thẻ/tự sinh lệnh. STM32 tự poll từng ID khi cấp nguồn; thiếu thẻ2 không chặn thẻ1.

Tách presence/RF/alarm/servo/calibration/độ mới/bill/CAP/needs_check riêng khe, không LOCKED toàn dock. Không bắt đầu phiên, giữ PD4 đăng ký, owner lease hoặc chuẩn bị đủ hai thẻ.

Thanh toán giữ `ma_the=NULL`, commit xong nhập đơn mới ngay. Cấp chỉ cho bill đã thanh toán/chưa kết thúc/bếp đã nhận. Gọi nghiệp vụ do nhân viên Java bấm sau bếp xong, đúng thẻ gắn đơn; Dừng không cần bếp xong. Thử gọi1/2 không cần bill khi thẻ đó không gắn đơn; Dừng theo ID vẫn dùng khi có đơn. CALL/STOP được thử khi chưa có snapshot/RF DOWN, trả kết quả riêng thẻ. Nút PA0/PA1 gọi đúng ID không cần đơn/cloud/trạng thái OUT; giữ nút không gọi lặp.

## 10. Cấp và trả bằng cảm biến

### 10.1 Cấp bằng servo

- Java dùng trạng thái khe đích mới≤5giây: PRESENT, servo hiệu chuẩn/IDLE, RF đích UP/alarmOFF, không giữ bill/CAP chưa rõ; server reserve bill/card nguyên tử. Không đòi khe khác READY.
- STM32 kiểm lại cảm biến ổn định30ms, calibration, RF đích mới≤3giây và không servo nào chạy. Không đạt thì FAILED trước tác dụng; không tự đổi thẻ/BIND trước servo.
- Một servo/chu kỳ PUSH→HOLD→RETRACT→SETTLE rồi PWM OFF/CAP DONE. DONE chỉ xong điều khiển servo, không chứng minh khách lấy; chờ lấy thẻ riêng không deadline/giữ lực/đẩy lại. Người dùng xác nhận công tắc PB10/PB11 vẫn LOW sau đẩy khi chưa rút; chỉ HIGH khi lấy ra thực sự. Chỉ cạnh30ms này mới ghi đã lấy theo CAP.
- Header từng khe: `calibrated`, `rest_us`, `push_us`, `hold_ms`, `retract_ms`, `settle_ms`; bỏ `exit_timeout_ms`. Chưa đo thì calibrated=false. Chu kỳ dưới29000ms, cộng ngân sách UART/RF dưới30giây; không dùng timeout này ép người dùng lấy thẻ.
- Không đủ bằng chứng thì UNKNOWN, giữ mapping/needs_check riêng khe; không đẩy lại/tự cấp thẻ khác vì timeout/reset.

### 10.2 Trả thẻ

Đặt thẻ vào PB10/PB11 LOW ổn định30ms luôn STOP ID1/2 tương ứng, kể cả chưa CAP hoặc boot PRESENT; không phải nút CALL, không spam khi giữ. Trả theo đơn cần đã rút sau CAP rồi đặt lại; nếu trong chu kỳ thì STOP ngay, báo trả hoãn tới chu kỳ xong/vẫn PRESENT. Chỉ báo STOP vật lý thành công khi RF xác nhận; mất link giữ ý định dừng. Hai nút PA0/PA1 vẫn chỉ CALL.

STM giữ UUID CAP, gửi STOP và lặp `returned_cap_id` trong STAT tới CAP tiếp theo. Cloud chỉ gỡ mapping khi ID khớp CAP hiện tại, idempotent; stale/duplicate không giải phóng CAP mới. **Không event UUID/epoch/allocation/RELEASE riêng, không RETURN_ACK cloud→STM làm gate.** Cấp tiếp cần mapping cloud rỗng và điều kiện vật lý đích đủ.

LOW lúc boot chỉ là presence, không tự xác nhận trả/free; nút dừng/hết rung cũng không trả thẻ. Trả không hoàn tất bill; hoàn tất không bắt buộc trả. Công tắc không đọc ID: người vận hành đưa đúng thẻ/đúng khe; không thêm RFID/NFC/phát hiện sai khe/sạc dock.

### 10.3 Mạng, reset và chưa rõ

Mất mạng dừng nhận cloud mới, local CALL/PD4 vẫn hoạt động. ESP restart đối chiếu SENT thành UNKNOWN trước fetch mới, không replay UART. STM reset PWM/tải OFF, tự STATUS/STAT, không replay RAM đã mất. Phát hiện reset hoặc timeout kết quả30giây thì UNKNOWN; không hứa exactly-once qua reset.

Chỉ CAP đã SENT/chưa rõ giữ mapping/needs_check riêng khe; CALL/STOP unknown không khóa dock/free thẻ. Mất cạnh trả sau reset dùng **Xác nhận đã kiểm tra khe** ngoại lệ theo15 §5.4: người vận hành thật sự kiểm đúng thẻ/PRESENT/tảiOFF/servoIDLE, server CAS CAP hiện tại. Không phải pairing/thủ tục mỗi boot.

## 11. RF và thẻ con

### 11.1 Tải, nhịp và dừng

STM8 ID1/2 chỉ biết STATUS/CALL/STOP, không bill/khe/phiên cấp. RFv4 theo [07](07_Giao_Tiep_He_Thong.md#rf-v4--id-cố-định-tự-link)/[15 §7](15_Dac_Ta_Dock_Don_Gian.md#7-rf-v4--fixed-id-tự-link-không-bind); không fallback v3/v2.

- CALL mới: PD3 chung motor/còi ON200ms/OFF200ms, tổng thời gian thực≤30giây gồm cả ON/OFF. Đang rung trả ALREADY_RUNNING, không reset pha/gia hạn.
- Retry cùng sequence/op trả receipt cũ với trạng thái hiện tại, không bật lại sau nút/hết giờ. Gọi lại chủ động là thao tác mới; STOP ưu tiên chặn retry CALL cũ.
- PD4/STOP tắt cả hai tải; giữ PD4 từ chối CALL, nhả HIGH liên tục20ms mới nhận, không tự gọi khi nhả. PD4 không đăng ký/pair.
- Boot/reset OFF, không khôi phục rung từ flash. Mất link không chứng minh tảiOFF; hard cap/nút độc lập mạng, không kéo dài/tự gọi lại. Đang cảnh báo vẫn phục vụ RF/STOP.
- Application reply không đo motor; không phản hồi thì UNKNOWN, không khẳng định chưa chạy/đã dừng.

### 11.2 Màu WS2812B và timebase giữ nguyên

| Trạng thái thẻ biết được | Hiển thị |
|---|---|
| Khởi động/chờ link | Vàng nháy chậm |
| Link bình thường, không cảnh báo | Xanh lá |
| Cảnh báo | Xanh dương cùng PD3 200ms ON/200ms OFF |
| Mất link | Đỏ nháy chậm |
| Lỗi MCU–nRF24 | Tím nháy nhanh |

Giữ ưu tiên lỗi radio > cảnh báo > mất link > chờ > idle; chậm500/500ms, nhanh100/100ms. Kênh màu đang bật sáng 100% (255/255): RGB8bit vàng(255,255,0), xanh lá(0,255,0), xanh dương(0,0,255), đỏ(255,0,0), tím(255,0,255), OFF(0,0,0). Màu không thể hiện pairing/cấp/trả/bill/pin, không thay RF reply hoặc kéo dài tải. Cần kiểm tra dòng tiêu thụ/sụt áp thực khi tăng độ sáng; chưa đo board thì không coi nguồn/độ sáng thực tế đã nghiệm thu.

Giữ HSI16MHz, TIM2 free-running125kHz/16bit, 8µs/tick, wrap524,288ms; uptime32bit giữ phần lẻ/tính thời gian LED/TX. Poll trong mọi đợi hữu hạn, không bật ngắt/đổi vector. TIM4 8bit/giả định lấy mẫu<256µs chỉ thuộc demo v2, không dùng làm timebase mới; không dùng delay30giây/đợi RF vô hạn.

WS2812B PC3 GRB/MSB-first, assembly24bit; nominal T0H312,5ns/T1H750ns, chu kỳ~1,25µs tại HSI16MHz. Low giữa frame≥1ms, không busy-wait latch, chỉ phát khi màu đổi. Đây là timing thiết kế/listing compiler, **chưa đo DATA**; đối chiếu LED/rail và đo board. Không đổi clock/optimization/ngắt mà không kiểm chứng timing/deadline/nút.

### 11.3 Source và bằng chứng

Giữ `TheRung_v3/main.c`, `card_core.h`, `card_hal.h`, STVD/Cosmic `+mods0`, header implementation static/link `main.o` và vector. Build image CARD_ID1/2 riêng bằng `build.ps1 -CardId 1|2 -Configuration Debug|Release`; không nạp cùng image hai thẻ. Chip mục tiêu STM8S103F3P6, đối chiếu marking trước nạp.

Source/proof RFv3/demo v2 chỉ xem lịch sử [14](14_Dac_Ta_Trien_Khai_Dock_STM32_ESP32_Java.md), không tái triển khai BIND/RELEASE/epoch/allocation/tương thích cũ. RFv4/UARTv2 đã có source/build/local proof theo15 §11; không gán proof cũ cho bản mới. Build không chứng minh GPIO/LED/RF/nguồn/motor/servo đã chạy; nạp/đo/apply hosted cần quyền riêng.
