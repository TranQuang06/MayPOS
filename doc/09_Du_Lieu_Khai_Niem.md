# Dữ liệu hiện hành — năm bảng hosted Supabase

[Chỉ mục](README.md) · [Luồng](05_Luong_Nghiep_Vu_Trang_Thai_Don.md) · [Giao tiếp](07_Giao_Tiep_He_Thong.md)

Cập nhật tài liệu 11/11/2026. Đây là mô tả schema đã hiện thực, không thiết kế tám bảng còn chờ chọn field/type. Nguồn chính xác: [migration 202610150001_menu_orders_kitchen.sql](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql). SePay User API v1/UART revision 2 theo [08](08_Loa_Chuyen_Khoan.md) và [07 §12.5](07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1) không đổi SQL/schema/RPC hoặc Android. Kiểm chứng ngày 10/11 ở [nhật ký §19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026): người dùng xác nhận khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn. Không có mã đơn/số tiền mới, không suy bếp xong/hoàn tất; §16–18 là lịch sử.

Cập nhật thiết kế dock ngày16/11/2026 chỉ phân biệt schema hiện hữu với hợp đồng lệnh Supabase tương lai; không sửa SQL hoặc tạo dữ liệu/migration.

## 14. Năm bảng public nghiệp vụ

| Bảng thực tế | Trách nhiệm |
|---|---|
| `danh_muc_mon` | Danh mục menu/thứ tự hiển thị |
| `mon` | Menu hiện tại: danh mục/tên/giá/ảnh/hiện–ẩn |
| `bill` | Mã đơn, ghi chú chung, tiền/trạng thái/mốc nghiệp vụ, định danh thanh toán; thẻ NULL ở phase hiện tại |
| `chi_tiet_bill` | Bill/món/tên và đơn giá snapshot lúc bán/số lượng; cùng món gộp một dòng |
| `tien_trinh_bep` | Một hàng/bill thanh toán: liên kết, mốc nhận/xong và dấu kết thúc/phiên bản theo migration |

`private.app_roles` là kỹ thuật phân quyền `pos`, `kitchen`, `admin`, **không bảng nghiệp vụ thứ sáu**, không database thứ hai. Hosted project `lotjzhpkjjegffhrqvbw` là database duy nhất. `TheRung`, `LenhHeThong`, `CauHinh` cũ không phải bảng hoạt động. Thiết kế dock duyệt 16/11/2026 chọn Supabase làm đường lệnh, nhưng chưa thiết kế/hiện thực nơi lưu lệnh, bảng/RPC hoặc migration mới; năm bảng trên vẫn là schema thực tế.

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

Postgres Changes chỉ `tien_trinh_bep`, INSERT/UPDATE gồm ended; không filter active-only làm mất kết thúc. Snapshot mở/reconnect thay UI, không replay/exactly-once. Ảnh lỗi Java là trước fix; chu kỳ UI thủ công §11 và happy path tự động v1 §19 là hai bằng chứng riêng. Không lấy REST success thay delivery proof hoặc suy hai happy path chứng minh mọi packet/reconnect.

Public publishable key có trong cấu hình Java/dùng chung; nghiệp vụ phải có user JWT, grants/RLS/RPC và `private.app_roles`. Không `service_role`/secret trong desktop/mobile. Mật khẩu/token/phiên Auth RAM, ảnh local/cấu hình client không nguồn dữ liệu bán offline.

### Dock/thẻ tương lai: RAM vận hành và hợp đồng lệnh Supabase

Thiết kế 16/11/2026 có đúng hai thẻ con; Java giữ chọn/phân bổ sau thanh toán và bếp nhận. Mã thẻ/khe cố định, lần cấp, thứ tự gọi–dừng–gọi lại, ID/payload/deadline và dedup vận hành ở RAM. Retry cùng payload trong phiên; restart mất dữ liệu, không durable/exactly-once/recovery tự động. Cấp vật lý chưa rõ giữ/chặn thẻ kiểm tra thủ công, không tự cấp lại hoặc giải phóng từ trạng thái boot.

Đường lệnh được duyệt là **Supabase → ESP32 dock → UART → STM32 dock**, thay MQTT. Transport, xác thực thiết bị/RLS, payload, ACK/kết quả/retry/reconnect và nơi lưu lệnh nếu cần còn phải thiết kế riêng; chưa có bảng/cột/RPC/migration mới. Không cấm trước một phương án lưu lệnh Supabase tương lai, nhưng không vẽ nó như dữ liệu đang tồn tại hoặc suy ra durable recovery cho phân bổ RAM. Không `service_role` trên ESP32.

