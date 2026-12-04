package com.gymflow.backend.security;

import com.gymflow.backend.domain.Role;

import java.util.UUID;

/**
 * Authenticated owner/staff identity extracted from the JWT. The gym id lives
 * here and is never read from a request body or query string for user requests.
 *
 * <p>{@code adminTokenVersion} is the revocation generation carried by
 * {@code SUPER_ADMIN} access tokens (the {@code atv} claim). It is {@code 0} for
 * OWNER/STAFF tokens, which never carry the claim.</p>
 */
public record AuthPrincipal(UUID userId, UUID gymId, Role role, String email, String name,
                            long adminTokenVersion) {
}
