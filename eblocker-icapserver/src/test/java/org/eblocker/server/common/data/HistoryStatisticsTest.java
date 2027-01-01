package org.eblocker.server.common.data;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class HistoryStatisticsTest {
    @TempDir Path temp;
    final ObjectMapper json = new ObjectMapper();
    final HistoryStatistics service = new HistoryStatistics(json, null, null, null);

    @Test
    void combinesAllCategoriesWithOneContributionPerSourceAndCheckpoint() throws Exception {
        Path live = temp.resolve("live"), imports = Files.createDirectory(temp.resolve("imports"));
        HistoryArchive archive = new HistoryArchive(live, json);
        archive.firewall("device:000000000001", Instant.EPOCH, Map.of("requests", Map.of("x", Map.of("count", 2))));
        var settings = new HashMap<>(Map.of("firewall", 1, "filter", 1, "events", 1, "usage", 1, "dns", 1, "https", 1, "reserveMiB", 512));
        archive.configure(settings);
        archive.firewall("device:000000000001", Instant.EPOCH, Map.of("requests",
                Map.of("x", Map.of("count", 4, "patternBlocked", 1, "patternPassed", 2))));
        archive.append("dns", Map.of("dns_stats:example", List.of("a", "a"),
                "dns_cache_stats_pending", List.of("{\"hits\":6,\"misses\":9}")));
        archive.append("events", List.of("one", "two"));
        archive.append("https", List.of(Map.of("occurrences", List.of(1, 2))));
        archive.append("usage", Map.of("events", List.of("start")));
        archive.append("filter", Map.of("same-key", "5"));
        archive.append("filter", Map.of("same-key", "8"));
        UUID id = UUID.randomUUID();
        for (int i = 1; i <= 3; i++) {
            var values = new HashMap<String, Long>();
            for (String key : List.of("requests","patterns","resolver","hits","misses","filter","events","https","usage"))
                values.put(key, (long)i);
            Path file = Files.createDirectory(imports.resolve("history-" + i)).resolve("statistics-v1.json");
            json.writeValue(file.toFile(), Map.of("source", i == 3 ? UUID.randomUUID() : id, "at", i, "values", values));
        }
        var result = service.status(live, imports, false);
        assertEquals(2, result.get("sources"));
        assertEquals(Map.of("requests",9L,"patterns",8L,"resolver",7L,"hits",11L,"misses",14L,
                "filter",13L,"events",7L,"https",7L,"usage",6L), result.get("total"));
        assertEquals(result, service.status(live, imports, false));
    }

    @Test
    void legacySectionsRemainReadableAndBadDataIsNotSilentlyDiscarded() throws Exception {
        Path dir = temp.resolve("history-legacy");
        new HistoryArchive(dir, json).append("events", List.of("a"));
        var result = service.status(temp.resolve("empty"), temp, false);
        assertEquals(1, result.get("legacy"));
        assertEquals(1L, ((Map<?,?>)result.get("total")).get("events"));
        Files.writeString(dir.resolve("statistics-v1.json"), "{");
        assertThrows(java.io.IOException.class, () -> service.status(temp.resolve("empty"), temp, false));
    }
}
