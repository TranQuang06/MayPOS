# Database POS Java – Android bếp

## 1. Trạng thái và phạm vi

Project hosted **lotjzhpkjjegffhrqvbw** đã có; người dùng đã chạy migration/gán ba Auth roles. URL/public key/email ở client-config.json, không mật khẩu. Người dùng cung cấp ảnh **17 hosted read-only checks và 25 hosted workflow checks PASS**, gồm login/JWT, RPC đọc/ghi và luồng đơn đầy đủ. Realtime WebSocket và Java/Android UI chưa được kiểm chứng; PostgreSQL local37 checks là proof riêng.

Giai đoạn này chỉ Java POS và Android bếp: menu → thanh toán → nhận tự động → bếp xong → POS hoàn tất thủ công. Không MQTT/dock/TFT/RF hoặc thẻ giả; `ma_the` để NULL, không chặn thanh toán/hoàn tất bằng cấp hoặc trả thẻ.

Đã chạy smoke trên **PostgreSQL18.4 UTF8 Windows x64**: **37 assertions nghiệp vụ/quyền PASS**, gồm payment đồng thời/idempotency, snapshot/tổng, tiếng Việt, luồng nhận/xong/hoàn tất, RLS/projection và cấm thao tác sai quyền. Bằng chứng này không bao gồm hosted Auth/JWT/PostgREST HTTP/Realtime WSS hoặc UI apps.

## 2. Artifacts

- [Migration cài mới](migrations/202610150001_menu_orders_kitchen.sql): một transaction, năm bảng public và bảng kỹ thuật private.app_roles, RLS/grants, bảy RPC và publication.
- [Smoke PostgreSQL](tests/smoke.mjs): chạy migration thật trên PostgreSQL tạm, Auth fixture chỉ phục vụ test; không triển khai fixture vào Supabase.
- [Đặc tả API](../doc/04_Du_Lieu_Va_Giao_Tiep.md) và [context](../doc/POS_Java_App_Context.md).

Migration dành cho **project mới**. Không drop/recreate schema trên project đã có dữ liệu, không dùng test bootstrap trên cloud. Nếu lỗi chạy trong transaction thì rollback, không chạy riêng từng đoạn để bỏ qua lỗi. Không tạo tài khoản hoặc menu giả trong migration production.

## 3. Bảng dữ liệu

| Bảng | Vai trò |
|---|---|
| public.danh_muc_mon | Danh mục menu |
| public.mon | Menu hiện tại, tham chiếu ảnh cục bộ, hiện/ẩn |
| public.bill | Snapshot phần chung, UUID xác nhận thanh toán duy nhất, mã đơn/tổng/trạng thái/mốc đơn |
| public.chi_tiet_bill | Snapshot mã/tên/đơn giá/số lượng, một dòng/món/bill |
| public.tien_trinh_bep | Mốc nhận/xong duy nhất, kết thúc và phiên bản; row Realtime không tiền |
| private.app_roles | Bảng **kỹ thuật quyền** liên kết Auth UUID với pos/kitchen/admin, không thực thể nghiệp vụ thứ sáu |

ID UUID; tiền numeric(12,0), VND nguyên đồng; timestamp timestamptz lưu theo UTC, hiển thị/lọc ngày Asia/Ho_Chi_Minh. Mã đơn DHyyyyMMdd-số thứ tự toàn hệ thống, ít nhất bốn chữ số; không reset sequence hàng ngày, có thể có khoảng trống. Nháp/hủy trước thanh toán chỉ RAM Java; schema giữ miền CHO_THANH_TOAN/DA_HUY nhưng chưa có RPC ghi nháp/hủy cloud. Không hủy sau thanh toán.

Giới hạn đầu vào: 1–200 dòng món, mã món 1–64 ký tự không chỉ khoảng trắng, tên 1–200, lượng nguyên 1–9999, giá nguyên 0–999999999999 VND, tổng tối đa 999999999999, note tối đa 2000 ký tự. Các dòng trùng mã bị từ chối: Java gộp lượng trước gửi. Không đối chiếu giá hoặc tên menu. Tham chiếu món snapshot không bắt buộc FK vào menu, nên lịch sử không phụ thuộc menu sau này.

## 4. Tạo hosted project và chạy migration

