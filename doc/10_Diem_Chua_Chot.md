# Điểm còn thiếu, chưa kiểm chứng và quyết định tương lai

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Kế hoạch](12_Ke_Hoach_Tich_Hop_Danh_Gia.md)

**Dock19/11/2026:** [15](15_Dac_Ta_Dock_Don_Gian.md) đã chốt bản đơn giản, chưa có code/chưa apply. [14](14_Dac_Ta_Trien_Khai_Dock_STM32_ESP32_Java.md) chỉ giữ lịch sử source/build/tests cũ. Baseline legacy hai bảng/chín RPC/epoch sequence đã hosted apply/provision và người dùng thử một thẻ, chưa nghiệm thu; không đưa trở lại thành việc “chưa apply” hoặc suy thành PASS bản mới.

Cập nhật bằng chứng thanh toán giữ ngày11/11/2026; kết quả cutover ngày10/11 tại [nhật ký §19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026), không phải lượt thử mới. Giữ ONLINE/hosted Supabase/năm bảng/Auth/bảy RPC nghiệp vụ, một POS/một bếp. SePay User API v1/UART revision2 đã có source, build/nạp và API/audio thật; người dùng xác nhận khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận. Vẫn thiếu proof riêng lỗi/giới hạn bên dưới. §16–18 là lịch sử, không tự đổi thanh toán/Android hoặc yêu cầu lặp lại chu kỳ để xác minh.

## 16. Việc hiện tại cần làm rõ/hoàn thành

