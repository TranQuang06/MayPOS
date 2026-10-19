# Nhật ký kiểm chứng UART/TFT

## 19/10/2026 — phạm vi và trình tự

Người dùng duyệt hướng A, USB–UART COM7 và ST-Link đã nối. Đã hoàn tất tài liệu root, MayPos/doc và STM32_HienBill/doc trước khi bắt đầu code. Triển khai STM32 và Java theo cùng hợp đồng v1. Không đổi schema/RPC, không đăng nhập hosted hoặc ghi dữ liệu Supabase để thử màn hình.

## Môi trường quan sát

- STM32CubeIDE 2.2.0, ARM GCC 14.3.1, STM32CubeProgrammer 2.23.0.
- ST-Link SN `7`, firmware V2J48S7; SWD under-reset yêu cầu 1000 kHz, công cụ báo 950 kHz. MCU STM32F411xC/E, ID 0x431 Rev A, Flash 512 KiB, tham chiếu 3,23 V; đọc CPUID 0x410FC241.
- USB–UART Silicon Labs CP210x COM7, 115200/8N1.
- JDK21, Maven 3.9.9, jSerialComm 2.11.2; host C test bằng `python -m ziglang` 0.13.0.

## Kết quả build và nạp

| Đường kiểm chứng | Kết quả quan sát |
|---|---|
| Makefile ARM GCC | Thành công; Flash 16.696 B; RAM linker 28.536 B, gồm vùng dự phòng stack 8 KiB; text 16.684/data 12/bss 28.524 |
| CubeIDE headless Debug | `Build Finished. 0 errors, 0 warnings`; text 16.688/data 12/bss 28.524, chênh nhẹ do cấu hình build |
| Host C parser | `bill_protocol: all behavioral checks passed`, exit 0 |
| ST-Link flash bản cuối | Nạp build/STM32_HienBill.hex, `Download verified successfully`, reset MCU |
| Java `mvn verify` | BUILD SUCCESS; 21 tests, 0 failures/errors/skipped: Cart 8, Realtime 3, UART protocol 6, bill projection 4 |

CubeIDE headless phải dùng workspace ngoài thư mục project và import URI `file:/D:/DoAnCoSo4/STM32_HienBill/`. Lần đầu dùng đường D:/ như URI gặp `No file system is defined for scheme: D`; workspace nằm dưới project gặp invalid workspace. Các lỗi invocation đã được sửa, không phải firmware runtime.

Lần link đầu dùng CRT mặc định kéo `crt0 → exit → stdio → syscall` không cần thiết; CubeIDE ghi 4 errors/4 warnings dù tạo ELF. Đã sửa đúng runtime: `-nostartfiles`, giữ crti/crtbegin/crtend/crtn cho constructor hooks; không viết syscall giả hoặc tắt cảnh báo. Cả Makefile và CubeIDE build sau sửa thành công không cảnh báo. Firmware sau sửa đã được nạp/verify và chạy lại Java SerialSmoke thật.

Lần Java test đầu có assertion so sánh dạng text JSON (literal supplementary glyph với escape surrogate) thay vì nội dung Unicode. Đã bỏ assertion serialize hình thức và kiểm tra giữ nội dung sau giải mã JSON; chạy lại toàn bộ 21 tests đạt. Không sửa payload để chiều test.

## UART phần cứng thật

Script smoke tạm dùng pyserial mở COM7, gửi frame thật, xác minh CRC/sequence/type của phản hồi:

