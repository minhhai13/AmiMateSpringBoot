package com.minhhai.amimate.service;

import com.minhhai.amimate.entity.MessageRole;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Mọi thao tác ghi chat. Mỗi hàm là một transaction và không gọi mạng. */
@Service
public class ChatStore {
    public record PendingChat(long sessionId, long xiaozhiChatId, Integer remoteMsgCount) {}

    public record ChangedChat(long sessionId, long xiaozhiChatId, int oldCount, int newCount) {}

    public record SaveListResult(int newChats, List<ChangedChat> changedChats) {}

    private record Known(long sessionId, String title, Integer remoteMsgCount) {}

    private static final RowMapper<PendingChat> PENDING = (rs, i) ->
            new PendingChat(rs.getLong(1), rs.getLong(2), rs.getObject(3, Integer.class));

    private final JdbcTemplate jdbc;

    public ChatStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Set<Long> existingChatIds(long deviceId, Collection<Long> chatIds) {
        return new HashSet<>(jdbc.queryForList(
                "select xiaozhi_chat_id from chat_session where device_id = ? and xiaozhi_chat_id = any(?)",
                Long.class, deviceId, chatIds.stream().mapToLong(Long::longValue).toArray()));
    }

    /** Ghi cả danh sách hoặc không ghi gì, để "chat đã có thì mọi chat cũ hơn cũng đã có" luôn đúng. */
    @Transactional
    public SaveListResult saveList(long deviceId, List<XiaozhiClient.Chat> chats) {
        Map<Long, Known> known = known(deviceId, chats);
        List<Object[]> inserts = new ArrayList<>();
        List<Object[]> titles = new ArrayList<>();
        List<Object[]> firstCounts = new ArrayList<>();
        List<Object[]> newCounts = new ArrayList<>();
        List<ChangedChat> changed = new ArrayList<>();

        for (var chat : chats) {
            String title = cleanTitle(chat.title());
            Integer count = chat.msgCount();
            Known old = known.get(chat.id());
            if (old == null) {
                inserts.add(new Object[]{deviceId, chat.id(), title, utc(chat.createdAt()), count});
                continue;
            }
            if (title != null && !title.equals(old.title())) {
                titles.add(new Object[]{title, old.sessionId()});
            }
            if (count == null || count.equals(old.remoteMsgCount())) {
                continue;
            }
            if (old.remoteMsgCount() == null) {
                firstCounts.add(new Object[]{count, old.sessionId()});
            } else {
                newCounts.add(new Object[]{count, old.sessionId()});
                changed.add(new ChangedChat(old.sessionId(), chat.id(), old.remoteMsgCount(), count));
            }
        }

        // Không cộng kết quả của batchUpdate: với reWriteBatchedInserts=true, driver trả -2 cho mỗi dòng.
        jdbc.batchUpdate("""
                insert into chat_session(device_id, xiaozhi_chat_id, title, remote_created_at, remote_msg_count, downloaded)
                values (?, ?, ?, ?, ?, false) on conflict do nothing""", inserts);
        jdbc.batchUpdate("update chat_session set title = ? where id = ?", titles);
        jdbc.batchUpdate("update chat_session set remote_msg_count = ? where id = ?", firstCounts);
        jdbc.batchUpdate("update chat_session set remote_msg_count = ?, downloaded = false where id = ?", newCounts);
        return new SaveListResult(inserts.size(), List.copyOf(changed));
    }

    /** Chat chưa tải đủ, mới nhất trước. */
    @Transactional(readOnly = true)
    public List<PendingChat> pending(long deviceId) {
        return jdbc.query("""
                        select id, xiaozhi_chat_id, remote_msg_count from chat_session
                        where device_id = ? and not downloaded order by xiaozhi_chat_id desc""",
                PENDING, deviceId);
    }

    /** Rỗng nếu chat đã tải đủ. */
    @Transactional(readOnly = true)
    public Optional<PendingChat> pendingChat(long sessionId) {
        return jdbc.query("""
                        select id, xiaozhi_chat_id, remote_msg_count from chat_session
                        where id = ? and not downloaded""", PENDING, sessionId).stream().findFirst();
    }

    /**
     * Ghi trọn vẹn nội dung một chat hoặc không ghi gì; tin đã có thì giữ nguyên.
     *
     * @return false nếu số tin Xiaozhi báo đã đổi trong lúc tải, chat sẽ được tải lại lần sau
     */
    @Transactional
    public boolean saveContent(PendingChat chat, List<XiaozhiClient.Message> messages) {
        jdbc.batchUpdate("""
                insert into chat_message(session_id, xiaozhi_message_id, role, content, created_at)
                values (?, ?, ?, ?, ?) on conflict do nothing""", messages.stream()
                .map(m -> new Object[]{chat.sessionId(), m.id(), role(m.role()), withoutNul(m.content()), utc(m.createdAt())})
                .toList());
        return jdbc.queryForObject("""
                        update chat_session
                           set message_count = (select count(*) from chat_message where session_id = ?),
                               downloaded = (remote_msg_count is not distinct from cast(? as int))
                         where id = ?
                        returning downloaded""",
                Boolean.class, chat.sessionId(), chat.remoteMsgCount(), chat.sessionId());
    }

    /**
     * Xóa mọi chat của robot. Gọi trong transaction của người gọi. Khóa các chat trước, để một chat đang được
     * tải dở không ghi thêm tin vào giữa chừng.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteHistory(long deviceId) {
        jdbc.queryForList("select id from chat_session where device_id = ? order by id for update", Long.class, deviceId);
        jdbc.update("delete from chat_message where session_id in (select id from chat_session where device_id = ?)", deviceId);
        jdbc.update("delete from chat_session where device_id = ?", deviceId);
    }

    @Transactional
    public void deleteChat(long deviceId, long chatId) {
        jdbc.queryForList("select id from chat_session where device_id = ? and xiaozhi_chat_id = ? for update",
                Long.class, deviceId, chatId).forEach(sessionId -> {
            jdbc.update("delete from chat_message where session_id = ?", sessionId);
            jdbc.update("delete from chat_session where id = ?", sessionId);
        });
    }

    private Map<Long, Known> known(long deviceId, List<XiaozhiClient.Chat> chats) {
        Map<Long, Known> known = new HashMap<>();
        jdbc.query("""
                        select id, xiaozhi_chat_id, title, remote_msg_count from chat_session
                        where device_id = ? and xiaozhi_chat_id = any(?)""",
                rs -> {
                    known.put(rs.getLong(2), new Known(rs.getLong(1), rs.getString(3), rs.getObject(4, Integer.class)));
                },
                deviceId, chats.stream().mapToLong(XiaozhiClient.Chat::id).toArray());
        return known;
    }

    private static String role(String role) {
        return MessageRole.valueOf(role.toUpperCase(Locale.ROOT)).name();
    }

    private static String cleanTitle(String title) {
        if (title == null) return null;
        String clean = withoutNul(title);
        return clean.isBlank() ? null : clean;
    }

    /** PostgreSQL không nhận ký tự NUL trong text. */
    private static String withoutNul(String text) {
        return text.replace("\u0000", "");
    }

    private static OffsetDateTime utc(Instant at) {
        return at.atOffset(ZoneOffset.UTC);
    }
}
