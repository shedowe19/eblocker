package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.config.Configurator;
import org.eblocker.server.common.developer.DeveloperActivationClient;
import org.eblocker.server.common.developer.DeveloperActivationError;
import org.eblocker.server.common.developer.DeveloperActivationException;
import org.eblocker.server.common.developer.DeveloperDebugSettings;
import org.eblocker.server.common.developer.DeveloperModeStatus;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.common.developer.DeveloperTokenClaims;
import org.eblocker.server.common.developer.DeveloperTokenException;
import org.eblocker.server.common.developer.DeveloperTokenVerifier;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.registration.DeviceRegistrationProperties;
import org.eblocker.server.common.squid.SquidConfigController;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class DeveloperModeServiceTest {

    private static final String DEVICE_ID = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
    private static final String DEVICE_NAME = "Test eBlocker";
    private static final String SERVER_URL = "https://apt-eblocker.clawsucht.eu/license";
    private static final String APP_VERSION = "4.6.10";
    private static final String KEY = "ABCD2345";
    private static final String VALID_TOKEN = "eb1.valid.payload";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @TempDir
    Path tempDir;

    private Path stateDir;
    private DeveloperActivationClient activationClient;
    private DeveloperTokenVerifier tokenVerifier;
    private DeviceRegistrationProperties registration;
    private DeveloperPrivilegedService privilegedService;
    private DeveloperDebugSettings debugSettings;
    private SquidConfigController squidConfigController;
    private DeveloperModeService service;

    @BeforeEach
    void setUp() {
        stateDir = tempDir.resolve("developer");
        activationClient = mock(DeveloperActivationClient.class);
        tokenVerifier = mock(DeveloperTokenVerifier.class);
        registration = mock(DeviceRegistrationProperties.class);
        privilegedService = mock(DeveloperPrivilegedService.class);
        debugSettings = mock(DeveloperDebugSettings.class);
        squidConfigController = mock(SquidConfigController.class);
        when(registration.getDeviceId()).thenReturn(DEVICE_ID);
        when(registration.getDeviceName()).thenReturn(DEVICE_NAME);
        when(tokenVerifier.verify(anyString(), anyString())).thenAnswer(invocation -> {
            String token = invocation.getArgument(0);
            String expectedDeviceId = invocation.getArgument(1);
            if (!DEVICE_ID.equals(expectedDeviceId)) {
                throw new DeveloperTokenException("Token device mismatch");
            }
            if (!VALID_TOKEN.equals(token)) {
                throw new DeveloperTokenException("Invalid token");
            }
            return new DeveloperTokenClaims(1, "1", DEVICE_ID, 1767225600L, "jti");
        });
        service = newService();
    }

    private DeveloperModeService newService() {
        return newService(stateDir);
    }

    private DeveloperModeService newService(Path dir) {
        return new DeveloperModeService(activationClient, tokenVerifier, registration, privilegedService,
                debugSettings, () -> squidConfigController, SERVER_URL, dir.toString(), APP_VERSION);
    }

    @AfterEach
    void resetLogLevel() {
        Configurator.setRootLevel(Level.INFO);
    }

    private Path activationFile() {
        return stateDir.resolve("activation.json");
    }

    private void writeActivationFile(String content) throws IOException {
        Files.createDirectories(stateDir);
        Files.writeString(activationFile(), content, StandardCharsets.UTF_8);
    }

    private void stubSuccessfulActivation() {
        when(activationClient.activate(SERVER_URL, KEY, DEVICE_ID, DEVICE_NAME, APP_VERSION))
                .thenReturn(VALID_TOKEN);
    }

    @Test
    void initialStatusIsInactive() {
        DeveloperModeStatus status = service.getStatus();

        assertFalse(service.isActive());
        assertFalse(status.isActive());
        assertNull(status.getActivatedAt());
        assertEquals(DEVICE_ID, status.getDeviceId());
        assertEquals(SERVER_URL, status.getServerUrl());
        verifyNoInteractions(privilegedService);
    }

    @Test
    void squidConfigControllerProviderIsResolvedLazily() {
        java.util.concurrent.atomic.AtomicBoolean resolved = new java.util.concurrent.atomic.AtomicBoolean(false);
        DeveloperModeService lazy = new DeveloperModeService(activationClient, tokenVerifier, registration,
                privilegedService, debugSettings, () -> {
                    resolved.set(true);
                    return squidConfigController;
                }, SERVER_URL, tempDir.resolve("lazy").toString(), APP_VERSION);

        assertFalse(lazy.isActive());
        lazy.init();
        assertFalse(resolved.get(), "inactive startup must not resolve SquidConfigController");

        stubSuccessfulActivation();
        lazy.activate(KEY);
        assertTrue(lazy.isActive());
        assertFalse(resolved.get(), "activation without squid debug must not resolve SquidConfigController");

        lazy.deactivate();
        assertTrue(resolved.get(), "teardown regenerates Squid config and resolves SquidConfigController");
        verify(squidConfigController).updateSquidConfig();
    }

    @Test
    void activatePersistsTokenAndBecomesActive() throws Exception {
        stubSuccessfulActivation();
        long before = System.currentTimeMillis();

        DeveloperModeStatus status = service.activate("  abcd2345\n");

        long after = System.currentTimeMillis();
        assertTrue(service.isActive());
        assertTrue(status.isActive());
        assertEquals(DEVICE_ID, status.getDeviceId());
        assertEquals(SERVER_URL, status.getServerUrl());
        assertNotNull(status.getActivatedAt());
        assertTrue(status.getActivatedAt() >= before && status.getActivatedAt() <= after);

        verify(activationClient).activate(SERVER_URL, KEY, DEVICE_ID, DEVICE_NAME, APP_VERSION);
        verify(tokenVerifier).verify(VALID_TOKEN, DEVICE_ID);
        verifyNoInteractions(privilegedService);

        Path file = activationFile();
        assertTrue(Files.exists(file));
        assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(file));
        assertEquals(PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(stateDir));

        JsonNode stored = objectMapper.readTree(Files.readAllBytes(file));
        assertEquals(2, stored.size());
        assertEquals(VALID_TOKEN, stored.get("token").asText());
        assertEquals(status.getActivatedAt().longValue(), stored.get("activatedAt").asLong());

        try (Stream<Path> entries = Files.list(stateDir)) {
            assertEquals(1, entries.count());
        }
    }

    @Test
    void newServiceInstanceLoadsStoredActivationOnInit() throws Exception {
        stubSuccessfulActivation();
        DeveloperModeStatus activated = service.activate(KEY);

        DeveloperModeService restarted = newService();
        assertFalse(restarted.isActive());
        verify(privilegedService, never()).teardown();

        restarted.init();

        assertTrue(restarted.isActive());
        DeveloperModeStatus status = restarted.getStatus();
        assertTrue(status.isActive());
        assertEquals(activated.getActivatedAt(), status.getActivatedAt());
        assertEquals(DEVICE_ID, status.getDeviceId());
        assertEquals(SERVER_URL, status.getServerUrl());
        verify(privilegedService, never()).teardown();
        verify(tokenVerifier, times(2)).verify(VALID_TOKEN, DEVICE_ID);
    }

    @Test
    void initWithoutActivationFileStaysInactive() {
        service.init();

        assertFalse(service.isActive());
        verifyNoInteractions(privilegedService);
    }

    @Test
    void initIsIdempotent() throws Exception {
        writeActivationFile("{\"token\":\"corrupt-token\",\"activatedAt\":1767225600000}");
        DeveloperModeService restarted = newService();

        restarted.init();
        restarted.init();

        assertFalse(restarted.isActive());
        verify(privilegedService, times(1)).teardown();
    }

    @Test
    void startupInitIsRegisteredAsSubSystemInit() throws Exception {
        SubSystemService annotation = DeveloperModeService.class.getAnnotation(SubSystemService.class);
        assertNotNull(annotation);
        assertEquals(SubSystem.EVENT_LISTENER, annotation.value());
        assertNotNull(DeveloperModeService.class.getMethod("init").getAnnotation(SubSystemInit.class));
    }

    @Test
    void invalidStoredTokenAtStartupTriggersTeardownOnInit() throws Exception {
        writeActivationFile("{\"token\":\"corrupt-token\",\"activatedAt\":1767225600000}");

        DeveloperModeService restarted = newService();
        assertFalse(restarted.isActive());
        assertTrue(Files.exists(activationFile()));
        verifyNoInteractions(privilegedService);

        restarted.init();

        assertFalse(restarted.isActive());
        assertFalse(Files.exists(activationFile()));
        verify(privilegedService).teardown();
        DeveloperModeStatus status = restarted.getStatus();
        assertFalse(status.isActive());
        assertNull(status.getActivatedAt());
    }

    @Test
    void storedTokenForDifferentDeviceTriggersTeardownOnInit() throws Exception {
        when(tokenVerifier.verify(VALID_TOKEN, DEVICE_ID))
                .thenThrow(new DeveloperTokenException("Token device mismatch"));
        writeActivationFile("{\"token\":\"" + VALID_TOKEN + "\",\"activatedAt\":1767225600000}");

        DeveloperModeService restarted = newService();
        assertFalse(restarted.isActive());
        assertTrue(Files.exists(activationFile()));
        verifyNoInteractions(privilegedService);

        restarted.init();

        assertFalse(restarted.isActive());
        assertFalse(Files.exists(activationFile()));
        verify(privilegedService).teardown();
    }

    @Test
    void corruptActivationFileAtStartupTriggersTeardownOnInit() throws Exception {
        String[] contents = {
                "not json",
                "[]",
                "{}",
                "{\"token\":\"x\"}",
                "{\"activatedAt\":1}",
                "{\"token\":\"\",\"activatedAt\":1}",
                "{\"token\":123,\"activatedAt\":1}"
        };
        for (int i = 0; i < contents.length; i++) {
            Path dir = tempDir.resolve("corrupt-" + i);
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("activation.json"), contents[i], StandardCharsets.UTF_8);
            DeveloperPrivilegedService localPrivileged = mock(DeveloperPrivilegedService.class);
            DeveloperDebugSettings localDebugSettings = mock(DeveloperDebugSettings.class);
            SquidConfigController localSquidConfigController = mock(SquidConfigController.class);
            DeveloperModeService localService = new DeveloperModeService(activationClient, tokenVerifier,
                    registration, localPrivileged, localDebugSettings, () -> localSquidConfigController,
                    SERVER_URL, dir.toString(), APP_VERSION);

            assertFalse(localService.isActive(), "expected inactive for content " + contents[i]);
            assertTrue(Files.exists(dir.resolve("activation.json")));
            verifyNoInteractions(localPrivileged);

            localService.init();

            assertFalse(localService.isActive(), "expected inactive for content " + contents[i]);
            assertFalse(Files.exists(dir.resolve("activation.json")));
            verify(localPrivileged).teardown();
        }
        verifyNoInteractions(privilegedService);
    }

    @Test
    void deactivateRemovesFileAndTearsDown() throws Exception {
        stubSuccessfulActivation();
        service.activate(KEY);
        assertTrue(service.isActive());

        DeveloperModeStatus status = service.deactivate();

        assertFalse(service.isActive());
        assertFalse(status.isActive());
        assertNull(status.getActivatedAt());
        assertEquals(DEVICE_ID, status.getDeviceId());
        assertEquals(SERVER_URL, status.getServerUrl());
        assertFalse(Files.exists(activationFile()));
        verify(privilegedService).teardown();

        DeveloperModeService restarted = newService();
        restarted.init();
        assertFalse(restarted.isActive());
        verify(privilegedService, times(1)).teardown();
    }

    @Test
    void deactivateWhenInactiveStillTearsDown() {
        DeveloperModeStatus status = service.deactivate();

        assertFalse(status.isActive());
        verify(privilegedService).teardown();
    }

    @Test
    void activateRejectsInvalidKeyFormatWithoutCallingServer() throws Exception {
        String[] invalidKeys = {
                null, "", "   ", "short", "ABCD234", "ABCD23456",
                "ABCD2340", "ABCD2341", "ABCD234O", "ABCD234I", "ABCD 345"
        };
        for (String key : invalidKeys) {
            DeveloperActivationException exception = assertThrows(DeveloperActivationException.class,
                    () -> service.activate(key), "expected rejection for key " + key);
            assertEquals(DeveloperActivationError.INVALID_KEY, exception.getError());
        }
        verifyNoInteractions(activationClient, tokenVerifier, privilegedService);
        assertFalse(service.isActive());
        assertFalse(Files.exists(activationFile()));
    }

    @Test
    void activationClientErrorPropagatesAndStaysInactive() throws Exception {
        when(activationClient.activate(SERVER_URL, KEY, DEVICE_ID, DEVICE_NAME, APP_VERSION))
                .thenThrow(new DeveloperActivationException(DeveloperActivationError.RATE_LIMITED));

        DeveloperActivationException exception = assertThrows(DeveloperActivationException.class,
                () -> service.activate(KEY));

        assertEquals(DeveloperActivationError.RATE_LIMITED, exception.getError());
        assertFalse(service.isActive());
        assertFalse(Files.exists(activationFile()));
        verifyNoInteractions(tokenVerifier, privilegedService);
    }

    @Test
    void invalidReturnedTokenIsNotPersisted() throws Exception {
        when(activationClient.activate(SERVER_URL, KEY, DEVICE_ID, DEVICE_NAME, APP_VERSION))
                .thenReturn("eb1.invalid.token");

        assertThrows(DeveloperTokenException.class, () -> service.activate(KEY));

        assertFalse(service.isActive());
        assertFalse(Files.exists(activationFile()));
        verifyNoInteractions(privilegedService);
    }

    @Test
    void deactivateClearsDebugAndRegeneratesSquidConfigBeforeTeardown() throws Exception {
        stubSuccessfulActivation();
        service.activate(KEY);
        Mockito.clearInvocations(debugSettings, squidConfigController, privilegedService);

        service.deactivate();

        InOrder order = Mockito.inOrder(debugSettings, squidConfigController, privilegedService);
        order.verify(debugSettings).clear();
        order.verify(squidConfigController).updateSquidConfig();
        order.verify(privilegedService).teardown();
    }

    @Test
    void invalidStoredTokenAtStartupClearsDebugAndRegeneratesSquidConfigBeforeTeardown() throws Exception {
        writeActivationFile("{\"token\":\"corrupt-token\",\"activatedAt\":1767225600000}");

        DeveloperModeService restarted = newService();
        restarted.init();

        assertFalse(restarted.isActive());
        InOrder order = Mockito.inOrder(debugSettings, squidConfigController, privilegedService);
        order.verify(debugSettings).clear();
        order.verify(squidConfigController).updateSquidConfig();
        order.verify(privilegedService).teardown();
    }

    @Test
    void inactiveStartupClearsPersistedDebugWithoutApplyingIt() {
        service.init();

        verify(debugSettings).clear();
        verifyNoInteractions(squidConfigController, privilegedService);
    }

    @Test
    void startupWithValidTokenReappliesPersistedDebugFlags() throws Exception {
        when(debugSettings.isEnabled(DeveloperDebugSettings.ICAPSERVER)).thenReturn(true);
        when(debugSettings.isEnabled(DeveloperDebugSettings.SQUID)).thenReturn(true);
        when(debugSettings.isEnabled(DeveloperDebugSettings.UNBOUND)).thenReturn(true);
        when(debugSettings.isEnabled(DeveloperDebugSettings.TLS_FORWARDER)).thenReturn(true);
        when(debugSettings.isEnabled(DeveloperDebugSettings.QUIC_PROXY)).thenReturn(true);
        writeActivationFile("{\"token\":\"" + VALID_TOKEN + "\",\"activatedAt\":1767225600000}");

        DeveloperModeService restarted = newService();
        restarted.init();

        assertTrue(restarted.isActive());
        assertEquals(Level.DEBUG, LogManager.getRootLogger().getLevel());
        InOrder order = Mockito.inOrder(squidConfigController, privilegedService);
        order.verify(squidConfigController).updateSquidConfig();
        order.verify(privilegedService).applyDebug("squid", true);
        verify(privilegedService).applyDebug("unbound", true);
        verify(privilegedService).applyDebug("tls-forwarder", true);
        verify(privilegedService).applyDebug("quic-proxy", true);
    }

    @Test
    void activationReappliesPersistedDebugFlags() throws Exception {
        when(debugSettings.isEnabled(DeveloperDebugSettings.SQUID)).thenReturn(true);
        stubSuccessfulActivation();

        service.activate(KEY);

        verify(squidConfigController).updateSquidConfig();
        verify(privilegedService).applyDebug("squid", true);
    }

    @Test
    void teardownResetsIcapserverLogLevelToInfo() throws Exception {
        when(debugSettings.isEnabled(DeveloperDebugSettings.ICAPSERVER)).thenReturn(true);
        stubSuccessfulActivation();
        service.activate(KEY);
        assertEquals(Level.DEBUG, LogManager.getRootLogger().getLevel());

        service.deactivate();

        assertEquals(Level.INFO, LogManager.getRootLogger().getLevel());
        verify(debugSettings).clear();
        verify(privilegedService).teardown();
    }
}
