package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.JedisUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.Pipeline;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Redis persistence for diagnostic run metadata and markers.
 *
 * Keys: {@code analysis:run:{id}} (JSON, expires at run.expiresAt), index set
 * {@code analysis:runs}, marker list {@code analysis:run:{id}:markers} (capped,
 * expires with the run) and the bounded event list
 * {@code analysis:run:{id}:events} (capped, expires with the run; removed with
 * the run).
 */
@Singleton
public class DiagnosticRunStore {

    private static final Logger log = LoggerFactory.getLogger(DiagnosticRunStore.class);
    public static final String ANALYSIS_KEY_PREFIX = "analysis:";
    public static final String KEY_PREFIX = "analysis:run:";
    public static final String INDEX_KEY = "analysis:runs";
    public static final String MARKERS_SUFFIX = ":markers";
    public static final String EVENTS_SUFFIX = ":events";

    private final JedisPool jedisPool;
    private final ObjectMapper objectMapper;

    @Inject
    public DiagnosticRunStore(JedisPool jedisPool, ObjectMapper objectMapper) {
        this.jedisPool = jedisPool;
        this.objectMapper = objectMapper;
    }

    public void save(DiagnosticRun run) {
        if (run == null || run.getId() == null || run.getId().trim().isEmpty()) {
            throw new IllegalArgumentException("Diagnostic run requires an id");
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(run);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize diagnostic run " + run.getId(), e);
        }
        String metadataKey = key(run.getId());
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.set(metadataKey, json);
            if (run.getExpiresAt() != null) {
                long expiresAtMillis = run.getExpiresAt().toEpochMilli();
                jedis.pexpireAt(metadataKey, expiresAtMillis);
                String markersKey = markersKey(run.getId());
                if (jedis.exists(markersKey)) {
                    jedis.pexpireAt(markersKey, expiresAtMillis);
                }
                String eventsKey = eventsKey(run.getId());
                if (jedis.exists(eventsKey)) {
                    jedis.pexpireAt(eventsKey, expiresAtMillis);
                }
            }
            jedis.sadd(INDEX_KEY, run.getId());
        }
    }

    public Optional<DiagnosticRun> find(String id) {
        if (id == null || id.trim().isEmpty()) {
            return Optional.empty();
        }
        String json;
        try (Jedis jedis = jedisPool.getResource()) {
            json = jedis.get(key(id));
        }
        if (json == null) {
            return Optional.empty();
        }
        return decode(id, json);
    }

    public List<DiagnosticRun> findAll() {
        Set<String> keys = scanRunKeys();
        List<DiagnosticRun> runs = new ArrayList<>();
        try (Jedis jedis = jedisPool.getResource()) {
            for (String key : keys) {
                String json = jedis.get(key);
                if (json == null) {
                    continue;
                }
                String id = key.substring(KEY_PREFIX.length());
                decode(id, json).ifPresent(runs::add);
            }
        }
        return runs;
    }

    public Set<String> getIndexedIds() {
        try (Jedis jedis = jedisPool.getResource()) {
            Set<String> ids = jedis.smembers(INDEX_KEY);
            return ids != null ? ids : Collections.emptySet();
        }
    }

    /**
     * Removes run metadata together with future run sub-keys such as
     * {@code analysis:run:{id}:events}, {@code :markers} or {@code :exceptions}.
     */
    public void remove(String id) {
        if (id == null || id.trim().isEmpty()) {
            return;
        }
        String metadataKey = key(id);
        String subKeyPrefix = metadataKey + ":";
        try (Jedis jedis = jedisPool.getResource()) {
            Set<String> keys = JedisUtils.scanKeys(jedis, KEY_PREFIX + "*",
                    candidate -> candidate.equals(metadataKey) || candidate.startsWith(subKeyPrefix));
            for (String candidate : keys) {
                jedis.del(candidate);
            }
            jedis.del(metadataKey);
            jedis.srem(INDEX_KEY, id);
        }
    }

    public void removeIndexEntry(String id) {
        if (id == null) {
            return;
        }
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.srem(INDEX_KEY, id);
        }
    }

    public void addMarker(String runId, DiagnosticRunMarker marker, int maxMarkers, Instant expiresAt) {
        if (runId == null || marker == null) {
            throw new IllegalArgumentException("Diagnostic marker requires run id and marker");
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(marker);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize diagnostic marker for " + runId, e);
        }
        String key = markersKey(runId);
        int limit = Math.max(1, maxMarkers);
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.lpush(key, json);
            jedis.ltrim(key, 0, limit - 1L);
            if (expiresAt != null) {
                jedis.pexpireAt(key, expiresAt.toEpochMilli());
            }
        }
    }

    public List<DiagnosticRunMarker> listMarkers(String runId) {
        if (runId == null || runId.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<DiagnosticRunMarker> markers = new ArrayList<>();
        List<String> raw;
        try (Jedis jedis = jedisPool.getResource()) {
            raw = jedis.lrange(markersKey(runId), 0, -1);
        }
        if (raw == null) {
            return markers;
        }
        for (String json : raw) {
            if (json == null) {
                continue;
            }
            try {
                DiagnosticRunMarker marker = objectMapper.readValue(json, DiagnosticRunMarker.class);
                if (marker != null) {
                    markers.add(marker);
                }
            } catch (Exception e) {
                log.warn("Could not deserialize diagnostic marker for {}: {}", runId,
                        e.getClass().getSimpleName());
            }
        }
        markers.sort(Comparator
                .comparing(DiagnosticRunMarker::getAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(DiagnosticRunMarker::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())));
        return markers;
    }

    /**
     * Replaces the persisted marker list in one pipelined round trip (used
     * for read-time marker rename/remove/reference changes).
     */
    public void replaceMarkers(String runId, List<DiagnosticRunMarker> markers, Instant expiresAt) {
        if (runId == null || runId.trim().isEmpty()) {
            throw new IllegalArgumentException("Marker replace requires run id");
        }
        String key = markersKey(runId);
        List<String> serialized = new ArrayList<>();
        if (markers != null) {
            for (DiagnosticRunMarker marker : markers) {
                if (marker == null) {
                    continue;
                }
                try {
                    serialized.add(objectMapper.writeValueAsString(marker));
                } catch (JsonProcessingException e) {
                    throw new IllegalStateException("Could not serialize diagnostic markers for " + runId, e);
                }
            }
        }
        try (Jedis jedis = jedisPool.getResource()) {
            Pipeline pipeline = jedis.pipelined();
            pipeline.del(key);
            if (!serialized.isEmpty()) {
                pipeline.rpush(key, serialized.toArray(new String[0]));
                if (expiresAt != null) {
                    pipeline.pexpireAt(key, expiresAt.toEpochMilli());
                }
            }
            pipeline.sync();
        }
    }

    public boolean updateMarkerLabel(String runId, String markerId, String label, Instant expiresAt) {
        if (runId == null || markerId == null) {
            return false;
        }
        List<DiagnosticRunMarker> markers = listMarkers(runId);
        boolean found = false;
        for (DiagnosticRunMarker marker : markers) {
            if (markerId.equals(marker.getId())) {
                marker.setLabel(label);
                found = true;
                break;
            }
        }
        if (!found) {
            return false;
        }
        replaceMarkers(runId, markers, expiresAt);
        return true;
    }

    public boolean removeMarker(String runId, String markerId, Instant expiresAt) {
        if (runId == null || markerId == null) {
            return false;
        }
        List<DiagnosticRunMarker> markers = listMarkers(runId);
        boolean removed = markers.removeIf(marker -> markerId.equals(marker.getId()));
        if (!removed) {
            return false;
        }
        replaceMarkers(runId, markers, expiresAt);
        return true;
    }

    public int markerCount(String runId) {
        if (runId == null || runId.trim().isEmpty()) {
            return 0;
        }
        try (Jedis jedis = jedisPool.getResource()) {
            long count = jedis.llen(markersKey(runId));
            return count > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) count;
        }
    }

    public static String markersKey(String runId) {
        return KEY_PREFIX + runId + MARKERS_SUFFIX;
    }

    public static String eventsKey(String runId) {
        return KEY_PREFIX + runId + EVENTS_SUFFIX;
    }

    /**
     * Appends serialized events to the bounded run event list and trims it to
     * the given retained count using a single pipelined round trip. The list
     * expires with the run.
     */
    public void appendEvents(String runId, List<String> jsons, int retainCount, Instant expiresAt) {
        if (runId == null || runId.trim().isEmpty()) {
            throw new IllegalArgumentException("Event append requires run id");
        }
        if (jsons == null || jsons.isEmpty()) {
            return;
        }
        String key = eventsKey(runId);
        try (Jedis jedis = jedisPool.getResource()) {
            Pipeline pipeline = jedis.pipelined();
            pipeline.rpush(key, jsons.toArray(new String[0]));
            if (retainCount <= 0) {
                pipeline.del(key);
            } else {
                pipeline.ltrim(key, -retainCount, -1);
                if (expiresAt != null) {
                    pipeline.pexpireAt(key, expiresAt.toEpochMilli());
                }
            }
            pipeline.sync();
        }
    }

    public void appendEvent(String runId, String json, int retainCount, Instant expiresAt) {
        if (json == null) {
            throw new IllegalArgumentException("Event append requires json");
        }
        appendEvents(runId, Collections.singletonList(json), retainCount, expiresAt);
    }

    /**
     * Replaces the persisted event list with the given ordered snapshot in a
     * single pipelined round trip (used for final snapshots on run finish).
     */
    public void replaceEvents(String runId, List<String> jsons, Instant expiresAt) {
        if (runId == null || runId.trim().isEmpty()) {
            throw new IllegalArgumentException("Event replace requires run id");
        }
        String key = eventsKey(runId);
        try (Jedis jedis = jedisPool.getResource()) {
            Pipeline pipeline = jedis.pipelined();
            pipeline.del(key);
            if (jsons != null && !jsons.isEmpty()) {
                pipeline.rpush(key, jsons.toArray(new String[0]));
                if (expiresAt != null) {
                    pipeline.pexpireAt(key, expiresAt.toEpochMilli());
                }
            }
            pipeline.sync();
        }
    }

    public List<String> listEventJson(String runId) {
        if (runId == null || runId.trim().isEmpty()) {
            return Collections.emptyList();
        }
        try (Jedis jedis = jedisPool.getResource()) {
            List<String> raw = jedis.lrange(eventsKey(runId), 0, -1);
            return raw != null ? raw : Collections.emptyList();
        }
    }

    public int eventCount(String runId) {
        if (runId == null || runId.trim().isEmpty()) {
            return 0;
        }
        try (Jedis jedis = jedisPool.getResource()) {
            long count = jedis.llen(eventsKey(runId));
            return count > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) count;
        }
    }

    /**
     * Deletes run sub-keys ({@code analysis:run:{id}:*}) whose run metadata key
     * no longer exists (for example after a crash or interrupted cleanup).
     * Only keys under the run prefix are touched.
     */
    public int purgeOrphanRunSubKeys() {
        int removed = 0;
        try (Jedis jedis = jedisPool.getResource()) {
            Set<String> keys = JedisUtils.scanKeys(jedis, KEY_PREFIX + "*",
                    candidate -> candidate.startsWith(KEY_PREFIX) && candidate.indexOf(':', KEY_PREFIX.length()) >= 0);
            for (String candidate : keys) {
                int separator = candidate.indexOf(':', KEY_PREFIX.length());
                if (separator < 0) {
                    continue;
                }
                String base = candidate.substring(0, separator);
                if (!jedis.exists(base)) {
                    jedis.del(candidate);
                    removed++;
                }
            }
        }
        return removed;
    }

    /**
     * Removes all analysis keys ({@code analysis:*}), including run metadata,
     * run sub-keys, the run index and audit entries. Unrelated Redis keys
     * (for example recordings or statistics) are never touched.
     */
    public void deleteAll() {
        try (Jedis jedis = jedisPool.getResource()) {
            Set<String> keys = JedisUtils.scanKeys(jedis, ANALYSIS_KEY_PREFIX + "*",
                    candidate -> candidate.startsWith(ANALYSIS_KEY_PREFIX));
            for (String key : keys) {
                jedis.del(key);
            }
            jedis.del(INDEX_KEY);
        }
    }

    private Set<String> scanRunKeys() {
        try (Jedis jedis = jedisPool.getResource()) {
            return JedisUtils.scanKeys(jedis, KEY_PREFIX + "*", this::isRunMetadataKey);
        }
    }

    private boolean isRunMetadataKey(String key) {
        if (!key.startsWith(KEY_PREFIX)) {
            return false;
        }
        String rest = key.substring(KEY_PREFIX.length());
        return !rest.isEmpty() && rest.indexOf(':') < 0;
    }

    private Optional<DiagnosticRun> decode(String id, String json) {
        try {
            DiagnosticRun run = objectMapper.readValue(json, DiagnosticRun.class);
            if (run.getId() == null) {
                run.setId(id);
            }
            return Optional.of(run);
        } catch (Exception e) {
            log.warn("Could not deserialize diagnostic run {}: {}", id, e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private static String key(String id) {
        return KEY_PREFIX + id;
    }
}
