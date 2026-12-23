package com.minhhai.amimate.support;

import com.minhhai.amimate.integration.xiaozhi.XiaozhiClient;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.DeadlineReached;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongConsumer;

/** Xiaozhi giả trong RAM, cư xử như API thật đã đo: chat mới nhất trước, tin cũ nhất trước, có total. */
public class FakeXiaozhi implements XiaozhiClient {
    private static final Instant START = Instant.parse("2026-10-25T08:00:00Z");

    /** Chạy ngay trước khi trả lời một request; ném exception để giả lỗi, chờ để giả mạng chậm. */
    @FunctionalInterface
    public interface Hook {
        void beforeReply(boolean isList, long id, int page) throws Exception;
    }

    private static class StoredChat {
        String title;
        Integer msgCount;
        Integer wrongTotal;
        final TreeMap<Long, Message> messages = new TreeMap<>();
    }

    private final Clock clock;
    private final Map<Long, TreeMap<Long, StoredChat>> agents = new TreeMap<>();
    private final Map<Long, RuntimeException> chatErrors = new ConcurrentHashMap<>();
    private final Map<Long, List<Long>> memories = new TreeMap<>();
    private volatile RuntimeException listError;
    private volatile LongConsumer deleteHook;
    private volatile Hook hook;
    private int requests;
    private long nextMessageId;

    public FakeXiaozhi(Clock clock) {
        this.clock = clock;
    }

    public synchronized void reset() {
        agents.clear();
        chatErrors.clear();
        memories.clear();
        deleteHook = null;
        listError = null;
        hook = null;
        requests = 0;
        nextMessageId = 1000;
    }

    // Dựng dữ liệu

    public synchronized void addChat(long agentId, long chatId, int messages) {
        StoredChat chat = new StoredChat();
        chat.title = "Chat " + chatId;
        chat.msgCount = messages + 1;   // như thật: không bằng số tin user + assistant
        agents.computeIfAbsent(agentId, a -> new TreeMap<>()).put(chatId, chat);
        for (int i = 0; i < messages; i++) addMessage(chat);
    }

    public synchronized void addChats(long agentId, long from, long to, int messages) {
        for (long id = from; id <= to; id++) addChat(agentId, id, messages);
    }

    /** Thêm tin, và msg_count tăng theo. */
    public synchronized void grow(long chatId, int messages) {
        StoredChat chat = find(chatId);
        for (int i = 0; i < messages; i++) addMessage(chat);
        chat.msgCount += messages;
    }

    public synchronized void deleteChat(long chatId) {
        agents.values().forEach(chats -> chats.remove(chatId));
    }

    public synchronized void deleteFirstMessage(long chatId) {
        find(chatId).messages.pollFirstEntry();
    }

    public synchronized void setMsgCount(long chatId, Integer count) {
        find(chatId).msgCount = count;
    }

    /** Xiaozhi báo total sai, nên chat không bao giờ đạt kiểm tra. null là hết sai. */
    public synchronized void setWrongTotal(long chatId, Integer total) {
        find(chatId).wrongTotal = total;
    }

    public void failList(RuntimeException error) {
        listError = error;
    }

    public void failChat(long chatId, RuntimeException error) {
        if (error == null) chatErrors.remove(chatId);
        else chatErrors.put(chatId, error);
    }

    public void onRequest(Hook hook) {
        this.hook = hook;
    }

    public synchronized void addMemories(long agentId, Long... ids) {
        memories.computeIfAbsent(agentId, a -> new ArrayList<>()).addAll(List.of(ids));
    }

    /** Chạy trước khi xóa một chat hoặc một mục trí nhớ, nhận ID; ném exception để giả lỗi. */
    public void onDelete(LongConsumer hook) {
        deleteHook = hook;
    }

    // Kiểm tra

    public synchronized List<Long> memoryIds(long agentId) {
        return List.copyOf(memories.getOrDefault(agentId, List.of()));
    }

    /** Số request từ lần hỏi trước. */
    public synchronized int takeRequests() {
        int n = requests;
        requests = 0;
        return n;
    }

    public synchronized List<Long> chatIds(long agentId) {
        return new ArrayList<>(agents.getOrDefault(agentId, new TreeMap<>()).descendingKeySet());
    }

    public synchronized List<Message> messagesOf(long chatId) {
        return List.copyOf(find(chatId).messages.values());
    }

    // XiaozhiClient

    @Override
    public Page<Chat> listChats(long agentId, int page, Instant deadline) {
        before(true, agentId, page, deadline);
        if (listError != null) throw listError;
        synchronized (this) {
            var chats = agents.getOrDefault(agentId, new TreeMap<>()).descendingMap();
            return page(chats.entrySet().stream().map(e -> new Chat(e.getKey(), e.getValue().title,
                    e.getValue().msgCount, START.plusSeconds(e.getKey()))).toList(), page, chats.size());
        }
    }

    @Override
    public Page<Message> listMessages(long chatId, int page, Instant deadline) {
        before(false, chatId, page, deadline);
        if (chatErrors.containsKey(chatId)) throw chatErrors.get(chatId);
        synchronized (this) {
            StoredChat chat = find(chatId);
            if (chat == null) return new Page<>(List.of(), 0);
            return page(chat.messages.values(), page,
                    chat.wrongTotal != null ? chat.wrongTotal : chat.messages.size());
        }
    }

    @Override
    public void deleteChat(long agentId, long chatId, Instant deadline) {
        beforeDelete(chatId, deadline);
        synchronized (this) {
            agents.getOrDefault(agentId, new TreeMap<>()).remove(chatId);
        }
    }

    @Override
    public List<Long> listMemoryIds(long agentId, Instant deadline) {
        before(true, agentId, 1, deadline);
        if (listError != null) throw listError;
        return memoryIds(agentId);
    }

    @Override
    public void deleteMemory(long agentId, long memoryId, Instant deadline) {
        beforeDelete(memoryId, deadline);
        synchronized (this) {
            memories.getOrDefault(agentId, new ArrayList<>()).remove((Object) memoryId);
        }
    }

    private void beforeDelete(long id, Instant deadline) {
        if (!clock.instant().isBefore(deadline)) throw new DeadlineReached();
        synchronized (this) {
            requests++;
        }
        LongConsumer current = deleteHook;
        if (current != null) current.accept(id);
    }

    private void before(boolean isList, long id, int page, Instant deadline) {
        if (!clock.instant().isBefore(deadline)) throw new DeadlineReached();
        synchronized (this) {
            requests++;
        }
        Hook current = hook;
        if (current == null) return;
        try {
            current.beforeReply(isList, id, page);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static <T> Page<T> page(Collection<T> all, int page, int total) {
        return new Page<>(all.stream().skip((page - 1L) * PAGE_SIZE).limit(PAGE_SIZE).toList(), total);
    }

    private void addMessage(StoredChat chat) {
        long id = nextMessageId++;
        chat.messages.put(id, new Message(id, chat.messages.size() % 2 == 0 ? "user" : "assistant",
                "Tin " + id, START.plusSeconds(id)));
    }

    private StoredChat find(long chatId) {
        return agents.values().stream().map(chats -> chats.get(chatId))
                .filter(java.util.Objects::nonNull).findFirst().orElse(null);
    }
}
