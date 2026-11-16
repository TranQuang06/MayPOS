# Dock/thẻ rung — cấu hình phần cứng hai thẻ

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Giao tiếp](07_Giao_Tiep_He_Thong.md) · [Bản ghi Supabase](../MayPos/doc/07_Dinh_Huong_Supabase_ServerPos.md)

Cập nhật thiết kế **16/11/2026**, theo cấu hình người dùng đã xác nhận: **dock STM32F103C8T6 quản lý đúng hai thẻ**, ESP32 dock nhận lệnh đẩy từ Supabase và chuyển UART tới STM32. Hướng này thay MQTT Java–dock trước đây. **Đã chốt thiết kế, chưa có bằng chứng firmware dock hoặc thử phần cứng**; Java–Android đang chạy vẫn không dock, thanh toán thẻ NULL, đơn mới ngay sau thanh toán, hoàn tất không gate trả thẻ.

Database hiện hành vẫn đúng năm bảng nghiệp vụ; lần cập nhật tài liệu này không tạo bảng/RPC/migration hoặc ghi hosted. Hợp đồng lệnh Supabase, quyền thiết bị, cách nhận lệnh và xác nhận kết quả còn phải thiết kế theo [07](07_Giao_Tiep_He_Thong.md) và [10](10_Diem_Chua_Chot.md). Không suy ra Supabase hiện có queue lệnh hoặc bảo đảm chống thực thi lặp. Phân bổ/lần cấp/thứ tự/dedup vận hành vẫn ở RAM; chưa có durable recovery sau restart.

ESP32 dock là khối riêng với ESP32 loa chuyển khoản. Giữ nguyên [08](08_Loa_Chuyen_Khoan.md) và [UART loa revision 2/SePay v1](07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1); bằng chứng loa/POS/bếp đã ghi nhận không chứng minh dock hoặc cho phép áp NVS loa sang dock.

## 8. Cấu hình phần cứng đã chốt

### 8.1 Thành phần và phân công

- STM32F103C8T6: đọc bốn input cơ khí, điều khiển hai LED, một buzzer và hai servo; giao tiếp một nRF24L01+ để gọi/dừng và nhận phản hồi của hai thẻ.
- Hai nút nhấn riêng là **nút gọi thẻ 1/thẻ 2**, không phải nút xác nhận trả.
- Hai công tắc hành trình riêng: thẻ trượt vào khe sẽ đè công tắc; công tắc xác nhận hiện diện/trả theo điều kiện ở §10.2.
- Hai servo đẩy thẻ khỏi hai khe; mỗi servo một dây điều khiển PWM.
- ESP32 dock nhận lệnh đẩy thẻ từ Supabase rồi chuyển UART tới STM32; không dùng UART nạp code cho đường nội bộ này.
- Người dùng tự thiết kế nguồn phù hợp; không chọn sạc trong dock, RFID/NFC hoặc đo pin/motor.

### 8.2 Bảng chân STM32

Tên dưới đây là tên GPIO, không phải số chân vật lý trên vỏ LQFP48. Dùng SPI1, USART1 và timer mặc định, không cần remap.

| Khối | Tín hiệu | GPIO STM32 | Cấu hình |
|---|---|---|---|
| nRF24L01+ | SCK | PA5 | SPI1_SCK |
| nRF24L01+ | MISO | PA6 | SPI1_MISO |
| nRF24L01+ | MOSI | PA7 | SPI1_MOSI |
| nRF24L01+ | CSN | PA4 | Output push-pull, mặc định HIGH |
| nRF24L01+ | CE | PB0 | Output push-pull, mặc định LOW |
| nRF24L01+ | IRQ | PB1 | Input EXTI1, cạnh xuống |
| Nút gọi thẻ 1 | CALL1 | PA0 | Input pull-up, nhấn nối GND |
| Nút gọi thẻ 2 | CALL2 | PA1 | Input pull-up, nhấn nối GND |
| Công tắc khe 1 | PRESENT1 | PB10 | Input pull-up, có thẻ LOW; EXTI10 nếu dùng ngắt |
| Công tắc khe 2 | PRESENT2 | PB11 | Input pull-up, có thẻ LOW; EXTI11 nếu dùng ngắt |
| LED thẻ 1 | LED1 | PB12 | Output push-pull, điện trở hạn dòng riêng |
| LED thẻ 2 | LED2 | PB13 | Output push-pull, điện trở hạn dòng riêng |
| Buzzer | BUZZER | PA8 | GPIO hoặc PWM TIM1_CH1 qua transistor |
| Servo khe 1 | SERVO1 | PB6 | PWM TIM4_CH1 |
| Servo khe 2 | SERVO2 | PB7 | PWM TIM4_CH2 |
| UART tới ESP32 | TX | PA9 | USART1_TX |
| UART từ ESP32 | RX | PA10 | USART1_RX |
| Nạp/debug | SWDIO | PA13 | Giữ riêng cho ST-Link |
| Nạp/debug | SWCLK | PA14 | Giữ riêng cho ST-Link |
| Reset | NRST | NRST | Header nạp và nút reset |

