package com.filza.planner;

import java.util.List;

/**
 * Immutable query execution plan node used by {@code EXPLAIN}, {@code PROFILE},
 * and the query optimizer.
 */
public record QueryPlan(
        String operator,
        String details,
        double estimatedCost,
        long estimatedRows,
        String indexName,
        List<QueryPlan> children
) {
    public QueryPlan {
        children = children == null ? List.of() : List.copyOf(children);
    }

    public boolean usesIndex() {
        if (indexName != null) {
            return true;
        }
        return children.stream().anyMatch(QueryPlan::usesIndex);
    }

    public String format() {
        StringBuilder sb = new StringBuilder();
        formatRecursive(sb, 0);
        return sb.toString().stripTrailing();
    }

    private void formatRecursive(StringBuilder sb, int depth) {
        sb.append("  ".repeat(depth));
        if (depth > 0) {
            sb.append("-> ");
        }
        sb.append(operator);
        if (details != null && !details.isBlank()) {
            sb.append(" (").append(details).append(")");
        }
        sb.append(String.format(" [cost=%.2f, estRows=%d]", estimatedCost, estimatedRows));
        sb.append("\n");
        for (QueryPlan child : children) {
            child.formatRecursive(sb, depth + 1);
        }
    }
}
