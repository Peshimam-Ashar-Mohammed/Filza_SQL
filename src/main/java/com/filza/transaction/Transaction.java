package com.filza.transaction;

import com.filza.transaction.wal.WalRecord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Tracks an active transaction and all WAL mutation records belonging to it.
 */
public class Transaction {
    private final long txId;
    private final List<WalRecord> records = new ArrayList<>();
    private boolean active = true;

    public Transaction(long txId) {
        this.txId = txId;
    }

    public long getTxId() {
        return txId;
    }

    public boolean isActive() {
        return active;
    }

    public void addRecord(WalRecord record) {
        records.add(record);
    }

    public List<WalRecord> getRecords() {
        return Collections.unmodifiableList(records);
    }

    public void markClosed() {
        this.active = false;
    }
}
