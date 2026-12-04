package com.gymflow.backend;

import com.gymflow.backend.config.GymFlowProperties;
import com.gymflow.backend.config.PlatformAdminBootstrap;
import com.gymflow.backend.config.PlatformAdminRecovery;
import com.gymflow.backend.config.RequestIdFilter;
import com.gymflow.backend.domain.AdminAuditLog;
import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.RefreshToken;
import com.gymflow.backend.domain.Role;
import com.gymflow.backend.repository.AdminAuditLogRepository;
import com.gymflow.backend.repository.AppUserRepository;
import com.gymflow.backend.repository.GymRepository;
import com.gymflow.backend.repository.RefreshTokenRepository;
import com.gymflow.backend.security.WebhookSignatureFilter;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Emergency-recovery behaviour of {@link PlatformAdminRecovery} on a
 * <strong>real PostgreSQL</strong> instance.
 *
 * <p>PostgreSQL is required so the reactivation, refresh-token revocation and the
 * success-audit row are all exercised against the same transactional database the
 * production job targets — the audit row is written inside the recovery
 * transaction.</p>
 *
 * <p>The job is never registered in this context (the {@code bootstrap} profile is
 * not active), so every test drives it explicitly.</p>
 */
@Testcontainers
@SpringBootTest
class PlatformAdminRecoveryIT {

