package org.eblocker.server.http.service;

/**
 * Minimal injectable scheduler abstraction for the provider health monitor
 * and retry backoff. Production uses the shared low-priority scheduled
 * executor; tests supply a deterministic fake.
 */
public interface WireGuardProviderScheduler {

    Cancellable schedule(Runnable task, long delayMillis);

    interface Cancellable {
        void cancel();
    }

    WireGuardProviderScheduler NO_OP = (task, delayMillis) -> () -> {
    };
}
