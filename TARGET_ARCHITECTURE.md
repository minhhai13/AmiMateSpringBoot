# Kiến trúc đích AmiMate

> **29/12/2026:** phần Xiaozhi trong tài liệu này không còn đúng. AmiMate giờ dùng máy chủ robot riêng, xem [ROBOT_SERVER_PLAN.md](ROBOT_SERVER_PLAN.md).

Ngày: 23/12/2026. Trạng thái: **Product Owner đã duyệt.** Đang triển khai trên nhánh `rebuild`; tiến độ xem [IMPLEMENTATION_PLAN.md](IMPLEMENTATION_PLAN.md). Chưa đụng database Neon.

Tài liệu này dựa trên [ARCHITECTURE_AUDIT.md](ARCHITECTURE_AUDIT.md) và các quyết định đã chốt. Chỗ nào khác với [REFACTORING_PLAN.md](REFACTORING_PLAN.md) thì theo tài liệu này; các điểm khác được liệt kê ở mục 14.

## 1. Mục tiêu

| Mục tiêu | Cách đo |
|---|---|
| Ít request đến Xiaozhi nhất có thể | Không có gì mới: 1 request. Có N chat mới: 1 + N |
| Không mất tin nhắn | Lỗi mạng hay restart ở bất kỳ bước nào cũng tự bù được |
| App nhanh | Mở màn hình không chờ Xiaozhi; mỗi lần làm mới chỉ cần 1 request từ app |
| Riêng tư | Chỉ chủ robot đọc được chat |
| Dễ vận hành | Một server 1 GB RAM, chi phí thấp |

**Không nằm trong phạm vi:** xác minh email, quên mật khẩu, giới hạn đăng nhập, khóa unclaim ([nangcapduan.md](nangcapduan.md)); LLM riêng, xóa lịch sử khi unclaim ([cactinhnangkhituchube.md](cactinhnangkhituchube.md)).

## 2. Phương án đã so sánh

| Phương án | Số request | Đánh giá |
|---|---|---|
| A. Giữ bảng "lượt hỏi–đáp", vá từng lỗi | 1 + N, có lúc thừa | Logic ghép câu phức tạp, là nơi sinh lỗi. **Loại** |
| **B. Lưu từng tin nhắn, đánh dấu chat đã tải đủ** | **1 + N** | **Chọn** |
| C. Không lưu chat, gọi thẳng Xiaozhi | 1 mỗi lần mở màn hình | Tốn request, Xiaozhi xóa là mất. **Loại** |
| D. Chỉ tải nội dung khi người dùng mở chat | 1, cộng 1 cho mỗi chat được mở | Ít request nhất, nhưng chat chưa mở sẽ mất nếu Xiaozhi xóa. **Loại** vì trái quyết định "Xiaozhi xóa thì ta vẫn giữ" |

Để lưu đủ mọi chat, mỗi chat mới cần ít nhất 1 request. Vì vậy **1 + N là mức thấp nhất** khi N dưới 100 và mỗi chat không quá 100 tin.

## 3. Dữ kiện về Xiaozhi

Đo trên 21 chat thật của robot `2496934`, chỉ đọc.

| Dữ kiện | Kết quả | Ảnh hưởng đến thiết kế |
|---|---|---|
| Kích thước trang | 100 được chấp nhận, 200 bị từ chối | Dùng 100 cho cả danh sách chat và tin nhắn |
| Độ dài chat | Tối đa 24 tin | Mỗi chat chỉ tốn 1 request |
| Thứ tự tin nhắn | ID tăng theo thời gian, đúng 21/21 chat | Phân trang tin nhắn theo ID |
| Thứ tự chat | Danh sách mới nhất trước, ID chat giảm dần đúng theo thứ tự danh sách. Chat có ID lớn hơn luôn diễn ra sau: không chat nào có tin muộn hơn tin đầu của chat kế tiếp | Dừng sớm và phân trang chat theo ID. Đây là quan sát trên 21 chat, không phải cam kết của Xiaozhi; Backend báo lỗi nếu ID trong một trang không giảm dần |
| Tốc độ | Kết nối mới 0,19 giây; dùng lại kết nối 0,06 giây | Phải tái sử dụng kết nối |
| Tin rỗng, chat không có câu trả lời cuối | Không có | – |
| ETag, thông tin giới hạn tần suất | Không có | Không dùng được request có điều kiện |

### Chat chỉ xuất hiện sau khi phiên kết thúc

**Product Owner đã thử với robot và xác nhận ngày 23/12/2026:** Xiaozhi chỉ tạo chat sau khi phiên kết thúc. Phiên kết thúc khi người dùng im lặng quá một khoảng thời gian cấu hình được trên robot, hiện đặt 1 phút; đổi giá trị này không ảnh hưởng đến Backend.

Khớp với dữ liệu đã đo: ở cả 21 chat, tin cuối sớm hơn giờ tạo chat từ 0 đến 70 giây, không có tin nào muộn hơn.

Hệ quả:
- Chat đã thấy trong danh sách thì không có thêm tin. Người dùng nói tiếp sẽ sang chat mới.
- Người dùng không xem được phiên đang diễn ra. Đây là giới hạn của Xiaozhi, app cần nói rõ.
- Giờ tạo chat cũng là giờ phiên kết thúc, nên dùng luôn để hiển thị.

## 4. Kiến trúc tổng thể

```text
┌──────────┐ HTTPS ┌───────────────── EC2 t3.micro ─────────────────┐
│ Flutter  │──────>│ Caddy ──> Spring Boot (một instance)           │
└──────────┘       └──────────────┬─────────────────┬───────────────┘
                                  │                 │ chỉ khi cần dữ liệu mới
                           PostgreSQL (Neon)     Xiaozhi API
```

### Thành phần Backend

| Thành phần | Trách nhiệm | Không làm |
|---|---|---|
| `AuthController`, `AuthService` | Đăng ký, đăng nhập, cấp JWT | – |
| `DeviceController`, `DeviceService` | Provision, claim, unclaim, danh sách robot, kiểm tra chủ | Đọc chat |
| `ChatController` | API chat | Logic nghiệp vụ |
| `ChatQueryService` | Đọc chat từ DB | Gọi Xiaozhi |
| `ChatSyncService` | Đồng bộ danh sách, tải nội dung chat còn thiếu (kể cả khi người dùng mở chat đó), giới hạn tần suất, chạy song song | Giữ transaction khi gọi mạng |
| `ChatStore` | Mọi thao tác ghi chat, mỗi hàm một transaction | Gọi mạng |
| `XiaozhiClient` | Gọi API, đọc JSON, xử lý token và lỗi | Biết về DB hay người dùng |

`XiaozhiClient` là ranh giới duy nhất với Xiaozhi. Khi chuyển sang LLM riêng, phần đọc chat, bảng dữ liệu và app gần như giữ nguyên.

Cấu trúc package giữ theo layer như hiện tại; chỉ tách `XiaozhiClient` và `XiaozhiApiClient` sang package `integration.xiaozhi`.

## 5. Đồng bộ dữ liệu

**Nền tảng của toàn bộ mục này:** chat đã xuất hiện trên Xiaozhi thì đã kết thúc và không thay đổi nữa (mục 3). Vì vậy mỗi chat chỉ cần **tải đủ một lần**. Phòng khi điều này không đúng, Backend so số tin Xiaozhi báo trong danh sách và tự tải lại chat nào có số tin thay đổi (mục 5.1).

