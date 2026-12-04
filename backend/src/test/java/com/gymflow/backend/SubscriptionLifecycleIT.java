package com.gymflow.backend;

import com.gymflow.backend.domain.AdminAuditLog;
import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.GymTier;
import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.MembershipPlan;
import com.gymflow.backend.domain.PaymentMethod;
import com.gymflow.backend.domain.Role;
import com.gymflow.backend.domain.SubscriptionStatus;
import com.gymflow.backend.repository.AdminAuditLogRepository;
import com.gymflow.backend.security.AuthPrincipal;
import com.gymflow.backend.service.AdminAuditService;
import com.gymflow.backend.service.SubscriptionLifecycleService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Method;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stage 4 — subscription lifecycle and audit.
 *
 * <p>Exercises the single authoritative {@link SubscriptionLifecycleService}
 * through the live {@code /api/internal/**} PATCH flow (SYSTEM attribution) and
 * directly for the ADMIN path (no admin controller exists until Stage 5), and
 * verifies the append-only {@link AdminAuditService} rows that accompany every
 * successful mutation.</p>
 */
class SubscriptionLifecycleIT extends IntegrationTestSupport {

    @Autowired
    private SubscriptionLifecycleService lifecycleService;
    @Autowired
    private AdminAuditService auditService;
    @Autowired
    private AdminAuditLogRepository auditLogRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private PlatformTransactionManager transactionManager;

    // ------------------------------------------------------------------ transitions

    @Test
    void trialToActiveAndActiveToPastDueSucceed() throws Exception {
        Tenant tenant = createTenant("trial-active");
        setStatus(tenant, SubscriptionStatus.TRIAL);

        patchSubscription(tenant.gym().getId(), "{\"status\":\"ACTIVE\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionStatus").value("ACTIVE"));

        patchSubscription(tenant.gym().getId(), "{\"status\":\"PAST_DUE\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionStatus").value("PAST_DUE"));
    }

    @Test
    void pastDueToActiveSucceeds() throws Exception {
        Tenant tenant = createTenant("pastdue-active");
        setStatus(tenant, SubscriptionStatus.PAST_DUE);

        patchSubscription(tenant.gym().getId(), "{\"status\":\"ACTIVE\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionStatus").value("ACTIVE"));
    }

    @Test
    void suspensionAndReactivationSucceed() throws Exception {
        Tenant tenant = createTenant("suspend-cycle");

        patchSubscription(tenant.gym().getId(), "{\"status\":\"SUSPENDED\",\"reason\":\"non-payment\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionStatus").value("SUSPENDED"));

        patchSubscription(tenant.gym().getId(), "{\"status\":\"ACTIVE\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionStatus").value("ACTIVE"));
    }

    @Test
    void cancelledIsTerminal() throws Exception {
        Tenant tenant = createTenant("cancelled-terminal");

        patchSubscription(tenant.gym().getId(), "{\"status\":\"CANCELLED\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionStatus").value("CANCELLED"));

        patchSubscription(tenant.gym().getId(), "{\"status\":\"ACTIVE\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_SUBSCRIPTION_TRANSITION"));

        patchSubscription(tenant.gym().getId(), "{\"status\":\"SUSPENDED\",\"reason\":\"late\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_SUBSCRIPTION_TRANSITION"));
    }

    @Test
    void noTransitionBackToTrial() throws Exception {
        Tenant tenant = createTenant("no-trial");

        patchSubscription(tenant.gym().getId(), "{\"status\":\"TRIAL\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_SUBSCRIPTION_TRANSITION"));
    }

    @Test
    void trialCannotSkipStraightToPastDue() throws Exception {
        Tenant tenant = createTenant("trial-pastdue");
        setStatus(tenant, SubscriptionStatus.TRIAL);

        patchSubscription(tenant.gym().getId(), "{\"status\":\"PAST_DUE\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_SUBSCRIPTION_TRANSITION"));
    }

    @Test
    void suspendedCannotMoveToPastDue() throws Exception {
        Tenant tenant = createTenant("suspended-pastdue");
        setStatus(tenant, SubscriptionStatus.SUSPENDED);

        patchSubscription(tenant.gym().getId(), "{\"status\":\"PAST_DUE\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_SUBSCRIPTION_TRANSITION"));
    }

    @Test
    void trialToSuspendedSucceeds() throws Exception {
        Tenant tenant = createTenant("trial-suspended");
        setStatus(tenant, SubscriptionStatus.TRIAL);

        patchSubscription(tenant.gym().getId(), "{\"status\":\"SUSPENDED\",\"reason\":\"trial expired\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionStatus").value("SUSPENDED"));
    }

    @Test
    void pastDueToSuspendedSucceeds() throws Exception {
        Tenant tenant = createTenant("pastdue-suspended");
        setStatus(tenant, SubscriptionStatus.PAST_DUE);

        patchSubscription(tenant.gym().getId(), "{\"status\":\"SUSPENDED\",\"reason\":\"grace over\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionStatus").value("SUSPENDED"));
    }

    @Test
    void pastDueToCancelledSucceeds() throws Exception {
        Tenant tenant = createTenant("pastdue-cancelled");
        setStatus(tenant, SubscriptionStatus.PAST_DUE);

        patchSubscription(tenant.gym().getId(), "{\"status\":\"CANCELLED\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionStatus").value("CANCELLED"));
    }

    @Test
    void suspendedToCancelledSucceeds() throws Exception {
        Tenant tenant = createTenant("suspended-cancelled");
        setStatus(tenant, SubscriptionStatus.SUSPENDED);

        patchSubscription(tenant.gym().getId(), "{\"status\":\"CANCELLED\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionStatus").value("CANCELLED"));
    }

    @Test
    void suspensionRequiresANonBlankReason() throws Exception {
        Tenant tenant = createTenant("suspend-reason");

        patchSubscription(tenant.gym().getId(), "{\"status\":\"SUSPENDED\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REASON_REQUIRED"));

        patchSubscription(tenant.gym().getId(), "{\"status\":\"SUSPENDED\",\"reason\":\"   \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
    }

    @Test
    void suspensionReasonOver500CharactersIsRejected() throws Exception {
        Tenant tenant = createTenant("suspend-long");
        String tooLong = "x".repeat(501);

        patchSubscription(tenant.gym().getId(),
                "{\"status\":\"SUSPENDED\",\"reason\":\"" + tooLong + "\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void reasonOnANonSuspendedStatusIsRejected() throws Exception {
        Tenant tenant = createTenant("reason-nonsuspend");
        setStatus(tenant, SubscriptionStatus.PAST_DUE);

        patchSubscription(tenant.gym().getId(), "{\"status\":\"ACTIVE\",\"reason\":\"nope\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REASON"));
    }

    @Test
    void suspensionRecordsMetadataAndAudit() throws Exception {
        Tenant tenant = createTenant("suspend-meta");

        patchSubscription(tenant.gym().getId(), "{\"status\":\"SUSPENDED\",\"reason\":\"non-payment\"}")
                .andExpect(status().isOk());

        var gym = gymRepository.findById(tenant.gym().getId()).orElseThrow();
        assertThat(gym.getSuspensionReason()).isEqualTo("non-payment");
        assertThat(gym.getSuspendedAt()).isNotNull();

        List<AdminAuditLog> audits =
                auditLogRepository.findByGymIdOrderByCreatedAtDesc(tenant.gym().getId());
        assertThat(audits).hasSize(1);
        assertThat(audits.get(0).getReason()).isEqualTo("non-payment");
        assertThat(audits.get(0).getDetails()).contains("\"suspensionReason\":\"non-payment\"");
    }

    @Test
    void reactivationClearsSuspensionMetadata() throws Exception {
        Tenant tenant = createTenant("reactivate-clear");

        patchSubscription(tenant.gym().getId(), "{\"status\":\"SUSPENDED\",\"reason\":\"non-payment\"}")
                .andExpect(status().isOk());
        patchSubscription(tenant.gym().getId(), "{\"status\":\"ACTIVE\"}")
                .andExpect(status().isOk());

        var gym = gymRepository.findById(tenant.gym().getId()).orElseThrow();
        assertThat(gym.getSuspensionReason()).isNull();
        assertThat(gym.getSuspendedAt()).isNull();
    }

    // --------------------------------------------------------------------- tiers

    @Test
    void starterUpgradeToProThenDowngradeBackToStarter() throws Exception {
        Tenant tenant = createTenant("tier-cycle");
        setTier(tenant, GymTier.STARTER);

        patchSubscription(tenant.gym().getId(), "{\"tier\":\"PRO\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tier").value("PRO"))
                .andExpect(jsonPath("$.memberLimit").value(200));

        patchSubscription(tenant.gym().getId(), "{\"tier\":\"STARTER\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tier").value("STARTER"))
                .andExpect(jsonPath("$.memberLimit").value(100));
    }

    @Test
    void tierChangesAreAuditedAndNeverSilent() throws Exception {
        Tenant tenant = createTenant("tier-audit");
        setTier(tenant, GymTier.STARTER);

        patchSubscription(tenant.gym().getId(), "{\"tier\":\"PRO\"}").andExpect(status().isOk());

        List<AdminAuditLog> audits =
                auditLogRepository.findByGymIdOrderByCreatedAtDesc(tenant.gym().getId());
        assertThat(audits).hasSize(1);
        AdminAuditLog entry = audits.get(0);
        assertThat(entry.getAction()).isEqualTo("SUBSCRIPTION_TIER_CHANGED");
        assertThat(entry.getDetails())
                .contains("\"previousTier\":\"STARTER\"")
                .contains("\"newTier\":\"PRO\"")
                .contains("\"activeMemberLimit\":200");
    }

    @Test
    void downgradePreservesMembersMembershipsAndPayments() throws Exception {
        Tenant tenant = createTenant("downgrade-preserve");
        Member one = createMember(tenant, "Member One", uniquePhone());
        Member two = createMember(tenant, "Member Two", uniquePhone());
        Member three = createMember(tenant, "Member Three", uniquePhone());
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        var membership = createMembership(tenant, one, plan, LocalDate.now());
        createPayment(tenant, one, membership, "1500.00", PaymentMethod.CASH, Instant.now());

        patchSubscription(tenant.gym().getId(), "{\"tier\":\"STARTER\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tier").value("STARTER"));

        // No member, membership or payment was deleted or archived by the downgrade.
        assertThat(memberRepository.findById(one.getId())).isPresent();
        assertThat(memberRepository.findById(two.getId())).isPresent();
        assertThat(memberRepository.findById(three.getId())).isPresent();
        assertThat(memberRepository.countByGymIdAndArchivedFalse(tenant.gym().getId())).isEqualTo(3);
        assertThat(membershipRepository.count()).isEqualTo(1);
        assertThat(paymentRepository.count()).isEqualTo(1);
    }

    @Test
    void overLimitGymBlocksAddAndRestoreButKeepsReadsAndExports() throws Exception {
        Tenant tenant = createTenant("over-limit");
        // Simulate a gym whose active-member count exceeds its (new) tier limit, as
        // after a downgrade. The real limits are 100/200, so a small limit is used
        // to reach the same state without creating hundreds of rows.
        tenant.gym().setActiveMemberLimit(2);
        gymRepository.save(tenant.gym());

        postMember(tenant, "One").andExpect(status().isCreated());
        String secondId = jsonValue(postMember(tenant, "Two").andExpect(status().isCreated())
                .andReturn(), "$.id");

        postMember(tenant, "Three")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MEMBER_LIMIT_REACHED"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("PRO")))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("upgrade")));

        // Reads and exports stay available while over limit.
        mockMvc.perform(get("/api/members").header("Authorization", tenant.bearer()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/members/export").header("Authorization", tenant.bearer()))
                .andExpect(status().isOk());

        // Restorations above the limit are blocked too; freeing a slot unblocks them.
        String firstId = jsonValue(mockMvc.perform(get("/api/members")
                        .param("size", "1")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andReturn(), "$.content[0].id");

        mockMvc.perform(post("/api/members/" + firstId + "/archive")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk());
        postMember(tenant, "Three").andExpect(status().isCreated());

        mockMvc.perform(post("/api/members/" + firstId + "/restore")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MEMBER_LIMIT_REACHED"));

        mockMvc.perform(post("/api/members/" + secondId + "/archive")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/members/" + firstId + "/restore")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk());
    }

    // --------------------------------------------------------------------- grace

    @Test
    void validFutureGraceOnPastDueSucceedsThenActiveClearsIt() throws Exception {
        Tenant tenant = createTenant("grace-valid");
        String grace = Instant.now().plus(Duration.ofDays(3)).toString();

        patchSubscription(tenant.gym().getId(), "{\"status\":\"PAST_DUE\",\"graceEndsAt\":\"" + grace + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionStatus").value("PAST_DUE"));

        assertThat(gymRepository.findById(tenant.gym().getId()).orElseThrow().getGraceEndsAt()).isNotNull();

        patchSubscription(tenant.gym().getId(), "{\"status\":\"ACTIVE\"}")
                .andExpect(status().isOk());

        // The grace period is cleared on the entity.
        assertThat(gymRepository.findById(tenant.gym().getId()).orElseThrow().getGraceEndsAt()).isNull();

        // Read the audit row back through the repository and assert all four expected
        // values, including an explicit JSON null for the cleared grace period.
        AdminAuditLog active = auditLogRepository
                .findByGymIdOrderByCreatedAtDesc(tenant.gym().getId()).get(0);
        assertThat(active.getDetails())
                .contains("\"previousStatus\":\"PAST_DUE\"")
                .contains("\"newStatus\":\"ACTIVE\"")
                .contains("\"previousGraceEndsAt\":\"" + grace + "\"")
                .contains("\"newGraceEndsAt\":null");

        // Also assert the raw persisted column (not just the in-memory entity) stores the
        // explicit null.
        gymRepository.flush();
        String persistedDetails = jdbcTemplate.queryForObject(
                "select details from admin_audit_log where gym_id = ? and details like ?",
                String.class, tenant.gym().getId(), "%\"newStatus\":\"ACTIVE\"%");
        assertThat(persistedDetails)
                .contains("\"previousGraceEndsAt\":\"" + grace + "\"")
                .contains("\"newGraceEndsAt\":null");
    }

    @Test
    void expiredGraceIsRejected() throws Exception {
        Tenant tenant = createTenant("grace-expired");
        String past = Instant.now().minus(Duration.ofHours(1)).toString();

        patchSubscription(tenant.gym().getId(), "{\"status\":\"PAST_DUE\",\"graceEndsAt\":\"" + past + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_GRACE_PERIOD"));
    }

    @Test
    void graceOnANonPastDueStatusIsRejected() throws Exception {
        Tenant tenant = createTenant("grace-badstatus");
        String future = Instant.now().plus(Duration.ofDays(3)).toString();

        patchSubscription(tenant.gym().getId(), "{\"graceEndsAt\":\"" + future + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_GRACE_PERIOD"));
    }

    @Test
    void graceBeforeTheTrialEndDateIsRejected() throws Exception {
        Tenant tenant = createTenant("grace-trial-conflict");
        // createTenant sets trialEndsAt to +1 day; a grace within that window conflicts.
        String withinTrial = Instant.now().plus(Duration.ofHours(12)).toString();

        patchSubscription(tenant.gym().getId(), "{\"status\":\"PAST_DUE\",\"graceEndsAt\":\"" + withinTrial + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_GRACE_PERIOD"));
    }

    @Test
    void graceOnlyChangeOnPastDueIsAuditedWithPreviousAndNewGrace() throws Exception {
        Tenant tenant = createTenant("grace-only-audit");
        UUID gymId = tenant.gym().getId();
        String firstGrace = Instant.now().plus(Duration.ofDays(4)).toString();
        String secondGrace = Instant.now().plus(Duration.ofDays(6)).toString();

        patchSubscription(gymId, "{\"status\":\"PAST_DUE\",\"graceEndsAt\":\"" + firstGrace + "\"}")
                .andExpect(status().isOk());

        // Grace-only change: the status stays PAST_DUE, so only the grace value moves.
        patchSubscription(gymId, "{\"status\":\"PAST_DUE\",\"graceEndsAt\":\"" + secondGrace + "\"}")
                .andExpect(status().isOk());

        List<AdminAuditLog> audits = auditLogRepository.findByGymIdOrderByCreatedAtDesc(gymId);
        assertThat(audits).hasSize(2);
        AdminAuditLog latest = audits.get(0);
        assertThat(latest.getAction()).isEqualTo("SUBSCRIPTION_STATUS_CHANGED");
        assertThat(latest.getDetails())
                .contains("\"previousStatus\":\"PAST_DUE\"")
                .contains("\"newStatus\":\"PAST_DUE\"")
                .contains("\"previousGraceEndsAt\":\"" + firstGrace + "\"")
                .contains("\"newGraceEndsAt\":\"" + secondGrace + "\"");
    }

    @Test
    void unchangedGraceValueCreatesNoAdditionalAuditRow() throws Exception {
        Tenant tenant = createTenant("grace-unchanged");
        UUID gymId = tenant.gym().getId();
        String grace = Instant.now().plus(Duration.ofDays(4)).toString();

        patchSubscription(gymId, "{\"status\":\"PAST_DUE\",\"graceEndsAt\":\"" + grace + "\"}")
                .andExpect(status().isOk());

        // Re-sending the identical status + grace is a no-op and must not audit.
        patchSubscription(gymId, "{\"status\":\"PAST_DUE\",\"graceEndsAt\":\"" + grace + "\"}")
                .andExpect(status().isOk());

        assertThat(auditLogRepository.findByGymIdOrderByCreatedAtDesc(gymId)).hasSize(1);
    }

    @Test
    void explicitNullOrOmittedGraceIsTreatedAsNotProvidedAndPreservesExistingGrace() throws Exception {
        Tenant tenant = createTenant("grace-null-noop");
        UUID gymId = tenant.gym().getId();
        String grace = Instant.now().plus(Duration.ofDays(3)).toString();

        patchSubscription(gymId, "{\"status\":\"PAST_DUE\",\"graceEndsAt\":\"" + grace + "\"}")
                .andExpect(status().isOk());

        // Explicit null and omitted grace are indistinguishable at the API boundary
        // (both deserialize to null = "not provided"): an existing grace is preserved
        // and neither request writes a redundant audit row. Clearing is only expressed
        // by moving to a status that has no grace period (e.g. ACTIVE).
        patchSubscription(gymId, "{\"status\":\"PAST_DUE\",\"graceEndsAt\":null}")
                .andExpect(status().isOk());
        patchSubscription(gymId, "{\"status\":\"PAST_DUE\"}")
                .andExpect(status().isOk());

        assertThat(gymRepository.findById(gymId).orElseThrow().getGraceEndsAt())
                .isEqualTo(Instant.parse(grace));
        assertThat(auditLogRepository.findByGymIdOrderByCreatedAtDesc(gymId)).hasSize(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void graceChangeRollsBackWithItsAuditRow() {
        // This test opts out of the shared test transaction so it can commit a
        // baseline and then force a real rollback: the audit row (written with
        // REQUIRED propagation) must roll back together with the grace mutation.
        // Truncate to micros: the H2 timestamp column keeps microsecond precision,
        // so a nanosecond-precision Instant would not round-trip exactly.
        String firstGrace = Instant.now().plus(Duration.ofDays(4)).truncatedTo(ChronoUnit.MICROS).toString();
        Gym gym = new Gym();
        gym.setName("Rollback Gym");
        gym.setOwnerName("Rollback Owner");
        gym.setEmail("rollback-" + UUID.randomUUID() + "@example.com");
        gym.applyTier(GymTier.PRO);
        gym.setSubscriptionStatus(SubscriptionStatus.PAST_DUE);
        gym.setTrialEndsAt(Instant.now().plus(Duration.ofDays(1)));
        gym.setGraceEndsAt(Instant.parse(firstGrace));
        UUID gymId = gymRepository.saveAndFlush(gym).getId();
        try {
            String secondGrace = Instant.now().plus(Duration.ofDays(7)).toString();
            TransactionTemplate tx = new TransactionTemplate(transactionManager);
            tx.executeWithoutResult(txStatus -> {
                lifecycleService.applySystemChange(gymId,
                        new SubscriptionLifecycleService.Change(null, null, Instant.parse(secondGrace), null));
                // Force the pending audit insert to flush so the rollback undoes a real row.
                assertThat(auditLogRepository.findByGymIdOrderByCreatedAtDesc(gymId)).hasSize(1);
                txStatus.setRollbackOnly();
            });

            // Neither the grace change nor its audit row survived the rollback.
            assertThat(jdbcTemplate.queryForObject(
                    "select count(*) from admin_audit_log where gym_id = ?", Integer.class, gymId)).isZero();
            java.sql.Timestamp storedGrace = jdbcTemplate.queryForObject(
                    "select grace_ends_at from gyms where id = ?", java.sql.Timestamp.class, gymId);
            assertThat(storedGrace.toInstant()).isEqualTo(Instant.parse(firstGrace));
        } finally {
            jdbcTemplate.execute("delete from admin_audit_log");
            jdbcTemplate.execute("delete from gyms");
        }
    }

    @Test
    void graceExpiryBlocksWritesWith402WhileSuspensionKeepsItsOwnCode() throws Exception {
        Tenant expired = createTenant("grace-expired-402");
        expired.gym().setSubscriptionStatus(SubscriptionStatus.PAST_DUE);
        expired.gym().setGraceEndsAt(Instant.now().minus(Duration.ofHours(2)));
        gymRepository.save(expired.gym());

        mockMvc.perform(post("/api/members")
                        .header("Authorization", expired.bearer())
                        .contentType(json())
                        .content("{\"name\":\"Blocked\",\"phone\":\"" + uniquePhone() + "\"}"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_GRACE_EXPIRED"));

        Tenant suspended = createTenant("suspended-402");
        setStatus(suspended, SubscriptionStatus.SUSPENDED);

        mockMvc.perform(post("/api/members")
                        .header("Authorization", suspended.bearer())
                        .contentType(json())
                        .content("{\"name\":\"Blocked\",\"phone\":\"" + uniquePhone() + "\"}"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_SUSPENDED"));
    }

    // --------------------------------------------------------------------- audit

    @Test
    void internalMutationIsAttributedToSystem() throws Exception {
        Tenant tenant = createTenant("audit-system");

        patchSubscription(tenant.gym().getId(), "{\"status\":\"PAST_DUE\"}")
                .andExpect(status().isOk());

        List<AdminAuditLog> audits =
                auditLogRepository.findByGymIdOrderByCreatedAtDesc(tenant.gym().getId());
        assertThat(audits).hasSize(1);
        AdminAuditLog entry = audits.get(0);
        assertThat(entry.getAction()).isEqualTo("SUBSCRIPTION_STATUS_CHANGED");
        assertThat(entry.getActorType()).isEqualTo("SYSTEM");
        assertThat(entry.getActorUser()).isNull();
        assertThat(entry.getActorEmail()).isNull();
        assertThat(entry.getDetails())
                .contains("\"previousStatus\":\"ACTIVE\"")
                .contains("\"newStatus\":\"PAST_DUE\"");
    }

    @Test
    void failedMutationWritesNoSuccessAuditEntry() throws Exception {
        Tenant tenant = createTenant("audit-failure");

        // An illegal transition (ACTIVE -> TRIAL) must leave no audit row behind.
        patchSubscription(tenant.gym().getId(), "{\"status\":\"TRIAL\"}")
                .andExpect(status().isConflict());

        assertThat(auditLogRepository.findByGymIdOrderByCreatedAtDesc(tenant.gym().getId())).isEmpty();
        assertThat(gymRepository.findById(tenant.gym().getId()).orElseThrow().getSubscriptionStatus())
                .isEqualTo(SubscriptionStatus.ACTIVE);
    }

    @Test
    void adminMutationIsAttributedToTheAuthenticatedSuperAdmin() {
        Tenant tenant = createTenant("audit-admin");
        AppUser admin = createSuperAdmin("lifecycle-actor");

        AuthPrincipal principal = new AuthPrincipal(admin.getId(), null, Role.SUPER_ADMIN,
                admin.getEmail(), admin.getName(), 0);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
        try {
            lifecycleService.applyAdminChange(tenant.gym().getId(),
                    new SubscriptionLifecycleService.Change(
                            SubscriptionStatus.PAST_DUE, null, null, null));
        } finally {
            SecurityContextHolder.clearContext();
        }

        List<AdminAuditLog> audits =
                auditLogRepository.findByGymIdOrderByCreatedAtDesc(tenant.gym().getId());
        assertThat(audits).hasSize(1);
        AdminAuditLog entry = audits.get(0);
        assertThat(entry.getActorType()).isEqualTo("ADMIN");
        assertThat(entry.getActorEmail()).isEqualTo(admin.getEmail());
        assertThat(entry.getActorUser()).isNotNull();
        assertThat(entry.getActorUser().getId()).isEqualTo(admin.getId());
        assertThat(entry.getDetails()).contains("\"newStatus\":\"PAST_DUE\"");
    }

    @Test
    void sensitiveValuesAreNeverPersistedInAuditDetails() {
        Tenant tenant = createTenant("audit-secret");
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("newStatus", "ACTIVE");
        details.put("password", "S3cret!");
        details.put("passwordHash", "$2a$10$deadbeefhash");
        details.put("jwt", "eyJhbGciOiJIUzI1NiJ9.payload.sig");
        details.put("refreshToken", "refresh-abc-123");
        details.put("internalApiKey", "test-internal-api-key");
        details.put("whatsappSecret", "app-secret");

        auditService.record(AdminAuditService.Actor.system(), tenant.gym(), "TEST_ACTION", null, details);

        List<AdminAuditLog> audits =
                auditLogRepository.findByGymIdOrderByCreatedAtDesc(tenant.gym().getId());
        assertThat(audits).hasSize(1);
        String stored = audits.get(0).getDetails();
        assertThat(stored).contains("\"newStatus\":\"ACTIVE\"");
        assertThat(stored)
                .doesNotContain("password")
                .doesNotContain("passwordHash")
                .doesNotContain("S3cret")
                .doesNotContain("deadbeef")
                .doesNotContain("jwt")
                .doesNotContain("eyJhbGci")
                .doesNotContain("refreshToken")
                .doesNotContain("refresh-abc")
                .doesNotContain("internalApiKey")
                .doesNotContain("whatsappSecret")
                .doesNotContain("app-secret");
    }

    @Test
    void auditTrailExposesNoUpdateOrDeleteOperations() {
        // AdminAuditLogRepository is read-only: it uses the minimal Spring Data
        // Repository marker (no inherited JpaRepository/CrudRepository) and declares
        // no save/delete/update method, so audit rows can only be inserted via
        // EntityManager.persist. Application-level append-only protection only.
        assertThat(org.springframework.data.jpa.repository.JpaRepository.class
                .isAssignableFrom(AdminAuditLogRepository.class)).isFalse();
        assertThat(org.springframework.data.repository.CrudRepository.class
                .isAssignableFrom(AdminAuditLogRepository.class)).isFalse();

        List<String> repositoryMutating = Arrays.stream(AdminAuditLogRepository.class.getMethods())
                .map(Method::getName)
                .filter(name -> name.startsWith("delete") || name.startsWith("update")
                        || name.startsWith("save"))
                .toList();
        assertThat(repositoryMutating).isEmpty();
        assertThat(declaredMutatingMethods(AdminAuditService.class)).isEmpty();
    }

    // -------------------------------------------------------- integration/regression

    @Test
    void internalSubscriptionUpdateStillWorksAndReturnsTheGymPayload() throws Exception {
        Tenant tenant = createTenant("internal-regression");

        patchSubscription(tenant.gym().getId(), "{\"status\":\"PAST_DUE\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(tenant.gym().getId().toString()))
                .andExpect(jsonPath("$.subscriptionStatus").value("PAST_DUE"))
                .andExpect(jsonPath("$.tier").value("PRO"));
    }

    @Test
    void internalFlowDelegatesToTheAuthoritativeLifecycleValidation() throws Exception {
        Tenant tenant = createTenant("internal-delegates");
        setStatus(tenant, SubscriptionStatus.CANCELLED);

        // Before Stage 4 this blind field update would have been accepted. It is now
        // rejected by the centralised lifecycle (proving the internal path delegates).
        patchSubscription(tenant.gym().getId(), "{\"status\":\"ACTIVE\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_SUBSCRIPTION_TRANSITION"));

        assertThat(gymRepository.findById(tenant.gym().getId()).orElseThrow().getSubscriptionStatus())
                .isEqualTo(SubscriptionStatus.CANCELLED);
    }

    @Test
    void suspensionBlocksOwnerWritesWith402WhileReadsRemainAvailable() throws Exception {
        Tenant tenant = createTenant("suspension-402");

        patchSubscription(tenant.gym().getId(), "{\"status\":\"SUSPENDED\",\"reason\":\"payment overdue\"}")
                .andExpect(status().isOk());

        // Writes are rejected with the unchanged 402 SUBSCRIPTION_SUSPENDED contract.
        mockMvc.perform(post("/api/members")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"name\":\"Blocked\",\"phone\":\"" + uniquePhone() + "\"}"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_SUSPENDED"));

        // Reads remain available (profile + usage + member list).
        mockMvc.perform(get("/api/gym").header("Authorization", tenant.bearer()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/gym/usage").header("Authorization", tenant.bearer()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/members").header("Authorization", tenant.bearer()))
                .andExpect(status().isOk());
    }

    @Test
    void optimisticLockConflictsSurfaceAsHttp409ConcurrentUpdate() throws Exception {
        Tenant tenant = createTenant("optimistic-lock");
        UUID gymId = tenant.gym().getId();

        // Flush the insert so the row exists, then simulate a concurrent writer that
        // advances the row version behind the still-managed entity. The lifecycle
        // service's explicit flush surfaces the stale @Version as an optimistic-lock
        // failure, which GlobalExceptionHandler maps to HTTP 409 CONCURRENT_UPDATE.
        gymRepository.flush();
        jdbcTemplate.update("update gyms set version = version + 1 where id = ?", gymId);

        patchSubscription(gymId, "{\"status\":\"PAST_DUE\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_UPDATE"));
    }

    // -------------------------------------------------------------------- helpers

    private ResultActions patchSubscription(UUID gymId, String body) throws Exception {
        return mockMvc.perform(patch("/api/internal/gyms/" + gymId + "/subscription")
                .header("X-Internal-Api-Key", INTERNAL_KEY)
                .contentType(json())
                .content(body));
    }

    private ResultActions postMember(Tenant tenant, String name) throws Exception {
        return mockMvc.perform(post("/api/members")
                .header("Authorization", tenant.bearer())
                .contentType(json())
                .content("{\"name\":\"" + name + "\",\"phone\":\"" + uniquePhone() + "\"}"));
    }

    private void setStatus(Tenant tenant, SubscriptionStatus status) {
        tenant.gym().setSubscriptionStatus(status);
        gymRepository.save(tenant.gym());
    }

    private void setTier(Tenant tenant, GymTier tier) {
        tenant.gym().applyTier(tier);
        gymRepository.save(tenant.gym());
    }

    private static List<String> declaredMutatingMethods(Class<?> type) {
        return Arrays.stream(type.getDeclaredMethods())
                .map(Method::getName)
                .filter(name -> name.startsWith("delete") || name.startsWith("update"))
                .toList();
    }
}
