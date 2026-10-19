# Bộ context bàn giao — Dự án POS F&B

## Mục đích và trạng thái ngày 19/10/2026

Tài liệu phục vụ đặc tả và báo cáo tiếng Việt cho đề tài **“Nghiên cứu và phát triển hệ thống máy POS tích hợp loa thông báo chuyển khoản và thẻ rung cho mô hình tự phục vụ trong ngành F&B”**. Phân biệt sản phẩm đã có mã nguồn, bằng chứng đã chạy và phần cứng tương lai; không gọi kế hoạch là kết quả.

Giai đoạn hiện tại: **ONLINE, một POS Java + một Android bếp, Supabase hosted là database nghiệp vụ duy nhất; không dock**. Project `lotjzhpkjjegffhrqvbw` có đúng năm bảng public nghiệp vụ: `danh_muc_mon`, `mon`, `bill`, `chi_tiet_bill`, `tien_trinh_bep`; `private.app_roles` chỉ là dữ liệu phân quyền kỹ thuật. Migration hiện hành: [202610150001_menu_orders_kitchen.sql](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql). Thiết kế tám bảng cũ đã bị thay thế, không có bảng thiết bị/lệnh/lịch sử dock hoặc database phần cứng riêng.

Java đã hiện thực Auth/refresh, menu, giỏ hàng/thanh toán, theo dõi đơn, hoàn tất, lịch sử và quản trị menu; Android bếp Kotlin/Compose đã hiện thực. **USER-CONFIRMED:** người dùng đã hoàn tất một chu kỳ UI bình thường: Java xác nhận nhận tiền → app bếp tự động cập nhật đơn → nhân viên bếp làm xong → Java “Đã giao món, hoàn tất”. Đây là bằng chứng happy path POS–bếp–POS, không phải lượt assistant tự chạy. [Bằng chứng và giới hạn chuẩn, mục 11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Tạo đơn mới không chờ bếp nhận; thẻ NULL, hoàn tất không chờ trả thẻ.

**Mở triển khai UART/TFT:** người dùng duyệt hướng A, Java gửi dữ liệu có cấu trúc cho STM32F411CEU6 vẽ ST7789; USB–UART tại COM7 và ST-Link đã được nối. Tài liệu chuẩn: [firmware](../STM32_HienBill/doc/README.md), [giao thức v1](../STM32_HienBill/doc/02_Giao_Thuc_UART.md), [tích hợp Java](../MayPos/doc/09_UART_TFT.md). Viết tài liệu trước code, sau đó build/debug/testing; không coi kết nối được báo hoặc kế hoạch là kết quả kiểm chứng. Dock/RF/thẻ/loa vẫn hoãn; nghiệp vụ không chờ ACK TFT.

## Bằng chứng và giới hạn

- **Ảnh lịch sử trước chu kỳ/sửa lỗi:** Launcher trong IntelliJ, thu ngân `thungan@gmail.com` tạo `DH20261015-0002`, 05:00 ngày 15/10/2026, 7 × Mì tôm/70.000đ, không ghi chú; chờ nhận, nhận/xong chưa có, Hoàn tất khóa. Không gán mã đơn này cho chu kỳ mới vì người dùng không cung cấp định danh.
- **Realtime đã sửa:** HTTP401 Bearer upgrade đã được xử lý; hosted authenticated join/snapshot signal và 11 Java tests PASS là kết quả đã ghi nhận trước. Chu kỳ mới xác nhận cập nhật tự động ở bếp và hoàn tất Java ở mức UI, không chứng minh từng gói INSERT/UPDATE/ended hoặc reconnect.
- Kết quả đã ghi nhận trước: build launcher thành công, 8 `CartTest` PASS; 37 assertion SQL local PASS; hosted 17 kiểm tra chỉ đọc + 25 workflow PASS. Chúng chứng minh từng lớp tương ứng, không chứng minh luồng UI hai ứng dụng hoặc Realtime. Không chạy lại trong lần cập nhật tài liệu này.
- **Android trước chu kỳ:** mã Auth RAM-only, projection không tiền, ready-frame tự nhận và xác nhận xong đã hiện thực; BUILD SUCCESSFUL/cài APK/login là bằng chứng build/khởi động riêng. `testDebugUnitTest` ban đầu NO-SOURCE, không tests PASS. Bằng chứng chu kỳ mới và giới hạn ở [mục 11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận).
- Còn thiếu bằng chứng riêng cho reconnect/offline, background/rotation/process death, retry trùng, gỡ đơn kết thúc khỏi Android, heartbeat dài hạn, admin/lịch sử, các layout, hiệu năng và phần cứng. Không có order ID/thời điểm/thiết bị/số đo cho chu kỳ mới; không suy ra mọi UI hoặc toàn dự án đã nghiệm thu.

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
| [07_Giao_Tiep_He_Thong.md](07_Giao_Tiep_He_Thong.md) | REST/RPC/Realtime và giao tiếp phần cứng tương lai |
| [08_Loa_Chuyen_Khoan.md](08_Loa_Chuyen_Khoan.md) | Loa SePay độc lập, hoãn |
| [09_Du_Lieu_Khai_Niem.md](09_Du_Lieu_Khai_Niem.md) | Năm bảng thực tế và ranh giới dữ liệu |
| [10_Diem_Chua_Chot.md](10_Diem_Chua_Chot.md) | Việc còn thiếu và điểm mở |
| [11_Dinh_Huong_Viet_Bao_Cao.md](11_Dinh_Huong_Viet_Bao_Cao.md) | Báo cáo năm chương theo mức bằng chứng |
| [12_Ke_Hoach_Tich_Hop_Danh_Gia.md](12_Ke_Hoach_Tich_Hop_Danh_Gia.md) | Tiến độ, bước tiếp và tình huống đánh giá |
| [13_Quy_Trinh_GitHub_Va_Phien_Ban.md](13_Quy_Trinh_GitHub_Va_Phien_Ban.md) | Repository, clone/pull/push, nhánh/PR, tag, hoàn tác và bảo mật |

## Nguồn và cách đọc

Đọc 01 → 02 → 03 → 04 → 05 → 09 → 07 → 10 → 12 → 11; 06/08 là phần cứng tương lai. Chi tiết Java/Supabase ở [context Java](../MayPos/doc/POS_Java_App_Context.md) và [hợp đồng Supabase](../MayPos/doc/07_Dinh_Huong_Supabase_ServerPos.md). Quyết định mới của người dùng ưu tiên hơn thiết kế cũ. Đề cương dùng cho mục tiêu học thuật, không tuyên bố đã đọc file `.docx` không có.

Mã nguồn và hai bộ tài liệu được quản lý chung tại [TranQuang06/MayPOS](https://github.com/TranQuang06/MayPOS). Gốc Git chứa cả `doc/` và `MayPos/`; xem [quy định GitHub](13_Quy_Trinh_GitHub_Va_Phien_Ban.md) trước khi đồng bộ hoặc xuất bản. Git push không triển khai SQL hoặc phát hành app.

Nhãn cần dùng: **Đã chốt**, **Đã hiện thực trong mã**, **Bằng chứng người dùng/ảnh**, **Kết quả kiểm tra đã ghi nhận**, **Chưa kiểm chứng**, **Tương lai/hoãn**, **Chưa xác định**. Không dùng nguồn công nghệ làm bằng chứng mô hình đạt hiệu năng.

## API key và prompt bàn giao

Java có Supabase publishable key công khai trong [public-config.json](../MayPos/java-pos/src/main/resources/public-config.json), cùng cấu hình [client-config.json](../MayPos/supabase/client-config.json). Đây không phải `service_role`, mật khẩu quản trị hoặc key của Java HTTP server. Quyền thật dựa trên JWT người dùng, RLS và RPC.

> Giữ ONLINE/hosted Supabase-only, năm bảng, một POS Java + một Android bếp, không dock. Happy path người dùng được giữ nguyên, không chạy lại RPC để chứng minh. Nhánh UART/TFT hướng A được mở 19/10/2026, theo tài liệu STM32_HienBill/doc và MayPos/doc/09_UART_TFT.md; kết quả build/debug/COM7/visual ghi riêng trong nhật ký. Dock/RF/thẻ/loa vẫn hoãn. Không suy NO-SOURCE hoặc ACK thành toàn hệ thống PASS; không ghi dữ liệu hosted ngoài quyền.
