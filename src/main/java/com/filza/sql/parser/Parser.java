package com.filza.sql.parser;

import com.filza.sql.ast.Expression;
import com.filza.sql.ast.Statement;
import com.filza.sql.ast.Statement.Assignment;
import com.filza.sql.ast.Statement.ColumnDef;
import com.filza.sql.ast.Statement.JoinClause;
import com.filza.sql.ast.Statement.JoinType;
import com.filza.sql.ast.Statement.OrderByItem;
import com.filza.sql.ast.Statement.SelectItem;
import com.filza.sql.lexer.Lexer;
import com.filza.sql.lexer.Token;
import com.filza.sql.lexer.TokenType;
import com.filza.storage.StorageLimits;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Recursive-descent parser for FSQL.
 * <p>
 * Consumes a token stream produced by {@link Lexer} and builds immutable
 * {@link Statement} AST nodes. Performs no query execution.
 * </p>
 */
public class Parser {

    private final List<Token> tokens;
    private final StorageLimits limits;
    private int current;
    private int expressionDepth;

    public Parser(List<Token> tokens) {
        this(tokens, StorageLimits.defaults());
    }

    public Parser(List<Token> tokens, StorageLimits limits) {
        this.tokens = Objects.requireNonNull(tokens, "token list must not be null");
        this.limits = Objects.requireNonNull(limits, "limits must not be null");
        if (tokens.isEmpty()) {
            throw new IllegalArgumentException("token list must end with EOF");
        }
    }

    /** Convenience helper that lexes and parses all statements in {@code sql}. */
    public static List<Statement> parse(String sql) {
        return parse(sql, StorageLimits.defaults());
    }

    /** Convenience helper that lexes and parses with explicit resource safety limits. */
    public static List<Statement> parse(String sql, StorageLimits limits) {
        if (sql != null && sql.length() > limits.maxQueryLength()) {
            throw new ParseException("Query exceeds maximum allowed length (" + limits.maxQueryLength() + " chars)", null);
        }
        List<Token> tokens = new Lexer(sql).tokenize();
        return new Parser(tokens, limits).parseStatements();
    }

    /** Parses one or more semicolon-separated statements. */
    public List<Statement> parseStatements() {
        List<Statement> statements = new ArrayList<>();
        while (!check(TokenType.EOF)) {
            if (match(TokenType.SEMICOLON)) {
                continue;
            }
            statements.add(parseStatement());
            if (!check(TokenType.EOF) && !match(TokenType.SEMICOLON)) {
                throw new ParseException("Expected ';' after statement, found '" + peek().getValue() + "'", peek());
            }
        }
        return statements;
    }

    /** Parses a single statement with an optional trailing semicolon. */
    public Statement parseStatement() {
        Token token = peek();
        Statement stmt = switch (token.getType()) {
            case CREATE, MAKE -> parseCreate();
            case DROP -> parseDrop();
            case REMOVE -> parseRemove();
            case USE -> {
                advance();
                yield new Statement.UseDatabase(expectIdentifier("database name"));
            }
            case OPEN -> {
                advance();
                match(TokenType.DATABASE);
                yield new Statement.UseDatabase(expectIdentifier("database name"));
            }
            case CLOSE -> {
                advance();
                expect(TokenType.DATABASE, "DATABASE");
                yield new Statement.CloseDatabase();
            }
            case SHOW -> parseShow();
            case DESCRIBE, DESC, INSPECT -> {
                advance();
                yield new Statement.DescribeTable(expectIdentifier("table name"));
            }
            case COUNT -> parseCountRows();
            case INSERT -> parseInsert();
            case ADD -> parseAdd();
            case SELECT -> parseSelect();
            case FIND -> parseFind();
            case UPDATE, CHANGE -> parseUpdate();
            case DELETE -> parseDelete();
            case BEGIN -> {
                advance();
                match(TokenType.TRANSACTION);
                yield new Statement.BeginTransaction();
            }
            case COMMIT -> {
                advance();
                yield new Statement.Commit();
            }
            case ROLLBACK -> {
                advance();
                yield new Statement.Rollback();
            }
            case PREVIEW -> {
                advance();
                Statement target = parseStatement();
                yield new Statement.Preview(target);
            }
            case UNDO -> parseUndo();
            case EXPLAIN -> {
                advance();
                yield new Statement.Explain(parseStatement());
            }
            case PROFILE -> {
                advance();
                yield new Statement.Profile(parseStatement());
            }
            case ANALYZE -> {
                advance();
                match(TokenType.TABLE);
                yield new Statement.AnalyzeTable(expectIdentifier("table name"));
            }
            case CHECK -> {
                advance();
                match(TokenType.DATABASE);
                yield new Statement.CheckDatabase();
            }
            case REINDEX -> {
                advance();
                match(TokenType.TABLE);
                yield new Statement.ReindexTable(expectIdentifier("table name"));
            }
            default -> {
                String raw = token.getType() == TokenType.EOF ? "end of input" : token.getValue();
                String hint = ErrorSuggester.suggestCommand(token.getValue())
                        .map(s -> "\nDid you mean '" + s + "'?")
                        .orElse("\nType HELP or GUIDE to see valid FSQL commands.");
                throw new ParseException("Unknown command '" + raw + "'." + hint, token);
            }
        };
        return stmt;
    }

