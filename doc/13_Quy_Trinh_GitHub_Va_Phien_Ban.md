# 13. GitHub và quy định quản lý phiên bản

## 1. Repository và phạm vi

- Repository chính: <https://github.com/TranQuang06/MayPOS>.
- Gốc Git là thư mục chứa **cả `doc/` và `MayPos/`**. Trên máy hiện tại: `D:\DoAnCoSo4`; không `git init` riêng trong Java, Android hoặc `MayPos/`.
- Remote `origin`: `https://github.com/TranQuang06/MayPOS.git`; nhánh tích hợp: `main`.
- Git lưu source Java/Android, Gradle wrapper, dependency lock, SQL migrations và tài liệu. Không lưu database thực tế, tài khoản Auth, dữ liệu đơn hàng, mật khẩu hoặc file build.
- Quy trình dưới đây là quy định làm việc; không khẳng định GitHub branch protection hoặc CI đã được cấu hình. Push source không tự build/phát hành app và không triển khai SQL lên Supabase.

## 2. Lấy dự án và xác thực

Máy mới, chạy ở thư mục cha nơi muốn đặt repository:

```powershell
git clone https://github.com/TranQuang06/MayPOS.git
cd MayPOS
git remote -v
git branch --show-current
```

Máy hiện tại đã có thư mục dự án thì **không clone lồng vào đó, không init lại**. Mở terminal tại `D:\DoAnCoSo4` và kiểm tra `git status`, `git remote -v`.

Cần Git và tài khoản GitHub có quyền ghi. Nếu Git yêu cầu đăng nhập HTTPS, dùng Git Credential Manager/trình duyệt; GitHub không nhận mật khẩu tài khoản cho Git HTTPS. Không đưa access token vào URL remote, câu lệnh, file cấu hình dự án hoặc chat. Nếu chưa có danh tính commit, đặt `git config user.name "Ten cua ban"` và `git config user.email "email-cua-ban"` tại repository; danh tính commit không cấp quyền push.

## 3. Bắt đầu mỗi lượt làm việc

Các lệnh từ đây chạy ở **gốc repository**, không phải thư mục module:

```powershell
git status
git switch main
git pull --ff-only origin main
git switch -c feature/ten-cong-viec
```

Trước `switch`/`pull`, working tree phải sạch. Nếu có thay đổi, hoàn tất commit trên nhánh đang làm hoặc cất riêng bằng `git stash push -u -m "wip truoc khi dong bo"`; sau đó `git stash pop` trên đúng nhánh và giải quyết xung đột nếu có. Không xóa thay đổi chỉ để pull được. Dùng `feature/...`, `fix/...` hoặc `docs/...` cho từng việc; quay lại việc đang làm thì `git switch ten-nhanh`, không tạo trùng nhánh.

`--ff-only` dừng khi lịch sử phân kỳ, tránh tự sinh merge ngoài ý muốn. Không dùng `git pull` mặc định như cách tự xử lý mọi xung đột.

## 4. Kiểm tra, commit và push

1. Chỉ sửa đúng phạm vi; hợp đồng/nghiệp vụ đổi thì cập nhật cả hai bộ tài liệu liên quan. Đối chiếu [checklist ứng dụng](../MayPos/doc/08_GitHub_Va_Ban_Giao_Ung_Dung.md).
2. Chạy kiểm tra phù hợp với phần thay đổi; ghi rõ kết quả thực chạy và giới hạn. Docs-only không bắt buộc build app hoặc chạy SQL/đơn hàng hosted.
3. Xem thay đổi rồi stage **đường dẫn cụ thể**. Ví dụ sau chỉ dành cho thay đổi tài liệu, không bao gồm source ứng dụng:

```powershell
git status --short
git diff -- doc MayPos/doc
git add -- doc MayPos/doc
git diff --cached --check
git diff --cached --stat
git diff --cached
git commit -m "docs: update POS and kitchen documentation"
git push -u origin HEAD
```

Nếu sửa source, thêm đúng file/thư mục module tương ứng; không mù quáng `git add .`. Không commit khi staged diff còn mật khẩu/token, dữ liệu xuất từ hosted hoặc file phát sinh. Tiền tố commit: `feat:`, `fix:`, `docs:`, `chore:`; một commit là một thay đổi có thể giải thích/hoàn tác độc lập.

Mở Pull Request từ nhánh vừa push vào `main`, mô tả thay đổi, kiểm chứng và ảnh hưởng DB. Merge sau khi rà soát; dự án một người được tự review nhưng không bỏ kiểm tra staged diff. Khi PR đã merge:

```powershell
git switch main
git pull --ff-only origin main
```

Đợt xuất bản đầu tiên lên repository trống được push trực tiếp `main`; các công việc tiếp theo theo nhánh/PR. Không mặc định cấp quyền cho AI agent push mọi lần chỉ vì đã được yêu cầu push một lần.

## 5. Push bị từ chối hoặc có xung đột

