package com.filza.history;

import com.filza.storage.StorageCorruptionException;
import com.filza.storage.StorageException;
import com.filza.storage.StorageLimits;
import com.filza.storage.codec.BinaryIo;
import com.filza.transaction.wal.WalRecord;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.zip.CRC32;

/**
 * Persists mutation history ({@code history.flog}) in a custom CRC32-checked binary format
 * so {@code SHOW HISTORY}, {@code UNDO LAST}, and {@code UNDO <id>} work across restarts.
 */
public class HistoryManager {

    private static final byte[] MAGIC = {'F', 'L', 'Z', 'H'};
    private static final short FORMAT_VERSION = 1;

    private final Path historyFile;
    private final StorageLimits limits;
    private final List<HistoryEntry> entries = new ArrayList<>();
    private long nextOperationId = 1L;

    public HistoryManager(Path dataDirectory) {
        this(dataDirectory, StorageLimits.defaults());
    }

    public HistoryManager(Path dataDirectory, StorageLimits limits) {
        this.historyFile = dataDirectory.resolve("history.flog");
        this.limits = limits;
    }

    public void load() {
        entries.clear();
        nextOperationId = 1L;
        if (!Files.exists(historyFile)) {
            return;
        }
        byte[] allBytes = BinaryIo.readFileBounded(historyFile, limits.maxPayloadBytes() + 64L, "history file");
        if (allBytes.length < MAGIC.length + 2 + 4 + 4) {
            throw new StorageCorruptionException("Truncated history file: " + historyFile);
        }
        ByteBuffer buf = ByteBuffer.wrap(allBytes);
        byte[] magic = new byte[4];
        buf.get(magic);
        for (int i = 0; i < MAGIC.length; i++) {
            if (magic[i] != MAGIC[i]) {
                throw new StorageCorruptionException("Invalid magic bytes in history file: " + historyFile);
            }
        }
        short version = buf.getShort();
        if (version != FORMAT_VERSION) {
            throw new StorageCorruptionException("Unsupported history format version: " + version);
        }
        int payloadLen = buf.getInt();
        if (payloadLen < 0 || payloadLen > limits.maxPayloadBytes() || buf.remaining() != payloadLen + 4) {
            throw new StorageCorruptionException("Corrupt history file length: " + historyFile);
        }
        byte[] payload = new byte[payloadLen];
        buf.get(payload);
        long storedCrc = Integer.toUnsignedLong(buf.getInt());

        CRC32 crc = new CRC32();
        crc.update(payload);
        if (crc.getValue() != storedCrc) {
            throw new StorageCorruptionException("CRC32 mismatch in history file: " + historyFile);
        }

        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload))) {
            int count = BinaryIo.readBoundedCount(in, limits.maxHistoryEntries(), "history entry");
            for (int i = 0; i < count; i++) {
                long opId = in.readLong();
                long ts = in.readLong();
                String opType = readString(in);
                String db = readString(in);
                String tbl = readString(in);
                String summary = readString(in);
                boolean undone = in.readBoolean();
                int changeCount = BinaryIo.readBoundedCount(in, limits.maxChangesPerHistoryEntry(), "history change");
                List<WalRecord> changes = new ArrayList<>(Math.min(changeCount, 1024));
                for (int c = 0; c < changeCount; c++) {
                    long lsn = in.readLong();
                    long txId = in.readLong();
                    WalRecord.OpType recOp = WalRecord.OpType.fromCode(in.readByte());
                    String cDb = readString(in);
                    String cTbl = readString(in);
                    long rowId = in.readLong();
                    byte[] before = BinaryIo.readBoundedBytes(in, limits.maxRecordBytes(), "history beforeImage");
                    byte[] after = BinaryIo.readBoundedBytes(in, limits.maxRecordBytes(), "history afterImage");
                    changes.add(new WalRecord(lsn, txId, recOp, cDb, cTbl, rowId, before, after));
                }
                entries.add(new HistoryEntry(opId, ts, opType, db, tbl, summary, changes, undone));
                if (opId >= nextOperationId) {
                    nextOperationId = opId + 1;
                }
            }
            BinaryIo.verifyNoTrailingBytes(in, "history payload");
        } catch (IOException | IllegalArgumentException e) {
            throw new StorageCorruptionException("Corrupt payload in history file: " + historyFile);
        }
    }

    public synchronized void save() {
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(baos)) {
                out.writeInt(entries.size());
                for (HistoryEntry entry : entries) {
                    out.writeLong(entry.getOperationId());
                    out.writeLong(entry.getTimestampEpochMillis());
                    writeString(out, entry.getOperationType());
                    writeString(out, entry.getDbName());
                    writeString(out, entry.getTableName());
                    writeString(out, entry.getStatementSummary());
                    out.writeBoolean(entry.isUndone());
                    out.writeInt(entry.getChanges().size());
                    for (WalRecord r : entry.getChanges()) {
                        out.writeLong(r.lsn());
                        out.writeLong(r.txId());
                        out.writeByte(r.opType().getCode());
                        writeString(out, r.dbName());
                        writeString(out, r.tableName());
                        out.writeLong(r.rowId());
                        out.writeInt(r.beforeImage().length);
                        out.write(r.beforeImage());
                        out.writeInt(r.afterImage().length);
                        out.write(r.afterImage());
                    }
                }
            }
            byte[] payload = baos.toByteArray();
            CRC32 crc = new CRC32();
            crc.update(payload);

            ByteBuffer buf = ByteBuffer.allocate(MAGIC.length + 2 + 4 + payload.length + 4);
            buf.put(MAGIC);
            buf.putShort(FORMAT_VERSION);
            buf.putInt(payload.length);
            buf.put(payload);
            buf.putInt((int) crc.getValue());

            BinaryIo.writeAtomic(historyFile, buf.array());
        } catch (IOException e) {
            throw new StorageException("Failed to persist history file: " + historyFile, e);
        }
    }

    public synchronized HistoryEntry record(
            String operationType,
            String dbName,
            String tableName,
            String summary,
            List<WalRecord> changes
    ) {
        HistoryEntry entry = new HistoryEntry(
                nextOperationId++,
                System.currentTimeMillis(),
                operationType,
                dbName,
                tableName,
                summary,
                changes,
                false
        );
        entries.add(entry);
        // Evict oldest entries only when exceeding configured history limit
        while (entries.size() > limits.maxHistoryEntries()) {
            entries.remove(0);
        }
        save();
        return entry;
    }

    public synchronized List<HistoryEntry> getEntries() {
        return Collections.unmodifiableList(new ArrayList<>(entries));
    }

    public synchronized Optional<HistoryEntry> findLastUndoable() {
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (entries.get(i).isUndoable()) {
                return Optional.of(entries.get(i));
            }
        }
        return Optional.empty();
    }

    public synchronized Optional<HistoryEntry> findById(long operationId) {
        return entries.stream().filter(e -> e.getOperationId() == operationId).findFirst();
    }

    public synchronized void markUndone(HistoryEntry entry) {
        entry.markUndone();
        save();
    }

    private static void writeString(DataOutputStream out, String s) throws IOException {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private String readString(DataInputStream in) throws IOException {
        return BinaryIo.readBoundedString(in, limits.maxStringBytes(), "history string");
    }
}
