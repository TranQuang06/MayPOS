# Java POS → UART → TFT F103 v3

Cập nhật11/11/2026: firmware được người dùng chỉ định là [STM32F103_HienBill_v3](../../STM32_HienBill/STM32F103_HienBill_v3/README.md), **STM32F103C8/ST7789 240×320**. Không dùng mô tả F411/172×320 hoặc đường dẫn `STM32_HienBill/doc/` cũ làm nguồn nạp. Khối chỉ hiển thị snapshot bill, không quyết định thanh toán/Supabase/tiến trình bếp.

## Kết nối tự động, không chọn COM

Java luôn bật cả TFT và loa. Cắm mỗi board qua một USB–UART, chạy `run-pos.ps1`/`run-pos.cmd` bình thường; không chọn COM7, không cấu hình `pos.serial.port`, không dùng `pos.serial.enabled=false` hoặc `-SpeakerOnly` để nhường cổng. Hợp đồng nhận dạng chung tại [root07 §12.6](../../doc/07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026).

```text
POS_IDENTIFY <32 hex thường>\n
POS_DEVICE 1 <cùng nonce> STM32_TFT <UID96 24 hex hoa> 1\n
```

`\n` là byte LF; đúng một dấu cách mỗi trường, không CR/trường dư. UID là word0→word1→word2, mỗi word8hex từ HAL_GetUIDw0/1/2, giữ số0 đầu. Java đối chiếu nonce/type/UID/wire rồi trao **cùng handle đang mở** cho TFT; không nhận dạng theo tên adapter/COM hoặc gửi SCREEN tới cổng lạ. Loa trả type `ESP32_SPEAKER`, EFuse ID12hex và wire2, không dùng decoder nhị phân TFT.

Một bộ discovery enumerate/probe chung, mỗi cổng một owner; cổng đang nối không bị mở/probe lại bởi nút **Tìm lại thiết bị tự động**. Cổng lạ/bận được bỏ qua/nhả; nhiều thiết bị cùng role thì báo mơ hồ, không tự chọn theo số COM. Rút/cắm lại được tìm trên COM mới; riêng phiên tiền của loa còn pin UID và kiểm boot/session/SYNC, không được gửi lệnh/secret sang ESP khác. Nonce/UID chỉ định tuyến trên dây tin cậy, không phải xác thực mật mã hoặc receipt.

## Dây nối và nạp đúng target

| Kênh | Nối vào F103C8 |
|---|---|
| USB–UART TX logic3,3 V | PA3/USART2_RX |
| USB–UART RX | PA2/USART2_TX |
| USB–UART GND | GND chung |
| ST-Link SWDIO/SWCLK/GND/VTref | PA13/PA14/GND/3,3 V tham chiếu target |

USART2 dùng115200/8N1, không flow control. ST-Link nạp/debug, **không thay USB–UART**. Giữ nguyên SPI/pin/rotation/geometry của v3; chi tiết nguồn/panel tại README firmware. Không dùng UART5 V/RS-232, không nối hai nguồn cấp vào nhau. Đóng app/monitor và đối soát mọi khoản tiền trước nạp/reset. DTR/RTS được Java hạ trước mở nhưng driver/adapter vẫn có thể reset; không hứa tuyệt đối không reset.

Firmware cũ không có identity sẽ không được auto-bind; cần nạp cả TFT và ESP mới trước dùng Java mới. Người dùng chọn thử/nạp board sau trong lượt này, không báo đã nạp hoặc cắm-rút PASS.

## Giao thức hiển thị vẫn binary v1

jSerialComm2.11.2; frame syncA5 5A, version1/type/sequenceu32 little-endian/lengthu16/JSON UTF-8/CRC-16-CCITT-FALSE, payload tối đa4096 byte. Decoder nhận phân mảnh/ghép, resync sau lỗi, timeout giữa byte500 ms. SCREEN chờ ACK cùng sequence/NACK, timeout1500 ms. ACK chỉ chứng minh hoàn tất ghi SPI ở firmware, **không chứng minh ảnh panel hoặc tiền đã nhận**.

