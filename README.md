# FilzaDB

**A custom database engine built from scratch in Java 21.**

FilzaDB is a standalone database engine project designed to explore database internals end-to-end — storage formats, lexing, parsing, cataloging, query execution, transactions, recovery, indexing, and optimization — without relying on SQLite, MySQL, PostgreSQL, H2, Derby, or any other existing database engine.

Its custom query language is **FSQL (Filza Structured Query Language)**, planned as a hybrid language combining familiar SQL-inspired syntax with human-readable administrative, safety, and diagnostic commands.

---

## Features Actually Implemented

At version **0.1.0 (Phase A — Project Stabilization)**, FilzaDB currently includes:

- **Interactive CLI shell** (`Shell.java`) with a purple and lavender ANSI terminal theme and startup banner.
- **Built-in command processor** (`CommandProcessor.java`) handling shell utility commands (`HELP`, `VERSION`, `STATUS`, `ABOUT`, `SYSINFO`, `CLEAR`, `BANNER`, `TIME`, `EXIT`).
- **Engine lifecycle skeleton** (`DatabaseEngine.java`) supporting `start()`, `shutdown()`, and `isRunning()`.
- **System diagnostics** via `SYSINFO` (OS, CPU count, JVM runtime, heap memory usage, and environment details).
- **Maven + JUnit 5 build & test foundation** with a lifecycle smoke test (`DatabaseEngineTest`).
- **Windows automation scripts** (`build.bat`, `run.bat`, `test.bat`, `dev.bat`, `scripts/git-push.bat`).
- **GitHub Actions CI** running `mvn --batch-mode clean package` on Java 21.

