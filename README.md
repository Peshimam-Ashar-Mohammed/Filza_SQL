# FilzaDB

**A custom relational database engine built from scratch in Java 21.**

FilzaDB implements its own query language (**FSQL**), lexer, recursive-descent parser, AST, semantic analyzer, persistent binary catalog, 4096-byte slotted-page storage engine with CRC32 integrity checks, persistent B+ tree indexes, write-ahead log (WAL) transactions & crash recovery, persistent history/undo, cost-aware query planner/optimizer, profiling diagnostics, and interactive purple/lavender CLI shell — with **zero external database engines** and **zero non-test runtime dependencies**.

---

## Features Implemented (v0.1.0)

- **FSQL Lexer & Recursive-Descent Parser:** Case-insensitive keywords, preserved identifier/string casing, single- and multi-line comments, `''` string escaping, line/column errors, multi-statement `;` handling, sealed Java 21 AST records.
- **Semantic Analysis & Persistent Catalog:** Custom binary `catalog.fdb` (`FLZC` + CRC32) storing databases, tables, columns (`INT`, `BIGINT`, `DECIMAL`, `TEXT`, `BOOLEAN`), `PRIMARY KEY`, `UNIQUE`, `NOT NULL`, `DEFAULT`, indexes, and `ANALYZE TABLE` statistics.
- **Custom Binary Storage Engine:** 4096-byte slotted-page table files (`.fdt`, `FLZT` + CRC32), schema-aware `ByteBuffer` `RecordCodec`, slot reuse, in-place and relocating updates, corruption/truncation detection.
- **Full Query Execution:** `CREATE`/`DROP DATABASE`, `USE`, `CREATE`/`DROP TABLE`, `CREATE`/`DROP INDEX`, multi-row `INSERT`, `SELECT` (`DISTINCT`, `INNER`/`LEFT`/`RIGHT JOIN`, `WHERE`, `LIKE`, `BETWEEN`, `IN`, `IS NULL`, `GROUP BY`, `HAVING`, `COUNT`/`SUM`/`AVG`/`MIN`/`MAX`, `ORDER BY`, `LIMIT`, `OFFSET`), `UPDATE`, `DELETE`, `DESCRIBE`, `SHOW DATABASES`/`TABLES`/`TABLE STATUS`/`INDEXES`, `COUNT ROWS IN`.
- **Persistent B+ Tree Indexes:** Custom binary `.fidx` files (`FLZI` + CRC32), exact & range scans, automatic unique indexes for `PRIMARY KEY` and `UNIQUE` columns.
- **Transactions & WAL Recovery:** `BEGIN [TRANSACTION]`, `COMMIT`, `ROLLBACK`, append-only `filza.wal` (`FLZW` + CRC32) with `FileChannel.force(true)` durability, startup REDO/UNDO crash recovery, and clean-shutdown checkpointing. (Isolation: single-writer local `READ COMMITTED`.)
- **Safety, History & Undo:** `PREVIEW DELETE`/`UPDATE`, persistent `history.flog` (`FLZH` + CRC32), `SHOW HISTORY`, `UNDO LAST`, `UNDO <id>` with compensating WAL entries.
- **Query Planner, Optimizer & Diagnostics:** `EXPLAIN` (displays `SeqScan` vs `IndexScan`), `PROFILE` (real measured `System.nanoTime()`, rows scanned, data pages read, index usage), `ANALYZE TABLE`.
- **Interactive CLI:** Preserved purple/lavender ANSI theme, multi-line `;`-buffered input, active DB & `[TX]` prompt indicator, ASCII box table formatter, built-in commands (`HELP`, `SYNTAXES [topic]`, `VERSION`, `STATUS`, `ABOUT`, `SYSINFO`, `CLEAR`, `BANNER`, `TIME`, `EXIT`).

---

## Quick Start (Windows)

```bat
run.bat
```

| Script | Purpose |
|---|---|
| `build.bat` | Verify Java/Maven and run `mvn clean package` (`--no-pause` supported) |
| `test.bat` | Run the JUnit 5 test suite (`mvn test`) |
| `run.bat` | Build if needed and launch the FilzaDB CLI |
| `dev.bat` | Build & test, then launch CLI only if the build succeeds |
| `scripts\git-push.bat` | Review staged diff, prompt for message & confirmation, commit and push |

## Manual Build, Test & Run (Linux / macOS / Windows)

```bash
mvn clean package
mvn test
java -jar target/filzadb-0.1.0.jar
# or
java -cp target/classes com.filza.Main
```

---

## Example FSQL Session

```sql
CREATE DATABASE filza;
USE filza;

CREATE TABLE users (
    id INT PRIMARY KEY,
    name TEXT NOT NULL,
    email TEXT UNIQUE,
    age INT DEFAULT 18
);

INSERT INTO users VALUES
    (1, 'Ashar', 'ashar@filza.dev', 19),
    (2, 'Alex', 'alex@filza.dev', 22);

SELECT * FROM users ORDER BY age DESC;
COUNT ROWS IN users;

PREVIEW DELETE FROM users WHERE age < 20;
DELETE FROM users WHERE age < 20;
SHOW HISTORY;
UNDO LAST;

EXPLAIN SELECT * FROM users WHERE id = 1;
PROFILE SELECT * FROM users WHERE id = 1;
ANALYZE TABLE users;
```

---

## Known Limitations

- Single-writer local engine (`READ COMMITTED` rollback/recovery; no multi-client network server or MVCC concurrency).
- DDL statements (`CREATE`/`DROP`) are auto-committed and not recorded in row-level `UNDO`.
- Nested-loop joins currently scan joined tables sequentially.
- `PREVIEW` currently supports `DELETE` and `UPDATE`.

---

## Documentation

- [ARCHITECTURE.md](ARCHITECTURE.md) — System design, pipeline, and isolation model
- [STORAGE_FORMAT.md](STORAGE_FORMAT.md) — Custom binary file format specs (`.fdb`, `.fdt`, `.fidx`, `.wal`, `.flog`)
- [FSQL_LANGUAGE.md](FSQL_LANGUAGE.md) — Complete FSQL language reference
- [ROADMAP.md](ROADMAP.md) — Phase-by-phase completion status
- [PROJECT_STATUS.md](PROJECT_STATUS.md) — Current build, test, and milestone tracking
- [CHANGELOG.md](CHANGELOG.md) — Change history
- [CONTRIBUTING.md](CONTRIBUTING.md) — Contribution guidelines

*Built from scratch under the Filza project.*
