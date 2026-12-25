package com.filza.semantic;

import com.filza.catalog.Catalog;
import com.filza.catalog.ColumnMetadata;
import com.filza.catalog.DataType;
import com.filza.catalog.DatabaseMetadata;
import com.filza.catalog.TableMetadata;
import com.filza.sql.ast.Expression;
import com.filza.sql.ast.Statement;
import com.filza.sql.parser.ErrorSuggester;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Validates parsed FSQL statements against the current {@link Catalog} state.
 */
public class SemanticAnalyzer {

    private final Catalog catalog;

    public SemanticAnalyzer(Catalog catalog) {
        this.catalog = catalog;
    }

    public void validate(Statement statement) {
        validate(statement, false);
    }

    private void validate(Statement statement, boolean insidePreview) {
        switch (statement) {
            case Statement.CreateDatabase cd -> {
                if (catalog.findDatabase(cd.name()).isPresent()) {
                    throw new SemanticException("Database '" + cd.name() + "' already exists");
                }
            }
            case Statement.DropDatabase dd -> requireDb(dd.name());
            case Statement.UseDatabase ud -> requireDb(ud.name());
            case Statement.CloseDatabase ignored -> { }
            case Statement.CreateTable ct -> validateCreateTable(ct);
            case Statement.DropTable dt -> requireTableInCurrentDb(dt.tableName());
            case Statement.DescribeTable d -> requireTableInCurrentDb(d.tableName());
            case Statement.CountRows cr -> requireTableInCurrentDb(cr.tableName());
            case Statement.AnalyzeTable at -> requireTableInCurrentDb(at.tableName());
            case Statement.ReindexTable rt -> requireTableInCurrentDb(rt.tableName());
            case Statement.CheckDatabase ignored -> { }
            case Statement.ShowIndexes si -> requireTableInCurrentDb(si.tableName());
            case Statement.CreateIndex ci -> validateCreateIndex(ci);
            case Statement.DropIndex di -> validateDropIndex(di);
            case Statement.Insert ins -> validateInsert(ins);
            case Statement.Select sel -> validateSelect(sel);
            case Statement.Update upd -> validateUpdate(upd);
            case Statement.Delete del -> validateDelete(del, insidePreview);
            case Statement.Preview p -> validate(p.target(), true);
            case Statement.Explain e -> validate(e.target(), false);
            case Statement.Profile p -> validate(p.target(), false);
            case Statement.ShowDatabases ignored -> { }
            case Statement.ShowTables ignored -> { }
            case Statement.ShowTableStatus ignored -> { }
            case Statement.BeginTransaction ignored -> { }
            case Statement.Commit ignored -> { }
            case Statement.Rollback ignored -> { }
            case Statement.ShowHistory ignored -> { }
            case Statement.Undo ignored -> { }
        }
    }

    private void validateDelete(Statement.Delete del, boolean insidePreview) {
        TableMetadata table = requireTableInCurrentDb(del.tableName());
        if (!insidePreview && del.where() == null) {
            throw new SemanticException(
                    "Missing WHERE condition.\n"
                            + "You wrote: REMOVE FROM " + table.getName() + ";\n"
                            + "This would remove every record in '" + table.getName() + "'.\n"
                            + "Use 'PREVIEW REMOVE FROM " + table.getName() + ";' to inspect affected records first,\n"
                            + "or add a WHERE condition (e.g. WHERE id = 1, or WHERE 1 = 1 to remove all rows)."
            );
        }
    }

