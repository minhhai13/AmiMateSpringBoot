# Các tính năng khi tự chủ Backend

> **29/12/2026:** phần Xiaozhi trong tài liệu này không còn đúng. AmiMate giờ dùng máy chủ robot riêng, xem [ROBOT_SERVER_PLAN.md](ROBOT_SERVER_PLAN.md).

Các việc chỉ làm khi AmiMate **tự xử lý hội thoại, không còn phụ thuộc Xiaozhi**, trước khi bán thương mại. Chưa triển khai mục nào.

## 1. Tự xử lý LLM ở Backend

- **Hiện tại:** Xiaozhi giao tiếp với robot, xử lý AI và giữ lịch sử gốc. Backend chỉ sao chép lịch sử về.
- **Mục tiêu:** Backend trực tiếp xử lý hội thoại và là nơi giữ lịch sử gốc.
- **Hệ quả cần thiết kế lại:**
  - Robot kết nối trực tiếp với Backend nên cần xác thực robot.
  - Không còn cần đồng bộ từ Xiaozhi và token thay mỗi 7 ngày.
  - Cấu hình server và chi phí phải tính lại.

## 2. Unclaim kèm xóa lịch sử chat

Đã chuyển sang mục 6 của [nangcapduan.md](nangcapduan.md), vì Xiaozhi có API xóa chat và trí nhớ nên không cần chờ tự chủ Backend.

## 3. Trước khi bán thương mại

Hoàn thành các mục trong [nangcapduan.md](nangcapduan.md) và nhờ người có chuyên môn rà soát quy định về dữ liệu cá nhân.
