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
            "HELP", "SYNTAX", "SYNTAXES", "VERSION", "STATUS", "ABOUT", "CLEAR", "BANNER", "TIME", "SYSINFO", "EXIT", "QUIT"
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
        if (BUILT_IN_COMMANDS.contains(normalized)) {
            return true;
        }
        return normalized.startsWith("SYNTAX ") || normalized.startsWith("SYNTAXES ");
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
        if (command.equals("SYNTAX") || command.equals("SYNTAXES")) {
            showSyntaxes(null);
            return true;
        }
        if (command.startsWith("SYNTAX ")) {
            showSyntaxes(command.substring("SYNTAX ".length()).trim());
            return true;
        }
        if (command.startsWith("SYNTAXES ")) {
            showSyntaxes(command.substring("SYNTAXES ".length()).trim());
            return true;
        }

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
        System.out.println(LAVENDER + "SYNTAXES   " + WHITE + "Show detailed FSQL syntax guide (optional: SYNTAXES <topic>)");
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

    private void showSyntaxes(String topic) {
        String filter = (topic == null || topic.isBlank() || topic.equals("ALL")) ? null : topic.toUpperCase(Locale.ROOT);
        System.out.println();
        System.out.println(PURPLE + BOLD + "================ FSQL SYNTAX REFERENCE ================" + RESET);
        if (filter == null) {
            System.out.println(DIM + "Tip: Filter by topic with SYNTAXES <topic>" + RESET);
            System.out.println(DIM + "Topics: DB, TABLE, TYPES, INDEX, INSERT, SELECT, JOIN, UPDATE, DELETE, TX, SAFETY, DIAG, TIPS" + RESET);
        }

        boolean matched = false;

        if (matchesTopic(filter, "DB", "DATABASE", "DATABASES", "CREATE")) {
            matched = true;
            printSyntaxSection("1. DATABASES",
                    """
                    CREATE DATABASE <db_name>;
                    USE <db_name>;
                    SHOW DATABASES;
                    DROP DATABASE <db_name>;
                    """,
                    """
                    CREATE DATABASE filza;
                    USE filza;
                    SHOW DATABASES;
                    DROP DATABASE old_db;
                    """);
        }

        if (matchesTopic(filter, "TABLE", "TABLES", "CREATE", "DESCRIBE")) {
            matched = true;
            printSyntaxSection("2. TABLES & CONSTRAINTS",
                    """
                    CREATE TABLE <table_name> (
                        <col> <type> [PRIMARY KEY] [UNIQUE] [NOT NULL] [NULL] [DEFAULT <literal>],
                        ...
                    );
                    DESCRIBE <table_name>;
                    SHOW TABLES;
                    SHOW TABLE STATUS;
                    COUNT ROWS IN <table_name>;
                    DROP TABLE <table_name>;
                    """,
                    """
                    CREATE TABLE users (
                        id INT PRIMARY KEY,
                        name TEXT NOT NULL,
                        email TEXT UNIQUE,
                        age INT DEFAULT 18,
                        score DECIMAL,
                        active BOOLEAN DEFAULT TRUE
                    );
                    DESCRIBE users;
                    SHOW TABLE STATUS;
                    COUNT ROWS IN users;
                    """);
        }

        if (matchesTopic(filter, "TYPES", "TYPE", "DATATYPES")) {
            matched = true;
            printSyntaxSection("3. DATA TYPES",
                    """
                    INT      (alias: INTEGER)       -- 32-bit signed integer
                    BIGINT   (alias: LONG)          -- 64-bit signed integer
                    DECIMAL  (aliases: FLOAT, DOUBLE) -- 64-bit floating-point number
                    TEXT     (aliases: VARCHAR, STRING) -- UTF-8 string literal '...'
                    BOOLEAN  (alias: BOOL)          -- TRUE or FALSE
                    NULL                            -- Missing / empty value
                    """,
                    """
                    (42, 9999999999, 98.75, 'O''Brien', TRUE, NULL)
                    """);
        }

        if (matchesTopic(filter, "INDEX", "INDEXES", "CREATE")) {
            matched = true;
            printSyntaxSection("4. B+ TREE INDEXES",
                    """
                    CREATE [UNIQUE] INDEX <index_name> ON <table_name> (<column_name>);
                    SHOW INDEXES FROM <table_name>;
                    DROP INDEX <index_name> [ON <table_name>];
                    (Note: PRIMARY KEY and UNIQUE columns are auto-indexed.)
                    """,
                    """
                    CREATE INDEX idx_age ON users (age);
                    CREATE UNIQUE INDEX idx_email ON users (email);
                    SHOW INDEXES FROM users;
                    DROP INDEX idx_age ON users;
                    """);
        }

        if (matchesTopic(filter, "INSERT", "VALUES")) {
            matched = true;
            printSyntaxSection("5. INSERT DATA",
                    """
                    INSERT INTO <table_name> VALUES (<expr>, ...), (<expr>, ...);
                    INSERT INTO <table_name> (<col1>, <col2>, ...) VALUES (<expr>, ...);
                    """,
                    """
                    INSERT INTO users VALUES
                        (1, 'Ashar', 'ashar@filza.dev', 19, 95.5, TRUE),
                        (2, 'Alex', 'alex@filza.dev', 22, 88.0, TRUE);
                    INSERT INTO users (id, name, email) VALUES (3, 'Liam', 'liam@filza.dev');
                    """);
        }

        if (matchesTopic(filter, "SELECT", "QUERY", "WHERE", "GROUP", "ORDER", "LIMIT")) {
            matched = true;
            printSyntaxSection("6. SELECT, FILTERING, AGGREGATES & SORTING",
                    """
                    SELECT [DISTINCT] <* | t.* | expr [AS alias], ...>
                    FROM <table_name> [alias]
                    [WHERE <condition>]
                    [GROUP BY <expr>, ...]
                    [HAVING <condition>]
                    [ORDER BY <expr> [ASC | DESC], ...]
                    [LIMIT <n>] [OFFSET <n>];

                    Operators : =  !=  <>  <  <=  >  >=  +  -  *  /  %  AND  OR  NOT
                    Predicates: IS [NOT] NULL | [NOT] LIKE '%pat_' | [NOT] BETWEEN a AND b | [NOT] IN (v1, v2)
                    Aggregates: COUNT(*) | COUNT(col) | SUM(col) | AVG(col) | MIN(col) | MAX(col)
                    Functions : UPPER(x) | LOWER(x) | LENGTH(x) | ABS(x)
                    """,
                    """
                    SELECT DISTINCT name, UPPER(name) AS upper_name
                    FROM users
                    WHERE age BETWEEN 18 AND 25 AND name LIKE 'A%'
                    ORDER BY age DESC
                    LIMIT 10 OFFSET 0;

                    SELECT age, COUNT(*) AS cnt, AVG(score) AS avg_score
                    FROM users
                    GROUP BY age
                    HAVING COUNT(*) > 1;
                    """);
        }

        if (matchesTopic(filter, "JOIN", "JOINS", "SELECT")) {
            matched = true;
            printSyntaxSection("7. JOINS",
                    """
                    SELECT <columns>
                    FROM <left_table> [alias]
                    {INNER | LEFT | RIGHT} JOIN <right_table> [alias] ON <join_condition>
                    [WHERE <condition>] [ORDER BY ...];
                    """,
                    """
                    SELECT u.name, o.amount
                    FROM users u
                    INNER JOIN orders o ON u.id = o.user_id;

                    SELECT u.name, o.order_id
                    FROM users u
                    LEFT JOIN orders o ON u.id = o.user_id;
                    """);
        }

        if (matchesTopic(filter, "UPDATE", "SET")) {
            matched = true;
            printSyntaxSection("8. UPDATE DATA",
                    """
                    UPDATE <table_name>
                    SET <col1> = <expr1>, <col2> = <expr2>, ...
                    [WHERE <condition>];
                    """,
                    """
                    UPDATE users SET age = 20 WHERE id = 1;
                    UPDATE users SET age = age + 1, active = FALSE WHERE age < 18;
                    """);
        }

        if (matchesTopic(filter, "DELETE", "REMOVE")) {
            matched = true;
            printSyntaxSection("9. DELETE DATA",
                    """
                    DELETE FROM <table_name> [WHERE <condition>];
                    (Tip: Run PREVIEW DELETE first to inspect affected rows safely!)
                    """,
                    """
                    PREVIEW DELETE FROM users WHERE age < 18;
                    DELETE FROM users WHERE age < 18;
                    """);
        }

        if (matchesTopic(filter, "TX", "TRANSACTION", "TRANSACTIONS", "BEGIN", "COMMIT", "ROLLBACK")) {
            matched = true;
            printSyntaxSection("10. TRANSACTIONS (WAL, READ COMMITTED)",
                    """
                    BEGIN [TRANSACTION];
                    ... DML statements ...
                    COMMIT;      -- Durably flush changes to disk
                    ROLLBACK;    -- Revert all changes in the active transaction
                    """,
                    """
                    BEGIN TRANSACTION;
                    UPDATE users SET age = 99 WHERE id = 1;
                    DELETE FROM users WHERE id = 2;
                    ROLLBACK;
                    """);
        }

        if (matchesTopic(filter, "SAFETY", "PREVIEW", "HISTORY", "UNDO")) {
            matched = true;
            printSyntaxSection("11. SAFETY, HISTORY & UNDO",
                    """
                    PREVIEW DELETE FROM <table_name> [WHERE <condition>];
                    PREVIEW UPDATE <table_name> SET <col> = <expr> [WHERE <condition>];
                    SHOW HISTORY;
                    UNDO LAST;
                    UNDO <operation_id>;
                    """,
                    """
                    PREVIEW DELETE FROM users WHERE age < 18;
                    SHOW HISTORY;
                    UNDO LAST;
                    UNDO 4;
                    """);
        }

        if (matchesTopic(filter, "DIAG", "DIAGNOSTIC", "DIAGNOSTICS", "EXPLAIN", "PROFILE", "ANALYZE")) {
            matched = true;
            printSyntaxSection("12. DIAGNOSTICS & QUERY OPTIMIZER",
                    """
                    EXPLAIN SELECT ...;     -- Show SeqScan / IndexScan plan & cost estimates
                    PROFILE SELECT ...;     -- Run query and report real ms, rows scanned & pages read
                    ANALYZE TABLE <table>;  -- Recompute & persist row and distinct-value stats
                    SHOW INDEXES FROM <table>;
                    SHOW TABLE STATUS;
                    """,
                    """
                    ANALYZE TABLE users;
                    EXPLAIN SELECT * FROM users WHERE id = 1;
                    PROFILE SELECT * FROM users WHERE age BETWEEN 18 AND 30;
                    """);
        }

        if (matchesTopic(filter, "TIPS", "RULES", "COMMENTS", "SHELL")) {
            matched = true;
            printSyntaxSection("13. LEXICAL & SHELL TIPS",
                    """
                    * Keywords are case-insensitive (select = SELECT).
                    * Identifiers & strings preserve original casing.
                    * End FSQL statements with ';' (multi-line input supported).
                    * Single quotes escape by doubling: 'O''Brien'.
                    * Comments: -- single line   or   /* multi-line */.
                    * Run multiple statements on one line separated by ';'.
                    * Built-ins (HELP, SYNTAXES, STATUS, VERSION, SYSINFO, CLEAR, BANNER, TIME, EXIT)
                      do not require a trailing ';'.
                    """,
                    """
                    -- Create & inspect in one go
                    CREATE DATABASE app; USE app; SHOW TABLES;
                    """);
        }

        if (!matched) {
            System.out.println(RED + "Unknown syntax topic: " + filter + RESET);
            System.out.println(DIM + "Available topics: DB, TABLE, TYPES, INDEX, INSERT, SELECT, JOIN, UPDATE, DELETE, TX, SAFETY, DIAG, TIPS" + RESET);
        }

        System.out.println(PURPLE + BOLD + "=======================================================" + RESET);
        System.out.println();
    }

    private boolean matchesTopic(String filter, String... aliases) {
        if (filter == null) {
            return true;
        }
        for (String alias : aliases) {
            if (alias.equals(filter)) {
                return true;
            }
        }
        return false;
    }

    private void printSyntaxSection(String title, String syntaxBlock, String examplesBlock) {
        System.out.println();
        System.out.println(PURPLE + BOLD + "[ " + title + " ]" + RESET);
        for (String line : syntaxBlock.stripTrailing().split("\n")) {
            System.out.println("  " + WHITE + line + RESET);
        }
        System.out.println(LAVENDER + "  Example:" + RESET);
        for (String line : examplesBlock.stripTrailing().split("\n")) {
            System.out.println("    " + DIM + line + RESET);
        }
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
