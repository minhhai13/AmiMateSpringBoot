package com.minhhai.amimate.service;

import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.BadData;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.TokenRejected;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.Unavailable;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Gỡ robot kèm xóa chat và trí nhớ. */
class EraseHistoryApiTest extends EraseApiTestBase {
    @Autowired private SyncState state;

    private void assertStillOwnedWithHistory(int chats) {
        assertEquals(owner, device().get("owner_id"));
        assertEquals(chats, count("chat_session"));
    }

    @Test
    void delete_removes_remote_and_local_then_unclaims() throws Exception {
        xiaozhi.addChats(AGENT, 1, 21, 4);
        xiaozhi.addMemories(AGENT, 901L, 902L, 903L);
        sync(owner, AGENT).andExpect(status().isOk());
        xiaozhi.addChat(AGENT, 22, 4);   // chưa đồng bộ về
        Object pin = device().get("pin_hash");

        erase(owner, PASSWORD).andExpect(status().isOk())
                .andExpect(jsonPath("$.done").value(true)).andExpect(jsonPath("$.remaining").value(0));

        assertEquals(List.of(), xiaozhi.chatIds(AGENT));
        assertEquals(List.of(), xiaozhi.memoryIds(AGENT));
        assertEquals(0, count("chat_session"));
        assertEquals(0, count("chat_message"));
        assertNull(device().get("owner_id"));
        assertEquals("AmiMate Robot", device().get("name"));
        assertNull(device().get("claimed_at"));
        assertEquals(pin, device().get("pin_hash"));

        long next = createUser("b@example.com");
        claim(next, PIN).andExpect(status().isOk());
        sync(next, AGENT).andExpect(jsonPath("$.chats.items.length()").value(0));
        erase(owner, PASSWORD).andExpect(status().isNotFound());   // bấm lại sau khi đã xong
    }

    @Test
    void chats_are_deleted_before_memories() throws Exception {
        xiaozhi.addChats(AGENT, 1, 5, 2);
        xiaozhi.addMemories(AGENT, 901L, 902L);
        List<Long> order = java.util.Collections.synchronizedList(new ArrayList<>());
        xiaozhi.onDelete(order::add);
        erase(owner, PASSWORD).andExpect(jsonPath("$.done").value(true));
        assertEquals(7, order.size());
        assertTrue(order.subList(0, 5).stream().allMatch(id -> id <= 5), order::toString);
    }

    @Test
    void keep_or_missing_choice_makes_no_xiaozhi_request() throws Exception {
        xiaozhi.addChats(AGENT, 1, 3, 2);
        sync(owner, AGENT);
        xiaozhi.takeRequests();
        unclaim(owner, PASSWORD).andExpect(status().isNoContent());   // app cũ không gửi deleteHistory
        assertEquals(0, xiaozhi.takeRequests());
        assertEquals(3, count("chat_session"));
        assertEquals(3, xiaozhi.chatIds(AGENT).size());
    }

    @Test
    void network_loss_halfway_keeps_everything_then_retry_finishes() throws Exception {
        xiaozhi.addChats(AGENT, 1, 30, 2);
        xiaozhi.addMemories(AGENT, 901L);
        sync(owner, AGENT);
        var deleted = new AtomicInteger();
        xiaozhi.onDelete(id -> {
            if (deleted.incrementAndGet() > 10) throw new Unavailable();
        });
        erase(owner, PASSWORD).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.detail").value("Chưa xóa xong. Vui lòng thử lại."));
        assertStillOwnedWithHistory(30);
        assertEquals(20, xiaozhi.chatIds(AGENT).size());

        xiaozhi.onDelete(null);
        erase(owner, PASSWORD).andExpect(jsonPath("$.done").value(true));
        assertEquals(0, count("chat_session"));
        assertNull(device().get("owner_id"));
    }

    @Test
    void expired_token_and_memory_failure_keep_the_owner() throws Exception {
        xiaozhi.addChat(AGENT, 1, 2);
        xiaozhi.addMemories(AGENT, 901L);
        sync(owner, AGENT);
        xiaozhi.failList(new TokenRejected());
        erase(owner, PASSWORD).andExpect(status().isServiceUnavailable());
        xiaozhi.failList(null);

        xiaozhi.onDelete(id -> {
            if (id == 901) throw new Unavailable();
        });
        erase(owner, PASSWORD).andExpect(status().isBadGateway());
        assertStillOwnedWithHistory(1);
    }

