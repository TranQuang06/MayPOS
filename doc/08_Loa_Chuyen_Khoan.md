# Loa chuyển khoản ESP32 — tích hợp Java qua UART

[Chỉ mục](README.md) · [Luồng thanh toán](05_Luong_Nghiep_Vu_Trang_Thai_Don.md) · [Giao tiếp](07_Giao_Tiep_He_Thong.md) · [Điểm mở](10_Diem_Chua_Chot.md)

Cập nhật tài liệu **11/11/2026** theo cutover và kiểm chứng ngày 10/11: dùng **SePay User API v1 theo Test_LoaESP32**, `account_number` và UART revision 2, không giữ v2 song song. Sau sửa chính sách ghép ID và bộ nhớ audio, **người dùng đã xác nhận khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn**. Nhật ký Java [§19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026) là bằng chứng hiện hành; §16–18 là lịch sử trước cutover, không đổi nhãn thành proof v1. Bản thử độc lập là mốc phần cứng/API, không thay nguồn firmware tích hợp.

## 1. Phạm vi và quyết định đã chốt

- Java cho chọn **Tiền mặt** hoặc **Chuyển khoản**. Tiền mặt giữ thao tác thu ngân xác nhận đã nhận tiền. Chuyển khoản không có thao tác xác nhận tiền thủ công: Java tự gọi luồng RPC thanh toán khi nhận giao dịch hợp lệ.
- Chỉ một bill chờ chuyển khoản trên một POS tại một thời điểm; đóng băng món, giá, số lượng, ghi chú, tổng tiền và `ma_xac_nhan` trước mở phiên chờ. Không sửa giỏ khi đang chờ.
- Một giao dịch tiền vào mới, đúng tài khoản nhận và có số tiền **lớn hơn hoặc bằng tổng bill** là đủ. Không cộng dồn nhiều giao dịch nhỏ; không dùng tiền dư cho bill khác; không tự hoàn tiền.
- Không yêu cầu khách nhập mã bill/nội dung đối chiếu. `session_id` UART và định danh giao dịch SePay chỉ là nhận diện kỹ thuật, không phải mã bill khách phải nhập.
- **Rủi ro được người dùng chấp nhận:** tiền của người khác hoặc tiền thực tế cũ được SePay đồng bộ trễ thành ID mới sau baseline có thể bị ghép vào bill. So số tiền/ID không chứng minh người chuyển, mục đích hoặc thời điểm chuyển thực tế. Một bill chờ chỉ giảm nhầm, không loại bỏ rủi ro.
- Sau giao dịch hợp lệ, Java lưu bill/chi tiết/tiến trình bếp bằng RPC nguyên tử hiện có. Chỉ khi lưu thành công mới báo thanh toán thành công và mở giỏ mới; Android nhận đơn theo luồng hiện có. ESP32 không gửi trực tiếp tới bếp hay Supabase.
- Tích hợp loa không thay đổi nghiệp vụ giao món/hoàn tất, không điều khiển dock/RF/thẻ hoặc thanh toán offline. Dock là khối riêng theo [15](15_Dac_Ta_Dock_Don_Gian.md), không thay luồng loa/thanh toán này.

## 2. Phần cứng và phân công

| Thành phần | Trách nhiệm thiết kế |
|---|---|
| ESP32 | Wi-Fi, HTTPS tới SePay, nhận diện giao dịch, UART hai chiều, tạo âm thanh I2S |
| MAX98357A + loa | Nhận I2S từ ESP32 và phát “Đã nhận … đồng” theo số tiền thực tế |
| USB–UART | Mỗi board một handle/cổng vật lý, Java tự tìm đúng loa/TFT bằng type/UID/nonce; không chọn COM hoặc tắt TFT để nhường COM7 |
| Java | Cấu hình Wi-Fi, hiển thị trạng thái, quản lý phiên chờ, kiểm tra đủ tiền/dedup, gọi RPC |

