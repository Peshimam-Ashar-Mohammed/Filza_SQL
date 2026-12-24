package com.filza.engine;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Smoke tests verifying the DatabaseEngine lifecycle and JUnit 5 test wiring.
 */
class DatabaseEngineTest {

    @Test
    void startsStoppedAndTransitionsCleanly() {
        DatabaseEngine engine = new DatabaseEngine();
        assertFalse(engine.isRunning(), "Engine should start in stopped state");

        engine.start();
        assertTrue(engine.isRunning(), "Engine should be running after start()");

        // Calling start() again should be safe and keep the engine running.
        engine.start();
        assertTrue(engine.isRunning(), "Repeated start() should remain running");

        engine.shutdown();
        assertFalse(engine.isRunning(), "Engine should stop after shutdown()");

        // Calling shutdown() again should be safe and keep the engine stopped.
        engine.shutdown();
        assertFalse(engine.isRunning(), "Repeated shutdown() should remain stopped");
    }
}
