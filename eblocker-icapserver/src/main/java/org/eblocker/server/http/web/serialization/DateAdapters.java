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
package org.eblocker.server.http.web.serialization;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;

/**
 * Date formatting compatible with the date adapters previously used by the JSON processor.
 */
final class DateAdapters {
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    private static final String TIMESTAMP_OUTPUT_FORMAT = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'";
    private static final String[] TIMESTAMP_INPUT_FORMATS = {
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssZ",
            "yyyy-MM-dd'T'HHmmss'Z'",
            "yyyy-MM-dd'T'HHmmssZ",
            "yyyy-MM-dd'T'HH:mm'Z'",
            "yyyy-MM-dd'T'HH:mmZ",
            "yyyy-MM-dd'T'HHmm'Z'",
            "yyyy-MM-dd'T'HHmmZ"
    };

    private DateAdapters() {
    }

    static String formatTimestamp(Date date) {
        SimpleDateFormat format = new SimpleDateFormat(TIMESTAMP_OUTPUT_FORMAT);
        format.setTimeZone(UTC);
        return format.format(date);
    }

    static Date parseIso8601Timestamp(String value) throws ParseException {
        String normalized = normalizeTimezone(value);
        ParseException last = null;
        for (String pattern : TIMESTAMP_INPUT_FORMATS) {
            SimpleDateFormat format = new SimpleDateFormat(pattern);
            format.setTimeZone(UTC);
            try {
                return format.parse(normalized);
            } catch (ParseException e) {
                last = e;
            }
        }
        throw last != null ? last : new ParseException("Unparseable date: " + value, 0);
    }

    private static String normalizeTimezone(String value) {
        if (value == null) {
            return null;
        }
        if (value.matches(".*T.*([-+]\\d\\d):(\\d\\d)$")) {
            return value.replaceAll("([-+]\\d\\d):(\\d\\d)$", "$1$2");
        }
        if (value.matches(".*T.*[-+]\\d\\d$")) {
            return value + "00";
        }
        return value;
    }
}
