# Context hệ thống dự án POS F&B — hosted Supabase, phase không dock

Cập nhật tài liệu **11/11/2026**, cutover/kiểm chứng ngày **10/11**: **SePay User API v1 + account_number + UART revision 2**, không v2 song song. Người dùng đã xác nhận **khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn**. Phần cứng DIN25/BCLK26/LRCLK27/UART0/MAX98357A, board không PSRAM; tối ưu scratch API/MP3 dùng chung dưới lease. Nhật ký Java §19 là proof hiện hành; §16–18 là lịch sử trước cutover. Không reset/nạp phiên đã có tiền chưa đối chiếu, gán khoản cũ sang bill mới hoặc suy API-ready/audio riêng lẻ là cloud commit.

[Chỉ mục tài liệu](README.md) · [Context Java](../MayPos/doc/POS_Java_App_Context.md) · [Hợp đồng Supabase](../MayPos/doc/07_Dinh_Huong_Supabase_ServerPos.md)
**Cập nhật thiết kế dock 16/11/2026:** đã chốt đúng **2 thẻ con**, chưa triển khai firmware/tích hợp hoặc kiểm chứng cơ khí/RF. App hiện tại vẫn không dock; các proof thanh toán 10/11 và discovery 11/11 giữ nguyên ngày, không phải thử nghiệm mới. [06 — dock/thẻ rung](06_Dock_The_Rung.md) là nguồn chuẩn sơ đồ chân và mạch.


**Hợp đồng hiện tại:** ONLINE, một POS Java + một Android bếp; hosted Supabase project `lotjzhpkjjegffhrqvbw` là database duy nhất. Năm bảng public nghiệp vụ `danh_muc_mon`, `mon`, `bill`, `chi_tiet_bill`, `tien_trinh_bep`; `private.app_roles` kỹ thuật phân quyền `pos`, `kitchen`, `admin`, không bảng nghiệp vụ thứ sáu. Schema/RPC chính xác theo [migration](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql). Thiết kế tám bảng đã bị thay thế; hiện tại chưa có cloud logs/bảng dock/lệnh/phân bổ và không private hardware DB. Hợp đồng command Supabase tương lai còn mở, không đổi năm bảng/RPC trong cập nhật này.

Java–Android đã có chu kỳ POS–bếp–POS người dùng xác nhận [§11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). TFT hiện hành [F103C8 v3/ST7789 240×320](../STM32_HienBill/STM32F103_HienBill_v3/README.md), không F411 cũ. Từ11/11 Java tự nhận cả TFT/loa bằng nonce/type/UID trên COM bất kỳ, không COM7 cố định hoặc tắt TFT. Không dock/RF/thẻ; thanh toán thẻ NULL, đơn mới không chờ bếp/TFT ACK, hoàn tất không gate trả thẻ.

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

Một cửa hàng/quầy/bếp, thu ngân tạo đơn/chọn phương thức/giao món; tự phục vụ không loại bỏ thu ngân. Java–Android online: tiền mặt xác nhận bằng nút, chuyển khoản tự RPC sau event hợp lệ. Khối loa đã có bằng chứng phần cứng và một happy path tới bếp; dock/thẻ rung đã chốt thiết kế đúng 2 thẻ con, chưa triển khai/kiểm chứng. Màn hình khách là khối STM32/TFT riêng, không TFT/QR trên loa. Không nhiều POS/server/tenant hoặc quản trị toàn cửa hàng. [Phạm vi](02_Tong_Quan_Pham_Vi.md).

## 4. Quyết định đã chốt

Sổ quyết định đầy đủ tại [03](03_Quyet_Dinh_Da_Chot.md). D01/D02 giữ hosted/five-table/no-dock; D04/D05 dùng ESP32–USB-UART0–Java, `TIEN_MAT` xác nhận bằng nút hoặc `CHUYEN_KHOAN` tự RPC, không nút xác nhận tiền. Hợp đồng mới là SePay v1/account_number/wire2; kết quả thật theo §19, không còn “chưa phần cứng/SePay live”. D06 Android projection/nhận–xong; D19 hủy nháp RAM, phiên CK chỉ hủy/chuyển tiền mặt trước nhận tiền khi đóng rõ; D20 paid khóa nội dung; D21 hoàn tất sau bếp xong/giao món.

