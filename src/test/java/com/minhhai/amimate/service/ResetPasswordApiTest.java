package com.minhhai.amimate.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ResetPasswordApiTest extends AuthApiTestBase {
    private static final String NEW = "mat-khau-moi";
    private long user;

    @BeforeEach
    void setUp() {
        user = createUser(EMAIL);
    }

    @Test
    void reset_changes_password_and_signs_out_every_device() throws Exception {
        String oldToken = bearer(user);
        long other = createUser("b@example.com");
        String otherToken = bearer(other);

        reset(EMAIL, codeFor("password", EMAIL), NEW).andExpect(status().isNoContent());

        login(EMAIL, PASSWORD).andExpect(status().isUnauthorized());
        login(EMAIL, NEW).andExpect(status().isOk());
        mvc.perform(get("/api/v1/devices").header("Authorization", oldToken)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/devices").header("Authorization", bearer(user))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/devices").header("Authorization", otherToken)).andExpect(status().isOk());

        var mails = mailer.takeAll();
        assertEquals(1, mails.size());
        assertEquals("Mật khẩu AmiMate đã được đổi", mails.getFirst().mail().subject());
    }

    @Test
    void unknown_email_gets_202_and_no_mail() throws Exception {
        sendCode("password", "khong-co@example.com").andExpect(status().isAccepted());
        assertTrue(mailer.takeAll().isEmpty());
        reset("khong-co@example.com", "123456", NEW).andExpect(status().isBadRequest());
        assertEquals(1, users());
    }

    @Test
    void wrong_code_keeps_old_password_and_session() throws Exception {
        String code = codeFor("password", EMAIL);
        String token = bearer(user);
        reset(EMAIL, wrong(code), NEW).andExpect(status().isBadRequest());
        login(EMAIL, PASSWORD).andExpect(status().isOk());
        mvc.perform(get("/api/v1/devices").header("Authorization", token)).andExpect(status().isOk());
        reset(EMAIL, code, NEW).andExpect(status().isNoContent());
        reset(EMAIL, code, "mat-khau-khac").andExpect(status().isBadRequest());
    }

    @Test
    void reset_clears_login_limit() throws Exception {
        for (int i = 0; i < 5; i++) login(EMAIL, "sai-mat-khau").andExpect(status().isUnauthorized());
        login(EMAIL, PASSWORD).andExpect(status().isTooManyRequests());
        reset(EMAIL, codeFor("password", EMAIL), NEW).andExpect(status().isNoContent());
        login(EMAIL, NEW).andExpect(status().isOk());
    }

    @Test
    void bad_new_password_returns_400_and_keeps_the_code() throws Exception {
        String code = codeFor("password", EMAIL);
        reset(EMAIL, code, "ngan").andExpect(status().isBadRequest());
        reset(EMAIL, code, "ế".repeat(30)).andExpect(status().isBadRequest());
        reset(EMAIL, code, NEW).andExpect(status().isNoContent());
    }

    @Test
    void account_deleted_before_reset_returns_400() throws Exception {
        String code = codeFor("password", EMAIL);
        jdbc.update("delete from app_user");
        reset(EMAIL, code, NEW).andExpect(status().isBadRequest());
        assertTrue(mailer.takeAll().isEmpty());
    }
}