Hai servo dùng chung chu kỳ TIM4, độ rộng xung mỗi kênh độc lập. Buzzer TIM1 không chiếm timer servo. PB10/PB11 chung nhóm IRQ EXTI10–15 nhưng đọc và xử lý riêng từng công tắc.

### 8.3 UART nội bộ, tách cổng nạp ESP32

Với ESP32-WROOM-32/DOIT DevKit V1 thường, không PSRAM:

| STM32 | ESP32 dock |
|---|---|
| PA9 / USART1_TX | GPIO16 / UART2_RX |
| PA10 / USART1_RX | GPIO17 / UART2_TX |
| GND | GND |

Logic 3,3 V, GND chung; cấu hình đề xuất 115200 baud, 8N1, không flow control. Giữ GPIO1/TX0 và GPIO3/RX0 cho USB nạp/log. GPIO16/17 có thể bị PSRAM chiếm trên WROVER; cần đối chiếu module ESP32 dock thực tế trước PCB. Không áp sơ đồ này cho mọi dòng ESP32.

UART dock khác USART2 PA2/PA3 của TFT và UART0 của loa. Wire format, CRC, ID lệnh, ACK/kết quả, timeout và reconnect của UART dock chưa chốt; không tự dùng giao thức TFT hoặc loa.

### 8.4 Đấu nối và yêu cầu điện/cơ khí

- Nút gọi/công tắc: COM → GND, NO → input, pull-up ngoài khoảng 10 kΩ lên 3,3 V; tác động LOW. Cần chống dội firmware, thời gian lọc phải đo/chọn khi thử. Đấu NO không phân biệt đứt dây với không có thẻ.
- Servo: PB6/PB7 chỉ là tín hiệu. Nguồn theo điện áp và dòng kẹt/stall của servo thực tế, GND chung; không cấp servo từ GPIO hoặc mặc định lấy từ nguồn 3,3 V MCU. Tách đường dòng tải khỏi mass nhỏ của MCU/RF, có tụ đệm gần đầu nối.
- Servo RC thông thường có thể bắt đầu thử ở khoảng 50 Hz/chu kỳ 20 ms; loại servo, độ rộng xung, góc nghỉ/đẩy, thời gian giữ/thu phải hiệu chỉnh theo cơ cấu, tránh giữ tải kẹt. Kiểm tra servo nhận tín hiệu 3,3 V, thêm bộ đệm chuyển mức nếu cần. Trạng thái reset không được tạo chu trình đẩy ngoài ý muốn.
- Buzzer qua NPN/MOSFET với điện trở phù hợp, giữ OFF khi reset. Loại active dùng bật/tắt, passive dùng PWM; chọn bảo vệ tải cảm theo loại còi thực tế, không mặc định mọi piezo cần diode dập xung.
- LED có điện trở hạn dòng riêng; dòng báo thông thường khoảng 2–5 mA là định hướng thiết kế. Mã nháy/trạng thái hiển thị chưa chốt; không dùng LED thay phản hồi ứng dụng RF.
- STM32: 100 nF sát từng cặp nguồn và tụ tổng gần MCU; đấu đủ VDD/VSS, VDDA/VSSA, VBAT theo cấu hình không pin backup. BOOT0 kéo xuống, PB2/BOOT1 có trạng thái xác định; header SWD gồm PA13/PA14/NRST/GND/Vref 3,3 V. HSI có thể dùng khi thử; HSE 8 MHz là lựa chọn khuyến nghị, chưa là linh kiện bắt buộc đã chốt.
- nRF24L01+: VCC 3,3 V, không cấp 5 V; bố trí 100 nF và khoảng 10 µF sát đầu nguồn module. Pull-down CE, pull-up CSN để reset an toàn; SPI ngắn, anten tránh đồng/kim loại/dây tải và tránh đặt sát anten ESP32.
- Đầu nối nên phân cực, ghi rõ khe/thẻ 1–2; đánh số cố định vì công tắc không nhận diện danh tính thẻ.

