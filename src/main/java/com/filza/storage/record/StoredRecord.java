package com.filza.storage.record;

import java.util.Arrays;

/**
 * A row retrieved from storage, carrying its stable logical {@code rowId} and physical {@link RecordId}.
 */
public final class StoredRecord {
    private final long rowId;
    private final RecordId recordId;
    private final Object[] values;

    public StoredRecord(long rowId, RecordId recordId, Object[] values) {
        this.rowId = rowId;
        this.recordId = recordId;
        this.values = values;
    }

    public long getRowId() {
        return rowId;
    }

    public RecordId getRecordId() {
        return recordId;
    }

    public Object[] getValues() {
        return values;
    }

    public Object getValue(int index) {
        return values[index];
    }

    @Override
    public String toString() {
        return "StoredRecord{rowId=" + rowId + ", rid=" + recordId + ", values=" + Arrays.toString(values) + '}';
    }
}
