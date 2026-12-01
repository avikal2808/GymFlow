package com.gymflow.backend;

import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.domain.MembershipPlan;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MembershipEngineIT extends IntegrationTestSupport {

    @Test
    void calendarMonthEndDateIsClampedAtMonthEnd() throws Exception {
        Tenant tenant = createTenant("meng-month-end");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Month End", uniquePhone());

        LocalDate start = LocalDate.now().plusYears(1).withMonth(1).withDayOfMonth(31);
        LocalDate expectedEnd = dateCalculator.endDate(start, 1);

        MvcResult result = mockMvc.perform(post("/api/members/" + member.getId() + "/memberships")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"planId\":\"" + plan.getId() + "\",\"startDate\":\"" + start + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.startDate").value(start.toString()))
                .andExpect(jsonPath("$.endDate").value(expectedEnd.toString()))
                .andExpect(jsonPath("$.totalFee").value(1500.00))
                .andReturn();

        org.assertj.core.api.Assertions.assertThat(jsonValue(result, "$.status")).isNotBlank();
    }

    @Test
    void earlyRenewalStartsTheDayAfterCurrentExpiry() throws Exception {
        Tenant tenant = createTenant("meng-early");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Early Renewal", uniquePhone());
        Membership current = createMembership(tenant, member, plan, LocalDate.now().minusDays(10));
        LocalDate expectedStart = current.getEndDate().plusDays(1);
        LocalDate expectedEnd = dateCalculator.endDate(expectedStart, 1);

        mockMvc.perform(post("/api/members/" + member.getId() + "/memberships/renew")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"planId\":\"" + plan.getId() + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.startDate").value(expectedStart.toString()))
                .andExpect(jsonPath("$.endDate").value(expectedEnd.toString()));

        mockMvc.perform(get("/api/members/" + member.getId() + "/memberships")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/members/" + member.getId() + "/memberships/current")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(current.getId().toString()));
    }

    @Test
    void renewalAfterExpiryStartsToday() throws Exception {
        Tenant tenant = createTenant("meng-expired");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Expired Renewal", uniquePhone());
        createMembership(tenant, member, plan, LocalDate.now().minusDays(35));

        mockMvc.perform(post("/api/members/" + member.getId() + "/memberships/renew")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"planId\":\"" + plan.getId() + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.startDate").value(LocalDate.now().toString()));
    }

    @Test
    void overlappingMembershipIsRejected() throws Exception {
        Tenant tenant = createTenant("meng-overlap");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Overlap", uniquePhone());

        mockMvc.perform(post("/api/members/" + member.getId() + "/memberships")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"planId\":\"" + plan.getId() + "\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/members/" + member.getId() + "/memberships")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"planId\":\"" + plan.getId() + "\",\"startDate\":\""
                                + LocalDate.now().plusDays(10) + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MEMBERSHIP_OVERLAP"));
    }

    @Test
    void renewalQuoteExtendsExistingExpiryAndAddsOutstanding() throws Exception {
        Tenant tenant = createTenant("meng-quote");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Quote", uniquePhone());
        Membership current = createMembership(tenant, member, plan, LocalDate.now().minusDays(5));

        mockMvc.perform(get("/api/members/" + member.getId() + "/renewal-quote")
                        .param("planId", plan.getId().toString())
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startDate").value(current.getEndDate().plusDays(1).toString()))
                .andExpect(jsonPath("$.fee").value(1500.00))
                .andExpect(jsonPath("$.currentOutstanding").value(1500.00))
                .andExpect(jsonPath("$.totalPayableAfterRenewal").value(3000.00));
    }

    @Test
    void currentMembershipIsNotFoundWhenNoneExists() throws Exception {
        Tenant tenant = createTenant("meng-none");
        Member member = createMember(tenant, "No Plan", uniquePhone());

        mockMvc.perform(get("/api/members/" + member.getId() + "/memberships/current")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NO_ACTIVE_MEMBERSHIP"));
    }

    @Test
    void cancelledMembershipWithoutPaymentsIsExcludedFromCurrent() throws Exception {
        Tenant tenant = createTenant("meng-cancel");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Cancel Me", uniquePhone());
        Membership membership = createMembership(tenant, member, plan, LocalDate.now().minusDays(5));

        mockMvc.perform(post("/api/memberships/" + membership.getId() + "/cancel")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"reason\":\"Created by mistake\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cancelled").value(true));

        mockMvc.perform(get("/api/members/" + member.getId() + "/memberships/current")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isNotFound());
    }
}
