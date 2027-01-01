package org.eblocker.server.common.tor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.time.Clock;
import java.time.Instant;

/**
 * Short-lived safety guard for the confirmation-gated strict-mode abort check.
 * Before disabling Tor's network at runtime the previous {@code DisableNetwork}
 * value is stored under {@code tor:status:abort-guard} (TTL 120 s, no secrets);
 * it is deleted only after a verified restore and recovered on startup if the
 * icapserver stopped mid-check. Runtime-only Tor configuration is touched via
 * RESETCONF/SETCONF; saved Tor settings (torrc/Redis exit countries) are never
 * edited.
 */
@Singleton
public class TorAbortGuardStore {

    private static final Logger log = LoggerFactory.getLogger(TorAbortGuardStore.class);

    public static final String KEY = "tor:status:abort-guard";
    public static final int TTL_SECONDS = 24 * 60 * 60;

    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");

    private final JedisPool jedisPool;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Inject
    public TorAbortGuardStore(JedisPool jedisPool, ObjectMapper objectMapper, Clock clock) {
        this.jedisPool = jedisPool;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public static class GuardEntry {
        public String runId;
        public String deviceId;
        public String previousValue;
        public boolean previousPresent;
        public String startedAt;
    }

    public boolean begin(String runId, String deviceId, TorControlClient.ConfResult previous) {
        if (jedisPool == null) {
            return false;
        }
        GuardEntry entry = new GuardEntry();
        entry.runId = runId;
        entry.deviceId = deviceId;
        entry.previousPresent = previous != null && previous.isSuccess() && previous.isPresent();
        entry.previousValue = entry.previousPresent ? previous.getValue() : null;
        entry.startedAt = clock.instant().toString();
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.setex(KEY, TTL_SECONDS, objectMapper.writeValueAsString(entry));
            return true;
        } catch (Exception e) {
            log.warn("Could not store Tor abort guard: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    public void clear(String runId) {
        if (jedisPool == null) {
            return;
        }
        try (Jedis jedis = jedisPool.getResource()) {
            String raw = jedis.get(KEY);
            if (raw == null) {
                return;
            }
            GuardEntry entry = objectMapper.readValue(raw, GuardEntry.class);
            if (entry == null || runId == null || runId.equals(entry.runId)) {
                jedis.del(KEY);
            }
        } catch (Exception e) {
            log.warn("Could not clear Tor abort guard: {}", e.getClass().getSimpleName());
        }
    }

    /**
     * Extends the guard TTL while recovery retries are still pending so a
     * long Tor control outage cannot silently expire the only marker.
     */
    public boolean refreshTtl(String runId) {
        if (jedisPool == null) {
            return false;
        }
        try (Jedis jedis = jedisPool.getResource()) {
            String raw = jedis.get(KEY);
            if (raw == null) {
                return false;
            }
            if (runId != null) {
                GuardEntry entry = objectMapper.readValue(raw, GuardEntry.class);
                if (entry != null && entry.runId != null && !runId.equals(entry.runId)) {
                    return false;
                }
            }
            jedis.expire(KEY, TTL_SECONDS);
            return true;
        } catch (Exception e) {
            log.warn("Could not refresh Tor abort guard TTL: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    public boolean hasPendingGuard() {
        if (jedisPool == null) {
            return false;
        }
        try (Jedis jedis = jedisPool.getResource()) {
            return jedis.exists(KEY);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Restores a stale guard after an interrupted icapserver process. Returns
     * true when a guard was found and restore was attempted and verified.
     */
    public boolean recoverStale(TorControlClient controlClient) {
        if (jedisPool == null || controlClient == null) {
            return false;
        }
        GuardEntry entry;
        try (Jedis jedis = jedisPool.getResource()) {
            String raw = jedis.get(KEY);
            if (raw == null) {
                return false;
            }
            entry = objectMapper.readValue(raw, GuardEntry.class);
        } catch (Exception e) {
            log.warn("Could not read stale Tor abort guard: {}", e.getClass().getSimpleName());
            return false;
        }
        if (entry == null) {
            return false;
        }
        boolean restored = restore(controlClient, entry.previousPresent, entry.previousValue);
        if (restored) {
            clear(entry.runId);
            AUDIT.info("event=tor_abort_guard_recovered runId={} deviceId={}",
                    cleanToken(entry.runId), cleanToken(entry.deviceId));
        } else {
            log.warn("Stale Tor abort guard restore failed");
        }
        return restored;
    }

    private static String cleanToken(String value) {
        if (value == null) {
            return "-";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length() && sb.length() < 64; i++) {
            char c = value.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-';
            sb.append(allowed ? c : '_');
        }
        return sb.length() == 0 ? "-" : sb.toString();
    }

    static boolean restore(TorControlClient control, boolean previousPresent, String previousValue) {
        if (control == null) {
            return false;
        }
        boolean commandOk;
        if (!previousPresent || previousValue == null || previousValue.isEmpty()) {
            commandOk = control.resetConf("DisableNetwork");
        } else {
            commandOk = control.setConfValue("DisableNetwork", previousValue);
        }
        TorControlClient.ConfResult after = control.getConf("DisableNetwork");
        boolean verified = after.isSuccess() && matches(after, previousPresent, previousValue);
        return commandOk && verified;
    }

    static boolean matches(TorControlClient.ConfResult after, boolean previousPresent, String previousValue) {
        if (after == null || !after.isSuccess()) {
            return false;
        }
        if (!previousPresent || previousValue == null || previousValue.isEmpty()) {
            return !after.isPresent() || after.getValue() == null || after.getValue().isEmpty();
        }
        return after.isPresent() && previousValue.equals(after.getValue());
    }
}
