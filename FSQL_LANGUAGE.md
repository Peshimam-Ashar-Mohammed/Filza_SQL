# FSQL — Filza Structured Query Language Specification

> **Status: DRAFT (v0.1.0)**
>
> This document defines the **proposed** design of FSQL for FilzaDB.
> **None of the FSQL statements below are executed by the engine yet.**
> Currently, only built-in CLI shell commands (`HELP`, `VERSION`, `STATUS`, `ABOUT`, `SYSINFO`, `CLEAR`, `BANNER`, `TIME`, `EXIT`) are implemented in `CommandProcessor.java`.
> Draft placeholder files exist under `src/main/java/com/filza/sql/lexer/` (`TokenType.java`, `Token.java`, empty `Lexer.java`) and will be completed in **Phase B**.

---

## 1. Design Goals

FSQL is a hybrid query language combining:
- **SQL-inspired syntax** for familiar relational operations.
- **Human-readable administrative commands** (`SHOW`, `DESCRIBE`, `COUNT ROWS IN`).
- **Built-in safety and recovery commands** (`PREVIEW`, `SHOW HISTORY`, `UNDO LAST`).
- **Performance and diagnostic commands** (`EXPLAIN`, `PROFILE`, `SHOW INDEXES`, `ANALYZE TABLE`).

---

## 2. Case Sensitivity Rules

- **Keywords:** Case-insensitive. `SELECT`, `select`, and `Select` are equivalent.
- **Identifiers (databases, tables, columns):** Preserve original spelling as written in token values. (Exact case-sensitivity behavior for name lookup will be finalized in Phase D — Catalog; default conservative proposal is case-insensitive matching while preserving declared casing for display.)
- **String literals:** Case-sensitive. Original characters and casing are preserved verbatim.

---

## 3. Comments *(Planned)*

- Single-line comment: `-- comment to end of line`
- Block comment *(optional / later milestone)*: `/* multi-line comment */`

---

## 4. Semicolon Handling *(Planned)*

- Statements are terminated by `;`.
- In interactive CLI mode, single-statement trailing semicolons are required by FSQL grammar; behavior for missing semicolons will produce a clear syntax error pointing to the expected position (line and column).

---

## 5. String Escaping *(Planned)*

- String literals are enclosed in single quotes: `'Ashar'`.
- Escaped single quote inside a string follows standard SQL doubling: `'O''Brien'` → `O'Brien`.
- Backslash escaping is **not** assumed by default (may be revisited only if documented explicitly).
- Unterminated string literals must raise a `LexerException` with starting line and column.

---

## 6. Data Types *(Planned)*

| Type | Description | Status |
|---|---|---|
| `INT` | 32-bit signed integer (or 64-bit if revised before Phase E) | Planned |
| `DECIMAL` | Floating/decimal numeric literal support at lexer level; exact storage representation TBD in Phase D/E | Planned |
| `TEXT` | Variable-length UTF-8 string | Planned |
| `BOOLEAN` *(future)* | `TRUE` / `FALSE` | Future |
| `NULL` | Absence of a value | Planned |

---

## 7. Operators *(Planned)*

### Arithmetic
| Operator | Meaning |
|---|---|
| `+` | Addition |
| `-` | Subtraction |
| `*` | Multiplication (also wildcard in `SELECT *`) |
| `/` | Division |
| `%` | Modulo |

### Comparison
| Operator | Meaning |
|---|---|
| `=` | Equal to (also used for assignment in `UPDATE ... SET col = val`) |
| `!=` or `<>` | Not equal to |
| `>` | Greater than |
| `<` | Less than |
| `>=` | Greater than or equal to |
| `<=` | Less than or equal to |

### Logical
- `AND`
- `OR`
- `NOT`

---

## 8. Punctuation

| Symbol | Purpose |
|---|---|
| `,` | List separator (columns, values) |
| `;` | Statement terminator |
| `.` | Qualified names (e.g., `db.table`, `table.column`) |
| `(` `)` | Grouping, column definitions, value lists |

---

## 9. Keywords & Reserved Keywords *(Draft)*

