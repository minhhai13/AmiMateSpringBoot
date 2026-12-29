package com.minhhai.amimate.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** Dấu "đã xóa" của một chat, để câu robot gửi đến sau không làm chat sống lại. */
@Entity
@Table(name = "erased_session")
@Getter
@Setter
@NoArgsConstructor
public class ErasedSession {
    @Id
    @Column(name = "session_key")
    private UUID sessionKey;

    @Column(name = "erased_at", nullable = false)
    private Instant erasedAt;
}