Parser F103 chỉ nhận ASCII discovery ngoài frame nhị phân. Query-looking bytes trong payload/CRC/frame chưa hoàn tất không được xử lý thành nhận dạng; query không render hoặc thay mốc stale của SCREEN. Reply nhận dạng83 byte, nonce buffer32 byte/trạng thái nhỏ, không heap; IRQ chỉ nhận byte, main loop xử lý/transmit. CRC/NACK/render-before-ACK giữ nguyên.

## Snapshot và vòng đời UI

- Snapshot chỉ từ giỏ hiện tại: DRAFT→Đang chọn món, PENDING→Đang xác nhận, UNKNOWN→Chưa rõ thanh toán, PAID→mã đơn/tổng từ server/Đã thanh toán. Không biến chờ SePay hoặc tiếng loa thành PAID.
- PAID giữ tới **Đơn mới**; giỏ rỗng/bỏ nháp/Đơn mới/login/logout về chờ. Đăng nhập lại xuất snapshot nháp còn giữ, không đổi UUID thanh toán. History/admin/event bếp không thay TFT bằng đơn đang xem.
- Lỗi TFT không khóa bán hàng hay thay trạng thái nghiệp vụ. UART loa khác: tự thanh toán chuyển khoản cần dữ liệu loa/phiên hợp lệ, tiền mặt không phụ thuộc loa.
- UI hiển thị role/UID/COM thật và trạng thái nhận dạng/ACK/NACK/timeout; mở COM hoặc nhận UID chưa phải ACK. I/O/discovery chạy nền; UI chỉ nhận snapshot trạng thái, không chờ quét cổng.
- Một SCREEN in-flight, gộp về snapshot mới nhất, heartbeat2 giây/đổi trang4 giây; thay snapshot về trang đầu. Reconnect gửi latest, không replay lịch sử chỉnh món. Thoát app nhả các owner/handle.
- NFC trước chia dòng: **28 code point/dòng**,10 dòng/trang, title/status/total40. Dọc cao320/rộng240: lề8 px mỗi bên và font8×16 cho224 px/28 ô. Java và parser TFT đã đồng bộ28, renderer có compile-time guard, không đổi geometry/font/rotation/stripe. Giữ đủ200 món/ghi chú2000 ký tự, không cắt bill; total VND nguyên/BigDecimal. Phải nạp TFT + khởi chạy Java mới, không nạp ESP; proof render2 trang và biên10×28 tại [§22](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#22-sửa-ngắt-dòng-bill-tft-dọc-ngày-11112026), không physicalPASS.

## Nguồn và kiểm chứng

- Java: [UartDiscovery](../java-pos/src/main/java/vn/pos/serial/UartDiscovery.java) phân handle; [SerialDisplay](../java-pos/src/main/java/vn/pos/serial/SerialDisplay.java) SCREEN/ACK; [UartProtocol](../java-pos/src/main/java/vn/pos/serial/UartProtocol.java) framing; BillProjection chụp giỏ bất biến; PosWindow sở hữu lifecycle cả hai role.
- Firmware: [bill_app.c](../../STM32_HienBill/STM32F103_HienBill_v3/Core/Src/bill_app.c) USART2/ring/main-loop/UID; [bill_protocol.c](../../STM32_HienBill/STM32F103_HienBill_v3/Core/Src/bill_protocol.c) binary/discovery; [test parser thật](../../STM32_HienBill/STM32F103_HienBill_v3/tests/test_bill_protocol.c).
- Proof mới ngày11/11 tại [nhật ký §20](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#20-tự-nhận-dạng-uart-java-esp32-và-tft-f103-ngày-11112026): tách build/regression/UI mô phỏng với phần cứng thật chưa thử/nạp. Không lấy21 tests/SerialSmoke COM7/ảnh host172×320 lịch sử gán thành proof firmware F103/discovery hiện hành.
- [§19](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026) là happy path tiền thật v1 trước discovery: loa→Java auto→bếp nhận, không proof cắm/rút mới. Loa không có TFT/QR nhưng không loại màn F103.
