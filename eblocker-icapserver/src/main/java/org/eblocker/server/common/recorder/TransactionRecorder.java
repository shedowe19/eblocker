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
package org.eblocker.server.common.recorder;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.icap.transaction.Transaction;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@Singleton
public class TransactionRecorder {
    private static final Logger LOG = LoggerFactory.getLogger(TransactionRecorder.class);
    private static final String STOP_REASON_TIME_LIMIT = "time limit reached";
    private static final String STOP_REASON_SIZE_LIMIT = "size limit reached";

    private final ScheduledExecutorService scheduledExecutorService;

    private final DataSource dataSource;
    private final TransactionHistory history;

    private final BaseURLs baseURLs;

    private final Object lock = new Object();

    private final long defaultTransactionRecorderTimeLimit;
    private final long defaultTransactionRecorderSizeLimit;
    private final long maxTransactionRecorderTimeLimit;
    private final long maxTransactionRecorderSizeLimit;

    private Date startTime;

    private long gatheredBytes;

    private long maxSeconds;

    private long maxBytes;

    private String deviceId;

    private Set<IpAddress> clientIps;

    private boolean active = false;

    private String stopReason;

    private ScheduledFuture<Void> terminator;

    private AtomicInteger n;

    @Inject
    public TransactionRecorder(
            @Named("highPrioScheduledExecutor") ScheduledExecutorService scheduledExecutorService,
            DataSource dataSource,
            BaseURLs baseURLs,
            @Named("transactionRecorder.default.size") int defaultTransactionRecorderSizeLimit,
            @Named("transactionRecorder.default.time") int defaultTransactionRecorderTimeLimit,
            @Named("transactionRecorder.max.size") int maxTransactionRecorderSizeLimit,
            @Named("transactionRecorder.max.time") int maxTransactionRecorderTimeLimit
    ) {
        this(scheduledExecutorService, dataSource, baseURLs, defaultTransactionRecorderSizeLimit,
                defaultTransactionRecorderTimeLimit, maxTransactionRecorderSizeLimit,
                maxTransactionRecorderTimeLimit, new TransactionHistory(Path.of("/var/lib/eblocker-history/transactions")));
    }

    TransactionRecorder(ScheduledExecutorService scheduledExecutorService, DataSource dataSource,
                        BaseURLs baseURLs, int defaultTransactionRecorderSizeLimit,
                        int defaultTransactionRecorderTimeLimit, int maxTransactionRecorderSizeLimit,
                        int maxTransactionRecorderTimeLimit, TransactionHistory history) {
        this.history = history;
        this.scheduledExecutorService = scheduledExecutorService;
        this.dataSource = dataSource;
        this.baseURLs = baseURLs;
        this.defaultTransactionRecorderSizeLimit = defaultTransactionRecorderSizeLimit;
        this.defaultTransactionRecorderTimeLimit = defaultTransactionRecorderTimeLimit;
        this.maxTransactionRecorderSizeLimit = maxTransactionRecorderSizeLimit;
        this.maxTransactionRecorderTimeLimit = maxTransactionRecorderTimeLimit;
    }

    public void activate(TransactionRecorderInfo transactionRecorderInfo) {
        synchronized (lock) {
            if (active) {
                throw new ConflictException("error.recorder.active");
            }

            String requestedDeviceId = transactionRecorderInfo.getDeviceId();
            if (requestedDeviceId == null || requestedDeviceId.isEmpty()) {
                throw new BadRequestException("error.device.required");
            }
            Device device = dataSource.getDevice(requestedDeviceId);
            if (device == null) {
                LOG.error("Device {} not found", requestedDeviceId);
                throw new NotFoundException("error.device.notFound");
            }
            Set<IpAddress> requestedClientIps = new HashSet<>(device.getIpAddresses());

            long requestedMaxSeconds = defaultTransactionRecorderTimeLimit;
            if (transactionRecorderInfo.getTimeLimitSeconds() > 0) {
                requestedMaxSeconds = transactionRecorderInfo.getTimeLimitSeconds();
            }
            if (requestedMaxSeconds > maxTransactionRecorderTimeLimit) {
                throw new BadRequestException("error.timeLimit.tooBig");
            }

            long requestedMaxBytes = defaultTransactionRecorderSizeLimit;
            if (transactionRecorderInfo.getSizeLimitBytes() > 0) {
                requestedMaxBytes = transactionRecorderInfo.getSizeLimitBytes();
            }
            if (requestedMaxBytes > maxTransactionRecorderSizeLimit) {
                throw new BadRequestException("error.sizeLimit.tooBig");
            }

            // No state change on archive failure. A new run must never silently erase the last one.
            try {
                history.archive(dataSource);
            } catch (IOException | RuntimeException e) {
                LOG.error("Cannot seal previous transaction recording; refusing new recording", e);
                throw new ConflictException("error.recorder.archive");
            }
            dataSource.deleteAll(RecordedTransaction.class);
            if (terminator != null && !terminator.isDone()) {
                terminator.cancel(true);
            }
            deviceId = requestedDeviceId;
            clientIps = requestedClientIps;
            maxSeconds = requestedMaxSeconds;
            maxBytes = requestedMaxBytes;
            active = true;
            stopReason = null;
            n = new AtomicInteger(0);
            terminator = scheduledExecutorService.schedule(
                    () -> stopWithReason(STOP_REASON_TIME_LIMIT), maxSeconds, TimeUnit.SECONDS);
            startTime = new Date();
            gatheredBytes = 0L;
        }
    }