1. Tạo Supabase project hosted mới; đặt vùng gần nơi sử dụng, mật khẩu database mạnh và lưu riêng an toàn. Chờ dịch vụ sẵn sàng. Không gửi mật khẩu/service_role trong chat hoặc nhúng app.
2. Mở SQL Editor, chạy toàn bộ migration liên kết mục 2. Kiểm tra có năm bảng public và private.app_roles. Schema private không nằm trong exposed schemas của Data API.
3. Trong Auth, tạo ba tài khoản email/password thật: POS thu ngân, Android bếp và quản trị menu. Dùng mật khẩu riêng; đây là danh tính ứng dụng, không hệ thống quản lý nhân viên.
4. Lấy UUID của từng user trong Auth. Trong SQL Editor có quyền quản trị, gán role bằng `INSERT INTO private.app_roles(user_id, role) VALUES (...)`: điền UUID thật và role pos/kitchen/admin. Không cho app tự INSERT role. Có thể dùng truy vấn bên dưới để đối chiếu user trước gán, không tạo UUID giả.

```sql
select id, email from auth.users order by created_at;
select user_id, role from private.app_roles order by role;
```

5. Trong Database Publications, xác nhận supabase_realtime gồm public.tien_trinh_bep. Migration chỉ thêm bảng này, không xóa membership khác của project.
6. Lấy project URL và publishable key (hoặc anon key tương thích). App dùng public key cùng access token của user đúng role; **key công khai không tự cấp quyền dữ liệu**.
7. Đăng nhập bằng POS để đọc menu; bằng admin để thêm danh mục/món qua RPC; bằng kitchen để đọc projection/gọi nhận/xong. Kiểm chứng hosted trước coi app sẵn sàng kết nối.

Nếu thiếu role, RPC trả APP_ROLE_FORBIDDEN và RLS không cho đọc nghiệp vụ. Không khắc phục bằng service_role. Không cấp trực tiếp UPDATE/INSERT/DELETE cho authenticated để tiện thử.

## 5. Endpoint đọc và RPC

Ứng dụng dùng HTTPS tới URL project. Header: `apikey` public key và `Authorization: Bearer <access_token>` của user; JSON Content-Type cho RPC. Token đăng nhập email/password qua Supabase Auth, refresh trong bộ nhớ; không lưu master password hoặc tự admin lần mở sau.

| Hợp đồng | Quyền | Endpoint |
|---|---|---|
| Đọc menu/danh mục | pos/admin | GET /rest/v1/mon và /rest/v1/danh_muc_mon |
| Đọc đơn/chi tiết/lịch sử | pos/admin | GET /rest/v1/bill, /rest/v1/chi_tiet_bill |
| Đọc tiến trình | pos/kitchen/admin | GET /rest/v1/tien_trinh_bep |
| Thanh toán | pos/admin | POST /rest/v1/rpc/rpc_xac_nhan_thanh_toan |
| Projection chế biến | pos/kitchen/admin | POST /rest/v1/rpc/rpc_doc_don_bep |
| Bếp nhận/xong | kitchen | POST /rest/v1/rpc/rpc_bep_nhan_don, rpc_bep_lam_xong |
| POS hoàn tất | pos/admin | POST /rest/v1/rpc/rpc_hoan_tat_don |
| Lưu danh mục/món | admin | POST /rest/v1/rpc/rpc_luu_danh_muc, rpc_luu_mon |

Kitchen raw SELECT Bill/chi tiết/menu bị RLS lọc hết; đọc projection không don_gia/tong_tien, không dùng raw Bill. Auth user chưa gán role và anon không có dữ liệu nghiệp vụ. Public functions chỉ authenticated được EXECUTE, còn mỗi function kiểm tra app role trước thực hiện; private helpers cố định search_path, không exposed API.

### Các chữ ký đã triển khai

- rpc_xac_nhan_thanh_toan(p_ma_xac_nhan UUID, p_mon JSON array, p_ghi_chu text mặc định rỗng, p_ma_the integer mặc định NULL). Mỗi món chỉ có ma_mon, ten_mon, don_gia, so_luong. Server tổng snapshot, không đọc giá menu; cùng UUID/cùng payload chuẩn hóa trả kết quả cũ, cùng UUID khác payload trả CONFIRMATION_PAYLOAD_CONFLICT. Thứ tự dòng không ảnh hưởng idempotency. UUID giữ ổn định khi chưa biết kết quả.
- rpc_doc_don_bep(p_ma_don text mặc định NULL). NULL trả active array; mã cụ thể trả array đơn tương ứng kể cả đã kết thúc. Projection không tiền.
- rpc_bep_nhan_don(p_ma_don text): đọc đủ/sẵn hiển thị rồi kitchen gọi; lặp trả mốc cũ.
- rpc_bep_lam_xong(p_ma_don text): đã nhận, ghi mốc xong+Bill BEP_DA_XONG; lặp trả mốc cũ, kể cả sau hoàn tất, không lùi Bill.
- rpc_hoan_tat_don(p_ma_don text): POS kiểm tra/giao món và bấm, RPC yêu cầu BEP_DA_XONG, lưu HOAN_TAT+ket_thuc_luc; lặp trả row tiến trình hiện tại. Không có physical-return gate giai đoạn này.
- rpc_luu_danh_muc(p_id UUID mặc định NULL, p_ten text, p_thu_tu integer mặc định 0): admin tạo hoặc sửa. Tạo danh mục mới không có idempotency key; UI khóa nút và đọc lại nếu kết quả chưa rõ.
- rpc_luu_mon(p_ma_mon text, p_id_danh_muc UUID, p_ten text, p_gia numeric, p_anh text mặc định NULL, p_hien boolean mặc định true): admin upsert theo mã món, kiểm tra giá nguyên/miền giá trị. Không xóa bill cũ.

