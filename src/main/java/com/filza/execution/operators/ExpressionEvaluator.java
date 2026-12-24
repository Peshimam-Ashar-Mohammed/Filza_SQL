package com.filza.execution.operators;

import com.filza.catalog.DataType;
import com.filza.execution.ExecutionException;
import com.filza.sql.ast.Expression;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Evaluates FSQL expressions against a {@link RowContext}.
 */
public final class ExpressionEvaluator {

    private ExpressionEvaluator() {
    }

    public static boolean evaluateCondition(Expression expr, RowContext ctx) {
        if (expr == null) {
            return true;
        }
        Object result = evaluate(expr, ctx);
        return Boolean.TRUE.equals(result);
    }

    public static Object evaluate(Expression expr, RowContext ctx) {
        return switch (expr) {
            case Expression.Literal lit -> lit.value();
            case Expression.ColumnRef ref -> ctx.resolve(ref.table(), ref.column());
            case Expression.Unary u -> evaluateUnary(u, ctx);
            case Expression.Binary b -> evaluateBinary(b, ctx);
            case Expression.IsNull isn -> {
                Object val = evaluate(isn.operand(), ctx);
                yield isn.negated() ? val != null : val == null;
            }
            case Expression.Between bw -> evaluateBetween(bw, ctx);
            case Expression.InList in -> evaluateInList(in, ctx);
            case Expression.FunctionCall fn -> evaluateFunction(fn, ctx);
        };
    }

    private static Object evaluateUnary(Expression.Unary u, RowContext ctx) {
        Object val = evaluate(u.operand(), ctx);
        return switch (u.operator()) {
            case "-" -> {
                if (val == null) yield null;
                if (val instanceof Integer i) yield -i;
                if (val instanceof Long l) yield -l;
                if (val instanceof Double d) yield -d;
                throw new ExecutionException("Cannot negate non-numeric value: " + val);
            }
            case "NOT" -> {
                if (val == null) yield null;
                yield !Boolean.TRUE.equals(val);
            }
            default -> throw new ExecutionException("Unsupported unary operator: " + u.operator());
        };
    }

    private static Object evaluateBinary(Expression.Binary b, RowContext ctx) {
        String op = b.operator();
        if ("AND".equals(op)) {
            boolean left = Boolean.TRUE.equals(evaluate(b.left(), ctx));
            return left && Boolean.TRUE.equals(evaluate(b.right(), ctx));
        }
        if ("OR".equals(op)) {
            boolean left = Boolean.TRUE.equals(evaluate(b.left(), ctx));
            return left || Boolean.TRUE.equals(evaluate(b.right(), ctx));
        }

        Object left = evaluate(b.left(), ctx);
        Object right = evaluate(b.right(), ctx);

        if ("LIKE".equals(op) || "NOT LIKE".equals(op)) {
            if (left == null || right == null) {
                return false;
            }
            boolean match = matchesLike(left.toString(), right.toString());
            return "LIKE".equals(op) ? match : !match;
        }

        return switch (op) {
            case "=" -> left != null && right != null && DataType.compareValues(left, right) == 0;
            case "!=" -> left != null && right != null && DataType.compareValues(left, right) != 0;
            case "<" -> left != null && right != null && DataType.compareValues(left, right) < 0;
            case "<=" -> left != null && right != null && DataType.compareValues(left, right) <= 0;
            case ">" -> left != null && right != null && DataType.compareValues(left, right) > 0;
            case ">=" -> left != null && right != null && DataType.compareValues(left, right) >= 0;
            case "+", "-", "*", "/", "%" -> evaluateArithmetic(op, left, right);
            default -> throw new ExecutionException("Unsupported binary operator: " + op);
        };
    }

