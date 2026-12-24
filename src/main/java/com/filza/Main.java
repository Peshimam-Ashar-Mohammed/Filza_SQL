package com.filza;

import com.filza.cli.Shell;
import com.filza.engine.DatabaseEngine;

public class Main {

    public static void main(String[] args) {

        DatabaseEngine engine = new DatabaseEngine();

        // Ensure Ctrl+C or terminal close cleanly rolls back active TX, flushes storage, and checkpoints WAL
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (engine.isRunning()) {
                engine.shutdown();
            }
        }, "filzadb-shutdown-hook"));

        engine.start();

        Shell shell = new Shell(engine);

        shell.run();

        engine.shutdown();
    }
}
