# Context hệ thống dự án POS F&B — hosted Supabase, phase không dock

Cập nhật **15/10/2026**. Context hiện hành cho đặc tả/báo cáo tiếng Việt; phân biệt quyết định, mã đã hiện thực, kết quả đã ghi nhận và phần chưa kiểm chứng.

[Chỉ mục 14 tài liệu](README.md) · [Context Java](../MayPos/doc/POS_Java_App_Context.md) · [Hợp đồng Supabase](../MayPos/doc/07_Dinh_Huong_Supabase_ServerPos.md)

**Hợp đồng hiện tại:** ONLINE, một POS Java + một Android bếp; hosted Supabase project `lotjzhpkjjegffhrqvbw` là database duy nhất. Năm bảng public nghiệp vụ `danh_muc_mon`, `mon`, `bill`, `chi_tiet_bill`, `tien_trinh_bep`; `private.app_roles` kỹ thuật phân quyền `pos`, `kitchen`, `admin`, không bảng nghiệp vụ thứ sáu. Schema/RPC chính xác theo [migration](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql). Thiết kế tám bảng đã bị thay thế, không cloud logs/private hardware DB hoặc bảng dock/lệnh/phân bổ.

Java và Android Kotlin/Compose đã có mã. **USER-CONFIRMED:** người dùng hoàn tất MỘT chu kỳ UI bình thường: Java xác nhận nhận tiền → app bếp tự động cập nhật đơn → nhân viên bếp làm xong → Java “Đã giao món, hoàn tất”. [Mục 11 — bằng chứng chuẩn và giới hạn](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không assistant tự chạy, không có order ID/thời điểm/thiết bị/số đo được cung cấp. Không dock/UART/TFT/RF/thẻ: thanh toán thẻ NULL, đơn mới ngay không chờ nhận; hoàn tất không gate trả thẻ.

## 1. Chỉ dẫn cho AI agent tiếp nhận

Viết theo bằng chứng hiện hành, không giữ mô tả cũ rồi thêm ghi chú ghi đè. Không hỏi lại hosted/năm bảng/Auth/RPC/transport hoặc phát minh schema khác. Không code/SQL/migration/network/build/tests trong cập nhật tài liệu này. Không chạy lại quan sát người dùng để xác nhận. Giữ nhãn **Đã chốt**, **Đã hiện thực trong mã**, **Bằng chứng người dùng/ảnh**, **Kết quả kiểm tra đã ghi nhận**, **Chưa kiểm chứng**, **Tương lai/hoãn**, **Chưa xác định**. Không bịa nguyên nhân lỗi, benchmark hoặc nghiệm thu UI.

Chi tiết [01](01_Huong_Dan_AI_Agent.md).

## 2. Nguồn và thứ tự ưu tiên

1. Quyết định mới/quan sát và ảnh của người dùng.
2. Migration, mã/cấu hình đã đối chiếu, context Java/hợp đồng Supabase và tài liệu root hiện hành.
3. Đề cương “Đề cương chi tiết đồ án cơ sở 3 - Hệ thống POS F&B.docx” cho mục tiêu học thuật; không tuyên bố đã đọc trực tiếp file không có.
4. Nguồn chính thức giải thích cơ chế: [Postgres Changes](https://supabase.com/docs/guides/realtime/postgres-changes), [Securing your API](https://supabase.com/docs/guides/api/securing-your-api). Không bằng chứng mô hình đạt hiệu năng.

Tên đề tài: **“Nghiên cứu và phát triển hệ thống máy POS tích hợp loa thông báo chuyển khoản và thẻ rung cho mô hình tự phục vụ trong ngành F&B”**. Báo cáo năm chương khoảng 25–30 trang chưa gồm phụ lục là định hướng, không lấp trang bằng kết quả giả. “Tích hợp” không nối dữ liệu ngân hàng loa vào POS.

## 3. Bối cảnh và mục tiêu

Một cửa hàng/quầy/bếp, thu ngân tạo đơn/đối chiếu tiền/giao món; tự phục vụ không loại bỏ thu ngân. Hiện ưu tiên luồng ứng dụng Java–Android online. Mục tiêu học thuật còn màn hình khách, dock/thẻ rung dự kiến 3–5 thẻ, loa SePay độc lập; chưa có bằng chứng phần cứng. Không nhiều POS/server/tenant hoặc quản trị toàn cửa hàng. [Phạm vi](02_Tong_Quan_Pham_Vi.md).

## 4. Quyết định đã chốt

Sổ D01–D23 đầy đủ tại [03](03_Quyet_Dinh_Da_Chot.md). D01/D02 cập nhật hosted/five-table/no-dock; D05 thu ngân tự đối chiếu tiền; D06 Android Supabase projection/nhận–xong; D19 hủy nháp RAM; D20 paid khóa nội dung; D21 hiện tại hoàn tất sau bếp xong/giao món, gate thu hồi chỉ tương lai.

D03/D04/D07–D18/D22–D23 phần vật lý giữ nguyên giá trị học thuật nhưng có phạm vi **tương lai**: UART/TFT, loa độc lập, MQTT Java–dock, một khối STM32–ESP32, thẻ STM8–nRF24L01+ mã/khe cố định, Java chọn vòng, cảm biến/nút nhân viên, gọi/dừng, không sạc/pin/kẹt, không gán trùng. D18 cấp sau nhận bếp không được dùng chặn tạo đơn mới hiện tại.

RPC nguyên tử/idempotent và Postgres Changes chỉ tiến trình đã chọn; Auth/JWT/RLS, hosted, schema/chữ ký RPC và Java client đã hiện thực, không còn “chưa chọn”.

## 5. Kiến trúc hệ thống hiện tại

| Khối | Trách nhiệm/trạng thái |
|---|---|
| POS Java | JavaFX/Auth/refresh/menu/giỏ/thanh toán/tiến độ/hoàn tất/lịch sử/admin menu đã có mã |
| Supabase hosted | Database duy nhất, REST/RLS, RPC quyền/transition nguyên tử, Auth và kỹ thuật app_roles |
| Android bếp | Auth RAM-only/projection/full ready-frame tự nhận/xác nhận xong đã hiện thực; happy path UI hai app USER-CONFIRMED, không UPDATE bảng/Bill thô; lifecycle/reconnect chưa đủ bằng chứng |

~~~mermaid
flowchart LR
    JAVA["POS Java đã có mã"] <-->|"HTTPS Auth / REST / RPC"| SUPA["Supabase hosted: 5 bảng nghiệp vụ"]
    ANDROID["Android bếp đã có mã"] <-->|"Auth / projection / nhận–xong RPC"| SUPA
    SUPA --> RT["Postgres Changes: tien_trinh_bep"]
    RT -->|"Java: authenticated join / snapshot signal PASS"| JAVA
    RT -.-> ANDROID
~~~

Mũi tên mô tả cơ chế, không trace riêng từng packet; happy path UI đã có bằng chứng người dùng. Java 21.0.9, JavaFX 21.0.7, Maven 3.9.9, Jackson 2.18.3, JDK HttpClient/WebSocket; 9 file Java và CSS. Maven/JAR chưa là installer bundled JRE. JavaServerPos là vai trò app, không HTTP server local/JDBC/database local. [Kiến trúc](04_Kien_Truc_He_Thong.md).

## 6. Quyền quyết định và API key

Supabase là nguồn có thẩm quyền, UI/Realtime không nguồn độc lập. Thu ngân quyết định tiền/giao món/hoàn tất. Bếp chỉ đọc projection phù hợp và RPC nhận/xong, không sửa tiền/món/giá/số lượng/ghi chú paid hoặc thẻ. Server kiểm tra quyền/transition/idempotency; giấu nút không thay API quyền.

Java **đã có Supabase publishable key** trong [public-config.json](../MayPos/java-pos/src/main/resources/public-config.json), cùng URL/key [client-config.json](../MayPos/supabase/client-config.json), URL `https://lotjzhpkjjegffhrqvbw.supabase.co`. Key public không `service_role`, mật khẩu admin hoặc key server Java. Config.load tìm cấu hình ngoài theo working directory rồi bundled resource; `-Dpos.config` chọn file, `POS_SUPABASE_URL`/`POS_SUPABASE_KEY` override. REST HTTP `apikey` là public key, nghiệp vụ thêm Bearer user JWT; Auth request có apikey. WebSocket upgrade chỉ public key ở URL/`apikey`, không HTTP `Authorization`; JWT vẫn gửi trong `phx_join`/`access_token`. Mật khẩu/accessToken/refreshToken/phiên chỉ RAM, không yêu cầu gửi secret vào chat.

## 7. Luồng hiện tại không dock

1. Thu ngân đăng nhập/chọn món, gộp cùng món, ghi chú chung; nháp RAM, hủy chỉ UI.
2. Tự đối chiếu tiền, đóng băng snapshot tên/giá/số lượng/ghi chú và UUID `ma_xac_nhan` trước request; pending khóa thao tác.
3. RPC thanh toán lưu bill/chi tiết đầy đủ và một tiến trình bếp nguyên tử; giữ snapshot Java gửi không refetch giá bắt buộc; thẻ NULL, không chờ app/thiết bị trong transaction.
4. Thành công mở giỏ mới ngay, không đợi nhận bếp; paid không sửa/hủy, không trở về unpaid do lỗi.
5. Android đọc đủ projection/full ready-frame → tự RPC nhận. Chu kỳ người dùng đã xác nhận bếp tự động cập nhật đơn; không đồng nhất commit/WebSocket với xác nhận bếp hoặc coi đó là trace readiness riêng.
6. Nhân viên Android RPC xong, mốc tiến trình/bill phù hợp cùng transaction; Java đọc không ghi lại timestamp bếp.
7. Thu ngân giao món/RPC hoàn tất sau bếp xong; bill và dấu kết thúc nguyên tử, không gate trả thẻ.

Request unknown giữ cùng UUID/snapshot, đối chiếu/retry cùng danh tính, không trả tiền/tạo đơn mới bằng UUID khác. Không fake commit/bán offline. [Luồng chi tiết](05_Luong_Nghiep_Vu_Trang_Thai_Don.md).

## 8. Giai đoạn đơn và hủy

Nháp RAM/chờ thanh toán → chờ bếp nhận → bếp nhận → bếp xong/chờ giao món → thu ngân hoàn tất. Đây là trình bày giai đoạn, enum/cột thực tế theo migration. Không giai đoạn đã gọi khách hiện tại hoặc bill hủy cloud từ xóa nháp. Không RPC hủy paid/hoàn tiền/sửa paid. Mốc nhận/xong chỉ `tien_trinh_bep`, không bill.

## 9. Vòng đời/lựa chọn thẻ — tương lai RAM

Dự kiến 3–5 thẻ, mã/khe cố định, Java chọn vòng trong khả dụng, dock không chọn; một thẻ một đơn đang dùng. Tách cấp (`KHA_DUNG`, `GIU_CHO_DON`, `DA_CAP`), khe (có/không/chưa rõ), rung (rung/dừng/chưa rõ), bill/lần cấp/lệnh/thứ tự. Tất cả chỉ RAM, không `TheRung`/cloud logs/database phần cứng hoặc lịch sử thẻ cloud. Stop/hết rung không thu hồi. Restart mất RAM không giả durable dedup/recovery. [Dock](06_Dock_The_Rung.md).

## 10. Cấp/trả bằng cảm biến — tương lai

Cấp chỉ sau thanh toán **và bếp nhận đã lưu**, không gate app hiện tại. `CAP_THE`: `THANH_CONG` sau cảm biến rời khe; `TU_CHOI` chưa bắt đầu; `CHUA_RO_KET_QUA` giữ/chặn thẻ kiểm tra thủ công, không tự cấp lại/thay thẻ. MQTT ACK/cơ cấu chạy không thay cảm biến; thẻ rời khe không chứng minh khách cầm. Dock không gửi `DANG_XU_LY`, Java chỉ biết chờ kết quả.

Trả cần cảm biến + xác nhận nhân viên + đúng lần cấp; bố trí nút/chọn khe còn mở. Dock ghi sự kiện RAM/chặn điều khiển lần cũ, retry cùng ID/payload tới ACK trong phiên, `TRA_THE` không expiry. Java dedup RAM trước so lần cấp; hợp lệ ghi nhận RAM/giải phóng rồi ACK, trùng trả ACK cũ, không RPC/cloud commit. Trả không tự hoàn tất. Sau restart/tình trạng vật lý chưa rõ chặn/kiểm tra thủ công, không reload giả khả dụng hoặc `DONG_BO_DOCK` recovery engine.

## 11. Hành vi thẻ con — tương lai

STM8–nRF24L01+ mã riêng, motor rung/còi/nút dừng, không bill/món/tiền; vẫn nhận/phản hồi RF khi rung. Gọi lúc đã dừng `DA_KICH_HOAT`, gọi lúc rung `DANG_RUNG` không kéo dài, dừng `DA_DUNG`, nút dừng/hết giờ chưa giải phóng. Không RF là `CHUA_RO_KET_QUA`, không chứng minh không rung. Phản hồi ứng dụng không phép đo motor. Thời lượng/nhịp/nơi cấu hình/thông số RF chưa chốt.

## 12. Giao tiếp hiện tại và tương lai

### 12.1 REST/RPC/Realtime

REST có RLS; writes RPC nguyên tử/idempotent theo migration, không last-write-wins client. Postgres Changes chỉ `tien_trinh_bep` INSERT/UPDATE gồm ended, không bill tiền/all-table/active-only/Broadcast custom pipeline. Android đã hiện thực projection món snapshot/số lượng/ghi chú không tiền/giá/secret. Snapshot khi mở/reconnect thay UI theo dữ liệu chính; không replay/queue/exactly-once/ACK bếp. Có mã không thay bằng chứng delivery. Android dùng SDK quản lý Phoenix/heartbeat; transport public-apikey-only upgrade, JWT join và guard ngăn reconnect tách rời sau stop. REST manual refresh tách live.

**Ảnh lịch sử trước fix/chu kỳ** ghi Realtime lỗi trong khi REST/Auth/tạo đơn thành công. `PrivateRealtimeDiagnosis` với POS thực xác định HTTP401 tại WebSocket upgrade có Bearer JWT trong HTTP `Authorization`; public-key-only/anonymous join thành công. Fix bỏ riêng header này, giữ public key URL/`apikey`, JWT join/access_token và REST JWT. `PrivateRealtimeRetry` sau fix Auth/authenticated join/`SNAPSHOT_SIGNAL`, unsubscribe/logout exit 0, không ghi nghiệp vụ. Không đổi key/RLS/migration. Chu kỳ UI mới bổ sung bằng chứng bếp tự động cập nhật và Java hoàn tất; packet INSERT/UPDATE/ended riêng, reconnect/heartbeat vẫn cần bằng chứng riêng. [Chi tiết giao tiếp](07_Giao_Tiep_He_Thong.md).

### 12.2 MQTT dock — hoãn, RAM/no cloud logs

Java–Mosquitto/HiveMQ–ESP32 dock, JSON/QoS 1/no retained. Bốn topic giữ `pos/dock/01/lenh`, `pos/dock/01/phanhoi`, `pos/dock/01/sukien`, `pos/dock/01/xacnhan`. Lệnh `CAP_THE`, `GOI_THE`, `DUNG_THE`; dock `PHAN_HOI_LENH` kết quả cuối liên kết `phan_hoi_cho`, `TRA_THE`; Java `XAC_NHAN_SU_KIEN` với `DA_GHI_NHAN`/`TU_CHOI`. Không `pos/bep/...`, `GUI_BILL`, `BEP_HOAN_TAT` hoặc fallback MQTT bếp.

Envelope giữ ID/loại/nguồn/đích, bill khi áp dụng, mã thẻ/lần cấp/thời điểm/hiệu lực/thứ tự/payload; field/version còn mở. Retry cùng ID/payload/thứ tự; gọi lại chủ động lệnh mới. Gọi/dừng/gọi lại chung thứ tự tăng theo lần cấp; dừng được lúc gọi chờ. Tra kết quả RAM trước deadline; deadline chỉ giới hạn bắt đầu, không hủy đã bắt đầu; kết quả muộn không đè lần mới. Từ chối RF có thể `SAI_LAN_CAP`, `LENH_CU`, `HET_HIEU_LUC`, `XUNG_DOT_THU_TU`, `THE_CHUA_CAP`, `THE_DA_THU_HOI`. ID cấp có thể làm ma_lan_cap, không bắt buộc UUID. Không lưu bền/log cloud/lịch sử lệnh, không exactly-once sau restart.

### 12.3 UART/RF — hoãn

Java–STM32–TFT UART/jSerialComm hiển thị bill/tổng/thanh toán; baud/framing/encoding/checksum/ACK/bill dài/cuộn chưa chốt. Dock một khối STM32–ESP32: ESP32 MQTT, STM32 cơ cấu/cảm biến/nRF24L01+; UART nội bộ đề xuất. RF đúng thẻ không bill, địa chỉ/kênh/tốc độ/timeout/retry/tầm hoạt động chưa chọn. Không sạc/pin/kẹt/nhận diện sai khe.

## 13. Loa SePay độc lập — hoãn

ESP32 Wi-Fi truy vấn API SePay/giao dịch tiền vào mới → module âm thanh thông báo tiền, dấu hạn chế đọc lặp theo thiết kế tương lai. Không bill ID hoặc dữ liệu sang Java/Supabase/bếp/dock; không tự ghép/xác nhận/hoàn tiền. API/chu kỳ/chống đọc lặp reboot/phát âm/module chưa chốt, chưa bằng chứng chế tạo. [08](08_Loa_Chuyen_Khoan.md).

## 14. Dữ liệu thực tế

| Bảng | Trách nhiệm |
|---|---|
| `danh_muc_mon` | Danh mục/thứ tự |
| `mon` | Menu danh mục/tên/giá/ảnh/hiện–ẩn |
| `bill` | Mã/ghi chú/tiền/trạng thái/mốc/UUID thao tác; thẻ NULL hiện tại |
| `chi_tiet_bill` | Bill/món/tên–giá snapshot/số lượng |
| `tien_trinh_bep` | Một hàng/bill đã thanh toán, nhận/xong/dấu kết thúc/phiên bản theo migration |

Không `TheRung`, `LenhHeThong`, `CauHinh` hoạt động; kỹ thuật `private.app_roles` không nghiệp vụ thứ sáu. Kiểu/enum/check/FK/index/chữ ký RPC đã theo migration, không đề xuất kiểu mới. Hai mốc bếp không bill; snapshot không đổi khi menu đổi. Không logs dock/giao dịch ngân hàng. [09](09_Du_Lieu_Khai_Niem.md).

## 15. Phạm vi/giới hạn

Mã Java có Auth/refresh/async UI/menu/giỏ/thanh toán UUID snapshot, progress/complete/history ngày Việt Nam/admin menu-danh mục-ẩn-ảnh local tách auth. UI có mã không bằng chứng tất cả đã chạy. Không paid edit/cancel/refund, bank auto-match, quản lý kho/nhân sự/chi nhánh/hóa đơn điện tử, MySQL/SQLite/database riêng/ghi kép/offline engine/MQTT bếp. Tiền mặt/in bill/QR/cảm ứng chưa bằng chứng hỗ trợ. Hardware/loa hoãn, RAM only/no cloud logs/no durable recovery.

## 16. Điểm chưa chốt/chưa kiểm chứng

Java HTTP401 Bearer upgrade đã sửa; hosted join/snapshot signal PASS đã ghi nhận. Một chu kỳ UI POS–bếp–POS đã được người dùng xác nhận, không còn gap chờ đăng nhập/nhận/xong/hoàn tất happy path. Còn packet INSERT/UPDATE/ended riêng, reconnect/heartbeat, offline/mất mạng/background/rotation/process death/retry trùng/gỡ đơn ended, admin/lịch sử/giữ draft/layouts. Backup/vận hành/installer/ngưỡng đo chưa đủ; hardware 06–08 vẫn hoãn. Không mở lại stack/hosted/Auth/schema/RPC/năm bảng. [Điểm mở](10_Diem_Chua_Chot.md).

## 17. Định hướng báo cáo

Năm chương: tổng quan; công nghệ; phân tích/thiết kế năm bảng/no dock; xây dựng/thử nghiệm theo từng lớp; kết luận theo giới hạn thật. Chương 4 tách ảnh lịch sử, Java Realtime trước/sau fix, kết quả build/API/SQL và MỘT chu kỳ UI USER-CONFIRMED. Kết luận happy path cơ bản đã đạt theo người dùng, không suy ra mọi UI/lifecycle/reconnect/performance/hardware đã nghiệm thu. [Hướng báo cáo](11_Dinh_Huong_Viet_Bao_Cao.md).

## 18. Tiến độ và bước tiếp

Kết quả đã ghi nhận trước đó: launcher build SUCCESS/8 CartTest PASS; login stage mở (empty password/kitchen email guard), launcher mở/đóng exit 0, config health 200/exit 0. SQL local PostgreSQL 18.4 UTF-8 fixture Auth: 37 assertion PASS. Hosted ảnh người dùng: 17 chỉ đọc + 25 workflow PASS chứng minh JWT/ghi/quyền/idempotency/projection/tiền/ẩn/receive/done/complete backend, không hai UI hoặc Realtime. Đơn test `DH20261015-0001` complete, menu test hidden; không xóa dữ liệu. Sau fix Realtime, `mvn verify` đã ghi nhận 11 tests PASS (8 giỏ + 3 loopback WebSocket thật: gateway Bearer upgrade HTTP 401, initial snapshot/INSERT/UPDATE ended/bỏ binding lạ, rejected join không ready/snapshot, lỗi HTTP 401 không lộ secret). Loopback không thay bằng chứng hosted delivery.

**Ảnh lịch sử trước fix/chu kỳ:** Launcher trong IntelliJ, thu ngân `thungan@gmail.com` tạo `DH20261015-0002`, 05:00 15/10/2026, 7 × Mì tôm/70.000đ/không ghi chú; chờ bếp nhận, nhận/xong chưa có, Hoàn tất khóa, Realtime “Không kết nối được cập nhật trực tiếp. Đang thử lại...”. Ảnh khác xác nhận `DH20261015-0003`, 1 × Mì tôm/10.000đ. Không gán các mã này cho chu kỳ mới vì người dùng không cung cấp định danh. Hosted join/snapshot signal là bằng chứng riêng trước chu kỳ. Nhãn PAID đã sửa “Đang xác nhận…” → “Đã thanh toán”, disabled; JavaFX RAM-fixture smoke đã ghi nhận PASS, không ghi nghiệp vụ/không thay hosted UI.

Chạy IDE dùng JDK21/Maven loaded, main `vn.pos.Launcher`, working directory `MayPos/java-pos`, không args; không cần scripts/JavaFX SDK tải tay. Android Kotlin2.1.20/Compose BOM2025.04.01, AGP8.9.2/Gradle8.11.1, supabase-kt3.1.4/Ktor3.1.2/OkHttp; min26/compile-target35, Gradle host JDK21, bytecode17. Auth RAM-only/log NONE, không DB/Room/offline/thẻ/MQTT. Phone tabs/tablet từ840dp hai cột chưa chứng minh cả hai layout. `testDebugUnitTest` ban đầu `NO-SOURCE`, không tests PASS. Sau happy path đã được người dùng xác nhận, tiếp tục phần reconnect/offline/lifecycle/retry trùng/gỡ đơn ended và UI admin/lịch sử; hardware vẫn hoãn. Không build/test/network trong cập nhật docs. [Kế hoạch](12_Ke_Hoach_Tich_Hop_Danh_Gia.md).

Chưa số đo độ trễ/tỷ lệ/ngưỡng toàn hệ thống. Bỏ MQTT bếp không tự chứng minh nhanh/nhẹ; tương lai đo riêng commit→hiển thị/nhận, xong→Java, reconnect→snapshot, phần cứng mới đo cấp→cảm biến/gọi→RF với cấu hình/số lượt thật.

## 19. Các cách hiểu sai cần tránh

- Tám bảng/hosted/Auth/RPC còn chưa chọn; dock bắt buộc trước ứng dụng: sai.
- Đợi nhận bếp để nhập đơn mới hoặc trả thẻ mới hoàn tất hiện tại: sai.
- REST tạo đơn/SQL workflow PASS chứng minh Realtime/Android/admin/history/complete UI: sai.
- Realtime ảnh cũ đã kết nối hoặc hiện vẫn lỗi chưa rõ nguyên nhân: sai. HTTP401 Bearer upgrade đã sửa, hosted join/snapshot signal PASS đã ghi nhận; chu kỳ UI mới USER-CONFIRMED không thay kiểm chứng packet/reconnect riêng.
- Public key là service_role/admin password/Java server secret; giấu nút đủ quyền: sai.
- Cloud/private DB lưu dock, ACK sau cloud commit, durable/exactly-once qua restart: sai; RAM tương lai thôi.
- MQTT ACK chứng minh cấp, không RF chứng minh không rung; stop/hết rung/trả tự complete: sai.
- Bếp xong tự gọi thẻ hoặc loa tự xác nhận tiền: sai; nhân viên quyết định.

## 20. Prompt bàn giao

> Viết báo cáo theo hosted Supabase năm bảng, Java–Android không dock. USER-CONFIRMED một chu kỳ Java xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp làm xong → Java “Đã giao món, hoàn tất”; theo [mục 11 chuẩn](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không yêu cầu đăng nhập/chạy lại để chứng minh happy path, không gán order ID/thiết bị/thời điểm/số đo không được cung cấp. Ảnh đơn cũ và lỗi trước fix là lịch sử. HTTP401 Bearer upgrade đã sửa, giữ public apikey upgrade/JWT join-refresh/REST JWT. SQL37/hosted17+25/Java11 là kết quả từng lớp đã ghi nhận; Android NO-SOURCE không tests PASS. Còn packet riêng/reconnect/offline/rotation/process death/retry trùng/gỡ đơn ended/admin/lịch sử/layouts/heartbeat/performance/hardware. Snapshot/UUID ổn định, thẻ NULL, đơn mới ngay, hoàn tất do thu ngân sau bếp xong. Hardware/loa tương lai, RAM/no cloud logs/no durable recovery. Ghi dữ liệu mới của assistant vẫn cần quyền riêng, không blanket permission từ chu kỳ người dùng. Không code/SQL/network/build/tests trong lần docs này.
