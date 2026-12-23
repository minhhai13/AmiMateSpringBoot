package com.minhhai.amimate.service;

import com.minhhai.amimate.integration.xiaozhi.XiaozhiClient.Chat;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiClient.Message;
import com.minhhai.amimate.service.ChatStore.PendingChat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ChatStoreTest extends DeviceApiTestBase {
    private static final Instant AT = Instant.parse("2026-10-25T08:12:56Z");

    @Autowired private ChatStore store;
    private long deviceId;

    @BeforeEach
    void setUp() {
        createDevice();
        deviceId = (Long) device().get("id");
    }

    private static Chat chat(long id, String title, Integer count) {
        return new Chat(id, title, count, AT);
    }

    private static Message message(long id, String content) {
        return new Message(id, id % 2 == 0 ? "assistant" : "user", content, AT);
    }

    private Map<String, Object> row(long chatId) {
        return jdbc.queryForMap("select * from chat_session where xiaozhi_chat_id = ?", chatId);
    }

    private int messages() {
        return jdbc.queryForObject("select count(*) from chat_message", Integer.class);
    }

    /** Ghi một chat rồi trả về bản đang chờ tải của nó. */
    private PendingChat pendingChat(Integer count) {
        store.saveList(deviceId, List.of(chat(7, "t", count)));
        return store.pending(deviceId).getFirst();
    }

    @Test
    void save_list_inserts_new_and_counts_them() {
        var first = store.saveList(deviceId, List.of(chat(3, "ba", 5), chat(1, null, null)));
        assertEquals(2, first.newChats());
        assertEquals(List.of(), first.changedChats());

        var second = store.saveList(deviceId, List.of(chat(4, "bốn\u0000", 2), chat(3, "ba", 5)));
        assertEquals(1, second.newChats());
        assertEquals("bốn", row(4).get("title"));
        assertEquals(false, row(3).get("downloaded"));
        assertNull(row(3).get("message_count"));
        assertEquals(AT, ((java.sql.Timestamp) row(3).get("remote_created_at")).toInstant());

        assertEquals(Set.of(1L, 4L), store.existingChatIds(deviceId, List.of(1L, 2L, 4L)));
        assertEquals(Set.of(), store.existingChatIds(deviceId + 1, List.of(1L)));
        assertEquals(List.of(4L, 3L, 1L), store.pending(deviceId).stream().map(PendingChat::xiaozhiChatId).toList());
        assertEquals(0, store.saveList(deviceId, List.of()).newChats());
    }

    @Test
    void null_title_does_not_overwrite_existing_title() {
        store.saveList(deviceId, List.of(chat(1, "cũ", 5)));
        store.saveList(deviceId, List.of(chat(1, null, 5)));
        store.saveList(deviceId, List.of(chat(1, " ", 5)));
        store.saveList(deviceId, List.of(chat(1, "\u0000", 5)));
        assertEquals("cũ", row(1).get("title"));
        store.saveList(deviceId, List.of(chat(1, "mới", 5)));
        assertEquals("mới", row(1).get("title"));
    }

    @Test
    void changed_msg_count_marks_chat_not_downloaded_and_keeps_messages() {
        var pending = pendingChat(5);
        assertTrue(store.saveContent(pending, List.of(message(1, "a"), message(2, "b"))));
        assertEquals(List.of(), store.pending(deviceId));

        var result = store.saveList(deviceId, List.of(chat(7, "t", 8)));

        assertEquals(List.of(new ChatStore.ChangedChat(pending.sessionId(), 7, 5, 8)), result.changedChats());
        assertEquals(0, result.newChats());
        assertEquals(List.of(new PendingChat(pending.sessionId(), 7, 8)), store.pending(deviceId));
        assertEquals(2, messages());
        assertEquals(2, row(7).get("message_count"));
    }

    @Test
    void missing_msg_count_does_not_trigger_reload() {
        store.saveContent(pendingChat(5), List.of(message(1, "a")));
        assertEquals(List.of(), store.saveList(deviceId, List.of(chat(7, "t", null))).changedChats());
        assertEquals(5, row(7).get("remote_msg_count"));
        assertEquals(true, row(7).get("downloaded"));

        store.saveList(deviceId, List.of(chat(8, "t", null)));
        store.saveContent(store.pending(deviceId).getFirst(), List.of(message(1, "a")));
        assertEquals(List.of(), store.saveList(deviceId, List.of(chat(8, "t", 6))).changedChats());
        assertEquals(6, row(8).get("remote_msg_count"));
        assertEquals(true, row(8).get("downloaded"));
    }

    @Test
    void save_content_is_all_or_nothing() {
        var pending = pendingChat(5);
        var beyondPostgres = new Message(3, "user", "c", Instant.parse("+300000-01-01T00:00:00Z"));
        assertThrows(RuntimeException.class, () ->
                store.saveContent(pending, List.of(message(1, "a"), message(2, "b"), beyondPostgres)));
        assertEquals(0, messages());
        assertEquals(false, row(7).get("downloaded"));
        assertNull(row(7).get("message_count"));
    }

    @Test
    void save_content_twice_creates_no_duplicates() {
        var pending = pendingChat(5);
        store.saveContent(pending, List.of(message(1, "a"), message(2, "b")));
        assertTrue(store.saveContent(pending, List.of(message(1, "a"), message(2, "b"), message(3, "c"))));
        assertEquals(3, messages());
        assertEquals(3, row(7).get("message_count"));
    }

    @Test
    void count_changed_while_loading_keeps_chat_pending() {
        var pending = pendingChat(5);
        store.saveList(deviceId, List.of(chat(7, "t", 6)));
        assertFalse(store.saveContent(pending, List.of(message(1, "a"))));
        assertEquals(1, messages());
        assertEquals(1, row(7).get("message_count"));
        assertTrue(store.saveContent(store.pending(deviceId).getFirst(), List.of(message(1, "a"))));
    }

    @Test
    void stores_emoji_and_200000_characters_and_strips_nul() {
        String big = "ằ".repeat(200_000);
        store.saveContent(pendingChat(3), List.of(
                message(1, "A\u0000B😀"), message(2, big), message(3, ""), message(4, "hỏng \uD83D rồi")));
        var saved = jdbc.queryForList("select content from chat_message order by xiaozhi_message_id", String.class);
        assertEquals("AB😀", saved.get(0));
        assertEquals(big, saved.get(1));
        assertEquals("", saved.get(2));
        assertTrue(saved.get(3).startsWith("hỏng ") && saved.get(3).endsWith(" rồi"));
    }

    @Test
    void message_count_equals_rows_in_db() {
        var pending = pendingChat(5);
        store.saveContent(pending, List.of(message(1, "a"), message(2, "b")));
        // Tin 1 đã bị xóa trên Xiaozhi: ta vẫn giữ, nên số tin là 3 chứ không phải 2.
        store.saveContent(pending, List.of(message(2, "b"), message(3, "c")));
        assertEquals(3, row(7).get("message_count"));
        assertEquals(3, messages());
    }
}
