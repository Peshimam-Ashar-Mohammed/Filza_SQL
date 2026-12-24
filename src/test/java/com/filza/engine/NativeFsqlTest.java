package com.filza.engine;

import com.filza.cli.CommandProcessor;
import com.filza.execution.QueryResult;
import com.filza.semantic.SemanticException;
import com.filza.sql.ast.Statement;
import com.filza.sql.parser.ParseException;
import com.filza.sql.parser.Parser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NativeFsqlTest {

    @TempDir
    Path tempDir;

    @Test
    void nativeFsqlAndSqlProduceIdenticalAstStructures() {
        assertEquals(Parser.parse("CREATE DATABASE music;"), Parser.parse("MAKE DATABASE music;"));
        assertEquals(Parser.parse("USE music;"), Parser.parse("OPEN DATABASE music;"));
        assertEquals(Parser.parse("USE music;"), Parser.parse("OPEN music;"));
        assertEquals(Parser.parse("DROP DATABASE music;"), Parser.parse("REMOVE DATABASE music;"));
        assertEquals(Parser.parse("CREATE TABLE tracks (id INT PRIMARY KEY, title TEXT NOT NULL);"),
                Parser.parse("MAKE TABLE tracks (id INT PRIMARY KEY, title TEXT NOT NULL);"));
        assertEquals(Parser.parse("DESCRIBE tracks;"), Parser.parse("INSPECT tracks;"));
        assertEquals(Parser.parse("DROP TABLE tracks;"), Parser.parse("REMOVE TABLE tracks;"));
        assertEquals(Parser.parse("INSERT INTO tracks (id, title) VALUES (1, 'O''Brien');"),
                Parser.parse("ADD TO tracks (id, title) VALUES (1, 'O''Brien');"));
        assertEquals(Parser.parse("SELECT * FROM tracks;"), Parser.parse("FIND ALL IN tracks;"));
        assertEquals(Parser.parse("SELECT DISTINCT artist FROM tracks WHERE id = 1 ORDER BY artist ASC LIMIT 5;"),
                Parser.parse("FIND DISTINCT artist IN tracks WHERE id = 1 SORT BY artist ASC LIMIT 5;"));
        assertEquals(Parser.parse("UPDATE tracks SET artist = 'Marshall' WHERE id = 1;"),
                Parser.parse("CHANGE tracks SET artist = 'Marshall' WHERE id = 1;"));
        assertEquals(Parser.parse("DELETE FROM tracks WHERE id = 1;"),
                Parser.parse("REMOVE FROM tracks WHERE id = 1;"));
        assertEquals(Parser.parse("COUNT ROWS IN tracks;"), Parser.parse("COUNT tracks;"));
        assertEquals(Parser.parse("PREVIEW DELETE FROM tracks WHERE id = 1;"),
                Parser.parse("PREVIEW REMOVE FROM tracks WHERE id = 1;"));
        assertEquals(Parser.parse("PREVIEW UPDATE tracks SET artist = 'X' WHERE id = 1;"),
                Parser.parse("PREVIEW CHANGE tracks SET artist = 'X' WHERE id = 1;"));
        assertEquals(Parser.parse("EXPLAIN SELECT * FROM tracks WHERE id = 1;"),
                Parser.parse("EXPLAIN FIND ALL IN tracks WHERE id = 1;"));
        assertEquals(Parser.parse("PROFILE SELECT * FROM tracks WHERE artist = 'Eminem';"),
                Parser.parse("PROFILE FIND ALL IN tracks WHERE artist = 'Eminem';"));
        assertEquals(Parser.parse("ANALYZE TABLE tracks;"), Parser.parse("ANALYZE tracks;"));

        List<Statement> close = Parser.parse("CLOSE DATABASE;");
        assertEquals(new Statement.CloseDatabase(), close.get(0));
    }

    @Test
    void fullNativeMusicLibraryWorkflowPersistsAndInteroperatesWithSql() {
        DatabaseEngine engine = new DatabaseEngine(new EngineConfig(tempDir));
        engine.start();
        try {
            engine.execute("""
                    make database music;
                    open database music;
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
                    """);

            assertEquals("music", engine.getCurrentDatabaseName());

            QueryResult all = engine.executeSingle("FIND ALL IN tracks SORT BY id ASC;");
            assertEquals(3, all.rows().size());

            QueryResult filtered = engine.executeSingle("FIND title, duration IN tracks WHERE duration > 300 SORT BY duration ASC;");
            assertEquals(2, filtered.rows().size());
            assertEquals("Lose Yourself", filtered.rows().get(0)[0]);
            assertEquals("Stan", filtered.rows().get(1)[0]);

            QueryResult count = engine.executeSingle("COUNT tracks;");
            assertEquals(3L, count.rows().get(0)[1]);

            engine.execute("CHANGE tracks SET artist = 'Marshall Mathers' WHERE id = 1;");
            assertEquals("Marshall Mathers",
                    engine.executeSingle("FIND artist IN tracks WHERE id = 1;").rows().get(0)[0]);

            // Change back to Eminem
            engine.execute("CHANGE tracks SET artist = 'Eminem' WHERE id = 1;");

            // PREVIEW REMOVE does not mutate data
            QueryResult preview = engine.executeSingle("PREVIEW REMOVE FROM tracks WHERE id = 3;");
            assertEquals(1, preview.rows().size());
            assertEquals(3L, engine.executeSingle("COUNT tracks;").rows().get(0)[1]);

            // REMOVE then UNDO LAST restores row 3
            engine.execute("REMOVE FROM tracks WHERE id = 3;");
            assertEquals(2L, engine.executeSingle("COUNT tracks;").rows().get(0)[1]);

            assertTrue(engine.executeSingle("SHOW HISTORY;").rows().size() >= 3);
            engine.execute("UNDO LAST;");
            assertEquals(3L, engine.executeSingle("COUNT tracks;").rows().get(0)[1]);

            // Native diagnostics & inspect work
            assertEquals(4, engine.executeSingle("INSPECT tracks;").rows().size());
            assertTrue(engine.executeSingle("EXPLAIN FIND ALL IN tracks WHERE id = 1;").usedIndex());
            QueryResult profile = engine.executeSingle("PROFILE FIND ALL IN tracks WHERE artist = 'Eminem';");
            assertEquals(3L, profile.rows().get(1)[1]); // Rows Returned / Affected metric
            assertEquals(4, engine.executeSingle("ANALYZE tracks;").rows().size());

            // CLOSE DATABASE clears current selection cleanly
            engine.execute("CLOSE DATABASE;");
            assertNull(engine.getCurrentDatabaseName());
            engine.execute("OPEN DATABASE music;");
            assertEquals("music", engine.getCurrentDatabaseName());
        } finally {
            engine.shutdown();
        }

        // Restart and verify persistence + SQL compatibility on same database
        DatabaseEngine restarted = new DatabaseEngine(new EngineConfig(tempDir));
        restarted.start();
        try {
            assertEquals("music", restarted.getCurrentDatabaseName());
            assertEquals(3L, restarted.executeSingle("SELECT COUNT(*) FROM tracks;").rows().get(0)[0]);
            restarted.execute("INSERT INTO tracks (id, title, artist, duration) VALUES (4, 'Venom', 'Eminem', 269);");
            assertEquals(4L, restarted.executeSingle("COUNT tracks;").rows().get(0)[1]);
            assertEquals("Venom", restarted.executeSingle("FIND title IN tracks WHERE id = 4;").rows().get(0)[0]);
        } finally {
            restarted.shutdown();
        }
    }

    @Test
    void providesFriendlySuggestionsAndSafetyGuards() {
        ParseException typo = assertThrows(ParseException.class, () -> Parser.parse("FND ALL IN tracks;"));
        assertTrue(typo.getMessage().contains("Did you mean 'FIND'?"), typo.getMessage());

        ParseException ambiguousRemove = assertThrows(ParseException.class, () -> Parser.parse("REMOVE tracks;"));
        assertTrue(ambiguousRemove.getMessage().contains("Ambiguous REMOVE"), ambiguousRemove.getMessage());
        assertTrue(ambiguousRemove.getMessage().contains("REMOVE TABLE tracks;"));
        assertTrue(ambiguousRemove.getMessage().contains("REMOVE FROM tracks WHERE"));

        ParseException wrongSource = assertThrows(ParseException.class, () -> Parser.parse("FIND ALL FROM tracks;"));
        assertTrue(wrongSource.getMessage().contains("IN <table>"));

        DatabaseEngine engine = new DatabaseEngine(new EngineConfig(tempDir));
        engine.start();
        try {
            engine.execute("MAKE DATABASE filza; MAKE DATABASE testdb; OPEN DATABASE filza; MAKE TABLE users (id INT PRIMARY KEY);");

            SemanticException missingDb = assertThrows(SemanticException.class, () -> engine.execute("OPEN DATABASE musc;"));
            assertTrue(missingDb.getMessage().contains("Available databases:"));
            assertTrue(missingDb.getMessage().contains("filza"));
            assertTrue(missingDb.getMessage().contains("testdb"));

            SemanticException missingTable = assertThrows(SemanticException.class, () -> engine.execute("FIND ALL IN usrs;"));
            assertTrue(missingTable.getMessage().contains("Did you mean 'users'?"));
            assertTrue(missingTable.getMessage().contains("Available tables:"));

            SemanticException missingWhere = assertThrows(SemanticException.class, () -> engine.execute("REMOVE FROM users;"));
            assertTrue(missingWhere.getMessage().contains("Missing WHERE condition"));
            assertTrue(missingWhere.getMessage().contains("PREVIEW REMOVE FROM users;"));

            // PREVIEW without WHERE is still allowed for safe inspection!
            assertEquals(0, engine.executeSingle("PREVIEW REMOVE FROM users;").rows().size());

            // Explicit WHERE 1 = 1 is allowed when intended
            engine.execute("ADD TO users VALUES (1);");
            engine.execute("REMOVE FROM users WHERE 1 = 1;");
            assertEquals(0L, engine.executeSingle("COUNT users;").rows().get(0)[1]);
        } finally {
            engine.shutdown();
        }
    }

    @Test
    void cliSupportsGuideExamplesAndTopicHelp() {
        DatabaseEngine engine = new DatabaseEngine(new EngineConfig(tempDir));
        engine.start();
        try {
            CommandProcessor processor = new CommandProcessor(engine);
            assertTrue(processor.isBuiltInCommand("GUIDE"));
            assertTrue(processor.isBuiltInCommand("EXAMPLES"));
            assertTrue(processor.isBuiltInCommand("HELP DATABASE;"));
            assertFalse(processor.isBuiltInCommand("FIND ALL IN tracks;"));

            assertTrue(processor.process("GUIDE"));
            assertTrue(processor.process("EXAMPLES"));
            assertTrue(processor.process("HELP"));
            assertTrue(processor.process("HELP DATABASE;"));
            assertTrue(processor.process("HELP TABLE;"));
            assertTrue(processor.process("HELP FIND;"));
            assertTrue(processor.process("HELP SAFETY;"));
            assertTrue(processor.process("HELP TRANSACTIONS;"));
            assertTrue(processor.process("HELP INDEXES;"));
            assertTrue(processor.process("HELP UNKNOWN"));
        } finally {
            engine.shutdown();
        }
    }
}
