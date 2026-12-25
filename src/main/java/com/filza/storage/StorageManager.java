package com.filza.storage;

import com.filza.catalog.TableMetadata;
import com.filza.storage.codec.BinaryIo;
import com.filza.storage.page.TableFile;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Coordinates database directories, table page files, and clean shutdown.
 */
public class StorageManager implements Closeable {

    private final Path dataDirectory;
    private final Map<String, TableFile> openTables = new LinkedHashMap<>();

    public StorageManager(Path dataDirectory) {
        this.dataDirectory = dataDirectory;
        try {
            Files.createDirectories(dataDirectory);
        } catch (IOException e) {
            throw new StorageException("Failed to create data directory: " + dataDirectory, e);
        }
    }

    public Path getDataDirectory() {
        return dataDirectory;
    }

    public Path getDatabaseDirectory(String dbName) {
        Path candidate = dataDirectory.resolve(sanitizeName(dbName, "database"));
        return BinaryIo.verifyContained(dataDirectory, candidate);
    }

    public Path getTableFilePath(String dbName, String tableName) {
        Path dbDir = getDatabaseDirectory(dbName);
        return BinaryIo.verifyContained(dbDir, dbDir.resolve(sanitizeName(tableName, "table") + ".fdt"));
    }

    public Path getIndexFilePath(String dbName, String tableName, String indexName) {
        Path dbDir = getDatabaseDirectory(dbName);
        String fileName = sanitizeName(tableName, "table") + "." + sanitizeName(indexName, "index") + ".fidx";
        return BinaryIo.verifyContained(dbDir, dbDir.resolve(fileName));
    }

    public void createDatabaseDirectory(String dbName) {
        try {
            Files.createDirectories(getDatabaseDirectory(dbName));
        } catch (IOException e) {
            throw new StorageException("Failed to create database directory for '" + dbName + "'", e);
        }
    }

    public synchronized void dropDatabaseDirectory(String dbName) {
        String prefix = dbName.toLowerCase(Locale.ROOT) + ".";
        openTables.entrySet().removeIf(entry -> {
            if (entry.getKey().startsWith(prefix)) {
                entry.getValue().close();
                return true;
            }
            return false;
        });

        Path dir = getDatabaseDirectory(dbName);
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    throw new StorageException("Failed to delete " + path, e);
                }
            });
        } catch (IOException e) {
            throw new StorageException("Failed to remove database directory for '" + dbName + "'", e);
        }
    }

    public synchronized TableFile openTable(String dbName, TableMetadata schema) {
        String key = tableKey(dbName, schema.getName());
        TableFile existing = openTables.get(key);
        if (existing != null) {
            return existing;
        }
        Path path = getTableFilePath(dbName, schema.getName());
        TableFile file = new TableFile(path, schema);
        openTables.put(key, file);
        return file;
    }

    public synchronized void dropTableFile(String dbName, String tableName) {
        String key = tableKey(dbName, tableName);
        TableFile existing = openTables.remove(key);
        if (existing != null) {
            existing.close();
        }
        try {
            Files.deleteIfExists(getTableFilePath(dbName, tableName));
        } catch (IOException e) {
            throw new StorageException("Failed to delete table file for '" + dbName + "." + tableName + "'", e);
        }
    }

    public synchronized long getTotalPagesRead() {
        long sum = 0;
        for (TableFile tf : openTables.values()) {
            sum += tf.getPagesRead();
        }
        return sum;
    }

    public synchronized void resetIoCounters() {
        for (TableFile tf : openTables.values()) {
            tf.resetIoCounters();
        }
    }

    public synchronized void flushAll() {
        for (TableFile tf : openTables.values()) {
            tf.flush();
        }
    }

    @Override
    public synchronized void close() {
        for (TableFile tf : openTables.values()) {
            tf.close();
        }
        openTables.clear();
    }

    private String tableKey(String dbName, String tableName) {
        return dbName.toLowerCase(Locale.ROOT) + "." + tableName.toLowerCase(Locale.ROOT);
    }

    private String sanitizeName(String name, String kind) {
        return BinaryIo.validateSafeIdentifier(name, kind);
    }
}
