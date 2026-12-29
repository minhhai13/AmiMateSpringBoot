# Kế hoạch chuyển sang máy chủ robot riêng

Trạng thái: **Product Owner cho làm ngày 29/12/2026.** Task 1–7 đã code xong và thử trên máy Mac ngày 29/12/2026, chưa commit. Test đạt: Backend 163, máy chủ robot 14, app 176. Chưa đụng Neon hay AWS.

**Mục tiêu:** robot nói chuyện qua máy chủ của chúng ta, không gọi xiaozhi.me nữa. Mở hoặc làm mới app là thấy chat mới ngay, không phải chờ 5 phút.

**Vì sao:** ngày 29/12/2026 Xiaozhi trả lời không cho phép ứng dụng bên ngoài gọi API nội bộ của họ.

**Công nghệ:** Java 21, Spring Boot 4.1.1, PostgreSQL 18 (Neon), Testcontainers. Thêm một container Python 3.10 chạy mã nguồn mở `xinnan-tech/xiaozhi-esp32-server` (giấy phép MIT), ghim ở commit `d5099bf`. Nghe và nói: Google. Nghĩ: OpenAI `gpt-6-luna`.

**Kiến trúc hiện tại:** [TARGET_ARCHITECTURE.md](TARGET_ARCHITECTURE.md).

## 1. Kiến trúc mới

```
Robot ──(1) hỏi địa chỉ, HTTPS──▶ Caddy ──/robot/ota/──▶ Backend (Spring) ──▶ Neon
Robot ──(2) nói chuyện, WSS────▶ Caddy ──/robot/ws────▶ Máy chủ robot (Python)
                                                          │  ├─▶ Google (nghe, nói)
                                                          │  └─▶ OpenAI (nghĩ, soi lời robot)
                                                          └─(3) mạng nội bộ Docker, /internal/robot/**──▶ Backend
App ──/api/v1/**──▶ Caddy ──▶ Backend          (bỏ /sync, còn lại không đổi)
```

1. Robot bật lên, gửi MAC và Client-Id. Backend chỉ trả địa chỉ và thẻ vào cửa cho robot đã đăng ký.
2. Robot mở kết nối, gửi giọng nói và nhận giọng trả lời. Âm thanh xử lý xong là xóa.
3. Máy chủ robot xin cấu hình và gửi từng câu bằng **chữ** cho Backend lưu ngay. Không còn bước "đồng bộ" ra ngoài.

| Phần | Giữ | Bỏ | Thêm |
|---|---|---|---|
| Tài khoản, email, PIN, báo cáo | Toàn bộ | – | – |
| Hội thoại | API đọc và xóa, phân trang, kiểm tra chủ robot | `POST /sync`, giới hạn 5 phút, `integration/xiaozhi`, `ChatFetcher`, `ChatSyncService`, `HistoryEraser`, `SyncState`, phần đồng bộ của `ChatStore` | `ChatRecorder` ghi câu vừa nói |
| Robot | `agent_id`, PIN | Token xiaozhi.me | MAC, Client-Id, `RobotGateController`, `RobotInternalController` |

## 2. Cần Product Owner chốt

Duyệt kế hoạch là duyệt các đề xuất này, trừ khi có ý kiến khác.

| # | Câu hỏi | Đề xuất |
|---|---|---|
| 1 | Chat cũ lấy từ Xiaozhi | **Xóa hết khỏi database** sau khi sao lưu. Đây đều là chat thử của nhóm. Tài khoản, robot và PIN giữ nguyên. Muốn giữ thì phải giữ thêm cột cũ và chính sách vẫn phải nhắc Xiaozhi. Phần còn trên xiaozhi.me thì chủ tài khoản đó tự xóa trên trang của họ |
| 2 | Robot chưa ai liên kết mà vẫn nói chuyện | **Trả lời bình thường nhưng không lưu**, để chủ sau không đọc được chuyện của người trước |
| 3 | Robot nhớ chuyện cũ giữa các lần nói | **Không.** Robot chỉ nhớ trong một lần trò chuyện. Đơn giản và riêng tư hơn, nhưng là bớt đi so với Xiaozhi |
| 4 | Khi nào chat hiện trong app | **Mỗi lần mở màn hình, quay lại app, kéo hoặc bấm làm mới** là thấy ngay những gì vừa nói. Hai lần bấm cách nhau ít nhất 3 giây. Tự làm mới liên tục chỉ thêm khi đo thấy t3.micro chịu được (Task 8). Theo ý Product Owner ngày 29/12/2026 |
| 5 | Tên cuộc trò chuyện | **AI tóm tắt khi nói xong**, theo ý Product Owner. Trong lúc đang nói, hoặc khi AI lỗi, dùng tạm câu đầu tiên của người nói |
| 6 | Máy AWS | **Giữ t3.micro**, đo RAM trước. Không đạt mức ở Task 8 thì hỏi để đổi lên t3.small |

