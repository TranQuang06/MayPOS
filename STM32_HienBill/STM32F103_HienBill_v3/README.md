# STM32F103_HienBill_v3 — project chính

Import trực tiếp thư mục này bằng STM32CubeIDE → File → Import → General → Existing Projects into Workspace. Sau thay đổi ngoài IDE, chọn project → Refresh (F5) → Project → Clean… → Build Project. Không chọn nhầm project v4 trong workspace.

## Màn hình ST7789 240×320, dọc

`Core/Inc/st7789.h`: WIDTH=240, HEIGHT=320, X_SHIFT=0, Y_SHIFT=0, ROTATION=2. Rotation 2 không hoán đổi trục, giữ khung dọc. Cấu hình này đã có trước lần chỉnh bố cục; cần xác nhận chiều lắp thực tế trên bo mạch.

`Core/Src/bill_display.c` dùng font bitmap tiếng Việt 8×16. Lề trái/phải 8 px; vùng nội dung x=8..231, rộng 224 px, chứa 28 ký tự một dòng. Các tọa độ dưới đây là góc trên-trái của ô chữ, không phải baseline.

| Thành phần | Tọa độ / quy tắc |
| --- | --- |
| Tiêu đề | x=8; y=14 nếu tối đa 28 ký tự; dài hơn chia tại ký tự 28, y=6 và 22 |
| Trạng thái | x=8; y=56 nếu tối đa 28 ký tự; dài hơn chia tại ký tự 28, y=48 và 64 |
| Nhãn “Chi tiết” | x=8, y=86 |
| Số trang | y=86; canh phải tại x=232 (mép phải không bao gồm); tối đa `65535/65535` rộng 88 px, x=144 |
| 10 dòng chi tiết | x=8; y=104+16×i, i=0..9; dòng cuối chiếm y=248..263 |
| Nhãn “Tổng tiền” | x=8, y=267 |
| Đơn vị VND | x=208, y=267; tách khỏi số tiền khi dữ liệu có hậu tố ` VND` |
| Số tiền tối đa 14 ký tự | Font 16×32; y=284; canh phải tại x=232; đáy ô chữ y=315 |
| Số tiền 15–28 ký tự | Font 8×16; y=292; canh phải tại x=232 |
| Số tiền 29–40 ký tự | Font 8×16; chia tại ký tự 28; x=8, y=284 và 300; đáy dòng cuối y=315 |

Giữ nguyên màu sắc và các vùng dọc: đường viền y=43/103/264, vùng trạng thái y=44..83, vùng tổng tiền y=265..319. Xuống dòng theo số ký tự như mã cũ, không tự ngắt theo từ.

### Thay đổi so với bố cục cũ

Đã bỏ các mốc ngang theo màn 172 px: mép phải 166, vị trí VND 142, giới hạn hiển thị 20 ký tự và ngưỡng phóng to tiền 10 ký tự. Thay bằng hằng số suy ra từ chiều rộng màn, lề và kích thước font. Không tăng bộ đệm stripe: vẫn 240×8 pixel RGB565 (3840 byte).

Đã đồng bộ Java `BillProjection` và parser TFT lên **28 code point/dòng chi tiết**, tối đa10 dòng/trang; title/status/total vẫn40. Chiều rộng này đúng `(240 − 2×8)/8 = 28` ô font. Geometry/rotation và stripe3840 byte không đổi; `_Static_assert` buộc giới hạn parser khớp vùng renderer. Nạp firmware TFT mới và khởi chạy lại Java mới cùng nhau: Java cũ còn chia20; TFT cũ chỉ nhận20 sẽ NACK dòng21–28. Framing/wire1 và CRC`0x1021` giữ nguyên.

## Nhận dạng tự động cùng UART binary v1

Firmware trả lời chỉ đọc trên **USART2, 115200 8N1, không flow control**, cùng đường nhận SCREEN / trả ACK/NACK. Không tạo cổng UART hoặc protocol nghiệp vụ mới.

```text
POS_IDENTIFY <nonce>\n
POS_DEVICE 1 <nonce> STM32_TFT <device_id> 1\n
```

