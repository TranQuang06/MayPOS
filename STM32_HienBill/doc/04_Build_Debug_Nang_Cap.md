# Build, debug và nâng cấp

## Toolchain đích

STM32CubeIDE / GCC ARM Embedded, MCU `STM32F411xE`, Cortex-M4F, Thumb, FPU fpv4-sp-d16 hard-float. STM32Cube FW_F4 V1.28.3 và HAL/CMSIS đã có trong project. Không dùng EWARM làm đường build chính. File `.ioc` chọn STM32CubeIDE, giữ USER CODE và Serial Wire.

Project lưu startup GCC, linker Flash512 KiB/RAM128 KiB, `.project`/`.cproject`, Makefile độc lập. Makefile output `build/`; CubeIDE Debug output `Debug/`. Đều là artifact không commit. Font C đã sinh nên build không cần Python/Pillow/font Windows. Không copy binary benchmark. Runtime dùng `-nostartfiles` và crti/crtbegin/crtend/crtn: Reset_Handler STM32 sở hữu startup, giữ constructor hooks nhưng không kéo hosted crt0/exit/stdio/syscall.

## Lệnh build và nạp

Chủ tích hợp xác định đường dẫn ARM GCC và make đã cài, không hardcode đường máy phát triển vào source:

```powershell
# Từ thư mục STM32_HienBill; ARM_GCC là thư mục chứa arm-none-eabi-gcc.exe
& $make -f Makefile ARM_GCC="$armGccBin" all
& $make -f Makefile ARM_GCC="$armGccBin" clean
```

Artifacts: `build/STM32_HienBill.elf`, `.hex`, `.bin`, `.map`. `arm-none-eabi-size` trong build báo Flash/RAM thực; cần kiểm tra không vượt thiết bị và stack dự phòng. Có thể import Existing Projects into Workspace trong CubeIDE rồi build/debug project. Không coi command liệt kê ở đây là đã chạy; kết quả ghi riêng.

CubeIDE headless cần workspace **ngoài project**, import bằng URI file trên Windows, ví dụ:

```powershell
& $cubeIDE -nosplash --launcher.suppressErrors -application org.eclipse.cdt.managedbuilder.core.headlessbuild -data "$env:TEMP/MayPos-CubeIDE-workspace" -import "file:/D:/DoAnCoSo4/STM32_HienBill/" -build STM32_HienBill/Debug
& $programmer -c port=SWD sn=7 mode=UR freq=1000 -d build/STM32_HienBill.hex -v -rst
```

`$cubeIDE` là stm32cubeidec.exe, `$programmer` là STM32_Programmer_CLI.exe. Thay đường project/probe SN cho máy khác. Mở ELF từ đúng đường build đã chọn khi debug; địa chỉ debug RAM không cố định qua các lần link, lấy từ map/symbol ELF mới. Không giữ probe trong reset hoặc breakpoint khi đánh giá timeout.

## Tái sinh từ CubeMX/CubeIDE

1. Mở `STM32_HienBill.ioc`, giữ firmware package đã ghi, kiểm tra USART2 115200, SPI1 prescaler 4, DMA2 Stream3 Channel3, clock 100 MHz, SWD PA13/PA14.
2. Generate Code với Keep User Code. Không đổi sang EWARM.
3. Giữ module parser/font/màn hình độc lập và các lời gọi trong USER CODE. So sánh cấu hình code sinh với tài liệu phần cứng trước build; DMA không cần ISR vì driver polling.
4. Makefile liệt kê HAL cần thiết; bật peripheral mới phải cập nhật có chủ đích. Sau regenerate, giữ linker Other flags cho cả Debug/Release: `-nostartfiles -l:crti.o -l:crtbegin.o -l:crtend.o -l:crtn.o`. Không sửa bằng syscall no-op/tắt warning; runtime mặc định kéo crt0/exit không cần thiết có thể khiến CubeIDE báo lỗi. Build và smoke lại sau mỗi thay đổi cấu hình.

## Font tiếng Việt

