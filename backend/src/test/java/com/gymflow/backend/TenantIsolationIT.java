package com.gymflow.backend;

import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.domain.MembershipPlan;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TenantIsolationIT extends IntegrationTestSupport {

    @Test
    void tenantCannotReadAnotherTenantsMemberOrDashboard() throws Exception {
        Tenant alpha = createTenant("tenant-alpha");
        Tenant beta = createTenant("tenant-beta");
        MembershipPlan plan = createPlan(alpha, "Monthly", 1, "1500.00");
        Member member = createMember(alpha, "Alpha Member", uniquePhone());
        Membership membership = createMembership(alpha, member, plan, LocalDate.now().minusDays(5));

        MvcResult created = mockMvc.perform(post("/api/members")
                        .header("Authorization", alpha.bearer())
                        .contentType(json())
                        .content("{\"name\":\"Second Alpha\",\"phone\":\"" + uniquePhone() + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String secondMemberId = jsonValue(created, "$.id");

        mockMvc.perform(get("/api/members").header("Authorization", beta.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/members/" + secondMemberId).header("Authorization", beta.bearer()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MEMBER_NOT_FOUND"));

        mockMvc.perform(get("/api/members/" + member.getId()).header("Authorization", beta.bearer()))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/members/" + member.getId() + "/payments")
                        .header("Authorization", beta.bearer())
                        .contentType(json())
                        .content("{\"membershipId\":\"" + membership.getId() + "\",\"amount\":100,\"method\":\"CASH\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/dashboard/summary").header("Authorization", beta.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMembers").value(0))
                .andExpect(jsonPath("$.todayCollections").value(0));

        mockMvc.perform(get("/api/dashboard/summary").header("Authorization", alpha.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMembers").value(2));
    }

    @Test
    void clientSuppliedGymIdIsIgnored() throws Exception {
        Tenant alpha = createTenant("tenant-spoof-alpha");
        Tenant beta = createTenant("tenant-spoof-beta");

        MvcResult created = mockMvc.perform(post("/api/members")
                        .header("Authorization", alpha.bearer())
                        .contentType(json())
                        .content("{\"name\":\"Spoof Attempt\",\"phone\":\"" + uniquePhone()
                                + "\",\"gymId\":\"" + beta.gym().getId() + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();

        String memberId = jsonValue(created, "$.id");
        Member stored = memberRepository.findById(java.util.UUID.fromString(memberId)).orElseThrow();
        assertThat(stored.getGym().getId()).isEqualTo(alpha.gym().getId());
        assertThat(stored.getGym().getId()).isNotEqualTo(beta.gym().getId());
    }

    @Test
    void betaCannotRenewAlphaMembership() throws Exception {
        Tenant alpha = createTenant("tenant-renew-alpha");
        Tenant beta = createTenant("tenant-renew-beta");
        MembershipPlan plan = createPlan(alpha, "Monthly", 1, "1500.00");
        Member member = createMember(alpha, "Alpha Renew", uniquePhone());
        createMembership(alpha, member, plan, LocalDate.now().minusDays(5));

        mockMvc.perform(post("/api/members/" + member.getId() + "/memberships/renew")
                        .header("Authorization", beta.bearer())
                        .contentType(json())
                        .content("{\"planId\":\"" + plan.getId() + "\"}"))
                .andExpect(status().isNotFound());
    }
}
