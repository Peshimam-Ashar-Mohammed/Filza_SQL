package com.filza.cli;

import com.filza.catalog.CatalogException;
import com.filza.engine.DatabaseEngine;
import com.filza.execution.ExecutionException;
import com.filza.execution.QueryResult;
import com.filza.semantic.SemanticException;
import com.filza.sql.lexer.LexerException;
import com.filza.sql.parser.ParseException;
import com.filza.storage.StorageException;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static com.filza.cli.ConsoleColors.BOLD;
import static com.filza.cli.ConsoleColors.DIM;
import static com.filza.cli.ConsoleColors.LAVENDER;
import static com.filza.cli.ConsoleColors.PURPLE;
import static com.filza.cli.ConsoleColors.RED;
import static com.filza.cli.ConsoleColors.RESET;
import static com.filza.cli.ConsoleColors.WHITE;

/**
 * Dispatches built-in CLI shell commands and forwards FSQL queries to {@link DatabaseEngine}.
 */
public class CommandProcessor {

    private static final Set<String> BUILT_IN_COMMANDS = Set.of(
            "HELP", "VERSION", "STATUS", "ABOUT", "CLEAR", "BANNER", "TIME", "SYSINFO", "EXIT", "QUIT"
    );

    private final DatabaseEngine engine;

    public CommandProcessor(DatabaseEngine engine) {
        this.engine = engine;
    }

    public boolean isBuiltInCommand(String input) {
        if (input == null) {
            return false;
        }
        String normalized = stripTrailingSemicolon(input.trim()).toUpperCase(Locale.ROOT);
        return BUILT_IN_COMMANDS.contains(normalized);
    }

    public boolean process(String input) {
        if (input == null) {
            return true;
        }
        String trimmed = input.trim();
        if (trimmed.isEmpty()) {
            return true;
        }

        String command = stripTrailingSemicolon(trimmed).toUpperCase(Locale.ROOT);
        switch (command) {
            case "HELP" -> showHelp();
            case "VERSION" -> showVersion();
            case "STATUS" -> showStatus();
            case "ABOUT" -> showAbout();
            case "CLEAR" -> clearScreen();
            case "BANNER" -> showBanner();
            case "TIME" -> showTime();
            case "SYSINFO" -> showSystemInfo();
            case "EXIT", "QUIT" -> {
                System.out.println("\n" + LAVENDER + "Exiting FilzaDB shell..." + RESET);
                return false;
            }
            default -> executeFsql(trimmed);
        }
        return true;
    }

    private void executeFsql(String sql) {
        try {
            List<QueryResult> results = engine.execute(sql);
            for (QueryResult result : results) {
                renderResult(result);
            }
        } catch (LexerException | ParseException | SemanticException | CatalogException
                 | ExecutionException | StorageException | IllegalStateException e) {
            System.out.println("\n" + RED + "[ERROR] " + e.getMessage() + RESET + "\n");
        }
    }

    private void renderResult(QueryResult result) {
        System.out.println();
        if (result.hasTabularData()) {
            System.out.println(TableFormatter.format(result.columns(), result.rows()));
        }
        System.out.println(LAVENDER + result.message() + RESET
                + DIM + String.format(Locale.ROOT, " (%.3f ms)", result.getExecutionMillis()) + RESET);
        System.out.println();
    }

    private String stripTrailingSemicolon(String s) {
        while (s.endsWith(";")) {
            s = s.substring(0, s.length() - 1).trim();
        }
        return s;
    }

