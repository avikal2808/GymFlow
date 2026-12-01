package com.gymflow.backend.domain;

/**
 * Billing state of a gym's GymFlow subscription.
 *
 * <p>Suspension never deletes data: authentication, profile reads and CSV export
 * stay available, while mutations are rejected with {@code 402 PAYMENT_REQUIRED}
 * until the subscription is regularised.</p>
 */
public enum SubscriptionStatus {

    TRIAL,
    ACTIVE,
    PAST_DUE,
    SUSPENDED,
    CANCELLED;

    public boolean blocksWrites() {
        return this == SUSPENDED || this == CANCELLED;
    }
}
