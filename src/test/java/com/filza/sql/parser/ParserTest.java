package com.filza.sql.parser;

import com.filza.sql.ast.Expression;
import com.filza.sql.ast.Statement;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParserTest {

    @Test
    void parsesCreateDatabaseUseAndTableWithConstraints() {
        List<Statement> stmts = Parser.parse("""
                CREATE DATABASE filza;
                USE filza;
                CREATE TABLE users (
                    id INT PRIMARY KEY,
                    name TEXT NOT NULL,
                    email TEXT UNIQUE,
                    age INT DEFAULT 18
                );
                """);

        assertEquals(3, stmts.size());
        assertEquals("filza", assertInstanceOf(Statement.CreateDatabase.class, stmts.get(0)).name());
        assertEquals("filza", assertInstanceOf(Statement.UseDatabase.class, stmts.get(1)).name());

        Statement.CreateTable ct = assertInstanceOf(Statement.CreateTable.class, stmts.get(2));
        assertEquals("users", ct.tableName());
        assertEquals(4, ct.columns().size());
        assertTrue(ct.columns().get(0).primaryKey());
        assertTrue(ct.columns().get(1).notNull());
        assertTrue(ct.columns().get(2).unique());
        assertEquals(new Expression.Literal(18), ct.columns().get(3).defaultValue());
    }

    @Test
    void parsesInsertWithMultipleRows() {
        List<Statement> stmts = Parser.parse("""
                INSERT INTO users (id, name, age) VALUES
                (1, 'Ashar', 19),
                (2, 'Alex', 22);
                """);
        Statement.Insert ins = assertInstanceOf(Statement.Insert.class, stmts.get(0));
        assertEquals("users", ins.tableName());
        assertEquals(List.of("id", "name", "age"), ins.columns());
        assertEquals(2, ins.rows().size());
    }

    @Test
    void parsesComplexSelectWithJoinGroupHavingOrderLimitOffset() {
        List<Statement> stmts = Parser.parse("""
                SELECT DISTINCT u.name AS user_name, COUNT(*) AS total
                FROM users u
                LEFT JOIN orders o ON u.id = o.user_id
                WHERE u.age >= 18 AND o.amount > 10.5
                GROUP BY u.name
                HAVING COUNT(*) > 1
                ORDER BY total DESC
                LIMIT 5 OFFSET 2;
                """);
        Statement.Select sel = assertInstanceOf(Statement.Select.class, stmts.get(0));
        assertTrue(sel.distinct());
        assertEquals(2, sel.items().size());
        assertEquals("user_name", sel.items().get(0).alias());
        assertEquals("users", sel.tableName());
        assertEquals("u", sel.tableAlias());
        assertEquals(1, sel.joins().size());
        assertEquals(Statement.JoinType.LEFT, sel.joins().get(0).type());
        assertNotNull(sel.where());
        assertEquals(1, sel.groupBy().size());
        assertNotNull(sel.having());
        assertFalse(sel.orderBy().get(0).ascending());
        assertEquals(5, sel.limit());
        assertEquals(2, sel.offset());
    }

    @Test
    void parsesUpdateDeleteAndSafetyDiagnosticCommands() {
        List<Statement> stmts = Parser.parse("""
                UPDATE users SET age = 20 WHERE id = 1;
                DELETE FROM users WHERE age < 18;
                PREVIEW DELETE FROM users WHERE age < 18;
                SHOW HISTORY;
                UNDO LAST;
                UNDO 7;
                EXPLAIN SELECT * FROM users;
                PROFILE SELECT * FROM users;
                ANALYZE TABLE users;
                SHOW INDEXES FROM users;
                SHOW TABLE STATUS;
                COUNT ROWS IN users;
                """);

        assertEquals(12, stmts.size());
        assertInstanceOf(Statement.Update.class, stmts.get(0));
        assertInstanceOf(Statement.Delete.class, stmts.get(1));
        assertInstanceOf(Statement.Preview.class, stmts.get(2));
        assertInstanceOf(Statement.ShowHistory.class, stmts.get(3));
        assertNull(assertInstanceOf(Statement.Undo.class, stmts.get(4)).operationId());
        assertEquals(7L, assertInstanceOf(Statement.Undo.class, stmts.get(5)).operationId());
        assertInstanceOf(Statement.Explain.class, stmts.get(6));
        assertInstanceOf(Statement.Profile.class, stmts.get(7));
        assertEquals("users", assertInstanceOf(Statement.AnalyzeTable.class, stmts.get(8)).tableName());
        assertEquals("users", assertInstanceOf(Statement.ShowIndexes.class, stmts.get(9)).tableName());
        assertInstanceOf(Statement.ShowTableStatus.class, stmts.get(10));
        assertEquals("users", assertInstanceOf(Statement.CountRows.class, stmts.get(11)).tableName());
    }

    @Test
    void respectsOperatorPrecedenceAndParentheses() {
        Statement.Select sel = assertInstanceOf(Statement.Select.class,
                Parser.parse("SELECT 1 + 2 * 3 FROM t WHERE a = 1 OR b = 2 AND c = 3;").get(0));

        Expression.Binary arithmetic = assertInstanceOf(Expression.Binary.class, sel.items().get(0).expression());
        assertEquals("+", arithmetic.operator());
        assertEquals("*", assertInstanceOf(Expression.Binary.class, arithmetic.right()).operator());

        Expression.Binary where = assertInstanceOf(Expression.Binary.class, sel.where());
        assertEquals("OR", where.operator());
        assertEquals("AND", assertInstanceOf(Expression.Binary.class, where.right()).operator());
    }

    @Test
    void reportsParseErrorsWithLineAndColumn() {
        ParseException ex = assertThrows(ParseException.class,
                () -> Parser.parse("SELECT * FROM ;"));
        assertEquals(1, ex.getLine());
        assertTrue(ex.getMessage().contains("Expected table name"));
    }

    @Test
    void rejectsMultipleStatementsWithoutSemicolon() {
        assertThrows(ParseException.class,
                () -> Parser.parse("SHOW DATABASES SHOW TABLES;"));
    }
}