## 3. Cấu trúc database

`app_user` và `email_code` không đổi. Script dưới đây đã chạy thử trên PostgreSQL 18 tạm, với cấu trúc lấy từ bản `108c4c9`. Tình huống xóa chat đúng lúc robot gửi câu mới cũng đã thử: chat không sống lại.

| Bảng | Thay đổi |
|---|---|
| `device` | Thêm `mac varchar(17)` (duy nhất, chữ thường, cho phép trống) và `client_id uuid` (trống tới lần kết nối đầu). `agent_id` giữ tên và giá trị, chỉ đổi nghĩa thành "ID robot" |
| `chat_session` | Bỏ `xiaozhi_chat_id`, `downloaded`, `remote_msg_count`. `remote_created_at` đổi tên thành `started_at`. Thêm `session_key uuid` (duy nhất) và `last_report_ms`. `message_count` bắt buộc, mặc định 0 |
| `chat_message` | Bỏ `xiaozhi_message_id` |
| `erased_session` (mới) | `session_key`, `erased_at`. Dấu "đã xóa": người dùng xóa chat khi robot còn đang nói thì câu gửi đến sau không làm chat sống lại |

`chatId` và `messageId` trong API từ nay là cột `id`, vẫn là số tăng dần nên app dùng như cũ.

File `deploy/db/001-robot-server.sql`:

```sql
begin;
delete from chat_message;
delete from chat_session;

alter table chat_message drop column xiaozhi_message_id;
create index ix_chat_message_session on chat_message (session_id, id);

alter table chat_session
    drop column xiaozhi_chat_id,
    drop column downloaded,
    drop column remote_msg_count,
    add column session_key uuid not null,
    add column last_report_ms bigint default 0 not null,
    alter column message_count set default 0,
    alter column message_count set not null,
    add constraint uq_chat_session_key unique (session_key);
alter table chat_session rename column remote_created_at to started_at;
create index ix_chat_session_device on chat_session (device_id, id);

alter table device
    add column mac varchar(17),
    add column client_id uuid,
    add constraint uq_device_mac unique (mac);

create table erased_session (
    session_key uuid primary key,
    erased_at timestamp(6) with time zone not null
);
commit;
```

**Quay lại:** script hỏng giữa chừng thì tự hoàn tác. Script xong mà bản mới không chạy được thì khôi phục bản sao lưu vừa tạo vào một database trống, trỏ Backend cũ sang đó và **để trống token Xiaozhi**: bản cũ vẫn cho đăng nhập và đọc chat, và không gọi xiaozhi.me.

## 4. Quy tắc chung

- App **không** gọi máy chủ robot. Thay đổi duy nhất với API app đang dùng là bỏ `POST /devices/{id}/sync`; đường dẫn, tên trường và mã lỗi khác giữ nguyên.
- Đọc chat không giới hạn ở Backend, app tự chặn bấm liên tục trong 3 giây. Các giới hạn bảo mật (đăng nhập, PIN, mã email, `/robot/ota/`) vẫn giữ.
- Khóa Google và OpenAI chỉ nằm trong `robot.env`. Backend không giữ và không trả chúng qua API nào.
- Không ghi nội dung chat, khóa, thẻ, mật khẩu hay PIN ra log của **cả hai** máy chủ.
- `/internal/**` không mở ra internet: Caddy trả 404, và Backend vẫn đòi `ROBOT_API_SECRET`.
- `ddl-auto=validate` trên server. Không đụng Neon, AWS khi Product Owner chưa đồng ý.
- Quy tắc an toàn trong tính cách và lớp soi lời robot là bắt buộc, không bỏ để lấy tốc độ.
- Product Owner tự commit, push và merge.

## 5. Các tình huống dễ hỏng