    private void validateCreateTable(Statement.CreateTable ct) {
        DatabaseMetadata db = requireCurrentDb();
        if (db.findTable(ct.tableName()).isPresent()) {
            throw new SemanticException("Table '" + ct.tableName() + "' already exists in database '" + db.getName() + "'");
        }
        Set<String> seenCols = new HashSet<>();
        int pkCount = 0;
        for (Statement.ColumnDef col : ct.columns()) {
            String lower = col.name().toLowerCase(Locale.ROOT);
            if (!seenCols.add(lower)) {
                throw new SemanticException("Duplicate column name '" + col.name() + "' in table '" + ct.tableName() + "'");
            }
            DataType type = resolveDataType(col.dataType());
            if (col.primaryKey()) {
                pkCount++;
                if (pkCount > 1) {
                    throw new SemanticException("Table '" + ct.tableName() + "' cannot define more than one PRIMARY KEY column");
                }
            }
            if (col.defaultValue() != null) {
                if (!(col.defaultValue() instanceof Expression.Literal lit)) {
                    throw new SemanticException("DEFAULT value for column '" + col.name() + "' must be a literal");
                }
                if (lit.value() == null && (col.notNull() || col.primaryKey())) {
                    throw new SemanticException("NOT NULL / PRIMARY KEY column '" + col.name() + "' cannot default to NULL");
                }
                if (lit.value() != null) {
                    try {
                        type.coerce(lit.value(), col.name());
                    } catch (RuntimeException e) {
                        throw new SemanticException("Invalid DEFAULT value for column '" + col.name() + "': " + e.getMessage());
                    }
                }
            }
        }
    }

    private void validateCreateIndex(Statement.CreateIndex ci) {
        TableMetadata table = requireTableInCurrentDb(ci.tableName());
        if (table.findColumnIndex(ci.columnName()).isEmpty()) {
            throw new SemanticException("Column '" + ci.columnName() + "' does not exist in table '" + table.getName() + "'");
        }
        if (table.findIndex(ci.indexName()).isPresent()) {
            throw new SemanticException("Index '" + ci.indexName() + "' already exists on table '" + table.getName() + "'");
        }
    }

    private void validateDropIndex(Statement.DropIndex di) {
        DatabaseMetadata db = requireCurrentDb();
        if (di.tableName() != null) {
            TableMetadata table = db.findTable(di.tableName())
                    .orElseThrow(() -> new SemanticException("Table '" + di.tableName() + "' does not exist"));
            if (table.findIndex(di.indexName()).isEmpty()) {
                throw new SemanticException("Index '" + di.indexName() + "' does not exist on table '" + table.getName() + "'");
            }
            return;
        }
        boolean found = db.getTables().stream().anyMatch(t -> t.findIndex(di.indexName()).isPresent());
        if (!found) {
            throw new SemanticException("Index '" + di.indexName() + "' does not exist in database '" + db.getName() + "'");
        }
    }

    private void validateInsert(Statement.Insert ins) {
        TableMetadata table = requireTableInCurrentDb(ins.tableName());
        int expectedCount;
        if (ins.columns().isEmpty()) {
            expectedCount = table.getColumns().size();
        } else {
            Set<String> seen = new HashSet<>();
            for (String colName : ins.columns()) {
                if (!seen.add(colName.toLowerCase(Locale.ROOT))) {
                    throw new SemanticException("Duplicate column '" + colName + "' in INSERT column list");
                }
                if (table.findColumnIndex(colName).isEmpty()) {
                    throw new SemanticException("Column '" + colName + "' does not exist in table '" + table.getName() + "'");
                }
            }
            expectedCount = ins.columns().size();
        }
        for (int i = 0; i < ins.rows().size(); i++) {
            List<Expression> row = ins.rows().get(i);
            if (row.size() != expectedCount) {
                throw new SemanticException("INSERT row " + (i + 1) + " has " + row.size()
                        + " value(s), expected " + expectedCount);
            }
        }
    }

    private void validateSelect(Statement.Select sel) {
        if (sel.tableName() != null) {
            DatabaseMetadata db = requireCurrentDb();
            requireTableInCurrentDb(sel.tableName());
            for (Statement.JoinClause join : sel.joins()) {
                db.findTable(join.tableName())
                        .orElseThrow(() -> new SemanticException(buildMissingTableMessage(db, join.tableName())));
            }
        }
        if (sel.having() != null && sel.groupBy().isEmpty() && !containsAggregate(sel)) {
            throw new SemanticException("HAVING requires GROUP BY or an aggregate function");
        }
    }

