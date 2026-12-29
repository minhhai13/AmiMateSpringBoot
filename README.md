# AmiMate Backend

Backend cho app AmiMate: tài khoản, liên kết robot bằng PIN, và lịch sử trò chuyện.
Robot nói chuyện qua máy chủ robot riêng trong [robot-server/](robot-server/): Google nghe và nói, OpenAI nghĩ câu trả lời.
Máy chủ robot gửi từng câu bằng chữ cho Backend lưu. App chỉ gọi Backend.

Java 21, Spring Boot 4, PostgreSQL. Thiết kế: [ROBOT_SERVER_PLAN.md](ROBOT_SERVER_PLAN.md) cho phần robot và hội thoại, [TARGET_ARCHITECTURE.md](TARGET_ARCHITECTURE.md) cho phần còn lại.

## Biến môi trường

| Biến | Bắt buộc | Ý nghĩa |
|---|---|---|
| `SPRING_DATASOURCE_URL` | Trên server | Địa chỉ PostgreSQL đầy đủ, mẫu trong [deploy/backend.env.example](deploy/backend.env.example) |
| `DB_HOST`, `DB_PORT`, `DB_NAME` | Không | Dùng trên máy phát triển thay cho biến trên. Mặc định `localhost`, `5432`, `amimate_db` |
| `DB_USERNAME`, `DB_PASSWORD` | `DB_PASSWORD` | Mặc định user `postgres`; mật khẩu không có mặc định |
| `JWT_SECRET` | Có | Khóa ký JWT, dạng base64: `openssl rand -base64 48` |
| `JWT_EXPIRATION_MINUTES` | Không | Mặc định 1440 |
| `ADMIN_SECRET` | Có | Ít nhất 16 ký tự, dùng để đăng ký robot |
| `ROBOT_API_SECRET` | Có | Bí mật để máy chủ robot gọi Backend, ít nhất 32 ký tự: `openssl rand -hex 32` |
| `ROBOT_TOKEN_KEY` | Có | Khóa ký thẻ vào cửa cho robot, ít nhất 32 ký tự, khác biến trên |
| `ROBOT_WS_URL` | Có | Địa chỉ robot kết nối để nói chuyện: `wss://<tên miền>/robot/ws` |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | Để đăng ký và lấy lại mật khẩu | Gmail của dự án và **mật khẩu ứng dụng** 16 ký tự viết liền. Thiếu thì vẫn đăng nhập được |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT` | Không | Đổi sang dịch vụ SMTP khác. Mặc định Gmail, cổng 587 |
| `SPRING_JPA_HIBERNATE_DDL_AUTO` | Không | Mặc định `update`; trên server là `validate` |

Trên máy phát triển, đặt các biến trong file `.env` ở thư mục này. Không commit file đó.

## Chạy và kiểm tra trên máy

```bash
./mvnw spring-boot:run
```

Test cần Docker Desktop đang bật (PostgreSQL tạm, không gọi dịch vụ thật):

```bash
./mvnw test -DforkCount=3
```

Máy chủ robot có test riêng, chạy trong container và cũng không gọi dịch vụ thật:

```bash
cd robot-server
docker build -t amimate-robot:dev .
docker run --rm -v "$PWD/tests:/tests:ro" amimate-robot:dev python /tests/test_robot_server.py
```

`robot-server/robot_ao.py` là robot ảo: máy Mac đọc câu rồi nói chuyện với máy chủ như robot thật.

## API

Tiền tố `/api/v1`. Trừ nhóm `/auth`, provision và hardware, mọi API cần `Authorization: Bearer <JWT>`.

| API | Việc |
|---|---|
| `POST /auth/register/code` | Gửi mã 6 số để đăng ký. Trả lời như nhau dù email đã có tài khoản hay chưa |
| `POST /auth/register` | Tạo tài khoản, cần mã trong email |
| `POST /auth/login` | Đăng nhập. Sai 5 lần thì chờ 15 phút |
| `POST /auth/password/code`, `POST /auth/password/reset` | Lấy lại mật khẩu bằng mã trong email. Mọi thiết bị bị đăng xuất |
| `POST /devices/provision` | Đăng ký robot, cần header `X-Admin-Secret` |
| `PUT /devices/{deviceId}/hardware` | Gắn hoặc đổi địa chỉ MAC của robot, cần header `X-Admin-Secret` |
| `POST /devices/claim` | Liên kết robot bằng PIN. Sai 5 lần thì khóa 15 phút |
| `GET /devices` | Robot của tôi |
| `PATCH /devices/{deviceId}` | Đổi tên robot, tối đa 50 ký tự. Xóa dữ liệu khi gỡ robot hoặc xóa tài khoản thì tên trở về mặc định |
| `POST /devices/{deviceId}/unclaim` | Gỡ robot, cần mật khẩu, sai 3 lần thì khóa 1 ngày. PIN được giữ. `deleteHistory: true` xóa vĩnh viễn mọi chat |
| `DELETE /devices/{deviceId}/chats/{chatId}` | Xóa vĩnh viễn một chat. Robot đang nói dở thì chat đó cũng không sống lại |
| `POST /account/password` | Đổi mật khẩu khi đang đăng nhập, cần mật khẩu hiện tại. Trả JWT mới cho thiết bị này, các thiết bị khác bị đăng xuất. Sai 5 lần thì chờ 15 phút |
| `POST /account/delete` | Xóa tài khoản cùng dữ liệu của mọi robot, cần mật khẩu |
| `GET /devices/{deviceId}/chats?before=&size=` | Danh sách chat, mới nhất trước |
| `GET /devices/{deviceId}/chats/{chatId}/messages?before=&size=` | Tin nhắn, mới nhất trước |
| `POST /devices/{deviceId}/chats/{chatId}/messages/{messageId}/report` | Báo cáo một câu của robot, gửi về hộp thư của dự án. `reason`: `HATE`, `SEXUAL`, `DANGEROUS`, `MISLEADING`, `OTHER`. Tối đa 10 lần mỗi ngày |

Nằm ngoài tiền tố:

- `GET /health`: không cần đăng nhập và không chạm database.
- `POST /robot/ota/`: robot hỏi địa chỉ và thẻ vào cửa lúc khởi động. Robot chưa đăng ký MAC nhận 404.
- `/internal/robot/**`: chỉ máy chủ robot gọi, bằng `ROBOT_API_SECRET`. Caddy chặn mọi lời gọi từ ngoài.

## Thêm robot mới

1. Nạp firmware `xiaozhi-esp32` v2.6.0 vào mạch, ghi lại địa chỉ MAC. Trong trang cài Wi-Fi của robot, nhập địa chỉ
   `https://<tên miền>/robot/ota/`. Chỉ phải nhập lại khi xóa sạch bộ nhớ robot hoặc thay mạch.
2. Đăng ký robot kèm MAC. `agentId` là ID robot do bạn tự đặt, chỉ gồm chữ số. PIN chỉ hiện **một lần**, cất cùng ID:

   ```bash
   curl -X POST http://localhost:8080/api/v1/devices/provision -H "X-Admin-Secret: $ADMIN_SECRET" -H "Content-Type: application/json" -d '{"agentId":"1002","name":"AmiMate","macAddress":"aa:bb:cc:dd:ee:ff"}'
   ```

   Robot đã đăng ký từ trước, hoặc vừa thay mạch, thì chỉ gắn MAC. PIN và chủ robot giữ nguyên:

   ```bash
   curl -X PUT http://localhost:8080/api/v1/devices/2496934/hardware -H "X-Admin-Secret: $ADMIN_SECRET" -H "Content-Type: application/json" -d '{"macAddress":"aa:bb:cc:dd:ee:ff"}'
   ```

   Trên server thì thay `http://localhost:8080` bằng `https://<tên miền>`.

3. Người dùng nhập ID và PIN trong app. Robot chưa ai liên kết vẫn trả lời, nhưng cuộc trò chuyện không được lưu.

## Đóng gói cho server

Image chạy bằng user thường, giới hạn RAM cho máy 1 GB. Máy Mac phải chỉ rõ kiến trúc của server:

```bash
docker build --platform linux/amd64 -t amimate-be .
docker build --platform linux/amd64 -t amimate-robot robot-server
```

Chuyển image lên server, ví dụ:

```bash
docker save amimate-be amimate-robot | gzip | ssh <server> 'gunzip | sudo docker load'
```

## Chạy trên server

Chép thư mục [deploy/](deploy/) lên server, tạo `.env`, `backend.env` và `robot.env` theo các file mẫu. Cần Docker Compose 2.30
trở lên. Các lệnh dưới chạy trong thư mục đó, cần `sudo` vì chỉ root đọc được `backend.env` và `robot.env`.

**Lần đầu, database còn trống:** cho phép tạo bảng đúng một lần.

```bash
sudo SPRING_JPA_HIBERNATE_DDL_AUTO=update docker compose up -d
```

Khi `https://<tên miền>/health` trả `UP`, chạy lại lệnh thường. Từ đó Backend chỉ kiểm tra bảng, không tự sửa:

```bash
sudo docker compose up -d
```

**Database đang có dữ liệu, chuyển từ bản cũ (trước khi có máy chủ robot):** dừng Backend, sao lưu, rồi chạy
[deploy/db/001-robot-server.sql](deploy/db/001-robot-server.sql) đúng một lần. Script giữ tài khoản, robot, PIN và xóa
mọi chat cũ.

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
