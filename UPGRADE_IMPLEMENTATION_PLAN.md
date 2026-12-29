# Kế hoạch nâng cấp AmiMate

> **29/12/2026:** phần Xiaozhi trong tài liệu này không còn đúng. AmiMate giờ dùng máy chủ robot riêng, xem [ROBOT_SERVER_PLAN.md](ROBOT_SERVER_PLAN.md).

Trạng thái: **Product Owner đã duyệt ngày 24/12/2026. Cả hai phase đã code xong, chưa đưa lên AWS.** Product Owner muốn đưa lên một lần, xem mục Đưa lên AWS ở cuối.

**Goal:** Làm đủ 7 mục trong [nangcapduan.md](nangcapduan.md): tài khoản an toàn có xác minh email, và người dùng tự xóa được dữ liệu của mình.

**Architecture:** Giữ nguyên một Spring Boot, một PostgreSQL, một app Flutter. Backend gửi email qua SMTP của Gmail. Dữ liệu chat luôn được xóa bên Xiaozhi trước, xóa sạch rồi mới xóa trong database.

**Tech Stack:** Java 21, Spring Boot 4.1.1, Hibernate, PostgreSQL, Testcontainers; thêm `spring-boot-starter-mail`. Flutter 3.47.6, Riverpod 3, GoRouter, Dio.

**Spec:** [nangcapduan.md](nangcapduan.md). Kiến trúc hiện tại: [TARGET_ARCHITECTURE.md](TARGET_ARCHITECTURE.md). Người thực hiện phải đọc cả hai.

## Thứ tự và lý do

| Phase | Thứ tự các mục | Vì sao |
|---|---|---|
| **1. Tài khoản và email** | 4 → 1 → 2 → 3 | Mục 4 chặn việc thử mật khẩu và mã liên tục, nên phải có trước khi mở API gửi mã. Mục 2 và phần báo email của mục 3 cần gửi được email |
| **2. Xóa dữ liệu** | 6 → 7 → 5 | Mục 7 và 5 dùng lại phần gọi Xiaozhi của mục 6. Cả gỡ robot và xóa tài khoản dùng phần khóa mật khẩu của mục 3 và email của Phase 1 |

Hết Phase 1 thì dừng, báo cáo và đưa lên AWS nếu Product Owner đồng ý, rồi mới sang Phase 2.

## Cần Product Owner chốt

Duyệt kế hoạch là duyệt luôn các đề xuất này, trừ khi có ý kiến khác.

| # | Câu hỏi | Đề xuất |
|---|---|---|
| 1 | Xác minh bằng mã hay đường link | **Mã 6 số**, hạn 10 phút, sai 5 lần thì hỏng mã. Không cần làm trang web hay mở app từ link |
| 2 | Gửi email bằng gì | **Gmail riêng của dự án**, xem Task 3 |
| 3 | Mục 3 khóa theo robot hay tài khoản | **Tài khoản**, vì gỡ robot và xóa tài khoản dùng chung một mật khẩu |
| 4 | Nhập đúng có đếm lại từ đầu không | **Có** |
| 5 | Đang bị khóa 1 ngày mà đặt lại mật khẩu qua email | **Mở khóa luôn**, vì đã chứng minh là chủ email |
| 6 | Hộp thoại gỡ robot chọn sẵn "Xóa" hay "Giữ lại" | **Không chọn sẵn** |
| 7 | Tài khoản cũ chưa xác minh trên AWS | **Xóa, đăng ký lại.** Robot, PIN và lịch sử chat được giữ, chỉ cần liên kết lại |

## Tiến độ

Cập nhật sau mỗi task.

| Task | Mục | Nội dung | Trạng thái | Commit |
|---|---|---|---|---|
| 1 | 4 | Giới hạn đăng nhập | Xong | `f2262ab` |
| 2 | 2, 5 | Làm phiên đăng nhập cũ hết hiệu lực | Xong | `f2262ab` |
| 3 | 1, 2, 3 | Gửi email qua Gmail | Xong | `1d60c86` |
| 4 | 1 | Đăng ký có xác minh email | Xong | `2ab5fc3` |
| 5 | 2 | Quên mật khẩu | Xong | `2ab5fc3` |
| 6 | 3 | Khóa khi nhập sai mật khẩu | Xong | `2ab5fc3` |
| 7 | 1, 2 | App cho Phase 1 | Xong | app `ebcb83e` |
| 8 | – | Nghiệm thu Phase 1 | Xong Step 1–3, AWS gộp với Phase 2 | commit `fix: address independent review of phase 1` ở cả hai repo |
| 9 | 6 | API xóa của Xiaozhi | Xong | `df6679f` |
| 10 | 6 | Gỡ robot kèm xóa dữ liệu | Xong | `df6679f` |
| 11 | 7 | Xóa một cuộc chat | Xong | `df6679f` |
| 12 | 5 | Xóa tài khoản | Xong | `df6679f` |
| 13 | 5, 6, 7 | App cho Phase 2 | Xong | app `1f11d20` |
| 14 | – | Nghiệm thu Phase 2 | Xong Step 1–3, còn AWS và thử thật | commit `fix: address independent review of phase 2` ở cả hai repo |

