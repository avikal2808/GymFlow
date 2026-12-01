package com.gymflow.backend.web.dto;

import com.gymflow.backend.domain.Gender;
import com.gymflow.backend.domain.MemberStatus;
import com.gymflow.backend.domain.PaymentMethod;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class MemberDtos {

    private MemberDtos() {
    }

    public record CreateMemberRequest(
            @NotBlank(message = "Member name is required")
            @Size(max = 120, message = "Member name must be 120 characters or fewer")
            String name,

            @NotBlank(message = "Phone number is required")
            @Size(max = 20, message = "Phone number must be 20 characters or fewer")
            String phone,

            @Email(message = "Enter a valid email address")
            @Size(max = 160, message = "Email must be 160 characters or fewer")
            String email,

            Gender gender,

            @Past(message = "Date of birth must be in the past")
            LocalDate dateOfBirth,

            LocalDate joinDate,

            @Size(max = 500, message = "Address must be 500 characters or fewer")
            String address,

            @Size(max = 1000, message = "Notes must be 1000 characters or fewer")
            String notes,

            Boolean whatsappOptIn
    ) {
    }

    public record UpdateMemberRequest(
            @NotBlank(message = "Member name is required")
            @Size(max = 120, message = "Member name must be 120 characters or fewer")
            String name,

            @NotBlank(message = "Phone number is required")
            @Size(max = 20, message = "Phone number must be 20 characters or fewer")
            String phone,

            @Email(message = "Enter a valid email address")
            @Size(max = 160, message = "Email must be 160 characters or fewer")
            String email,

            Gender gender,

            @Past(message = "Date of birth must be in the past")
            LocalDate dateOfBirth,

            LocalDate joinDate,

            @Size(max = 500, message = "Address must be 500 characters or fewer")
            String address,

            @Size(max = 1000, message = "Notes must be 1000 characters or fewer")
            String notes,

            Boolean whatsappOptIn
    ) {
    }

    public record MemberResponse(
            UUID id,
            String name,
            String phone,
            String email,
            Gender gender,
            LocalDate dateOfBirth,
            LocalDate joinDate,
            String address,
            String notes,
            boolean whatsappOptIn,
            boolean archived,
            Instant archivedAt,
            MemberStatus status,
            String currentPlanName,
            LocalDate membershipStart,
            LocalDate membershipEnd,
            Long daysUntilExpiry,
            BigDecimal totalBilled,
            BigDecimal totalPaid,
            BigDecimal outstandingBalance,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record MemberProfileResponse(
            MemberResponse member,
            List<MembershipDtos.MembershipResponse> memberships,
            List<PaymentDtos.PaymentResponse> payments,
            List<NotificationDtos.NotificationResponse> notifications,
            PaymentDtos.MemberBalanceResponse balance
    ) {
    }

    /**
     * Payload sent by the owner (or by n8n on the owner's behalf) to confirm a
     * member payment. The member is matched inside the gym by phone and name; if
     * no match exists a new member is created.
     */
    public record PaymentSyncRequest(
            @NotBlank(message = "Member name is required")
            @Size(max = 120, message = "Member name must be 120 characters or fewer")
            String name,

            @NotBlank(message = "Phone number is required")
            @Size(max = 20, message = "Phone number must be 20 characters or fewer")
            String phone,

            @NotNull(message = "Amount is required")
            @DecimalMin(value = "0.01", message = "Amount must be greater than zero")
            @Digits(integer = 10, fraction = 2, message = "Amount must have at most 2 decimal places")
            BigDecimal amount,

            /** Optional; defaults to CASH when omitted. */
            PaymentMethod method,

            /** Optional; when omitted the member's most recent plan is reused. */
            UUID planId,

            /** Optional; defaults to now. Used for back-dated entries. */
            Instant paidAt,

            @Size(max = 500, message = "Notes must be 500 characters or fewer")
            String notes,

            /**
             * Optional but strongly recommended for the automation path. A stable,
             * caller-generated key (for example the WhatsApp message id) that makes
             * a retried call idempotent: a replay returns the original result
             * instead of recording a second payment.
             */
            @Size(max = 160, message = "Idempotency key must be 160 characters or fewer")
            String idempotencyKey
    ) {
    }

    public record PaymentSyncResponse(
            boolean memberCreated,
            UUID memberId,
            String memberName,
            String phone,
            UUID membershipId,
            String planName,
            LocalDate membershipStart,
            LocalDate membershipEnd,
            BigDecimal totalFee,
            UUID paymentId,
            BigDecimal amountPaid,
            BigDecimal outstandingBalance
    ) {
    }
}
