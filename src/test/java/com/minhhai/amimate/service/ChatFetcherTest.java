package com.minhhai.amimate.service;

import com.minhhai.amimate.integration.xiaozhi.XiaozhiClient;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.BadData;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.Unavailable;
import com.minhhai.amimate.support.FakeXiaozhi;
import com.minhhai.amimate.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import com.minhhai.amimate.support.ReadOnlyXiaozhi;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;

class ChatFetcherTest {
    private static final long AGENT = 1;
    private static final Function<Collection<Long>, Set<Long>> EMPTY_DB = ids -> Set.of();

    private final MutableClock clock = new MutableClock();
    private final FakeXiaozhi xiaozhi = new FakeXiaozhi(clock);
    private final ChatFetcher fetcher = new ChatFetcher(xiaozhi);

    @BeforeEach
    void setUp() {
        xiaozhi.reset();
    }

    private Instant soon() {
        return clock.instant().plusSeconds(8);
    }

    private static Function<Collection<Long>, Set<Long>> dbHas(long from, long to) {
        return ids -> ids.stream().filter(id -> id >= from && id <= to).collect(Collectors.toSet());
    }

    private static List<Long> ids(List<XiaozhiClient.Chat> chats) {
        return chats.stream().map(XiaozhiClient.Chat::id).toList();
    }

    private static List<Long> descending(long from, long to) {
        return LongStream.rangeClosed(from, to).map(i -> from + to - i).boxed().toList();
    }

    /** Xiaozhi trả đúng các trang cho trước, để tạo response sai mà bản giả bình thường không tạo ra. */
    @SafeVarargs
    private static ChatFetcher scripted(XiaozhiClient.Page<XiaozhiClient.Message>... pages) {
        return new ChatFetcher(new ReadOnlyXiaozhi() {
            public Page<Chat> listChats(long agentId, int page, Instant deadline) {
                throw new UnsupportedOperationException();
            }

            public Page<Message> listMessages(long chatId, int page, Instant deadline) {
                return pages[page - 1];
            }
        });
    }

    private static List<XiaozhiClient.Message> messages(long from, long to, String role) {
        return LongStream.rangeClosed(from, to)
                .mapToObj(i -> new XiaozhiClient.Message(i, role, "x", Instant.EPOCH)).toList();
    }

    @Test
    void stops_at_page_containing_a_known_oldest_chat() {
        int[][] cases = {{0, 1}, {99, 1}, {100, 2}, {150, 2}};
        for (int[] c : cases) {
            xiaozhi.reset();
            xiaozhi.addChats(AGENT, 1, 300 + c[0], 0);
            var chats = fetcher.fetchList(AGENT, dbHas(1, 300), soon());
            assertEquals(c[1], xiaozhi.takeRequests(), c[0] + " chat mới");
            assertEquals(descending(301 + c[0] - c[1] * 100L, 300 + c[0]), ids(chats));
        }
    }

    @Test
    void reads_all_pages_when_db_is_empty() {
        assertEquals(List.of(), fetcher.fetchList(AGENT, EMPTY_DB, soon()));
        assertEquals(1, xiaozhi.takeRequests());
        xiaozhi.addChats(AGENT, 1, 250, 0);
        assertEquals(descending(1, 250), ids(fetcher.fetchList(AGENT, EMPTY_DB, soon())));
        assertEquals(3, xiaozhi.takeRequests());
        xiaozhi.reset();
        xiaozhi.addChats(AGENT, 1, 200, 0);
        assertEquals(200, fetcher.fetchList(AGENT, EMPTY_DB, soon()).size());
        assertEquals(2, xiaozhi.takeRequests());
    }

    @Test
    void total_dropping_between_pages_throws_Unavailable() {
        xiaozhi.addChats(AGENT, 1, 250, 0);
        xiaozhi.onRequest((isList, id, page) -> {
            if (page == 2) xiaozhi.deleteChat(200);
        });
        assertThrows(Unavailable.class, () -> fetcher.fetchList(AGENT, EMPTY_DB, soon()));
    }

