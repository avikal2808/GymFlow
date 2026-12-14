package com.gymflow.backend.repository;

import com.gymflow.backend.domain.NotificationLog;
import com.gymflow.backend.domain.NotificationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationLogRepository extends JpaRepository<NotificationLog, UUID>,
        JpaSpecificationExecutor<NotificationLog> {

    /**
     * Platform-wide notification totals in a single aggregate: the total number
     * of notifications plus how many of them sit in {@code failedStatus} (the
     * Super Admin dashboard previously issued two separate counts). The
     * {@code coalesce} keeps the failed count at {@code 0} on an empty table.
     */
    @Query("""
            select count(n) as total,
                   coalesce(sum(case when n.status = :failedStatus then 1L else 0L end), 0L) as failed
            from NotificationLog n
            """)
    NotificationCounts countTotals(@Param("failedStatus") NotificationStatus failedStatus);

    Optional<NotificationLog> findByGymIdAndIdempotencyKey(UUID gymId, String idempotencyKey);

    /**
     * The subset of {@code keys} that already have a notification log for this
     * gym, fetched in one statement. Lets the reminder batch answer every
     * idempotency question for a gym at once instead of one query per candidate
     * (the previous N+1 pattern). Empty input returns an empty list.
     */
    @Query("select n.idempotencyKey from NotificationLog n where n.gymId = :gymId and n.idempotencyKey in :keys")
    List<String> findExistingIdempotencyKeys(@Param("gymId") UUID gymId, @Param("keys") Collection<String> keys);

    Optional<NotificationLog> findByProviderMessageId(String providerMessageId);

    Page<NotificationLog> findByGymIdOrderByCreatedAtDesc(UUID gymId, Pageable pageable);

    Page<NotificationLog> findByGymIdAndMemberIdOrderByCreatedAtDesc(UUID gymId, UUID memberId, Pageable pageable);

    List<NotificationLog> findTop10ByGymIdOrderByCreatedAtDesc(UUID gymId);

    List<NotificationLog> findTop20ByGymIdAndMemberIdOrderByCreatedAtDesc(UUID gymId, UUID memberId);

    /** Closed projection for {@link #countTotals(NotificationStatus)}. */
    interface NotificationCounts {

        long getTotal();

        long getFailed();
    }
}