### Existing draft `TokenType` keywords (`src/main/java/com/filza/sql/lexer/TokenType.java`)
- **SQL-style:** `SELECT`, `FROM`, `WHERE`, `CREATE`, `DATABASE`, `TABLE`, `INSERT`, `INTO`, `VALUES`, `UPDATE`, `SET`, `DELETE`, `DROP`, `USE`, `SHOW`, `DESCRIBE`, `ORDER`, `BY`, `GROUP`, `HAVING`, `LIMIT`, `OFFSET`, `ASC`, `DESC`, `AND`, `OR`, `NOT`, `NULL`, `AS`, `DISTINCT`
- **FSQL-specific:** `PREVIEW`, `UNDO`, `HISTORY`, `EXPLAIN`, `PROFILE`, `ANALYZE`

### Additional keywords needed by target grammar (to be added in Phase B)
- `DATABASES`, `TABLES`, `INDEXES`, `COUNT`, `ROWS`, `IN`, `LAST`
- Data type keywords: `INT`, `TEXT`, `DECIMAL` *(or parsed as type identifiers — decision finalized in Phase B/C)*

> All keywords listed as reserved cannot be used as unquoted identifiers once the lexer and parser are implemented.

---

## 10. Proposed Statement Grammar *(Draft)*

### Database & Schema Management (Phase C target)
```sql
CREATE DATABASE <database_name>;
USE <database_name>;

CREATE TABLE <table_name> (
    <column_name> <data_type>,
    ...
);
```

Example:
```sql
CREATE DATABASE filza;
USE filza;

CREATE TABLE users (
    id INT,
    name TEXT,
    age INT
);
```

### Data Manipulation (Phase C / F target)
```sql
INSERT INTO <table_name> VALUES (<expr>, ...);
SELECT <column_list | *> FROM <table_name> [WHERE <condition>] [ORDER BY <column> [ASC | DESC]] [LIMIT <n>];
UPDATE <table_name> SET <column> = <expr>, ... [WHERE <condition>];
DELETE FROM <table_name> [WHERE <condition>];
```

Examples:
```sql
INSERT INTO users VALUES (1, 'Ashar', 19);
SELECT * FROM users;
UPDATE users SET age = 20 WHERE id = 1;
DELETE FROM users WHERE id = 1;
```

### Human-Readable Administrative Commands (Phase C / F target)
```sql
SHOW DATABASES;
SHOW TABLES;
DESCRIBE <table_name>;
COUNT ROWS IN <table_name>;
```

### Safety & Recovery Commands (Phase G target)
```sql
PREVIEW DELETE FROM <table_name> [WHERE <condition>];
SHOW HISTORY;
UNDO LAST;
```

> `UNDO LAST` will only be enabled once real before-state / recovery logging is recorded on disk (Phase G).

### Performance & Diagnostics Commands (Phase H target)
```sql
EXPLAIN <query>;
PROFILE <query>;
SHOW INDEXES FROM <table_name>;
ANALYZE TABLE <table_name>;
```

---

## 11. Error Reporting *(Planned)*

Errors from lexing, parsing, catalog validation, and execution will report:
- Error phase/type (e.g., `LexerException`, later `ParserException`, etc.)
- Human-readable message explaining what failed
- Source position, 1-based line number, and 1-based column number where applicable

---

## 12. Differences Between FSQL and Standard SQL

| Area | Standard SQL | FSQL (Proposed) |
|---|---|---|
| Row count shorthand | `SELECT COUNT(*) FROM t;` | Adds `COUNT ROWS IN t;` |
| Safety preview | Not standard | Adds `PREVIEW DELETE FROM ...;` (and future destructive previews) |
| Built-in undo | Requires manual transaction rollback | Plans `SHOW HISTORY;` and `UNDO LAST;` backed by real recovery logs |
| Diagnostics | Vendor-specific (`EXPLAIN ANALYZE`, etc.) | Unified `EXPLAIN`, `PROFILE`, `SHOW INDEXES FROM`, `ANALYZE TABLE` |
| Scope | Full ANSI SQL feature set | Intentionally minimal, incrementally built from scratch |
