package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.common.MoneyUtils;
import com.gymflow.backend.common.PhoneNumbers;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.domain.MembershipPlan;
import com.gymflow.backend.repository.GymRepository;
import com.gymflow.backend.repository.MemberRepository;
import com.gymflow.backend.repository.MembershipPlanRepository;
import com.gymflow.backend.repository.MembershipRepository;
import com.gymflow.backend.web.dto.CsvDtos;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Imports a single CSV row in its own transaction. A bad row rolls back only
 * itself, which is what lets the rest of the file import successfully.
 */
@Service
public class CsvRowImporter {

    private final GymRepository gymRepository;
    private final MemberRepository memberRepository;
    private final MembershipPlanRepository planRepository;
    private final MembershipRepository membershipRepository;
    private final MembershipDateCalculator dateCalculator;
    private final GymService gymService;
    private final Clock clock;

    public CsvRowImporter(GymRepository gymRepository,
                          MemberRepository memberRepository,
                          MembershipPlanRepository planRepository,
                          MembershipRepository membershipRepository,
                          MembershipDateCalculator dateCalculator,
                          GymService gymService,
                          Clock clock) {
        this.gymRepository = gymRepository;
        this.memberRepository = memberRepository;
        this.planRepository = planRepository;
        this.membershipRepository = membershipRepository;
        this.dateCalculator = dateCalculator;
        this.gymService = gymService;
        this.clock = clock;
    }

    public record Outcome(CsvDtos.RowStatus status, String message) {
    }

    @Transactional
    public Outcome importRow(UUID gymId, UUID actorId, CsvImportRow row, LocalDate today) {
        Gym gym = gymRepository.findById(gymId)
                .orElseThrow(() -> ApiException.notFound("GYM_NOT_FOUND", "Gym account not found"));
        gymService.assertWritable(gym);

        String phone = MemberService.normalizePhone(row.phone());
        String phoneKey = PhoneNumbers.key(phone);
        boolean duplicate = memberRepository.findByGymIdAndArchivedFalseOrderByNameAsc(gymId).stream()
                .anyMatch(existing -> PhoneNumbers.key(existing.getPhone()).equals(phoneKey));
        if (duplicate) {
            return new Outcome(CsvDtos.RowStatus.DUPLICATE,
                    "An active member with this phone number already exists");
        }
        long used = memberRepository.countByGymIdAndArchivedFalse(gymId);
        if (used >= gym.getActiveMemberLimit()) {
            return new Outcome(CsvDtos.RowStatus.LIMIT_REACHED,
                    "Member limit of " + gym.getActiveMemberLimit() + " reached");
        }

        LocalDate joinDate = row.joinDate() == null ? today : row.joinDate();

        // Resolve and validate the plan before writing anything so a bad plan
        // reference cannot leave a member without the intended membership.
        MembershipPlan plan = null;
        if (row.planName() != null && !row.planName().isBlank()) {
            plan = planRepository.findActiveByName(gymId, row.planName().trim())
                    .orElseThrow(() -> ApiException.badRequest("PLAN_NOT_FOUND",
                            "Plan '" + row.planName().trim() + "' does not exist"));
        }

        Member member = new Member();
        member.setGym(gym);
        member.setName(row.name().trim());
        member.setPhone(phone);
        member.setEmail(row.email());
        member.setGender(row.gender());
        member.setDateOfBirth(row.dateOfBirth());
        member.setJoinDate(joinDate);
        member.setAddress(row.address());
        member.setNotes(row.notes());
        member.setWhatsappOptIn(row.whatsappOptIn() == null || row.whatsappOptIn());
        member.setCreatedBy(actorId);
        memberRepository.save(member);

        if (plan != null) {
            LocalDate startDate = row.planStart() == null ? joinDate : row.planStart();
            LocalDate endDate = dateCalculator.endDate(startDate, plan.getDurationMonths());
            BigDecimal fee = row.totalFee() == null ? plan.getPrice() : row.totalFee();

            Membership membership = new Membership();
            membership.setGym(gym);
            membership.setMember(member);
            membership.setPlan(plan);
            membership.setPlanName(plan.getName());
            membership.setDurationMonths(plan.getDurationMonths());
            membership.setStartDate(startDate);
            membership.setEndDate(endDate);
            membership.setTotalFee(MoneyUtils.moneyOrZero(fee));
            membership.setNotes("Imported from CSV");
            membership.setCreatedBy(actorId);
            membershipRepository.save(membership);
        }

        return new Outcome(CsvDtos.RowStatus.IMPORTED, "Member imported");
    }
}
