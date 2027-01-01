package org.eblocker.server.common.tor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;

/**
 * Starts the persistent Tor control event subscription and feeds received
 * events into the bounded Redis disturbance ring.
 */
@Singleton
@SubSystemService(value = SubSystem.BACKGROUND_TASKS, initPriority = -1, allowUninitializedCalls = true)
public class TorDisturbanceMonitor {

    private final TorControlClient controlClient;
    private final TorDisturbanceRing ring;
    private final TorAbortGuardStore abortGuardStore;
    private boolean initialized;

    @Inject
    public TorDisturbanceMonitor(TorControlClient controlClient, TorDisturbanceRing ring,
                                 TorAbortGuardStore abortGuardStore) {
        this.controlClient = controlClient;
        this.ring = ring;
        this.abortGuardStore = abortGuardStore;
    }

    @SubSystemInit
    public synchronized void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        if (abortGuardStore != null && controlClient != null) {
            try {
                abortGuardStore.recoverStale(controlClient);
            } catch (RuntimeException e) {
                // Recovery is best effort; the guard key keeps its TTL.
            }
        }
        if (controlClient != null && ring != null) {
            controlClient.startEventMonitor(ring::record);
        }
    }

    public synchronized boolean isRunning() {
        return initialized && controlClient != null && controlClient.isEventMonitorStarted();
    }
}
