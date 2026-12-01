package com.gymflow.backend.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public final class MembershipDtos {

    private MembershipDtos() {
    }

    public enum PeriodStatus {
        ACTIVE,
        EXPIRING_SOON,
        UPCOMING,
        EXPIRED,
        CANCELLED
    }

    public record ActivateMembershipRequest(
            @NotNull(message = "Plan is required")
            UUID planId,

            /** Optional; defaults to today. Membership end is start + calendar months - 1 day. */
            LocalDate startDate,

            /** Optional override of the plan price (for discounts or negotiated fees). */
            @DecimalMin(value = "0.00", message = "Fee cannot be negative")
            @Digits(integer = 10, fraction = 2, message = "Fee must have at most 2 decimal places")
            BigDecimal totalFee,

            @Size(max = 1000, message = "Notes must be 1000 characters or fewer")
            String notes
    ) {
    }

    public record RenewMembershipRequest(
            @NotNull(message = "Plan is required")
            UUID planId,

            @DecimalMin(value = "0.00", message = "Fee cannot be negative")
            @Digits(integer = 10, fraction = 2, message = "Fee must have at most 2 decimal places")
            BigDecimal totalFee,

            @Size(max = 1000, message = "Notes must be 1000 characters or fewer")
            String notes
    ) {
    }

    public record CancelMembershipRequest(
            @NotBlank(message = "A cancellation reason is required")
            @Size(max = 500, message = "Reason must be 500 characters or fewer")
            String reason
    ) {
    }

    public record MembershipResponse(
            UUID id,
            UUID memberId,
            UUID planId,
            String planName,
            int durationMonths,
            LocalDate startDate,
            LocalDate endDate,
            BigDecimal totalFee,
            BigDecimal paidAmount,
            BigDecimal outstandingBalance,
            PeriodStatus status,
            long daysRemaining,
            boolean cancelled,
            Instant cancelledAt,
            String cancelledReason,
            Instant createdAt
    ) {
    }

    public record RenewalQuoteResponse(
            UUID memberId,
            UUID planId,
            String planName,
            int durationMonths,
            BigDecimal fee,
            LocalDate startDate,
            LocalDate endDate,
            BigDecimal currentOutstanding,
            BigDecimal totalPayableAfterRenewal
    ) {
    }
}
