# 06. Hướng dẫn agent viết tài liệu và triển khai apps

[Chỉ mục](README.md) · [Quyết định](01_Huong_Dan_Nguon_Va_Quyet_Dinh.md) · [Database/setup](../supabase/README.md).

## 1. Trạng thái cần viết đúng

Người dùng giao quyền chọn phương án chủ chốt và yêu cầu hoàn thiện docs/database cho Java–Android trước dock. Những lựa chọn triển khai đã chọn được ghi thành quyết định kỹ thuật, không tiếp tục hỏi lại database/API/RPC/Reatime hoặc ngôn ngữ Android.

Migration local37 assertions đạt. Hosted project/roles đã được người dùng setup; ảnh người dùng xác nhận **17 read-only và 25 workflow checks PASS**, gồm JWT login, snapshot/idempotency payment, kitchen receive/done và POS complete. Không gọi bằng chứng này là UI/Realtime/hardware proof; trạng thái Java tại [file05](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md), không dùng key công khai làm bằng chứng đủ quyền.

**Kết quả mới nhất:** người dùng xác nhận một chu kỳ UI bình thường thành công: Java “Xác nhận nhận tiền” → bếp tự động cập nhật đơn → bếp “Làm xong” → Java “Đã giao món, hoàn tất”. Viết là happy path POS–bếp–POS cơ bản đã được người dùng chấp nhận, không phải trợ lý chạy lại hoặc tests mới. Không có mã đơn được cung cấp; không gán mã trong ảnh cũ. Nguồn chuẩn: [file05 §11](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận).

