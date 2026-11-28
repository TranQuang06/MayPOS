# Context hệ thống POS F&B — nền nghiệp vụ và dock đơn giản

**Dock chốt19/11/2026:** [15 — Đặc tả dock đơn giản](15_Dac_Ta_Dock_Don_Gian.md) là nguồn duy nhất; [14](14_Dac_Ta_Trien_Khai_Dock_STM32_ESP32_Java.md) chỉ lịch sử. Bản simple đã có source/build/local proof tại15 §11, chưa hosted apply/provision/nạp/nghiệm thu phần cứng. Baseline legacy hai bảng `dock_state`/`dock_commands`, epoch sequence/chín RPC đã hosted apply/provision; user thử một thẻ, chưa nghiệm thu. Không fresh reset/replay migration cũ/xóa dữ liệu; không coi proof legacy là proof simple.

Cập nhật tài liệu **11/11/2026**, cutover/kiểm chứng ngày **10/11**: **SePay User API v1 + account_number + UART revision 2**, không v2 song song. Người dùng đã xác nhận **khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn**. Phần cứng DIN25/BCLK26/LRCLK27/UART0/MAX98357A, board không PSRAM; tối ưu scratch API/MP3 dùng chung dưới lease. Nhật ký Java §19 là proof hiện hành; §16–18 là lịch sử trước cutover. Không reset/nạp phiên đã có tiền chưa đối chiếu, gán khoản cũ sang bill mới hoặc suy API-ready/audio riêng lẻ là cloud commit.

[Chỉ mục tài liệu](README.md) · [Context Java](../MayPos/doc/POS_Java_App_Context.md) · [Hợp đồng Supabase](../MayPos/doc/07_Dinh_Huong_Supabase_ServerPos.md)
**Đích dock:** giữ CAP servo/CALL/STOP, Java gọi thủ công; ESP32 chỉ Supabase↔UART, STM32 điều khiển hai STM8 fixed ID1/2 độc lập. Không pairing/BIND/RELEASE, epoch/allocation/owner lease/phiên cloud/start/prepare/activate. Điện/chân giữ [06](06_Dock_The_Rung.md). Proof thanh toán10/11 và discovery11/11 giữ nguyên, không thử nghiệm mới.


**Nền nghiệp vụ hiện tại:** ONLINE, một POS Java/một Android bếp, hosted `lotjzhpkjjegffhrqvbw` duy nhất. Năm bảng public `danh_muc_mon`, `mon`, `bill`, `chi_tiet_bill`, `tien_trinh_bep` và `private.app_roles` vai trò pos/kitchen/admin giữ nguyên cùng bảy RPC nghiệp vụ, schema/grants/sequence/publication theo [migration](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql). Dock legacy là kỹ thuật, không bảng nghiệp vụ thứ sáu; hai bảng simple mới chưa apply. Không database/log phần cứng riêng.

Java–Android đã có chu kỳ POS–bếp–POS USER-CONFIRMED [§11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). TFT [F103C8 v3/ST7789 240×320](../STM32_HienBill/STM32F103_HienBill_v3/README.md), không F411. Từ11/11 Java tự nhận TFT/loa bằng nonce/type/UID trên COM bất kỳ, không COM7 cố định/tắt TFT. Discovery này không áp vào dock. Thanh toán giữ ma_the=NULL; đơn mới không chờ bếp/TFT/dock ACK và hoàn tất không gate trả.

## 1. Chỉ dẫn cho AI agent tiếp nhận

Viết theo bằng chứng hiện hành, không giữ mô tả cũ rồi thêm ghi chú ghi đè. Không hỏi lại hosted/năm bảng/Auth/RPC/transport hoặc phát minh schema khác. Checkpoint docs-only §15 và triển khai/debug §16–18 của nhật ký Java là lịch sử; **§19** ghi cutover v1 và kiểm chứng thực hiện hành. Không chạy lại quan sát người dùng để xác nhận hoặc tự ghi hosted ngoài quyền. Giữ nhãn **Đã chốt**, **Đã hiện thực trong mã**, **Bằng chứng người dùng/ảnh**, **Kết quả kiểm tra đã ghi nhận**, **Chưa kiểm chứng**, **Tương lai/hoãn**, **Chưa xác định**. Không bịa nguyên nhân lỗi, benchmark hoặc nghiệm thu mọi UI.

Chi tiết [01](01_Huong_Dan_AI_Agent.md).

## 2. Nguồn và thứ tự ưu tiên