    private Statement parseCreate() {
        Token verb = advance(); // CREATE or MAKE
        if (match(TokenType.DATABASE)) {
            return new Statement.CreateDatabase(expectIdentifier("database name"));
        }
        if (match(TokenType.TABLE)) {
            return parseCreateTableBody();
        }
        boolean unique = match(TokenType.UNIQUE);
        if (match(TokenType.INDEX)) {
            String indexName = expectIdentifier("index name");
            expect(TokenType.ON, "ON");
            String tableName = expectIdentifier("table name");
            expect(TokenType.LEFT_PAREN, "(");
            String columnName = expectIdentifier("column name");
            expect(TokenType.RIGHT_PAREN, ")");
            return new Statement.CreateIndex(indexName, tableName, columnName, unique);
        }
        throw new ParseException("Expected DATABASE, TABLE, or INDEX after " + verb.getValue().toUpperCase(Locale.ROOT), peek());
    }

    private Statement.CreateTable parseCreateTableBody() {
        String tableName = expectIdentifier("table name");
        expect(TokenType.LEFT_PAREN, "(");
        List<ColumnDef> columns = new ArrayList<>();
        if (check(TokenType.RIGHT_PAREN)) {
            throw new ParseException("CREATE TABLE requires at least one column", peek());
        }
        do {
            columns.add(parseColumnDef());
        } while (match(TokenType.COMMA));
        expect(TokenType.RIGHT_PAREN, ")");
        return new Statement.CreateTable(tableName, columns);
    }

    private ColumnDef parseColumnDef() {
        String colName = expectIdentifier("column name");
        Token typeTok = advance();
        String dataType = switch (typeTok.getType()) {
            case INT -> "INT";
            case BIGINT -> "BIGINT";
            case DECIMAL -> "DECIMAL";
            case TEXT -> "TEXT";
            case BOOLEAN -> "BOOLEAN";
            case IDENTIFIER -> typeTok.getValue().toUpperCase(Locale.ROOT);
            default -> throw new ParseException("Expected data type after column '" + colName + "', found '" + typeTok.getValue() + "'", typeTok);
        };

        boolean primaryKey = false;
        boolean unique = false;
        boolean notNull = false;
        Expression defaultValue = null;

        while (!check(TokenType.COMMA) && !check(TokenType.RIGHT_PAREN) && !check(TokenType.EOF)) {
            if (match(TokenType.PRIMARY)) {
                expect(TokenType.KEY, "KEY");
                primaryKey = true;
                unique = true;
                notNull = true;
            } else if (match(TokenType.UNIQUE)) {
                unique = true;
            } else if (match(TokenType.NOT)) {
                expect(TokenType.NULL, "NULL");
                notNull = true;
            } else if (match(TokenType.NULL)) {
                notNull = false;
            } else if (match(TokenType.DEFAULT)) {
                defaultValue = parseUnary();
            } else {
                throw new ParseException("Unexpected column constraint '" + peek().getValue() + "'", peek());
            }
        }

        return new ColumnDef(colName, dataType, primaryKey, unique, notNull, defaultValue);
    }

    private Statement parseDrop() {
        expect(TokenType.DROP, "DROP");
        if (match(TokenType.DATABASE)) {
            return new Statement.DropDatabase(expectIdentifier("database name"));
        }
        if (match(TokenType.TABLE)) {
            return new Statement.DropTable(expectIdentifier("table name"));
        }
        if (match(TokenType.INDEX)) {
            return parseDropIndexBody();
        }
        throw new ParseException("Expected DATABASE, TABLE, or INDEX after DROP", peek());
    }

