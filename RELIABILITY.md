# FilzaDB Reliability & Recovery Protocol

FilzaDB is a **single-writer local embedded database engine** designed for deterministic durability, corruption detection, and safe rollback. It does **not** claim multi-writer MVCC concurrency or distributed consensus.

## 1. Process & Thread Safety

- **Exclusive directory lock:** `DatabaseLock` acquires an OS-level exclusive `FileLock` on `<dataDir>/.filzadb.lock` before reading or writing any database file. A second process or JVM instance attempting to open the same directory fails fast with `StorageException`.
- **Serialized API:** All public lifecycle and execution methods on `DatabaseEngine` are `synchronized`, preventing unsupported concurrent mutation.
- **Deterministic startup/shutdown:** `DatabaseEngine` implements `AutoCloseable`. If startup fails, open channels and the lock are released deterministically. Clean shutdown rolls back any active uncommitted transaction, flushes tables and dirty indexes, saves the catalog, and checkpoints/truncates the WAL.

## 2. True Write-Ahead Logging (WAL) Protocol

Every DML mutation (`INSERT`, `UPDATE`, `DELETE`) follows strict WAL-before-data ordering:

1. Allocate monotonic `txId` and append `BEGIN` (for auto-commit statements, or reuse the active explicit transaction).
2. Encode full `beforeImage` (for `UPDATE`/`DELETE`) and `afterImage` (for `INSERT`/`UPDATE`) using `RecordCodec`.
3. **Append WAL record first** (`filza.wal`, framed with payload length + CRC32).
4. Apply mutation to `TableFile` (4096-byte slotted pages, CRC32) and update dirty in-memory `BPlusTree` indexes.
5. On `COMMIT` (or end of auto-commit statement):
   - Flush all table page files (`FileChannel.force(true)`).
   - Atomically flush all dirty `.fidx` B+ tree index files (temp write → `force(true)` → atomic rename).
   - Append `COMMIT` WAL record and fsync (`FileChannel.force(true)`).

### Startup Crash Recovery (`TransactionManager.recover()`)

On every `start()`:
1. Read all valid CRC32-verified WAL frames. Truncated tail frames from a mid-write crash stop scanning cleanly; corrupt CRC32 or oversized frames raise `StorageCorruptionException`.
2. **REDO pass (forward LSN order):** Replay committed transactions idempotently if missing on disk.
3. **UNDO pass (reverse LSN order):** Reverse every mutation belonging to transactions lacking `COMMIT` and `ROLLBACK`. Empty/invalid mutation images raise `StorageCorruptionException` instead of silently overwriting data.
4. Flush recovered tables and indexes, then truncate WAL cleanly.

### Deterministic Crash-Injection Hooks

`TransactionManager.CrashPoint` (disabled by default; used strictly by `ProductionHardeningTest`) verifies recovery at:
- `AFTER_WAL_APPEND` (before data write)
- `AFTER_DATA_WRITE` (before commit sync)
- `BEFORE_COMMIT_SYNC`
- `AFTER_COMMIT_SYNC`

## 3. Binary Integrity & Hostile-Input Safety

All binary readers (`Catalog`, `BPlusTree`, `HistoryManager`, `WriteAheadLog`, `RecordCodec`, `SlottedPage`, `TableFile`) validate:
- Magic bytes and format version
- `StorageLimits` bounds on payload length, record counts, string lengths, B+ tree order, and entry counts
- CRC32 checksums
- No unexpected trailing bytes
- Slotted-page invariants (`freeStart == HEADER_SIZE + slotCount * SLOT_SIZE`, `freeStart <= freeEnd <= PAGE_SIZE`, slot bounds)

Atomic writes (`BinaryIo.writeAtomic`) write to a sibling `.tmp` file, call `FileChannel.force(true)`, and move with `ATOMIC_MOVE` + `REPLACE_EXISTING` (falling back to `REPLACE_EXISTING` if unsupported by the filesystem).

## 4. Read-Only Integrity Check & Safe Index Rebuild

- `CHECK DATABASE;` performs a **strictly read-only** audit of the catalog, every `.fdt` table file/page/slot/record, every `.fidx` B+ tree file/invariant, and exact key↔rowId parity against table rows. It never modifies or deletes data.
- `REINDEX <table>;` explicitly rebuilds B+ tree indexes for a table from its persisted rows without altering table data.

## 5. Conflict-Safe `UNDO`

Before mutating any row during `UNDO LAST;` or `UNDO <id>;`, `QueryExecutor.precheckUndoConflicts()` verifies:
- For `INSERT` undo: row still exists and its encoded bytes match `afterImage`.
- For `UPDATE` undo: row still exists, its encoded bytes match `afterImage`, and reverting satisfies `UNIQUE` / `PRIMARY KEY` constraints.
- For `DELETE` undo: `rowId` is unused and re-inserting satisfies `UNIQUE` / `PRIMARY KEY` constraints.

If any conflict is detected, `UNDO` aborts cleanly without overwriting newer data.
