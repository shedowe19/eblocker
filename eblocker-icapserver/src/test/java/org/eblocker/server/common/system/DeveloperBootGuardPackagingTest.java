package org.eblocker.server.common.system;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DeveloperBootGuardPackagingTest {

    private static final String GUARD_UNIT =
            "eblocker-icapserver/src/main/package/systemd/eblocker-developer-guard.service";
    private static final String GUARD_SCRIPT =
            "eblocker-icapserver/src/main/package/scripts/developer_boot_guard";
    private static final String SHADOW_LOCK_SCRIPT =
            "eblocker-icapserver/src/main/package/scripts/developer_shadow_lock";
    private static final String ROOT_LOCK_SCRIPT =
            "eblocker-icapserver/src/main/package/scripts/developer_root_lock";

    private static Path projectRoot() {
        Path current = Paths.get("").toAbsolutePath();
        for (Path path = current; path != null; path = path.getParent()) {
            if (Files.isRegularFile(path.resolve("eblocker-icapserver/pom.xml"))
                    && Files.isDirectory(path.resolve(".github/workflows"))) {
                return path;
            }
        }
        throw new IllegalStateException("Cannot locate project root from " + current);
    }

    private static String readProjectFile(String relativePath) throws IOException {
        return Files.readString(projectRoot().resolve(relativePath), StandardCharsets.UTF_8);
    }

    private static Map<String, Map<String, String>> sectionDirectives(String unit) {
        Map<String, Map<String, String>> sections = new LinkedHashMap<>();
        String current = null;
        for (String line : unit.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                continue;
            }
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                current = trimmed.substring(1, trimmed.length() - 1);
                sections.putIfAbsent(current, new LinkedHashMap<>());
                continue;
            }
            if (current != null) {
                int equals = trimmed.indexOf('=');
                if (equals > 0) {
                    sections.get(current).put(trimmed.substring(0, equals), trimmed.substring(equals + 1));
                }
            }
        }
        return sections;
    }

    @Test
    public void guardUnitRunsEarlyBeforeSshAndIsEnabledAtSysinit() throws IOException {
        Map<String, Map<String, String>> sections = sectionDirectives(readProjectFile(GUARD_UNIT));
        Map<String, String> unit = sections.get("Unit");
        Map<String, String> service = sections.get("Service");
        Map<String, String> install = sections.get("Install");
        assertTrue(unit != null && service != null && install != null);
        assertEquals("no", unit.get("DefaultDependencies"));
        assertTrue(unit.get("After").contains("local-fs.target"));
        assertTrue(unit.get("After").contains("systemd-remount-fs.service"));
        assertTrue(unit.get("Before").contains("sysinit.target"));
        assertTrue(unit.get("Before").contains("ssh.service"));
        assertTrue(unit.get("Before").contains("ssh.socket"));
        assertEquals("oneshot", service.get("Type"));
        assertEquals("/opt/eblocker-icap/scripts/developer_boot_guard", service.get("ExecStart"));
        assertFalse("yes".equals(service.get("RemainAfterExit")));
        assertEquals("sysinit.target", install.get("WantedBy"));
    }

    @Test
    public void guardScriptVerifiesOfflineAndFailsClosed() throws IOException {
        String script = readProjectFile(GUARD_SCRIPT);
        assertTrue(script.contains("activation.json"));
        assertTrue(script.contains("registration.properties"));
        assertTrue(script.contains("developer-signing-public.pem"));
        assertTrue(script.contains("\"openssl\", \"pkeyutl\", \"-verify\", \"-rawin\""));
        assertTrue(script.contains("developer_shadow_lock"));
        assertTrue(script.contains("disable --now ssh.service ssh.socket"));
        assertTrue(script.contains("10-eblocker-developer.conf"));
        assertTrue(script.contains("eblocker-developer/authorized_keys"));
        assertTrue(script.contains("/root/.ssh/authorized_keys"));
        assertTrue(script.contains("--root is not supported for the installed helper"));
        assertFalse(script.contains("passwd -l root"));
    }

    @Test
    public void guardScriptStopsWireGuardServerAndProviderRuntimeWhenInactive() throws IOException {
        String script = readProjectFile(GUARD_SCRIPT);
        assertTrue(script.contains("cleanup_wireguard_runtime"));
        assertTrue(script.contains("wg-quick@wg0.service"));
        assertTrue(script.contains("wg-quick@wg1.service"));
        assertTrue(script.contains("wireguard-provider-control down"));
        assertTrue(script.contains("ip link del dev wg0"));
        assertTrue(script.contains("ip link del dev wg1"));
        assertTrue(script.contains("/etc/wireguard/wg0.conf"));
        assertTrue(script.contains("/etc/wireguard/wg1.conf"));
        assertTrue(script.contains("eblocker-wireguard-provider-*.conf"));
        assertTrue(script.contains("eblocker-wireguard-peers-*.conf"));
        // Cleanup only runs in the invalid-activation lockdown branch.
        int validIndex = script.indexOf("Developer Mode activation is valid");
        int cleanupCall = script.indexOf("if ! cleanup_wireguard_runtime; then");
        assertTrue(validIndex > 0 && cleanupCall > validIndex);
    }

    @Test
    public void guardWireGuardCleanupRemovesRuntimeConfigsAndTransferFilesOffline() throws Exception {
        Path root = Files.createTempDirectory("developer-guard-wg-test");
        try {
            Path wgDir = root.resolve("etc/wireguard");
            Files.createDirectories(wgDir);
            Files.writeString(wgDir.resolve("wg0.conf"), "[Interface]\n", StandardCharsets.UTF_8);
            Files.writeString(wgDir.resolve("wg1.conf"), "[Interface]\n", StandardCharsets.UTF_8);
            Files.writeString(wgDir.resolve("wg0.key"), "secret", StandardCharsets.UTF_8);
            Files.writeString(wgDir.resolve("wg1.key"), "secret", StandardCharsets.UTF_8);
            Path tmpDir = root.resolve("opt/eblocker-icap/tmp");
            Files.createDirectories(tmpDir);
            Files.writeString(tmpDir.resolve("eblocker-wireguard-peers-test.conf"), "[Peer]\n", StandardCharsets.UTF_8);
            Files.writeString(tmpDir.resolve("eblocker-wireguard-provider-test.conf"), "[Peer]\n", StandardCharsets.UTF_8);
            String script = projectRoot().resolve(GUARD_SCRIPT).toString();
            String shell = "source <(sed -n '/^cleanup_wireguard_runtime()/,/^}/p' " + script + "); "
                    + "ROOT_DIR=\"$1\"; ROOT_PREFIX=\"$1\"; log() { :; }; cleanup_wireguard_runtime";
            ProcessResult result = run("bash", "-c", shell, "guardtest", root.toString());
            assertEquals(0, result.exitCode, result.output);
            assertFalse(Files.exists(wgDir.resolve("wg0.conf")));
            assertFalse(Files.exists(wgDir.resolve("wg1.conf")));
            assertTrue(Files.exists(wgDir.resolve("wg0.key")));
            assertTrue(Files.exists(wgDir.resolve("wg1.key")));
            assertFalse(Files.exists(tmpDir.resolve("eblocker-wireguard-peers-test.conf")));
            assertFalse(Files.exists(tmpDir.resolve("eblocker-wireguard-provider-test.conf")));
        } finally {
            try (var paths = Files.walk(root)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                    }
                });
            }
        }
    }

    @Test
    public void shadowLockRemovesHashAndRootLockUsesIt() throws IOException {
        String shadowLock = readProjectFile(SHADOW_LOCK_SCRIPT);
        assertTrue(shadowLock.contains("\"root\""));
        assertTrue(shadowLock.contains("$2=\"!\""));
        assertTrue(shadowLock.contains("/etc/shadow"));
        assertTrue(shadowLock.contains("/etc/shadow-"));
        assertTrue(shadowLock.contains("chmod --reference"));
        assertTrue(shadowLock.contains("mv -f"));
        assertFalse(shadowLock.contains("passwd -l root"));

        String rootLock = readProjectFile(ROOT_LOCK_SCRIPT);
        assertTrue(rootLock.contains("developer_shadow_lock"));
        assertTrue(rootLock.contains("systemd-run --quiet --wait --collect"));
        assertTrue(rootLock.contains("/root/.ssh/authorized_keys"));
        assertFalse(rootLock.contains("passwd -l root"));
    }

    @Test
    public void packagingEnablesGuardAndShipsRootOwnedPublicKey() throws IOException {
        String icapPostinst = readProjectFile("eblocker-icapserver/src/deb/control/postinst");
        assertTrue(icapPostinst.contains("systemctl enable eblocker-developer-guard.service"));
        String icapPostrm = readProjectFile("eblocker-icapserver/src/deb/control/postrm");
        assertTrue(icapPostrm.contains("systemctl disable eblocker-developer-guard.service"));
        String basePostinst = readProjectFile("eblocker-baseconfig/src/deb/control/postinst");
        assertTrue(basePostinst.contains("systemctl enable eblocker-developer-guard.service"));
        assertFalse(basePostinst.contains("disable --now eblocker-developer-guard"));
        assertTrue(basePostinst.contains("systemctl disable --now ssh.service ssh.socket"));

        String pom = readProjectFile("eblocker-icapserver/pom.xml");
        assertTrue(pom.contains("src/main/resources/developer/developer-signing-public.pem"));
        assertTrue(pom.contains("<prefix>/opt/eblocker-icap/scripts</prefix>"));
        assertTrue(pom.contains("<filemode>644</filemode>"));
    }

    private ProcessResult run(String... command) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        return new ProcessResult(exitCode, output);
    }

    private static class ProcessResult {
        final int exitCode;
        final String output;

        ProcessResult(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
    }
}
