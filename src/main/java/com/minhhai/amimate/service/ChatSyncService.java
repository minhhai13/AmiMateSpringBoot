package com.minhhai.amimate.service;

import com.minhhai.amimate.dto.response.SyncResponse;
import com.minhhai.amimate.dto.response.SyncResponse.SyncStatus;
import com.minhhai.amimate.exception.ApiException;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.BadData;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.TokenRejected;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.Unavailable;
import com.minhhai.amimate.service.ChatStore.PendingChat;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Điều phối đồng bộ. Không giữ transaction khi gọi mạng; ghi log không kèm nội dung chat. */
@Service
public class ChatSyncService {
    private static final Logger log = LoggerFactory.getLogger(ChatSyncService.class);
    /** Không bắt đầu request mới sau mốc này, để cả lượt nằm trong 15 giây chờ của app. */
    private static final Duration TIME_LIMIT = Duration.ofSeconds(8);
    /** Request cuối bắt đầu ngay trước mốc trên còn mất tối đa chừng này: 2 giây kết nối, 4 giây đọc. */
    private static final Duration LAST_REQUEST = Duration.ofSeconds(6);
    private static final int WORKERS = 4;
    private static final int FIRST_PAGE = 30;

    private final DeviceService devices;
    private final ChatFetcher fetcher;
    private final ChatStore store;
    private final ChatQueryService query;
    private final SyncState state;
    private final Clock clock;
    /** Các chat đang được tải, theo ID dòng chat_session. */
    private final Map<Long, CompletableFuture<Void>> loading = new ConcurrentHashMap<>();
    private final ExecutorService loaders = Executors.newCachedThreadPool(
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
            state.finish(deviceId);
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

    /**
     * Mỗi lượt đồng bộ có 4 luồng riêng cùng lấy chat từ một hàng đợi, nên robot có nhiều chat không bắt robot
     * khác xếp hàng phía sau. Giới hạn 4 request cho toàn server nằm ở XiaozhiClient, chia lần lượt cho mọi luồng.
     *
     * @return true nếu tải được ít nhất một chat
     */
    private boolean loadAll(List<PendingChat> chats, Instant deadline) {
        var queue = new ConcurrentLinkedQueue<>(chats);
        var tokenRejected = new AtomicBoolean();
        Callable<Boolean> worker = () -> {
            boolean loaded = false;
            while (!tokenRejected.get() && clock.instant().isBefore(deadline) && !Thread.currentThread().isInterrupted()) {
                PendingChat chat = queue.poll();
                if (chat == null) break;
                loaded |= tryLoad(chat, deadline, tokenRejected);
            }
            return loaded;
        };
        boolean loadedAny = false;
        try {
            for (var result : loaders.invokeAll(Collections.nCopies(Math.min(WORKERS, chats.size()), worker))) {
                loadedAny |= result.get();
            }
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
            loadOnce(chat.sessionId(), deadline);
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

    /**
     * Gọi khi người dùng mở một chat: nếu chưa tải đủ thì tải ngay, thay vì hiện trang trống.
     * Tải lỗi mà chat đã có nội dung cũ thì bỏ qua lỗi.
     */
    public void ensureDownloaded(long userId, long agentId, long chatId) {
        var chat = query.requireChat(userId, agentId, chatId);
        if (chat.isDownloaded()) return;
        if (state.isErasing(devices.requireOwned(userId, agentId).getId())) {
            if (chat.getMessageCount() == null) throw HistoryEraser.busy();
            return;
        }
        ApiException error = state.recentOpenFailure(chat.getId());
        if (error == null) {
            try {
                loadOnce(chat.getId(), clock.instant().plus(TIME_LIMIT));
                return;
            } catch (RuntimeException e) {
                log.warn("Mở chat nhưng chưa tải được: chatId={}, lỗi={}", chatId, e.getClass().getSimpleName());
                error = e instanceof ApiException known ? known : new Unavailable();
                state.recordOpenFailure(chat.getId(), error);
            }
        }
        // Đọc lại: có thể vừa có nội dung, hoặc robot vừa bị gỡ khỏi tài khoản này.
        if (query.requireChat(userId, agentId, chatId).getMessageCount() == null) throw error;
    }

    /** Tải một chat. Nếu chat đó đang được tải ở nơi khác thì chờ và dùng chung kết quả. */
    private void loadOnce(long sessionId, Instant deadline) {
        var mine = new CompletableFuture<Void>();
        var running = loading.putIfAbsent(sessionId, mine);
        if (running != null) {
            join(running, deadline);
            return;
        }
        try {
            // Đọc lại sau khi giữ chỗ, vì một lần tải khác có thể vừa xong.
            store.pendingChat(sessionId).ifPresent(chat -> {
                store.saveContent(chat, fetcher.fetchMessages(chat.xiaozhiChatId(), deadline));
                state.clearBadData(sessionId);
            });
            mine.complete(null);
        } catch (Throwable e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            loading.remove(sessionId);
        }
    }

    private void join(CompletableFuture<Void> running, Instant deadline) {
        try {
            running.get(Duration.between(clock.instant(), deadline.plus(LAST_REQUEST)).toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Unavailable();
        } catch (TimeoutException e) {
            throw new Unavailable();
        } catch (ExecutionException e) {
            throw e.getCause() instanceof RuntimeException cause ? cause : new IllegalStateException(e.getCause());
        }
    }

    private static void logFailure(PendingChat chat, RuntimeException e) {
        log.warn("Chưa tải được chat: chatId={}, lỗi={}", chat.xiaozhiChatId(), e.getClass().getSimpleName());
    }

    private SyncResponse response(SyncStatus status, int newChats, int pending, long userId, long agentId) {
        return new SyncResponse(status, newChats, pending, query.chats(userId, agentId, null, FIRST_PAGE));
    }

    @PreDestroy
    void stopLoaders() {
        loaders.shutdownNow();
    }
}
