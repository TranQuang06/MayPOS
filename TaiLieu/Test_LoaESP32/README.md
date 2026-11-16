# Thử loa chuyển khoản ESP32 DevKit + MAX98357

Không cần TFT, nút bấm, thẻ nhớ hay PSRAM. Dùng PlatformIO, Arduino ESP32 2.0.17 (platform 6.9.0); ghim audioI2S tag 2.0.6 để hỗ trợ ESP32 không PSRAM. Phân vùng `huge_app.csv` dành cho flash 4 MB, không có OTA.

## Đấu dây theo hình

| MAX98357 | ESP32 / kết nối |
| --- | --- |
| VDD / VIN | 5V ổn định |
| GND | GND chung với ESP32 |
| DIN | GPIO25 |
| BCLK | GPIO26 |
| LRC / LRCLK | GPIO27 |
| SD / SD_MODE | Để hở nếu module đã có điện trở kéo lên; nếu module bị mute, kiểm tra sơ đồ module và kéo SD lên 3.3V để bật |
| GAIN | Để hở như hình (thường gain 9 dB) |
| VO+, VO- | Hai đầu loa |

**Không nối VO- xuống GND**: đầu ra loa là cầu BTL. Không cấp nguồn ampli từ chân 3.3V của ESP32. Dùng nguồn 5V đủ dòng cho loa (khuyến nghị 1–2 A); nối chung GND. Không nối song song hai nguồn 5V USB/ngoài nếu board không có bảo vệ phù hợp. Bắt đầu âm lượng thấp; nếu ESP32 reset khi loa phát, kiểm tra nguồn/cáp. Chỉ dùng Wi-Fi 2.4 GHz.

## Cấu hình

Sửa `include/config.h`:

- `WIFI_SSID`, `WIFI_PASSWORD`: mạng có Internet.
- `SEPAY_TOKEN`: **User API token**, không phải webhook API key.
- `ACCOUNT_NUMBER`: số tài khoản đã liên kết SePay, giữ nguyên số 0 đầu.
- `VOLUME`: 0–21, mặc định 10; `POLL_MS`: mặc định 6000 ms, tăng nếu gói SePay giới hạn lượt gọi.

File cấu hình đã được bỏ qua trong Git để tránh lộ mật khẩu/token. Ban đầu để trống: vẫn build và dùng được `tone`; chưa gọi SePay. Không lấy lại mật khẩu từ mã tham khảo.

## Nạp và thử

Trong thư mục này, dùng nút PlatformIO **Upload**, sau đó **Serial Monitor**, baud **115200**, gửi lệnh có kết thúc **LF / Newline**. Hoặc dùng terminal PlatformIO:

```text
pio run
pio run -t upload
pio device monitor -b 115200
```

Nếu có nhiều cổng, thêm `--upload-port COMx` khi upload và `-p COMx` khi mở monitor. Nếu không thấy cổng, kiểm tra cáp USB truyền dữ liệu và driver CP210x/CH340. Nếu không tự vào chế độ nạp, giữ BOOT khi hiện Connecting.

1. Gửi `tone` + Enter: phát 440 Hz khoảng một giây, không cần Wi-Fi/token. Tone có biên độ PCM cố định thấp, không dùng `VOLUME`. Không nghe: kiểm tra DIN/BCLK/LRC, GND, nguồn, SD và hai đầu loa trước khi thử API.
2. Điền Wi-Fi, build/nạp lại. Chờ log IP và lời chào. Gửi `150000` + Enter: thử câu “Thanh toán thành công, đã nhận 150000 đồng”. Chỉ nhập chữ số, không dấu phân cách; phạm vi 1–999999999999.
3. Điền token và tài khoản, build/nạp lại. Chờ log `[SePay] Da lay moc ... San sang nhan tien moi` rồi mới chuyển khoản thử. Giao dịch tiền vào mới sẽ được đọc; tiền ra không đọc. Khi đang đọc hoặc còn hàng đợi giao dịch, lệnh thử bị từ chối để không ngắt thông báo.

## Cách hoạt động và giới hạn bản thử

