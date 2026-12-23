package com.minhhai.amimate.dto.response;

import com.minhhai.amimate.entity.ChatMessage;

import java.time.Instant;

public record MessageResponse(long messageId, String role, String content, Instant createdAt) {
    public static MessageResponse from(ChatMessage m) {
        return new MessageResponse(m.getXiaozhiMessageId(), m.getRole().name(), m.getContent(), m.getCreatedAt());
    }
}
