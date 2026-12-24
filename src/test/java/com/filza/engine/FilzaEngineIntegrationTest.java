package com.filza.engine;

import com.filza.execution.ExecutionException;
import com.filza.execution.QueryResult;
import com.filza.semantic.SemanticException;
import com.filza.storage.StorageException;
import com.filza.transaction.TransactionManager;
import com.filza.transaction.wal.WalRecord;
import com.filza.transaction.wal.WriteAheadLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end integration tests exercising FSQL lexing, parsing, semantic analysis,
 * persistent catalog, slotted-page storage, B+ tree indexes, WAL transactions,
 * crash recovery, history/undo, optimizer/diagnostics, and restart persistence.
 */
class FilzaEngineIntegrationTest {

    @TempDir
    Path tempDir;

    @Test
    void fullCrudJoinsAggregatesAndPersistenceAcrossRestart() {
        DatabaseEngine engine = new DatabaseEngine(new EngineConfig(tempDir));
        engine.start();
        try {
            engine.execute("""
                    CREATE DATABASE filza;
                    USE filza;
                    CREATE TABLE users (
                        id INT PRIMARY KEY,
                        name TEXT NOT NULL,
                        email TEXT UNIQUE,
                        age INT DEFAULT 18
                    );
                    CREATE TABLE orders (
                        order_id INT PRIMARY KEY,
                        user_id INT NOT NULL,
                        amount DECIMAL NOT NULL
                    );
                    INSERT INTO users VALUES
                        (1, 'Ashar', 'ashar@filza.dev', 19),
                        (2, 'Alex', 'alex@filza.dev', 22),
                        (3, 'Maya', 'maya@filza.dev', 17),
                        (4, 'Sara', 'sara@filza.dev', 22);
                    INSERT INTO orders VALUES
                        (101, 1, 50.0),
                        (102, 1, 25.5),
                        (103, 2, 100.0);
                    """);

            // Duplicate PK and UNIQUE must fail
            assertThrows(StorageException.class,
                    () -> engine.execute("INSERT INTO users VALUES (1, 'Dup', 'dup@filza.dev', 30);"));
            assertThrows(StorageException.class,
                    () -> engine.execute("INSERT INTO users VALUES (5, 'DupEmail', 'ashar@filza.dev', 30);"));
            assertThrows(ExecutionException.class,
                    () -> engine.execute("INSERT INTO users VALUES (6, NULL, 'null@filza.dev', 30);"));

            // DEFAULT value via explicit column list
            engine.execute("INSERT INTO users (id, name, email) VALUES (5, 'Liam', 'liam@filza.dev');");
            QueryResult liam = engine.executeSingle("SELECT age FROM users WHERE id = 5;");
            assertEquals(18, liam.rows().get(0)[0]);

            // DISTINCT, WHERE, LIKE, BETWEEN, IN, ORDER BY, LIMIT, OFFSET
            QueryResult distinctAges = engine.executeSingle("SELECT DISTINCT age FROM users ORDER BY age ASC;");
            assertEquals(4, distinctAges.rows().size()); // 17, 18, 19, 22

            QueryResult likeRes = engine.executeSingle("SELECT name FROM users WHERE name LIKE 'A%' ORDER BY name;");
            assertEquals(List.of("Alex", "Ashar"), likeRes.rows().stream().map(r -> r[0]).toList());

            QueryResult betweenRes = engine.executeSingle("SELECT name FROM users WHERE age BETWEEN 18 AND 19 ORDER BY age;");
            assertEquals(2, betweenRes.rows().size());

            QueryResult pageRes = engine.executeSingle("SELECT id FROM users ORDER BY id ASC LIMIT 2 OFFSET 1;");
            assertEquals(List.of(2, 3), pageRes.rows().stream().map(r -> r[0]).toList());

            // Aggregates, GROUP BY, HAVING
            QueryResult agg = engine.executeSingle("SELECT COUNT(*), SUM(amount), AVG(amount), MIN(amount), MAX(amount) FROM orders;");
            assertEquals(3L, agg.rows().get(0)[0]);
            assertEquals(175.5, (Double) agg.rows().get(0)[1], 0.001);
            assertEquals(58.5, (Double) agg.rows().get(0)[2], 0.001);

            QueryResult grouped = engine.executeSingle("""
                    SELECT user_id, COUNT(*) AS cnt, SUM(amount) AS total
                    FROM orders
                    GROUP BY user_id
                    HAVING COUNT(*) > 1;
                    """);
            assertEquals(1, grouped.rows().size());
            assertEquals(1, grouped.rows().get(0)[0]);
            assertEquals(2L, grouped.rows().get(0)[1]);

            // JOINs
            QueryResult innerJoin = engine.executeSingle("""
                    SELECT u.name, o.amount
                    FROM users u
                    INNER JOIN orders o ON u.id = o.user_id
                    ORDER BY o.order_id ASC;
                    """);
            assertEquals(3, innerJoin.rows().size());
            assertEquals("Ashar", innerJoin.rows().get(0)[0]);

            QueryResult leftJoin = engine.executeSingle("""
                    SELECT u.name, o.order_id
                    FROM users u
                    LEFT JOIN orders o ON u.id = o.user_id
                    WHERE u.id = 4;
                    """);
            assertEquals(1, leftJoin.rows().size());
            assertEquals(null, leftJoin.rows().get(0)[1]);

            // COUNT ROWS IN, DESCRIBE, SHOW TABLES, SHOW TABLE STATUS
            assertEquals(5L, engine.executeSingle("COUNT ROWS IN users;").rows().get(0)[1]);
            assertEquals(4, engine.executeSingle("DESCRIBE users;").rows().size());
            assertEquals(2, engine.executeSingle("SHOW TABLES;").rows().size());
            assertEquals(2, engine.executeSingle("SHOW TABLE STATUS;").rows().size());

            // UPDATE
            engine.execute("UPDATE users SET age = age + 1 WHERE id = 1;");
        } finally {
            engine.shutdown();
        }

        // Restart engine from disk and confirm everything persisted
        DatabaseEngine restarted = new DatabaseEngine(new EngineConfig(tempDir));
        restarted.start();
        try {
            assertEquals("filza", restarted.getCurrentDatabaseName());
            QueryResult ashar = restarted.executeSingle("SELECT name, age FROM users WHERE id = 1;");
            assertEquals("Ashar", ashar.rows().get(0)[0]);
            assertEquals(20, ashar.rows().get(0)[1]);
            assertTrue(ashar.usedIndex(), "Primary key lookup should use B+ tree index after restart");
            assertEquals(5L, restarted.executeSingle("COUNT ROWS IN users;").rows().get(0)[1]);

            // History persisted across restart
            QueryResult hist = restarted.executeSingle("SHOW HISTORY;");
            assertTrue(hist.rows().size() >= 3);

            // Drop table & drop database
            restarted.execute("DROP TABLE orders;");
            assertThrows(RuntimeException.class, () -> restarted.execute("SELECT * FROM orders;"));
            restarted.execute("DROP DATABASE filza;");
            assertThrows(SemanticException.class, () -> restarted.execute("USE filza;"));
        } finally {
            restarted.shutdown();
        }
    }