| Tình huống | Phải xảy ra | Test ở |
|---|---|---|
| Xóa chat hoặc gỡ robot đúng lúc robot đang nói | Chat không sống lại; câu nói sau khi gỡ không lưu | Task 3, 4 |
| Mạng chậm, máy chủ robot gửi lại cùng một câu | Chỉ lưu một lần | Task 3 |
| Người lạ biết MAC của robot | Không lấy được thẻ vì sai Client-Id | Task 2 |
| Google, OpenAI hoặc bộ lọc hỏng | Robot nói câu xin lỗi hoặc câu an toàn, không treo, log không có nội dung chat | Task 5 |
| Robot mất mạng ngay giữa câu | Các câu trước vẫn còn. Câu đang nói dở có thể mất, chấp nhận được | Task 6 |
| Người dùng nói liền hơn 60 giây | Google từ chối câu quá dài: robot nhờ nói ngắn lại, không im lặng | Task 5 |

---

## Task 1: Cấu trúc database mới

**File:** tạo `deploy/db/001-robot-server.sql`, `src/test/resources/schema-before-robot-server.sql` (cấu trúc của `108c4c9`, lấy bằng `pg_dump -s`), `entity/ErasedSession.java`; sửa `Device`, `ChatSession`, `ChatMessage`, `SchemaTest`.

**Cung cấp:** `Device.mac: String`, `Device.clientId: UUID`; `ChatSession.sessionKey: UUID`, `startedAt: Instant`, `lastReportMs: long`, `messageCount: int`; `ErasedSession(sessionKey: UUID, erasedAt: Instant)`.

- [x] Test `migration_keeps_accounts_and_robots`: nạp cấu trúc cũ, thêm 1 tài khoản, 1 robot, 1 chat; chạy script; tài khoản, robot, `pin_hash` còn nguyên, chat về 0.
- [x] Test `migrated_schema_passes_validate`: mở Spring với `ddl-auto=validate` trên database vừa chuyển đổi.
- [x] Thấy hỏng, viết script và entity, test đạt.

Task 1–4 đổi chung một bộ entity nên code chỉ biên dịch trọn vẹn khi xong Task 4. Làm liền một mạch, **một commit** ở cuối Task 4.

## Task 2: Đăng ký robot và cấp thẻ

**File:** tạo `controller/RobotGateController.java`, `service/RobotGateService.java`, `security/RobotTokenSigner.java`, `dto/request/RobotHardwareRequest.java`; sửa `ProvisionDeviceRequest`, `DeviceController`, `DeviceService`, `DeviceRepository`, `SecurityConfig`, `application.properties`.

**Giao diện:**
- `POST /api/v1/devices/provision` nhận thêm `macAddress` (không bắt buộc, dạng `aa:bb:cc:dd:ee:ff`, tự đổi sang chữ thường).
- `PUT /api/v1/devices/{deviceId}/hardware` với `{"macAddress": "..."}`, cần `X-Admin-Secret`: gắn hoặc đổi MAC và xóa `client_id`. Dùng cho robot 2496934 đã có sẵn, khi thay mạch, và khi xóa trắng bộ nhớ robot (Client-Id đổi theo).
- `POST /robot/ota/`, header `Device-Id`, `Client-Id`. Trả mã 200 và đúng dạng firmware v2.6.0 đọc:

```json
{"server_time": {"timestamp": 1767000000000, "timezone_offset": 420},
 "websocket": {"url": "wss://<tên miền>/robot/ws", "token": "<chữ ký>.<giây>", "version": 1}}
```

- `RobotTokenSigner.sign(String clientId, String mac, long epochSeconds): String` = base64url không dấu `=` của HMAC-SHA256(`ROBOT_TOKEN_KEY`, `clientId|mac|giây`) + `.` + giây. `clientId` và `mac` lấy đúng như robot gửi, vì máy chủ robot tính lại từ header.
- Không trả mục `firmware`, để robot không tự nâng cấp.

Lần kết nối đầu, Backend khóa dòng robot rồi ghi `client_id`. Từ đó sai `Client-Id` thì trả 403. MAC lạ trả 404.

- [x] Test chữ ký: `token_matches_python_server` so với một giá trị tính sẵn bằng `core/auth.py`.
- [x] Test API: `known_robot_gets_url_and_token`, `unknown_mac_returns_404`, `first_client_id_is_remembered`, `other_client_id_returns_403`, `two_first_calls_at_once_keep_one_client_id`, `mac_is_case_insensitive`, `missing_or_bad_headers_return_400`, `duplicate_mac_returns_409`, `hardware_without_admin_secret_returns_403`, `changing_mac_clears_client_id`, `too_many_calls_from_one_ip_return_429` (30 lần mỗi 10 phút, dùng `AttemptLimiter`).
- [x] Thấy hỏng, viết code, test đạt.

