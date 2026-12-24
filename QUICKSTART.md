# FilzaDB Quickstart

Get started with **FilzaDB** in 2 minutes using **native FSQL** — human-readable, beginner-friendly, and backed by a real custom storage engine.

> Conventional SQL syntax (`CREATE`, `USE`, `INSERT`, `SELECT`, `UPDATE`, `DELETE`, `DROP`) also works everywhere!

## 1. Launch FilzaDB

- **Windows:** double-click `run.bat` (or run `run.bat` in CMD / PowerShell)
- **Linux / macOS:**
  ```bash
  mvn clean package
  java -jar target/filzadb-0.1.0.jar
  ```

You will see the `filza>` prompt.

## 2. Create & Open a Database

```sql
MAKE DATABASE music;
OPEN DATABASE music;
```

The prompt switches automatically to `music>`.

## 3. Create a Table

```sql
MAKE TABLE tracks (
    id INT PRIMARY KEY,
    title TEXT NOT NULL,
    artist TEXT,
    duration INT
);
```

Inspect its schema anytime:

```sql
INSPECT tracks;
```

## 4. Add Records

```sql
ADD TO tracks VALUES
    (1, 'Lose Yourself', 'Eminem', 326),
    (2, 'Mockingbird', 'Eminem', 251),
    (3, 'Stan', 'Eminem', 404);
```

## 5. Find Records

```sql
FIND ALL IN tracks;
```

Expected output:

```text
+----+---------------+--------+----------+
| id | title         | artist | duration |
+----+---------------+--------+----------+
| 1  | Lose Yourself | Eminem | 326      |
| 2  | Mockingbird   | Eminem | 251      |
| 3  | Stan          | Eminem | 404      |
+----+---------------+--------+----------+
```

Filter, sort, and count:

```sql
FIND title, duration IN tracks WHERE duration > 300 SORT BY duration ASC;
COUNT tracks;
```

## 6. Update Records

```sql
CHANGE tracks SET artist = 'Marshall Mathers' WHERE id = 1;
```

## 7. Remove Records Safely & Undo

Always preview destructive changes first:

```sql
PREVIEW REMOVE FROM tracks WHERE id = 3;
REMOVE FROM tracks WHERE id = 3;
SHOW HISTORY;
UNDO LAST;
```

> Bare `REMOVE FROM tracks;` without a `WHERE` clause is blocked by default to protect your data.

## 8. Use Transactions

```sql
BEGIN;
CHANGE tracks SET duration = 999 WHERE id = 1;
ROLLBACK;   -- or COMMIT; to save permanently
```

## 9. Explore & Exit

- `GUIDE` — interactive beginner tour inside the shell
- `EXAMPLES` — native FSQL vs SQL-compatible cheat sheet
- `HELP <topic>` — `DATABASE`, `TABLE`, `FIND`, `SAFETY`, `TRANSACTIONS`, `INDEXES`
- `CLOSE DATABASE;` — return to the `filza>` prompt
- `EXIT` — save, checkpoint, and shut down FilzaDB cleanly