`<nonce>` phải đúng 32 ký tự hex **thường** (`0-9a-f`), một dấu cách như mẫu, LF thật kết thúc dòng, không CR hoặc trường dư. Có thể gửi trước một LF để bỏ dòng boot đang dở; dòng trống không trả lời. `<device_id>` đúng 24 ký tự hex **hoa**: `HAL_GetUIDw0()`, `HAL_GetUIDw1()`, `HAL_GetUIDw2()`, mỗi word đủ 8 chữ số kể cả số 0 đầu. Nguồn API thực tế: `Drivers/STM32F1xx_HAL_Driver/{Inc/stm32f1xx_hal.h,Src/stm32f1xx_hal.c}`; CMSIS `Drivers/CMSIS/Device/ST/STM32F1xx/Include/stm32f103xb.h` khai báo UID96 tại `0x1FFFF7E8`, các word cách nhau 4 byte. UID ổn định qua reset, không phải xác thực mật mã.

Phản hồi dài đúng 83 byte kể cả LF, không NUL. Parser dùng thêm bộ nonce 32 byte và trạng thái nhỏ, không heap; dòng sai/quá dài bị bỏ tới LF, timeout giữa byte 500 ms trả parser về idle. Sync binary `A5 5A` vẫn được nhận ngay cả sau dòng ASCII đang dở/sai. Khi decoder đang giữ frame binary, toàn bộ header/payload/CRC chỉ đi qua decoder binary: chuỗi giống query trong payload không tạo phản hồi nhận dạng, kể cả frame CRC sai. Discovery không render, không đổi mốc SCREEN/stale, không tạo ACK/NACK; CRC v1, NACK và thứ tự **render xong mới ACK** giữ nguyên. IRQ chỉ đẩy byte vào ring như trước; nhận dạng/truyền trả lời chạy từ `bill_app_poll()`, timeout TX hữu hạn 50 ms.

## Dây nối vật lý

Đối chiếu `main.c`, `main.h`, `stm32f1xx_hal_msp.c` của **v3/F103C8**, không dùng sơ đồ F411:

| Thiết bị | Nối vào STM32F103C8 |
| --- | --- |
| USB–UART **mức logic 3.3 V** TX | PA3 / USART2_RX |
| USB–UART RX | PA2 / USART2_TX |
| USB–UART GND | GND chung |
| ST-Link SWDIO / SWCLK / GND / VTref | PA13 / PA14 / GND / đường 3.3 V của target |
| ST7789 SCK / MOSI (SDA) | PA5 / PA7 |
| ST7789 CS / DC / RST | PA4 / PB0 / PB1 |

ST-Link dùng nạp/debug qua SWD, **không thay USB–UART** cho USART2. Không cần USB native PA11/PA12, CTS/RTS, DTR hoặc dây reset từ USB–UART. Không dùng RS-232 ±V hoặc tín hiệu UART 5 V. Cấp nguồn board/panel đúng định mức module và chung GND; không nối hai nguồn cấp vào nhau. VTref là tham chiếu điện áp, không mặc định ST-Link cấp nguồn. BL/backlight phụ thuộc module, firmware không khai báo GPIO BL. Giữ panel 240×320 và cấu hình chân/geometry hiện có.

Không mở/probe/reset/nạp board thật trước khi người vận hành xác nhận **không có phiên thanh toán paid/pending/chưa đối soát**. Cắm/mở cổng qua adapter/driver vẫn có thể gây reset; không bảo đảm tuyệt đối chỉ bằng việc không nối DTR/RTS.

## Build đúng project và công cụ

Makefile hiện có trong `Debug/` và `Release/`, dùng GNU Tools for STM32 **14.3.rel1**, Cortex-M3, `STM32F103xB`, soft-float, nano/nosys; Debug `-O0 -g3`, Release `-Os`. Linker là `STM32F103C8TX_FLASH.ld`. Các Makefile đang chứa đường dẫn linker tuyệt đối `D:\DoAnCoSo4\STM32_HienBill\STM32F103_HienBill_v3`: khi chuyển thư mục, import/refresh rồi regenerate bằng CubeIDE trước, không sửa cấu hình peripheral để chữa lỗi đường dẫn.

PowerShell, từ thư mục project này, với **STM32CubeIDE 2.2.0 đã cài tại máy đang làm việc** (các executable đã tìm thấy, không cần có sẵn trên PATH):

```powershell
$plugins = 'C:\ST\STM32CubeIDE_2.2.0\STM32CubeIDE\plugins'
$gcc = "$plugins\com.st.stm32cube.ide.mcu.externaltools.gnu-tools-for-stm32.14.3.rel1.win32_1.0.100.202602081740\tools\bin"
$make = "$plugins\com.st.stm32cube.ide.mcu.externaltools.make.win32_2.2.200.202604021615\tools\bin"
$env:PATH = "$gcc;$make;$env:PATH"
& "$make\make.exe" -C Debug clean
& "$make\make.exe" -C Debug -j2 all
& "$make\make.exe" -C Release clean
& "$make\make.exe" -C Release -j2 all
& "$gcc\arm-none-eabi-size.exe" Debug/STM32F103_HienBill_v3.elf Release/STM32F103_HienBill_v3.elf
```

