package com.filza.history;

import com.filza.transaction.wal.WalRecord;

import java.util.List;

/**
 * A recorded, persisted database change entry supporting {@code SHOW HISTORY} and {@code UNDO}.
 */
public final class HistoryEntry {
    private final long operationId;
    private final long timestampEpochMillis;
    private final String operationType;
    private final String dbName;
    private final String tableName;
    private final String statementSummary;
    private final List<WalRecord> changes;
    private boolean undone;

    public HistoryEntry(
            long operationId,
            long timestampEpochMillis,
            String operationType,
            String dbName,
            String tableName,
            String statementSummary,
            List<WalRecord> changes,
            boolean undone
    ) {
        this.operationId = operationId;
        this.timestampEpochMillis = timestampEpochMillis;
        this.operationType = operationType;
        this.dbName = dbName == null ? "" : dbName;
        this.tableName = tableName == null ? "" : tableName;
        this.statementSummary = statementSummary == null ? "" : statementSummary;
        this.changes = List.copyOf(changes);
        this.undone = undone;
    }

    public long getOperationId() {
        return operationId;
    }

    public long getTimestampEpochMillis() {
        return timestampEpochMillis;
    }

    public String getOperationType() {
        return operationType;
    }

    public String getDbName() {
        return dbName;
    }

    public String getTableName() {
        return tableName;
    }

    public String getStatementSummary() {
        return statementSummary;
    }

    public List<WalRecord> getChanges() {
        return changes;
    }

    public boolean isUndone() {
        return undone;
    }

    public boolean isUndoable() {
        return !undone && !changes.isEmpty();
    }

    public void markUndone() {
        this.undone = true;
    }
}
