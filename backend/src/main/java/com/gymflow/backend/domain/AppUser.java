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

import java.time.Instant;

/**
 * A login account. Gym accounts ({@link Role#OWNER}, {@link Role#STAFF}) are
 * bound to a gym; platform accounts ({@link Role#SUPER_ADMIN}) are gym-less.
 * Email addresses are unique platform-wide because login is not gym-scoped.
 */
@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
public class AppUser extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "gym_id", nullable = true)
    private Gym gym;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, unique = true, length = 160)
    private String email;

    @Column(nullable = false, length = 100)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role = Role.OWNER;

    @Column(nullable = false)
    private boolean active = true;

    private Instant lastLoginAt;

    /**
     * Access-token generation for platform administrators. It is embedded as the
     * {@code atv} claim in every {@code SUPER_ADMIN} access token and compared
     * against this column on every {@code /api/admin/**} request, so emergency
     * recovery can invalidate all previously issued admin access tokens by
     * incrementing it. It is never read for OWNER/STAFF accounts, whose
     * authentication path is unchanged.
     */
    @Column(nullable = false)
    private long adminTokenVersion;

    @Version
    private long version;
}
