package org.eblocker.server.http.service.diagnostics;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.http.service.DiagnosticsReportService;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * In-JVM mirror of the independent Python scanner used by P4 (#103). Loads
 * the same tools/diagnostics-anonymization-scan/rules.json so Maven fails on
 * marker/secret leaks even without Python and the rules cannot drift.
 */
public final class MarkerLeakScanner {
    static final String RULES_RELATIVE_PATH = "tools/diagnostics-anonymization-scan/rules.json";
    private static final Set<String> DETAIL_MARKER_FREE_ENTRIES = Set.of(
            DiagnosticsReportBuilder.README_ENTRY,
            DiagnosticsReportBuilder.MANIFEST_ENTRY,
            DiagnosticsReportService.PREFIX + "netty-pool.txt",
            DiagnosticsReportService.PREFIX + "network-packet-info.log");

    private static volatile Rules cachedRules;

    private MarkerLeakScanner() {
    }

    public static final class Rules {
        public final Path path;
        public final List<Pattern> catchAllMarkers;
        public final Map<String, List<Pattern>> markerClasses;
        public final List<SecretRule> secretRules;
        public final Pattern keyFileName;
        public final Map<String, List<String>> allowlisted;
        public final Set<String> knownSectionIds;
        public final List<String> sectionIdPrefixes;

        private Rules(Path path, List<Pattern> catchAllMarkers, Map<String, List<Pattern>> markerClasses,
                      List<SecretRule> secretRules, Pattern keyFileName, Map<String, List<String>> allowlisted,
                      Set<String> knownSectionIds, List<String> sectionIdPrefixes) {
            this.path = path;
            this.catchAllMarkers = catchAllMarkers;
            this.markerClasses = markerClasses;
            this.secretRules = secretRules;
            this.keyFileName = keyFileName;
            this.allowlisted = allowlisted;
            this.knownSectionIds = knownSectionIds;
            this.sectionIdPrefixes = sectionIdPrefixes;
        }
    }

    public static final class SecretRule {
        public final String id;
        public final Pattern pattern;

        private SecretRule(String id, Pattern pattern) {
            this.id = id;
            this.pattern = pattern;
        }
    }

    public static final class ScanResult {
        public final boolean piiEnforced;
        public final Map<String, Integer> markerHits;
        public final Map<String, Integer> rawMarkersPresent;
        public final int catchAllHits;
        public final int rawCatchAllHits;
        public final Map<String, Integer> secretHits;
        public final List<String> keyFileHits;
        public final Map<String, Map<String, Integer>> allowlistedCounts;

        private ScanResult(boolean piiEnforced, Map<String, Integer> markerHits,
                           Map<String, Integer> rawMarkersPresent, int catchAllHits, int rawCatchAllHits,
                           Map<String, Integer> secretHits, List<String> keyFileHits,
                           Map<String, Map<String, Integer>> allowlistedCounts) {
            this.piiEnforced = piiEnforced;
            this.markerHits = markerHits;
            this.rawMarkersPresent = rawMarkersPresent;
            this.catchAllHits = catchAllHits;
            this.rawCatchAllHits = rawCatchAllHits;
            this.secretHits = secretHits;
            this.keyFileHits = keyFileHits;
            this.allowlistedCounts = allowlistedCounts;
        }

        public int markerHitTotal() {
            int total = 0;
            for (int value : markerHits.values()) {
                total += value;
            }
            return total;
        }

        public int secretHitTotal() {
            int total = 0;
            for (int value : secretHits.values()) {
                total += value;
            }
            return total;
        }

        public int rawMarkerTotal() {
            int total = 0;
            for (int value : rawMarkersPresent.values()) {
                total += value;
            }
            return total;
        }

        public boolean isClean() {
            if (secretHitTotal() > 0 || !keyFileHits.isEmpty()) {
                return false;
            }
            // Enforced marker hits include README/manifest/no-PII entries even in DETAIL.
            return markerHitTotal() == 0 && catchAllHits == 0;
        }
    }

    public static Rules load() {
        Rules rules = cachedRules;
        if (rules == null) {
            synchronized (MarkerLeakScanner.class) {
                rules = cachedRules;
                if (rules == null) {
                    rules = load(resolveRulesPath());
                    cachedRules = rules;
                }
            }
        }
        return rules;
    }

    static Path resolveRulesPath() {
        String override = System.getProperty("diagnostics.rules.file");
        if (override != null && !override.isBlank()) {
            Path path = Paths.get(override).toAbsolutePath().normalize();
            if (Files.isRegularFile(path)) {
                return path;
            }
            throw new IllegalStateException("diagnostics.rules.file does not exist: " + path);
        }
        Path start = Paths.get(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
        for (Path dir = start; dir != null; dir = dir.getParent()) {
            Path candidate = dir.resolve(RULES_RELATIVE_PATH);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Could not locate " + RULES_RELATIVE_PATH + " from " + start);
    }

    public static Rules load(Path rulesPath) {
        try {
            JsonNode root = new ObjectMapper().readTree(Files.readAllBytes(rulesPath));
            List<Pattern> catchAll = new ArrayList<>();
            for (JsonNode marker : root.path("catchAllMarkers")) {
                catchAll.add(Pattern.compile(Pattern.quote(marker.asText())));
            }
            Map<String, List<Pattern>> classes = new LinkedHashMap<>();
            JsonNode classesNode = root.path("markerClasses");
            if (!classesNode.isObject() || classesNode.isEmpty()) {
                throw new IllegalStateException("rules.json has no markerClasses");
            }
            classesNode.fields().forEachRemaining(entry -> {
                List<Pattern> patterns = compilePatterns(entry.getValue());
                classes.put(entry.getKey(), patterns);
            });
            List<SecretRule> secretRules = new ArrayList<>();
            if (!root.path("secretMarkers").isMissingNode()) {
                int index = 1;
                for (JsonNode node : root.path("secretMarkers")) {
                    secretRules.add(new SecretRule("secret_marker_" + index, compilePattern(node, false)));
                    index++;
                }
            }
            if (!root.path("secretPatterns").isMissingNode()) {
                int index = 1;
                for (JsonNode node : root.path("secretPatterns")) {
                    String id = node.hasNonNull("id") ? node.get("id").asText() : "secret_pattern_" + index;
                    secretRules.add(new SecretRule(id, compilePattern(node, false)));
                    index++;
                }
            }
            if (secretRules.isEmpty()) {
                throw new IllegalStateException("rules.json has no secret patterns");
            }
            JsonNode keyNode = root.path("keyFileNamePattern");
            Pattern keyFileName = compilePattern(keyNode, false);
            Map<String, List<String>> allowlisted = new LinkedHashMap<>();
            root.path("allowlistedRemnants").fields().forEachRemaining(entry -> {
                List<String> values = new ArrayList<>();
                for (JsonNode value : entry.getValue()) {
                    values.add(value.asText());
                }
                allowlisted.put(entry.getKey(), values);
            });
            Set<String> exactIds = new LinkedHashSet<>();
            for (JsonNode id : root.path("sectionRegistry").path("exactIds")) {
                exactIds.add(id.asText());
            }
            List<String> prefixIds = new ArrayList<>();
            for (JsonNode prefix : root.path("sectionRegistry").path("prefixIds")) {
                prefixIds.add(prefix.asText());
            }
            return new Rules(rulesPath.toAbsolutePath().normalize(), catchAll, classes, secretRules,
                    keyFileName, allowlisted, exactIds, prefixIds);
        } catch (IOException e) {
            throw new IllegalStateException("Could not load rules.json from " + rulesPath, e);
        }
    }

    private static List<Pattern> compilePatterns(JsonNode classNode) {
        boolean defaultIgnoreCase = classNode.path("ignoreCase").asBoolean(false);
        List<Pattern> patterns = new ArrayList<>();
        for (JsonNode entry : classNode.path("patterns")) {
            patterns.add(compilePattern(entry, defaultIgnoreCase));
        }
        if (patterns.isEmpty()) {
            throw new IllegalStateException("marker class has no patterns");
        }
        return patterns;
    }

    private static Pattern compilePattern(JsonNode entry, boolean defaultIgnoreCase) {
        String regex;
        boolean ignoreCase = defaultIgnoreCase;
        if (entry.isTextual()) {
            regex = entry.asText();
        } else if (entry.isObject()) {
            regex = entry.path("regex").asText();
            if (entry.has("ignoreCase")) {
                ignoreCase = entry.get("ignoreCase").asBoolean();
            }
        } else {
            throw new IllegalStateException("invalid pattern entry in rules.json");
        }
        if (regex == null || regex.isEmpty()) {
            throw new IllegalStateException("empty regex in rules.json");
        }
        return Pattern.compile(regex, ignoreCase ? Pattern.CASE_INSENSITIVE : 0);
    }

    public static ScanResult scanEntries(Map<String, byte[]> entries, DiagnosticsProfile profile) {
        return scan(entries, profile);
    }

    public static ScanResult scanRawEntries(Map<String, byte[]> entries) {
        return scan(entries, null);
    }

    public static ScanResult scanPreview(byte[] previewJson) {
        Rules rules = load();
        Accumulator acc = new Accumulator(rules, true);
        acc.scanBytes(previewJson, true);
        for (String value : flattenAllowlisted(rules)) {
            int count = countLiteral(new String(previewJson, StandardCharsets.UTF_8), value);
            if (count > 0) {
                acc.recordAllowlisted(rules, value, count);
            }
        }
        return acc.toResult();
    }

    public static ScanResult scanRawFixture(Map<String, byte[]> rawEntries) {
        return scanRawEntries(rawEntries);
    }

    private static ScanResult scan(Map<String, byte[]> entries, DiagnosticsProfile profile) {
        Rules rules = load();
        boolean rawFixtureScan = profile == null;
        boolean detailRawContent = profile == DiagnosticsProfile.DETAIL;
        Accumulator acc = new Accumulator(rules, profile != null && !detailRawContent);
        Map<String, byte[]> sorted = new LinkedHashMap<>();
        entries.keySet().stream().sorted().forEach(key -> sorted.put(key, entries.get(key)));
        for (Map.Entry<String, byte[]> entry : sorted.entrySet()) {
            byte[] nameBytes = entry.getKey().getBytes(StandardCharsets.UTF_8);
            // Entry names must never contain markers, even in DETAIL.
            acc.scanBytes(nameBytes, true);
            byte[] data = entry.getValue() == null ? new byte[0] : entry.getValue();
            boolean enforceEntryPii = !rawFixtureScan
                    && (!detailRawContent || DETAIL_MARKER_FREE_ENTRIES.contains(entry.getKey()));
            acc.scanBytes(data, enforceEntryPii);
            if (rules.keyFileName.matcher(entry.getKey()).find()) {
                acc.keyFileHits.add(entry.getKey());
            }
            String utf8 = new String(data, StandardCharsets.UTF_8);
            String latin1 = new String(data, StandardCharsets.ISO_8859_1);
            for (String value : flattenAllowlisted(rules)) {
                int count = Math.max(countLiteral(utf8, value), countLiteral(latin1, value));
                if (count > 0) {
                    acc.recordAllowlisted(rules, value, count);
                }
            }
        }
        return acc.toResult();
    }

    private static List<String> flattenAllowlisted(Rules rules) {
        List<String> values = new ArrayList<>();
        for (List<String> category : rules.allowlisted.values()) {
            values.addAll(category);
        }
        return values;
    }

    private static final class Accumulator {
        private final Rules rules;
        private final boolean piiEnforced;
        private final Map<String, Integer> markerHits = new LinkedHashMap<>();
        private final Map<String, Integer> rawMarkersPresent = new LinkedHashMap<>();
        private final Map<String, Integer> secretHits = new LinkedHashMap<>();
        private final Set<String> keyFileHits = new LinkedHashSet<>();
        private final Map<String, Map<String, Integer>> allowlistedCounts = new LinkedHashMap<>();
        private int catchAllHits;
        private int rawCatchAllHits;

        private Accumulator(Rules rules, boolean piiEnforced) {
            this.rules = rules;
            this.piiEnforced = piiEnforced;
            for (String name : rules.markerClasses.keySet()) {
                markerHits.put(name, 0);
                rawMarkersPresent.put(name, 0);
            }
            for (SecretRule secretRule : rules.secretRules) {
                secretHits.put(secretRule.id, 0);
            }
        }

        private void scanBytes(byte[] data, boolean enforcePii) {
            String utf8 = new String(data, StandardCharsets.UTF_8);
            String latin1 = new String(data, StandardCharsets.ISO_8859_1);
            boolean same = utf8.equals(latin1);
            for (Map.Entry<String, List<Pattern>> entry : rules.markerClasses.entrySet()) {
                int total = 0;
                for (Pattern pattern : entry.getValue()) {
                    total += countMax(pattern, utf8, latin1, same);
                }
                if (enforcePii) {
                    markerHits.merge(entry.getKey(), total, Integer::sum);
                } else {
                    rawMarkersPresent.merge(entry.getKey(), total, Integer::sum);
                }
            }
            int catchAll = 0;
            for (Pattern pattern : rules.catchAllMarkers) {
                catchAll += countMax(pattern, utf8, latin1, same);
            }
            if (enforcePii) {
                catchAllHits += catchAll;
            } else {
                rawCatchAllHits += catchAll;
            }
            for (SecretRule secretRule : rules.secretRules) {
                int count = countMax(secretRule.pattern, utf8, latin1, same);
                secretHits.merge(secretRule.id, count, Integer::sum);
            }
        }

        private void recordAllowlisted(Rules rules, String value, int count) {
            for (Map.Entry<String, List<String>> category : rules.allowlisted.entrySet()) {
                if (category.getValue().contains(value)) {
                    allowlistedCounts
                            .computeIfAbsent(category.getKey(), k -> new LinkedHashMap<>())
                            .merge(value, count, Integer::sum);
                    return;
                }
            }
        }

        private ScanResult toResult() {
            return new ScanResult(piiEnforced,
                    Collections.unmodifiableMap(new LinkedHashMap<>(markerHits)),
                    Collections.unmodifiableMap(new LinkedHashMap<>(rawMarkersPresent)),
                    catchAllHits,
                    rawCatchAllHits,
                    Collections.unmodifiableMap(new LinkedHashMap<>(secretHits)),
                    Collections.unmodifiableList(new ArrayList<>(keyFileHits)),
                    Collections.unmodifiableMap(new LinkedHashMap<>(allowlistedCounts)));
        }
    }

    private static int countMax(Pattern pattern, String utf8, String latin1, boolean same) {
        int countUtf8 = count(pattern, utf8);
        if (same) {
            return countUtf8;
        }
        return Math.max(countUtf8, count(pattern, latin1));
    }

    private static int count(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static int countLiteral(String text, String literal) {
        if (literal == null || literal.isEmpty() || text.isEmpty()) {
            return 0;
        }
        int count = 0;
        int index = text.indexOf(literal);
        while (index >= 0) {
            count++;
            index = text.indexOf(literal, index + literal.length());
        }
        return count;
    }
}
