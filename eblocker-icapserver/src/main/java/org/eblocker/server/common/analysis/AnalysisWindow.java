package org.eblocker.server.common.analysis;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.SettingsService;
import org.eblocker.server.http.web.exception.BadRequestException;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Resolves a requested analysis context into an effective, clamped window
 * shared by diagnostics and statistics endpoints.
 */
@Singleton
public class AnalysisWindow {

    public static final String ERROR_INVALID_CONTEXT = "adminconsole.diagnostics.error.invalidContext";
    public static final String ERROR_INVALID_DEVICE = "adminconsole.diagnostics.error.invalidDevice";
    public static final String ERROR_RANGE_UNAVAILABLE = "adminconsole.diagnostics.error.rangeUnavailable";

    public static final String DEFAULT_PRESET = "1h";
    public static final String DEFAULT_COMPARE = "previous";
    public static final String DEFAULT_UNIT = "auto";
    public static final long MAX_BUCKETS = 240L;

    public static final Set<String> PRESETS = Set.of("15m", "1h", "6h", "24h", "7d");
    public static final Set<String> COMPARE_MODES = Set.of("none", "previous", "sameTimeYesterday", "sameTimeLastWeek");
    public static final Set<String> UNITS = Set.of("auto", "minute", "hour", "day");

    private static final Path UPTIME_FILE = Paths.get("/proc/uptime");

    private final Clock clock;
    private final Supplier<ZoneId> timeZoneSupplier;
    private final Function<Instant, Instant> captureStartResolver;
    private final Supplier<Instant> bootTimeSupplier;
    private final Predicate<String> deviceExists;

    @Inject
    public AnalysisWindow(Clock clock,
                          SettingsService settingsService,
                          DeviceService deviceService,
                          @Named("analysis.retention.seconds") long retentionSeconds) {
        this(clock,
                settingsService::getTimeZone,
                now -> now.minusSeconds(Math.max(1L, retentionSeconds)),
                () -> readBootTime(clock),
                deviceId -> deviceService.getDeviceById(deviceId) != null);
    }

    public AnalysisWindow(Clock clock,
                          Supplier<ZoneId> timeZoneSupplier,
                          Function<Instant, Instant> captureStartResolver,
                          Supplier<Instant> bootTimeSupplier,
                          Predicate<String> deviceExists) {
        this.clock = clock;
        this.timeZoneSupplier = timeZoneSupplier;
        this.captureStartResolver = captureStartResolver;
        this.bootTimeSupplier = bootTimeSupplier;
        this.deviceExists = deviceExists;
    }

    public AnalysisContext resolve(Map<String, String> query) {
        return resolve(AnalysisContextRequest.fromQuery(query));
    }

