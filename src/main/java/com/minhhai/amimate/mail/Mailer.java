package com.minhhai.amimate.mail;

public interface Mailer {
    /** text là bản chữ thường, html là bản đẹp của cùng nội dung. */
    record Mail(String subject, String text, String html) {}

    /** Số thư còn được gửi trong 24 giờ; bằng 0 nếu chưa cấu hình. */
    int remaining();

    /** Trả về ngay và không ném lỗi: thư được gửi sau, có thể không tới. Chỉ gọi khi dữ liệu liên quan đã được lưu. */
    void send(String to, Mail mail);

    /** Như send, nhưng gửi về hộp thư của dự án. */
    void sendToTeam(Mail mail);
}
