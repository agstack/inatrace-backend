package com.abelium.inatrace.db.migrations;

import com.abelium.inatrace.components.flyway.JpaMigration;
import jakarta.persistence.EntityManager;
import org.springframework.core.env.Environment;

/**
 * Creates the independent farmer-advance ledger introduced in 3.1.0.
 *
 * <p>The supported bootstrap lets Hibernate create the tables from the entity
 * mapping before this migration runs, so the statements are guarded with
 * {@code IF NOT EXISTS}. They remain the reviewed safety net for an installation
 * whose schema was created only by Flyway and they record the change in
 * {@code schema_version} on both MySQL and PostgreSQL.
 *
 * <p>No existing table is altered. Historical {@code Payment} rows, including
 * {@code OFFSETTING} payments, are untouched.
 */
public class V2026_12_08_12_00__Create_Advance_Ledger implements JpaMigration {

    @Override
    public void migrate(EntityManager em, Environment environment) {
        if (JpaMigrationSupport.isPostgreSql(em)) {
            createPostgreSqlSchema(em);
        } else {
            createMySqlSchema(em);
        }
    }

    private void createMySqlSchema(EntityManager em) {
        em.createNativeQuery("""
                CREATE TABLE IF NOT EXISTS `AdvancePayment` (
                    `id` BIGINT NOT NULL AUTO_INCREMENT,
                    `creationTimestamp` DATETIME(6) NOT NULL,
                    `updateTimestamp` DATETIME(6) NOT NULL,
                    `entityVersion` BIGINT NOT NULL,
                    `payingCompany_id` BIGINT NOT NULL,
                    `farmer_id` BIGINT NOT NULL,
                    `collectionPoint_id` BIGINT NOT NULL,
                    `season` VARCHAR(32) NOT NULL,
                    `paymentMethod` ENUM('BANK_TRANSFER','CASH','CASH_VIA_COLLECTOR','CHEQUE') NOT NULL,
                    `amount` DECIMAL(38,2) NOT NULL,
                    `currency` VARCHAR(255) NOT NULL,
                    `advanceDate` DATE NOT NULL,
                    `recordedAt` DATETIME(6) NOT NULL,
                    `recordedBy_id` BIGINT NOT NULL,
                    `receiptNumber` VARCHAR(255),
                    `receiptDocument_id` BIGINT,
                    `receiptUploadedAt` DATETIME(6),
                    `status` ENUM('CONFIRMED','RECORDED','REVERSED') NOT NULL,
                    `activeSeasonKey` VARCHAR(255),
                    `confirmedBy_id` BIGINT,
                    `confirmedByCompany_id` BIGINT,
                    `confirmedAt` DATETIME(6),
                    PRIMARY KEY (`id`),
                    CONSTRAINT `UK_advance_payment_active_season` UNIQUE (`activeSeasonKey`),
                    CONSTRAINT `FK_advance_payment_company` FOREIGN KEY (`payingCompany_id`) REFERENCES `Company` (`id`),
                    CONSTRAINT `FK_advance_payment_farmer` FOREIGN KEY (`farmer_id`) REFERENCES `UserCustomer` (`id`),
                    CONSTRAINT `FK_advance_payment_collection_point` FOREIGN KEY (`collectionPoint_id`) REFERENCES `Facility` (`id`),
                    CONSTRAINT `FK_advance_payment_recorded_by` FOREIGN KEY (`recordedBy_id`) REFERENCES `User` (`id`),
                    CONSTRAINT `FK_advance_payment_receipt_document` FOREIGN KEY (`receiptDocument_id`) REFERENCES `Document` (`id`),
                    CONSTRAINT `FK_advance_payment_confirmed_by` FOREIGN KEY (`confirmedBy_id`) REFERENCES `User` (`id`),
                    CONSTRAINT `FK_advance_payment_confirmed_by_company` FOREIGN KEY (`confirmedByCompany_id`) REFERENCES `Company` (`id`),
                    INDEX `idx_advance_payment_company_season` (`payingCompany_id`, `season`),
                    INDEX `idx_advance_payment_farmer_status` (`farmer_id`, `status`),
                    INDEX `idx_advance_payment_collection_point` (`collectionPoint_id`)
                )
                """).executeUpdate();

        em.createNativeQuery("""
                CREATE TABLE IF NOT EXISTS `AdvanceAllocation` (
                    `id` BIGINT NOT NULL AUTO_INCREMENT,
                    `creationTimestamp` DATETIME(6) NOT NULL,
                    `updateTimestamp` DATETIME(6) NOT NULL,
                    `entityVersion` BIGINT NOT NULL,
                    `advancePayment_id` BIGINT NOT NULL,
                    `stockOrder_id` BIGINT NOT NULL,
                    `payment_id` BIGINT,
                    `amount` DECIMAL(38,2) NOT NULL,
                    `currency` VARCHAR(255) NOT NULL,
                    `status` ENUM('CONFIRMED','RECORDED','REVERSED') NOT NULL,
                    `recordedAt` DATETIME(6) NOT NULL,
                    `recordedBy_id` BIGINT NOT NULL,
                    `confirmedAt` DATETIME(6),
                    `confirmedBy_id` BIGINT,
                    `reversalOf_id` BIGINT,
                    PRIMARY KEY (`id`),
                    CONSTRAINT `FK_advance_allocation_payment` FOREIGN KEY (`advancePayment_id`) REFERENCES `AdvancePayment` (`id`),
                    CONSTRAINT `FK_advance_allocation_stock_order` FOREIGN KEY (`stockOrder_id`) REFERENCES `StockOrder` (`id`),
                    CONSTRAINT `FK_advance_allocation_payment_record` FOREIGN KEY (`payment_id`) REFERENCES `Payment` (`id`),
                    CONSTRAINT `FK_advance_allocation_recorded_by` FOREIGN KEY (`recordedBy_id`) REFERENCES `User` (`id`),
                    CONSTRAINT `FK_advance_allocation_confirmed_by` FOREIGN KEY (`confirmedBy_id`) REFERENCES `User` (`id`),
                    CONSTRAINT `FK_advance_allocation_reversal_of` FOREIGN KEY (`reversalOf_id`) REFERENCES `AdvanceAllocation` (`id`),
                    INDEX `idx_advance_allocation_lookup` (`advancePayment_id`, `stockOrder_id`, `payment_id`),
                    INDEX `idx_advance_allocation_stock_order` (`stockOrder_id`),
                    INDEX `idx_advance_allocation_status` (`advancePayment_id`, `status`)
                )
                """).executeUpdate();

        em.createNativeQuery("""
                CREATE TABLE IF NOT EXISTS `AdvanceAdjustment` (
                    `id` BIGINT NOT NULL AUTO_INCREMENT,
                    `creationTimestamp` DATETIME(6) NOT NULL,
                    `updateTimestamp` DATETIME(6) NOT NULL,
                    `entityVersion` BIGINT NOT NULL,
                    `advancePayment_id` BIGINT NOT NULL,
                    `allocation_id` BIGINT,
                    `amount` DECIMAL(38,2) NOT NULL,
                    `type` ENUM('ADVANCE_REVERSAL','ALLOCATION_REVERSAL','CORRECTION') NOT NULL,
                    `reason` VARCHAR(500) NOT NULL,
                    `status` ENUM('CONFIRMED','RECORDED','REVERSED') NOT NULL,
                    `recordedAt` DATETIME(6) NOT NULL,
                    `recordedBy_id` BIGINT NOT NULL,
                    `approvedAt` DATETIME(6),
                    `approvedBy_id` BIGINT,
                    PRIMARY KEY (`id`),
                    CONSTRAINT `FK_advance_adjustment_payment` FOREIGN KEY (`advancePayment_id`) REFERENCES `AdvancePayment` (`id`),
                    CONSTRAINT `FK_advance_adjustment_allocation` FOREIGN KEY (`allocation_id`) REFERENCES `AdvanceAllocation` (`id`),
                    CONSTRAINT `FK_advance_adjustment_recorded_by` FOREIGN KEY (`recordedBy_id`) REFERENCES `User` (`id`),
                    CONSTRAINT `FK_advance_adjustment_approved_by` FOREIGN KEY (`approvedBy_id`) REFERENCES `User` (`id`),
                    INDEX `idx_advance_adjustment_payment_status` (`advancePayment_id`, `status`),
                    INDEX `idx_advance_adjustment_allocation` (`allocation_id`)
                )
                """).executeUpdate();
    }

