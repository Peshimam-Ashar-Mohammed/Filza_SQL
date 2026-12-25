package com.filza.execution.operators;

import com.filza.catalog.ColumnMetadata;
import com.filza.catalog.TableMetadata;
import com.filza.execution.ExecutionException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Holds a single row's column values with both table-qualified and unqualified case-insensitive lookup.
 * Detects ambiguous unqualified column references across joined tables.
 */
public class RowContext {

    private final Map<String, Object> valuesByLowerKey = new LinkedHashMap<>();
    private final Map<String, Set<String>> sourcesByLowerCol = new LinkedHashMap<>();
    private final Set<String> explicitAliases = new LinkedHashSet<>();
    private final List<Entry> orderedEntries = new ArrayList<>();

    public record Entry(String tableAlias, String columnName, Object value) {
    }

    public void addTableRow(String tableAlias, TableMetadata schema, Object[] values) {
        List<ColumnMetadata> cols = schema.getColumns();
        String source = tableAlias != null ? tableAlias : schema.getName();
        for (int i = 0; i < cols.size(); i++) {
            String colName = cols.get(i).name();
            String colLower = colName.toLowerCase(Locale.ROOT);
            Object val = values[i];
            orderedEntries.add(new Entry(tableAlias, colName, val));
            if (tableAlias != null) {
                valuesByLowerKey.put(tableAlias.toLowerCase(Locale.ROOT) + "." + colLower, val);
            }
            valuesByLowerKey.put(schema.getName().toLowerCase(Locale.ROOT) + "." + colLower, val);
            valuesByLowerKey.putIfAbsent(colLower, val);
            sourcesByLowerCol.computeIfAbsent(colLower, k -> new LinkedHashSet<>()).add(source);
        }
    }

    public void putAlias(String alias, Object value) {
        String lower = alias.toLowerCase(Locale.ROOT);
        valuesByLowerKey.put(lower, value);
        explicitAliases.add(lower);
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
        if (explicitAliases.contains(colLower)) {
            return valuesByLowerKey.get(colLower);
        }
        Set<String> sources = sourcesByLowerCol.get(colLower);
        if (sources != null && sources.size() > 1) {
            List<String> qualified = sources.stream().map(s -> s + "." + columnName).toList();
            throw new ExecutionException("Ambiguous column '" + columnName
                    + "'. Qualify it as one of: " + String.join(", ", qualified));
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
        for (String alias : left.explicitAliases) {
            combined.putAlias(alias, left.valuesByLowerKey.get(alias));
        }
        for (String alias : right.explicitAliases) {
            combined.putAlias(alias, right.valuesByLowerKey.get(alias));
        }
        return combined;
    }

    private void addEntry(Entry e) {
        orderedEntries.add(e);
        String colLower = e.columnName.toLowerCase(Locale.ROOT);
        if (e.tableAlias != null) {
            valuesByLowerKey.put(e.tableAlias.toLowerCase(Locale.ROOT) + "." + colLower, e.value);
            sourcesByLowerCol.computeIfAbsent(colLower, k -> new LinkedHashSet<>()).add(e.tableAlias);
        }
        valuesByLowerKey.putIfAbsent(colLower, e.value);
    }
}