- Lỗi xác thực/quyền: đăng nhập đúng tài khoản và kiểm tra quyền repository; không nhờ gửi password/PAT trong chat.
- Lỗi `non-fast-forward`: không force push. Đầu tiên commit hoặc stash thay đổi, sau đó lấy lịch sử mới và đối chiếu:

```powershell
git fetch origin
git log --oneline --graph --decorate --all -20
```

Nếu **nhánh tính năng hiện tại** cần đồng bộ với main, chạy `git merge origin/main`. Nếu nhánh đã được người khác push thêm commit, merge đúng `origin/ten-nhanh` trước. Giải quyết từng file xung đột, xóa marker, kiểm tra lại rồi `git add -- duong-dan-file` và `git commit`; sau đó push lại. Chưa rõ cách giải quyết thì `git merge --abort` và giữ nguyên công việc đã commit/stash, không chọn bừa `ours`/`theirs`.

Không dùng `git push --force`, `git reset --hard`, `git clean -fd`, xóa remote branch hoặc viết lại lịch sử đã chia sẻ khi chưa được chủ dự án cho phép. Quy trình thường ngày không cần các lệnh này.

## 6. Mốc phiên bản và hoàn tác

Commit SHA là định danh chính xác để đối chiếu source, SQL và bằng chứng kiểm thử. Khi đã có mốc đủ điều kiện bàn giao, chủ dự án chọn tag `vMAJOR.MINOR.PATCH`: MAJOR đổi hợp đồng không tương thích, MINOR thêm chức năng tương thích, PATCH sửa lỗi/tài liệu của mốc hiện hành. Không gọi một chu kỳ happy path là mọi tình huống đã nghiệm thu.

Ví dụ **chỉ chạy khi đã duyệt phát hành và tag chưa tồn tại**, không phải lệnh cần chạy ngay:

```powershell
git switch main
git pull --ff-only origin main
git tag -a v0.1.0 -m "POS and kitchen baseline; see documented verification limits"
git push origin v0.1.0
```

Không tự di chuyển/ghi đè tag đã công bố; bản sửa dùng tag mới. Xem mốc bằng `git log --oneline --decorate -20` và `git tag --list`. Xem lại mốc cũ an toàn bằng `git switch --detach v0.1.0`; quay lại `git switch main`. Nếu muốn sửa từ đó, tạo nhánh trước khi commit.

Hoàn tác code/docs đã chia sẻ bằng `git revert SHA_CAN_HOAN_TAC` trên một nhánh sửa lỗi, review rồi push/PR; không xóa lịch sử. Revert source **không tự hoàn tác database**: thay đổi SQL đã áp dụng phải có migration tiến mới và đánh giá dữ liệu, không chạy lại file cũ hoặc xóa dữ liệu hosted để làm Git khớp lại.

Dock19/11 theo [15](15_Dac_Ta_Dock_Don_Gian.md) đã có migration tiến mới `202611190001_dock_simple.sql` cho `dock_cards_simple`/`dock_commands_simple` và bốn RPC simple; source/build/local proof tại15 §11, chưa hosted apply. Giữ dữ liệu/định nghĩa legacy `dock_state`/`dock_commands`, epoch sequence và chín RPC đã hosted apply/provision; không migrate/replay command cũ. Cutover riêng dừng dock cũ, đối soát CAP chưa rõ và chỉ thu hồi EXECUTE authenticated chín RPC dock cũ, không đụng năm bảng/bảy RPC nghiệp vụ/grants/sequence/publication. Review upgrade local có data, drift và backup miễn phí hoặc ngoại lệ mới trước xin quyền hosted/provision; push không cấp quyền apply và ngoại lệ backup đợt cũ không tự áp dụng lại. File14 giữ lịch sử, không là contract triển khai mới.

## 7. Bảo mật và tiêu chí bàn giao

- `.gitignore` tại gốc và module loại cấu hình máy (`local.properties`, IDE), cache/build, `node_modules`, môi trường cục bộ và khóa ký. Gradle wrapper JAR là công cụ build cần lưu, không loại mọi `*.jar`.
- `MayPos/supabase/client-config.json` và Java `public-config.json` chỉ chứa cấu hình công khai/publishable key đã chọn cho client. Không thay bằng `service_role`, `sb_secret_...`, DB password hoặc JWT phiên. Public key không thay Auth/RLS/RPC.
- Không commit mật khẩu ba tài khoản Auth, token đăng nhập, signing key, bản dump DB hay ảnh chứa bí mật. Nếu secret đã bị push: thu hồi/đổi secret trước, báo chủ dự án, rồi xử lý lịch sử có phê duyệt; xóa ở commit mới không xóa secret khỏi lịch sử.
- Trước khi báo push xong: có commit SHA, nhánh/remote đích và kết quả `git push` thành công; nếu lỗi phải nêu đúng lỗi. Không suy ra deploy Supabase, APK release hoặc kiểm thử UI từ việc push thành công.

[Chỉ mục hệ thống](README.md) · [Hướng dẫn ứng dụng](../MayPos/doc/08_GitHub_Va_Ban_Giao_Ung_Dung.md)
