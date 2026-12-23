package com.minhhai.amimate.service;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ChangePasswordApiTest extends AuthApiTestBase {
    private static final String NEW = "mat-khau-moi";
    private long user;
    private String token;

    @BeforeEach
    void setUp() {
        user = createUser(EMAIL);
        token = bearer(user);
    }

    private ResultActions change(String authorization, String current, String next) throws Exception {
        return mvc.perform(post("/api/v1/account/password").header("Authorization", authorization)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(current, next)));
    }

    private void expectSession(String authorization, int code) throws Exception {
        mvc.perform(get("/api/v1/devices").header("Authorization", authorization)).andExpect(status().is(code));
    }

    @Test
    void changes_password_keeps_this_device_and_signs_out_the_others() throws Exception {
        long other = createUser("b@example.com");
        String body = change(token, PASSWORD, NEW).andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresInSeconds").isNumber())
                .andReturn().getResponse().getContentAsString();

        expectSession("Bearer " + JsonPath.read(body, "$.token"), 200);
        expectSession(token, 401);
        expectSession(bearer(other), 200);
        login(EMAIL, PASSWORD).andExpect(status().isUnauthorized());
        login(EMAIL, NEW).andExpect(status().isOk());
        login("b@example.com", PASSWORD).andExpect(status().isOk());

        var mails = mailer.takeAll();
        assertEquals(1, mails.size());
        assertEquals(EMAIL, mails.getFirst().to());
        assertEquals("Mật khẩu AmiMate đã được đổi", mails.getFirst().mail().subject());
        assertTrue(mails.getFirst().mail().text().contains("Các thiết bị khác đã được đăng xuất"));
    }

    @Test
    void wrong_current_password_changes_nothing() throws Exception {
        change(token, "sai-mat-khau", NEW).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Mật khẩu hiện tại không đúng"));
        expectSession(token, 200);
        login(EMAIL, PASSWORD).andExpect(status().isOk());
        assertTrue(mailer.takeAll().isEmpty());
    }

    @Test
    void five_wrong_passwords_wait_15_minutes_without_blocking_other_accounts() throws Exception {
        for (int i = 0; i < 5; i++) change(token, "sai-mat-khau", NEW).andExpect(status().isBadRequest());
        change(token, PASSWORD, NEW).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value("Bạn đã thử quá nhiều lần. Vui lòng thử lại sau 15 phút."));
        change(bearer(createUser("b@example.com")), PASSWORD, NEW).andExpect(status().isOk());
        clock.advance(Duration.ofMinutes(15));
        change(token, PASSWORD, NEW).andExpect(status().isOk());
    }

    @Test
    void bad_new_password_returns_400_without_using_an_attempt() throws Exception {
        for (int i = 0; i < 3; i++) {
            change(token, PASSWORD, "ngan").andExpect(status().isBadRequest());
            change(token, PASSWORD, "ế".repeat(30)).andExpect(status().isBadRequest());
            change(token, PASSWORD, PASSWORD).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("Mật khẩu mới phải khác mật khẩu hiện tại"));
        }
        change(token, PASSWORD, NEW).andExpect(status().isOk());
    }

    @Test
    void changing_the_password_does_not_lift_the_lock_on_important_actions() throws Exception {
        jdbc.update("update app_user set password_locked_until = now() + interval '1 day' where id = ?", user);
        change(token, PASSWORD, NEW).andExpect(status().isOk());
        assertNotNull(jdbc.queryForObject("select password_locked_until from app_user where id = ?", Object.class, user));
    }

    @Test
    void parallel_changes_succeed_only_once() throws Exception {
        List<Callable<ResultActions>> calls = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            String next = NEW + i;
            calls.add(() -> change(token, PASSWORD, next));
        }
        var codes = together(calls);
        assertEquals(1, Collections.frequency(codes, 200), codes::toString);
        assertEquals(1, mailer.takeAll().size());
    }

    @Test
    void needs_login() throws Exception {
        mvc.perform(post("/api/v1/account/password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(PASSWORD, NEW)))
                .andExpect(status().isUnauthorized());
        login(EMAIL, PASSWORD).andExpect(status().isOk());
    }
}
