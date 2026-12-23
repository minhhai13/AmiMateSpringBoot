package com.minhhai.amimate.repository;

import com.minhhai.amimate.entity.ChatMessage;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    List<ChatMessage> findBySession_IdAndXiaozhiMessageIdLessThanOrderByXiaozhiMessageIdDesc(
            Long sessionId, Long before, Limit limit);
}
