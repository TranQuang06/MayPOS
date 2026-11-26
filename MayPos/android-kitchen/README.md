# MayPos Bếp — Android

Ứng dụng Kotlin/Jetpack Compose cho **một máy Android ở bếp**, đồng bộ với Java POS qua Supabase hosted. Chỉ đọc projection chế biến và gọi hai RPC nhận/làm xong; không có giá, tổng tiền, quản trị menu, gọi thẻ hoặc MQTT.

## Mở bằng Android Studio

1. Mở thư mục `MayPos/android-kitchen` như một project Gradle.
2. Dùng Gradle wrapper **8.11.1**, Gradle JDK **17 hoặc 21**. Máy triển khai hiện có JDK21; không dùng JDK mới ngoài dải Gradle hỗ trợ.
3. Cài Android SDK Platform **35**, Build Tools **35.0.0**; chọn SDK trong Android Studio hoặc `local.properties` (`sdk.dir=...`, file này không đưa vào git).
4. Chọn thiết bị Android **8.0/API26 trở lên** hoặc emulator, Run module **app**.

Build từ Windows, trong `MayPos/android-kitchen`:

```powershell
.\gradlew.bat :app:assembleDebug
```

APK debug được tạo ở `app/build/outputs/apk/debug/app-debug.apk`. Cài qua Android Studio hoặc:

