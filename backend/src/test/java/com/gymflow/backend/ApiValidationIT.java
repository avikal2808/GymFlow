package com.gymflow.backend;

import com.gymflow.backend.domain.Member;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApiValidationIT extends IntegrationTestSupport {

    @Test
    void healthEndpointIsPublic() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void validationErrorsUseStableErrorEnvelope() throws Exception {
        Tenant tenant = createTenant("validation");

        mockMvc.perform(post("/api/members")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"name\":\"\",\"phone\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(jsonPath("$.details").isArray());

        mockMvc.perform(post("/api/members")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"name\":\"Bad Phone\",\"phone\":\"12\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PHONE"));
    }

    @Test
    void malformedJsonIsRejected() throws Exception {
        Tenant tenant = createTenant("malformed");

        mockMvc.perform(post("/api/members")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"name\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void unknownMemberAndInvalidPagingReturnClientErrors() throws Exception {
        Tenant tenant = createTenant("not-found");

        mockMvc.perform(get("/api/members/" + UUID.randomUUID())
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MEMBER_NOT_FOUND"));

        mockMvc.perform(get("/api/members")
                        .param("size", "0")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGE_SIZE"));
    }

    @Test
    void unsupportedMethodIsRejected() throws Exception {
        Tenant tenant = createTenant("method");

        mockMvc.perform(delete("/api/members")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void suspendedGymKeepsReadsAndExportButBlocksWrites() throws Exception {
        Tenant tenant = createTenant("suspended");
        Member member = createMember(tenant, "Existing Member", uniquePhone());
        tenant.gym().setSubscriptionStatus(com.gymflow.backend.domain.SubscriptionStatus.SUSPENDED);
        gymRepository.save(tenant.gym());

        mockMvc.perform(post("/api/members")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"name\":\"Blocked\",\"phone\":\"" + uniquePhone() + "\"}"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_SUSPENDED"));

        mockMvc.perform(get("/api/members").header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(get("/api/members/export").header("Authorization", tenant.bearer()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/members/" + member.getId() + "/profile")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk());

        tenant.gym().setSubscriptionStatus(com.gymflow.backend.domain.SubscriptionStatus.ACTIVE);
        gymRepository.save(tenant.gym());

        mockMvc.perform(post("/api/members")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"name\":\"Allowed Again\",\"phone\":\"" + uniquePhone() + "\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    void gymProfileCanBeReadAndUpdated() throws Exception {
        Tenant tenant = createTenant("profile");

        mockMvc.perform(get("/api/gym").header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(tenant.gym().getId().toString()));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/gym")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"name\":\"Renamed Gym\",\"ownerName\":\"New Owner\","
                                + "\"phone\":\"9876500000\",\"city\":\"Bhopal\","
                                + "\"whatsappNumber\":\"9876500000\",\"whatsappConnected\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed Gym"))
                .andExpect(jsonPath("$.whatsappConnected").value(true))
                .andExpect(jsonPath("$.activeMemberLimit").value(200));

        mockMvc.perform(get("/api/gym/usage").header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberLimit").value(200))
                .andExpect(jsonPath("$.remaining").value(200));
    }
}
