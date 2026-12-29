# Kế hoạch cải thiện AmiMate (bản nháp)

> **29/12/2026:** phần Xiaozhi trong tài liệu này không còn đúng. AmiMate giờ dùng máy chủ robot riêng, xem [ROBOT_SERVER_PLAN.md](ROBOT_SERVER_PLAN.md).

Trạng thái: **chờ Product Owner duyệt, chưa triển khai mục nào.** Mã vấn đề (A1, B1…) tham chiếu [ARCHITECTURE_AUDIT.md](ARCHITECTURE_AUDIT.md).

## 1. Nguyên tắc

- Giữ kiến trúc hiện tại: một Spring Boot, một PostgreSQL, một app Flutter.
- Mỗi mục là một thay đổi nhỏ, có test, commit riêng.
- Với lỗi đã tái hiện: viết test thất bại trước, rồi sửa.
- Thay đổi API được sửa ở Backend và app cùng đợt.

## 2. Thứ tự thực hiện

| Đợt | Nội dung | Vì sao ở vị trí này |
|---|---|---|
| 0 | Tạo mốc an toàn | App đang có 21 file chưa commit |
| 1 | Sửa lỗi mất dữ liệu khi đồng bộ | Quan trọng nhất, phạm vi nhỏ |
| 2 | Sửa bảo mật | Nên xong trước khi đưa lên AWS |
| 3 | Làm mới trong app và unclaim | Dựa trên logic đồng bộ đã sửa ở đợt 1 |
| 4 | Index, khóa ngoại và làm sạch dữ liệu test | Làm sau khi entity đã ổn định |
| 5 | Chuẩn bị AWS và dọn code | Ngay trước Giai đoạn 6 |

## 3. Đợt 0: Tạo mốc an toàn

### 0.1 Commit code hiện tại
- **Giải pháp:** Product Owner xem lại và cho phép commit thay đổi đang có ở hai repo, sau đó tạo nhánh làm việc.
- **Ảnh hưởng:** không đổi hành vi.
- **Kiểm thử:** Backend 29 test và Flutter 46 test vẫn đạt.

### 0.2 Sửa `.env` trên máy phát triển
- **Giải pháp:** đổi `FACTORY_SECRET` thành `ADMIN_SECRET`; thêm `.env.example` chỉ có tên biến.
- **Rủi ro:** thấp. File `.env` không nằm trong Git.

## 4. Đợt 1: Đồng bộ

### 1.1 Không mất tin nhắn khi tải lỗi (A1, A2)
- **Giải pháp:**
  1. Trước khi tải tin, ghi mọi chat trong danh sách vào `chat_session`. Chat cần tải được đánh dấu "chưa xong" bằng `remote_msg_count = null`, giữ nguyên mốc `last_message_id`.
  2. Tải chat chưa có, chat chưa xong và chat có `msg_count` khác DB.
  3. Chỉ dừng duyệt danh sách khi cả trang đã xong và `msg_count` đều khớp.
- **File:** `XiaozhiSyncService`, `ChatLogService`, test liên quan. Không đổi schema.
- **Lợi ích:** tự tải bù sau lỗi. Khi không có gì mới vẫn chỉ tốn 1 request.
- **Rủi ro:** nếu Xiaozhi đổi `msg_count` của chat cũ thì tốn thêm 1 request cho chat đó.
- **Kiểm thử:** hai kịch bản đã tái hiện, và khởi động lại giữa lúc đồng bộ.

### 1.2 Lỗi ở một chat không làm hỏng cả lần đồng bộ (A3, A7)
- **Giải pháp:** cắt tin dài hơn 10.000 ký tự và ghi log (không ghi nội dung); lọc trùng chat theo ID; trả kết quả "đồng bộ một phần" thay vì 502 khi vẫn có chat lưu được.
- **File:** `XiaozhiSyncService`, `XiaozhiApiClient`.
- **Rủi ro:** tin quá dài bị mất phần cuối. Chat thật hiện ngắn hơn nhiều so với mức này.
- **Kiểm thử:** một chat có tin 10.001 ký tự, một chat xuất hiện ở hai trang.

### 1.3 Giới hạn 10 giây và trạng thái rõ ràng (A4, A5)
- **Giải pháp:** đổi mặc định từ 30 xuống 10 giây, tính cả lần thất bại. Thêm trường `status` vào response:

| `status` | App hiển thị |
|---|---|
| `UPDATED` | "Đã thêm N lượt chat" |
| `NO_CHANGE` | "Không có tin mới" |
| `COOLDOWN` | "Vừa cập nhật" |
| `PARTIAL` | "Một số chat chưa tải được, hãy thử lại sau" |

- **File:** `XiaozhiSyncService`, `XiaozhiSyncResponse`, `application.properties`, model Flutter.
- **Rủi ro:** sau khi lỗi phải chờ tối đa 10 giây để thử lại.
- **Tương thích:** chỉ thêm trường, app cũ vẫn chạy.
- **Kiểm thử:** kéo liên tục khi thành công và khi Xiaozhi lỗi.

