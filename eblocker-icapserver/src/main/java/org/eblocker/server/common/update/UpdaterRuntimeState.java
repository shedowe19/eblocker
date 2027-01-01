package org.eblocker.server.common.update;

import com.google.inject.Inject;
import com.google.inject.Singleton;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * Read-only view of the root updater's pending-reboot and connection-drain
 * state files. The files are root-owned, mode 0644 and contain only validated
 * package/reason tokens and state names (no network contents or targets).
 */
@Singleton
public class UpdaterRuntimeState {

    public static final String REBOOT_FLAG_FILE = "/run/reboot-required";
    public static final String REBOOT_PENDING_FILE = "/run/eblocker-updater-reboot-pending";
    public static final String DRAIN_STATE_FILE = "/run/eblocker-updater-drain-state";

    private static final Set<String> DRAIN_STATES = Set.of("idle", "waiting", "draining", "restarting", "rebooting");
    private static final int MAX_STATE_FILE_BYTES = 4096;

    private final Path rebootFlag;
    private final Path rebootPending;
    private final Path drainState;

    @Inject
    public UpdaterRuntimeState() {
        this(Paths.get(REBOOT_FLAG_FILE), Paths.get(REBOOT_PENDING_FILE), Paths.get(DRAIN_STATE_FILE));
    }

    UpdaterRuntimeState(Path rebootFlag, Path rebootPending, Path drainState) {
        this.rebootFlag = rebootFlag;
        this.rebootPending = rebootPending;
        this.drainState = drainState;
    }

    public Snapshot read() {
        Map<String, String> pending = readState(rebootPending);
        boolean flagExists;
        try {
            flagExists = Files.exists(rebootFlag, LinkOption.NOFOLLOW_LINKS);
        } catch (SecurityException e) {
            flagExists = false;
        }
        String drain = readState(drainState).getOrDefault("state", "idle");
        if (!DRAIN_STATES.contains(drain)) {
            drain = "idle";
        }
        boolean rebootPending = "1".equals(pending.get("pending")) || flagExists;
        if (!rebootPending) {
            return new Snapshot(false, "", "", drain);
        }
        String reason = sanitizeReason(pending.get("reason"));
        if (reason.isEmpty()) {
            reason = "package-requested";
        }
        String scheduledAt = formatScheduledAt(pending.get("scheduledAt"));
        return new Snapshot(true, scheduledAt, reason, drain);
    }

    private Map<String, String> readState(Path file) {
        Map<String, String> values = new HashMap<>();
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !Files.isReadable(file)) {
                return values;
            }
            if (Files.size(file) > MAX_STATE_FILE_BYTES) {
                return values;
            }
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (String line : lines) {
                int separator = line.indexOf('=');
                if (separator <= 0) {
                    continue;
                }
                String key = line.substring(0, separator).trim();
                String value = line.substring(separator + 1).trim();
                if (key.matches("[A-Za-z0-9_-]+")) {
                    values.putIfAbsent(key, value);
                }
            }
        } catch (IOException | SecurityException e) {
            return new HashMap<>();
        }
        return values;
    }

    private static String sanitizeReason(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sanitized = new StringBuilder();
        for (int i = 0; i < value.length() && sanitized.length() < 400; i++) {
            char c = value.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '+' || c == '_' || c == '-' || c == ',') {
                sanitized.append(c);
            }
        }
        return sanitized.toString();
    }

    private static String formatScheduledAt(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        try {
            long epochSeconds = Long.parseLong(value.trim());
            if (epochSeconds <= 0) {
                return "";
            }
            ZonedDateTime zdt = Instant.ofEpochSecond(epochSeconds).atZone(TimeZone.getDefault().toZoneId());
            String timestamp = zdt.toString();
            int bracket = timestamp.indexOf('[');
            if (bracket > 0) {
                timestamp = timestamp.substring(0, bracket);
            }
            return timestamp;
        } catch (NumberFormatException | DateTimeException e) {
            return "";
        }
    }

    public static final class Snapshot {
        private final boolean rebootPending;
        private final String rebootScheduledAt;
        private final String rebootReason;
        private final String drainState;

        public Snapshot(boolean rebootPending, String rebootScheduledAt, String rebootReason, String drainState) {
            this.rebootPending = rebootPending;
            this.rebootScheduledAt = rebootScheduledAt;
            this.rebootReason = rebootReason;
            this.drainState = drainState;
        }

        public static Snapshot empty() {
            return new Snapshot(false, "", "", "idle");
        }

        public boolean isRebootPending() {
            return rebootPending;
        }

        public String getRebootScheduledAt() {
            return rebootScheduledAt;
        }

        public String getRebootReason() {
            return rebootReason;
        }

        public String getDrainState() {
            return drainState;
        }
    }
}
