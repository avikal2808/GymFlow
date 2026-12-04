package com.gymflow.backend.config;

import com.gymflow.backend.domain.AdminAuditLog;
import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Role;
import com.gymflow.backend.repository.AppUserRepository;
import com.gymflow.backend.repository.RefreshTokenRepository;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Emergency recovery: reactivates one, explicitly identified {@code SUPER_ADMIN}.
 *
 * <p>This is completely separate from {@link PlatformAdminBootstrap}: it has its
 * own flag ({@code gymflow.admin.recovery.enabled}) and its own code path. Like
 * bootstrap it only runs inside the non-web {@code bootstrap} profile.</p>
 *
 * <p>The operation is idempotent and retry-safe. Its steps are:</p>
 * <ol>
 *   <li>resolve the target account by the configured email (never "first admin");</li>
 *   <li>refuse anything that is not already a SUPER_ADMIN — so an OWNER/STAFF
 *       account can never be promoted;</li>
 *   <li>capture the previous {@code active} state;</li>
 *   <li>revoke every refresh token for that account;</li>
 *   <li>advance the administrator access-token generation so every admin access
 *       token issued before this run is rejected (see below);</li>
 *   <li>reactivate the row via a role-guarded update (updates zero rows unless the
 *       row still holds the SUPER_ADMIN role);</li>
 *   <li>write an {@code ADMIN_RECOVERY} audit row with {@code actor_type=SYSTEM}.</li>
 * </ol>
 *
 * <p>A successful recovery and its success-audit row are written in
 * <strong>one application transaction</strong>: if any step fails the whole
 * transaction rolls back, so no false "recovered" marker is ever left behind. A
 * failure is instead recorded by the operational log and a non-zero exit code.
 * (A failed transaction cannot persist an audit row that was written inside that
 * same transaction — hence the log for the failure path.)</p>
 *
 * <p>Access tokens are stateless, so revoking refresh tokens alone cannot stop an
 * admin access token that was issued before the deactivation from being reused
 * once the account is active again. Recovery therefore also advances the
 * account's access-token generation ({@code users.admin_token_version}): every
 * {@code SUPER_ADMIN} token embeds the generation it was issued with, and
 * {@code AdminAccessGuard} rejects a token whose embedded generation no longer
 * matches the stored value. This runs on <em>every</em> recovery execution —
 * including the already-active repeat — so a second run can never resurrect an
 * older token. Only a fresh login (which embeds the new generation) works.
 * OWNER/STAFF tokens never carry the claim and are unaffected.</p>
 */
