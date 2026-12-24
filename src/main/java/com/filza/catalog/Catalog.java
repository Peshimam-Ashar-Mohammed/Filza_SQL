package com.filza.catalog;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.zip.CRC32;

/**
 * Persistent database catalog managing databases, tables, columns, indexes, and statistics.
 * <p>
 * Persisted in a custom binary format ({@code catalog.fdb}) with magic bytes
 * {@code "FLZC"}, format version, and a CRC32 integrity checksum.
 * </p>
 */
public class Catalog {

    private static final byte[] MAGIC = {'F', 'L', 'Z', 'C'};
    private static final short FORMAT_VERSION = 1;

    private final Path catalogFile;
    private final Map<String, DatabaseMetadata> databasesByLowerName = new LinkedHashMap<>();
    private String currentDatabase;

    public Catalog(Path dataDirectory) {
        this.catalogFile = dataDirectory.resolve("catalog.fdb");
    }

    public Path getCatalogFile() {
        return catalogFile;
    }

    public void load() {
        databasesByLowerName.clear();
        if (!Files.exists(catalogFile)) {
            return;
        }
        byte[] allBytes;
        try {
            allBytes = Files.readAllBytes(catalogFile);
        } catch (IOException e) {
            throw new CatalogException("Failed to read catalog file: " + catalogFile, e);
        }

        if (allBytes.length < MAGIC.length + 2 + 4 + 4) {
            throw new CatalogException("Corrupt catalog file (truncated header): " + catalogFile);
        }

        ByteBuffer buf = ByteBuffer.wrap(allBytes);
        byte[] magic = new byte[4];
        buf.get(magic);
        for (int i = 0; i < MAGIC.length; i++) {
            if (magic[i] != MAGIC[i]) {
                throw new CatalogException("Corrupt catalog file (invalid magic bytes): " + catalogFile);
            }
        }
        short version = buf.getShort();
        if (version != FORMAT_VERSION) {
            throw new CatalogException("Unsupported catalog format version: " + version);
        }
        int payloadLength = buf.getInt();
        if (payloadLength < 0 || buf.remaining() != payloadLength + 4) {
            throw new CatalogException("Corrupt catalog file (length mismatch): " + catalogFile);
        }
        byte[] payload = new byte[payloadLength];
        buf.get(payload);
        long storedChecksum = Integer.toUnsignedLong(buf.getInt());

        CRC32 crc = new CRC32();
        crc.update(payload);
        if (crc.getValue() != storedChecksum) {
            throw new CatalogException("Corrupt catalog file (CRC32 checksum mismatch): " + catalogFile);
        }

        decodePayload(payload);
    }

    public void save() {
        try {
            Files.createDirectories(catalogFile.getParent());
            byte[] payload = encodePayload();

            CRC32 crc = new CRC32();
            crc.update(payload);

            ByteBuffer buf = ByteBuffer.allocate(MAGIC.length + 2 + 4 + payload.length + 4);
            buf.put(MAGIC);
            buf.putShort(FORMAT_VERSION);
            buf.putInt(payload.length);
            buf.put(payload);
            buf.putInt((int) crc.getValue());

            Path tempFile = catalogFile.resolveSibling(catalogFile.getFileName() + ".tmp");
            Files.write(tempFile, buf.array());
            try {
                Files.move(tempFile, catalogFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tempFile, catalogFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new CatalogException("Failed to persist catalog file: " + catalogFile, e);
        }
    }

    private byte[] encodePayload() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(baos)) {
            out.writeBoolean(currentDatabase != null);
            if (currentDatabase != null) {
                writeString(out, currentDatabase);
            }
            out.writeInt(databasesByLowerName.size());
            for (DatabaseMetadata db : databasesByLowerName.values()) {
                writeString(out, db.getName());
                List<TableMetadata> tables = db.getTables();
                out.writeInt(tables.size());
                for (TableMetadata table : tables) {
                    writeString(out, table.getName());
                    out.writeLong(table.getEstimatedRowCount());
                    out.writeLong(table.getLastAnalyzedEpochMillis());
                    List<ColumnMetadata> cols = table.getColumns();
                    out.writeInt(cols.size());
                    for (ColumnMetadata col : cols) {
                        writeString(out, col.name());
                        out.writeByte(col.type().getCode());
                        out.writeBoolean(col.primaryKey());
                        out.writeBoolean(col.unique());
                        out.writeBoolean(col.nullable());
                        out.writeBoolean(col.hasDefault());
                        if (col.hasDefault()) {
                            writeValue(out, col.type(), col.defaultValue());
                        }
                    }
                    List<IndexMetadata> indexes = table.getIndexes();
                    out.writeInt(indexes.size());
                    for (IndexMetadata idx : indexes) {
                        writeString(out, idx.name());
                        writeString(out, idx.columnName());
                        out.writeBoolean(idx.unique());
                    }
                    Map<String, Long> stats = table.getDistinctCountsByLowerCol();
                    out.writeInt(stats.size());
                    for (Map.Entry<String, Long> entry : stats.entrySet()) {
                        writeString(out, entry.getKey());
                        out.writeLong(entry.getValue());
                    }
                }
            }
        }
        return baos.toByteArray();
    }

