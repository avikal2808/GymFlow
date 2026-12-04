package com.gymflow.backend.web.dto;

import com.gymflow.backend.domain.AdminAuditLog;
import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.GymTier;
import com.gymflow.backend.domain.NotificationLog;
import com.gymflow.backend.domain.SubscriptionStatus;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Request and response payloads for the Super Admin API ({@code /api/admin/**}).
 *
 * <p>Every response object is built from the actual entities; no response ever
 * leaks another tenant's data because each is derived from an explicitly
 * supplied gym id or from a platform-scoped aggregate. Subscription mutations
 * carry only the fields the authoritative lifecycle needs — status, tier, grace
 * end date and an optional reason — and never touch subscription columns
 * directly.</p>
 */
public final class AdminDtos {

    private AdminDtos() {
    }

    // ----------------------------------------------------------------- dashboard

    /** Platform-wide counters. Aggregates only; no tenant-scoped data. */
    public record AdminDashboardResponse(
            long totalGyms,
            long trialGyms,
            long activeGyms,
            long pastDueGyms,
            long suspendedGyms,
            long cancelledGyms,
            long totalMembers,
            long totalUsers,
            long totalNotifications,
            long failedNotifications
    ) {
    }

    // ------------------------------------------------------------------ gym list

    /** Row of the paginated gym directory. Tenant-safe: no member or user data. */
    public record AdminGymSummary(
            UUID id,
            String name,
            String ownerName,
            String city,
            String tier,
            int activeMemberLimit,
            String subscriptionStatus,
            Instant trialEndsAt,
            Instant graceEndsAt,
            String suspensionReason,
            Instant suspendedAt,
            Instant createdAt
    ) {
        public static AdminGymSummary from(Gym gym) {
            return new AdminGymSummary(
                    gym.getId(),
                    gym.getName(),
                    gym.getOwnerName(),
                    gym.getCity(),
                    gym.getTier().name(),
                    gym.getActiveMemberLimit(),
                    gym.getSubscriptionStatus().name(),
                    gym.getTrialEndsAt(),
                    gym.getGraceEndsAt(),
                    gym.getSuspensionReason(),
                    gym.getSuspendedAt(),
                    gym.getCreatedAt());
        }
    }

    /** A login account that belongs to the gym shown on the detail view. */
    public record AdminGymOwner(
            UUID id,
            String name,
            String email,
            String role,
            boolean active,
            Instant lastLoginAt
    ) {
        public static AdminGymOwner from(AppUser user) {
            return new AdminGymOwner(
                    user.getId(),
                    user.getName(),
                    user.getEmail(),
                    user.getRole().name(),
                    user.isActive(),
                    user.getLastLoginAt());
        }
    }

    /** Full gym detail: profile, subscription state, capacity usage and accounts. */
    public record AdminGymDetail(
            UUID id,
            String name,
            String ownerName,
            String phone,
            String email,
            String address,
            String city,
            String tier,
            int activeMemberLimit,
            long activeMembers,
            long remaining,
            String subscriptionStatus,
            Instant trialEndsAt,
            Instant graceEndsAt,
            boolean writesAllowed,
            String suspensionReason,
            Instant suspendedAt,
            String whatsappNumber,
            boolean whatsappConnected,
            Instant createdAt,
            List<AdminGymOwner> owners
    ) {
    }

    // ------------------------------------------------------------------ requests

    /**
     * Body of the suspend endpoint. The reason is required by the lifecycle
     * service (which rejects a blank reason with {@code 400 REASON_REQUIRED});
     * {@code @Size} only bounds its length, mirroring the internal subscription
     * DTO so the two entry points behave identically.
     */
    public record SuspendGymRequest(
            @Size(max = 500, message = "The suspension reason must be at most 500 characters")
            String reason
    ) {
    }

    /**
     * Body of the subscription/tier update endpoint. All fields are optional and
     * are passed straight to the authoritative {@code SubscriptionLifecycleService},
     * which owns every transition, grace and reason rule.
     */
    public record AdminUpdateSubscriptionRequest(
            SubscriptionStatus status,
            GymTier tier,
            Instant graceEndsAt,

            @Size(max = 500, message = "The suspension reason must be at most 500 characters")
            String reason
    ) {
    }

    // ------------------------------------------------------------- audit history

    /**
     * One read-only audit-trail row. {@code details} is the stored JSON object as
     * a string (the backend builds it with an explicit safe-key whitelist and does
     * not have a JSON mapping library on the compile classpath); clients parse it
     * if they need structured fields.
     */
    public record AdminAuditEntry(
            UUID id,
            String actorType,
            UUID actorUserId,
            String actorEmail,
            UUID gymId,
            String action,
            String reason,
            String details,
            Instant createdAt
    ) {
        public static AdminAuditEntry from(AdminAuditLog log) {
            return new AdminAuditEntry(
                    log.getId(),
                    log.getActorType(),
                    log.getActorUser() == null ? null : log.getActorUser().getId(),
                    log.getActorEmail(),
                    log.getGym() == null ? null : log.getGym().getId(),
                    log.getAction(),
                    log.getReason(),
                    log.getDetails(),
                    log.getCreatedAt());
        }
    }

    // ---------------------------------------------------- notification monitoring

    /** A notification row enriched with its gym name for the failure monitor. */
    public record AdminNotificationEntry(
            UUID id,
            UUID gymId,
            String gymName,
            UUID memberId,
            String type,
            String status,
            String errorMessage,
            BigDecimal cost,
            Instant sentAt,
            Instant createdAt
    ) {
        public static AdminNotificationEntry from(NotificationLog log, String gymName) {
            return new AdminNotificationEntry(
                    log.getId(),
                    log.getGymId(),
                    gymName,
                    log.getMemberId(),
                    log.getType().name(),
                    log.getStatus().name(),
                    log.getErrorMessage(),
                    log.getCost(),
                    log.getSentAt(),
                    log.getCreatedAt());
        }
    }
}
