package com.abelium.inatrace.db.migrations;

import com.abelium.inatrace.support.AbstractDatabaseIntegrationTest;
import com.abelium.inatrace.support.TestVendor;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies that the Nepali migration widens a pre-NE {@code language} column on both engines, keeps
 * everything else about the column, and leaves a fresh schema alone.
 *
 * <p>The widening step runs against scratch tables rather than the shared schema's real ones: other
 * tests in this JVM may already have stored {@code NE} rows there, which would make narrowing them
 * back to the old definition fail. {@code DatabaseUpgradeTest} covers the real tables on an upgraded
 * MySQL database.
 */
@SpringBootTest
@ActiveProfiles("test")
class NepaliLanguageMigrationTest extends AbstractDatabaseIntegrationTest {

    private static final List<String> LANGUAGE_TABLES = List.of(
            "CompanyTranslation", "FacilityTranslation", "ProcessingActionTranslation",
            "ProcessingEvidenceFieldTranslation", "ProcessingEvidenceTypeTranslation",
            "ProductTypeTranslation", "SemiProductTranslation", "User", "User_AUD",
            "ProductLabel", "ProductSettings");

    @Autowired DataSource dataSource;
    @Autowired EntityManagerFactory entityManagerFactory;

    @Test
    void freshSchemaAlreadyAllowsNepaliAndIsLeftUnchanged() throws Exception {
        Map<String, String> before = languageColumns();
        assertEquals(LANGUAGE_TABLES, List.copyOf(before.keySet()), "every Language column must be found");
        before.forEach((table, definition) ->
                assertTrue(definition.contains("'NE'"), table + " must allow NE on a fresh schema: " + definition));

        migrate((migration, em) -> migration.migrate(em, null));

        assertEquals(before, languageColumns(), "a fresh schema needs no change");
    }

    @Test
    void widensPreNepaliMySqlEnumsAndKeepsTheRestOfTheColumn() throws Exception {
        assumeTrue(TestVendor.isMySql(), "MySQL stores Language as enum");
        try {
            execute("CREATE TABLE NepaliProbeRequired (id BIGINT PRIMARY KEY, `language` enum('DE','EN','ES','RW') "
                    + "CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL)");
            execute("CREATE TABLE NepaliProbeLegacy (id BIGINT PRIMARY KEY, `language` enum('EN','XX') "
                    + "CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL DEFAULT 'EN')");
            execute("CREATE TABLE NepaliProbeVarchar (id BIGINT PRIMARY KEY, `language` varchar(32) NOT NULL)");
            execute("INSERT INTO NepaliProbeRequired VALUES (1, 'RW'), (2, 'DE')");
            execute("INSERT INTO NepaliProbeLegacy VALUES (1, 'XX'), (2, NULL)");
            execute("INSERT INTO NepaliProbeVarchar VALUES (1, 'EN')");
            assertThrows(SQLException.class, () -> execute("INSERT INTO NepaliProbeRequired VALUES (3, 'NE')"),
                    "the probe must start out rejecting NE");
            String varchar = mySqlColumn("NepaliProbeVarchar");

            for (int run = 0; run < 2; run++) { // A retry after an interrupted deployment must be safe.
                migrate((migration, em) -> {
                    migration.allowNepali(em, "NepaliProbeRequired");
                    migration.allowNepali(em, "NepaliProbeLegacy");
                    migration.allowNepali(em, "NepaliProbeVarchar");
                });
            }

            assertEquals("enum('DE','EN','ES','NE','RW')|NO|<NULL>|utf8mb4|utf8mb4_unicode_ci",
                    mySqlColumn("NepaliProbeRequired"));
            assertEquals("enum('EN','NE','XX')|YES|EN|utf8mb4|utf8mb4_bin", mySqlColumn("NepaliProbeLegacy"),
                    "values outside the known set, nullability and the default must survive");
            assertEquals(varchar, mySqlColumn("NepaliProbeVarchar"),
                    "a varchar column already accepts NE and must not be touched");
            assertEquals(List.of("1|RW", "2|DE"), rows("SELECT CONCAT(id, '|', `language`) FROM NepaliProbeRequired ORDER BY id"));
            assertEquals(List.of("1|XX", "2|<NULL>"),
                    rows("SELECT CONCAT(id, '|', COALESCE(`language`, '<NULL>')) FROM NepaliProbeLegacy ORDER BY id"));
            execute("INSERT INTO NepaliProbeRequired VALUES (3, 'NE')");
        } finally {
            execute("DROP TABLE IF EXISTS NepaliProbeRequired");
            execute("DROP TABLE IF EXISTS NepaliProbeLegacy");
            execute("DROP TABLE IF EXISTS NepaliProbeVarchar");
        }
    }