@Component
@Profile("bootstrap")
@ConditionalOnProperty(prefix = "gymflow.admin.recovery", name = "enabled", havingValue = "true")
public class PlatformAdminRecovery implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PlatformAdminRecovery.class);

    static final String ACTION = "ADMIN_RECOVERY";
    private static final String ACTOR_TYPE = "SYSTEM";
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final GymFlowProperties properties;
    private final AppUserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final EntityManager entityManager;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public PlatformAdminRecovery(GymFlowProperties properties,
                                 AppUserRepository userRepository,
                                 RefreshTokenRepository refreshTokenRepository,
                                 EntityManager entityManager,
                                 PlatformTransactionManager transactionManager,
                                 Clock clock) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.entityManager = entityManager;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        execute();
    }

    /**
     * Runs the recovery exactly once.
     *
     * @return {@link RecoveryResult#RECOVERED} when the account was reactivated,
     *         {@link RecoveryResult#ALREADY_ACTIVE} when it was already active
     *         (safe repeat run)
     * @throws RecoveryException when the target does not exist, is not a
     *         SUPER_ADMIN, or the transaction fails. The exception produces the
     *         non-zero exit code.
     */
    public RecoveryResult execute() {
        String email = requireValidEmail(properties.admin().recovery().email());
        try {
            RecoveryResult result = transactionTemplate.execute(status -> recover(email));
            if (result == null) {
                throw new RecoveryException("Admin recovery did not complete");
            }
            return result;
        } catch (RecoveryException ex) {
            // Operational record of the failed attempt (the rolled-back
            // transaction leaves no audit row behind).
            log.error("Admin recovery attempt FAILED for {}: {}", email, ex.getMessage());
            throw ex;
        }
    }

    private RecoveryResult recover(String email) {
        AppUser target = userRepository.findByEmailIgnoreCase(email).orElseThrow(() ->
                new RecoveryException("no account exists for " + email));

        if (target.getRole() != Role.SUPER_ADMIN) {
            throw new RecoveryException(email + " is a " + target.getRole()
                    + " account; only SUPER_ADMIN accounts can be recovered");
        }

        UUID targetId = target.getId();
        boolean previousActive = target.isActive();
        Instant now = Instant.now(clock);

        int tokensRevoked = refreshTokenRepository.revokeAllForUser(targetId, now);

        // Revoke every admin access token issued before this run by advancing the
        // account's token generation. Done on every execution (including the
        // already-active repeat) so old tokens can never be restored.
        int generationsAdvanced = userRepository.revokeAdminAccessTokens(targetId, Role.SUPER_ADMIN);
        if (generationsAdvanced != 1) {
            throw new RecoveryException("the admin access-token revocation of " + email
                    + " updated " + generationsAdvanced + " rows (expected exactly 1)");
        }

        if (previousActive) {
            audit(email, previousActive, true, tokensRevoked, "none", "ALREADY_ACTIVE", now);
            log.warn("Admin recovery: {} is already active; refresh tokens revoked ({})", email, tokensRevoked);
            return RecoveryResult.ALREADY_ACTIVE;
        }

        int reactivated = userRepository.reactivate(targetId, Role.SUPER_ADMIN);
        if (reactivated != 1) {
            throw new RecoveryException("the role-guarded reactivation of " + email
                    + " updated " + reactivated + " rows (expected exactly 1)");
        }

        audit(email, previousActive, true, tokensRevoked, "reactivate", "RECOVERED", now);
        log.info("Admin recovery: reactivated SUPER_ADMIN {} (refresh tokens revoked: {})",
                email, tokensRevoked);
        return RecoveryResult.RECOVERED;
    }

    private void audit(String email, boolean previousActive, boolean newActive, int tokensRevoked,
                       String step, String result, Instant now) {
        AdminAuditLog entry = new AdminAuditLog();
        entry.setId(UUID.randomUUID());
        entry.setActorUser(null);
        entry.setActorEmail(email);
        entry.setActorType(ACTOR_TYPE);
        entry.setGym(null);
        entry.setAction(ACTION);
        entry.setReason(null);
        // Whitelist of safe scalars only — never a password, hash or token.
        entry.setDetails("{"
                + "\"previousRole\":\"" + Role.SUPER_ADMIN.name() + "\","
                + "\"previousActive\":" + previousActive + ","
                + "\"newActive\":" + newActive + ","
                + "\"tokensRevoked\":" + tokensRevoked + ","
                + "\"adminAccessTokensRevoked\":true,"
                + "\"step\":\"" + step + "\","
                + "\"result\":\"" + result + "\""
                + "}");
        entry.setCreatedAt(now);
        // Insert-only: persist a new row (never merge), so an existing audit row can
        // never be updated through the application.
        entityManager.persist(entry);
    }

    private static String requireValidEmail(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new RecoveryException("Admin recovery requires GYMFLOW_ADMIN_EMAIL identifying the target.");
        }
        String email = raw.trim().toLowerCase(Locale.ROOT);
        if (!EMAIL_PATTERN.matcher(email).matches()) {
            throw new RecoveryException("Admin recovery: GYMFLOW_ADMIN_EMAIL is not a valid email address.");
        }
        return email;
    }

    /** Result of a recovery run. */
    public enum RecoveryResult {
        /** The target SUPER_ADMIN was reactivated. */
        RECOVERED,
        /** The target SUPER_ADMIN was already active; only tokens were revoked. */
        ALREADY_ACTIVE
    }

    /** Raised for every "fail loudly" condition; turns into a non-zero exit code. */
    public static class RecoveryException extends RuntimeException {
        public RecoveryException(String message) {
            super(message);
        }
    }
}