D03 mở triển khai UART/TFT từ 19/10/2026. D07–D18/D22–D23 về dock/thẻ là thiết kế đã chốt ngày 16/11, chưa firmware/tích hợp/kiểm chứng; ESP32 dock **riêng với ESP32 loa** lấy lệnh nhả thẻ **từ Supabase**, chuyển UART cho STM32F103C8T6 điều khiển. Hướng này thay MQTT/broker/bốn topic, không giữ chúng làm yêu cầu hiện hành. Hợp đồng command Supabase (transport, Auth/RLS, payload, ACK, retry/reconnect) chưa thiết kế/hiện thực; không nhúng `service_role` trên ESP32. Năm bảng/RPC hiện tại không đổi trong lần cập nhật tài liệu; chưa có bảng/RPC lệnh dock, nhưng không cấm thiết kế lưu lệnh Supabase về sau. D18 không chặn đơn mới hiện tại. Proof loa giữ riêng.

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

## 9. Vòng đời/lựa chọn thẻ — tương lai RAM

Đúng 2 thẻ con, mã/khe cố định, Java chọn vòng thẻ khả dụng, dock không chọn; một thẻ một đơn đang dùng. Tách cấp (`KHA_DUNG`, `GIU_CHO_DON`, `DA_CAP`), khe (có/không có thẻ/chưa rõ), rung (đang rung/đã dừng/chưa rõ), bill/lần cấp/lệnh/thứ tự; runtime chỉ RAM, không durable dedup/recovery. Stop/hết rung không thu hồi. [Dock](06_Dock_The_Rung.md).

## 10. Cấp/trả bằng cảm biến — tương lai

Cấp chỉ sau thanh toán **và bếp nhận đã lưu**, không gate app hiện tại. `CAP_THE`: `THANH_CONG` sau cảm biến rời khe; `TU_CHOI` chưa bắt đầu; `CHUA_RO_KET_QUA` giữ/chặn thẻ kiểm tra thủ công, không tự cấp lại/thay thẻ. ACK truyền thông/cơ cấu chạy không thay cảm biến; thẻ rời khe không chứng minh khách cầm. Dock không gửi `DANG_XU_LY`, Java chỉ biết chờ kết quả.

Trả thẻ: chuyển ổn định **vắng→có** của công tắc đúng khe, gắn đúng thẻ/lần cấp đang ở ngoài và **ngoài chu kỳ servo**, xác nhận trả không cần nút phụ. Công tắc không nhận diện thẻ và không phân biệt đứt dây với vắng thẻ; nhân viên phải đặt đúng khe. Có thẻ lúc boot không tự suy đã trả/khả dụng. Sự kiện trả giữ ID/lần cấp, dedup RAM trước đối chiếu lần cấp và chặn điều khiển cũ; chủ thể/đường ACK logic còn phải chốt trong hợp đồng Supabase, không tuyên bố Java ACK RAM hay cloud commit đã hiện thực. Trả không tự hoàn tất đơn; restart mất RAM phải kiểm tra thủ công.

Dock có hai servo độc lập PB6/PB7 (TIM4_CH1/CH2, chung chu kỳ khoảng 50 Hz, cần hiệu chỉnh giới hạn), hai nút PA0/PA1 **gọi thẻ tương ứng, không xác nhận trả** (cách hợp nhất thứ tự nút gọi cục bộ với điều khiển từ xa chưa chốt), hai công tắc hành trình PB10/PB11 do thẻ ấn khi cắm (COM→GND, NO→GPIO, kéo lên 10 kΩ/3,3 V, active-low và debounce), LED PB12/PB13 và buzzer PA8/TIM1_CH1 qua transistor. Một nRF24L01+ dùng SPI1 PA5/PA6/PA7, PA4 CSN mặc định cao, PB0 CE mặc định thấp, PB1 IRQ cạnh xuống EXTI1. UART dock: USART1 PA9 TX→ESP32 GPIO16 RX2, PA10 RX←GPIO17 TX2; GND chung, logic 3,3 V, đề xuất 115200/8N1 trên WROOM32/DOIT không PSRAM (WROVER có thể dành GPIO16/17 cho PSRAM); không dùng UART0 GPIO1/3 nạp/debug. Giữ SWD PA13/PA14 và NRST; chi tiết tại [06](06_Dock_The_Rung.md).

