package com.gymflow.backend;

import com.gymflow.backend.domain.Member;
import com.gymflow.backend.domain.Membership;
import com.gymflow.backend.domain.MembershipPlan;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class NotificationWalletIT extends IntegrationTestSupport {

    @Test
    void remindersAreEligibleAndWalletIsChargedOncePerIdempotencyKey() throws Exception {
        Tenant tenant = createTenant("notify");
        setWalletBalance(tenant, "10.00");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        LocalDate end = LocalDate.now().plusDays(7);
        Member member = createMember(tenant, "Expiring Soon", uniquePhone());
        Membership membership = createMembership(tenant, member, plan, end.plusDays(1).minusMonths(1));

        mockMvc.perform(get("/api/internal/reminders/eligible")
                        .param("gymId", tenant.gym().getId().toString())
                        .param("type", "EXPIRY_7D")
                        .header("X-Internal-Api-Key", INTERNAL_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].memberId").value(member.getId().toString()))
                .andExpect(jsonPath("$[0].phone").value(member.getPhone()))
                .andExpect(jsonPath("$[0].daysUntilExpiry").value(7));

        String request = "{\"gymId\":\"" + tenant.gym().getId() + "\",\"memberId\":\"" + member.getId()
                + "\",\"membershipId\":\"" + membership.getId()
                + "\",\"type\":\"EXPIRY_7D\",\"templateName\":\"gymflow_expiry_7d\","
                + "\"providerMessageId\":\"wamid.it.1\",\"idempotencyKey\":\"it-key-1\",\"cost\":0.85}";

        mockMvc.perform(post("/api/internal/notifications")
                        .header("X-Internal-Api-Key", INTERNAL_KEY)
                        .contentType(json())
                        .content(request))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(false))
                .andExpect(jsonPath("$.status").value("SENT"))
                .andExpect(jsonPath("$.charged").value(0.85))
                .andExpect(jsonPath("$.walletBalance").value(9.15));

        mockMvc.perform(post("/api/internal/notifications")
                        .header("X-Internal-Api-Key", INTERNAL_KEY)
                        .contentType(json())
                        .content(request))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true))
                .andExpect(jsonPath("$.charged").value(0.00))
                .andExpect(jsonPath("$.walletBalance").value(9.15));
    }

    @Test
    void insufficientWalletReturnsPaymentRequiredAndCanBeToppedUp() throws Exception {
        Tenant tenant = createTenant("wallet-low");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Low Wallet", uniquePhone());
        Membership membership = createMembership(tenant, member, plan, LocalDate.now().minusDays(5));
        setWalletBalance(tenant, "0.10");

        String request = "{\"gymId\":\"" + tenant.gym().getId() + "\",\"memberId\":\"" + member.getId()
                + "\",\"membershipId\":\"" + membership.getId()
                + "\",\"type\":\"PAYMENT_REMINDER\",\"providerMessageId\":\"wamid.it.2\","
                + "\"idempotencyKey\":\"it-key-2\",\"cost\":0.85}";

        mockMvc.perform(post("/api/internal/notifications")
                        .header("X-Internal-Api-Key", INTERNAL_KEY)
                        .contentType(json())
                        .content(request))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.code").value("WALLET_INSUFFICIENT_BALANCE"));

        mockMvc.perform(post("/api/internal/gyms/" + tenant.gym().getId() + "/wallet/top-ups")
                        .header("X-Internal-Api-Key", INTERNAL_KEY)
                        .contentType(json())
                        .content("{\"amount\":5.00,\"description\":\"Manual top-up\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(5.10))
                .andExpect(jsonPath("$.lowBalance").value(true));
    }

    @Test
    void internalEndpointsRequireApiKey() throws Exception {
        Tenant tenant = createTenant("notify-key");

        mockMvc.perform(get("/api/internal/gyms/" + tenant.gym().getId() + "/wallet"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INTERNAL_API_KEY_INVALID"));
    }

    @Test
    void signedWebhookUpdatesDeliveryStatusAndRejectsBadSignatures() throws Exception {
        Tenant tenant = createTenant("webhook");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        Member member = createMember(tenant, "Webhook Member", uniquePhone());
        Membership membership = createMembership(tenant, member, plan, LocalDate.now().minusDays(5));

        mockMvc.perform(post("/api/internal/notifications")
                        .header("X-Internal-Api-Key", INTERNAL_KEY)
                        .contentType(json())
                        .content("{\"gymId\":\"" + tenant.gym().getId() + "\",\"memberId\":\"" + member.getId()
                                + "\",\"membershipId\":\"" + membership.getId()
                                + "\",\"type\":\"MANUAL\",\"providerMessageId\":\"wamid.hook.1\","
                                + "\"idempotencyKey\":\"hook-key-1\"}"))
                .andExpect(status().isOk());

        String payload = "{\"object\":\"whatsapp_business_account\",\"entry\":[{\"id\":\"1\",\"changes\":"
                + "[{\"field\":\"messages\",\"value\":{\"statuses\":[{\"id\":\"wamid.hook.1\","
                + "\"status\":\"delivered\",\"timestamp\":\"1790000000\"}]}}]}]}";

        mockMvc.perform(post("/api/webhooks/whatsapp")
                        .contentType(json())
                        .content(payload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_WEBHOOK_SIGNATURE"));

        mockMvc.perform(post("/api/webhooks/whatsapp")
                        .header("X-Hub-Signature-256", sign(payload, WEBHOOK_SECRET))
                        .contentType(json())
                        .content(payload))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/notifications")
                        .param("memberId", member.getId().toString())
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("DELIVERED"))
                .andExpect(jsonPath("$.content[0].deliveredAt").isNotEmpty());

        mockMvc.perform(get("/api/webhooks/whatsapp")
                        .param("hub.mode", "subscribe")
                        .param("hub.verify_token", "test-verify-token")
                        .param("hub.challenge", "challenge-123"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string("challenge-123"));
    }

    @Test
    void optedOutMemberIsNotEligibleForReminders() throws Exception {
        Tenant tenant = createTenant("notify-optout");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        LocalDate end = LocalDate.now().plusDays(3);
        Member member = createMember(tenant, "Opted Out", uniquePhone());
        member.setWhatsappOptIn(false);
        memberRepository.save(member);
        createMembership(tenant, member, plan, end.plusDays(1).minusMonths(1));

        mockMvc.perform(get("/api/internal/reminders/eligible")
                        .param("gymId", tenant.gym().getId().toString())
                        .param("type", "EXPIRY_3D")
                        .header("X-Internal-Api-Key", INTERNAL_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void ownerCanReadWalletAndTransactions() throws Exception {
        Tenant tenant = createTenant("wallet-read");
        MvcResult result = mockMvc.perform(get("/api/wallet").header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(100.00))
                .andExpect(jsonPath("$.lowBalance").value(false))
                .andReturn();

        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        org.assertj.core.api.Assertions.assertThat(body).contains("\"balance\"");
    }

    private static String sign(String payload, String secret) throws Exception {
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + java.util.HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
    }
}
