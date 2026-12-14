package com.abelium.inatrace.db.migrations;

import com.abelium.inatrace.components.flyway.JpaMigration;
import jakarta.persistence.EntityManager;
import org.springframework.core.env.Environment;

/**
 * Adds the company-configured position of facility cards on the Processing screen.
 * The column is nullable on purpose: existing facilities and facilities created before a
 * company configures an order keep the default category/name order.
 */
public class V2026_12_04_14_00__Add_Facility_Display_Order implements JpaMigration {

    private static final String TABLE = "Facility";
    private static final String COLUMN = "display_order";
    private static final String INDEX = "IDX_FACILITY_COMPANY_DISPLAY_ORDER";

    @Override
    public void migrate(EntityManager em, Environment environment) {
        if (JpaMigrationSupport.isPostgreSql(em)) {
            em.createNativeQuery("ALTER TABLE Facility ADD COLUMN IF NOT EXISTS display_order INTEGER")
                    .executeUpdate();
            em.createNativeQuery("CREATE INDEX IF NOT EXISTS " + INDEX
                    + " ON Facility (company_id, display_order)").executeUpdate();
            return;
        }

        if (!columnExists(em)) {
            em.createNativeQuery("ALTER TABLE `Facility` ADD COLUMN `display_order` INT NULL").executeUpdate();
        }
        if (!indexExists(em)) {
            em.createNativeQuery("ALTER TABLE `Facility` ADD INDEX `" + INDEX
                    + "` (`company_id`, `display_order`)").executeUpdate();
        }
    }

    private boolean columnExists(EntityManager em) {
        return ((Number) em.createNativeQuery("SELECT COUNT(*) FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = :tableName AND COLUMN_NAME = :columnName")
                .setParameter("tableName", TABLE)
                .setParameter("columnName", COLUMN)
                .getSingleResult()).longValue() > 0;
    }

    private boolean indexExists(EntityManager em) {
        return ((Number) em.createNativeQuery("SELECT COUNT(*) FROM information_schema.STATISTICS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = :tableName AND INDEX_NAME = :indexName")
                .setParameter("tableName", TABLE)
                .setParameter("indexName", INDEX)
                .getSingleResult()).longValue() > 0;
    }
}
