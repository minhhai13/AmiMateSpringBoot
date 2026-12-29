# Kế hoạch triển khai AmiMate

> **29/12/2026:** phần Xiaozhi trong tài liệu này không còn đúng. AmiMate giờ dùng máy chủ robot riêng, xem [ROBOT_SERVER_PLAN.md](ROBOT_SERVER_PLAN.md).

Trạng thái: **Product Owner đã duyệt ngày 23/12/2026**, đang thực hiện. Chưa đụng Neon, Render hay AWS.

**Goal:** Xây lại phần robot, chat và đồng bộ của Backend cùng app theo thiết kế đã chốt, chạy đủ test trên PostgreSQL thật, sẵn sàng đưa lên AWS.

**Architecture:** Một Spring Boot, một PostgreSQL, một app Flutter. Backend đọc chat từ DB; chỉ gọi Xiaozhi khi đồng bộ danh sách hoặc mở chat chưa có nội dung. Mỗi chat tải đủ một lần.

**Tech Stack:** Java 21, Spring Boot 4.1.1, Hibernate, PostgreSQL 17, Testcontainers 2.0.5; Flutter 3.47.6, Riverpod 3, GoRouter, Dio.

**Spec:** [TARGET_ARCHITECTURE.md](TARGET_ARCHITECTURE.md). Người thực hiện phải đọc cả hai. "Mục X" trong tài liệu này là mục của spec.

## Tiến độ và cách bắt đầu lại

Cập nhật bảng này sau mỗi task, để biết đang ở đâu.

| Task | Trạng thái | Commit |
|---|---|---|
| 0 | Xong. Tag `before-rebuild` ở cả hai repo, app 46/46 | Backend `6fc8c31`, app `e8a8c3f` |
| 1 | Xong | `b1be674` |
| 2 | Xong | `e970d7e` |
| 3 | Xong | `ae4a94c` |
| 4 | Xong, đã review độc lập và sửa, 50/50 test Backend đạt | `049c67c` và commit `fix: address independent review…` |
| 5 | Xong | `70fb1ba` |
| 6 | Xong | `7b12d30` |
| 7 | Xong | `c3f7902` |
| 8 | Xong, đã review độc lập và sửa, 121/121 test Backend đạt | `6f9974f` và commit `fix: address independent review of tasks 5-8` |
| 9 | Xong, 289 MB sau tải | `build: slim container for 1 GB host` |
| 10 | Xong | app `0d6649d` |
| 11, 12 | Xong, làm chung một commit | app `63be762` |
| 13 | Xong, đã review độc lập và sửa, 91/91 test app đạt, đã bấm thử trên iPhone ảo | app `553ab4e` và commit `fix: address independent review of tasks 10-13` |
| 14 | Xong phần dùng dữ liệu cũ (kết quả ở cuối Task 14). Còn Step 4: cần robot, Product Owner đang không có robot bên cạnh | – |

**Khi làm tiếp:**
1. Kiểm tra Product Owner đã duyệt kế hoạch này chưa. Chưa thì không sửa code.
2. Đọc `TARGET_ARCHITECTURE.md`, bảng trên, rồi task đang làm.
3. `git status` và `git log --oneline -5` ở cả hai repo; phải đang ở nhánh `rebuild`.
4. `docker info` chạy được; chưa được thì nhờ Product Owner mở Docker Desktop.

**Cách thực hiện đã chốt:** làm tuần tự, viết test trước, mỗi task một commit. Review độc lập ở bốn mốc: sau Task 4, 8, 13 và ở Task 14 Step 0; sửa lỗi thật rồi mới báo cáo Product Owner.

**Ghi chú về máy phát triển (đã kiểm tra 23/12/2026):**
- `AmiApp` không phải git repo; `AmiMateBE` và `amimateFE` là hai repo riêng, `origin/main` khớp với `main` trên máy.
- Java 21.0.9, Maven 3.10.0 qua `./mvnw`, Flutter 3.47.6, Docker 29.1.3 (arm64), đã tải image `postgres:17-alpine`.
- `.env` của Backend có `DB_HOST` (trỏ về máy local, không phải Neon), `JWT_SECRET`, `ADMIN_SECRET`; không có `DB_PASSWORD` và `XIAOZHI_BEARER_TOKEN`. Không in giá trị ra màn hình.
- Spring Boot 4: `@AutoConfigureMockMvc` nằm trong `org.springframework.boot.webmvc.test.autoconfigure`; Jackson 3 dùng package `tools.jackson`. Testcontainers 2: lớp `org.testcontainers.postgresql.PostgreSQLContainer`.
- Chạy toàn bộ test Backend nhanh hơn: `./mvnw -o test -DforkCount=3` (khoảng 40 giây).
- macOS không có lệnh `timeout`; zsh không tự tách từ trong `$BIEN`.
- Mốc test trước khi sửa: Backend 29/29 (chưa tính `AmiMateApplicationTests` cần database), app 46/46, `flutter analyze` sạch.

**Được làm khi đã duyệt kế hoạch:** sửa code, chạy test, commit trên `rebuild`. **Phải hỏi trước:** push, merge vào `main`, mọi thao tác trên Neon, Render, AWS, và gọi Xiaozhi thật (Task 14).

## Global Constraints

- App không bao giờ gọi Xiaozhi trực tiếp.
- Không hardcode, không commit, không ghi log secret, JWT, bearer token, PIN, mật khẩu hay nội dung chat.
- Mọi truy vấn chat kiểm tra người dùng → robot → chat. Không phải của mình thì trả 404.
- App tự đăng xuất khi nhận 401, nên lỗi từ Xiaozhi hoặc sai mật khẩu khi unclaim **không được** trả 401.
- Xiaozhi: `pageSize=100`; kết nối 2 giây, đọc 4 giây; tối đa 4 request cùng lúc cho toàn server; không bắt đầu request mới sau 8 giây.
- Giới hạn đồng bộ mỗi robot: tay 10 giây, tự động 5 phút. Mở lại chat vừa tải lỗi: 3 giây.
- Không giữ transaction khi gọi mạng.
- JSON: `deviceId`, `agentId` là chuỗi 1–18 chữ số; `chatId`, `messageId` là số.
- Câu chữ trong app bằng tiếng Việt, đúng như spec mục 8 và 10.
- Test Backend chạy trên PostgreSQL qua Testcontainers, không dùng H2. Test không gọi Xiaozhi thật.
- Làm trên nhánh `rebuild` ở cả hai repo. **Không merge vào `main`, không push** khi chưa hỏi Product Owner, vì Render có thể tự deploy từ `main`.

## Review Focus

1. **Tin nhắn có emoji, ký tự NUL hoặc rất dài:** lưu và hiện đúng, không làm hỏng cả lượt đồng bộ → Task 6.
2. **Hai điện thoại đồng bộ cùng lúc:** một bên chạy, bên kia nhận `COOLDOWN` kèm danh sách, không lỗi → Task 7.
3. **Chủ gỡ robot khi đang đồng bộ:** không lộ chat cho chủ cũ → Task 8.
4. **Token Xiaozhi hết hạn khi người dùng đang dùng app:** thấy lỗi nhẹ, vẫn đọc được chat cũ, không bị đăng xuất → Task 7 và 11.
5. **Đăng xuất rồi đăng nhập tài khoản khác trên cùng điện thoại:** không thấy chat của tài khoản trước → Task 11.

