package org.eblocker.server.common.tor;

import com.google.inject.Singleton;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * In-memory last-probe summary per device for the Tor read model. Reset on
 * icapserver restart ("noch nicht gemessen"/not measured rather than stale
 * fabricated data). Bounded to the most recent devices.
 */
@Singleton
public class TorProbeHistory {

    public static final int MAX_DEVICES = 512;

    private final Map<String, TorStatusResponse.LastProbe> lastProbes =
            new LinkedHashMap<String, TorStatusResponse.LastProbe>(16, 0.75f, false) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, TorStatusResponse.LastProbe> eldest) {
                    return size() > MAX_DEVICES;
                }
            };

    public synchronized void record(String deviceId, TorStatusResponse.LastProbe probe) {
        if (deviceId == null || deviceId.trim().isEmpty() || probe == null) {
            return;
        }
        lastProbes.put(deviceId.trim(), probe);
    }

    public synchronized TorStatusResponse.LastProbe getLast(String deviceId) {
        if (deviceId == null) {
            return null;
        }
        return lastProbes.get(deviceId.trim());
    }

    public synchronized void clear(String deviceId) {
        if (deviceId != null) {
            lastProbes.remove(deviceId.trim());
        }
    }

    public synchronized void clearAll() {
        lastProbes.clear();
    }
}
