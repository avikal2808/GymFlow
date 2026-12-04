package com.gymflow.backend.repository;

import com.gymflow.backend.domain.AdminAuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Read-only access to the append-only administrative audit trail.
 *
 * <p>This deliberately extends the minimal Spring Data {@link Repository} marker
 * rather than {@code JpaRepository}/{@code CrudRepository}: that way the
 * compiler and the Spring Data proxy only expose the read methods declared here,
 * and no inherited {@code delete*} or {@code save} (merge/update) method can be
 * called by any application code.</p>
 *
 * <p>There is intentionally <strong>no</strong> write method: audit rows are
 * inserted only via {@code EntityManager.persist(...)} (see
 * {@link com.gymflow.backend.service.AdminAuditService} and
 * {@link com.gymflow.backend.config.PlatformAdminRecovery}), so an existing row
 * can never be merged/updated through this repository. Protection is
 * application-level append-only — there is no database-level immutability (no
 * trigger/permission).</p>
 */
public interface AdminAuditLogRepository extends Repository<AdminAuditLog, UUID> {

    List<AdminAuditLog> findByActionOrderByCreatedAtDesc(String action);

    List<AdminAuditLog> findByActionAndActorEmailIgnoreCase(String action, String actorEmail);

    List<AdminAuditLog> findByGymIdOrderByCreatedAtDesc(UUID gymId);

    /**
     * Read-only, paged audit search with optional filters (all nullable = "no
     * filter"). Declared as a hand-written {@code @Query} rather than via
     * {@code JpaSpecificationExecutor}, whose Spring Data 3.x contract also
     * exposes {@code delete(Specification)} — which this append-only repository
     * must never publish. Sorting is supplied through the {@link Pageable} so no
     * {@code order by} (and thus no extra query surface) is baked in here.
     */
    @Query("""
            select a from AdminAuditLog a
            where (:gymId is null or a.gym.id = :gymId)
              and (:action is null or a.action = :action)
              and (:from is null or a.createdAt >= :from)
              and (:to is null or a.createdAt < :to)
            """)
    Page<AdminAuditLog> search(@Param("gymId") UUID gymId,
                               @Param("action") String action,
                               @Param("from") Instant from,
                               @Param("to") Instant to,
                               Pageable pageable);
}
