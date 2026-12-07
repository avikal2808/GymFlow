package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.common.PageResponse;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.GymTier;
import com.gymflow.backend.domain.NotificationStatus;
import com.gymflow.backend.domain.SubscriptionStatus;
import com.gymflow.backend.repository.AppUserRepository;
import com.gymflow.backend.repository.GymRepository;
import com.gymflow.backend.repository.MemberRepository;
import com.gymflow.backend.repository.NotificationLogRepository;
import com.gymflow.backend.web.dto.AdminDtos;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Platform-scoped gym administration for the Super Admin API.
 *
 * <p>Every query here is intentionally <strong>platform-wide</strong> and never
 * routes through {@code SecurityUtils.requireGymId()}: a Super Admin has no
 * tenant, and the target gym is always the explicitly supplied path variable.</p>
 *
 * <p>All subscription mutations delegate to {@link SubscriptionLifecycleService}
 * ({@link SubscriptionLifecycleService#applyAdminChange}); this service never
 * writes {@code subscription_status}, {@code tier}, {@code grace_ends_at},
 * {@code suspension_reason} or {@code suspended_at} directly. Audit rows are
 * written by the lifecycle in the same transaction.</p>
 */
@Service
public class AdminGymService {

    private static final int SEARCH_TERM_MAX = 120;

    private final GymRepository gymRepository;
    private final AppUserRepository userRepository;
    private final MemberRepository memberRepository;
    private final NotificationLogRepository notificationLogRepository;
    private final GymService gymService;
    private final SubscriptionLifecycleService lifecycleService;

    public AdminGymService(GymRepository gymRepository,
                           AppUserRepository userRepository,
                           MemberRepository memberRepository,
                           NotificationLogRepository notificationLogRepository,
                           GymService gymService,
                           SubscriptionLifecycleService lifecycleService) {
        this.gymRepository = gymRepository;
        this.userRepository = userRepository;
        this.memberRepository = memberRepository;
        this.notificationLogRepository = notificationLogRepository;
        this.gymService = gymService;
        this.lifecycleService = lifecycleService;
    }

    // ----------------------------------------------------------------- dashboard

    @Transactional(readOnly = true)
    public AdminDtos.AdminDashboardResponse dashboard() {
        // Every subscription status starts at zero so a status with no gyms still
        // reports 0 rather than being silently omitted.
        EnumMap<SubscriptionStatus, Long> gymsByStatus = new EnumMap<>(SubscriptionStatus.class);
        for (SubscriptionStatus status : SubscriptionStatus.values()) {
            gymsByStatus.put(status, 0L);
        }
        // Single GROUP BY replaces the five per-status counts. subscription_status
        // is NOT NULL, so the row totals also sum to the platform-wide gym count.
        long totalGyms = 0;
        for (GymRepository.SubscriptionStatusCount row : gymRepository.countGroupedBySubscriptionStatus()) {
            gymsByStatus.put(row.getStatus(), row.getTotal());
            totalGyms += row.getTotal();
        }
        NotificationLogRepository.NotificationCounts notifications =
                notificationLogRepository.countTotals(NotificationStatus.FAILED);
        return new AdminDtos.AdminDashboardResponse(
                totalGyms,
                gymsByStatus.get(SubscriptionStatus.TRIAL),
                gymsByStatus.get(SubscriptionStatus.ACTIVE),
                gymsByStatus.get(SubscriptionStatus.PAST_DUE),
                gymsByStatus.get(SubscriptionStatus.SUSPENDED),
                gymsByStatus.get(SubscriptionStatus.CANCELLED),
                memberRepository.countByArchivedFalse(),
                userRepository.count(),
                notifications.getTotal(),
                notifications.getFailed());
    }

    // ------------------------------------------------------------------ gym list

    @Transactional(readOnly = true)
    public PageResponse<AdminDtos.AdminGymSummary> listGyms(Integer page, Integer size, String q,
                                                            SubscriptionStatus status, GymTier tier) {
        Pageable pageable = AdminPagination.pageable(page, size, Sort.by(Sort.Order.desc("createdAt")));
        String search = normalizeSearch(q);
        Specification<Gym> specification = (root, query, criteriaBuilder) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (search != null) {
                String like = "%" + search.toLowerCase(Locale.ROOT) + "%";
                predicates.add(criteriaBuilder.or(
                        criteriaBuilder.like(criteriaBuilder.lower(root.get("name")), like),
                        criteriaBuilder.like(criteriaBuilder.lower(root.get("ownerName")), like),
                        criteriaBuilder.like(criteriaBuilder.lower(root.get("city")), like),
                        criteriaBuilder.like(criteriaBuilder.lower(root.get("email")), like)));
            }
            if (status != null) {
                predicates.add(criteriaBuilder.equal(root.get("subscriptionStatus"), status));
            }
            if (tier != null) {
                predicates.add(criteriaBuilder.equal(root.get("tier"), tier));
            }
            return criteriaBuilder.and(predicates.toArray(new Predicate[0]));
        };
        Page<Gym> result = gymRepository.findAll(specification, pageable);
        return PageResponse.from(result, AdminDtos.AdminGymSummary::from);
    }

    // ---------------------------------------------------------------- gym detail

    @Transactional(readOnly = true)
    public AdminDtos.AdminGymDetail gymDetail(UUID gymId) {
        return detail(requireGym(gymId));
    }

    // ------------------------------------------------------------- lifecyle verbs

    @Transactional
    public AdminDtos.AdminGymDetail activate(UUID gymId) {
        lifecycleService.applyAdminChange(gymId,
                new SubscriptionLifecycleService.Change(SubscriptionStatus.ACTIVE, null, null, null));
        return detail(requireGym(gymId));
    }

    @Transactional
    public AdminDtos.AdminGymDetail suspend(UUID gymId, String reason) {
        lifecycleService.applyAdminChange(gymId,
                new SubscriptionLifecycleService.Change(SubscriptionStatus.SUSPENDED, null, null, reason));
        return detail(requireGym(gymId));
    }

    @Transactional
    public AdminDtos.AdminGymDetail reactivate(UUID gymId) {
        lifecycleService.applyAdminChange(gymId,
                new SubscriptionLifecycleService.Change(SubscriptionStatus.ACTIVE, null, null, null));
        return detail(requireGym(gymId));
    }

    @Transactional
    public AdminDtos.AdminGymDetail updateSubscription(UUID gymId, AdminDtos.AdminUpdateSubscriptionRequest request) {
        lifecycleService.applyAdminChange(gymId, new SubscriptionLifecycleService.Change(
                request.status(), request.tier(), request.graceEndsAt(), request.reason()));
        return detail(requireGym(gymId));
    }

    // -------------------------------------------------------------------- helpers

    private Gym requireGym(UUID gymId) {
        return gymRepository.findById(gymId)
                .orElseThrow(() -> ApiException.notFound("GYM_NOT_FOUND", "Gym account not found"));
    }

    private AdminDtos.AdminGymDetail detail(Gym gym) {
        long activeMembers = memberRepository.countByGymIdAndArchivedFalse(gym.getId());
        List<AdminDtos.AdminGymOwner> owners = userRepository.findByGymIdOrderByNameAsc(gym.getId()).stream()
                .map(AdminDtos.AdminGymOwner::from)
                .toList();
        return new AdminDtos.AdminGymDetail(
                gym.getId(),
                gym.getName(),
                gym.getOwnerName(),
                gym.getPhone(),
                gym.getEmail(),
                gym.getAddress(),
                gym.getCity(),
                gym.getTier().name(),
                gym.getActiveMemberLimit(),
                activeMembers,
                Math.max(0, gym.getActiveMemberLimit() - activeMembers),
                gym.getSubscriptionStatus().name(),
                gym.getTrialEndsAt(),
                gym.getGraceEndsAt(),
                gymService.isWritable(gym),
                gym.getSuspensionReason(),
                gym.getSuspendedAt(),
                gym.getWhatsappNumber(),
                gym.isWhatsappConnected(),
                gym.getCreatedAt(),
                owners);
    }

    private static String normalizeSearch(String q) {
        if (q == null) {
            return null;
        }
        String trimmed = q.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > SEARCH_TERM_MAX ? trimmed.substring(0, SEARCH_TERM_MAX) : trimmed;
    }
}
