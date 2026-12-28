package com.minhhai.amimate.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ReportMessageApiTest extends EraseApiTestBase {
    private long robotMessage;
    private long userMessage;

    @BeforeEach
    void setUp() throws Exception {
        xiaozhi.addChats(AGENT, 1, 2, 4);
        sync(owner, AGENT).andExpect(status().isOk());
        open(owner, 1).andExpect(status().isOk());
        open(owner, 2).andExpect(status().isOk());
        robotMessage = messageOf(1, "ASSISTANT");
        userMessage = messageOf(1, "USER");
        mailer.takeAll();
        xiaozhi.takeRequests();
    }

    @Test
    void report_reaches_the_team_with_the_message_but_without_the_email_of_the_user() throws Exception {
        jdbc.update("""
                update chat_message set content = 'Câu <b>xấu</b>', created_at = '2026-10-25T18:12:51Z'
                where xiaozhi_message_id = ?""", robotMessage);
        report(owner, 1, robotMessage, "HATE").andExpect(status().isNoContent());

        var mails = mailer.takeAll();
        assertEquals(1, mails.size());
        assertEquals("team", mails.getFirst().to());
        var mail = mails.getFirst().mail();
        assertTrue(mail.text().contains("Câu <b>xấu</b>"), mail::text);
        assertTrue(mail.text().contains(String.valueOf(robotMessage)), mail::text);
        assertTrue(mail.text().contains("Robot nói lúc: 01:12 ngày 26/10/2026 (giờ Việt Nam)"), mail::text);
        assertTrue(mail.html().contains("Câu &lt;b&gt;xấu&lt;/b&gt;"), mail::html);
        assertFalse(mail.text().contains(EMAIL), mail::text);
        assertEquals(0, xiaozhi.takeRequests());
    }

    @Test
    void stranger_wrong_chat_and_unknown_message_get_404() throws Exception {
        long other = createUser("b@example.com");
        report(other, 1, robotMessage, "HATE").andExpect(status().isNotFound());
        report(owner, 2, robotMessage, "HATE").andExpect(status().isNotFound());
        report(owner, 1, 999_999, "HATE").andExpect(status().isNotFound());
        assertTrue(mailer.takeAll().isEmpty());
    }

    @Test
    void own_words_and_unknown_reason_are_refused() throws Exception {
        report(owner, 1, userMessage, "HATE").andExpect(status().isBadRequest());
        report(owner, 1, robotMessage, "NOPE").andExpect(status().isBadRequest());
        reportJson(owner, 1, robotMessage, "{}").andExpect(status().isBadRequest());
        assertTrue(mailer.takeAll().isEmpty());
    }

    @Test
    void ten_reports_a_day() throws Exception {
        for (int i = 0; i < 10; i++) report(owner, 1, robotMessage, "OTHER").andExpect(status().isNoContent());
        report(owner, 1, robotMessage, "OTHER").andExpect(status().isTooManyRequests());
        assertEquals(10, mailer.takeAll().size());
        clock.advance(Duration.ofDays(1));
        report(owner, 1, robotMessage, "OTHER").andExpect(status().isNoContent());
    }

    @Test
    void says_so_when_mail_cannot_be_sent() throws Exception {
        mailer.setRemaining(0);
        report(owner, 1, robotMessage, "HATE").andExpect(status().isServiceUnavailable());
        assertTrue(mailer.takeAll().isEmpty());
    }

    private long messageOf(long chatId, String role) {
        return jdbc.queryForObject("""
                select min(m.xiaozhi_message_id) from chat_message m join chat_session s on s.id = m.session_id
                where s.xiaozhi_chat_id = ? and m.role = ?""", Long.class, chatId, role);
    }

    private ResultActions report(long userId, long chatId, long messageId, String reason) throws Exception {
        return reportJson(userId, chatId, messageId, "{\"reason\":\"%s\"}".formatted(reason));
    }

    private ResultActions reportJson(long userId, long chatId, long messageId, String json) throws Exception {
        return mvc.perform(post("/api/v1/devices/{id}/chats/{chat}/messages/{message}/report", AGENT, chatId, messageId)
                .header("Authorization", bearer(userId)).contentType(MediaType.APPLICATION_JSON).content(json));
    }
}
