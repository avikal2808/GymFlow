package com.gymflow.backend.web.dto;

import com.gymflow.backend.domain.NotificationLog;
import com.gymflow.backend.domain.NotificationStatus;
import com.gymflow.backend.domain.NotificationType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class NotificationDtos {

    private NotificationDtos() {
    }

    public record NotificationResponse(
            UUID id,
            UUID memberId,
            UUID membershipId,
            NotificationType type,
            String templateName,
            NotificationStatus status,
            String providerMessageId,
            String errorMessage,
            BigDecimal cost,
            Instant sentAt,
            Instant deliveredAt,
            Instant readAt,
            Instant createdAt
    ) {
        public static NotificationResponse from(NotificationLog log) {
            return new NotificationResponse(
                    log.getId(),
                    log.getMemberId(),
                    log.getMembershipId(),
                    log.getType(),
                    log.getTemplateName(),
                    log.getStatus(),
                    log.getProviderMessageId(),
                    log.getErrorMessage(),
                    log.getCost(),
                    log.getSentAt(),
                    log.getDeliveredAt(),
                    log.getReadAt(),
                    log.getCreatedAt());
        }
    }

    public record EligibleReminder(
            UUID gymId,
            UUID memberId,
            String memberName,
            String phone,
            UUID membershipId,
            String planName,
            LocalDate startDate,
            LocalDate endDate,
            long daysUntilExpiry,
            BigDecimal outstandingBalance,
            NotificationType type,
            String idempotencyKey,
            List<String> templateParameters
    ) {
    }

    /**
     * One page of the cross-gym reminder batch.
     *
     * <p>{@code nextCursor} is an opaque token to pass back unchanged as the
     * {@code cursor} query parameter to fetch the following page; it is
     * {@code null} when {@code hasNext} is {@code false}. The read is a live,
     * paged scan and not a snapshot, so callers must not assume that two pages
     * were taken from one consistent point in time.</p>
     */
    public record EligibleReminderPage(
            NotificationType type,
            LocalDate asOfDate,
            List<EligibleReminder> items,
            int count,
            String nextCursor,
            boolean hasNext
    ) {
    }
}
