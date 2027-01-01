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
package org.eblocker.server.icap.transaction;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.recorder.TransactionRecorder;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.system.FatalErrorHandler;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.common.util.UrlUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.util.List;
import java.util.Locale;

@ChannelHandler.Sharable
@Singleton
public class TransactionHandler extends ChannelInboundHandlerAdapter {
    private static final Logger log = LoggerFactory.getLogger(TransactionHandler.class);
    private static final Logger OPTIMIZE_LOG = LoggerFactory.getLogger("OPTIMIZE");

    private final TransactionProcessorsConfiguration configuration;

    private final TransactionRecorder transactionRecorder;
    private final DeviceEventRecorder eventRecorder;
    private final FatalErrorHandler fatalErrorHandler;

    public TransactionHandler(
            TransactionProcessorsConfiguration configuration,
            TransactionRecorder transactionRecorder
    ) {
        this(configuration, transactionRecorder, null, FatalErrorHandler.noOp());
    }

    public TransactionHandler(
            TransactionProcessorsConfiguration configuration,
            TransactionRecorder transactionRecorder,
            FatalErrorHandler fatalErrorHandler
    ) {
        this(configuration, transactionRecorder, null, fatalErrorHandler);
    }

    @Inject
    public TransactionHandler(
            TransactionProcessorsConfiguration configuration,
            TransactionRecorder transactionRecorder,
            DeviceEventRecorder eventRecorder,
            FatalErrorHandler fatalErrorHandler
    ) {
        log.info("Creating new TransactionHandler");
        this.configuration = configuration;
        this.transactionRecorder = transactionRecorder;
        this.eventRecorder = eventRecorder;
        this.fatalErrorHandler = fatalErrorHandler != null ? fatalErrorHandler : FatalErrorHandler.noOp();
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
        if (!(msg instanceof Transaction)) {
            ctx.fireChannelRead(msg);
            return;
        }

        Transaction transaction = (Transaction) msg;

        log.debug("Received transaction:\n>>>>---------------------------{}>>>>---------------------------\n", transaction);

        try {
            boolean outbound;
            boolean requestTransaction = transaction.isRequest();
            boolean responsePipelineRan = false;
            if (transaction.isRequest()) {
                log.debug("Handling REQMOD Transaction for {}", transaction.getUrl());
                outbound = true;
                processRequest(transaction);
                if (transaction.isResponse() && !transaction.isComplete()) {
                    log.debug("Running RESPMOD pipeline for upstream-forwarded response {}", transaction.getUrl());
                    outbound = false;
                    processResponse(transaction);
                    responsePipelineRan = true;
                }
            } else {//isResponse
                log.debug("Handling RESPMOD Transaction for {}, ContentType={}{}", transaction.getUrl(), transaction.getContentType(), (transaction.isPreview() ? " [PREVIEW]" : ""));
                outbound = false;
                processResponse(transaction);
            }

            if (requestTransaction) {
                recordRequestOutcome(transaction, responsePipelineRan);
            }
            transactionRecorder.addTransaction(transaction, outbound);
        } catch (Error e) {
            log.error("Fatal error processing ICAP transaction for {}", transaction.getUrl(), e);
            transaction.setComplete(true);
            ctx.channel().writeAndFlush(transaction);
            fatalErrorHandler.onFatalError("ICAP TransactionHandler channelRead", e);
            throw e;
        } catch (RuntimeException e) {
            log.error("Failed to process ICAP transaction for {}, failing open", transaction.getUrl(), e);
            recordTransactionAbort(transaction, "exception");
            transaction.setComplete(true);
        }

        ctx.channel().writeAndFlush(transaction);
        log.debug("Processed transaction:\n>>>>---------------------------{}>>>>---------------------------\n", transaction);

    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        log.error("Unhandled ICAP TransactionHandler exception", cause);
        if (cause instanceof Error) {
            fatalErrorHandler.onFatalError("ICAP TransactionHandler exceptionCaught", cause);
        }
        ctx.close();
    }

    private void processRequest(Transaction transaction) {
        OPTIMIZE_LOG.info("Processing request: {} ...", transaction.getUrl());
        process(transaction, configuration.getRequestProcessors());
    }

    private void processResponse(Transaction transaction) {
        OPTIMIZE_LOG.info("Processing response: {} ...", transaction.getUrl());
        process(transaction, configuration.getResponseProcessors());
    }

