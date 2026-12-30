package org.eblocker.server.common.system;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class SecurityHardeningPackagingTest {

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

    private static Map<String, String> serviceDirectives(String unit) {
        Map<String, String> directives = new LinkedHashMap<>();
        boolean inService = false;
        for (String line : unit.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                continue;
            }
            if (trimmed.startsWith("[")) {
                inService = "[Service]".equals(trimmed);
                continue;
            }
            if (!inService) {
                continue;
            }
            int equals = trimmed.indexOf('=');
            if (equals > 0) {
                directives.put(trimmed.substring(0, equals), trimmed.substring(equals + 1));
            }
        }
        return directives;
    }

    private static void assertHardening(Map<String, String> service, String nnp) {
        assertEquals(nnp, service.get("NoNewPrivileges"));
        assertTrue(service.containsKey("ProtectSystem"));
        assertEquals("true", service.get("ProtectHome"));
        assertEquals("true", service.get("PrivateTmp"));
        assertEquals("true", service.get("ProtectKernelTunables"));
        assertEquals("true", service.get("ProtectKernelModules"));
        assertEquals("true", service.get("ProtectControlGroups"));
        assertEquals("true", service.get("ProtectClock"));
        assertEquals("true", service.get("ProtectHostname"));
        assertEquals("true", service.get("RestrictNamespaces"));
        assertEquals("true", service.get("RestrictRealtime"));
        assertEquals("true", service.get("RestrictSUIDSGID"));
        assertEquals("true", service.get("LockPersonality"));
        assertTrue(service.get("RestrictAddressFamilies").contains("AF_INET"));
        assertTrue(service.get("RestrictAddressFamilies").contains("AF_INET6"));
        assertTrue(service.get("RestrictAddressFamilies").contains("AF_UNIX"));
    }

    @Test
    public void icapServerUnitIsHardenedWithDocumentedScriptWrapperException() throws IOException {
        String unit = readProjectFile("eblocker-icapserver/src/main/package/systemd/icapserver.service");
        Map<String, String> service = serviceDirectives(unit);
        assertHardening(service, "false");
        assertTrue(unit.contains("setuid-root") && unit.contains("script_wrapper"),
                "NoNewPrivileges=false must document the setuid script_wrapper requirement");
        assertEquals("strict", service.get("ProtectSystem"));
        assertTrue(service.get("RestrictAddressFamilies").contains("AF_NETLINK"));
        assertTrue(service.get("RestrictAddressFamilies").contains("AF_PACKET"));
        assertTrue(service.get("CapabilityBoundingSet").contains("CAP_NET_ADMIN"));
        assertTrue(service.get("CapabilityBoundingSet").contains("CAP_SETUID"));
        assertFalse(service.get("CapabilityBoundingSet").contains("CAP_SYS_ADMIN"));
        assertFalse(service.get("CapabilityBoundingSet").contains("~"));
        assertTrue(service.get("ReadWritePaths").contains("/opt/eblocker-icap"));
        assertTrue(service.get("ReadWritePaths").contains("/var/lib"));
        assertTrue(service.get("ReadWritePaths").contains("/var/log"));
        assertTrue(service.get("ReadWritePaths").contains("/run"));
        assertTrue(service.get("ReadWritePaths").contains("/etc/squid"));
        assertTrue(service.get("ReadWritePaths").contains("/etc/network"));
        assertEquals("", service.get("AmbientCapabilities"));
    }

    @Test
    public void certificateValidatorUnitIsHardened() throws IOException {
        String unit = readProjectFile("eblocker-certificate-validator/src/main/package/systemd/certvalidator.service");
        Map<String, String> service = serviceDirectives(unit);
        assertHardening(service, "true");
        assertEquals("strict", service.get("ProtectSystem"));
        assertEquals("", service.get("CapabilityBoundingSet"));
        assertEquals("", service.get("AmbientCapabilities"));
        assertTrue(service.get("ReadWritePaths").contains("/var/log/certvalidator"));
        assertTrue(service.get("ReadWritePaths").contains("/var/cache/certvalidator"));
    }

    @Test
    public void coreDnsUnitIsHardened() throws IOException {
        String unit = readProjectFile("subprojects/eblocker-coredns/debian/eblocker-coredns.service");
        Map<String, String> service = serviceDirectives(unit);
        assertHardening(service, "true");
        assertEquals("strict", service.get("ProtectSystem"));
        assertEquals("", service.get("CapabilityBoundingSet"));
        assertTrue(service.get("ReadWritePaths").contains("/run/eblocker-coredns"));
    }

    @Test
    public void squidUnitAndBaseconfigDropInAreHardenedAndInSync() throws IOException {
        Map<String, String> unit = serviceDirectives(
                readProjectFile("subprojects/eblocker-squid/tools/systemd/squid.service"));
        Map<String, String> dropIn = serviceDirectives(
                readProjectFile("eblocker-baseconfig/src/main/setup/etc/systemd/system/squid.service.d/90-eblocker-hardening.conf"));
        assertHardening(unit, "true");
        assertEquals("full", unit.get("ProtectSystem"));
        assertTrue(unit.get("RestrictAddressFamilies").contains("AF_NETLINK"));
        assertTrue(unit.get("CapabilityBoundingSet").contains("CAP_NET_ADMIN"));
        assertTrue(unit.get("CapabilityBoundingSet").contains("CAP_SETUID"));
        assertTrue(unit.get("CapabilityBoundingSet").contains("CAP_KILL"));
        assertFalse(unit.get("CapabilityBoundingSet").contains("CAP_SYS_ADMIN"));
        for (String key : new String[]{"NoNewPrivileges", "PrivateTmp", "PrivateDevices", "ProtectSystem",
                "ProtectHome", "ProtectKernelTunables", "ProtectKernelModules", "ProtectControlGroups",
                "ProtectClock", "ProtectHostname", "RestrictAddressFamilies", "RestrictNamespaces",
                "RestrictRealtime", "RestrictSUIDSGID", "LockPersonality", "CapabilityBoundingSet",
                "AmbientCapabilities"}) {
            assertEquals(unit.get(key), dropIn.get(key), "squid baseconfig drop-in differs for " + key);
        }
    }

    @Test
    public void unboundDropInIsHardened() throws IOException {
        String unit = readProjectFile("subprojects/eblocker-coredns/debian/unbound.service.d/eblocker-hardening.conf");
        Map<String, String> service = serviceDirectives(unit);
        assertHardening(service, "true");
        assertEquals("strict", service.get("ProtectSystem"));
        assertEquals("CAP_SETGID CAP_SETUID", service.get("CapabilityBoundingSet"));
        assertEquals("", service.get("AmbientCapabilities"));
        assertTrue(service.get("RestrictAddressFamilies").contains("AF_NETLINK"));
        assertTrue(service.get("ReadWritePaths").contains("/run"));
        assertTrue(service.get("ReadWritePaths").contains("/var/lib/unbound"));
    }

    @Test
    public void sysctlHardeningConfigAndPostinstAreWired() throws IOException {
        String sysctl = readProjectFile("eblocker-baseconfig/src/main/setup/etc/sysctl.d/90-eblocker-hardening.conf");
        assertTrue(sysctl.contains("\nkernel.kptr_restrict = 1\n"));
        assertTrue(sysctl.contains("\nkernel.yama.ptrace_scope = 1\n"));
        assertTrue(sysctl.contains("\nkernel.kexec_load_disabled = 1\n"));
        assertTrue(sysctl.contains("\nnet.core.bpf_jit_harden = 2\n"));
        assertFalse(sysctl.lines().anyMatch(line -> !line.trim().startsWith("#") && line.contains("rp_filter")),
                "rp_filter must stay unchanged/documented only for transparent proxy operation");

        String postinst = readProjectFile("eblocker-baseconfig/src/deb/control/postinst");
        assertTrue(postinst.contains("sysctl -p /etc/sysctl.d/90-eblocker-hardening.conf"));
        assertTrue(postinst.contains("systemctl daemon-reload"));
        assertTrue(postinst.contains("systemctl try-restart squid.service"));
    }

    @Test
    public void versionStringsAreHiddenInGeneratedConfigs() throws IOException {
        String squid = readProjectFile("eblocker-icapserver/src/main/package/conf/squid.static");
        assertTrue(squid.contains("\nhttpd_suppress_version_string on\n"));
        String unbound = readProjectFile("subprojects/eblocker-coredns/debian/eblocker-dnssec.conf");
        assertTrue(unbound.lines().anyMatch(line -> line.trim().equals("hide-identity: yes")));
        assertTrue(unbound.lines().anyMatch(line -> line.trim().equals("hide-version: yes")));
    }

    @Test
    public void icapBindAddressDefaultsToLoopback() throws IOException {
        String properties = readProjectFile("eblocker-icapserver/src/main/resources/configuration.properties");
        assertTrue(properties.contains("\nicapBindAddress = 127.0.0.1\n"));
        String source = readProjectFile("eblocker-icapserver/src/main/java/org/eblocker/server/icap/server/EblockerIcapServer.java");
        assertFalse(source.contains("\"0.0.0.0\""), "ICAP must not default to binding on 0.0.0.0");
        assertTrue(source.contains("\"127.0.0.1\""));
    }
}