### 5.1 Trạng thái của một chat

Có hai cột, `downloaded` và `remote_msg_count`:

| `downloaded` | Ý nghĩa | Gọi Xiaozhi nữa không? |
|---|---|---|
| `false` | Chưa có nội dung, hoặc cần tải lại vì số tin thay đổi | Có, đến khi tải đủ |
| `true` | Đã lưu đủ tin | **Không**, trừ khi số tin Xiaozhi báo thay đổi |

Nội dung được ghi **trọn vẹn hoặc không ghi gì**: toàn bộ tin nhắn, `message_count` và `downloaded = true` nằm trong một transaction. Không có trạng thái "tải được một nửa", nên cũng không cần logic để nối tiếp phần còn dở.

#### Tự bù khi số tin thay đổi

`remote_msg_count` là `msg_count` mà Xiaozhi báo trong danh sách chat. Bình thường số này không bao giờ đổi.

- Khi ghi danh sách: chat đã có mà `msg_count` khác `remote_msg_count` thì lưu số mới và đặt `downloaded = false`. Chat được tải lại ở ngay bước tải nội dung, tin thiếu được thêm vào, tin cũ giữ nguyên. Ghi cảnh báo vào log, vì đây là dấu hiệu Xiaozhi hoạt động khác với xác nhận ở mục 3.
- Khi tải xong: chỉ đặt `downloaded = true` nếu `remote_msg_count` vẫn bằng giá trị đọc **trước khi tải**. Nếu đã đổi thì vẫn lưu tin, nhưng giữ `false` để tải lại.
- **Không tốn thêm request:** danh sách đằng nào cũng phải tải. So 100 chat chỉ là so 100 cặp số trong RAM.
- Nếu Xiaozhi không trả `msg_count` thì bỏ qua so sánh, không coi là thay đổi. Nếu không, mọi chat sẽ bị tải lại vô ích.
- Chỉ kiểm tra chat nằm trong các trang danh sách được tải, thường là 100 chat mới nhất.
- Không so `msg_count` với số tin đã lưu, vì hai số này đếm khác nhau (mục 5.4). Chỉ so với chính nó ở lần trước.

### 5.2 Đồng bộ danh sách chat

| Cách kích hoạt | Giới hạn mỗi robot |
|---|---|
| **Tự động**, khi vào danh sách chat hoặc quay lại app từ nền mà đang ở màn hình này | 5 phút |
| Kéo danh sách hoặc bấm nút đồng bộ | 10 giây |

Tự đồng bộ: app hiện dữ liệu DB trước, đồng bộ ngầm, rồi cập nhật danh sách tại chỗ. Chỉ đồng bộ robot đang xem, không phụ thuộc vào việc đăng nhập. Bị giới hạn thì app không hiện gì; bị lỗi thì giữ dữ liệu cũ và báo nhẹ.

Cả hai giới hạn tính từ lần đồng bộ gần nhất, dù tự động hay bằng tay, thành công hay lỗi. Backend kiểm tra, nên đóng mở app nhiều lần hoặc dùng hai điện thoại cũng không tốn thêm request.

```text
1. Kiểm tra chủ robot.
2. Còn trong thời gian giới hạn, hoặc đang đồng bộ → trả COOLDOWN, 0 request.
3. Tải danh sách, mới nhất trước, 100 chat/trang, đến khi gặp chat đã có trong DB.
4. Ghi toàn bộ danh sách vào DB trong MỘT transaction.
5. Tải nội dung mọi chat chưa downloaded, mới nhất trước,
   song song tối đa 4 chat, không bắt đầu request mới sau 8 giây.
6. Trả về trạng thái kèm trang đầu của danh sách từ DB, kể cả khi COOLDOWN.
```

**Thời gian:** 8 giây tính từ lúc bắt đầu cả lượt đồng bộ, gồm cả tải danh sách và thời gian chờ đến lượt. Request cuối cùng tốn tối đa 6 giây (mục 5.6), nên cả lượt dưới khoảng 14 giây, nằm trong 15 giây chờ của app.

Khi ghi danh sách, chat đã có thì chỉ cập nhật khi tiêu đề khác (tiêu đề do Xiaozhi tóm tắt, có thể đến sau) hoặc số tin khác (mục 5.1). Tiêu đề rỗng không ghi đè tiêu đề đã có.

#### Lật trang danh sách

```text
trang = 1
lặp:
   tải trang; gom MỌI chat của trang vào danh sách tạm (lọc trùng theo ID)
   nếu total nhỏ hơn total của trang trước → dừng và báo lỗi, không ghi gì
   nếu ID trong cùng một trang không giảm dần → sai cấu trúc, dừng và báo lỗi
   nếu hết trang mà chưa gặp chat đã có, và số chat nhận được ít hơn total → báo lỗi, không ghi gì
   DỪNG nếu: trang rỗng, hoặc chat CŨ NHẤT của trang đã có trong DB, hoặc đã đến trang cuối
   trang = trang + 1
ghi toàn bộ danh sách tạm vào DB trong MỘT transaction
```

Có lỗi ở bất kỳ trang nào thì **không ghi gì cả**, trả lỗi 502. Lần sau bắt đầu lại từ trang 1.

**Ví dụ: DB có 300 chat, robot có thêm 150 chat mới.**

| Trang | Nội dung | Quyết định |
|---|---|---|
| 1 | 100 chat mới nhất, đều chưa có trong DB | Chat cũ nhất chưa có → tải tiếp |
| 2 | 50 chat mới còn lại và 50 chat đã có | Chat cũ nhất đã có → **dừng** |

Tốn 2 request danh sách. Sau đó tải nội dung 150 chat. Nếu hết 8 giây mà chưa xong thì trả `PARTIAL`; các chat còn lại đã nằm trong DB nên lần sau tải tiếp.

#### Vì sao dừng ở chat đã có mà không bỏ sót

Thuật toán luôn giữ một **quy tắc bất biến**: *nếu một chat đã có trong DB thì mọi chat cũ hơn nó cũng đã có trong DB.*

1. **Lần đầu:** chỉ ghi DB sau khi đã đọc đến trang cuối, nên DB có đủ mọi chat.
2. **Các lần sau:** đọc liên tục từ chat mới nhất xuống đến khi gặp chat X đã có. Mọi chat mới hơn X vừa được đọc; mọi chat cũ hơn X đã có theo quy tắc trên.
3. **Lỗi giữa chừng:** không ghi gì, nên quy tắc không bị phá.

**Nếu danh sách thay đổi khi đang lật trang** (chỉ có thể xảy ra khi có từ 100 chat mới trở lên):

- Có chat mới: các chat bị đẩy xuống nên chỉ có thể **trùng**, không sót. Trùng là bình thường, chỉ cần lọc. Chat vừa xuất hiện được lấy ở lần sau.
- Có chat bị xóa: các chat bị kéo lên nên có thể **sót** một chat ở ranh giới hai trang. Điều này chỉ xảy ra khi số bị xóa nhiều hơn số thêm vào, và khi đó `total` chắc chắn giảm nên bị phát hiện.