    private void decodePayload(byte[] payload) {
        try (DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(payload))) {
            boolean hasCurrent = in.readBoolean();
            this.currentDatabase = hasCurrent ? readString(in) : null;

            int dbCount = in.readInt();
            for (int d = 0; d < dbCount; d++) {
                DatabaseMetadata db = new DatabaseMetadata(readString(in));
                int tableCount = in.readInt();
                for (int t = 0; t < tableCount; t++) {
                    String tableName = readString(in);
                    long estRows = in.readLong();
                    long analyzedAt = in.readLong();
                    int colCount = in.readInt();
                    List<ColumnMetadata> cols = new ArrayList<>(colCount);
                    for (int c = 0; c < colCount; c++) {
                        String colName = readString(in);
                        DataType type = DataType.fromCode(in.readByte());
                        boolean pk = in.readBoolean();
                        boolean unique = in.readBoolean();
                        boolean nullable = in.readBoolean();
                        boolean hasDefault = in.readBoolean();
                        Object defaultVal = hasDefault ? readValue(in, type) : null;
                        cols.add(new ColumnMetadata(colName, type, pk, unique, nullable, hasDefault, defaultVal));
                    }
                    TableMetadata table = new TableMetadata(tableName, cols);
                    int idxCount = in.readInt();
                    for (int i = 0; i < idxCount; i++) {
                        String idxName = readString(in);
                        String colName = readString(in);
                        boolean unique = in.readBoolean();
                        table.addIndex(new IndexMetadata(idxName, tableName, colName, unique));
                    }
                    int statCount = in.readInt();
                    Map<String, Long> stats = new LinkedHashMap<>();
                    for (int s = 0; s < statCount; s++) {
                        stats.put(readString(in), in.readLong());
                    }
                    table.updateStatistics(estRows, stats, analyzedAt);
                    db.addTable(table);
                }
                databasesByLowerName.put(db.getName().toLowerCase(Locale.ROOT), db);
            }
            if (currentDatabase != null && !databasesByLowerName.containsKey(currentDatabase.toLowerCase(Locale.ROOT))) {
                currentDatabase = null;
            }
        } catch (IOException e) {
            throw new CatalogException("Corrupt catalog payload in " + catalogFile, e);
        }
    }

    private static void writeString(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static String readString(DataInputStream in) throws IOException {
        int len = in.readInt();
        if (len < 0) {
            throw new CatalogException("Corrupt negative string length in catalog");
        }
        byte[] bytes = in.readNBytes(len);
        if (bytes.length != len) {
            throw new CatalogException("Unexpected EOF reading string in catalog");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void writeValue(DataOutputStream out, DataType type, Object value) throws IOException {
        out.writeBoolean(value == null);
        if (value == null) {
            return;
        }
        switch (type) {
            case INT -> out.writeInt(((Number) value).intValue());
            case BIGINT -> out.writeLong(((Number) value).longValue());
            case DECIMAL -> out.writeDouble(((Number) value).doubleValue());
            case BOOLEAN -> out.writeBoolean((Boolean) value);
            case TEXT -> writeString(out, value.toString());
        }
    }

    private static Object readValue(DataInputStream in, DataType type) throws IOException {
        boolean isNull = in.readBoolean();
        if (isNull) {
            return null;
        }
        return switch (type) {
            case INT -> in.readInt();
            case BIGINT -> in.readLong();
            case DECIMAL -> in.readDouble();
            case BOOLEAN -> in.readBoolean();
            case TEXT -> readString(in);
        };
    }

    // ---- Database & Table Operations ----

    public DatabaseMetadata createDatabase(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        if (databasesByLowerName.containsKey(key)) {
            throw new CatalogException("Database '" + name + "' already exists");
        }
        DatabaseMetadata db = new DatabaseMetadata(name);
        databasesByLowerName.put(key, db);
        save();
        return db;
    }

    public DatabaseMetadata dropDatabase(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        DatabaseMetadata removed = databasesByLowerName.remove(key);
        if (removed == null) {
            throw new CatalogException("Database '" + name + "' does not exist");
        }
        if (currentDatabase != null && currentDatabase.equalsIgnoreCase(name)) {
            currentDatabase = null;
        }
        save();
        return removed;
    }

    public void useDatabase(String name) {
        DatabaseMetadata db = requireDatabase(name);
        this.currentDatabase = db.getName();
        save();
    }

    public String closeDatabase() {
        String previous = this.currentDatabase;
        this.currentDatabase = null;
        save();
        return previous;
    }

    public String getCurrentDatabaseName() {
        return currentDatabase;
    }

    public DatabaseMetadata requireCurrentDatabase() {
        if (currentDatabase == null) {
            throw new CatalogException("No database selected. Use 'OPEN DATABASE <name>;' (or 'USE <name>;') first.");
        }
        return requireDatabase(currentDatabase);
    }

    public Optional<DatabaseMetadata> findDatabase(String name) {
        if (name == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(databasesByLowerName.get(name.toLowerCase(Locale.ROOT)));
    }

    public DatabaseMetadata requireDatabase(String name) {
        return findDatabase(name)
                .orElseThrow(() -> new CatalogException("Database '" + name + "' does not exist"));
    }

    public List<DatabaseMetadata> getDatabases() {
        return Collections.unmodifiableList(new ArrayList<>(databasesByLowerName.values()));
    }

    public TableMetadata createTable(String dbName, TableMetadata table) {
        DatabaseMetadata db = requireDatabase(dbName);
        db.addTable(table);
        // Automatically register unique B+ tree indexes for PRIMARY KEY and UNIQUE columns
        for (ColumnMetadata col : table.getColumns()) {
            if (col.primaryKey()) {
                String pkIdxName = "pk_" + table.getName().toLowerCase(Locale.ROOT) + "_" + col.name().toLowerCase(Locale.ROOT);
                table.addIndex(new IndexMetadata(pkIdxName, table.getName(), col.name(), true));
            } else if (col.unique()) {
                String uqIdxName = "uq_" + table.getName().toLowerCase(Locale.ROOT) + "_" + col.name().toLowerCase(Locale.ROOT);
                table.addIndex(new IndexMetadata(uqIdxName, table.getName(), col.name(), true));
            }
        }
        save();
        return table;
    }

    public TableMetadata dropTable(String dbName, String tableName) {
        DatabaseMetadata db = requireDatabase(dbName);
        TableMetadata removed = db.removeTable(tableName);
        save();
        return removed;
    }

    public IndexMetadata createIndex(String dbName, IndexMetadata index) {
        TableMetadata table = requireDatabase(dbName).requireTable(index.tableName());
        table.requireColumnIndex(index.columnName());
        table.addIndex(index);
        save();
        return index;
    }

    public IndexMetadata dropIndex(String dbName, String tableName, String indexName) {
        DatabaseMetadata db = requireDatabase(dbName);
        if (tableName != null) {
            TableMetadata table = db.requireTable(tableName);
            IndexMetadata removed = table.removeIndex(indexName);
            save();
            return removed;
        }
        for (TableMetadata table : db.getTables()) {
            if (table.findIndex(indexName).isPresent()) {
                IndexMetadata removed = table.removeIndex(indexName);
                save();
                return removed;
            }
        }
        throw new CatalogException("Index '" + indexName + "' does not exist in database '" + dbName + "'");
    }
}