```powershell
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

Máy đã có SDK nhưng `adb` chưa ở PATH thì dùng `<Android SDK>\platform-tools\adb.exe`. Trên Linux/macOS chạy `sh ./gradlew :app:assembleDebug`. Gradle distribution và wrapper JAR dùng bản chính thức có SHA256 đã đối chiếu; dependency/plugin pin trong Gradle files, không dùng dynamic/latest.

## Cấu hình và đăng nhập

Build chỉ sao chép **`../supabase/client-config.json`** vào assets, không đóng gói migrations hoặc công cụ test. Các trường dùng: `supabaseUrl`, `publishableKey`, `accounts.kitchen`. Cùng Supabase project với POS Java; không cần database hoặc API server Java riêng.

- Tài khoản bếp: **`bep@gmail.com`**, đã gán role `kitchen` theo setup Supabase.
- Mật khẩu nhập trực tiếp trên Android, không đưa vào chat/source/Gradle/ADB command.
- Password, access token và refresh token chỉ ở RAM. Không tự đăng nhập lại sau process death; không SharedPreferences/Room/file chứa phiên.
- `publishableKey` là public key, không phải mật khẩu hay quyền admin. RLS/RPC kiểm tra quyền thật; không đưa `service_role`, database password hoặc secret key vào APK.

## Luồng thao tác

1. Đăng nhập bếp. App đăng ký Realtime và đọc snapshot đầy đủ bằng `rpc_doc_don_bep`.
2. Sau khi snapshot hợp lệ đã được đưa lên board sẵn hiển thị, app **tự gọi `rpc_bep_nhan_don`** cho các đơn đang chờ; không có nút nhân viên nhận đơn. Xác nhận này chỉ chứng minh app nhận dữ liệu, không phải bắt đầu chế biến.
3. **Đang làm** hiển thị mã đơn, giờ Việt Nam, tên món snapshot, số lượng và ghi chú. Chỉ khi nhận đã được server lưu thì nút **Làm xong** mới bật.
4. Nhân viên bấm Làm xong và xác nhận đúng đơn; app gọi `rpc_bep_lam_xong`. Pending khóa nút, không tự báo thành công khi mất phản hồi.
5. Đơn đã xong ở **Chờ giao** cho đến khi thu ngân hoàn tất trên Java POS. App bếp không tự hoàn tất hoặc đổi ngược trạng thái.
6. POS hoàn tất → UPDATE tiến trình → app đọc lại snapshot và loại khỏi danh sách đang phục vụ.

Điện thoại dùng hai tab; từ 840dp và font scale không quá 1.3 dùng hai làn.
Mỗi làn là lưới lazy adaptive min320dp/card (400dp khi chữ lớn); màn hình nhỏ vẫn
một cột vừa viewport. Chữ lớn ưu tiên tab, không ép nhỏ chữ để nhồi cột.
Phiếu cao theo nội dung, cuộn board để đọc hết món/ghi chú và tới nút Làm xong,
không vùng cuộn lồng trong card hoặc cắt nội dung. Màn hình giữ sáng khi app ở trước.

## Kết nối và ngoại lệ tối thiểu

- **Realtime và HTTP là hai trạng thái riêng.** Khi trực tiếp mất nhưng REST vẫn hoạt động, dùng **Làm mới**; không có hàng đợi ghi offline hoặc tự dựng dữ liệu giả.
- Chỉ subscribe INSERT/UPDATE `public.tien_trinh_bep`, không lọc chỉ hàng active ở subscription. Mở lại/foreground/reconnect đều đọc snapshot có thẩm quyền.
- WebSocket upgrade chỉ dùng public key; JWT nằm trong thông điệp `phx_join`/`access_token`. Không đặt user JWT vào HTTP upgrade (lỗi HTTP401 đã xác định ở Java). REST vẫn dùng user JWT.
- RPC nhận/xong idempotent theo mã đơn. Timeout chưa chứng minh chưa commit: đọc lại tiến trình, retry cùng đơn khi cần, không tự lùi trạng thái hoặc đánh dấu xong giả.
- Đưa app về nền dừng subscription/nhận tự động; mở lại đọc snapshot. Một RPC đã gửi có thể đã commit dù UI bị đóng; backend là nguồn trạng thái.
- Đăng xuất xóa board/phiên cục bộ, đóng kết nối. SDK log tắt để không lộ JWT/password; lỗi UI dùng thông báo đã làm sạch.

SDK supabase-kt **3.1.4 cộng đồng**, Auth/Postgrest/Realtime; Ktor3.1.2/OkHttp. Lifecycle socket guard nội bộ giới hạn theo phiên bản SDK để chặn reconnect ngoài vòng đời; SDK vẫn xử lý Phoenix/Postgres/heartbeat, không có protocol engine thứ hai. Khi nâng SDK phải kiểm chứng lại foreground/background/reconnect.

### Thông báo trong app (chỉ foreground)

- Một vùng **Thông báo** không modal nằm trên board/đăng nhập, dùng chung cho hai
  tab/làn. **Xem đơn** mở đúng tab và cuộn tới phiếu nếu đơn còn trên board; **Ẩn**
  chỉ đóng thông báo, không đổi trạng thái đơn. Không tự mở dialog hoặc giành focus.
- Đơn hợp lệ mới được báo ngay sau snapshot có thẩm quyền, **không chờ RPC tự nhận**.
  Lần đọc thành công đầu tiên gom các đơn chưa làm xong thành một thông báo tồn;
  mở lại/reconnect gom phần việc chưa từng báo, không phát lại toàn bộ đơn cũ.
  UPDATE do app tự nhận, Làm mới và snapshot lặp không tạo thông báo đơn mới.
- Mỗi đợt thông báo mới phát âm ngắn một lần và rung ngắn khi Activity **STARTED**;
  âm lượng/chế độ im lặng và phần cứng có thể chặn âm/rung. Không xin quyền thông
  báo hệ thống; chỉ dùng quyền thường `VIBRATE`. Không push, service nền, âm lặp
  hoặc nhắc định kỳ. Về nền hủy cue đang chờ, dừng âm/rung và tác vụ foreground;
  không xếp hàng âm cũ để phát khi quay lại.
- Cảnh báo kết quả nhận/xong **chưa xác nhận** theo từng thao tác/đơn; timeout
  không có nghĩa server thất bại. Lỗi đọc HTTP/API riêng với mất Realtime kéo dài
  khoảng 10 giây; Realtime mất không suy ra HTTP hỏng. Phiên thực sự hết mới báo
  cần đăng nhập. Lỗi quan trọng giữ tới khi giải quyết hoặc người dùng Ẩn; cùng
  sự cố chưa phục hồi không báo/rung lặp, kể cả sau khi Ẩn.
- Danh tính sự kiện/đơn đã báo **chỉ ở RAM trong phiên đăng nhập**; không durable
  dedup, không SharedPreferences/Room/file. Đăng xuất/process death xóa lịch sử.
  Các thông báo không thay đổi luật ready-frame, nhận tự động hoặc Làm xong.

Regression tracker chạy cục bộ, không Auth/RPC hosted:

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests vn.maypos.kitchen.ui.KitchenNotificationTrackerTest
```