**Giới hạn:** quy tắc bất biến bị phá nếu có người tự tay xóa một phần dòng trong bảng `chat_session`. Muốn làm sạch thì phải xóa toàn bộ chat của robot đó.

### 5.3 Mở màn hình

Mọi màn hình hiện dữ liệu từ DB. Trong đoạn chat **không có** nút đồng bộ hay thao tác kéo để làm mới, vì chat đã kết thúc thì không có tin mới. Cuộn lên chỉ để tải dần tin cũ hơn từ DB.

**Trường hợp duy nhất gọi Xiaozhi khi mở đoạn chat:** chat chưa `downloaded` (lần đồng bộ trước bị lỗi hoặc hết 8 giây). Backend tải ngay thay vì hiện trang trống.

- Chỉ tải khi mở chat, tức là request không có `before`. Cuộn lên xem tin cũ luôn chỉ đọc DB.
- Áp dụng cùng giới hạn thời gian như mục 5.2, để app không phải chờ quá 15 giây.
- Chat đã có nội dung nhưng đang chờ tải lại mà tải lỗi: hiện nội dung đang có, không báo lỗi.
- Chat chưa có nội dung mà tải lỗi thì API trả 502 và app hiện nút **"Thử lại"**, gọi lại đúng API mở chat. Trong 3 giây sau lần lỗi, Backend không gọi lại Xiaozhi.
- Nếu chat đó đang được tải bởi một yêu cầu khác thì dùng chung kết quả, không tải hai lần.

### 5.4 Tải nội dung một chat

`pageSize=100`, `order=asc`, **không gửi** `includeTools`. Đọc mọi trang, giữ tạm trong bộ nhớ, rồi kiểm tra:

```text
1. Đọc được mọi trang, không trang nào lỗi.
2. total giống nhau ở tất cả các trang, và lớn hơn 0.
3. Số ID khác nhau nhận được = total.
4. Role chỉ gồm user và assistant.
```

Đạt cả bốn thì ghi vào DB và đặt `downloaded = true` (trừ khi số tin vừa đổi trong lúc tải, mục 5.1). Sai một điều thì không ghi gì, chat giữ `false`.

- Mọi chat thật hiện nay tối đa 24 tin, nằm trong **một response**, nên điều kiện 2 chỉ có ý nghĩa với chat trên 100 tin. Nó phát hiện trường hợp có tin bị xóa giữa hai trang.
- Bỏ ký tự NUL vì PostgreSQL không nhận. Tin rỗng vẫn được lưu để số tin khớp; app không hiển thị.
- Ghi theo lô bằng `INSERT ... ON CONFLICT DO NOTHING`.

#### Vì sao dùng `total` để xác nhận đủ

Đã kiểm tra trên **cả 21 chat thật**: khi không gửi `includeTools`, `total` luôn bằng số tin `user` + `assistant`. Với `pageSize=5` trên 3 chat, `total` là tổng của cả chat và giống nhau ở mọi trang; ghép các trang lại không trùng, không thiếu.

Không dùng `msg_count` trong danh sách chat để xác nhận đủ: nó tính cả tin tool (6 chat) và dư thêm 1 ở 7 chat.

#### Khi tải không thành công

| Tình huống | Xử lý |
|---|---|
| Mất mạng, timeout, Xiaozhi lỗi 5xx | Chat giữ `false`, tải lại ở lần đồng bộ sau |
| 401 | Như trên, đồng thời dừng các chat còn lại |
| Xiaozhi trả lời nhưng dữ liệu không đạt kiểm tra | Tải lại ở các lần đồng bộ sau, **tối đa 5 lần**, rồi thôi tự tải. Người dùng mở chat đó thì vẫn thử lại |

Số lần không đạt được đếm trong RAM, nên restart (ví dụ khi sửa lỗi hoặc thay token) sẽ đếm lại từ đầu; tải thành công hoặc số tin thay đổi cũng đếm lại từ đầu. Chat đã thôi tự tải không tính vào `pendingChats`, để app không nhắc mãi. Trường hợp dễ gặp nhất là chat bị xóa trên Xiaozhi trước khi ta kịp tải nội dung.

### 5.5 Số request

```text
Đồng bộ danh sách = D + C

D (danh sách) = min( ⌊N / 100⌋ + 1 , max(1, ⌈T / 100⌉) )
C (nội dung)  = tổng ⌈số tin / 100⌉ của mọi chat chưa downloaded, gồm chat có số tin thay đổi
```

**N:** số chat chưa có trong DB. **T:** tổng số chat của robot trên Xiaozhi.

Khi N dưới 100, mỗi chat không quá 100 tin và không còn chat cũ chờ tải, công thức là đúng **1 + N**, bằng mức thấp nhất có thể (mục 2). Request lỗi phải làm lại là phần cộng thêm.

| Tình huống | D | C | Tổng | Hiện tại |
|---|---|---|---|---|
| Không có gì mới | 1 | 0 | **1** | 1 |
| 2 chat mới | 1 | 2 | **3** | 4 |
| Lần đầu, 21 chat | 1 | 21 | **22** | 23 |
| Lần đầu, 250 chat | 3 | 250 | **253** | 263 |
| 99 chat mới, DB đã có 300 | 1 | 99 | **100** | – |
| 100 chat mới, DB đã có 300 | 2 | 100 | **102** | – |
| 150 chat mới, DB đã có 300 | 2 | 150 | **152** | – |

| Thao tác khác | Request |
|---|---|
| Mở app, xem danh sách robot | **0** |
| Mở đoạn chat đã tải, cuộn xem tin cũ | **0** |
| Mở đoạn chat chưa tải được nội dung | **1** |
| Vào danh sách chat, đồng bộ lần trước chưa quá 5 phút | **0** |
| Kéo lại danh sách trong 10 giây | **0** |
| Token đã hết hạn | **0** |

**Mô phỏng lại theo cơ chế mới:**

| Phép thử | Kết quả |
|---|---|
| 1.500 lịch sử có lỗi mạng, chat và tin bị xóa giữa lúc lật trang: chat `downloaded` mà thiếu tin | **0** |
| Sau một lần đồng bộ không lỗi: chat bị sót hoặc chưa tải | **0** |
| Bỏ kiểm tra `total` của danh sách | 32 lịch sử sót chat |
| Đối chiếu công thức trên 3.000 trường hợp | Khớp toàn bộ |
| Giả sử xác nhận ở mục 3 **sai**, chat xuất hiện khi người dùng đang nói, 3.000 lịch sử: còn thiếu tin sau một lần đồng bộ không lỗi | **0**; nếu không so số tin thì 2.991 |
| 100 chat đã xong, không có gì đổi, 4 lần đồng bộ | 1, 1, 1, 1 request |
| Một chat có thêm tin, 3 lần đồng bộ | 2, 1, 1 request |
| Một chat mãi không đạt kiểm tra, 8 lần đồng bộ | 2, 2, 2, 2, 2, 1, 1, 1 request |

Đây là mô hình thuật toán, không phải code Java. Các kịch bản này sẽ được viết lại thành test khi triển khai.

### 5.6 Giao tiếp với Xiaozhi

