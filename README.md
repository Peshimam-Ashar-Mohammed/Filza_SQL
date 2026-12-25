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
- **Interactive CLI:** Preserved purple/lavender ANSI theme, dynamic database prompt (`filza>`, `music>`, `music [TX]>`), multi-line `;`-buffered input (with immediate error reporting for unknown commands), ASCII box table formatter, built-in commands (`GUIDE`, `EXAMPLES`, `HELP [topic]`, `SYNTAXES [topic]`, `VERSION`, `STATUS`, `ABOUT`, `SYSINFO`, `TIME`, `DATE`, `CLEAR`, `BANNER`, `EXIT`).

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

## Example Native FSQL Session

```sql
MAKE DATABASE music;
OPEN DATABASE music;

MAKE TABLE tracks (
    id INT PRIMARY KEY,
    title TEXT NOT NULL,
    artist TEXT,
    duration INT
);

ADD TO tracks VALUES
    (1, 'Lose Yourself', 'Eminem', 326),
    (2, 'Mockingbird', 'Eminem', 251),
    (3, 'Stan', 'Eminem', 404);

FIND ALL IN tracks;
FIND title, duration IN tracks WHERE duration > 300 SORT BY duration ASC;
COUNT tracks;

CHANGE tracks SET artist = 'Marshall Mathers' WHERE id = 1;
PREVIEW REMOVE FROM tracks WHERE id = 3;
REMOVE FROM tracks WHERE id = 3;
SHOW HISTORY;
UNDO LAST;

EXPLAIN FIND ALL IN tracks WHERE id = 1;
PROFILE FIND ALL IN tracks WHERE artist = 'Eminem';
ANALYZE tracks;
CLOSE DATABASE;
```

> Conventional SQL syntax (`CREATE`, `USE`, `INSERT`, `SELECT`, `UPDATE`, `DELETE`, `DROP`, `DESCRIBE`) continues to work identically through the exact same AST and execution pipeline. See [QUICKSTART.md](QUICKSTART.md) for a 2-minute beginner guide.

---

## Known Limitations

- Single-writer local engine (`READ COMMITTED` rollback/recovery; no multi-client network server or MVCC concurrency).
- DDL statements (`CREATE`/`DROP`) are auto-committed and not recorded in row-level `UNDO`.
- Nested-loop joins currently scan joined tables sequentially.
- `PREVIEW` currently supports `DELETE` and `UPDATE`.

---

## Documentation

- [QUICKSTART.md](QUICKSTART.md) — 2-minute beginner walkthrough (music library example)
- [FSQL_LANGUAGE.md](FSQL_LANGUAGE.md) — Complete native FSQL & SQL-compatible reference
- [ARCHITECTURE.md](ARCHITECTURE.md) — System design, pipeline, and isolation model
- [STORAGE_FORMAT.md](STORAGE_FORMAT.md) — Custom binary file format specs (`.fdb`, `.fdt`, `.fidx`, `.wal`, `.flog`)
- [ROADMAP.md](ROADMAP.md) — Phase-by-phase completion status
- [PROJECT_STATUS.md](PROJECT_STATUS.md) — Current build, test, and milestone tracking
- [RELEASE_CHECKLIST.md](RELEASE_CHECKLIST.md) — Release acceptance gates & status
- [RELIABILITY.md](RELIABILITY.md) — WAL protocol, locking, integrity checks & undo safety
- [TESTING.md](TESTING.md) — Test suites & measured benchmarks
- [LIMITATIONS.md](LIMITATIONS.md) — Honest scope & known limitations
- [docs/PRODUCTION_AUDIT.md](docs/PRODUCTION_AUDIT.md) — Full v0.1.0 engineering audit
- [CHANGELOG.md](CHANGELOG.md) — Change history
- [CONTRIBUTING.md](CONTRIBUTING.md) — Contribution guidelines

*Built from scratch under the Filza project.*
