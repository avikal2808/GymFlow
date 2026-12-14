package com.gymflow.backend.web;

import com.gymflow.backend.common.PageResponse;
import com.gymflow.backend.domain.NotificationStatus;
import com.gymflow.backend.domain.NotificationType;
import com.gymflow.backend.service.MemberPaymentSyncService;
import com.gymflow.backend.service.GymService;
import com.gymflow.backend.service.NotificationService;
import com.gymflow.backend.service.WalletService;
import com.gymflow.backend.web.dto.InternalDtos;
import com.gymflow.backend.web.dto.MemberDtos;
import com.gymflow.backend.web.dto.NotificationDtos;
import com.gymflow.backend.web.dto.WalletDtos;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Service-to-service API used by n8n and back-office tooling. Every endpoint is
 * protected by the internal API-key chain, which is safe because the caller is a
 * trusted platform component rather than an end user. Most endpoints require an
 * explicit gymId; the reminder batch endpoint instead discovers gyms itself so
 * the n8n workflow never hardcodes gym ids.
 */
@RestController
@RequestMapping("/api/internal")
public class InternalController {

    private final GymService gymService;
    private final NotificationService notificationService;
    private final WalletService walletService;
    private final MemberPaymentSyncService memberPaymentSyncService;

    public InternalController(GymService gymService, NotificationService notificationService,
                              WalletService walletService, MemberPaymentSyncService memberPaymentSyncService) {
        this.gymService = gymService;
        this.notificationService = notificationService;
        this.walletService = walletService;
        this.memberPaymentSyncService = memberPaymentSyncService;
    }

    @PostMapping("/gyms")
    @ResponseStatus(HttpStatus.CREATED)
    public InternalDtos.CreateGymResponse createGym(@Valid @RequestBody InternalDtos.CreateGymRequest request) {
        return gymService.createGym(request);
    }

    @GetMapping("/gyms/{gymId}")
    public InternalDtos.InternalGymResponse gym(@PathVariable UUID gymId) {
        return gymService.internalGym(gymId);
    }

    @PatchMapping("/gyms/{gymId}/subscription")
    public InternalDtos.InternalGymResponse updateSubscription(
            @PathVariable UUID gymId,
            @Valid @RequestBody InternalDtos.UpdateSubscriptionRequest request) {
        return gymService.updateSubscription(gymId, request);
    }

    @GetMapping("/gyms/{gymId}/wallet")
    public WalletDtos.WalletResponse wallet(@PathVariable UUID gymId) {
        return walletService.walletFor(gymId);
    }

    /**
     * Records an owner-confirmed payment relayed by n8n. The member is matched
     * inside the gym by phone and name; a new member is created when there is no
     * match.
     */
    @PostMapping("/gyms/{gymId}/members/payment-sync")
    public MemberDtos.PaymentSyncResponse memberPaymentSync(
            @PathVariable UUID gymId,
            @Valid @RequestBody MemberDtos.PaymentSyncRequest request) {
        return memberPaymentSyncService.sync(gymId, null, request);
    }

    @PostMapping("/gyms/{gymId}/wallet/top-ups")
    public WalletDtos.WalletResponse topUp(@PathVariable UUID gymId,
                                           @Valid @RequestBody WalletDtos.TopUpRequest request) {
        return walletService.topUp(gymId, request.amount(), request.description(), request.reference(), null);
    }

    @GetMapping("/reminders/eligible")
    public List<NotificationDtos.EligibleReminder> eligibleReminders(
            @RequestParam UUID gymId,
            @RequestParam(defaultValue = "EXPIRY_7D") NotificationType type,
            @RequestParam(defaultValue = "50") int limit) {
        return notificationService.eligible(gymId, type, limit);
    }

    /**
     * Cross-gym version of {@link #eligibleReminders} for the n8n automation:
     * discovers every gym whose owner enabled WhatsApp automation instead of
     * requiring a hardcoded {@code gymId}, and pages across gyms with
     * {@code cursor}.
     */
    @GetMapping("/reminders/eligible/batch")
    public NotificationDtos.EligibleReminderPage eligibleRemindersBatch(
            @RequestParam(defaultValue = "EXPIRY_7D") NotificationType type,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String cursor) {
        return notificationService.eligibleBatch(type, size, cursor);
    }

    @PostMapping("/notifications")
    public InternalDtos.RecordNotificationResponse recordNotification(
            @Valid @RequestBody InternalDtos.RecordNotificationRequest request) {
        return notificationService.record(request);
    }

    @GetMapping("/gyms/{gymId}/notifications")
    public PageResponse<NotificationDtos.NotificationResponse> notifications(
            @PathVariable UUID gymId,
            @RequestParam(name = "page", defaultValue = "0") Integer page,
            @RequestParam(name = "size", defaultValue = "20") Integer size,
            @RequestParam(name = "memberId", required = false) UUID memberId,
            @RequestParam(name = "type", required = false) NotificationType type,
            @RequestParam(name = "status", required = false) NotificationStatus status) {
        return notificationService.listForGym(gymId, page, size, memberId, type, status);
    }
}