    private void process(Transaction transaction, List<TransactionProcessor> processors) {
        for (TransactionProcessor processor : processors) {
            if (!processor.process(transaction)) {
                return;
            }
        }
    }

    private void recordRequestOutcome(Transaction transaction, boolean responsePipelineRan) {
        if (eventRecorder == null || transaction == null) {
            return;
        }
        try {
            Session session = transaction.getSession();
            if (session == null || session.getDeviceId() == null) {
                return;
            }
            String deviceId = session.getDeviceId();
            if (!eventRecorder.isCapturingDevice(deviceId)) {
                return;
            }
            String url = transaction.getUrl();
            String domain = hostnameOf(url);
            if (domain == null) {
                return;
            }
            int port = portOf(url);
            String abortReason = abortReason(transaction, responsePipelineRan);
            if (abortReason != null) {
                eventRecorder.recordAbort(deviceId, domain, abortReason, "icap");
                return;
            }
            // Allowed/forwarded requests (including HTTPS responses produced by
            // the tls-forwarder) are not aborts. icapserver does not observe
            // origin TCP/TLS handshakes, so v1 records only CONNECT_TCP metadata
            // here and leaves TLS_HANDSHAKE not_instrumented (Q7).
            eventRecorder.recordConnectTcp(deviceId, domain, port, "tcp", "icap");
        } catch (RuntimeException e) {
            log.warn("Device event recorder hook failed in transaction handler ({})",
                    e.getClass().getSimpleName());
        }
    }

    private static String abortReason(Transaction transaction, boolean responsePipelineRan) {
        String marked = transaction.getAbortReason();
        if (marked != null && !marked.isBlank()) {
            return marked.toLowerCase(Locale.ROOT);
        }
        Decision decision = explicitAbortDecision(transaction);
        if (decision != null) {
            return decision.name().toLowerCase(Locale.ROOT);
        }
        // Legacy/mocked processors may convert the request to an immediate
        // synthetic response without setting decision/filterResult. Real
        // transactions mark abortReason in block()/redirect()/noContent(); this
        // fallback only catches unreported immediate block-like responses and
        // never classifies already-forwarded responses (response object or
        // RESPMOD pipeline present) as aborts.
        if (!responsePipelineRan && transaction.isResponse() && transaction.isComplete()
                && transaction.getResponse() == null) {
            return "block";
        }
        return null;
    }

    private static Decision explicitAbortDecision(Transaction transaction) {
        // NO_CONTENT is intentionally not an abort here: EBlockerFilterProcessor
        // leaves NO_CONTENT on allowed requests when it ignores the decision;
        // only an actually applied noContent() call marks abortReason.
        if (transaction.getFilterResult() != null
                && isAbortDecision(transaction.getFilterResult().getDecision())) {
            return transaction.getFilterResult().getDecision();
        }
        if (isAbortDecision(transaction.getDecision())) {
            return transaction.getDecision();
        }
        return null;
    }

    private static boolean isAbortDecision(Decision decision) {
        return decision == Decision.BLOCK
                || decision == Decision.REDIRECT
                || decision == Decision.ASK;
    }

    private void recordTransactionAbort(Transaction transaction, String reason) {
        if (eventRecorder == null || transaction == null) {
            return;
        }
        try {
            Session session = transaction.getSession();
            if (session == null || session.getDeviceId() == null) {
                return;
            }
            String deviceId = session.getDeviceId();
            if (!eventRecorder.isCapturingDevice(deviceId)) {
                return;
            }
            String domain = hostnameOf(transaction.getUrl());
            if (domain != null) {
                eventRecorder.recordAbort(deviceId, domain, reason, "icap");
            }
        } catch (RuntimeException e) {
            log.warn("Device event recorder hook failed in transaction handler ({})",
                    e.getClass().getSimpleName());
        }
    }

    private static String hostnameOf(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            String host = UrlUtils.getHostname(url);
            return host != null && !host.isBlank() ? host : null;
        } catch (RuntimeException e) {
            try {
                URI uri = URI.create(url);
                return uri.getHost();
            } catch (RuntimeException ignored) {
                return null;
            }
        }
    }

    private static int portOf(String url) {
        boolean https = url != null && url.regionMatches(true, 0, "https://", 0, 8);
        int defaultPort = https ? 443 : 80;
        if (url == null) {
            return defaultPort;
        }
        try {
            URI uri = URI.create(url);
            return uri.getPort() > 0 ? uri.getPort() : defaultPort;
        } catch (RuntimeException e) {
            return defaultPort;
        }
    }
}
