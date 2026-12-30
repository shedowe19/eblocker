package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.developer.DeveloperActivationClient;
import org.eblocker.server.common.developer.DeveloperActivationError;
import org.eblocker.server.common.developer.DeveloperActivationException;
import org.eblocker.server.common.developer.DeveloperModeStatus;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.common.developer.DeveloperTokenException;
import org.eblocker.server.common.developer.DeveloperTokenVerifier;
import org.eblocker.server.common.registration.DeviceRegistrationProperties;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Manages the persistent Developer Mode activation state.
 *
 * The activation token is verified offline with the embedded public key,
 * bound to the local device id and stored in {@code activation.json} inside
 * the configured state directory. The token, activation key and raw file
 * content are never logged.
 */
@Singleton
@SubSystemService(value = SubSystem.EVENT_LISTENER, initPriority = 10)
public class DeveloperModeService {

    private static final Logger log = LoggerFactory.getLogger(DeveloperModeService.class);

    public static final String ACTIVATION_FILE_NAME = "activation.json";

    private static final Pattern KEY_PATTERN = Pattern.compile("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{8}");
    private static final Set<PosixFilePermission> DIR_PERMISSIONS =
            PosixFilePermissions.fromString("rwx------");
    private static final Set<PosixFilePermission> FILE_PERMISSIONS =
            PosixFilePermissions.fromString("rw-------");

    private final DeveloperActivationClient activationClient;
    private final DeveloperTokenVerifier tokenVerifier;
    private final DeviceRegistrationProperties deviceRegistrationProperties;
    private final DeveloperPrivilegedService privilegedService;
    private final String serverUrl;
    private final Path stateDir;
    private final Path activationFile;
    private final String appVersion;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Object lock = new Object();

    private boolean active;
    private Long activatedAt;
    private String token;
    private boolean initialized;

    @Inject
    public DeveloperModeService(DeveloperActivationClient activationClient,
                                DeveloperTokenVerifier tokenVerifier,
                                DeviceRegistrationProperties deviceRegistrationProperties,
                                DeveloperPrivilegedService privilegedService,
                                @Named("developer.license.server.url") String serverUrl,
                                @Named("developer.mode.state.dir") String stateDir,
                                @Named("project.version") String appVersion) {
        this.activationClient = activationClient;
        this.tokenVerifier = tokenVerifier;
        this.deviceRegistrationProperties = deviceRegistrationProperties;
        this.privilegedService = privilegedService;
        this.serverUrl = serverUrl;
        this.stateDir = Paths.get(stateDir);
        this.activationFile = this.stateDir.resolve(ACTIVATION_FILE_NAME);
        this.appVersion = appVersion;
    }

    @SubSystemInit
    public void init() {
        synchronized (lock) {
            if (initialized) {
                return;
            }
            initialized = true;
        }
        loadStoredActivation();
    }

    public boolean isActive() {
        synchronized (lock) {
            return active;
        }
    }

    public DeveloperModeStatus getStatus() {
        synchronized (lock) {
            return buildStatus();
        }
    }

    public DeveloperModeStatus activate(String key) {
        String normalizedKey = normalizeKey(key);
        String deviceId = deviceRegistrationProperties.getDeviceId();
        String deviceName = deviceRegistrationProperties.getDeviceName();
        String issuedToken = activationClient.activate(serverUrl, normalizedKey, deviceId, deviceName, appVersion);
        if (issuedToken == null || issuedToken.isBlank()) {
            throw new DeveloperTokenException("Empty activation token");
        }
        tokenVerifier.verify(issuedToken, deviceId);
        long now = System.currentTimeMillis();
        synchronized (lock) {
            persist(issuedToken, now);
            token = issuedToken;
            activatedAt = now;
            active = true;
            return buildStatus();
        }
    }

    public DeveloperModeStatus deactivate() {
        synchronized (lock) {
            deleteActivationFile();
            token = null;
            activatedAt = null;
            active = false;
        }
        runTeardown();
        return getStatus();
    }

