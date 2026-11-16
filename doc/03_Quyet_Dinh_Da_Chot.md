# Sổ quyết định đã chốt và ranh giới triển khai

[Chỉ mục](README.md) · [Context](POS_FB_System_Context.md) · [Điểm mở](10_Diem_Chua_Chot.md)

**Cập nhật thiết kế dock 16/11/2026:** đã chốt đúng **2 thẻ con**, chưa triển khai firmware/tích hợp hoặc kiểm chứng cơ khí/RF. App hiện tại vẫn không dock; các proof thanh toán 10/11 và discovery 11/11 giữ nguyên ngày, không phải thử nghiệm mới. [06 — dock/thẻ rung](06_Dock_The_Rung.md) là nguồn chuẩn sơ đồ chân và mạch.

Cập nhật tài liệu 11/11/2026. SePay User API v1/UART revision 2 là thiết kế duy nhất hiện hành. Kiểm chứng ngày 10/11 và **người dùng xác nhận khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn** ở [nhật ký §19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026). Không có mã đơn/số tiền mới được cung cấp, không suy thành bếp xong/Java hoàn tất hoặc mọi tình huống PASS. Giữ schema/RPC năm bảng và Android; §16–18 là lịch sử, không proof hiện hành.

## Quyết định hiện hành

