# Nâng cấp dự án

> **29/12/2026:** phần Xiaozhi trong tài liệu này không còn đúng. AmiMate giờ dùng máy chủ robot riêng, xem [ROBOT_SERVER_PLAN.md](ROBOT_SERVER_PLAN.md).

**Cả 7 mục đã code xong ngày 24/12/2026, chưa đưa lên AWS.** Phần “Hiện tại” ở mỗi mục mô tả trước khi làm.

Cách làm, thứ tự và tiến độ: [UPGRADE_IMPLEMENTATION_PLAN.md](UPGRADE_IMPLEMENTATION_PLAN.md).

## 1. Xác minh email khi đăng ký

- **Hiện tại:** Người dùng có thể đăng ký bằng email và mật khẩu mà không cần xác minh email. Hệ thống chưa đảm bảo email đăng ký thực sự thuộc quyền kiểm soát của người dùng.
- **Mục tiêu:** Bắt buộc xác minh email trước khi tạo tài khoản chính thức. Chỉ những người dùng đã xác minh email thành công mới được đăng ký và sử dụng ứng dụng.
- **Yêu cầu đã chốt:**
  1. Người dùng nhập email và mật khẩu, sau đó hệ thống gửi mã OTP hoặc liên kết xác minh qua email.
  2. Trước khi xác minh thành công, chỉ lưu thông tin đăng ký tạm thời cần thiết; không tạo tài khoản `User` chính thức trong database.
  3. Chỉ tạo tài khoản chính thức sau khi người dùng xác minh email thành công.
  4. Email chưa xác minh không được đăng nhập hoặc sử dụng các API yêu cầu xác thực.
  5. OTP/token phải có thời hạn, chỉ sử dụng một lần; cần giới hạn số lần xác minh, gửi lại và có biện pháp chống brute-force, lạm dụng gửi email.
  6. Không cần duy trì khả năng tương thích với tài khoản cũ chưa xác minh vì dự án đang trong giai đoạn phát triển và dự kiến reset database trước khi triển khai chính thức.
- **Lưu ý về định hướng:** Đây là quyết định nghiệp vụ đã được thống nhất. Không cần hỏi lại về việc có cho phép tài khoản chưa xác minh sử dụng ứng dụng hay cách xử lý tài khoản cũ. Người thực hiện có thể chủ động lựa chọn OTP hoặc liên kết xác minh và thiết kế chi tiết kỹ thuật phù hợp, nhưng phải tuân thủ các yêu cầu trên.

## 2. Quên mật khẩu qua email

- **Mục tiêu:** người dùng tự lấy lại quyền truy cập qua email đã xác minh.
- **Lưu ý khi làm:**
  - Gửi liên kết hoặc mã đặt lại dùng một lần, có thời hạn. Không gửi mật khẩu qua email.
  - Không cho biết email có tồn tại trong hệ thống hay không.
  - Sau khi đổi mật khẩu, các phiên đăng nhập cũ phải hết hiệu lực. JWT hiện tại chưa hỗ trợ việc này.
- **Phụ thuộc:** mục 1.

## 3. Giới hạn nhập sai mật khẩu khi unclaim

- **Hiện tại:** unclaim sẽ yêu cầu mật khẩu nhưng chưa giới hạn số lần sai.
- **Đã chốt:** sai tối đa **3 lần**, sau đó không cho unclaim trong **1 ngày** và báo về email của chủ tài khoản.
- **Lưu ý khi làm:** lưu số lần sai và thời điểm khóa trong database, để không mất khi server khởi động lại.
- **Cần quyết định:** khóa theo từng robot hay cả tài khoản; nhập đúng có đặt lại số lần sai không.
- **Phụ thuộc:** mục 1.

## 4. Giới hạn đăng nhập và đăng ký

- **Hiện tại:** không giới hạn số lần thử, nên có thể đoán mật khẩu liên tục.
- **Mục tiêu:** giới hạn theo email và địa chỉ IP.
- **Lưu ý khi làm:** nếu server đứng sau proxy thì phải lấy đúng IP thật, tránh chặn nhầm mọi người. Mục này không phụ thuộc email nên có thể làm sớm hơn.

## 5. Xóa tài khoản

- **Hiện tại:** không có. Người dùng chỉ hủy liên kết được robot; tài khoản và lịch sử chat vẫn còn.
- **Mục tiêu:** người dùng tự xóa tài khoản ngay trong app, phải nhập lại mật khẩu.
- **Khi nào cần:** trước khi đưa app lên App Store hoặc Google Play, vì cả hai yêu cầu app cho đăng ký thì cũng phải cho xóa tài khoản. Google Play còn yêu cầu một trang web để xin xóa tài khoản.
- **Đã chốt:** luôn xóa vĩnh viễn lịch sử chat và trí nhớ của mọi robot thuộc tài khoản, theo mục 6. Không có lựa chọn giữ lại.
- **Lưu ý khi làm:** xóa sạch bên Xiaozhi cho mọi robot trước, theo mục 6. Sau đó, trong cùng một transaction: xóa chat trong database, hủy liên kết mọi robot rồi xóa tài khoản. Lỗi giữa chừng thì giữ nguyên tài khoản để người dùng thử lại. JWT cũ phải hết hiệu lực. Màn hình xác nhận phải nói rõ dữ liệu nào bị xóa.
- **Phụ thuộc:** mục 6.

## 6. Xóa lịch sử chat và trí nhớ của robot

