package org.eblocker.server.common.diagnostics;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.recorder.DeviceEventSanitizer;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory registry of active bounded temporary exceptions. Evaluated by
 * real decision hooks before the normal decision for one device and exactly
 * one normalized target domain. Nothing is persisted here; the exception
 * metadata lives in run metadata under the run TTL.
 */
@Singleton
public class TemporaryExceptionService {

    public interface ExpiryListener {
        void onLazyExpired(ActiveException expired);
    }

    public static final class ActiveException {
        private final String exceptionId;
        private final String runId;
        private final String deviceId;
        private final String target;
        private final Instant endsAt;

        public ActiveException(String exceptionId, String runId, String deviceId, String target, Instant endsAt) {
            this.exceptionId = exceptionId;
            this.runId = runId;
            this.deviceId = deviceId;
            this.target = target;
            this.endsAt = endsAt;
        }

        public String getExceptionId() { return exceptionId; }
        public String getRunId() { return runId; }
        public String getDeviceId() { return deviceId; }
        public String getTarget() { return target; }
        public Instant getEndsAt() { return endsAt; }
    }

    private final Clock clock;
    private final Map<String, ActiveException> activeByDevice = new ConcurrentHashMap<>();
    private final Map<String, ActiveException> activeById = new ConcurrentHashMap<>();
    private volatile ExpiryListener expiryListener;

    @Inject
    public TemporaryExceptionService(Clock clock) {
        this.clock = clock;
    }

    public void setExpiryListener(ExpiryListener expiryListener) {
        this.expiryListener = expiryListener;
    }

    /**
     * Activates an exception. Returns false if another exception is already
     * active for the same device.
     */
    public synchronized boolean activate(DeviceAnalysisException exception) {
        if (exception == null || exception.getId() == null || exception.getDeviceId() == null
                || exception.getTarget() == null || exception.getEndsAt() == null) {
            return false;
        }
        ActiveException existing = activeByDevice.get(exception.getDeviceId());
        if (existing != null && !existing.getExceptionId().equals(exception.getId())) {
            return false;
        }
        ActiveException active = new ActiveException(exception.getId(), exception.getRunId(),
                exception.getDeviceId(), exception.getTarget(), exception.getEndsAt());
        activeByDevice.put(exception.getDeviceId(), active);
        activeById.put(exception.getId(), active);
        return true;
    }

    /**
     * Fast decision-path check. Expires lazily once the end time is reached
     * and notifies the run service via the expiry listener (at most once).
     */
    public boolean isExempt(String deviceId, String domain) {
        return findExempt(deviceId, domain) != null;
    }

    /**
     * Returns the active temporary exception covering this device and target,
     * or null. Expires lazily like {@link #isExempt}.
     */
    public ActiveException findExempt(String deviceId, String domain) {
        if (deviceId == null || domain == null) {
            return null;
        }
        ActiveException active = activeByDevice.get(deviceId);
        if (active == null) {
            return null;
        }
        String normalizedDomain = DeviceEventSanitizer.normalizeDomain(domain);
        if (normalizedDomain == null || !active.getTarget().equals(normalizedDomain)) {
            return null;
        }
        Instant now = Instant.now(clock);
        if (!now.isBefore(active.getEndsAt())) {
            if (activeByDevice.remove(deviceId, active)) {
                activeById.remove(active.getExceptionId(), active);
                notifyExpired(active);
            }
            return null;
        }
        return active;
    }

    public ActiveException getActiveById(String exceptionId) {
        if (exceptionId == null) {
            return null;
        }
        ActiveException active = activeById.get(exceptionId);
        if (active == null) {
            return null;
        }
        if (!Instant.now(clock).isBefore(active.getEndsAt())) {
            deactivate(exceptionId);
            return null;
        }
        return active;
    }

    public boolean isActiveForDevice(String deviceId) {
        if (deviceId == null) {
            return false;
        }
        ActiveException active = activeByDevice.get(deviceId);
        return active != null && Instant.now(clock).isBefore(active.getEndsAt());
    }

    public ActiveException getActiveForDevice(String deviceId) {
        return deviceId != null ? activeByDevice.get(deviceId) : null;
    }

    public synchronized boolean deactivateByRun(String runId) {
        if (runId == null) {
            return false;
        }
        boolean removed = false;
        List<ActiveException> toRemove = new ArrayList<>();
        for (ActiveException active : activeByDevice.values()) {
            if (runId.equals(active.getRunId())) {
                toRemove.add(active);
            }
        }
        for (ActiveException active : toRemove) {
            if (activeByDevice.remove(active.getDeviceId(), active)) {
                activeById.remove(active.getExceptionId(), active);
                removed = true;
            }
        }
        return removed;
    }

    public synchronized boolean deactivate(String exceptionId) {
        if (exceptionId == null) {
            return false;
        }
        ActiveException active = activeById.remove(exceptionId);
        if (active == null) {
            return false;
        }
        activeByDevice.remove(active.getDeviceId(), active);
        return true;
    }

    public synchronized void clearAll() {
        activeByDevice.clear();
        activeById.clear();
    }

    public int size() {
        return activeByDevice.size();
    }

    /**
     * Removes all due exceptions and returns them for persistence/audit.
     */
    public synchronized List<ActiveException> expireDue(Instant now) {
        List<ActiveException> expired = new ArrayList<>();
        for (ActiveException active : new ArrayList<>(activeByDevice.values())) {
            if (!now.isBefore(active.getEndsAt()) && activeByDevice.remove(active.getDeviceId(), active)) {
                activeById.remove(active.getExceptionId(), active);
                expired.add(active);
            }
        }
        return expired;
    }

    private void notifyExpired(ActiveException active) {
        ExpiryListener listener = expiryListener;
        if (listener != null) {
            try {
                listener.onLazyExpired(active);
            } catch (RuntimeException ignored) {
                // fail-open on the decision path
            }
        }
    }
}
