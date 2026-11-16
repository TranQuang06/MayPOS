# Tài liệu test còi NRF24L01 — v2

## Đọc theo thứ tự

1. [Đấu nối và test phần cứng](DAU_NOI_VA_TEST.md): nguồn, chân GPIO, nút nhấn và các tình huống vận hành.
2. [Build và debug](BUILD_VA_DEBUG.md): đúng toolchain/chip, file nạp, Watch và chẩn đoán lỗi.
3. [Giao thức và sửa đổi](GIAO_THUC_VA_SUA_DOI.md): thanh ghi RF, payload byte, điểm cần đồng bộ khi modify.

## Firmware đã triển khai

- `TheRung_v2/main.c`: STM8S103F3P6 nhận RF, điều khiển còi active-high PD3, nút dừng PD4 độc lập RF, LED PB5 báo liên kết.
- `DockRung_v2/DockRung_v2`: STM32F103C8T6 phát ON bằng PA0, OFF bằng PA3; chống dội và phát theo cạnh nhấn, OFF ưu tiên; heartbeat/ACK và LED PC13 báo liên kết.
- Không sửa bộ phát STM8/bộ thu F411 tham khảo trong `TheRung/`.

## Kết quả kiểm chứng trên máy — 2026-10-29

| Hạng mục | Kết quả quan sát |
|---|---|
| STM8 Debug, Cosmic STM8 `+mods0 +debug +warn` | Compile/link và xuất Intel HEX thành công, không có cảnh báo trong output |
| Ảnh STM8 bản nhịp rung | 1704 byte tại `0x8000..0x86A7`; checksum từng record HEX hợp lệ; map báo stack 48 byte |
| STM32 Debug, STM32CubeIDE 2.2.0 / ARM GCC 14.3 | Build project F103: 0 errors, 0 warnings |
| STM32 `size` | text 10236, data 16, bss 1704 byte; bss gồm vùng heap/stack dự trữ của linker |
| Smoke bản LED trước thay đổi nhịp | 76 kiểm tra đạt: các biên mẫu nháy LED hai chip, tìm kiếm/mất/nối lại, heartbeat, ACK/MAX_RT, nút dừng, còi, parser, FIFO và timeout |
| Smoke bản nhịp rung mới | 70 kiểm tra đạt: biên thời gian hai chu kỳ, OFF và dừng cục bộ trong từng pha, không tự chạy lại, ON lặp, heartbeat và lỗi RF |

### Smoke thực sự chạy gì?

- STM32: chạy các hàm ứng dụng/driver từ **ELF ARM vừa build** bằng Unicorn Cortex-M3; các hàm HAL GPIO/SPI/tick/delay được thay bằng mô hình để đưa input và quan sát giao dịch.
- STM8: biên dịch **mã C receiver thực** bằng ARM GCC với header thanh ghi giả để chạy logic trong Unicorn. Đây **không phải giả lập tập lệnh STM8**, không đo timing Cosmic. Build Cosmic/HEX được thực hiện riêng.
- Mô hình NRF lưu thanh ghi, địa chỉ, FIFO và payload; chạy khởi tạo/readback, giới hạn ba gói mỗi lần polling, lấy payload thật do driver STM32 phát đưa vào đường nhận STM8 để quan sát PD3.
- Các trường hợp đã chạy cho bản LED: mẫu LED tại từng biên 80/125/160/240/250/500 ms; boot WAITING; không có peer tới 2000 ms thành LOST; thiếu ACK không chốt lỗi SPI; heartbeat khi có ACK thành CONNECTED và tự nối lại sau mất RF; tràn tick; lỗi SPI và timeout hoàn tất phát; cấu hình Auto-ACK/retry; phiên bản cũ/gói sai bị loại; ON/OFF thực từ sender qua FIFO receiver; heartbeat không thay còi hoặc lệnh gần nhất; STOP raw/giữ nút/thả ổn định; FIFO giới hạn ba gói; nhấn đồng thời ưu tiên OFF và không phát ON khi thả B mà giữ A.
- Harness và workspace mô phỏng dùng tạm, không thêm vào source firmware.

### Kết quả phần cứng và giới hạn

Người dùng đã báo **debug phần cứng thành công** với bản LED PB5 trước thay đổi nhịp rung. Đây là kết quả do người dùng xác nhận, không phải phép đo tự động của trợ lý; chưa có số đo timing/điều kiện RF chi tiết.

Bản nhịp rung mới đã build Cosmic và smoke mã C với thanh ghi giả, mô phỏng các bước TIM4 100 µs qua tràn counter. Chưa có xác nhận phần cứng cho nhịp 200/200/800 ms mới; cần nạp lại STM8 và đo PD3 trên board.

File để thử trên board:

- `TheRung_v2/Debug/therung_v2.hex` — STM8.
- `DockRung_v2/DockRung_v2/Debug/DockRung_v2.elf` — STM32 debug.
- `DockRung_v2/DockRung_v2/Debug/DockRung_v2.hex` — STM32 Intel HEX đã tạo từ ELF của lần build này.

Sau khi sửa mã phải build và xuất lại HEX. Chạy checklist trong tài liệu đấu nối; khi ghi kết quả phần cứng, ghi thêm phiên bản firmware, nguồn cấp, loại module, khoảng cách và phép đo PD4→PD3.

## Thay đổi bản LED

- LED PB5 STM8 (true open-drain) và PC13 STM32, active-low, nháy không blocking; không thay chân còi/nút/RF cũ. PB5 đã sửa lại từ thông tin PA3 ban đầu.
- Kiểm chứng sửa PB5 trước thay đổi nhịp: build/link Cosmic, smoke cấu hình open-drain và 9 mốc nháy đạt; người dùng sau đó xác nhận debug phần cứng thành công.
- Giao thức payload tăng từ `0x01` lên `0x02`, thêm HEARTBEAT=2 và Auto-ACK pipe 0; cần nạp lại cả hai board.
- STM32 dò bằng heartbeat mỗi 500 ms; timeout liên kết 2000 ms. Thiếu ACK được xử lý như mất peer, không buộc reset radio; lỗi SPI/radio thật vẫn chốt lỗi.
- LED phản ánh hoạt động liên kết RF, không phản hồi trạng thái còi; mất liên kết chỉ đổi LED, không thay đổi còi.

## Thay đổi nhịp rung

- STM8 rung ba nhịp 200 ms, nghỉ giữa nhịp 200 ms, sau nhịp ba nghỉ 800 ms; chu kỳ 1800 ms, xử lý không blocking.
- ON khởi động từ nhịp đầu khi đã dừng; ON lặp không reset pha. OFF/PD4 dừng cả chu kỳ, không chỉ tắt tạm mức PD3. Heartbeat không khởi động lại chu kỳ.
- `alarm_on` nay là trạng thái bật chế độ rung; thêm `buzzer_active` cho mức PD3 tức thời. STM32 và giao thức RF giữ nguyên, chỉ nạp lại STM8.