    @Test
    void previewUndoTransactionsAndWalRecoveryWorkEndToEnd() {
        DatabaseEngine engine = new DatabaseEngine(new EngineConfig(tempDir));
        engine.start();
        try {
            engine.execute("""
                    CREATE DATABASE safety;
                    USE safety;
                    CREATE TABLE items (id INT PRIMARY KEY, name TEXT, qty INT);
                    INSERT INTO items VALUES (1, 'Pen', 10), (2, 'Book', 5), (3, 'Bag', 2);
                    """);

            // PREVIEW DELETE does not remove rows
            QueryResult preview = engine.executeSingle("PREVIEW DELETE FROM items WHERE qty < 6;");
            assertEquals(2, preview.rows().size());
            assertEquals(3L, engine.executeSingle("COUNT ROWS IN items;").rows().get(0)[1]);

            // DELETE then UNDO LAST restores both deleted rows and index entries
            engine.execute("DELETE FROM items WHERE qty < 6;");
            assertEquals(1L, engine.executeSingle("COUNT ROWS IN items;").rows().get(0)[1]);

            engine.execute("UNDO LAST;");
            assertEquals(3L, engine.executeSingle("COUNT ROWS IN items;").rows().get(0)[1]);
            assertEquals("Book", engine.executeSingle("SELECT name FROM items WHERE id = 2;").rows().get(0)[0]);

            // Double UNDO of same operation ID must fail safely
            QueryResult hist = engine.executeSingle("SHOW HISTORY;");
            long lastId = (Long) hist.rows().get(hist.rows().size() - 1)[0];
            assertThrows(ExecutionException.class, () -> engine.execute("UNDO " + lastId + ";"));

            // Explicit transaction ROLLBACK reverts mutations
            engine.execute("""
                    BEGIN TRANSACTION;
                    INSERT INTO items VALUES (4, 'Lamp', 7);
                    UPDATE items SET qty = 99 WHERE id = 1;
                    DELETE FROM items WHERE id = 3;
                    """);
            assertEquals(3L, engine.executeSingle("COUNT ROWS IN items;").rows().get(0)[1]);
            engine.execute("ROLLBACK;");
            assertEquals(3L, engine.executeSingle("COUNT ROWS IN items;").rows().get(0)[1]);
            assertEquals(10, engine.executeSingle("SELECT qty FROM items WHERE id = 1;").rows().get(0)[0]);
            assertEquals("Bag", engine.executeSingle("SELECT name FROM items WHERE id = 3;").rows().get(0)[0]);

            // Explicit transaction COMMIT persists mutations
            engine.execute("""
                    BEGIN TRANSACTION;
                    INSERT INTO items VALUES (4, 'Lamp', 7);
                    COMMIT;
                    """);
            assertEquals(4L, engine.executeSingle("COUNT ROWS IN items;").rows().get(0)[1]);
        } finally {
            engine.shutdown();
        }

        // Simulate an uncommitted INSERT left in WAL as if JVM crashed mid-transaction
        DatabaseEngine prep = new DatabaseEngine(new EngineConfig(tempDir));
        prep.start();
        prep.execute("INSERT INTO items VALUES (99, 'Ghost', 1);");
        long ghostRowId = prep.executeSingle("SHOW HISTORY;").rows().size() > 0 ? 6L : -1L;
        prep.shutdown();

        // Append a dangling uncommitted INSERT record matching the Ghost rowId
        try (WriteAheadLog wal = new WriteAheadLog(tempDir)) {
            long tx = wal.allocateTxId();
            wal.append(tx, WalRecord.OpType.BEGIN, "safety", "items", 0L, null, null, false);
            wal.append(tx, WalRecord.OpType.INSERT, "safety", "items", ghostRowId, null, new byte[0], true);
        }

        DatabaseEngine recovered = new DatabaseEngine(new EngineConfig(tempDir));
        recovered.start();
        try {
            TransactionManager.RecoveryReport report = recovered.getLastRecoveryReport();
            assertEquals(1, report.undoneOperations(), "Uncommitted WAL INSERT should be undone on startup");
            assertEquals(4L, recovered.executeSingle("COUNT ROWS IN items;").rows().get(0)[1]);
            assertTrue(recovered.executeSingle("SELECT * FROM items WHERE id = 99;").rows().isEmpty());
        } finally {
            recovered.shutdown();
        }
    }

