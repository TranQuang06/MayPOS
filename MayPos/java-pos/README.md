# MyPos — Thu ngân (JavaFX / Supabase)

Ứng dụng quầy cho **một POS và một máy Android bếp**, online. Supabase là database duy nhất; Java đọc REST, ghi RPC và theo dõi `tien_trinh_bep` bằng Postgres Changes. Không có JDBC, MySQL, SQLite, HTTP server nội bộ, MQTT hoặc thẻ giả. Dock dùng cầu nối Supabase riêng, không USB.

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
2. Chọn **Tiền mặt** hoặc **Chuyển khoản tự động**. Tiền mặt giữ nút xác nhận và hộp thoại thu ngân đã nhận đủ tiền. Chuyển khoản dùng **Mở phiên chờ chuyển khoản**, chỉ yêu cầu khách chuyển sau khi app báo đang chờ; một giao dịch SePay mới đúng tài khoản/phiên có số tiền >= tổng bill sẽ tự gọi RPC, không có nút xác nhận tiền thủ công.
3. Khi server trả mã đơn, bill đã khóa. Chọn **Đơn mới** để bán tiếp, không chờ bếp nhận.
4. **Đơn đang phục vụ** theo dõi nhận/xong ở bếp; có nút tải lại khi Realtime ngắt. Bếp xong thì thu ngân giao món và bấm hoàn tất; backend không cho hoàn tất trước bếp xong.
5. **Lịch sử** lọc ngày tạo theo `Asia/Ho_Chi_Minh`, tìm mã đơn, phân trang và xem snapshot/tiến trình; không sửa đơn hay tổng doanh thu.
6. **Quản trị menu** đăng nhập admin riêng, tạo/sửa danh mục, tạo/sửa/ẩn/hiện món. Thoát admin không làm mất bill nháp hoặc phiên thu ngân. Thay giá menu không đổi snapshot đã có trong bill.

### Cấu hình loa chuyển khoản ESP32

1. Nạp firmware theo [hướng dẫn ESP32](../../ESP32_LoaThongBao/README.md), nối USB–UART vào máy tính. Không mở Serial Monitor cùng lúc với POS.
2. Chọn **Cấu hình loa chuyển khoản** ở màn đăng nhập hoặc **Cấu hình loa** trong quầy. Java tự nhận diện cả ESP32 loa và STM32 TFT trên các USB–UART, không chọn COM. Kiểm tra UID/COM hiện trên cửa sổ và chờ STATUS; nhận diện đúng phần cứng chưa có nghĩa Wi-Fi/API sẵn sàng.
3. Nhập SSID/mật khẩu, bấm **Gửi và lưu Wi-Fi trên ESP32**, chờ phản hồi lưu trước gửi lệnh khác. ESP32 lưu NVS, tự kết nối Wi-Fi/NTP.
4. Nhập **SePay User API token v1** và **account_number = số tài khoản ngân hàng nhận tiền**, giữ số 0 đầu. Không nhập UUID hoặc ID nội bộ. Cutover dùng UART revision 2, phải nạp firmware và mở Java mới cùng nhau; cấu hình v2 cũ không tự chuyển đổi. ESP32 đối chiếu account_number của lịch sử trước API ready; empty → API_ACCOUNT_UNVERIFIED, không chuyển tiền chỉ để vượt chặn. Token/password chỉ nhập tại máy, xóa khỏi form sau gửi, không vào Java/database/repo/log.
5. Theo dõi riêng UART/Wi-Fi/API/audio. Nhận tiền chuyển khoản cần UART/Wi-Fi/API sẵn sàng; lỗi audio không thay kết quả giao dịch. Tiền mặt không cần loa. Rút/cắm lại có thể đổi COM; Java tìm lại theo UID, cấu hình Wi-Fi/SePay vẫn ở ESP32.

Chỉ một bill chờ, nội dung/tổng/UUID khóa trước mở phiên. Không cộng dồn nhiều khoản nhỏ, không dùng tiền dư cho bill sau hoặc tự hoàn. Không yêu cầu mã bill trong chuyển khoản; người dùng chấp nhận rủi ro khoản tiền người khác đủ lớn bị ghép nhầm. Sau nhận tiền kể cả chưa đủ thì không bỏ bill/đổi tiền mặt; trước nhận tiền, hai nút đóng phiên phải nhận kết quả đối chiếu rõ mới cho bỏ nháp/đổi phương thức.

Mất UART/Wi-Fi giữ phiên; Đối chiếu cùng phiên đọc bù baseline ID khi boot/session còn nguyên. Restart/mất RAM chặn auto, không có override giả nhận tiền. RPC chưa rõ chỉ retry cùng UUID/snapshot/transaction, không thu lại; chỉ receipt thành công mới PAID. V1 dùng **ID số mới sau baseline**, không bank-date gate theo lựa chọn người dùng: khoản cũ được SePay đồng bộ trễ thành ID mới có thể bị ghép nhầm. [Root08](../../doc/08_Loa_Chuyen_Khoan.md)/[wire revision 2](../../doc/07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1). Khoản đã chuyển ở phiên cũ phải đối chiếu riêng, không mang sang bill mới để thử.

