package com.gymflow.backend.domain;

/**
 * Subscription tiers. The tier determines the maximum number of non-archived
 * member records a gym may hold (Starter 100 / Pro 200).
 */
public enum GymTier {

    STARTER(100),
    PRO(200);

    private final int memberLimit;

    GymTier(int memberLimit) {
        this.memberLimit = memberLimit;
    }

    public int memberLimit() {
        return memberLimit;
    }
}