    private void showHelp() {
        System.out.println();
        System.out.println(PURPLE + BOLD + "========== SHELL COMMANDS ==========" + RESET);
        System.out.println(LAVENDER + "HELP       " + WHITE + "Show available commands");
        System.out.println(LAVENDER + "VERSION    " + WHITE + "Show version information");
        System.out.println(LAVENDER + "STATUS     " + WHITE + "Show engine & subsystem status");
        System.out.println(LAVENDER + "ABOUT      " + WHITE + "About FilzaDB");
        System.out.println(LAVENDER + "CLEAR      " + WHITE + "Clear terminal");
        System.out.println(LAVENDER + "BANNER     " + WHITE + "Display system banner");
        System.out.println(LAVENDER + "TIME       " + WHITE + "Show current system time");
        System.out.println(LAVENDER + "SYSINFO    " + WHITE + "Show system information");
        System.out.println(LAVENDER + "EXIT       " + WHITE + "Shutdown FilzaDB");
        System.out.println();
        System.out.println(PURPLE + BOLD + "========== FSQL STATEMENTS ==========" + RESET);
        System.out.println(LAVENDER + "DDL        " + WHITE + "CREATE/DROP DATABASE, USE, CREATE/DROP TABLE, CREATE/DROP INDEX");
        System.out.println(LAVENDER + "DML        " + WHITE + "INSERT, SELECT (JOIN, WHERE, GROUP BY, HAVING, ORDER BY, LIMIT), UPDATE, DELETE");
        System.out.println(LAVENDER + "INSPECT    " + WHITE + "SHOW DATABASES, SHOW TABLES, SHOW TABLE STATUS, DESCRIBE, COUNT ROWS IN");
        System.out.println(LAVENDER + "SAFETY     " + WHITE + "BEGIN, COMMIT, ROLLBACK, PREVIEW DELETE/UPDATE, SHOW HISTORY, UNDO LAST");
        System.out.println(LAVENDER + "DIAGNOSTIC " + WHITE + "EXPLAIN, PROFILE, ANALYZE TABLE, SHOW INDEXES FROM");
        System.out.println(PURPLE + "=====================================" + RESET);
        System.out.println();
    }

    private void showVersion() {
        System.out.println();
        System.out.println(PURPLE + BOLD + "FILZADB VERSION INFORMATION" + RESET);
        System.out.println("FilzaDB        : " + LAVENDER + "v0.1.0" + RESET);
        System.out.println("FSQL Runtime   : " + LAVENDER + "v0.1.0" + RESET);
        System.out.println("Java           : " + System.getProperty("java.version"));
        System.out.println("Storage Format : " + WHITE + "FLZT v1 (4096-byte slotted pages, CRC32)" + RESET);
        System.out.println();
    }

    private void showStatus() {
        String activeDb = engine.getCurrentDatabaseName();
        System.out.println();
        System.out.println(PURPLE + BOLD + "========== ENGINE STATUS ==========" + RESET);
        System.out.println("Engine         : " + LAVENDER + (engine.isRunning() ? "RUNNING" : "STOPPED") + RESET);
        System.out.println("Query Language : " + WHITE + "FSQL" + RESET);
        System.out.println("Active DB      : " + (activeDb != null ? LAVENDER + activeDb : DIM + "None") + RESET);
        System.out.println("Storage        : " + LAVENDER + (engine.isRunning() ? "Active (slotted pages + CRC32)" : "Stopped") + RESET);
        System.out.println("Indexes        : " + LAVENDER + (engine.isRunning() ? "Active (persistent B+ trees)" : "Stopped") + RESET);
        System.out.println("Transactions   : " + LAVENDER + (engine.hasActiveTransaction() ? "ACTIVE TX (READ COMMITTED)" : "Ready (WAL + auto-commit)") + RESET);
        System.out.println("Data Directory : " + WHITE + engine.getConfig().dataDirectory().toAbsolutePath().normalize() + RESET);
        System.out.println(PURPLE + "===================================" + RESET);
        System.out.println();
    }

    private void showAbout() {
        System.out.println();
        System.out.println(PURPLE + BOLD + "ABOUT FILZADB" + RESET);
        System.out.println(WHITE + "A custom database engine built from scratch in Java 21.");
        System.out.println("Query Language: FSQL (Filza Structured Query Language)");
        System.out.println("Zero external database engines. Custom binary page storage, B+ trees, WAL & undo." + RESET);
        System.out.println();
    }

