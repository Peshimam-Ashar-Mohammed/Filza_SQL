package com.filza.catalog;

import java.util.Objects;

/**
 * Immutable metadata describing a single table column.
 */
public record ColumnMetadata(
        String name,
        DataType type,
        boolean primaryKey,
        boolean unique,
        boolean nullable,
        boolean hasDefault,
        Object defaultValue
) {
    public ColumnMetadata {
        Objects.requireNonNull(name, "column name must not be null");
        Objects.requireNonNull(type, "column type must not be null");
        if (primaryKey) {
            unique = true;
            nullable = false;
        }
    }
}
