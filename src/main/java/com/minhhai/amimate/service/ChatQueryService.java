package com.minhhai.amimate.service;

import com.minhhai.amimate.dto.response.ChatResponse;
import com.minhhai.amimate.dto.response.CursorPage;
import com.minhhai.amimate.dto.response.MessageResponse;
import com.minhhai.amimate.entity.ChatSession;
import com.minhhai.amimate.exception.ApiException;
import com.minhhai.amimate.repository.ChatMessageRepository;
import com.minhhai.amimate.repository.ChatSessionRepository;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Đọc chat từ DB, không bao giờ gọi Xiaozhi. Mọi hàm đều kiểm tra người dùng → robot → chat. */
@Service
public class ChatQueryService {
    private final DeviceService devices;
    private final ChatSessionRepository sessions;
    private final ChatMessageRepository messages;

    public ChatQueryService(DeviceService devices, ChatSessionRepository sessions, ChatMessageRepository messages) {
        this.devices = devices;
        this.sessions = sessions;
        this.messages = messages;
    }

    public CursorPage<ChatResponse> chats(long userId, long agentId, Long before, int size) {
        long deviceId = devices.requireOwned(userId, agentId).getId();
        var rows = sessions.findByDevice_IdAndXiaozhiChatIdLessThanOrderByXiaozhiChatIdDesc(
                deviceId, orNewest(before), Limit.of(size + 1));
        return CursorPage.of(rows, size, ChatResponse::from);
    }

    public CursorPage<MessageResponse> messages(long userId, long agentId, long chatId, Long before, int size) {
        long sessionId = requireChat(userId, agentId, chatId).getId();
        var rows = messages.findBySession_IdAndXiaozhiMessageIdLessThanOrderByXiaozhiMessageIdDesc(
                sessionId, orNewest(before), Limit.of(size + 1));
        return CursorPage.of(rows, size, MessageResponse::from);
    }

    /** Không tồn tại, thuộc robot khác hay của người khác đều trả 404 như nhau. */
    ChatSession requireChat(long userId, long agentId, long chatId) {
        return sessions.findOwned(userId, agentId, chatId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy đoạn chat hoặc bạn không có quyền truy cập"));
    }

    private static long orNewest(Long before) {
        return before == null ? Long.MAX_VALUE : before;
    }
}
