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
 * Metadata for a table, including columns, indexes, and analyzer statistics.
 */
public class TableMetadata {

    private final String name;
    private final List<ColumnMetadata> columns;
    private final Map<String, Integer> columnIndexByLowerName = new LinkedHashMap<>();
    private final Map<String, IndexMetadata> indexesByLowerName = new LinkedHashMap<>();
    private long estimatedRowCount;
    private Map<String, Long> distinctCountsByLowerCol = new LinkedHashMap<>();
    private long lastAnalyzedEpochMillis;

    public TableMetadata(String name, List<ColumnMetadata> columns) {
        this.name = Objects.requireNonNull(name, "table name must not be null");
        this.columns = List.copyOf(Objects.requireNonNull(columns, "columns must not be null"));
        for (int i = 0; i < this.columns.size(); i++) {
            String key = this.columns.get(i).name().toLowerCase(Locale.ROOT);
            if (columnIndexByLowerName.containsKey(key)) {
                throw new CatalogException("Duplicate column '" + this.columns.get(i).name() + "' in table '" + name + "'");
            }
            columnIndexByLowerName.put(key, i);
        }
    }

    public String getName() {
        return name;
    }

    public List<ColumnMetadata> getColumns() {
        return columns;
    }

    public Optional<Integer> findColumnIndex(String columnName) {
        if (columnName == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(columnIndexByLowerName.get(columnName.toLowerCase(Locale.ROOT)));
    }

    public int requireColumnIndex(String columnName) {
        return findColumnIndex(columnName)
                .orElseThrow(() -> new CatalogException("Column '" + columnName + "' does not exist in table '" + name + "'"));
    }

    public ColumnMetadata getColumn(String columnName) {
        return columns.get(requireColumnIndex(columnName));
    }

    public Optional<ColumnMetadata> getPrimaryKeyColumn() {
        return columns.stream().filter(ColumnMetadata::primaryKey).findFirst();
    }

    public List<IndexMetadata> getIndexes() {
        return Collections.unmodifiableList(new ArrayList<>(indexesByLowerName.values()));
    }

    public Optional<IndexMetadata> findIndex(String indexName) {
        return Optional.ofNullable(indexesByLowerName.get(indexName.toLowerCase(Locale.ROOT)));
    }

    public Optional<IndexMetadata> findIndexForColumn(String columnName) {
        String lower = columnName.toLowerCase(Locale.ROOT);
        return indexesByLowerName.values().stream()
                .filter(idx -> idx.columnName().equalsIgnoreCase(lower))
                .findFirst();
    }

    public void addIndex(IndexMetadata index) {
        String key = index.name().toLowerCase(Locale.ROOT);
        if (indexesByLowerName.containsKey(key)) {
            throw new CatalogException("Index '" + index.name() + "' already exists on table '" + name + "'");
        }
        indexesByLowerName.put(key, index);
    }

    public IndexMetadata removeIndex(String indexName) {
        IndexMetadata removed = indexesByLowerName.remove(indexName.toLowerCase(Locale.ROOT));
        if (removed == null) {
            throw new CatalogException("Index '" + indexName + "' does not exist on table '" + name + "'");
        }
        return removed;
    }

    public long getEstimatedRowCount() {
        return estimatedRowCount;
    }

    public Map<String, Long> getDistinctCountsByLowerCol() {
        return Collections.unmodifiableMap(distinctCountsByLowerCol);
    }

    public long getLastAnalyzedEpochMillis() {
        return lastAnalyzedEpochMillis;
    }

    public void updateStatistics(long rowCount, Map<String, Long> distinctCounts, long analyzedAtMillis) {
        this.estimatedRowCount = rowCount;
        this.distinctCountsByLowerCol = new LinkedHashMap<>(distinctCounts);
        this.lastAnalyzedEpochMillis = analyzedAtMillis;
    }
}
