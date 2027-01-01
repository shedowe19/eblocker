/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.common.data.dns;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.JedisUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.Pipeline;
import redis.clients.jedis.Response;
import redis.clients.jedis.params.ScanParams;
import redis.clients.jedis.resps.ScanResult;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

@Singleton
public class JedisDnsDataSource implements DnsDataSource {

    private static final Logger log = LoggerFactory.getLogger(JedisDnsDataSource.class);

    private static final String KEY_PREFIX_EVENTS = "dns_stats:";
    private static final String KEY_PATTERN_EVENTS = "dns_stats:*";
    private static final String KEY_PREFIX_LOCAL_ZONE_STATS = "dns_localzone_stats:";
    private static final String KEY_PATTERN_LOCAL_ZONE_STATS = KEY_PREFIX_LOCAL_ZONE_STATS + "*";
    private static final String KEY_CACHE_STATS = "dns_cache_stats";
    private static final String KEY_CACHE_BINS = "dns_cache_bins";
    private static final int CACHE_BINS_SCAN_COUNT = 500;
    private static final int MAX_CACHE_BINS_SCAN_ITERATIONS = 50;
    private static final int MAX_CACHE_BIN_FIELDS = 6000;
    private static final int MAX_CACHE_BINS = 3000;

    private final JedisPool jedisPool;

    @Inject
    private org.eblocker.server.common.data.HistoryArchive archive;

    @Inject
    public JedisDnsDataSource(JedisPool jedisPool) {
        this.jedisPool = jedisPool;
    }

    @Override
    public List<ResolverEvent> getEventsByResolver(String resolver) {
        try (Jedis jedis = jedisPool.getResource()) {
            Map<String, List<ResolverEvent>> eventsByResolver = getEventsByResolver(jedis, Collections.singleton(KEY_PREFIX_EVENTS + resolver));
            List<ResolverEvent> events = eventsByResolver.get(resolver);
            return events != null ? events : Collections.emptyList();
        }
    }

    @Override
    public void deleteEventsBefore(Instant t) {
        try (Jedis jedis = jedisPool.getResource()) {
            if (archive != null) {
                drainOverflow(jedis, "dns_cache_stats_pending");
                for (String pending : JedisUtils.scanKeys(jedis, "dns_stats_pending:*")) {
                    drainOverflow(jedis, pending);
                }
            }
            Set<String> keys = JedisUtils.scanKeys(jedis, KEY_PATTERN_EVENTS);

            for (String key : keys) {
                // The dns_stats: prefix also contains scalar filter counters.
                if (!"list".equals(jedis.type(key))) continue;
                jedis.watch(key);
                List<String> events = jedis.lrange(key, 0, -1);
                int count = 0;
                while (count < events.size() && new ResolverEvent(events.get(count)).getInstant().isBefore(t)) count++;
                if (count == 0) {
                    jedis.unwatch();
                    continue;
                }
                if (archive != null) archive.append("dns", Map.of(key, events.subList(0, count)));
                try (var tx = jedis.multi()) {
                    tx.ltrim(key, count, -1);
                    if (tx.exec() == null) log.warn("Resolver data changed during archive. Retry next cycle.");
                }
            }

        }
    }

