# FilzaDB Architecture

FilzaDB is a standalone, single-writer local relational database engine written from scratch in Java 21 with zero external database engines and zero non-test dependencies beyond the JDK standard library.

## Query Processing Pipeline

```text
Raw FSQL Input
   │
   ▼
com.filza.sql.lexer.Lexer              ── Token stream (line/column tracked, case-insensitive keywords)
   │
   ▼
com.filza.sql.parser.Parser            ── Immutable Java 21 record AST (Statement / Expression)
   │
   ▼
com.filza.semantic.SemanticAnalyzer    ── DB/table/column/constraint/type validation
   │
   ▼
com.filza.optimizer.QueryOptimizer     ── Plan tree (SeqScan vs IndexScan) using catalog indexes & stats
   │
   ▼
com.filza.execution.QueryExecutor      ── Executes DDL, DML, admin, tx, safety, diagnostic operators
   │
   ├── com.filza.catalog.Catalog       ── Persistent binary catalog (catalog.fdb)
   ├── com.filza.storage.StorageManager── 4096-byte slotted-page table files (.fdt) + CRC32
   ├── com.filza.storage.index.*       ── Persistent B+ tree indexes (.fidx) + CRC32
   ├── com.filza.transaction.*         ── WAL (filza.wal), explicit BEGIN/COMMIT/ROLLBACK, crash recovery
   └── com.filza.history.*             ── Persistent history log (history.flog) powering SHOW HISTORY & UNDO
   │
   ▼
com.filza.execution.QueryResult        ── Columns, rows, affected count, real latency & I/O stats
   │
   ▼
com.filza.cli (Shell / CommandProcessor / TableFormatter)
```

## Package Responsibilities

| Package | Responsibility |
|---|---|
| `com.filza` | Entry point (`Main`) |
| `com.filza.cli` | Interactive shell, purple/lavender palette, multi-line `;` buffering, ASCII table formatter |
| `com.filza.engine` | Embeddable `DatabaseEngine` & `EngineConfig` (independent of CLI) |
| `com.filza.sql.lexer` | Lexer, `Token`, `TokenType`, `LexerException` |
| `com.filza.sql.ast` | Immutable sealed `Statement` and `Expression` AST records |
| `com.filza.sql.parser` | Recursive-descent `Parser` and `ParseException` |
| `com.filza.semantic` | `SemanticAnalyzer` and `SemanticException` |
| `com.filza.catalog` | `Catalog`, `DatabaseMetadata`, `TableMetadata`, `ColumnMetadata`, `IndexMetadata`, `DataType` |
| `com.filza.planner` | `QueryPlan` tree nodes and `EXPLAIN` formatting |
| `com.filza.optimizer` | `QueryOptimizer` selecting real B+ tree `IndexScan` vs `SeqScan` |
| `com.filza.execution` | `QueryExecutor`, `QueryResult`, `ExecutionException`, and `operators/*` |
| `com.filza.storage` | `StorageManager`, `SlottedPage`, `TableFile`, `RecordCodec`, `BPlusTree`, `IndexManager` |
| `com.filza.transaction` | `Transaction`, `TransactionManager`, `WriteAheadLog`, `WalRecord` |
| `com.filza.history` | `HistoryEntry`, `HistoryManager` |

## Isolation & Durability Model

- **Engine model:** Single-writer local embedded/CLI database engine.
- **Isolation level:** **READ COMMITTED**-style semantics with explicit `BEGIN TRANSACTION` / `COMMIT` / `ROLLBACK` and auto-commit for standalone statements.
- **Durability:** Mutations append binary records to `filza.wal` and `FileChannel.force(true)` flushes on commit/checkpoint.
- **Crash recovery:** On startup, `TransactionManager.recover()` performs a REDO pass over committed transactions and an UNDO pass in reverse LSN order over uncommitted transactions, then checkpoints cleanly.
- **Undo:** `UNDO LAST` / `UNDO <id>` reverts persisted row-level before/after snapshots stored in `history.flog` and writes compensating WAL records so recovery remains consistent.
- **Scope note:** FilzaDB does **not** claim multi-writer MVCC or full serializable ACID isolation.