    private Statement parseRemove() {
        Token removeTok = expect(TokenType.REMOVE, "REMOVE");
        if (match(TokenType.DATABASE)) {
            return new Statement.DropDatabase(expectIdentifier("database name"));
        }
        if (match(TokenType.TABLE)) {
            return new Statement.DropTable(expectIdentifier("table name"));
        }
        if (match(TokenType.INDEX)) {
            return parseDropIndexBody();
        }
        if (match(TokenType.FROM)) {
            String tableName = expectIdentifier("table name");
            Expression where = match(TokenType.WHERE) ? parseExpression() : null;
            return new Statement.Delete(tableName, where);
        }
        String hintTarget = check(TokenType.IDENTIFIER) ? peek().getValue() : "<table>";
        throw new ParseException(
                "Ambiguous REMOVE statement.\n"
                        + "Use one of:\n"
                        + "  REMOVE DATABASE " + hintTarget + ";\n"
                        + "  REMOVE TABLE " + hintTarget + ";\n"
                        + "  REMOVE FROM " + hintTarget + " WHERE <condition>;",
                removeTok
        );
    }

    private Statement.DropIndex parseDropIndexBody() {
        String indexName = expectIdentifier("index name");
        String tableName = null;
        if (match(TokenType.ON)) {
            tableName = expectIdentifier("table name");
        }
        return new Statement.DropIndex(indexName, tableName);
    }

    private Statement parseShow() {
        expect(TokenType.SHOW, "SHOW");
        if (match(TokenType.DATABASES)) {
            return new Statement.ShowDatabases();
        }
        if (match(TokenType.TABLES)) {
            return new Statement.ShowTables();
        }
        if (match(TokenType.HISTORY)) {
            return new Statement.ShowHistory();
        }
        if (match(TokenType.INDEXES)) {
            expect(TokenType.FROM, "FROM");
            return new Statement.ShowIndexes(expectIdentifier("table name"));
        }
        if (match(TokenType.TABLE)) {
            expect(TokenType.STATUS, "STATUS");
            return new Statement.ShowTableStatus();
        }
        throw new ParseException("Expected DATABASES, TABLES, HISTORY, INDEXES, or TABLE STATUS after SHOW", peek());
    }

    private Statement parseCountRows() {
        expect(TokenType.COUNT, "COUNT");
        // Support both native 'COUNT <table>;' and SQL-inspired 'COUNT ROWS IN <table>;'
        if (match(TokenType.ROWS)) {
            expect(TokenType.IN, "IN");
        }
        return new Statement.CountRows(expectIdentifier("table name"));
    }

    private Statement parseUndo() {
        expect(TokenType.UNDO, "UNDO");
        if (match(TokenType.LAST)) {
            return new Statement.Undo(null);
        }
        Token numTok = expect(TokenType.NUMBER, "LAST or operation ID");
        try {
            long id = Long.parseLong(numTok.getValue());
            return new Statement.Undo(id);
        } catch (NumberFormatException e) {
            throw new ParseException("Invalid operation ID '" + numTok.getValue() + "'", numTok);
        }
    }

    private Statement.Insert parseInsert() {
        expect(TokenType.INSERT, "INSERT");
        expect(TokenType.INTO, "INTO");
        return parseInsertBody();
    }

    private Statement.Insert parseAdd() {
        expect(TokenType.ADD, "ADD");
        expect(TokenType.TO, "TO");
        return parseInsertBody();
    }

    private Statement.Insert parseInsertBody() {
        String tableName = expectIdentifier("table name");

        List<String> columns = new ArrayList<>();
        if (match(TokenType.LEFT_PAREN)) {
            do {
                columns.add(expectIdentifier("column name"));
            } while (match(TokenType.COMMA));
            expect(TokenType.RIGHT_PAREN, ")");
        }

        expect(TokenType.VALUES, "VALUES");
        List<List<Expression>> rows = new ArrayList<>();
        do {
            expect(TokenType.LEFT_PAREN, "(");
            List<Expression> values = new ArrayList<>();
            do {
                values.add(parseExpression());
            } while (match(TokenType.COMMA));
            expect(TokenType.RIGHT_PAREN, ")");
            rows.add(values);
        } while (match(TokenType.COMMA));

        return new Statement.Insert(tableName, columns, rows);
    }

    private Statement.Select parseSelect() {
        expect(TokenType.SELECT, "SELECT");
        return parseQueryBody(TokenType.FROM, "FROM");
    }

