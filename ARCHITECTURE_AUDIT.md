# Báo cáo audit kiến trúc AmiMate

> **29/12/2026:** phần Xiaozhi trong tài liệu này không còn đúng. AmiMate giờ dùng máy chủ robot riêng, xem [ROBOT_SERVER_PLAN.md](ROBOT_SERVER_PLAN.md).

Ngày audit: 23/12/2026. Phạm vi: `AmiMateBE` (Spring Boot) và `amimateFE` (Flutter), gồm cả thay đổi chưa commit.

## 1. Kết luận

**Kiến trúc hiện tại phù hợp, không cần viết lại.** Một Spring Boot, một PostgreSQL và một app Flutter là đủ cho quy mô dưới 100 robot. Phân tách dữ liệu giữa các tài khoản hoạt động đúng trong mọi trường hợp đã thử.

Cần sửa trước khi dùng lâu dài:

1. **Đồng bộ có thể mất tin nhắn vĩnh viễn** sau một lần Xiaozhi lỗi tạm thời (A1, A2).
2. **Khóa chống dò PIN bị vượt qua** khi gửi nhiều request cùng lúc (B1).
3. **App chưa đúng thao tác làm mới đã chốt**, và chưa có unclaim (mục 6).

### Cách đọc báo cáo

| Nhãn | Ý nghĩa |
|---|---|
| **Đã xác nhận** | Tái hiện được bằng phép thử, hoặc suy ra trực tiếp từ code (có ghi rõ) |
| **Rủi ro** | Có thể xảy ra trong điều kiện nhất định, chưa tái hiện |
| **Giả định** | Cần kiểm chứng trên môi trường thật |

Mức độ được đánh giá theo bối cảnh hiện tại: dùng trong nhà, chưa có khách hàng.

### Cách kiểm chứng

- Test có sẵn: Backend 29/29 đạt, Flutter 46/46 đạt, `flutter analyze` không có lỗi. Chưa chạy `AmiMateApplicationTests`, vì test này cần PostgreSQL thật.
- Các phép thử bổ sung chạy trên bản sao của Backend với database H2 trong RAM và Xiaozhi giả lập. Không kết nối Neon hay Render.
- API Xiaozhi đã được gọi thật, chỉ đọc, với agent `2496934`.
- H2 không giống hoàn toàn PostgreSQL. Các lỗi dưới đây nằm ở logic Java, nhưng số liệu về tốc độ chỉ để tham khảo.

## 2. Hệ thống hiện tại

```text
Robot ↔ Xiaozhi
           ↑ GET chats/list, chats/messages (Bearer Token)
   XiaozhiApiClient ← XiaozhiSyncService → ChatLogService → PostgreSQL (Neon)
                             ↑                   ↑
                        ChatLogController   DeviceService ← DeviceController
                             ↑ REST + JWT
                        Flutter (Riverpod, GoRouter, Dio)
```

| Thành phần | Thực tế |
|---|---|
| Backend | Java 21, Spring Boot 4.1.1, JPA/Hibernate, jjwt 0.12.6 |
| Bảng dữ liệu | `app_user`, `device`, `chat_session`, `chat_log` |
| Flutter | Riverpod, GoRouter, Dio, `flutter_secure_storage` |
| Triển khai | Docker trên Render, database ở Neon Singapore |

### API

| API | Xác thực | Kiểm tra chủ robot |
|---|---|---|
| `POST /api/v1/auth/register`, `/login` | Không | – |
| `POST /api/v1/devices/provision` | `X-Admin-Secret` | – |
| `POST /api/v1/devices/claim` | JWT | PIN |
| `GET /api/v1/devices` | JWT | Lọc theo `userId` trong JWT |
| `GET /api/v1/logs` | JWT | Có |
| `GET /api/v1/logs/sessions` | JWT | Có |
| `POST /api/v1/logs/sync-xiaozhi` | JWT | Có |

### Xiaozhi: điều đã kiểm chứng trên 21 chat thật

