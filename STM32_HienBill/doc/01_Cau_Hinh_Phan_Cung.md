# Cấu hình phần cứng

## MCU và clock

Đích: STM32F411CEU6 (UFQFPN48), Flash 512 KiB, SRAM 128 KiB. Dùng HSI 16 MHz, PLL M=16/N=200/P=2/Q=4; SYSCLK/HCLK=100 MHz, APB1=50 MHz, APB2=100 MHz, voltage scale 1, Flash latency 3. Không phụ thuộc thạch anh HSE của board. PLLQ tạo 50 MHz: cấu hình này không dùng USB peripheral hoặc chức năng yêu cầu clock 48 MHz.

## Kết nối ST7789

| Tín hiệu panel | STM32 | Cấu hình |
|---|---|---|
| SCL/SCK | PA5 | SPI1 AF5, push-pull, very high speed |
| SDA/MOSI | PA7 | SPI1 AF5, push-pull, very high speed |
| CS | PA4 | GPIO output, idle high |
| DC | PB0 | GPIO output |
| RST | PB1 | GPIO output, idle high |
| GND | GND | Chung mass với MCU và USB-UART |
| VCC/BL | Theo module thực | Kiểm tra nhãn module; logic SPI 3,3 V |

Panel 172×320, rotation=2, offset RAM theo driver tham chiếu: 34 pixel ở trục X. Không tự đổi offset thành centering 240 pixel. SPI1 master mode 0 (CPOL low, CPHA first edge), MSB trước, prescaler 4 trên PCLK2 100 MHz → 25 MHz. Không dùng MISO/PA6. Pixel RGB565 dùng DMA2 Stream3 Channel3, memory/peripheral halfword, normal, memory increment; CPU polling hoàn tất DMA/SPI, không cần IRQ DMA. Driver chỉ dùng buffer nhỏ theo khối, không framebuffer.

## USB-UART và ST-Link

| Tín hiệu | STM32 | Lưu ý |
|---|---|---|
| USB-UART TX | PA3 / USART2_RX AF7 | TX nối RX |
| USB-UART RX | PA2 / USART2_TX AF7 | RX nối TX để nhận ACK/NACK |
| USB-UART GND | GND | Bắt buộc chung mass |
| ST-Link SWDIO | PA13 | Giữ Serial Wire debug |
| ST-Link SWCLK | PA14 | Giữ Serial Wire debug |
| ST-Link GND/VTref | GND/3,3 V | VTref là tham chiếu mức điện áp, tránh cấp nguồn đôi |

USART2: 115200 baud, 8 data bit, không parity, 1 stop bit, không flow control. USB-UART phải có mức logic 3,3 V; không nối RS-232 ± điện áp vào GPIO. COM7 là cổng PC tích hợp hiện tại; firmware không có khái niệm COM7. Java cấu hình cổng bằng `-Dpos.serial.port=COM7`.

USART2 IRQ chỉ nhận byte vào ring buffer và ghi trạng thái lỗi/overflow. Không parse JSON, không vẽ TFT, không chờ SPI hoặc gửi ACK trong IRQ. SysTick 1 ms phục vụ giới hạn 500 ms frame dở và 6000 ms mất SCREEN hợp lệ; IRQ USART có ưu tiên cao hơn SysTick để không mất byte trong render.

## Tiêu chí kiểm tra vật lý (chưa phải kết quả)

Xác nhận nguồn và GND trước nạp; đo clock SPI nếu nghi sai tốc độ; quan sát đủ góc panel để kiểm tra rotation/offset; xem glyph `Đặng Thị Mỹ, Cà phê sữa` để kiểm tra dấu. ACK đọc qua COM7 chỉ kiểm tra được MCU đã hoàn tất đường SPI, không thay kiểm tra ngoại quan TFT.
