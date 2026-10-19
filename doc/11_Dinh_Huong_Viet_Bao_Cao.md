# Định hướng viết tài liệu và báo cáo

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Điểm mở](10_Diem_Chua_Chot.md) · [Kế hoạch/bằng chứng](12_Ke_Hoach_Tich_Hop_Danh_Gia.md)

Cập nhật 15/10/2026. Báo cáo ghi nhận Java/backend/Android đã hiện thực và MỘT chu kỳ UI POS–bếp–POS **USER-CONFIRMED** thành công; [mục 11 chuẩn](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). HTTP401 Bearer upgrade đã sửa, hosted join/snapshot signal PASS là kết quả trước. Không viết toàn bộ thành công; hardware và các kiểm thử lỗi còn hoãn/chưa đủ bằng chứng.

## 17. Bố cục năm chương học thuật

Tên đề tài/mục tiêu học thuật giữ như [README](README.md). Theo context đề cương dự kiến 25–30 trang chưa gồm phụ lục, không yêu cầu tạo kết quả giả để đủ trang.

| Chương | Nội dung có cơ sở viết |
|---|---|
| 1. Tổng quan | Bài toán tự phục vụ tại quầy, một POS/một bếp; mục tiêu phần cứng 3–5 thẻ tương lai, phạm vi hiện tại không dock |
| 2. Cơ sở lý thuyết/công nghệ | JavaFX/Maven/Jackson/JDK HTTP–WebSocket, Supabase hosted/Auth/REST/RPC/RLS/Realtime; UART/STM32/ST7789 theo hợp đồng đã duyệt 19/10; MQTT/RF/STM8/ESP32/SePay tiếp tục là tương lai |
| 3. Phân tích và thiết kế | Năm bảng thực tế, kỹ thuật `private.app_roles`, snapshot/UUID thanh toán, Android projection/nhận–xong, hoàn tất thu ngân; tách thiết kế phần cứng RAM/no cloud logs |
| 4. Xây dựng và thử nghiệm | Mã Java/backend/Android, kết quả kiểm tra từng lớp, ảnh lỗi lịch sử và fix handshake; một chu kỳ UI do người dùng xác nhận, không assistant tự chạy |
| 5. Kết luận/hướng phát triển | Happy path cơ bản đạt theo người dùng; reconnect/offline/rotation/retry trùng/gỡ đơn ended/admin/lịch sử/heartbeat/hardware còn cần bằng chứng riêng |

## Cách trình bày kiến trúc và luồng

- Hosted project `lotjzhpkjjegffhrqvbw` là database duy nhất; năm bảng public `danh_muc_mon`, `mon`, `bill`, `chi_tiet_bill`, `tien_trinh_bep`. Không gọi tám bảng là thiết kế hiện hành; không private hardware DB/cloud device logs.
- REST đọc có RLS, RPC ghi nguyên tử/idempotent kiểm tra quyền/transition, JWT theo vai trò `pos`, `kitchen`, `admin`. JavaServerPos là app, không server HTTP riêng chứa secret.
- Nháp RAM → thanh toán snapshot/UUID, thẻ NULL → đơn mới ngay → Android đọc đủ/full ready-frame tự nhận → nhân viên bếp xong → thu ngân hoàn tất. Chu kỳ UI bình thường đã được người dùng xác nhận; không suy ra trace riêng từng bước nội bộ. Không gate bếp nhận trước đơn mới/trả thẻ hoặc nút hardware giả.
- Hai mốc bếp chỉ `tien_trinh_bep`; INSERT/UPDATE Realtime chỉ bảng này gồm ended, không active-only subscription. Snapshot reconnect không replay/exactly-once; có mã không chứng minh giao sự kiện.
- Hardware là phần thiết kế học thuật tương lai: Java chọn thẻ/cấp sau nhận bếp, cảm biến/RF/nhân viên là bằng chứng riêng; trạng thái/dedup/lệnh/ACK RAM, không durable recovery hoặc cloud commit. Loa SePay độc lập, không tự ghép ngân hàng/thanh toán.

## Bằng chứng được phép đưa vào chương 4

