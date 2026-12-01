package com.gymflow.backend;

import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MemberLimitIT extends IntegrationTestSupport {

    @Test
    void starterLimitBlocksNewAndRestoredMembers() throws Exception {
        Tenant tenant = createTenant("limit");
        tenant.gym().setActiveMemberLimit(2);
        gymRepository.save(tenant.gym());

        mockMvc.perform(post("/api/members")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"name\":\"One\",\"phone\":\"" + uniquePhone() + "\"}"))
                .andExpect(status().isCreated());

        String secondId = jsonValue(mockMvc.perform(post("/api/members")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"name\":\"Two\",\"phone\":\"" + uniquePhone() + "\"}"))
                .andExpect(status().isCreated())
                .andReturn(), "$.id");

        mockMvc.perform(post("/api/members")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"name\":\"Three\",\"phone\":\"" + uniquePhone() + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MEMBER_LIMIT_REACHED"));

        String firstId = jsonValue(mockMvc.perform(get("/api/members")
                        .param("size", "1")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andReturn(), "$.content[0].id");

        mockMvc.perform(post("/api/members/" + firstId + "/archive")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archived").value(true));

        mockMvc.perform(post("/api/members")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"name\":\"Three\",\"phone\":\"" + uniquePhone() + "\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/members/" + firstId + "/restore")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MEMBER_LIMIT_REACHED"));

        mockMvc.perform(post("/api/members/" + secondId + "/archive")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/members/" + firstId + "/restore")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archived").value(false));
    }

    @Test
    void archivedFilterReturnsArchivedMembers() throws Exception {
        Tenant tenant = createTenant("limit-archived");
        String memberId = jsonValue(mockMvc.perform(post("/api/members")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"name\":\"Archived Person\",\"phone\":\"" + uniquePhone() + "\"}"))
                .andExpect(status().isCreated())
                .andReturn(), "$.id");

        mockMvc.perform(post("/api/members/" + memberId + "/archive")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/members")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/members")
                        .param("status", "ARCHIVED")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].status").value("ARCHIVED"));

        mockMvc.perform(get("/api/members")
                        .param("archived", "true")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
    }
}