Lệnh trên là hướng dẫn build, **không phải kết quả đã chạy cho thay đổi discovery**. `clean` riêng trước `all` để tránh race; không sửa các Makefile tự sinh. ELF đầu ra là `Debug/STM32F103_HienBill_v3.elf` và `Release/STM32F103_HienBill_v3.elf`. Nạp bằng STM32CubeIDE Run/Debug với ST-Link sau xác nhận an toàn; cần board + ST-Link thật, không thể suy ra PASS vật lý từ ELF.

### Kiểm chứng cần chạy sau tích hợp discovery

- Build cả Debug/Release, kiểm tra flash/RAM/stack còn trong giới hạn F103C8; không coi ELF cũ là kết quả build mới.
- Host harness biên dịch **chính** `Core/Src/bill_protocol.c` với `Core/Inc/bill_protocol.h` (không HAL/COM): query chia từng byte; nonce sai/thiếu/dư, CRLF, prefix nhiễu, dòng trống/quá dài; timeout và wrap tick; reset; query→binary và ASCII dở→binary; query trong payload FRAME đúng/sai CRC và frame chưa đủ; CRC/NACK/schema và recovery về SCREEN hợp lệ. Callback nhận dạng phải bằng 0 cho mọi payload-query; formatter UID phải giữ thứ tự/zero-padding và đúng 83 byte.

  Test hồi quy cố định nằm tại `tests/test_bill_protocol.c`, không HAL mock, không chạm cổng thật. Từ thư mục project, với **compiler C11 native** đã cài trên PATH (ví dụ GCC; không dùng `arm-none-eabi-gcc` để tạo chương trình host), chạy:

  ```powershell
  gcc -std=c11 -Wall -Wextra -Werror -ICore/Inc Core/Src/bill_protocol.c tests/test_bill_protocol.c -o "$env:TEMP\test_bill_protocol.exe"
  & "$env:TEMP\test_bill_protocol.exe"
  ```

  Máy này dùng Zig0.13 cache tại `$env:LOCALAPPDATA\MayPos\tools\ziglang-0.13.0\ziglang\zig.exe`: thay `gcc` bằng executable đó kèm `cc -target x86_64-windows-gnu`; C11/Wall/Wextra/Werror và hai source như trên. Đã build0/run0, output `bill_protocol discovery regressions: PASS`. Query nguyên vẹn trong envelope SCREEN CRC đúng phải NACK schema2/không nhận dạng vì LF/45 ký tự không thể nằm trong trường SCREEN hợp lệ; SCREEN đúng schema có title giống query vẫn ACK. Frame chưa đủ/CRC sai cũng không nhận dạng.

