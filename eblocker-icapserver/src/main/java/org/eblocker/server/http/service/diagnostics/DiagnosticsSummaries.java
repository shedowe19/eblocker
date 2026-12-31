package org.eblocker.server.http.service.diagnostics;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Safe aggregate/summary generation for SHORT. Input is post-SecretGuard
 * content; output contains only counts/booleans and never raw values.
 */
final class DiagnosticsSummaries {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern ERROR_WORD = Pattern.compile("\\b(ERROR|FATAL|SEVERE)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern WARN_WORD = Pattern.compile("\\bWARN(?:ING)?\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern EVENT_LINE = Pattern.compile("^\\[[^\\]]*\\]\\s+([A-Za-z0-9_]+)(?:\\s|$)");
    private static final Pattern SAFE_CODE = Pattern.compile("[A-Z0-9_]+");

    private DiagnosticsSummaries() {
    }

    static byte[] summarizeShort(String relativePath, byte[] sanitizedContent) {
        if (relativePath == null || sanitizedContent == null) {
            return null;
        }
        String text = normalize(new String(sanitizedContent, StandardCharsets.UTF_8));
        switch (relativePath) {
            case "eblocker-system.log":
                return systemLogSummary(relativePath, text);
            case "filter-service-warnings.log":
            case "dns-service-errors.log":
            case "known-filter-failures.log":
            case "known-application-failures.log":
            case "filter-runtime-status.txt":
                return lineCountSummary(relativePath, text);
            case "iptables.txt":
            case "ip6tables.txt":
                return firewallSummary(relativePath, text);
            case "custom-list-diagnostics.tsv":
                return customListSummary(text);
            case "events.log":
                return eventsSummary(text);
            case "devices.json":
                return devicesSummary(text);
            default:
                return null;
        }
    }

    private static String normalize(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static int countLines(String text) {
        if (text.isEmpty()) {
            return 0;
        }
        int lines = 0;
        int index = 0;
        while ((index = text.indexOf('\n', index)) >= 0) {
            lines++;
            index++;
        }
        if (!text.endsWith("\n")) {
            lines++;
        }
        return lines;
    }

    private static byte[] systemLogSummary(String relativePath, String text) {
        int lines = 0;
        int errorLines = 0;
        int warnLines = 0;
        if (!text.isEmpty()) {
            for (String line : text.split("\n", -1)) {
                if (line.isEmpty() && lines >= countLines(text)) {
                    continue;
                }
                lines++;
                if (ERROR_WORD.matcher(line).find()) {
                    errorLines++;
                } else if (WARN_WORD.matcher(line).find()) {
                    warnLines++;
                }
            }
        }
        String summary = "summary: " + relativePath + "\n"
                + "profile: SHORT\n"
                + "lines: " + lines + "\n"
                + "error_lines: " + errorLines + "\n"
                + "warn_lines: " + warnLines + "\n"
                + "raw_content: withheld\n";
        return summary.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] lineCountSummary(String relativePath, String text) {
        String summary = "summary: " + relativePath + "\n"
                + "profile: SHORT\n"
                + "lines: " + countLines(text) + "\n"
                + "raw_content: withheld\n";
        return summary.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] firewallSummary(String relativePath, String text) {
        int chains = 0;
        int rules = 0;
        for (String line : text.split("\n", -1)) {
            String trimmed = line.trim();
            if (trimmed.startsWith(":")) {
                chains++;
            } else if (trimmed.startsWith("-A ")) {
                rules++;
            }
        }
        String summary = "summary: " + relativePath + "\n"
                + "profile: SHORT\n"
                + "chains: " + chains + "\n"
                + "rules: " + rules + "\n"
                + "raw_content: withheld\n";
        return summary.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] customListSummary(String text) {
        String[] lines = text.split("\n", -1);
        String header = null;
        int headerIndex = -1;
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].trim().isEmpty()) {
                header = lines[i];
                headerIndex = i;
                break;
            }
        }
        if (header == null) {
            return null;
        }
        String[] columns = header.split("\t", -1);
        int findingColumn = -1;
        for (int i = 0; i < columns.length; i++) {
            if ("finding".equals(columns[i].trim())) {
                findingColumn = i;
                break;
            }
        }
        if (findingColumn < 0) {
            return null;
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (int i = headerIndex + 1; i < lines.length; i++) {
            if (lines[i].trim().isEmpty()) {
                continue;
            }
            String[] parts = lines[i].split("\t", -1);
            String finding = findingColumn < parts.length ? parts[findingColumn].trim() : "";
            if (!SAFE_CODE.matcher(finding).matches()) {
                finding = "OTHER";
            }
            counts.merge(finding, 1, Integer::sum);
        }
        StringBuilder builder = new StringBuilder();
        builder.append("custom-list-diagnostics summary\n")
                .append("profile: SHORT\n")
                .append("findings:\n")
                .append("finding\tcount\n");
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            builder.append(entry.getKey()).append('\t').append(entry.getValue()).append('\n');
        }
        return builder.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] eventsSummary(String text) {
        int total = 0;
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String line : text.split("\n", -1)) {
            if (line.trim().isEmpty()) {
                continue;
            }
            total++;
            Matcher matcher = EVENT_LINE.matcher(line);
            String type = matcher.find() ? matcher.group(1) : "OTHER";
            if (!SAFE_CODE.matcher(type).matches()) {
                type = "OTHER";
            }
            counts.merge(type, 1, Integer::sum);
        }
        StringBuilder builder = new StringBuilder();
        builder.append("events summary\n")
                .append("profile: SHORT\n")
                .append("total: ").append(total).append('\n')
                .append("event_type\tcount\n");
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            builder.append(entry.getKey()).append('\t').append(entry.getValue()).append('\n');
        }
        return builder.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] devicesSummary(String text) {
        JsonNode root;
        try {
            root = MAPPER.readTree(text);
        } catch (Exception e) {
            return null;
        }
        if (root == null || !root.isArray()) {
            return null;
        }
        int total = 0;
        int enabled = 0;
        int paused = 0;
        int online = 0;
        for (JsonNode device : root) {
            total++;
            if (!device.isObject()) {
                continue;
            }
            if (device.path("enabled").isBoolean() && device.path("enabled").asBoolean()) {
                enabled++;
            }
            if (device.path("paused").isBoolean() && device.path("paused").asBoolean()) {
                paused++;
            }
            JsonNode onlineNode = device.has("isOnline") ? device.path("isOnline") : device.path("online");
            if (onlineNode.isBoolean() && onlineNode.asBoolean()) {
                online++;
            }
        }
        String summary = "devices summary\n"
                + "profile: SHORT\n"
                + "total: " + total + "\n"
                + "enabled: " + enabled + "\n"
                + "paused: " + paused + "\n"
                + "online: " + online + "\n";
        return summary.getBytes(StandardCharsets.UTF_8);
    }
}