**Khác với kế hoạch ban đầu** (theo kết quả review độc lập và khi làm):
- Làm Task 3 trước, theo yêu cầu của Product Owner.
- `AttemptLimiter` có `tryUse`, `giveBack`, `clear`: lượt thử được tính **trước** khi làm, để nhiều request cùng lúc không lọt qua giới hạn.
- Giới hạn xin mã và nhập mã tính theo **email + IP** (60 giây một mã, 5 mã mỗi giờ, sai 5 lần), kèm giới hạn rộng theo email (10 mã mỗi giờ) và theo IP (20 mã mỗi giờ, 50 mã mỗi ngày). Mã hỏng sau 10 lần sai từ mọi nơi. Nhờ vậy người lạ biết email của bạn cũng không phá được mã của bạn.
- 300 email tính trong 24 giờ bất kỳ. Còn 50 thư cuối thì ngừng gửi mã và trả 503, để dành cho thư báo khóa và đổi mật khẩu.
- Mã được dùng xong (commit) rồi mới tạo tài khoản hoặc đổi mật khẩu. Nếu server dừng đúng lúc đó thì người dùng xin mã mới.
- Đăng ký là một màn hình hai bước, không có màn hình riêng cho mã, để mật khẩu chỉ nằm trong bộ nhớ của màn hình đó. Có nút "Tôi đã có mã" cho trường hợp email tới nhưng app không nhận được trả lời.
- Caddy chặn request trên 64 KB.

**Kết quả Phase 1 (24/12/2026):** 176 test Backend và 103 test app đạt. Gửi thật một email qua Gmail thành công. Nâng cấp thử từ database của bản cũ: thêm cột và bảng được, `validate` chạy được, người đang đăng nhập không bị đăng xuất. Khai IP giả qua Caddy không vượt được giới hạn. Đã bấm thử đăng ký, quên mật khẩu trên iPhone ảo với hộp thư giả. Log không có email, mã hay mật khẩu. RAM 267 MB sau khi thử (máy Mac). **Chưa thử:** Android ảo với các màn hình mới, Neon, EC2.

**Khác với kế hoạch ban đầu ở Phase 2:**
- Mỗi lượt xóa tối đa 5 giây, cộng tối đa 3 giây chờ lượt đồng bộ đang chạy, để còn trong 15 giây chờ của app.
- `remaining` là tổng số chat và mục trí nhớ; app ghi "còn N mục".
- Kiểm tra lại chủ của robot **sau khi giữ được robot**, trước request xóa đầu tiên. Gỡ kiểu "Giữ lại" bị từ chối (409) khi robot đang được xóa từ điện thoại khác. Nhờ vậy không xóa nhầm dữ liệu của chủ mới.
- Đặt lại mật khẩu trong lúc đang xóa tài khoản thì việc xóa bị dừng.
- App không coi 401 hay 404 là "đã xóa xong", chỉ nói robot hoặc phiên đăng nhập không còn. Gặp 409 thì tự thử lại 3 lần.
- Có thêm thao tác xóa cho trình đọc màn hình, ngoài nhấn giữ.

**Kết quả Phase 2 (24/12/2026):** 210 test Backend và 121 test app đạt; 4 lỗi cố ý đều bị test bắt. Chạy cả hệ thống trên iPhone ảo với server Xiaozhi giả: xóa một chat; gỡ robot có 59 chat và 3 mục trí nhớ qua hai lượt, robot khác không bị ảnh hưởng; xóa tài khoản khi Xiaozhi mất kết nối thì mọi thứ còn nguyên, thử lại thì xóa hết. Log không có email, mật khẩu, token hay nội dung chat. RAM 312 MB trong giới hạn 512 MB.

**Giới hạn đã biết:** cuộc trò chuyện **đang diễn ra** đúng lúc xóa sẽ được Xiaozhi tạo sau đó, nên chủ mới có thể thấy. **Chưa thử:** Xiaozhi thật (xóa qua Backend, giới hạn tần suất, trí nhớ có xuất hiện lại sau một đêm không), Android với các màn hình mới, Neon, EC2.

**Cách làm:** tuần tự, viết test trước và thấy test hỏng rồi mới viết code, mỗi task một commit trên `rebuild`. Review độc lập ở Task 8 và 14.

**Phải hỏi trước:** push, merge vào `main`, mọi thao tác trên AWS và Neon, gửi email thật, gọi Xiaozhi thật.

## Global Constraints

- App không bao giờ gọi Xiaozhi hay Gmail trực tiếp.
- Không commit, không ghi log: mật khẩu, mã xác minh, địa chỉ email, JWT, token, nội dung chat, nội dung trí nhớ.
- App tự đăng xuất khi nhận 401. Sai mật khẩu, sai mã và mọi lỗi Xiaozhi khi đang đăng nhập **không được** trả 401.
- Không giữ transaction khi gọi mạng, kể cả khi gửi email.
- Không cho biết một email đã có tài khoản hay chưa, trừ khi người hỏi có mã đúng.
- Bị giới hạn thì trả 429 kèm câu tiếng Việt nói khi nào thử lại.
- Xiaozhi: dùng chung giới hạn 4 request cùng lúc và 8 giây mỗi lượt đang có.
- Test Backend chạy trên PostgreSQL thật qua Testcontainers. Test không gửi email thật, không gọi Xiaozhi thật, không dùng nội dung trí nhớ thật.
- Câu chữ trung tính ("bạn", "robot").

## Review Focus