## 11. Hành vi thẻ con — tương lai

STM8–nRF24L01+ mã riêng, motor rung/còi/nút dừng, không bill/món/tiền; vẫn nhận/phản hồi RF khi rung. Gọi lúc đã dừng `DA_KICH_HOAT`, gọi lúc rung `DANG_RUNG` không kéo dài, dừng `DA_DUNG`, nút dừng/hết giờ chưa giải phóng. Không RF là `CHUA_RO_KET_QUA`, không chứng minh không rung. Phản hồi ứng dụng không phép đo motor. Thời lượng/nhịp/nơi cấu hình/thông số RF chưa chốt.

## 12. Giao tiếp hiện tại và tương lai

### 12.1 REST/RPC/Realtime

REST có RLS; writes RPC nguyên tử/idempotent theo migration, không last-write-wins client. Postgres Changes chỉ `tien_trinh_bep` INSERT/UPDATE gồm ended, không bill tiền/all-table/active-only/Broadcast custom pipeline. Android đã hiện thực projection món snapshot/số lượng/ghi chú không tiền/giá/secret. Snapshot khi mở/reconnect thay UI theo dữ liệu chính; không replay/queue/exactly-once/ACK bếp. Có mã không thay bằng chứng delivery. Android dùng SDK quản lý Phoenix/heartbeat; transport public-apikey-only upgrade, JWT join và guard ngăn reconnect tách rời sau stop. REST manual refresh tách live.

**Ảnh lịch sử trước fix/chu kỳ** ghi Realtime lỗi trong khi REST/Auth/tạo đơn thành công. `PrivateRealtimeDiagnosis` với POS thực xác định HTTP401 tại WebSocket upgrade có Bearer JWT trong HTTP `Authorization`; public-key-only/anonymous join thành công. Fix bỏ riêng header này, giữ public key URL/`apikey`, JWT join/access_token và REST JWT. `PrivateRealtimeRetry` sau fix Auth/authenticated join/`SNAPSHOT_SIGNAL`, unsubscribe/logout exit 0, không ghi nghiệp vụ. Không đổi key/RLS/migration. Chu kỳ UI mới bổ sung bằng chứng bếp tự động cập nhật và Java hoàn tất; packet INSERT/UPDATE/ended riêng, reconnect/heartbeat vẫn cần bằng chứng riêng. [Chi tiết giao tiếp](07_Giao_Tiep_He_Thong.md).

### 12.2 Lệnh dock qua Supabase — thiết kế chưa hiện thực

ESP32 dock **riêng với ESP32 loa** lấy lệnh nhả thẻ **từ Supabase**, chuyển UART cho STM32F103C8T6 điều khiển. Hướng này thay MQTT/broker/bốn topic, không giữ chúng làm yêu cầu hiện hành. Hợp đồng command Supabase (transport, Auth/RLS, payload, ACK, retry/reconnect) chưa thiết kế/hiện thực; không nhúng `service_role` trên ESP32. Năm bảng/RPC hiện tại không đổi trong lần cập nhật tài liệu; chưa có bảng/RPC lệnh dock, nhưng không cấm thiết kế lưu lệnh Supabase về sau.

