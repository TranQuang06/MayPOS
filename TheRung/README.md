# STM8S103F3P6 + NRF24L01: bộ phát Hello World

Chương trình trong `main.c` dành cho **STM8S103F3P6**, biên dịch bằng **Cosmic STM8 / STVD**. Dùng thanh ghi trực tiếp qua header `iostm8s103.h` đi kèm Cosmic; không cần STM8 SPL hay STM32 HAL. Không thay đổi thư viện tham khảo trong `stm32_hal_nrf24_library-main/`.

## Nối dây

| NRF24L01 | STM8S103F3P6 | Chân IC TSSOP20 |
|---|---|---|
| VCC | Nguồn 3.3 V ổn định | Không lấy từ GPIO |
| GND | GND chung | VSS, chân 7 |
| CE | PD2 | 19 |
| CSN / CS | PC4 | 14 |
| SCK | PC5 / SPI_SCK | 15 |
| MOSI | PC6 / SPI_MOSI | 16 |
| MISO | PC7 / SPI_MISO | 17 |
| IRQ | Không nối | Chương trình đọc STATUS bằng SPI |

- **Không cấp 5 V vào VCC NRF24L01.** Để thử nghiệm đơn giản, cấp cả STM8 và NRF24L01 bằng 3.3 V; STM8S103F3 hỗ trợ mức nguồn này.
- Đặt tụ 100 nF song song với tụ 10–47 µF sát VCC/GND của module; dây SPI ngắn, GND chung.
- Module PA/LNA cần nguồn 3.3 V đủ dòng theo thông số module; không mặc định nguồn từ ST-Link đủ cấp module.
- Nếu dùng board có sẵn, kiểm tra sơ đồ nguồn/regulator trước khi đưa 3.3 V vào board; bảng trên là chân **IC**, không phải thứ tự chân header của mọi board.
- Giữ PD1/SWIM (chân 18) và NRST (chân 4) cho ST-Link; chương trình không dùng hai chân này.

## Cách chương trình phát

1. Sau reset, dùng HSI 16 MHz; SPI master mode 0, MSB first, tốc độ 1 MHz.
2. TIM4 chạy 1 MHz để tạo trễ microsecond, không dùng ngắt. TIM4 được dành riêng cho chương trình này.
3. Chờ nguồn module ổn định 100 ms, cấu hình các thanh ghi NRF24L01 và đọc lại một số thanh ghi để kiểm tra SPI.
4. Bật `PWR_UP`, giữ `PRIM_RX = 0` (PTX), chờ 5 ms.
5. Nạp 32 byte payload, đưa CE lên cao ít nhất 20 µs rồi hạ xuống.
6. Đọc STATUS cho đến `TX_DS`, lỗi `MAX_RT`, hoặc hết khoảng 10 ms cộng thời gian giao tiếp SPI; xóa cờ bằng cách ghi 1. Nếu lỗi, xóa TX FIFO.
7. Sau mỗi lần thử phát, chờ khoảng 1 giây rồi phát tiếp. Thời gian chu kỳ có thêm thời gian xử lý/phát và sai số HSI.

**Auto-ACK và tự phát lại đều tắt** để bộ phát không phụ thuộc bộ thu. Không chạy chế độ nhận, không xử lý ACK hay payload nhận. `TX_DS` chỉ xác nhận module hoàn tất phát, **không xác nhận có thiết bị nhận được**.

Khác với cách kiểm tra ngay sau xung CE trong ví dụ STM32 tham khảo, chương trình này chờ cờ hoàn tất trước khi báo phát thành công.

## Thông số vô tuyến

| Thông số | Giá trị |
|---|---|
| Kênh | 76, tần số trung tâm 2476 MHz |
| Data rate | 1 Mbps, dùng được với NRF24L01 và NRF24L01+ |
| Công suất cấu hình chip | 0 dBm |
| CRC | 2 byte |
| Địa chỉ TX | `{0x45, 0x55, 0x67, 0x10, 0x21}` theo thứ tự byte ghi SPI, byte thấp trước |
| Address width | 5 byte |
| Payload | Cố định 32 byte, dynamic payload tắt |
| Nội dung | `Hello World...`, tiếp theo NUL và các byte 0 cho đủ 32 byte |
| Auto-ACK | Tắt |
| Auto retransmit | Tắt |

Muốn đổi nội dung: sửa `tx_payload` trong `main.c`, giữ chuỗi không quá 31 ký tự nếu cần NUL kết thúc. Muốn đổi kênh: sửa `NRF_CHANNEL` trong phạm vi 0–125 và tuân thủ quy định tần số tại nơi sử dụng. Phiên bản này luôn gửi đủ 32 byte.

