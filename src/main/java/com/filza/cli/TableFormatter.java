package com.filza.cli;

import java.util.List;

import static com.filza.cli.ConsoleColors.LAVENDER;
import static com.filza.cli.ConsoleColors.PURPLE;
import static com.filza.cli.ConsoleColors.RESET;
import static com.filza.cli.ConsoleColors.WHITE;

/**
 * Formats tabular {@link com.filza.execution.QueryResult} output using ASCII borders
 * compatible with Windows CMD, PowerShell, Linux, and macOS terminals.
 */
public final class TableFormatter {

    private static final int DEFAULT_MAX_COLUMN_WIDTH = 48;

    private TableFormatter() {
    }

    public static String format(List<String> columns, List<Object[]> rows) {
        return format(columns, rows, DEFAULT_MAX_COLUMN_WIDTH);
    }

    public static String format(List<String> columns, List<Object[]> rows, int maxColWidth) {
        int colCount = columns.size();
        int effectiveMax = Math.max(8, maxColWidth);
        int[] widths = new int[colCount];
        for (int i = 0; i < colCount; i++) {
            widths[i] = Math.min(effectiveMax, sanitizeCell(columns.get(i)).length());
        }
        String[][] rendered = new String[rows.size()][colCount];
        for (int r = 0; r < rows.size(); r++) {
            Object[] row = rows.get(r);
            for (int c = 0; c < colCount; c++) {
                String raw = (c < row.length && row[c] != null) ? String.valueOf(row[c]) : "NULL";
                String cell = truncateCell(sanitizeCell(raw), effectiveMax);
                rendered[r][c] = cell;
                if (cell.length() > widths[c]) {
                    widths[c] = cell.length();
                }
            }
        }

        String border = buildBorder(widths);
        StringBuilder sb = new StringBuilder();
        sb.append(PURPLE).append(border).append(RESET).append('\n');

        sb.append(PURPLE).append('|').append(RESET);
        for (int c = 0; c < colCount; c++) {
            String header = truncateCell(sanitizeCell(columns.get(c)), effectiveMax);
            sb.append(' ').append(LAVENDER).append(padRight(header, widths[c])).append(RESET)
                    .append(' ').append(PURPLE).append('|').append(RESET);
        }
        sb.append('\n');
        sb.append(PURPLE).append(border).append(RESET).append('\n');

        for (String[] row : rendered) {
            sb.append(PURPLE).append('|').append(RESET);
            for (int c = 0; c < colCount; c++) {
                sb.append(' ').append(WHITE).append(padRight(row[c], widths[c])).append(RESET)
                        .append(' ').append(PURPLE).append('|').append(RESET);
            }
            sb.append('\n');
        }
        sb.append(PURPLE).append(border).append(RESET);
        return sb.toString();
    }

    private static String sanitizeCell(String text) {
        return text.replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "  ");
    }

    private static String truncateCell(String text, int maxWidth) {
        if (text.length() <= maxWidth) {
            return text;
        }
        return text.substring(0, maxWidth - 3) + "...";
    }

    private static String buildBorder(int[] widths) {
        StringBuilder sb = new StringBuilder("+");
        for (int w : widths) {
            sb.append("-".repeat(w + 2)).append('+');
        }
        return sb.toString();
    }

    private static String padRight(String value, int width) {
        if (value.length() >= width) {
            return value;
        }
        return value + " ".repeat(width - value.length());
    }
}
