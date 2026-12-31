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
        Mockito.when(scriptRunner.runScript(COMMAND, "init")).thenReturn(0);
        Mockito.when(scriptRunner.runScript(COMMAND, "start")).thenReturn(0);
        Mockito.when(scriptRunner.runScript(COMMAND, "stop")).thenReturn(0);
        Mockito.when(scriptRunner.runScript(COMMAND, "restart")).thenReturn(0);
        Mockito.when(scriptRunner.runScript(COMMAND, "clear-private-key")).thenReturn(0);

        WireGuardServerControlService service = service(scriptRunner);
        service.init();
        service.start();
        service.stop();
        service.restart();
        service.clearPrivateKey();

        Mockito.verify(scriptRunner).runScript(COMMAND, "init");
        Mockito.verify(scriptRunner).runScript(COMMAND, "start");
        Mockito.verify(scriptRunner).runScript(COMMAND, "stop");
        Mockito.verify(scriptRunner).runScript(COMMAND, "restart");
        Mockito.verify(scriptRunner).runScript(COMMAND, "clear-private-key");
    }

    @Test
    void nonzeroExitCodeIsRejectedWithoutLeakingOutput() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(COMMAND, "start")).thenReturn(5);

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service(scriptRunner).start());
        assertTrue(exception.getMessage().contains("exit code 5"));
        assertFalse(exception.getMessage().contains(KEY));
    }

    @Test
    void ioFailureIsNotSilentlyIgnored() throws Exception {
        ScriptRunner scriptRunner = Mockito.mock(ScriptRunner.class);
        Mockito.when(scriptRunner.runScript(COMMAND, "restart")).thenThrow(new IOException("test"));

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
