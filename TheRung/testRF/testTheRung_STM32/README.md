# STM32F411CEU6: nhận NRF24L01 và báo LED PC13

Firmware **chỉ nhận** để thử với bộ phát STM8 tại `../../main.c`. Dùng STM32 HAL của project STM32F411 hiện có, không phải chương trình STM8.

## Nối NRF24L01 với STM32

| NRF24L01 | STM32F411 |
|---|---|
| VCC | 3.3 V ổn định, **không cấp 5 V** |
| GND | GND chung với STM32 |
| CE | PA1 |
| CSN / CS | PA2 |
| SCK | PA5 / SPI1_SCK |
| MISO | PA6 / SPI1_MISO |
| MOSI | PA7 / SPI1_MOSI |
| IRQ | Không nối; phần mềm polling RX FIFO |

- Đặt tụ 100 nF và 10–47 µF sát nguồn module, dây SPI ngắn. Module PA/LNA phải có nguồn đủ dòng theo thông số module.
- LED nằm ở **PC13**, mặc định active-low: mức 0 sáng, mức 1 tắt. Nếu board khác cực tính, đổi `LED_ON_STATE` / `LED_OFF_STATE` trong `Core/Inc/main.h` và mức khởi tạo PC13 cho phù hợp.
- PA13/SWDIO và PA14/SWCLK được giữ cho ST-Link. Không nối NRF24 vào hai chân này.
- Nối theo tên GPIO trên board; không suy ra số chân header từ thứ tự bảng.

## Hành vi LED

- Khởi động hoặc chưa nhận gói: LED tắt.
- Nhận gói đầu tiên: LED sáng ngay, rồi đảo trạng thái mỗi **250 ms** (một chu kỳ sáng/tắt 500 ms).
- Mỗi gói nhận thành công cập nhật thời điểm nhận gần nhất. Bộ phát STM8 gửi khoảng mỗi giây nên LED tiếp tục nhấp nháy giữa các gói.
- **Sau 2500 ms không nhận được gói mới**, LED tắt và không nhấp nháy nữa. Có độ trễ polling/xử lý, không phải bộ định thời chính xác tuyệt đối.
- Khi nhận trở lại: LED sáng ngay rồi nhấp nháy tiếp.
- Nếu khởi tạo radio thất bại: LED vẫn tắt, chương trình dừng trong `Error_Handler`; sửa nguồn/nối dây rồi reset.

Đây là chỉ báo có gói NRF24 hợp lệ trên pipe 0 (radio kiểm tra địa chỉ/CRC), không phải xác thực người gửi. Không lọc riêng chuỗi Hello World; nội dung gói được giữ để kiểm tra trong debugger. Không suy ra mất tín hiệu chỉ từ một lần FIFO rỗng.

## Cấu hình vô tuyến khớp STM8

| Thông số | Giá trị |
|---|---|
| Kênh | 76, tần số trung tâm 2476 MHz |
| Data rate | 1 Mbps |
| Address width | 5 byte |
| Pipe nhận | Pipe 0; các pipe khác tắt |
| Địa chỉ RX pipe 0 | `{0x45, 0x55, 0x67, 0x10, 0x21}`, theo thứ tự byte SPI |
| CRC | 2 byte |
| Payload | Cố định 32 byte; dynamic payload tắt |
| Auto-ACK / ACK payload | Tắt |
| Chế độ hoạt động | PRX, `CONFIG = 0x0F`, CE giữ cao khi nghe |
| SPI1 | Master mode 0, MSB first, 1 MHz với HSI/APB2 16 MHz |

**STM32 không phát ACK hay gói dữ liệu RF.** Lệnh FLUSH_TX chỉ xóa FIFO còn sót khi reset MCU, không phát tín hiệu. Không nạp TX payload và không chuyển sang PTX khi radio đang bật nguồn.

## Mã nguồn và thư viện tham khảo

- `Core/Src/nrf24_rx.c`, `Core/Inc/nrf24_rx.h`: driver HAL chuyên cho chiều nhận, dựa trên trình tự SPI/thanh ghi của `../../stm32_hal_nrf24_library-main/NRF24.c` và ví dụ `examples/TX_RX/main_rx.c`.
- Không chép nguyên thư viện tham khảo: bản đó include HAL STM32F1 và yêu cầu timer microsecond; bộ thu F411 này dùng HAL F4 và trễ millisecond cho khởi tạo. Không cần timer riêng, DMA, IRQ radio hay UART.
- `Core/Src/main.c`: khởi tạo GPIO/SPI, đọc tối đa ba gói FIFO mỗi vòng và điều khiển LED bằng `HAL_GetTick()`. Phép trừ unsigned xử lý tràn tick. `HAL_Delay(1)` giữa các vòng polling.
- `Core/Src/stm32f4xx_hal_msp.c`: clock SPI1 và alternate function AF5 cho PA5/PA6/PA7.
- `Core/Inc/stm32f4xx_hal_conf.h`: bật HAL SPI.
- Bổ sung `stm32f4xx_hal_spi.c/.h` từ bộ STM32Cube FW_F4 **V1.28.3** cài trên máy, cùng phiên bản package của project; giữ license ST có sẵn trong `Drivers/STM32F4xx_HAL_Driver/`.
- `.ioc` đã cập nhật chân, SPI1, PC13 và SWD. Logic ứng dụng nằm trong các vùng USER CODE; phần init GPIO/SPI/MSP đặt ở vị trí thông thường của Cube.
- `.cproject`: loại `Drivers/CMSIS` khỏi **source entries** ở cả Debug/Release để không biên dịch các mã mẫu DSP/RTOS/DAP không dùng. Các include path CMSIS vẫn giữ nguyên; startup và `system_stm32f4xx.c` của MCU nằm trong `Core/`.
- Thư viện STM32 tham khảo và bộ phát STM8 không bị thay đổi trong lần triển khai bộ thu này.

