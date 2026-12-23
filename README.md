# AmiMate Backend

Backend cho app phụ huynh: tài khoản, liên kết robot bằng PIN, và lịch sử trò chuyện lấy từ Xiaozhi.
Robot dùng firmware của xiaozhi.me và không gọi Backend. App không bao giờ gọi Xiaozhi trực tiếp.

Java 21, Spring Boot 4, PostgreSQL. Thiết kế chi tiết: [TARGET_ARCHITECTURE.md](TARGET_ARCHITECTURE.md).

## Biến môi trường

| Biến | Bắt buộc | Ý nghĩa |
|---|---|---|
| `SPRING_DATASOURCE_URL` | Trên server | Địa chỉ PostgreSQL đầy đủ, mẫu trong [deploy/.env.example](deploy/.env.example) |
| `DB_HOST`, `DB_PORT`, `DB_NAME` | Không | Dùng trên máy phát triển thay cho biến trên. Mặc định `localhost`, `5432`, `amimate_db` |
| `DB_USERNAME`, `DB_PASSWORD` | `DB_PASSWORD` | Mặc định user `postgres`; mật khẩu không có mặc định |
| `JWT_SECRET` | Có | Khóa ký JWT, dạng base64: `openssl rand -base64 48` |
| `JWT_EXPIRATION_MINUTES` | Không | Mặc định 1440 |
| `ADMIN_SECRET` | Có | Ít nhất 16 ký tự, dùng để đăng ký robot |
| `XIAOZHI_BEARER_TOKEN` | Để đồng bộ | Token xiaozhi.me, hết hạn sau 7 ngày. Thiếu thì vẫn đọc được chat cũ |
| `XIAOZHI_SYNC_COOLDOWN_SECONDS` | Không | Khoảng cách giữa hai lần bấm đồng bộ, mặc định 10 |
| `SPRING_JPA_HIBERNATE_DDL_AUTO` | Không | Mặc định `update`; trên server là `validate` |

Trên máy phát triển, đặt các biến trong file `.env` ở thư mục này. Không commit file đó.

## Chạy và kiểm tra trên máy

```bash
./mvnw spring-boot:run
```

Test cần Docker Desktop đang bật (PostgreSQL tạm, không gọi Xiaozhi thật):

```bash
./mvnw test -DforkCount=3
```

## API

Tiền tố `/api/v1`. Trừ đăng ký, đăng nhập và provision, mọi API cần `Authorization: Bearer <JWT>`.

| API | Việc |
|---|---|
| `POST /auth/register`, `POST /auth/login` | Đăng ký, đăng nhập |
| `POST /devices/provision` | Đăng ký robot, cần header `X-Admin-Secret` |
| `POST /devices/claim` | Liên kết robot bằng PIN. Sai 5 lần thì khóa 15 phút |
| `GET /devices` | Robot của tôi |
| `POST /devices/{deviceId}/unclaim` | Gỡ robot, cần mật khẩu. PIN và lịch sử chat được giữ |
| `GET /devices/{deviceId}/chats?before=&size=` | Danh sách chat, mới nhất trước |
| `POST /devices/{deviceId}/sync?auto=` | Lấy chat mới từ Xiaozhi, trả luôn trang đầu của danh sách |
| `GET /devices/{deviceId}/chats/{chatId}/messages?before=&size=` | Tin nhắn, mới nhất trước |

`GET /health` nằm ngoài tiền tố, không cần đăng nhập và không chạm database.

## Thêm robot mới

1. Tạo agent trên xiaozhi.me, nạp firmware vào robot, ghi lại `agentId`.
2. Đăng ký robot. PIN chỉ hiện **một lần**, in lên hộp cùng `agentId`:

   ```bash
   curl -X POST http://localhost:8080/api/v1/devices/provision -H "X-Admin-Secret: $ADMIN_SECRET" -H "Content-Type: application/json" -d '{"agentId":"2496934","name":"AmiMate"}'
   ```

3. Phụ huynh nhập `agentId` và PIN trong app.

## Đóng gói cho server

Image chạy bằng user thường, giới hạn RAM cho máy 1 GB. Máy Mac phải chỉ rõ kiến trúc của server:

```bash
docker build --platform linux/amd64 -t amimate-be .
```

[deploy/](deploy/) chứa cấu hình chạy trên server: `compose.yaml` (Backend và Caddy), `Caddyfile` (HTTPS tự động), `.env.example`.

## Đổi token Xiaozhi mỗi 7 ngày

Sửa `XIAOZHI_BEARER_TOKEN` trong `.env` cạnh `compose.yaml`, rồi:

```bash
docker compose up -d backend
```

Dán token liền một dòng, không có khoảng trắng. Khi khởi động, log cảnh báo nếu token thiếu, dán sai hoặc sắp hết hạn trong 24 giờ.
