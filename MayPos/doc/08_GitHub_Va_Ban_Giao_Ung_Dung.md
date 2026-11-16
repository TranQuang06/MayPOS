# 08. GitHub và bàn giao Java POS / Android bếp

## 1. Một repository cho toàn hệ thống

Repository: <https://github.com/TranQuang06/MayPOS>, remote `origin`, nhánh tích hợp `main`. Gốc chứa `doc/` và `MayPos/`; đường dẫn máy hiện tại là `D:\DoAnCoSo4`. Java/Android có thể mở riêng bằng IDE nhưng mọi lệnh Git nên chạy ở gốc, không tạo repository con.

**Quy định và lệnh chuẩn:** [clone, pull, nhánh, commit, push, PR, tag và revert](../../doc/13_Quy_Trinh_GitHub_Va_Phien_Ban.md). Tài liệu đó là nguồn duy nhất cho quy trình Git chung; file này bổ sung checklist theo module, không đặt quy trình push khác.

## 2. Nội dung cần lưu và không được lưu

| Phần | Lưu trên Git | Không lưu |
|---|---|---|
| Java POS | `src/`, `pom.xml`, launcher scripts, README, public config | `target/`, IDE metadata, logs, mật khẩu/JWT, dữ liệu runtime |
| Android bếp | `app/src/`, Gradle scripts/properties, wrapper scripts + wrapper JAR, README | `local.properties`, `.gradle/`, `.kotlin/`, `.idea/`, `build/`, APK/AAB và khóa ký |
| Supabase | Migrations, smoke scripts, `package.json`/lock, README, `client-config.json` công khai | `node_modules/`, password/Auth token, DB dump, service-role/secret key |
| Tài liệu | `doc/`, `MayPos/doc/` và README các module | Bằng chứng chứa bí mật hoặc dữ liệu xuất hosted chưa được phép công bố |

`.gitignore` không bảo vệ file đã được track từ trước; vẫn phải xem staged diff. Không thay publishable key trong source bằng secret và không đưa password vào cấu hình để người clone “chạy ngay”. Máy khác nhập mật khẩu riêng trong app và tự cấu hình Android SDK local. Với thiết kế loa 04/11, không commit SSID/mật khẩu thực, token SePay, bản dump NVS hoặc log UART có secret; thiết bị được cấu hình riêng qua GUI Java/UART hiện có. NVS trên ESP32 không phải Auth storage của Java.

## 3. Kiểm tra theo loại thay đổi

Chỉ chạy phần liên quan; đây là **lệnh hướng dẫn**, không phải tuyên bố đã chạy trong lần xuất bản GitHub này.

- **Docs-only:** kiểm tra đường dẫn/link/anchor, không mâu thuẫn nguồn và trạng thái nghiệm thu. Không cần chạy Auth, migration, RPC hoặc tạo đơn để xác nhận lại chu kỳ người dùng đã báo thành công.
- **Java:** với JDK21/Maven, chạy `mvn verify` từ `MayPos/java-pos`; nếu không có Maven, launcher build từ gốc: `powershell -NoProfile -ExecutionPolicy Bypass -File .\MayPos\java-pos\run-pos.ps1 -Action build`. Sau đó chạy Launcher và quan sát đúng đường UI vừa đổi; build/unit tests không tự chứng minh UI/Realtime.
- **Android:** với SDK35/JDK17 hoặc21, từ `MayPos/android-kitchen` chạy `.\gradlew.bat :app:assembleDebug`, sau đó cài/mở app để quan sát thay đổi. `testDebugUnitTest` báo NO-SOURCE thì không ghi “unit tests PASS”. APK debug không phải release ký.
- **Supabase:** thay đổi contract phải cập nhật file04, client và README database. Migration đã chạy trên hosted là lịch sử bất biến; tạo migration timestamp mới cho thay đổi mới. Không tự chạy migration, hosted write-smoke hoặc xóa dữ liệu chỉ để đạt checklist Git; cần quyền thực hiện tương ứng. Git push không áp dụng SQL.

Chu kỳ bình thường POS → bếp → POS đã được người dùng xác nhận tại [file05 §11](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không đổi bằng chứng đó thành kết quả test tự động hoặc suy thành reconnect/ngoại lệ/phần cứng đã đạt.

## 4. Checklist commit/PR ứng dụng

1. Pull `main` theo quy trình chung trước khi bắt đầu, làm việc trên nhánh `feature/...`, `fix/...` hoặc `docs/...`.
2. Stage đúng file thay đổi; bao gồm lock/build config nếu dependency thay đổi. Không commit cache/SDK/IDE cùng source.
3. Nếu thay nghiệp vụ/API/trạng thái, cập nhật `MayPos/doc/` và phần liên quan ở `doc/` trong cùng thay đổi; cập nhật README module nếu lệnh chạy/config đổi.
4. Ghi trong mô tả PR: mục tiêu, module, tác động contract/SQL, kiểm chứng thực chạy, phần chưa kiểm chứng và cách hoàn tác. Không lưu password/JWT trong log minh chứng.
5. Push nhánh và mở PR vào `main`. Sau merge, pull lại main trên máy dùng chạy hai app; build/cài lại module thay đổi. Đổi source/public config không tự cập nhật ứng dụng đang chạy hoặc APK đã cài.
6. Chỉ tạo tag khi chủ dự án chốt mốc. Ghi commit/tag đi cùng bằng chứng để không nhầm kết quả của bản cũ với source mới; không tự đổi tên version app/SDK hoặc tạo bản release vì vừa push thành công.

## 5. Ranh giới bàn giao hiện tại

GitHub quản lý mã nguồn và tài liệu, không phải database thứ hai hoặc kênh gửi lệnh thiết bị. Hệ thống vẫn online một Java POS + một Android bếp, Supabase-only; UART/TFT theo [file09](09_UART_TFT.md), MQTT/dock/RF/thẻ hoãn. Thiết kế 04/11 đã chốt Java chọn tiền mặt xác nhận thủ công hoặc chuyển khoản tự RPC sau giao dịch SePay hợp lệ từ ESP32 qua USB–UART riêng; **đã hiện thực trong mã Java và firmware ESP32; kiểm chứng theo [file05 §16](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#16-triển-khai-java-và-esp32-ngày-04112026), chưa kiểm chứng phần cứng/SePay live**. Loa dùng MAX98357A/I2S, không TFT/QR khối loa, không chiếm COM7 của TFT; cấu hình Wi-Fi qua Java/UART, lưu NVS ESP32. Chuẩn tại [root08](../../doc/08_Loa_Chuyen_Khoan.md), [root07](../../doc/07_Giao_Tiep_He_Thong.md); bàn giao tài liệu không chứng minh chức năng đã chạy. Không commit build output firmware; lưu source, cấu hình mẫu không secret, linker/build scripts và tài liệu. Push không auto-deploy SQL. Đợt này chỉ cập nhật `MayPos/doc/`, không sửa source/SQL hoặc chạy các lệnh nghiệm thu hướng dẫn ở trên.

[Chỉ mục ứng dụng](README.md) · [Quy trình GitHub chung](../../doc/13_Quy_Trinh_GitHub_Va_Phien_Ban.md)
