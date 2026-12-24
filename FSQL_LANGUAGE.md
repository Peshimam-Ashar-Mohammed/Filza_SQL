# FSQL — Filza Structured Query Language Reference

> **Status: Implemented (v0.1.0)**
>
> This specification matches the FSQL features actually implemented and tested in FilzaDB `0.1.0`.

## 1. Lexical Rules

- **Keywords:** Case-insensitive (`SELECT`, `select`, `Select` are equivalent). Original token spelling is preserved.
- **Identifiers:** Start with a letter or `_`, followed by letters, digits, or `_`. Original spelling is preserved for display; catalog lookups are case-insensitive.
- **Strings:** Single-quoted (`'Ashar'`). Escape literal single quotes by doubling (`'O''Brien'`).
- **Numbers:** Integers (`42`) and decimals (`3.14`).
- **Comments:** Single-line `-- ...` and multi-line `/* ... */`.
- **Statements:** Terminated by `;`. Multiple statements may appear in a single input separated by `;`.
- **Errors:** Lexical, syntax, semantic, catalog, execution, and storage errors report clear messages including 1-based line and column where applicable.

## 2. Data Types

| Type | Aliases | Storage Representation |
|---|---|---|
| `INT` | `INTEGER` | 32-bit signed integer |
| `BIGINT` | `LONG` | 64-bit signed integer |
| `DECIMAL` | `FLOAT`, `DOUBLE` | 64-bit IEEE-754 double |
| `TEXT` | `VARCHAR`, `STRING` | Length-prefixed UTF-8 string |
| `BOOLEAN` | `BOOL` | 1-byte boolean (`TRUE` / `FALSE`) |

## 3. Operators & Expressions

- **Arithmetic:** `+`, `-`, `*`, `/`, `%`, unary `-`
- **Comparison:** `=`, `!=`, `<>`, `<`, `<=`, `>`, `>=`
- **Predicates:** `IS [NOT] NULL`, `[NOT] LIKE` (`%` and `_` wildcards, case-insensitive), `[NOT] BETWEEN a AND b`, `[NOT] IN (v1, v2, ...)`
- **Logical:** `AND`, `OR`, `NOT`
- **Scalar functions:** `UPPER(x)`, `LOWER(x)`, `LENGTH(x)`, `ABS(x)`
- **Aggregates:** `COUNT(*)`, `COUNT(col)`, `SUM(col)`, `AVG(col)`, `MIN(col)`, `MAX(col)`

## 4. Supported Statements

### Database & Schema (DDL)
```sql
CREATE DATABASE filza;
DROP DATABASE filza;
USE filza;

CREATE TABLE users (
    id INT PRIMARY KEY,
    name TEXT NOT NULL,
    email TEXT UNIQUE,
    age INT DEFAULT 18
);
DROP TABLE users;

CREATE [UNIQUE] INDEX idx_age ON users (age);
DROP INDEX idx_age ON users;
```

### Data Manipulation (DML)
```sql
INSERT INTO users VALUES (1, 'Ashar', 'ashar@filza.dev', 19), (2, 'Alex', 'alex@filza.dev', 22);
INSERT INTO users (id, name, email) VALUES (3, 'Liam', 'liam@filza.dev');

SELECT [DISTINCT] <items | *>
FROM <table> [alias]
[{INNER | LEFT | RIGHT} JOIN <other> [alias] ON <cond>]
[WHERE <cond>]
[GROUP BY <expr>, ...]
[HAVING <cond>]
[ORDER BY <expr> [ASC | DESC], ...]
[LIMIT <n>]
[OFFSET <n>];

UPDATE users SET age = age + 1 WHERE id = 1;
DELETE FROM users WHERE age < 18;
```

### Human-Readable Administrative Commands
```sql
SHOW DATABASES;
SHOW TABLES;
SHOW TABLE STATUS;
SHOW INDEXES FROM users;
DESCRIBE users;
COUNT ROWS IN users;
```

### Transactions, Safety & History
```sql
BEGIN [TRANSACTION];
COMMIT;
ROLLBACK;

PREVIEW DELETE FROM users WHERE age < 18;
PREVIEW UPDATE users SET age = 20 WHERE id = 1;
SHOW HISTORY;
UNDO LAST;
UNDO <operation_id>;
```

### Query Diagnostics & Optimizer
```sql
EXPLAIN SELECT * FROM users WHERE id = 1;
PROFILE SELECT * FROM users WHERE age BETWEEN 18 AND 25;
ANALYZE TABLE users;
```

## 5. Differences Between FSQL and Standard SQL

| Feature | Standard SQL | FSQL |
|---|---|---|
| Row count shorthand | `SELECT COUNT(*) FROM t;` | Adds `COUNT ROWS IN t;` |
| Non-destructive preview | Not standard | `PREVIEW DELETE ...;` and `PREVIEW UPDATE ...;` |
| Built-in history & undo | Manual rollback only | Persistent `SHOW HISTORY;`, `UNDO LAST;`, `UNDO <id>;` |
| Diagnostics | Vendor-specific | Unified `EXPLAIN`, `PROFILE`, `ANALYZE TABLE`, `SHOW TABLE STATUS`, `SHOW INDEXES FROM` |

## 6. Reserved Keywords

`SELECT`, `FROM`, `WHERE`, `CREATE`, `DATABASE`, `DATABASES`, `TABLE`, `TABLES`, `INDEX`, `INDEXES`, `ON`, `INSERT`, `INTO`, `VALUES`, `UPDATE`, `SET`, `DELETE`, `DROP`, `USE`, `SHOW`, `DESCRIBE`, `ORDER`, `BY`, `GROUP`, `HAVING`, `LIMIT`, `OFFSET`, `ASC`, `DESC`, `AND`, `OR`, `NOT`, `NULL`, `IS`, `IN`, `LIKE`, `BETWEEN`, `AS`, `DISTINCT`, `JOIN`, `INNER`, `LEFT`, `RIGHT`, `PRIMARY`, `KEY`, `UNIQUE`, `DEFAULT`, `STATUS`, `INT`, `INTEGER`, `BIGINT`, `DECIMAL`, `FLOAT`, `DOUBLE`, `TEXT`, `VARCHAR`, `BOOLEAN`, `BOOL`, `TRUE`, `FALSE`, `COUNT`, `SUM`, `AVG`, `MIN`, `MAX`, `BEGIN`, `TRANSACTION`, `COMMIT`, `ROLLBACK`, `ROWS`, `PREVIEW`, `UNDO`, `LAST`, `HISTORY`, `EXPLAIN`, `PROFILE`, `ANALYZE`.