1. Quyết định mới/quan sát và ảnh của người dùng.
2. Migration, mã/cấu hình đã đối chiếu, context Java/hợp đồng Supabase và tài liệu root hiện hành.
3. Đề cương “Đề cương chi tiết đồ án cơ sở 3 - Hệ thống POS F&B.docx” cho mục tiêu học thuật; không tuyên bố đã đọc trực tiếp file không có.
4. Nguồn chính thức giải thích cơ chế: [Postgres Changes](https://supabase.com/docs/guides/realtime/postgres-changes), [Securing your API](https://supabase.com/docs/guides/api/securing-your-api). Không bằng chứng mô hình đạt hiệu năng.

Tên đề tài: **“Nghiên cứu và phát triển hệ thống máy POS tích hợp loa thông báo chuyển khoản và thẻ rung cho mô hình tự phục vụ trong ngành F&B”**. Báo cáo năm chương khoảng 25–30 trang chưa gồm phụ lục là định hướng, không lấp trang bằng kết quả giả. Mã tích hợp ban đầu ngày 04/11 không thay bằng chứng thật; ngày 10/11 đã có board/API/audio và một happy path chuyển khoản tự động tới bếp được người dùng xác nhận.

## 3. Bối cảnh và mục tiêu

Một cửa hàng/quầy/bếp, thu ngân tạo đơn/chọn phương thức/giao món; tự phục vụ không bỏ thu ngân. Java–Android online: tiền mặt xác nhận nút, chuyển khoản tự RPC sau event hợp lệ. Loa có proof phần cứng/happy path thật tới bếp. Dock legacy đã thử một thẻ chưa nghiệm thu; bản simple15 có source/local proof §11 nhưng chưa hosted apply/nạp. TFT riêng không trên loa. Không nhiều POS/server/tenant hoặc quản trị toàn cửa hàng. [Phạm vi](02_Tong_Quan_Pham_Vi.md).

## 4. Quyết định đã chốt

Sổ quyết định tại [03](03_Quyet_Dinh_Da_Chot.md); dock theo15. Nền hosted/năm bảng/bảy RPC/Auth giữ nguyên, không điều kiện dock trước thanh toán/đơn mới/hoàn tất. ESP32 loa–USB-UART0–Java giữ TIEN_MAT nút hoặc CHUYEN_KHOAN tự RPC, SePayv1/account_number/wire2/proof§19. Android projection/nhận–xong, hủy nhápRAM/đóng CK rõ trước nhận tiền, paid bất biến, thu ngân hoàn tất sau bếp xong/giao món không đổi.

D03 UART/TFT giữ độc lập. Dock đích Supabase→ESP32 riêng→UART ASCIIv2→STM32→RFv4→STM8 ID1/2; không MQTT/service_role. Java Cấp theo paid+bếp nhận/chưa ended, Gọi thủ công sau bếp xong, Dừng không đòi bếp xong. Panel Thử gọi từng ID billNULL chỉ khi không gắn khách, Dừng theo ID vẫn dùng khi có đơn; không Cấp thử vô điều kiện hoặc tiền thử để vượt gate. Hai bảng/bốn RPC simple và cutover theo15 §8; không tương thích giả RPC/RF/phiên cũ.

RPC nguyên tử/idempotent và Postgres Changes chỉ tiến trình đã chọn; Auth/JWT/RLS, hosted, schema/chữ ký RPC và Java client đã hiện thực, không còn “chưa chọn”.

## 5. Kiến trúc hệ thống hiện tại

| Khối | Trách nhiệm/trạng thái |
|---|---|
| POS Java | JavaFX/Auth/refresh/menu/giỏ/thanh toán/tiến độ/hoàn tất/lịch sử/admin menu đã có mã |
| Supabase hosted | Database duy nhất, REST/RLS, RPC quyền/transition nguyên tử, Auth và kỹ thuật app_roles |
| Android bếp | Auth RAM-only/projection/full ready-frame tự nhận/xác nhận xong đã hiện thực; happy path UI hai app USER-CONFIRMED, không UPDATE bảng/Bill thô; lifecycle/reconnect chưa đủ bằng chứng |
| ESP32 loa | User API v1/Bearer/account_number, baseline ID/poll/sự kiện UART0, phát TTS/I2S; không có bill, Auth Supabase hoặc đường gửi bếp trực tiếp |

~~~mermaid
flowchart LR
    BANK["SePay User API v1"] <-->|"HTTPS: account_number / baseline / since_id"| ESP["ESP32 loa + MAX98357A"]
    TTS["Google public TTS"] -->|"MP3 HTTPS hữu hạn"| ESP
    ESP <-->|"UART0 JSON-LF revision 2"| JAVA["POS Java"]
    JAVA <-->|"HTTPS Auth / REST / RPC"| SUPA["Supabase hosted: 5 bảng nghiệp vụ"]
    ESP -->|"I2S: Đã nhận ... đồng"| SPEAKER["Loa"]
    ANDROID["Android bếp"] <-->|"Auth / projection / nhận–xong RPC"| SUPA
    SUPA --> RT["Postgres Changes: tien_trinh_bep"]
    RT -->|"Java: authenticated join / snapshot signal PASS"| JAVA
    RT --> ANDROID
~~~

Mũi tên mô tả cơ chế, không trace riêng từng packet; happy path UI đã có bằng chứng người dùng. Java 21.0.9, JavaFX 21.0.7, Maven 3.9.9, Jackson 2.18.3, JDK HttpClient/WebSocket; mã Java và CSS hiện hành gồm điều phối hai phương thức/UART loa. Cửa sổ Java hiện tại **MAXIMIZED, cho resize, không fullscreen**; các mốc fullscreen cũ là lịch sử. Maven/JAR chưa là installer bundled JRE. JavaServerPos là vai trò app, không HTTP server local/JDBC/database local. [Kiến trúc](04_Kien_Truc_He_Thong.md).

## 6. Quyền quyết định và API key

Supabase là nguồn có thẩm quyền về bill đã lưu, UI/Realtime/âm thanh không nguồn độc lập. Thu ngân chọn phương thức và giao món/hoàn tất; tiền mặt xác nhận thủ công, chuyển khoản Java quyết định transaction hợp lệ rồi tự RPC, không nút xác nhận tiền. Bếp chỉ đọc projection phù hợp và RPC nhận/xong, không sửa tiền/món/giá/số lượng/ghi chú paid hoặc thẻ. Server kiểm tra quyền/transition/idempotency; giấu nút không thay API quyền.

Java **đã có Supabase publishable key** trong [public-config.json](../MayPos/java-pos/src/main/resources/public-config.json), cùng URL/key [client-config.json](../MayPos/supabase/client-config.json), URL `https://lotjzhpkjjegffhrqvbw.supabase.co`. Key public không `service_role`, mật khẩu admin hoặc key server Java. Config.load tìm cấu hình ngoài theo working directory rồi bundled resource; `-Dpos.config` chọn file, `POS_SUPABASE_URL`/`POS_SUPABASE_KEY` override. REST HTTP `apikey` là public key, nghiệp vụ thêm Bearer user JWT; Auth request có apikey. WebSocket upgrade chỉ public key ở URL/`apikey`, không HTTP `Authorization`; JWT vẫn gửi trong `phx_join`/`access_token`. Mật khẩu/accessToken/refreshToken/phiên chỉ RAM, không yêu cầu gửi secret vào chat.

## 7. Luồng không dock và hai phương thức thanh toán hiện hành

1. Thu ngân đăng nhập/chọn món, gộp cùng món, ghi chú chung; nháp RAM, hủy chỉ UI.
2. Chọn `TIEN_MAT` xác nhận thủ công hoặc `CHUYEN_KHOAN` không nút xác nhận, chờ event SePay hợp lệ qua ESP32/UART để Java tự RPC. Khóa tổng/snapshot tên–giá–số lượng–ghi chú và UUID `ma_xac_nhan`; chỉ một bill chờ. Chỉ yêu cầu chuyển sau WAIT_READY/baseline thành công. Một khoản mới đủ toàn bộ bill; không cộng dồn. Happy path v1 tới bếp đã được người dùng xác nhận (§19), tách khỏi chu kỳ hoàn tất thủ công §11.
3. RPC thanh toán lưu bill/chi tiết đầy đủ và một tiến trình bếp nguyên tử; giữ snapshot Java gửi không refetch giá bắt buộc; thẻ NULL, không chờ app/thiết bị trong transaction.
4. Thành công mở giỏ mới ngay, không đợi nhận bếp; paid không sửa/hủy, không trở về unpaid do lỗi.
5. Android đọc đủ projection/full ready-frame → tự RPC nhận. Chu kỳ người dùng đã xác nhận bếp tự động cập nhật đơn; không đồng nhất commit/WebSocket với xác nhận bếp hoặc coi đó là trace readiness riêng.
6. Nhân viên Android RPC xong, mốc tiến trình/bill phù hợp cùng transaction; Java đọc không ghi lại timestamp bếp.
7. Thu ngân giao món/RPC hoàn tất sau bếp xong; bill và dấu kết thúc nguyên tử, không gate trả thẻ.

Request unknown giữ cùng UUID/snapshot và transaction đã dành riêng, đối chiếu/retry cùng danh tính, không tạo bill mới/hủy/chuyển tiền mặt sau nhận tiền hoặc khi chưa rõ kết quả. Chỉ hủy/chuyển tiền mặt trước nhận tiền với kết quả đóng phiên rõ; tiền muộn sau đóng không gán bill khác. Không fake commit/bán offline. [Luồng chi tiết](05_Luong_Nghiep_Vu_Trang_Thai_Don.md).

## 8. Giai đoạn đơn và hủy

Nháp RAM/chờ thanh toán → chờ bếp nhận → bếp nhận → bếp xong/chờ giao món → thu ngân hoàn tất. Đây là giai đoạn trình bày, không tuyên bố cột/enum phương thức/state ghép mới trong database. Phiên CK khóa nháp/tổng/UUID theo 05/08; hủy không tạo bill hủy cloud và bị chặn khi đã nhận tiền hoặc RPC chưa rõ. Không giai đoạn đã gọi khách hiện tại, RPC hủy paid/hoàn tiền/sửa paid. Mốc nhận/xong chỉ `tien_trinh_bep`, không bill.

## 9. Hai thẻ độc lập và dữ liệu đích

Java chọn vòng1→2 giữa khe đủ điều kiện khi nhân viên bấm Cấp; không tự đổi thẻ khi timeout. `dock_cards_simple` lưu snapshot physical/freshness/calibration, mapping bill/CAP và needs_check từng khe; `dock_commands_simple` lưu UUID/order/CAP-CALL-STOP/TTL10giây/receipt. Hai bảng mới và bốn RPC simple có source/local proof tại15 §11 nhưng chưa hosted apply, chi tiết15 §8; không session/epoch/allocation. Thẻ2 vắng không chặn thẻ1; stop/hết rung không thu hồi mapping.

## 10. Cấp/trả/reset và an toàn servo

CAP chỉ cho bill paid/chưa ended/bếp nhận; khe fresh≤5giây/PRESENT/calibrated/IDLE/RF≤3giây/alarmOFF/không mapping. Một chu kỳ PUSH→HOLD→RETRACT→SETTLE rồi PWM OFF/CAP DONE chỉ xong điều khiển. Chờ lấy thẻ không deadline; PB10/PB11 vẫn LOW khi servo đẩy, chỉ HIGH khi khách rút thực tế theo user. Cạnh30ms sau CAP tạo taken_mask/proof picked_up_cap_id khớp CAP; không suy lấy từ DONE/boot ABSENT. Bỏ exit_timeout; tổng chu kỳ/ngân sách dưới30giây, không giả calibration/đẩy lại.

Mọi đặt thẻ vào khe, kể cả boot/không CAP, đều STOP đúng ID độc lập cloud. Trả theo đơn cần đã lấy rồi đặt lại; trong chu kỳ STOP ngay/hoãn return tới cuối khi vẫn PRESENT. STAT returned UUID/taken_mask; cloud chỉ ghi pickup/clear mapping đúng CAP, stale/null không xóa proof đúng; clear/replace mapping luôn clear proof. Không RETURN_ACK/RELEASE, không free từ bootLOW/hết rung/DONE. Công tắc không nhận diện thẻ/đứt dây; không auto complete hoặc gate hoàn tất.

ESP restart đối chiếu SENT thành UNKNOWN trước fetch, không replay xuống UART. STM reset tải/PWMOFF, tự STATUS/STAT không replay RAM. Chỉ CAP SENT/chưa rõ giữ mapping/needs_check riêng khe; CALL/STOP unknown không khóa dock. Confirm kiểm tra khe là ngoại lệ CAS theo active CAP/PRESENT mới/servoIDLE sau kiểm thực tế, không pairing hoặc bước mandatoryboot; không xóa bill/receipt hay giảDONE.

Giữ chân06: PB6/PB7 TIM4 period20ms servo, PA0/PA1 localCALL fixedID không phụ thuộc cloud/OUT, PB10/PB11 active-low/pull-up10kΩ/3,3V, LEDPB12/13, buzzerPA8 activeHIGH qua transistor; nRF SPI1 PA5/6/7, CSNPA4/CEPB0/IRQPB1. UART PA9TX→ESP GPIO16RX2, PA10RX←GPIO17TX2/115200/8N1/3,3V/GND; ESPWROOM32/DOIT khôngPSRAM, UART0 chỉ nạp/log. Giữ SWD/NRST, nguồn servo riêng theo stall/mass chung, nRF3,3V/tụ sát module; không lấy nguồn servo từ MCU.

## 11. Thẻ con fixed ID — đích RFv4

STM8S103F3P6 giữ PD4STOP, PD3NPN chung motor/còi, PC3WS2812B, SPI PC5/6/7/CSNPC4/CEPD2 khôngIRQ, SWIM/NRST; pin1S/báo pin phần cứng, khôngADC. Hai image CARD_ID1/2, tự STATUS không pairing/giữ PD4 đăng ký. Nhịp200msON/200msOFF/hardcap30s, CALL đang rung không gia hạn, STOP/PD4/resetOFF; nhảPD4 20ms không tựbật. Thẻ không biết bill/cloud/khe/CAP.

RFv4 theo15 §7 thay đồng bộ STM32/STM8, không fallbackRFv3. STM tự poll từng thẻ khoảng1s, sequence từ counter/last_processed_seq đích, STOP ưu tiên, không wrapUINT32_MAX. CALL bị từ chối BUTTON_HELD vẫn lưu seq/result; retry sau nhả không tự gọi. Reset phát hiện ngừng retry CALL cũ/báounknown; không hứa exactly-once qua RAMreset. Giữ HSI16MHz/TIM2/WS2812B driver/chân06, rail/DATA chưa đo ghi CHƯA XÁC ĐỊNH. LED vàng chờ, xanh lá link, xanh dương theo tải, đỏ mất link, tím lỗi radio; không màu đểpair.

Source TheRung_v3/RFv3 và native/Cosmic hai ID Debug-Release PASS18/11 là lịch sử14, không proofRFv4. Legacy thử một thẻ chưa nghiệm thu; vẫn cần đo rail/LED/timing/nguồn/motor/còi/RF/cơ khí theo kế hoạch được phép.

## 12. Giao tiếp hiện tại và tương lai

### 12.1 REST/RPC/Realtime

REST có RLS; writes RPC nguyên tử/idempotent theo migration, không last-write-wins client. Postgres Changes chỉ `tien_trinh_bep` INSERT/UPDATE gồm ended, không bill tiền/all-table/active-only/Broadcast custom pipeline. Android đã hiện thực projection món snapshot/số lượng/ghi chú không tiền/giá/secret. Snapshot khi mở/reconnect thay UI theo dữ liệu chính; không replay/queue/exactly-once/ACK bếp. Có mã không thay bằng chứng delivery. Android dùng SDK quản lý Phoenix/heartbeat; transport public-apikey-only upgrade, JWT join và guard ngăn reconnect tách rời sau stop. REST manual refresh tách live.

**Ảnh lịch sử trước fix/chu kỳ** ghi Realtime lỗi trong khi REST/Auth/tạo đơn thành công. `PrivateRealtimeDiagnosis` với POS thực xác định HTTP401 tại WebSocket upgrade có Bearer JWT trong HTTP `Authorization`; public-key-only/anonymous join thành công. Fix bỏ riêng header này, giữ public key URL/`apikey`, JWT join/access_token và REST JWT. `PrivateRealtimeRetry` sau fix Auth/authenticated join/`SNAPSHOT_SIGNAL`, unsubscribe/logout exit 0, không ghi nghiệp vụ. Không đổi key/RLS/migration. Chu kỳ UI mới bổ sung bằng chứng bếp tự động cập nhật và Java hoàn tất; packet INSERT/UPDATE/ended riêng, reconnect/heartbeat vẫn cần bằng chứng riêng. [Chi tiết giao tiếp](07_Giao_Tiep_He_Thong.md).

### 12.2 Dock Supabase/UART ASCIIv2/RFv4 — contract đã chốt

Theo [15 §6–8](15_Dac_Ta_Dock_Don_Gian.md): ESP polling khoảng1s bằng deviceAuth riêng, SELECT/RLS own dock và rpc_dock_simple_fetch/report; POS/admin submit/confirm, kitchen/anon không điều khiển. Không rawwrite/service_role hoặc device app_roles/business access. TokenRAM/TLSverify, credentials code local ignored, không Java/NVS/web/BLE provisioning dock.

UART ASCIIv2 dòng≤256byte/CRC16/UUID32, CMD/ACK/RES/STAT; ACK không tác dụng cơ khí. Retry cùngUUID/order/payload300ms tối đa3, kết quả≤30s; cache16receipt/CAP gần nhất, STOP ưu tiên, không hàng chờ chạy muộn. RFv4 payload32byte/fixedID/STATUS-CALL-STOP/sequence percard, retry cùngframe100ms tối đa3. Bảngbyte/CRC/reason đầy đủ ở15, không duy trì hợp đồng song song tại đây.

Cloud QUEUED/SENT/DONE/FAILED/UNKNOWN/EXPIRED, không fetch SENT để thực thi lại; UUIDpayload idempotent trước state. Report physical chỉ từ UARTfresh≤3s, không fake last_seen bằngHTTP; return clear mapping đúng CAP, không ACKcloud xuốngSTM. HTTPlost claim/ESP reset báoUNKNOWN không đẩy lại. Không hứa exactly-once/durable recovery qua mấtRAM; lỗi một thẻ/command không tạo globalLOCKED.

### 12.3 UART/TFT và discovery riêng

Java–STM32F103C8–ST7789 240×320 theo [sourcev3](../STM32_HienBill/STM32F103_HienBill_v3/README.md), USART2 PA2/3/115200/8N1/binary1/JSONUTF-8/CRC16/ACK/phân trang. ST-LinkSWD khôngCOM. Giữ discovery STM32_TFT/UID96 và ESP32_SPEAKER/EFuseUID/nonce/type/wire trên hai handle theo [07 §12.6](07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026), không chọn COM/tắtTFT hoặc thêm nonce discovery dock. Build/mô phỏng không thay panel/cắm-rút thật.

## 13. Loa SePay tích hợp Java — v1 đã có happy path tới bếp

ESP32 + UART0 + MAX98357A I2S + loa, không TFT/QR; lấy SePay, đọc “Đã nhận … đồng” và gửi transaction cho Java, audio lỗi không chặn event/RPC. DOIT DevKitV1/4 MB/không PSRAM, DIN25/BCLK26/LRCLK27, ampli +5 V/GND chung, loa VO+/VO− không VO− xuống GND. UART0 TX1/RX3/logic3,3 V/115200/8N1. Discovery tự tìm COM, không giữ COM7; chỉ sau nonce/type/UID/wire hợp lệ mới gửi HELLO/STATUS. Khi phiên tiền đang giữ, pin UID và giữ kiểm tra boot/session, không chuyển lệnh/secret sang ESP khác.

Một bill chờ, khóa snapshot/tổng/`ma_xac_nhan`; chỉ một giao dịch tiền vào mới >= tổng, không cộng dồn, không dùng dư bill sau/không tự hoàn. Không yêu cầu mã bill/nội dung; có rủi ro tiền người khác đủ lớn bị ghép nhầm. Transaction ID chống dùng lại trong cửa sổ RAM, session ID chỉ nội bộ.

Chính sách v1 theo lựa chọn người dùng: ID số > baseline trong đúng tài khoản/phiên, không bank-date gate do timestamp có thể làm tròn. Người dùng chấp nhận tiền thực tế cũ đồng bộ trễ thành ID mới có thể ghép nhầm; không hứa đối soát người gửi. Baseline trước WAIT_READY, NTP/TLS và session/boot vẫn kiểm tra. Reconnect đọc bù baseline cố định; restart mất RAM chặn auto. Unknown giữ UUID/snapshot/transaction, không hủy/đổi tiền mặt/bill mới sau nhận tiền; tiền ngoài phiên không gán bill sau.

API duy nhất `https://my.sepay.vn/userapi/transactions/list`, Bearer User API token, account_number chuỗi 1–64 chữ số giữ số 0 đầu. Baseline latest1 đối chiếu tài khoản/ID, empty chặn API-ready; poll/SYNC/CLOSE since_id inclusive/limit64, không giả phân trang v2. Tiền exact VND nguyên, ID so số không cast32/float, date Việt Nam chuẩn hóa UTC để audit. Source Java và firmware cùng wire2/account_number, không bank_account_id alias. Form Java gửi Wi-Fi/token/số tài khoản; NVS cấu hình v2 phải nhập lại v1 chủ động, không chuyển UUID hoặc chép secret từ bản thử. Không đổi schema/RPC/Android/cloud logs.

TLS dùng root bundle ESP-IDF và đọc HTTP chunked; giữ ESP8266Audio1.9.7. TlsLease tuần tự hóa toàn bộ tải/giải mã/phát MP3 với API, UART/event không chờ audio. Scratch24.576 byte chung cho body API/prefix MP3, arena JSON heap8.192 byte tái sử dụng; MP3 dư cấp trang4.096 byte, cap96.000 và guard48.000 byte trước cấp trang. Tràn API/event hoặc mất phiên chặn auto, không bỏ tiền âm thầm. NVS chỉ cấu hình/mốc audio sau phát, không snapshot/bill/commit; phiên/dedup RAM không durable/exactly-once. [08](08_Loa_Chuyen_Khoan.md) là chi tiết, [07 §12.5](07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1) là wire.

## 14. Dữ liệu thực tế

| Bảng | Trách nhiệm |
|---|---|
| `danh_muc_mon` | Danh mục/thứ tự |
| `mon` | Menu danh mục/tên/giá/ảnh/hiện–ẩn |
| `bill` | Mã/ghi chú/tiền/trạng thái/mốc/UUID thao tác; thẻ NULL hiện tại |
| `chi_tiet_bill` | Bill/món/tên–giá snapshot/số lượng |
| `tien_trinh_bep` | Một hàng/bill đã thanh toán, nhận/xong/dấu kết thúc/phiên bản theo migration |

Không TheRung/LenhHeThong/CauHinh hoạt động; private.app_roles không nghiệp vụ thứ sáu. Kiểu/enum/FK/index/chữ ký bảy RPC nghiệp vụ giữ migration; hai mốc bếp không bill, snapshot bất biến. Legacy dock_state/dock_commands/epochsequence/chín RPC đã hosted có data giữ lịch sử. Mới dock_cards_simple/dock_commands_simple/bốn RPC simple có source/local proof15 §11, chưa hosted apply; chi tiết [09](09_Du_Lieu_Khai_Niem.md),15 §8. Không lưu giao dịch ngân hàng/log thiết bị vào bảng nghiệp vụ.

## 15. Phạm vi/giới hạn

Java Auth/refresh/asyncUI/menu/giỏ/UUIDsnapshot/progress/complete/history/admin/hai phương thức/cấu hình loa giữ nguyên. Không paid edit/refund/kho/nhân sự/chi nhánh/offline/DBthứhai. SePayv1 có local và happy path thật tới bếp§19, chưa mọi lỗi/tải. TFTwire1 riêng. Dock simple15 giữ CAP/CALL/STOP/chân06, source/local proof §11 nhưng chưa hosted apply/nạp; không pairing/lease/phiên/epoch hoặc recoveryengine. Cloudreceipt không bảo đảm exactly-once qua reset.

## 16. Điểm chưa chốt/chưa kiểm chứng

Happy path thủ công§11/fixHTTP401/autoSePay§19 đã có proof, không đưa lại thành chưathử. Còn packet/reconnect/heartbeat/lifecycle/retry/removal/admin/history/layouts và mấtmạng/restart/close race/late-sync/burst/quota/API-TTS-RPC/heap-stack-latency thiếu proof riêng, không mở lại IDpolicy/stack/Auth/businessschema. Dock15 đã chốt chức năng/transport/schema: việc còn lại là triển khai/testlocal/calibration/đo thật/cutover có quyền riêng, không hỏi lại pairing hoặc bắt đủ hai thẻ.

## 17. Định hướng báo cáo

Năm chương theo [11](11_Dinh_Huong_Viet_Bao_Cao.md): nền năm bảng/bảy RPC/Auth, legacy dock đã hosted chưa nghiệm thu và simple có source/local proof15 §11 nhưng chưa hosted apply/nạp phải phân biệt. Chương4 tách lịch sử/fixHTTP401/API-SQL-build/thủcông§11/autoSePay§19/discovery§20/prooflegacy14. Không gán mãđơn/tiền/bếpxong từ lượt cũ cho auto; không suy happy path/build thành mọi lỗi/hiệu năng/vật lýPASS.

## 18. Tiến độ và bước tiếp

Kết quả đã ghi nhận trước đó: launcher build SUCCESS/8 CartTest PASS; login stage mở (empty password/kitchen email guard), launcher mở/đóng exit 0, config health 200/exit 0. SQL local PostgreSQL 18.4 UTF-8 fixture Auth: 37 assertion PASS. Hosted ảnh người dùng: 17 chỉ đọc + 25 workflow PASS chứng minh JWT/ghi/quyền/idempotency/projection/tiền/ẩn/receive/done/complete backend, không hai UI hoặc Realtime. Đơn test `DH20261015-0001` complete, menu test hidden; không xóa dữ liệu. Sau fix Realtime, `mvn verify` đã ghi nhận 11 tests PASS (8 giỏ + 3 loopback WebSocket thật: gateway Bearer upgrade HTTP 401, initial snapshot/INSERT/UPDATE ended/bỏ binding lạ, rejected join không ready/snapshot, lỗi HTTP 401 không lộ secret). Loopback không thay bằng chứng hosted delivery.

**Ảnh lịch sử trước fix/chu kỳ:** Launcher trong IntelliJ, thu ngân `thungan@gmail.com` tạo `DH20261015-0002`, 05:00 15/10/2026, 7 × Mì tôm/70.000đ/không ghi chú; chờ bếp nhận, nhận/xong chưa có, Hoàn tất khóa, Realtime “Không kết nối được cập nhật trực tiếp. Đang thử lại...”. Ảnh khác xác nhận `DH20261015-0003`, 1 × Mì tôm/10.000đ. Không gán các mã này cho chu kỳ mới vì người dùng không cung cấp định danh. Hosted join/snapshot signal là bằng chứng riêng trước chu kỳ. Nhãn PAID đã sửa “Đang xác nhận…” → “Đã thanh toán”, disabled; JavaFX RAM-fixture smoke đã ghi nhận PASS, không ghi nghiệp vụ/không thay hosted UI.

**Lịch sử triển khai 04/11:** [nhật ký §16](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#16-triển-khai-java-và-esp32-ngày-04112026) ghi JavaFX/HTTPS fixture/UART injectable và firmware thời điểm đó; không dùng làm proof v1. **Hiện hành ngày10/11:** [§19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026) ghi22 Java tests PASS (5 protocol/17 coordinator), native core PASS, firmware build/nạp COM7/hash verified; RAM tĩnh119.216/327.680 byte, flash1.135.813/3.145.728 byte. API ready/tone/TTS150000/TTS10000 cùng boot,33 frame không lỗi trong chuỗi cuối, người dùng nghe rõ. Sau đó người dùng xác nhận khoản chuyển mới → loa → Java tự thanh toán → bếp nhận; không có mã đơn/số tiền mới được cung cấp. Đây không phải một lượt assistant tự chuyển tiền hoặc chứng minh mọi lỗi/hiệu năng.

Chạy JDK21/Maven/main vn.pos.Launcher, workingdirectory MayPos/java-pos hoặc run-pos.ps1/run-pos.cmd. Loa/TFT tự nhận hai role, không flagCOM/disable cũ; provisioningWi-Fi/SePay chỉ sau STATUS đúng loa. Android stack/AuthRAM khônglocalDB/MQTT/thẻ. Discovery11/11§20 chỉ build/regression/UIfixture, khôngCOM/SePay/RPChosted mới; tiềnthật§19 giữ riêng. Dock đích mởapp không claimowner/tạo phiên/reset; tựlink độc lập theo15, chưa có bảnsimple để nghiệmthu.

Chưa số đo độ trễ/tỷ lệ/ngưỡng toàn hệ thống. Bỏ MQTT bếp không tự chứng minh nhanh/nhẹ; tương lai đo riêng commit→hiển thị/nhận, xong→Java, reconnect→snapshot, phần cứng mới đo cấp→cảm biến/gọi→RF với cấu hình/số lượt thật.

## 19. Các cách hiểu sai cần tránh

- Tám bảng/hosted/Auth/RPC còn chưa chọn; dock bắt buộc trước ứng dụng: sai.
- Đợi nhận bếp để nhập đơn mới hoặc trả thẻ mới hoàn tất hiện tại: sai.
- REST tạo đơn/SQL workflow PASS chứng minh Realtime/Android/admin/history/complete UI: sai.
- Realtime ảnh cũ đã kết nối hoặc hiện vẫn lỗi chưa rõ nguyên nhân: sai. HTTP401 Bearer upgrade đã sửa, hosted join/snapshot signal PASS đã ghi nhận; chu kỳ UI mới USER-CONFIRMED không thay kiểm chứng packet/reconnect riêng.
- Public key là service_role/admin password/Java server secret; giấu nút đủ quyền: sai.
- “Chưa có bảng/RPC dock” hoặc “simple đã chạy phần cứng vì legacy đã thử”: sai. Legacy hai bảng/chín RPC đãhosted; simple hai bảng/bốn RPC có source/local proof15 §11, chưa hosted apply/nạp. Giữ dữ liệu cũ, không replay; cutover migration tiến mới chỉ retire EXECUTE authenticated chín RPC dock cũ, không business change và không tự apply.
- ACK truyền thông chứng minh cấp, không RF chứng minh không rung; stop/hết rung/trả tự complete: sai.
- Bếp xong tự gọi thẻ; phát âm loa chứng minh thanh toán; happy path thủ công hoặc local fixture tự chứng minh CK SePay/phần cứng: sai. Khối v1 đã có **bằng chứng riêng** tới bếp (§19); không vì vậy khẳng định mọi lỗi/hoàn tất bếp của lượt đó đã được kiểm chứng. Thu ngân vẫn giao món/hoàn tất.

## 20. Prompt bàn giao

> Đọc15 toàn bộ làm contract dock duy nhất,06 điện/chân,07 UARTASCIIv2/RFv4;14 chỉ lịch sử mã/proof cũ. Triển khai thay thế đồng bộ trong project hiện có: CAPservo/CALL/STOP, Gọi thủ côngJava, ESP cầu nốiSupabase↔UART, STM tựfixedID1/2. Không pairing/BIND/RELEASE/epoch/allocation/lease/phiên/start-prepare-activate hoặc nonce dock. Một thẻ thửgọi/dừng độc lập, không fake thẻ2/tiền/bill. CAP theo paid+bếpnhận/chưaended, CALLnghiệp vụ sau bếpxong, STOP không gate; return không complete và complete không cầnreturn. CAPunknown chỉneeds_check khe đó; confirmCAS là ngoại lệ sau kiểmthực, không mandatoryboot.
>
> Baseline business năm bảng/private.app_roles/bảy RPC/Auth và legacy dock_state/dock_commands/epochsequence/chín RPC đãhosted apply/provision/user thửmộtthẻ chưa nghiệmthu phải giữ. Simple dock_cards_simple/dock_commands_simple/bốnRPC đã có source/local proof15 §11, chưa hosted apply/nạp. Migrationtiếnmới không reset/replay/drop legacy hoặc đổi business; dừngclientcũ/đốisoátCAP rồi retire EXECUTE authenticated chínRPCdockcũ. Hosted/provision/backup miễnphí hoặc ngoạilệmới/nạp cần review và quyềnriêng. Không tựCOM/flash/tiền/hosted; không triển khai lại từ đầu khi chỉ còn cutover/hardware.
>
> Giữ proof thủcông§11 đủPOS–bếp–POS và autoSePay§19 chỉ tớibếpnhận, discovery§20/§16–18 lịch sử đúng phạmvi; không chạy lại để xácnhận/gán mãđơn-sốtiền-bếpxong chưa cungcấp hoặc gọi build là physicalPASS. HTTP401 đãfix, apikeyupgrade/JWTjoin-refresh/RESTJWT, AndroidNO-SOURCE không testsPASS.
>
> Thanh toán/loa/TFT/Android khôngđổi: SePayUserAPIv1/account_number/wire2, IDnumeric>baseline đúngaccount/phiên/đủmộtkhoản, khôngbankdategate; chấpnhận tiềnngườikhác/tiềncũsyncmuộn. Mộtbillchờ/UUIDsnapshot/reserve-before-RPC, unknown giữtransaction/retrycùngUUID; restart mấtRAM chặnauto. Không reset phiêncótiền chưađốisoát/gánkhoảncũ/thu lại đểtest. Giữ DIN25/BCLK26/LRCLK27/UART0/MAX98357A/TLSscratchlease và discoveryloa-TFT; khôngsecretchat/log. Ngoàichức năng/chân/luồngtiền15 phải hỏiuser, không tựthêmkhóaquảntrị.
