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

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpVersion;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

public class RequestTest {

    @Test
    public void queryParametersAreMergedIntoHeadersAndWinOverHeaders() {
        FullHttpRequest httpRequest = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET,
                "/api/resource?name=query%20value&id=queryId&multi=a&multi=b");
        httpRequest.headers().add("name", "headerValue");
        httpRequest.headers().add("X-Custom", "custom");

        Request request = new Request(httpRequest, null);

        assertEquals("query value", request.getHeader("name"));
        assertEquals("queryId", request.getHeader("id"));
        assertEquals(List.of("a", "b"), request.getHeaders("multi"));
        assertEquals("custom", request.getHeader("x-custom"));
        assertEquals("query value", request.getQueryStringMap().get("name"));
        assertEquals("queryId", request.getQueryStringMap().get("id"));
        assertEquals("query value", request.getHeader("Name"));
    }

    @Test
    public void invalidHeaderCharactersInQueryDoNotFailRequest() {
        FullHttpRequest httpRequest = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET,
                "/api/resource?bad%0Avalue=x&normal=ok");
        Request request = new Request(httpRequest, null);
        assertEquals("ok", request.getHeader("normal"));
        assertEquals("x", request.getQueryStringMap().get("bad\nvalue"));
    }

    @Test
    public void routeParametersAreDecodedAndOverrideHeaders() {
        FullHttpRequest httpRequest = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET,
                "/api/devices/device%201?deviceId=query");
        httpRequest.headers().add("deviceId", "header");
        Request request = new Request(httpRequest, null);

        request.addRouteParameter("deviceId", "device%201");
        assertEquals("device 1", request.getHeader("deviceId"));
    }

    @Test
    public void bodyCanBeReadAsJsonAndStream() throws Exception {
        String json = "{\"name\":\"test\",\"value\":42}";
        FullHttpRequest httpRequest = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.POST,
                "/api/body", Unpooled.copiedBuffer(json, StandardCharsets.UTF_8));
        Request request = new Request(httpRequest, null, JsonHttpSerializer.standard());

        assertEquals(json, request.getBody().toString(StandardCharsets.UTF_8));
        Body body = request.getBodyAs(Body.class);
        assertEquals("test", body.name);
        assertEquals(42, body.value);

        httpRequest = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.POST,
                "/api/body", Unpooled.copiedBuffer(json, StandardCharsets.UTF_8));
        request = new Request(httpRequest, null, JsonHttpSerializer.standard());
        byte[] streamed = request.getBodyAsStream().readAllBytes();
        assertEquals(json, new String(streamed, StandardCharsets.UTF_8));
    }

    @Test
    public void getBodyAsWithMessageThrowsBadRequestOnEmptyBody() {
        FullHttpRequest httpRequest = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.POST, "/api/body");
        Request request = new Request(httpRequest, null, JsonHttpSerializer.standard());
        try {
            request.getBodyAs(Body.class, "missing body");
            fail("expected BadRequestException");
        } catch (BadRequestException e) {
            assertEquals("missing body", e.getMessage());
        }
    }

    @Test
    public void urlFormEncodedBody() {
        FullHttpRequest httpRequest = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.POST,
                "/api/form", Unpooled.copiedBuffer("a=hello+world&b=1&b=2", StandardCharsets.UTF_8));
        Request request = new Request(httpRequest, null);
        Map<String, List<String>> decoded = request.getBodyFromUrlFormEncoded();
        assertEquals(List.of("hello world"), decoded.get("a"));
        assertEquals(List.of("1", "2"), decoded.get("b"));

        Map<String, List<String>> raw = request.getBodyFromUrlFormEncoded(false);
        assertEquals(List.of("hello+world"), raw.get("a"));
    }

    @Test
    public void methodTunnelingUsesQueryParameter() {
        FullHttpRequest httpRequest = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.POST,
                "/api/resource?_method=DELETE");
        Request request = new Request(httpRequest, null);
        assertEquals(HttpMethod.POST, request.getHttpMethod());
        assertEquals(HttpMethod.DELETE, request.getEffectiveHttpMethod());
        assertTrue(request.isMethodDelete());
        assertFalse(request.isMethodPost());
    }

    @Test
    public void baseUrlAndSchemeHandling() {
        FullHttpRequest httpRequest = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/api?x=1");
        httpRequest.headers().add(HttpHeaderNames.HOST, "eblocker.box");
        Request request = new Request(httpRequest, null);
        assertEquals("eblocker.box", request.getHost());
        assertEquals("https", request.getScheme());
        assertTrue(request.isSecure());
        assertEquals("https://eblocker.box", request.getBaseUrl());
        assertEquals("https://eblocker.box/api?x=1", request.getUrl());

        Request plainHttpWithPublicHost = new Request((java.net.InetSocketAddress) null, httpRequest, null,
                JsonHttpSerializer.standard(), false);
        assertFalse(plainHttpWithPublicHost.isSecure());

        FullHttpRequest localRequest = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/api");
        localRequest.headers().add(HttpHeaderNames.HOST, "localhost:3000");
        localRequest.headers().add("X-Forwarded-Host", "forwarded.example");
        localRequest.headers().add("Forwarded", "for=1.2.3.4;proto=http;host=ignored.example");
        Request local = new Request(localRequest, null);
        assertEquals("http", local.getScheme());
        assertFalse(local.isSecure());
        assertEquals("http://forwarded.example", local.getBaseUrl());
        Request httpsLocalhost = new Request((java.net.InetSocketAddress) null, localRequest, null,
                JsonHttpSerializer.standard(), true);
        assertTrue(httpsLocalhost.isSecure());

        FullHttpRequest forwardedRequest = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/api");
        forwardedRequest.headers().add(HttpHeaderNames.HOST, "eblocker.box");
        forwardedRequest.headers().add("Forwarded", "for=1.2.3.4;proto=http;host=proxy.example");
        Request forwarded = new Request(forwardedRequest, null);
        assertEquals("http://proxy.example", forwarded.getBaseUrl());
    }

    @Test
    public void missingHeaderThrowsWithMessage() {
        FullHttpRequest httpRequest = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/api");
        Request request = new Request(httpRequest, null);
        try {
            request.getHeader("X-Missing", "missing header");
            fail("expected BadRequestException");
        } catch (BadRequestException e) {
            assertEquals("missing header", e.getMessage());
        }
    }

    @Test
    public void attachmentsAndHeaderHelpers() {
        FullHttpRequest httpRequest = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/api?format=json");
        Request request = new Request(httpRequest, null);
        assertTrue(request.isFormatEqual("JSON"));
        assertNull(request.getAttachment("foo"));
        assertFalse(request.hasAttachment("foo"));
        request.putAttachment("foo", "bar");
        assertTrue(request.hasAttachment("foo"));
        assertEquals("bar", request.getAttachment("foo"));
        request.addHeader("a", "1");
        request.addHeader("a", "2");
        Map<String, String> extra = new HashMap<>();
        extra.put("b", "3");
        request.addAllHeaders(extra.entrySet());
        assertEquals("3", request.getHeader("b"));
    }

    public static class Body {
        public String name;
        public int value;
    }
}
