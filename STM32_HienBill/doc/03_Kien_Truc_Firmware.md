# Kiến trúc firmware

## Luồng dữ liệu

`USART2 IRQ → ring RX → vòng lặp main → frame decoder → SCREEN JSON parser → render ST7789 → ACK/NACK`.

Hợp đồng chi tiết thuộc [02_Giao_Thuc_UART.md](02_Giao_Thuc_UART.md); tài liệu này không tạo biến thể giao thức. Parser độc lập HAL để cùng source có thể chạy trên host. Mọi buffer có kích thước cố định, không dùng malloc, JSON DOM hoặc số thực.

## Nhận và phục hồi

- IRQ nhận byte vào ring SPSC; producer là IRQ, consumer là main. Lỗi UART và overflow đánh dấu để main bỏ frame dở, khôi phục nhận và tìm sync mới. Không cho byte bị mất tạo thành SCREEN hợp lệ.
- Frame `A5 5A`, version/type/sequence/length, payload tối đa 4096 byte, CRC-16/CCITT-FALSE từ version tới hết payload. Length quá giới hạn hoặc CRC sai: không phản hồi; tiếp tục tìm sync. Parser giữ khả năng tìm lại frame sau dữ liệu hỏng, kể cả sync có trong vùng vừa thất bại.
- Byte đến chia nhỏ hoặc nhiều frame liền nhau đều hợp lệ. Frame đang nhận mà không hoàn tất trong cửa sổ 500 ms giữa các phần nhận bị bỏ; sử dụng phép trừ tick unsigned để qua được wrap tick.
- Frame CRC đúng nhưng version/type không hỗ trợ: NACK reason 1. SCREEN CRC đúng nhưng JSON/schema sai: NACK reason 2. Sequence được phản hồi nguyên trạng, không dùng làm khóa chống trùng; gửi lại cùng sequence vẫn render.

## JSON và Unicode

Schema đúng sáu trường `title`, `status`, `total`, `page`, `pages`, `lines`, thứ tự bất kỳ. Từ chối thiếu/trùng/lạ, trailing JSON, số ngoài 1..65535, page lớn hơn pages, trên 10 dòng. Title/status/total tối đa 40 code point, mỗi line tối đa 20. Parser hỗ trợ escape JSON chuẩn, `\uXXXX` và surrogate pair hợp lệ; từ chối UTF-8 overlong, surrogate đơn lẻ, code point ngoài Unicode, ký tự điều khiển không thể hiển thị. Không dùng byte count thay Unicode count. Code point không thuộc font vẫn là JSON hợp lệ và được thay glyph `?` khi vẽ.

## Render và phản hồi

UI sáng theo [06_Thiet_Ke_UI.md](06_Thiet_Ke_UI.md): tiêu đề0..43, trạng thái44..83, nhãn chi tiết/trang84..103, 10 dòng món104..263, tổng tiền265..319. Font8×16, số tiền thường phóng2×; tiền dài dùng font gốc không cắt. Java chỉ gửi lượng/tên/ghi chú, tiền chỉ trong total. Mỗi trang phủ đủ pixel bằng stripe172×16 với nền trắng/xám/xanh nhạt, chữ đậm và màu cảnh báo rõ; không clear dư hoặc framebuffer. MCU chỉ trình bày, không tính tiền/suy trạng thái nghiệp vụ từ màu. Font/license và lookup tiếng Việt giữ nguyên.

Driver ST7789 dùng DMA2 Stream3 Channel3 và polling; hoàn tất DMA rồi chờ SPI không busy trước khi coi trang đã gửi xong. Chỉ main gọi driver. Khi render thành công, cập nhật mốc SCREEN hợp lệ và gửi ACK type 0x80, payload rỗng, sequence tương ứng. Lỗi truyền SPI không được biến thành ACK thành công. NACK chỉ báo lỗi protocol/schema, không giả làm mã lỗi phần cứng.

## Trạng thái chờ/mất kết nối

Khởi động hiển thị chờ POS. Nếu 6000 ms không có SCREEN hợp lệ đã render, xóa hóa đơn cũ và hiển thị `Mất kết nối POS` một lần; không xóa lặp mỗi vòng. Frame lỗi không gia hạn mốc. SCREEN hợp lệ kế tiếp thay màn mất kết nối và khôi phục ACK bình thường. Giỏ rỗng/logout/new order là snapshot chờ do Java gửi, không suy luận nghiệp vụ từ sequence hoặc timeout.

## Khả năng kiểm chứng

Host test tập trung CRC vector, schema/Unicode, frame split/concat, CRC/length sai, timeout và resync. Kiểm tra thật cần đọc ACK COM7 và quan sát panel riêng. Không chạy benchmark tham chiếu; không lẫn số đo đã chạy với tiêu chí dự kiến. Các kết quả thực tế do chủ tích hợp ghi trong `05_Kiem_Chung.md`.