1. **Người khác đăng ký bằng email của bạn:** không tạo được tài khoản, và bạn vẫn đăng ký được → Task 4.
2. **Nhiều người dùng chung một địa chỉ IP (4G, quán cà phê):** một người gõ sai không làm người khác bị chặn → Task 1.
3. **Mất mạng ngay sau khi xóa xong:** bấm lại không báo lỗi khó hiểu → Task 10, 11, 12, 13.
4. **Xóa khi robot đang đồng bộ, hoặc một chat đang được mở:** chat đã xóa không hiện lại, không lỗi 500 → Task 10, 11.
5. **Robot có hàng trăm chat:** xóa hết được qua nhiều lượt, không quá giờ của app → Task 10.

---

# Phase 1: Tài khoản và email

## Dữ liệu thêm vào database

| Bảng | Cột | Kiểu | Dùng cho |
|---|---|---|---|
| `app_user` | `token_version` | int, không rỗng, mặc định 0 | Task 2 |
| `app_user` | `wrong_password_count` | int, không rỗng, mặc định 0 | Task 6 |
| `app_user` | `password_locked_until` | timestamptz, có thể rỗng | Task 6 |
| `email_code` (bảng mới) | `id`, `email`, `purpose`, `code_hash`, `expires_at`, `wrong_attempts` | duy nhất theo `(email, purpose)` | Task 4, 5 |

Chỉ thêm, không sửa hay xóa cột cũ, nên quay về bản Backend trước vẫn chạy được. `SchemaTest` phải được cập nhật cùng lúc.

### Task 1: Giới hạn đăng nhập (mục 4)

**Files:** tạo `security/AttemptLimiter.java`, `security/ClientIp.java`; sửa `service/AuthService.java`, `controller/AuthController.java`, `application.properties`; test `security/AttemptLimiterTest.java`, `service/LoginLimitApiTest.java`.

**Interfaces — Produces:**
- `boolean AttemptLimiter.allowed(String key, int max, Duration window)`
- `void AttemptLimiter.record(String key, Duration window)`
- `void AttemptLimiter.clear(String key)`
- `String ClientIp.of(HttpServletRequest request)`

Bộ đếm nằm trong RAM, dùng `Clock`, tự bỏ khóa hết hạn và giữ tối đa 10.000 khóa. Server khởi động lại thì đếm lại từ đầu, chấp nhận được.

| Đếm số lần **sai** theo | Giới hạn |
|---|---|
| Email + IP | 5 lần / 15 phút |
| Email, từ mọi IP | 30 lần / giờ |
| IP | 50 lần / 15 phút (rộng vì nhiều người dùng 4G chung một IP) |

- [ ] **Step 1:** Test limiter: `sixth_attempt_is_blocked_until_window_passes`, `keys_do_not_affect_each_other`, `old_keys_are_dropped`.
- [ ] **Step 2:** Test API: `sixth_wrong_login_returns_429`, `correct_password_clears_the_email_and_ip_counter`, `another_ip_can_still_log_in`, `another_email_on_same_ip_can_still_log_in`, `forged_x_forwarded_for_does_not_change_the_ip`.
- [ ] **Step 3:** Chạy, thấy hỏng. Rồi viết code. Đặt `server.forward-headers-strategy=native` để lấy IP thật từ Caddy; kiểm tra Caddy bỏ header `X-Forwarded-For` do người ngoài tự gửi.
- [ ] **Step 4:** Email không tồn tại vẫn chạy BCrypt với một hash giả, để thời gian trả lời không tiết lộ email. Test: `unknown_email_still_checks_a_password` (đếm số lần gọi encoder).
- [ ] **Step 5:** Toàn bộ test đạt. Commit `feat: limit login attempts`.

### Task 2: Phiên cũ hết hiệu lực

**Files:** sửa `entity/AppUser.java`, `security/JwtService.java`, `security/JwtAuthFilter.java`, `config/SecurityConfig.java`, `repository/UserRepository.java`; test `security/TokenVersionApiTest.java`, `SchemaTest.java`.

**Interfaces — Produces:**
- `String JwtService.generate(long userId, int tokenVersion)`; JWT thêm claim `ver`
- `record JwtService.Session(long userId, int tokenVersion)`, `Optional<Session> JwtService.parse(String token)`
- `Optional<Integer> UserRepository.findTokenVersion(long userId)`

Mỗi request có JWT tốn thêm một truy vấn theo khóa chính. JWT đang dùng không có `ver` được coi là 0, nên người đang đăng nhập không bị đăng xuất khi nâng cấp.

- [ ] **Step 1:** Test: `old_token_returns_401_after_version_changes`, `token_of_deleted_user_returns_401`, `token_without_version_still_works_for_version_0`, `health_does_not_touch_database`.
- [ ] **Step 2:** Thấy hỏng, viết code, toàn bộ test đạt. Commit `feat: revoke tokens by version`.

### Task 3: Gửi email qua Gmail

**Files:** sửa `pom.xml`, `application.properties`, `deploy/backend.env.example`, `README.md`; tạo `mail/Mailer.java`, `mail/SmtpMailer.java`; test `mail/SmtpMailerTest.java`, `support/FakeMailer.java`.

**Interfaces — Produces:**
- `interface Mailer { boolean isConfigured(); void send(String to, String subject, String text); }`
- `FakeMailer` giữ các email trong RAM cho test: `List<Mail> takeAll()`

**Biến môi trường mới:**

| Biến | Giá trị |
|---|---|
| `MAIL_USERNAME` | Địa chỉ Gmail của dự án |
| `MAIL_PASSWORD` | **Mật khẩu ứng dụng** 16 ký tự, không phải mật khẩu Gmail |

