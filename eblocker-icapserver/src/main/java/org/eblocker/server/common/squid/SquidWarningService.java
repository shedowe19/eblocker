/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.common.squid;

import com.google.common.collect.Lists;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.crypto.CryptoException;
import org.eblocker.crypto.pki.PKI;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.HistoryArchive;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.executor.RetryingRunnable;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.http.service.DeviceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.cert.CertificateParsingException;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.ListIterator;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Singleton
@SubSystemService(SubSystem.BACKGROUND_TASKS)
public class SquidWarningService {
    private static final Logger log = LoggerFactory.getLogger(SquidWarningService.class);

    private final long backlogMaxAgeInDays;
    private final Set<String> ignoredErrors;
    private final long updateTaskInitialDelay;
    private final long updateTaskFixedRate;
    private final long updateTaskMaxRetries;
    private final Clock clock;
    private final DataSource dataSource;
    private final DeviceService deviceService;
    private final ScheduledExecutorService executorService;
    private final SquidCacheLogReader cacheLogReader;
    private final SquidConfigController squidConfigController;
    private final List<FailedConnectionsListener> listeners = new ArrayList<>();
    private final List<java.util.function.Consumer<Boolean>> recordingStateListeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    private final HistoryArchive archive;
    private List<FailedConnectionLogEntry> pending = Collections.emptyList();
    private Future<?> updateTask;

    @Inject
    public SquidWarningService(@Named("squid.ssl.error.backlog.max.age.days") long backlogMaxAgeInDays,
                               @Named("squid.ssl.error.ignored") String ignoredErrors,
                               @Named("executor.squidWarning.startupDelay") long updateTaskInitialDelay,
                               @Named("executor.squidWarning.fixedRate") long updateTaskFixedRate,
                               @Named("executor.squidWarning.maxRetries") long updateTaskMaxRetries,
                               Clock clock,
                               DataSource dataSource,
                               DeviceService deviceService,
                               @Named("lowPrioScheduledExecutor") ScheduledExecutorService executorService,
                               SquidCacheLogReader cacheLogReader,
                               SquidConfigController squidConfigController,
                               HistoryArchive archive) {
        this.backlogMaxAgeInDays = backlogMaxAgeInDays;
        this.ignoredErrors = splitAndTrim(ignoredErrors);
        this.updateTaskInitialDelay = updateTaskInitialDelay;
        this.updateTaskFixedRate = updateTaskFixedRate;
        this.updateTaskMaxRetries = updateTaskMaxRetries;
        this.clock = clock;
        this.dataSource = dataSource;
        this.deviceService = deviceService;
        this.executorService = executorService;
        this.cacheLogReader = cacheLogReader;
        this.squidConfigController = squidConfigController;

        this.archive = archive;
    }

    @SubSystemInit
    public synchronized void init() throws IOException {
        if (dataSource.getSslRecordErrors()) {
            start();
        }
    }

    public void addListener(FailedConnectionsListener listener) {
        listeners.add(listener);
    }

    public void addRecordingStateListener(java.util.function.Consumer<Boolean> listener) {
        if (listener != null) {
            recordingStateListeners.add(listener);
        }
    }

    public boolean isEnabled() {
        return dataSource.getSslRecordErrors();
    }

    public synchronized void clearFailedConnections() {
        log.debug("removing all failed connections");
        cacheLogReader.pollFailedConnections();
        pending = Collections.emptyList();
        dataSource.delete(FailedConnectionsEntity.class);
        notifyFailedConnectionListenersOnReset();
    }

    public synchronized void setRecordingFailedConnectionsEnabled(boolean enabled) throws IOException {
        boolean currentlyEnabled = dataSource.getSslRecordErrors();
        if (currentlyEnabled == enabled) {
            log.debug("recording is already {}", enabled);
            return;
        }

        if (enabled) {
            start();
        } else {
            stop();
        }

        dataSource.setSslRecordErrors(enabled);
        squidConfigController.updateSquidConfig();
        for (java.util.function.Consumer<Boolean> listener : recordingStateListeners) {
            try {
                listener.accept(enabled);
            } catch (RuntimeException e) {
                log.warn("Recording state listener failed", e);
            }
        }
    }

