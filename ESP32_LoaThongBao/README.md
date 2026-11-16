# ESP32 loa thông báo chuyển khoản — Java/UART/SePay

Firmware **DOIT ESP32 DEVKIT V1**, ESP32 thường/4 MB không PSRAM/TFT/QR. Tích hợp dùng **SePay User API v1**, token/account_number cấu hình từ Java; UART0 JSON-LF **revision 2**. ESP32 phát “Đã nhận … đồng” qua MAX98357A và gửi transaction; Java quyết định đủ tiền/RPC Supabase, ESP32 không biết bill hoặc gửi trực tiếp bếp.

Chuẩn: [root08](../doc/08_Loa_Chuyen_Khoan.md), [wire UART revision 2](../doc/07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1). Cutover theo yêu cầu người dùng 10/11/2026, không v2 fallback. Phần cứng theo [Test_LoaESP32](../TaiLieu/Test_LoaESP32/AI_CONTEXT_CHUYEN_KHOAN.md); giữ thư viện/audio finite-RAM đã nghe được, không chép secret/float/LittleFS autoformat. §16–18 là lịch sử v2/audio, kết quả cutover ở nhật ký Java §19.

## Discovery UART hiện tại — 11/11/2026 (đã build/native; chưa nạp board)

Java tự nhận diện loa và TFT, cả hai bật mặc định; không chọn COM thủ công hoặc dùng chế độ SpeakerOnly. Loa nhận `POS_IDENTIFY <nonce>\n` ở 115200/8N1: nonce đúng 32 ký tự hex thường, không khoảng trắng thừa. Phản hồi `POS_DEVICE 1 <nonce> ESP32_SPEAKER <device_id> 2\n`, dưới 128 byte gồm LF; `device_id` là 12 hex HOA từ EFuse base MAC, ổn định qua reset, không thay boot_id/session.

LF trống bị bỏ qua; nonce sai (kể cả CR, NUL hoặc trường thừa) không trả identity. Discovery đi trước JSON/ownerBoot, không ghi NVS, đổi phiên/orphan, baseline, ACK, audio hoặc command cache. Một slot TX tùy chọn riêng, không chiếm queue JSON/payment; probe lặp khi còn reply chờ bị bỏ để host thử lại. Cùng owner TX nonblocking hoàn tất từng dòng trước khi chuyển JSON/identity. User API v1 và wire JSON revision 2 không đổi.

