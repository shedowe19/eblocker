/*
 * Copyright 2021 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.common.recorder;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.DomainRecordingDataSource;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.http.service.DeviceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collections;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Records requested domains in bins of a certain duration (e.g. one hour).
 * Bins expire after a configured time (e.g. one day).
 *
 * <p>Device deletion and device reset purge the device's legacy
 * {@code recorded_domains:device:<mac>:*} bins (Redis, archive and
 * in-memory current bin) through the {@link DeviceService} listener
 * registered by {@link #init()}. This mirrors the personal-firewall
 * decision recorder cleanup: reset recreates the same device id with
 * default settings, so keeping pre-reset domains would leak old history
 * into the reset device. The dashboard view reset ({@link #resetRecording})
 * remains a non-destructive view operation (#109).</p>
 */
@Singleton
@SubSystemService(value = SubSystem.EVENT_LISTENER, initPriority = 6, allowUninitializedCalls = true)
public class DomainRequestRecorder {
    private static final Logger LOG = LoggerFactory.getLogger(DomainRequestRecorder.class);
    private static final Pattern DEVICE_ID_PATTERN =
            Pattern.compile("^(?:device:)?([0-9a-f]{12})$", Pattern.CASE_INSENSITIVE);
    private static final Pattern HARDWARE_ADDRESS_PATTERN =
            Pattern.compile("^(?:device:)?([0-9a-f]{2}(?::[0-9a-f]{2}){5})$", Pattern.CASE_INSENSITIVE);
    private final DomainRecordingDataSource dataSource;
    private final Clock clock;
    private final long binLengthInSeconds;
    private final AtomicBoolean listenerRegistered = new AtomicBoolean();
    private volatile DeviceService deviceService;

    // Per-device purge generation: incremented under the recorder monitor on
    // delete/reset/developer purge so in-flight and queued pre-purge writes
    // cannot recreate data after the purge. Reads are lock-free for the
    // request-path enqueue capture; ordering against purge is still enforced
    // by the recorder monitor. Retained across purge/re-add like
    // FilterDecisionRecorder's DeviceState purgeGeneration.
    private final ConcurrentHashMap<String, Long> purgeGenerations = new ConcurrentHashMap<>();

    // Mapping: deviceId => RecordedDomainBin
    private Map<String, RecordedDomainBin> currentBins;

    @Inject
    public DomainRequestRecorder(@Named("domainRecorder.binLengthInSeconds") long binLengthInSeconds,
                                 DomainRecordingDataSource dataSource,
                                 Clock clock) {
        this.dataSource = dataSource;
        this.clock = clock;
        currentBins = new Hashtable<>();
        this.binLengthInSeconds = binLengthInSeconds;
    }

    @Inject(optional = true)
    public void setDeviceService(DeviceService deviceService) {
        this.deviceService = deviceService;
    }

    @SubSystemInit
    public void init() {
        DeviceService service = deviceService;
        if (service == null || !listenerRegistered.compareAndSet(false, true)) {
            return;
        }
        try {
            service.addListener(new DeviceService.DeviceChangeListener() {
                @Override
                public void onChange(Device device) {
                    // nothing to do
                }

                @Override
                public void onDelete(Device device) {
                    purgeDevice(device);
                }

                @Override
                public void onReset(Device device) {
                    purgeDevice(device);
                }
            });
        } catch (RuntimeException e) {
            listenerRegistered.set(false);
            throw e;
        }
    }

    public void recordRequest(String deviceId, String domain, boolean blocked, boolean patternRequest) {
        if (deviceId == null) {
            return;
        }
        recordRequest(deviceId, domain, blocked, patternRequest, getPurgeGeneration(deviceId));
    }

    /**
     * Records a request only if the device is still recordable and its purge
     * generation still matches {@code expectedGeneration}. The generation is
     * captured before the {@link DeviceService} lookup so a delete/reset purge
     * that completes while the writer is between the guard and the monitor
     * invalidates the write; queued callers can pass the generation captured
     * at enqueue time to drop pre-purge entries even after a same-MAC re-add.
     */
    public void recordRequest(String deviceId, String domain, boolean blocked, boolean patternRequest,
                              long expectedGeneration) {
        if (deviceId == null || !isDeviceRecordable(deviceId)) {
            return;
        }
        String key = generationKey(deviceId);
        synchronized (this) {
            if (purgeGenerations.getOrDefault(key, 0L) != expectedGeneration) {
                return;
            }
            Instant now = clock.instant();

            RecordedDomainBin bin = currentBins.computeIfAbsent(deviceId, k -> loadOrCreateBin(k, now));
            if (!bin.isWritable(now)) {
                if (isExpired(bin)) {
                    dataSource.archiveExpired(deviceId, bin);
                } else {
                    dataSource.save(deviceId, bin);
                }
                bin = createBin(now);
                currentBins.put(deviceId, bin);
            }
            bin.update(domain, blocked, patternRequest);
        }
    }