## Tổng quan

| Task | Nội dung | Lợi ích | Rủi ro chính |
|---|---|---|---|
| 0 | Tạo mốc an toàn | Quay lại được bất cứ lúc nào | Không |
| 1 | Nền test PostgreSQL, cấu hình, `/health` | Test sát thực tế | Cần bật Docker Desktop |
| 2 | Sửa đăng ký và mã lỗi | Hết lỗi 500 đã tái hiện | Thấp |
| 3 | Bảng dữ liệu mới, bỏ code chat cũ | Nền cho mọi phần sau | Nhánh tạm thời chưa có API chat |
| 4 | Claim và unclaim | Khóa PIN hoạt động thật | Khóa dòng và transaction |
| 5 | Kết nối Xiaozhi | Nhanh, lỗi rõ ràng | Xiaozhi đổi API |
| 6 | Lưu và đọc chat | Không mất, không trùng tin | SQL riêng cho PostgreSQL |
| 7 | Đồng bộ danh sách | Ít request nhất | Phần khó nhất |
| 8 | Mở chat chưa tải, tự bù | Không hiện trang trống | Tải trùng khi mở cùng lúc |
| 9 | Đóng gói cho máy 1 GB | Sẵn sàng lên AWS | RAM chỉ đo gần đúng |
| 10 | App: model và API mới | App hiểu Backend mới | Phải đi cùng Backend |
| 11 | App: danh sách chat | Tự đồng bộ, không khuyết | Hợp nhất danh sách |
| 12 | App: đoạn chat | Gọn, mở lại thấy ngay | Thấp |
| 13 | App: gỡ robot | Đổi chủ được | Thấp |
| 14 | Chạy thử toàn bộ với robot thật | Xác nhận trước khi lên AWS | Cần token Xiaozhi |

Thứ tự bắt buộc: 0 → 1 → 2 → 3 → 4 → 5 → 6 → 7 → 8 → 9, rồi 10 → 11 → 12 → 13 → 14. **Dừng báo cáo Product Owner sau Task 4, 8, 13 và 14.**

Việc đưa lên AWS, tạo database mới trên Neon và tắt Render thuộc Giai đoạn 6, không nằm trong kế hoạch này.

## Cấu trúc file Backend

Gốc: `src/main/java/com/minhhai/amimate/`.

| File | Trạng thái | Trách nhiệm |
|---|---|---|
| `entity/{Device,ChatSession}.java` | Viết lại | Bảng theo mục 7 |
| `entity/ChatMessage.java`, `entity/MessageRole.java` | Mới | Từng tin nhắn |
| `security/AdminSecretVerifier.java` | Mới | Kiểm tra `ADMIN_SECRET` |
| `exception/WrongPinException.java` | Mới | Sai PIN, không rollback |
| `integration/xiaozhi/XiaozhiClient.java`, `XiaozhiApiClient.java`, `XiaozhiExceptions.java` | Chuyển và viết lại | Ranh giới với Xiaozhi |
| `service/ChatFetcher.java` | Mới | Lật trang và kiểm tra đủ, không đụng DB |
| `service/ChatStore.java` | Mới | Mọi thao tác ghi chat |
| `service/ChatQueryService.java` | Mới | Đọc chat từ DB |
| `service/SyncState.java` | Mới | Giới hạn thời gian và bộ đếm trong RAM |
| `service/ChatSyncService.java` | Mới | Điều phối đồng bộ |
| `controller/ChatController.java`, `controller/HealthController.java` | Mới | API |
| `ChatLog*`, `XiaozhiSyncService`, `ClaimAttemptLimiter`, `ApiKeys`, DTO cũ | Xóa | – |

`ChatFetcher` và `SyncState` không có trong bảng thành phần của spec. Chúng được tách từ `ChatSyncService` để phần thuật toán khó nhất test được mà không cần DB hay mạng.

---

### Task 0: Tạo mốc an toàn

**Vấn đề:** app có 21 file chưa commit, Backend có 1 file; sửa chồng lên sẽ không tách được. **Lợi ích:** quay lại được. **Rủi ro:** không.

- [x] **Step 1:** Product Owner đã commit phần sửa dở và tạo nhánh `rebuild` ở cả hai repo; `main` giữ nguyên bản đang chạy.
- [x] **Step 2:** Đánh dấu bản cũ ở mỗi repo: `git tag before-rebuild main`. Không push.
- [x] **Step 3:** Chạy `flutter test` trong `amimateFE` để có mốc so sánh, mong đợi 46/46.

---

### Task 1: Nền test PostgreSQL, cấu hình, `/health`

**Vấn đề:** test hiện tại không chạy trên PostgreSQL; `ADMIN_SECRET` rỗng vẫn khởi động; URL lạ trả 401. **Lợi ích:** mọi task sau được kiểm tra trên đúng loại database. **Rủi ro:** cần Docker Desktop đang chạy.

**Files:**
- Modify: `pom.xml`, `src/main/resources/application.properties`, `config/SecurityConfig.java`, `controller/DeviceController.java`
- Create: `controller/HealthController.java`, `security/AdminSecretVerifier.java`
- Test: `src/test/java/com/minhhai/amimate/PostgresTestBase.java`, `HttpBasicsTest.java`, `security/AdminSecretVerifierTest.java`, `support/MutableClock.java`, `src/test/resources/application-test.properties`; sửa `AmiMateApplicationTests.java`

**Interfaces — Produces:**
- `abstract class PostgresTestBase`: `@SpringBootTest @AutoConfigureMockMvc`, một container dùng chung cho mọi lớp test; `protected MockMvc mvc`; `protected String bearer(long userId)` tạo JWT thật; `protected void clearDb()` chạy trước mỗi test.
- `MutableClock extends Clock`: giờ thật cộng độ lệch, `void advance(Duration d)`; thay bean `Clock` trong test để thử các mốc 3 giây, 10 giây, 60 giây, 5 phút, 15 phút mà không phải chờ.
- `AdminSecretVerifier(String secret)`, `boolean matches(String candidate)`; bean `Clock`.

- [x] **Step 1:** Thêm dependency phạm vi test: `spring-boot-starter-webmvc-test`, `spring-boot-testcontainers`, `org.testcontainers:testcontainers-postgresql`, `org.testcontainers:testcontainers-junit-jupiter` (phiên bản do Spring Boot quản lý). Image `postgres:17-alpine`. `application-test.properties` chứa giá trị giả cho JWT, admin secret, mật khẩu DB và token Xiaozhi, để test **không đọc `.env`** và không bao giờ nối tới database thật.
- [x] **Step 2: Viết test thất bại**

