package com.filza.catalog;

import java.util.Locale;

/**
 * Supported FilzaDB column data types and value conversion/comparison helpers.
 */
public enum DataType {
    INT((byte) 1),
    BIGINT((byte) 2),
    DECIMAL((byte) 3),
    TEXT((byte) 4),
    BOOLEAN((byte) 5);

    private final byte code;

    DataType(byte code) {
        this.code = code;
    }

    public byte getCode() {
        return code;
    }

    public static DataType fromCode(byte code) {
        for (DataType dt : values()) {
            if (dt.code == code) {
                return dt;
            }
        }
        throw new CatalogException("Unknown data type code: " + code);
    }

    public static DataType fromName(String name) {
        if (name == null) {
            throw new CatalogException("Data type name cannot be null");
        }
        return switch (name.trim().toUpperCase(Locale.ROOT)) {
            case "INT", "INTEGER" -> INT;
            case "BIGINT", "LONG" -> BIGINT;
            case "DECIMAL", "FLOAT", "DOUBLE" -> DECIMAL;
            case "TEXT", "VARCHAR", "STRING" -> TEXT;
            case "BOOLEAN", "BOOL" -> BOOLEAN;
            default -> throw new CatalogException("Unsupported data type: " + name);
        };
    }

    /**
     * Validates and coerces a literal or runtime value to match this column type.
     */
    public Object coerce(Object value, String columnName) {
        if (value == null) {
            return null;
        }
        return switch (this) {
            case INT -> {
                if (value instanceof Integer i) yield i;
                if (value instanceof Long l && l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) yield l.intValue();
                throw new CatalogException("Column '" + columnName + "' expects INT, got " + describeValue(value));
            }
            case BIGINT -> {
                if (value instanceof Long l) yield l;
                if (value instanceof Integer i) yield i.longValue();
                throw new CatalogException("Column '" + columnName + "' expects BIGINT, got " + describeValue(value));
            }
            case DECIMAL -> {
                if (value instanceof Double d) yield d;
                if (value instanceof Integer i) yield i.doubleValue();
                if (value instanceof Long l) yield l.doubleValue();
                throw new CatalogException("Column '" + columnName + "' expects DECIMAL, got " + describeValue(value));
            }
            case TEXT -> {
                if (value instanceof String s) yield s;
                throw new CatalogException("Column '" + columnName + "' expects TEXT, got " + describeValue(value));
            }
            case BOOLEAN -> {
                if (value instanceof Boolean b) yield b;
                throw new CatalogException("Column '" + columnName + "' expects BOOLEAN, got " + describeValue(value));
            }
        };
    }

    public static String describeValue(Object value) {
        if (value == null) {
            return "NULL";
        }
        return value.getClass().getSimpleName() + "(" + value + ")";
    }

    /**
     * Compares two non-null database values. Numbers compare numerically across INT/BIGINT/DECIMAL.
     */
    @SuppressWarnings("unchecked")
    public static int compareValues(Object left, Object right) {
        if (left == null && right == null) {
            return 0;
        }
        if (left == null) {
            return -1;
        }
        if (right == null) {
            return 1;
        }
        if (left instanceof Number ln && right instanceof Number rn) {
            if (left instanceof Double || right instanceof Double) {
                return Double.compare(ln.doubleValue(), rn.doubleValue());
            }
            return Long.compare(ln.longValue(), rn.longValue());
        }
        if (left instanceof String ls && right instanceof String rs) {
            return ls.compareTo(rs);
        }
        if (left instanceof Boolean lb && right instanceof Boolean rb) {
            return Boolean.compare(lb, rb);
        }
        if (left.getClass().equals(right.getClass()) && left instanceof Comparable lc) {
            return lc.compareTo(right);
        }
        throw new CatalogException("Cannot compare incompatible values: "
                + describeValue(left) + " and " + describeValue(right));
    }
}
