# FilzaDB Production Hardening Audit (v0.1.0 Baseline)

**Audit Date:** 2026-12-25  
**Scope:** Complete inspection of all 49 Java source files, 9 test suites, binary persistence formats, CLI shell, Maven config, batch scripts, and CI workflows.  
**Target:** Reliable, single-writer local embedded database engine (`Java 21`, zero external DB engines, zero Java serialization).

> **User data notice:** Existing `data/ashza/` database files (`beatboxers.fdt`, `people.fdt`, `catalog.fdb`, `filza.wal`, `history.flog`) were observed on disk and are **preserved untouched**. All tests run strictly in temporary directories (`@TempDir`).

---

## Executive Summary

FilzaDB v0.1.0 compiles cleanly and passes 35 existing tests, demonstrating real end-to-end functionality across lexing, parsing, semantic analysis, persistent binary catalog/tables/B+ trees, WAL recovery, history/undo, optimizer, and CLI. However, a production-grade audit uncovered **14 concrete defects and hardening gaps** spanning binary bounds validation, write-ahead ordering, process locking, undo conflict safety, SQL NULL/overflow/join semantics, ambiguous column handling, index invariant verification, and shell multiline handling.

---

## Findings by Subsystem

### 1. Binary Persistence & Limits (`Catalog`, `RecordCodec`, `SlottedPage`, `TableFile`, `BPlusTree`, `HistoryManager`, `WriteAheadLog`)

| ID | Priority | Finding | Location |
|---|---|---|---|
| STG-1 | **CRITICAL** | Unbounded memory allocations from untrusted lengths (`payloadLength`, `colCount`, `count`, `beforeLen`, `afterLen`, `readString`). Negative/huge counts risk `OutOfMemoryError` or `IllegalArgumentException` instead of `StorageCorruptionException`. | `Catalog.java`, `BPlusTree.java`, `HistoryManager.java`, `WriteAheadLog.java` |
| STG-2 | **CRITICAL** | `readString()` in WAL and History uses `in.readNBytes(len)` with no negative-length check, no max-length check, and no short-read verification. | `WriteAheadLog.java:245`, `HistoryManager.java:217` |
| STG-3 | **HIGH** | Binary readers do not reject unexpected trailing bytes inside decoded payloads (`RecordCodec`, `BPlusTree`, `Catalog`, `HistoryManager`, `WriteAheadLog`). | All binary codecs |
| STG-4 | **HIGH** | `SlottedPage.verifyChecksum()` does not verify header structural invariants (`freeStart == HEADER_SIZE + slotCount * SLOT_SIZE`, `freeStart <= freeEnd <= PAGE_SIZE`, non-overlapping slots). | `SlottedPage.java:217` |
| STG-5 | **HIGH** | No read-only `CHECK DATABASE;` integrity verifier exists to cross-check catalog, table pages, row decoding, and B+ tree index consistency. | Missing |
| STG-6 | **MEDIUM** | Atomic file replacement (`move`) does not fsync temp file contents prior to rename. | `Catalog.java`, `BPlusTree.java`, `HistoryManager.java` |

### 2. Transactions, WAL Recovery & Concurrency (`WriteAheadLog`, `TransactionManager`, `DatabaseEngine`)

| ID | Priority | Finding | Location |
|---|---|---|---|
| WAL-1 | **CRITICAL** | True WAL ordering violated: `QueryExecutor` mutates `TableFile` and `BPlusTree` *before* appending the WAL record. | `QueryExecutor.java:295`, `:367`, `:404` |
| WAL-2 | **CRITICAL** | `TransactionManager.recover()` does not validate that mutation WAL images are non-empty and decodable before mutating tables. | `TransactionManager.java:173`, `:213` |
| WAL-3 | **CRITICAL** | No process-level exclusive `FileLock` on the data directory; two FilzaDB processes can concurrently open and corrupt the same database. | `DatabaseEngine.java` |
| WAL-4 | **HIGH** | `DatabaseEngine` does not synchronize concurrent API calls on the same instance and does not implement `AutoCloseable`. | `DatabaseEngine.java` |
| WAL-5 | **HIGH** | No deterministic crash-injection test hooks exist to prove recovery correctness across persistence boundaries. | `TransactionManager.java` |

### 3. B+ Tree Indexing (`BPlusTree`, `IndexManager`)

| ID | Priority | Finding | Location |
|---|---|---|---|
| IDX-1 | **HIGH** | `BPlusTree.load()` does not validate `order` bounds, `entryCount` bounds, or trailing bytes. | `BPlusTree.java:265` |
| IDX-2 | **HIGH** | No `validateInvariants()` or table-vs-index consistency check exists, and no explicit `REINDEX <table>;` command exists to safely rebuild indexes from table data. | `BPlusTree.java`, `IndexManager.java` |
| IDX-3 | **MEDIUM** | `IndexManager.onUpdate()` saves index files even when key value did not change. | `IndexManager.java:106` |

### 4. History & Undo (`HistoryManager`, `QueryExecutor`)

