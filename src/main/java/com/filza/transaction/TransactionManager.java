package com.filza.transaction;

import com.filza.catalog.Catalog;
import com.filza.catalog.DatabaseMetadata;
import com.filza.catalog.TableMetadata;
import com.filza.storage.StorageManager;
import com.filza.storage.codec.RecordCodec;
import com.filza.storage.index.IndexManager;
import com.filza.storage.page.TableFile;
import com.filza.storage.record.StoredRecord;
import com.filza.transaction.wal.WalRecord;
import com.filza.transaction.wal.WriteAheadLog;

import java.io.Closeable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Coordinates explicit transactions, WAL durability, rollback, and startup crash recovery.
 * <p>
 * Documented isolation model: single-writer local engine providing
 * <b>READ COMMITTED</b>-style rollback and atomic recovery of uncommitted writes.
 * </p>
 */
public class TransactionManager implements Closeable {

    private final WriteAheadLog wal;
    private final Catalog catalog;
    private final StorageManager storageManager;
    private final IndexManager indexManager;
    private Transaction activeTransaction;

    public TransactionManager(
            WriteAheadLog wal,
            Catalog catalog,
            StorageManager storageManager,
            IndexManager indexManager
    ) {
        this.wal = wal;
        this.catalog = catalog;
        this.storageManager = storageManager;
        this.indexManager = indexManager;
    }

    public boolean hasActiveTransaction() {
        return activeTransaction != null && activeTransaction.isActive();
    }

    public Transaction getActiveTransaction() {
        return activeTransaction;
    }

    public Transaction begin() {
        if (hasActiveTransaction()) {
            throw new IllegalStateException("Transaction #" + activeTransaction.getTxId()
                    + " is already active. COMMIT or ROLLBACK first.");
        }
        long txId = wal.allocateTxId();
        Transaction tx = new Transaction(txId);
        wal.append(txId, WalRecord.OpType.BEGIN, "", "", 0L, null, null, false);
        this.activeTransaction = tx;
        return tx;
    }

    public WalRecord recordMutation(
            WalRecord.OpType opType,
            String dbName,
            String tableName,
            long rowId,
            byte[] beforeImage,
            byte[] afterImage
    ) {
        if (hasActiveTransaction()) {
            WalRecord rec = wal.append(activeTransaction.getTxId(), opType, dbName, tableName, rowId, beforeImage, afterImage, false);
            activeTransaction.addRecord(rec);
            return rec;
        } else {
            // Auto-commit single-statement durability
            long txId = wal.allocateTxId();
            wal.append(txId, WalRecord.OpType.BEGIN, dbName, tableName, 0L, null, null, false);
            WalRecord rec = wal.append(txId, opType, dbName, tableName, rowId, beforeImage, afterImage, false);
            wal.append(txId, WalRecord.OpType.COMMIT, dbName, tableName, 0L, null, null, true);
            return rec;
        }
    }

    public long commit() {
        if (!hasActiveTransaction()) {
            throw new IllegalStateException("No active transaction to COMMIT.");
        }
        long txId = activeTransaction.getTxId();
        storageManager.flushAll();
        indexManager.flushAll();
        wal.append(txId, WalRecord.OpType.COMMIT, "", "", 0L, null, null, true);
        activeTransaction.markClosed();
        activeTransaction = null;
        return txId;
    }

    public int rollback() {
        if (!hasActiveTransaction()) {
            throw new IllegalStateException("No active transaction to ROLLBACK.");
        }
        Transaction tx = activeTransaction;
        List<WalRecord> records = tx.getRecords();
        int reverted = 0;
        for (int i = records.size() - 1; i >= 0; i--) {
            if (undoRecord(records.get(i))) {
                reverted++;
            }
        }
        storageManager.flushAll();
        indexManager.flushAll();
        wal.append(tx.getTxId(), WalRecord.OpType.ROLLBACK, "", "", 0L, null, null, true);
        tx.markClosed();
        activeTransaction = null;
        return reverted;
    }

    /**
     * Scans the WAL on engine startup.
     * Uncommitted transactions (neither COMMIT nor ROLLBACK recorded) are rolled back in reverse LSN order.
     * Committed transactions missing from disk are replayed idempotently.
     */
    public RecoveryReport recover() {
        List<WalRecord> records = wal.readAllRecords();
        if (records.isEmpty()) {
            return new RecoveryReport(0, 0);
        }

        Set<Long> committed = new HashSet<>();
        Set<Long> rolledBack = new HashSet<>();
        for (WalRecord r : records) {
            if (r.opType() == WalRecord.OpType.COMMIT) {
                committed.add(r.txId());
            } else if (r.opType() == WalRecord.OpType.ROLLBACK) {
                rolledBack.add(r.txId());
            }
        }

        int redone = 0;
        // REDO pass (forward)
        for (WalRecord r : records) {
            if (committed.contains(r.txId()) && isMutation(r.opType())) {
                if (redoRecord(r)) {
                    redone++;
                }
            }
        }

        int undone = 0;
        // UNDO pass (reverse) for in-flight transactions at crash time
        for (int i = records.size() - 1; i >= 0; i--) {
            WalRecord r = records.get(i);
            if (!committed.contains(r.txId()) && !rolledBack.contains(r.txId()) && isMutation(r.opType())) {
                if (undoRecord(r)) {
                    undone++;
                }
            }
        }

        if (redone > 0 || undone > 0) {
            storageManager.flushAll();
            indexManager.flushAll();
        }
        wal.truncateAfterCheckpoint();
        return new RecoveryReport(redone, undone);
    }

