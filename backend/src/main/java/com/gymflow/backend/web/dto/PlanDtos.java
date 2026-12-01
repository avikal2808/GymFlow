package com.gymflow.backend.web.dto;

import com.gymflow.backend.domain.MembershipPlan;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class PlanDtos {

    private PlanDtos() {
    }

    public record PlanRequest(
            @NotBlank(message = "Plan name is required")
            @Size(max = 80, message = "Plan name must be 80 characters or fewer")
            String name,

            @Min(value = 1, message = "Duration must be at least 1 month")
            @Max(value = 36, message = "Duration must be 36 months or fewer")
            int durationMonths,

            @NotNull(message = "Price is required")
            @DecimalMin(value = "0.00", message = "Price cannot be negative")
            @Digits(integer = 10, fraction = 2, message = "Price must have at most 2 decimal places")
            BigDecimal price,

            @Size(max = 500, message = "Description must be 500 characters or fewer")
            String description
    ) {
    }

    public record PlanResponse(
            UUID id,
            String name,
            int durationMonths,
            BigDecimal price,
            String description,
            boolean archived,
            Instant createdAt
    ) {
        public static PlanResponse from(MembershipPlan plan) {
            return new PlanResponse(
                    plan.getId(),
                    plan.getName(),
                    plan.getDurationMonths(),
                    plan.getPrice(),
                    plan.getDescription(),
                    plan.isArchived(),
                    plan.getCreatedAt());
        }
    }
}
