# 06. Hướng dẫn agent viết tài liệu và triển khai apps

[Chỉ mục](README.md) · [Quyết định](01_Huong_Dan_Nguon_Va_Quyet_Dinh.md) · [Database/setup](../supabase/README.md).

## 1. Trạng thái cần viết đúng

Người dùng giao quyền chọn phương án chủ chốt và yêu cầu hoàn thiện docs/database cho Java–Android trước dock. Những lựa chọn triển khai đã chọn được ghi thành quyết định kỹ thuật, không tiếp tục hỏi lại database/API/RPC/Reatime hoặc ngôn ngữ Android.

Migration local37 assertions đạt. Hosted project/roles đã được người dùng setup; ảnh người dùng xác nhận **17 read-only và 25 workflow checks PASS**, gồm JWT login, snapshot/idempotency payment, kitchen receive/done và POS complete. Không gọi bằng chứng này là UI/Realtime/hardware proof; trạng thái Java tại [file05](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md), không dùng key công khai làm bằng chứng đủ quyền.

**Kết quả mới nhất:** người dùng xác nhận một chu kỳ UI bình thường thành công: Java “Xác nhận nhận tiền” → bếp tự động cập nhật đơn → bếp “Làm xong” → Java “Đã giao món, hoàn tất”. Viết là happy path POS–bếp–POS cơ bản đã được người dùng chấp nhận, không phải trợ lý chạy lại hoặc tests mới. Không có mã đơn được cung cấp; không gán mã trong ảnh cũ. Nguồn chuẩn: [file05 §11](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận).

