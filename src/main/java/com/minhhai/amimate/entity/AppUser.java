package com.minhhai.amimate.entity;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnDefault;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.time.Instant;

@Entity
@Table(name = "app_user",
        uniqueConstraints = @UniqueConstraint(name = "UQ_app_user_email", columnNames = "email"))
@Getter
@Setter
@NoArgsConstructor
public class AppUser {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 255)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    /** Tăng lên để mọi JWT đã phát hết hiệu lực. */
    @ColumnDefault("0")
    @Column(name = "token_version", nullable = false)
    private int tokenVersion;

    /** Số lần sai liên tiếp khi hỏi lại mật khẩu trước thao tác quan trọng. */
    @ColumnDefault("0")
    @Column(name = "wrong_password_count", nullable = false)
    private int wrongPasswordCount;

    @Column(name = "password_locked_until")
    private Instant passwordLockedUntil;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }
}