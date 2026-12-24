package com.filza.execution.operators;

import com.filza.catalog.ColumnMetadata;
import com.filza.catalog.TableMetadata;
import com.filza.execution.ExecutionException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Holds a single row's column values with both table-qualified and unqualified case-insensitive lookup.
 */
public class RowContext {

    private final Map<String, Object> valuesByLowerKey = new LinkedHashMap<>();
    private final List<Entry> orderedEntries = new ArrayList<>();

    public record Entry(String tableAlias, String columnName, Object value) {
    }

    public void addTableRow(String tableAlias, TableMetadata schema, Object[] values) {
        List<ColumnMetadata> cols = schema.getColumns();
        for (int i = 0; i < cols.size(); i++) {
            String colName = cols.get(i).name();
            Object val = values[i];
            orderedEntries.add(new Entry(tableAlias, colName, val));
            if (tableAlias != null) {
                valuesByLowerKey.put(tableAlias.toLowerCase(Locale.ROOT) + "." + colName.toLowerCase(Locale.ROOT), val);
            }
            valuesByLowerKey.put(schema.getName().toLowerCase(Locale.ROOT) + "." + colName.toLowerCase(Locale.ROOT), val);
            valuesByLowerKey.putIfAbsent(colName.toLowerCase(Locale.ROOT), val);
        }
    }

    public void putAlias(String alias, Object value) {
        valuesByLowerKey.put(alias.toLowerCase(Locale.ROOT), value);
    }

    public Object resolve(String tableQualifier, String columnName) {
        String colLower = columnName.toLowerCase(Locale.ROOT);
        if (tableQualifier != null) {
            String key = tableQualifier.toLowerCase(Locale.ROOT) + "." + colLower;
            if (valuesByLowerKey.containsKey(key)) {
                return valuesByLowerKey.get(key);
            }
            throw new ExecutionException("Unknown column '" + tableQualifier + "." + columnName + "'");
        }
        if (valuesByLowerKey.containsKey(colLower)) {
            return valuesByLowerKey.get(colLower);
        }
        throw new ExecutionException("Unknown column '" + columnName + "'");
    }

    public List<Entry> getOrderedEntries() {
        return orderedEntries;
    }

    public static RowContext combine(RowContext left, RowContext right) {
        RowContext combined = new RowContext();
        for (Entry e : left.orderedEntries) {
            combined.addEntry(e);
        }
        for (Entry e : right.orderedEntries) {
            combined.addEntry(e);
        }
        return combined;
    }

    private void addEntry(Entry e) {
        orderedEntries.add(e);
        if (e.tableAlias != null) {
            valuesByLowerKey.put(e.tableAlias.toLowerCase(Locale.ROOT) + "." + e.columnName.toLowerCase(Locale.ROOT), e.value);
        }
        valuesByLowerKey.putIfAbsent(e.columnName.toLowerCase(Locale.ROOT), e.value);
    }
}
