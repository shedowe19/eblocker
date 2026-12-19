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
import io.netty.buffer.ByteBufInputStream;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpUtil;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.QueryStringDecoder;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;

import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-house HTTP request abstraction used by controllers and preprocessors.
 * The backing message is represented as a Netty HTTP message because Netty remains
 * part of the application for the ICAP stack and several controllers return ByteBufs.
 */
public class Request {
    private static final AtomicLong NEXT_CORRELATION_ID = new AtomicLong(0);
    private static final int MAX_QUERY_PARAMS = 1024;

    private final FullHttpRequest httpRequest;
    private final HttpVersion httpVersion;
    private final InetSocketAddress remoteAddress;
    private final RouteResolver routeResolver;
    private final JsonHttpSerializer serializer;
    private final HttpMethod effectiveHttpMethod;
    private final String correlationId;
    private final Boolean secure;
    private final Map<String, String> queryStringMap = new HashMap<>();
    private Route resolvedRoute;
    private Map<String, Object> attachments;

    public Request(FullHttpRequest request, RouteResolver routeResolver) {
        this((InetSocketAddress) null, request, routeResolver, null);
    }

    public Request(FullHttpRequest request, RouteResolver routeResolver, JsonHttpSerializer serializer) {
        this((InetSocketAddress) null, request, routeResolver, serializer);
    }

    public Request(InetSocketAddress remoteAddress, FullHttpRequest request, RouteResolver routeResolver,
                   JsonHttpSerializer serializer) {
        this(remoteAddress, request, routeResolver, serializer, (Boolean) null);
    }

    public Request(InetSocketAddress remoteAddress, FullHttpRequest request, RouteResolver routeResolver,
                   JsonHttpSerializer serializer, boolean secure) {
        this(remoteAddress, request, routeResolver, serializer, Boolean.valueOf(secure));
    }

