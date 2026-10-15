# Loa chuyển khoản độc lập

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Điểm mở](10_Diem_Chua_Chot.md) · [Bản ghi Supabase](../MayPos/doc/07_Dinh_Huong_Supabase_ServerPos.md)

Cập nhật 15/10/2026. **Loa là phần cứng tương lai/hoãn**, không điều kiện chạy Java–Android hiện tại. Hosted Supabase năm bảng không tạo đường dữ liệu loa–POS–Supabase. Chưa có bằng chứng triển khai/thử nghiệm loa; bằng chứng Java tạo đơn và lỗi Realtime không chứng minh loa đã hoạt động.

## 13. Loa thông báo chuyển khoản độc lập

Theo đề cương:

- ESP32 kết nối Wi-Fi và định kỳ truy vấn API giao dịch SePay.
- Nhận biết giao dịch tiền vào mới.
- Module âm thanh phát thông báo số tiền.
- Lưu dấu giao dịch đã thông báo để hạn chế đọc lặp.

Theo quyết định người dùng:

- Không cần mã bill/đơn hàng cho loa.
- Không kết nối loa với hệ thống POS.
- Nhân viên nghe và tự xác nhận trên Java.
- Không tự đối soát, xác nhận hoặc hoàn tiền.

Cần diễn đạt chính xác: thiết kế hỗ trợ nhân viên xử lý thanh toán, không tự bảo đảm giao dịch thuộc bill nào hoặc ngăn khách chuyển nhầm số tiền. Supabase hosted là database nghiệp vụ duy nhất lưu quyết định thanh toán thủ công; không nhận giao dịch ngân hàng từ loa, không thêm bảng/log cloud phần cứng. Hiện Java tạo đơn không cần loa; thông báo loa tương lai không thay kết quả lưu RPC.

Phiên bản API, chu kỳ truy vấn, xử lý giao dịch sau khi loa khởi động lại và cách phát âm số tiền chưa chốt. Khi viết về API cần tra cứu tài liệu SePay hiện hành.
