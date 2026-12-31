package org.eblocker.server.common.data;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.recorder.RecordedDomainBin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;

class HistoryArchiveTest extends org.eblocker.server.common.EmbeddedRedisTestBase {
    @Test
    void resolverOverflowPreservesDuplicatesAndIpv6BeforeAcknowledgement() throws Exception {
        HistoryArchive archive = new HistoryArchive(temp, mapper);
        var dns = new org.eblocker.server.common.data.dns.JedisDnsDataSource(jedisPool);
        var injected = dns.getClass().getDeclaredField("archive");
        injected.setAccessible(true);
        injected.set(dns, archive);
        String key = "dns_stats_pending:2001:db8::1";
        String scalar = "dns_stats:202601010000:192.0.2.1:queries";
        try (var redis = jedisPool.getResource()) {
            redis.set(scalar, "12");
            redis.rpush("dns_cache_stats_pending", "cache-window");
            for (int i = 0; i < 1027; i++) redis.rpush(key, i == 1026 ? "last" : "duplicate");
            dns.deleteEventsBefore(Instant.now());
            assertEquals(0, redis.llen(key));
            assertEquals(0, redis.llen("dns_cache_stats_pending"));
            assertEquals("12", redis.get(scalar));
            int cached = 0;
            int total = 0;
            int last = 0;
            try (var files = Files.walk(temp.resolve("dns"))) {
                for (Path file : files.filter(f -> f.toString().endsWith(".json.gz")).toList()) {
                    try (var in = new GZIPInputStream(Files.newInputStream(file))) {
                        var batch = mapper.readTree(in);
                        if (batch.has("dns_cache_stats_pending")) {
                            assertEquals("cache-window", batch.get("dns_cache_stats_pending").get(0).asText());
                            cached++;
                            continue;
                        }
                        for (var item : batch.get(key)) {
                            if ("last".equals(item.asText())) last++;
                            total++;
                        }
                    }
                }
            }
            assertEquals(1, cached);
            assertEquals(1027, total);
            assertEquals(1, last);
        }
    }

    @Test
    void failedArchiveLeavesResolverQueueUntouched() throws Exception {
        Files.createSymbolicLink(temp.resolve("dns"), temp);
        var dns = new org.eblocker.server.common.data.dns.JedisDnsDataSource(jedisPool);
        var injected = dns.getClass().getDeclaredField("archive");
        injected.setAccessible(true);
        injected.set(dns, new HistoryArchive(temp, mapper));
        try (var redis = jedisPool.getResource()) {
            redis.rpush("dns_stats_pending:test", "original");
            assertThrows(java.io.UncheckedIOException.class, () -> dns.deleteEventsBefore(Instant.now()));
            assertEquals(1, redis.llen("dns_stats_pending:test"));
        }
    }

    @TempDir Path temp;
    final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void oldRedisIntervalsSurviveTransitionAndOrdinaryExpiry() throws Exception {
        HistoryArchive archive = new HistoryArchive(temp, mapper);
        JedisDomainRecordingDataSource store = new JedisDomainRecordingDataSource(jedisPool, mapper, 86400);
        Instant start = Instant.parse("2020-01-01T00:00:00Z");
        RecordedDomainBin old = new RecordedDomainBin(start, start.plusSeconds(3600));
        old.update("old.example", false, false);
        String device = "device:abcdef123456";
        String key = "recorded_domains:" + device + ":" + start.toEpochMilli();
        try (var redis = jedisPool.getResource()) {
            redis.set(key, mapper.writeValueAsString(old));
            redis.expire(key, 120);
            store.archiveExisting(archive);
            assertFalse(redis.exists(key));
            try (var paths = Files.walk(temp.resolve("firewall"))) {
                Path file = paths.filter(path -> path.toString().endsWith(".json.gz")).findFirst().orElseThrow();
                try (var in = new GZIPInputStream(Files.newInputStream(file))) {
                    assertEquals(1, mapper.readValue(in, RecordedDomainBin.class).getRequests().get("old.example").getCount());
                }
            }
        }
    }

    @Test
    void settingsSurviveRestartAndRejectUnboundedOrUnknownSettings() throws IOException {
        HistoryArchive archive = new HistoryArchive(temp, mapper);
        Map<String, Integer> settings = new LinkedHashMap<>();
        for (String key : List.of("events", "https", "dns", "firewall", "filter", "usage")) settings.put(key, 6);
        settings.put("reserveMiB", 512);
        archive.configure(settings);
        assertEquals(settings, new HistoryArchive(temp, mapper).status().get("settings"));
        settings.put("firewall", 0);
        assertThrows(IllegalArgumentException.class, () -> archive.configure(settings));
        settings.put("firewall", 1);
        settings.put("deleteAfter", 1);
        assertThrows(IllegalArgumentException.class, () -> archive.configure(settings));
        assertThrows(IllegalArgumentException.class, () -> archive.append("../etc", 1));
    }

    @Test
    void retainedSegmentsAreReadableAndPurgeIsDeviceScoped() throws IOException {
        HistoryArchive archive = new HistoryArchive(temp, mapper);
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        RecordedDomainBin bin = new RecordedDomainBin(start, start.plusSeconds(3600));
        bin.update("same.example", true, false);
        String a = "device:abcdef123456";
        archive.firewall(a, start, bin);
        archive.firewall("device:abcdef123457", start, bin);
        bin.update("same.example", false, false);
        archive.firewall(a, start, bin);
        Path record = temp.resolve("firewall/abcdef123456/20260101-000000-24h/" + start.toEpochMilli() + ".json.gz");
        try (var in = new GZIPInputStream(Files.newInputStream(record))) {
            assertEquals(2, mapper.readValue(in, RecordedDomainBin.class).getRequests().get("same.example").getCount());
        }
        archive.append("events", List.of("one"));
        archive.append("events", List.of("two"));
        assertThrows(IllegalArgumentException.class, () -> archive.purgeFirewall("*"));
        archive.purgeFirewall(a);
        assertFalse(Files.exists(record));
        try (var all = Files.walk(temp)) {
            assertEquals(3, all.filter(p -> p.toString().endsWith(".json.gz")).count());
        }
    }

    @Test
    void refusingSymlinkLeavesSourceAndReportsFailure() throws IOException {
        HistoryArchive archive = new HistoryArchive(temp, mapper);
        Files.createSymbolicLink(temp.resolve("events"), temp);
        assertThrows(java.io.UncheckedIOException.class, () -> archive.append("events", List.of("source")));
        assertEquals(true, archive.status().get("warning"));
    }
}
