# Kiến trúc và quyền quyết định

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Điểm mở](10_Diem_Chua_Chot.md)

**Kiến trúc dock chốt lại 19/11/2026:** [15 — Dock đơn giản](15_Dac_Ta_Dock_Don_Gian.md) duy nhất quy định hành vi; [06](06_Dock_The_Rung.md) giữ điện/chân. Giữ Cấp servo/Gọi/Dừng, Gọi do nhân viên bấm Java; hai STM8 fixed ID1/2 tự link độc lập. Không pairing/BIND/RELEASE/epoch/allocation/lease/phiên cloud/global READY. Hai bảng/RPC dock legacy đã apply/provision, đã thử một thẻ nhưng chưa nghiệm thu; bản15 có source/build/local proof tại15 §11, chưa hosted apply/nạp. [14](14_Dac_Ta_Trien_Khai_Dock_STM32_ESP32_Java.md) toàn bộ là lịch sử.

**Bằng chứng ứng dụng giữ nguyên:** chu kỳ xác nhận tiền thủ công ở §11 thuộc baseline không dock. SePay User API v1/UART loa revision2 được kiểm chứng ngày10/11; **người dùng xác nhận khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn**, theo [nhật ký §19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026). Không có mã đơn/số tiền cho lượt mới, không suy bếp xong/hoàn tất/nghiệm thu toàn hệ thống; §16–18 nhật ký loa là lịch sử.

## 5. Kiến trúc hệ thống

| Khối | Vai trò/trạng thái | Giao tiếp |
|---|---|---|
| POS Java | JavaFX UI, Auth/refresh, menu/giỏ/thanh toán, tiến độ/hoàn tất, lịch sử, quản trị menu; đã có mã | JDK HttpClient REST/Auth/RPC; JDK WebSocket Realtime |
| Supabase hosted | Project `lotjzhpkjjegffhrqvbw`, database duy nhất; năm bảng nghiệp vụ, RLS/RPC transition nguyên tử | HTTPS API và Postgres Changes `tien_trinh_bep` |
| Một Android bếp | Kotlin/Compose; projection hạn chế, tự nhận sau full ready-frame, xác nhận xong thủ công | Auth/REST/RPC/Realtime SDK; happy path hai app USER-CONFIRMED, lifecycle/reconnect chưa đủ bằng chứng |
| ESP32 loa | DOIT DevKit 4 MB không PSRAM, SePay User API v1/Wi-Fi/NVS/UART revision 2, MAX98357A; account_number chuỗi số giữ số 0 đầu, đọc bù ID hữu hạn, không v2 fallback | HTTPS SePay/TTS, UART0 riêng tới Java; không ghi Supabase; happy path auto tới bếp USER-CONFIRMED |
| Dock hai thẻ — source/local proof15 §11 | ESP32 dock riêng loa chỉ cầu nối Supabase↔UART; STM32F103C8T6 sở hữu cảm biến/servo/nút/RF, hai STM8 ID1/2 tự STATUS độc lập | HTTPS polling khoảng1giây; UART ASCIIv2/115200/8N1; RFv4 fixed ID, không fallback/phiên; hai bảng simple/bốn RPC typed chưa hosted apply |

~~~mermaid
flowchart LR
    JAVA["POS Java: nghiệp vụ + dock simple"] <-->|"HTTPS Auth / REST / RPC"| SUPA["Supabase: 5 bảng nghiệp vụ giữ nguyên; simple dock chưa apply"]
    ANDROID["Android bếp: đã có mã"] <-->|"Auth / projection / nhận–xong RPC"| SUPA
    SUPA --> RT["Postgres Changes: tien_trinh_bep"]
    RT -->|"Java: authenticated join / snapshot signal PASS"| JAVA
    RT -.-> ANDROID
    SEPAY["SePay User API v1"] -->|"HTTPS Bearer / account_number"| ESP["ESP32 loa"]
    ESP <-->|"UART0 revision 2 / JSON LF"| JAVA
    ESP -->|"I2S DIN25/BCLK26/LRCLK27"| AMP["MAX98357A / loa"]
    SUPA <-.->|"HTTPS polling / RPC simple: đích15"| DOCKESP["ESP32 dock riêng loa"]
    DOCKESP <-.->|"UART ASCIIv2 / CRC / UUID"| DOCKSTM["STM32 dock: servo / cảm biến / nRF"]
    DOCKSTM <-.->|"RFv4 / tự STATUS"| CARD1["STM8 fixed ID1"]
    DOCKSTM <-.->|"RFv4 / độc lập thẻ1"| CARD2["STM8 fixed ID2"]
