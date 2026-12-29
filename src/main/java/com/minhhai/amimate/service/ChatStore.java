package com.minhhai.amimate.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Xóa chat vĩnh viễn. Người gọi phải mở transaction và khóa dòng robot trước: nhờ vậy câu robot đang gửi hoặc đã
 * ghi xong và bị xóa theo, hoặc phải chờ rồi thấy dấu "đã xóa" (xem {@link ChatRecorder}).
 */
@Service
public class ChatStore {
    /** Dài hơn mọi cuộc trò chuyện và mọi lần gửi lại. */
    private static final Duration KEEP_MARKS = Duration.ofDays(2);

    private final JdbcTemplate jdbc;
    private final Clock clock;

    ChatStore(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteHistory(long deviceId) {
        delete("device_id = ?", deviceId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteChat(long sessionId) {
        delete("id = ?", sessionId);
    }

    private void delete(String which, long id) {
        Instant now = clock.instant();
        jdbc.update("delete from erased_session where erased_at < ?", Timestamp.from(now.minus(KEEP_MARKS)));
        jdbc.update("insert into erased_session(session_key, erased_at) select session_key, ? from chat_session where "
                + which + " on conflict do nothing", Timestamp.from(now), id);
        jdbc.update("delete from chat_message where session_id in (select id from chat_session where " + which + ")", id);
        jdbc.update("delete from chat_session where " + which, id);
    }
}
