# FilzaDB Development Roadmap

| Phase | Milestone | Status |
|---|---|---|
| 1 | Project stabilization, `.gitignore`, Maven/JAR config, Windows scripts, CI, docs | Done |
| 2 | FSQL Lexer (`TokenType`, `Token`, `Lexer`, `LexerException`, tests) | Planned |
| 3 | Recursive-descent Parser & AST nodes | Planned |
| 4 | Semantic analysis & constraint validation | Planned |
| 5 | Persistent Database Catalog (databases, tables, columns, types) | Planned |
| 6 | Custom binary page-based Storage Engine with CRC32 integrity checks | Planned |
| 7 | Query Execution Engine (DDL, DML, WHERE, ORDER BY, LIMIT/OFFSET, DISTINCT, aggregates, GROUP BY, HAVING, JOIN) | Planned |
| 8 | Persistent B+ tree Indexing & index scan integration | Planned |
| 9 | Transactions (`BEGIN`, `COMMIT`, `ROLLBACK`), WAL & crash recovery | Planned |
| 10 | Change History, `PREVIEW`, `SHOW HISTORY`, `UNDO LAST` / `UNDO <id>` | Planned |
| 11 | Query Planner, Optimizer, `EXPLAIN`, `PROFILE`, `ANALYZE TABLE`, `SHOW TABLE STATUS` | Planned |
| 12 | Polished CLI (multi-line semicolon input, table formatter, DB prompt, timing) | Planned |
| 13 | Comprehensive reliability, persistence, corruption, dataset tests & docs | Planned |
