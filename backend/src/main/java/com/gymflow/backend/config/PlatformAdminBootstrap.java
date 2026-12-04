package com.gymflow.backend.config;

import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Role;
import com.gymflow.backend.repository.AppUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * One-off, non-web job that creates the <strong>very first</strong> platform
 * administrator ({@code SUPER_ADMIN}).
 *
 * <p>It is opt-in twice over: the dedicated {@code bootstrap} Spring profile must
 * be active (which also sets {@code spring.main.web-application-type: none} and
 * {@code gymflow.seed.enabled=false}) and {@code gymflow.admin.bootstrap.enabled}
 * must be {@code true}. Consequently it can never run during ordinary
 * web-service startup.</p>
 *
 * <p>It is deliberately conservative — the hard prohibitions are enforced by
 * construction:</p>
 * <ul>
 *   <li>it never changes an existing account's role or email;</li>
 *   <li>it never reactivates an account (an inactive SUPER_ADMIN must go through
 *       the separate recovery procedure);</li>
 *   <li>it never resets an existing password;</li>
 *   <li>it never logs a password or password hash.</li>
 * </ul>
 *
 * <p>Concurrency is handled by a Postgres transaction-scoped advisory lock
 * ({@code pg_advisory_xact_lock}) around the read-then-create, with the
 * {@code ux_users_email} unique constraint as the final race guard. This job only
 * ever runs against PostgreSQL.</p>
 */
