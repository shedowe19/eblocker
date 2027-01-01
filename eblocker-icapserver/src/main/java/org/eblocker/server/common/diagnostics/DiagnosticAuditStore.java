package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Redis-backed bounded audit trail for diagnostic runs. The list
 * {@code analysis:audit} keeps the newest entries (capped by
 * {@code analysis.audit.maxEntries}) and expires after
 * {@code analysis.audit.ttlSeconds}. Entries are metadata only and never
 * contain run params, marker labels, origin URLs, domains, content or client IP.
 */
@Singleton
public class DiagnosticAuditStore {

    public static final String AUDIT_KEY = "analysis:audit";
    public static final int DEFAULT_MAX_ENTRIES = 200;
    public static final int MAX_ENTRIES_LIMIT = 1000;
    public static final long DEFAULT_TTL_SECONDS = 86400L;
    public static final long MAX_TTL_SECONDS = 7L * 86400L;

    private static final Logger log = LoggerFactory.getLogger(DiagnosticAuditStore.class);

    private final JedisPool jedisPool;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final int maxEntries;
    private final long ttlSeconds;

    @Inject
    public DiagnosticAuditStore(JedisPool jedisPool,
                                ObjectMapper objectMapper,
                                Clock clock,
                                @Named("analysis.audit.maxEntries") int maxEntries,
                                @Named("analysis.audit.ttlSeconds") long ttlSeconds) {
        this.jedisPool = jedisPool;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.maxEntries = clampMaxEntries(maxEntries);
        this.ttlSeconds = clampTtl(ttlSeconds);
    }

    public static int clampMaxEntries(int value) {
        if (value <= 0) {
            return DEFAULT_MAX_ENTRIES;
        }
        return Math.min(value, MAX_ENTRIES_LIMIT);
    }

    public static long clampTtl(long value) {
        if (value <= 0) {
            return DEFAULT_TTL_SECONDS;
        }
        return Math.min(value, MAX_TTL_SECONDS);
    }

    public int getMaxEntries() {
        return maxEntries;
    }

    public long getTtlSeconds() {
        return ttlSeconds;
    }

    public void record(DiagnosticAuditEntry entry) {
        if (entry == null) {
            return;
        }
        if (entry.getAt() == null) {
            entry.setAt(clock.instant());
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(entry);
        } catch (JsonProcessingException e) {
            log.warn("Could not serialize diagnostic audit entry: {}", e.getClass().getSimpleName());
            return;
        }
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.lpush(AUDIT_KEY, json);
            jedis.ltrim(AUDIT_KEY, 0, maxEntries - 1L);
            jedis.expire(AUDIT_KEY, ttlSeconds);
        }
    }

    public List<DiagnosticAuditEntry> list(int limit) {
        int safeLimit = limit <= 0 ? 50 : Math.min(limit, maxEntries);
        List<DiagnosticAuditEntry> result = new ArrayList<>();
        Instant cutoff = clock.instant().minusSeconds(ttlSeconds);
        try (Jedis jedis = jedisPool.getResource()) {
            List<String> raw = jedis.lrange(AUDIT_KEY, 0, safeLimit - 1L);
            if (raw == null) {
                return result;
            }
            for (String json : raw) {
                if (json == null) {
                    continue;
                }
                try {
                    DiagnosticAuditEntry entry = objectMapper.readValue(json, DiagnosticAuditEntry.class);
                    if (entry.getAt() != null && entry.getAt().isBefore(cutoff)) {
                        continue;
                    }
                    result.add(entry);
                } catch (Exception e) {
                    log.warn("Could not deserialize diagnostic audit entry: {}", e.getClass().getSimpleName());
                }
            }
        }
        return result;
    }

    public void clear() {
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.del(AUDIT_KEY);
        }
    }
}
