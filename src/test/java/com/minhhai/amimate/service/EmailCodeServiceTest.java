package com.minhhai.amimate.service;

import com.minhhai.amimate.PostgresTestBase;
import com.minhhai.amimate.entity.EmailCode.Purpose;
import com.minhhai.amimate.exception.WrongCodeException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

class EmailCodeServiceTest extends PostgresTestBase {
    private static final String EMAIL = "a@example.com";
    @Autowired private EmailCodeService codes;
    @Autowired private TransactionTemplate tx;

    private boolean accepted(Purpose purpose, String code) {
        try {
            codes.consume(EMAIL, purpose, code);
            return true;
        } catch (WrongCodeException e) {
            return false;
        }
    }

    private static String wrong(String code) {
        return AuthApiTestBase.wrong(code);
    }

    @Test
    void code_expires_after_10_minutes() {
        String code = codes.create(EMAIL, Purpose.REGISTER);
        assertTrue(code.matches("\\d{6}"));
        clock.advance(Duration.ofMinutes(10));
        assertFalse(accepted(Purpose.REGISTER, code));

        String next = codes.create(EMAIL, Purpose.REGISTER);
        clock.advance(Duration.ofMinutes(9));
        assertTrue(accepted(Purpose.REGISTER, next));
        assertFalse(accepted(Purpose.REGISTER, next));
    }

    @Test
    void tenth_wrong_attempt_kills_the_code() {
        String code = codes.create(EMAIL, Purpose.REGISTER);
        for (int i = 0; i < 9; i++) assertFalse(accepted(Purpose.REGISTER, wrong(code)));
        assertTrue(accepted(Purpose.REGISTER, code));

        String next = codes.create(EMAIL, Purpose.REGISTER);
        for (int i = 0; i < 10; i++) assertFalse(accepted(Purpose.REGISTER, wrong(next)));
        assertFalse(accepted(Purpose.REGISTER, next));
    }

    @Test
    void new_code_replaces_the_old_one_and_its_wrong_attempts() {
        String old = codes.create(EMAIL, Purpose.REGISTER);
        for (int i = 0; i < 10; i++) accepted(Purpose.REGISTER, wrong(old));
        String next = codes.create(EMAIL, Purpose.REGISTER);
        if (!old.equals(next)) assertFalse(accepted(Purpose.REGISTER, old));
        assertTrue(accepted(Purpose.REGISTER, next));
    }

    @Test
    void register_code_cannot_reset_password() {
        String code = codes.create(EMAIL, Purpose.REGISTER);
        String other = codes.create(EMAIL, Purpose.RESET_PASSWORD);
        if (!code.equals(other)) assertFalse(accepted(Purpose.RESET_PASSWORD, code));
        // Chép hash của mã đăng ký sang mã đặt lại cũng không dùng được.
        jdbc.update("update email_code set code_hash = (select code_hash from email_code where purpose = 'REGISTER')");
        assertFalse(accepted(Purpose.RESET_PASSWORD, code));
        assertTrue(accepted(Purpose.REGISTER, code));
    }

    @Test
    void database_does_not_contain_the_code() {
        String code = codes.create(EMAIL, Purpose.REGISTER);
        assertFalse(jdbc.queryForMap("select * from email_code").get("code_hash").toString().equals(code));
        assertEquals(64, jdbc.queryForObject("select length(code_hash) from email_code", Integer.class));
    }

    @Test
    void twenty_parallel_guesses_are_all_counted() throws Exception {
        String code = codes.create(EMAIL, Purpose.REGISTER);
        try (var pool = Executors.newFixedThreadPool(20)) {
            var results = new ArrayList<Future<Boolean>>();
            for (int i = 0; i < 20; i++) results.add(pool.submit(() -> accepted(Purpose.REGISTER, wrong(code))));
            for (var r : results) assertFalse(r.get());
        }
        assertEquals(10, jdbc.queryForObject("select wrong_attempts from email_code", Integer.class));
        assertFalse(accepted(Purpose.REGISTER, code));
    }

    @Test
    void long_expired_codes_are_removed() {
        codes.create("cu@example.com", Purpose.REGISTER);
        clock.advance(Duration.ofDays(1).plusMinutes(11));
        codes.create(EMAIL, Purpose.REGISTER);
        assertEquals(1, jdbc.queryForObject("select count(*) from email_code", Integer.class));
    }

    @Test
    void correct_code_waits_for_the_attempt_in_progress() throws Exception {
        String code = codes.create(EMAIL, Purpose.REGISTER);
        try (var pool = Executors.newSingleThreadExecutor()) {
            // Một request khác đang dùng chính mã này và chưa xong.
            Future<Boolean> second = tx.execute(s -> {
                jdbc.queryForList("select id from email_code for update");
                var call = pool.submit(() -> accepted(Purpose.REGISTER, code));
                await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(20)).until(() ->
                        jdbc.queryForObject("select count(*) from pg_stat_activity where wait_event_type = 'Lock'",
                                Integer.class) > 0);
                jdbc.update("delete from email_code");
                return call;
            });
            assertFalse(second.get());
        }
    }
}
