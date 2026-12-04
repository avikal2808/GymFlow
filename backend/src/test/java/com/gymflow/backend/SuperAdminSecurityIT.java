package com.gymflow.backend;

import com.gymflow.backend.domain.AppUser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.web.servlet.MvcResult;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stage 2 regression suite for platform administrators (SUPER_ADMIN) and the
 * security-chain boundaries between the admin API, the gym API and the internal
 * API-key API.
 */
class SuperAdminSecurityIT extends IntegrationTestSupport {

    private static final String ISSUER = "gymflow";

    @Value("${gymflow.jwt.secret}")
    private String jwtSecret;

    // ---------------------------------------------------------------- SUPER_ADMIN

    @Test
    void superAdminLoginHasNoGymClaimAndMeReturnsNullGym() throws Exception {
        AppUser admin = createSuperAdmin("login");

        MvcResult login = mockMvc.perform(post("/api/auth/login")
                        .contentType(json())
                        .content(loginJson(admin.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.user.role").value("SUPER_ADMIN"))
                .andExpect(jsonPath("$.gym").value(nullValue()))
                .andReturn();

        String accessToken = jsonValue(login, "$.accessToken");
        assertThat(tokenPayload(accessToken)).doesNotContain("\"gid\"");
        // The revocation generation is carried only on SUPER_ADMIN tokens.
        assertThat(tokenPayload(accessToken)).contains("\"atv\"");

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(admin.getEmail()))
                .andExpect(jsonPath("$.user.role").value("SUPER_ADMIN"))
                .andExpect(jsonPath("$.gym").value(nullValue()));
    }

    @Test
    void superAdminRefreshRotatesAndInvalidatesPreviousToken() throws Exception {
        AppUser admin = createSuperAdmin("refresh");
        MvcResult login = loginAdmin(admin);
        String refreshToken = jsonValue(login, "$.refreshToken");

        MvcResult refreshed = mockMvc.perform(post("/api/auth/refresh")
                        .contentType(json())
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gym").value(nullValue()))
                .andReturn();

        String rotated = jsonValue(refreshed, "$.refreshToken");
        assertThat(rotated).isNotEqualTo(refreshToken);
        assertThat(tokenPayload(jsonValue(refreshed, "$.accessToken"))).doesNotContain("\"gid\"");

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(json())
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
    }

    @Test
    void superAdminPasswordChangeWorksAndRevokesRefreshTokens() throws Exception {
        AppUser admin = createSuperAdmin("password");
        MvcResult login = loginAdmin(admin);
        String accessToken = jsonValue(login, "$.accessToken");
        String refreshToken = jsonValue(login, "$.refreshToken");

        mockMvc.perform(post("/api/auth/change-password")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(json())
                        .content("{\"currentPassword\":\"" + DEFAULT_PASSWORD
                                + "\",\"newPassword\":\"AdminNew123!\"}"))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(json())
                        .content(loginJson(admin.getEmail())))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(json())
                        .content("{\"email\":\"" + admin.getEmail() + "\",\"password\":\"AdminNew123!\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(json())
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void disabledSuperAdminCannotRefresh() throws Exception {
        AppUser admin = createSuperAdmin("disabled-refresh");
        MvcResult login = loginAdmin(admin);
        String refreshToken = jsonValue(login, "$.refreshToken");

        admin.setActive(false);
        userRepository.saveAndFlush(admin);

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(json())
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
    }

    @Test
    void disabledSuperAdminUnexpiredAccessTokenRejectedOnAdminApi() throws Exception {
        AppUser admin = createSuperAdmin("disabled-token");
        MvcResult login = loginAdmin(admin);
        String accessToken = jsonValue(login, "$.accessToken");

        // Token is still cryptographically valid, but the account is disabled.
        admin.setActive(false);
        userRepository.saveAndFlush(admin);

        mockMvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
    }

    @Test
    void activeSuperAdminPassesTheAdminSecurityChain() throws Exception {
        AppUser admin = createSuperAdmin("active");
        MvcResult login = loginAdmin(admin);
        String accessToken = jsonValue(login, "$.accessToken");

        // No admin controller exists yet (Stage 3), so a request that clears the
        // security chain reaches the dispatcher and 404s instead of 401/403.
        mockMvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void adminApiRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/admin/ping"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    // -------------------------------------------------- missing / malformed gym claim

    @Test
    void gymLessAdminTokenIsRejectedOnGymScopedApi() throws Exception {
        AppUser admin = createSuperAdmin("no-gym");
        String token = jwtService.issueAccessToken(admin).value();

        mockMvc.perform(get("/api/members").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TENANT_CONTEXT_REQUIRED"));
    }

    @Test
    void malformedGymClaimDoesNotCauseAServerError() throws Exception {
        AppUser admin = createSuperAdmin("bad-gym");
        String token = signedToken(admin, "not-a-uuid");

        mockMvc.perform(get("/api/members").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TENANT_CONTEXT_REQUIRED"));
    }

    // ------------------------------------------------------------------ OWNER / STAFF

    @Test
    void ownerAndStaffAreForbiddenOnAdminApi() throws Exception {
        Tenant tenant = createTenant("admin-rbac");
        AppUser staff = createStaff(tenant, "admin-rbac");
        String staffToken = jwtService.issueAccessToken(staff).value();

        mockMvc.perform(get("/api/admin/ping").header("Authorization", tenant.bearer()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void staffLoginMeAndRefreshAreUnchanged() throws Exception {
        Tenant tenant = createTenant("staff-flow");
        AppUser staff = createStaff(tenant, "staff-flow");

        MvcResult login = mockMvc.perform(post("/api/auth/login")
                        .contentType(json())
                        .content(loginJson(staff.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("STAFF"))
                .andExpect(jsonPath("$.gym.id").value(tenant.gym().getId().toString()))
                .andReturn();

        String accessToken = jsonValue(login, "$.accessToken");
        String refreshToken = jsonValue(login, "$.refreshToken");

        // OWNER/STAFF tokens must not carry the admin revocation generation.
        assertThat(tokenPayload(accessToken)).doesNotContain("\"atv\"");

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("STAFF"))
                .andExpect(jsonPath("$.gym.id").value(tenant.gym().getId().toString()));

        MvcResult refreshed = mockMvc.perform(post("/api/auth/refresh")
                        .contentType(json())
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(jsonValue(refreshed, "$.refreshToken")).isNotEqualTo(refreshToken);
    }

    @Test
    void ownerGymScopedOperationStillWorks() throws Exception {
        Tenant tenant = createTenant("owner-ops");

        mockMvc.perform(get("/api/members").header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    // ---------------------------------------------------------------- tenant isolation

    @Test
    void superAdminGetsTenantContextRequiredOnEveryGymScopedController() throws Exception {
        AppUser admin = createSuperAdmin("tenant-sweep");
        String auth = "Bearer " + jwtService.issueAccessToken(admin).value();
        String anyId = UUID.randomUUID().toString();

        String[] gymScoped = {
                "/api/members",
                "/api/members/export",
                "/api/members/" + anyId + "/memberships",
                "/api/plans",
                "/api/payments",
                "/api/wallet",
                "/api/wallet/transactions",
                "/api/dashboard/summary",
                "/api/gym",
                "/api/notifications"
        };
        for (String path : gymScoped) {
            mockMvc.perform(get(path).header("Authorization", auth))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("TENANT_CONTEXT_REQUIRED"));
        }
    }

    // ------------------------------------------------------------------ internal API

    @Test
    void adminJwtAloneCannotReachInternalApi() throws Exception {
        AppUser admin = createSuperAdmin("internal");
        String token = jwtService.issueAccessToken(admin).value();

        mockMvc.perform(get("/api/internal/reminders/eligible")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INTERNAL_API_KEY_INVALID"));
    }

    @Test
    void internalApiStillRequiresTheCorrectApiKey() throws Exception {
        mockMvc.perform(get("/api/internal/reminders/eligible"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INTERNAL_API_KEY_INVALID"));

        mockMvc.perform(get("/api/internal/reminders/eligible")
                        .header("X-Internal-Api-Key", "wrong-key"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INTERNAL_API_KEY_INVALID"));
    }

    // ------------------------------------------------------------------------ helpers

    private MvcResult loginAdmin(AppUser admin) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                        .contentType(json())
                        .content(loginJson(admin.getEmail())))
                .andExpect(status().isOk())
                .andReturn();
    }

    private String signedToken(AppUser user, String gidClaim) {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(user.getId().toString())
                .claim("gid", gidClaim)
                .claim("role", user.getRole().name())
                .claim("email", user.getEmail())
                .claim("name", user.getName())
                .issuer(ISSUER)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(600)))
                .id(UUID.randomUUID().toString())
                .signWith(key)
                .compact();
    }

    private static String tokenPayload(String jwt) {
        String[] parts = jwt.split("\\.");
        return new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
    }

    private static String loginJson(String email) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + DEFAULT_PASSWORD + "\"}";
    }
}
