# 06. Hướng dẫn agent viết tài liệu và triển khai apps

[Chỉ mục](README.md) · [Quyết định](01_Huong_Dan_Nguon_Va_Quyet_Dinh.md) · [Database/setup](../supabase/README.md).

## 1. Trạng thái cần viết đúng

Người dùng giao quyền chọn phương án chủ chốt và yêu cầu hoàn thiện docs/database cho Java–Android trước dock. Những lựa chọn triển khai đã chọn được ghi thành quyết định kỹ thuật, không tiếp tục hỏi lại database/API/RPC/Realtime hoặc ngôn ngữ Android. Quyết định 04/11/2026 đã duyệt hai phương thức tiền mặt/chuyển khoản và tích hợp SePay → ESP32 → USB-UART → Java, đã hiện thực trong mã Java và firmware ESP32; kiểm chứng theo [file05 §16](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#16-triển-khai-java-và-esp32-ngày-04112026), chưa kiểm chứng phần cứng/SePay live. Quyền docs-only trước đã được thay bằng quyền triển khai Java/ESP32; không mở SQL/Android.

Migration local37 assertions đạt. Hosted project/roles đã được người dùng setup; ảnh người dùng xác nhận **17 read-only và 25 workflow checks PASS**, gồm JWT login, snapshot/idempotency payment, kitchen receive/done và POS complete. Không gọi bằng chứng này là UI/Realtime/hardware proof; trạng thái Java tại [file05](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md), không dùng key công khai làm bằng chứng đủ quyền.

**Bằng chứng happy path thủ công:** người dùng xác nhận một chu kỳ UI bình thường thành công: Java “Xác nhận nhận tiền” → bếp tự động cập nhật đơn → bếp “Làm xong” → Java “Đã giao món, hoàn tất”. Viết là happy path POS–bếp–POS với xác nhận tiền thủ công đã được người dùng chấp nhận, không phải bằng chứng tự thanh toán SePay, trợ lý chạy lại hoặc tests mới. Không có mã đơn được cung cấp; không gán mã trong ảnh cũ. Nguồn chuẩn: [file05 §11](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận).

Ảnh người dùng trước sửa sau chạy `Launcher.java` chứng minh POS tạo/hiển thị `DH20261015-0002`, 7 × Mì tôm/70.000đ, “Chờ bếp nhận”, hai mốc “Chưa có”, Hoàn tất khóa. Thông báo Realtime lỗi trong ảnh là lịch sử trước fix HTTP401; hiện hosted POS authenticated join/snapshot signal PASS. Ảnh mới `DH20261015-0003`, 1 × Mì tôm/10.000đ, bill paid; nhãn PAID đã sửa thành “Đã thanh toán”, vẫn disabled. Không suy join PASS thành hosted event delivery/receive/done/complete UI PASS; xem [file05 §8](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#8-sửa-lỗi-realtime-và-nhãn-thanh-toán).

Thiết kế tiếp nối POS/Kitchen nằm ở [file03 §8–9](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#8-hợp-đồng-thiết-kế-chung-maypos-sáng-xanh-ngọc).
Java đã có lịch sử build **11 tests PASS** và smoke JavaFX fullscreen
**42 assertions PASS** bằng fixture RAM tại file03 §8.6; không đăng nhập/ghi hosted.
Giữ riêng lịch sử này với happy path người dùng và kết quả Android. Quy ước theme,
source renderer hoặc ảnh tham khảo KDS không chứng minh UI mới đã build/cài/chạy,
không tự đóng checklist API/lifecycle/Realtime còn mở ở file05.

Năm nghiệp vụ public + private.app_roles kỹ thuật không phải thay đổi thành sáu nghiệp vụ. Nháp/hủy ở UI RAM, schema chỉ dự phòng miền trạng thái; không viết như đã có RPC hủy sau thanh toán. Thiết kế phương thức/session/transaction ID ở client RAM không thêm cột phương thức hoặc server kiểm chứng ngân hàng. ESP32 NVS chỉ cấu hình/mốc audio; không đổi Auth Java RAM-only hoặc dock RAM-only. Nguồn quyết định là [luồng gốc](../../doc/05_Luong_Nghiep_Vu_Trang_Thai_Don.md), [SePay/loa](../../doc/08_Loa_Chuyen_Khoan.md) và [giao tiếp gốc §12.5](../../doc/07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-thiết-kế-v1); không lặp hoặc đặt một wire spec khác.

## 2. Bố cục tài liệu học thuật

| Chương | Nội dung và bằng chứng |
|---|---|
| Tổng quan | Một quầy/Android bếp, online đơn/menu/bếp; hai phương thức đã có source Java/ESP32, dock/RF/thẻ vẫn tương lai |
| Công nghệ | Java21/JavaFX/Maven, Kotlin/Compose, hosted Supabase/Auth/PostgREST/RPC/Postgres Changes; UART/TFT theo hợp đồng 19/10; SePay API v2 → ESP32 → USB-UART riêng → Java và MAX98357A I2S/loa là thiết kế 04/11 chưa kiểm chứng, MQTT/dock/RF vẫn tương lai |
| Thiết kế | Schema năm bảng+role kỹ thuật, snapshots/idempotency, quyền projection, UI/re-auth admin, luồng không dock; tiền mặt xác nhận thủ công và chuyển khoản tự RPC hiện có, baseline/phiên/dedup/unknown, giới hạn RAM–NVS và rủi ro ghép nhầm đã chấp nhận |
| Xây dựng/thử nghiệm | Giữ local37/hosted17/25, Java11/fullscreen42 và Kitchen97/68 là lịch sử. Java32 tests/local UI46 checks mới theo [file05 §16](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#16-triển-khai-java-và-esp32-ngày-04112026); không phải hosted write, SePay live hoặc hardware E2E. Firmware chỉ ghi build/runtime theo nhật ký, không suy green từ source |
| Kết luận | Happy path UI manual đã được người dùng xác nhận (§11); tiếp tục raw event/reconnect, vòng đời, retry/duplicate, admin/history và UI theo §10 khi được giao. Thiết kế auto 04/11 đã hiện thực trong mã Java và firmware ESP32; kiểm chứng theo [file05 §16](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#16-triển-khai-java-và-esp32-ngày-04112026), chưa kiểm chứng phần cứng/SePay live, không suy toàn dự án PASS hoặc latency từ polling mặc định; dock/RF/thẻ vẫn hoãn |

25–30 trang từ đề cương chỉ định hướng, không dùng nội dung giả để đủ số trang. [doc/ gốc](../../doc/README.md) đang được cập nhật đồng bộ hợp đồng hiện hành, vẫn giữ bối cảnh học thuật/phần cứng tương lai; hạn chế cũ không sửa root đã hết hiệu lực.

## 3. Nguyên tắc coding handoff

- Quyền docs-only ở file05 §15 là checkpoint lịch sử, đã được thay bằng quyền triển khai Java/ESP32. Tiếp tục code hiện có và kiểm chứng phần cứng theo [file05 §16](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#16-triển-khai-java-và-esp32-ngày-04112026); không xây lại, không mở SQL/Android hoặc ghi hosted ngoài quyền.
- Đọc migration/README database trước đặt tên DTO hoặc RPC; dùng chính xác public snake_case/chữ ký, không tạo schema/framework khác.
- Java JDK HttpClient async/Jackson, JDK WebSocket protocol Supabase; không PostgreSQL password/JDBC trực tiếp app. REST giữ public key+Bearer JWT; WebSocket upgrade chỉ public key URL/`apikey`, JWT ở `phx_join`/`access_token`, không HTTP Authorization.
- Android Kotlin/Compose, supabase-kt **cộng đồng** Auth/Postgrest/Realtime, ViewModel/coroutines/StateFlow, minSDK26; không Room cho dữ liệu nghiệp vụ.
- Android đã triển khai; mở Android Studio/SDK35, Gradle JDK17 hoặc21 theo [Android README](../android-kitchen/README.md). Build quan sát JDK21, bytecode target17. Source map và ranh giới `KitchenApp` / `KitchenTheme` / stateless `KitchenScreen(state, callbacks)` ở [context §4](POS_Java_App_Context.md#4-công-nghệ-đã-chọn); đây là hợp đồng tiếp tục UI, không là bằng chứng renderer mới đã chạy. `KitchenViewModel.kt` vẫn giữ phiên/pending/ready-frame, `KitchenRepository.kt` giữ API/Realtime, `KitchenModels.kt` projection không tiền, `KitchenConfig.kt` public assets. Auth RAM-only/log NONE; SDK giữ Phoenix/heartbeat, guard transport SDK3.1.4 không là protocol engine thứ hai.
- Bản UI Bếp mới đã có bằng chứng riêng tại [file05 §12](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#12-thiết-kế-lại-ui-android-bếp-theo-theme-chung): build và 97 kiểm tra smoke fixture trên emulator. `ui/KitchenTheme.kt` là file theme; renderer `KitchenScreen` ở `ui/KitchenApp.kt`. Không coi smoke fixture là test JWT/RPC hosted hoặc tăng bộ unit tests.
- Dùng stable UUID/payment snapshot đóng băng khi pending; same ID same input return old, conflict không âm thầm overwrite. Không compare current menu.
- UI paid bill immutable, menu admin only, kitchen no money/no POS writes. Re-auth admin logout phải hết admin mà không mất draft, không master key hardcode/service role.
- Giai đoạn hiện tại không thẻ/dock gating, ma_the NULL; manual complete sau bếp done/giao món, không fake returned/called labels hoặc mocks báo đã tích hợp.
- Nhánh UART/TFT được người dùng mở 19/10/2026; theo [file09](09_UART_TFT.md) và [giao thức v1](../../STM32_HienBill/doc/02_Giao_Thuc_UART.md). Đọc nhật ký kiểm chứng thực, không dùng ACK thay ảnh TFT hoặc kết quả thanh toán.
- Subscription chỉ tien_trinh_bep, cho event kết thúc; accepted join/rejoin yêu cầu snapshot. Android còn đọc snapshot HTTP đầu/Refresh độc lập với WSS; không queue offline/event engine hoặc dùng live badge để thay health API.
- Chỉ khi assignment triển khai/kiểm chứng riêng cho phép mới smoke bề mặt/REST/WSS thật; không lấy SQL test thay UI verification hoặc tự chạy runtime vì đọc prompt tài liệu.

### 3.1. Handoff riêng giao diện bếp

- Đọc [file03 §8.2](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#82-hệ-thị-giác-thống-nhất-pos-và-kitchen)
  như bảng token duy nhất và [§9](03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#9-thiết-kế-android-kitchen-tiếp-nối-pos)
  cho nguồn KDS, module, state, layout và tiêu chí chấp nhận; không tạo palette thứ hai.
- Giữ Java một workspace maximized, resizable; Android native SansSerif, safeDrawing/IME,
  rotation và adaptive grid. Tab dưới 840dp hoặc `fontScale > 1.3`; còn lại hai làn.
  Không áp px/sidebar/ảnh món/tiền của quầy vào màn hình bếp.
- Chỉ đổi presentation/state-to-UI/callback wiring. Renderer không gọi repository,
  tự Auth, nhận/làm xong hoặc thêm state nghiệp vụ; ready-frame ack vẫn xác nhận
  full snapshot, không phụ thuộc card lazy đã cuộn tới. Không thêm nhận thủ công.
- Báo cáo tách **spec**, **source đã sửa**, **build**, **ảnh/runtime quan sát**.
  Nếu chưa chạy thì ghi chưa chạy, không lấy việc có source/checklist thiết kế
  để tuyên bố API, reconnect, lifecycle hoặc accessibility PASS.

### 3.2. Handoff hai phương thức và loa tích hợp — triển khai Java/ESP32 và bàn giao kiểm chứng

- Đọc nguồn chuẩn [luồng gốc](../../doc/05_Luong_Nghiep_Vu_Trang_Thai_Don.md), [file08 gốc](../../doc/08_Loa_Chuyen_Khoan.md), [UART loa §12.5](../../doc/07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-thiết-kế-v1). API v2 đã chọn và có official URL ở file08; `.ino` v1 chỉ tham khảo. Không đặt giao thức mới ở MayPos/doc hoặc coi mặc định polling 6 giây/timeout là runtime đã đo.
- Java chọn `TIEN_MAT`/`CHUYEN_KHOAN`: tiền mặt giữ nút xác nhận tiền, không phụ thuộc loa; chuyển khoản không có nút này hoặc manual override. Chỉ một bill chờ, khóa snapshot/tổng/`ma_xac_nhan`, không sửa giỏ trong phiên.
- ESP32 lấy baseline và mốc mở tin cậy trước báo sẵn sàng; loại tiền cũ, tiền ra, sai tài khoản/phiên và ID đã xử lý. Một khoản tiền vào mới đúng tài khoản `>=` tổng mới tự RPC, không cộng dồn khoản nhỏ, dùng dư cho bill sau hoặc tự hoàn. Không mã bill khách nhập; session/transaction ID nội bộ không chứng minh đúng người gửi. Nêu rõ người dùng chấp nhận rủi ro tiền người khác đủ lớn bị ghép nhầm.
- Dành riêng transaction trước RPC; unknown giữ UUID/snapshot/transaction và chặn bill mới/hủy/chuyển tiền mặt. Sau nhận kể cả chưa đủ không hủy/chuyển tiền mặt; trước nhận cần kết quả đóng phiên rõ, xử lý cancel race/tiền muộn theo nguồn chuẩn, không dùng hủy để thoát unknown.
- Reconnect khi còn boot/session đọc bù đúng phiên/tất cả ID liên quan. Restart mất phiên chặn auto, kiểm tra thủ công ngoài auto; không tự dựng lại từ bản ghi mới nhất, không hứa durable recovery/exactly-once hoặc thiết kế thêm nút xác nhận tiền chuyển khoản.
- Phần cứng là ESP32 + USB-UART riêng + MAX98357A I2S/loa; không TFT/QR khối loa, không sửa STM32/TFT COM7. Chọn cổng loa trên Java, không hardcode. Java gửi Wi-Fi, SePay qua UART; ESP32 NVS lưu cấu hình/mốc audio, RAM giữ phiên/ID/event chờ ACK. Không nhầm NVS này với Auth Java/dock RAM-only; không đưa token ngân hàng sang Supabase/bếp/log.
- Audio phát số tiền thực nhận, không khẳng định bill đã thanh toán. Lỗi audio không chặn event/RPC; bếp chỉ nhận sau commit bill/detail/progress nguyên tử qua RPC hiện có, năm bảng/`ma_the=NULL` giữ nguyên. Không mở dock/RF/thẻ hoặc thêm bảng/cột/RPC ngân hàng.
- Ma trận [root12](../../doc/12_Ke_Hoach_Tich_Hop_Danh_Gia.md) giữ tiêu chí đầy đủ; file05 §15 là kế hoạch lịch sử, §16 ghi kết quả mới build/local smoke và phần live chưa kiểm chứng. Cần tiếp tục phần cứng/SePay, mất Wi-Fi/UART, restart, burst, audio và E2E bếp thật; không phủ nhận kết quả local đã chạy hoặc lấy manual §11/Android97/68/TFT thay proof auto.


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
- [ ] Báo cáo hai phương thức phân biệt manual evidence với thiết kế SePay đã hiện thực trong mã Java và firmware ESP32; kiểm chứng theo [file05 §16](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#16-triển-khai-java-và-esp32-ngày-04112026), chưa kiểm chứng phần cứng/SePay live; giữ kết quả và anchor lịch sử file05 §1–14.
- [ ] Tiền mặt có nút xác nhận, chuyển khoản không; baseline/mốc mở tin cậy, một bill khóa snapshot/tổng/UUID, một giao dịch mới tự đủ tổng và rủi ro ghép nhầm được viết rõ.
- [ ] Dành riêng transaction trước RPC; unknown/đã nhận thiếu không cho hủy/chuyển tiền mặt/bill mới theo trạng thái; đóng trước nhận phải rõ, reconnect đúng phiên và restart chặn auto.
- [ ] Không đồng nhất NVS cấu hình/mốc audio với phiên RAM, Auth Java hoặc dock; không token ngân hàng ở Supabase/bếp, không schema/RPC mới hoặc hứa server kiểm chứng ngân hàng.
- [ ] Ma trận file05 §15/root12 §18.3 là kế hoạch chưa chạy; USB-UART loa riêng không chiếm COM7, audio lỗi không chặn transaction, không mở dock/RF/thẻ.

## 5. Nguồn

[Database functions](https://supabase.com/docs/guides/database/functions), [Postgres Changes](https://supabase.com/docs/guides/realtime/postgres-changes), [Securing API](https://supabase.com/docs/guides/api/securing-your-api), [Kotlin intro](https://supabase.com/docs/reference/kotlin/introduction) đã tra khi chọn kiến trúc. SDK Kotlin là cộng đồng, không official. Java21.0.9/build/UI proof được ghi riêng ở file05; tài liệu công nghệ không phải kết quả chạy.

## 6. Prompt triển khai dùng trực tiếp

> Đọc nguồn chuẩn root05/root08/root07 §12.5 và [file05 §16](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#16-triển-khai-java-và-esp32-ngày-04112026). Java/ESP32 đã được cho triển khai và đã có source; tiếp tục tích hợp/debug phần cứng, không viết lại như tính năng chưa tồn tại. Giữ schema/Android và bằng chứng manual/Kitchen/TFT lịch sử; không tự ghi hosted hoặc gọi SePay có token khi chưa được phép.
>
> Theo thiết kế, Java chọn TIEN_MAT/CHUYEN_KHOAN: tiền mặt giữ nút xác nhận, chuyển khoản không xác nhận thủ công/override. Một bill chờ khóa snapshot/tổng/ma_xac_nhan; ESP32 lấy baseline và mốc mở tin cậy trước sẵn sàng. Chỉ một giao dịch tiền vào mới đúng tài khoản/phiên >= tổng tự RPC hiện có; không cộng dồn, chuyển dư sang bill sau, tự hoàn hoặc yêu cầu mã bill khách nhập. Session/transaction ID chỉ nội bộ/chống lặp; rủi ro tiền người khác đủ lớn bị ghép nhầm đã được chấp nhận. Dành riêng transaction trước RPC; unknown giữ UUID/snapshot/transaction, không bill mới/hủy/chuyển tiền mặt. Sau nhận kể cả thiếu không hủy/chuyển tiền mặt; trước nhận cần đóng phiên rõ và xử lý race. Reconnect đọc bù đúng phiên; restart mất phiên chặn auto, kiểm tra thủ công ngoài auto, không hứa recovery/exactly-once.
>
> ESP32 + USB-UART cổng loa cấu hình riêng + MAX98357A I2S/loa, không TFT/QR khối loa; giữ STM32/TFT COM7 và file09/STM32_HienBill/doc không đổi. Java gửi Wi-Fi và SePay config qua UART; NVS ESP32 chỉ cấu hình/mốc audio, phiên/ID/event ở RAM, không đổi Auth Java/dock RAM-only. Audio lỗi không chặn event; không coi tiếng loa/ACK là commit. API v2 và wire spec chỉ theo nguồn gốc, ino v1 tham khảo, 6 giây là mặc định chưa đo. Không token ngân hàng sang Supabase/bếp, không schema/RPC/cột phương thức mới; giữ năm bảng, ma_the NULL, bill/detail/progress nguyên tử và bếp chỉ nhận sau commit. MQTT/dock/RF/thẻ vẫn hoãn. Ma trận file05 §15/root12 §18.3 chưa chạy; chỉ ghi kết quả thực trong phạm vi assignment cho phép, không NO-SOURCE thành tests PASS.

## 7. Prompt tiếp tục UI Android theo hợp đồng thống nhất

> Tiếp tục project MayPos/android-kitchen đang có, không tạo app mới. Đọc file03
> §8–9 trước thiết kế; dùng nguồn Toast/Square/Lightspeed ở §9.1 như mẫu KDS đã
> kiểm tra, không gọi “top trending” khi không có chứng cứ xếp hạng. Dùng duy
> nhất token §8.2, native SansSerif và thang chữ của Android; tách KitchenTheme,
> KitchenApp nối ViewModel, KitchenScreen stateless nhận state + callbacks.
> Giữ Java maximized/resizable riêng, Android adaptive/rotation/safeDrawing/IME: tab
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
> Luồng SePay đã có source Java/ESP32, chưa có proof phần cứng/live. Không mở tiền/phiên/config vào renderer Kitchen; token ngân hàng không sang bếp, chỉ đơn committed vào Kitchen. Quyền Java/ESP32 không mở sửa Android/SQL.
> Tái sử dụng KitchenTheme.kt/KitchenScreen hiện có, không tạo convention theme thứ hai.