    private Request(InetSocketAddress remoteAddress, FullHttpRequest request, RouteResolver routeResolver,
                    JsonHttpSerializer serializer, Boolean secure) {
        this.httpRequest = request;
        this.httpVersion = request.protocolVersion();
        this.remoteAddress = remoteAddress;
        this.routeResolver = routeResolver;
        this.serializer = serializer != null ? serializer : JsonHttpSerializer.getDefault();
        this.correlationId = String.valueOf(NEXT_CORRELATION_ID.incrementAndGet());
        this.secure = secure;
        parseQueryString(request);
        this.effectiveHttpMethod = determineEffectiveHttpMethod(request);
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public HttpMethod getHttpMethod() {
        return httpRequest.method();
    }

    public HttpMethod getEffectiveHttpMethod() {
        return effectiveHttpMethod;
    }

    public boolean isMethodGet() {
        return HttpMethod.GET.equals(effectiveHttpMethod);
    }

    public boolean isMethodDelete() {
        return HttpMethod.DELETE.equals(effectiveHttpMethod);
    }

    public boolean isMethodPost() {
        return HttpMethod.POST.equals(effectiveHttpMethod);
    }

    public boolean isMethodPut() {
        return HttpMethod.PUT.equals(effectiveHttpMethod);
    }

    public ByteBuf getBody() {
        return httpRequest.content();
    }

    public String getMediaType() {
        return serializer.getMediaType();
    }

    public JsonHttpSerializer getSerializer() {
        return serializer;
    }

    public <T> T getBodyAs(Class<T> type) {
        return serializer.deserialize(getBody(), type);
    }

    public <T> T getBodyAs(Class<T> type, String message) {
        T instance = getBodyAs(type);
        if (instance == null) {
            throw new BadRequestException(message);
        }
        return instance;
    }

    public InputStream getBodyAsStream() {
        return new ByteBufInputStream(getBody());
    }

    public ByteBuffer getBodyAsByteBuffer() {
        return getBody().nioBuffer();
    }

    public byte[] getBodyAsBytes() {
        ByteBuf buf = getBody();
        if (buf.hasArray()) {
            return buf.array();
        }
        byte[] bytes = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), bytes);
        return bytes;
    }

    public Map<String, List<String>> getBodyFromUrlFormEncoded() {
        return getBodyFromUrlFormEncoded(true);
    }

    public Map<String, List<String>> getBodyFromUrlFormEncoded(boolean shouldDecode) {
        String body = getBody().toString(ContentType.CHARSET);
        if (shouldDecode) {
            QueryStringDecoder decoder = new QueryStringDecoder(body, ContentType.CHARSET, false);
            return decoder.parameters();
        }
        return parseRawParameters(body, false);
    }

    public void setBody(ByteBuf body) {
        httpRequest.content().setBytes(0, body);
    }

    public void clearHeaders() {
        httpRequest.headers().clear();
    }

    public String getHeader(String name) {
        return httpRequest.headers().get(name);
    }

    public List<String> getHeaders(String name) {
        return httpRequest.headers().getAll(name);
    }

    public String getHeader(String name, String message) {
        String value = getHeader(name);
        if (value == null) {
            throw new BadRequestException(message);
        }
        return value;
    }

    public Set<String> getHeaderNames() {
        return httpRequest.headers().names();
    }

    public void addHeader(String name, String value) {
        httpRequest.headers().add(name, value);
    }

    public void addAllHeaders(Collection<Map.Entry<String, String>> headers) {
        for (Map.Entry<String, String> entry : headers) {
            addHeader(entry.getKey(), entry.getValue());
        }
    }

    /**
     * Adds a path parameter as a request header, overriding any header with the same name.
     */
    public void addRouteParameter(String name, String encodedValue) {
        String value;
        try {
            value = URLDecoder.decode(encodedValue, ContentType.ENCODING);
        } catch (Exception e) {
            value = encodedValue;
        }
        try {
            httpRequest.headers().remove(name);
            httpRequest.headers().add(name, value);
        } catch (IllegalArgumentException e) {
            // values with characters not permitted in HTTP headers are ignored
        }
    }

    public Route getResolvedRoute() {
        return resolvedRoute;
    }

    public void setResolvedRoute(Route route) {
        this.resolvedRoute = route;
    }

    public String getPath() {
        return httpRequest.uri();
    }

    public String getBaseUrl() {
        String host = getXForwardedHost();
        String scheme = getScheme();
        if (host == null) {
            ForwardedValues forwarded = ForwardedValues.parse(getForwarded());
            host = forwarded.host;
            if (forwarded.proto != null) {
                scheme = forwarded.proto;
            }
        }
        if (host == null) {
            host = getHost();
        }
        return String.format("%s://%s", scheme, host);
    }

    public String getForwarded() {
        return httpRequest.headers().get("forwarded");
    }

    public String getUrl() {
        return getBaseUrl() + getPath();
    }

    public String getNamedUrl(String resourceName) {
        return getNamedUrl(getEffectiveHttpMethod(), resourceName);
    }

    public String getNamedUrl(HttpMethod method, String resourceName) {
        if (routeResolver == null) {
            return null;
        }
        Route route = routeResolver.getNamedRoute(resourceName, method);
        return route != null ? route.getFullPattern() : null;
    }

    public String getNamedPath(HttpMethod method, String resourceName) {
        if (routeResolver == null) {
            return null;
        }
        Route route = routeResolver.getNamedRoute(resourceName, method);
        return route != null ? route.getPattern() : null;
    }

    public Map<String, String> getQueryStringMap() {
        return queryStringMap;
    }

    public boolean isKeepAlive() {
        return HttpUtil.isKeepAlive(httpRequest);
    }

    public boolean isChunked() {
        return HttpUtil.isTransferEncodingChunked(httpRequest);
    }

    public String getFormat() {
        return getHeader("format");
    }

    public String getHost() {
        return httpRequest.headers().get(HttpHeaderNames.HOST);
    }

    public String getXForwardedHost() {
        return httpRequest.headers().get("X-Forwarded-Host");
    }

    public String getProtocol() {
        return httpRequest.protocolVersion().protocolName().toLowerCase(java.util.Locale.ROOT);
    }

    public String getScheme() {
        String host = getHost();
        if (host == null || host.startsWith("localhost") || host.startsWith("127.0.0.1")) {
            return "http";
        }
        return "https";
    }

    /**
     * Whether this request was received over a secure transport. When the transport
     * information is not available (e.g. unit tests), fall back to the host heuristic.
     */
    public boolean isSecure() {
        return secure != null ? secure : "https".equals(getScheme());
    }

    public boolean isFormatEqual(String format) {
        return isHeaderEqual("format", format);
    }

    public boolean isHeaderEqual(String name, String value) {
        String header = getHeader(name);
        if (header == null || header.trim().isEmpty() || value == null || value.trim().isEmpty()) {
            return false;
        }
        return header.trim().equalsIgnoreCase(value.trim());
    }

    public boolean isFlagged(String flag) {
        return resolvedRoute != null && resolvedRoute.isFlagged(flag);
    }

    public Object getParameter(String name) {
        return resolvedRoute != null ? resolvedRoute.getParameter(name) : null;
    }

    public Object getAttachment(String name) {
        return attachments != null ? attachments.get(name) : null;
    }

    public boolean hasAttachment(String name) {
        return getAttachment(name) != null;
    }

    public void putAttachment(String name, Object attachment) {
        if (attachments == null) {
            attachments = new HashMap<>();
        }
        attachments.put(name, attachment);
    }

    public HttpVersion getHttpVersion() {
        return httpVersion;
    }

    public boolean isHttpVersion1_0() {
        return httpVersion.majorVersion() == 1 && httpVersion.minorVersion() == 0;
    }

    public InetSocketAddress getRemoteAddress() {
        return remoteAddress;
    }

    private void parseQueryString(FullHttpRequest request) {
        String uri = request.uri();
        if (uri == null || !uri.contains("?")) {
            return;
        }
        Map<String, List<String>> parameters = parseRawParameters(uri, true);
        if (parameters.isEmpty()) {
            return;
        }
        for (Map.Entry<String, List<String>> entry : parameters.entrySet()) {
            String key = decode(entry.getKey());
            List<String> rawValues = entry.getValue();
            if (rawValues.isEmpty()) {
                continue;
            }
            queryStringMap.put(key, decode(rawValues.get(0)));
            List<String> decodedValues = new ArrayList<>(rawValues.size());
            for (String value : rawValues) {
                decodedValues.add(decode(value));
            }
            try {
                request.headers().remove(key);
                for (String value : decodedValues) {
                    request.headers().add(key, value);
                }
            } catch (IllegalArgumentException e) {
                // some characters are valid in query strings but invalid in HTTP headers
            }
        }
    }

    private static Map<String, List<String>> parseRawParameters(String uri, boolean hasPath) {
        String input = uri;
        if (hasPath) {
            int queryIndex = uri.indexOf('?');
            if (queryIndex < 0) {
                return new LinkedHashMap<>();
            }
            input = uri.substring(queryIndex + 1);
        }
        return parseQuery(input);
    }

    private static Map<String, List<String>> parseQuery(String input) {
        Map<String, List<String>> parameters = new LinkedHashMap<>();
        if (input == null || input.isEmpty()) {
            return parameters;
        }
        String normalized = input.replace(';', '&');
        int count = 0;
        int start = 0;
        while (start <= normalized.length() && count < MAX_QUERY_PARAMS) {
            int amp = normalized.indexOf('&', start);
            int end = amp < 0 ? normalized.length() : amp;
            if (end > start) {
                String pair = normalized.substring(start, end);
                int equals = pair.indexOf('=');
                String name = equals >= 0 ? pair.substring(0, equals) : pair;
                String value = equals >= 0 ? pair.substring(equals + 1) : "";
                if (!name.isEmpty() || equals >= 0) {
                    parameters.computeIfAbsent(name, key -> new ArrayList<>()).add(value);
                    count++;
                }
            }
            if (amp < 0) {
                break;
            }
            start = amp + 1;
        }
        return parameters;
    }

    private static String decode(String encoded) {
        try {
            return URLDecoder.decode(encoded, ContentType.ENCODING);
        } catch (Exception e) {
            return encoded;
        }
    }

    private static HttpMethod determineEffectiveHttpMethod(FullHttpRequest request) {
        HttpMethod method = request.method();
        if (!HttpMethod.POST.equals(method)) {
            return method;
        }
        String methodString = request.headers().get("_method");
        if ("PUT".equalsIgnoreCase(methodString) || "DELETE".equalsIgnoreCase(methodString)) {
            return HttpMethod.valueOf(methodString.toUpperCase(java.util.Locale.ROOT));
        }
        return method;
    }

    private static final class ForwardedValues {
        private String host;
        private String proto;

        private static ForwardedValues parse(String header) {
            ForwardedValues values = new ForwardedValues();
            if (header == null) {
                return values;
            }
            String[] tokens = header.split("[;,]");
            for (String token : tokens) {
                String trimmed = token.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                int equals = trimmed.indexOf('=');
                if (equals <= 0) {
                    continue;
                }
                String key = trimmed.substring(0, equals).trim().toLowerCase(java.util.Locale.ROOT);
                String value = trimmed.substring(equals + 1).trim();
                if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                    value = value.substring(1, value.length() - 1);
                }
                if ("host".equals(key)) {
                    values.host = value;
                } else if ("proto".equals(key)) {
                    values.proto = value;
                }
            }
            return values;
        }
    }
}
