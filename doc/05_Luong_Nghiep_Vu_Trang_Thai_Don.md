# Luồng phục vụ và trạng thái đơn

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Dock hiện hành](15_Dac_Ta_Dock_Don_Gian.md)

**Dock chốt lại 19/11/2026:** [15](15_Dac_Ta_Dock_Don_Gian.md) là nguồn chuẩn duy nhất cho hành vi mới, [06](06_Dock_The_Rung.md) giữ điện/chân; [14](14_Dac_Ta_Trien_Khai_Dock_STM32_ESP32_Java.md) toàn bộ là lịch sử. Giữ Cấp servo/Gọi/Dừng, Gọi thủ công Java; ESP32 Supabase↔UART ASCIIv2, STM32↔hai STM8 RFv4 fixed ID1/2 độc lập, không pairing/lease/phiên cloud/global READY. Dock legacy đã hosted apply/provision và thử một thẻ nhưng chưa nghiệm thu; bản15 có source/build/local proof tại15 §11, chưa hosted apply/nạp. Không dùng proof tiền/bếp hoặc legacy để nghiệm thu bản mới.

Cập nhật tài liệu 11/11/2026: chu kỳ xác nhận tiền thủ công cũ giữ riêng ở [§11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Sau cutover SePay User API v1/UART revision 2, **người dùng xác nhận khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn**, theo [§19 — kiểm chứng ngày 10/11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026). Không có mã đơn/số tiền cho lượt mới, không suy thành bếp xong/Java hoàn tất, không chạy lại hoặc suy mọi tình huống PASS; §16–18 giữ lịch sử.

## 7. Luồng nền và bằng chứng xác nhận thủ công trước tích hợp dock

1. Thu ngân đăng nhập, chọn món/số lượng; cùng món gộp một dòng, một ghi chú chung. Giỏ nháp trong RAM, có thể hủy/xóa trước thanh toán; chưa có bill cloud.
2. Thu ngân tự đối chiếu tiền và xác nhận. Java đóng băng snapshot tên/giá/số lượng/ghi chú cùng UUID `ma_xac_nhan` **trước** gửi request; khóa thao tác pending.
3. RPC thanh toán kiểm tra quyền/transition/idempotency, lưu `bill`, `chi_tiet_bill` và một `tien_trinh_bep` nguyên tử sau đủ chi tiết. Giữ snapshot giá/tên Java gửi, không bắt lấy lại giá menu; `ma_the` NULL. Không giữ transaction chờ Android/phần cứng.
4. Thành công thì mở giỏ mới ngay; đơn đã thanh toán được theo dõi riêng, **không đợi bếp nhận để tạo đơn mới**. Paid không sửa/hủy, không quay về chưa thanh toán do lỗi mạng.
5. Android đọc projection hạn chế gồm mã đơn/món snapshot/số lượng/ghi chú; sau đọc đủ và full ready-frame mới tự RPC nhận, ghi `tien_trinh_bep.bep_nhan_luc`. Chu kỳ mới xác nhận hành vi cập nhật đơn ở bếp; commit/WebSocket đơn lẻ không phải xác nhận bếp.
6. Nhân viên bếp RPC xong thủ công; ghi `tien_trinh_bep.bep_xong_luc` và trạng thái bill phù hợp cùng transaction, không lùi trạng thái. Java chỉ đọc/hiển thị, không ghi lại timestamp bếp.
7. Thu ngân giao món và RPC hoàn tất sau bếp xong. Cập nhật bill/dấu kết thúc tiến trình nguyên tử, không tự hoàn tất do bếp xong/trả thẻ. **Không gate trả thẻ**, kể cả đích dock15; thao tác Cấp/Gọi/Dừng thực nằm riêng ở mục dock dưới, không nút giả trong luồng tiền.

### Kết quả chưa rõ và cập nhật trực tiếp

- Request chưa rõ đã commit: giữ nguyên UUID/snapshot, đối chiếu hoặc retry cùng danh tính; không tạo UUID mới hoặc thanh toán thêm. Không fake commit/bán offline.
- REST và Realtime là hai trạng thái riêng. Báo kết nối trực tiếp thất bại không tự chứng minh REST thất bại; người dùng đã tạo đơn được trong khi Realtime báo lỗi.
- Postgres Changes chỉ `tien_trinh_bep` INSERT/UPDATE kể cả kết thúc; không active-only subscription. Snapshot mở/reconnect thay UI theo dữ liệu có thẩm quyền, không queue/replay/exactly-once. Happy path UI đã có bằng chứng; packet riêng/reconnect/gỡ đơn ended vẫn chưa được quan sát riêng.

## 8. Các giai đoạn UI/nghiệp vụ hiện có

| Giai đoạn | Điều kiện |
|---|---|
| Nháp/chờ thanh toán | Chỉ giỏ RAM, hủy ở UI |
| Chờ bếp nhận | Thanh toán lưu thành công, nhận bếp chưa có |
| Bếp đã nhận | RPC nhận đã lưu, chưa xong |
| Bếp xong/chờ giao món | RPC xong đã lưu, thu ngân chưa hoàn tất |
| Hoàn tất | Bếp xong + thu ngân RPC hoàn tất |

Đây là giai đoạn nghiệp vụ, không tạo enum/cột/RPC nghiệp vụ mới; tên giá trị theo [migration](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql). Nháp hủy không là bill hủy cloud. Lệnh Gọi dock15 là thao tác riêng, không thêm trạng thái bill “đã gọi khách” hoặc thay luồng tiền/bếp.

### Thông báo Java POS và Android bếp — phạm vi chốt 26/11/2026

- Android chỉ nhận sự kiện khi Activity đang hiển thị (STARTED); không service
  nền, push hoặc tự nhận đơn khi app xuống nền. Đơn mới đã đọc đủ dữ liệu được
  gửi notification hệ thống, không popup phía trên board, không đợi RPC tự
  nhận thành công. Android13+ cần quyền thông báo; channel/âm/rung/banner do OS
  và người dùng quyết định. Thông báo đã gửi có thể còn trong ngăn thông báo.
- Java khi process còn chạy gửi mọi thông báo mới tới hệ thống, kể cả khi đang
  focus và thông báo nhẹ/không chuông; không dùng độ nghiêm trọng hoặc cờ âm
  thanh để chặn hiển thị. Bếp nhận/xong/trả thẻ và các sự cố giữ cùng định danh
  chống lặp; không nhắc định kỳ hoặc tự chuyển màn hình/giành focus.
- Thanh toán chỉ báo thành công sau receipt RPC. Khoản thiếu/dư và kết quả
  pending/unknown/mất phiên cần phản hồi rõ, không suy thành công từ tiếng loa,
  không thu lại hoặc bỏ UUID/snapshot/giao dịch để thoát cảnh báo.
- Cảnh báo nhận/xong chưa rõ, lỗi đọc dữ liệu/đăng nhập, mất cập nhật trực tiếp
  kéo dài và lỗi thiết bị/lệnh dock theo phạm vi bị ảnh hưởng; không báo lặp
  theo mỗi poll/retry hoặc khóa thẻ1 vì thẻ2 vắng. REST và Realtime tách riêng.
- Chống lặp theo định danh đơn/mốc nghiệp vụ, giao dịch và UUID lệnh trong
  phiên RAM. Snapshot đầu báo gộp việc còn chờ, không gọi từng đơn cũ là mới;
  nối lại chỉ báo các việc chưa báo còn cần xử lý. Không hứa chống lặp qua
  restart hoặc phát lại đầy đủ sự kiện xảy ra khi ứng dụng không theo dõi.
- Thông báo không thay quyền/transition/RPC; bếp xong không tự Gọi thẻ, trả
  thẻ không tự hoàn tất, CAP DONE không chứng minh khách đã lấy. Không thêm
  deadline chờ lấy thẻ hoặc ngưỡng nhắc quá hạn cho bếp/giao món/trả thẻ.


### Bằng chứng người dùng/ảnh

Ảnh lịch sử trước chu kỳ/sửa lỗi: `DH20261015-0002`, 05:00 15/10/2026, 7 × Mì tôm/70.000đ, không ghi chú; Java chờ bếp nhận, nhận/xong chưa có, Hoàn tất khóa, sidebar Realtime lỗi. HTTP401 Bearer upgrade sau đó đã sửa và hosted authenticated join/snapshot signal PASS. Chu kỳ mới do người dùng xác nhận đã tới Java “Đã giao món, hoàn tất”; không cung cấp order ID nên không gán vào ảnh cũ. Còn reconnect/offline/rotation/retry trùng và Android gỡ đơn kết thúc cần quan sát riêng.

## Hai phương thức hiện hành — happy path chuyển khoản v1 đã được người dùng xác nhận

Chi tiết khối loa tại [08](08_Loa_Chuyen_Khoan.md), wire protocol tại [07 §12.5](07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1). Thiết kế giữ schema/RPC thanh toán và Android hiện hành; lựa chọn phương thức, phiên ghép tiền và các trạng thái dưới đây thuộc Java, **không có cột database mới**. Chỉ một bill chờ thanh toán tại một thời điểm.

Điều phối phiên ở [PaymentCoordinator.java](../MayPos/java-pos/src/main/java/vn/pos/ui/PaymentCoordinator.java), UART ở [SpeakerService.java](../MayPos/java-pos/src/main/java/vn/pos/serial/SpeakerService.java) và [SpeakerProtocol.java](../MayPos/java-pos/src/main/java/vn/pos/serial/SpeakerProtocol.java); firmware [ESP32_LoaThongBao](../ESP32_LoaThongBao/). Không chép lại wire protocol tại đây.

### Chọn phương thức và mở phiên

1. Java cho chọn `TIEN_MAT` hoặc `CHUYEN_KHOAN`. Khi đưa bill vào chờ thanh toán, khóa snapshot món/giá/số lượng/ghi chú, tổng tiền và UUID `ma_xac_nhan`; không đổi tổng trong phiên.
2. **Tiền mặt:** giữ nút xác nhận đã nhận tiền của thu ngân; chỉ thao tác này mới gọi luồng RPC thanh toán hiện có. ESP32 không xác nhận thay thu ngân.
3. **Chuyển khoản:** không nút xác nhận tiền. ESP32 lấy baseline latest1 SePay v1 và đối chiếu đúng `account_number` trước `WAIT_READY`; empty → `API_ACCOUNT_UNVERIFIED`, không yêu cầu chuyển tiền để vượt chặn. Chỉ ID số lớn hơn baseline trong đúng phiên được xét. Giờ ngân hàng chỉ audit/hiển thị, không là gate `>= opened_at`: người dùng đã chọn chính sách ID sau khi quan sát giờ ngân hàng 22:05:00 nhưng phiên mở 22:05:15. Baseline lỗi/không đủ dữ liệu thì không auto.
4. ESP32 lấy giao dịch v1, phát “Đã nhận … đồng” và gửi wire UART revision 2. Java kiểm tra phiên/account/ID chống trùng/chiều tiền/số tiền rồi tự RPC; không chặn ID hợp lệ chỉ vì giờ ngân hàng làm tròn. Audio lỗi không chặn event/RPC. Clock vẫn cần cho TLS/mốc phiên và nhận diện restart, không dùng để suy thứ tự tiền.

### Ghép tiền và giới hạn đã chấp nhận

- Một **giao dịch tiền vào mới duy nhất có số tiền `>=` tổng bill** mới đủ điều kiện thanh toán. Tiền nhỏ hơn tổng không tạo bill; không cộng dồn các khoản nhỏ. Bill vẫn chờ; khoản đủ lớn tiếp theo phải tự đáp ứng toàn bộ tổng tiền.
- Không yêu cầu mã bill trong nội dung chuyển khoản. Session ID chỉ là nhận diện phiên nội bộ, không phải mã đối chiếu khách nhập. Người dùng **đã chấp nhận rủi ro tiền của người khác đủ lớn bị ghép nhầm** vào bill đang chờ; không mô tả là đối soát chính xác người gửi.
- Người dùng chấp nhận thêm rủi ro: giao dịch ngân hàng thực tế cũ nhưng mới được SePay đồng bộ thành ID sau baseline có thể bị ghép vào bill chờ. Không đồng nhất “ID mới” với “tiền vừa chuyển”; không có cơ chế đối soát người gửi hoặc hứa chống nhầm tuyệt đối.
- Transaction ID SePay là căn cứ chống dùng lại, không dedup bằng `transaction_date`. Dành riêng transaction đủ tiền cho đúng UUID/snapshot trước khi gọi RPC; event lặp không tạo lần thanh toán mới. Tiền dư không dành cho bill sau, không tự hoàn tiền.

### Các trạng thái phiên Java và kết quả chưa rõ

| Giai đoạn phiên Java | Hành vi bắt buộc |
|---|---|
| Nháp/chọn phương thức | Chưa nhận tiền/chưa có RPC; có thể sửa giỏ trước khi khóa phiên |
| Đang mở phiên chuyển khoản | Snapshot/UUID đã khóa; chưa báo sẵn sàng khi chưa có baseline và mốc thời gian tin cậy |
| Chờ tiền | Một bill chờ; không sửa snapshot/tổng, chỉ xem xét event hợp lệ trong đúng phiên |
| Đã nhận tiền nhưng chưa đủ | Tiếp tục chờ một giao dịch mới tự đủ tổng; không cộng dồn, không tự gọi RPC, không tự hủy/chuyển tiền mặt sau khi đã nhận tiền |
| Đã nhận một giao dịch đủ tiền | Dành riêng transaction ID và tự gọi RPC với UUID/snapshot đã khóa; khóa hủy/chuyển phương thức |
| RPC pending/unknown | Giữ UUID/snapshot và transaction đã dành riêng; đối chiếu/retry **cùng danh tính**, không nhận bill mới, không gán khoản khác để trả lại lần nữa, không chuyển tiền mặt/hủy |
| RPC thành công | Theo dõi đơn đã thanh toán và cho tạo đơn mới như luồng hiện có; transaction không được dùng lại, tiền dư không chuyển sang bill mới |
| Đóng phiên trước nhận tiền | Chỉ hủy/chuyển tiền mặt khi chưa nhận tiền và nhận `WAIT_CLOSED` với `received_state=NONE`; heartbeat IDLE không thay xác nhận đóng. Đóng chưa rõ giữ khóa, không mở phiên/bill khác |
| Restart mất phiên | Chặn tự gán giao dịch; kiểm tra thủ công ngoài luồng auto, không tự tái tạo phiên từ bản ghi SePay mới nhất |

Hủy/chuyển tiền mặt không phải cách thoát RPC pending/unknown hoặc khoản đã nhận. Giao dịch đã biết thuộc phiên cũ/đến sau đóng không được replay cho bill khác; đóng chưa rõ phải đối chiếu trước chuyển trạng thái. Không hứa nhận diện tuyệt đối khoản ngân hàng cũ mới được SePay đồng bộ thành ID sau baseline: đó là rủi ro đã chấp nhận ở trên. Mất Wi-Fi/UART giữ bill và nhận diện phiên; reconnect đọc bù `since_id` inclusive, limit64, baseline phiên cố định, không chỉ latest1. Chạm giới hạn/tràn body hoặc hàng đợi event phải chặn auto, không bỏ tiền âm thầm. Nhiều ứng viên xét ID số tăng dần, không theo bank date/chuỗi ID. Mất thông tin phiên/mốc an toàn thì dừng tự gán, kiểm tra thủ công.

Các trạng thái trên thuộc phiên thanh toán Java/ESP32 loa RAM, không phải phiên dock hoặc trạng thái cloud mới; NVS loa chỉ lưu Wi-Fi/token/tài khoản và mốc audio. Mốc audio không xác nhận RPC. Sau commit, ACK `COMMITTED` có thể gửi lại khi đối chiếu để không giữ loa RESERVED; không thu tiền/tạo UUID khác vì mất ACK. Proof và giới hạn tại §19, không lấy §16–18 lịch sử làm proof v1 hoặc coi happy path đủ ma trận lỗi. Sau RPC thành công, nhận bếp/xong/hoàn tất giữ nguyên; dock không gate thanh toán hoặc nhập đơn mới.

## Luồng dock/RF/thẻ hiện hành — source theo15, chưa nghiệm thu phần cứng

Hợp đồng chi tiết tại15; `dock_state`/`dock_commands`/epoch sequence/chín RPC legacy đã apply/provision, user đã thử một thẻ nhưng chưa nghiệm thu. Bản đơn giản có source/build/local proof tại15 §11, chưa hosted apply/nạp; dùng đúng `dock_cards_simple`, `dock_commands_simple` và bốn RPC typed `rpc_dock_simple_submit`, `rpc_dock_simple_fetch`, `rpc_dock_simple_report`, `rpc_dock_simple_confirm_card` với chữ ký tại15 §8.2. Giữ toàn bộ dữ liệu legacy/nghiệp vụ, không replay lệnh cũ hoặc sửa migration đã apply; retire quyền/caller dock cũ khi cutover đúng15 §8.4, không shim/fallback.

### Cấp theo đơn

Nhân viên bấm Cấp cho bill paid, chưa kết thúc và bếp đã nhận. Java chọn vòng1→2 trong các khe đủ điều kiện, dùng snapshot khe đích≤5giây: PRESENT, servo hiệu chuẩn/IDLE, RF UP/alarmOFF, không mapping/CAP chưa rõ. Server kiểm lại và reserve bill/card nguyên tử; thiếu thẻ2 không chặn thẻ1. Thanh toán vẫn `ma_the=NULL`, không chờ phần cứng trong transaction hoặc chặn giỏ mới.

STM32 kiểm lại sensor30ms/RF mới≤3giây/calibration/không servo khác chạy; không BIND. Một chu kỳ PUSH→HOLD→RETRACT→SETTLE rồi PWM OFF và CAP DONE: chỉ xong chu kỳ điều khiển, không phải khách đã lấy. Chưa lấy thì Chờ lấy thẻ không deadline/lỗi hoặc đẩy lại. PB10/PB11 chỉ hở khi người dùng rút thực tế; cạnh30ms sau CAP mới tạo proof UUID picked_up_cap_id. Chưa hiệu chuẩn chỉ cấm CAP khe đó; SENT/kết quả thực thi chưa rõ vẫn giữ mapping/needs_check riêng khe.

### Gọi/Dừng thủ công và thử riêng từng thẻ

Java Gọi nghiệp vụ do nhân viên bấm sau bếp xong và đúng thẻ gắn đơn; không tự gọi theo Realtime/snapshot/reconnect. Dừng theo ID không cần bếp xong. Panel có Thử gọi1/2 billNULL chỉ khi thẻ đó không gắn đơn; Dừng theo ID vẫn được khi có đơn. CALL/STOP thử không cần snapshot/RF UP, phải đi tới thao tác và báo kết quả/chưa rõ, không khóa toàn dock; không Cấp thử vô điều kiện hoặc tạo bill/thu tiền để thử Gọi.

STM32 tự STATUS hai STM8 ID1/2 khi cấp nguồn, không pairing/giữ PD4 đăng ký/start–prepare–activate/lease/epoch/allocation/global READY. PA0/PA1 local gọi đúng ID độc lập cloud/OUT, nhấn giữ không lặp. Sequence riêng thẻ tự đồng bộ STATUS, STOP ưu tiên và chặn CALL cũ. STM8 giữ200ms ON/200ms OFF, hard cap30s, CALL đang rung không gia hạn; PD4/STOP/reset tắt tải, giữ PD4 chặn CALL, nhả ổn định20ms. Không RF reply là UNKNOWN, không khẳng định đã dừng/chưa chạy; không dùng RFv3/v2 fallback.

### Trả và đối chiếu ngoại lệ

Đặt thẻ vào khe luôn STOP đúng ID, không cần CAP/bill, kể cả boot PRESENT. Trả theo đơn chỉ khi đã rút sau CAP rồi đặt lại; STOP ngay khi đặt, hoãn báo trả tới cuối chu kỳ nếu đang chạy. STAT lặp UUID CAP đã trả, cloud chỉ clear mapping/proof khi khớp CAP hiện tại; stale/duplicate không free lần mới. Không RETURN_ACK, không free từ LOW boot/hết rung/DONE. Công tắc không nhận diện đúng thẻ hoặc đứt dây; nhân viên đặt đúng khe. Trả không tự hoàn tất đơn; hoàn tất không bắt trả.

ESP restart report SENT own dock là UNKNOWN trước fetch, không gửi lại UART; STM reset tải/PWM OFF/tự STATUS/STAT, không replay RAM đã mất. Mất mạng không chặn nút local/PD4; không làm mới last_seen từ STAT cũ. CAP SENT/chưa rõ chỉ needs_check khe liên quan, CALL/STOP unknown không khóa dock/free thẻ. Nếu mất cạnh trả do reset, “Xác nhận đã kiểm tra khe” theo15 §5.4/§8.2 là ngoại lệ CAS đúng CAP sau người vận hành thực sự kiểm thẻ về/PRESENT/tảiOFF/servoIDLE; không tự xác nhận, không bắt buộc mỗi boot.

### Truyền lệnh và bảo vệ dữ liệu

Java→Supabase→ESP32 dock riêng loa→UART ASCIIv2→STM32→RFv4 STM8; kết quả đi ngược, không MQTT hoặc USB Java–dock. ESP32 chỉ polling/chuyển UUID/order/card/op/report; STM8 không biết bill/cloud/khe. UUID/payload giữ khi retry, CRC/ACK/receipt/timeouts hữu hạn, không hứa exactly-once qua reset; không chạy lại servo để đối chiếu. Auth/RLS/HTTPS giữ nguyên, không service_role/direct write. Hai bảng/bốn RPC simple không sửa tiền/Android/TFT/loa/discovery; apply/provision/nạp/mở COM/ghi đơn thử cần quyền riêng, không được cấp bởi lượt sửa docs.
