package com.minhhai.amimate.service;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Chủ có một robot. Nội dung trí nhớ không có trong Xiaozhi giả, chỉ có ID. */
abstract class EraseApiTestBase extends DeviceApiTestBase {
    static final String EMAIL = "a@example.com";
    static final long SECOND = 777;
    long owner;

    @BeforeEach
    void setUpOwner() throws Exception {
        owner = createUser(EMAIL);
        createDevice();
        claim(owner, PIN).andExpect(status().isOk());
    }

    void addSecondRobot(long userId) {
        jdbc.update("insert into device(agent_id, name, pin_hash, owner_id, claimed_at, created_at) "
                + "values (?, 'Hai', 'x', ?, now(), now())", SECOND, userId);
    }

    ResultActions sync(long userId, long agentId) throws Exception {
        clock.advance(Duration.ofSeconds(11));
        return syncNow(userId, agentId);
    }

    ResultActions syncNow(long userId, long agentId) throws Exception {
        return mvc.perform(post("/api/v1/devices/{id}/sync", agentId).header("Authorization", bearer(userId)));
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
