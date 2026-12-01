package com.gymflow.backend.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Prepaid WhatsApp messaging wallet, one row per gym. Top-ups are recorded by
 * the platform; each accepted reminder deducts the configured message cost.
 */
@Entity
@Table(name = "message_wallets")
@Getter
@Setter
@NoArgsConstructor
public class MessageWallet {

    @Id
    @Column(name = "gym_id", nullable = false, updatable = false)
    private UUID gymId;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal balance = BigDecimal.ZERO;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public MessageWallet(UUID gymId, BigDecimal balance) {
        this.gymId = gymId;
        this.balance = balance;
    }

    @PrePersist
    @PreUpdate
    void touch() {
        this.updatedAt = Instant.now();
    }

    public boolean canAfford(BigDecimal amount) {
        return balance.compareTo(amount) >= 0;
    }
}
