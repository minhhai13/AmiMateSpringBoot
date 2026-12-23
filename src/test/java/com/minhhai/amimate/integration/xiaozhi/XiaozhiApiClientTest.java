package com.minhhai.amimate.integration.xiaozhi;

import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.BadData;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.DeadlineReached;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.TokenRejected;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.Unavailable;
import com.minhhai.amimate.support.MutableClock;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.client.autoconfigure.HttpClientAutoConfiguration;
import org.springframework.boot.http.client.autoconfigure.imperative.ImperativeHttpClientAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@ExtendWith(OutputCaptureExtension.class)
class XiaozhiApiClientTest {
    private static final String BASE = "https://xiaozhi.me";
    private static final String LIST = BASE + "/api/chats/list?agentId=2496934&page=1&pageSize=100";
    private static final String MESSAGES = BASE + "/api/chats/messages?chatId=88720701&order=asc&page=2&pageSize=100";
    private static final String EMPTY = "{\"success\":true,\"data\":{\"list\":[],\"pagination\":{\"total\":0}}}";

    private final MutableClock clock = new MutableClock();
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private HttpServer http;

    @AfterEach
    void stopServer() {
        if (http != null) http.stop(0);
    }

    private XiaozhiApiClient client(String token) {
        return new XiaozhiApiClient(builder, JsonMapper.builder().build(), clock, BASE, token);
    }

    private Instant soon() {
        return clock.instant().plusSeconds(8);
    }

    private static String jwt(Instant exp) {
        var url = Base64.getUrlEncoder().withoutPadding();
        return url.encodeToString("{\"alg\":\"none\"}".getBytes()) + "."
                + url.encodeToString("{\"exp\":%d}".formatted(exp.getEpochSecond()).getBytes()) + ".sig";
    }

    @Test
    void list_uses_page_size_100_and_reads_total_and_created_at() {
        server.expect(once(), requestTo(LIST)).andExpect(header("Authorization", "Bearer test-token"))
                .andRespond(withSuccess("""
                        {"success":true,"data":{"list":[
                          {"id":89508199,"msg_count":18,"created_at":"2026-10-25T08:12:56.000Z",
                           "chat_summary":{"title":"Học từ vựng"}}],
                        "pagination":{"total":21,"totalPages":1}}}""", MediaType.APPLICATION_JSON));

        var page = client("test-token").listChats(2496934, 1, soon());

        assertEquals(21, page.total());
        assertEquals(List.of(new XiaozhiClient.Chat(89508199, "Học từ vựng", 18,
                Instant.parse("2026-10-25T08:12:56Z"))), page.items());
        server.verify();
    }

    @Test
    void messages_use_order_asc_without_includeTools() {
        server.expect(once(), requestTo(MESSAGES)).andExpect(header("Authorization", "Bearer test-token"))
                .andRespond(withSuccess("""
                        {"success":true,"data":{"list":[
                          {"id":3583508348,"role":"user","content":"Xin chào","created_at":"2026-10-21T13:25:39.000Z"},
                          {"id":3583508349,"role":"assistant","content":null,"created_at":"2026-10-21T13:25:41.000Z"}],
                        "pagination":{"total":102}}}""", MediaType.APPLICATION_JSON));

        var page = client("test-token").listMessages(88720701, 2, soon());

        assertEquals(102, page.total());
        assertEquals(List.of(
                new XiaozhiClient.Message(3583508348L, "user", "Xin chào", Instant.parse("2026-10-21T13:25:39Z")),
                new XiaozhiClient.Message(3583508349L, "assistant", "", Instant.parse("2026-10-21T13:25:41Z"))),
                page.items());
        server.verify();
    }