@Component
@Profile("bootstrap")
@ConditionalOnProperty(prefix = "gymflow.admin.bootstrap", name = "enabled", havingValue = "true")
public class PlatformAdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PlatformAdminBootstrap.class);

    /**
     * Fixed key for {@code pg_advisory_xact_lock}. The lock is scoped to the
     * surrounding transaction and released when that transaction ends.
     */
    static final long ADVISORY_LOCK_KEY = 7_917_314_159_265_358_331L;

    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern BCRYPT_PATTERN = Pattern.compile("^\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{53}$");

    private static final int MIN_PASSWORD_LENGTH = 12;
    private static final Set<String> WEAK_PASSWORDS = Set.of(
            "password", "password1", "password123", "password123!",
            "changeme", "changeme123", "admin", "admin123", "administrator",
            "gymflow", "gymflow123", "letmein", "qwerty123", "welcome123");

    private final GymFlowProperties properties;
    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;

    public PlatformAdminBootstrap(GymFlowProperties properties,
                                  AppUserRepository userRepository,
                                  PasswordEncoder passwordEncoder,
                                  JdbcTemplate jdbcTemplate,
                                  PlatformTransactionManager transactionManager) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public void run(ApplicationArguments args) {
        // The throw from execute() aborts startup, which BackendApplication.main
        // turns into a non-zero process exit code.
        execute();
    }

    /**
     * Runs the bootstrap exactly once.
     *
     * @return {@link BootstrapResult#CREATED} when a new administrator was
     *         inserted, {@link BootstrapResult#NO_OP} when an active administrator
     *         already exists
     * @throws BootstrapException when the configured email collides with an
     *         existing account, when every administrator is inactive, or when the
     *         supplied credentials are missing or invalid. The exception is what
     *         produces the non-zero exit code.
     */
    public BootstrapResult execute() {
        GymFlowProperties.Admin.Bootstrap config = properties.admin().bootstrap();
        String email = requireValidEmail(config.email());
        String passwordHash = resolvePasswordHash(email, config);

        BootstrapResult result = transactionTemplate.execute(status -> createIfAbsent(email, passwordHash));
        if (result == null) {
            throw new BootstrapException("Admin bootstrap did not complete");
        }
        return result;
    }

    private BootstrapResult createIfAbsent(String email, String passwordHash) {
        // Serialise concurrent attempts. Released when this transaction commits.
        jdbcTemplate.execute("select pg_advisory_xact_lock(" + ADVISORY_LOCK_KEY + ")");

        AppUser existing = userRepository.findByEmailIgnoreCase(email).orElse(null);
        if (existing != null) {
            if (existing.getRole() != Role.SUPER_ADMIN) {
                throw new BootstrapException("Admin bootstrap refused: " + email + " already belongs to a "
                        + existing.getRole() + " account. Refusing to change an existing account.");
            }
            if (existing.isActive()) {
                log.warn("Admin bootstrap: no-op, an active SUPER_ADMIN already exists ({})", email);
                return BootstrapResult.NO_OP;
            }
            throw new BootstrapException("Admin bootstrap refused: " + email
                    + " is an inactive SUPER_ADMIN. Use the emergency recovery procedure instead.");
        }

        if (userRepository.existsByRoleAndActiveTrue(Role.SUPER_ADMIN)) {
            log.warn("Admin bootstrap: no-op, an active SUPER_ADMIN already exists");
            return BootstrapResult.NO_OP;
        }
        if (userRepository.existsByRole(Role.SUPER_ADMIN)) {
            throw new BootstrapException(
                    "Admin bootstrap refused: every SUPER_ADMIN account is inactive. "
                            + "Use the emergency recovery procedure instead.");
        }

        AppUser admin = new AppUser();
        admin.setName("Platform Administrator");
        admin.setEmail(email);
        admin.setPasswordHash(passwordHash);
        admin.setRole(Role.SUPER_ADMIN);
        admin.setActive(true);
        admin.setGym(null);
        userRepository.saveAndFlush(admin);

        log.info("Admin bootstrap: created the initial SUPER_ADMIN ({})", email);
        return BootstrapResult.CREATED;
    }

    private static String requireValidEmail(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BootstrapException("Admin bootstrap requires GYMFLOW_ADMIN_EMAIL.");
        }
        String email = raw.trim().toLowerCase(Locale.ROOT);
        if (!EMAIL_PATTERN.matcher(email).matches()) {
            throw new BootstrapException("Admin bootstrap: GYMFLOW_ADMIN_EMAIL is not a valid email address.");
        }
        return email;
    }

    private String resolvePasswordHash(String email, GymFlowProperties.Admin.Bootstrap config) {
        String hash = trimToNull(config.passwordHash());
        if (hash != null) {
            if (!BCRYPT_PATTERN.matcher(hash).matches()) {
                throw new BootstrapException(
                        "Admin bootstrap: GYMFLOW_ADMIN_PASSWORD_HASH must be a BCrypt hash.");
            }
            return hash;
        }

        String password = config.password();
        if (password == null || password.isBlank()) {
            throw new BootstrapException("Admin bootstrap requires GYMFLOW_ADMIN_PASSWORD_HASH (preferred) "
                    + "or GYMFLOW_ADMIN_PASSWORD.");
        }
        validatePassword(password, email);
        return passwordEncoder.encode(password);
    }

    private static void validatePassword(String password, String email) {
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new BootstrapException("Admin bootstrap: the password must be at least "
                    + MIN_PASSWORD_LENGTH + " characters long.");
        }
        boolean upper = false;
        boolean lower = false;
        boolean digit = false;
        boolean symbol = false;
        for (char c : password.toCharArray()) {
            if (Character.isUpperCase(c)) {
                upper = true;
            } else if (Character.isLowerCase(c)) {
                lower = true;
            } else if (Character.isDigit(c)) {
                digit = true;
            } else {
                symbol = true;
            }
        }
        if (!(upper && lower && digit && symbol)) {
            throw new BootstrapException(
                    "Admin bootstrap: the password must contain upper case, lower case, a digit and a symbol.");
        }
        if (password.equalsIgnoreCase(email)) {
            throw new BootstrapException("Admin bootstrap: the password must not equal the administrator email.");
        }
        if (WEAK_PASSWORDS.contains(password.toLowerCase(Locale.ROOT))) {
            throw new BootstrapException("Admin bootstrap: the password is a well-known placeholder value.");
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** Result of a bootstrap run. */
    public enum BootstrapResult {
        /** A new platform administrator was inserted. */
        CREATED,
        /** An active platform administrator already existed; nothing was changed. */
        NO_OP
    }

    /** Raised for every "fail loudly" condition; turns into a non-zero exit code. */
    public static class BootstrapException extends RuntimeException {
        public BootstrapException(String message) {
            super(message);
        }
    }
}