```java
// AdminSecretVerifierTest
assertThrows(IllegalStateException.class, () -> new AdminSecretVerifier(""));
assertThrows(IllegalStateException.class, () -> new AdminSecretVerifier("123456789012345"));   // 15 ký tự
assertTrue(new AdminSecretVerifier("1234567890123456").matches("1234567890123456"));
assertFalse(new AdminSecretVerifier("1234567890123456").matches(null));

// HttpBasicsTest extends PostgresTestBase
mvc.perform(get("/health")).andExpect(status().isOk());                                          // không cần JWT
mvc.perform(get("/api/v1/khong-ton-tai").header("Authorization", bearer(1))).andExpect(status().isNotFound());
mvc.perform(get("/api/v1/devices")).andExpect(status().isUnauthorized());
```

- [x] **Step 3:** Chạy `./mvnw test -Dtest='AdminSecretVerifierTest,HttpBasicsTest'`. Mong đợi: FAIL.
- [x] **Step 4:** Cài đặt.
  - `GET /health` trả `{"status":"UP"}`, không gọi repository nào.
  - `SecurityConfig`: cho phép `/health` và dispatcher `ERROR`; `anyRequest().authenticated()` thay `denyAll()`.
  - `DeviceController` dùng `AdminSecretVerifier`.
  - `application.properties`: bỏ dòng `preferred_instant_jdbc_type`; bỏ mật khẩu DB mặc định; `spring.http.clients.connect-timeout=2s`, `read-timeout=4s`; `xiaozhi.sync.cooldown-seconds` mặc định 10; thêm nhóm Hikari và Tomcat đúng như mục 11.
- [x] **Step 5:** Chạy `./mvnw test`. Mong đợi: PASS toàn bộ, gồm `AmiMateApplicationTests` trước đây chưa chạy được.
- [x] **Step 6:** `ADMIN_SECRET` trong `.env` đã đổi tên xong. Commit `test: run backend tests on PostgreSQL; harden startup config`.

---

### Task 2: Sửa đăng ký và mã lỗi

**Vấn đề:** mật khẩu 30 chữ "ế" và hai lần đăng ký cùng lúc đều gây lỗi 500. **Lợi ích:** thông báo đúng. **Rủi ro:** thấp.

**Files:** Modify `service/AuthService.java`; Test `service/AuthApiTest.java`

- [x] **Step 1: Viết test thất bại**

```java
void password_over_72_bytes_returns_400()          // "ế".repeat(30) → 400, không phải 500
void password_of_exactly_72_bytes_is_accepted()    // "a".repeat(72) → 201
void twenty_simultaneous_registrations_same_email() // đúng 1 mã 201, 19 mã 409, 1 dòng trong app_user
void wrong_password_returns_401()
```

- [x] **Step 2:** Chạy `./mvnw test -Dtest=AuthApiTest`. Mong đợi: test mật khẩu quá 72 byte và test đăng ký cùng lúc FAIL.
- [x] **Step 3:** Trong `register`: đếm byte UTF-8, quá 72 ném `ApiException(400, "Mật khẩu quá dài")`; `saveAndFlush` và đổi `DataIntegrityViolationException` thành 409 "Email đã được đăng ký".
- [x] **Step 4:** Chạy lại, mong đợi PASS. Commit `fix: registration returns 400/409 instead of 500`.

---

### Task 3: Bảng dữ liệu mới, bỏ code chat cũ

**Vấn đề:** bảng cũ lưu theo "lượt hỏi–đáp" nên ghép sai và mất tin. **Lợi ích:** lưu đúng từng tin. **Rủi ro:** từ đây đến Task 7 nhánh `rebuild` chưa có API chat; `main` không bị ảnh hưởng.

**Files:**
- Rewrite: `entity/Device.java`, `entity/ChatSession.java`, `repository/{DeviceRepository,ChatSessionRepository}.java`, `dto/response/DeviceResponse.java`, `service/DeviceService.java` (phần provision, danh sách)
- Create: `entity/ChatMessage.java`, `entity/MessageRole.java`, `repository/ChatMessageRepository.java`
- Delete: `entity/ChatLog.java`, `repository/ChatLogRepository.java`, `service/{ChatLogService,XiaozhiSyncService,ClaimAttemptLimiter}.java`, `controller/ChatLogController.java`, `security/ApiKeys.java`, DTO `ChatLogResponse`, `ChatSessionResponse`, `PageResponse`, `XiaozhiSyncResponse`; test `ChatSummaryTest`, `XiaozhiSyncServiceTest`, `ChatLogImportTest`. `XiaozhiClient` và `XiaozhiApiClient` cũ giữ đến Task 5.
- Test: `SchemaTest.java`, `service/ProvisionApiTest.java`

**Interfaces — Produces:**
- `Device`: `Long id, Long agentId, String name, AppUser owner, Instant claimedAt, String pinHash, int failedPinAttempts, Instant pinLockedUntil, Instant createdAt`
- `ChatSession`: `Long id, Device device, Long xiaozhiChatId, String title, Instant remoteCreatedAt, Integer messageCount, Integer remoteMsgCount, boolean downloaded`
- `ChatMessage`: `Long id, ChatSession session, Long xiaozhiMessageId, MessageRole role, String content, Instant createdAt`; `enum MessageRole { USER, ASSISTANT }`
- `DeviceResponse(String deviceId, String name, Instant createdAt, Instant claimedAt)`
- `Optional<Device> DeviceService.findOwned(long userId, long agentId)` và `Device requireOwned(long userId, long agentId)` (404 nếu không phải của mình)

- [x] **Step 1: Viết test thất bại**

```java
// SchemaTest: đọc information_schema và pg_indexes của container
void every_time_column_is_timestamptz()
void unique_constraints_exist()       // app_user(email), device(agent_id), chat_session(device_id,xiaozhi_chat_id), chat_message(session_id,xiaozhi_message_id)
void owner_id_has_index_and_foreign_keys_exist()   // 3 khóa ngoại
void message_content_is_text()
void validate_mode_accepts_schema_created_by_update()  // khởi động context thứ hai với ddl-auto=validate trên cùng container

// ProvisionApiTest
void provision_returns_six_digit_pin_and_stores_bcrypt_hash()   // pin_hash bắt đầu bằng "$2"
void provision_same_agent_twice_returns_409()
void agent_id_of_19_digits_returns_400()
void wrong_or_missing_admin_secret_returns_403()
void device_id_in_json_is_a_string()
```

- [x] **Step 2:** Chạy `./mvnw test -Dtest='SchemaTest,ProvisionApiTest'`. Mong đợi: FAIL.
- [x] **Step 3:** Viết entity theo bảng ở mục 7, quan hệ `@ManyToOne(fetch = LAZY)`. Đổi pattern trong `ProvisionDeviceRequest` và `ClaimDeviceRequest` thành `^\d{1,18}$`. PIN băm bằng `PasswordEncoder`. Xóa các file ở danh sách Delete; claim tạm bỏ đến Task 4.
- [x] **Step 4:** Chạy `./mvnw test`, mong đợi PASS. Commit `feat!: new schema for devices, chats and messages`.

