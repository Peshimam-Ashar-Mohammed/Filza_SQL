
package com.filza.cli;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;

import com.filza.engine.DatabaseEngine;

public class Shell {

    private final DatabaseEngine engine;
    private final CommandProcessor processor;

    // FilzaDB color palette
    public static final String PURPLE = "\033[38;5;141m";
    public static final String LAVENDER = "\033[38;5;183m";
    public static final String RED = "\033[38;5;203m";
    public static final String WHITE = "\033[97m";
    public static final String DIM = "\033[38;5;245m";
    public static final String RESET = "\033[0m";
    public static final String BOLD = "\033[1m";

    public Shell(DatabaseEngine engine) {
        this.engine = engine;
        this.processor = new CommandProcessor(engine);
    }

    public void run() {

        BufferedReader reader = new BufferedReader(
                new InputStreamReader(System.in)
        );

        printBanner();

        while (engine.isRunning()) {

            System.out.print(PURPLE + BOLD + "FSQL> " + RESET);

            try {

                String input = reader.readLine();

                if (input == null) {
                    break;
                }

                boolean shouldContinue =
                        processor.process(input);

                if (!shouldContinue) {
                    break;
                }

            } catch (IOException e) {

                System.out.println(
                        RED + "Input error: " +
                        e.getMessage() + RESET
                );

                break;
            }
        }
    }

    private void printBanner() {

        System.out.print("\033[2J\033[H");

        System.out.println(PURPLE + BOLD);
        System.out.println(" _____ _ _                ____  ____  ");
        System.out.println("|  ___(_) |              |  _ \\| __ ) ");
        System.out.println("| |_   _| |_____  ______ | | | |  _ \\ ");
        System.out.println("|  _| | | / __\\ \\/ / ____|| |_| | |_) |");
        System.out.println("|_|   |_|_\\___|\\__/|_____|____/|____/ ");
        System.out.println(RESET);

        System.out.println(LAVENDER + BOLD +
                "       FILZA DATABASE ENGINE" + RESET);

        System.out.println(DIM +
                "       FSQL RUNTIME v0.1.0" + RESET);

        System.out.println();

        System.out.println(LAVENDER + "[ OK ] " + RESET +
                "Database engine initialized");

        System.out.println(LAVENDER + "[ OK ] " + RESET +
                "FSQL runtime loaded");

        System.out.println(LAVENDER + "[ OK ] " + RESET +
                "Command processor ready");

        System.out.println(LAVENDER + "[ OK ] " + RESET +
                "Interactive shell started");

        System.out.println();

        System.out.println(WHITE + BOLD +
                "Welcome to FilzaDB v0.1.0" + RESET);

        System.out.println(DIM +
                "Type HELP to view available commands." + RESET);

        System.out.println();
    }
}
