package com.gymflow.backend;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Proves the Flyway migrations (V1 → V2 → V3 → V4 → V5) on a <strong>real PostgreSQL</strong>
 * instance. The H2 test profile bypasses Flyway entirely
 * ({@code spring.flyway.enabled=false}, {@code ddl-auto=create-drop}), so this is
 * the only place the migration SQL itself is exercised.
 *
 * <p>Every test runs against its own freshly created database inside one
 * container, so partial-migration (upgrade) tests cannot interfere with others.</p>
 */
@Testcontainers
class PgMigrationIT {

    // TEMPORARY LOCAL STAND-IN — NOT a confirmed production version.
    // The repository's only machine-readable pin is docker-compose.yml
    // (postgres:17-alpine); docs claim "PostgreSQL 18" but that is prose, not
    // configuration. The production (Render) server_version is unverified.
    // Override with -Dpg.image=postgres:<major>-alpine once it is read.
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

    // ------------------------------------------------------------------ P1

    @Test
    void freshMigrateAppliesAllMigrationsAndCreatesExpectedSchema() throws Exception {
        String url = freshDatabase();

        MigrateResult result = flyway(url).migrate();

        assertEquals(5, result.migrationsExecuted, "V1, V2, V3, V4 and V5 must be applied");
        assertEquals(5, queryInt(url, "select count(*) from flyway_schema_history"),
                "flyway_schema_history must record exactly five migrations");

        assertTrue(columnIsNullable(url, "users", "gym_id"), "users.gym_id must be nullable after V3");
        assertTrue(constraintExists(url, "users", "chk_users_role_gym"), "role<->gym CHECK must exist");
        assertTrue(columnExists(url, "users", "admin_token_version"),
                "users.admin_token_version must exist after V4");
        assertTrue(columnExists(url, "gyms", "suspension_reason"), "gyms.suspension_reason must exist");
        assertTrue(columnExists(url, "gyms", "suspended_at"), "gyms.suspended_at must exist");
        assertTrue(tableExists(url, "admin_audit_log"), "admin_audit_log must exist");

        // V5 performance indexes.
        assertTrue(indexExists(url, "gyms", "ix_gyms_created_at"),
                "V5 must create ix_gyms_created_at");
        assertTrue(indexExists(url, "notification_logs", "ix_notifications_failed_created"),
                "V5 must create ix_notifications_failed_created");
        assertTrue(indexDefinition(url, "ix_notifications_failed_created").contains("WHERE"),
                "ix_notifications_failed_created must be a partial index (status = 'FAILED')");
    }

    @Test
    void v5IndexesAreAbsentBeforeV5AndPresentAfter() throws Exception {
        String url = freshDatabase();

        // Apply V1–V4 only: the two performance indexes must not exist yet.
        flyway(url, "4").migrate();
        assertFalse(indexExists(url, "gyms", "ix_gyms_created_at"),
                "ix_gyms_created_at is a V5 addition");
        assertFalse(indexExists(url, "notification_logs", "ix_notifications_failed_created"),
                "ix_notifications_failed_created is a V5 addition");

        // Apply V5: both indexes must appear and the migration must be idempotent-safe.
        MigrateResult result = flyway(url).migrate();
        assertEquals(1, result.migrationsExecuted, "only V5 remains to be applied");
        assertTrue(indexExists(url, "gyms", "ix_gyms_created_at"));
        assertTrue(indexExists(url, "notification_logs", "ix_notifications_failed_created"));
    }

    // ------------------------------------------------------------------ P2

    @Test
    void upgradePreservesExistingOwnerAndStaffRows() throws Exception {
        String url = freshDatabase();

        // Apply ONLY V1, then seed realistic tenant rows.
        flyway(url, "1").migrate();
        UUID gymId = insertGym(url, "Legacy Gym");
        insertUser(url, gymId, "OWNER", uniqueEmail("owner"));
        insertUser(url, gymId, "STAFF", uniqueEmail("staff"));
        assertEquals(2, queryInt(url, "select count(*) from users"), "seeded two users");

        // Apply the remaining migrations (V2, V3, V4, V5).
        flyway(url).migrate();

        assertEquals(2, queryInt(url, "select count(*) from users"), "existing users must survive V3");
        assertEquals(2, queryInt(url,
                "select count(*) from users where role in ('OWNER','STAFF') and gym_id is not null"),
                "both seeded tenant users must still satisfy the new invariant");
        assertTrue(constraintExists(url, "users", "chk_users_role_gym"));
    }

    // -------------------------------------------------------------- P3, P4

    @Test
    void validTenantAndPlatformAccountsAreAccepted() throws Exception {
        String url = migratedDatabase();
        UUID gymId = insertGym(url, "Active Gym");

        insertUser(url, gymId, "OWNER", uniqueEmail("owner"));   // P3
        insertUser(url, gymId, "STAFF", uniqueEmail("staff"));   // P3
        insertUser(url, null, "SUPER_ADMIN", uniqueEmail("admin")); // P4

        assertEquals(3, queryInt(url, "select count(*) from users"));
    }

    // -------------------------------------------------------------- P5, P6

    @Test
    void ownerWithoutGymIsRejected() throws Exception {
        String url = migratedDatabase();

        SQLException ex = assertThrows(SQLException.class,
                () -> insertUser(url, null, "OWNER", uniqueEmail("owner")));
        assertTrue(ex.getMessage().contains("chk_users_role_gym"),
                "expected chk_users_role_gym violation, got: " + ex.getMessage());
    }