~~~

Mũi tên dock nét đứt chưa là proof hardware: source/build/local proof đã có tại15 §11, chưa hosted apply/nạp. Mũi tên Realtime biểu diễn cơ chế, không bằng chứng từng event. Java21.0.9, JavaFX21.0.7, Maven3.9.9, Jackson2.18.3 đã dùng; không JDBC MySQL/Postgres, server HTTP local hoặc secret backend JavaServerPos. Maven/JAR không phải installer đóng gói JRE.

### 5.1 Dữ liệu và xác thực

Năm bảng public nghiệp vụ: `danh_muc_mon`, `mon`, `bill`, `chi_tiet_bill`, `tien_trinh_bep`; `private.app_roles` kỹ thuật (`pos`, `kitchen`, `admin`), giữ [migration nghiệp vụ](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql). `dock_state`, `dock_commands`, epoch sequence/chín RPC cũ đã có trên hosted, giữ lịch sử/dữ liệu. Đích15 thêm đúng `dock_cards_simple`, `dock_commands_simple` và bốn RPC typed tại15 §8.2: submit/fetch/report/confirm_card với tiền tố `rpc_dock_simple_`; chưa apply. Không database/session/epoch/config mới hoặc alias RPC cũ. Device riêng chỉ SELECT/report own dock, không app_roles/quyền nghiệp vụ; POS/admin submit/confirm, kitchen/anon không điều khiển dock. Đọc RLS/ghi RPC, không direct write, `service_role` hoặc mật khẩu DB trên client.

Java có URL/key public trong [resource](../MayPos/java-pos/src/main/resources/public-config.json) và [cấu hình dùng chung](../MayPos/supabase/client-config.json). `Config.load` ưu tiên cấu hình ngoài theo working directory rồi resource; `-Dpos.config` chọn file rõ ràng; `POS_SUPABASE_URL`/`POS_SUPABASE_KEY` ghi đè qua môi trường. HTTP đặt `apikey` public key, request nghiệp vụ thêm `Authorization: Bearer` JWT; Auth request có `apikey`. Key không phải mật khẩu admin/`service_role`; mật khẩu và token chỉ RAM.

### 5.2 UART/TFT và loa giữ nguyên; dock theo15

Java–STM32–TFT giữ hướng A, source [F103C8 v3/ST7789 240×320](../STM32_HienBill/STM32F103_HienBill_v3/README.md), không F411 cũ. Java enumerate/probe COM, xác minh nonce/type/UID/wire rồi trao cùng handle cho TFT binaryv1 hoặc loa JSON-LF2; không hai owner/cổng, COM7 cố định hay tắt TFT. Không gate thanh toán bởi TFT/dock; USB dock không thuộc discovery loa/TFT.

**Đích dock:** Java async poll trạng thái khoảng1giây, UUID thao tác người dùng; không phát CAP/CALL từ snapshot/Realtime/reconnect hoặc claim owner khi mở app. ESP32 tự Wi-Fi/Auth/poll, chuyển nguyên UUID/order/card/op và report kết quả/trạng thái; network/UART worker độc lập, không điều khiển servo hoặc tự tạo CAP. STM32 nonblocking tự STATUS từng thẻ khi cấp nguồn dù chưa mở Java/mất mạng; một giao dịch RF/lần, STOP ưu tiên. CALL1/2 local không phụ thuộc cloud hoặc OUT; thiếu thẻ2 không chặn thẻ1. RFv4/UART ASCIIv2 chi tiết15/07, không BIND/RELEASE hoặc start/prepare/activate nền.

