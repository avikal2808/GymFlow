package com.gymflow.backend.service;

import com.gymflow.backend.common.MoneyUtils;
import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.MemberStatus;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.repository.MembershipBalanceView;
import com.gymflow.backend.repository.MembershipRepository;
import com.gymflow.backend.web.dto.MembershipDtos;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Derives the per-member picture (current period, next period, billed/paid/outstanding)
 * that the dashboard, member list and profile all share. Status is always computed
 * from dates, never stored, so it cannot drift.
 */
@Service
public class MembershipInsightsService {

    private static final int EXPIRING_SOON_DAYS = 7;

    private final MembershipRepository membershipRepository;

    public MembershipInsightsService(MembershipRepository membershipRepository) {
        this.membershipRepository = membershipRepository;
    }

    public record Snapshot(
            Membership current,
            Membership latest,
            Membership next,
            BigDecimal totalBilled,
            BigDecimal totalPaid,
            BigDecimal outstanding,
            int membershipCount
    ) {
        public boolean hasAnyMembership() {
            return latest != null;
        }

        public static Snapshot empty() {
            return new Snapshot(null, null, null, MoneyUtils.ZERO, MoneyUtils.ZERO, MoneyUtils.ZERO, 0);
        }
    }

    @Transactional(readOnly = true)
    public Map<UUID, Snapshot> snapshotsForGym(UUID gymId, LocalDate today) {
        List<Membership> live = membershipRepository.findLiveByGym(gymId);
        Map<UUID, MembershipBalanceView> balances = membershipRepository.findBalanceRows(gymId).stream()
                .collect(Collectors.toMap(MembershipBalanceView::getMembershipId, view -> view));
        Map<UUID, List<Membership>> byMember = live.stream()
                .collect(Collectors.groupingBy(membership -> membership.getMember().getId()));

        Map<UUID, Snapshot> snapshots = new HashMap<>();
        byMember.forEach((memberId, memberships) -> snapshots.put(memberId, build(memberships, balances, today)));
        return snapshots;
    }

    @Transactional(readOnly = true)
    public Snapshot snapshotForMember(UUID gymId, UUID memberId, LocalDate today) {
        List<Membership> memberships = membershipRepository
                .findByGymIdAndMemberIdAndCancelledAtIsNullOrderByStartDateDesc(gymId, memberId);
        Map<UUID, MembershipBalanceView> balances = membershipRepository.findBalanceRowsForMember(gymId, memberId)
                .stream()
                .collect(Collectors.toMap(MembershipBalanceView::getMembershipId, view -> view));
        return build(memberships, balances, today);
    }

    public MemberStatus status(Member member, Snapshot snapshot, LocalDate today) {
        if (member.isArchived()) {
            return MemberStatus.ARCHIVED;
        }
        if (snapshot.current() != null) {
            long days = ChronoUnit.DAYS.between(today, snapshot.current().getEndDate());
            return days <= EXPIRING_SOON_DAYS
                    ? MemberStatus.EXPIRING_SOON
                    : MemberStatus.ACTIVE;
        }
        if (snapshot.next() != null) {
            return MemberStatus.UPCOMING;
        }
        if (snapshot.latest() != null) {
            return MemberStatus.EXPIRED;
        }
        return MemberStatus.NO_PLAN;
    }

    public MembershipDtos.PeriodStatus periodStatus(Membership membership, LocalDate today) {
        if (membership.isCancelled()) {
            return MembershipDtos.PeriodStatus.CANCELLED;
        }
        if (membership.covers(today)) {
            long days = ChronoUnit.DAYS.between(today, membership.getEndDate());
            return days <= EXPIRING_SOON_DAYS
                    ? MembershipDtos.PeriodStatus.EXPIRING_SOON
                    : MembershipDtos.PeriodStatus.ACTIVE;
        }
        if (membership.getStartDate().isAfter(today)) {
            return MembershipDtos.PeriodStatus.UPCOMING;
        }
        return MembershipDtos.PeriodStatus.EXPIRED;
    }

    public long daysRemaining(Membership membership, LocalDate today) {
        return ChronoUnit.DAYS.between(today, membership.getEndDate());
    }

    private Snapshot build(List<Membership> memberships, Map<UUID, MembershipBalanceView> balances, LocalDate today) {
        if (memberships.isEmpty()) {
            return Snapshot.empty();
        }
        List<Membership> sortedByEnd = memberships.stream()
                .sorted(Comparator.comparing(Membership::getEndDate).reversed())
                .toList();
        Membership latest = sortedByEnd.get(0);
        Optional<Membership> current = memberships.stream()
                .filter(membership -> membership.covers(today))
                .max(Comparator.comparing(Membership::getEndDate));
        Optional<Membership> next = memberships.stream()
                .filter(membership -> membership.getStartDate().isAfter(today))
                .min(Comparator.comparing(Membership::getStartDate));

        BigDecimal billed = MoneyUtils.ZERO;
        BigDecimal paid = MoneyUtils.ZERO;
        BigDecimal outstanding = MoneyUtils.ZERO;
        for (Membership membership : memberships) {
            MembershipBalanceView view = balances.get(membership.getId());
            BigDecimal fee = membership.getTotalFee() == null ? MoneyUtils.ZERO : membership.getTotalFee();
            BigDecimal settled = view == null ? MoneyUtils.ZERO : view.getPaidAmount();
            billed = billed.add(fee);
            paid = paid.add(settled);
            BigDecimal remaining = fee.subtract(settled);
            if (remaining.signum() > 0) {
                outstanding = outstanding.add(remaining);
            }
        }
        return new Snapshot(
                current.orElse(null),
                latest,
                next.orElse(null),
                MoneyUtils.moneyOrZero(billed),
                MoneyUtils.moneyOrZero(paid),
                MoneyUtils.moneyOrZero(outstanding),
                memberships.size());
    }
}
