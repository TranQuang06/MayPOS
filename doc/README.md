# Bộ context bàn giao — Dự án POS F&B

**Cập nhật thiết kế dock 16/11/2026:** đã chốt đúng **2 thẻ con**, chưa triển khai firmware/tích hợp hoặc kiểm chứng cơ khí/RF. App hiện tại vẫn không dock; các proof thanh toán 10/11 và discovery 11/11 giữ nguyên ngày, không phải thử nghiệm mới. [06 — dock/thẻ rung](06_Dock_The_Rung.md) là nguồn chuẩn sơ đồ chân và mạch.

ESP32 dock **riêng với ESP32 loa** lấy lệnh nhả thẻ **từ Supabase**, chuyển UART cho STM32F103C8T6 điều khiển. Hướng này thay MQTT/broker/bốn topic, không giữ chúng làm yêu cầu hiện hành. Hợp đồng command Supabase (transport, Auth/RLS, payload, ACK, retry/reconnect) chưa thiết kế/hiện thực; không nhúng `service_role` trên ESP32. Năm bảng/RPC hiện tại không đổi trong lần cập nhật tài liệu; chưa có bảng/RPC lệnh dock, nhưng không cấm thiết kế lưu lệnh Supabase về sau.

Trả thẻ: chuyển ổn định **vắng→có** của công tắc đúng khe, gắn đúng thẻ/lần cấp đang ở ngoài và **ngoài chu kỳ servo**, xác nhận trả không cần nút phụ. Công tắc không nhận diện thẻ và không phân biệt đứt dây với vắng thẻ; nhân viên phải đặt đúng khe. Có thẻ lúc boot không tự suy đã trả/khả dụng. Sự kiện trả giữ ID/lần cấp, dedup RAM trước đối chiếu lần cấp và chặn điều khiển cũ; chủ thể/đường ACK logic còn phải chốt trong hợp đồng Supabase, không tuyên bố Java ACK RAM hay cloud commit đã hiện thực. Trả không tự hoàn tất đơn; restart mất RAM phải kiểm tra thủ công.

## Mục đích và trạng thái cập nhật ngày 11/11/2026

Tài liệu phục vụ đặc tả và báo cáo tiếng Việt cho đề tài **“Nghiên cứu và phát triển hệ thống máy POS tích hợp loa thông báo chuyển khoản và thẻ rung cho mô hình tự phục vụ trong ngành F&B”**. Phân biệt sản phẩm đã có mã nguồn, bằng chứng đã chạy và phần cứng tương lai; không gọi kế hoạch là kết quả.

Giai đoạn hiện tại: **ONLINE, một POS Java + một Android bếp, Supabase hosted là database nghiệp vụ duy nhất; không dock**. Project `lotjzhpkjjegffhrqvbw` có đúng năm bảng public nghiệp vụ: `danh_muc_mon`, `mon`, `bill`, `chi_tiet_bill`, `tien_trinh_bep`; `private.app_roles` chỉ là dữ liệu phân quyền kỹ thuật. Migration hiện hành: [202610150001_menu_orders_kitchen.sql](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql). Thiết kế tám bảng cũ đã bị thay thế; hiện tại chưa có bảng thiết bị/lệnh/lịch sử dock, không database phần cứng riêng. Hợp đồng command Supabase tương lai chưa thiết kế; không đổi năm bảng/RPC trong cập nhật này.

