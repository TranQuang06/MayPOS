# Database POS Java – Android bếp

**Dock simple — thứ tự migration:** [simple](migrations/202611190001_dock_simple.sql) → [pickup proof](migrations/202611190002_dock_pickup.sql) → [return reconciliation](migrations/202611260001_dock_return_reconciliation.sql) → [card status](migrations/202612070001_dock_card_status.sql) → [HOME hai servo](migrations/202612070002_dock_reset_cards.sql) → [HOME qua ESP32 cũ](migrations/202612070003_dock_legacy_home.sql). Kiểm thử local không xác nhận migration history hosted. Provision có [bản psql tham số](provision_dock.sql) hoặc [bản SQL Editor cho đúng UID đã duyệt](provision_dock_sql_editor.sql), không chạy cả hai. [Đặc tả15 §8/§16](../../doc/15_Dac_Ta_Dock_Don_Gian.md) ghi hợp đồng/quyền hiện hành. Không db reset/drop/truncate/reseed hoặc fixture trên hosted.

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

## 10. Dock simple — nâng cấp không thay nghiệp vụ

Chỉ apply **toàn bộ** `202611190001_dock_simple.sql` một lần trên baseline đã có hai migration cũ. Không sửa/replay chúng. Migration thêm đúng hai bảng `dock_cards_simple`, `dock_commands_simple` (identity order bigint, TTL10giây), RLS SELECT và bốn RPC typed/flat; không seed Auth/card/bill, không thêm publication. Các bảng nghiệp vụ, private.app_roles, sequence mã đơn, RPC/helpers/grants nghiệp vụ và mọi rows dock cũ được bảo toàn. Chỉ EXECUTE authenticated của chín RPC dock cũ bị thu hồi; không alias/fallback sang hợp đồng phiên cũ.

Sau đó apply **toàn bộ** `202611190002_dock_pickup.sql` đúng một lần, kể cả khi simple001 đã có dữ liệu. Bản nâng cấp chỉ thêm `dock_cards_simple.picked_up_cap_id uuid` nullable và CHECK null hoặc bằng CAP hiện tại không-null, thay body bốn RPC cùng signature. Không sửa migration001, rows/mapping/receipt cũ, RLS/grants/publication hoặc nghiệp vụ. Existing DONE có proof null nghĩa **Chờ lấy thẻ** bình thường, không tự đặt needs_check.

Trong `p_status.cards`, mỗi card bắt buộc có `picked_up_cap_id`: UUID36 chữ thường canonical hoặc JSON null. Chỉ proof đúng dock/card/CAP hiện tại đã SENT (`sent_at` không-null) được lưu. Null/stale/wrong-card proof không xóa hoặc thay proof hiện tại và không làm mất snapshot lành mạnh. Mỗi lần clear/replace mapping đều clear proof. Matching `p_returns` vẫn áp dụng nếu cloud bỏ lỡ take status; raw presence không có proof không tự trả thẻ.

Bản tiến mới `202611260001_dock_return_reconciliation.sql` chỉ `CREATE OR REPLACE` body của `rpc_dock_simple_report(jsonb,jsonb,jsonb)` trong một transaction; không DDL bảng, không provision/reset/backfill, không sửa rows/receipt, signature/OID/owner/grants/RLS/publication hoặc định nghĩa RPC khác. **Chưa apply hosted. Đã chạy regression trên PostgreSQL local: PASS227 assertions ngày26/11/2026.**

Quy tắc trả tự động: sau khi khóa dock→card, chụp CAP có **pickup proof đã lưu từ report trước** khớp CAP hiện tại của đúng dock/card và CAP đã từng SENT. Chỉ xét card có trong **`p_status` mới của request hiện tại**, `present=PRESENT`, `servo_busy=false` và **device `picked_up_cap_id` là JSON null** (STM đã xóa dấu taken khi trả/reset). Device proof khác null — dù khớp, stale hoặc sai CAP/card — không kích hoạt fallback. Sau lưu observation/kết quả và xử lý `p_returns` rõ ràng trước (giữ ACK `APPLIED`), đối soát các CAP còn khớp rồi clear `current_bill_id`, `active_cap_command_id`, `picked_up_cap_id`, `needs_check`; lưu `last_return_cap_id`. Không đọc/ghi hoặc gate theo trạng thái bill/bếp: bill đang phục vụ hoặc đã hoàn tất đều giữ nguyên. Receipt lịch sử không đổi.

