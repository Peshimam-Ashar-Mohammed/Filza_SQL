# FilzaDB Project Status

- **Current Phase:** Phase 1 Complete → Starting Phase 2 (FSQL Lexer)
- **Version:** `0.1.0`
- **Language:** Java 21 / Maven / JUnit 5

## Completed Phases
- [x] Phase 1 — Project Stabilization

## In-Progress Features
- None (starting Phase 2 — FSQL Lexer)

## Pending Phases
- [ ] Phase 2 — FSQL Language & Lexer
- [ ] Phase 3 — Parser & AST
- [ ] Phase 4 — Semantic Analysis
- [ ] Phase 5 — Database Catalog (Persistent)
- [ ] Phase 6 — Custom Binary Storage Engine (Pages + Records + Checksums)
- [ ] Phase 7 — Query Execution Engine
- [ ] Phase 8 — B+ Tree Indexing (Persistent)
- [ ] Phase 9 — Transactions & Write-Ahead Logging (WAL) Recovery
- [ ] Phase 10 — History, Preview & Undo
- [ ] Phase 11 — Query Planner, Optimizer & Diagnostics
- [ ] Phase 12 — Polished Interactive CLI
- [ ] Phase 13 — Reliability, Edge Cases, Corruption & Benchmarks

## Latest Build & Test Summary
- `mvn clean package`: **BUILD SUCCESS** (1 test run, 0 failures, 0 errors, 0 skipped)

## Known Limitations
- Currently only the CLI shell and lifecycle skeleton exist. No FSQL queries execute yet.

## Next Development Task
- Implement Phase 2 (`TokenType`, immutable `Token`, `Lexer`, `LexerException`, and comprehensive JUnit 5 tests).
