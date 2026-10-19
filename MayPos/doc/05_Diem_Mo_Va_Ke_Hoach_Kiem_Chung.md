# 05. Kiểm chứng triển khai và các bước còn lại

[Chỉ mục](README.md) · [Setup/schema/smoke](../supabase/README.md).

**Cập nhật sửa lỗi Realtime:** probe Auth POS nhập mật khẩu riêng đã tái hiện handshake **HTTP401** khi gửi JWT vào HTTP `Authorization`; handshake chỉ public key mở được. Đã bỏ header JWT ở WebSocket upgrade, giữ JWT trong `phx_join` và `access_token`; REST vẫn dùng JWT bình thường. Bản sửa build thành công, **11 tests PASS** (8 cart + 3 WebSocket protocol/gateway), có HTTP401 an toàn không lộ token. Kết quả probe authenticated sau sửa ghi ở mục08; các ghi nhận “chưa rõ nguyên nhân” bên dưới là ảnh trước chẩn đoán.

**Bằng chứng mới nhất:** người dùng xác nhận đã kiểm thử thành công **một chu kỳ nghiệp vụ đầy đủ trên hai app**: Java xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp Làm xong → Java “Đã giao món, hoàn tất”. Luồng bình thường không còn ở trạng thái chưa kiểm chứng; phạm vi và phần còn lại tại [mục11](#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không chạy lại để xác nhận báo cáo này.

**UI Bếp mới:** theme POS–Kitchen thống nhất đã build và smoke trên emulator
phone/tablet/font150%, 97 kiểm tra fixture PASS tại [mục12](#12-thiết-kế-lại-ui-android-bếp-theo-theme-chung).
Đây là bằng chứng bề mặt Compose và callback cục bộ, không phải 97 unit tests,
Auth/RPC hosted hoặc chạy lại chu kỳ đã được người dùng xác nhận.

## 1. Đã lựa chọn để triển khai

Một POS/Android, online/Supabase hosted, năm bảng nghiệp vụ và private.app_roles kỹ thuật. Java21/JavaFX21/Maven/JDK HttpClient+Jackson/JDK WebSocket; Android Kotlin/Compose minSDK26/coroutines/StateFlow/supabase-kt cộng đồng. Supabase Auth email/password roles pos/kitchen/admin, re-auth admin cho menu. API read/RPC write, Postgres Changes chỉ tien_trinh_bep.

Giai đoạn này chưa xử lý MQTT dock, không UART/TFT/RF prerequisite. ma_the=NULL, không thẻ giả; thanh toán thành công được Đơn mới, bếp xong thu ngân giao món/hoàn tất thủ công. Backend complete yêu cầu bếp xong, không return sensor. Các quyết định hardware tương lai không block app.

## 2. Artifacts và bằng chứng thực tế

- Migration cài mới đã viết tại MayPos/supabase/migrations/202610150001_menu_orders_kitchen.sql.
- Smoke đã chạy trên **PostgreSQL18.4 Windows x64** qua embedded-postgres, cluster UTF8 tạm; **37 assertions nghiệp vụ/quyền đạt**, có round-trip tên món/ghi chú tiếng Việt. Luồng thực: admin menu → POS payment snapshot → kitchen receive → kitchen done → POS complete, cùng kiểm tra retries/security.
- Người dùng đã chạy hosted scripts và cung cấp ảnh: **17 read-only checks, 25 workflow checks PASS**. Đã có login/JWT, projection bếp có dữ liệu không tiền, payment snapshot/idempotency/conflict, nhận/xong/hoàn tất/retries; đơn kiểm thử DH20261015-0001 hoàn tất/món thử đã ẩn. Đây là backend API proof, không phải proof hai app hoặc Realtime; không chạy lại chỉ để xác nhận.
- Java POS code tại `MayPos/java-pos`: launcher Windows, JavaFX/Auth/REST/RPC/WebSocket, bán hàng, bill snapshot, đơn phục vụ/hoàn tất, lịch sử và quản trị menu re-auth. Launcher `-Action build` đã tải Maven3.9.9/check SHA512, compile/package **BUILD SUCCESS** trên JDK21.0.9; **8 CartTest PASS**, không failure/error/skipped.
- **Ảnh người dùng trước đây, không phải trợ lý chạy lại:** IntelliJ `Launcher.java`, POS `thungan@gmail.com`, đơn `DH20261015-0002` lúc 05:00 15/10/2026, 7 × Mì tôm, 70.000đ, chờ bếp nhận/nhận-xong chưa có/Hoàn tất khóa. Ảnh này có trước bằng chứng board và báo cáo chu kỳ hai app mới, không coi là trạng thái hiện hành của đơn hoặc gán mã này cho chu kỳ người dùng vừa xác nhận.
- **Ảnh trước sửa:** sidebar báo không kết nối được cập nhật trực tiếp/đang thử lại. Sau đó đã tái hiện HTTP401, sửa handshake và smoke hosted POS authenticated join/snapshot signal PASS (mục08); chưa hosted delivery/reconnect proof.
- Không có số đo tốc độ hoặc tải ServerPos. Không gọi kết quả test local là nghiệm thu hệ thống đầy đủ.

## 3. Ma trận smoke đã được thực hiện

| Tình huống | Quan sát cần giữ |
|---|---|
| Snapshot Java giá khác menu | Tổng từ snapshot, không override menu |
| Thanh toán hai request đồng thời cùng UUID | Một đơn, cùng kết quả |
| Đảo thứ tự dòng cùng UUID/payload | Kết quả cũ giữ nguyên |
| Cùng UUID khác note/payload | Từ chối conflict, không overwrite |
| Input lượng không hợp lệ | Không tạo một phần đơn |
| Kitchen raw Bill/chi tiết/menu | RLS không cho dữ liệu tiền; projection chỉ trường chế biến |
| Auth sai role/anon/chưa gán role | RPC bị từ chối; không direct write/private role reads |
| Xong trước nhận/hoàn tất trước xong | Từ chối điều kiện |
| Nhận/xong/complete retry | Mốc giữ nguyên, không lùi trạng thái |
| Hoàn tất chưa có dock | Kết thúc đơn/progress được, ma_the NULL, không fake return |
| Publication và ended progress | Chỉ publish bảng tiến trình từ migration, ended row vẫn đọc được |

Các assertions SQL/test fixture không chứng minh WebSocket event delivery. Hosted JWT/RPC đã có bằng chứng người dùng ở trên; không yêu cầu chạy lại chỉ để xác nhận.

## 4. Bước thực hiện tiếp theo

1. Hosted project/schema/ba tài khoản/roles và hosted API smoke **đã hoàn tất theo ảnh người dùng**; không chạy lại migration hoặc yêu cầu đưa mật khẩu vào chat.
2. Java đã có bằng chứng người dùng chạy IntelliJ `Launcher.java`, đăng nhập và tạo đơn thật; không yêu cầu chạy lại chỉ để xác nhận. IntelliJ dùng Maven project/JDK21, main `vn.pos.Launcher`, working directory `D:/DoAnCoSo4/MayPos/java-pos`, không program arguments; không bắt buộc script. Xem [context](POS_Java_App_Context.md) và [java-pos](../java-pos/README.md).
3. Java handshake Realtime HTTP401 đã sửa; người dùng xác nhận hết lỗi và nay **một chu kỳ POS–bếp–POS bình thường đã thành công** theo mục11. Không yêu cầu đăng nhập hoặc gửi lại RPC để xác nhận.
4. Tiếp tục các mục chưa được chứng minh: reconnect/mất mạng, foreground/rotation/process death, nhấn lặp/timeout, admin menu/lịch sử/giữ draft và các cấu hình thiết bị cần nghiệm thu.
5. Nếu cần kiểm chứng việc Android loại đơn sau POS hoàn tất, raw event INSERT/UPDATE/ended hoặc đo độ trễ, ghi nhận riêng; báo cáo chu kỳ mới chưa mô tả trực tiếp các chi tiết này.
6. Từ 19/10/2026 người dùng đã duyệt UART/TFT hướng A và cho triển khai/debug/testing với COM7/ST-Link. Xem [file09](09_UART_TFT.md) và [nhật ký kiểm chứng](../../STM32_HienBill/doc/05_Kiem_Chung.md). MQTT/dock/RF/loa vẫn hoãn; chu kỳ phần mềm trước không là bằng chứng hardware mới.

## 5. Ngoại lệ tối thiểu cho app

| Trường hợp | Xử lý đơn giản |
|---|---|
| Nhấn lặp | Nút pending; backend idempotent payment/receive/done/complete |
| REST/Auth lỗi | Chỉ báo, chặn request cần commit; refresh token hoặc đăng nhập lại, không secret fallback |
| Realtime ngắt nhưng REST sống | Báo mất live updates, rejoin+snapshot/Refresh có chủ đích |
| Payment timeout chưa rõ commit | Đóng băng UUID/payload, gửi/read lại cùng xác nhận, không tạo lần mới |
| Client restart | Đọc lại các đơn committed; không hứa phục hồi draft/unknown UUID RAM |
| Admin thoát phiên | Hết quyền admin, về POS hợp lệ hoặc login POS, draft còn |
| Snapshot/event cũ | Đọc lại/version, không overwrite tiến trình mới hoặc queue/replay |

Không đào sâu multi-POS/server, offline/local DB, recovery phân tán, exceptional menu price changes, thẻ/rung logs hoặc tổng doanh thu.

## 6. Còn chưa thực hiện/cần cụ thể hóa

- Người dùng đã xác nhận **một chu kỳ UI đầy đủ**: Java xác nhận nhận tiền → Android tự động cập nhật đơn → nhân viên bếp Làm xong → Java Đã giao món/Hoàn tất. Đây là bằng chứng người dùng về luồng bình thường, bổ sung cho board đã quan sát và các kiểm tra backend/Java trước đó; không phải trợ lý tự chạy lại hoặc bộ test tự động mới.
- Java/Android đã resolve và compile các dependency pin. Android build bằng JDK21.0.9, bytecode target17; minSDK26/compileSDK35/targetSDK35, chạy login quan sát trên emulator API36. Đây không phải proof mọi phiên bản Android hoặc thiết bị thật.
- Android hiện có **APK debug**, chưa có bản release ký để phân phối/store. Java chạy qua Maven/JDK21, chưa đóng gói installer/JRE. Reset mật khẩu và ký phát hành là thao tác operator, không đưa mật khẩu/signing secret vào source/chat.
- Còn nghiệm thu các tình huống lỗi/lifecycle và chức năng ngoài chu kỳ bình thường, không còn yêu cầu chứng minh lại cơ bản nhận đơn → làm xong → hoàn tất hai app. Không gọi báo cáo một chu kỳ là benchmark hoặc Android unit tests PASS; `testDebugUnitTest` ban đầu vẫn NO-SOURCE.
- MQTT/dock/RF/sensor/return session vẫn tương lai; UART/TFT mở riêng theo quyết định 19/10, không prerequisite nghiệp vụ hai app.

## 7. Smoke Java đã quan sát

- `powershell -NoProfile -ExecutionPolicy Bypass -File .\run-pos.ps1 -Action build` từ `MayPos/java-pos`: **BUILD SUCCESS, 8 tests PASS**. Kiểm thử giữ snapshot tên/giá khi cùng mã món thêm lại, unknown retry cùng UUID/payload, khóa nháp pending/paid, kết quả sai UUID, sửa sau từ chối rõ ràng và các giới hạn lượng/tổng/món/Unicode note. Sau tách CLI sang `Launcher`, compile 9 source files thành công; đóng gói lại `target/java-pos-1.0.0.jar` bằng `mvn package -DskipTests` (không chạy lại CartTest không thay đổi).
- Harness tạm mở **Stage JavaFX thật** bằng chính `PosWindow`, thao tác nút Đăng nhập: không có mật khẩu lưu sẵn, thiếu mật khẩu bị chặn trước HTTP, email bếp bị chặn ở POS. JavaFX chạy/đóng exit0; screenshot màn hình đã quan sát, tiếng Việt/font/CSS hiển thị. Harness không thay client bằng mock và không ghi dữ liệu cloud.
- Launcher sản phẩm `-Action run` đã mở cửa sổ native MayPos thật; gửi thao tác đóng cửa sổ bình thường, JavaFX/Maven launcher **exit0**, không forced kill.
- `-Action check`: Java gọi project Auth health **HTTP200**, **BUILD SUCCESS/exit0**. Đã sửa lỗi CLI probe từng giữ JavaFX thread sau khi trả kết quả bằng entry point Java thuần; không khởi động GUI cho health probe. Không đọc/ghi đơn trong lệnh này.
- Giới hạn của smoke Java ban đầu: không chạy payment/admin/history UI hoặc Realtime JWT. Sau đó ảnh người dùng bổ sung proof tạo đơn; lỗi Realtime trong ảnh là **lịch sử trước bản sửa đã xác nhận ở mục8**, không phải lỗi chưa xử lý hiện tại. Hosted 25 workflow PASS vẫn là bằng chứng backend, không thay nghiệm thu hai bề mặt.


## 8. Sửa lỗi Realtime và nhãn thanh toán

- Trước sửa: probe dùng `SupabaseClient` với phiên POS thật nhận “Không kết nối được cập nhật trực tiếp (HTTP 401)”; không tạo đơn hoặc ghi database khi chẩn đoán.
- Sửa `RealtimeSubscription`: public key xác định project ở URL/header handshake; user JWT chỉ ở thông điệp join/refresh theo giao thức. Không nới RLS, không dùng service_role, không đổi key/schema.
- **Sau sửa — hosted POS thật PASS:** người vận hành nhập mật khẩu riêng trong hộp thoại trên máy; `SupabaseClient.login` thành công, subscription nhận join chấp nhận và phát `SNAPSHOT_SIGNAL`; unsubscribe/logout, probe exit0. Không lưu mật khẩu/token hoặc gửi vào chat; không ghi database/nghiệp vụ. Một lần nhập đăng nhập bị từ chối không tới bước WSS, lần nhập tiếp theo đã hoàn tất kiểm tra.
- Giới hạn của probe sửa lỗi lúc đó chỉ là join/snapshot signal, không tự chứng minh cả vòng đời đơn. **Báo cáo người dùng mới tại mục11 đã bổ sung chu kỳ hai UI bình thường thành công**; vẫn chưa kiểm thử riêng từng raw event INSERT/UPDATE/ended, heartbeat dài hạn hoặc reconnect.
- `mvn --batch-mode verify`: **11 tests, 0 failure/error/skipped; BUILD SUCCESS**. Server WebSocket loopback thực kiểm tra gateway từ chối Bearer upgrade, join được/từ chối, INSERT/UPDATE kể cả ended kích hoạt snapshot, binding khác bị bỏ qua, HTTP401 được hiển thị mà không lộ dữ liệu nhạy cảm. Local protocol regression không phải hosted event-delivery proof.
- Ảnh mới của người dùng: `DH20261015-0003`, 1 × Mì tôm, 10.000đ, bill đã thanh toán nhưng nút còn “Đang xác nhận…”. Đã sửa nhãn PAID thành “Đã thanh toán”, vẫn disabled. Smoke JavaFX thật với fixture trạng thái RAM quan sát nhãn pending→paid, không gửi payment RPC hoặc ghi dữ liệu.


## 9. Triển khai Android bếp

- Source mới: `MayPos/android-kitchen`, application ID `vn.maypos.kitchen`. Kotlin2.1.20/Compose BOM2025.04.01, AGP8.9.2/Gradle8.11.1, supabase-kt3.1.4 cộng đồng/Ktor3.1.2/OkHttp; minSDK26, compile/target35. Gradle chạy bằng JDK21.0.9 trên máy hiện tại, bytecode Java/Kotlin target17; Gradle JDK17 hoặc21 được hướng dẫn.
- Đã triển khai Auth memory-only, projection không tiền, nhận tự động sau full snapshot/board-frame sẵn sàng, làm xong có xác nhận, hai nhóm Đang làm/Chờ giao, pending/error theo mã đơn, manual refresh, version/session/foreground guards và Realtime progress-only. UI điện thoại dùng tab, màn hình rộng từ840dp hai cột.
- `:app:assembleDebug` **BUILD SUCCESSFUL**; APK `android-kitchen/app/build/outputs/apk/debug/app-debug.apk` đã cài thành công và `MainActivity` mở thật trên AVD `MayPosKitchen_API36` (Android16/API36 x86_64). Đã quan sát login tiếng Việt/mật khẩu ẩn/tài khoản bếp cố định, không có phiên lưu sẵn. Lệnh unit-test ban đầu NO-SOURCE, **không có kết quả Android tests PASS**.
- APK assets chỉ có `client-config.json` public; không đóng gói migration/test tooling. Password/JWT/refresh token RAM, SDK logs tắt; không SharedPreferences/Room/token file hoặc service_role. Socket guard riêng theo SDK3.1.4 giới hạn transport/lifecycle; SDK xử lý Phoenix/Postgres/heartbeat, không protocol engine thứ hai.
- Người dùng đã cho phép nhận các đơn đang chờ và làm xong **một đơn**, không hoàn tất phía POS; đã chọn máy giả lập. Quyền này không tự là kết quả. Ở lần kiểm tra ban đầu app còn màn hình login; **lượt rà soát mới đã quan sát được board đang đăng nhập**, nên không tiếp tục ghi “chờ mật khẩu” như tình trạng hiện tại.
- **Bằng chứng UI Android mới:** trên `emulator-5554`/AVD API36, board báo **Trực tiếp**, lần đồng bộ hiển thị `12:04:02`, hai nhóm **Đang làm (2)** và **Chờ giao (1)**. `DH20261015-0003` và `DH20261015-0004` hiển thị “Đã nhận · Đang làm”; mở tab Chờ giao thấy `DH20261015-0002`, 7 × Mì tôm, “Đã xong · Chờ thu ngân”. Đã quan sát screenshot/cây UI thật, không nhập lại mật khẩu hoặc gửi lại RPC nhận/xong để xác nhận.
- Giới hạn của lượt rà soát UI lúc đó: chỉ đọc/chuyển tab, không thực hiện login/receive/done/complete để xác nhận. Sau lượt này, người dùng đã tự kiểm thử và xác nhận chu kỳ hai app đầy đủ (mục11); không giữ giới hạn lịch sử này thành nhận định “chưa có luồng hai app” hiện tại. Raw event/reconnect/rotation/process death vẫn cần bằng chứng riêng.


## 10. Checklist nghiệm thu phần mobile còn lại

Luồng bình thường đã được người dùng xác nhận ở mục11; không lặp lại chỉ để xác nhận. Bảng dưới giữ tiêu chí chi tiết và giới hạn cho **các đợt kiểm tra bổ sung nếu cần**, không phải tất cả còn chưa làm. Việc từng request, thao tác nhấn lặp, giữ draft hoặc removal UI đã được chứng kiến hay chưa phải phân biệt với báo cáo một chu kỳ thành công; không yêu cầu gửi mật khẩu vào chat.

| Bước | Thao tác và quan sát cần có | Giới hạn thay đổi dữ liệu |
|---|---|---|
| Đăng nhập | Tài khoản `kitchen` vào board; đọc đúng projection món/lượng/ghi chú, không giá hoặc tổng | Auth và API đọc; khi board sẵn sàng có thể bắt đầu nhận tự động |
| Tự nhận | Board đã có full snapshot, app foreground; mốc nhận được RPC lưu và Java đọc thấy đúng mã đơn; Làm xong chỉ bật sau nhận | Tự nhận **tất cả đơn đang chờ** trong snapshot; cần báo rõ trước đăng nhập |
| Làm xong | Chọn/báo mã **một đơn**, xác nhận; pending khóa nhấn lặp, chỉ chuyển Chờ giao sau kết quả/readback xác nhận | Chỉ một RPC xong theo mã đơn đã chọn trong phạm vi cho phép |
| POS cập nhật | POS đang mở nhận được tiến trình của đúng đơn mà không cần tạo lại bill; bill nháp khác không đổi | Chỉ quan sát/đọc, không tự hoàn tất |
| Kết thúc phục vụ | Người dùng đã xác nhận Java “Đã giao món, hoàn tất”; việc Android bỏ đơn khỏi board chưa được mô tả riêng | Không thực hiện lại complete hoặc sửa đơn khác để xác nhận; quyền cũ không POS complete là giới hạn của lượt trợ lý trước, không phủ nhận thao tác người dùng đã làm |
| Foreground/rotation | Đưa app về nền rồi mở lại, xoay màn hình; phiên còn trong RAM được giữ, snapshot mới đọc lại, không nhận/xong lặp ngoài ý muốn | RPC đã gửi có thể đã commit; không coi hủy UI là rollback |
| Mất/kết nối lại | Live badge phản ánh thật, REST Refresh vẫn dùng nếu HTTP còn; rejoin rồi snapshot, không tự phát lại ý định Làm xong | Không tạo queue offline; không cần thêm dữ liệu thử |
| Đăng xuất/process death | Board/phiên cục bộ được xóa; mở lại sau process death phải đăng nhập, đọc đơn committed từ server | Không hứa revoke server thành công nếu logout đang mất mạng |
| Thiết bị/giao diện | Phone tab; từ840dp và fontScale≤1.3 hai làn; mỗi làn grid adaptive; chữ lớn dùng tab, ghi chú dài/tiếng Việt/IME | UI fixture phone/tablet/font150% ở mục12; không thay proof thiết bị thật, toàn bộ minSDK26+ hoặc phiên hosted |

Ghi mỗi kết quả kèm mã đơn, loại bằng chứng, môi trường và giới hạn; không ghi password/JWT/header nhạy cảm. Nếu còn ở login hoặc chưa nhập mật khẩu thì để trạng thái **chờ operator xác thực**, không suy đoán lỗi Auth/Realtime.


## 11. Chu kỳ POS bếp POS đã được người dùng xác nhận

**Kết quả: người dùng xác nhận một chu kỳ nghiệp vụ bình thường hoàn chỉnh đã kiểm thử thành công trên Java POS và Android bếp.** Nguồn là báo cáo trực tiếp trong cuộc trao đổi, không phải trợ lý tự chạy lại hoặc bổ sung kết quả vào các bộ test cũ.

```mermaid
flowchart LR
    POS1["Java POS: xác nhận nhận tiền"]
    BEP1["App bếp: tự động cập nhật đơn"]
    BEP2["Nhân viên bếp: Làm xong"]
    POS2["Java POS: Đã giao món, hoàn tất"]
    POS1 --> BEP1 --> BEP2 --> POS2
```

Chu kỳ xác nhận phần tích hợp nghiệp vụ **POS → bếp → POS** trong điều kiện kiểm thử bình thường; không còn chỉ có source/build, trạng thái UI rời rạc hoặc probe join. Không gán chu kỳ này cho `DH20261015-0002`, `0003`, `0004` hay mã khác: người dùng chưa cung cấp mã đơn/số tiền/thời điểm/thiết bị cụ thể cho lần kiểm thử này, không cần hỏi lại những metadata đó để ghi tiến độ.

**Giới hạn của chu kỳ phần mềm trước:** chưa có trace riêng từng event/reconnect/ended, đo latency/heartbeat/lifecycle/retry/layout/admin/lịch sử hoặc removal Android sau complete; không tự đánh dấu PASS. Kết quả UART/TFT mới không gộp vào chu kỳ này, xem [nhật ký firmware](../../STM32_HienBill/doc/05_Kiem_Chung.md). MQTT/dock/RF/loa/release/tải vẫn cần bằng chứng riêng.

Không chạy lại login, nhận/xong/complete, SQL migration hoặc tạo/xóa đơn để “xác nhận” quan sát người dùng. Không đổi các số kiểm tra đã ghi nhận (37 SQL, 17+25 hosted, 11 Java); đây là **một báo cáo kiểm thử thủ công end-to-end mới**, không tăng số unit tests. Giới hạn “không POS complete” trước đây chỉ áp dụng cho lượt thao tác của trợ lý, không phủ nhận việc chủ hệ thống đã tự hoàn tất chu kỳ; báo cáo này cũng không mặc nhiên cấp quyền cho trợ lý thực hiện thêm ghi dữ liệu trong tương lai.

## 12. Thiết kế lại UI Android Bếp theo theme chung

### Phạm vi và quyết định

- Nghiên cứu giao diện KDS đang được hãng hướng dẫn sử dụng, có xem ảnh:
  [Toast](https://dev.toasttab.com/doc/platformguide/platformKDSOverview.html),
  [Square](https://squareup.com/us/en/point-of-sale/restaurants/kitchen-display-system),
  [Lightspeed](https://k-series-support.lightspeedhq.com/hc/en-us/articles/22708154090267-Using-the-Kitchen-Display-System-2-0).
  Không có bằng chứng xếp hạng “top trending”; chỉ áp các mẫu phù hợp nghiệp vụ.
- `KitchenTheme.kt` là theme/token/type/shape; `KitchenApp.kt` collect StateFlow,
  nối callback với `KitchenScreen(state, callbacks)`. Không đổi ViewModel,
  repository, models, MainActivity, Auth/API/SQL hoặc ready-frame semantics.
- Xanh ngọc thống nhất với POS, hổ phách Chờ giao, trung tính chưa xác nhận nhận.
  Header gọn/menu tài khoản, WSS badge tách giờ HTTP. Card cao theo nội dung,
  lượng24sp/tên20sp/note đầy đủ, CTA56dp; pending/unreceived khóa nút,
  ready không có done/complete. Menu đăng xuất có xác nhận/hủy rõ.
- Android giữ safeDrawing/IME/rotation; phone hoặc fontScale>1.3 dùng tab,
  từ840dp chữ thường dùng hai làn; grid adaptive trong từng làn, không áp
  fullscreen/kích thước px cố định của Java vào Android.

### Build và device smoke đã quan sát

`:app:assembleDebug` **BUILD SUCCESSFUL**. APK debug đã cài thành công trên
`emulator-5554`, AVD `MayPosKitchen_API36` (Android16/API36 x86_64).
Compile/target SDK vẫn35, min26; không gọi emulator API36 là proof mọi thiết bị.

Runner instrumentation tạm mở MainActivity thật, sau đó dựng renderer Compose
thật bằng state fixture RAM. Callbacks chỉ ghi nhận ý định cục bộ, không nối
Auth/RPC; không nhập mật khẩu, đăng nhập hosted hoặc sửa đơn thật. 12 đơn fixture
gồm đã nhận, chưa nhận và chờ giao; nội dung có tên dài/ghi chú tiếng Việt.

| Cấu hình emulator override | Logical / font | Kiểm tra smoke PASS |
|---|---|---:|
| 720×1280px, density320 | 360×640dp /100% | 33 |
| 1920×1200px, density240 | 1280×800dp /100% | 31 |
| 720×1280px, density320 | 360×640dp /150% | 33 |

**Tổng97 kiểm tra PASS**, bao gồm các thao tác chạm; không tăng bộ unit tests.
Không chạy unit-test NO-SOURCE để biến thành kết quả PASS. Đã thao tác/quan sát:

- Login thật render; tabs phone/chữ lớn và hai heading làn tablet.
- Ready-frame callback nhận toàn bộ12 mã đơn, kể cả tab/card chưa hiện,
  sau frame; không chuyển auto receive sang lazy card.
- Mã/tên dài/note đầy đủ, số lượng tách tên; cuộn board đến CTA/cuối phiếu.
- Làm mới phát callback riêng; badge Trực tiếp và giờ HTTP Việt Nam độc lập.
- Bấm Làm xong mở xác nhận đúng mã, Hủy không phát done; xác nhận phát đúng mã.
  Pending khóa nút; đơn chưa có mốc nhận cũng không được làm xong.
- State fixture xong chuyển Chờ giao, không còn done CTA; nêu rõ POS giao/hoàn tất.
- Mất WSS vẫn giữ giờ snapshot HTTP; render lỗi/rỗng có hướng Làm mới.
- Menu tài khoản/Đăng xuất, Hủy giữ phiên, xác nhận phát một callback logout.

Đã xem ảnh UI trên cả ba cấu hình; chữ150% bọc hàng và phiếu dài cuộn được,
không ép nhỏ chữ để vừa card. Màu token tính toán riêng: trắng/Primary4,90:1,
Deep/PrimarySurface10,40:1; badge chữ nhỏ trên jade dùng Deep thay Primary.
Không gọi phép tính này là nghiệm thu toàn bộ khả năng tiếp cận.

Ảnh fixture lưu trong repo:
[login](images/android-kitchen-ui/phone-login.png),
[phone board](images/android-kitchen-ui/phone-board.png),
[tablet board](images/android-kitchen-ui/tablet-board.png),
[font150%](images/android-kitchen-ui/largefont-board.png),
[xác nhận](images/android-kitchen-ui/phone-confirm.png),
[chờ giao](images/android-kitchen-ui/phone-ready.png),
[mất trực tiếp](images/android-kitchen-ui/phone-disconnected.png),
[lỗi/rỗng](images/android-kitchen-ui/phone-empty-error.png).

Runner/source/Gradle override và APK instrumentation tạm được dọn sau proof;
APK sản phẩm không có fixture, bypass Auth hoặc chế độ demo. Cấu hình màn hình/
font/rotation emulator được trả về thông số trước smoke. Build/cài lại APK
sản phẩm và mở màn hình đăng nhập thật sau khi bỏ harness.

**Chưa nghiệm thu từ đợt UI này:** JWT/Auth/RPC/Realtime hosted mới, receive/done
commit thật, mọi event/reconnect, removal sau POS complete, rotation/IME/lifecycle
với phiên thật, process death, qty/note ở mọi giới hạn tối đa, TalkBack, thiết bị
vật lý và phát hành release. Bằng chứng happy path người dùng ở mục11 giữ nguyên.

Sau dọn harness: build `:app:assembleDebug` **BUILD SUCCESSFUL**, `adb install -r`
Success, `am start -W vn.maypos.kitchen/.MainActivity` **Status: ok / COLD**.
Đã chụp/xem [login APK sản phẩm](images/android-kitchen-ui/product-login.png):
tài khoản `bep@gmail.com`, mật khẩu trống, không còn fixture authenticated.
Đây là màn hình sản phẩm thật, khác các ảnh board fixture phía trên.

## 13. Tối ưu mật độ card và cỡ chữ Android Bếp

Theo ảnh người dùng: card/font còn lớn, cần đọc nhiều thông tin hơn. Giữ palette,
API/ViewModel/receive/done hiện có; không chạy lại các đơn thật trong ảnh.

- Header gọn hơn; tab48dp, khoảng card10dp; mã18sp/status cùng hàng, tên16sp/
  line22sp, lượng20sp, metadata12sp, note14sp. Không cap font scale hoặc cắt nội dung.
- Đầu phiếu giữ giờ thanh toán/ngày, thêm giờ nhận và xong từ các mốc thật,
  timezone Việt Nam. Chân phiếu có tổng món/số dòng, nút Làm xong48dp bên phải.
- Ready bỏ câu hướng dẫn dài lặp; câu gọn vẫn nêu thu ngân hoàn tất tại POS.
  Phiếu cao theo nội dung; tên dài/note cuộn board, không vùng cuộn lồng.

`:app:assembleDebug` BUILD SUCCESSFUL; APK cài thành công vào emulator API36.
Smoke instrumentation tạm dùng renderer thật, state/callback fixture RAM, không
đăng nhập hoặc gọi RPC hosted. Dữ liệu mô phỏng hình dạng mã/tên trong ảnh nhưng
không đọc/sửa các đơn thật đó.

| Cấu hình | Kiểm tra smoke PASS |
|---|---:|
| 1080×2340px / density440 ≈393×851dp, font100% | 27 |
| Cùng kích thước, font150% | 21 |
| 1920×1200px / density240 =1280×800dp, font100% | 20 |

Tổng **68 kiểm tra PASS**, gồm thao tác chạm, không phải68 unit tests.
Đã kiểm tra cả3 nút của3 phiếu ngắn nằm đủ trong viewport phone, chiều cao
touch target≥48dp; tổng lượng/dòng và giờ nhận/xong đúng fixture/timezone.
Đã thử xác nhận/hủy Làm xong đúng mã, pending/unreceived khóa nút, ready không
có done CTA, full projection ready-frame vẫn nhận đủ5 mã kể cả phiếu ngoài view.
Tên dài/note/qty9999 và CTA cuối phiếu vẫn truy cập được với chữ150%;
tablet vẫn hai làn. Không suy kết quả này thành mọi dữ liệu/layout đều đã nghiệm thu.

Ảnh đã xem:
[phone3 phiếu](images/android-kitchen-ui/compact-phone-board.png),
[chờ giao](images/android-kitchen-ui/compact-phone-ready.png),
[tên/note dài chữ150%](images/android-kitchen-ui/compact-largefont-long-ticket.png),
[tablet](images/android-kitchen-ui/compact-tablet-board.png).
Ảnh là fixture cục bộ, không phải dữ liệu hosted; xem ảnh PNG gốc khi đánh giá
chữ, không lấy thumbnail thu nhỏ làm bằng chứng font bị mất ký tự.

Harness/source/APK test tạm được dọn sau smoke, build/cài lại APK sản phẩm.
Emulator được trả lại size/density/font/rotation trước smoke; không đổi cỡ chữ
hệ thống thiết bị của người dùng để né lỗi layout. Không nghiệm thu hosted mới,
TalkBack, mọi độ dài tối đa, mọi API/thiết bị hoặc phiên release từ đợt này.

Sau dọn harness: `:app:assembleDebug` BUILD SUCCESSFUL, cài APK sản phẩm Success,
MainActivity mở COLD với Status: ok. APK sản phẩm không chứa runner/fixture;
không nhập mật khẩu hoặc gửi request nghiệp vụ hosted trong lượt này.

## 14. Tích hợp UART/TFT ngày 19/10/2026

Người dùng duyệt hướng A; tài liệu được cập nhật trước code. Java đã có jSerialComm2.11.2 và production projection/transport; firmware STM32F411CEU6 đã build Makefile/CubeIDE, nạp và verify ST-Link. `mvn verify` đạt21 tests (10 UART/projection mới), SerialSmoke nhận ACK thực trên COM7; JavaFX thật với giỏ RAM/loopback đạt19 kiểm tra, không Auth/ghi hosted. Đã kiểm tra protocol lỗi/Unicode/biên trên MCU, timeout đọc RAM qua ST-Link, cổng bận rồi phục hồi và100 cập nhật trang.

Nguồn bằng chứng và giới hạn duy nhất: [nhật ký firmware](../../STM32_HienBill/doc/05_Kiem_Chung.md); sử dụng theo [file09](09_UART_TFT.md). Không cộng smoke UI vào số unit tests hoặc chu kỳ hosted trước. Chưa có ảnh TFT vật lý để xác nhận offset/rotation/màu/dấu, chưa thử USB unplug/mất nguồn thật hay vận hành nhiều giờ. Dock/RF/thẻ/loa vẫn hoãn; Supabase/RPC/Android không bị thay đổi bởi nhánh này.