    private void start() throws IOException {
        log.info("starting log reader");
        cacheLogReader.start();

        log.info("scheduling update task");
        Runnable runnable = new RetryingRunnable(this::updateFailedConnections, updateTaskMaxRetries);
        updateTask = executorService.scheduleAtFixedRate(runnable, updateTaskInitialDelay, updateTaskFixedRate, TimeUnit.SECONDS);
    }

    private void stop() throws IOException {
        log.info("stopping log reader");
        cacheLogReader.stop();

        log.info("canceling update task");
        updateTask.cancel(false);

        // Stopping recording does not revoke access to previously collected evidence.
        updateFailedConnections();
    }

    private synchronized void updateFailedConnections() {
        List<FailedConnectionLogEntry> failedConnectionLogEntries = fetchFailedConnectionLogEntries();
        if (failedConnectionLogEntries.isEmpty()) {
            log.debug("No new failed connections");
            return;
        } else {
            mergeInNewFailedConnections(failedConnectionLogEntries);
        }
    }

    private List<FailedConnectionLogEntry> fetchFailedConnectionLogEntries() {
        if (!dataSource.getSslRecordErrors()) {
            log.debug("recording errors disabled");
        }

        log.debug("running update");

        // Retry an uncommitted batch before polling more events.
        if (!pending.isEmpty()) {
            return pending;
        }
        List<FailedConnectionLogEntry> newFailedConnections = cacheLogReader.pollFailedConnections();
        if (newFailedConnections.isEmpty()) {
            log.debug("No new failed connections");
        }
        return newFailedConnections;
    }

    private synchronized List<FailedConnection> mergeInNewFailedConnections(List<FailedConnectionLogEntry> failedConnectionLogEntries) {
        pending = failedConnectionLogEntries;
        List<FailedConnection> failedConnections = new ArrayList<>(load());
        List<FailedConnection> retired = new ArrayList<>();
        // Retire stale evidence before merging new failures for the same domain.
        retireOldEntries(failedConnections, retired);
        boolean modified = insertUpdateNewEntries(failedConnections, failedConnectionLogEntries, retired);
        retireOldEntries(failedConnections, retired);
        if (!retired.isEmpty()) {
            // On failure do not overwrite the source or discard the polled batch.
            archive.append("https", retired);
            modified = true;
        }
        failedConnections.sort(Comparator.comparing(FailedConnection::getLastOccurrence));
        if (modified) {
            log.debug("update finished - writing changes to db");
            save(failedConnections);
            notifyFailedConnectionListenersOnChange(failedConnections);
        } else {
            log.debug("update finished - no changes");
        }

        pending = Collections.emptyList();
        return failedConnections;
    }

    public synchronized List<FailedConnection> updatedFailedConnections() {
        List<FailedConnectionLogEntry> failedConnectionLogEntries = fetchFailedConnectionLogEntries();

        return mergeInNewFailedConnections(failedConnectionLogEntries);
    }

    private void notifyFailedConnectionListenersOnChange(List<FailedConnection> failedConnections) {
        listeners.forEach(listener -> {
            try {
                listener.onChange(failedConnections);
            } catch (Exception e) {
                log.error("Exception while calling FailedConnectionsListener", e);
            }
        });
    }

    private void notifyFailedConnectionListenersOnReset() {
        listeners.forEach(listener -> {
            try {
                listener.onReset();
            } catch (Exception e) {
                log.error("Exception while calling FailedConnectionsListener", e);
            }
        });
    }

