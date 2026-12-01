package com.gymflow.backend;

import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.MembershipPlan;
import com.gymflow.backend.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Covers the owner-confirmed payment sync, its idempotency, and RBAC on writes. */
class PaymentSyncIT extends IntegrationTestSupport {

    @Test
    void existingMemberIsRenewedUsingTheirLastPlan() throws Exception {
        Tenant tenant = createTenant("sync-existing");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Rahul Sharma", "9000000001");
        createMembership(tenant, member, plan, LocalDate.now().minusDays(40));

        mockMvc.perform(post("/api/members/payment-sync")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"name\":\"Rahul Sharma\",\"phone\":\"9000000001\",\"amount\":1500}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberCreated").value(false))
                .andExpect(jsonPath("$.planName").value("Monthly"))
                .andExpect(jsonPath("$.amountPaid").value(1500.00))
                .andExpect(jsonPath("$.outstandingBalance").value(0.00));
    }

    @Test
    void unknownMemberIsCreatedWithTheGivenPlan() throws Exception {
        Tenant tenant = createTenant("sync-new");
        MembershipPlan plan = createPlan(tenant, "Quarterly", 3, "4000.00");

        mockMvc.perform(post("/api/members/payment-sync")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"name\":\"Nikhil Rao\",\"phone\":\"9111111111\",\"amount\":4000,\"planId\":\""
                                + plan.getId() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberCreated").value(true))
                .andExpect(jsonPath("$.planName").value("Quarterly"))
                .andExpect(jsonPath("$.outstandingBalance").value(0.00));
    }

    @Test
    void phoneMatchWithDifferentNameIsRejected() throws Exception {
        Tenant tenant = createTenant("sync-dup");
        createMember(tenant, "Amit Patel", "9000000003");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");

        mockMvc.perform(post("/api/members/payment-sync")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"name\":\"Amit Patell\",\"phone\":\"9000000003\",\"amount\":1500,\"planId\":\""
                                + plan.getId() + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_PHONE"));
    }

    @Test
    void replayingTheSameIdempotencyKeyDoesNotRecordASecondPayment() throws Exception {
        Tenant tenant = createTenant("sync-idem");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        String body = "{\"name\":\"Idem Payer\",\"phone\":\"9222222222\",\"amount\":500,\"planId\":\""
                + plan.getId() + "\",\"idempotencyKey\":\"wamid.TEST.1\"}";

        MvcResult first = mockMvc.perform(post("/api/members/payment-sync")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();

        MvcResult second = mockMvc.perform(post("/api/members/payment-sync")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(jsonValue(second, "$.paymentId")).isEqualTo(jsonValue(first, "$.paymentId"));
        assertThat(jsonValue(second, "$.memberId")).isEqualTo(jsonValue(first, "$.memberId"));
        assertThat(paymentRepository.findByGymIdAndMemberIdOrderByPaidAtDesc(
                tenant.gym().getId(), UUID.fromString(jsonValue(first, "$.memberId")))).hasSize(1);
    }

    @Test
    void staffCannotArchiveMembersButOwnerCan() throws Exception {
        Tenant tenant = createTenant("rbac");
        Member member = createMember(tenant, "Staff Target", uniquePhone());
        String staffToken = createStaffToken(tenant);

        mockMvc.perform(post("/api/members/" + member.getId() + "/archive")
                        .header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(post("/api/members/" + member.getId() + "/archive")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk());
    }

    @Test
    void staffCanStillRecordAPayment() throws Exception {
        Tenant tenant = createTenant("rbac-payment");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Front Desk", uniquePhone());
        createMembership(tenant, member, plan, LocalDate.now().minusDays(40));
        String staffToken = createStaffToken(tenant);

        mockMvc.perform(post("/api/members/payment-sync")
                        .header("Authorization", "Bearer " + staffToken)
                        .contentType(json())
                        .content("{\"name\":\"Front Desk\",\"phone\":\"" + member.getPhone()
                                + "\",\"amount\":1500}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberCreated").value(false));
    }

    private String createStaffToken(Tenant tenant) {
        AppUser staff = new AppUser();
        staff.setGym(tenant.gym());
        staff.setName("Staff");
        staff.setEmail(uniqueEmail("staff"));
        staff.setPasswordHash(passwordEncoder.encode(DEFAULT_PASSWORD));
        staff.setRole(Role.STAFF);
        staff.setActive(true);
        userRepository.save(staff);
        return jwtService.issueAccessToken(staff).value();
    }
}
