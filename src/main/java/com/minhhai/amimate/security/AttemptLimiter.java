package com.minhhai.amimate.security;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Đếm số lần thử trong từng khoảng thời gian. Chỉ nằm trong RAM: restart thì đếm lại từ đầu.
 * Lượt thử được tính trước khi làm, để nhiều request cùng lúc không cùng lọt qua giới hạn.
 */
@Component
public class AttemptLimiter {
    static final int MAX_KEYS = 10_000;

    public record Limit(String key, int max, Duration window) {}

    private record Used(int count, Instant endsAt) {}

    private final Clock clock;
    /** Theo thứ tự thêm vào, để khi đầy thì bỏ khóa cũ nhất. */
    private final Map<String, Used> used = new LinkedHashMap<>();

    public AttemptLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * Tính một lượt cho mọi giới hạn, hoặc không tính cho giới hạn nào.
     *
     * @return thời gian phải chờ; bằng 0 nghĩa là được phép
     */
    public synchronized Duration tryUse(List<Limit> limits) {
        Instant now = clock.instant();
        Duration wait = Duration.ZERO;
        for (Limit limit : limits) {
            Used u = current(limit.key(), now);
            if (u != null && u.count() >= limit.max()) {
                Duration left = Duration.between(now, u.endsAt());
                if (left.compareTo(wait) > 0) wait = left;
            }
        }
        if (!wait.isZero()) return wait;
        for (Limit limit : limits) {
            Used u = current(limit.key(), now);
            if (u == null) {
                makeRoom(now);
                used.put(limit.key(), new Used(1, now.plus(limit.window())));
            } else {
                used.put(limit.key(), new Used(u.count() + 1, u.endsAt()));
            }
        }
        return Duration.ZERO;
    }

    /** Trả lại một lượt, khi hóa ra lượt đó không đáng tính. */
    public synchronized void giveBack(String key) {
        used.computeIfPresent(key, (k, u) -> u.count() <= 1 ? null : new Used(u.count() - 1, u.endsAt()));
    }

    public synchronized void clear(String key) {
        used.remove(key);
    }

    /** Chỉ dùng cho test. */
    public synchronized void clearAll() {
        used.clear();
    }

    synchronized int size() {
        return used.size();
    }

    private Used current(String key, Instant now) {
        Used u = used.get(key);
        if (u != null && !now.isBefore(u.endsAt())) {
            used.remove(key);
            return null;
        }
        return u;
    }

    private void makeRoom(Instant now) {
        if (used.size() < MAX_KEYS) return;
        used.values().removeIf(u -> !now.isBefore(u.endsAt()));
        if (used.size() >= MAX_KEYS) used.remove(used.keySet().iterator().next());
    }
}