STM reset mất CAP/pickup/returned trong RAM vẫn trả được nếu cloud đã có proof và nhận PRESENT/IDLE mới với device proof null. Snapshot PRESENT ban đầu không có cloud proof, proof stale/sai card/chưa SENT, device proof còn nonnull, ABSENT/UNKNOWN, servo busy hoặc report chỉ kết quả/status null không thể tự free. Một report đầu tiên vừa PRESENT vừa mang pickup đúng chỉ lưu proof, **không** tự khép chu kỳ; observation PRESENT/IDLE mới tiếp theo phải có device proof null mới đối soát được. Khi servo còn busy phải chờ observation idle mới. Explicit return đúng CAP vẫn không cần pickup đã upload hoặc device proof null; wrong/late/duplicate return và proof CAP cũ không tác động reservation mới. Nếu cả cloud lẫn STM chưa từng giữ proof, không suy đã lấy từ cảm biến; dùng đối chiếu CAS có người kiểm thực tế.

CAP `DONE` chỉ hoàn tất chu kỳ servo hữu hạn, **không chứng minh người đã lấy thẻ**. Chờ lấy thẻ không có hạn30giây/60giây, không tự UNKNOWN/needs_check, không thêm gate CALL/thanh toán/hoàn tất. Proof khớp CAP mới là **Đã lấy thẻ**. Confirm CAS là ngoại lệ mất cạnh/reset, không phải bước bắt buộc khi chờ lấy.

| RPC | JSON body / quyền |
|---|---|
| `rpc_dock_simple_submit` | `p_command_id` UUID36 ngoài họ dành riêng cho HOME, `p_card_id`1/2, `p_op` CAP/CALL/STOP, `p_bill_id` UUID/null (mặc định null); pos/admin |
| `rpc_dock_simple_fetch` | `{}`; device riêng |
| `rpc_dock_simple_report` | `p_status` object cards đúng2 hoặc null, `p_results` array≤4, `p_returns` array≤2; device riêng |
| `rpc_dock_simple_confirm_card` | `p_card_id`, `p_expected_cap_id` UUID/null; pos/admin, đối chiếu vật lý ngoại lệ theo CAS |
| `rpc_dock_simple_reset_cards` | `p_expected_cap_1`, `p_expected_cap_2` UUID/null theo snapshot, `p_command_id` thuộc họ `444f434b-xxxx-8xxx-[89ab]xxx-xxxxxxxxxxxx` (`x` là hex chữ thường); cả ba bắt buộc; pos/admin |

**Reset dock (HOME)** chỉ chạy theo yêu cầu người vận hành sau khi đặt cả hai thẻ vào khe và kiểm tra kết nối. RPC khóa dock và đối chiếu CAP từng khe (kể cả null); cả hai phải có quan sát từ 0 đến 5 giây, PRESENT, servo đã hiệu chuẩn và đang rảnh, RF online, alarm OFF. CAP/CALL/STOP còn QUEUED (kể cả hết TTL nhưng fetch chưa xử lý) hoặc SENT chưa đủ 30 giây đều chặn HOME. Khi nhận HOME mới, lệnh CAP/CALL/STOP còn SENT từ 30 giây trở lên chuyển thành UNKNOWN/MANUAL_RESET, không phát lại và không gỡ liên kết. Một HOME đang QUEUED/SENT chặn HOME khác, CAP/CALL và xác nhận thủ công cả hai khe; STOP vẫn dùng được và giữ ưu tiên khi fetch.

