package com.gymflow.backend.web.dto;

import com.gymflow.backend.domain.GymTier;
import com.gymflow.backend.domain.NotificationStatus;
import com.gymflow.backend.domain.NotificationType;
import com.gymflow.backend.domain.SubscriptionStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public final class InternalDtos {

    private InternalDtos() {
    }

    public record CreateGymRequest(
            @NotBlank(message = "Gym name is required")
            @Size(max = 120)
            String gymName,

            @NotBlank(message = "Owner name is required")
            @Size(max = 120)
            String ownerName,

            @NotBlank(message = "Owner email is required")
            @Email(message = "Enter a valid email address")
            @Size(max = 160)
            String email,

            @NotBlank(message = "Password is required")
            @Size(min = 8, max = 100, message = "Password must be 8 to 100 characters")
            String password,

            @Size(max = 20)
            String phone,

            @Size(max = 80)
            String city,

            GymTier tier,

            @DecimalMin(value = "0.00")
            @Digits(integer = 10, fraction = 2)
            BigDecimal walletBalance
    ) {
    }

    public record CreateGymResponse(
            UUID gymId,
            UUID userId,
            String email,
            String tier,
            int memberLimit,
            String subscriptionStatus
    ) {
    }

    public record UpdateSubscriptionRequest(
            SubscriptionStatus status,
            GymTier tier,
            Instant graceEndsAt,

            @Size(max = 500, message = "The suspension reason must be at most 500 characters")
            String reason
    ) {
    }

    public record InternalGymResponse(
            UUID id,
            String name,
            String ownerName,
            String email,
            String tier,
            String subscriptionStatus,
            int memberLimit,
            Instant trialEndsAt,
            BigDecimal walletBalance
    ) {
    }

    public record RecordNotificationRequest(
            @NotNull(message = "gymId is required")
            UUID gymId,

            @NotNull(message = "memberId is required")
            UUID memberId,

            UUID membershipId,

            @NotNull(message = "type is required")
            NotificationType type,

            @Size(max = 100)
            String templateName,

            @Size(max = 100)
            String providerMessageId,

            @Size(max = 160)
            String idempotencyKey,

            @DecimalMin(value = "0.00")
            @Digits(integer = 10, fraction = 2)
            BigDecimal cost,

            Map<String, Object> variables
    ) {
    }

    public record RecordNotificationResponse(
            UUID id,
            NotificationStatus status,
            boolean duplicate,
            BigDecimal charged,
            BigDecimal walletBalance
    ) {
    }

    public record WebhookResult(boolean accepted, int processed, String message) {
    }
}
