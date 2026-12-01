package com.gymflow.backend.service;

import com.gymflow.backend.common.MoneyUtils;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.MemberStatus;
import com.gymflow.backend.domain.Payment;
import com.gymflow.backend.repository.MemberRepository;
import com.gymflow.backend.repository.NotificationLogRepository;
import com.gymflow.backend.repository.PaymentRepository;
import com.gymflow.backend.security.SecurityUtils;
import com.gymflow.backend.web.dto.DashboardDtos;
import com.gymflow.backend.web.dto.NotificationDtos;
import com.gymflow.backend.web.dto.PaymentDtos;
import com.gymflow.backend.web.dto.WalletDtos;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class DashboardService {

    private final GymService gymService;
    private final MemberRepository memberRepository;
    private final PaymentRepository paymentRepository;
    private final NotificationLogRepository notificationLogRepository;
    private final MembershipInsightsService insightsService;
    private final WalletService walletService;
    private final Clock clock;
    private final ZoneId zoneId;

    public DashboardService(GymService gymService,
                            MemberRepository memberRepository,
                            PaymentRepository paymentRepository,
                            NotificationLogRepository notificationLogRepository,
                            MembershipInsightsService insightsService,
                            WalletService walletService,
                            Clock clock,
                            ZoneId zoneId) {
        this.gymService = gymService;
        this.memberRepository = memberRepository;
        this.paymentRepository = paymentRepository;
        this.notificationLogRepository = notificationLogRepository;
        this.insightsService = insightsService;
        this.walletService = walletService;
        this.clock = clock;
        this.zoneId = zoneId;
    }

    @Transactional(readOnly = true)
    public DashboardDtos.DashboardSummaryResponse summary() {
        Gym gym = gymService.currentGym();
        UUID gymId = gym.getId();
        LocalDate today = LocalDate.now(clock);
        List<Member> members = memberRepository.findByGymIdAndArchivedFalseOrderByNameAsc(gymId);
        Map<UUID, MembershipInsightsService.Snapshot> snapshots = insightsService.snapshotsForGym(gymId, today);

        long active = 0;
        long expiringSoon = 0;
        long expired = 0;
        long noPlan = 0;
        BigDecimal outstanding = MoneyUtils.ZERO;

        for (Member member : members) {
            MembershipInsightsService.Snapshot snapshot = snapshots.getOrDefault(member.getId(),
                    MembershipInsightsService.Snapshot.empty());
            MemberStatus status = insightsService.status(member, snapshot, today);
            switch (status) {
                case ACTIVE -> active++;
                case EXPIRING_SOON -> {
                    active++;
                    expiringSoon++;
                }
                case EXPIRED -> expired++;
                case NO_PLAN -> noPlan++;
                default -> {
                }
            }
            outstanding = outstanding.add(snapshot.outstanding());
        }

        Instant dayStart = today.atStartOfDay(zoneId).toInstant();
        Instant dayEnd = today.plusDays(1).atStartOfDay(zoneId).toInstant();
        BigDecimal todayCollections = MoneyUtils.moneyOrZero(
                paymentRepository.sumInPeriod(gymId, dayStart, dayEnd));

        List<Payment> recentPayments = paymentRepository.findTop10ByGymIdOrderByPaidAtDesc(gymId);
        List<DashboardDtos.RecentPayment> recent = recentPayments.stream()
                .map(payment -> new DashboardDtos.RecentPayment(
                        payment.getId(),
                        payment.getMember().getId(),
                        payment.getMember().getName(),
                        payment.getMembership().getPlanName(),
                        payment.getAmount(),
                        payment.getMethod(),
                        payment.getPaidAt()))
                .toList();

        List<NotificationDtos.NotificationResponse> notifications = notificationLogRepository
                .findTop10ByGymIdOrderByCreatedAtDesc(gymId)
                .stream()
                .map(NotificationDtos.NotificationResponse::from)
                .toList();

        WalletDtos.WalletResponse wallet = walletService.walletFor(gymId);
        long archivedCount = memberRepository.countByGymIdAndArchivedTrue(gymId);

        return new DashboardDtos.DashboardSummaryResponse(
                gymId,
                gym.getName(),
                members.size(),
                active,
                expiringSoon,
                expired,
                noPlan,
                archivedCount,
                MoneyUtils.moneyOrZero(todayCollections),
                MoneyUtils.moneyOrZero(outstanding),
                MoneyUtils.moneyOrZero(paymentRepository.sumByGym(gymId)),
                new DashboardDtos.LimitSummary(
                        gym.getTier().name(),
                        gym.getActiveMemberLimit(),
                        members.size(),
                        Math.max(0, gym.getActiveMemberLimit() - members.size()),
                        gymService.isWritable(gym)),
                new DashboardDtos.WalletSummary(wallet.balance(), wallet.lowBalance(), wallet.lowBalanceThreshold()),
                recent,
                notifications);
    }
}
