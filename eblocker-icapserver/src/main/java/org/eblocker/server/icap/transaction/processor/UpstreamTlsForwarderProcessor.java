/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.icap.transaction.processor;

import ch.mimo.netty.handler.codec.icap.IcapHeaders;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.transaction.Decision;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.icap.ch.mimo.icap.IcapTransaction;
import org.eblocker.server.icap.transaction.Transaction;
import org.eblocker.server.icap.transaction.TransactionProcessor;
import org.eblocker.server.icap.transaction.processor.filter.PatternBlockerUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.Flow;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Forwards eligible bumped HTTPS requests through the local eblocker-tls-forwarder daemon
 * (Chrome uTLS + HTTP/2 upstream) inside ICAP REQMOD, then attaches the upstream HTTP
 * response so {@link org.eblocker.server.icap.transaction.TransactionHandler} runs the
 * standard RESPMOD content/cosmetic/scriptlet filtering pipeline before Squid replies to
 * the client.
 *
 * <p>Falls back cleanly ({@code return true}) to direct Squid forwarding when the local
 * forwarder is disabled/unavailable, for non-HTTPS/Tor/VPN/WebSocket/local requests,
 * or for oversized streaming payloads.
 */
@Singleton
public class UpstreamTlsForwarderProcessor implements TransactionProcessor {
    private static final Logger log = LoggerFactory.getLogger(UpstreamTlsForwarderProcessor.class);
    private static final Logger FILTER_LOG = LoggerFactory.getLogger("FILTER_LOG");

    static final String FORWARD_URL_HEADER = "X-eBlocker-Forward-URL";
    static final String DEVICE_ID_HEADER = "X-eBlocker-Device-Id";
    static final String PROXY_ERROR_HEADER = "X-eBlocker-Proxy-Error";

    private static final String DEFAULT_FORWARDER_URL = "http://127.0.0.1:3129/";
    private static final int DEFAULT_MAX_BODY_BYTES = 16 * 1024 * 1024;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(25);
    private static final Duration DEFAULT_BODY_TIMEOUT = Duration.ofSeconds(12);
    private static final String BODY_TIMEOUT_THREAD_NAME = "tls-forwarder-body-timeout";
    private static final java.util.regex.Pattern DEVICE_ID_TOKEN =
            java.util.regex.Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    private static final Set<String> STREAMING_CONTENT_TYPES = Set.of(
            "text/event-stream",
            "multipart/x-mixed-replace",
            "application/grpc",
            "application/grpc+proto",
            "application/grpc-web",
            "application/grpc-web+proto",
            "application/x-ndjson",
            "application/json-seq",
            "application/stream+json",
            "application/x-json-stream"
    );

    private static final Set<String> RESTRICTED_OR_HOP_REQ_HEADERS = Set.of(
            "connection",
            "content-length",
            "expect",
            "host",
            "keep-alive",
            "proxy-authenticate",
            "proxy-authorization",
            "proxy-connection",
            "te",
            "trailer",
            "transfer-encoding",
            "upgrade",
            "via",
            "x-forwarded-for",
            "forwarded",
            "x-eblocker-session-id",
            "x-eblocker-forward-url",
            "x-eblocker-device-id"
    );

    private static final Set<String> HOP_RESP_HEADERS = Set.of(
            "connection",
            "keep-alive",
            "proxy-authenticate",
            "proxy-authorization",
            "proxy-connection",
            "te",
            "trailer",
            "transfer-encoding",
            "upgrade",
            "content-length",
            "x-eblocker-proxy-error"
    );

    private final DeviceService deviceService;
    private final BaseURLs baseURLs;
    private final PatternBlockerUtils patternBlockerUtils;
    private final String controlBarHostName;
    private final HttpClient httpClient;
    private final ScheduledExecutorService bodyTimeoutScheduler;

    private boolean enabled = true;
    private URI forwarderUri = URI.create(DEFAULT_FORWARDER_URL);
    private int maxBodyBytes = DEFAULT_MAX_BODY_BYTES;
    private Duration bodyTimeout = DEFAULT_BODY_TIMEOUT;

    @Inject
    public UpstreamTlsForwarderProcessor(
            DeviceService deviceService,
            BaseURLs baseURLs,
            PatternBlockerUtils patternBlockerUtils,
            @Named("network.control.bar.host.name") String controlBarHostName
    ) {
        this(deviceService, baseURLs, patternBlockerUtils, controlBarHostName,
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .connectTimeout(CONNECT_TIMEOUT)
                        .build());
    }