Đã PlatformIO build **SUCCESS**: RAM tĩnh119.376/327.680 byte, flash1.136.245/3.145.728 byte; native Zig0.13 C++17 core/discovery build0/run0. Java có41 tests và UI byte-fixture proof riêng ở [nhật ký §20](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#20-tự-nhận-dạng-uart-java-esp32-và-tft-f103-ngày-11112026). Người dùng chọn thử/nạp board sau, lượt này không mở COM/nạp/reset/API thật. MAC không xác thực mật mã; mở USB–UART vẫn có thể reset do adapter/OS. Proof tiền thật trước discovery ở §19 không tự là PASS bản mới.

## Bằng chứng lịch sử 04/11/2026 — không chứng minh discovery mới

- PlatformIO **BUILD SUCCESS**, tạo `.pio/build/esp32doit-devkit-v1/firmware.bin`.
- RAM tĩnh **99.288 / 327.680 byte (30,3%)**; flash ứng dụng **1.079.453 / 3.145.728 byte (34,3%)**. Partition `huge_app.csv`, flash vật lý 4 MB. Đây là số linker, không phải số heap thấp nhất khi chạy TLS/MP3.
- Native smoke `test/core_smoke.cpp` biên dịch C++17/chạy exit0: framing, múi giờ, baseline, không cộng dồn, reserve, ACK commit idempotent, close race và overflow. Không chứng minh Wi-Fi/API/I2S hoặc board thật.
- Java đã build 32 tests và smoke JavaFX/HTTPS/UART cục bộ 46 kiểm tra; không gộp vào firmware tests hoặc nghiệm thu phần cứng.
- Cập nhật debug phần cứng: người dùng đã nạp bằng VS Code/PlatformIO và xác nhận trước đó module UART tranh COM7. Sau xử lý, đã đọc STATUS thật trên COM7 và kết nối bằng JavaFX/native UART thật: Wi-Fi/API/audio đều báo sẵn sàng, phiên IDLE, không lỗi. Chưa xác nhận thanh toán thật, nghe loa hoặc đo heap/stack/độ trễ.
- Sau đối chiếu sơ đồ DIN25/BCLK26/LRCLK27: build lại **SUCCESS, exit0** cho chính board trên, RAM/flash giữ mức đã ghi. Dùng `PLATFORMIO_BUILD_DIR` tạm riêng vì đồng thời có tiến trình VS Code `run --target upload`; không dừng/chiếm cổng của tiến trình đó. Lượt build dùng chung trước đó lỗi thiếu object, không phải lỗi target ESP8266. Chưa xác nhận kết quả upload/nghe loa.

## Công cụ và build

Các phiên bản pin tại `platformio.ini`:

| Thành phần | Phiên bản |
|---|---|
| Board | `esp32doit-devkit-v1` |
| Platform | `espressif32@6.9.0` |
| Arduino ESP32 | `platformio/framework-arduinoespressif32@3.20017.0` (Arduino 2.0.17) |
| ArduinoJson | 6.21.5 |
| ESP8266Audio | 1.9.7 |

`ESP8266Audio` là tên thư viện hỗ trợ cả ESP8266 và ESP32, không phải lựa chọn board. Project dùng Arduino ESP32 và nhánh `ESP32` của `AudioOutputI2S`; không cần đổi sang thư viện khác chỉ vì tên có ESP8266.

Từ gốc repository, khi `pio` có trong PATH:

```powershell
pio run -d ESP32_LoaThongBao -e esp32doit-devkit-v1
pio device list
```

Trên máy đã kiểm chứng, executable là `%USERPROFILE%\.platformio\penv\Scripts\platformio.exe`; có thể chạy qua PlatformIO extension của VS Code. Không cần đổi board hoặc thêm PSRAM để build. SDK I2S có cảnh báo deprecated `ADC_ATTEN_DB_11` từ thư viện framework; build vẫn thành công, không sửa SDK hay ẩn cảnh báo.

## Kết nối theo sơ đồ người dùng — chưa đo trên board

| Tín hiệu | ESP32 | Đầu còn lại |
|---|---|---|
| UART0 TX | GPIO1 | RX của USB–UART |
| UART0 RX | GPIO3 | TX của USB–UART |
| UART GND | GND | GND USB–UART |
| I2S DOUT | GPIO25 | DIN MAX98357A, JP1 chân 5 |
| I2S BCLK | GPIO26 | BCLK MAX98357A, JP1 chân 6 |
| I2S LRCK | GPIO27 | LRCLK MAX98357A, JP1 chân 7 |
| GND âm thanh | GND | GND MAX98357A |
| Nguồn ampli | +5 V | VDD MAX98357A, JP1 chân 1 |

Sơ đồ người dùng ngày 04/11 xác nhận DIN25/BCLK26/LRCLK27; đã sửa cấu hình cũ DIN27/LRCLK25 trong build flags và fallback source. API thư viện là `SetPinout(bclk, wclk, dout)`, nên lời gọi hiệu lực là `SetPinout(26, 27, 25)`.

SD (JP1 chân 3) và GAIN (chân 4) đang để hở theo sơ đồ, firmware không điều khiển hai chân này. Cần kiểm tra module thật có mạch kéo SD để bật ampli và gain mặc định; không suy chân hở luôn đúng cho mọi module. Loa nối **giữa VO+ và VO−**, không nối VO− xuống GND vì đây là đầu ra cầu.

UART mức logic **3,3 V**, 115200/8N1, không flow control. Không đưa tín hiệu RS-232 hoặc TX 5 V vào ESP32. Nguồn MAX98357A/loa nối theo module và trở kháng thực; không cấp tải loa qua GPIO. GND chung. Chân I2S đổi bằng `RECEIPT_I2S_DOUT/BCLK/LRCK` trong build flags.

Nếu dùng USB–UART có sẵn trên board DOIT, không gắn thêm bộ chuyển đổi cùng lái RX/TX0. Nếu dùng module rời cần kiểm tra đường EN/BOOT hoặc thao tác BOOT thủ công khi nạp. USB–UART chỉ phục vụ serial; debug breakpoint JTAG cần phần cứng khác, không mặc định có trong kết nối này.

## Nạp và debug sau khi cắm board

1. Chỉ sau khi người vận hành xác nhận không có phiên paid/pending/chưa đối chiếu: cắm cáp USB **có truyền dữ liệu**, kiểm tra `pio device list` hoặc Device Manager để chọn cổng upload của đúng board. Java tự tìm ESP/TFT trên các cổng bất kỳ; hai thiết bị vật lý dùng hai cổng riêng, không có cổng COM dành sẵn.
2. Đóng Serial Monitor và POS đang giữ cổng loa trước khi upload. Chọn đúng cổng trong PlatformIO, hoặc PowerShell nhập tên cổng đã đối chiếu rồi chạy:

```powershell
$port = Read-Host 'Cong USB-UART cua ESP32 loa (khac TFT)'
& "$env:USERPROFILE\.platformio\penv\Scripts\platformio.exe" run -d ESP32_LoaThongBao -e esp32doit-devkit-v1 -t upload --upload-port $port
```

3. Sau upload, đóng monitor trước khi Java mở cổng. Mỗi cổng chỉ một owner; không mở đồng thời POS và `pio device monitor`.
4. Mở Java → **Cấu hình loa chuyển khoản** (login) hoặc **Cấu hình loa** (quầy). Đợi tự nhận đúng vai trò ESP32_SPEAKER, UID và COM thực tế rồi STATUS thật; dùng quét lại/thử lại khi mất kết nối, không ép quét trong phiên thanh toán.
5. Wi-Fi cũ giữ NVS nếu đã cấu hình. Gửi/lưu **User API token v1 + số tài khoản ngân hàng account_number**, giữ số 0 đầu; không dùng UUID hoặc ID tài khoản nội bộ. Sau cutover từ v2 phải nhập lại SePay chủ động, không tự chuyển UUID thành số tài khoản hoặc chép config.h của bản thử. Secret chỉ nhập tại máy.
6. Chờ riêng `Wi-Fi có`, `API sẵn sàng`. Audio có thể báo lỗi độc lập; không coi mở COM/lưu cấu hình thành công là đã sẵn sàng nhận tiền.
7. Chọn Chuyển khoản trên Java, mở phiên; chỉ chuyển sau thông báo đang chờ. Thử một khoản đúng tổng hoặc lớn hơn bằng tài khoản thật khi người vận hành cho phép. Kiểm tra Java lưu đúng một bill/tiến trình và bếp nhận; không dùng tiếng loa thay kết quả cloud.

Boot ROM có thể phát chữ trước khi firmware hoạt động; decoder Java bỏ dữ liệu không hợp lệ và đồng bộ lại tại LF. Firmware ứng dụng chỉ gửi JSON giao thức và dòng identity được yêu cầu, không in mật khẩu/token hoặc log API body.

## Kiến trúc và bộ nhớ

- `src/main.cpp`: owner phiên/UART/NVS, command cache, phát sự kiện/ACK, gọi API task; UART loop không chờ HTTP hoặc đọc hết câu.
- src/ApiWorker.cpp: ESP-IDF HTTP/TLS root bundle/dechunking; User API v1 account_number, parse tiền thập phân chính xác/ID số/giờ Việt Nam → UTC. Startup/open baseline latest1, đọc since_id bao gồm mốc; một request mỗi chu kỳ, không v2 phân trang. Clock/TLS không tin cậy, lỗi token, saturation/overflow đều chặn auto.
- `src/AudioWorker.cpp`: chuyển số tiền nguyên thành chữ tiếng Việt, tải hoàn chỉnh MP3 Google public TTS qua HTTPS rồi giải mã/I2S từ nguồn RAM hữu hạn; không cần Content-Length. Chỉ số tiền/câu đọc gửi ra TTS, không token ngân hàng. Không giọng offline hoặc SLA dịch vụ public.
- `include/NetworkResources.h`: mutex tuần tự hóa TLS và giải mã/phát MP3 trên ESP32 không PSRAM. HTTP đóng trước decoder, nhưng giữ lease đến khi MP3/decoder đã giải phóng: thử board cho thấy API TLS chạy đồng thời MP3 từng gây lỗi transport. UART/event không chờ lease; poll có thể trễ theo câu đọc. Không dùng filesystem/autoformat.
- `include/PaymentCore.h`: framing/time/session/event thuần C++ dùng chung với native smoke.
- `include/DeviceIdentity.h`: kiểm tra nonce theo độ dài byte thật (không để NUL che suffix), định dạng EFuse MAC; regression trong native smoke.

| Bộ đệm | Giới hạn hiện tại và hành vi |
|---|---|
| UART nhận | JSON UTF-8 phẳng, tối đa 4096 byte gồm LF; zero-copy JSON workspace 2048 byte; sai/quá tài nguyên thì từ chối, không thực hiện lệnh |
| UART phát | JSON 4 frame × 640 byte; pacing sự kiện chừa chỗ cho kết quả lệnh; đầy/mất đồng bộ báo lỗi, không thanh toán âm thầm. Identity có slot riêng 128 byte, bỏ probe lặp khi slot bận, không làm đầy queue JSON |
| Command cache | 12 recent slots; pin pending/current OPEN, loại completed cũ; không trần 12 lệnh toàn uptime, không hứa dedup vô hạn |
| Retired session/commit tombstone | 16 phiên gần nhất; kết hợp boot/session/baseline để không gán tiền cũ |
| API | Baseline latest1 đối chiếu tài khoản/ID, không phát lịch sử. Đọc mới/đối chiếu limit64, chạm limit fail-closed; 32 event/phiên là giới hạn thấp hơn, không hứa phục hồi vô hạn |
| API HTTP/MP3 scratch | **24.576 byte dùng chung** dưới TlsLease: body API tối đa 24.575 byte hoặc prefix MP3. Arena JSON 8.192 byte heap tái sử dụng; không nằm trên stack, không cấp lại mỗi poll |
| Seen/events | 64 ID đã thấy, 32 event/phiên; overflow chặn auto/yêu cầu đối chiếu, không silent drop hoặc cộng dồn |
| Âm thanh | Queue 16; MP3 tối đa 96.000 byte, trang RAM 4.096 byte, chừa ít nhất 48.000 byte free heap trước cấp trang; lỗi queue/TTS/decoder/checkpoint tách khỏi trạng thái nhận tiền |

Đồ án dùng cửa sổ RAM hữu hạn, không phục hồi bền vững hoặc exactly-once qua restart. Sau mất phiên/LOST: kiểm tra ngân hàng và bill đã commit thủ công, không mở bill mới từ bản ghi lịch sử hay giả xác nhận tiền. Các giới hạn trên không phải benchmark tải đạt được.

## Dữ liệu và lỗi thường gặp

- NVS lưu Wi-Fi/SePay; namespace audio giữ mốc giao dịch vừa phát **sau** phát/drain. Không lưu lịch sử ngân hàng hoặc session/snapshot/payment vào NVS. Audio checkpoint không là dấu cloud commit; cúp nguồn ở ranh giới có thể đọc lặp.
- V1 401/403: token/quyền; 429: quota/Retry-After. Poll 6 giây là mặc định, không SLA. Không tự downgrade/fallback hoặc log API body/Bearer.
- INVALID_ACCOUNT_NUMBER: sai dạng số tài khoản. SEPAY_RECONFIGURE_REQUIRED: NVS cũ chưa có cấu hình v1. API_ACCOUNT_UNVERIFIED: chưa có dòng lịch sử chứng minh đúng tài khoản, không coi empty response là ready; không yêu cầu chuyển thêm tiền để lấy mốc. Người vận hành cấu hình lại trực tiếp từ Java.
- Audio báo lỗi tách biệt: `AUDIO_WIFI_UNAVAILABLE`, `AUDIO_CLOCK_UNTRUSTED`, `AUDIO_MEMORY_UNAVAILABLE`, `AUDIO_TLS_FAILED`, `AUDIO_HTTP_FAILED`, `AUDIO_INVALID_MIME`, `AUDIO_RESPONSE_TOO_LARGE`, `AUDIO_INCOMPLETE_RESPONSE`, `AUDIO_DECODE_FAILED`, `AUDIO_I2S_FAILED`; vẫn có lỗi init/queue/checkpoint. TLS_FAILED bao gồm transport, không tự kết luận certificate sai; không suy lỗi audio là không có giao dịch.
- API/TTS dùng root bundle ESP-IDF, không ghim riêng một CA SePay hoặc dùng `setInsecure()`. Theo dõi cập nhật bundle/framework khi chain nhà cung cấp đổi; không log SDK HTTP/TLS lên UART giao thức.
- Nếu restart Java hoặc ESP32 giữa phiên, không tự xác nhận chuyển khoản. Giữ kiểm tra thủ công theo hợp đồng; không hứa nút override/hoàn tiền hoặc tự phục hồi bill nháp đã mất RAM.

## Lịch sử chẩn đoán DevKit trên COM7 ngày 04/11/2026 (cách kết nối cũ, không còn áp dụng)

Người dùng cho phép tạm bỏ khối TFT và dùng COM7 cho loa. Java đã bổ sung chế độ `-Dpos.serial.enabled=false` / `run-pos.ps1 -SpeakerOnly`; build 34 tests đạt và smoke cửa sổ JavaFX thật đã thấy TFT tắt, COM7 được liệt kê. Không đổi firmware hoặc quy tắc ghép tiền để né lỗi kết nối.

Runtime trên máy: COM7 là CP210x, mở được 115200/8N1 nhưng 10 giây nghe thụ động nhận 0 byte; gửi một frame không hợp lệ `{}\n` cũng không có phản hồi. Đã thử upload tự động qua PlatformIO; trước và sau khi người dùng tháo dây ngoài GPIO1/TX0, GPIO3/RX0 đều dừng tại bước sync với `Download mode successfully detected, but getting no sync reply: The serial TX path seems to be down.` Chưa tới bước ghi flash. Lần verbose xác nhận đang dùng `--before default_reset --after hard_reset`. Lệnh đọc chip ID với `--trace`, baud 115200 cho thấy host ghi frame SYNC 46 byte nhưng không nhận dữ liệu, exit 2.

Đây là bằng chứng đường nạp/UART chưa thông, không đủ để kết luận hỏng chip/cáp/CP210x và không phải bằng chứng lỗi SePay. Chưa đọc được STATUS Wi-Fi/API hoặc kiểm chứng một thanh toán thật. Không chạy erase-flash, không ghi lại cấu hình/secrets, không gửi OPEN_WAIT/EVENT_ACK hay ghi bill Supabase trong chẩn đoán này. Người dùng cho biết app đã restart sau khoản chuyển cũ: không tự ghép khoản đó sang phiên mới hoặc yêu cầu chuyển lại.

Sau khi người dùng đổi cáp dữ liệu, tách DevKit khỏi dây ngoài và cắm lại, máy chỉ còn CP210x COM7; upload tự động vẫn dừng tại cùng lỗi sync. Probe bổ sung không reset lại (`--before no_reset`), baud 9600, đọc chip ID cũng không nhận byte nào; không đủ để quy lỗi riêng cho tốc độ hoặc auto-reset, vì trạng thái bootloader không được xác nhận ở probe này. Cần kiểm tra/đối chiếu board, đường CP210x TX → ESP32 RX0 hoặc thử DevKit khác trước khi tiếp tục nghiệm thu Wi-Fi/API/thanh toán. Không ép xác nhận khoản tiền cũ để vượt qua chặn phần cứng.

### Cập nhật sau khi người dùng xử lý module UART

Người dùng xác nhận đã nạp bằng VS Code/PlatformIO và nguyên nhân kết nối là module UART tranh COM7. Không suy ra hỏng DevKit từ các lần sync thất bại ở trên. Kiểm chứng mới sau xử lý:

- Probe `{}\n` nhận 177 byte, firmware trả `ERROR / INVALID_ENVELOPE`, đúng giao thức hiện tại.
- Tám STATUS liên tiếp trên COM7: `wifi=true`, `api_ready=true`, `audio_ready=true`, `session_state=IDLE`, `error=""`; tài khoản nhận đã được cấu hình và không có phiên đang mở. Không đọc/in token, mật khẩu hoặc định danh tài khoản.
- Smoke giao diện **JavaFX thật**, chế độ TFT tắt: chọn COM7 từ danh sách cổng thật, bấm nút Kết nối của giao diện, dùng `SpeakerService` native và `PaymentCoordinator` production. Sau 12 giây giao diện ghi **UART đã phản hồi · Wi-Fi có · API sẵn sàng · audio sẵn sàng**.
- Không đăng nhập, gửi CONFIG/OPEN_WAIT/EVENT_ACK, tạo bill hoặc gọi RPC thanh toán. Không lấy trạng thái sẵn sàng làm bằng chứng khoản chuyển cũ đã được app xác nhận. Đã đóng cửa sổ smoke và nhả COM7.

Chặn UART/nạp ở các bước trước đã được tháo gỡ. Còn cần một phiên được người dùng mở trên app và giao dịch mới hợp lệ sau WAIT_READY để nghiệm thu tự xác nhận tới Supabase; không tự tạo giao dịch hoặc thu lại khoản tiền cũ để thử.

## Lịch sử thử âm thanh trên firmware tích hợp — trước discovery

Wire revision 2 hỗ trợ TEST_AUDIO amount=0 (tone offline), amount=150000 rồi 10000 (TTS thật) khi không có phiên/worker rảnh. Dùng UUID/boot_id/LF đúng owner; không mở probe khi Java giữ phiên. Bản thử độc lập không có giao thức Java, không nạp nó thay bản tích hợp chỉ để nghe loa.

Lệnh chỉ nhận khi không có phiên thanh toán và worker audio rảnh. `RESULT ok=true, code=QUEUED` chỉ là đã xếp hàng; hỏi `STATUS.audio_test_state`: `IDLE/QUEUED/RUNNING/OK/ERROR`. Cần tới OK cho từng câu và API trở lại/giữ sẵn sàng sau phát; kiểm tra riêng có nghe tiếng. Phép thử không tạo event tiền, không ghi checkpoint giao dịch hoặc gọi RPC.

Cutover v1 cuối: RAM tĩnh **119.216/327.680 byte**, flash **1.135.813/3.145.728 byte**; build/nạp COM7 hash verified, giữ NVS. API ready → tone → TTS150000 → TTS10000 cùng boot, 33 frame/không lỗi trong chuỗi cuối; người dùng nghe rõ. Lượt đầu AUDIO_MEMORY_UNAVAILABLE đã sửa bằng scratch API/MP3 dùng chung 24.576 byte, phần dư cấp trang 4.096 byte, giữ bảo vệ 48.000 byte. Sau đó **người dùng xác nhận khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn**; xem nhật ký §19, không gán mã đơn/số tiền chưa cung cấp. Chưa đo heap/stack tối thiểu hoặc mọi tình huống mất mạng. Chính sách ID sau baseline đã được chọn, chấp nhận rủi ro tiền cũ đồng bộ trễ thành ID mới.