Kết quả cutover tại [nhật ký §19](../doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026): **22 tests Java PASS**, board v1/API/audio/UART thật hoạt động; người dùng xác nhận một khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn. Chưa có mã đơn/số tiền cho lượt mới, không suy từ khoản cũ. ACK COMMITTED recovery/no-sum/unknown giữ nguyên; chưa đủ proof mọi reconnect/restart/burst/quota hoặc độ trễ.

Test_LoaESP32 là bản độc lập User API v1, không giao thức POS. Bản tích hợp **ESP32_LoaThongBao cũng dùng v1 nhưng có UART revision 2/session/ACK/Java**, giữ DIN25/BCLK26/LRCLK27/UART0. TEST_AUDIO không tạo giao dịch/bill; không lấy audio/API-ready làm proof auto RPC.

### Tự nhận diện UART — TFT và loa đều bật

Một `UartDiscovery` duy nhất liệt kê/mở cổng ở **115200/8N1**, không flow control. Nó gửi `POS_IDENTIFY <nonce>` (32 hex thường, nonce mới mỗi lần thử) và chỉ cấp handle đã mở cho đúng consumer sau phản hồi `POS_DEVICE 1 <nonce> <type> <device_id> <wire>` chính xác, tối đa 128 byte gồm LF. Loa là `ESP32_SPEAKER`/wire 2/UID 12 hex HOA; TFT là `STM32_TFT`/wire 1/UID 24 hex HOA. Discovery không thay `boot_id` hoặc phiên thanh toán. Đây là nhận diện định tuyến vật lý, **không phải xác thực mật mã**.

Không gửi HELLO/JSON/cấu hình hoặc SCREEN tới thiết bị chưa nhận diện. Cổng bận/không hỗ trợ/nonce cũ/nhiễu bị đóng, đọc và thử lại có giới hạn; hai thiết bị cùng vai trò khi chưa chọn khiến vai trò đó bị chặn thay vì chọn ngẫu nhiên. Không fallback firmware cũ, không dựa vào mô tả USB, không chọn cổng bằng tay hay chế độ tắt riêng TFT. Nhãn của cả hai thiết bị hiển thị trạng thái, COM thực và UID. Nút **Tìm lại thiết bị tự động** chỉ tìm cổng chưa sở hữu, không ngắt/probe lại handle đang dùng hoặc ép đổi loa trong phiên.

Trong phiên đang hoạt động/chưa đối chiếu xong, UID loa bị ghim: loa khác dù dùng lại COM cũ cũng không nhận lệnh/secret/ACK. Cùng UID trên COM mới vẫn phải qua kiểm tra boot/phiên và SYNC của coordinator; boot đổi vẫn fail-closed. Lệnh cấu hình đang chờ không chuyển sang UID khác, và form chỉ tự nhắm loa đã nhận diện + STATUS thật, không nhắm TFT. Tiền mặt, UUID/reservation, RPC chưa rõ và ACK COMMITTED giữ quy tắc cũ.

Ứng dụng đặt DTR/RTS ở mức deassert trước mở và không flush dữ liệu phiên. OS/USB–UART vẫn có thể reset board khi mở cổng; không bảo đảm “không reset”. Không mở monitor/POS/smoke đồng thời. Trước thử phần cứng/flash, phải xác nhận không còn khoản đã trả, phiên chờ hoặc khoản chưa đối chiếu.

Cutover này cần firmware hỗ trợ discovery ở cả hai board. Test mô phỏng byte transport không thay nghiệm thu cắm/rút COM thật, reset, hình ảnh TFT, audio hoặc giao dịch thực; các kết quả lịch sử không phải proof của discovery mới.

Nếu app hoặc ESP32 đã restart sau khi chuyển tiền, không mở bill mới để tự ghép giao dịch cũ và không yêu cầu chuyển thêm. Phiên cũ ở RAM có thể mất; phải đối chiếu ngân hàng và đơn đã lưu trước. Firmware hiện kiểm tra boot owner ngay cả với STATUS/HELLO: không dùng UUID chẩn đoán mới để hỏi một phiên đang hoạt động.


## Ngoại lệ cần giữ

