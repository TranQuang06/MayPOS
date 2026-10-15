# Luồng phục vụ và trạng thái đơn

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Dock tương lai](06_Dock_The_Rung.md)

Cập nhật 15/10/2026. Luồng ONLINE/hosted Supabase không dock có một chu kỳ UI **USER-CONFIRMED**: Java xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp làm xong → Java “Đã giao món, hoàn tất”. [Mục 11 — bằng chứng và giới hạn](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không phải assistant tự chạy hoặc toàn bộ tests PASS.

## 7. Luồng hiện tại

1. Thu ngân đăng nhập, chọn món/số lượng; cùng món gộp một dòng, một ghi chú chung. Giỏ nháp trong RAM, có thể hủy/xóa trước thanh toán; chưa có bill cloud.
2. Thu ngân tự đối chiếu tiền và xác nhận. Java đóng băng snapshot tên/giá/số lượng/ghi chú cùng UUID `ma_xac_nhan` **trước** gửi request; khóa thao tác pending.
3. RPC thanh toán kiểm tra quyền/transition/idempotency, lưu `bill`, `chi_tiet_bill` và một `tien_trinh_bep` nguyên tử sau đủ chi tiết. Giữ snapshot giá/tên Java gửi, không bắt lấy lại giá menu; `ma_the` NULL. Không giữ transaction chờ Android/phần cứng.
4. Thành công thì mở giỏ mới ngay; đơn đã thanh toán được theo dõi riêng, **không đợi bếp nhận để tạo đơn mới**. Paid không sửa/hủy, không quay về chưa thanh toán do lỗi mạng.
5. Android đọc projection hạn chế gồm mã đơn/món snapshot/số lượng/ghi chú; sau đọc đủ và full ready-frame mới tự RPC nhận, ghi `tien_trinh_bep.bep_nhan_luc`. Chu kỳ mới xác nhận hành vi cập nhật đơn ở bếp; commit/WebSocket đơn lẻ không phải xác nhận bếp.
6. Nhân viên bếp RPC xong thủ công; ghi `tien_trinh_bep.bep_xong_luc` và trạng thái bill phù hợp cùng transaction, không lùi trạng thái. Java chỉ đọc/hiển thị, không ghi lại timestamp bếp.
7. Thu ngân giao món và RPC hoàn tất sau bếp xong. Cập nhật bill/dấu kết thúc tiến trình nguyên tử, không tự hoàn tất do bếp xong. **Không có gate trả thẻ/nút cấp–gọi–trả giả.**

### Kết quả chưa rõ và cập nhật trực tiếp

- Request chưa rõ đã commit: giữ nguyên UUID/snapshot, đối chiếu hoặc retry cùng danh tính; không tạo UUID mới hoặc thanh toán thêm. Không fake commit/bán offline.
- REST và Realtime là hai trạng thái riêng. Báo kết nối trực tiếp thất bại không tự chứng minh REST thất bại; người dùng đã tạo đơn được trong khi Realtime báo lỗi.
- Postgres Changes chỉ `tien_trinh_bep` INSERT/UPDATE kể cả kết thúc; không active-only subscription. Snapshot mở/reconnect thay UI theo dữ liệu có thẩm quyền, không queue/replay/exactly-once. Happy path UI đã có bằng chứng; packet riêng/reconnect/gỡ đơn ended vẫn chưa được quan sát riêng.

## 8. Các giai đoạn UI/nghiệp vụ hiện tại

| Giai đoạn | Điều kiện |
|---|---|
| Nháp/chờ thanh toán | Chỉ giỏ RAM, hủy ở UI |
| Chờ bếp nhận | Thanh toán lưu thành công, nhận bếp chưa có |
| Bếp đã nhận | RPC nhận đã lưu, chưa xong |
| Bếp xong/chờ giao món | RPC xong đã lưu, thu ngân chưa hoàn tất |
| Hoàn tất | Bếp xong + thu ngân RPC hoàn tất |

Đây là mô tả giai đoạn, không tạo enum/cột/RPC mới; tên giá trị chính xác theo [migration](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql). Nháp hủy không phải trạng thái bill hủy cloud; không có giai đoạn đã gọi khách ở luồng hiện tại.

### Bằng chứng người dùng/ảnh

Ảnh lịch sử trước chu kỳ/sửa lỗi: `DH20261015-0002`, 05:00 15/10/2026, 7 × Mì tôm/70.000đ, không ghi chú; Java chờ bếp nhận, nhận/xong chưa có, Hoàn tất khóa, sidebar Realtime lỗi. HTTP401 Bearer upgrade sau đó đã sửa và hosted authenticated join/snapshot signal PASS. Chu kỳ mới do người dùng xác nhận đã tới Java “Đã giao món, hoàn tất”; không cung cấp order ID nên không gán vào ảnh cũ. Còn reconnect/offline/rotation/retry trùng và Android gỡ đơn kết thúc cần quan sát riêng.

## Luồng phần cứng tương lai

Chỉ khi quay lại hardware: dự kiến 3–5 thẻ; Java chọn vòng thẻ khả dụng, cấp sau thanh toán **và bếp nhận đã lưu**; cảm biến rời khe chứng minh cấp, không MQTT ACK. Thu ngân chủ động gọi sau bếp xong, dừng không thu hồi. Trả cần cảm biến + nhân viên + đúng lần cấp, sau đó thu ngân giao món/hoàn tất. Gate này **không áp dụng app hiện tại**.

Phân bổ/lệnh/dedup/thứ tự ở RAM, không cloud logs/RPC dock/database thiết bị. Cấp chưa rõ giữ/chặn thẻ kiểm tra thủ công, không tự cấp lại/thay thẻ. Không bảo đảm chống trùng hoặc phục hồi sau restart; không `DONG_BO_DOCK` bắt buộc. Quyết định vật lý chi tiết tại [06](06_Dock_The_Rung.md), giao tiếp tại [07](07_Giao_Tiep_He_Thong.md).