Ảnh người dùng trước sửa sau chạy `Launcher.java` chứng minh POS tạo/hiển thị `DH20261015-0002`, 7 × Mì tôm/70.000đ, “Chờ bếp nhận”, hai mốc “Chưa có”, Hoàn tất khóa. Thông báo Realtime lỗi trong ảnh là lịch sử trước fix HTTP401; hiện hosted POS authenticated join/snapshot signal PASS. Ảnh mới `DH20261015-0003`, 1 × Mì tôm/10.000đ, bill paid; nhãn PAID đã sửa thành “Đã thanh toán”, vẫn disabled. Không suy join PASS thành hosted event delivery/receive/done/complete UI PASS; xem [file05 §8](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#8-sửa-lỗi-realtime-và-nhãn-thanh-toán).

Năm nghiệp vụ public + private.app_roles kỹ thuật không phải thay đổi thành sáu nghiệp vụ. Nháp/hủy ở UI RAM, schema chỉ dự phòng miền trạng thái; không viết như đã có RPC hủy sau thanh toán.

## 2. Bố cục tài liệu học thuật

| Chương | Nội dung và bằng chứng |
|---|---|
| Tổng quan | Một quầy/Android bếp, online đơn/menu/bếp, mục tiêu phần cứng tương lai |
| Công nghệ | Java21/JavaFX/Maven, Kotlin/Compose, hosted Supabase/Auth/PostgREST/RPC/Postgres Changes, vai trò tương lai MQTT/UART |
| Thiết kế | Schema năm bảng+role kỹ thuật, snapshots/idempotency, quyền projection, UI/re-auth admin, luồng không dock |
| Xây dựng/thử nghiệm | Local37, hosted17/25; Java tạo đơn/join và11 Maven tests theo §8; Android build/cài/chạy/board nhận-xong theo §9; thêm một happy path UI người dùng xác nhận theo §11, không phải tests mới hoặc Android tests PASS |
| Kết luận | Happy path UI cơ bản đã được người dùng xác nhận (§11); tiếp tục raw event/reconnect, vòng đời, retry/duplicate, admin/history và các UI còn lại theo §10; không suy toàn dự án PASS; hardware sau |

25–30 trang từ đề cương chỉ định hướng, không dùng nội dung giả để đủ số trang. [doc/ gốc](../../doc/README.md) đang được cập nhật đồng bộ hợp đồng hiện hành, vẫn giữ bối cảnh học thuật/phần cứng tương lai; hạn chế cũ không sửa root đã hết hiệu lực.

## 3. Nguyên tắc coding handoff

- Đọc migration/README database trước đặt tên DTO hoặc RPC; dùng chính xác public snake_case/chữ ký, không tạo schema/framework khác.
- Java JDK HttpClient async/Jackson, JDK WebSocket protocol Supabase; không PostgreSQL password/JDBC trực tiếp app. REST giữ public key+Bearer JWT; WebSocket upgrade chỉ public key URL/`apikey`, JWT ở `phx_join`/`access_token`, không HTTP Authorization.
- Android Kotlin/Compose, supabase-kt **cộng đồng** Auth/Postgrest/Realtime, ViewModel/coroutines/StateFlow, minSDK26; không Room cho dữ liệu nghiệp vụ.
- Android đã triển khai; mở Android Studio/SDK35, Gradle JDK17 hoặc21 theo [Android README](../android-kitchen/README.md). Build quan sát JDK21, bytecode target17. `KitchenApp.kt` dựng UI, `KitchenViewModel.kt` giữ phiên/pending/ready-frame, `KitchenRepository.kt` giữ API/Realtime và `KitchenModels.kt` projection không tiền, `KitchenConfig.kt` đọc public assets. Auth RAM-only/log NONE; SDK giữ Phoenix/heartbeat, guard transport SDK3.1.4 không là protocol engine thứ hai.
- Dùng stable UUID/payment snapshot đóng băng khi pending; same ID same input return old, conflict không âm thầm overwrite. Không compare current menu.
- UI paid bill immutable, menu admin only, kitchen no money/no POS writes. Re-auth admin logout phải hết admin mà không mất draft, không master key hardcode/service role.
- Giai đoạn hiện tại không thẻ/dock gating, ma_the NULL; manual complete sau bếp done/giao món, không fake returned/called labels hoặc mocks báo đã tích hợp.
- Subscription chỉ tien_trinh_bep, cho event kết thúc; accepted join/rejoin yêu cầu snapshot. Android còn đọc snapshot HTTP đầu/Refresh độc lập với WSS; không queue offline/event engine hoặc dùng live badge để thay health API.
- Khi app feature thực sự implement, smoke bề mặt/REST/WSS thật; không lấy SQL test thay UI verification.

## 4. Checklist docs và apps

- [ ] Phân biệt SQL/API, Java11 tests, Android build/NO-SOURCE, các ảnh lịch sử và một chu kỳ UI thành công do người dùng báo (§11); không gọi NO-SOURCE là tests PASS.
- [ ] API đọc/RPC transaction role checked, không raw writes hoặc secrets client.
- [ ] Payment đầu vào/giới hạn/error/type theo SQL, total snapshot/idempotency.
- [ ] Kitchen auto receive only ready display, done manual; timestamps duy nhất progress.
- [ ] Complete hiện tại không return sensor; no fake thẻ/dock/heartbeat.
- [ ] Roles kỹ thuật pos/kitchen/admin thật được operator gán, không client self signup role.
- [ ] Rest/history theo UTC range/VN day, pagination stable, không dashboard.
- [ ] Auth admin reauth/logout preserving draft, no automatic admin restart.
- [ ] Scope đơn giản một POS/Android, không thêm offline hoặc distributed recovery.
- [ ] Đổi public config phải rebuild/reinstall APK; không nghĩ sửa JSON ngoài máy sẽ cập nhật APK đang chạy.
- [ ] Phân biệt rotation/foreground với process death và logout; không hứa lưu phiên hoặc revoke server khi mất mạng.
- [ ] Ghi kết quả theo [checklist nghiệm thu file05 §10](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#10-checklist-nghiệm-thu-phần-mobile-còn-lại), không đánh dấu PASS từ quyền cho phép, lựa chọn đăng nhập hoặc việc có source.

## 5. Nguồn

[Database functions](https://supabase.com/docs/guides/database/functions), [Postgres Changes](https://supabase.com/docs/guides/realtime/postgres-changes), [Securing API](https://supabase.com/docs/guides/api/securing-your-api), [Kotlin intro](https://supabase.com/docs/reference/kotlin/introduction) đã tra khi chọn kiến trúc. SDK Kotlin là cộng đồng, không official. Java21.0.9/build/UI proof được ghi riêng ở file05; tài liệu công nghệ không phải kết quả chạy.

## 6. Prompt triển khai dùng trực tiếp

> Đọc MayPos/doc và source/README hai app đã có. Kết quả hiện hành theo file05 §11: người dùng đã tự hoàn tất một chu kỳ UI Java xác nhận tiền → bếp tự động cập nhật → bếp làm xong → Java Đã giao món, hoàn tất. Happy path cơ bản đã chấp nhận; không dựng lại, yêu cầu Auth mới, gửi lại RPC hoặc lặp chu kỳ để xác minh. Không có mã đơn cho báo cáo mới. Ảnh/join/board ở §8–9 và quyền cũ cho trợ lý receive/done một đơn nhưng không POS complete là lịch sử, không phải bước complete còn thiếu. Tiếp tục các tình huống chưa có bằng chứng theo §10: raw INSERT/UPDATE/ended, reconnect/mất mạng, background/rotation/process death, heartbeat dài hạn, retry/duplicate, admin/history và UI còn lại; việc phiếu Android biến mất sau complete chưa được báo. Ghi dữ liệu mới ngoài phạm vi vẫn cần cho phép. Giữ hợp đồng RPC/JWT/RLS, payment snapshot/UUID, projection không tiền và hardware hoãn; không suy Android NO-SOURCE hay một happy path thành mọi tests/toàn dự án PASS.