Máy chủ `smtp.gmail.com`, cổng 587, bắt buộc STARTTLS, mỗi bước chờ tối đa 5 giây. Host và cổng đổi được bằng biến `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, để sau này chuyển dịch vụ khác mà không sửa code.

`send` đưa email vào hàng đợi tối đa 100 thư và trả về ngay, một luồng riêng gửi đi. Nhờ vậy thời gian trả lời không cho biết email có tồn tại không. Lỗi chỉ ghi loại lỗi, không ghi địa chỉ hay nội dung. Thiếu cấu hình thì server vẫn chạy, chỉ cảnh báo trong log.

**Product Owner chuẩn bị (làm một lần, có hướng dẫn từng màn hình khi tới bước này):**
1. Tạo một Gmail **riêng cho dự án**, không dùng Gmail cá nhân.
2. Bật **Xác minh 2 bước** cho Gmail đó.
3. Mở `https://myaccount.google.com/apppasswords`, tạo mật khẩu ứng dụng tên `AmiMate`.
4. Tự điền vào `.env` trên máy Mac, và `backend.env` trên máy chủ khi deploy. Không gửi qua chat.

**Giới hạn cần biết:** Gmail cá nhân gửi được khoảng 500 email mỗi ngày (theo tài liệu bên thứ ba, cần xem lại trang của Google khi làm). Backend tự chặn ở 300 email mỗi ngày. Email có thể rơi vào thư rác, nên app phải nhắc người dùng kiểm tra. EC2 chặn cổng 25 theo mặc định; dùng cổng 587 nên không vướng, vẫn phải thử thật khi deploy.

- [ ] **Step 1:** Test: `returns_before_the_mail_is_sent`, `failure_does_not_log_address_or_body`, `missing_config_does_not_stop_the_server`, `sends_utf8_vietnamese_text`, `stops_at_300_mails_per_day`.
- [ ] **Step 2:** Thấy hỏng, viết code, test đạt.
- [ ] **Step 3:** Chạy Mailpit bằng Docker làm hộp thư giả trên máy Mac, gửi một email, xem chữ tiếng Việt hiện đúng.
- [ ] **Step 4:** *(Hỏi Product Owner)* Gửi thật một email tới hộp thư của Product Owner bằng Gmail dự án. Kiểm tra không rơi vào thư rác.
- [ ] **Step 5:** Commit `feat: send email through gmail smtp`.

### Task 4: Đăng ký có xác minh email (mục 1)

**Files:** tạo `entity/EmailCode.java`, `repository/EmailCodeRepository.java`, `service/EmailCodeService.java`, `dto/request/EmailRequest.java`; sửa `AuthService`, `AuthController`, `RegisterRequest`; test `service/RegisterApiTest.java`, `service/EmailCodeServiceTest.java`, `SchemaTest.java`.

**API:**

| API | Thân | Trả về |
|---|---|---|
| `POST /auth/register/code` | `{email}` | 202, **luôn như nhau** dù email đã có tài khoản hay chưa |
| `POST /auth/register` | `{email, password, code}` | 201 kèm JWT như hiện nay; mã sai hoặc hết hạn trả 400 |

App giữ mật khẩu trong bộ nhớ cho tới khi có mã, Backend không lưu mật khẩu của người chưa xác minh. Nhờ vậy kẻ khác gửi yêu cầu bằng email của bạn cũng không cài được mật khẩu của họ.

**Interfaces — Consumes:** `AttemptLimiter` (Task 1), `Mailer` (Task 3).
**Produces:**
- `enum Purpose { REGISTER, RESET_PASSWORD }`
- `void EmailCodeService.issue(String email, Purpose purpose)`: tạo mã mới thay mã cũ, gửi email
- `void EmailCodeService.consume(String email, Purpose purpose, String code)`: ném lỗi 400 nếu sai; đúng thì xóa mã

**Quy tắc:** mã từ `SecureRandom`; database chỉ lưu HMAC-SHA256 của `mục đích + email + mã`, khóa lấy từ `JWT_SECRET`. Gửi lại sau 60 giây; mỗi email 5 mã mỗi giờ; mỗi IP 20 mã mỗi giờ. Mã hết hạn quá 1 ngày được dọn khi có yêu cầu mới.

Email đã có tài khoản thì không tạo mã, mà gửi thư "Email này đã có tài khoản AmiMate, hãy đăng nhập hoặc chọn Quên mật khẩu".

- [ ] **Step 1:** Test mã: `code_works_once`, `code_expires_after_10_minutes`, `fifth_wrong_attempt_kills_the_code`, `new_code_replaces_the_old_one`, `register_code_cannot_reset_password`, `database_does_not_contain_the_code`, `twenty_parallel_guesses_count_correctly`.
- [ ] **Step 2:** Test API: `no_user_is_created_before_verification`, `verified_email_creates_user_and_returns_token`, `known_and_unknown_email_get_the_same_response`, `existing_email_receives_a_notice_not_a_code`, `second_code_within_60_seconds_returns_429`, `register_without_code_returns_400`, `mail_not_configured_returns_503`.
- [ ] **Step 3:** Thấy hỏng, viết code. Lần nhập sai phải được lưu dù request trả lỗi, theo cách `WrongPinException` đang làm.
- [ ] **Step 4:** Toàn bộ test đạt. Commit `feat: verify email before creating an account`.

### Task 5: Quên mật khẩu (mục 2)

