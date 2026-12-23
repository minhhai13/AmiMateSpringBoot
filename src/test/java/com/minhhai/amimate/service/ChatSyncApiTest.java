package com.minhhai.amimate.service;

import com.minhhai.amimate.integration.xiaozhi.XiaozhiClient;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.BadData;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.TokenRejected;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.Unavailable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.util.HashSet;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(OutputCaptureExtension.class)
class ChatSyncApiTest extends DeviceApiTestBase {
    @Autowired private ChatSyncService syncService;
    private long owner;

    @BeforeEach
    void setUp() throws Exception {
        owner = createUser("a@example.com");
        createDevice();
        claim(owner, PIN).andExpect(status().isOk());
    }

    private ResultActions callSync(long userId, String query) throws Exception {
        return mvc.perform(post("/api/v1/devices/" + AGENT + "/sync" + query).header("Authorization", bearer(userId)));
    }

    /** Đồng bộ tay sau khi hết giới hạn 10 giây, và kiểm tra số request cùng trạng thái. */
    private ResultActions sync(int requests, String status) throws Exception {
        clock.advance(Duration.ofSeconds(11));
        xiaozhi.takeRequests();
        var result = callSync(owner, "").andExpect(status().isOk()).andExpect(jsonPath("$.status").value(status));
        assertEquals(requests, xiaozhi.takeRequests());
        return result;
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }

    @Test
    void first_sync_of_21_chats_uses_22_requests() throws Exception {
        xiaozhi.addChats(AGENT, 1, 21, 6);
        sync(22, "UPDATED")
                .andExpect(jsonPath("$.newChats").value(21))
                .andExpect(jsonPath("$.pendingChats").value(0))
                .andExpect(jsonPath("$.chats.items.length()").value(21))
                .andExpect(jsonPath("$.chats.items[0].chatId").value(21))
                .andExpect(jsonPath("$.chats.items[0].title").value("Chat 21"))
                .andExpect(jsonPath("$.chats.items[0].messageCount").value(6))
                .andExpect(jsonPath("$.chats.hasMore").value(false))
                .andExpect(jsonPath("$.length()").value(4));
        assertEquals(126, count("chat_message"));
    }

    @Test
    void nothing_new_uses_1_request_and_returns_NO_CHANGE() throws Exception {
        sync(1, "NO_CHANGE").andExpect(jsonPath("$.chats.items.length()").value(0));
        xiaozhi.addChats(AGENT, 1, 3, 2);
        sync(4, "UPDATED");
        sync(1, "NO_CHANGE").andExpect(jsonPath("$.newChats").value(0))
                .andExpect(jsonPath("$.chats.items.length()").value(3));
    }

    @Test
    void two_new_chats_use_3_requests_and_return_UPDATED() throws Exception {
        xiaozhi.addChats(AGENT, 1, 3, 2);
        sync(4, "UPDATED");
        xiaozhi.addChats(AGENT, 4, 5, 2);
        sync(3, "UPDATED").andExpect(jsonPath("$.newChats").value(2));
    }

    @Test
    void one_failing_chat_returns_PARTIAL_and_next_sync_repairs_it() throws Exception {
        xiaozhi.addChats(AGENT, 1, 3, 2);
        xiaozhi.failChat(2, new Unavailable());
        sync(4, "PARTIAL").andExpect(jsonPath("$.newChats").value(3)).andExpect(jsonPath("$.pendingChats").value(1))
                .andExpect(jsonPath("$.chats.items[1].chatId").value(2))
                .andExpect(jsonPath("$.chats.items[1].messageCount").isEmpty());
        assertEquals(4, count("chat_message"));
        xiaozhi.failChat(2, null);
        sync(2, "UPDATED").andExpect(jsonPath("$.newChats").value(0)).andExpect(jsonPath("$.pendingChats").value(0));
        assertEquals(6, count("chat_message"));
    }

    @Test
    void unexpected_error_in_one_chat_does_not_break_the_others() throws Exception {
        xiaozhi.addChats(AGENT, 1, 3, 2);
        xiaozhi.failChat(2, new IllegalStateException("bug"));
        sync(4, "PARTIAL").andExpect(jsonPath("$.pendingChats").value(1));
    }