Các RPC kết quả JSONB; lỗi SQLSTATE 42501 quyền, 22023 dữ liệu/xung đột, 55000 điều kiện, P0002 không tìm thấy. UI hiện lý do ngắn, giữ payload/UUID khi commit chưa rõ. Không dùng lỗi network để kết luận thanh toán thất bại.

## 6. Auth và phiên quản trị

Java đăng nhập POS thông thường. Mở menu quản trị yêu cầu re-auth bằng tài khoản admin; password admin chính là key mở phiên theo thiết kế triển khai, không key chung hardcode. Thoát quản trị kết thúc admin session và quay lại POS hợp lệ hoặc yêu cầu POS đăng nhập lại, giữ nháp UI. Android chỉ kitchen session. App không giữ service_role/database password.

Mọi thay đổi menu chỉ RPC admin; việc ẩn nút không là bảo mật. private.app_roles chỉ operator deployment sửa bằng SQL quản trị. Auth token không là credentials MQTT tương lai.

## 7. Chạy kiểm chứng PostgreSQL local

Tại thư mục tests, cài dependencies bằng `npm ci`, rồi `npm run smoke`. Node 22+ được khuyến nghị. Công cụ embedded-postgres tải binary PostgreSQL Windows x64 và tạo cluster trong thư mục tạm; xóa cluster sau chạy. Port kiểm chứng 55439 phải trống. package-lock.json pin dependency kiểm chứng, không là runtime Java/Android.

Harness tạo Auth fixture tối thiểu chỉ trong PostgreSQL tạm, chạy migration production và các request SQL dưới role authenticated/anon, kiểm chứng thanh toán đồng thời/trùng/payload conflict, snapshot/tổng, nhận/xong/hoàn tất/lặp, projection không tiền, RLS, cấm ghi bảng, quyền menu và publication. **Không chứng minh hosted Auth JWT/PostgREST HTTP/WebSocket delivery**; cần smoke trên project sau tạo.

## 8. Giới hạn triển khai hiện tại

Chưa có app Java/Android code. Ảnh kết quả người dùng xác nhận 17 read-only và 25 workflow checks đạt trên hosted. Đơn kiểm thử **DH20261015-0001** đã hoàn tất, món thử đã được ẩn, dữ liệu thử còn có nhãn trong lịch sử. Password/token chỉ terminal/RAM. Không cần chạy lại để xác nhận kết quả này; bước tiếp theo triển khai Java và kiểm chứng Realtime trong luồng ứng dụng.

## 9. Kiểm chứng luồng tạo đơn hosted

Từ terminal đang ở `D:\DoAnCoSo4\MayPos`, chạy:

```powershell
node .\supabase\tests\hosted-workflow-smoke.mjs --write-test-data
```

Nhập password ẩn theo thứ tự admin (`quantri@gmail.com`), POS (`thungan@gmail.com`), bếp (`bep@gmail.com`). Cả ba login thành công trước khi script ghi dữ liệu. Không gửi password/token trong chat.

Script tạo **một danh mục, một món và một bill được đánh dấu KIỂM THỬ**, mỗi lượt có mã riêng; test payment UUID retry/conflict, projection đã có dữ liệu không tiền, receive/done/complete và các retry, kiểm tra đơn ra khỏi active list. Không sửa đơn/menu/quyền hiện có, không delete. Sau thành công chỉ ẩn món vừa tạo; danh mục/đơn thử còn để xem lịch sử. Nếu lỗi, dữ liệu thử đã tạo vẫn giữ nhãn và các ID được in để đối chiếu, không tự rollback toàn luồng hoặc tạo credentials giả.

Luồng Auth/PostgREST/RPC thật đã đạt **25 checks** theo ảnh người dùng cung cấp, có projection bếp chứa món tiếng Việt và không tiền, payment idempotency/conflict, nhận/xong/hoàn tất và retries. Không kiểm chứng Realtime WebSocket delivery/Java UI/Android UI; các bề mặt này được triển khai và chạy riêng sau.