    private Statement.Select parseFind() {
        expect(TokenType.FIND, "FIND");
        return parseQueryBody(TokenType.IN, "IN");
    }

    private Statement.Select parseQueryBody(TokenType sourceKeyword, String sourceLabel) {
        boolean distinct = match(TokenType.DISTINCT);

        List<SelectItem> items = new ArrayList<>();
        do {
            items.add(parseSelectItem());
        } while (match(TokenType.COMMA));

        String tableName = null;
        String tableAlias = null;
        List<JoinClause> joins = new ArrayList<>();
        if (match(sourceKeyword)) {
            tableName = expectIdentifier("table name");
            tableAlias = parseOptionalAlias();
            while (checkJoinStart()) {
                joins.add(parseJoinClause());
            }
        } else if (sourceKeyword == TokenType.IN && check(TokenType.FROM)) {
            throw new ParseException("Use 'IN <table>' with FIND (e.g. FIND ALL IN tracks;), or use SELECT ... FROM.", peek());
        }

        Expression where = match(TokenType.WHERE) ? parseExpression() : null;

        List<Expression> groupBy = new ArrayList<>();
        if (match(TokenType.GROUP)) {
            expect(TokenType.BY, "BY");
            do {
                groupBy.add(parseExpression());
            } while (match(TokenType.COMMA));
        }

        Expression having = match(TokenType.HAVING) ? parseExpression() : null;

        List<OrderByItem> orderBy = new ArrayList<>();
        if (match(TokenType.ORDER) || match(TokenType.SORT)) {
            expect(TokenType.BY, "BY");
            do {
                Expression expr = parseExpression();
                boolean asc = true;
                if (match(TokenType.ASC)) {
                    asc = true;
                } else if (match(TokenType.DESC)) {
                    asc = false;
                }
                orderBy.add(new OrderByItem(expr, asc));
            } while (match(TokenType.COMMA));
        }

        Integer limit = null;
        if (match(TokenType.LIMIT)) {
            limit = expectNonNegativeInt("LIMIT value");
        }

        Integer offset = null;
        if (match(TokenType.OFFSET)) {
            offset = expectNonNegativeInt("OFFSET value");
        }

        return new Statement.Select(distinct, items, tableName, tableAlias, joins, where, groupBy, having, orderBy, limit, offset);
    }

    private SelectItem parseSelectItem() {
        if (match(TokenType.MULTIPLY) || match(TokenType.ALL)) {
            return SelectItem.star();
        }
        if (check(TokenType.IDENTIFIER) && peekAt(1).getType() == TokenType.DOT && peekAt(2).getType() == TokenType.MULTIPLY) {
            String table = advance().getValue();
            advance(); // .
            advance(); // *
            return SelectItem.tableStar(table);
        }
        Expression expr = parseExpression();
        String alias = null;
        if (match(TokenType.AS)) {
            alias = expectIdentifier("alias");
        } else if (check(TokenType.IDENTIFIER)) {
            alias = advance().getValue();
        }
        return SelectItem.expr(expr, alias);
    }

    private boolean checkJoinStart() {
        return check(TokenType.JOIN) || check(TokenType.INNER) || check(TokenType.LEFT) || check(TokenType.RIGHT);
    }

    private JoinClause parseJoinClause() {
        JoinType type = JoinType.INNER;
        if (match(TokenType.INNER)) {
            type = JoinType.INNER;
        } else if (match(TokenType.LEFT)) {
            type = JoinType.LEFT;
        } else if (match(TokenType.RIGHT)) {
            type = JoinType.RIGHT;
        }
        expect(TokenType.JOIN, "JOIN");
        String table = expectIdentifier("joined table name");
        String alias = parseOptionalAlias();
        expect(TokenType.ON, "ON");
        Expression on = parseExpression();
        return new JoinClause(type, table, alias, on);
    }

    private String parseOptionalAlias() {
        if (match(TokenType.AS)) {
            return expectIdentifier("table alias");
        }
        if (check(TokenType.IDENTIFIER)) {
            return advance().getValue();
        }
        return null;
    }

    private Statement.Update parseUpdate() {
        advance(); // UPDATE or CHANGE
        String tableName = expectIdentifier("table name");
        expect(TokenType.SET, "SET");

        List<Assignment> assignments = new ArrayList<>();
        do {
            String col = expectIdentifier("column name");
            expect(TokenType.EQUALS, "=");
            Expression val = parseExpression();
            assignments.add(new Assignment(col, val));
        } while (match(TokenType.COMMA));

        Expression where = match(TokenType.WHERE) ? parseExpression() : null;
        return new Statement.Update(tableName, assignments, where);
    }

