package com.minhhai.amimate.service;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Đăng ký có xác minh email, và đăng nhập. */
class AuthApiTest extends AuthApiTestBase {
    @Test
    void no_user_is_created_before_verification() throws Exception {
        String code = codeFor("register", EMAIL);
        assertEquals(0, users());
        login(EMAIL, PASSWORD).andExpect(status().isUnauthorized());
        register(EMAIL, PASSWORD, wrong(code)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Mã không đúng hoặc đã hết hạn"));
        assertEquals(0, users());
    }

    @Test
    void verified_email_creates_user_and_returns_working_token() throws Exception {
        String code = codeFor("register", EMAIL);
        String body = register(" A@Example.com ".trim(), PASSWORD, code).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String token = body.replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");
        mvc.perform(get("/api/v1/devices").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        login(EMAIL, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void code_works_once() throws Exception {
        String code = codeFor("register", EMAIL);
        register(EMAIL, PASSWORD, code).andExpect(status().isCreated());
        register(EMAIL, "mat-khau-khac", code).andExpect(status().isBadRequest());
        login(EMAIL, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void known_and_unknown_email_get_the_same_response_but_a_different_mail() throws Exception {
        createUser(EMAIL);
        var known = sendCode("register", EMAIL).andExpect(status().isAccepted()).andReturn().getResponse();
        var knownMail = mailer.takeAll();
        var unknown = sendCode("register", "b@example.com").andExpect(status().isAccepted()).andReturn().getResponse();
        assertEquals(known.getContentAsString(), unknown.getContentAsString());
        assertEquals(1, knownMail.size());
        assertNull(knownMail.getFirst().code());
        assertTrue(knownMail.getFirst().mail().text().contains("đã có tài khoản"));
        assertNotNull(mailer.takeAll().getFirst().code());
    }

    @Test
    void stranger_asking_for_a_code_cannot_set_the_password() throws Exception {
        codeFor("register", EMAIL);   // người lạ xin mã bằng email của bạn
        register(EMAIL, "mat-khau-ke-xau", "000000");
        clock.advance(java.time.Duration.ofMinutes(1));
        String mine = codeFor("register", EMAIL);
        register(EMAIL, PASSWORD, mine).andExpect(status().isCreated());
        login(EMAIL, "mat-khau-ke-xau").andExpect(status().isUnauthorized());
        login(EMAIL, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void sending_codes_is_limited() throws Exception {
        sendCode("register", EMAIL).andExpect(status().isAccepted());
        sendCode("register", "A@EXAMPLE.com").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value("Bạn đã thử quá nhiều lần. Vui lòng thử lại sau 60 giây."));
        for (int i = 0; i < 4; i++) {
            clock.advance(java.time.Duration.ofSeconds(60));
            sendCode("register", EMAIL).andExpect(status().isAccepted());
        }
        clock.advance(java.time.Duration.ofSeconds(60));
        sendCode("register", EMAIL).andExpect(status().isTooManyRequests());
        assertEquals(5, mailer.takeAll().size());
        // Một mạng xin mã cho nhiều email: 5 lượt ở trên và 15 lượt nữa.
        for (int i = 0; i < 15; i++) sendCode("register", "u" + i + "@example.com").andExpect(status().isAccepted());
        sendCode("register", "u99@example.com").andExpect(status().isTooManyRequests());
    }

    @Test
    void register_without_code_or_with_bad_input_returns_400() throws Exception {
        auth("register", "{\"email\":\"a@example.com\",\"password\":\"password1\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.code").exists());
        register(EMAIL, PASSWORD, "12345").andExpect(status().isBadRequest());
        register(EMAIL, PASSWORD, "١٢٣٤٥٦").andExpect(status().isBadRequest());
        sendCode("register", "khong-phai-email").andExpect(status().isBadRequest());
        sendCode("register", "a\\u0000@example.com").andExpect(status().isBadRequest());
        auth("login", "{\"email\":\"a\\u0000@example.com\",\"password\":\"password1\"}").andExpect(status().isBadRequest());
    }

    @Test
    void mail_not_configured_returns_503_but_login_works() throws Exception {
        mailer.setRemaining(0);
        sendCode("register", EMAIL).andExpect(status().isServiceUnavailable());
        sendCode("password", EMAIL).andExpect(status().isServiceUnavailable());
        createUser("b@example.com");
        login("b@example.com", PASSWORD).andExpect(status().isOk());
    }

    @Test
    void password_over_72_bytes_returns_400_and_keeps_the_code() throws Exception {
        String code = codeFor("register", EMAIL);
        register(EMAIL, "ế".repeat(30), code).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Mật khẩu quá dài"));
        register(EMAIL, "a".repeat(72), code).andExpect(status().isCreated());
        login(EMAIL, "a".repeat(72)).andExpect(status().isOk());
    }

    @Test
    void twenty_simultaneous_registrations_create_one_user() throws Exception {
        String code = codeFor("register", EMAIL);
        List<Callable<ResultActions>> calls = Collections.nCopies(20, () -> register(EMAIL, PASSWORD, code));
        var codes = together(calls);
        assertEquals(1, Collections.frequency(codes, 201), codes::toString);
        assertEquals(19, Collections.frequency(codes, 400) + Collections.frequency(codes, 429), codes::toString);
        assertEquals(1, users());
    }

    @Test
    void database_error_does_not_reveal_row_values() {
        String insert = "insert into app_user(email, password_hash, created_at) values (?, 'x', now())";
        jdbc.update(insert, "user@example.com");
        var e = assertThrows(DuplicateKeyException.class, () -> jdbc.update(insert, "user@example.com"));
        assertFalse(e.toString().contains("user@example.com"), e.toString());
    }

    @Test
    void stranger_cannot_break_your_code_or_use_up_your_turns() throws Exception {
        ip = "6.6.6.6";
        for (int i = 0; i < 5; i++) {
            sendCode("register", EMAIL).andExpect(status().isAccepted());
            clock.advance(java.time.Duration.ofSeconds(60));
        }
        sendCode("register", EMAIL).andExpect(status().isTooManyRequests());
        mailer.takeAll();

        ip = "1.1.1.1";
        String mine = codeFor("register", EMAIL);
        ip = "6.6.6.6";
        for (int i = 0; i < 5; i++) register(EMAIL, PASSWORD, wrong(mine)).andExpect(status().isBadRequest());
        register(EMAIL, PASSWORD, wrong(mine)).andExpect(status().isTooManyRequests());

        ip = "1.1.1.1";
        register(EMAIL, PASSWORD, mine).andExpect(status().isCreated());
    }

    @Test
    void five_wrong_codes_then_a_new_code_works() throws Exception {
        String code = codeFor("register", EMAIL);
        for (int i = 0; i < 5; i++) register(EMAIL, PASSWORD, wrong(code)).andExpect(status().isBadRequest());
        register(EMAIL, PASSWORD, code).andExpect(status().isTooManyRequests());
        clock.advance(java.time.Duration.ofSeconds(60));
        register(EMAIL, PASSWORD, codeFor("register", EMAIL)).andExpect(status().isCreated());
    }

    @Test
    void codes_stop_before_security_mails_run_out() throws Exception {
        createUser(EMAIL);
        mailer.setRemaining(50);
        for (String action : List.of("register", "password")) {
            for (String email : List.of(EMAIL, "khong-co@example.com")) {
                sendCode(action, email).andExpect(status().isServiceUnavailable());
            }
        }
        assertTrue(mailer.takeAll().isEmpty());
        assertEquals(0, jdbc.queryForObject("select count(*) from email_code", Integer.class));
    }

    @Test
    void very_long_input_is_refused() throws Exception {
        login("a".repeat(300) + "@example.com", PASSWORD).andExpect(status().isBadRequest());
        login(EMAIL, "a".repeat(300)).andExpect(status().isBadRequest());
    }
}
