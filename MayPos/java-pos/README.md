# May POS — JavaFX / Supabase

Ứng dụng quầy cho **một POS và một máy Android bếp**, online. Supabase là database duy nhất; Java đọc REST, ghi RPC và theo dõi `tien_trinh_bep` bằng Postgres Changes. Không có JDBC, MySQL, SQLite, HTTP server nội bộ, MQTT/dock hoặc thẻ giả.

## Chạy bằng IntelliJ IDEA

Mở project `MayPos/java-pos` hoặc import `pom.xml`, chọn **Project SDK JDK21**, Reload Maven khi thư viện chưa nạp. Run `main()` tại `src/main/java/vn/pos/Launcher.java`:

- Main class: `vn.pos.Launcher`.
- Working directory: `D:\DoAnCoSo4\MayPos\java-pos`.
- Program arguments: để trống để mở POS; `--check-config` chỉ kiểm tra cấu hình/kết nối rồi thoát.

Không cần script PowerShell hoặc JavaFX SDK riêng khi đã chạy trong IDE với dependency Maven. Người dùng đã chạy ứng dụng từ IntelliJ và xác nhận tạo đơn thành công; tiến độ cụ thể ở phần bằng chứng bên dưới.

## Khởi chạy trên Windows

Cần **JDK 21** có `java` và `javac` trong PATH, internet. Từ thư mục `D:\DoAnCoSo4\MayPos`:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\java-pos\run-pos.ps1
```

Hoặc double-click `java-pos\run-pos.cmd`. Launcher tải Maven **3.9.9** từ Maven Central vào `%LOCALAPPDATA%\MayPos\tools` khi chưa có, kiểm tra SHA512; lần đầu Maven tải thư viện. `ExecutionPolicy Bypass` chỉ áp dụng tiến trình này, không đổi chính sách máy.

Build/kiểm tra cấu hình:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\java-pos\run-pos.ps1 -Action build
powershell -NoProfile -ExecutionPolicy Bypass -File .\java-pos\run-pos.ps1 -Action check
```

Nếu đã cài Maven, từ `java-pos/`: `mvn verify`, `mvn javafx:run`. JDK21 / JavaFX21.0.7 / Jackson2.18.3; phiên bản plugin pin trong `pom.xml`. Đây là source app chạy qua Maven, **không phải installer có JRE đóng gói**.

## Cấu hình / tài khoản

App tìm `supabase/client-config.json` bên cạnh `java-pos/`; có bản dự phòng public trong resource. Có thể chỉ định file bằng `-Dpos.config=...` cho JVM, hoặc environment `POS_SUPABASE_URL`, `POS_SUPABASE_KEY`, `POS_DATA_DIR`. URL phải HTTPS gốc; key phải `sb_publishable_...`, **không dùng secret/service_role hoặc mật khẩu database**.

**Đã có API key Supabase:** trường `publishableKey` trong `../supabase/client-config.json`; bản dự phòng ở `src/main/resources/public-config.json`, cùng project `lotjzhpkjjegffhrqvbw`. Request API gửi `apikey` là public key và `Authorization: Bearer <access_token>` là JWT sau đăng nhập. Public key không thay mật khẩu, không tự cấp quyền admin. Java không mở API server riêng nên không có một “Java server API key” khác cần tạo.

- Thu ngân: `thungan@gmail.com` (`pos`).
- Quản trị menu: `quantri@gmail.com` (`admin`), đăng nhập lại trong app.
- Bếp: `bep@gmail.com` (`kitchen`), dùng trên Android, không phải tài khoản quầy.

Nhập mật khẩu riêng trong ô Password của ứng dụng. Không ghi mật khẩu vào chat, JSON, source hoặc dòng lệnh. Token/refresh token chỉ ở RAM; quyền thật do RLS/RPC và `private.app_roles` kiểm tra, không do giao diện tự cấp.

Schema và ba tài khoản đã được người dùng setup theo [database README](../supabase/README.md). Không chạy lại migration để mở app. Nếu menu đang trống, đăng nhập quản trị để tạo danh mục và món thật; món smoke trước đây đã ẩn.

## Luồng sử dụng

