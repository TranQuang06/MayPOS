# 03. Nghiệp vụ và giao diện Java/Android — giai đoạn chưa có dock

[Chỉ mục](README.md) · [API/database](04_Du_Lieu_Va_Giao_Tiep.md).

## 1. Phạm vi chạy hiện tại

Một POS Java và một Android bếp online qua Supabase là phạm vi hiện tại. **Người dùng đã xác nhận một chu kỳ UI bình thường thành công:** Java “Xác nhận nhận tiền” → app bếp tự động cập nhật đơn → bếp “Làm xong” → Java “Đã giao món, hoàn tất”. Happy path POS–bếp–POS cơ bản đã được chấp nhận, không phải trợ lý chạy lại; không có mã đơn cho chu kỳ này. Xem [file05 §11](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không suy thành mọi transition/raw event/reconnect PASS hoặc đã quan sát phiếu biến mất khỏi Android sau complete.

Phần thiết bị tương lai giữ ranh giới không lưu database theo [file 07](07_Dinh_Huong_Supabase_ServerPos.md); không áp điều kiện thu hồi thẻ vào RPC hiện tại.

Hai phương thức đã có mã Java/ESP32; cutover 10/11 theo yêu cầu người dùng sang **SePay User API v1/account_number, UART revision 2**. Happy path tiền thủ công giữ giá trị riêng, không chứng minh auto. Nguồn: [luồng root](../../doc/05_Luong_Nghiep_Vu_Trang_Thai_Don.md), [loa](../../doc/08_Loa_Chuyen_Khoan.md), [UART loa](../../doc/07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1). Nhật ký §19 giữ kết quả mới, §16–18 giữ lịch sử.

Từ 19/10/2026 bổ sung màn hình khách UART/TFT theo [file09](09_UART_TFT.md): DRAFT/PENDING/UNKNOWN/PAID được phản chiếu, bill đã trả giữ đến Đơn mới; không để sự kiện bếp hoặc xem lịch sử ghi đè bill khách hiện tại. Không chờ ACK để thanh toán/đơn mới/hoàn tất.

## 2. Màn hình POS

- Đăng nhập tài khoản kỹ thuật POS bằng Supabase Auth. UI đăng nhập lỗi rõ, không dùng service_role để bỏ qua quyền.
- Menu ô ảnh/tên/giá, nhóm theo danh mục, cùng món gộp lượng; tăng/giảm/xóa, một ghi chú chung, tổng tạm Java. Không ghi chú dòng/voucher/giảm giá.
- Nháp trong RAM; trước mở phiên/nhận tiền, hủy chỉ bỏ nháp, không gửi cloud/bếp. Không có RPC lưu/hủy draft lúc này; thiết kế phiên chuyển khoản phải tuân thủ điều kiện đóng rõ ở §2.1.
- Luồng hiện có xác nhận thanh toán khi API/token đủ dùng; Java sinh UUID, đóng băng snapshot khi chờ và khóa nhấn lặp. Thiết kế mới giữ cơ chế này nhưng tách tác nhân gọi RPC theo phương thức ở §2.1.
- Supabase trả tổng từ snapshot đã lưu, mã đơn và nhãn thẻ NULL; UI khóa nội dung đã thanh toán, cho Đơn mới ngay sau kết quả thanh toán rõ. Không chờ dock/bếp nhận để bắt đầu nhập bill tiếp.
- Danh sách phục vụ riêng: mã/giờ/món/lượng/note, chờ bếp nhận/đã nhận/đã xong. Xong đưa lên đầu/nổi bật, không gián đoạn draft hiện tại.
- Nút Hoàn tất chỉ sau bếp xong; thu ngân giao món rồi bấm. Không gọi khách tự động, không fake trạng thái đã trả thẻ. RPC chỉ kiểm tra trạng thái đơn phù hợp, không sensor.
- Không hiện nút Gọi/Dừng/Cấp, số thẻ khả dụng hoặc broker/COM giả trong giai đoạn này. Cấu hình cổng loa thật và chuyển khoản tự động là thiết kế đã duyệt ở §2.1–2.2, không mở lại dock/RF/thẻ.

Mất RPC response: giữ UUID/payload, đọc hoặc gửi lại cùng UUID; không báo thành công từ timeout, không tạo đơn mới. Cùng UUID khác payload bị từ chối. Các request mạng async; UI cập nhật đúng mã đơn/UUID, không overwrite draft mới.

Ảnh người dùng trước sửa: IntelliJ `Launcher.java`, POS `thungan@gmail.com`, `DH20261015-0002`, 7 × Mì tôm/70.000đ, không ghi chú; Chờ bếp nhận, nhận/xong Chưa có và Hoàn tất khóa là đúng trạng thái tại thời điểm đó. Sidebar lỗi Realtime là trước fix HTTP401; hosted authenticated join/snapshot signal sau sửa PASS. Ảnh `DH20261015-0003` chứng minh bill đã thanh toán. Các ảnh/giới hạn receive/done/complete UI cũ là lịch sử, đã có thêm chu kỳ người dùng xác nhận ở §11 nhưng không biết mã đơn của chu kỳ mới.

### 2.1. Hai phương thức và trạng thái phiên Java — hợp đồng đã hiện thực trong mã

- Cho chọn `TIEN_MAT` hoặc `CHUYEN_KHOAN`. **Tiền mặt giữ nút “Xác nhận nhận tiền”**, không phụ thuộc kết nối loa. **Chuyển khoản không có nút xác nhận tiền thủ công hoặc override tương đương**; Java chỉ tự gọi RPC hiện có sau khi xét một giao dịch hợp lệ.
- Chỉ một bill chờ trên POS. Trước mở phiên, khóa snapshot món/giá/số lượng/ghi chú, tổng và UUID `ma_xac_nhan`. Phương thức, session và transaction ID chống lặp nằm trong RAM client, không là cột/trạng thái cloud mới.
- Một giao dịch tiền vào mới, đúng tài khoản, thuộc đúng phiên và có số tiền `>=` toàn bộ tổng bill mới đủ; không cộng dồn khoản nhỏ, không dùng tiền dư cho bill sau, không tự hoàn. Không yêu cầu mã bill trong nội dung chuyển khoản; session/transaction ID chỉ nội bộ. Người dùng đã chấp nhận rủi ro tiền của người khác đủ lớn bị ghép nhầm.

| Trạng thái UI thiết kế | Hiển thị và quyền thao tác |
|---|---|
| Nháp/chọn phương thức | Chưa khóa phiên; được sửa giỏ/chọn phương thức |
| Đang mở phiên | Khóa snapshot/UUID; chưa báo khách sẵn sàng chuyển tiền. Chỉ chuyển sang chờ sau baseline SePay thành công và mốc mở tin cậy do hai bên thống nhất; loại giao dịch cũ/cùng giây không phân biệt được theo nguồn chuẩn 08 |
| Đang chờ chuyển khoản | Hiện tổng cố định, trạng thái UART/Wi-Fi/API; không sửa giỏ. Hủy/đổi phương thức phải yêu cầu đóng phiên và chờ kết quả rõ, không chỉ bỏ nháp cục bộ |
| Đã nhận nhưng chưa đủ | Hiện số tiền thực nhận và “Chưa đủ”; vẫn chờ một giao dịch mới tự đủ toàn bộ tổng, không hiển thị tổng cộng dồn như số tiền đã thanh toán. Khóa hủy/đổi tiền mặt/Đơn mới/thoát |
| Đã dành riêng giao dịch (`RESERVED`) | Java dành riêng transaction cho UUID/snapshot **trước** gửi RPC; khóa hủy/đổi phương thức/Đơn mới/thoát, không chọn giao dịch khác trả cùng bill |
| RPC pending/kết quả chưa rõ (`UNKNOWN`) | Giữ UUID/snapshot/transaction đã dành riêng; chỉ đối chiếu/retry cùng danh tính. Không mở bill mới, hủy, chuyển tiền mặt hoặc yêu cầu khách chuyển lại; không báo thành công từ tiếng loa/ACK/timeout |
| RPC thành công | Mới báo đã thanh toán, đánh dấu transaction đã dùng và đóng phiên; cho Đơn mới ngay, bếp nhận sau commit như hiện có |
| Đang đóng/đóng chưa rõ | Giữ khóa và phiên; chỉ hủy/đổi phương thức/thoát sau kết quả đóng rõ xác định chưa nhận tiền và đã xử lý sự kiện trước kết quả. Nếu đã nhận kể cả chưa đủ, quay về trạng thái tương ứng, không cho hủy/đổi tiền mặt |
| Mất phiên do Java/ESP32 restart | Chặn auto cho phiên cũ, yêu cầu kiểm tra thủ công ngoài luồng auto; không có nút xác nhận chuyển khoản thay thế, không tự ghép bản ghi mới nhất vào giỏ mới |

Nút Thoát ứng dụng, đóng Windows và thao tác đổi module/đăng xuất làm mất phiên không được là đường vòng bỏ khóa. Khi đang mở/chờ mà chưa nhận tiền, muốn rời phiên phải đóng rõ; khi có tiền, reserved hoặc unknown thì giữ phiên và chặn thao tác làm mất nó. Mất Wi-Fi/API/UART giữ bill chờ, báo lỗi; reconnect khi cả hai còn phiên phải đối chiếu và đọc bù mọi giao dịch đúng cửa sổ phiên, không chỉ giao dịch mới nhất. Không đủ mốc/phiên để đối chiếu thì dừng auto. Tiền đến muộn sau đóng không tự áp cho bill khác. Không hứa phục hồi durable hoặc exactly-once qua restart.

### 2.2. Cấu hình loa và Wi-Fi — hợp đồng đã hiện thực trong mã

PosWindow tự tìm cả TFT/loa và hiển thị role/UID/COM thật, không combobox chọn COM/nút kết nối thủ công hoặc chế độ SpeakerOnly. Discovery xác minh nonce/type/UID/wire trước nghiệp vụ; mỗi cổng một owner, phiên loa pin UID rồi vẫn kiểm boot/session/SYNC. Form login/workspace chỉ nhập SSID/password, User API v1 token/account_number chuỗi chữ số giữ số0 đầu; gửi tới loa đã nhận dạng + STATUS hợp lệ, xóa secret sau gửi, ESP32 lưu NVS. Không TFT/QR trong khối loa; TFT F103 v3 là role riêng tự bật. Nút Tìm lại không ngắt lease đang hoạt động; firmware cũ cần nạp mới, không fallback chọn COM.

Wi-Fi và SePay User API v1 token/account_number được provisioning qua UART revision 2, ESP32 lưu NVS. Cấu hình v2 cũ không tự biến thành số tài khoản; phải nhập lại chủ động. Không phản hồi/log/commit secret, không gửi JWT/mật khẩu Supabase ra UART hoặc token ngân hàng sang cloud/bếp. Auth Java RAM-only; session/snapshot/ID/ACK ở RAM, mốc audio không là mốc thanh toán.

Loa chỉ báo “Đã nhận … đồng”, không chứng minh bill commit; audio lỗi không chặn event về Java. PaymentCoordinator giữ khóa phiên/reserved/unknown, protocol/transport theo [07 §12.5](../../doc/07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1)/[08](../../doc/08_Loa_Chuyen_Khoan.md). Kết quả build/source/nhịp poll không thay giao dịch thật hoặc cloud commit.


## 3. Android bếp

Kotlin/Jetpack Compose, ViewModel/coroutines/StateFlow; tài khoản kỹ thuật kitchen, không DB local/Room. Đọc rpc_doc_don_bep projection mã đơn, tên món, lượng/note, mốc tiến trình; không giá/tổng/raw Bill.

Ứng dụng hiện có tại [Android bếp](../android-kitchen/README.md). Hợp đồng bố cục tiếp tục ở §9: dưới 840dp dùng tab Đang làm/Chờ giao; từ 840dp dùng hai làn, nhưng `fontScale > 1.3` quay về tab. Mỗi làn là lưới lazy adaptive, phiếu tối thiểu 320dp hoặc 400dp khi chữ lớn, không ép vượt bề rộng màn hình nhỏ. `KitchenApp` nối state/callback; `KitchenTheme` và renderer stateless `KitchenScreen` nhận hợp đồng thị giác §8–9. `KitchenViewModel` vẫn quản lý trạng thái/phiên/pending và xác nhận frame sẵn sàng, repository gọi API. Nhận tự động chỉ sau full projection được dựng sẵn; làm xong cần hộp xác nhận và khóa thao tác theo đơn khi pending. Refresh REST thủ công tách khỏi trạng thái live; không hiển thị “đang kết nối” giả là realtime thành công. Các quy tắc thiết kế không tự là bằng chứng APK mới đã build/cài/chạy.

Ở foreground, app khởi tạo subscription `public.tien_trinh_bep` và đọc full snapshot active qua `rpc_doc_don_bep`; lần đọc HTTP đầu **không bị chặn nếu WSS đang kết nối hoặc lỗi**. Chỉ báo Trực tiếp sau khi join được chấp nhận; mỗi join/rejoin thành công yêu cầu đọc snapshot mới. Sau snapshot hợp lệ được đưa lên board và Compose hoàn tất một frame, app tự gọi `rpc_bep_nhan_don` cho **mọi đơn đang chờ trong snapshot**, không đợi nhân viên cuộn tới từng phiếu. Đây là xác nhận app đã nhận dữ liệu, không phải nhân viên bắt đầu chế biến. Không có nút Nhận thủ công; request chỉ mã đơn + JWT, retry cùng đơn giữ mốc cũ.

Nhân viên bấm Làm xong; chỉ bật sau mốc nhận đã lưu. Khóa nút đang chờ, thành công hiển thị Đã xong, không cho sửa/mở lại/tạm dừng đơn. RPC xong cập nhật mốc và Bill nguyên tử. Khi POS hoàn tất, UPDATE ket_thuc_luc hoặc snapshot loại khỏi active list; không lọc subscription chỉ row active làm mất end event.

Không nút điều khiển POS/dock, tiền, menu admin hoặc thông báo giả như thẻ đang rung. SDK supabase-kt cộng đồng, version chọn tương thích khi dựng app.

## 4. Menu và phiên quản trị

Quản trị mở bằng **re-auth tài khoản Supabase admin**; password admin thay key ứng dụng mơ hồ trước đó trong phương án triển khai được người dùng giao quyền lựa chọn. Không master key hardcode hay service key.

Phiên rõ trạng thái, không nhập lại mỗi thao tác. rpc_luu_danh_muc/rpc_luu_mon yêu cầu admin; pos/kitchen không được ghi dù biết endpoint. Thoát admin sign out admin và quay về POS session hợp lệ hoặc yêu cầu đăng nhập lại POS, không xóa draft. Mở app mới không tự admin; giữ access/refresh token trong bộ nhớ, không lưu password.

Mon có mã/danh mục/tên/giá/ảnh/hien; thêm/sửa/ẩn-hiện, không xóa lịch sử. Ảnh chọn được copy thư mục app quản lý; tham chiếu ảnh text, chưa cần Storage. Android bếp không dùng ảnh. Giá bill giữ snapshot Java; không so/tải lại giá menu lúc thanh toán.

## 5. Trạng thái hiện tại

| Trạng thái | Nơi/điều kiện |
|---|---|
| CHO_THANH_TOAN | Draft UI; schema có giá trị nhưng chưa có RPC lưu draft |
| DA_HUY | Hủy draft UI; chưa có RPC ghi hủy cloud |
| DA_THANH_TOAN | RPC thanh toán commit snapshot+tiến trình |
| BEP_DA_XONG | Kitchen RPC xong commit mốc+Bill |
| HOAN_TAT | POS thủ công hoàn tất commit Bill+ket_thuc_luc |

Mốc bếp nhận không cần status Bill mới. Database không DA_GOI_KHACH, mốc cấp/gọi/trả hoặc bảng điều khiển. Sau tích hợp thật, thông tin thẻ RAM nằm ngoài các status này.

## 6. Lịch sử và kiểm soát UI

POS lọc **ngày tạo đơn theo Asia/Ho_Chi_Minh**, tìm mã, mở chi tiết đã lưu/join mốc bếp, không sửa hoặc tổng doanh thu/dashboard. REST query dùng khoảng timestamptz UTC tương ứng ngày Việt Nam, order/pagination ổn định; giao diện giới hạn trang không đọc toàn bộ lịch sử.

UI khóa thao tác sai state/đang chờ; backend vẫn Auth/RLS/validation/idempotency, UI không là security boundary. Lỗi HTTP/Auth không được công bố là commit thành công: hiển thị lỗi, đọc lại hoặc yêu cầu đăng nhập lại khi cần. Mất Realtime nhưng REST còn vẫn cho Refresh và RPC hợp lệ; không lấy live badge làm bằng chứng API chết hoặc thêm queue offline. “Chờ giao” chỉ là bếp đã làm xong, không đồng nghĩa thu ngân đã hoàn tất.

Java restart đọc lại đơn/bếp đã commit; draft/UUID đang RAM có thể mất, không hứa phục hồi. Thiết kế chuyển khoản ở §2.1 phải chặn auto khi mất phiên, kiểm tra thủ công ngoài auto trước mở phiên/baseline mới, không tái dựng từ tiền cũ. Giai đoạn hiện tại không có mapping thẻ nên không thiết kế recovery thẻ để chặn apps. Khi bổ sung dock tương lai, đối chiếu thẻ thực tế/thiết lập phiên trước điều khiển; không dựng từ ma_the lịch sử.

## 7. Vòng đời và lỗi tối thiểu của Android đã hiện thực

| Tình huống | Hành vi trong source |
|---|---|
| Xoay màn hình/đổi kích thước | `KitchenViewModel` giữ phiên/board; Activity nối lại lifecycle. Hợp đồng UI §9 chọn tab dưới 840dp hoặc khi `fontScale > 1.3`, còn lại hai làn; từng làn dùng lưới adaptive theo vùng khả dụng. Không coi tái tạo Activity là process death; chế độ cửa sổ Java độc lập với Android xoay/adaptive/insets |
| App về nền | Dừng Realtime và không bắt đầu nhận tự động; Auth có thể tiếp tục refresh trong RAM. RPC đã gửi có thể commit dù coroutine/UI bị hủy |
| Quay lại foreground | Kết nối lại và đọc snapshot trước khi nhận tự động; không phát lại ý định Làm xong từ hàng đợi |
| Nhận tự động lỗi | Báo lỗi đúng mã đơn, không bật Làm xong trước khi mốc nhận được xác nhận. Không lặp receive vô hạn vì recomposition; Làm mới hoặc rejoin/foreground mới cho thử lại có chủ đích |
| Làm xong lỗi/mất phản hồi | Không tự chuyển sang Đã xong; đọc lại snapshot để biết kết quả đã commit hay chưa. Nếu cần gửi lại thì cùng mã đơn/idempotent, không sửa timestamp ở client |
| Phiên Auth thật hết hạn | Xóa board/phiên UI, yêu cầu đăng nhập. Refresh tạm lỗi mạng không tự bị coi là logout chắc chắn |
| Đăng xuất | Bỏ dữ liệu cục bộ, dừng subscription; revoke từ server chỉ có thể xác nhận khi request thành công. Không khôi phục board vì logout network lỗi |
| OS kết thúc process/mở app mới | Không có token đã lưu để tự đăng nhập; operator đăng nhập lại rồi đọc đơn committed. Không khôi phục nháp/ý định ghi offline |

Đây là mô tả code đã có, không phải kết quả nghiệm thu mọi tình huống. Trạng thái quan sát và các bước cần xác thực ở [file05 §9–10](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#10-checklist-nghiệm-thu-phần-mobile-còn-lại).

## 8. Hợp đồng thiết kế chung: MayPos sáng, xanh ngọc

### 8.1. Căn cứ tham khảo và thứ tự nguồn thiết kế

Đọc nguồn chính thức ngày 15/10/2026; đây là các mẫu tổ chức giao diện đang được
hãng hướng dẫn sử dụng, **không phải bằng chứng xếp hạng “top trending”**.
Không suy rằng mọi máy của khách hàng các hãng đều chạy cùng phiên bản UI.

- [Square Restaurants — Create a menu group and edit layout](https://squareup.com/help/us/en/article/7804-organize-your-menu-with-square-for-restaurants):
  tài liệu và ảnh POS Layout dùng nhóm món, ô ảnh/tên/giá và vị trí ô để tìm nhanh.
  Học cách chia nhóm và nhận diện món; không sao chép bảng màu nhiều màu,
  trình kéo-thả bố cục hoặc chức năng giảm giá/phụ phí của Square.
- [Toast — Manage Orders With Toast POS](https://support.toasttab.com/en/article/New-POS-Experience-Ordering-Screens):
  tài liệu cập nhật 17/09/2026 và ảnh Quick Order tách phiếu khỏi vùng menu,
  đặt tìm kiếm trên menu, tổng/thanh toán dưới phiếu; thao tác ít dùng tách riêng.
  Học phân vùng và thứ bậc thao tác, không bê vị trí trái/phải hoặc nền tối;
  không thêm Hold/Stay/Send, chia bill, bàn/ghế hay ghi chú từng dòng.
- [Shopify POS — Changing the smart grid](https://help.shopify.com/en/manual/sell-in-person/getting-started/smart-grid):
  màn hình chính dùng ô truy cập sản phẩm/nhóm/chức năng thường dùng,
  cho sắp xếp và phân trang; màu biểu tượng hỗ trợ nhận diện.
  Học ô lớn, nhãn rõ, đường tới món ngắn; không thêm trình cấu hình smart grid,
  gợi ý tự động, ứng dụng bên thứ ba hay mô hình nhiều cửa hàng.

Đối chiếu KDS thực tế cho Android được tách ở [§9.1](#91-căn-cứ-kds-thực-tế-và-lựa-chọn-có-giới-hạn),
không suy bố cục menu POS thành bố cục bếp. Thứ tự áp dụng: yêu cầu người dùng
mới nhất → hợp đồng nghiệp vụ/API thực (§1–7, file04 và migration) → token/layout/
tiêu chí thiết kế hiện hành (§8.2–8.4, §9) → source triển khai → bằng chứng render
thực ở file05 và lịch sử §8.5–8.6. Source cho biết đã viết gì, bằng chứng cho biết
đã quan sát gì; tài liệu sản phẩm ngoài chỉ giải thích lựa chọn, không đổi phạm vi
hoặc thay thế nguồn chuẩn này.

### 8.2. Hệ thị giác thống nhất POS và Kitchen

Một nhận diện cho quầy và bếp, không phải một bố cục cho mọi thiết bị. Xanh ngọc
đánh dấu thao tác/đơn đang làm; hổ phách là món đã xong chờ thu ngân giao.
Nền sáng và chữ rõ phục vụ việc quét mã đơn–lượng–tên món liên tục, không làm
dashboard KPI hoặc thêm những thẻ trang trí không có nhiệm vụ.

**Bảng token duy nhất cho hợp đồng hiện hành**; các phần khác tham chiếu bảng này,
không định nghĩa palette riêng hoặc lấy dynamic color theo wallpaper.

| Token | Giá trị | Vai trò |
|---|---|---|
| Primary | `#087F72` | Hành động chính, trạng thái đang làm; chữ trắng trên nút |
| Deep | `#123E3A` | Điều hướng/nhấn mạnh thương hiệu |
| Background / Surface | `#F3F6F8` / `#FFFFFF` | Nền workspace / phiếu, form |
| Ink / Muted | `#182C35` / `#566873` | Nội dung chính / phụ vẫn cần đọc |
| Border | `#D1DDE2` | Ranh giới bề mặt/điều khiển, không thay nhãn trạng thái |
| PrimarySurface | `#E4F4EE` | Nền nhẹ của nhóm đang làm |
| Ready / ReadySurface | `#9A5B08` / `#FFF2DC` | Chờ giao, không đồng nghĩa hoàn tất |
| Error / ErrorSurface | `#AA303D` / `#FCEEF0` | Lỗi có nội dung và hướng khắc phục |

Java dùng **Segoe UI native Windows**, nội dung 14px, tên món 18px, tiêu đề 28px;
Android dùng **SansSerif native**, mật độ gọn: phụ/metadata12sp, nội dung/nút14sp,
tên món16sp/line22sp, mã đơn18sp/line24sp, lượng20sp/line24sp, thương hiệu20sp.
Giữ `sp` và font scale hệ thống, không thu nhỏ chữ để nhồi cột.
Java giữ bo bề mặt 10px, Android dùng 12dp; điều khiển 8px/8dp theo nền tảng.
Không gradient, đổ bóng hoặc animation trang trí. Các kích thước trong lịch sử
§8.5–8.6 giữ nguyên ngữ cảnh đợt đó, không phải một bộ token cạnh tranh.

Tính tương phản sRGB đã ghi cho các cặp màu: trắng/Primary **4,90:1**,
Ink/trắng **14,48:1**, Muted/trắng **5,80:1**, Ready/ReadySurface **4,90:1**.
Đây là phép tính token lịch sử, không phải nghiệm thu mọi focus/disabled/error
hoặc khả năng tiếp cận của ứng dụng chạy thật.
Chữ nhỏ trên PrimarySurface dùng Deep (khoảng 10,40:1), không dùng Primary
(khoảng 4,31:1, chưa đạt 4,5:1 cho chữ nhỏ). Border là viền bề mặt; input dùng
Muted làm outline có chức năng. Các giá trị này là phép tính màu, không thay
kiểm tra TalkBack/focus trên thiết bị.

### 8.3. Bố cục và module riêng theo nền tảng

- **Java POS:** mở cửa sổ phóng to tối đa trong vùng làm việc Windows, không fullscreen.
  Giữ thanh tiêu đề và nút thu nhỏ/phóng to/đóng, cho khôi phục và resize.
  Khi khôi phục lần đầu dùng 90% vùng làm việc; chuyển module giữ kích thước/chế độ.
  Có nút Thoát ứng dụng; cả nút đóng Windows vẫn chặn thoát khi thanh toán
  pending/UNKNOWN. Thiết kế mới còn chặn thoát khi đã nhận tiền/reserved và yêu cầu
  đóng rõ phiên chưa nhận tiền theo §2.1. Các kích thước px dưới đây không áp cho Android.
- Khung bán hàng gồm điều hướng trái 192px, danh mục món ở giữa co giãn,
  phiếu bên phải 400px; căn trái nhãn/tên, căn phải giá và tổng để đối chiếu nhanh.
- Đầu danh mục gom tiêu đề, tìm kiếm và nhóm lọc một hàng cao 64px cuộn ngang.
  Chip nhóm rộng tối đa 220px, tooltip đọc đủ tên; không làm cao header khi tên dài
  hoặc nhiều danh mục. Đổi nhóm/tìm kiếm không làm thay đổi nháp thanh toán.
- Lưới món chia cột theo vùng còn lại của màn hình, ưu tiên ô rộng từ khoảng 210px,
  cao thống nhất 284px; ảnh cao 132px, tên dành 52px cho hai dòng.
  Không ép tên, giá và nút thêm tranh nhau trên một hàng.
- Thẻ gồm ảnh hoặc chữ cái đại diện khi thiếu ảnh, tên, danh mục và chân thẻ
  giá/nút thêm; ảnh không có không được giả là món khác. Món đã chọn có viền
  cùng nhãn lượng; chọn tiếp vẫn gộp đúng món như nghiệp vụ hiện có.
- Phiếu có đầu đề/số lượng, danh sách dòng cuộn riêng, ghi chú chung gọn hai dòng;
  tổng và vùng chọn phương thức/trạng thái thanh toán ghim dưới cùng, không bị đẩy khỏi
  vùng nhìn; “Xác nhận nhận tiền” chỉ dành cho tiền mặt trong thiết kế mới §2.1.
- Đơn phục vụ dùng card tự chia cột theo chiều rộng (khoảng từ 420px/card),
  gồm mã/giờ, món/lượng, ghi chú, nhãn tiến trình và hành động đúng state.
  Bếp xong nổi bật và lên đầu; “Chờ giao” không đồng nghĩa `HOAN_TAT`.
- Lịch sử giữ bộ lọc ngày Việt Nam/tìm mã, phân trang và chi tiết chỉ đọc;
  quản trị giữ form/bảng món, nhóm, ảnh, ẩn-hiện và phiên re-auth riêng.
  Đăng nhập, hộp thoại, bảng, bộ lọc và lỗi dùng chung hệ chữ/màu/khoảng cách.
  Quản trị là module trong cùng workspace, không mở cửa sổ kích thước khác;
  Auth admin vẫn riêng, rời module kết thúc phiên admin và giữ nháp POS.
- Mục tiêu tương tác chính tối thiểu 44px; focus bàn phím phải thấy rõ,
  nút có nhãn dễ hiểu; không dựa riêng vào màu, biểu tượng hoặc hover để hiểu chức năng.
  Trạng thái rỗng nêu việc cần làm; lỗi nêu thao tác khắc phục, không báo thành công giả.
- **Android Kitchen:** không bê sidebar/menu ảnh/phiếu tiền của POS vào bếp.
  Dùng edge-to-edge với `safeDrawing` và IME insets, xoay màn hình được, tab/hai làn
  và lưới adaptive theo §9. Touch target và nút Làm xong ít nhất 48dp.
  Tên món/note bọc dòng đầy đủ; chiều cao phiếu theo nội dung. Chế độ cửa sổ Java
  không phải lý do khóa orientation hoặc bỏ vùng an toàn của Android.

### 8.4. Ranh giới triển khai và bằng chứng

§8.1–8.4 và §9 là **hợp đồng thiết kế/tiêu chí tiếp tục triển khai**, không phải
kết quả render/build/cài đặt. Source hiện có đối chiếu qua [context §4](POS_Java_App_Context.md#4-công-nghệ-đã-chọn);
bằng chứng runtime nằm ở [file05](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md) và lịch sử
Java §8.5–8.6. Ghi rõ thao tác, kích thước, font scale, ảnh và kết quả quan sát
cho lần UI mới; chu kỳ người dùng ở §1 không nghiệm thu theme mới.

Giữ nguyên API, Auth/RLS, UUID/idempotency, snapshot, khóa pending, nhận tự động
sau full-snapshot ready-frame và ý nghĩa trạng thái §2–7. Đổi UI không đánh dấu
PASS checklist API/lifecycle/Realtime còn mở trong file05. Hai phương thức và tự ghép
chuyển khoản ở §2.1–2.2 là thiết kế được duyệt riêng, chưa phải kết quả đổi theme.
Không thêm dashboard/doanh thu, voucher, offline/local DB, phương thức thanh toán
ngoài hai phương thức đã duyệt, in bill, dock/thẻ/broker/COM giả hoặc chức năng
ngoài phạm vi vì sản phẩm tham khảo có chúng.

### 8.5. Lịch sử smoke UI đợt đầu — bố cục cửa sổ đã được thay bởi §8.6

Đã triển khai trong `PosWindow.java` và `pos.css`; không đổi API, schema hoặc
luồng thanh toán–bếp. Build bằng `run-pos.ps1 -Action build`: **BUILD SUCCESS,
11 tests, 0 failures, 0 errors**. Không thêm permanent test kiểm tra wiring UI.

Smoke tạm mở `PosWindow.show()` thật bằng JavaFX, sau đó nạp fixture RAM vào các
view thật; dùng cấu hình `https://127.0.0.1:1`, không đăng nhập hosted và không ghi
Supabase. **32 assertions PASS**, gồm một số assertion hình học cho từng card:

- Render đăng nhập, thêm trùng món gộp lượng, cập nhật số món/viền card mà không
  dựng lại toàn bộ menu khi thay số lượng; tìm không dấu và lọc nhóm.
- Resize cửa sổ yêu cầu 1360×860 và 1080×720; vùng scene thực tế nhỏ hơn do viền
  Windows. Kiểm tra hai cột món ở cửa sổ nhỏ và hai cột phiếu phục vụ ở cửa sổ rộng.
- Thanh toán vẫn nhìn thấy ở cửa sổ nhỏ; chuyển màn giữ nháp.
- Pending khóa thanh toán/ghi chú; UNKNOWN giữ nháp khóa và cho thử lại cùng
  thanh toán; cảnh báo đủ chiều cao và nút thử lại còn trong scene nhỏ.
- PAID hiện Đơn mới, khóa/ẩn nút thanh toán cũ; Đơn mới mở nháp rỗng.
- Nút hoàn tất chỉ bật cho fixture bếp xong; cửa sổ đăng nhập admin riêng mở được.

Đã xem ảnh render và sửa lỗi làm tròn DPI khiến lưới mất cột, nút Xóa co hẹp,
cảnh báo UNKNOWN bị rút ngắn. Ghi chú cao 68px cho hai dòng; trạng thái đã khóa
không còn hiện hành động bỏ nháp. Không phát hiện cảnh báo parse CSS trong log;
harness chạy classpath có cảnh báo JavaFX “unnamed module”, không phải lỗi CSS.

Ảnh bằng chứng dùng dữ liệu cục bộ, **không phải đơn bán thật**:

- [Bán hàng ở cửa sổ nhỏ](images/java-pos-ui/ban-hang-compact.png).
- [Đơn phục vụ hai cột](images/java-pos-ui/don-phuc-vu.png).
- [Thanh toán chưa rõ kết quả ở cửa sổ nhỏ](images/java-pos-ui/thanh-toan-chua-ro.png).

Giới hạn: không kiểm lại chu kỳ hosted đã được người dùng xác nhận; smoke không
nghiệm thu RPC, Realtime, ghi admin, dữ liệu lịch sử thật, ảnh món cục bộ, mọi độ dài
menu/ghi chú hoặc trình đọc màn hình. Script/fixture smoke tạm đã dọn khỏi module;
giữ ảnh bằng chứng trong tài liệu. Các fixture không được đưa vào app hoặc menu thật.

### 8.6. Lịch sử điều chỉnh Java sang một kích thước toàn màn hình

**Lịch sử:** chế độ fullscreen dưới đây đã được thay bằng cửa sổ maximized ở §8.7.

Ảnh người dùng cho thấy ứng dụng còn là cửa sổ, card nhỏ, chip danh mục UUID dài.
Yêu cầu mới thay bố cục windowed ở §8.5 bằng **một khung fullscreen duy nhất**.
Không đổi tên/ẩn dữ liệu kiểm thử đang nằm trên hosted vì sửa bố cục không cấp
quyền thay đổi menu thật.

Thay đổi trong JavaFX:

- `show()` vào fullscreen; `install()` dùng kích thước màn hình thay các size
  1200×800/1360×860. Tắt resize và phím Esc thoát fullscreen.
- Login có form căn giữa theo chiều cao nội dung, không kéo dài toàn màn hình.
- Sidebar kéo đủ chiều cao, thông báo chỉ chiếm chỗ khi có nội dung trong vùng
  bên phải. Thêm Thoát ứng dụng dùng cùng guard đóng app như Alt+F4.
- Tăng phiếu từ 352 lên 400px, card từ 232 lên 284px; tên món 18px và ảnh 132px.
  Chữ đại diện thiếu ảnh lấy ký tự chữ/số đầu tiên, không lấy dấu `[` mở đầu.
- Danh mục giữ một hàng, chip dài giới hạn và tooltip đầy đủ. Đã bỏ ComboBox ẩn
  từng được dùng làm state; state nhóm là `selectedCategory`.
- Quản trị chuyển vào workspace chung; không còn Stage 980×720 riêng.
  Rời module/Thoát quản trị sign out client admin và trở về module POS,
  callbacks cũ bị chặn theo epoch/client; nháp và session thu ngân được giữ.
- Lịch sử và bảng quản trị giữ nút/giá không co mất, tên dài được bọc dòng.
  Tách render danh sách khỏi request để UI không phụ thuộc vào callback mạng.

**Kiểm chứng đã chạy:** `run-pos.ps1 -Action build` BUILD SUCCESS, 11 tests PASS,
0 failure/error. Smoke JavaFX thật **42 assertions PASS**, fixture RAM, không
đăng nhập hosted hoặc gửi dữ liệu lên Supabase. Màn hình JavaFX báo
**1536×864 logical pixels**, mỗi module phủ đúng kích thước này, `isFullScreen=true`
và `isResizable=false`; không phải đổi độ phân giải Windows.

Đã thao tác Esc không thoát fullscreen, lọc nhóm tên dài, thêm/gộp món, chuyển
bán hàng–phục vụ–lịch sử–admin login–admin menu; chỉ một Window ứng dụng được mở.
Đã tìm món admin, rời admin kết thúc phiên riêng nhưng giữ đủ dòng nháp,
thử UNKNOWN cho thấy đầy đủ cảnh báo/nút thử lại; Thoát ứng dụng bị chặn khi
UNKNOWN và đóng được khi nháp rỗng. Fullscreen còn nguyên sau hộp cảnh báo.
Đã xem ảnh render các module; không phát hiện cảnh báo parse CSS trong log.

Ảnh fixture cục bộ, không phải đơn/menu bán thật:

- [Bán hàng toàn màn hình](images/java-pos-ui/sales-fullscreen.png).
- [Hai món và danh mục tên dài](images/java-pos-ui/sales-two-items-fullscreen.png).
- [Đơn phục vụ](images/java-pos-ui/orders-fullscreen.png).
- [Lịch sử](images/java-pos-ui/history-fullscreen.png).
- [Quản trị menu cùng khung](images/java-pos-ui/admin-menu-fullscreen.png).
- [Thanh toán chưa rõ kết quả](images/java-pos-ui/payment-unknown-fullscreen.png).

Harness/fixture tạm được dọn sau kiểm chứng, không có bypass Auth trong app.
Không suy smoke thành nghiệm thu mọi DPI/độ phân giải, ảnh món thật, RPC ghi,
Realtime hoặc thao tác quản trị hosted; bằng chứng chu kỳ người dùng ở §1 giữ nguyên.

### 8.7. Cửa sổ Java phóng to, giữ thanh tiêu đề Windows

Theo yêu cầu mới, bỏ fullscreen và khóa resize; giữ bố cục lớn nhưng dùng maximize
chuẩn Windows. Scene ban đầu bằng 90% visual bounds để có kích thước khi khôi phục.
`install()` thay root trên Scene hiện tại, không ép fullscreen/maximize khi chuyển màn.
Guard đóng cửa sổ và bill không đổi.

Kiểm chứng: build thành công, 11 tests PASS. Smoke JavaFX thật mở `PosWindow`,
xác nhận showing/maximized, `isFullScreen=false`, style `DECORATED`, resizable;
khôi phục, đặt 1100×720, dựng lại login vẫn giữ Scene/kích thước/chế độ; thu nhỏ được.
Windows báo khung ngoài maximized 1936×1056 tại (-8,-8), gồm viền resize ẩn,
trên vùng làm việc 1920×1040. Không đăng nhập hoặc ghi hosted.
Harness tạm được dọn; không suy thành nghiệm thu mọi DPI hay toàn bộ module.

## 9. Thiết kế Android Kitchen tiếp nối POS

### 9.1. Căn cứ KDS thực tế và lựa chọn có giới hạn

Nguồn chính thức đọc ngày 15/10/2026; đối chiếu tài liệu và ảnh giao diện trước
khi chọn bố cục. Đây là **các mẫu KDS đương đại đã kiểm tra**, không có dữ liệu
xếp hạng thị trường để gọi “top trending”, cũng không là kiểm thử MayPos.

| Nguồn / ảnh tham khảo | Điều quan sát và học | Giới hạn áp dụng cho MayPos |
|---|---|---|
| [Toast KDS overview](https://dev.toasttab.com/doc/platformguide/platformKDSOverview.html), [ảnh new KDS grid](https://dev.toasttab.com/doc/media/kitchen-kds-grid-kds-expo-2-fired-1-preview-tickets.png) | Grid/dynamic tickets, header phiếu tách khỏi món, điều chỉnh cỡ chữ; tác vụ phụ có overflow | Học thứ bậc phiếu và độ đọc; không thêm preview chưa thanh toán, routing nhiều trạm, item fulfillment, recall, dark mode, animation hoặc local offline sync |
| [Square KDS](https://squareup.com/us/en/point-of-sale/restaurants/kitchen-display-system) | Digital tickets, detailed ticket views, bố cục phục vụ nhân viên thao tác nhanh; tài liệu mô tả tùy chỉnh layout/timers/notifications | Học trọng tâm đơn và vùng chạm rõ; không lấy lời quảng bá làm chứng minh hiệu suất, không thêm báo cáo, delivery hoặc expeditor nhiều tầng |
| [Lightspeed KDS 2.0](https://k-series-support.lightspeedhq.com/hc/en-us/articles/22708154090267-Using-the-Kitchen-Display-System-2-0), [ảnh screen layout](https://k-series-support.lightspeedhq.com/hc/article_attachments/31342747756187) | Connection status độc lập, bộ lọc trạng thái, mã/giờ/món/lượng trên phiếu; tài liệu phân biệt direct-line và equal view có thể cắt nội dung | Học nhãn trạng thái, tín hiệu kết nối riêng và note dễ tìm. Chọn phiếu cao theo nội dung, không học kiểu cắt note; không thêm hold/cancel/undo, từng món, courses hoặc archive |

MayPos dùng “lượng lớn ở trái tên món” làm điểm quét thị giác; phần chrome còn
lại yên, gọn. Không sao chép toàn bộ UI hãng hoặc đổi state machine theo hãng.

### 9.2. Bản đồ module và layout

| Module | Nội dung / hành động | Quy tắc |
|---|---|---|
| Đăng nhập | Tên MayPos/bếp, email, mật khẩu, Đăng nhập, pending/lỗi Auth | Form trong vùng an toàn, cuộn được khi IME mở; không hardcode mật khẩu hoặc hiển thị secret |
| Header board | “Bếp”, nhãn kết nối, lần đồng bộ HTTP, Làm mới, menu tài khoản/Đăng xuất | Gọn, không làm một hero cao; tài khoản dài bọc dòng trong menu, không đẩy nút chính khỏi màn hình |
| Điều hướng trạng thái | Đang làm / Chờ giao kèm số đơn | Tab hoặc hai tiêu đề làn theo breakpoint, không gộp ready vào done/complete |
| Board / làn | Danh sách phiếu lazy adaptive | Có state loading/rỗng/lỗi đúng nghĩa; không phân trang giả hoặc cuộn riêng từng card |
| Phiếu đơn | Mã/giờ/status, món/lượng, note, pending/lỗi, CTA đúng state | Thứ bậc §9.3, không tiền/ảnh món/menu admin/dock |
| Xác nhận Làm xong | Mã đơn, câu hỏi xác nhận, Hủy/Làm xong | Không thao tác chỉ bằng double tap/long press; pending khóa gửi lặp |

Quy tắc đo trên bề rộng khả dụng của UI, dùng dp chứ không suy từ pixel vật lý:

- `width < 840dp` **hoặc** `fontScale > 1.3`: một tab đang chọn, tab còn lại luôn
  có nhãn/số đơn. `width >= 840dp` và `fontScale <= 1.3`: hai làn Đang làm/Chờ giao
  đồng thời. Đổi tab/xoay chỉ đổi trình bày, không xóa phiên, board hoặc gửi RPC.
- Mỗi làn dùng `LazyVerticalGrid` adaptive: min ticket 320dp; khi font scale lớn
  hơn 1.3 dùng 400dp. Nếu viewport nhỏ hơn minimum thì một cột vừa viewport,
  không tràn ngang. Tính số cột trong từng làn, không từ tổng bề rộng tablet.
- Khoảng cách có nhịp 4/8/12/16/24dp; ưu tiên 12–16dp giữa phiếu và padding
  trong phiếu. Header được bọc hàng khi thiếu chỗ; không cố nhét email, badge,
  thời gian và nút thành một hàng gây crop.
- Phiếu cao theo toàn bộ nội dung, không fixed height, nested scroll hoặc
  ellipsis tên món/note. Cuộn board cho phép tới cuối phiếu dài và CTA.
- `safeDrawing` giữ header/nút ngoài status/navigation bar, IME insets giữ form/
  dialog dùng được khi bàn phím mở; edge-to-edge không có nghĩa vẽ nội dung dưới
  thanh hệ thống. Không khóa rotation để né bố cục.

```text
Hẹp / chữ lớn                    Rộng, fontScale <= 1.3
Bếp      [Làm mới] [Tài khoản]    Bếp       [Làm mới] [Tài khoản]
Kết nối | Đồng bộ HTTP           Kết nối | Đồng bộ HTTP
[Đang làm n] [Chờ giao n]         Đang làm n       | Chờ giao n
  [phiếu] [phiếu nếu đủ rộng]       [phiếu ...]    | [phiếu ...]
  [phiếu cao theo nội dung]         [phiếu ...]    | [phiếu ...]
```

### 9.3. Cấu trúc phiếu và ánh xạ trạng thái

1. Đầu phiếu: mã đơn18sp và trạng thái cùng hàng, cho bọc mã dài; dưới là giờ
   thanh toán/ngày và giờ nhận/xong từ source thật. Không tự tạo timestamp/SLA.
2. Danh sách món: rail lượng **20sp**, tên món **16sp/line22sp** căn trái ở phần
   còn lại; rail tối thiểu32dp. Bọc đủ tên, không ellipsis hoặc khóa font scale.
3. Note chung nếu có: một vùng inset với nhãn “Ghi chú”, body đọc đầy đủ,
   giữ xuống dòng; không tạo note từng món hoặc suy note thành dữ liệu dị ứng.
4. Chân phiếu: tổng số món/số dòng bên trái, CTA48dp bên phải khi được phép.
   Phiếu Chờ giao dùng câu gọn “Thu ngân hoàn tất tại POS”; pending/lỗi vẫn gắn
   đúng mã đơn, không dùng snackbar thoáng qua làm nơi duy nhất báo thất bại.

| Dữ liệu / tình huống | Trình bày | Hành động |
|---|---|---|
| Chưa có `bep_nhan_luc` | Trung tính/Muted, nhãn đang chờ xác nhận nhận; thuộc Đang làm | Không nút Nhận. Auto receive do ViewModel sau full snapshot ready-frame; chưa bật Làm xong |
| Đang nhận / receive pending | Nhãn “Đang nhận đơn”, không giả là đã nhận | Khóa Làm xong, không phát thêm request vì card recompose/cuộn vào view |
| Đã nhận, chưa xong | Primary/PrimarySurface, “Đã nhận” | “Làm xong” ít nhất48dp ở chân phiếu; mở xác nhận đúng mã trước callback |
| Done pending | “Đang gửi…”/nhãn tiến trình rõ, giữ nội dung phiếu | Khóa hành động lặp đúng đơn; không khóa các đơn khác không pending |
| Receive hoặc done lỗi | Error/ErrorSurface, câu lỗi gắn đơn và hướng Làm mới/đọc lại | Không chuyển thành công từ timeout; quyền bật nút vẫn theo state/mốc thật |
| Có `bep_xong_luc`, chưa kết thúc | Ready/ReadySurface, “Chờ giao” và mốc xong | **Không CTA Làm xong/Hoàn tất**; nêu “Thu ngân giao món và hoàn tất tại POS” |
| Có `ket_thuc_luc` / không còn trong active snapshot hợp lệ | Không nằm trên board active | Không kitchen complete, không undo/reopen; việc loại phiếu thực tế cần bằng chứng riêng |

Màu chỉ hỗ trợ: luôn có nhãn chữ. “Đã nhận” là app xác nhận dữ liệu đã sẵn sàng,
không khẳng định nhân viên đã bắt đầu nấu. Không thêm status Bill mới.

### 9.4. Loading, rỗng, kết nối và lỗi

- **Chưa có snapshot thành công:** hiển thị đang tải; nếu đọc lỗi hiển thị lỗi và
  Làm mới, không thay bằng “Không có đơn”. Không lấy số 0 ban đầu làm dữ liệu đã xác nhận.
- **Snapshot thành công, làn rỗng:** “Chưa có đơn đang làm” hoặc “Chưa có đơn chờ
  giao”, kèm hướng đơn từ POS sẽ xuất hiện sau đồng bộ; không thêm đơn demo.
- **Refresh đang chạy với board cũ:** giữ phiếu, hiện tiến trình đồng bộ. Refresh
  lỗi giữ dữ liệu cũ và lỗi rõ; không xóa board để giả rỗng hoặc cập nhật giờ thành công.
- Badge **Trực tiếp** chỉ sau accepted join; connecting/reconnecting/lỗi là các
  nhãn tương ứng, không giả healthy. Badge mô tả WSS, không chứng minh REST/RPC.
- “Đồng bộ HTTP” là lần snapshot thành công gần nhất; nếu chưa có thì nói chưa
  đồng bộ. WSS lỗi nhưng REST còn dùng được vẫn cho Làm mới và RPC hợp lệ theo
  state; WSS live nhưng snapshot lỗi vẫn phải báo lỗi HTTP riêng.
- Auth hết hạn thật đưa về đăng nhập theo logic hiện có; lỗi mạng tạm không tự
  biến thành logout. Không tạo fallback thành công, queue offline hoặc đổi Auth.
- Ready-frame ack áp cho **toàn full snapshot** sau một frame sẵn sàng, không
  chỉ các card lazy đã hiện trong viewport/tab. Thay layout không di chuyển
  receive sang card, không biến scroll/tab thành điều kiện nhận và không thêm
  nhận thủ công; §3/§7 vẫn là hợp đồng nghiệp vụ.

### 9.5. Khả năng tiếp cận và checklist triển khai hẹp

Nút/menu/tab có vùng chạm ít nhất **48×48dp**, CTA Làm xong cao ít nhất **48dp**.
Tên thao tác/nhãn trạng thái luôn có chữ; icon đơn lẻ có semantics/content
description, icon trang trí không đọc lặp. Thứ tự đọc mã–trạng thái–món–note–CTA,
lượng đọc kèm tên món. Focus bàn phím/TalkBack có ý nghĩa, hộp xác nhận có Hủy
rõ; không dùng màu, hover, long press hoặc animation làm cách duy nhất hiểu state.
Tôn trọng font scale, tên/note dài và tiếng Việt có dấu; disabled vẫn phân biệt
được với thao tác thành công. Cần kiểm tra tương phản trên trạng thái render thực,
không lấy bảng token thay bằng chứng.

Các mục dưới là **tiêu chí chấp nhận, chưa đánh dấu PASS** trong tài liệu thiết kế:

- [ ] Theme light cố định dùng §8.2; POS và Kitchen cùng nhận diện nhưng đúng
  native type/đơn vị/layout nền tảng, không dynamic wallpaper palette.
- [ ] `KitchenTheme` + `KitchenScreen(state, callbacks)` tách trình bày khỏi
  `KitchenViewModel`/repository; mọi action đi callback hiện có, API/Auth/SQL
  và full-snapshot ready-frame ack không đổi.
- [ ] Tab dưới 840dp hoặc fontScale > 1.3; hai làn từ 840dp nếu chữ không lớn;
  grid adaptive từng làn, một cột vừa màn hình nhỏ, rotation/safeDrawing/IME đúng.
- [ ] Phiếu dài/qty lớn/tên nhiều dòng/note tối đa theo hợp đồng hiện có đều đọc
  và cuộn tới cuối được; không crop, nested scroll, tiền/ảnh/admin/dock hoặc CTA
  sai state; xác nhận/pending/error đúng mã đơn.
- [ ] Loading/rỗng/giữ board cũ khi lỗi, live badge và HTTP sync time tách biệt;
  Refresh có nhãn, tài khoản/Đăng xuất trong menu; touch/font scale/semantics đúng.
- [ ] Bằng chứng UI mới ghi riêng ở file05/Android README bởi lượt quan sát thực;
  không ghi đè lịch sử Java 11 tests/42 fullscreen assertions hoặc happy path
  người dùng, không đánh dấu checklist API/lifecycle còn mở chỉ vì sửa visual.

### 9.6. Bằng chứng triển khai UI Bếp

`ui/KitchenTheme.kt` chứa token/theme; `ui/KitchenApp.kt` chứa adapter ViewModel
và `KitchenScreen(state, callbacks)` cùng các composable module. Không đổi
`KitchenViewModel`, repository, models, schema hoặc giao thức.

Đã build APK debug và chạy smoke trên emulator API36 với renderer thật,
fixture RAM: điện thoại 360×640dp/font100%, tablet1280×800dp/font100% và
điện thoại360×640dp/font150%. Tổng **97 kiểm tra smoke PASS** (33/31/33,
bao gồm các thao tác chạm), không phải 97 unit tests hoặc RPC hosted.
Đã xem screenshot; phiếu dài/chữ lớn cuộn board để đọc hết, không cắt nội dung
hoặc tạo vùng cuộn riêng bên trong phiếu. Menu tài khoản có xác nhận đăng xuất.

Chi tiết thao tác, ảnh và giới hạn ở [file05 §12](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#12-thiết-kế-lại-ui-android-bếp-theo-theme-chung).
Checklist §9.5 là tiêu chí tổng quát: không tự đánh dấu tất cả từ ba cấu hình;
chưa nghiệm thu mọi độ dài tối đa, IME/rotation/lifecycle với phiên thật hoặc TalkBack.

### 9.7. Mật độ hiển thị compact theo phản hồi người dùng

Ảnh người dùng cho thấy card/font còn lớn. Bản hiện hành giảm đệm thay vì cắt
nội dung: header6dp dọc, tab48dp, khoảng card10dp, thân card12dp, dòng món8dp,
đầu phiếu8dp dọc. Mã/status gom một hàng; vẫn giữ giờ thanh toán và bổ sung mốc
nhận/xong, tổng món/số dòng. CTA gọn ở chân phải; note đầy đủ, không cuộn lồng.

Đã build và smoke renderer thật với fixture RAM: phone khoảng393×851dp/font100%
hiển thị đủ3 phiếu ngắn và nút của cả3, vùng chạm vẫn48dp; đã kiểm tra thêm
font150%/tên dài/note/qty9999 và tablet1280×800dp. Tổng68 kiểm tra smoke PASS,
không phải unit tests hoặc RPC hosted. 97 kiểm tra ở §9.6 thuộc đợt redesign
trước, không bị cộng hoặc sửa lại.
Ảnh/giới hạn ở [file05 §13](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#13-tối-ưu-mật-độ-card-và-cỡ-chữ-android-bếp).
