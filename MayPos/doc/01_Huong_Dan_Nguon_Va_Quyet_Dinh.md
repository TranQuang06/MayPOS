# 01. Nguồn, quyết định và quyền triển khai

[Chỉ mục](README.md) · [Context ứng dụng](POS_Java_App_Context.md) · [Triển khai database](../supabase/README.md)

## 1. Nhiệm vụ đã thay đổi

Đề tài vẫn là **“Nghiên cứu và phát triển hệ thống máy POS tích hợp loa thông báo chuyển khoản và thẻ rung cho mô hình tự phục vụ trong ngành F&B”**. Java/Android/database đã triển khai, không xây lại. Từ 19/10/2026 mở UART/TFT; MQTT/dock/RF/loa tiếp tục hoãn. Hạn chế “chỉ thảo luận” thuộc giai đoạn cũ và đã được người dùng thay bằng yêu cầu triển khai sau tài liệu.

**Quyết định mới 19/10/2026:** người dùng duyệt hướng A và yêu cầu tài liệu trước code, sau đó triển khai/debug/testing UART/TFT. Java gửi dữ liệu cho STM32F411CEU6 vẽ ST7789; COM7 và ST-Link đã nối. [Đặc tả Java](09_UART_TFT.md), [giao thức chuẩn](../../STM32_HienBill/doc/02_Giao_Thuc_UART.md). Chỉ nhánh này mở lại; MQTT/dock/RF/loa vẫn hoãn, schema/RPC và thanh toán không đổi. Các câu hoãn phần cứng ở lịch sử dưới đây không áp dụng UART/TFT sau quyết định này.

