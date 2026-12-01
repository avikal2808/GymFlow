package com.gymflow.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

/**
 * Typed application configuration. All values can be overridden through the
 * environment variables documented in the README.
 */
@ConfigurationProperties(prefix = "gymflow")
public record GymFlowProperties(
        String timezone,
        Jwt jwt,
        Internal internal,
        Whatsapp whatsapp,
        Cors cors,
        Seed seed
) {

    public GymFlowProperties {
        if (timezone == null || timezone.isBlank()) {
            timezone = "Asia/Kolkata";
        }
        if (jwt == null) {
            jwt = new Jwt(null, "gymflow", Duration.ofMinutes(30), Duration.ofDays(30));
        }
        if (internal == null) {
            internal = new Internal(null);
        }
        if (whatsapp == null) {
            whatsapp = new Whatsapp(null, null, new BigDecimal("0.85"), new BigDecimal("50.00"), false);
        }
        if (cors == null) {
            cors = new Cors(List.of());
        }
        if (seed == null) {
            seed = new Seed(false);
        }
    }

    public record Jwt(String secret, String issuer, Duration accessTokenTtl, Duration refreshTokenTtl) {
    }

    public record Internal(String apiKey) {
    }

    public record Whatsapp(String verifyToken, String appSecret, BigDecimal messageCost,
                           BigDecimal walletLowBalanceThreshold, boolean paidMessagingEnabled) {
    }

    public record Cors(List<String> allowedOrigins) {
    }

    public record Seed(boolean enabled) {
    }
}