    public long getPurgeGeneration(String deviceId) {
        String key = generationKey(deviceId);
        return key == null ? 0L : purgeGenerations.getOrDefault(key, 0L);
    }

    private static String generationKey(String deviceId) {
        if (deviceId == null) {
            return null;
        }
        String canonical = canonicalDeviceId(deviceId);
        return canonical != null ? canonical : deviceId;
    }

    private void invalidateWritesLocked(String deviceId) {
        String key = generationKey(deviceId);
        if (key != null) {
            purgeGenerations.merge(key, 1L, Long::sum);
        }
    }

    private boolean isDeviceRecordable(String deviceId) {
        DeviceService service = deviceService;
        if (service == null) {
            return true;
        }
        try {
            Device device = service.getDeviceById(deviceId);
            return device != null && device.isEnabled() && device.isDomainRecordingEnabled();
        } catch (RuntimeException e) {
            return false;
        }
    }

    static String canonicalDeviceId(Device device) {
        if (device == null) {
            return null;
        }
        String canonical = canonicalDeviceId(device.getId());
        if (canonical != null) {
            return canonical;
        }
        return canonicalDeviceId(device.getHardwareAddress());
    }

    static String canonicalDeviceId(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        Matcher matcher = DEVICE_ID_PATTERN.matcher(trimmed);
        if (matcher.matches()) {
            return Device.ID_PREFIX + matcher.group(1).toLowerCase(Locale.ROOT);
        }
        matcher = HARDWARE_ADDRESS_PATTERN.matcher(trimmed);
        if (matcher.matches()) {
            return Device.ID_PREFIX + matcher.group(1).replace(":", "").toLowerCase(Locale.ROOT);
        }
        return null;
    }

    private void purgeDevice(Device device) {
        if (device == null) {
            return;
        }
        String rawDeviceId = device.getId();
        String deviceId = canonicalDeviceId(device);
        if (deviceId == null) {
            return;
        }
        synchronized (this) {
            invalidateWritesLocked(deviceId);
            try {
                dataSource.removeBins(deviceId);
            } catch (RuntimeException e) {
                LOG.warn("Could not purge recorded domains for {}: {}; stale legacy keys may remain until TTL",
                        deviceId, e.getClass().getSimpleName());
            } finally {
                currentBins.remove(deviceId);
                if (rawDeviceId != null) {
                    currentBins.remove(rawDeviceId);
                }
            }
        }
    }

    private RecordedDomainBin loadOrCreateBin(String deviceId, Instant now) {
        return dataSource.getBins(deviceId).stream()
                .filter(bin -> bin.isWritable(now))
                .findAny()
                .orElse(createBin(now));
    }

    private RecordedDomainBin createBin(Instant begin) {
        return new RecordedDomainBin(begin, begin.plusSeconds(binLengthInSeconds));
    }

    public synchronized Map<String, RecordedDomainCounter> getRecordedDomainRequests(String deviceId) {
        return aggregate(deviceId, false);
    }

    public synchronized Map<String, RecordedDomainCounter> getDashboardRequests(String deviceId) {
        return aggregate(deviceId, true);
    }

    private Map<String, RecordedDomainCounter> aggregate(String deviceId, boolean dashboard) {
        Stream<RecordedDomainBin> bins = dataSource.getBins(deviceId).stream();

        RecordedDomainBin current = currentBins.get(deviceId);
        if (current != null && !isExpired(current)) {
            bins = Stream.concat(
                    // the current bin might have been saved already, so remove it:
                    bins.filter(bin -> !bin.getBegin().equals(current.getBegin())),
                    Stream.of(current)
            );
        }
        Map<String, RecordedDomainCounter> result = new HashMap<>();
        bins.sorted(Comparator.comparing(RecordedDomainBin::getBegin)).forEachOrdered(bin -> {
            if (dashboard && bin.dashboardRequests() != null) {
                result.clear();
                merge(result, bin.dashboardRequests());
            } else {
                merge(result, bin.getRequests());
            }
        });
        return result;
    }

