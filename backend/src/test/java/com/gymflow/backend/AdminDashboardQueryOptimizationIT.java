package com.gymflow.backend;

import com.gymflow.backend.domain.NotificationLog;
import com.gymflow.backend.domain.NotificationStatus;
import com.gymflow.backend.domain.NotificationType;
import com.gymflow.backend.domain.SubscriptionStatus;
import com.gymflow.backend.repository.NotificationLogRepository;
import com.gymflow.backend.service.AdminGymService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceContext;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Stage 2 regression coverage for the Super Admin dashboard aggregation.
 *
 * <p>The five per-status gym counts collapse into a single {@code GROUP BY} and
 * the notification total + FAILED count into one aggregate, so {@code dashboard()}
 * issues a constant four statements — the gym {@code GROUP BY}, the member count,
 * the user count and the notification aggregate — no matter how many gyms, members
 * or notifications exist. Hibernate statistics are used to prove that the count
 * does not grow with the data.</p>
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@ActiveProfiles("test")
class AdminDashboardQueryOptimizationIT extends IntegrationTestSupport {

    @Autowired
    private AdminGymService adminGymService;
    @Autowired
    private NotificationLogRepository notificationLogRepository;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @PersistenceContext
    private EntityManager entityManager;

    private Statistics statistics() {
        return entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    }

    @Test
    void dashboardUsesFourStatementsRegardlessOfDataVolume() {
        statistics().clear();
        long empty = countDashboardStatements();
        assertThat(empty)
                .as("empty database: gyms GROUP BY + members + users + notifications")
                .isEqualTo(4L);

        // One gym per subscription status, each with a member, plus notifications.
        for (SubscriptionStatus status : SubscriptionStatus.values()) {
            Tenant tenant = createTenant("agg-" + status);
            tenant.gym().setSubscriptionStatus(status);
            gymRepository.save(tenant.gym());
            createMember(tenant, "M " + status, uniquePhone());
        }
        Tenant notifier = createTenant("agg-notifications");
        for (int i = 0; i < 6; i++) {
            NotificationLog log = new NotificationLog();
            log.setGymId(notifier.gym().getId());
            log.setType(NotificationType.EXPIRY_7D);
            log.setStatus(i % 2 == 0 ? NotificationStatus.FAILED : NotificationStatus.SENT);
            log.setIdempotencyKey(UUID.randomUUID().toString());
            log.setCreatedAt(Instant.now());
            notificationLogRepository.save(log);
        }
        entityManager.flush();
        entityManager.clear();

        statistics().clear();
        long populated = countDashboardStatements();
        assertThat(populated)
                .as("dashboard statements must not grow with the number of gyms/members/notifications")
                .isEqualTo(4L);
    }

    private long countDashboardStatements() {
        Statistics stats = statistics();
        adminGymService.dashboard();
        return stats.getPrepareStatementCount();
    }
}
