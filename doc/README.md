# Bộ context bàn giao — POS F&B và dock hai thẻ

## Nguồn chuẩn hiện hành — 19/11/2026

**Dock triển khai theo [15 — Đặc tả dock đơn giản](15_Dac_Ta_Dock_Don_Gian.md).** Người dùng đã chốt giữ servo Cấp/Gọi/Dừng, Gọi thủ công từ Java, fixed ID1/2, hai bảng kỹ thuật mới bảo toàn dữ liệu cũ. **Đã có source/build/kiểm chứng local theo15 §11; chưa apply/provision bản simple trên hosted, chưa nạp/nghiệm thu phần cứng.** [14](14_Dac_Ta_Trien_Khai_Dock_STM32_ESP32_Java.md) chỉ là lịch sử thiết kế/triển khai/debug cũ, không còn là hợp đồng vận hành.

Luồng duy nhất: Java ghi lệnh Supabase → ESP32 polling/chuyển UART → STM32 điều khiển servo/RF → STM8 đúng ID. Từng thẻ thử độc lập; không Bắt đầu phiên/Đăng ký/Kích hoạt, không giữ PD4 để pair, không BIND/RELEASE/epoch/owner lease hoặc chờ đủ hai thẻ READY. PD4 vẫn dừng tải; giữ ID lệnh/ACK/CRC/chống đẩy lặp và hard cap30giây vì an toàn chức năng.

Nguồn chuẩn điện/chân là [06](06_Dock_The_Rung.md), contract đích RFv4/UART dockASCIIv2/schema/RPC/Java/cutover ở15; [07](07_Giao_Tiep_He_Thong.md) tách rõ dock với UART loa/TFT không đổi. Project giữ `DockRung_v3/DockRung_v3/`, `ESP32_DockRung/`, `TheRung_v3/`, `MayPos/java-pos/`; tên thư mục không quyết định version protocol.

## Baseline thực và phần không được phá

- Một Java POS + một Android bếp, ONLINE, hosted Supabase duy nhất `lotjzhpkjjegffhrqvbw`. Giữ năm bảng nghiệp vụ `danh_muc_mon`, `mon`, `bill`, `chi_tiet_bill`, `tien_trinh_bep`, `private.app_roles`, bảy RPC nghiệp vụ, Auth/RLS và publication bếp.
- Hai bảng dock cũ `dock_state`, `dock_commands` và RPC cũ **đã được người dùng apply/provision**, đã có source/build và thử một thẻ; chưa nghiệm thu RF/cơ khí. Không tiếp tục ghi “chưa tồn tại”, cũng không coi source cũ là bản đơn giản đã chạy.
- Đích mới là `dock_cards_simple`, `dock_commands_simple` + bốn RPC `rpc_dock_simple_*`. Giữ legacy rows/receipt làm lịch sử, không replay sang queue mới; retire quyền điều khiển RPC dock cũ trong cutover đã review. Không thêm/sửa bảng nghiệp vụ, không xóa data để cài mới.
- Migration baseline `202610150001_menu_orders_kitchen.sql` là fresh-install-only; không chạy lại trên hosted. Chỉ viết migration tiến mới/local test trong quyền code; apply/provision/nạp/reset/ghi đơn thử cần quyền riêng. Chốt tài liệu hoặc git push không cho quyền ghi database.
- Thanh toán vẫn ma_theNULL, nhập đơn mới ngay sau commit. Cấp sau paid+bếp nhận; nhân viên Gọi sau bếp xong; trả không tự hoàn tất và hoàn tất không chờ trả. Dock lỗi không chặn bán hàng.
- Loa là ESP32 riêng: SePay User APIv1/account_number/UART JSON revision2; TFT F103C8/ST7789 240×320/UART binaryv1; discovery nonce/type/UID dùng cùng handle, không chọn COM cố định hoặc tắt TFT để nhường cổng. Giữ nguyên phiên tiền/UUID/transaction/boot/SYNC của loa; bỏ phiên dock không có nghĩa bỏ an toàn thanh toán.
- Wi-Fi/Supabase/device Auth của dock cấu hình bằng code local bị ignore, không NVS/web/BLE/Java provisioning. Không nhúng service_role/mật khẩu DB hoặc công khai firmware chứa credentials.

## Thứ tự đọc và giao việc

Đọc15 →01 →06 →07 →09 →10/12, sau đó các phần nghiệp vụ/context liên quan. Đọc14 chỉ để nhận diện mã/hợp đồng lịch sử cần thay và giới hạn proof cũ; không đưa yêu cầu pairing/lease trở lại dưới tên khác. Các quyết định mới của người dùng cao hơn tài liệu cũ.