## Task 3: Ghi hội thoại

**File:** tạo `controller/RobotInternalController.java`, `service/ChatRecorder.java`, `security/RobotSecretFilter.java`, `src/main/resources/robot/{server-base.json,agent-models.json,persona.txt}`; sửa `SecurityConfig`.

**Giao diện nội bộ**, tiền tố `/internal/robot`, cần `Authorization: Bearer <ROBOT_API_SECRET>`, thành công trả `{"code":0,"msg":"success","data":...}`:

| Đường dẫn | Việc |
|---|---|
| `POST /config/server-base` | Trả `server-base.json` |
| `POST /config/agent-models` | Robot đã đăng ký: `agent-models.json` + `persona.txt`. MAC lạ: `code` 10041 |
| `POST /config/correct-words` | Trả danh sách rỗng |
| `POST /agent/chat-history/report` | `ChatRecorder.record(String mac, UUID sessionKey, int chatType, String content, long reportMs)` |
| `POST /agent/chat-title/{sessionKey}/generate` | `ChatRecorder.rename(UUID sessionKey, String title)`: thay tên tạm bằng `{"title": "..."}`. Không gửi tên thì giữ tên tạm |
| `POST /agent/chat-summary/{sessionKey}/save` | Không làm gì, trả thành công |

**Một lần ghi**, trong một transaction, đúng thứ tự này:

1. Khóa dòng robot theo MAC (`for share`). Mọi chỗ xóa chat, gỡ robot và xóa tài khoản đều khóa dòng này `for update`, nên không chạy xen kẽ. Không có robot: `code` 10041.
2. Chưa có chủ, `chatType` = 3, nội dung trống hoặc chat đã có dấu xóa: bỏ qua, trả thành công.
3. `insert into chat_session ... on conflict (session_key) do nothing`, rồi khóa dòng chat (`for update`), kiểm tra đúng robot.
4. `reportMs` bằng `last_report_ms` và nội dung trùng phần cuối của tin mới nhất cùng người nói: là gửi lại, bỏ qua.
5. Robot nói nhiều câu liên tiếp: nối vào tin `ASSISTANT` mới nhất, cách nhau một dấu cách. Còn lại: thêm tin mới, tăng `message_count`.
6. Cập nhật `last_report_ms`. Tin đầu tiên của người nói làm tên tạm, cắt 60 ký tự ở ranh giới từ.

- [x] Test: `first_sentence_creates_a_chat`, `robot_sentences_join_into_one_message`, `same_report_twice_is_saved_once`, `robot_without_owner_is_not_saved`, `report_after_delete_does_not_revive_the_chat`, `report_waiting_for_a_running_delete_is_dropped` (hai luồng thật), `session_of_another_robot_is_rejected`, `tool_messages_are_ignored`, `title_is_first_user_sentence`.
- [x] Test bảo vệ: `internal_api_without_secret_returns_401`, `user_jwt_cannot_call_internal_api`, `responses_contain_no_api_key`.
- [x] Thấy hỏng, viết code, test đạt.

## Task 4: Đọc, xóa và bỏ phần Xiaozhi

**File:** sửa `ChatSessionRepository`, `ChatMessageRepository`, `ChatQueryService`, `ChatController`, `ChatDeleteService`, `DeviceService`, `AccountService`, `ReportService`, `ChatStore`, `ChatResponse`, `MessageResponse`; xóa `integration/xiaozhi/*`, `ChatFetcher`, `ChatSyncService`, `HistoryEraser`, `SyncState`, các dòng `xiaozhi.*` và `spring.http.clients.*` trong `application.properties`, và các test chỉ dành cho chúng.

- Danh sách gồm mọi chat, kể cả chat đang nói. `messageCount` luôn đúng với số tin đã lưu.
- Bỏ `POST /sync`. App đọc `GET /chats` và tự so với danh sách đang có. Giữ `/sync` thì Backend phải nhớ "lần xem trước" theo robot, và khi 15 người thử dùng chung tài khoản, người xem trước sẽ làm người sau không thấy báo có chat mới.
- Xóa một chat, gỡ kèm xóa và xóa tài khoản đều xong trong **một transaction**, luôn trả `done: true`. Khóa theo thứ tự tài khoản → robot → chat. Trước khi xóa chat thì ghi `erased_session`, đồng thời dọn dấu cũ hơn 2 ngày.

