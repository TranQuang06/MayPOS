# Context triển khai POS Java và Android bếp

Bản4.2, ngày15/10/2026. [Chỉ mục](README.md) · [Schema/setup thật](../supabase/README.md) · [Quyết định kỹ thuật](07_Dinh_Huong_Supabase_ServerPos.md).

## 1. Nhiệm vụ hiện tại

Java POS tại `MayPos/java-pos` và Android tại `MayPos/android-kitchen` đã triển khai/build/chạy thật. **Người dùng xác nhận một chu kỳ UI bình thường đã hoàn tất:** Java “Xác nhận nhận tiền” → bếp tự động cập nhật đơn → bếp “Làm xong” → Java “Đã giao món, hoàn tất”. Happy path POS–bếp–POS cơ bản đã chấp nhận, không phải trợ lý chạy lại; không có mã đơn được cung cấp. [File05 §11](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận) là nguồn kết quả hiện hành; Java/Android §8–9 giữ lịch sử trước đó. Không dựng lại hoặc yêu cầu Auth/lặp chu kỳ để xác minh. MQTT/hardware vẫn hoãn.

## 2. Bối cảnh/nguồn ưu tiên

Đề tài POS F&B tự phục vụ với loa/thẻ rung; một quầy/một POS/một Android bếp, dự kiến3–5 thẻ ở tương lai. Quyết định người dùng mới nhất và migration/API thực là nguồn ưu tiên; MayPos/doc và [root doc](../../doc/README.md) cập nhật đồng bộ, hạn chế cũ không sửa root đã hết hiệu lực. Root giữ bối cảnh học thuật/phần cứng tương lai, không duy trì kiến trúc DB thiết bị cũ. Đề cương được nguồn nhắc, không tuyên bố đã đọc trực tiếp `.docx`; thông số chưa đo không viết như thực nghiệm.

