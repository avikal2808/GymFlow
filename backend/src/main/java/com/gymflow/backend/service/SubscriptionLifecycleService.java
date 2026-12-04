package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.GymTier;
import com.gymflow.backend.domain.SubscriptionStatus;
import com.gymflow.backend.repository.GymRepository;
import com.gymflow.backend.repository.MemberRepository;
import com.gymflow.backend.security.AuthPrincipal;
import com.gymflow.backend.security.SecurityUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The single authoritative service for changing a gym's GymFlow subscription
 * status and tier. Every other code path — the existing
 * {@code /api/internal/**} PATCH flow and the future {@code /api/admin/**}
 * management flow — must delegate here rather than mutating
 * {@code subscription_status}, {@code tier}, {@code grace_ends_at},
 * {@code suspension_reason} or {@code suspended_at} directly.
 *
 * <p>Guarantees:</p>
 * <ul>
 *   <li>Only the transitions in {@link #ALLOWED_TRANSITIONS} are permitted;
 *       anything else fails with {@code 409 ILLEGAL_SUBSCRIPTION_TRANSITION}.
 *       {@code CANCELLED} is terminal and there is no path back to {@code TRIAL}.</li>
 *   <li>Suspension requires a non-blank reason (≤ 500 chars) and records
 *       {@code suspension_reason} + {@code suspended_at}; reactivation clears both.</li>
 *   <li>A grace period is only valid while {@code PAST_DUE}, must end in the
 *       future and after the trial end date; entering {@code ACTIVE} clears it.</li>
 *   <li>Tier changes are validated and audited (never a silent field update);
 *       a downgrade only lowers {@code active_member_limit} and never touches
 *       existing members/records.</li>
 *   <li>Every applied change writes one audit row in the <strong>same</strong>
 *       transaction via {@link AdminAuditService}.</li>
 * </ul>
 *
 * <p>Optimistic-lock conflicts still surface as {@code 409 CONCURRENT_UPDATE}:
 * the {@code Gym} {@code @Version} check runs on the explicit flush below and the
 * exception is translated by {@code GlobalExceptionHandler}.</p>
 */
@Service
public class SubscriptionLifecycleService {

    public static final String ACTION_STATUS_CHANGED = "SUBSCRIPTION_STATUS_CHANGED";
    public static final String ACTION_TIER_CHANGED = "SUBSCRIPTION_TIER_CHANGED";

    private static final int MAX_REASON_LENGTH = 500;

    private static final Map<SubscriptionStatus, Set<SubscriptionStatus>> ALLOWED_TRANSITIONS = Map.of(
            SubscriptionStatus.TRIAL, Set.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.SUSPENDED),
            SubscriptionStatus.ACTIVE, Set.of(SubscriptionStatus.PAST_DUE, SubscriptionStatus.SUSPENDED,
                    SubscriptionStatus.CANCELLED),
            SubscriptionStatus.PAST_DUE, Set.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.SUSPENDED,
                    SubscriptionStatus.CANCELLED),
            SubscriptionStatus.SUSPENDED, Set.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.CANCELLED),
            SubscriptionStatus.CANCELLED, Set.of());

    private final GymRepository gymRepository;
    private final MemberRepository memberRepository;
    private final AdminAuditService adminAuditService;
    private final Clock clock;

    public SubscriptionLifecycleService(GymRepository gymRepository,
                                        MemberRepository memberRepository,
                                        AdminAuditService adminAuditService,
                                        Clock clock) {
        this.gymRepository = gymRepository;
        this.memberRepository = memberRepository;
        this.adminAuditService = adminAuditService;
        this.clock = clock;
    }

    /**
     * Requested lifecycle change. Any component may be {@code null} (omitted).
     * {@code reason} is required only when {@code status == SUSPENDED}.
     */
    public record Change(SubscriptionStatus status, GymTier tier, Instant graceEndsAt, String reason) {
    }

    /**
     * System/internal-driven change. Recorded with {@code actor_type=SYSTEM} and no
     * invented human identity.
     */
    @Transactional
    public Gym applySystemChange(UUID gymId, Change change) {
        return apply(gymId, change, AdminAuditService.Actor.system());
    }

    /**
     * Administrator-driven change. The actor is taken from the authenticated
     * SUPER_ADMIN principal — never from the request payload — and recorded as
     * {@code actor_type=ADMIN}.
     */
    @Transactional
    public Gym applyAdminChange(UUID gymId, Change change) {
        AuthPrincipal admin = SecurityUtils.requireSuperAdmin();
        return apply(gymId, change, AdminAuditService.Actor.admin(admin.userId(), admin.email()));
    }

    private Gym apply(UUID gymId, Change change, AdminAuditService.Actor actor) {
        Gym gym = gymRepository.findById(gymId)
                .orElseThrow(() -> ApiException.notFound("GYM_NOT_FOUND", "Gym account not found"));

        SubscriptionStatus currentStatus = gym.getSubscriptionStatus();
        GymTier currentTier = gym.getTier();
        Instant previousGrace = gym.getGraceEndsAt();
        Instant now = Instant.now(clock);

        SubscriptionStatus targetStatus = change.status();
        boolean statusChanged = targetStatus != null && targetStatus != currentStatus;
        boolean suspending = targetStatus == SubscriptionStatus.SUSPENDED;

        // --- validation (all before any mutation) ---
        if (statusChanged) {
            assertTransitionAllowed(currentStatus, targetStatus);
        }

        String reason = normalizeReason(change.reason());
        if (suspending) {
            if (reason == null) {
                throw ApiException.badRequest("REASON_REQUIRED",
                        "A suspension reason is required when suspending a gym");
            }
            if (reason.length() > MAX_REASON_LENGTH) {
                throw ApiException.badRequest("INVALID_REASON",
                        "The suspension reason must be at most " + MAX_REASON_LENGTH + " characters");
            }
        } else if (reason != null) {
            throw ApiException.badRequest("INVALID_REASON",
                    "A suspension reason is only valid when the target status is SUSPENDED");
        }

        SubscriptionStatus effectiveStatus = targetStatus == null ? currentStatus : targetStatus;
        Instant targetGrace = change.graceEndsAt();
        if (targetGrace != null) {
            assertGraceAllowed(effectiveStatus, targetGrace, gym.getTrialEndsAt(), now);
        }
        // A grace-only change (same status) still mutates grace_ends_at and must be
        // audited; an unchanged value must not create a redundant audit row.
        boolean graceChanged = targetGrace != null && !Objects.equals(targetGrace, previousGrace);

        // --- mutation ---
        GymTier targetTier = change.tier();
        boolean tierChanged = targetTier != null && targetTier != currentTier;
        if (tierChanged) {
            gym.applyTier(targetTier);
        }

        if (statusChanged) {
            gym.setSubscriptionStatus(targetStatus);
        }
        if (suspending) {
            gym.setSuspensionReason(reason);
            gym.setSuspendedAt(now);
        } else if (targetStatus == SubscriptionStatus.ACTIVE) {
            // Entering ACTIVE clears suspension metadata and any grace period.
            gym.setSuspensionReason(null);
            gym.setSuspendedAt(null);
            gym.setGraceEndsAt(null);
        }
        if (targetGrace != null) {
            gym.setGraceEndsAt(targetGrace);
        }

        // Flush so the @Version check (optimistic lock) surfaces here.
        gymRepository.saveAndFlush(gym);

        // --- audit (last, same transaction) ---
        if (statusChanged || suspending || graceChanged) {
            adminAuditService.record(actor, gym, ACTION_STATUS_CHANGED, reason,
                    statusDetails(currentStatus, effectiveStatus, previousGrace, gym));
        }
        if (tierChanged) {
            adminAuditService.record(actor, gym, ACTION_TIER_CHANGED, null,
                    tierDetails(currentTier, targetTier, gym));
        }
        return gym;
    }

    private void assertTransitionAllowed(SubscriptionStatus from, SubscriptionStatus to) {
        Set<SubscriptionStatus> allowed = ALLOWED_TRANSITIONS.getOrDefault(from, Set.of());
        if (!allowed.contains(to)) {
            throw ApiException.conflict("ILLEGAL_SUBSCRIPTION_TRANSITION",
                    "A subscription cannot move from " + from + " to " + to);
        }
    }

    private void assertGraceAllowed(SubscriptionStatus effectiveStatus, Instant grace,
                                    Instant trialEndsAt, Instant now) {
        if (effectiveStatus != SubscriptionStatus.PAST_DUE) {
            throw ApiException.badRequest("INVALID_GRACE_PERIOD",
                    "A grace period is only valid while the subscription is PAST_DUE");
        }
        if (!grace.isAfter(now)) {
            throw ApiException.badRequest("INVALID_GRACE_PERIOD",
                    "The grace period must end in the future");
        }
        if (trialEndsAt != null && !grace.isAfter(trialEndsAt)) {
            throw ApiException.badRequest("INVALID_GRACE_PERIOD",
                    "The grace period must end after the trial end date");
        }
    }

    private Map<String, Object> statusDetails(SubscriptionStatus previous, SubscriptionStatus next,
                                             Instant previousGrace, Gym gym) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("previousStatus", previous.name());
        details.put("newStatus", next.name());
        details.put("previousGraceEndsAt", previousGrace == null ? null : previousGrace.toString());
        details.put("newGraceEndsAt", gym.getGraceEndsAt() == null ? null : gym.getGraceEndsAt().toString());
        details.put("suspensionReason", gym.getSuspensionReason());
        return details;
    }

    private Map<String, Object> tierDetails(GymTier previous, GymTier next, Gym gym) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("previousTier", previous.name());
        details.put("newTier", next.name());
        details.put("activeMemberLimit", gym.getActiveMemberLimit());
        details.put("activeMembers", memberRepository.countByGymIdAndArchivedFalse(gym.getId()));
        return details;
    }

    private static String normalizeReason(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
