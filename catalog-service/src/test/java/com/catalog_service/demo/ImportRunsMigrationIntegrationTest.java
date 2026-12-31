package com.catalog_service.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Schema tests for V5__import_runs.sql, the audit tables of package-definition uploads
 * (docs/catalog-redesign.md, section 15). Rows are written with plain SQL and every rejection is
 * checked against the SQLState and the constraint that must fire.
 */
@SpringBootTest
@Testcontainers
class ImportRunsMigrationIntegrationTest {

    private static final String UNIQUE_VIOLATION = "23505";
    private static final String FOREIGN_KEY_VIOLATION = "23503";
    private static final String CHECK_VIOLATION = "23514";
    private static final String NOT_NULL_VIOLATION = "23502";
    private static final String HASH = "a".repeat(64);

    @Container
    @ServiceConnection
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void emptyTables() {
        jdbc.execute("""
                TRUNCATE import_run_package, import_run, product_price, product_attribute, bundle_product,
                         package_bundle, product, bundle, package RESTART IDENTITY
                """);
    }

    @Test
    void flywayAppliesV5AndCreatesBothAuditTables() {
        Integer applied = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE version = '5' AND success", Integer.class);
        assertThat(applied).isEqualTo(1);

        List<String> tables = jdbc.queryForList("""
                SELECT table_name FROM information_schema.tables
                WHERE table_schema = current_schema() AND table_type = 'BASE TABLE'
                """, String.class);
        assertThat(tables).contains("import_run", "import_run_package");
    }

    @Test
    void storesAJsonRunWithoutSourceNameAndAnExcelRunWithOne() {
        insertPackage("PKG_IPHONE_17_BLUE");
        long json = insertRun("JSON", null);
        long excel = insertRun("EXCEL", "catalog.xlsx");
        insertRunPackage(json, "PKG_IPHONE_17_BLUE", "CREATED", HASH);
        insertRunPackage(excel, "PKG_IPHONE_17_BLUE", "UNCHANGED", HASH);

        assertThat(jdbc.queryForList("SELECT channel || ':' || coalesce(source_name, '-') FROM import_run ORDER BY id",
                String.class)).containsExactly("JSON:-", "EXCEL:catalog.xlsx");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM import_run WHERE created_at IS NOT NULL", Integer.class))
                .isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT outcome FROM import_run_package ORDER BY id", String.class))
                .containsExactly("CREATED", "UNCHANGED");
    }

    @Test
    void generatesSevenDigitIdsStartingAt1000000InBothTables() {
        insertPackage("PKG_A");
        long run = insertRun("JSON", null);
        long runPackage = jdbc.queryForObject("""
                INSERT INTO import_run_package (import_run_id, package_id, outcome, definition_hash)
                VALUES (?, 'PKG_A', 'CREATED', ?) RETURNING id
                """, Long.class, run, HASH);

        assertThat(List.of(run, runPackage)).containsOnly(1_000_000L);
        assertThat(insertRun("JSON", null)).isEqualTo(1_000_001L);
    }

    @Test
    void bothIdSequencesAreLimitedTo1000000Through99999999() {
        for (String table : List.of("import_run", "import_run_package")) {
            Map<String, Object> sequence = jdbc.queryForMap("""
                    SELECT s.start_value, s.min_value, s.max_value, s.increment_by, s.cycle
                    FROM pg_sequences s
                    WHERE format('%I.%I', s.schemaname, s.sequencename)::regclass
                          = pg_get_serial_sequence(?, 'id')::regclass
                    """, table);
            assertThat(sequence).as(table).containsAllEntriesOf(Map.of(
                    "start_value", 1_000_000L,
                    "min_value", 1_000_000L,
                    "max_value", 99_999_999L,
                    "increment_by", 1L,
                    "cycle", false));
        }
    }

    @Test
    void rejectsAnExplicitIdOutsideSevenOrEightDigitsInBothTables() {
        insertPackage("PKG_A");
        long run = insertRun("JSON", null);

        for (long outOfRange : new long[] { 999_999L, 100_000_000L }) {
            assertRejected(() -> jdbc.update(
                    "INSERT INTO import_run (id, channel, created_by) VALUES (?, 'JSON', 'test')", outOfRange),
                    CHECK_VIOLATION, "chk_import_run_id_range");
            assertRejected(() -> jdbc.update("""
                    INSERT INTO import_run_package (id, import_run_id, package_id, outcome, definition_hash)
                    VALUES (?, ?, 'PKG_A', 'CREATED', ?)
                    """, outOfRange, run, HASH), CHECK_VIOLATION, "chk_import_run_package_id_range");
        }
    }

