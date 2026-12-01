package com.gymflow.backend.web;

import com.gymflow.backend.common.PageResponse;
import com.gymflow.backend.domain.NotificationStatus;
import com.gymflow.backend.domain.NotificationType;
import com.gymflow.backend.service.NotificationService;
import com.gymflow.backend.web.dto.NotificationDtos;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public PageResponse<NotificationDtos.NotificationResponse> list(
            @RequestParam(name = "page", defaultValue = "0") Integer page,
            @RequestParam(name = "size", defaultValue = "20") Integer size,
            @RequestParam(name = "memberId", required = false) UUID memberId,
            @RequestParam(name = "type", required = false) NotificationType type,
            @RequestParam(name = "status", required = false) NotificationStatus status) {
        return notificationService.list(page, size, memberId, type, status);
    }
}