| Nội dung | Thiết kế |
|---|---|
| Kết nối | Một HTTP client dùng chung, giữ kết nối để tái sử dụng |
| Timeout | Kết nối 2 giây, đọc 4 giây. Bình thường một request chỉ mất 0,06–0,2 giây |
| Song song | Tối đa 4 request cho toàn server, chia lần lượt giữa các robot đang đồng bộ; đóng thread pool khi tắt ứng dụng |
| Tự thử lại | Không. Chat lỗi được giữ trong DB và tải ở lần đồng bộ sau. Riêng HTTP client của Java có thể gửi lại một lần khi kết nối bị ngắt mà chưa có trả lời; chỉ là request đọc nên vô hại |
| Chuyển hướng | Không đi theo, để token không bị gửi sang địa chỉ khác |
| Token dán sai | Có khoảng trắng, xuống dòng hoặc ký tự lạ thì coi như thiếu token (503), ghi cảnh báo không kèm giá trị |
| Token sắp hết hạn | Đọc thời hạn trong JWT khi khởi động; ghi cảnh báo khi còn dưới 24 giờ. Không ghi token |
| Token đã hết hạn | Báo lỗi ngay, không gọi Xiaozhi |
| Xiaozhi trả 401 | Dừng các chat còn lại, không gọi lại trong 60 giây |
| Response sai cấu trúc | Lỗi rõ ràng, không ghi dữ liệu dở dang |

Token vẫn lấy từ `XIAOZHI_BEARER_TOKEN` và thay thủ công mỗi 7 ngày.

Khóa "đang đồng bộ", các mốc thời gian và số lần không đạt đều nằm trong RAM; restart chỉ làm mất các giá trị này, không mất dữ liệu. Khi chạy nhiều server mới cần chuyển vào DB; hiện tại ràng buộc UNIQUE đã đủ để tránh trùng.

### 5.7 Giới hạn còn lại

- **Tự bù chỉ hoạt động khi Xiaozhi báo số tin mới** trong danh sách, và chat còn nằm trong các trang được tải.
- **Tin hoặc chat bị xóa trên Xiaozhi trước khi ta kịp tải:** không lấy lại được. Dữ liệu đã lưu thì giữ nguyên.
- **Nội dung bị sửa trên Xiaozhi sau khi ta đã tải:** không cập nhật.
- **Chat trên 100 tin** chưa có trong dữ liệu thật; mới thử cùng cơ chế với `pageSize=5`.

## 6. Tốc độ app

| Kỹ thuật | Lợi ích |
|---|---|
| Hiện dữ liệu DB trước, đồng bộ sau | Không bao giờ chờ Xiaozhi để thấy nội dung cũ |
| API làm mới **trả luôn dữ liệu mới** | App chỉ gọi 1 lần thay vì đồng bộ rồi tải lại |
| Danh sách chat đọc từ một bảng | Không phải tính lại từ mọi tin nhắn |
| Phân trang theo ID | Không cần đếm tổng, tốc độ không giảm khi kéo sâu |
| Giữ dữ liệu trong bộ nhớ app khi đang đăng nhập | Quay lại màn hình thấy ngay, không có vòng xoay |
| Đoạn chat đã mở thì không gọi lại Backend, trừ khi `messageCount` trong danh sách khác với bản đang giữ | Nội dung bình thường không đổi |
| Ghi tin nhắn theo lô | Một chat chỉ cần một lượt ghi |

- Bộ nhớ đệm chỉ nằm trong RAM của app, xóa khi đăng xuất hoặc unclaim. Không lưu chat của người dùng xuống ổ đĩa điện thoại.
- Lần mở đầu tiên sau khi Neon ngủ có thể chậm thêm vài trăm mili giây.

## 7. Database

Schema mới hoàn toàn, không tương thích schema cũ.

```text
app_user 1 ──< device 1 ──< chat_session 1 ──< chat_message
```

### `app_user`

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| `id` | bigint | Khóa chính, tự tăng |
| `email` | varchar(255) | Duy nhất, lưu chữ thường |
| `password_hash` | varchar(100) | Bắt buộc |
| `created_at` | timestamptz | Bắt buộc |

Không thêm cột "đã xác minh email". Theo `nangcapduan.md`, tài khoản chỉ được tạo sau khi xác minh, nên đăng ký tạm sẽ nằm ở bảng riêng sau này.

Thêm ở đợt nâng cấp: `token_version`, `wrong_password_count` (int, mặc định 0), `password_locked_until` (có thể rỗng). Bảng mới `email_code` lưu HMAC của mã gửi qua email, duy nhất theo `(email, purpose)`.

### `device`

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| `id` | bigint | Khóa chính, tự tăng |
| `agent_id` | bigint | Duy nhất. App và API gọi là `deviceId` |
| `name` | varchar(100) | Bắt buộc |
| `owner_id` | bigint | Khóa ngoại đến `app_user`, có thể rỗng, có index |
| `claimed_at` | timestamptz | Rỗng khi chưa có chủ |
| `pin_hash` | varchar(100) | BCrypt |
| `failed_pin_attempts` | int | Mặc định 0 |
| `pin_locked_until` | timestamptz | Có thể rỗng |
| `created_at` | timestamptz | Bắt buộc |

### `chat_session`

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| `id` | bigint | Khóa chính, tự tăng |
| `device_id` | bigint | Khóa ngoại đến `device` |
| `xiaozhi_chat_id` | bigint | Duy nhất cùng `device_id` |
| `title` | text | Có thể rỗng |
| `remote_created_at` | timestamptz | Thời điểm tạo theo Xiaozhi, cũng là lúc phiên kết thúc |
| `message_count` | int | Rỗng khi chưa tải |
| `remote_msg_count` | int | `msg_count` Xiaozhi báo gần nhất, chỉ để phát hiện thay đổi. Rỗng nếu Xiaozhi không trả |
| `downloaded` | boolean | Mặc định false; `true` là đã lưu đủ |

### `chat_message`

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| `id` | bigint | Khóa chính, tự tăng |
| `session_id` | bigint | Khóa ngoại đến `chat_session` |
| `xiaozhi_message_id` | bigint | Duy nhất cùng `session_id` |
| `role` | varchar(20) | `USER` hoặc `ASSISTANT` |
| `content` | text | Bắt buộc, không giới hạn độ dài |
| `created_at` | timestamptz | Bắt buộc |

### Index

**Đã chốt:** hai ràng buộc UNIQUE trên bảng chat, UNIQUE `device(agent_id)` và một index `device(owner_id)`. Lựa chọn này dựa trên phân tích truy vấn, **chưa đo bằng `EXPLAIN`**. Product Owner quyết định bỏ qua việc đo vì lượng dữ liệu hiện rất nhỏ.

| # | Truy vấn | Lọc và sắp xếp | Index phục vụ |
|---|---|---|---|
| Q1 | Robot của tài khoản | `owner_id = ?` | Index `device(owner_id)`, **phải thêm** |
| Q2 | Tìm robot theo mã | `agent_id = ?` | UNIQUE `device(agent_id)` |
| Q3 | Danh sách chat, có `before` | `device_id = ? and xiaozhi_chat_id < ?`, giảm dần, lấy 31 dòng | UNIQUE `(device_id, xiaozhi_chat_id)`, quét ngược |
| Q4 | Chat nào đã có trong DB | `device_id = ?` và danh sách ID | Như Q3 |
| Q5 | Tin nhắn, có `before` | `session_id = ? and xiaozhi_message_id < ?`, giảm dần, lấy 51 dòng | UNIQUE `(session_id, xiaozhi_message_id)`, quét ngược |
| Q6 | Chat cần tải nội dung | `device_id = ? and downloaded = false`, giảm dần theo chat | Dùng tạm như Q3: đọc các chat của robot rồi lọc |

