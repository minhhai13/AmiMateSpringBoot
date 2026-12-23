package com.minhhai.amimate.service;

import com.minhhai.amimate.dto.response.SyncResponse;
import com.minhhai.amimate.dto.response.SyncResponse.SyncStatus;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.BadData;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.TokenRejected;
import com.minhhai.amimate.service.ChatStore.PendingChat;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

/** Điều phối đồng bộ. Không giữ transaction khi gọi mạng; ghi log không kèm nội dung chat. */
@Service
public class ChatSyncService {
    private static final Logger log = LoggerFactory.getLogger(ChatSyncService.class);
    /** Không bắt đầu request mới sau mốc này, để cả lượt nằm trong 15 giây chờ của app. */
    private static final Duration TIME_LIMIT = Duration.ofSeconds(8);
    private static final int FIRST_PAGE = 30;

    private final DeviceService devices;
    private final ChatFetcher fetcher;
    private final ChatStore store;
    private final ChatQueryService query;
    private final SyncState state;
    private final Clock clock;
    private final ExecutorService loaders = Executors.newFixedThreadPool(4,
            Thread.ofPlatform().name("chat-loader-", 1).factory());

    public ChatSyncService(DeviceService devices, ChatFetcher fetcher, ChatStore store, ChatQueryService query,
                           SyncState state, Clock clock) {
        this.devices = devices;
        this.fetcher = fetcher;
        this.store = store;
        this.query = query;
        this.state = state;
        this.clock = clock;
    }

    public SyncResponse sync(long userId, long agentId, boolean auto) {
        long deviceId = devices.requireOwned(userId, agentId).getId();
        if (!state.tryStartList(deviceId, auto)) {
            return response(SyncStatus.COOLDOWN, 0, waiting(deviceId).size(), userId, agentId);
        }
        try {
            Instant deadline = clock.instant().plus(TIME_LIMIT);
            int newChats = syncList(deviceId, agentId, deadline);
            boolean loadedAny = loadAll(waiting(deviceId), deadline);
            int pending = waiting(deviceId).size();
            SyncStatus status = pending > 0 ? SyncStatus.PARTIAL
                    : newChats > 0 || loadedAny ? SyncStatus.UPDATED : SyncStatus.NO_CHANGE;
            return response(status, newChats, pending, userId, agentId);
        } finally {
            state.finishList(deviceId);
        }
    }

    private int syncList(long deviceId, long agentId, Instant deadline) {
        var chats = fetcher.fetchList(agentId, ids -> store.existingChatIds(deviceId, ids), deadline);
        var saved = store.saveList(deviceId, chats);
        for (var chat : saved.changedChats()) {
            state.clearBadData(chat.sessionId());
            log.warn("Số tin của chat đã kết thúc bị thay đổi, sẽ tải lại: chatId={}, {} -> {}",
                    chat.xiaozhiChatId(), chat.oldCount(), chat.newCount());
        }
        return saved.newChats();
    }

    /** Chat chưa tải đủ và vẫn còn được tự tải. */
    private List<PendingChat> waiting(long deviceId) {
        return store.pending(deviceId).stream().filter(chat -> state.mayAutoLoad(chat.sessionId())).toList();
    }

    /** @return true nếu tải được ít nhất một chat */
    private boolean loadAll(List<PendingChat> chats, Instant deadline) {
        var tokenRejected = new AtomicBoolean();
        List<Callable<Boolean>> tasks = chats.stream()
                .map(chat -> (Callable<Boolean>) () -> !tokenRejected.get() && tryLoad(chat, deadline, tokenRejected))
                .toList();
        boolean loadedAny = false;
        try {
            for (Future<Boolean> task : loaders.invokeAll(tasks)) loadedAny |= task.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        }
        return loadedAny;
    }

    /** Lỗi của một chat không làm hỏng cả lượt: chat đó giữ trạng thái chờ. */
    private boolean tryLoad(PendingChat chat, Instant deadline, AtomicBoolean tokenRejected) {
        try {
            load(chat, deadline);
            return true;
        } catch (TokenRejected e) {
            tokenRejected.set(true);
        } catch (BadData | DataIntegrityViolationException e) {
            state.recordBadData(chat.sessionId());
            logFailure(chat, e);
        } catch (RuntimeException e) {
            logFailure(chat, e);
        }
        return false;
    }

    private void load(PendingChat chat, Instant deadline) {
        store.saveContent(chat, fetcher.fetchMessages(chat.xiaozhiChatId(), deadline));
        state.clearBadData(chat.sessionId());
    }

    private static void logFailure(PendingChat chat, RuntimeException e) {
        log.warn("Chưa tải được chat: chatId={}, lỗi={}", chat.xiaozhiChatId(), e.getClass().getSimpleName());
    }

    private SyncResponse response(SyncStatus status, int newChats, int pending, long userId, long agentId) {
        return new SyncResponse(status, newChats, pending, query.chats(userId, agentId, null, FIRST_PAGE));
    }

    @PreDestroy
    void stopLoaders() {
        for (Runnable waiting : loaders.shutdownNow()) {
            if (waiting instanceof Future<?> task) task.cancel(false);   // để invokeAll không chờ mãi
        }
    }
}
