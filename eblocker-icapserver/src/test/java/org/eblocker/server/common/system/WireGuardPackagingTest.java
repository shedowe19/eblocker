package org.eblocker.server.common.system;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardPackagingTest {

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

    @Test
    void debControlDependsOnWireGuardTools() throws IOException {
        String control = readProjectFile("eblocker-icapserver/src/deb/control/control");
        assertTrue(control.contains("openvpn, wireguard-tools"));
    }

    @Test
    void systemdUnitAllowsWireGuardConfigDirectoryAndPostinstCreatesIt() throws IOException {
        String service = readProjectFile("eblocker-icapserver/src/main/package/systemd/icapserver.service");
        String readWritePaths = service.lines()
                .filter(line -> line.startsWith("ReadWritePaths="))
                .findFirst().orElse("");
        assertTrue(readWritePaths.contains(" /etc/wireguard"));
        assertTrue(service.contains("ProtectSystem=strict"));
        String postinst = readProjectFile("eblocker-icapserver/src/deb/control/postinst");
        assertTrue(postinst.contains("install -d -m 700 -o root -g root /etc/wireguard"));
    }

    @Test
    void factoryResetStopsWipesWireGuardRuntimeAndKeys() throws IOException {
        String script = readProjectFile("eblocker-icapserver/src/main/package/scripts/factory_reset");
        assertTrue(script.contains("wireguard-server-control clear-private-key"));
        assertTrue(script.contains("rm -f /etc/wireguard/wg0.conf /etc/wireguard/wg0.key /etc/wireguard/wg0.pub /etc/wireguard/wg0.ip6"));
        assertTrue(script.contains("rm -rf /opt/eblocker-icap/developer"));
    }

    @Test
    void helperScriptHasSecurityGuardsAndNoKeyLogging() throws IOException {
        String script = readProjectFile("eblocker-icapserver/src/main/package/scripts/wireguard-server-control");
        assertTrue(script.contains("WG_TRANSFER_DIR=\"/opt/eblocker-icap/tmp\""));
        assertTrue(script.contains("validate_transfer_file"));
        assertTrue(script.contains("validate_peer_content"));
        assertTrue(script.contains("link_count"));
        assertTrue(script.contains("icapd"));
        assertTrue(script.contains("MAX_TRANSFER_FILE_SIZE"));
        assertTrue(script.contains("status_json"));
        assertTrue(script.contains("\"moduleAvailable\":%s"));
        assertTrue(script.contains("\"toolsAvailable\":%s"));
        assertTrue(script.contains("clear-private-key"));
        assertTrue(script.contains("cleanup_failed_start"));
        assertTrue(script.contains("if ! \"$SYSTEMCTL_COMMAND\" start \"$WG_SERVICE\""));
        assertTrue(script.contains("if ! \"$SYSTEMCTL_COMMAND\" restart \"$WG_SERVICE\""));
        assertTrue(script.contains("if ! \"$SYSTEMCTL_COMMAND\" stop \"$WG_SERVICE\""));
        assertTrue(script.contains("stop_server || stop_status=$?"));
        assertTrue(script.contains("eblocker-wireguard-peers-"));
        assertTrue(script.contains("eblocker-wireguard-server-key-"));
        assertTrue(script.contains("[[ \"$middle\" == *\"/\"* ]]"));
        assertTrue(script.contains("*..*"));
        assertFalse(script.contains("set -x"));
        assertFalse(script.contains("/tmp/eblocker-wireguard-peers-"));
        assertFalse(script.contains("cat \"$WG_PRIV\" >&2"));
        assertFalse(script.contains("echo \"$PRIVATE_KEY\""));
    }

    @Test
    void helperScriptRejectsParentTraversalAndEmbeddedSlashTransferPaths() throws Exception {
        Path script = projectRoot().resolve(
                "eblocker-icapserver/src/main/package/scripts/wireguard-server-control");
        String shell = "source <(sed -n '/^validate_transfer_file()/,/^}/p' " + script + "); "
                + "WG_TRANSFER_DIR=/opt/eblocker-icap/tmp; MAX_TRANSFER_FILE_SIZE=262144; "
                + "for p in \"$@\"; do validate_transfer_file \"$p\" peer test 2>/dev/null; echo \"$?\"; done";
        ProcessResult result = run("bash", "-c", shell, "wgtest",
                "/opt/eblocker-icap/tmp/eblocker-wireguard-peers-../evil.conf",
                "/opt/eblocker-icap/tmp/eblocker-wireguard-peers-a/b.conf",
                "/opt/eblocker-icap/tmp/../tmp/eblocker-wireguard-peers-x.conf",
                "/tmp/eblocker-wireguard-peers-x.conf");
        assertEquals(0, result.exitCode, result.output);
        assertEquals("2\n2\n2\n2\n", result.output.replace("\r\n", "\n"));
    }

    @Test
    void helperScriptPassesBashSyntaxCheck() throws Exception {
        Path script = projectRoot().resolve(
                "eblocker-icapserver/src/main/package/scripts/wireguard-server-control");
        ProcessResult result = run("bash", "-n", script.toString());
        assertEquals(0, result.exitCode, result.output);
    }

    @Test
    void helperScriptRejectsInvalidPeerContentAndNonCanonicalLines() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-helper-test");
        try {
            Path peerFile = tempDir.resolve("eblocker-wireguard-peers-test.conf");
            Files.writeString(peerFile, "[Interface]\nPrivateKey = leak\n", StandardCharsets.UTF_8);
            ProcessResult result = run("bash", "-c",
                    "source <(sed -n '/^validate_peer_content()/,/^}/p' "
                            + projectRoot().resolve("eblocker-icapserver/src/main/package/scripts/wireguard-server-control")
                            + "); validate_peer_content " + peerFile);
            assertTrue(result.exitCode != 0, "invalid peer content must be rejected");
            assertFalse(result.output.contains("leak"), "script must not echo peer content");
        } finally {
            Files.deleteIfExists(tempDir.resolve("eblocker-wireguard-peers-test.conf"));
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void pomIncludesZxingForQrCodes() throws IOException {
        String pom = readProjectFile("eblocker-icapserver/pom.xml");
        assertTrue(pom.contains("<artifactId>core</artifactId>"));
        assertTrue(pom.contains("<artifactId>javase</artifactId>"));
        assertTrue(pom.contains("<version>3.5.3</version>"));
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
