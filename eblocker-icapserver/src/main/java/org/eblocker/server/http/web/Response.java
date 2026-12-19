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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class Response {
    private static final class HeaderEntry {
        private final String name;
        private final List<String> values = new ArrayList<>();

        private HeaderEntry(String name) {
            this.name = name;
        }
    }

    private HttpResponseStatus responseStatus = HttpResponseStatus.OK;
    private Object body;
    private final Map<String, HeaderEntry> headers = new LinkedHashMap<>();
    private boolean serialized = true;
    private Throwable exception;
    private String mediaType;
    private boolean serializationSettingsSet;

    public Response() {
    }

    public Object getBody() {
        return body;
    }

    public boolean hasBody() {
        return body != null;
    }

    public void setBody(Object body) {
        this.body = body;
    }

    public void clearHeaders() {
        headers.clear();
    }

    public String getHeader(String name) {
        if (name == null) {
            return null;
        }
        HeaderEntry entry = headers.get(name.toLowerCase(java.util.Locale.ROOT));
        if (entry != null && !entry.values.isEmpty()) {
            return entry.values.get(0);
        }
        return null;
    }

    public List<String> getHeaders(String name) {
        if (name == null) {
            return null;
        }
        HeaderEntry entry = headers.get(name.toLowerCase(java.util.Locale.ROOT));
        return entry == null ? null : Collections.unmodifiableList(entry.values);
    }

    public boolean hasHeader(String name) {
        return getHeader(name) != null;
    }

    public boolean hasHeaders() {
        return !headers.isEmpty();
    }

    public Set<String> getHeaderNames() {
        Set<String> names = new java.util.LinkedHashSet<>();
        for (HeaderEntry entry : headers.values()) {
            names.add(entry.name);
        }
        return Collections.unmodifiableSet(names);
    }

    public List<Map.Entry<String, List<String>>> getHeaderEntries() {
        List<Map.Entry<String, List<String>>> entries = new ArrayList<>();
        for (HeaderEntry entry : headers.values()) {
            entries.add(new java.util.AbstractMap.SimpleImmutableEntry<>(entry.name,
                    Collections.unmodifiableList(new ArrayList<>(entry.values))));
        }
        return entries;
    }

    public void addHeader(String name, String value) {
        if (name == null) {
            return;
        }
        HeaderEntry entry = headers.computeIfAbsent(name.toLowerCase(java.util.Locale.ROOT),
                key -> new HeaderEntry(name));
        entry.values.add(value);
    }

    public void setHeader(String name, String value) {
        if (name == null) {
            return;
        }
        String key = name.toLowerCase(java.util.Locale.ROOT);
        HeaderEntry entry = headers.get(key);
        if (entry == null) {
            entry = new HeaderEntry(name);
            headers.put(key, entry);
        }
        entry.values.clear();
        entry.values.add(value);
    }

    public void addLocationHeader(String url) {
        addHeader("Location", url);
    }

    public void setResponseCode(int value) {
        setResponseStatus(HttpResponseStatus.valueOf(value));
    }

    public void setResponseStatus(HttpResponseStatus status) {
        this.responseStatus = status;
    }

    public void setResponseCreated() {
        setResponseStatus(HttpResponseStatus.CREATED);
    }

    public void setResponseNoContent() {
        setResponseStatus(HttpResponseStatus.NO_CONTENT);
    }

    public HttpResponseStatus getResponseStatus() {
        return responseStatus;
    }

    public String getContentType() {
        return getHeader("Content-Type");
    }

    public void setContentType(String contentType) {
        setHeader("Content-Type", contentType);
    }

    public boolean isSerialized() {
        return serialized;
    }

    public void setIsSerialized(boolean value) {
        this.serialized = value;
    }

    public void noSerialization() {
        setSerialized(false);
    }

    public void useSerialization() {
        setSerialized(true);
    }

    private void setSerialized(boolean value) {
        this.serialized = value;
    }

    public Throwable getException() {
        return exception;
    }

    public boolean hasException() {
        return exception != null;
    }

    public void setException(Throwable exception) {
        this.exception = exception;
    }

    void setNegotiatedMediaType(String mediaType) {
        this.mediaType = mediaType;
        this.serializationSettingsSet = true;
    }

    boolean hasNegotiatedMediaType() {
        return serializationSettingsSet;
    }

    public String getMediaType() {
        return mediaType;
    }
}