    @Test
    void missing_msg_count_and_title_become_null() {
        server.expect(requestTo(LIST)).andRespond(withSuccess("""
                {"success":true,"data":{"list":[
                  {"id":3,"created_at":"2026-10-25T08:12:56.000Z"},
                  {"id":2,"created_at":"2026-10-25T08:12:56.000Z","msg_count":null,"chat_summary":null},
                  {"id":1,"created_at":"2026-10-25T08:12:56.000Z","chat_summary":{"title":null}}],
                "pagination":{"total":3}}}""", MediaType.APPLICATION_JSON));

        for (var chat : client("t").listChats(2496934, 1, soon()).items()) {
            assertNull(chat.title());
            assertNull(chat.msgCount());
        }
    }

    @Test
    void missing_total_or_list_throws_BadData() {
        String chat = "\"created_at\":\"2026-10-25T08:12:56.000Z\"";
        for (String body : List.of(
                "{\"success\":true,\"data\":{\"list\":[],\"pagination\":{\"totalPages\":1}}}",
                "{\"success\":true,\"data\":{\"list\":[],\"pagination\":{\"total\":-1}}}",
                "{\"success\":true,\"data\":{\"pagination\":{\"total\":0}}}",
                "{\"success\":false,\"data\":{\"list\":[],\"pagination\":{\"total\":0}}}",
                "{\"success\":true,\"data\":{\"list\":[{\"id\":\"x\"," + chat + "}],\"pagination\":{\"total\":1}}}",
                "{\"success\":true,\"data\":{\"list\":[{\"id\":1}],\"pagination\":{\"total\":1}}}",
                "{\"success\":true,\"data\":{\"list\":[{\"id\":1,\"created_at\":\"hôm qua\"}],\"pagination\":{\"total\":1}}}",
                "<html>bảo trì</html>", "", "null")) {
            server.reset();
            server.expect(requestTo(LIST)).andRespond(withSuccess(body, MediaType.TEXT_HTML));
            var e = assertThrows(BadData.class, () -> client("t").listChats(2496934, 1, soon()), body);
            assertEquals(HttpStatus.BAD_GATEWAY, e.getStatus());
        }
    }

    @Test
    void http_errors_are_split_into_retry_later_and_bad_data() {
        for (int code : List.of(500, 503, 429, 408)) {
            server.reset();
            server.expect(requestTo(LIST)).andRespond(withStatus(HttpStatus.valueOf(code)));
            var e = assertThrows(Unavailable.class, () -> client("t").listChats(2496934, 1, soon()));
            assertEquals(HttpStatus.BAD_GATEWAY, e.getStatus());
        }
        for (int code : List.of(400, 404, 410, 302)) {
            server.reset();
            server.expect(requestTo(LIST)).andRespond(withStatus(HttpStatus.valueOf(code)));
            assertThrows(BadData.class, () -> client("t").listChats(2496934, 1, soon()));
        }
    }

