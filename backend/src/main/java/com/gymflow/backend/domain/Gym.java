package com.gymflow.backend.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "gyms")
@Getter
@Setter
@NoArgsConstructor
public class Gym extends BaseEntity {

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 120)
    private String ownerName;

    @Column(length = 20)
    private String phone;

    @Column(length = 160)
    private String email;

    @Column(length = 500)
    private String address;

    @Column(length = 80)
    private String city;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private GymTier tier = GymTier.STARTER;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SubscriptionStatus subscriptionStatus = SubscriptionStatus.TRIAL;

    private Instant trialEndsAt;

    private Instant graceEndsAt;

    @Column(nullable = false)
    private int activeMemberLimit = GymTier.STARTER.memberLimit();

    @Column(length = 20)
    private String whatsappNumber;

    @Column(nullable = false)
    private boolean whatsappConnected = false;

    @Column(length = 500)
    private String suspensionReason;

    private Instant suspendedAt;

    @Version
    private long version;

    public void applyTier(GymTier tier) {
        this.tier = tier;
        this.activeMemberLimit = tier.memberLimit();
    }
}