Phân bổ/lần cấp/lệnh/dedup/thứ tự runtime ở RAM, không durable recovery/exactly-once sau restart. Giữ ID/payload khi retry, gọi lại chủ động dùng ID mới; gọi–dừng–gọi lại chung thứ tự tăng theo lần cấp, dừng được khi gọi chờ. Tra kết quả RAM trước deadline; deadline giới hạn bắt đầu, không hủy đã bắt đầu; kết quả muộn không đè lần mới, `TRA_THE` không expiry trong phiên. Đây là ngữ nghĩa thiết kế, không phải hợp đồng truyền Supabase đã hoàn tất. RF giữ các kết quả từ chối `SAI_LAN_CAP`, `LENH_CU`, `HET_HIEU_LUC`, `XUNG_DOT_THU_TU`, `THE_CHUA_CAP`, `THE_DA_THU_HOI`; ID cấp có thể làm mã lần cấp, không bắt buộc UUID.

### 12.3 UART/TFT hướng A; RF hoãn

Java–STM32F103C8–ST7789 240×320 dùng [source v3](../STM32_HienBill/STM32F103_HienBill_v3/README.md), USART2 PA2/PA3/115200/8N1, binary1/JSON UTF-8/CRC16/ACK/phân trang. ST-Link dùng SWD, USB–UART dùng dữ liệu; không nhầm F411 hoặc coi ST-Link là COM. Java tự nhận `STM32_TFT`/UID96 và `ESP32_SPEAKER`/EFuse UID trên hai handle khác nhau theo [07 §12.6](07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026); không chọn COM/tắt TFT. Build/mô phỏng mới không chứng minh đã nạp/cắm-rút thật; dock/RF/thẻ chưa triển khai/kiểm chứng.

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

Không `TheRung`, `LenhHeThong`, `CauHinh` hoạt động; kỹ thuật `private.app_roles` không nghiệp vụ thứ sáu. Kiểu/enum/check/FK/index/chữ ký RPC đã theo migration, không đề xuất kiểu mới. Hai mốc bếp không bill; snapshot không đổi khi menu đổi. Hiện tại không logs dock/giao dịch ngân hàng; hợp đồng command Supabase tương lai chưa thiết kế, không cấm lưu command về sau. [09](09_Du_Lieu_Khai_Niem.md).

## 15. Phạm vi/giới hạn

Java có Auth/refresh/async UI/menu/giỏ/payment UUID snapshot/progress/complete/history/admin tách Auth và hai phương thức/GUI cấu hình loa đã hiện thực. Không paid edit/refund, kho/nhân sự/chi nhánh/offline/database thứ hai. Chuyển khoản v1 đã có mã, kiểm tra local và happy path phần cứng/SePay thật tới bếp (§19); chưa đủ bằng chứng mọi trường hợp lỗi/tải dài hạn. UART/TFT theo v1; dock/RF/thẻ hoãn, trạng thái runtime dock ở RAM, chưa cloud logs/durable recovery; hợp đồng command Supabase tương lai còn mở.

## 16. Điểm chưa chốt/chưa kiểm chứng

Happy path thủ công POS–bếp–POS (§11), fix HTTP401 và happy path chuyển khoản v1 tới bếp (§19) đã có bằng chứng, không đưa lại thành việc “chưa thử”. Còn raw event/reconnect/heartbeat/lifecycle/retry/removal/admin/history/layouts chưa đủ bằng chứng riêng. Khối chuyển khoản còn cần đánh giá mất mạng/restart/đóng phiên đua tiền/tiền đồng bộ trễ/burst-tràn cửa sổ/quota/lỗi API–TTS–RPC và số đo heap/stack/độ trễ; đây là kiểm chứng còn thiếu, không mở lại quyết định v1/ID policy. UART/TFT là khối riêng, dock/RF/thẻ hoãn; không mở lại stack/hosted/Auth/schema/RPC/năm bảng.

## 17. Định hướng báo cáo

Năm chương: tổng quan; công nghệ; phân tích/thiết kế năm bảng/no dock; xây dựng/thử nghiệm theo từng lớp; kết luận theo giới hạn thật. Chương4 tách ảnh lịch sử, Java Realtime trước/sau fix, build/API/SQL, chu kỳ hoàn tất thủ công (§11) và khoản chuyển mới v1 → loa → Java tự thanh toán → bếp nhận (§19). Không gán hoàn tất bếp/mã đơn/số tiền từ lượt cũ cho lượt v1. Kết luận happy path tương ứng đã đạt theo người dùng, không suy mọi lỗi/lifecycle/reconnect/performance/phần cứng đều đã nghiệm thu. [Hướng báo cáo](11_Dinh_Huong_Viet_Bao_Cao.md).

