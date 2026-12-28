package com.minhhai.amimate.mail;

import com.minhhai.amimate.support.MutableClock;
import jakarta.mail.Message;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(OutputCaptureExtension.class)
class SmtpMailerTest {
    private static final String TO = "nguoi.nhan@example.com";

    /** Giữ thư lại thay vì gửi. */
    private static class Outbox extends JavaMailSenderImpl {
        final List<MimeMessage> sent = new CopyOnWriteArrayList<>();
        volatile CountDownLatch gate = new CountDownLatch(0);
        volatile RuntimeException error;

        @Override
        public void send(MimeMessage message) {
            try {
                assertTrue(gate.await(10, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            if (error != null) throw error;
            sent.add(message);
        }
    }

    private final Outbox outbox = new Outbox();
    private final MutableClock clock = new MutableClock();
    private SmtpMailer mailer = new SmtpMailer(outbox, clock, "du.an@example.com", "secret");

    @AfterEach
    void stop() {
        outbox.gate.countDown();
        mailer.stop();
    }

    private void waitForMails(int count) {
        await().atMost(Duration.ofSeconds(10)).pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(2))
                .until(() -> outbox.sent.size() == count);
    }

    @Test
    void returns_before_the_mail_is_sent() {
        outbox.gate = new CountDownLatch(1);
        mailer.send(TO, MailTemplates.registerCode("123456"));
        assertEquals(0, outbox.sent.size());
        outbox.gate.countDown();
        waitForMails(1);
    }

    @Test
    void team_mail_goes_to_the_project_mailbox() throws Exception {
        mailer.sendToTeam(MailTemplates.passwordChanged());
        waitForMails(1);
        assertEquals("du.an@example.com",
                outbox.sent.getFirst().getRecipients(Message.RecipientType.TO)[0].toString());
    }

    @Test
    void sends_text_and_html_in_vietnamese() throws Exception {
        mailer.send(TO, MailTemplates.registerCode("012345"));
        waitForMails(1);
        MimeMessage message = outbox.sent.getFirst();
        assertEquals("Mã xác minh AmiMate", message.getSubject());
        assertEquals(TO, message.getRecipients(Message.RecipientType.TO)[0].toString());
        assertEquals("AmiMate <du.an@example.com>", message.getFrom()[0].toString());

        var parts = new java.util.ArrayList<String>();
        collect(message.getContent(), parts);
        assertEquals(2, parts.size());
        for (String part : parts) {
            assertTrue(part.contains("012345"), part);
            assertTrue(part.contains("10 phút"), part);
            assertTrue(part.contains("Không đưa mã này cho bất kỳ ai"), part);
        }
        var raw = new ByteArrayOutputStream();
        message.writeTo(raw);
        assertTrue(raw.toString().contains("multipart/alternative"));
    }

    private static void collect(Object content, List<String> out) throws Exception {
        if (content instanceof jakarta.mail.Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) collect(multipart.getBodyPart(i).getContent(), out);
        } else {
            out.add(content.toString());
        }
    }

    @Test
    void code_is_not_in_any_subject() {
        assertFalse(MailTemplates.registerCode("123456").subject().contains("123456"));
        assertFalse(MailTemplates.resetCode("123456").subject().contains("123456"));
    }

    @Test
    void failure_does_not_log_address_or_body(CapturedOutput output) {
        outbox.error = new MailSendException("550 " + TO + " 123456");
        mailer.send(TO, MailTemplates.registerCode("123456"));
        await().atMost(Duration.ofSeconds(10)).until(() -> output.getAll().contains("MailSendException"));
        assertFalse(output.getAll().contains(TO));
        assertFalse(output.getAll().contains("123456"));

        // Lỗi của thư trước không làm hỏng thư sau.
        outbox.error = null;
        mailer.send(TO, MailTemplates.passwordChanged());
        waitForMails(1);
    }

    @Test
    void missing_config_sends_nothing(CapturedOutput output) {
        mailer.stop();
        mailer = new SmtpMailer(outbox, clock, " ", "");
        assertEquals(0, mailer.remaining());
        assertTrue(output.getAll().contains("MAIL_USERNAME"));
        mailer.send(TO, MailTemplates.passwordChanged());
        mailer.stop();
        assertEquals(0, outbox.sent.size());
    }

    @Test
    void stops_at_300_mails_in_any_24_hours() {
        outbox.gate = new CountDownLatch(0);
        for (int i = 0; i < 305; i++) {
            mailer.send(TO, MailTemplates.passwordChanged());
            int expected = Math.min(i + 1, 300);
            waitForMails(expected);
        }
        assertEquals(0, mailer.remaining());
        clock.advance(Duration.ofHours(23));
        assertEquals(0, mailer.remaining());
        clock.advance(Duration.ofHours(1));
        mailer.send(TO, MailTemplates.passwordChanged());
        waitForMails(301);
    }

    @Test
    void full_queue_drops_mail_instead_of_blocking() {
        outbox.gate = new CountDownLatch(1);
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            for (int i = 0; i < 200; i++) mailer.send(TO, MailTemplates.passwordChanged());
        });
        outbox.gate.countDown();
        waitForMails(101);   // một thư đang gửi và 100 thư chờ
    }
}
