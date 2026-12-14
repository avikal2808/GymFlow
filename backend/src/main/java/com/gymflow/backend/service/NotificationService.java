package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.common.MoneyUtils;
import com.gymflow.backend.common.PageResponse;
import com.gymflow.backend.config.GymFlowProperties;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.domain.NotificationLog;
import com.gymflow.backend.domain.NotificationStatus;
import com.gymflow.backend.domain.NotificationType;
import com.gymflow.backend.domain.SubscriptionStatus;
import com.gymflow.backend.repository.GymRepository;
import com.gymflow.backend.repository.MemberRepository;
import com.gymflow.backend.repository.MembershipBalanceView;
import com.gymflow.backend.repository.MembershipRepository;
import com.gymflow.backend.repository.NotificationLogRepository;
import com.gymflow.backend.security.SecurityUtils;
import com.gymflow.backend.web.dto.InternalDtos;
import com.gymflow.backend.web.dto.NotificationDtos;
import jakarta.persistence.criteria.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_REMINDERS = 200;

    private final GymRepository gymRepository;
    private final MemberRepository memberRepository;
    private final MembershipRepository membershipRepository;
    private final NotificationLogRepository notificationLogRepository;
    private final WalletService walletService;
    private final GymFlowProperties properties;
    private final Clock clock;

    public NotificationService(GymRepository gymRepository,
                               MemberRepository memberRepository,
                               MembershipRepository membershipRepository,
                               NotificationLogRepository notificationLogRepository,
                               WalletService walletService,
                               GymFlowProperties properties,
                               Clock clock) {
        this.gymRepository = gymRepository;
        this.memberRepository = memberRepository;
        this.membershipRepository = membershipRepository;
        this.notificationLogRepository = notificationLogRepository;
        this.walletService = walletService;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Returns the members that should receive a reminder of the requested type,
     * excluding members who opted out and occurrences already logged.
     *
     * <p>Single-gym endpoint. Remains backward compatible: it does not consult the
     * gym's subscription state or the owner-declared {@code whatsappConnected}
     * flag, exactly as before.</p>
     */
    @Transactional(readOnly = true)
    public List<NotificationDtos.EligibleReminder> eligible(UUID gymId, NotificationType type, int limit) {
        Gym gym = gymRepository.findById(gymId)
                .orElseThrow(() -> ApiException.notFound("GYM_NOT_FOUND", "Gym account not found"));
        validateReminderType(type);

        int effectiveLimit = limit <= 0 ? 50 : Math.min(limit, MAX_REMINDERS);
        LocalDate today = LocalDate.now(clock);
        List<NotificationDtos.EligibleReminder> reminders =
                new ArrayList<>(collectForGym(gym, type, today, null));

        reminders.sort(Comparator.comparing(NotificationDtos.EligibleReminder::memberName,
                String.CASE_INSENSITIVE_ORDER));
        return reminders.size() > effectiveLimit ? reminders.subList(0, effectiveLimit) : reminders;
    }

    /**
     * Cross-gym reminder batch for the n8n automation, so the workflow no longer
     * hardcodes gym ids.
     *
     * <p>Gyms are scanned in database UUID order and each gym's memberships in
     * database membership-UUID order. {@code cursor} is an opaque
     * {@code base64(gymId + ":" + membershipId)} that points at the last returned
     * item; both the range comparison and the ordering run in the database (see
     * {@link GymRepository#findWhatsappConnectedFrom}), never in Java.</p>
     *
     * <p><b>Eligibility.</b> A gym participates only when its owner has set
     * {@code whatsappConnected=true} (a declaration, not a verified Meta
     * connection) and its subscription allows writes, per
     * {@link #isSubscriptionEligible(Gym, Instant)} which mirrors
     * {@link GymService#assertWritable(Gym)}. Member-level rules (WhatsApp
     * consent, archived members, cancelled memberships, notification-log
     * idempotency) are identical to the single-gym endpoint.</p>
     *
     * <p><b>Consistency.</b> This is a live paged read, <em>not</em> a snapshot:
     * consecutive pages are separate statements, so rows changed in between are
     * reflected immediately. Pagination is duplicate-free while the underlying
     * dataset is stable, and every eligible item is eventually reachable by
     * following {@code nextCursor}. No snapshot consistency is claimed.</p>
     */
    @Transactional(readOnly = true)
    public NotificationDtos.EligibleReminderPage eligibleBatch(NotificationType type, int size, String cursor) {
        validateReminderType(type);
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw ApiException.badRequest("INVALID_PAGE_SIZE",
                    "Page size must be between 1 and " + MAX_PAGE_SIZE);
        }
        Cursor decoded = decodeCursor(cursor);
        LocalDate today = LocalDate.now(clock);
        Instant now = Instant.now(clock);

        int probe = size + 1;
        List<NotificationDtos.EligibleReminder> collected = new ArrayList<>();
        List<Gym> gyms = decoded == null
                ? gymRepository.findAllWhatsappConnected()
                : gymRepository.findWhatsappConnectedFrom(decoded.gymId());

        scan:
        for (Gym gym : gyms) {
            if (!isSubscriptionEligible(gym, now)) {
                continue;
            }
            // Only the cursor gym resumes mid-gym; later gyms start from their
            // first membership. This is an equality test on the id, not an
            // ordering comparison.
            UUID afterMembershipId = decoded != null && decoded.gymId().equals(gym.getId())
                    ? decoded.membershipId()
                    : null;
            for (NotificationDtos.EligibleReminder reminder : collectForGym(gym, type, today, afterMembershipId)) {
                collected.add(reminder);
                if (collected.size() >= probe) {
                    break scan;
                }
            }
        }

        boolean hasNext = collected.size() > size;
        List<NotificationDtos.EligibleReminder> items = hasNext ? collected.subList(0, size) : collected;
        String nextCursor = hasNext ? encodeCursor(items.get(items.size() - 1)) : null;
        return new NotificationDtos.EligibleReminderPage(
                type, today, List.copyOf(items), items.size(), nextCursor, hasNext);
    }

    /**
     * Builds the reminders a single gym contributes to a scan, in database
     * membership-UUID order. Shared by the single-gym endpoint and the batch
     * endpoint so both apply exactly the same member-level rules: WhatsApp
     * consent, archived-member exclusion and notification-log idempotency.
     *
     * @param afterMembershipId exclusive lower bound used when resuming inside
     *                          one gym, or {@code null} to start from the first
     *                          membership
     */
    private List<NotificationDtos.EligibleReminder> collectForGym(Gym gym, NotificationType type,
                                                                  LocalDate today, UUID afterMembershipId) {
        List<Membership> candidates;
        if (type.isExpiryReminder()) {
            int days = switch (type) {
                case EXPIRY_7D -> 7;
                case EXPIRY_3D -> 3;
                case EXPIRY_1D -> 1;
                default -> throw new IllegalStateException("Unexpected reminder type " + type);
            };
            candidates = membershipRepository.findLiveByGymEndingOn(gym.getId(), today.plusDays(days),
                    afterMembershipId);
        } else {
            candidates = membershipRepository.findLiveByGymOrderById(gym.getId(), afterMembershipId);
        }
        if (candidates.isEmpty()) {
            return List.of();
        }

        // Restrict the balance aggregation to the candidate memberships only.
        List<UUID> candidateIds = candidates.stream().map(Membership::getId).toList();
        Map<UUID, BigDecimal> paidByMembership = membershipRepository
                .findBalanceRowsForMembershipIds(gym.getId(), candidateIds).stream()
                .collect(Collectors.toMap(MembershipBalanceView::getMembershipId,
                        MembershipBalanceView::getPaidAmount));

        if (!type.isExpiryReminder()) {
            candidates = candidates.stream()
                    .filter(membership -> outstanding(membership, paidByMembership).signum() > 0)
                    .toList();
            if (candidates.isEmpty()) {
                return List.of();
            }
        }

        // One statement answers the idempotency question for every candidate,
        // replacing the previous per-candidate lookup (N+1).
        List<String> keys = candidates.stream().map(membership -> idempotencyKey(type, membership)).toList();
        Set<String> alreadyLogged = Set.copyOf(
                notificationLogRepository.findExistingIdempotencyKeys(gym.getId(), keys));

        List<NotificationDtos.EligibleReminder> reminders = new ArrayList<>();
        for (Membership membership : candidates) {
            Member member = membership.getMember();
            if (member.isArchived() || !member.isWhatsappOptIn()) {
                continue;
            }
            String idempotencyKey = idempotencyKey(type, membership);
            if (alreadyLogged.contains(idempotencyKey)) {
                continue;
            }
            BigDecimal outstanding = outstanding(membership, paidByMembership);
            reminders.add(new NotificationDtos.EligibleReminder(
                    gym.getId(),
                    member.getId(),
                    member.getName(),
                    member.getPhone(),
                    membership.getId(),
                    membership.getPlanName(),
                    membership.getStartDate(),
                    membership.getEndDate(),
                    java.time.temporal.ChronoUnit.DAYS.between(today, membership.getEndDate()),
                    outstanding,
                    type,
                    idempotencyKey,
                    List.of(
                            gym.getName(),
                            member.getName(),
                            membership.getPlanName(),
                            membership.getEndDate().toString(),
                            outstanding.toPlainString())));
        }
        return reminders;
    }

    private static void validateReminderType(NotificationType type) {
        if (type != NotificationType.PAYMENT_REMINDER && !type.isExpiryReminder()) {
            throw ApiException.badRequest("UNSUPPORTED_REMINDER_TYPE",
                    "Only expiry reminders and payment reminders can be fetched");
        }
    }

    /**
     * The subscription half of the automation eligibility check: the exact
     * inverse of {@link GymService#assertWritable(Gym)}, kept in one place so a
     * future change to the write guard stays in step. TRIAL is eligible
     * regardless of {@code trialEndsAt}; ACTIVE is eligible; PAST_DUE is eligible
     * while {@code graceEndsAt} is null or not yet passed (equality is eligible);
     * SUSPENDED and CANCELLED are excluded.
     */
    static boolean isSubscriptionEligible(Gym gym, Instant now) {
        SubscriptionStatus status = gym.getSubscriptionStatus();
        if (status == SubscriptionStatus.SUSPENDED || status == SubscriptionStatus.CANCELLED) {
            return false;
        }
        return status != SubscriptionStatus.PAST_DUE
                || gym.getGraceEndsAt() == null
                || !now.isAfter(gym.getGraceEndsAt());
    }

    private static String encodeCursor(NotificationDtos.EligibleReminder reminder) {
        String raw = reminder.gymId() + ":" + reminder.membershipId();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static Cursor decodeCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        String raw;
        try {
            raw = new String(Base64.getUrlDecoder().decode(cursor.trim()), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            throw invalidCursor();
        }
        int separator = raw.indexOf(':');
        if (separator <= 0 || separator != raw.lastIndexOf(':') || separator == raw.length() - 1) {
            throw invalidCursor();
        }
        try {
            return new Cursor(UUID.fromString(raw.substring(0, separator)),
                    UUID.fromString(raw.substring(separator + 1)));
        } catch (IllegalArgumentException ex) {
            throw invalidCursor();
        }
    }

    private static ApiException invalidCursor() {
        return ApiException.badRequest("INVALID_CURSOR", "The pagination cursor is malformed");
    }

    /** Decoded {@code base64(gymId + ":" + membershipId)} cursor. */
    private record Cursor(UUID gymId, UUID membershipId) {
    }

    /**
     * Records an outbound message after n8n has handed it to Meta. Charging the
     * wallet and writing the idempotency row happen in one transaction.
     */
    @Transactional
    public InternalDtos.RecordNotificationResponse record(InternalDtos.RecordNotificationRequest request) {
        if (!properties.whatsapp().paidMessagingEnabled()) {
            throw ApiException.serviceUnavailable("PAID_MESSAGING_DISABLED",
                    "Paid WhatsApp messaging is disabled until the delivery-based wallet and reservation "
                            + "lifecycle is deployed. See docs/MESSAGING_ARCHITECTURE.md.");
        }
        Gym gym = gymRepository.findById(request.gymId())
                .orElseThrow(() -> ApiException.notFound("GYM_NOT_FOUND", "Gym account not found"));
        Member member = memberRepository.findInGym(request.memberId(), gym.getId())
                .orElseThrow(() -> ApiException.notFound("MEMBER_NOT_FOUND", "Member not found"));

        Membership membership = null;
        if (request.membershipId() != null) {
            membership = membershipRepository.findInGym(request.membershipId(), gym.getId())
                    .orElseThrow(() -> ApiException.notFound("MEMBERSHIP_NOT_FOUND", "Membership not found"));
            if (!membership.getMember().getId().equals(member.getId())) {
                throw ApiException.badRequest("MEMBERSHIP_MEMBER_MISMATCH",
                        "The membership does not belong to this member");
            }
        }

        LocalDate today = LocalDate.now(clock);
        String idempotencyKey = request.idempotencyKey() == null || request.idempotencyKey().isBlank()
                ? idempotencyKey(request.type(), member.getId(), membership, today)
                : request.idempotencyKey().trim();

        var existing = notificationLogRepository.findByGymIdAndIdempotencyKey(gym.getId(), idempotencyKey);
        if (existing.isPresent()) {
            NotificationLog log = existing.get();
            return new InternalDtos.RecordNotificationResponse(
                    log.getId(), log.getStatus(), true, MoneyUtils.ZERO, walletService.balance(gym.getId()));
        }

        BigDecimal cost = request.cost() == null
                ? MoneyUtils.moneyOrZero(properties.whatsapp().messageCost())
                : MoneyUtils.moneyOrZero(request.cost());
        WalletService.ChargeResult charge = walletService.charge(gym.getId(), cost,
                "WhatsApp " + request.type(), idempotencyKey);

        NotificationLog notification = new NotificationLog();
        notification.setGymId(gym.getId());
        notification.setMemberId(member.getId());
        notification.setMembershipId(membership == null ? null : membership.getId());
        notification.setType(request.type());
        notification.setChannel(com.gymflow.backend.domain.NotificationChannel.WHATSAPP);
        notification.setTemplateName(trimToNull(request.templateName()));
        notification.setIdempotencyKey(idempotencyKey);
        notification.setProviderMessageId(trimToNull(request.providerMessageId()));
        notification.setCost(charge.charged());
        if (notification.getProviderMessageId() == null) {
            notification.setStatus(NotificationStatus.PENDING);
        } else {
            notification.setStatus(NotificationStatus.SENT);
            notification.setSentAt(Instant.now(clock));
        }
        notificationLogRepository.save(notification);

        if (request.variables() != null && !request.variables().isEmpty()) {
            log.debug("Notification {} variables: {}", notification.getId(), request.variables());
        }

        return new InternalDtos.RecordNotificationResponse(
                notification.getId(), notification.getStatus(), false, charge.charged(), charge.balance());
    }

    @Transactional
    public void updateFromWebhook(String providerMessageId, String metaStatus, String errorMessage,
                                  Instant occurredAt) {
        if (providerMessageId == null || providerMessageId.isBlank()) {
            return;
        }
        NotificationLog notification = notificationLogRepository.findByProviderMessageId(providerMessageId)
                .orElse(null);
        if (notification == null) {
            log.warn("WhatsApp webhook referenced unknown provider message id {}", providerMessageId);
            return;
        }
        String status = metaStatus == null ? "" : metaStatus.toLowerCase(Locale.ROOT);
        Instant when = occurredAt == null ? Instant.now(clock) : occurredAt;
        switch (status) {
            case "sent" -> {
                notification.setStatus(NotificationStatus.SENT);
                notification.setSentAt(when);
            }
            case "delivered" -> {
                notification.setStatus(NotificationStatus.DELIVERED);
                if (notification.getDeliveredAt() == null) {
                    notification.setDeliveredAt(when);
                }
            }
            case "read" -> {
                notification.setStatus(NotificationStatus.READ);
                if (notification.getDeliveredAt() == null) {
                    notification.setDeliveredAt(when);
                }
                notification.setReadAt(when);
            }
            case "failed" -> {
                notification.setStatus(NotificationStatus.FAILED);
                notification.setErrorMessage(errorMessage == null ? "Delivery failed" : truncate(errorMessage, 500));
            }
            default -> {
                log.debug("Ignoring WhatsApp status '{}' for {}", metaStatus, providerMessageId);
                return;
            }
        }
        notificationLogRepository.save(notification);
    }

    @Transactional(readOnly = true)
    public PageResponse<NotificationDtos.NotificationResponse> list(Integer page, Integer size, UUID memberId,
                                                                    NotificationType type,
                                                                    NotificationStatus status) {
        return listForGym(SecurityUtils.requireGymId(), page, size, memberId, type, status);
    }

    @Transactional(readOnly = true)
    public PageResponse<NotificationDtos.NotificationResponse> listForGym(UUID gymId, Integer page, Integer size,
                                                                          UUID memberId, NotificationType type,
                                                                          NotificationStatus status) {
        int pageNumber = page == null ? 0 : page;
        int pageSize = size == null ? 20 : size;
        if (pageNumber < 0) {
            throw ApiException.badRequest("INVALID_PAGE", "Page must be zero or greater");
        }
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw ApiException.badRequest("INVALID_PAGE_SIZE", "Page size must be between 1 and " + MAX_PAGE_SIZE);
        }

        Specification<NotificationLog> specification = (root, query, criteriaBuilder) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(criteriaBuilder.equal(root.get("gymId"), gymId));
            if (memberId != null) {
                predicates.add(criteriaBuilder.equal(root.get("memberId"), memberId));
            }
            if (type != null) {
                predicates.add(criteriaBuilder.equal(root.get("type"), type));
            }
            if (status != null) {
                predicates.add(criteriaBuilder.equal(root.get("status"), status));
            }
            return criteriaBuilder.and(predicates.toArray(new Predicate[0]));
        };

        Pageable pageable = PageRequest.of(pageNumber, pageSize,
                Sort.by(Sort.Order.desc("createdAt")));
        Page<NotificationLog> result = notificationLogRepository.findAll(specification, pageable);
        return PageResponse.from(result, NotificationDtos.NotificationResponse::from);
    }

    private static BigDecimal outstanding(Membership membership, Map<UUID, BigDecimal> paidByMembership) {
        BigDecimal fee = MoneyUtils.moneyOrZero(membership.getTotalFee());
        BigDecimal paid = MoneyUtils.moneyOrZero(paidByMembership.get(membership.getId()));
        BigDecimal remaining = fee.subtract(paid);
        return remaining.signum() < 0 ? MoneyUtils.ZERO : MoneyUtils.moneyOrZero(remaining);
    }

    private static String idempotencyKey(NotificationType type, Membership membership) {
        return type.name() + ":" + membership.getId() + ":" + membership.getEndDate();
    }

    private static String idempotencyKey(NotificationType type, UUID memberId, Membership membership,
                                         LocalDate today) {
        if (membership != null) {
            return type.name() + ":" + membership.getId() + ":" + membership.getEndDate();
        }
        return type.name() + ":" + memberId + ":" + today;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
