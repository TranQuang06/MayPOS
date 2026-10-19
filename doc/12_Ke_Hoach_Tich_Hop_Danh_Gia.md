# Tiến độ, kế hoạch tích hợp và đánh giá

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Điểm mở](10_Diem_Chua_Chot.md)

Cập nhật 15/10/2026. Tách kết quả đã ghi nhận khỏi kế hoạch chưa thực hiện. Hosted Supabase năm bảng + Java và Android đã có mã, không dock.

## 18.0 Tiến độ/bằng chứng đã ghi nhận

| Lớp | Kết quả và giới hạn |
|---|---|
| Mã Java | 9 file Java + CSS, Java 21.0.9/JavaFX 21.0.7/Maven 3.9.9/Jackson 2.18.3/JDK HTTP–WebSocket; Auth/refresh, async UI, menu/giỏ/thanh toán, tiến độ/hoàn tất, lịch sử, admin menu đã hiện thực. Không có nghĩa mọi UI được chạy nghiệm thu |
| Kiểm tra Java trước đây | Launcher build SUCCESS, 8 `CartTest` PASS; login stage đã mở (mật khẩu rỗng/kitchen-email guard quan sát), launcher mở/đóng exit 0; config health 200/exit 0. Không WSS delivery hoặc UI hai app proof |
| SQL local | 37 assertion hành vi/bảo mật PASS trên PostgreSQL 18.4 UTF-8 với Auth fixture; không nghiệm thu hosted/UI |
| Hosted API/workflow | Ảnh người dùng 17 chỉ đọc + 25 workflow PASS: JWT/quyền/ghi/idempotency/projection bếp/tiền/ẩn/nhận–xong–hoàn tất backend. Đơn test `DH20261015-0001` complete, menu test hidden; không xóa dữ liệu |
| **Java người dùng/ảnh lịch sử trước chu kỳ** | IntelliJ chạy Launcher, thu ngân `thungan@gmail.com` tạo/hiển thị `DH20261015-0002`, 05:00 15/10/2026, 7 × Mì tôm/70.000đ/không ghi chú; chờ bếp nhận, nhận/xong chưa có, Hoàn tất khóa; không gán đơn này cho chu kỳ mới |
| **Realtime chẩn đoán/sửa lỗi trước chu kỳ** | HTTP401 Bearer upgrade đã sửa, giữ JWT join/refresh; hosted authenticated join/snapshot signal PASS/exit 0, không ghi nghiệp vụ; 11 Java tests PASS đã ghi nhận, không phải packet/reconnect proof |
| **Android build/khởi động trước chu kỳ** | Kotlin/Compose BUILD SUCCESSFUL, APK cài, login Android16/API36 emulator đã quan sát; `testDebugUnitTest` ban đầu NO-SOURCE, không tests PASS |
| **Chu kỳ UI USER-CONFIRMED** | MỘT chu kỳ Java xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp làm xong → Java “Đã giao món, hoàn tất”; [mục 11 chuẩn](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không có order ID/thời điểm/thiết bị/số đo mới |

Happy path hai app đã có bằng chứng người dùng, không assistant chạy mới. Còn UI admin/lịch sử, packet INSERT/UPDATE/ended riêng, reconnect/heartbeat, offline/rotation/process death/retry trùng/gỡ đơn ended và hardware. Không chạy lại chu kỳ hoặc SQL/workflow để xác nhận.

## 18.1 Trình tự tiếp theo

1. Giữ kết quả chu kỳ UI đã được người dùng xác nhận; không đưa đăng nhập/nhận/xong/hoàn tất cơ bản trở lại việc chưa làm. Không gán định danh đơn cũ cho báo cáo mới.
2. Khi được thực hiện riêng, kiểm chứng packet tiến trình INSERT/UPDATE/ended, reconnect/snapshot UI, heartbeat dài hạn và Android gỡ đơn hoàn tất; happy path không thay các quan sát này.
3. Kiểm chứng offline/mất mạng, background/rotation/process death, pending/unknown/retry trùng; không suy ra từ một chu kỳ thành công. Không gửi password/JWT hoặc tự ghi dữ liệu mới ngoài quyền được cấp.
4. Kiểm chứng UI Java còn lại khi nghiệm thu: admin/menu/danh mục/hiện–ẩn/ảnh local, lịch sử/ngày Việt Nam/chi tiết, giữ draft khi chuyển tiến độ, pending/unknown/idempotency.
5. Đã mở UART/TFT từ 19/10/2026: hoàn tất tài liệu trước, cấu hình STM32_HienBill và Java serial, build, nạp ST-Link, thử COM7 và quan sát TFT; ghi kết quả tại [nhật ký firmware](../STM32_HienBill/doc/05_Kiem_Chung.md). MQTT/cảm biến dock/RF/thẻ/loa vẫn hoãn. Không thêm cloud logs/database thiết bị/gate hardware.

Năm bảng và RPC thực tế đã có, không bắt đầu lại kế hoạch “thiết kế tám bảng/chọn hosted/Auth/client”. Nguồn: [migration](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql).

## 18.2 Tình huống ứng dụng cần bằng chứng

| Tình huống | Kết quả mong đợi | Cần quan sát |
|---|---|---|
| Thanh toán, bếp chưa nhận | Bill/chi tiết/tiến trình nguyên tử, thẻ NULL; được nhập đơn mới ngay | Dữ liệu/API và UI hai đơn |
| Hủy nháp trước thanh toán | Xóa RAM, không bill hủy cloud | Giỏ UI/dữ liệu |
| Giá/ẩn menu thay đổi | Paid giữ snapshot Java đã gửi | Chi tiết/history UI, không refetch giá bắt buộc |
| Pending/unknown/nhấn lặp | Cùng UUID/snapshot, không thanh toán/đơn trùng | Request định danh/dữ liệu/UI khóa |
| Android hiển thị ready | Tự nhận sau đọc đủ/sẵn hiển thị, không nút nhận/ACK vì commit | UI Android/projection/mốc nhận |
| Android xong | RPC tiến trình/bill nguyên tử, Java thấy đúng đơn, không đổi draft | Hai UI/mốc xong |
| Thu ngân hoàn tất | Chỉ sau bếp xong/giao món + thao tác thu ngân; không trả thẻ gate | Hai UI/bill/ended |
| Realtime INSERT/UPDATE/ended | Event tới client, dấu kết thúc không active-only lọc mất | WSS/log làm sạch/UI/dữ liệu |
| Reconnect/mất event | Snapshot thay UI theo trạng thái chính, không replay/exactly-once | Snapshot/UI trước–sau |
| REST được/WSS lỗi | Báo trạng thái trực tiếp trung thực; không fake success WSS hoặc kết luận REST chết | Hai trạng thái kết nối và hành vi thật |
| Quyền pos/kitchen/admin | Đúng phạm vi RLS/RPC, không client secret/giấu nút thay API quyền | Backend/API và UI tương ứng |

## 18.3 Tình huống hardware tương lai

Giữ kế hoạch cảm biến rời khe xác nhận cấp, gate bếp đã nhận trước cấp, không cấp tự động lại khi kết quả chưa rõ; RF `DA_KICH_HOAT`/`DANG_RUNG` không kéo dài, `DA_DUNG`, không RF là chưa rõ; dừng lúc gọi chờ đúng thứ tự, kết quả muộn không đè lần mới. Deadline giới hạn bắt đầu, retry cùng payload trong phiên; trả cảm biến + nhân viên + lần cấp, chặn gọi/dừng cũ, dedup RAM trước so lần cấp, Java ghi nhận RAM rồi ACK; stop/hết rung/trả không tự hoàn tất.

Quan sát cơ khí/cảm biến/RF riêng, không MQTT ACK thay bằng chứng vật lý. RAM mất sau restart: chặn/kiểm tra thủ công, không durable/exactly-once/`DONG_BO_DOCK` recovery engine hoặc database logs. Với UART/TFT, kết quả hiện hành chỉ theo [nhật ký firmware](../STM32_HienBill/doc/05_Kiem_Chung.md); ACK không thay ảnh TFT. Loa vẫn chưa có bằng chứng chạy.

## 18.4 Đo lường khi được thực hiện

Tách commit → Android hiển thị/nhận, bếp xong → Java UI, reconnect → snapshot/UI; hardware tương lai mới đo nhận bếp → phát cấp → cảm biến, gọi → RF. Ghi cấu hình hosted/mạng/số lượt/thiết bị/dữ liệu thực tế. Chưa có số đo/độ trễ/tỷ lệ/ngưỡng nghiệm thu toàn mô hình; bỏ MQTT bếp không tự chứng minh nhanh/nhẹ hơn. Không tự benchmark trong cập nhật docs.
