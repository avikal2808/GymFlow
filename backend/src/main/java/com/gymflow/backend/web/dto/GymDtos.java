package com.gymflow.backend.web.dto;

import com.gymflow.backend.domain.Gym;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class GymDtos {

    private GymDtos() {
    }

    public record GymResponse(
            UUID id,
            String name,
            String ownerName,
            String phone,
            String email,
            String address,
            String city,
            String tier,
            int activeMemberLimit,
            String subscriptionStatus,
            Instant trialEndsAt,
            Instant graceEndsAt,
            String whatsappNumber,
            boolean whatsappConnected,
            Instant createdAt
    ) {
        public static GymResponse from(Gym gym) {
            return new GymResponse(
                    gym.getId(),
                    gym.getName(),
                    gym.getOwnerName(),
                    gym.getPhone(),
                    gym.getEmail(),
                    gym.getAddress(),
                    gym.getCity(),
                    gym.getTier().name(),
                    gym.getActiveMemberLimit(),
                    gym.getSubscriptionStatus().name(),
                    gym.getTrialEndsAt(),
                    gym.getGraceEndsAt(),
                    gym.getWhatsappNumber(),
                    gym.isWhatsappConnected(),
                    gym.getCreatedAt());
        }
    }

    public record UpdateGymRequest(
            @NotBlank(message = "Gym name is required")
            @Size(max = 120, message = "Gym name must be 120 characters or fewer")
            String name,

            @NotBlank(message = "Owner name is required")
            @Size(max = 120, message = "Owner name must be 120 characters or fewer")
            String ownerName,

            @Size(max = 20, message = "Phone must be 20 characters or fewer")
            String phone,

            @Email(message = "Enter a valid email address")
            @Size(max = 160, message = "Email must be 160 characters or fewer")
            String email,

            @Size(max = 500, message = "Address must be 500 characters or fewer")
            String address,

            @Size(max = 80, message = "City must be 80 characters or fewer")
            String city,

            @Size(max = 20, message = "WhatsApp number must be 20 characters or fewer")
            String whatsappNumber,

            Boolean whatsappConnected
    ) {
    }

    public record GymUsageResponse(
            UUID gymId,
            String tier,
            int memberLimit,
            long membersUsed,
            long remaining,
            String subscriptionStatus,
            Instant trialEndsAt,
            Instant graceEndsAt,
            boolean writesAllowed
    ) {
    }
}
