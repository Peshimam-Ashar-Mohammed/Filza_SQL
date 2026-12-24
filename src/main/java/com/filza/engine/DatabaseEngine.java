
package com.filza.engine;

public class DatabaseEngine {

    private boolean running;

    public void start() {

        if (running) {
            return;
        }

        running = true;

        System.out.println();
        System.out.println("FilzaDB Engine initialized.");
        System.out.println("Storage engine: Not yet initialized");
        System.out.println("Query language: FSQL");
        System.out.println();
    }

    public void shutdown() {

        if (!running) {
            return;
        }

        System.out.println();
        System.out.println("Shutting down FilzaDB...");

        running = false;

        System.out.println("FilzaDB stopped successfully.");
    }

    public boolean isRunning() {
        return running;
    }
}