    UpstreamTlsForwarderProcessor(
            DeviceService deviceService,
            BaseURLs baseURLs,
            PatternBlockerUtils patternBlockerUtils,
            String controlBarHostName,
            HttpClient httpClient
    ) {
        this.deviceService = deviceService;
        this.baseURLs = baseURLs;
        this.patternBlockerUtils = patternBlockerUtils;
        this.controlBarHostName = controlBarHostName;
        this.httpClient = httpClient;
        this.bodyTimeoutScheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, BODY_TIMEOUT_THREAD_NAME);
            thread.setDaemon(true);
            return thread;
        });
    }

    @Inject(optional = true)
    void setEnabled(@Named("tls.forwarder.enabled") boolean enabled) {
        this.enabled = enabled;
    }

    @Inject(optional = true)
    void setForwarderUrl(@Named("tls.forwarder.url") String url) {
        if (url != null && !url.isBlank()) {
            this.forwarderUri = URI.create(url.trim());
        }
    }

    @Inject(optional = true)
    void setMaxBodyBytes(@Named("tls.forwarder.max.body.bytes") int maxBodyBytes) {
        if (maxBodyBytes > 0) {
            this.maxBodyBytes = maxBodyBytes;
        }
    }

    void setBodyTimeout(Duration bodyTimeout) {
        if (bodyTimeout != null && !bodyTimeout.isZero() && !bodyTimeout.isNegative()) {
            this.bodyTimeout = bodyTimeout;
        }
    }

    void shutdown() {
        bodyTimeoutScheduler.shutdownNow();
    }

    @Override
    public boolean process(Transaction transaction) {
        if (!enabled || transaction == null || !transaction.isRequest()) {
            return true;
        }

        FullHttpRequest req = transaction.getRequest();
        if (req == null) {
            return true;
        }

        String url = transaction.getUrl();
        if (!isEligibleUrl(url, req, transaction.getSession())) {
            return true;
        }

        // If Squid sent Preview: 0 for a request that still has a body to upload, request 100 Continue first.
        if (needsFullRequestBody(transaction, req)) {
            transaction.setComplete(false);
            return false;
        }

        HttpRequest outboundReq;
        try {
            outboundReq = buildForwardRequest(url, req, transaction.getSession());
        } catch (IllegalArgumentException e) {
            log.debug("Skipping tlsfwd for malformed URL {}", url, e);
            return true;
        }

        HttpResponse<BodyResult> upstreamResp;
        try {
            BoundedBodyHandler bodyHandler = new BoundedBodyHandler(
                    maxBodyBytes,
                    bodyTimeout,
                    bodyTimeoutScheduler,
                    HttpMethod.HEAD.equals(req.getMethod()));
            upstreamResp = httpClient.send(outboundReq, bodyHandler);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.debug("Interrupted waiting on eblocker-tls-forwarder for {}", url);
            return true;
        } catch (IOException e) {
            log.debug("Failed reading response from eblocker-tls-forwarder for {}, falling back to Squid: {}", url, e.toString());
            return true;
        }

        BodyResult bodyResult = upstreamResp.body();
        if (bodyResult == null || bodyResult.isFallback()) {
            if (bodyResult != null) {
                switch (bodyResult.fallbackReason()) {
                    case PROXY_ERROR:
                        log.debug("eblocker-tls-forwarder reported upstream error for {}, falling back to Squid", url);
                        break;
                    case OVERSIZED_DECLARED:
                        long declaredLen = upstreamResp.headers().firstValueAsLong("content-length").orElse(-1L);
                        log.debug("Response {} declares Content-Length={} > {}, falling back to Squid streaming", url, declaredLen, maxBodyBytes);
                        break;
                    case STREAMING_CONTENT:
                        log.debug("Response {} has streaming content type or upgrade status, falling back to Squid streaming", url);
                        break;
                }
            }
            return true;
        }

        byte[] bodyBytes = bodyResult.bytes();
        FullHttpResponse nettyResp = toNettyResponse(req.getMethod(), upstreamResp, bodyBytes);

        Session session = transaction.getSession();
        if (session != null) {
            FILTER_LOG.info("{}\tFI\t{}\t{}\t{}", session.getShortId(), Decision.PASS, url, "TLSFWD");
            patternBlockerUtils.countPassedDomain(session, transaction);
        }

        if (transaction instanceof IcapTransaction) {
            ((IcapTransaction) transaction).getIcapRequest().removeHeader(IcapHeaders.Names.PREVIEW);
        }
        transaction.setResponse(nettyResp);
        if (HttpMethod.HEAD.equals(req.getMethod())) {
            transaction.setComplete(true);
        } else {
            transaction.setComplete(false);
        }
        return false;
    }

    private boolean isEligibleUrl(String url, FullHttpRequest req, Session session) {
        if (url == null || !url.regionMatches(true, 0, "https://", 0, 8)) {
            return false;
        }
        // CONNECT (including HTTP/3 extended CONNECT for WebSocket/WebTransport)
        // creates a tunnel and cannot be forwarded through the bounded HTTP/TLS
        // forwarder. Let the normal filter pipeline decide and keep the request
        // for the QUIC proxy's own tunnel handling.
        if (HttpMethod.CONNECT.equals(req.getMethod())) {
            return false;
        }
        String upgrade = req.headers().get(HttpHeaders.Names.UPGRADE);
        if (upgrade != null && upgrade.toLowerCase(Locale.ROOT).contains("websocket")) {
            return false;
        }
        if (baseURLs != null && baseURLs.matchesAny(url)) {
            return false;
        }
        if (session == null) {
            return false;
        }
        Device device = deviceService != null ? deviceService.getDeviceById(session.getDeviceId()) : null;
        if (device != null && (device.isRoutedThroughTor() || device.isUseAnonymizationService()
                || device.isTorStrictMode())) {
            return false;
        }

        URI parsed;
        try {
            parsed = URI.create(url);
        } catch (IllegalArgumentException e) {
            return false;
        }
        int port = parsed.getPort();
        if (port == 3001 || port == 3002) {
            return false;
        }
        String host = parsed.getHost();
        if (host == null || host.isBlank()) {
            return false;
        }
        if (controlBarHostName != null && controlBarHostName.equalsIgnoreCase(host)) {
            return false;
        }
        if (isPrivateOrLocalIpLiteral(host)) {
            return false;
        }
        return true;
    }

    private static boolean needsFullRequestBody(Transaction transaction, FullHttpRequest req) {
        if (!transaction.isPreview()) {
            return false;
        }
        HttpMethod method = req.getMethod();
        if (!HttpMethod.POST.equals(method) && !HttpMethod.PUT.equals(method) && !HttpMethod.PATCH.equals(method)) {
            return false;
        }
        boolean hasBodyDeclared = HttpHeaders.getContentLength(req, -1L) > 0
                || HttpHeaders.isTransferEncodingChunked(req);
        return hasBodyDeclared && req.content().readableBytes() == 0;
    }

    private HttpRequest buildForwardRequest(String targetUrl, FullHttpRequest req, Session session) {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(forwarderUri)
                .timeout(REQUEST_TIMEOUT)
                .header(FORWARD_URL_HEADER, targetUrl);
        String deviceId = session != null ? session.getDeviceId() : null;
        if (deviceId != null && DEVICE_ID_TOKEN.matcher(deviceId.trim()).matches()) {
            builder.header(DEVICE_ID_HEADER, deviceId.trim());
        }

        for (Map.Entry<String, String> entry : req.headers()) {
            String key = entry.getKey();
            String lower = key.toLowerCase(Locale.ROOT);
            if (RESTRICTED_OR_HOP_REQ_HEADERS.contains(lower)) {
                continue;
            }
            if ("accept-encoding".equals(lower)) {
                String sanitized = stripUnsupportedAcceptEncodings(entry.getValue());
                if (!sanitized.isEmpty()) {
                    builder.header(key, sanitized);
                }
                continue;
            }
            builder.header(key, entry.getValue());
        }

        HttpRequest.BodyPublisher bodyPublisher;
        ByteBuf content = req.content();
        if (content != null && content.readableBytes() > 0) {
            byte[] reqBytes = new byte[content.readableBytes()];
            content.getBytes(content.readerIndex(), reqBytes);
            bodyPublisher = HttpRequest.BodyPublishers.ofByteArray(reqBytes);
        } else {
            bodyPublisher = HttpRequest.BodyPublishers.noBody();
        }
        builder.method(req.getMethod().name(), bodyPublisher);
        return builder.build();
    }

    static String stripUnsupportedAcceptEncodings(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(tok -> !tok.isEmpty())
                .filter(tok -> {
                    String base = tok.split(";")[0].trim().toLowerCase(Locale.ROOT);
                    return !"zstd".equals(base);
                })
                .collect(Collectors.joining(", "));
    }

    private enum FallbackReason {
        PROXY_ERROR,
        OVERSIZED_DECLARED,
        STREAMING_CONTENT
    }

    private static final class BodyResult {
        private final byte[] bytes;
        private final FallbackReason fallbackReason;

        private BodyResult(byte[] bytes, FallbackReason fallbackReason) {
            this.bytes = bytes;
            this.fallbackReason = fallbackReason;
        }

        static BodyResult of(byte[] bytes) {
            return new BodyResult(bytes, null);
        }

        static BodyResult fallback(FallbackReason reason) {
            return new BodyResult(null, reason);
        }

        boolean isFallback() {
            return fallbackReason != null;
        }

        FallbackReason fallbackReason() {
            return fallbackReason;
        }

        byte[] bytes() {
            return bytes;
        }
    }

    private static final class BoundedBodyHandler implements HttpResponse.BodyHandler<BodyResult> {
        private final int maxBytes;
        private final Duration timeout;
        private final ScheduledExecutorService scheduler;
        private final boolean headRequest;

        private BoundedBodyHandler(int maxBytes, Duration timeout, ScheduledExecutorService scheduler, boolean headRequest) {
            this.maxBytes = maxBytes;
            this.timeout = timeout;
            this.scheduler = scheduler;
            this.headRequest = headRequest;
        }

        @Override
        public HttpResponse.BodySubscriber<BodyResult> apply(HttpResponse.ResponseInfo responseInfo) {
            java.net.http.HttpHeaders headers = responseInfo.headers();
            if (headers.firstValue(PROXY_ERROR_HEADER).isPresent()) {
                return new ImmediateBodySubscriber(BodyResult.fallback(FallbackReason.PROXY_ERROR));
            }

            long declaredLen = headers.firstValueAsLong("content-length").orElse(-1L);
            if (declaredLen > maxBytes) {
                return new ImmediateBodySubscriber(BodyResult.fallback(FallbackReason.OVERSIZED_DECLARED));
            }

            if (headRequest) {
                return new ImmediateBodySubscriber(BodyResult.of(new byte[0]));
            }

            if (responseInfo.statusCode() == 101 || isStreamingContentType(headers.firstValue("content-type").orElse(null))) {
                return new ImmediateBodySubscriber(BodyResult.fallback(FallbackReason.STREAMING_CONTENT));
            }

            return new BoundedBodySubscriber(maxBytes, timeout, scheduler);
        }

        private static boolean isStreamingContentType(String contentType) {
            if (contentType == null) {
                return false;
            }
            int semicolon = contentType.indexOf(';');
            String baseType = (semicolon >= 0 ? contentType.substring(0, semicolon) : contentType)
                    .trim()
                    .toLowerCase(Locale.ROOT);
            return STREAMING_CONTENT_TYPES.contains(baseType);
        }
    }

    private static final class ImmediateBodySubscriber implements HttpResponse.BodySubscriber<BodyResult> {
        private final CompletableFuture<BodyResult> body = new CompletableFuture<>();
        private final BodyResult result;

        private ImmediateBodySubscriber(BodyResult result) {
            this.result = result;
        }

        @Override
        public CompletionStage<BodyResult> getBody() {
            return body;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            body.complete(result);
            subscription.cancel();
        }

        @Override
        public void onNext(List<ByteBuffer> item) {
        }

        @Override
        public void onError(Throwable throwable) {
            body.completeExceptionally(throwable);
        }

        @Override
        public void onComplete() {
            body.complete(result);
        }
    }

    private static final class BoundedBodySubscriber implements HttpResponse.BodySubscriber<BodyResult> {
        private final CompletableFuture<BodyResult> body = new CompletableFuture<>();
        private final ByteArrayOutputStream out;
        private final int maxBytes;
        private final Duration timeout;
        private final ScheduledExecutorService scheduler;
        private final AtomicBoolean finished = new AtomicBoolean(false);
        private volatile Flow.Subscription subscription;
        private volatile ScheduledFuture<?> timeoutTask;

        private BoundedBodySubscriber(int maxBytes, Duration timeout, ScheduledExecutorService scheduler) {
            this.maxBytes = maxBytes;
            this.timeout = timeout;
            this.scheduler = scheduler;
            this.out = new ByteArrayOutputStream(Math.min(maxBytes, 8192));
        }

        @Override
        public CompletionStage<BodyResult> getBody() {
            return body;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            if (finished.get()) {
                subscription.cancel();
                return;
            }
            if (timeout != null && !timeout.isZero() && !timeout.isNegative()) {
                timeoutTask = scheduler.schedule(this::onTimeout, timeout.toNanos(), TimeUnit.NANOSECONDS);
            }
            if (finished.get()) {
                subscription.cancel();
                return;
            }
            subscription.request(1);
        }

        @Override
        public void onNext(List<ByteBuffer> items) {
            if (finished.get()) {
                return;
            }
            long incomingBytes = 0;
            for (ByteBuffer buffer : items) {
                incomingBytes += buffer.remaining();
            }
            if (out.size() + incomingBytes > maxBytes) {
                fail(new IOException("response body exceeded maxBodyBytes=" + maxBytes));
                return;
            }
            for (ByteBuffer buffer : items) {
                int remaining = buffer.remaining();
                if (remaining == 0) {
                    continue;
                }
                byte[] chunk = new byte[remaining];
                buffer.get(chunk);
                out.write(chunk, 0, remaining);
            }
            if (!finished.get()) {
                Flow.Subscription current = subscription;
                if (current != null) {
                    current.request(1);
                }
            }
        }

        @Override
        public void onError(Throwable throwable) {
            if (finished.compareAndSet(false, true)) {
                cancelTimeout();
                body.completeExceptionally(throwable);
            }
        }

        @Override
        public void onComplete() {
            if (finished.compareAndSet(false, true)) {
                cancelTimeout();
                body.complete(BodyResult.of(out.toByteArray()));
            }
        }

        private void onTimeout() {
            fail(new HttpTimeoutException("timed out reading response body after " + timeout.toMillis() + " ms"));
        }

        private void fail(Throwable error) {
            if (finished.compareAndSet(false, true)) {
                cancelTimeout();
                Flow.Subscription current = subscription;
                if (current != null) {
                    current.cancel();
                }
                body.completeExceptionally(error);
            }
        }

        private void cancelTimeout() {
            ScheduledFuture<?> task = timeoutTask;
            if (task != null) {
                task.cancel(false);
            }
        }
    }

    private static FullHttpResponse toNettyResponse(
            HttpMethod reqMethod,
            HttpResponse<?> upstreamResp,
            byte[] bodyBytes
    ) {
        HttpResponseStatus status = HttpResponseStatus.valueOf(upstreamResp.statusCode());
        DefaultFullHttpResponse nettyResp = new DefaultFullHttpResponse(
                HttpVersion.HTTP_1_1,
                status,
                Unpooled.wrappedBuffer(bodyBytes)
        );
        for (Map.Entry<String, List<String>> entry : upstreamResp.headers().map().entrySet()) {
            String key = entry.getKey();
            if (key == null || key.startsWith(":")) {
                continue;
            }
            String lower = key.toLowerCase(Locale.ROOT);
            if (HOP_RESP_HEADERS.contains(lower)) {
                continue;
            }
            for (String val : entry.getValue()) {
                nettyResp.headers().add(key, val);
            }
        }
        if (HttpMethod.HEAD.equals(reqMethod)) {
            upstreamResp.headers().firstValue("content-length")
                    .ifPresent(cl -> nettyResp.headers().set(HttpHeaders.Names.CONTENT_LENGTH, cl));
        } else {
            nettyResp.headers().set(HttpHeaders.Names.CONTENT_LENGTH, bodyBytes.length);
        }
        return nettyResp;
    }

    private static boolean isPrivateOrLocalIpLiteral(String host) {
        String clean = host;
        if (clean.startsWith("[") && clean.endsWith("]")) {
            clean = clean.substring(1, clean.length() - 1);
        }
        boolean looksIp = isIpv4Literal(clean) || clean.indexOf(':') >= 0;
        if (!looksIp) {
            return false;
        }
        try {
            InetAddress addr = InetAddress.getByName(clean);
            if (addr.isAnyLocalAddress() || addr.isLoopbackAddress()
                    || addr.isLinkLocalAddress() || addr.isSiteLocalAddress()) {
                return true;
            }
            byte[] raw = addr.getAddress();
            // IPv6 ULA fc00::/7
            return raw.length == 16 && (raw[0] & 0xfe) == 0xfc;
        } catch (UnknownHostException e) {
            return false;
        }
    }

    private static boolean isIpv4Literal(String s) {
        if (s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c < '0' || c > '9') && c != '.') {
                return false;
            }
        }
        return true;
    }
}
