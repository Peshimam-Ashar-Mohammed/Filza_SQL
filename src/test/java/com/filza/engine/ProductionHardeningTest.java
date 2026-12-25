package com.filza.engine;

import com.filza.catalog.Catalog;
import com.filza.catalog.CatalogException;
import com.filza.catalog.ColumnMetadata;
import com.filza.catalog.DataType;
import com.filza.catalog.TableMetadata;
import com.filza.cli.CommandProcessor;
import com.filza.cli.TableFormatter;
import com.filza.execution.ExecutionException;
import com.filza.execution.QueryResult;
import com.filza.history.HistoryManager;
import com.filza.sql.parser.ParseException;
import com.filza.sql.parser.Parser;
import com.filza.storage.IntegrityChecker;
import com.filza.storage.StorageCorruptionException;
import com.filza.storage.StorageException;
import com.filza.storage.StorageLimits;
import com.filza.storage.codec.BinaryIo;
import com.filza.storage.codec.RecordCodec;
import com.filza.storage.index.BPlusTree;
import com.filza.storage.page.SlottedPage;
import com.filza.storage.page.TableFile;
import com.filza.transaction.TransactionManager;
import com.filza.transaction.wal.WalRecord;
import com.filza.transaction.wal.WriteAheadLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductionHardeningTest {

    @TempDir
    Path tempDir;

    @Test
    void exclusiveDatabaseLockPreventsConcurrentOpenAndReleasesOnClose() {
        try (DatabaseEngine first = new DatabaseEngine(EngineConfig.embedded(tempDir))) {
            first.start();
            assertThrows(StorageException.class, () -> {
                try (DatabaseEngine second = new DatabaseEngine(EngineConfig.embedded(tempDir))) {
                    second.start();
                }
            });
        }
        // After close, reopening succeeds
        try (DatabaseEngine reopened = new DatabaseEngine(EngineConfig.embedded(tempDir))) {
            reopened.start();
            assertTrue(reopened.isRunning());
        }
    }

    @Test
    void deterministicCrashRecoveryAcrossAllPersistenceBoundaries() {
        // Setup table
        try (DatabaseEngine setup = new DatabaseEngine(EngineConfig.embedded(tempDir))) {
            setup.start();
            setup.execute("""
                    MAKE DATABASE crashdb;
                    OPEN DATABASE crashdb;
                    MAKE TABLE accounts (id INT PRIMARY KEY, balance INT);
                    ADD TO accounts VALUES (1, 100), (2, 200);
                    """);
        }

        // Crash 1: AFTER_WAL_APPEND (before data write)
        DatabaseEngine e1 = new DatabaseEngine(EngineConfig.embedded(tempDir));
        e1.start();
        e1.getTransactionManager().armCrashPoint(TransactionManager.CrashPoint.AFTER_WAL_APPEND);
        assertThrows(TransactionManager.SimulatedCrashException.class,
                () -> e1.execute("ADD TO accounts VALUES (3, 300);"));
        e1.forceCloseForCrashTest();

        try (DatabaseEngine r1 = new DatabaseEngine(EngineConfig.embedded(tempDir))) {
            r1.start();
            assertEquals(2L, r1.executeSingle("COUNT accounts;").rows().get(0)[1]);
            assertTrue(r1.checkDatabase().isHealthy());
        }

        // Crash 2: AFTER_DATA_WRITE (before COMMIT fsync) -> uncommitted row MUST be undone
        DatabaseEngine e2 = new DatabaseEngine(EngineConfig.embedded(tempDir));
        e2.start();
        e2.getTransactionManager().armCrashPoint(TransactionManager.CrashPoint.AFTER_DATA_WRITE);
        assertThrows(TransactionManager.SimulatedCrashException.class,
                () -> e2.execute("ADD TO accounts VALUES (4, 400);"));
        e2.forceCloseForCrashTest();

        try (DatabaseEngine r2 = new DatabaseEngine(EngineConfig.embedded(tempDir))) {
            r2.start();
            assertEquals(2L, r2.executeSingle("COUNT accounts;").rows().get(0)[1]);
            assertTrue(r2.executeSingle("FIND ALL IN accounts WHERE id = 4;").rows().isEmpty());
            assertTrue(r2.checkDatabase().isHealthy());
        }

        // Crash 3: BEFORE_COMMIT_SYNC -> uncommitted update MUST be reverted
        DatabaseEngine e3 = new DatabaseEngine(EngineConfig.embedded(tempDir));
        e3.start();
        e3.getTransactionManager().armCrashPoint(TransactionManager.CrashPoint.BEFORE_COMMIT_SYNC);
        assertThrows(TransactionManager.SimulatedCrashException.class,
                () -> e3.execute("CHANGE accounts SET balance = 999 WHERE id = 1;"));
        e3.forceCloseForCrashTest();

        try (DatabaseEngine r3 = new DatabaseEngine(EngineConfig.embedded(tempDir))) {
            r3.start();
            assertEquals(100, r3.executeSingle("FIND balance IN accounts WHERE id = 1;").rows().get(0)[0]);
            assertTrue(r3.checkDatabase().isHealthy());
        }

        // Crash 4: AFTER_COMMIT_SYNC -> committed row MUST survive
        DatabaseEngine e4 = new DatabaseEngine(EngineConfig.embedded(tempDir));
        e4.start();
        e4.getTransactionManager().armCrashPoint(TransactionManager.CrashPoint.AFTER_COMMIT_SYNC);
        assertThrows(TransactionManager.SimulatedCrashException.class,
                () -> e4.execute("ADD TO accounts VALUES (5, 500);"));
        e4.forceCloseForCrashTest();

        try (DatabaseEngine r4 = new DatabaseEngine(EngineConfig.embedded(tempDir))) {
            r4.start();
            assertEquals(3L, r4.executeSingle("COUNT accounts;").rows().get(0)[1]);
            assertEquals(500, r4.executeSingle("FIND balance IN accounts WHERE id = 5;").rows().get(0)[0]);
            assertTrue(r4.checkDatabase().isHealthy());
        }
    }

    @Test
    void checkDatabaseDetectsCorruptIndexReadOnlyAndReindexRestores() throws Exception {
        Path idxPath;
        try (DatabaseEngine engine = new DatabaseEngine(EngineConfig.embedded(tempDir))) {
            engine.start();
            engine.execute("""
                    MAKE DATABASE chk;
                    OPEN DATABASE chk;
                    MAKE TABLE items (id INT PRIMARY KEY, name TEXT);
                    ADD TO items VALUES (1, 'A'), (2, 'B'), (3, 'C');
                    """);
            QueryResult healthy = engine.executeSingle("CHECK DATABASE;");
            assertTrue(healthy.message().contains("PASSED"));
            idxPath = tempDir.resolve("chk").resolve("items.pk_items_id.fidx");
        }

        // Deliberately corrupt index file CRC
        byte[] originalCorrupt = Files.readAllBytes(idxPath);
        originalCorrupt[originalCorrupt.length - 1] ^= 0x5A;
        Files.write(idxPath, originalCorrupt);

        try (DatabaseEngine engine = new DatabaseEngine(EngineConfig.embedded(tempDir))) {
            engine.start();
            IntegrityChecker.IntegrityReport report = engine.checkDatabase();
            assertFalse(report.isHealthy());
            // Verify CHECK DATABASE was strictly read-only (did not alter corrupt bytes)
            byte[] afterCheck = Files.readAllBytes(idxPath);
            assertEquals(originalCorrupt[originalCorrupt.length - 1], afterCheck[afterCheck.length - 1]);

            // Explicit REINDEX safely rebuilds from table data
            engine.execute("REINDEX items;");
            assertTrue(engine.checkDatabase().isHealthy());
            assertEquals(3L, engine.executeSingle("COUNT items;").rows().get(0)[1]);
        }
    }

    @Test
    void rejectsMalformedBinaryFilesAndTrailingBytes() throws Exception {
        // 1. SlottedPage corrupt freeStart
        SlottedPage page = new SlottedPage(1);
        byte[] raw = page.toBytesWithChecksum().clone();
        ByteBuffer pb = ByteBuffer.wrap(raw);
        pb.putShort(8, (short) 999); // bad freeStart
        pb.putInt(20, 0);
        CRC32 crc = new CRC32();
        crc.update(raw);
        pb.putInt(20, (int) crc.getValue());
        assertThrows(StorageCorruptionException.class, () -> SlottedPage.fromBytes(raw, 1));

        // 2. RecordCodec trailing byte
        TableMetadata schema = new TableMetadata("t", List.of(
                new ColumnMetadata("id", DataType.INT, true, true, false, false, null)
        ));
        byte[] valid = RecordCodec.encode(schema, 1L, new Object[]{42});
        byte[] withTrailing = new byte[valid.length + 1];
        System.arraycopy(valid, 0, withTrailing, 0, valid.length);
        assertThrows(StorageCorruptionException.class, () -> RecordCodec.decode(schema, withTrailing));

        // 3. Corrupt B+ tree huge order (valid CRC)
        ByteBuffer idxPayload = ByteBuffer.allocate(1 + 1 + 4 + 4);
        idxPayload.put(DataType.INT.getCode());
        idxPayload.put((byte) 1);
        idxPayload.putInt(999_999); // invalid order
        idxPayload.putInt(0);
        byte[] idxBytes = frame("FLZI", (short) 1, idxPayload.array());
        Path badIdx = tempDir.resolve("bad.fidx");
        Files.write(badIdx, idxBytes);
        assertThrows(StorageCorruptionException.class, () -> BPlusTree.load(badIdx));

        // 4. Corrupt catalog huge dbCount (valid CRC)
        ByteBuffer catPayload = ByteBuffer.allocate(1 + 4);
        catPayload.put((byte) 0);
        catPayload.putInt(Integer.MAX_VALUE); // OOM attempt
        Path badCat = tempDir.resolve("cat").resolve("catalog.fdb");
        Files.createDirectories(badCat.getParent());
        Files.write(badCat, frame("FLZC", (short) 1, catPayload.array()));
        assertThrows(CatalogException.class, () -> new Catalog(badCat.getParent()).load());

        // 5. Corrupt history huge entryCount (valid CRC)
        ByteBuffer hisPayload = ByteBuffer.allocate(4);
        hisPayload.putInt(999_999_999);
        Path badHis = tempDir.resolve("his").resolve("history.flog");
        Files.createDirectories(badHis.getParent());
        Files.write(badHis, frame("FLZH", (short) 1, hisPayload.array()));
        assertThrows(StorageCorruptionException.class, () -> new HistoryManager(badHis.getParent()).load());

        // 6. Truncated WAL tail frame stops cleanly without losing valid record
        Path walDir = tempDir.resolve("waltest");
        try (WriteAheadLog wal = new WriteAheadLog(walDir)) {
            wal.append(1L, WalRecord.OpType.BEGIN, "db", "t", 0L, null, null, true);
        }
        byte[] walBytes = Files.readAllBytes(walDir.resolve("filza.wal"));
        byte[] truncatedTail = new byte[walBytes.length + 6];
        System.arraycopy(walBytes, 0, truncatedTail, 0, walBytes.length);
        ByteBuffer.wrap(truncatedTail, walBytes.length, 4).putInt(100); // claims 100 bytes, only 2 present
        Files.write(walDir.resolve("filza.wal"), truncatedTail);
        try (WriteAheadLog reopened = new WriteAheadLog(walDir)) {
            assertEquals(1, reopened.readAllRecords().size());
        }
    }

    @Test
    void queryEngineCorrectnessNullsOverflowJoinsAmbiguityAndLikeEscape() {
        try (DatabaseEngine engine = new DatabaseEngine(EngineConfig.embedded(tempDir))) {
            engine.start();
            engine.execute("""
                    MAKE DATABASE q;
                    OPEN DATABASE q;
                    MAKE TABLE users (id INT PRIMARY KEY, name TEXT, score INT);
                    MAKE TABLE orders (id INT PRIMARY KEY, user_id INT, amount INT);
                    ADD TO users VALUES (1, '100% Real', 10), (2, '1000 Real', NULL);
                    ADD TO orders VALUES (10, 1, 50), (11, 99, 75);
                    """);

            // 3-valued NULL semantics: NOT (score = NULL) must NOT return TRUE!
            assertEquals(0, engine.executeSingle("FIND id IN users WHERE NOT (score = NULL);").rows().size());
            assertEquals(1, engine.executeSingle("FIND id IN users WHERE score IS NULL;").rows().size());

            // LIKE escape character
            QueryResult escaped = engine.executeSingle("FIND id IN users WHERE name LIKE '100\\% Real';");
            assertEquals(1, escaped.rows().size());
            assertEquals(1, escaped.rows().get(0)[0]);

            // Checked integer overflow
            assertThrows(ExecutionException.class,
                    () -> engine.executeSingle("SELECT 9223372036854775807 + 1 FROM users;"));

            // Ambiguous unqualified column across JOIN
            ExecutionException amb = assertThrows(ExecutionException.class,
                    () -> engine.executeSingle("SELECT id FROM users u INNER JOIN orders o ON u.id = o.user_id;"));
            assertTrue(amb.getMessage().contains("Ambiguous column 'id'"));

            // Optimizer must not use users.id index for predicate o.id = 10
            QueryResult planRes = engine.executeSingle("EXPLAIN SELECT u.name, o.amount FROM users u INNER JOIN orders o ON u.id = o.user_id WHERE o.id = 10;");
            assertFalse(planRes.usedIndex());

            // RIGHT JOIN with EMPTY left table must still emit right rows with NULL left columns
            engine.execute("MAKE TABLE empty_left (id INT PRIMARY KEY, label TEXT);");
            QueryResult rj = engine.executeSingle("SELECT e.label, o.amount FROM empty_left e RIGHT JOIN orders o ON e.id = o.user_id ORDER BY o.id ASC;");
            assertEquals(2, rj.rows().size());
            assertNull(rj.rows().get(0)[0]);
            assertEquals(50, rj.rows().get(0)[1]);
            assertEquals(75, rj.rows().get(1)[1]);
        }
    }

    @Test
    void undoRefusesConflictingNewerUpdates() {
        try (DatabaseEngine engine = new DatabaseEngine(EngineConfig.embedded(tempDir))) {
            engine.start();
            engine.execute("""
                    MAKE DATABASE u;
                    OPEN DATABASE u;
                    MAKE TABLE notes (id INT PRIMARY KEY, body TEXT);
                    ADD TO notes VALUES (1, 'v1');
                    CHANGE notes SET body = 'v2' WHERE id = 1;
                    CHANGE notes SET body = 'v3' WHERE id = 1;
                    """);

            // Op #1=INSERT v1, #2=UPDATE v2, #3=UPDATE v3
            ExecutionException conflict = assertThrows(ExecutionException.class, () -> engine.execute("UNDO 2;"));
            assertTrue(conflict.getMessage().contains("modified by a newer operation"));
            assertEquals("v3", engine.executeSingle("FIND body IN notes WHERE id = 1;").rows().get(0)[0]);

            // Undo newest first, then older succeeds cleanly
            engine.execute("UNDO 3;");
            assertEquals("v2", engine.executeSingle("FIND body IN notes WHERE id = 1;").rows().get(0)[0]);
            engine.execute("UNDO 2;");
            assertEquals("v1", engine.executeSingle("FIND body IN notes WHERE id = 1;").rows().get(0)[0]);
        }
    }

    @Test
    void securityPathValidationAndQueryLimitsEnforced() {
        assertThrows(StorageException.class, () -> BinaryIo.validateSafeIdentifier("../evil", "database"));
        assertThrows(StorageException.class, () -> BinaryIo.validateSafeIdentifier("CON", "database"));
        assertThrows(StorageException.class, () -> BinaryIo.validateSafeIdentifier("bad:name", "table"));
        assertThrows(StorageException.class, () -> BinaryIo.validateSafeIdentifier("a".repeat(80), "table"));

        StorageLimits tight = new StorageLimits(
                4096, 256, 256, 10, 10, 10, 10, 10, 64, 1000, 100, 100, 128, 6, 5, 10
        );
        assertThrows(ParseException.class, () -> Parser.parse("SELECT 1 FROM t WHERE id IN (1,2,3,4,5,6);", tight));
        assertThrows(ParseException.class, () -> Parser.parse("SELECT (((((((1)))))));", tight));
        assertThrows(ParseException.class, () -> Parser.parse("SELECT '" + "x".repeat(200) + "';", tight));
    }

    @Test
    void randomizedDifferentialTestAgainstInMemoryReference() {
        Random rng = new Random(42L);
        Map<Integer, Integer> reference = new TreeMap<>();

        try (DatabaseEngine engine = new DatabaseEngine(EngineConfig.embedded(tempDir))) {
            engine.start();
            engine.execute("""
                    MAKE DATABASE diffdb;
                    OPEN DATABASE diffdb;
                    MAKE TABLE kv (k INT PRIMARY KEY, v INT);
                    MAKE INDEX idx_v ON kv (v);
                    """);

            for (int step = 0; step < 200; step++) {
                int op = rng.nextInt(4);
                int key = rng.nextInt(40);
                int val = rng.nextInt(100);
                if (op == 0 || op == 1) {
                    if (reference.containsKey(key)) {
                        engine.execute("CHANGE kv SET v = " + val + " WHERE k = " + key + ";");
                    } else {
                        engine.execute("ADD TO kv VALUES (" + key + ", " + val + ");");
                    }
                    reference.put(key, val);
                } else if (op == 2 && reference.containsKey(key)) {
                    engine.execute("REMOVE FROM kv WHERE k = " + key + ";");
                    reference.remove(key);
                } else {
                    int low = rng.nextInt(50);
                    int high = low + rng.nextInt(50);
                    QueryResult res = engine.executeSingle(
                            "FIND k, v IN kv WHERE v BETWEEN " + low + " AND " + high + " SORT BY k ASC;");
                    List<String> actual = res.rows().stream().map(r -> r[0] + "=" + r[1]).toList();
                    List<String> expected = new ArrayList<>();
                    for (Map.Entry<Integer, Integer> e : reference.entrySet()) {
                        if (e.getValue() >= low && e.getValue() <= high) {
                            expected.add(e.getKey() + "=" + e.getValue());
                        }
                    }
                    assertEquals(expected, actual, "Differential mismatch at step " + step);
                }
            }

            assertTrue(engine.checkDatabase().isHealthy());
            assertEquals((long) reference.size(), engine.executeSingle("COUNT kv;").rows().get(0)[1]);
        }
    }

    @Test
    void multilineTerminatorIgnoresSemicolonsInStringsAndFormatterHandlesLongText() {
        try (DatabaseEngine engine = new DatabaseEngine(EngineConfig.embedded(tempDir))) {
            engine.start();
            CommandProcessor cp = new CommandProcessor(engine);
            assertFalse(cp.hasStatementTerminator("ADD TO t VALUES (1, 'hello;world')"));
            assertTrue(cp.hasStatementTerminator("ADD TO t VALUES (1, 'hello;world');"));
            assertFalse(cp.hasStatementTerminator("ADD TO t VALUES (1, 'it''s;still open"));
            assertFalse(cp.hasStatementTerminator("FIND ALL IN t /* ; */"));
            assertTrue(cp.hasStatementTerminator("FIND ALL IN t; -- trailing"));

            String formatted = TableFormatter.format(
                    List.of("id", "bio"),
                    List.<Object[]>of(new Object[]{1, "line1\nline2 " + "x".repeat(80)}),
                    24
            );
            assertTrue(formatted.contains("\\n"));
            assertTrue(formatted.contains("..."));
        }
    }

    @Test
    void existingV010DataDirectoryCompatibilityCopyReadOnlyCheck() throws Exception {
        Path existingData = Path.of("data");
        if (!Files.exists(existingData.resolve("catalog.fdb"))) {
            return; // skip cleanly when run without local data directory (e.g. CI)
        }
        // Copy existing user data into tempDir so we NEVER modify the real data/ directory
        try (var stream = Files.walk(existingData)) {
            stream.forEach(src -> {
                try {
                    Path dest = tempDir.resolve(existingData.relativize(src));
                    if (Files.isDirectory(src)) {
                        Files.createDirectories(dest);
                    } else if (!src.getFileName().toString().equals(".filzadb.lock")) {
                        Files.copy(src, dest);
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
        try (DatabaseEngine engine = new DatabaseEngine(EngineConfig.embedded(tempDir))) {
            engine.start();
            IntegrityChecker.IntegrityReport report = engine.checkDatabase();
            assertTrue(report.isHealthy(), "Existing v0.1.0 data failed integrity check: " + report.issues());
        }
    }

    @Test
    void benchmarkMeasuredPerformance() {
        int rows = 1000;
        try (DatabaseEngine engine = new DatabaseEngine(EngineConfig.embedded(tempDir))) {
            engine.start();
            engine.execute("MAKE DATABASE bench; OPEN DATABASE bench; MAKE TABLE items (id INT PRIMARY KEY, grp INT, label TEXT);");

            StringBuilder batch = new StringBuilder("ADD TO items VALUES ");
            for (int i = 1; i <= rows; i++) {
                if (i > 1) batch.append(", ");
                batch.append("(").append(i).append(", ").append(i % 20).append(", 'item_").append(i).append("')");
            }
            batch.append(";");

            long t0 = System.nanoTime();
            engine.execute(batch.toString());
            double insertMs = (System.nanoTime() - t0) / 1_000_000.0;

            long t1 = System.nanoTime();
            QueryResult seqRes = engine.executeSingle("FIND id, label IN items WHERE grp = 7;");
            double seqMs = (System.nanoTime() - t1) / 1_000_000.0;

            long t2 = System.nanoTime();
            QueryResult idxRes = engine.executeSingle("FIND id, label IN items WHERE id = 500;");
            double idxMs = (System.nanoTime() - t2) / 1_000_000.0;

            long t3 = System.nanoTime();
            IntegrityChecker.IntegrityReport report = engine.checkDatabase();
            double checkMs = (System.nanoTime() - t3) / 1_000_000.0;

            assertEquals(50, seqRes.rows().size());
            assertFalse(seqRes.usedIndex());
            assertEquals(1, idxRes.rows().size());
            assertTrue(idxRes.usedIndex());
            assertTrue(report.isHealthy());

            System.out.printf("BENCHMARK(rows=%d): bulkInsert=%.2fms, seqScan=%.2fms, pkIndexLookup=%.2fms, checkDb=%.2fms%n",
                    rows, insertMs, seqMs, idxMs, checkMs);
        }
    }

    private static byte[] frame(String magic, short version, byte[] payload) {
        CRC32 crc = new CRC32();
        crc.update(payload);
        ByteBuffer buf = ByteBuffer.allocate(4 + 2 + 4 + payload.length + 4);
        buf.put(magic.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        buf.putShort(version);
        buf.putInt(payload.length);
        buf.put(payload);
        buf.putInt((int) crc.getValue());
        return buf.array();
    }
}
