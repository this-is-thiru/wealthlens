package com.thiru.wealthlens.architecture;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Table;
import java.util.Map;

/**
 * A table lives in the schema named after the module that owns it (W-399, D-1190 C2a, C3a). The connection's schema is
 * {@code wealthlens}, which holds only Flyway's history, so a table whose annotation names no schema or another module's is not
 * found by Hibernate's validation at start; this names the mistake at build time instead, and keeps a module from mapping a
 * table that lives in another module's schema.
 */
final class ModuleSchemas {

    private static final String ROOT = "com.thiru.wealthlens.";

    /** Modules that became folders of another (W-677, W-679, W-690) and kept their schemas, so that no table moved. */
    private static final Map<String, String> SCHEMAS_KEPT = Map.of("portfolio.event", "corporate", "portfolio.charges", "brokercharges",
            "identity.auth", "auth", "identity.privacy", "shared", "tax.planning", "taxplanning");

    private ModuleSchemas() {
    }

    static ArchCondition<JavaClass> tableSchema() {
        return new ArchCondition<>("name its module's schema in @Table") {
            @Override
            public void check(JavaClass type, ConditionEvents events) {
                String schema = type.tryGetAnnotationOfType(Table.class).map(Table::schema).orElse("");
                String module = moduleOf(type);
                events.add(new SimpleConditionEvent(type, schema.equals(module), String.format(
                        "@Table(schema = \"%s\") on %s is not its module's schema \"%s\"", schema, type.getName(), module)));
            }
        };
    }

    static ArchCondition<JavaField> collectionTableSchema() {
        return new ArchCondition<>("name its module's schema in @CollectionTable") {
            @Override
            public void check(JavaField field, ConditionEvents events) {
                String schema = field.tryGetAnnotationOfType(CollectionTable.class).map(CollectionTable::schema).orElse("");
                String module = moduleOf(field.getOwner());
                events.add(new SimpleConditionEvent(field, schema.equals(module), String.format(
                        "@CollectionTable(schema = \"%s\") on %s.%s is not its module's schema \"%s\"", schema,
                        field.getOwner().getName(), field.getName(), module)));
            }
        };
    }

    private static String moduleOf(JavaClass type) {
        String rest = type.getPackageName().substring(ROOT.length());
        String[] segments = rest.split("\\.");
        String folder = segments.length > 1 ? segments[0] + "." + segments[1] : "";
        return SCHEMAS_KEPT.getOrDefault(folder, segments[0]);
    }
}
