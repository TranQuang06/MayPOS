# Sổ quyết định đã chốt và ranh giới triển khai

[Chỉ mục](README.md) · [Context](POS_FB_System_Context.md) · [Điểm mở](10_Diem_Chua_Chot.md)

Cập nhật 15/10/2026. Quyết định mới thay thế thiết kế tám bảng và các gate phần cứng trong luồng ứng dụng. Không giữ chúng như điều kiện hoạt động hiện tại.

## Quyết định hiện hành

- ONLINE, một POS Java + một Android bếp; **hosted Supabase project `lotjzhpkjjegffhrqvbw` là database nghiệp vụ duy nhất**. Không MySQL/SQLite/local backend DB, offline engine, ghi kép hoặc MQTT bếp.
- Năm bảng public `danh_muc_mon`, `mon`, `bill`, `chi_tiet_bill`, `tien_trinh_bep`; `private.app_roles` kỹ thuật, không bảng nghiệp vụ thứ sáu. [Migration](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql) là hợp đồng schema/RPC thực tế.
- Đọc REST có RLS, ghi RPC nguyên tử/idempotent kiểm tra quyền/transition ở server. Supabase Auth/JWT với vai trò `pos`, `kitchen`, `admin`; key publishable không phải secret hoặc quyền admin.
- Giai đoạn **không dock**: thanh toán với thẻ NULL, thành công cho phép đơn mới ngay không đợi nhận bếp; hoàn tất sau bếp xong + thu ngân chủ động giao món, không gate trả thẻ/nút thẻ giả.
- Nháp chỉ RAM, hủy trước thanh toán chỉ UI; paid không sửa, không RPC hủy paid. Giữ snapshot giá/tên Java gửi, không bắt refetch giá. UUID `ma_xac_nhan` đóng băng trước request; pending/unknown retry cùng danh tính/snapshot.
- Android Kotlin/Compose đã hiện thực projection hạn chế, tự RPC nhận sau full ready-frame và xác nhận xong thủ công. Một chu kỳ UI bình thường đã được người dùng xác nhận thành công đến Java hoàn tất; [mục 11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Hai mốc nhận/xong chỉ `tien_trinh_bep`, không `bill`; không suy ra đã kiểm tra riêng packet/readiness/lifecycle.
- Postgres Changes chỉ `tien_trinh_bep`, INSERT/UPDATE kể cả kết thúc; không active-only subscription. Snapshot mở/reconnect là đối chiếu, không replay/exactly-once.
- Java dùng JavaFX/Maven/Jackson/JDK HTTP và WebSocket; JavaServerPos là vai trò app, không HTTP server trung gian. Mật khẩu/accessToken/refreshToken/phiên ở RAM. Quản trị menu đăng nhập admin tách biệt, không key quản trị tự chế thay Auth.

## Truy vết D01–D23

| Mã | Nội dung và phạm vi hiện nay |
|---|---|
| D01 | Java UI điều phối; hosted Supabase-only, năm bảng, không dock hiện tại |
| D02 | Thu ngân tạo/thu tiền/theo dõi/hoàn tất; chọn/cấp/gọi/dừng thẻ hoãn |
| D03 | Đã duyệt 19/10/2026: Java jSerialComm → UART 115200/8N1 → STM32F411CEU6 → ST7789 172×320; hướng A, UTF-8 tiếng Việt, CRC/ACK, phân trang; [hợp đồng v1](../STM32_HienBill/doc/02_Giao_Thuc_UART.md) |
| D04 | Tương lai: ESP32–SePay loa độc lập |
| D05 | Thu ngân tự đối chiếu/xác nhận tiền, không tự ghép ngân hàng |
| D06 | Android bếp qua projection + RPC nhận/xong; một chu kỳ UI POS–bếp–POS đã được người dùng xác nhận |
| D07 | Tương lai: MQTT chỉ Java–dock, không bếp |
| D08 | Tương lai: dock/điều khiển thẻ là một khối STM32–ESP32 |
| D09 | Tương lai: ESP32 MQTT; STM32 cơ cấu/cảm biến/RF; UART nội bộ đề xuất |
| D10 | Tương lai: mã thẻ/khe cố định, nhân viên đặt đúng |
| D11 | Tương lai: Java chọn vòng thẻ khả dụng, dock không chọn |
| D12 | Tương lai: dock không sạc |
| D13 | Tương lai: cảm biến xác nhận cấp/trả |
| D14 | Tương lai: trả bằng cảm biến + xác nhận nhân viên; bố trí nút chưa chốt |
| D15 | Tương lai: STM8–nRF24L01+, mã riêng, motor/còi/nút dừng |
| D16 | Tương lai: thời gian rung cấu hình, gọi lúc đang rung không kéo dài |
| D17 | Tương lai: POS dừng qua dock |
| D18 | Chỉ tương lai: cấp sau thanh toán và bếp thực sự nhận; không cản tạo đơn mới hiện tại |
| D19 | Trước thanh toán hủy nháp RAM, không bill hủy cloud |
| D20 | Paid khóa món/số lượng/giá/ghi chú |
| D21 | Hiện tại: bếp xong + thu ngân hoàn tất; tương lai bổ sung thu hồi trước giao món |
| D22 | Không pin/kẹt cơ khí |
| D23 | Chỉ tương lai: không gán trùng, số khả dụng, không popup hết thẻ |

## Ngữ nghĩa phần cứng được giữ, không cloud persistence

3–5 thẻ dự kiến; MQTT JSON/QoS 1/no retained, bốn topic ở [giao tiếp](07_Giao_Tiep_He_Thong.md). Cấp/gọi/dừng và trả/ACK có ID, retry cùng payload; `phan_hoi_cho` liên kết kết quả cuối, không `DANG_XU_LY`. Phân bổ/lần cấp/thứ tự gọi–dừng–gọi lại và dedup ở RAM. Kết quả muộn không đè lần mới; deadline giới hạn bắt đầu, không hủy thao tác đã bắt đầu; `TRA_THE` không expiry trong phiên.

Cấp thành công cần cảm biến rời khe; cấp chưa rõ giữ/chặn thẻ kiểm tra thủ công, không tự cấp lại/thay thẻ. Gọi trả `DA_KICH_HOAT`/`DANG_RUNG`, dừng `DA_DUNG`; không nghe RF là chưa rõ. Trả cần cảm biến + nhân viên + đúng lần cấp, chặn điều khiển lần cũ; xử lý dedup RAM trước đối chiếu lần cấp, ACK sau Java ghi nhận RAM. Không RPC/log/bảng dock. Không bảo đảm durable dedup/exactly-once qua restart, không `DONG_BO_DOCK` recovery engine bắt buộc.

## Trạng thái bằng chứng

Ảnh trước fix `DH20261015-0002` (7 Mì tôm/70.000đ, Realtime lỗi) và ảnh `DH20261015-0003` (1 Mì tôm/10.000đ) là bằng chứng lịch sử trước chu kỳ. HTTP401 do Bearer upgrade đã sửa, giữ public key URL/`apikey`, JWT join/refresh và REST JWT; hosted authenticated join/`SNAPSHOT_SIGNAL`, unsubscribe/logout exit 0 đã ghi nhận, không ghi nghiệp vụ. **USER-CONFIRMED:** một chu kỳ Java xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp làm xong → Java “Đã giao món, hoàn tất”. Không cung cấp order ID cho chu kỳ mới. [Mục 11 — bằng chứng và giới hạn](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Packet INSERT/UPDATE/ended riêng, reconnect/heartbeat, offline/rotation/retry trùng, gỡ đơn Android, admin/lịch sử và hardware vẫn cần bằng chứng riêng.