RPC trả `code: "OK"` và receipt `command` (`card_id: 1`, `op: "HOME"`, `bill_id: null`). Chỉ fetch đổi `op` thành `STOP` cho ESP32 cũ chuyển tiếp; DB/POS vẫn là `HOME`, và chỉ STM32 đã nâng cấp nhận dạng STOP khe 1 có UUID dành riêng. STOP thường giữ nguyên hành vi, ưu tiên fetch và kết quả `DONE/NONE` hợp lệ. Cùng UUID hợp lệ và hai CAP dự kiến trả `EXISTING`; khác payload hoặc gửi lại UUID HOME kiểu cũ bị từ chối.

Chỉ HOME đã SENT và nhận `DONE/HOME_DONE` mới gỡ liên kết bill/CAP, pickup proof và `needs_check` trong cùng transaction, sau khi kiểm lại cả hai CAP: mỗi khe phải còn đúng CAP đã chụp hoặc đã được gỡ độc lập. Nếu có CAP thay thế, không gỡ khe nào và receipt là `UNKNOWN/DOCK_CAP_CAS_MISMATCH`. STM32 cũ có thể trả `DONE/NONE` khi chỉ thực hiện STOP: HOME thành `UNKNOWN/DOCK_HOME_UNCONFIRMED`, không gỡ liên kết và vẫn ACK đúng payload gốc khi ESP32 gửi lại. QUEUED/SENT/FAILED/UNKNOWN/EXPIRED không chứng minh đã reset và không gỡ liên kết. Không đổi bill, tiến trình bếp, `last_return_cap_id` hay quan sát thiết bị. Explicit return đúng CAP vẫn hoạt động; không suy trả tự động từ pickup proof mất khi HOME đang chờ kết quả hoặc đã thành UNKNOWN đối với CAP trong request đó. Nếu kết quả chưa rõ, đọc lại receipt và hai khe trước khi thử lại.

Không bọc `p_request`, không epoch/boot/session/owner lease. Response có `code`, `server_time` ISO UTC; `command_order` luôn decimal **string**. Submit dedup UUID+payload trước kiểm trạng thái; không tự tạo lệnh từ poll. CAP chỉ reserve bill đã thanh toán/chưa kết thúc/bếp nhận và card đích fresh≤5giây/PRESENT/calibrated/idle/RF UP/alarm OFF. Khe2 thiếu không khóa khe1. CALL nghiệp vụ yêu cầu đúng mapping và bếp xong; CALL billnull thử riêng thẻ chỉ khi không gắn bill. STOP billnull vẫn dùng khi đang gắn bill, không đòi snapshot/RF/bếp xong và supersede CALL QUEUED, không giả kết quả SENT.

Fetch expire QUEUED rồi claim tối đa1 STOP trước/order, commit SENT trước dispatch; **không bao giờ trả lại SENT**. Mất HTTP claim không được phát lại. ESP restart SELECT own SENT rồi report UNKNOWN trước fetch; sau60giây orphan SENT được đánh UNKNOWN. CAP UNKNOWN giữ mapping và `needs_check` riêng khe; CALL/STOP UNKNOWN không khóa card. Return đúng CAP hiện tại (explicit hoặc đối soát PRESENT/IDLE với pickup proof có trước theo migration mới), expiry chắc chắn chưa SENT hoặc thất bại chắc chắn trước tác dụng mới clear mapping; presence không proof không tự free. Receipt final bất biến: duplicate ACK, mismatch trả `rejected_results/FINAL_MISMATCH` từng item và vẫn lưu physical status lành mạnh. Confirm từ chối SENT<30giây; stale SENT thành UNKNOWN, giữ receipt DONE/UNKNOWN đã có.

Mọi writer khóa theo thứ tự nhất quán trong **transaction SQL ngắn**: submit UUID→bill→progress→dock→card→command; HOME UUID→dock→card→command; fetch/report/confirm dock→card→command. Không giữ transaction qua HTTPS/UART/RF.

### Cutover/provision cần phép riêng

