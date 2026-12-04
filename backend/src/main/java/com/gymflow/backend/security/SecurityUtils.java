package com.gymflow.backend.security;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.domain.Role;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;
import java.util.UUID;

public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static Optional<AuthPrincipal> currentPrincipal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) {
            return Optional.of(principal);
        }
        return Optional.empty();
    }

    public static AuthPrincipal requirePrincipal() {
        return currentPrincipal().orElseThrow(
                () -> ApiException.unauthorized("UNAUTHENTICATED", "Authentication is required"));
    }

    /**
     * Tenant identity for gym-scoped endpoints. Fails closed when the caller has
     * no tenant context (gym-less platform administrators), so a missing gym
     * can never be silently coerced into another tenant or a 500.
     */
    public static UUID requireGymId() {
        UUID gymId = requirePrincipal().gymId();
        if (gymId == null) {
            throw ApiException.forbidden("TENANT_CONTEXT_REQUIRED",
                    "This action requires a gym account. Platform administrators cannot access gym-scoped data.");
        }
        return gymId;
    }

    public static AuthPrincipal requireSuperAdmin() {
        AuthPrincipal principal = requirePrincipal();
        if (principal.role() != Role.SUPER_ADMIN) {
            throw ApiException.forbidden("FORBIDDEN", "Super administrator access is required");
        }
        return principal;
    }

    public static UUID requireUserId() {
        return requirePrincipal().userId();
    }
}
