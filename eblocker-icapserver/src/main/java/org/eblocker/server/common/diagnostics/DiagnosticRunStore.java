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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Redis persistence for diagnostic run metadata.
 *
 * Keys: {@code analysis:run:{id}} (JSON, expires at run.expiresAt) and the
 * index set {@code analysis:runs}.
 */
@Singleton
public class DiagnosticRunStore {

    private static final Logger log = LoggerFactory.getLogger(DiagnosticRunStore.class);
    public static final String KEY_PREFIX = "analysis:run:";
    public static final String INDEX_KEY = "analysis:runs";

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
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.set(key(run.getId()), json);
            if (run.getExpiresAt() != null) {
                jedis.pexpireAt(key(run.getId()), run.getExpiresAt().toEpochMilli());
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

    /**
     * Removes all run metadata and run sub-keys ({@code analysis:run:*}) plus
     * the index. Non-run keys are untouched.
     */
    public void deleteAll() {
        try (Jedis jedis = jedisPool.getResource()) {
            Set<String> keys = JedisUtils.scanKeys(jedis, KEY_PREFIX + "*",
                    candidate -> candidate.startsWith(KEY_PREFIX));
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