- Request pending khóa thao tác liên quan, không chặn JavaFX thread.
- **Thanh toán timeout/mất phản hồi:** giữ nguyên UUID và snapshot; chỉ thử lại cùng xác nhận. Không sửa bill, tạo UUID mới hoặc bán lại chính đơn đó. Không thoát/restart khi đang chưa rõ kết quả; UUID nháp ở RAM, không có offline queue/recovery sau restart.
- RPC tiền mặt bị từ chối rõ ràng trước commit có thể trở về nháp. Riêng chuyển khoản đã nhận tiền luôn giữ UUID/snapshot/giao dịch khóa ngay cả khi RPC từ chối; không giải phóng khoản tiền hoặc cho sửa bill để thu lại lần nữa.
- Realtime mất không đồng nghĩa REST mất. App hiển thị trạng thái live riêng, reconnect + đọc lại snapshot và cho tải lại thủ công. Event chỉ báo có thay đổi, không trực tiếp sửa trạng thái bill từ payload.
- Danh mục mới không có UUID chống trùng: khi mất phản hồi, đọc lại trước khi tạo lần nữa; không tự retry create.
- Đơn đã commit có thể đọc lại sau đăng nhập/restart; nháp chưa thanh toán không được lưu.

## Màn hình hóa đơn UART / TFT

Tích hợp: [09_UART_TFT.md](../doc/09_UART_TFT.md); source hiện hành là
[STM32F103_HienBill_v3](../../STM32_HienBill/STM32F103_HienBill_v3/README.md), **F103C8/ST7789 240×320**, không phải nhánh F411 cũ.
UART **115200/8N1**, không flow control; `UartDiscovery` tự tìm đúng UID/wire 1, giữ nguyên handle sang `SerialDisplay`.
Nhãn UART riêng phân biệt nhận diện/chờ ACK/đã ACK/lỗi; không giả báo kết nối thành công.
ACK chỉ xác nhận firmware đã ghi SPI, không chứng minh hình ảnh TFT hoặc xác nhận tiền.

