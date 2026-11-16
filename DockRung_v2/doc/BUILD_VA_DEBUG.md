# Build, nạp và debug

Đọc `DAU_NOI_VA_TEST.md` trước khi cấp nguồn; xem `GIAO_THUC_VA_SUA_DOI.md` khi sửa cấu hình RF.

## STM8S103F3P6 — Cosmic / STVD

Mã ứng dụng: `TheRung_v2/main.c`. Bảng vector giữ nguyên trong `stm8_interrupt_vector.c`; không cần đăng ký ISR. Linker Debug/Release đã có cả hai object.

Trong STVD chọn đúng STM8S103F3P6, Cosmic STM8, short-stack model `+mods0`, startup `crtsi0.sm8`. Nếu project chưa xuất hiện trong workspace STVD đang dùng, tạo/thêm project trỏ vào hai file trên và dùng cấu hình linker hiện có; thư mục đích hiện chứa mã C và linker, không có file workspace/project STVD riêng.

Từ thư mục `TheRung_v2`, với Cosmic trên PATH:

```bat
cxstm8 +mods0 +debug +warn -co Debug main.c stm8_interrupt_vector.c
clnk -l "C:/Program Files (x86)/COSMIC/FSE_Compilers/CXSTM8/Lib" -o Debug/therung_v2.sm8 -m Debug/therung_v2.map Debug/therung_v2.lkf
chex -fi -o Debug/therung_v2.hex Debug/therung_v2.sm8
```

Chỉ chạy lệnh sau khi lệnh trước thành công. Đổi đường dẫn thư viện nếu cài Cosmic ở nơi khác. `sm8` để debug, Intel HEX để nạp. Không dùng file HEX của `TheRung/` vì đó là bộ phát cũ.

Nạp qua SWIM bằng công cụ hỗ trợ STM8; nối SWIM PD1, GND, NRST và tham chiếu nguồn phù hợp. Reset/chạy tự do để đánh giá timing. Không dùng STM32 ST-LINK Utility để suy ra đã nạp được STM8.

### Watch STM8

| Biến | Ý nghĩa |
|---|---|
| `nrf_ready` | 1: cấu hình đọc lại đúng, đã vào RX; 0: khởi tạo chưa xong hoặc lỗi |
| `nrf_fault` | 0: không lỗi; 1: timeout SPI; 2: cấu hình/địa chỉ đọc lại sai; 3: STATUS/FIFO_STATUS bất thường |
| `last_nrf_status` | STATUS từ lệnh RF gần nhất, không phải lịch sử toàn bộ cờ |
| `rx_count` | Số payload đã đọc xong, kể cả gói sai định dạng ứng dụng |
| `invalid_packet_count` | Số gói bị loại do magic/version/command/byte bù |
| `rx_payload` | Buffer tĩnh 32 byte, xem bằng debugger nếu hiển thị static; không coi là chuỗi C |
| `last_command` | 0xFF lúc boot, sau đó 0/1 của gói đúng định dạng; ON có thể bị local STOP chặn |
| `alarm_on` | 1: chế độ rung lặp được bật (kể cả đang nghỉ); 0: chu kỳ đã dừng |
| `buzzer_active` | Mức xuất PD3 hiện tại: 1 đang rung, 0 đang nghỉ hoặc đã dừng |
| `alarm_phase` / `alarm_phase_ms` | Static: pha 0/2/4 rung, 1/3 nghỉ ngắn, 5 nghỉ dài; thời gian đã qua trong pha |
| `local_stop_count` | Số lần phần mềm thấy chuyển sang nhấn nút tại chỗ; dội cơ khí có thể tăng nhiều lần |
| `release_us` | Biến static, thời gian HIGH tích lũy để cho phép ON, bão hòa 20000 µs |
| `link_state` | 0 WAITING, 1 CONNECTED, 2 LOST, 3 RADIO_FAULT; xem bảng LED trong tài liệu đấu nối |
| `link_age_ms` | Thời gian từ gói hợp lệ gần nhất, bão hòa tại 2000 ms; đếm từ boot khi chưa có gói |
| `valid_packet_count` | Số payload đúng định dạng, gồm ON/OFF/heartbeat; bộ đếm 16 bit |

Các bộ đếm STM8 là 16 bit, quay vòng sau 65535. `last_command=1` không chứng minh tải đang rung: `alarm_on` cho biết chế độ được bật, `buzzer_active`/PD3 cho biết mức tức thời. Lỗi radio được chốt; vòng chính vẫn phục vụ nhịp rung và nút dừng. Sửa lỗi rồi reset, không có tự retry khởi tạo.

TIM4 chạy tự do 1 MHz, 8 bit. `local_stop_service()` tích lũy chênh lệch unsigned qua tràn counter; vận hành bình thường phải được gọi cách nhau dưới 256 µs. Hàm được gọi giữa các byte SPI và trong các vòng chờ. Dừng CPU bằng debugger làm sai giả định thời gian này; không single-step để đo chống dội/độ trễ.

LED STM8: `LINK_LED_ACTIVE_LOW` trong `TheRung_v2/main.c`. LED STM32: `LED_ACTIVE_LOW` trong `Core/Inc/main.h`. Giá trị 1 mặc định là active-low. Nếu đổi cực tính STM32, đồng bộ mức khởi tạo LED trong `.ioc` nếu cần tránh nháy thoáng qua lúc boot.

## STM32F103C8T6 — STM32CubeIDE