    @Test
    void list_failure_writes_nothing_and_returns_502() throws Exception {
        xiaozhi.addChats(AGENT, 1, 150, 1);
        for (var error : new RuntimeException[]{new Unavailable(), new BadData()}) {
            clock.advance(Duration.ofSeconds(11));
            xiaozhi.onRequest((isList, id, page) -> {
                if (isList && page == 2) throw error;
            });
            callSync(owner, "").andExpect(status().isBadGateway());
            assertEquals(0, count("chat_session"));
        }
        xiaozhi.takeRequests();
        callSync(owner, "").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COOLDOWN"));
        assertEquals(0, xiaozhi.takeRequests());   // lần lỗi vẫn tính giới hạn 10 giây
        xiaozhi.onRequest(null);
        sync(152, "UPDATED");
    }

    @Test
    void grown_chat_is_reloaded_exactly_once(CapturedOutput output) throws Exception {
        xiaozhi.addChats(AGENT, 1, 3, 4);
        sync(4, "UPDATED");
        xiaozhi.grow(2, 3);
        sync(2, "UPDATED").andExpect(jsonPath("$.newChats").value(0))
                .andExpect(jsonPath("$.chats.items[1].messageCount").value(7));
        sync(1, "NO_CHANGE");
        sync(1, "NO_CHANGE");
        assertEquals(15, count("chat_message"));
        assertTrue(output.getAll().lines().anyMatch(l -> l.contains("WARN") && l.contains("chatId=2")
                && l.contains("5") && l.contains("8")));
        assertFalse(output.getAll().contains("Tin 1"));
    }

    @Test
    void chat_that_never_matches_stops_after_5_syncs_and_is_not_pending() throws Exception {
        xiaozhi.addChat(AGENT, 1, 4);
        xiaozhi.setWrongTotal(1, 5);
        for (int i = 1; i <= 4; i++) sync(2, "PARTIAL").andExpect(jsonPath("$.pendingChats").value(1));
        sync(2, "NO_CHANGE").andExpect(jsonPath("$.pendingChats").value(0));
        for (int i = 6; i <= 8; i++) sync(1, "NO_CHANGE").andExpect(jsonPath("$.pendingChats").value(0));
    }

    @Test
    void network_errors_never_stop_auto_loading() throws Exception {
        xiaozhi.addChat(AGENT, 1, 4);
        xiaozhi.failChat(1, new Unavailable());
        for (int i = 1; i <= 7; i++) sync(2, "PARTIAL");
    }

    @Test
    void stopped_chat_is_tried_again_when_its_msg_count_changes() throws Exception {
        xiaozhi.addChat(AGENT, 1, 4);
        xiaozhi.setWrongTotal(1, 5);
        for (int i = 1; i <= 4; i++) sync(2, "PARTIAL");
        sync(2, "NO_CHANGE");
        sync(1, "NO_CHANGE");
        xiaozhi.setWrongTotal(1, null);
        xiaozhi.grow(1, 1);
        sync(2, "UPDATED").andExpect(jsonPath("$.chats.items[0].messageCount").value(5));
    }

    @Test
    void two_phones_at_once_second_gets_COOLDOWN_with_chats() throws Exception {
        xiaozhi.addChats(AGENT, 1, 2, 2);
        sync(3, "UPDATED");
        xiaozhi.addChat(AGENT, 3, 2);
        clock.advance(Duration.ofMinutes(6));
        var listing = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        xiaozhi.onRequest((isList, id, page) -> {
            listing.countDown();
            assertTrue(release.await(10, TimeUnit.SECONDS));
        });
        try (var pool = Executors.newSingleThreadExecutor()) {
            var first = pool.submit(() -> callSync(owner, "").andReturn().getResponse().getContentAsString());
            assertTrue(listing.await(10, TimeUnit.SECONDS));
            for (String query : new String[]{"", "?auto=true"}) {
                callSync(owner, query).andExpect(status().isOk())
                        .andExpect(jsonPath("$.status").value("COOLDOWN"))
                        .andExpect(jsonPath("$.newChats").value(0))
                        .andExpect(jsonPath("$.chats.items.length()").value(2));
            }
            release.countDown();
            assertTrue(first.get().contains("UPDATED"));
        }
        assertEquals(2, xiaozhi.takeRequests());
    }

