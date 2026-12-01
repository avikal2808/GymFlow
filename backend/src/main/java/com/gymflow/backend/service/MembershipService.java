package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.common.MoneyUtils;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.domain.MembershipPlan;
import com.gymflow.backend.repository.MemberRepository;
import com.gymflow.backend.repository.MembershipBalanceView;
import com.gymflow.backend.repository.MembershipRepository;
import com.gymflow.backend.repository.PaymentRepository;
import com.gymflow.backend.security.SecurityUtils;
import com.gymflow.backend.web.dto.MembershipDtos;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class MembershipService {

    private final MembershipRepository membershipRepository;
    private final MemberRepository memberRepository;
    private final PaymentRepository paymentRepository;
    private final PlanService planService;
    private final GymService gymService;
    private final MembershipInsightsService insightsService;
    private final MembershipMapper membershipMapper;
    private final MembershipDateCalculator dateCalculator;
    private final Clock clock;

    public MembershipService(MembershipRepository membershipRepository,
                             MemberRepository memberRepository,
                             PaymentRepository paymentRepository,
                             PlanService planService,
                             GymService gymService,
                             MembershipInsightsService insightsService,
                             MembershipMapper membershipMapper,
                             MembershipDateCalculator dateCalculator,
                             Clock clock) {
        this.membershipRepository = membershipRepository;
        this.memberRepository = memberRepository;
        this.paymentRepository = paymentRepository;
        this.planService = planService;
        this.gymService = gymService;
        this.insightsService = insightsService;
        this.membershipMapper = membershipMapper;
        this.dateCalculator = dateCalculator;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<MembershipDtos.MembershipResponse> listForMember(UUID memberId) {
        UUID gymId = SecurityUtils.requireGymId();
        requireMember(gymId, memberId);
        LocalDate today = LocalDate.now(clock);
        Map<UUID, BigDecimal> paidByMembership = membershipRepository.findBalanceRowsForMember(gymId, memberId)
                .stream()
                .collect(Collectors.toMap(MembershipBalanceView::getMembershipId,
                        MembershipBalanceView::getPaidAmount));

        return membershipRepository.findByGymIdAndMemberIdOrderByStartDateDesc(gymId, memberId).stream()
                .map(membership -> membershipMapper.toResponse(
                        membership,
                        paidByMembership.getOrDefault(membership.getId(), MoneyUtils.ZERO),
                        today))
                .toList();
    }

    @Transactional(readOnly = true)
    public MembershipDtos.MembershipResponse current(UUID memberId) {
        UUID gymId = SecurityUtils.requireGymId();
        requireMember(gymId, memberId);
        LocalDate today = LocalDate.now(clock);
        Membership membership = membershipRepository.findCovering(memberId, today)
                .orElseThrow(() -> ApiException.notFound("NO_ACTIVE_MEMBERSHIP",
                        "This member does not have an active membership"));
        return membershipMapper.toResponse(
                membership, paymentRepository.sumByMembershipId(membership.getId()), today);
    }

    @Transactional
    public MembershipDtos.MembershipResponse activate(UUID memberId, MembershipDtos.ActivateMembershipRequest request) {
        Gym gym = gymService.requireCurrentWritableGym();
        return activate(gym, memberId, request.planId(), request.startDate(), request.totalFee(), request.notes(),
                SecurityUtils.requireUserId());
    }

    /**
     * Explicit-gym variant for trusted internal callers (for example n8n) that run
     * outside a security context. The caller must ensure the gym is writable.
     */
    @Transactional
    public MembershipDtos.MembershipResponse activate(Gym gym, UUID memberId, UUID planId, LocalDate startDate,
                                                      BigDecimal totalFee, String notes, UUID actorId) {
        Member member = requireMemberForUpdate(gym.getId(), memberId);
        assertNotArchived(member);
        MembershipPlan plan = requireUsablePlan(gym.getId(), planId);

        LocalDate today = LocalDate.now(clock);
        LocalDate resolvedStart = startDate == null ? today : startDate;
        LocalDate endDate = dateCalculator.endDate(resolvedStart, plan.getDurationMonths());
        assertNoOverlap(member.getId(), resolvedStart, endDate);

        BigDecimal fee = totalFee == null ? plan.getPrice() : totalFee;

        Membership membership = new Membership();
        membership.setGym(gym);
        membership.setMember(member);
        membership.setPlan(plan);
        membership.setPlanName(plan.getName());
        membership.setDurationMonths(plan.getDurationMonths());
        membership.setStartDate(resolvedStart);
        membership.setEndDate(endDate);
        membership.setTotalFee(MoneyUtils.moneyOrZero(fee));
        membership.setNotes(trimToNull(notes));
        membership.setCreatedBy(actorId);
        membershipRepository.save(membership);

        return membershipMapper.toResponse(membership, MoneyUtils.ZERO, today);
    }

    @Transactional
    public MembershipDtos.MembershipResponse renew(UUID memberId, MembershipDtos.RenewMembershipRequest request) {
        Gym gym = gymService.requireCurrentWritableGym();
        return renew(gym, memberId, request.planId(), request.totalFee(), request.notes(),
                SecurityUtils.requireUserId());
    }

    /**
     * Explicit-gym variant for trusted internal callers (for example n8n) that run
     * outside a security context. The caller must ensure the gym is writable.
     */
    @Transactional
    public MembershipDtos.MembershipResponse renew(Gym gym, UUID memberId, UUID planId, BigDecimal totalFee,
                                                   String notes, UUID actorId) {
        Member member = requireMemberForUpdate(gym.getId(), memberId);
        assertNotArchived(member);
        MembershipPlan plan = requireUsablePlan(gym.getId(), planId);

        LocalDate today = LocalDate.now(clock);
        LocalDate latestEnd = latestLiveEnd(gym.getId(), memberId);
        LocalDate startDate = dateCalculator.renewalStart(today, latestEnd);
        LocalDate endDate = dateCalculator.endDate(startDate, plan.getDurationMonths());
        assertNoOverlap(member.getId(), startDate, endDate);

        BigDecimal fee = totalFee == null ? plan.getPrice() : totalFee;

        Membership membership = new Membership();
        membership.setGym(gym);
        membership.setMember(member);
        membership.setPlan(plan);
        membership.setPlanName(plan.getName());
        membership.setDurationMonths(plan.getDurationMonths());
        membership.setStartDate(startDate);
        membership.setEndDate(endDate);
        membership.setTotalFee(MoneyUtils.moneyOrZero(fee));
        membership.setNotes(trimToNull(notes));
        membership.setCreatedBy(actorId);
        membershipRepository.save(membership);

        return membershipMapper.toResponse(membership, MoneyUtils.ZERO, today);
    }

    @Transactional(readOnly = true)
    public MembershipDtos.RenewalQuoteResponse quote(UUID memberId, UUID planId) {
        UUID gymId = SecurityUtils.requireGymId();
        requireMember(gymId, memberId);
        MembershipPlan plan = planService.requirePlan(gymId, planId);

        LocalDate today = LocalDate.now(clock);
        LocalDate startDate = dateCalculator.renewalStart(today, latestLiveEnd(gymId, memberId));
        LocalDate endDate = dateCalculator.endDate(startDate, plan.getDurationMonths());
        BigDecimal outstanding = insightsService.snapshotForMember(gymId, memberId, today).outstanding();
        BigDecimal fee = MoneyUtils.moneyOrZero(plan.getPrice());

        return new MembershipDtos.RenewalQuoteResponse(
                memberId,
                plan.getId(),
                plan.getName(),
                plan.getDurationMonths(),
                fee,
                startDate,
                endDate,
                outstanding,
                MoneyUtils.moneyOrZero(fee.add(outstanding)));
    }

    /**
     * Cancels a mistakenly-created membership. Cancellation is refused once money
     * has been recorded against the period, because the payment ledger is
     * immutable and must keep pointing at a real membership.
     */
    @Transactional
    public MembershipDtos.MembershipResponse cancel(UUID membershipId,
                                                    MembershipDtos.CancelMembershipRequest request) {
        Gym gym = gymService.requireCurrentWritableGym();
        Membership membership = membershipRepository.findInGym(membershipId, gym.getId())
                .orElseThrow(() -> ApiException.notFound("MEMBERSHIP_NOT_FOUND", "Membership not found"));

        if (membership.isCancelled()) {
            return membershipMapper.toResponse(membership,
                    paymentRepository.sumByMembershipId(membership.getId()), LocalDate.now(clock));
        }
        BigDecimal paid = paymentRepository.sumByMembershipId(membership.getId());
        if (MoneyUtils.isPositive(paid)) {
            throw ApiException.conflict("MEMBERSHIP_HAS_PAYMENTS",
                    "This membership already has payments recorded. Reverse the payments before cancelling.");
        }
        membership.setCancelledAt(java.time.Instant.now());
        membership.setCancelledReason(request.reason().trim());
        membershipRepository.save(membership);

        return membershipMapper.toResponse(membership, MoneyUtils.ZERO, LocalDate.now(clock));
    }

    @Transactional(readOnly = true)
    public Membership requireMembership(UUID gymId, UUID membershipId) {
        return membershipRepository.findInGym(membershipId, gymId)
                .orElseThrow(() -> ApiException.notFound("MEMBERSHIP_NOT_FOUND", "Membership not found"));
    }

    /**
     * Loads the membership while taking a row lock, so a concurrent payment for
     * the same membership cannot slip in between the outstanding-balance read and
     * the new payment insert. Must be called inside a writable transaction.
     */
    @Transactional
    public Membership requireMembershipForUpdate(UUID gymId, UUID membershipId) {
        return membershipRepository.findInGymForUpdate(membershipId, gymId)
                .orElseThrow(() -> ApiException.notFound("MEMBERSHIP_NOT_FOUND", "Membership not found"));
    }

    private Member requireMember(UUID gymId, UUID memberId) {
        return memberRepository.findInGym(memberId, gymId)
                .orElseThrow(() -> ApiException.notFound("MEMBER_NOT_FOUND", "Member not found"));
    }

    /**
     * Loads the member while taking a row lock. Membership creation/renewal is a
     * read-modify-write over the member's memberships, so the lock serialises
     * concurrent writes and keeps the no-overlap rule correct.
     */
    private Member requireMemberForUpdate(UUID gymId, UUID memberId) {
        return memberRepository.findInGymForUpdate(memberId, gymId)
                .orElseThrow(() -> ApiException.notFound("MEMBER_NOT_FOUND", "Member not found"));
    }

    private MembershipPlan requireUsablePlan(UUID gymId, UUID planId) {
        MembershipPlan plan = planService.requirePlan(gymId, planId);
        if (plan.isArchived()) {
            throw ApiException.conflict("PLAN_ARCHIVED", "This plan is archived and cannot be assigned");
        }
        return plan;
    }

    private LocalDate latestLiveEnd(UUID gymId, UUID memberId) {
        return membershipRepository
                .findFirstByGymIdAndMemberIdAndCancelledAtIsNullOrderByEndDateDesc(gymId, memberId)
                .map(Membership::getEndDate)
                .orElse(null);
    }

    private void assertNoOverlap(UUID memberId, LocalDate startDate, LocalDate endDate) {
        List<Membership> overlapping = membershipRepository.findOverlapping(memberId, startDate, endDate);
        if (!overlapping.isEmpty()) {
            Membership conflict = overlapping.get(0);
            throw ApiException.conflict("MEMBERSHIP_OVERLAP",
                    "This period overlaps an existing membership (" + conflict.getStartDate() + " to "
                            + conflict.getEndDate() + "). Renew instead of creating an overlapping period.");
        }
    }

    private void assertNotArchived(Member member) {
        if (member.isArchived()) {
            throw ApiException.conflict("MEMBER_ARCHIVED",
                    "Restore this member before assigning or renewing a membership");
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
