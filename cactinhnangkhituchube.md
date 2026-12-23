# Các tính năng khi tự chủ Backend

Các việc chỉ làm khi AmiMate **tự xử lý hội thoại, không còn phụ thuộc Xiaozhi**, trước khi bán thương mại. Chưa triển khai mục nào.

## 1. Tự xử lý LLM ở Backend

- **Hiện tại:** Xiaozhi giao tiếp với robot, xử lý AI và giữ lịch sử gốc. Backend chỉ sao chép lịch sử về.
- **Mục tiêu:** Backend trực tiếp xử lý hội thoại và là nơi giữ lịch sử gốc.
- **Hệ quả cần thiết kế lại:**
  - Robot kết nối trực tiếp với Backend nên cần xác thực robot.
  - Không còn cần đồng bộ từ Xiaozhi và token thay mỗi 7 ngày.
  - Cấu hình server và chi phí phải tính lại.

## 2. Unclaim kèm xóa lịch sử chat

- **Hiện tại:** unclaim (sắp làm) sẽ giữ nguyên lịch sử, nên người claim sau vẫn xem được chat cũ. Product Owner đã chấp nhận điều này khi dùng trong nhà.
- **Mục tiêu:** chủ robot nhập mật khẩu để unclaim, toàn bộ lịch sử chat của robot bị xóa, chủ mới không xem được chat cũ.
- **Vì sao chưa làm:** lịch sử gốc nằm ở Xiaozhi. Nếu chỉ xóa trong database của ta, lần đồng bộ sau sẽ tải lại.
- **Lưu ý khi làm:**
  - Xóa lịch sử và gỡ chủ phải thành công hoặc thất bại cùng nhau.
  - Cảnh báo rõ là không thể khôi phục.
  - Xóa cả trí nhớ của robot. Dữ liệu thật cho thấy robot hiện có thể tìm và đọc lại chat cũ qua công cụ `search_chat` và `read_chat` của Xiaozhi.
- phụ thuộc: mục 1.

## 3. Trước khi bán thương mại

Hoàn thành các mục trong [nangcapduan.md](nangcapduan.md) và nhờ người có chuyên môn rà soát quy định về dữ liệu cá nhân của trẻ em.
