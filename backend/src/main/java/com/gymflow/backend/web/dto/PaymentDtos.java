package com.gymflow.backend.web.dto;

import com.gymflow.backend.domain.Payment;
import com.gymflow.backend.domain.PaymentMethod;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class PaymentDtos {

    private PaymentDtos() {
    }

    public record CreatePaymentRequest(
            @NotNull(message = "Membership is required")
            UUID membershipId,

            @NotNull(message = "Amount is required")
            @DecimalMin(value = "0.01", message = "Amount must be greater than zero")
            @Digits(integer = 10, fraction = 2, message = "Amount must have at most 2 decimal places")
            BigDecimal amount,

            @NotNull(message = "Payment method is required")
            PaymentMethod method,

            @Size(max = 120, message = "Reference must be 120 characters or fewer")
            String reference,

            @Size(max = 500, message = "Notes must be 500 characters or fewer")
            String notes,

            /** Optional; defaults to now. Used for back-dated cash entries. */
            Instant paidAt
    ) {
    }

    public record PaymentResponse(
            UUID id,
            UUID memberId,
            String memberName,
            UUID membershipId,
            String planName,
            BigDecimal amount,
            PaymentMethod method,
            String reference,
            String notes,
            Instant paidAt,
            Instant createdAt
    ) {
        public static PaymentResponse from(Payment payment) {
            return new PaymentResponse(
                    payment.getId(),
                    payment.getMember().getId(),
                    payment.getMember().getName(),
                    payment.getMembership().getId(),
                    payment.getMembership().getPlanName(),
                    payment.getAmount(),
                    payment.getMethod(),
                    payment.getReference(),
                    payment.getNotes(),
                    payment.getPaidAt(),
                    payment.getCreatedAt());
        }
    }

    public record MemberBalanceResponse(
            UUID memberId,
            BigDecimal totalBilled,
            BigDecimal totalPaid,
            BigDecimal outstandingBalance,
            int membershipCount
    ) {
    }
}