- [x] Giữ và sửa test cũ của: đọc chat, xóa chat, gỡ robot, xóa tài khoản, báo cáo, chặn người lạ. Thêm `running_chat_is_listed_at_once`, `message_count_grows_with_the_chat`, `delete_works_while_the_robot_is_talking`, `unclaim_with_delete_drops_later_reports`, `kept_history_is_still_visible_to_next_owner`.
- [x] Test hợp đồng: `chat_api_json_is_unchanged` so tên và kiểu trường với những gì `chat_summary.dart`, `chat_message.dart` đọc.
- [x] `grep -ri xiaozhi src/main` chỉ còn một khóa cấu hình tên `xiaozhi` trong `server-base.json`, do phần mềm máy chủ robot quy định. Toàn bộ test đạt: `./mvnw -o test -DforkCount=2`.
- [ ] Đề xuất commit: `feat: record chats from our own robot server`.

## Task 5: Máy chủ robot

**File:** tạo thư mục `robot-server/`: `Dockerfile`, `requirements.txt` (ghim mọi phiên bản), `entrypoint.py`, `overlay/` (bản đang chạy thử: Google nghe, Google nói, OpenAI kèm lớp soi), `overlay/config/logger.py`, `prompt.txt`, `tests/`, `NOTICE` (giấy phép MIT và nguồn).

- Dockerfile tải mã nguồn đúng commit `d5099bf` và kiểm tra mã SHA-256. Chạy bằng user thường.
- `entrypoint.py` đọc biến môi trường, viết `data/.config.yaml` vào tmpfs rồi chạy `app.py`. Thiếu biến thì dừng với tên biến, không in giá trị.
- Ba phần overlay đọc khóa từ biến môi trường, không từ cấu hình Backend gửi.
- `logger.py` mới: chỉ in giờ, mức, tên phần, vị trí dòng và loại lỗi, **không in nội dung thông báo**, không ghi ra file. Bản gốc in cả câu người nói khi có lỗi.
- Thẻ vào cửa: bản gốc cố định hạn 30 ngày và bỏ qua cấu hình, còn robot chỉ xin thẻ mới khi khởi động. Đổi thành 180 ngày lúc build, để robot cắm điện liên tục không bị từ chối. Robot đã bị đổi MAC hoặc chưa đăng ký vẫn bị chặn ở `agent-models`.
- Giữ dấu câu trong chữ gửi về Backend. Bản gốc cắt dấu câu, làm tin trong app khó đọc.
- Từ đánh thức: mọi tin "vừa được đánh thức" từ robot đều chỉ làm robot nghe tiếp, không lưu thành một câu của người dùng. Không cần danh sách từ.
- Nói một mạch quá 55 giây: tự chia thành nhiều đoạn, tối đa 4, thay vì nhắc người dùng nói ngắn lại.
- Tên cuộc trò chuyện: khi nói xong, máy chủ robot nhờ OpenAI tóm tắt thành tên tiếng Việt tối đa 8 từ, soi qua cùng bộ lọc rồi gửi về Backend. Khóa OpenAI vẫn chỉ nằm ở máy chủ robot. Lỗi, hết giờ hoặc bị lọc thì không gửi, Backend giữ tên tạm.
- `chat_history_conf: 1`: chỉ gửi chữ, không gửi âm thanh.

- [x] Test trong container: `blocks_bad_reply`, `safe_reply_when_filter_is_down`, `logs_never_contain_chat_text` (kể cả khi Google, OpenAI, Backend trả lỗi), giữ dấu câu, chia câu nói dài, không lưu từ đánh thức, tên tóm tắt và tên tạm khi lỗi. Tất cả nằm trong `robot-server/tests/test_robot_server.py`. Xóa file âm thanh và 3 robot nói cùng lúc được kiểm tra khi chạy cả bộ ở Task 6.
- [ ] Đề xuất commit: `feat: add robot server`.

## Task 6: Ghép và nghiệm thu trên máy Mac

**File:** sửa `deploy/compose.yaml`, `deploy/Caddyfile`, `deploy/backend.env.example`, `README.md`, `TARGET_ARCHITECTURE.md`; tạo `deploy/robot.env.example`.