Trả thẻ dựa chuyển ổn định vắng→có ở khe của thẻ đã cấp, ngoài chu kỳ servo, không cần bấm nút; có sẵn lúc boot không phải trả. Chủ thể ghi nhận và tuyến ACK logic trả còn chờ hợp đồng Supabase, không khẳng định ACK Java RAM hay cloud commit đã hiện thực. Chi tiết vật lý ở [06](06_Dock_The_Rung.md), giao tiếp ở [07 §12.3](07_Giao_Tiep_He_Thong.md#123-dock-qua-supabase--thiết-kế-duyệt-16112026).

### Dữ liệu thanh toán Java–ESP32 đã hiện thực 04/11

- Java giữ phương thức `TIEN_MAT` hoặc `CHUYEN_KHOAN`, session/boot/tài khoản/mốc mở phiên, snapshot/tổng bill, `ma_xac_nhan` và ID giao dịch đã xét/dành riêng/đã dùng trong RAM. **Baseline ID thuộc ESP32**, không được gửi trong WAIT_READY; Java kiểm tra định danh phiên/tài khoản và chống trùng trên event firmware đã phân loại. Đây là trạng thái client, **không có migration lưu phương thức hay ID SePay**. Nguồn điều phối ở [PaymentCoordinator.java](../MayPos/java-pos/src/main/java/vn/pos/ui/PaymentCoordinator.java); mapping còn lại ở [README](README.md).
- Tiền mặt xác nhận thủ công; chuyển khoản tự gọi cùng RPC sau một giao dịch tiền vào đúng tài khoản/phiên, ID số > baseline và >= tổng. Không cộng dồn/dùng dư/tự hoàn. Hai phương thức chỉ tạo bill/chi tiết/tiến trình bếp khi RPC thành công; không bill chờ tiền cloud.
- Một giao dịch dành riêng cho một UUID/snapshot **trước RPC**; pending/unknown giữ liên kết, retry cùng danh tính. Không dùng giao dịch đó cho bill khác hoặc chuyển sang tiền mặt khi chưa rõ; ACK COMMITTED có đối chiếu/gửi lại sau commit, không tạo thanh toán thứ hai.
- Dấu chống dùng lại là tài khoản + ID giao dịch SePay v1 dạng chuỗi chữ số, **so/sắp theo giá trị số**, không UUID v2, số tiền hay ngày giờ. `account_number` là chuỗi chữ số giữ số 0 đầu, không UUID/ID nội bộ tài khoản. Tiền `.00` parse exact thành VND nguyên; bank date giờ Việt Nam → UTC chỉ audit, không bank-date >= opened_at gate. Không lưu/kiểm chứng nội dung hoặc danh tính người gửi.
- Baseline latest1 xác minh account/history, empty → API_ACCOUNT_UNVERIFIED. Đọc bù since_id inclusive/limit64, baseline phiên cố định, fail-closed khi saturation/body/event tràn. ID mới không chứng minh tiền vừa chuyển: người dùng chấp nhận cả tiền người khác và khoản ngân hàng cũ mới đồng bộ thành ID sau baseline có thể ghép nhầm.
- ESP32 NVS lưu Wi-Fi/Bearer User API token/account_number và mốc audio; baseline/phiên/dedup/event chờ ACK của ESP32 chỉ RAM, snapshot bill/UUID chỉ ở RAM Java. Không cơ sở dữ liệu giao dịch thứ hai. Mốc audio không phải RPC receipt hoặc bảo đảm âm thanh exactly-once sau mất điện.
- RAM tải API/MP3 hữu hạn và tái sử dụng, không lịch sử ngân hàng bền/LittleFS. TLS API và tải/phát MP3 tuần tự dưới mutex, UART/event không đợi playback; giới hạn scratch/JSON/MP3 theo [kiến trúc](04_Kien_Truc_He_Thong.md#52-uarttft-loa-tích-hợp-đã-có-mã-và-dock-tiếp-tục-hoãn)/08.
- Không lưu transaction SePay, token, Wi-Fi, log thiết bị hoặc queue phần cứng vào năm bảng Supabase; không thêm bảng/cột/RPC. Android không nhận token hoặc dữ liệu ngân hàng.
- Restart mất bằng chứng session thì chặn auto, không lấy bản ghi mới nhất tự rematch; kiểm tra thủ công trước baseline mới. Không durable dedup/khôi phục tự động qua restart. Lưu phương thức/đối soát lịch sử nếu cần về sau phải có đặc tả schema riêng, không ngầm coi đã có.

Nguồn cơ chế: [Securing your API](https://supabase.com/docs/guides/api/securing-your-api), [Realtime](https://supabase.com/docs/guides/realtime/subscribing-to-database-changes). Không suy ra benchmark hoặc nghiệm thu UI từ schema/nguồn này.
