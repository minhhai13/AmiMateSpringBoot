package com.minhhai.amimate.dto.response;

/** pendingChats: số chat chưa tải được nội dung và vẫn còn được tự tải lại. */
public record SyncResponse(SyncStatus status, int newChats, int pendingChats, CursorPage<ChatResponse> chats) {
    public enum SyncStatus { UPDATED, NO_CHANGE, COOLDOWN, PARTIAL }
}
