package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Role;
import com.gymflow.backend.repository.AppUserRepository;
import com.gymflow.backend.repository.RefreshTokenRepository;
import com.gymflow.backend.security.AuthPrincipal;
import com.gymflow.backend.security.SecurityUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Platform-administrator account administration.
 *
 * <p>Deactivation is the only mutation. It is deliberately strict:</p>
 * <ul>
 *   <li>an administrator cannot deactivate their own account
 *       ({@code 409 SELF_DEACTIVATION_FORBIDDEN});</li>
 *   <li>only an existing {@code SUPER_ADMIN} can be the target — any other id,
 *       including a gym OWNER/STAFF id, returns {@code 404 ADMIN_NOT_FOUND} so
 *       ordinary accounts are never revealed or touched;</li>
 *   <li>every refresh token for the target is revoked <em>and</em> the target's
 *       access-token generation is advanced, so access tokens that are still
 *       cryptographically valid are rejected by {@link
 *       com.gymflow.backend.security.AdminAccessGuard} on the next request;</li>
 *   <li>the change and its audit row are written in one transaction.</li>
 * </ul>
 *
 * <p>There is no endpoint that creates or promotes administrators: accounts are
 * provisioned only by the out-of-band {@code bootstrap} profile.</p>
 */
@Service
public class AdminAccountService {

    public static final String ACTION_ADMIN_DEACTIVATED = "ADMIN_DEACTIVATED";

    private final AppUserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final AdminAuditService auditService;
    private final Clock clock;

    public AdminAccountService(AppUserRepository userRepository,
                               RefreshTokenRepository refreshTokenRepository,
                               AdminAuditService auditService,
                               Clock clock) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional
    public void deactivate(UUID userId) {
        AuthPrincipal actor = SecurityUtils.requireSuperAdmin();
        if (actor.userId().equals(userId)) {
            throw ApiException.conflict("SELF_DEACTIVATION_FORBIDDEN",
                    "You cannot deactivate your own administrator account");
        }

        AppUser target = userRepository.findById(userId)
                .filter(user -> user.getRole() == Role.SUPER_ADMIN)
                .orElseThrow(() -> ApiException.notFound("ADMIN_NOT_FOUND", "Administrator account not found"));

        Instant now = Instant.now(clock);
        target.setActive(false);
        userRepository.saveAndFlush(target);
        refreshTokenRepository.revokeAllForUser(userId, now);
        // Advance the revocation generation so an unexpired access token issued
        // before this call is rejected on its next /api/admin/** request.
        userRepository.revokeAdminAccessTokens(userId, Role.SUPER_ADMIN);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("targetUserId", userId.toString());
        details.put("targetEmail", target.getEmail());
        auditService.record(AdminAuditService.Actor.admin(actor.userId(), actor.email()),
                null, ACTION_ADMIN_DEACTIVATED, null, details);
    }
}
