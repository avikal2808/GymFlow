package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.common.MoneyUtils;
import com.gymflow.backend.common.PhoneNumbers;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.domain.MembershipPlan;
import com.gymflow.backend.domain.Payment;
import com.gymflow.backend.domain.PaymentMethod;
import com.gymflow.backend.repository.GymRepository;
import com.gymflow.backend.repository.MemberRepository;
import com.gymflow.backend.repository.MembershipRepository;
import com.gymflow.backend.repository.PaymentRepository;
import com.gymflow.backend.web.dto.MemberDtos;
import com.gymflow.backend.web.dto.MembershipDtos;
import com.gymflow.backend.web.dto.PaymentDtos;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Resolves a member inside a gym from an owner-confirmed payment (name + phone +
 * amount) and records the resulting renewal and payment.
 *
 * <p>Used by both the owner API (gym and actor come from the security context)
 * and the internal API called by n8n (gym and actor are passed explicitly). A
 * member is matched on the normalised phone together with the name; when no
 * active member matches, a new one is created.</p>
 */
@Service
public class MemberPaymentSyncService {

    private final GymRepository gymRepository;
    private final MemberRepository memberRepository;
    private final MembershipRepository membershipRepository;
    private final PaymentRepository paymentRepository;
    private final MemberService memberService;
    private final MembershipService membershipService;
    private final PaymentService paymentService;
    private final PlanService planService;
    private final GymService gymService;
    private final Clock clock;

    public MemberPaymentSyncService(GymRepository gymRepository,
                                    MemberRepository memberRepository,
                                    MembershipRepository membershipRepository,
                                    PaymentRepository paymentRepository,
                                    MemberService memberService,
                                    MembershipService membershipService,
                                    PaymentService paymentService,
                                    PlanService planService,
                                    GymService gymService,
                                    Clock clock) {
        this.gymRepository = gymRepository;
        this.memberRepository = memberRepository;
        this.membershipRepository = membershipRepository;
        this.paymentRepository = paymentRepository;
        this.memberService = memberService;
        this.membershipService = membershipService;
        this.paymentService = paymentService;
        this.planService = planService;
        this.gymService = gymService;
        this.clock = clock;
    }

    /**
     * @param gymId   gym that owns the member (from the path on the internal API,
     *                or the security context on the owner API)
     * @param actorId account that triggered the sync, or {@code null} for n8n
     */
    @Transactional
    public MemberDtos.PaymentSyncResponse sync(UUID gymId, UUID actorId, MemberDtos.PaymentSyncRequest request) {
        Gym gym = gymRepository.findById(gymId)
                .orElseThrow(() -> ApiException.notFound("GYM_NOT_FOUND", "Gym account not found"));
        gymService.assertWritable(gym);

        String idempotencyKey = trimToNull(request.idempotencyKey());
        if (idempotencyKey != null) {
            Optional<Payment> replayed = paymentRepository.findByGymIdAndIdempotencyKey(gymId, idempotencyKey);
            if (replayed.isPresent()) {
                return replay(replayed.get());
            }
        }

        String phone = MemberService.normalizePhone(request.phone());
        String name = request.name().trim();
        String phoneKey = PhoneNumbers.key(phone);

        List<Member> activeMembers = memberRepository.findByGymIdAndArchivedFalseOrderByNameAsc(gymId);
        Optional<Member> match = activeMembers.stream()
                .filter(candidate -> PhoneNumbers.key(candidate.getPhone()).equals(phoneKey))
                .filter(candidate -> candidate.getName() != null && candidate.getName().equalsIgnoreCase(name))
                .findFirst();
        if (match.isEmpty() && activeMembers.stream()
                .anyMatch(candidate -> PhoneNumbers.key(candidate.getPhone()).equals(phoneKey))) {
            throw ApiException.conflict("DUPLICATE_PHONE",
                    "An active member already uses this phone number under a different name. "
                            + "Check the spelling of the name or update the existing member.");
        }

        MembershipPlan plan = resolvePlan(gymId, request.planId(), match.orElse(null));

        Member member;
        boolean memberCreated = false;
        if (match.isPresent()) {
            member = match.get();
        } else {
            memberService.assertCapacity(gym);
            member = new Member();
            member.setGym(gym);
            member.setName(name);
            member.setPhone(phone);
            member.setJoinDate(LocalDate.now(clock));
            member.setWhatsappOptIn(true);
            member.setCreatedBy(actorId);
            memberRepository.save(member);
            memberCreated = true;
        }

        MembershipDtos.MembershipResponse membership = membershipService.renew(
                gym, member.getId(), plan.getId(), null, request.notes(), actorId);

        PaymentMethod method = request.method() == null ? PaymentMethod.CASH : request.method();
        PaymentDtos.PaymentResponse payment = paymentService.record(
                gym, member, membership.id(), request.amount(), method, null, request.notes(),
                request.paidAt(), actorId, idempotencyKey);

        BigDecimal outstanding = MoneyUtils.moneyOrZero(membership.totalFee())
                .subtract(MoneyUtils.moneyOrZero(payment.amount()));

        return new MemberDtos.PaymentSyncResponse(
                memberCreated,
                member.getId(),
                member.getName(),
                member.getPhone(),
                membership.id(),
                membership.planName(),
                membership.startDate(),
                membership.endDate(),
                membership.totalFee(),
                payment.id(),
                payment.amount(),
                outstanding);
    }

    /**
     * The request may name a plan explicitly. Otherwise an existing member keeps
     * their most recent plan; a brand-new member has no history to fall back on,
     * so a plan must be supplied.
     */
    private MembershipPlan resolvePlan(UUID gymId, UUID requestedPlanId, Member existingMember) {
        if (requestedPlanId != null) {
            MembershipPlan plan = planService.requirePlan(gymId, requestedPlanId);
            if (plan.isArchived()) {
                throw ApiException.conflict("PLAN_ARCHIVED", "This plan is archived and cannot be assigned");
            }
            return plan;
        }
        if (existingMember != null) {
            MembershipPlan last = membershipRepository
                    .findFirstByGymIdAndMemberIdAndCancelledAtIsNullOrderByEndDateDesc(gymId, existingMember.getId())
                    .map(Membership::getPlan)
                    .orElse(null);
            if (last != null && !last.isArchived()) {
                return last;
            }
            if (last != null) {
                throw ApiException.conflict("PLAN_ARCHIVED",
                        "The member's previous plan is archived. Include planId in the request.");
            }
        }
        throw ApiException.badRequest("PLAN_REQUIRED",
                "No plan could be determined for this payment. Include planId in the request.");
    }

    /**
     * Rebuilds the response for a payment that has already been recorded under
     * the same idempotency key. The stored state is reported as-is; nothing new
     * is created.
     */
    private MemberDtos.PaymentSyncResponse replay(Payment payment) {
        Member member = payment.getMember();
        Membership membership = payment.getMembership();
        BigDecimal outstanding = MoneyUtils.moneyOrZero(membership.getTotalFee())
                .subtract(MoneyUtils.moneyOrZero(paymentRepository.sumByMembershipId(membership.getId())));
        return new MemberDtos.PaymentSyncResponse(
                false,
                member.getId(),
                member.getName(),
                member.getPhone(),
                membership.getId(),
                membership.getPlanName(),
                membership.getStartDate(),
                membership.getEndDate(),
                membership.getTotalFee(),
                payment.getId(),
                payment.getAmount(),
                outstanding);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
