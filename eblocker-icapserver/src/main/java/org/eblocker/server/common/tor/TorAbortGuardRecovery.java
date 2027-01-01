package org.eblocker.server.common.tor;

import com.google.inject.Inject;
import com.google.inject.Singleton;

/**
 * Periodic, bounded-backoff recovery loop for a pending
 * {@code tor:status:abort-guard}. A one-shot startup attempt could miss a
 * temporarily unreachable Tor control port; this loop retries (extending the
 * guard TTL while Tor is down) until restore is verified or the loop is
 * stopped on shutdown/Developer Mode deactivation. Recovery writes only a
 * content-free AUDIT line.
 */
@Singleton
public class TorAbortGuardRecovery {

    public static final long DEFAULT_INITIAL_DELAY_MILLIS = 2000L;
    public static final long DEFAULT_MAX_DELAY_MILLIS = 60000L;

    private final TorAbortGuardStore guardStore;
    private final TorControlClient controlClient;
    private final long initialDelayMillis;
    private final long maxDelayMillis;
    private final Object lock = new Object();
    private volatile boolean running;
    private volatile boolean stopped;
    private Thread thread;
    private long attempts;

    @Inject
    public TorAbortGuardRecovery(TorAbortGuardStore guardStore, TorControlClient controlClient) {
        this(guardStore, controlClient, DEFAULT_INITIAL_DELAY_MILLIS, DEFAULT_MAX_DELAY_MILLIS);
    }

    public TorAbortGuardRecovery(TorAbortGuardStore guardStore,
                                 TorControlClient controlClient,
                                 long initialDelayMillis,
                                 long maxDelayMillis) {
        this.guardStore = guardStore;
        this.controlClient = controlClient;
        this.initialDelayMillis = Math.max(10L, initialDelayMillis);
        this.maxDelayMillis = Math.max(this.initialDelayMillis, maxDelayMillis);
    }

    public void start() {
        synchronized (lock) {
            if (running || guardStore == null || controlClient == null) {
                return;
            }
            running = true;
            stopped = false;
            Thread t = new Thread(this::loop, "tor-abort-guard-recovery");
            t.setDaemon(true);
            thread = t;
            t.start();
        }
    }

    public void stop() {
        synchronized (lock) {
            stopped = true;
            running = false;
            if (thread != null) {
                thread.interrupt();
                thread = null;
            }
        }
    }

    public boolean isRunning() {
        return running;
    }

    public long getAttempts() {
        return attempts;
    }

    /**
     * Single synchronous recovery attempt for tests or teardown.
     */
    public boolean attemptOnce() {
        if (guardStore == null || controlClient == null) {
            return false;
        }
        try {
            if (!guardStore.hasPendingGuard()) {
                return false;
            }
            attempts++;
            boolean restored = guardStore.recoverStale(controlClient);
            if (!restored) {
                guardStore.refreshTtl(null);
            }
            return restored;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void loop() {
        long delay = initialDelayMillis;
        while (!stopped) {
            try {
                if (guardStore.hasPendingGuard()) {
                    if (attemptOnce()) {
                        delay = initialDelayMillis;
                    } else {
                        delay = Math.min(maxDelayMillis, Math.max(initialDelayMillis, delay * 2L));
                    }
                } else {
                    delay = initialDelayMillis;
                }
            } catch (RuntimeException e) {
                delay = Math.min(maxDelayMillis, Math.max(initialDelayMillis, delay * 2L));
            }
            if (stopped) {
                break;
            }
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        running = false;
    }
}
