package com.minhhai.amimate.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;

import java.time.Instant;

@Entity
@Table(name = "device",
        uniqueConstraints = @UniqueConstraint(name = "UQ_device_agent_id", columnNames = "agent_id"),
        indexes = @Index(name = "IX_device_owner", columnList = "owner_id"))
@Getter
@Setter
@NoArgsConstructor
public class Device {
    public static final String DEFAULT_NAME = "AmiMate Robot";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** ID agent trên Xiaozhi. API và app gọi là deviceId. */
    @Column(name = "agent_id", nullable = false, updatable = false)
    private Long agentId;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id")
    private AppUser owner;

    @Column(name = "claimed_at")
    private Instant claimedAt;

    @Column(name = "pin_hash", nullable = false, length = 100)
    private String pinHash;

    @ColumnDefault("0")
    @Column(name = "failed_pin_attempts", nullable = false)
    private int failedPinAttempts;

    @Column(name = "pin_locked_until")
    private Instant pinLockedUntil;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }
}
