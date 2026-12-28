package com.minhhai.amimate.mail;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Gửi lần lượt trên một luồng riêng. Log chỉ ghi loại lỗi: message của SMTP có thể chứa địa chỉ người nhận. */
@Component
class SmtpMailer implements Mailer {
    private static final Logger log = LoggerFactory.getLogger(SmtpMailer.class);
    /** Dưới giới hạn mỗi ngày của Gmail cá nhân. */
    private static final int MAX_PER_DAY = 300;
    private static final int MAX_WAITING = 100;

    private final JavaMailSender smtp;
    private final Clock clock;
    private final String from;
    private final boolean configured;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(MAX_WAITING), Thread.ofPlatform().name("mailer").factory());
    /** Giờ gửi của các thư trong 24 giờ qua, cũ nhất trước. */
    private final ArrayDeque<Instant> sent = new ArrayDeque<>();

    SmtpMailer(JavaMailSender smtp, Clock clock, @Value("${spring.mail.username:}") String username,
               @Value("${spring.mail.password:}") String password) {
        this.smtp = smtp;
        this.clock = clock;
        this.from = username.strip();
        this.configured = !username.isBlank() && !password.isBlank();
        if (!configured) {
            log.warn("Chưa cấu hình MAIL_USERNAME và MAIL_PASSWORD, không gửi được email");
        }
    }

    @Override
    public synchronized int remaining() {
        if (!configured) return 0;
        Instant dayAgo = clock.instant().minus(Duration.ofDays(1));
        while (!sent.isEmpty() && !sent.peekFirst().isAfter(dayAgo)) sent.removeFirst();
        return MAX_PER_DAY - sent.size();
    }

    @Override
    public void send(String to, Mail mail) {
        if (!configured) return;
        if (!takeDailySlot()) {
            log.warn("Đã đạt giới hạn {} email trong 24 giờ, bỏ qua", MAX_PER_DAY);
            return;
        }
        try {
            worker.execute(() -> deliver(to, mail));
        } catch (RejectedExecutionException e) {
            log.warn("Hàng đợi email đã đầy, bỏ qua");
        }
    }

    @Override
    public void sendToTeam(Mail mail) {
        send(from, mail);
    }

    private synchronized boolean takeDailySlot() {
        if (remaining() <= 0) return false;
        sent.addLast(clock.instant());
        return true;
    }

    private void deliver(String to, Mail mail) {
        try {
            var message = smtp.createMimeMessage();
            var helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(from, "AmiMate");
            helper.setTo(to);
            helper.setSubject(mail.subject());
            helper.setText(mail.text(), mail.html());
            smtp.send(message);
        } catch (Exception e) {
            log.warn("Không gửi được email: {}", e.getClass().getSimpleName());
        }
    }

    /** Chờ các thư đã nhận được gửi xong trước khi tắt. */
    @PreDestroy
    void stop() {
        worker.shutdown();
        try {
            if (!worker.awaitTermination(10, TimeUnit.SECONDS)) worker.shutdownNow();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