- **Q6 chưa có index riêng**, chấp nhận được khi mỗi robot có ít chat. Nếu sau này đồng bộ chậm lại vì robot có hàng nghìn chat, thêm index một phần `(device_id, xiaozhi_chat_id) where downloaded = false` bằng câu SQL riêng, vì `@Index` không tạo được loại này.
- Khóa ngoại đều có index bắt đầu bằng cột đó, nên xóa dòng cha không phải quét cả bảng con.

### Kiểu thời gian

Phải bỏ dòng `hibernate.type.preferred_instant_jdbc_type=TIMESTAMP` trong `application.properties`. Dòng này khiến Hibernate tạo cột `timestamp` không có múi giờ, trái với `timestamptz` ở trên. Giữ `hibernate.jdbc.time_zone=UTC`.

### Quản lý schema

| Môi trường | `ddl-auto` | Lý do |
|---|---|---|
| Phát triển | `update` | Tiện thay đổi |
| AWS | `validate` | Schema lệch code thì dừng ngay, không tự sửa |
| Trước khi bán thương mại | Flyway | Khi tự chủ LLM, dữ liệu không lấy lại được từ Xiaozhi |

**Chuyển sang schema mới**, chỉ làm khi Product Owner xác nhận:
1. **Tắt tự động deploy trên Render** trước khi đẩy code mới lên Git.
2. Tạo một **database mới, trống** trong cùng project Neon, không xóa bảng cũ. Backend mới trỏ vào database này.
3. Khởi động một lần với `update` để tạo bảng. Không cần `create`, tránh rủi ro quên tắt.
4. Chuyển sang `validate` và khởi động lại.
5. **Đổi `JWT_SECRET` cùng lúc.** ID tài khoản bắt đầu lại từ 1, nên token cũ có thể trỏ sang tài khoản mới.
6. Đăng ký lại tài khoản, provision robot, nhận PIN mới, claim và đồng bộ. Build lại app với địa chỉ server mới, vì địa chỉ mặc định trong app đang là Render.
7. Khi hệ thống mới chạy ổn: tắt Render, rồi xóa database cũ.

**Vì sao không dùng chung database:** Backend trên Render chạy `ddl-auto=update`, và cả hai phiên bản đều có bảng `app_user`, `device`, `chat_session` nhưng khác cột. Nếu dùng chung, bản này sẽ thêm cột vào bảng của bản kia và làm hỏng cả hai. Tách database còn giúp quay lại bản cũ được ngay nếu cần. App cũ không dùng được với Backend mới và ngược lại, nên phải chuyển cả hai cùng lúc.

Khi cần đổi schema trên AWS trước giai đoạn thương mại: đặt `update` cho một lần deploy, kiểm tra, rồi trả về `validate`. `update` không đổi kiểu cột và không xóa cột; những thay đổi đó cần câu SQL được duyệt.

## 8. API

Tiền tố `/api/v1`, trừ `GET /health` nằm ở gốc. Lỗi trả theo `ProblemDetail` như hiện tại.

| API | Xác thực | Ghi chú |
|---|---|---|
| `POST /auth/register/code` | Không | Gửi mã 6 số. Luôn trả 202 như nhau, dù email đã có tài khoản hay chưa |
| `POST /auth/register` | Mã trong email | Thêm `code`. Chỉ tạo tài khoản khi mã đúng |
| `POST /auth/login` | Không | Có giới hạn số lần sai |
| `POST /auth/password/code`, `POST /auth/password/reset` | Mã trong email | Đặt lại mật khẩu; mọi JWT đã phát hết hiệu lực |
| `POST /devices/provision` | `X-Admin-Secret` | Giữ nguyên |
| `POST /devices/claim` | JWT | Chính chủ claim lại thì trả 200, không đổi gì (bấm lại sau khi mất mạng) |
| `GET /devices` | JWT | Thêm `claimedAt` |
| `POST /devices/{deviceId}/unclaim` | JWT + mật khẩu | `deleteHistory: true` xóa vĩnh viễn chat và trí nhớ, trả `{done, remaining}`, gọi lại đến khi `done`. Không có thì giữ dữ liệu, trả 204 |
| `DELETE /devices/{deviceId}/chats/{chatId}` | JWT | Xóa một chat, cả trên Xiaozhi |
| `POST /account/delete` | JWT + mật khẩu | Xóa tài khoản cùng dữ liệu của mọi robot, trả `{done, remaining}` |
| `GET /devices/{deviceId}/chats?before=&size=30` | JWT | Thay `GET /logs/sessions` |
| `POST /devices/{deviceId}/sync?auto=false` | JWT | Thay `POST /logs/sync-xiaozhi`. `auto=true` khi app tự gọi, áp dụng giới hạn 5 phút |
| `GET /devices/{deviceId}/chats/{chatId}/messages?before=&size=50` | JWT | Thay `GET /logs`. Nếu chat chưa tải nội dung thì tải từ Xiaozhi trước (mục 5.3) |
| `POST /devices/{deviceId}/chats/{chatId}/messages/{messageId}/report` | JWT | Báo cáo một câu của robot qua email của dự án, không lưu DB |
| `GET /health` | Không | Mới, không truy vấn DB |

`before` là ID do Xiaozhi cấp. `size` tối đa 100.

Trong JSON, `deviceId` và `agentId` vẫn là **chuỗi** như hiện tại dù DB lưu bigint, vì app đang kiểm tra đúng kiểu chuỗi. Giới hạn 18 chữ số để không tràn bigint; hiện đang cho phép 20.

### Danh sách chat

```json
{
  "items": [
    {
      "chatId": 89508199,
      "title": "Học từ vựng tiếng Anh",
      "occurredAt": "2026-10-25T08:12:56Z",
      "messageCount": 18
    }
  ],
  "hasMore": false
}
```

`occurredAt` là `remote_created_at`. `messageCount` là `null` khi chưa có nội dung; app dựa vào đó để hiện "Chưa tải". Không trả cột `downloaded` ra API, vì chat đang chờ tải lại vẫn có nội dung để xem.

### Làm mới danh sách

```json
{
  "status": "UPDATED",
  "newChats": 2,
  "pendingChats": 0,
  "chats": { "items": [], "hasMore": false }
}
```

### Tin nhắn

```json
{
  "items": [
    {
      "messageId": 3617944581,
      "role": "ASSISTANT",
      "content": "Chào bạn nha!",
      "createdAt": "2026-10-25T08:12:50Z"
    }
  ],
  "hasMore": false
}
```

Tin mới nhất đứng đầu. `hasMore` nghĩa là còn tin **cũ hơn**; app lấy tiếp bằng `before` khi người dùng cuộn lên.

### Trạng thái làm mới