    /**
     * Returns detached copies of the persisted and in-memory bins (deduplicated
     * by begin, sorted by begin) for a device. The current in-memory bin is
     * copied while holding the recorder monitor; persisted bins are fetched
     * outside the monitor so Redis I/O cannot block {@link #recordRequest}.
     * A concurrent bin rotation may become visible only on the next refresh
     * (bounded race); returned bins/counters never share mutable state with
     * the recorder and may be iterated safely by callers.
     */
    public List<RecordedDomainBin> getRecordedDomainBins(String deviceId) {
        if (deviceId == null) {
            return Collections.emptyList();
        }
        Map<Instant, RecordedDomainBin> byBegin = new LinkedHashMap<>();

        // Snapshot the current bin under the recorder lock only (short copy).
        RecordedDomainBin currentSnapshot = null;
        synchronized (this) {
            RecordedDomainBin current = currentBins.get(deviceId);
            if (current != null && !isExpired(current) && current.getBegin() != null && current.getEnd() != null) {
                currentSnapshot = copyBin(current);
            }
        }
        if (currentSnapshot != null) {
            byBegin.put(currentSnapshot.getBegin(), currentSnapshot);
        }

        // Persisted bins are fetched and copied outside the recorder lock.
        Set<RecordedDomainBin> stored = dataSource.getBins(deviceId);
        if (stored != null) {
            for (RecordedDomainBin bin : stored) {
                if (bin != null && bin.getBegin() != null && bin.getEnd() != null
                        && !byBegin.containsKey(bin.getBegin())) {
                    byBegin.put(bin.getBegin(), copyBin(bin));
                }
            }
        }

        List<RecordedDomainBin> bins = new ArrayList<>(byBegin.values());
        bins.sort(Comparator.comparing(RecordedDomainBin::getBegin));
        return bins;
    }

    private static RecordedDomainBin copyBin(RecordedDomainBin bin) {
        RecordedDomainBin copy = new RecordedDomainBin(bin.getBegin(), bin.getEnd());
        Map<String, RecordedDomainCounter> requests = bin.getRequests();
        if (requests != null) {
            for (Map.Entry<String, RecordedDomainCounter> entry : requests.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {
                    continue;
                }
                RecordedDomainCounter counter = new RecordedDomainCounter();
                counter.update(entry.getValue());
                copy.getRequests().put(entry.getKey(), counter);
            }
        }
        return copy;
    }

    private boolean isExpired(RecordedDomainBin bin) {
        return clock.instant().isAfter(dataSource.getExpiration(bin));
    }

    private void merge(Map<String, RecordedDomainCounter> result, Map<String, RecordedDomainCounter> requests) {
        for (String domain: requests.keySet()) {
            RecordedDomainCounter counter = result.computeIfAbsent(domain, d -> new RecordedDomainCounter());
            counter.update(requests.get(domain));
        }
    }

    public synchronized Instant getRecordingStart(String deviceId) {
        Instant start = null;
        for (RecordedDomainBin bin : dataSource.getBins(deviceId)) {
            if (bin != null && bin.getBegin() != null && (start == null || bin.getBegin().isBefore(start))) {
                start = bin.getBegin();
            }
        }
        RecordedDomainBin current = currentBins.get(deviceId);
        if (current != null && !isExpired(current) && current.getBegin() != null
                && (start == null || current.getBegin().isBefore(start))) {
            start = current.getBegin();
        }
        return start;
    }

    public synchronized Instant getRecordingEnd(String deviceId) {
        Instant end = null;
        for (RecordedDomainBin bin : dataSource.getBins(deviceId)) {
            if (bin != null && bin.getEnd() != null && (end == null || bin.getEnd().isAfter(end))) {
                end = bin.getEnd();
            }
        }
        RecordedDomainBin current = currentBins.get(deviceId);
        if (current != null && !isExpired(current) && current.getEnd() != null
                && (end == null || current.getEnd().isAfter(end))) {
            end = current.getEnd();
        }
        return end;
    }

    public synchronized void resetRecording(String deviceId) {
        // The legacy dashboard DELETE is a view operation, even for old clients.
        RecordedDomainBin current = currentBins.get(deviceId);
        if (current == null || isExpired(current)) {
            current = dataSource.getBins(deviceId).stream()
                    .max(Comparator.comparing(RecordedDomainBin::getBegin)).orElse(null);
        }
        if (current == null) {
            return;
        }
        RecordedDomainBin reset = current.withEmptyDashboard();
        // Publish only after persistence succeeds. A failed reset leaves both views intact.
        dataSource.save(deviceId, reset);
        currentBins.put(deviceId, reset);
    }

    /** Only for the admin-authorized developer operation. */
    public synchronized void purgeHistory(String deviceId) {
        if (deviceId == null || !deviceId.matches("device:[a-fA-F0-9]{12}")) {
            throw new IllegalArgumentException("Invalid device id");
        }
        invalidateWritesLocked(deviceId);
        dataSource.removeBins(deviceId);
        currentBins.remove(deviceId);
    }

    public synchronized void saveCurrent() {
        currentBins.forEach(dataSource::save);
    }
}