Java đã hiện thực Auth/refresh, menu, giỏ hàng/thanh toán, theo dõi đơn, hoàn tất, lịch sử và quản trị menu; Android bếp Kotlin/Compose đã hiện thực. **USER-CONFIRMED:** người dùng đã hoàn tất một chu kỳ UI bình thường: Java xác nhận nhận tiền → app bếp tự động cập nhật đơn → nhân viên bếp làm xong → Java “Đã giao món, hoàn tất”. Đây là bằng chứng happy path POS–bếp–POS, không phải lượt assistant tự chạy. [Bằng chứng và giới hạn chuẩn, mục 11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Tạo đơn mới không chờ bếp nhận; thẻ NULL, hoàn tất không chờ trả thẻ.

**UART/TFT hiện hành:** [STM32F103_HienBill_v3](../STM32_HienBill/STM32F103_HienBill_v3/README.md), F103C8/ST7789 **240×320**; không nạp theo mô tả F411/172×320 cũ. Java tự nhận TFT và loa theo nonce/type/UID/wire, mỗi board một handle, COM bất kỳ; **không chọn COM7 hoặc tắt TFT để nối loa**. Xem [07 §12.6](07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026) và [Java–TFT](../MayPos/doc/09_UART_TFT.md). Dock/RF/thẻ vẫn hoãn, ACK TFT không gate nghiệp vụ.

**Loa tích hợp Java/ESP32:** đã cutover ngày 10/11 sang **SePay User API v1 + số tài khoản `account_number` + UART revision 2**, không dùng v2 song song. UART0/115200/8N1; MAX98357A dùng DIN25/BCLK26/LRCLK27. Tiền mặt xác nhận thủ công; chuyển khoản tự RPC. Một bill chờ/UUID/snapshot; một giao dịch tiền vào đủ tổng, ID số > baseline, đúng tài khoản/phiên; **không lọc theo giờ ngân hàng làm tròn**, không cộng dồn/dùng dư/tự hoàn. API/TTS chia sẻ bộ đệm hữu hạn dưới mutex để tránh thiếu RAM. [08](08_Loa_Chuyen_Khoan.md) là nguồn nghiệp vụ, phần cứng, vận hành và lỗi; [07 §12.5](07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1) là hợp đồng dây. Không reset phiên đã có tiền chưa đối chiếu hoặc gán khoản cũ sang bill mới.

**USER-CONFIRMED sau cutover v1:** người dùng chủ động thử khoản chuyển mới, loa đọc → Java tự thanh toán → bếp nhận đơn, theo [nhật ký §19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026). Không có mã đơn/số tiền mới được cung cấp; không gán từ khoản cũ hoặc yêu cầu lặp lại để xác minh.

## Bằng chứng và giới hạn

- **Ảnh lịch sử trước chu kỳ/sửa lỗi:** Launcher trong IntelliJ, thu ngân `thungan@gmail.com` tạo `DH20261015-0002`, 05:00 ngày 15/10/2026, 7 × Mì tôm/70.000đ, không ghi chú; chờ nhận, nhận/xong chưa có, Hoàn tất khóa. Không gán mã đơn này cho chu kỳ mới vì người dùng không cung cấp định danh.
- **Realtime đã sửa:** HTTP401 Bearer upgrade đã được xử lý; hosted authenticated join/snapshot signal và 11 Java tests PASS là kết quả đã ghi nhận trước. Chu kỳ mới xác nhận cập nhật tự động ở bếp và hoàn tất Java ở mức UI, không chứng minh từng gói INSERT/UPDATE/ended hoặc reconnect.
- Kết quả đã ghi nhận trước: build launcher thành công, 8 `CartTest` PASS; 37 assertion SQL local PASS; hosted 17 kiểm tra chỉ đọc + 25 workflow PASS. Chúng chứng minh từng lớp tương ứng, không chứng minh luồng UI hai ứng dụng hoặc Realtime. Không chạy lại trong lần cập nhật tài liệu này.
- **Android trước chu kỳ:** mã Auth RAM-only, projection không tiền, ready-frame tự nhận và xác nhận xong đã hiện thực; BUILD SUCCESSFUL/cài APK/login là bằng chứng build/khởi động riêng. `testDebugUnitTest` ban đầu NO-SOURCE, không tests PASS. Bằng chứng chu kỳ mới và giới hạn ở [mục 11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận).
- **Khối chuyển khoản v1, kết quả ngày 10/11:** 22 tests Java (5 protocol + 17 coordinator), native C++ core, build/nạp firmware COM7; API/tone/hai câu TTS cùng boot, người dùng nghe rõ; sau đó một happy path tự thanh toán tới bếp được người dùng xác nhận. [Nhật ký §19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026) phân biệt kết quả từng lớp với lịch sử v2 §16–18. Không chạy lại trong lần cập nhật tài liệu ngày 11/11.
- Còn thiếu bằng chứng riêng cho reconnect/offline, background/rotation/process death, retry trùng, gỡ đơn kết thúc khỏi Android, heartbeat dài hạn, admin/lịch sử, các layout và hiệu năng. Riêng chuyển khoản còn restart/đối soát thủ công, tiền đồng bộ trễ, burst/tràn cửa sổ, quota dài hạn và lỗi liên hoàn API/TTS/RPC. Không có mã đơn/số tiền mới hoặc số đo cho lượt chuyển khoản đã xác nhận; không suy ra mọi UI/phần cứng hay toàn dự án đã nghiệm thu.

## Chỉ mục đủ 15 file

| File | Nội dung |
|---|---|
| [README.md](README.md) | Chỉ mục, hợp đồng và bằng chứng |
| [POS_FB_System_Context.md](POS_FB_System_Context.md) | Context hệ thống đầy đủ |
| [01_Huong_Dan_AI_Agent.md](01_Huong_Dan_AI_Agent.md) | Quy tắc nguồn và prompt |
| [02_Tong_Quan_Pham_Vi.md](02_Tong_Quan_Pham_Vi.md) | Bối cảnh/phạm vi hiện tại và học thuật |
| [03_Quyet_Dinh_Da_Chot.md](03_Quyet_Dinh_Da_Chot.md) | Quyết định hiện hành và phần cứng hoãn |
| [04_Kien_Truc_He_Thong.md](04_Kien_Truc_He_Thong.md) | Kiến trúc hosted, quyền và client |
| [05_Luong_Nghiep_Vu_Trang_Thai_Don.md](05_Luong_Nghiep_Vu_Trang_Thai_Don.md) | Luồng không dock, trạng thái và idempotency |
| [06_Dock_The_Rung.md](06_Dock_The_Rung.md) | Quyết định vật lý tương lai, trạng thái RAM |
| [07_Giao_Tiep_He_Thong.md](07_Giao_Tiep_He_Thong.md) | REST/RPC/Realtime, UART loa revision 2 cho API v1, TFT và phần cứng hoãn |
| [08_Loa_Chuyen_Khoan.md](08_Loa_Chuyen_Khoan.md) | Khối chuyển khoản hiện hành: API, ghép tiền, UART, audio/RAM, cấu hình, lỗi và bằng chứng E2E |
| [09_Du_Lieu_Khai_Niem.md](09_Du_Lieu_Khai_Niem.md) | Năm bảng thực tế và ranh giới dữ liệu |
| [10_Diem_Chua_Chot.md](10_Diem_Chua_Chot.md) | Việc còn thiếu và điểm mở |
| [11_Dinh_Huong_Viet_Bao_Cao.md](11_Dinh_Huong_Viet_Bao_Cao.md) | Báo cáo năm chương theo mức bằng chứng |
| [12_Ke_Hoach_Tich_Hop_Danh_Gia.md](12_Ke_Hoach_Tich_Hop_Danh_Gia.md) | Tiến độ, bước tiếp và tình huống đánh giá |
| [13_Quy_Trinh_GitHub_Va_Phien_Ban.md](13_Quy_Trinh_GitHub_Va_Phien_Ban.md) | Repository, clone/pull/push, nhánh/PR, tag, hoàn tác và bảo mật |

## Nguồn và cách đọc

Đọc 01 → 02 → 03 → 04 → 05 → 08 → 09 → 07 → 10 → 12 → 11; 06 là dock/thẻ tương lai. Kết quả chuyển khoản hiện hành theo [nhật ký Java §19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026); §15 là checkpoint docs-only cũ, §16–18 là lịch sử trước cutover, không còn mô tả trạng thái hiện tại. Chi tiết Java/Supabase ở [context Java](../MayPos/doc/POS_Java_App_Context.md) và [hợp đồng Supabase](../MayPos/doc/07_Dinh_Huong_Supabase_ServerPos.md). Quyết định mới của người dùng ưu tiên hơn thiết kế cũ. Đề cương dùng cho mục tiêu học thuật, không tuyên bố đã đọc file `.docx` không có.

Nguồn triển khai chính: [PaymentCoordinator.java](../MayPos/java-pos/src/main/java/vn/pos/ui/PaymentCoordinator.java), [SpeakerService.java](../MayPos/java-pos/src/main/java/vn/pos/serial/SpeakerService.java), [SpeakerProtocol.java](../MayPos/java-pos/src/main/java/vn/pos/serial/SpeakerProtocol.java), UI [PosWindow.java](../MayPos/java-pos/src/main/java/vn/pos/ui/PosWindow.java) và firmware [ESP32_LoaThongBao](../ESP32_LoaThongBao/). Không dùng mã `.ino` tham khảo làm nguồn hiện hành.

Mã nguồn và hai bộ tài liệu được quản lý chung tại [TranQuang06/MayPOS](https://github.com/TranQuang06/MayPOS). Gốc Git chứa cả `doc/` và `MayPos/`; xem [quy định GitHub](13_Quy_Trinh_GitHub_Va_Phien_Ban.md) trước khi đồng bộ hoặc xuất bản. Git push không triển khai SQL hoặc phát hành app.

Nhãn cần dùng: **Đã chốt**, **Đã hiện thực trong mã**, **Bằng chứng người dùng/ảnh**, **Kết quả kiểm tra đã ghi nhận**, **Chưa kiểm chứng**, **Tương lai/hoãn**, **Chưa xác định**. Không dùng nguồn công nghệ làm bằng chứng mô hình đạt hiệu năng.

**Cutover discovery 11/11:** source TFT đúng nhánh F103 v3 được người dùng chỉ định, thay tham chiếu F411/`STM32_HienBill/doc/` cũ. Hai firmware + Java cần nâng đồng bộ, không fallback chọn COM cho firmware chưa hỗ trợ nhận dạng. Người dùng chọn thử/nạp phần cứng sau; không lấy proof thanh toán v1 ngày10/11 làm proof discovery/cắm-rút thật. Hợp đồng ở [07 §12.6](07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026), kết quả mới ghi riêng nhật ký Java §20.

## API key và prompt bàn giao

Java có Supabase publishable key công khai trong [public-config.json](../MayPos/java-pos/src/main/resources/public-config.json), cùng cấu hình [client-config.json](../MayPos/supabase/client-config.json). Đây không phải `service_role`, mật khẩu quản trị hoặc key của Java HTTP server. Quyền thật dựa trên JWT người dùng, RLS và RPC.

> Giữ ONLINE/hosted Supabase-only/năm bảng/một POS–một bếp/no dock. Khoản chuyển mới v1 → loa → Java tự thanh toán → bếp nhận đã USER-CONFIRMED (§19), tách chu kỳ hoàn tất thủ công §11 và discovery11/11 §20. APIv1/account_number/wire2; ID sau baseline/đúng tài khoản và phiên/đủ một khoản, không bank-date gate; chấp nhận tiền người khác/tiền cũ đồng bộ trễ. Một bill/UUID/snapshot, unknown giữ transaction, restart mất phiên không auto. Hai role UART tự nhận bằng nonce/type/UID trên COM bất kỳ, TFT F103 v3/240×320, loa UART0; không COM7 cố định/tắt TFT/chọn COM. Pin UID trong phiên vẫn phải kiểm boot/session/SYNC; không chuyển lệnh/secret sang ESP khác, reset phiên có tiền hoặc thu lại để thử. Người dùng thử/nạp board sau; không đổi SQL/RPC/Android/ghi hosted ngoài quyền.
