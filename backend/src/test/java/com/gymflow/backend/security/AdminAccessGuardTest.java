package com.gymflow.backend.security;

import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Role;
import com.gymflow.backend.repository.AppUserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Failure-handling tests for {@link AdminAccessGuard}. The guard must fail
 * closed: every rejection path stops the chain and writes a stable status/code.
 */
class AdminAccessGuardTest {

    private final AppUserRepository userRepository = mock(AppUserRepository.class);
    private final AdminAccessGuard guard = new AdminAccessGuard(userRepository);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void deniesWithServiceUnavailableWhenLookupFails() throws Exception {
        UUID adminId = authenticate(Role.SUPER_ADMIN);
        when(userRepository.findById(adminId)).thenThrow(new DataAccessResourceFailureException("database down"));

        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();
        guard.doFilter(new MockHttpServletRequest(), response, chain);

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentAsString()).contains("AUTH_UNAVAILABLE");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void deniesWhenAdminAccountNoLongerExists() throws Exception {
        UUID adminId = authenticate(Role.SUPER_ADMIN);
        when(userRepository.findById(adminId)).thenReturn(Optional.empty());

        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();
        guard.doFilter(new MockHttpServletRequest(), response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("UNAUTHENTICATED");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void deniesImmediatelyWhenAdminIsDisabled() throws Exception {
        UUID adminId = authenticate(Role.SUPER_ADMIN);
        when(userRepository.findById(adminId)).thenReturn(Optional.of(admin(Role.SUPER_ADMIN, false, 0)));

        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();
        guard.doFilter(new MockHttpServletRequest(), response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("ACCOUNT_DISABLED");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void deniesWhenRoleWasRevokedInTheDatabase() throws Exception {
        UUID adminId = authenticate(Role.SUPER_ADMIN);
        when(userRepository.findById(adminId)).thenReturn(Optional.of(admin(Role.OWNER, true, 0)));

        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();
        guard.doFilter(new MockHttpServletRequest(), response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("ACCOUNT_ROLE_CHANGED");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void deniesWhenTheAdminTokenGenerationWasAdvancedByRecovery() throws Exception {
        // Token carries generation 0; the account has since been recovered (generation 1).
        UUID adminId = authenticate(Role.SUPER_ADMIN, 0L);
        when(userRepository.findById(adminId)).thenReturn(Optional.of(admin(Role.SUPER_ADMIN, true, 1L)));

        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();
        guard.doFilter(new MockHttpServletRequest(), response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("TOKEN_REVOKED");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void allowsActiveSuperAdminThrough() throws Exception {
        UUID adminId = authenticate(Role.SUPER_ADMIN);
        when(userRepository.findById(adminId)).thenReturn(Optional.of(admin(Role.SUPER_ADMIN, true, 0)));

        MockFilterChain chain = new MockFilterChain();
        guard.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void allowsActiveSuperAdminWhoseGenerationMatchesAnAdvancedToken() throws Exception {
        UUID adminId = authenticate(Role.SUPER_ADMIN, 3L);
        when(userRepository.findById(adminId)).thenReturn(Optional.of(admin(Role.SUPER_ADMIN, true, 3L)));

        MockFilterChain chain = new MockFilterChain();
        guard.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void skipsDatabaseLookupForNonAdminToken() throws Exception {
        authenticate(Role.OWNER);

        MockFilterChain chain = new MockFilterChain();
        guard.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNotNull();
        verify(userRepository, never()).findById(any());
    }

    @Test
    void skipsWhenNoAuthenticationIsPresent() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        guard.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNotNull();
        verify(userRepository, never()).findById(any());
    }

    private static UUID authenticate(Role role) {
        return authenticate(role, 0L);
    }

    private static UUID authenticate(Role role, long adminTokenVersion) {
        UUID userId = UUID.randomUUID();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthPrincipal(userId, null, role, "admin@example.com", "Admin", adminTokenVersion),
                null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role.name()))));
        return userId;
    }

    private static AppUser admin(Role role, boolean active, long adminTokenVersion) {
        AppUser user = new AppUser();
        user.setName("Admin");
        user.setEmail("admin@example.com");
        user.setPasswordHash("x");
        user.setRole(role);
        user.setActive(active);
        user.setAdminTokenVersion(adminTokenVersion);
        return user;
    }
}