| Nhóm | Tình trạng và bằng chứng còn thiếu |
|---|---|
| **Happy path thủ công trước đây** | USER-CONFIRMED một chu kỳ Java xác nhận nhận tiền thủ công → bếp tự động cập nhật đơn → bếp làm xong → Java “Đã giao món, hoàn tất”; [mục 11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không dùng mốc này làm proof auto SePay |
| **Happy path tự thanh toán mới** | USER-CONFIRMED khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận tại §19. Không có mã đơn/số tiền mới; không suy bếp đã làm xong hoặc thu ngân hoàn tất cho lượt này |
| Realtime còn lại | Handshake HTTP401 đã sửa; hosted join/snapshot signal và 11 Java tests PASS đã ghi nhận. Còn packet INSERT/UPDATE/ended riêng, reconnect/snapshot UI, heartbeat dài hạn; không suy ra số đo latency |
| Android còn lại | Offline/mất mạng, background/rotation/process death, retry trùng, gỡ đơn kết thúc và layout chưa được xác nhận riêng. `NO-SOURCE` không tests PASS; không yêu cầu lặp lại chu kỳ đã báo |
| Phạm vi bằng chứng | Hai mốc người dùng xác nhận riêng nêu trên không có trace/số đo đầy đủ; không gán định danh/tiền của đơn cũ vào lượt mới, không suy ra mọi UI hoặc nghiệm thu toàn dự án |
| UI Java còn lại | Lịch sử/lọc ngày/chi tiết, quản trị menu/danh mục/hiện–ẩn/ảnh local, giữ draft khi chuyển tiến độ cần bằng chứng UI nếu nghiệm thu; không tuyên bố admin đã tạo món |
| Phân phối/vận hành | Maven/JAR chưa phải installer bundled JRE; backup/vận hành hosted và tiêu chí nghiệm thu/đo lường chưa có dữ liệu đầy đủ |

Public API key đã có trong cấu hình Java/dùng chung; không cần xin lại secret/mật khẩu từ người dùng. Chẩn đoán dùng JWT ở máy người vận hành, không đưa password/accessToken/refreshToken vào chat/log công khai. Không chạy lại quan sát người dùng để “xác nhận” khi cập nhật docs.

## Thanh toán/loa: đã có mã theo thiết kế chốt, không hỏi lại

- Java chọn `TIEN_MAT` hoặc `CHUYEN_KHOAN`: tiền mặt giữ nút xác nhận nhận tiền; chuyển khoản không có nút đó, Java tự gọi RPC hiện hành sau transaction hợp lệ ESP32 gửi qua USB-UART. Schema/RPC giữ nguyên; phương thức/state phiên thuộc Java, không mặc định có cột mới.
- Chỉ một bill chờ; khóa snapshot/tổng và `ma_xac_nhan`. Một giao dịch tiền vào mới `>=` tổng mới đủ tiền; không cộng dồn, không dùng tiền dư bill sau/không tự hoàn.
- Không yêu cầu mã bill trong nội dung chuyển khoản; session ID nội bộ không phải mã khách nhập. Người dùng **chấp nhận rủi ro khoản tiền của người khác đủ lớn bị ghép nhầm**; không còn điểm chờ quyết định “có bắt buộc đối chiếu mã bill không”.
- Mở phiên chỉ báo sẵn sàng sau baseline latest1 đối chiếu đúng `account_number`; empty → `API_ACCOUNT_UNVERIFIED`, không yêu cầu chuyển tiền để vượt chặn. Auto dùng **ID số > baseline + đúng tài khoản/phiên + đủ tiền**, không gate bank date `>= opened_at`: quan sát ngân hàng 22:05:00 trong khi UI mở 22:05:15. Bank date giờ Việt Nam → UTC chỉ audit, không sắp thứ tự; ID so số nguyên dạng chuỗi, không lexicographic/cast32.
- Baseline phiên cố định, đọc `since_id` bao gồm mốc với `limit=64`, loại mốc/trùng ở client. **Tiền thực tế cũ được SePay đồng bộ trễ thành ID mới có thể trả bill** theo rủi ro người dùng đã chấp nhận; baseline không chứng minh thời điểm thực, người gửi hay nội dung.
- Mất WiFi/UART giữ bill và phiên; reconnect đọc bù đúng phiên, không lấy mỗi bản ghi mới nhất. Restart mất phiên thì chặn tự gán, kiểm tra thủ công ngoài auto.
- Reserve transaction trước RPC; pending/unknown giữ UUID/snapshot và transaction đã dành riêng, retry cùng danh tính; không bill mới/hủy/chuyển tiền mặt. `COMMITTED` chỉ sau receipt RPC; ACK thất lạc được gửi lại đúng boot/phiên, không RPC mới. Hủy/chuyển tiền mặt chỉ trước nhận tiền và sau `WAIT_CLOSED received_state=NONE`; kết quả đóng pending/unknown vẫn khóa. Ranh giới đóng không bảo đảm ngân hàng hết đồng bộ trễ; trường hợp không phân loại chắc phải kiểm tra thủ công.
- Loa ESP32 UART0/MAX98357A, JSON-LF/wire2, khác SePay v1; TFT **F103C8 v3/240×320** là khối khác dùng binary1. Từ11/11 tự nhận nonce/type/UID/wire trên COM bất kỳ; không cấu hình COM7/tắt TFT. Một owner/handle, phiên loa chỉ nối lại UID đã pin và kiểm boot/session, không chuyển lệnh/secret sang ESP khác. NVS cấu hình/audio marker, phiên/snapshot/dedup và Auth RAM-only; audio không xác nhận cloud commit. Discovery thật/cắm-rút/nạp lại do người dùng chọn thử sau.
- API duy nhất `https://my.sepay.vn/userapi/transactions/list`, Bearer User API token, `account_number` là chuỗi chữ số giữ số 0 đầu, không `bank_account_id` UUID. Không giữ v2 như lựa chọn song song. Test_LoaESP32 là mốc tham khảo, không phải hợp đồng bill/UART hoặc bằng chứng tích hợp hiện hành.

### Phần thanh toán/loa còn cần xác minh

| Nhóm | Bằng chứng thực tế còn thiếu sau triển khai mã |
|---|---|
| SePay thực tế | V1/account_number và một happy path auto được người dùng xác nhận tại §19; còn quota/429, burst, tiền đồng bộ trễ và tái kết nối khi có tiền |
| Mốc phiên/ID/tiền | Tests local đã có rounded bank date, numeric-ID order, tài khoản giữ số 0 đầu, exact money; còn bằng chứng live riêng cho ID tăng không theo ngày/so chuỗi, hai ID cùng giờ, `.00` không float/làm tròn. Bỏ bank-date gate là quyết định đã chốt, không phải điểm chờ chọn lại |
| Cửa sổ hữu hạn | Chạm 64 dòng kể cả mốc/tiền ra, body API vượt 24.575 byte hoặc tràn 32 event/phiên phải fail-closed, không nâng cursor/bỏ tiền âm thầm. Còn proof burst/saturation/đọc bù thực; không hứa cửa sổ RAM vô hạn |
| UART/Wi-Fi/restart | Native UART/API/audio thật đã chạy và có happy path mới; còn proof rút UART/mất Wi-Fi, SYNC gửi event trước kết quả cuối, đổi boot/mất phiên chặn auto. NVS cấu hình/audio không phục hồi phiên thanh toán hoặc dedup qua restart |
| Model/chân/nguồn | DOIT ESP32 4 MB không PSRAM, UART0, DIN25/BCLK26/LRCLK27/MAX98357A +5 V/GND chung. Loa giữa VO+/VO−, không nối VO− xuống GND. Người dùng nghe tone/hai câu TTS; chưa đo nguồn/âm lượng |
| Audio/tài nguyên | Chuỗi API → tone → hai TTS cùng boot đã OK; TLS API và tải/phát MP3 dùng mutex, UART/event không đợi audio. Scratch 24.576 byte dùng chung, JSON heap 8.192 byte tái dùng, MP3 cap96.000/trang4.096/guard48.000; còn tải kéo dài, heap/stack tối thiểu, lỗi mạng/TTS/queue/checkpoint khi có tiền. Poll 6 giây không SLA |
| Java/RPC | Một happy path v1 tới bếp nhận đã USER-CONFIRMED; còn proof live reserve/unknown/retry cùng UUID, COMMITTED ACK recovery, close race/NONE, restart/burst. Không suy tests local hoặc một chu kỳ là mọi lỗi PASS |

Nguồn hiện hành: [07 — giao thức UART](07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1), [08 — hợp đồng loa](08_Loa_Chuyen_Khoan.md), [nhật ký §19 — kết quả từng lớp](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026) và source được dẫn tại đó; không phải `.ino` có `transactions[0]`, dedup theo ngày, `Audio.connecttospeech` hoặc TFT. TLS xác minh root bundle/dechunk, ESP8266Audio 1.9.7 giải mã MP3 hữu hạn trong RAM, không LittleFS. Cơ chế/timing/chân không tự chứng minh mọi trường hợp thực tế. Kế hoạch còn lại tại [12](12_Ke_Hoach_Tich_Hop_Danh_Gia.md).

## Dock đơn giản đã chốt và kiểm chứng TFT riêng

Nguồn hành vi duy nhất là [15](15_Dac_Ta_Dock_Don_Gian.md): giữ CAP bằng servo/CALL/STOP, Gọi do nhân viên Java bấm, hai STM8 fixed ID1/2 tự link. Không pairing/BIND/RELEASE, epoch/allocation, owner lease, phiên cloud hoặc start/prepare/activate. Thẻ2 vắng không chặn thẻ1. ESP32 riêng chỉ polling Supabase↔UART ASCII v2; STM32 tự RFv4, servo/cảm biến/nút nonblocking. Hai bảng mới `dock_cards_simple`/`dock_commands_simple` và bốn RPC simple đã có source/local proof tại15 §11, chưa hosted apply; không hỏi lại chọn schema/transport. Còn quyền cutover và kiểm chứng phần cứng, không phải triển khai lại từ đầu.

Giữ chân/điện ở [06](06_Dock_The_Rung.md): STM32F103C8T6, nRF SPI1, PA0/PA1 gọi fixed ID, PB10/PB11 active-low, PB6/PB7 servo TIM4 period20ms, PB12/PB13 LED, PA8 active buzzer qua transistor; UART USART1 PA9/PA10↔ESP UART2 GPIO16/17. Thẻ STM8S103F3P6 giữ PD4 dừng, PD3 NPN chung motor/còi, PC3 WS2812B, SPI PC5/6/7, CSN PC4/CE PD2, SWIM/NRST; pin1S/báo pin phần cứng, không thêm ADC. Nhịp200/200ms, hard cap30giây, gọi đang rung không gia hạn, resetOFF.

| Nhóm | Việc còn triển khai/kiểm chứng, không phải lựa chọn lại |
|---|---|
| SQL/Auth/cutover | Migration tiến mới cho hai bảng/bốn RPC simple; upgrade local có business+legacy rows, giữ năm bảng/bảy RPC/grants/sequence/publication. Dừng dock cũ, đối soát CAP cũ, chỉ retire EXECUTE authenticated chín RPC dock cũ; không drop/replay dữ liệu. Hosted cần review/drift/backup miễn phí hoặc ngoại lệ mới và quyền riêng |
| Java/nghiệp vụ | Cấp bill paid/chưa ended/bếp đã nhận; Gọi thủ công sau bếp xong, Dừng không cần bếp xong. Panel Thử gọi1/2 billNULL khi không gắn khách, Dừng theo ID; bỏ UI/caller start/prepare/activate và khóa toàn dock |
| Servo/cơ khí | Đo xung/hold/retract/settle từng khe, bỏ exit_timeout; calibrated=false trước đo. Một chu kỳ dưới29000ms rồi PWM OFF/DONE, Chờ lấy thẻ không deadline. User xác nhận công tắc chỉ hở khi rút, cần kiểm thực tế; không đẩy lại khi chưa lấy/unknown |
| Công tắc/nút | Debounce sensor30ms/nhả PD4 20ms đã chọn; cần thử lắp đặt/nhiễu. Công tắc không nhận diện thẻ hoặc phân biệt đứt dây với vắng; local CALL không đòi OUT/cloud |
| UART/RF | Thay đồng bộ UART ASCIIv2 CRC16/UUID và RFv4 fixed ID theo15 §6–7; không fallback phiên cũ. Thử CRC/overflow/retry/STOP ưu tiên, tự STATUS từng thẻ, mất thẻ2/reset, reply RF thật và motor |
| Reset/return | ESP không replay SENT; UNKNOWN CAP giữ mapping/needs_check riêng khe, không khóa vì CALL/STOP unknown. Return báo UUID CAP qua STAT, cloud clear đúng ID không RETURN_ACK xuống STM. Confirm CAS là ngoại lệ sau kiểm thực tế, không mandatory boot |
| Điện/LED/thẻ | Đối chiếu rail STM8/WS2812B/ngưỡng DATA, đo timing/nguồn/motor/còi/nút dưới RF; giữ driver TIM2. Không bịa điện áp, calibration hoặc màu để pair |
| Nguồn dock | Đo stall servo/đường cấp/lọc/tụ/nhiễu; không lấy từ GPIO/rail MCU, không đồng nhất buzzer với MAX98357A loa |
| TFT/UART riêng | [Firmware v3](../STM32_HienBill/STM32F103_HienBill_v3/README.md), wire1/discovery giữ nguyên. Cần board/cắm-rút/ảnh panel riêng; không mở lại geometry hoặc COM7 |

Không còn câu hỏi chức năng dock trong phạm vi15. Chỉ hỏi user nếu cần đổi chức năng/chân/luồng tiền ngoài hợp đồng hoặc lựa chọn quyền/backup cho lượt hosted tương lai; không dựng thêm thủ tục đăng ký. Source/proof RFv3 và dock14 thuộc bản legacy, không chứng minh RFv4/simple hoặc nghiệm thu vật lý.

## Giới hạn và cách dùng

Không RPC hủy paid/hoàn tiền/sửa sau thanh toán. Happy path v1/audio/Java tới bếp đã được người dùng xác nhận ở §19, không suy mọi lỗi/tải đều PASS. In bill/QR/cảm ứng, nhiều POS/bếp/chi nhánh/offline/recovery phân tán ngoài phạm vi; không thêm cloud device logs hoặc benchmark giả. Chỉ hỏi lựa chọn thật sự thiếu, không yêu cầu lặp lại bằng chứng đã đủ.