Import `DockRung_v2/DockRung_v2` bằng **Existing Projects into Workspace**. MCU phải là STM32F103C8Tx, define `STM32F103xB`, startup `startup_stm32f103c8tx.s`, linker `STM32F103C8TX_FLASH.ld` (Flash 64 KB, RAM 20 KB). Không chọn F411/F4, không dùng startup/linker F411.

Build cấu hình Debug; dùng file `Debug/DockRung_v2.elf` để debug qua SWD. Nếu cần HEX, tạo lại từ ELF vừa build:

```bat
arm-none-eabi-objcopy -O ihex Debug/DockRung_v2.elf Debug/DockRung_v2.hex
```
### Watch STM32 và vị trí mã

| Biến | Ý nghĩa |
|---|---|
| `nrf_ready` | 1 khi radio khởi tạo đúng; thiếu ACK vẫn giữ 1 để tiếp tục dò, lỗi SPI/radio chốt 0 |
| `last_tx_result` | HAL_OK=0, HAL_ERROR=1, HAL_BUSY=2, HAL_TIMEOUT=3; giá trị của lần gọi gửi gần nhất |
| `last_nrf_status` | STATUS gần nhất; TX_DS bit5, MAX_RT bit4 |
| `tx_count` | Bộ đếm 32 bit số gói được ACK, gồm heartbeat; không phải số lệnh còi đã thực thi |
| `last_command` | 0xFF lúc boot, 0 OFF hoặc 1 ON được yêu cầu gần nhất |
| `button_a`, `button_b` | State static: candidate/stable/armed/changed_at để chẩn đoán chống dội |
| `link_state` | 0 WAITING, 1 CONNECTED, 2 LOST, 3 RADIO_FAULT |
| `link_activity_at` / `heartbeat_at` | Tick static của ACK thành công gần nhất / lần thử gửi gần nhất |

`MAX_RT` do không có peer trả `HAL_ERROR` nhưng giữ `nrf_ready=1`; SPI/status lỗi hoặc không có cờ hoàn tất trước timeout sẽ chốt `nrf_ready=0`. Xem cả `nrf_ready`, `link_state` và `last_tx_result`, không suy ra lỗi module chỉ từ HAL_ERROR.

- `Core/Src/main.c`: `App_Init()`, `App_Process()`, state nút, GPIO/SPI init. Chống dội dựa trên tick unsigned, chịu tràn tick.
- `Core/Src/nrf24_tx.c`, `Core/Inc/nrf24_tx.h`: driver phát, đóng gói byte và kiểm tra radio; SPI timeout 10 ms mỗi lời gọi HAL, chờ TX_DS tối đa 20 ms cộng thời gian giao dịch SPI.
- `Core/Src/stm32f1xx_hal_msp.c`: clock và chân SPI1 theo STM32F1, không dùng cấu hình AF5 kiểu F411.
- `Core/Inc/stm32f1xx_hal_conf.h`: bật HAL SPI.
- `Drivers/STM32F1xx_HAL_Driver`: driver SPI cùng package STM32Cube F1 V1.8.7.
- `.ioc`: cấu hình sinh mã; `.cproject` loại CMSIS khỏi source entries, vẫn giữ include CMSIS.


`arm-none-eabi-objcopy` nằm cùng thư mục bin với GCC đi kèm CubeIDE. HEX không tự cập nhật nếu chưa bật output HEX/post-build trong IDE. Xác minh điện áp và đúng MCU trên board trước khi nạp; không tự nạp vào một ST-Link chỉ vì máy phát hiện probe.

## Chẩn đoán theo triệu chứng

| Triệu chứng | Kiểm tra |
|---|---|
| `nrf_ready=0` | Nguồn RF 3.3 V, GND, CE/CSN, MOSI/MISO có đảo không, SCK; reset sau sửa |
| STM8 không xử lý nhưng STM32 báo kết nối | ACK là tầng radio, có thể firmware STM8 dừng hoặc loại payload; kiểm tra version `0x02`, `invalid_packet_count`, chạy tự do debugger |
| `rx_count` tăng, `invalid_packet_count` tăng | Có thể đang chạy firmware Hello World hoặc phát sai phiên bản/định dạng |
| `last_command=1` nhưng còi tắt | Có thể đang trong khoảng nghỉ của chu kỳ; kiểm tra `alarm_on`, `buzzer_active`, `alarm_phase`; cũng kiểm tra PD4, thời gian thả ổn định 20 ms và mạch driver |
| Còi luôn kêu | Kiểm tra active-high thực tế, PD3, transistor/đầu vào module, nút B và gói OFF; dùng PD4 để tách lỗi RF khỏi lỗi mạch còi |
| Dừng bằng PD4 không có tác dụng | Xem PD_IDR bit4 phải về 0 khi nhấn; đúng GND và đúng GPIO; kiểm tra PD3 với logic analyzer, không chỉ nghe còi |
| Mất RF nhưng còi vẫn kêu | Đúng hành vi: timeout 2 giây chỉ đổi LED, không đổi còi; dùng nút tại chỗ |
| Nút phát không gửi | Thả nút ổn định rồi nhấn lại; kiểm tra input pull-up, chống dội, OFF ưu tiên, `nrf_ready` |

Logic analyzer: SPI mode 0, 1 MHz; CSN thấp bao lệnh/dữ liệu. Bộ phát có `0xA0` + 32 byte payload, CE cao ít nhất 10 µs. Bộ thu có `0x61` + 32 byte đọc khi FIFO có dữ liệu. Đo đồng thời PD4 và PD3 để xác nhận dừng tại chỗ không phụ thuộc gói RF.