    private static final String PG_IMAGE = System.getProperty("pg.image", "postgres:17-alpine");
    private static final String USER = "gymflow";
    private static final String PASS = "gymflow";
    private static final String ACTION = "ADMIN_RECOVERY";
    private static final String EMAIL = "recover-me@example.com";
    private static final String PASSWORD = "Password123!";

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse(PG_IMAGE))
                    .withDatabaseName("gymflow")
                    .withUsername(USER)
                    .withPassword(PASS);

    private static final AtomicInteger DB_SEQ = new AtomicInteger();

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) throws SQLException {
        String url = freshDatabase();
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> USER);
        registry.add("spring.datasource.password", () -> PASS);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private ApplicationContext context;
    @Autowired
    private RequestIdFilter requestIdFilter;
    @Autowired
    private WebhookSignatureFilter webhookSignatureFilter;
    @Autowired
    private AppUserRepository userRepository;
    @Autowired
    private GymRepository gymRepository;
    @Autowired
    private RefreshTokenRepository refreshTokenRepository;
    @Autowired
    private AdminAuditLogRepository auditLogRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private GymFlowProperties properties;
    @Autowired
    private Clock clock;
    @Autowired
    private EntityManager entityManager;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("delete from refresh_tokens");
        jdbcTemplate.execute("delete from admin_audit_log");
        jdbcTemplate.execute("delete from users");
        jdbcTemplate.execute("delete from gyms");

        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .addFilters(requestIdFilter, webhookSignatureFilter)
                .apply(springSecurity())
                .build();
    }

    // --------------------------------------------------------------- reactivation

    @Test
    void reactivatesTheExplicitlySelectedInactiveSuperAdminAndAuditsIt() {
        AppUser admin = createSuperAdmin(EMAIL, false);

        assertThat(recovery(EMAIL).execute()).isEqualTo(PlatformAdminRecovery.RecoveryResult.RECOVERED);

        assertThat(userRepository.findById(admin.getId()).orElseThrow().isActive()).isTrue();

        List<AdminAuditLog> audits = auditLogRepository.findByActionOrderByCreatedAtDesc(ACTION);
        assertThat(audits).hasSize(1);
        AdminAuditLog entry = audits.get(0);
        assertThat(entry.getAction()).isEqualTo(ACTION);
        assertThat(entry.getActorType()).isEqualTo("SYSTEM");
        assertThat(entry.getActorEmail()).isEqualTo(EMAIL);
        assertThat(entry.getActorUser()).isNull();
        assertThat(entry.getGym()).isNull();
        assertThat(entry.getCreatedAt()).isNotNull();
        assertThat(entry.getDetails())
                .contains("\"previousActive\":false")
                .contains("\"newActive\":true")
                .contains("\"result\":\"RECOVERED\"");
    }

    @Test
    void recoveryIsRepeatableAndIdempotent() {
        createSuperAdmin(EMAIL, false);

        assertThat(recovery(EMAIL).execute()).isEqualTo(PlatformAdminRecovery.RecoveryResult.RECOVERED);
        assertThat(recovery(EMAIL).execute()).isEqualTo(PlatformAdminRecovery.RecoveryResult.ALREADY_ACTIVE);

        assertThat(userRepository.findByEmailIgnoreCase(EMAIL).orElseThrow().isActive()).isTrue();
        assertThat(auditLogRepository.findByActionOrderByCreatedAtDesc(ACTION)).hasSize(2);
    }

    // --------------------------------------------------------------- role guards

    @Test
    void refusesToPromoteOrRecoverAnOwner() {
        AppUser owner = createTenantUser(Role.OWNER, EMAIL, false);

        assertThatThrownBy(() -> recovery(EMAIL).execute())
                .isInstanceOf(PlatformAdminRecovery.RecoveryException.class);

        AppUser unchanged = userRepository.findById(owner.getId()).orElseThrow();
        assertThat(unchanged.getRole()).isEqualTo(Role.OWNER);
        assertThat(unchanged.isActive()).isFalse();
        assertThat(auditLogRepository.findByActionOrderByCreatedAtDesc(ACTION)).isEmpty();
    }

    @Test
    void refusesToPromoteOrRecoverStaff() {
        AppUser staff = createTenantUser(Role.STAFF, EMAIL, false);

        assertThatThrownBy(() -> recovery(EMAIL).execute())
                .isInstanceOf(PlatformAdminRecovery.RecoveryException.class);

        AppUser unchanged = userRepository.findById(staff.getId()).orElseThrow();
        assertThat(unchanged.getRole()).isEqualTo(Role.STAFF);
        assertThat(unchanged.isActive()).isFalse();
        assertThat(auditLogRepository.findByActionOrderByCreatedAtDesc(ACTION)).isEmpty();
    }

    // ---------------------------------------------------------- refresh token purge

    @Test
    void revokesAllRefreshTokensForTheRecoveredAdministrator() {
        AppUser admin = createSuperAdmin(EMAIL, false);
        refreshTokenRepository.saveAndFlush(token(admin, "hash-alpha"));
        refreshTokenRepository.saveAndFlush(token(admin, "hash-beta"));

        assertThat(recovery(EMAIL).execute()).isEqualTo(PlatformAdminRecovery.RecoveryResult.RECOVERED);

        assertThat(refreshTokenRepository.findByTokenHash("hash-alpha").orElseThrow().getRevokedAt())
                .isNotNull();
        assertThat(refreshTokenRepository.findByTokenHash("hash-beta").orElseThrow().getRevokedAt())
                .isNotNull();
    }

    // --------------------------------------------------------- guard integration

    @Test
    void recoveryRevokesAdminAccessTokensIssuedBeforeItAndOnlyAFreshLoginWorks() throws Exception {
        createSuperAdmin(EMAIL, true);

        // (1) Admin login issues access token A and refresh token A.
        MvcResult login = loginRequest();
        String tokenA = JsonPath.read(login.getResponse().getContentAsString(), "$.accessToken");
        String refreshA = JsonPath.read(login.getResponse().getContentAsString(), "$.refreshToken");

        // Token A works while the account is active (no admin controller yet → 404).
        mockMvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isNotFound());

        // (2) Deactivate: a still-valid access token must be rejected immediately,
        // because the guard re-checks the account on every request.
        AppUser toDisable = userRepository.findByEmailIgnoreCase(EMAIL).orElseThrow();
        toDisable.setActive(false);
        userRepository.saveAndFlush(toDisable);

        mockMvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));

        // (3) Recovery reactivates the account AND revokes access tokens issued before it.
        assertThat(recovery(EMAIL).execute()).isEqualTo(PlatformAdminRecovery.RecoveryResult.RECOVERED);

        // Token A must STILL be rejected: the account is active again and still a
        // SUPER_ADMIN, so only the revocation generation can stop it.
        mockMvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_REVOKED"));

        // (6) The pre-recovery refresh token remains invalid.
        mockMvc.perform(post("/api/auth/refresh")
                        .contentType("application/json")
                        .content("{\"refreshToken\":\"" + refreshA + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));

        // (4) A fresh login issues a new access token B with the advanced generation.
        MvcResult relogin = loginRequest();
        String tokenB = JsonPath.read(relogin.getResponse().getContentAsString(), "$.accessToken");
        assertThat(tokenB).isNotEqualTo(tokenA);

        // (5) Token B clears the guard (404, not 401).
        mockMvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());
    }

    @Test
    void repeatedRecoveryNeverRestoresPreRecoveryAdminAccessTokens() throws Exception {
        createSuperAdmin(EMAIL, true);

        MvcResult login = loginRequest();
        String tokenA = JsonPath.read(login.getResponse().getContentAsString(), "$.accessToken");

        AppUser toDisable = userRepository.findByEmailIgnoreCase(EMAIL).orElseThrow();
        toDisable.setActive(false);
        userRepository.saveAndFlush(toDisable);

        assertThat(recovery(EMAIL).execute()).isEqualTo(PlatformAdminRecovery.RecoveryResult.RECOVERED);
        assertThat(recovery(EMAIL).execute()).isEqualTo(PlatformAdminRecovery.RecoveryResult.ALREADY_ACTIVE);
        assertThat(recovery(EMAIL).execute()).isEqualTo(PlatformAdminRecovery.RecoveryResult.ALREADY_ACTIVE);

        // The original token must not be resurrected by the later (already-active) runs.
        mockMvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_REVOKED"));
    }

    // ------------------------------------------------------------ failure safety

    @Test
    void failsWhenTheTargetEmailDoesNotExist() {
        assertThatThrownBy(() -> recovery("ghost@example.com").execute())
                .isInstanceOf(PlatformAdminRecovery.RecoveryException.class);
        assertThat(auditLogRepository.findByActionOrderByCreatedAtDesc(ACTION)).isEmpty();
    }

    @Test
    void failsForAnInvalidOrMissingTargetEmail() {
        assertThatThrownBy(() -> recovery("not-an-email").execute())
                .isInstanceOf(PlatformAdminRecovery.RecoveryException.class);
        assertThatThrownBy(() -> recovery("   ").execute())
                .isInstanceOf(PlatformAdminRecovery.RecoveryException.class);
        assertThatThrownBy(() -> recovery(null).execute())
                .isInstanceOf(PlatformAdminRecovery.RecoveryException.class);
        assertThat(auditLogRepository.findByActionOrderByCreatedAtDesc(ACTION)).isEmpty();
    }

    @Test
    void runnerPropagatesFailuresSoTheProcessExitsNonZero() {
        createTenantUser(Role.OWNER, EMAIL, false);

        assertThatThrownBy(() -> recovery(EMAIL).run(new DefaultApplicationArguments(new String[0])))
                .isInstanceOf(PlatformAdminRecovery.RecoveryException.class);

        // A successful run does not throw (the process then exits 0).
        AppUser admin = createSuperAdmin("ok-" + EMAIL, false);
        assertThat(admin.isActive()).isFalse();
        recovery("ok-" + EMAIL).run(new DefaultApplicationArguments(new String[0]));
        assertThat(userRepository.findByEmailIgnoreCase("ok-" + EMAIL).orElseThrow().isActive()).isTrue();
    }

    @Test
    void isNeverRegisteredInAnOrdinaryWebContext() {
        assertThat(context.getBeanNamesForType(PlatformAdminRecovery.class)).isEmpty();
        assertThat(context.getBeanNamesForType(PlatformAdminBootstrap.class)).isEmpty();
    }

    // ---------------------------------------------------------------- helpers

    private PlatformAdminRecovery recovery(String email) {
        GymFlowProperties configured = new GymFlowProperties(
                properties.timezone(),
                properties.jwt(),
                properties.internal(),
                properties.whatsapp(),
                properties.cors(),
                properties.seed(),
                new GymFlowProperties.Admin(
                        new GymFlowProperties.Admin.Bootstrap(false, null, null, null),
                        new GymFlowProperties.Admin.Recovery(true, email)));
        return new PlatformAdminRecovery(configured, userRepository, refreshTokenRepository,
                entityManager, transactionManager, clock);
    }

    private AppUser createSuperAdmin(String email, boolean active) {
        AppUser admin = new AppUser();
        admin.setName("Platform Administrator");
        admin.setEmail(email);
        admin.setPasswordHash(passwordEncoder.encode(PASSWORD));
        admin.setRole(Role.SUPER_ADMIN);
        admin.setActive(active);
        admin.setGym(null);
        return userRepository.saveAndFlush(admin);
    }

    private AppUser createTenantUser(Role role, String email, boolean active) {
        Gym gym = new Gym();
        gym.setName("Recovery Gym");
        gym.setOwnerName("Owner");
        gymRepository.saveAndFlush(gym);

        AppUser user = new AppUser();
        user.setGym(gym);
        user.setName(role.name() + " User");
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user.setRole(role);
        user.setActive(active);
        return userRepository.saveAndFlush(user);
    }

    private RefreshToken token(AppUser user, String hash) {
        RefreshToken token = new RefreshToken();
        token.setUser(user);
        token.setTokenHash(hash);
        token.setExpiresAt(Instant.now().plusSeconds(3600));
        token.setRevokedAt(null);
        return token;
    }

    private MvcResult loginRequest() throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                        .contentType("application/json")
                        .content("{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
    }

    private static String freshDatabase() throws SQLException {
        String name = "gymflow_recovery_" + DB_SEQ.incrementAndGet();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("create database " + name);
        }
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT) + "/" + name;
    }
}
