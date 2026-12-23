package com.minhhai.amimate.mail;

public interface Mailer {
    /** text là bản chữ thường, html là bản đẹp của cùng nội dung. */
    record Mail(String subject, String text, String html) {}

    boolean isConfigured();

    /** Trả về ngay và không ném lỗi: thư được gửi sau, có thể không tới. Chỉ gọi khi dữ liệu liên quan đã được lưu. */
    void send(String to, Mail mail);
}
