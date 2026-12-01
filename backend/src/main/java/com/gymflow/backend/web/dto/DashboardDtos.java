package com.gymflow.backend.web.dto;

import com.gymflow.backend.domain.PaymentMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class DashboardDtos {

    private DashboardDtos() {
    }

    public record RecentPayment(
            UUID id,
            UUID memberId,
            String memberName,
            String planName,
            BigDecimal amount,
            PaymentMethod method,
            Instant paidAt
    ) {
    }

    public record WalletSummary(BigDecimal balance, boolean lowBalance, BigDecimal lowBalanceThreshold) {
    }

    public record LimitSummary(String tier, int limit, long used, long remaining, boolean writesAllowed) {
    }

    public record DashboardSummaryResponse(
            UUID gymId,
            String gymName,
            long totalMembers,
            long activeMembers,
            long expiringSoonMembers,
            long expiredMembers,
            long noPlanMembers,
            long archivedMembers,
            BigDecimal todayCollections,
            BigDecimal totalOutstanding,
            BigDecimal totalCollected,
            LimitSummary membershipLimit,
            WalletSummary wallet,
            List<RecentPayment> recentPayments,
            List<NotificationDtos.NotificationResponse> recentNotifications
    ) {
    }
}