    public AnalysisContext resolve(AnalysisContextRequest request) {
        AnalysisContextRequest input = request != null ? request : new AnalysisContextRequest();
        Instant now = clock.instant();
        ZoneId zone = timeZoneSupplier.get();
        Instant captureStart = captureStartResolver.apply(now);
        if (captureStart == null || captureStart.isAfter(now)) {
            captureStart = now;
        }
        Instant bootTime = bootTimeSupplier.get();
        if (bootTime == null || bootTime.isAfter(now)) {
            bootTime = now;
        }

        String deviceId = normalizeDeviceId(input.getDeviceId());
        if (deviceId != null && (deviceExists == null || !deviceExists.test(deviceId))) {
            throw new BadRequestException(ERROR_INVALID_DEVICE);
        }

        Instant requestedFrom;
        Instant requestedTo;
        boolean hasFrom = notBlank(input.getFrom());
        boolean hasTo = notBlank(input.getTo());
        if (hasFrom || hasTo) {
            if (!hasFrom || !hasTo) {
                throw new BadRequestException(ERROR_INVALID_CONTEXT);
            }
            requestedFrom = parseInstant(input.getFrom());
            requestedTo = parseInstant(input.getTo());
            if (!requestedFrom.isBefore(requestedTo)) {
                throw new BadRequestException(ERROR_INVALID_CONTEXT);
            }
        } else {
            String preset = notBlank(input.getPreset()) ? input.getPreset() : DEFAULT_PRESET;
            Duration duration = presetDuration(preset);
            requestedTo = now;
            requestedFrom = now.minus(duration);
        }

        Instant from = requestedFrom.isBefore(captureStart) ? captureStart : requestedFrom;
        Instant to = requestedTo.isAfter(now) ? now : requestedTo;
        if (!from.isBefore(to)) {
            throw new BadRequestException(ERROR_RANGE_UNAVAILABLE);
        }

        String compare = notBlank(input.getCompare()) ? input.getCompare() : DEFAULT_COMPARE;
        if (!COMPARE_MODES.contains(compare)) {
            throw new BadRequestException(ERROR_INVALID_CONTEXT);
        }
        Instant compareFrom = null;
        Instant compareTo = null;
        switch (compare) {
            case "none":
                break;
            case "previous":
                Duration duration = Duration.between(from, to);
                compareTo = from;
                compareFrom = from.minus(duration);
                break;
            case "sameTimeYesterday":
                compareFrom = ZonedDateTime.ofInstant(from, zone).minusDays(1).toInstant();
                compareTo = ZonedDateTime.ofInstant(to, zone).minusDays(1).toInstant();
                break;
            case "sameTimeLastWeek":
                compareFrom = ZonedDateTime.ofInstant(from, zone).minusWeeks(1).toInstant();
                compareTo = ZonedDateTime.ofInstant(to, zone).minusWeeks(1).toInstant();
                break;
            default:
                throw new BadRequestException(ERROR_INVALID_CONTEXT);
        }

        String unit = notBlank(input.getUnit()) ? input.getUnit() : DEFAULT_UNIT;
        if (!UNITS.contains(unit)) {
            throw new BadRequestException(ERROR_INVALID_CONTEXT);
        }
        long bucketSeconds = computeBucketSeconds(from, to, unit);

        return new AnalysisContext(from, to, compareFrom, compareTo, bucketSeconds,
                zone.getId(), deviceId, captureStart, bootTime, AnalysisContext.SCOPE_WINDOW);
    }

    public static Duration presetDuration(String preset) {
        if (preset == null) {
            throw new BadRequestException(ERROR_INVALID_CONTEXT);
        }
        switch (preset) {
            case "15m":
                return Duration.ofMinutes(15);
            case "1h":
                return Duration.ofHours(1);
            case "6h":
                return Duration.ofHours(6);
            case "24h":
                return Duration.ofHours(24);
            case "7d":
                return Duration.ofDays(7);
            default:
                throw new BadRequestException(ERROR_INVALID_CONTEXT);
        }
    }

    static long computeBucketSeconds(Instant from, Instant to, String unit) {
        switch (unit) {
            case "auto": {
                long rangeMillis = Math.max(1L, Duration.between(from, to).toMillis());
                // ceil(range / 240) seconds, guaranteeing bucketSeconds >= range/240
                long divisorMillis = MAX_BUCKETS * 1000L;
                return Math.max(1L, (rangeMillis + divisorMillis - 1L) / divisorMillis);
            }
            case "minute":
                return 60L;
            case "hour":
                return 3600L;
            case "day":
                return 86400L;
            default:
                throw new BadRequestException(ERROR_INVALID_CONTEXT);
        }
    }

    private static String normalizeDeviceId(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty() || "all".equalsIgnoreCase(trimmed)) {
            return null;
        }
        return trimmed;
    }

    private static Instant parseInstant(String value) {
        String trimmed = value.trim();
        try {
            return Instant.parse(trimmed);
        } catch (DateTimeParseException ignored) {
            try {
                return OffsetDateTime.parse(trimmed).toInstant();
            } catch (DateTimeParseException e) {
                throw new BadRequestException(ERROR_INVALID_CONTEXT, e);
            }
        }
    }

    private static boolean notBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static Instant readBootTime(Clock clock) {
        Instant now = clock.instant();
        try {
            String content = Files.readString(UPTIME_FILE, StandardCharsets.US_ASCII).trim();
            String[] parts = content.split("\\s+");
            if (parts.length > 0) {
                double uptimeSeconds = Double.parseDouble(parts[0]);
                if (Double.isFinite(uptimeSeconds) && uptimeSeconds >= 0) {
                    return now.minusMillis((long) (uptimeSeconds * 1000.0d));
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // fall through to JVM start time
        }
        long jvmStart = ManagementFactory.getRuntimeMXBean().getStartTime();
        return Instant.ofEpochMilli(Math.min(jvmStart, now.toEpochMilli()));
    }

    public static boolean isPreset(String value) {
        return value != null && PRESETS.contains(value.toLowerCase(Locale.ROOT));
    }
}
