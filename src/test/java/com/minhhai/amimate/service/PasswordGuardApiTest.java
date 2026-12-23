package com.minhhai.amimate.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Thử qua unclaim, thao tác đầu tiên hỏi lại mật khẩu. */
class PasswordGuardApiTest extends AuthApiTestBase {
    private long owner;

    @BeforeEach
    void setUp() throws Exception {
        owner = createUser(EMAIL);
        createDevice();
        claim(owner, PIN).andExpect(status().isOk());
    }

    private void lock() throws Exception {
        unclaim(owner, "sai-mat-khau").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Mật khẩu không đúng. Bạn còn 2 lần thử."));
        unclaim(owner, "sai-mat-khau").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Mật khẩu không đúng. Bạn còn 1 lần thử."));
        unclaim(owner, "sai-mat-khau").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value("Bạn đã nhập sai mật khẩu 3 lần. Vui lòng thử lại sau 24 giờ, "
                        + "hoặc đăng xuất rồi chọn “Quên mật khẩu”."));
    }

    @Test
    void third_wrong_password_locks_for_one_day_and_sends_one_mail() throws Exception {
        lock();
        for (int i = 0; i < 5; i++) unclaim(owner, PASSWORD).andExpect(status().isTooManyRequests());
        assertEquals(owner, device().get("owner_id"));
        var mails = mailer.takeAll();
        assertEquals(1, mails.size());
        assertEquals(EMAIL, mails.getFirst().to());

        clock.advance(Duration.ofHours(23));
        unclaim(owner, PASSWORD).andExpect(status().isTooManyRequests());
        clock.advance(Duration.ofHours(1));
        unclaim(owner, "sai-mat-khau").andExpect(status().isBadRequest());   // hết khóa thì có đủ 3 lần mới
        unclaim(owner, PASSWORD).andExpect(status().isNoContent());
    }

    @Test
    void correct_password_resets_the_count() throws Exception {
        for (int round = 0; round < 3; round++) {
            unclaim(owner, "sai-mat-khau").andExpect(status().isBadRequest());
            unclaim(owner, "sai-mat-khau").andExpect(status().isBadRequest());
            unclaim(owner, PASSWORD).andExpect(status().isNoContent());
            claim(owner, PIN).andExpect(status().isOk());
        }
        assertTrue(mailer.takeAll().isEmpty());
    }

    @Test
    void lock_is_stored_in_database_and_covers_every_robot_of_the_account() throws Exception {
        jdbc.update("insert into device(agent_id, name, pin_hash, owner_id, claimed_at, created_at) "
                + "values (777, 'Hai', 'x', ?, now(), now())", owner);
        lock();
        assertNotNull(jdbc.queryForObject("select password_locked_until from app_user where id = ?", Object.class, owner));
        mvc.perform(post("/api/v1/devices/777/unclaim").header("Authorization", bearer(owner))
                .contentType("application/json").content("{\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void login_and_reading_still_work_while_locked() throws Exception {
        lock();
        login(EMAIL, PASSWORD).andExpect(status().isOk());
        mvc.perform(get("/api/v1/devices").header("Authorization", bearer(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void password_reset_by_email_unlocks() throws Exception {
        lock();
        mailer.takeAll();
        reset(EMAIL, codeFor("password", EMAIL), "mat-khau-moi").andExpect(status().isNoContent());
        unclaim(owner, "mat-khau-moi").andExpect(status().isNoContent());
    }

    @Test
    void robot_of_someone_else_never_touches_the_password_count() throws Exception {
        long other = createUser("b@example.com");
        for (int i = 0; i < 5; i++) unclaim(other, "sai-mat-khau").andExpect(status().isNotFound());
        assertEquals(0, jdbc.queryForObject("select wrong_password_count from app_user where id = ?", Integer.class, other));
        assertTrue(mailer.takeAll().isEmpty());
    }

    @Test
    void twenty_parallel_wrong_passwords_lock_once() throws Exception {
        var codes = together(Collections.nCopies(20, () -> unclaim(owner, "sai-mat-khau")));
        assertEquals(2, Collections.frequency(codes, 400), codes::toString);
        assertEquals(18, Collections.frequency(codes, 429), codes::toString);
        assertEquals(1, mailer.takeAll().size());
    }
}
