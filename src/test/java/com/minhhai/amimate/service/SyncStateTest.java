package com.minhhai.amimate.service;

import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.Unavailable;
import com.minhhai.amimate.support.MutableClock;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class SyncStateTest {
    private final MutableClock clock = new MutableClock();
    private final SyncState state = new SyncState(clock, 10);

    private void syncOnce(boolean auto) {
        assertTrue(state.tryStartList(1, auto));
        state.finishList(1);
    }

    @Test
    void manual_limit_10_seconds_auto_limit_5_minutes_shared_timestamp() {
        syncOnce(true);
        assertFalse(state.tryStartList(1, false));
        clock.advance(Duration.ofSeconds(9));
        assertFalse(state.tryStartList(1, false));
        clock.advance(Duration.ofSeconds(1));
        syncOnce(false);

        clock.advance(Duration.ofSeconds(299));     // tính từ lần đồng bộ tay, không phải từ lần tự động
        assertFalse(state.tryStartList(1, true));
        clock.advance(Duration.ofSeconds(1));
        syncOnce(true);
        assertTrue(state.tryStartList(2, true));    // robot khác không bị ảnh hưởng
    }

    @Test
    void running_sync_blocks_second_one_and_failure_still_counts() {
        assertTrue(state.tryStartList(1, false));
        clock.advance(Duration.ofMinutes(10));
        assertFalse(state.tryStartList(1, false));
        assertFalse(state.tryStartList(1, true));
        state.finishList(1);
        syncOnce(false);
        assertFalse(state.tryStartList(1, false));
    }

    @Test
    void fifth_bad_data_stops_auto_loading() {
        for (int i = 0; i < 4; i++) state.recordBadData(7);
        assertTrue(state.mayAutoLoad(7));
        state.recordBadData(7);
        assertFalse(state.mayAutoLoad(7));
        assertTrue(state.mayAutoLoad(8));
        state.clearBadData(7);
        assertTrue(state.mayAutoLoad(7));
    }

    @Test
    void open_failure_blocks_for_3_seconds() {
        var error = new Unavailable();
        assertNull(state.recentOpenFailure(7));
        state.recordOpenFailure(7, error);
        assertSame(error, state.recentOpenFailure(7));
        assertNull(state.recentOpenFailure(8));
        clock.advance(Duration.ofSeconds(3));
        assertNull(state.recentOpenFailure(7));
    }
}