Nguồn tham chiếu thiết kế: [ST STM32F103x8/xB](https://www.st.com/resource/en/datasheet/stm32f103c8.pdf), [Nordic nRF24L01+](https://devzone.nordicsemi.com/cfs-file/__key/communityserver-discussions-components-files/4/nRF24L01P_5F00_PS_5F00_v1.0.pdf). Tham chiếu linh kiện không thay bằng chứng đo/kiểm chứng trên board.

## 9. Quản lý thẻ tại Java

Mỗi thẻ gắn một khe cố định. Java chọn lần lượt, bỏ qua thẻ chưa khả dụng, quay vòng; dock chỉ thực hiện đúng mã thẻ. Một thẻ không phục vụ hai bill đang dùng. Không dùng pin hoặc giám sát kẹt làm tiêu chí lựa chọn.

Không dùng một enum để gộp trạng thái cấp, khe và rung:

| Trục logic | Giá trị/ý nghĩa |
|---|---|
| Cấp | `KHA_DUNG`, `GIU_CHO_DON`, `DA_CAP` |
| Khe | Có thẻ, không có thẻ, chưa rõ theo cảm biến |
| Rung | Đang rung, đã dừng, chưa rõ theo phản hồi |
| Liên kết | Bill hiện tại, nhận diện lần cấp, lệnh cấp và RF hiện tại |

Các trục trên là mô hình vận hành RAM dự kiến, không schema cloud đã triển khai. Bill hiện tại có thẻ NULL; chưa có bảng `TheRung` hoặc hợp đồng lệnh dock trong Supabase. Liên kết bill–thẻ/lần cấp ở RAM khi thử hardware; trả hợp lệ xóa liên kết hiện tại trong phiên sau xác nhận logic. Hết rung, nút dừng hoặc lệnh dừng không giải phóng thẻ. Thiết kế lưu/chuyển lệnh qua Supabase cần hợp đồng riêng, không tự tạo thêm bảng lịch sử thẻ.

## 10. Cấp và trả bằng cảm biến

### 10.1 Cấp thẻ

Ở giai đoạn hardware tương lai, Java chỉ phát `CAP_THE` sau thanh toán và sau Android tự RPC nhận khi đọc đủ/sẵn hiển thị. Mốc chuẩn `tien_trinh_bep.bep_nhan_luc`, không bill; commit/Realtime không thay bếp nhận. Gate cấp này không cản thanh toán hoặc tạo đơn mới ở giai đoạn không dock.

Dock chỉ trả kết quả cuối qua `PHAN_HOI_LENH`, liên kết lệnh gốc bằng `phan_hoi_cho`:

| Kết quả `CAP_THE` | Ý nghĩa |
|---|---|
| `THANH_CONG` | Cảm biến xác nhận thẻ rời khe đúng sau thao tác cấp |
| `TU_CHOI` | Không bắt đầu thực hiện lệnh |
| `CHUA_RO_KET_QUA` | Không đủ bằng chứng kết luận cấp thành công/thất bại |

Không dùng ACK truyền tin, chạy servo hoặc ESP32 nhận lệnh thay công tắc nhả ổn định. Servo đã quay không chứng minh thẻ đã ra; quá thời gian mà công tắc chưa nhả thì báo chưa rõ/lỗi, không tự đẩy lặp vô hạn. Không truyền `DANG_XU_LY`; bên điều phối chỉ biết đang chờ kết quả. Khi chưa rõ, giữ phân bổ, không tự cấp cơ cấu lần nữa/chọn thẻ thay thế. Công tắc nhả không tự chứng minh khách đã nhận thẻ; thu ngân giao thẻ.

### 10.2 Trả thẻ

**Trượt thẻ vào đúng khe làm công tắc tác động là xác nhận trả vật lý; không có nút xác nhận trả riêng.** Hai nút trên dock chỉ dùng gọi thẻ.

1. Thẻ đang thuộc một lần cấp hợp lệ; công tắc trước đó đã xác nhận không có thẻ.
2. Nhân viên trượt đúng thẻ vào đúng khe. Công tắc chuyển không có → có thẻ và ổn định sau chống dội; không nhận trả trong chu trình servo đang đẩy/thu cơ cấu.
3. Dock ghi sự kiện `TRA_THE` đúng lần cấp trong RAM và **chặn ngay gọi/dừng lần cấp cũ**. Retry sự kiện giữ cùng ID/nội dung; không tự sinh sự kiện mới mỗi lần đọc input LOW.
4. Bên điều phối cần xử lý dedup **trước** đối chiếu lần cấp hiện tại; sự kiện đã xử lý không bị từ chối chỉ vì thẻ đã được cấp lại.
5. Chỉ sau xác nhận logic hợp lệ mới giải phóng liên kết/cho phép lần cấp mới. Chủ thể ghi nhận, đường gửi sự kiện và ACK qua ESP32/Supabase còn phải chốt ở hợp đồng giao tiếp; chưa có RPC hoặc ACK cloud dock được triển khai. Giữ yêu cầu kết quả `DA_GHI_NHAN`/`TU_CHOI` và retry cùng danh tính trong phiên; `TRA_THE` không expiry trong phiên.
6. Trả thẻ không tự hoàn tất bill; thu ngân vẫn giao món và bấm hoàn tất theo luồng tương ứng.

Chưa có xác nhận thì giữ chặn và sự kiện RAM. Restart mất dedup/lần cấp: không tự khôi phục, đẩy lại hoặc đánh dấu khả dụng chỉ vì công tắc đang LOW. **Có thẻ lúc boot chỉ là trạng thái khe, không phải một lượt trả hợp lệ.** Chặn thẻ liên quan và kiểm tra thủ công; chưa có durable/exactly-once sau restart hoặc recovery engine `DONG_BO_DOCK`.

Công tắc không đọc danh tính; đặt nhầm thẻ vẫn có thể tác động. RFID/NFC, phát hiện sai khe và sạc dock không được chọn. Hai nút gọi cần chặn thao tác khi thẻ chưa cấp/đã thu hồi/đang bị khóa; gọi lúc thẻ đang rung giữ ngữ nghĩa §11, không kéo dài thời lượng. Cách hợp nhất nút gọi cục bộ với thứ tự lệnh từ xa còn cần đặc tả, không bỏ kiểm tra lần cấp.

## 11. RF và thẻ con

Thẻ STM8–nRF24L01+ có mã, motor rung, còi, nút dừng. Thẻ không nhận bill/món/tiền. Đang rung vẫn phải nhận và phản hồi RF.

| Tình huống | Kết quả/hành vi |
|---|---|
| Gọi hợp lệ khi đã dừng | `DA_KICH_HOAT`, rung/còi theo thời gian cấu hình |
| Gọi thêm lúc đang rung | `DANG_RUNG`, không kích hoạt lại/kéo dài |
| Dừng khi đang rung hoặc đã dừng | `DA_DUNG`, bảo đảm xử lý trạng thái dừng |
| Nút dừng/hết thời gian | Dừng rung/còi, chưa thu hồi thẻ |
| Không có kết quả RF xác định | `CHUA_RO_KET_QUA`, không suy ra thẻ không hoạt động |

`GOI_THE`/`DUNG_THE` có thể `TU_CHOI` với lý do `SAI_LAN_CAP`, `LENH_CU`, `HET_HIEU_LUC`, `XUNG_DOT_THU_TU`, `THE_CHUA_CAP`, `THE_DA_THU_HOI`. Phản hồi RF ứng dụng không phải đo motor; không có yêu cầu giám sát motor.

### Nhận diện lần cấp và thứ tự

- Lệnh cấp/gọi/dừng có ID và nhận diện lần cấp; retry giữ cùng ID/nội dung/thứ tự.
- Gọi, dừng, gọi lại chia sẻ `thu_tu_dieu_khien` tăng theo từng lần cấp; gọi lại chủ động là lệnh mới. Dừng được phép khi gọi còn chờ kết quả.
- Lệnh đã xử lý cuối trả kết quả đã lưu, không thực hiện lại; tra cứu này đi trước việc từ chối vì deadline đã qua.
- Deadline chỉ giới hạn bắt đầu `CAP_THE`/`GOI_THE`/`DUNG_THE`, không cắt bỏ thao tác đã bắt đầu. Giá trị timeout/retry/hiệu lực chưa chọn.
- Kết quả muộn chỉ đối chiếu bản ghi lệnh RAM trong phiên, không ghi đè trạng thái thẻ/lệnh mới, nhất là khi thẻ đã sang lần cấp khác; không tạo lịch sử lệnh cloud.

Dùng ID cấp làm `ma_lan_cap` có thể, không bắt buộc UUID. Đã chốt loại cảm biến là công tắc hành trình và cơ cấu hai servo; còn mở model servo, kích thước/góc/thời gian cơ khí, debounce, RF, UART framing và hợp đồng lệnh Supabase. Cấu hình ESP32 UART2 ở §8.3 phụ thuộc module thực tế. Không mặc định việc chọn Supabase cung cấp durable dedup/recovery hoặc mở quyền ghi hosted. Happy path Java–Android/loa không chứng minh dock; phần cứng và firmware dock chưa kiểm chứng.