| `status` | Khi nào | App hiển thị |
|---|---|---|
| `UPDATED` | Có chat mới hoặc vừa tải thêm nội dung | "Đã cập nhật" |
| `NO_CHANGE` | Không có gì mới | "Không có cuộc trò chuyện mới" |
| `COOLDOWN` | Còn trong thời gian giới hạn (mục 5.2) hoặc đang đồng bộ | "Vừa cập nhật"; không hiện gì nếu là tự đồng bộ |
| `PARTIAL` | Còn chat chưa tải được. Ưu tiên hơn `UPDATED` nếu đúng cả hai | "Còn N đoạn chat chưa tải, kéo để thử lại" |

### Mã lỗi

| Mã | Trường hợp |
|---|---|
| 400 | Dữ liệu sai, sai PIN, sai mật khẩu khi unclaim |
| 401 | **Chỉ khi** thiếu JWT, JWT sai, tài khoản của JWT không còn hoặc sai thông tin đăng nhập. App tự đăng xuất khi API cần JWT trả mã này |
| 403 | Sai Admin Secret |
| 404 | Không tồn tại hoặc không phải của mình, không phân biệt hai trường hợp |
| 409 | Email đã đăng ký, robot đã có chủ khác |
| 429 | Khóa PIN |
| 502 | Xiaozhi lỗi và không cập nhật được gì, hoặc không tải được nội dung của chat đang mở |
| 503 | Token Xiaozhi thiếu, hết hạn hoặc bị Xiaozhi từ chối. Không bao giờ trả 401 cho app vì app sẽ đăng xuất |

## 9. Bảo mật

### Phân quyền

Mọi API chat kiểm tra trọn chuỗi **người dùng → robot → chat** ngay trong truy vấn:

```sql
select s.* from chat_session s
join device d on d.id = s.device_id
where d.agent_id = :deviceId and d.owner_id = :userId and s.xiaozhi_chat_id = :chatId
```

Backend không gọi Xiaozhi với `chatId` chưa có trong DB của đúng robot đó, vì mọi robot dùng chung một token.

### Claim

Trong một transaction: khóa dòng `device` bằng `SELECT ... FOR UPDATE`, kiểm tra chủ, kiểm tra khóa PIN, so PIN, rồi cập nhật.

- Sai 5 lần thì khóa 15 phút. Hết hạn khóa thì đếm lại từ đầu.
- Đúng PIN thì đặt số lần sai về 0, ghi `owner_id` và `claimed_at`.
- PIN băm bằng BCrypt, dùng chung `PasswordEncoder`; bỏ lớp `ApiKeys`.

**Lưu lần sai dù API trả lỗi.** Mặc định, Spring hoàn tác transaction khi có exception, nên số lần sai vừa tăng sẽ bị mất và robot **không bao giờ bị khóa**. Hàm claim dùng một exception riêng cho trường hợp sai PIN, `WrongPinException` (lớp con của `ApiException`, trả 400), và chỉ exception này không hoàn tác:

```java
@Transactional(noRollbackFor = WrongPinException.class)
```

Không dùng `noRollbackFor = ApiException.class` vì quá rộng: nếu có lỗi khác xảy ra sau khi đã gán chủ, dữ liệu vẫn bị lưu. Đã thử: API trả 409 mà `owner_id` vẫn được ghi; với `WrongPinException` thì hoàn tác đúng.

Không ghi số lần sai bằng một transaction riêng chạy lồng bên trong (`REQUIRES_NEW`): transaction ngoài đang khóa dòng `device`, nên transaction trong sẽ phải chờ chính nó.

Không gọi hàm này từ bên trong một transaction khác, vì transaction ngoài vẫn sẽ hoàn tác. Controller không được đặt `@Transactional`.

Đã thử trên bản mẫu với database H2, 5 kết nối, 20 luồng:

| Phép thử | `@Transactional` thường | Có `noRollbackFor` cho sai PIN |
|---|---|---|
| Sai 6 lần liên tiếp | DB ghi **0** lần, không khóa | DB ghi 5 lần, lần thứ 6 trả 429 |
| 400 PIN sai cùng lúc | So PIN cả **400** lần | So đúng **5** lần, 395 lần còn lại trả 429 |
| Nhập đúng PIN khi đang khóa | Chưa bao giờ bị khóa | 429 |
| Gọi bên trong transaction khác | – | Mất số đếm, vì vậy bị cấm |

Các phép thử về logic claim: 40 người cùng nhập đúng PIN thì chỉ 1 người thành công, 39 người nhận 409; sai 4 lần rồi đúng thì đếm về 0; hết hạn khóa thì thử lại được. Cần chạy lại toàn bộ trên PostgreSQL khi triển khai.

Với tối đa 5 lần mỗi 15 phút, dò trung bình 500.000 PIN của một robot mất khoảng 2,9 năm.

**Rủi ro chấp nhận:** người có tài khoản có thể cố tình nhập sai để khóa một robot chưa claim trong 15 phút.

### Unclaim

Kiểm tra chủ và mật khẩu, rồi đặt `owner_id` và `claimed_at` về rỗng. Giữ PIN và lịch sử chat. Quyền xem mất ngay vì mọi truy vấn đều kiểm tra chủ hiện tại. Lần đồng bộ đang chạy dở có thể lưu nốt dữ liệu vào robot, không ảnh hưởng quyền xem.

### Khác

- Không khởi động nếu `ADMIN_SECRET` rỗng hoặc ngắn hơn 16 ký tự. Bỏ mật khẩu DB mặc định.
- Mật khẩu tối đa 72 byte UTF-8. Email trùng luôn trả 409, kể cả khi đăng ký đồng thời.
- URL không tồn tại không được trả 401 khi JWT hợp lệ. `GET /health` phải được cho phép riêng trong `SecurityConfig`, vì hiện mọi URL lạ đều bị chặn.
- Log không chứa token, mật khẩu, PIN hay nội dung chat.
- JWT giữ một loại token, hạn theo `JWT_EXPIRATION_MINUTES`. JWT mang `ver`; mỗi request so với `app_user.token_version`, nên đặt lại mật khẩu hoặc xóa tài khoản có hiệu lực ngay.
- Giới hạn đăng nhập, mã qua email và khóa khi sai mật khẩu 3 lần: xem [UPGRADE_IMPLEMENTATION_PLAN.md](UPGRADE_IMPLEMENTATION_PLAN.md).

## 10. Flutter

Giữ Riverpod, GoRouter, Dio và cấu trúc theo tính năng.

| Màn hình | Hành vi |
|---|---|
| Danh sách robot | "Đã kết nối" dùng `claimedAt`. Thêm "Gỡ liên kết robot" |
| Danh sách chat | Mở: hiện dữ liệu DB rồi tự đồng bộ ngầm, tối đa 5 phút một lần. Kéo xuống ở đầu hoặc bấm nút: đồng bộ ngay |
| Đoạn chat | Mở: tin mới nhất ở dưới. Cuộn lên: tải dần tin cũ hơn. Không có nút hay thao tác làm mới. Tải lỗi: hiện nút "Thử lại" |