Kiểm chứng local 26/11/2026: tracker **10 tests PASS**, `assembleDebug` thành công.
Đã mở `KitchenScreen` thật trên emulator Pixel_5 bằng Activity fixture không
repository/Auth/network: hai thông báo thường/lỗi hiển thị rõ; Xem đơn mở đúng
FIX-02 ở Chờ giao; Ẩn lỗi giữ thông báo còn lại. Đã dọn Activity/manifest tạm,
build/cài lại APK sản phẩm và mở MainActivity tới đăng nhập. Chưa kiểm chứng
âm/rung trên điện thoại thật hoặc lỗi mạng/phiên thật; fixture không là hosted
E2E hoặc bằng chứng tự nhận/làm xong mới.


Smoke runtime cần kiểm tra trên thiết bị: đăng nhập/đọc tồn; thêm đơn mới khi đang
ở tab Chờ giao; Xem đơn/Ẩn; snapshot tự nhận không báo lặp; Home/mở lại không phát
lại âm; mất Realtime hơn 10 giây so với lỗi HTTP; timeout nhận/xong được giải quyết
bằng snapshot; đăng xuất/đăng nhập; rotation và thiết bị không có bộ rung.


## Nghiệm thu dữ liệu thật

Đăng nhập bếp sẽ tự xác nhận **mọi đơn đang chờ** mà API trả về. Quyền smoke trước đây cho trợ lý nhận các đơn/làm xong một đơn, không tự POS complete, là giới hạn của lượt thao tác đó; không tự chạy lại hoặc xóa đơn người dùng.

**Người dùng đã xác nhận một chu kỳ đầy đủ thành công:** Java xác nhận nhận tiền → app bếp tự động cập nhật đơn → nhân viên bếp Làm xong → Java “Đã giao món, hoàn tất”. Đây là kiểm thử thủ công luồng bình thường trên hai app, không phải test tự động do trợ lý chạy và không gán cho mã đơn cũ chưa được nêu trong báo cáo.

