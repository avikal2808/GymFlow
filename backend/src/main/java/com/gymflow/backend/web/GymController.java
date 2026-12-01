package com.gymflow.backend.web;

import com.gymflow.backend.service.GymService;
import com.gymflow.backend.web.dto.GymDtos;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/gym")
public class GymController {

    private final GymService gymService;

    public GymController(GymService gymService) {
        this.gymService = gymService;
    }

    @GetMapping
    public GymDtos.GymResponse profile() {
        return gymService.profile();
    }

    @PutMapping
    @PreAuthorize("hasRole('OWNER')")
    public GymDtos.GymResponse update(@Valid @RequestBody GymDtos.UpdateGymRequest request) {
        return gymService.updateProfile(request);
    }

    @GetMapping("/usage")
    public GymDtos.GymUsageResponse usage() {
        return gymService.usage();
    }
}
