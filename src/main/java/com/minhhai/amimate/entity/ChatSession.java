package com.minhhai.amimate.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "chat_session",
        uniqueConstraints = @UniqueConstraint(name = "UQ_chat_session_key", columnNames = "session_key"),
        indexes = @Index(name = "IX_chat_session_device", columnList = "device_id, id"))
@Getter
@Setter
@NoArgsConstructor
public class ChatSession {
    /** API và app gọi là chatId. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "device_id", nullable = false, updatable = false)
    private Device device;

    /** Mã máy chủ robot đặt cho mỗi lần kết nối. */
    @Column(name = "session_key", nullable = false, updatable = false)
    private UUID sessionKey;

    /** Câu đầu tiên của người nói, được thay bằng tóm tắt khi nói xong. */
    @Column(name = "title", columnDefinition = "text")
    private String title;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @ColumnDefault("0")
    @Column(name = "message_count", nullable = false)
    private int messageCount;

    /** Giờ của câu nhận gần nhất theo máy chủ robot, để nhận ra câu gửi lại. */
    @ColumnDefault("0")
    @Column(name = "last_report_ms", nullable = false)
    private long lastReportMs;
}
