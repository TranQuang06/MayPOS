# Context bàn giao AI: khối thông báo chuyển khoản ESP32 + SePay + MAX98357

## 1. Mục đích và trạng thái bàn giao

Tài liệu này đủ để một AI mới hiểu, triển khai lại hoặc tích hợp khối thông báo chuyển khoản mà không cần đọc lịch sử chat. Đây là đặc tả của **bản thử đã chạy được**, không phải thiết kế hệ thống thanh toán thương mại.

Yêu cầu của người dùng:

- Dùng ESP32 DevKit và MAX98357 có loa, đấu chân theo sơ đồ phần cứng đã cung cấp.
- Tham khảo dự án loa chuyển khoản dùng API SePay, bỏ các phần không có trên phần cứng hiện tại.
- Phát hiện giao dịch tiền vào mới của một tài khoản, đọc thông báo tiếng Việt.
- Có cách thử loa và giọng nói mà không cần chuyển tiền thật.
- Không tái tạo các lỗi đã sửa: loa chỉ nói lời chào rồi bị kẹt luồng MP3; tràn stack khi gọi HTTPS SePay.

**Trạng thái cuối:** firmware đã được build, nạp vào ESP32 thật qua COM7 và kiểm tra Serial. Sau đó người dùng xác nhận: “ok đã fix lỗi”. Không coi thông tin COM7 là cấu hình cố định cho máy khác.

Nguồn trong repository, đường dẫn tính từ thư mục chứa tài liệu này:

| Nguồn | Vai trò |
| --- | --- |
| `src/main.cpp` | Mã triển khai hiện tại, đã bao gồm bản sửa |
| `include/config.h` | Wi-Fi, token, tài khoản, chân I2S và tham số chạy; có bí mật, không đưa vào tài liệu/chat |
| `platformio.ini` | Môi trường build và phiên bản thư viện đã ghim |
| `.gitignore` | Bỏ qua `include/config.h` và sản phẩm build |
| `README.md` | Hướng dẫn đấu dây, nạp và thử nhanh |
| `../LOA_THONG_BAO_CHUYEN_KHOAN3/LOA_THONG_BAO_CHUYEN_KHOAN3/LOA_THONG_BAO_CHUYEN_KHOAN3.ino` | Mã tham khảo ban đầu; không dùng lại như bản đúng cuối cùng |

Người dùng gọi tài liệu tham khảo là bản ESP8266, nhưng file `.ino` thực tế có `WiFi.h`, `driver/i2s.h` và thư viện Audio của ESP32. Đọc mã thực tế, không suy luận nền tảng từ tên mô tả.

## 2. Phạm vi và những gì không được tự suy diễn

Bản hiện tại có: polling SePay User API, phát TTS tiếng Việt, hàng đợi một batch, lệnh Serial, tự kết nối lại Wi-Fi và HTTPS có xác minh chứng chỉ.

Bản hiện tại **không có** TFT, QR hiển thị, nút bấm, thẻ SD, webhook server, backend trung gian, OTA, lưu lịch sử giao dịch bền vững, đọc lại tự động khi TTS lỗi, phân trang thu đủ lịch sử, hay ghép giao dịch với đơn hàng.

Nếu tích hợp vào ứng dụng lớn hơn, không lấy câu “Thanh toán thành công” từ loa làm chứng cứ đơn hàng đã thanh toán. Chưa có đối chiếu mã đơn, số tiền kỳ vọng hoặc bên nhận ở mức nghiệp vụ đơn hàng; bộ lọc API chỉ chọn tài khoản cấu hình.

## 3. Phần cứng và đấu dây bắt buộc

Mục tiêu đã dùng: ESP32 DevKit, môi trường DOIT ESP32 DEVKIT V1, flash 4 MB, không cần PSRAM; MAX98357 nhận âm thanh I2S và khuếch đại ra loa.

| MAX98357 | Kết nối |
| --- | --- |
| VDD / VIN | Nguồn 5V ổn định |
| GND | GND chung với ESP32 |
| DIN | **GPIO25** |
| BCLK | **GPIO26** |
| LRC / LRCLK / WS | **GPIO27** |
| SD / SD_MODE | Để hở theo hình nếu module đã có kéo lên; nếu bị mute, kiểm tra module và kéo lên 3.3V để bật |
| GAIN | Để hở theo hình, thường tương ứng gain 9 dB trên module phổ biến |
| VO+, VO- | Hai đầu loa |

Lưu ý:

- **VO- không phải GND**. Đầu ra ampli là cầu BTL, tuyệt đối không nối VO- xuống mass.
- Không cấp ampli công suất từ chân 3.3V của ESP32.
- Nguồn 5V đủ dòng, khuyến nghị 1–2 A tùy loa và mức âm lượng; dùng dây nguồn phù hợp, chung GND.
- Không nối song song nguồn USB 5V và nguồn ngoài nếu board không có bảo vệ phù hợp.
- ESP32 dùng Wi-Fi 2.4 GHz.
- Khi đã nghe được lời chào, đường I2S/ampli ít nhất đã hoạt động; ưu tiên điều tra luồng phần mềm nếu sau đó chỉ lặp cảnh báo stream.
- Không đảo DIN và LRC theo mã tham khảo: mã cũ là DOUT=27, LRC=25, **không đúng sơ đồ hiện tại**.

Khởi tạo audio:

```cpp
audio.setPinout(Config::I2S_BCLK, Config::I2S_LRC, Config::I2S_DOUT);
audio.setVolume(min(Config::VOLUME, 21U));
audio.forceMono(true);
audio.setConnectionTimeout(5000, 10000);
```

`setPinout()` nhận thứ tự BCLK, LRC, DOUT; không phải thứ tự chân xuất hiện trên module. Dùng I2S_NUM_0. `Audio` sở hữu driver I2S; không cài thêm driver thứ hai trên cùng port.

## 4. Môi trường build tái lập

Giữ các phiên bản sau cho đường triển khai đã kiểm chứng:

```ini
[env:esp32doit-devkit-v1]
platform = espressif32@6.9.0
board = esp32doit-devkit-v1
framework = arduino
monitor_speed = 115200
monitor_filters = esp32_exception_decoder
board_build.partitions = huge_app.csv
lib_deps =
    bblanchon/ArduinoJson@6.21.5
    https://github.com/schreibfaul1/ESP32-audioI2S/archive/refs/tags/2.0.6.zip
```

- Platform này dùng Arduino ESP32 2.0.17.
- Ghim audioI2S tag 2.0.6 để dùng với ESP32 không PSRAM; không tự nâng major hoặc thay bằng bản mới yêu cầu môi trường khác.
- PlatformIO có thể hiển thị dependency là `ESP32-audioI2S-master @ 2.0.0` theo metadata trong gói; nguồn tải được xác định bằng URL tag trong `platformio.ini`, không chỉ chuỗi version trên log.
- LittleFS, WiFi, I2S, ESP-IDF HTTP client và TLS bundle có sẵn trong framework; không thêm thư viện web/TLS khác chỉ để gọi API.
- `huge_app.csv`: app offset `0x10000`, size `0x300000`; filesystem tên `spiffs`, subtype `spiffs`, offset `0x310000`, size `0xE0000`. LittleFS sử dụng phân vùng filesystem này. Có coredump ở `0x3F0000`; không chồng lấn khi thay layout.
- Layout này không có hai slot OTA. Chuyển board/flash/partition phải kiểm tra lại, không dùng nguyên cấu hình cho mọi biến thể ESP32.

## 5. Cấu hình và bí mật

Mẫu bên dưới chỉ là template trống; **không phải thông tin thật**:

```cpp
#pragma once
namespace Config {
constexpr char WIFI_SSID[] = "";
constexpr char WIFI_PASSWORD[] = "";
constexpr char SEPAY_TOKEN[] = "";
constexpr char ACCOUNT_NUMBER[] = "";
constexpr int I2S_DOUT = 25;
constexpr int I2S_BCLK = 26;
constexpr int I2S_LRC = 27;
constexpr unsigned VOLUME = 10; // 0..21
constexpr unsigned POLL_MS = 6000;
}
```

Quy tắc:

- Token là **SePay User API Bearer token**, không phải webhook API key.
- Tài khoản là chuỗi để giữ số 0 ở đầu; URL hiện tại giả định số tài khoản chỉ gồm chữ số.
- `include/config.h` nằm trong `.gitignore`; một bản clone sạch có thể không có file này. AI triển khai phải tạo file cấu hình trống nếu thiếu, không phát minh bí mật và không ghi đè file cấu hình thật nếu đã tồn tại.
- Không chép mật khẩu có trong mã tham khảo, token trong ảnh hay tài khoản thật vào docs, log hoặc test fixture.
- Token từng xuất hiện trong ảnh trao đổi. Đã khuyến nghị thu hồi và tạo mới; **chưa có bằng chứng token đã được thay**, không ghi là đã xử lý xong.
- `.gitignore` không bảo vệ bí mật đã từng commit, ảnh chụp hoặc firmware đã build. Không chia sẻ firmware chứa credentials như firmware công khai.
- Khi token hoặc tài khoản trống: không gọi SePay, vẫn có thể thử `tone`; có Wi-Fi thì có thể thử TTS.

## 6. Hợp đồng SePay User API

