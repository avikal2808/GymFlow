package com.gymflow.backend;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Boots the real application context against a <strong>real PostgreSQL</strong>
 * database whose schema was produced by the Flyway migrations, with
 * {@code spring.jpa.hibernate.ddl-auto=validate} and {@code spring.flyway.enabled=true}
 * — the exact production pairing.
 *
 * <p>The H2 test profile bypasses Flyway and uses {@code create-drop}, so it can
 * never catch an entity/schema mismatch. This test does: if any JPA entity no
 * longer matches the V1→V2→V3→V4 schema, context startup fails and this test
 * errors before its body runs.</p>
 */
@Testcontainers
@SpringBootTest
class PgHibernateValidationIT {

    // TEMPORARY LOCAL STAND-IN — NOT a confirmed production version.
    // See PgMigrationIT for the rationale; override with -Dpg.image=postgres:<major>-alpine.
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

    /**
     * Points the context at an empty database in the container. Flyway migrates it
     * during startup and Hibernate then validates every entity against the result.
     */
    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) throws SQLException {
        String url = freshDatabase();
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> USER);
        registry.add("spring.datasource.password", () -> PASS);
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    @Test
    void contextStartsOnlyIfEntitiesMatchTheMigratedSchema() {
        // Reaching this body means the context initialised successfully, which
        // requires that Hibernate's `validate` accepted every entity mapping
        // against the schema created by V1 + V2 + V3.
    }

    private static String freshDatabase() throws SQLException {
        String name = "gymflow_validate_" + DB_SEQ.incrementAndGet();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("create database " + name);
        }
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT) + "/" + name;
    }
}