Nếu sau này thử với bộ thu, bộ thu phải khớp kênh, data rate, CRC, độ rộng/giá trị địa chỉ, payload cố định 32 byte; tắt dynamic payload và Auto-ACK. Không viết chương trình thu trong project này.

## Biên dịch / nạp

`main.c` và `stm8_interrupt_vector.c` đã nằm trong danh sách object của các file linker hiện có, không cần thêm file `.c`. Giữ nguyên bảng vector vì toàn bộ chương trình dùng polling.

Trong STVD:

1. Chọn MCU STM8S103F3P6 và Cosmic STM8; dùng memory model short stack, code dưới 64 KB (`+mods0`), phù hợp startup `crtsi0.sm8` hiện có.
2. Bật debug information khi cần debug. Nếu IDE không tìm thấy header, thêm thư mục `Hstm8` của bộ cài Cosmic vào include path.
3. Build project. File linker hiện tại chỉ dành 512 byte thấp cho các vùng dữ liệu; chương trình nhỏ này vẫn nằm trong giới hạn đó. Stack được đặt ở `0x03FF`.
4. Khi có phần cứng, nối ST-Link theo SWIM, GND, NRST và điện áp tham chiếu phù hợp; nạp rồi reset/chạy chương trình. Không nối đồng thời các nguồn cấp có thể xung đột.

Lệnh build đã dùng tại thư mục gốc project (cần các executable Cosmic trên PATH):

```text
cxstm8 +mods0 +debug +warn -co Debug main.c stm8_interrupt_vector.c
clnk -l "C:/Program Files (x86)/COSMIC/FSE_Compilers/CXSTM8/Lib" -o Debug/therung_stm8.sm8 -m Debug/therung_stm8.map Debug/therung_stm8.lkf
chex -fi -o Debug/therung_stm8.hex Debug/therung_stm8.sm8
```

Đổi đường dẫn thư viện nếu Cosmic được cài ở nơi khác. `Debug/therung_stm8.sm8` chứa thông tin debug; `Debug/therung_stm8.hex` dùng để nạp.

## Debug khi kết nối phần cứng

Thêm các biến toàn cục `volatile` sau vào Watch của STVD:

| Biến | Ý nghĩa |
|---|---|
| `nrf_ready` | 1 khi đọc lại cấu hình đúng và đã bật nguồn radio; 0 nếu kiểm tra khởi tạo thất bại |
| `last_tx_result` | 0: hoàn tất phát; 1: timeout; 2: MAX_RT (không dự kiến khi Auto-ACK tắt); 3: chưa sẵn sàng |
| `last_nrf_status` | STATUS đọc trong lần phát gần nhất; TX_DS = bit 5, MAX_RT = bit 4 |
| `tx_count` | Số lần hoàn tất phát, bộ đếm 16 bit quay về 0 sau 65535 |

- Nếu `nrf_ready = 0`, chương trình dừng ở vòng lặp sau khởi tạo: kiểm tra nguồn 3.3 V, CSN, SPI và GND, rồi reset để thử lại. Không tự retry khởi tạo.
- Đặt breakpoint sau `last_tx_result = nrf_send_hello()` để xem kết quả. Cờ STATUS đã được xóa sau mỗi lần thử, nhưng giá trị đọc được giữ trong `last_nrf_status`.
- Nếu SPI nội bộ MCU không chạy đúng, chương trình có thể dừng chờ TXE/RXNE/BSY trong `spi_transfer`; hàm này dùng polling phần cứng, không có timeout riêng.
- Logic analyzer: giải mã SPI mode 0, 1 MHz; tìm lệnh `0xA0` rồi 32 byte payload và xung CE. Kết quả TX_OK không thay thế kiểm tra RF bằng bộ thu hoặc thiết bị đo.
- Tránh single-step trong xung CE hay vòng chờ TIM4 khi đánh giá timing; chạy tự do và dùng breakpoint sau khi hàm phát trả về.

## Phạm vi xác minh

Đã biên dịch và liên kết bằng Cosmic trên máy, không có cảnh báo ở lần build cuối; tạo được ảnh Intel HEX (`-fi`). Đã kiểm tra checksum từng record, vector reset, payload 32 byte và vùng địa chỉ Flash: 846 byte tại `0x8000..0x834D`; map báo stack 19 byte. Chưa nạp/chạy trên STM8, chưa đo SPI/CE và chưa kiểm chứng phát RF vì chưa kết nối ST-Link/phần cứng. Các bước debug phần cứng ở trên dành cho lần thử trên board.

Tài liệu đối chiếu: [datasheet STM8S103F3](https://www.st.com/resource/en/datasheet/stm8s103f2.pdf), header thanh ghi Cosmic `iostm8s103.h`, và mã nguồn STM32 tham khảo trong `stm32_hal_nrf24_library-main/`.
