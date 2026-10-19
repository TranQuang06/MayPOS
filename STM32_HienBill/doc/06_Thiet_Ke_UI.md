# UI hóa đơn sáng — màn dọc 172×320

## Mục tiêu

Khách nhìn nhanh số lượng/tên món, trạng thái và tổng tiền. Java bỏ hai dòng Giá/Tiền từng món khỏi UART; không bỏ tên món, số lượng hoặc ghi chú, không đổi giá/snapshot thanh toán trong POS. Tổng tiền chỉ nằm trong trường total và vùng footer. Giao thức v1 giữ nguyên.

## Bố cục theo pixel

| Vùng | Y | Nội dung |
|---|---|---|
| Tiêu đề | 0–43 | Vạch xanh ngọc đầu màn; mã đơn/tiêu đề tối đa2 dòng, chữ xanh đậm |
| Trạng thái | 44–83 | Nền xanh nhạt; chưa rõ thanh toán màu hổ phách; mất kết nối màu đỏ nhạt. Luôn có nhãn chữ, không chỉ màu |
| Điều hướng trang | 84–103 | Chi tiết bên trái, chỉ số trang bên phải; đủ cả 65535/65535 |
| Nội dung | 104–263 | 10 dòng×16px, lề6px; lượng/tên món và ghi chú, nền xen kẽ trắng/xám nhạt để dò dòng |
| Tổng tiền cố định | 265–319 | Tổng tiền bên trái, VND bên phải; số tiền căn phải, không bị nội dung đẩy khỏi màn |

Font gốc Bill Mono8×16, mỗi dòng20 glyph. Tiêu đề/trạng thái dài có2 dòng, không chồng lên nội dung. Tiền đuôi ` VND` tách đơn vị lên dòng nhãn; số≤10 glyph được phóng nearest-neighbor2× thành16×32. Số dài dùng8×16 để giữ đủ, kể cả999.999.999.999. Chuỗi total dài tối đa40 code point vẫn có2 dòng dự phòng, không cắt. Mất kết nối không giữ tổng tiền cũ, hiện `--` và hướng dẫn kiểm tra kết nối.

## Màu sắc

| Token | RGB888 | Vai trò |
|---|---|---|
| Surface / Canvas | #FFFFFF / #F3F6F8 | Nền và dòng xen kẽ |
| Ink / Muted | #182C35 / #566873 | Tên món và nhãn phụ |
| Deep / Jade | #123E3A / #087F72 | Mã đơn, tổng tiền và điểm nhấn |
| JadeLight / Border | #E4F4EE / #D1DDE2 | Trạng thái/footer và phân vùng |
| Amber / AmberLight | #9A5B08 / #FFF2DC | Chưa rõ thanh toán |
| Error / ErrorLight | #AA303D / #FCEEF0 | Mất kết nối |

Firmware chuyển sang RGB565; màu thực tế phụ thuộc panel/backlight, ảnh host không nghiệm thu màu phần cứng. Không gradient, bóng, icon nhỏ hay khung trang trí chiếm chỗ đọc món. Nhịp nhìn là mã đơn → trạng thái → món → tổng tiền; footer là điểm nhấn chính.

## Kiến trúc và nâng cấp

`Core/Src/bill_display.c` sở hữu palette, phân vùng, bố trí TextRow và scale. Vẫn dựng stripe172×16 rồi DMA/poll theo driver hiện có; không thêm framebuffer hoặc heap. Glyph vẽ trong suốt lên nền vùng, clipping đúng khi chữ phóng2× cắt qua stripe. Main chỉ ACK sau đủ20 stripe. Parser/CRC/UART/timeout không đổi.

Java `BillProjection.from` chỉ append lượng×tên rồi ghi chú. Những trang nội dung không chứa thông tin giá từng món; tổng lấy receipt khi PAID, giỏ khi chưa PAID. Món dài vẫn chia đủ dòng, tất cả trang giữ total cố định. Nếu sau này muốn nhóm ghi chú hoặc phân biệt món với dòng nối bằng cấu trúc riêng, cần quyết định schema mới, không đoán từ tên món có ký tự đặc biệt.

## Kiểm chứng

Kết quả build, ảnh chụp từ renderer C thực trên host và kiểm tra COM7 sau nạp ghi tại [05_Kiem_Chung.md](05_Kiem_Chung.md). Ảnh host được tạo bằng chính bill_display.c/bill_font.c/bill_protocol.c, adapter chỉ thu pixel SPI; không phải mock bố cục vẽ lại bằng Python và không là ảnh TFT vật lý.