---

### Task 4: Claim và unclaim

**Vấn đề:** 400 lần đoán PIN cùng lúc thì 115 lần được so; hai người claim cùng lúc đều thành công; chưa có unclaim. **Lợi ích:** đúng 5 lần thử, đúng 1 chủ. **Rủi ro:** quên `noRollbackFor` thì khóa PIN vô tác dụng, nên có test riêng.

**Files:** Modify `service/DeviceService.java`, `controller/DeviceController.java`, `repository/DeviceRepository.java`; Create `exception/WrongPinException.java`, `dto/request/UnclaimDeviceRequest.java`; Test `service/ClaimApiTest.java`, `service/UnclaimApiTest.java`

**Interfaces — Produces:**
- `Optional<Device> DeviceRepository.findByAgentIdForUpdate(Long agentId)` với `@Lock(PESSIMISTIC_WRITE)`
- `DeviceService.claimDevice(long userId, ClaimDeviceRequest req)`; `DeviceService.unclaim(long userId, long agentId, String password)`
- `POST /api/v1/devices/{deviceId}/unclaim`, body `{"password":"..."}`, thành công trả 204

- [x] **Step 1: Viết test thất bại**

```java
// ClaimApiTest
void five_wrong_pins_then_locked()            // 400 ×5, lần 6 → 429; DB: failed_pin_attempts=5
void right_pin_while_locked_returns_429()
void lock_expires_after_15_minutes()          // lùi pin_locked_until về quá khứ; sai 1 lần → đếm = 1
void four_wrong_then_right_resets_counter()
void four_hundred_concurrent_wrong_pins()     // đúng 5 mã 400, 395 mã 429
void forty_concurrent_right_pins()            // đúng 1 mã 200, 39 mã 409
void already_claimed_returns_409_and_unknown_device_returns_404()
void claim_sets_claimed_at()

// UnclaimApiTest
void wrong_password_returns_400_not_401()
void unclaim_clears_owner_and_keeps_pin_and_chats()
void other_user_gets_404()
void device_can_be_claimed_again_with_same_pin()
void unclaim_and_claim_at_once_leave_a_consistent_owner()   // owner và claimed_at cùng có hoặc cùng rỗng
```

- [x] **Step 2:** Chạy `./mvnw test -Dtest='ClaimApiTest,UnclaimApiTest'`. Mong đợi: FAIL.
- [x] **Step 3:** `claimDevice` có `@Transactional(noRollbackFor = WrongPinException.class)`, thứ tự: khóa dòng → 404 → đã có chủ 409 → đang khóa 429 → so PIN. Lần sai thứ 5 đặt `pinLockedUntil = now + 15 phút`. `WrongPinException extends ApiException`, mã 400. Dùng bean `Clock` cho thời gian. `unclaim` cũng khóa dòng bằng `findByAgentIdForUpdate`.
- [x] **Step 4:** Chạy lại, mong đợi PASS. Sau đó tạm đổi về `@Transactional` thường, xác nhận `five_wrong_pins_then_locked` FAIL, rồi đổi lại.
- [x] **Step 5:** Commit `feat: atomic claim with persistent PIN lock, unclaim`. **Dừng, báo cáo Product Owner.**

---

### Task 5: Kết nối Xiaozhi

**Vấn đề:** client cũ mở quá 15 giây, token hết hạn vẫn gọi, thiếu `total` để kiểm tra đủ. **Lợi ích:** nhanh, lỗi rõ ràng. **Rủi ro:** Xiaozhi đổi API; khi đó báo lỗi chứ không ghi sai.

**Files:** Create `integration/xiaozhi/{XiaozhiClient,XiaozhiApiClient,XiaozhiExceptions}.java`; Delete hai file cũ trong `service/`; Test `integration/xiaozhi/XiaozhiApiClientTest.java` (viết lại từ test cũ)

**Interfaces — Produces:**

```java
public interface XiaozhiClient {
    int PAGE_SIZE = 100;
    record Chat(long id, String title, Integer msgCount, Instant createdAt) {}      // title, msgCount có thể null
    record Message(long id, String role, String content, Instant createdAt) {}      // content null → ""
    record Page<T>(List<T> items, int total) {}
    Page<Chat> listChats(long agentId, int page, Instant deadline);
    Page<Message> listMessages(long chatId, int page, Instant deadline);            // order=asc, không gửi includeTools
}
```

- Trong `XiaozhiExceptions`: `Unavailable` (502, mạng hoặc 5xx), `BadData` (502, sai cấu trúc hoặc không đạt kiểm tra), `TokenRejected` (503), `DeadlineReached` (502). Tất cả kế thừa `ApiException`.

- [x] **Step 1: Viết test thất bại** (dùng `MockRestServiceServer`; test cuối dùng `com.sun.net.httpserver.HttpServer`)

```java
void list_uses_page_size_100_and_reads_total_and_created_at()
void messages_use_order_asc_without_includeTools()
void missing_msg_count_and_title_become_null()
void missing_total_or_list_throws_BadData()
void expired_token_throws_TokenRejected_without_any_request()   // JWT test có exp trong quá khứ
void missing_token_throws_TokenRejected()
void unreadable_token_still_tries_the_request()
void after_401_no_request_for_60_seconds()                      // Clock giả
void never_more_than_4_requests_at_once()                       // 20 luồng
void no_request_starts_after_deadline_even_when_waiting_for_a_slot()
void slow_server_fails_within_6_seconds()
void log_never_contains_token_or_message_content()              // OutputCaptureExtension
```

- [x] **Step 2:** Chạy `./mvnw test -Dtest=XiaozhiApiClientTest`. Mong đợi: FAIL.
- [x] **Step 3:** Cài đặt. `Semaphore(4, true)` với `tryAcquire` đến `deadline`. Đọc `exp` từ phần payload của JWT khi khởi động; còn dưới 24 giờ thì ghi cảnh báo, không ghi token. Nhận 401 thì nhớ mốc và từ chối trong 60 giây.
- [x] **Step 4:** Chạy lại, mong đợi PASS. Commit `feat: rewrite Xiaozhi client with deadline and token checks`.

---

### Task 6: Lưu và đọc chat

**Vấn đề:** code cũ tính danh sách từ mọi tin nhắn và cắt tin dài. **Lợi ích:** đọc nhanh, không mất nội dung. **Rủi ro:** dùng SQL riêng của PostgreSQL, nên chỉ test trên PostgreSQL.

**Files:** Create `service/{ChatStore,ChatQueryService}.java`, `controller/ChatController.java`, `dto/response/{CursorPage,ChatResponse,MessageResponse}.java`; Test `service/ChatStoreTest.java`, `service/ChatReadApiTest.java`

**Interfaces — Produces:**