## 18. Tiến độ và bước tiếp

Kết quả đã ghi nhận trước đó: launcher build SUCCESS/8 CartTest PASS; login stage mở (empty password/kitchen email guard), launcher mở/đóng exit 0, config health 200/exit 0. SQL local PostgreSQL 18.4 UTF-8 fixture Auth: 37 assertion PASS. Hosted ảnh người dùng: 17 chỉ đọc + 25 workflow PASS chứng minh JWT/ghi/quyền/idempotency/projection/tiền/ẩn/receive/done/complete backend, không hai UI hoặc Realtime. Đơn test `DH20261015-0001` complete, menu test hidden; không xóa dữ liệu. Sau fix Realtime, `mvn verify` đã ghi nhận 11 tests PASS (8 giỏ + 3 loopback WebSocket thật: gateway Bearer upgrade HTTP 401, initial snapshot/INSERT/UPDATE ended/bỏ binding lạ, rejected join không ready/snapshot, lỗi HTTP 401 không lộ secret). Loopback không thay bằng chứng hosted delivery.

**Ảnh lịch sử trước fix/chu kỳ:** Launcher trong IntelliJ, thu ngân `thungan@gmail.com` tạo `DH20261015-0002`, 05:00 15/10/2026, 7 × Mì tôm/70.000đ/không ghi chú; chờ bếp nhận, nhận/xong chưa có, Hoàn tất khóa, Realtime “Không kết nối được cập nhật trực tiếp. Đang thử lại...”. Ảnh khác xác nhận `DH20261015-0003`, 1 × Mì tôm/10.000đ. Không gán các mã này cho chu kỳ mới vì người dùng không cung cấp định danh. Hosted join/snapshot signal là bằng chứng riêng trước chu kỳ. Nhãn PAID đã sửa “Đang xác nhận…” → “Đã thanh toán”, disabled; JavaFX RAM-fixture smoke đã ghi nhận PASS, không ghi nghiệp vụ/không thay hosted UI.

