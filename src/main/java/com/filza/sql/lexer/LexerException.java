package com.filza.sql.lexer;

/**
 * Thrown when the FSQL lexer encounters invalid input such as an unexpected
 * character, malformed number, or unterminated string or block comment.
 */
public class LexerException extends RuntimeException {

    private final int position;
    private final int line;
    private final int column;

    public LexerException(String message, int position, int line, int column) {
        super(formatMessage(message, line, column));
        this.position = position;
        this.line = line;
        this.column = column;
    }

    private static String formatMessage(String message, int line, int column) {
        return "Lexical error at line " + line + ", column " + column + ": " + message;
    }

    public int getPosition() {
        return position;
    }

    public int getLine() {
        return line;
    }

    public int getColumn() {
        return column;
    }
}
