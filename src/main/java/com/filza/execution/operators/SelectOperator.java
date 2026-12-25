package com.filza.execution.operators;

import com.filza.catalog.ColumnMetadata;
import com.filza.catalog.DataType;
import com.filza.catalog.TableMetadata;
import com.filza.execution.ExecutionException;
import com.filza.optimizer.QueryOptimizer;
import com.filza.sql.ast.Expression;
import com.filza.sql.ast.Statement;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Handles relational SELECT pipeline operators:
 * JOIN, WHERE filtering, GROUP BY / aggregates, HAVING, projection, DISTINCT, ORDER BY, LIMIT/OFFSET.
 */
public final class SelectOperator {

    private SelectOperator() {
    }

    public record SelectOutput(List<String> columns, List<Object[]> rows) {
    }

    public static SelectOutput execute(
            Statement.Select sel,
            List<RowContext> initialRows,
            Map<String, TableRows> joinTables,
            QueryOptimizer optimizer
    ) {
        return execute(sel, null, null, initialRows, joinTables, optimizer);
    }

    public static SelectOutput execute(
            Statement.Select sel,
            TableMetadata baseSchema,
            String baseAlias,
            List<RowContext> initialRows,
            Map<String, TableRows> joinTables,
            QueryOptimizer optimizer
    ) {
        List<RowContext> working = new ArrayList<>(initialRows);

        // Joins (nested loop join supporting INNER, LEFT, RIGHT)
        for (Statement.JoinClause join : sel.joins()) {
            TableRows rightData = joinTables.get(join.tableName().toLowerCase(Locale.ROOT));
            working = performJoin(working, baseSchema, baseAlias, rightData, join);
        }

        // WHERE filter
        if (sel.where() != null) {
            List<RowContext> filtered = new ArrayList<>();
            for (RowContext row : working) {
                if (ExpressionEvaluator.evaluateCondition(sel.where(), row)) {
                    filtered.add(row);
                }
            }
            working = filtered;
        }

        boolean hasAggregate = !sel.groupBy().isEmpty() || optimizer.containsAggregate(sel);
        List<String> outputColumns = resolveColumnNames(sel, working, initialRows);
        List<ProjectedRow> projected;

        if (hasAggregate) {
            projected = evaluateGrouped(sel, working, outputColumns);
        } else {
            projected = evaluateSimpleProjection(sel, working, outputColumns);
        }

        // DISTINCT
        if (sel.distinct()) {
            Set<List<Object>> seen = new LinkedHashSet<>();
            List<ProjectedRow> dedup = new ArrayList<>();
            for (ProjectedRow pr : projected) {
                if (seen.add(Arrays.asList(pr.values))) {
                    dedup.add(pr);
                }
            }
            projected = dedup;
        }

        // ORDER BY
        if (!sel.orderBy().isEmpty()) {
            projected.sort(buildComparator(sel.orderBy()));
        }

        // OFFSET & LIMIT
        int fromIndex = sel.offset() != null ? Math.min(sel.offset(), projected.size()) : 0;
        int toIndex = sel.limit() != null ? Math.min(fromIndex + sel.limit(), projected.size()) : projected.size();
        List<Object[]> finalRows = new ArrayList<>(Math.max(0, toIndex - fromIndex));
        for (int i = fromIndex; i < toIndex; i++) {
            finalRows.add(projected.get(i).values);
        }

        return new SelectOutput(outputColumns, finalRows);
    }

    public record TableRows(TableMetadata schema, List<Object[]> rows) {
    }

    private record ProjectedRow(Object[] values, RowContext ctx) {
    }

    private static List<RowContext> performJoin(
            List<RowContext> leftRows,
            TableMetadata baseSchema,
            String baseAlias,
            TableRows right,
            Statement.JoinClause join
    ) {
        String rightAlias = join.alias() != null ? join.alias() : right.schema().getName();
        List<RowContext> result = new ArrayList<>();
        boolean[] rightMatched = new boolean[right.rows().size()];
        Object[] nullRight = new Object[right.schema().getColumns().size()];

        for (RowContext left : leftRows) {
            boolean matchedAny = false;
            for (int r = 0; r < right.rows().size(); r++) {
                RowContext rightCtx = new RowContext();
                rightCtx.addTableRow(rightAlias, right.schema(), right.rows().get(r));
                RowContext combined = RowContext.combine(left, rightCtx);
                if (ExpressionEvaluator.evaluateCondition(join.on(), combined)) {
                    result.add(combined);
                    matchedAny = true;
                    rightMatched[r] = true;
                }
            }
            if (!matchedAny && join.type() == Statement.JoinType.LEFT) {
                RowContext rightCtx = new RowContext();
                rightCtx.addTableRow(rightAlias, right.schema(), nullRight);
                result.add(RowContext.combine(left, rightCtx));
            }
        }

        if (join.type() == Statement.JoinType.RIGHT) {
            RowContext emptyLeft = !leftRows.isEmpty()
                    ? emptyContextLike(leftRows.get(0))
                    : emptyContextFromSchema(baseSchema, baseAlias);
            if (emptyLeft != null) {
                for (int r = 0; r < right.rows().size(); r++) {
                    if (!rightMatched[r]) {
                        RowContext rightCtx = new RowContext();
                        rightCtx.addTableRow(rightAlias, right.schema(), right.rows().get(r));
                        result.add(RowContext.combine(emptyLeft, rightCtx));
                    }
                }
            }
        }
        return result;
    }

