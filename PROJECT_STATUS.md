# FilzaDB Project Status

- **Current Phase:** Phases 1–13 Complete (`v0.1.0`)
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
- [x] Phase 12 — Polished Interactive CLI (multi-line `;`, DB/`[TX]` prompt, ASCII table formatter)
- [x] Phase 13 — Integration, Persistence, Corruption, Recovery & Large-Dataset Tests + Documentation
- [x] Native FSQL Language Redesign (`MAKE`, `OPEN`, `CLOSE`, `REMOVE`, `ADD TO`, `FIND ... IN`, `SORT BY`, `CHANGE`, `INSPECT`, `COUNT`), smart error suggestions, `GUIDE`, `EXAMPLES`, topic `HELP`, `QUICKSTART.md`

## Known Limitations
- Single-writer local engine (`READ COMMITTED` rollback/recovery; no MVCC or TCP server).
- DDL statements are not row-undoable.
- Joins use nested-loop execution.
- `PREVIEW` supports `DELETE`/`REMOVE` and `UPDATE`/`CHANGE`.

## Latest Verification
- `mvn clean package` running across 8 test classes (31 tests).
