package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.common.PageResponse;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.NotificationLog;
import com.gymflow.backend.domain.NotificationStatus;
import com.gymflow.backend.repository.GymRepository;
import com.gymflow.backend.repository.NotificationLogRepository;
import com.gymflow.backend.web.dto.AdminDtos;
import com.gymflow.backend.web.dto.NotificationDtos;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Platform-scoped notification monitoring for the Super Admin API: a
 * cross-tenant failure feed and a per-gym history view.
 *
 * <p>The per-gym view reuses the existing gym-side query
 * ({@link NotificationService#listForGym}) after confirming the explicitly
 * supplied gym exists, so its paging and filtering semantics are identical to
 * the endpoints gym users already have.</p>
 */
@Service
public class AdminNotificationQueryService {

    private final NotificationLogRepository notificationLogRepository;
    private final GymRepository gymRepository;
    private final NotificationService notificationService;

    public AdminNotificationQueryService(NotificationLogRepository notificationLogRepository,
                                         GymRepository gymRepository,
                                         NotificationService notificationService) {
        this.notificationLogRepository = notificationLogRepository;
        this.gymRepository = gymRepository;
        this.notificationService = notificationService;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminDtos.AdminNotificationEntry> failures(Integer page, Integer size, UUID gymId,
                                                                   Instant since) {
        Pageable pageable = AdminPagination.pageable(page, size, Sort.by(Sort.Order.desc("createdAt")));
        Specification<NotificationLog> specification = (root, query, criteriaBuilder) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(criteriaBuilder.equal(root.get("status"), NotificationStatus.FAILED));
            if (gymId != null) {
                predicates.add(criteriaBuilder.equal(root.get("gymId"), gymId));
            }
            if (since != null) {
                predicates.add(criteriaBuilder.greaterThanOrEqualTo(root.get("createdAt"), since));
            }
            return criteriaBuilder.and(predicates.toArray(new Predicate[0]));
        };
        Page<NotificationLog> result = notificationLogRepository.findAll(specification, pageable);
        Map<UUID, String> gymNames = gymNames(result.getContent());
        return PageResponse.from(result, log -> AdminDtos.AdminNotificationEntry.from(log, gymNames.get(log.getGymId())));
    }

    @Transactional(readOnly = true)
    public PageResponse<NotificationDtos.NotificationResponse> gymNotifications(UUID gymId, Integer page, Integer size,
                                                                               NotificationStatus status) {
        if (!gymRepository.existsById(gymId)) {
            throw ApiException.notFound("GYM_NOT_FOUND", "Gym account not found");
        }
        return notificationService.listForGym(gymId, page, size, null, null, status);
    }

    private Map<UUID, String> gymNames(List<NotificationLog> logs) {
        Set<UUID> gymIds = logs.stream().map(NotificationLog::getGymId).collect(Collectors.toSet());
        if (gymIds.isEmpty()) {
            return Map.of();
        }
        return gymRepository.findAllById(gymIds).stream()
                .collect(Collectors.toMap(Gym::getId, Gym::getName, (a, b) -> a));
    }
}