Chi tiết tại [nhật ký chu kỳ mục11](../doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Reconnect/lỗi mạng/nhấn lặp/lifecycle, packet-level events, việc loại đơn khỏi board sau POS complete nếu chưa quan sát, mọi thiết bị/layout và phần cứng vẫn cần bằng chứng riêng. Không coi một chu kỳ là benchmark hoặc toàn bộ tests PASS; MQTT/dock/UART/RF tiếp tục hoãn.

## Theme và bố cục UI thống nhất

- MayPos sáng/xanh ngọc như Java POS: thao tác chính xanh ngọc, Chờ giao hổ phách,
  trạng thái nhận chưa xác nhận trung tính. Nhãn chữ đi kèm, không chỉ dựa vào màu.
- `ui/KitchenTheme.kt`: token, SansSerif native/scalable, Material3 light cố định;
  `ui/KitchenApp.kt`: adapter ViewModel và renderer `KitchenScreen(state, callbacks)`.
  Không đổi ViewModel, repository, models, API hoặc quy tắc ready-frame.
- Header giữ Làm mới rõ; menu ba chấm chứa tài khoản/Đăng xuất có xác nhận.
  Badge Trực tiếp là WSS, “Đã đọc…” là snapshot HTTP thành công gần nhất.
- Card gọn: mã18sp/status cùng hàng, metadata12sp gồm giờ thanh toán/nhận/xong;
  lượng20sp, tên16sp/line22sp, ghi chú14sp. Chân có tổng món/số dòng và nút Làm
  xong48dp ở bên phải. Ready không có CTA, nêu “Thu ngân hoàn tất tại POS”.
- Android giữ rotation, safeDrawing và IME; yêu cầu một fullscreen cố định của
  Java POS không được áp thành khóa kích thước/hướng màn hình Android.

Nguồn nghiên cứu KDS, palette dùng chung, module/state và checklist tiếp tục:
[tài liệu UI §8–9](../doc/03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md).
Tham khảo Toast/Square/Lightspeed không có nghĩa đạt thứ hạng “top trending”.

### Bằng chứng đợt redesign ban đầu

`:app:assembleDebug` BUILD SUCCESSFUL; đã cài/chạy trên emulator Android16/API36.
Smoke tạm dùng renderer Compose thật với fixture RAM, thao tác accessibility:

| Cấu hình | Kiểm tra smoke PASS |
|---|---:|
| Phone 360×640dp, font100% | 33 |
| Tablet1280×800dp, font100% | 31 |
| Phone360×640dp, font150% | 33 |

Tổng **97 kiểm tra**, bao gồm thao tác chạm; **không phải 97 unit tests**.
Đã thử ready-frame full projection (kể cả tab/card ẩn), Làm mới, xác nhận/hủy
Làm xong đúng mã, pending/unreceived khóa nút, Chờ giao không có CTA, WSS lỗi
vẫn giữ giờ HTTP, menu và xác nhận/hủy đăng xuất. Không đăng nhập hoặc gửi RPC
hosted; harness dùng callback cục bộ, không làm thay đổi đơn thật.

Ảnh fixture: [phone](../doc/images/android-kitchen-ui/phone-board.png),
[tablet](../doc/images/android-kitchen-ui/tablet-board.png),
[font150%](../doc/images/android-kitchen-ui/largefont-board.png),
[chờ giao](../doc/images/android-kitchen-ui/phone-ready.png).
Giới hạn và nhật ký ở [file05 §12](../doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#12-thiết-kế-lại-ui-android-bếp-theo-theme-chung).
Runner/source smoke và APK test tạm đã được dọn; không có bypass đăng nhập hoặc
dữ liệu demo trong APK sản phẩm. Không nghiệm thu mới API hosted, mọi thiết bị,
mọi độ dài tối đa, IME/rotation với phiên thật hoặc TalkBack từ kết quả này.

Sau dọn harness đã build/cài lại APK và mở MainActivity thật thành công.
[Ảnh login sản phẩm](../doc/images/android-kitchen-ui/product-login.png) dùng
tài khoản bếp công khai đã cấu hình, mật khẩu trống; không phải board fixture.

### Tối ưu mật độ card/cỡ chữ

Header/tab/đệm card được thu gọn; không cắt tên/note hoặc khóa font scale.
Đã build/smoke compact với fixture RAM **68 kiểm tra PASS**: phone≈393×851dp
font100% thấy đủ3 phiếu ngắn/nút48dp; phone font150% đọc đầy đủ tên dài/note/
qty9999, tablet1280×800dp giữ hai làn. Không đăng nhập hoặc gọi RPC hosted.
Xem [ảnh compact](../doc/images/android-kitchen-ui/compact-phone-board.png),
[chờ giao](../doc/images/android-kitchen-ui/compact-phone-ready.png),
[chữ150%](../doc/images/android-kitchen-ui/compact-largefont-long-ticket.png)
và [nhật ký §13](../doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#13-tối-ưu-mật-độ-card-và-cỡ-chữ-android-bếp).

### Hai nút xác nhận cùng hàng

Hộp “Làm xong đơn này?” dùng một hàng hai nút rộng/cao bằng nhau:
**Tiếp tục làm** bên trái, **Xác nhận** bên phải; cách nhau8dp, vùng chạm≥48dp.
Nhãn rút gọn nhưng semantics vẫn nêu đủ hành động/mã đơn. Chữ lớn có thể bọc
trong nút, không đẩy nút xuống hàng khác hoặc ra ngoài dialog.
Đã build và smoke fixture trên emulator API36/360×640dp, font100% và150%:
26 kiểm tra PASS về geometry, pending, Hủy và xác nhận đúng mã một lần.
Không Auth/RPC hosted. [Ảnh](../doc/images/android-kitchen-ui/confirm-horizontal-normal.png),
[chữ150%](../doc/images/android-kitchen-ui/confirm-horizontal-large.png).