    private void createPostgreSqlSchema(EntityManager em) {
        em.createNativeQuery("""
                CREATE TABLE IF NOT EXISTS AdvancePayment (
                    id BIGINT GENERATED BY DEFAULT AS IDENTITY NOT NULL,
                    creationTimestamp TIMESTAMP(6) NOT NULL,
                    updateTimestamp TIMESTAMP(6) NOT NULL,
                    entityVersion BIGINT NOT NULL,
                    payingCompany_id BIGINT NOT NULL,
                    farmer_id BIGINT NOT NULL,
                    collectionPoint_id BIGINT NOT NULL,
                    season VARCHAR(32) NOT NULL,
                    paymentMethod VARCHAR(40) NOT NULL,
                    amount NUMERIC(38,2) NOT NULL,
                    currency VARCHAR(255) NOT NULL,
                    advanceDate DATE NOT NULL,
                    recordedAt TIMESTAMP(6) NOT NULL,
                    recordedBy_id BIGINT NOT NULL,
                    receiptNumber VARCHAR(255),
                    receiptDocument_id BIGINT,
                    receiptUploadedAt TIMESTAMP(6),
                    status VARCHAR(40) NOT NULL,
                    activeSeasonKey VARCHAR(255),
                    confirmedBy_id BIGINT,
                    confirmedByCompany_id BIGINT,
                    confirmedAt TIMESTAMP(6),
                    PRIMARY KEY (id),
                    CONSTRAINT UK_advance_payment_active_season UNIQUE (activeSeasonKey),
                    CONSTRAINT FK_advance_payment_company FOREIGN KEY (payingCompany_id) REFERENCES Company (id),
                    CONSTRAINT FK_advance_payment_farmer FOREIGN KEY (farmer_id) REFERENCES UserCustomer (id),
                    CONSTRAINT FK_advance_payment_collection_point FOREIGN KEY (collectionPoint_id) REFERENCES Facility (id),
                    CONSTRAINT FK_advance_payment_recorded_by FOREIGN KEY (recordedBy_id) REFERENCES "User" (id),
                    CONSTRAINT FK_advance_payment_receipt_document FOREIGN KEY (receiptDocument_id) REFERENCES Document (id),
                    CONSTRAINT FK_advance_payment_confirmed_by FOREIGN KEY (confirmedBy_id) REFERENCES "User" (id),
                    CONSTRAINT FK_advance_payment_confirmed_by_company FOREIGN KEY (confirmedByCompany_id) REFERENCES Company (id)
                )
                """).executeUpdate();
        em.createNativeQuery("CREATE INDEX IF NOT EXISTS idx_advance_payment_company_season "
                + "ON AdvancePayment (payingCompany_id, season)").executeUpdate();
        em.createNativeQuery("CREATE INDEX IF NOT EXISTS idx_advance_payment_farmer_status "
                + "ON AdvancePayment (farmer_id, status)").executeUpdate();
        em.createNativeQuery("CREATE INDEX IF NOT EXISTS idx_advance_payment_collection_point "
                + "ON AdvancePayment (collectionPoint_id)").executeUpdate();

        em.createNativeQuery("""
                CREATE TABLE IF NOT EXISTS AdvanceAllocation (
                    id BIGINT GENERATED BY DEFAULT AS IDENTITY NOT NULL,
                    creationTimestamp TIMESTAMP(6) NOT NULL,
                    updateTimestamp TIMESTAMP(6) NOT NULL,
                    entityVersion BIGINT NOT NULL,
                    advancePayment_id BIGINT NOT NULL,
                    stockOrder_id BIGINT NOT NULL,
                    payment_id BIGINT,
                    amount NUMERIC(38,2) NOT NULL,
                    currency VARCHAR(255) NOT NULL,
                    status VARCHAR(40) NOT NULL,
                    recordedAt TIMESTAMP(6) NOT NULL,
                    recordedBy_id BIGINT NOT NULL,
                    confirmedAt TIMESTAMP(6),
                    confirmedBy_id BIGINT,
                    reversalOf_id BIGINT,
                    PRIMARY KEY (id),
                    CONSTRAINT FK_advance_allocation_payment FOREIGN KEY (advancePayment_id) REFERENCES AdvancePayment (id),
                    CONSTRAINT FK_advance_allocation_stock_order FOREIGN KEY (stockOrder_id) REFERENCES StockOrder (id),
                    CONSTRAINT FK_advance_allocation_payment_record FOREIGN KEY (payment_id) REFERENCES Payment (id),
                    CONSTRAINT FK_advance_allocation_recorded_by FOREIGN KEY (recordedBy_id) REFERENCES "User" (id),
                    CONSTRAINT FK_advance_allocation_confirmed_by FOREIGN KEY (confirmedBy_id) REFERENCES "User" (id),
                    CONSTRAINT FK_advance_allocation_reversal_of FOREIGN KEY (reversalOf_id) REFERENCES AdvanceAllocation (id)
                )
                """).executeUpdate();
        em.createNativeQuery("CREATE INDEX IF NOT EXISTS idx_advance_allocation_lookup "
                + "ON AdvanceAllocation (advancePayment_id, stockOrder_id, payment_id)").executeUpdate();
        em.createNativeQuery("CREATE INDEX IF NOT EXISTS idx_advance_allocation_stock_order "
                + "ON AdvanceAllocation (stockOrder_id)").executeUpdate();
        em.createNativeQuery("CREATE INDEX IF NOT EXISTS idx_advance_allocation_status "
                + "ON AdvanceAllocation (advancePayment_id, status)").executeUpdate();

        em.createNativeQuery("""
                CREATE TABLE IF NOT EXISTS AdvanceAdjustment (
                    id BIGINT GENERATED BY DEFAULT AS IDENTITY NOT NULL,
                    creationTimestamp TIMESTAMP(6) NOT NULL,
                    updateTimestamp TIMESTAMP(6) NOT NULL,
                    entityVersion BIGINT NOT NULL,
                    advancePayment_id BIGINT NOT NULL,
                    allocation_id BIGINT,
                    amount NUMERIC(38,2) NOT NULL,
                    type VARCHAR(40) NOT NULL,
                    reason VARCHAR(500) NOT NULL,
                    status VARCHAR(40) NOT NULL,
                    recordedAt TIMESTAMP(6) NOT NULL,
                    recordedBy_id BIGINT NOT NULL,
                    approvedAt TIMESTAMP(6),
                    approvedBy_id BIGINT,
                    PRIMARY KEY (id),
                    CONSTRAINT FK_advance_adjustment_payment FOREIGN KEY (advancePayment_id) REFERENCES AdvancePayment (id),
                    CONSTRAINT FK_advance_adjustment_allocation FOREIGN KEY (allocation_id) REFERENCES AdvanceAllocation (id),
                    CONSTRAINT FK_advance_adjustment_recorded_by FOREIGN KEY (recordedBy_id) REFERENCES "User" (id),
                    CONSTRAINT FK_advance_adjustment_approved_by FOREIGN KEY (approvedBy_id) REFERENCES "User" (id)
                )
                """).executeUpdate();
        em.createNativeQuery("CREATE INDEX IF NOT EXISTS idx_advance_adjustment_payment_status "
                + "ON AdvanceAdjustment (advancePayment_id, status)").executeUpdate();
        em.createNativeQuery("CREATE INDEX IF NOT EXISTS idx_advance_adjustment_allocation "
                + "ON AdvanceAdjustment (allocation_id)").executeUpdate();
    }
}
