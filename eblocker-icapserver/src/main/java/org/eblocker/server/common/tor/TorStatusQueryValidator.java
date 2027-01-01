package org.eblocker.server.common.tor;

import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.common.diagnostics.DiagnosticRunService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ServiceException;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Strict query validation for {@code GET /api/adminconsole/doctor/tor/status}:
 * exactly one {@code deviceId} parameter; unknown/duplicate/malformed keys or
 * values are rejected with stable error keys and no raw parser text.
 */
public final class TorStatusQueryValidator {

    public static final String ERROR_INVALID_REQUEST = "adminconsole.doctor.tor.error.invalidRequest";
    public static final String ERROR_REQUEST_TOO_LARGE = "adminconsole.doctor.tor.error.requestTooLarge";
    public static final String ERROR_INVALID_DEVICE = DiagnosticRunService.ERROR_INVALID_DEVICE;
    public static final int MAX_QUERY_BYTES = 64 * 1024;
    public static final Set<String> ALLOWED_KEYS = Set.of("deviceId");

    private TorStatusQueryValidator() {
    }

    public static String validateDeviceId(Request request) {
        if (request == null) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        if (request.getBody() != null && request.getBody().readableBytes() > MAX_QUERY_BYTES) {
            throw new ServiceException(HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE, ERROR_REQUEST_TOO_LARGE);
        }
        String path = request.getPath();
        Map<String, String> query = new LinkedHashMap<>();
        if (path != null && path.indexOf('?') >= 0) {
            String rawQuery = path.substring(path.indexOf('?') + 1);
            int fragment = rawQuery.indexOf('#');
            if (fragment >= 0) {
                rawQuery = rawQuery.substring(0, fragment);
            }
            if (rawQuery.length() > MAX_QUERY_BYTES) {
                throw new ServiceException(HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE, ERROR_REQUEST_TOO_LARGE);
            }
            parseRawQuery(rawQuery, query);
        } else {
            Map<String, String> parsed = request.getQueryStringMap();
            if (parsed != null) {
                for (Map.Entry<String, String> entry : parsed.entrySet()) {
                    String key = entry.getKey();
                    if (key == null || !ALLOWED_KEYS.contains(key) || query.containsKey(key)) {
                        throw new BadRequestException(ERROR_INVALID_REQUEST);
                    }
                    validateValue(entry.getValue());
                    query.put(key, entry.getValue() == null ? "" : entry.getValue());
                }
            }
        }
        String deviceId = query.get("deviceId");
        if (deviceId == null || deviceId.trim().isEmpty()) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        String trimmed = deviceId.trim();
        if (trimmed.length() > 128 || !trimmed.matches("[A-Za-z0-9:._-]+")) {
            throw new BadRequestException(ERROR_INVALID_DEVICE);
        }
        return trimmed;
    }

    static Map<String, String> parseRawQuery(String rawQuery, Map<String, String> target) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return target;
        }
        for (String pair : rawQuery.split("&", -1)) {
            if (pair.isEmpty()) {
                continue;
            }
            int equals = pair.indexOf('=');
            String rawName = equals >= 0 ? pair.substring(0, equals) : pair;
            String rawValue = equals >= 0 ? pair.substring(equals + 1) : "";
            String name = decode(rawName);
            String value = decode(rawValue);
            if (name.isEmpty() || !ALLOWED_KEYS.contains(name)) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
            if (target.containsKey(name)) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
            validateValue(value);
            target.put(name, value);
        }
        return target;
    }

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(ERROR_INVALID_REQUEST, e);
        }
    }

    private static void validateValue(String value) {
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