- SCREEN tiếng Việt, frame tách từng 7 byte, nhiều trang: ACK.
- Version/type không hỗ trợ: NACK reason 1.
- Field lạ/trùng; page=0/page>pages; 11 lines; line 21 code point; title 41 code point; UTF-8 overlong; surrogate đơn lẻ: NACK reason 2.
- Escape Unicode tiếng Việt và surrogate pair hợp lệ: ACK (ký tự ngoài font theo hợp đồng dùng `?`).
- CRC sai không phản hồi; frame hợp lệ tiếp theo ACK.
- Frame dở, chờ 650 ms rồi gửi lại: ACK frame mới; length 4097 bị bỏ, frame hợp lệ kế tiếp ACK.
- Hai frame ghép liền: nhận cả hai ACK đúng thứ tự 120/121 khi main vừa render vừa nhận UART.
- Payload đúng 4096 byte (JSON + khoảng trắng cuối): ACK; gửi lại cùng sequence: ACK.
- 100 cập nhật trang liên tiếp theo mô hình chờ ACK: tất cả ACK, khoảng 10,05 s trong lượt thử này. Đây là smoke tải giới hạn, không benchmark dài hạn hay bảo đảm mọi tốc độ.

Sau lượt tải: rx_bytes=73.339, ack_sent=146, nack_sent=11, rendered=146; uart_errors=0, ring_overflows=0, tx_errors=0. Counter là snapshot phiên thử trước lần nạp cuối, không phải giá trị cố định sau boot.

## Timeout và phục hồi được đọc bằng ST-Link

Đọc `bill_debug` bằng HOTPLUG, không reset MCU: sau SCREEN sequence1000, stale=0/stale_events=4; ngừng SCREEN 6,3 s, stale=1/stale_events=5, rendered giữ nguyên; gửi sequence1001 nhận ACK, stale trở về0. Không lỗi UART/ring/TX. Điều này chứng minh nhánh trạng thái timeout đã chạy; không thay ảnh panel chứng minh nội dung vật lý đã xóa.

Java production transport cũng được thử khi COM7 đang bị tiến trình smoke khác giữ: báo không mở được cổng hai lượt, sau giải phóng tự kết nối và hoàn tất ACK các trạng thái. Chưa thử rút USB vật lý giữa phiên hoặc mất nguồn MCU.

## Java và UI thực

`vn.pos.serial.SerialSmoke` dùng production SerialDisplay/BillProjection, không Config/credential/cloud: waiting → tất cả trang draft → pending → unknown → paid → new order, mỗi bước phải nhận ACK đúng nội dung/sequence. Exit0. Đã chạy lại sau lần flash cuối.

Harness JavaFX tạm mở PosWindow thật với URI loopback `https://127.0.0.1:1`, giỏ và receipt fixture RAM; không bypass Auth trong sản phẩm, không tạo đơn hosted. 18 kiểm tra UI/UART + 1 kiểm tra worker đóng (tổng19) đạt:

- Nhãn COM7/ACK hiện ở login và shell; nút tăng lượng thật cập nhật giỏ và TFT.
- Chuyển lịch sử không thay giỏ/ghi đè TFT; pending khóa nút, UNKNOWN không báo đã thanh toán.
- PAID dùng mã receipt; nút Đơn mới thật về chờ; về login xóa bill hiển thị nhưng giữ nháp RAM, dựng lại workspace xuất nháp trở lại.
- Worker nhả cổng khi đóng. Harness/scaffold đã được dọn sau kiểm chứng; sản phẩm không chứa demo login/fixture.

Đã xem [login UART](images/java-login-uart.png) và [UNKNOWN](images/java-unknown-uart.png). Phát hiện chữ UART login quá nhạt do dùng màu sidebar trên nền trắng; đã sửa CSS đúng bề mặt và chạy lại/quan sát ảnh sau sửa. Cảnh báo JavaFX `unnamed module` chỉ thuộc harness classpath; không có lỗi CSS quan sát được.

Đã biên dịch font C trên host và gọi chính `bill_font_glyph` để xem [bitmap tiếng Việt](images/font-host-preview.png); đây là preview font trên host, **không phải ảnh TFT**.

## Giới hạn còn lại

