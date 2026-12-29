package com.minhhai.amimate.dto.response;

import com.minhhai.amimate.entity.ChatSession;

import java.time.Instant;

public record ChatResponse(long chatId, String title, Instant occurredAt, int messageCount) {
    public static ChatResponse from(ChatSession s) {
        return new ChatResponse(s.getId(), s.getTitle(), s.getStartedAt(), s.getMessageCount());
    }
}