**Files:** sửa `AuthService`, `AuthController`, `AppUser`; tạo `dto/request/ResetPasswordRequest.java`; test `service/ResetPasswordApiTest.java`.

| API | Thân | Trả về |
|---|---|---|
| `POST /auth/password/code` | `{email}` | 202, luôn như nhau. Email không có tài khoản thì không gửi gì |
| `POST /auth/password/reset` | `{email, code, newPassword}` | 204; mã sai hoặc hết hạn trả 400 |

**Consumes:** `EmailCodeService` (Task 4), `token_version` (Task 2).

- [ ] **Step 1:** Test: `reset_changes_password`, `all_old_tokens_return_401_after_reset`, `unknown_email_gets_202_and_no_mail`, `wrong_code_keeps_old_password`, `reset_clears_login_limit`, `owner_receives_password_changed_mail`, `password_over_72_bytes_returns_400_and_keeps_the_code`.
- [ ] **Step 2:** Thấy hỏng, viết code: đổi mật khẩu, tăng `token_version` và xóa mã trong cùng một transaction.
- [ ] **Step 3:** Toàn bộ test đạt. Commit `feat: reset password by email code`.

### Task 6: Khóa khi nhập sai mật khẩu (mục 3)

**Files:** tạo `service/PasswordGuard.java`, `exception/WrongPasswordException.java`; sửa `AppUser`, `UserRepository`, `DeviceService`, `AuthService`; test `service/PasswordGuardApiTest.java`, `UnclaimApiTest`, `SchemaTest`.

**Interfaces — Produces:** `void PasswordGuard.check(long userId, String password)`. Task 10 và 12 dùng lại.

Khóa dòng `app_user`, sai thì tăng đếm và trả 400 "Mật khẩu không đúng, còn N lần thử". Lần sai thứ 3 khóa 24 giờ, trả 429 và gửi email. Đúng thì đếm về 0. Đang khóa vẫn đăng nhập và xem chat bình thường.

- [ ] **Step 1:** Test: `third_wrong_password_locks_for_one_day`, `correct_password_is_refused_while_locked`, `correct_password_resets_the_count`, `password_reset_by_email_unlocks`, `lock_is_stored_in_database`, `lock_applies_to_every_robot_of_the_account`, `login_and_chat_still_work_while_locked`, `owner_receives_exactly_one_mail`, `twenty_parallel_wrong_passwords_lock_once`.
- [ ] **Step 2:** Thấy hỏng, viết code, chuyển `DeviceService.unclaim` sang dùng `PasswordGuard`. `check` chạy trong transaction riêng, xong rồi mới làm việc tiếp theo.
- [ ] **Step 3:** Toàn bộ test đạt. Commit `feat: lock sensitive actions after three wrong passwords`.

### Task 7: App cho Phase 1

**Files:** tạo `features/auth/presentation/screens/{verify_email_screen,forgot_password_screen}.dart`, `features/auth/presentation/widgets/code_field.dart`, `features/auth/application/code_countdown.dart`; sửa `auth_controller.dart`, `auth_repository.dart`, `auth_interceptor.dart`, `app_router.dart`, `register_screen.dart`, `login_screen.dart`; test `test/features/auth/{register_flow,forgot_password}_test.dart`.

**Màn hình:**
1. **Đăng ký:** email, mật khẩu → "Tiếp tục" → nhập mã 6 số → vào app. Có "Gửi lại mã" đếm ngược 60 giây, và câu "Không thấy email? Hãy xem cả mục Thư rác."
2. **Đăng nhập:** thêm "Quên mật khẩu?" → nhập email → nhập mã và mật khẩu mới → về đăng nhập kèm "Đã đổi mật khẩu".

`auth_interceptor` phải coi mọi đường dẫn có đoạn `auth` là công khai; hiện chỉ nhận `login` và `register`. Router phải cho người chưa đăng nhập vào hai màn hình mới.

- [ ] **Step 1:** Test: đăng ký đủ luồng; quay lại sửa email thì gửi mã mới; mã sai giữ nguyên màn hình và mật khẩu; 429 hiện câu của máy chủ; bấm hai lần chỉ gửi một request; app bị đưa xuống nền rồi mở lại vẫn ở bước nhập mã; dán mã 6 số được; chữ cỡ lớn không tràn.
- [ ] **Step 2:** Thấy hỏng, viết code. `flutter analyze` sạch, toàn bộ test đạt. Commit `feat: email verification and password reset screens`.

### Task 8: Nghiệm thu Phase 1

- [ ] **Step 1:** Review độc lập toàn bộ thay đổi của hai repo. Lỗi thật thì viết test tái hiện rồi sửa.
- [ ] **Step 2:** Chạy app trên iPhone ảo và Android ảo với Backend, database tạm và Mailpit: đăng ký, đăng nhập sai nhiều lần, quên mật khẩu, bị khóa khi gỡ robot.
- [ ] **Step 3:** Cập nhật `README.md`, `TARGET_ARCHITECTURE.md`, bảng tiến độ. **Dừng, báo cáo.**
- [ ] **Step 4:** *(Hỏi Product Owner)* Đưa lên AWS:
  1. Product Owner điền `MAIL_USERNAME`, `MAIL_PASSWORD` vào `backend.env`.
  2. Tạo một nhánh sao lưu trên Neon.
  3. Đưa image mới lên, giữ image cũ để quay lại. Chạy một lần với `update` để thêm cột và bảng, rồi chạy lại với `validate`.
  4. Gỡ robot khỏi các tài khoản cũ rồi xóa các tài khoản đó, theo quyết định số 7. Không xóa chat.
  5. Cài app mới lên iPhone **cùng lúc**, vì app cũ không đăng ký được với Backend mới (đăng nhập vẫn được).
  6. Thử đăng ký thật, xem log không có email hay mã, đo RAM.

