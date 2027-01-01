package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.JedisUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.Pipeline;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Bounded Redis persistence for personal-firewall filter decision events.
 *
 * <p>Per-device keys: {@code pf:decisions:{deviceId}} (list, newest first) and
 * {@code pf:decisions:{deviceId}:meta} (JSON metadata: epoch, dropped count,
 * byte estimate, event count, first event time, last persisted sequence).
 * {@code pf:decisions:index} is a lazily pruned set of device ids. All keys
 * expire after the configured retention. These keys never use the
 * {@code analysis:*} prefix and are not touched by Developer Mode
 * deactivation.</p>
 */
@Singleton
public class FilterDecisionStore {

    private static final Logger log = LoggerFactory.getLogger(FilterDecisionStore.class);
    public static final String KEY_PREFIX = "pf:decisions:";
    public static final String INDEX_KEY = "pf:decisions:index";
    public static final String META_SUFFIX = ":meta";
    private static final int READ_CHUNK = 200;
    private static final int TAIL_CHUNK = 100;

    private final JedisPool jedisPool;
    private final ObjectMapper objectMapper;
    private final long retentionSeconds;

    @Inject
    public FilterDecisionStore(JedisPool jedisPool,
                               ObjectMapper objectMapper,
                               @Named("domainRecorder.binLifetimeInSeconds") long retentionSeconds) {
        this.jedisPool = jedisPool;
        this.objectMapper = objectMapper;
        this.retentionSeconds = retentionSeconds > 0 ? retentionSeconds : 86400L;
    }

    public long getRetentionSeconds() {
        return retentionSeconds;
    }

    public static String listKey(String deviceId) {
        return KEY_PREFIX + deviceId;
    }