| File | Biến mới | Bỏ |
|---|---|---|
| `backend.env` | `ROBOT_API_SECRET`, `ROBOT_TOKEN_KEY`, `ROBOT_WS_URL` | `XIAOZHI_BEARER_TOKEN` |
| `robot.env` | `ROBOT_API_SECRET`, `ROBOT_TOKEN_KEY` (giống trên), `GOOGLE_API_KEY`, `OPENAI_API_KEY` | – |

- Compose: thêm `robot`, `mem_limit: 400m`, tmpfs cho `tmp` và `data`, chờ Backend khỏe mới chạy, không mở cổng ra ngoài. Caddy không phụ thuộc `robot`: robot hỏng thì app vẫn chạy.
- Caddy: `/robot/ws` → `robot:8000`; `/robot/ota/` → Backend; `/internal/*` → 404.

- [x] Chạy cả bộ bằng Compose với PostgreSQL tạm. 3 robot ảo nói chuyện, rồi dùng app trên máy ảo: làm mới khi robot đang nói thì thấy câu vừa nói, đọc, xóa chat, gỡ kèm xóa, xóa tài khoản. Báo cáo chỉ kiểm tra bằng test, vì trên máy không có hộp thư; thử lại sau Task 8.
- [x] Tắt từng phần khi đang nói, máy chủ không treo. Backend tắt: robot nói tiếp, câu được gửi bù khi bật lại. OpenAI lỗi: robot nói "Mình đang hơi bận". Google lỗi: robot im lặng.
- Đo trên máy Mac, 3 robot ảo cùng nói: tiếng đầu tiên sau 3,2–4,5 giây; RAM máy chủ robot 110 MB, Backend 274 MB, Caddy 52 MB.
- [x] Từ ngoài gọi `/internal/robot/config/server-base` phải nhận 404.
- [ ] Đề xuất commit: `feat: deploy robot server beside the backend`.

## Task 7: App, chính sách, tài liệu

**Làm mới chat trong app.** File: `chat_repository.dart`, `chat_list_controller.dart`, `chat_conversation_controller.dart`, `merge_chats.dart`, `chat_history_screen.dart`, `chat_conversation_screen.dart`; xóa `sync_result.dart`.

- Danh sách và nội dung chat đọc lại trang đầu khi mở màn hình và khi quay lại app. Lần trước chưa xong thì không gọi thêm. Tự đọc lại mà lỗi mạng thì giữ nội dung đang có, không báo lỗi.
- Bấm nút hoặc kéo xuống thì đọc lại ngay. Bấm tiếp trong vòng 3 giây kể từ **lần bấm trước**: không gọi máy chủ, báo "Vừa cập nhật".
- Ghép theo `messageId`: tin đã có thì **thay nội dung**, vì câu robot đang nói sẽ dài thêm mà số tin không đổi. Mở lại chat thì hiện bản trong RAM trước rồi đọc lại. Bỏ `matches` và `expectedCount`.
- Đang đọc tin cũ thì tin mới không làm nhảy chỗ đang xem.
- Đọc lại mà chat đã bị xóa ở máy khác: báo rồi quay về danh sách.

- [x] Test app: `refreshes_on_open_and_on_resume`, `no_second_call_while_one_is_running`, `second_manual_refresh_within_3_seconds_makes_no_call`, `growing_robot_message_replaces_the_old_text`, `more_than_one_page_of_new_messages_leaves_no_gap`, `silent_refresh_error_shows_nothing`, `chat_deleted_elsewhere_closes_the_screen`, `reading_position_does_not_jump`.
- [ ] Đề xuất commit ở app: `feat: refresh chats from our own server`.

**Chính sách và tài liệu**

