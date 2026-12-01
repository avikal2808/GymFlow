package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.common.MoneyUtils;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.MembershipPlan;
import com.gymflow.backend.repository.MembershipPlanRepository;
import com.gymflow.backend.web.dto.PlanDtos;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class PlanService {

    private final MembershipPlanRepository planRepository;
    private final GymService gymService;

    public PlanService(MembershipPlanRepository planRepository, GymService gymService) {
        this.planRepository = planRepository;
        this.gymService = gymService;
    }

    @Transactional(readOnly = true)
    public List<PlanDtos.PlanResponse> list(boolean includeArchived) {
        UUID gymId = requireGymId();
        List<MembershipPlan> plans = includeArchived
                ? planRepository.findByGymIdOrderByDurationMonthsAsc(gymId)
                : planRepository.findByGymIdAndArchivedFalseOrderByDurationMonthsAsc(gymId);
        return plans.stream().map(PlanDtos.PlanResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public PlanDtos.PlanResponse get(UUID planId) {
        return PlanDtos.PlanResponse.from(requirePlan(requireGymId(), planId));
    }

    @Transactional
    public PlanDtos.PlanResponse create(PlanDtos.PlanRequest request) {
        Gym gym = gymService.requireCurrentWritableGym();
        String name = request.name().trim();
        if (planRepository.existsActiveName(gym.getId(), name)) {
            throw ApiException.conflict("PLAN_NAME_TAKEN", "An active plan with this name already exists");
        }
        MembershipPlan plan = new MembershipPlan();
        plan.setGym(gym);
        plan.setName(name);
        plan.setDurationMonths(request.durationMonths());
        plan.setPrice(MoneyUtils.money(request.price()));
        plan.setDescription(trimToNull(request.description()));
        planRepository.save(plan);
        return PlanDtos.PlanResponse.from(plan);
    }

    @Transactional
    public PlanDtos.PlanResponse update(UUID planId, PlanDtos.PlanRequest request) {
        Gym gym = gymService.requireCurrentWritableGym();
        MembershipPlan plan = requirePlan(gym.getId(), planId);
        String name = request.name().trim();
        Optional<MembershipPlan> sameName = planRepository.findActiveByName(gym.getId(), name);
        if (sameName.isPresent() && !sameName.get().getId().equals(plan.getId())) {
            throw ApiException.conflict("PLAN_NAME_TAKEN", "An active plan with this name already exists");
        }
        plan.setName(name);
        plan.setDurationMonths(request.durationMonths());
        plan.setPrice(MoneyUtils.money(request.price()));
        plan.setDescription(trimToNull(request.description()));
        planRepository.save(plan);
        return PlanDtos.PlanResponse.from(plan);
    }

    /**
     * Plans are archived rather than deleted so membership history keeps a valid
     * plan reference and the plan name snapshot stays meaningful.
     */
    @Transactional
    public PlanDtos.PlanResponse archive(UUID planId) {
        Gym gym = gymService.requireCurrentWritableGym();
        MembershipPlan plan = requirePlan(gym.getId(), planId);
        plan.setArchived(true);
        planRepository.save(plan);
        return PlanDtos.PlanResponse.from(plan);
    }

    @Transactional
    public PlanDtos.PlanResponse restore(UUID planId) {
        Gym gym = gymService.requireCurrentWritableGym();
        MembershipPlan plan = requirePlan(gym.getId(), planId);
        Optional<MembershipPlan> sameName = planRepository.findActiveByName(gym.getId(), plan.getName());
        if (sameName.isPresent() && !sameName.get().getId().equals(plan.getId())) {
            throw ApiException.conflict("PLAN_NAME_TAKEN",
                    "Another active plan already uses this name. Rename it before restoring.");
        }
        plan.setArchived(false);
        planRepository.save(plan);
        return PlanDtos.PlanResponse.from(plan);
    }

    @Transactional(readOnly = true)
    public MembershipPlan requirePlan(UUID gymId, UUID planId) {
        return planRepository.findInGym(planId, gymId)
                .orElseThrow(() -> ApiException.notFound("PLAN_NOT_FOUND", "Membership plan not found"));
    }

    private UUID requireGymId() {
        return com.gymflow.backend.security.SecurityUtils.requireGymId();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
