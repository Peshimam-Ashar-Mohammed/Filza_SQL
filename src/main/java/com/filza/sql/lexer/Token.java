package com.filza.sql.lexer;

import java.util.Objects;

/**
 * An immutable lexical token produced by {@link Lexer}.
 * Preserves the exact original spelling of identifiers, keywords, and literals
 * along with source offset, 1-based line, and 1-based column.
 */
public final class Token {

    private final TokenType type;
    private final String value;
    private final int position;
    private final int line;
    private final int column;

    public Token(TokenType type, String value, int position, int line, int column) {
        this.type = Objects.requireNonNull(type, "token type must not be null");
        this.value = Objects.requireNonNull(value, "token value must not be null");
        this.position = position;
        this.line = line;
        this.column = column;
    }

    public TokenType getType() {
        return type;
    }

    public String getValue() {
        return value;
    }

    /** Zero-based character offset in the input string. */
    public int getPosition() {
        return position;
    }

    /** One-based line number where this token starts. */
    public int getLine() {
        return line;
    }

    /** One-based column number where this token starts. */
    public int getColumn() {
        return column;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof Token other)) {
            return false;
        }
        return position == other.position
                && line == other.line
                && column == other.column
                && type == other.type
                && value.equals(other.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, value, position, line, column);
    }

    @Override
    public String toString() {
        return "Token{" +
                "type=" + type +
                ", value='" + value + '\'' +
                ", line=" + line +
                ", column=" + column +
                ", position=" + position +
                '}';
    }
}