1. Read-only review hosted migration history/schema/grants, kế hoạch backup miễn phí hoặc ngoại lệ **mới** do người dùng chọn; quyền/ngoại lệ đợt cũ không áp dụng tự động.
2. Dừng toàn bộ app/firmware dock cũ. Đọc `dock_state` và CAP cũ PENDING/CLAIMED/UNKNOWN; kiểm cơ khí, bill và mọi `active_cap_id` đang giữ trước cutover. Không âm thầm xóa mapping lịch sử.
3. Sau review history/drift, backup hoặc ngoại lệ mới được duyệt và quyền apply riêng, chỉ chạy các migration còn thiếu theo thứ tự ở đầu trang, mỗi file nguyên transaction. Nếu đã có `202612070002`, chỉ apply `202612070003_dock_legacy_home.sql`; không sửa/replay 002. Trước 003, ngừng tạo HOME và đợi không còn HOME QUEUED/SENT; 003 dừng nếu còn HOME pending hoặc có lệnh pending dùng UUID dành riêng. Đối soát thiết bị/mapping trước khi tiếp tục; không ép xóa hay đổi receipt. Migration không gọi reset, sửa liên kết hoặc thay lịch sử. Apply DB trước Java POS mới, và chỉ bật lại HOME khi cả POS và STM32 đã nâng cấp; ESP32 cũ giữ nguyên. Kiểm tra dưới quyền POS rằng `dock_card_status` đọc được hai khe và `age_us` (bigint microgiây có dấu theo thời điểm statement; NULL khi chưa có observation). View chỉ cấp SELECT cho authenticated, giữ RLS của bảng nguồn theo người gọi. CAP, HOME và xác nhận thủ công chỉ chấp nhận observation từ 0 đến 5 giây kể cả hai đầu; timestamp tương lai không hợp lệ. Chỉ provision khi cần và đã có quyền riêng, với UUID Auth dedicated đã duyệt, không có app_roles.
4. `provision_dock.sql` là **psql-only**, có `\if`/`:'variable'`; không paste vào Dashboard SQL Editor. Dùng lệnh mẫu đầu file trên kết nối được duyệt, `old_clients_stopped=true`, `reconciled_legacy_cap_ids` JSON array đúng toàn bộ CAP còn unresolved/active đã được đối soát thực tế. Sai/thiếu tập ID sẽ rollback. File chỉ insert hai hàng **bảng mới** UNKNOWN, không update/delete legacy, không đổi tài khoản hoặc reset khi đã provision.
5. Nạp/cutover firmware/app cũng cần phép riêng; local SQL PASS không chứng minh phần cứng hoặc hosted đã nâng cấp. Không tạo đơn/thu tiền thử hosted để chứng minh.

### Runner local cô lập

Từ `MayPos/supabase`: `node tests/dock-smoke.mjs` (dependencies đã pin trong tests; port55440 phải trống). Runner chỉ mở embedded PostgreSQL tạm, không nhận URL/env hosted; bootstrap hai migration lịch sử **chỉ trong cluster mới**, tạo dữ liệu nghiệp vụ và legacy receipts/mappings trước upgrade001, simple QUEUED/DONE trước upgrade002, rồi giữ mapping/receipt và pickup cloud có sẵn khi upgrade `202611260001`. So sánh rows/catalog/schema/ACL/RPC/sequence/publication đầy đủ: chỉ chín EXECUTE retirement của001, column/CHECK/body của002 và đúng một report body của bản mới được thay; Auth users và lịch sử lệnh cũng bảo toàn. Giữ guard provision thật, RLS/device permissions, race dedup/reserve/fetch, lost-claim no replay, expiry/orphan, STOP, card/RF independence, confirmationCAS và immutable receipt. Regression mới chạy function PostgreSQL thật cho bill đã thanh toán/bếp đang làm và bill đã hoàn tất, STM reset proof null nhưng cloud proof có trước, không proof/contradictory report/result-only không free, servo busy đợi idle, stale/wrong-card/late/duplicate return, race CAP mới và trả riêng từng card. Fixture hoàn tất bill trong transaction local rồi rollback để baseline nghiệp vụ toàn bộ vẫn so sánh nguyên vẹn. Fixture không lên hosted. Runner không kiểm psql CLI, Auth/JWT/PostgREST/Realtime thật, drift/backup live hoặc UART/RF/cơ khí.