Không có luồng camera/ảnh panel từ môi trường điều khiển. **Chưa xác nhận ngoại quan TFT thật:** rotation/offset, màu, backlight, khả năng đọc dấu ở khoảng cách sử dụng. ACK chỉ chứng minh phần mềm hoàn tất đường SPI, không thay bằng chứng vật lý. Cần quan sát hoặc ảnh panel để nghiệm thu mục này; không gắn nhãn visual PASS.

Chưa thử rút/cắm USB vật lý, mất nguồn giữa frame, vận hành nhiều giờ hoặc mọi bo/panel. Không tái nghiệm thu thanh toán/bếp hosted, Android, Auth hoặc database từ các smoke UART/UI RAM này. Build/flash/protocol PASS không là toàn dự án PASS.

## Tối ưu UI sáng và nội dung UART — 19/10/2026

Theo yêu cầu mới, Java bỏ hai dòng đơn giá/thành tiền từng món; chỉ giữ lượng/tên/ghi chú và total. Test giữ đủ200 món/ghi chú2000 ký tự được cập nhật theo nội dung mới; test tiền tối đa xác nhận footer giữ999.999.999.999 VND trong khi body chỉ còn món. Maven verify:21 tests PASS, 0 failure/error.

Firmware UI sáng theo [thiết kế](06_Thiet_Ke_UI.md) đã build ARM GCC thành công không cảnh báo sau sửa kiểu unsigned của phép clipping. Flash22.224 B; RAM linker28.536 B (không tăng RAM so với renderer cũ). Đã nạp/verify ST-Link và reset chạy.

Smoke host biên dịch chính bill_display.c/bill_font.c/bill_protocol.c; adapter chỉ thu các stripe SPI. Đã quan sát7 trường hợp: [draft](images/ui-light-draft.png), [UNKNOWN](images/ui-light-unknown.png), [PAID](images/ui-light-paid.png), [biên40 ký tự/10 dòng/trang65535/tiền tối đa](images/ui-light-maximum.png), [total40 ký tự](images/ui-light-long-total.png), [mất kết nối](images/ui-light-stale.png), [chờ POS](images/ui-light-waiting.png). Mỗi frame thu đủ20 stripe×16 hàng, không vượt172×320; footer của draft/UNKNOWN cùng số tiền giống nhau. Tổng thường phóng2×, tổng dài hiển thị đủ. Đây là ảnh từ renderer host, không phải ảnh panel thật.

Sau nạp, COM7 bị ứng dụng MayPos đang mở chiếm: SerialSmoke độc lập không mở được cổng, timeout; pyserial trả Access is denied. Không tự dừng tiến trình hay bỏ phiên/giỏ của người dùng. Đọc RAM qua ST-Link cho thấy firmware mới đang nhận từ ứng dụng hiện hành: rx_bytes10.506, rendered34, ACK34, UART errors/ring overflow/TX errors đều0, stale0. Điều này chứng minh runtime firmware mới giao tiếp với phiên app đang mở; không chứng minh phiên đó đã nạp projection Java mới. Cần đóng/mở Java để sử dụng bản vừa build và giải phóng COM7 nếu chạy smoke độc lập.

Sau khi người dùng chọn đóng POS để kiểm tra, đã chạy lại SerialSmoke bằng bản Java vừa build trên COM7: exit0, nhận đủ ACK đúng SCREEN cho waiting/draft/pending/unknown/paid/new order. Với fixture smoke hiện có, draft gọn còn1 trang (trước tối ưu là2); đây là kết quả trên fixture đó, không phải giới hạn số món. COM7 được nhả sau smoke. Bước bị chặn trước đã được giải quyết, không dừng hoặc kill tiến trình người dùng.

Adapter/DLL smoke host đã dọn, ảnh bằng chứng được giữ. Ngoại quan TFT thật vẫn cần quan sát riêng; ACK hoặc ảnh host không thay nghiệm thu màu/backlight/độ rõ ngoài thực tế.

