package com.filza.sql.parser;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Provides friendly "Did you mean ...?" suggestions using Levenshtein distance
 * for unknown FSQL keywords, commands, databases, and tables.
 */
public final class ErrorSuggester {

    private static final List<String> STATEMENT_KEYWORDS = List.of(
            "MAKE", "OPEN", "CLOSE", "REMOVE", "ADD", "FIND", "CHANGE", "INSPECT", "COUNT",
            "SHOW", "PREVIEW", "UNDO", "BEGIN", "COMMIT", "ROLLBACK", "EXPLAIN", "PROFILE", "ANALYZE", "CHECK", "REINDEX",
            "CREATE", "USE", "DROP", "INSERT", "SELECT", "UPDATE", "DELETE", "DESCRIBE",
            "HELP", "GUIDE", "EXAMPLES", "SYNTAXES", "STATUS", "VERSION", "ABOUT", "SYSINFO", "CLEAR", "BANNER", "TIME", "EXIT"
    );

    private ErrorSuggester() {
    }

    public static Optional<String> suggestCommand(String input) {
        return suggestClosest(input, STATEMENT_KEYWORDS, 2);
    }

    public static Optional<String> suggestClosest(String input, Collection<String> candidates, int maxDistance) {
        if (input == null || input.isBlank() || candidates == null || candidates.isEmpty()) {
            return Optional.empty();
        }
        String target = input.toUpperCase(Locale.ROOT);
        String best = null;
        int bestDist = maxDistance + 1;

        for (String candidate : candidates) {
            int dist = levenshtein(target, candidate.toUpperCase(Locale.ROOT));
            if (dist > 0 && dist < bestDist) {
                bestDist = dist;
                best = candidate;
            }
        }
        return Optional.ofNullable(best);
    }

    private static int levenshtein(String a, String b) {
        int m = a.length();
        int n = b.length();
        int[] prev = new int[n + 1];
        int[] curr = new int[n + 1];
        for (int j = 0; j <= n; j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= m; i++) {
            curr[0] = i;
            for (int j = 1; j <= n; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(
                        Math.min(curr[j - 1] + 1, prev[j] + 1),
                        prev[j - 1] + cost
                );
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[n];
    }
}