Hồi quy HOME cài 002 rồi 003 trên dữ liệu có sẵn, kiểm guard khi còn HOME QUEUED/SENT, bảo toàn receipt, không replay UUID HOME cũ, queue/dedup đồng thời, khóa CAP/CALL/confirm nhưng cho STOP và giữ ưu tiên, HOME trên wire là STOP khe 1, `DONE/NONE` thường vẫn hợp lệ với STOP và chỉ `DONE/HOME_DONE` cho phép HOME gỡ liên kết theo CAS. Kiểm tra ACK lặp với `DONE/NONE` và không gỡ sau FAILED/UNKNOWN/EXPIRED/timeout. `node tests/dock-smoke.mjs`: **PASS374 assertions local**.

Lần kiểm chứng001 trước đây: `node tests/dock-smoke.mjs` **PASS159 assertions** trên PostgreSQL embedded. Số này là lịch sử trước pickup002, không phải bằng chứng apply/provision hosted hoặc nghiệm thu phần cứng.


### Provision SQL Editor — đợt được duyệt 20/11/2026

Người dùng đã cung cấp: Auth UID `06bdc5cd-5920-483e-a24d-cab2b662f5d8`, email `dock@gmail.com`, roleNULL; bảng simple không có hàng và truy vấn CAP legacy chưa xử lý không trả hàng. Log board đã TLS connected/Auth ready nhưng DOCK_DEVICE_FORBIDDEN. Người dùng đã cho phép chuẩn bị SQL provision hai hàng, chấp nhận bỏ backup riêng bước này và xác nhận dừng client dock cũ; không phải quyền cho các deployment khác.

Mở `provision_dock_sql_editor.sql`, copy **toàn bộ** vào Dashboard SQL Editor và Run một lần. Không paste bản `provision_dock.sql` psql-only. Script chỉ INSERT DOCK_01/card1,2 UNKNOWN với UID trên sau khi lock/kiểm lại email+không app_roles, pickup migration có mặt, không CAP legacy active/unresolved, cả hai bảng simple còn rỗng. Nếu điều kiện đã thay đổi thì abort, không ON CONFLICT/reset/xóa lịch sử. Chạy lại sau provision bị từ chối thay vì ghi đè.

SELECT cuối phải hiển thị đúng hai hàng; bill/CAP/last_seen/proofNULL lúc mới tạo là bình thường. Sau đó người vận hành restart ESP32 mới để thoát authDenied403, mở Java và đợi snapshot thật rồi Thử gọi1/Dừng1. Chưa cần thẻ2 vật lý hoặc đơn thử. Nếu script báo lỗi, gửi nguyên lỗi và không tự xóa hàng để chạy lại.

Đã kiểm chứng file SQL Editor thật bằng17 assertions trên PostgreSQL cô lập với cả bốn migration production: từ chối thiếu/sai Auth, thiếu pickup migration, app role, CAP pending hoặc active; thành công đúng hai hàng; business/legacy/Auth/ACL không đổi; rerun không reset. Không hosted/COM; đây không phải xác nhận người dùng đã chạy provision.

### Kiểm chứng đối chiếu trả — 26/11/2026

`node tests/dock-smoke.mjs`: **PASS227 local upgrade/security/concurrency assertions**.
Đã kiểm migration trên dataset có business/legacy/simple mappings/receipts và
pickup proof; chỉ report function đổi body, OID/ACL và phần còn lại được giữ.
Có hồi quy trả khi bill còn bếp nhận hoặc đã hoàn tất, reset với device proof
null, không free từ PRESENT trước lấy hoặc proof mới cùng report, busy phải chờ
idle, proof sai/non-null không gỡ replacement đã có proof, card độc lập và
explicit return bỏ lỡ pickup. Đây là PostgreSQL/Auth fixture cô lập; không
hosted apply/provision/drift/backup, không PostgREST/JWT/Realtime hay phần cứng.
