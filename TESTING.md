# FilzaDB Testing Guide

## Running the Test Suite

- **Windows:** `test.bat` (or `build.bat` for full clean package + tests)
- **Linux / macOS:** `mvn test` (or `mvn clean package`)

All automated tests run strictly against temporary directories (`@TempDir`) and **never modify** the user's `data/` directory.

## Test Suites (10 classes, 46 tests)

| Suite | Coverage |
|---|---|
| `LexerTest` | Case-insensitive keywords, spelling preservation, comments, `''` escaping, decimals, errors & line/col |
| `ParserTest` | DDL/DML/admin/safety/diagnostics grammar, operator precedence, syntax errors |
| `CatalogAndSemanticTest` | Binary catalog persistence, CRC32 corruption detection, semantic validation |
| `StorageEngineTest` | `RecordCodec` all types/nulls/Unicode, `SlottedPage` CRUD/reuse/CRC32, multi-page `TableFile` & relocation |
| `BPlusTreeTest` | Splits, deep height, exact & range scans, unique violations, persistence, CRC32 corruption |
| `DatabaseEngineTest` | Lifecycle idempotency & clean startup/shutdown |
| `FilzaEngineIntegrationTest` | Full CRUD, joins, aggregates, `GROUP BY`, `HAVING`, `PREVIEW`/`UNDO`, WAL recovery, optimizer, 500-row dataset |
| `NativeFsqlTest` | Native↔SQL AST equality, music-library restart workflow, typo suggestions, missing-object lists, `WHERE` guard, `GUIDE`/`EXAMPLES`/topic `HELP` |
| `CommandProcessorTest` | Built-ins (`DATE`, `TIME`, `HELP`, `SYNTAXES`), unknown command immediate rejection, `shouldContinueMultiline`, `TableFormatter` |
| `ProductionHardeningTest` | Exclusive `DatabaseLock`, all 4 deterministic WAL crash points, read-only `CHECK DATABASE;` + `REINDEX`, binary fuzzing/bounds/trailing bytes, 3-valued `NULL`, checked integer overflow, ambiguous column detection, empty-left `RIGHT JOIN`, optimizer table qualifiers, `LIKE` escaping, conflict-safe `UNDO`, path/query security limits, 200-step seeded randomized differential test vs `TreeMap` reference, read-only copy check of v0.1.0 `data/`, quote/comment-aware `;` detection, wide-table formatting, 1,000-row benchmark |

## Measured Benchmarks (Local Windows 11, JDK 21.0.11)

Recorded from `ProductionHardeningTest.benchmarkMeasuredPerformance()` (1,000 rows, single `INSERT`/`ADD TO` batch):

| Operation | Before Optimization | After Dirty-Index Batching |
|---|---|---|
| Bulk Insert (1,000 rows, PK index) | `2186.03 ms` | **`56.43 ms`** (~38.7× faster) |
| Sequential Scan (`grp = 7`, 50 rows) | `5.26 ms` | `5.11 ms` |
| PK B+ Tree Lookup (`id = 500`, 1 row) | `0.49 ms` | **`0.41 ms`** (~12.5× faster than seq scan) |
| `CHECK DATABASE;` (read-only audit) | `3.73 ms` | `4.23 ms` |