- Danh sách chat trả về mới nhất trước, có `msg_count` và tiêu đề. `pageSize=100` dùng được.
- `id` và thời gian tin nhắn tăng dần trong một chat. `order=asc` và `order=desc` đều đúng.
- Không chat cũ nào có thêm tin sau khi chat mới bắt đầu.
- Chat dài nhất có 24 tin, nên mỗi chat chỉ cần 1 request.
- Tin `tool` chỉ xuất hiện khi gửi `includeTools=1`. Backend không gửi tham số này nên tin tool đã được ẩn.
- `msg_count` đôi khi lớn hơn số tin trả về 1 đơn vị. Trong 12 chat gần nhất, việc này chỉ gặp ở chat kết thúc bằng lời chào khi người dùng im lặng. Code so sánh `msg_count` với chính nó nên không bị ảnh hưởng.

## 3. Những phần làm tốt (KEEP)

- **Phân tách dữ liệu.** Đã thử bằng JWT của người khác trên cả 3 API chat: đều trả 404. Không có JWT: 401 ở các API đọc. Chủ robot: 200.
- **Chặn mặc định.** `anyRequest().denyAll()` trong `SecurityConfig.java:33`.
- **Đồng bộ tăng dần.** Có mốc tin cuối, dừng sớm khi duyệt danh sách, không ghi đè dữ liệu cũ.
- **Chống trùng.** Mã `xz-{chatId}-{messageId}` cộng với ràng buộc UNIQUE. Chat đang nói dở được ghép đúng câu trả lời ở lần sau (đã thử).
- **Không giữ kết nối database khi chờ Xiaozhi.** Gọi mạng nằm ngoài transaction.
- **Timeout có hiệu lực** (đã thử), có giới hạn số trang và kiểm tra cấu trúc response.
- **Báo rõ khi token Xiaozhi hết hạn** (`XiaozhiApiClient.java:182-186`), không ghi token vào log.
- **Mật khẩu dùng BCrypt**, PIN sinh bằng `SecureRandom`, so sánh secret theo thời gian cố định.
- **Không tìm thấy secret thật trong lịch sử Git của Backend** (tìm theo mẫu); `.env` chưa từng được commit.
- **Flutter:** JWT lưu trong secure storage, xóa khi đăng xuất hoặc gặp 401; code chia theo tính năng.

## 4. Vấn đề đồng bộ dữ liệu

### A1. Mất phần cuối của chat trước đó — Cao, đã xác nhận (đã tái hiện)

**Vị trí:** `XiaozhiSyncService.java:78-91`

```java
return chat.id() == latestSynced
        && (chat.msgCount() < 0 || chat.msgCount() != stored);
```

**Kịch bản:**
1. Chat A được lưu khi người dùng đang nói dở.
2. Người dùng nói tiếp, rồi bắt đầu chat B.
3. Lần đồng bộ sau: tải A lỗi, tải B thành công.
4. B trở thành chat mới nhất, nên A không bao giờ được tải lại dù `msg_count` khác.

**Kết quả thử:** ba lần đồng bộ tiếp theo đều không tải gì, chat A thiếu 1 trên 2 lượt.

**Hướng sửa:** tải lại mọi chat trong danh sách có `msg_count` khác DB, như đã chốt. Điều kiện dừng sớm ở dòng 78 cũng phải so `msg_count`. Test `fetchesNewChatsAndOnlyTheLatestSyncedChatWhenItsMessageCountChanged` đang bảo vệ hành vi cũ nên cần sửa theo.

### A2. Chat không có tiêu đề có thể bị bỏ sót — Trung bình, đã xác nhận (đã tái hiện)

**Vị trí:** `ChatLogService.java:102-104`, `XiaozhiSyncService.java:78`

Chat mới tải lỗi mà không có tiêu đề thì không được ghi vào `chat_session`, nên hệ thống không nhớ là còn thiếu. Nếu chat nằm từ trang 2 trở đi, lần sau code dừng ở trang 1 và không thấy nó nữa.

**Kết quả thử:** sau hai lần đồng bộ thành công, chat vẫn không có tin nào. Cả 21 chat thật đều có tiêu đề, nên lỗi này hiếm gặp.

**Hướng sửa:** ghi một dòng cho mọi chat trong danh sách trước khi tải tin nhắn.

