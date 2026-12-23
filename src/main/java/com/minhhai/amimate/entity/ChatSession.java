package com.minhhai.amimate.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;

import java.time.Instant;

@Entity
@Table(name = "chat_session",
        uniqueConstraints = @UniqueConstraint(name = "UQ_chat_session_device_chat",
                columnNames = {"device_id", "xiaozhi_chat_id"}))
@Getter
@Setter
@NoArgsConstructor
public class ChatSession {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "device_id", nullable = false, updatable = false)
    private Device device;

    @Column(name = "xiaozhi_chat_id", nullable = false, updatable = false)
    private Long xiaozhiChatId;

    @Column(name = "title", columnDefinition = "text")
    private String title;

    /** Thời điểm Xiaozhi tạo chat, cũng là lúc phiên nói chuyện kết thúc. */
    @Column(name = "remote_created_at", nullable = false)
    private Instant remoteCreatedAt;

    /** Số tin đã lưu; null khi chưa tải nội dung. */
    @Column(name = "message_count")
    private Integer messageCount;

    /** msg_count Xiaozhi báo gần nhất, chỉ để phát hiện thay đổi; không dùng để xác nhận đủ tin. */
    @Column(name = "remote_msg_count")
    private Integer remoteMsgCount;

    /** true là đã lưu đủ tin, không cần gọi Xiaozhi nữa. */
    @ColumnDefault("false")
    @Column(name = "downloaded", nullable = false)
    private boolean downloaded;
}
