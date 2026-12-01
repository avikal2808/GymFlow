package com.gymflow.backend;

import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.domain.MembershipPlan;
import com.gymflow.backend.domain.PaymentMethod;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DashboardIT extends IntegrationTestSupport {

    @Test
    void dashboardReportsCountsCollectionsAndOutstanding() throws Exception {
        Tenant tenant = createTenant("dash");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        LocalDate today = LocalDate.now();

        Member active = createMember(tenant, "Active Member", uniquePhone());
        Membership activeMembership = createMembership(tenant, active, plan, today.minusDays(5));
        createPayment(tenant, active, activeMembership, "1500.00", PaymentMethod.UPI, Instant.now());

        LocalDate expiringEnd = today.plusDays(3);
        Member expiring = createMember(tenant, "Expiring Member", uniquePhone());
        Membership expiringMembership = createMembership(tenant, expiring, plan,
                expiringEnd.plusDays(1).minusMonths(1));
        createPayment(tenant, expiring, expiringMembership, "1500.00", PaymentMethod.CASH, Instant.now());

        LocalDate expiredEnd = today.minusDays(10);
        Member expired = createMember(tenant, "Expired Member", uniquePhone());
        Membership expiredMembership = createMembership(tenant, expired, plan,
                expiredEnd.plusDays(1).minusMonths(1));
        createPayment(tenant, expired, expiredMembership, "500.00", PaymentMethod.BANK_TRANSFER,
                Instant.now().minusSeconds(86400));

        createMember(tenant, "No Plan Member", uniquePhone());

        mockMvc.perform(get("/api/dashboard/summary").header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMembers").value(4))
                .andExpect(jsonPath("$.activeMembers").value(2))
                .andExpect(jsonPath("$.expiringSoonMembers").value(1))
                .andExpect(jsonPath("$.expiredMembers").value(1))
                .andExpect(jsonPath("$.noPlanMembers").value(1))
                .andExpect(jsonPath("$.archivedMembers").value(0))
                .andExpect(jsonPath("$.todayCollections").value(3000.00))
                .andExpect(jsonPath("$.totalOutstanding").value(1000.00))
                .andExpect(jsonPath("$.totalCollected").value(3500.00))
                .andExpect(jsonPath("$.membershipLimit.used").value(4))
                .andExpect(jsonPath("$.membershipLimit.limit").value(200))
                .andExpect(jsonPath("$.wallet.balance").value(100.00))
                .andExpect(jsonPath("$.recentPayments.length()").value(3));
    }

    @Test
    void dashboardIsScopedToCurrentTenant() throws Exception {
        Tenant alpha = createTenant("dash-alpha");
        Tenant beta = createTenant("dash-beta");
        createMember(alpha, "Alpha Only", uniquePhone());

        mockMvc.perform(get("/api/dashboard/summary").header("Authorization", beta.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalMembers").value(0))
                .andExpect(jsonPath("$.totalOutstanding").value(0));
    }
}