- Mỗi tin nhắn là một bong bóng với giờ riêng. "Không có nội dung" không còn xuất hiện vì không còn ghép câu.
- Danh sách hiện "N tin nhắn" thay cho "N lượt chat".
- Bỏ dòng "N cuộc trò chuyện" ở đầu danh sách, vì phân trang mới không đếm tổng.
- Sau khi đồng bộ, app **hợp nhất** trang đầu vào danh sách theo `chatId`, không làm mất vị trí đang cuộn. Nếu trang đầu không trùng chat nào với danh sách đang có (hơn 30 chat mới) thì thay cả danh sách, để không khuyết ở giữa.
- Lỗi mạng: giữ nội dung đang xem, báo ngắn.
- Tự đồng bộ mà không có gì mới thì không hiện thông báo.
- Tải trang cũ hơn bị lỗi thì chờ người dùng chạm để thử lại, không tự gọi theo mỗi lần cuộn.
- Robot bị gỡ ở điện thoại khác: lần đồng bộ kế tiếp nhận 404, app xóa chat của robot đó khỏi RAM.
- Màn hình danh sách chat ghi rõ: "Cuộc trò chuyện sẽ hiện sau khi bạn nói xong".
- Hộp thoại unclaim cảnh báo người claim sau xem được chat cũ.
- Thời gian chờ của app giữ 15 giây.
- Xóa `chatHistoryProvider`, `ChatHistoryController`, `FeaturePlaceholderScreen`.

## 11. Triển khai trên AWS

| Nội dung | Thiết kế |
|---|---|
| Máy | t3.micro, Singapore, ổ gp3, swap 1 GB. Điều kiện nâng lên t3.small ở phần Bộ nhớ |
| Chạy | Docker Compose: Caddy và Backend |
| HTTPS | Caddy tự cấp chứng chỉ; cần một tên miền, chọn ở Giai đoạn 6 |
| Mạng | Chỉ mở 80 và 443. Quản trị qua Session Manager hoặc SSH giới hạn IP |
| Image | Build ngoài EC2, kiến trúc x86; JRE 21, user thường |
| JVM | Heap tối đa 200 MB, Serial GC, xem phần Bộ nhớ |
| Secret | File `backend.env` trên server, chỉ root đọc được, không commit. File `.env` chỉ chứa tên miền |
| Đổi token Xiaozhi | Sửa file môi trường rồi khởi động lại container |
| Log | Giới hạn dung lượng và số file |
| Chi phí | Đặt cảnh báo ngân sách trước khi tạo máy |

Chuyển sang VPS Lanit sau này dùng lại cùng image, Compose và Neon.

### Bộ nhớ trên máy 1 GB

**Số đo của Backend hiện tại** trên máy phát triển (macOS, database H2 trong RAM), sau 150 lượt đăng nhập và 2.500 lượt đọc, 20 kết nối cùng lúc:

| Cấu hình | Khi rảnh | Sau tải | Lỗi |
|---|---|---|---|
| Mặc định của JVM | 389 MB | 435 MB | 0 |
| **Đề xuất: heap 200 MB** | 372 MB | **408 MB** | 0 |
| Chặt: heap 128 MB | 366 MB | 397 MB | 0 |

Thành phần của cấu hình đề xuất, theo Native Memory Tracking:

| Phần | Đang dùng | Giới hạn |
|---|---|---|
| Java heap | 92 MB | 200 MB |
| Metaspace và class | 102 MB | 160 MB |
| Mã đã biên dịch | 31 MB | 64 MB |
| Symbol | 36 MB | – |
| Thread stack | 28 MB | 512 KB mỗi thread, Tomcat tối đa 20 thread |
| Phần khác, gồm thư viện JVM và file nạp vào RAM | Khoảng 120 MB | – |

**Giảm heap không giúp nhiều:** từ 200 xuống 128 MB chỉ bớt 11 MB, vì phần lớn bộ nhớ nằm ngoài heap.

**Ngân sách cho cả máy:**

| Thành phần | Dự kiến | Giới hạn | Nguồn |
|---|---|---|---|
| Backend | 410 MB | 512 MB | Đo trên macOS |
| Caddy | 40 MB | 96 MB | Ước lượng |
| Docker và containerd | 100 MB | – | Ước lượng |
| Hệ điều hành và công cụ quản trị | 200 MB | – | Ước lượng |
| **Tổng** | **750 MB** | – | – |
| Còn lại trong khoảng 950 MB dùng được | **Khoảng 200 MB** | – | Ước lượng |