- ONLINE, một POS Java + một Android bếp; **hosted Supabase project `lotjzhpkjjegffhrqvbw` là database nghiệp vụ duy nhất**. Không MySQL/SQLite/local backend DB, offline engine, ghi kép hoặc MQTT bếp.
- Năm bảng public `danh_muc_mon`, `mon`, `bill`, `chi_tiet_bill`, `tien_trinh_bep`; `private.app_roles` kỹ thuật, không bảng nghiệp vụ thứ sáu. [Migration](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql) là hợp đồng schema/RPC thực tế.
- Đọc REST có RLS, ghi RPC nguyên tử/idempotent kiểm tra quyền/transition ở server. Supabase Auth/JWT với vai trò `pos`, `kitchen`, `admin`; key publishable không phải secret hoặc quyền admin.
- Giai đoạn **không dock**: thanh toán với thẻ NULL, thành công cho phép đơn mới ngay không đợi nhận bếp; hoàn tất sau bếp xong + thu ngân chủ động giao món, không gate trả thẻ/nút thẻ giả.
- Nháp chỉ RAM, hủy nháp không bill hủy cloud; paid không sửa/không RPC hủy paid. Giữ snapshot giá/tên Java gửi, không bắt refetch giá. UUID `ma_xac_nhan` đóng băng; pending/unknown giữ UUID/snapshot và transaction SePay đã dành riêng, retry cùng danh tính, không bill mới/hủy/chuyển tiền mặt khi đã nhận tiền hoặc kết quả chưa rõ. Hủy/chuyển tiền mặt chỉ trước nhận tiền với kết quả đóng phiên rõ, tiền muộn không áp bill khác.
- Android Kotlin/Compose đã hiện thực projection hạn chế, tự RPC nhận sau full ready-frame và xác nhận xong thủ công. Một chu kỳ UI bình thường đã được người dùng xác nhận thành công đến Java hoàn tất; [mục 11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Hai mốc nhận/xong chỉ `tien_trinh_bep`, không `bill`; không suy ra đã kiểm tra riêng packet/readiness/lifecycle.
- Postgres Changes chỉ `tien_trinh_bep`, INSERT/UPDATE kể cả kết thúc; không active-only subscription. Snapshot mở/reconnect là đối chiếu, không replay/exactly-once.
- Java dùng JavaFX/Maven/Jackson/JDK HTTP và WebSocket; JavaServerPos là vai trò app, không HTTP server trung gian. Mật khẩu/accessToken/refreshToken/phiên ở RAM. Quản trị menu đăng nhập admin tách biệt, không key quản trị tự chế thay Auth.
- Ranh giới lưu trữ loa: NVS chỉ Wi-Fi/token User API/account_number và mốc audio; session/snapshot/dedup/event ở RAM. Không transaction database thiết bị hoặc log cloud; mốc audio không phải receipt RPC. TLS API và tải/phát MP3 dùng mutex/scratch RAM chung hữu hạn, UART/event không chờ playback; poll 6 giây không là SLA. Không thêm schema/RPC/Android hoặc durable recovery.

## Truy vết D01–D23

| Mã | Nội dung và phạm vi hiện nay |
|---|---|
| D01 | Java UI điều phối; hosted Supabase-only, năm bảng, không dock hiện tại |
| D02 | Thu ngân tạo/thu tiền/theo dõi/hoàn tất; chọn/cấp/gọi/dừng thẻ hoãn |
| D03 | TFT hiện hành **STM32F103C8/ST7789 240×320**, source [v3](../STM32_HienBill/STM32F103_HienBill_v3/README.md). UART USART2/115200/8N1, binaryv1/UTF-8/CRC/ACK/phân trang; Java tự nhận `STM32_TFT`/UID96 trên COM bất kỳ. Không dùng F411/172×320 hoặc COM7 cố định cũ |
| D04 | SePay User API v1 → DOIT ESP32 DevKit4 MB không PSRAM → MAX98357A/I2S/loa; UART0/wire2 tới Java. account_number chuỗi chữ số giữ số0 đầu, không UUID/v2 fallback. DIN25/BCLK26/LRCLK27, +5 V/GND chung, loa cầu BTL. Java tự nhận `ESP32_SPEAKER`/EFuse UID cùng lúc TFT, không chọn COM/tắt TFT; phiên tiền pin đúng UID. Hợp đồng [08](08_Loa_Chuyen_Khoan.md)/[discovery](07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026); proof tiền v1 §19, không tự là proof discovery |
| D05 | Tiền mặt giữ nút xác nhận; chuyển khoản tự RPC hiện có sau **một** transaction tiền vào đúng tài khoản/phiên, ID số > baseline và >= tổng. Baseline latest1 phải xác minh được account; empty không sẵn sàng, đọc bù hữu hạn fail-closed khi tràn. Không bank-date >= opened_at gate; giờ Việt Nam → UTC chỉ audit, thứ tự theo ID số. Chấp nhận tiền người khác và khoản ngân hàng cũ đồng bộ trễ thành ID mới có thể ghép nhầm; không xác minh người gửi/nội dung. Một bill, no-sum/no-dư/no-refund; reserve-before-RPC, unknown retry cùng UUID/snapshot/transaction, COMMITTED recovery; restart mất phiên chặn auto. [Luồng](05_Luong_Nghiep_Vu_Trang_Thai_Don.md)/[08](08_Loa_Chuyen_Khoan.md) |
| D06 | Android bếp qua projection + RPC nhận/xong; một chu kỳ UI POS–bếp–POS đã được người dùng xác nhận |
| D07 | Đã chốt thiết kế: ESP32 dock lấy lệnh từ Supabase, thay MQTT/broker/topic; hợp đồng còn mở |
| D08 | Tương lai: dock/điều khiển thẻ là một khối STM32–ESP32 |
| D09 | ESP32 dock riêng loa; UART USART1 STM32 PA9/PA10 ↔ ESP32 GPIO16/17, đề xuất 115200/8N1; chi tiết [06](06_Dock_The_Rung.md) |
| D10 | Đúng hai thẻ/khe cố định, nhân viên đặt đúng; công tắc không nhận diện thẻ |
| D11 | Tương lai: Java chọn vòng thẻ khả dụng, dock không chọn |
| D12 | Tương lai: dock không sạc |
| D13 | Tương lai: cảm biến xác nhận cấp/trả |
| D14 | Trả bằng chuyển ổn định vắng→có ngoài chu kỳ servo, đúng lần cấp; PA0/PA1 gọi thẻ, không nút trả |
| D15 | Tương lai: STM8–nRF24L01+, mã riêng, motor/còi/nút dừng |
| D16 | Tương lai: thời gian rung cấu hình, gọi lúc đang rung không kéo dài |
| D17 | Tương lai: POS dừng qua dock |
| D18 | Chỉ tương lai: cấp sau thanh toán và bếp thực sự nhận; không cản tạo đơn mới hiện tại |
| D19 | Hủy nháp RAM, không bill hủy cloud; phiên CK chỉ hủy/chuyển tiền mặt trước nhận tiền và sau kết quả đóng rõ; không khi đã nhận tiền/RPC unknown, tiền muộn không gán bill sau |
| D20 | Paid khóa món/số lượng/giá/ghi chú |
| D21 | Hiện tại: bếp xong + thu ngân hoàn tất; tương lai bổ sung thu hồi trước giao món |
| D22 | Không pin/kẹt cơ khí |
| D23 | Chỉ tương lai: không gán trùng, số khả dụng, không popup hết thẻ |

## Ngữ nghĩa phần cứng được giữ, không cloud persistence

Tiêu đề giữ để không đổi anchor cũ: hiện tại chưa có cloud persistence dock; không phải lệnh cấm thiết kế command Supabase tương lai.

ESP32 dock **riêng với ESP32 loa** lấy lệnh nhả thẻ **từ Supabase**, chuyển UART cho STM32F103C8T6 điều khiển. Hướng này thay MQTT/broker/bốn topic, không giữ chúng làm yêu cầu hiện hành. Hợp đồng command Supabase (transport, Auth/RLS, payload, ACK, retry/reconnect) chưa thiết kế/hiện thực; không nhúng `service_role` trên ESP32. Năm bảng/RPC hiện tại không đổi trong lần cập nhật tài liệu; chưa có bảng/RPC lệnh dock, nhưng không cấm thiết kế lưu lệnh Supabase về sau.

Dock có hai servo độc lập PB6/PB7 (TIM4_CH1/CH2, chung chu kỳ khoảng 50 Hz, cần hiệu chỉnh giới hạn), hai nút PA0/PA1 **gọi thẻ tương ứng, không xác nhận trả** (cách hợp nhất thứ tự nút gọi cục bộ với điều khiển từ xa chưa chốt), hai công tắc hành trình PB10/PB11 do thẻ ấn khi cắm (COM→GND, NO→GPIO, kéo lên 10 kΩ/3,3 V, active-low và debounce), LED PB12/PB13 và buzzer PA8/TIM1_CH1 qua transistor. Một nRF24L01+ dùng SPI1 PA5/PA6/PA7, PA4 CSN mặc định cao, PB0 CE mặc định thấp, PB1 IRQ cạnh xuống EXTI1. UART dock: USART1 PA9 TX→ESP32 GPIO16 RX2, PA10 RX←GPIO17 TX2; GND chung, logic 3,3 V, đề xuất 115200/8N1 trên WROOM32/DOIT không PSRAM (WROVER có thể dành GPIO16/17 cho PSRAM); không dùng UART0 GPIO1/3 nạp/debug. Giữ SWD PA13/PA14 và NRST; chi tiết tại [06](06_Dock_The_Rung.md).

Phân bổ/lần cấp/lệnh/dedup/thứ tự runtime ở RAM, không durable recovery/exactly-once sau restart. Giữ ID/payload khi retry, gọi lại chủ động dùng ID mới; gọi–dừng–gọi lại chung thứ tự tăng theo lần cấp, dừng được khi gọi chờ. Tra kết quả RAM trước deadline; deadline giới hạn bắt đầu, không hủy đã bắt đầu; kết quả muộn không đè lần mới, `TRA_THE` không expiry trong phiên. Đây là ngữ nghĩa thiết kế, không phải hợp đồng truyền Supabase đã hoàn tất.

Java chọn vòng trong đúng hai thẻ khả dụng, dock không tự chọn; một thẻ một đơn. Cấp sau thanh toán **và bếp nhận đã lưu**, thành công chỉ sau cảm biến rời khe; ACK truyền thông/cơ cấu chạy không thay cảm biến, rời khe không chứng minh khách cầm. Cấp chưa rõ giữ/chặn thẻ kiểm tra thủ công, không tự cấp lại/thay thẻ. Thu ngân chủ động gọi sau bếp xong; dừng/hết rung không thu hồi. Gate thẻ tương lai không áp dụng app hiện tại.

Trả thẻ: chuyển ổn định **vắng→có** của công tắc đúng khe, gắn đúng thẻ/lần cấp đang ở ngoài và **ngoài chu kỳ servo**, xác nhận trả không cần nút phụ. Công tắc không nhận diện thẻ và không phân biệt đứt dây với vắng thẻ; nhân viên phải đặt đúng khe. Có thẻ lúc boot không tự suy đã trả/khả dụng. Sự kiện trả giữ ID/lần cấp, dedup RAM trước đối chiếu lần cấp và chặn điều khiển cũ; chủ thể/đường ACK logic còn phải chốt trong hợp đồng Supabase, không tuyên bố Java ACK RAM hay cloud commit đã hiện thực. Trả không tự hoàn tất đơn; restart mất RAM phải kiểm tra thủ công. Gọi trả `DA_KICH_HOAT`/`DANG_RUNG`, dừng `DA_DUNG`; không nghe RF là chưa rõ.

## Trạng thái bằng chứng

Ảnh trước fix `DH20261015-0002` (7 Mì tôm/70.000đ, Realtime lỗi) và ảnh `DH20261015-0003` (1 Mì tôm/10.000đ) là bằng chứng lịch sử trước chu kỳ. HTTP401 do Bearer upgrade đã sửa, giữ public key URL/`apikey`, JWT join/refresh và REST JWT; hosted authenticated join/`SNAPSHOT_SIGNAL`, unsubscribe/logout exit 0 đã ghi nhận, không ghi nghiệp vụ. **Chu kỳ thủ công lịch sử USER-CONFIRMED:** Java xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp làm xong → Java “Đã giao món, hoàn tất”. Không cung cấp order ID cho chu kỳ này. [Mục 11 — bằng chứng và giới hạn](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Packet INSERT/UPDATE/ended riêng, reconnect/heartbeat, offline/rotation/retry trùng, gỡ đơn Android và admin/lịch sử vẫn cần bằng chứng riêng. Phần cứng/API/âm thanh và happy path auto v1 đã có bằng chứng §19 nêu ở đầu tài liệu, không suy chúng chứng minh dock/thẻ.