    @Test
    void auto_sync_is_limited_to_5_minutes_and_manual_to_10_seconds() throws Exception {
        callSync(owner, "?auto=true").andExpect(jsonPath("$.status").value("NO_CHANGE"));
        clock.advance(Duration.ofSeconds(290));
        callSync(owner, "?auto=true").andExpect(jsonPath("$.status").value("COOLDOWN"));
        callSync(owner, "").andExpect(jsonPath("$.status").value("NO_CHANGE"));
        callSync(owner, "").andExpect(jsonPath("$.status").value("COOLDOWN"));
        assertEquals(2, xiaozhi.takeRequests());
    }

    @Test
    void rejected_token_returns_503_never_401_and_stops_remaining_chats() throws Exception {
        xiaozhi.addChats(AGENT, 1, 40, 2);
        xiaozhi.failList(new TokenRejected());
        callSync(owner, "").andExpect(status().isServiceUnavailable());
        xiaozhi.failList(null);
        xiaozhi.onRequest((isList, id, page) -> {
            if (!isList) throw new TokenRejected();
        });
        clock.advance(Duration.ofSeconds(11));
        xiaozhi.takeRequests();
        callSync(owner, "").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PARTIAL"))
                .andExpect(jsonPath("$.pendingChats").value(40));
        assertTrue(xiaozhi.takeRequests() <= 1 + 4);   // tối đa 4 chat đang chạy khi token bị từ chối
    }

    @Test
    void slow_xiaozhi_whole_sync_stays_under_15_seconds() throws Exception {
        xiaozhi.addChats(AGENT, 1, 30, 2);
        xiaozhi.onRequest((isList, id, page) -> Thread.sleep(3900));
        long start = System.nanoTime();
        callSync(owner, "").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PARTIAL"));
        double seconds = (System.nanoTime() - start) / 1e9;
        assertTrue(seconds < 15, "mất " + seconds + " giây");
        xiaozhi.onRequest(null);
        clock.advance(Duration.ofSeconds(11));
        callSync(owner, "").andExpect(jsonPath("$.status").value("UPDATED"))
                .andExpect(jsonPath("$.pendingChats").value(0));
        assertEquals(60, count("chat_message"));
    }

    @Test
    void big_first_sync_of_one_robot_does_not_hold_up_another() throws Exception {
        jdbc.update("""
                insert into device(agent_id, name, pin_hash, owner_id, created_at)
                values (5, 'B', 'x', ?, now())""", owner);
        xiaozhi.addChats(AGENT, 1, 200, 1);
        xiaozhi.addChats(5, 1001, 1002, 1);
        var slots = new Semaphore(4, true);   // như giới hạn 4 request của client thật
        var loading = new CountDownLatch(8);
        xiaozhi.onRequest((isList, id, page) -> {
            slots.acquire();
            Thread.sleep(100);
            slots.release();
            loading.countDown();
        });
        try (var pool = Executors.newSingleThreadExecutor()) {
            var big = pool.submit(() -> callSync(owner, "").andReturn().getResponse().getContentAsString());
            assertTrue(loading.await(10, TimeUnit.SECONDS));
            long start = System.nanoTime();
            var small = syncService.sync(owner, 5, false);
            double seconds = (System.nanoTime() - start) / 1e9;
            assertEquals(2, small.newChats());
            assertEquals(0, small.pendingChats());
            assertTrue(seconds < 2, "mất " + seconds + " giây");
            assertFalse(big.isDone());
            assertTrue(big.get().contains("UPDATED"));
        }
    }

    @Test
    void after_the_deadline_remaining_chats_are_left_alone(CapturedOutput output) throws Exception {
        xiaozhi.addChats(AGENT, 1, 200, 1);
        xiaozhi.onRequest((isList, id, page) -> {
            if (id == 200 && !isList) clock.advance(Duration.ofSeconds(9));
        });
        callSync(owner, "").andExpect(jsonPath("$.status").value("PARTIAL"));
        assertTrue(output.getAll().lines().filter(l -> l.contains("Chưa tải được chat")).count() <= 4);
    }

