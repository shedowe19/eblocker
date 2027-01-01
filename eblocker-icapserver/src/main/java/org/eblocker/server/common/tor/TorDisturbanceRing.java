package org.eblocker.server.common.tor;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.lang.management.ManagementFactory;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * Bounded Redis ring of the last 20 Tor disturbance events
 * ({@code tor:status:events}, TTL 24 h). Entries contain only timestamp,
 * level, event token and a sanitized short message; no cookies, control
 * commands or credentials ever enter Redis.
 */
@Singleton
public class TorDisturbanceRing {

    private static final Logger log = LoggerFactory.getLogger(TorDisturbanceRing.class);

    public static final String KEY = "tor:status:events";
    public static final int MAX_EVENTS = 20;
    public static final int TTL_SECONDS = 24 * 60 * 60;

    private final JedisPool jedisPool;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final Instant processStartAt;

    @Inject
    public TorDisturbanceRing(JedisPool jedisPool, ObjectMapper objectMapper, Clock clock) {
        this(jedisPool, objectMapper, clock,
                Instant.ofEpochMilli(ManagementFactory.getRuntimeMXBean().getStartTime()));
    }

    public TorDisturbanceRing(JedisPool jedisPool, ObjectMapper objectMapper, Clock clock, Instant processStartAt) {
        this.jedisPool = jedisPool;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.processStartAt = processStartAt != null ? processStartAt : clock.instant();
    }

    public Instant getProcessStartAt() {
        return processStartAt;
    }

    public boolean record(TorDisturbanceEvent event) {
        if (event == null || jedisPool == null) {
            return false;
        }
        Instant at = event.getAt() != null ? event.getAt() : clock.instant();
        Instant eventProcessStart = event.getProcessStartAt() != null ? event.getProcessStartAt() : processStartAt;
        RingEntry entry = new RingEntry();
        entry.v = TorDisturbanceEvent.SCHEMA_VERSION;
        entry.at = at.toString();
        entry.level = normalizeLevel(event.getLevel());
        entry.event = sanitizeToken(event.getEvent());
        entry.message = TorControlClient.sanitizeMessage(event.getMessage());
        entry.processStartAt = eventProcessStart.toString();
        String json;
        try {
            json = objectMapper.writeValueAsString(entry);
        } catch (JsonProcessingException e) {
            log.warn("Could not serialize Tor disturbance event: {}", e.getClass().getSimpleName());
            return false;
        }
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.lpush(KEY, json);
            jedis.ltrim(KEY, 0, MAX_EVENTS - 1L);
            jedis.expire(KEY, TTL_SECONDS);
            return true;
        } catch (RuntimeException e) {
            log.warn("Could not persist Tor disturbance event: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Returns up to the newest 20 events, newest first.
     */
    public List<TorDisturbanceEvent> listRecent() {
        if (jedisPool == null) {
            return List.of();
        }
        List<String> raw;
        try (Jedis jedis = jedisPool.getResource()) {
            raw = jedis.lrange(KEY, 0, MAX_EVENTS - 1L);
        } catch (RuntimeException e) {
            log.warn("Could not read Tor disturbance ring: {}", e.getClass().getSimpleName());
            return List.of();
        }
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<TorDisturbanceEvent> events = new ArrayList<>(raw.size());
        for (String json : raw) {
            if (json == null) {
                continue;
            }
            try {
                RingEntry entry = objectMapper.readValue(json, RingEntry.class);
                if (entry == null || entry.at == null) {
                    continue;
                }
                Instant at = Instant.parse(entry.at);
                Instant start = null;
                if (entry.processStartAt != null) {
                    try {
                        start = Instant.parse(entry.processStartAt);
                    } catch (DateTimeParseException ignored) {
                        start = null;
                    }
                }
                events.add(new TorDisturbanceEvent(
                        entry.v > 0 ? entry.v : TorDisturbanceEvent.SCHEMA_VERSION,
                        at,
                        normalizeLevel(entry.level),
                        sanitizeToken(entry.event),
                        TorControlClient.sanitizeMessage(entry.message),
                        start));
            } catch (Exception e) {
                // Skip malformed/stale entries; never fail the status read model.
            }
        }
        return events;
    }

    private static String normalizeLevel(String level) {
        if (level == null) {
            return "NOTICE";
        }
        String upper = level.trim().toUpperCase(java.util.Locale.ROOT);
        if ("DEBUG".equals(upper) || "INFO".equals(upper) || "NOTICE".equals(upper)
                || "WARN".equals(upper) || "ERR".equals(upper)) {
            return upper;
        }
        return "NOTICE";
    }

    private static String sanitizeToken(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty() || trimmed.length() > 64) {
            return null;
        }
        StringBuilder sb = new StringBuilder(trimmed.length());
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.';
            sb.append(allowed ? c : '_');
        }
        return sb.toString();
    }

    /**
     * JSON representation stored in the ring (string timestamps to avoid any
     * dependency on custom ObjectMapper date modules).
     */
    public static final class RingEntry {
        public int v;
        public String at;
        public String level;
        public String event;
        public String message;
        public String processStartAt;

        public RingEntry() {
        }
    }
}
