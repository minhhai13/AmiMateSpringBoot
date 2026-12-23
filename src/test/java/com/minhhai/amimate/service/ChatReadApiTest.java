package com.minhhai.amimate.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ChatReadApiTest extends DeviceApiTestBase {
    private long owner;

    @BeforeEach
    void setUp() throws Exception {
        owner = createUser("a@example.com");
        createDevice();
        claim(owner, PIN).andExpect(status().isOk());
    }

    /** Chat 1..n đã tải đủ. */
    private void chats(int n) {
        jdbc.update("""
                insert into chat_session(device_id, xiaozhi_chat_id, title, remote_created_at, message_count, downloaded)
                select d.id, g, 'Chat ' || g, timestamptz '2026-10-25T08:12:56Z', 2, true
                from device d, generate_series(1, ?) g where d.agent_id = ?""", n, AGENT);
    }

    /** Tin 1..n; số lẻ của người dùng, số chẵn của robot. */
    private void messages(long chatId, int n) {
        jdbc.update("""
                insert into chat_message(session_id, xiaozhi_message_id, role, content, created_at)
                select s.id, g, case when g % 2 = 1 then 'USER' else 'ASSISTANT' end, 'Tin ' || g,
                       timestamptz '2026-10-25T08:12:50Z'
                from chat_session s, generate_series(1, ?) g where s.xiaozhi_chat_id = ?""", n, chatId);
    }

    private ResultActions read(long userId, String path) throws Exception {
        return mvc.perform(get("/api/v1/devices/" + path).header("Authorization", bearer(userId)));
    }

    @Test
    void lists_30_newest_chats_and_has_more() throws Exception {
        read(owner, AGENT + "/chats").andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0)).andExpect(jsonPath("$.hasMore").value(false));
        chats(30);
        read(owner, AGENT + "/chats").andExpect(jsonPath("$.items.length()").value(30))
                .andExpect(jsonPath("$.hasMore").value(false));
        jdbc.update("""
                insert into chat_session(device_id, xiaozhi_chat_id, remote_created_at)
                select id, 31, now() from device""");
        read(owner, AGENT + "/chats")
                .andExpect(jsonPath("$.items.length()").value(30))
                .andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.items[0].chatId").value(31))
                .andExpect(jsonPath("$.items[0].title").isEmpty())
                .andExpect(jsonPath("$.items[0].messageCount").isEmpty())
                .andExpect(jsonPath("$.items[1].chatId").value(30))
                .andExpect(jsonPath("$.items[1].title").value("Chat 30"))
                .andExpect(jsonPath("$.items[1].occurredAt").value("2026-10-25T08:12:56Z"))
                .andExpect(jsonPath("$.items[1].messageCount").value(2))
                .andExpect(jsonPath("$.items[1].length()").value(4));
    }

    @Test
    void before_returns_older_chats_without_overlap() throws Exception {
        chats(31);
        read(owner, AGENT + "/chats?before=2")
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].chatId").value(1))
                .andExpect(jsonPath("$.hasMore").value(false));
        read(owner, AGENT + "/chats?before=31&size=10")
                .andExpect(jsonPath("$.items[0].chatId").value(30))
                .andExpect(jsonPath("$.items[9].chatId").value(21))
                .andExpect(jsonPath("$.hasMore").value(true));
    }

    @Test
    void messages_newest_first_with_before() throws Exception {
        chats(2);
        messages(1, 120);
        messages(2, 3);
        String path = AGENT + "/chats/1/messages";
        read(owner, path).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(50))
                .andExpect(jsonPath("$.items[0].messageId").value(120))
                .andExpect(jsonPath("$.items[49].messageId").value(71))
                .andExpect(jsonPath("$.hasMore").value(true));
        read(owner, path + "?before=71").andExpect(jsonPath("$.items.length()").value(50))
                .andExpect(jsonPath("$.items[0].messageId").value(70)).andExpect(jsonPath("$.hasMore").value(true));
        read(owner, path + "?before=21").andExpect(jsonPath("$.items.length()").value(20))
                .andExpect(jsonPath("$.items[19].messageId").value(1)).andExpect(jsonPath("$.hasMore").value(false));
    }

    @Test
    void size_0_or_101_returns_400() throws Exception {
        chats(1);
        for (String path : new String[]{"/chats", "/chats/1/messages"}) {
            for (String query : new String[]{"size=0", "size=101", "size=x", "before=x"}) {
                read(owner, AGENT + path + "?" + query).andExpect(status().isBadRequest());
            }
            read(owner, AGENT + path + "?size=100").andExpect(status().isOk());
        }
    }

    @Test
    void other_user_unclaimed_device_and_chat_of_other_device_return_404() throws Exception {
        long other = createUser("b@example.com");
        chats(1);
        jdbc.update("insert into device(agent_id, name, pin_hash, owner_id, created_at) values (5, 'B', 'x', ?, now())", other);
        jdbc.update("insert into device(agent_id, name, pin_hash, created_at) values (6, 'C', 'x', now())");

        read(other, AGENT + "/chats").andExpect(status().isNotFound());
        read(other, AGENT + "/chats/1/messages").andExpect(status().isNotFound());
        read(other, "5/chats").andExpect(status().isOk());
        read(other, "5/chats/1/messages").andExpect(status().isNotFound());   // chat 1 thuộc robot khác
        read(owner, "6/chats").andExpect(status().isNotFound());
        read(owner, "999/chats").andExpect(status().isNotFound());
        read(owner, AGENT + "/chats/999/messages").andExpect(status().isNotFound());
    }

    @Test
    void former_owner_gets_404_after_unclaim() throws Exception {
        chats(1);
        messages(1, 2);
        unclaim(owner, PASSWORD).andExpect(status().isNoContent());
        read(owner, AGENT + "/chats").andExpect(status().isNotFound());
        read(owner, AGENT + "/chats/1/messages").andExpect(status().isNotFound());
    }

    @Test
    void anonymous_gets_401() throws Exception {
        mvc.perform(get("/api/v1/devices/{id}/chats", AGENT)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/devices/{id}/chats/1/messages", AGENT)).andExpect(status().isUnauthorized());
    }

    @Test
    void role_values_are_USER_and_ASSISTANT() throws Exception {
        chats(1);
        messages(1, 2);
        read(owner, AGENT + "/chats/1/messages")
                .andExpect(jsonPath("$.items[0].role").value("ASSISTANT"))
                .andExpect(jsonPath("$.items[1].role").value("USER"))
                .andExpect(jsonPath("$.items[1].content").value("Tin 1"))
                .andExpect(jsonPath("$.items[1].createdAt").value("2026-10-25T08:12:50Z"))
                .andExpect(jsonPath("$.items[1].length()").value(4));
    }
}