### A3. Một tin quá dài làm mọi lần đồng bộ báo lỗi — Trung bình, đã xác nhận (đã tái hiện)

**Vị trí:** `XiaozhiSyncService.java:223-228`

Một tin dài hơn 10.000 ký tự làm cả chat đó không được lưu. Chat khác vẫn lưu, nhưng API luôn trả 502 và không tự hồi phục.

**Hướng sửa:** cắt bớt tin quá dài và ghi log; lỗi ở một chat không làm hỏng kết quả của các chat khác.

### A4. Lỗi liên tiếp không bị giới hạn tần suất — Thấp, đã xác nhận (đọc code)

**Vị trí:** `XiaozhiSyncService.java:64-65`

Khoảng cách giữa hai lần gọi chỉ tính sau khi thành công. Khi Xiaozhi lỗi hoặc token hết hạn, mỗi lần kéo đều gọi lại Xiaozhi. Có test đang giữ hành vi này (`doesNotStartTheCooldownWhenASyncFails`), nên cần đổi có chủ đích.

### A5. Không phân biệt "vừa cập nhật" với "không có gì mới" — Thấp, đã xác nhận (đọc code)

**Vị trí:** `XiaozhiSyncService.java:61-62`

Cả hai trường hợp đều trả về toàn số 0, nên app báo "thêm 0 lượt chat".

### A6. Lần đồng bộ đầu có thể vượt timeout của app — Thấp, rủi ro

App chờ tối đa 15 giây (`dio_provider.dart:21`), còn Backend tải 4 chat cùng lúc và chờ mỗi request tối đa 20 giây. Robot có nhiều chat cũ hoặc Xiaozhi chậm sẽ khiến app báo lỗi dù Backend vẫn đang lưu. Kéo lại lần nữa là có dữ liệu.

### A7. Danh sách bị lệch trang khi có chat mới — Thấp, rủi ro

**Vị trí:** `XiaozhiApiClient.java:152`

Một chat có thể xuất hiện ở cả hai trang và được tải hai lần song song. Ràng buộc UNIQUE sẽ chặn dữ liệu trùng nhưng người dùng thấy lỗi 500. Lần sau tự hết. Cách sửa là lọc trùng theo ID.

### A8. `msg_count` khi người dùng đang nói — Giả định

Nếu Xiaozhi tăng `msg_count` trước khi tin nhắn đọc được qua API, lần đồng bộ đó có thể thiếu câu trả lời cuối. Cần thử bằng cách đồng bộ khi robot đang trò chuyện.

### A9. Trạng thái đồng bộ chỉ nằm trong RAM — Thấp, đã xác nhận (đã thử)

**Vị trí:** `XiaozhiSyncService.java:32-33` (`syncing`, `lastSyncedAt`)

- **Khi khởi động lại:** chỉ mất khóa tạm và mốc giới hạn 10 giây. Tiến độ thật (`remote_msg_count`, `last_message_id`) nằm trong database.
- **Khi chạy hai server:** đã thử 20 lần cho hai server cùng đồng bộ một chat. Không lần nào có dữ liệu trùng hay thiếu, nhưng lần nào cũng có một bên nhận lỗi 500. Đồng bộ lại thì bình thường.

**Đánh giá:** giữ nguyên khi chạy một server. Cần khóa trong database trước khi chạy nhiều server.

### A10. `ExecutorService` không được đóng khi dừng ứng dụng — Thấp, đã xác nhận (đã thử)

**Vị trí:** `XiaozhiSyncService.java:34-38`

- Có đúng 4 thread, dùng chung cho mọi robot. Hàng đợi không giới hạn, và code không có bước đóng.
- Thread là daemon nên không chặn việc tắt server. Mỗi chat được lưu trong một transaction nên không bị ghi dở nửa chừng.
- Sau khi sửa A1 và A2, chat đang tải dở sẽ được tải lại ở lần sau. Vẫn nên thêm `@PreDestroy` cho gọn.

### Kết quả thử khi Xiaozhi chậm

30 robot cùng đồng bộ, mỗi robot 2 chat, mỗi chat mất 0,5 giây:

| Chỉ số | Kết quả |
|---|---|
| Lần đồng bộ chậm nhất | 7,7 giây |
| Thread đồng bộ | 4 |
| Kết nối database dùng cùng lúc | Tối đa 2 trên 10 |
| API đọc chat chậm nhất trong lúc đó | 10 ms (gọi service trực tiếp, database trong RAM) |

Xiaozhi chậm làm các lần đồng bộ phải chờ nhau, nhưng không làm nghẽn database hay việc đọc chat. Giới hạn 4 phù hợp với quy mô hiện tại.

## 5. Vấn đề bảo mật

### B1. Vượt khóa PIN bằng request song song — Trung bình, đã xác nhận (đã tái hiện)

**Vị trí:** `ClaimAttemptLimiter.java:21-39`, `DeviceService.java:54-69`

Việc kiểm tra khóa và ghi nhận lần sai là hai bước tách rời. Ngoài ra, một lần sai đến muộn sẽ xóa luôn khóa vừa đặt, vì `new State(failures, null)` bỏ mất `lockedUntil`.

**Kết quả thử:** gửi 400 PIN sai cùng lúc, 115 lần được kiểm tra thay vì tối đa 5. PIN chỉ có 1 triệu khả năng.

**Ảnh hưởng:** người lạ có thể chiếm robot **chưa claim** rồi đọc chat của robot đó. Mức độ sẽ là Cao khi bán ra ngoài.

### B2. Hai người claim cùng lúc đều được báo thành công — Thấp, đã xác nhận (đã tái hiện)

**Vị trí:** `DeviceService.java:56-73`

Cả hai nhận kết quả thành công, nhưng chỉ người ghi sau là chủ robot. Database vẫn chỉ có một chủ. Cách sửa là cập nhật có điều kiện `where owner_id is null`.

### B3. `ADMIN_SECRET` rỗng cho phép bất kỳ ai provision — Trung bình, đã xác nhận (đã tái hiện)

**Vị trí:** `DeviceController.java:36-38`

Khi secret là chuỗi rỗng, gửi header rỗng tạo được robot (201). Nếu biến hoàn toàn không tồn tại thì ứng dụng không khởi động, vì cấu hình không có giá trị mặc định (đọc code). Lỗi chỉ xảy ra khi cấu hình nhầm, dễ gặp lúc chuyển sang AWS.

### B4. Đăng nhập và đăng ký không giới hạn số lần — Trung bình, đã xác nhận (đọc code)

**Vị trí:** `SecurityConfig.java:30`, `AuthService.java:26-44`

Có thể đoán mật khẩu không giới hạn. Mỗi lần thử còn tốn CPU cho BCrypt, đáng chú ý trên máy nhỏ.

### B5. Đăng ký trả lỗi 500 trong hai trường hợp — Thấp, đã xác nhận (đã tái hiện)

- **Mật khẩu có dấu quá dài:** giới hạn là 72 ký tự (`RegisterRequest.java:7`) nhưng BCrypt giới hạn 72 byte. Mật khẩu gồm 30 chữ "ế" gây lỗi 500.
- **Hai request đăng ký cùng email đồng thời:** một thành công, còn lại nhận 500 thay vì 409.

### B6. Người lạ có thể khóa việc claim — Thấp, đã xác nhận (đã tái hiện)

Khóa tính theo robot, nên nhập sai 5 lần sẽ khiến người dùng thật bị chặn 15 phút dù nhập đúng PIN. Phản hồi 404, 409 và 400 cũng cho biết robot nào tồn tại và chưa được claim.

### B7. PIN lưu bằng SHA-256 không có khóa — Thấp, đã xác nhận (đọc code)

**Vị trí:** `ApiKeys.java`. Ai đọc được bảng `device` có thể tính ngược mọi PIN. Chấp nhận được khi dùng trong nhà.

### B8. Không thu hồi được phiên đăng nhập — Thấp, đã xác nhận (đọc code)

JWT mặc định sống 24 giờ, đăng xuất chỉ xóa token trên máy. Chưa có đổi hoặc quên mật khẩu.

### B9. Lỗi nhỏ khác — Thấp, đã xác nhận (đã tái hiện)

