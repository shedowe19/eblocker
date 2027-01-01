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
package org.eblocker.server.http.web;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.http.service.DeveloperConsoleService;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.NotAcceptableException;
import org.eblocker.server.http.web.exception.ServiceException;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;
import org.eclipse.jetty.http.HttpField;
import org.eclipse.jetty.http.HttpFields;
import org.eclipse.jetty.io.Content;
import org.eclipse.jetty.server.Handler;
import org.eclipse.jetty.server.HttpConfiguration;
import org.eclipse.jetty.server.HttpConnectionFactory;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.server.SslConnectionFactory;
import org.eclipse.jetty.util.Callback;
import org.eclipse.jetty.util.Fields;
import org.eclipse.jetty.util.component.LifeCycle;
import org.eclipse.jetty.util.ssl.SslContextFactory;
import org.eclipse.jetty.util.thread.QueuedThreadPool;
import org.eclipse.jetty.websocket.api.Session;
import org.eclipse.jetty.websocket.api.StatusCode;
import org.eclipse.jetty.websocket.server.ServerWebSocketContainer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.SSLContext;
import java.lang.reflect.Constructor;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Small HTTP API server built on embedded Jetty. It provides the routing, pipeline,
 * serialization and error mapping semantics required by the eBlocker HTTP API and
 * supports adding, replacing and removing the HTTPS connector at runtime.
 */
public class WebServer {
    private static final Logger log = LoggerFactory.getLogger(WebServer.class);

    private static final List<String> SUPPORTED_MEDIA_TYPES = List.of(
            ContentType.JSON, ContentType.JAVASCRIPT, ContentType.TEXT_JAVASCRIPT);
    private static final String[] SUPPORTED_TYPE_PARTS = buildSupportedTypeParts();

    private final JsonHttpSerializer serializer;
    private final List<RouteBuilder> routeBuilders = new ArrayList<>();
    private final List<Preprocessor> preprocessors = new ArrayList<>();
    private final List<Postprocessor> postprocessors = new ArrayList<>();
    private final List<Postprocessor> finallyProcessors = new ArrayList<>();
    private final Map<Class<? extends Throwable>, Class<? extends ServiceException>> exceptionMap = new HashMap<>();

    private boolean useSystemOut;
    private int executorThreadCount = 2 * Runtime.getRuntime().availableProcessors();
    private int maxContentSize = 1024 * 1024;
    private boolean compression = true;
    private String baseUrl;
    private SSLContext sslContext;
    private DeveloperConsoleService developerConsoleService;

    private Server jettyServer;
    private ServerWebSocketContainer webSocketContainer;
    private RouteResolver routeResolver;
    private boolean shutdown;

    public WebServer() {
        this(JsonHttpSerializer.standard());
    }

    public WebServer(JsonHttpSerializer serializer) {
        this.serializer = serializer != null ? serializer : JsonHttpSerializer.standard();
    }

    public WebServer setUseSystemOut(boolean useSystemOut) {
        this.useSystemOut = useSystemOut;
        return this;
    }

    public WebServer addPreprocessor(Preprocessor processor) {
        if (!preprocessors.contains(processor)) {
            preprocessors.add(processor);
        }
        return this;
    }

    public WebServer addPostprocessor(Postprocessor processor) {
        if (!postprocessors.contains(processor)) {
            postprocessors.add(processor);
        }
        return this;
    }

    public WebServer addFinallyProcessor(Postprocessor processor) {
        if (!finallyProcessors.contains(processor)) {
            finallyProcessors.add(processor);
        }
        return this;
    }

    public WebServer setExecutorThreadCount(int count) {
        this.executorThreadCount = count;
        return this;
    }

    public WebServer setMaxContentSize(int maxContentSize) {
        this.maxContentSize = maxContentSize;
        return this;
    }

    public WebServer noCompression() {
        this.compression = false;
        return this;
    }

    public WebServer setCompression(boolean compression) {
        this.compression = compression;
        return this;
    }