    @Test
    void superAdminWithGymIsRejected() throws Exception {
        String url = migratedDatabase();
        UUID gymId = insertGym(url, "Some Gym");

        SQLException ex = assertThrows(SQLException.class,
                () -> insertUser(url, gymId, "SUPER_ADMIN", uniqueEmail("admin")));
        assertTrue(ex.getMessage().contains("chk_users_role_gym"),
                "expected chk_users_role_gym violation, got: " + ex.getMessage());
    }

    // ------------------------------------------------------------------ P7

    @Test
    void unknownRoleIsRejected() throws Exception {
        String url = migratedDatabase();
        UUID gymId = insertGym(url, "Some Gym");

        // 'ADMIN' violates both chk_users_role (domain) and chk_users_role_gym;
        // either report proves the row is rejected, so only the shared prefix is asserted.
        SQLException ex = assertThrows(SQLException.class,
                () -> insertUser(url, gymId, "ADMIN", uniqueEmail("admin")));
        assertTrue(ex.getMessage().contains("chk_users_role"),
                "expected a role CHECK violation, got: " + ex.getMessage());
    }

    // ------------------------------------------------------------------ P9

    @Test
    void flywayValidatePassesAfterMigrate() throws Exception {
        String url = freshDatabase();
        Flyway flyway = flyway(url);
        flyway.migrate();

        // Throws FlywayValidateException on checksum drift, missing/extra migrations.
        flyway.validate();
    }

    // ------------------------------------------------------------- helpers

    private static Flyway flyway(String url) {
        return Flyway.configure()
                .dataSource(url, USER, PASS)
                .locations("classpath:db/migration")
                .load();
    }

    private static Flyway flyway(String url, String target) {
        return Flyway.configure()
                .dataSource(url, USER, PASS)
                .locations("classpath:db/migration")
                .target(target)
                .load();
    }

    /** Creates a brand-new database in the container and returns its JDBC URL. */
    private static String freshDatabase() throws SQLException {
        String name = "gymflow_mig_" + DB_SEQ.incrementAndGet();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("create database " + name);
        }
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT) + "/" + name;
    }

    /** Fresh database with V1→V2→V3 already applied. */
    private static String migratedDatabase() throws SQLException {
        String url = freshDatabase();
        flyway(url).migrate();
        return url;
    }

    private static UUID insertGym(String url, String name) throws SQLException {
        UUID id = UUID.randomUUID();
        String sql = "insert into gyms (id, name, owner_name, tier, subscription_status, "
                + "active_member_limit, created_at, updated_at) values (?, ?, ?, ?, ?, ?, now(), now())";
        try (Connection connection = DriverManager.getConnection(url, USER, PASS);
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setObject(1, id);
            ps.setString(2, name);
            ps.setString(3, "Owner");
            ps.setString(4, "STARTER");
            ps.setString(5, "TRIAL");
            ps.setInt(6, 100);
            ps.executeUpdate();
        }
        return id;
    }

    private static void insertUser(String url, UUID gymId, String role, String email) throws SQLException {
        String sql = "insert into users (id, gym_id, name, email, password_hash, role, created_at, updated_at) "
                + "values (?, ?, ?, ?, ?, ?, now(), now())";
        try (Connection connection = DriverManager.getConnection(url, USER, PASS);
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setObject(1, UUID.randomUUID());
            if (gymId == null) {
                ps.setNull(2, Types.OTHER);
            } else {
                ps.setObject(2, gymId);
            }
            ps.setString(3, "User");
            ps.setString(4, email);
            ps.setString(5, "$2a$10$0000000000000000000000000000000000000000000000000000");
            ps.setString(6, role);
            ps.executeUpdate();
        }
    }

    private static int queryInt(String url, String sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection(url, USER, PASS);
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static boolean tableExists(String url, String table) throws SQLException {
        return queryInt(url, "select count(*) from information_schema.tables "
                + "where table_schema = 'public' and table_name = '" + table + "'") > 0;
    }

    private static boolean columnExists(String url, String table, String column) throws SQLException {
        return queryInt(url, "select count(*) from information_schema.columns "
                + "where table_schema = 'public' and table_name = '" + table
                + "' and column_name = '" + column + "'") > 0;
    }

    private static boolean columnIsNullable(String url, String table, String column) throws SQLException {
        return queryInt(url, "select count(*) from information_schema.columns "
                + "where table_schema = 'public' and table_name = '" + table
                + "' and column_name = '" + column + "' and is_nullable = 'YES'") > 0;
    }

    private static boolean constraintExists(String url, String table, String constraint) throws SQLException {
        return queryInt(url, "select count(*) from information_schema.table_constraints "
                + "where table_schema = 'public' and table_name = '" + table
                + "' and constraint_name = '" + constraint + "'") > 0;
    }

    private static boolean indexExists(String url, String table, String index) throws SQLException {
        return queryInt(url, "select count(*) from pg_indexes "
                + "where schemaname = 'public' and tablename = '" + table
                + "' and indexname = '" + index + "'") > 0;
    }

    private static String indexDefinition(String url, String index) throws SQLException {
        try (Connection connection = DriverManager.getConnection(url, USER, PASS);
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("select indexdef from pg_indexes "
                     + "where schemaname = 'public' and indexname = '" + index + "'")) {
            return rs.next() ? rs.getString(1) : "";
        }
    }

    private static String uniqueEmail(String label) {
        return label + "-" + UUID.randomUUID() + "@example.com";
    }
}
