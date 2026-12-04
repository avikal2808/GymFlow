package com.gymflow.backend.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * Append-only administrative audit trail (table {@code admin_audit_log}, created
 * by V3). Rows are only ever inserted — there are no update/delete paths.
 *
 * <p>This entity deliberately does <strong>not</strong> extend
 * {@link BaseEntity}: the table has {@code created_at} but no {@code updated_at},
 * because an audit row must never be modified after it is written.</p>
 *
 * <p>The {@code details} column is a whitelist of safe scalars (previous/new
 * state, counts, result). It must never contain passwords, password hashes,
 * JWTs, refresh tokens or API keys.</p>
 */
@Entity
@Table(name = "admin_audit_log")
@Getter
@Setter
@NoArgsConstructor
public class AdminAuditLog {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_user_id")
    private AppUser actorUser;

    @Column(name = "actor_email", length = 160)
    private String actorEmail;

    /** {@code ADMIN} for an authenticated operator, {@code SYSTEM} for internal transitions. */
    @Column(name = "actor_type", nullable = false, length = 16)
    private String actorType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "gym_id")
    private Gym gym;

    @Column(name = "action", nullable = false, length = 60)
    private String action;

    @Column(name = "reason", length = 500)
    private String reason;

    @Column(name = "details", length = 4000)
    private String details;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
