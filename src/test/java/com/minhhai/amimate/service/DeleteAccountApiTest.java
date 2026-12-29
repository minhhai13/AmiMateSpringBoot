package com.minhhai.amimate.service;

import com.minhhai.amimate.exception.ApiException;
import com.minhhai.amimate.repository.DeviceRepository;
import com.minhhai.amimate.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DeleteAccountApiTest extends EraseApiTestBase {
    @Autowired private DeviceService deviceService;
    @Autowired private UserRepository users;
    @Autowired private DeviceRepository devices;
    @Autowired private TransactionTemplate tx;

    private ResultActions auth(String path, String json) throws Exception {
        return mvc.perform(post("/api/v1/auth/" + path).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    void deletes_user_history_of_every_robot_and_codes() throws Exception {
        addSecondRobot(owner);
        var talking = UUID.randomUUID();
        talk(MAC, talking, "Chào", "Chào bạn.");
        talk(SECOND_MAC, UUID.randomUUID(), "Chào", "Chào bạn.");
        auth("password/code", "{\"email\":\"a@example.com\"}").andExpect(status().isAccepted());
        mailer.takeAll();
        String token = bearer(owner);

        deleteAccount(owner, PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.done").value(true));

        say(MAC, talking, 1, "Còn đang nói").andExpect(status().isOk());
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
    void account_without_robot_is_deleted_alone() throws Exception {
        long other = createUser("b@example.com");
        deleteAccount(other, PASSWORD).andExpect(jsonPath("$.done").value(true));
        assertEquals(1, count("app_user"));
        assertEquals(owner, device().get("owner_id"));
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
    void claim_and_delete_at_once_never_deadlock_or_leave_an_orphan() throws Exception {
        for (int round = 0; round < 12; round++) {
            long user = createUser("r" + round + "@example.com");
            jdbc.update("update device set owner_id = null, claimed_at = null");
            var codes = together(List.of(() -> claim(user, PIN), () -> deleteAccount(user, PASSWORD)));
            assertTrue(List.of(200, 401).contains(codes.get(0)), codes::toString);
            assertTrue(codes.get(1) == 200, codes::toString);
            assertEquals(0, count("app_user where id = " + user));
            assertNull(device().get("owner_id"));
        }
    }

    @Test
    void password_reset_during_deletion_keeps_the_account() throws Exception {
        talk();
        // Mật khẩu được đặt lại ngay sau bước kiểm tra: phiên bản lúc kiểm tra khác phiên bản hiện tại.
        var checkedBeforeReset = mock(PasswordGuard.class);
        when(checkedBeforeReset.check(owner, PASSWORD)).thenReturn(-1);
        var service = new AccountService(checkedBeforeReset, deviceService, users, devices, jdbc, tx, mailer);
        var e = assertThrows(ApiException.class, () -> service.delete(owner, PASSWORD));
        assertEquals(HttpStatus.CONFLICT, e.getStatus());
        assertEquals(1, count("app_user"));
        assertEquals(1, count("chat_session"));
        assertEquals(owner, device().get("owner_id"));
        assertTrue(mailer.takeAll().isEmpty());
    }
}
