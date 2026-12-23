package com.minhhai.amimate.service;

import com.minhhai.amimate.integration.xiaozhi.XiaozhiClient;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiClient.Chat;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiClient.Message;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.BadData;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.Unavailable;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Lật trang và kiểm tra đủ dữ liệu, không đụng DB. Lỗi ở bất kỳ trang nào thì không trả về gì. */
@Component
class ChatFetcher {
    private static final Set<String> ROLES = Set.of("user", "assistant");

    private final XiaozhiClient xiaozhi;

    ChatFetcher(XiaozhiClient xiaozhi) {
        this.xiaozhi = xiaozhi;
    }

    /**
     * Tải từ chat mới nhất đến khi gặp chat đã có trong DB. Dừng được ở đó vì DB luôn thỏa:
     * chat đã có thì mọi chat cũ hơn cũng đã có. Người gọi phải ghi cả danh sách trong một transaction.
     *
     * @param existing trả về những ID đã có trong DB
     */
    List<Chat> fetchList(long agentId, Function<Collection<Long>, Set<Long>> existing, Instant deadline) {
        Map<Long, Chat> chats = new LinkedHashMap<>();
        int firstTotal = 0;
        int lastTotal = 0;
        for (int page = 1; ; page++) {
            var result = xiaozhi.listChats(agentId, page, deadline);
            List<Chat> items = result.items();
            if (page == 1) firstTotal = result.total();
            // Có chat bị xóa giữa hai trang: các chat sau bị kéo lên và có thể sót.
            if (result.total() < lastTotal) throw new Unavailable();
            lastTotal = result.total();
            requireNewestFirst(items);
            items.forEach(chat -> chats.putIfAbsent(chat.id(), chat));   // chat mới chen vào chỉ gây trùng

            if (!items.isEmpty()) {
                long oldest = items.getLast().id();
                if (existing.apply(List.of(oldest)).contains(oldest)) return List.copyOf(chats.values());
            }
            if (items.isEmpty() || isLastPage(page, lastTotal)) {
                // Hết trang mà chưa gặp chat đã có thì phải có đủ mọi chat; thiếu mà vẫn ghi là mất luôn chat cũ.
                if (chats.size() < firstTotal) throw new BadData();
                return List.copyOf(chats.values());
            }
        }
    }

    /** Trả về đủ mọi tin của chat, hoặc ném BadData nếu không chắc chắn là đủ. */
    List<Message> fetchMessages(long chatId, Instant deadline) {
        Map<Long, Message> messages = new LinkedHashMap<>();
        int total = 0;
        for (int page = 1; page == 1 || !isLastPage(page - 1, total); page++) {
            var result = xiaozhi.listMessages(chatId, page, deadline);
            if (page == 1) total = result.total();
            if (result.total() != total || result.items().isEmpty()) throw new BadData();
            for (Message message : result.items()) {
                if (!ROLES.contains(message.role())) throw new BadData();
                messages.put(message.id(), message);
            }
        }
        if (total == 0 || messages.size() != total) throw new BadData();
        return List.copyOf(messages.values());
    }

    private static boolean isLastPage(int page, int total) {
        return (long) page * XiaozhiClient.PAGE_SIZE >= total;
    }

    private static void requireNewestFirst(List<Chat> items) {
        for (int i = 1; i < items.size(); i++) {
            if (items.get(i - 1).id() <= items.get(i).id()) throw new BadData();
        }
    }
}
