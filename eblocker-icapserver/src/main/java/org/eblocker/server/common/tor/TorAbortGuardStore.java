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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Safety guard for the confirmation-gated strict-mode abort check. Before any
 * strict-abort SETCONF attempt the previous {@code DisableNetwork} value,
 * owning process instance and run id are stored under
 * {@code tor:status:abort-guard} (TTL 24 h, no secrets). It is cleared only
 * after a verified restore; a periodic recovery loop restores stale guards
 * from previous process instances or inactive runs, while guards owned by an
 * active run of the current process are never touched. Runtime-only Tor
 * configuration is touched via RESETCONF/SETCONF; saved Tor settings
 * (torrc/Redis exit countries) are never edited.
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
        this.instanceId = UUID.randomUUID().toString();
    }

    public TorAbortGuardStore(JedisPool jedisPool, ObjectMapper objectMapper, Clock clock, String instanceId) {
        this.jedisPool = jedisPool;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.instanceId = instanceId != null && !instanceId.trim().isEmpty()
                ? instanceId.trim() : UUID.randomUUID().toString();
    }

    public enum RecoveryStatus {
        NONE,
        SKIPPED_ACTIVE,
        RECOVERED,
        FAILED,
        MALFORMED
    }

    private final String instanceId;
    private final Set<String> activeRuns = ConcurrentHashMap.newKeySet();

    public static class GuardEntry {
        public String runId;
        public String deviceId;
        public String previousValue;
        public boolean previousPresent;
        public String startedAt;
        public String ownerInstanceId;
    }

    public String getInstanceId() {
        return instanceId;
    }

    public synchronized boolean begin(String runId, String deviceId, TorControlClient.ConfResult previous) {
        if (runId != null) {
            activeRuns.add(runId);
        }
        if (jedisPool == null) {
            return false;
        }
        GuardEntry entry = new GuardEntry();
        entry.runId = runId;
        entry.deviceId = deviceId;
        entry.previousPresent = previous != null && previous.isSuccess() && previous.isPresent();
        entry.previousValue = entry.previousPresent ? previous.getValue() : null;
        entry.startedAt = clock.instant().toString();
        entry.ownerInstanceId = instanceId;
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.setex(KEY, TTL_SECONDS, objectMapper.writeValueAsString(entry));
            return true;
        } catch (Exception e) {
            log.warn("Could not store Tor abort guard: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    public synchronized void endActiveRun(String runId) {
        if (runId != null) {
            activeRuns.remove(runId);
        }
    }

    public boolean isActiveRun(String runId) {
        return runId != null && activeRuns.contains(runId);
    }

    private boolean isOwnedByActiveCurrentRun(GuardEntry entry) {
        return entry != null && entry.runId != null
                && instanceId.equals(entry.ownerInstanceId)
                && activeRuns.contains(entry.runId);
    }

    public synchronized void clear(String runId) {
        if (jedisPool == null) {
            return;
        }
        try (Jedis jedis = jedisPool.getResource()) {
            String raw = jedis.get(KEY);
            if (raw == null) {
                if (runId != null) {
                    activeRuns.remove(runId);
                }
                return;
            }
            GuardEntry entry = objectMapper.readValue(raw, GuardEntry.class);
            if (entry == null || runId == null || runId.equals(entry.runId)) {
                jedis.del(KEY);
                if (entry != null && entry.runId != null) {
                    activeRuns.remove(entry.runId);
                }
            }
        } catch (Exception e) {
            log.warn("Could not clear Tor abort guard: {}", e.getClass().getSimpleName());
        }
        if (runId != null) {
            activeRuns.remove(runId);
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
     * Restores a stale guard after an interrupted icapserver process or a
     * failed restore of an inactive run. Guards owned by an active run of
     * this process instance are never restored or cleared here.
     */
    public synchronized RecoveryStatus recoverStaleStatus(TorControlClient controlClient) {
        if (jedisPool == null || controlClient == null) {
            return RecoveryStatus.NONE;
        }
        GuardEntry entry;
        try (Jedis jedis = jedisPool.getResource()) {
            String raw = jedis.get(KEY);
            if (raw == null) {
                return RecoveryStatus.NONE;
            }
            try {
                entry = objectMapper.readValue(raw, GuardEntry.class);
            } catch (Exception e) {
                return RecoveryStatus.MALFORMED;
            }
        } catch (Exception e) {
            log.warn("Could not read stale Tor abort guard: {}", e.getClass().getSimpleName());
            return RecoveryStatus.FAILED;
        }
        if (entry == null || entry.runId == null || entry.runId.trim().isEmpty()) {
            return RecoveryStatus.MALFORMED;
        }
        if (isOwnedByActiveCurrentRun(entry)) {
            return RecoveryStatus.SKIPPED_ACTIVE;
        }
        boolean restored = restore(controlClient, entry.previousPresent, entry.previousValue);
        if (restored) {
            clear(entry.runId);
            AUDIT.info("event=tor_abort_guard_recovered runId={} deviceId={}",
                    cleanToken(entry.runId), cleanToken(entry.deviceId));
            return RecoveryStatus.RECOVERED;
        }
        log.warn("Stale Tor abort guard restore failed");
        return RecoveryStatus.FAILED;
    }

    public boolean recoverStale(TorControlClient controlClient) {
        return recoverStaleStatus(controlClient) == RecoveryStatus.RECOVERED;
    }

    /**
     * Removes a malformed guard entry after bounded retries, attempting a
     * best-effort reset to Tor's default DisableNetwork value (0/unset) so a
     * corrupt key can neither leave Tor permanently disabled nor be refreshed
     * forever. Emits a content-free AUDIT line.
     */
    public synchronized boolean discardMalformed(TorControlClient controlClient) {
        if (jedisPool == null) {
            return false;
        }
        boolean resetOk = false;
        if (controlClient != null) {
            try {
                resetOk = controlClient.resetConf("DisableNetwork");
            } catch (RuntimeException e) {
                resetOk = false;
            }
        }
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.del(KEY);
        } catch (Exception e) {
            return false;
        }
        AUDIT.info("event=tor_abort_guard_malformed_removed resetOk={}", resetOk);
        return true;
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
        try {
            boolean commandOk;
            if (!previousPresent || previousValue == null || previousValue.isEmpty()) {
                commandOk = control.resetConf("DisableNetwork");
            } else {
                commandOk = control.setConfValue("DisableNetwork", previousValue);
            }
            TorControlClient.ConfResult after = control.getConf("DisableNetwork");
            boolean verified = after != null && after.isSuccess()
                    && matches(after, previousPresent, previousValue);
            return commandOk && verified;
        } catch (RuntimeException e) {
            return false;
        }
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
