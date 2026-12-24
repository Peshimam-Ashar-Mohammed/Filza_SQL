package com.filza.sql.lexer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Single-pass lexer (tokenizer) for FSQL.
 * <p>
 * Converts raw query text into an immutable list of {@link Token} instances
 * ending with {@link TokenType#EOF}. Keywords are matched case-insensitively
 * while preserving the original spelling of tokens in {@link Token#getValue()}.
 * </p>
 */
public class Lexer {

    private final String input;
    private final int length;
    private int index;
    private int line = 1;
    private int column = 1;

    public Lexer(String input) {
        this.input = Objects.requireNonNull(input, "FSQL input must not be null");
        this.length = input.length();
    }

    /**
     * Tokenizes the entire input string.
     *
     * @return unmodifiable list of tokens ending with {@link TokenType#EOF}
     * @throws LexerException if invalid lexical input is encountered
     */
    public List<Token> tokenize() {
        List<Token> tokens = new ArrayList<>();

        while (!isAtEnd()) {
            skipWhitespaceAndComments();
            if (isAtEnd()) {
                break;
            }

            char ch = peek();
            if (isIdentifierStart(ch)) {
                tokens.add(readIdentifierOrKeyword());
            } else if (Character.isDigit(ch)) {
                tokens.add(readNumber());
            } else if (ch == '\'') {
                tokens.add(readString());
            } else {
                tokens.add(readOperatorOrPunctuation());
            }
        }

        tokens.add(new Token(TokenType.EOF, "", index, line, column));
        return Collections.unmodifiableList(tokens);
    }

    private void skipWhitespaceAndComments() {
        while (!isAtEnd()) {
            char ch = peek();

            if (Character.isWhitespace(ch)) {
                advance();
                continue;
            }

            // Single-line comment: -- until newline
            if (ch == '-' && peekNext() == '-') {
                advance();
                advance();
                while (!isAtEnd() && peek() != '\n') {
                    advance();
                }
                continue;
            }

            // Multi-line block comment: /* ... */
            if (ch == '/' && peekNext() == '*') {
                int startPos = index;
                int startLine = line;
                int startCol = column;
                advance();
                advance();
                boolean closed = false;
                while (!isAtEnd()) {
                    if (peek() == '*' && peekNext() == '/') {
                        advance();
                        advance();
                        closed = true;
                        break;
                    }
                    advance();
                }
                if (!closed) {
                    throw new LexerException("Unterminated block comment", startPos, startLine, startCol);
                }
                continue;
            }

            break;
        }
    }

    private Token readIdentifierOrKeyword() {
        int startPos = index;
        int startLine = line;
        int startCol = column;

        while (!isAtEnd() && isIdentifierPart(peek())) {
            advance();
        }

        String raw = input.substring(startPos, index);
        TokenType type = TokenType.lookupKeyword(raw).orElse(TokenType.IDENTIFIER);
        return new Token(type, raw, startPos, startLine, startCol);
    }

    private Token readNumber() {
        int startPos = index;
        int startLine = line;
        int startCol = column;

        while (!isAtEnd() && Character.isDigit(peek())) {
            advance();
        }

        if (!isAtEnd() && peek() == '.') {
            if (!Character.isDigit(peekNext())) {
                throw new LexerException(
                        "Invalid decimal literal: expected digit after '.'",
                        index, line, column
                );
            }
            advance(); // consume '.'
            while (!isAtEnd() && Character.isDigit(peek())) {
                advance();
            }
        }

        // Reject trailing identifier characters like "123abc"
        if (!isAtEnd() && isIdentifierStart(peek())) {
            throw new LexerException(
                    "Invalid numeric literal followed by '" + peek() + "'",
                    index, line, column
            );
        }

        String raw = input.substring(startPos, index);
        return new Token(TokenType.NUMBER, raw, startPos, startLine, startCol);
    }

    private Token readString() {
        int startPos = index;
        int startLine = line;
        int startCol = column;

        advance(); // opening single quote
        StringBuilder value = new StringBuilder();

        while (!isAtEnd()) {
            char ch = advance();
            if (ch == '\'') {
                // SQL-style doubled single quote escape: '' -> '
                if (!isAtEnd() && peek() == '\'') {
                    value.append('\'');
                    advance();
                } else {
                    return new Token(TokenType.STRING, value.toString(), startPos, startLine, startCol);
                }
            } else {
                value.append(ch);
            }
        }

        throw new LexerException("Unterminated string literal", startPos, startLine, startCol);
    }

    private Token readOperatorOrPunctuation() {
        int startPos = index;
        int startLine = line;
        int startCol = column;
        char ch = advance();

        return switch (ch) {
            case '+' -> new Token(TokenType.PLUS, "+", startPos, startLine, startCol);
            case '-' -> new Token(TokenType.MINUS, "-", startPos, startLine, startCol);
            case '*' -> new Token(TokenType.MULTIPLY, "*", startPos, startLine, startCol);
            case '/' -> new Token(TokenType.DIVIDE, "/", startPos, startLine, startCol);
            case '%' -> new Token(TokenType.MODULO, "%", startPos, startLine, startCol);
            case ',' -> new Token(TokenType.COMMA, ",", startPos, startLine, startCol);
            case ';' -> new Token(TokenType.SEMICOLON, ";", startPos, startLine, startCol);
            case '.' -> new Token(TokenType.DOT, ".", startPos, startLine, startCol);
            case '(' -> new Token(TokenType.LEFT_PAREN, "(", startPos, startLine, startCol);
            case ')' -> new Token(TokenType.RIGHT_PAREN, ")", startPos, startLine, startCol);
            case '=' -> new Token(TokenType.EQUALS, "=", startPos, startLine, startCol);
            case '>' -> {
                if (!isAtEnd() && peek() == '=') {
                    advance();
                    yield new Token(TokenType.GREATER_THAN_OR_EQUAL, ">=", startPos, startLine, startCol);
                }
                yield new Token(TokenType.GREATER_THAN, ">", startPos, startLine, startCol);
            }
            case '<' -> {
                if (!isAtEnd() && peek() == '=') {
                    advance();
                    yield new Token(TokenType.LESS_THAN_OR_EQUAL, "<=", startPos, startLine, startCol);
                }
                if (!isAtEnd() && peek() == '>') {
                    advance();
                    yield new Token(TokenType.NOT_EQUALS, "<>", startPos, startLine, startCol);
                }
                yield new Token(TokenType.LESS_THAN, "<", startPos, startLine, startCol);
            }
            case '!' -> {
                if (!isAtEnd() && peek() == '=') {
                    advance();
                    yield new Token(TokenType.NOT_EQUALS, "!=", startPos, startLine, startCol);
                }
                throw new LexerException("Unexpected character '!' (did you mean '!='?)", startPos, startLine, startCol);
            }
            default -> throw new LexerException("Unexpected character '" + ch + "'", startPos, startLine, startCol);
        };
    }

    private boolean isIdentifierStart(char ch) {
        return Character.isLetter(ch) || ch == '_';
    }

    private boolean isIdentifierPart(char ch) {
        return Character.isLetterOrDigit(ch) || ch == '_';
    }

    private boolean isAtEnd() {
        return index >= length;
    }

    private char peek() {
        return input.charAt(index);
    }

    private char peekNext() {
        return index + 1 < length ? input.charAt(index + 1) : '\0';
    }

    private char advance() {
        char ch = input.charAt(index++);
        if (ch == '\n') {
            line++;
            column = 1;
        } else if (ch != '\r') {
            column++;
        }
        return ch;
    }
}
