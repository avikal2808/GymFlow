package com.gymflow.backend.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Immutable payment ledger entry. Payments are never updated or deleted through
 * the API; a mistake is corrected with an explicit adjustment flow, preserving
 * the audit trail.
 */
@Entity
@Table(name = "payments")
@Getter
@Setter
@NoArgsConstructor
public class Payment extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "gym_id", nullable = false)
    private Gym gym;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "membership_id", nullable = false)
    private Membership membership;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentMethod method;

    @Column(length = 120)
    private String reference;

    @Column(length = 500)
    private String notes;

    /** When the money was actually received (may be back-dated by the owner). */
    @Column(nullable = false)
    private Instant paidAt;

    @Column(name = "recorded_by")
    private UUID recordedBy;

    /**
     * Optional caller-supplied key that makes an automated payment idempotent.
     * Unique per gym when present; a replay with the same key returns the
     * original payment instead of recording a second one.
     */
    @Column(name = "idempotency_key", length = 160)
    private String idempotencyKey;

    @Version
    private long version;
}
