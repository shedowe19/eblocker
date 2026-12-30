package org.eblocker.server.common.developer;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.system.ScriptRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DeveloperPrivilegedServiceTest {

    private static final String TEST_KEY_LINE =
            "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl alice@laptop";

    @TempDir
    Path tempDir;

    private Path createFakeWrapper(Path dir) throws IOException {
        Path wrapper = dir.resolve("fake-script-wrapper");
        String logDir = dir.toString();
        String content = "#!/bin/bash\n"
                + "set -u\n"
                + "dir='" + logDir + "'\n"
                + "script=\"$1\"\n"
                + "shift\n"
                + "printf '%s\\n' \"$script\" > \"$dir/last_script\"\n"
                + ": > \"$dir/last_args\"\n"
                + "for a in \"$@\"; do printf '%s\\n' \"$a\" >> \"$dir/last_args\"; done\n"
                + "printf 'direct:%s %s\\n' \"$script\" \"$*\" >> \"$dir/sequence.log\"\n"
                + "cat > \"$dir/last_stdin\"\n"
                + "if [ -f \"$dir/$script.out\" ]; then cat \"$dir/$script.out\"; fi\n"
                + "if [ -f \"$dir/$script.err\" ]; then cat \"$dir/$script.err\" >&2; fi\n"
                + "if [ -f \"$dir/$script.exit\" ]; then exit \"$(cat \"$dir/$script.exit\")\"; fi\n"
                + "exit 0\n";
        Files.writeString(wrapper, content, StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(wrapper, PosixFilePermissions.fromString("rwx------"));
        return wrapper;
    }

    private DeveloperDebugSettings createSettings(Path dir) {
        return new DeveloperDebugSettings(dir.resolve("developer-state"));
    }

    private DeveloperPrivilegedService createService(ScriptRunner scriptRunner, Path dir, DeveloperDebugSettings settings)
            throws IOException {
        return new DeveloperPrivilegedService(scriptRunner, createFakeWrapper(dir).toString(), settings);
    }

    private static List<String> readLines(Path file) throws IOException {
        if (!Files.exists(file)) {
            return List.of();
        }
        return Files.readAllLines(file, StandardCharsets.UTF_8);
    }

    private static void clearInvocationLog(Path dir) throws IOException {
        Files.deleteIfExists(dir.resolve("last_script"));
        Files.deleteIfExists(dir.resolve("last_args"));
        Files.deleteIfExists(dir.resolve("last_stdin"));
    }

    private static boolean wasInvoked(Path dir) {
        return Files.exists(dir.resolve("last_script"));
    }

    private static void appendLine(Path file, String line) {
        try {
            Files.writeString(file, line + "\n", StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static void stubRun(ScriptRunner runner, Path sequenceFile, String name, String... args) throws Exception {
        String line = "runner:" + name + (args.length == 0 ? "" : " " + String.join(" ", args));
        org.mockito.stubbing.Answer<Integer> answer = invocation -> {
            appendLine(sequenceFile, line);
            return 0;
        };
        switch (args.length) {
            case 0:
                Mockito.when(runner.runScript(name)).thenAnswer(answer);
                break;
            case 1:
                Mockito.when(runner.runScript(name, args[0])).thenAnswer(answer);
                break;
            case 2:
                Mockito.when(runner.runScript(name, args[0], args[1])).thenAnswer(answer);
                break;
            default:
                throw new IllegalArgumentException("unsupported arg count");
        }
    }

    // --- DeveloperDebugSettings ---------------------------------------------

    @Test
    void debugSettingsPersistWithRestrictedPermissions() throws IOException {
        Path stateDir = tempDir.resolve("state");
        DeveloperDebugSettings settings = new DeveloperDebugSettings(stateDir);

        assertFalse(settings.isEnabled("squid"));
        settings.setEnabled("squid", true);
        settings.setEnabled("tls-forwarder", true);
        assertTrue(settings.isEnabled("squid"));
        assertTrue(settings.isEnabled("tlsForwarder"));

        Path file = stateDir.resolve("debug.json");
        assertTrue(Files.exists(file));
        assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(file));
        assertEquals(PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(stateDir));

        Map<String, Boolean> stored = new ObjectMapper().readValue(Files.readString(file),
                new TypeReference<Map<String, Boolean>>() {
                });
        assertEquals(Boolean.TRUE, stored.get("squid"));
        assertEquals(Boolean.TRUE, stored.get("tlsForwarder"));
        assertFalse(stored.containsKey("tls-forwarder"));

        DeveloperDebugSettings reloaded = new DeveloperDebugSettings(stateDir);
        assertTrue(reloaded.isEnabled("squid"));
        assertTrue(reloaded.isEnabled("tlsForwarder"));
        assertFalse(reloaded.isEnabled("quic-proxy"));

        reloaded.setEnabled("squid", false);
        assertFalse(reloaded.isEnabled("squid"));
        assertFalse(new DeveloperDebugSettings(stateDir).isEnabled("squid"));
    }

    @Test
    void debugSettingsClearRemovesFileAndRejectsUnknownServices() throws IOException {
        Path stateDir = tempDir.resolve("state");
        DeveloperDebugSettings settings = new DeveloperDebugSettings(stateDir);
        settings.setEnabled("quicProxy", true);
        Path file = stateDir.resolve("debug.json");
        assertTrue(Files.exists(file));

        settings.clear();
        assertFalse(settings.isEnabled("quicProxy"));
        assertFalse(Files.exists(file));
        assertFalse(new DeveloperDebugSettings(stateDir).isEnabled("quicProxy"));

        assertFalse(settings.isEnabled("unknown"));
        assertThrows(IllegalArgumentException.class, () -> settings.setEnabled("unknown", true));
    }

    @Test
    void debugSettingsAreThreadSafe() throws Exception {
        Path stateDir = tempDir.resolve("state");
        DeveloperDebugSettings settings = new DeveloperDebugSettings(stateDir);
        String[] services = {"icapserver", "squid", "unbound", "tlsForwarder", "quicProxy"};
        Thread[] threads = new Thread[services.length];
        for (int i = 0; i < services.length; i++) {
            String service = services[i];
            threads[i] = new Thread(() -> {
                for (int n = 0; n < 20; n++) {
                    settings.setEnabled(service, true);
                    assertTrue(settings.isEnabled(service));
                }
            });
        }
        for (Thread t : threads) {
            t.start();
        }
        for (Thread t : threads) {
            t.join();
        }
        DeveloperDebugSettings reloaded = new DeveloperDebugSettings(stateDir);
        for (String service : services) {
            assertTrue(reloaded.isEnabled(service), service);
        }
    }

    // --- Root password -------------------------------------------------------

    @Test
    void setRootPasswordPassesPasswordViaStdinAndClearsArray() throws IOException {
        ScriptRunner runner = Mockito.mock(ScriptRunner.class);
        DeveloperPrivilegedService service = createService(runner, tempDir, createSettings(tempDir));

        char[] password = "S3cret!Pass".toCharArray();
        service.setRootPassword(password);

        assertArrayEquals(new char[password.length], password);
        assertEquals("developer_root_password", Files.readString(tempDir.resolve("last_script")).strip());
        assertTrue(readLines(tempDir.resolve("last_args")).isEmpty());
        assertEquals("S3cret!Pass\n", Files.readString(tempDir.resolve("last_stdin")));
        Mockito.verifyNoInteractions(runner);
    }

    @Test
    void setRootPasswordRejectsInvalidValuesBeforeCallingWrapperAndClearsArray() throws IOException {
        ScriptRunner runner = Mockito.mock(ScriptRunner.class);
        DeveloperPrivilegedService service = createService(runner, tempDir, createSettings(tempDir));

        for (String invalid : List.of("short", "abcdefgh:ij", "abcdefgh\nij", "abcdefgh\tij", "")) {
            clearInvocationLog(tempDir);
            char[] password = invalid.toCharArray();
            assertThrows(IllegalArgumentException.class, () -> service.setRootPassword(password), invalid);
            assertArrayEquals(new char[password.length], password);
            assertFalse(wasInvoked(tempDir), "wrapper must not be called for invalid password");
        }
        Mockito.verifyNoInteractions(runner);
    }

    // --- SSH / root lock via ScriptRunner ------------------------------------

    @Test
    void enableDisableSshAndLockRootUseExactScriptCalls() throws Exception {
        ScriptRunner runner = Mockito.mock(ScriptRunner.class);
        Mockito.when(runner.runScript("developer_ssh", "enable")).thenReturn(0);
        Mockito.when(runner.runScript("developer_ssh", "disable")).thenReturn(0);
        Mockito.when(runner.runScript("developer_root_lock")).thenReturn(0);
        DeveloperPrivilegedService service = createService(runner, tempDir, createSettings(tempDir));

        service.enableSsh();
        service.disableSsh();
        service.lockRoot();

        Mockito.verify(runner).runScript("developer_ssh", "enable");
        Mockito.verify(runner).runScript("developer_ssh", "disable");
        Mockito.verify(runner).runScript("developer_root_lock");
        Mockito.verifyNoMoreInteractions(runner);
    }

    @Test
    void failedScriptExitCodesAreReportedAsIllegalState() throws Exception {
        ScriptRunner runner = Mockito.mock(ScriptRunner.class);
        Mockito.when(runner.runScript("developer_ssh", "enable")).thenReturn(1);
        Mockito.when(runner.runScript("developer_root_lock")).thenReturn(2);
        DeveloperPrivilegedService service = createService(runner, tempDir, createSettings(tempDir));

        assertThrows(IllegalStateException.class, service::enableSsh);
        assertThrows(IllegalStateException.class, service::lockRoot);
    }

    @Test
    void sshStatusQueriesViaDeveloperSshStatus() throws IOException {
        ScriptRunner runner = Mockito.mock(ScriptRunner.class);
        DeveloperPrivilegedService service = createService(runner, tempDir, createSettings(tempDir));
        Path out = tempDir.resolve("developer_ssh.out");
        Files.writeString(out, "enabled=1\nrunning=0\nlistening=1\nrootPasswordSet=1\n");

        assertTrue(service.isSshEnabled());
        assertTrue(service.isSshRunning());
        assertTrue(service.isRootPasswordSet());
        assertEquals(List.of("status"), readLines(tempDir.resolve("last_args")));

        Files.writeString(out, "enabled=0\nrunning=0\nlistening=0\nrootPasswordSet=0\n");
        assertFalse(service.isSshEnabled());
        assertFalse(service.isSshRunning());
        assertFalse(service.isRootPasswordSet());
        Mockito.verifyNoInteractions(runner);
    }

    // --- SSH keys ------------------------------------------------------------

    @Test
    void listSshKeysParsesTypeCommentFingerprintAndKey() throws IOException {
        ScriptRunner runner = Mockito.mock(ScriptRunner.class);
        DeveloperPrivilegedService service = createService(runner, tempDir, createSettings(tempDir));
        Files.writeString(tempDir.resolve("developer_ssh_keys.out"),
                TEST_KEY_LINE + "\n"
                        + "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl bob@desk\n");

        List<DeveloperSshKey> keys = service.listSshKeys();

        assertEquals(2, keys.size());
        DeveloperSshKey first = keys.get(0);
        assertEquals("ssh-ed25519", first.getType());
        assertEquals("alice@laptop", first.getComment());
        assertEquals(TEST_KEY_LINE, first.getKey());
        assertNotNull(first.getFingerprint());
        assertTrue(first.getFingerprint().startsWith("SHA256:"));
        assertEquals(first.getFingerprint(), keys.get(1).getFingerprint());
        assertEquals("bob@desk", keys.get(1).getComment());
        assertEquals(List.of("list"), readLines(tempDir.resolve("last_args")));
        Mockito.verifyNoInteractions(runner);
    }

    @Test
    void setSshKeysSendsValidatedLinesViaStdin() throws IOException {
        ScriptRunner runner = Mockito.mock(ScriptRunner.class);
        DeveloperPrivilegedService service = createService(runner, tempDir, createSettings(tempDir));

        service.setSshKeys(List.of(TEST_KEY_LINE, "  ssh-rsa AAAAB3NzaC1yc2EAAAADAQABAAABAQ==  carol@host  "));

        assertEquals("developer_ssh_keys", Files.readString(tempDir.resolve("last_script")).strip());
        assertEquals(List.of("set"), readLines(tempDir.resolve("last_args")));
        assertEquals(TEST_KEY_LINE + "\n"
                        + "ssh-rsa AAAAB3NzaC1yc2EAAAADAQABAAABAQ== carol@host\n",
                Files.readString(tempDir.resolve("last_stdin")));

        clearInvocationLog(tempDir);
        assertThrows(IllegalArgumentException.class,
                () -> service.setSshKeys(List.of("not-a-key")));
        assertFalse(wasInvoked(tempDir), "invalid keys must be rejected before invoking wrapper");

        clearInvocationLog(tempDir);
        service.setSshKeys(List.of());
        assertEquals(List.of("set"), readLines(tempDir.resolve("last_args")));
        assertEquals("", Files.readString(tempDir.resolve("last_stdin")));
    }

    // --- Logs / services / debug --------------------------------------------

    @Test
    void getLogsValidatesSourceClampsLinesAndCapsOutput() throws IOException {
        ScriptRunner runner = Mockito.mock(ScriptRunner.class);
        DeveloperPrivilegedService service = createService(runner, tempDir, createSettings(tempDir));
        Files.writeString(tempDir.resolve("developer_logs.out"), "line-1\nline-2\n");

        String logs = service.getLogs("icapserver", 10);
        assertEquals("line-1\nline-2\n", logs);
        assertEquals(List.of("icapserver", "50"), readLines(tempDir.resolve("last_args")));

        service.getLogs("journal", 99999);
        assertEquals(List.of("journal", "500"), readLines(tempDir.resolve("last_args")));

        clearInvocationLog(tempDir);
        assertThrows(IllegalArgumentException.class, () -> service.getLogs("system;id", 100));
        assertFalse(wasInvoked(tempDir), "invalid log source must be rejected before invoking wrapper");

        String big = "x".repeat(70000);
        Files.writeString(tempDir.resolve("developer_logs.out"), big);
        assertEquals(65536, service.getLogs("squid", 100).length());
        Mockito.verifyNoInteractions(runner);
    }

    @Test
    void getServicesParsesStatusOutput() throws IOException {
        ScriptRunner runner = Mockito.mock(ScriptRunner.class);
        DeveloperPrivilegedService service = createService(runner, tempDir, createSettings(tempDir));
        Files.writeString(tempDir.resolve("developer_services.out"),
                "icapserver\tactive\trunning\t3\n"
                        + "squid\tinactive\tdead\t0\n");

        List<DeveloperServiceStatus> services = service.getServices();

        assertEquals(2, services.size());
        assertEquals("icapserver", services.get(0).getUnit());
        assertEquals("active", services.get(0).getActiveState());
        assertEquals("running", services.get(0).getSubState());
        assertEquals(3, services.get(0).getRestarts());
        assertEquals("squid", services.get(1).getUnit());
        assertEquals("inactive", services.get(1).getActiveState());
        assertEquals(List.of("status"), readLines(tempDir.resolve("last_args")));
        Mockito.verifyNoInteractions(runner);
    }

    @Test
    void restartServiceRejectsUnknownUnitBeforeRunnerCall() throws Exception {
        ScriptRunner runner = Mockito.mock(ScriptRunner.class);
        DeveloperPrivilegedService service = createService(runner, tempDir, createSettings(tempDir));

        assertThrows(IllegalArgumentException.class, () -> service.restartService("bad"));
        assertThrows(IllegalArgumentException.class, () -> service.restartService("../etc"));
        Mockito.verifyNoInteractions(runner);

        Mockito.when(runner.runScript("developer_services", "restart", "squid")).thenReturn(0);
        service.restartService("squid");
        Mockito.verify(runner).runScript("developer_services", "restart", "squid");

        Mockito.when(runner.runScript("developer_services", "restart", "icapserver")).thenReturn(1);
        assertThrows(IllegalStateException.class, () -> service.restartService("icapserver"));
    }

    @Test
    void applyDebugNormalizesServiceNamesAndRejectsUnsupportedServices() throws Exception {
        ScriptRunner runner = Mockito.mock(ScriptRunner.class);
        Mockito.when(runner.runScript(Mockito.eq("developer_debug"), Mockito.anyString(), Mockito.anyString()))
                .thenReturn(0);
        DeveloperPrivilegedService service = createService(runner, tempDir, createSettings(tempDir));

        service.applyDebug("squid", true);
        service.applyDebug("unbound", false);
        service.applyDebug("tlsForwarder", true);
        service.applyDebug("quicProxy", false);
        service.applyDebug("tls-forwarder", false);

        Mockito.verify(runner).runScript("developer_debug", "squid", "on");
        Mockito.verify(runner).runScript("developer_debug", "unbound", "off");
        Mockito.verify(runner).runScript("developer_debug", "tls-forwarder", "on");
        Mockito.verify(runner).runScript("developer_debug", "quic-proxy", "off");
        Mockito.verify(runner).runScript("developer_debug", "tls-forwarder", "off");
        Mockito.verifyNoMoreInteractions(runner);

        ScriptRunner freshRunner = Mockito.mock(ScriptRunner.class);
        DeveloperPrivilegedService freshService = createService(freshRunner, tempDir, createSettings(tempDir));
        assertThrows(IllegalArgumentException.class, () -> freshService.applyDebug("icapserver", true));
        assertThrows(IllegalArgumentException.class, () -> freshService.applyDebug("other", true));
        Mockito.verifyNoInteractions(freshRunner);
    }

    // --- Diagnostics ---------------------------------------------------------

    @Test
    void runDiagValidatesArgumentsAndReturnsOutput() throws IOException {
        ScriptRunner runner = Mockito.mock(ScriptRunner.class);
        DeveloperPrivilegedService service = createService(runner, tempDir, createSettings(tempDir));
        Files.writeString(tempDir.resolve("developer_diag.out"), "PING-OUTPUT\n");

        assertEquals("PING-OUTPUT\n", service.runDiag("ping", "example.com"));
        assertEquals(List.of("ping", "example.com"), readLines(tempDir.resolve("last_args")));

        service.runDiag("traceroute", "192.168.1.1");
        assertEquals(List.of("traceroute", "192.168.1.1"), readLines(tempDir.resolve("last_args")));

        clearInvocationLog(tempDir);
        for (String host : List.of("x; id", "-f", "a".repeat(254), "", "bad_host")) {
            assertThrows(IllegalArgumentException.class, () -> service.runDiag("ping", host), host);
        }
        assertThrows(IllegalArgumentException.class, () -> service.runDiag("dns", "example.com"));
        assertFalse(wasInvoked(tempDir), "invalid diagnostics input must be rejected before invoking wrapper");

        Files.writeString(tempDir.resolve("developer_diag.exit"), "1");
        Files.writeString(tempDir.resolve("developer_diag.out"), "");
        assertThrows(IllegalStateException.class, () -> service.runDiag("ping", "example.com"));
        Mockito.verifyNoInteractions(runner);
    }

    // --- Teardown ------------------------------------------------------------

    @Test
    void teardownDisablesSshLocksRootRemovesKeysTurnsOffDebugAndClearsSettings() throws Exception {
        ScriptRunner runner = Mockito.mock(ScriptRunner.class);
        Path sequenceFile = tempDir.resolve("sequence.log");
        stubRun(runner, sequenceFile, "developer_ssh", "disable");
        stubRun(runner, sequenceFile, "developer_root_lock");
        stubRun(runner, sequenceFile, "developer_debug", "squid", "off");
        stubRun(runner, sequenceFile, "developer_debug", "unbound", "off");
        stubRun(runner, sequenceFile, "developer_debug", "tls-forwarder", "off");
        stubRun(runner, sequenceFile, "developer_debug", "quic-proxy", "off");

        DeveloperDebugSettings settings = createSettings(tempDir);
        settings.setEnabled("squid", true);
        settings.setEnabled("tlsForwarder", true);
        DeveloperPrivilegedService service = createService(runner, tempDir, settings);

        service.teardown();

        assertEquals(List.of(
                        "runner:developer_ssh disable",
                        "runner:developer_root_lock",
                        "direct:developer_ssh_keys set",
                        "runner:developer_debug squid off",
                        "runner:developer_debug unbound off",
                        "runner:developer_debug tls-forwarder off",
                        "runner:developer_debug quic-proxy off"),
                readLines(sequenceFile));
        assertEquals(List.of("set"), readLines(tempDir.resolve("last_args")));
        assertEquals("", Files.readString(tempDir.resolve("last_stdin")));
        assertFalse(settings.isEnabled("squid"));
        assertFalse(settings.isEnabled("tlsForwarder"));
        assertFalse(Files.exists(tempDir.resolve("developer-state").resolve("debug.json")));
    }

    @Test
    void teardownContinuesOnCommandFailuresAndStillClearsSettings() throws Exception {
        ScriptRunner runner = Mockito.mock(ScriptRunner.class);
        Mockito.when(runner.runScript(Mockito.anyString(), Mockito.any(String[].class)))
                .thenThrow(new IOException("boom"));
        DeveloperDebugSettings settings = createSettings(tempDir);
        settings.setEnabled("squid", true);
        DeveloperPrivilegedService service = createService(runner, tempDir, settings);

        service.teardown();

        assertFalse(settings.isEnabled("squid"));
        assertTrue(wasInvoked(tempDir), "key removal should still be attempted");
        assertEquals(List.of("set"), readLines(tempDir.resolve("last_args")));
    }

    @Test
    void developerSshKeyRejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class, () -> DeveloperSshKey.fromLine(""));
        assertThrows(IllegalArgumentException.class, () -> DeveloperSshKey.fromLine("not-a-key"));
        assertThrows(IllegalArgumentException.class, () -> DeveloperSshKey.fromLine("ssh-dss AAAA comment"));
        assertThrows(IllegalArgumentException.class, () -> DeveloperSshKey.fromLine("ssh-ed25519 !!!notbase64!!! comment"));
        assertThrows(IllegalArgumentException.class,
                () -> DeveloperSshKey.fromLine("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl bad\u0001comment"));

        DeveloperSshKey key = DeveloperSshKey.fromLine(TEST_KEY_LINE);
        assertEquals("ssh-ed25519", key.getType());
        assertEquals("alice@laptop", key.getComment());
        assertEquals(TEST_KEY_LINE, key.getKey());
        assertTrue(key.getFingerprint().startsWith("SHA256:"));
        assertFalse(key.getFingerprint().contains("="));
    }
}