    @Test
    void expired_token_throws_TokenRejected_without_any_request() {
        var client = client(jwt(clock.instant().plusSeconds(3600)));
        server.expect(once(), requestTo(LIST)).andRespond(withSuccess(EMPTY, MediaType.APPLICATION_JSON));
        client.listChats(2496934, 1, soon());

        clock.advance(Duration.ofHours(2));
        var e = assertThrows(TokenRejected.class, () -> client.listChats(2496934, 1, soon()));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.getStatus());
        server.verify();
    }

    @Test
    void missing_token_throws_TokenRejected() {
        assertThrows(TokenRejected.class, () -> client("").listChats(2496934, 1, soon()));
        assertThrows(TokenRejected.class, () -> client(" ").listMessages(1, 1, soon()));
        server.verify();
    }

    @Test
    void token_pasted_with_hidden_characters_is_rejected_and_never_logged(CapturedOutput output) throws Exception {
        for (String token : List.of("SECRET\u200Bpart", "SECRET\npart", "SECRET part", "SECRETằ")) {
            var client = client(token);
            assertThrows(TokenRejected.class, () -> client.listChats(2496934, 1, soon()), token);
        }
        server.verify();
        assertTrue(output.getAll().contains("WARN"));
        assertFalse(output.getAll().contains("SECRET"));
    }

    @Test
    void unexpected_transport_error_becomes_Unavailable_without_its_message(CapturedOutput output) {
        builder.requestInterceptor((request, body, execution) -> {
            throw new IllegalArgumentException("invalid header value: Bearer SECRET");
        });
        assertThrows(Unavailable.class, () -> client("t").listChats(2496934, 1, soon()));
        assertFalse(output.getAll().contains("SECRET"));
    }

    @Test
    void unreadable_token_still_tries_the_request() {
        for (String token : List.of("abc", "a.b.c", "a.%%%.c", "a.bnVsbA.c", "..")) {
            server.reset();
            server.expect(once(), requestTo(LIST)).andRespond(withSuccess(EMPTY, MediaType.APPLICATION_JSON));
            assertEquals(0, client(token).listChats(2496934, 1, soon()).total());
            server.verify();
        }
    }

    @Test
    void after_401_no_request_for_60_seconds() {
        var client = client("t");
        server.expect(once(), requestTo(LIST)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertThrows(TokenRejected.class, () -> client.listChats(2496934, 1, soon()));
        clock.advance(Duration.ofSeconds(58));
        assertThrows(TokenRejected.class, () -> client.listChats(2496934, 1, soon()));
        server.verify();

        server.reset();
        server.expect(once(), requestTo(LIST)).andRespond(withSuccess(EMPTY, MediaType.APPLICATION_JSON));
        clock.advance(Duration.ofSeconds(3));
        client.listChats(2496934, 1, soon());
        server.verify();
    }

    @Test
    void warns_when_token_expires_within_24_hours(CapturedOutput output) {
        client(jwt(clock.instant().plus(Duration.ofHours(25))));
        assertFalse(output.getAll().contains("WARN"));
        String token = jwt(clock.instant().plus(Duration.ofHours(23)));
        client(token);
        assertTrue(output.getAll().contains("WARN"));
        assertFalse(output.getAll().contains(token));
    }

    // Các test dưới đây dùng HTTP server thật trên máy và đúng timeout trong application.properties.

    private interface Handler {
        void handle(com.sun.net.httpserver.HttpExchange exchange) throws Exception;
    }

    private void withRealHttp(Handler handler, Consumer<XiaozhiApiClient> test) throws Exception {
        http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 50);
        http.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        http.createContext("/", exchange -> {
            try (exchange) {
                handler.handle(exchange);
            } catch (Exception ignored) {
                // client đã ngắt kết nối
            }
        });
        http.start();
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withConfiguration(AutoConfigurations.of(HttpClientAutoConfiguration.class,
                        ImperativeHttpClientAutoConfiguration.class, RestClientAutoConfiguration.class))
                .run(context -> test.accept(new XiaozhiApiClient(context.getBean(RestClient.Builder.class),
                        JsonMapper.builder().build(), clock,
                        "http://127.0.0.1:" + http.getAddress().getPort(), "t")));
    }

    private static void respondEmpty(com.sun.net.httpserver.HttpExchange exchange) throws Exception {
        byte[] body = EMPTY.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
    }

    @Test
    void never_more_than_4_requests_at_once() throws Exception {
        var running = new AtomicInteger();
        var highest = new AtomicInteger();
        var total = new AtomicInteger();
        withRealHttp(exchange -> {
            highest.accumulateAndGet(running.incrementAndGet(), Math::max);
            total.incrementAndGet();
            Thread.sleep(60);
            running.decrementAndGet();
            respondEmpty(exchange);
        }, client -> {
            try (var pool = Executors.newFixedThreadPool(20)) {
                for (int i = 0; i < 20; i++) pool.submit(() -> client.listMessages(1, 1, soon()));
            }
        });
        assertEquals(20, total.get());
        assertEquals(4, highest.get());
    }

    @Test
    void no_request_starts_after_deadline_even_when_waiting_for_a_slot() throws Exception {
        var started = new CountDownLatch(4);
        var release = new CountDownLatch(1);
        var total = new AtomicInteger();
        withRealHttp(exchange -> {
            total.incrementAndGet();
            started.countDown();
            release.await(3, TimeUnit.SECONDS);
            respondEmpty(exchange);
        }, client -> {
            assertThrows(DeadlineReached.class, () -> client.listChats(1, 1, clock.instant()));
            assertEquals(0, total.get());
            try (var pool = Executors.newFixedThreadPool(5)) {
                List<Future<?>> holders = new ArrayList<>();
                for (int i = 0; i < 4; i++) holders.add(pool.submit(() -> client.listMessages(1, 1, soon())));
                assertTrue(started.await(3, TimeUnit.SECONDS));
                var late = pool.submit(() -> client.listMessages(1, 1, clock.instant().plusMillis(300)));
                var e = assertThrows(ExecutionException.class, late::get);
                assertInstanceOf(DeadlineReached.class, e.getCause());
                release.countDown();
                for (var holder : holders) holder.get();
                assertEquals(4, total.get());
                client.listChats(1, 1, soon());   // chỗ đã được trả lại
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
    }

    @Test
    void slow_server_fails_within_6_seconds() throws Exception {
        withRealHttp(exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/list")) {
                Thread.sleep(10_000);
                return;
            }
            exchange.sendResponseHeaders(200, 0);   // có header ngay nhưng nội dung nhỏ giọt
            for (int i = 0; i < 100; i++) {
                exchange.getResponseBody().write(' ');
                exchange.getResponseBody().flush();
                Thread.sleep(100);
            }
        }, client -> {
            try (var pool = Executors.newFixedThreadPool(2)) {
                long start = System.nanoTime();
                var silent = pool.submit(() -> client.listChats(1, 1, soon()));
                var dripping = pool.submit(() -> client.listMessages(1, 1, soon()));
                for (var call : List.of(silent, dripping)) {
                    var e = assertThrows(ExecutionException.class, call::get);
                    assertInstanceOf(Unavailable.class, e.getCause());
                }
                double seconds = (System.nanoTime() - start) / 1e9;
                assertTrue(seconds < 6, "mất " + seconds + " giây");
            }
        });
    }

    @Test
    void redirect_is_not_followed_so_token_stays_with_xiaozhi() throws Exception {
        var total = new AtomicInteger();
        withRealHttp(exchange -> {
            total.incrementAndGet();
            exchange.getResponseHeaders().add("Location", "/elsewhere");
            exchange.sendResponseHeaders(302, -1);
        }, client -> assertThrows(BadData.class, () -> client.listChats(1, 1, soon())));
        assertEquals(1, total.get());
    }

    @Test
    void log_never_contains_token_or_message_content(CapturedOutput output) {
        String token = jwt(clock.instant().plusSeconds(60));
        var client = client(token);
        server.expect(requestTo(LIST)).andRespond(withSuccess(
                "{\"success\":true,\"data\":{\"list\":[{\"id\":1,\"created_at\":\"bí mật của người dùng\"}],\"pagination\":{\"total\":1}}}",
                MediaType.APPLICATION_JSON));
        assertThrows(BadData.class, () -> client.listChats(2496934, 1, soon()));
        server.reset();
        server.expect(requestTo(LIST)).andRespond(withSuccess("{bí mật của người dùng", MediaType.APPLICATION_JSON));
        assertThrows(BadData.class, () -> client.listChats(2496934, 1, soon()));
        server.reset();
        server.expect(requestTo(LIST)).andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                .contentType(MediaType.APPLICATION_JSON).body("{\"message\":\"bí mật của người dùng\"}"));
        assertThrows(TokenRejected.class, () -> client.listChats(2496934, 1, soon()));

        assertTrue(output.getAll().contains("WARN"));
        assertFalse(output.getAll().contains("bí mật"));
        assertFalse(output.getAll().contains(token));
    }

    private static final String DELETE_CHAT = BASE + "/api/agents/2496934/chats/88720701";
    private static final String MEMORIES = BASE + "/api/agents/2496934/memories";

    private static String memories(String fields) {
        return "{\"success\":true,\"data\":{" + fields + "},\"message\":\"Get agent memories successfully\"}";
    }

    @Test
    void deletes_use_the_same_token_and_accept_the_real_responses() {
        server.expect(requestTo(DELETE_CHAT)).andExpect(method(HttpMethod.DELETE)).andExpect(header("Authorization", "Bearer abc"))
                .andRespond(withSuccess("{\"success\":true,\"message\":\"Delete chat successfully\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(MEMORIES + "/5230331")).andExpect(method(HttpMethod.DELETE))
                .andRespond(withSuccess("{\"success\":true,\"data\":{\"deleted\":1},\"message\":\"Delete agent memory successfully\"}",
                        MediaType.APPLICATION_JSON));
        var client = client("abc");
        client.deleteChat(2496934, 88720701, soon());
        client.deleteMemory(2496934, 5230331, soon());
        server.verify();
    }

    @Test
    void delete_errors() {
        var client = client("abc");
        server.expect(requestTo(DELETE_CHAT)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertDoesNotThrow(() -> client.deleteChat(2496934, 88720701, soon()));
        server.reset();
        server.expect(requestTo(DELETE_CHAT)).andRespond(withSuccess("{\"success\":false}", MediaType.APPLICATION_JSON));
        assertThrows(BadData.class, () -> client.deleteChat(2496934, 88720701, soon()));
        server.reset();
        server.expect(requestTo(DELETE_CHAT)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        assertThrows(BadData.class, () -> client.deleteChat(2496934, 88720701, soon()));
        server.reset();
        server.expect(requestTo(DELETE_CHAT)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        assertThrows(Unavailable.class, () -> client.deleteChat(2496934, 88720701, soon()));
        server.reset();
        server.expect(requestTo(DELETE_CHAT)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertThrows(TokenRejected.class, () -> client.deleteChat(2496934, 88720701, soon()));
        assertThrows(TokenRejected.class, () -> client.deleteMemory(2496934, 1, soon()));   // đang tạm nghỉ sau 401
        server.verify();
    }

    @Test
    void memory_ids_come_from_both_lists_and_content_is_not_logged(CapturedOutput output) {
        String real = memories("""
                "memoryEnabled":true,"status":"ready","count":3,
                "profile":[{"id":11,"target":"profile","content":"bí mật 1","updated_at":"2026-10-25T21:25:13.000Z"}],
                "context":[{"id":12,"target":"context","content":"bí mật 2","updated_at":"2026-10-15T21:14:49.000Z"},
                           {"id":13,"target":"context","content":"bí mật 3","updated_at":"2026-10-25T21:25:13.000Z"}]""");
        var client = client("abc");
        server.expect(requestTo(MEMORIES)).andExpect(method(HttpMethod.GET)).andRespond(withSuccess(real, MediaType.APPLICATION_JSON));
        assertEquals(List.of(11L, 12L, 13L), client.listMemoryIds(2496934, soon()));

        for (String odd : List.of(real.replace("\"count\":3", "\"count\":4"),           // có nhóm ta chưa biết
                real.replace("\"context\"", "\"other\""), "{\"success\":true}", "{bí mật")) {
            server.reset();
            server.expect(requestTo(MEMORIES)).andRespond(withSuccess(odd, MediaType.APPLICATION_JSON));
            assertThrows(BadData.class, () -> client.listMemoryIds(2496934, soon()), odd);
        }
        assertFalse(output.getAll().contains("bí mật"));
    }

    @Test
    void no_memories() {
        var client = client("abc");
        for (String none : List.of("\"memoryEnabled\":true,\"count\":0,\"profile\":[],\"context\":[]", "\"memoryEnabled\":false")) {
            server.reset();
            server.expect(requestTo(MEMORIES)).andRespond(withSuccess(memories(none), MediaType.APPLICATION_JSON));
            assertEquals(List.of(), client.listMemoryIds(2496934, soon()));
        }
    }
}
