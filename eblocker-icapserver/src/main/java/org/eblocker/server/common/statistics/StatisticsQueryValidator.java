package org.eblocker.server.common.statistics;

import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ServiceException;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Strictly validates the flat analysis-context query of the statistics hub.
 * Unknown parameters, duplicated parameters, malformed percent escapes and
 * control characters are rejected with stable error keys; oversized queries
 * and bodies are rejected with HTTP 413.
 */
public final class StatisticsQueryValidator {

    public static final String ERROR_INVALID_REQUEST = "adminconsole.statistics.error.invalidRequest";
    public static final String ERROR_REQUEST_TOO_LARGE = "adminconsole.statistics.error.requestTooLarge";
    public static final int MAX_QUERY_BYTES = 64 * 1024;
    public static final Set<String> ALLOWED_KEYS = Set.of("preset", "from", "to", "compare", "unit", "deviceId");
    public static final Set<String> DECISION_QUERY_KEYS = Set.of(
            "preset", "from", "to", "deviceId", "view", "target", "layer", "decision", "cursor", "limit");
    public static final Set<String> DEVICE_DECISION_QUERY_KEYS = Set.of(
            "preset", "from", "to", "view", "target", "layer", "decision", "cursor", "limit");

    private StatisticsQueryValidator() {
    }

    public static Map<String, String> validate(Request request) {
        return validate(request, ALLOWED_KEYS);
    }

    public static Map<String, String> validate(Request request, Set<String> allowedKeys) {
        if (allowedKeys == null || allowedKeys.isEmpty()) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        if (request == null) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        if (request.getBody() != null && request.getBody().readableBytes() > MAX_QUERY_BYTES) {
            throw new ServiceException(HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE, ERROR_REQUEST_TOO_LARGE);
        }
        String path = request.getPath();
        if (path != null && path.indexOf('?') >= 0) {
            String rawQuery = path.substring(path.indexOf('?') + 1);
            if (rawQuery.length() > MAX_QUERY_BYTES) {
                throw new ServiceException(HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE, ERROR_REQUEST_TOO_LARGE);
            }
            return parseRawQuery(rawQuery, allowedKeys);
        }
        // Controller unit tests may mock the parsed query map without a raw URI.
        Map<String, String> parsed = request.getQueryStringMap();
        if (parsed == null || parsed.isEmpty()) {
            return new LinkedHashMap<>();
        }
        LinkedHashMap<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : parsed.entrySet()) {
            String key = entry.getKey();
            if (key == null || !allowedKeys.contains(key)) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
            String value = entry.getValue();
            validateValue(key, value);
            result.put(key, value == null ? "" : value);
        }
        return result;
    }

    static Map<String, String> parseRawQuery(String rawQuery) {
        return parseRawQuery(rawQuery, ALLOWED_KEYS);
    }

    static Map<String, String> parseRawQuery(String rawQuery, Set<String> allowedKeys) {
        LinkedHashMap<String, String> result = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return result;
        }
        String[] pairs = rawQuery.split("&", -1);
        for (String pair : pairs) {
            if (pair.isEmpty()) {
                continue;
            }
            int equals = pair.indexOf('=');
            String rawName = equals >= 0 ? pair.substring(0, equals) : pair;
            String rawValue = equals >= 0 ? pair.substring(equals + 1) : "";
            String name = decode(rawName);
            String value = decode(rawValue);
            if (name.isEmpty() || !allowedKeys.contains(name)) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
            if (result.containsKey(name)) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
            validateValue(name, value);
            result.put(name, value);
        }
        return result;
    }

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(ERROR_INVALID_REQUEST, e);
        }
    }

    private static void validateValue(String key, String value) {
        if (value == null) {
            return;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
        }
    }
}