> **Not yet implemented:** FSQL execution, lexer (in-progress draft files only), parser, AST, catalog, persistent binary storage engine, transactions/WAL, undo/history, indexes, and query optimizer. See the [Development Roadmap](#development-roadmap) below.

---

## Technology Stack

| Technology | Purpose |
|---|---|
| Java 21 | Core implementation language |
| Apache Maven | Build, packaging, and dependency management |
| JUnit 5 (`5.11.4`) | Unit and integration testing |
| ANSI Escape Codes | Terminal styling (purple/lavender theme) |
| GitHub Actions | Continuous integration (Java 21 + Maven) |

---

## Requirements

- **JDK 21** or later (`java -version`)
- **Apache Maven 3.9+** (`mvn -version`)
- **Git** (for version control and `scripts/git-push.bat`)
- Windows 11/10 (batch scripts) or Linux / macOS (manual Maven commands)

---

## Installation

```bash
git clone https://github.com/Peshimam-Ashar-Mohammed/Filza_SQL.git
cd Filza_SQL
```

---

## Quick Start (Windows)

Run the interactive CLI directly from Command Prompt or by double-clicking:

```bat
run.bat
```

`run.bat` verifies Java is installed, automatically runs `mvn clean package` if compiled classes are missing, and launches the FilzaDB CLI in the current terminal session.

### Other Windows Scripts

| Script | Purpose |
|---|---|
| `build.bat` | Verify Java/Maven and run `mvn clean package` (pass `--no-pause` for non-interactive use) |
| `test.bat` | Verify Java/Maven and run `mvn test` (pass `--no-pause` for non-interactive use) |
| `run.bat` | Build if needed and launch the FilzaDB CLI |
| `dev.bat` | Run a full build & test (`build.bat --no-pause`), then launch `run.bat` only if the build succeeds |
| `scripts\git-push.bat` | Stage intended files, show staged diff summary, prompt for message and confirmation, commit, and push to `origin` |

---

## Build, Test, and Run (Linux / macOS / Manual Maven)

```bash
# Clean, compile, run tests, and package the JAR
mvn clean package

# Run the test suite only
mvn test

# Launch FilzaDB using compiled classes
java -cp target/classes com.filza.Main

# Or launch the packaged executable JAR
java -jar target/filzadb-0.1.0.jar
```

---

## Available CLI Commands

These commands are currently implemented in `CommandProcessor.java` (case-insensitive):

| Command | Description |
|---|---|
| `HELP` | Display available shell commands |
| `VERSION` | Show FilzaDB, FSQL runtime, and Java version info |
| `STATUS` | Display current engine status and subsystem states |
| `ABOUT` | Show information about FilzaDB |
| `SYSINFO` | Display OS, CPU, JVM, memory, and environment details |
| `CLEAR` | Clear the terminal screen |
| `BANNER` | Reprint the FilzaDB ASCII banner |
| `TIME` | Display current local date, time, and timezone |
| `EXIT` | Shut down FilzaDB cleanly |

---

## Architecture Overview

FilzaDB separates CLI interaction, engine lifecycle, language processing, execution, and storage into distinct packages so the engine can eventually be embedded independently of its shell.

```text
User Input
   │
   ▼
com.filza.cli (Shell, CommandProcessor)
   │
   ▼
com.filza.engine (DatabaseEngine)
   │
   ├── com.filza.sql (lexer → parser → ast)     [Planned / Draft]
   ├── com.filza.catalog                        [Planned]
   ├── com.filza.optimizer                      [Planned]
   ├── com.filza.execution                      [Planned]
   ├── com.filza.storage (page, record, index)  [Planned]
   ├── com.filza.transaction                    [Planned]
   └── com.filza.history                        [Planned]
```

---

## Project Structure

```text
.
├── .github/
│   └── workflows/
│       └── ci.yml                  # GitHub Actions Maven CI (Java 21)
├── data/
│   └── .gitkeep                    # Runtime database files live here (gitignored)
├── scripts/
│   └── git-push.bat                # Interactive safe commit & push helper
├── src/
│   ├── main/java/com/filza/
│   │   ├── Main.java               # Application entry point
│   │   ├── cli/                    # Interactive shell & command processor
│   │   │   ├── Shell.java
│   │   │   └── CommandProcessor.java
│   │   ├── engine/                 # Database engine lifecycle coordinator
│   │   │   └── DatabaseEngine.java
│   │   ├── sql/
│   │   │   ├── lexer/              # Draft files (Phase B — not yet implemented)
│   │   │   ├── parser/             # Planned (Phase C)
│   │   │   └── ast/                # Planned (Phase C)
│   │   ├── catalog/                # Planned (Phase D)
│   │   ├── storage/                # Planned (Phase E)
│   │   │   ├── page/
│   │   │   └── index/
│   │   ├── execution/              # Planned (Phase F)
│   │   ├── transaction/            # Planned (Phase G)
│   │   ├── history/                # Planned (Phase G)
│   │   ├── optimizer/              # Planned (Phase H)
│   │   └── util/                   # Planned shared utilities
│   └── test/java/com/filza/
│       └── engine/
│           └── DatabaseEngineTest.java
├── .gitignore
├── build.bat
├── run.bat
├── test.bat
├── dev.bat
├── pom.xml
├── README.md
├── FSQL_LANGUAGE.md                # Draft FSQL language specification
├── CHANGELOG.md
└── CONTRIBUTING.md
```

---

## Development Roadmap

- [x] **Phase A — Project Stabilization:** Repo audit, `.gitignore`, untracked `target/`, Maven/JAR config, Windows scripts, CI, documentation, smoke test
- [ ] **Phase B — FSQL Lexer:** `TokenType`, `Token` (with line/column), `Lexer`, `LexerException`, comprehensive JUnit tests
- [ ] **Phase C — Parser & AST:** Recursive-descent parser for `CREATE DATABASE`, `USE`, `CREATE TABLE`, `INSERT`, `SELECT`, `SHOW`, `DESCRIBE`
- [ ] **Phase D — Catalog:** Database/table/column metadata, data types, validation, persistence
- [ ] **Phase E — Storage Engine:** Custom binary page-based storage format with integrity checks
- [ ] **Phase F — Query Execution:** Table scan, insert, projection, filtering, update, delete, sorting
- [ ] **Phase G — Safety & Recovery:** `PREVIEW`, confirmation, transactions, WAL, crash recovery, history, `UNDO LAST`
- [ ] **Phase H — Performance:** B+/B-tree indexes, query plans, `EXPLAIN`, `PROFILE`, `ANALYZE TABLE`, optimizer
- [ ] **Phase I — Reliability:** Expanded tests, persistence/restart tests, corruption tests, benchmarks

---

## Documentation

- [FSQL_LANGUAGE.md](FSQL_LANGUAGE.md) — Draft language specification for FSQL
- [CHANGELOG.md](CHANGELOG.md) — Milestone and release history
- [CONTRIBUTING.md](CONTRIBUTING.md) — Workflow, coding standards, and commit conventions

---

## Current Implementation Status

- **Version:** `0.1.0`
- **Phase:** A (Project Stabilization)
- **Language:** Java 21
- **Query Language:** FSQL (draft specification; execution not yet implemented)
- **Persistence:** Not yet implemented
- **License:** Not yet specified

---

*Built from scratch under the Filza project.*
