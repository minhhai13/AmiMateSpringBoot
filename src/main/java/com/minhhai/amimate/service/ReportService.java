package com.minhhai.amimate.service;

import com.minhhai.amimate.dto.request.ReportMessageRequest.Reason;
import com.minhhai.amimate.entity.MessageRole;
import com.minhhai.amimate.exception.ApiException;
import com.minhhai.amimate.exception.TooManyAttemptsException;
import com.minhhai.amimate.mail.MailTemplates;
import com.minhhai.amimate.mail.Mailer;
import com.minhhai.amimate.repository.ChatMessageRepository;
import com.minhhai.amimate.security.AttemptLimiter;
import com.minhhai.amimate.security.AttemptLimiter.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/** Người dùng báo cáo một câu trả lời của robot. Báo cáo chỉ nằm trong hộp thư của nhóm, không lưu vào DB. */
@Service
public class ReportService {
    private static final int MAX_PER_DAY = 10;
    /** Chừa lượt gửi cho mã đăng ký và đặt lại mật khẩu. */
    private static final int MAILS_KEPT_FOR_CODES = 100;

    private final ChatQueryService query;
    private final ChatMessageRepository messages;
    private final AttemptLimiter limiter;
    private final Mailer mailer;

    ReportService(ChatQueryService query, ChatMessageRepository messages, AttemptLimiter limiter, Mailer mailer) {
        this.query = query;
        this.messages = messages;
        this.limiter = limiter;
        this.mailer = mailer;
    }

    public void report(long userId, long agentId, long chatId, long messageId, Reason reason) {
        long sessionId = query.requireChat(userId, agentId, chatId).getId();
        var message = messages.findBySession_IdAndXiaozhiMessageId(sessionId, messageId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy tin nhắn này"));
        if (message.getRole() != MessageRole.ASSISTANT) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Chỉ báo cáo được tin nhắn của robot");
        }
        if (mailer.remaining() <= MAILS_KEPT_FOR_CODES) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Chưa gửi được báo cáo. Vui lòng thử lại sau.");
        }
        Duration wait = limiter.tryUse(List.of(new Limit("report:" + userId, MAX_PER_DAY, Duration.ofDays(1))));
        if (!wait.isZero()) throw new TooManyAttemptsException(wait);
        mailer.sendToTeam(MailTemplates.messageReport(
                reason.label(), agentId, chatId, messageId, message.getCreatedAt(), message.getContent()));
    }
}