    private boolean insertUpdateNewEntries(List<FailedConnection> failedConnections, List<FailedConnectionLogEntry> polledFailedConnections,
                                           List<FailedConnection> retired) {
        boolean modified = false;
        for (FailedConnectionLogEntry entry : polledFailedConnections) {
            List<String> domains = getDomains(entry);
            if (domains.isEmpty()) {
                log.warn("could not extract any domain from failed log entry");
                continue;
            }

            if (ignoredErrors.contains(entry.getError())) {
                log.info("error {} is ignored", entry.getError());
                continue;
            }

            Device device = deviceService.getDeviceById(entry.getDeviceId());
            if (device == null || !device.isSslRecordErrorsEnabled()) {
                log.debug("Error recording disabled or device removed");
                continue;
            }

            modified = true;
            ListIterator<FailedConnection> i = findFailedConnections(failedConnections, domains);
            if (i != null) {
                FailedConnection failedConnection = i.previous();
                List<String> deviceIds = addIfNotExists(entry.getDeviceId(), new ArrayList<>(failedConnection.getDeviceIds()));
                List<String> errors = addIfNotExists(entry.getError(), new ArrayList<>(failedConnection.getErrors()));
                List<Instant> occurrences = new ArrayList<>(failedConnection.getOccurrences());
                if (occurrences.size() == FailedConnection.MAX_OCCURRENCES) {
                    Instant oldest = occurrences.remove(0);
                    retired.add(new FailedConnection(failedConnection.getDeviceIds(), failedConnection.getDomains(),
                            failedConnection.getErrors(), oldest));
                }
                occurrences.add(entry.getInstant());
                Instant firstOccurrence = failedConnection.getFirstOccurrence() != null
                        && failedConnection.getFirstOccurrence().isBefore(entry.getInstant())
                        ? failedConnection.getFirstOccurrence() : entry.getInstant();
                FailedConnection newConnection = new FailedConnection(deviceIds, domains, errors, entry.getInstant(),
                        occurrences, failedConnection.getTotalCount() + 1, firstOccurrence);
                i.set(newConnection);
            } else {
                List<String> deviceIds = Lists.newArrayList(entry.getDeviceId());
                List<String> errors = Lists.newArrayList(entry.getError());
                FailedConnection newConnection = new FailedConnection(deviceIds, domains, errors, entry.getInstant(),
                        Collections.singletonList(entry.getInstant()), 1, entry.getInstant());
                failedConnections.add(newConnection);
            }
        }

        return modified;
    }

    private List<String> addIfNotExists(String entry, List<String> list) {
        if (!list.contains(entry)) {
            list.add(entry);
        }
        return list;
    }

    private void retireOldEntries(List<FailedConnection> active, List<FailedConnection> retired) {
        Instant cutoff = ZonedDateTime.now(clock).minusDays(backlogMaxAgeInDays).toInstant();
        active.removeIf(connection -> {
            if (connection.getLastOccurrence().isAfter(cutoff)) return false;
            retired.add(connection);
            return true;
        });
    }

    private List<FailedConnection> load() {
        FailedConnectionsEntity entity = dataSource.get(FailedConnectionsEntity.class);
        if (entity == null) {
            return new ArrayList<>();
        }
        return entity.getFailedConnections();
    }

    private void save(List<FailedConnection> failedConnections) {
        FailedConnectionsEntity entity = new FailedConnectionsEntity(failedConnections);
        if (dataSource.save(entity) == null) {
            throw new IllegalStateException("Could not save HTTPS failure history");
        }
    }

    private List<String> getDomains(FailedConnectionLogEntry entry) {
        if (entry.getSni() != null) {
            return Collections.singletonList(entry.getSni());
        }

        if (entry.getCertificate() != null) {
            return extractDomainsFromCertificate(entry.getCertificate());
        }

        if (entry.getHost() != null) {
            return Collections.singletonList(entry.getHost());
        }

        return Collections.emptyList();
    }

    private List<String> extractDomainsFromCertificate(String pem) {
        try {
            X509Certificate certificate = PKI.loadCertificate(new ByteArrayInputStream(pem.getBytes()));
            String cn = PKI.getCN(certificate);
            List<String> altNames = certificate.getSubjectAlternativeNames().stream().map(n -> (String) n.get(1)).collect(Collectors.toList());

            LinkedHashSet<String> domains = new LinkedHashSet<>();
            domains.add(cn);
            domains.addAll(altNames);
            return new ArrayList<>(domains);
        } catch (IOException | CryptoException | CertificateParsingException e) {
            log.warn("Failed to decode certificate: {}", pem, e);
            return Collections.emptyList();
        }
    }

    private ListIterator findFailedConnections(List<FailedConnection> connections, List<String> domains) {
        ListIterator<FailedConnection> i = connections.listIterator();
        while (i.hasNext()) {
            FailedConnection connection = i.next();
            if (connection.getDomains().equals(domains)) {
                return i;
            }
        }
        return null;
    }

    private Set<String> splitAndTrim(String input) {
        Set<String> values = new HashSet<>();
        for (String value : input.split(",")) {
            values.add(value.trim());
        }
        return values;
    }

    public interface FailedConnectionsListener {
        void onChange(List<FailedConnection> failedConnections);

        void onReset();
    }
}
