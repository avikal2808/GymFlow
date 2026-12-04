package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.config.GymFlowProperties;
import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.RefreshToken;
import com.gymflow.backend.repository.AppUserRepository;
import com.gymflow.backend.repository.RefreshTokenRepository;
import com.gymflow.backend.security.AuthPrincipal;
import com.gymflow.backend.security.JwtService;
import com.gymflow.backend.security.SecurityUtils;
import com.gymflow.backend.web.dto.AuthDtos;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

@Service
public class AuthService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final AppUserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final GymFlowProperties properties;

    public AuthService(AppUserRepository userRepository,
                       RefreshTokenRepository refreshTokenRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       GymFlowProperties properties) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.properties = properties;
    }

    @Transactional
    public AuthDtos.AuthResponse login(AuthDtos.LoginRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        AppUser user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> invalidCredentials());

        if (!user.isActive()) {
            throw ApiException.unauthorized("ACCOUNT_DISABLED", "This account has been disabled");
        }
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw invalidCredentials();
        }
        user.setLastLoginAt(Instant.now());
        userRepository.save(user);

        return issue(user, newRefreshToken(user));
    }

    @Transactional
    public AuthDtos.AuthResponse refresh(AuthDtos.RefreshTokenRequest request) {
        String hash = hash(request.refreshToken());
        RefreshToken stored = refreshTokenRepository.findByTokenHash(hash)
                .orElseThrow(() -> ApiException.unauthorized("INVALID_REFRESH_TOKEN",
                        "The refresh token is invalid or has already been used"));

        Instant now = Instant.now();
        if (stored.getRevokedAt() != null) {
            throw ApiException.unauthorized("INVALID_REFRESH_TOKEN",
                    "The refresh token has already been used. Please sign in again.");
        }
        if (!stored.getExpiresAt().isAfter(now)) {
            throw ApiException.unauthorized("REFRESH_TOKEN_EXPIRED",
                    "The refresh token has expired. Please sign in again.");
        }
        AppUser user = stored.getUser();
        if (!user.isActive()) {
            throw ApiException.unauthorized("ACCOUNT_DISABLED", "This account has been disabled");
        }

        stored.setRevokedAt(now);
        refreshTokenRepository.save(stored);
        return issue(user, newRefreshToken(user));
    }

    @Transactional
    public void logout(AuthDtos.RefreshTokenRequest request) {
        refreshTokenRepository.findByTokenHash(hash(request.refreshToken())).ifPresent(token -> {
            if (token.getRevokedAt() == null) {
                token.setRevokedAt(Instant.now());
                refreshTokenRepository.save(token);
            }
        });
    }

    @Transactional(readOnly = true)
    public AuthDtos.MeResponse me() {
        AuthPrincipal principal = SecurityUtils.requirePrincipal();
        AppUser user = userRepository.findWithGymById(principal.userId())
                .orElseThrow(() -> ApiException.unauthorized("UNAUTHENTICATED", "Account no longer exists"));
        return new AuthDtos.MeResponse(
                new AuthDtos.UserSummary(user.getId(), user.getName(), user.getEmail(), user.getRole().name()),
                gymSummary(user));
    }

    @Transactional
    public void changePassword(AuthDtos.ChangePasswordRequest request) {
        AppUser user = userRepository.findByEmailIgnoreCase(SecurityUtils.requirePrincipal().email())
                .orElseThrow(() -> ApiException.unauthorized("UNAUTHENTICATED", "Account no longer exists"));

        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw ApiException.badRequest("INVALID_CURRENT_PASSWORD", "The current password is incorrect");
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw ApiException.badRequest("PASSWORD_UNCHANGED",
                    "The new password must be different from the current password");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
        refreshTokenRepository.revokeAllForUser(user.getId(), Instant.now());
    }

    private AuthDtos.AuthResponse issue(AppUser user, String refreshToken) {
        JwtService.IssuedToken access = jwtService.issueAccessToken(user);
        return new AuthDtos.AuthResponse(
                access.value(),
                refreshToken,
                "Bearer",
                jwtService.accessTokenTtlSeconds(),
                new AuthDtos.UserSummary(user.getId(), user.getName(), user.getEmail(), user.getRole().name()),
                gymSummary(user));
    }

    /**
     * Gym-less platform administrators have no tenant, so the gym summary is
     * {@code null} rather than an object built from a missing gym.
     */
    private static AuthDtos.GymSummary gymSummary(AppUser user) {
        Gym gym = user.getGym();
        if (gym == null) {
            return null;
        }
        return new AuthDtos.GymSummary(gym.getId(), gym.getName(), gym.getTier().name(),
                gym.getSubscriptionStatus().name());
    }

    private String newRefreshToken(AppUser user) {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        RefreshToken token = new RefreshToken();
        token.setUser(user);
        token.setTokenHash(hash(raw));
        token.setExpiresAt(Instant.now().plus(properties.jwt().refreshTokenTtl()));
        refreshTokenRepository.save(token);
        return raw;
    }

    private static String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }

    private static ApiException invalidCredentials() {
        return ApiException.unauthorized("INVALID_CREDENTIALS", "Incorrect email or password");
    }
}
