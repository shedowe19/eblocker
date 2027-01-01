package org.eblocker.server.http.service.diagnostics;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Safe aggregate/summary generation for SHORT. Input is post-SecretGuard
 * content; output contains only whitelisted counts, booleans and non-personal
 * enums, never raw values.
 */
final class DiagnosticsSummaries {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern ERROR_WORD = Pattern.compile("\\b(ERROR|FATAL|SEVERE)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern WARN_WORD = Pattern.compile("\\bWARN(?:ING)?\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern EVENT_LINE = Pattern.compile("^\\[[^\\]]*\\]\\s+([A-Za-z0-9_]+)(?:\\s|$)");
    private static final Pattern SAFE_CODE = Pattern.compile("[A-Z0-9_]+");
    private static final Pattern UNIT_LINE = Pattern.compile(
            "^\\s*[●*]?\\s*([A-Za-z0-9@_.:-]{1,64}\\.(?:service|socket|timer|target|mount|path|slice|scope|automount|swap))\\s+-\\s+.*$");
    private static final Pattern ACTIVE_LINE = Pattern.compile("^\\s*Active:\\s+([A-Za-z-]{1,24})");
    private static final Pattern MEM_TOTAL = Pattern.compile("MemTotal:\\s+(\\d+)");
    private static final Pattern MEM_AVAILABLE = Pattern.compile("MemAvailable:\\s+(\\d+)");
    private static final Pattern DF_LINE = Pattern.compile("^\\S+\\s+\\S+\\s+\\S+\\s+\\S+\\s+(\\d+)%\\s+\\S+.*$");
    private static final Pattern SAFE_TIMEZONE = Pattern.compile("^[A-Za-z][A-Za-z0-9_+-]{1,31}(?:/[A-Za-z0-9_+-]{1,31})?$");
    private static final Pattern SAFE_VERSION = Pattern.compile("\\b(\\d+(?:\\.\\d+){1,2})\\b");
    private static final Pattern REG_STATE = Pattern.compile(
            "(?i)(?:\"registrationState\"\\s*:\\s*\"|registrationState\\s*=\\s*)([A-Z][A-Z0-9_]{1,31})");
    private static final Pattern LICENSE_TYPE = Pattern.compile(
            "(?i)(?:\"licenseType\"\\s*:\\s*\"|licenseType\\s*=\\s*)([A-Z][A-Z0-9_]{1,31})");
    private static final Pattern LOCAL_MODE = Pattern.compile(
            "(?i)(?:\"localMode\"\\s*:\\s*|localMode\\s*=\\s*)(true|false)");
    private static final Pattern PROP_ARCH = Pattern.compile(
            "(?im)^\\s*(?:architecture|arch)\\s*=\\s*(arm64|armhf|armv7l|aarch64|amd64|x86_64|x86|i386|i686|riscv64)\\s*$");
    private static final Pattern PROP_LOWER = Pattern.compile(
            "(?im)^\\s*(board|case|hardwareModel)\\s*=\\s*([a-z0-9_-]{1,24})\\s*$");
    private static final Pattern PROP_WIFI = Pattern.compile(
            "(?im)^\\s*(?:wifi|wifiSupported)\\s*=\\s*(true|false|yes|no|1|0|on|off)\\s*$");

    private DiagnosticsSummaries() {
    }

    static byte[] summarizeShort(String relativePath, byte[] sanitizedContent) {
        if (relativePath == null || sanitizedContent == null) {
            return null;
        }
        String text = normalize(new String(sanitizedContent, StandardCharsets.UTF_8));
        switch (relativePath) {
            case "eblocker-status.log":
                return statusSummary(text);
            case "devices.json":
                return devicesSummary(text);
            case "dns-settings.json":
                return dnsSettingsSummary(text);
            case "dns-state.json":
                return dnsStateSummary(text);
            case "tasks-stats.json":
            case "tasks-log.json":
                return tasksSummary(relativePath, text);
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
            default:
                return null;
        }
    }

    private static String normalize(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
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

    private static int countLines(String text) {
        return splitLines(text).length;
    }

    private static byte[] statusSummary(String text) {
        StringBuilder builder = new StringBuilder();
        builder.append("summary: eblocker-status.log\n")
                .append("profile: SHORT\n");
        String date = extractDate(text);
        if (date != null) {
            builder.append("date: ").append(date).append('\n');
        } else {
            builder.append("date_precision: day\n");
        }
        String version = extractVersion(text);
        if (version != null) {
            builder.append("version: ").append(version).append('\n');
        }
        builder.append("uptime_present: ").append(text.contains("Uptime:") ? "true" : "false").append('\n');
        String timezone = extractTimezone(text);
        if (timezone != null) {
            builder.append("timezone: ").append(timezone).append('\n');
        }
        ServiceStats services = parseServices(text);
        builder.append("services_total: ").append(services.total).append('\n')
                .append("services_active: ").append(services.active).append('\n')
                .append("services_inactive: ").append(services.inactive).append('\n')
                .append("services_failed: ").append(services.failed).append('\n');
        for (Map.Entry<String, String> unit : services.units.entrySet()) {
            builder.append("unit\t").append(unit.getKey()).append('\t').append(unit.getValue()).append('\n');
        }
        String ramSection = section(text, "RAM:");
        Matcher total = MEM_TOTAL.matcher(ramSection.isEmpty() ? text : ramSection);
        Matcher available = MEM_AVAILABLE.matcher(ramSection.isEmpty() ? text : ramSection);
        if (total.find()) {
            builder.append("memory_total_kib: ").append(total.group(1)).append('\n');
        }
        if (available.find()) {
            builder.append("memory_available_kib: ").append(available.group(1)).append('\n');
        }
        String diskSection = section(text, "Partitions and disk usage:");
        int partitions = 0;
        int maxUse = 0;
        for (String line : splitLines(diskSection)) {
            Matcher matcher = DF_LINE.matcher(line);
            if (matcher.matches()) {
                partitions++;
                try {
                    maxUse = Math.max(maxUse, Integer.parseInt(matcher.group(1)));
                } catch (NumberFormatException ignored) {
                    // ignore malformed percentage
                }
            }
        }
        if (!diskSection.isEmpty()) {
            builder.append("partitions: ").append(partitions).append('\n')
                    .append("disk_max_use_percent: ").append(maxUse).append('\n');
        }
        boolean linkUp = text.matches("(?s).*\\bstate UP\\b.*")
                || Pattern.compile("flags=\\d+<[^>]*\\bUP\\b").matcher(text).find()
                || Pattern.compile("(?m)^\\s*UP\\b").matcher(text).find();
        boolean ipv4 = Pattern.compile("(?m)^\\s*inet\\s").matcher(text).find();
        boolean ipv6 = Pattern.compile("(?m)^\\s*inet6\\s").matcher(text).find();
        builder.append("link_up: ").append(linkUp).append('\n')
                .append("ipv4_present: ").append(ipv4).append('\n')
                .append("ipv6_present: ").append(ipv6).append('\n');
        String v4Routes = section(text, "ip route show:");
        String v6Routes = section(text, "ip -6 route show:");
        int defaultV4 = countLinesStartingWith(v4Routes, "default");
        int defaultV6 = countLinesStartingWith(v6Routes, "default");
        builder.append("default_routes_v4: ").append(defaultV4).append('\n')
                .append("default_routes_v6: ").append(defaultV6).append('\n');
        String networkState = valueOfLine(text, "Network state:");
        String lowerState = networkState.toLowerCase(Locale.ROOT);
        boolean automatic = lowerState.contains("automatic");
        String lastDhcp = section(text, "Last DHCP event:");
        boolean dhcp = lowerState.contains("dhcp")
                || Pattern.compile("(?i)\"dhcp\"\\s*:\\s*true").matcher(text).find()
                || !lastDhcp.trim().isEmpty();
        builder.append("network_state_automatic: ").append(automatic).append('\n')
                .append("dhcp_enabled: ").append(dhcp).append('\n');
        String regState = firstGroup(REG_STATE, text);
        String license = firstGroup(LICENSE_TYPE, text);
        String localMode = firstGroup(LOCAL_MODE, text);
        builder.append("registration_state: ").append(regState == null ? "unknown" : regState).append('\n')
                .append("license_type: ").append(license == null ? "unknown" : license).append('\n')
                .append("local_mode: ").append(localMode == null ? "false" : localMode).append('\n');
        boolean propsPresent = text.contains("eblocker-device.properties");
        builder.append("device_properties_present: ").append(propsPresent).append('\n')
                .append("serial_available: ").append(hasNonEmptyValue(text, "registrationCpuSerial|cpuSerial|serial"))
                .append('\n')
                .append("device_id_present: ").append(hasNonEmptyValue(text, "deviceId"))
                .append('\n');
        Matcher arch = PROP_ARCH.matcher(text);
        if (arch.find()) {
            builder.append("property_architecture: ").append(arch.group(1)).append('\n');
        }
        Matcher lowerProps = PROP_LOWER.matcher(text);
        while (lowerProps.find()) {
            builder.append("property_").append(lowerProps.group(1).toLowerCase(Locale.ROOT))
                    .append(": ").append(lowerProps.group(2)).append('\n');
        }
        Matcher wifi = PROP_WIFI.matcher(text);
        if (wifi.find()) {
            String value = wifi.group(1).toLowerCase(Locale.ROOT);
            boolean enabled = "true".equals(value) || "yes".equals(value) || "1".equals(value) || "on".equals(value);
            builder.append("property_wifi_supported: ").append(enabled).append('\n');
        }
        builder.append("openvpn_entries: ").append(countOpenvpnEntries(text)).append('\n');
        builder.append("raw_content: withheld\n");
        return builder.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static final class ServiceStats {
        private int total;
        private int active;
        private int inactive;
        private int failed;
        private final Map<String, String> units = new LinkedHashMap<>();
    }

    private static ServiceStats parseServices(String text) {
        ServiceStats stats = new ServiceStats();
        String currentUnit = null;
        for (String line : splitLines(text)) {
            Matcher unit = UNIT_LINE.matcher(line);
            if (unit.matches()) {
                currentUnit = unit.group(1);
                continue;
            }
            Matcher active = ACTIVE_LINE.matcher(line);
            if (active.find() && currentUnit != null) {
                String state = active.group(1).toLowerCase(Locale.ROOT);
                String normalized;
                if ("active".equals(state)) {
                    normalized = "active";
                } else if ("inactive".equals(state) || "dead".equals(state)) {
                    normalized = "inactive";
                } else if ("failed".equals(state)) {
                    normalized = "failed";
                } else {
                    normalized = "other";
                }
                stats.units.put(currentUnit, normalized);
                currentUnit = null;
            }
        }
        stats.total = stats.units.size();
        for (String state : stats.units.values()) {
            if ("active".equals(state)) {
                stats.active++;
            } else if ("inactive".equals(state)) {
                stats.inactive++;
            } else if ("failed".equals(state)) {
                stats.failed++;
            }
        }
        return stats;
    }

    private static String extractDate(String text) {
        Pattern dateLine = Pattern.compile("(?im)^\\s*Date:\\s*(.+)$");
        Matcher matcher = dateLine.matcher(text);
        if (matcher.find()) {
            String value = matcher.group(1).trim();
            Matcher iso = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})").matcher(value);
            if (iso.find()) {
                return iso.group(1);
            }
            try {
                SimpleDateFormat parser = new SimpleDateFormat("EEE MMM d HH:mm:ss zzz yyyy", Locale.US);
                return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(parser.parse(value));
            } catch (ParseException ignored) {
                // fall through
            }
        }
        Matcher iso = Pattern.compile("\\b(\\d{4}-\\d{2}-\\d{2})\\b").matcher(text);
        return iso.find() ? iso.group(1) : null;
    }

    private static String extractVersion(String text) {
        for (String line : splitLines(text)) {
            String lower = line.toLowerCase(Locale.ROOT);
            if (lower.contains("eblockeros") || lower.contains("\"version\"")) {
                Matcher matcher = SAFE_VERSION.matcher(line);
                if (matcher.find()) {
                    return matcher.group(1);
                }
            }
        }
        return null;
    }

    private static String extractTimezone(String text) {
        Matcher matcher = Pattern.compile("(?im)^\\s*Timezone:\\s*([A-Za-z0-9_+./-]{2,64})\\s*$").matcher(text);
        if (matcher.find()) {
            String value = matcher.group(1);
            if (SAFE_TIMEZONE.matcher(value).matches()) {
                return value;
            }
        }
        return null;
    }

    private static String section(String text, String heading) {
        String[] lines = splitLines(text);
        StringBuilder builder = new StringBuilder();
        boolean inside = false;
        for (String line : lines) {
            if (!inside) {
                if (line.contains(heading)) {
                    inside = true;
                }
                continue;
            }
            if (line.trim().matches("#{5,}")) {
                break;
            }
            if (inside) {
                builder.append(line).append('\n');
            }
        }
        return builder.toString();
    }

    private static String valueOfLine(String text, String prefix) {
        Matcher matcher = Pattern.compile("(?im)^\\s*" + Pattern.quote(prefix) + "\\s*(.*)$").matcher(text);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    private static int countLinesStartingWith(String text, String prefix) {
        int count = 0;
        for (String line : splitLines(text)) {
            if (line.trim().startsWith(prefix)) {
                count++;
            }
        }
        return count;
    }

    private static String firstGroup(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static boolean hasNonEmptyValue(String text, String keys) {
        Pattern pattern = Pattern.compile("(?im)^\\s*(?:\\\"?(?:" + keys + ")\\\"?)\\s*[=:]\\s*\"?([^\"\\n\\r]*)\"?\\s*$");
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            String value = matcher.group(1).trim();
            if (!value.isEmpty() && !"null".equalsIgnoreCase(value)) {
                return true;
            }
        }
        return false;
    }

    private static int countOpenvpnEntries(String text) {
        String section = section(text, "OpenVPN server directory");
        int count = 0;
        for (String line : splitLines(section)) {
            if (line.matches("^[-dlcbps][rwxStTs-]{9}[.+@]?\\s+.*")) {
                String[] tokens = line.trim().split("\\s+");
                if (tokens.length > 0 && !tokens[tokens.length - 1].equals(".") && !tokens[tokens.length - 1].equals("..")) {
                    count++;
                }
            }
        }
        return count;
    }

    private static byte[] systemLogSummary(String relativePath, String text) {
        int lines = 0;
        int errorLines = 0;
        int warnLines = 0;
        for (String line : splitLines(text)) {
            lines++;
            if (ERROR_WORD.matcher(line).find()) {
                errorLines++;
            } else if (WARN_WORD.matcher(line).find()) {
                warnLines++;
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
        for (String line : splitLines(text)) {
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
        for (String line : splitLines(text)) {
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
        JsonNode root = parse(text);
        if (root == null || !root.isArray()) {
            return ("devices summary\nprofile: SHORT\nparse_error: true\ntotal: 0\nenabled: 0\npaused: 0\nonline: 0\n")
                    .getBytes(StandardCharsets.UTF_8);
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

    private static JsonNode parse(String text) {
        try {
            return MAPPER.readTree(text);
        } catch (Exception e) {
            return null;
        }
    }

    private static int sizeOf(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return 0;
        }
        return node.size();
    }

    private static byte[] dnsSettingsSummary(String text) {
        JsonNode root = parse(text);
        StringBuilder builder = new StringBuilder();
        builder.append("summary: dns-settings.json\n").append("profile: SHORT\n");
        if (root == null || !root.isObject()) {
            builder.append("parse_error: true\nresolvers: 0\nlocal_records: 0\nlocal_zones: 0\nfiltered_peers: 0\n");
            return builder.toString().getBytes(StandardCharsets.UTF_8);
        }
        int resolvers = sizeOf(root.path("resolverConfigs"));
        int records = sizeOf(root.path("localDnsRecords"));
        int zones = sizeOf(root.path("localDnsZones"));
        int peers = Math.max(sizeOf(root.path("filteredPeers")), sizeOf(root.path("filteredPeersDefaultAllow")));
        boolean secureDns = root.has("secureDns") && !root.path("secureDns").isNull();
        builder.append("resolvers: ").append(resolvers).append('\n')
                .append("local_records: ").append(records).append('\n')
                .append("local_zones: ").append(zones).append('\n')
                .append("filtered_peers: ").append(peers).append('\n')
                .append("secure_dns: ").append(secureDns).append('\n');
        return builder.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] dnsStateSummary(String text) {
        JsonNode root = parse(text);
        StringBuilder builder = new StringBuilder();
        builder.append("summary: dns-state.json\n").append("profile: SHORT\n");
        if (root == null || !root.isObject()) {
            builder.append("parse_error: true\nenabled: false\nresolver_by_device_count: 0\n");
            return builder.toString().getBytes(StandardCharsets.UTF_8);
        }
        boolean enabled = root.path("enabled").isBoolean() && root.path("enabled").asBoolean();
        int deviceResolvers = sizeOf(root.path("resolverByDeviceId"));
        builder.append("enabled: ").append(enabled).append('\n')
                .append("resolver_by_device_count: ").append(deviceResolvers).append('\n');
        return builder.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] tasksSummary(String relativePath, String text) {
        JsonNode root = parse(text);
        StringBuilder builder = new StringBuilder();
        builder.append("summary: ").append(relativePath).append('\n').append("profile: SHORT\n");
        if (root == null || !root.isObject()) {
            builder.append("parse_error: true\ntasks: 0\nentries: 0\nerrors: 0\n");
            return builder.toString().getBytes(StandardCharsets.UTF_8);
        }
        int tasks = root.size();
        int entries = 0;
        int errors = 0;
        var fields = root.fields();
        while (fields.hasNext()) {
            var field = fields.next();
            entries += countTaskEntries(field.getValue());
            errors += countTaskErrors(field.getValue());
        }
        builder.append("tasks: ").append(tasks).append('\n')
                .append("entries: ").append(entries).append('\n')
                .append("errors: ").append(errors).append('\n');
        return builder.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static int countTaskEntries(JsonNode node) {
        if (node == null || node.isNull()) {
            return 0;
        }
        if (node.isArray()) {
            return node.size();
        }
        if (node.isObject()) {
            if (node.has("success") || node.has("failed") || node.has("status") || node.has("error")
                    || node.has("taskName") || node.has("startTime") || node.has("duration")) {
                return 1;
            }
            int count = 0;
            var children = node.elements();
            while (children.hasNext()) {
                count += countTaskEntries(children.next());
            }
            return count;
        }
        return 0;
    }

    private static int countTaskErrors(JsonNode node) {
        if (node == null || node.isNull()) {
            return 0;
        }
        int count = 0;
        if (node.isArray()) {
            for (JsonNode child : node) {
                count += countTaskErrors(child);
            }
            return count;
        }
        if (node.isObject()) {
            for (var field : iterable(node.fields())) {
                String name = field.getKey().toLowerCase(Locale.ROOT);
                JsonNode value = field.getValue();
                if (("success".equals(name) || "successful".equals(name)) && value.isBoolean() && !value.asBoolean()) {
                    count++;
                } else if (("failed".equals(name) || "failure".equals(name)) && value.isBoolean() && value.asBoolean()) {
                    count++;
                } else if ("error".equals(name) && ((value.isTextual() && !value.asText().isEmpty())
                        || (value.isBoolean() && value.asBoolean()))) {
                    count++;
                } else if ("status".equals(name) && value.isTextual()
                        && ("FAILED".equalsIgnoreCase(value.asText()) || "ERROR".equalsIgnoreCase(value.asText()))) {
                    count++;
                } else {
                    count += countTaskErrors(value);
                }
            }
        }
        return count;
    }

    private static <T> Iterable<T> iterable(java.util.Iterator<T> iterator) {
        java.util.List<T> list = new java.util.ArrayList<>();
        while (iterator.hasNext()) {
            list.add(iterator.next());
        }
        return list;
    }
}