Font **Bill Mono 8x16** lấy 229 glyph bitmap nguyên trạng từ **GNU Unifont 16.0.04** (31/05/2025): ASCII in được và toàn bộ chữ Việt tiền tổ hợp, gồm Đ/đ. Bản subset `.hex` là nguồn duy trì, glyph đã có baseline 8×16 gốc nên không raster hóa font Windows hoặc phụ thuộc Pillow. Lookup nhị phân, chỉ ký tự ngoài font mới dùng `?`.

Nguồn upstream: [bitmap gốc](https://unifoundry.com/pub/unifont/unifont-16.0.04/font-builds/unifont-16.0.04.hex.gz), [release nguồn/license](https://unifoundry.com/pub/unifont/unifont-16.0.04/unifont-16.0.04.tar.gz). Phân phối subset/glyph theo **SIL Open Font License 1.1**; giữ `tools/fonts/OFL-1.1.txt`, `COPYING`, `UPSTREAM-README.txt`, `PROVENANCE.txt` cùng artifact font. Không đổi giấy phép phần font sang giấy phép firmware.

`python tools/generate_font.py` (Python 3, chỉ thư viện chuẩn) sinh lại `Core/Src/bill_font.c` từ `tools/fonts/bill-mono-8x16.hex`; có `--font`/`--output` để chỉ đường dẫn. Script kiểm tra SHA256 nguồn, đủ 229 code point, mỗi glyph 16 byte. SHA256 subset sau chuẩn hóa newline: `7a93d6cfe599ea94bc7d188e9f698e013dc7dabf0c340bdd5c249d70f2dab70d`. Build thông thường dùng C đã sinh, không tải mạng/font OS. Khi thay glyph phải cập nhật nguồn/provenance có chủ đích và kiểm tra dấu kép trên TFT.

## Host parser và debug

Parser không include HAL. Chủ tích hợp biên dịch `tests/test_bill_protocol.c` với `Core/Src/bill_protocol.c`, include `Core/Inc`, bằng C compiler host; chạy executable để kiểm tra CRC/schema/Unicode/frame/timeout. Firmware worker không chạy build/test giữa lúc tích hợp.

Ví dụ dùng compiler host đã có trong môi trường tích hợp (từ thư mục project):

```powershell
python -m ziglang cc -std=c11 -Wall -Wextra -ICore/Inc tests/test_bill_protocol.c Core/Src/bill_protocol.c -o build/test_bill_protocol.exe
& ./build/test_bill_protocol.exe
```

Tạo thư mục `build` trước lệnh host nếu chưa build MCU. Các global có thể watch bằng ST-Link: `bill_debug` (`rx_bytes`, `uart_errors`, `ring_overflows`, `ack_sent`, `nack_sent`, `tx_errors`, `rendered`, `stale_events`, `last_screen_ms`, `stale`, `last_sequence`) và `bill_decoder` (`used`, `crc_errors`, `length_errors`, `timeouts`, `valid_frames`, `schema_errors`). `valid_frames` chỉ đếm parser; `rendered`/`ack_sent` là các bước riêng. SPI/DMA lỗi vào `Error_Handler`, không giả ACK/NACK schema.

ST-Link: nối SWDIO/SWCLK/GND/VTref, chọn STM32F411CEUx trong CubeIDE hoặc STM32CubeProgrammer, nạp `.elf`/`.hex`; reset chạy. Khi debug, breakpoint lâu làm PC timeout là bình thường, không dùng phiên dừng debugger để kết luận UART hỏng. Watch ring overflow, lỗi UART, state/length của decoder, tick SCREEN hợp lệ; không print debug lên USART2 vì đây là đường protocol nhị phân. Dùng ST-Link và memory watch cho chẩn đoán.

Sau nạp: chủ tích hợp gửi frame hợp lệ trên COM7, kiểm tra ACK đúng CRC/sequence, gửi lỗi để kiểm tra NACK/drop, ngắt heartbeat quá 6 giây, rồi nối lại. Quan sát TFT tiếng Việt, rotation/offset và toàn bộ nội dung riêng; ACK không là visual PASS. Không sửa Supabase hoặc replay lệnh thanh toán để thử hiển thị.
