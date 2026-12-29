package com.minhhai.amimate.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** API máy chủ robot gọi. */
class RobotInternalApiTest extends EraseApiTestBase {
    @Autowired private TransactionTemplate tx;
    private final UUID session = UUID.randomUUID();

    private ResultActions call(String path, String json, String authorization) throws Exception {
        var request = post("/internal/robot/" + path).contentType(MediaType.APPLICATION_JSON).content(json);
        if (authorization != null) request.header("Authorization", authorization);
        return mvc.perform(request);
    }

    private List<String> messages() {
        return jdbc.queryForList("select role || ': ' || content from chat_message order by id", String.class);
    }

    private String title() {
        return jdbc.queryForObject("select title from chat_session where session_key = ?", String.class, session);
    }

    @Test
    void running_chat_is_listed_at_once_and_grows() throws Exception {
        say(MAC, session, 1, "Sao trời xanh thế?").andExpect(jsonPath("$.code").value(0));
        chats(owner).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].title").value("Sao trời xanh thế?"))
                .andExpect(jsonPath("$.items[0].messageCount").value(1));
        say(MAC, session, 2, "Vì ánh sáng xanh");
        say(MAC, session, 2, "bị tán xạ nhiều hơn.");
        say(MAC, session, 1, "Hay quá!");
        chats(owner).andExpect(jsonPath("$.items[0].messageCount").value(3))
                .andExpect(jsonPath("$.items[0].title").value("Sao trời xanh thế?"));
        assertEquals(List.of("USER: Sao trời xanh thế?", "ASSISTANT: Vì ánh sáng xanh bị tán xạ nhiều hơn.",
                "USER: Hay quá!"), messages());
    }

    @Test
    void same_report_twice_is_saved_once() throws Exception {
        for (int i = 0; i < 2; i++) report(MAC, session, 1, "Chào", 100);
        for (int i = 0; i < 2; i++) report(MAC, session, 2, "Chào bạn.", 200);
        for (int i = 0; i < 2; i++) report(MAC, session, 2, "Bạn khỏe không?", 300);
        report(MAC, session, 2, "Bạn khỏe không?", 400);   // robot nói lại thật
        assertEquals(List.of("USER: Chào", "ASSISTANT: Chào bạn. Bạn khỏe không? Bạn khỏe không?"), messages());
        assertEquals(2, jdbc.queryForObject("select message_count from chat_session", Integer.class));
    }

    @Test
    void same_report_twice_at_once_is_saved_once() throws Exception {
        for (int round = 0; round < 10; round++) {
            var key = UUID.randomUUID();
            together(List.of(() -> report(MAC, key, 1, "Chào", 100), () -> report(MAC, key, 1, "Chào", 100)));
        }
        assertEquals(10, count("chat_session"));
        assertEquals(10, count("chat_message"));
    }

    @Test
    void robot_without_owner_tool_and_empty_messages_are_not_saved() throws Exception {
        say(MAC, session, 3, "{}").andExpect(jsonPath("$.code").value(0));
        say(MAC, session, 1, "  ").andExpect(jsonPath("$.code").value(0));
        unclaim(owner, PASSWORD).andExpect(status().isNoContent());
        say(MAC, session, 1, "Có ai không?").andExpect(jsonPath("$.code").value(0));
        assertEquals(0, count("chat_session"));
    }

    @Test
    void unknown_robot_gets_code_10041() throws Exception {
        say("aa:bb:cc:dd:ee:99", session, 1, "Chào").andExpect(status().isOk()).andExpect(jsonPath("$.code").value(10041));
        call("config/agent-models", "{\"macAddress\":\"aa:bb:cc:dd:ee:99\"}", ROBOT_AUTH)
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(10041));
    }

    @Test
    void session_of_another_robot_is_not_touched() throws Exception {
        addSecondRobot(owner);
        say(MAC, session, 1, "Của robot một");
        say(SECOND_MAC, session, 1, "Của robot hai").andExpect(status().isOk());
        assertEquals(List.of("USER: Của robot một"), messages());
    }

    @Test
    void report_waiting_for_a_running_delete_is_dropped() throws Exception {
        long chat = talk(MAC, session, "Chào", "Chào bạn.");
        try (var pool = Executors.newFixedThreadPool(2)) {
            var futures = tx.execute(s -> {
                jdbc.queryForList("select id from device for update");
                Future<Integer> deleting = pool.submit(() -> deleteChat(owner, chat).andReturn().getResponse().getStatus());
                awaitLocks(1);   // xóa xếp hàng trước
                Future<Integer> saying = pool.submit(() -> say(MAC, session, 1, "Nói thêm").andReturn().getResponse().getStatus());
                awaitLocks(2);
                return List.of(deleting, saying);
            });
            assertEquals(204, futures.get(0).get());
            assertEquals(200, futures.get(1).get());
        }
        assertEquals(0, count("chat_session"));
        assertEquals(0, count("chat_message"));
    }

    private void awaitLocks(int n) {
        await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(20)).until(() -> jdbc.queryForObject(
                "select count(*) from pg_stat_activity where wait_event_type = 'Lock' and datname = current_database()",
                Integer.class) >= n);
    }

    @Test
    void summary_replaces_the_first_sentence_as_title() throws Exception {
        String path = "agent/chat-title/" + session + "/generate";
        call(path, "{\"title\":\"Đến trước chat\"}", ROBOT_AUTH).andExpect(status().isOk());
        assertEquals(0, count("chat_session"));
        say(MAC, session, 1, "Sao trời xanh thế?");
        mvc.perform(post("/internal/robot/" + path).header("Authorization", ROBOT_AUTH)).andExpect(status().isOk());
        call(path, "{\"title\":\"  \"}", ROBOT_AUTH).andExpect(status().isOk());
        assertEquals("Sao trời xanh thế?", title());
        call(path, "{\"title\":\" Vì sao bầu trời\\nmàu xanh \"}", ROBOT_AUTH).andExpect(jsonPath("$.code").value(0));
        assertEquals("Vì sao bầu trời màu xanh", title());
        say(MAC, session, 1, "Câu đến muộn");
        assertEquals("Vì sao bầu trời màu xanh", title());
    }

    @Test
    void long_first_sentence_is_cut_between_words() {
        assertEquals("a".repeat(60), ChatRecorder.shorten("a".repeat(60)));
        assertEquals("a".repeat(59) + "…", ChatRecorder.shorten("a".repeat(61)));
        String cut = ChatRecorder.shorten("Hôm nay mình muốn nghe bạn kể một câu chuyện thật dài về những vì sao xa");
        assertEquals("Hôm nay mình muốn nghe bạn kể một câu chuyện thật dài về…", cut);
    }

    @Test
    void nul_character_does_not_break_saving() throws Exception {
        say(MAC, session, 1, "a\\u0000b").andExpect(status().isOk());
        assertEquals(List.of("USER: ab"), messages());
    }

    @Test
    void config_has_persona_and_no_api_key() throws Exception {
        String base = call("config/server-base", "", ROBOT_AUTH).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.server.auth.enabled").value(true))
                .andReturn().getResponse().getContentAsString();
        String agent = call("config/agent-models", "{\"macAddress\":\"%s\"}".formatted(MAC.toUpperCase()), ROBOT_AUTH)
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.TTS.TTS.voice").value("vi-VN-Neural2-A"))
                .andExpect(jsonPath("$.data.prompt").value(org.hamcrest.Matchers.startsWith("Bạn là AmiMate")))
                .andReturn().getResponse().getContentAsString();
        assertFalse((base + agent).matches("(?is).*(api_key|secret|sk-|AIza).*"));
        call("config/correct-words", "{}", ROBOT_AUTH).andExpect(jsonPath("$.data").isArray());
        call("agent/chat-summary/" + session + "/save", "", ROBOT_AUTH).andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void only_the_robot_secret_opens_internal_api() throws Exception {
        for (String path : List.of("config/server-base", "config/agent-models", "agent/chat-history/report", "khong-co")) {
            call(path, "{}", null).andExpect(status().isUnauthorized());
            call(path, "{}", bearer(owner)).andExpect(status().isUnauthorized());
            call(path, "{}", ROBOT_AUTH + "x").andExpect(status().isUnauthorized());
        }
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/devices")
                .header("Authorization", ROBOT_AUTH)).andExpect(status().isUnauthorized());
        call("agent/chat-history/report", "{\"macAddress\":\"x\"}", ROBOT_AUTH).andExpect(status().isBadRequest());
    }
}
