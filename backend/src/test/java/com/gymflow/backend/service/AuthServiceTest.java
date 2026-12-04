package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.config.GymFlowProperties;
import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.RefreshToken;
import com.gymflow.backend.domain.Role;
import com.gymflow.backend.repository.AppUserRepository;
import com.gymflow.backend.repository.RefreshTokenRepository;
import com.gymflow.backend.security.JwtService;
import com.gymflow.backend.web.dto.AuthDtos;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit-level checks for authentication rules that are awkward to isolate through
 * HTTP: disabled accounts, revoked refresh tokens and rotation semantics.
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private AppUserRepository userRepository;
    @Mock
    private RefreshTokenRepository refreshTokenRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private JwtService jwtService;

    private AuthService authService;
    private AppUser user;

    @BeforeEach
    void setUp() {
        GymFlowProperties properties = new GymFlowProperties(
                "Asia/Kolkata",
                new GymFlowProperties.Jwt("test-secret-key-that-is-long-enough-1", "gymflow",
                        Duration.ofMinutes(30), Duration.ofDays(30)),
                new GymFlowProperties.Internal("internal-key"),
                new GymFlowProperties.Whatsapp("verify", "secret",
                        new BigDecimal("0.85"), new BigDecimal("50.00"), false),
                new GymFlowProperties.Cors(List.of("http://localhost:5173")),
                new GymFlowProperties.Seed(false),
                null);
        authService = new AuthService(userRepository, refreshTokenRepository, passwordEncoder, jwtService,
                properties);

        Gym gym = new Gym();
        gym.setName("Test Gym");

        user = new AppUser();
        user.setGym(gym);
        user.setName("Owner");
        user.setEmail("owner@example.com");
        user.setPasswordHash("bcrypt-hash");
        user.setRole(Role.OWNER);
        user.setActive(true);
    }

    @Test
    void loginReturnsAccessAndRefreshTokensForValidCredentials() {
        when(userRepository.findByEmailIgnoreCase("owner@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Password123!", "bcrypt-hash")).thenReturn(true);
        when(jwtService.issueAccessToken(user))
                .thenReturn(new JwtService.IssuedToken("access-token", Instant.now().plusSeconds(1800), 1800));
        when(jwtService.accessTokenTtlSeconds()).thenReturn(1800L);

        AuthDtos.AuthResponse response = authService.login(
                new AuthDtos.LoginRequest("Owner@Example.com", "Password123!"));

        assertThat(response.accessToken()).isEqualTo("access-token");
        assertThat(response.refreshToken()).isNotBlank();
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.expiresIn()).isEqualTo(1800);
        assertThat(response.user().email()).isEqualTo("owner@example.com");
        assertThat(user.getLastLoginAt()).isNotNull();

        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(captor.capture());
        assertThat(captor.getValue().getTokenHash()).hasSize(64);
        assertThat(captor.getValue().getExpiresAt()).isAfter(Instant.now());
    }

    @Test
    void loginRejectsWrongPassword() {
        when(userRepository.findByEmailIgnoreCase("owner@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong", "bcrypt-hash")).thenReturn(false);

        ApiException exception = catchThrowableOfType(
                () -> authService.login(new AuthDtos.LoginRequest("owner@example.com", "wrong")),
                ApiException.class);

        assertThat(exception.code()).isEqualTo("INVALID_CREDENTIALS");
        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    void loginRejectsDisabledAccount() {
        user.setActive(false);
        when(userRepository.findByEmailIgnoreCase(anyString())).thenReturn(Optional.of(user));

        ApiException exception = catchThrowableOfType(
                () -> authService.login(new AuthDtos.LoginRequest("owner@example.com", "Password123!")),
                ApiException.class);

        assertThat(exception.code()).isEqualTo("ACCOUNT_DISABLED");
        verify(passwordEncoder, never()).matches(anyString(), anyString());
    }

    @Test
    void refreshRejectsRevokedToken() {
        RefreshToken token = new RefreshToken();
        token.setUser(user);
        token.setExpiresAt(Instant.now().plusSeconds(3600));
        token.setRevokedAt(Instant.now().minusSeconds(60));
        when(refreshTokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(token));

        ApiException exception = catchThrowableOfType(
                () -> authService.refresh(new AuthDtos.RefreshTokenRequest("raw-token")),
                ApiException.class);

        assertThat(exception.code()).isEqualTo("INVALID_REFRESH_TOKEN");
    }

    @Test
    void refreshRotatesTheTokenAndRevokesTheOldOne() {
        RefreshToken token = new RefreshToken();
        token.setUser(user);
        token.setExpiresAt(Instant.now().plusSeconds(3600));
        when(refreshTokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(token));
        when(jwtService.issueAccessToken(user))
                .thenReturn(new JwtService.IssuedToken("new-access", Instant.now().plusSeconds(1800), 1800));
        when(jwtService.accessTokenTtlSeconds()).thenReturn(1800L);

        AuthDtos.AuthResponse response = authService.refresh(
                new AuthDtos.RefreshTokenRequest("raw-token"));

        assertThat(response.accessToken()).isEqualTo("new-access");
        assertThat(response.refreshToken()).isNotBlank();
        assertThat(token.getRevokedAt()).isNotNull();
        verify(refreshTokenRepository, times(2)).save(any(RefreshToken.class));
    }

    @Test
    void refreshRejectsUnknownTokenWithoutLeakingDetails() {
        when(refreshTokenRepository.findByTokenHash(anyString())).thenReturn(Optional.empty());

        ApiException exception = catchThrowableOfType(
                () -> authService.refresh(new AuthDtos.RefreshTokenRequest("unknown")),
                ApiException.class);

        assertThat(exception.code()).isEqualTo("INVALID_REFRESH_TOKEN");
        assertThat(exception.getMessage()).doesNotContain("unknown");
    }

    @Test
    void refreshRejectsExpiredToken() {
        RefreshToken token = new RefreshToken();
        token.setUser(user);
        token.setExpiresAt(Instant.now().minusSeconds(60));
        when(refreshTokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(token));

        ApiException exception = catchThrowableOfType(
                () -> authService.refresh(new AuthDtos.RefreshTokenRequest("raw-token")),
                ApiException.class);

        assertThat(exception.code()).isEqualTo("REFRESH_TOKEN_EXPIRED");
    }
}
