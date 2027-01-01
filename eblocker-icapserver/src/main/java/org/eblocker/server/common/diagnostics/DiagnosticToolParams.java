package org.eblocker.server.common.diagnostics;

import org.eblocker.server.common.developer.DeveloperDnsQueryService;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.http.service.diagnostics.DiagnosticsProfile;
import org.eblocker.server.http.web.exception.BadRequestException;

import java.util.Map;
import java.util.Set;

/**
 * Validates tool-specific request params for the #98 Doctor tools.
 * Context params (preset/from/to/compare/unit/markerAt/markerLabel) and
 * durationSeconds are validated by {@link DiagnosticRunService} before this
 * validator runs. Invalid tool params map to 400 invalidParams.
 */
public final class DiagnosticToolParams {

    public static final String HOST = "host";
    public static final String NAME = "name";
    public static final String TYPE = "type";
    public static final String PROFILE = "profile";
    public static final String SIZE_LIMIT = "sizeLimit";
    public static final String MODE = "mode";
    public static final String CONFIRM = "confirm";

    public static final String TOR_PROBE_MODE_PATH = "path";
    public static final String TOR_PROBE_MODE_STRICT_ABORT = "strict-abort";

    public static final Set<String> TOOL_PARAM_KEYS = Set.of(HOST, NAME, TYPE, PROFILE, SIZE_LIMIT, MODE, CONFIRM);
    public static final Set<String> DNS_TYPES = Set.of("A", "AAAA", "CNAME", "MX", "TXT", "NS");
    public static final int MAX_SIZE_LIMIT_MB = 1024;

    private DiagnosticToolParams() {
    }

    public static void validate(String toolId, Map<String, Object> params) {
        if (params == null || params.isEmpty()) {
            Set<String> allowed = allowedToolKeys(toolId);
            if (allowed.contains(HOST) || allowed.contains(NAME)) {
                throw invalid();
            }
            return;
        }
        Set<String> allowed = allowedToolKeys(toolId);
        for (String key : TOOL_PARAM_KEYS) {
            if (!params.containsKey(key)) {
                continue;
            }
            if (!allowed.contains(key)) {
                throw invalid();
            }
            Object value = params.get(key);
            switch (key) {
                case HOST:
                    if (!(value instanceof String) || !DeveloperPrivilegedService.isValidDiagHost((String) value)) {
                        throw invalid();
                    }
                    break;
                case NAME:
                    if (!(value instanceof String)) {
                        throw invalid();
                    }
                    try {
                        DeveloperDnsQueryService.validateName((String) value);
                    } catch (IllegalArgumentException e) {
                        throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_PARAMS, e);
                    }
                    break;
                case TYPE:
                    if (!(value instanceof String) || !DNS_TYPES.contains(normalizeDnsType((String) value))) {
                        throw invalid();
                    }
                    break;
                case PROFILE:
                    if (!(value instanceof String) || DiagnosticsProfile.parseOrNull((String) value) == null) {
                        throw invalid();
                    }
                    break;
                case SIZE_LIMIT:
                    int size = parseSizeLimit(value, -1);
                    if (size < 1 || size > MAX_SIZE_LIMIT_MB) {
                        throw invalid();
                    }
                    break;
                case MODE:
                    if (!(value instanceof String)) {
                        throw invalid();
                    }
                    String normalizedMode = ((String) value).trim().toLowerCase(java.util.Locale.ROOT);
                    if (!TOR_PROBE_MODE_PATH.equals(normalizedMode)
                            && !TOR_PROBE_MODE_STRICT_ABORT.equals(normalizedMode)) {
                        throw invalid();
                    }
                    break;
                case CONFIRM:
                    if (!(value instanceof Boolean)) {
                        throw invalid();
                    }
                    break;
                default:
                    throw invalid();
            }
        }
        if (allowed.contains(HOST) && !params.containsKey(HOST)) {
            throw invalid();
        }
        if (allowed.contains(NAME) && !params.containsKey(NAME)) {
            throw invalid();
        }
        if (DiagnosticToolRegistry.TOR_PROBE.equals(toolId)) {
            Object modeValue = params.get(MODE);
            String mode = modeValue instanceof String
                    ? ((String) modeValue).trim().toLowerCase(java.util.Locale.ROOT)
                    : TOR_PROBE_MODE_PATH;
            Object confirm = params.get(CONFIRM);
            if (TOR_PROBE_MODE_STRICT_ABORT.equals(mode)) {
                if (!Boolean.TRUE.equals(confirm)) {
                    throw invalid();
                }
            } else if (Boolean.TRUE.equals(confirm)) {
                throw invalid();
            }
        }
    }

    private static Set<String> allowedToolKeys(String toolId) {
        if (DiagnosticToolRegistry.PING.equals(toolId) || DiagnosticToolRegistry.TRACEROUTE.equals(toolId)) {
            return Set.of(HOST);
        }
        if (DiagnosticToolRegistry.DNS_QUERY.equals(toolId)) {
            return Set.of(NAME, TYPE);
        }
        if (DiagnosticToolRegistry.DIAGNOSTICS_REPORT.equals(toolId)) {
            return Set.of(PROFILE);
        }
        if (DiagnosticToolRegistry.MANUAL_RECORDING.equals(toolId)) {
            return Set.of(SIZE_LIMIT);
        }
        if (DiagnosticToolRegistry.TOR_PROBE.equals(toolId)) {
            return Set.of(MODE, CONFIRM);
        }
        return Set.of();
    }

    public static String normalizeDnsType(String type) {
        if (type == null) {
            return "A";
        }
        String trimmed = type.trim();
        return trimmed.isEmpty() ? "A" : trimmed.toUpperCase(java.util.Locale.ROOT);
    }

    public static int parseSizeLimit(Object value, int defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        long parsed;
        try {
            if (value instanceof Number) {
                if (value instanceof Double || value instanceof Float) {
                    throw new NumberFormatException("not integral");
                }
                parsed = ((Number) value).longValue();
            } else {
                String text = String.valueOf(value).trim();
                if (!text.matches("[0-9]{1,9}")) {
                    throw new NumberFormatException("invalid");
                }
                parsed = Long.parseLong(text);
            }
        } catch (NumberFormatException e) {
            throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_PARAMS, e);
        }
        if (parsed < Integer.MIN_VALUE || parsed > Integer.MAX_VALUE) {
            throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_PARAMS);
        }
        return (int) parsed;
    }

    private static BadRequestException invalid() {
        return new BadRequestException(DiagnosticRunService.ERROR_INVALID_PARAMS);
    }
}
