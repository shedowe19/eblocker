package org.eblocker.server.common.tor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.http.service.DeveloperModeService;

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
    private final TorAbortGuardRecovery abortGuardRecovery;
    private volatile TorStrictModeService torStrictModeService;
    private boolean initialized;

    @Inject
    public TorDisturbanceMonitor(TorControlClient controlClient, TorDisturbanceRing ring,
                                 TorAbortGuardStore abortGuardStore,
                                 TorAbortGuardRecovery abortGuardRecovery,
                                 DeveloperModeService developerModeService) {
        this.controlClient = controlClient;
        this.ring = ring;
        this.abortGuardStore = abortGuardStore;
        this.abortGuardRecovery = abortGuardRecovery;
        if (developerModeService != null) {
            developerModeService.addTeardownListener(this::onDeveloperModeDeactivated);
            developerModeService.addActivationListener(this::onDeveloperModeActivated);
        }
    }

    @Inject(optional = true)
    public void setTorStrictModeService(TorStrictModeService torStrictModeService) {
        this.torStrictModeService = torStrictModeService;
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
                // Recovery is best effort; the periodic recovery loop retries.
            }
        }
        if (abortGuardRecovery != null) {
            abortGuardRecovery.start();
        }
        if (controlClient != null && ring != null) {
            controlClient.startEventMonitor(event -> {
                ring.record(event);
                TorStrictModeService strict = torStrictModeService;
                if (strict != null) {
                    strict.onTorEvent(event);
                }
            });
        }
    }

    private void onDeveloperModeDeactivated() {
        // Cancelled runs perform their own finally-guarded restore; stop the
        // background retry loop so no extra control traffic races them.
        if (abortGuardRecovery != null) {
            abortGuardRecovery.stop();
        }
    }

    private void onDeveloperModeActivated() {
        if (initialized && abortGuardRecovery != null) {
            abortGuardRecovery.start();
        }
    }

    public void shutdown() {
        if (abortGuardRecovery != null) {
            abortGuardRecovery.stop();
        }
        if (controlClient != null) {
            controlClient.shutdown();
        }
    }

    public synchronized boolean isRunning() {
        return initialized && controlClient != null && controlClient.isEventMonitorStarted();
    }
}