1. Đăng nhập thu ngân, tải menu. Chọn danh mục/tìm món, bấm ô món để thêm; cùng mã món gộp dòng. Tăng/giảm/xóa, ghi chú chung cho bếp.
2. Xác nhận thanh toán sau khi thu ngân đã nhận tiền. Java gửi snapshot tên/giá/lượng đang hiển thị; Supabase tính tổng và lưu đơn nguyên tử, `ma_the=null`.
3. Khi server trả mã đơn, bill đã khóa. Chọn **Đơn mới** để bán tiếp, không chờ bếp nhận.
4. **Đơn đang phục vụ** theo dõi nhận/xong ở bếp; có nút tải lại khi Realtime ngắt. Bếp xong thì thu ngân giao món và bấm hoàn tất; backend không cho hoàn tất trước bếp xong.
5. **Lịch sử** lọc ngày tạo theo `Asia/Ho_Chi_Minh`, tìm mã đơn, phân trang và xem snapshot/tiến trình; không sửa đơn hay tổng doanh thu.
6. **Quản trị menu** đăng nhập admin riêng, tạo/sửa danh mục, tạo/sửa/ẩn/hiện món. Thoát admin không làm mất bill nháp hoặc phiên thu ngân. Thay giá menu không đổi snapshot đã có trong bill.

## Ngoại lệ cần giữ

- Request pending khóa thao tác liên quan, không chặn JavaFX thread.
- **Thanh toán timeout/mất phản hồi:** giữ nguyên UUID và snapshot; chỉ thử lại cùng xác nhận. Không sửa bill, tạo UUID mới hoặc bán lại chính đơn đó. Không thoát/restart khi đang chưa rõ kết quả; UUID nháp ở RAM, không có offline queue/recovery sau restart.
- RPC từ chối rõ ràng: hiển thị lỗi, cho sửa đúng dữ liệu khi biết chưa commit. Không tự tuyên bố đã thanh toán/giao món.
- Realtime mất không đồng nghĩa REST mất. App hiển thị trạng thái live riêng, reconnect + đọc lại snapshot và cho tải lại thủ công. Event chỉ báo có thay đổi, không trực tiếp sửa trạng thái bill từ payload.
- Danh mục mới không có UUID chống trùng: khi mất phản hồi, đọc lại trước khi tạo lần nữa; không tự retry create.
- Đơn đã commit có thể đọc lại sau đăng nhập/restart; nháp chưa thanh toán không được lưu.

## Màn hình hóa đơn UART / TFT

Tích hợp: [09_UART_TFT.md](../doc/09_UART_TFT.md);
hợp đồng chuẩn: [UART v1](../../STM32_HienBill/doc/02_Giao_Thuc_UART.md).
Cổng mặc định **COM7**, UART **115200/8N1**, không flow control.
Đổi cổng bằng **VM option** `-Dpos.serial.port=COM7` trong IntelliJ (không phải program argument).
Nhãn UART riêng phân biệt mở cổng/chờ ACK/đã ACK/lỗi; không giả báo kết nối thành công.
ACK chỉ xác nhận firmware đã ghi SPI, không chứng minh hình ảnh TFT hoặc xác nhận tiền.

TFT chỉ nhận giỏ hiện tại: DRAFT đang chọn món, PENDING đang xác nhận,
UNKNOWN chưa rõ thanh toán, PAID mã/tổng server và đã thanh toán.
Đơn mới/bỏ nháp/đăng xuất đưa về chờ; xem lịch sử/quản trị hoặc event bếp không ghi đè bill.
Lỗi UART không khóa bán hàng, không thay UUID hay semantics Supabase/bếp.
Worker nền gửi snapshot mới nhất, một frame chờ ACK; tự nối lại, heartbeat 2 giây,
đổi trang 4 giây, NFC/20 ký tự mỗi dòng/10 dòng mỗi trang, giữ đủ món và ghi chú.
UART chỉ gửi số lượng/tên món và ghi chú; không gửi dòng Giá/Tiền từng món. Tổng tiền giữ ở footer của [UI TFT sáng](../../STM32_HienBill/doc/06_Thiet_Ke_UI.md). Sau cập nhật source, đóng/mở lại Java POS để nạp projection mới; ứng dụng đang chạy không tự hot-reload.
Đóng app giải phóng cổng. Không chạy smoke và POS cùng lúc vì cổng chỉ có một owner.

**Kiểm chứng 19/10/2026:** `mvn verify` đạt 21 tests; SerialSmoke nhận ACK thực trên COM7 cho các trạng thái và trang bill; JavaFX thật + COM7 đạt 19 kiểm tra với dữ liệu RAM, không ghi cloud. Chưa nghiệm thu ngoại quan TFT vật lý.
Chi tiết lệnh/kết quả và giới hạn ở [nhật ký STM32](../../STM32_HienBill/doc/05_Kiem_Chung.md).