---

# Phase 2: Xóa dữ liệu

Phase này **không thêm cột hay bảng nào**.

### Task 9: API xóa của Xiaozhi

**Files:** sửa `integration/xiaozhi/{XiaozhiClient,XiaozhiApiClient}.java`, `support/FakeXiaozhi.java`; test `XiaozhiApiClientTest`.

**Interfaces — Produces:**
- `void deleteChat(long agentId, long chatId, Instant deadline)` → `DELETE /api/agents/{agentId}/chats/{chatId}`
- `List<Long> listMemoryIds(long agentId, Instant deadline)` → `GET /api/agents/{agentId}/memories`
- `void deleteMemory(long agentId, long memoryId, Instant deadline)` → `DELETE /api/agents/{agentId}/memories/{memoryId}`

**Response thật** Product Owner đã gọi (nội dung trí nhớ đã được thay bằng `...`):

```json
{"success": true, "message": "Delete chat successfully"}
{"success": true, "data": {"deleted": 1}, "message": "Delete agent memory successfully"}
{"success": true, "data": {"memoryEnabled": true, "status": "ready", "count": 2,
  "profile": [{"id": 1, "target": "profile", "content": "...", "updated_at": "..."}],
  "context": [{"id": 2, "target": "context", "content": "...", "updated_at": "..."}]}}
```

**Quy tắc:** ID trí nhớ lấy từ cả `profile` và `context`; `count` khác tổng hai danh sách thì ném `BadData`, vì có thể Xiaozhi đã thêm một nhóm mới. `memoryEnabled` là `false` và không có danh sách thì coi là trống. Xóa mà nhận 404 thì coi là thành công. Không giữ và không ghi log `content`.

**Chưa biết:** Xiaozhi trả gì khi xóa một chat đã bị xóa. Nếu Product Owner gọi lại lệnh xóa đúng cuộc chat đã xóa và gửi kết quả thì ghi vào đây. Chưa có thì mọi lỗi khác 404 được coi là chưa xóa, và Backend kiểm tra lại bằng danh sách chat.

- [ ] **Step 1:** Test: đúng method, đường dẫn và header; `success: false` ném `BadData`; 404 không lỗi; 401 ném `TokenRejected`; `count` lệch ném `BadData`; trí nhớ tắt trả danh sách rỗng; nội dung trí nhớ không có trong log; vẫn chung giới hạn 4 request.
- [ ] **Step 2:** Thấy hỏng, viết code. `FakeXiaozhi` thêm trí nhớ, ba lệnh trên và cách giả lỗi cho từng lệnh.
- [ ] **Step 3:** Commit `feat: xiaozhi delete operations`.

### Task 10: Gỡ robot kèm xóa dữ liệu (mục 6)

**Files:** tạo `service/HistoryEraser.java`, `dto/response/EraseResponse.java`; sửa `SyncState`, `ChatSyncService`, `ChatStore`, `DeviceService`, `DeviceController`, `UnclaimDeviceRequest`; test `service/EraseHistoryApiTest.java`, `UnclaimApiTest`, `SyncStateTest`.

**API:** `POST /devices/{id}/unclaim` với `{password, deleteHistory}`.

| `deleteHistory` | Kết quả |
|---|---|
| `false` hoặc không gửi (app cũ) | Gỡ ngay, giữ dữ liệu, trả 204 như hiện nay |
| `true` | 200 với `{done, remaining}`. `done: false` nghĩa là chưa xóa kịp, **robot vẫn thuộc chủ cũ**, app gọi tiếp |

**Interfaces — Produces:**
- `EraseResponse HistoryEraser.eraseRemote(long deviceId, long agentId, Instant deadline)`: xóa bên Xiaozhi, `done` chỉ đúng khi đã đọc lại và cả hai danh sách đều trống
- `void ChatStore.deleteHistory(long deviceId)`: gọi trong transaction của người gọi
- `boolean SyncState.tryStartErase(long deviceId)`, `void SyncState.finishErase(long deviceId)`

**Trình tự một lượt:**
1. `PasswordGuard.check`, kiểm tra robot là của mình.
2. Giữ chỗ bằng `tryStartErase`. Đang có lượt đồng bộ thì trả 409 "Robot đang cập nhật, vui lòng thử lại sau vài giây".
3. Lấy trang đầu danh sách chat từ Xiaozhi, xóa bằng 4 luồng, lặp lại tới khi `total` bằng 0. Sau đó làm tương tự với trí nhớ.
4. Đọc lại cả hai danh sách. Chưa trống hoặc quá 8 giây thì trả `done: false`.
5. Đã trống: trong một transaction, khóa robot và kiểm tra vẫn là của mình, khóa các dòng `chat_session` của robot, xóa tin nhắn, xóa chat, gỡ chủ.

Trong lúc đang xóa, đồng bộ trả `COOLDOWN` và mở chat không tải thêm từ Xiaozhi. Khóa `chat_session` ở bước 5 để một chat đang tải dở không ghi thêm tin vào giữa chừng.