    @Test
    void random_histories_never_lose_messages() {
        long seed = 20261223;
        for (int h = 0; h < 300; h++) {
            var random = new Random(seed + h);
            long agent = 10_000 + h;
            jdbc.update("""
                    insert into device(agent_id, name, pin_hash, owner_id, created_at)
                    values (?, 'x', 'x', ?, now())""", agent, owner);
            // Lịch sử "nhiều chat" thử lật trang danh sách; lịch sử "lớn dần" thử số tin thay đổi.
            boolean manyChats = h % 10 == 0;
            long[] next = {h * 10_000L + 1};
            add(random, agent, next, manyChats ? 80 + random.nextInt(180) : random.nextInt(12), manyChats);

            for (int step = 0; step < 4; step++) {
                int round = step;
                xiaozhi.onRequest((isList, id, page) -> {
                    // Số ngẫu nhiên theo từng request, để thứ tự luồng không làm đổi kết quả của seed.
                    var own = new Random(Objects.hash(seed, agent, round, isList, id, page) * 31L);
                    synchronized (random) {
                        int dice = own.nextInt(100);
                        if (dice < 12) throw new Unavailable();
                        if (dice < 18) mutate(own, agent, next, manyChats);
                        // Nguy hiểm nhất: thứ vừa đọc bị xóa giữa hai trang, làm phần sau bị kéo lên.
                        if (page > 1 && dice >= 60) {
                            if (isList) xiaozhi.deleteChat(xiaozhi.chatIds(agent).get(own.nextInt(50)));
                            else xiaozhi.deleteFirstMessage(id);
                        }
                    }
                });
                trySync(agent);
                xiaozhi.onRequest(null);
                add(random, agent, next, manyChats && step < 3 ? 130 : random.nextInt(8), manyChats);
                mutate(random, agent, next, manyChats);
            }
            trySync(agent);
            assertNothingMissing(agent, "lịch sử " + h);
        }
    }

    private void trySync(long agent) {
        clock.advance(Duration.ofSeconds(11));
        try {
            syncService.sync(owner, agent, false);
        } catch (Unavailable expected) {
            // danh sách lỗi: lần sau làm lại
        }
    }

    private void add(Random random, long agent, long[] next, int chats, boolean manyChats) {
        for (int i = 0; i < chats; i++) {
            int size = random.nextInt(40) == 0 ? 90 + random.nextInt(150) : 1 + random.nextInt(manyChats ? 2 : 12);
            xiaozhi.addChat(agent, next[0]++, size);
        }
    }

    private void mutate(Random random, long agent, long[] next, boolean manyChats) {
        var ids = xiaozhi.chatIds(agent);
        if (ids.isEmpty()) return;
        long id = ids.get(random.nextInt(Math.min(20, ids.size())));
        switch (random.nextInt(4)) {
            case 0 -> xiaozhi.addChat(agent, next[0]++, 2);
            case 1 -> xiaozhi.deleteChat(ids.get(random.nextInt(ids.size())));
            case 2 -> {
                if (xiaozhi.messagesOf(id).size() > 1) xiaozhi.deleteFirstMessage(id);
            }
            default -> {
                if (!manyChats) xiaozhi.grow(id, 1 + random.nextInt(3));
            }
        }
    }

    private void assertNothingMissing(long agent, String history) {
        Set<String> saved = new HashSet<>(jdbc.queryForList("""
                select s.xiaozhi_chat_id || ':' || m.xiaozhi_message_id || ':' || m.content
                from chat_message m join chat_session s on s.id = m.session_id
                join device d on d.id = s.device_id where d.agent_id = ?""", String.class, agent));
        for (long chatId : xiaozhi.chatIds(agent)) {
            for (XiaozhiClient.Message m : xiaozhi.messagesOf(chatId)) {
                assertTrue(saved.contains(chatId + ":" + m.id() + ":" + m.content()),
                        history + " thiếu tin " + m.id() + " của chat " + chatId);
            }
        }
    }

    @Test
    void sync_other_users_device_returns_404_and_calls_nothing() throws Exception {
        xiaozhi.addChat(AGENT, 1, 2);
        callSync(createUser("b@example.com"), "").andExpect(status().isNotFound());
        assertEquals(0, xiaozhi.takeRequests());
        mvc.perform(post("/api/v1/devices/{id}/sync", AGENT)).andExpect(status().isUnauthorized());
        callSync(owner, "?auto=x").andExpect(status().isBadRequest());
    }
}
