package com.minhhai.amimate.repository;

import com.minhhai.amimate.entity.ChatSession;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ChatSessionRepository extends JpaRepository<ChatSession, Long> {
    List<ChatSession> findByDevice_IdAndXiaozhiChatIdLessThanOrderByXiaozhiChatIdDesc(
            Long deviceId, Long before, Limit limit);

    @Query("""
            select s from ChatSession s
            where s.device.agentId = :agentId and s.device.owner.id = :userId and s.xiaozhiChatId = :chatId""")
    Optional<ChatSession> findOwned(@Param("userId") long userId, @Param("agentId") long agentId,
                                    @Param("chatId") long chatId);
}