- [ ] **Step 1:** Test: `delete_removes_remote_and_local_then_unclaims`, `keep_makes_no_xiaozhi_request`, `missing_field_means_keep`, `chat_not_synced_yet_is_also_deleted`, `network_loss_halfway_keeps_owner_and_history_then_retry_finishes`, `expired_token_returns_503_and_keeps_owner`, `memory_failure_keeps_owner`, `250_chats_finish_over_several_calls`, `new_owner_sees_no_old_chat_after_sync`, `chat_created_while_erasing_is_deleted_too`, `sync_during_erase_returns_cooldown`, `opening_a_chat_during_erase_never_returns_500`, `repeat_after_success_returns_404`, `other_robot_is_untouched`, `pin_still_works`, `stranger_gets_404_and_nothing_is_deleted`.
- [ ] **Step 2:** Thấy hỏng, viết code, toàn bộ test đạt. Commit `feat: unclaim with permanent history deletion`.

### Task 11: Xóa một cuộc chat (mục 7)

**Files:** tạo `service/ChatDeleteService.java`; sửa `ChatController`, `ChatStore`; test `service/DeleteChatApiTest.java`.

**API:** `DELETE /devices/{id}/chats/{chatId}` trả 204. Chat không có hoặc không phải của mình trả 404.

Dùng chung chỗ giữ của Task 10, nên không chạy cùng lúc với đồng bộ hay xóa toàn bộ. Xóa bên Xiaozhi trước, thành công mới xóa trong database. Không đụng tới trí nhớ.

- [ ] **Step 1:** Test: `deleted_chat_does_not_come_back_after_sync`, `xiaozhi_failure_keeps_the_chat`, `already_deleted_on_xiaozhi_is_success`, `second_delete_returns_404`, `stranger_gets_404_and_xiaozhi_is_not_called`, `old_owner_gets_404_after_unclaim`, `other_chats_and_memories_are_untouched`, `deleting_the_only_chat_leaves_an_empty_list`, `delete_during_sync_returns_409`.
- [ ] **Step 2:** Thấy hỏng, viết code, toàn bộ test đạt. Commit `feat: delete a single chat`.

### Task 12: Xóa tài khoản (mục 5)

**Files:** tạo `controller/AccountController.java`, `service/AccountService.java`, `dto/request/DeleteAccountRequest.java`; sửa `UserRepository`, `DeviceRepository`, `DeviceService`; test `service/DeleteAccountApiTest.java`.

**API:** `POST /account/delete` với `{password}`, trả `{done, remaining}` như Task 10.

**Trình tự:** `PasswordGuard.check` → `eraseRemote` lần lượt từng robot trong cùng 8 giây → khi mọi robot đã trống, trong một transaction: khóa `app_user`, khóa các robot theo thứ tự ID, kiểm tra không có robot nào vừa được liên kết thêm, xóa chat, gỡ chủ, xóa mã email, xóa tài khoản → gửi email báo đã xóa.

`claimDevice` đổi sang khóa `app_user` **trước** khi khóa robot, cùng thứ tự với trình tự trên, để hai việc này không chờ nhau mãi.

- [ ] **Step 1:** Test: `deletes_user_robots_history_and_codes`, `account_without_robot_makes_no_xiaozhi_request`, `two_robots_are_both_erased`, `failure_on_second_robot_keeps_the_account`, `old_token_returns_401_after_deletion`, `email_can_register_again`, `robot_can_be_claimed_by_another_user`, `claim_during_deletion_never_leaves_an_orphan_or_deadlock`, `three_wrong_passwords_lock_deletion`, `owner_receives_deletion_mail`.
- [ ] **Step 2:** Thấy hỏng, viết code, toàn bộ test đạt. Commit `feat: delete account`.

### Task 13: App cho Phase 2

**Files:** sửa `unclaim_dialog.dart`, `unclaim_controller.dart`, `device_repository.dart`, `chat_history_screen.dart`, `chat_list_controller.dart`, `chat_repository.dart`, `settings_screen.dart`; tạo `features/settings/application/delete_account_controller.dart`, `features/settings/data/account_repository.dart`, `features/settings/presentation/widgets/delete_account_dialog.dart`, `core/erase/erase_loop.dart`; test tương ứng.

**Câu chữ:**
- **Gỡ robot**, hai lựa chọn, không chọn sẵn, chưa chọn thì nút gỡ bị khóa:
  - "Xóa vĩnh viễn": "Mọi cuộc trò chuyện và trí nhớ của robot sẽ bị xóa, không thể khôi phục."
  - "Giữ lại": "Người liên kết robot sau sẽ xem được các cuộc trò chuyện này."
- **Nhấn giữ một chat** → "Xóa cuộc trò chuyện" → hỏi lại: "Cuộc trò chuyện sẽ bị xóa vĩnh viễn, không thể khôi phục. Robot có thể vẫn nhớ một số điều đã nói."
- **Cài đặt → Xóa tài khoản:** "Tài khoản, mọi cuộc trò chuyện và trí nhớ của robot sẽ bị xóa vĩnh viễn, không thể khôi phục."
- Đang xóa: "Đang xóa, còn N cuộc trò chuyện". Lỗi: "Chưa xóa xong, vui lòng thử lại".

`erase_loop` gọi lại tới khi `done`. Ba lượt liền mà `remaining` không giảm thì dừng và báo lỗi. Người dùng bấm dừng được; phần đã xóa bên Xiaozhi không lấy lại được, và hộp thoại nói rõ điều này.

