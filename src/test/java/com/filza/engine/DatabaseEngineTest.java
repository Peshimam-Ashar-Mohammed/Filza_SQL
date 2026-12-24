package com.filza.engine;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Smoke tests verifying the DatabaseEngine lifecycle using an isolated temp directory.
 */
class DatabaseEngineTest {

    @TempDir
    Path tempDir;

    @Test
    void startsStoppedAndTransitionsCleanly() {
        DatabaseEngine engine = new DatabaseEngine(new EngineConfig(tempDir));
        assertFalse(engine.isRunning(), "Engine should start in stopped state");

        engine.start();
        assertTrue(engine.isRunning(), "Engine should be running after start()");

        engine.start();
        assertTrue(engine.isRunning(), "Repeated start() should remain running");

        engine.shutdown();
        assertFalse(engine.isRunning(), "Engine should stop after shutdown()");

        engine.shutdown();
        assertFalse(engine.isRunning(), "Repeated shutdown() should remain stopped");
    }
}
