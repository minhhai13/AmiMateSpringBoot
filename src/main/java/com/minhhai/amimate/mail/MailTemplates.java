package com.minhhai.amimate.mail;

import com.minhhai.amimate.mail.Mailer.Mail;
import org.springframework.web.util.HtmlUtils;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Mọi mẫu email. Thư gửi người dùng không chứa nội dung nhập từ ngoài, nên không cần chống chèn HTML;
 * riêng messageReport có lời của robot nên phải chống.
 * Không có ảnh hay đường link, để người dùng không quen bấm link trong thư.
 */
public final class MailTemplates {
    private static final String CODE_NOTE = "Mã có hiệu lực trong 10 phút. Không đưa mã này cho bất kỳ ai, "
            + "kể cả người tự nhận là nhân viên AmiMate.";
    private static final String IGNORE = "Nếu bạn không yêu cầu, hãy bỏ qua email này.";
    private static final String NOT_YOU = "Nếu không phải bạn, hãy mở app AmiMate và chọn “Quên mật khẩu” "
            + "để đặt lại mật khẩu ngay.";
    private static final DateTimeFormatter VIETNAM_TIME = DateTimeFormatter.ofPattern("HH:mm 'ngày' dd/MM/yyyy")
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    private MailTemplates() {}

    public static Mail registerCode(String code) {
        return mail("Mã xác minh AmiMate", "Xác minh email của bạn",
                "Nhập mã dưới đây trong app để tạo tài khoản AmiMate:", code, CODE_NOTE, IGNORE);
    }

    public static Mail alreadyRegistered() {
        return mail("Email này đã có tài khoản AmiMate", "Bạn đã có tài khoản",
                "Có người vừa dùng email này để đăng ký AmiMate, nhưng email đã có tài khoản.", null,
                "Hãy đăng nhập trong app. Nếu không nhớ mật khẩu, chọn “Quên mật khẩu” ở màn hình đăng nhập.", IGNORE);
    }

    public static Mail resetCode(String code) {
        return mail("Mã đặt lại mật khẩu AmiMate", "Đặt lại mật khẩu",
                "Nhập mã dưới đây trong app để đặt mật khẩu mới:", code, CODE_NOTE,
                IGNORE + " Mật khẩu của bạn chưa bị thay đổi.");
    }

    public static Mail passwordReset() {
        return passwordChanged("Mọi thiết bị đang đăng nhập đã được đăng xuất.");
    }

    public static Mail passwordChanged() {
        return passwordChanged("Các thiết bị khác đã được đăng xuất.");
    }

    private static Mail passwordChanged(String devices) {
        return mail("Mật khẩu AmiMate đã được đổi", "Mật khẩu đã được đổi",
                "Mật khẩu tài khoản AmiMate của bạn vừa được đổi. " + devices, null, NOT_YOU);
    }

    public static Mail passwordLocked() {
        return mail("Cảnh báo: nhập sai mật khẩu AmiMate nhiều lần", "Nhập sai mật khẩu nhiều lần",
                "Có người đã nhập sai mật khẩu 3 lần khi thực hiện một thao tác quan trọng trên tài khoản của bạn, "
                        + "ví dụ gỡ robot.", null,
                "Để an toàn, các thao tác này bị khóa trong 24 giờ. Bạn vẫn đăng nhập và xem trò chuyện bình thường.",
                NOT_YOU);
    }

    public static Mail accountDeleted() {
        return mail("Tài khoản AmiMate đã được xóa", "Tài khoản đã được xóa",
                "Tài khoản AmiMate dùng email này, cùng các cuộc trò chuyện và trí nhớ của robot, đã được xóa theo yêu cầu.",
                null, "Robot vẫn có thể được liên kết lại bằng mã PIN trên hộp.",
                "Nếu không phải bạn yêu cầu, hãy đổi mật khẩu email này, vì có thể người khác đã biết mật khẩu của bạn.");
    }

    /** Gửi cho nhóm. Chỉ có các mã để tra cứu, không có email của người báo cáo. */
    public static Mail messageReport(String reason, long agentId, long chatId, long messageId, Instant at, String content) {
        String text = """
                Lý do: %s
                Robot: %d
                Đoạn chat: %d
                Tin nhắn: %d
                Robot nói lúc: %s (giờ Việt Nam)

                Robot đã nói:
                %s
                """.formatted(reason, agentId, chatId, messageId, VIETNAM_TIME.format(at), content);
        return new Mail("Báo cáo nội dung AmiMate: " + reason, text,
                "<!DOCTYPE html><html lang=\"vi\"><body><p style=\"white-space:pre-wrap;font-family:Arial,sans-serif\">"
                        + HtmlUtils.htmlEscape(text, "UTF-8") + "</p></body></html>");
    }

    private static Mail mail(String subject, String title, String intro, String code, String... notes) {
        var text = new StringBuilder("Chào bạn,\n\n").append(intro).append("\n\n");
        var html = new StringBuilder();
        if (code != null) {
            text.append(code).append("\n\n");
            html.append("""
                    <p style="margin:24px 0;padding:18px 0;background:#eef5fc;border-radius:12px;text-align:center;\
                    font-size:34px;font-weight:700;letter-spacing:8px;color:#12324f">%s</p>
                    """.formatted(code));
        }
        for (String note : notes) {
            text.append(note).append("\n\n");
            html.append("<p style=\"margin:0 0 14px;color:#4a5a68\">").append(note).append("</p>\n");
        }
        text.append("AmiMate\nEmail này được gửi tự động, vui lòng không trả lời.\n");
        return new Mail(subject, text.toString(), """
                <!DOCTYPE html>
                <html lang="vi"><head><meta charset="utf-8">
                <meta name="viewport" content="width=device-width,initial-scale=1">
                <meta name="color-scheme" content="light"><title>%s</title></head>
                <body style="margin:0;padding:0;background:#f3f8fd">
                <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="background:#f3f8fd">
                <tr><td align="center" style="padding:24px 12px">
                <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="max-width:480px;\
                background:#ffffff;border-radius:16px;font-family:Arial,Helvetica,sans-serif;font-size:16px;line-height:1.5">
                <tr><td style="padding:28px 24px">
                <p style="margin:0 0 20px;font-size:18px;font-weight:700;color:#1677d2">AmiMate</p>
                <h1 style="margin:0 0 14px;font-size:22px;color:#12324f">%s</h1>
                <p style="margin:0 0 14px;color:#4a5a68">%s</p>
                %s<p style="margin:22px 0 0;padding-top:16px;border-top:1px solid #e3ebf2;font-size:13px;color:#6b7a87">\
                Email này được gửi tự động, vui lòng không trả lời.</p>
                </td></tr></table>
                </td></tr></table>
                </body></html>
                """.formatted(subject, title, intro, html));
    }
}
