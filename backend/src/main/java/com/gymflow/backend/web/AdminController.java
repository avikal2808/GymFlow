package com.gymflow.backend.web;

import com.gymflow.backend.common.PageResponse;
import com.gymflow.backend.domain.GymTier;
import com.gymflow.backend.domain.NotificationStatus;
import com.gymflow.backend.domain.SubscriptionStatus;
import com.gymflow.backend.service.AdminAccountService;
import com.gymflow.backend.service.AdminAuditQueryService;
import com.gymflow.backend.service.AdminGymService;
import com.gymflow.backend.service.AdminNotificationQueryService;
import com.gymflow.backend.web.dto.AdminDtos;
import com.gymflow.backend.web.dto.NotificationDtos;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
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

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Super Admin API ({@code /api/admin/**}).
 *
 * <p>Every endpoint here runs behind the dedicated {@code @Order(2)} security
 * chain: a valid {@code SUPER_ADMIN} access token, an active account, the correct
 * token generation ({@code AdminAccessGuard}) and {@code ROLE_SUPER_ADMIN}. The
 * controller itself performs no authorization and reads no tenant context — the
 * target gym is always the explicit path variable, never
 * {@code SecurityUtils.requireGymId()}.</p>
 *
 * <p>Subscription and tier mutations delegate to the authoritative lifecycle /
 * audit services; this controller only translates HTTP to service calls.</p>
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AdminGymService gymService;
    private final AdminAuditQueryService auditQueryService;
    private final AdminNotificationQueryService notificationQueryService;
    private final AdminAccountService accountService;

    public AdminController(AdminGymService gymService,
                           AdminAuditQueryService auditQueryService,
                           AdminNotificationQueryService notificationQueryService,
                           AdminAccountService accountService) {
        this.gymService = gymService;
        this.auditQueryService = auditQueryService;
        this.notificationQueryService = notificationQueryService;
        this.accountService = accountService;
    }

    // ------------------------------------------------------------------ dashboard

    @GetMapping("/dashboard")
    public AdminDtos.AdminDashboardResponse dashboard() {
        return gymService.dashboard();
    }

    // ------------------------------------------------------------------- gym list

    @GetMapping("/gyms")
    public PageResponse<AdminDtos.AdminGymSummary> listGyms(
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size,
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "status", required = false) SubscriptionStatus status,
            @RequestParam(name = "tier", required = false) GymTier tier) {
        return gymService.listGyms(page, size, q, status, tier);
    }

    // ----------------------------------------------------------------- gym detail

    @GetMapping("/gyms/{gymId}")
    public AdminDtos.AdminGymDetail gym(@PathVariable UUID gymId) {
        return gymService.gymDetail(gymId);
    }

    // ------------------------------------------------------------- lifecycle verbs

    @PostMapping("/gyms/{gymId}/activate")
    public AdminDtos.AdminGymDetail activate(@PathVariable UUID gymId) {
        return gymService.activate(gymId);
    }

    @PostMapping("/gyms/{gymId}/suspend")
    public AdminDtos.AdminGymDetail suspend(@PathVariable UUID gymId,
                                            @Valid @RequestBody AdminDtos.SuspendGymRequest request) {
        return gymService.suspend(gymId, request.reason());
    }

    @PostMapping("/gyms/{gymId}/reactivate")
    public AdminDtos.AdminGymDetail reactivate(@PathVariable UUID gymId) {
        return gymService.reactivate(gymId);
    }

    @PatchMapping("/gyms/{gymId}/subscription")
    public AdminDtos.AdminGymDetail updateSubscription(@PathVariable UUID gymId,
                                                       @Valid @RequestBody AdminDtos.AdminUpdateSubscriptionRequest request) {
        return gymService.updateSubscription(gymId, request);
    }

    // ----------------------------------------------------------------- audit trail

    @GetMapping("/audit")
    public PageResponse<AdminDtos.AdminAuditEntry> audit(
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size,
            @RequestParam(name = "gymId", required = false) UUID gymId,
            @RequestParam(name = "action", required = false) String action,
            @RequestParam(name = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return auditQueryService.list(page, size, gymId, action, from, to);
    }

    // ------------------------------------------------------- notification monitoring

    @GetMapping("/notifications/failures")
    public PageResponse<AdminDtos.AdminNotificationEntry> notificationFailures(
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size,
            @RequestParam(name = "gymId", required = false) UUID gymId,
            @RequestParam(name = "since", required = false) Instant since) {
        return notificationQueryService.failures(page, size, gymId, since);
    }

    @GetMapping("/gyms/{gymId}/notifications")
    public PageResponse<NotificationDtos.NotificationResponse> gymNotifications(
            @PathVariable UUID gymId,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size,
            @RequestParam(name = "status", required = false) NotificationStatus status) {
        return notificationQueryService.gymNotifications(gymId, page, size, status);
    }

    // ------------------------------------------------------- admin account control

    @PostMapping("/admins/{userId}/deactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deactivateAdmin(@PathVariable UUID userId) {
        accountService.deactivate(userId);
    }
}
