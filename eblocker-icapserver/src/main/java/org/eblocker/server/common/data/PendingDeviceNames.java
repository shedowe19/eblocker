/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.common.data;

import com.google.inject.Inject;
import com.google.inject.Singleton;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Bounded, thread-safe cache for host names received via DHCP before the
 * corresponding device has been created. DeviceFactory consumes an entry once
 * when creating the device.
 */
@Singleton
public class PendingDeviceNames {
    static final int DEFAULT_MAX_ENTRIES = 1024;
    static final long DEFAULT_TTL_MILLIS = 10 * 60 * 1000L;

    private final int maxEntries;
    private final long ttlMillis;
    private final LongSupplier clock;
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    @Inject
    public PendingDeviceNames() {
        this(DEFAULT_MAX_ENTRIES, DEFAULT_TTL_MILLIS, System::currentTimeMillis);
    }

    PendingDeviceNames(int maxEntries, long ttlMillis, LongSupplier clock) {
        if (maxEntries <= 0) {
            throw new IllegalArgumentException("maxEntries must be positive");
        }
        if (ttlMillis <= 0) {
            throw new IllegalArgumentException("ttlMillis must be positive");
        }
        this.maxEntries = maxEntries;
        this.ttlMillis = ttlMillis;
        this.clock = clock;
    }

    public synchronized void put(String deviceId, String hostname) {
        if (deviceId == null || hostname == null) {
            return;
        }
        long now = clock.getAsLong();
        pruneExpired(now);
        entries.remove(deviceId);
        entries.put(deviceId, new Entry(hostname, now));
        while (entries.size() > maxEntries) {
            Iterator<String> iterator = entries.keySet().iterator();
            if (!iterator.hasNext()) {
                break;
            }
            iterator.next();
            iterator.remove();
        }
    }

    public synchronized String consume(String deviceId) {
        if (deviceId == null) {
            return null;
        }
        pruneExpired(clock.getAsLong());
        Entry entry = entries.remove(deviceId);
        return entry == null ? null : entry.hostname;
    }

    public synchronized String peek(String deviceId) {
        if (deviceId == null) {
            return null;
        }
        pruneExpired(clock.getAsLong());
        Entry entry = entries.get(deviceId);
        return entry == null ? null : entry.hostname;
    }

    public synchronized void remove(String deviceId) {
        if (deviceId != null) {
            entries.remove(deviceId);
        }
    }

    public synchronized int size() {
        pruneExpired(clock.getAsLong());
        return entries.size();
    }

    public synchronized void clear() {
        entries.clear();
    }

    private void pruneExpired(long now) {
        entries.entrySet().removeIf(entry -> now - entry.getValue().timestamp >= ttlMillis);
    }

    private static final class Entry {
        private final String hostname;
        private final long timestamp;

        private Entry(String hostname, long timestamp) {
            this.hostname = hostname;
            this.timestamp = timestamp;
        }
    }
}
