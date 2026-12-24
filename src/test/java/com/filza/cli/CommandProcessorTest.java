package com.filza.cli;

import com.filza.engine.DatabaseEngine;
import com.filza.engine.EngineConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandProcessorTest {

    @TempDir
    Path tempDir;

    @Test
    void handlesBuiltInCommandsAndFsqlStatements() {
        DatabaseEngine engine = new DatabaseEngine(new EngineConfig(tempDir));
        engine.start();
        try {
            CommandProcessor processor = new CommandProcessor(engine);
            assertTrue(processor.isBuiltInCommand("HELP"));
            assertTrue(processor.isBuiltInCommand("DATE"));
            assertTrue(processor.isBuiltInCommand("TIME"));
            assertTrue(processor.isBuiltInCommand("SYNTAXES"));
            assertTrue(processor.isBuiltInCommand("syntax select"));
            assertTrue(processor.isBuiltInCommand("status;"));
            assertFalse(processor.isBuiltInCommand("SELECT * FROM users;"));
            assertFalse(processor.isBuiltInCommand("srfbc"));

            assertTrue(processor.startsFsqlStatement("MAKE TABLE tracks ("));
            assertTrue(processor.startsFsqlStatement("FIND ALL IN tracks"));
            assertTrue(processor.startsFsqlStatement("-- comment"));
            assertFalse(processor.startsFsqlStatement("srfbc"));
            assertFalse(processor.startsFsqlStatement("fnd"));

            // Only truly incomplete statements should enter multi-line '...>' buffering
            assertTrue(processor.shouldContinueMultiline("MAKE TABLE tracks ("));
            assertTrue(processor.shouldContinueMultiline("ADD TO tracks VALUES"));
            assertTrue(processor.shouldContinueMultiline("/* multi-line comment"));
            assertFalse(processor.shouldContinueMultiline("show"));
            assertFalse(processor.shouldContinueMultiline("srfbc"));
            assertFalse(processor.shouldContinueMultiline("FIND ALL IN tracks"));

            assertTrue(processor.process("HELP"));
            assertTrue(processor.process("SYNTAXES"));
            assertTrue(processor.process("SYNTAXES TABLE"));
            assertTrue(processor.process("SYNTAX UNKNOWN_TOPIC"));
            assertTrue(processor.process("STATUS"));
            assertTrue(processor.process("VERSION"));
            assertTrue(processor.process("ABOUT"));
            assertTrue(processor.process("TIME"));
            assertTrue(processor.process("DATE"));
            assertTrue(processor.process("SYSINFO"));
            assertTrue(processor.process("CREATE DATABASE cli_db;"));
            assertTrue(processor.process("USE cli_db;"));
            assertTrue(processor.process("CREATE TABLE t (id INT PRIMARY KEY, name TEXT);"));
            assertTrue(processor.process("INSERT INTO t VALUES (1, 'Filza');"));
            assertTrue(processor.process("SELECT * FROM t;"));
            assertFalse(processor.process("EXIT"));
        } finally {
            engine.shutdown();
        }
    }

    @Test
    void tableFormatterFormatsColumnsRowsAndNulls() {
        String output = TableFormatter.format(
                List.of("id", "name"),
                List.<Object[]>of(new Object[]{1, "Ashar"}, new Object[]{2, null})
        );
        assertTrue(output.contains("id"));
        assertTrue(output.contains("Ashar"));
        assertTrue(output.contains("NULL"));
        assertTrue(output.contains("+"));
    }
}