### 1.4 Đóng `ExecutorService` khi dừng ứng dụng (A10)
- **Giải pháp:** thêm `@PreDestroy` để ngừng nhận việc mới và chờ ngắn cho việc đang chạy. Giữ nguyên 4 thread.
- **File:** `XiaozhiSyncService`.
- **Kiểm thử:** đóng context thì thread `xiaozhi-sync` dừng.

## 5. Đợt 2: Bảo mật

### 2.1 Sửa khóa PIN (B1, B6)
- **Giải pháp:** kiểm tra và ghi nhận lần thử trong một thao tác nguyên tử; không cho lần sai đến muộn xóa khóa. Thêm giới hạn theo tài khoản, tính cả robot không tồn tại hoặc đã claim.
- **File:** `ClaimAttemptLimiter`, `DeviceService`.
- **Rủi ro:** khóa vẫn nằm trong RAM nên mất khi khởi động lại. Chấp nhận được với một server.
- **Kiểm thử:** 400 PIN sai cùng lúc, tối đa 5 lần được kiểm tra.

### 2.2 Claim chỉ có một người thành công (B2)
- **Giải pháp:** `update device set owner_id = ? where device_id = ? and owner_id is null`. Không cập nhật được dòng nào thì trả 409.
- **File:** `DeviceRepository`, `DeviceService`.
- **Kiểm thử:** hai tài khoản claim cùng lúc, một thành công và một nhận 409.

### 2.3 Dừng khởi động khi secret không an toàn (B3)
- **Giải pháp:** Backend không khởi động nếu `ADMIN_SECRET` rỗng hoặc ngắn hơn 16 ký tự; bỏ mật khẩu database mặc định.
- **File:** `DeviceController` hoặc lớp cấu hình, `application.properties`.
- **Rủi ro:** nếu secret hiện tại trên Render ngắn hơn 16 ký tự, bản mới sẽ không khởi động. Kiểm tra trước khi deploy.
- **Kiểm thử:** khởi động với secret rỗng, ngắn và hợp lệ.

### 2.4 Sửa lỗi đăng ký và mã lỗi (B5, B9)
- **Giải pháp:** kiểm tra mật khẩu theo 72 byte; email trùng khi đăng ký đồng thời trả 409; URL không tồn tại không trả 401 khi JWT hợp lệ; số trang quá lớn trả 400.
- **File:** `RegisterRequest`, `AuthService`, `SecurityConfig`, `ChatLogController`.
- **Kiểm thử:** lặp lại các phép thử đã dùng khi audit.

### 2.5 Giới hạn đăng nhập và đăng ký (B4) — hoãn
Product Owner quyết định làm sau, đã chuyển sang [nangcapduan.md](nangcapduan.md).

## 6. Đợt 3: Làm mới trong app và unclaim

### 3.1 API đồng bộ một đoạn chat
- **Giải pháp:** thêm tham số tùy chọn `chatId` vào `POST /api/v1/logs/sync-xiaozhi`.

| Đoạn chat đang mở | Số request đến Xiaozhi |
|---|---|
| Phiên cũ đã lưu đủ | 0 |
| Phiên mới nhất, hoặc phiên cũ còn đánh dấu "chưa xong" | 1 |
| Trong 10 giây kể từ lần gọi trước của robot | 0 |

- **Kiểm tra quyền:** user sở hữu robot, và `chatId` thuộc đúng robot đó trong DB. Không gọi Xiaozhi với `chatId` lạ, vì mọi robot dùng chung một token.
- **File:** `ChatLogController`, `XiaozhiSyncService`, `ChatSessionRepository`.
- **Phụ thuộc:** 1.1.
- **Lưu ý:** lần đồng bộ danh sách kế tiếp có thể tải lại đoạn chat này một lần để cập nhật `msg_count`.
- **Kiểm thử:** ba dòng trong bảng, và `chatId` của robot khác.

### 3.2 Thao tác làm mới trong app
- **Danh sách chat:** kéo xuống ở đầu danh sách sẽ đồng bộ rồi tải lại. Giữ nút hiện có.
- **Đoạn chat:** vuốt lên ở đáy sẽ đồng bộ, vòng xoay ở đáy. Thêm nút đồng bộ trên thanh tiêu đề, dùng chung logic với thao tác vuốt.
- **Khi lỗi:** giữ nội dung đang xem và báo ngắn (C1).
- **File:** `chat_history_screen.dart`, `chat_conversation_screen.dart`, `chat_history_controller.dart`, `chat_log_repository.dart`.
- **Rủi ro:** vuốt làm mới có thể xung đột với vuốt xem tin cũ; cần thử trên máy thật, kể cả đoạn chat ngắn không cuộn được.
- **Kiểm thử:** mở màn hình không gọi Xiaozhi; vuốt và nút cho cùng kết quả; lỗi không làm mất nội dung.

### 3.3 Unclaim
- **API đề xuất:** `POST /api/v1/devices/{deviceId}/unclaim`, body `{"password": "..."}`.

| Trường hợp | Kết quả |
|---|---|
| Đúng chủ, đúng mật khẩu | 204, robot về trạng thái chưa có chủ |
| Sai mật khẩu | 400. Không dùng 401 vì app sẽ tự đăng xuất (C2) |
| Không phải chủ robot | 404 |