    private Map<String, List<ResolverEvent>> getEventsByResolver(Jedis jedis, Collection<String> keys) {
        Pipeline pipeline = jedis.pipelined();
        Map<String, Response<List<String>>> responsesByKeys = keys.stream()
                .collect(Collectors.toMap(
                        key -> key.startsWith(KEY_PREFIX_EVENTS) ? key.substring(KEY_PREFIX_EVENTS.length()) : key.split(":")[1],
                        key -> pipeline.lrange(key, 0, -1)));
        pipeline.sync();

        return responsesByKeys.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        e -> e.getValue().get().stream().map(ResolverEvent::new).collect(Collectors.toList())));
    }

    private void drainOverflow(Jedis jedis, String pending) {
        // A producer can append during publication. Acknowledge only the saved prefix.
        long remaining = jedis.llen(pending);
        while (remaining > 0) {
            jedis.watch(pending);
            List<String> prefix = jedis.lrange(pending, 0, Math.min(remaining, 512L) - 1);
            if (prefix.isEmpty()) {
                jedis.unwatch();
                break;
            }
            archive.append("dns", Map.of(pending, prefix));
            try (var tx = jedis.multi()) {
                tx.ltrim(pending, prefix.size(), -1);
                if (tx.exec() == null) break;
            }
            remaining -= prefix.size();
        }
    }

    @Override
    public Map<String, LocalDnsZoneStats> getLocalDnsZoneStats() {
        Map<String, LocalDnsZoneStats> result = new HashMap<>();
        try (Jedis jedis = jedisPool.getResource()) {
            Set<String> keys = JedisUtils.scanKeys(jedis, KEY_PATTERN_LOCAL_ZONE_STATS);
            for (String key : keys) {
                if (!key.startsWith(KEY_PREFIX_LOCAL_ZONE_STATS)) {
                    continue;
                }
                String zone = key.substring(KEY_PREFIX_LOCAL_ZONE_STATS.length());
                Map<String, String> values = jedis.hgetAll(key);
                long hits = parseLong(values.get("hits"));
                long errors = parseLong(values.get("errors"));
                long latencyCount = parseLong(values.get("latency_count"));
                long latencySum = parseLong(values.get("latency_ms_sum"));
                double average = latencyCount > 0 ? (double) latencySum / latencyCount : 0.0;
                result.put(zone, new LocalDnsZoneStats(
                        zone,
                        hits,
                        errors,
                        latencyCount,
                        latencySum,
                        average,
                        values.get("last_error"),
                        parseLong(values.get("last_error_unix"))
                ));
            }
        }
        return result;
    }

    @Override
    public void clearLocalDnsZoneStats() {
        try (Jedis jedis = jedisPool.getResource()) {
            Set<String> keys = JedisUtils.scanKeys(jedis, KEY_PATTERN_LOCAL_ZONE_STATS);
            if (!keys.isEmpty()) {
                String[] batch = keys.toArray(new String[0]);
                jedis.watch(batch);
                Map<String, Map<String, String>> snapshot = new java.util.LinkedHashMap<>();
                for (String key : keys) snapshot.put(key, jedis.hgetAll(key));
                if (archive != null) archive.append("dns", snapshot);
                try (var tx = jedis.multi()) {
                    tx.del(batch);
                    if (tx.exec() == null) log.warn("Zone statistics changed during archive. Keeping current data.");
                }
            }
        }
    }

    @Override
    public Map<String, String> getCacheStats() {
        try (Jedis jedis = jedisPool.getResource()) {
            Map<String, String> values = jedis.hgetAll(KEY_CACHE_STATS);
            return values != null ? values : Collections.emptyMap();
        }
    }

    @Override
    public DnsCacheBins getCacheStatsBins() {
        try (Jedis jedis = jedisPool.getResource()) {
            Map<Long, long[]> binsByStart = new TreeMap<>();
            ScanParams params = new ScanParams().count(CACHE_BINS_SCAN_COUNT);
            String cursor = ScanParams.SCAN_POINTER_START;
            int scannedFields = 0;
            int iterations = 0;
            boolean bounded = false;
            do {
                ScanResult<Map.Entry<String, String>> result = jedis.hscan(KEY_CACHE_BINS, cursor, params);
                if (result == null) {
                    break;
                }
                List<Map.Entry<String, String>> entries = result.getResult();
                if (entries != null) {
                    for (Map.Entry<String, String> entry : entries) {
                        scannedFields++;
                        if (scannedFields > MAX_CACHE_BIN_FIELDS) {
                            bounded = true;
                            break;
                        }
                        parseCacheBinField(entry, binsByStart);
                        if (binsByStart.size() > MAX_CACHE_BINS) {
                            bounded = true;
                            break;
                        }
                    }
                }
                cursor = result.getCursor();
                iterations++;
                if (bounded || iterations >= MAX_CACHE_BINS_SCAN_ITERATIONS) {
                    break;
                }
            } while (cursor != null && !cursor.equals(ScanParams.SCAN_POINTER_START));

            List<DnsCacheBin> bins = new ArrayList<>(binsByStart.size());
            for (Map.Entry<Long, long[]> entry : binsByStart.entrySet()) {
                bins.add(new DnsCacheBin(entry.getKey(), entry.getValue()[0], entry.getValue()[1]));
            }
            return DnsCacheBins.ok(bins);
        } catch (RuntimeException e) {
            log.warn("Could not read DNS cache time bins from Redis: {}", e.getClass().getSimpleName());
            return DnsCacheBins.failed();
        }
    }

    private static void parseCacheBinField(Map.Entry<String, String> entry, Map<Long, long[]> binsByStart) {
        if (entry == null || entry.getKey() == null || entry.getValue() == null) {
            return;
        }
        String field = entry.getKey();
        int idx = field.lastIndexOf(':');
        if (idx <= 0 || idx == field.length() - 1) {
            return;
        }
        String metric = field.substring(idx + 1);
        if (!"hits".equals(metric) && !"misses".equals(metric)) {
            return;
        }
        Long start = parseNonNegativeLong(field.substring(0, idx));
        if (start == null || start % DnsCacheBin.BIN_MILLIS != 0) {
            return;
        }
        Long value = parseNonNegativeLong(entry.getValue());
        if (value == null || value == 0) {
            return;
        }
        long[] counts = binsByStart.computeIfAbsent(start, key -> new long[2]);
        if ("hits".equals(metric)) {
            counts[0] = value;
        } else {
            counts[1] = value;
        }
    }

    private static Long parseNonNegativeLong(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            long parsed = Long.parseLong(trimmed);
            return parsed >= 0 ? parsed : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static long parseLong(String value) {
        if (value == null || value.isEmpty()) {
            return 0;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