    public boolean redoRecord(WalRecord r) {
        Optional<TableContext> ctxOpt = resolveTable(r.dbName(), r.tableName());
        if (ctxOpt.isEmpty()) {
            return false;
        }
        TableContext ctx = ctxOpt.get();
        return switch (r.opType()) {
            case INSERT -> {
                if (ctx.tableFile.findByRowId(r.rowId()).isPresent()) {
                    yield false;
                }
                StoredRecord inserted = ctx.tableFile.insertRawBytes(r.rowId(), r.afterImage());
                indexManager.onInsert(r.dbName(), ctx.schema, inserted.getRowId(), inserted.getValues());
                yield true;
            }
            case UPDATE -> {
                Optional<StoredRecord> current = ctx.tableFile.findByRowId(r.rowId());
                Object[] newVals = RecordCodec.decode(ctx.schema, r.afterImage()).values();
                if (current.isPresent()) {
                    ctx.tableFile.update(current.get().getRecordId(), r.rowId(), newVals);
                    indexManager.onUpdate(r.dbName(), ctx.schema, r.rowId(), current.get().getValues(), newVals);
                } else {
                    ctx.tableFile.insertRawBytes(r.rowId(), r.afterImage());
                    indexManager.onInsert(r.dbName(), ctx.schema, r.rowId(), newVals);
                }
                yield true;
            }
            case DELETE -> {
                Optional<StoredRecord> current = ctx.tableFile.findByRowId(r.rowId());
                if (current.isEmpty()) {
                    yield false;
                }
                ctx.tableFile.delete(current.get().getRecordId());
                indexManager.onDelete(r.dbName(), ctx.schema, r.rowId(), current.get().getValues());
                yield true;
            }
            default -> false;
        };
    }

    public boolean undoRecord(WalRecord r) {
        Optional<TableContext> ctxOpt = resolveTable(r.dbName(), r.tableName());
        if (ctxOpt.isEmpty()) {
            return false;
        }
        TableContext ctx = ctxOpt.get();
        return switch (r.opType()) {
            case INSERT -> {
                Optional<StoredRecord> current = ctx.tableFile.findByRowId(r.rowId());
                if (current.isEmpty()) {
                    yield false;
                }
                ctx.tableFile.delete(current.get().getRecordId());
                indexManager.onDelete(r.dbName(), ctx.schema, r.rowId(), current.get().getValues());
                yield true;
            }
            case UPDATE -> {
                Object[] oldVals = RecordCodec.decode(ctx.schema, r.beforeImage()).values();
                Optional<StoredRecord> current = ctx.tableFile.findByRowId(r.rowId());
                if (current.isPresent()) {
                    ctx.tableFile.update(current.get().getRecordId(), r.rowId(), oldVals);
                    indexManager.onUpdate(r.dbName(), ctx.schema, r.rowId(), current.get().getValues(), oldVals);
                } else {
                    ctx.tableFile.insertRawBytes(r.rowId(), r.beforeImage());
                    indexManager.onInsert(r.dbName(), ctx.schema, r.rowId(), oldVals);
                }
                yield true;
            }
            case DELETE -> {
                if (ctx.tableFile.findByRowId(r.rowId()).isPresent()) {
                    yield false;
                }
                Object[] oldVals = RecordCodec.decode(ctx.schema, r.beforeImage()).values();
                ctx.tableFile.insertRawBytes(r.rowId(), r.beforeImage());
                indexManager.onInsert(r.dbName(), ctx.schema, r.rowId(), oldVals);
                yield true;
            }
            default -> false;
        };
    }

    private Optional<TableContext> resolveTable(String dbName, String tableName) {
        if (dbName == null || dbName.isBlank() || tableName == null || tableName.isBlank()) {
            return Optional.empty();
        }
        Optional<DatabaseMetadata> db = catalog.findDatabase(dbName);
        if (db.isEmpty()) {
            return Optional.empty();
        }
        Optional<TableMetadata> table = db.get().findTable(tableName);
        if (table.isEmpty()) {
            return Optional.empty();
        }
        TableFile tf = storageManager.openTable(db.get().getName(), table.get());
        return Optional.of(new TableContext(table.get(), tf));
    }

    private boolean isMutation(WalRecord.OpType type) {
        return type == WalRecord.OpType.INSERT
                || type == WalRecord.OpType.UPDATE
                || type == WalRecord.OpType.DELETE;
    }

    public void checkpoint() {
        storageManager.flushAll();
        indexManager.flushAll();
        catalog.save();
        wal.truncateAfterCheckpoint();
    }

    @Override
    public void close() {
        wal.close();
    }

    public record RecoveryReport(int redoneOperations, int undoneOperations) {
    }

    private record TableContext(TableMetadata schema, TableFile tableFile) {
    }
}