Giữ phần cứng theo06: servo PB6/PB7 TIM4_CH1/2 period20ms, CALL1/2 PA0/PA1, công tắc PB10/PB11 active-low COM→GND/NO→GPIO pull-up10kΩ3,3V; LED PB12/PB13/buzzer PA8 qua transistor. nRF SPI1 PA5/PA6/PA7, CSN PA4 HIGH, CE PB0 LOW, IRQ PB1 EXTI1; UART USART1 PA9→ESP GPIO16 RX2, PA10←GPIO17 TX2, 115200/8N1/GND chung/3,3V. WROOM32/DOIT không PSRAM, UART0 GPIO1/3 chỉ nạp/log; giữ SWD PA13/PA14/NRST. Servo phải đo hiệu chuẩn thật trước CAP, nguồn theo stall không lấy MCU; chưa calibrated chỉ cấm CAP khe đó. ESP cấu hình header local ignore theo15 §4, không NVS/web/BLE/Java provisioning hoặc log secret.

**Kết quả/lấy/trả/reset:** CAP DONE chỉ hoàn tất chu kỳ servo/PWM OFF, không chứng minh lấy. Chờ lấy không deadline; PB10/PB11 chỉ hở khi người dùng rút, cạnh30ms tạo proof UUID CAP qua taken_mask/picked_up_cap_id. Mọi đặt vào khe/boot PRESENT đều STOP đúng ID không cần CAP. Trả theo đơn sau lấy rồi đặt lại, chỉ báo ngoài chu kỳ, cloud clear CAP khớp; không RETURN_ACK/free từ LOW boot/hết rung/DONE hoặc auto complete. ESP restart không replay SENT; STM reset OFF/tự STATUS/STAT. CAP thực thi chưa rõ giữ mapping/needs_check riêng khe; confirm CAS chỉ ngoại lệ sau kiểm thật.

**Khối loa hiện hành:** SePay → ESP32 → MAX98357A/I2S/loa; transaction UART0 tới Java để tự RPC. Không TFT/QR trên loa. Hai role loa/TFT được tự nhận và nối đồng thời; GUI hiển thị COM/UID thực, không cho chọn nhầm cổng. Wi-Fi/token/account chỉ gửi loa đã nhận dạng + STATUS hợp lệ; phiên chuyển khoản pin UID, vẫn kiểm boot/session/SYNC khi reconnect. NVS cấu hình/mốc audio, phiên/snapshot/dedup/event và Auth Java RAM-only. Mốc audio không phải receipt. Chuẩn [08](08_Loa_Chuyen_Khoan.md)/[07 §12.6](07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026).

Java giữ một bill chờ với snapshot/tổng/UUID khóa. Baseline latest1 phải đúng tài khoản; empty → `API_ACCOUNT_UNVERIFIED`. Ứng viên tiền vào đúng account/session, ID số > baseline và >= tổng; thứ tự ID số, không bank-date/lexicographic. Không gate bank-date >= opened_at; giờ chỉ audit, clock cần TLS/phiên. Chấp nhận tiền người khác/khoản cũ mới đồng bộ sau baseline có thể ghép nhầm; không xác minh người gửi/nội dung/cộng dồn/dùng dư/tự hoàn. Reserve-before-RPC; unknown giữ UUID/snapshot/transaction, retry cùng danh tính/COMMITTED ACK recovery. Reconnect `since_id` inclusive/limit64/baseline cố định, fail-closed khi tràn. Restart chặn auto. Không thêm schema/RPC/log cloud cho thanh toán hoặc đổi Android; queue dock15 riêng không đổi hợp đồng này.

**Biên tài nguyên:** mutex tuần tự hóa TLS API và tải/giải mã/phát MP3. Scratch chung 24.576 byte làm body API (tối đa 24.575 byte) hoặc prefix MP3, JSON heap 8.192 byte tái sử dụng; MP3 dư theo trang 4.096 byte tới tổng cap96.000, giữ guard48.000. UART/event không đợi playback, poll mặc định 6 giây không là SLA. Root bundle xác minh TLS/dechunking, decoder ESP8266Audio 1.9.7 từ nguồn hữu hạn, không LittleFS; chi tiết và giới hạn ở 08/§19.

