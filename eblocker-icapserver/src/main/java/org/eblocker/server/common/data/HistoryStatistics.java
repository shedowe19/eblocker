package org.eblocker.server.common.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
import org.eblocker.server.common.squid.FailedConnectionsEntity;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Read-only combination of imported and local measurements. Never populate a live policy or session from a backup. */
@Singleton
public final class HistoryStatistics {
    private static final Path ACTIVE = Path.of("/var/lib/eblocker-history");
    private static final Path IMPORTS = Path.of("/var/lib/eblocker-history-imports");
    private static final String SNAPSHOT = "statistics-v1.json";
    private static final List<String> FIELDS = List.of("requests", "patterns", "resolver", "hits", "misses",
            "filter", "events", "https", "usage");
    private final ObjectMapper json;
    private final JedisPool pool;
    private final DataSource source;
    private final DomainRequestRecorder recorder;

    @Inject
    public HistoryStatistics(ObjectMapper json, JedisPool pool, DataSource source, DomainRequestRecorder recorder) {
        this.json = json;
        this.pool = pool;
        this.source = source;
        this.recorder = recorder;
    }

    private static class Counts {
        final Map<String, Long> totals = new LinkedHashMap<>();
        final Map<String, Long> checkpoints = new HashMap<>();

        Counts() {
            FIELDS.forEach(key -> totals.put(key, 0L));
        }

        void add(String key, long number) {
            if (number < 0) throw new IllegalArgumentException("Invalid counter");
            totals.merge(key, number, Math::addExact);
        }

        void checkpoint(String key, String identity, long number) {
            if (number < 0) throw new IllegalArgumentException("Invalid counter");
            String id = key + "/" + identity;
            long previous = checkpoints.getOrDefault(id, 0L);
            if (number > previous) {
                add(key, number - previous);
                checkpoints.put(id, number);
            }
        }

        void combine(Map<String, Long> other) {
            other.forEach(this::add);
        }
    }

    private static long number(JsonNode node) {
        if (!node.isTextual() && !node.isIntegralNumber()) throw new IllegalArgumentException("Missing counter");
        return Long.parseLong(node.asText());
    }

    private static void firewall(Counts counts, String identity, JsonNode bin) {
        JsonNode requests = bin.required("requests");
        if (!requests.isObject()) throw new IllegalArgumentException("Invalid domain bin");
        long count = 0, patterns = 0;
        for (JsonNode domain : requests) {
            count = Math.addExact(count, number(domain.path("count")));
            patterns = Math.addExact(patterns, Math.addExact(domain.path("patternPassed").asLong(),
                    domain.path("patternBlocked").asLong()));
        }
        counts.checkpoint("requests", identity, count);
        counts.checkpoint("patterns", identity, patterns);
    }

    private void cache(Counts counts, String value) throws IOException {
        JsonNode record = json.readTree(value);
        counts.add("hits", number(record.path("hits")));
        counts.add("misses", number(record.path("misses")));
    }

    private void archived(Counts counts, Path root) throws IOException {
        for (String group : List.of("firewall", "filter", "events", "usage", "https", "dns")) {
            Path dir = root.resolve(group);
            if (Files.notExists(dir, NOFOLLOW_LINKS)) continue;
            try (var files = Files.walk(dir, 3)) {
                Iterator<Path> it = files.iterator();
                while (it.hasNext()) {
                    Path f = it.next();
                    String name = f.getFileName().toString();
                    if (!name.endsWith(".json.gz") || !Files.isRegularFile(f, NOFOLLOW_LINKS)) continue;
                    JsonNode data;
                    try (var in = new GZIPInputStream(Files.newInputStream(f, NOFOLLOW_LINKS))) {
                        byte[] bytes = in.readNBytes(8 * 1024 * 1024 + 1);
                        if (bytes.length > 8 * 1024 * 1024) throw new IOException("Oversized history record");
                        data = json.readTree(bytes);
                    }
                    switch (group) {
                        case "firewall" -> firewall(counts, dir.relativize(f).getName(0) + ":" +
                                name.substring(0, name.length() - 8), data);
                        case "filter" -> data.fields().forEachRemaining(e ->
                                counts.checkpoint("filter", e.getKey(), number(e.getValue())));
                        case "usage" -> counts.add("usage", data.required("events").size());
                        case "events" -> counts.add("events", data.size());
                        case "https" -> {
                            for (JsonNode entry : data) counts.add("https", entry.required("occurrences").size());
                        }
                        case "dns" -> {
                            var entries = data.fields();
                            while (entries.hasNext()) {
                                var e = entries.next();
                                if (e.getKey().equals("dns_cache_stats_pending")) {
                                    for (JsonNode row : e.getValue()) cache(counts, row.asText());
                                } else if (e.getValue().isArray()) counts.add("resolver", e.getValue().size());
                            }
                        }
                    }
                }
            }
        }
    }

