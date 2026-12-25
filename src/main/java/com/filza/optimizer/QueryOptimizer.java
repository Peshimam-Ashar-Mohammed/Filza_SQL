package com.filza.optimizer;

import com.filza.catalog.IndexMetadata;
import com.filza.catalog.TableMetadata;
import com.filza.planner.QueryPlan;
import com.filza.sql.ast.Expression;
import com.filza.sql.ast.Statement;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Selects real execution plans (including B+ tree index scans vs sequential table scans)
 * using catalog indexes and table statistics from {@code ANALYZE TABLE}.
 */
public class QueryOptimizer {

    public record IndexLookup(
            IndexMetadata index,
            Object lowKey,
            boolean lowInclusive,
            Object highKey,
            boolean highInclusive,
            boolean exact
    ) {
        public String describe() {
            if (exact) {
                return index.columnName() + " = " + lowKey;
            }
            StringBuilder sb = new StringBuilder();
            if (lowKey != null) {
                sb.append(index.columnName()).append(lowInclusive ? " >= " : " > ").append(lowKey);
            }
            if (lowKey != null && highKey != null) {
                sb.append(" AND ");
            }
            if (highKey != null) {
                sb.append(index.columnName()).append(highInclusive ? " <= " : " < ").append(highKey);
            }
            return sb.toString();
        }
    }

    public Optional<IndexLookup> findIndexLookup(TableMetadata table, Expression where) {
        return findIndexLookup(table, table.getName(), where);
    }

    public Optional<IndexLookup> findIndexLookup(TableMetadata table, String tableAlias, Expression where) {
        if (where == null || table.getIndexes().isEmpty()) {
            return Optional.empty();
        }
        return matchPredicate(table, tableAlias, where);
    }

    private Optional<IndexLookup> matchPredicate(TableMetadata table, String tableAlias, Expression expr) {
        if (expr instanceof Expression.Binary b) {
            if ("AND".equals(b.operator())) {
                Optional<IndexLookup> left = matchPredicate(table, tableAlias, b.left());
                if (left.isPresent()) {
                    return left;
                }
                return matchPredicate(table, tableAlias, b.right());
            }
            if (b.left() instanceof Expression.ColumnRef colRef && b.right() instanceof Expression.Literal lit && lit.value() != null) {
                if (matchesTargetTable(colRef, table, tableAlias)) {
                    return lookupForComparison(table, colRef.column(), b.operator(), lit.value());
                }
                return Optional.empty();
            }
            if (b.right() instanceof Expression.ColumnRef colRef && b.left() instanceof Expression.Literal lit && lit.value() != null) {
                if (matchesTargetTable(colRef, table, tableAlias)) {
                    return lookupForComparison(table, colRef.column(), flipOperator(b.operator()), lit.value());
                }
                return Optional.empty();
            }
        }
        if (expr instanceof Expression.Between bw && !bw.negated()
                && bw.operand() instanceof Expression.ColumnRef colRef
                && matchesTargetTable(colRef, table, tableAlias)
                && bw.low() instanceof Expression.Literal lowLit && lowLit.value() != null
                && bw.high() instanceof Expression.Literal highLit && highLit.value() != null) {
            Optional<IndexMetadata> idx = table.findIndexForColumn(colRef.column());
            if (idx.isPresent()) {
                return Optional.of(new IndexLookup(idx.get(), lowLit.value(), true, highLit.value(), true, false));
            }
        }
        return Optional.empty();
    }

    private boolean matchesTargetTable(Expression.ColumnRef ref, TableMetadata table, String tableAlias) {
        if (ref.table() == null) {
            return true;
        }
        return ref.table().equalsIgnoreCase(table.getName())
                || (tableAlias != null && ref.table().equalsIgnoreCase(tableAlias));
    }

    private Optional<IndexLookup> lookupForComparison(TableMetadata table, String colName, String op, Object value) {
        Optional<IndexMetadata> idx = table.findIndexForColumn(colName);
        if (idx.isEmpty()) {
            return Optional.empty();
        }
        return switch (op) {
            case "=" -> Optional.of(new IndexLookup(idx.get(), value, true, value, true, true));
            case ">" -> Optional.of(new IndexLookup(idx.get(), value, false, null, false, false));
            case ">=" -> Optional.of(new IndexLookup(idx.get(), value, true, null, false, false));
            case "<" -> Optional.of(new IndexLookup(idx.get(), null, false, value, false, false));
            case "<=" -> Optional.of(new IndexLookup(idx.get(), null, false, value, true, false));
            default -> Optional.empty();
        };
    }