    private static Object evaluateArithmetic(String op, Object left, Object right) {
        if (left == null || right == null) {
            return null;
        }
        if (!(left instanceof Number ln) || !(right instanceof Number rn)) {
            throw new ExecutionException("Arithmetic operator '" + op + "' requires numeric operands");
        }
        boolean isFloat = left instanceof Double || right instanceof Double;
        if (isFloat) {
            double a = ln.doubleValue();
            double b = rn.doubleValue();
            return switch (op) {
                case "+" -> a + b;
                case "-" -> a - b;
                case "*" -> a * b;
                case "/" -> {
                    if (b == 0.0) throw new ExecutionException("Division by zero");
                    yield a / b;
                }
                case "%" -> a % b;
                default -> throw new ExecutionException("Unsupported operator: " + op);
            };
        }
        long a = ln.longValue();
        long b = rn.longValue();
        long res = switch (op) {
            case "+" -> a + b;
            case "-" -> a - b;
            case "*" -> a * b;
            case "/" -> {
                if (b == 0L) throw new ExecutionException("Division by zero");
                yield a / b;
            }
            case "%" -> {
                if (b == 0L) throw new ExecutionException("Modulo by zero");
                yield a % b;
            }
            default -> throw new ExecutionException("Unsupported operator: " + op);
        };
        if (left instanceof Integer && right instanceof Integer && res >= Integer.MIN_VALUE && res <= Integer.MAX_VALUE) {
            return (int) res;
        }
        return res;
    }

    private static Object evaluateBetween(Expression.Between bw, RowContext ctx) {
        Object val = evaluate(bw.operand(), ctx);
        Object low = evaluate(bw.low(), ctx);
        Object high = evaluate(bw.high(), ctx);
        if (val == null || low == null || high == null) {
            return false;
        }
        boolean inRange = DataType.compareValues(val, low) >= 0 && DataType.compareValues(val, high) <= 0;
        return bw.negated() ? !inRange : inRange;
    }

    private static Object evaluateInList(Expression.InList in, RowContext ctx) {
        Object val = evaluate(in.operand(), ctx);
        if (val == null) {
            return false;
        }
        boolean found = false;
        for (Expression candidateExpr : in.values()) {
            Object candidate = evaluate(candidateExpr, ctx);
            if (candidate != null && DataType.compareValues(val, candidate) == 0) {
                found = true;
                break;
            }
        }
        return in.negated() ? !found : found;
    }

    private static Object evaluateFunction(Expression.FunctionCall fn, RowContext ctx) {
        String name = fn.name().toUpperCase(Locale.ROOT);
        List<Expression> args = fn.arguments();
        return switch (name) {
            case "UPPER" -> {
                requireArgCount(name, args, 1);
                Object v = evaluate(args.get(0), ctx);
                yield v == null ? null : v.toString().toUpperCase(Locale.ROOT);
            }
            case "LOWER" -> {
                requireArgCount(name, args, 1);
                Object v = evaluate(args.get(0), ctx);
                yield v == null ? null : v.toString().toLowerCase(Locale.ROOT);
            }
            case "LENGTH" -> {
                requireArgCount(name, args, 1);
                Object v = evaluate(args.get(0), ctx);
                yield v == null ? null : v.toString().length();
            }
            case "ABS" -> {
                requireArgCount(name, args, 1);
                Object v = evaluate(args.get(0), ctx);
                if (v == null) yield null;
                if (v instanceof Integer i) yield Math.abs(i);
                if (v instanceof Long l) yield Math.abs(l);
                if (v instanceof Double d) yield Math.abs(d);
                throw new ExecutionException("ABS requires a numeric argument");
            }
            default -> throw new ExecutionException("Function '" + fn.name() + "' cannot be evaluated in scalar context");
        };
    }

    private static void requireArgCount(String fn, List<Expression> args, int expected) {
        if (args.size() != expected) {
            throw new ExecutionException(fn + " expects " + expected + " argument(s), got " + args.size());
        }
    }

    private static boolean matchesLike(String value, String sqlPattern) {
        StringBuilder regex = new StringBuilder("^");
        for (int i = 0; i < sqlPattern.length(); i++) {
            char c = sqlPattern.charAt(i);
            if (c == '%') {
                regex.append(".*");
            } else if (c == '_') {
                regex.append(".");
            } else {
                regex.append(Pattern.quote(String.valueOf(c)));
            }
        }
        regex.append("$");
        return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE | Pattern.DOTALL)
                .matcher(value)
                .matches();
    }
}