Ảnh người dùng trước sửa sau chạy `Launcher.java` chứng minh POS tạo/hiển thị `DH20261015-0002`, 7 × Mì tôm/70.000đ, “Chờ bếp nhận”, hai mốc “Chưa có”, Hoàn tất khóa. Thông báo Realtime lỗi trong ảnh là lịch sử trước fix HTTP401; hiện hosted POS authenticated join/snapshot signal PASS. Ảnh mới `DH20261015-0003`, 1 × Mì tôm/10.000đ, bill paid; nhãn PAID đã sửa thành “Đã thanh toán”, vẫn disabled. Không suy join PASS thành hosted event delivery/receive/done/complete UI PASS; xem [file05 §8](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#8-sửa-lỗi-realtime-và-nhãn-thanh-toán).

Thiết kế tiếp nối POS/Kitchen nằm ở [file03 §8–9](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#8-hợp-đồng-thiết-kế-chung-maypos-sáng-xanh-ngọc).
Java đã có lịch sử build **11 tests PASS** và smoke JavaFX fullscreen
**42 assertions PASS** bằng fixture RAM tại file03 §8.6; không đăng nhập/ghi hosted.
Giữ riêng lịch sử này với happy path người dùng và kết quả Android. Quy ước theme,
source renderer hoặc ảnh tham khảo KDS không chứng minh UI mới đã build/cài/chạy,
không tự đóng checklist API/lifecycle/Realtime còn mở ở file05.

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
- Android đã triển khai; mở Android Studio/SDK35, Gradle JDK17 hoặc21 theo [Android README](../android-kitchen/README.md). Build quan sát JDK21, bytecode target17. Source map và ranh giới `KitchenApp` / `KitchenTheme` / stateless `KitchenScreen(state, callbacks)` ở [context §4](POS_Java_App_Context.md#4-công-nghệ-đã-chọn); đây là hợp đồng tiếp tục UI, không là bằng chứng renderer mới đã chạy. `KitchenViewModel.kt` vẫn giữ phiên/pending/ready-frame, `KitchenRepository.kt` giữ API/Realtime, `KitchenModels.kt` projection không tiền, `KitchenConfig.kt` public assets. Auth RAM-only/log NONE; SDK giữ Phoenix/heartbeat, guard transport SDK3.1.4 không là protocol engine thứ hai.
- Bản UI Bếp mới đã có bằng chứng riêng tại [file05 §12](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#12-thiết-kế-lại-ui-android-bếp-theo-theme-chung): build và 97 kiểm tra smoke fixture trên emulator. `ui/KitchenTheme.kt` là file theme; renderer `KitchenScreen` ở `ui/KitchenApp.kt`. Không coi smoke fixture là test JWT/RPC hosted hoặc tăng bộ unit tests.
- Dùng stable UUID/payment snapshot đóng băng khi pending; same ID same input return old, conflict không âm thầm overwrite. Không compare current menu.
- UI paid bill immutable, menu admin only, kitchen no money/no POS writes. Re-auth admin logout phải hết admin mà không mất draft, không master key hardcode/service role.
- Giai đoạn hiện tại không thẻ/dock gating, ma_the NULL; manual complete sau bếp done/giao món, không fake returned/called labels hoặc mocks báo đã tích hợp.
- Subscription chỉ tien_trinh_bep, cho event kết thúc; accepted join/rejoin yêu cầu snapshot. Android còn đọc snapshot HTTP đầu/Refresh độc lập với WSS; không queue offline/event engine hoặc dùng live badge để thay health API.
- Khi app feature thực sự implement, smoke bề mặt/REST/WSS thật; không lấy SQL test thay UI verification.

### 3.1. Handoff riêng giao diện bếp

- Đọc [file03 §8.2](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#82-hệ-thị-giác-thống-nhất-pos-và-kitchen)
  như bảng token duy nhất và [§9](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#9-thiết-kế-android-kitchen-tiếp-nối-pos)
  cho nguồn KDS, module, state, layout và tiêu chí chấp nhận; không tạo palette thứ hai.
- Giữ Java một workspace fullscreen; Android native SansSerif, safeDrawing/IME,
  rotation và adaptive grid. Tab dưới 840dp hoặc `fontScale > 1.3`; còn lại hai làn.
  Không áp px/sidebar/ảnh món/tiền của quầy vào màn hình bếp.
- Chỉ đổi presentation/state-to-UI/callback wiring. Renderer không gọi repository,
  tự Auth, nhận/làm xong hoặc thêm state nghiệp vụ; ready-frame ack vẫn xác nhận
  full snapshot, không phụ thuộc card lazy đã cuộn tới. Không thêm nhận thủ công.
- Báo cáo tách **spec**, **source đã sửa**, **build**, **ảnh/runtime quan sát**.
  Nếu chưa chạy thì ghi chưa chạy, không lấy việc có source/checklist thiết kế
  để tuyên bố API, reconnect, lifecycle hoặc accessibility PASS.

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

## 7. Prompt tiếp tục UI Android theo hợp đồng thống nhất

> Tiếp tục project MayPos/android-kitchen đang có, không tạo app mới. Đọc file03
> §8–9 trước thiết kế; dùng nguồn Toast/Square/Lightspeed ở §9.1 như mẫu KDS đã
> kiểm tra, không gọi “top trending” khi không có chứng cứ xếp hạng. Dùng duy
> nhất token §8.2, native SansSerif và thang chữ của Android; tách KitchenTheme,
> KitchenApp nối ViewModel, KitchenScreen stateless nhận state + callbacks.
> Giữ Java fullscreen riêng, Android adaptive/rotation/safeDrawing/IME: tab
> dưới 840dp hoặc fontScale > 1.3, còn lại hai làn; từng làn lazy adaptive
> min320dp, chữ lớn400dp, một cột vừa viewport nhỏ. Phiếu cao theo nội dung,
> lượng trái tên đầy đủ, note inset không crop, state/pending/error và CTA
> đúng §9.3; Chờ giao không có done/complete và nói thu ngân hoàn tất tại POS.
> Header gọn, menu tài khoản/Đăng xuất, Làm mới rõ; WSS badge tách HTTP sync,
> lỗi giữ board cũ không giả rỗng. Giữ API/Auth/receive/done/lifecycle hiện có,
> đặc biệt full-snapshot ready-frame trước auto receive cho cả đơn ngoài viewport.
> Không đổi SQL/schema, không thêm tiền/ảnh/admin/dock/offline/nhận thủ công.
> Happy path người dùng và Java11tests/42fullscreen smoke là lịch sử có phạm vi,
> không chạy lại để xác nhận. Chỉ ghi build/cài/ảnh/thao tác nếu thực quan sát
> trong assignment được phép; giữ checklist API/lifecycle ở file05 chưa có
> chứng cứ là chưa nghiệm thu, không tuyên bố PASS từ visual redesign.
>
> Bản redesign đã triển khai; xem file05 §12 trước tiếp tục. 97 kiểm tra smoke
> fixture và ảnh đã quan sát không phải quyền chạy lại login/receive/done hosted.
> Tái sử dụng KitchenTheme.kt/KitchenScreen hiện có, không tạo convention theme thứ hai.