    private void clearScreen() {
        System.out.print("\033[2J\033[H");
    }

    private void showBanner() {
        System.out.println();
        Shell.printAsciiLogo();
        System.out.println(LAVENDER + "       FILZA DATABASE ENGINE" + RESET);
        System.out.println();
    }

    private void showTime() {
        ZonedDateTime now = ZonedDateTime.now();
        System.out.println();
        System.out.println(PURPLE + BOLD + "========== SYSTEM TIME ==========" + RESET);
        System.out.println("Date: " + LAVENDER + now.format(DateTimeFormatter.ofPattern("dd MMMM yyyy", Locale.ROOT)) + RESET);
        System.out.println("Time: " + LAVENDER + now.format(DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)) + RESET);
        System.out.println("Timezone: " + WHITE + now.getZone() + RESET);
        System.out.println();
    }

    private void showSystemInfo() {
        Runtime runtime = Runtime.getRuntime();
        System.out.println();
        System.out.println(PURPLE + BOLD + "========== FILZADB SYSTEM INFORMATION ==========" + RESET);

        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ APPLICATION ]" + RESET);
        System.out.println("Application Name : " + WHITE + "FilzaDB" + RESET);
        System.out.println("Version          : " + WHITE + "0.1.0" + RESET);
        System.out.println("Query Language   : " + WHITE + "FSQL" + RESET);
        System.out.println("Data Directory   : " + WHITE + engine.getConfig().dataDirectory().toAbsolutePath().normalize() + RESET);

        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ OPERATING SYSTEM ]" + RESET);
        System.out.println("OS Name          : " + LAVENDER + System.getProperty("os.name") + RESET);
        System.out.println("OS Version       : " + LAVENDER + System.getProperty("os.version") + RESET);
        System.out.println("OS Architecture  : " + LAVENDER + System.getProperty("os.arch") + RESET);
        System.out.println("Available CPUs   : " + WHITE + runtime.availableProcessors() + RESET);

        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ JAVA RUNTIME ]" + RESET);
        System.out.println("Java Version     : " + WHITE + System.getProperty("java.version") + RESET);
        System.out.println("Java Vendor      : " + WHITE + System.getProperty("java.vendor") + RESET);
        System.out.println("Java Runtime     : " + WHITE + System.getProperty("java.runtime.name") + RESET);
        System.out.println("JVM Version      : " + WHITE + System.getProperty("java.vm.version") + RESET);
        System.out.println("JVM Name         : " + WHITE + System.getProperty("java.vm.name") + RESET);

        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ MEMORY INFORMATION ]" + RESET);
        long totalMemory = runtime.totalMemory();
        long freeMemory = runtime.freeMemory();
        long maxMemory = runtime.maxMemory();
        long usedMemory = totalMemory - freeMemory;
        System.out.println("Used Memory      : " + LAVENDER + formatMemory(usedMemory) + RESET);
        System.out.println("Free Memory      : " + LAVENDER + formatMemory(freeMemory) + RESET);
        System.out.println("Total Memory     : " + LAVENDER + formatMemory(totalMemory) + RESET);
        System.out.println("Maximum Memory   : " + LAVENDER + formatMemory(maxMemory) + RESET);

        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ ENVIRONMENT ]" + RESET);
        System.out.println("User Name        : " + WHITE + System.getProperty("user.name") + RESET);
        System.out.println("User Directory   : " + WHITE + System.getProperty("user.home") + RESET);
        System.out.println("Working Directory: " + WHITE + System.getProperty("user.dir") + RESET);
        System.out.println("File Encoding    : " + WHITE + System.getProperty("file.encoding") + RESET);
        System.out.println();
        System.out.println(PURPLE + BOLD + "=================================================" + RESET);
        System.out.println();
    }

    private String formatMemory(long bytes) {
        double megabytes = bytes / (1024.0 * 1024.0);
        return String.format(Locale.ROOT, "%.2f MB", megabytes);
    }
}
