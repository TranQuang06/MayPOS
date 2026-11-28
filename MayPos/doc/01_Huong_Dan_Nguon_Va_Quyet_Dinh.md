# 01. Nguồn, quyết định và quyền triển khai

[Chỉ mục](README.md) · [Context ứng dụng](POS_Java_App_Context.md) · [Triển khai database](../supabase/README.md)

**Ưu tiên mới18/11/2026:** [root14](../../doc/14_Dac_Ta_Trien_Khai_Dock_STM32_ESP32_Java.md) được người dùng chốt cho firmware dock STM32/ESP32 và sửa Java. Thay phạm vi dock còn hoãn/MQTT/không DB bên dưới; cho thiết kế migration additive hai bảng kỹ thuật, không đổi năm bảng nghiệp vụ/RPC hiện có. Viết code/SQL local không phải quyền apply hosted hoặc nạp board; DB đã có data, phải tuân14 §10. Không sửa Android/tiền/loa/TFT hoặc chạy lại giao dịch đã xác nhận.

## 1. Nhiệm vụ đã thay đổi

Đề tài vẫn là **“Nghiên cứu và phát triển hệ thống máy POS tích hợp loa thông báo chuyển khoản và thẻ rung cho mô hình tự phục vụ trong ngành F&B”**. Java/Android/database đã triển khai, không xây lại. UART/TFT đã mở từ 19/10/2026; MQTT/dock/RF/thẻ vẫn hoãn. Quyền chỉ tài liệu ở checkpoint trước đã được thay bằng quyền triển khai Java/ESP32; không mở SQL/Android hoặc ghi hosted.

**Hợp đồng mới theo yêu cầu 10/11/2026:** tiền mặt thủ công, chuyển khoản tự RPC từ SePay User API v1 qua ESP32/UART revision 2. Token + account_number số tài khoản thay UUID v2; không giữ hai chế độ hoặc field alias song song. Chuẩn: [khối loa](../../doc/08_Loa_Chuyen_Khoan.md), [UART loa §12.5](../../doc/07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1). §16–18 của nhật ký là lịch sử v2/audio, §19 giữ kết quả cutover. Bản thử Test_LoaESP32 là mốc API/phần cứng, không proof bill tích hợp. Giữ an toàn khoản đã chuyển: chưa đối chiếu thì không reset/nạp hoặc tự gán tiền cũ sang bill mới. Schema/RPC/Android không đổi.

**UART hiện hành theo yêu cầu11/11:** Java tự nhận cả loa ESP32 và TFT [STM32F103_HienBill_v3/ST7789 240×320](../../STM32_HienBill/STM32F103_HienBill_v3/README.md) bằng nonce/type/UID/wire; không chọn COM7/tắt TFT hay nạp theo F411 cũ. Xem [Java–TFT](09_UART_TFT.md)/[root07 §12.6](../../doc/07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026). Người dùng chọn thử/nạp board sau, không tự mở COM/ghi tiền.