    private Void stopWithReason(String reason) {
        synchronized (lock) {
            if (active) {
                stopReason = reason;
            }
            active = false;
            startTime = null;
        }
        return null;
    }

    public Void deactivate() {
        synchronized (lock) {
            active = false;
            startTime = null;
            stopReason = null;
        }
        return null;
    }

    public TransactionRecorderInfo getInfo() {
        synchronized (lock) {
            return new TransactionRecorderInfo(
                    deviceId,
                    maxSeconds,
                    maxBytes,
                    active,
                    startTime == null ? 0L : (System.currentTimeMillis() - startTime.getTime()) / 1000L,
                    gatheredBytes,
                    n == null ? 0 : n.get(),
                    stopReason
            );
        }
    }

    public void addTransaction(Transaction transaction, boolean outbound) {
        synchronized (lock) {
            if (!active) {
                return;
            }
            if (!outbound) {
                // Can only process requests at this time.
                // Do not check transaction.isRequest().
                // A blocked or redirected request would be a response now!
                return;
            }
            if (!clientIps.contains(transaction.getOriginalClientIP())) {
                // Wrong client
                return;
            }
            if (transaction.getUrl().startsWith(baseURLs.selectURLForPage(transaction.getUrl()))) {
                // Do not record requests to eBlocker
                return;
            }

            int id = n.incrementAndGet();
            RecordedTransaction recordedTransaction = new RecordedTransaction(id, transaction);
            dataSource.save(recordedTransaction, id);
            gatheredBytes += transactionSize(transaction);
            if (maxBytes > 0 && gatheredBytes >= maxBytes) {
                LOG.info("Transaction recorder stopped: size limit reached ({} bytes >= {} bytes)",
                        gatheredBytes, maxBytes);
                stopWithReason(STOP_REASON_SIZE_LIMIT);
            }
        }
    }

    private long transactionSize(Transaction transaction) {
        long bytes = 0;
        if (transaction.getRequest() != null && transaction.getRequest().content() != null) {
            bytes += transaction.getRequest().content().readableBytes();
        }
        if (transaction.getResponse() != null && transaction.getResponse().content() != null) {
            bytes += transaction.getResponse().content().readableBytes();
        }
        if (bytes == 0 && transaction.getContent() != null) {
            bytes += transaction.getContent().length();
        }
        if (bytes == 0) {
            if (transaction.getUrl() != null) {
                bytes += transaction.getUrl().length();
            }
            if (transaction.getRequest() != null && transaction.getRequest().headers() != null) {
                for (String name : transaction.getRequest().headers().names()) {
                    bytes += name.length();
                    for (String value : transaction.getRequest().headers().getAll(name)) {
                        bytes += value == null ? 0 : value.length();
                    }
                }
            }
            if (bytes == 0) {
                bytes = 1;
            }
        }
        return bytes;
    }

    public List<RecordedTransaction> getRecordedTransactions() {
        return dataSource.getAll(RecordedTransaction.class).
                stream().
                sorted(Comparator.comparingInt(RecordedTransaction::getId)).
                collect(Collectors.toList());
    }

    public List<RecordedTransaction> getRecordedTransactions(String domain) {
        return dataSource.getAll(RecordedTransaction.class).
                stream().
                filter(t -> t.getDomain().equals(domain)).
                sorted(Comparator.comparingInt(RecordedTransaction::getId)).
                collect(Collectors.toList());
    }

}
