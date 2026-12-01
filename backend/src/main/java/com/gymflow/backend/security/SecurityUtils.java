package com.gymflow.backend.security;

import com.gymflow.backend.common.ApiException;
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

    public static UUID requireGymId() {
        return requirePrincipal().gymId();
    }

    public static UUID requireUserId() {
        return requirePrincipal().userId();
    }
}
