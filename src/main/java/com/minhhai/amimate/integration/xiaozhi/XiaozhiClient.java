package com.minhhai.amimate.integration.xiaozhi;

import java.time.Instant;
import java.util.List;

/**
 * Ranh giới duy nhất với Xiaozhi. Mỗi hàm là một request và ta không tự thử lại (riêng HttpClient của Java
 * có thể gửi lại một lần nếu kết nối bị ngắt khi chưa có trả lời). Không hàm nào bắt đầu request sau {@code deadline}. Lỗi: xem {@link XiaozhiExceptions}.
 */
public interface XiaozhiClient {
    /** Xiaozhi từ chối 200. */
    int PAGE_SIZE = 100;

    /** title và msgCount là null nếu Xiaozhi không trả. */
    record Chat(long id, String title, Integer msgCount, Instant createdAt) {}

    record Message(long id, String role, String content, Instant createdAt) {}

    record Page<T>(List<T> items, int total) {}

    /** Chat mới nhất trước; page bắt đầu từ 1. */
    Page<Chat> listChats(long agentId, int page, Instant deadline);

    /** Tin cũ nhất trước, chỉ gồm user và assistant; page bắt đầu từ 1. */
    Page<Message> listMessages(long chatId, int page, Instant deadline);

    /** Xóa vĩnh viễn. Chat không còn trên Xiaozhi cũng là thành công. */
    void deleteChat(long agentId, long chatId, Instant deadline);

    /** Chỉ trả ID; nội dung trí nhớ không được giữ lại. */
    List<Long> listMemoryIds(long agentId, Instant deadline);

    /** Xóa vĩnh viễn. Mục không còn trên Xiaozhi cũng là thành công. */
    void deleteMemory(long agentId, long memoryId, Instant deadline);
}
