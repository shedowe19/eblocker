package org.eblocker.server.common.tor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Atomic writer for the local state file read by eblocker-quic-proxy and
 * eblocker-tls-forwarder. Contains only local device ids/IPs and Tor path
 * state (no traffic, domains or secrets); mode 0644.
 */
@Singleton
public class TorStrictStateFile {

    public static final int FORMAT_VERSION = 1;
    public static final String DEFAULT_PATH = "/opt/eblocker-icap/network/tor-strict.state";
    private static final Set<PosixFilePermission> FILE_PERMISSIONS = PosixFilePermissions.fromString("rw-r--r--");

    private final Path path;
    private final Clock clock;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Inject
    public TorStrictStateFile(Clock clock) {
        this(Paths.get(DEFAULT_PATH), clock);
    }

    public TorStrictStateFile(Path path, Clock clock) {
        this.path = path;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public Path getPath() {
        return path;
    }

    public static final class StrictDevice {
        private final String id;
        private final List<String> ip4;
        private final List<String> ip6;

        public StrictDevice(String id, Collection<String> ip4, Collection<String> ip6) {
            this.id = id;
            this.ip4 = copy(ip4);
            this.ip6 = copy(ip6);
        }

        private static List<String> copy(Collection<String> values) {
            List<String> result = new ArrayList<>();
            if (values != null) {
                for (String value : values) {
                    if (value != null && !value.trim().isEmpty()) {
                        result.add(value.trim());
                    }
                }
            }
            return result;
        }

        public String getId() {
            return id;
        }

        public List<String> getIp4() {
            return ip4;
        }

        public List<String> getIp6() {
            return ip6;
        }
    }

    public void write(long generation, TorPathState state, Collection<StrictDevice> devices) throws IOException {
        Instant now = clock.instant();
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("v", FORMAT_VERSION);
        root.put("generation", generation);
        root.put("updatedAt", now.toString());
        root.put("torState", (state != null ? state : TorPathState.UNKNOWN).token());
        List<Map<String, Object>> strictDevices = new ArrayList<>();
        if (devices != null) {
            for (StrictDevice device : devices) {
                if (device == null) {
                    continue;
                }
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("id", device.getId());
                entry.put("ip4", device.getIp4());
                entry.put("ip6", device.getIp6());
                strictDevices.add(entry);
            }
        }
        root.put("strictDevices", strictDevices);
        byte[] content = objectMapper.writeValueAsBytes(root);

        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temp = Files.createTempFile(parent, "." + path.getFileName().toString() + ".", ".tmp");
        try {
            Files.write(temp, content);
            try {
                Files.setPosixFilePermissions(temp, FILE_PERMISSIONS);
            } catch (UnsupportedOperationException ignored) {
                // Non-POSIX filesystem in tests; atomic rename still applies.
            }
            try {
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
