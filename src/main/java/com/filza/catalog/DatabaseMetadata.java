package com.filza.catalog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Metadata container for a single database and its tables.
 */
public class DatabaseMetadata {

    private final String name;
    private final Map<String, TableMetadata> tablesByLowerName = new LinkedHashMap<>();

    public DatabaseMetadata(String name) {
        this.name = Objects.requireNonNull(name, "database name must not be null");
    }

    public String getName() {
        return name;
    }

    public List<TableMetadata> getTables() {
        return Collections.unmodifiableList(new ArrayList<>(tablesByLowerName.values()));
    }

    public Optional<TableMetadata> findTable(String tableName) {
        if (tableName == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(tablesByLowerName.get(tableName.toLowerCase(Locale.ROOT)));
    }

    public TableMetadata requireTable(String tableName) {
        return findTable(tableName)
                .orElseThrow(() -> new CatalogException("Table '" + tableName + "' does not exist in database '" + name + "'"));
    }

    public void addTable(TableMetadata table) {
        String key = table.getName().toLowerCase(Locale.ROOT);
        if (tablesByLowerName.containsKey(key)) {
            throw new CatalogException("Table '" + table.getName() + "' already exists in database '" + name + "'");
        }
        tablesByLowerName.put(key, table);
    }

    public TableMetadata removeTable(String tableName) {
        TableMetadata removed = tablesByLowerName.remove(tableName.toLowerCase(Locale.ROOT));
        if (removed == null) {
            throw new CatalogException("Table '" + tableName + "' does not exist in database '" + name + "'");
        }
        return removed;
    }
}
