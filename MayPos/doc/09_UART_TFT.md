# Java POS → UART → TFT

Ngày quyết định/triển khai: 19/10/2026. Phạm vi chỉ hiển thị hóa đơn trên STM32/ST7789; không thay Supabase, thanh toán hoặc tiến trình bếp. Đã build và chạy UART/UI thật; kết quả và giới hạn tại [nhật ký](../../STM32_HienBill/doc/05_Kiem_Chung.md), không suy ACK thành ngoại quan TFT PASS.

## Hợp đồng và cấu hình

Hợp đồng chuẩn: [02_Giao_Thuc_UART.md](../../STM32_HienBill/doc/02_Giao_Thuc_UART.md). Java dùng jSerialComm **2.11.2** pin trong Maven; cổng mặc định `COM7`, đổi bằng VM option `-Dpos.serial.port=COM7` (IntelliJ: Run Configuration → VM options). UART 115200, 8N1, không flow control. Không mở cổng từ Supabase hoặc cần tài khoản để kiểm tra UART độc lập.

Frame nhị phân có sync A5 5A, version 1, type, sequence u32 little-endian, length u16, JSON UTF-8 và CRC-16/CCITT-FALSE. Payload tối đa 4096 byte. Bộ giải mã nhận phân mảnh/ghép frame, tìm lại sync sau CRC sai và bỏ frame dở khi không có byte mới quá 500 ms. SCREEN chờ ACK cùng sequence (hoặc NACK); timeout 1500 ms. ACK chỉ chứng minh firmware hoàn tất ghi SPI, không chứng minh hình ảnh panel và tuyệt đối không xác nhận thanh toán.

## Luồng dữ liệu và giao diện

- Snapshot chỉ xuất phát từ giỏ hiện tại. DRAFT → `Đang chọn món`; PENDING → `Đang xác nhận`; UNKNOWN → `Chưa rõ thanh toán`; PAID → mã đơn và tổng từ kết quả server, `Đã thanh toán`.
- Hóa đơn PAID giữ đến **Đơn mới**. Giỏ rỗng, bỏ nháp, Đơn mới, màn đăng nhập/đăng xuất đưa TFT về chờ. Đăng nhập lại xuất snapshot giỏ đang được giữ; không đổi UUID hay trạng thái thanh toán.
- Module quản trị/lịch sử và event bếp không được xuất đơn đang xem lên TFT. UART lỗi không khóa nút bán hàng/thanh toán và không sửa trạng thái nghiệp vụ.
- Nhãn UART riêng hiển thị cổng, đang kết nối/chờ ACK/đã ACK/mất kết nối/NACK/timeout. Chỉ mở COM thành công không được ghi là đã ACK. Nhãn xuất hiện cả ở màn đăng nhập và shell POS.
- Một worker nền sở hữu cổng và protocol; JavaFX chỉ gửi snapshot bất biến và nhận cập nhật nhãn qua FX dispatcher. Chỉ một frame chờ ACK, gộp thay đổi nhanh thành snapshot mới nhất, không có hàng đợi nghiệp vụ. Reconnect gửi snapshot mới nhất, không replay lịch sử chỉnh món. Đóng ứng dụng dispose worker/cổng.
- NFC trước khi chia mỗi dòng tối đa20 code point, mỗi trang10 dòng. Theo yêu cầu tối ưu UI, chỉ gửi số lượng/tên món và toàn bộ ghi chú; bỏ dòng đơn giá và thành tiền từng món. Giữ đủ200 món/ghi chú2000 ký tự, không cắt bill. Title/status/total tối đa40 code point. Ký tự điều khiển chuyển thành khoảng trắng, ký tự ngoài font thành `?` trên firmware.
- Tiền chỉ gửi trong `total`, định dạng VND nguyên đồng bằng BigDecimal; không float, không đổi snapshot/giá thanh toán. UI TFT nền sáng theo [thiết kế](../../STM32_HienBill/doc/06_Thiet_Ke_UI.md), giữ tổng cố định phía dưới.
- Đổi snapshot quay về trang đầu; tự đổi trang sau 4 giây; gửi heartbeat SCREEN mỗi 2 giây. Trạng thái cập nhật nhanh vẫn chỉ có một frame đang chờ, hết timeout gửi trạng thái mới nhất.

## Kiểm chứng đã chạy và giới hạn

`mvn verify`: 21 tests PASS, gồm protocol6/projection4 và 11 tests nghiệp vụ/Realtime sẵn có. Kiểm tra Unicode theo nội dung JSON giải mã, không pin literal/escape của serializer. Projection giữ đủ 200 món/ghi chú2000 ký tự trong test biên.

SerialSmoke production transport trên COM7 đã nhận ACK đúng SCREEN cho waiting/draft nhiều trang/pending/unknown/paid/new order, gồm sau flash cuối. Cổng bận rồi giải phóng cũng phục hồi và hoàn tất smoke. JavaFX thật với RAM fixture/loopback đạt19 kiểm tra và đã xem ảnh; không đăng nhập/ghi hosted. Nhãn UART login được sửa tương phản sau quan sát. [Lệnh sử dụng](../java-pos/README.md#màn-hình-hóa-đơn-uart--tft).

Chi tiết parser phần cứng, timeout đọc qua ST-Link, tải100 cập nhật và hình UI nằm ở [05_Kiem_Chung.md](../../STM32_HienBill/doc/05_Kiem_Chung.md). Chưa có ảnh TFT vật lý, chưa rút USB/mất nguồn thật hoặc thử nhiều giờ. Không coi ACK là bằng chứng ngoại quan hoặc tiền đã nhận.

Đợt tối ưu UI sáng: Java bỏ Giá/Tiền từng món, giữ total; build21 tests PASS. Renderer C đã quan sát7 trạng thái/biên trên host, firmware mới đã nạp/verify ST-Link. Sau người dùng đóng POS giải phóng COM7, SerialSmoke với Java mới nhận đủ ACK các trạng thái. Xem mục cuối nhật ký firmware và [thiết kế UI172×320](../../STM32_HienBill/doc/06_Thiet_Ke_UI.md); ảnh host không thay ảnh TFT vật lý.

## Cấu trúc source và API kiểm chứng

- `vn.pos.serial.UartProtocol`: encoder, CRC và decoder streaming giới hạn bộ đệm.
- `BillProjection.from(Cart)` chụp trạng thái trên owner thread, trả `Snapshot` bất biến; `pages()` và `screen(index)` cho phép kiểm tra toàn bộ nội dung mà không cần UART/cloud.
- `SerialDisplay(Consumer<Status>)` hoặc `(String port, Consumer<Status>)` chạy transport thật. `submit(snapshot)` chỉ thay latest; callback chạy worker nền, UI phải dispatch FX. `Status.screen()` liên kết SCREEN thực với sequence và ACK/NACK, không dùng để xác nhận nghiệp vụ.
- `SerialDisplay.close()` không chặn FX; `awaitClosed(ms)` là barrier CLI/harness, không gọi trên FX. `PosWindow` sở hữu transport, chỉ renderCart/note/login/logout cập nhật projection; không subscribe bếp/history/admin để thay nội dung TFT.
