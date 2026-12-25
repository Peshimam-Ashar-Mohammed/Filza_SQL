# FilzaDB Project Status

- **Current Phase:** Production Hardening Complete (`v0.1.0` hardened single-writer release)
- **Version:** `0.1.0`
- **Language:** Java 21 / Maven / JUnit 5

## Completed Phases
- [x] Phase 1 — Project Stabilization
- [x] Phase 2 — FSQL Language & Lexer
- [x] Phase 3 — Parser & AST
- [x] Phase 4 — Semantic Analysis
- [x] Phase 5 — Persistent Database Catalog (`catalog.fdb`)
- [x] Phase 6 — Custom Binary Slotted-Page Storage Engine (`.fdt`, CRC32)
- [x] Phase 7 — Query Execution Engine (DDL, DML, JOIN, GROUP BY, HAVING, aggregates, ORDER BY, LIMIT/OFFSET)
- [x] Phase 8 — Persistent B+ Tree Indexing (`.fidx`, CRC32, auto PK & UNIQUE indexes)
- [x] Phase 9 — Transactions, WAL (`filza.wal`) & Crash Recovery
- [x] Phase 10 — Persistent History (`history.flog`), `PREVIEW`, `SHOW HISTORY`, `UNDO`
- [x] Phase 11 — Query Planner, Optimizer (`SeqScan` / `IndexScan`), `EXPLAIN`, `PROFILE`, `ANALYZE TABLE`
- [x] Phase 12 — Polished Interactive CLI (multi-line `;`, DB/`[TX]` prompt, ASCII table formatter, `GUIDE`, `EXAMPLES`, `SYNTAXES`, `DATE`, `Ctrl+C`/`Ctrl+Z`/`CANCEL`)
- [x] Phase 13 — Reliability Tests & Documentation
- [x] Native FSQL Language Redesign (`MAKE`, `OPEN`, `CLOSE`, `REMOVE`, `ADD TO`, `FIND ... IN`, `SORT BY`, `CHANGE`, `INSPECT`, `COUNT`)
- [x] Production Hardening (bounded binary validation, atomic fsync, exclusive `DatabaseLock`, true WAL-before-data ordering, crash-injection recovery tests, `CHECK DATABASE;`, `REINDEX <table>;`, 3-valued `NULL` & checked overflow, ambiguous JOIN column detection, empty-left `RIGHT JOIN`, optimizer table qualifiers, conflict-safe `UNDO`, dirty-index batching **38.7× faster bulk inserts**, quote/comment-aware multiline terminator, wide table truncation)

## Latest Verification
- `build.bat --no-pause` (`mvn clean package`): **BUILD SUCCESS** (**46 tests run, 0 failures, 0 errors, 0 skipped**)
- Measured 1,000-row benchmark: bulk insert **`56.43 ms`** (down from `2186.03 ms`), seq scan `5.11 ms`, PK index lookup **`0.41 ms`**, `CHECK DATABASE;` `4.23 ms`.

## Known Limitations
See [LIMITATIONS.md](LIMITATIONS.md) for full details (single-writer local embedded engine, no MVCC/network server, DDL not row-undoable, nested-loop joins).
