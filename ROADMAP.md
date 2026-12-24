# FilzaDB Development Roadmap

| Phase | Milestone | Status |
|---|---|---|
| 1 | Project stabilization, `.gitignore`, Maven/JAR config, Windows scripts, CI, docs | Done |
| 2 | FSQL Lexer (`TokenType`, `Token`, `Lexer`, `LexerException`, tests) | Done |
| 3 | Recursive-descent Parser & AST nodes | Done |
| 4 | Semantic analysis & constraint validation | Done |
| 5 | Persistent Database Catalog (`catalog.fdb`, CRC32) | Done |
| 6 | Custom binary 4096-byte slotted-page Storage Engine (`.fdt`, CRC32) | Done |
| 7 | Query Execution Engine (DDL, DML, WHERE, ORDER BY, LIMIT/OFFSET, DISTINCT, aggregates, GROUP BY, HAVING, JOIN) | Done |
| 8 | Persistent B+ tree Indexing (`.fidx`, CRC32) & index scan integration | Done |
| 9 | Transactions (`BEGIN`, `COMMIT`, `ROLLBACK`), WAL (`filza.wal`) & crash recovery | Done |
| 10 | Persistent Change History (`history.flog`), `PREVIEW`, `SHOW HISTORY`, `UNDO LAST` / `UNDO <id>` | Done |
| 11 | Query Planner, Optimizer, `EXPLAIN`, `PROFILE`, `ANALYZE TABLE`, `SHOW TABLE STATUS` | Done |
| 12 | Polished CLI (multi-line semicolon input, table formatter, DB/`[TX]` prompt, timing) | Done |
| 13 | Comprehensive unit, integration, persistence, corruption, recovery, dataset tests & docs | Done |

## Possible Future Enhancements (Post-v0.1.0)
- Hash joins and merge joins
- Multi-column composite indexes
- Configurable buffer pool cache (LRU)
- Page compaction / vacuum command (`VACUUM TABLE`)
- Optional `ALTER TABLE` support