    private DeveloperModeStatus buildStatus() {
        return new DeveloperModeStatus(active, active ? activatedAt : null,
                deviceRegistrationProperties.getDeviceId(), serverUrl);
    }

    private static String normalizeKey(String key) {
        if (key == null) {
            throw new DeveloperActivationException(DeveloperActivationError.INVALID_KEY, "Invalid developer key");
        }
        String normalized = key.trim().toUpperCase(Locale.ROOT);
        if (!KEY_PATTERN.matcher(normalized).matches()) {
            throw new DeveloperActivationException(DeveloperActivationError.INVALID_KEY, "Invalid developer key");
        }
        return normalized;
    }

    private void loadStoredActivation() {
        if (!Files.exists(activationFile)) {
            return;
        }
        String storedToken = null;
        Long storedActivatedAt = null;
        boolean corrupt = false;
        try {
            byte[] content = Files.readAllBytes(activationFile);
            JsonNode root = objectMapper.readTree(content);
            if (root == null || !root.isObject()) {
                corrupt = true;
            } else {
                JsonNode tokenNode = root.get("token");
                JsonNode activatedAtNode = root.get("activatedAt");
                if (tokenNode == null || !tokenNode.isTextual() || tokenNode.asText().isBlank()
                        || activatedAtNode == null || !activatedAtNode.isIntegralNumber()
                        || !activatedAtNode.canConvertToLong()) {
                    corrupt = true;
                } else {
                    storedToken = tokenNode.asText();
                    storedActivatedAt = activatedAtNode.asLong();
                }
            }
        } catch (IOException | RuntimeException e) {
            corrupt = true;
        }
        if (corrupt) {
            invalidateStoredActivation("Stored developer activation file is invalid");
            return;
        }
        try {
            tokenVerifier.verify(storedToken, deviceRegistrationProperties.getDeviceId());
        } catch (RuntimeException e) {
            invalidateStoredActivation("Stored developer activation token is invalid");
            return;
        }
        token = storedToken;
        activatedAt = storedActivatedAt;
        active = true;
    }

    private void invalidateStoredActivation(String reason) {
        log.warn("{}; clearing Developer Mode", reason);
        deleteActivationFile();
        token = null;
        activatedAt = null;
        active = false;
        runTeardown();
    }

    private void runTeardown() {
        try {
            privilegedService.teardown();
        } catch (RuntimeException e) {
            log.warn("Could not complete developer teardown: {}", e.getClass().getSimpleName());
        }
    }

    private void persist(String token, long activatedAt) {
        try {
            ensureStateDir();
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("token", token);
            record.put("activatedAt", activatedAt);
            byte[] json = objectMapper.writeValueAsBytes(record);
            Path temp = Files.createTempFile(stateDir, ".activation-", ".json",
                    PosixFilePermissions.asFileAttribute(FILE_PERMISSIONS));
            try {
                Files.write(temp, json);
                try {
                    Files.move(temp, activationFile, StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, activationFile, StandardCopyOption.REPLACE_EXISTING);
                }
                setPermissions(activationFile, FILE_PERMISSIONS);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not persist developer activation", e);
        }
    }

    private void ensureStateDir() throws IOException {
        if (!Files.isDirectory(stateDir)) {
            Files.createDirectories(stateDir);
        }
        setPermissions(stateDir, DIR_PERMISSIONS);
    }

    private void deleteActivationFile() {
        try {
            Files.deleteIfExists(activationFile);
        } catch (IOException e) {
            log.warn("Could not remove developer activation file: {}", e.getClass().getSimpleName());
        }
    }

    private static void setPermissions(Path path, Set<PosixFilePermission> permissions) {
        try {
            Files.setPosixFilePermissions(path, permissions);
        } catch (UnsupportedOperationException | IOException e) {
            log.debug("Could not set POSIX permissions on {}", path);
        }
    }
}
