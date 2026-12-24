package com.filza.sql.ast;

import java.util.List;

/**
 * Root sealed type for all FSQL expression AST nodes.
 */
public sealed interface Expression permits
        Expression.Literal,
        Expression.ColumnRef,
        Expression.Unary,
        Expression.Binary,
        Expression.IsNull,
        Expression.Between,
        Expression.InList,
        Expression.FunctionCall {

    /** Literal value: Integer, Long, Double, String, Boolean, or null. */
    record Literal(Object value) implements Expression {
    }

    /** Optional table-qualified column reference (e.g. {@code users.id} or {@code id}). */
    record ColumnRef(String table, String column) implements Expression {
        public String qualifiedName() {
            return table == null ? column : table + "." + column;
        }
    }

    /** Unary operator expression ({@code -}, {@code NOT}). */
    record Unary(String operator, Expression operand) implements Expression {
    }

    /** Binary operator expression (arithmetic, comparison, LIKE, AND, OR). */
    record Binary(Expression left, String operator, Expression right) implements Expression {
    }

    /** {@code expr IS [NOT] NULL}. */
    record IsNull(Expression operand, boolean negated) implements Expression {
    }

    /** {@code expr [NOT] BETWEEN low AND high}. */
    record Between(Expression operand, Expression low, Expression high, boolean negated) implements Expression {
    }

    /** {@code expr [NOT] IN (v1, v2, ...)}. */
    record InList(Expression operand, List<Expression> values, boolean negated) implements Expression {
        public InList {
            values = List.copyOf(values);
        }
    }

    /** Function or aggregate call (e.g. {@code COUNT(*)}, {@code SUM(age)}). */
    record FunctionCall(String name, List<Expression> arguments, boolean star) implements Expression {
        public FunctionCall {
            arguments = List.copyOf(arguments);
        }
    }
}
