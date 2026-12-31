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

import java.io.IOException;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Singleton
public class JedisDnsDataSource implements DnsDataSource {

    private static final Logger log = LoggerFactory.getLogger(JedisDnsDataSource.class);

    private static final String KEY_PREFIX_EVENTS = "dns_stats:";
    private static final String KEY_PATTERN_EVENTS = "dns_stats:*";
    private static final String KEY_PREFIX_LOCAL_ZONE_STATS = "dns_localzone_stats:";
    private static final String KEY_PATTERN_LOCAL_ZONE_STATS = KEY_PREFIX_LOCAL_ZONE_STATS + "*";
    private static final String KEY_CACHE_STATS = "dns_cache_stats";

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
