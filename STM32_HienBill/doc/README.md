# STM32 hiển thị hóa đơn qua UART

Firmware hướng A đã triển khai: Java POS → USB-UART → STM32F411CEU6 → ST7789. Phạm vi chỉ bản sao hiển thị khách, không đổi Supabase/bếp/xác nhận tiền. Build Makefile và CubeIDE, nạp ST-Link, UART COM7 và UI Java đã kiểm chứng; [kết quả/giới hạn](05_Kiem_Chung.md). Ngoại quan panel TFT chưa có ảnh xác nhận, không suy từ ACK.

## Thứ tự đọc

1. [Cấu hình phần cứng](01_Cau_Hinh_Phan_Cung.md): dây, nguồn, clock, pin và thông số panel.
2. [Giao thức UART chuẩn](02_Giao_Thuc_UART.md): tài liệu quyết định duy nhất cho frame, schema, ACK/NACK, timeout và lifecycle.
3. [Kiến trúc firmware](03_Kien_Truc_Firmware.md): RX IRQ, parser không heap, render tiếng Việt và mất kết nối.
4. [Build, debug và nâng cấp](04_Build_Debug_Nang_Cap.md): CubeIDE/GCC, tái tạo font, host smoke và nạp bằng ST-Link.
5. [Kiểm chứng](05_Kiem_Chung.md): chủ tích hợp ghi lệnh, kết quả thực tế và giới hạn quan sát.
6. [Thiết kế UI sáng 172×320](06_Thiet_Ke_UI.md): vùng dữ liệu, màu, font và tổng tiền cố định.

## Ranh giới và nguyên tắc

- Giữ nguyên `SPI_TFT7789/` và `UART/` làm tài liệu tham chiếu; không mang benchmark hoặc `Debug/` sinh sẵn vào firmware hóa đơn.
- `.ioc` là cấu hình phần cứng; các phần mở rộng trong file Cube nằm trong `USER CODE` để tái sinh không xóa logic ứng dụng. Parser, font và màn hình là module riêng.
- Không cấp phát heap, không framebuffer 172×320. Mọi vùng nhận và chuỗi có giới hạn cố định theo hợp đồng.
- Chuỗi được Java chuẩn hóa NFC. Firmware hiển thị ASCII in được và chữ Việt tiền tổ hợp; ký tự không có glyph hiện `?`, không bỏ dấu thay cho việc hỗ trợ tiếng Việt.
- Chỉ ACK sau khi dữ liệu JSON hợp lệ và SPI đã hoàn tất ghi cả trang. ACK không chứng minh panel đúng màu/hướng, không xác nhận thanh toán.
- Không có ghi dữ liệu hosted, không có truy cập mạng trong firmware.