- Dùng [SePay User API transactions/list](https://docs.sepay.vn/api-giao-dich.html), Bearer token, lọc theo tài khoản, `limit=20`, `since_id` (bao gồm ID mốc). HTTPS SePay xác minh chứng chỉ bằng root bundle ESP-IDF và cần đồng bộ NTP. Không in token hay toàn bộ JSON giao dịch lên Serial.
- Lần lấy dữ liệu thành công đầu tiên chỉ lấy ID mốc, **không đọc lịch sử**. Mốc lưu trong RAM: mỗi lần reset lại lấy mốc mới; giao dịch phát sinh trong thời gian tắt máy có thể không được đọc.
- Xếp giao dịch mới tăng dần theo ID; không dùng ngày giờ làm khóa, nên các giao dịch cùng giây vẫn độc lập. Xử lý tuần tự, chỉ gọi API khi loa rảnh để không làm giật bộ giải mã MP3. Bộ đệm JSON nằm trong vùng tĩnh, không chiếm stack 8 KB của loop task trong lúc TLS bắt tay.
- Chỉ đọc số tiền VND nguyên dương; hỗ trợ chuỗi số tiền SePay dạng `150000.00`. Không gọi API khi chưa cấu hình token/tài khoản.
- Đây là bản thử tối đa 20 giao dịch/đợt, **không bảo đảm thu đủ khi có hơn 20 giao dịch giữa hai lần lấy**, ví dụ mất mạng lâu hoặc loa bận. Log cảnh báo khi chạm giới hạn. Không dùng như sổ kế toán hay cơ chế xác nhận thanh toán duy nhất.
- Mốc được tăng khi bắt đầu xử lý từng giao dịch; lỗi TTS được ghi log nhưng không tự phát lại. Có thể dùng Serial nhập số tiền để nghe lại thủ công.
- Giọng nói dùng endpoint Google Translate TTS qua Internet, không phải dịch vụ có SLA; có thể bị giới hạn hoặc thay đổi. Cả TTS và SePay dùng HTTPS xác minh chứng chỉ bằng root bundle ESP-IDF, cần NTP đồng bộ giờ. Không gửi token SePay sang Google; số tiền/câu đọc được gửi đến Google.
- MP3 được tải hoàn chỉnh, kiểm tra HTTP 200, loại `audio/mpeg`, trạng thái tải đầy đủ và giới hạn 128 KB, rồi phát từ `/speech.mp3` bằng LittleFS trong flash nội bộ. Không cần thẻ nhớ. Không dùng `connecttohost()` để phát trực tiếp TTS: phản hồi chunked không có Content-Length có thể bị thư viện cũ coi là radio vô hạn, giữ `isRunning()` và chặn SePay.
- Phân vùng filesystem có sẵn trong `huge_app.csv` được khởi tạo LittleFS (format nếu chưa mount được) lần đầu; không lưu dữ liệu riêng trong phân vùng này. Mỗi câu đọc ghi đè file MP3, có hao mòn flash; phù hợp thử nghiệm, không phải thiết kế chạy lưu lượng lớn lâu dài.
- Sau mỗi câu đọc phải thấy `[TTS] Da phat het MP3; tiep tuc kiem tra SePay.` rồi tiếp tục log HTTP SePay. Đây là xác nhận giải mã/phát tới EOF, không phải phép đo âm thanh vật lý ở loa.
- HTTP 401/403: kiểm tra token/quyền User API. HTTP 429: tăng `POLL_MS`. Log chờ NTP: kiểm tra Internet/DNS/NTP. Có log giao dịch mà không có tiếng: thử `tone`, sau đó thử TTS để tách lỗi phần cứng và dịch vụ giọng nói.

## Kiểm chứng trên máy phát triển

Đã build và nạp bản sửa vào ESP32 thực tế qua COM7. Smoke test qua Serial: lời chào kết thúc MP3, SePay HTTP 200 và lấy mốc ID thành công; gửi `150000` rồi `10000`, mỗi câu đều tải MP3 HTTP 200, giải mã mono 24 kHz và kết thúc file; sau đó SePay tiếp tục HTTP 200. Trong lượt thử không có `slow stream`, panic hay reset. Chưa trực tiếp nghe/đo âm thanh đầu ra, chưa tạo giao dịch ngân hàng mới trong lượt kiểm chứng này.

Build bản sửa: RAM tĩnh 87.124 / 327.680 byte; firmware 1.226.185 / 3.145.728 byte phân vùng ứng dụng. Các số này không bao gồm heap cấp phát lúc chạy TLS/MP3.
