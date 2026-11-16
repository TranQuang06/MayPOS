# 05. Kiểm chứng triển khai và các bước còn lại

[Chỉ mục](README.md) · [Setup/schema/smoke](../supabase/README.md).

**Cập nhật sửa lỗi Realtime:** probe Auth POS nhập mật khẩu riêng đã tái hiện handshake **HTTP401** khi gửi JWT vào HTTP `Authorization`; handshake chỉ public key mở được. Đã bỏ header JWT ở WebSocket upgrade, giữ JWT trong `phx_join` và `access_token`; REST vẫn dùng JWT bình thường. Bản sửa build thành công, **11 tests PASS** (8 cart + 3 WebSocket protocol/gateway), có HTTP401 an toàn không lộ token. Kết quả probe authenticated sau sửa ghi ở mục08; các ghi nhận “chưa rõ nguyên nhân” bên dưới là ảnh trước chẩn đoán.

**Bằng chứng happy path thủ công đã ghi nhận:** người dùng xác nhận đã kiểm thử thành công **một chu kỳ nghiệp vụ đầy đủ trên hai app**: Java xác nhận nhận tiền → bếp tự động cập nhật đơn → bếp Làm xong → Java “Đã giao món, hoàn tất”. Luồng bình thường với xác nhận tiền thủ công không còn ở trạng thái chưa kiểm chứng; phạm vi và phần còn lại tại [mục11](#11-chu-kỳ-pos-bếp-pos-đã-được-người-dùng-xác-nhận). Không chạy lại để xác nhận báo cáo này; không suy đây là kết quả tự thanh toán SePay.

**UI Bếp mới:** theme POS–Kitchen thống nhất đã build và smoke trên emulator
phone/tablet/font150%, 97 kiểm tra fixture PASS tại [mục12](#12-thiết-kế-lại-ui-android-bếp-theo-theme-chung).
Đây là bằng chứng bề mặt Compose và callback cục bộ, không phải 97 unit tests,
Auth/RPC hosted hoặc chạy lại chu kỳ đã được người dùng xác nhận.

**Triển khai mới ngày 04/11/2026:** sau mốc docs-only §15, người dùng cho sửa Java/ESP32. Đã có mã, Java build32 tests/local smoke46 và firmware build thành công, native core PASS; nguồn kết quả/giới hạn tại [§16](#16-triển-khai-java-và-esp32-ngày-04112026). Chưa phần cứng/SePay live/chu kỳ tự thanh toán tới bếp thật. §1–14 giữ bằng chứng lịch sử, không dùng kết quả cũ thay luồng mới.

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
6. Nhánh UART/TFT mở19/10; nhật ký TFT cũ từng được dẫn tại `STM32_HienBill/doc/05_Kiem_Chung.md` nhưng file không có trong cây hiện tại, không dùng làm nguồn nạp v3. Triển khai Java/loa04/11 ở §16 là lịch sử; tiền thật v1 ở §19, discovery Java/ESP32/TFT F103 theo yêu cầu11/11 ở §20 và [file09](09_UART_TFT.md). Người dùng chọn thử/nạp board sau. MQTT/dock/RF hoãn, chu kỳ thủ công không tự nghiệm thu hardware mới.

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

**Giới hạn của chu kỳ phần mềm trước:** chưa có trace riêng từng event/reconnect/ended, đo latency/heartbeat/lifecycle/retry/layout/admin/lịch sử hoặc removal Android sau complete; không tự đánh dấu PASS. Nhật ký TFT cũ `STM32_HienBill/doc/05_Kiem_Chung.md` hiện không có file để đối chiếu, không gộp kết quả TFT vào chu kỳ này. Java/ESP32 §16 là lịch sử local; proof tiền thật v1 sau đó ở §19 và discovery ở §20, không được suy từ happy path thủ công. MQTT/dock/RF/release/tải vẫn cần bằng chứng riêng.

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

**Nguồn lịch sử TFT trước v3/discovery:** nhật ký `STM32_HienBill/doc/05_Kiem_Chung.md` từng được dẫn nhưng hiện không có file để đối chiếu; giữ các kết quả kể trên đúng nhãn lịch sử, không dùng làm proof F103 hiện tại. [File09](09_UART_TFT.md)/§20 trỏ đúng source v3 và bằng chứng mới. Không cộng smoke UI vào unit tests/chu kỳ hosted. Các mốc thiếu ảnh TFT vật lý/USB unplug/mất nguồn/vận hành nhiều giờ ở lịch sử không được tự đổi PASS; dock/RF hoãn, Supabase/RPC/Android giữ nguyên. Thiết kế loa04/11 thời điểm này chưa là proof v1/nhận dạng hiện hành.

## 15. Thiết kế hai phương thức và loa tích hợp ngày 04/11/2026 — docs-only

**Mốc lịch sử docs-only trước triển khai:** §15 giữ thiết kế/kế hoạch ban đầu, không giới hạn quyền hiện tại hoặc chứng minh v1/discovery mới. §16–18 là triển khai cũ, §19 User APIv1/wire2, §20 discovery Java/ESP32/TFT F103. Chuẩn hiện hành: [luồng hai phương thức](../../doc/05_Luong_Nghiep_Vu_Trang_Thai_Don.md), [loa](../../doc/08_Loa_Chuyen_Khoan.md), [UART](../../doc/07_Giao_Tiep_He_Thong.md#125-javaesp32-loa-hợp-đồng-uart-v2-cho-sepay-v1), [discovery](../../doc/07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026), [kế hoạch](../../doc/12_Ke_Hoach_Tich_Hop_Danh_Gia.md). Các hàng v2 bên dưới là lịch sử, không đổi thành kết quả v1.

### Hợp đồng cần kiểm chứng khi được giao riêng

- `TIEN_MAT` giữ nút thu ngân xác nhận; `CHUYEN_KHOAN` không có nút xác nhận tiền/override thủ công. Chỉ một bill chờ, khóa snapshot/tổng/`ma_xac_nhan`; phiên/phương thức/ID giao dịch ở client RAM, không schema/RPC mới hoặc cột phương thức đã lưu.
- ESP32 lấy baseline SePay và mốc mở tin cậy trước báo sẵn sàng. Java chỉ tự RPC hiện có với một giao dịch tiền vào mới đúng tài khoản, đúng phiên, `>=` tổng; dành riêng transaction trước RPC. Không cộng dồn, chuyển dư sang bill sau hoặc tự hoàn.
- Không mã bill khách phải nhập; session/transaction ID chỉ nội bộ/chống lặp. Tiền người khác đủ lớn trong phiên có thể bị ghép nhầm, là rủi ro người dùng chấp nhận, không phải đối soát danh tính.
- Sau nhận tiền kể cả chưa đủ, chặn hủy/chuyển tiền mặt. Trước nhận cần đóng phiên rõ; unknown giữ khóa. RPC unknown giữ UUID/snapshot/transaction và chặn bill mới/hủy/chuyển tiền mặt, đối chiếu/retry cùng danh tính.
- ESP32 + USB-UART cổng cấu hình riêng + MAX98357A I2S/loa; không TFT/QR trong khối loa, không đổi STM32/TFT COM7. Wi-Fi và dự kiến SePay cấu hình từ Java qua UART; ESP32 NVS chỉ cấu hình/mốc audio, session/ID chờ ACK ở RAM. Không nhầm với Auth Java hoặc dock RAM-only.
- SePay API v2 đã chọn theo [nguồn official được ghi ở file08 gốc](../../doc/08_Loa_Chuyen_Khoan.md#3-sepay-và-mã-tham-khảo); `.ino` v1 chỉ tham khảo. Polling 6 giây và default giao thức là thiết kế, không phải timing đã đo. Token ngân hàng không sang Supabase/bếp; backend vẫn năm bảng, `ma_the=NULL`, bill/detail/progress nguyên tử và bếp chỉ nhận sau RPC commit.

### Ma trận dự kiến — tất cả chưa thực hiện

| Tình huống | Điều kiện/kết quả mong đợi cần quan sát khi được kiểm chứng |
|---|---|
| Tiền mặt / chuyển khoản | Tiền mặt chỉ RPC sau nút xác nhận; chuyển khoản không có nút này, một bill chờ và snapshot/tổng/UUID không đổi |
| Baseline thất bại hoặc giờ không tin cậy | Không báo sẵn sàng chuyển, không tự gọi RPC hoặc nhận lịch sử thành tiền mới |
| Một khoản đủ / dư | Một giao dịch mới đúng tài khoản/phiên tự đủ tổng được dành riêng trước RPC; chỉ một bill committed, dư không trả bill sau/không tự hoàn |
| Một khoản thiếu / nhiều khoản nhỏ | Không RPC và không cộng dồn dù tổng các khoản bằng bill; sau nhận khoản nhỏ vẫn khóa hủy/chuyển tiền mặt, chờ một khoản mới tự đủ toàn bộ tổng |
| Giao dịch cũ / tiền ra / sai tài khoản | Baseline, mốc mở, chiều tiền/tài khoản loại đúng ứng viên; không RPC do các khoản bị loại |
| ID trùng / hai ID cùng thời gian | Dedup bằng ID không chỉ ngày giờ; xử lý từng ID khác nhau, chỉ một khoản thắng và không dùng lại cho bill sau |
| Burst / nhiều trang | Đọc đủ API v2, không chỉ bản ghi mới nhất; không nâng cursor trước đủ trang, không bỏ khoản đủ ở giữa/trang sau hoặc dùng lặp ID |
| Mất Wi-Fi/API | Giữ phiên/bill/UUID/snapshot và báo gián đoạn; khi còn phiên, reconnect đọc bù mọi giao dịch liên quan đúng cửa sổ phiên, không mở bill mới |
| Mất USB-UART, hai bên chưa restart | Giữ boot/session, handshake và đọc bù đúng phiên/ID; event gửi lại không thanh toán lặp, không chiếm COM7 TFT |
| Restart Java hoặc ESP32 | Mất phiên/đổi boot chặn auto, kiểm tra thủ công ngoài luồng auto; không tái tạo phiên từ giao dịch mới nhất hoặc tự dùng tiền cũ cho bill mới, không hứa recovery/exactly-once |
| Hủy/đổi tiền mặt cạnh tranh tiền tới | Trước nhận chỉ đóng sau đối chiếu và kết quả rõ; xử lý event trước kết quả đóng. Nếu đã nhận kể cả thiếu thì chặn hủy/đổi. Đóng unknown giữ khóa; khoản muộn/mơ hồ không áp bill sau, cần kiểm tra thủ công |
| RPC pending/unknown sau dành riêng | Giữ UUID/snapshot/transaction, không bill mới/hủy/chuyển tiền mặt, không dành khoản khác; chỉ retry/readback cùng danh tính. Nếu server đã commit nhưng mất response thì bếp có thể đã nhận dù Java còn UNKNOWN; đối chiếu phải xác nhận đúng một bill/tiến trình, không gửi thêm đơn bằng UUID mới |
| Audio/TTS lỗi hoặc không phát | Event vẫn gửi/xử lý độc lập, Java vẫn quyết định RPC khi hợp lệ; trạng thái audio riêng, tiếng loa/ACK không chứng minh thanh toán |
| Cấu hình/reboot NVS | Wi-Fi/cấu hình dự kiến SePay và mốc audio đúng phạm vi NVS, không lộ secret; reboot không tự phục hồi phiên tiền RAM hoặc coi mốc audio là đã thanh toán |

Trước triển khai riêng còn cần xác minh tài khoản/token/quota API v2, baseline/cursor/phân trang/giờ tin cậy, model ESP32/chân/nguồn UART–I2S, thư viện/nguồn giọng và giới hạn hàng đợi RAM. Khi được kiểm chứng, ghi môi trường, mốc mở/đóng, session/transaction ID đã che dữ liệu nhạy cảm, UUID/snapshot, event, kết quả RPC có thẩm quyền và UI trước–sau theo root12; không ghi secret hoặc tạo bảng/log cloud thiết bị. Không lấy happy path manual §11, UI Kitchen 97/68 fixture, Java 11 tests/42 fullscreen fixture hay UART/TFT §14 làm kết quả của ma trận này.

## 16. Triển khai Java và ESP32 ngày 04/11/2026

### Phạm vi và mã đã hiện thực

Người dùng chốt hai bộ tài liệu, cho sửa `MayPos/java-pos/` và `ESP32_LoaThongBao/`, yêu cầu kiểm tra thư mục trước code và build trước khi đề nghị cắm board debug. Đã đọc cây thư mục/cấu hình: Java Maven/JDK21, ESP32 PlatformIO `esp32doit-devkit-v1` (template ban đầu). Không đổi SQL/migration, database hoặc Android; không ghi dữ liệu hosted.

- Java: `SpeakerProtocol`, `SpeakerService`, `PaymentCoordinator`; tích hợp `PosWindow`/`Cart`, dùng chung `Domain.sameSnapshot` với `SupabaseClient` để so snapshot không phụ thuộc thứ tự món/thang số tiền. Có GUI chọn phương thức, cổng loa riêng, provisioning Wi-Fi/SePay, trạng thái chờ/thiếu/unknown, khóa hủy/đổi/thoát và auto RPC sau dành riêng giao dịch.
- Firmware: UART JSON-LF/NVS/Wi-Fi/NTP, SePay v2 phân trang/cursor/cửa sổ đọc bù, nhận diện boot/session/ACK/retry, I2S MAX98357A và tiếng Việt qua Google public TTS/ESP8266Audio. Không TFT/QR hoặc gọi thẳng Supabase/bếp.
- UUID/snapshot/giao dịch dành riêng được giữ khi RPC chưa rõ, kể cả từ chối sau nhận tiền. Một giao dịch đủ tổng, không cộng dồn/tiền dư bill sau; rủi ro ghép nhầm theo số tiền vẫn được chấp nhận.

### Kết quả thực chạy

| Lớp | Lệnh/quan sát | Phạm vi chứng minh |
|---|---|---|
| Java | JDK21.0.9, Maven3.9.9: `mvn --batch-mode verify dependency:build-classpath -Dmdep.outputFile=target/runtime-classpath.txt` — **BUILD SUCCESS, 32 tests, 0 failure/error/skipped** | 21 tests trước + 8 điều phối thanh toán + 3 decoder loa; không phải hosted/ESP32 |
| JavaFX/HTTP/UART cục bộ | Harness tạm mở Stage/`PosWindow`, dùng `SupabaseClient` production tới HTTPS fixture loopback và transport byte injectable qua chính `SpeakerService` — **46 kiểm tra PASS, exit0** | GUI provisioning/xóa secret, tiền mặt xác nhận, mở phiên/khóa snapshot, cũ/trùng/thiếu/không cộng dồn/đủ/dư, dành riêng trước RPC, commit nhưng response lỗi/unknown và retry cùng UUID, đóng rõ trước đổi tiền mặt |
| Ngoại quan Java | Đã xem ảnh config, chờ và unknown trên desktop 1920×1017; sửa CSS phương thức bị khóa quá mờ rồi smoke lại | Phương thức đọc được khi disabled, tổng/CTA/trạng thái hiện trong khung; không phải mọi kích thước màn hình |
| Native firmware | Zig0.13 C++17 biên dịch và chạy `ESP32_LoaThongBao/test/core_smoke.cpp` — **PASS, exit0** sau đổi bộ đệm | Lõi thật: framing/time/baseline/no-sum/reserve/idempotent-commit/close-race/overflow; không phải Arduino/Wi-Fi/I2S runtime |
| Build firmware | PlatformIO Core6.2.0: `platformio run -e esp32doit-devkit-v1` — **SUCCESS**, tạo `firmware.bin`; RAM tĩnh **99.288/327.680 byte (30,3%)**, flash **1.079.453/3.145.728 byte (34,3%)** | Biên dịch/liên kết ESP32 thường, không cần PSRAM; chưa upload/heap runtime/TLS/I2S trên board |

Lần build firmware đầu gặp macro Arduino `word` trùng tên lambda ghép tiếng Việt; đã đổi thành `appendWord`. Lần liên kết tiếp báo DRAM tràn 66.192 byte; đã thu gọn cache/queue và dùng lại workspace thay vì đẩy nguyên buffers lên heap, tách lịch TLS/MP3. Giới hạn source/phiên bản/chân và kết quả build cuối theo [README firmware](../../ESP32_LoaThongBao/README.md); không coi việc sửa lỗi là proof heap runtime.

Harness Java dùng dữ liệu giả **chỉ trong fixture kiểm chứng ngoài repo**, không thêm chế độ demo, bypass Auth hoặc provider giả vào sản phẩm. Server fixture không có WebSocket nên nhãn Realtime báo HTTP426 đúng giới hạn; không sửa transport để giấu lỗi. Chạy harness từ classpath có cảnh báo JavaFX unnamed module nhưng **exit0**, không báo đó là nghiệm thu cách đóng gói module. Các lỗi fixture ban đầu (proxy `void write` và gửi hai provisioning trước ACK) đã sửa trong harness, không phải lỗi thanh toán sản phẩm. Không cộng 46 kiểm tra này vào 32 JUnit tests hoặc số backend/Android cũ.

### Bước debug phần cứng và giới hạn còn lại

- Chưa upload/chạy board trong lượt này. Chưa gọi SePay bằng token/tài khoản thực, chưa đo quota/độ trễ/heap/stack, chưa nghe loa, thử rút UART/mất Wi-Fi hoặc end-to-end chuyển khoản → hosted → Android thật.
- Build đã thành công; đã đề nghị người dùng cắm ESP32/USB–UART. `platformio device list --json-output` cuối lượt chỉ thấy **COM7 / Silicon Labs CP210x / VID:PID10C4:EA60**, trong tài liệu hiện có COM7 thuộc TFT. Chưa có xác nhận cổng mới là loa, nên **không upload hoặc chiếm COM7**. Cần nhận diện cổng ESP32 sau khi người dùng cắm/đối chiếu; không mở Serial Monitor và POS cùng cổng.
- Cấu hình Wi-Fi và SePay v2 từ GUI Java, nhập secret trực tiếp tại máy; chờ Wi-Fi/API sẵn sàng và baseline/mốc giờ tin cậy trước chuyển tiền. `bank_account_id` là UUID, không phải số tài khoản ngân hàng.
- Board build ESP32 DOIT DevKit V1; UART0 RX3/TX1. Sau sơ đồ người dùng 04/11, đã sửa chân I2S thành **DOUT25/BCLK26/LRCK27** (cấu hình trước đảo DOUT27/LRCK25). Thư viện `SetPinout(bclk,wclk,dout)` tương ứng `(26,27,25)`; tên `ESP8266Audio` không phải target ESP8266, thư viện có hỗ trợ ESP32. UART mức 3,3 V/GND chung; ampli VDD +5 V theo sơ đồ, VO+/VO− nối hai đầu loa, không VO− xuống GND. SD/GAIN theo module thực, chưa đo/kiểm chứng âm thanh.
- Google TTS cần Internet và gửi câu đọc/số tiền cho dịch vụ giọng nói, không token ngân hàng; lỗi audio không chặn event. Chứng chỉ nhà cung cấp và dịch vụ public có thể thay đổi, không có giọng offline/SLA.
- Phiên/transaction RAM không phục hồi durable sau restart. Khi LOST hoặc thiếu bằng chứng, kiểm tra ngân hàng và bill cloud thủ công ngoài auto; không giả xác nhận chuyển khoản, không tự tạo UUID mới để thoát unknown.
- Kiểm tra 28 tài liệu README/root/Java: 514 liên kết nội bộ, 149 anchor; không còn lỗi ở liên kết mới/anchor. Còn 33 tham chiếu lịch sử đến `STM32_HienBill/doc/` không tồn tại trong cấu trúc TFT hiện tại (đã có các thư mục phiên bản STM32F103 riêng). Không tự chọn một phiên bản TFT thay nguồn cũ hoặc sửa phần cứng người dùng đang làm trong nhiệm vụ loa này.


### Đối chiếu sơ đồ MAX98357A sau triển khai

Người dùng xác nhận ESP32 DevKit V1, gửi sơ đồ GPIO25→DIN, GPIO26→BCLK, GPIO27→LRCLK, VDD +5 V/GND chung. Đã sửa `platformio.ini` và fallback `AudioWorker.cpp`, đồng bộ README/root08; thư viện `AudioOutputI2S::SetPinout(bclk,wclk,dout)` hiệu lực `(26,27,25)`. `ESP8266Audio` 1.9.7 có nhánh ESP32, không phải board target ESP8266.

Build lại trong thư mục tạm qua `PLATFORMIO_BUILD_DIR` **SUCCESS/exit0**, RAM 99.288 byte, flash 1.079.453 byte. Trước đó build chung lỗi thiếu object; quan sát có VS Code `run --target upload` đồng thời trên cùng project, không dừng tiến trình người dùng và không tự upload. Còn cảnh báo deprecated I2S SDK như trước; chưa đo I2S/nghe loa/xác nhận kết quả upload. SD/GAIN theo module thực, đầu ra loa VO+/VO− không nối VO− xuống GND.


## 17. Debug tích hợp ngày 10/11/2026

### Báo cáo và mốc đối chiếu

- Người dùng báo lần thử bản tích hợp trước: loa không có tiếng, Java chưa xác nhận chuyển khoản; cấu hình qua UART0 từng có phản hồi. Đây là reproduction, không chạy lại để phủ nhận báo cáo.
- Mốc phần cứng/pipeline đã chạy được là [AI_CONTEXT bản thử](../../TaiLieu/Test_LoaESP32/AI_CONTEXT_CHUYEN_KHOAN.md): DOIT ESP32 4 MB, không PSRAM, DIN25/BCLK26/LRCLK27, MAX98357A +5 V/GND chung. Không sửa project thử hoặc đọc/chép credentials từ `include/config.h`.
- Đầu lượt, COM7 trả log TTS HTTP200/EOF và SePay HTTP200/baseline của bản thử, không trả JSON cho HELLO Java. Bản thử không có giao thức POS; không dùng kết quả của nó làm bằng chứng bản tích hợp tự thanh toán.

### Sửa có căn cứ

- Firmware tích hợp bỏ yêu cầu TTS phải có Content-Length, dùng ESP-IDF HTTP client giải mã chunked, kiểm tra tải hoàn chỉnh/MIME/giới hạn; dùng root bundle SDK và vẫn xác minh TLS. API v2 cũng parse payload đã giải mã HTTP, không parse trực tiếp raw TLS stream. Không đổi endpoint/schema v2, baseline hoặc quy tắc ghép tiền.
- Giữ ESP8266Audio 1.9.7 và nguồn MP3 hữu hạn trong RAM, tối đa 96.000 byte theo trang 4.096 byte; không sao chép LittleFS/autoformat của bản thử. Không thêm filesystem hoặc chép nguyên luồng v1 không có phiên.
- Lượt chạy board đầu sau sửa HTTP: tone/TTS hoàn tất nhưng API lỗi `API_TLS_OR_TRANSPORT_FAILED` khi MP3 chạy; một phép chờ kết quả thử bị timeout. Truy vết hai câu tiếp theo thấy cùng lỗi API trong khi audio RUNNING, API tự phục hồi sau đó. Không khẳng định đã xác định riêng nguyên nhân timeout.
- Đã tuần tự hóa tài nguyên nặng: giữ mutex xuyên tải/giải mã/phát MP3, nhả sau giải phóng MP3/decoder để API không bắt tay TLS cùng lúc. UART và gửi event không lấy mutex này; audio không là điều kiện Java chấp nhận tiền. Poll có thể trễ theo thời gian đọc.
- Thêm `TEST_AUDIO amount=0` (tone) hoặc số tiền dương (TTS), chỉ khi không có phiên thanh toán/worker rảnh; kết quả QUEUED không phải phát xong, xem `STATUS.audio_test_state`. Không tạo TRANSACTION, không gọi RPC, không ghi checkpoint giao dịch.
- Java sửa lỗi tiềm ẩn mất ACK COMMITTED: khi STATUS còn RESERVED đúng boot/phiên đã được RPC xác nhận, gửi lại chính ACK đó, kể cả đã nhập nháp kế tiếp. Không retry RPC, không gửi COMMITTED cho unknown hoặc boot/phiên khác. Đây không phải nguyên nhân đã chứng minh của lỗi nhận khoản đầu tiên.

### Kết quả thực chạy

| Kiểm tra | Kết quả và giới hạn |
|---|---|
| Java | Maven `-Dtest=PaymentCoordinatorTest test`: 10 tests, 0 failure/error/skipped; không chạy lại toàn suite |
| Firmware | Build/nạp COM7 thành công, esptool xác nhận hash và reset; giữ NVS, không erase toàn flash. RAM tĩnh 116.576/327.680 byte, flash 1.135.621/3.145.728 byte; không phải số heap runtime |
| Smoke board sau tuần tự hóa | Tone → TTS 150000 → TTS 10000 trong cùng boot, cả ba `audio_test_state=OK`; 34 frame, tiếp tục quan sát 15 giây sau câu cuối: Wi-Fi/API/audio ready, IDLE, không lỗi hoặc panic/reboot ghi nhận |
| Âm thanh vật lý | Người dùng xác nhận nghe tone và rõ cả hai câu tiền; trợ lý không đo waveform/âm lượng |
| JavaFX/native UART thật | Smoke mở PosWindow, chọn COM7 và bấm Kết nối thật; nhận UART/Wi-Fi/API/audio ready, exit0. Có warning JavaFX unnamed module; không phải lỗi thanh toán hoặc proof hosted |
| Thao tác POS của người dùng | Đã mở POS hiện tại với `-SpeakerOnly`; người dùng chọn kết quả kết nối/mở phiên được, chưa chuyển tiền thật |

Trợ lý không gửi CONFIG, không đọc/in token hoặc tài khoản, không tạo giao dịch ngân hàng/bill hoặc gọi RPC hosted. Chưa chứng minh giao dịch mới trong phiên → Java tự lưu đúng một bill → Android bếp nhận; chưa đo quota, heap/stack thấp nhất, độ trễ hoặc tình huống mất mạng có tiền. Không lấy hai câu thử TTS làm bằng chứng nhận tiền. Khi app đang giữ phiên, chỉ đóng bằng thao tác đối chiếu trên app, không restart/chiếm COM bằng probe có boot ID khác.

## 18. Sai bank_account_id sau khoản chuyển thật ngày 10/11/2026

### Bằng chứng và nguyên nhân

- Người dùng cung cấp ảnh API v1 có khoản tiền vào 25.000 đồng lúc 21:48:00 và Java hiển thị “Đã đóng phiên rõ, chưa nhận tiền”. Không chép thông tin tài khoản/người gửi/token từ ảnh vào tài liệu.
- Người dùng xác nhận: bill 25.000; đã thấy đang chờ rồi mới chuyển; loa không đọc khoản thật; sau khi chờ không được mới đóng phiên; đã nhập **số tài khoản ngân hàng** vào `bank_account_id`.
- Firmware tích hợp dùng API v2, field này phải là UUID, không phải số tài khoản hay ID số v1. Mã cũ chỉ kiểm tra safeIdentifier nên chấp nhận cấu hình sai; API-ready chỉ chứng minh response hợp lệ, không chứng minh lọc đúng tài khoản. Không có trace body v2 của lượt chuyển nên không khẳng định thêm response chính xác là gì hoặc quy lỗi RPC/bếp.
- Khi đã đóng với NONE, Java xóa phiên; không tự mở bill mới để ghép lại khoản 25.000. Phải đối chiếu ngân hàng/bill thủ công ngoài auto, không yêu cầu chuyển lại hoặc tự giả xác nhận tiền mặt/chuyển khoản. Chưa có chứng cứ hosted về bill của khoản này.

### Sửa và kiểm chứng

- Java chặn CONFIG_SEPAY trước xếp UART nếu bank_account_id không là UUID chuẩn 36 ký tự; GUI ghi rõ nguồn `GET /v2/bank-accounts → data[].id`. PaymentCoordinator hiển thị lỗi cấu hình và không cho mở phiên khi nhận INVALID_BANK_ACCOUNT_ID, kể cả frame vẫn nói api_ready=true.
- Firmware kiểm tra UUID trước ghi NVS, trước OPEN_WAIT và khi nạp cấu hình cũ: sai dạng báo INVALID_BANK_ACCOUNT_ID/api_ready=false, không polling. Không tự xóa NVS, đổi token hay đổi sang API v1.
- Maven `-Dtest=SpeakerProtocolTest,PaymentCoordinatorTest test`: **15 tests PASS** (4 protocol + 11 coordinator), 0 failure/error/skipped.
- Build/nạp COM7 sau khi người dùng đóng phiên/app thành công, hash verified; RAM tĩnh 116.576 byte, flash 1.135.753 byte. Không erase toàn flash.
- Probe UART thật sau nạp: cấu hình cũ báo INVALID_BANK_ACCOUNT_ID, Wi-Fi/audio ready nhưng API false/IDLE. CONFIG_SEPAY dùng token placeholder và tài khoản sai bị từ chối; OPEN_WAIT khi cấu hình sai cũng bị từ chối; NVS/account giữ nguyên, không tạo phiên hoặc thanh toán.
- Đã mở POS mới với SpeakerOnly. Người dùng lấy được UUID v2, tự nhập token/UUID tại GUI và xác nhận **lưu thành công, hết lỗi UUID, API sẵn sàng**. Đây là kiểm chứng cấu hình/UI thật, chưa phải nhận tiền mới/auto RPC tới bếp. Không gọi lại khoản chuyển cũ để xác nhận bản sửa, không tự tạo giao dịch ngân hàng hoặc ghi hosted.

Nguồn lấy UUID: [SePay v2 — danh sách tài khoản](https://developer.sepay.vn/vi/sepay-api/v2/tai-khoan-ngan-hang/danh-sach). Chọn dòng có account_number đúng rồi lấy id; UUID hợp lệ về dạng vẫn không tự chứng minh người vận hành đã chọn đúng tài khoản. Giữ các ràng buộc phiên/baseline và rủi ro ghép theo số tiền của root08.

## 19. Cutover SePay v1 và chính sách ID ngày 10/11/2026

### Yêu cầu, quan sát và quyết định mới

- Sau sửa UUID v2, người dùng tiếp tục báo ESP32 chưa phát loa nhận tiền, yêu cầu chuyển sang User API v1 theo [Test_LoaESP32](../../TaiLieu/Test_LoaESP32/AI_CONTEXT_CHUYEN_KHOAN.md). Không giữ lựa chọn v2 như hợp đồng hiện hành; §16–18 ở trên là lịch sử, không proof cutover.
- Ảnh Java mở phiên từ 2026-11-10T15:05:15Z (22:05:15 Việt Nam); người dùng cung cấp giờ ngân hàng khoản vừa chuyển 22:05:00. Điều kiện cũ bank date >= opened_at sẽ loại khoản đó. Đây là bằng chứng do người dùng cung cấp, chưa phải đo độ chính xác timestamp của mọi ngân hàng.
- Người dùng **chọn ID mới sau baseline + đúng tài khoản/phiên + đủ tiền**, bỏ bank-date gate. Chấp nhận rủi ro khoản thực tế cũ được SePay đồng bộ trễ thành ID mới sau baseline có thể bị ghép nhầm. Không yêu cầu mã bill nội dung; không hứa đối soát người gửi.
- Ban đầu người dùng xác nhận phiên đã có tiền, nên trợ lý không mở COM/reset/nạp. Sau đó người dùng xác nhận đã đối chiếu khoản cũ bên ngoài app, chấp nhận kết thúc RAM và đóng app/monitor; chỉ khi đó mới nạp. Không mang khoản ấy sang bill mới hoặc yêu cầu chuyển lại.

### Triển khai và tài nguyên

- API duy nhất `https://my.sepay.vn/userapi/transactions/list`, Bearer User API token, account_number chuỗi chữ số giữ số 0 đầu. Không UUID/ID nội bộ tài khoản. Wire **UART revision 2** trên UART0, JSON-LF/115200/8N1; CONFIG_SEPAY/STATUS/WAIT_READY/TRANSACTION dùng account_number. Java/firmware phải nâng đồng thời, không alias/fallback v2. NVS Wi-Fi giữ; người vận hành nhập lại cấu hình SePay v1, không chép secrets từ project thử.
- Baseline latest1 đối chiếu account_number của response và giữ cutoff ID, không phát/gán lịch sử. Giả định newest row có ID cao nhất; không snapshot nguyên tử với ngân hàng. Empty → API_ACCOUNT_UNVERIFIED, không yêu cầu chuyển tiền để vượt chặn.
- Poll/đọc bù since_id bao gồm mốc, limit64; baseline phiên cố định, không lọc ngày hoặc phân trang v2. ID so theo số nguyên dạng chuỗi, không lexicographic/cast32; tiền parse exact `.00` thành VND nguyên, không float/làm tròn. Bank date chuẩn hóa giờ Việt Nam → ISO UTC chỉ audit. Lượt chạm limit/tràn body/32 event phải chặn auto, không bỏ tiền âm thầm.
- Một giao dịch đủ tổng, no-sum, reserve-before-RPC, cùng UUID/snapshot khi unknown, COMMITTED ACK recovery và restart fail-closed giữ nguyên. Nhiều ứng viên xét ID tăng dần. Java bỏ bank-date gate tương ứng; không thay SQL/RPC/Android.
- Giữ ESP8266Audio 1.9.7 và I2S DIN25/BCLK26/LRCLK27 đã nghe được; không cần đổi thư viện sang audioI2S/LittleFS. API/TTS dùng ESP-IDF xác minh TLS/dechunking; mutex giữ xuyên TLS và giải mã/phát MP3, không chặn UART/event.
- Build đầu tràn DRAM do arena JSON tĩnh 16 KB; đổi arena heap tái sử dụng 8 KB, không trên stack hoặc cấp mới mỗi poll. Thử board sau cấu hình v1 gặp AUDIO_MEMORY_UNAVAILABLE: giữ body API rồi cấp thêm MP3 làm thiếu heap. Sửa bằng **scratch 24.576 byte dùng chung** làm body API hoặc prefix MP3 dưới cùng lease; phần MP3 dư mới cấp trang 4.096 byte, tổng cap96.000 byte. Không hạ ngưỡng 48.000 byte bảo vệ trang để che lỗi, không stream vô hạn hoặc filesystem autoformat.

### Kiểm chứng thực tế

| Lớp | Kết quả |
|---|---|
| Java | Maven `-Dtest=SpeakerProtocolTest,PaymentCoordinatorTest test`: **22 tests PASS** (5 protocol + 17 coordinator), 0 failure/error/skipped; gồm rounded earlier bank date, no-sum, unknown, ACK recovery, numeric-ID readback order, leading-zero account identity |
| Native C++ | Zig0.13 C++17/Windows GNU build và chạy core_smoke exit0: exact money/ID, giờ Việt Nam, baseline/coarse date, reserve/commit, close race, overflow. Có cảnh báo dllexport của bundled libunwind ở lần compile toolchain; không phải panic board |
| Build/nạp firmware cuối | PlatformIO DOIT ESP32 DevKit V1 **SUCCESS**, COM7/hash verified, giữ NVS; RAM tĩnh **119.216/327.680 byte**, flash **1.135.813/3.145.728 byte**. Không phải heap/stack tối thiểu runtime |
| GUI cấu hình/SePay thật | Đã mở POS SpeakerOnly mới; người dùng tự nhập token/số tài khoản tại GUI và xác nhận API sẵn sàng, sau đó đóng app để thử board. Không đọc/in token/password hoặc định danh tài khoản |
| Board sau tối ưu RAM | V1/wire2 API ready → tone → TTS150000 → TTS10000 cùng boot, từng phép thử OK; 33 frame, tiếp tục quan sát sau câu cuối, API/audio ready, IDLE, không lỗi/panic/reboot ghi nhận; 0 event tiền trong lượt smoke của trợ lý |
| Âm thanh vật lý | Người dùng xác nhận nghe tone và rõ cả hai câu trên firmware v1 cuối; không đo waveform/âm lượng |
| **E2E người dùng** | Sau mở POS cuối, người dùng chủ động thử **khoản chuyển mới** và xác nhận: **loa đọc → Java tự thanh toán → bếp nhận đơn**. Không có mã đơn/số tiền được cung cấp cho lượt mới; không gán thông tin khoản cũ vào bằng chứng này |

Một happy path auto-payment v1 đã được người dùng xác nhận; trợ lý không tự chuyển tiền/gọi RPC hosted và không chạy lại chu kỳ để chứng minh. Không suy thành PASS mọi tình huống mất mạng/restart/tiền trễ/burst/quota hoặc độ trễ, heap/stack tối thiểu. Các khoản cũ đã đối chiếu không replay; mốc audio không thay receipt cloud. Token từng xuất hiện trong ảnh ở lịch sử bản thử cần xử lý riêng, không ghi là đã xoay nếu chưa có bằng chứng.

## 20. Tự nhận dạng UART Java ESP32 và TFT F103 ngày 11/11/2026

### Yêu cầu và ranh giới

- Người dùng yêu cầu bỏ chọn COM thủ công/COM7 cố định/tắt TFT để thử loa; cắm hai thiết bị là Java tự nhận đúng role, hiển thị và nối đồng thời. Firmware TFT đúng dự án được chỉ định: **STM32F103_HienBill_v3/F103C8/ST7789 240×320**, không F411/172×320 trong tài liệu cũ.
- Người dùng xác nhận có thể thử phần cứng **sau**. Lượt này không enumerate/probe/mở COM native, nạp/reset board hoặc gọi SePay/RPC hosted; không yêu cầu chuyển tiền mới. Proof tiền thật v1 §19 và chu kỳ hoàn tất thủ công §11 giữ riêng.
- Không đổi SQL/RPC/Android, chính sách ID sau baseline/không bank-date gate, snapshot/UUID/no-sum/unknown/reserve/COMMITTED/SYNC/restart fail-closed.

### Triển khai

- [UartDiscovery.java](../java-pos/src/main/java/vn/pos/serial/UartDiscovery.java) là enumerator/opener chung: query ASCII `POS_IDENTIFY <nonce>`/LF; chỉ reply `POS_DEVICE 1 <nonce> <type> <UID> <wire>` đúng nonce/type/UID/wire mới cấp lease. Giữ cùng handle sau probe, một owner/cổng, nhả cổng lạ/bận, giới hạn byte/dòng/deadline/vòng quét; không probe lại thiết bị đang nối. Nhiều ứng viên cùng role không tự chọn.
- ESP32: `ESP32_SPEAKER`, EFuse base-MAC12hex hoa, wire2. Discovery trước JSON/ownerBoot, không đổi phiên/NVS/baseline/ACK; slot TX tùy chọn riêng không chiếm queue tiền, giữ nguyên từng dòng. TFT: `STM32_TFT`, HAL UID96 word0→word1→word2/24hex hoa, wire1. Parser chỉ bắt discovery ngoài binary; không IRQ transmit, không nhận query trong payload hoặc đổi render-before-ACK.
- Java bỏ manual connect/COM properties/SpeakerOnly và VM option cũ; cả hai role cùng bật. PosWindow hiển thị type/COM/UID và trạng thái nghiệp vụ; cấu hình loa chỉ nhập Wi-Fi/token/account vào loa đã nhận dạng + STATUS, không combobox cổng. Rescan không ngắt lease, status/pin/rescan/close không chờ I/O native trên FX.
- Mất cổng tìm lại dù COM đổi; phiên đang hoạt động pin UID loa, cùng UID vẫn kiểm boot/session/SYNC. ESP khác không nhận lệnh/secret đang chờ; đổi boot giữ chặn auto. Không dùng UID thay UUID phiên hoặc receipt; identity không xác thực mật mã. DTR/RTS được hạ trước mở, vẫn không bảo đảm adapter/OS miễn reset.

Hợp đồng chuẩn: [root07 §12.6](../../doc/07_Giao_Tiep_He_Thong.md#126-tự-nhận-dạng-và-phân-cổng-uart--11112026), [root08 §12](../../doc/08_Loa_Chuyen_Khoan.md#12-nhận-dạng-thiết-bị-khi-cắm--thay-đổi-ngày1111), [Java–TFT](09_UART_TFT.md), README hai firmware.

### Kết quả thực hiện trong lượt này

| Lớp | Kết quả và giới hạn |
|---|---|
| Java compile/regression | Maven `--batch-mode -Dtest=SerialPortOwnershipTest,SpeakerProtocolTest,PaymentCoordinatorTest,UartProtocolTest,BillProjectionTest test`: **41 tests PASS**, 0 failure/error/skipped. Discovery/ownership9, speaker5, coordinator17, TFT framing6, projection4; không phải toàn bộ suite |
| Các biên Java | Nonce cũ/sai role-wire-UID, nhiễu/quá dài/cổng bận/cancel, ambiguity, một handle một owner, hai protocol không gửi nhầm; cùng UID sang COM mới cần SYNC trước trả tiền; boot mới fail-closed; queued provisioning không lọt ESP khác; UI không chờ open native bị chặn. Deterministic transport/clock, không COM thật |
| ESP32 build | PlatformIO `esp32doit-devkit-v1` **SUCCESS**, RAM tĩnh119.376/327.680 byte, flash1.136.245/3.145.728 byte. Có cảnh báo deprecated ADC_ATTEN_DB_11 trong SDK I2S cũ, không đổi/ẩn SDK. Chỉ build, không upload |
| ESP native core | Zig0.13 C++17/Windows GNU build0/run0 cho core_smoke thật: discovery nonce/length/NUL/CR/MAC và PaymentCore framing/tiền/ID/baseline/coarse-date/no-sum/reserve/commit/close-race/overflow |
| TFT ARM Debug/Release | ARM GCC14.3.rel1/make của CubeIDE2.2.0, cả hai build exit0. Debug text31.552/data12/bss16.124 byte; Release text21.328/data12/bss16.124 byte. Không cảnh báo trong output build này; không đo stack/heap tối thiểu runtime |
| TFT native parser | Zig0.13 C11/Windows GNU `-Wall -Wextra -Werror`, build0/run0, output `bill_protocol discovery regressions: PASS`; biên fragmented/malformed/NUL/overlong, timeout/reset/tick wrap, UID/response bounds, CRC/schema/NACK, binary-payload isolation và SCREEN recovery. Biên dịch chính bill_protocol.c, không HAL mock |
| **JavaFX UI thật/mô phỏng thiết bị** | PosWindow production + backend byte fixture cho cả role, Config loopback `https://127.0.0.1:1`; không native COM/hosted. Login hiện TFT COM7/UID/ACK và loa COM12/UID/STATUS; mở form không chọn COM, gửi Wi-Fi/SePay fixture, secret được xóa, account giữ số0 đầu. Rút/cắm mô phỏng đổi thành TFT COM19/loa COM7, tự nhận lại đúng UID/ACK/STATUS, max1 owner/board, không OPEN_WAIT/EVENT_ACK. Output `UART_UI_SMOKE_PASS`, exit0; đã xem ảnh login/form/reconnect. JavaFX classpath có cảnh báo unnamed module, không lỗi runtime |

Harness UI và binary host tạm ở thư mục temp, không thêm fallback vào production; dọn sau quan sát. Không cộng smoke UI vào41 unit tests hoặc dùng nó chứng minh firmware physical/NVS/Wi-Fi/API/audio. Các ELF/bin mới đã build nhưng chưa được nạp, board hiện vẫn có thể giữ firmware cũ.

### Bàn giao để người dùng thử sau

1. Đối soát hết đơn/tiền đang chờ, đóng Java/Serial Monitor trước nạp. Nạp ESP32 bằng PlatformIO project loa; TFT bằng ST-Link với đúng ELF F103 v3 (`Debug/STM32F103_HienBill_v3.elf` hoặc Release tương ứng), không F411.
2. Cắm hai USB–UART, chạy Java bình thường bằng run-pos.ps1/run-pos.cmd, không SpeakerOnly/VM option chọn COM. Đợi nhãn role/UID/COM cùng TFT ACK và loa STATUS; token/Wi-Fi cũ giữ NVS khi không erase, chỉ nhập lại khi cần.
3. Nếu một role không hiện: kiểm tra firmware hỗ trợ identity, driver/cáp/dây TX-RX-GND/cổng bị app khác giữ. TFT dùng USART2 PA2 TX/PA3 RX; ST-Link không là UART. Có nhiều board cùng role thì rút bớt, không auto chọn mơ hồ.
4. Cắm-rút/đổi COM thật, reset khi có phiên, ngoại quan TFT, audio/API và E2E tiền trên **bản discovery mới** còn cần proof riêng khi được giao. Không mang khoản cũ sang giỏ mới/yêu cầu chuyển lại để xác minh các proof §11/§19 đã có.


## 21. Sửa CRC TFT khi đã nhận dạng nhưng không ACK ngày 11/11/2026

- **Quan sát người dùng:** Java đã nhận `STM32_TFT`/UID trên COM7, UI chờ ACK seq111; màn TFT báo mất kết nối POS. Không chạy lại thao tác người dùng để xác nhận hoặc coi là sai cổng.
- **Nguyên nhân source đã xác định:** `bill_protocol.c::bill_crc16` dùng poly`0x0142`, trong khi Java `UartProtocol.crc` và hợp đồng CRC-16/CCITT-FALSE dùng`0x1021`. Identity ASCII không dùng CRC nên vẫn thành công; SCREEN bị firmware loại trước render/ACK, mốc SCREEN không cập nhật dẫn tới stale sau6 giây.
- **Sửa:** chỉ poly thành`0x1021`, thêm test chuẩn độc lập ASCII`123456789`→`0x29B1`. Không tăng timeout, giả ACK/heartbeat bằng identity, sửa pin/COM/geometry hoặc đổi Java/ESP32/wire version.
- **Giới hạn test trước:** native TFT tự encode/decode bằng cùng `bill_crc16`, fixture Java cũng dùng riêng encoder/decoder Java; các lượt PASS §20 không chứng minh CRC thực sự tương thích giữa C và Java. Giữ phạm vi chứng cứ cũ, không coi chúng là proof board đã truyền SCREEN được.

| Kiểm chứng mới | Kết quả |
|---|---|
| Regression trước sửa | Zig0.13/C11 Windows GNU compile0; chạy exit1 ở assertion vector chuẩn0x29B1, bắt đúng lỗi thay vì round-trip cùng hàm |
| Regression sau sửa | Cùng native regressions build0/run0, gồm vector chuẩn và các biên discovery/binary/CRC/schema/timeout/reset/recovery |
| **Java→C→Java thật, không COM** | Production `BillProjection.waiting().screen(0).payload()` và `UartProtocol.encode` tạo SCREEN seq111/UTF-8; chính bill_protocol.c có discovery nhận frame, CRC hợp lệ, tạo ACK bằng bill_response; production Java decoder nhận đúng ACK111. Output `C_SCREEN_PASS` và `JAVA_C_ABI_PASS`, exit0; không mock echo hoặc tự tạo cả hai đầu CRC trong C |
| Firmware F103 | ARM GCC14.3.rel1/make CubeIDE2.2.0, Debug/Release build exit0, không cảnh báo trong output. Debug text31.556/data12/bss16.124 byte, Release text21.328/data12/bss16.124 byte; không đo minima heap/stack |

Chưa mở COM, nạp/reset hoặc kiểm tra lại panel thật; không chạm phiên/tiền/ESP32/Supabase. Harness tương thích và binary host tạm được dọn. ELF mới: `STM32_HienBill/STM32F103_HienBill_v3/Debug/STM32F103_HienBill_v3.elf` (hoặc Release tương ứng). Người vận hành cần đối soát khoản tiền/phiên trước đóng Java/monitor, nạp đúng ELF mới qua ST-Link rồi mở lại app; chỉ restart Java không cập nhật firmware đang nằm trên board. Cần quan sát ACK và màn hình sau nạp, không tuyên bố physicalPASS trước bằng chứng đó.


## 22. Sửa ngắt dòng bill TFT dọc ngày 11/11/2026

### Yêu cầu và nguyên nhân

Người dùng báo chữ xuống dòng sớm khi chiều ngang còn trống, làm rõ **màn dọc320×240**, tức **cao320/rộng240 px**. Không đổi sang landscape: `st7789.h` đã WIDTH240/HEIGHT320/ROTATION2, renderer có lề8 px và28 ô font8×16. Giới hạn cũ20 nằm ở Java `BillProjection` (chia/validate dòng) và C `bill_parse_screen`, khiến POS không gửi đủ28 ô dù renderer đủ chỗ.

### Thay đổi

- Java dùng28 code point sau NFC cho `Screen`, `Snapshot`, chia tên món/ghi chú; vẫn10 dòng/trang, giữ toàn bộ nội dung/phân trang, không sửa tiền/snapshot.
- C thêm `BILL_LINE_COLUMNS=28`, parser nhận tới28/chặn29, renderer `_Static_assert(TEXT_COLUMNS == BILL_LINE_COLUMNS)` để không lệch schema/kích thước vùng chữ lần sau.
- Không đổi geometry/rotation/font/pin/màu/bộ đệm stripe3840 byte, discovery/CRC`0x1021`/wire1, ESP32, nghiệp vụ thanh toán/Supabase/Android. Giữ cách ngắt theo code point như trước, không tự thêm quy tắc ngắt từ.

### Kiểm chứng đã chạy

| Lớp | Kết quả |
|---|---|
| Java | `mvn --batch-mode -Dtest=BillProjectionTest,UartProtocolTest,SerialPortOwnershipTest test`: **20 tests PASS**,0 failure/error/skipped (projection5/framing6/discovery-ownership9). Có kiểm tra đủ28 ô trước xuống dòng29, không mất200 món/ghi chú2000 ký tự, NFC/Unicode/phân trang |
| C parser | Zig0.13 C11/Windows GNU `-Wall -Wextra -Werror`, build0/run0: nhận28 chữ Việt, NACK29, SCREEN sau đó phục hồi; giữ regression CRC chuẩn/discovery/binary/timeout/reset |
| TFT Debug/Release | ARM GCC14.3.rel1/make build exit0, không cảnh báo trong output. Debug text31.556/data12/bss16.124 byte, Release text21.328/data12/bss16.124 byte; RAM không tăng so bản CRC, không đo minima stack/heap |
| **Cross-language và ảnh renderer thật** | Production Java Cart/BillProjection/UartProtocol tạo bill mẫu14 dòng/2 trang, dòng đầu28 code point. C parser có discovery thật nhận từng frame/CRC, bill_display.c + bill_font.c thật vẽ đủ40 stripe mỗi khung vào pixel RGB565; thu PNG và đã xem cả2 trang. ACK C quay lại Java decoder hợp lệ. Source geometry thật từ st7789.h; trên host chỉ thay HAL handle declaration và SPI sink, không mô phỏng điện/DMA |
| Biên pixel | Thêm ảnh biên10 dòng×28 chữ, title/status/total40 ký tự, pages65535. Ô28 có pixel chữ trên cả10 dòng, lề8 px hai bên không bị ghi, tổng/tiêu đề không tràn khung240×320; đã xem ảnh. Đây là kiểm tra host, không panel vật lý |

Harness/ảnh/binary host tạm được dọn sau quan sát. Chưa mở COM/nạp/reset hoặc thu tiền. Để dùng: đối soát hết phiên tiền trước đóng app/monitor, nạp TFT bằng ELF mới trong `STM32F103_HienBill_v3/Debug/` (hoặc Release) rồi mở **Java mới** bằng launcher/script bình thường. Java cũ vẫn chia20; TFT cũ chỉ nhận20 sẽ NACK dòng21–28, nên phải cập nhật cả hai đầu. ESP32 không đổi, không cần nạp lại. Ngoại quan sau nạp vẫn cần người dùng quan sát; không gán ảnh host thành physicalPASS.

