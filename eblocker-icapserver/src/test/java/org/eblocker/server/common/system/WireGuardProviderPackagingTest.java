package org.eblocker.server.common.system;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardProviderPackagingTest {

    private static final String PRIVATE_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PUBLIC_KEY = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
    private static final String PEER_KEY = "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC=";
    private static final String PSK = "DDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDD=";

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

    private static Path script(String name) {
        return projectRoot().resolve("eblocker-icapserver/src/main/package/scripts/" + name);
    }

    private static String readProjectFile(String relativePath) throws IOException {
        return Files.readString(projectRoot().resolve(relativePath), StandardCharsets.UTF_8);
    }

    private static final class Result {
        final int exitCode;
        final String output;

        Result(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
    }

    private static Result run(String... command) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new Result(process.waitFor(), output);
    }

    @Test
    void providerHelperHasSecurityGuardsAndNoKeyLogging() throws IOException {
        String helper = readProjectFile("eblocker-icapserver/src/main/package/scripts/wireguard-provider-control");
        assertTrue(helper.contains("WG_IF=\"wg1\""));
        assertTrue(helper.contains("WG_DIR=\"/etc/wireguard\""));
        assertTrue(helper.contains("WG_CONF=\"${WG_DIR}/${WG_IF}.conf\""));
        assertTrue(helper.contains("WG_TRANSFER_DIR=\"/opt/eblocker-icap/tmp\""));
        assertTrue(helper.contains("validate_transfer_file"));
        assertTrue(helper.contains("link_count"));
        assertTrue(helper.contains("icapd"));
        assertTrue(helper.contains("MAX_TRANSFER_FILE_SIZE"));
        assertTrue(helper.contains("build_wg_conf"));
        assertTrue(helper.contains("validate_ipv4_host_cidr"));
        assertTrue(helper.contains("apply_wg1_sysctls"));
        assertTrue(helper.contains("status_json"));
        assertTrue(helper.contains("genkey_provider"));
        assertTrue(helper.contains("syncconf"));
        assertTrue(helper.contains("cleanup_failed_up"));
        assertTrue(helper.contains("remove_interface"));
        assertTrue(helper.contains("accept_ra autoconf use_tempaddr"));
        assertFalse(helper.contains("set -x"));
        assertFalse(helper.contains("wg-quick"));
        assertFalse(helper.contains("cat \"$WG_PRIV\" >&2"));
        assertFalse(helper.contains("echo \"$PRIVATE_KEY\""));
        assertFalse(helper.contains("showconf"));
        assertFalse(helper.contains("/tmp/eblocker-wireguard-provider"));
    }

    @Test
    void providerScriptsPassBashSyntaxCheck() throws Exception {
        for (String name : new String[]{"wireguard-provider-control", "wireguard_provider_routes",
                "vpn_policy_reconfigure", "factory_reset", "squid_reconfigure"}) {
            Result result = run("bash", "-n", script(name).toString());
            assertEquals(0, result.exitCode, name + ": " + result.output);
        }
        Result perl = run("perl", "-c", script("apply_firewall_configuration").toString());
        assertEquals(0, perl.exitCode, "apply_firewall_configuration: " + perl.output);
    }

    @Test
    void factoryResetWipesProviderRuntimeAndConfig() throws IOException {
        String script = readProjectFile("eblocker-icapserver/src/main/package/scripts/factory_reset");
        assertTrue(script.contains("wireguard-provider-control delete"));
        assertTrue(script.contains("rm -f /etc/wireguard/wg1.conf"));
        assertTrue(script.contains("eblocker-wireguard-provider-*.conf"));
        assertTrue(script.contains("eblocker-wireguard-provider-key-*.key"));
        assertTrue(script.contains("rm -f /etc/squid/wireguard-provider-*.acl"));
    }

    @Test
    void squidReconfigureCopiesVpnAndProviderAclsIntoEtcSquid() throws Exception {
        String script = readProjectFile("eblocker-icapserver/src/main/package/scripts/squid_reconfigure");
        assertTrue(script.contains("wireguard-provider-*.acl"));
        assertTrue(script.contains("vpn*.acl"));
        assertTrue(script.contains("copy_vpn_acls"));
        Path tempDir = Files.createTempDirectory("squid-reconfigure-copy-test");
        try {
            Path src = Files.createDirectory(tempDir.resolve("openvpn"));
            Path dst = Files.createDirectory(tempDir.resolve("etc-squid"));
            Files.writeString(src.resolve("vpn-2.acl"), "10.0.0.2/32\n", StandardCharsets.UTF_8);
            Files.writeString(src.resolve("wireguard-provider-3.acl"), "10.0.0.3/32\n", StandardCharsets.UTF_8);
            Files.writeString(src.resolve("unrelated.txt"), "ignore\n", StandardCharsets.UTF_8);
            // Root-owned stale copies left behind by a switch/disable.
            Files.writeString(dst.resolve("wireguard-provider-2.acl"), "10.0.0.22/32\n", StandardCharsets.UTF_8);
            Files.writeString(dst.resolve("wireguard-provider-9.acl"), "10.0.0.29/32\n", StandardCharsets.UTF_8);
            Files.writeString(dst.resolve("vpn-1.acl"), "10.0.0.21/32\n", StandardCharsets.UTF_8);
            Files.writeString(dst.resolve("squid.conf"), "# keep\n", StandardCharsets.UTF_8);
            String shell = "source <(sed -n '/^copy_vpn_acls()/,/^}/p' " + script("squid_reconfigure") + "); "
                    + "VPN_ACL_SRC=\"$1\"; VPN_ACL_DST=\"$2\"; copy_vpn_acls";
            Result result = run("bash", "-c", shell, "wgtest", src.toString(), dst.toString());
            assertEquals(0, result.exitCode, result.output);
            assertTrue(Files.exists(dst.resolve("vpn-2.acl")));
            assertTrue(Files.exists(dst.resolve("wireguard-provider-3.acl")));
            assertFalse(Files.exists(dst.resolve("unrelated.txt")));
            assertFalse(Files.exists(dst.resolve("wireguard-provider-2.acl")));
            assertFalse(Files.exists(dst.resolve("wireguard-provider-9.acl")));
            assertFalse(Files.exists(dst.resolve("vpn-1.acl")));
            assertTrue(Files.exists(dst.resolve("squid.conf")));
            assertEquals("10.0.0.3/32\n",
                    Files.readString(dst.resolve("wireguard-provider-3.acl"), StandardCharsets.UTF_8));
        } finally {
            for (String name : new String[]{"openvpn/vpn-2.acl", "openvpn/wireguard-provider-3.acl",
                    "openvpn/unrelated.txt", "etc-squid/vpn-2.acl", "etc-squid/wireguard-provider-3.acl",
                    "etc-squid/wireguard-provider-2.acl", "etc-squid/wireguard-provider-9.acl",
                    "etc-squid/vpn-1.acl", "etc-squid/squid.conf"}) {
                Files.deleteIfExists(tempDir.resolve(name));
            }
            Files.deleteIfExists(tempDir.resolve("openvpn"));
            Files.deleteIfExists(tempDir.resolve("etc-squid"));
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void squidReconfigureKeepsInstalledAclsWhenSourceIsMissingOrListingFails() throws Exception {
        String script = readProjectFile("eblocker-icapserver/src/main/package/scripts/squid_reconfigure");
        Path tempDir = Files.createTempDirectory("squid-reconfigure-unavailable-test");
        try {
            Path dst = Files.createDirectory(tempDir.resolve("etc-squid"));
            Files.writeString(dst.resolve("vpn-1.acl"), "10.0.0.21/32\n", StandardCharsets.UTF_8);
            Files.writeString(dst.resolve("wireguard-provider-2.acl"), "10.0.0.22/32\n", StandardCharsets.UTF_8);
            Files.writeString(dst.resolve("squid.conf"), "# keep\n", StandardCharsets.UTF_8);
            String shell = "source <(sed -n '/^copy_vpn_acls()/,/^}/p' " + script("squid_reconfigure") + "); "
                    + "VPN_ACL_SRC=\"$1\"; VPN_ACL_DST=\"$2\"; copy_vpn_acls";

            Path missingSrc = tempDir.resolve("missing-openvpn");
            Result missing = run("bash", "-c", shell, "wgtest", missingSrc.toString(), dst.toString());
            assertNotEquals(0, missing.exitCode, missing.output);
            assertTrue(Files.exists(dst.resolve("vpn-1.acl")));
            assertTrue(Files.exists(dst.resolve("wireguard-provider-2.acl")));
            assertEquals("10.0.0.21/32\n", Files.readString(dst.resolve("vpn-1.acl"), StandardCharsets.UTF_8));
            assertEquals("10.0.0.22/32\n",
                    Files.readString(dst.resolve("wireguard-provider-2.acl"), StandardCharsets.UTF_8));

            Path fileAsSrc = tempDir.resolve("not-a-directory");
            Files.writeString(fileAsSrc, "not a dir\n", StandardCharsets.UTF_8);
            Result notDir = run("bash", "-c", shell, "wgtest", fileAsSrc.toString(), dst.toString());
            assertNotEquals(0, notDir.exitCode, notDir.output);
            assertTrue(Files.exists(dst.resolve("vpn-1.acl")));
            assertTrue(Files.exists(dst.resolve("wireguard-provider-2.acl")));

            Path src = Files.createDirectory(tempDir.resolve("openvpn"));
            Files.writeString(src.resolve("vpn-2.acl"), "10.0.0.12/32\n", StandardCharsets.UTF_8);
            Path bin = Files.createDirectory(tempDir.resolve("bin"));
            Path fakeFind = bin.resolve("find");
            Files.writeString(fakeFind, "#!/bin/bash\necho 'find failed' >&2\nexit 2\n", StandardCharsets.UTF_8);
            Files.setPosixFilePermissions(fakeFind, PosixFilePermissions.fromString("rwx------"));
            Result listFailed = run("env", "PATH=" + bin + ":" + System.getenv("PATH"),
                    "bash", "-c", shell, "wgtest", src.toString(), dst.toString());
            assertNotEquals(0, listFailed.exitCode, listFailed.output);
            assertTrue(Files.exists(dst.resolve("vpn-1.acl")));
            assertTrue(Files.exists(dst.resolve("wireguard-provider-2.acl")));
            assertFalse(Files.exists(dst.resolve("vpn-2.acl")));
            assertEquals("10.0.0.21/32\n", Files.readString(dst.resolve("vpn-1.acl"), StandardCharsets.UTF_8));
        } finally {
            for (String name : new String[]{"etc-squid/vpn-1.acl", "etc-squid/wireguard-provider-2.acl",
                    "etc-squid/squid.conf", "etc-squid/vpn-2.acl", "not-a-directory",
                    "openvpn/vpn-2.acl", "bin/find"}) {
                Files.deleteIfExists(tempDir.resolve(name));
            }
            Files.deleteIfExists(tempDir.resolve("openvpn"));
            Files.deleteIfExists(tempDir.resolve("bin"));
            Files.deleteIfExists(tempDir.resolve("etc-squid"));
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void applyFirewallConfigurationHandlesProviderGuardChainDelta() throws Exception {
        Path tempDir = Files.createTempDirectory("fw-delta-apply-test");
        try {
            Path confDir = Files.createDirectory(tempDir.resolve("network"));
            Path fakeIptables = tempDir.resolve("iptables");
            Files.writeString(fakeIptables, "#!/bin/bash\n"
                    + "if [ \"$1\" = \"-t\" ] && [ \"$3\" = \"-S\" ]; then exit 0; fi\n"
                    + "echo \"$*\" >> \"$FAKE_IPT_LOG\"\n"
                    + "if [ \"$1\" = \"-t\" ] && [ \"$3\" = \"-N\" ]"
                    + " && [ \"$4\" = \"${FAKE_EXISTING_CHAIN:-}\" ]; then\n"
                    + "  exit 1\n"
                    + "fi\n"
                    + "exit 0\n", StandardCharsets.UTF_8);
            Files.setPosixFilePermissions(fakeIptables, PosixFilePermissions.fromString("rwx------"));
            Path fakeRestore = tempDir.resolve("iptables-restore");
            Files.writeString(fakeRestore, "#!/bin/bash\nexit 0\n", StandardCharsets.UTF_8);
            Files.setPosixFilePermissions(fakeRestore, PosixFilePermissions.fromString("rwx------"));
            Path applyScript = tempDir.resolve("apply_firewall_configuration");
            String source = readProjectFile("eblocker-icapserver/src/main/package/scripts/apply_firewall_configuration")
                    .replace("my $CONFDIR='/opt/eblocker-icap/network';", "my $CONFDIR='" + confDir + "';")
                    .replace("'/usr/sbin/iptables-restore'", "'" + fakeRestore + "'")
                    .replace("'/usr/sbin/iptables'", "'" + fakeIptables + "'")
                    .replace("'/usr/sbin/ip6tables-restore'", "'" + fakeRestore + "'")
                    .replace("'/usr/sbin/ip6tables'", "'" + fakeIptables + "'");
            Files.writeString(applyScript, source, StandardCharsets.UTF_8);
            Path log = tempDir.resolve("iptables.log");
            Path delta = confDir.resolve("firewall.conf.delta");

            Files.writeString(delta, "*filter\n"
                    + ":provider-guard -\n"
                    + "-I FORWARD 3 -j provider-guard\n"
                    + "-A provider-guard -s 10.0.17.7 -j DROP\n"
                    + "COMMIT\n", StandardCharsets.UTF_8);
            Result added = run("env", "FAKE_IPT_LOG=" + log, "perl", applyScript.toString(), "IPv4");
            assertEquals(0, added.exitCode, added.output);
            assertEquals("-t filter -N provider-guard\n"
                    + "-t filter -I FORWARD 3 -j provider-guard\n"
                    + "-t filter -A provider-guard -s 10.0.17.7 -j DROP\n",
                    Files.readString(log, StandardCharsets.UTF_8));

            // Retry after a failed partial apply: the chain already exists and is flushed first.
            Files.writeString(log, "", StandardCharsets.UTF_8);
            Result existing = run("env", "FAKE_IPT_LOG=" + log, "FAKE_EXISTING_CHAIN=provider-guard",
                    "perl", applyScript.toString(), "IPv4");
            assertEquals(0, existing.exitCode, existing.output);
            assertEquals("-t filter -N provider-guard\n"
                    + "-t filter -F provider-guard\n"
                    + "-t filter -I FORWARD 3 -j provider-guard\n"
                    + "-t filter -A provider-guard -s 10.0.17.7 -j DROP\n",
                    Files.readString(log, StandardCharsets.UTF_8));

            // Removal delta flushes and deletes the chain after the jump rule has been removed.
            Files.writeString(log, "", StandardCharsets.UTF_8);
            Files.writeString(delta, "*filter\n"
                    + "-D FORWARD 3\n"
                    + "-F provider-guard\n"
                    + "-X provider-guard\n"
                    + "COMMIT\n", StandardCharsets.UTF_8);
            Result removed = run("env", "FAKE_IPT_LOG=" + log, "perl", applyScript.toString(), "IPv4");
            assertEquals(0, removed.exitCode, removed.output);
            assertEquals("-t filter -D FORWARD 3\n"
                    + "-t filter -F provider-guard\n"
                    + "-t filter -X provider-guard\n",
                    Files.readString(log, StandardCharsets.UTF_8));

            // IPv6 uses the same delta applier code path with firewall.ip6.conf.delta.
            Files.writeString(log, "", StandardCharsets.UTF_8);
            Files.writeString(confDir.resolve("firewall.ip6.conf.delta"), "*filter\n"
                    + ":provider-guard -\n"
                    + "-I FORWARD 3 -j provider-guard\n"
                    + "-A provider-guard -s fd00::7 -j DROP\n"
                    + "COMMIT\n", StandardCharsets.UTF_8);
            Result ipv6 = run("env", "FAKE_IPT_LOG=" + log, "perl", applyScript.toString(), "IPv6");
            assertEquals(0, ipv6.exitCode, ipv6.output);
            assertEquals("-t filter -N provider-guard\n"
                    + "-t filter -I FORWARD 3 -j provider-guard\n"
                    + "-t filter -A provider-guard -s fd00::7 -j DROP\n",
                    Files.readString(log, StandardCharsets.UTF_8));
        } finally {
            for (String name : new String[]{"apply_firewall_configuration", "iptables.log", "iptables",
                    "iptables-restore", "network/firewall.conf.delta",
                    "network/firewall.ip6.conf.delta", "network"}) {
                Files.deleteIfExists(tempDir.resolve(name));
            }
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void applyFirewallConfigurationRetryAndRemovalAreIdempotentIncludingExistingJumps() throws Exception {
        Path tempDir = Files.createTempDirectory("fw-delta-stateful-test");
        try {
            Path confDir = Files.createDirectory(tempDir.resolve("network"));
            Path stateDir = Files.createDirectory(tempDir.resolve("iptables-state"));
            Path fakeIptables = tempDir.resolve("iptables");
            Files.writeString(fakeIptables, "#!/bin/bash\n"
                    + "table=\"\"\n"
                    + "while [ $# -gt 0 ]; do\n"
                    + "  case \"$1\" in\n"
                    + "    -t) table=\"$2\"; shift 2;;\n"
                    + "    *) break;;\n"
                    + "  esac\n"
                    + "done\n"
                    + "op=\"$1\"; shift || true\n"
                    + "base=\"$FAKE_IPT_STATE/$table\"\n"
                    + "mkdir -p \"$base\"\n"
                    + "case \"$op\" in\n"
                    + "  -N) if [ -d \"$base/$1\" ]; then exit 1; fi; mkdir \"$base/$1\"; : > \"$base/$1/rules\";;\n"
                    + "  -F) if [ ! -d \"$base/$1\" ]; then exit 1; fi; : > \"$base/$1/rules\";;\n"
                    + "  -X) chain=\"$1\"; if [ ! -d \"$base/$chain\" ]; then exit 1; fi;\n"
                    + "      if grep -R -E -- \"-j $chain( |$)\" \"$base\" --include=rules >/dev/null 2>&1; then exit 1; fi;\n"
                    + "      rm -rf \"$base/$chain\";;\n"
                    + "  -S) chain=\"${1:-}\";\n"
                    + "      if [ -n \"$chain\" ]; then\n"
                    + "        if [ ! -d \"$base/$chain\" ]; then exit 1; fi\n"
                    + "        while IFS= read -r r; do [ -n \"$r\" ] && echo \"-A $chain $r\"; done < \"$base/$chain/rules\"\n"
                    + "      else\n"
                    + "        for d in \"$base\"/*; do [ -d \"$d\" ] || continue; c=$(basename \"$d\");\n"
                    + "          while IFS= read -r r; do [ -n \"$r\" ] && echo \"-A $c $r\"; done < \"$d/rules\"\n"
                    + "        done\n"
                    + "      fi;;\n"
                    + "  -D) chain=\"$1\"; shift; f=\"$base/$chain/rules\"; if [ ! -d \"$base/$chain\" ]; then exit 1; fi;\n"
                    + "      if [ $# -eq 1 ] && [[ \"$1\" =~ ^[0-9]+$ ]]; then\n"
                    + "        total=$(wc -l < \"$f\"); if [ \"$1\" -lt 1 ] || [ \"$1\" -gt \"$total\" ]; then exit 1; fi;\n"
                    + "        sed -i \"${1}d\" \"$f\"\n"
                    + "      else\n"
                    + "        rule=\"$*\"; tmp=\"$f.tmp\"; found=0; : > \"$tmp\";\n"
                    + "        while IFS= read -r line; do\n"
                    + "          if [ \"$found\" -eq 0 ] && [ \"$line\" = \"$rule\" ]; then found=1; continue; fi;\n"
                    + "          echo \"$line\" >> \"$tmp\";\n"
                    + "        done < \"$f\"; mv \"$tmp\" \"$f\"; [ \"$found\" -eq 1 ] || exit 1\n"
                    + "      fi;;\n"
                    + "  -I) chain=\"$1\"; pos=\"$2\"; shift 2; rule=\"$*\"; f=\"$base/$chain/rules\";\n"
                    + "      if [ ! -d \"$base/$chain\" ]; then exit 1; fi; total=$(wc -l < \"$f\");\n"
                    + "      if [ \"$pos\" -gt $((total+1)) ]; then pos=$((total+1)); fi; tmp=\"$f.tmp\"; : > \"$tmp\"; i=0;\n"
                    + "      while IFS= read -r line || [ -n \"$line\" ]; do i=$((i+1));\n"
                    + "        if [ \"$i\" -eq \"$pos\" ]; then echo \"$rule\" >> \"$tmp\"; fi; echo \"$line\" >> \"$tmp\";\n"
                    + "      done < \"$f\"; if [ \"$pos\" -gt \"$total\" ]; then echo \"$rule\" >> \"$tmp\"; fi; mv \"$tmp\" \"$f\";;\n"
                    + "  -A) chain=\"$1\"; shift; if [ ! -d \"$base/$chain\" ]; then exit 1; fi; echo \"$*\" >> \"$base/$chain/rules\";;\n"
                    + "  *) exit 1;;\n"
                    + "esac\n", StandardCharsets.UTF_8);
            Files.setPosixFilePermissions(fakeIptables, PosixFilePermissions.fromString("rwx------"));
            Path fakeRestore = tempDir.resolve("iptables-restore");
            Files.writeString(fakeRestore, "#!/bin/bash\nexit 0\n", StandardCharsets.UTF_8);
            Files.setPosixFilePermissions(fakeRestore, PosixFilePermissions.fromString("rwx------"));
            Path applyScript = tempDir.resolve("apply_firewall_configuration");
            String source = readProjectFile("eblocker-icapserver/src/main/package/scripts/apply_firewall_configuration")
                    .replace("my $CONFDIR='/opt/eblocker-icap/network';", "my $CONFDIR='" + confDir + "';")
                    .replace("'/usr/sbin/iptables-restore'", "'" + fakeRestore + "'")
                    .replace("'/usr/sbin/iptables'", "'" + fakeIptables + "'")
                    .replace("'/usr/sbin/ip6tables-restore'", "'" + fakeRestore + "'")
                    .replace("'/usr/sbin/ip6tables'", "'" + fakeIptables + "'");
            Files.writeString(applyScript, source, StandardCharsets.UTF_8);
            Path filterDir = Files.createDirectories(stateDir.resolve("filter"));
            Path forwardDir = Files.createDirectory(filterDir.resolve("FORWARD"));
            Files.writeString(forwardDir.resolve("rules"), "-j provider-guard\n", StandardCharsets.UTF_8);
            Path guardDir = Files.createDirectory(filterDir.resolve("provider-guard"));
            Files.writeString(guardDir.resolve("rules"), "-s 10.10.0.7 -j DROP\n", StandardCharsets.UTF_8);
            Path delta = confDir.resolve("firewall.conf.delta");
            String addDelta = "*filter\n"
                    + ":provider-guard -\n"
                    + "-I FORWARD 1 -j provider-guard\n"
                    + "-A provider-guard -s 10.10.0.7 -j DROP\n"
                    + "COMMIT\n";
            Files.writeString(delta, addDelta, StandardCharsets.UTF_8);

            // Partial-apply retry: chain + jump + rule already exist; retry must leave exactly one of each.
            Result retry1 = run("env", "FAKE_IPT_STATE=" + stateDir, "perl", applyScript.toString(), "IPv4");
            assertEquals(0, retry1.exitCode, retry1.output);
            assertEquals("-j provider-guard\n", Files.readString(forwardDir.resolve("rules"), StandardCharsets.UTF_8));
            assertEquals("-s 10.10.0.7 -j DROP\n", Files.readString(guardDir.resolve("rules"), StandardCharsets.UTF_8));
            Result retry2 = run("env", "FAKE_IPT_STATE=" + stateDir, "perl", applyScript.toString(), "IPv4");
            assertEquals(0, retry2.exitCode, retry2.output);
            assertEquals("-j provider-guard\n", Files.readString(forwardDir.resolve("rules"), StandardCharsets.UTF_8));
            assertEquals("-s 10.10.0.7 -j DROP\n", Files.readString(guardDir.resolve("rules"), StandardCharsets.UTF_8));

            String removeDelta = "*filter\n"
                    + "-D FORWARD 1\n"
                    + "-F provider-guard\n"
                    + "-X provider-guard\n"
                    + "COMMIT\n";
            Files.writeString(delta, removeDelta, StandardCharsets.UTF_8);
            Result removed = run("env", "FAKE_IPT_STATE=" + stateDir, "perl", applyScript.toString(), "IPv4");
            assertEquals(0, removed.exitCode, removed.output);
            assertFalse(Files.exists(guardDir));
            assertEquals("", Files.readString(forwardDir.resolve("rules"), StandardCharsets.UTF_8));

            // Cleanup of a legacy duplicate jump: -X must remove remaining references before deleting.
            Files.createDirectory(guardDir);
            Files.writeString(guardDir.resolve("rules"), "-s 10.10.0.7 -j DROP\n", StandardCharsets.UTF_8);
            Files.writeString(forwardDir.resolve("rules"), "-j provider-guard\n-j provider-guard\n",
                    StandardCharsets.UTF_8);
            Result duplicateRemoved = run("env", "FAKE_IPT_STATE=" + stateDir,
                    "perl", applyScript.toString(), "IPv4");
            assertEquals(0, duplicateRemoved.exitCode, duplicateRemoved.output);
            assertFalse(Files.exists(guardDir));
            assertEquals("", Files.readString(forwardDir.resolve("rules"), StandardCharsets.UTF_8));
        } finally {
            for (String name : new String[]{"apply_firewall_configuration", "iptables", "iptables-restore",
                    "network/firewall.conf.delta", "network"}) {
                Files.deleteIfExists(tempDir.resolve(name));
            }
            Path filterDir = tempDir.resolve("iptables-state/filter");
            for (String name : new String[]{"provider-guard/rules", "FORWARD/rules"}) {
                Files.deleteIfExists(filterDir.resolve(name));
            }
            Files.deleteIfExists(filterDir.resolve("provider-guard"));
            Files.deleteIfExists(filterDir.resolve("FORWARD"));
            Files.deleteIfExists(filterDir);
            Files.deleteIfExists(tempDir.resolve("iptables-state"));
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void providerGuardTablePassesIptablesRestoreSyntaxCheckWhenAvailable() throws Exception {
        Path restore = Paths.get("/usr/sbin/iptables-restore");
        Assumptions.assumeTrue(Files.isExecutable(restore), "iptables-restore not installed");
        Path tempDir = Files.createTempDirectory("fw-restore-syntax-test");
        try {
            Path probe = tempDir.resolve("probe.conf");
            Files.writeString(probe, "*filter\nCOMMIT\n", StandardCharsets.UTF_8);
            Result probeResult = run(restore.toString(), "--test", probe.toString());
            Assumptions.assumeTrue(probeResult.exitCode == 0,
                    "iptables-restore --test not usable in this environment: " + probeResult.output);
            Path config = tempDir.resolve("firewall.conf");
            Files.writeString(config, "*filter\n"
                    + ":INPUT ACCEPT\n:FORWARD ACCEPT\n:OUTPUT ACCEPT\n"
                    + ":provider-guard -\n"
                    + "-I FORWARD 3 -j provider-guard\n"
                    + "-A provider-guard -s 10.0.17.7 -j DROP\n"
                    + "COMMIT\n", StandardCharsets.UTF_8);
            Result result = run(restore.toString(), "--test", config.toString());
            assertEquals(0, result.exitCode, result.output);
        } finally {
            Files.deleteIfExists(tempDir.resolve("probe.conf"));
            Files.deleteIfExists(tempDir.resolve("firewall.conf"));
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void helperRejectsMaliciousProviderIdBeforeInstallingCleanupTrap() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-provider-trap-test");
        try {
            Path transferDir = Files.createDirectories(tempDir.resolve("tmp"));
            Files.createDirectories(transferDir.resolve("eblocker-wireguard-provider-x"));
            Path sentinel = tempDir.resolve("victim.conf");
            Files.writeString(sentinel, "do-not-delete\n", StandardCharsets.UTF_8);
            String shell = "source <(sed -n '1,/^MODE=/p' " + script("wireguard-provider-control") + "); "
                    + "WG_TRANSFER_DIR=\"$1\"; WG_DIR=\"$2\"; rc=0; "
                    + "( up_provider 'x/../../victim' 7 1420 ) 2>/dev/null || rc=$?; echo \"rc=$rc\"";
            Result result = run("bash", "-c", shell, "wgtest", transferDir.toString(), tempDir.toString());
            assertEquals(0, result.exitCode, result.output);
            assertTrue(result.output.contains("rc=2"), result.output);
            assertTrue(Files.exists(sentinel), "malicious id must not trigger rm of a file outside the transfer dir");
        } finally {
            Files.deleteIfExists(tempDir.resolve("victim.conf"));
            Files.deleteIfExists(tempDir.resolve("tmp/eblocker-wireguard-provider-x"));
            Files.deleteIfExists(tempDir.resolve("tmp"));
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void vpnPolicyReconfigureCleansOnlyMatchingTablePrefix() throws IOException {
        String script = readProjectFile("eblocker-icapserver/src/main/package/scripts/vpn_policy_reconfigure");
        assertTrue(script.contains("${TABLE_NAME_PREFIX}[0-9]"));
        assertFalse(script.contains("openvpn[0-9]"));
    }

    @Test
    void configKeysArePresent() throws IOException {
        String config = readProjectFile("eblocker-icapserver/src/main/resources/configuration.properties");
        assertTrue(config.contains("wireguard.provider.command = wireguard-provider-control"));
        assertTrue(config.contains("wireguard.provider.routes.command = wireguard_provider_routes"));
        assertTrue(config.contains("vpn.iproute2.rttables.provider.prefix = wireguard"));
    }

    @Test
    void helperRejectsInvalidTransferPathsAndWrongOwner() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-provider-path-test");
        try {
            Path ownedFile = tempDir.resolve("eblocker-wireguard-provider-1.conf");
            Files.writeString(ownedFile, "[Interface]\n", StandardCharsets.UTF_8);
            String shell = "source <(sed -n '/^validate_transfer_file()/,/^}/p' " + script("wireguard-provider-control") + "); "
                    + "WG_TRANSFER_DIR=\"$1\"; MAX_TRANSFER_FILE_SIZE=262144; MAX_KEY_FILE_SIZE=1024; shift; "
                    + "for p in \"$@\"; do validate_transfer_file \"$p\" conf test 2>/dev/null; echo \"$?\"; done";
            Result result = run("bash", "-c", shell, "wgtest", tempDir.toString(),
                    tempDir + "/eblocker-wireguard-provider-../evil.conf",
                    tempDir + "/eblocker-wireguard-provider-a/b.conf",
                    "/tmp/eblocker-wireguard-provider-1.conf",
                    ownedFile.toString());
            assertEquals(0, result.exitCode, result.output);
            String[] lines = result.output.replace("\r\n", "\n").trim().split("\n");
            assertEquals("2", lines[0]);
            assertEquals("2", lines[1]);
            assertEquals("2", lines[2]);
            // ownedFile exists, regular, link count 1, but owner is not icapd in the test environment.
            assertEquals("6", lines[3]);
        } finally {
            Files.deleteIfExists(tempDir.resolve("eblocker-wireguard-provider-1.conf"));
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void helperValidatesIpv4CidrsAndCanonicalNetworkBits() throws Exception {
        String shell = "source <(sed -n '/^validate_ipv4_cidr()/,/^}/p' " + script("wireguard-provider-control") + "); "
                + "for cidr in \"$@\"; do if validate_ipv4_cidr \"$cidr\"; then echo ok; else echo bad; fi; done";
        Result result = run("bash", "-c", shell, "wgtest",
                "0.0.0.0/0", "10.0.0.0/8", "10.0.0.2/32", "192.168.1.0/24",
                "10.0.0.1/8", "10.0.0.0/33", "256.1.1.1/32", "010.0.0.0/8", "1.2.3/24");
        assertEquals(0, result.exitCode, result.output);
        assertEquals("ok\nok\nok\nok\nbad\nbad\nbad\nbad\nbad\n", result.output.replace("\r\n", "\n"));
    }

    @Test
    void helperBuildsWg1ConfWithoutAddressOrDnsAndRejectsInvalidPeers() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-provider-conf-test");
        try {
            Path valid = tempDir.resolve("valid.conf");
            Files.writeString(valid, "[Interface]\nPrivateKey = " + PRIVATE_KEY
                    + "\nAddress = 10.99.0.2/32\n\n[Peer]\nPublicKey = " + PEER_KEY
                    + "\nPresharedKey = " + PSK + "\nEndpoint = vpn.example.com:51820"
                    + "\nAllowedIPs = 0.0.0.0/0\nPersistentKeepalive = 25\n", StandardCharsets.UTF_8);
            Path invalid = tempDir.resolve("invalid.conf");
            Files.writeString(invalid, "[Interface]\nPrivateKey = " + PRIVATE_KEY
                    + "\nAddress = 10.99.0.2/32\n[Peer]\nEndpoint = a.example:51820\nAllowedIPs = 0.0.0.0/0\n",
                    StandardCharsets.UTF_8);
            Path out = tempDir.resolve("wg1.conf");
            String shell = "source <(sed -n '1,/^MODE=/p' " + script("wireguard-provider-control") + "); "
                    + "if build_wg_conf \"$1\" \"$3\"; then rc=0; else rc=$?; fi; "
                    + "printf 'ADDRS=%s\\n' \"${PARSED_ADDRESSES[*]:-}\"; exit $rc";
            Result ok = run("bash", "-c", shell, "wgtest", valid.toString(), "", out.toString());
            assertEquals(0, ok.exitCode, ok.output);
            String conf = Files.readString(out, StandardCharsets.UTF_8);
            assertTrue(conf.contains("[Interface]\nPrivateKey = " + PRIVATE_KEY + "\n"), conf);
            assertTrue(conf.contains("[Peer]\nPublicKey = " + PEER_KEY), conf);
            assertTrue(conf.contains("PresharedKey = " + PSK), conf);
            assertTrue(conf.contains("Endpoint = vpn.example.com:51820"), conf);
            assertTrue(conf.contains("AllowedIPs = 0.0.0.0/0"), conf);
            assertTrue(conf.contains("PersistentKeepalive = 25"), conf);
            assertFalse(conf.contains("Address ="), conf);
            assertFalse(conf.contains("DNS ="), conf);
            assertFalse(conf.contains("MTU ="), conf);
            assertFalse(conf.contains("ListenPort"), conf);
            assertTrue(ok.output.contains("ADDRS=10.99.0.2/32"), ok.output);
            assertFalse(ok.output.contains(PRIVATE_KEY));
            assertFalse(ok.output.contains(PSK));

            Result bad = run("bash", "-c", shell, "wgtest", invalid.toString(), "", out.toString());
            assertEquals(8, bad.exitCode, bad.output);
            assertFalse(bad.output.contains(PRIVATE_KEY));
            assertFalse(bad.output.contains(PEER_KEY));
        } finally {
            for (String name : new String[]{"valid.conf", "invalid.conf", "wg1.conf"}) {
                Files.deleteIfExists(tempDir.resolve(name));
            }
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void helperBuildsDualStackWg1ConfWithIpv6AddressAndAllowedIps() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-provider-dualstack-conf-test");
        try {
            Path valid = tempDir.resolve("valid.conf");
            Files.writeString(valid, "[Interface]\nPrivateKey = " + PRIVATE_KEY
                    + "\nAddress = 10.99.0.2/32, fd00::2/128\n\n[Peer]\nPublicKey = " + PEER_KEY
                    + "\nEndpoint = vpn.example.com:51820"
                    + "\nAllowedIPs = 0.0.0.0/0, ::/0\nPersistentKeepalive = 25\n", StandardCharsets.UTF_8);
            Path badPrefix = tempDir.resolve("bad-prefix.conf");
            Files.writeString(badPrefix, "[Interface]\nPrivateKey = " + PRIVATE_KEY
                    + "\nAddress = fd00::2/64\n\n[Peer]\nPublicKey = " + PEER_KEY
                    + "\nEndpoint = vpn.example.com:51820"
                    + "\nAllowedIPs = ::/0\nPersistentKeepalive = 25\n", StandardCharsets.UTF_8);
            Path out = tempDir.resolve("wg1.conf");
            String shell = "source <(sed -n '1,/^MODE=/p' " + script("wireguard-provider-control") + "); "
                    + "if build_wg_conf \"$1\" \"$3\"; then rc=0; else rc=$?; fi; "
                    + "printf 'ADDRS=%s\\n' \"${PARSED_ADDRESSES[*]:-}\"; exit $rc";
            Result ok = run("bash", "-c", shell, "wgtest", valid.toString(), "", out.toString());
            assertEquals(0, ok.exitCode, ok.output);
            String conf = Files.readString(out, StandardCharsets.UTF_8);
            assertTrue(conf.contains("AllowedIPs = 0.0.0.0/0, ::/0"), conf);
            assertTrue(ok.output.contains("ADDRS=10.99.0.2/32 fd00::2/128"), ok.output);
            assertFalse(ok.output.contains(PRIVATE_KEY));
            assertFalse(ok.output.contains(PEER_KEY));

            Result bad = run("bash", "-c", shell, "wgtest", badPrefix.toString(), "", out.toString());
            assertEquals(8, bad.exitCode, bad.output);
        } finally {
            for (String name : new String[]{"valid.conf", "bad-prefix.conf", "wg1.conf"}) {
                Files.deleteIfExists(tempDir.resolve(name));
            }
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void helperRejectsExpandedIpv6LoopbackAndUnspecifiedHostAddresses() throws Exception {
        String shell = "source <(sed -n '1,/^MODE=/p' " + script("wireguard-provider-control") + "); "
                + "for cidr in \"$@\"; do if validate_ipv6_host_cidr \"$cidr\"; then echo ok; else echo bad; fi; done";
        Result result = run("bash", "-c", shell, "wgtest",
                "fd00::2/128", "::/128", "::1/128",
                "0:0:0:0:0:0:0:1/128", "0:0:0:0:0:0:0:0/128", "2001:db8::1/64");
        assertEquals(0, result.exitCode, result.output);
        assertEquals("ok\nbad\nbad\nbad\nbad\nbad\n", result.output.replace("\r\n", "\n"));
    }

    @Test
    void helperUpFailureRemovesTransferFileAndLeavesNoConf() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-provider-up-fail-test");
        try {
            Path transfer = tempDir.resolve("eblocker-wireguard-provider-1.conf");
            Files.writeString(transfer, "[Interface]\nPrivateKey = " + PRIVATE_KEY + "\n", StandardCharsets.UTF_8);
            String shell = "source <(sed -n '1,/^MODE=/p' " + script("wireguard-provider-control") + "); "
                    + "WG_DIR=\"$1\"; WG_CONF=\"$1/wg1.conf\"; WG_TRANSFER_DIR=\"$1\"; "
                    + "validate_transfer_file() { :; }; ensure_tools() { :; }; build_wg_conf() { return 8; }; "
                    + "( up_provider 1 7 1420 ) 2>/dev/null || true; "
                    + "ls -A \"$1\" | sort";
            Result result = run("bash", "-c", shell, "wgtest", tempDir.toString());
            assertEquals(0, result.exitCode, result.output);
            assertFalse(Files.exists(transfer), "transfer file must be removed by cleanup trap");
            assertFalse(Files.exists(tempDir.resolve("wg1.conf")));
            assertTrue(result.output.trim().isEmpty(), "no temporary or transfer files must remain: " + result.output);
        } finally {
            Files.deleteIfExists(tempDir.resolve("eblocker-wireguard-provider-1.conf"));
            Files.deleteIfExists(tempDir.resolve("wg1.conf"));
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void helperGenkeyGeneratesAndDerivesWithoutPrintingSecrets() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-provider-genkey-test");
        try {
            Path fakeWg = tempDir.resolve("wg");
            Files.writeString(fakeWg, "#!/bin/bash\nif [ \"$1\" = \"genkey\" ]; then\n  echo '"
                    + PRIVATE_KEY + "'\nelse\n  cat >/dev/null\n  echo '" + PUBLIC_KEY + "'\nfi\n",
                    StandardCharsets.UTF_8);
            Files.setPosixFilePermissions(fakeWg, PosixFilePermissions.fromString("rwx------"));
            Path keyFile = tempDir.resolve("eblocker-wireguard-provider-key-test.key");
            Files.writeString(keyFile, "", StandardCharsets.UTF_8);
            String shell = "source <(sed -n '1,/^MODE=/p' " + script("wireguard-provider-control") + "); "
                    + "WG_COMMAND=\"$2/wg\"; validate_transfer_file() { :; }; ensure_tools() { :; }; "
                    + "genkey_provider \"$1\"";
            Result generated = run("bash", "-c", shell, "wgtest", keyFile.toString(), tempDir.toString());
            assertEquals(0, generated.exitCode, generated.output);
            assertTrue(generated.output.isEmpty(), generated.output);
            String lines = Files.readString(keyFile, StandardCharsets.UTF_8);
            assertEquals(PRIVATE_KEY, lines.split("\n")[0]);
            assertEquals(PUBLIC_KEY, lines.split("\n")[1]);
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(keyFile)));

            // Derive path: existing private key in file is kept and public key derived.
            Files.writeString(keyFile, PRIVATE_KEY + "\n", StandardCharsets.UTF_8);
            Result derived = run("bash", "-c", shell, "wgtest", keyFile.toString(), tempDir.toString());
            assertEquals(0, derived.exitCode, derived.output);
            assertFalse(derived.output.contains(PRIVATE_KEY));
            assertFalse(derived.output.contains(PUBLIC_KEY));
            String derivedLines = Files.readString(keyFile, StandardCharsets.UTF_8);
            assertTrue(derivedLines.startsWith(PRIVATE_KEY + "\n" + PUBLIC_KEY));
        } finally {
            for (String name : new String[]{"wg", "eblocker-wireguard-provider-key-test.key"}) {
                Files.deleteIfExists(tempDir.resolve(name));
            }
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void helperStatusJsonReportsOnlyPublicTelemetry() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-provider-status-test");
        try {
            Path fakeWg = tempDir.resolve("wg");
            Files.writeString(fakeWg, "#!/bin/bash\n"
                    + "case \"$3\" in\n"
                    + "  peers) echo '" + PEER_KEY + "' ;;\n"
                    + "  latest-handshakes) echo '" + PEER_KEY + " 1725000000' ;;\n"
                    + "  transfer) echo '" + PEER_KEY + " 1234 5678' ;;\n"
                    + "  *) exit 0 ;;\n"
                    + "esac\n", StandardCharsets.UTF_8);
            Files.setPosixFilePermissions(fakeWg, PosixFilePermissions.fromString("rwx------"));
            String shell = "source <(sed -n '1,/^MODE=/p' " + script("wireguard-provider-control") + "); "
                    + "WG_COMMAND=\"$1/wg\"; WG_IF=wg1; status_json";
            Result result = run("bash", "-c", shell, "wgtest", tempDir.toString());
            assertEquals(0, result.exitCode, result.output);
            assertTrue(result.output.contains("\"iface\":\"wg1\""), result.output);
            assertTrue(result.output.contains("\"wg\":\"up\""), result.output);
            assertTrue(result.output.contains("\"latestHandshakeEpochSeconds\":1725000000"), result.output);
            assertTrue(result.output.contains("\"rxBytes\":1234"), result.output);
            assertTrue(result.output.contains("\"txBytes\":5678"), result.output);
            assertFalse(result.output.contains(PRIVATE_KEY));
            assertFalse(result.output.contains(PSK));
        } finally {
            Files.deleteIfExists(tempDir.resolve("wg"));
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void providerRoutesScriptRejectsInvalidArgsAndSetsOnlyWireguardTable() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-provider-routes-test");
        try {
            Path fakeIp = tempDir.resolve("ip");
            // Fake iproute2 that emulates real iproute2 behavior: flushing a
            // table by name fails when the name is not registered in rt_tables.
            Files.writeString(fakeIp, "#!/bin/bash\n"
                    + "family=\"\"\n"
                    + "if [ \"$1\" = \"-4\" ] || [ \"$1\" = \"-6\" ]; then\n"
                    + "  family=\"$1\"; shift\n"
                    + "fi\n"
                    + "if [ \"$1\" = \"route\" ] && [ \"$2\" = \"flush\" ] && [ \"$3\" = \"table\" ]; then\n"
                    + "  table=\"$4\"\n"
                    + "  if [[ ! \"$table\" =~ ^[0-9]+$ ]]; then\n"
                    + "    if ! grep -qE \"^[0-9]+[[:space:]]+${table}$\" \"${FAKE_RT_TABLES:-/nonexistent}\" 2>/dev/null; then\n"
                    + "      echo \"Error: argument \\\"$table\\\" is wrong: table id value is invalid\" >&2\n"
                    + "      exit 2\n"
                    + "    fi\n"
                    + "  fi\n"
                    + "fi\n"
                    + "echo \"${family:+$family }$*\" >> \"" + tempDir.resolve("ip.log") + "\"\n",
                    StandardCharsets.UTF_8);
            Files.setPosixFilePermissions(fakeIp, PosixFilePermissions.fromString("rwx------"));
            Path rtTables = tempDir.resolve("rt_tables");
            Files.writeString(rtTables, "255 local\n101  openvpn1\n103  wireguard3\n", StandardCharsets.UTF_8);
            String shell = "source <(sed -n '1,/^MODE=/p' " + script("wireguard_provider_routes") + "); "
                    + "IP_COMMAND=\"$1/ip\"; RT_TABLES_FILE=\"$1/rt_tables\"; "
                    + "export FAKE_RT_TABLES=\"$1/rt_tables\"; "
                    + "set_routes 7 wg1 0.0.0.0/0 10.0.0.0/8 ::/0; clear_routes 7; cleanup_routes";
            Result valid = run("bash", "-c", shell, "wgtest", tempDir.toString());
            assertEquals(0, valid.exitCode, valid.output);
            String log = Files.readString(tempDir.resolve("ip.log"), StandardCharsets.UTF_8);
            // Numeric table ids (offset 100 + route id) are used for set/clear/cleanup.
            assertTrue(log.contains("-4 route flush table 107"), log);
            assertTrue(log.contains("-6 route flush table 107"), log);
            assertTrue(log.contains("-4 route replace 0.0.0.0/0 dev wg1 table 107"), log);
            assertTrue(log.contains("-4 route replace 10.0.0.0/8 dev wg1 table 107"), log);
            assertTrue(log.contains("-6 route replace ::/0 dev wg1 table 107"), log);
            // cleanup flushes mapped wireguard names by numeric table id (both families) and
            // numeric unmapped pool ids; mapped openvpn (101) and wireguard (103) ids are not flushed numerically again.
            assertTrue(log.contains("-4 route flush table 103"), log);
            assertTrue(log.contains("-6 route flush table 103"), log);
            assertTrue(log.contains("-4 route flush table 102"), log);
            assertTrue(log.contains("-6 route flush table 102"), log);
            assertTrue(log.contains("-4 route flush table 354"), log);
            assertFalse(log.contains("route flush table 101\n"), log);
            assertFalse(log.contains("route flush table 253"), log);
            assertFalse(log.contains("route flush table 254"), log);
            assertFalse(log.contains("route flush table 255"), log);

            // Simulate RoutingController having rewritten rt_tables without the
            // stale wireguard5 name or any 253/254/255 mapping: numeric sweep
            // still flushes table 105, leaves mapped openvpn table 101 alone and
            // hardcodes 253/254/255 (default/main/local) as skipped.
            Files.writeString(rtTables, "101  openvpn1\n", StandardCharsets.UTF_8);
            Files.writeString(tempDir.resolve("ip.log"), "", StandardCharsets.UTF_8);
            Result sweep = run("bash", "-c", "source <(sed -n '1,/^MODE=/p' "
                    + script("wireguard_provider_routes") + "); "
                    + "IP_COMMAND=\"$1/ip\"; RT_TABLES_FILE=\"$1/rt_tables\"; "
                    + "export FAKE_RT_TABLES=\"$1/rt_tables\"; cleanup_routes",
                    "wgtest", tempDir.toString());
            assertEquals(0, sweep.exitCode, sweep.output);
            String sweepLog = Files.readString(tempDir.resolve("ip.log"), StandardCharsets.UTF_8);
            assertTrue(sweepLog.contains("-4 route flush table 105"), sweepLog);
            assertTrue(sweepLog.contains("-6 route flush table 105"), sweepLog);
            assertFalse(sweepLog.contains("route flush table 101\n"), sweepLog);
            assertFalse(sweepLog.contains("route flush table 253"), sweepLog);
            assertFalse(sweepLog.contains("route flush table 254"), sweepLog);
            assertFalse(sweepLog.contains("route flush table 255"), sweepLog);

            // Legacy/duplicate rt_tables names that resolve to reserved system
            // tables 253/254/255 must never be flushed by the mapped-name path.
            Files.writeString(rtTables, "253 default\n254 main\n255 local\n"
                    + "253  wireguard153\n254  wireguard154\n255  wireguard155\n"
                    + "105  wireguard5\n101  openvpn1\n", StandardCharsets.UTF_8);
            Files.writeString(tempDir.resolve("ip.log"), "", StandardCharsets.UTF_8);
            Result reservedSweep = run("bash", "-c", "source <(sed -n '1,/^MODE=/p' "
                    + script("wireguard_provider_routes") + "); "
                    + "IP_COMMAND=\"$1/ip\"; RT_TABLES_FILE=\"$1/rt_tables\"; "
                    + "export FAKE_RT_TABLES=\"$1/rt_tables\"; cleanup_routes",
                    "wgtest", tempDir.toString());
            assertEquals(0, reservedSweep.exitCode, reservedSweep.output);
            String reservedLog = Files.readString(tempDir.resolve("ip.log"), StandardCharsets.UTF_8);
            assertTrue(reservedLog.contains("-4 route flush table 105"), reservedLog);
            assertTrue(reservedLog.contains("-6 route flush table 105"), reservedLog);
            assertFalse(reservedLog.contains("wireguard153"), reservedLog);
            assertFalse(reservedLog.contains("wireguard154"), reservedLog);
            assertFalse(reservedLog.contains("wireguard155"), reservedLog);
            assertFalse(reservedLog.contains("route flush table 253"), reservedLog);
            assertFalse(reservedLog.contains("route flush table 254"), reservedLog);
            assertFalse(reservedLog.contains("route flush table 255"), reservedLog);

            for (String[] args : new String[][]{
                    {"set", "0", "wg1", "0.0.0.0/0"},
                    {"set", "1", "eth0", "0.0.0.0/0"},
                    {"set", "1", "wg1"},
                    {"set", "1", "wg1", "bad;rm"},
                    {"clear", "999"},
                    {"bogus"}}) {
                String[] command = new String[args.length + 2];
                command[0] = "bash";
                command[1] = script("wireguard_provider_routes").toString();
                System.arraycopy(args, 0, command, 2, args.length);
                Result rejected = run(command);
                assertTrue(rejected.exitCode != 0, String.join(" ", args));
            }
        } finally {
            for (String name : new String[]{"ip", "ip.log", "rt_tables"}) {
                Files.deleteIfExists(tempDir.resolve(name));
            }
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void providerRoutesScriptInstallsAndCleansDnsDestinationPolicyRules() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-provider-dns-routes-test");
        try {
            Path fakeIp = tempDir.resolve("ip");
            Files.writeString(fakeIp, "#!/bin/bash\n"
                    + "echo \"$*\" >> \"" + tempDir.resolve("ip.log") + "\"\n"
                    + "if [ \"$1\" = \"-4\" ] && [ \"$2\" = \"rule\" ] && [ \"$3\" = \"show\" ]; then\n"
                    + "  echo '1008: from all to 10.0.0.53/32 lookup wireguard7'\n"
                    + "  echo '1010: from all to 192.0.2.1 lookup customtable'\n"
                    + "  echo '50: from all lookup main'\n"
                    + "fi\n"
                    + "if [ \"$1\" = \"-6\" ] && [ \"$2\" = \"rule\" ] && [ \"$3\" = \"show\" ]; then\n"
                    + "  echo '1009: from all to 2001:db8::53/128 lookup wireguard7'\n"
                    + "fi\n",
                    StandardCharsets.UTF_8);
            Files.setPosixFilePermissions(fakeIp, PosixFilePermissions.fromString("rwx------"));
            String shell = "source <(sed -n '1,/^MODE=/p' " + script("wireguard_provider_routes") + "); "
                    + "IP_COMMAND=\"$1/ip\"; "
                    + "dns_set_routes 7 10.0.0.53 2001:db8::53; dns_clear_routes 7; cleanup_routes";
            Result valid = run("bash", "-c", shell, "wgtest", tempDir.toString());
            assertEquals(0, valid.exitCode, valid.output);
            String log = Files.readString(tempDir.resolve("ip.log"), StandardCharsets.UTF_8);
            assertTrue(log.contains("-4 rule add prio 1056 to 10.0.0.53/32 lookup 107"), log);
            assertTrue(log.contains("-6 rule add prio 1057 to 2001:db8::53/128 lookup 107"), log);
            assertTrue(log.contains("-4 rule del pref 1056"), log);
            assertTrue(log.contains("-4 rule del pref 1063"), log);
            assertTrue(log.contains("-6 rule del pref 1056"), log);
            assertTrue(log.contains("-6 rule del pref 1063"), log);
            assertTrue(log.contains("-4 rule del pref 1008"), log);
            assertTrue(log.contains("-6 rule del pref 1009"), log);
            assertFalse(log.contains("-4 rule del pref 50"), log);
            assertTrue(log.contains("-4 route flush cache"), log);
            assertTrue(log.contains("-6 route flush cache"), log);

            // cleanup_routes removes stale provider DNS rules by priority range
            // from rule show without touching unrelated priorities.
            Files.writeString(tempDir.resolve("ip.log"), "", StandardCharsets.UTF_8);
            Result cleanup = run("bash", "-c", "source <(sed -n '1,/^MODE=/p' "
                    + script("wireguard_provider_routes") + "); IP_COMMAND=\"$1/ip\"; cleanup_dns_rules",
                    "wgtest", tempDir.toString());
            assertEquals(0, cleanup.exitCode, cleanup.output);
            String cleanupLog = Files.readString(tempDir.resolve("ip.log"), StandardCharsets.UTF_8);
            assertTrue(cleanupLog.contains("-4 rule del pref 1008"), cleanupLog);
            assertTrue(cleanupLog.contains("-6 rule del pref 1009"), cleanupLog);
            assertFalse(cleanupLog.contains("-4 rule del pref 1010"), cleanupLog);
            assertFalse(cleanupLog.contains("-4 rule del pref 50"), cleanupLog);

            // clear_routes also clears DNS rules for that route.
            Files.writeString(tempDir.resolve("ip.log"), "", StandardCharsets.UTF_8);
            Result cleared = run("bash", "-c", "source <(sed -n '1,/^MODE=/p' "
                    + script("wireguard_provider_routes") + "); IP_COMMAND=\"$1/ip\"; clear_routes 7",
                    "wgtest", tempDir.toString());
            assertEquals(0, cleared.exitCode, cleared.output);
            String clearLog = Files.readString(tempDir.resolve("ip.log"), StandardCharsets.UTF_8);
            assertTrue(clearLog.contains("-4 rule del pref 1056"), clearLog);
            assertTrue(clearLog.contains("-6 rule del pref 1063"), clearLog);

            for (String[] args : new String[][]{
                    {"dns-set", "0", "10.0.0.53"},
                    {"dns-set", "7", "10.0.0.53;rm"},
                    {"dns-set", "7", "256.1.1.1"},
                    {"dns-set", "7", "2001:db8:::1"},
                    {"dns-set", "7", "::"},
                    {"dns-set", "7", "::1"},
                    {"dns-clear", "999"}}) {
                String[] command = new String[args.length + 2];
                command[0] = "bash";
                command[1] = script("wireguard_provider_routes").toString();
                System.arraycopy(args, 0, command, 2, args.length);
                Result rejected = run(command);
                assertTrue(rejected.exitCode != 0, String.join(" ", args));
            }
        } finally {
            for (String name : new String[]{"ip", "ip.log"}) {
                Files.deleteIfExists(tempDir.resolve(name));
            }
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void providerRoutesScriptHonorsConfiguredOffsetAndRejectsReservedOrInvalidTableIds() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-provider-offset-test");
        try {
            Path fakeIp = tempDir.resolve("ip");
            Files.writeString(fakeIp, "#!/bin/bash\necho \"$*\" >> \"" + tempDir.resolve("ip.log") + "\"\n",
                    StandardCharsets.UTF_8);
            Files.setPosixFilePermissions(fakeIp, PosixFilePermissions.fromString("rwx------"));
            String shell = "source <(sed -n '1,/^MODE=/p' " + script("wireguard_provider_routes") + "); "
                    + "IP_COMMAND=\"$1/ip\"; RT_TABLES_FILE=\"$1/missing-rt_tables\"; "
                    + "ROUTE_TABLE_OFFSET=200; set_routes 7 wg1 10.0.0.0/8; "
                    + "dns_set_routes 7 10.0.0.53; clear_routes 7; cleanup_routes";
            Result valid = run("bash", "-c", shell, "wgtest", tempDir.toString());
            assertEquals(0, valid.exitCode, valid.output);
            String log = Files.readString(tempDir.resolve("ip.log"), StandardCharsets.UTF_8);
            assertTrue(log.contains("-4 route replace 10.0.0.0/8 dev wg1 table 207"), log);
            assertTrue(log.contains("-4 route flush table 207"), log);
            assertTrue(log.contains("-4 rule add prio 1056 to 10.0.0.53/32 lookup 207"), log);
            // Cleanup sweeps the configured pool 201..454 and still skips 253/254/255.
            assertTrue(log.contains("-4 route flush table 201"), log);
            assertTrue(log.contains("-4 route flush table 454"), log);
            assertFalse(log.contains("route flush table 253"), log);
            assertFalse(log.contains("route flush table 254"), log);
            assertFalse(log.contains("route flush table 255"), log);

            String scriptPath = script("wireguard_provider_routes").toString();
            Result collision = run("bash", scriptPath, "--offset", "100", "set", "153", "wg1", "0.0.0.0/0");
            assertTrue(collision.exitCode != 0);
            assertTrue(collision.output.contains("reserved system table"), collision.output);
            Result clearCollision = run("bash", scriptPath, "--offset", "100", "clear", "154");
            assertTrue(clearCollision.exitCode != 0);
            assertTrue(clearCollision.output.contains("reserved system table"), clearCollision.output);
            Result missingOffset = run("bash", scriptPath, "--offset");
            assertTrue(missingOffset.exitCode != 0);
            Result invalidOffset = run("bash", scriptPath, "--offset", "0", "cleanup");
            assertTrue(invalidOffset.exitCode != 0);
            Result nonNumericOffset = run("bash", scriptPath, "--offset", "abc", "cleanup");
            assertTrue(nonNumericOffset.exitCode != 0);
            Result overflowOffset = run("bash", scriptPath, "--offset", "4294967042", "cleanup");
            assertTrue(overflowOffset.exitCode != 0);
            Result parsedOffsetUsage = run("bash", scriptPath, "--offset", "200");
            assertTrue(parsedOffsetUsage.exitCode != 0);
            assertTrue(parsedOffsetUsage.output.contains("Usage:"), parsedOffsetUsage.output);
        } finally {
            for (String name : new String[]{"ip", "ip.log"}) {
                Files.deleteIfExists(tempDir.resolve(name));
            }
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void providerDnsRulesSurvivePolicyReconfigureRouteChangesAndSwitchSequence() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-provider-dns-integration-test");
        try {
            Path bin = Files.createDirectory(tempDir.resolve("bin"));
            Path fakeIp = bin.resolve("ip");
            Files.writeString(fakeIp, "#!/bin/bash\n"
                    + "state=\"${FAKE_IP_RULES:?}\"\n"
                    + "if [ \"$1\" = \"-4\" ] || [ \"$1\" = \"-6\" ]; then shift; fi\n"
                    + "cmd=\"${1:-}\"; shift || true\n"
                    + "if [ \"$cmd\" != \"rule\" ]; then exit 0; fi\n"
                    + "sub=\"${1:-}\"; shift || true\n"
                    + "if [ -z \"$sub\" ]; then sub=\"show\"; fi\n"
                    + "case \"$sub\" in\n"
                    + "  add)\n"
                    + "    pref=\"\"; fw=\"\"; to=\"\"; table=\"\"\n"
                    + "    while [ $# -gt 0 ]; do\n"
                    + "      case \"$1\" in\n"
                    + "        prio|pref) pref=\"$2\"; shift 2;;\n"
                    + "        fwmark) fw=\"$2\"; shift 2;;\n"
                    + "        to) to=\"$2\"; shift 2;;\n"
                    + "        table|lookup) table=\"$2\"; shift 2;;\n"
                    + "        *) shift;;\n"
                    + "      esac\n"
                    + "    done\n"
                    + "    if [[ \"$table\" =~ ^[0-9]+$ ]] && [ \"$table\" -ge 101 ] && [ \"$table\" -le 354 ]; then\n"
                    + "      table=\"wireguard$((table - 100))\"\n"
                    + "    fi\n"
                    + "    if [ -n \"$fw\" ]; then\n"
                    + "      if [[ \"$fw\" =~ ^[0-9]+$ ]]; then fw=\"0x$fw\"; fi\n"
                    + "      echo \"${pref}:\tfrom all fwmark ${fw} lookup ${table}\" >> \"$state\"\n"
                    + "    else\n"
                    + "      echo \"${pref}:\tfrom all to ${to} lookup ${table}\" >> \"$state\"\n"
                    + "    fi;;\n"
                    + "  del)\n"
                    + "    [ \"${1:-}\" = \"pref\" ] && shift\n"
                    + "    pref=\"${1:-}\"\n"
                    + "    grep -v \"^${pref}:\" \"$state\" > \"$state.tmp\" 2>/dev/null || true\n"
                    + "    mv \"$state.tmp\" \"$state\" 2>/dev/null || true;;\n"
                    + "  show)\n"
                    + "    sort -t: -k1,1n \"$state\" 2>/dev/null || true;;\n"
                    + "esac\n"
                    + "exit 0\n", StandardCharsets.UTF_8);
            Files.setPosixFilePermissions(fakeIp, PosixFilePermissions.fromString("rwx------"));
            Path state = tempDir.resolve("rules.state");
            Files.writeString(state, "", StandardCharsets.UTF_8);
            String shell = "source <(sed -n '1,/^MODE=/p' " + script("wireguard_provider_routes") + "); "
                    + "IP_COMMAND=\"$1/bin/ip\"; export FAKE_IP_RULES=\"$1/rules.state\"; "
                    + "export PATH=\"$1/bin:$PATH\"; "
                    + "dns_set_routes 7 10.0.0.53; "
                    + "bash \"$2\" -4 wireguard 100 7; "
                    + "cp \"$1/rules.state\" \"$1/after-add.state\"; "
                    // Route 8 allocation + route 7 removal + VPN Connect route add/remove all run updateRoutes-like reconciliation.
                    + "bash \"$2\" -4 wireguard 100 7 8; "
                    + "bash \"$2\" -4 wireguard 100 8; "
                    + "bash \"$2\" -4 openvpn 100 1; "
                    + "bash \"$2\" -4 openvpn 100; "
                    + "cp \"$1/rules.state\" \"$1/after-route-changes.state\"; "
                    // Switch-like sequence: install B DNS rules, clear A route, reconcile B, then cleanup DNS rules.
                    + "dns_set_routes 8 10.98.0.53; clear_routes 7; "
                    + "bash \"$2\" -4 wireguard 100 8; "
                    + "cp \"$1/rules.state\" \"$1/after-switch.state\"; "
                    + "echo -e '2000:\tfrom all to 192.0.2.1 lookup customtable' >> \"$1/rules.state\"; "
                    + "cleanup_dns_rules; cp \"$1/rules.state\" \"$1/after-cleanup.state\"";
            Result result = run("bash", "-c", shell, "wgtest", tempDir.toString(),
                    script("vpn_policy_reconfigure").toString());
            assertEquals(0, result.exitCode, result.output);

            String afterAdd = Files.readString(tempDir.resolve("after-add.state"), StandardCharsets.UTF_8);
            assertTrue(afterAdd.contains("1056:\tfrom all to 10.0.0.53/32 lookup wireguard7"), afterAdd);
            assertTrue(afterAdd.contains("107:\tfrom all fwmark 0x7 lookup wireguard7"), afterAdd);

            String afterRoutes = Files.readString(tempDir.resolve("after-route-changes.state"), StandardCharsets.UTF_8);
            assertTrue(afterRoutes.contains("1056:\tfrom all to 10.0.0.53/32 lookup wireguard7"), afterRoutes);
            assertTrue(afterRoutes.contains("108:\tfrom all fwmark 0x8 lookup wireguard8"), afterRoutes);

            String afterSwitch = Files.readString(tempDir.resolve("after-switch.state"), StandardCharsets.UTF_8);
            assertFalse(afterSwitch.contains("1056:\t"), afterSwitch);
            assertTrue(afterSwitch.contains("1064:\tfrom all to 10.98.0.53/32 lookup wireguard8"), afterSwitch);
            assertTrue(afterSwitch.contains("108:\tfrom all fwmark 0x8 lookup wireguard8"), afterSwitch);

            String afterCleanup = Files.readString(tempDir.resolve("after-cleanup.state"), StandardCharsets.UTF_8);
            assertFalse(afterCleanup.contains("1064:\t"), afterCleanup);
            assertTrue(afterCleanup.contains("2000:\tfrom all to 192.0.2.1 lookup customtable"), afterCleanup);
            assertTrue(afterCleanup.contains("108:\tfrom all fwmark 0x8 lookup wireguard8"), afterCleanup);
        } finally {
            for (String name : new String[]{"bin/ip", "bin", "rules.state", "rules.state.tmp",
                    "after-add.state", "after-route-changes.state", "after-switch.state",
                    "after-cleanup.state"}) {
                Files.deleteIfExists(tempDir.resolve(name));
            }
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    void vpnPolicyReconfigureDeletesExplicitPrefsWithoutTableNames() throws Exception {
        Path tempDir = Files.createTempDirectory("wg-provider-policy-prefs-test");
        try {
            Path binDir = Files.createDirectories(tempDir.resolve("bin"));
            Path fakeIp = binDir.resolve("ip");
            Path log = tempDir.resolve("ip.log");
            Files.writeString(fakeIp, "#!/bin/bash\necho \"$*\" >> \"" + log + "\"\n",
                    StandardCharsets.UTF_8);
            Files.setPosixFilePermissions(fakeIp, PosixFilePermissions.fromString("rwx------"));
            Result result = run("bash", "-c",
                    "PATH=\"$1:$PATH\"; export PATH; bash \"$2\" -4 --delete-prefs 100 2 5",
                    "wgtest", binDir.toString(), script("vpn_policy_reconfigure").toString());
            assertEquals(0, result.exitCode, result.output);
            String calls = Files.readString(log, StandardCharsets.UTF_8);
            assertTrue(calls.contains("-4 rule del pref 102"), calls);
            assertTrue(calls.contains("-4 rule del pref 105"), calls);
            assertTrue(calls.contains("-4 route flush cache"), calls);

            Files.writeString(log, "", StandardCharsets.UTF_8);
            Result invalid = run("bash", "-c",
                    "PATH=\"$1:$PATH\"; export PATH; bash \"$2\" -4 --delete-prefs 100 0",
                    "wgtest", binDir.toString(), script("vpn_policy_reconfigure").toString());
            assertTrue(invalid.exitCode != 0);
            assertTrue(Files.readString(log).isEmpty(), "invalid id must be rejected before invoking ip");
        } finally {
            Files.deleteIfExists(tempDir.resolve("bin/ip"));
            Files.deleteIfExists(tempDir.resolve("bin"));
            Files.deleteIfExists(tempDir.resolve("ip.log"));
            Files.deleteIfExists(tempDir);
        }
    }
}