    private void live(Counts counts) throws IOException {
        try (Jedis jedis = pool.getResource()) {
            counts.add("events", jedis.llen("events"));
            for (String key : JedisUtils.scanKeys(jedis, "recorded_domains:device:*")) {
                if (!key.matches("recorded_domains:device:[a-fA-F0-9]{12}:[0-9]+")) continue;
                String value = jedis.get(key);
                if (value != null) firewall(counts, key.substring("recorded_domains:device:".length()), json.readTree(value));
            }
            for (String key : JedisUtils.scanKeys(jedis, "*_stats:*")) {
                if (key.matches("[^:]+_stats:[0-9]{12}Z?:[^:]+:.+") && "string".equals(jedis.type(key))) {
                    String value = jedis.get(key);
                    if (value != null) counts.checkpoint("filter", key, Long.parseLong(value));
                } else if (key.startsWith("dns_stats:") && "list".equals(jedis.type(key))) {
                    counts.add("resolver", jedis.llen(key));
                }
            }
            for (String key : JedisUtils.scanKeys(jedis, "dns_stats_pending:*")) counts.add("resolver", jedis.llen(key));
            for (String field : List.of("hits", "misses")) {
                String value = jedis.hget("dns_cache_stats", field);
                if (value != null) counts.add(field, Long.parseLong(value));
            }
            long n = jedis.llen("dns_cache_stats_pending");
            for (long i = 0; i < n; i += 512) {
                for (String row : jedis.lrange("dns_cache_stats_pending", i, i + 511)) cache(counts, row);
            }
        }
        var failures = source.get(FailedConnectionsEntity.class);
        if (failures != null && failures.getFailedConnections() != null) {
            for (var entry : failures.getFailedConnections()) counts.add("https", entry.getOccurrences().size());
        }
        for (var account : source.getAll(UsageChangeEvents.class)) {
            if (account.getEvents() != null) counts.add("usage", account.getEvents().size());
        }
    }

    public synchronized Map<String, Object> status() throws IOException {
        return status(ACTIVE, IMPORTS, true);
    }

    Map<String, Object> status(Path root, Path imports, boolean includeLive) throws IOException {
        Counts local = new Counts(), historical = new Counts();
        archived(local, root);
        if (includeLive) live(local);
        Map<UUID, JsonNode> newest = new HashMap<>();
        int legacy = 0;
        if (Files.isDirectory(imports, NOFOLLOW_LINKS)) {
            try (var dirs = Files.newDirectoryStream(imports, "history-*")) {
                for (Path dir : dirs) {
                    if (!Files.isDirectory(dir, NOFOLLOW_LINKS)) continue;
                    Path summary = dir.resolve(SNAPSHOT);
                    if (!Files.exists(summary, NOFOLLOW_LINKS)) {
                        Counts old = new Counts();
                        archived(old, dir);
                        historical.combine(old.totals);
                        legacy++;
                        continue;
                    }
                    JsonNode data = json.readTree(Files.readAllBytes(summary));
                    UUID id = UUID.fromString(data.required("source").asText());
                    newest.merge(id, data, (a, b) -> number(a.required("at")) >= number(b.required("at")) ? a : b);
                }
            }
        }
        for (JsonNode data : newest.values()) {
            for (String field : FIELDS) historical.add(field, number(data.required("values").required(field)));
        }
        Counts total = new Counts();
        total.combine(local.totals);
        total.combine(historical.totals);
        return Map.of("local", local.totals, "restored", historical.totals, "total", total.totals,
                "sources", newest.size() + legacy, "legacy", legacy);
    }

    /** Persist only this installation's contribution. Earlier restored generations remain separate. */
    public synchronized void checkpoint() throws IOException {
        recorder.saveCurrent();
        Files.createDirectories(ACTIVE);
        Path output = ACTIVE.resolve(SNAPSHOT);
        UUID id = Files.exists(output, NOFOLLOW_LINKS)
                ? UUID.fromString(json.readTree(Files.readAllBytes(output)).required("source").asText())
                : UUID.randomUUID();
        Counts counts = new Counts();
        archived(counts, ACTIVE);
        live(counts);
        Path temp = Files.createTempFile(ACTIVE, ".statistics-", ".tmp");
        try {
            Files.write(temp, json.writeValueAsBytes(Map.of("source", id, "at", System.currentTimeMillis(),
                    "values", counts.totals)));
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(temp, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
