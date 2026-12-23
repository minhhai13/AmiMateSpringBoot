package com.minhhai.amimate.service;

import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.Unavailable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DeleteAccountApiTest extends EraseApiTestBase {
    @Autowired private SyncState state;

    private ResultActions auth(String path, String json) throws Exception {
        return mvc.perform(post("/api/v1/auth/" + path).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    void deletes_user_history_of_every_robot_and_codes() throws Exception {
        addSecondRobot(owner);
        xiaozhi.addChats(AGENT, 1, 5, 2);
        xiaozhi.addChats(SECOND, 500, 503, 2);
        xiaozhi.addMemories(AGENT, 901L);
        xiaozhi.addMemories(SECOND, 951L, 952L);
        sync(owner, AGENT);
        sync(owner, SECOND);
        auth("password/code", "{\"email\":\"a@example.com\"}").andExpect(status().isAccepted());
        mailer.takeAll();
        String token = bearer(owner);

        deleteAccount(owner, PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.done").value(true));

        for (long agent : List.of(AGENT, SECOND)) {
            assertEquals(List.of(), xiaozhi.chatIds(agent));
            assertEquals(List.of(), xiaozhi.memoryIds(agent));
        }
        for (String table : List.of("app_user", "chat_session", "chat_message", "email_code")) {
            assertEquals(0, count(table), table);
        }
        assertEquals(2, count("device where owner_id is null and claimed_at is null"));
        assertEquals(2, count("device where name = 'AmiMate Robot'"));   // tên do chủ cũ đặt cũng bị xóa
        mvc.perform(get("/api/v1/devices").header("Authorization", token)).andExpect(status().isUnauthorized());
        var mails = mailer.takeAll();
        assertEquals(1, mails.size());
        assertEquals(EMAIL, mails.getFirst().to());
        assertEquals("Tài khoản AmiMate đã được xóa", mails.getFirst().mail().subject());

        long next = createUser("b@example.com");
        claim(next, PIN).andExpect(status().isOk());
        auth("register/code", "{\"email\":\"a@example.com\"}").andExpect(status().isAccepted());
        String code = mailer.takeAll().getFirst().code();
        auth("register", "{\"email\":\"a@example.com\",\"password\":\"password1\",\"code\":\"%s\"}".formatted(code))
                .andExpect(status().isCreated());
    }

    @Test
    void account_without_robot_makes_no_xiaozhi_request() throws Exception {
        long other = createUser("b@example.com");
        xiaozhi.takeRequests();
        deleteAccount(other, PASSWORD).andExpect(jsonPath("$.done").value(true));
        assertEquals(0, xiaozhi.takeRequests());
        assertEquals(1, count("app_user"));
        assertEquals(owner, device().get("owner_id"));
    }

    @Test
    void failure_on_second_robot_keeps_account_and_all_history() throws Exception {
        addSecondRobot(owner);
        xiaozhi.addChat(AGENT, 1, 2);
        xiaozhi.addChat(SECOND, 500, 2);
        sync(owner, AGENT);
        sync(owner, SECOND);
        xiaozhi.onDelete(id -> {
            if (id == 500) throw new Unavailable();
        });
        deleteAccount(owner, PASSWORD).andExpect(status().isBadGateway());
        assertEquals(1, count("app_user"));
        assertEquals(2, count("chat_session"));
        assertEquals(2, count("device where owner_id = " + owner));
        assertTrue(mailer.takeAll().isEmpty());

        xiaozhi.onDelete(null);
        deleteAccount(owner, PASSWORD).andExpect(jsonPath("$.done").value(true));
        assertEquals(0, count("app_user"));
    }

    @Test
    void wrong_passwords_lock_and_delete_nothing() throws Exception {
        for (int code : List.of(400, 400, 429, 429)) {
            deleteAccount(owner, "sai-mat-khau").andExpect(status().is(code));
        }
        deleteAccount(owner, PASSWORD).andExpect(status().isTooManyRequests());
        assertEquals(1, count("app_user"));
        mvc.perform(post("/api/v1/account/delete").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"password1\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void robot_claimed_during_deletion_is_not_forgotten() throws Exception {
        unclaim(owner, PASSWORD).andExpect(status().isNoContent());
        addSecondRobot(owner);
        xiaozhi.addChat(SECOND, 500, 2);
        xiaozhi.addChat(AGENT, 1, 2);
        var once = new AtomicBoolean();
        xiaozhi.onDelete(id -> {
            if (!once.compareAndSet(false, true)) return;
            try {
                claim(owner, PIN).andExpect(status().isOk());   // từ điện thoại khác
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        deleteAccount(owner, PASSWORD).andExpect(status().isConflict());
        assertEquals(1, count("app_user"));
        assertEquals(List.of(1L), xiaozhi.chatIds(AGENT));

        deleteAccount(owner, PASSWORD).andExpect(jsonPath("$.done").value(true));
        assertEquals(List.of(), xiaozhi.chatIds(AGENT));
    }

    @Test
    void claim_and_delete_at_once_never_deadlock_or_leave_an_orphan() throws Exception {
        for (int round = 0; round < 12; round++) {
            long user = createUser("r" + round + "@example.com");
            jdbc.update("update device set owner_id = null, claimed_at = null");
            var codes = together(List.of(() -> claim(user, PIN), () -> deleteAccount(user, PASSWORD)));
            assertTrue(List.of(200, 401).contains(codes.get(0)), codes::toString);
            assertTrue(List.of(200, 409).contains(codes.get(1)), codes::toString);
            boolean gone = count("app_user where id = " + user) == 0;
            assertEquals(gone, codes.get(1) == 200);
            if (gone) assertNull(device().get("owner_id"));
        }
    }

    @Test
    void robot_released_before_the_erase_starts_is_not_erased() throws Exception {
        long next = createUser("b@example.com");
        xiaozhi.addChat(AGENT, 1, 2);
        long id = ((Number) device().get("id")).longValue();
        assertTrue(state.tryStartErase(id));
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var deleting = pool.submit(() -> deleteAccount(owner, PASSWORD).andReturn().getResponse().getStatus());
            Thread.sleep(700);
            jdbc.update("update device set owner_id = ? where agent_id = ?", next, AGENT);
            state.finish(id);
            assertEquals(409, deleting.get());
        }
        assertEquals(List.of(1L), xiaozhi.chatIds(AGENT));
        assertEquals(2, count("app_user"));
    }

    @Test
    void password_reset_during_deletion_keeps_the_account() throws Exception {
        xiaozhi.addChat(AGENT, 1, 2);
        xiaozhi.onDelete(id -> jdbc.update("update app_user set token_version = token_version + 1"));
        deleteAccount(owner, PASSWORD).andExpect(status().isConflict());
        assertEquals(1, count("app_user"));
        assertEquals(owner, device().get("owner_id"));
        assertTrue(mailer.takeAll().isEmpty());
    }
}