    public WebServer setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
        return this;
    }

    public WebServer setSSLContext(SSLContext sslContext) {
        this.sslContext = sslContext;
        return this;
    }

    public WebServer setDeveloperConsoleService(DeveloperConsoleService developerConsoleService) {
        this.developerConsoleService = developerConsoleService;
        return this;
    }

    public <T extends Throwable, U extends ServiceException> WebServer mapException(
            Class<T> from, Class<U> to) {
        exceptionMap.put(from, to);
        return this;
    }

    public RouteBuilder uri(String uriPattern, Object controller) {
        RouteBuilder builder = new RouteBuilder(uriPattern, controller, false);
        routeBuilders.add(builder);
        return builder;
    }

    public RouteBuilder regex(String regexPattern, Object controller) {
        RouteBuilder builder = new RouteBuilder(regexPattern, controller, true);
        routeBuilders.add(builder);
        return builder;
    }

    /**
     * Binds a connector on the given port. If an SSL context has been set, the
     * connector serves HTTPS, otherwise plain HTTP.
     */
    public synchronized BoundConnector bind(int port) throws Exception {
        return bindConnector(port, sslContext);
    }

    public synchronized BoundConnector bindHttp(int port) throws Exception {
        return bindConnector(port, null);
    }

    public synchronized BoundConnector bindHttps(int port, SSLContext context) throws Exception {
        if (context == null) {
            throw new IllegalArgumentException("SSL context must not be null");
        }
        return bindConnector(port, context);
    }

    private synchronized BoundConnector bindConnector(int port, SSLContext context) throws Exception {
        if (shutdown) {
            throw new IllegalStateException("Server has been shut down");
        }
        ensureServerCreated();
        ServerConnector connector;
        SslContextFactory.Server sslContextFactory = null;
        if (context != null) {
            sslContextFactory = createSslContextFactory(context);
            connector = createHttpsConnector(port, sslContextFactory);
        } else {
            connector = createHttpConnector(port);
        }
        jettyServer.addConnector(connector);
        if (!jettyServer.isStarted()) {
            jettyServer.start();
        } else if (!connector.isStarted()) {
            connector.start();
        }
        if (useSystemOut) {
            System.out.println("Web server listening on port " + port);
        }
        return new BoundConnector(this, connector, sslContextFactory);
    }

    public synchronized LifeCycle getServerLifeCycle() {
        return jettyServer;
    }

    public synchronized LifeCycle getThreadPoolLifeCycle() {
        return jettyServer != null && jettyServer.getThreadPool() instanceof LifeCycle
                ? (LifeCycle) jettyServer.getThreadPool()
                : null;
    }

    public synchronized void shutdown() {
        shutdown = true;
        Server server = jettyServer;
        jettyServer = null;
        webSocketContainer = null;
        routeResolver = null;
        if (developerConsoleService != null) {
            developerConsoleService.terminateAllSessions();
        }
        if (server != null) {
            try {
                server.stop();
            } catch (Exception e) {
                log.warn("Error while stopping HTTP server", e);
            }
            try {
                server.destroy();
            } catch (Exception e) {
                log.debug("Error while destroying HTTP server", e);
            }
        }
    }

    private void ensureServerCreated() throws Exception {
        if (jettyServer != null) {
            return;
        }
        routeResolver = new RouteResolver(buildRouteMapping());

        int maxThreads = Math.max(16, executorThreadCount > 0 ? executorThreadCount : 16);
        int minThreads = Math.min(8, maxThreads);
        QueuedThreadPool threadPool = new QueuedThreadPool(maxThreads, minThreads);
        threadPool.setName("eblocker-http");
        Server server = new Server(threadPool);
        if (developerConsoleService != null) {
            webSocketContainer = ServerWebSocketContainer.ensure(server);
        }
        server.setHandler(new JettyRequestHandler());
        jettyServer = server;
    }

    /**
     * Builds the configured route mapping without binding any connector. Useful for route inspection/tests.
     */
    public RouteMapping buildRouteMapping() {
        RouteMapping mapping = new RouteMapping();
        for (RouteBuilder builder : routeBuilders) {
            for (Route route : builder.build(baseUrl)) {
                mapping.addRoute(route);
            }
        }
        return mapping;
    }

    private ServerConnector createHttpConnector(int port) {
        HttpConfiguration httpConfig = createHttpConfiguration();
        HttpConnectionFactory http = new HttpConnectionFactory(httpConfig);
        ServerConnector connector = new ServerConnector(jettyServer, http);
        connector.setPort(port);
        return connector;
    }

    private SslContextFactory.Server createSslContextFactory(SSLContext context) {
        SslContextFactory.Server sslContextFactory = new SslContextFactory.Server();
        sslContextFactory.setSslContext(context);
        sslContextFactory.setNeedClientAuth(false);
        sslContextFactory.setWantClientAuth(false);
        return sslContextFactory;
    }

    private ServerConnector createHttpsConnector(int port, SslContextFactory.Server sslContextFactory) {
        HttpConfiguration httpConfig = createHttpConfiguration();
        HttpConnectionFactory http = new HttpConnectionFactory(httpConfig);
        SslConnectionFactory tls = new SslConnectionFactory(sslContextFactory, http.getProtocol());
        ServerConnector connector = new ServerConnector(jettyServer, tls, http);
        connector.setPort(port);
        return connector;
    }

    private HttpConfiguration createHttpConfiguration() {
        HttpConfiguration configuration = new HttpConfiguration();
        configuration.setSendServerVersion(false);
        configuration.setSendXPoweredBy(false);
        return configuration;
    }

    private synchronized void stopConnector(ServerConnector connector) {
        try {
            if (connector.isStarted()) {
                connector.stop();
            }
            if (jettyServer != null) {
                jettyServer.removeConnector(connector);
            }
        } catch (Exception e) {
            log.warn("Error while stopping connector on port {}", connector.getPort(), e);
        }
    }

    public static final class BoundConnector {
        private final WebServer owner;
        private final ServerConnector connector;
        private final SslContextFactory.Server sslContextFactory;
        private volatile boolean closed;

        private BoundConnector(WebServer owner, ServerConnector connector,
                               SslContextFactory.Server sslContextFactory) {
            this.owner = owner;
            this.connector = connector;
            this.sslContextFactory = sslContextFactory;
        }

        public void close() {
            if (!closed) {
                closed = true;
                owner.stopConnector(connector);
            }
        }

        /**
         * Replaces the TLS context for new connections without stopping the
         * connector, so already established connections (e.g. a long-running
         * backup import request) can finish and deliver their response.
         */
        public void updateSslContext(SSLContext context) throws Exception {
            if (context == null) {
                throw new IllegalArgumentException("SSL context must not be null");
            }
            if (closed) {
                throw new IllegalStateException("Connector is closed");
            }
            if (sslContextFactory == null) {
                throw new IllegalStateException("Connector is not HTTPS");
            }
            sslContextFactory.reload(factory -> factory.setSslContext(context));
        }

        public int getLocalPort() {
            return connector.getLocalPort();
        }

        public boolean isOpen() {
            return !closed && connector.isOpen();
        }

        public boolean addLifeCycleListener(LifeCycle.Listener listener) {
            return connector.addEventListener(listener);
        }
    }

    private final class JettyRequestHandler extends Handler.Abstract {
        @Override
        public boolean handle(org.eclipse.jetty.server.Request jettyRequest,
                              org.eclipse.jetty.server.Response jettyResponse,
                              Callback callback) {
            try {
                if (handleDeveloperConsole(jettyRequest, jettyResponse, callback)) {
                    return true;
                }
                handleRequest(jettyRequest, jettyResponse, callback);
            } catch (Throwable t) {
                log.error("Unhandled error while processing HTTP request", t);
                if (!jettyResponse.isCommitted()) {
                    try {
                        jettyResponse.reset();
                        jettyResponse.setStatus(HttpResponseStatus.INTERNAL_SERVER_ERROR.code());
                        jettyResponse.getHeaders().put("Content-Length", "0");
                        addDefaultSecurityHeaders(jettyResponse.getHeaders(), jettyRequest.isSecure());
                        jettyResponse.write(true, ByteBuffer.allocate(0), callback);
                    } catch (Throwable writeError) {
                        callback.failed(writeError);
                    }
                } else {
                    callback.failed(t);
                }
            }
            return true;
        }
    }

    private void handleRequest(org.eclipse.jetty.server.Request jettyRequest,
                               org.eclipse.jetty.server.Response jettyResponse,
                               Callback callback) throws Exception {
        long declaredLength = contentLength(jettyRequest);
        if (declaredLength > maxContentSize) {
            writeTooLarge(jettyRequest, jettyResponse, callback);
            return;
        }

        byte[] body = new byte[0];
        try {
            ByteBuffer buffer = Content.Source.asByteBuffer(jettyRequest);
            if (buffer != null && buffer.hasRemaining()) {
                body = new byte[buffer.remaining()];
                buffer.get(body);
            }
        } catch (Exception e) {
            writeSimpleResponse(jettyRequest, jettyResponse, callback, HttpResponseStatus.BAD_REQUEST, e.getMessage());
            return;
        }
        if (body.length > maxContentSize) {
            writeTooLarge(jettyRequest, jettyResponse, callback);
            return;
        }

        FullHttpRequest fullRequest = createFullHttpRequest(jettyRequest, body);
        SocketAddress remote = jettyRequest.getConnectionMetaData().getRemoteSocketAddress();
        InetSocketAddress remoteAddress = remote instanceof InetSocketAddress ? (InetSocketAddress) remote : null;
        Request request = new Request(remoteAddress, fullRequest, routeResolver, serializer, jettyRequest.isSecure());
        Response response = new Response();

        processRequest(request, response);
        writeResponse(jettyRequest, jettyResponse, request, response, callback);
    }

    private boolean handleDeveloperConsole(org.eclipse.jetty.server.Request jettyRequest,
                                           org.eclipse.jetty.server.Response jettyResponse,
                                           Callback callback) {
        if (developerConsoleService == null || webSocketContainer == null) {
            return false;
        }
        String path = jettyRequest.getHttpURI().getCanonicalPath();
        if (!DeveloperConsoleService.CONSOLE_PATH.equals(path)) {
            return false;
        }
        if (!"GET".equalsIgnoreCase(jettyRequest.getMethod())) {
            writeSimpleResponse(jettyRequest, jettyResponse, callback,
                    HttpResponseStatus.METHOD_NOT_ALLOWED, null);
            return true;
        }
        if (!jettyRequest.isSecure()) {
            writeSimpleResponse(jettyRequest, jettyResponse, callback,
                    HttpResponseStatus.FORBIDDEN, "HTTPS required");
            return true;
        }
        if (!developerConsoleService.isActive()) {
            writeSimpleResponse(jettyRequest, jettyResponse, callback,
                    HttpResponseStatus.FORBIDDEN, "adminconsole.developer.error.inactive");
            return true;
        }
        String ticket = queryParameter(jettyRequest, "ticket");
        if (ticket == null || ticket.isEmpty()) {
            writeSimpleResponse(jettyRequest, jettyResponse, callback,
                    HttpResponseStatus.UNAUTHORIZED, "Unauthorized");
            return true;
        }
        String upgrade = jettyRequest.getHeaders().get("Upgrade");
        if (upgrade == null || !"websocket".equalsIgnoreCase(upgrade.trim())) {
            jettyResponse.getHeaders().put("Upgrade", "websocket");
            writeSimpleResponse(jettyRequest, jettyResponse, callback,
                    HttpResponseStatus.UPGRADE_REQUIRED, "WebSocket upgrade required");
            return true;
        }
        if (!developerConsoleService.consumeTicket(ticket)) {
            writeSimpleResponse(jettyRequest, jettyResponse, callback,
                    HttpResponseStatus.UNAUTHORIZED, "Unauthorized");
            return true;
        }
        boolean upgraded;
        try {
            upgraded = webSocketContainer.upgrade(
                    (upgradeRequest, upgradeResponse, upgradeCallback) -> new DeveloperConsoleEndpoint(),
                    jettyRequest, jettyResponse, callback);
        } catch (RuntimeException e) {
            log.debug("Developer console WebSocket upgrade failed: {}", e.getClass().getSimpleName());
            upgraded = false;
        }
        if (!upgraded && !jettyResponse.isCommitted()) {
            writeSimpleResponse(jettyRequest, jettyResponse, callback,
                    HttpResponseStatus.BAD_REQUEST, "WebSocket upgrade failed");
        }
        return true;
    }

    private static String queryParameter(org.eclipse.jetty.server.Request request, String name) {
        Fields parameters = org.eclipse.jetty.server.Request.extractQueryParameters(request);
        return parameters == null ? null : parameters.getValue(name);
    }

    public final class DeveloperConsoleEndpoint extends Session.Listener.AbstractAutoDemanding {
        private final AtomicReference<DeveloperConsoleService.ConsoleSession> consoleSession =
                new AtomicReference<>();
        private volatile Session webSocketSession;

        @Override
        public void onWebSocketOpen(Session session) {
            super.onWebSocketOpen(session);
            webSocketSession = session;
            session.setIdleTimeout(DeveloperConsoleService.SESSION_IDLE_TIMEOUT);
            session.setMaxBinaryMessageSize(64 * 1024);
            session.setMaxTextMessageSize(64 * 1024);
            session.addIdleTimeoutListener(timeout -> true);
            DeveloperConsoleService.ConsoleClient client = new DeveloperConsoleService.ConsoleClient() {
                @Override
                public void sendBinary(byte[] data, DeveloperConsoleService.SendCallback callback) {
                    Session current = webSocketSession;
                    if (current == null || !current.isOpen()) {
                        callback.fail(new IllegalStateException("WebSocket closed"));
                        return;
                    }
                    try {
                        current.sendBinary(ByteBuffer.wrap(data),
                                org.eclipse.jetty.websocket.api.Callback.from(callback::succeed,
                                        error -> callback.fail(error)));
                    } catch (RuntimeException e) {
                        callback.fail(e);
                    }
                }

                @Override
                public void close() {
                    Session current = webSocketSession;
                    if (current != null && current.isOpen()) {
                        current.close(StatusCode.NORMAL, null, noOpWebSocketCallback());
                    }
                }
            };
            try {
                consoleSession.set(developerConsoleService.openSession(client));
            } catch (RuntimeException e) {
                log.warn("Could not open developer console session: {}", e.getClass().getSimpleName());
                if (session.isOpen()) {
                    session.close(StatusCode.SERVER_ERROR, "console unavailable",
                            noOpWebSocketCallback());
                }
            }
        }

        @Override
        public void onWebSocketBinary(ByteBuffer payload,
                                      org.eclipse.jetty.websocket.api.Callback callback) {
            try {
                byte[] data = new byte[payload.remaining()];
                payload.get(data);
                DeveloperConsoleService.ConsoleSession session = consoleSession.get();
                if (session != null) {
                    session.write(data);
                }
                callback.succeed();
            } catch (RuntimeException e) {
                callback.fail(e);
                closeConsoleSession();
            }
        }

        @Override
        public void onWebSocketText(String message) {
            Session current = webSocketSession;
            if (current != null && current.isOpen()) {
                current.close(StatusCode.BAD_DATA, "binary frames only", noOpWebSocketCallback());
            }
        }

        @Override
        public void onWebSocketClose(int statusCode, String reason,
                                     org.eclipse.jetty.websocket.api.Callback callback) {
            try {
                closeConsoleSession();
            } catch (RuntimeException e) {
                log.debug("Error while closing developer console session: {}", e.getClass().getSimpleName());
            } finally {
                callback.succeed();
            }
        }

        @Override
        public void onWebSocketError(Throwable cause) {
            try {
                closeConsoleSession();
            } catch (RuntimeException e) {
                log.debug("Error while closing developer console session: {}", e.getClass().getSimpleName());
            }
        }

        private void closeConsoleSession() {
            DeveloperConsoleService.ConsoleSession session = consoleSession.getAndSet(null);
            if (session != null) {
                session.close();
            }
        }
    }

    private static org.eclipse.jetty.websocket.api.Callback noOpWebSocketCallback() {
        return org.eclipse.jetty.websocket.api.Callback.from(() -> { }, error -> { });
    }

    private long contentLength(org.eclipse.jetty.server.Request request) {
        String value = request.getHeaders().get("Content-Length");
        if (value == null) {
            return -1;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private FullHttpRequest createFullHttpRequest(org.eclipse.jetty.server.Request jettyRequest, byte[] body) {
        String target = jettyRequest.getHttpURI().getPathQuery();
        if (target == null || target.isEmpty()) {
            target = "/";
        }
        HttpMethod method = HttpMethod.valueOf(jettyRequest.getMethod());
        org.eclipse.jetty.http.HttpVersion jettyVersion = jettyRequest.getConnectionMetaData().getHttpVersion();
        HttpVersion nettyVersion = jettyVersion == org.eclipse.jetty.http.HttpVersion.HTTP_1_0
                ? HttpVersion.HTTP_1_0 : HttpVersion.HTTP_1_1;
        FullHttpRequest fullRequest = new DefaultFullHttpRequest(nettyVersion, method, target,
                Unpooled.wrappedBuffer(body));
        for (HttpField field : jettyRequest.getHeaders()) {
            try {
                fullRequest.headers().add(field.getName(), field.getValue());
            } catch (IllegalArgumentException ignored) {
                // skip header values that cannot be represented in the Netty headers model
            }
        }
        return fullRequest;
    }

    private void processRequest(Request request, Response response) {
        try {
            processPipeline(request, response);
        } catch (Throwable t) {
            handleException(request, response, t);
        }
    }

    private void processPipeline(Request request, Response response) throws Throwable {
        Action action = routeResolver.resolve(request);
        setAction(request, response, action);
        negotiateResponseMediaType(request, response);
        invokePreprocessors(request);
        Object result = action.invoke(request, response);
        if (result != null) {
            response.setBody(result);
        }
        invokePostprocessors(request, response);
        serializeResponse(response, false);
        invokeFinallyProcessors(request, response);
    }

    private void setAction(Request request, Response response, Action action) {
        for (Map.Entry<String, String> parameter : action.getParameters()) {
            request.addRouteParameter(parameter.getKey(), parameter.getValue());
        }
        request.setResolvedRoute(action.getRoute());
        response.setIsSerialized(action.shouldSerializeResponse());
    }

    private void handleException(Request request, Response response, Throwable cause) {
        Throwable rootCause = mapServiceException(cause);
        if (rootCause instanceof ServiceException) {
            ServiceException serviceException = (ServiceException) rootCause;
            response.setResponseStatus(serviceException.getHttpStatus());
            serviceException.augmentResponse(response);
        } else {
            rootCause = findRootCause(cause);
            response.setResponseStatus(HttpResponseStatus.INTERNAL_SERVER_ERROR);
        }
        response.setException(rootCause);
        try {
            serializeResponse(response, true);
        } catch (Throwable serializationError) {
            log.error("Failed to serialize error response", serializationError);
            response.setBody(null);
            response.setContentType(ContentType.TEXT_PLAIN);
        }
        invokeFinallyProcessors(request, response);
    }

    private Throwable mapServiceException(Throwable cause) {
        if (cause instanceof ServiceException) {
            return cause;
        }
        Throwable from = cause;
        if (RuntimeException.class.equals(cause.getClass()) && cause.getCause() != null) {
            from = cause.getCause();
        }
        Class<? extends ServiceException> mapped = exceptionMap.get(from.getClass());
        if (mapped != null) {
            try {
                Constructor<?> constructor = mapped.getConstructor(String.class, Throwable.class);
                return (ServiceException) constructor.newInstance(from.getMessage(), cause);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        return null;
    }

    private Throwable findRootCause(Throwable throwable) {
        Throwable cause = throwable;
        Throwable rootCause = null;
        while (cause != null) {
            rootCause = cause;
            cause = cause.getCause();
        }
        return rootCause;
    }

    private void invokePreprocessors(Request request) {
        for (Preprocessor preprocessor : preprocessors) {
            preprocessor.process(request);
        }
        request.getBody().resetReaderIndex();
    }

    private void invokePostprocessors(Request request, Response response) {
        for (Postprocessor postprocessor : postprocessors) {
            postprocessor.process(request, response);
        }
    }

    private void invokeFinallyProcessors(Request request, Response response) {
        for (Postprocessor finallyProcessor : finallyProcessors) {
            try {
                finallyProcessor.process(request, response);
            } catch (Throwable t) {
                t.printStackTrace(System.err);
            }
        }
    }

    private void negotiateResponseMediaType(Request request, Response response) {
        String format = request.getFormat();
        if (format != null) {
            if ("json".equals(format)) {
                response.setNegotiatedMediaType(serializer.getMediaType());
                return;
            }
            throw new BadRequestException("Requested representation format not supported: " + format
                    + ". Supported formats: json");
        }
        String accept = request.getHeader("Accept");
        if (accept == null || accept.trim().isEmpty()) {
            response.setNegotiatedMediaType(serializer.getMediaType());
            return;
        }
        String bestMatch = negotiateAccept(accept);
        if (bestMatch == null) {
            throw new NotAcceptableException("Supported Media Types: " + String.join(", ", SUPPORTED_MEDIA_TYPES));
        }
        response.setNegotiatedMediaType(bestMatch);
    }

    private String negotiateAccept(String accept) {
        String[] requested = accept.split(",");
        int bestScore = -1;
        String bestMediaType = null;
        for (int i = 0; i < SUPPORTED_MEDIA_TYPES.size(); i++) {
            String supported = SUPPORTED_MEDIA_TYPES.get(i);
            String type = SUPPORTED_TYPE_PARTS[i * 2];
            String subtype = SUPPORTED_TYPE_PARTS[i * 2 + 1];
            int supportedScore = -1;
            for (String segment : requested) {
                String mediaRange = segment.trim();
                int semicolon = mediaRange.indexOf(';');
                if (semicolon >= 0) {
                    mediaRange = mediaRange.substring(0, semicolon).trim();
                }
                int slash = mediaRange.indexOf('/');
                if (slash <= 0 || slash == mediaRange.length() - 1) {
                    continue;
                }
                String requestedType = mediaRange.substring(0, slash).trim();
                String requestedSubtype = mediaRange.substring(slash + 1).trim();
                int score;
                if (type.equalsIgnoreCase(requestedType) && subtype.equalsIgnoreCase(requestedSubtype)) {
                    score = 150;
                } else if (type.equalsIgnoreCase(requestedType) && "*".equals(requestedSubtype)) {
                    score = 100;
                } else if ("*".equals(requestedType) && subtype.equalsIgnoreCase(requestedSubtype)) {
                    score = 50;
                } else if ("*".equals(requestedType) && "*".equals(requestedSubtype)) {
                    score = 0;
                } else {
                    score = -1;
                }
                if (score > supportedScore) {
                    supportedScore = score;
                }
            }
            if (supportedScore > bestScore) {
                bestScore = supportedScore;
                bestMediaType = supported;
            }
        }
        return bestScore >= 0 ? bestMediaType : null;
    }

    private static String[] buildSupportedTypeParts() {
        String[] parts = new String[SUPPORTED_MEDIA_TYPES.size() * 2];
        for (int i = 0; i < SUPPORTED_MEDIA_TYPES.size(); i++) {
            String mediaType = SUPPORTED_MEDIA_TYPES.get(i);
            int semicolon = mediaType.indexOf(';');
            if (semicolon >= 0) {
                mediaType = mediaType.substring(0, semicolon).trim();
            }
            int slash = mediaType.indexOf('/');
            parts[i * 2] = mediaType.substring(0, slash);
            parts[i * 2 + 1] = mediaType.substring(slash + 1);
        }
        return parts;
    }

    private void serializeResponse(Response response, boolean force) {
        if (!isContentAllowed(response.getResponseStatus())) {
            return;
        }
        if (force && !response.hasNegotiatedMediaType()) {
            response.setNegotiatedMediaType(serializer.getMediaType());
        }
        if (response.isSerialized()) {
            Object wrapped = response.hasException() ? response.getException().getMessage() : response.getBody();
            if (!response.hasHeader("Content-Type")) {
                String mediaType = response.getMediaType();
                response.setContentType(mediaType != null ? mediaType : serializer.getMediaType());
            }
            if (wrapped != null) {
                byte[] bytes = serializer.serialize(wrapped);
                response.setBody(Unpooled.wrappedBuffer(bytes));
            }
        }
        if (!response.hasHeader("Content-Type")) {
            response.setContentType(ContentType.TEXT_PLAIN);
        }
    }

    private boolean isContentAllowed(HttpResponseStatus status) {
        int code = status.code();
        return code != HttpResponseStatus.NO_CONTENT.code()
                && code != HttpResponseStatus.NOT_MODIFIED.code()
                && !(code >= 100 && code <= 199);
    }

    private void writeTooLarge(org.eclipse.jetty.server.Request jettyRequest,
                               org.eclipse.jetty.server.Response jettyResponse, Callback callback) {
        jettyResponse.setStatus(HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE.code());
        jettyResponse.getHeaders().put("Connection", "close");
        jettyResponse.getHeaders().put("Content-Length", "0");
        addDefaultSecurityHeaders(jettyResponse.getHeaders(), jettyRequest.isSecure());
        jettyResponse.write(true, ByteBuffer.allocate(0), callback);
    }

    private void writeSimpleResponse(org.eclipse.jetty.server.Request jettyRequest,
                                     org.eclipse.jetty.server.Response jettyResponse, Callback callback,
                                     HttpResponseStatus status, String message) {
        byte[] body = message == null ? new byte[0] : message.getBytes(ContentType.CHARSET);
        jettyResponse.setStatus(status.code());
        jettyResponse.getHeaders().put("Content-Type", ContentType.TEXT_PLAIN);
        jettyResponse.getHeaders().put("Content-Length", String.valueOf(body.length));
        addDefaultSecurityHeaders(jettyResponse.getHeaders(), jettyRequest.isSecure());
        jettyResponse.write(true, ByteBuffer.wrap(body), callback);
    }

    private static void addDefaultSecurityHeaders(HttpFields.Mutable headers, boolean secure) {
        putIfAbsent(headers, SecurityHeaders.X_CONTENT_TYPE_OPTIONS, SecurityHeaders.NOSNIFF);
        putIfAbsent(headers, SecurityHeaders.REFERRER_POLICY, SecurityHeaders.SAME_ORIGIN);
        putIfAbsent(headers, SecurityHeaders.PERMISSIONS_POLICY, SecurityHeaders.PERMISSIONS_POLICY_VALUE);
        if (secure) {
            putIfAbsent(headers, SecurityHeaders.STRICT_TRANSPORT_SECURITY, SecurityHeaders.HSTS_VALUE);
        }
    }

    private static void putIfAbsent(HttpFields.Mutable headers, String name, String value) {
        if (headers.get(name) == null) {
            headers.put(name, value);
        }
    }

    private void writeResponse(org.eclipse.jetty.server.Request jettyRequest,
                               org.eclipse.jetty.server.Response jettyResponse,
                               Request request, Response response, Callback callback) {
        HttpResponseStatus status = response.getResponseStatus();
        int statusCode = request.getHeader("_ignore_http_status") == null ? status.code() : HttpResponseStatus.OK.code();
        jettyResponse.setStatus(statusCode);

        SecurityHeaders.addBaseSecurityHeaders(request, response);
        for (Map.Entry<String, List<String>> header : response.getHeaderEntries()) {
            for (String value : header.getValue()) {
                jettyResponse.getHeaders().add(header.getKey(), value);
            }
        }
        addDefaultSecurityHeaders(jettyResponse.getHeaders(), jettyRequest.isSecure());

        boolean contentAllowed = isContentAllowed(status);
        boolean head = HttpMethod.HEAD.equals(request.getHttpMethod());
        byte[] body = null;
        if (contentAllowed && response.getBody() != null) {
            Object responseBody = response.getBody();
            if (responseBody instanceof ByteBuf) {
                ByteBuf buffer = (ByteBuf) responseBody;
                body = new byte[buffer.readableBytes()];
                buffer.getBytes(buffer.readerIndex(), body);
            } else {
                body = responseBody.toString().getBytes(ContentType.CHARSET);
            }
        }

        if (contentAllowed) {
            int length = body != null ? body.length : 0;
            jettyResponse.getHeaders().put("Content-Length", String.valueOf(length));
        }

        if (body != null && !head && contentAllowed) {
            jettyResponse.write(true, ByteBuffer.wrap(body), callback);
        } else {
            jettyResponse.write(true, ByteBuffer.allocate(0), callback);
        }
    }
}
