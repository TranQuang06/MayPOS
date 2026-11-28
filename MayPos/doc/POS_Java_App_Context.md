# Context triển khai POS Java và Android bếp

**Context dock mới18/11/2026:** dùng [root14](../../doc/14_Dac_Ta_Trien_Khai_Dock_STM32_ESP32_Java.md) làm hợp đồng triển khai Java/STM32/ESP32/Supabase. Quy mô đúng2thẻ, không3–5; Supabase polling thay MQTT, hai bảng kỹ thuật additive, ACK trả cloud, reset đối soát thủ công. Các mô tả dock cũ bên dưới không phải yêu cầu triển khai mới; phần thanh toán/Android và hiện trạng/bằng chứng giữ nguyên. Không chạy migration cài mới trên hosted có data; apply/nạp cần quyền riêng.

Bản4.4, ngày04/11/2026. [Chỉ mục](README.md) · [Schema/setup thật](../supabase/README.md). Java/ESP32 đã được cho phép triển khai; không đổi SQL/Android.

## 1. Nhiệm vụ hiện tại

Happy path tiền thủ công cũ ở nhật ký §11 giữ riêng. Sau cutover User API v1/UART revision 2, **người dùng xác nhận khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn**, theo §19; không có mã đơn/số tiền mới để tự gán từ lịch sử. Không chạy lại chu kỳ để xác minh hoặc suy mọi lỗi/hiệu năng đều PASS. UART/TFT có nhật ký riêng, dock/RF/thẻ vẫn hoãn.

## 2. Bối cảnh/nguồn ưu tiên

Đề tài POS F&B tự phục vụ với loa/thẻ rung; một quầy/một POS/một Android bếp, dự kiến3–5 thẻ ở tương lai. Quyết định người dùng mới nhất và migration/API thực là nguồn ưu tiên; MayPos/doc và [root doc](../../doc/README.md) cập nhật đồng bộ, hạn chế cũ không sửa root đã hết hiệu lực. Root giữ bối cảnh học thuật/phần cứng tương lai, không duy trì kiến trúc DB thiết bị cũ. Đề cương được nguồn nhắc, không tuyên bố đã đọc trực tiếp `.docx`; thông số chưa đo không viết như thực nghiệm.