- **Hiện tại:** unclaim giữ nguyên lịch sử chat và trí nhớ, nên người liên kết sau xem được chat cũ, và robot có thể nhắc lại chuyện của chủ cũ.
- **Đã chốt:**

| Trường hợp | Chat và trí nhớ |
|---|---|
| Xóa tài khoản | Luôn xóa |
| Unclaim | Người dùng chọn **xóa** hoặc **giữ lại**, chung cho cả chat và trí nhớ |

- Xóa ở cả database của AmiMate và Xiaozhi, không khôi phục được. Mã PIN luôn được giữ để robot liên kết lại được.
- Hộp thoại unclaim phải nói rõ: chọn xóa thì mất vĩnh viễn; chọn giữ thì người liên kết robot sau sẽ xem được chat cũ.

**API Xiaozhi** (gốc `https://xiaozhi.me`, header `Authorization: Bearer <token>` như các API đang dùng). Product Owner đã gọi thử cả ba với robot thật ngày 23/12/2026 và đều hoạt động:

| Việc | API |
|---|---|
| Lấy danh sách trí nhớ | `GET /api/agents/{agentId}/memories` |
| Xóa một mục trí nhớ | `DELETE /api/agents/{agentId}/memories/{memoryId}` |
| Xóa một chat | `DELETE /api/agents/{agentId}/chats/{chatId}` |

`memoryId` là trường `id` của từng mục trong **cả hai** danh sách `data.profile` và `data.context`. Mỗi lần gọi chỉ xóa được một mục.

- **Không dùng** `POST /api/agents/{agentId}/devices/delete` (Unlink): robot bị gỡ khỏi agent và phải gắn lại bằng mã 6 số.
- **Cách làm đã chốt: xóa xong mới gỡ.** Không thêm cột, không cần thời gian chờ:
  1. Người dùng nhập mật khẩu, chọn "Xóa". App hiện "Đang xóa…".
  2. Backend xóa mọi chat, rồi mọi mục trí nhớ bên Xiaozhi.
  3. Đọc lại hai danh sách từ Xiaozhi. Chỉ khi cả hai đã trống mới xóa chat trong database và hủy liên kết, trong cùng một transaction.
  4. Lỗi giữa chừng thì robot **vẫn thuộc về chủ cũ**, app báo "Chưa xóa xong, vui lòng thử lại". Lần sau xóa tiếp phần còn lại.
  - Chọn "Giữ lại" thì hủy liên kết ngay như hiện nay, không gọi Xiaozhi.
- **Lưu ý khi làm:**
  - Đây không phải API có tài liệu chính thức, chỉ đọc được từ mã trang web Xiaozhi, nên có thể thay đổi mà không báo.
  - Lấy danh sách chat cần xóa từ Xiaozhi, không từ database, vì có thể có chat chưa đồng bộ.
  - Robot có nhiều chat có thể không xóa kịp trong một request. Mỗi lần gọi có giới hạn thời gian và trả về số chat còn lại, app tự gọi tiếp.
  - Không được đồng bộ robot trong lúc đang xóa. Chat đã bị xóa sẵn bên Xiaozhi thì coi là thành công.
  - Token Xiaozhi hết hạn thì tạm thời không xóa được cho tới khi thay token.
  - Các mục trí nhớ đã xem đều cập nhật khoảng 4 giờ sáng giờ Việt Nam, nên có thể Xiaozhi tổng hợp trí nhớ mỗi đêm (chưa xác nhận). Vì vậy xóa chat trước, trí nhớ sau; cần thử xem hôm sau trí nhớ có xuất hiện lại không.
  - Chưa biết Xiaozhi xóa hẳn dữ liệu hay chỉ ẩn đi. Chính sách quyền riêng tư phải viết đúng điều đã biết.
- **Cần quyết định:** hộp thoại unclaim chọn sẵn "xóa" hay bắt người dùng tự chọn. Đề xuất: không chọn sẵn.
- **Phụ thuộc:** không phụ thuộc mục nào. Làm trước mục 5.

## 7. Xóa một cuộc chat

- **Hiện tại:** không có. Người dùng chỉ xem được chat.
- **Mục tiêu:** ở danh sách chat, người dùng **nhấn giữ** một cuộc chat rồi chọn "Xóa cuộc trò chuyện".
- **Yêu cầu:**
  1. Hỏi lại trước khi xóa, nói rõ là không khôi phục được. Không cần nhập mật khẩu.
  2. Xóa ở cả Xiaozhi và database: Xiaozhi trước, thành công rồi mới xóa trong database. Nếu chỉ xóa trong database, lần đồng bộ sau sẽ tải lại.
  3. Lỗi thì cuộc chat vẫn còn trong danh sách, app báo lỗi để người dùng thử lại.
  4. Chỉ chủ hiện tại của robot mới xóa được chat của robot đó.
- **Lưu ý khi làm:**
  - Dùng API xóa chat ở mục 6. Chat đã bị xóa sẵn bên Xiaozhi thì coi là thành công.
  - Không để lượt đồng bộ đang chạy ghi lại cuộc chat vừa xóa.
  - Chỉ xóa cuộc chat, **không xóa trí nhớ**, vì không biết mục trí nhớ nào đến từ cuộc chat nào. Robot có thể vẫn nhớ điều đã nói; hộp thoại xác nhận phải ghi điều này.
- **Phụ thuộc:** phần gọi API xóa chat của mục 6.

## Điều kiện chung

Mục 1 đến 3 cần chọn dịch vụ gửi email và tên miền gửi. Thông tin đăng nhập dịch vụ phải nằm trong biến môi trường.