Bộ này sở hữu đặc tả và database implementation tại MayPos/supabase. Project `lotjzhpkjjegffhrqvbw` đã có; người dùng cung cấp ảnh roles/email confirmed và hosted 17 read-only + 25 workflow checks PASS, gồm JWT/RPC. Ảnh Java chứng minh phiên POS/tạo đơn; lỗi Realtime trong ảnh cũ là trước sửa. Sau sửa handshake HTTP401, hosted POS authenticated join và snapshot signal PASS; xem [file05 §8](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#8-sửa-lỗi-realtime-và-nhãn-thanh-toán). Public key không phải quyền quản trị hoặc bằng chứng event delivery.

**Cập nhật từ người dùng:** một chu kỳ UI bình thường đã hoàn tất: Java “Xác nhận nhận tiền” → bếp tự động cập nhật đơn → bếp “Làm xong” → Java “Đã giao món, hoàn tất”. Chấp nhận happy path POS–bếp–POS cơ bản theo lời báo người dùng, không phải trợ lý chạy lại; không có mã đơn cho chu kỳ này. Xem [file05 §11](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không suy thành raw protocol/reconnect hoặc toàn bộ dự án PASS.

## 2. Thứ tự ưu tiên

1. Quyết định người dùng mới nhất: giữ Java/Android/database thật, mở UART/TFT hướng A với COM7/ST-Link; MQTT/dock/RF/loa hoãn.
2. Hợp đồng chốt trong `MayPos/doc/` và migration/API tại [README database](../supabase/README.md).
3. [Root doc](../../doc/README.md), [context hệ thống](../../doc/POS_FB_System_Context.md) và sổ quyết định gốc cập nhật đồng bộ hợp đồng hiện tại, giữ bối cảnh học thuật/phần cứng tương lai. Hạn chế cũ không sửa root đã được người dùng thay thế.
4. Tài liệu công nghệ chính thức và metadata artifact đúng phiên bản giải thích API, không thay lựa chọn nghiệp vụ.

Đề cương `.docx` chỉ được nguồn nhắc; không tuyên bố đã đọc trực tiếp. Không giữ hai kiến trúc cùng hiệu lực. Nếu thay đổi chữ ký/field trong migration, phải cập nhật file 04 và client contract, không tạo alias/shim cho tên cũ.

Quản lý source/tài liệu tại [TranQuang06/MayPOS](https://github.com/TranQuang06/MayPOS). Trước thay đổi đọc [quy trình Git chung](../../doc/13_Quy_Trinh_GitHub_Va_Phien_Ban.md) và [checklist ứng dụng](08_GitHub_Va_Ban_Giao_Ung_Dung.md): gốc Git chứa `doc/` + `MayPos/`, không push secret/cache/build, không force push; push không tự chạy SQL hoặc cấp quyền thao tác dữ liệu hosted.

## 3. Quyết định nghiệp vụ giữ nguyên

| Chủ đề | Hợp đồng |
|---|---|
| Quy mô | Một cửa hàng, một POS, một Android tại một bếp; mục tiêu vật lý dự kiến 3–5 thẻ |
| Tiền | Thu ngân tự đối chiếu chuyển khoản và bấm xác nhận; loa tương lai độc lập, không tự ghép giao dịch |
| Bill | Một nháp hiện hành, cùng mã món gộp một dòng, một ghi chú chung; sửa/hủy trước thanh toán |
| Snapshot | Giữ đúng tên/đơn giá/số lượng Java gửi; server cộng tổng từ snapshot, không so giá menu |
| Đã thanh toán | Khóa nội dung; không sửa/hủy/hoàn tiền sau thanh toán trong phạm vi này |
| Bếp | Đọc đủ và sẵn sàng hiển thị rồi tự nhận; nhân viên bấm xong; không tự gọi khách |
| Hoàn tất | Thu ngân giao món và bấm thủ công, không tự hoàn tất khi bếp xong |
| Menu | Thêm/sửa/ẩn-hiện, không làm đổi lịch sử; admin reauth thay key cũ |
| Lịch sử | Lọc ngày tạo theo giờ Việt Nam, tìm mã, mở chi tiết chỉ đọc; không thống kê doanh thu |
| Online | Không MySQL/SQLite nghiệp vụ thứ hai, ghi kép, bán offline hoặc queue offline |
| Đơn giản | Khóa thao tác sai/đang chờ, chỉ báo kết nối và xác nhận quan trọng; không dashboard ngoại lệ |

## 4. Lựa chọn kỹ thuật đã được ủy quyền

- **Đích hosted Supabase**: PostgreSQL, Auth email/password, PostgREST và Postgres Changes. Project/API và authenticated Realtime join/snapshot signal có bằng chứng trước đó; nay có thêm một happy path UI hai app do người dùng xác nhận, không phải kiểm thử raw protocol hoặc mọi tình huống.
- Java 21 LTS / JavaFX 21.0.7 / Maven 3.9.9; `java.net.http.HttpClient` và `WebSocket`, Jackson 2.18.3. Không JDBC trực tiếp hoặc service backend riêng.
- Android Kotlin 2.1.20 / Compose BOM 2025.04.01, minSdk 26, compileSdk/targetSdk 35; SDK **cộng đồng** supabase-kt 3.1.4. AGP 8.9.2 / Gradle 8.11.1, Ktor 3.1.2/OkHttp; Gradle JDK17 hoặc21, build đã quan sát trên JDK21, Java/Kotlin bytecode target17.
- Năm bảng `public.danh_muc_mon`, `mon`, `bill`, `chi_tiet_bill`, `tien_trinh_bep`; `private.app_roles` là bảng quyền kỹ thuật liên kết Auth UUID, không bảng nghiệp vụ thứ sáu.
- Role `pos`, `kitchen`, `admin`; client không tự gán role. Admin được thao tác POS và menu, không giả vai bếp. Không thêm giao diện quản lý nhân viên.
- UUID cho khóa nội bộ/`ma_xac_nhan`; mã đơn server sinh `DH{yyyyMMdd theo Asia/Ho_Chi_Minh}-{sequence tối thiểu 4 chữ số}`. Sequence có khoảng trống, không yêu cầu reset hằng ngày.
- VND nguyên đồng `numeric(12,0)`; thời gian `timestamptz`, giao tiếp UTC, hiển thị/lọc ngày Việt Nam.
- RPC ghi nguyên tử/kiểm tra quyền; REST đọc có RLS; Android chỉ projection không tiền. Realtime chỉ `tien_trinh_bep`, snapshot là dữ liệu thẩm quyền.

Phiên bản pin đã có trong source/build hai app; Android đã compile, cài và mở login thật, không suy ra toàn bộ nghiệp vụ đã nghiệm thu. Cách mở Android Studio/SDK35/JDK17 hoặc21 và nhập Auth riêng tư ở [Android README](../android-kitchen/README.md); bằng chứng cập nhật tại [file05 §9](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#9-triển-khai-android-bếp).

## 5. Nội dung bị thay thế và hoãn

| Nội dung cũ | Cách hiểu hiện hành |
|---|---|
| Tám bảng có TheRung/LenhHeThong/CauHinh | Chỉ năm bảng nghiệp vụ + private technical roles; không bảng vật lý |
| Key quản trị riêng, chưa có Auth | Đăng nhập lại Auth admin bằng password, backend xác thực role |
| Schema/RPC/framework còn mở | Đã chọn cụ thể trong file 04/context; không hỏi lại người dùng |
| Giữ thẻ trước mọi thanh toán | **Không áp dụng hiện tại**; `p_ma_the = null`, nháp không có allocation |
| Bếp nhận rồi CAP mới cho Đơn mới | Hiện Đơn mới ngay sau thanh toán commit rõ; đơn cũ chờ bếp nhận riêng, không gửi/chờ CAP |
| Hoàn tất chỉ sau trả thẻ | Hiện `BEP_DA_XONG` + thu ngân bấm; không gating vật lý |
| MQTT/UART/RF là prerequisite app | UART/TFT là nhánh hiển thị được mở 19/10, không prerequisite thanh toán; MQTT/dock/RF vẫn hoãn, không chờ COM/ACK để bán |
| Cho rằng migration là toàn bộ kiểm chứng hosted | Hosted 17 read-only + 25 workflow PASS và Realtime authenticated join/snapshot signal đã có; vẫn tách backend/join proof khỏi event delivery và UI |

Khi làm phần vật lý tương lai, giữ Java chọn vòng thẻ khả dụng trong RAM, cấp sau bếp nhận, thu hồi trước giao món, không popup hết thẻ, không sạc dock/giám sát pin/kẹt cơ khí. Không ghi thiết bị lên cloud. Đây là mục tiêu tương lai, không điều kiện nghiệm thu hiện tại.

## 6. Cách ghi trạng thái và an toàn

- **Đã chốt**: lựa chọn được ủy quyền; không đồng nghĩa đã chạy.
- **Artifact repo**: chỉ nêu file thật/migration thực có.
- **Đã kiểm chứng**: chỉ ghi command/môi trường/kết quả quan sát; không gọi emulation Auth local là hosted Auth/Realtime test.
- **Đã có bằng chứng hosted/app**: ảnh người dùng xác nhận 17 read-only và 25 workflow checks PASS, gồm JWT/RPC nghiệp vụ. Java POS đã build/package và có UI thật; chi tiết Java tại file05 §8. Android đã có source, build APK/cài/mở login thật; kết quả và giới hạn Auth/nghiệp vụ/event/reconnect cập nhật duy nhất tại [file05 §9](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#9-triển-khai-android-bếp). Phần vật lý chưa kiểm chứng; không suy backend PASS thành hai app PASS.
- **Quyền nghiệm thu không phải kết quả**: phạm vi cũ cho trợ lý nhận/làm xong một đơn, không tự POS complete, là lịch sử. Người dùng nay đã tự complete trong chu kỳ thành công (§11); không giữ đó như bước còn thiếu, không yêu cầu Auth/lặp chu kỳ để xác nhận. Ghi dữ liệu mới ngoài phạm vi vẫn cần được cho phép.
- **Bằng chứng Java lịch sử**: ảnh `DH20261015-0002`, Chờ bếp nhận, nhận/xong Chưa có và Hoàn tất khóa là trước fix HTTP401; ảnh `DH20261015-0003` xác nhận bill đã thanh toán. Hosted join/snapshot signal và giới hạn tại thời điểm đó ở [file05 §8](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#8-sửa-lỗi-realtime-và-nhãn-thanh-toán); không gán các mã này cho chu kỳ mới không có định danh.

Không nhúng password, database credential, `service_role`/secret vào app. API key publishable/anon không thay JWT người dùng. UI không thay grants/RLS/role check. Timeout thanh toán không phải thất bại chắc chắn: giữ cùng UUID và payload để truy vấn/gửi lại, không tạo đơn mới.
