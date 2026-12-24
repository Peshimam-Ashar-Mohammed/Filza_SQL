package com.filza.catalog;

import java.util.Objects;

/**
 * Immutable metadata describing an index on a single table column.
 */
public record IndexMetadata(
        String name,
        String tableName,
        String columnName,
        boolean unique
) {
    public IndexMetadata {
        Objects.requireNonNull(name, "index name must not be null");
        Objects.requireNonNull(tableName, "table name must not be null");
        Objects.requireNonNull(columnName, "column name must not be null");
    }
}