Với giao diện, đọc [file03 §8–9](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#8-hợp-đồng-thiết-kế-chung-maypos-sáng-xanh-ngọc)
như hợp đồng thiết kế: §8.2 là bảng token chung duy nhất, §8.3 tách nền tảng,
§9 là đặc tả Kitchen và so sánh KDS có nguồn. Yêu cầu người dùng mới nhất và
nghiệp vụ/API thật ưu tiên hơn mẫu UI bên ngoài; source cho biết hiện thực đã có,
[file05](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md) cho biết điều đã quan sát. Thiết kế
hoặc source không tự thành bằng chứng cài APK/Realtime/lifecycle PASS.

## 3. Kiến trúc chạy giai đoạn này

Java UI→Supabase Auth/PostgREST/RPC, Android→Auth/projection/receive/done. Supabase chỉ menu/đơn/bếp; không local HTTP server/JDBC/MySQL/SQLite/Room/offline DB. Bổ sung Java→UART→STM32→TFT theo [file09](09_UART_TFT.md) từ 19/10/2026, không prerequisite nghiệp vụ; MQTT/dock/RF vẫn hoãn. Payment/complete không gate thẻ/TFT; ma_the NULL.

SePay User API v1 → ESP32 → JSON-LF2/account_number → Java quyết định tiền → RPC → bếp; âm thanh MAX98357A không là receipt. UART discovery11/11 tự nhận cả `ESP32_SPEAKER`/EFuse UID và `STM32_TFT`/UID96, không chọn COM7/tắt TFT. TFT hiện hành F103C8 v3/240×320/binary1, không F411 cũ. Chuẩn [root08](../../doc/08_Loa_Chuyen_Khoan.md)/[root07 §12.6](../../doc/07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026). §19 proof tiền thật trước discovery, §20 proof thay đổi mới; §16–18 lịch sử.

## 4. Công nghệ đã chọn

Java POS pin JDK21 LTS, JavaFX21.0.7, Maven3.9.9, Jackson2.18.3 và JDK HttpClient/WebSocket trong `../java-pos/pom.xml`/launcher. Android đã pin Kotlin2.1.20/Compose BOM2025.04.01, minSDK26/compileSDK35/targetSDK35, AGP8.9.2/Gradle8.11.1, supabase-kt3.1.4 cộng đồng/Ktor3.1.2/OkHttp. Gradle JDK17 hoặc21; build quan sát bằng JDK21.0.9, Java/Kotlin bytecode target17. Không dynamic/latest; không gọi unit-test NO-SOURCE là tests PASS.

Chạy IntelliJ: mở/import `MayPos/java-pos` như Maven project, dùng JDK21 và chờ Maven load dependencies; chạy main Java thuần `vn.pos.Launcher` trong `Launcher.java`, working directory `D:/DoAnCoSo4/MayPos/java-pos`, không program arguments. Không bắt buộc PowerShell script hoặc tải JavaFX SDK thủ công; lỗi Realtime ảnh cũ đã xác định/sửa ở HTTP Authorization của upgrade, không phải JavaFX/module. Đây là source Maven app, chưa phải installer/bundled JRE; xem [README Java](../java-pos/README.md).

Chạy Android Studio: mở `MayPos/android-kitchen`, cài Android SDK Platform35, chọn Gradle JDK17 hoặc21 và sync project; hướng dẫn build/run/cấu hình ở [Android README](../android-kitchen/README.md). Emulator quan sát Android16/API36 không thay compile/target35 hoặc min26. Người vận hành nhập mật khẩu `bep@gmail.com` trực tiếp tại UI, không gửi chat/repo/log; không dùng service_role/database password. Phiên Auth chỉ RAM, restart cần đăng nhập lại.

Android source map chỉ rõ file và ranh giới trách nhiệm. Renderer đã được triển khai;
bằng chứng build/device smoke và giới hạn ở [file05 §12](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#12-thiết-kế-lại-ui-android-bếp-theo-theme-chung).
Các đường dẫn tương đối từ `MayPos/doc`:

| Source / điểm vào | Trách nhiệm |
|---|---|
| [`MainActivity.kt`](../android-kitchen/app/src/main/java/vn/maypos/kitchen/MainActivity.kt) | Nối Activity lifecycle và Compose; giữ edge-to-edge, không nhét API hoặc state đơn vào Activity |
| [`ui/KitchenApp.kt`](../android-kitchen/app/src/main/java/vn/maypos/kitchen/ui/KitchenApp.kt) — `KitchenApp` | Collect state theo lifecycle, nối callback ViewModel với renderer; không tạo repository/session thứ hai |
| [`ui/KitchenTheme.kt`](../android-kitchen/app/src/main/java/vn/maypos/kitchen/ui/KitchenTheme.kt) — `KitchenTheme`, `KitchenColors` | Theme light cố định, native SansSerif, token/type/shape từ file03 §8.2; không dynamic wallpaper palette |
| [`ui/KitchenApp.kt`](../android-kitchen/app/src/main/java/vn/maypos/kitchen/ui/KitchenApp.kt) — `KitchenScreen(state, callbacks)` | Renderer stateless đối với nghiệp vụ: login/header/account menu/board/lane/ticket/dialog từ state, phát ý định qua callbacks. Tab/chữ nhập/dialog có thể dùng state UI cục bộ; không tự gọi RPC/Auth, tạo mốc nhận/xong hoặc sửa projection |
| [`ui/KitchenViewModel.kt`](../android-kitchen/app/src/main/java/vn/maypos/kitchen/ui/KitchenViewModel.kt) | StateFlow, phiên/pending theo đơn, session/version/foreground guards, coalesced snapshots, full-snapshot ready-frame auto receive; không đổi semantics vì thay lazy layout |
| [`data/KitchenModels.kt`](../android-kitchen/app/src/main/java/vn/maypos/kitchen/data/KitchenModels.kt) | `KitchenItem`, `KitchenOrder`, `KitchenProgress`, projection không tiền |
| [`data/KitchenRepository.kt`](../android-kitchen/app/src/main/java/vn/maypos/kitchen/data/KitchenRepository.kt) | Auth/REST/RPC/Realtime, SDK giữ Phoenix/heartbeat; không chuyển networking vào card |
| [`config/KitchenConfig.kt`](../android-kitchen/app/src/main/java/vn/maypos/kitchen/config/KitchenConfig.kt) | Đọc public assets đã đóng vào APK; không password/service_role |

Hợp đồng bố cục: dưới840dp hoặc `fontScale > 1.3` dùng tab Đang làm/Chờ giao;
từ840dp với chữ không lớn dùng hai làn. Từng làn là lazy adaptive grid,
min320dp/ticket (400dp khi fontScale > 1.3), một cột vừa viewport hẹp; chiều cao
theo nội dung. Giữ safeDrawing/IME/rotation, tên/note đầy đủ và touch target48dp,
CTA Làm xong48dp; mã18sp, tên16sp/line22sp, lượng20sp, metadata12sp, note14sp.
Chân card có tổng món/số dòng, header có mốc nhận/xong thật; không áp px Java
cho Android. Làm xong cần xác nhận; Refresh REST độc lập live badge, hiển thị
thời điểm snapshot HTTP riêng. Ready không có done/complete CTA và nói rõ thu
ngân hoàn tất tại POS. Không Room/DB local/thẻ/MQTT; Auth RAM-only, SDK log NONE.

Renderer phát callback xác nhận ready **toàn snapshot sau một frame**, không đợi
card lazy ngoài viewport/tab hiện ra, không nhận thủ công và không tự receive
từ card. API/Auth/receive/done và khóa pending hiện có không thay đổi.

Android lấy cấu hình public từ assets tạo khi build; sửa `MayPos/supabase/client-config.json` cần build/cài lại APK, không runtime-reload như Java. Xoay màn hình không phải process death: ViewModel giữ phiên, còn OS kết thúc process thì đăng nhập lại; background dừng Realtime/auto-receive nhưng Auth refresh RAM có thể tiếp tục. Xem [lifecycle đã hiện thực](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#7-vòng-đời-và-lỗi-tối-thiểu-của-android-đã-hiện-thực) và [checklist cần xác thực](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#10-checklist-nghiệm-thu-phần-mobile-còn-lại).

## 5. Tổ chức Java

Source map: ui/PaymentCoordinator giữ state/khóa phiên, serial/SpeakerProtocol wire revision 2, serial/SpeakerService worker UART; ui/PosWindow chọn phương thức/cổng riêng, Wi-Fi/password và User API v1 token/account_number. Cart đóng băng UUID/snapshot; Domain.sameSnapshot so numeric/món không phụ thuộc thứ tự; SupabaseClient RPC hiện có, không thêm schema. Firmware ESP32_LoaThongBao, không tạo client/framework khác.

Kết quả §19: 22 tests Java PASS, native core PASS, firmware v1 build/nạp/API/audio thật; người dùng xác nhận một happy path chuyển mới → loa → Java tự thanh toán → bếp nhận. §16–18 giữ lịch sử. Chưa có số đo heap/stack thấp nhất/quota/độ trễ hoặc proof mọi mất mạng/restart/burst; không chạy lại happy path để xác minh.

UI/views, services nghiệp vụ, Auth/API client, Realtime client. Không duplicate logic database transaction; Supabase RPC state validation. Network executor/CompletableFuture, Platform.runLater chỉ updates UI, cancel subscriptions khi đóng, callback theo mã đơn/UUID để không overwrite draft mới. Không yêu cầu pattern/framework DI phức tạp.

## 6. UI bán hàng

Menu danh mục/ô ảnh/tên/giá, cùng món gộp qty/tăng/giảm/xóa, một note bill, tổng tạm. Nháp RAM/hủy local trước thanh toán, không cloud draft. Payment UUID stable/payload freeze, pending button disabled; server trả snapshot+total+mã đơn, paid immutable; Đơn mới ngay sau confirmed commit. Danh sách phục vụ riêng/kitchen done highlight, no card/call buttons until real integration. Java giữ một workspace maximized, resizable, không fullscreen; thiết kế chung và layout riêng tại [file03 §8](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#8-hợp-đồng-thiết-kế-chung-maypos-sáng-xanh-ngọc). Lịch sử Java11 tests/42 fullscreen smoke bằng fixture RAM tại §8.6 không chứng minh UI Android hoặc hosted RPC; không marketing/dummy connections.

**Bổ sung thiết kế 04/11, đã hiện thực trong UI Java:** chọn `TIEN_MAT` hoặc `CHUYEN_KHOAN`; tiền mặt giữ nút xác nhận nhận tiền, chuyển khoản có mở/chờ tiền/trạng thái thiết bị nhưng không nút xác nhận tiền. Khóa giỏ/snapshot/tổng/UUID khi chờ; một bill chờ tại một thời điểm. Cấu hình cổng loa/Wi-Fi thuộc Java; chỉ báo UART loa tách UART TFT và trạng thái API Supabase. Chi tiết tương tác và khóa phiên tại [file03](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md).

## 7. Auth/admin menu

Ba Auth email/password technical accounts pos/kitchen/admin, private.app_roles UUID role assigned operator SQL. Login POS default. Admin re-auth opens menu session, password admin replaces old custom master key implementation; no hardcoded/shared service secrets. Logout admin returns valid POS session or login again without draft loss. Tokens RAM/refresh, no automatic admin new startup, no password persistent config. Admin RPC server-enforced, menu button alone not authorization. No workforce/accounts roles beyond3 technical identities.

## 8. Thanh toán snapshot

Java sends p_ma_xac_nhan UUID,p_mon array fields ma_mon/ten_mon/don_gia/so_luong,p_ghi_chu='',p_ma_the=NULL. Server validates types/basic bounds and computes sum snapshot, no current-menu price/name lookup or reload request. One stable UUID idempotency, same payload reordered items returns old result; different content same UUID conflict. Original Java–dock RAM reservation only future, absent now. No total trusted blindly from client. Server transaction Bill+details+progress, one progress row/order.

### Hai phương thức — đã hiện thực trong source

- `TIEN_MAT`: thu ngân xác nhận đã nhận tiền mới gọi RPC. `CHUYEN_KHOAN`: Java tự gọi cùng RPC khi một giao dịch tiền vào mới đúng tài khoản và đúng phiên có số tiền **>= tổng bill**. Không cộng dồn các khoản nhỏ, không dùng tiền thừa cho bill sau/không tự hoàn.
- Một bill chờ/tổng/snapshot/UUID khóa. Baseline numeric ID trước WAIT_READY, clock cho TLS/mốc/boot; **không bank-date gate** theo lựa chọn người dùng vì giờ ngân hàng có thể làm tròn. Java giữ ID chuỗi/chống trùng và đọc bù theo ID số. Chấp nhận tiền thực tế cũ đồng bộ trễ thành ID mới có thể bị ghép nhầm, không hứa đối soát người gửi.
- Không cần mã bill trong nội dung chuyển khoản; session ID chỉ nội bộ. Người dùng chấp nhận rủi ro tiền người khác đủ lớn trong phiên bị ghép nhầm; không tuyên bố xác định đúng người gửi.
- Dành riêng transaction trước RPC; pending/unknown giữ cùng UUID/snapshot/transaction để đối chiếu/retry. RPC commit rõ mới cho đơn mới/bếp nhận; tiếng loa/ACK UART không phải commit.
- Chỉ hủy/đổi tiền mặt trước nhận tiền và sau đóng phiên rõ. Đã nhận kể cả chưa đủ hoặc kết quả chưa rõ thì không hủy/đổi. Tiền muộn không chuyển sang bill sau. Mất Wi-Fi/UART giữ phiên/đọc bù đúng phiên; restart mất phiên chặn auto, kiểm tra thủ công ngoài luồng auto.
- Phương thức/session/baseline/tập transaction ghép nằm ở Java RAM; không mặc định schema hiện có lưu phương thức/ID SePay. ESP32 NVS chỉ cấu hình/mốc audio, không cơ sở dữ liệu giao dịch thứ hai; mốc đọc loa không là dấu thanh toán. Không thêm cột/bảng/RPC/log cloud trong đợt này.

## 9. Luồng hai app

POS draft/payment→commit→Android reads full projection/ready→RPC auto receive→manual kitchen done RPC→POS highlight→cashier serves/bấm complete RPC→Bill HOAN_TAT/progress end→UI active removes. No automatically calling/ending, no fake returned card. Async update doesn't block creating next order. Timestamps bếp only progress; Java never rewrites them.

## 10. Lịch sử/menu

History only filter created day VN, search mã, view paid snapshot/join bếp; no edit/total business dashboard. Time filter translate Asia/Ho_Chi_Minh day boundaries to UTC, stable ordering/paging. Menu admin save category/item/show-hide, snapshot history stable, no physical delete API. Images copied app-owned folder/relative ref, Android need no photos, no Storage prerequisite.

## 11. Schema nguồn triển khai

Migration MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql exact names. Five public tables danh_muc_mon,mon,bill,chi_tiet_bill,tien_trinh_bep. One private.app_roles SECURITY technical table links auth.users role pos/kitchen/admin, not sixth business entity. No TheRung/LenhHeThong/device CauHinh, RF logs or command RPC.

## 12. Bill fields/states

id UUID, ma_xac_nhan UUID unique, ma_don text unique, ghi_chu max2000,tong_tien numeric(12,0),optional ma_the positive/null,trang_thai,tao/capnhat/thanh_toan/hoan_tat/huy timestamptz. No cap/gọi/trả timestamps or DA_GOI_KHACH persisted. ma_don DHyyyyMMdd-seq min4 (global not daily reset,gaps accepted). Draft CHO_THANH_TOAN/DA_HUY conceptual/schema reserved, not actual persisted flow without RPC. Rows actual DA_THANH_TOAN→BEP_DA_XONG→HOAN_TAT.

## 13. Menu/detail fields

Category UUID/ten/thu_tu>=0. Menu ma_mon text primary<=64,id_danh_muc FK,ten<=200,gia integer VND numeric12,anh optional<=2048,hien/timestamps. Details id UUID,billFK, snapshot ma_mon/ten_mon/don_gia/so_luong positive1–9999, unique bill+ma_mon; no FK snapshot item to menu required/no note per line. Payment array1–200 unique item codes, sum max999999999999, Java coalesces duplicate clicks before send.

## 14. Progress fields

UUID id,unique id_bill FK/ma_don,ma_the optional label,bep_nhan_luc,bep_xong_luc,ket_thuc_luc,phien_ban default1 increments true transitions. Checks require received before done/end after done. Two bếp markers canonical only here. No prices/full item list; kitchen reads limited projection from RPC. Ended rows still SELECT allowed for realtime end UPDATE; UI active filter, don't active-only subscription/RLS.

## 15. Reads and permissions

Authenticated pos/admin REST SELECT menu,bill,detail,progress; kitchen only safe progress plus rpc_doc_don_bep; no direct client writes incl admin. anon no data/functions, Auth unknown role RLS empty/RPC denies. Grants/RLS plus explicit per-RPC role, private schema not exposed. Fixed search_path/security definer SQL/schema-qualified helpers, no role self assignment/client service_role/database password. Backend key technical role mapping generated only actual Auth users, no default credentials.

## 16. RPC contracts

- rpc_xac_nhan_thanh_toan(UUID,jsonb,note default'',label defaultNULL) pos/admin: canonical snapshot/total/result,idempotent same UUID; no price reload/dock.
- rpc_doc_don_bep(ma_don defaultNULL) pos/kitchen/admin: active array or explicit single code array including ended, permitted name/qty/note/markers only no price/total.
- rpc_bep_nhan_don(ma_don) kitchen: auto ready display, writes once,retry same marker.
- rpc_bep_lam_xong(ma_don) kitchen: receive required, atomic done+Bill,retry no regression even completed.
- rpc_hoan_tat_don(ma_don) pos/admin: done required, atomic complete+progress end,no return gate,repeat same result.
- rpc_luu_danh_muc(id defaultNULL,ten,thu_tu default0) admin creates/updates; creation pending UI/read-back on unknown (no request ID this menu operation).
- rpc_luu_mon(ma_mon,id_danh_muc,ten,gia,anh defaultNULL,hien defaulttrue) admin upsert by code.

Exact input names/types/signatures/error messages source SQL/README. No overload. No paid cancel/refund API, no raw UPDATE; menu deletion not part current.

## 17. API errors/idempotency

SQLSTATE42501 role,22023 data/conflicting confirmation,55000 order condition,P0002 missing order. REST mapping via PostgREST API, not pretend SQLSTATE equals HTTP status without actual API test. Network timeout unknown commit retains UUID frozen snapshot, retry/read same identity. UI state doesn't declare success early. Server transaction/advisory lock serializes same UUID, doesn't need offline queue.

## 18. Realtime Java/Android

Chỉ `public.tien_trinh_bep` INSERT/UPDATE với authenticated JWT/WSS. Accepted join/rejoin yêu cầu snapshot mới; Android còn đọc snapshot HTTP độc lập lúc foreground/Refresh để không đợi WSS trước khi hiển thị. Payload là tín hiệu đọc lại, không overwrite dữ liệu mới bằng snapshot cũ hoặc xây event engine/exactly-once. Java dùng JDK WebSocket; Android SDK quản lý Phoenix/Postgres/heartbeat với guard transport SDK3.1.4 ngăn detached reconnect sau stop. Upgrade chỉ public apikey, không HTTP Authorization; JWT ở join, REST vẫn Bearer JWT. Code không tự chứng minh event delivery; kết quả Android chuẩn ở file05 §9–10.

Fix Java: bỏ riêng HTTP `Authorization` khỏi WebSocket upgrade, giữ public key URL/`apikey`; JWT vẫn ở `phx_join`/`access_token`, REST Bearer JWT không đổi. Hosted POS thật login/join được chấp nhận và `SNAPSHOT_SIGNAL` PASS, không ghi nghiệp vụ. Chưa hosted INSERT/UPDATE/ended/reconnect/heartbeat dài hạn proof; chi tiết chuẩn tại [file05 §8](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#8-sửa-lỗi-realtime-và-nhãn-thanh-toán).

## 19. Offline/session boundaries

Online chosen; no new DB writes when REST/Auth unavailable, no local business DB/pending offline queue. Realtime only unavailable but REST alive: show lost live sync, manual refresh/read+rejoin allowed. Restart recovers committed orders; draft/UUID RAM not guaranteed persisted. No deep conflict engine/multi-server/auth workflows beyond essential login/refresh.

## 20. Completion current and future

Current complete only bếp done+cashier serves/bấm; no card selection/return. Future dock RAM UI gate after physical return can be added but Supabase still no proof actual return. Don't implement fake flags now or require deferred hardware for apps/db smoke. ma_the optional label only, no current mapping restore from DB.

## 21. Device future retained

MQTT Java–dock direct, four topics pos/dock/01/{lenh,phanhoi,sukien,xacnhan}; CAP/GOI/DUNG,final PHAN_HOI_LENH,TRA/XAC_NHAN_SU_KIEN. No kitchen MQTT/cloud log. QoS1/no retained/app dedup/allocation/seq in RAM,dừng pending GOI,callback repeats no second CAP,unknown physical action manual. ACK TRA session only,no durable cloud/exactly-once afterboot. No broker/client implementation current.

## 22. TFT đã tích hợp và loa mới chốt thiết kế

TFT/UART jSerialComm–STM32–ST7789 theo hợp đồng riêng, không đổi bởi cutover loa; dock/RF/thẻ hoãn. Loa dùng **SePay User API v1 và wire UART revision 2**, account_number số tài khoản, không v2 fallback. Cập nhật kết quả ở nhật ký §19; tiền mặt/giỏ/bếp giữ nguyên nghiệp vụ.

UART0 loa JSON-LF2, TFT F103 v3 binary1: hai role cùng bật, tự quét nonce/type/UID/wire và trao cùng handle, không COM cấu hình tay/SpeakerOnly. Phiên tiền pin UID và giữ kiểm boot/session/SYNC, không chuyển lệnh/secret sang ESP khác. Provisioning Wi-Fi/User API v1 token/account_number vào NVS chỉ sau nhận dạng/STATUS hợp lệ; Auth/session/dedup RAM-only. DIN25/BCLK26/LRCLK27/MAX98357A, không PSRAM; ESP8266Audio/MP3 hữu hạn/TLS bundle/lease xuyên decoder giữ nguyên. TEST_AUDIO không tạo tiền/bill, UID không là cloud receipt. Người dùng thử/nạp board sau, không gọi mô phỏng là PASS vật lý.

## 23. Security operational choices

Hosted setup operator đã tạo3 Auth users,SQL maps private roles,publickey+JWT apps. Database password ngoài apps; không publish private schema hoặc role granting endpoint. Password admin/serverAuth thay custom key cũ. Public config đã có; mật khẩu chỉ nhập riêng tại UI/terminal, không yêu cầu đưa vào chat/source.

Java có **Supabase publishable API key công khai**, không phải custom JavaServer API key. [Cấu hình ngoài](../supabase/client-config.json) và [resource bundled](../java-pos/src/main/resources/public-config.json) cùng URL `https://lotjzhpkjjegffhrqvbw.supabase.co`/publishable key. `Config.load` tìm `../supabase/client-config.json` từ project working directory, rồi đường dẫn `supabase` tại cwd/`MayPos`, cuối cùng bundled resource; `-Dpos.config` chọn file rõ ràng, `POS_SUPABASE_URL`/`POS_SUPABASE_KEY` override môi trường. Auth requests dùng header `apikey`; API nghiệp vụ dùng `apikey` và Bearer JWT user. Key này không cấp quyền admin, không thay JWT/RLS/RPC và không được thay bằng service_role.

## 24. Scope not expanded

Không nhân sự/phân ca/nhiều cửa hàng/quầy, kho/dashboard doanh thu, e-invoice, in bill/QR/voucher hoặc sửa/hủy/hoàn tiền sau thanh toán. Tiền mặt và tự ghép chuyển khoản theo số tiền đã được duyệt **ở mức thiết kế** 04/11, không còn thuộc mục cấm phạm vi; không mở tự đối soát người gửi, cộng dồn hoặc tự hoàn. Không thiết bị giả/seed user giả/default password hoặc tuyên bố đã chạy end-to-end phần cứng loa. Artifacts gồm docs/schema/scripts, [Java POS](../java-pos/README.md) và [Android bếp](../android-kitchen/README.md); MQTT/dock chưa triển khai. Kết quả quan sát Java ở file05 §8, Android ở file05 §9; thiết kế mới không thay số kiểm chứng cũ.

## 25. Observed verification

Migration chạy PostgreSQL18.4 UTF8 Windows x64 qua embedded-postgres với Auth fixture chỉ cho test: **37 assertions nghiệp vụ/quyền PASS**. Người dùng cung cấp ảnh hosted **17 read-only và 25 workflow checks PASS** (JWT, RPC snapshot/idempotency, kitchen receive/done, POS complete). Java21.0.9 đã quan sát; Java build/UI ở file05 §8. Android đã build/cài/mở login thật; giới hạn và bằng chứng runtime tiếp theo ở file05 §9, không phải Android tests PASS hoặc hardware proof.

Bằng chứng người dùng trước sửa: IntelliJ chạy `Launcher.java`, POS `thungan@gmail.com` tạo/hiển thị `DH20261015-0002` lúc 05:00 15/10/2026, 7 × Mì tôm/70.000đ, không ghi chú. Chờ bếp nhận, nhận/xong Chưa có, Hoàn tất khóa; sidebar lỗi Realtime là lịch sử trước fix HTTP401. Sau sửa hosted authenticated join/snapshot signal PASS, chưa event/reconnect hoặc admin/history/receive/done/complete UI proof. Ảnh mới `DH20261015-0003`, 1 × Mì tôm/10.000đ, bill paid; nhãn PAID sửa thành “Đã thanh toán”, disabled, có smoke JavaFX RAM không ghi nghiệp vụ. Kết quả 11 Maven tests và giới hạn tại [file05 §8](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#8-sửa-lỗi-realtime-và-nhãn-thanh-toán).

Giới hạn “chưa receive/done/complete UI proof” ở đoạn ảnh lịch sử trên mô tả thời điểm trước báo cáo mới, không phải tình trạng hiện hành. Chu kỳ UI thành công do người dùng xác nhận ở §11 không kèm mã đơn, không được gán cho `0002/0003/0004`. Không chứng minh raw INSERT/UPDATE/ended riêng, latency, reconnect/mất mạng, background/rotation/process death, heartbeat dài hạn, retry/duplicate, admin/history hoặc mọi UI; phiếu Android biến mất sau complete chưa được báo. Không tăng các số kiểm thử cũ hoặc gọi Android NO-SOURCE là PASS.

## 26. Prerequisites and next actions

Java/ESP32 đã có source, Java đã kiểm chứng local theo [file05 §16](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#16-triển-khai-java-và-esp32-ngày-04112026). Tiếp tục build/debug firmware và UART/Wi-Fi/SePay/audio phần cứng theo quyền thực tế, không xây lại client hoặc đổi schema/Android. Không chạy lại chu kỳ manual người dùng để xác nhận; dock/RF/thẻ vẫn hoãn.

## 27. Sources

Checked official Supabase [functions](https://supabase.com/docs/guides/database/functions),[Postgres Changes](https://supabase.com/docs/guides/realtime/postgres-changes),[API security](https://supabase.com/docs/guides/api/securing-your-api),[Kotlin intro](https://supabase.com/docs/reference/kotlin/introduction). Kotlin client community not official. References not hosted test results or version selection proof. Database artifact source is migration,not old conceptual doc.

Nguồn thiết kế KDS là [Toast overview](https://dev.toasttab.com/doc/platformguide/platformKDSOverview.html),
[Square KDS](https://squareup.com/us/en/point-of-sale/restaurants/kitchen-display-system)
và [Lightspeed KDS 2.0](https://k-series-support.lightspeedhq.com/hc/en-us/articles/22708154090267-Using-the-Kitchen-Display-System-2-0).
Phân tích học/không học và ảnh nguồn ở file03 §9.1; không có chứng cứ xếp hạng
“top trending”. Các nguồn này không xác nhận hiệu năng hay kết quả chạy MayPos.

## 28. Prompt next agent

> Giữ Java/ESP32/TFT F103 v3 hiện có, theo root07 §12.6/root08/file09; hai role tự nhận trên COM bất kỳ, không COM7 cố định/tắt TFT/chọn COM. Snapshot/UUID/transaction locks/no-sum/no manual override giữ nguyên, không SQL/Android. §19 là tiền thật v1, §20 là discovery mới, không local fixture→hardware E2E. Người dùng chọn thử/nạp board sau, không mở COM/nạp/reset/gọi tiền để chứng minh. Khi được thử riêng phải giữ pin UID cùng boot/session/SYNC, không replay khoản cũ sang giỏ mới.

Với nhiệm vụ **UI bếp**, dùng [prompt file06 §7](06_Huong_Dan_Viet_Bao_Cao_Va_Prompt.md#7-prompt-tiếp-tục-ui-android-theo-hợp-đồng-thống-nhất)
và checklist thiết kế file03 §9.5; không coi đó là lệnh chạy mọi thử nghiệm
API/lifecycle hoặc quyền ghi hosted mới. Bằng chứng UI đợt tiếp tục phải được ghi
riêng khi thực quan sát, không thay lịch sử/happy path đã được người dùng xác nhận.