```java
record PendingChat(long sessionId, long xiaozhiChatId, Integer remoteMsgCount) {}
record ChangedChat(long sessionId, long xiaozhiChatId, int oldCount, int newCount) {}
record SaveListResult(int newChats, List<ChangedChat> changedChats) {}

// ChatStore: mỗi hàm một transaction, không gọi mạng
Set<Long> existingChatIds(long deviceId, Collection<Long> chatIds);
SaveListResult saveList(long deviceId, List<XiaozhiClient.Chat> chats);
List<PendingChat> pending(long deviceId);                                     // mới nhất trước
boolean saveContent(PendingChat chat, List<XiaozhiClient.Message> messages);  // trả về downloaded

// DTO
record CursorPage<T>(List<T> items, boolean hasMore) {}
record ChatResponse(long chatId, String title, Instant occurredAt, Integer messageCount) {}
record MessageResponse(long messageId, String role, String content, Instant createdAt) {}

// ChatQueryService
CursorPage<ChatResponse> chats(long userId, long agentId, Long before, int size);
CursorPage<MessageResponse> messages(long userId, long agentId, long chatId, Long before, int size);
```

- [x] **Step 1: Viết test thất bại**

```java
// ChatStoreTest
void save_list_inserts_new_and_counts_them()
void null_title_does_not_overwrite_existing_title()
void changed_msg_count_marks_chat_not_downloaded_and_keeps_messages()
void missing_msg_count_does_not_trigger_reload()          // null trong response, và null đang lưu → lần đầu có số
void save_content_is_all_or_nothing()                     // lỗi ở tin thứ 3 → 0 tin, downloaded=false
void save_content_twice_creates_no_duplicates()
void count_changed_while_loading_keeps_chat_pending()     // remote_msg_count khác PendingChat.remoteMsgCount → false
void stores_emoji_and_200000_characters_and_strips_nul()  // "A\u0000B😀" → "AB😀"
void message_count_equals_rows_in_db()

// ChatReadApiTest
void lists_30_newest_chats_and_has_more()                 // 31 chat
void before_returns_older_chats_without_overlap()
void messages_newest_first_with_before()                  // 120 tin, size 50 → 50, 50, 20
void size_0_or_101_returns_400()
void other_user_unclaimed_device_and_chat_of_other_device_return_404()
void former_owner_gets_404_after_unclaim()
void anonymous_gets_401()
void role_values_are_USER_and_ASSISTANT()
```

- [x] **Step 2:** Chạy `./mvnw test -Dtest='ChatStoreTest,ChatReadApiTest'`. Mong đợi: FAIL.
- [x] **Step 3:** Cài đặt. Ghi tin bằng `JdbcTemplate.batchUpdate` với `INSERT ... ON CONFLICT DO NOTHING`. Đánh dấu bằng:

```sql
update chat_session
   set message_count = (select count(*) from chat_message where session_id = :id),
       downloaded = (remote_msg_count is not distinct from :countBeforeLoading)
 where id = :id
returning downloaded
```

Đọc `size + 1` dòng để biết `hasMore`. API: `GET /api/v1/devices/{deviceId}/chats` (mặc định 30), `GET .../chats/{chatId}/messages` (mặc định 50). Ở task này API tin nhắn chỉ đọc DB.
- [x] **Step 4:** Chạy lại, mong đợi PASS. Commit `feat: chat storage and read API`.

---

### Task 7: Đồng bộ danh sách

**Vấn đề:** lỗi giữa chừng làm mất tin vĩnh viễn; một chat lỗi làm hỏng cả lượt. **Lợi ích:** đúng 1 + N request, lỗi thì lần sau tự bù. **Rủi ro:** phần khó nhất; có test ngẫu nhiên đối chiếu với kết quả mô phỏng.

**Files:** Create `service/{ChatFetcher,SyncState,ChatSyncService}.java`, `dto/response/SyncResponse.java`; Modify `controller/ChatController.java`; Test `service/ChatFetcherTest.java`, `service/SyncStateTest.java`, `service/ChatSyncApiTest.java`, `support/FakeXiaozhi.java`

**Interfaces:**
- Consumes: `XiaozhiClient` (Task 5), `ChatStore`, `ChatQueryService` (Task 6), `DeviceService.requireOwned` (Task 3)
- Produces:

```java
// ChatFetcher
List<XiaozhiClient.Chat> fetchList(long agentId, Function<Collection<Long>, Set<Long>> existing, Instant deadline);
List<XiaozhiClient.Message> fetchMessages(long chatId, Instant deadline);   // ném BadData nếu không đạt 4 điều kiện mục 5.4

// SyncState (RAM, dùng Clock)
boolean tryStartList(long deviceId, boolean auto);   // false → COOLDOWN; mốc thời gian tính lúc bắt đầu
void finishList(long deviceId);
void recordBadData(long sessionId);
void clearBadData(long sessionId);
boolean mayAutoLoad(long sessionId);                 // false từ lần thứ 5
boolean mayOpen(long sessionId);                     // false trong 3 giây sau lần mở lỗi
void recordOpenFailure(long sessionId);

// ChatSyncService
SyncResponse sync(long userId, long agentId, boolean auto);

record SyncResponse(SyncStatus status, int newChats, int pendingChats, CursorPage<ChatResponse> chats) {}
enum SyncStatus { UPDATED, NO_CHANGE, COOLDOWN, PARTIAL }
```

- `FakeXiaozhi implements XiaozhiClient` (test): chat trong RAM, đếm request, đặt được tỷ lệ lỗi, xóa chat hoặc tin giữa hai trang, thêm tin vào chat, đổi `msgCount`, chặn một request đến khi test cho chạy.

- [x] **Step 1: Viết test thất bại**

```java
// ChatFetcherTest
void stops_at_page_containing_a_known_oldest_chat()  // DB 300; 99, 100, 150 chat mới → 1, 2, 2 request
void reads_all_pages_when_db_is_empty()              // 250 chat → 3 request
void total_dropping_between_pages_throws_Unavailable()
void new_chat_between_pages_is_only_deduplicated()
void ids_not_descending_inside_a_page_throws_BadData()
void messages_rejected_when_total_changes_or_is_zero_or_ids_missing_or_role_unknown()
void chat_with_250_messages_needs_3_requests()

// SyncStateTest
void manual_limit_10_seconds_auto_limit_5_minutes_shared_timestamp()
void running_sync_blocks_second_one_and_failure_still_counts()
void fifth_bad_data_stops_auto_loading()

// ChatSyncApiTest
void first_sync_of_21_chats_uses_22_requests()
void nothing_new_uses_1_request_and_returns_NO_CHANGE()
void two_new_chats_use_3_requests_and_return_UPDATED()
void one_failing_chat_returns_PARTIAL_and_next_sync_repairs_it()
void list_failure_writes_nothing_and_returns_502()
void grown_chat_is_reloaded_exactly_once()                  // 2, 1, 1 request
void chat_that_never_matches_stops_after_5_syncs_and_is_not_pending()   // 2,2,2,2,2,1,1,1 request
void stopped_chat_is_tried_again_when_its_msg_count_changes()
void two_phones_at_once_second_gets_COOLDOWN_with_chats()
void rejected_token_returns_503_never_401_and_stops_remaining_chats()
void slow_xiaozhi_whole_sync_stays_under_15_seconds()
void random_histories_never_lose_messages()                 // 300 lịch sử, seed cố định, có lỗi mạng, xóa, chat lớn dần;
                                                            // sau 1 lượt không lỗi: DB chứa mọi tin còn trên FakeXiaozhi
void sync_other_users_device_returns_404_and_calls_nothing()
```

