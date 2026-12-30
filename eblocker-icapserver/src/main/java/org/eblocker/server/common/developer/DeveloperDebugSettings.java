package org.eblocker.server.common.developer;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Persisted developer debug-logging switches.
 *
 * Canonical keys (also used as JSON keys in {@code debug.json} and by the
 * admin REST API): {@code icapserver}, {@code squid}, {@code unbound},
 * {@code tlsForwarder}, {@code quicProxy}. The helper-script spellings
 * {@code tls-forwarder} and {@code quic-proxy} are accepted as aliases.
 */
@Singleton
public class DeveloperDebugSettings {

    private static final Logger log = LoggerFactory.getLogger(DeveloperDebugSettings.class);

    public static final String DEFAULT_STATE_DIR = "/opt/eblocker-icap/developer";
    public static final String FILE_NAME = "debug.json";

    public static final String ICAPSERVER = "icapserver";
    public static final String SQUID = "squid";
    public static final String UNBOUND = "unbound";
    public static final String TLS_FORWARDER = "tlsForwarder";
    public static final String QUIC_PROXY = "quicProxy";

    public static final Set<String> SUPPORTED_SERVICES = Set.of(
            ICAPSERVER, SQUID, UNBOUND, TLS_FORWARDER, QUIC_PROXY);

    private static final Set<PosixFilePermission> DIR_PERMISSIONS =
            PosixFilePermissions.fromString("rwx------");
    private static final Set<PosixFilePermission> FILE_PERMISSIONS =
            PosixFilePermissions.fromString("rw-------");

    private final Path stateDir;
    private final Path debugFile;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<String, Boolean> enabledServices = new LinkedHashMap<>();

    @Inject
    public DeveloperDebugSettings(@Named("developer.mode.state.dir") String stateDir) {
        this(Paths.get(stateDir));
    }

    public DeveloperDebugSettings(Path stateDir) {
        this.stateDir = stateDir;
        this.debugFile = stateDir.resolve(FILE_NAME);
        load();
    }

    public static String normalizeService(String service) {
        if (service == null) {
            return null;
        }
        switch (service) {
            case ICAPSERVER:
                return ICAPSERVER;
            case SQUID:
                return SQUID;
            case UNBOUND:
                return UNBOUND;
            case TLS_FORWARDER:
            case "tls-forwarder":
                return TLS_FORWARDER;
            case QUIC_PROXY:
            case "quic-proxy":
                return QUIC_PROXY;
            default:
                return null;
        }
    }

    public synchronized boolean isEnabled(String service) {
        String normalized = normalizeService(service);
        if (normalized == null) {
            return false;
        }
        return Boolean.TRUE.equals(enabledServices.get(normalized));
    }

    public synchronized void setEnabled(String service, boolean enabled) {
        String normalized = normalizeService(service);
        if (normalized == null) {
            throw new IllegalArgumentException("Unsupported developer debug service");
        }
        if (enabled) {
            enabledServices.put(normalized, Boolean.TRUE);
        } else {
            enabledServices.remove(normalized);
        }
        save();
    }

    public synchronized void clear() {
        enabledServices.clear();
        try {
            Files.deleteIfExists(debugFile);
        } catch (IOException e) {
            log.warn("Could not remove developer debug settings file", e);
        }
    }

    private synchronized void load() {
        if (!Files.exists(debugFile)) {
            return;
        }
        try {
            Map<String, Boolean> stored = objectMapper.readValue(Files.readAllBytes(debugFile),
                    new TypeReference<Map<String, Boolean>>() {
                    });
            if (stored == null) {
                return;
            }
            for (Map.Entry<String, Boolean> entry : stored.entrySet()) {
                String normalized = normalizeService(entry.getKey());
                if (normalized != null && Boolean.TRUE.equals(entry.getValue())) {
                    enabledServices.put(normalized, Boolean.TRUE);
                }
            }
        } catch (IOException e) {
            log.warn("Could not read developer debug settings file", e);
        }
    }

    private void save() {
        try {
            ensureStateDir();
            Path temp = Files.createTempFile(stateDir, ".debug-", ".json",
                    PosixFilePermissions.asFileAttribute(FILE_PERMISSIONS));
            try {
                Files.write(temp, objectMapper.writeValueAsBytes(enabledServices));
                try {
                    Files.move(temp, debugFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, debugFile, StandardCopyOption.REPLACE_EXISTING);
                }
                setPermissions(debugFile, FILE_PERMISSIONS);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not persist developer debug settings", e);
        }
    }

    private void ensureStateDir() throws IOException {
        if (!Files.isDirectory(stateDir)) {
            Files.createDirectories(stateDir);
        }
        setPermissions(stateDir, DIR_PERMISSIONS);
    }

    private static void setPermissions(Path path, Set<PosixFilePermission> permissions) {
        try {
            Files.setPosixFilePermissions(path, permissions);
        } catch (UnsupportedOperationException | IOException e) {
            log.debug("Could not set POSIX permissions on {}", path, e);
        }
    }
}
