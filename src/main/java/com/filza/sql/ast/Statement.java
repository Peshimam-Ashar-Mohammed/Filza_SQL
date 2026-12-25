package com.filza.sql.ast;

import java.util.List;

/**
 * Root sealed type for all FSQL statement AST nodes.
 * Parsing produces these immutable records without executing any database operations.
 */
public sealed interface Statement permits
        Statement.CreateDatabase,
        Statement.DropDatabase,
        Statement.UseDatabase,
        Statement.CloseDatabase,
        Statement.ShowDatabases,
        Statement.ShowTables,
        Statement.ShowTableStatus,
        Statement.ShowIndexes,
        Statement.DescribeTable,
        Statement.CountRows,
        Statement.CreateTable,
        Statement.DropTable,
        Statement.CreateIndex,
        Statement.DropIndex,
        Statement.Insert,
        Statement.Select,
        Statement.Update,
        Statement.Delete,
        Statement.BeginTransaction,
        Statement.Commit,
        Statement.Rollback,
        Statement.Preview,
        Statement.ShowHistory,
        Statement.Undo,
        Statement.Explain,
        Statement.Profile,
        Statement.AnalyzeTable,
        Statement.CheckDatabase,
        Statement.ReindexTable {

    enum JoinType { INNER, LEFT, RIGHT }

    record ColumnDef(
            String name,
            String dataType,
            boolean primaryKey,
            boolean unique,
            boolean notNull,
            Expression defaultValue
    ) {
    }

    record SelectItem(Expression expression, String alias, boolean wildcard, String wildcardTable) {
        public static SelectItem star() {
            return new SelectItem(null, null, true, null);
        }

        public static SelectItem tableStar(String table) {
            return new SelectItem(null, null, true, table);
        }

        public static SelectItem expr(Expression expr, String alias) {
            return new SelectItem(expr, alias, false, null);
        }
    }

    record JoinClause(JoinType type, String tableName, String alias, Expression on) {
    }

    record OrderByItem(Expression expression, boolean ascending) {
    }

    record Assignment(String columnName, Expression value) {
    }

    record CreateDatabase(String name) implements Statement {
    }

    record DropDatabase(String name) implements Statement {
    }

    record UseDatabase(String name) implements Statement {
    }

    record CloseDatabase() implements Statement {
    }

    record ShowDatabases() implements Statement {
    }

    record ShowTables() implements Statement {
    }

    record ShowTableStatus() implements Statement {
    }

    record ShowIndexes(String tableName) implements Statement {
    }

    record DescribeTable(String tableName) implements Statement {
    }

    record CountRows(String tableName) implements Statement {
    }

    record CreateTable(String tableName, List<ColumnDef> columns) implements Statement {
        public CreateTable {
            columns = List.copyOf(columns);
        }
    }

    record DropTable(String tableName) implements Statement {
    }

    record CreateIndex(String indexName, String tableName, String columnName, boolean unique) implements Statement {
    }

    record DropIndex(String indexName, String tableName) implements Statement {
    }

    record Insert(String tableName, List<String> columns, List<List<Expression>> rows) implements Statement {
        public Insert {
            columns = columns == null ? List.of() : List.copyOf(columns);
            rows = rows.stream().map(List::copyOf).toList();
        }
    }

    record Select(
            boolean distinct,
            List<SelectItem> items,
            String tableName,
            String tableAlias,
            List<JoinClause> joins,
            Expression where,
            List<Expression> groupBy,
            Expression having,
            List<OrderByItem> orderBy,
            Integer limit,
            Integer offset
    ) implements Statement {
        public Select {
            items = List.copyOf(items);
            joins = List.copyOf(joins);
            groupBy = List.copyOf(groupBy);
            orderBy = List.copyOf(orderBy);
        }
    }

    record Update(String tableName, List<Assignment> assignments, Expression where) implements Statement {
        public Update {
            assignments = List.copyOf(assignments);
        }
    }

    record Delete(String tableName, Expression where) implements Statement {
    }

    record BeginTransaction() implements Statement {
    }

    record Commit() implements Statement {
    }

    record Rollback() implements Statement {
    }

    record Preview(Statement target) implements Statement {
    }

    record ShowHistory() implements Statement {
    }

    /** {@code operationId == null} represents {@code UNDO LAST}. */
    record Undo(Long operationId) implements Statement {
    }

    record Explain(Statement target) implements Statement {
    }

    record Profile(Statement target) implements Statement {
    }

    record AnalyzeTable(String tableName) implements Statement {
    }

    /** Strictly read-only integrity check across catalog, tables, and indexes. */
    record CheckDatabase() implements Statement {
    }

    /** Explicitly rebuilds all B+ tree indexes for a table from its persisted rows. */
    record ReindexTable(String tableName) implements Statement {
    }
}
