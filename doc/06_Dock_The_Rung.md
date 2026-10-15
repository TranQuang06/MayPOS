# Dock/thẻ rung — quyết định vật lý tương lai

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Giao tiếp](07_Giao_Tiep_He_Thong.md) · [Bản ghi Supabase](../MayPos/doc/07_Dinh_Huong_Supabase_ServerPos.md)

Cập nhật 15/10/2026. **Toàn bộ chương là tương lai/hoãn**, không firmware đã làm hoặc gate của app hiện tại. Java–Android hiện không dock, thanh toán thẻ NULL, đơn mới ngay sau thành công, hoàn tất không cần trả thẻ. Phân bổ/lệnh/lần cấp/thứ tự/dedup/sự kiện/ACK phần cứng chỉ ở RAM; không database thiết bị, bảng/log cloud hoặc RPC dock. Không durable/exactly-once qua restart; giữ kiểm tra thủ công khi tình trạng vật lý chưa rõ.

## 9. Quản lý thẻ tại Java

Mỗi thẻ gắn một khe cố định. Java chọn lần lượt, bỏ qua thẻ chưa khả dụng, quay vòng; dock chỉ thực hiện đúng mã thẻ. Một thẻ không phục vụ hai bill đang dùng. Không dùng pin hoặc giám sát kẹt làm tiêu chí lựa chọn.

Không dùng một enum để gộp trạng thái cấp, khe và rung:

| Trục logic | Giá trị/ý nghĩa |
|---|---|
| Cấp | `KHA_DUNG`, `GIU_CHO_DON`, `DA_CAP` |
| Khe | Có thẻ, không có thẻ, chưa rõ theo cảm biến |
| Rung | Đang rung, đã dừng, chưa rõ theo phản hồi |
| Liên kết | Bill hiện tại, nhận diện lần cấp, lệnh cấp và RF hiện tại |

Các trục trên là mô hình RAM tương lai, không schema cloud. Bill hiện tại có thẻ NULL; không có bảng `TheRung`. Liên kết bill–thẻ/lần cấp ở RAM khi thử hardware; trả hợp lệ xóa liên kết hiện tại trong phiên. Hết rung, nút dừng hoặc lệnh dừng không giải phóng thẻ. Không tự bổ sung lưu lịch sử thẻ cloud.

## 10. Cấp và trả bằng cảm biến

### 10.1 Cấp thẻ

Ở giai đoạn hardware tương lai, Java chỉ phát `CAP_THE` sau thanh toán và sau Android tự RPC nhận khi đọc đủ/sẵn hiển thị. Mốc chuẩn `tien_trinh_bep.bep_nhan_luc`, không bill; commit/Realtime không thay bếp nhận. Gate cấp này không cản thanh toán hoặc tạo đơn mới ở giai đoạn không dock.

Dock chỉ trả kết quả cuối qua `PHAN_HOI_LENH`, liên kết lệnh gốc bằng `phan_hoi_cho`:

| Kết quả `CAP_THE` | Ý nghĩa |
|---|---|
| `THANH_CONG` | Cảm biến xác nhận thẻ rời khe đúng sau thao tác cấp |
| `TU_CHOI` | Không bắt đầu thực hiện lệnh |
| `CHUA_RO_KET_QUA` | Không đủ bằng chứng kết luận cấp thành công/thất bại |

Không dùng MQTT ACK, chạy cơ cấu hoặc ESP32 nhận lệnh thay cảm biến. Không truyền `DANG_XU_LY`; Java hiển thị “đang chờ kết quả”, không khẳng định dock đang chạy. Khi chưa rõ, giữ phân bổ, không tự cấp cơ cấu lần nữa/chọn thẻ thay thế. Cảm biến rời khe không tự chứng minh khách đã nhận thẻ; thu ngân giao thẻ.

### 10.2 Trả thẻ

Trả cần **cảm biến + thao tác nhân viên + đúng lần cấp**:

1. Nhân viên đặt đúng thẻ vào đúng khe; cảm biến ghi có thẻ.
2. Nhân viên xác nhận tại dock; cách bố trí nút chung/riêng và chọn khe còn mở.
3. Dock kiểm tra điều kiện, ghi sự kiện `TRA_THE` cho lần cấp, **chặn ngay gọi/dừng lần cấp cũ** và gửi sự kiện. Gửi lại cùng ID/nội dung đến khi Java xác nhận `DA_GHI_NHAN` hoặc `TU_CHOI`; sự kiện trả không có expiry.
4. Java kiểm tra sự kiện đã xử lý **trước** so sánh lần cấp hiện tại: nếu sự kiện cũ đã xử lý, trả xác nhận cũ, không từ chối chỉ vì thẻ đã được dùng lại.
5. Với sự kiện mới hợp lệ, Java ghi nhận trả, giải phóng liên kết và dấu xử lý trong RAM cùng bước xử lý rồi gửi `XAC_NHAN_SU_KIEN`; không gọi RPC/lưu cloud dock.
6. Thẻ khả dụng cho đơn mới; bill cũ vẫn chưa hoàn tất cho đến thu ngân giao món và bấm hoàn tất.

Không nhận được xác nhận thì dock giữ chặn và sự kiện trả trong RAM để gửi lại trong phiên. Restart mất dedup/trạng thái: không giả khôi phục, không tự cấp lại hoặc reload đánh dấu khả dụng; chặn thẻ liên quan và kiểm tra vật lý thủ công. Không lưu bền sự kiện, không durable/exactly-once sau restart, không boot recovery engine/`DONG_BO_DOCK`, không bán offline.

Không tự bỏ cảm biến hoặc nút. Cảm biến không đọc danh tính; RFID/NFC, nhận diện sai khe và sạc dock không được chọn.

## 11. RF và thẻ con

Thẻ STM8–nRF24L01+ có mã, motor rung, còi, nút dừng. Thẻ không nhận bill/món/tiền. Đang rung vẫn phải nhận và phản hồi RF.

| Tình huống | Kết quả/hành vi |
|---|---|
| Gọi hợp lệ khi đã dừng | `DA_KICH_HOAT`, rung/còi theo thời gian cấu hình |
| Gọi thêm lúc đang rung | `DANG_RUNG`, không kích hoạt lại/kéo dài |
| Dừng khi đang rung hoặc đã dừng | `DA_DUNG`, bảo đảm xử lý trạng thái dừng |
| Nút dừng/hết thời gian | Dừng rung/còi, chưa thu hồi thẻ |
| Không có kết quả RF xác định | `CHUA_RO_KET_QUA`, không suy ra thẻ không hoạt động |

`GOI_THE`/`DUNG_THE` có thể `TU_CHOI` với lý do `SAI_LAN_CAP`, `LENH_CU`, `HET_HIEU_LUC`, `XUNG_DOT_THU_TU`, `THE_CHUA_CAP`, `THE_DA_THU_HOI`. Phản hồi RF ứng dụng không phải đo motor; không có yêu cầu giám sát motor.

### Nhận diện lần cấp và thứ tự

- Lệnh cấp/gọi/dừng có ID và nhận diện lần cấp; retry giữ cùng ID/nội dung/thứ tự.
- Gọi, dừng, gọi lại chia sẻ `thu_tu_dieu_khien` tăng theo từng lần cấp; gọi lại chủ động là lệnh mới. Dừng được phép khi gọi còn chờ kết quả.
- Lệnh đã xử lý cuối trả kết quả đã lưu, không thực hiện lại; tra cứu này đi trước việc từ chối vì deadline đã qua.
- Deadline chỉ giới hạn bắt đầu `CAP_THE`/`GOI_THE`/`DUNG_THE`, không cắt bỏ thao tác đã bắt đầu. Giá trị timeout/retry/hiệu lực chưa chọn.
- Kết quả muộn chỉ đối chiếu bản ghi lệnh RAM trong phiên, không ghi đè trạng thái thẻ/lệnh mới, nhất là khi thẻ đã sang lần cấp khác; không tạo lịch sử lệnh cloud.

Dùng ID cấp làm `ma_lan_cap` có thể, không bắt buộc UUID. Field/version và thông số RF/cảm biến/cơ cấu/rung còn mở. Không lưu bền/cloud logs; không bắt buộc `DONG_BO_DOCK`. Một chu kỳ UI Java–Android đã được người dùng xác nhận; [mục 11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Hardware vẫn hoãn, không suy ra kiểm chứng vật lý từ happy path; ưu tiên phần app còn thiếu như reconnect/offline/lifecycle/retry trùng.