Smoke thật, độc lập cloud (PowerShell, từ `java-pos/`, sau build):

```powershell
mvn dependency:build-classpath "-Dmdep.outputFile=target/runtime-classpath.txt" "-DincludeScope=runtime"
$cp = "target/classes;" + (Get-Content target/runtime-classpath.txt -Raw).Trim()
java "-Dpos.serial.port=COM7" -cp $cp vn.pos.serial.SerialSmoke
```

`SerialSmoke [holdSeconds]` mặc định giữ mỗi trạng thái 2 giây (0..60).
Nó dùng chính transport/projection production và Cart RAM để gửi chờ, draft nhiều trang,
pending, unknown, paid, Đơn mới; chỉ báo PASS sau ACK đúng SCREEN từng trạng thái/trang.
Thiếu ACK/NACK gây exit lỗi; không nạp cấu hình cloud, không đăng nhập, không tạo đơn hosted.
API tích hợp/harness: `BillProjection.from(Cart)`, `Snapshot.screen(index)`,
`SerialDisplay.submit(snapshot)`, `status()`/callback `Status` có SCREEN tương ứng,
`close()` không chặn FX và `awaitClosed(ms)` chỉ dùng ở thread CLI/harness.

## Ảnh món

Chọn ảnh trong quản trị; app sao chép vào thư mục riêng `%USERPROFILE%\.maypos\images`, chỉ lưu tham chiếu tương đối `images/...` vào `mon.anh`. Không sửa/di chuyển ảnh gốc, không tải ảnh bằng service key, không cần Supabase Storage. Android bếp không cần ảnh. Nếu chuyển máy POS, sao chép thư mục `.maypos` hoặc chọn lại ảnh; database không tự đồng bộ file ảnh cục bộ.

## Mã nguồn

- `vn.pos.Config`: public config và thư mục dữ liệu.
- `vn.pos.api`: Auth/refresh, REST/RPC và WebSocket Realtime.
- `vn.pos.core.Domain`: model dữ liệu tiền dùng `BigDecimal`.
- `vn.pos.ui`: JavaFX views và vòng đời bill nháp/thanh toán.
- `vn.pos.Launcher`: entry point Java thuần; `--check-config` kiểm tra Auth health bằng public key, không khởi tạo JavaFX. `vn.pos.App` quản lý vòng đời cửa sổ ứng dụng.

Bằng chứng API hosted người dùng cung cấp trước đây: **17 read-only và 25 workflow checks PASS**. Ảnh Java trước đó xác nhận `DH20261015-0002` (7 × Mì tôm, 70.000đ) tạo/hiển thị thành công, chờ bếp nhận và Hoàn tất khóa; đây là ảnh lịch sử, không phải trạng thái cuối của chu kỳ mới.

