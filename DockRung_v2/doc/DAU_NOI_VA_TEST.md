# Test còi không dây: STM32F103C8T6 → STM8S103F3P6

## Đúng project, đúng chip

- Bộ phát: `DockRung_v2/DockRung_v2/`, **STM32F103C8T6**, HAL STM32F1, STM32CubeIDE, Cortex-M3; không dùng firmware F411.
- Bộ thu: `TheRung_v2/`, **STM8S103F3P6**, Cosmic STM8/STVD, header `iostm8s103.h`, thanh ghi trực tiếp.
- `TheRung/` và project F411 trong `TheRung/testRF/testTheRung_STM32/` là tham khảo đã được người dùng kiểm tra phần cứng; không phải firmware mới để nạp cho bài test này.

## Nguồn và an toàn

- NRF24L01 dùng **3.3 V**, tuyệt đối không cấp 5 V vào VCC module. Mỗi board cần GND chung với module và mạch còi của chính board đó. Hai board không cần nối dây GND xuyên qua đường truyền RF.
- Đặt 100 nF song song 10–47 µF sát VCC/GND module; dây SPI ngắn. Module PA/LNA cần nguồn đủ dòng theo thông số riêng.
- Đơn giản nhất: STM8 và RF cùng dùng 3.3 V. Kiểm tra regulator/sơ đồ board trước khi cấp nguồn; tránh hai nguồn cấp đánh nhau qua ST-Link/USB.
- Ngõ còi PD3 là **tín hiệu điều khiển active-high**, không phải nguồn cấp tải. Chỉ nối thẳng đầu vào logic tương thích 3.3 V, dòng nhỏ. Còi trần/tải công suất phải qua transistor/MOSFET, nguồn phù hợp và diode bảo vệ nếu tải cảm. Không đưa điện áp tải vào GPIO.
- Giữ STM8 PD1/SWIM, NRST và STM32 PA13/SWDIO, PA14/SWCLK cho nạp/debug.

## Bộ phát STM32F103C8T6

| Thiết bị/tín hiệu | GPIO | Nối dây |
|---|---|---|
| RF CE | PA1 | CE module |
| RF CSN | PA2 | CSN/CS module |
| RF SCK | PA5 | SPI1 SCK |
| RF MISO | PA6 | SPI1 MISO |
| RF MOSI | PA7 | SPI1 MOSI |
| RF IRQ | Không dùng | Để hở |
| Nút A: bật còi | PA0 | Nút giữa PA0 và GND; pull-up nội |
| Nút B: tắt còi | PA3 | Nút giữa PA3 và GND; pull-up nội |
| LED onboard | PC13 | Active-low mặc định; không dùng chung với RF/nút |

Theo tên GPIO trên board, không suy ra vị trí chân header từ thứ tự bảng. Nút thả = 1, nhấn = 0. HSI 8 MHz; SPI1 mode 0, MSB first, chia 8 → 1 MHz. Không cần thạch anh ngoài để chạy cấu hình này.

## Bộ thu STM8S103F3P6

| Thiết bị/tín hiệu | GPIO | Chân IC TSSOP20 |
|---|---|---|
| RF CE | PD2 | 19 |
| RF CSN | PC4 | 14 |
| RF SCK | PC5 | 15 |
| RF MOSI | PC6 | 16 |
| RF MISO | PC7 | 17 |
| RF IRQ | Không dùng | Để hở |
| Điều khiển còi | PD3 | 20 |
| Nút dừng tại chỗ | PD4 | 1; nút giữa PD4 và GND, pull-up nội |
| GND | VSS | 7 |
| Nguồn MCU 3.3 V | VDD | 9 |
| LED onboard | PB5 | 11; active-low, true open-drain; LED/điện trở về VDD |

Bảng là chân **IC**, không phải vị trí header mọi board. HSI 16 MHz; SPI mode 0, 1 MHz. TIM4 dành riêng cho trễ polling; không dùng ngắt radio.

## Hành vi cần kiểm tra

