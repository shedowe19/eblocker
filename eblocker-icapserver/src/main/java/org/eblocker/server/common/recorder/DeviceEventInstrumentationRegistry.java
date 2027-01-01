package org.eblocker.server.common.recorder;

import com.google.inject.Inject;
import com.google.inject.Singleton;

import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks freshness heartbeats from local metadata event sources
 * ({@code eblocker-tls-forwarder}, {@code eblocker-quic-proxy}). Used only to
 * distinguish "instrumented but no events in window" ({@code no_data}) from
 * "instrumentation not available" ({@code not_instrumented}) for the
 * conditional {@code TLS_HANDSHAKE} and {@code QUIC} stages. Heartbeats carry
 * no device, domain or content data.
 */
@Singleton
public class DeviceEventInstrumentationRegistry {

    public static final String SOURCE_TLS_FORWARDER = "tls-forwarder";
    public static final String SOURCE_QUIC_PROXY = "quic-proxy";
    public static final long HEARTBEAT_TTL_MILLIS = 10_000L;

    private static final Set<String> SOURCES = Set.of(SOURCE_TLS_FORWARDER, SOURCE_QUIC_PROXY);

    private final Clock clock;
    private final Map<String, Long> lastHeartbeatMillis = new ConcurrentHashMap<>();

    @Inject
    public DeviceEventInstrumentationRegistry(Clock clock) {
        this.clock = clock;
    }

    public static boolean isKnownSource(String source) {
        return source != null && SOURCES.contains(source);
    }

    public void recordHeartbeat(String source) {
        recordHeartbeat(source, clock.millis());
    }

    public void recordHeartbeat(String source, long nowMillis) {
        if (!isKnownSource(source)) {
            return;
        }
        lastHeartbeatMillis.put(source, nowMillis);
    }

    public boolean isSourceRegistered(String source, long nowMillis) {
        if (!isKnownSource(source)) {
            return false;
        }
        Long last = lastHeartbeatMillis.get(source);
        if (last == null) {
            return false;
        }
        return nowMillis - last <= HEARTBEAT_TTL_MILLIS && last - nowMillis <= HEARTBEAT_TTL_MILLIS;
    }

    /**
     * Returns the conditional stages whose local instrumentation is currently
     * registered (fresh heartbeat). Always-instrumented and never-instrumented
     * stages are not part of this set.
     */
    public Set<DeviceEventStage> instrumentedStages(Instant now) {
        long nowMillis = now != null ? now.toEpochMilli() : clock.millis();
        EnumSet<DeviceEventStage> stages = EnumSet.noneOf(DeviceEventStage.class);
        if (isSourceRegistered(SOURCE_TLS_FORWARDER, nowMillis)
                || isSourceRegistered(SOURCE_QUIC_PROXY, nowMillis)) {
            stages.add(DeviceEventStage.TLS_HANDSHAKE);
        }
        if (isSourceRegistered(SOURCE_QUIC_PROXY, nowMillis)) {
            stages.add(DeviceEventStage.QUIC);
        }
        return stages.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(stages);
    }

    public void clear() {
        lastHeartbeatMillis.clear();
    }
}
