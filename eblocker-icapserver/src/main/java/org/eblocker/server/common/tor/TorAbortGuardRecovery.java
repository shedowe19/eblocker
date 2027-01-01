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
    public static final int MAX_MALFORMED_ATTEMPTS = 3;

    private final Object lock = new Object();
    private volatile boolean running;
    private volatile boolean stopped;
    private Thread thread;
    private long attempts;
    private int malformedAttempts;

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
     * Single synchronous recovery attempt. Returns the store status so callers
     * can distinguish an active owned guard (never touched) from failures.
     */
    public TorAbortGuardStore.RecoveryStatus attemptOnceStatus() {
        if (guardStore == null || controlClient == null) {
            return TorAbortGuardStore.RecoveryStatus.NONE;
        }
        try {
            attempts++;
            TorAbortGuardStore.RecoveryStatus status = guardStore.recoverStaleStatus(controlClient);
            if (status == TorAbortGuardStore.RecoveryStatus.FAILED) {
                guardStore.refreshTtl(null);
                malformedAttempts = 0;
            } else if (status == TorAbortGuardStore.RecoveryStatus.MALFORMED) {
                malformedAttempts++;
                if (malformedAttempts >= MAX_MALFORMED_ATTEMPTS) {
                    guardStore.discardMalformed(controlClient);
                    malformedAttempts = 0;
                }
            } else {
                malformedAttempts = 0;
            }
            return status;
        } catch (RuntimeException e) {
            return TorAbortGuardStore.RecoveryStatus.FAILED;
        }
    }

    /**
     * Single synchronous recovery attempt for tests or teardown.
     */
    public boolean attemptOnce() {
        return attemptOnceStatus() == TorAbortGuardStore.RecoveryStatus.RECOVERED;
    }

    private void loop() {
        long delay = initialDelayMillis;
        while (!stopped) {
            TorAbortGuardStore.RecoveryStatus status = TorAbortGuardStore.RecoveryStatus.NONE;
            try {
                status = attemptOnceStatus();
                if (status == TorAbortGuardStore.RecoveryStatus.FAILED
                        || status == TorAbortGuardStore.RecoveryStatus.MALFORMED) {
                    delay = Math.min(maxDelayMillis, Math.max(initialDelayMillis, delay * 2L));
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