- [x] **Step 2:** Chạy `./mvnw test -Dtest='ChatFetcherTest,SyncStateTest,ChatSyncApiTest'`. Mong đợi: FAIL.
- [x] **Step 3:** Cài `ChatFetcher.fetchList` đúng theo mã giả ở mục 5.2 và `fetchMessages` theo mục 5.4. Không tự thử lại.
- [x] **Step 4:** Cài `ChatSyncService.sync`:
  1. `requireOwned`, rồi `tryStartList`; không được thì trả `COOLDOWN` kèm trang đầu.
  2. `deadline = now + 8 giây`; `fetchList` → `saveList`.
  3. `pending` lọc bằng `mayAutoLoad`, nộp vào một `ExecutorService` cố định 4 thread dùng chung toàn server (đóng khi tắt ứng dụng).
  4. Mỗi chat: `fetchMessages` → `saveContent`. `BadData` → `recordBadData`; `TokenRejected` → bỏ các chat còn lại; lỗi khác → giữ chờ.
  5. `finishList` trong `finally`. `pendingChats` không tính chat đã thôi tự tải. Trạng thái: `PARTIAL` nếu còn chờ; `UPDATED` nếu có chat mới hoặc vừa tải nội dung; còn lại `NO_CHANGE`.
  6. Ngay sau `saveList`, với mỗi `ChangedChat`: gọi `clearBadData` và ghi cảnh báo chỉ gồm `chatId` cùng hai con số. Chỉ đồng bộ danh sách mới tăng bộ đếm 5 lần; mở chat bị lỗi thì không tăng.
- [x] **Step 5:** `POST /api/v1/devices/{deviceId}/sync?auto=false`. Chạy lại, mong đợi PASS.
- [x] **Step 6:** Commit `feat: chat list sync with 1+N requests`.

---

### Task 8: Mở chat chưa tải và tự bù

**Vấn đề:** chat có trong danh sách nhưng chưa có nội dung sẽ hiện trang trống. **Lợi ích:** mở là có. **Rủi ro:** hai người mở cùng lúc gây tải trùng.

**Files:** Modify `service/ChatSyncService.java`, `controller/ChatController.java`; Test `service/OpenChatApiTest.java`

**Interfaces — Produces:** `void ChatSyncService.ensureDownloaded(long userId, long agentId, long chatId)`

- [x] **Step 1: Viết test thất bại**

```java
void opening_downloaded_chat_uses_0_requests()
void opening_missing_chat_uses_1_request_then_0()
void two_people_opening_same_chat_share_one_request()
void opening_while_list_sync_loads_it_shares_the_request()
void failure_without_content_returns_502_and_retry_within_3_seconds_calls_nothing()
void failure_with_old_content_still_returns_200_with_old_messages()
void before_parameter_never_calls_xiaozhi()
void unknown_chat_returns_404_and_calls_nothing()
void unclaim_during_download_hides_chat_from_former_owner()   // chặn FakeXiaozhi, unclaim, cho chạy tiếp → 404
void opening_still_tries_after_5_bad_syncs()
```

- [x] **Step 2:** Chạy `./mvnw test -Dtest=OpenChatApiTest`. Mong đợi: FAIL.
- [x] **Step 3:** Tách phần tải một chat thành `loadOnce(PendingChat, Instant deadline)`, dùng chung cho Task 7, gộp yêu cầu trùng bằng `ConcurrentHashMap<Long, CompletableFuture<Void>>` theo `sessionId`, luôn gỡ khỏi map khi xong. Controller chỉ gọi `ensureDownloaded` khi không có `before`, sau đó mới đọc qua `ChatQueryService` (kiểm tra chủ lại lần nữa).
- [x] **Step 4:** Chạy `./mvnw test`, mong đợi PASS toàn bộ. Commit `feat: load missing chat on open`. **Dừng, báo cáo Product Owner.**

**Kết quả chạy với Xiaozhi thật (23/12/2026, Product Owner cho phép, chỉ đọc, database tạm):** robot `2496934` có 21 chat, 247 tin; mọi tin, tiêu đề, giờ và thứ tự khớp với dữ liệu gốc. Số request đúng thiết kế: lần đầu 22, không có gì mới 1, bấm lại ngay 0, mở chat chưa tải 1, 2 chat mới cộng 1 chat đổi số tin 4. Token sai chữ ký: Xiaozhi trả 401, app nhận 503, lần sau không gọi nữa, vẫn đọc được chat cũ. Log không có token hay nội dung chat. Chưa thử được: chat trên 100 tin (dài nhất 24) và chat vừa nói xong với robot (Task 14).

---

### Task 9: Đóng gói cho máy 1 GB

**Vấn đề:** image dùng JDK, chạy quyền root, JVM mặc định tốn RAM. **Lợi ích:** sẵn sàng cho t3.micro. **Rủi ro:** số đo trên máy Mac chỉ gần đúng; đo thật ở Giai đoạn 6.

**Files:** Modify `Dockerfile`, `README.md`; Create `.dockerignore`, `deploy/{compose.yaml,Caddyfile,.env.example}`

- [x] **Step 1:** `Dockerfile`: bước build dùng `FROM --platform=$BUILDPLATFORM` để Maven không phải chạy giả lập x86 trên máy Mac; chạy bằng `eclipse-temurin:21-jre-alpine`, user không phải root, `JAVA_TOOL_OPTIONS` đúng các cờ JVM ở mục 11. `.dockerignore` loại `.env`, `.git`, `target`, `*.md`.
- [x] **Step 2:** `compose.yaml`: Backend `mem_limit: 512m`, Caddy `mem_limit: 96m`, `restart: unless-stopped`, giới hạn log `10m` × 3 file. `.env.example` chỉ có tên biến, không có giá trị.
- [x] **Step 3:** Build `docker build --platform linux/amd64 -t amimate-be .`, rồi xác nhận image không chứa `.env`: `docker run --rm --entrypoint ls amimate-be -la /app`.
- [x] **Step 4:** Build thêm bản arm64 để đo RAM, vì chạy giả lập x86 cho số đo sai. Chạy cùng một PostgreSQL tạm, kiểm tra `GET /health` trả 200; lặp lại với `SPRING_JPA_HIBERNATE_DDL_AUTO=validate`; ghi lại `docker stats` khi rảnh và sau 2.500 lượt đọc. Mong đợi: dưới 460 MB, không bị dừng.
- [x] **Step 5:** Viết lại `README.md`: biến môi trường, API mới, cách thêm robot, cách đổi token. Commit `build: slim container for 1 GB host`.

