package com.abelium.inatrace.db.migrations;

import com.abelium.inatrace.INATraceBackendApplication;
import com.abelium.inatrace.support.TestVendor;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PostgreSQL-only fresh install: the startup check creates the unaccent
 * extension, Hibernate creates the schema, Flyway applies the common and
 * PostgreSQL migrations, and a second boot validates the result.
 */
class PostgreSqlFreshInstallTest {

    private static final String LOCATIONS =
            "classpath:com/abelium/inatrace/db/migrations,classpath:/db/migrations/postgresql,classpath:/db/migrations/common";

    @TempDir
    Path temporaryDirectory;

    @Test
    @Timeout(300)
    void freshInstallAppliesMigrationsAndValidatesOnRestart() throws Exception {
        Assumptions.assumeFalse(TestVendor.isMySql(), "PostgreSQL-only fresh-install test");

        assertTrue(new ClassPathResource("db/seed/countries.csv").exists(),
                "The packaged countries.csv is required for bootstrap");

        try (PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18")) {
            postgres.start();

            try (ConfigurableApplicationContext context = start(postgres, "update")) {
                DataSource dataSource = context.getBean(DataSource.class);
                assertTableInventory(dataSource);
                assertEquals(0L, scalar(dataSource, "SELECT COUNT(*) FROM schema_version WHERE success = false"));
                assertEquals(1L, scalar(dataSource, "SELECT COUNT(*) FROM information_schema.tables "
                        + "WHERE table_schema='public' AND table_name='User'"));
                assertEquals(249L, scalar(dataSource, "SELECT COUNT(*) FROM Country"));
                assertEquals(1L, scalar(dataSource, "SELECT COUNT(*) FROM pg_indexes "
                        + "WHERE schemaname='public' AND indexname='idx_document_uploaded_by'"));
                assertEquals(1L, scalar(dataSource, "SELECT COUNT(*) FROM pg_indexes "
                        + "WHERE schemaname='public' AND indexname='idx_auth_token_expiration'"));
            }

            try (ConfigurableApplicationContext context = start(postgres, "validate")) {
                DataSource dataSource = context.getBean(DataSource.class);
                assertEquals(0L, scalar(dataSource, "SELECT COUNT(*) FROM schema_version WHERE success = false"));
            }
        }
    }

    private static void assertTableInventory(DataSource dataSource) throws Exception {
        Set<String> expected = expectedTables();
        Set<String> actual = new TreeSet<>();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "SELECT table_name FROM information_schema.tables "
                             + "WHERE table_schema='public' AND table_type='BASE TABLE'")) {
            while (rows.next()) {
                actual.add(rows.getString(1));
            }
        }

        Set<String> missing = new TreeSet<>(expected);
        missing.removeAll(actual);
        Set<String> additional = new TreeSet<>(actual);
        additional.removeAll(expected);

        assertTrue(missing.isEmpty() && additional.isEmpty(),
                () -> "PostgreSQL table inventory changed. Missing: " + missing
                        + "; additional: " + additional);
    }

    private static Set<String> expectedTables() throws Exception {
        Set<String> tables = new TreeSet<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new ClassPathResource("db/postgresql/expected-tables.txt").getInputStream(),
                StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                assertTrue(tables.add(line), "Duplicate table in expected-tables.txt: " + line);
            }
        }
        assertFalse(tables.isEmpty(), "The PostgreSQL table inventory is empty");
        return tables;
    }

    private ConfigurableApplicationContext start(PostgreSQLContainer postgres, String ddlMode) {
        return new SpringApplicationBuilder(INATraceBackendApplication.class).run(
                "--spring.config.location=classpath:/application-test.properties",
                "--spring.profiles.active=test",
                "--server.port=0",
                "--spring.datasource.url=" + postgres.getJdbcUrl(),
                "--spring.datasource.username=" + postgres.getUsername(),
                "--spring.datasource.password=" + postgres.getPassword(),
                "--spring.datasource.hikari.minimum-idle=0",
                "--spring.datasource.hikari.maximum-pool-size=4",
                "--spring.jpa.hibernate.ddl-auto=" + ddlMode,
                "--spring.jpa.properties.hibernate.dialect=com.abelium.inatrace.configuration.CustomPostgreSQLDialect",
                "--spring.jpa.properties.hibernate.auto_quote_keyword=true",
                "--spring.flyway.locations=" + LOCATIONS,
                "--spring.flyway.fail-on-missing-locations=true",
                "--spring.flyway.out-of-order=true",
                "--INATrace.fileStorage.root=" + temporaryDirectory.resolve("storage"),
                "--INATrace.documents.root=" + temporaryDirectory.resolve("documents"));
    }

    private static long scalar(DataSource dataSource, String sql) throws Exception {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertTrue(result.next());
            return result.getLong(1);
        }
    }
}
