# 07. Phương án chủ chốt đã chọn để triển khai Java–Android

[Chỉ mục](README.md) · [Database/schema/setup](../supabase/README.md) · [API](04_Du_Lieu_Va_Giao_Tiep.md).

**Bổ sung dock chốt18/11/2026:** [root14 §9–10](../../doc/14_Dac_Ta_Trien_Khai_Dock_STM32_ESP32_Java.md) là thiết kế đích hai bảng kỹ thuật/RPC/sequence mới, Auth thiết bị riêng và ACK trả Supabase; thay §7 MQTT/Java RAM và các đoạn cấm schema dock như phương án tương lai. Không sửa migration fresh-install, năm bảng/RPC cũ hoặc gán device vào app_roles. Đây chưa là thay đổi đã apply; hosted có data, chỉ triển khai migration additive sau kiểm drift/backup/review và được phép riêng.

Các lựa chọn kỹ thuật được người dùng ủy quyền trong giai đoạn docs/database trước apps đã được triển khai thành schema và source Java–Android. Project hosted lotjzhpkjjegffhrqvbw có migration/ba roles/email confirmed và public config. Hiện kiểm chứng từ hai app đã có, không hỏi lại hoặc xây lại các lựa chọn đã chốt; phần chưa được quan sát theo [file05 §9–10](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#10-checklist-nghiệm-thu-phần-mobile-còn-lại).

**Nghiệm thu mới nhất:** người dùng xác nhận một chu kỳ UI bình thường Java “Xác nhận nhận tiền” → bếp tự động cập nhật đơn → bếp “Làm xong” → Java “Đã giao món, hoàn tất”. Happy path POS–bếp–POS cơ bản đã được chấp nhận; không phải trợ lý chạy lại và không có mã đơn được cung cấp. Xem [file05 §11](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận); không yêu cầu đăng nhập/lặp chu kỳ để xác minh. Raw protocol/reconnect, vòng đời, retry và toàn bộ UI vẫn không được suy ra từ kết quả này.

Quyết định 04/11/2026 bổ sung **thiết kế hai phương thức tiền mặt/chuyển khoản và loa ESP32 qua UART, đã hiện thực trong mã Java và firmware ESP32; kiểm chứng theo [file05 §16](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#16-triển-khai-java-và-esp32-ngày-04112026), chưa kiểm chứng phần cứng/SePay live**; các mô tả source/evidence hiện có không tự áp cho nhánh mới. Nguồn chuẩn: [luồng root](../../doc/05_Luong_Nghiep_Vu_Trang_Thai_Don.md), [08 — loa chuyển khoản](../../doc/08_Loa_Chuyen_Khoan.md), [07 §12.5 — UART loa](../../doc/07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-thiết-kế-v1); yêu cầu UI tại [file03 §2](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#2-màn-hình-pos).

## 1. Quyết định hiện tại

| Nội dung | Phương án và lý do |
|---|---|
| Backend | Supabase hosted: không tự vận hành PostgreSQL/Auth/Reatime server cho mô hình nhỏ |
| Java | JDK21 LTS, JavaFX21, Maven; JDK HttpClient/Jackson cho HTTPS JSON, JDK WebSocket cho Realtime; không thêm server HTTP của POS |
| Android | Kotlin/Jetpack Compose, minSDK26, ViewModel/coroutines/StateFlow, supabase-kt cộng đồng Auth/Postgrest/Realtime |
| Auth | Ba danh tính kỹ thuật email/password pos/kitchen/admin, không hệ thống nhân sự/phân ca |
| Admin menu | Re-auth user admin thay master key riêng; server role bảo vệ RPC, logout về POS hợp lệ/login lại không mất draft |
| Database | Năm bảng đơn/menu/bếp public; private.app_roles kỹ thuật kiểm tra Auth UUID, không schema thẻ/lệnh |
| Giao tiếp | HTTPS API đọc/RPC transaction; Postgres Changes chỉ tien_trinh_bep, subscribe rồi snapshot |
| Thanh toán | Hiện có Java UUID stable + snapshot, server total, ma_the NULL; thiết kế mới tiền mặt xác nhận thủ công/chuyển khoản Java tự gọi cùng RPC, không đổi signature |
| Kết thúc | Bếp done rồi POS giao món/bấm complete; không thẻ/return gate hoặc giả phần cứng |
| Ngoại lệ | UI pending/state locks, errors quyền/dữ liệu/state, RPC idempotency, token refresh/login, reconnect snapshot; không distributed recovery |

Java POS đã triển khai tại [java-pos](../java-pos/README.md), đã build và người dùng chạy IntelliJ `Launcher.java` tạo đơn thật. [Android bếp](../android-kitchen/README.md) đã có source Kotlin/Compose, compile APK, cài/mở login thật; dependency pin trong Gradle, không dynamic latest hoặc khảo sát lại framework. Auth/nghiệp vụ/event/reconnect/hai UI chỉ ghi theo bằng chứng mới nhất tại [file05 §9](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#9-triển-khai-android-bếp).

## 2. Bỏ điều kiện dock khỏi giai đoạn hiện tại

MQTT đến dock **tạm hoãn**, chưa tạo broker/client integration hoặc schema lệnh. Java không cần chọn/giữ thẻ trước payment. Không số thẻ/đã gọi/đã trả giả trong UI, không mocked sensor để mở nút. ma_the optional label giữ compatibility dữ liệu đơn cho tích hợp thật sau, current payload NULL.

Thanh toán commit được nhập Đơn mới ngay, bếp receipt/done asynchronous. Hoàn tất thủ công cần order BEP_DA_XONG, Supabase không chứng minh giao món/physical return. Khi nối dock thật sau này, điều kiện UI Java mở rộng, ranh giới thẻ RAM không cloud vẫn giữ.

UART/TFT được mở triển khai hướng A từ 19/10/2026, theo [file09](09_UART_TFT.md); không prerequisite thanh toán hoặc thay Supabase. MQTT/HiveMQ/dock/RF vẫn tương lai. Thiết kế mới dùng ESP32 + USB–UART riêng + MAX98357A I2S/loa; không TFT/QR trong khối loa, không thay khối STM32/TFT hoặc chiếm mặc định COM7. Java chọn cổng loa riêng. Nhánh `TIEN_MAT` giữ nút xác nhận; `CHUYEN_KHOAN` không xác nhận tiền thủ công, Java tự gọi RPC sau một giao dịch tiền vào mới đúng tài khoản `>=` tổng bill.

## 3. Bảo mật đơn giản nhưng thực

- Auth user chưa app role không có dữ liệu; role private operator gán UUID thật, không public profile tự cập nhật role.
- pos/admin đọc menu/Bill/detail/progress và payment/complete; admin menu RPC thêm quyền; kitchen raw data tiền RLS không cho, chỉ projection/progress/receive/done.
- No direct client table writes, no service_role/database password hoặc reusable master key trong app.
- Role kỹ thuật riêng admin đảm bảo key menu không chỉ UI illusion. Password/token theo Auth, RAM sessions, không tự admin khi restart. Logout/re-auth mất admin credentials phải kết thúc quyền admin thật.
- Auth Java vẫn RAM-only, không JWT/mật khẩu Supabase ra UART. Thiết kế loa cho Java provisioning SSID/mật khẩu Wi-Fi qua UART và lưu NVS ESP32; SePay v2/token/tài khoản nhận cũng theo kênh này và NVS. Không log/phản hồi lại/commit secret, không token ngân hàng vào Supabase hoặc bếp. NVS cấu hình/mốc audio của loa không đổi RAM-only của Auth hay dock; session/ID xử lý/ACK chờ của loa ở RAM.
- Supabase RPC security definer cố định search_path/schema qualify, explicit grants/revoke, private schema không exposed; không API function overload.

## 4. Schema và RPC cụ thể

Nguồn triển khai là SQL migration và setup README. UUID row/request, numeric12 VND, timestamptz UTC/VN display, ma_don date VN+sequence không reset. Chỉ hai mốc bếp tại progress. Snapshot không FK bắt buộc mã món menu để không current-price lookup.

Bảy RPC: payment, kitchen projection, receive, done, complete, save category, save item. Không RPC tạo/cấp/gọi/dừng/ghi RF/TRA. Payment stable same UUID+canonical payload returns old; diff payload reject. Receive/done theo mã đơn+role, repeat mốc cũ; complete after done atomic end progress. Auth roles/inputs/error contracts tại file04.

Thiết kế chuyển khoản **không thêm schema/RPC/parameter**: phương thức, session, transaction ID SePay và trạng thái mở/chờ/chưa đủ/reserved/unknown chỉ thuộc RAM client, không có cột phương thức hoặc trạng thái cloud mới. Supabase không gọi SePay, không kiểm chứng/đối soát tiền ngân hàng; chỉ nhận lời gọi đã được Java quyết định rồi áp Auth/validation/idempotency hiện có. `bill`/`chi_tiet_bill`/`tien_trinh_bep` giữ nguyên commit nguyên tử, `ma_the=NULL`; bếp chỉ đọc được đơn sau commit, không từ loa/UART.

## 5. Mạng/UI/runtime

Java calls async, callback Platform.runLater, correct UUID/order association; không chặn UI hoặc override draft mới. Android Compose StateFlow lifecycle, ready display auto receipt, button done pending lock, no DB local.

Realtime subscribe tien_trinh_bep INSERT/UPDATE with JWT; allow ended rows to deliver UPDATE completion; UI active filtering not RLS active-only. On start/rejoin query snapshot active and reconcile simple version/read order. Không custom Broadcast/trigger/event bus/poll all tables.

Riêng Android, lần đọc snapshot HTTP khi vào foreground/Refresh không phải đợi WSS, còn accepted join/rejoin tạo thêm yêu cầu đọc mới. Auto receive chỉ sau full board sẵn frame, áp dụng cho mọi đơn đang chờ trong snapshot chứ không phải nhân viên bấm nhận từng đơn. Background dừng subscription/auto-receive, không phát lại ý định Làm xong; Auth refresh vẫn có thể giữ trong RAM. Rotation giữ ViewModel, process death mất phiên. Chi tiết triển khai tại [file03 §7](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#7-vòng-đời-và-lỗi-tối-thiểu-của-android-đã-hiện-thực).

REST mất chặn writes; Realtime mất nhưng REST còn cho refresh/snapshot có chủ đích. Payment result unknown freeze same payload/UUID; no new confirm ID. Hủy nháp trước mở phiên/nhận tiền là local RAM, không cloud cancel; phiên chuyển khoản phải đóng rõ như hợp đồng dưới đây. No after-payment refund, multi-counter/offline recovery.

### 5.1. Hợp đồng phiên chuyển khoản — hợp đồng đã hiện thực trong mã

- Chỉ một bill chờ; khóa snapshot/tổng/`ma_xac_nhan` trước mở phiên. Java hiển thị đang mở, chưa báo sẵn sàng cho khách đến khi ESP32 lấy baseline SePay thành công và thống nhất mốc mở tin cậy, loại giao dịch cũ. Không đủ baseline/thời gian thì không bật auto.
- Một giao dịch tiền vào mới đúng tài khoản `>=` tổng bill mới đủ. Không cộng dồn khoản nhỏ, dùng dư cho bill sau hay tự hoàn. Không yêu cầu mã bill khách nhập; session/transaction ID chỉ nội bộ. Người dùng chấp nhận rủi ro khoản người khác đủ lớn bị ghép nhầm, không coi so tiền là xác minh người chuyển.
- Hiển thị riêng đang mở/chờ/chưa đủ/đã dành riêng/RPC pending hoặc unknown; transaction đủ tiền phải **reserved cho UUID/snapshot trước RPC**. Unknown giữ cùng UUID/snapshot/transaction, đối chiếu/retry cùng danh tính; không giải phóng transaction, tạo bill mới, hủy hay chuyển tiền mặt.
- Sau nhận tiền kể cả chưa đủ, khóa hủy/đổi tiền mặt/Đơn mới/thoát; khoản đủ tiếp theo vẫn phải tự đủ toàn bộ tổng. Trước nhận tiền, hủy/đổi/thoát chỉ sau kết quả đóng rõ và xử lý sự kiện trước kết quả; đóng chưa rõ giữ khóa. Nút đóng Windows/đổi module/đăng xuất không được làm mất phiên để vượt khóa.
- Mất Wi-Fi/API/UART giữ bill/phiên; reconnect khi hai bên còn phiên phải đọc bù mọi giao dịch đúng phiên, không chỉ bản ghi mới nhất. Java/ESP32 restart mất phiên/đổi boot: chặn auto và kiểm tra thủ công ngoài auto; không thiết kế nút xác nhận chuyển khoản override, không lấy tiền cũ cho bill mới. Khoản đến muộn sau đóng không tự gán sang phiên sau. Không hứa durable recovery hoặc exactly-once.
- Audio lỗi không chặn gửi/xử lý giao dịch; tiếng loa “Đã nhận … đồng” không phải thông báo cloud commit. API v2 đã chọn, nguồn chính thức, mốc mở/đóng và giới hạn theo root 08; wire contract theo root 07 §12.5. Mặc định polling 6 giây và protocol timing là thiết kế, không phải số đo runtime; API/firmware đã có source.

## 6. Database triển khai và proof

Migration cài mới đã viết, local PostgreSQL18.4 UTF8 đã chạy **37 behavioral/security assertions PASS**, luồng payment→receive→done→complete thật cùng permission/retry và round-trip tiếng Việt. PostgreSQL local không phục vụ apps và không DB sản phẩm thứ hai.

Hosted Auth health HTTP200/public REST Bill/progress denied HTTP401/42501 đã kiểm tra. Ảnh người dùng xác nhận ba roles cùng **17 read-only và 25 workflow checks PASS**, gồm JWT login và RPC ghi nghiệp vụ. Password nhập ẩn ở terminal, không lưu token/password. WebSocket delivery và hai ứng dụng phải có bằng chứng riêng; không lấy local SQL fixture thay hosted proof. Java POS tại `../java-pos`, trạng thái kiểm chứng mới nhất ở file05.

Ảnh người dùng `DH20261015-0002`, Chờ bếp nhận, nhận/xong Chưa có và Hoàn tất khóa là bằng chứng lịch sử trước fix HTTP401. Java đã bỏ HTTP Authorization khỏi upgrade, giữ public key URL/`apikey` và JWT trong join/access_token; hosted POS authenticated join/snapshot signal PASS. Các giới hạn UI receive/done/complete tại thời điểm đó không phủ nhận chu kỳ UI mới người dùng đã hoàn tất (§11); không gán mã đơn cũ cho chu kỳ mới. Tiếp theo chỉ nghiệm thu tình huống còn thiếu ở §10, không coi quyền cũ không tự POS complete là bước người dùng chưa làm; mọi ghi dữ liệu mới ngoài phạm vi vẫn cần được cho phép.

Android đã có happy path UI được người dùng xác nhận (§11); không yêu cầu Auth/RPC lại để xác minh. Các trường hợp còn thiếu theo §10 giữ nguyên, mọi ghi hosted mới cần quyền phù hợp. UART/TFT mở 19/10/2026 và kiểm chứng riêng; MQTT/dock/RF vẫn hoãn. Loa/chuyển khoản tự động đã duyệt thiết kế 04/11/2026 nhưng đã hiện thực trong mã Java và firmware ESP32; kiểm chứng theo [file05 §16](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#16-triển-khai-java-và-esp32-ngày-04112026), chưa kiểm chứng phần cứng/SePay live; không suy happy path thủ công hoặc evidence UI/SQL/TFT trước đây thành kết quả nhánh mới hay toàn dự án PASS.

## 7. Tương lai dock/RF/thẻ — giữ quyết định, chưa triển khai

Một dock STM32–ESP32, thẻ STM8–nRF24L01+, Java chọn thẻ phiên RAM/MQTT trực tiếp, not DB. CAP/GOI/DUNG, final PHAN_HOI_LENH, TRA/XAC_NHAN_SU_KIEN; QoS1/no retained/dedup/allocation/control seq/stop pending call. ACK TRA chỉ session RAM, no Supabase commit, no exactly-once after boot. Same command retry no second actuation, unknown CAP retain/manual check. Không tự gọi bếp xong/auto complete return. Cơ chế/params này không phải prerequisite app giai đoạn hiện tại.

[Root doc](../../doc/README.md) được cập nhật đồng bộ hợp đồng hiện tại và giữ bối cảnh phần cứng tương lai; hạn chế cũ không sửa root đã hết hiệu lực. Thiết kế tám bảng/DB thẻ cũ không còn nguồn triển khai; migration/API thực và quyết định người dùng mới nhất là thẩm quyền.