    @Test
    void new_chat_between_pages_is_only_deduplicated() {
        xiaozhi.addChats(AGENT, 1, 250, 0);
        xiaozhi.onRequest((isList, id, page) -> {
            if (page == 2) xiaozhi.addChat(AGENT, 251, 0);
        });
        assertEquals(descending(1, 250), ids(fetcher.fetchList(AGENT, EMPTY_DB, soon())));
    }

    private static ChatFetcher listing(List<List<Long>> pages, int total) {
        return new ChatFetcher(new ReadOnlyXiaozhi() {
            public Page<Chat> listChats(long agentId, int page, Instant deadline) {
                return new Page<>(pages.get(page - 1).stream()
                        .map(id -> new Chat(id, null, null, Instant.EPOCH)).toList(), total);
            }

            public Page<Message> listMessages(long chatId, int page, Instant deadline) {
                throw new UnsupportedOperationException();
            }
        });
    }

    @Test
    void ids_not_descending_inside_a_page_throws_BadData() {
        for (var page : List.of(List.of(1L, 2L), List.of(3L, 3L), List.of(5L, 2L, 4L))) {
            assertThrows(BadData.class,
                    () -> listing(List.of(page), page.size()).fetchList(AGENT, EMPTY_DB, soon()));
        }
    }

    @Test
    void list_ending_before_total_is_rejected_so_older_chats_are_not_lost() {
        assertThrows(BadData.class, () ->
                listing(List.of(descending(151, 250), List.of()), 250).fetchList(AGENT, EMPTY_DB, soon()));
        assertThrows(BadData.class, () ->
                listing(List.of(List.of()), 21).fetchList(AGENT, EMPTY_DB, soon()));
        assertThrows(BadData.class, () ->
                listing(List.of(descending(151, 250), descending(110, 150)), 150).fetchList(AGENT, EMPTY_DB, soon()));
    }

    @Test
    void messages_rejected_when_total_changes_or_is_zero_or_ids_missing_or_role_unknown() {
        List<ChatFetcher> bad = List.of(
                scripted(new XiaozhiClient.Page<>(messages(1, 100, "user"), 102),
                        new XiaozhiClient.Page<>(messages(101, 101, "user"), 101)),
                scripted(new XiaozhiClient.Page<>(List.of(), 0)),
                scripted(new XiaozhiClient.Page<>(messages(1, 4, "user"), 5)),
                scripted(new XiaozhiClient.Page<>(messages(1, 6, "user"), 5)),
                scripted(new XiaozhiClient.Page<>(messages(1, 100, "user"), 150),
                        new XiaozhiClient.Page<>(messages(51, 100, "user"), 150)),
                scripted(new XiaozhiClient.Page<>(messages(1, 100, "user"), 300),
                        new XiaozhiClient.Page<>(List.of(), 300)),
                scripted(new XiaozhiClient.Page<>(messages(1, 2, "tool"), 2)));
        for (int i = 0; i < bad.size(); i++) {
            var fetcher = bad.get(i);
            assertThrows(BadData.class, () -> fetcher.fetchMessages(1, soon()), "trường hợp " + i);
        }
        assertEquals(2, scripted(new XiaozhiClient.Page<>(messages(1, 2, "assistant"), 2))
                .fetchMessages(1, soon()).size());
    }

    @Test
    void chat_with_250_messages_needs_3_requests() {
        xiaozhi.addChat(AGENT, 1, 250);
        var messages = fetcher.fetchMessages(1, soon());
        assertEquals(3, xiaozhi.takeRequests());
        assertEquals(xiaozhi.messagesOf(1), messages);
        assertEquals(250, new HashSet<>(messages).size());
        xiaozhi.addChat(AGENT, 2, 100);
        assertEquals(100, new ArrayList<>(fetcher.fetchMessages(2, soon())).size());
        assertEquals(1, xiaozhi.takeRequests());
    }
}
