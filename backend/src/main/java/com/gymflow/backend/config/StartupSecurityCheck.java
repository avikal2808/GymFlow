package com.gymflow.backend.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Guards against development placeholders reaching a production deployment.
 *
 * <p>Outside production the application still starts (so local development stays
 * frictionless) but logs a warning for each placeholder. When the {@code prod} or
 * {@code production} profile is active the check is fatal: the application
 * refuses to start rather than run with a well-known signing key or shared
 * secret.</p>
 */
@Component
public class StartupSecurityCheck implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StartupSecurityCheck.class);

    private final GymFlowProperties properties;
    private final Environment environment;

    public StartupSecurityCheck(GymFlowProperties properties, Environment environment) {
        this.properties = properties;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<String> problems = new ArrayList<>();

        if (isPlaceholder(properties.jwt().secret(), "gymflow-development-secret-key")) {
            problems.add("JWT_SECRET is a placeholder. Set a 32+ character random value.");
        }
        if (isPlaceholder(properties.internal().apiKey(), "dev-internal-key")) {
            problems.add("INTERNAL_API_KEY is using a development default. Set a strong random value.");
        }
        if (isPlaceholder(properties.whatsapp().appSecret(), "gymflow-dev")) {
            problems.add("WHATSAPP_APP_SECRET is using a development default. Signed webhook verification is only "
                    + "safe when this matches your Meta app secret.");
        }
        if (isPlaceholder(properties.whatsapp().verifyToken(), "gymflow-dev")) {
            problems.add("WHATSAPP_VERIFY_TOKEN is using a development default. Set the token configured in Meta.");
        }

        if (problems.isEmpty()) {
            return;
        }

        boolean production = environment.acceptsProfiles(Profiles.of("prod", "production"));
        if (production) {
            throw new IllegalStateException(
                    "Refusing to start with placeholder secrets while the 'prod' profile is active:\n - "
                            + String.join("\n - ", problems)
                            + "\nSet the corresponding environment variables before deploying.");
        }
        problems.forEach(problem -> log.warn(problem));
    }

    private static boolean isPlaceholder(String value, String marker) {
        return value == null || value.isBlank() || value.startsWith(marker) || value.startsWith("change-me");
    }
}
