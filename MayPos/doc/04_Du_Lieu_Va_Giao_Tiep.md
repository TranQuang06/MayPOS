# 04. Hợp đồng database/API cho Java và Android

[Chỉ mục](README.md) · [Migration/setup](../supabase/README.md) · [SQL cài mới](../supabase/migrations/202610150001_menu_orders_kitchen.sql).

## 1. Phương án đã lựa chọn theo quyền người dùng giao

Supabase hosted, Auth email/password, API HTTPS đọc/RPC ghi, Postgres Changes chỉ public.tien_trinh_bep. Project lotjzhpkjjegffhrqvbw đã có; người dùng đã chạy migration, gán ba roles/email confirmed và cung cấp ảnh 17 read-only + 25 workflow checks PASS, gồm đăng nhập/JWT và RPC ghi. Lỗi Realtime trong ảnh Java cũ là trước sửa HTTP401; hosted POS authenticated join/snapshot signal sau sửa PASS, chưa phải hosted event-delivery proof.

**Bằng chứng nghiệp vụ mới từ người dùng:** một chu kỳ UI bình thường đã hoàn tất: Java “Xác nhận nhận tiền” → bếp tự động cập nhật đơn → bếp “Làm xong” → Java “Đã giao món, hoàn tất”. Chấp nhận happy path POS–bếp–POS cơ bản, không phải trợ lý chạy lại; không có mã đơn được cung cấp. Xem [file05 §11](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Báo cáo này không phải raw INSERT/UPDATE/ended test, đo latency hay reconnect proof.

Năm bảng nghiệp vụ public: danh_muc_mon, mon, bill, chi_tiet_bill, tien_trinh_bep. Một bảng kỹ thuật private.app_roles gán Auth user UUID → pos/kitchen/admin, không chứa đơn hay trạng thái thiết bị và không exposed API. Không TheRung/LenhHeThong/CauHinh/cloud device logs.

Java hai phương thức, ESP32 lấy **SePay User API v1** và gửi giao dịch qua UART revision 2/account_number sau cutover 10/11. Không đổi schema/RPC/Auth hoặc suy happy path thủ công thành auto. [Nguồn loa](../../doc/08_Loa_Chuyen_Khoan.md), [wire](../../doc/07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1); kết quả cutover nhật ký §19, proof §16–18 là lịch sử.

## 2. Schema vật lý hiện hành

- danh_muc_mon: id UUID, ten, thu_tu >=0, tao_luc/cap_nhat_luc.
- mon: ma_mon text primary key, id_danh_muc UUID FK restrict, ten, gia numeric(12,0), anh text optional, hien, tao/capnhat. Không xóa menu để phá bill lịch sử; RPC upsert/ẩn-hiện.
- bill: id UUID, ma_xac_nhan UUID unique, ma_don text unique, ghi_chu, tong_tien numeric(12,0), ma_the nullable nhãn đơn, trang_thai, tao/capnhat/thanh_toan/hoan_tat/huy timestamptz.
- chi_tiet_bill: UUID id/bill FK restrict, snapshot ma_mon/ten_mon/don_gia/so_luong; unique id_bill+ma_mon. Snapshot mã món không FK vào menu để không đọc lại giá/tên menu khi thanh toán.
- tien_trinh_bep: UUID id, id_bill unique FK restrict, ma_don unique, ma_the nhãn nullable, bep_nhan_luc/bep_xong_luc/ket_thuc_luc, phien_ban bigint >=1. Mốc xong yêu cầu nhận; kết thúc yêu cầu xong; hai mốc bếp không ở Bill.

UUID gen_random_uuid cho row ID. ma_xac_nhan do Java tạo một lần trước request; restart không hứa khôi phục unknown UUID đã mất RAM. ma_don DHyyyyMMdd-số sequence toàn hệ thống, tối thiểu4, ngày Việt Nam Asia/Ho_Chi_Minh; sequence không reset/không cam kết liền số. Timestamps timezone-aware UTC lưu, VN hiển thị/ngày lọc; tiền nguyên đồng chính xác.

Giới hạn/constraints và indexes trong SQL là nguồn triển khai: note2000, item code64/name200, array1–200 dòng, lượng nguyên1–9999, giá/tổng tối đa999999999999 VND, ảnh tham chiếu2048. Không cho JSON thêm trường lạ hoặc mã món trùng: Java gộp lượng. Không xem constraints là kiểm tra giá menu.

Giai đoạn hiện tại ma_the=NULL, draft RAM chưa có row cloud; CHO_THANH_TOAN/DA_HUY là giá trị schema dành miền nghiệp vụ, chưa có RPC tạo/hủy draft. Row thanh toán bắt đầu DA_THANH_TOAN, bếp xong BEP_DA_XONG, POS hoàn tất HOAN_TAT. Không trạng thái đã gọi/mốc cấp/gọi/trả/lần cấp/số thứ tự database.

Trong thiết kế mới, `TIEN_MAT`/`CHUYEN_KHOAN`, session, baseline/mốc mở, transaction ID SePay, tập chống lặp và trạng thái mở/chờ/chưa đủ/reserved/RPC unknown là **dữ liệu RAM client**, không phải enum/cột/bảng hoặc API cloud đã có. Snapshot/tổng/`ma_xac_nhan` khóa cho một bill chờ. Mất phiên sau restart thì chặn auto và kiểm tra thủ công ngoài luồng auto, không hứa khôi phục UUID/transaction đã mất.

## 3. API/RPC đã triển khai bằng migration

RPC call POST /rest/v1/rpc/<tên>; public key trong apikey, JWT user trong Authorization Bearer, JSON input. REST GET public tables theo RLS; authenticated không quyền INSERT/UPDATE/DELETE trực tiếp, admin cũng ghi qua RPC.

Java **có API key công khai Supabase**: [client-config.json](../supabase/client-config.json) và bản bundled [public-config.json](../java-pos/src/main/resources/public-config.json) cùng URL/project và publishable key. Đây không phải `service_role`, password admin hay key của một Java HTTP server riêng. Auth request dùng `apikey`; API nghiệp vụ dùng `apikey` cùng `Authorization: Bearer <JWT người dùng>`. Quyền thực nằm ở Auth/app_roles/RLS/RPC; không dùng public key thay JWT. Cách chọn cấu hình và chạy IntelliJ ở [context ứng dụng](POS_Java_App_Context.md).

| RPC | Vai trò | Hợp đồng |
|---|---|---|
| rpc_xac_nhan_thanh_toan | pos/admin | p_ma_xac_nhan UUID, p_mon array snapshot, p_ghi_chu mặc định '', p_ma_the mặc định NULL; trả JSONB id_bill/UUID/mã đơn/total/nhãn/note/mốc/snapshot |
| rpc_doc_don_bep | pos/kitchen/admin | p_ma_don default NULL, trả array projection không tiền; NULL active, mã cụ thể kể cả ended |
| rpc_bep_nhan_don | kitchen | p_ma_don, trả row tiến trình với mốc nhận; retry giữ mốc |
| rpc_bep_lam_xong | kitchen | p_ma_don, cần nhận trước; atomic mốc xong+Bill, retry không lùi state |
| rpc_hoan_tat_don | pos/admin | p_ma_don, yêu cầu bếp xong; atomic Bill hoàn tất+ket_thuc_luc; retry trả hiện tại |
| rpc_luu_danh_muc | admin | p_id NULL tạo/p_id cụ thể sửa, p_ten, p_thu_tu; trả row |
| rpc_luu_mon | admin | p_ma_mon/id_danh_muc/ten/gia, p_anh NULL/p_hien true; upsert mã món, trả row |

p_mon mỗi dòng đúng ma_mon/ten_mon/don_gia/so_luong. Server tính tổng snapshot, không menu lookup. Transaction/advisory lock theo UUID chống thanh toán đồng thời trùng; chuẩn hóa thứ tự món, cùng UUID/cùng payload trả cùng kết quả, khác payload CONFIRMATION_PAYLOAD_CONFLICT. Không tạo lệnh/giữ thẻ/phát MQTT trong RPC.

**Hợp đồng RPC giữ nguyên cho cả hai phương thức trong thiết kế mới:** tiền mặt do thu ngân xác nhận, chuyển khoản do Java tự gọi sau một giao dịch tiền vào mới đúng tài khoản `>=` tổng bill. Không thêm tham số phương thức/session/transaction SePay vào signature, không lưu phương thức bằng cột không tồn tại. Supabase chỉ kiểm quyền, payload, transition và idempotency theo hợp đồng hiện có; **server không gọi SePay, không đối soát/kiểm chứng tiền ngân hàng**. `bill`/`chi_tiet_bill`/`tien_trinh_bep` vẫn được lưu nguyên tử, `ma_the=NULL`, bếp chỉ có đơn sau commit. ACK UART hoặc tiếng loa không chứng minh commit.

Java phải lấy baseline và mốc mở tin cậy trước báo sẵn sàng; loại tiền cũ, không yêu cầu mã bill khách nhập. Dành riêng transaction đủ tiền cho UUID/snapshot trước RPC; unknown giữ cùng UUID/snapshot/transaction để đối chiếu/retry, không mở bill mới/hủy/đổi tiền mặt. Khoản nhỏ không cộng dồn; sau nhận tiền kể cả chưa đủ không cho hủy/đổi tiền mặt. Trước nhận tiền chỉ rời phiên sau đóng rõ và xử lý sự kiện trước kết quả đóng. Không dùng dư bill sau/tự hoàn; người dùng chấp nhận rủi ro khoản người khác đủ lớn bị ghép nhầm. Chi tiết trạng thái UI tại [file03 §2.1](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#21-hai-phương-thức-và-trạng-thái-phiên-java--hợp-đồng-đã-hiện-thực-trong-mã), thuật toán/ranh giới phiên theo nguồn chuẩn 08, không tạo hợp đồng cloud mới.

Nhận/xong chỉ mã đơn + JWT, không thêm request ID vì một transition đơn điệu/đơn. Kiểm tra role trước xử lý; retry sau hoàn tất không ghi lại timestamp hoặc lùi HOAN_TAT. Complete hiện tại kiểm tra BEP_DA_XONG, không physical return. SQLSTATE42501 quyền,22023 dữ liệu/conflict,55000 điều kiện,P0002 không tìm thấy; UI không biến network timeout thành failed transaction chắc chắn.

## 4. Quyền và phiên quản trị

pos/admin SELECT menu/đơn/chi tiết/progress; kitchen SELECT progress và projection đọc, không đọc raw tiền. anon không grants; Auth user chưa app role RLS lọc và RPC từ chối. private.app_roles chỉ operator deployment sửa bằng SQL/Auth UUID thật, không app tự gán.

RPC security definer search_path cố định rỗng/schema-qualified, revoke public/anon execute, chỉ authenticated EXECUTE rồi kiểm tra app role; private.require_role không client gọi trực tiếp. RLS là ranh giới dòng, projection loại cột tiền. Không lấy ẩn UI thay quyền server.

Admin re-auth tài khoản Supabase admin mở phiên menu; password admin thay key master cũ theo lựa chọn triển khai. Không hardcode/storage password, không service_role/db password trong app. Logout admin về POS hợp lệ/re-auth mà không mất draft. Token trong RAM, refresh theo Auth; mất phiên đăng nhập lại. Gán users/quyền xem setup README.

## 5. Postgres Changes và đọc lại

Chỉ publication tien_trinh_bep; RLS approved roles thấy cả row đã kết thúc để UPDATE cuối không bị lọc. Client subscribe INSERT/UPDATE trên bảng, không all-table/active-only; UI snapshot active theo ket_thuc_luc IS NULL. Tiền không nằm payload progress. Notification trùng/cũ đọc lại/version, không replay engine.

Java dùng JDK HttpClient HTTPS async, Jackson JSON, JDK WebSocket cho protocol Supabase Realtime và JWT/heartbeat/rejoin; Android supabase-kt Auth/Postgrest/Realtime (SDK cộng đồng), coroutines/StateFlow. REST read tiếp tục được nếu Realtime tạm mất, UI có Refresh, không queue offline/polling tất cả.

Java Realtime đã bỏ riêng HTTP `Authorization` khỏi WebSocket upgrade; public key trong URL và header `apikey` giữ nguyên, user JWT vẫn ở `phx_join`/`access_token` (REST Bearer JWT không đổi). Không thay key, schema hoặc nới RLS. Bằng chứng hosted authenticated join/snapshot signal và regression tại [file05 §8](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#8-sửa-lỗi-realtime-và-nhãn-thanh-toán).

Android đã triển khai tại [android-kitchen](../android-kitchen/README.md): `KitchenRepository` gọi ba RPC projection/receive/done qua SDK, `KitchenModels.kt` không có trường tiền; ViewModel coalesce snapshot và chặn kết quả phiên/version cũ. WebSocket upgrade bỏ HTTP Authorization, chỉ public `apikey`; JWT ở join, REST vẫn Bearer JWT. Guard transport SDK3.1.4 ngăn detached reconnect sau stop; SDK giữ Phoenix/heartbeat. Implementation/build/login không chứng minh event delivery; runtime proof mới nhất tại [file05 §9](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#9-triển-khai-android-bếp).

### 5.1. Luồng API mobile và cấu hình đã triển khai

| Thao tác Android | Request thực tế | Dữ liệu trả về/hành vi |
|---|---|---|
| Đọc board | `POST /rest/v1/rpc/rpc_doc_don_bep`, `{"p_ma_don":null}` | Mảng projection active, đủ món/lượng/ghi chú và tiến trình; không query raw Bill/chi tiết/menu |
| Tự nhận | `POST /rest/v1/rpc/rpc_bep_nhan_don`, `{"p_ma_don":"<mã đơn>"}` | Row tiến trình; retry cùng mã đơn giữ mốc nhận cũ |
| Làm xong | `POST /rest/v1/rpc/rpc_bep_lam_xong`, cùng tham số mã đơn | Row tiến trình xác nhận xong; không tự kết thúc phục vụ thay POS |
| Đồng bộ | INSERT/UPDATE `public.tien_trinh_bep`, không filter active ở channel | Tín hiệu đọc lại snapshot; không áp payload thành bill/món mới hoặc lưu event cache bền |

RPC đọc projection vẫn là API đọc dù dùng HTTP POST; không ghép nhiều write bảng để dựng giao dịch. Lần đọc snapshot đầu và Refresh không cần đợi WSS healthy; accepted join/rejoin luôn yêu cầu đọc lại, không bỏ mất cập nhật trong thời gian nối.

Android đóng gói **chỉ** `MayPos/supabase/client-config.json` thành assets khi build. Đổi URL/key/email trong file nguồn phải **build và cài lại APK**, không tự có hiệu lực trong APK đã cài như external config runtime của Java. `KitchenConfig` lấy `accounts.kitchen`, UI email chỉ đọc; secret/password không thuộc file này.

Auth dùng `MemorySessionManager`, tắt auto-load/auto-save storage và SDK logs. Auto-refresh trong RAM có thể tiếp tục khi background; Realtime/auto-receive chỉ chạy theo foreground. Trong refresh tạm lỗi, repository không gửi RPC bằng public-key fallback như JWT; hết phiên thật yêu cầu đăng nhập. Connect/join timeout có retry trong vòng đời còn hoạt động, còn cancellation do stop/logout không được tự nối lại. Khi nâng SDK cần nghiệm thu lại guard theo phiên bản, không thêm offline engine.

## 6. Hai kênh UART và ranh giới thiết bị

- **UART/TFT:** F103C8 v3/ST7789 240×320, [source](../../STM32_HienBill/STM32F103_HienBill_v3/README.md), binaryv1/JSON UTF-8/CRC16. Discovery tự nhận `STM32_TFT`/UID96/nonce/wire1, không COM7 cố định. ACK chỉ hoàn tất ghi SPI, không ảnh vật lý/cloud commit/tiền. Không gửi JWT/mật khẩu Supabase/cloud key qua UART.
- **UART loa:** UART0 riêng–ESP32/MAX98357A, JSON-LF2/account_number, không alias bank_account_id. Discovery tự nhận `ESP32_SPEAKER`/EFuse UID/nonce/wire2 đồng thời TFT; mỗi role một handle, không gửi hai giao thức tới cổng chưa biết hoặc tắt TFT để nhường COM. Phiên tiền pin UID; cùng UID vẫn kiểm boot/session/SYNC. Hợp đồng [07 §12.6](../../doc/07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026)/[08](../../doc/08_Loa_Chuyen_Khoan.md); không đổi schema/RPC/Auth.
- **Provisioning:** Java gửi SSID/password và User API token/account_number, ESP32 lưu NVS; nhập lại cấu hình SePay sau cutover, giữ Wi-Fi, không đọc/chép secret bản thử. Không trả/log secret. Lưu thành công không chứng minh API đã đối chiếu đúng tài khoản/baseline.
- **Tách miền bảo mật/lưu trữ:** JWT/mật khẩu Supabase không đi qua bất kỳ UART nào; Auth Java vẫn chỉ RAM. Wi-Fi/SePay provisioning không bị cấm bởi quy định này. Token ngân hàng không vào Supabase/Android. NVS loa chỉ cấu hình/mốc audio; session/ID xử lý/sự kiện chờ ACK ở RAM, không dùng mốc audio thay mốc đã thanh toán. Không đổi quy định RAM-only của dock tương lai.
- **Gián đoạn:** lỗi audio không chặn gửi/xử lý giao dịch. Mất Wi-Fi/UART khi hai bên còn phiên thì giữ snapshot và đọc bù mọi giao dịch đúng phiên sau reconnect; mất phiên/đổi boot thì chặn auto, kiểm tra thủ công ngoài auto. Không hứa durable recovery hoặc exactly-once. ESP32 không gọi Supabase hoặc gửi thẳng đơn tới bếp.
- MQTT/dock/RF/thẻ vẫn hoãn; không RPC CAP/GOI/DUNG/TRA hoặc bảng/log thiết bị mới.

## 7. Bằng chứng và giới hạn

Migration/code thật tại liên kết đầu file; smoke local 37 assertions đạt. Hosted 17 read-only + 25 workflow checks PASS là bằng chứng người dùng cho JWT/RPC, không phải trợ lý chạy lại. Ảnh Java cũ và hosted authenticated join/snapshot signal ở [file05 §8](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#8-sửa-lỗi-realtime-và-nhãn-thanh-toán) giữ giá trị lịch sử. Nay happy path UI nhận/xong/complete đã được người dùng xác nhận riêng (§11); vẫn chưa có kiểm chứng raw INSERT/UPDATE/ended/reconnect, admin/history, vòng đời, retry/duplicate hay mọi UI. Không suy Android NO-SOURCE thành tests PASS hoặc phần cứng đã tích hợp.

Java đã có build/unit tests và local UI/HTTPS/UART fixture theo [file05 §16](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#16-triển-khai-java-và-esp32-ngày-04112026). Không gọi API SePay có token, không ghi hosted, không cắm ESP32; firmware build/runtime chỉ theo nhật ký mới nhất, chưa có proof phần cứng hoặc E2E bếp cho luồng mới.
