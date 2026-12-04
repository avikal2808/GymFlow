package com.gymflow.backend;

import com.gymflow.backend.domain.AdminAuditLog;
import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.repository.AdminAuditLogRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stage 5 authorization suite for the Super Admin API ({@code /api/admin/**}).
 *
 * <p>Verifies the security boundaries the whole admin surface depends on:
 * SUPER_ADMIN is admitted, OWNER/STAFF and anonymous callers are not, a disabled
 * administrator's unexpired access token is rejected by {@code AdminAccessGuard},
 * and the only account mutation (deactivation) disables the account, revokes both
 * refresh and access tokens and is audited to the acting administrator.</p>
 */
class AdminAuthorizationIT extends IntegrationTestSupport {

    @Autowired
    private AdminAuditLogRepository auditLogRepository;

    @Test
    void superAdminCanReachTheDashboard() throws Exception {
        AppUser admin = createSuperAdmin("authz-ok");

        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", adminBearer(admin)))
                .andExpect(status().isOk());
    }

    @Test
    void unauthenticatedRequestsAreRejectedWith401() throws Exception {
        mockMvc.perform(get("/api/admin/dashboard"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void ownerAndStaffAreForbidden() throws Exception {
        Tenant tenant = createTenant("authz-rbac");
        AppUser staff = createStaff(tenant, "authz-rbac");
        String staffToken = jwtService.issueAccessToken(staff).value();

        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", tenant.bearer()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void inactiveAdministratorIsRejectedOnEveryAdminEndpoint() throws Exception {
        AppUser admin = createSuperAdmin("authz-inactive");
        String token = jwtService.issueAccessToken(admin).value();

        admin.setActive(false);
        userRepository.saveAndFlush(admin);

        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
    }

    @Test
    void administratorCannotDeactivateThemselves() throws Exception {
        AppUser admin = createSuperAdmin("authz-self");

        mockMvc.perform(post("/api/admin/admins/" + admin.getId() + "/deactivate")
                        .header("Authorization", adminBearer(admin)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SELF_DEACTIVATION_FORBIDDEN"));

        // A refused self-deactivation must not disable the account.
        assertThat(userRepository.findById(admin.getId()).orElseThrow().isActive()).isTrue();
    }

    @Test
    void deactivatingAGymUserIsNotFoundRatherThanRevealed() throws Exception {
        Tenant tenant = createTenant("authz-owner-target");
        AppUser actor = createSuperAdmin("authz-actor-owner");

        mockMvc.perform(post("/api/admin/admins/" + tenant.user().getId() + "/deactivate")
                        .header("Authorization", adminBearer(actor)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ADMIN_NOT_FOUND"));
    }

    @Test
    void deactivatingAnUnknownIdIsNotFound() throws Exception {
        AppUser actor = createSuperAdmin("authz-actor-unknown");

        mockMvc.perform(post("/api/admin/admins/" + UUID.randomUUID() + "/deactivate")
                        .header("Authorization", adminBearer(actor)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ADMIN_NOT_FOUND"));
    }

    @Test
    void deactivationDisablesTheAccountRevokesTokensAndIsAudited() throws Exception {
        AppUser actor = createSuperAdmin("authz-deact-actor");
        AppUser target = createSuperAdmin("authz-deact-target");

        // The target holds live access + refresh tokens issued before deactivation.
        MvcResult login = mockMvc.perform(post("/api/auth/login")
                        .contentType(json())
                        .content(loginJson(target.getEmail())))
                .andExpect(status().isOk())
                .andReturn();
        String targetAccess = jsonValue(login, "$.accessToken");
        String targetRefresh = jsonValue(login, "$.refreshToken");

        mockMvc.perform(post("/api/admin/admins/" + target.getId() + "/deactivate")
                        .header("Authorization", adminBearer(actor)))
                .andExpect(status().isNoContent());

        assertThat(userRepository.findById(target.getId()).orElseThrow().isActive()).isFalse();

        // The still-valid access token is rejected immediately by the guard.
        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", "Bearer " + targetAccess))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));

        // The refresh token no longer rotates.
        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(json())
                        .content("{\"refreshToken\":\"" + targetRefresh + "\"}"))
                .andExpect(status().isUnauthorized());

        // A fresh login is refused while the account is disabled.
        mockMvc.perform(post("/api/auth/login")
                        .contentType(json())
                        .content(loginJson(target.getEmail())))
                .andExpect(status().isUnauthorized());

        List<AdminAuditLog> audits = auditLogRepository.findByActionOrderByCreatedAtDesc("ADMIN_DEACTIVATED");
        assertThat(audits).hasSize(1);
        AdminAuditLog entry = audits.get(0);
        assertThat(entry.getActorType()).isEqualTo("ADMIN");
        assertThat(entry.getActorEmail()).isEqualTo(actor.getEmail());
        assertThat(entry.getGym()).isNull();
        assertThat(entry.getDetails())
                .contains(target.getId().toString())
                .contains(target.getEmail());
    }

    // ------------------------------------------------------------------------ helpers

    private String adminBearer(AppUser admin) {
        return "Bearer " + jwtService.issueAccessToken(admin).value();
    }

    private static String loginJson(String email) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + DEFAULT_PASSWORD + "\"}";
    }
}