    private static RowContext emptyContextFromSchema(TableMetadata schema, String alias) {
        if (schema == null) {
            return null;
        }
        RowContext empty = new RowContext();
        empty.addTableRow(alias != null ? alias : schema.getName(), schema, new Object[schema.getColumns().size()]);
        return empty;
    }

    private static RowContext emptyContextLike(RowContext sample) {
        RowContext empty = new RowContext();
        TableMetadata dummy = new TableMetadata("_left",
                sample.getOrderedEntries().stream()
                        .map(e -> new ColumnMetadata(e.columnName(), DataType.TEXT, false, false, true, false, null))
                        .toList());
        Object[] nulls = new Object[dummy.getColumns().size()];
        empty.addTableRow(null, dummy, nulls);
        return empty;
    }

    private static List<String> resolveColumnNames(Statement.Select sel, List<RowContext> rows, List<RowContext> fallback) {
        List<String> names = new ArrayList<>();
        RowContext sample = !rows.isEmpty() ? rows.get(0) : (!fallback.isEmpty() ? fallback.get(0) : null);

        for (Statement.SelectItem item : sel.items()) {
            if (item.wildcard()) {
                if (sample != null) {
                    for (RowContext.Entry e : sample.getOrderedEntries()) {
                        if (item.wildcardTable() == null
                                || (e.tableAlias() != null && e.tableAlias().equalsIgnoreCase(item.wildcardTable()))) {
                            names.add(e.columnName());
                        }
                    }
                }
            } else if (item.alias() != null) {
                names.add(item.alias());
            } else {
                names.add(formatExprName(item.expression()));
            }
        }
        return names;
    }

    private static List<ProjectedRow> evaluateSimpleProjection(
            Statement.Select sel,
            List<RowContext> rows,
            List<String> outputColumns
    ) {
        List<ProjectedRow> out = new ArrayList<>(rows.size());
        for (RowContext row : rows) {
            List<Object> vals = new ArrayList<>();
            RowContext orderCtx = new RowContext();
            // Copy original columns so ORDER BY can reference non-projected columns too
            orderCtx = RowContext.combine(new RowContext(), row);

            for (Statement.SelectItem item : sel.items()) {
                if (item.wildcard()) {
                    for (RowContext.Entry e : row.getOrderedEntries()) {
                        if (item.wildcardTable() == null
                                || (e.tableAlias() != null && e.tableAlias().equalsIgnoreCase(item.wildcardTable()))) {
                            vals.add(e.value());
                        }
                    }
                } else {
                    Object v = ExpressionEvaluator.evaluate(item.expression(), row);
                    vals.add(v);
                    if (item.alias() != null) {
                        orderCtx.putAlias(item.alias(), v);
                    }
                }
            }
            out.add(new ProjectedRow(vals.toArray(), orderCtx));
        }
        return out;
    }

    private static List<ProjectedRow> evaluateGrouped(
            Statement.Select sel,
            List<RowContext> rows,
            List<String> outputColumns
    ) {
        Map<List<Object>, List<RowContext>> groups = new LinkedHashMap<>();
        if (sel.groupBy().isEmpty()) {
            groups.put(List.of(), rows);
        } else {
            for (RowContext row : rows) {
                List<Object> key = new ArrayList<>(sel.groupBy().size());
                for (Expression expr : sel.groupBy()) {
                    key.add(ExpressionEvaluator.evaluate(expr, row));
                }
                groups.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
            }
        }

        List<ProjectedRow> out = new ArrayList<>();
        for (List<RowContext> groupRows : groups.values()) {
            if (sel.having() != null) {
                Object pass = evaluateGroupExpression(sel.having(), groupRows);
                if (!Boolean.TRUE.equals(pass)) {
                    continue;
                }
            }
            Object[] vals = new Object[sel.items().size()];
            RowContext orderCtx = new RowContext();
            for (int i = 0; i < sel.items().size(); i++) {
                Statement.SelectItem item = sel.items().get(i);
                Object v = evaluateGroupExpression(item.expression(), groupRows);
                vals[i] = v;
                if (item.alias() != null) {
                    orderCtx.putAlias(item.alias(), v);
                }
                orderCtx.putAlias(outputColumns.get(i), v);
            }
            if (!groupRows.isEmpty()) {
                orderCtx = RowContext.combine(groupRows.get(0), orderCtx);
            }
            out.add(new ProjectedRow(vals, orderCtx));
        }
        return out;
    }

