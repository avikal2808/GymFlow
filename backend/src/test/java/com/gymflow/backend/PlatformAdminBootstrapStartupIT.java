package com.gymflow.backend;

import com.gymflow.backend.config.PlatformAdminBootstrap;
import com.gymflow.backend.domain.AppUser;
import com.gymflow.backend.domain.Role;
import com.gymflow.backend.repository.AppUserRepository;
import com.gymflow.backend.seed.DemoDataSeeder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the <strong>non-web, opt-in</strong> bootstrap actually runs as a one-off
 * job: the {@code bootstrap} profile is active, the job is enabled, and the
 * application starts, creates the first administrator and exits — without starting
 * an HTTP server and without demo seeding.
 *
 * <p>Real PostgreSQL is used because the job takes its advisory lock with
 * {@code pg_advisory_xact_lock}.</p>
 */
@Testcontainers
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "gymflow.admin.bootstrap.enabled=true",
                "gymflow.admin.bootstrap.email=bootstrap-startup@example.com",
                "gymflow.admin.bootstrap.password=B00tstr4p-Pass!"
        })
@ActiveProfiles("bootstrap")
class PlatformAdminBootstrapStartupIT {

    private static final String PG_IMAGE = System.getProperty("pg.image", "postgres:17-alpine");
    private static final String USER = "gymflow";
    private static final String PASS = "gymflow";
    private static final String EMAIL = "bootstrap-startup@example.com";
    private static final String PASSWORD = "B00tstr4p-Pass!";
    private static final String BCRYPT_REGEX = "^\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{53}$";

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
    private ApplicationContext context;
    @Autowired
    private Environment environment;
    @Autowired
    private AppUserRepository userRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void createsTheFirstAdministratorOnStartupWithABcryptHash() {
        assertThat(context.getBeanNamesForType(PlatformAdminBootstrap.class)).isNotEmpty();

        List<AppUser> admins = userRepository.findAll().stream()
                .filter(u -> u.getRole() == Role.SUPER_ADMIN)
                .toList();
        assertThat(admins).hasSize(1);
        AppUser admin = admins.get(0);
        assertThat(admin.getEmail()).isEqualTo(EMAIL);
        assertThat(admin.isActive()).isTrue();
        assertThat(admin.getGym()).isNull();
        assertThat(admin.getPasswordHash()).matches(BCRYPT_REGEX);
        assertThat(passwordEncoder.matches(PASSWORD, admin.getPasswordHash())).isTrue();
    }

    @Test
    void doesNotStartAnHttpServer() {
        assertThat(context).isNotInstanceOf(WebApplicationContext.class);
        assertThat(environment.getProperty("spring.main.web-application-type")).isEqualTo("none");
    }

    @Test
    void keepsDemoSeedingDisabled() {
        assertThat(environment.getProperty("gymflow.seed.enabled", Boolean.class)).isFalse();
        assertThat(context.getBeanNamesForType(DemoDataSeeder.class)).isEmpty();
    }

    private static String freshDatabase() throws SQLException {
        String name = "gymflow_bootstartup_" + DB_SEQ.incrementAndGet();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("create database " + name);
        }
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT) + "/" + name;
    }
}
