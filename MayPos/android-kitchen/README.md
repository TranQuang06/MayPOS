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

Điện thoại dùng hai tab; màn hình rộng từ 840dp dùng hai cột. Ghi chú/món tiếng Việt hiển thị đầy đủ; không lấy lại tên/giá menu hiện hành. Màn hình giữ sáng khi app ở trước để dùng tại bếp.

## Kết nối và ngoại lệ tối thiểu

- **Realtime và HTTP là hai trạng thái riêng.** Khi trực tiếp mất nhưng REST vẫn hoạt động, dùng **Làm mới**; không có hàng đợi ghi offline hoặc tự dựng dữ liệu giả.
- Chỉ subscribe INSERT/UPDATE `public.tien_trinh_bep`, không lọc chỉ hàng active ở subscription. Mở lại/foreground/reconnect đều đọc snapshot có thẩm quyền.
- WebSocket upgrade chỉ dùng public key; JWT nằm trong thông điệp `phx_join`/`access_token`. Không đặt user JWT vào HTTP upgrade (lỗi HTTP401 đã xác định ở Java). REST vẫn dùng user JWT.
- RPC nhận/xong idempotent theo mã đơn. Timeout chưa chứng minh chưa commit: đọc lại tiến trình, retry cùng đơn khi cần, không tự lùi trạng thái hoặc đánh dấu xong giả.
- Đưa app về nền dừng subscription/nhận tự động; mở lại đọc snapshot. Một RPC đã gửi có thể đã commit dù UI bị đóng; backend là nguồn trạng thái.
- Đăng xuất xóa board/phiên cục bộ, đóng kết nối. SDK log tắt để không lộ JWT/password; lỗi UI dùng thông báo đã làm sạch.

SDK supabase-kt **3.1.4 cộng đồng**, Auth/Postgrest/Realtime; Ktor3.1.2/OkHttp. Lifecycle socket guard nội bộ giới hạn theo phiên bản SDK để chặn reconnect ngoài vòng đời; SDK vẫn xử lý Phoenix/Postgres/heartbeat, không có protocol engine thứ hai. Khi nâng SDK phải kiểm chứng lại foreground/background/reconnect.

## Nghiệm thu dữ liệu thật

Đăng nhập bếp sẽ tự xác nhận **mọi đơn đang chờ** mà API trả về. Quyền smoke trước đây cho trợ lý nhận các đơn/làm xong một đơn, không tự POS complete, là giới hạn của lượt thao tác đó; không tự chạy lại hoặc xóa đơn người dùng.

**Người dùng đã xác nhận một chu kỳ đầy đủ thành công:** Java xác nhận nhận tiền → app bếp tự động cập nhật đơn → nhân viên bếp Làm xong → Java “Đã giao món, hoàn tất”. Đây là kiểm thử thủ công luồng bình thường trên hai app, không phải test tự động do trợ lý chạy và không gán cho mã đơn cũ chưa được nêu trong báo cáo.

Chi tiết tại [nhật ký chu kỳ mục11](../doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Reconnect/lỗi mạng/nhấn lặp/lifecycle, packet-level events, việc loại đơn khỏi board sau POS complete nếu chưa quan sát, mọi thiết bị/layout và phần cứng vẫn cần bằng chứng riêng. Không coi một chu kỳ là benchmark hoặc toàn bộ tests PASS; MQTT/dock/UART/RF tiếp tục hoãn.
