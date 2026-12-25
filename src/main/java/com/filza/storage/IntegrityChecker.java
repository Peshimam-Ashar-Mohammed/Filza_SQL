package com.filza.storage;

import com.filza.catalog.Catalog;
import com.filza.catalog.DatabaseMetadata;
import com.filza.catalog.IndexMetadata;
import com.filza.catalog.TableMetadata;
import com.filza.storage.index.BPlusTree;
import com.filza.storage.page.TableFile;
import com.filza.storage.record.StoredRecord;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Strictly read-only database integrity verifier powering {@code CHECK DATABASE;}.
 * Never modifies, deletes, or silently repairs any database file.
 */
public final class IntegrityChecker {

    private IntegrityChecker() {
    }

    public record Issue(String scope, String severity, String message) {
    }

    public record IntegrityReport(int databasesChecked, int tablesChecked, int indexesChecked, List<Issue> issues) {
        public boolean isHealthy() {
            return issues.isEmpty();
        }
    }

    public static IntegrityReport check(Catalog catalog, StorageManager storageManager, StorageLimits limits) {
        List<Issue> issues = new ArrayList<>();
        int dbCount = 0;
        int tableCount = 0;
        int indexCount = 0;

        for (DatabaseMetadata db : catalog.getDatabases()) {
            dbCount++;
            for (TableMetadata table : db.getTables()) {
                tableCount++;
                String tableScope = db.getName() + "." + table.getName();
                Path tablePath;
                try {
                    tablePath = storageManager.getTableFilePath(db.getName(), table.getName());
                } catch (RuntimeException e) {
                    issues.add(new Issue(tableScope, "ERROR", "Invalid table path: " + e.getMessage()));
                    continue;
                }
                if (!Files.exists(tablePath)) {
                    issues.add(new Issue(tableScope, "ERROR", "Missing table data file: " + tablePath.getFileName()));
                    continue;
                }

                List<StoredRecord> tableRows;
                try {
                    TableFile tf = storageManager.openTable(db.getName(), table);
                    tf.verifyIntegrity();
                    tableRows = tf.scanAll();
                } catch (RuntimeException e) {
                    issues.add(new Issue(tableScope, "ERROR", "Table integrity failure: " + e.getMessage()));
                    continue;
                }

                // Check for duplicate rowIds in table
                Set<Long> seenRowIds = new HashSet<>();
                Map<Long, StoredRecord> rowById = new HashMap<>(tableRows.size());
                for (StoredRecord rec : tableRows) {
                    if (!seenRowIds.add(rec.getRowId())) {
                        issues.add(new Issue(tableScope, "ERROR", "Duplicate rowId " + rec.getRowId() + " in table file"));
                    }
                    rowById.put(rec.getRowId(), rec);
                }

                // Verify every declared index exists, passes CRC32 + structural invariants, and matches table rows
                for (IndexMetadata idx : table.getIndexes()) {
                    indexCount++;
                    String idxScope = tableScope + "." + idx.name();
                    if (table.findColumnIndex(idx.columnName()).isEmpty()) {
                        issues.add(new Issue(idxScope, "ERROR", "Index references missing column '" + idx.columnName() + "'"));
                        continue;
                    }
                    Path idxPath = storageManager.getIndexFilePath(db.getName(), table.getName(), idx.name());
                    if (!Files.exists(idxPath)) {
                        issues.add(new Issue(idxScope, "ERROR", "Missing index file: " + idxPath.getFileName()));
                        continue;
                    }
                    try {
                        BPlusTree tree = BPlusTree.load(idxPath, limits);
                        tree.validateInvariants();
                        verifyIndexMatchesTable(idxScope, table, idx, tree, tableRows, rowById, issues);
                    } catch (RuntimeException e) {
                        issues.add(new Issue(idxScope, "ERROR", "Index integrity failure: " + e.getMessage()));
                    }
                }
            }
        }
        return new IntegrityReport(dbCount, tableCount, indexCount, List.copyOf(issues));
    }

    private static void verifyIndexMatchesTable(
            String scope,
            TableMetadata table,
            IndexMetadata idx,
            BPlusTree tree,
            List<StoredRecord> tableRows,
            Map<Long, StoredRecord> rowById,
            List<Issue> issues
    ) {
        int colIdx = table.requireColumnIndex(idx.columnName());
        List<BPlusTree.Entry> entries = tree.allEntries();

        long expectedNonNull = 0;
        for (StoredRecord rec : tableRows) {
            if (rec.getValue(colIdx) != null) {
                expectedNonNull++;
            }
        }
        if (entries.size() != expectedNonNull) {
            issues.add(new Issue(scope, "ERROR", "Index entry count (" + entries.size()
                    + ") does not match non-null table row count (" + expectedNonNull + ")"));
        }

        Set<Long> indexedRowIds = new HashSet<>(entries.size());
        for (BPlusTree.Entry entry : entries) {
            StoredRecord rec = rowById.get(entry.rowId());
            if (rec == null) {
                issues.add(new Issue(scope, "ERROR", "Dangling index entry pointing to missing rowId " + entry.rowId()));
                continue;
            }
            Object tableVal = rec.getValue(colIdx);
            if (tableVal == null || com.filza.catalog.DataType.compareValues(tableVal, entry.key()) != 0) {
                issues.add(new Issue(scope, "ERROR", "Index key mismatch for rowId " + entry.rowId()
                        + ": index=" + entry.key() + ", table=" + tableVal));
            }
            indexedRowIds.add(entry.rowId());
        }
        for (StoredRecord rec : tableRows) {
            if (rec.getValue(colIdx) != null && !indexedRowIds.contains(rec.getRowId())) {
                issues.add(new Issue(scope, "ERROR", "Table rowId " + rec.getRowId() + " missing from index"));
            }
        }
    }
}