    @Test
    void indexScanOptimizerExplainProfileAnalyzeAndLargerDataset() {
        DatabaseEngine engine = new DatabaseEngine(new EngineConfig(tempDir));
        engine.start();
        try {
            engine.execute("""
                    CREATE DATABASE perf;
                    USE perf;
                    CREATE TABLE events (id INT PRIMARY KEY, category TEXT, score INT);
                    """);

            StringBuilder batch = new StringBuilder("INSERT INTO events VALUES ");
            for (int i = 1; i <= 500; i++) {
                if (i > 1) batch.append(", ");
                batch.append("(").append(i).append(", 'cat_").append(i % 10).append("', ").append(i * 3).append(")");
            }
            batch.append(";");
            engine.execute(batch.toString());

            // Non-indexed column uses SeqScan
            QueryResult explainSeq = engine.executeSingle("EXPLAIN SELECT * FROM events WHERE score = 300;");
            assertFalse(explainSeq.usedIndex());

            // Create B+ tree index on score
            engine.execute("CREATE INDEX idx_score ON events (score);");
            QueryResult analyze = engine.executeSingle("ANALYZE TABLE events;");
            assertEquals(3, analyze.rows().size());
            assertEquals(500, analyze.rows().get(0)[1]);

            QueryResult indexes = engine.executeSingle("SHOW INDEXES FROM events;");
            assertEquals(2, indexes.rows().size()); // PK + idx_score

            QueryResult explainIdx = engine.executeSingle("EXPLAIN SELECT * FROM events WHERE score = 300;");
            assertTrue(explainIdx.usedIndex());
            assertTrue(explainIdx.plan().format().contains("IndexScan"));

            QueryResult profiled = engine.executeSingle("PROFILE SELECT * FROM events WHERE score BETWEEN 30 AND 60;");
            assertTrue(profiled.usedIndex());
            assertEquals("YES", profiled.rows().get(4)[1]);
            assertEquals(11L, profiled.rows().get(1)[1]); // scores 30..60 step 3 -> 11 rows

            // Drop secondary index
            engine.execute("DROP INDEX idx_score ON events;");
            assertEquals(1, engine.executeSingle("SHOW INDEXES FROM events;").rows().size());
        } finally {
            engine.shutdown();
        }
    }
}