**Kết quả đo (23/12/2026, container arm64 trên máy Mac, giới hạn 512 MB):** 241 MB khi rảnh; 289 MB sau khi đồng bộ 300 chat và 2.650 lượt gọi với 20 kết nối cùng lúc; không lỗi, không bị dừng. Khởi động 3 giây. Chế độ `validate` chạy được. Vẫn phải đo lại trên EC2.

---

### Task 10: App — model và API mới

**Vấn đề:** app đang hiểu dữ liệu theo "lượt chat" và API cũ. **Lợi ích:** khớp Backend mới. **Rủi ro:** app và Backend phải chuyển cùng lúc.

**Files** (gốc `amimateFE/lib/features/`):
- Create: `chat_log/data/models/{chat_summary,chat_message,cursor_page,sync_result}.dart`, `chat_log/data/repositories/chat_repository.dart`
- Modify: `device/data/models/device_response.dart` (thêm `DateTime? claimedAt`), `device/presentation/screens/claim_device_screen.dart` (mã robot tối đa 18 chữ số thay vì 20, khớp Backend)
- Test: `test/features/chat_log/chat_repository_test.dart`, `test/features/device/device_controller_test.dart`

Các file model và repository cũ được xóa ở Task 12, sau khi không còn màn hình nào dùng.

**Interfaces — Produces:**

```dart
class ChatSummary { final int chatId; final String? title; final DateTime occurredAt; final int? messageCount; String get displayTitle; }
class ChatMessage { final int messageId; final bool isUser; final String content; final DateTime createdAt; }
class CursorPage<T> { final List<T> items; final bool hasMore; }
enum SyncStatus { updated, noChange, cooldown, partial }
class SyncResult { final SyncStatus status; final int newChats; final int pendingChats; final CursorPage<ChatSummary> chats; }

class ChatRepository {
  Future<CursorPage<ChatSummary>> getChats(String deviceId, {int? before});
  Future<SyncResult> sync(String deviceId, {required bool auto});
  Future<CursorPage<ChatMessage>> getMessages(String deviceId, int chatId, {int? before});
}
```

- [x] **Step 1: Viết test thất bại**

```dart
test('parses chats, messages and sync result from the spec examples', ...);  // đúng JSON ở mục 8
test('messageCount null means not downloaded', ...);
test('unknown status or missing field throws FormatException', ...);
test('omits before when null and sends auto=true for auto sync', ...);
test('HTTP 502 becomes ApiFailure with the server message', ...);
test('parses claimedAt', ...);
testWidgets('robot id of 19 digits is rejected in the form', ...);
```

- [x] **Step 2:** Chạy `flutter test test/features/chat_log/chat_repository_test.dart`. Mong đợi: FAIL. Cài đặt, chạy lại, mong đợi PASS.
- [x] **Step 3:** Commit `feat: models and repository for the new chat API`.

---

### Task 11: App — danh sách chat

**Vấn đề:** kéo làm mới không gọi Xiaozhi, người dùng không thấy chat mới. **Lợi ích:** mở ra là tự cập nhật. **Rủi ro:** hợp nhất sai làm khuyết danh sách hoặc mất vị trí cuộn.

**Files:** Create `chat_log/application/{chat_list_controller,merge_chats}.dart`; Rewrite `chat_log/presentation/screens/chat_history_screen.dart`; Modify `lib/app.dart`; Test `test/features/chat_log/{merge_chats_test,chat_list_test}.dart`, sửa `test/features/device/dashboard_test.dart` (đang kiểm tra đường dẫn `logs/sessions`)

**Interfaces — Produces:**

```dart
({List<ChatSummary> items, bool hasMore}) mergeFirstPage(List<ChatSummary> current, bool currentHasMore, CursorPage<ChatSummary> page);

final chatListProvider = AsyncNotifierProvider.family<ChatListController, ChatListState, String>(...);  // không autoDispose
class ChatListController {
  Future<SyncResult?> sync({required bool auto});   // null nếu đang chạy; lỗi: giữ dữ liệu, ném ApiFailure cho màn hình
  Future<void> loadMore();
  Future<void> reloadFirstPage();                   // chỉ đọc DB
}
```

- [x] **Step 1: Viết test thất bại**

```dart
// merge_chats_test
test('new chats go on top and existing ones are updated', ...);
test('no overlap with hasMore replaces the whole list', ...);      // hơn 30 chat mới
test('keeps older loaded chats and their hasMore when overlapping', ...);
// chat_list_test
testWidgets('shows stored chats first, then syncs once with auto=true', ...);
testWidgets('auto sync COOLDOWN shows nothing; failure keeps the list and shows a snackbar', ...);
testWidgets('pull and button both sync with auto=false', ...);
testWidgets('returning from background on this screen auto syncs', ...);
testWidgets('PARTIAL shows "Còn 3 đoạn chat chưa tải, kéo để thử lại"', ...);
testWidgets('background sync keeps the scroll position', ...);
testWidgets('messageCount null shows "Chưa tải"', ...);
testWidgets('shows "Cuộc trò chuyện sẽ hiện sau khi bạn nói xong"', ...);
testWidgets('503 from the server does not sign the user out', ...);
test('signing out clears cached chats before another account signs in', ...);
```

- [x] **Step 2:** Chạy `flutter test test/features/chat_log`. Mong đợi: các test mới FAIL.
- [x] **Step 3:** Cài đặt.
  - Mỗi lần vào màn hình đều gọi `sync(auto: true)`; Backend quyết định có gọi Xiaozhi hay không. Kết quả luôn kèm trang đầu nên không cần gọi thêm API đọc danh sách.
  - Tự đồng bộ trong `initState` sau khi có dữ liệu DB, và trong `AppLifecycleListener.onResume` khi đây là màn hình trên cùng.
  - `app.dart` lắng nghe `authControllerProvider`; chuyển sang `unauthenticated` thì `invalidate` `chatListProvider`.
  - Trong `chat_history_test.dart`, xóa các test của màn hình danh sách cũ; giữ test đoạn chat đến Task 12. Đoạn chat vẫn dùng code cũ cho đến Task 12.
  - Phụ đề mỗi chat: "N tin nhắn · ngày giờ". Bỏ dòng đếm tổng. Quay về từ chat "Chưa tải" thì gọi `reloadFirstPage()`.
- [x] **Step 4:** Chạy lại, mong đợi PASS. Commit `feat: chat list with background sync`.

---

### Task 12: App — đoạn chat

**Vấn đề:** hiện theo lượt, có "Không có nội dung". **Lợi ích:** mỗi tin một bong bóng; mở lại thấy ngay. **Rủi ro:** thấp.

