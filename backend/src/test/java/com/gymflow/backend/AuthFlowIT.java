package com.gymflow.backend;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthFlowIT extends IntegrationTestSupport {

    @Test
    void loginReturnsTokensAndMeReturnsIdentity() throws Exception {
        Tenant tenant = createTenant("auth-me");

        MvcResult login = mockMvc.perform(post("/api/auth/login")
                        .contentType(json())
                        .content(loginJson(tenant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").isNumber())
                .andExpect(jsonPath("$.user.email").value(tenant.user().getEmail()))
                .andExpect(jsonPath("$.gym.id").value(tenant.gym().getId().toString()))
                .andReturn();

        String accessToken = jsonValue(login, "$.accessToken");

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(tenant.user().getEmail()))
                .andExpect(jsonPath("$.gym.tier").value("PRO"));
    }

    @Test
    void refreshRotatesTokenAndRejectsReuse() throws Exception {
        Tenant tenant = createTenant("auth-refresh");
        MvcResult login = mockMvc.perform(post("/api/auth/login")
                        .contentType(json())
                        .content(loginJson(tenant)))
                .andExpect(status().isOk())
                .andReturn();
        String refreshToken = jsonValue(login, "$.refreshToken");

        MvcResult refreshed = mockMvc.perform(post("/api/auth/refresh")
                        .contentType(json())
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String rotated = jsonValue(refreshed, "$.refreshToken");
        org.assertj.core.api.Assertions.assertThat(rotated).isNotEqualTo(refreshToken);

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(json())
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
    }

    @Test
    void logoutRevokesRefreshToken() throws Exception {
        Tenant tenant = createTenant("auth-logout");
        MvcResult login = mockMvc.perform(post("/api/auth/login")
                        .contentType(json())
                        .content(loginJson(tenant)))
                .andExpect(status().isOk())
                .andReturn();
        String refreshToken = jsonValue(login, "$.refreshToken");

        mockMvc.perform(post("/api/auth/logout")
                        .contentType(json())
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(json())
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPasswordIsRejectedWithoutLeakingAccountState() throws Exception {
        Tenant tenant = createTenant("auth-wrong");

        mockMvc.perform(post("/api/auth/login")
                        .contentType(json())
                        .content("{\"email\":\"" + tenant.user().getEmail() + "\",\"password\":\"Nope12345!\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void missingTokenIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/members"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void changePasswordInvalidatesOldPasswordAndSessions() throws Exception {
        Tenant tenant = createTenant("auth-password");
        MvcResult login = mockMvc.perform(post("/api/auth/login")
                        .contentType(json())
                        .content(loginJson(tenant)))
                .andExpect(status().isOk())
                .andReturn();
        String refreshToken = jsonValue(login, "$.refreshToken");

        mockMvc.perform(post("/api/auth/change-password")
                        .header("Authorization", tenant.bearer())
                        .contentType(json())
                        .content("{\"currentPassword\":\"" + DEFAULT_PASSWORD
                                + "\",\"newPassword\":\"BrandNew123!\"}"))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(json())
                        .content("{\"email\":\"" + tenant.user().getEmail() + "\",\"password\":\""
                                + DEFAULT_PASSWORD + "\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(json())
                        .content("{\"email\":\"" + tenant.user().getEmail()
                                + "\",\"password\":\"BrandNew123!\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(json())
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    private static String loginJson(Tenant tenant) {
        return "{\"email\":\"" + tenant.user().getEmail() + "\",\"password\":\"" + tenant.password() + "\"}";
    }
}