Kết luận tạm: **1 GB đủ cho quy mô hiện tại nhưng biên an toàn mỏng.** Amazon Linux 2023 chỉ tự bật swap cho máy dưới 800 MB ([AWS](https://docs.aws.amazon.com/linux/al2023/ug/system-requirements.html)), nên t3.micro phải tạo swap thủ công.

**Cấu hình đề xuất:**

```text
-XX:+UseSerialGC -Xms64m -Xmx200m -Xss512k
-XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=64m
-XX:MaxDirectMemorySize=32m -XX:+ExitOnOutOfMemoryError
```

```properties
server.tomcat.threads.max=20
server.tomcat.threads.min-spare=4
```

Docker: Backend `mem_limit: 512m`, Caddy `mem_limit: 96m`, cả hai `restart: unless-stopped`. Khi hết bộ nhớ, JVM thoát và được khởi động lại thay vì treo; trạng thái đồng bộ nằm trong DB nên không mất.

**Đo lại với Backend mới (23/12/2026, container arm64 trên máy Mac, PostgreSQL thật):** 241 MB khi rảnh, 289 MB sau 300 chat và 2.650 lượt gọi, thấp hơn dự kiến 410 MB ở trên. Vẫn phải đo trên EC2.

**Cách đo trước khi quyết định:**

1. Triển khai lên t3.micro với cấu hình trên, ghi lại `free -m` trước và sau khi chạy từng container.
2. Chạy tải: 20 kết nối đọc chat cùng lúc, đăng nhập liên tục, đồng bộ lần đầu nhiều chat, và một lần cập nhật image khi hệ thống đang chạy.
3. Theo dõi 48 giờ bằng `docker stats`, `free -m`, `vmstat 5`, log GC và `memory.events` của container.

| Chỉ số | Giữ 1 GB | Nâng lên 2 GB |
|---|---|---|
| Backend sau tải | Dưới 430 MB | Trên 460 MB kéo dài |
| Cột `available` của `free -m` | Trên 120 MB | Dưới 80 MB kéo dài |
| Swap đọc vào (`si` của `vmstat`) | Gần 0 khi chạy bình thường | Lặp lại liên tục |
| Container bị dừng vì hết RAM | 0 | Từ 1 lần |
| Full GC khi chạy ổn định | Hiếm | Nhiều lần mỗi phút |

Chỉ cần **một** dấu hiệu ở cột phải là nâng lên t3.small. Kết quả nằm giữa hai cột thì theo dõi thêm một tuần. Nâng cấp chỉ cần dừng máy, đổi loại và bật lại. Nếu không muốn theo dõi, chọn t3.small ngay từ đầu với chi phí máy gấp đôi.

### Kết nối Neon

Gói miễn phí có 100 CU-giờ mỗi tháng, khoảng 400 giờ ở mức 0,25 CU, trong khi EC2 chạy khoảng 730 giờ. Hết hạn mức thì database bị dừng đến kỳ sau ([Neon](https://neon.com/docs/introduction/plans)). Neon ngủ khi không có truy vấn trong 5 phút, còn HikariCP mặc định giữ 10 kết nối và kiểm tra chúng mỗi 2 phút ([HikariCP](https://github.com/brettwooldridge/HikariCP)). **Suy luận:** cấu hình mặc định sẽ khiến Neon không ngủ được. Cần xác nhận trên biểu đồ của Neon sau khi deploy.

```properties
spring.datasource.hikari.maximum-pool-size=5
spring.datasource.hikari.minimum-idle=0
spring.datasource.hikari.idle-timeout=60000
spring.datasource.hikari.keepalive-time=0
spring.datasource.hikari.connection-timeout=10000
```

URL kết nối cần `sslmode=require`, `tcpKeepAlive=true`, `socketTimeout=30` và `reWriteBatchedInserts=true`. `GET /health` không chạm DB để không đánh thức Neon.

### Biến môi trường

| Biến | Trạng thái |
|---|---|
| `SPRING_DATASOURCE_URL`, `DB_USERNAME`, `DB_PASSWORD` | Giữ, bắt buộc |
| `DB_HOST`, `DB_PORT`, `DB_NAME` | Giữ cho máy phát triển. Không cần khi đã có `SPRING_DATASOURCE_URL` |
| `JWT_SECRET`, `JWT_EXPIRATION_MINUTES`, `ADMIN_SECRET`, `XIAOZHI_BEARER_TOKEN` | Giữ |
| `XIAOZHI_SYNC_COOLDOWN_SECONDS` | Giữ, mặc định đổi thành 10, dùng cho thao tác tay ở danh sách chat |
| `SPRING_JPA_HIBERNATE_DDL_AUTO` | Mới, đặt `validate` trên AWS |
| `SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT` | Bỏ được vì đã có trong cấu hình |
| `PORT` | Bỏ, code không dùng |

`ADMIN_SECRET` phải dài ít nhất 16 ký tự, nếu không Backend sẽ không khởi động (mục 9). `.env` trên máy phát triển đã đạt; kiểm tra lại khi cấu hình server. Mật khẩu DB không còn giá trị mặc định, nên khi chạy trên máy phải đặt `DB_PASSWORD`.

`README.md` phải được cập nhật cùng lúc, vì đang mô tả API và giá trị mặc định cũ.

## 12. Kiểm thử

| Nhóm | Nội dung chính |
|---|---|
| Đồng bộ | Lỗi ở từng bước rồi thử lại; restart giữa chừng; hai chat, một lỗi; đếm đúng số request theo bảng 5.5; toàn bộ kịch bản mô phỏng; lật trang danh sách với 99, 100 và 150 chat mới; chat bị xóa khi đang lật trang; tiêu đề đến sau; thiếu `msg_count` thì không tải lại; Xiaozhi chậm thì cả lượt vẫn dưới 15 giây; giới hạn 5 phút và 10 giây |
| Tải nội dung | Tải lỗi hoặc thiếu tin thì không ghi gì và `downloaded` vẫn `false`; `total` bằng 0, `total` đổi giữa hai trang, role lạ; chat hơn 100 tin; không đạt 5 lần thì thôi tự tải nhưng mở chat vẫn thử; chat đã `downloaded` và số tin không đổi thì không gọi Xiaozhi; số tin đổi thì tải lại đúng một lần và bù đủ; số tin đổi trong lúc đang tải thì vẫn tải lại; tải lại lỗi vẫn hiện nội dung cũ; hai người mở cùng một chat chỉ tải một lần |
| Phân quyền | Mọi API với tài khoản khác, robot chưa claim, chat của robot khác, chủ cũ sau unclaim |
| Claim | Số lần sai còn trong DB sau khi API trả 400; lỗi khác sau khi gán chủ thì hoàn tác; 400 PIN sai cùng lúc chỉ có 5 lần được so; nhiều người claim cùng lúc; restart khi đang khóa; hết hạn khóa |
| Database | Chạy trên PostgreSQL thật trong Docker, vì H2 khác về `ON CONFLICT`, khóa dòng và kiểu dữ liệu |
| App | Cuộn lên xem tin cũ không trùng, không khuyết; tải lỗi thì hiện "Thử lại"; vào danh sách chat: hiện DB trước rồi tự đồng bộ một lần, trong 5 phút không gọi lại Xiaozhi; mở app và mở đoạn chat đã tải không gọi đồng bộ; tự đồng bộ lỗi vẫn giữ dữ liệu; kéo và nút ở danh sách cho cùng kết quả; hơn 30 chat mới không làm danh sách bị khuyết; đồng bộ ngầm không làm mất vị trí cuộn; lỗi không mất nội dung |
| Tài nguyên | RAM theo quy trình ở mục 11; Neon có ngủ khi không ai dùng |

## 13. Rủi ro và điểm cần thử thật

| Vấn đề | Cách xử lý |
|---|---|
| Tin nhắn có đủ ngay khi chat vừa xuất hiện không | Nếu số tin tăng sau đó thì tự bù. Vẫn kiểm tra một lần khi chạy thử với robot: tải ngay lúc chat vừa xuất hiện, 1 phút sau tải lại và so sánh |
| Xiaozhi đổi cách hoạt động, tạo chat khi người dùng đang nói | Hiện không xảy ra. Nếu xảy ra, chat tự được bù ở lần đồng bộ sau và log có cảnh báo (mục 5.1) |
| Xiaozhi đổi API không báo trước | Lỗi rõ ràng, chat cũ vẫn đọc được từ DB |
| Dữ liệu Xiaozhi thay đổi giữa các trang | Phát hiện và đọc lại; các giới hạn nằm ở mục 5.7 |
| Chat hơn 100 tin chưa có trong dữ liệu thật | Đã thử cùng cơ chế với `pageSize=5`; kiểm tra lại khi có chat đủ dài |
| Neon không ngủ | Theo dõi tuần đầu; phương án dự phòng là đặt PostgreSQL trên server |

## 14. Khác với REFACTORING_PLAN.md

| Kế hoạch cũ | Kiến trúc đích | Lý do |
|---|---|---|
| Vá bảng `chat_log` | Bảng `chat_message` mới | Được phép làm lại schema |
| Đánh dấu bằng `remote_msg_count = null` | Cột `downloaded` và `remote_msg_count` | Tách rõ "đã tải đủ" với "số tin Xiaozhi báo" |
| Cắt tin dài hơn 10.000 ký tự | Cột `text`, không cắt | Không mất nội dung |
| Giữ phân trang offset | Phân trang theo ID | API đổi sẵn; chat mới không làm lệch trang |
| Khóa PIN trong RAM, thêm giới hạn theo tài khoản | Khóa trong DB theo robot | Một cơ chế cho cả dò PIN và claim đồng thời; tạo tài khoản mới là lách được giới hạn theo tài khoản |
| Giữ `/logs` | API dưới `/devices/{deviceId}` | Thể hiện đúng quan hệ sở hữu |
| `ddl-auto=update` ở mọi nơi | `validate` trên AWS | Không tự đổi schema khi chạy thật |
| Chỉ xóa hai bảng chat | Database mới, xóa database cũ sau khi chạy ổn | Product Owner không cần giữ dữ liệu; hai phiên bản không làm hỏng bảng của nhau |

Các mục khác trong kế hoạch cũ vẫn giữ nguyên mục tiêu. Các bước triển khai nằm ở [IMPLEMENTATION_PLAN.md](IMPLEMENTATION_PLAN.md).
