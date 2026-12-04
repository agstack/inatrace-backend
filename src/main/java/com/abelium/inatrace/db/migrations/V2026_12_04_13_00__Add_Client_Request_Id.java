package com.abelium.inatrace.db.migrations;

import com.abelium.inatrace.components.flyway.JpaMigration;
import jakarta.persistence.EntityManager;
import org.springframework.core.env.Environment;

/**
 * Adds the client-generated idempotency key used when an offline farmer or plot is retried after
 * an ambiguous response. The key is nullable so existing rows and older clients keep working; the
 * unique index is what prevents a retry from creating a second row.
 *
 * <p>The migration is intentionally idempotent: a fresh schema may already contain the column and
 * index because Hibernate creates them from the entity mapping before this migration runs.
 */
public class V2026_12_04_13_00__Add_Client_Request_Id implements JpaMigration {

    @Override
    public void migrate(EntityManager em, Environment environment) {
        addColumnIfMissing(em, "UserCustomer", "client_request_id");
        addUniqueIndexIfMissing(em, "UserCustomer", "uk_usercustomer_company_client_request",
                "company_id, client_request_id");

        addColumnIfMissing(em, "Plot", "client_request_id");
        addUniqueIndexIfMissing(em, "Plot", "uk_plot_farmer_client_request",
                "farmer_id, client_request_id");
    }

    private void addColumnIfMissing(EntityManager em, String table, String column) {
        if (JpaMigrationSupport.isPostgreSql(em)) {
            em.createNativeQuery("ALTER TABLE " + table + " ADD COLUMN IF NOT EXISTS "
                    + column + " VARCHAR(64)").executeUpdate();
            return;
        }

        Number count = (Number) em.createNativeQuery("SELECT COUNT(*) FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = :tableName "
                        + "AND COLUMN_NAME = :columnName")
                .setParameter("tableName", table)
                .setParameter("columnName", column)
                .getSingleResult();

        if (count.longValue() == 0) {
            em.createNativeQuery("ALTER TABLE " + table + " ADD COLUMN " + column + " VARCHAR(64) NULL")
                    .executeUpdate();
        }
    }

    private void addUniqueIndexIfMissing(EntityManager em, String table, String index, String columns) {
        if (JpaMigrationSupport.isPostgreSql(em)) {
            em.createNativeQuery("CREATE UNIQUE INDEX IF NOT EXISTS " + index
                    + " ON " + table + " (" + columns + ")").executeUpdate();
            return;
        }

        Number count = (Number) em.createNativeQuery("SELECT COUNT(*) FROM information_schema.STATISTICS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = :tableName "
                        + "AND INDEX_NAME = :indexName")
                .setParameter("tableName", table)
                .setParameter("indexName", index)
                .getSingleResult();

        if (count.longValue() == 0) {
            em.createNativeQuery("CREATE UNIQUE INDEX " + index + " ON " + table + " (" + columns + ")")
                    .executeUpdate();
        }
    }
}