    @Test
    void widensPreNepaliPostgreSqlChecksAndKeepsOtherConstraints() throws Exception {
        assumeFalse(TestVendor.isMySql(), "PostgreSQL stores Language behind a check");
        try {
            execute("CREATE TABLE nepali_probe (id BIGINT PRIMARY KEY, "
                    + "language varchar(255) NOT NULL CHECK (language IN ('EN','DE','RW','ES')), "
                    + "note varchar(16), CONSTRAINT nepali_probe_note_check CHECK (note IS NULL OR language <> 'DE'))");
            execute("INSERT INTO nepali_probe VALUES (1, 'RW', NULL), (2, 'DE', NULL)");
            assertThrows(SQLException.class, () -> execute("INSERT INTO nepali_probe VALUES (3, 'NE', NULL)"),
                    "the probe must start out rejecting NE");
            Map<String, String> before = postgreSqlChecks("nepali_probe");

            for (int run = 0; run < 2; run++) { // A retry after an interrupted deployment must be safe.
                migrate((migration, em) -> migration.allowNepali(em, "nepali_probe"));
            }

            Map<String, String> after = postgreSqlChecks("nepali_probe");
            assertEquals(before.keySet(), after.keySet(), "the widened check must keep its name");
            assertEquals(before.get("nepali_probe_note_check"), after.get("nepali_probe_note_check"),
                    "a check on more than the language column must not be touched");
            assertEquals(List.copyOf(postgreSqlChecks("CompanyTranslation").values()),
                    List.of(after.get("nepali_probe_language_check")),
                    "a widened check must read exactly like the one Hibernate creates on a fresh schema");
            assertEquals(List.of("1|RW", "2|DE"), rows("SELECT id || '|' || language FROM nepali_probe ORDER BY id"));
            execute("INSERT INTO nepali_probe VALUES (3, 'NE', NULL)");
            assertThrows(SQLException.class, () -> execute("INSERT INTO nepali_probe VALUES (4, 'XX', NULL)"),
                    "the widened check must still reject unknown languages");
        } finally {
            execute("DROP TABLE IF EXISTS nepali_probe");
        }
    }

    // ------------------------------------------------------------------ helpers

    private void migrate(MigrationStep step) throws Exception {
        EntityManager em = entityManagerFactory.createEntityManager();
        try {
            em.getTransaction().begin();
            step.run(new V2026_12_11_12_00__Add_Nepali_Language(), em);
            em.getTransaction().commit();
        } finally {
            if (em.getTransaction().isActive()) {
                em.getTransaction().rollback();
            }
            em.close();
        }
    }

    private Map<String, String> languageColumns() throws Exception {
        Map<String, String> columns = new LinkedHashMap<>();
        for (String table : LANGUAGE_TABLES) {
            if (TestVendor.isMySql()) {
                columns.put(table, mySqlColumn(table));
            } else {
                Map<String, String> checks = postgreSqlChecks(table);
                assertEquals(1, checks.size(), table + " must have one language check: " + checks);
                columns.put(table, checks.toString());
            }
        }
        return columns;
    }

    private String mySqlColumn(String table) throws Exception {
        List<String> columns = rows("SELECT CONCAT(COLUMN_TYPE, '|', IS_NULLABLE, '|', COALESCE(COLUMN_DEFAULT, '<NULL>'), "
                + "'|', CHARACTER_SET_NAME, '|', COLLATION_NAME) FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = '" + table + "' AND COLUMN_NAME = 'language'");
        assertEquals(1, columns.size(), table + ".language must exist");
        return columns.get(0);
    }

    /** Check constraints on exactly the {@code language} column, keyed by name, plus any other check. */
    private Map<String, String> postgreSqlChecks(String table) throws Exception {
        Map<String, String> checks = new LinkedHashMap<>();
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT c.conname, pg_get_constraintdef(c.oid) "
                     + "FROM pg_constraint c JOIN pg_class t ON t.oid = c.conrelid "
                     + "JOIN pg_namespace n ON n.oid = t.relnamespace "
                     + "WHERE n.nspname = current_schema() AND lower(t.relname) = lower('" + table + "') "
                     + "AND c.contype = 'c' AND pg_get_constraintdef(c.oid) LIKE '%language%' ORDER BY c.conname")) {
            while (result.next()) {
                checks.put(result.getString(1), result.getString(2));
            }
        }
        return checks;
    }

    private void execute(String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private List<String> rows(String sql) throws Exception {
        List<String> rows = new ArrayList<>();
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            while (result.next()) {
                rows.add(result.getString(1));
            }
        }
        return rows;
    }

    @FunctionalInterface
    private interface MigrationStep {
        void run(V2026_12_11_12_00__Add_Nepali_Language migration, EntityManager em) throws Exception;
    }
}
