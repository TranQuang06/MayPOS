# Điểm còn thiếu, chưa kiểm chứng và quyết định tương lai

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Kế hoạch](12_Ke_Hoach_Tich_Hop_Danh_Gia.md)

Cập nhật 15/10/2026. Không hỏi lại ONLINE, hosted Supabase project `lotjzhpkjjegffhrqvbw`, năm bảng, Auth/JWT/RLS/RPC, Java HTTP/WebSocket/Jackson, một POS + một Android hoặc phase không dock. Schema/chữ ký RPC thực tế đã ở [migration](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql), không còn điểm mở “tám bảng/hosted hay self-host/chưa có Auth”.

## 16. Việc hiện tại cần làm rõ/hoàn thành

| Nhóm | Tình trạng và bằng chứng còn thiếu |
|---|---|
| **Happy path đã có bằng chứng** | USER-CONFIRMED một chu kỳ Java xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp làm xong → Java “Đã giao món, hoàn tất”; [mục 11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không còn gap đăng nhập/nhận/xong/POS hoàn tất cơ bản |
| Realtime còn lại | Handshake HTTP401 đã sửa; hosted join/snapshot signal và 11 Java tests PASS đã ghi nhận. Còn packet INSERT/UPDATE/ended riêng, reconnect/snapshot UI, heartbeat dài hạn; không suy ra số đo latency |
| Android còn lại | Offline/mất mạng, background/rotation/process death, retry trùng, gỡ đơn kết thúc và layout chưa được xác nhận riêng. `NO-SOURCE` không tests PASS; không yêu cầu lặp lại chu kỳ đã báo |
| Phạm vi bằng chứng | Một chu kỳ UI, không cung cấp order ID/thời điểm/thiết bị/số đo; không gán đơn cũ, không suy ra mọi UI hoặc nghiệm thu toàn dự án |
| UI Java còn lại | Lịch sử/lọc ngày/chi tiết, quản trị menu/danh mục/hiện–ẩn/ảnh local, giữ draft khi chuyển tiến độ cần bằng chứng UI nếu nghiệm thu; không tuyên bố admin đã tạo món |
| Phân phối/vận hành | Maven/JAR chưa phải installer bundled JRE; backup/vận hành hosted và tiêu chí nghiệm thu/đo lường chưa có dữ liệu đầy đủ |

Public API key đã có trong cấu hình Java/dùng chung; không cần xin lại secret/mật khẩu từ người dùng. Chẩn đoán dùng JWT ở máy người vận hành, không đưa password/accessToken/refreshToken vào chat/log công khai. Không chạy lại quan sát người dùng để “xác nhận” khi cập nhật docs.

## Phần cứng tương lai, không prerequisite ứng dụng

| Nhóm | Điểm chưa chốt |
|---|---|
| MQTT dock | Version/cấu hình/bảo mật broker, heartbeat/Last Will, timeout/retry/hiệu lực; giữ bốn topic đã chọn |
| Payload/lần cấp | Field/version/cách sinh nhận diện lần cấp và mốc gọi đầu khi phản hồi muộn; thứ tự chung gọi–dừng–gọi lại trong RAM |
| Vi điều khiển | Nhánh TFT đã chọn STM32F411CEU6; model dock/STM8/ESP32 và firmware tương ứng vẫn hoãn |
| TFT/UART | Đã chốt hướng A và [hợp đồng v1](../STM32_HienBill/doc/02_Giao_Thuc_UART.md); còn kiểm chứng build, COM7, ST-Link, ảnh TFT và độ ổn định, không còn mở baud/framing/encoding/bố cục |
| Dock | Cơ cấu/cảm biến/vị trí/lọc, nút trả chung/riêng/cách chọn khe |
| RF/thẻ | Địa chỉ/kênh/tốc độ/tầm hoạt động/timeout/retry, nhịp/thời lượng rung |
| Nguồn/âm thanh | Nguồn/sạc ngoài dock, module loa/còi |
| SePay | API hiện hành/chu kỳ/chống đọc lặp qua reboot/phát âm tiền; không tự đối soát |

**Không mở điểm “lưu bền dock/private hardware DB”:** phân bổ/lệnh/dedup/sự kiện/ACK chỉ RAM, không cloud logs, không durable/exactly-once sau restart. Không `DONG_BO_DOCK` recovery engine bắt buộc. Tình trạng vật lý chưa rõ chặn thẻ và kiểm tra thủ công, không tự cấp/giải phóng.

## Giới hạn và cách dùng

Không RPC hủy paid/hoàn tiền/sửa sau thanh toán; tiền mặt/in bill/QR/cảm ứng chưa có bằng chứng hỗ trợ. Không nhiều POS/bếp/chi nhánh, offline engine/queue hoặc phục hồi phân tán. Chỉ hỏi lựa chọn thực sự thiếu và ảnh hưởng công việc; viết phần đã đủ bằng chứng trước. Không tự đặt benchmark/ngưỡng nghiệm thu hoặc gọi kế hoạch là kết quả.
