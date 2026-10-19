# Giao thức UART hiển thị hóa đơn — phiên bản 1

Ngày quyết định: 19/10/2026. Trạng thái: được triển khai theo hướng A người dùng duyệt; các kết quả chạy thật phải ghi riêng tại `05_Kiem_Chung.md`.

## Ranh giới

Java POS là chủ dữ liệu hiển thị; STM32 không xác nhận tiền, không gọi Supabase, không điều khiển bếp/thẻ. UART lỗi không khóa bán hàng. COM7 là cổng người dùng đã nối trong lần tích hợp; cấu hình được đổi qua `-Dpos.serial.port=COM7`, không rải COM7 trong source. Cổng mặc định COM7, baud 115200, 8 data bits, no parity, 1 stop bit, no flow control.

## Frame nhị phân

Mọi số nhiều byte little-endian. Frame: `A5 5A | version:u8 | type:u8 | sequence:u32 | length:u16 | payload:length bytes | crc:u16`.

- Version = 1. Payload tối đa 4096 byte. Header trước payload dài 10 byte.
- CRC-16/CCITT-FALSE: polynomial 0x1021, initial 0xFFFF, không reflect, xorout 0; tính từ version đến hết payload, không tính A5 5A hoặc CRC. Vector chuẩn ASCII `123456789` có CRC 0x29B1.
- Type 1 SCREEN: payload JSON UTF-8 như bên dưới.
- Type 0x80 ACK: payload rỗng; cùng sequence. Nghĩa: frame SCREEN hợp lệ và driver đã hoàn tất ghi trang lên SPI; không là bằng chứng hình ảnh panel hoặc xác nhận thanh toán.
- Type 0x81 NACK: payload một byte: 1=version/type không hỗ trợ, 2=payload/schema không hợp lệ. Frame sai CRC hoặc quá dài bị bỏ; không ACK. Sender timeout và gửi lại trạng thái mới nhất.
- Nhận byte liên tục, có thể chia frame hoặc ghép nhiều frame trong một lần đọc. Không dùng NUL/newline làm dấu cuối. Header/payload dở dang quá 500 ms phải được bỏ để tìm frame tiếp theo. Sau lỗi CRC, bộ giải mã tìm lại sync, không coi byte payload là dữ liệu hiển thị.

## SCREEN

```json
{"title":"DH20261019-0001","status":"Đã thanh toán","total":"120.000 VND","page":1,"pages":2,"lines":["2 x Cà phê sữa","1 x Trà đào cam sả","Ghi chú:","Ít đường, không đá"]}
```

- Chỉ sáu trường trên; title/status/total là chuỗi, page/pages là số nguyên 1..65535, page <= pages; lines là mảng 0..10 chuỗi. Không duplicate field hoặc trường lạ. Thứ tự trường tùy ý, escape JSON tiêu chuẩn được hỗ trợ. Không chấp nhận ký tự điều khiển hiển thị.
- title/status/total tối đa 40 Unicode code point, mỗi line tối đa 20 code point. Java chuẩn hóa NFC, chia dòng trước khi gửi. Tất cả tiền nguyên đồng; Java định dạng tiền từ BigDecimal, STM32 chỉ hiển thị chuỗi, không dùng float để tính hóa đơn.
- STM32 hỗ trợ ASCII in được và bộ chữ tiếng Việt tiền tổ hợp, gồm Đ/đ. Ký tự ngoài font được thay bằng dấu `?` có chủ đích; không truy cập ngoài mảng font. Không bỏ dấu tiếng Việt để thay hỗ trợ font. Decoder từ chối UTF-8 lỗi và surrogate không hợp lệ.
- UI sáng 172×320: tiêu đề y=0..43, trạng thái y=44..83, chi tiết/trang y=84..103, 10 dòng món tại y=104+16×i, tổng tiền cố định y=265..319. Chỉ gửi số lượng/tên món và ghi chú trong lines; không gửi đơn giá/thành tiền từng món. Font8×16, tổng tiền phóng2× nếu số vừa10 glyph; số dài giữ đầy đủ bằng font gốc. Chi tiết tại [thiết kế UI](06_Thiet_Ke_UI.md). Không thay schema/baud/frame hoặc dùng framebuffer toàn màn hình.
- Java phân trang toàn bộ món và ghi chú, không giới hạn nghiệp vụ còn 10 món. Trang đổi sau 4 giây; heartbeat gửi lại SCREEN ít nhất mỗi 2 giây. Hóa đơn thay đổi quay về trang đầu. Gộp thay đổi nhanh, chỉ giữ trạng thái hiển thị mới nhất trong RAM, không queue lệnh nghiệp vụ.

## Trạng thái và vòng đời

- Giỏ rỗng/hủy nháp/Đơn mới/logout: màn hình chờ, không giữ hóa đơn khách cũ. Nếu logout giữ nháp ở Java thì đăng nhập lại xuất lại snapshot hiện tại.
- DRAFT: Đang chọn món, tổng tạm. PENDING: Đang xác nhận. UNKNOWN: Chưa rõ thanh toán, không hiện đã trả tiền. PAID: mã đơn và tổng từ kết quả server, Đã thanh toán; giữ đến Đơn mới.
- Chuyển module admin/lịch sử không được thay bill bằng đơn đang xem. Event bếp không ghi đè khách hiện tại.
- Chỉ một frame đang chờ ACK; timeout 1500 ms. Không ACK nghĩa đường hiển thị chưa xác nhận, không được khóa UI/thanh toán. Reconnect gửi snapshot mới nhất; không replay lịch sử sửa món. Sequence chỉ liên kết phản hồi, không chống trùng thanh toán. STM32 phải chấp nhận SCREEN sequence bằng nhau sau restart PC: thao tác hiển thị không có tác dụng nghiệp vụ phụ.
- Firmware hết 6 giây không nhận SCREEN hợp lệ: xóa thông tin khách cũ và báo Mất kết nối POS. Frame malformed không refresh watchdog hiển thị.

## Kiểm chứng bắt buộc

CRC vector; split/concatenated frames; sai CRC/length/UTF-8/schema; partial timeout; nối lại sau frame hỏng; NFC tiếng Việt; tiền tối đa 999999999999; bill 200 món/note 2000 ký tự không mất nội dung; pending/unknown/paid/new order; đọc ACK thực trên COM7; kiểm tra ngoại quan TFT riêng. Không gọi ACK là visual PASS.
