package com.minhhai.amimate.dto.response;

import com.minhhai.amimate.entity.ChatSession;

import java.time.Instant;

/** messageCount là null khi chưa tải nội dung. */
public record ChatResponse(long chatId, String title, Instant occurredAt, Integer messageCount) {
    public static ChatResponse from(ChatSession s) {
        return new ChatResponse(s.getXiaozhiChatId(), s.getTitle(), s.getRemoteCreatedAt(), s.getMessageCount());
    }
}