Mất mạng sau khi đã xóa xong: gỡ robot nhận 404, xóa chat nhận 404, xóa tài khoản nhận 401. Cả ba đều là đã thành công.

- [ ] **Step 1:** Test: từng câu chữ trên; chưa chọn thì không gỡ được; nhiều lượt hiện số giảm dần; không giảm thì dừng; đóng app giữa chừng rồi thử lại được; xóa chat xong thì biến khỏi danh sách và không nhảy vị trí cuộn; xóa tài khoản xong về màn hình đăng nhập và xóa bộ nhớ đệm; bấm hai lần chỉ gửi một request; nút xóa dùng được bằng trình đọc màn hình.
- [ ] **Step 2:** Thấy hỏng, viết code. `flutter analyze` sạch, toàn bộ test đạt. Commit `feat: delete history, single chat and account`.

### Task 14: Nghiệm thu Phase 2

- [ ] **Step 1:** Review độc lập, sửa lỗi thật kèm test.
- [ ] **Step 2:** Chạy app trên iPhone ảo và Android ảo với một **server Xiaozhi giả** và token giả trên máy Mac. Thử cả ba kiểu xóa, có ngắt mạng giữa chừng.
- [ ] **Step 3:** Cập nhật tài liệu, bảng tiến độ. **Dừng, báo cáo.**
- [ ] **Step 4:** *(Hỏi Product Owner)* Đưa Backend mới lên AWS, rồi cài app mới. Không cần chạy `update`.
- [ ] **Step 5:** *(Hỏi Product Owner)* Thử thật ít tốn dữ liệu nhất: xóa **một** cuộc chat trên app với robot demo. Không thử xóa toàn bộ trên robot demo, trừ khi Product Owner muốn. Nếu có thử, hôm sau xem trí nhớ có tự xuất hiện lại không.

---

## Đưa lên AWS (một lần cho cả hai phase)

Thay cho Task 8 Step 4 và Task 14 Step 4. **Hỏi Product Owner trước từng bước có dấu (!).** Product Owner đã quyết định xóa sạch database và đăng ký lại robot, nên không cần nâng cấp dữ liệu cũ.

1. Product Owner điền `MAIL_USERNAME`, `MAIL_PASSWORD` vào `backend.env`, và thay `JWT_SECRET` bằng giá trị mới. **Bắt buộc thay `JWT_SECRET`:** ID tài khoản bắt đầu lại từ 1, nên JWT cũ có thể trỏ nhầm sang tài khoản mới.
2. Build image, chép lên máy chủ cùng `Caddyfile` mới. Giữ image cũ với tag khác để quay lại.
3. (!) Dừng Backend. Tạo nhánh sao lưu trên Neon rồi xóa mọi bảng của `amimate_prod`.
4. (!) Chạy một lần với `update` để tạo bảng, kiểm tra `/health`, rồi chạy lại với `validate`.
5. Product Owner đăng ký lại robot (`provision`) và lưu PIN mới.
6. Cài app mới lên iPhone. App cũ không đăng ký được với Backend mới.
7. Kiểm tra: đăng ký bằng email thật, liên kết robot, đồng bộ chat, log không có dữ liệu riêng tư, RAM.
8. (!) Thử xóa **một** cuộc chat trên app với robot demo.
9. Merge `rebuild` vào `main`, sau khi Product Owner xác nhận Render đã tắt.

**24/12/2026:** đã xong bước 1 đến 4 và 6. Theo ý Product Owner, dùng `create` một lần thay cho xóa bảng rồi `update`, và không tạo nhánh sao lưu.

## Bổ sung sau kế hoạch: đổi mật khẩu trong Cài đặt

- `POST /api/v1/account/password` nhận `currentPassword`, `newPassword`; không đổi database.
- Thiết bị đang dùng nhận JWT mới, các thiết bị khác bị đăng xuất, có email báo.
- Sai mật khẩu hiện tại 5 lần thì chờ 15 phút, tính theo tài khoản. Không mở khóa các thao tác quan trọng: chỉ đặt lại qua email mới mở được.
- App: Cài đặt → Đổi mật khẩu, trong đó có "Quên mật khẩu?" dẫn tới màn hình lấy lại mật khẩu bằng email. Sai mã thì vẫn đăng nhập; đổi xong thì phải đăng nhập lại.

## Bổ sung sau kế hoạch: đổi tên robot

- `PATCH /api/v1/devices/{deviceId}` nhận `name` (1 đến 50 ký tự); chỉ chủ robot đổi được; không đổi cấu trúc database.
- App: nút cây bút cạnh tên robot ở màn hình các cuộc trò chuyện.
- Tên do chủ cũ đặt là dữ liệu của họ: gỡ robot kèm xóa dữ liệu, hoặc xóa tài khoản, thì tên trở về "AmiMate Robot". Gỡ mà giữ dữ liệu thì giữ tên.

## Không nằm trong kế hoạch này

Google Play còn cần các việc sau, làm sau Phase 2:
- Trang web để xin xóa tài khoản và trang chính sách quyền riêng tư.
- Khóa ký chính thức, khai báo dữ liệu, logo và ảnh cho cửa hàng.
- 12 người thử trong 14 ngày liên tục, nếu là tài khoản cá nhân mới.

Đăng nhập bằng tài khoản Google ("Đăng nhập với Google") cũng không nằm trong 7 mục.
