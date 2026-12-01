package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.common.MoneyUtils;
import com.gymflow.backend.common.PageResponse;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.domain.Payment;
import com.gymflow.backend.domain.PaymentMethod;
import com.gymflow.backend.repository.MemberRepository;
import com.gymflow.backend.repository.PaymentRepository;
import com.gymflow.backend.security.SecurityUtils;
import com.gymflow.backend.web.dto.PaymentDtos;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class PaymentService {

    private static final int MAX_PAGE_SIZE = 100;

    private final PaymentRepository paymentRepository;
    private final MemberRepository memberRepository;
    private final MembershipService membershipService;
    private final GymService gymService;
    private final ZoneId zoneId;
    private final Clock clock;

    public PaymentService(PaymentRepository paymentRepository,
                          MemberRepository memberRepository,
                          MembershipService membershipService,
                          GymService gymService,
                          ZoneId zoneId,
                          Clock clock) {
        this.paymentRepository = paymentRepository;
        this.memberRepository = memberRepository;
        this.membershipService = membershipService;
        this.gymService = gymService;
        this.zoneId = zoneId;
        this.clock = clock;
    }

    @Transactional
    public PaymentDtos.PaymentResponse record(UUID memberId, PaymentDtos.CreatePaymentRequest request) {
        Gym gym = gymService.requireCurrentWritableGym();
        Member member = requireMember(gym.getId(), memberId);
        return record(gym, member, request.membershipId(), request.amount(), request.method(), request.reference(),
                request.notes(), request.paidAt(), SecurityUtils.requireUserId(), null);
    }

    /**
     * Explicit-gym variant for trusted internal callers (for example n8n) that run
     * outside a security context. The caller must ensure the gym is writable.
     *
     * <p>{@code idempotencyKey} is optional; when supplied it is stored on the
     * payment and the database unique index rejects a second payment with the
     * same key in the same gym.</p>
     */
    @Transactional
    public PaymentDtos.PaymentResponse record(Gym gym, Member member, UUID membershipId, BigDecimal amount,
                                              PaymentMethod method, String reference, String notes, Instant paidAt,
                                              UUID recordedBy, String idempotencyKey) {
        Membership membership = membershipService.requireMembershipForUpdate(gym.getId(), membershipId);

        if (!membership.getMember().getId().equals(member.getId())) {
            throw ApiException.badRequest("MEMBERSHIP_MEMBER_MISMATCH",
                    "The selected membership does not belong to this member");
        }
        if (membership.isCancelled()) {
            throw ApiException.conflict("MEMBERSHIP_CANCELLED",
                    "Payments cannot be recorded against a cancelled membership");
        }

        BigDecimal fee = MoneyUtils.moneyOrZero(membership.getTotalFee());
        BigDecimal alreadyPaid = MoneyUtils.moneyOrZero(
                paymentRepository.sumByMembershipId(membership.getId()));
        BigDecimal outstanding = fee.subtract(alreadyPaid);
        BigDecimal normalizedAmount = MoneyUtils.money(amount);

        if (outstanding.signum() <= 0) {
            throw ApiException.conflict("MEMBERSHIP_FULLY_PAID",
                    "This membership has no outstanding balance");
        }
        if (normalizedAmount.compareTo(outstanding) > 0) {
            throw ApiException.badRequest("PAYMENT_EXCEEDS_OUTSTANDING",
                    "The outstanding balance is INR " + outstanding.toPlainString()
                            + "; a larger payment cannot be recorded.");
        }

        Payment payment = new Payment();
        payment.setGym(gym);
        payment.setMember(member);
        payment.setMembership(membership);
        payment.setAmount(normalizedAmount);
        payment.setMethod(method);
        payment.setReference(trimToNull(reference));
        payment.setNotes(trimToNull(notes));
        payment.setPaidAt(paidAt == null ? Instant.now(clock) : paidAt);
        payment.setRecordedBy(recordedBy);
        payment.setIdempotencyKey(trimToNull(idempotencyKey));
        paymentRepository.save(payment);

        return PaymentDtos.PaymentResponse.from(payment);
    }

    @Transactional(readOnly = true)
    public List<PaymentDtos.PaymentResponse> listForMember(UUID memberId) {
        UUID gymId = SecurityUtils.requireGymId();
        requireMember(gymId, memberId);
        return paymentRepository.findByGymIdAndMemberIdOrderByPaidAtDesc(gymId, memberId).stream()
                .map(PaymentDtos.PaymentResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentDtos.PaymentResponse> search(LocalDate from, LocalDate to, PaymentMethod method,
                                                            UUID memberId, int page, int size) {
        validatePaging(page, size);
        UUID gymId = SecurityUtils.requireGymId();

        Specification<Payment> specification = (root, query, criteriaBuilder) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(criteriaBuilder.equal(root.get("gym").get("id"), gymId));
            if (from != null) {
                predicates.add(criteriaBuilder.greaterThanOrEqualTo(root.get("paidAt"),
                        from.atStartOfDay(zoneId).toInstant()));
            }
            if (to != null) {
                predicates.add(criteriaBuilder.lessThan(root.get("paidAt"),
                        to.plusDays(1).atStartOfDay(zoneId).toInstant()));
            }
            if (method != null) {
                predicates.add(criteriaBuilder.equal(root.get("method"), method));
            }
            if (memberId != null) {
                predicates.add(criteriaBuilder.equal(root.get("member").get("id"), memberId));
            }
            return criteriaBuilder.and(predicates.toArray(new Predicate[0]));
        };

        Pageable pageable = PageRequest.of(page, size,
                Sort.by(Sort.Order.desc("paidAt"), Sort.Order.desc("createdAt")));
        Page<Payment> result = paymentRepository.findAll(specification, pageable);
        return PageResponse.from(result, PaymentDtos.PaymentResponse::from);
    }

    @Transactional(readOnly = true)
    public PaymentDtos.PaymentResponse get(UUID paymentId) {
        UUID gymId = SecurityUtils.requireGymId();
        Payment payment = paymentRepository.findInGym(paymentId, gymId)
                .orElseThrow(() -> ApiException.notFound("PAYMENT_NOT_FOUND", "Payment not found"));
        return PaymentDtos.PaymentResponse.from(payment);
    }

    private Member requireMember(UUID gymId, UUID memberId) {
        return memberRepository.findInGym(memberId, gymId)
                .orElseThrow(() -> ApiException.notFound("MEMBER_NOT_FOUND", "Member not found"));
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
