package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.config.Configurator;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.developer.DeveloperActivationClient;
import org.eblocker.server.common.developer.DeveloperActivationError;
import org.eblocker.server.common.developer.DeveloperActivationException;
import org.eblocker.server.common.developer.DeveloperDebugSettings;
import org.eblocker.server.common.developer.DeveloperModeStatus;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.common.developer.DeveloperTokenException;
import org.eblocker.server.common.developer.DeveloperTokenVerifier;
import org.eblocker.server.common.registration.DeviceRegistrationProperties;
import org.eblocker.server.common.squid.SquidConfigController;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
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
    private final DeveloperDebugSettings debugSettings;
    private final Provider<SquidConfigController> squidConfigControllerProvider;
    private final String serverUrl;
    private final Path stateDir;
    private final Path activationFile;
    private final String appVersion;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Object lock = new Object();
    private final List<Runnable> teardownListeners = new CopyOnWriteArrayList<>();
    private final List<Runnable> activationListeners = new CopyOnWriteArrayList<>();

    private boolean active;
    private Long activatedAt;
    private String token;
    private boolean initialized;
    private boolean teardownDuringLoad;

    @Inject
    public DeveloperModeService(DeveloperActivationClient activationClient,
                                DeveloperTokenVerifier tokenVerifier,
                                DeviceRegistrationProperties deviceRegistrationProperties,
                                DeveloperPrivilegedService privilegedService,
                                DeveloperDebugSettings debugSettings,
                                Provider<SquidConfigController> squidConfigControllerProvider,
                                @Named("developer.license.server.url") String serverUrl,
                                @Named("developer.mode.state.dir") String stateDir,
                                @Named("project.version") String appVersion) {
        this.activationClient = activationClient;
        this.tokenVerifier = tokenVerifier;
        this.deviceRegistrationProperties = deviceRegistrationProperties;
        this.privilegedService = privilegedService;
        this.debugSettings = debugSettings;
        this.squidConfigControllerProvider = squidConfigControllerProvider;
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
        teardownDuringLoad = false;
        loadStoredActivation();
        if (isActive()) {
            applyPersistedDebug();
        } else if (!teardownDuringLoad) {
            // Inactive startup: drop any stale debug state so no debug switch
            // can leak into Squid/other configs without a valid activation token.
            try {
                debugSettings.clear();
            } catch (RuntimeException e) {
                log.warn("Could not clear developer debug settings: {}", e.getClass().getSimpleName());
            }
            Configurator.setLevel("org.eclipse.jetty", Level.WARN);
        }
    }

    public boolean isActive() {
        synchronized (lock) {
            return active;
        }
    }

    public void addTeardownListener(Runnable listener) {
        if (listener != null) {
            teardownListeners.add(listener);
        }
    }

    public void addActivationListener(Runnable listener) {
        if (listener != null) {
            activationListeners.add(listener);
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
        }
        applyPersistedDebug();
        runActivationListeners();
        return getStatus();
    }

    private void runActivationListeners() {
        for (Runnable listener : activationListeners) {
            try {
                listener.run();
            } catch (RuntimeException e) {
                log.warn("Developer Mode activation listener failed: {}", e.getClass().getSimpleName());
            }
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

    private SquidConfigController squidConfigController() {
        return squidConfigControllerProvider.get();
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
        teardownDuringLoad = true;
    }

    private void applyPersistedDebug() {
        if (debugSettings.isEnabled(DeveloperDebugSettings.ICAPSERVER)) {
            try {
                Configurator.setRootLevel(Level.DEBUG);
                Configurator.setLevel("org.eclipse.jetty", Level.WARN);
            } catch (RuntimeException e) {
                log.warn("Could not enable developer debug logging for icapserver: {}",
                        e.getClass().getSimpleName());
            }
        }
        if (debugSettings.isEnabled(DeveloperDebugSettings.SQUID)) {
            try {
                squidConfigController().updateSquidConfig();
                privilegedService.applyDebug(DeveloperDebugSettings.SQUID, true);
            } catch (RuntimeException e) {
                log.warn("Could not enable developer debug logging for squid: {}",
                        e.getClass().getSimpleName());
            }
        }
        applyHelperDebug(DeveloperDebugSettings.UNBOUND, "unbound");
        applyHelperDebug(DeveloperDebugSettings.TLS_FORWARDER, "tls-forwarder");
        applyHelperDebug(DeveloperDebugSettings.QUIC_PROXY, "quic-proxy");
    }

    private void applyHelperDebug(String settingKey, String helperService) {
        if (!debugSettings.isEnabled(settingKey)) {
            return;
        }
        try {
            privilegedService.applyDebug(helperService, true);
        } catch (RuntimeException e) {
            log.warn("Could not enable developer debug logging for {}: {}",
                    settingKey, e.getClass().getSimpleName());
        }
    }

    private void runTeardown() {
        for (Runnable listener : teardownListeners) {
            try {
                listener.run();
            } catch (RuntimeException e) {
                log.warn("Could not run developer teardown listener: {}", e.getClass().getSimpleName());
            }
        }
        try {
            debugSettings.clear();
        } catch (RuntimeException e) {
            log.warn("Could not clear developer debug settings: {}", e.getClass().getSimpleName());
        }
        try {
            Configurator.setRootLevel(Level.INFO);
            Configurator.setLevel("org.eclipse.jetty", Level.WARN);
        } catch (RuntimeException e) {
            log.warn("Could not reset icapserver developer debug logging: {}", e.getClass().getSimpleName());
        }
        try {
            // Regenerate Squid config with the debug flag cleared before the
            // privileged teardown runs squid_reconfigure.
            squidConfigController().updateSquidConfig();
        } catch (RuntimeException e) {
            log.warn("Could not regenerate Squid config during developer teardown: {}",
                    e.getClass().getSimpleName());
        }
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
