package com.gymflow.backend;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.gymflow.backend.config.GymFlowProperties;
import com.gymflow.backend.config.PlatformAdminBootstrap;
import com.gymflow.backend.config.PlatformAdminRecovery;
import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Gym;
import com.gymflow.backend.domain.Role;
import com.gymflow.backend.repository.AppUserRepository;
import com.gymflow.backend.repository.GymRepository;
import com.gymflow.backend.seed.DemoDataSeeder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Behaviour of {@link PlatformAdminBootstrap} on a <strong>real PostgreSQL</strong>
 * instance.
 *
 * <p>PostgreSQL is required (not H2) because the concurrent-duplicate guard uses a
 * transaction-scoped {@code pg_advisory_xact_lock}, and because the read-then-create
 * race must be observed under PostgreSQL's READ COMMITTED isolation.</p>
 *
 * <p>The job is never registered in this context (the {@code bootstrap} profile is
 * not active), so every test drives it explicitly — exactly how the operator would
 * run it as a one-off job.</p>
 */
@Testcontainers
@SpringBootTest
class PlatformAdminBootstrapIT {

    // TEMPORARY LOCAL STAND-IN — NOT a confirmed production version. See PgMigrationIT;
    // override with -Dpg.image=postgres:<major>-alpine.
    private static final String PG_IMAGE = System.getProperty("pg.image", "postgres:17-alpine");

