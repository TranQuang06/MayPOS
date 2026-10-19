# MayPOS

Hệ thống online cho **một Java POS và một Android bếp**, Supabase là database nghiệp vụ duy nhất. MQTT/dock/thẻ rung và loa chuyển khoản đang hoãn, không phải điều kiện vận hành hai app hiện tại.

## Bắt đầu

- [Tài liệu tổng thể và tiến độ](doc/README.md)
- [Hợp đồng Java POS / Android bếp](MayPos/doc/README.md)
- [Chạy Java POS bằng IntelliJ hoặc launcher](MayPos/java-pos/README.md)
- [Build và chạy Android bếp](MayPos/android-kitchen/README.md)
- [Schema, Auth và triển khai Supabase](MayPos/supabase/README.md)
- [Firmware STM32 hiển thị hóa đơn UART/TFT: cấu hình, giao thức, build/debug và nâng cấp](STM32_HienBill/doc/README.md)
- [Tích hợp Java–UART/TFT, cấu hình COM7](MayPos/doc/09_UART_TFT.md)

Người dùng đã xác nhận một chu kỳ UI bình thường từ thanh toán đến bếp làm xong và POS hoàn tất. [Bằng chứng và giới hạn](MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận); không suy thành mọi ngoại lệ/phần cứng đã nghiệm thu.

## Làm việc với GitHub

Repository: <https://github.com/TranQuang06/MayPOS>. Nhánh tích hợp `main`; công việc tiếp theo dùng nhánh/PR. Gốc Git là thư mục này, chứa cả `doc/` và `MayPos/`.

- [Quy định clone, pull, commit, push, phiên bản và hoàn tác](doc/13_Quy_Trinh_GitHub_Va_Phien_Ban.md)
- [Checklist bàn giao source Java / Android / Supabase](MayPos/doc/08_GitHub_Va_Ban_Giao_Ung_Dung.md)

Chỉ publishable key được lưu trong cấu hình client; không commit mật khẩu, JWT, service-role/secret key, cấu hình SDK máy cá nhân hoặc file build. Push Git không tự áp dụng SQL lên Supabase hoặc cập nhật ứng dụng đã cài.
