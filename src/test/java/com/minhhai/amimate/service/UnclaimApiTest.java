package com.minhhai.amimate.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UnclaimApiTest extends DeviceApiTestBase {
    @Autowired private TransactionTemplate tx;
    private long owner;

    @BeforeEach
    void setUp() throws Exception {
        owner = createUser("a@example.com");
        createDevice();
        claim(owner, PIN).andExpect(status().isOk());
    }

    @Test
    void wrong_password_returns_400_not_401() throws Exception {
        unclaim(owner, "password2").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Mật khẩu không đúng. Bạn còn 2 lần thử."));
        unclaim(owner, "").andExpect(status().isBadRequest());
        assertEquals(owner, device().get("owner_id"));
    }

    @Test
    void unclaim_clears_owner_and_keeps_pin_and_chats() throws Exception {
        jdbc.update("""
                insert into chat_session(device_id, xiaozhi_chat_id, remote_created_at)
                select id, 89508199, now() from device""");
        Object pinHash = device().get("pin_hash");

        unclaim(owner, PASSWORD).andExpect(status().isNoContent());

        assertNull(device().get("owner_id"));
        assertNull(device().get("claimed_at"));
        assertEquals(pinHash, device().get("pin_hash"));
        assertEquals(1, jdbc.queryForObject("select count(*) from chat_session", Integer.class));
        mvc.perform(get("/api/v1/devices").header("Authorization", bearer(owner)))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void other_user_gets_404() throws Exception {
        long other = createUser("b@example.com");
        unclaim(other, PASSWORD).andExpect(status().isNotFound());
        assertEquals(owner, device().get("owner_id"));

        unclaim(owner, PASSWORD).andExpect(status().isNoContent());
        unclaim(owner, PASSWORD).andExpect(status().isNotFound());
    }

    @Test
    void device_can_be_claimed_again_with_same_pin() throws Exception {
        long other = createUser("b@example.com");
        unclaim(owner, PASSWORD).andExpect(status().isNoContent());
        claim(other, PIN).andExpect(status().isOk());
        assertEquals(other, device().get("owner_id"));
    }

    @Test
    void late_unclaim_cannot_erase_the_next_owner() throws Exception {
        long next = createUser("b@example.com");
        try (var pool = Executors.newSingleThreadExecutor()) {
            Future<Integer> late = tx.execute(s -> {
                jdbc.queryForList("select id from device for update");
                var call = pool.submit(() -> unclaim(owner, PASSWORD).andReturn().getResponse().getStatus());
                waitUntilSomeoneWaitsForALock();
                jdbc.update("update device set owner_id = ?", next);
                return call;
            });
            assertEquals(404, late.get());
        }
        assertEquals(next, device().get("owner_id"));
    }

    private void waitUntilSomeoneWaitsForALock() {
        await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(20)).until(() ->
                jdbc.queryForObject("select count(*) from pg_stat_activity where wait_event_type = 'Lock'",
                        Integer.class) > 0);
    }

    @Test
    void unclaim_and_claim_at_once_leave_a_consistent_owner() throws Exception {
        long other = createUser("b@example.com");
        for (int round = 0; round < 15; round++) {
            var codes = together(List.of(() -> unclaim(owner, PASSWORD), () -> claim(other, PIN)));
            assertEquals(204, codes.get(0));
            var row = device();
            if (codes.get(1) == 200) {
                assertEquals(other, row.get("owner_id"));
                assertNotNull(row.get("claimed_at"));
                unclaim(other, PASSWORD).andExpect(status().isNoContent());
            } else {
                assertEquals(409, codes.get(1));
                assertNull(row.get("owner_id"));
                assertNull(row.get("claimed_at"));
            }
            claim(owner, PIN).andExpect(status().isOk());
        }
    }
}
