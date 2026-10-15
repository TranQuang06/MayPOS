# Dữ liệu hiện hành — năm bảng hosted Supabase

[Chỉ mục](README.md) · [Luồng](05_Luong_Nghiep_Vu_Trang_Thai_Don.md) · [Giao tiếp](07_Giao_Tiep_He_Thong.md)

Cập nhật 15/10/2026. Đây là mô tả schema đã hiện thực, không thiết kế tám bảng còn chờ chọn field/type. Nguồn chính xác: [migration 202610150001_menu_orders_kitchen.sql](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql); tài liệu không tạo SQL/schema mới.

## 14. Năm bảng public nghiệp vụ

| Bảng thực tế | Trách nhiệm |
|---|---|
| `danh_muc_mon` | Danh mục menu/thứ tự hiển thị |
| `mon` | Menu hiện tại: danh mục/tên/giá/ảnh/hiện–ẩn |
| `bill` | Mã đơn, ghi chú chung, tiền/trạng thái/mốc nghiệp vụ, định danh thanh toán; thẻ NULL ở phase hiện tại |
| `chi_tiet_bill` | Bill/món/tên và đơn giá snapshot lúc bán/số lượng; cùng món gộp một dòng |
| `tien_trinh_bep` | Một hàng/bill thanh toán: liên kết, mốc nhận/xong và dấu kết thúc/phiên bản theo migration |

`private.app_roles` là kỹ thuật phân quyền `pos`, `kitchen`, `admin`, **không bảng nghiệp vụ thứ sáu**, không database thứ hai. Hosted project `lotjzhpkjjegffhrqvbw` là database duy nhất. Thiết kế `TheRung`, `LenhHeThong`, `CauHinh` cũ không còn bảng hoạt động; không lưu phân bổ/lệnh/sự kiện/lịch sử dock cloud hoặc private hardware DB.

### Snapshot, định danh và nháp

Java gửi tên/đơn giá lúc bán và backend giữ snapshot; đổi giá/ẩn menu không sửa chi tiết paid, không bắt refetch giá trước thanh toán. Tiền VND không dùng số thực nhị phân; kiểu/constraints/mã trạng thái chính xác đọc migration, không ghi kiểu đề xuất khác thay hợp đồng thực tế.

`ma_xac_nhan` UUID và snapshot được đóng băng trước gửi thanh toán. Pending/kết quả chưa rõ đối chiếu/retry cùng định danh và dữ liệu; không UUID mới gây trả tiền/đơn trùng. Nháp chưa thanh toán chỉ RAM, hủy UI không tạo bill `DA_HUY` cloud. Paid không sửa/hủy và không RPC hủy paid.

`ma_the` NULL hiện tại; không đặt gate thẻ/đợi bếp nhận để tạo đơn mới. Mốc `bep_nhan_luc`/`bep_xong_luc` chỉ ở `tien_trinh_bep`, không cột bản sao tại `bill`. Mã `DH20261015-0001` là đơn test hosted đã ghi nhận, `DH20261015-0002` là đơn người dùng thực tạo, không chỉ ví dụ giả. Không xóa dữ liệu người dùng/đơn test trong cập nhật tài liệu.

### RPC và dữ liệu bếp hạn chế

| Chuyển trạng thái | Hợp đồng |
|---|---|
| Thanh toán | Bill + chi tiết snapshot đầy đủ + một tiến trình bếp cùng transaction; thẻ NULL |
| Bếp nhận | Backend kiểm tra quyền/điều kiện/idempotency, ghi mốc tiến trình; Android đã hiện thực gọi sau đọc đủ/full ready-frame |
| Bếp xong | Nhân viên RPC xong, mốc tiến trình/bill phù hợp nguyên tử, không lùi trạng thái |
| Hoàn tất | Bếp đã xong, thu ngân chủ động giao món/hoàn tất; bill + dấu kết thúc nguyên tử, không trả thẻ gate |
| Menu/danh mục | RPC admin hạn quyền, không phiên thu ngân tự sửa menu |

Chữ ký/tên hàm thực tế theo migration, không giả thêm RPC cấp/gọi/dừng/trả hoặc hủy paid. Không nhiều REST writes thay transaction hoặc giữ transaction chờ Android/thiết bị.

Android projection mã đơn/tên snapshot/số lượng/ghi chú, không tiền/giá/secret/Bill thô; nhận/xong qua RPC, không UPDATE trực tiếp. Một chu kỳ UI POS–bếp–POS đã được người dùng xác nhận; [mục 11 — bằng chứng và giới hạn](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không DB/Room/offline queue/durable recovery. Happy path không chứng minh lifecycle/offline/rotation/retry trùng hoặc gỡ đơn ended.

### Realtime và bảo mật

Postgres Changes chỉ `tien_trinh_bep`, INSERT/UPDATE gồm ended; không filter active-only làm mất kết thúc. Snapshot mở/reconnect thay UI, không replay/exactly-once. Java có mã nhưng ảnh người dùng đang báo lỗi kết nối Realtime; không lấy REST success thay delivery proof.

Public publishable key có trong cấu hình Java/dùng chung; nghiệp vụ phải có user JWT, grants/RLS/RPC và `private.app_roles`. Không `service_role`/secret trong desktop/mobile. Mật khẩu/token/phiên Auth RAM, ảnh local/cấu hình client không nguồn dữ liệu bán offline.

### Phần cứng tương lai chỉ RAM

Giữ mô hình cấp/khe/rung, mã thẻ/khe cố định, lần cấp, thứ tự gọi–dừng–gọi lại, ID/payload/deadline và dedup ở RAM. Không đưa vào schema hiện tại hoặc bảng lịch sử/cloud logs. Retry cùng payload trong phiên; restart mất dữ liệu không có durable/exactly-once/recovery tự động. Cấp vật lý chưa rõ giữ/chặn thẻ kiểm tra thủ công; không tự cấp lại. Trả/ACK RAM, không cloud commit. Chi tiết vật lý ở [06](06_Dock_The_Rung.md).

Nguồn cơ chế: [Securing your API](https://supabase.com/docs/guides/api/securing-your-api), [Realtime](https://supabase.com/docs/guides/realtime/subscribing-to-database-changes). Không suy ra benchmark hoặc nghiệm thu UI từ schema/nguồn này.
