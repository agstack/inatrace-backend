package com.abelium.inatrace.db.migrations;

import com.abelium.inatrace.INATraceBackendApplication;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.mysql.MySQLContainer;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises the safety-net DDL of the advance-ledger JPA migration on a dedicated
 * MySQL database. The supported bootstrap normally lets Hibernate create the tables
 * first, so this test drops them and proves the migration can recreate the reviewed
 * structure and that a retry is harmless.
 */
class AdvanceLedgerMigrationTest {

    private static final String LOCATIONS =
            "classpath:com/abelium/inatrace/db/migrations,classpath:/db/migrations/mysql,classpath:/db/migrations/common";

    @TempDir
    Path temporaryDirectory;

    @Test
    @Timeout(300)
    void recreatesDroppedTablesAndIsIdempotent() throws Exception {
        try (MySQLContainer mysql = new MySQLContainer("mysql:8.4.11")
                .withUrlParam("allowPublicKeyRetrieval", "true")
                .withUrlParam("useSSL", "false")
                .withTmpFs(Map.of("/var/lib/mysql", "rw"))) {
            mysql.start();
            try (ConfigurableApplicationContext context = start(mysql)) {
                DataSource dataSource = context.getBean(DataSource.class);
                EntityManagerFactory entityManagerFactory = context.getBean(EntityManagerFactory.class);

                try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
                    statement.execute("DROP TABLE `AdvanceAdjustment`");
                    statement.execute("DROP TABLE `AdvanceAllocation`");
                    statement.execute("DROP TABLE `AdvancePayment`");
                    assertEquals(0, scalar(connection, "SELECT COUNT(*) FROM information_schema.TABLES "
                            + "WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME LIKE 'Advance%'"));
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
                    assertEquals(3, scalar(connection, "SELECT COUNT(*) FROM information_schema.TABLES "
                            + "WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN "
                            + "('AdvancePayment','AdvanceAllocation','AdvanceAdjustment')"));
                    assertEquals(1, scalar(connection, "SELECT COUNT(DISTINCT INDEX_NAME) FROM information_schema.STATISTICS "
                            + "WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='AdvancePayment' "
                            + "AND INDEX_NAME='UK_advance_payment_active_season' AND NON_UNIQUE=0"));
                    assertEquals(17, scalar(connection, "SELECT COUNT(DISTINCT CONSTRAINT_NAME) "
                            + "FROM information_schema.KEY_COLUMN_USAGE WHERE TABLE_SCHEMA=DATABASE() "
                            + "AND TABLE_NAME IN ('AdvancePayment','AdvanceAllocation','AdvanceAdjustment') "
                            + "AND REFERENCED_TABLE_NAME IS NOT NULL"));
                    assertTrue(scalar(connection, "SELECT COUNT(*) FROM information_schema.STATISTICS "
                            + "WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='AdvanceAllocation' "
                            + "AND INDEX_NAME='idx_advance_allocation_lookup'") > 0);
                }
            }
        }
    }

    private ConfigurableApplicationContext start(MySQLContainer mysql) {
        return new SpringApplicationBuilder(INATraceBackendApplication.class).run(
                "--spring.config.location=classpath:/application-test.properties",
                "--spring.profiles.active=test",
                "--server.port=0",
                "--spring.datasource.url=" + mysql.getJdbcUrl(),
                "--spring.datasource.username=" + mysql.getUsername(),
                "--spring.datasource.password=" + mysql.getPassword(),
                "--spring.datasource.hikari.minimum-idle=0",
                "--spring.datasource.hikari.maximum-pool-size=4",
                "--spring.jpa.hibernate.ddl-auto=update",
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
