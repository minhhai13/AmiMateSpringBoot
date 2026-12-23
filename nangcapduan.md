# Nâng cấp dự án

Các chức năng đã được Product Owner chốt là **làm sau**. Chưa triển khai mục nào.

## ## 1. Xác minh email khi đăng ký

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

- **Hiện tại:** không có. Phụ huynh chỉ hủy liên kết được robot; tài khoản và lịch sử chat vẫn còn.
- **Mục tiêu:** phụ huynh tự xóa tài khoản ngay trong app, phải nhập lại mật khẩu.
- **Khi nào cần:** trước khi đưa app lên App Store hoặc Google Play, vì cả hai yêu cầu app cho đăng ký thì cũng phải cho xóa tài khoản.
- **Lưu ý khi làm:** trong cùng một transaction, hủy liên kết mọi robot rồi xóa tài khoản. JWT cũ phải hết hiệu lực. Màn hình xác nhận phải nói rõ dữ liệu nào bị xóa.
- **Cần quyết định:** xóa luôn lịch sử chat của bé, hay giữ lại theo robot.
- **Phụ thuộc:** không phụ thuộc mục nào.

## Điều kiện chung

Mục 1 đến 3 cần chọn dịch vụ gửi email và tên miền gửi. Thông tin đăng nhập dịch vụ phải nằm trong biến môi trường.
