package org.eblocker.server.common.system;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;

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
        assertTrue(script.contains("WG_IP6=\"${WG_DIR}/${WG_IF}.ip6\""));
        assertTrue(script.contains("ensure_ula"));
        assertTrue(script.contains("MTU = 1280"));
        assertTrue(script.contains("ensure-ula"));
        assertTrue(script.contains("cleanup_transfer_files"));
        assertTrue(script.contains("PEER_FILE=\"${1:-}\""));
        assertTrue(script.contains("trap 'rm -f \"${TMP_CONF:-}\" \"${TMP_STRIP:-}\" \"${PEER_FILE:-}\"' EXIT INT TERM"));
        assertTrue(script.contains("syncconf"));
        assertTrue(script.contains("$WG_QUICK_COMMAND\" strip \"$WG_CONF\""));
        assertTrue(script.contains("import-ula)"));
        assertTrue(script.contains("import_ula()"));
        assertTrue(script.contains("validate_ula_value \"$value\""));
    }

    @Test
    void helperScriptRemovesPeerTransferFileWhenApplyPeersFails() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-helper-apply-fail-test");
        Path script = projectRoot().resolve(
                "eblocker-icapserver/src/main/package/scripts/wireguard-server-control");
        try {
            Path peerFile = tempDir.resolve("eblocker-wireguard-peers-fail.conf");
            String psk = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
            Files.writeString(peerFile, "[Peer]\nPublicKey = AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\n"
                    + "PresharedKey = " + psk + "\nAllowedIPs = 10.13.13.2/32\n\n", StandardCharsets.UTF_8);
            String shell = "set -euo pipefail; source <(sed -n '1,/^MODE=/p' " + script + "); "
                    + "WG_DIR=\"$1\"; WG_TRANSFER_DIR=\"$1\"; WG_IF=wg0; WG_CONF=\"$1/wg0.conf\"; "
                    + "WG_PRIV=\"$1/wg0.key\"; WG_PUB=\"$1/wg0.pub\"; WG_IP6=\"$1/wg0.ip6\"; "
                    + "ensure_keys() { :; }; validate_transfer_file() { :; }; "
                    + "validate_peer_content() { :; }; write_conf_from_parts() { return 1; }; "
                    + "apply_peers \"$2\" ipv4";
            ProcessResult result = run("bash", "-c", shell, "wgtest",
                    tempDir.toString(), peerFile.toString());
            assertTrue(result.exitCode != 0, "forced apply-peers failure must fail");
            assertFalse(Files.exists(peerFile), "peer transfer file with PSK must be removed on failure");
            assertFalse(Files.exists(tempDir.resolve("wg0.conf")), "no partial wg0.conf must remain");
            try (var leftovers = Files.list(tempDir)) {
                assertEquals(0, leftovers.count(), "no temporary config or peer files must remain");
            }
            assertFalse(result.output.contains(psk), "helper output must not leak PSK");
        } finally {
            try (var files = Files.list(tempDir)) {
                for (Path file : files.toList()) {
                    Files.deleteIfExists(file);
                }
            }
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void helperScriptValidatesUlaPrefixFormat() throws Exception {
        Path script = projectRoot().resolve(
                "eblocker-icapserver/src/main/package/scripts/wireguard-server-control");
        String shell = "source <(sed -n '/^validate_ula_value()/,/^}/p' " + script + "); "
                + "for v in \"$@\"; do if validate_ula_value \"$v\"; then echo ok; else echo bad; fi; done";
        ProcessResult result = run("bash", "-c", shell, "wgtest",
                "fd12:3456:789a:1::/64",
                "fd00:1:2:3::/64",
                "fc00::/64",
                "fd12::/64",
                "fd12:3456:789a:1::/48",
                "FD12:3456:789a:1::/64",
                "fd12:3456:789a:1::1/64");
        assertEquals(0, result.exitCode, result.output);
        assertEquals("ok\nok\nbad\nbad\nbad\nbad\nbad\n", result.output.replace("\r\n", "\n"));
    }

    @Test
    void helperScriptGeneratesPersistentCanonicalUlaOnce() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-helper-ula-test");
        Path script = projectRoot().resolve(
                "eblocker-icapserver/src/main/package/scripts/wireguard-server-control");
        try {
            String shell = "set -euo pipefail; source <(sed -n '/^random_hex_byte()/,/^}/p; /^random_hextet()/,/^}/p; /^validate_ula_value()/,/^}/p; /^ula_prefix()/,/^}/p; /^ensure_ula()/,/^}/p' "
                    + script + "); "
                    + "WG_DIR=\"$1\"; WG_IF=wg0; WG_IP6=\"$1/wg0.ip6\"; "
                    + "first=\"$(ensure_ula)\"; second=\"$(ensure_ula)\"; "
                    + "stored=\"$(cat \"$WG_IP6\")\"; mode=\"$(stat -c '%a' \"$WG_IP6\")\"; "
                    + "printf '%s|%s|%s|%s\\n' \"$first\" \"$second\" \"$stored\" \"$mode\"";
            ProcessResult result = run("bash", "-c", shell, "wgtest", tempDir.toString());
            assertEquals(0, result.exitCode, result.output);
            String[] parts = result.output.trim().split("\\|");
            assertEquals(4, parts.length, result.output);
            assertTrue(parts[0].matches("^fd[0-9a-f]{2}(:([0-9a-f]{1,4})){3}::/64$"), parts[0]);
            assertEquals(parts[0], parts[1]);
            assertEquals(parts[0], parts[2]);
            assertEquals("600", parts[3]);
        } finally {
            Files.deleteIfExists(tempDir.resolve("wg0.ip6"));
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void helperScriptRendersIpv4AndDualStackInterfaceConfig() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-helper-conf-test");
        Path script = projectRoot().resolve(
                "eblocker-icapserver/src/main/package/scripts/wireguard-server-control");
        try {
            Path priv = tempDir.resolve("wg0.key");
            Path ip6 = tempDir.resolve("wg0.ip6");
            Path peers = tempDir.resolve("peers.conf");
            Files.writeString(priv, "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\n", StandardCharsets.US_ASCII);
            Files.writeString(ip6, "fd12:3456:789a:1::/64\n", StandardCharsets.US_ASCII);
            String key = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
            Files.writeString(peers, "[Peer]\nPublicKey = " + key + "\nPresharedKey = " + key
                    + "\nAllowedIPs = 10.13.13.2/32, fd12:3456:789a:1::2/128\n\n", StandardCharsets.UTF_8);
            String shell = "set -euo pipefail; source <(sed -n '/^validate_ula_value()/,/^}/p; /^ula_prefix()/,/^}/p; /^write_conf_from_parts()/,/^}/p' "
                    + script + "); "
                    + "WG_PRIV=\"$1/wg0.key\"; WG_IP6=\"$1/wg0.ip6\"; "
                    + "write_conf_from_parts dual \"$1/peers.conf\" \"$1/dual.conf\"; "
                    + "write_conf_from_parts ipv4 \"$1/peers.conf\" \"$1/ipv4.conf\"";
            ProcessResult result = run("bash", "-c", shell, "wgtest", tempDir.toString());
            assertEquals(0, result.exitCode, result.output);
            String dual = Files.readString(tempDir.resolve("dual.conf"));
            assertTrue(dual.contains("Address = 10.13.13.1/24, fd12:3456:789a:1::1/64\n"));
            assertTrue(dual.contains("ListenPort = 51820\nMTU = 1280\n"));
            assertTrue(dual.contains("PrivateKey = AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\n"));
            String ipv4 = Files.readString(tempDir.resolve("ipv4.conf"));
            String ipv4Interface = ipv4.substring(0, ipv4.indexOf("[Peer]"));
            assertTrue(ipv4Interface.contains("Address = 10.13.13.1/24\nListenPort = 51820\n"));
            assertFalse(ipv4Interface.contains("MTU ="));
            assertFalse(ipv4Interface.contains("fd12:3456"));
        } finally {
            try (var files = Files.list(tempDir)) {
                for (Path file : files.toList()) {
                    Files.deleteIfExists(file);
                }
            }
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void helperScriptValidatesDualStackPeerContent() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-helper-dual-test");
        try {
            String ula = "fd12:3456:789a:1::/64";
            String key = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
            String psk = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
            Path valid = tempDir.resolve("valid.conf");
            Files.writeString(valid, "[Peer]\nPublicKey = " + key + "\nPresharedKey = " + psk
                    + "\nAllowedIPs = 10.13.13.10/32, fd12:3456:789a:1::a/128\n", StandardCharsets.UTF_8);
            Path wrongHost = tempDir.resolve("wrong-host.conf");
            Files.writeString(wrongHost, "[Peer]\nPublicKey = " + key + "\nPresharedKey = " + psk
                    + "\nAllowedIPs = 10.13.13.10/32, fd12:3456:789a:1::10/128\n", StandardCharsets.UTF_8);
            Path wrongUla = tempDir.resolve("wrong-ula.conf");
            Files.writeString(wrongUla, "[Peer]\nPublicKey = " + key + "\nPresharedKey = " + psk
                    + "\nAllowedIPs = 10.13.13.10/32, fd00::a/128\n", StandardCharsets.UTF_8);
            assertTrue(runValidatePeerContent(valid, "dual", ula).exitCode == 0);
            ProcessResult wrongHostResult = runValidatePeerContent(wrongHost, "dual", ula);
            assertTrue(wrongHostResult.exitCode != 0);
            assertFalse(wrongHostResult.output.contains(key));
            assertTrue(runValidatePeerContent(wrongUla, "dual", ula).exitCode != 0);
            // IPv4 mode rejects dual-stack lines.
            assertTrue(runValidatePeerContent(valid, "ipv4", "").exitCode != 0);
        } finally {
            try (var files = Files.list(tempDir)) {
                for (Path file : files.toList()) {
                    Files.deleteIfExists(file);
                }
            }
            Files.deleteIfExists(tempDir);
        }
    }

    private ProcessResult runValidatePeerContent(Path peerFile, String mode, String ula) throws Exception {
        Path script = projectRoot().resolve(
                "eblocker-icapserver/src/main/package/scripts/wireguard-server-control");
        String shell = "source <(sed -n '/^validate_peer_content()/,/^}/p' " + script + "); "
                + "validate_peer_content \"$1\" \"$2\" \"$3\"";
        return run("bash", "-c", shell, "wgtest",
                peerFile.toString(), mode, ula);
    }

    @Test
    void helperScriptImportUlaWritesSecureFileAndRejectsInvalidOrCompressedForms() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-helper-import-ula-test");
        Path script = projectRoot().resolve(
                "eblocker-icapserver/src/main/package/scripts/wireguard-server-control");
        try {
            String shell = "set -euo pipefail; source <(sed -n '/^validate_ula_value()/,/^}/p; /^import_ula()/,/^}/p' "
                    + script + "); "
                    + "WG_DIR=\"$1\"; WG_IF=wg0; WG_IP6=\"$1/wg0.ip6\"; "
                    + "import_ula \"fd12:3456:789a:1::/64\"; "
                    + "stored=\"$(cat \"$WG_IP6\")\"; mode=\"$(stat -c '%a' \"$WG_IP6\")\"; "
                    + "left=\"$(find \"$1\" -maxdepth 1 -name '.wg0.ip6.*' | wc -l)\"; "
                    + "printf 'valid|%s|%s|%s\\n' \"$stored\" \"$mode\" \"$left\"; "
                    + "import_ula \"fd12:0:0:0::/64\"; "
                    + "printf 'zero|%s|%s\\n' \"$(cat \"$WG_IP6\")\" "
                    + "\"$(find \"$1\" -maxdepth 1 -name '.wg0.ip6.*' | wc -l)\"; "
                    + "for bad in \"fd12::/64\" \"fc00::/64\" "
                    + "\"FD12:3456:789A:1::/64\" \"fd12:3456:789a:1::1/64\"; do "
                    + "rc=0; import_ula \"$bad\" >/dev/null 2>&1 || rc=$?; "
                    + "printf 'bad|%s|%s\\n' \"$bad\" \"$rc\"; done; "
                    + "after=\"$(cat \"$WG_IP6\")\"; left2=\"$(find \"$1\" -maxdepth 1 -name '.wg0.ip6.*' | wc -l)\"; "
                    + "printf 'after|%s|%s\\n' \"$after\" \"$left2\"";
            ProcessResult result = run("bash", "-c", shell, "wgtest", tempDir.toString());
            assertEquals(0, result.exitCode, result.output);
            String out = result.output.replace("\r\n", "\n");
            String[] lines = out.trim().split("\n");
            assertEquals(7, lines.length, out);
            assertEquals("valid|fd12:3456:789a:1::/64|600|0", lines[0], out);
            assertEquals("zero|fd12:0:0:0::/64|0", lines[1], out);
            assertEquals("bad|fd12::/64|8", lines[2], out);
            assertEquals("bad|fc00::/64|8", lines[3], out);
            assertEquals("bad|FD12:3456:789A:1::/64|8", lines[4], out);
            assertEquals("bad|fd12:3456:789a:1::1/64|8", lines[5], out);
            assertEquals("after|fd12:0:0:0::/64|0", lines[6], out);
        } finally {
            try (var files = Files.list(tempDir)) {
                for (Path file : files.toList()) {
                    Files.deleteIfExists(file);
                }
            }
            Files.deleteIfExists(tempDir);
        }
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
    void helperScriptUsesWgSyncconfForPeerOnlyChangesWithoutRestart() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-helper-syncconf-test");
        try {
            String key = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
            String oldKey = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
            String psk = "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC=";
            String newKey = "DDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDD=";
            Files.writeString(tempDir.resolve("wg0.key"), key + "\n", StandardCharsets.UTF_8);
            Files.writeString(tempDir.resolve("wg0.conf"),
                    "[Interface]\nPrivateKey = " + key + "\nAddress = 10.13.13.1/24\nListenPort = 51820\n\n"
                            + "[Peer]\nPublicKey = " + oldKey + "\nPresharedKey = " + psk
                            + "\nAllowedIPs = 10.13.13.9/32\n\n", StandardCharsets.UTF_8);
            Path peerFile = tempDir.resolve("eblocker-wireguard-peers-sync.conf");
            Files.writeString(peerFile,
                    "[Peer]\nPublicKey = " + newKey + "\nPresharedKey = " + psk
                            + "\nAllowedIPs = 10.13.13.2/32\n\n", StandardCharsets.UTF_8);
            Path log = tempDir.resolve("commands.log");
            Path fakeSystemctl = tempDir.resolve("fake-systemctl");
            Files.writeString(fakeSystemctl, "#!/bin/sh\n"
                    + "if [ \"$1\" = \"is-active\" ]; then exit 0; fi\n"
                    + "echo \"systemctl $*\" >> \"" + log + "\"\nexit 0\n", StandardCharsets.UTF_8);
            Path fakeWg = tempDir.resolve("fake-wg");
            Files.writeString(fakeWg, "#!/bin/sh\n"
                    + "if [ \"$1\" = \"show\" ]; then exit 0; fi\n"
                    + "if [ \"$1\" = \"syncconf\" ]; then echo \"syncconf $2 $3\" >> \"" + log + "\"; exit 0; fi\n"
                    + "exit 2\n", StandardCharsets.UTF_8);
            Path fakeWgQuick = tempDir.resolve("fake-wg-quick");
            Files.writeString(fakeWgQuick, "#!/bin/sh\n"
                    + "if [ \"$1\" = \"strip\" ]; then cat \"$2\"; exit 0; fi\n"
                    + "exit 2\n", StandardCharsets.UTF_8);
            for (Path executable : new Path[]{fakeSystemctl, fakeWg, fakeWgQuick}) {
                Files.setPosixFilePermissions(executable,
                        PosixFilePermissions.fromString("rwx------"));
            }
            String script = projectRoot().resolve(
                    "eblocker-icapserver/src/main/package/scripts/wireguard-server-control").toString();
            String shell = "source <(sed -n '1,/^MODE=/p' " + script + "); "
                    + "WG_DIR=\"$1\"; WG_TRANSFER_DIR=\"$1\"; WG_IF=wg0; WG_CONF=\"$1/wg0.conf\"; "
                    + "WG_PRIV=\"$1/wg0.key\"; WG_PUB=\"$1/wg0.pub\"; WG_IP6=\"$1/wg0.ip6\"; "
                    + "WG_COMMAND=\"$1/fake-wg\"; WG_QUICK_COMMAND=\"$1/fake-wg-quick\"; "
                    + "SYSTEMCTL_COMMAND=\"$1/fake-systemctl\"; "
                    + "ensure_keys() { :; }; validate_transfer_file() { :; }; validate_peer_content() { :; }; "
                    + "apply_peers \"$2\" ipv4";
            ProcessResult result = run("bash", "-c", shell, "wgtest",
                    tempDir.toString(), peerFile.toString());
            assertEquals(0, result.exitCode, result.output);
            String commands = Files.readString(log, StandardCharsets.UTF_8);
            assertTrue(commands.contains("syncconf wg0 "), commands);
            assertFalse(commands.contains("systemctl restart"), commands);
            String conf = Files.readString(tempDir.resolve("wg0.conf"), StandardCharsets.UTF_8);
            assertTrue(conf.contains(newKey));
            assertFalse(conf.contains(oldKey));
            assertFalse(Files.exists(peerFile));
            try (var leftovers = Files.list(tempDir)) {
                assertFalse(leftovers.anyMatch(path -> path.getFileName().toString().contains(".sync.")));
            }
        } finally {
            try (var files = Files.list(tempDir)) {
                for (Path file : files.toList()) {
                    Files.deleteIfExists(file);
                }
            }
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void helperScriptRestartsInsteadOfSyncconfWhenInterfaceSectionChanges() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-helper-iface-change-test");
        try {
            String key = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
            String oldKey = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
            String psk = "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC=";
            String newKey = "DDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDD=";
            String ula = "fd12:3456:789a:1::/64";
            Files.writeString(tempDir.resolve("wg0.key"), key + "\n", StandardCharsets.UTF_8);
            Files.writeString(tempDir.resolve("wg0.ip6"), ula + "\n", StandardCharsets.UTF_8);
            Files.writeString(tempDir.resolve("wg0.conf"),
                    "[Interface]\nPrivateKey = " + key + "\nAddress = 10.13.13.1/24\nListenPort = 51820\n\n"
                            + "[Peer]\nPublicKey = " + oldKey + "\nPresharedKey = " + psk
                            + "\nAllowedIPs = 10.13.13.9/32\n\n", StandardCharsets.UTF_8);
            Path peerFile = tempDir.resolve("eblocker-wireguard-peers-mode.conf");
            Files.writeString(peerFile,
                    "[Peer]\nPublicKey = " + newKey + "\nPresharedKey = " + psk
                            + "\nAllowedIPs = 10.13.13.2/32, fd12:3456:789a:1::2/128\n\n",
                    StandardCharsets.UTF_8);
            Path log = tempDir.resolve("commands.log");
            Path fakeSystemctl = tempDir.resolve("fake-systemctl");
            Files.writeString(fakeSystemctl, "#!/bin/sh\n"
                    + "if [ \"$1\" = \"is-active\" ]; then exit 0; fi\n"
                    + "echo \"systemctl $*\" >> \"" + log + "\"\nexit 0\n", StandardCharsets.UTF_8);
            Path fakeWg = tempDir.resolve("fake-wg");
            Files.writeString(fakeWg, "#!/bin/sh\n"
                    + "if [ \"$1\" = \"show\" ]; then exit 0; fi\n"
                    + "if [ \"$1\" = \"syncconf\" ]; then echo \"syncconf $2 $3\" >> \"" + log + "\"; exit 0; fi\n"
                    + "exit 2\n", StandardCharsets.UTF_8);
            Path fakeWgQuick = tempDir.resolve("fake-wg-quick");
            Files.writeString(fakeWgQuick, "#!/bin/sh\n"
                    + "if [ \"$1\" = \"strip\" ]; then cat \"$2\"; exit 0; fi\n"
                    + "exit 2\n", StandardCharsets.UTF_8);
            for (Path executable : new Path[]{fakeSystemctl, fakeWg, fakeWgQuick}) {
                Files.setPosixFilePermissions(executable,
                        PosixFilePermissions.fromString("rwx------"));
            }
            String script = projectRoot().resolve(
                    "eblocker-icapserver/src/main/package/scripts/wireguard-server-control").toString();
            String shell = "source <(sed -n '1,/^MODE=/p' " + script + "); "
                    + "WG_DIR=\"$1\"; WG_TRANSFER_DIR=\"$1\"; WG_IF=wg0; WG_CONF=\"$1/wg0.conf\"; "
                    + "WG_PRIV=\"$1/wg0.key\"; WG_PUB=\"$1/wg0.pub\"; WG_IP6=\"$1/wg0.ip6\"; "
                    + "WG_COMMAND=\"$1/fake-wg\"; WG_QUICK_COMMAND=\"$1/fake-wg-quick\"; "
                    + "SYSTEMCTL_COMMAND=\"$1/fake-systemctl\"; "
                    + "ensure_keys() { :; }; validate_transfer_file() { :; }; validate_peer_content() { :; }; "
                    + "apply_peers \"$2\" dual";
            ProcessResult result = run("bash", "-c", shell, "wgtest",
                    tempDir.toString(), peerFile.toString());
            assertEquals(0, result.exitCode, result.output);
            String commands = Files.readString(log, StandardCharsets.UTF_8);
            assertTrue(commands.contains("systemctl restart"), commands);
            assertFalse(commands.contains("syncconf"), commands);
            String conf = Files.readString(tempDir.resolve("wg0.conf"), StandardCharsets.UTF_8);
            assertTrue(conf.contains("Address = 10.13.13.1/24, fd12:3456:789a:1::1/64"), conf);
            assertTrue(conf.contains("MTU = 1280"), conf);
            assertTrue(conf.contains("AllowedIPs = 10.13.13.2/32, fd12:3456:789a:1::2/128"), conf);
        } finally {
            try (var files = Files.list(tempDir)) {
                for (Path file : files.toList()) {
                    Files.deleteIfExists(file);
                }
            }
            Files.deleteIfExists(tempDir);
        }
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
