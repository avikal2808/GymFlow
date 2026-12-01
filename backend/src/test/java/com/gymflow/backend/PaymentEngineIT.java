package com.gymflow.backend;

import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.domain.MembershipPlan;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.LocalDate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaymentEngineIT extends IntegrationTestSupport {

    @Test
    void partialThenFinalPaymentUpdatesOutstandingBalance() throws Exception {
        Tenant tenant = createTenant("pay-partial");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Partial Payer", uniquePhone());
        Membership membership = createMembership(tenant, member, plan, LocalDate.now().minusDays(5));

        mockMvc.perform(post("/api/members/" + member.getId() + "/payments")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"membershipId\":\"" + membership.getId()
                                + "\",\"amount\":500,\"method\":\"UPI\",\"reference\":\"UPI-1\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(500.00));

        mockMvc.perform(get("/api/members/" + member.getId() + "/profile")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance.totalBilled").value(1500.00))
                .andExpect(jsonPath("$.balance.totalPaid").value(500.00))
                .andExpect(jsonPath("$.balance.outstandingBalance").value(1000.00));

        mockMvc.perform(post("/api/members/" + member.getId() + "/payments")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"membershipId\":\"" + membership.getId()
                                + "\",\"amount\":1000,\"method\":\"CASH\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/members/" + member.getId() + "/profile")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance.outstandingBalance").value(0.00))
                .andExpect(jsonPath("$.balance.totalPaid").value(1500.00));

        mockMvc.perform(post("/api/members/" + member.getId() + "/payments")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"membershipId\":\"" + membership.getId()
                                + "\",\"amount\":1,\"method\":\"CASH\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MEMBERSHIP_FULLY_PAID"));
    }

    @Test
    void overpaymentIsRejected() throws Exception {
        Tenant tenant = createTenant("pay-over");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Over Payer", uniquePhone());
        Membership membership = createMembership(tenant, member, plan, LocalDate.now().minusDays(5));

        mockMvc.perform(post("/api/members/" + member.getId() + "/payments")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"membershipId\":\"" + membership.getId()
                                + "\",\"amount\":2000,\"method\":\"CASH\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_OUTSTANDING"));
    }

    @Test
    void paymentLedgerIsImmutable() throws Exception {
        Tenant tenant = createTenant("pay-immutable");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Immutable", uniquePhone());
        Membership membership = createMembership(tenant, member, plan, LocalDate.now().minusDays(5));

        MvcResult created = mockMvc.perform(post("/api/members/" + member.getId() + "/payments")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"membershipId\":\"" + membership.getId()
                                + "\",\"amount\":500,\"method\":\"CASH\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String paymentId = jsonValue(created, "$.id");

        mockMvc.perform(put("/api/payments/" + paymentId)
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"amount\":1}"))
                .andExpect(status().isMethodNotAllowed());

        mockMvc.perform(delete("/api/payments/" + paymentId)
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isMethodNotAllowed());

        mockMvc.perform(get("/api/payments/" + paymentId)
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(500.00));
    }

    @Test
    void membershipMustBelongToPathMember() throws Exception {
        Tenant tenant = createTenant("pay-mismatch");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member first = createMember(tenant, "First", uniquePhone());
        Member second = createMember(tenant, "Second", uniquePhone());
        Membership membership = createMembership(tenant, first, plan, LocalDate.now().minusDays(5));

        mockMvc.perform(post("/api/members/" + second.getId() + "/payments")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"membershipId\":\"" + membership.getId()
                                + "\",\"amount\":100,\"method\":\"CASH\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MEMBERSHIP_MEMBER_MISMATCH"));
    }

    @Test
    void paymentSearchFiltersByMethodAndDate() throws Exception {
        Tenant tenant = createTenant("pay-search");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Search Payer", uniquePhone());
        Membership membership = createMembership(tenant, member, plan, LocalDate.now().minusDays(5));
        createPayment(tenant, member, membership, "300.00", com.gymflow.backend.domain.PaymentMethod.UPI,
                Instant.now());

        mockMvc.perform(get("/api/payments")
                        .param("method", "UPI")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].method").value("UPI"));

        mockMvc.perform(get("/api/payments")
                        .param("method", "CASH")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void cancelledMembershipCannotReceivePayments() throws Exception {
        Tenant tenant = createTenant("pay-cancelled");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Cancelled", uniquePhone());
        Membership membership = createMembership(tenant, member, plan, LocalDate.now().minusDays(5));

        mockMvc.perform(post("/api/memberships/" + membership.getId() + "/cancel")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"reason\":\"Mistake\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/members/" + member.getId() + "/payments")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"membershipId\":\"" + membership.getId()
                                + "\",\"amount\":100,\"method\":\"CASH\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MEMBERSHIP_CANCELLED"));
    }
}