**Lịch sử triển khai 04/11:** [nhật ký §16](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#16-triển-khai-java-và-esp32-ngày-04112026) ghi JavaFX/HTTPS fixture/UART injectable và firmware thời điểm đó; không dùng làm proof v1. **Hiện hành ngày10/11:** [§19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026) ghi22 Java tests PASS (5 protocol/17 coordinator), native core PASS, firmware build/nạp COM7/hash verified; RAM tĩnh119.216/327.680 byte, flash1.135.813/3.145.728 byte. API ready/tone/TTS150000/TTS10000 cùng boot,33 frame không lỗi trong chuỗi cuối, người dùng nghe rõ. Sau đó người dùng xác nhận khoản chuyển mới → loa → Java tự thanh toán → bếp nhận; không có mã đơn/số tiền mới được cung cấp. Đây không phải một lượt assistant tự chuyển tiền hoặc chứng minh mọi lỗi/hiệu năng.

Chạy JDK21/Maven/main `vn.pos.Launcher`, working directory `MayPos/java-pos`, hoặc `run-pos.ps1`/`run-pos.cmd` bình thường. Hai role UART đều bật và tự nhận; xóa lựa chọn COM/flag SpeakerOnly/pos.serial.port/pos.serial.enabled cũ khỏi hướng dẫn khởi chạy. GUI hiển thị COM/UID thực, chỉ provisioning Wi-Fi/SePay sau STATUS đúng loa. Android giữ stack/Auth RAM-only, không local DB/MQTT/thẻ. Ngày11/11 người dùng chọn thử/nạp board sau: lượt triển khai discovery chỉ build/regression/UI mô phỏng, không COM thật/SePay/RPC hosted; §19 tiền thật trước đó giữ riêng, kết quả discovery ở §20. Dock/RF/thẻ hoãn.

Chưa số đo độ trễ/tỷ lệ/ngưỡng toàn hệ thống. Bỏ MQTT bếp không tự chứng minh nhanh/nhẹ; tương lai đo riêng commit→hiển thị/nhận, xong→Java, reconnect→snapshot, phần cứng mới đo cấp→cảm biến/gọi→RF với cấu hình/số lượt thật.

## 19. Các cách hiểu sai cần tránh

- Tám bảng/hosted/Auth/RPC còn chưa chọn; dock bắt buộc trước ứng dụng: sai.
- Đợi nhận bếp để nhập đơn mới hoặc trả thẻ mới hoàn tất hiện tại: sai.
- REST tạo đơn/SQL workflow PASS chứng minh Realtime/Android/admin/history/complete UI: sai.
- Realtime ảnh cũ đã kết nối hoặc hiện vẫn lỗi chưa rõ nguyên nhân: sai. HTTP401 Bearer upgrade đã sửa, hosted join/snapshot signal PASS đã ghi nhận; chu kỳ UI mới USER-CONFIRMED không thay kiểm chứng packet/reconnect riêng.
- Public key là service_role/admin password/Java server secret; giấu nút đủ quyền: sai.
- Hiện tại chưa có bảng/RPC lệnh dock; không được tuyên bố ACK cloud hay durable recovery đã hiện thực. Hợp đồng Supabase tương lai còn mở, không phải lệnh cấm thiết kế lưu command.
- ACK truyền thông chứng minh cấp, không RF chứng minh không rung; stop/hết rung/trả tự complete: sai.
- Bếp xong tự gọi thẻ; phát âm loa chứng minh thanh toán; happy path thủ công hoặc local fixture tự chứng minh CK SePay/phần cứng: sai. Khối v1 đã có **bằng chứng riêng** tới bếp (§19); không vì vậy khẳng định mọi lỗi/hoàn tất bếp của lượt đó đã được kiểm chứng. Thu ngân vẫn giao món/hoàn tất.

## 20. Prompt bàn giao

> Viết báo cáo theo hosted Supabase năm bảng, Java–Android không dock. Tách USER-CONFIRMED chu kỳ tiền thủ công → bếp tự cập nhật → bếp xong → Java hoàn tất (§11) và khoản chuyển mới v1 → loa đọc → Java tự thanh toán → bếp nhận (§19). Không lặp lại để xác nhận, không gán mã đơn/số tiền/hoàn tất bếp/thiết bị/số đo chưa cung cấp cho lượt v1. Giữ HTTP401 đã sửa, public apikey upgrade/JWT join-refresh/REST JWT. SQL37/hosted17+25/Java11 cũ và Java22/native/firmware v1 là kết quả từng lớp, không full-suite mới; Android NO-SOURCE không tests PASS. Còn packet/reconnect/offline/lifecycle/retry/removal/admin/history/layouts/quota/tải/heap/stack/độ trễ; không nói mọi phần cứng/SePay live đều chưa thử.
>
> Giữ User API v1, Java/ESP32 wire revision2/account_number, không fallback v2/tự đổi UUID. ID số > baseline/đúng tài khoản và phiên/đủ một giao dịch, không bank-date gate; chấp nhận tiền người khác/tiền cũ đồng bộ trễ thành ID mới. Clock vẫn cần TLS/phiên. Một bill chờ/UUID/snapshot, đọc bù hữu hạn; unknown giữ giao dịch, restart mất RAM chặn auto. Không reset/nạp phiên có tiền chưa đối chiếu, gán khoản cũ sang bill mới/thu lại để thử. Giữ DIN25/BCLK26/LRCLK27/UART0/MAX98357A, scratch API/MP3 dưới lease xuyên decoder. §16–18 lịch sử, §19 proof v1; API-ready/audio không tự là receipt cloud. Không đổi schema/RPC/Android/dock hoặc ghi hosted ngoài quyền.