- **Hành vi:** giữ PIN và lịch sử chat; chủ cũ mất quyền xem ngay.
- **App:** nút "Gỡ liên kết robot", hộp thoại nhập mật khẩu và cảnh báo người claim sau xem được chat cũ.
- **File:** `DeviceController`, `DeviceService`, `DeviceRepository`; phần `features/device` trong app.
- **Chưa làm:** giới hạn số lần nhập sai, xem [nangcapduan.md](nangcapduan.md). Xóa lịch sử, xem [cactinhnangkhituchube.md](cactinhnangkhituchube.md).
- **Rủi ro:** chủ cũ vẫn biết PIN nên có thể claim lại khi robot chưa có chủ. Đã được chấp nhận.
- **Kiểm thử:** ba dòng trong bảng, claim lại bằng PIN cũ, và chủ cũ không đọc được chat sau unclaim.

## 7. Đợt 4: Database

### 4.1 Thêm index và khóa ngoại vào entity
- **Giải pháp:** index `(device_id, session_id, created_at, id)` trên `chat_log`; khóa ngoại từ `device.owner_id`, `chat_session.device_id`, `chat_log.device_id`.
- **File:** các entity. Tiếp tục để Hibernate quản lý schema.

### 4.2 Làm sạch dữ liệu trên Neon, giữ `ddl-auto=update`
- **Cách làm:** Product Owner tự xóa dữ liệu trên Neon, rồi deploy bản mới. Hibernate tự thêm index và khóa ngoại.
- **Đã thử trên bản sao (H2):** `update` thêm được index và khóa ngoại vào bảng `chat_log` có sẵn, không mất dữ liệu.
- **Nên chỉ xóa chat:** `TRUNCATE chat_log, chat_session;`. Cách này giữ được tài khoản, robot và **PIN đã in**. Bấm đồng bộ để lấy lại chat.
- **Phải xóa cả hai bảng chat cùng lúc.** Nếu chỉ xóa `chat_log`, `chat_session` vẫn ghi là đã đồng bộ nên chat cũ sẽ không được tải lại.
- **Nếu xóa cả `device` và `app_user`:** phải đăng ký lại, provision lại và in PIN mới.
- **Giới hạn của `update`:** không xóa cột thừa và không sửa cột đã có. Kế hoạch hiện tại không cần hai việc này.
- **Khi khởi động:** kiểm tra log. Nếu dữ liệu cũ vi phạm khóa ngoại, Hibernate có thể chỉ ghi cảnh báo mà không tạo ràng buộc.

### 4.3 Bớt truy vấn thừa
- **Giải pháp:** `upsertSessions` chỉ đọc các chat cần cập nhật.
- **File:** `ChatLogService`, `ChatSessionRepository`.

## 8. Đợt 5: Chuẩn bị AWS và dọn code

### 5.1 Docker và cấu hình
- Dùng JRE, chạy bằng user thường, giới hạn heap rõ ràng cho máy 1 GB.
- Thêm endpoint kiểm tra sức khỏe, không lộ thông tin nội bộ.
- Cấu hình connection pool nhỏ và SSL phù hợp với Neon.
- Build image ngoài EC2.
- **Kiểm thử:** đo RAM trong container giới hạn 1 GB, thử lại sau khi Neon tạm ngủ.

### 5.2 Dọn code và tài liệu
- Xóa `FeaturePlaceholderScreen`, `chatHistoryProvider`, `ChatHistoryController` cùng test chỉ phục vụ chúng, và hàm `list` 4 tham số.
- Cập nhật README, `AmiMate_Architecture_Spec_v3.md`, `FE_Implementation_Phases.md`.

### 5.3 App
- Đổi địa chỉ Backend sang AWS qua `AMIMATE_BASE_URL`, dùng HTTPS.
- Đổi ID `com.example.amimate` và khóa ký khi phát hành ra ngoài nhóm.

## 9. Những việc không đề xuất

| Không làm | Lý do |
|---|---|
| Viết lại Backend hoặc đổi kiến trúc | Nền tảng hiện tại tốt |
| Redis, message queue, microservice | Một server và dưới 100 robot |
| Đồng bộ chạy nền theo lịch | Đã chốt chỉ đồng bộ khi người dùng yêu cầu |
| Cursor pagination | Chat dài nhất 24 tin, app đã lọc trùng |
| Refresh token | JWT hiện đủ dùng trong nhà |
| CORS | Chỉ có app native |
| Flyway | Product Owner chọn tiếp tục dùng Hibernate; dữ liệu hiện là dữ liệu test |
| Khóa đồng bộ trong database | Chỉ cần khi chạy nhiều server (A9) |

## 10. Quyết định của Product Owner

1. **Giới hạn đăng nhập:** làm sau, cùng các mục trong [nangcapduan.md](nangcapduan.md).
2. **Flyway:** không dùng. Giữ `ddl-auto=update`, Product Owner tự xóa dữ liệu test trên Neon (mục 4.2).
