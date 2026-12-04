package com.gymflow.backend;

import com.gymflow.backend.domain.AppUser;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stage 5 suite for the read-only administrative audit-history endpoint.
 *
 * <p>Audit rows are produced by real administrative mutations (delegated to the
 * lifecycle service) and then read back through {@code GET /api/admin/audit}.
 * The endpoint is strictly read-only: no write verb is mapped, and there is no
 * update or delete operation for audit rows anywhere.</p>
 */
class AdminAuditIT extends IntegrationTestSupport {

    @Test
    void auditHistoryListsMutationsWithAdminAttribution() throws Exception {
        Tenant tenant = createTenant("audit-list");
        AppUser admin = createSuperAdmin("audit-list-actor");

        mockMvc.perform(post("/api/admin/gyms/" + tenant.gym().getId() + "/suspend")
                        .header("Authorization", adminBearer(admin))
                        .contentType(json())
                        .content("{\"reason\":\"non-payment\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/audit").header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].action").value("SUBSCRIPTION_STATUS_CHANGED"))
                .andExpect(jsonPath("$.content[0].actorType").value("ADMIN"))
                .andExpect(jsonPath("$.content[0].actorEmail").value(admin.getEmail()))
                .andExpect(jsonPath("$.content[0].gymId").value(tenant.gym().getId().toString()))
                .andExpect(jsonPath("$.content[0].reason").value("non-payment"))
                // details is persisted as a JSON string built from a safe-key whitelist.
                .andExpect(jsonPath("$.content[0].details").value(org.hamcrest.Matchers.containsString("\"newStatus\":\"SUSPENDED\"")));
    }

    @Test
    void auditCanBeFilteredByGymActionAndDate() throws Exception {
        Tenant gymA = createTenant("audit-filter-a");
        Tenant gymB = createTenant("audit-filter-b");
        AppUser admin = createSuperAdmin("audit-filter-actor");

        // gym A: a status change; gym B: a tier change.
        mockMvc.perform(post("/api/admin/gyms/" + gymA.gym().getId() + "/suspend")
                        .header("Authorization", adminBearer(admin))
                        .contentType(json())
                        .content("{\"reason\":\"late\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/admin/gyms/" + gymB.gym().getId() + "/subscription")
                        .header("Authorization", adminBearer(admin))
                        .contentType(json())
                        .content("{\"tier\":\"STARTER\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/audit").header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        // gymId filter.
        mockMvc.perform(get("/api/admin/audit").param("gymId", gymA.gym().getId().toString())
                        .header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].gymId").value(gymA.gym().getId().toString()));

        mockMvc.perform(get("/api/admin/audit").param("gymId", UUID.randomUUID().toString())
                        .header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        // action filter.
        mockMvc.perform(get("/api/admin/audit").param("action", "SUBSCRIPTION_TIER_CHANGED")
                        .header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].gymId").value(gymB.gym().getId().toString()));

        // Date window that includes everything, then one that excludes it.
        mockMvc.perform(get("/api/admin/audit")
                        .param("from", LocalDate.now().minusDays(365).toString())
                        .param("to", LocalDate.now().plusDays(365).toString())
                        .header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/api/admin/audit")
                        .param("to", LocalDate.now().minusDays(365).toString())
                        .header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        // Pagination envelope.
        mockMvc.perform(get("/api/admin/audit").param("page", "0").param("size", "1")
                        .header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @Test
    void auditHistoryIsReadOnly() throws Exception {
        AppUser admin = createSuperAdmin("audit-readonly");

        // Only GET is mapped at /api/admin/audit; there is no update/delete surface.
        mockMvc.perform(patch("/api/admin/audit").header("Authorization", adminBearer(admin)))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));

        mockMvc.perform(delete("/api/admin/audit").header("Authorization", adminBearer(admin)))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    // ------------------------------------------------------------------------ helpers

    private String adminBearer(AppUser admin) {
        return "Bearer " + jwtService.issueAccessToken(admin).value();
    }
}