    @Test
    void acceptsExplicitIdsAtBothEndsOfTheRangeInBothTables() {
        insertPackage("PKG_LOW");
        insertPackage("PKG_HIGH");
        for (long id : new long[] { 1_000_000L, 99_999_999L }) {
            jdbc.update("INSERT INTO import_run (id, channel, created_by) VALUES (?, 'JSON', 'test')", id);
            jdbc.update("""
                    INSERT INTO import_run_package (id, import_run_id, package_id, outcome, definition_hash)
                    VALUES (?, ?, ?, 'CREATED', ?)
                    """, id, id, id == 1_000_000L ? "PKG_LOW" : "PKG_HIGH", HASH);
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM import_run WHERE id IN (1000000, 99999999)",
                Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM import_run_package WHERE id IN (1000000, 99999999)",
                Integer.class)).isEqualTo(2);
    }

    @Test
    void rejectsAnUnknownChannel() {
        assertRejected(() -> insertRun("CSV", null), CHECK_VIOLATION, "chk_import_run_channel");
    }

    @Test
    void rejectsARunWithoutCreatedBy() {
        assertNotNullRejected(() -> jdbc.update("INSERT INTO import_run (channel) VALUES ('JSON')"), "created_by");
    }

    @Test
    void rejectsAnUnknownOutcome() {
        insertPackage("PKG_A");
        long run = insertRun("JSON", null);

        assertRejected(() -> insertRunPackage(run, "PKG_A", "DELETED", HASH),
                CHECK_VIOLATION, "chk_import_run_package_outcome");
    }

    @Test
    void rejectsAPackageRowWithoutADefinitionHash() {
        insertPackage("PKG_A");
        long run = insertRun("JSON", null);

        assertNotNullRejected(() -> insertRunPackage(run, "PKG_A", "CREATED", null), "definition_hash");
    }

    @Test
    void rejectsAPackageRowOfAnUnknownRun() {
        insertPackage("PKG_A");

        assertRejected(() -> insertRunPackage(1_234_567L, "PKG_A", "CREATED", HASH),
                FOREIGN_KEY_VIOLATION, "fk_import_run_package_run");
    }

    @Test
    void rejectsAPackageRowOfAnUnknownPackage() {
        long run = insertRun("JSON", null);

        assertRejected(() -> insertRunPackage(run, "PKG_MISSING", "CREATED", HASH),
                FOREIGN_KEY_VIOLATION, "fk_import_run_package_package");
    }

    @Test
    void rejectsTheSamePackageTwiceInOneRun() {
        insertPackage("PKG_A");
        long run = insertRun("EXCEL", "catalog.xlsx");
        insertRunPackage(run, "PKG_A", "CREATED", HASH);

        assertRejected(() -> insertRunPackage(run, "PKG_A", "UNCHANGED", HASH),
                UNIQUE_VIOLATION, "uq_import_run_package");
    }

    @Test
    void deletingARunDeletesItsPackageRows() {
        insertPackage("PKG_A");
        insertPackage("PKG_B");
        long run = insertRun("EXCEL", "catalog.xlsx");
        insertRunPackage(run, "PKG_A", "CREATED", HASH);
        insertRunPackage(run, "PKG_B", "REPLACED", HASH);

        jdbc.update("DELETE FROM import_run WHERE id = ?", run);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM import_run_package", Integer.class)).isZero();
    }

    @Test
    void aPackageWithAuditRowsCannotBeDeleted() {
        insertPackage("PKG_A");
        insertRunPackage(insertRun("JSON", null), "PKG_A", "CREATED", HASH);

        assertRejected(() -> jdbc.update("DELETE FROM package WHERE package_id = 'PKG_A'"),
                FOREIGN_KEY_VIOLATION, "fk_import_run_package_package");
    }

    private void assertRejected(ThrowingCallable statement, String sqlState, String constraint) {
        assertThatThrownBy(statement)
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .isInstanceOfSatisfying(PSQLException.class, e -> {
                    assertThat(e.getSQLState()).isEqualTo(sqlState);
                    ServerErrorMessage server = e.getServerErrorMessage();
                    assertThat(server).isNotNull();
                    assertThat(server.getConstraint()).isEqualTo(constraint);
                });
    }

    private void assertNotNullRejected(ThrowingCallable statement, String column) {
        assertThatThrownBy(statement)
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .isInstanceOfSatisfying(PSQLException.class, e -> {
                    assertThat(e.getSQLState()).isEqualTo(NOT_NULL_VIOLATION);
                    assertThat(e.getServerErrorMessage().getColumn()).isEqualTo(column);
                });
    }

    private void insertPackage(String packageId) {
        jdbc.update("INSERT INTO package (package_id, name) VALUES (?, ?)", packageId, packageId + " name");
    }

    private long insertRun(String channel, String sourceName) {
        return jdbc.queryForObject(
                "INSERT INTO import_run (channel, source_name, created_by) VALUES (?, ?, 'test') RETURNING id",
                Long.class, channel, sourceName);
    }

    private void insertRunPackage(long run, String packageId, String outcome, String hash) {
        jdbc.update("""
                INSERT INTO import_run_package (import_run_id, package_id, outcome, definition_hash)
                VALUES (?, ?, ?, ?)
                """, run, packageId, outcome, hash);
    }
}
