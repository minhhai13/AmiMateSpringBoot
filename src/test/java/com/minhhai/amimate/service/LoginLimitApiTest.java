package com.minhhai.amimate.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LoginLimitApiTest extends DeviceApiTestBase {
    @MockitoSpyBean private PasswordEncoder encoder;

    @BeforeEach
    void setUp() {
        createUser("a@example.com");
        createUser("b@example.com");
    }

    private ResultActions login(String email, String password, String ip) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .header("X-Forwarded-For", java.util.UUID.randomUUID().toString())   // tự khai thì không được tin
                .with(r -> {
                    r.setRemoteAddr(ip);
                    return r;
                })
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }

    @Test
    void sixth_wrong_login_returns_429_even_with_correct_password() throws Exception {
        for (int i = 0; i < 5; i++) login("a@example.com", "sai-mat-khau", "1.1.1.1").andExpect(status().isUnauthorized());
        login(" A@Example.com ", PASSWORD, "1.1.1.1").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value("Bạn đã thử quá nhiều lần. Vui lòng thử lại sau 15 phút."));

        login("a@example.com", PASSWORD, "2.2.2.2").andExpect(status().isOk());   // máy khác vẫn vào được
        login("b@example.com", PASSWORD, "1.1.1.1").andExpect(status().isOk());   // người khác cùng mạng vẫn vào được
        clock.advance(Duration.ofMinutes(15));
        login("a@example.com", PASSWORD, "1.1.1.1").andExpect(status().isOk());
    }

    @Test
    void correct_password_starts_the_count_again() throws Exception {
        for (int round = 0; round < 4; round++) {
            for (int i = 0; i < 4; i++) login("a@example.com", "sai-mat-khau", "1.1.1.1").andExpect(status().isUnauthorized());
            login("a@example.com", PASSWORD, "1.1.1.1").andExpect(status().isOk());
        }
    }

    @Test
    void many_successful_logins_from_one_network_are_never_blocked() throws Exception {
        for (int i = 0; i < 60; i++) login("a@example.com", PASSWORD, "1.1.1.1").andExpect(status().isOk());
    }

    @Test
    void one_account_attacked_from_many_networks_is_limited() throws Exception {
        for (int i = 0; i < 30; i++) login("a@example.com", "sai-mat-khau", "3.3.3." + i).andExpect(status().isUnauthorized());
        login("a@example.com", "sai-mat-khau", "4.4.4.4").andExpect(status().isTooManyRequests());
    }

    @Test
    void one_network_attacking_many_accounts_is_limited() throws Exception {
        for (int i = 0; i < 50; i++) login("u" + i + "@example.com", "sai-mat-khau", "1.1.1.1").andExpect(status().isUnauthorized());
        login("u99@example.com", "sai-mat-khau", "1.1.1.1").andExpect(status().isTooManyRequests());
    }

    @Test
    void parallel_guesses_cannot_pass_the_limit() throws Exception {
        List<Callable<ResultActions>> calls = new ArrayList<>();
        for (int i = 0; i < 20; i++) calls.add(() -> login("a@example.com", "sai-mat-khau", "1.1.1.1"));
        var codes = together(calls);
        assertEquals(5, Collections.frequency(codes, 401), codes::toString);
        assertEquals(15, Collections.frequency(codes, 429), codes::toString);
    }

    @Test
    void unknown_email_still_checks_a_password() throws Exception {
        clearInvocations(encoder);
        login("khong-co@example.com", PASSWORD, "1.1.1.1").andExpect(status().isUnauthorized());
        verify(encoder, times(1)).matches(any(), any());
    }
}
