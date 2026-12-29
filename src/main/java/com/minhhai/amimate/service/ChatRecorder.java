package com.minhhai.amimate.service;

import com.minhhai.amimate.entity.MessageRole;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.Locale;
import java.util.UUID;

/** Lưu từng câu máy chủ robot gửi đến. Không ghi nội dung chat ra log. */
@Service
public class ChatRecorder {
    private static final int USER = 1;
    private static final int ROBOT = 2;
    private static final int MAX_TITLE = 60;

    private record Robot(long id, boolean hasOwner) {}

    private record Session(long id, long deviceId, String title, long lastReportMs) {}

    private record Message(long id, String role, String content) {}

    private final JdbcTemplate jdbc;
    private final Clock clock;

    ChatRecorder(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Máy chủ robot gửi lại câu cũ khi mạng chậm, nên câu trùng chỉ được lưu một lần. Robot chưa có chủ thì không
     * lưu, để chủ sau không đọc được chuyện của người trước.
     *
     * @return false nếu MAC chưa đăng ký
     */
    @Transactional
    public boolean record(String mac, UUID sessionKey, int chatType, String content, long reportMs) {
        // Các chỗ xóa chat, gỡ robot, xóa tài khoản đều khóa dòng này "for update", nên không chạy xen kẽ với hàm này.
        Robot robot = jdbc.query("select id, owner_id is not null from device where mac = ? for share",
                (rs, i) -> new Robot(rs.getLong(1), rs.getBoolean(2)), mac.toLowerCase(Locale.ROOT))
                .stream().findFirst().orElse(null);
        if (robot == null) return false;
        String text = clean(content);
        if (!robot.hasOwner() || (chatType != USER && chatType != ROBOT) || text.isEmpty() || isErased(sessionKey)) {
            return true;
        }

        Timestamp now = Timestamp.from(clock.instant());
        jdbc.update("""
                insert into chat_session(device_id, session_key, started_at) values (?, ?, ?)
                on conflict (session_key) do nothing""", robot.id(), sessionKey, now);
        Session session = jdbc.queryForObject("""
                        select id, device_id, title, last_report_ms from chat_session where session_key = ? for update""",
                (rs, i) -> new Session(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getLong(4)), sessionKey);
        if (session.deviceId() != robot.id()) return true;

        Message last = jdbc.query("select id, role, content from chat_message where session_id = ? order by id desc limit 1",
                (rs, i) -> new Message(rs.getLong(1), rs.getString(2), rs.getString(3)), session.id())
                .stream().findFirst().orElse(null);
        String role = (chatType == USER ? MessageRole.USER : MessageRole.ASSISTANT).name();
        boolean sameSpeaker = last != null && last.role().equals(role);
        if (sameSpeaker && session.lastReportMs() == reportMs && last.content().endsWith(text)) return true;

        boolean append = sameSpeaker && chatType == ROBOT;
        if (append) {
            jdbc.update("update chat_message set content = content || ' ' || ? where id = ?", text, last.id());
        } else {
            jdbc.update("insert into chat_message(session_id, role, content, created_at) values (?, ?, ?, ?)",
                    session.id(), role, text, now);
        }
        String title = session.title() == null && chatType == USER ? shorten(text) : session.title();
        jdbc.update("update chat_session set last_report_ms = ?, message_count = message_count + ?, title = ? where id = ?",
                reportMs, append ? 0 : 1, title, session.id());
        return true;
    }

    /** Thay tên tạm bằng câu tóm tắt. Chat không được lưu hoặc đã bị xóa thì bỏ qua. */
    @Transactional
    public void rename(UUID sessionKey, String title) {
        String clean = shorten(clean(title));
        if (clean.isEmpty()) return;
        jdbc.update("update chat_session set title = ? where session_key = ?", clean, sessionKey);
    }

    private boolean isErased(UUID sessionKey) {
        return jdbc.queryForObject("select exists(select 1 from erased_session where session_key = ?)",
                Boolean.class, sessionKey);
    }

    /** PostgreSQL không nhận ký tự NUL trong text. */
    private static String clean(String text) {
        return text == null ? "" : text.replace("\u0000", "").strip();
    }

    /** Một dòng, cắt ở ranh giới từ. */
    static String shorten(String text) {
        String line = text.replaceAll("\\s+", " ");
        if (line.codePointCount(0, line.length()) <= MAX_TITLE) return line;
        String cut = line.substring(0, line.offsetByCodePoints(0, MAX_TITLE - 1));
        int space = cut.lastIndexOf(' ');
        return (space > 0 ? cut.substring(0, space) : cut) + "…";
    }
}