- Chỉ sau xác nhận an toàn, nối USB–UART và ST-Link như trên, nạp đúng v3; gửi nonce mới, đối chiếu UID với UID96 debugger; reset rồi kiểm tra UID không đổi. Gửi SCREEN binary hợp lệ/CRC sai để quan sát render trước ACK/NACK, rồi thử rút/cắm và Java tự tìm lại cổng mà không gửi nghiệp vụ tới cổng chưa nhận dạng.
- **Kết quả11/11 trước sửa CRC:** Debug/Release build exit0, Debug text31.552/data12/bss16.124 byte, Release text21.328/data12/bss16.124 byte; native round-trip/Java41/UI mô phỏng theo [§20](../../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#20-tự-nhận-dạng-uart-java-esp32-và-tft-f103-ngày-11112026). Chưa nạp/COM/panel thật ở lượt đó. Native C encode/decode dùng cùng hàm CRC nên không chứng minh CRC tương thích Java; lỗi được người dùng phát hiện và sửa riêng ở phần sau, không đổi kết quả lịch sử thành physicalPASS.


## Kiểm chứng bố cục trước discovery

- Clean/build v3 bằng STM32CubeIDE 2.2.0, ARM GCC 14.3.1: Debug và Release đều 0 lỗi, 0 cảnh báo; ELF nằm trong `Debug/` và `Release/`.
- Biên dịch chính `bill_display.c` và `bill_font.c`, chạy mã ARM trên Unicorn; chỉ thay đầu ra truyền màn hình bằng hàm thu pixel để quan sát. Không mô phỏng điện/SPI/DMA của bo mạch.
- 48 tình huống: độ dài tổng tiền 0..40; biên tiêu đề/trạng thái 0/1/28/29/40 kèm hậu tố VND; chờ kết nối và mất kết nối. Các trường hợp biên dùng đủ 10 dòng ×20 ký tự và số trang `65535/65535`.
- Kiểm tra các khung chữ không chồng nhau, nằm trong x=8..231/y=0..319, không ghi ngoài stripe buffer và gửi đủ 40 stripe cho mỗi khung hình; đã quan sát ảnh render từ pixel thực tế.

Chưa kiểm chứng trên màn hình vật lý. Nếu chữ bị xoay hoặc toàn bộ hình bị dịch/cắt sau khi nạp đúng ELF, cần kiểm tra chiều lắp, loại panel và offset thay vì dịch riêng từng nhãn.

## Sửa CRC khi đã nhận dạng nhưng TFT báo mất kết nối — 11/11/2026

Người dùng đã thử: Java nhận `STM32_TFT`/UID trên COM7 nhưng chờ ACK, TFT báo mất kết nối POS. Source `bill_crc16` dùng nhầm poly`0x0142`, khác Java `0x1021`. Query ASCII không có CRC nên vẫn nhận dạng được; SCREEN Java bị loại CRC trước render/ACK, sau6 giây không SCREEN hợp lệ thì firmware báo stale. Không chữa bằng tăng timeout hoặc lấy identity làm heartbeat SCREEN.

Đã sửa đúng **CRC-16/CCITT-FALSE**, thêm vector độc lập `123456789`→`0x29B1` trong `tests/test_bill_protocol.c`: trước sửa exit1 đúng assertion, sau sửa toàn bộ native regressions exit0. Thử liên ngôn ngữ bằng production Java `BillProjection.waiting()`/`UartProtocol` → C parser có discovery thật → C ACK → Java decoder: SCREEN/ACK seq111 đạt, không HAL/COM/SPI vật lý. Harness tạm được dọn; không sửa Java, ESP32, framing/wire version, pin hoặc geometry.

Build lại **Debug và Release exit0**: Debug text31.556/data12/bss16.124 byte; Release text21.328/data12/bss16.124 byte. ELF đã cập nhật ở `Debug/STM32F103_HienBill_v3.elf` và Release tương ứng. **Chưa nạp**: cần đối soát phiên tiền trước khi đóng app/monitor, rồi nạp đúng ELF mới qua ST-Link và mở lại Java; chỉ restart Java không thay CRC trong board. Đợi TFT `đã ACK SPI` và quan sát panel, không lấy ACK làm xác nhận tiền hoặc ảnh vật lý. Xem [nhật ký §21](../../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#21-sửa-crc-tft-khi-đã-nhận-dạng-nhưng-không-ack-ngày-11112026).


## Sửa ngắt dòng bill dọc — 11/11/2026

Người dùng xác nhận **màn dọc, cao320/rộng240** (cách gọi “dọc320×240”); không chuyển sang màn ngang. `st7789.h` đã đúng WIDTH240/HEIGHT320/ROTATION2, renderer đã có28 ô, nhưng Java và parser vẫn giới hạn20 nên chữ bị xuống dòng khi bên phải còn trống.

Đã đổi cả hai đầu thành28 code point sau NFC, không giảm font/lề, không cắt tên món/ghi chú hoặc đổi10 dòng/trang. Regression Java kiểm tra dòng28 và ký tự29 sang dòng kế; C nhận28 chữ Việt, NACK29 và phục hồi SCREEN sau đó. Native parser PASS, Maven20 tests hẹp PASS; Debug/Release build exit0, text/data/bss giữ Debug31.556/12/16.124, Release21.328/12/16.124 byte.

Đã đưa bill **production Java → frame UART → parser C → renderer bill_display.c/font thật → pixel RGB565 → PNG**, ACK trả lại production Java decoder hợp lệ. Bill mẫu14 dòng chia2 trang, dòng đầu28 ô; đã xem ảnh cả hai trang và biên10×28 ô với header/status/total40 ký tự. Ô28 vẫn hiện trên cả10 dòng, lề8 px nguyên,40 stripe/khung. Chỉ thay HAL handle/SPI sink trên host để thu pixel, không giả nội dung/font/renderer; không chứng minh panel/SPI vật lý.

Chưa nạp/mở COM thật. Sau đối soát phiên tiền, nạp lại `Debug/STM32F103_HienBill_v3.elf` (hoặc Release) và mở Java mới; **không cần nạp ESP32**. [Nhật ký §22](../../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#22-sửa-ngắt-dòng-bill-tft-dọc-ngày-11112026) ghi proof và giới hạn.