## 6. Quyền quyết định và dữ liệu chính

- Supabase giữ dữ liệu có thẩm quyền; REST đọc có RLS, RPC ghi nguyên tử và kiểm tra quyền/transition; UI/Realtime không nguồn dữ liệu thứ hai.
- Theo thiết kế 04/11, thu ngân chọn `TIEN_MAT` xác nhận bằng nút hoặc `CHUYEN_KHOAN` không nút xác nhận tiền; Java quyết định transaction hợp lệ và tự RPC. Sau thành công mới nhập đơn mới, không chờ bếp nhận, `ma_the` NULL; thu ngân vẫn chủ động giao món/hoàn tất sau bếp xong.
- Dock không sở hữu phiên cloud: Java chủ động Cấp sau paid/chưa kết thúc/bếp nhận; Gọi sau bếp xong, Dừng không cần bếp xong. Thử gọi/Dừng từng ID billNULL theo15; không tạo bill/thu tiền để vượt gate thử thẻ. Mapping chỉ qua RPC simple, không từ sensor thô. Cutover giữ legacy rows/RPC definitions nhưng retire quyền chín RPC dock cũ đúng15 §8.4; target chưa apply, không tự hosted apply/provision/nạp/mở COM.
- Snapshot/UUID giữ nguyên khi pending/unknown, cùng transaction đã dành riêng; không request mới hoặc bill mới để xử lý mơ hồ, không hủy/chuyển tiền mặt sau nhận tiền hoặc khi kết quả chưa rõ. Chỉ hủy/chuyển tiền mặt trước nhận tiền với kết quả đóng phiên rõ; tiền đến muộn sau đóng không gán bill khác. [Luồng 05](05_Luong_Nghiep_Vu_Trang_Thai_Don.md).
- Android projection không tiền/giá/secret, full ready-frame mới tự RPC nhận, nhân viên xác nhận RPC xong; không UPDATE trực tiếp/đổi paid. Hai mốc chỉ `tien_trinh_bep`. Một chu kỳ UI đã được người dùng xác nhận đến Java hoàn tất; [mục 11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không biến bằng chứng hành vi thành trace kiểm chứng riêng từng cơ chế.
- Subscribe INSERT/UPDATE chỉ tiến trình, gồm ended; snapshot mở/reconnect thay UI, không active-only filter/replay/exactly-once.

## Bằng chứng hiện tại

Ảnh lịch sử `DH20261015-0002` ghi REST tạo đơn thành công trong khi Realtime lỗi. HTTP401 Bearer WebSocket upgrade sau đó đã sửa, giữ public key URL/`apikey`, JWT join/access_token và REST JWT; hosted authenticated join/`SNAPSHOT_SIGNAL`, unsubscribe/logout exit 0 đã ghi nhận, không ghi nghiệp vụ. **Chu kỳ thủ công lịch sử USER-CONFIRMED (§11):** Java xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp làm xong → Java “Đã giao món, hoàn tất”. Không có định danh đơn mới được cung cấp cho chu kỳ này. Happy path UI đó không chứng minh từng packet INSERT/UPDATE/ended, reconnect/offline/rotation/retry trùng, gỡ đơn Android, admin/lịch sử hoặc dock/RF/thẻ.

Riêng happy path auto v1 ở §19: kiểm chứng ngày 10/11 gồm 22 tests Java, native core, build/nạp COM7, API/tone/hai câu TTS cùng boot; người dùng nghe âm thanh và xác nhận chuyển mới → loa → Java tự thanh toán → bếp nhận đơn. Không có order ID/số tiền mới; không suy bếp đã xong/đã giao, không gán số liệu khoản cũ hoặc coi đây là đo độ trễ/heap/stack tối thiểu. Chưa đủ proof reconnect/restart/burst/tiền trễ/quota; không chạy lại happy path đã xác nhận.