## Build và nạp

1. Mở/import project `testTheRung_STM32` vào STM32CubeIDE bằng **Existing Projects into Workspace**.
2. Build cấu hình Debug. Không cần thêm include path thủ công: driver mới nằm trong `Core/Inc` và `Core/Src`, đã thuộc source entries.
3. Nạp/debug qua ST-Link, chọn đúng STM32F411CEUx. Dùng `Debug/testTheRung_STM32.elf` để debug.
4. Bản Intel HEX đã tạo: `Debug/testTheRung_STM32.hex`. Nếu build lại rồi dùng HEX để nạp, cần tạo lại HEX bằng tùy chọn post-build của IDE hoặc `arm-none-eabi-objcopy -O ihex Debug/testTheRung_STM32.elf Debug/testTheRung_STM32.hex`; file HEX tạo sẵn không tự cập nhật sau build nếu chưa bật bước này.
5. Chạy cả bộ phát STM8 và bộ thu STM32. Không cần reset đồng thời: bộ thu tiếp tục nghe khi chưa có bộ phát.

Để dùng LED khác cực tính sau khi Generate Code bằng CubeMX, đồng bộ lại mức khởi tạo PC13 trong `.ioc`. Nếu đổi chân, sửa `.ioc`, generate phần init, và giữ các nhãn NRF_CE/NRF_CSN/LED để driver và ứng dụng dùng đúng macro.

## Kiểm tra bằng debugger

| Biến | Ý nghĩa |
|---|---|
| `nrf_ready` | 1 khi cấu hình radio đọc lại đúng và đã vào RX; 0 nếu chưa sẵn sàng/khởi tạo lỗi |
| `rx_count` | Số payload 32 byte đã đọc thành công; uint32_t quay vòng khi tràn |
| `rx_payload` | Gói gần nhất, 32 byte; bộ phát hiện tại gửi `Hello World...` rồi NUL và các byte 0 |
| `last_rx_tick` | Tick millisecond của lần đọc gói thành công gần nhất |
| `rx_active` | 1 khi đang trong cửa sổ còn tín hiệu, 0 sau timeout |
| `last_rx_result` | Kết quả đọc gần nhất: 1 có gói, 0 FIFO rỗng, -1 lỗi SPI/status |

`last_rx_result` thường trở lại 0 ngay sau khi đọc hết FIFO; dùng `rx_count` để quan sát số gói. `rx_payload` là buffer 32 byte, **không được coi mọi gói bất kỳ là chuỗi C có NUL**. Buffer có thể bị sửa dở nếu giao tiếp SPI lỗi trong lúc đọc; chỉ coi lần nhận là hợp lệ khi bộ đếm tăng.

Thử trên board:

1. Chỉ bật bộ thu: LED phải tắt, `rx_count` không tăng.
2. Bật bộ phát STM8: `rx_count` tăng khoảng mỗi giây; mảng `rx_payload` chứa Hello World; LED nhấp nháy.
3. Tắt bộ phát: sau khoảng 2,5 giây từ gói cuối, LED tắt hẳn.
4. Bật lại bộ phát: LED nhấp nháy trở lại mà không cần reset STM32.

Không dừng debugger giữa giao dịch SPI khi đánh giá khả năng nhận/timing; chạy tự do, dùng Watch hoặc breakpoint sau khi đọc gói. Nếu `nrf_ready = 0`, kiểm tra nguồn, CE/CSN, MOSI/MISO/SCK và GND trước.

## Xác minh đã thực hiện

- Build project Debug bằng STM32CubeIDE 2.2.0 / ARM GCC 14.3: **0 errors, 0 warnings**. Kết quả `size`: text 10468 byte, data 12 byte, bss 1716 byte (bss gồm vùng heap/stack do linker dành sẵn).
- Chạy mã ứng dụng và driver biên dịch ARM trong emulator với HAL/radio mô phỏng: **24 kiểm tra đạt**, gồm FIFO rỗng, payload, đọc hết ba gói FIFO, nhấp nháy, mất tín hiệu ở mốc 2500 ms, nhận lại, tràn tick, lỗi SPI/module mất kết nối và không phát lệnh TX RF. Harness chỉ dùng tạm, không thêm vào source build.
- **Chưa nạp/chạy trên STM32 thật; chưa kiểm chứng tín hiệu RF hoặc LED thực tế.** Mô phỏng không chứng minh dây nối, nguồn radio, timing SPI phần cứng hoặc đường truyền RF.
