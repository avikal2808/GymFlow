package com.gymflow.backend;

import com.gymflow.backend.domain.AdminAuditLog;
import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.GymTier;
import com.gymflow.backend.domain.NotificationLog;
import com.gymflow.backend.domain.NotificationStatus;
import com.gymflow.backend.domain.NotificationType;
import com.gymflow.backend.domain.SubscriptionStatus;
import com.gymflow.backend.repository.AdminAuditLogRepository;
import com.gymflow.backend.repository.NotificationLogRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stage 5 functional suite for the platform gym-administration endpoints:
 * dashboard aggregation, the paginated/searchable directory, the tenant-safe
 * detail view and the subscription lifecycle verbs.
 *
 * <p>Every mutation is expected to delegate to {@code SubscriptionLifecycleService}
 * (so illegal transitions are rejected exactly as on the internal path) and to be
 * audited with {@code ADMIN} attribution.</p>
 */
class AdminGymIT extends IntegrationTestSupport {

    @Autowired
    private AdminAuditLogRepository auditLogRepository;
    @Autowired
    private NotificationLogRepository notificationLogRepository;

    // ------------------------------------------------------------------ dashboard

    @Test
    void dashboardAggregatesAreAccurate() throws Exception {
        Tenant active = createTenant("dash-active");
        active.gym().setCity("Mumbai");
        gymRepository.save(active.gym());

        Tenant trial = createTenant("dash-trial");
        setStatus(trial, SubscriptionStatus.TRIAL);

        createMember(active, "One", uniquePhone());
        createMember(active, "Two", uniquePhone());

        notificationLogRepository.save(notification(active.gym().getId(), NotificationStatus.SENT, Instant.now()));
        notificationLogRepository.save(notification(active.gym().getId(), NotificationStatus.FAILED, Instant.now()));

        AppUser admin = createSuperAdmin("dashboard");

        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalGyms").value(2))
                .andExpect(jsonPath("$.activeGyms").value(1))
                .andExpect(jsonPath("$.trialGyms").value(1))
                .andExpect(jsonPath("$.totalMembers").value(2))
                .andExpect(jsonPath("$.totalUsers").value(3))
                .andExpect(jsonPath("$.totalNotifications").value(2))
                .andExpect(jsonPath("$.failedNotifications").value(1));
    }

    @Test
    void dashboardCountsEverySubscriptionStatus() throws Exception {
        Tenant trial = createTenant("status-trial");
        setStatus(trial, SubscriptionStatus.TRIAL);
        Tenant active = createTenant("status-active");
        setStatus(active, SubscriptionStatus.ACTIVE);
        Tenant pastDue = createTenant("status-past-due");
        setStatus(pastDue, SubscriptionStatus.PAST_DUE);
        Tenant suspended = createTenant("status-suspended");
        setStatus(suspended, SubscriptionStatus.SUSPENDED);
        Tenant cancelled = createTenant("status-cancelled");
        setStatus(cancelled, SubscriptionStatus.CANCELLED);

        AppUser admin = createSuperAdmin("all-statuses");

        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalGyms").value(5))
                .andExpect(jsonPath("$.trialGyms").value(1))
                .andExpect(jsonPath("$.activeGyms").value(1))
                .andExpect(jsonPath("$.pastDueGyms").value(1))
                .andExpect(jsonPath("$.suspendedGyms").value(1))
                .andExpect(jsonPath("$.cancelledGyms").value(1));
    }

    @Test
    void dashboardReportsZeroForAbsentStatuses() throws Exception {
        Tenant active = createTenant("only-active");
        setStatus(active, SubscriptionStatus.ACTIVE);

        AppUser admin = createSuperAdmin("absent-statuses");

        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalGyms").value(1))
                .andExpect(jsonPath("$.activeGyms").value(1))
                .andExpect(jsonPath("$.trialGyms").value(0))
                .andExpect(jsonPath("$.pastDueGyms").value(0))
                .andExpect(jsonPath("$.suspendedGyms").value(0))
                .andExpect(jsonPath("$.cancelledGyms").value(0));
    }

