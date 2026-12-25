package com.filza.storage;

import com.filza.storage.page.SlottedPage;

/**
 * Configurable resource and safety limits protecting FilzaDB against malformed files,
 * hostile queries, and unbounded memory allocations.
 */
public record StorageLimits(
        int maxPayloadBytes,
        int maxStringBytes,
        int maxRecordBytes,
        int maxCatalogDatabases,
        int maxTablesPerDatabase,
        int maxColumnsPerTable,
        int maxIndexesPerTable,
        int maxStatsPerTable,
        int maxIndexOrder,
        int maxIndexEntries,
        int maxHistoryEntries,
        int maxChangesPerHistoryEntry,
        int maxQueryLength,
        int maxExpressionDepth,
        int maxInListSize,
        int maxInsertBatchRows
) {
    public static final int DEFAULT_MAX_PAYLOAD_BYTES = 64 * 1024 * 1024;   // 64 MB
    public static final int DEFAULT_MAX_STRING_BYTES = 64 * 1024;           // 64 KB
    public static final int DEFAULT_MAX_RECORD_BYTES =
            SlottedPage.PAGE_SIZE - SlottedPage.HEADER_SIZE - SlottedPage.SLOT_SIZE;

    public StorageLimits {
        if (maxPayloadBytes < 1024) {
            throw new IllegalArgumentException("maxPayloadBytes must be >= 1024");
        }
        if (maxStringBytes < 16) {
            throw new IllegalArgumentException("maxStringBytes must be >= 16");
        }
        if (maxRecordBytes < 64 || maxRecordBytes > DEFAULT_MAX_RECORD_BYTES) {
            throw new IllegalArgumentException("maxRecordBytes must be between 64 and " + DEFAULT_MAX_RECORD_BYTES);
        }
        if (maxColumnsPerTable < 1 || maxIndexOrder < 3 || maxQueryLength < 64 || maxExpressionDepth < 4) {
            throw new IllegalArgumentException("Invalid safety limit configuration");
        }
    }

    public static StorageLimits defaults() {
        return new StorageLimits(
                DEFAULT_MAX_PAYLOAD_BYTES,
                DEFAULT_MAX_STRING_BYTES,
                DEFAULT_MAX_RECORD_BYTES,
                1_000,
                1_000,
                512,
                64,
                1_024,
                1_024,
                10_000_000,
                10_000,
                1_000_000,
                256 * 1024,
                64,
                10_000,
                100_000
        );
    }
}