Bộ này sở hữu đặc tả và database implementation tại MayPos/supabase. Project `lotjzhpkjjegffhrqvbw` đã có; người dùng cung cấp ảnh roles/email confirmed và hosted 17 read-only + 25 workflow checks PASS, gồm JWT/RPC. Ảnh Java chứng minh phiên POS/tạo đơn; lỗi Realtime trong ảnh cũ là trước sửa. Sau sửa handshake HTTP401, hosted POS authenticated join và snapshot signal PASS; xem [file05 §8](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#8-sửa-lỗi-realtime-và-nhãn-thanh-toán). Public key không phải quyền quản trị hoặc bằng chứng event delivery.

**Cập nhật từ người dùng:** một chu kỳ UI bình thường đã hoàn tất: Java “Xác nhận nhận tiền” → bếp tự động cập nhật đơn → bếp “Làm xong” → Java “Đã giao món, hoàn tất”. Chấp nhận happy path POS–bếp–POS cơ bản theo lời báo người dùng, không phải trợ lý chạy lại; không có mã đơn cho chu kỳ này. Xem [file05 §11](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không suy thành raw protocol/reconnect hoặc toàn bộ dự án PASS.

## 2. Thứ tự ưu tiên

1. Yêu cầu mới11/11 cho triển khai discovery Java/ESP32/TFT F103, hai role bật đồng thời/tự nhận thay chọn COM; giữ SePay v1/ID policy/khóa tiền, SQL/Android. Người dùng thử/nạp board sau; MQTT/dock/RF/thẻ hoãn.
2. Hợp đồng thiết kế mới trong [root 08](../../doc/08_Loa_Chuyen_Khoan.md), [root 07](../../doc/07_Giao_Tiep_He_Thong.md) và bộ `MayPos/doc/`; migration/API tại [README database](../supabase/README.md) vẫn là sự thật về schema/RPC đã có, không bằng chứng luồng mới đã hiện thực.
3. [Root doc](../../doc/README.md) giữ context học thuật/mức bằng chứng; file05 §19 ghi tiền thật v1 trước discovery, §20 ghi kết quả discovery mới; §16–18 là lịch sử, không source trạng thái hiện hành.
4. Tài liệu công nghệ chính thức và metadata artifact đúng phiên bản giải thích API, không thay lựa chọn nghiệp vụ.

Đề cương `.docx` chỉ được nguồn nhắc; không tuyên bố đã đọc trực tiếp. Không giữ hai kiến trúc cùng hiệu lực. Nếu thay đổi chữ ký/field trong migration, phải cập nhật file 04 và client contract, không tạo alias/shim cho tên cũ.

Quản lý source/tài liệu tại [TranQuang06/MayPOS](https://github.com/TranQuang06/MayPOS). Trước thay đổi đọc [quy trình Git chung](../../doc/13_Quy_Trinh_GitHub_Va_Phien_Ban.md) và [checklist ứng dụng](08_GitHub_Va_Ban_Giao_Ung_Dung.md): gốc Git chứa `doc/` + `MayPos/`, không push secret/cache/build, không force push; push không tự chạy SQL hoặc cấp quyền thao tác dữ liệu hosted.

## 3. Quyết định nghiệp vụ hiện hành và thiết kế mới

| Chủ đề | Hợp đồng |
|---|---|
| Quy mô | Một cửa hàng, một POS, một Android tại một bếp; mục tiêu vật lý dự kiến 3–5 thẻ |
| Tiền — thiết kế 04/11 | `TIEN_MAT` giữ nút xác nhận; `CHUYEN_KHOAN` tự RPC sau một giao dịch tiền vào mới đúng tài khoản >= tổng bill, không nút xác nhận. Một bill chờ, không cộng dồn/dùng dư bill sau/tự hoàn |
| Đối chiếu — thiết kế 04/11 | Không yêu cầu mã bill khách nhập; session ID nội bộ, transaction ID chống dùng lại. Chấp nhận rủi ro khoản tiền người khác đủ lớn bị ghép nhầm. Baseline/mốc mở tin cậy trước sẵn sàng; không lấy tiền cũ |
| Bill | Một nháp hiện hành, cùng mã món gộp một dòng, một ghi chú chung; sửa/hủy trước khóa phiên. Phiên chuyển khoản chỉ hủy/đổi tiền mặt trước nhận tiền và sau đóng phiên rõ; đã nhận kể cả chưa đủ hoặc RPC unknown thì không hủy/đổi |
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
- Loa ESP32 + USB–UART0 riêng + MAX98357A, DIN25/BCLK26/LRCLK27, không TFT/QR hoặc chiếm cổng TFT đang bật. Java gửi Wi-Fi và User API v1 token/account_number, ESP32 lưu NVS; Auth Java RAM-only. UART revision 2 nâng cả hai phía; cấu hình v2 cũ phải nhập lại, không tự suy tài khoản hoặc chép secret từ project thử.
- Dành riêng transaction cho snapshot/UUID trước RPC; unknown giữ nguyên cả ba để đối chiếu/retry. Mất Wi-Fi/UART giữ phiên và đọc bù đúng phiên; restart mất phiên chặn auto, kiểm tra thủ công. Lỗi audio không chặn giao dịch; tiếng loa/ACK UART không chứng minh cloud commit.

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
| MQTT/UART/RF là prerequisite app | TFT không prerequisite thanh toán; dock/RF vẫn hoãn. Riêng thiết kế chuyển khoản mới cần UART loa/SePay sẵn sàng; tiền mặt không phụ thuộc loa. Không dùng ACK TFT/loa làm kết quả thanh toán |
| Cho rằng migration là toàn bộ kiểm chứng hosted | Hosted 17 read-only + 25 workflow PASS và Realtime authenticated join/snapshot signal đã có; vẫn tách backend/join proof khỏi event delivery và UI |
| Loa độc lập/mọi phương thức xác nhận thủ công | Tiền mặt thủ công, chuyển khoản tự RPC qua ESP32/UART, happy path tới bếp USER-CONFIRMED [§19](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026). Discovery11/11 là thay đổi riêng, không gán proof tiền cũ thành PASS cắm/rút hai thiết bị |

Khi làm phần vật lý tương lai, giữ Java chọn vòng thẻ khả dụng trong RAM, cấp sau bếp nhận, thu hồi trước giao món, không popup hết thẻ, không sạc dock/giám sát pin/kẹt cơ khí. Không ghi thiết bị lên cloud. Đây là mục tiêu tương lai, không điều kiện nghiệm thu hiện tại.

## 6. Cách ghi trạng thái và an toàn

- **Đã chốt**: lựa chọn được ủy quyền; không đồng nghĩa đã chạy.
- **Artifact repo**: chỉ nêu file thật/migration thực có.
- **Đã kiểm chứng**: chỉ ghi command/môi trường/kết quả quan sát; không gọi emulation Auth local là hosted Auth/Realtime test.
- **Đã có bằng chứng hosted/app**: ảnh người dùng xác nhận 17 read-only và 25 workflow checks PASS, gồm JWT/RPC nghiệp vụ. Java POS đã build/package và có UI thật; chi tiết Java tại file05 §8. Android đã có source, build APK/cài/mở login thật; kết quả và giới hạn Auth/nghiệp vụ/event/reconnect cập nhật duy nhất tại [file05 §9](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#9-triển-khai-android-bếp). Phần vật lý chưa kiểm chứng; không suy backend PASS thành hai app PASS.
- **Quyền nghiệm thu không phải kết quả**: phạm vi cũ cho trợ lý nhận/làm xong một đơn, không tự POS complete, là lịch sử. Người dùng nay đã tự complete trong chu kỳ thành công (§11); không giữ đó như bước còn thiếu, không yêu cầu Auth/lặp chu kỳ để xác nhận. Ghi dữ liệu mới ngoài phạm vi vẫn cần được cho phép.
- **Bằng chứng Java lịch sử**: ảnh `DH20261015-0002`, Chờ bếp nhận, nhận/xong Chưa có và Hoàn tất khóa là trước fix HTTP401; ảnh `DH20261015-0003` xác nhận bill đã thanh toán. Hosted join/snapshot signal và giới hạn tại thời điểm đó ở [file05 §8](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#8-sửa-lỗi-realtime-và-nhãn-thanh-toán); không gán các mã này cho chu kỳ mới không có định danh.

Không nhúng password Auth, database credential, `service_role` vào app. Publishable key không thay JWT người dùng; UI không thay grants/RLS/role check. Cấu hình Wi-Fi/token SePay theo thiết kế có thể gửi UART để lưu NVS trên ESP32, nhưng không log/commit hoặc phản hồi lại secret; không gửi JWT Supabase ra UART/bếp. Timeout thanh toán không phải thất bại chắc chắn: giữ cùng UUID/payload và transaction đã dành riêng để đối chiếu/retry, không tạo đơn mới hoặc giải phóng giao dịch cho bill khác.
