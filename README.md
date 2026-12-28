# AmiMate Backend

Backend cho app AmiMate: tài khoản, liên kết robot bằng PIN, và lịch sử trò chuyện lấy từ Xiaozhi.
Robot dùng firmware của xiaozhi.me và không gọi Backend. App không bao giờ gọi Xiaozhi trực tiếp.

Java 21, Spring Boot 4, PostgreSQL. Thiết kế chi tiết: [TARGET_ARCHITECTURE.md](TARGET_ARCHITECTURE.md).

## Biến môi trường

| Biến | Bắt buộc | Ý nghĩa |
|---|---|---|
| `SPRING_DATASOURCE_URL` | Trên server | Địa chỉ PostgreSQL đầy đủ, mẫu trong [deploy/backend.env.example](deploy/backend.env.example) |
| `DB_HOST`, `DB_PORT`, `DB_NAME` | Không | Dùng trên máy phát triển thay cho biến trên. Mặc định `localhost`, `5432`, `amimate_db` |
| `DB_USERNAME`, `DB_PASSWORD` | `DB_PASSWORD` | Mặc định user `postgres`; mật khẩu không có mặc định |
| `JWT_SECRET` | Có | Khóa ký JWT, dạng base64: `openssl rand -base64 48` |
| `JWT_EXPIRATION_MINUTES` | Không | Mặc định 1440 |
| `ADMIN_SECRET` | Có | Ít nhất 16 ký tự, dùng để đăng ký robot |
| `XIAOZHI_BEARER_TOKEN` | Để đồng bộ | Token xiaozhi.me, hết hạn sau 7 ngày. Thiếu thì vẫn đọc được chat cũ |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | Để đăng ký và lấy lại mật khẩu | Gmail của dự án và **mật khẩu ứng dụng** 16 ký tự viết liền. Thiếu thì vẫn đăng nhập được |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT` | Không | Đổi sang dịch vụ SMTP khác. Mặc định Gmail, cổng 587 |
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

Tiền tố `/api/v1`. Trừ nhóm `/auth` và provision, mọi API cần `Authorization: Bearer <JWT>`.

| API | Việc |
|---|---|
| `POST /auth/register/code` | Gửi mã 6 số để đăng ký. Trả lời như nhau dù email đã có tài khoản hay chưa |
| `POST /auth/register` | Tạo tài khoản, cần mã trong email |
| `POST /auth/login` | Đăng nhập. Sai 5 lần thì chờ 15 phút |
| `POST /auth/password/code`, `POST /auth/password/reset` | Lấy lại mật khẩu bằng mã trong email. Mọi thiết bị bị đăng xuất |
| `POST /devices/provision` | Đăng ký robot, cần header `X-Admin-Secret` |
| `POST /devices/claim` | Liên kết robot bằng PIN. Sai 5 lần thì khóa 15 phút |
| `GET /devices` | Robot của tôi |
| `PATCH /devices/{deviceId}` | Đổi tên robot, tối đa 50 ký tự. Xóa dữ liệu khi gỡ robot hoặc xóa tài khoản thì tên trở về mặc định |
| `POST /devices/{deviceId}/unclaim` | Gỡ robot, cần mật khẩu, sai 3 lần thì khóa 1 ngày. PIN được giữ. `deleteHistory: true` xóa vĩnh viễn chat và trí nhớ, cả trên Xiaozhi; gọi lại đến khi `done` |
| `DELETE /devices/{deviceId}/chats/{chatId}` | Xóa vĩnh viễn một chat, cả trên Xiaozhi |
| `POST /account/password` | Đổi mật khẩu khi đang đăng nhập, cần mật khẩu hiện tại. Trả JWT mới cho thiết bị này, các thiết bị khác bị đăng xuất. Sai 5 lần thì chờ 15 phút |
| `POST /account/delete` | Xóa tài khoản cùng dữ liệu của mọi robot, cần mật khẩu; gọi lại đến khi `done` |
| `GET /devices/{deviceId}/chats?before=&size=` | Danh sách chat, mới nhất trước |
| `POST /devices/{deviceId}/sync?auto=` | Lấy chat mới từ Xiaozhi, trả luôn trang đầu của danh sách |
| `GET /devices/{deviceId}/chats/{chatId}/messages?before=&size=` | Tin nhắn, mới nhất trước |
| `POST /devices/{deviceId}/chats/{chatId}/messages/{messageId}/report` | Báo cáo một câu của robot, gửi về hộp thư của dự án. `reason`: `HATE`, `SEXUAL`, `DANGEROUS`, `MISLEADING`, `OTHER`. Tối đa 10 lần mỗi ngày |

`GET /health` nằm ngoài tiền tố, không cần đăng nhập và không chạm database.

## Thêm robot mới

1. Tạo agent trên xiaozhi.me, nạp firmware vào robot, ghi lại `agentId`.
2. Đăng ký robot. PIN chỉ hiện **một lần**, in lên hộp cùng `agentId`:

   ```bash
   curl -X POST http://localhost:8080/api/v1/devices/provision -H "X-Admin-Secret: $ADMIN_SECRET" -H "Content-Type: application/json" -d '{"agentId":"2496934","name":"AmiMate"}'
   ```

   Trên server thì thay `http://localhost:8080` bằng `https://<tên miền>`.

