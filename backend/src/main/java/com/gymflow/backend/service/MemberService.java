package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.common.MoneyUtils;
import com.gymflow.backend.common.PageResponse;
import com.gymflow.backend.common.PhoneNumbers;
import com.gymflow.backend.domain.Gender;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.MemberStatus;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.domain.Payment;
import com.gymflow.backend.repository.MemberRepository;
import com.gymflow.backend.repository.MembershipBalanceView;
import com.gymflow.backend.repository.MembershipRepository;
import com.gymflow.backend.repository.NotificationLogRepository;
import com.gymflow.backend.repository.PaymentRepository;
import com.gymflow.backend.security.SecurityUtils;
import com.gymflow.backend.web.dto.MemberDtos;
import com.gymflow.backend.web.dto.MembershipDtos;
import com.gymflow.backend.web.dto.NotificationDtos;
import com.gymflow.backend.web.dto.PaymentDtos;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class MemberService {

    private static final int MAX_PAGE_SIZE = 100;

    private final MemberRepository memberRepository;
    private final MembershipRepository membershipRepository;
    private final PaymentRepository paymentRepository;
    private final NotificationLogRepository notificationLogRepository;
    private final GymService gymService;
    private final MembershipInsightsService insightsService;
    private final MembershipMapper membershipMapper;
    private final Clock clock;

    public MemberService(MemberRepository memberRepository,
                         MembershipRepository membershipRepository,
                         PaymentRepository paymentRepository,
                         NotificationLogRepository notificationLogRepository,
                         GymService gymService,
                         MembershipInsightsService insightsService,
                         MembershipMapper membershipMapper,
                         Clock clock) {
        this.memberRepository = memberRepository;
        this.membershipRepository = membershipRepository;
        this.paymentRepository = paymentRepository;
        this.notificationLogRepository = notificationLogRepository;
        this.gymService = gymService;
        this.insightsService = insightsService;
        this.membershipMapper = membershipMapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<MemberDtos.MemberResponse> search(String query, MemberStatus status, Boolean archived,
                                                          int page, int size, String sort, String direction) {
        validatePaging(page, size);
        UUID gymId = SecurityUtils.requireGymId();
        LocalDate today = LocalDate.now(clock);
        List<MemberDtos.MemberResponse> filtered = filtered(gymId, query, status, archived, sort, direction, today);

        int from = Math.min(page * size, filtered.size());
        int to = Math.min(from + size, filtered.size());
        return PageResponse.of(filtered.subList(from, to), page, size, filtered.size());
    }

    /** Full filtered list used by CSV export (no pagination). */
    @Transactional(readOnly = true)
    public List<MemberDtos.MemberResponse> export(String query, MemberStatus status, Boolean archived) {
        UUID gymId = SecurityUtils.requireGymId();
        return filtered(gymId, query, status, archived, "name", "asc", LocalDate.now(clock));
    }

    @Transactional(readOnly = true)
    public MemberDtos.MemberResponse get(UUID memberId) {
        UUID gymId = SecurityUtils.requireGymId();
        Member member = requireMember(gymId, memberId);
        LocalDate today = LocalDate.now(clock);
        MembershipInsightsService.Snapshot snapshot = insightsService.snapshotForMember(gymId, memberId, today);
        return toResponse(member, snapshot, today);
    }

    @Transactional
    public MemberDtos.MemberResponse create(MemberDtos.CreateMemberRequest request) {
        Gym gym = gymService.requireCurrentWritableGym();
        assertCapacity(gym);

        String phone = normalizePhone(request.phone());
        if (phoneExists(gym.getId(), phone)) {
            throw ApiException.conflict("DUPLICATE_PHONE",
                    "An active member with this phone number already exists");
        }

        LocalDate today = LocalDate.now(clock);
        LocalDate joinDate = request.joinDate() == null ? today : request.joinDate();
        if (joinDate.isAfter(today)) {
            throw ApiException.badRequest("INVALID_JOIN_DATE", "Joining date cannot be in the future");
        }

        Member member = new Member();
        member.setGym(gym);
        member.setName(request.name().trim());
        member.setPhone(phone);
        applyContactFields(member, request.email(), request.gender(), request.dateOfBirth(), request.address(),
                request.notes());
        member.setWhatsappOptIn(request.whatsappOptIn() == null || request.whatsappOptIn());
        member.setJoinDate(joinDate);
        member.setCreatedBy(SecurityUtils.requireUserId());
        memberRepository.save(member);

        return toResponse(member, MembershipInsightsService.Snapshot.empty(), today);
    }

    @Transactional
    public MemberDtos.MemberResponse update(UUID memberId, MemberDtos.UpdateMemberRequest request) {
        Gym gym = gymService.requireCurrentWritableGym();
        Member member = requireMember(gym.getId(), memberId);
        String phone = normalizePhone(request.phone());

        if (!phone.equals(member.getPhone()) && phoneExists(gym.getId(), phone)) {
            throw ApiException.conflict("DUPLICATE_PHONE",
                    "Another active member already uses this phone number");
        }

        LocalDate today = LocalDate.now(clock);
        if (request.joinDate() != null && request.joinDate().isAfter(today)) {
            throw ApiException.badRequest("INVALID_JOIN_DATE", "Joining date cannot be in the future");
        }

        member.setName(request.name().trim());
        member.setPhone(phone);
        applyContactFields(member, request.email(), request.gender(), request.dateOfBirth(), request.address(),
                request.notes());
        if (request.whatsappOptIn() != null) {
            member.setWhatsappOptIn(request.whatsappOptIn());
        }
        if (request.joinDate() != null) {
            member.setJoinDate(request.joinDate());
        }
        memberRepository.save(member);

        MembershipInsightsService.Snapshot snapshot = insightsService.snapshotForMember(gym.getId(), memberId, today);
        return toResponse(member, snapshot, today);
    }

    @Transactional
    public MemberDtos.MemberResponse archive(UUID memberId) {
        Gym gym = gymService.requireCurrentWritableGym();
        Member member = requireMember(gym.getId(), memberId);
        if (!member.isArchived()) {
            member.archive();
            memberRepository.save(member);
        }
        LocalDate today = LocalDate.now(clock);
        MembershipInsightsService.Snapshot snapshot = insightsService.snapshotForMember(gym.getId(), memberId, today);
        return toResponse(member, snapshot, today);
    }

    @Transactional
    public MemberDtos.MemberResponse restore(UUID memberId) {
        Gym gym = gymService.requireCurrentWritableGym();
        Member member = requireMember(gym.getId(), memberId);
        assertCapacity(gym);
        if (phoneExists(gym.getId(), member.getPhone())) {
            throw ApiException.conflict("DUPLICATE_PHONE",
                    "An active member already uses this phone number. Archive or edit that record first.");
        }
        member.restore();
        memberRepository.save(member);

        LocalDate today = LocalDate.now(clock);
        MembershipInsightsService.Snapshot snapshot = insightsService.snapshotForMember(gym.getId(), memberId, today);
        return toResponse(member, snapshot, today);
    }

    @Transactional(readOnly = true)
    public MemberDtos.MemberProfileResponse profile(UUID memberId) {
        UUID gymId = SecurityUtils.requireGymId();
        Member member = requireMember(gymId, memberId);
        LocalDate today = LocalDate.now(clock);
        MembershipInsightsService.Snapshot snapshot = insightsService.snapshotForMember(gymId, memberId, today);

        Map<UUID, BigDecimal> paidByMembership = membershipRepository.findBalanceRowsForMember(gymId, memberId)
                .stream()
                .collect(Collectors.toMap(MembershipBalanceView::getMembershipId,
                        MembershipBalanceView::getPaidAmount));

        List<MembershipDtos.MembershipResponse> memberships = membershipRepository
                .findByGymIdAndMemberIdOrderByStartDateDesc(gymId, memberId)
                .stream()
                .map(membership -> membershipMapper.toResponse(
                        membership,
                        paidByMembership.getOrDefault(membership.getId(), MoneyUtils.ZERO),
                        today))
                .toList();

        List<Payment> payments = paymentRepository.findByGymIdAndMemberIdOrderByPaidAtDesc(gymId, memberId);
        List<PaymentDtos.PaymentResponse> paymentResponses = payments.stream()
                .map(PaymentDtos.PaymentResponse::from)
                .toList();

        List<NotificationDtos.NotificationResponse> notifications = notificationLogRepository
                .findTop20ByGymIdAndMemberIdOrderByCreatedAtDesc(gymId, memberId)
                .stream()
                .map(NotificationDtos.NotificationResponse::from)
                .toList();

        PaymentDtos.MemberBalanceResponse balance = new PaymentDtos.MemberBalanceResponse(
                memberId,
                snapshot.totalBilled(),
                snapshot.totalPaid(),
                snapshot.outstanding(),
                snapshot.membershipCount());

        return new MemberDtos.MemberProfileResponse(
                toResponse(member, snapshot, today),
                memberships,
                paymentResponses,
                notifications,
                balance);
    }

    @Transactional(readOnly = true)
    public PaymentDtos.MemberBalanceResponse balance(UUID memberId) {
        UUID gymId = SecurityUtils.requireGymId();
        requireMember(gymId, memberId);
        MembershipInsightsService.Snapshot snapshot = insightsService.snapshotForMember(
                gymId, memberId, LocalDate.now(clock));
        return new PaymentDtos.MemberBalanceResponse(
                memberId, snapshot.totalBilled(), snapshot.totalPaid(), snapshot.outstanding(),
                snapshot.membershipCount());
    }

    @Transactional(readOnly = true)
    public Member requireMember(UUID gymId, UUID memberId) {
        return memberRepository.findInGym(memberId, gymId)
                .orElseThrow(() -> ApiException.notFound("MEMBER_NOT_FOUND", "Member not found"));
    }

    public void assertCapacity(Gym gym) {
        long used = memberRepository.countByGymIdAndArchivedFalse(gym.getId());
        if (used >= gym.getActiveMemberLimit()) {
            throw ApiException.conflict("MEMBER_LIMIT_REACHED",
                    "Your " + gym.getTier().name() + " plan allows " + gym.getActiveMemberLimit()
                            + " active members. Archive a member or upgrade your plan to add more.");
        }
    }

    public static String normalizePhone(String raw) {
        return PhoneNumbers.normalize(raw);
    }

    private boolean phoneExists(UUID gymId, String phone) {
        String key = PhoneNumbers.key(phone);
        return memberRepository.findByGymIdAndArchivedFalseOrderByNameAsc(gymId).stream()
                .anyMatch(existing -> PhoneNumbers.key(existing.getPhone()).equals(key));
    }

    private List<MemberDtos.MemberResponse> filtered(UUID gymId, String query, MemberStatus status,
                                                     Boolean archived, String sort, String direction,
                                                     LocalDate today) {
        List<Member> members = loadMembers(gymId, status == MemberStatus.ARCHIVED ? Boolean.TRUE : archived);
        Map<UUID, MembershipInsightsService.Snapshot> snapshots = insightsService.snapshotsForGym(gymId, today);
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);

        return members.stream()
                .filter(member -> matches(member, needle))
                .map(member -> toResponse(member,
                        snapshots.getOrDefault(member.getId(), MembershipInsightsService.Snapshot.empty()),
                        today))
                .filter(response -> status == null || response.status() == status)
                .sorted(comparator(sort, direction))
                .toList();
    }

    private List<Member> loadMembers(UUID gymId, Boolean archived) {
        if (Boolean.TRUE.equals(archived)) {
            return memberRepository.findByGymIdAndArchivedTrueOrderByNameAsc(gymId);
        }
        if (Boolean.FALSE.equals(archived)) {
            return memberRepository.findByGymIdAndArchivedFalseOrderByNameAsc(gymId);
        }
        return memberRepository.findByGymIdOrderByNameAsc(gymId);
    }

    private boolean matches(Member member, String needle) {
        if (needle.isEmpty()) {
            return true;
        }
        String name = member.getName() == null ? "" : member.getName().toLowerCase(Locale.ROOT);
        String email = member.getEmail() == null ? "" : member.getEmail().toLowerCase(Locale.ROOT);
        String phoneDigits = needle.replaceAll("[^0-9]", "");
        return name.contains(needle)
                || email.contains(needle)
                || (!phoneDigits.isEmpty() && member.getPhone().contains(phoneDigits));
    }

    private MemberDtos.MemberResponse toResponse(Member member, MembershipInsightsService.Snapshot snapshot,
                                                 LocalDate today) {
        MemberStatus status = insightsService.status(member, snapshot, today);
        Membership display = snapshot.current() != null
                ? snapshot.current()
                : (snapshot.next() != null ? snapshot.next() : snapshot.latest());
        Long daysUntilExpiry = display == null ? null : ChronoUnit.DAYS.between(today, display.getEndDate());

        return new MemberDtos.MemberResponse(
                member.getId(),
                member.getName(),
                member.getPhone(),
                member.getEmail(),
                member.getGender(),
                member.getDateOfBirth(),
                member.getJoinDate(),
                member.getAddress(),
                member.getNotes(),
                member.isWhatsappOptIn(),
                member.isArchived(),
                member.getArchivedAt(),
                status,
                display == null ? null : display.getPlanName(),
                display == null ? null : display.getStartDate(),
                display == null ? null : display.getEndDate(),
                daysUntilExpiry,
                snapshot.totalBilled(),
                snapshot.totalPaid(),
                snapshot.outstanding(),
                member.getCreatedAt(),
                member.getUpdatedAt());
    }

    private Comparator<MemberDtos.MemberResponse> comparator(String sort, String direction) {
        Comparator<MemberDtos.MemberResponse> comparator = switch (sort == null ? "name" : sort) {
            case "joinDate" -> Comparator.comparing(MemberDtos.MemberResponse::joinDate,
                    Comparator.nullsLast(Comparator.naturalOrder()));
            case "createdAt" -> Comparator.comparing(MemberDtos.MemberResponse::createdAt,
                    Comparator.nullsLast(Comparator.naturalOrder()));
            case "status" -> Comparator.comparing(MemberDtos.MemberResponse::status);
            case "outstanding" -> Comparator.comparing(MemberDtos.MemberResponse::outstandingBalance,
                    Comparator.nullsLast(Comparator.naturalOrder()));
            case "expiry" -> Comparator.comparing(MemberDtos.MemberResponse::membershipEnd,
                    Comparator.nullsLast(Comparator.naturalOrder()));
            default -> Comparator.comparing(
                    response -> response.name() == null ? "" : response.name().toLowerCase(Locale.ROOT));
        };
        comparator = comparator.thenComparing(response -> response.name() == null ? "" : response.name());
        if ("desc".equalsIgnoreCase(direction)) {
            comparator = comparator.reversed();
        }
        return comparator;
    }

    private void applyContactFields(Member member, String email, Gender gender, LocalDate dateOfBirth,
                                    String address, String notes) {
        member.setEmail(trimToNull(email));
        member.setGender(gender);
        member.setDateOfBirth(dateOfBirth);
        member.setAddress(trimToNull(address));
        member.setNotes(trimToNull(notes));
    }

    private static void validatePaging(int page, int size) {
        if (page < 0) {
            throw ApiException.badRequest("INVALID_PAGE", "Page must be zero or greater");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw ApiException.badRequest("INVALID_PAGE_SIZE", "Page size must be between 1 and " + MAX_PAGE_SIZE);
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
