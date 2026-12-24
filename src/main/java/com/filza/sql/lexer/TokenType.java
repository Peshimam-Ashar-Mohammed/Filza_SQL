package com.filza.sql.lexer;

import java.util.Map;
import java.util.Locale;
import java.util.Optional;

/**
 * All token types recognized by the FSQL (Filza Structured Query Language) lexer.
 */
public enum TokenType {

    // Core SQL-style keywords
    SELECT,
    FROM,
    WHERE,
    CREATE,
    DATABASE,
    DATABASES,
    TABLE,
    TABLES,
    INDEX,
    INDEXES,
    ON,
    INSERT,
    INTO,
    VALUES,
    UPDATE,
    SET,
    DELETE,
    DROP,
    USE,
    SHOW,
    DESCRIBE,
    ORDER,
    BY,
    GROUP,
    HAVING,
    LIMIT,
    OFFSET,
    ASC,
    DESC,
    AND,
    OR,
    NOT,
    NULL,
    IS,
    IN,
    LIKE,
    BETWEEN,
    AS,
    DISTINCT,
    JOIN,
    INNER,
    LEFT,
    RIGHT,
    PRIMARY,
    KEY,
    UNIQUE,
    DEFAULT,
    STATUS,

    // Data type and boolean keywords
    INT,
    BIGINT,
    DECIMAL,
    TEXT,
    BOOLEAN,
    TRUE,
    FALSE,

    // Aggregate keywords
    COUNT,
    SUM,
    AVG,
    MIN,
    MAX,

    // Transaction keywords
    BEGIN,
    TRANSACTION,
    COMMIT,
    ROLLBACK,

    // FSQL-specific human-readable, safety, and diagnostic keywords
    ROWS,
    PREVIEW,
    UNDO,
    LAST,
    HISTORY,
    EXPLAIN,
    PROFILE,
    ANALYZE,

    // Identifiers and literals
    IDENTIFIER,
    NUMBER,
    STRING,

    // Arithmetic operators
    PLUS,
    MINUS,
    MULTIPLY,
    DIVIDE,
    MODULO,

    // Comparison operators
    EQUALS,
    NOT_EQUALS,
    GREATER_THAN,
    LESS_THAN,
    GREATER_THAN_OR_EQUAL,
    LESS_THAN_OR_EQUAL,

    // Punctuation
    COMMA,
    SEMICOLON,
    DOT,
    LEFT_PAREN,
    RIGHT_PAREN,

    // End of input
    EOF;

    private static final Map<String, TokenType> KEYWORDS = Map.ofEntries(
            Map.entry("SELECT", SELECT),
            Map.entry("FROM", FROM),
            Map.entry("WHERE", WHERE),
            Map.entry("CREATE", CREATE),
            Map.entry("DATABASE", DATABASE),
            Map.entry("DATABASES", DATABASES),
            Map.entry("TABLE", TABLE),
            Map.entry("TABLES", TABLES),
            Map.entry("INDEX", INDEX),
            Map.entry("INDEXES", INDEXES),
            Map.entry("ON", ON),
            Map.entry("INSERT", INSERT),
            Map.entry("INTO", INTO),
            Map.entry("VALUES", VALUES),
            Map.entry("UPDATE", UPDATE),
            Map.entry("SET", SET),
            Map.entry("DELETE", DELETE),
            Map.entry("DROP", DROP),
            Map.entry("USE", USE),
            Map.entry("SHOW", SHOW),
            Map.entry("DESCRIBE", DESCRIBE),
            Map.entry("ORDER", ORDER),
            Map.entry("BY", BY),
            Map.entry("GROUP", GROUP),
            Map.entry("HAVING", HAVING),
            Map.entry("LIMIT", LIMIT),
            Map.entry("OFFSET", OFFSET),
            Map.entry("ASC", ASC),
            Map.entry("DESC", DESC),
            Map.entry("AND", AND),
            Map.entry("OR", OR),
            Map.entry("NOT", NOT),
            Map.entry("NULL", NULL),
            Map.entry("IS", IS),
            Map.entry("IN", IN),
            Map.entry("LIKE", LIKE),
            Map.entry("BETWEEN", BETWEEN),
            Map.entry("AS", AS),
            Map.entry("DISTINCT", DISTINCT),
            Map.entry("JOIN", JOIN),
            Map.entry("INNER", INNER),
            Map.entry("LEFT", LEFT),
            Map.entry("RIGHT", RIGHT),
            Map.entry("PRIMARY", PRIMARY),
            Map.entry("KEY", KEY),
            Map.entry("UNIQUE", UNIQUE),
            Map.entry("DEFAULT", DEFAULT),
            Map.entry("STATUS", STATUS),
            Map.entry("INT", INT),
            Map.entry("INTEGER", INT),
            Map.entry("BIGINT", BIGINT),
            Map.entry("DECIMAL", DECIMAL),
            Map.entry("FLOAT", DECIMAL),
            Map.entry("DOUBLE", DECIMAL),
            Map.entry("TEXT", TEXT),
            Map.entry("VARCHAR", TEXT),
            Map.entry("BOOLEAN", BOOLEAN),
            Map.entry("BOOL", BOOLEAN),
            Map.entry("TRUE", TRUE),
            Map.entry("FALSE", FALSE),
            Map.entry("COUNT", COUNT),
            Map.entry("SUM", SUM),
            Map.entry("AVG", AVG),
            Map.entry("MIN", MIN),
            Map.entry("MAX", MAX),
            Map.entry("BEGIN", BEGIN),
            Map.entry("TRANSACTION", TRANSACTION),
            Map.entry("COMMIT", COMMIT),
            Map.entry("ROLLBACK", ROLLBACK),
            Map.entry("ROWS", ROWS),
            Map.entry("PREVIEW", PREVIEW),
            Map.entry("UNDO", UNDO),
            Map.entry("LAST", LAST),
            Map.entry("HISTORY", HISTORY),
            Map.entry("EXPLAIN", EXPLAIN),
            Map.entry("PROFILE", PROFILE),
            Map.entry("ANALYZE", ANALYZE)
    );

    /**
     * Looks up a keyword in a case-insensitive manner.
     *
     * @param word raw token text
     * @return matching keyword token type, or empty if {@code word} is an identifier
     */
    public static Optional<TokenType> lookupKeyword(String word) {
        return Optional.ofNullable(KEYWORDS.get(word.toUpperCase(Locale.ROOT)));
    }
}
