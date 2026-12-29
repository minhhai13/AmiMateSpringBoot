package com.minhhai.amimate.service;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Chủ có một robot, robot nói chuyện qua máy chủ robot. */
abstract class EraseApiTestBase extends DeviceApiTestBase {
    static final String EMAIL = "a@example.com";
    static final long SECOND = 777;
    static final String MAC = "aa:bb:cc:dd:ee:01";
    static final String SECOND_MAC = "aa:bb:cc:dd:ee:02";
    /** Trùng với application-test.properties. */
    static final String ROBOT_AUTH = "Bearer test-robot-secret-0123456789-0123456789";
    long owner;
    private long reportMs = 1_767_000_000_000L;

    @BeforeEach
    void setUpOwner() throws Exception {
        owner = createUser(EMAIL);
        createDevice();
        jdbc.update("update device set mac = ?", MAC);
        claim(owner, PIN).andExpect(status().isOk());
    }

    /** Người nói một câu, robot đáp một câu. @return chatId */
    long talk(String mac, UUID session, String user, String robot) throws Exception {
        say(mac, session, 1, user).andExpect(jsonPath("$.code").value(0));
        say(mac, session, 2, robot).andExpect(jsonPath("$.code").value(0));
        return jdbc.queryForObject("select id from chat_session where session_key = ?", Long.class, session);
    }

    long talk() throws Exception {
        return talk(MAC, UUID.randomUUID(), "Chào bạn", "Chào, mình đây.");
    }

    ResultActions say(String mac, UUID session, int type, String content) throws Exception {
        return report(mac, session, type, content, ++reportMs);
    }

    ResultActions report(String mac, UUID session, int type, String content, long ms) throws Exception {
        return mvc.perform(post("/internal/robot/agent/chat-history/report").header("Authorization", ROBOT_AUTH)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"macAddress":"%s","sessionId":"%s","chatType":%d,"content":"%s","reportTime":%d,"audioBase64":null}"""
                        .formatted(mac, session, type, content, ms)));
    }

    void addSecondRobot(long userId) {
        jdbc.update("insert into device(agent_id, mac, name, pin_hash, owner_id, claimed_at, created_at) "
                + "values (?, ?, 'Hai', 'x', ?, now(), now())", SECOND, SECOND_MAC, userId);
    }

    ResultActions chats(long userId) throws Exception {
        return mvc.perform(get("/api/v1/devices/{id}/chats", AGENT).header("Authorization", bearer(userId)));
    }

    ResultActions erase(long userId, String password) throws Exception {
        return mvc.perform(post("/api/v1/devices/{id}/unclaim", AGENT).header("Authorization", bearer(userId))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"%s\",\"deleteHistory\":true}".formatted(password)));
    }

    ResultActions deleteAccount(long userId, String password) throws Exception {
        return mvc.perform(post("/api/v1/account/delete").header("Authorization", bearer(userId))
                .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"%s\"}".formatted(password)));
    }

    ResultActions deleteChat(long userId, long chatId) throws Exception {
        return mvc.perform(delete("/api/v1/devices/{id}/chats/{chat}", AGENT, chatId).header("Authorization", bearer(userId)));
    }

    ResultActions open(long userId, long chatId) throws Exception {
        return mvc.perform(get("/api/v1/devices/{id}/chats/{chat}/messages", AGENT, chatId).header("Authorization", bearer(userId)));
    }

    int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }
}
