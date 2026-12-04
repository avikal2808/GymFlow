package com.gymflow.backend.service;

import com.gymflow.backend.domain.AdminAuditLog;
import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.repository.AppUserRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Writes rows to the append-only administrative audit trail (the existing Stage 3
 * {@link AdminAuditLog} entity / {@code admin_audit_log} table).
 *
 * <p><strong>Transaction semantics.</strong> {@link #record} runs with
 * {@link Propagation#REQUIRED}: it joins the caller's transaction and never opens
 * a separate one, so an audit row is only ever committed together with the
 * mutation it describes. If the business mutation rolls back, the audit row rolls
 * back with it. There are no update or delete operations.</p>
 *
 * <p><strong>Append-only, not database-immutable.</strong> Protection is
 * application-level only: no service method or endpoint updates or deletes audit
 * rows. This is deliberately <em>not</em> a database-level immutability guarantee
 * (no trigger/permission is installed, because tests run on H2).</p>
 *
 * <p><strong>Safe details only.</strong> The {@code details} payload is filtered
 * against an explicit whitelist of safe scalar keys, so credentials, password
 * hashes, JWTs, refresh tokens, internal API keys and WhatsApp secrets can never
 * be recorded even if a caller passes them. A small approved subset of keys
 * ({@link #NULLABLE_DETAIL_KEYS} — the grace-period values) may additionally
 * record an explicit JSON {@code null}, so a deliberately cleared value is
 * distinguishable from an absent field.</p>
 */
@Service
public class AdminAuditService {

    public static final String ACTOR_ADMIN = "ADMIN";
    public static final String ACTOR_SYSTEM = "SYSTEM";

    /** Explicit whitelist of the only detail keys that may be persisted. */
    static final Set<String> SAFE_DETAIL_KEYS = Set.of(
            "previousStatus", "newStatus",
            "previousTier", "newTier",
            "previousGraceEndsAt", "newGraceEndsAt", "suspensionReason",
            "activeMemberLimit", "activeMembers",
            "targetUserId", "targetEmail");

    /**
     * Approved keys whose {@code null} value is recorded explicitly as a JSON
     * {@code null} (e.g. a grace period that has just been cleared). Every other
     * approved key drops a {@code null} value, so unrelated audit rows are never
     * padded with incidental nulls, and an intentionally recorded null is
     * distinguishable from an absent/unapproved field.
     */
    static final Set<String> NULLABLE_DETAIL_KEYS = Set.of(
            "previousGraceEndsAt", "newGraceEndsAt");

    private static final int MAX_REASON_LENGTH = 500;
    private static final int MAX_DETAILS_LENGTH = 4000;

    private final EntityManager entityManager;
    private final AppUserRepository userRepository;
    private final Clock clock;

    public AdminAuditService(EntityManager entityManager,
                             AppUserRepository userRepository,
                             Clock clock) {
        this.entityManager = entityManager;
        this.userRepository = userRepository;
        this.clock = clock;
    }

    /**
     * Who performed a mutation. Built from the security context (authenticated
     * SUPER_ADMIN) or explicitly as {@code SYSTEM} for internal automation — never
     * from a request body.
     */
    public record Actor(String type, UUID userId, String email) {

        public static Actor system() {
            return new Actor(ACTOR_SYSTEM, null, null);
        }

        public static Actor admin(UUID userId, String email) {
            return new Actor(ACTOR_ADMIN, userId, email);
        }
    }

    /**
     * Appends one audit row in the caller's transaction. This must be the last
     * statement of the mutating method.
     *
     * @param actor   attribution ({@code ADMIN} with the operator identity, or {@code SYSTEM})
     * @param gym     the tenant the mutation applies to
     * @param action  short action code (max 60 chars in the schema)
     * @param reason  optional human reason (truncated to 500 chars)
     * @param details optional whitelisted safe scalars (never secrets)
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public void record(Actor actor, Gym gym, String action, String reason, Map<String, ?> details) {
        AdminAuditLog entry = new AdminAuditLog();
        entry.setId(UUID.randomUUID());
        entry.setActorUser(resolveActorUser(actor));
        entry.setActorEmail(actor.email());
        entry.setActorType(actor.type());
        entry.setGym(gym);
        entry.setAction(action);
        entry.setReason(truncate(reason, MAX_REASON_LENGTH));
        entry.setDetails(whitelistedDetails(details));
        entry.setCreatedAt(Instant.now(clock));
        // Insert-only: persist a new row. Never merge, so an existing audit row can
        // never be updated through the application.
        entityManager.persist(entry);
    }

    private AppUser resolveActorUser(Actor actor) {
        if (actor.userId() == null) {
            return null;
        }
        return userRepository.findById(actor.userId()).orElse(null);
    }

    private String whitelistedDetails(Map<String, ?> details) {
        if (details == null || details.isEmpty()) {
            return null;
        }
        StringBuilder json = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, ?> entry : details.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            // Only explicitly whitelisted keys may be persisted at all. A null value is
            // additionally dropped unless the key is approved to record a JSON null, so
            // an intentionally recorded null is distinguishable from an absent field.
            if (!SAFE_DETAIL_KEYS.contains(key)) {
                continue;
            }
            if (value == null && !NULLABLE_DETAIL_KEYS.contains(key)) {
                continue;
            }
            if (!first) {
                json.append(',');
            }
            first = false;
            json.append('"').append(key).append("\":");
            if (value == null) {
                json.append("null");
            } else if (value instanceof Number) {
                json.append(value);
            } else {
                json.append('"').append(escape(String.valueOf(value))).append('"');
            }
        }
        if (first) {
            return null;
        }
        json.append('}');
        return truncate(json.toString(), MAX_DETAILS_LENGTH);
    }

    private static String escape(String value) {
        StringBuilder escaped = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (c < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) c));
                    } else {
                        escaped.append(c);
                    }
                }
            }
        }
        return escaped.toString();
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
