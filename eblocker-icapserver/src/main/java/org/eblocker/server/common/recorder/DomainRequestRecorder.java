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
import org.eblocker.server.common.data.DomainRecordingDataSource;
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
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Records requested domains in bins of a certain duration (e.g. one hour).
 * Bins expire after a configured time (e.g. one day).
 */
@Singleton
public class DomainRequestRecorder {
    private static final Logger LOG = LoggerFactory.getLogger(DomainRequestRecorder.class);
    private final DomainRecordingDataSource dataSource;
    private final Clock clock;
    private final long binLengthInSeconds;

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

    public synchronized void recordRequest(String deviceId, String domain, boolean blocked, boolean patternRequest) {
        Instant now = clock.instant();

        RecordedDomainBin bin = currentBins.computeIfAbsent(deviceId, k -> loadOrCreateBin(k, now));
        if (!bin.isWritable(now)) {
            RecordedDomainBin current = currentBins.remove(deviceId);
            if (!isExpired(current)) {
                dataSource.save(deviceId, current);
            }
            bin = createBin(now);
            currentBins.put(deviceId, bin);
        }
        bin.update(domain, blocked, patternRequest);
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

    /** Package-private, reserved for the future admin-authorized purge operation; not reachable via HTTP. */
    synchronized void purgeHistory(String deviceId) {
        if (deviceId == null || !deviceId.matches("device:[a-fA-F0-9]{12}")) {
            throw new IllegalArgumentException("Invalid device id");
        }
        dataSource.removeBins(deviceId);
        currentBins.remove(deviceId);
    }

    public synchronized void saveCurrent() {
        currentBins.forEach(dataSource::save);
    }
}
