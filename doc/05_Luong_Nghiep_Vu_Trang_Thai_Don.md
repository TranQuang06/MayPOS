# Luồng phục vụ và trạng thái đơn

[Chỉ mục](README.md) · [Quyết định](03_Quyet_Dinh_Da_Chot.md) · [Dock tương lai](06_Dock_The_Rung.md)

**Cập nhật thiết kế dock 16/11/2026:** đã chốt đúng **2 thẻ con**, chưa triển khai firmware/tích hợp hoặc kiểm chứng cơ khí/RF. App hiện tại vẫn không dock; các proof thanh toán 10/11 và discovery 11/11 giữ nguyên ngày, không phải thử nghiệm mới. [06 — dock/thẻ rung](06_Dock_The_Rung.md) là nguồn chuẩn sơ đồ chân và mạch.

Cập nhật tài liệu 11/11/2026: chu kỳ xác nhận tiền thủ công cũ giữ riêng ở [§11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Sau cutover SePay User API v1/UART revision 2, **người dùng xác nhận khoản chuyển mới → loa đọc → Java tự thanh toán → bếp nhận đơn**, theo [§19 — kiểm chứng ngày 10/11](../MayPos/doc/05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#19-cutover-sepay-v1-và-chính-sách-id-ngày-10112026). Không có mã đơn/số tiền cho lượt mới, không suy thành bếp xong/Java hoàn tất, không chạy lại hoặc suy mọi tình huống PASS; §16–18 giữ lịch sử.

## 7. Luồng nền và bằng chứng xác nhận thủ công trước tích hợp

1. Thu ngân đăng nhập, chọn món/số lượng; cùng món gộp một dòng, một ghi chú chung. Giỏ nháp trong RAM, có thể hủy/xóa trước thanh toán; chưa có bill cloud.
2. Thu ngân tự đối chiếu tiền và xác nhận. Java đóng băng snapshot tên/giá/số lượng/ghi chú cùng UUID `ma_xac_nhan` **trước** gửi request; khóa thao tác pending.
3. RPC thanh toán kiểm tra quyền/transition/idempotency, lưu `bill`, `chi_tiet_bill` và một `tien_trinh_bep` nguyên tử sau đủ chi tiết. Giữ snapshot giá/tên Java gửi, không bắt lấy lại giá menu; `ma_the` NULL. Không giữ transaction chờ Android/phần cứng.
4. Thành công thì mở giỏ mới ngay; đơn đã thanh toán được theo dõi riêng, **không đợi bếp nhận để tạo đơn mới**. Paid không sửa/hủy, không quay về chưa thanh toán do lỗi mạng.
5. Android đọc projection hạn chế gồm mã đơn/món snapshot/số lượng/ghi chú; sau đọc đủ và full ready-frame mới tự RPC nhận, ghi `tien_trinh_bep.bep_nhan_luc`. Chu kỳ mới xác nhận hành vi cập nhật đơn ở bếp; commit/WebSocket đơn lẻ không phải xác nhận bếp.
6. Nhân viên bếp RPC xong thủ công; ghi `tien_trinh_bep.bep_xong_luc` và trạng thái bill phù hợp cùng transaction, không lùi trạng thái. Java chỉ đọc/hiển thị, không ghi lại timestamp bếp.
7. Thu ngân giao món và RPC hoàn tất sau bếp xong. Cập nhật bill/dấu kết thúc tiến trình nguyên tử, không tự hoàn tất do bếp xong. **Không có gate trả thẻ/nút cấp–gọi–trả giả.**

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

Đây là mô tả giai đoạn, không tạo enum/cột/RPC mới; tên giá trị chính xác theo [migration](../MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql). Nháp hủy không phải trạng thái bill hủy cloud; không có giai đoạn đã gọi khách ở luồng hiện tại.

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

Các trạng thái này thuộc Java/ESP32 RAM, không phải trạng thái cloud mới; NVS chỉ lưu Wi-Fi/token/tài khoản và mốc audio. Mốc audio không xác nhận RPC. Sau commit, ACK `COMMITTED` có thể được gửi lại khi đối chiếu để không giữ ESP32 ở RESERVED; không thu tiền hoặc tạo UUID khác khi ACK bị mất. Kiểm chứng hiện hành và giới hạn tại §19, không lấy §16–18 lịch sử làm proof v1 hoặc coi happy path là đủ ma trận mất mạng/restart/tiền trễ. Sau RPC thành công, nhận bếp/xong/hoàn tất giữ luồng hiện có; dock/RF/thẻ vẫn hoãn, không gate thanh toán.

## Luồng dock/RF/thẻ tương lai

Java chọn vòng trong đúng hai thẻ khả dụng, dock không tự chọn; một thẻ một đơn. Cấp sau thanh toán **và bếp nhận đã lưu**, thành công chỉ sau cảm biến rời khe; ACK truyền thông/cơ cấu chạy không thay cảm biến, rời khe không chứng minh khách cầm. Cấp chưa rõ giữ/chặn thẻ kiểm tra thủ công, không tự cấp lại/thay thẻ. Thu ngân chủ động gọi sau bếp xong; dừng/hết rung không thu hồi. Gate thẻ tương lai không áp dụng app hiện tại.

Trả thẻ: chuyển ổn định **vắng→có** của công tắc đúng khe, gắn đúng thẻ/lần cấp đang ở ngoài và **ngoài chu kỳ servo**, xác nhận trả không cần nút phụ. Công tắc không nhận diện thẻ và không phân biệt đứt dây với vắng thẻ; nhân viên phải đặt đúng khe. Có thẻ lúc boot không tự suy đã trả/khả dụng. Sự kiện trả giữ ID/lần cấp, dedup RAM trước đối chiếu lần cấp và chặn điều khiển cũ; chủ thể/đường ACK logic còn phải chốt trong hợp đồng Supabase, không tuyên bố Java ACK RAM hay cloud commit đã hiện thực. Trả không tự hoàn tất đơn; restart mất RAM phải kiểm tra thủ công.

Phân bổ/lần cấp/lệnh/dedup/thứ tự runtime ở RAM, không durable recovery/exactly-once sau restart. Giữ ID/payload khi retry, gọi lại chủ động dùng ID mới; gọi–dừng–gọi lại chung thứ tự tăng theo lần cấp, dừng được khi gọi chờ. Tra kết quả RAM trước deadline; deadline giới hạn bắt đầu, không hủy đã bắt đầu; kết quả muộn không đè lần mới, `TRA_THE` không expiry trong phiên. Đây là ngữ nghĩa thiết kế, không phải hợp đồng truyền Supabase đã hoàn tất.

ESP32 dock **riêng với ESP32 loa** lấy lệnh nhả thẻ **từ Supabase**, chuyển UART cho STM32F103C8T6 điều khiển. Hướng này thay MQTT/broker/bốn topic, không giữ chúng làm yêu cầu hiện hành. Hợp đồng command Supabase (transport, Auth/RLS, payload, ACK, retry/reconnect) chưa thiết kế/hiện thực; không nhúng `service_role` trên ESP32. Năm bảng/RPC hiện tại không đổi trong lần cập nhật tài liệu; chưa có bảng/RPC lệnh dock, nhưng không cấm thiết kế lưu lệnh Supabase về sau. Nút PA0/PA1 gọi từng thẻ, không xác nhận trả; hợp nhất thứ tự gọi cục bộ với điều khiển từ xa chưa chốt. Chi tiết vật lý tại [06](06_Dock_The_Rung.md).
