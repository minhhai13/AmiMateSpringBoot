package com.minhhai.amimate.service;

import com.minhhai.amimate.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthApiTest extends PostgresTestBase {
    private ResultActions call(String action, String email, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/" + action).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }

    @Test
    void password_over_72_bytes_returns_400() throws Exception {
        call("register", "a@example.com", "ế".repeat(30))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Mật khẩu quá dài"));
    }

    @Test
    void password_of_exactly_72_bytes_is_accepted() throws Exception {
        call("register", "a@example.com", "a".repeat(72)).andExpect(status().isCreated());
        call("login", "a@example.com", "a".repeat(72)).andExpect(status().isOk());
    }

    @Test
    void twenty_simultaneous_registrations_same_email() throws Exception {
        var start = new CountDownLatch(1);
        List<Integer> codes = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(20)) {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call("register", "a@example.com", "password1").andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (var f : futures) codes.add(f.get());
        }
        assertEquals(1, Collections.frequency(codes, 201), codes::toString);
        assertEquals(19, Collections.frequency(codes, 409), codes::toString);
        assertEquals(1, jdbc.queryForObject("select count(*) from app_user", Integer.class));
    }

    @Test
    void control_characters_in_email_return_400() throws Exception {
        call("login", "a\\u0000@example.com", "password1").andExpect(status().isBadRequest());
        call("register", "a\\u0000@example.com", "password1").andExpect(status().isBadRequest());
    }

    @Test
    void database_error_does_not_reveal_row_values() {
        String insert = "insert into app_user(email, password_hash, created_at) values (?, 'x', now())";
        jdbc.update(insert, "parent@example.com");
        var e = assertThrows(DuplicateKeyException.class, () -> jdbc.update(insert, "parent@example.com"));
        assertFalse(e.toString().contains("parent@example.com"), e.toString());
    }

    @Test
    void wrong_password_returns_401() throws Exception {
        call("register", "a@example.com", "password1").andExpect(status().isCreated());
        call("login", "a@example.com", "password2").andExpect(status().isUnauthorized());
    }
}
