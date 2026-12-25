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
            "HELP", "GUIDE", "EXAMPLES", "SYNTAX", "SYNTAXES",
            "VERSION", "STATUS", "ABOUT", "CLEAR", "BANNER", "TIME", "DATE", "SYSINFO", "EXIT", "QUIT"
    );

    private static final Set<String> FSQL_STATEMENT_STARTERS = Set.of(
            "MAKE", "OPEN", "CLOSE", "REMOVE", "ADD", "FIND", "CHANGE", "INSPECT", "COUNT",
            "SHOW", "PREVIEW", "UNDO", "BEGIN", "COMMIT", "ROLLBACK", "EXPLAIN", "PROFILE", "ANALYZE",
            "CHECK", "REINDEX",
            "CREATE", "USE", "DROP", "INSERT", "SELECT", "UPDATE", "DELETE", "DESCRIBE", "DESC"
    );

    private static final Set<String> MULTILINE_CONTINUATION_TAILS = Set.of(
            "VALUES", "SET", "WHERE", "ON", "AND", "OR", "JOIN", "INNER", "LEFT", "RIGHT"
    );

    /**
     * Returns {@code true} if {@code text} contains a statement-terminating {@code ;}
     * outside single-quoted string literals and SQL comments.
     */
    public boolean hasStatementTerminator(String text) {
        if (text == null) {
            return false;
        }
        boolean inString = false;
        boolean inLineComment = false;
        boolean inBlockComment = false;
        int len = text.length();
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            char next = i + 1 < len ? text.charAt(i + 1) : '\0';
            if (inLineComment) {
                if (c == '\n') {
                    inLineComment = false;
                }
                continue;
            }
            if (inBlockComment) {
                if (c == '*' && next == '/') {
                    inBlockComment = false;
                    i++;
                }
                continue;
            }
            if (inString) {
                if (c == '\'') {
                    if (next == '\'') {
                        i++; // escaped single quote ''
                    } else {
                        inString = false;
                    }
                }
                continue;
            }
            if (c == '-' && next == '-') {
                inLineComment = true;
                i++;
            } else if (c == '/' && next == '*') {
                inBlockComment = true;
                i++;
            } else if (c == '\'') {
                inString = true;
            } else if (c == ';') {
                // Complete if everything after ';' is whitespace or SQL comments
                if (isOnlyWhitespaceOrComments(text, i + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isOnlyWhitespaceOrComments(String text, int start) {
        int len = text.length();
        boolean inLineComment = false;
        boolean inBlockComment = false;
        for (int i = start; i < len; i++) {
            char c = text.charAt(i);
            char next = i + 1 < len ? text.charAt(i + 1) : '\0';
            if (inLineComment) {
                if (c == '\n') inLineComment = false;
                continue;
            }
            if (inBlockComment) {
                if (c == '*' && next == '/') {
                    inBlockComment = false;
                    i++;
                }
                continue;
            }
            if (Character.isWhitespace(c)) {
                continue;
            }
            if (c == '-' && next == '-') {
                inLineComment = true;
                i++;
                continue;
            }
            if (c == '/' && next == '*') {
                inBlockComment = true;
                i++;
                continue;
            }
            return false;
        }
        return !inBlockComment;
    }

    public boolean shouldContinueMultiline(String input) {
        if (!startsFsqlStatement(input)) {
            return false;
        }
        String trimmed = input.trim();
        if (trimmed.startsWith("--")) {
            return false;
        }
        // Scan quote/comment/paren state cleanly (respecting '' escapes)
        boolean inString = false;
        boolean inLineComment = false;
        boolean inBlockComment = false;
        int parenDepth = 0;
        char lastCodeChar = '\0';
        int len = trimmed.length();
        for (int i = 0; i < len; i++) {
            char c = trimmed.charAt(i);
            char next = i + 1 < len ? trimmed.charAt(i + 1) : '\0';
            if (inLineComment) {
                if (c == '\n') inLineComment = false;
                continue;
            }
            if (inBlockComment) {
                if (c == '*' && next == '/') {
                    inBlockComment = false;
                    i++;
                }
                continue;
            }
            if (inString) {
                if (c == '\'') {
                    if (next == '\'') {
                        i++;
                    } else {
                        inString = false;
                        lastCodeChar = '\'';
                    }
                }
                continue;
            }
            if (c == '-' && next == '-') {
                inLineComment = true;
                i++;
            } else if (c == '/' && next == '*') {
                inBlockComment = true;
                i++;
            } else if (c == '\'') {
                inString = true;
            } else {
                if (c == '(') parenDepth++;
                else if (c == ')') parenDepth--;
                if (!Character.isWhitespace(c)) {
                    lastCodeChar = c;
                }
            }
        }
        if (inBlockComment || parenDepth > 0 || lastCodeChar == ',' || lastCodeChar == '(') {
            return true;
        }
        // Trailing continuation keyword (e.g. "ADD TO tracks VALUES")
        int start = trimmed.length();
        while (start > 0 && Character.isLetter(trimmed.charAt(start - 1))) {
            start--;
        }
        if (start < trimmed.length()) {
            String lastWord = trimmed.substring(start).toUpperCase(Locale.ROOT);
            if (MULTILINE_CONTINUATION_TAILS.contains(lastWord)) {
                return true;
            }
        }
        return false;
    }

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
        return normalized.startsWith("HELP ")
                || normalized.startsWith("SYNTAX ")
                || normalized.startsWith("SYNTAXES ");
    }

    /**
     * Returns {@code true} if {@code input} starts with a valid FSQL statement keyword
     * or SQL comment, indicating that multi-line buffering until {@code ;} makes sense.
     */
    public boolean startsFsqlStatement(String input) {
        if (input == null) {
            return false;
        }
        String trimmed = input.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        if (trimmed.startsWith("--") || trimmed.startsWith("/*")) {
            return true;
        }
        int end = 0;
        while (end < trimmed.length() && (Character.isLetterOrDigit(trimmed.charAt(end)) || trimmed.charAt(end) == '_')) {
            end++;
        }
        if (end == 0) {
            return false;
        }
        String firstWord = trimmed.substring(0, end).toUpperCase(Locale.ROOT);
        return FSQL_STATEMENT_STARTERS.contains(firstWord);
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
        if (command.startsWith("HELP ")) {
            showTopicHelp(command.substring("HELP ".length()).trim());
            return true;
        }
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
            case "GUIDE" -> showGuide();
            case "EXAMPLES" -> showExamples();
            case "VERSION" -> showVersion();
            case "STATUS" -> showStatus();
            case "ABOUT" -> showAbout();
            case "CLEAR" -> clearScreen();
            case "BANNER" -> showBanner();
            case "TIME", "DATE" -> showTime();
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
        System.out.println(PURPLE + BOLD + "================= FILZADB HELP =================" + RESET);
        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ BEGINNER COMMANDS ]" + RESET);
        System.out.println(LAVENDER + "  GUIDE            " + WHITE + "Step-by-step walkthrough (music library example)");
        System.out.println(LAVENDER + "  EXAMPLES         " + WHITE + "Practical native FSQL & SQL-compatible examples");
        System.out.println(LAVENDER + "  SYNTAXES         " + WHITE + "Full syntax reference (or SYNTAXES <topic>)");
        System.out.println(LAVENDER + "  HELP <topic>     " + WHITE + "DATABASE, TABLE, FIND, SAFETY, TRANSACTIONS, INDEXES");
        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ DATABASE COMMANDS ]" + RESET);
        System.out.println(LAVENDER + "  MAKE DATABASE    " + WHITE + "Create a database (SQL: CREATE DATABASE)");
        System.out.println(LAVENDER + "  OPEN DATABASE    " + WHITE + "Switch active database (SQL: USE)");
        System.out.println(LAVENDER + "  CLOSE DATABASE   " + WHITE + "Deselect the current database");
        System.out.println(LAVENDER + "  SHOW DATABASES   " + WHITE + "List all databases");
        System.out.println(LAVENDER + "  REMOVE DATABASE  " + WHITE + "Delete a database (SQL: DROP DATABASE)");
        System.out.println(LAVENDER + "  MAKE TABLE       " + WHITE + "Create a table (SQL: CREATE TABLE)");
        System.out.println(LAVENDER + "  INSPECT <table>  " + WHITE + "Show table schema (SQL: DESCRIBE)");
        System.out.println(LAVENDER + "  SHOW TABLES      " + WHITE + "List tables in the open database");
        System.out.println(LAVENDER + "  REMOVE TABLE     " + WHITE + "Delete a table (SQL: DROP TABLE)");
        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ DATA COMMANDS ]" + RESET);
        System.out.println(LAVENDER + "  ADD TO           " + WHITE + "Insert one or more records (SQL: INSERT INTO)");
        System.out.println(LAVENDER + "  FIND ... IN      " + WHITE + "Retrieve records (SQL: SELECT ... FROM)");
        System.out.println(LAVENDER + "  COUNT <table>    " + WHITE + "Count records (also: COUNT ROWS IN <table>)");
        System.out.println(LAVENDER + "  CHANGE ... SET   " + WHITE + "Update records (SQL: UPDATE ... SET)");
        System.out.println(LAVENDER + "  REMOVE FROM      " + WHITE + "Delete records with WHERE (SQL: DELETE FROM)");
        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ SAFETY COMMANDS ]" + RESET);
        System.out.println(LAVENDER + "  PREVIEW          " + WHITE + "Inspect REMOVE / CHANGE impact before executing");
        System.out.println(LAVENDER + "  SHOW HISTORY     " + WHITE + "List recorded data mutations");
        System.out.println(LAVENDER + "  UNDO LAST        " + WHITE + "Reverse the most recent mutation (or UNDO <id>)");
        System.out.println(LAVENDER + "  BEGIN / COMMIT / ROLLBACK  " + WHITE + "Manage explicit WAL transactions");
        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ ADVANCED QUERIES ]" + RESET);
        System.out.println(WHITE + "  WHERE, DISTINCT, SORT BY / ORDER BY, LIMIT, OFFSET,");
        System.out.println(WHITE + "  INNER/LEFT/RIGHT JOIN, GROUP BY, HAVING,");
        System.out.println(WHITE + "  COUNT/SUM/AVG/MIN/MAX, LIKE, BETWEEN, IN, IS [NOT] NULL");
        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ PERFORMANCE & DIAGNOSTICS ]" + RESET);
        System.out.println(LAVENDER + "  EXPLAIN          " + WHITE + "Show query execution plan (SeqScan / IndexScan)");
        System.out.println(LAVENDER + "  PROFILE          " + WHITE + "Measure execution time, rows scanned & pages read");
        System.out.println(LAVENDER + "  ANALYZE <table>  " + WHITE + "Update table & column cardinality statistics");
        System.out.println(LAVENDER + "  CHECK DATABASE   " + WHITE + "Read-only integrity check (catalog, pages, indexes)");
        System.out.println(LAVENDER + "  REINDEX <table>  " + WHITE + "Rebuild table B+ tree indexes safely from row data");
        System.out.println(LAVENDER + "  SHOW INDEXES     " + WHITE + "Inspect B+ tree indexes on a table");
        System.out.println(LAVENDER + "  SHOW TABLE STATUS " + WHITE + "View rows, pages, indexes & last analyzed time");
        System.out.println();
        System.out.println(LAVENDER + BOLD + "[ SHELL UTILITIES ]" + RESET);
        System.out.println(LAVENDER + "  HELP             " + WHITE + "Show this help screen");
        System.out.println(LAVENDER + "  VERSION          " + WHITE + "Show FilzaDB, Java, and storage format version info");
        System.out.println(LAVENDER + "  STATUS           " + WHITE + "Show engine, active DB, storage, index & TX status");
        System.out.println(LAVENDER + "  ABOUT            " + WHITE + "About FilzaDB");
        System.out.println(LAVENDER + "  SYSINFO          " + WHITE + "Show detailed OS, CPU, JVM, memory & environment info");
        System.out.println(LAVENDER + "  TIME / DATE      " + WHITE + "Show current system date, time, and timezone");
        System.out.println(LAVENDER + "  CLEAR            " + WHITE + "Clear the terminal screen");
        System.out.println(LAVENDER + "  BANNER           " + WHITE + "Display the FilzaDB ASCII banner");
        System.out.println(LAVENDER + "  EXIT / QUIT      " + WHITE + "Save & shut down (backup: Ctrl+C, or Ctrl+Z then Enter)");
        System.out.println(LAVENDER + "  CANCEL / \\c      " + WHITE + "Cancel a multi-line '...>' input (or press Enter on blank line)");
        System.out.println(PURPLE + BOLD + "================================================" + RESET);
        System.out.println();
    }

    private void showTopicHelp(String topic) {
        switch (topic) {
            case "DATABASE", "DATABASES", "DB" -> showSyntaxes("DB");
            case "TABLE", "TABLES" -> showSyntaxes("TABLE");
            case "FIND", "SELECT", "QUERY" -> showSyntaxes("SELECT");
            case "SAFETY", "UNDO", "HISTORY", "PREVIEW" -> showSyntaxes("SAFETY");
            case "TRANSACTIONS", "TRANSACTION", "TX" -> showSyntaxes("TX");
            case "INDEXES", "INDEX" -> showSyntaxes("INDEX");
            case "DIAGNOSTICS", "DIAG" -> showSyntaxes("DIAG");
            case "INSERT", "ADD" -> showSyntaxes("INSERT");
            case "UPDATE", "CHANGE" -> showSyntaxes("UPDATE");
            case "DELETE", "REMOVE" -> showSyntaxes("DELETE");
            default -> {
                System.out.println();
                System.out.println(RED + "Unknown help topic: " + topic + RESET);
                System.out.println(DIM + "Available topics: DATABASE, TABLE, FIND, SAFETY, TRANSACTIONS, INDEXES, DIAGNOSTICS" + RESET);
                System.out.println();
            }
        }
    }

    private void showGuide() {
        System.out.println();
        System.out.println(PURPLE + BOLD + "========== FILZADB BEGINNER GUIDE ==========" + RESET);
        System.out.println(DIM + "Follow these steps in order to build your first database:" + RESET);
        System.out.println();
        System.out.println(LAVENDER + "1. Create a database:" + RESET);
        System.out.println("   MAKE DATABASE music;");
        System.out.println(LAVENDER + "2. Open it (notice the prompt changes to music>):" + RESET);
        System.out.println("   OPEN DATABASE music;");
        System.out.println(LAVENDER + "3. Create a table:" + RESET);
        System.out.println("   MAKE TABLE tracks (id INT PRIMARY KEY, title TEXT, artist TEXT, duration INT);");
        System.out.println(LAVENDER + "4. Add records:" + RESET);
        System.out.println("   ADD TO tracks VALUES (1, 'Lose Yourself', 'Eminem', 326), (2, 'Stan', 'Eminem', 404);");
        System.out.println(LAVENDER + "5. Find records:" + RESET);
        System.out.println("   FIND ALL IN tracks;");
        System.out.println("   FIND title, duration IN tracks WHERE duration > 350;");
        System.out.println(LAVENDER + "6. Preview and remove safely:" + RESET);
        System.out.println("   PREVIEW REMOVE FROM tracks WHERE id = 2;");
        System.out.println("   REMOVE FROM tracks WHERE id = 2;");
        System.out.println("   UNDO LAST;");
        System.out.println(LAVENDER + "7. Exit cleanly (your data is saved automatically):" + RESET);
        System.out.println("   EXIT");
        System.out.println(PURPLE + BOLD + "============================================" + RESET);
        System.out.println();
    }

    private void showExamples() {
        System.out.println();
        System.out.println(PURPLE + BOLD + "========== FSQL EXAMPLES (NATIVE vs SQL) ==========" + RESET);
        System.out.println(LAVENDER + "Native FSQL (primary)                    " + DIM + "SQL-compatible alias" + RESET);
        System.out.println(WHITE + "MAKE DATABASE music;                     " + DIM + "CREATE DATABASE music;" + RESET);
        System.out.println(WHITE + "OPEN DATABASE music;                     " + DIM + "USE music;" + RESET);
        System.out.println(WHITE + "CLOSE DATABASE;                          " + DIM + "(no SQL equivalent)" + RESET);
        System.out.println(WHITE + "MAKE TABLE tracks (...);                 " + DIM + "CREATE TABLE tracks (...);" + RESET);
        System.out.println(WHITE + "INSPECT tracks;                          " + DIM + "DESCRIBE tracks;" + RESET);
        System.out.println(WHITE + "REMOVE TABLE tracks;                     " + DIM + "DROP TABLE tracks;" + RESET);
        System.out.println(WHITE + "ADD TO tracks VALUES (1, 'Stan', 404);   " + DIM + "INSERT INTO tracks VALUES (...);" + RESET);
        System.out.println(WHITE + "FIND ALL IN tracks;                      " + DIM + "SELECT * FROM tracks;" + RESET);
        System.out.println(WHITE + "FIND ALL IN tracks SORT BY title ASC;    " + DIM + "SELECT * FROM tracks ORDER BY title ASC;" + RESET);
        System.out.println(WHITE + "FIND DISTINCT artist IN tracks;          " + DIM + "SELECT DISTINCT artist FROM tracks;" + RESET);
        System.out.println(WHITE + "COUNT tracks;                            " + DIM + "COUNT ROWS IN tracks;" + RESET);
        System.out.println(WHITE + "CHANGE tracks SET artist='X' WHERE id=1; " + DIM + "UPDATE tracks SET artist='X' WHERE id=1;" + RESET);
        System.out.println(WHITE + "PREVIEW REMOVE FROM tracks WHERE id=1;   " + DIM + "PREVIEW DELETE FROM tracks WHERE id=1;" + RESET);
        System.out.println(WHITE + "REMOVE FROM tracks WHERE id = 1;         " + DIM + "DELETE FROM tracks WHERE id = 1;" + RESET);
        System.out.println(WHITE + "EXPLAIN FIND ALL IN tracks WHERE id = 1; " + DIM + "EXPLAIN SELECT * FROM tracks WHERE id = 1;" + RESET);
        System.out.println(WHITE + "ANALYZE tracks;                          " + DIM + "ANALYZE TABLE tracks;" + RESET);
        System.out.println(PURPLE + BOLD + "===================================================" + RESET);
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
                    MAKE DATABASE <db_name>;         (SQL: CREATE DATABASE <db_name>;)
                    OPEN DATABASE <db_name>;         (SQL: USE <db_name>;)
                    CLOSE DATABASE;                  -- Deselect current database
                    SHOW DATABASES;
                    REMOVE DATABASE <db_name>;       (SQL: DROP DATABASE <db_name>;)
                    """,
                    """
                    MAKE DATABASE music;
                    OPEN DATABASE music;
                    SHOW DATABASES;
                    CLOSE DATABASE;
                    REMOVE DATABASE old_db;
                    """);
        }

        if (matchesTopic(filter, "TABLE", "TABLES", "CREATE", "DESCRIBE")) {
            matched = true;
            printSyntaxSection("2. TABLES & CONSTRAINTS",
                    """
                    MAKE TABLE <table_name> (        (SQL: CREATE TABLE ...)
                        <col> <type> [PRIMARY KEY] [UNIQUE] [NOT NULL] [NULL] [DEFAULT <literal>],
                        ...
                    );
                    INSPECT <table_name>;            (SQL: DESCRIBE <table_name>;)
                    SHOW TABLES;
                    SHOW TABLE STATUS;
                    COUNT <table_name>;              (also: COUNT ROWS IN <table_name>;)
                    REMOVE TABLE <table_name>;       (SQL: DROP TABLE <table_name>;)
                    """,
                    """
                    MAKE TABLE tracks (
                        id INT PRIMARY KEY,
                        title TEXT NOT NULL,
                        artist TEXT,
                        duration INT DEFAULT 0
                    );
                    INSPECT tracks;
                    COUNT tracks;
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
            printSyntaxSection("5. ADD / INSERT DATA",
                    """
                    ADD TO <table_name> VALUES (<expr>, ...), (<expr>, ...);
                    ADD TO <table_name> (<col1>, <col2>, ...) VALUES (<expr>, ...);
                    (SQL-compatible: INSERT INTO <table_name> ... VALUES ...;)
                    """,
                    """
                    ADD TO tracks VALUES
                        (1, 'Lose Yourself', 'Eminem', 326),
                        (2, 'Mockingbird', 'Eminem', 251);
                    ADD TO tracks (id, title, artist) VALUES (3, 'Stan', 'Eminem');
                    """);
        }

        if (matchesTopic(filter, "SELECT", "QUERY", "WHERE", "GROUP", "ORDER", "LIMIT")) {
            matched = true;
            printSyntaxSection("6. FIND / SELECT, FILTERING, AGGREGATES & SORTING",
                    """
                    Native: FIND [DISTINCT] <ALL | expr [AS alias], ...> IN <table> [alias]
                    SQL   : SELECT [DISTINCT] <* | expr [AS alias], ...> FROM <table> [alias]
                    [WHERE <condition>]
                    [GROUP BY <expr>, ...]
                    [HAVING <condition>]
                    [{SORT | ORDER} BY <expr> [ASC | DESC], ...]
                    [LIMIT <n>] [OFFSET <n>];

                    Operators : =  !=  <>  <  <=  >  >=  +  -  *  /  %  AND  OR  NOT
                    Predicates: IS [NOT] NULL | [NOT] LIKE '%pat_' | [NOT] BETWEEN a AND b | [NOT] IN (v1, v2)
                    Aggregates: COUNT(*) | COUNT(col) | SUM(col) | AVG(col) | MIN(col) | MAX(col)
                    Functions : UPPER(x) | LOWER(x) | LENGTH(x) | ABS(x)
                    """,
                    """
                    FIND ALL IN tracks;
                    FIND title, artist IN tracks WHERE artist = 'Eminem' SORT BY title ASC LIMIT 10;
                    FIND DISTINCT artist IN tracks;
                    FIND artist, COUNT(*) AS total IN tracks GROUP BY artist HAVING COUNT(*) > 1;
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
            printSyntaxSection("8. CHANGE / UPDATE DATA",
                    """
                    CHANGE <table_name> SET <col1> = <expr1>, ... [WHERE <condition>];
                    (SQL-compatible: UPDATE <table_name> SET ... [WHERE ...];)
                    """,
                    """
                    CHANGE tracks SET artist = 'Marshall Mathers' WHERE id = 1;
                    PREVIEW CHANGE tracks SET artist = 'Unknown' WHERE id = 1;
                    """);
        }

        if (matchesTopic(filter, "DELETE", "REMOVE")) {
            matched = true;
            printSyntaxSection("9. REMOVE / DELETE DATA",
                    """
                    REMOVE FROM <table_name> WHERE <condition>;
                    (SQL-compatible: DELETE FROM <table_name> WHERE <condition>;)
                    Note: Unguarded REMOVE FROM <table>; is blocked for safety.
                          Use PREVIEW REMOVE FROM <table>; first, or WHERE 1 = 1.
                    """,
                    """
                    PREVIEW REMOVE FROM tracks WHERE id = 1;
                    REMOVE FROM tracks WHERE id = 1;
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
                    PREVIEW REMOVE FROM <table_name> [WHERE <condition>];
                    PREVIEW CHANGE <table_name> SET <col> = <expr> [WHERE <condition>];
                    SHOW HISTORY;
                    UNDO LAST;
                    UNDO <operation_id>;
                    """,
                    """
                    PREVIEW REMOVE FROM tracks WHERE id = 3;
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
                    * Built-ins (HELP, GUIDE, EXAMPLES, SYNTAXES, STATUS, VERSION, ABOUT,
                      SYSINFO, TIME, DATE, CLEAR, BANNER, EXIT, QUIT) do not require ';'.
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
