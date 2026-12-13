package com.abelium.inatrace.db.migrations;

import com.abelium.inatrace.components.flyway.JpaMigration;
import jakarta.persistence.EntityManager;
import org.springframework.core.env.Environment;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Allows Nepali ({@code NE}) in every column that stores a {@code Language}.
 *
 * <p>Hibernate's {@code ddl-auto=update} never changes an existing column, so a database created
 * before {@code NE} existed keeps rejecting it: MySQL stores these columns as
 * {@code enum('DE','EN','ES','RW')}, PostgreSQL as a {@code varchar} with a check constraint that
 * lists the same values. This migration adds {@code NE} to both and keeps every value already
 * allowed. The values are written in the order Hibernate uses for each engine (sorted for a MySQL
 * enum, declaration order for a PostgreSQL check), so an upgraded schema matches a fresh one.
 *
 * <p>The migration is intentionally idempotent: a fresh schema already allows {@code NE} because
 * Hibernate creates it from the entity mapping before this migration runs, and a column stored as
 * a plain {@code varchar} without a check needs no change.
 */
public class V2026_12_11_12_00__Add_Nepali_Language implements JpaMigration {

    private static final String NEPALI = "NE";
    private static final String COLUMN = "language";
    private static final Pattern QUOTED_VALUE = Pattern.compile("'([^']*)'");

    private static final List<String> TABLES = List.of(
            "CompanyTranslation", "FacilityTranslation", "ProcessingActionTranslation",
            "ProcessingEvidenceFieldTranslation", "ProcessingEvidenceTypeTranslation",
            "ProductTypeTranslation", "SemiProductTranslation", "User", "User_AUD",
            "ProductLabel", "ProductSettings");

    @Override
    public void migrate(EntityManager em, Environment environment) {
        for (String table : TABLES) {
            allowNepali(em, table);
        }
    }

    /** Widens the {@code language} column of one table; visible for the migration test. */
    void allowNepali(EntityManager em, String table) {
        if (JpaMigrationSupport.isPostgreSql(em)) {
            widenCheckConstraint(em, table);
        } else {
            widenEnumColumn(em, table);
        }
    }

    private void widenEnumColumn(EntityManager em, String table) {
        List<?> rows = em.createNativeQuery("SELECT DATA_TYPE, COLUMN_TYPE, IS_NULLABLE, CHARACTER_SET_NAME, "
                        + "COLLATION_NAME, COLUMN_DEFAULT FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = :tableName AND COLUMN_NAME = :columnName")
                .setParameter("tableName", table)
                .setParameter("columnName", COLUMN)
                .getResultList();
        if (rows.isEmpty()) {
            return;
        }

        Object[] column = (Object[]) rows.get(0);
        if (!"enum".equalsIgnoreCase(String.valueOf(column[0]))) {
            return;
        }
        Set<String> values = new TreeSet<>(quotedValues(String.valueOf(column[1])));
        if (!values.add(NEPALI)) {
            return;
        }

        // MODIFY COLUMN replaces the whole definition, so restate what the column already has.
        StringBuilder definition = new StringBuilder("enum(").append(quoted(values)).append(')');
        if (column[3] != null) {
            definition.append(" CHARACTER SET ").append(column[3]);
        }
        if (column[4] != null) {
            definition.append(" COLLATE ").append(column[4]);
        }
        definition.append("YES".equals(String.valueOf(column[2])) ? " NULL" : " NOT NULL");
        if (column[5] != null) {
            definition.append(" DEFAULT '").append(column[5]).append('\'');
        }
        em.createNativeQuery("ALTER TABLE `" + table + "` MODIFY COLUMN `" + COLUMN + "` " + definition)
                .executeUpdate();
    }

    private void widenCheckConstraint(EntityManager em, String table) {
        List<?> rows = em.createNativeQuery("SELECT t.relname, c.conname, pg_get_constraintdef(c.oid) "
                        + "FROM pg_constraint c "
                        + "JOIN pg_class t ON t.oid = c.conrelid "
                        + "JOIN pg_namespace n ON n.oid = t.relnamespace "
                        + "JOIN pg_attribute a ON a.attrelid = t.oid AND c.conkey = ARRAY[a.attnum] "
                        + "WHERE n.nspname = current_schema() AND lower(t.relname) = lower(:tableName) "
                        + "AND a.attname = :columnName AND c.contype = 'c'")
                .setParameter("tableName", table)
                .setParameter("columnName", COLUMN)
                .getResultList();

        for (Object row : rows) {
            Object[] constraint = (Object[]) row;
            Set<String> values = quotedValues(String.valueOf(constraint[2]));
            if (values.isEmpty() || !values.add(NEPALI)) {
                continue;
            }
            String quotedTable = "\"" + constraint[0] + "\"";
            String quotedName = "\"" + constraint[1] + "\"";
            em.createNativeQuery("ALTER TABLE " + quotedTable + " DROP CONSTRAINT " + quotedName).executeUpdate();
            em.createNativeQuery("ALTER TABLE " + quotedTable + " ADD CONSTRAINT " + quotedName
                    + " CHECK (\"" + COLUMN + "\" IN (" + quoted(values) + "))").executeUpdate();
        }
    }

    private static Set<String> quotedValues(String definition) {
        Set<String> values = new LinkedHashSet<>();
        Matcher matcher = QUOTED_VALUE.matcher(definition);
        while (matcher.find()) {
            values.add(matcher.group(1));
        }
        return values;
    }

    private static String quoted(Set<String> values) {
        return values.stream().map(value -> "'" + value + "'").collect(Collectors.joining(","));
    }
}