Không có TFT hoặc QR trong **khối loa**. Không bỏ/sửa khối STM32/TFT hiển thị bill; ESP32 loa không phải ESP32 dock. Mốc phần cứng là [bản thử đã chạy được](../TaiLieu/Test_LoaESP32/AI_CONTEXT_CHUYEN_KHOAN.md): `esp32doit-devkit-v1`, ESP32 thường 4 MB, không PSRAM, UART0 RX3/TX1, **GPIO25 → DIN, GPIO26 → BCLK, GPIO27 → LRCLK**, MAX98357A VDD +5 V/GND chung. Bản tích hợp giữ ESP8266Audio hỗ trợ ESP32; không đổi board thành ESP8266. SD/GAIN/đầu ra cầu theo README firmware; người dùng đã nghe tone/hai câu TTS của bản tích hợp, chưa đo điện/âm lượng.

Phân biệt theo [hợp đồng dock đơn giản chốt19/11/2026](15_Dac_Ta_Dock_Don_Gian.md), **source/local proof tại15 §11, chưa hosted apply/nạp**: ESP32 dock riêng chỉ cầu nối Supabase↔UART2 GPIO16/17↔STM32 dock USART1 PA9/PA10; STM32 quản lý hai STM8 ID cố định, không pairing. ESP32 loa ở đây vẫn lấy SePay, phát I2S và nối Java qua UART0 GPIO1/3; không dùng chung board/chân/vai trò/giao thức với dock. GPIO16/17 chỉ áp dụng classic WROOM-32/DOIT không PSRAM phù hợp, không mặc định WROVER. Xem [07 §12.3](07_Giao_Tiep_He_Thong.md#123-dock-đơn-giản--hợp-đồng-chốt-19112026); không thay UART loa JSON-LF revision2/TFT binary1/discovery hiện có.

## 3. SePay và mã tham khảo

Nguồn hiện hành: [SePay User API giao dịch](https://docs.sepay.vn/api-giao-dich.html) và [context bản thử thành công](../TaiLieu/Test_LoaESP32/AI_CONTEXT_CHUYEN_KHOAN.md). Bản `.ino` gốc không phải chuẩn cuối: không mang lại chân I2S đảo, chỉ xét transactions[0], dedup ngày giờ hoặc stream TTS vô hạn.

**API duy nhất:** `GET https://my.sepay.vn/userapi/transactions/list`, Bearer User API token, query `account_number` là số tài khoản ngân hàng dạng chuỗi **1–64 chữ số**, giữ số 0 đầu. Không dùng UUID/ID nội bộ tài khoản hoặc ép JSON number. Firmware yêu cầu HTTP200 và body `status=200`, `error=null`, `transactions` là mảng; mỗi dòng đối chiếu đúng tài khoản, ID, tiền và thời gian hợp lệ. Không lấy HTTP200 riêng lẻ làm API-ready.

- Tiền parse chính xác thành VND nguyên, tối đa **999.999.999.999 VND**, chấp nhận `.00` hoặc phần lẻ chỉ toàn số 0; từ chối âm, số mũ, phần lẻ khác 0 và tràn. Không float/toInt32/làm tròn. ID dương tối đa 64 chữ số được chuẩn hóa và so theo độ dài phần có nghĩa rồi từ điển; không xếp 10 trước 9, không giới hạn bằng uint32/uint64. Java giữ ID chuỗi.
- Startup/đổi cấu hình/mở phiên lấy baseline bằng latest `limit=1`, đối chiếu account_number của dòng trả về rồi giữ ID cao nhất làm cutoff; không phát hoặc gán lịch sử. Giả định API trả dòng ID mới nhất; không coi đó là snapshot giao dịch nguyên tử với ngân hàng. Empty account → API_ACCOUNT_UNVERIFIED, không yêu cầu chuyển tiền để vượt chặn.
- V1 since_id bao gồm ID mốc; bỏ mốc/trùng ở client. Trong phiên giữ baseline ID cố định để đọc lại toàn cửa sổ, ngoài phiên cursor tăng sau batch hoàn chỉnh. V1 không có page/per_page; limit 64, chạm giới hạn/overflow body hoặc event phải fail-closed. Không tải 5000 giao dịch hoặc nói đã đọc đủ ngoài giới hạn.
- **Chính sách được người dùng chọn 10/11:** auto xét ID số > baseline + đúng tài khoản/phiên + đủ tiền, không chặn theo giờ ngân hàng. Bằng chứng người dùng: giờ ngân hàng 22:05:00, app mở 22:05:15. Chuẩn hóa giờ Việt Nam thành ISO UTC để hiển thị/đối chiếu, không dùng date để sắp thứ tự hoặc loại ID mới.
- Chấp nhận rủi ro bổ sung: tiền thực tế cũ được SePay đồng bộ trễ thành ID mới sau baseline có thể bị ghép vào bill chờ. Baseline chỉ loại ID đã biết trước phiên, không chứng minh người gửi/mục đích/thời điểm thực. Không tự mang khoản đã chuyển ở phiên cũ sang bill mới để thử.
- Poll mặc định 6 giây, HTTP timeout 10 giây; backoff/429 theo source. TLS và tải/phát MP3 tuần tự hóa trên ESP32 không PSRAM; event/UART không đợi audio. Đây không phải SLA, cần đối chiếu quota gói thực.

Việc chuyển API không tự khôi phục phiên đã nhận tiền hoặc làm rõ cloud commit. Không reset/nạp khi người dùng còn giữ bill đã chuyển tiền mà chưa đối chiếu; không dùng khoản ấy làm giao dịch thử cho phiên mới.

## 4. Mở phiên chờ và ghép giao dịch

1. Thu ngân chọn Chuyển khoản. Java đóng băng snapshot/UUID, kiểm tra đăng nhập Supabase và kết nối UART. Chưa tạo bill cloud, chưa báo khách bắt đầu chuyển.
2. Java gửi yêu cầu mở phiên. ESP32 phải có Wi-Fi/API hoạt động, lấy baseline giao dịch hiện tại thành công và kiểm tra thời gian trước trả sẵn sàng. Lỗi hoặc chưa lấy được baseline: Java báo “Chưa sẵn sàng nhận chuyển khoản”, không bắt đầu auto.
3. ESP32 giữ baseline ID nội bộ; Java nhận session_id/opened_at/account_number qua WAIT_READY, không nhận giá trị baseline ID trên wire. Clock tin cậy vẫn cần cho TLS, mốc phiên/reconnect; opened_at không là ngưỡng so với transaction_date ngân hàng có thể làm tròn.
4. Ứng viên phải đúng account_number, tiền vào, ID số > baseline, thuộc đúng phiên chưa mất và chưa bị tiêu thụ/dành riêng/bỏ qua. Không loại chỉ vì bank date sớm hơn UI wait; rủi ro đồng bộ tiền cũ thành ID mới đã được người dùng chấp nhận.
5. Java xử lý tuần tự sự kiện và thao tác UI. Một giao dịch đủ tiền được **dành riêng ngay** cho snapshot hiện tại trước gửi RPC; khóa hủy/đổi phương thức và không xét tiếp giao dịch khác cho bill này. Giao dịch nhỏ hơn chỉ hiển thị chưa đủ, đánh dấu đã xét, không cộng dồn và không gửi bếp.
6. RPC thành công: đánh dấu giao dịch đã dùng, đóng phiên, mở giỏ mới. Lỗi/timeout chưa rõ commit: giữ cùng UUID/snapshot/giao dịch đã dành riêng, đối chiếu/retry cùng danh tính. Không giải phóng giao dịch cho bill khác, không yêu cầu chuyển lại và không báo thành công chỉ vì loa đã đọc.

Nếu nhiều khoản đủ tiền trong cùng batch, xét **ID số tăng dần**, không theo bank date/so chuỗi ID; chỉ một khoản thắng, các khoản còn lại không tự chuyển bill sau. Mở phiên tiếp theo lấy baseline mới, không replay tiền đã biết.

## 5. Hủy, đổi phương thức và gián đoạn

| Tình huống | Hành vi thiết kế |
|---|---|
| Hủy/đổi sang tiền mặt trước nhận tiền | Java yêu cầu đóng phiên; ESP32 đọc lại toàn cửa sổ ID sau baseline và gửi event trước WAIT_CLOSED. Nếu đã nhận tiền, kể cả thiếu tổng, không hủy/đổi tiền mặt; giữ phiên. Chỉ `received_state=NONE` rõ ràng mới mở lại giỏ/đổi phương thức; closed_at là mốc phiên/audit, không bank-date gate |
| Mất kết nối khi đang đóng phiên | Giữ trạng thái đóng chưa rõ, chưa chuyển tiền mặt hoặc dùng bill cho phiên khác; reconnect đối chiếu trước |
| Tiền phát hiện ngoài phiên/ở phiên cũ đã đóng | Loa vẫn có thể đọc, Java không tự gán event ngoài phiên/cũ sang bill mới. Đọc bù giữ định danh phiên và baseline ID, không dựa giờ UART đến hoặc giờ ngân hàng; tiền thực tế cũ nhưng lần đầu đồng bộ thành ID mới sau baseline mới vẫn có rủi ro ghép nhầm đã nêu ở §3 |
| Mất Wi-Fi/API | Giữ bill đang chờ, báo lỗi và tự nối lại/đọc bù trong đúng phiên; không tự xác nhận hoặc bán offline |
| Mất UART, hai tiến trình chưa restart | Java giữ phiên, ESP32 tiếp tục polling/phát loa; reconnect handshake, đối chiếu phiên và đọc bù theo cửa sổ phiên/ID |
| Java hoặc ESP32 restart | Phiên RAM mất hoặc `boot_id` đổi: chặn auto cho phiên cũ, yêu cầu kiểm tra thủ công; không tự lấy tiền cũ thanh toán bill mới. Chỉ mở phiên mới sau xử lý gián đoạn và baseline mới |
| Supabase mất mạng sau nhận tiền | Giữ giao dịch đã dành riêng và snapshot; đối chiếu/retry RPC cùng UUID khi mạng lại, không tạo thêm bill |
| Loa/TTS lỗi | Báo trạng thái audio lỗi riêng; sự kiện giao dịch vẫn gửi về Java, không đợi đọc xong mới thanh toán |

Mốc đóng và lần đọc đối chiếu không chứng minh ngân hàng sẽ không đồng bộ trễ. Khoản đến muộn/mốc thời gian mơ hồ phải đưa ra kiểm tra thủ công, không tự khẳng định chưa từng nhận tiền. Không xây engine phục hồi durable cho đồ án này; sau mất phiên không bảo đảm tự khôi phục hoặc exactly-once. Chưa quy định nghiệp vụ hoàn tiền hay sửa/hủy bill đã trả.

## 6. Wi-Fi, cấu hình và lưu dấu

- Java có màn hình cấu hình cổng loa, SSID/mật khẩu và thao tác gửi/lưu kết nối qua UART. ESP32 lưu Wi-Fi trong NVS, tự kết nối lại khi bật; Wi-Fi lỗi không chặn vòng xử lý UART để vẫn cấu hình lại được.
- Java gửi token User API v1 và **account_number** (số tài khoản ngân hàng, không UUID/ID nội bộ) qua UART revision 2. Java/ESP32 từ chối sai dạng trước ghi NVS. Cấu hình v2 cũ không tự chuyển đổi: giữ Wi-Fi, người vận hành tự nhập lại token/tài khoản; không đọc/chép bí mật từ project thử. API_ACCOUNT_UNVERIFIED khác sai cú pháp hoặc lỗi token. Lưu thành công không chứng minh đã truy vấn/đối chiếu đúng tài khoản.
- Không in mật khẩu Wi-Fi/token trong log, không phản hồi lại secret khi đọc trạng thái, không commit secret. Không đưa token SePay vào Supabase/Android. JWT Supabase của Java vẫn chỉ RAM như hợp đồng cũ.
- NVS lưu cấu hình và mốc đã thông báo hợp lệ; không ghi flash mỗi poll hoặc lưu toàn bộ lịch sử ngân hàng. Session, snapshot ghép, tập ID xử lý và sự kiện chờ ACK nằm trong RAM; cửa sổ đọc bù API là nguồn đối chiếu trong phiên còn hợp lệ. Không thêm database thiết bị hay bảng/log cloud.
- Lưu mốc thông báo **sau** xử lý phát; mất điện ở ranh giới có thể đọc lại. Cần báo giới hạn này, không hứa âm thanh exactly-once. Mốc audio không được dùng làm mốc đã thanh toán: hai việc có vòng đời khác nhau.
- Lần đầu không đọc toàn bộ lịch sử. Giao dịch tiền vào mới được đọc số tiền thực tế dù chưa có bill chờ; ngoài phiên chỉ là thông báo, không thanh toán.

## 7. Âm thanh

Mẫu câu: **“Đã nhận [số tiền thực nhận] đồng”**. Không nói “bill đã thanh toán thành công” vì chưa biết RPC đã lưu hay chưa. MAX98357A chỉ nhận/khuyếch đại âm thanh I2S, không tự tạo giọng nói.

Firmware dùng **ESP8266Audio 1.9.7**, chuyển số nguyên VND thành chữ tiếng Việt và lấy MP3 Google public TTS bằng ESP-IDF HTTP client/root bundle có xác minh TLS. Tải hoàn chỉnh/chunked không cần Content-Length rồi giải mã từ nguồn RAM hữu hạn; không stream vô hạn, filesystem/autoformat, `Audio.connecttospeech` hoặc đổi sang thư viện của mẫu chỉ vì tên ESP8266Audio. Chỉ số tiền/câu đọc gửi dịch vụ giọng nói, không token/tài khoản ngân hàng; không giọng offline/SLA.

Task audio độc lập vòng UART/nghiệp vụ, nhưng **TlsLease giữ xuyên tải, giải mã và phát MP3**, không chỉ xuyên HTTP. API không được bắt đầu TLS hoặc ghi scratch trong lúc decoder đang đọc MP3; nếu không có thể thiếu heap/lỗi transport. API và prefix MP3 mượn chung 24.576 byte; chỉ phần MP3 dư cấp thêm trang. Poll có thể trễ theo câu đọc, event đã nhận vẫn gửi Java không chờ âm thanh. Chi tiết giới hạn tại §9.

NVS checkpoint sau phát/drain, mất điện ở ranh giới có thể đọc lại. `TEST_AUDIO amount=0` là tone offline; số dương là TTS thật, chỉ nhận khi không có phiên/worker rảnh. `RESULT QUEUED` chưa là phát thành công: cần `STATUS.audio_test_state=OK` và xác nhận nghe riêng. Trạng thái gồm IDLE/QUEUED/RUNNING/OK/ERROR; chưa có nút test GUI riêng. Lệnh không tạo event tiền, ghi checkpoint giao dịch hoặc gọi RPC; không chạy thử trên phiên đã nhận tiền.

## 8. Ranh giới kiểm chứng

Kết quả hiện hành tại [nhật ký §19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026): 22 tests Java PASS, native core PASS, firmware v1 build/nạp COM7, API/tone/hai câu TTS cùng boot không lỗi trong chuỗi cuối. **Người dùng xác nhận một khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn.** Không có mã đơn/số tiền được cung cấp cho lượt mới, không tự gán từ khoản cũ. Chưa đủ bằng chứng mọi tình huống reconnect/restart/burst/tiền trễ/quota hoặc heap/stack/độ trễ. §16–18 giữ lịch sử, không chạy lại chu kỳ đã xác nhận.

## 9. Tài nguyên và giới hạn hiện hành

Board DOIT ESP32 DevKit V1, flash 4 MB/không PSRAM, partition `huge_app.csv`. Toolchain được pin tại [platformio.ini](../ESP32_LoaThongBao/platformio.ini): espressif32 6.9.0, Arduino ESP32 2.0.17, ArduinoJson 6.21.5, ESP8266Audio 1.9.7.

| Tài nguyên | Giới hạn và hành vi |
|---|---|
| API/MP3 scratch | 24.576 byte dùng chung dưới TlsLease; body API tối đa 24.575 byte hoặc prefix MP3, không hai owner đồng thời |
| JSON API | Arena heap 8.192 byte tái sử dụng, không arena lớn trên stack/DRAM tĩnh hoặc cấp lại mỗi poll |
| MP3 | Tổng tối đa 96.000 byte, phần vượt scratch cấp trang 4.096 byte; kiểm tra còn ít nhất 48.000 byte free heap trước cấp trang, không hạ bảo vệ để che lỗi |
| API batch | Baseline limit1; poll/SYNC/CLOSE limit64 tính cả mốc/trùng/tiền ra. Đạt 64 thì fail-closed, không chứng minh đã đọc hết và không giả phân trang |
| Firmware RAM | 32 event, 64 seen ID, 12 command cache, 16 retired-session/commit tombstone; giới hạn hữu hạn, không dedup qua restart |
| Audio queue | 16 mục; lỗi queue/TTS/decoder/checkpoint báo riêng, không biến thành mất tiền hoặc cloud commit |
| UART | JSON-LF tối đa 4.096 byte nhận; TX 4 frame × 640 byte, pacing event để chừa chỗ phản hồi lệnh; tràn/mất đồng bộ phải báo lỗi |
| Java RAM | Hai tập định danh event/giao dịch tối đa 8.192 mục mỗi tập; chạm trần chặn auto phiên đang hoạt động, không tự xóa để dùng lại tiền |

Firmware cuối ngày 10/11 build/nạp thành công: RAM tĩnh **119.216/327.680 byte**, flash **1.135.813/3.145.728 byte**. Đây là số linker, không heap/stack tối thiểu runtime hoặc benchmark chịu tải.

## 10. Vận hành và chẩn đoán an toàn

### Cấu hình đúng bản tích hợp

1. Trước mở COM/nạp/reset: xác định có phiên hoặc khoản tiền chưa đối chiếu không. Nếu có, dừng thao tác phá trạng thái RAM; đối chiếu ngân hàng/bill thủ công với người vận hành. Không dùng tiền đã chuyển ở phiên cũ cho bill thử mới.
2. Cắm hai thiết bị, chạy Java bình thường bằng `run-pos.ps1` hoặc `run-pos.cmd`; không dùng SpeakerOnly/pos.serial.port/pos.serial.enabled cũ. TFT F103 và loa ESP32 cùng bật, tự bắt tay trên COM bất kỳ theo [07 §12.6](07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026). Đóng app/monitor khác đang chiếm cổng; không tự reset để tìm.
3. Theo dõi nhãn **STM32 TFT** và **ESP32 loa**: loại thiết bị, UID ổn định và COM thực được hiển thị tự động. Mở cấu hình loa để nhập Wi-Fi/SePay, không có bước chọn COM. Nếu chưa nhận dạng, kiểm tra firmware mới/driver/dây/cổng bận; nút **Tìm lại thiết bị tự động** không ngắt lease đang hoạt động. Mở COM/nhận UID khác STATUS nghiệp vụ sẵn sàng.
4. Người vận hành nhập SSID/mật khẩu, gửi/lưu Wi-Fi; nhập **User API v1 Bearer token + số tài khoản nhận**, gửi/lưu SePay v1, chờ từng lệnh kết thúc. Wi-Fi cũ được giữ khi cutover; cấu hình SePay v2 không tự chuyển UUID thành số tài khoản. Không chép `config.h` của project thử.
5. Theo dõi riêng UART, Wi-Fi, API và audio. Nút lưu trả SAVED không chứng minh API truy vấn thành công. API-ready không chứng minh âm thanh, và tiếng loa không chứng minh RPC.
6. Chọn Chuyển khoản, mở phiên và chỉ báo khách chuyển sau WAIT_READY/trạng thái chờ. Phiên còn tiền/UNKNOWN/LOST không được bỏ bill, thu lại hoặc đổi tiền mặt. Thành công RPC mới là đã thanh toán; bếp nhận và hoàn tất là mốc khác.

Đây là quy trình vận hành, không yêu cầu lặp lại lượt giao dịch đã được người dùng xác nhận. Nếu cần nạp trong đợt debug được phép, phải nhả COM từ POS/monitor trước, chỉ nạp khi không còn tiền chưa đối chiếu; không erase-all/NVS hay tự gửi CONFIG bí mật để “thử”.

### Khoanh vùng theo chặng

| Quan sát/mã lỗi | Ý nghĩa và hướng kiểm tra |
|---|---|
| Chưa có STATUS hoặc COM bận | Owner cổng/driver/cáp/UART trước; không kết luận lỗi SePay hoặc hỏng ESP32 chỉ vì nạp sync thất bại |
| `SEPAY_RECONFIGURE_REQUIRED` | Cấu hình NVS cũ không có account_number v1 hợp lệ; người vận hành nhập lại v1, không alias UUID |
| `INVALID_ACCOUNT_NUMBER` | Chỉ nhận chuỗi 1–64 chữ số; giữ số 0 đầu, không dấu cách/UUID/JSON number |
| `API_ACCOUNT_UNVERIFIED` | Baseline chưa có dòng chứng minh đúng tài khoản; empty không phải ready. Kiểm tra cấu hình/quyền/lịch sử sẵn có, không yêu cầu chuyển thêm để vượt chặn |
| `API_HTTP_401` / `API_HTTP_403` | Token/quyền API; không in Bearer/body vào log và không tự downgrade |
| `API_RATE_LIMIT` | HTTP429/quota; firmware tôn trọng Retry-After/backoff. Poll6 giây là mặc định, không cam kết độ trễ |
| `API_TLS_OR_TRANSPORT_FAILED` / `API_TIMEOUT` | Mạng/TLS/transport hoặc timeout; clock/root bundle/tài nguyên là các điểm kiểm tra, không mặc định kết luận certificate sai |
| `API_WINDOW_OVERFLOW`, `API_RESPONSE_TOO_LARGE`, `EVENT_WINDOW_OVERFLOW` | Không đủ cửa sổ/bộ nhớ đối chiếu; chặn auto và kiểm tra thủ công, không tăng cursor/bỏ bớt tiền âm thầm |
| `AUDIO_MEMORY_UNAVAILABLE` hoặc lỗi TLS/HTTP/decode/I2S | Audio lỗi riêng: kiểm tra STATUS, nguồn/chân loa và kết quả TTS. Không suy chưa có tiền hoặc cho phép thu lại; event/RPC cần kiểm tra độc lập |
| Có TRANSACTION nhưng chưa PAID | Kiểm tra session/account/boot/sync, đủ **một** giao dịch, trạng thái RESERVED/UNKNOWN và RPC cùng UUID; không ép COMMITTED từ tiếng loa |
| Đã PAID nhưng ESP32 còn RESERVED | Java nhắc lại COMMITTED đã có receipt khi đúng boot/phiên, không gọi RPC lần hai; phiên mới chờ ESP32 kết thúc phiên cũ |

UART provisioning không mã hóa ở lớp JSON; chỉ dùng dây vật lý tin cậy, không log token/password/JWT. NVS hiện giữ cấu hình, **không tuyên bố mã hóa NVS**. Token từng xuất hiện trong ảnh bản thử cần người vận hành xử lý/đổi riêng; chưa có bằng chứng đã xoay thì không ghi đã xoay.

### Những lỗi trước cutover không còn là trạng thái hiện tại

- Tranh COM7: giải pháp SpeakerOnly chỉ là lịch sử debug. Bản hiện hành dùng discovery chung, hai thiết bị tự nhận trên hai cổng bất kỳ, giữ UART0 loa và USART2 TFT; không mở hai owner/cổng, không suy lỗi sync cũ là hỏng board.
- Giờ ngân hàng làm tròn 22:05:00 trong khi mở phiên 22:05:15: bỏ bank-date gate ở cả firmware/Java, xét ID sau baseline. Không “bù” bằng tự lấy khoản cũ cho giỏ mới; rủi ro đồng bộ trễ vẫn còn.
- Thiếu DRAM khi arena JSON tĩnh 16 KB: dùng arena heap 8 KB tái sử dụng. Thiếu heap lúc API và MP3 cùng chiếm bộ đệm: dùng scratch chung/lease xuyên decoder. Giữ cap và ngưỡng bảo vệ thay vì che lỗi.

## 11. Nguồn triển khai và bằng chứng

- [PaymentCoordinator.java](../MayPos/java-pos/src/main/java/vn/pos/ui/PaymentCoordinator.java): owner trạng thái Java/ghép tiền/reserve/RPC/ACK recovery.
- [SpeakerProtocol.java](../MayPos/java-pos/src/main/java/vn/pos/serial/SpeakerProtocol.java), [SpeakerService.java](../MayPos/java-pos/src/main/java/vn/pos/serial/SpeakerService.java): wire2, framing, cổng, heartbeat/retry; [PosWindow.java](../MayPos/java-pos/src/main/java/vn/pos/ui/PosWindow.java): phương thức và form cấu hình.
- [main.cpp](../ESP32_LoaThongBao/src/main.cpp), [PaymentCore.h](../ESP32_LoaThongBao/include/PaymentCore.h): UART/NVS/baseline/phiên/event/ACK; [ApiWorker.cpp](../ESP32_LoaThongBao/src/ApiWorker.cpp): v1/TLS/parse và giới hạn.
- [AudioWorker.cpp](../ESP32_LoaThongBao/src/AudioWorker.cpp), [NetworkResources.h](../ESP32_LoaThongBao/include/NetworkResources.h): TTS/decoder/I2S và lease/scratch.
- [Nhật ký §19](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026): kết quả tiền thật10/11 trước discovery; §20 ghi build/regression/UI mới11/11. [12](12_Ke_Hoach_Tich_Hop_Danh_Gia.md) là ma trận phần còn thiếu, không mọi dòng PASS. Không mở COM/nạp/gọi tiền trong lượt discovery theo lựa chọn người dùng.

## 12. Nhận dạng thiết bị khi cắm — thay đổi ngày11/11

Java/loa/TFT đều phải nâng firmware/source đồng bộ. Loa trả `ESP32_SPEAKER`/EFuse MAC12hex hoa/wire2 khi nhận `POS_IDENTIFY` đúng nonce; TFT F103 trả `STM32_TFT`/UID96/wire1. Discovery hoàn toàn đọc, không ghi NVS/mở phiên/baseline/ACK hoặc làm mất phiên cũ do Java boot khác. Reply loa có slot TX tùy chọn riêng, không chiếm bốn slot JSON tiền; giữ nguyên byte từng dòng, không chen vào giữa frame. UID không thay boot_id/session_id: phiên đang hoạt động chỉ nối lại đúng UID và vẫn kiểm boot/phiên/SYNC. ESP thay thế không được nhận lệnh/secret đang chờ của board cũ.

Build discovery ESP32 ngày11/11 **SUCCESS**, RAM tĩnh119.376/327.680 byte, flash1.136.245/3.145.728 byte; native core/discovery PASS. Không nạp/mở COM thật trong lượt này theo lựa chọn người dùng; E2E tiền ngày10/11 ở §19 là bằng chứng trước discovery, không tự chứng minh cắm/rút hai thiết bị thật. Kết quả Java/TFT/UI và cách bàn giao theo nhật ký Java §20.