    private String flipOperator(String op) {
        return switch (op) {
            case "<" -> ">";
            case "<=" -> ">=";
            case ">" -> "<";
            case ">=" -> "<=";
            default -> op;
        };
    }

    public QueryPlan planSelect(TableMetadata table, Statement.Select sel) {
        long estRows = Math.max(1L, table.getEstimatedRowCount());
        Optional<IndexLookup> idxLookup = findIndexLookup(table, sel.tableAlias(), sel.where());

        QueryPlan current;
        if (idxLookup.isPresent()) {
            IndexLookup lookup = idxLookup.get();
            long outRows = lookup.exact() ? 1L : Math.max(1L, estRows / 4);
            double cost = Math.max(1.0, Math.log(estRows + 1) * 1.5);
            current = new QueryPlan(
                    "IndexScan",
                    table.getName() + " using " + lookup.index().name() + " [" + lookup.describe() + "]",
                    cost,
                    outRows,
                    lookup.index().name(),
                    List.of()
            );
        } else {
            current = new QueryPlan(
                    "SeqScan",
                    table.getName(),
                    estRows,
                    estRows,
                    null,
                    List.of()
            );
        }

        if (sel.where() != null) {
            long outRows = idxLookup.isPresent() ? current.estimatedRows() : Math.max(1L, estRows / 3);
            current = new QueryPlan("Filter", "WHERE predicate", current.estimatedCost() + outRows * 0.1, outRows, null, List.of(current));
        }
        if (!sel.joins().isEmpty()) {
            for (Statement.JoinClause join : sel.joins()) {
                current = new QueryPlan("NestedLoopJoin", join.type() + " JOIN " + join.tableName(),
                        current.estimatedCost() * 2.0 + 10.0, current.estimatedRows(), null, List.of(current));
            }
        }
        if (!sel.groupBy().isEmpty() || containsAggregate(sel)) {
            current = new QueryPlan("Aggregate", sel.groupBy().isEmpty() ? "global" : "GROUP BY",
                    current.estimatedCost() + current.estimatedRows() * 0.2,
                    sel.groupBy().isEmpty() ? 1L : Math.max(1L, current.estimatedRows() / 2),
                    null, List.of(current));
        }
        if (sel.having() != null) {
            current = new QueryPlan("HavingFilter", "HAVING predicate", current.estimatedCost() + 1.0,
                    Math.max(1L, current.estimatedRows() / 2), null, List.of(current));
        }
        current = new QueryPlan("Project", sel.items().size() + " item(s)", current.estimatedCost() + 0.5,
                current.estimatedRows(), null, List.of(current));
        if (sel.distinct()) {
            current = new QueryPlan("Distinct", "deduplicate", current.estimatedCost() + current.estimatedRows() * 0.1,
                    current.estimatedRows(), null, List.of(current));
        }
        if (!sel.orderBy().isEmpty()) {
            double sortCost = current.estimatedRows() * Math.max(1.0, Math.log(current.estimatedRows() + 1));
            current = new QueryPlan("Sort", sel.orderBy().size() + " key(s)", current.estimatedCost() + sortCost,
                    current.estimatedRows(), null, List.of(current));
        }
        if (sel.limit() != null || sel.offset() != null) {
            long limited = sel.limit() != null ? Math.min(current.estimatedRows(), sel.limit()) : current.estimatedRows();
            current = new QueryPlan("Limit", "limit=" + sel.limit() + ", offset=" + sel.offset(),
                    current.estimatedCost() + 0.1, limited, null, List.of(current));
        }
        return current;
    }

    public boolean containsAggregate(Statement.Select sel) {
        for (Statement.SelectItem item : sel.items()) {
            if (item.expression() != null && hasAggregate(item.expression())) {
                return true;
            }
        }
        return false;
    }

    private boolean hasAggregate(Expression expr) {
        return switch (expr) {
            case Expression.FunctionCall fn -> isAggregateName(fn.name());
            case Expression.Binary b -> hasAggregate(b.left()) || hasAggregate(b.right());
            case Expression.Unary u -> hasAggregate(u.operand());
            default -> false;
        };
    }

    public static boolean isAggregateName(String name) {
        return switch (name.toUpperCase(java.util.Locale.ROOT)) {
            case "COUNT", "SUM", "AVG", "MIN", "MAX" -> true;
            default -> false;
        };
    }
}
