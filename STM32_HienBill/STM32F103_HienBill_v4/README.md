# STM32F103_HienBill_v4

## Mở và build bằng STM32CubeIDE

Project root là thư mục chứa README này, `.project`, `.cproject`, `Core/`, `Drivers/`, `STM32F103_HienBill_v4.ioc` và `STM32F103C8TX_FLASH.ld`. Đã bỏ cấp thư mục `STM32F103_HienBill_v4/STM32F103_HienBill_v4/` bị lồng trước đây. Không sửa dự án v2.

1. Nếu workspace đang có project v4 trỏ tới đường dẫn lồng cũ: nhấp phải project → **Delete**, **không chọn “Delete project contents on disk”**. Chỉ bỏ đăng ký project cũ khỏi workspace.
2. Chọn **File → Import → General → Existing Projects into Workspace**.
3. Chọn **Select root directory** là thư mục `STM32F103_HienBill_v4` chứa file này. Chọn project `STM32F103_HienBill_v4`, bỏ chọn **Copy projects into workspace**, rồi **Finish**.
4. Nhấp phải project → **Build Configurations → Set Active → Debug** (hoặc **Release**).
5. Chọn **Project → Clean…**, chọn đúng project v4. Sau đó nhấp phải project → **Build Project**.
6. Kết quả: `Debug/STM32F103_HienBill_v4.elf` hoặc `Release/STM32F103_HienBill_v4.elf`.

Không import thư mục cha chứa đồng thời v1/v2/v3/v4 thành một project firmware. File `.project` ở thư mục cha không đi kèm `.cproject` tại đó; project v4 đầy đủ nằm trong thư mục này. Không cần Generate Code để build mã nguồn hiện có. `Debug/` và `Release/` là đầu ra được IDE sinh lại; không sửa makefile bên trong bằng tay.

## Nguyên nhân và thay đổi

Build trước khi sửa báo 78 lỗi, 1 cảnh báo, bắt đầu từ `unknown type name 'UART_HandleTypeDef'` và `unknown type name 'SPI_HandleTypeDef'`.

- `Core/Inc/stm32f1xx_hal_conf.h` chưa bật HAL SPI/UART: đã bật hai module.
- Thiếu `stm32f1xx_hal_spi.c/.h` và `stm32f1xx_hal_uart.c/.h`: đã bổ sung nguyên bản từ `STM32F103_HienBill_v2/Drivers/STM32F1xx_HAL_Driver/`.
- MSP còn là mẫu mặc định: đã bổ sung clock, GPIO, DMA SPI1 và UART theo dự án gốc; giữ SWD để nạp/debug.
- Thiếu ngắt USART2: đã bổ sung handler gọi `HAL_UART_IRQHandler(&huart2)` và khai báo tương ứng.
- Bỏ các macro chân TFT bị khai báo lặp trong `main.h`.
- `.ioc` trước đó chỉ có SYS/RCC/NVIC, không khớp `main.c`: đã khai báo SPI1, USART2, DMA, GPIO TFT, SWD và clock HSI/2 ×16 = 64 MHz theo mã nguồn. DMA màn hình dùng polling, không bật IRQ DMA.

## Cấu hình phần cứng theo mã nguồn

| Chức năng | Chân / cấu hình |
| --- | --- |
| SPI1 SCK / MOSI | PA5 / PA7, half-duplex master, prescaler 4 |
| TFT CS / DC / RST | PA4 / PB0 / PB1 |
| USART2 TX / RX | PA2 / PA3, 115200, 8N1, ngắt RX |
| SPI1 TX DMA | DMA1 Channel3, memory increment, halfword, normal, priority high |
| SWD | PA13 / PA14 |
| SYSCLK / APB1 / APB2 | 64 / 32 / 64 MHz |

## Kiểm chứng

Đã import vào workspace riêng và clean/build bằng STM32CubeIDE 2.2.0, ARM GCC 14.3.1: Debug và Release đều **0 errors, 0 warnings**, tạo được ELF cho STM32F103C8Tx, linker script Flash 64 KiB / RAM 20 KiB.

Chưa kiểm chứng nạp/chạy trên bo mạch hoặc thao tác Generate Code từ `.ioc`. Build thành công không xác nhận dây nối và màn hình/UART hoạt động thực tế.

## Lỗi thiếu driver khi build v3

Nếu Console ghi `CDT Build Console [STM32F103_HienBill_v3]` thì IDE đang build v3, không phải v4. V3 đã bật HAL SPI/UART nhưng thiếu bốn file driver; đã bổ sung `Inc/stm32f1xx_hal_spi.h`, `Inc/stm32f1xx_hal_uart.h`, `Src/stm32f1xx_hal_spi.c`, `Src/stm32f1xx_hal_uart.c` trong `STM32F103_HienBill_v3/Drivers/STM32F1xx_HAL_Driver/` từ bản v4. Clean/build Debug của v3 bằng CubeIDE 2.2.0 thành công, 0 lỗi, 0 cảnh báo.

Sau khi có thay đổi file ngoài IDE: chọn project cần build → **Refresh (F5)** → **Project → Clean…** → nhấp phải đúng project → **Build Project**. Không bỏ `HAL_SPI_MODULE_ENABLED` để né lỗi thiếu header.