> Triển khai lại dock theo doc15 đã chốt19/11/2026: giữ pin06, thay đồng bộ Java/ESP32/STM32/hai STM8 tại project hiện có. ESP chỉ bridge Supabase↔UART; STM tự link hai fixed ID, thiếu thẻ2 không chặn thẻ1. Giữ Cấp/Gọi/Dừng và an toàn chống lặp/servo/PD4/30s; không phiên/pair/BIND/globalREADY. Hai bảng simple mới, không phá business/legacy data; viết/test migration local, không apply hosted hoặc nạp board trong quyền code. Không sửa Android/loa/TFT/payment. Xóa caller/state machine cũ thay vì shim; build/narrow tests/UI fixture, báo physical chưa kiểm chứng. Chưa rõ phần cứng/nghiệp vụ ngoài doc15 thì hỏi người dùng.

## Chỉ mục đủ17 file

| File | Vai trò |
|---|---|
| [README.md](README.md) | Chỉ mục và điểm vào hiện hành |
| [POS_FB_System_Context.md](POS_FB_System_Context.md) | Context hệ thống/baseline/giới hạn |
| [01_Huong_Dan_AI_Agent.md](01_Huong_Dan_AI_Agent.md) | Quy tắc agent và bàn giao |
| [02_Tong_Quan_Pham_Vi.md](02_Tong_Quan_Pham_Vi.md) | Bối cảnh và phạm vi |
| [03_Quyet_Dinh_Da_Chot.md](03_Quyet_Dinh_Da_Chot.md) | Quyết định hiện hành |
| [04_Kien_Truc_He_Thong.md](04_Kien_Truc_He_Thong.md) | Kiến trúc và ranh giới trách nhiệm |
| [05_Luong_Nghiep_Vu_Trang_Thai_Don.md](05_Luong_Nghiep_Vu_Trang_Thai_Don.md) | Nghiệp vụ đơn và dock |
| [06_Dock_The_Rung.md](06_Dock_The_Rung.md) | Phần cứng/pin/nguồn chuẩn |
| [07_Giao_Tiep_He_Thong.md](07_Giao_Tiep_He_Thong.md) | Giao tiếp mới dock và các UART không đổi |
| [08_Loa_Chuyen_Khoan.md](08_Loa_Chuyen_Khoan.md) | Loa/thanh toán không trong scope sửa |
| [09_Du_Lieu_Khai_Niem.md](09_Du_Lieu_Khai_Niem.md) | Dữ liệu hiện có và schema đích |
| [10_Diem_Chua_Chot.md](10_Diem_Chua_Chot.md) | Còn phải đo/kiểm chứng, không mở lại lựa chọn đã chốt |
| [11_Dinh_Huong_Viet_Bao_Cao.md](11_Dinh_Huong_Viet_Bao_Cao.md) | Báo cáo theo mức bằng chứng |
| [12_Ke_Hoach_Tich_Hop_Danh_Gia.md](12_Ke_Hoach_Tich_Hop_Danh_Gia.md) | Trình tự triển khai/kiểm thử |
| [13_Quy_Trinh_GitHub_Va_Phien_Ban.md](13_Quy_Trinh_GitHub_Va_Phien_Ban.md) | Git/version/migration an toàn |
| [14_Dac_Ta_Trien_Khai_Dock_STM32_ESP32_Java.md](14_Dac_Ta_Trien_Khai_Dock_STM32_ESP32_Java.md) | **Lịch sử bản cũ**, không nguồn triển khai mới |
| [15_Dac_Ta_Dock_Don_Gian.md](15_Dac_Ta_Dock_Don_Gian.md) | **Hợp đồng đích duy nhất cho AI triển khai lại dock** |

## Bằng chứng không được diễn giải quá mức

- User đã xác nhận chu kỳ POS nhận tiền→Android nhận/xong→Java hoàn tất theo [nhật ký Java§11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận).
- Happy path chuyển khoản SePayv1→loa→Java tự thanh toán→bếp nhận theo [nhật ký§19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026) là proof riêng, không gán mã đơn hoặc hoàn tất cho lượt đó.
- Build/native/SQL/UI của dock cũ và thử thẻ1 ở14 không chứng minh contract15, cả hai board thực, motor/servo/PWM/nguồn hoặc mọi reconnect/reset đã PASS. Không chạy lại tiền thật để xác minh quan sát người dùng.
- Nhãn dùng: Đã chốt, Hiện có trong mã, User-confirmed, Kiểm chứng local, Chưa kiểm chứng, Lịch sử. Không gọi kế hoạch hoặc ACK transport là nghiệm thu phần cứng.

GitHub/source: [TranQuang06/MayPOS](https://github.com/TranQuang06/MayPOS). Public project config không thay Auth/quyền. Không gửi config_local.h/password/key/token vào chat hoặc commit chúng. Không tạo doc thiết kế khác cạnh tranh với15 khi chưa được người dùng chốt.
