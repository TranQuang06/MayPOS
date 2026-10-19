# Hướng dẫn AI agent và nguồn thông tin

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Điểm mở](10_Diem_Chua_Chot.md)

Cập nhật 19/10/2026. UART/TFT đã được người dùng duyệt triển khai hướng A; xem [hợp đồng firmware](../STM32_HienBill/doc/README.md). Kết quả kiểm chứng phải ghi riêng, không coi quyết định là PASS.

## 1. Chỉ dẫn tiếp nhận

- Hợp đồng hiện tại là ONLINE, **hosted Supabase project `lotjzhpkjjegffhrqvbw` duy nhất**, một POS Java + một Android bếp. Đúng năm bảng public nghiệp vụ `danh_muc_mon`, `mon`, `bill`, `chi_tiet_bill`, `tien_trinh_bep`; `private.app_roles` là kỹ thuật phân quyền. Không mở lại tám bảng, hosted/self-host hoặc thêm database thiết bị.
- Giai đoạn hiện tại bổ sung Java–UART–STM32–TFT, không dock/RF/thẻ. Thanh toán có `ma_the = NULL`; sau thành công thu ngân nhập đơn mới ngay, không chờ bếp nhận hoặc ACK TFT. Hoàn tất cần bếp xong + thu ngân chủ động giao món/hoàn tất, không gate trả thẻ. UART dùng hợp đồng [v1](../STM32_HienBill/doc/02_Giao_Thuc_UART.md), COM7 là cấu hình máy tích hợp.
- Đọc REST có RLS; ghi qua RPC nguyên tử, kiểm tra transition ở server. Tên/chữ ký/kiểu chính xác theo [migration thực tế](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql), không tự tạo schema/RPC khác.
- Giá/tên lúc bán là snapshot Java gửi và được giữ; không đặt yêu cầu đọc lại giá menu lúc thanh toán. `ma_xac_nhan` UUID đóng băng trước request; pending/kết quả chưa rõ giữ cùng định danh và snapshot, không thanh toán lần hai bằng UUID mới.
- Giỏ trước thanh toán ở RAM, hủy chỉ xóa nháp UI; không tạo bill hủy cloud. Sau thanh toán khóa nội dung, không có RPC hủy đơn đã trả tiền.
- Android Kotlin/Compose đã hiện thực; người dùng đã xác nhận một chu kỳ UI Java xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp làm xong → Java “Đã giao món, hoàn tất”. [Mục 11 — bằng chứng và giới hạn](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không còn gap đăng nhập/nhận/xong/hoàn tất happy path; reconnect và các trường hợp lỗi vẫn chưa được xác nhận.
- Postgres Changes chỉ `tien_trinh_bep`, INSERT/UPDATE gồm cả dấu kết thúc; không subscription active-only. Snapshot mở/reconnect và thay UI là cách đối chiếu, không queue/replay/exactly-once.
- Java có mã Auth/refresh, giỏ/thanh toán, tiến độ/hoàn tất, lịch sử, quản trị menu; không suy ra mọi UI đã kiểm chứng. JavaServerPos chỉ tên vai trò ứng dụng, không server HTTP local giữ secret.
- Java dùng public Supabase key + JWT người dùng; không nhúng `service_role`, mật khẩu database hoặc secret vào client. Phiên/mật khẩu/token Auth ở RAM; key công khai không thay RLS/RPC/quyền `pos`, `kitchen`, `admin`.
- Dock/RF/thẻ/loa hoãn; UART/TFT đang triển khai theo hợp đồng v1. Phân bổ/lệnh/dedup/ACK thiết bị chỉ RAM, không cloud device logs hoặc durable recovery. Không mất bằng chứng vật lý rồi tự cấp lại.
- Khi dùng GitHub, theo [quy trình chung](13_Quy_Trinh_GitHub_Va_Phien_Ban.md): một repository gốc cho cả hệ thống, pull `--ff-only`, nhánh công việc/PR, review staged diff, không force push hoặc đưa secret/build vào commit. Chỉ push khi người dùng yêu cầu/cho phép.
- Không chạy lại chu kỳ hoặc ghi dữ liệu nghiệp vụ để xác nhận quan sát người dùng. Đợt cập nhật bằng chứng trước không chạy code/SQL/network/build/test; thao tác GitHub hiện tại theo yêu cầu mới và không tự cấp quyền ghi dữ liệu hosted.

## 2. Nguồn và thứ tự ưu tiên

1. Quyết định mới và quan sát/ảnh của người dùng.
2. Migration, mã Java/cấu hình đã được đối chiếu; [context Java](../MayPos/doc/POS_Java_App_Context.md), [hợp đồng Supabase](../MayPos/doc/07_Dinh_Huong_Supabase_ServerPos.md) và context root hiện hành.
3. Đề cương “Đề cương chi tiết đồ án cơ sở 3 - Hệ thống POS F&B.docx” cho tên đề tài/mục tiêu học thuật. Không tuyên bố đọc trực tiếp file không có.
4. Nguồn chính thức cho cơ chế, không phải kết quả thực nghiệm: [Realtime](https://supabase.com/docs/guides/realtime/subscribing-to-database-changes), [Securing your API](https://supabase.com/docs/guides/api/securing-your-api).

Tên đề tài giữ nguyên như [chỉ mục](README.md). Báo cáo năm chương, khoảng 25–30 trang chưa gồm phụ lục là định hướng; không lấp trang bằng kết quả giả. “Tích hợp” không có nghĩa loa gửi dữ liệu ngân hàng sang POS.

## 19. Các cách hiểu sai cần tránh

- REST tạo đơn không chứng minh Realtime. Lỗi HTTP401 Bearer upgrade Java đã sửa, hosted authenticated join/snapshot signal PASS; ảnh lỗi trước fix là lịch sử, không trạng thái hiện hành hoặc bằng chứng delivery/reconnect.
- Ảnh `DH20261015-0002` là bằng chứng lịch sử trước chu kỳ, không chứng minh admin/lịch sử. Chu kỳ UI mới do người dùng xác nhận không có order ID được cung cấp; không gán vào đơn cũ.
- Không đợi bếp nhận để nhập đơn mới; gate bếp nhận trước cấp thẻ chỉ thuộc phần cứng tương lai.
- Không lưu lệnh/thẻ/dedup dock vào Supabase hoặc database riêng. RAM không bảo đảm chống trùng sau restart.
- MQTT ACK không chứng minh cơ khí cấp; không RF là chưa rõ; stop/hết rung không trả thẻ; loa không tự xác nhận tiền.
- Có public key không cho phép bỏ Auth/RLS; giấu nút không thay quyền API.

## 20. Prompt bàn giao

> Viết theo hosted Supabase năm bảng, Java–Android không dock. USER-CONFIRMED một chu kỳ xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp làm xong → Java “Đã giao món, hoàn tất”; theo mục 11 nhật ký kiểm chứng. Không chạy lại hoặc xin người dùng lặp lại để xác nhận. Ảnh lỗi Realtime trước fix là lịch sử; handshake đã sửa. Chưa có bằng chứng riêng reconnect/offline/rotation/retry trùng/gỡ đơn ended/admin/lịch sử/hardware hoặc số đo hiệu năng. Không invent order ID hay coi NO-SOURCE là tests PASS; ghi dữ liệu mới của assistant không được cấp quyền mặc định.
