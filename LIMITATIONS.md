# FilzaDB Known Limitations

Honest scope boundaries for FilzaDB `v0.1.0` (hardened single-writer release):

1. **Single-writer local engine only:** One process can open a data directory at a time (`DatabaseLock`). No TCP network server, client-server protocol, or multi-writer MVCC concurrency.
2. **Isolation level:** Single-writer `READ COMMITTED`-style rollback and WAL crash recovery; not distributed or serializable multi-client ACID.
3. **DDL operations are not row-undoable:** `MAKE`/`CREATE` and `REMOVE`/`DROP` database/table/index operations update the catalog immediately and are excluded from row-level `UNDO`.
4. **Join strategy:** Joins currently use nested-loop execution.
5. **History retention:** `history.flog` retains up to `StorageLimits.maxHistoryEntries()` (default 10,000) recent operations, evicting the oldest when full.
6. **Table file compaction:** Deleted slotted-page slots are reused on insert, but there is no `VACUUM` / offline compaction command yet.
7. **Single-column indexes:** Composite multi-column indexes are not yet supported.
8. **Index persistence:** Dirty B+ tree indexes are persisted atomically as full `.fidx` snapshots at commit/checkpoint time rather than page-by-page B+ tree WAL frames. This is safe and fast for local datasets up to tens/hundreds of thousands of rows, but very large multi-million-row indexes would benefit from paged B+ tree nodes in a future version.
9. **`PREVIEW` scope:** Currently supports `REMOVE`/`DELETE` and `CHANGE`/`UPDATE`.
10. **Directory fsync:** Temp files are fsynced via `FileChannel.force(true)` prior to atomic rename; POSIX directory-entry fsync is platform-dependent and not forced on Windows.