    private static final String USER = "gymflow";
    private static final String PASS = "gymflow";

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse(PG_IMAGE))
                    .withDatabaseName("gymflow")
                    .withUsername(USER)
                    .withPassword(PASS);

    private static final AtomicInteger DB_SEQ = new AtomicInteger();

    private static final String EMAIL = "first-admin@example.com";
    private static final String STRONG_PASSWORD = "Str0ng-Admin-Pass!";
    private static final String BCRYPT_REGEX = "^\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{53}$";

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
    private ApplicationContext context;
    @Autowired
    private AppUserRepository userRepository;
    @Autowired
    private GymRepository gymRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private GymFlowProperties properties;

    @BeforeEach
    void resetDatabase() {
        jdbcTemplate.execute("delete from refresh_tokens");
        jdbcTemplate.execute("delete from admin_audit_log");
        jdbcTemplate.execute("delete from users");
        jdbcTemplate.execute("delete from gyms");
    }

    // --------------------------------------------------------------- behaviour

    @Test
    void createsTheInitialSuperAdminWhenNoneExists() {
        PlatformAdminBootstrap.BootstrapResult result = bootstrap(EMAIL, STRONG_PASSWORD, null).execute();

        assertThat(result).isEqualTo(PlatformAdminBootstrap.BootstrapResult.CREATED);
        AppUser admin = userRepository.findByEmailIgnoreCase(EMAIL).orElseThrow();
        assertThat(admin.getRole()).isEqualTo(Role.SUPER_ADMIN);
        assertThat(admin.isActive()).isTrue();
        assertThat(admin.getGym()).isNull();
        assertThat(admin.getPasswordHash()).matches(BCRYPT_REGEX);
        assertThat(passwordEncoder.matches(STRONG_PASSWORD, admin.getPasswordHash())).isTrue();
    }

    @Test
    void isANoOpWhenAnActiveSuperAdminAlreadyExists() {
        assertThat(bootstrap(EMAIL, STRONG_PASSWORD, null).execute())
                .isEqualTo(PlatformAdminBootstrap.BootstrapResult.CREATED);

        // Same email: the configured account is already an active SUPER_ADMIN.
        assertThat(bootstrap(EMAIL, STRONG_PASSWORD, null).execute())
                .isEqualTo(PlatformAdminBootstrap.BootstrapResult.NO_OP);

        // A different email: an active SUPER_ADMIN already exists platform-wide.
        assertThat(bootstrap("another-admin@example.com", STRONG_PASSWORD, null).execute())
                .isEqualTo(PlatformAdminBootstrap.BootstrapResult.NO_OP);

        assertThat(superAdminCount()).isEqualTo(1);
        assertThat(userRepository.existsByEmailIgnoreCase("another-admin@example.com")).isFalse();
    }

    @Test
    void refusesAnOwnerEmailCollisionWithoutChangingTheOwner() {
        AppUser owner = createTenantUser(Role.OWNER, EMAIL, true);
        String originalHash = owner.getPasswordHash();

        assertThatThrownBy(() -> bootstrap(EMAIL, STRONG_PASSWORD, null).execute())
                .isInstanceOf(PlatformAdminBootstrap.BootstrapException.class);

        AppUser unchanged = userRepository.findById(owner.getId()).orElseThrow();
        assertThat(unchanged.getRole()).isEqualTo(Role.OWNER);
        assertThat(unchanged.isActive()).isTrue();
        assertThat(unchanged.getPasswordHash()).isEqualTo(originalHash);
    }

    @Test
    void refusesAStaffEmailCollisionWithoutChangingTheStaff() {
        AppUser staff = createTenantUser(Role.STAFF, EMAIL, true);
        String originalHash = staff.getPasswordHash();

        assertThatThrownBy(() -> bootstrap(EMAIL, STRONG_PASSWORD, null).execute())
                .isInstanceOf(PlatformAdminBootstrap.BootstrapException.class);

        AppUser unchanged = userRepository.findById(staff.getId()).orElseThrow();
        assertThat(unchanged.getRole()).isEqualTo(Role.STAFF);
        assertThat(unchanged.isActive()).isTrue();
        assertThat(unchanged.getPasswordHash()).isEqualTo(originalHash);
    }

    @Test
    void refusesWhenTheConfiguredEmailIsAnInactiveSuperAdmin() {
        AppUser inactive = createSuperAdmin(EMAIL, false);

        assertThatThrownBy(() -> bootstrap(EMAIL, STRONG_PASSWORD, null).execute())
                .isInstanceOf(PlatformAdminBootstrap.BootstrapException.class);

        // It must not be reactivated by the normal bootstrap path.
        assertThat(userRepository.findById(inactive.getId()).orElseThrow().isActive()).isFalse();
    }

    @Test
    void refusesWhenEverySuperAdminIsInactive() {
        AppUser inactive = createSuperAdmin("dormant-admin@example.com", false);

        assertThatThrownBy(() -> bootstrap(EMAIL, STRONG_PASSWORD, null).execute())
                .isInstanceOf(PlatformAdminBootstrap.BootstrapException.class);

        assertThat(userRepository.existsByEmailIgnoreCase(EMAIL)).isFalse();
        assertThat(userRepository.findById(inactive.getId()).orElseThrow().isActive()).isFalse();
        assertThat(superAdminCount()).isEqualTo(1);
    }

    @Test
    void usesTheProvidedPasswordHashWhenBothFormsArePresent() {
        String providedHash = passwordEncoder.encode("SomeOther-Admin-Pass1!");

        assertThat(bootstrap(EMAIL, "Different-Pass1!x", providedHash).execute())
                .isEqualTo(PlatformAdminBootstrap.BootstrapResult.CREATED);

        AppUser admin = userRepository.findByEmailIgnoreCase(EMAIL).orElseThrow();
        assertThat(admin.getPasswordHash()).isEqualTo(providedHash);
        assertThat(passwordEncoder.matches("SomeOther-Admin-Pass1!", admin.getPasswordHash())).isTrue();
        assertThat(passwordEncoder.matches("Different-Pass1!x", admin.getPasswordHash())).isFalse();
    }

    @Test
    void rejectsMissingOrInvalidCredentials() {
        assertThatThrownBy(() -> bootstrap(null, STRONG_PASSWORD, null).execute())
                .isInstanceOf(PlatformAdminBootstrap.BootstrapException.class);
        assertThatThrownBy(() -> bootstrap("   ", STRONG_PASSWORD, null).execute())
                .isInstanceOf(PlatformAdminBootstrap.BootstrapException.class);
        assertThatThrownBy(() -> bootstrap("not-an-email", STRONG_PASSWORD, null).execute())
                .isInstanceOf(PlatformAdminBootstrap.BootstrapException.class);
        assertThatThrownBy(() -> bootstrap(EMAIL, null, null).execute())
                .isInstanceOf(PlatformAdminBootstrap.BootstrapException.class);
        assertThatThrownBy(() -> bootstrap(EMAIL, "", null).execute())
                .isInstanceOf(PlatformAdminBootstrap.BootstrapException.class);
        assertThatThrownBy(() -> bootstrap(EMAIL, null, "not-a-bcrypt-hash").execute())
                .isInstanceOf(PlatformAdminBootstrap.BootstrapException.class);
        assertThatThrownBy(() -> bootstrap(EMAIL, "Short1!", null).execute())
                .isInstanceOf(PlatformAdminBootstrap.BootstrapException.class);
        assertThatThrownBy(() -> bootstrap(EMAIL, "alllowercase123!", null).execute())
                .isInstanceOf(PlatformAdminBootstrap.BootstrapException.class);
        assertThatThrownBy(() -> bootstrap(EMAIL, "Password123!", null).execute())
                .isInstanceOf(PlatformAdminBootstrap.BootstrapException.class);

        assertThat(superAdminCount()).isZero();
    }

    @Test
    void concurrentAttemptsCreateExactlyOneAdministrator() throws Exception {
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<PlatformAdminBootstrap.BootstrapResult>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return bootstrap(EMAIL, STRONG_PASSWORD, null).execute();
                }));
            }
            start.countDown();

            long created = 0;
            long noOps = 0;
            for (Future<PlatformAdminBootstrap.BootstrapResult> future : futures) {
                PlatformAdminBootstrap.BootstrapResult result = future.get(30, TimeUnit.SECONDS);
                if (result == PlatformAdminBootstrap.BootstrapResult.CREATED) {
                    created++;
                } else {
                    noOps++;
                }
            }

            assertThat(created).isEqualTo(1);
            assertThat(noOps).isEqualTo(threads - 1);
            assertThat(superAdminCount()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void neverLogsThePasswordOrItsHash() {
        Logger logger = (Logger) LoggerFactory.getLogger(PlatformAdminBootstrap.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        String captured;
        try {
            bootstrap(EMAIL, STRONG_PASSWORD, null).execute();
        } finally {
            logger.detachAppender(appender);
        }
        String hash = userRepository.findByEmailIgnoreCase(EMAIL).orElseThrow().getPasswordHash();
        captured = appender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .collect(Collectors.joining("\n"));

        assertThat(captured).contains(EMAIL);
        assertThat(captured).doesNotContain(STRONG_PASSWORD);
        assertThat(captured).doesNotContain(hash);
        assertThat(captured).doesNotContain("$2a$");
        assertThat(captured).doesNotContain("$2b$");
        assertThat(captured).doesNotContain("$2y$");
    }

    @Test
    void isNeverRegisteredInAnOrdinaryWebContext() {
        // This is a normal web-service context (no "bootstrap" profile): the one-off
        // job must not exist, so it can never run automatically during web startup.
        assertThat(context).isInstanceOf(WebApplicationContext.class);
        assertThat(context.getBeanNamesForType(PlatformAdminBootstrap.class)).isEmpty();
        assertThat(context.getBeanNamesForType(PlatformAdminRecovery.class)).isEmpty();
    }

    @Test
    void demoSeedingIsNotEnabledInTheDefaultProfile() {
        assertThat(properties.seed().enabled()).isFalse();
        assertThat(context.getBeanNamesForType(DemoDataSeeder.class)).isEmpty();
    }

    // ---------------------------------------------------------------- helpers

    private PlatformAdminBootstrap bootstrap(String email, String password, String passwordHash) {
        GymFlowProperties configured = new GymFlowProperties(
                properties.timezone(),
                properties.jwt(),
                properties.internal(),
                properties.whatsapp(),
                properties.cors(),
                properties.seed(),
                new GymFlowProperties.Admin(
                        new GymFlowProperties.Admin.Bootstrap(true, email, password, passwordHash),
                        new GymFlowProperties.Admin.Recovery(false, null)));
        return new PlatformAdminBootstrap(configured, userRepository, passwordEncoder, jdbcTemplate, transactionManager);
    }

    private AppUser createSuperAdmin(String email, boolean active) {
        AppUser admin = new AppUser();
        admin.setName("Platform Administrator");
        admin.setEmail(email);
        admin.setPasswordHash(passwordEncoder.encode(STRONG_PASSWORD));
        admin.setRole(Role.SUPER_ADMIN);
        admin.setActive(active);
        admin.setGym(null);
        return userRepository.saveAndFlush(admin);
    }

    private AppUser createTenantUser(Role role, String email, boolean active) {
        Gym gym = new Gym();
        gym.setName("Collision Gym");
        gym.setOwnerName("Owner");
        gymRepository.saveAndFlush(gym);

        AppUser user = new AppUser();
        user.setGym(gym);
        user.setName(role.name() + " User");
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(STRONG_PASSWORD));
        user.setRole(role);
        user.setActive(active);
        return userRepository.saveAndFlush(user);
    }

    private long superAdminCount() {
        return userRepository.findAll().stream().filter(u -> u.getRole() == Role.SUPER_ADMIN).count();
    }

    private static String freshDatabase() throws SQLException {
        String name = "gymflow_bootstrap_" + DB_SEQ.incrementAndGet();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("create database " + name);
        }
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT) + "/" + name;
    }
}