| Chỗ | Sửa gì |
|---|---|
| `deploy/web/privacy.html` | Thay Xiaozhi bằng Google (nghe, nói) và OpenAI (nghĩ). Bỏ "không nhận bản ghi âm": giọng nói **có đi qua** máy chủ của ta rồi xóa ngay. Bỏ trí nhớ của robot. Nói rõ OpenAI có thể giữ nội dung tối đa 30 ngày, kể cả khi người dùng đã xóa chat |
| `deploy/web/delete-account.html` | Bỏ Xiaozhi và trí nhớ, thêm phần 30 ngày của OpenAI |
| App: `delete_account_dialog`, `unclaim_dialog`, `delete_chat_dialog` | Bỏ câu nói về trí nhớ của robot. Sửa 2 ghi chú trong `chat_repository.dart` và README. Build bản mới trước khi tải lên Play |
| `google-play/khai-bao.md` | Bên xử lý dữ liệu thay mình: AWS, Neon, Google, OpenAI. Viết lại phần giải thích về âm thanh, kiểm tra lại với quy định của Google |
| `google-play/huong-dan-nguoi-thu.md`, `xu-ly-xoa-tai-khoan.md` | Bỏ token, Xiaozhi; sửa lệnh robot ảo |
| `CHECKLIST_GOOGLE_PLAY.md` | B19 không cần X và xiaozhi.me nữa; B23 thêm MAC; thêm Task 8, 9; bỏ việc thay token |
| Các tài liệu cũ trong repo | Giữ làm lịch sử, thêm một dòng dẫn sang kế hoạch này |

Trang chính sách mới lên mạng **cùng lúc** với bản mới ở Task 8, không sớm hay muộn hơn.

## Task 8: Đưa lên AWS *(hỏi Product Owner trước từng bước)*

0. Đổi ngày "Cập nhật lần cuối" trên trang chính sách thành ngày đưa lên.
1. Build hai image amd64, chuyển lên server. Bản đang chạy chưa đổi.
2. Product Owner tự điền khóa vào `robot.env` và bí mật mới vào `backend.env`.
3. Dừng Backend, sao lưu, kiểm tra file sao lưu, chạy script chuyển đổi trên Neon.
4. Bật bản mới cùng trang chính sách mới. App ngừng khoảng vài phút. Cài app mới lên iPhone ngay sau đó, vì bản cũ còn gọi `/sync`.
5. Product Owner gắn MAC cho các robot. Chạy 3 robot ảo để kiểm tra.
6. Giới hạn khóa Google theo IP `13.228.208.108`.

**Mức RAM phải đạt** khi 3 robot nói cùng lúc trong 10 phút: còn trống ít nhất 60 MB, swap không tăng liên tục, không container nào bị khởi động lại, thời gian chờ không quá 5 giây. Không đạt thì tắt máy chủ robot, giữ Backend và app chạy, hỏi Product Owner về t3.small.

**Tự làm mới 3 giây (tùy chọn).** Đo thêm 10 phút nữa, vẫn 3 robot nói, giả lập thêm 15 người mở app, mỗi người đọc chat 3 giây một lần. Vẫn đạt mức RAM và thời gian chờ ở trên và CPU trung bình tăng thêm không quá 5 điểm phần trăm so với lần đo trước, thì thêm tự làm mới vào app: chỉ chạy khi màn hình chat đang mở, làm mới im lặng. Không đạt thì bỏ, app vẫn dùng bình thường.

## Task 9: Robot thật

- [ ] Bạn giữ robot nạp firmware v2.6.0, đọc MAC khi nạp, nhập địa chỉ `https://<tên miền>/robot/ota/` trong trang cài Wi-Fi.
- [ ] Product Owner gắn MAC, bật robot, nói chuyện 10 phút: đo thời gian chờ, thử nơi ồn, giọng vùng miền, nói chen ngang, đánh thức.
- [ ] Không nạp được thì dùng robot ảo cho Google và người thử.

## 6. Lịch

| Task | Ai | Sớm nhất | Muộn nhất |
|---|---|---|---|
| Duyệt kế hoạch | Product Owner | T3 29/12 | T4 30/12 |
| 1–4 Backend và database | Người viết code | T4 30/12 | T6 1/1 |
| 5–6 Máy chủ robot, nghiệm thu | Người viết code | T5 31/12 | CN 3/1 |
| 7 App, chính sách, tài liệu | Người viết code; Product Owner duyệt chữ | T5 31/12 | CN 3/1 |
| 8 Đưa lên AWS | Cùng làm | T7 2/1 | T3 5/1 |
| 9 Robot thật | Bạn giữ robot, Product Owner | Sau Task 8 | T5 7/1 |
| Gửi Google duyệt bản thử kín (B12) | Product Owner | T4 6/1 | T6 8/1 |

Task 9 trễ thì **không** chặn B12: tài khoản mẫu dùng robot ảo.

**Ngày hết hạn cần nhớ:** gói thử Google khoảng 29/3/2027 (sau đó robot không nghe, không nói được), khóa OpenAI khoảng 30/4/2027, AWS 28/4/2027.
