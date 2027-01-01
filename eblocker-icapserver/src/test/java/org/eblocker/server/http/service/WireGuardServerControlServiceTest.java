package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.system.LoggingProcess;
import org.eblocker.server.common.system.ScriptRunner;
import org.eblocker.server.http.model.WireGuardStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardServerControlServiceTest {

    private static final String COMMAND = "wireguard-server-control";
    private static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    @TempDir
    Path tempDir;

    private WireGuardServerControlService service(ScriptRunner scriptRunner) {
        return new WireGuardServerControlService(scriptRunner, new ObjectMapper(), COMMAND, tempDir);
    }

    @Test
    void lifecycleCommandsCheckSuccessfulExitCode() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(COMMAND, "init", "ipv4")).thenReturn(0);
        Mockito.when(scriptRunner.runScript(COMMAND, "start", "ipv4")).thenReturn(0);
        Mockito.when(scriptRunner.runScript(COMMAND, "stop")).thenReturn(0);
        Mockito.when(scriptRunner.runScript(COMMAND, "restart", "ipv4")).thenReturn(0);
        Mockito.when(scriptRunner.runScript(COMMAND, "init", "dual")).thenReturn(0);
        Mockito.when(scriptRunner.runScript(COMMAND, "start", "dual")).thenReturn(0);
        Mockito.when(scriptRunner.runScript(COMMAND, "restart", "dual")).thenReturn(0);
        Mockito.when(scriptRunner.runScript(COMMAND, "clear-private-key")).thenReturn(0);

        WireGuardServerControlService service = service(scriptRunner);
        service.init();
        service.start();
        service.init(true);
        service.start(true);
        service.stop();
        service.restart();
        service.restart(true);
        service.clearPrivateKey();

        Mockito.verify(scriptRunner).runScript(COMMAND, "init", "ipv4");
        Mockito.verify(scriptRunner).runScript(COMMAND, "start", "ipv4");
        Mockito.verify(scriptRunner).runScript(COMMAND, "init", "dual");
        Mockito.verify(scriptRunner).runScript(COMMAND, "start", "dual");
        Mockito.verify(scriptRunner).runScript(COMMAND, "stop");
        Mockito.verify(scriptRunner).runScript(COMMAND, "restart", "ipv4");
        Mockito.verify(scriptRunner).runScript(COMMAND, "restart", "dual");
        Mockito.verify(scriptRunner).runScript(COMMAND, "clear-private-key");
    }

    @Test
    void restoreUlaPrefixForBackupCallsImportUlaWithCanonicalPrefix() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(COMMAND, "import-ula", "fd12:3456:789a:1::/64")).thenReturn(0);

        service(scriptRunner).restoreUlaPrefixForBackup("FD12:3456:789A:1::/64");

        Mockito.verify(scriptRunner).runScript(COMMAND, "import-ula", "fd12:3456:789a:1::/64");
    }

    @Test
    void restoreUlaPrefixForBackupRejectsInvalidPrefixWithoutCallingHelper() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        assertThrows(IllegalArgumentException.class,
                () -> service(scriptRunner).restoreUlaPrefixForBackup("fc00::/64"));
        assertThrows(IllegalArgumentException.class,
                () -> service(scriptRunner).restoreUlaPrefixForBackup(null));
        Mockito.verifyNoInteractions(scriptRunner);
    }

    @Test
    void nonzeroExitCodeIsRejectedWithoutLeakingOutput() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(COMMAND, "start", "ipv4")).thenReturn(5);

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service(scriptRunner).start());
        assertTrue(exception.getMessage().contains("exit code 5"));
        assertFalse(exception.getMessage().contains(KEY));
    }

    @Test
    void ioFailureIsNotSilentlyIgnored() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(COMMAND, "restart", "ipv4")).thenThrow(new IOException("test"));

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service(scriptRunner).restart());
        assertTrue(exception.getMessage().contains("Could not run WireGuard command restart"));
    }

    @Test
    void statusParsesSecretFreeTelemetryAndPreflightFlags() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        LoggingProcess process = Mockito.mock(LoggingProcess.class);
        Mockito.when(scriptRunner.startScript(COMMAND, "status-json")).thenReturn(process);
        Mockito.when(process.waitFor()).thenReturn(0);
        Mockito.when(process.pollStdout()).thenReturn(
                "{\"iface\":\"wg0\",\"service\":\"active\",\"wg\":\"up\",\"peers\":1,\"error\":\"\","
                        + "\"moduleAvailable\":true,\"toolsAvailable\":true,"
                        + "\"peerTelemetry\":[{\"publicKey\":\"" + KEY + "\","
                        + "\"latestHandshakeEpochSeconds\":1725000000,\"rxBytes\":1234,\"txBytes\":5678}]}",
                null);

        WireGuardStatus status = service(scriptRunner).getStatus();
        assertEquals("wg0", status.getIface());
        assertEquals("active", status.getService());
        assertEquals("up", status.getWg());
        assertEquals(1, status.getPeers());
        assertTrue(status.isModuleAvailable());
        assertTrue(status.isToolsAvailable());
        assertEquals(1, status.getPeerTelemetry().size());
        assertEquals(KEY, status.getPeerTelemetry().get(0).getPublicKey());
        assertEquals(1725000000L, status.getPeerTelemetry().get(0).getLatestHandshakeEpochSeconds());
        assertEquals(1234L, status.getPeerTelemetry().get(0).getRxBytes());
        assertEquals(5678L, status.getPeerTelemetry().get(0).getTxBytes());
    }

    @Test
    void statusParsesUlaPrefixAndEnsureUlaReturnsCanonicalPrefix() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        LoggingProcess statusProcess = Mockito.mock(LoggingProcess.class);
        Mockito.when(scriptRunner.startScript(COMMAND, "status-json")).thenReturn(statusProcess);
        Mockito.when(statusProcess.waitFor()).thenReturn(0);
        Mockito.when(statusProcess.pollStdout()).thenReturn(
                "{\"iface\":\"wg0\",\"service\":\"inactive\",\"wg\":\"down\",\"peers\":0,"
                        + "\"error\":\"\",\"ula\":\"fd12:3456:789a:1::/64\","
                        + "\"moduleAvailable\":true,\"toolsAvailable\":true,\"peerTelemetry\":[]}",
                null);
        WireGuardStatus status = service(scriptRunner).getStatus();
        assertEquals("fd12:3456:789a:1::/64", status.getUla());

        LoggingProcess ensureProcess = Mockito.mock(LoggingProcess.class);
        Mockito.when(scriptRunner.startScript(COMMAND, "ensure-ula")).thenReturn(ensureProcess);
        Mockito.when(ensureProcess.waitFor()).thenReturn(0);
        Mockito.when(ensureProcess.pollStdout()).thenReturn("FD12:3456:789A:1::/64", null);
        assertEquals("fd12:3456:789a:1::/64", service(scriptRunner).ensureUla());

        LoggingProcess ulaProcess = Mockito.mock(LoggingProcess.class);
        Mockito.when(scriptRunner.startScript(COMMAND, "ula")).thenReturn(ulaProcess);
        Mockito.when(ulaProcess.waitFor()).thenReturn(0);
        Mockito.when(ulaProcess.pollStdout()).thenReturn("fd12:3456:789a:1::/64", null);
        assertEquals("fd12:3456:789a:1::/64", service(scriptRunner).getUlaPrefix());
    }

    @Test
    void invalidEnsureUlaAndInactiveLookupFailSafely() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        LoggingProcess invalid = Mockito.mock(LoggingProcess.class);
        Mockito.when(scriptRunner.startScript(COMMAND, "ensure-ula")).thenReturn(invalid);
        Mockito.when(invalid.waitFor()).thenReturn(0);
        Mockito.when(invalid.pollStdout()).thenReturn("fc00::/64", null);
        assertThrows(IllegalStateException.class, () -> service(scriptRunner).ensureUla());

        LoggingProcess absent = Mockito.mock(LoggingProcess.class);
        Mockito.when(scriptRunner.startScript(COMMAND, "ula")).thenReturn(absent);
        Mockito.when(absent.waitFor()).thenReturn(4);
        Mockito.when(absent.pollStdout()).thenReturn(null);
        assertNull(service(scriptRunner).getUlaPrefix());

        LoggingProcess invalidLookup = Mockito.mock(LoggingProcess.class);
        Mockito.when(scriptRunner.startScript(COMMAND, "ula")).thenReturn(invalidLookup);
        Mockito.when(invalidLookup.waitFor()).thenReturn(8);
        Mockito.when(invalidLookup.pollStdout()).thenReturn(null);
        assertThrows(IllegalArgumentException.class, () -> service(scriptRunner).getUlaPrefix());

        LoggingProcess failed = Mockito.mock(LoggingProcess.class);
        Mockito.when(scriptRunner.startScript(COMMAND, "ula")).thenReturn(failed);
        Mockito.when(failed.waitFor()).thenReturn(2);
        Mockito.when(failed.pollStdout()).thenReturn(null);
        assertThrows(IllegalStateException.class, () -> service(scriptRunner).getUlaPrefix());
    }

    @Test
    void publicKeyReturnsValidatedWireGuardKey() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        LoggingProcess process = Mockito.mock(LoggingProcess.class);
        Mockito.when(scriptRunner.startScript(COMMAND, "public-key")).thenReturn(process);
        Mockito.when(process.waitFor()).thenReturn(0);
        Mockito.when(process.pollStdout()).thenReturn("unrelated", KEY, null);

        assertEquals(KEY, service(scriptRunner).getPublicKey());
    }

    @Test
    void missingPublicKeyFailsSafely() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        LoggingProcess process = Mockito.mock(LoggingProcess.class);
        Mockito.when(scriptRunner.startScript(COMMAND, "public-key")).thenReturn(process);
        Mockito.when(process.waitFor()).thenReturn(0);
        Mockito.when(process.pollStdout()).thenReturn(null);

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service(scriptRunner).getPublicKey());
        assertFalse(exception.getMessage().contains(KEY));
    }

    @Test
    void interruptedOutputCommandStopsRunningProcess() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        LoggingProcess process = Mockito.mock(LoggingProcess.class);
        Mockito.when(scriptRunner.startScript(COMMAND, "status-json")).thenReturn(process);
        Mockito.when(process.waitFor()).thenThrow(new InterruptedException());
        Mockito.when(process.isAlive()).thenReturn(true);

        try {
            IllegalStateException exception = assertThrows(IllegalStateException.class,
                    () -> service(scriptRunner).getStatus());
            assertTrue(exception.getMessage().contains("Interrupted"));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        Mockito.verify(scriptRunner).stopScript(process);
    }

    @Test
    void exportAndRestoreKeyUseSecureTransferFileAndDeleteIt() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(Mockito.eq(COMMAND), Mockito.eq("export-private-key"),
                Mockito.anyString())).thenAnswer(invocation -> {
            Path file = Path.of(invocation.getArgument(2, String.class));
            assertEquals(tempDir.toAbsolutePath().normalize(), file.getParent());
            assertTrue(file.getFileName().toString().startsWith("eblocker-wireguard-server-key-"));
            assertEquals(Set.of(java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                    java.nio.file.attribute.PosixFilePermission.OWNER_WRITE),
                    Files.getPosixFilePermissions(file));
            Files.writeString(file, KEY + "\n", StandardCharsets.US_ASCII);
            return 0;
        });

        WireGuardServerControlService service = service(scriptRunner);
        assertEquals(KEY, service.exportPrivateKeyForBackup());
        try (java.util.stream.Stream<Path> files = Files.list(tempDir)) {
            assertTrue(files.noneMatch(path -> path.getFileName().toString().startsWith("eblocker-wireguard-server-key-")));
        }

        Mockito.when(scriptRunner.runScript(Mockito.eq(COMMAND), Mockito.eq("import-private-key"),
                Mockito.anyString())).thenAnswer(invocation -> {
            Path file = Path.of(invocation.getArgument(2, String.class));
            assertEquals(KEY, Files.readString(file, StandardCharsets.US_ASCII).trim());
            return 0;
        });
        service.restorePrivateKeyForBackup(KEY);
        Mockito.verify(scriptRunner).runScript(Mockito.eq(COMMAND), Mockito.eq("import-private-key"),
                Mockito.anyString());
        try (java.util.stream.Stream<Path> files = Files.list(tempDir)) {
            assertTrue(files.noneMatch(path -> path.getFileName().toString().startsWith("eblocker-wireguard-server-key-")));
        }
    }

    @Test
    void restoreNullKeyClearsIdentity() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(COMMAND, "clear-private-key")).thenReturn(0);
        service(scriptRunner).restorePrivateKeyForBackup(null);
        Mockito.verify(scriptRunner).runScript(COMMAND, "clear-private-key");
    }

    @Test
    void exportEmptyKeyReturnsNull() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(Mockito.eq(COMMAND), Mockito.eq("export-private-key"),
                Mockito.anyString())).thenAnswer(invocation -> 0);
        assertNull(service(scriptRunner).exportPrivateKeyForBackup());
    }
}