Nguồn chính thức: [API giao dịch SePay](https://docs.sepay.vn/api-giao-dich.html).

```http
GET https://my.sepay.vn/userapi/transactions/list?account_number=<ACCOUNT_NUMBER>&limit=20
Authorization: Bearer <SEPAY_USER_API_TOKEN>
```

Sau khi đã có mốc, thêm:

```text
&since_id=<lastId>
```

**`since_id` là bao gồm mốc (`>=`), không phải chỉ lớn hơn.** Ứng dụng vẫn phải bỏ `id <= lastId`.

Ví dụ JSON tổng hợp, không phải dữ liệu tài khoản thật:

```json
{
  "status": 200,
  "error": null,
  "messages": {"success": true},
  "transactions": [
    {
      "id": "102",
      "account_number": "0000000000",
      "transaction_date": "2026-01-01 10:00:00",
      "amount_in": "10000.00",
      "amount_out": "0.00"
    },
    {
      "id": "101",
      "account_number": "0000000000",
      "transaction_date": "2026-01-01 10:00:00",
      "amount_in": "150000.00",
      "amount_out": "0.00"
    }
  ]
}
```

Chỉ cần giữ `status`, `transactions[].id`, `transactions[].amount_in` trong JSON filter của firmware hiện tại. Không cần in toàn bộ thông tin người chuyển/mã tham chiếu/nội dung chuyển khoản.

Xử lý phản hồi:

1. Dùng ESP-IDF `esp_http_client`, GET, timeout 10000 ms; không tự theo redirect.
2. `Authorization` chỉ gắn vào request SePay, không dùng chung cho TTS.
3. Gom body vào bộ đệm tĩnh `char response[24576]`, chừa một byte kết thúc chuỗi; kiểm tra tràn trước khi copy trong `HTTP_EVENT_ON_DATA`.
4. Luôn cleanup HTTP client cả ở đường lỗi sau khi đã init thành công.
5. Chỉ xử lý khi transport trả `ESP_OK`, HTTP 200, không tràn response; parse JSON thành công, `status == 200`, `transactions` đúng kiểu array.
6. Xác thực từng dòng có ID khác 0 và `amount_in` không null trước khi sửa mốc hoặc tạo batch.
7. HTTP 401/403: token hoặc quyền; HTTP 429: hạn mức, tăng `POLL_MS` theo gói. Bản hiện tại không có backoff tự động.
8. Lỗi HTTP/JSON/thiếu trường không được làm mất mốc cũ. Log ngắn, không log Bearer header/body nguyên vẹn.

Bộ đệm parse phải như sau hoặc tương đương vùng tĩnh/heap kiểm soát được:

```cpp
static StaticJsonDocument<256> filter;
filter["status"] = true;
filter["transactions"][0]["id"] = true;
filter["transactions"][0]["amount_in"] = true;
static StaticJsonDocument<4096> doc;
auto error = deserializeJson(doc, response, responseLength,
                            DeserializationOption::Filter(filter));
```

`deserializeJson` thay nội dung document cho lượt parse mới. Hai document này được tái sử dụng tuần tự trong một loop task; không được gọi đồng thời từ nhiều task.

## 7. Mốc giao dịch, hàng đợi và số tiền

Trạng thái cốt lõi:

| Biến | Ý nghĩa |
| --- | --- |
| `lastId: uint64_t` | ID mốc đã xử lý trong phiên RAM hiện tại |
| `baselineReady: bool` | Đã nhận response hợp lệ đầu tiên |
| `Transaction { uint64_t id, amount; }` | Một giao dịch chờ xử lý, số tiền VND nguyên |
| `pending[20]` | Batch chờ, cấp phát cố định |
| `pendingCount`, `pendingIndex` | Số phần tử và vị trí xử lý kế tiếp |
| `lastPoll: uint32_t` | Mốc millis sau lần polling gần nhất |
| `greeted`, `wifiWasConnected`, `storageReady` | Trạng thái lời chào, cạnh kết nối Wi-Fi và LittleFS |

### Lượt nhận dữ liệu hợp lệ đầu tiên

- Duyệt batch, lấy `lastId = max(id)`; batch rỗng thì mốc vẫn là 0.
- Đặt `baselineReady = true`, log sẵn sàng nhận tiền mới.
- **Không đọc lịch sử**. Muốn thử giao dịch thật phải chờ log này rồi mới chuyển tiền.

### Các lượt tiếp theo

- Chỉ nhận `id > lastId`.
- `amount_in` của SePay thường là chuỗi thập phân như `"150000.00"`.
- Bản hiện tại chuyển sang `double`, kiểm tra không âm, không vượt `999999999999`, không có phần lẻ, rồi mới chuyển `uint64_t`; không dùng `toInt()` 32-bit cho tiền/ID.
- Nếu gặp số tiền không hợp lệ trong batch đang tạo: hủy batch chờ mới, không nâng mốc.
- Sắp xếp tăng dần theo ID, không phụ thuộc thứ tự trả về. Hai giao dịch cùng ngày giờ phải vẫn là hai giao dịch độc lập.
- Lúc rảnh, lấy một phần tử. Nếu ID lớn hơn mốc: cập nhật `lastId` trước khi gọi TTS; nếu `amount > 0` thì đọc, bằng 0 thì không đọc nhưng vẫn tiến mốc.
- Do vậy giao dịch tiền ra (`amount_in == 0`) không tạo thông báo tiền vào.
- Không lấy batch mới khi vẫn còn pending hoặc đang phát audio.
- Câu đọc: `Thanh toán thành công, đã nhận <amount> đồng`.

**Ngữ nghĩa lỗi cần giữ rõ:** mốc hiện tại tăng khi bắt đầu xử lý giao dịch, không chờ loa đọc xong. Nếu tải/phát MP3 lỗi, không tự retry giao dịch đó. Đây không phải exactly-once hay bảo đảm phát ít nhất một lần. Không thay đổi hành vi này một cách âm thầm khi tích hợp.

Giới hạn batch: API chỉ lấy 20 giao dịch, từ cửa sổ gần nhất; `since_id` không biến `limit=20` thành cơ chế phân trang thu đủ. Khi chạm 20 có log cảnh báo. Mất mạng lâu, nhiều giao dịch hoặc thời gian phát dài có thể gây bỏ sót. Không tuyên bố không mất giao dịch.

## 8. HTTPS, NTP và xung đột header TLS đã gặp

Khi Wi-Fi vừa kết nối:

```cpp
configTime(0, 0, "pool.ntp.org", "time.google.com");
```

Đợi `time(nullptr) >= 1700000000` trước khi tải TTS/gọi SePay. Đây là ngưỡng kiểm tra sơ bộ đồng hồ đã có giá trị, không phải chứng minh giờ chính xác; xác minh chứng chỉ vẫn là bắt buộc.

Dùng root bundle ESP-IDF:

```cpp
#include <esp_http_client.h>
extern "C" esp_err_t esp_crt_bundle_attach(void* conf);
// ... cấu hình từng HTTP client:
config.crt_bundle_attach = esp_crt_bundle_attach;
config.disable_auto_redirect = true;
```

Lý do khai báo symbol SDK trực tiếp trong bản hiện tại:

- Arduino `WiFiClientSecure` có một header cũng tên `esp_crt_bundle.h`, có thể che header SDK.
- Khi include tên ngắn đó đã gặp lỗi build: `'esp_crt_bundle_attach' was not declared in this scope`, compiler gợi ý `arduino_esp_crt_bundle_attach`.
- Hàm Arduino có tên gần giống nhưng không đồng nghĩa với SDK bundle đầy đủ; bản Arduino cần được cấp bundle riêng, không được đổi tên hàm theo gợi ý compiler rồi coi là đã an toàn.
- Bản cuối dùng symbol `esp_crt_bundle_attach` của ESP-IDF, đã link và chạy được trên phiên bản ghim ở trên.
- Không chữa lỗi bằng `setInsecure()`, bỏ hostname check hoặc HTTP thường. Đổi framework thì kiểm tra lại API và include tương ứng, không giả định workaround này bất biến trên mọi phiên bản.

## 9. Pipeline TTS bắt buộc để không tái phát lỗi

**Quyết định đã dùng:** tải MP3 hoàn chỉnh qua HTTPS có xác minh chứng chỉ, lưu file flash nội bộ, sau đó mới đưa file hữu hạn cho decoder. Không stream trực tiếp TTS bằng `audio.connecttohost()`.

Endpoint:

```text
https://translate.google.com/translate_tts?ie=UTF-8&client=tw-ob&tl=vi&q=<PERCENT_ENCODED_UTF8_TEXT>
```

Đây là endpoint Google Translate TTS đã thử được, không phải hợp đồng dịch vụ có SLA. Số tiền/câu đọc được gửi sang Google; thông báo rõ khi đưa vào sản phẩm có yêu cầu riêng tư.

Thuật toán `speak(text)`:

1. Từ chối nếu Wi-Fi chưa kết nối, LittleFS chưa sẵn sàng, hoặc đồng hồ chưa qua ngưỡng NTP.
2. Percent-encode từng byte UTF-8 của câu đọc; không cắt ký tự tiếng Việt, không ghép nguyên chuỗi có khoảng trắng vào URL.
3. Mở `/speech.mp3` bằng `FILE_WRITE`, ghi đè câu trước. Chỉ một file/câu được sử dụng tại một thời điểm.
4. Tạo context download gồm `File`, tổng bytes, cờ lỗi, cờ `isMp3`; context còn sống suốt `esp_http_client_perform()` đồng bộ.
5. HTTP client: User-Agent `Mozilla/5.0`, timeout 10000 ms, bundle ESP-IDF, không redirect, header `Accept-Encoding: identity`. Không gắn token SePay.
6. Trong `HTTP_EVENT_ON_HEADER`, nhận Content-Type không phân biệt hoa thường và kiểm tra tiền tố `audio/mpeg`.
7. Trong `HTTP_EVENT_ON_DATA`, ghi **payload đã được HTTP client giải mã chunked** vào file. Không ghi header/chunk framing. Tổng dữ liệu tối đa **128 * 1024 byte**; kiểm tra giới hạn trước khi ghi, số byte ghi phải đủ, lỗi thì đánh dấu hỏng.
8. Sau request: lấy HTTP status và `esp_http_client_is_complete_data_received(client)` trước cleanup; đóng file trước khi mở cho audio.
9. Chỉ phát khi đồng thời: `ESP_OK`, HTTP 200, complete=true, không lỗi ghi/quá giới hạn, đúng MIME MP3, số bytes > 0. Sai điều kiện thì xóa file, log lỗi và trả false.
10. Phát bằng `audio.connecttoFS(LittleFS, "/speech.mp3")`, không dùng lại đường network stream.
11. Gọi `audio.loop()` liên tục trong vòng lặp chính để giải mã và xuất I2S.
12. Khi tới EOF, callback `audio_eof_mp3(const char*)` log kết thúc. Thư viện đóng file/chuyển trạng thái không chạy; callback **không tự đặt cờ giả để ép rảnh**.

Log kết thúc hiện có:

```text
[TTS] Da phat het MP3; tiep tuc kiem tra SePay.
```

Không dùng `connecttospeech()` của thư viện cũ làm đường tắt: mã tag đang dùng có HTTP port 80 và `memcpy(m_lastHost, speech, 256)` đọc cố định 256 byte từ buffer nguồn có thể ngắn hơn. Đây là rủi ro phát hiện qua đọc mã, không phải crash đã được chứng minh trong lượt thử người dùng. Đường cuối không gọi hàm này.

### LittleFS và vòng đời file

- Khởi tạo hiện tại: `storageReady = LittleFS.begin(true)`.
- Tham số `true` cho phép format nếu mount thất bại, không chỉ trường hợp flash hoàn toàn trống. Bản thử không lưu dữ liệu khác tại phân vùng này.
- Khi tích hợp vào firmware có filesystem/dữ liệu riêng: không giữ autoformat mù quáng; phải thiết kế lại việc mount/partition với chủ sở hữu dữ liệu.
- Không ghi đè hoặc xóa file trong khi decoder vẫn đang mở file đó.
- Mỗi câu đọc ghi flash, có hao mòn; phù hợp thử nghiệm, không mặc nhiên phù hợp lưu lượng giao dịch cao lâu dài.
- Không yêu cầu `uploadfs` vì firmware tự tạo file MP3 khi chạy. Không có asset audio giả hay file rỗng thay thế âm thanh thật.

## 10. Thứ tự vòng lặp và quyền sở hữu tài nguyên

Luồng hiện tại, theo đúng thứ tự ưu tiên:

```text
setup:
  Serial 115200 -> mount LittleFS -> cấu hình Audio/I2S
  -> WiFi STA + tự reconnect nếu đã có SSID
  -> đặt lastPoll = millis() - POLL_MS

loop:
  audio.loop()
  đọc Serial theo từng byte
  xử lý cạnh Wi-Fi kết nối/mất kết nối; kết nối mới thì bắt đầu NTP
  nếu mất mạng hoặc audio.isRunning(): delay(1), return
  nếu chưa chào:
    đợi đồng hồ hợp lệ -> đánh dấu greeted -> gọi speak(lời chào), return
  nếu còn pending:
    xử lý tối đa một giao dịch, cập nhật mốc, có tiền vào thì speakAmount(), return
  nếu đủ cấu hình SePay và (millis() - lastPoll >= POLL_MS):
    pollSepay(); lastPoll = millis()
  delay(1)
```

Chi tiết không được mất khi tích hợp:

- So sánh millis bằng hiệu số unsigned để chịu được wraparound.
- `POLL_MS` không phải chu kỳ cứng chính xác: request và thời gian đọc làm giãn khoảng cách lấy dữ liệu.
- Không chạy HTTPS đồng bộ trong lúc decoder đang phát; việc đó làm thiếu dữ liệu/giật âm thanh.
- Không tạo task audio thứ hai rồi cùng gọi một instance `Audio`, hoặc hai nơi cùng điều khiển port I2S.
- JSON tĩnh, batch, file MP3 và HTTP callback đều đang dựa vào giả định xử lý tuần tự. Nếu đổi sang nhiều task cần xác định chủ sở hữu/handoff rõ ràng, không chỉ thêm task tùy tiện.
- Khi đưa vào hệ thống có Wi-Fi/NTP/audio manager sẵn: dùng manager hiện có, không gọi lại `WiFi.begin`, mount filesystem hoặc khởi tạo I2S một lần nữa từ module thanh toán.
- Trong ứng dụng lớn, đổi tên/tách module được, nhưng phải giữ các bất biến về mốc ID, EOF hữu hạn, không chặn decoder, quyền sở hữu file và vùng nhớ TLS.
- Lời chào chỉ thử một lần mỗi phiên sau khi có giờ hợp lệ; lỗi lời chào không được mô tả như có retry tự động.

## 11. Giao diện thử qua Serial

Baud 115200; mỗi lệnh kết thúc LF/Newline. CR được bỏ qua, dòng trống không làm gì. Buffer lệnh 64 byte tính cả ký tự kết thúc, dòng quá dài bị từ chối.

| Lệnh | Hành vi |
| --- | --- |
| `tone` | PCM stereo giống nhau hai kênh, dạng sóng vuông tần số cơ bản 440 Hz, sample rate 16 kHz, khoảng 1 giây; không cần Wi-Fi/TTS/token |
| `150000` | Đọc câu nhận 150000 đồng qua pipeline TTS thật |
| `10000` | Thử lượt đọc tiếp theo để phát hiện lỗi không kết thúc file |

- Lệnh số tiền chỉ nhận chữ số, không dấu phân cách, không âm, tối đa `999999999999`; giá trị 0 bị bỏ qua.
- `tone` dùng biên độ PCM cố định thấp, không chịu `VOLUME`; ghi trực tiếp I2S_NUM_0, 16-bit stereo, rồi xóa DMA buffer.
- Khi đang phát hoặc còn hàng đợi, từ chối lệnh thử thay vì cắt thông báo.
- Lệnh thử tiền không cập nhật `lastId`, không tạo giao dịch ngân hàng, không thay thế kiểm thử API.

## 12. Nhật ký lỗi và cách sửa — bắt buộc giữ khi triển khai lại

### BUG-01 — Chỉ chào lúc khởi động, sau đó không thông báo

**Báo cáo thực tế:** API trên công cụ thử đã có giao dịch mới; ESP32 chỉ nói đã sẵn sàng; Serial lặp `[Audio] slow stream, dropouts are possible`.

**Bằng chứng mã:** `connecttohost()` khởi tạo `ST_WEBSTREAM`. Header `Content-Length` mới đổi sang `ST_WEBFILE`; nhánh Transfer-Encoding chunked chỉ bật cờ chunked. Với phản hồi TTS không có Content-Length, đường giải mã có thể vẫn coi nội dung là stream vô hạn. Trong main loop, `audio.isRunning()` giữ true khiến return trước nhánh SePay/pending.

**Sửa cuối:** HTTPS tải hết MP3 -> kiểm tra -> đóng file -> `connecttoFS()` -> EOF hữu hạn. Không chỉnh trực tiếp dependency trong `.pio/libdeps`, không thêm timeout tùy ý cắt tiếng, không bỏ kiểm tra busy để che lỗi, không lọc mất log cảnh báo.

**Chống tái phát:** không chỉ thử một câu chào. Phải thử hai số tiền liên tiếp và quan sát SePay HTTP 200 sau EOF cuối.

### BUG-02 — Guru Meditation / Stack canary khi bắt đầu HTTPS SePay

**Quan sát thực tế khi sửa BUG-01:** MP3 lời chào đã tới EOF, nhưng sau đó board panic/reboot. Log `Stack canary watchpoint triggered (loopTask)`.

**Bằng chứng:** giải mã backtrace chỉ tới các hàm SHA, `mbedtls_hmac_drbg_seed_buf`, ECP, TLS handshake và `esp_http_client_connect`. `pollSepay()` có `StaticJsonDocument<4096> doc` và filter local trên stack. Loop task mặc định khoảng 8 KB; frame của hàm tồn tại cả lúc HTTPS chạy, dù dòng parse nằm sau request.

**Sửa cuối:** chuyển document 4096 byte và filter 256 byte thành biến **static**, tái sử dụng tuần tự. Không chỉ tăng stack hoặc nuốt exception/reboot.

**Chống tái phát:** không đưa document/response/file buffer lớn trở lại biến local của hàm gọi TLS. Kiểm tra trên board: lời chào EOF -> lấy mốc SePay -> đọc thử hai câu -> tiếp tục polling, không panic/reset.

### BUILD-01 — Không tìm thấy `esp_crt_bundle_attach`

**Quan sát:** lỗi compile do include đụng tên header Arduino/SDK. Chi tiết và cách sửa nằm ở mục 8. Không thay bằng `arduino_esp_crt_bundle_attach` khi chưa cấp root bundle phù hợp; không bỏ xác minh TLS.

### REVIEW-01 — Đường `connecttospeech()` cũ có HTTP và đọc quá buffer nguồn

**Phân loại:** phát hiện qua đọc mã, không khẳng định đã gây lỗi quan sát trên board. Đã tránh bằng pipeline tải file; không dùng lại API cũ chỉ vì tên hàm tiện lợi.

### Các điểm sai ở tài liệu/mã tham khảo không được mang trở lại

- Chân DOUT/LRC khác sơ đồ thật.
- So sánh `transaction_date` thay vì ID: dễ bỏ giao dịch cùng giây.
- Chỉ nhìn `transactions[0]`: không xử lý đủ nhiều giao dịch mới trong một batch.
- Dùng kiểu `long`/chuyển chuỗi 32-bit cho số tiền lớn.
- Phụ thuộc màn hình, QR, nút bấm không có trong bộ phần cứng hiện tại.
- `setVolume(30)` không theo khoảng 0–21 của thư viện đang dùng.

## 13. Bằng chứng đã kiểm chứng và giới hạn của bằng chứng

Trên ESP32 thực tế qua COM7, smoke test cuối đã quan sát tuần tự:

1. Wi-Fi kết nối, NTP đủ điều kiện, TTS lời chào HTTP 200.
2. MP3 lời chào 23424 byte được mở từ LittleFS, decoder mono 24 kHz, 16-bit, 64 kbps; tới EOF.
3. SePay HTTP 200, lấy mốc giao dịch thành công.
4. Gửi Serial `150000`: TTS HTTP 200, MP3 34944 byte, tới EOF.
5. Gửi Serial `10000`: TTS HTTP 200, MP3 26496 byte, tới EOF.
6. SePay tiếp tục HTTP 200 sau khi đọc xong; trong lượt này không có `slow stream`, Guru Meditation hay reboot.

Kích thước MP3 là số quan sát của lượt thử, **không phải hằng số để test/pin**. Dịch vụ TTS có thể trả dữ liệu khác về sau.

Build cuối bản sửa: RAM tĩnh 87124/327680 byte; firmware 1226185/3145728 byte vùng app. Đây là số đo lịch sử của build đó, không phải ngân sách heap còn lại. TLS, decoder và filesystem còn dùng heap khi chạy.

Người dùng sau đó xác nhận lỗi đã fix. AI đã kiểm tra log decoder/EOF trên board, không trực tiếp nghe hay đo waveform từ loa. Lượt smoke của AI không tạo một giao dịch ngân hàng mới. Không viết báo cáo rằng AI đã chuyển tiền, đo âm lượng hoặc xác nhận âm thanh vật lý nếu chưa làm.

## 14. Kế hoạch kiểm chứng cho AI triển khai lại

### A. Build và nạp

Chạy từ thư mục dự án đích:

```text
pio run
pio device list
pio run -t upload --upload-port COMx
pio device monitor -p COMx -b 115200
```

Nếu `pio` chưa có trong PATH, dùng terminal PlatformIO hoặc executable trong môi trường PlatformIO đã cài. Trên máy đã dùng trước đây có executable `C:/Users/TranQuang/.platformio/penv/Scripts/platformio.exe`; đây là đường dẫn máy cũ, không đưa thành điều kiện bắt buộc cho repo.

Đóng Serial Monitor trước khi script/upload chiếm cùng cổng. Kiểm tra cáp dữ liệu, driver CP210x/CH340, BOOT nếu không nạp được. Không erase toàn bộ flash như thao tác thử mặc định.

### B. Kiểm thử chức năng tối thiểu

- Chưa cấu hình mạng: `tone` vẫn phát, không gọi SePay.
- Có Wi-Fi/NTP: lời chào tải thành công và có EOF.
- Có token/tài khoản: chờ mốc sẵn sàng, SePay HTTP 200.
- Gửi `150000`, chờ EOF; gửi `10000`, chờ EOF; phải có HTTP SePay tiếp theo.
- Người dùng chuyển khoản thật **sau khi có mốc**: thấy log `[SePay] ID=..., +... VND`, TTS đúng tiền, EOF và polling tiếp tục.
- Phản hồi lặp cùng ID không đọc lại; hai ID mới cùng giây phải được xử lý riêng, theo ID tăng dần.
- Giao dịch `amount_in=0` không đọc; số tiền không hợp lệ không bị thông báo thành số khác.
- Lỗi HTTP/JSON không tự tiến mốc. Kiểm thử được phần nào thì ghi bằng chứng phần đó, không tuyên bố đã chạy mọi tình huống chỉ vì build xanh.

### C. Kiểm thử trực tiếp đúng lỗi đã sửa

- Đường TTS phải xử lý được HTTP chunked mà không cần Content-Length để hoàn tất file.
- Kiểm tra sau EOF cuối vẫn polling, không chỉ “đã kết nối MP3”.
- Script Serial phải fail nếu xuất hiện panic/reboot/slow stream, nếu thiếu câu tiền đang chờ hoặc thiếu EOF tương ứng.
- Không đếm nhiều lời chào sau nhiều lần reboot là nhiều lần phát thành công. Đã gặp bẫy này khi điều tra; xác minh chuỗi yêu cầu -> câu tiền đúng -> EOF -> tiếp tục polling trong cùng phiên chạy.
- Nếu không có phần cứng, báo rõ chỉ build/kiểm tra được gì; không thay bằng dữ liệu giả rồi nói đã thử loa thật.

## 15. Giới hạn còn lại và quyết định phải xin yêu cầu khi mở rộng

| Giới hạn hiện tại | Hệ quả |
| --- | --- |
| Mốc trong RAM, lấy lại baseline sau reset | Không đọc bù giao dịch trong lúc tắt/reset; không tự đọc lịch sử |
| Batch 20 và không phân trang | Có thể bỏ giao dịch khi quá nhiều phát sinh giữa hai lần lấy |
| Mốc tiến trước khi phát thành công | Lỗi TTS có thể làm một giao dịch không được đọc; không tự phát lại |
| Tải TTS và gọi SePay đồng bộ khi rảnh | Độ trễ polling tăng theo mạng/độ dài hàng đợi; không phải realtime webhook |
| Google Translate TTS không SLA | Có thể giới hạn/đổi endpoint; có trao đổi nội dung tiền với bên thứ ba |
| MP3 ghi flash mỗi câu | Hao mòn flash; cần thiết kế khác nếu chạy tải cao lâu dài |
| LittleFS autoformat khi mount lỗi | Không tương thích lưu dữ liệu quan trọng chung phân vùng nếu chưa điều chỉnh |
| Chưa đối chiếu đơn hàng | Không đủ để tự chốt trạng thái thanh toán đơn hàng |

Lưu mốc NVS, retry/durable queue, phân trang, backend webhook, cache audio/offline speech, ghép đơn hàng, màn hình hay UI cấu hình là yêu cầu mở rộng riêng; chưa tồn tại trong bản này. Không ghi chúng như tính năng đã có. Nếu được yêu cầu thêm, phải định nghĩa chính sách mất/trùng thông báo và tiêu chí kiểm chứng trước khi đổi code.

## 16. Chỉ dẫn giao việc cho AI kế tiếp

Khi được yêu cầu triển khai lại:

1. Đọc tài liệu này, `src/main.cpp` và cấu hình build hiện có ở dự án đích; bảo toàn credentials và thay đổi của người dùng.
2. Chốt tài nguyên thực tế: board, flash, pin I2S, Wi-Fi/NTP owner, audio owner và filesystem owner. Dùng cấu hình tại đây nếu vẫn đúng bộ phần cứng, không tự đảo chân.
3. Tạo code thật có thể build và chạy end-to-end: HTTPS SePay -> parse/filter -> mốc ID/batch -> HTTPS MP3 hoàn chỉnh -> local playback -> EOF -> polling tiếp.
4. Giữ cơ chế kiểm soát bộ nhớ, cleanup HTTP/file, chứng chỉ TLS và lệnh thử Serial.
5. Không khôi phục stream TTS vô hạn hoặc JSON 4 KB local; đọc lại BUG-01 và BUG-02 trước khi hoàn tất.
6. Build đúng environment; nếu có board thì nạp và thử chuỗi liên tiếp trong mục 14. Không cần chuyển tiền tự động để kiểm tra giọng đọc; giao dịch thật do người dùng chủ động thử.
7. Bàn giao file đã đổi, kết quả kiểm chứng thực tế, bước chạy và giới hạn. Không để stub, dữ liệu giao dịch giả hoặc câu thông báo hardcode thay cho đường API thật.

**Tiêu chí hoàn tất:** không chỉ nghe được lời chào; hệ thống phải thoát trạng thái phát sau mỗi câu, tiếp tục lấy SePay, nhận tiền vào mới theo ID và phát được những câu tiếp theo mà không kẹt hoặc tràn stack.
