# Changelog

All notable changes to FilzaDB are documented in this file.

## [0.1.0] - 2026-12-24

Complete initial functional release of FilzaDB built from scratch in Java 21.

### Added
- **Production Hardening:**
  - `docs/PRODUCTION_AUDIT.md`, `RELIABILITY.md`, `TESTING.md`, `LIMITATIONS.md`, `RELEASE_CHECKLIST.md`.
  - `StorageLimits` & `BinaryIo` (bounded allocations, no trailing bytes, fsync+atomic replace, strict identifier/Windows reserved-name/path-containment checks).
  - `DatabaseLock` (OS-level exclusive `.filzadb.lock`), `DatabaseEngine` implements `AutoCloseable` with `synchronized` API and quiet embedded config.
  - `IntegrityChecker`, read-only `CHECK DATABASE;`, and explicit `REINDEX <table>;`.
  - `BPlusTree.validateInvariants()` and dirty-index batch flushing (**~38.7× faster** 1,000-row bulk insert: `2186 ms` → `56.43 ms`).
  - True WAL-before-data ordering, empty-image rejection on recovery, and deterministic `CrashPoint` recovery tests.
  - Conflict-safe `UNDO` pre-flight validation (`afterImage` & unique constraints).
  - Query correctness fixes: 3-valued `NULL` comparisons, checked integer overflow, ambiguous JOIN column errors, empty-left `RIGHT JOIN`, optimizer table-qualifier checks, `LIKE` escaping.
  - Quote/comment-aware multiline statement terminator (`;`) and wide/multiline cell sanitization in `TableFormatter`.
- **Native FSQL Language Redesign:** Added human-readable native syntax (`MAKE`, `OPEN`, `CLOSE DATABASE`, `REMOVE`, `ADD TO`, `FIND ... IN`, `SORT BY`, `CHANGE ... SET`, `INSPECT`, `COUNT <table>`) compiling into the exact same AST and execution pipeline as SQL-compatible syntax.
- **Smart Errors & Safety Guards:** Added `ErrorSuggester` (Levenshtein "Did you mean?" suggestions), available database/table lists on missing-object errors, disambiguation hints for `REMOVE`, and safety blocking of unguarded `REMOVE FROM <table>;` / `DELETE FROM <table>;` without `WHERE`.
- **Beginner CLI Experience:** Dynamic prompt (`filza>`, `music>`, `music [TX]>`), `GUIDE`, `EXAMPLES`, categorized `HELP`, topic-specific `HELP <topic>`, native-first `SYNTAXES`, and `QUICKSTART.md`.
- **CLI `SYNTAXES` Command:** Added `SYNTAXES` (alias `SYNTAX`) with optional topic filtering (`DB`, `TABLE`, `TYPES`, `INDEX`, `INSERT`, `SELECT`, `JOIN`, `UPDATE`, `DELETE`, `TX`, `SAFETY`, `DIAG`, `TIPS`) showing full FSQL syntax and examples directly inside the shell.
- **Phase 1 — Stabilization:** `.gitignore`, `data/.gitkeep`, Maven JAR manifest config, Windows scripts (`build.bat`, `run.bat`, `test.bat`, `dev.bat`, `scripts/git-push.bat`), GitHub Actions CI, and baseline docs.
- **Phase 2 — FSQL Lexer:** Complete `TokenType`, immutable `Token` (offset, line, column), `Lexer` (case-insensitive keywords, comments, `''` escaping, decimals), `LexerException`, and unit tests.
- **Phase 3 — Parser & AST:** Sealed Java 21 AST records (`Statement`, `Expression`), recursive-descent `Parser`, `ParseException`, and unit tests.
- **Phase 4–5 — Catalog & Semantic Analysis:** `DataType`, `ColumnMetadata`, `IndexMetadata`, `TableMetadata`, `DatabaseMetadata`, persistent binary `Catalog` (`catalog.fdb`, `FLZC` + CRC32), `SemanticAnalyzer`, and tests.
- **Phase 6 — Custom Binary Storage Engine:** `RecordCodec`, 4096-byte `SlottedPage`, `TableFile` (`.fdt`, `FLZT` + CRC32), `StorageManager`, corruption/truncation detection, and tests.
- **Phase 7 — Query Execution:** `QueryExecutor`, `SelectOperator`, `ExpressionEvaluator`, `RowContext`, `QueryResult` supporting DDL, DML, joins, aggregates, `GROUP BY`, `HAVING`, `ORDER BY`, `LIMIT`, `OFFSET`, `DISTINCT`.
- **Phase 8 — B+ Tree Indexing:** Persistent `BPlusTree` (`.fidx`, `FLZI` + CRC32) and `IndexManager`, with automatic unique indexes for `PRIMARY KEY` and `UNIQUE` columns.
- **Phase 9 — Transactions & WAL Recovery:** `WriteAheadLog` (`filza.wal`, `FLZW` + CRC32), `Transaction`, `TransactionManager` with `BEGIN`/`COMMIT`/`ROLLBACK`, compensating WAL records on `UNDO`, shutdown checkpointing, and startup REDO/UNDO recovery.
- **Phase 10 — Safety, History & Undo:** `PREVIEW DELETE`/`UPDATE`, persistent `HistoryManager` (`history.flog`, `FLZH` + CRC32), `SHOW HISTORY`, `UNDO LAST`, `UNDO <id>`.
- **Phase 11 — Planner, Optimizer & Diagnostics:** `QueryPlan`, `QueryOptimizer` (`SeqScan` vs `IndexScan`), `EXPLAIN`, `PROFILE` (real `System.nanoTime()` and I/O counters), `ANALYZE TABLE`, `SHOW TABLE STATUS`, `SHOW INDEXES FROM`.
- **Phase 12 — Polished CLI:** `ConsoleColors`, `TableFormatter`, multi-line `;`-buffered `Shell` with active DB/`[TX]` prompt, updated `CommandProcessor` preserving purple/lavender theme and built-in commands.
- **Phase 13 — Reliability & Documentation:** End-to-end integration tests (`FilzaEngineIntegrationTest`), CLI tests (`CommandProcessorTest`), `ARCHITECTURE.md`, `STORAGE_FORMAT.md`, updated `README.md`, `FSQL_LANGUAGE.md`, `ROADMAP.md`, `PROJECT_STATUS.md`.