    private void validateUpdate(Statement.Update upd) {
        TableMetadata table = requireTableInCurrentDb(upd.tableName());
        Set<String> seen = new HashSet<>();
        for (Statement.Assignment assignment : upd.assignments()) {
            String lower = assignment.columnName().toLowerCase(Locale.ROOT);
            if (!seen.add(lower)) {
                throw new SemanticException("Duplicate assignment to column '" + assignment.columnName() + "'");
            }
            ColumnMetadata col = table.findColumnIndex(assignment.columnName())
                    .map(idx -> table.getColumns().get(idx))
                    .orElseThrow(() -> new SemanticException("Column '" + assignment.columnName() + "' does not exist in table '" + table.getName() + "'"));
            if (assignment.value() instanceof Expression.Literal lit && lit.value() == null && !col.nullable()) {
                throw new SemanticException("Column '" + col.name() + "' cannot be set to NULL");
            }
        }
    }

    private boolean containsAggregate(Statement.Select sel) {
        for (Statement.SelectItem item : sel.items()) {
            if (item.expression() != null && exprHasAggregate(item.expression())) {
                return true;
            }
        }
        return false;
    }

    private boolean exprHasAggregate(Expression expr) {
        return switch (expr) {
            case Expression.FunctionCall fn -> Set.of("COUNT", "SUM", "AVG", "MIN", "MAX").contains(fn.name());
            case Expression.Binary b -> exprHasAggregate(b.left()) || exprHasAggregate(b.right());
            case Expression.Unary u -> exprHasAggregate(u.operand());
            default -> false;
        };
    }

    private DataType resolveDataType(String raw) {
        try {
            return DataType.fromName(raw);
        } catch (RuntimeException e) {
            throw new SemanticException(e.getMessage());
        }
    }

    private DatabaseMetadata requireDb(String name) {
        return catalog.findDatabase(name)
                .orElseThrow(() -> new SemanticException(buildMissingDatabaseMessage(name)));
    }

    private String buildMissingDatabaseMessage(String name) {
        List<String> available = catalog.getDatabases().stream().map(DatabaseMetadata::getName).toList();
        StringBuilder msg = new StringBuilder("Database '" + name + "' does not exist.");
        ErrorSuggester.suggestClosest(name, available, 2)
                .ifPresent(s -> msg.append("\nDid you mean '").append(s).append("'?"));
        if (!available.isEmpty()) {
            msg.append("\nAvailable databases:");
            for (String db : available) {
                msg.append("\n- ").append(db);
            }
        } else {
            msg.append("\nNo databases exist yet. Create one with: MAKE DATABASE ").append(name).append(";");
        }
        return msg.toString();
    }

    private DatabaseMetadata requireCurrentDb() {
        String name = catalog.getCurrentDatabaseName();
        if (name == null) {
            throw new SemanticException("No database is open. Run 'OPEN DATABASE <name>;' (or 'USE <name>;') first.");
        }
        return requireDb(name);
    }

    private TableMetadata requireTableInCurrentDb(String tableName) {
        DatabaseMetadata db = requireCurrentDb();
        return db.findTable(tableName)
                .orElseThrow(() -> new SemanticException(buildMissingTableMessage(db, tableName)));
    }

    private String buildMissingTableMessage(DatabaseMetadata db, String tableName) {
        List<String> available = db.getTables().stream().map(TableMetadata::getName).toList();
        StringBuilder msg = new StringBuilder("Table '" + tableName + "' does not exist in database '" + db.getName() + "'.");
        ErrorSuggester.suggestClosest(tableName, available, 2)
                .ifPresent(s -> msg.append("\nDid you mean '").append(s).append("'?"));
        if (!available.isEmpty()) {
            msg.append("\nAvailable tables:");
            for (String t : available) {
                msg.append("\n- ").append(t);
            }
        } else {
            msg.append("\nNo tables exist yet in '").append(db.getName()).append("'. Create one with: MAKE TABLE ").append(tableName).append(" (...);");
        }
        return msg.toString();
    }
}
