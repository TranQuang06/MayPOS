# 03. Nghiệp vụ và giao diện Java/Android — giai đoạn chưa có dock

[Chỉ mục](README.md) · [API/database](04_Du_Lieu_Va_Giao_Tiep.md).

## 1. Phạm vi chạy hiện tại

Một POS Java và một Android bếp online qua Supabase là phạm vi hiện tại. **Người dùng đã xác nhận một chu kỳ UI bình thường thành công:** Java “Xác nhận nhận tiền” → app bếp tự động cập nhật đơn → bếp “Làm xong” → Java “Đã giao món, hoàn tất”. Happy path POS–bếp–POS cơ bản đã được chấp nhận, không phải trợ lý chạy lại; không có mã đơn cho chu kỳ này. Xem [file05 §11](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không suy thành mọi transition/raw event/reconnect PASS hoặc đã quan sát phiếu biến mất khỏi Android sau complete.

Phần thiết bị tương lai giữ ranh giới không lưu database theo [file 07](07_Dinh_Huong_Supabase_ServerPos.md); không áp điều kiện thu hồi thẻ vào RPC hiện tại.

## 2. Màn hình POS

- Đăng nhập tài khoản kỹ thuật POS bằng Supabase Auth. UI đăng nhập lỗi rõ, không dùng service_role để bỏ qua quyền.
- Menu ô ảnh/tên/giá, nhóm theo danh mục, cùng món gộp lượng; tăng/giảm/xóa, một ghi chú chung, tổng tạm Java. Không ghi chú dòng/voucher/giảm giá.
- Nháp trong RAM; hủy trước thanh toán chỉ bỏ nháp, không gửi cloud/bếp. Không có RPC lưu/hủy draft lúc này.
- Xác nhận thanh toán chỉ khi API/token đủ dùng. Java sinh một UUID cho lần xác nhận, đóng băng snapshot khi chờ, khóa nhấn lặp.
- Supabase trả tổng từ snapshot đã lưu, mã đơn và nhãn thẻ NULL; UI khóa nội dung đã thanh toán, cho Đơn mới ngay sau kết quả thanh toán rõ. Không chờ dock/bếp nhận để bắt đầu nhập bill tiếp.
- Danh sách phục vụ riêng: mã/giờ/món/lượng/note, chờ bếp nhận/đã nhận/đã xong. Xong đưa lên đầu/nổi bật, không gián đoạn draft hiện tại.
- Nút Hoàn tất chỉ sau bếp xong; thu ngân giao món rồi bấm. Không gọi khách tự động, không fake trạng thái đã trả thẻ. RPC chỉ kiểm tra trạng thái đơn phù hợp, không sensor.
- Không hiện nút Gọi/Dừng/Cấp, số thẻ khả dụng hoặc broker/COM giả trong giai đoạn này. Loa ngân hàng chưa tích hợp dữ liệu, xác nhận vẫn thủ công.

Mất RPC response: giữ UUID/payload, đọc hoặc gửi lại cùng UUID; không báo thành công từ timeout, không tạo đơn mới. Cùng UUID khác payload bị từ chối. Các request mạng async; UI cập nhật đúng mã đơn/UUID, không overwrite draft mới.

Ảnh người dùng trước sửa: IntelliJ `Launcher.java`, POS `thungan@gmail.com`, `DH20261015-0002`, 7 × Mì tôm/70.000đ, không ghi chú; Chờ bếp nhận, nhận/xong Chưa có và Hoàn tất khóa là đúng trạng thái tại thời điểm đó. Sidebar lỗi Realtime là trước fix HTTP401; hosted authenticated join/snapshot signal sau sửa PASS. Ảnh `DH20261015-0003` chứng minh bill đã thanh toán. Các ảnh/giới hạn receive/done/complete UI cũ là lịch sử, đã có thêm chu kỳ người dùng xác nhận ở §11 nhưng không biết mã đơn của chu kỳ mới.

## 3. Android bếp

Kotlin/Jetpack Compose, ViewModel/coroutines/StateFlow; tài khoản kỹ thuật kitchen, không DB local/Room. Đọc rpc_doc_don_bep projection mã đơn, tên món, lượng/note, mốc tiến trình; không giá/tổng/raw Bill.

Đã triển khai tại [Android bếp](../android-kitchen/README.md): điện thoại dùng tab Đang làm/Chờ giao, màn hình rộng từ840dp hiển thị hai cột. `KitchenApp` dựng UI, `KitchenViewModel` quản lý trạng thái/phiên/pending và xác nhận frame sẵn sàng, repository gọi API. Nhận tự động chỉ sau full projection được dựng sẵn; làm xong cần hộp xác nhận và khóa thao tác theo đơn khi pending. Refresh REST thủ công tách khỏi trạng thái live; không hiển thị “đang kết nối” giả là realtime thành công.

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

Java restart đọc lại đơn/bếp; draft/UUID đang RAM có thể mất, không hứa phục hồi. Giai đoạn hiện tại không có mapping thẻ nên không thiết kế recovery thẻ để chặn apps. Khi bổ sung dock tương lai, đối chiếu thẻ thực tế/thiết lập phiên trước điều khiển; không dựng từ ma_the lịch sử.

## 7. Vòng đời và lỗi tối thiểu của Android đã hiện thực

| Tình huống | Hành vi trong source |
|---|---|
| Xoay màn hình/đổi kích thước | `KitchenViewModel` giữ phiên/board; Activity nối lại lifecycle, UI chuyển tab hoặc hai cột theo chiều rộng. Không coi tái tạo Activity là process death |
| App về nền | Dừng Realtime và không bắt đầu nhận tự động; Auth có thể tiếp tục refresh trong RAM. RPC đã gửi có thể commit dù coroutine/UI bị hủy |
| Quay lại foreground | Kết nối lại và đọc snapshot trước khi nhận tự động; không phát lại ý định Làm xong từ hàng đợi |
| Nhận tự động lỗi | Báo lỗi đúng mã đơn, không bật Làm xong trước khi mốc nhận được xác nhận. Không lặp receive vô hạn vì recomposition; Làm mới hoặc rejoin/foreground mới cho thử lại có chủ đích |
| Làm xong lỗi/mất phản hồi | Không tự chuyển sang Đã xong; đọc lại snapshot để biết kết quả đã commit hay chưa. Nếu cần gửi lại thì cùng mã đơn/idempotent, không sửa timestamp ở client |
| Phiên Auth thật hết hạn | Xóa board/phiên UI, yêu cầu đăng nhập. Refresh tạm lỗi mạng không tự bị coi là logout chắc chắn |
| Đăng xuất | Bỏ dữ liệu cục bộ, dừng subscription; revoke từ server chỉ có thể xác nhận khi request thành công. Không khôi phục board vì logout network lỗi |
| OS kết thúc process/mở app mới | Không có token đã lưu để tự đăng nhập; operator đăng nhập lại rồi đọc đơn committed. Không khôi phục nháp/ý định ghi offline |

Đây là mô tả code đã có, không phải kết quả nghiệm thu mọi tình huống. Trạng thái quan sát và các bước cần xác thực ở [file05 §9–10](05_Diem_Mo_Va_Ke_Hoach_Kiem_Chung.md#10-checklist-nghiệm-thu-phần-mobile-còn-lại).
