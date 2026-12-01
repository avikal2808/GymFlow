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
        String token = Jwts.builder()
                .subject(user.getId().toString())
                .claim("gid", user.getGym().getId().toString())
                .claim("role", user.getRole().name())
                .claim("email", user.getEmail())
                .claim("name", user.getName())
                .issuer(config.issuer())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .id(UUID.randomUUID().toString())
                .signWith(key)
                .compact();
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
        return new AuthPrincipal(
                UUID.fromString(claims.getSubject()),
                UUID.fromString(claims.get("gid", String.class)),
                Role.valueOf(claims.get("role", String.class)),
                claims.get("email", String.class),
                claims.get("name", String.class));
    }

    public long accessTokenTtlSeconds() {
        return config.accessTokenTtl().toSeconds();
    }

    public record IssuedToken(String value, Instant expiresAt, long expiresInSeconds) {
    }
}