Với giao diện, đọc [file03 §8–9](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#8-hợp-đồng-thiết-kế-chung-maypos-sáng-xanh-ngọc)
như hợp đồng thiết kế: §8.2 là bảng token chung duy nhất, §8.3 tách nền tảng,
§9 là đặc tả Kitchen và so sánh KDS có nguồn. Yêu cầu người dùng mới nhất và
nghiệp vụ/API thật ưu tiên hơn mẫu UI bên ngoài; source cho biết hiện thực đã có,
[file05](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md) cho biết điều đã quan sát. Thiết kế
hoặc source không tự thành bằng chứng cài APK/Realtime/lifecycle PASS.

## 3. Kiến trúc chạy giai đoạn này

Java UI→Supabase Auth/PostgREST/RPC, Android→Auth/projection/receive/done. Supabase database menu/đơn/bếp, Postgres Changes progress→hai app. ServerPos là vai trò Java, không thêm local HTTP server/PostgreSQL password/JDBC/MySQL/SQLite/Room/offline DB. No MQTT/COM/TFT/RF runtime prerequisite. Payment/complete không thẻ gate; ma_the NULL, no fake hardware.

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

UI/views, services nghiệp vụ, Auth/API client, Realtime client. Không duplicate logic database transaction; Supabase RPC state validation. Network executor/CompletableFuture, Platform.runLater chỉ updates UI, cancel subscriptions khi đóng, callback theo mã đơn/UUID để không overwrite draft mới. Không yêu cầu pattern/framework DI phức tạp.

## 6. UI bán hàng

Menu danh mục/ô ảnh/tên/giá, cùng món gộp qty/tăng/giảm/xóa, một note bill, tổng tạm. Nháp RAM/hủy local trước thanh toán, không cloud draft. Payment UUID stable/payload freeze, pending button disabled; server trả snapshot+total+mã đơn, paid immutable; Đơn mới ngay sau confirmed commit. Danh sách phục vụ riêng/kitchen done highlight, no card/call buttons until real integration. Java giữ một workspace fullscreen, không resize/Esc/windowed; thiết kế chung và layout riêng tại [file03 §8](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#8-hợp-đồng-thiết-kế-chung-maypos-sáng-xanh-ngọc). Lịch sử Java11 tests/42 fullscreen smoke bằng fixture RAM tại §8.6 không chứng minh UI Android hoặc hosted RPC; không marketing/dummy connections.

## 7. Auth/admin menu

Ba Auth email/password technical accounts pos/kitchen/admin, private.app_roles UUID role assigned operator SQL. Login POS default. Admin re-auth opens menu session, password admin replaces old custom master key implementation; no hardcoded/shared service secrets. Logout admin returns valid POS session or login again without draft loss. Tokens RAM/refresh, no automatic admin new startup, no password persistent config. Admin RPC server-enforced, menu button alone not authorization. No workforce/accounts roles beyond3 technical identities.

## 8. Thanh toán snapshot

Java sends p_ma_xac_nhan UUID,p_mon array fields ma_mon/ten_mon/don_gia/so_luong,p_ghi_chu='',p_ma_the=NULL. Server validates types/basic bounds and computes sum snapshot, no current-menu price/name lookup or reload request. One stable UUID idempotency, same payload reordered items returns old result; different content same UUID conflict. Original Java–dock RAM reservation only future, absent now. No total trusted blindly from client. Server transaction Bill+details+progress, one progress row/order.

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

## 22. Other hardware future

Dock STM32–ESP32 oneblock fixedslots/sensor+staff,Java chooses; thẻ STM8–nRF24L01+ rung/còi/nút; no sạc/pin/kẹt/wrongslot autoidentification. UART jSerialComm STM32TFT framing/encoding/ACK parameters open later; ESP32 loa SePay independent no transfer match automatically. Current Java/Android no UART/RF integration proof.

## 23. Security operational choices

Hosted setup operator đã tạo3 Auth users,SQL maps private roles,publickey+JWT apps. Database password ngoài apps; không publish private schema hoặc role granting endpoint. Password admin/serverAuth thay custom key cũ. Public config đã có; mật khẩu chỉ nhập riêng tại UI/terminal, không yêu cầu đưa vào chat/source.

Java có **Supabase publishable API key công khai**, không phải custom JavaServer API key. [Cấu hình ngoài](../supabase/client-config.json) và [resource bundled](../java-pos/src/main/resources/public-config.json) cùng URL `https://lotjzhpkjjegffhrqvbw.supabase.co`/publishable key. `Config.load` tìm `../supabase/client-config.json` từ project working directory, rồi đường dẫn `supabase` tại cwd/`MayPos`, cuối cùng bundled resource; `-Dpos.config` chọn file rõ ràng, `POS_SUPABASE_URL`/`POS_SUPABASE_KEY` override môi trường. Auth requests dùng header `apikey`; API nghiệp vụ dùng `apikey` và Bearer JWT user. Key này không cấp quyền admin, không thay JWT/RLS/RPC và không được thay bằng service_role.

## 24. Scope not expanded

No workforce/shifts/multi-store/counters,kho/doanhthu dashboard,e-invoice,paper/QR/voucher/cash/refund/cancelpaid unless new request. No mocked device/seed fake users/default passwords or claimed end-to-end hardware. Artifacts gồm docs/schema/scripts, [Java POS](../java-pos/README.md) và [Android bếp](../android-kitchen/README.md); MQTT/dock chưa triển khai. Kết quả quan sát Java tại file05 §8, Android tại file05 §9.

## 25. Observed verification

Migration chạy PostgreSQL18.4 UTF8 Windows x64 qua embedded-postgres với Auth fixture chỉ cho test: **37 assertions nghiệp vụ/quyền PASS**. Người dùng cung cấp ảnh hosted **17 read-only và 25 workflow checks PASS** (JWT, RPC snapshot/idempotency, kitchen receive/done, POS complete). Java21.0.9 đã quan sát; Java build/UI ở file05 §8. Android đã build/cài/mở login thật; giới hạn và bằng chứng runtime tiếp theo ở file05 §9, không phải Android tests PASS hoặc hardware proof.

Bằng chứng người dùng trước sửa: IntelliJ chạy `Launcher.java`, POS `thungan@gmail.com` tạo/hiển thị `DH20261015-0002` lúc 05:00 15/10/2026, 7 × Mì tôm/70.000đ, không ghi chú. Chờ bếp nhận, nhận/xong Chưa có, Hoàn tất khóa; sidebar lỗi Realtime là lịch sử trước fix HTTP401. Sau sửa hosted authenticated join/snapshot signal PASS, chưa event/reconnect hoặc admin/history/receive/done/complete UI proof. Ảnh mới `DH20261015-0003`, 1 × Mì tôm/10.000đ, bill paid; nhãn PAID sửa thành “Đã thanh toán”, disabled, có smoke JavaFX RAM không ghi nghiệp vụ. Kết quả 11 Maven tests và giới hạn tại [file05 §8](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#8-sửa-lỗi-realtime-và-nhãn-thanh-toán).

Giới hạn “chưa receive/done/complete UI proof” ở đoạn ảnh lịch sử trên mô tả thời điểm trước báo cáo mới, không phải tình trạng hiện hành. Chu kỳ UI thành công do người dùng xác nhận ở §11 không kèm mã đơn, không được gán cho `0002/0003/0004`. Không chứng minh raw INSERT/UPDATE/ended riêng, latency, reconnect/mất mạng, background/rotation/process death, heartbeat dài hạn, retry/duplicate, admin/history hoặc mọi UI; phiếu Android biến mất sau complete chưa được báo. Không tăng các số kiểm thử cũ hoặc gọi Android NO-SOURCE là PASS.

## 26. Prerequisites and next actions

Project hosted/schema/roles/email confirmed đã có; public config không chứa password. Java handshake HTTP401 đã sửa. Một happy path UI hai app đã được người dùng tự hoàn tất (§11); không chạy lại Auth/receive/done/complete để xác nhận. Tiếp tục tình huống còn lại ở §10, nhất là raw event/reconnect, vòng đời, retry/duplicate, admin/history/giữ draft và quan sát loại phiếu Android sau complete. Quyền cũ cho trợ lý nhận/làm xong một đơn nhưng không tự POS complete là lịch sử, không phải bước người dùng chưa hoàn tất hoặc quyền ghi mới toàn diện. Chỉ cần operator xác thực khi phiên thực sự cần đăng nhập cho công việc mới; mọi ghi dữ liệu ngoài phạm vi vẫn cần cho phép. Hardware sau, không đổi key/RLS/schema cho lỗi đã sửa.

## 27. Sources

Checked official Supabase [functions](https://supabase.com/docs/guides/database/functions),[Postgres Changes](https://supabase.com/docs/guides/realtime/postgres-changes),[API security](https://supabase.com/docs/guides/api/securing-your-api),[Kotlin intro](https://supabase.com/docs/reference/kotlin/introduction). Kotlin client community not official. References not hosted test results or version selection proof. Database artifact source is migration,not old conceptual doc.

Nguồn thiết kế KDS là [Toast overview](https://dev.toasttab.com/doc/platformguide/platformKDSOverview.html),
[Square KDS](https://squareup.com/us/en/point-of-sale/restaurants/kitchen-display-system)
và [Lightspeed KDS 2.0](https://k-series-support.lightspeedhq.com/hc/en-us/articles/22708154090267-Using-the-Kitchen-Display-System-2-0).
Phân tích học/không học và ảnh nguồn ở file03 §9.1; không có chứng cứ xếp hạng
“top trending”. Các nguồn này không xác nhận hiệu năng hay kết quả chạy MayPos.

## 28. Prompt next agent

> Đọc MayPos/doc và source/README hai app đã có. Kết quả hiện hành file05 §11: người dùng đã tự hoàn tất một chu kỳ UI Java xác nhận tiền → bếp tự động cập nhật → bếp làm xong → Java Đã giao món, hoàn tất. Happy path cơ bản đã chấp nhận; không yêu cầu Auth mới hoặc gửi lại RPC/lặp chu kỳ để xác minh, không gán mã đơn cũ cho báo cáo không định danh này. Java/board và giới hạn ở §8–9 là lịch sử; quyền cũ không tự POS complete không còn là thiếu bằng chứng complete của người dùng, cũng không cấp quyền ghi mới. Tiếp tục chỉ các tình huống chưa có bằng chứng theo §10: raw event/reconnect/mất mạng, vòng đời, heartbeat dài hạn, retry/duplicate, admin/history/giữ draft và phiếu Android biến mất sau complete. Giữ RPC/JWT/RLS, payment UUID snapshot, projection không tiền, ready-frame auto receive, done thủ công, Auth RAM-only/log NONE và progress-only Realtime. Snapshot HTTP Android độc lập WSS; SDK giữ Phoenix/heartbeat, guard SDK3.1.4 không engine thứ hai. Config APK đổi phải rebuild/reinstall. Không chat/repo secrets, không suy NO-SOURCE hay một happy path thành toàn dự án PASS; hardware hoãn.

Với nhiệm vụ **UI bếp**, dùng [prompt file06 §7](06_Huong_Dan_Viet_Bao_Cao_Va_Prompt.md#7-prompt-tiếp-tục-ui-android-theo-hợp-đồng-thống-nhất)
và checklist thiết kế file03 §9.5; không coi đó là lệnh chạy mọi thử nghiệm
API/lifecycle hoặc quyền ghi hosted mới. Bằng chứng UI đợt tiếp tục phải được ghi
riêng khi thực quan sát, không thay lịch sử/happy path đã được người dùng xác nhận.