- Gọi URL không tồn tại với JWT hợp lệ trả **401** thay vì 404. App coi 401 là hết phiên nên sẽ tự đăng xuất (phần app: đọc code).
- `page=2147483647` trả lỗi 500 thay vì 400.

## 6. Flutter so với nghiệp vụ đã chốt

| Nghiệp vụ đã chốt | App hiện tại | Kết luận |
|---|---|---|
| Mở danh sách và đoạn chat chỉ đọc DB | Đúng | KEEP |
| Nút đồng bộ ở danh sách | Đúng | KEEP |
| Kéo danh sách thì đồng bộ rồi tải lại | Chỉ đọc DB (`chat_history_screen.dart:103-104`) | **Sai lệch** |
| Vuốt lên ở đáy đoạn chat để đồng bộ, vòng xoay ở đáy | Chỉ đọc DB và kích hoạt ở **đỉnh**, chỗ tin cũ nhất (`chat_conversation_screen.dart:74-79`) | **Sai lệch** |
| Nút đồng bộ trong đoạn chat | Chưa có | **Thiếu** |
| Vuốt xuống để xem tin cũ hơn | Đúng | KEEP |
| Báo "Vừa cập nhật" khi kéo lại trong 10 giây | Báo "thêm 0 lượt", giới hạn là 30 giây | **Sai lệch** |
| Ẩn tin tool, giữ bong bóng "Không có nội dung" | Đúng | KEEP |
| Unclaim có xác nhận mật khẩu | Chưa có ở cả Backend và app | **Thiếu** |

Vì sao kéo ở đỉnh: danh sách dùng `reverse: true`, và `RefreshIndicator` của Flutter trong trường hợp này chỉ kích hoạt ở phía tin cũ nhất (đã kiểm tra trong mã nguồn Flutter).

Các điểm khác:

- **C1. Tải lại lỗi làm mất nội dung đang xem** — Thấp, đã xác nhận (đọc code). `refresh()` thay cả màn hình bằng trang lỗi (`chat_history_controller.dart`). Nên giữ nội dung cũ và báo lỗi ngắn.
- **C2. 401 luôn làm app đăng xuất** (`auth_interceptor.dart:40`). API unclaim khi sai mật khẩu **không được trả 401**.
- **C3. Bản Android release dùng khóa debug và ID `com.example.amimate`** (`build.gradle.kts:19,36`). iOS cũng dùng `com.example.amimate`. Cần đổi trước khi phát hành, chưa cần khi test trong nhóm.
- **C4. Code không dùng:** `FeaturePlaceholderScreen` không được gọi ở đâu; `chatHistoryProvider` và `ChatHistoryController` chỉ còn test dùng.
- **C5. Tài liệu lệch code:** README và `FE_Implementation_Phases.md` ghi mặc định là `localhost`, code mặc định là Render. `AmiMate_Architecture_Spec_v3.md` chưa mô tả `GET /logs/sessions`.

## 7. Database

| Vấn đề | Mức độ | Loại | Đánh giá |
|---|---|---|---|
| Schema do Hibernate tự sửa (`ddl-auto=update`), không có migration | Trung bình | Đã xác nhận | Không sửa được cột đã có, không có lịch sử phiên bản |
| Thiếu index theo `(device_id, session_id, ...)` | Thấp | Đã xác nhận | Chưa ảnh hưởng ở quy mô này, nên thêm vào entity |
| Không có khóa ngoại giữa các bảng | Thấp | Đã xác nhận | Chưa có chức năng xóa nên chưa gây lỗi |
| `upsertSessions` đọc lại mọi chat của robot sau mỗi chat | Thấp | Đã xác nhận | Chỉ đáng kể khi robot có hàng trăm chat |
| Schema thật trên Neon có khớp code không | – | Giả định | Kiểm tra log khởi động ở lần deploy đầu tiên |

**Phân trang: giữ nguyên.** Offset có thể trả trùng khi có tin mới chen vào, nhưng app đã lọc trùng theo ID. Mỗi trang có 50 lượt, còn chat dài nhất mới 24 tin. Cursor pagination chưa đem lại lợi ích đủ lớn.

## 8. Triển khai và tài nguyên

