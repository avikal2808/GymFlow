package com.gymflow.backend;

import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.NotificationLog;
import com.gymflow.backend.domain.NotificationStatus;
import com.gymflow.backend.domain.NotificationType;
import com.gymflow.backend.repository.NotificationLogRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stage 5 suite for the platform notification monitoring endpoints: a
 * cross-tenant failure feed and a per-gym history view.
 *
 * <p>The per-gym view reuses the existing gym-side query, so its results are
 * strictly scoped to the explicitly supplied gym id; the failure feed is
 * platform-wide by design but always enriched with the owning gym's name.</p>
 */
class AdminNotificationIT extends IntegrationTestSupport {

    @Autowired
    private NotificationLogRepository notificationLogRepository;

    @Test
    void failureFeedReturnsOnlyFailedNotificationsEnrichedWithGymName() throws Exception {
        Tenant gymA = createTenant("nf-feed-a");
        Tenant gymB = createTenant("nf-feed-b");

        notificationLogRepository.save(notification(gymA.gym().getId(), NotificationStatus.FAILED, Instant.now()));
        notificationLogRepository.save(notification(gymA.gym().getId(), NotificationStatus.SENT, Instant.now()));
        notificationLogRepository.save(notification(gymB.gym().getId(), NotificationStatus.FAILED, Instant.now()));

        AppUser admin = createSuperAdmin("nf-feed");

        mockMvc.perform(get("/api/admin/notifications/failures").header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].status").value("FAILED"))
                .andExpect(jsonPath("$.content[0].gymName").isNotEmpty());
    }

    @Test
    void failureFeedFiltersByGymAndSince() throws Exception {
        Tenant gymA = createTenant("nf-since-a");
        Tenant gymB = createTenant("nf-since-b");

        Instant old = Instant.now().minus(Duration.ofDays(10));
        Instant recent = Instant.now().minus(Duration.ofDays(1));
        notificationLogRepository.save(notification(gymA.gym().getId(), NotificationStatus.FAILED, old));
        UUID recentId = notificationLogRepository
                .save(notification(gymA.gym().getId(), NotificationStatus.FAILED, recent)).getId();
        notificationLogRepository.save(notification(gymB.gym().getId(), NotificationStatus.FAILED, recent));

        AppUser admin = createSuperAdmin("nf-since");

        // gymId filter.
        mockMvc.perform(get("/api/admin/notifications/failures")
                        .param("gymId", gymA.gym().getId().toString())
                        .header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        // since filter excludes the 10-day-old failure.
        mockMvc.perform(get("/api/admin/notifications/failures")
                        .param("gymId", gymA.gym().getId().toString())
                        .param("since", Instant.now().minus(Duration.ofDays(5)).toString())
                        .header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(recentId.toString()));
    }

    @Test
    void gymNotificationsAreScopedToTheGymAndFilterableByStatus() throws Exception {
        Tenant gymA = createTenant("nf-gym-a");
        Tenant gymB = createTenant("nf-gym-b");

        notificationLogRepository.save(notification(gymA.gym().getId(), NotificationStatus.SENT, Instant.now()));
        notificationLogRepository.save(notification(gymA.gym().getId(), NotificationStatus.FAILED, Instant.now()));
        notificationLogRepository.save(notification(gymB.gym().getId(), NotificationStatus.FAILED, Instant.now()));

        AppUser admin = createSuperAdmin("nf-gym");

        mockMvc.perform(get("/api/admin/gyms/" + gymA.gym().getId() + "/notifications")
                        .header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/api/admin/gyms/" + gymA.gym().getId() + "/notifications")
                        .param("status", "FAILED")
                        .header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].status").value("FAILED"));
    }

    @Test
    void gymNotificationsForAnUnknownGymIsNotFound() throws Exception {
        AppUser admin = createSuperAdmin("nf-unknown");

        mockMvc.perform(get("/api/admin/gyms/" + UUID.randomUUID() + "/notifications")
                        .header("Authorization", adminBearer(admin)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("GYM_NOT_FOUND"));
    }

    // ------------------------------------------------------------------------ helpers

    private String adminBearer(AppUser admin) {
        return "Bearer " + jwtService.issueAccessToken(admin).value();
    }

    private NotificationLog notification(UUID gymId, NotificationStatus status, Instant createdAt) {
        NotificationLog log = new NotificationLog();
        log.setGymId(gymId);
        log.setType(NotificationType.PAYMENT_REMINDER);
        log.setStatus(status);
        log.setIdempotencyKey(UUID.randomUUID().toString());
        log.setCreatedAt(createdAt);
        return notificationLogRepository.save(log);
    }
}
