package com.minhhai.amimate.service;

import com.minhhai.amimate.dto.response.EraseResponse;
import com.minhhai.amimate.exception.ApiException;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiClient;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiClient.Chat;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.BadData;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.DeadlineReached;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.Unavailable;
import jakarta.annotation.PreDestroy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongConsumer;

/**
 * Xóa vĩnh viễn chat và trí nhớ. Luôn xóa sạch bên Xiaozhi rồi mới xóa trong database: nếu làm ngược lại,
 * lần đồng bộ sau sẽ tải chat cũ về cho chủ mới.
 */
@Service
class HistoryEraser {
    /** Cùng thời gian chờ đồng bộ và request cuối, cả lượt vẫn nằm trong 15 giây chờ của app. */
    private static final Duration TIME_LIMIT = Duration.ofSeconds(5);
    private static final Duration WAIT_FOR_SYNC = Duration.ofSeconds(3);
    private static final int WORKERS = 4;

    record Robot(long deviceId, long agentId) {}

    private final XiaozhiClient xiaozhi;
    private final SyncState state;
    private final Clock clock;
    private final ExecutorService workers = Executors.newCachedThreadPool(
            Thread.ofPlatform().name("history-eraser-", 1).factory());

    HistoryEraser(XiaozhiClient xiaozhi, SyncState state, Clock clock) {
        this.xiaozhi = xiaozhi;
        this.state = state;
        this.clock = clock;
    }

    /**
     * Xóa mọi chat và trí nhớ của các robot bên Xiaozhi. Chỉ khi tất cả đã trống mới chạy {@code deleteLocally}.
     * Trong lúc này các robot không được đồng bộ.
     *
     * @param requireOwned ném lỗi nếu robot không còn thuộc về người gọi. Chạy sau khi giữ được robot, trước request
     *                     xóa đầu tiên: trong lúc chờ, robot có thể đã sang chủ mới
     */
    EraseResponse eraseAll(List<Robot> robots, Runnable requireOwned, Runnable deleteLocally) {
        return holding(robots, () -> {
            requireOwned.run();
            Instant deadline = clock.instant().plus(TIME_LIMIT);
            int remaining = 0;
            for (Robot robot : robots) remaining += eraseRemote(robot.agentId(), deadline);
            if (remaining > 0) return new EraseResponse(false, remaining);
            deleteLocally.run();
            return new EraseResponse(true, 0);
        });
    }

    /** Không đụng tới trí nhớ: Xiaozhi không cho biết mục trí nhớ nào đến từ chat nào. */
    void eraseChat(Robot robot, long chatId, Runnable requireOwned, Runnable deleteLocally) {
        holding(List.of(robot), () -> {
            requireOwned.run();
            Instant deadline = clock.instant().plus(TIME_LIMIT);
            try {
                xiaozhi.deleteChat(robot.agentId(), chatId, deadline);
            } catch (BadData e) {
                // Có thể chat đã bị xóa sẵn trên Xiaozhi.
                if (isListed(robot.agentId(), chatId, deadline)) throw e;
            }
            deleteLocally.run();
            return null;
        });
    }

    private <T> T holding(List<Robot> robots, Callable<T> work) {
        List<Robot> held = new ArrayList<>();
        try {
            long giveUpAt = System.nanoTime() + WAIT_FOR_SYNC.toNanos();
            for (Robot robot : robots) {
                while (!state.tryStartErase(robot.deviceId())) {
                    if (System.nanoTime() > giveUpAt) throw busy();
                    Thread.sleep(50);
                }
                held.add(robot);
            }
            return work.call();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw notFinished();
        } catch (Unavailable | BadData | DeadlineReached e) {
            throw notFinished();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            held.forEach(robot -> state.finish(robot.deviceId()));
        }
    }

    /** @return số chat và mục trí nhớ còn lại; 0 nghĩa là vừa đọc lại và cả hai danh sách đều trống */
    private int eraseRemote(long agentId, Instant deadline) {
        var left = new AtomicInteger(1);   // chưa đọc được gì thì coi như còn
        Set<Long> triedChats = new HashSet<>();   // ID chat và ID trí nhớ có thể trùng nhau
        Set<Long> triedMemories = new HashSet<>();
        try {
            while (true) {
                var page = xiaozhi.listChats(agentId, 1, deadline);
                List<Long> memories = xiaozhi.listMemoryIds(agentId, deadline);
                int chats = Math.max(page.total(), page.items().size());
                left.set(chats + memories.size());
                if (left.get() == 0) return 0;
                // Chat trước, trí nhớ sau, để Xiaozhi không còn gì mà tổng hợp thành trí nhớ mới.
                if (chats > 0) {
                    deleteAll(page.items().stream().map(Chat::id).toList(), triedChats, left,
                            id -> xiaozhi.deleteChat(agentId, id, deadline));
                } else {
                    deleteAll(memories, triedMemories, left, id -> xiaozhi.deleteMemory(agentId, id, deadline));
                }
            }
        } catch (DeadlineReached e) {
            return Math.max(1, left.get());
        }
    }

    private void deleteAll(Collection<Long> ids, Set<Long> tried, AtomicInteger left, LongConsumer delete) {
        var queue = new ConcurrentLinkedQueue<>(ids.stream().filter(tried::add).toList());
        if (queue.isEmpty()) throw new BadData();   // đã xóa mà vẫn còn trong danh sách
        var failure = new AtomicReference<RuntimeException>();
        Callable<Void> worker = () -> {
            for (Long id = queue.poll(); id != null && failure.get() == null; id = queue.poll()) {
                try {
                    delete.accept(id);
                    left.decrementAndGet();
                } catch (BadData e) {
                    // Bỏ qua: có thể đã bị xóa sẵn. Nếu chưa thì lần đọc danh sách sau sẽ thấy.
                } catch (RuntimeException e) {
                    failure.compareAndSet(null, e);
                }
            }
            return null;
        };
        try {
            for (var result : workers.invokeAll(Collections.nCopies(Math.min(WORKERS, queue.size()), worker))) result.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Unavailable();
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        }
        if (failure.get() != null) throw failure.get();
    }

    private boolean isListed(long agentId, long chatId, Instant deadline) {
        for (int page = 1; ; page++) {
            var result = xiaozhi.listChats(agentId, page, deadline);
            if (result.items().stream().anyMatch(chat -> chat.id() == chatId)) return true;
            if (result.items().isEmpty() || result.items().getLast().id() < chatId
                    || (long) page * XiaozhiClient.PAGE_SIZE >= result.total()) return false;
        }
    }

    static ApiException busy() {
        return new ApiException(HttpStatus.CONFLICT, "Robot đang được cập nhật. Vui lòng thử lại sau vài giây.");
    }

    private static ApiException notFinished() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "Chưa xóa xong. Vui lòng thử lại.");
    }

    @PreDestroy
    void stop() {
        workers.shutdownNow();
    }
}