**Sửa lỗi Realtime HTTP401:** probe POS thật tái hiện handshake bị từ chối khi đặt JWT ở HTTP Authorization. Đã bỏ Bearer ở upgrade, giữ JWT trong phx_join/access_token; REST không đổi. `mvn verify` **11 tests PASS** và hosted POS authenticated join/snapshot signal sau sửa PASS; [nhật ký mục08](../doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#8-sửa-lỗi-realtime-và-nhãn-thanh-toán). UI hiển thị HTTP status/tên exception an toàn, không lộ JWT; nhãn nút PAID đã sửa thành “Đã thanh toán”. Android đã triển khai; chỉ phần cứng còn hoãn.

**Nghiệm thu mới từ người dùng:** một chu kỳ **xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp Làm xong → Java “Đã giao món, hoàn tất”** đã chạy thành công. Ghi nhận kiểm thử thủ công luồng bình thường trên hai ứng dụng; không chạy lại để xác nhận hoặc gán mã đơn/thời gian chưa được cung cấp. Phạm vi và các mục còn lại ở [nhật ký mục11](../doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Reconnect/lỗi mạng, nhấn lặp, admin/lịch sử, giữ draft, raw event tracing và phần cứng không tự được nghiệm thu từ chu kỳ này.

## Giao diện quầy bán hàng

Theme thống nhất **sáng / xanh ngọc**, Segoe UI, nút thao tác chính tối thiểu 44px.
Ứng dụng mở ở chế độ **cửa sổ phóng to tối đa (maximized), không fullscreen**:
giữ thanh tiêu đề Windows, nút thu nhỏ/phóng to/đóng và chừa taskbar theo Windows.
Có thể khôi phục/kéo đổi kích thước; kích thước ban đầu khi khôi phục bằng 90%
vùng làm việc màn hình. Chuyển màn hình trong app giữ nguyên kích thước/chế độ cửa sổ.
Nút đóng Windows và **Thoát ứng dụng** vẫn cảnh báo bỏ nháp, chặn thoát khi thanh toán chưa rõ kết quả.
Điều hướng trái 192px; danh mục một hàng cuộn ngang, tên dài giới hạn 220px
và có tooltip. Card món cao 284px, ảnh 132px, tên 18px/tối đa hai dòng.
Phiếu tính tiền 400px bên phải cuộn dòng độc lập, giữ tổng/thanh toán trong vùng nhìn.
Đơn phục vụ, lịch sử và quản trị dùng chung khung; quản trị không mở Stage riêng,
phiên Auth vẫn tách biệt và tự kết thúc khi rời module, không làm mất nháp POS.
Card **Đơn đang phục vụ** cùng chiều rộng theo số cột khả dụng; vùng món/ghi chú
cố định cao **72px logical**, hiển thị ba dòng tiêu chuẩn **tính cả “Không có ghi chú”**.
Card thu gọn còn khoảng 277px ở font hiện tại; mã đơn/trạng thái/tổng ở đầu,
thời gian bếp và nút hoàn tất ở chân. Nội dung dài cuộn riêng, không kéo dài card.
Tên món dài vẫn xuống dòng và chiếm số dòng tương ứng trong vùng cuộn.

Thiết kế tham khảo Square, Toast, Shopify; nguồn, palette, quyết định và ảnh ở
[tài liệu UI §8](../doc/03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#8-đề-xuất-giao-diện-maypos--quầy-bán-hàng-sáng-xanh-ngọc).
Không coi những nguồn này là bằng chứng xếp hạng “top trending”.

Kiểm chứng bản cửa sổ hiện tại: `run-pos.ps1 -Action build` thành công, **11 tests PASS**.
Smoke JavaFX thật xác nhận cửa sổ hiện/phóng to, không fullscreen, có viền Windows,
cho resize/thu nhỏ và giữ Scene/kích thước/chế độ khi dựng lại màn đăng nhập.
Smoke card với fixture RAM: **16 checks PASS**, gồm bill 30 dòng/ghi chú dài,
chiều cao cố định và nút chân card thẳng hàng, cuộn tới cuối ghi chú, cuộn chuột
trong bill không kéo bảng đơn khi nội dung còn cuộn được, trạng thái khóa/mở
nút hoàn tất và bố cục 3 cột/2 cột. Đã xem ảnh render ở cả hai kích thước.
Không đăng nhập hoặc ghi hosted; harness tạm được dọn.
Điều chỉnh còn ba dòng: smoke JavaFX thật xác nhận hai món + “Không có ghi chú”
hiện đủ, dòng thứ tư ngoài viewport, cuộn bill dài tới ghi chú cuối và hai card
cùng chiều cao 277px (viewport 72px). Build và **11 tests PASS**; đã xem ảnh render.

Kiểm chứng bản toàn màn hình trước đây (không còn là chế độ hiện tại): build thành công, **11 tests PASS**;
smoke JavaFX thật với fixture RAM **42 assertions PASS**, scene phủ toàn màn hình
1536×864 logical pixels trên máy kiểm tra. Đã thử Esc, chuyển mọi module, lọc danh mục
dài, tìm món quản trị, giữ nháp, khóa/hiện thử lại thanh toán và nút Thoát ứng dụng.
Không đăng nhập/ghi hosted; không thay thế bằng chứng nghiệp vụ POS–bếp đã được
người dùng xác nhận. Harness tạm đã dọn, không có chế độ demo/bỏ qua đăng nhập trong app.
[Ảnh bán hàng toàn màn hình](../doc/images/java-pos-ui/sales-fullscreen.png),
[đơn phục vụ](../doc/images/java-pos-ui/orders-fullscreen.png),
[lịch sử](../doc/images/java-pos-ui/history-fullscreen.png) và
[quản trị](../doc/images/java-pos-ui/admin-menu-fullscreen.png) dùng dữ liệu cục bộ.