    @Test
    void dashboardIsAllZeroOnEmptyDatabase() throws Exception {
        // No gyms and no notifications; only the platform admin account exists.
        AppUser admin = createSuperAdmin("empty-db");

        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalGyms").value(0))
                .andExpect(jsonPath("$.trialGyms").value(0))
                .andExpect(jsonPath("$.activeGyms").value(0))
                .andExpect(jsonPath("$.pastDueGyms").value(0))
                .andExpect(jsonPath("$.suspendedGyms").value(0))
                .andExpect(jsonPath("$.cancelledGyms").value(0))
                .andExpect(jsonPath("$.totalMembers").value(0))
                .andExpect(jsonPath("$.totalNotifications").value(0))
                .andExpect(jsonPath("$.failedNotifications").value(0));
    }

    @Test
    void dashboardCountsFailedAndNonFailedNotifications() throws Exception {
        Tenant tenant = createTenant("notif-mix");
        notificationLogRepository.save(notification(tenant.gym().getId(), NotificationStatus.SENT, Instant.now()));
        notificationLogRepository.save(
                notification(tenant.gym().getId(), NotificationStatus.DELIVERED, Instant.now()));
        notificationLogRepository.save(notification(tenant.gym().getId(), NotificationStatus.FAILED, Instant.now()));

        AppUser admin = createSuperAdmin("notif-mix-actor");

        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalNotifications").value(3))
                .andExpect(jsonPath("$.failedNotifications").value(1));
    }

    @Test
    void dashboardCountsZeroFailedWhenNotificationsAllSucceed() throws Exception {
        Tenant tenant = createTenant("notif-ok");
        notificationLogRepository.save(notification(tenant.gym().getId(), NotificationStatus.SENT, Instant.now()));
        notificationLogRepository.save(
                notification(tenant.gym().getId(), NotificationStatus.DELIVERED, Instant.now()));

        AppUser admin = createSuperAdmin("notif-ok-actor");

        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalNotifications").value(2))
                .andExpect(jsonPath("$.failedNotifications").value(0));
    }

    // ----------------------------------------------------------------- gym listing