    public static String metaKey(String deviceId) {
        return KEY_PREFIX + deviceId + META_SUFFIX;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static final class Meta {
        @JsonProperty("epoch")
        public long epoch;
        @JsonProperty("dropped")
        public long dropped;
        @JsonProperty("bytes")
        public long bytes;
        @JsonProperty("count")
        public long count;
        @JsonProperty("lastSeq")
        public long lastSeq;
        @JsonProperty("firstEventAt")
        public Instant firstEventAt;

        public Meta() {
        }

        Meta copy() {
            Meta copy = new Meta();
            copy.epoch = epoch;
            copy.dropped = dropped;
            copy.bytes = bytes;
            copy.count = count;
            copy.lastSeq = lastSeq;
            copy.firstEventAt = firstEventAt;
            return copy;
        }
    }

    public static final class ReadResult {
        public final List<FilterDecisionEvent> events;
        public final Meta meta;
        public final boolean failed;
        public final boolean truncated;

        ReadResult(List<FilterDecisionEvent> events, Meta meta, boolean failed, boolean truncated) {
            this.events = events != null ? events : Collections.emptyList();
            this.meta = meta;
            this.failed = failed;
            this.truncated = truncated;
        }
    }

    /**
     * Appends a batch of events (oldest first) for one device, enforces count,
     * byte and retention caps by dropping oldest entries, updates metadata and
     * refreshes key expiry. Throws on Redis failure so the caller can retry or
     * account drops; no partial state is hidden from metadata updates on a
     * successful run.
     */
    public void appendBatch(String deviceId, long epoch, List<FilterDecisionEvent> eventsOldestFirst,
                            int maxEvents, long maxBytes, long droppedDelta, Instant now) {
        if (deviceId == null || deviceId.isEmpty()) {
            return;
        }
        int safeMaxEvents = Math.max(1, maxEvents);
        long safeMaxBytes = Math.max(1L, maxBytes);
        List<FilterDecisionEvent> batch = eventsOldestFirst != null
                ? new ArrayList<>(eventsOldestFirst) : new ArrayList<>();
        batch.sort(Comparator.comparingLong(FilterDecisionEvent::getSeq));
        List<String> jsons = new ArrayList<>(batch.size());
        long batchBytes = 0;
        for (FilterDecisionEvent event : batch) {
            if (event == null) {
                continue;
            }
            String json = serialize(event);
            jsons.add(json);
            batchBytes += utf8Length(json);
        }
        if (jsons.size() > safeMaxEvents) {
            int over = jsons.size() - safeMaxEvents;
            jsons = new ArrayList<>(jsons.subList(over, jsons.size()));
            droppedDelta += over;
            batch = new ArrayList<>(batch.subList(over, batch.size()));
        }
        String key = listKey(deviceId);
        String metaKey = metaKey(deviceId);
        Instant expiresAt = now.plusSeconds(retentionSeconds);
        Instant cutoff = now.minusSeconds(retentionSeconds);
        try (Jedis jedis = jedisPool.getResource()) {
            Long existingCount = jedis.llen(key);
            Meta meta = loadMeta(jedis, deviceId);
            if (meta == null) {
                meta = rebuildMeta(jedis, key, existingCount != null ? existingCount : 0);
            }
            if (meta.epoch > epoch) {
                // A newer purge/epoch already replaced this device state.
                return;
            }
            long oldCount = existingCount != null ? existingCount : 0;
            long oldBytes = meta.bytes;
            long dropped = meta.dropped + Math.max(0, droppedDelta);
            List<String> toPush = new ArrayList<>(jsons.size());
            long pushBytes = 0;
            long lastKeptSeq = meta.lastSeq;
            for (int i = 0; i < jsons.size(); i++) {
                FilterDecisionEvent event = batch.get(i);
                if (event == null || event.getSeq() <= meta.lastSeq) {
                    continue;
                }
                toPush.add(jsons.get(i));
                pushBytes += utf8Length(jsons.get(i));
                lastKeptSeq = Math.max(lastKeptSeq, event.getSeq());
            }
            // Drop oldest of this batch if it alone exceeds the count cap.
            if (toPush.size() > safeMaxEvents) {
                int over = toPush.size() - safeMaxEvents;
                List<String> trimmed = new ArrayList<>(toPush.subList(over, toPush.size()));
                pushBytes = 0;
                for (String value : trimmed) {
                    pushBytes += utf8Length(value);
                }
                toPush = trimmed;
                dropped += over;
            }
            long overflow = Math.max(0L, oldCount + toPush.size() - safeMaxEvents);
            long removedBytes = 0;
            if (overflow > 0 && oldCount > 0) {
                long from = oldCount - Math.min(overflow, oldCount);
                List<String> removedTail = jedis.lrange(key, from, oldCount - 1);
                if (removedTail != null) {
                    for (String value : removedTail) {
                        removedBytes += utf8Length(value);
                    }
                }
            }
            long bytes = Math.max(0, oldBytes + pushBytes - removedBytes);
            long storedDropped = dropped + overflow;
            if (!toPush.isEmpty()) {
                jedis.lpush(key, toPush.toArray(new String[0]));
            }
            long len = jedis.llen(key);
            if (len > safeMaxEvents) {
                jedis.ltrim(key, 0, safeMaxEvents - 1L);
            }
            long count = jedis.llen(key);
            bytes = trimRetention(jedis, key, cutoff, bytes, count);
            count = jedis.llen(key);
            long[] byteTrim = trimBytes(jedis, key, safeMaxBytes, bytes, count);
            bytes = byteTrim[0];
            storedDropped += byteTrim[1];
            count = jedis.llen(key);
            Instant firstEventAt = readOldestTs(jedis, key);
            Meta updated = new Meta();
            updated.epoch = epoch;
            updated.dropped = storedDropped;
            updated.bytes = bytes;
            updated.count = count;
            updated.lastSeq = Math.max(meta.lastSeq, lastKeptSeq);
            updated.firstEventAt = firstEventAt;
            long expireAtMs = expiresAt.toEpochMilli();
            Pipeline pipeline = jedis.pipelined();
            pipeline.set(metaKey, serializeMeta(updated));
            pipeline.pexpireAt(metaKey, expireAtMs);
            if (count > 0) {
                pipeline.pexpireAt(key, expireAtMs);
            } else {
                pipeline.del(key);
            }
            pipeline.sadd(INDEX_KEY, deviceId);
            pipeline.pexpireAt(INDEX_KEY, expireAtMs);
            pipeline.sync();
        }
    }

    /**
     * Reads retained events for one device newest-first, bounded by
     * {@code maxEvents}. Stops reading chunks once events older than
     * {@code from} are observed.
     */
    public ReadResult readEvents(String deviceId, Instant from, Instant to, int maxEvents) {
        if (deviceId == null || deviceId.isEmpty()) {
            return new ReadResult(Collections.emptyList(), null, false, false);
        }
        int safeMax = Math.max(1, maxEvents);
        String key = listKey(deviceId);
        try (Jedis jedis = jedisPool.getResource()) {
            Meta meta = loadMeta(jedis, deviceId);
            if (meta == null) {
                Long count = jedis.llen(key);
                if (count != null && count > 0) {
                    meta = rebuildMeta(jedis, key, count);
                } else {
                    meta = new Meta();
                }
            }
            List<FilterDecisionEvent> events = new ArrayList<>();
            long offset = 0;
            boolean truncated = false;
            boolean stop = false;
            while (!stop && events.size() < safeMax) {
                int want = Math.min(READ_CHUNK, safeMax - events.size());
                List<String> raw = jedis.lrange(key, offset, offset + want - 1L);
                if (raw == null || raw.isEmpty()) {
                    break;
                }
                for (int i = 0; i < raw.size(); i++) {
                    FilterDecisionEvent event = deserialize(raw.get(i));
                    if (event == null) {
                        continue;
                    }
                    if (from != null && event.getTs() != null && event.getTs().isBefore(from)) {
                        stop = true;
                        break;
                    }
                    if (to != null && event.getTs() != null && event.getTs().isAfter(to)) {
                        continue;
                    }
                    events.add(event);
                    if (events.size() >= safeMax) {
                        String next = jedis.lindex(key, offset + i + 1);
                        truncated = next != null;
                        break;
                    }
                }
                offset += raw.size();
                if (raw.size() < want || events.size() >= safeMax) {
                    break;
                }
            }
            return new ReadResult(events, meta, false, truncated);
        } catch (RuntimeException e) {
            warnFailure("read", e);
            return new ReadResult(Collections.emptyList(), null, true, false);
        }
    }

    public Meta getMeta(String deviceId) {
        if (deviceId == null || deviceId.isEmpty()) {
            return null;
        }
        try (Jedis jedis = jedisPool.getResource()) {
            return loadMeta(jedis, deviceId);
        } catch (RuntimeException e) {
            warnFailure("meta", e);
            return null;
        }
    }

    /**
     * Bootstraps a recorder's device state from persisted metadata: the
     * persisted epoch (so a restart after purge/re-add does not trip the
     * store's stale-epoch guard) and the last persisted sequence. A missing
     * key/meta yields epoch 0/seq 0; a Redis failure is reported explicitly
     * ({@code failed=true}, {@code maxSeq=-1}) so the caller can fall back
     * without silently skipping future persistence.
     */
    public static final class Bootstrap {
        public final long epoch;
        public final long maxSeq;
        public final boolean failed;

        public Bootstrap(long epoch, long maxSeq, boolean failed) {
            this.epoch = epoch;
            this.maxSeq = maxSeq;
            this.failed = failed;
        }
    }

    public Bootstrap loadBootstrap(String deviceId) {
        if (deviceId == null || deviceId.isEmpty()) {
            return new Bootstrap(0L, 0L, false);
        }
        String key = listKey(deviceId);
        try (Jedis jedis = jedisPool.getResource()) {
            Meta meta = loadMeta(jedis, deviceId);
            long epoch = meta != null ? meta.epoch : 0L;
            long maxSeq = meta != null ? meta.lastSeq : 0L;
            if (maxSeq <= 0) {
                String head = jedis.lindex(key, 0);
                if (head != null) {
                    FilterDecisionEvent event = deserialize(head);
                    if (event != null) {
                        maxSeq = event.getSeq();
                    }
                }
            }
            return new Bootstrap(Math.max(0L, epoch), Math.max(0L, maxSeq), false);
        } catch (RuntimeException e) {
            warnFailure("bootstrap", e);
            return new Bootstrap(0L, -1L, true);
        }
    }

    public long readMaxSeq(String deviceId) {
        if (deviceId == null || deviceId.isEmpty()) {
            return 0L;
        }
        String key = listKey(deviceId);
        try (Jedis jedis = jedisPool.getResource()) {
            Meta meta = loadMeta(jedis, deviceId);
            if (meta != null && meta.lastSeq > 0) {
                return meta.lastSeq;
            }
            String head = jedis.lindex(key, 0);
            if (head != null) {
                FilterDecisionEvent event = deserialize(head);
                if (event != null) {
                    return event.getSeq();
                }
            }
            return 0L;
        } catch (RuntimeException e) {
            warnFailure("max-seq", e);
            return -1L;
        }
    }

    public void deleteDevice(String deviceId) {
        if (deviceId == null || deviceId.isEmpty()) {
            return;
        }
        try (Jedis jedis = jedisPool.getResource()) {
            Pipeline pipeline = jedis.pipelined();
            pipeline.del(listKey(deviceId));
            pipeline.del(metaKey(deviceId));
            pipeline.srem(INDEX_KEY, deviceId);
            pipeline.sync();
        } catch (RuntimeException e) {
            warnFailure("delete-device", e);
        }
    }

    /**
     * Removes only personal-firewall decision keys ({@code pf:decisions:*}).
     * Used by tests/ops and deliberately leaves {@code analysis:*},
     * {@code recorded_domains:*} and other Redis keys untouched.
     */
    public void deleteAll() {
        try (Jedis jedis = jedisPool.getResource()) {
            Set<String> keys = JedisUtils.scanKeys(jedis, KEY_PREFIX + "*",
                    candidate -> candidate.startsWith(KEY_PREFIX));
            for (String key : keys) {
                jedis.del(key);
            }
            jedis.del(INDEX_KEY);
        } catch (RuntimeException e) {
            warnFailure("delete-all", e);
        }
    }

    private Meta loadMeta(Jedis jedis, String deviceId) {
        String json = jedis.get(metaKey(deviceId));
        if (json == null) {
            return null;
        }
        try {
            Meta meta = objectMapper.readValue(json, Meta.class);
            if (meta == null) {
                return null;
            }
            return meta;
        } catch (Exception e) {
            warnFailure("meta-deserialize", e);
            return null;
        }
    }

    private Meta rebuildMeta(Jedis jedis, String listKey, long count) {
        Meta meta = new Meta();
        meta.count = count;
        if (count <= 0) {
            return meta;
        }
        List<String> raw = jedis.lrange(listKey, 0, -1);
        if (raw == null) {
            return meta;
        }
        long bytes = 0;
        long maxSeq = 0;
        Instant oldest = null;
        for (String json : raw) {
            bytes += utf8Length(json);
            FilterDecisionEvent event = deserialize(json);
            if (event != null) {
                maxSeq = Math.max(maxSeq, event.getSeq());
                if (oldest == null || (event.getTs() != null && event.getTs().isBefore(oldest))) {
                    oldest = event.getTs();
                }
            }
        }
        meta.bytes = bytes;
        meta.lastSeq = maxSeq;
        meta.firstEventAt = oldest;
        meta.count = raw.size();
        return meta;
    }

    private long trimRetention(Jedis jedis, String key, Instant cutoff, long bytes, long count) {
        long remaining = count;
        long currentBytes = bytes;
        while (remaining > 0) {
            long start = Math.max(0, remaining - TAIL_CHUNK);
            List<String> tail = jedis.lrange(key, start, -1);
            if (tail == null || tail.isEmpty()) {
                break;
            }
            int remove = 0;
            long removedBytes = 0;
            for (int i = tail.size() - 1; i >= 0; i--) {
                FilterDecisionEvent event = deserialize(tail.get(i));
                if (event == null) {
                    // Corrupt tail entry: drop it during maintenance.
                    remove++;
                    removedBytes += utf8Length(tail.get(i));
                    continue;
                }
                if (event.getTs() != null && event.getTs().isBefore(cutoff)) {
                    remove++;
                    removedBytes += utf8Length(tail.get(i));
                } else {
                    break;
                }
            }
            if (remove == 0) {
                break;
            }
            long newLen = remaining - remove;
            if (newLen <= 0) {
                jedis.del(key);
            } else {
                jedis.ltrim(key, 0, newLen - 1);
            }
            remaining = Math.max(0, newLen);
            currentBytes = Math.max(0, currentBytes - removedBytes);
            if (remove < tail.size()) {
                break;
            }
        }
        return currentBytes;
    }

    private long[] trimBytes(Jedis jedis, String key, long maxBytes, long bytes, long count) {
        long currentBytes = bytes;
        long remaining = count;
        long dropped = 0;
        while (remaining > 0 && currentBytes > maxBytes) {
            long start = Math.max(0, remaining - TAIL_CHUNK);
            List<String> tail = jedis.lrange(key, start, -1);
            if (tail == null || tail.isEmpty()) {
                break;
            }
            int remove = 0;
            long removedBytes = 0;
            long over = currentBytes - maxBytes;
            for (int i = tail.size() - 1; i >= 0 && removedBytes < over; i--) {
                remove++;
                removedBytes += utf8Length(tail.get(i));
            }
            if (remove == 0) {
                break;
            }
            long newLen = remaining - remove;
            if (newLen <= 0) {
                jedis.del(key);
            } else {
                jedis.ltrim(key, 0, newLen - 1);
            }
            remaining = Math.max(0, newLen);
            currentBytes = Math.max(0, currentBytes - removedBytes);
            dropped += remove;
        }
        return new long[]{currentBytes, dropped};
    }

    private Instant readOldestTs(Jedis jedis, String key) {
        String raw = jedis.lindex(key, -1);
        if (raw == null) {
            return null;
        }
        FilterDecisionEvent event = deserialize(raw);
        return event != null ? event.getTs() : null;
    }

    private String serialize(FilterDecisionEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (Exception e) {
            throw new IllegalStateException("Could not serialize decision event", e);
        }
    }

    private String serializeMeta(Meta meta) {
        try {
            return objectMapper.writeValueAsString(meta);
        } catch (Exception e) {
            throw new IllegalStateException("Could not serialize decision meta", e);
        }
    }

    private FilterDecisionEvent deserialize(String json) {
        if (json == null) {
            return null;
        }
        try {
            return objectMapper.readValue(json, FilterDecisionEvent.class);
        } catch (Exception e) {
            warnFailure("deserialize", e);
            return null;
        }
    }

    private static int utf8Length(String value) {
        return value != null ? value.getBytes(StandardCharsets.UTF_8).length : 0;
    }

    private void warnFailure(String kind, Throwable e) {
        log.debug("Filter decision store {} failed ({})", kind,
                e != null ? e.getClass().getSimpleName() : "unknown");
    }
}