3. Người dùng nhập `agentId` và PIN trong app.

## Đóng gói cho server

Image chạy bằng user thường, giới hạn RAM cho máy 1 GB. Máy Mac phải chỉ rõ kiến trúc của server:

```bash
docker build --platform linux/amd64 -t amimate-be .
```

Chuyển image lên server, ví dụ:

```bash
docker save amimate-be | gzip | ssh <server> 'gunzip | sudo docker load'
```

## Chạy trên server

Chép thư mục [deploy/](deploy/) lên server, tạo `.env` và `backend.env` theo hai file mẫu. Cần Docker Compose 2.30
trở lên. Các lệnh dưới chạy trong thư mục đó, cần `sudo` vì chỉ root đọc được `backend.env`.

**Lần đầu, database còn trống:** cho phép tạo bảng đúng một lần.

```bash
sudo SPRING_JPA_HIBERNATE_DDL_AUTO=update docker compose up -d
```

Khi `https://<tên miền>/health` trả `UP`, chạy lại lệnh thường. Từ đó Backend chỉ kiểm tra bảng, không tự sửa:

```bash
sudo docker compose up -d
```

## Đổi token Xiaozhi mỗi 7 ngày

Sửa `XIAOZHI_BEARER_TOKEN` trong `backend.env`, rồi:

```bash
sudo docker compose up -d backend
```

Dán token liền một dòng, không có khoảng trắng. Khi khởi động, log cảnh báo nếu token thiếu, dán sai hoặc sắp hết hạn trong 24 giờ:

```bash
sudo docker compose logs --tail 50 backend
```

## Sao lưu database

Mỗi ngày 3 giờ sáng (giờ Việt Nam), server sao lưu database, mã hóa rồi cất ở `/var/backups/amimate`, giữ 7 ngày.
Hỏng thì gửi email về `MAIL_USERNAME`. Cài lần đầu, chạy trong thư mục `amimate` trên server:

```bash
sudo chown -R root:root backup
sudo cp backup/*.service backup/*.timer /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now amimate-backup.timer
```

Sao lưu ngay, ví dụ trước khi thay đổi lớn, rồi xem kết quả:

```bash
sudo systemctl start amimate-backup
sudo journalctl -u amimate-backup -n 5 -o cat
```

Server chỉ có `backup-cert.pem` để khóa. Chìa mở là `~/.ssh/amimate-backup.key` trên máy của chủ dự án: mất chìa là mất
mọi bản sao lưu. Khôi phục vào một database **trống**, sau khi chép file về máy:

```bash
openssl cms -decrypt -binary -inform DER -in <file>.dump.cms -inkey ~/.ssh/amimate-backup.key -out amimate.dump
pg_restore --no-owner --exit-on-error -d "<địa chỉ database trống>" amimate.dump
rm amimate.dump
```

Bản cũ có thể chứa tài khoản và chat đã bị xóa sau lúc sao lưu. Sau khi khôi phục phải xóa lại các phần đó.

`backup.sh` dùng `pg_dump` 18. Khi Neon lên bản mới hơn, đổi `IMAGE` trong file này.
