package com.gymflow.backend.security;

import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Role;
import com.gymflow.backend.repository.AppUserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Per-request freshness check for the {@code /api/admin/**} API. A cryptographically
 * valid access token proves who the caller claims to be, but role and activation
 * changes must take effect immediately — even for tokens that have not yet
 * expired. So for a SUPER_ADMIN token this guard reloads the administrator from
 * the database on every request and re-checks that the account still exists, is
 * active, and still holds the SUPER_ADMIN role.
 *
 * <p>It fails closed: if the lookup cannot be completed the request is denied.
 * Non-admin tokens are left untouched so the authorization rules can reject
 * them with the correct 403; the guard adds no database cost to gym users.
 *
 * <p>It also enforces the administrator revocation generation: the token's
 * {@code atv} claim (carried in {@link AuthPrincipal#adminTokenVersion()}) must
 * equal the value reloaded from the database. Emergency recovery increments that
 * value, which rejects every admin access token issued before the recovery —
 * refresh-token revocation alone cannot do this for stateless access tokens.
 */
public class AdminAccessGuard extends OncePerRequestFilter {

    private final AppUserRepository userRepository;

    public AdminAccessGuard(AppUserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            // No verified token: let the authorization rules emit the 401.
            chain.doFilter(request, response);
            return;
        }
        if (principal.role() != Role.SUPER_ADMIN) {
            // Non-admin token: let the authorization rules reject it with a 403.
            chain.doFilter(request, response);
            return;
        }

        AppUser admin;
        try {
            admin = userRepository.findById(principal.userId()).orElse(null);
        } catch (DataAccessException ex) {
            // Transient database failure: deny rather than allow the request.
            clearAndWrite(request, response, HttpServletResponse.SC_SERVICE_UNAVAILABLE,
                    "AUTH_UNAVAILABLE", "Administrator verification is temporarily unavailable. Please retry.");
            return;
        }

        if (admin == null) {
            clearAndWrite(request, response, HttpServletResponse.SC_UNAUTHORIZED,
                    "UNAUTHENTICATED", "The administrator account no longer exists");
            return;
        }
        if (!admin.isActive()) {
            clearAndWrite(request, response, HttpServletResponse.SC_UNAUTHORIZED,
                    "ACCOUNT_DISABLED", "This administrator account has been disabled");
            return;
        }
        if (admin.getRole() != Role.SUPER_ADMIN) {
            clearAndWrite(request, response, HttpServletResponse.SC_UNAUTHORIZED,
                    "ACCOUNT_ROLE_CHANGED", "This account is no longer a super administrator");
            return;
        }
        // Revocation generation: emergency recovery increments the stored value, so
        // an admin access token issued before the recovery no longer matches even
        // though the account is active and still holds the SUPER_ADMIN role.
        if (admin.getAdminTokenVersion() != principal.adminTokenVersion()) {
            clearAndWrite(request, response, HttpServletResponse.SC_UNAUTHORIZED,
                    "TOKEN_REVOKED", "This access token has been revoked. Please sign in again.");
            return;
        }

        chain.doFilter(request, response);
    }

    private static void clearAndWrite(HttpServletRequest request, HttpServletResponse response,
                                      int status, String code, String message) throws IOException {
        SecurityContextHolder.clearContext();
        SecurityErrorWriter.write(request, response, status, code, message);
    }
}