1. Kết quả đã ghi nhận: launcher build thành công, 8 `CartTest` PASS; launcher UI login đã mở/đóng bình thường, config health 200/exit 0; SQL local PostgreSQL 18.4 UTF-8 fixture Auth 37 assertions; hosted screenshot 17 chỉ đọc + 25 workflow PASS. Ghi phạm vi mỗi lớp, không mô tả là đã kiểm chứng mọi UI hoặc WSS.
2. **Bằng chứng người dùng/ảnh trước fix:** chạy Launcher trong IntelliJ, thu ngân `thungan@gmail.com` tạo/hiển thị `DH20261015-0002`, 05:00 15/10/2026, 7 Mì tôm/70.000đ/không ghi chú. “Chờ bếp nhận”; nhận/xong “Chưa có”; nút Hoàn tất khóa. Ảnh mới xác nhận `DH20261015-0003`, 1 Mì tôm/10.000đ.
3. **Realtime trước/sau fix:** cùng ảnh cũ báo “Không kết nối được cập nhật trực tiếp. Đang thử lại...”, không phải trạng thái hiện hành. Chẩn đoán POS thực xác định HTTP 401 tại WebSocket upgrade có Bearer user JWT trong HTTP `Authorization`; transport public-key-only/anonymous join thành công. Fix bỏ riêng header này ở upgrade, giữ public key URL/`apikey`, JWT `phx_join`/`access_token` và REST JWT. Retry hosted POS thực Auth thành công, authenticated `subscription.join` được chấp nhận, nhận `SNAPSHOT_SIGNAL`, unsubscribe/logout exit 0, không ghi dữ liệu nghiệp vụ. `mvn verify` đã ghi nhận 11 tests PASS (8 giỏ + 3 loopback WebSocket thật: gateway Bearer upgrade 401, snapshot/INSERT/UPDATE ended/binding lạ, rejected join không ready/snapshot và lỗi 401 không lộ secret). Loopback không chứng minh hosted delivery/ended/reconnect/heartbeat dài hạn.
4. **USER-CONFIRMED:** một chu kỳ Java xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp làm xong → Java “Đã giao món, hoàn tất”. Không có order ID/thời điểm/thiết bị/số đo được cung cấp; không gán các ảnh đơn cũ cho chu kỳ. UI admin/lịch sử và các tình huống lỗi vẫn thiếu bằng chứng riêng.
5. Nhãn PAID đã sửa từ “Đang xác nhận…” thành “Đã thanh toán”, nút disabled; JavaFX RAM-fixture smoke đã ghi nhận PASS, không fake product hoặc ghi dữ liệu nghiệp vụ. Không biến smoke fixture thành bằng chứng UI hosted toàn luồng.
6. **Android:** build/cài APK/login emulator là bằng chứng trước chu kỳ; `testDebugUnitTest` ban đầu `NO-SOURCE`, không tests PASS. Happy path mới đã xác nhận hành vi bếp cập nhật và làm xong; không chứng minh từng packet, reconnect/offline/rotation/process death/retry trùng/gỡ đơn ended hoặc cả phone/tablet layouts.

Không chạy lại kiểm tra trong lần cập nhật tài liệu này. Không đưa password/JWT/service_role vào báo cáo; publishable key là cấu hình public, quyền thật ở Auth/RLS/RPC. Không tuyên bố installer/JRE bundled khi hiện là Maven/JAR.

## Checklist bản thảo

- [ ] Mọi sơ đồ/prompt/bảng dùng hosted/năm bảng/no dock hiện tại; hardware có nhãn tương lai.
- [ ] Không gate nhận bếp trước đơn mới hoặc gate trả thẻ trước hoàn tất hiện tại.
- [ ] Snapshot giá/tên giữ từ Java, `ma_xac_nhan` ổn định; hủy nháp RAM, không hủy paid RPC.
- [ ] Phân biệt mã đã có, kiểm tra API/SQL, ảnh UI người dùng và phần chưa chứng minh.
- [ ] Tách ảnh lỗi lịch sử, fix HTTP401, join/snapshot signal và một chu kỳ UI USER-CONFIRMED; không đồng nhất với trace event/reconnect.
- [ ] Kết luận happy path cơ bản đã đạt theo người dùng; admin/history/lifecycle/retry trùng/gỡ đơn ended/hardware vẫn theo bằng chứng riêng.
- [ ] RAM hardware không thành database/cloud logs hoặc durable/exactly-once sau restart.
- [ ] Giữ giá trị quyết định vật lý ở [06](06_Dock_The_Rung.md), [07](07_Giao_Tiep_He_Thong.md), loa độc lập [08](08_Loa_Chuyen_Khoan.md).
- [ ] Nguồn chính thức có URL; không biến cơ chế hoặc bỏ MQTT bếp thành số đo nhanh/nhẹ hơn.

Nguồn cơ chế: [Postgres Changes](https://supabase.com/docs/guides/realtime/postgres-changes), [Securing your API](https://supabase.com/docs/guides/api/securing-your-api). Chưa có số đo độ trễ/tỷ lệ/nguỡng nghiệm thu cho toàn mô hình.
