package com.minhhai.amimate.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ClaimApiTest extends DeviceApiTestBase {
    private static final String WRONG = "000000";
    private long user;

    @BeforeEach
    void setUp() {
        user = createUser("a@example.com");
        createDevice();
    }

    private void lock() throws Exception {
        for (int i = 0; i < 5; i++) claim(user, WRONG).andExpect(status().isBadRequest());
    }

    @Test
    void five_wrong_pins_then_locked() throws Exception {
        lock();
        claim(user, WRONG).andExpect(status().isTooManyRequests());
        assertEquals(5, device().get("failed_pin_attempts"));
        assertNotNull(device().get("pin_locked_until"));
    }

    @Test
    void right_pin_while_locked_returns_429() throws Exception {
        lock();
        clock.advance(Duration.ofMinutes(14));
        claim(user, PIN).andExpect(status().isTooManyRequests());
        assertNull(device().get("owner_id"));
    }

    @Test
    void lock_expires_after_15_minutes() throws Exception {
        lock();
        clock.advance(Duration.ofMinutes(15));
        claim(user, WRONG).andExpect(status().isBadRequest());
        assertEquals(1, device().get("failed_pin_attempts"));
        assertNull(device().get("pin_locked_until"));
        claim(user, PIN).andExpect(status().isOk());
    }

    @Test
    void four_wrong_then_right_resets_counter() throws Exception {
        for (int i = 0; i < 4; i++) claim(user, WRONG).andExpect(status().isBadRequest());
        claim(user, PIN).andExpect(status().isOk());
        assertEquals(0, device().get("failed_pin_attempts"));
    }

    @Test
    void four_hundred_concurrent_wrong_pins() throws Exception {
        List<Integer> codes = together(Collections.nCopies(400, () -> claim(user, WRONG)));
        assertEquals(5, Collections.frequency(codes, 400));
        assertEquals(395, Collections.frequency(codes, 429));
    }

    @Test
    void forty_concurrent_right_pins() throws Exception {
        List<Long> users = new ArrayList<>();
        List<Callable<ResultActions>> calls = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            long id = createUser("u" + i + "@example.com");
            users.add(id);
            calls.add(() -> claim(id, PIN));
        }
        List<Integer> codes = together(calls);
        assertEquals(1, Collections.frequency(codes, 200), codes::toString);
        assertEquals(39, Collections.frequency(codes, 409), codes::toString);
        assertEquals(users.get(codes.indexOf(200)), device().get("owner_id"), "chủ phải là người nhận mã 200");
    }

    @Test
    void already_claimed_returns_409_and_unknown_device_returns_404() throws Exception {
        claim(user, PIN).andExpect(status().isOk());
        claim(createUser("b@example.com"), PIN).andExpect(status().isConflict());
        jdbc.update("delete from device");
        claim(user, PIN).andExpect(status().isNotFound());
    }

    @Test
    void owner_claiming_again_gets_200_and_nothing_changes() throws Exception {
        // Lần đầu thành công nhưng điện thoại mất mạng trước khi nhận kết quả, người dùng bấm lại.
        claim(user, PIN).andExpect(status().isOk());
        var before = device();
        clock.advance(Duration.ofMinutes(1));
        claim(user, PIN).andExpect(status().isOk()).andExpect(jsonPath("$.deviceId").value("2496934"));
        assertEquals(before, device());
    }

    @Test
    void token_of_a_deleted_account_returns_401() throws Exception {
        claim(user + 1000, PIN).andExpect(status().isUnauthorized());
        assertNull(device().get("owner_id"));
    }

    @Test
    void claim_sets_claimed_at() throws Exception {
        claim(user, PIN).andExpect(status().isOk())
                .andExpect(jsonPath("$.deviceId").value("2496934"))
                .andExpect(jsonPath("$.claimedAt").isNotEmpty());
        assertEquals(user, device().get("owner_id"));
        assertNotNull(device().get("claimed_at"));
    }
}