**Files:** Create `chat_log/application/chat_conversation_controller.dart`; Rewrite `chat_log/presentation/screens/chat_conversation_screen.dart`; Delete `chat_log/application/chat_history_controller.dart`, `chat_log/data/models/{chat_log_page_response,chat_log_response,chat_session_page_response,chat_session_response,xiaozhi_sync_response}.dart`, `chat_log/data/repositories/chat_log_repository.dart`, `core/widgets/feature_placeholder_screen.dart`; Test `test/features/chat_log/chat_conversation_test.dart`, sửa `test/features/device/dashboard_test.dart` (đang kiểm tra đường dẫn `logs`), xóa `chat_history_test.dart` khi mọi hành vi còn giá trị đã có test mới

**Interfaces — Produces:** `chatConversationProvider` theo khóa `({String deviceId, int chatId})`, không autoDispose; `ChatConversationController.loadOlder()`, `retry()`

- [x] **Step 1: Viết test thất bại**

```dart
testWidgets('newest message is at the bottom, each message has its own bubble and time', ...);
testWidgets('scrolling up loads older messages with before = oldest id', ...);   // 50 + 50 + 20, không trùng
testWidgets('there is no refresh indicator and no sync button', ...);
testWidgets('load failure shows "Thử lại" and retry works', ...);
testWidgets('empty content is not shown', ...);
testWidgets('opening the same chat again makes no request', ...);
testWidgets('opening again after a failed load tries again', ...);
testWidgets('failure while loading older keeps current messages', ...);
testWidgets('changed messageCount in the list makes the chat reload once', ...);
test('signing out clears cached conversations', ...);
```

- [x] **Step 2:** Chạy `flutter test test/features/chat_log`, mong đợi FAIL.
- [x] **Step 3:** Cài đặt. `ChatListController` `invalidate` đoạn chat khi `messageCount` của nó đổi; `app.dart` `invalidate` thêm `chatConversationProvider` khi đăng xuất. Đường dẫn `chatId` không phải số thì hiện lỗi thay vì văng app. Chạy lại, mong đợi PASS.
- [x] **Step 4:** Chạy `flutter analyze` (không cảnh báo) và `flutter test` (PASS toàn bộ). Commit `feat: message-level conversation screen`.

---

### Task 13: App — gỡ robot

**Vấn đề:** chưa gỡ được robot; "Đã kết nối" hiện ngày tạo thay vì ngày liên kết. **Lợi ích:** đổi chủ được. **Rủi ro:** bấm nhầm, nên có mật khẩu và cảnh báo.

**Files:** Create `device/presentation/widgets/unclaim_dialog.dart`, `device/application/unclaim_controller.dart`; Modify `device/data/repositories/device_repository.dart`, `device/presentation/screens/dashboard_screen.dart`; Test `test/features/device/unclaim_test.dart`, `dashboard_test.dart`

**Interfaces — Produces:** `Future<void> DeviceRepository.unclaim(String deviceId, String password)`

- [x] **Step 1: Viết test thất bại**

```dart
testWidgets('card shows claimedAt', ...);
testWidgets('dialog warns that the next owner can read old chats', ...);
testWidgets('wrong password shows the server message and keeps the user signed in', ...);  // 400
testWidgets('success removes the device and clears its cached chats', ...);
testWidgets('password field is cleared when the dialog closes', ...);
```

- [x] **Step 2:** Chạy `flutter test test/features/device`, mong đợi FAIL; cài đặt với menu "Gỡ liên kết robot" trên thẻ robot; chạy lại, mong đợi PASS.
- [x] **Step 3:** `flutter analyze` và `flutter test` đều sạch. Commit `feat: unclaim device`. **Dừng, báo cáo Product Owner.**

---

### Task 14: Chạy thử toàn bộ với robot thật

**Vấn đề:** test dùng Xiaozhi giả. **Lợi ích:** xác nhận trước khi lên AWS. **Rủi ro:** cần token; chỉ đọc, chỉ robot của Product Owner.

- [x] **Step 0:** Review độc lập toàn bộ khác biệt giữa `main` và `rebuild` ở hai repo; sửa các lỗi thật trước khi thử.
- [x] **Step 1:** Product Owner tự đặt `XIAOZHI_BEARER_TOKEN` trong `.env` trên máy. Chạy Backend với PostgreSQL tạm trong Docker, truyền `SPRING_DATASOURCE_URL`, `DB_USERNAME`, `DB_PASSWORD` khi chạy để ghi đè `.env`; **không dùng Neon**. Chạy app trên Simulator với địa chỉ máy local.
- [x] **Step 2:** Đăng ký, provision, claim, vào danh sách chat. Mong đợi: mọi chat hiện có, log cho thấy 1 + N request.
- [x] **Step 3:** So số tin từng chat trong DB với `total` của Xiaozhi: khớp 100%.
- [ ] **Step 4:** Product Owner nói chuyện với robot khoảng 2 phút rồi dừng. Tải chat ngay khi vừa xuất hiện, 1 phút sau tải lại và so sánh (mục 13). Kết quả ghi vào mục 13.
- [x] **Step 5:** Ngắt mạng giữa lúc đồng bộ, bật lại, kéo làm mới. Mong đợi: đủ chat, không trùng.
- [x] **Step 6:** Gỡ robot, claim lại bằng tài khoản khác: thấy chat cũ; tài khoản đầu không còn thấy.
- [ ] **Step 7:** Ghi kết quả, cập nhật `TARGET_ARCHITECTURE.md` nếu có khác biệt. **Dừng, xin duyệt sang Giai đoạn 6.**

**Kết quả (23/12/2026, 21 chat và 247 tin thật của robot `2496934`, chỉ đọc, database tạm):**

| Tình huống | Kết quả |
|---|---|
| Đồng bộ lần đầu | 22 request, 1,4 giây, khớp 247/247 tin; tải lại sau 65 giây không đổi |
| Mất mạng ngay từ đầu | 502, không lưu gì |
| Mất mạng giữa chừng | Lưu 8 chat, báo `PARTIAL` còn 13; có mạng lại thì bù đủ bằng 14 request |
| Backend bị tắt ngang khi đang đồng bộ | Không có chat lưu dở; bật lại và đồng bộ thì đủ, không trùng |
| 2 chat mới (giả lập bằng cách xóa 2 chat mới nhất trong database tạm) | 3 request |
| Gỡ robot rồi đổi chủ | Chủ cũ nhận 404 ở mọi API; chủ mới thấy đủ chat cũ, 0 request. Chủ mới được gán bằng SQL; nhận bằng PIN đã có test riêng |
| App trên iPhone ảo | Danh sách và đoạn chat thật hiện đúng |

Step 0 đã thay bằng các lần review độc lập sau Task 4, 8 và 13, cộng lại phủ toàn bộ thay đổi. Khi mất kết nối, HTTP client của Java gửi lại mỗi request một lần (đã ghi ở mục 5.6 của spec).

**Lưu ý:** Xiaozhi ghi nhận robot này kết nối lần cuối ngày 25/10/2026.

## Cách quay lại

- Trong khi làm: mỗi task là một commit, bỏ được riêng từng task cuối.
- Cả đợt: `git switch main`. Render, Neon và app đang dùng không bị đụng đến trong toàn bộ kế hoạch này.