| ID | Priority | Finding | Location |
|---|---|---|---|
| HIS-1 | **HIGH** | `UNDO` does not verify that current row bytes still match `afterImage` (risk of silently overwriting a newer conflicting `UPDATE`!). | `QueryExecutor.java:515` |
| HIS-2 | **HIGH** | `UNDO` does not check `UNIQUE` / `PRIMARY KEY` conflicts before re-inserting deleted rows (or updating back to old key values). | `QueryExecutor.java:515` |
| HIS-3 | **MEDIUM** | History list grows without configurable cap (`maxHistoryEntries`). | `HistoryManager.java` |

### 5. Query Engine & Optimizer (`ExpressionEvaluator`, `SelectOperator`, `RowContext`, `QueryOptimizer`)

| ID | Priority | Finding | Location |
|---|---|---|---|
| QRY-1 | **HIGH** | Comparisons (`=`, `!=`, `<`, `<=`, `>`, `>=`) return `false` instead of `null` when either operand is `NULL`, causing `NOT (col = NULL)` to wrongly evaluate to `TRUE`. | `ExpressionEvaluator.java:83` |
| QRY-2 | **HIGH** | Integer arithmetic (`+`, `-`, `*`) and `ABS(Integer.MIN_VALUE)` silently overflow instead of throwing `ExecutionException`. | `ExpressionEvaluator.java:118`, `:190` |
| QRY-3 | **HIGH** | `RowContext` silently returns the left table's column on unqualified ambiguous column names in JOINs instead of throwing an error. | `RowContext.java:34`, `:51` |
| QRY-4 | **HIGH** | `RIGHT JOIN` skips all right rows when the left table is empty (`if (!leftRows.isEmpty())`). | `SelectOperator.java:128` |
| QRY-5 | **HIGH** | `QueryOptimizer.matchPredicate()` ignores table qualifiers (`o.id = 1` can mistakenly trigger an `IndexScan` on `users.id`). | `QueryOptimizer.java:61` |
| QRY-6 | **MEDIUM** | `LIKE` has no escape character support and recompiles regex on every row. | `ExpressionEvaluator.java:205` |

### 6. Security & Resource Limits (`StorageManager`, `Lexer`, `Parser`)

| ID | Priority | Finding | Location |
|---|---|---|---|
| SEC-1 | **HIGH** | `sanitizeName()` does not reject Windows reserved names (`CON`, `PRN`, `AUX`, `NUL`, `COM1`-`9`, `LPT1`-`9`), colons, trailing dots/spaces, or verify normalized path containment inside `dataDirectory`. | `StorageManager.java:141` |
| SEC-2 | **MEDIUM** | No configurable limits on query length, nesting depth, `IN` list size, batch `INSERT` rows, or text field length. | `Lexer.java`, `Parser.java` |

### 7. CLI Experience (`Shell`, `TableFormatter`)

| ID | Priority | Finding | Location |
|---|---|---|---|
| CLI-1 | **MEDIUM** | `Shell.shouldContinueMultiline()` uses simple string checks rather than quote/comment/paren-aware scanning (can break on semicolons inside single-quoted strings). | `CommandProcessor.java:52` |
| CLI-2 | **MEDIUM** | `TableFormatter` does not handle embedded newlines or cap ultra-wide columns for Windows CMD readability. | `TableFormatter.java` |

### 8. Test Coverage Gaps

- Missing dedicated suites for: crash-injection recovery, process file locking, index-vs-seqscan differential testing, deterministic randomized queries against an independent reference engine, undo conflict detection, path traversal/security limits, malformed binary fuzzing, and reproducible benchmarks.

---

## Remediation Plan

1. **Milestone B:** `StorageLimits`, safe binary I/O helper (`BinaryIo`), harden `Catalog`, `RecordCodec`, `SlottedPage`, `TableFile`, `HistoryManager`, `WriteAheadLog`, `BPlusTree`, add `CHECK DATABASE;` and `REINDEX <table>;`.
2. **Milestone C:** True WAL-before-data ordering, image validation on recovery, deterministic `CrashInjector` test hooks, process-level `DatabaseLock` (`FileLock`), `DatabaseEngine` synchronization & `AutoCloseable`.
3. **Milestone D:** `BPlusTree.validateInvariants()`, table-vs-index verification, `IndexManager` optimization & safe rebuild.
4. **Milestone E:** Fix 3-valued NULL comparisons, checked arithmetic overflow, ambiguous column detection, `RIGHT JOIN` empty-left fix, optimizer table-qualifier check, safe `LIKE` compilation.
5. **Milestone F:** Lexer-aware multiline completeness check (semicolons in strings, comments, paren balance) & wide-table formatting in `TableFormatter`.
6. **Milestone G:** Conflict-safe `UNDO` with pre-flight all-or-nothing check (`afterImage` & unique constraints).
7. **Milestone H:** Strict identifier/path containment validation, query/nesting/IN/text/batch limits in `EngineConfig` / `StorageLimits`.
8. **Milestone I–K:** Crash tests, lock tests, differential & randomized tests, regression tests, benchmarks, full docs (`RELIABILITY.md`, `TESTING.md`, `LIMITATIONS.md`, `RELEASE_CHECKLIST.md`), final verification & Git push.