    @Test
    void item_that_never_disappears_is_an_error_not_an_endless_loop() throws Exception {
        xiaozhi.addChats(AGENT, 1, 3, 2);
        xiaozhi.onDelete(id -> {
            if (id == 2) throw new BadData();
        });
        xiaozhi.takeRequests();
        erase(owner, PASSWORD).andExpect(status().isBadGateway());
        assertTrue(xiaozhi.takeRequests() < 12);
        assertEquals(List.of(2L), xiaozhi.chatIds(AGENT));
        assertEquals(owner, device().get("owner_id"));
    }

    @Test
    void chat_already_gone_on_xiaozhi_does_not_stop_the_deletion() throws Exception {
        xiaozhi.addChats(AGENT, 1, 3, 2);
        xiaozhi.onDelete(id -> {
            if (id == 2) {
                xiaozhi.deleteChat(2);
                throw new BadData();
            }
        });
        erase(owner, PASSWORD).andExpect(jsonPath("$.done").value(true));
    }

    @Test
    void many_chats_finish_over_several_calls_with_decreasing_count() throws Exception {
        xiaozhi.addChats(AGENT, 1, 250, 1);
        xiaozhi.addMemories(AGENT, 901L, 902L);
        xiaozhi.onDelete(id -> clock.advance(Duration.ofMillis(60)));
        int last = Integer.MAX_VALUE;
        int calls = 0;
        while (true) {
            String body = erase(owner, PASSWORD).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            calls++;
            int remaining = JsonPath.read(body, "$.remaining");
            assertTrue(remaining < last, remaining + " sau " + last);
            last = remaining;
            if ((boolean) JsonPath.read(body, "$.done")) break;
            assertEquals(owner, device().get("owner_id"));
        }
        assertTrue(calls >= 3 && calls < 10, "số lượt " + calls);
        assertNull(device().get("owner_id"));
        assertEquals(List.of(), xiaozhi.memoryIds(AGENT));
    }

    @Test
    void chat_created_while_erasing_is_deleted_too() throws Exception {
        xiaozhi.addChats(AGENT, 1, 3, 2);
        xiaozhi.addMemories(AGENT, 901L);
        var once = new AtomicBoolean();
        xiaozhi.onDelete(id -> {
            if (id == 901 && once.compareAndSet(false, true)) xiaozhi.addChat(AGENT, 50, 2);
        });
        erase(owner, PASSWORD).andExpect(jsonPath("$.done").value(true));
        assertEquals(List.of(), xiaozhi.chatIds(AGENT));
    }

