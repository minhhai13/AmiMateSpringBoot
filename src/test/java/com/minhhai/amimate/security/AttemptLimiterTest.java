package com.minhhai.amimate.security;

import com.minhhai.amimate.security.AttemptLimiter.Limit;
import com.minhhai.amimate.support.MutableClock;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class AttemptLimiterTest {
    private static final Duration WINDOW = Duration.ofMinutes(15);
    private final MutableClock clock = new MutableClock();
    private final AttemptLimiter limiter = new AttemptLimiter(clock);

    private boolean use(String... keys) {
        return limiter.tryUse(java.util.Arrays.stream(keys).map(k -> new Limit(k, 5, WINDOW)).toList()).isZero();
    }

    @Test
    void sixth_attempt_is_blocked_until_window_passes() {
        for (int i = 0; i < 5; i++) assertTrue(use("a"));
        Duration wait = limiter.tryUse(List.of(new Limit("a", 5, WINDOW)));
        assertTrue(wait.compareTo(Duration.ofMinutes(14)) > 0 && wait.compareTo(WINDOW) <= 0, wait::toString);
        clock.advance(WINDOW);
        assertTrue(use("a"));
    }

    @Test
    void keys_do_not_affect_each_other() {
        for (int i = 0; i < 6; i++) use("a");
        assertTrue(use("b"));
    }

    @Test
    void blocked_attempt_uses_no_other_limit() {
        for (int i = 0; i < 5; i++) assertTrue(use("a"));
        for (int i = 0; i < 20; i++) assertFalse(use("b", "a"));
        for (int i = 0; i < 5; i++) assertTrue(use("b"));
    }

    @Test
    void give_back_and_clear() {
        for (int i = 0; i < 5; i++) use("a");
        limiter.giveBack("a");
        assertTrue(use("a"));
        assertFalse(use("a"));
        limiter.clear("a");
        assertTrue(use("a"));
        limiter.giveBack("khong-co");
    }

    @Test
    void parallel_attempts_cannot_pass_the_limit() {
        var passed = new AtomicInteger();
        IntStream.range(0, 200).parallel().forEach(i -> {
            if (use("a")) passed.incrementAndGet();
        });
        assertEquals(5, passed.get());
    }

    @Test
    void memory_is_bounded() {
        for (int i = 0; i < AttemptLimiter.MAX_KEYS + 500; i++) use("k" + i);
        assertEquals(AttemptLimiter.MAX_KEYS, limiter.size());
        clock.advance(WINDOW);
        use("moi");
        assertEquals(1, limiter.size());
    }
}
