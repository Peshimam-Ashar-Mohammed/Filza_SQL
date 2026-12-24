package com.filza.sql.parser;

import com.filza.sql.lexer.Token;

/**
 * Thrown when the FSQL parser encounters unexpected syntax.
 */
public class ParseException extends RuntimeException {

    private final int line;
    private final int column;
    private final int position;

    public ParseException(String message, Token token) {
        super(formatMessage(message, token));
        this.line = token != null ? token.getLine() : 1;
        this.column = token != null ? token.getColumn() : 1;
        this.position = token != null ? token.getPosition() : 0;
    }

    private static String formatMessage(String message, Token token) {
        if (token == null) {
            return "Syntax error: " + message;
        }
        return "Syntax error at line " + token.getLine() + ", column " + token.getColumn() + ": " + message;
    }

    public int getLine() {
        return line;
    }

    public int getColumn() {
        return column;
    }

    public int getPosition() {
        return position;
    }
}