    private Statement.Delete parseDelete() {
        expect(TokenType.DELETE, "DELETE");
        expect(TokenType.FROM, "FROM");
        String tableName = expectIdentifier("table name");
        Expression where = match(TokenType.WHERE) ? parseExpression() : null;
        return new Statement.Delete(tableName, where);
    }

    // ---- Expression Parsing (Precedence Climbing) ----

    public Expression parseExpression() {
        expressionDepth++;
        if (expressionDepth > limits.maxExpressionDepth()) {
            expressionDepth--;
            throw new ParseException("Expression nesting depth exceeds limit (" + limits.maxExpressionDepth() + ")", peek());
        }
        try {
            return parseOr();
        } finally {
            expressionDepth--;
        }
    }

    private Expression parseOr() {
        Expression left = parseAnd();
        while (match(TokenType.OR)) {
            left = new Expression.Binary(left, "OR", parseAnd());
        }
        return left;
    }

    private Expression parseAnd() {
        Expression left = parseNot();
        while (match(TokenType.AND)) {
            left = new Expression.Binary(left, "AND", parseNot());
        }
        return left;
    }

    private Expression parseNot() {
        if (match(TokenType.NOT)) {
            return new Expression.Unary("NOT", parseNot());
        }
        return parseComparison();
    }

    private Expression parseComparison() {
        Expression left = parseAdditive();

        if (match(TokenType.IS)) {
            boolean negated = match(TokenType.NOT);
            expect(TokenType.NULL, "NULL");
            return new Expression.IsNull(left, negated);
        }

        boolean negated = false;
        if (check(TokenType.NOT) && (peekAt(1).getType() == TokenType.LIKE
                || peekAt(1).getType() == TokenType.BETWEEN
                || peekAt(1).getType() == TokenType.IN)) {
            advance();
            negated = true;
        }

        if (match(TokenType.LIKE)) {
            Expression right = parseAdditive();
            return new Expression.Binary(left, negated ? "NOT LIKE" : "LIKE", right);
        }
        if (match(TokenType.BETWEEN)) {
            Expression low = parseAdditive();
            expect(TokenType.AND, "AND");
            Expression high = parseAdditive();
            return new Expression.Between(left, low, high, negated);
        }
        if ((negated || peekAt(1).getType() == TokenType.LEFT_PAREN) && match(TokenType.IN)) {
            expect(TokenType.LEFT_PAREN, "(");
            List<Expression> values = new ArrayList<>();
            do {
                if (values.size() >= limits.maxInListSize()) {
                    throw new ParseException("IN list exceeds maximum allowed size (" + limits.maxInListSize() + ")", peek());
                }
                values.add(parseExpression());
            } while (match(TokenType.COMMA));
            expect(TokenType.RIGHT_PAREN, ")");
            return new Expression.InList(left, values, negated);
        }
        if (negated) {
            throw new ParseException("Unexpected NOT operator", peek());
        }

        if (match(TokenType.EQUALS)) {
            return new Expression.Binary(left, "=", parseAdditive());
        }
        if (match(TokenType.NOT_EQUALS)) {
            return new Expression.Binary(left, "!=", parseAdditive());
        }
        if (match(TokenType.LESS_THAN)) {
            return new Expression.Binary(left, "<", parseAdditive());
        }
        if (match(TokenType.LESS_THAN_OR_EQUAL)) {
            return new Expression.Binary(left, "<=", parseAdditive());
        }
        if (match(TokenType.GREATER_THAN)) {
            return new Expression.Binary(left, ">", parseAdditive());
        }
        if (match(TokenType.GREATER_THAN_OR_EQUAL)) {
            return new Expression.Binary(left, ">=", parseAdditive());
        }

        return left;
    }

    private Expression parseAdditive() {
        Expression left = parseMultiplicative();
        while (check(TokenType.PLUS) || check(TokenType.MINUS)) {
            String op = advance().getValue();
            left = new Expression.Binary(left, op, parseMultiplicative());
        }
        return left;
    }

