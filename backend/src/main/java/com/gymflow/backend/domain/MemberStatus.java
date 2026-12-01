package com.gymflow.backend.domain;

/**
 * Delivery/status classification for a member, derived from their membership
 * dates and archive flag.
 */
public enum MemberStatus {
    ACTIVE,
    EXPIRING_SOON,
    EXPIRED,
    UPCOMING,
    NO_PLAN,
    ARCHIVED
}
