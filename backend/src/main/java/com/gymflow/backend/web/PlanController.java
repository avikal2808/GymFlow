package com.gymflow.backend.web;

import com.gymflow.backend.service.PlanService;
import com.gymflow.backend.web.dto.PlanDtos;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/plans")
public class PlanController {

    private final PlanService planService;

    public PlanController(PlanService planService) {
        this.planService = planService;
    }

    @GetMapping
    public List<PlanDtos.PlanResponse> list(
            @RequestParam(name = "includeArchived", defaultValue = "false") boolean includeArchived) {
        return planService.list(includeArchived);
    }

    @GetMapping("/{planId}")
    public PlanDtos.PlanResponse get(@PathVariable UUID planId) {
        return planService.get(planId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('OWNER')")
    public PlanDtos.PlanResponse create(@Valid @RequestBody PlanDtos.PlanRequest request) {
        return planService.create(request);
    }

    @PutMapping("/{planId}")
    @PreAuthorize("hasRole('OWNER')")
    public PlanDtos.PlanResponse update(@PathVariable UUID planId,
                                        @Valid @RequestBody PlanDtos.PlanRequest request) {
        return planService.update(planId, request);
    }

    /** Soft-archives the plan so historical memberships keep their reference. */
    @DeleteMapping("/{planId}")
    @PreAuthorize("hasRole('OWNER')")
    public PlanDtos.PlanResponse archive(@PathVariable UUID planId) {
        return planService.archive(planId);
    }

    @PostMapping("/{planId}/restore")
    @PreAuthorize("hasRole('OWNER')")
    public PlanDtos.PlanResponse restore(@PathVariable UUID planId) {
        return planService.restore(planId);
    }
}