    @Test
    void sync_and_opening_a_chat_during_erase_are_harmless() throws Exception {
        xiaozhi.addChats(AGENT, 1, 2, 2);
        xiaozhi.failChat(1, new Unavailable());
        sync(owner, AGENT);   // chat 1 chưa có nội dung
        xiaozhi.failChat(1, null);
        var arrived = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        xiaozhi.onDelete(id -> {
            arrived.countDown();
            try {
                assertTrue(release.await(10, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        try (var pool = Executors.newSingleThreadExecutor()) {
            var erasing = pool.submit(() -> erase(owner, PASSWORD).andReturn().getResponse().getContentAsString());
            assertTrue(arrived.await(10, TimeUnit.SECONDS));
            xiaozhi.takeRequests();
            syncNow(owner, AGENT).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COOLDOWN"));
            open(owner, 1).andExpect(status().isConflict());
            open(owner, 2).andExpect(status().isOk());
            assertEquals(0, xiaozhi.takeRequests());
            release.countDown();
            assertTrue(erasing.get().contains("\"done\":true"));
        }
        open(owner, 1).andExpect(status().isNotFound());
    }

    @Test
    void erase_waits_for_a_running_sync_or_says_busy() throws Exception {
        long id = ((Number) device().get("id")).longValue();
        assertTrue(state.tryStartErase(id));
        erase(owner, PASSWORD).andExpect(status().isConflict());
        try (var pool = Executors.newSingleThreadExecutor()) {
            var erasing = pool.submit(() -> erase(owner, PASSWORD).andReturn().getResponse().getStatus());
            Thread.sleep(500);
            state.finish(id);
            assertEquals(200, erasing.get());
        }
    }

    @Test
    void chat_loading_when_erase_starts_leaves_nothing_behind() throws Exception {
        xiaozhi.addChat(AGENT, 1, 4);
        xiaozhi.failChat(1, new Unavailable());
        sync(owner, AGENT);
        xiaozhi.failChat(1, null);
        var arrived = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        xiaozhi.onRequest((isList, id, page) -> {
            if (isList) return;
            arrived.countDown();
            assertTrue(release.await(10, TimeUnit.SECONDS));
        });
        try (var pool = Executors.newSingleThreadExecutor()) {
            var opening = pool.submit(() -> open(owner, 1).andReturn().getResponse().getStatus());
            assertTrue(arrived.await(10, TimeUnit.SECONDS));
            erase(owner, PASSWORD).andExpect(jsonPath("$.done").value(true));
            release.countDown();
            assertEquals(404, opening.get());
        }
        assertEquals(0, count("chat_session"));
        assertEquals(0, count("chat_message"));
    }

    @Test
    void wrong_password_stranger_and_other_robot() throws Exception {
        long other = createUser("b@example.com");
        addSecondRobot(other);
        xiaozhi.addChat(AGENT, 1, 2);
        xiaozhi.addChat(SECOND, 500, 2);
        xiaozhi.addMemories(SECOND, 950L);
        sync(owner, AGENT);
        sync(other, SECOND);
        xiaozhi.takeRequests();
        erase(owner, "sai-mat-khau").andExpect(status().isBadRequest());
        erase(other, PASSWORD).andExpect(status().isNotFound());
        assertEquals(0, xiaozhi.takeRequests());

        erase(owner, PASSWORD).andExpect(jsonPath("$.done").value(true));
        assertEquals(List.of(500L), xiaozhi.chatIds(SECOND));
        assertEquals(List.of(950L), xiaozhi.memoryIds(SECOND));
        assertEquals(1, count("chat_session"));
        assertEquals(2, count("chat_message"));
    }

    /** Chặn lần xóa đầu tiên cho đến khi release; trả về latch báo đã tới. */
    private CountDownLatch holdFirstDelete(CountDownLatch release) {
        var arrived = new CountDownLatch(1);
        xiaozhi.onDelete(id -> {
            arrived.countDown();
            try {
                assertTrue(release.await(10, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        return arrived;
    }

    @Test
    void unclaim_keep_from_another_phone_cannot_interrupt_an_erase() throws Exception {
        xiaozhi.addChats(AGENT, 1, 3, 2);
        sync(owner, AGENT);
        var release = new CountDownLatch(1);
        var arrived = holdFirstDelete(release);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var erasing = pool.submit(() -> erase(owner, PASSWORD).andReturn().getResponse().getContentAsString());
            assertTrue(arrived.await(10, TimeUnit.SECONDS));
            unclaim(owner, PASSWORD).andExpect(status().isConflict());
            release.countDown();
            assertTrue(erasing.get().contains("\"done\":true"));
        }
        assertEquals(0, count("chat_session"));
    }

    @Test
    void erase_that_waited_does_not_touch_the_next_owner() throws Exception {
        long next = createUser("b@example.com");
        long id = ((Number) device().get("id")).longValue();
        assertTrue(state.tryStartErase(id));   // lượt xóa đầu tiên đang giữ robot
        try (var pool = Executors.newFixedThreadPool(2)) {
            var second = pool.submit(() -> erase(owner, PASSWORD).andReturn().getResponse().getStatus());
            var chat = pool.submit(() -> deleteChat(owner, 70).andReturn().getResponse().getStatus());
            Thread.sleep(700);
            jdbc.update("update device set owner_id = ? where agent_id = ?", next, AGENT);
            xiaozhi.addChats(AGENT, 70, 72, 2);
            xiaozhi.addMemories(AGENT, 990L);
            state.finish(id);
            assertEquals(404, second.get());
            assertEquals(404, chat.get());
        }
        assertEquals(3, xiaozhi.chatIds(AGENT).size());
        assertEquals(List.of(990L), xiaozhi.memoryIds(AGENT));
        assertEquals(next, device().get("owner_id"));
    }

    @Test
    void chat_and_memory_with_the_same_id_are_both_deleted() throws Exception {
        xiaozhi.addChat(AGENT, 5, 2);
        xiaozhi.addMemories(AGENT, 5L);
        erase(owner, PASSWORD).andExpect(jsonPath("$.done").value(true));
        assertEquals(List.of(), xiaozhi.memoryIds(AGENT));
    }
}
