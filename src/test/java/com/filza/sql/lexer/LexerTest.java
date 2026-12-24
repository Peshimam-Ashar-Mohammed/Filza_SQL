package com.filza.sql.lexer;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LexerTest {

    @Test
    void tokenizesCaseInsensitiveKeywordsAndPreservesOriginalSpelling() {
        List<Token> tokens = new Lexer("sElEcT UserName FrOm MyUsers;").tokenize();

        assertEquals(6, tokens.size());
        assertEquals(TokenType.SELECT, tokens.get(0).getType());
        assertEquals("sElEcT", tokens.get(0).getValue());
        assertEquals(TokenType.IDENTIFIER, tokens.get(1).getType());
        assertEquals("UserName", tokens.get(1).getValue());
        assertEquals(TokenType.FROM, tokens.get(2).getType());
        assertEquals("FrOm", tokens.get(2).getValue());
        assertEquals(TokenType.IDENTIFIER, tokens.get(3).getType());
        assertEquals("MyUsers", tokens.get(3).getValue());
        assertEquals(TokenType.SEMICOLON, tokens.get(4).getType());
        assertEquals(TokenType.EOF, tokens.get(5).getType());
    }

    @Test
    void tokenizesNumbersStringsAndEscapedQuotes() {
        List<Token> tokens = new Lexer("INSERT INTO users VALUES (42, 3.14, 'O''Brien', 'Hello World');").tokenize();

        assertEquals(TokenType.NUMBER, tokens.get(5).getType());
        assertEquals("42", tokens.get(5).getValue());
        assertEquals(TokenType.NUMBER, tokens.get(7).getType());
        assertEquals("3.14", tokens.get(7).getValue());
        assertEquals(TokenType.STRING, tokens.get(9).getType());
        assertEquals("O'Brien", tokens.get(9).getValue());
        assertEquals(TokenType.STRING, tokens.get(11).getType());
        assertEquals("Hello World", tokens.get(11).getValue());
    }

    @Test
    void tokenizesOperatorsAndPunctuation() {
        List<Token> tokens = new Lexer("+ - * / % = != <> > < >= <= , ; . ( )").tokenize();

        TokenType[] expected = {
                TokenType.PLUS, TokenType.MINUS, TokenType.MULTIPLY, TokenType.DIVIDE, TokenType.MODULO,
                TokenType.EQUALS, TokenType.NOT_EQUALS, TokenType.NOT_EQUALS,
                TokenType.GREATER_THAN, TokenType.LESS_THAN,
                TokenType.GREATER_THAN_OR_EQUAL, TokenType.LESS_THAN_OR_EQUAL,
                TokenType.COMMA, TokenType.SEMICOLON, TokenType.DOT,
                TokenType.LEFT_PAREN, TokenType.RIGHT_PAREN, TokenType.EOF
        };

        assertEquals(expected.length, tokens.size());
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], tokens.get(i).getType(), "Mismatch at index " + i);
        }
    }

    @Test
    void skipsSingleLineAndBlockCommentsAndTracksLineAndColumn() {
        String sql = """
                -- Leading comment
                SELECT id, /* inline comment */
                    name
                FROM users;
                """;
        List<Token> tokens = new Lexer(sql).tokenize();

        Token select = tokens.get(0);
        assertEquals(TokenType.SELECT, select.getType());
        assertEquals(2, select.getLine());
        assertEquals(1, select.getColumn());

        Token name = tokens.get(3);
        assertEquals(TokenType.IDENTIFIER, name.getType());
        assertEquals("name", name.getValue());
        assertEquals(3, name.getLine());
        assertEquals(5, name.getColumn());

        Token from = tokens.get(4);
        assertEquals(TokenType.FROM, from.getType());
        assertEquals(4, from.getLine());
        assertEquals(1, from.getColumn());
    }

    @Test
    void tokenizesFsqlSpecificKeywords() {
        List<Token> tokens = new Lexer(
                "PREVIEW DELETE FROM users; SHOW HISTORY; UNDO LAST; EXPLAIN PROFILE ANALYZE COUNT ROWS IN"
        ).tokenize();

        assertEquals(TokenType.PREVIEW, tokens.get(0).getType());
        assertEquals(TokenType.HISTORY, tokens.get(6).getType());
        assertEquals(TokenType.UNDO, tokens.get(8).getType());
        assertEquals(TokenType.LAST, tokens.get(9).getType());
        assertEquals(TokenType.EXPLAIN, tokens.get(11).getType());
        assertEquals(TokenType.PROFILE, tokens.get(12).getType());
        assertEquals(TokenType.ANALYZE, tokens.get(13).getType());
        assertEquals(TokenType.COUNT, tokens.get(14).getType());
        assertEquals(TokenType.ROWS, tokens.get(15).getType());
        assertEquals(TokenType.IN, tokens.get(16).getType());
    }

    @Test
    void rejectsUnterminatedStringWithLocation() {
        LexerException ex = assertThrows(LexerException.class,
                () -> new Lexer("SELECT 'unterminated").tokenize());
        assertEquals(1, ex.getLine());
        assertEquals(8, ex.getColumn());
        assertTrue(ex.getMessage().contains("Unterminated string"));
    }

    @Test
    void rejectsUnterminatedBlockComment() {
        LexerException ex = assertThrows(LexerException.class,
                () -> new Lexer("SELECT /* never closed").tokenize());
        assertEquals(1, ex.getLine());
        assertEquals(8, ex.getColumn());
    }

    @Test
    void rejectsUnexpectedCharactersAndMalformedNumbers() {
        assertThrows(LexerException.class, () -> new Lexer("SELECT @id;").tokenize());
        assertThrows(LexerException.class, () -> new Lexer("SELECT !id;").tokenize());
        assertThrows(LexerException.class, () -> new Lexer("SELECT 12.;").tokenize());
        assertThrows(LexerException.class, () -> new Lexer("SELECT 12abc;").tokenize());
    }

    @Test
    void emptyInputProducesOnlyEof() {
        List<Token> tokens = new Lexer("   \n\t  ").tokenize();
        assertEquals(1, tokens.size());
        assertEquals(TokenType.EOF, tokens.get(0).getType());
    }
}