1. Cấp nguồn bộ thu: PD3 thấp, còi tắt; chưa có lệnh thì không tự bật.
2. Cấp nguồn bộ phát, thả cả hai nút; nhấn A đủ lâu để qua chống dội 20 ms: bộ phát gửi ON, STM8 bắt đầu chu kỳ rung bên dưới ngay từ nhịp đầu.
3. Giữ A: không gửi lặp theo chu kỳ. Thả rồi nhấn B: gửi OFF, PD3 xuống thấp.
4. Bật lại bằng A; tắt nguồn bộ phát hoặc đưa ngoài tầm RF. Nhấn nút PD4: còi phải tắt **không cần lệnh RF**. Không chờ chống dội khi nhấn nút dừng.
5. Giữ nút PD4, nhấn A ở bộ phát: còi vẫn tắt. Thả PD4 ổn định khoảng 20 ms: còi vẫn tắt; phải nhấn A mới để bật lại. Lệnh ON bị chặn không được xếp hàng để tự bật sau thả nút.
6. Nhấn/giữ đồng thời A và B: OFF ưu tiên; thả B trong khi còn giữ A không được tự bật còi. Thả A rồi nhấn lại mới phát ON.
7. Khởi động bộ phát khi đang giữ nút: không tự gửi lệnh **còi** do mức giữ lúc khởi động; heartbeat vẫn hoạt động. Thả ổn định rồi nhấn lại mới gửi ON/OFF.
8. Reset bộ thu: còi tắt, không phục hồi trạng thái ON trước reset.
9. Khi chỉ bật một board: LED nháy chậm trong 2 giây tìm kiếm, sau đó nháy nhanh báo chưa tìm thấy bên kia.
10. Bật cả hai board đúng firmware mới: LED hai bên sáng liên tục sau khi có heartbeat/ACK. Không cần nhấn nút để thiết lập liên kết.
11. Tắt một board: LED board còn lại nháy nhanh sau 2 giây từ traffic hợp lệ cuối. Bật lại: LED tự sáng liên tục khi heartbeat tiếp theo thành công.
12. Bật còi rồi dừng tại STM8; chờ nhiều heartbeat: còi phải vẫn tắt. Lỗi RF không được chặn nút dừng.
13. Tháo module khi đã tắt nguồn rồi cấp lại MCU: nếu SPI/readback phát hiện lỗi, LED nháy đôi. LED phản ánh lỗi được phát hiện, không bảo đảm phân biệt mọi dạng hỏng nguồn/phần cứng.

## Nhịp rung STM8

ON bật chế độ rung lặp: **rung 200 ms → nghỉ 200 ms → rung 200 ms → nghỉ 200 ms → rung 200 ms → nghỉ 800 ms**, tổng chu kỳ 1800 ms. Khoảng nghỉ sau nhịp thứ ba là **800 ms tổng cộng**, không cộng thêm khoảng nghỉ 200 ms.

PD3 cao ở các khoảng `[0,200)`, `[400,600)`, `[800,1000)` ms; thấp ở phần còn lại, lặp từ mốc 1800 ms. Đây là tín hiệu bật/tắt tải active-high, không phải PWM tạo âm.

OFF hoặc PD4 nhấn dừng chu kỳ và hạ PD3 ngay khi được xử lý; không chờ hết nhịp hoặc hết khoảng nghỉ. Thả PD4 không tự chạy lại. ON mới sau khi đã dừng bắt đầu từ nhịp đầu; ON lặp khi đang chạy không reset pha. Heartbeat/LED không điều khiển pha rung.

Kiểm tra bằng logic analyzer: đo PD3 đủ hai chu kỳ, nhấn dừng trong cả nhịp rung lẫn khoảng nghỉ 800 ms; PD3 không được tự lên lại sau dừng. Chỉ cần nạp lại STM8 cho thay đổi nhịp này.

## Quy ước LED PB5 / PC13

| `link_state` | Trạng thái | LED |
|---|---|---|
| 0 | WAITING: đang tìm, chưa có gói/ACK hợp lệ, chưa quá 2 giây | Sáng 500 ms, tắt 500 ms |
| 1 | CONNECTED: vừa nhận gói hợp lệ (STM8) hoặc ACK (STM32) trong 2 giây | Sáng liên tục |
| 2 | LOST: không tìm thấy hoặc mất liên kết từ 2 giây trở lên | Sáng 125 ms, tắt 125 ms |
| 3 | RADIO_FAULT: khởi tạo/SPI/radio lỗi | Hai nháy 80 ms, cách nhau 80 ms, lặp mỗi giây |

LED không biểu diễn trạng thái còi. Cả hai mặc định active-low; nếu board khác cực tính, đổi `LINK_LED_ACTIVE_LOW` trong `TheRung_v2/main.c` hoặc `LED_ACTIVE_LOW` trong `Core/Inc/main.h` của STM32. Các mốc trên là thời gian phần mềm, cần đo lại trên board.

## Giới hạn của bản test

- **Auto-ACK bật**, radio retry tối đa 3 lần với khoảng cách 500 µs. Ngoài heartbeat mỗi 500 ms, lệnh ON/OFF chỉ gửi theo lần nhấn, không xếp hàng hay phát lại bằng phần mềm khi mất liên kết.
- Thành công phát có ACK chỉ chứng minh radio bên kia phản hồi, **không xác nhận còi đã đổi trạng thái**. Không có gói phản hồi trạng thái còi từ phần mềm STM8.
- Mất RF chỉ đổi LED, không tự tắt còi đã bật; dùng nút tại chỗ hoặc gửi OFF. Đây không phải hệ thống báo động an toàn.
- Địa chỉ/CRC/header gói không phải xác thực hay mã hóa; thiết bị khác phát đúng cấu hình có thể điều khiển còi.
- “Dừng ngay” là xử lý polling cục bộ, không phải ngắt phần cứng hay bảo đảm thời gian thực cứng. Phải đo độ trễ thực tế bằng logic analyzer nếu có yêu cầu an toàn/timing cụ thể.
