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

import io.netty.handler.codec.http.HttpResponseStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ResponseTest {

    @Test
    public void headersAreCaseInsensitiveAndDeduplicated() {
        Response response = new Response();
        response.addHeader("Content-Type", "text/plain");
        assertTrue(response.hasHeader("content-type"));
        assertEquals("text/plain", response.getHeader("Content-Type"));
        assertEquals("text/plain", response.getContentType());

        response.setContentType("application/json; charset=UTF-8");
        assertEquals("application/json; charset=UTF-8", response.getHeader("CONTENT-TYPE"));
        assertEquals(List.of("application/json; charset=UTF-8"), response.getHeaders("content-type"));
        assertEquals(1, response.getHeaderNames().size());
    }

    @Test
    public void multipleHeaderValuesArePreserved() {
        Response response = new Response();
        response.addHeader("Set-Cookie", "a=1");
        response.addHeader("set-cookie", "b=2");
        assertEquals(List.of("a=1", "b=2"), response.getHeaders("Set-Cookie"));
        assertEquals(1, response.getHeaderEntries().size());
        assertEquals("a=1", response.getHeader("SET-COOKIE"));
    }

    @Test
    public void statusAndBodyDefaults() {
        Response response = new Response();
        assertEquals(HttpResponseStatus.OK, response.getResponseStatus());
        assertNull(response.getBody());
        assertFalse(response.hasBody());
        assertTrue(response.isSerialized());
        response.setResponseCode(201);
        assertEquals(HttpResponseStatus.CREATED, response.getResponseStatus());
        response.setResponseNoContent();
        assertEquals(HttpResponseStatus.NO_CONTENT, response.getResponseStatus());
        response.noSerialization();
        assertFalse(response.isSerialized());
        response.useSerialization();
        assertTrue(response.isSerialized());
        response.addLocationHeader("/next");
        assertEquals("/next", response.getHeader("Location"));
        response.setBody("body");
        assertTrue(response.hasBody());
        assertEquals("body", response.getBody());
        response.clearHeaders();
        assertFalse(response.hasHeaders());
    }
}
