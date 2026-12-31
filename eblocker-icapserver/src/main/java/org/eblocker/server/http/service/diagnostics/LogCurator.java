package org.eblocker.server.http.service.diagnostics;

import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Deterministic curated log selection for SUPPORT (Q3: at most 500 lines per
 * file). "tail" keeps the last 500 lines; "tail+severity" keeps the last 500
 * lines plus WARN/ERROR lines up to the same hard cap. Lines touched by
 * SecretGuard are dropped and counted.
 */
final class LogCurator {
    static final int DEFAULT_LINE_LIMIT = 500;

    private static final Pattern SEVERITY = Pattern.compile(
            "\\b(?:ERROR|FATAL|SEVERE|WARN(?:ING)?|CRITICAL|PANIC)\\b", Pattern.CASE_INSENSITIVE);

    private LogCurator() {
    }

    static final class Result {
        private final String text;
        private final int secretRedactions;
        private final int originalLines;
        private final int includedLines;
        private final int lineLimit;
        private final String curation;
        private final boolean truncated;

        private Result(String text, int secretRedactions, int originalLines, int includedLines,
                       int lineLimit, String curation, boolean truncated) {
            this.text = text;
            this.secretRedactions = secretRedactions;
            this.originalLines = originalLines;
            this.includedLines = includedLines;
            this.lineLimit = lineLimit;
            this.curation = curation;
            this.truncated = truncated;
        }

        String getText() {
            return text;
        }

        int getSecretRedactions() {
            return secretRedactions;
        }

        int getOriginalLines() {
            return originalLines;
        }

        int getIncludedLines() {
            return includedLines;
        }

        int getLineLimit() {
            return lineLimit;
        }

        String getCuration() {
            return curation;
        }

        boolean isTruncated() {
            return truncated;
        }
    }

    static Result curate(byte[] rawContent, String systemToken, boolean severitySelection,
                         int lineLimit) {
        String decoded = FreeTextRedactor.decode(rawContent);
        String normalized = decoded.replace("\r\n", "\n").replace('\r', '\n');
        String[] allLines = splitLines(normalized);
        int total = allLines.length;
        String mode = severitySelection ? "tail+severity" : "tail";
        TreeSet<Integer> selected = new TreeSet<>();
        TreeSet<Integer> important = new TreeSet<>();
        if (total <= lineLimit) {
            for (int i = 0; i < total; i++) {
                selected.add(i);
            }
        } else if (!severitySelection) {
            for (int i = total - lineLimit; i < total; i++) {
                selected.add(i);
            }
        } else {
            for (int i = total - lineLimit; i < total; i++) {
                selected.add(i);
            }
            for (int i = 0; i < total - lineLimit; i++) {
                if (SEVERITY.matcher(allLines[i]).find()) {
                    selected.add(i);
                    important.add(i);
                }
            }
            while (selected.size() > lineLimit) {
                Integer victim = null;
                for (Integer index : selected) {
                    if (!important.contains(index)) {
                        victim = index;
                        break;
                    }
                }
                if (victim == null) {
                    victim = selected.first();
                }
                selected.remove(victim);
                important.remove(victim);
            }
        }

        StringBuilder builder = new StringBuilder();
        int included = 0;
        int secretRedactions = 0;
        for (Integer index : selected) {
            String line = allLines[index];
            SecretGuard.Result guarded = SecretGuard.sanitize(
                    line.getBytes(java.nio.charset.StandardCharsets.UTF_8), systemToken);
            if (guarded.getRedactions() > 0) {
                secretRedactions += guarded.getRedactions();
                continue;
            }
            if (included > 0) {
                builder.append('\n');
            }
            builder.append(line);
            included++;
        }
        if (included > 0) {
            builder.append('\n');
        }
        return new Result(builder.toString(), secretRedactions, total, included, lineLimit, mode,
                total > lineLimit);
    }

    private static String[] splitLines(String text) {
        if (text.isEmpty()) {
            return new String[0];
        }
        String[] parts = text.split("\n", -1);
        if (parts.length > 0 && parts[parts.length - 1].isEmpty()) {
            String[] trimmed = new String[parts.length - 1];
            System.arraycopy(parts, 0, trimmed, 0, trimmed.length);
            return trimmed;
        }
        return parts;
    }

}
