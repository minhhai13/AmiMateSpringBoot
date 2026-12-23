package com.minhhai.amimate.service;

import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.TokenRejected;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.Unavailable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OpenChatApiTest extends DeviceApiTestBase {
    private long owner;

    @BeforeEach
    void setUp() throws Exception {
        owner = createUser("a@example.com");
        createDevice();
        claim(owner, PIN).andExpect(status().isOk());
        xiaozhi.addChat(AGENT, 1, 6);
    }

    private ResultActions open(String query) throws Exception {
        return mvc.perform(get("/api/v1/devices/" + AGENT + "/chats/1/messages" + query)
                .header("Authorization", bearer(owner)));
    }

    private ResultActions sync() throws Exception {
        clock.advance(Duration.ofSeconds(11));
        return mvc.perform(post("/api/v1/devices/{id}/sync", AGENT).header("Authorization", bearer(owner)));
    }

    /** Danh sách đã có chat 1 nhưng nội dung chưa tải được. */
    private void listedWithoutContent() throws Exception {
        xiaozhi.failChat(1, new Unavailable());
        sync().andExpect(jsonPath("$.status").value("PARTIAL"));
        xiaozhi.failChat(1, null);
        xiaozhi.takeRequests();
    }

    /** Giữ request tin nhắn lại đến khi release; trả về latch báo request đã đến. */
    private CountDownLatch holdMessages(CountDownLatch release) {
        var arrived = new CountDownLatch(1);
        xiaozhi.onRequest((isList, id, page) -> {
            if (isList) return;
            arrived.countDown();
            assertTrue(release.await(10, TimeUnit.SECONDS));
        });
        return arrived;
    }

    @Test
    void opening_downloaded_chat_uses_0_requests() throws Exception {
        sync().andExpect(jsonPath("$.status").value("UPDATED"));
        xiaozhi.takeRequests();
        open("").andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(6));
        assertEquals(0, xiaozhi.takeRequests());
    }

    @Test
    void opening_missing_chat_uses_1_request_then_0() throws Exception {
        listedWithoutContent();
        open("").andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(6));
        assertEquals(1, xiaozhi.takeRequests());
        open("").andExpect(status().isOk());
        assertEquals(0, xiaozhi.takeRequests());
        sync().andExpect(jsonPath("$.status").value("NO_CHANGE"));
        assertEquals(1, xiaozhi.takeRequests());
    }

    @Test
    void two_people_opening_same_chat_share_one_request() throws Exception {
        listedWithoutContent();
        xiaozhi.onRequest((isList, id, page) -> Thread.sleep(300));
        assertEquals(List.of(200, 200, 200, 200, 200),
                together(java.util.Collections.nCopies(5, () -> open(""))));
        assertEquals(1, xiaozhi.takeRequests());
    }

    @Test
    void people_sharing_a_failed_request_all_get_502() throws Exception {
        listedWithoutContent();
        xiaozhi.onRequest((isList, id, page) -> {
            Thread.sleep(300);
            throw new Unavailable();
        });
        assertEquals(List.of(502, 502, 502), together(java.util.Collections.nCopies(3, () -> open(""))));
        assertEquals(1, xiaozhi.takeRequests());
    }

    @Test
    void opening_while_list_sync_loads_it_shares_the_request() throws Exception {
        var release = new CountDownLatch(1);
        var arrived = holdMessages(release);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var syncing = pool.submit(() -> sync().andReturn().getResponse().getContentAsString());
            assertTrue(arrived.await(10, TimeUnit.SECONDS));
            var opening = pool.submit(() -> open("").andReturn().getResponse());
            Thread.sleep(300);
            assertFalse(opening.isDone());
            release.countDown();
            assertEquals(200, opening.get().getStatus());
            assertTrue(opening.get().getContentAsString().contains("ASSISTANT"));
            assertTrue(syncing.get().contains("UPDATED"));
        }
        assertEquals(2, xiaozhi.takeRequests());
    }

    @Test
    void failure_without_content_returns_502_and_retry_within_3_seconds_calls_nothing() throws Exception {
        listedWithoutContent();
        xiaozhi.failChat(1, new Unavailable());
        open("").andExpect(status().isBadGateway());
        assertEquals(1, xiaozhi.takeRequests());
        open("").andExpect(status().isBadGateway());
        assertEquals(0, xiaozhi.takeRequests());

        xiaozhi.failChat(1, null);
        clock.advance(Duration.ofSeconds(3));
        open("").andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(6));
        assertEquals(1, xiaozhi.takeRequests());
    }

    @Test
    void rejected_token_returns_503_and_unexpected_error_returns_502() throws Exception {
        listedWithoutContent();
        xiaozhi.failChat(1, new TokenRejected());
        open("").andExpect(status().isServiceUnavailable());
        open("").andExpect(status().isServiceUnavailable());   // bấm lại ngay vẫn thấy đúng nguyên nhân
        xiaozhi.failChat(1, new IllegalStateException("bug"));
        clock.advance(Duration.ofSeconds(3));
        open("").andExpect(status().isBadGateway());
    }

    @Test
    void failure_with_old_content_still_returns_200_with_old_messages() throws Exception {
        sync();
        xiaozhi.grow(1, 2);
        xiaozhi.failChat(1, new Unavailable());
        sync().andExpect(jsonPath("$.status").value("PARTIAL"));
        xiaozhi.takeRequests();
        open("").andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(6));
        open("").andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(6));
        assertEquals(1, xiaozhi.takeRequests());

        xiaozhi.failChat(1, null);
        clock.advance(Duration.ofSeconds(3));
        open("").andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(8));
    }

    @Test
    void before_parameter_never_calls_xiaozhi() throws Exception {
        listedWithoutContent();
        open("?before=9999").andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        assertEquals(0, xiaozhi.takeRequests());
    }

    @Test
    void unknown_chat_returns_404_and_calls_nothing() throws Exception {
        open("").andExpect(status().isNotFound());   // có trên Xiaozhi nhưng chưa có trong DB của robot này
        listedWithoutContent();
        long other = createUser("b@example.com");
        mvc.perform(get("/api/v1/devices/{id}/chats/1/messages", AGENT).header("Authorization", bearer(other)))
                .andExpect(status().isNotFound());
        assertEquals(0, xiaozhi.takeRequests());
    }

    @Test
    void unclaim_during_download_hides_chat_from_former_owner() throws Exception {
        listedWithoutContent();
        var release = new CountDownLatch(1);
        var arrived = holdMessages(release);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var opening = pool.submit(() -> open("").andReturn().getResponse());
            assertTrue(arrived.await(10, TimeUnit.SECONDS));
            unclaim(owner, PASSWORD).andExpect(status().isNoContent());
            release.countDown();
            assertEquals(404, opening.get().getStatus());
            assertFalse(opening.get().getContentAsString().contains("Tin"));
        }
    }

    @Test
    void unclaim_during_list_sync_hides_chats_from_former_owner() throws Exception {
        var release = new CountDownLatch(1);
        var arrived = holdMessages(release);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var syncing = pool.submit(() -> sync().andReturn().getResponse());
            assertTrue(arrived.await(10, TimeUnit.SECONDS));
            unclaim(owner, PASSWORD).andExpect(status().isNoContent());
            release.countDown();
            assertEquals(404, syncing.get().getStatus());
        }
    }

    @Test
    void opening_still_tries_after_5_bad_syncs() throws Exception {
        xiaozhi.setWrongTotal(1, 7);
        for (int i = 0; i < 5; i++) sync();
        xiaozhi.takeRequests();
        sync().andExpect(jsonPath("$.status").value("NO_CHANGE"));
        assertEquals(1, xiaozhi.takeRequests());

        open("").andExpect(status().isBadGateway());
        assertEquals(1, xiaozhi.takeRequests());
        xiaozhi.setWrongTotal(1, null);
        clock.advance(Duration.ofSeconds(3));
        open("").andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(6));
    }

    @Test
    void failed_opens_do_not_count_toward_the_5_bad_syncs() throws Exception {
        xiaozhi.setWrongTotal(1, 7);
        sync();
        for (int i = 0; i < 6; i++) {
            clock.advance(Duration.ofSeconds(3));
            open("").andExpect(status().isBadGateway());
        }
        xiaozhi.takeRequests();
        sync().andExpect(jsonPath("$.status").value("PARTIAL"));
        assertEquals(2, xiaozhi.takeRequests());
    }
}