TFT chỉ nhận giỏ hiện tại: DRAFT đang chọn món, PENDING đang xác nhận,
UNKNOWN chưa rõ thanh toán, PAID mã/tổng server và đã thanh toán.
Đơn mới/bỏ nháp/đăng xuất đưa về chờ; xem lịch sử/quản trị hoặc event bếp không ghi đè bill.
Lỗi **UART TFT** không khóa bán hàng, không thay UUID hay semantics Supabase/bếp. Đây không phải UART loa: thiếu dữ liệu loa hợp lệ thì không tự thanh toán chuyển khoản.
Worker nền gửi snapshot mới nhất, một frame chờ ACK; tự nối lại, heartbeat 2 giây,
đổi trang4 giây, NFC/**28 code point mỗi dòng/10 dòng mỗi trang** cho màn dọc cao320/rộng240, giữ đủ tên món/ghi chú. Đã đồng bộ parser TFT nhận28; phải nạp firmware TFT mới và mở lại Java mới, không chỉ đổi geometry hoặc restart Java cũ. Không đổi font/lề/rotation, framing/CRC hoặc ESP32.
UART chỉ gửi số lượng/tên món và ghi chú, không dòng Giá/Tiền từng món; tổng giữ ở footer [TFT F103 v3/ST7789 240×320](../../STM32_HienBill/STM32F103_HienBill_v3/README.md). Đóng/mở Java để nạp source/projection mới, không hot-reload app đang chạy. Không dùng thiết kế172×320/F411 cũ để nạp firmware v3.
Đóng app giải phóng cổng. Không chạy smoke và POS cùng lúc vì cổng chỉ có một owner.

**Bằng chứng lịch sử 19/10/2026:** 21 tests và smoke TFT trước đây thuộc nhánh tích hợp cũ; không dùng làm nghiệm thu discovery hoặc firmware F103 hiện tại. Chưa nghiệm thu ngoại quan TFT vật lý cho cutover này.

Smoke UART thật, độc lập cloud (**chỉ chạy sau xác nhận an toàn phần cứng**, từ `java-pos/`, sau build):

```powershell
mvn dependency:build-classpath "-Dmdep.outputFile=target/runtime-classpath.txt" "-DincludeScope=runtime"
$cp = "target/classes;" + (Get-Content target/runtime-classpath.txt -Raw).Trim()
java -cp $cp vn.pos.serial.SerialSmoke
```

`SerialSmoke [holdSeconds]` mặc định giữ mỗi trạng thái 2 giây (0..60).
Nó dùng chính transport/projection production và Cart RAM để gửi chờ, draft nhiều trang,
pending, unknown, paid, Đơn mới; chỉ báo PASS sau ACK đúng SCREEN từng trạng thái/trang.
Thiếu ACK/NACK gây exit lỗi; không nạp cấu hình cloud, không đăng nhập, không tạo đơn hosted.
API tích hợp/harness: `BillProjection.from(Cart)`, `Snapshot.screen(index)`,
`UartDiscovery(Backend, Consumer<Status>)`, `start()`, `status(Role)`, `rescan()`, `close()`/`awaitClosed(ms)`;
`Backend` chỉ cung cấp `List<String> ports()` và `SpeakerService.Transport create(String port)`.
`SpeakerService(discovery, listener)` và `SerialDisplay(discovery, listener)` dùng chung discovery; không có constructor tự mở COM.
`SerialDisplay.submit(snapshot)`, `status()`/callback `Status` có SCREEN, COM và UID; `SpeakerService.port()`, `deviceId()`, `ready()` chỉ là kết quả nhận diện, không phải cấu hình thủ công.
`close()` không chặn FX và `awaitClosed(ms)` chỉ dùng ở thread CLI/harness.

### Kiểm tra Java an toàn, không dùng COM thật / hosted API

Các test `SerialPortOwnershipTest` chạy discovery, hai protocol consumer và coordinator với đồng hồ/byte transport xác định: nonce cũ/sai wire/sai UID, nhiễu/quá dài/cancel/cổng bận, ambiguity, không double-owner, reconnect cùng UID sang COM mới + SYNC, đổi boot fail-closed và không rò cấu hình sang loa khác. Không kiểm tra text/wiring thay cho hành vi.

Ngày11/11 đã chạy hẹp `mvn --batch-mode -Dtest=SerialPortOwnershipTest,SpeakerProtocolTest,PaymentCoordinatorTest,UartProtocolTest,BillProjectionTest test`: **41 tests PASS**, 0 failure/error/skipped, không full-suite verify. Đã smoke JavaFX thật với hai role mô phỏng, form không chọn COM, provisioning/secret clearing và tự đổi COM7/COM12→COM19/COM7, max1 owner, không tiền/COM thật/hosted; đã xem ảnh. Chi tiết [§20](../doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#20-tự-nhận-dạng-uart-java-esp32-và-tft-f103-ngày-11112026). Các lệnh dưới là cách chạy lại cho người tích hợp, không tuyên bố đã chạy full verify:

```powershell
mvn --batch-mode verify
mvn --batch-mode dependency:build-classpath "-Dmdep.outputFile=target/runtime-classpath.txt" "-DincludeScope=runtime"
$cp = "target/classes;target/test-classes;" + (Get-Content target/runtime-classpath.txt -Raw).Trim()
```

Smoke GUI thật có thể dùng class tạm bên ngoài repo, package `vn.pos.serial`, với fixture test `SimulatedPorts` (không có fallback mô phỏng trong production):

```java
package vn.pos.serial;
public final class UartUiSmoke {
    public static void main(String[] args) { javafx.application.Application.launch(Window.class, args); }
    public static final class Window extends javafx.application.Application {
        private vn.pos.ui.PosWindow window;
        @Override public void start(javafx.stage.Stage stage) {
            var ports = new SimulatedPorts();
            ports.add("SIM-TFT", UartDiscovery.Role.TFT, SimulatedPorts.TFT_ID);
            ports.add("SIM-SPEAKER", UartDiscovery.Role.SPEAKER, SimulatedPorts.SPEAKER_ID);
            var config = new vn.pos.Config(java.net.URI.create("https://127.0.0.1:1"),
                    "sb_publishable_uart_smoke", "pos@local.invalid", "admin@local.invalid",
                    java.nio.file.Path.of(System.getProperty("java.io.tmpdir"), "maypos-uart-ui"));
            window = new vn.pos.ui.PosWindow(stage, config, ports);
            window.show();
        }
        @Override public void stop() { if (window != null) window.close(); }
    }
}
```

Lưu snippet ở `$env:TEMP\\UartUiSmoke.java`, rồi `javac -encoding UTF-8 -cp $cp -d $env:TEMP "$env:TEMP\\UartUiSmoke.java"` và `java -cp "$cp;$env:TEMP" vn.pos.serial.UartUiSmoke`.
Cửa sổ thật phải hiện cả COM/UID mô phỏng, TFT nhận ACK, loa STATUS; mở form loa, thử cấu hình **giá trị fixture**, xem phản hồi lưu. Không đăng nhập tài khoản thật; URL loopback/port đóng khiến GUI không thể ghi hosted ngay cả bấm nhầm đăng nhập. `PosWindow(Stage, Config, UartDiscovery.Backend)` là seam duy nhất cần để thay fixture; không mở native COM khi đã truyền backend. Smoke này không chứng minh thiết bị vật lý, thanh toán thật hoặc hosted RPC.

## Ảnh món

Chọn ảnh trong quản trị; app sao chép vào thư mục riêng `%USERPROFILE%\.maypos\images`, chỉ lưu tham chiếu tương đối `images/...` vào `mon.anh`. Không sửa/di chuyển ảnh gốc, không tải ảnh bằng service key, không cần Supabase Storage. Android bếp không cần ảnh. Nếu chuyển máy POS, sao chép thư mục `.maypos` hoặc chọn lại ảnh; database không tự đồng bộ file ảnh cục bộ.

## Mã nguồn

- `vn.pos.Config`: public config và thư mục dữ liệu.
- `vn.pos.api`: Auth/refresh, REST/RPC và WebSocket Realtime.
- `vn.pos.core.Domain`: model dữ liệu tiền dùng `BigDecimal`.
- `vn.pos.ui`: JavaFX views và vòng đời bill nháp/thanh toán.
- `vn.pos.ui.PaymentCoordinator`: quyết định tiền mặt/chuyển khoản, phiên chờ, chống dùng lại giao dịch, đóng phiên và giữ reservation/UUID qua lỗi RPC; không phụ thuộc JavaFX.
- `vn.pos.serial.SpeakerProtocol` / `SpeakerService`: JSON UTF-8 LF cho loa, bounded decoder/queue, heartbeat, reconnect và retry cùng ID. Khác `UartProtocol` / `SerialDisplay` của TFT.
- `vn.pos.Launcher`: entry point Java thuần; `--check-config` kiểm tra Auth health bằng public key, không khởi tạo JavaFX. `vn.pos.App` quản lý vòng đời cửa sổ ứng dụng.

Bằng chứng API hosted người dùng cung cấp trước đây: **17 read-only và 25 workflow checks PASS**. Ảnh Java trước đó xác nhận `DH20261015-0002` (7 × Mì tôm, 70.000đ) tạo/hiển thị thành công, chờ bếp nhận và Hoàn tất khóa; đây là ảnh lịch sử, không phải trạng thái cuối của chu kỳ mới.

**Sửa lỗi Realtime HTTP401:** probe POS thật tái hiện handshake bị từ chối khi đặt JWT ở HTTP Authorization. Đã bỏ Bearer ở upgrade, giữ JWT trong phx_join/access_token; REST không đổi. `mvn verify` **11 tests PASS** và hosted POS authenticated join/snapshot signal sau sửa PASS; [nhật ký mục08](../doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#8-sửa-lỗi-realtime-và-nhãn-thanh-toán). Đây là bằng chứng lịch sử. Android đã triển khai; loa nay có mã riêng, không gán kết quả cũ cho luồng SePay/UART.

**Nghiệm thu mới từ người dùng:** một chu kỳ **xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp Làm xong → Java “Đã giao món, hoàn tất”** đã chạy thành công. Ghi nhận kiểm thử thủ công luồng bình thường trên hai ứng dụng; không chạy lại để xác nhận hoặc gán mã đơn/thời gian chưa được cung cấp. Phạm vi và các mục còn lại ở [nhật ký mục11](../doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Reconnect/lỗi mạng, nhấn lặp, admin/lịch sử, giữ draft, raw event tracing và phần cứng không tự được nghiệm thu từ chu kỳ này.

**Kiểm chứng triển khai hai phương thức 04/11/2026:** Java `mvn verify` đạt **32 tests, không failure/error/skipped**; smoke JavaFX thật + `SupabaseClient` thật với HTTPS fixture cục bộ/UART byte transport đạt **46 kiểm tra**, gồm provisioning/xóa secret, chờ tiền, đủ/thiếu/dư, không cộng dồn, giao dịch cũ/trùng, RPC unknown giữ UUID và xác nhận tiền mặt. Đã xem ảnh cấu hình/chờ/unknown; sửa độ tương phản phương thức bị khóa. Không đăng nhập/ghi hosted, không gọi SePay có token, không nghiệm thu UART ESP32/loa/bếp thực. Kết quả firmware và bước debug tiếp tại [nhật ký §16](../doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#16-triển-khai-java-và-esp32-ngày-04112026).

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
[tài liệu UI §8](../doc/03_Nghiep_Vu_Giao_Dien_Va_Trang_Thai.md#8-hợp-đồng-thiết-kế-chung-mypos-sáng-xanh-ngọc).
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

## Dock hai thẻ đơn giản (triển khai local 19/11/2026)

`vn.pos.dock` dùng Auth/HTTPS hiện có của POS, đọc view `dock_card_status` và bảng
`dock_commands_simple`, gọi hai RPC typed/JSON phẳng `rpc_dock_simple_submit`
và `rpc_dock_simple_confirm_card`. Không mở USB dock; thanh toán vẫn
`p_ma_the=NULL`. Không thay loa/SePay, TFT, discovery hay Android.

Màn Đơn phục vụ ưu tiên thao tác ngay trên từng bill: thẻ dự kiến/đang gắn,
**Cấp thẻ 1/2**, **Gọi khách**, **Dừng thẻ**, tiến độ lấy/trả và phản hồi thao tác.
Hai ô đầu trang chỉ tóm tắt khả dụng; RF/alarm/servo/hiệu chuẩn, receipt UUID,
Thử gọi/Dừng và xử lý ngoại lệ nằm trong **Kỹ thuật dock** thu gọn.
Thử gọi không cần phiên/snapshot/RF UP nhưng chỉ khi thẻ chưa gắn đơn; STOP vẫn
dùng được khi có đơn. Thiếu thẻ 2 không chặn thẻ 1. Không còn đăng ký/giữ PD4/
kích hoạt/đối soát cả hai.

Nhân viên bấm Cấp cho đơn đã thanh toán, chưa kết thúc, bếp đã nhận. Chọn vòng
giữa các khe PRESENT, RF UP, alarm OFF, servo IDLE/đã hiệu chuẩn, snapshot ≤5s
và không giữ bill/CAP chưa rõ. Gọi nghiệp vụ chỉ sau bếp xong và đúng liên kết.
Không tự Gọi khi bếp xong, không phát lệnh từ poll/Realtime/reconnect/thoát.
Timeout giữ nguyên UUID/card/op/bill để thử lại; UNKNOWN CAP không cấp lại hoặc
đổi sang thẻ khác. Chỉ return khớp CAP hoặc xác nhận ngoại lệ mới mở lại khe đó.

Khi chưa thể Cấp/Gọi, lý do và hướng xử lý hiển thị ngay dưới các nút của bill,
không phải đoán từ nút mờ. Preview thẻ không ghi dữ liệu hoặc đổi lượt chọn.
Supabase tính tuổi bản cập nhật; Java cộng thời gian trôi từ lúc bắt đầu đọc, không
so với đồng hồ Windows. Tuổi âm, chưa biết hoặc trên 5 giây đều không cho cấp.
Triển khai migration tạo view `dock_card_status` trước khi chạy Java mới (xem
[`supabase/README.md`](../supabase/README.md)); không cần nạp lại firmware.
Lỗi thao tác giữ nguyên qua các lần poll; retry chỉ
hiện khi còn lệnh chưa rõ, dùng lại đúng UUID/payload. Các control giữ nguyên node
qua poll/làm mới đơn để không mất focus bàn phím. Hoàn tất giao món là thao tác
riêng, không tự Gọi/Dừng/cấp/trả thẻ.

`picked_up_cap_id` trong REST/model chỉ chứng minh lấy thẻ khi khớp `active_cap_command_id`.
CAP `DONE` chỉ hoàn tất chu kỳ servo: chưa có proof thì **Chờ lấy thẻ**, proof
khớp và ABSENT thì **Đã lấy thẻ**. Nếu proof còn gắn nhưng đã PRESENT, hiển thị
**Đã đặt vào khe · chờ xác nhận trả** (hoặc chờ servo), không giả thẻ còn ở ngoài.
QUEUED/SENT vẫn Đang cấp; UNKNOWN giữ kiểm tra thủ công. Không có hạn chờ người
30giây, không tự needs_check/lặp CAP; không thêm gate gọi/thu tiền/hoàn tất.
Trả được server xác nhận sẽ giải phóng liên kết độc lập trạng thái bill cũ,
kể cả bill còn bếp nhận hoặc không nằm trong danh sách phục vụ. Java không tự
xóa mapping cục bộ hay phát RPC từ poll để làm nút Cấp sáng.

**Xác nhận đã kiểm tra khe** chỉ là ngoại lệ khi không đủ proof đối chiếu trả/CAP chưa rõ:
dialog hiện bill/CAP cũ, yêu cầu đúng thẻ PRESENT, tải OFF, servo IDLE; RPC CAS
đúng CAP đã xem, server từ chối SENT còn trong ngân sách 30s và giữ receipt lịch sử.
Không dùng xác nhận để vượt hiệu chuẩn; đây không phải bước bắt buộc trong chờ lấy thẻ bình thường. Logout/thoát chỉ ngừng theo dõi.
Mạng/UART/RF lỗi không xác nhận cơ khí; PD4/hard cap trên thẻ vẫn độc lập.

**Đặt lại dock và hai thẻ**: mở **Đơn đang phục vụ → Kỹ thuật dock**. Đặt đúng
thẻ 1 và 2 vào khe, kiểm tra Wi-Fi ổn định, cả hai thẻ ngừng rung và servo đứng yên.
Xem các đơn sắp được gỡ trước khi xác nhận. Giữ tay và vật cản ngoài cơ cấu:
dock đưa từng servo đã hiệu chuẩn về vị trí xuất phát, sau đó server mới gỡ cả hai
liên kết khi dock báo hoàn tất. Nếu một khe báo ABSENT, kiểm tra thẻ/công tắc và chờ
cập nhật. Không ghi đè cảm biến, hủy đơn hay xóa lịch sử. Chỉ cần nâng Java POS và
STM32 dock, cùng các migration theo [hướng dẫn database](../supabase/README.md).
Giữ nguyên firmware ESP32 dock và STM8. Nếu STM32 cũ chỉ báo Dừng mà không xác nhận
đưa servo về vị trí xuất phát, POS không xác nhận reset và vẫn giữ liên kết.

Kiểm tra local hẹp: `mvn -Dtest=DockCoordinatorTest package`.
Fixture unit `DockCoordinatorTest.Cloud` implement `DockTransport`
(cards/receipt/submit/confirmCard/resetCards), inject vào `DockCoordinator(..., LongSupplier)` với thời gian nano đơn điệu.
UI local dùng backend UART mô phỏng và endpoint HTTPS loopback; không cần Auth
thật hoặc native COM. Selectors: `#dock-panel`, `#dock-test-call-1/2`,
`#dock-stop-1/2`, `#dock-confirm-1/2`, `#dock-pickup-1/2`.
API fixture: `DockCard.pickedUpCapId()`, `pickedUp()` (so khớp CAP hiện tại),
`DockCoordinator.pickupStateForCard(int)` cho nhãn hiển thị. `Cloud.assign()`
và confirm clear proof cùng mapping; fixture có thể đặt `picked_up_cap_id` để
mô phỏng status đã được SQL xác thực. Pickup cần SQL002; đối chiếu trả sau mất dấu
return/CAP RAM cần thêm `202611260001_dock_return_reconciliation.sql` trên baseline
001/002, không replay migration cũ. Migration bổ sung chưa được apply hosted.
Chưa apply hosted, provision, flash/reset hay nghiệm thu cơ khí bằng các test này.

### Kiểm chứng UI cấp thẻ theo bill — 25/11/2026

- `mvn -Dtest=DockCoordinatorTest package`: BUILD SUCCESS, 34 test đạt.
- Đã chạy PosWindow thật với backend UART mô phỏng và HTTPS loopback: chặn Cấp
  khi vắng thẻ/chưa hiệu chuẩn/lệch giờ; thẻ 1 sẵn sàng vẫn cấp được khi thiếu
  thẻ 2; CAP đúng bill/card và chỉ gửi một lần; chờ lấy → đã lấy → trả khớp CAP
  rồi giải phóng liên kết. Bếp xong không tự CALL; bấm Gọi/Dừng gửi đúng thao tác.
- Đã quan sát ảnh UI ở cửa sổ thường và 1000×850; control/focus bàn phím giữ qua
  polling. Selector bill bổ sung: `#dock-bill-<bill UUID>`, `#dock-cap-<bill UUID>`,
  `#dock-call-<bill UUID>`, `#dock-bill-stop-<bill UUID>`,
  `#dock-bill-retry-<bill UUID>`, `#dock-cap-reason-<bill UUID>`.
- Đây là proof local, không phải nghiệm thu cơ khí/RF thật. Không gọi hosted,
  không mở COM thật, không tạo thanh toán/hoàn tất đơn, không apply SQL hay nạp
  firmware. Khi chạy thật vẫn cần cảm biến PRESENT, servo đã hiệu chuẩn và các
  điều kiện cấp đã chốt; UI không bỏ qua gate này.

### Trả thẻ và tái cấp bill khác — 26/11/2026

- `mvn -Dtest=DockCoordinatorTest package`: BUILD SUCCESS, 36 test đạt; có hồi
  quy PRESENT + proof đã lấy, xác nhận trả/receipt muộn không giữ local CAP cũ,
  cấp cho bill mới khi bill cũ chưa kết thúc.
- Đã chạy PosWindow thật với HTTPS loopback/UART mô phỏng: Cấp bill cũ → lấy →
  đặt lại chờ xác nhận (chưa cho Cấp) → snapshot server đã trả → Cấp bill mới.
  Bill cũ vẫn paid/bếp nhận và ngoài danh sách; thiếu thẻ2 không chặn thẻ1;
  focus/nút giữ qua polling. Chỉ hai CAP do bấm tay, khác UUID; không thanh toán,
  hoàn tất bill hoặc tự phát CALL/STOP/confirm từ poll.
- Không thay firmware/hardware/SQL hosted trong phép kiểm UI. Đối chiếu SQL
  được kiểm riêng bằng PostgreSQL local; hướng dẫn triển khai ở
  `../supabase/README.md` và tài liệu15 §19. Chỉ restart Java chưa đủ để sửa cloud
  đang dùng RPC002 nếu đã mất dấu return; cần migration bổ sung được phép.

## Thông báo tại quầy (trong tiến trình Java)

- Panel **Thông báo** nằm trên workspace, giữ qua Bán hàng/Đơn phục vụ/Lịch sử/Quản trị.
  Banner ưu tiên cảnh báo chưa giải quyết; mở panel để xem, mở đơn hoặc **Bỏ qua**.
  Không giành focus, không mở modal tự động. Click chỉ xem đơn/phục vụ; bill đang
  khóa vẫn chặn điều hướng, không gửi lệnh dock hoặc tự xác nhận tiền/giao món.
- Bếp nhận, bếp xong/chờ giao và trả thẻ đã được backend xác nhận báo một lần theo
  ID đơn/CAP trong phiên Java. Snapshot đầu chỉ tóm tắt backlog; sau gián đoạn
  tóm tắt công việc chưa thấy, không phát lại từng mốc cũ. Poll/Realtime chỉ kích
  hoạt đọc snapshot, không phải định danh thông báo. Không nhắc định kỳ.
- RPC thanh toán thành công chỉ phản hồi hình ảnh, không đọc lại tiền/phát thêm
  âm báo. Khoản thiếu/dư cảnh báo theo giao dịch (không theo số tiền/message UART).
  UNKNOWN/LOST/fail-closed/đóng phiên chưa rõ giữ cảnh báo qua retry cho tới khi
  kết quả an toàn hoặc người dùng bỏ qua; không nới bất kỳ khóa thanh toán nào.
- Snapshot lỗi và Realtime mất là hai sự cố riêng; live mất khoảng 10 giây mới
  cảnh báo, lỗi lặp trong cùng sự cố gộp lại. Có cảnh báo hết phiên đăng nhập,
  lệnh dock FAILED/UNKNOWN/EXPIRED/cần kiểm tra; stale/RF/thiết bị chỉ cảnh báo khi
  ảnh hưởng thẻ đang phục vụ, không báo chỉ vì thiếu thẻ 2. Loa/Wi-Fi/API gián đoạn
  trong phiên chờ giữ bill và cảnh báo; không tự mở/đóng/cấp/gọi/dừng.
- Mọi Notice mới đều được gửi tới SystemTray nếu OS hỗ trợ, kể cả mức thường,
  `sound=false` và khi cửa sổ đang có focus. Hàng đợi EDT giữ thứ tự, chờ tray
  khởi tạo rồi gửi từng mục cách nhau 5 giây, không ghi đè cả burst tức thì.
  Feed/banner vẫn có ngay, không chờ hàng đợi desktop và không giành focus.
  Click desktop chỉ mở cửa sổ/panel Thông báo: AWT không cung cấp ID toast được
  click, nên không chọn bill theo thông báo mới nhất. Nút trong feed vẫn mở đúng
  đơn/bill và giữ gate điều hướng như trước.
- Desktop notification và âm báo do OS quyết định (có thể bị tắt/DND). AWT
  `TrayIcon.displayMessage` không có tùy chọn mute từng thông báo; `sound=false`
  không thêm beep cục bộ nhưng không bảo đảm OS im tiếng. Không chồng beep với
  âm desktop. Khi tray không khả dụng, vẫn giữ feed/banner/nhãn tiêu đề, chỉ beep
  nếu `sound=true`, không tự bật cửa sổ. Đóng ứng dụng dừng timer, xóa hàng đợi
  và gỡ tray. Không bảo đảm desktop trên mọi Windows/JRE hoặc khi tiến trình đóng.
- Feed/dedup chỉ ở RAM cho phiên Java, không lưu bền; lịch sử thường giới hạn
  60 mục, cảnh báo chưa giải quyết không tự bị loại. Không đưa token, tài khoản
  ngân hàng, SSID, payload hoặc nội dung lỗi thô vào thông báo.

Hồi quy hẹp, không COM/hosted/tiền thật:

```powershell
mvn --batch-mode "-Dtest=DesktopNotificationDispatcherTest,NotificationStateTest,PaymentCoordinatorTest,DockCoordinatorTest" package
```

Smoke UI: dùng `FxNotifications`/`NotificationState` từ harness tạm package
`vn.pos.ui`, không khởi tạo `PosWindow`/discovery/client. Kiểm tra snapshot đầu/
replay, nhận/xong/trả thẻ, lỗi còn hiển thị tới resolve/Bỏ qua, click trong lúc
bill khóa, normal/warning/silent khi cửa sổ focused, burst cách nhau 5 giây,
minimize/unfocused và tray/fallback, click toast cũ chỉ mở feed; đóng cửa sổ
dừng hàng đợi/gỡ tray. Hồi quy dispatcher chạy không cần JavaFX/AWT UI, kiểm tra
eligibility/thứ tự, chờ khởi tạo, cooldown, dedup nghiệp vụ và close. Không lấy
test RAM hoặc smoke fixture làm proof thiết bị/RF/SePay/hosted thực.

Kiểm chứng local 26/11/2026: Maven package **BUILD SUCCESS**, 63 tests PASS
(10 notification, 17 payment, 36 dock). JavaFX production notifier với fixture
đã qua nhận/xong/trả/lỗi, snapshot lặp, mở đúng đơn, giữ bill khóa và Bỏ qua
không phát lại lỗi chưa phục hồi. Đã quan sát feed/banner và thông báo Windows
“Bếp đã xong đơn fixture · chờ giao món” khi cửa sổ thu nhỏ, không tự bật cửa sổ;
sự kiện vẫn nằm trong feed sau mở lại. Harness tạm đã dọn và đóng bình thường.
Harness compile đầu tiên dùng nhầm `Scene.lookupAll`; đã sửa sang root lookup
trước lượt smoke PASS. Chưa kiểm chứng tiếng chuông thực, policy DND/no-tray,
hoặc tích hợp hai app/thiết bị/hosted bằng giao dịch thật trong lượt này.

Sửa kênh hệ thống sau phản hồi người dùng: package **BUILD SUCCESS**, 67 tests
PASS (thêm4 dispatcher). Đã quan sát toast Windows cho `normal` và
`silent-normal` khi fixture JavaFX đang focus; burst ba mục giữ FIFO thay vì
gửi đè tức thì. Smoke dùng notifier production, không client/COM/hosted.
Không cam kết OS luôn hiện banner hoặc im tiếng cho `sound=false`: AWT và
chính sách thông báo Windows vẫn là giới hạn.
