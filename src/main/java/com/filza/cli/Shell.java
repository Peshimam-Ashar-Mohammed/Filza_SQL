package com.filza.cli;

import com.filza.engine.DatabaseEngine;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;

/**
 * Interactive FilzaDB shell supporting both built-in shell commands and
 * multi-line semicolon-terminated FSQL statements.
 */
public class Shell {

    // Preserved public constants for backwards compatibility
    public static final String PURPLE = ConsoleColors.PURPLE;
    public static final String LAVENDER = ConsoleColors.LAVENDER;
    public static final String RED = ConsoleColors.RED;
    public static final String WHITE = ConsoleColors.WHITE;
    public static final String DIM = ConsoleColors.DIM;
    public static final String RESET = ConsoleColors.RESET;
    public static final String BOLD = ConsoleColors.BOLD;

    private final DatabaseEngine engine;
    private final CommandProcessor processor;

    public Shell(DatabaseEngine engine) {
        this.engine = engine;
        this.processor = new CommandProcessor(engine);
    }

    public void run() {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        printBanner();

        StringBuilder buffer = new StringBuilder();

        while (engine.isRunning()) {
            System.out.print(buildPrompt(buffer.length() > 0));
            System.out.flush();

            try {
                String line = reader.readLine();
                if (line == null) {
                    // EOF reached (Ctrl+Z then Enter on Windows, or Ctrl+D on Linux/macOS)
                    System.out.println("\n" + LAVENDER + "Exiting FilzaDB shell (EOF)..." + RESET);
                    break;
                }

                String trimmed = line.trim();

                // Always allow immediate EXIT/QUIT or CANCEL even while inside a multi-line buffer
                if (buffer.length() > 0) {
                    if (trimmed.equalsIgnoreCase("EXIT") || trimmed.equalsIgnoreCase("QUIT")) {
                        System.out.println("\n" + LAVENDER + "Exiting FilzaDB shell..." + RESET);
                        break;
                    }
                    if (trimmed.isEmpty() || trimmed.equalsIgnoreCase("CANCEL") || trimmed.equalsIgnoreCase("\\c")) {
                        buffer.setLength(0);
                        System.out.println(DIM + "Statement cancelled." + RESET);
                        continue;
                    }
                }

                // Allow immediate built-in commands when the statement buffer is empty
                if (buffer.length() == 0 && processor.isBuiltInCommand(trimmed)) {
                    if (!processor.process(trimmed)) {
                        break;
                    }
                    continue;
                }

                if (buffer.length() == 0 && trimmed.isEmpty()) {
                    continue;
                }

                // Only enter multi-line '...>' buffering when the statement actually looks incomplete
                if (buffer.length() == 0 && !processor.hasStatementTerminator(trimmed) && !processor.shouldContinueMultiline(trimmed)) {
                    if (!processor.process(trimmed)) {
                        break;
                    }
                    continue;
                }

                if (buffer.length() > 0) {
                    buffer.append('\n');
                }
                buffer.append(line);

                if (processor.hasStatementTerminator(buffer.toString())) {
                    String sql = buffer.toString();
                    buffer.setLength(0);
                    if (!processor.process(sql)) {
                        break;
                    }
                }
            } catch (IOException e) {
                System.out.println(RED + "Input error: " + e.getMessage() + RESET);
                break;
            }
        }
    }

    private String buildPrompt(boolean continuation) {
        if (continuation) {
            return DIM + "  ...> " + RESET;
        }
        String db = engine.getCurrentDatabaseName();
        String tx = engine.hasActiveTransaction() ? " [TX]" : "";
        if (db != null) {
            return LAVENDER + BOLD + db + tx + "> " + RESET;
        }
        return PURPLE + BOLD + "filza" + tx + "> " + RESET;
    }

    private void printBanner() {
        System.out.print("\033[2J\033[H");
        printAsciiLogo();
        System.out.println(LAVENDER + BOLD + "       FILZA DATABASE ENGINE" + RESET);
        System.out.println(DIM + "       FSQL RUNTIME v0.1.0" + RESET);
        System.out.println();
        System.out.println(LAVENDER + "[ OK ] " + RESET + "Catalog & storage engine ready");
        System.out.println(LAVENDER + "[ OK ] " + RESET + "Native FSQL & SQL-compatible parser loaded");
        System.out.println(LAVENDER + "[ OK ] " + RESET + "B+ tree indexing & WAL recovery active");
        System.out.println(LAVENDER + "[ OK ] " + RESET + "Interactive shell started");
        System.out.println();
        System.out.println(WHITE + BOLD + "Welcome to FilzaDB v0.1.0" + RESET);
        System.out.println(DIM + "Type GUIDE for a quick tour, HELP for commands, or EXIT / Ctrl+C / Ctrl+Z+Enter to quit." + RESET);
        System.out.println();
    }

    static void printAsciiLogo() {
        System.out.println(PURPLE + BOLD);
        System.out.println(" _____ _ _                ____  ____  ");
        System.out.println("|  ___(_) |              |  _ \\| __ ) ");
        System.out.println("| |_   _| |_____  ______ | | | |  _ \\ ");
        System.out.println("|  _| | | / __\\ \\/ / ____|| |_| | |_) |");
        System.out.println("|_|   |_|_\\___|\\__/|_____|____/|____/ ");
        System.out.println(RESET);
    }
}
