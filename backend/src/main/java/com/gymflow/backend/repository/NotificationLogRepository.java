package com.gymflow.backend.repository;

import com.gymflow.backend.domain.NotificationLog;
import com.gymflow.backend.domain.NotificationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationLogRepository extends JpaRepository<NotificationLog, UUID>,
        JpaSpecificationExecutor<NotificationLog> {

    /** Platform-wide count of notifications in a given delivery state (Super Admin dashboard). */
    long countByStatus(NotificationStatus status);

    Optional<NotificationLog> findByGymIdAndIdempotencyKey(UUID gymId, String idempotencyKey);

    Optional<NotificationLog> findByProviderMessageId(String providerMessageId);

    Page<NotificationLog> findByGymIdOrderByCreatedAtDesc(UUID gymId, Pageable pageable);

    Page<NotificationLog> findByGymIdAndMemberIdOrderByCreatedAtDesc(UUID gymId, UUID memberId, Pageable pageable);

    List<NotificationLog> findTop10ByGymIdOrderByCreatedAtDesc(UUID gymId);

    List<NotificationLog> findTop20ByGymIdAndMemberIdOrderByCreatedAtDesc(UUID gymId, UUID memberId);
}
