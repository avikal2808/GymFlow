package com.gymflow.backend.security;

import com.gymflow.backend.domain.Role;

import java.util.UUID;

/**
 * Authenticated owner/staff identity extracted from the JWT. The gym id lives
 * here and is never read from a request body or query string for user requests.
 */
public record AuthPrincipal(UUID userId, UUID gymId, Role role, String email, String name) {
}
