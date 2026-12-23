package com.minhhai.amimate.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;

import java.time.Instant;

/** Mã đã gửi qua email. Chỉ lưu HMAC của mã. Mỗi email có tối đa một mã cho mỗi mục đích. */
@Entity
@Table(name = "email_code",
        uniqueConstraints = @UniqueConstraint(name = "UQ_email_code_email_purpose", columnNames = {"email", "purpose"}))
@Getter
@Setter
@NoArgsConstructor
public class EmailCode {
    public enum Purpose { REGISTER, RESET_PASSWORD }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "email", nullable = false, length = 255)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, length = 20, columnDefinition = "varchar(20)")
    private Purpose purpose;

    @Column(name = "code_hash", nullable = false, length = 64)
    private String codeHash;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @ColumnDefault("0")
    @Column(name = "wrong_attempts", nullable = false)
    private int wrongAttempts;
}