    private static Object evaluateGroupExpression(Expression expr, List<RowContext> groupRows) {
        return switch (expr) {
            case Expression.FunctionCall fn when QueryOptimizer.isAggregateName(fn.name()) ->
                    computeAggregate(fn, groupRows);
            case Expression.Binary b -> {
                String op = b.operator();
                Object left = evaluateGroupExpression(b.left(), groupRows);
                Object right = evaluateGroupExpression(b.right(), groupRows);
                RowContext temp = new RowContext();
                temp.putAlias("__l", left);
                temp.putAlias("__r", right);
                yield ExpressionEvaluator.evaluate(
                        new Expression.Binary(new Expression.ColumnRef(null, "__l"), op, new Expression.ColumnRef(null, "__r")),
                        temp
                );
            }
            case Expression.Unary u -> {
                Object val = evaluateGroupExpression(u.operand(), groupRows);
                RowContext temp = new RowContext();
                temp.putAlias("__u", val);
                yield ExpressionEvaluator.evaluate(new Expression.Unary(u.operator(), new Expression.ColumnRef(null, "__u")), temp);
            }
            default -> groupRows.isEmpty() ? null : ExpressionEvaluator.evaluate(expr, groupRows.get(0));
        };
    }

    private static Object computeAggregate(Expression.FunctionCall fn, List<RowContext> groupRows) {
        String name = fn.name().toUpperCase(Locale.ROOT);
        if ("COUNT".equals(name) && fn.star()) {
            return (long) groupRows.size();
        }
        if (fn.arguments().size() != 1) {
            throw new ExecutionException(name + " expects 1 argument");
        }
        Expression arg = fn.arguments().get(0);
        List<Object> values = new ArrayList<>();
        for (RowContext row : groupRows) {
            Object v = ExpressionEvaluator.evaluate(arg, row);
            if (v != null) {
                values.add(v);
            }
        }
        return switch (name) {
            case "COUNT" -> (long) values.size();
            case "SUM" -> {
                if (values.isEmpty()) yield null;
                boolean hasFloat = values.stream().anyMatch(v -> v instanceof Double);
                if (hasFloat) {
                    yield values.stream().mapToDouble(v -> ((Number) v).doubleValue()).sum();
                }
                yield values.stream().mapToLong(v -> ((Number) v).longValue()).sum();
            }
            case "AVG" -> {
                if (values.isEmpty()) yield null;
                yield values.stream().mapToDouble(v -> ((Number) v).doubleValue()).average().orElse(0.0);
            }
            case "MIN" -> values.stream().min(DataType::compareValues).orElse(null);
            case "MAX" -> values.stream().max(DataType::compareValues).orElse(null);
            default -> throw new ExecutionException("Unsupported aggregate function: " + name);
        };
    }

    private static Comparator<ProjectedRow> buildComparator(List<Statement.OrderByItem> orderBy) {
        return (a, b) -> {
            for (Statement.OrderByItem item : orderBy) {
                Object va = evaluateOrderValue(item.expression(), a.ctx);
                Object vb = evaluateOrderValue(item.expression(), b.ctx);
                int cmp = DataType.compareValues(va, vb);
                if (cmp != 0) {
                    return item.ascending() ? cmp : -cmp;
                }
            }
            return 0;
        };
    }

    private static Object evaluateOrderValue(Expression expr, RowContext ctx) {
        if (expr instanceof Expression.ColumnRef ref) {
            return ctx.resolve(ref.table(), ref.column());
        }
        return ExpressionEvaluator.evaluate(expr, ctx);
    }

    private static String formatExprName(Expression expr) {
        return switch (expr) {
            case Expression.ColumnRef ref -> ref.qualifiedName();
            case Expression.FunctionCall fn -> fn.name() + "(" + (fn.star() ? "*" : "...") + ")";
            case Expression.Literal lit -> Objects.toString(lit.value(), "NULL");
            default -> expr.toString();
        };
    }
}