    private Expression parseMultiplicative() {
        Expression left = parseUnary();
        while (check(TokenType.MULTIPLY) || check(TokenType.DIVIDE) || check(TokenType.MODULO)) {
            String op = advance().getValue();
            left = new Expression.Binary(left, op, parseUnary());
        }
        return left;
    }

    private Expression parseUnary() {
        if (match(TokenType.MINUS)) {
            return new Expression.Unary("-", parseUnary());
        }
        if (match(TokenType.PLUS)) {
            return parseUnary();
        }
        return parsePrimary();
    }

    private Expression parsePrimary() {
        Token tok = peek();
        return switch (tok.getType()) {
            case NUMBER -> {
                advance();
                yield new Expression.Literal(parseNumericLiteral(tok));
            }
            case STRING -> {
                advance();
                yield new Expression.Literal(tok.getValue());
            }
            case TRUE -> {
                advance();
                yield new Expression.Literal(Boolean.TRUE);
            }
            case FALSE -> {
                advance();
                yield new Expression.Literal(Boolean.FALSE);
            }
            case NULL -> {
                advance();
                yield new Expression.Literal(null);
            }
            case LEFT_PAREN -> {
                advance();
                Expression expr = parseExpression();
                expect(TokenType.RIGHT_PAREN, ")");
                yield expr;
            }
            case COUNT, SUM, AVG, MIN, MAX -> parseFunctionCall(advance().getValue().toUpperCase(Locale.ROOT));
            case IDENTIFIER -> {
                String name = advance().getValue();
                if (check(TokenType.LEFT_PAREN)) {
                    yield parseFunctionCall(name.toUpperCase(Locale.ROOT));
                }
                if (match(TokenType.DOT)) {
                    String col = expectIdentifier("column name");
                    yield new Expression.ColumnRef(name, col);
                }
                yield new Expression.ColumnRef(null, name);
            }
            default -> throw new ParseException("Expected expression, found '" + tok.getValue() + "'", tok);
        };
    }

    private Expression.FunctionCall parseFunctionCall(String name) {
        expect(TokenType.LEFT_PAREN, "(");
        if (match(TokenType.MULTIPLY)) {
            expect(TokenType.RIGHT_PAREN, ")");
            return new Expression.FunctionCall(name, List.of(), true);
        }
        List<Expression> args = new ArrayList<>();
        if (!check(TokenType.RIGHT_PAREN)) {
            do {
                args.add(parseExpression());
            } while (match(TokenType.COMMA));
        }
        expect(TokenType.RIGHT_PAREN, ")");
        return new Expression.FunctionCall(name, args, false);
    }

    private Object parseNumericLiteral(Token tok) {
        String raw = tok.getValue();
        try {
            if (raw.contains(".")) {
                return Double.parseDouble(raw);
            }
            long asLong = Long.parseLong(raw);
            if (asLong >= Integer.MIN_VALUE && asLong <= Integer.MAX_VALUE) {
                return (int) asLong;
            }
            return asLong;
        } catch (NumberFormatException e) {
            throw new ParseException("Numeric literal out of range: " + raw, tok);
        }
    }

    // ---- Token Helpers ----

    private Integer expectNonNegativeInt(String label) {
        Token tok = expect(TokenType.NUMBER, label);
        try {
            int val = Integer.parseInt(tok.getValue());
            if (val < 0) {
                throw new ParseException(label + " must be non-negative", tok);
            }
            return val;
        } catch (NumberFormatException e) {
            throw new ParseException("Invalid integer for " + label + ": " + tok.getValue(), tok);
        }
    }

    private String expectIdentifier(String label) {
        Token tok = peek();
        if (tok.getType() == TokenType.IDENTIFIER) {
            return advance().getValue();
        }
        throw new ParseException("Expected " + label + ", found '" + tok.getValue() + "'", tok);
    }

    private Token expect(TokenType type, String expectedText) {
        if (check(type)) {
            return advance();
        }
        throw new ParseException("Expected " + expectedText + ", found '" + peek().getValue() + "'", peek());
    }

    private boolean match(TokenType type) {
        if (check(type)) {
            advance();
            return true;
        }
        return false;
    }

    private boolean check(TokenType type) {
        return peek().getType() == type;
    }

    private Token advance() {
        Token tok = tokens.get(current);
        if (current < tokens.size() - 1) {
            current++;
        }
        return tok;
    }

    private Token peek() {
        return tokens.get(current);
    }

    private Token peekAt(int offset) {
        int idx = Math.min(current + offset, tokens.size() - 1);
        return tokens.get(idx);
    }
}
