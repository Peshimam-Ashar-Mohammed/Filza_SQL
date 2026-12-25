package com.filza.storage.index;

import com.filza.catalog.ColumnMetadata;
import com.filza.catalog.IndexMetadata;
import com.filza.catalog.TableMetadata;
import com.filza.storage.StorageException;
import com.filza.storage.StorageManager;
import com.filza.storage.page.TableFile;
import com.filza.storage.record.StoredRecord;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Manages persisted {@link BPlusTree} indexes across databases and tables.
 */
public class IndexManager {

    private final StorageManager storageManager;
    private final Map<String, BPlusTree> loadedIndexes = new LinkedHashMap<>();
    private final java.util.Set<String> dirtyIndexes = new java.util.HashSet<>();

    public IndexManager(StorageManager storageManager) {
        this.storageManager = storageManager;
    }

    public BPlusTree getOrOpen(String dbName, TableMetadata table, IndexMetadata index) {
        String key = cacheKey(dbName, table.getName(), index.name());
        BPlusTree existing = loadedIndexes.get(key);
        if (existing != null) {
            return existing;
        }
        Path path = storageManager.getIndexFilePath(dbName, table.getName(), index.name());
        BPlusTree tree;
        if (Files.exists(path)) {
            tree = BPlusTree.load(path);
        } else {
            ColumnMetadata col = table.getColumn(index.columnName());
            tree = new BPlusTree(col.type(), index.unique());
            rebuildTree(dbName, table, index, tree);
            tree.save(path);
        }
        loadedIndexes.put(key, tree);
        return tree;
    }

    public BPlusTree buildAndSave(String dbName, TableMetadata table, IndexMetadata index) {
        ColumnMetadata col = table.getColumn(index.columnName());
        BPlusTree tree = new BPlusTree(col.type(), index.unique());
        rebuildTree(dbName, table, index, tree);
        Path path = storageManager.getIndexFilePath(dbName, table.getName(), index.name());
        tree.save(path);
        loadedIndexes.put(cacheKey(dbName, table.getName(), index.name()), tree);
        return tree;
    }

    private void rebuildTree(String dbName, TableMetadata table, IndexMetadata index, BPlusTree tree) {
        int colIdx = table.requireColumnIndex(index.columnName());
        TableFile tf = storageManager.openTable(dbName, table);
        for (StoredRecord record : tf.scanAll()) {
            tree.insert(record.getValue(colIdx), record.getRowId());
        }
    }

    public void checkUniqueConstraints(String dbName, TableMetadata table, Object[] values, Long ignoreRowId) {
        for (IndexMetadata index : table.getIndexes()) {
            if (!index.unique()) {
                continue;
            }
            int colIdx = table.requireColumnIndex(index.columnName());
            Object key = values[colIdx];
            if (key == null) {
                continue;
            }
            BPlusTree tree = getOrOpen(dbName, table, index);
            for (Long existingRowId : tree.find(key)) {
                if (ignoreRowId == null || !ignoreRowId.equals(existingRowId)) {
                    throw new StorageException("Duplicate value " + key + " violates UNIQUE constraint on column '"
                            + index.columnName() + "' (index '" + index.name() + "')");
                }
            }
        }
    }

    public void onInsert(String dbName, TableMetadata table, long rowId, Object[] values) {
        for (IndexMetadata index : table.getIndexes()) {
            int colIdx = table.requireColumnIndex(index.columnName());
            BPlusTree tree = getOrOpen(dbName, table, index);
            tree.insert(values[colIdx], rowId);
            dirtyIndexes.add(cacheKey(dbName, table.getName(), index.name()));
        }
    }

    public void onDelete(String dbName, TableMetadata table, long rowId, Object[] oldValues) {
        for (IndexMetadata index : table.getIndexes()) {
            int colIdx = table.requireColumnIndex(index.columnName());
            BPlusTree tree = getOrOpen(dbName, table, index);
            tree.delete(oldValues[colIdx], rowId);
            dirtyIndexes.add(cacheKey(dbName, table.getName(), index.name()));
        }
    }

    public void onUpdate(String dbName, TableMetadata table, long rowId, Object[] oldValues, Object[] newValues) {
        for (IndexMetadata index : table.getIndexes()) {
            int colIdx = table.requireColumnIndex(index.columnName());
            Object oldKey = oldValues[colIdx];
            Object newKey = newValues[colIdx];
            if (oldKey == null && newKey == null) {
                continue;
            }
            if (oldKey != null && newKey != null && com.filza.catalog.DataType.compareValues(oldKey, newKey) == 0) {
                continue; // Avoid unnecessary B+ tree mutation and disk save when key is unchanged
            }
            BPlusTree tree = getOrOpen(dbName, table, index);
            tree.delete(oldKey, rowId);
            tree.insert(newKey, rowId);
            dirtyIndexes.add(cacheKey(dbName, table.getName(), index.name()));
        }
    }

    public void dropIndex(String dbName, String tableName, String indexName) {
        String key = cacheKey(dbName, tableName, indexName);
        loadedIndexes.remove(key);
        dirtyIndexes.remove(key);
        Path path = storageManager.getIndexFilePath(dbName, tableName, indexName);
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            throw new StorageException("Failed to delete index file: " + path, e);
        }
    }

    public void dropTableIndexes(String dbName, TableMetadata table) {
        for (IndexMetadata index : table.getIndexes()) {
            dropIndex(dbName, table.getName(), index.name());
        }
    }

    /**
     * Flushes all dirty in-memory B+ tree indexes atomically to disk before commit/checkpoint.
     */
    public void flushAll() {
        for (String key : new java.util.ArrayList<>(dirtyIndexes)) {
            BPlusTree tree = loadedIndexes.get(key);
            if (tree != null) {
                String[] parts = key.split("\\|", 3);
                if (parts.length == 3) {
                    Path path = storageManager.getIndexFilePath(parts[0], parts[1], parts[2]);
                    tree.save(path);
                }
            }
        }
        dirtyIndexes.clear();
    }

    public void clearCacheForDatabase(String dbName) {
        String prefix = dbName.toLowerCase(Locale.ROOT) + "|";
        loadedIndexes.entrySet().removeIf(e -> e.getKey().startsWith(prefix));
        dirtyIndexes.removeIf(k -> k.startsWith(prefix));
    }

    private void save(String dbName, TableMetadata table, IndexMetadata index, BPlusTree tree) {
        tree.save(storageManager.getIndexFilePath(dbName, table.getName(), index.name()));
    }

    private String cacheKey(String dbName, String tableName, String indexName) {
        return dbName.toLowerCase(Locale.ROOT) + "|"
                + tableName.toLowerCase(Locale.ROOT) + "|"
                + indexName.toLowerCase(Locale.ROOT);
    }
}
