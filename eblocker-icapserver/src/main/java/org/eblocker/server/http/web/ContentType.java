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

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

public final class ContentType {
    public static final String ENCODING = "UTF-8";
    public static final Charset CHARSET = StandardCharsets.UTF_8;
    public static final String CHARSET_PARAMETER = "; charset=" + ENCODING;

    public static final String CSS = "text/css" + CHARSET_PARAMETER;
    public static final String HAL_JSON = "application/hal+json" + CHARSET_PARAMETER;
    public static final String HAL_XML = "application/hal+xml" + CHARSET_PARAMETER;
    public static final String HTML = "text/html" + CHARSET_PARAMETER;
    public static final String JAVASCRIPT = "application/javascript" + CHARSET_PARAMETER;
    public static final String JSON = "application/json" + CHARSET_PARAMETER;
    public static final String TEXT_PLAIN = "text/plain" + CHARSET_PARAMETER;
    public static final String TEXT_JAVASCRIPT = "text/javascript" + CHARSET_PARAMETER;
    public static final String XML = "application/xml" + CHARSET_PARAMETER;
    public static final String SIREN = "application/vnd.siren+json" + CHARSET_PARAMETER;

    private ContentType() {
    }
}
