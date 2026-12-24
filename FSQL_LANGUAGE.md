# FSQL — Filza Structured Query Language Reference

> **Status: Implemented (v0.1.0)**
>
> FSQL supports **two equivalent styles** compiled into the exact same AST and execution pipeline:
> 1. **Native FSQL** *(primary, human-readable)*: `MAKE`, `OPEN`, `CLOSE`, `ADD TO`, `FIND ... IN`, `SORT BY`, `CHANGE ... SET`, `REMOVE`, `INSPECT`, `COUNT`
> 2. **SQL-Compatible**: `CREATE`, `USE`, `INSERT INTO`, `SELECT ... FROM`, `ORDER BY`, `UPDATE ... SET`, `DELETE FROM`, `DROP`, `DESCRIBE`, `COUNT ROWS IN`

## 1. Native FSQL ↔ SQL-Compatible Equivalence

| Operation | Native FSQL (Primary) | SQL-Compatible Alias | Shared AST Node |
|---|---|---|---|
| Create DB | `MAKE DATABASE music;` | `CREATE DATABASE music;` | `Statement.CreateDatabase` |
| Open DB | `OPEN DATABASE music;` / `OPEN music;` | `USE music;` | `Statement.UseDatabase` |
| Close DB | `CLOSE DATABASE;` | *(native only)* | `Statement.CloseDatabase` |
| Remove DB | `REMOVE DATABASE music;` | `DROP DATABASE music;` | `Statement.DropDatabase` |
| Create Table | `MAKE TABLE tracks (...);` | `CREATE TABLE tracks (...);` | `Statement.CreateTable` |
| Inspect Table | `INSPECT tracks;` | `DESCRIBE tracks;` | `Statement.DescribeTable` |
| Remove Table | `REMOVE TABLE tracks;` | `DROP TABLE tracks;` | `Statement.DropTable` |
| Create Index | `MAKE [UNIQUE] INDEX i ON t (c);` | `CREATE [UNIQUE] INDEX i ON t (c);` | `Statement.CreateIndex` |
| Remove Index | `REMOVE INDEX i [ON t];` | `DROP INDEX i [ON t];` | `Statement.DropIndex` |
| Insert Rows | `ADD TO t [(cols)] VALUES (...);` | `INSERT INTO t [(cols)] VALUES (...);` | `Statement.Insert` |
| Query Rows | `FIND [DISTINCT] ALL \| cols IN t ...` | `SELECT [DISTINCT] * \| cols FROM t ...` | `Statement.Select` |
| Sort Clause | `SORT BY expr [ASC\|DESC]` | `ORDER BY expr [ASC\|DESC]` | `OrderByItem` |
| Count Rows | `COUNT t;` | `COUNT ROWS IN t;` | `Statement.CountRows` |
| Update Rows | `CHANGE t SET c = v [WHERE ...];` | `UPDATE t SET c = v [WHERE ...];` | `Statement.Update` |
| Delete Rows | `REMOVE FROM t WHERE ...;` | `DELETE FROM t WHERE ...;` | `Statement.Delete` |
| Preview | `PREVIEW REMOVE FROM ...;` / `PREVIEW CHANGE ...;` | `PREVIEW DELETE FROM ...;` / `PREVIEW UPDATE ...;` | `Statement.Preview` |
| Explain | `EXPLAIN FIND ALL IN t ...;` | `EXPLAIN SELECT * FROM t ...;` | `Statement.Explain` |
| Profile | `PROFILE FIND ALL IN t ...;` | `PROFILE SELECT * FROM t ...;` | `Statement.Profile` |
| Analyze | `ANALYZE t;` | `ANALYZE TABLE t;` | `Statement.AnalyzeTable` |

## 2. Safety Rules for `REMOVE` / `DELETE`

- `REMOVE` requires a clear target (`DATABASE`, `TABLE`, `INDEX`, or `FROM`). Writing ambiguous `REMOVE tracks;` fails with usage suggestions.
- Bare `REMOVE FROM tracks;` / `DELETE FROM tracks;` without a `WHERE` clause is rejected by semantic analysis with a safety message guiding you to `PREVIEW REMOVE FROM tracks;` or an explicit `WHERE` condition (`WHERE 1 = 1` if deleting all rows is intentional).

## 3. Data Types & Expressions

| Type | Aliases | Storage |
|---|---|---|
| `INT` | `INTEGER` | 32-bit signed integer |
| `BIGINT` | `LONG` | 64-bit signed integer |
| `DECIMAL` | `FLOAT`, `DOUBLE` | 64-bit IEEE-754 double |
| `TEXT` | `VARCHAR`, `STRING` | Length-prefixed UTF-8 string |
| `BOOLEAN` | `BOOL` | 1-byte boolean (`TRUE` / `FALSE`) |

- **Operators:** `+`, `-`, `*`, `/`, `%`, `=`, `!=`, `<>`, `<`, `<=`, `>`, `>=`, `AND`, `OR`, `NOT`
- **Predicates:** `IS [NOT] NULL`, `[NOT] LIKE`, `[NOT] BETWEEN a AND b`, `[NOT] IN (v1, v2, ...)`
- **Aggregates:** `COUNT(*)`, `COUNT(col)`, `SUM`, `AVG`, `MIN`, `MAX`
- **Scalar functions:** `UPPER`, `LOWER`, `LENGTH`, `ABS`
- **Comments:** `-- single line` and `/* multi-line */`
- **Escaping:** Double single-quotes (`'O''Brien'`)
- **Case sensitivity:** Keywords are case-insensitive; identifiers and string values preserve original casing.

## 4. Reserved Keywords

`MAKE`, `OPEN`, `CLOSE`, `REMOVE`, `ADD`, `TO`, `FIND`, `ALL`, `SORT`, `CHANGE`, `INSPECT`, `SELECT`, `FROM`, `WHERE`, `CREATE`, `DATABASE`, `DATABASES`, `TABLE`, `TABLES`, `INDEX`, `INDEXES`, `ON`, `INSERT`, `INTO`, `VALUES`, `UPDATE`, `SET`, `DELETE`, `DROP`, `USE`, `SHOW`, `DESCRIBE`, `ORDER`, `BY`, `GROUP`, `HAVING`, `LIMIT`, `OFFSET`, `ASC`, `DESC`, `AND`, `OR`, `NOT`, `NULL`, `IS`, `IN`, `LIKE`, `BETWEEN`, `AS`, `DISTINCT`, `JOIN`, `INNER`, `LEFT`, `RIGHT`, `PRIMARY`, `KEY`, `UNIQUE`, `DEFAULT`, `STATUS`, `INT`, `INTEGER`, `BIGINT`, `DECIMAL`, `FLOAT`, `DOUBLE`, `TEXT`, `VARCHAR`, `BOOLEAN`, `BOOL`, `TRUE`, `FALSE`, `COUNT`, `SUM`, `AVG`, `MIN`, `MAX`, `BEGIN`, `TRANSACTION`, `COMMIT`, `ROLLBACK`, `ROWS`, `PREVIEW`, `UNDO`, `LAST`, `HISTORY`, `EXPLAIN`, `PROFILE`, `ANALYZE`.
