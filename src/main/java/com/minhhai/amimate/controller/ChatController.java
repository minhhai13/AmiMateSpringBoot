package com.minhhai.amimate.controller;

import com.minhhai.amimate.dto.request.ReportMessageRequest;
import com.minhhai.amimate.dto.response.ChatResponse;
import com.minhhai.amimate.dto.response.CursorPage;
import com.minhhai.amimate.dto.response.MessageResponse;
import com.minhhai.amimate.dto.response.SyncResponse;
import com.minhhai.amimate.service.ChatDeleteService;
import com.minhhai.amimate.service.ChatQueryService;
import com.minhhai.amimate.service.ChatSyncService;
import com.minhhai.amimate.service.ReportService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/devices/{deviceId}")
public class ChatController {
    private final ChatQueryService query;
    private final ChatSyncService sync;
    private final ChatDeleteService deleter;
    private final ReportService reports;

    public ChatController(ChatQueryService query, ChatSyncService sync, ChatDeleteService deleter,
                          ReportService reports) {
        this.query = query;
        this.sync = sync;
        this.deleter = deleter;
        this.reports = reports;
    }

    @PostMapping("/sync")
    public SyncResponse sync(@AuthenticationPrincipal Long userId, @PathVariable long deviceId,
                             @RequestParam(defaultValue = "false") boolean auto) {
        return sync.sync(userId, deviceId, auto);
    }

    @GetMapping("/chats")
    public CursorPage<ChatResponse> chats(
            @AuthenticationPrincipal Long userId, @PathVariable long deviceId,
            @RequestParam(required = false) Long before,
            @RequestParam(defaultValue = "30") @Min(1) @Max(100) int size) {
        return query.chats(userId, deviceId, before, size);
    }

    @DeleteMapping("/chats/{chatId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteChat(@AuthenticationPrincipal Long userId, @PathVariable long deviceId, @PathVariable long chatId) {
        deleter.delete(userId, deviceId, chatId);
    }

    @GetMapping("/chats/{chatId}/messages")
    public CursorPage<MessageResponse> messages(
            @AuthenticationPrincipal Long userId, @PathVariable long deviceId, @PathVariable long chatId,
            @RequestParam(required = false) Long before,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        // Cuộn lên xem tin cũ chỉ đọc DB.
        if (before == null) sync.ensureDownloaded(userId, deviceId, chatId);
        return query.messages(userId, deviceId, chatId, before, size);
    }

    @PostMapping("/chats/{chatId}/messages/{messageId}/report")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reportMessage(@AuthenticationPrincipal Long userId, @PathVariable long deviceId,
                              @PathVariable long chatId, @PathVariable long messageId,
                              @Valid @RequestBody ReportMessageRequest request) {
        reports.report(userId, deviceId, chatId, messageId, request.reason());
    }
}