    @Test
    void gymListSearchFilterAndPaginationWork() throws Exception {
        Tenant north = createTenant("north");
        north.gym().setCity("Mumbai");
        gymRepository.save(north.gym());

        Tenant south = createTenant("south");
        south.gym().setCity("Chennai");
        setStatus(south, SubscriptionStatus.TRIAL);
        setTier(south, GymTier.STARTER);

        AppUser admin = createSuperAdmin("listing");

        mockMvc.perform(get("/api/admin/gyms").header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.size").value(20));

        // Free-text search matches the gym name.
        mockMvc.perform(get("/api/admin/gyms").param("q", "north").header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].name").value(org.hamcrest.Matchers.containsString("north")));

        // status + tier filters.
        mockMvc.perform(get("/api/admin/gyms").param("status", "TRIAL").header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(south.gym().getId().toString()));

        mockMvc.perform(get("/api/admin/gyms").param("tier", "PRO").header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(north.gym().getId().toString()));

        // Pagination bounds.
        mockMvc.perform(get("/api/admin/gyms").param("page", "0").param("size", "1")
                        .header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.last").value(false));

        mockMvc.perform(get("/api/admin/gyms").param("q", "no-such-gym").header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void invalidPaginationIsRejectedWith400() throws Exception {
        AppUser admin = createSuperAdmin("bad-page");

        mockMvc.perform(get("/api/admin/gyms").param("size", "0").header("Authorization", adminBearer(admin)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGE_SIZE"));

        mockMvc.perform(get("/api/admin/gyms").param("page", "-1").header("Authorization", adminBearer(admin)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGE"));
    }

    // ------------------------------------------------------------------ gym detail

    @Test
    void gymDetailReportsUsageAndOwnersTenantSafely() throws Exception {
        Tenant tenant = createTenant("detail");
        createMember(tenant, "One", uniquePhone());
        createMember(tenant, "Two", uniquePhone());

        // A second gym's members must never leak into the first gym's detail.
        Tenant other = createTenant("detail-other");
        createMember(other, "Other", uniquePhone());

        AppUser admin = createSuperAdmin("detail-view");

        mockMvc.perform(get("/api/admin/gyms/" + tenant.gym().getId()).header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(tenant.gym().getId().toString()))
                .andExpect(jsonPath("$.name").value(tenant.gym().getName()))
                .andExpect(jsonPath("$.tier").value("PRO"))
                .andExpect(jsonPath("$.activeMemberLimit").value(200))
                .andExpect(jsonPath("$.activeMembers").value(2))
                .andExpect(jsonPath("$.remaining").value(198))
                .andExpect(jsonPath("$.subscriptionStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.writesAllowed").value(true))
                .andExpect(jsonPath("$.owners.length()").value(1))
                .andExpect(jsonPath("$.owners[0].email").value(tenant.user().getEmail()))
                .andExpect(jsonPath("$.owners[0].role").value("OWNER"));
    }

    @Test
    void gymDetailForAnUnknownIdIsNotFound() throws Exception {
        AppUser admin = createSuperAdmin("detail-missing");

        mockMvc.perform(get("/api/admin/gyms/" + UUID.randomUUID()).header("Authorization", adminBearer(admin)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("GYM_NOT_FOUND"));
    }

    // ------------------------------------------------------------ lifecycle verbs

    @Test
    void activateMovesTrialToActiveAndAuditsAsAdmin() throws Exception {
        Tenant tenant = createTenant("activate");
        setStatus(tenant, SubscriptionStatus.TRIAL);
        AppUser admin = createSuperAdmin("activate-actor");

        mockMvc.perform(post("/api/admin/gyms/" + tenant.gym().getId() + "/activate")
                        .header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionStatus").value("ACTIVE"));

        assertThat(gymRepository.findById(tenant.gym().getId()).orElseThrow().getSubscriptionStatus())
                .isEqualTo(SubscriptionStatus.ACTIVE);

        List<AdminAuditLog> audits = auditLogRepository.findByGymIdOrderByCreatedAtDesc(tenant.gym().getId());
        assertThat(audits).hasSize(1);
        AdminAuditLog entry = audits.get(0);
        assertThat(entry.getAction()).isEqualTo("SUBSCRIPTION_STATUS_CHANGED");
        assertThat(entry.getActorType()).isEqualTo("ADMIN");
        assertThat(entry.getActorEmail()).isEqualTo(admin.getEmail());
        assertThat(entry.getDetails())
                .contains("\"previousStatus\":\"TRIAL\"")
                .contains("\"newStatus\":\"ACTIVE\"");
    }

    @Test
    void suspendRequiresAReasonAndRecordsSuspensionMetadata() throws Exception {
        Tenant tenant = createTenant("suspend");
        AppUser admin = createSuperAdmin("suspend-actor");

        // No reason -> the lifecycle's REASON_REQUIRED.
        mockMvc.perform(post("/api/admin/gyms/" + tenant.gym().getId() + "/suspend")
                        .header("Authorization", adminBearer(admin))
                        .contentType(json())
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REASON_REQUIRED"));

        mockMvc.perform(post("/api/admin/gyms/" + tenant.gym().getId() + "/suspend")
                        .header("Authorization", adminBearer(admin))
                        .contentType(json())
                        .content("{\"reason\":\"non-payment\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionStatus").value("SUSPENDED"))
                .andExpect(jsonPath("$.suspensionReason").value("non-payment"));

        var gym = gymRepository.findById(tenant.gym().getId()).orElseThrow();
        assertThat(gym.getSuspensionReason()).isEqualTo("non-payment");
        assertThat(gym.getSuspendedAt()).isNotNull();
    }

    @Test
    void reasonOver500CharactersIsRejectedByValidation() throws Exception {
        Tenant tenant = createTenant("suspend-too-long");
        AppUser admin = createSuperAdmin("suspend-long-actor");

        mockMvc.perform(post("/api/admin/gyms/" + tenant.gym().getId() + "/suspend")
                        .header("Authorization", adminBearer(admin))
                        .contentType(json())
                        .content("{\"reason\":\"" + "x".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void reactivateClearsSuspensionMetadata() throws Exception {
        Tenant tenant = createTenant("reactivate");
        setStatus(tenant, SubscriptionStatus.SUSPENDED);
        tenant.gym().setSuspensionReason("non-payment");
        tenant.gym().setSuspendedAt(Instant.now());
        gymRepository.save(tenant.gym());

        AppUser admin = createSuperAdmin("reactivate-actor");

        mockMvc.perform(post("/api/admin/gyms/" + tenant.gym().getId() + "/reactivate")
                        .header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionStatus").value("ACTIVE"));

        var gym = gymRepository.findById(tenant.gym().getId()).orElseThrow();
        assertThat(gym.getSuspensionReason()).isNull();
        assertThat(gym.getSuspendedAt()).isNull();
    }

    // ---------------------------------------------------- subscription patch / tiers

    @Test
    void subscriptionPatchChangesTierAndAuditsIt() throws Exception {
        Tenant tenant = createTenant("patch-tier");
        AppUser admin = createSuperAdmin("patch-tier-actor");

        mockMvc.perform(patch("/api/admin/gyms/" + tenant.gym().getId() + "/subscription")
                        .header("Authorization", adminBearer(admin))
                        .contentType(json())
                        .content("{\"tier\":\"STARTER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tier").value("STARTER"))
                .andExpect(jsonPath("$.activeMemberLimit").value(100));

        List<AdminAuditLog> audits = auditLogRepository.findByGymIdOrderByCreatedAtDesc(tenant.gym().getId());
        assertThat(audits).hasSize(1);
        assertThat(audits.get(0).getAction()).isEqualTo("SUBSCRIPTION_TIER_CHANGED");
        assertThat(audits.get(0).getActorType()).isEqualTo("ADMIN");
    }

    @Test
    void subscriptionPatchDelegatesToLifecycleAndRejectsIllegalTransition() throws Exception {
        Tenant tenant = createTenant("patch-illegal");
        setStatus(tenant, SubscriptionStatus.CANCELLED);
        AppUser admin = createSuperAdmin("patch-illegal-actor");

        // A blind field update would have accepted this; the lifecycle rejects it.
        mockMvc.perform(patch("/api/admin/gyms/" + tenant.gym().getId() + "/subscription")
                        .header("Authorization", adminBearer(admin))
                        .contentType(json())
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_SUBSCRIPTION_TRANSITION"));

        assertThat(gymRepository.findById(tenant.gym().getId()).orElseThrow().getSubscriptionStatus())
                .isEqualTo(SubscriptionStatus.CANCELLED);
        assertThat(auditLogRepository.findByGymIdOrderByCreatedAtDesc(tenant.gym().getId())).isEmpty();
    }

    @Test
    void lifecycleVerbOnAnUnknownGymIsNotFound() throws Exception {
        AppUser admin = createSuperAdmin("unknown-gym");

        mockMvc.perform(post("/api/admin/gyms/" + UUID.randomUUID() + "/activate")
                        .header("Authorization", adminBearer(admin)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("GYM_NOT_FOUND"));

        mockMvc.perform(patch("/api/admin/gyms/" + UUID.randomUUID() + "/subscription")
                        .header("Authorization", adminBearer(admin))
                        .contentType(json())
                        .content("{\"tier\":\"PRO\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("GYM_NOT_FOUND"));
    }

    // ------------------------------------------------------------------------ helpers

    private String adminBearer(AppUser admin) {
        return "Bearer " + jwtService.issueAccessToken(admin).value();
    }

    private void setStatus(Tenant tenant, SubscriptionStatus status) {
        tenant.gym().setSubscriptionStatus(status);
        gymRepository.save(tenant.gym());
    }

    private void setTier(Tenant tenant, GymTier tier) {
        tenant.gym().applyTier(tier);
        gymRepository.save(tenant.gym());
    }

    private NotificationLog notification(UUID gymId, NotificationStatus status, Instant createdAt) {
        NotificationLog log = new NotificationLog();
        log.setGymId(gymId);
        log.setType(NotificationType.EXPIRY_7D);
        log.setStatus(status);
        log.setIdempotencyKey(UUID.randomUUID().toString());
        log.setCreatedAt(createdAt);
        return notificationLogRepository.save(log);
    }
}
