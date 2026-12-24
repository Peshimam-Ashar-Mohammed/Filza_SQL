package com.filza.execution;

import com.filza.planner.QueryPlan;

import java.util.List;

/**
 * Structured result returned by {@link QueryExecutor} to the CLI or embedded Java callers.
 */
public record QueryResult(
        List<String> columns,
        List<Object[]> rows,
        String message,
        long affectedRows,
        long executionNanos,
        long pagesRead,
        long rowsScanned,
        boolean usedIndex,
        QueryPlan plan
) {
    public QueryResult {
        columns = columns == null ? List.of() : List.copyOf(columns);
        rows = rows == null ? List.of() : List.copyOf(rows);
    }

    public boolean hasTabularData() {
        return !columns.isEmpty();
    }

    public double getExecutionMillis() {
        return executionNanos / 1_000_000.0;
    }

    public static QueryResult messageOnly(String message, long executionNanos) {
        return new QueryResult(List.of(), List.of(), message, 0L, executionNanos, 0L, 0L, false, null);
    }

    public static QueryResult dml(String message, long affectedRows, long executionNanos, long pagesRead, long rowsScanned, boolean usedIndex) {
        return new QueryResult(List.of(), List.of(), message, affectedRows, executionNanos, pagesRead, rowsScanned, usedIndex, null);
    }

    public static QueryResult table(List<String> columns, List<Object[]> rows, String message,
                                    long executionNanos, long pagesRead, long rowsScanned, boolean usedIndex, QueryPlan plan) {
        return new QueryResult(columns, rows, message, rows.size(), executionNanos, pagesRead, rowsScanned, usedIndex, plan);
    }
}
