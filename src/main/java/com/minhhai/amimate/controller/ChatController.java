package com.minhhai.amimate.controller;

import com.minhhai.amimate.dto.response.ChatResponse;
import com.minhhai.amimate.dto.response.CursorPage;
import com.minhhai.amimate.dto.response.MessageResponse;
import com.minhhai.amimate.service.ChatQueryService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/devices/{deviceId}")
public class ChatController {
    private final ChatQueryService query;

    public ChatController(ChatQueryService query) {
        this.query = query;
    }

    @GetMapping("/chats")
    public CursorPage<ChatResponse> chats(
            @AuthenticationPrincipal Long userId, @PathVariable long deviceId,
            @RequestParam(required = false) Long before,
            @RequestParam(defaultValue = "30") @Min(1) @Max(100) int size) {
        return query.chats(userId, deviceId, before, size);
    }

    @GetMapping("/chats/{chatId}/messages")
    public CursorPage<MessageResponse> messages(
            @AuthenticationPrincipal Long userId, @PathVariable long deviceId, @PathVariable long chatId,
            @RequestParam(required = false) Long before,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        return query.messages(userId, deviceId, chatId, before, size);
    }
}
