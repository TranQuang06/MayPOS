# Giao thức RF và nguyên tắc sửa đổi

## Cấu hình hai đầu phải giống nhau

| Tham số | Giá trị |
|---|---|
| RF_CH | 76: tần số trung tâm 2476 MHz |
| RF_SETUP | `0x06`: 1 Mbps, 0 dBm |
| CRC | 2 byte |
| SETUP_AW | `0x03`: địa chỉ 5 byte |
| Địa chỉ | `{0x45, 0x55, 0x67, 0x10, 0x21}` theo thứ tự ghi SPI, byte thấp trước |
| Payload | Cố định 32 byte |
| EN_AA / SETUP_RETR | `0x01` / `0x13`: Auto-ACK pipe 0, tối đa 3 lần retry phần cứng, khoảng cách 500 µs |
| DYNPD / FEATURE | `0x00` / `0x00` |
| Bộ phát STM32 | PTX, CONFIG khi chạy `0x0E` |
| Bộ thu STM8 | PRX pipe 0, RX_PW_P0 = 32, CONFIG khi chạy `0x0F`, CE giữ cao |

Radio dùng SPI mode 0, MSB first. Xóa các cờ IRQ bằng cách ghi **1** vào bit tương ứng của STATUS, không ghi 0. IRQ module không cần nối vì đọc FIFO/STATUS qua SPI.

## Payload ứng dụng

| Offset | Giá trị | Ý nghĩa |
|---|---|---|
| 0 | `0x42` | Magic `B` |
| 1 | `0x5A` | Magic `Z` |
| 2 | `0x02` | Phiên bản giao thức có heartbeat/ACK |
| 3 | `0x00`, `0x01` hoặc `0x02` | OFF, ON hoặc HEARTBEAT |
| 4 | `command XOR 0xFF` | Byte kiểm tra lệnh |
| 5–31 | `0x00` | Dự phòng, bộ thu yêu cầu bằng 0; không phải chuỗi C |

ON: `42 5A 02 01 FE`; OFF: `42 5A 02 00 FF`; HEARTBEAT: `42 5A 02 02 FD`; mỗi gói tiếp theo 27 byte 0. Bộ thu kiểm tra magic, phiên bản, miền giá trị command và byte bù trước khi cập nhật liên kết. Gói Hello World và phiên bản `0x01` cũ không hợp lệ. NRF CRC kiểm tra lỗi đường truyền; byte bù chỉ kiểm tra định dạng, không bảo mật.

STM32 gửi heartbeat mỗi 500 ms khi không vừa gửi lệnh nút; không phát lại trạng thái ON/OFF theo chu kỳ. Heartbeat không đổi còi hoặc `last_command`. STM8 cập nhật liên kết khi nhận gói ứng dụng hợp lệ; STM32 cập nhật khi radio nhận ACK. Quá 2000 ms không có cập nhật thì báo không tìm thấy/mất liên kết. Nạp lại **cả hai MCU** vì giao thức và Auto-ACK đã đổi.

`TX_DS` nay xác nhận ACK ở tầng radio, không xác nhận ứng dụng STM8 đã thực thi lệnh hay còi đang kêu. ACK tự động có thể xảy ra trước khi firmware STM8 đọc/kiểm tra payload. Hai LED có thể khác nhau khi chỉ một chiều RF hoạt động hoặc phần mềm nhận bị dừng. `MAX_RT` là thiếu ACK, không đồng nghĩa lỗi SPI; STM32 xóa cờ/FIFO và tiếp tục heartbeat để tự nhận biết nối lại.

Không dùng cấu trúc C gửi trực tiếp: khác compiler/kiến trúc có thể khác padding, độ rộng kiểu và endian. Payload là mảng byte với offset rõ ràng.

## Khi modify

- Đổi chân STM32: sửa `.ioc`, Generate Code, giữ nhãn GPIO ứng dụng và kiểm tra lại phần USER CODE. Đổi cả dây thực tế. Giữ SWD.
- Đổi chân STM8: sửa mask, cổng và cấu hình DDR/CR1/CR2 trong `TheRung_v2/main.c`; cập nhật thao tác đọc nút/ghi còi/CE/CSN tương ứng. Giữ SWIM.
- Đổi nhịp rung: sửa `ALARM_PULSE_MS` (200), `ALARM_GAP_MS` (200), `ALARM_PAUSE_MS` (800) trong `TheRung_v2/main.c`, giữ giá trị nguyên dương vừa 16 bit. `alarm_time_service()` chạy từ TIM4 polling, không chèn delay blocking. ON bật chu kỳ, OFF dừng; payload/version và firmware STM32 không đổi.
- Đổi kênh/địa chỉ/tốc độ/CRC/payload: sửa đồng thời hai đầu. Không đổi riêng một phía. Chỉ chọn kênh phù hợp quy định vô tuyến nơi sử dụng.
- Đổi lệnh: cập nhật bộ phát, kiểm tra định dạng và xử lý còi ở bộ thu, rồi cập nhật bảng payload. Thay đổi không tương thích nên tăng phiên bản byte 2 ở cả hai đầu.
- Không thêm phát ON định kỳ mà bỏ qua nút dừng tại chỗ: việc phát lại trạng thái cũ có thể làm còi tự bật sau khi người dùng vừa dừng.
- Auto-ACK/retry hiện đã bật. Không thêm retry ON/OFF ở tầng ứng dụng nếu chưa thiết kế sequence/dedup và ưu tiên local STOP: có thể làm còi bật lại sau thao tác dừng. Retry phần cứng hiện được giới hạn ngắn; heartbeat không mang trạng thái còi.
- Giữ giới hạn công việc đọc FIFO và chờ SPI để nút dừng không bị đói CPU. Không thêm delay dài vào vòng chính STM8 hoặc chờ radio vô hạn.
- STM8 dùng `unsigned int` 16 bit theo Cosmic; STM32 dùng các kiểu `uint8_t`/`uint32_t` của HAL. Không giả định hai MCU cùng kích thước `int`.

## Tài liệu tham khảo

- Mã đã chạy do người dùng cung cấp: `TheRung/main.c`, `TheRung/README.md`, `TheRung/testRF/testTheRung_STM32/Core/Src/nrf24_rx.c` và README cùng project.
- [STM8S103F2/F3 datasheet](https://www.st.com/resource/en/datasheet/stm8s103f2.pdf).
- [STM32F103x8/xB datasheet](https://www.st.com/resource/en/datasheet/stm32f103c8.pdf).
- [STM32F1 reference manual RM0008](https://www.st.com/resource/en/reference_manual/cd00171190.pdf).

Các nguồn trên phục vụ tra cứu chân/thanh ghi; kết quả chạy phần cứng của bản mới phải được ghi riêng, không suy ra từ việc bản tham khảo đã hoạt động.
