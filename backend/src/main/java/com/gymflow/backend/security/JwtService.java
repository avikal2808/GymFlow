package com.gymflow.backend.security;

import com.gymflow.backend.config.GymFlowProperties;
import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Role;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * Issues and verifies HS256 access tokens. The token carries the user id, gym id
 * and role; the gym claim is the only tenant identity trusted by the API.
 */
@Service
public class JwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);
    private static final int MIN_SECRET_BYTES = 32;

    private final SecretKey key;
    private final GymFlowProperties.Jwt config;

    public JwtService(GymFlowProperties properties) {
        this.config = properties.jwt();
        String secret = config.secret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "gymflow.jwt.secret must be at least " + MIN_SECRET_BYTES + " bytes; set JWT_SECRET");
        }
        if (secret.startsWith("gymflow-development")) {
            log.warn("Using the development JWT secret. Set JWT_SECRET before deploying to production.");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public IssuedToken issueAccessToken(AppUser user) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(config.accessTokenTtl());
        var builder = Jwts.builder()
                .subject(user.getId().toString())
                .claim("role", user.getRole().name())
                .claim("email", user.getEmail())
                .claim("name", user.getName())
                .issuer(config.issuer())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .id(UUID.randomUUID().toString());
        // Gym-less platform administrators carry no tenant claim at all. The
        // gid claim is the only trusted tenant identity, so its absence must be
        // explicit rather than a null value.
        if (user.getGym() != null) {
            builder.claim("gid", user.getGym().getId().toString());
        }
        // Administrative access tokens carry the revocation generation so
        // AdminAccessGuard can reject tokens issued before a recovery. OWNER/STAFF
        // tokens never carry the claim, so their payloads are byte-for-byte
        // unchanged.
        if (user.getRole() == Role.SUPER_ADMIN) {
            builder.claim("atv", user.getAdminTokenVersion());
        }
        String token = builder.signWith(key).compact();
        return new IssuedToken(token, expiresAt, Duration.between(now, expiresAt).toSeconds());
    }

    public AuthPrincipal parse(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(config.issuer())
                .clockSkewSeconds(30)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        Role role = Role.valueOf(claims.get("role", String.class));
        return new AuthPrincipal(
                UUID.fromString(claims.getSubject()),
                parseGymId(claims.get("gid", String.class)),
                role,
                claims.get("email", String.class),
                claims.get("name", String.class),
                parseAdminTokenVersion(role, claims.get("atv")));
    }

    /**
     * The {@code atv} claim is present only on {@code SUPER_ADMIN} tokens. A
     * missing or non-numeric value is treated as generation {@code 0} — matching
     * the column default — so a legacy admin token issued before this claim
     * existed is not accidentally rejected (it is still rejected as soon as the
     * account's generation is advanced by a recovery).
     */
    private static long parseAdminTokenVersion(Role role, Object raw) {
        if (role != Role.SUPER_ADMIN) {
            return 0L;
        }
        if (raw instanceof Number number) {
            return number.longValue();
        }
        return 0L;
    }

    /**
     * The gid claim is optional: gym-less administrators have no tenant. A
     * missing, blank or non-UUID value is treated as "no tenant context" so a
     * malformed claim can never surface as an unexpected HTTP 500 — tenant
     * scoping instead fails closed downstream in {@code SecurityUtils}.
     */
    private static UUID parseGymId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            log.warn("Ignoring malformed gid claim in access token");
            return null;
        }
    }

    public long accessTokenTtlSeconds() {
        return config.accessTokenTtl().toSeconds();
    }

    public record IssuedToken(String value, Instant expiresAt, long expiresInSeconds) {
    }
}
