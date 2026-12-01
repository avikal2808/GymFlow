package com.gymflow.backend.service;

import com.gymflow.backend.common.MoneyUtils;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.web.dto.MembershipDtos;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

@Component
public class MembershipMapper {

    private final MembershipInsightsService insightsService;

    public MembershipMapper(MembershipInsightsService insightsService) {
        this.insightsService = insightsService;
    }

    public MembershipDtos.MembershipResponse toResponse(Membership membership, BigDecimal paidAmount,
                                                        LocalDate today) {
        BigDecimal fee = MoneyUtils.moneyOrZero(membership.getTotalFee());
        BigDecimal paid = MoneyUtils.moneyOrZero(paidAmount);
        BigDecimal outstanding = fee.subtract(paid);
        if (outstanding.signum() < 0) {
            outstanding = MoneyUtils.ZERO;
        }
        return new MembershipDtos.MembershipResponse(
                membership.getId(),
                membership.getMember().getId(),
                membership.getPlan() == null ? null : membership.getPlan().getId(),
                membership.getPlanName(),
                membership.getDurationMonths(),
                membership.getStartDate(),
                membership.getEndDate(),
                fee,
                paid,
                outstanding,
                insightsService.periodStatus(membership, today),
                ChronoUnit.DAYS.between(today, membership.getEndDate()),
                membership.isCancelled(),
                membership.getCancelledAt(),
                membership.getCancelledReason(),
                membership.getCreatedAt());
    }
}
