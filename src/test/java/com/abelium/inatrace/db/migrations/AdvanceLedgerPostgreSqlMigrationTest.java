package com.abelium.inatrace.db.migrations;

import com.abelium.inatrace.INATraceBackendApplication;
import com.abelium.inatrace.support.TestVendor;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PostgreSQL counterpart of {@link AdvanceLedgerMigrationTest}: proves that the
 * safety-net DDL recreates the advance ledger when Hibernate did not create it.
 */
class AdvanceLedgerPostgreSqlMigrationTest {

    private static final String LOCATIONS =
            "classpath:com/abelium/inatrace/db/migrations,classpath:/db/migrations/postgresql,classpath:/db/migrations/common";

    @TempDir
    Path temporaryDirectory;

    @Test
    @Timeout(300)
    void recreatesDroppedTablesAndIsIdempotent() throws Exception {
        Assumptions.assumeFalse(TestVendor.isMySql(), "PostgreSQL migration test");

        try (PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18")) {
            postgres.start();
            try (ConfigurableApplicationContext context = start(postgres)) {
                DataSource dataSource = context.getBean(DataSource.class);
                EntityManagerFactory entityManagerFactory = context.getBean(EntityManagerFactory.class);

                try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
                    statement.execute("DROP TABLE advanceadjustment");
                    statement.execute("DROP TABLE advanceallocation");
                    statement.execute("DROP TABLE advancepayment");
                    assertEquals(0, scalar(connection, "SELECT COUNT(*) FROM information_schema.tables "
                            + "WHERE table_schema='public' AND table_name LIKE 'advance%'"));
                }

                EntityManager em = entityManagerFactory.createEntityManager();
                try {
                    em.getTransaction().begin();
                    V2026_12_08_12_00__Create_Advance_Ledger migration =
                            new V2026_12_08_12_00__Create_Advance_Ledger();
                    migration.migrate(em, null);
                    migration.migrate(em, null);
                    em.getTransaction().commit();
                } finally {
                    if (em.getTransaction().isActive()) {
                        em.getTransaction().rollback();
                    }
                    em.close();
                }

                try (Connection connection = dataSource.getConnection()) {
                    assertEquals(3, scalar(connection, "SELECT COUNT(*) FROM information_schema.tables "
                            + "WHERE table_schema='public' AND table_name IN "
                            + "('advancepayment','advanceallocation','advanceadjustment')"));
                    assertEquals(1, scalar(connection, "SELECT COUNT(*) FROM pg_indexes "
                            + "WHERE schemaname='public' AND indexname='uk_advance_payment_active_season'"));
                    assertEquals(17, scalar(connection, "SELECT COUNT(*) FROM information_schema.table_constraints "
                            + "WHERE constraint_schema='public' AND constraint_type='FOREIGN KEY' "
                            + "AND table_name IN ('advancepayment','advanceallocation','advanceadjustment')"));
                    assertTrue(scalar(connection, "SELECT COUNT(*) FROM pg_indexes "
                            + "WHERE schemaname='public' AND indexname='idx_advance_allocation_lookup'") > 0);
                }
            }
        }
    }

    private ConfigurableApplicationContext start(PostgreSQLContainer postgres) {
        return new SpringApplicationBuilder(INATraceBackendApplication.class).run(
                "--spring.config.location=classpath:/application-test.properties",
                "--spring.profiles.active=test",
                "--server.port=0",
                "--spring.datasource.url=" + postgres.getJdbcUrl(),
                "--spring.datasource.username=" + postgres.getUsername(),
                "--spring.datasource.password=" + postgres.getPassword(),
                "--spring.datasource.hikari.minimum-idle=0",
                "--spring.datasource.hikari.maximum-pool-size=4",
                "--spring.jpa.hibernate.ddl-auto=update",
                "--spring.jpa.properties.hibernate.dialect=com.abelium.inatrace.configuration.CustomPostgreSQLDialect",
                "--spring.jpa.properties.hibernate.auto_quote_keyword=true",
                "--spring.flyway.locations=" + LOCATIONS,
                "--spring.flyway.fail-on-missing-locations=true",
                "--spring.flyway.out-of-order=true",
                "--INATrace.fileStorage.root=" + temporaryDirectory.resolve("storage"),
                "--INATrace.documents.root=" + temporaryDirectory.resolve("documents"));
    }

    private long scalar(Connection connection, String sql) throws Exception {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            assertTrue(result.next());
            return result.getLong(1);
        }
    }
}
