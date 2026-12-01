package com.gymflow.backend.web.dto;

import com.gymflow.backend.domain.WalletTransaction;
import com.gymflow.backend.domain.WalletTransactionType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class WalletDtos {

    private WalletDtos() {
    }

    public record WalletTransactionResponse(
            UUID id,
            WalletTransactionType type,
            BigDecimal amount,
            BigDecimal balanceAfter,
            String description,
            String reference,
            Instant createdAt
    ) {
        public static WalletTransactionResponse from(WalletTransaction transaction) {
            return new WalletTransactionResponse(
                    transaction.getId(),
                    transaction.getType(),
                    transaction.getAmount(),
                    transaction.getBalanceAfter(),
                    transaction.getDescription(),
                    transaction.getReference(),
                    transaction.getCreatedAt());
        }
    }

    public record WalletResponse(
            UUID gymId,
            BigDecimal balance,
            BigDecimal lowBalanceThreshold,
            boolean lowBalance,
            List<WalletTransactionResponse> recentTransactions
    ) {
    }

    public record TopUpRequest(
            @NotNull(message = "Amount is required")
            @DecimalMin(value = "1.00", message = "Top-up amount must be at least 1.00")
            @Digits(integer = 10, fraction = 2, message = "Amount must have at most 2 decimal places")
            BigDecimal amount,

            @Size(max = 255, message = "Description must be 255 characters or fewer")
            String description,

            @Size(max = 120, message = "Reference must be 120 characters or fewer")
            String reference
    ) {
    }
}
