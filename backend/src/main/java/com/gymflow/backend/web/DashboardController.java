package com.gymflow.backend.web;

import com.gymflow.backend.service.DashboardService;
import com.gymflow.backend.web.dto.DashboardDtos;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/summary")
    public DashboardDtos.DashboardSummaryResponse summary() {
        return dashboardService.summary();
    }
}
