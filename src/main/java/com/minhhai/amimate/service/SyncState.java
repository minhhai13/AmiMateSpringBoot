package com.minhhai.amimate.service;

import com.minhhai.amimate.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Giới hạn thời gian và bộ đếm, chỉ nằm trong RAM: restart làm mất các giá trị này nhưng không mất dữ liệu. */
@Component
class SyncState {
    private static final Duration AUTO_LIMIT = Duration.ofMinutes(5);
    private static final Duration REOPEN_LIMIT = Duration.ofSeconds(3);
    private static final int MAX_BAD_DATA = 5;

    private record ListSync(Instant startedAt, boolean running, boolean erasing) {}

    private record OpenFailure(Instant at, ApiException error) {}

    private final Clock clock;
    private final Duration manualLimit;
    private final Map<Long, ListSync> listSyncs = new ConcurrentHashMap<>();
    private final Map<Long, Integer> badData = new ConcurrentHashMap<>();
    private final Map<Long, OpenFailure> openFailures = new ConcurrentHashMap<>();

    SyncState(Clock clock, @Value("${xiaozhi.sync.cooldown-seconds}") long manualLimitSeconds) {
        this.clock = clock;
        this.manualLimit = Duration.ofSeconds(manualLimitSeconds);
    }

    /** Giới hạn tính từ lúc bắt đầu lần gần nhất, dù tay hay tự động, thành công hay lỗi. */
    boolean tryStartList(long deviceId, boolean auto) {
        Instant now = clock.instant();
        Duration limit = auto ? AUTO_LIMIT : manualLimit;
        ListSync mine = new ListSync(now, true, false);
        return listSyncs.compute(deviceId, (id, last) ->
                last != null && (last.running() || now.isBefore(last.startedAt().plus(limit))) ? last : mine) == mine;
    }

    /** Giữ robot để xóa dữ liệu; false nếu đang có lượt đồng bộ hoặc lượt xóa khác. Trong lúc giữ, đồng bộ bị từ chối. */
    boolean tryStartErase(long deviceId) {
        var started = new AtomicBoolean();
        listSyncs.compute(deviceId, (id, last) -> {
            if (last != null && last.running()) return last;
            started.set(true);
            return new ListSync(last == null ? Instant.EPOCH : last.startedAt(), true, true);
        });
        return started.get();
    }

    boolean isErasing(long deviceId) {
        ListSync last = listSyncs.get(deviceId);
        return last != null && last.running() && last.erasing();
    }

    /** Kết thúc lượt đồng bộ hoặc lượt xóa. */
    void finish(long deviceId) {
        listSyncs.computeIfPresent(deviceId, (id, last) -> new ListSync(last.startedAt(), false, false));
    }

    void recordBadData(long sessionId) {
        badData.merge(sessionId, 1, Integer::sum);
    }

    void clearBadData(long sessionId) {
        badData.remove(sessionId);
    }

    boolean mayAutoLoad(long sessionId) {
        return badData.getOrDefault(sessionId, 0) < MAX_BAD_DATA;
    }

    /** Lỗi của lần mở vừa rồi nếu chưa quá 3 giây; null nghĩa là được thử lại. */
    ApiException recentOpenFailure(long sessionId) {
        OpenFailure last = openFailures.get(sessionId);
        return last != null && clock.instant().isBefore(last.at().plus(REOPEN_LIMIT)) ? last.error() : null;
    }

    void recordOpenFailure(long sessionId, ApiException error) {
        openFailures.put(sessionId, new OpenFailure(clock.instant(), error));
    }
}