| Nội dung | Kết quả | Loại |
|---|---|---|
| RAM | Khoảng 400 MB khi rảnh, 440 MB sau 300 lượt đăng ký; heap tối đa 256 MB | Đo trên macOS, chỉ để ước lượng |
| Khởi động | 2,3 giây trên máy phát triển, với H2 | t3.micro sẽ chậm hơn |
| t3.micro (1 GB) | Đủ dùng, nên thêm swap | Giả định, cần đo lại trên EC2 |
| Docker | Chạy bằng quyền root, dùng JDK thay vì JRE, bỏ qua test khi build | Đã xác nhận |
| Build trên EC2 | Maven có thể thiếu RAM ở máy 1 GB; nên build ở máy khác | Rủi ro |
| Kiểm tra sức khỏe | Không có endpoint nào truy cập được để kiểm tra server | Đã xác nhận |
| Neon | Chưa cấu hình connection pool và SSL trong code | Giả định: có thể đã nằm trong URL trên Render |

### Biến môi trường

| Biến trên Render | Code sử dụng | Khi chuyển EC2 |
|---|---|---|
| `SPRING_DATASOURCE_URL` | Spring tự ghi đè `spring.datasource.url` | Giữ |
| `DB_USERNAME`, `DB_PASSWORD` | Có | Giữ. Nếu thiếu, code âm thầm dùng giá trị mặc định |
| `SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT` | Spring tự đọc | Giữ |
| `JWT_SECRET`, `JWT_EXPIRATION_MINUTES` | Có | Giữ. Đổi secret sẽ đăng xuất mọi người |
| `ADMIN_SECRET` | Có | Giữ, không được để rỗng (B3) |
| `XIAOZHI_BEARER_TOKEN` | Có | Giữ. Đổi token cần khởi động lại, không cần sửa code |
| `PORT` | **Không dùng**, port cố định 8080 | Có thể bỏ |

File `.env` trên máy phát triển còn `FACTORY_SECRET` cũ và thiếu `ADMIN_SECRET`, nên Backend sẽ không khởi động nếu chỉ dựa vào file này.

## 9. Phân loại thành phần

| Thành phần | Phân loại | Lý do |
|---|---|---|
| Kiến trúc tổng thể, cấu trúc package | KEEP | Đơn giản, đúng quy mô |
| Kiểm tra quyền sở hữu, JWT, BCrypt | KEEP | Đã thử hoặc đọc code, hoạt động đúng |
| `XiaozhiApiClient` | IMPROVE | Lọc trùng chat (A7) |
| `XiaozhiSyncService` | IMPROVE | A1–A5, A10, thêm đồng bộ một chat |
| `ChatLogService` | IMPROVE | A2, đọc lại dữ liệu thừa |
| `DeviceService` | IMPROVE | B2, thêm unclaim |
| `ClaimAttemptLimiter` | REPLACE | Logic khóa sai (B1); thay bên trong, giữ vai trò |
| `AuthService` | IMPROVE | B4, B5 |
| Quản lý schema | KEEP | Product Owner chọn giữ `ddl-auto=update`; đủ cho các thay đổi trong kế hoạch |
| Dockerfile | IMPROVE | Quyền root, JRE |
| Màn hình chat Flutter | IMPROVE | Mục 6 |
| `FeaturePlaceholderScreen`, `chatHistoryProvider`, `ChatHistoryController` | REMOVE | Không còn được app dùng |
| Hàm `list` 4 tham số (`ChatLogService.java:174`) | REMOVE | Không có nơi gọi |

## 10. Chưa kiểm chứng

- Hành vi trên Render, Neon và EC2 thật.
- Đồng bộ khi robot đang trò chuyện (A8).
- Response của Xiaozhi khi token hết hạn: code xử lý mã 401 nhưng chưa thử thật.
- Lỗ hổng đã biết trong thư viện phụ thuộc.
- App trên thiết bị thật; phần Flutter chỉ đọc code và chạy test tự động.

## 11. Lưu ý trước khi sửa code

`amimateFE` có **21 file đã sửa nhưng chưa commit**, `AmiMateBE` có 1 file (chỉ khác ký tự xuống dòng cuối file). Cần commit phần này trước để có mốc quay lại.
