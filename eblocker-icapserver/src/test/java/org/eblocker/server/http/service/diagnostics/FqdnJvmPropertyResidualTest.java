package org.eblocker.server.http.service.diagnostics;

import org.eblocker.server.http.service.DiagnosticsReportService;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FqdnJvmPropertyResidualTest {
    private static final String TOKEN = "---SYSTEM-TOKEN---";
    private static final String OS_HOSTNAME = "fixture-os-host";
    private static final String JVM_STATUS_LINE = "\u251c\u2500java -Djdk.lang.Process.launchMechanism=FORK "
            + "-XX:+ExitOnOutOfMemoryError -Xmx512m -XX:MaxDirectMemorySize=200m "
            + "-Dio.netty.allocator.numDirectArenas=8 -Dio.netty.allocator.numHeapArenas=8 "
            + "-Dlog4j2.configurationFile=/opt/eblocker-icap/etc/log4j2.xml "
            + "-Djava.net.preferIPv4Stack=true -Dlog4j2.contextSelector=org.apache.logging.log4j.core.async.AsyncLoggerContextSelector "
            + "-Dfile.encoding=UTF-8 -jar /opt/eblocker-icap/lib/eblocker-icapserver-4.6.14.jar";

    @Test
    void jvmSystemPropertiesAndCamelCaseTokensAreNotHostResiduals() {
        String[] cleanLines = {
                JVM_STATUS_LINE,
                "java \"-Dio.netty.allocator.numDirectArenas=8\" \"-Dnetty.allocator.numHeapArenas=8\" "
                        + "-D jdk.lang.Process.launchMechanism=FORK",
                "Loaded: loaded (/lib/systemd/system/icapserver.service; enabled; preset: enabled)",
                "at java.lang.ProcessImpl", // class token, no method suffix
                "at io.netty.channel.AbstractChannelHandlerContext",
                "com.google.common.base.ProcessImpl",
                "io.netty.allocator.numDirectArenas=8",
                "log4j2.configurationFile=/opt/eblocker-icap/etc/log4j2.xml",
                "io.netty.channel.ChannelPipeline.fireChannelRead",
                "java -D io.netty.allocator.plain=8 -D \"io.netty.allocator.plain2=9\"",
                "Dec 31 12:00:00 fixture-os-host systemd[1]: Started eBlocker ICAP Server."
        };
        for (String line : cleanLines) {
            Set<String> findings = IndependentResidualScanner.scanGenerated(line);
            assertTrue(findings.isEmpty(), line + " -> " + findings);
            assertTrue(RedactionVerifier.checkGenerated(line.getBytes(StandardCharsets.UTF_8), "TOKEN"),
                    "generated verification failed: " + line);
            RedactionContext context = new RedactionContext();
            String output = new FreeTextRedactor(context).redact(line);
            assertEquals(line, output, "JVM/config token altered: " + output);
            assertTrue(IndependentResidualScanner.scan(output, "eblocker-status.log", context, true).isEmpty(),
                    line + " residual: " + IndependentResidualScanner.scan(output, "eblocker-status.log",
                            context, true));
        }
    }

    @Test
    void realHostsInJvmPropertyAndAssignmentContextsAreStillDetected() {
        String[] hosts = {"host.example.com", "printer.localdomain", "EBMARK-target.network",
                "EBMARK-target.example2", "pc.lan", "server.internal", "dev-01.corp.local", "node123.lan"};
        String[] contexts = {"host %s connected", "host=%s", "-Dhost=%s", "-D foo.bar=%s", "--host=%s",
                "-%s", "_%s", "/tmp/%s/x", "\"%s\""};
        for (String host : hosts) {
            for (String context : contexts) {
                String line = String.format(context, host);
                Set<String> findings = IndependentResidualScanner.scanGenerated(line);
                assertTrue(findings.contains("host"), line + " not detected as host: " + findings);
                assertFalse(RedactionVerifier.checkGenerated(line.getBytes(StandardCharsets.UTF_8), "TOKEN"),
                        line + " passed generated verification");
                RedactionContext ctx = new RedactionContext();
                String output = new FreeTextRedactor(ctx).redact(line);
                assertFalse(output.contains(host), host + " leaked in " + output + " (from " + line + ")");
                assertTrue(IndependentResidualScanner.scan(output, "eblocker-status.log", ctx, true).isEmpty(),
                        line + " residual after redaction: " + output);
            }
        }
        // Explicit required negative cases.
        assertTrue(IndependentResidualScanner.scanGenerated("host=server.example.com").contains("host"));
        assertTrue(IndependentResidualScanner.scanGenerated("-Dhost=evil.example.com").contains("host"));
        assertTrue(IndependentResidualScanner.scanGenerated("-server.example.com").contains("host"));
        RedactionContext ctx = new RedactionContext();
        String redacted = new FreeTextRedactor(ctx).redact("-Dhost=evil.example.com host=server.example.com");
        assertFalse(redacted.contains("evil.example.com"), redacted);
        assertFalse(redacted.contains("server.example.com"), redacted);
        assertTrue(redacted.contains("-Dhost=host-"), redacted);
    }

    @Test
    void capitalizedAndMixedCaseRealHostnamesAreStillDetectedRedactedAndVerified() {
        String[] hosts = {
                "Evil.Example.Com", "printer.LocalDomain", "host.Network", "host.Lan",
                "Server.Local", "server.Example", "MyPrinter.Local", "EBMARK-target.Example.Com",
                "host.LocalDomain", "host.LOCALDOMAIN", "SERVER.EXAMPLE.COM", "HOST.LAN",
                "SERVER.localdomain", "MyPrinter.local"
        };
        String[] contexts = {"connected to %s now", "host=%s", "%s", "-Dhost=%s",
                "-Dfoo.bar=%s", "/tmp/%s/x", "host %s:443"};
        for (String host : hosts) {
            for (String context : contexts) {
                String line = String.format(context, host);
                Set<String> findings = IndependentResidualScanner.scanGenerated(line);
                assertTrue(findings.contains("host"), line + " not detected as host: " + findings);
                assertFalse(RedactionVerifier.checkGenerated(line.getBytes(StandardCharsets.UTF_8), "TOKEN"),
                        line + " passed generated verification");
                RedactionContext ctx = new RedactionContext();
                String output = new FreeTextRedactor(ctx).redact(line);
                assertFalse(output.contains(host), host + " leaked in " + output + " (from " + line + ")");
                assertTrue(IndependentResidualScanner.scan(output, "eblocker-status.log", ctx, true).isEmpty(),
                        line + " residual after redaction: " + output);
            }
        }
        for (String line : new String[]{
                "host=Server.Example.Com", "-Dhost=Server.Local", "-Dfoo.bar=server.Local",
                "-Dhost=Server.Example.Com", "printer.LocalDomain", "Evil.Example.Com",
                "connected to Server.Local now"}) {
            assertTrue(IndependentResidualScanner.scanGenerated(line).contains("host"),
                    line + " not detected");
            RedactionContext ctx = new RedactionContext();
            String output = new FreeTextRedactor(ctx).redact(line);
            assertFalse(output.toLowerCase(java.util.Locale.ROOT).contains("example.com"), output);
            assertFalse(output.contains("Server.Local"), output);
            assertFalse(output.contains("server.Local"), output);
            assertFalse(output.contains("Evil.Example.Com"), output);
            assertFalse(output.contains("printer.LocalDomain"), output);
        }
    }

    @Test
    void standaloneDashDDoesNotHideRealHostArguments() {
        for (String line : new String[]{"-D Evil.Example.Com", "-D foo.example.org",
                "java -D printer.LocalDomain", "-D \"Evil.Example.Com\""}) {
            assertTrue(IndependentResidualScanner.scanGenerated(line).contains("host"),
                    line + " not detected as host");
            RedactionContext ctx = new RedactionContext();
            String output = new FreeTextRedactor(ctx).redact(line);
            assertFalse(output.contains("Evil.Example.Com"), output);
            assertFalse(output.contains("foo.example.org"), output);
            assertFalse(output.contains("printer.LocalDomain"), output);
            assertTrue(IndependentResidualScanner.scan(output, "eblocker-status.log", ctx, true).isEmpty(),
                    line + " residual: " + output);
        }
    }

    @Test
    void realisticStatusLogWithJvmCommandLinePassesSupportVerification() throws IOException {
        StringBuilder status = new StringBuilder();
        status.append("#################################\n")
                .append("Automated eBlocker diagnostics report\n")
                .append("Date: Thu Dec 31 12:00:00 UTC 2026\n")
                .append("Uptime: 12:00:00 up 1 day, 2:34, 1 user, load average: 0.00, 0.01, 0.05\n")
                .append("Created by: 192.0.2.250\n")
                .append("Gateway: 10.77.88.1\n")
                .append("nameserver 10.77.88.53\n")
                .append("search lan.example\n")
                .append("#################################\n")
                .append("List of services running:\n")
                .append("\u25cf icapserver.service - eBlocker ICAP Server\n")
                .append("     Loaded: loaded (/lib/systemd/system/icapserver.service; enabled; preset: enabled)\n")
                .append("     Active: active (running) since Thu 2026-12-31 12:00:00 UTC; 1 day ago\n")
                .append("   Main PID: 1234 (java)\n")
                .append("      Tasks: 95 (limit: 4915)\n")
                .append("     Memory: 512.0M\n")
                .append("        CPU: 1min 2.345s\n")
                .append("     CGroup: /system.slice/icapserver.service\n")
                .append("             ").append(JVM_STATUS_LINE).append("\n")
                .append("             \u2514\u2500java -D netty.allocator.numDirectArenas=8 "
                        + "-D \"jdk.lang.Process.launchMechanism=FORK\" -Dhost=evil.example.com -jar app.jar\n")
                .append("             \u2514\u2500java -Djava.util.logging.config.file=/opt/eblocker-icap/etc/logging.properties "
                        + "-Dsun.net.client.defaultConnectTimeout=10000 -Dfile.encoding=UTF-8 -jar app.jar\n")
                .append("     ExecStart=/opt/eblocker-icap/bin/eblocker-icapserver.sh\n")
                .append("\u25cf squid.service - Squid Web Proxy Cache\n")
                .append("     Loaded: loaded (/lib/systemd/system/squid.service; enabled; preset: enabled)\n")
                .append("     ExecStart=/opt/eblocker-icap/bin/eblocker-quic-proxy -listen :3140 -icap 127.0.0.1:1344 "
                        + "-ca-cert /opt/eblocker-icap/keys/ssl/eblocker.cert -ca-key /opt/eblocker-icap/keys/ssl/eblocker.key\n")
                .append("Dec 31 12:00:00 fixture-os-host systemd[1]: Started eBlocker ICAP Server.\n")
                .append("Connected peer EBMARK-target.example and host=server.example.com\n")
                .append("Connected peer EBMARK-target.Example.Com and printer.LocalDomain and host=Server.Example.Com\n")
                .append("Connected peer Evil.Example.Com and Server.Local and host.Network and server.Example "
                        + "and SERVER.EXAMPLE.COM\n")
                .append("OpenVPN server directory (/etc/openvpn):\n")
                .append("/etc/openvpn/:\n")
                .append("/etc/openvpn/client/:\n")
                .append("/etc/openvpn/server/:\n");
        List<DiagnosticsReportBuilder.RawEntry> fixture = new ArrayList<>();
        fixture.add(new DiagnosticsReportBuilder.RawEntry("eblocker-status.log",
                status.toString().getBytes(StandardCharsets.UTF_8)));

        DiagnosticsReportBuilder.BuiltReport report = DiagnosticsReportBuilder.build(DiagnosticsProfile.SUPPORT,
                "report-fqdn-status", "2026-12-31T12:00:00.123Z", TOKEN, fixture, "192.0.2.250", OS_HOSTNAME);
        long verificationFailed = report.getManifest().getWithheld().stream()
                .filter(w -> SectionPlanner.REASON_VERIFICATION_FAILED.equals(w.getReason())).count();
        assertEquals(0, verificationFailed, "unexpected verification_failed: " + report.getManifest().getWithheld());
        Map<String, byte[]> entries = readZip(report.getZipBytes());
        String entryPath = DiagnosticsReportService.PREFIX + "eblocker-status.log";
        assertTrue(entries.containsKey(entryPath), "status log withheld: " + report.getManifest().getWithheld());
        SectionStatus section = report.getManifest().getSections().stream()
                .filter(s -> entryPath.equals(s.getEntryPath())).findFirst().orElseThrow();
        assertEquals(SectionStatus.Status.REDACTED, section.getStatus());
        String out = new String(entries.get(entryPath), StandardCharsets.UTF_8);
        assertTrue(out.contains("-Djdk.lang.Process.launchMechanism=FORK"), out);
        assertTrue(out.contains("-Dio.netty.allocator.numDirectArenas=8"), out);
        assertTrue(out.contains("-Dio.netty.allocator.numHeapArenas=8"), out);
        assertTrue(out.contains("log4j2.configurationFile=/opt/eblocker-icap/etc/log4j2.xml"), out);
        assertTrue(out.contains("-Djava.util.logging.config.file=/opt/eblocker-icap/etc/logging.properties"), out);
        assertTrue(out.contains("-Dsun.net.client.defaultConnectTimeout=10000"), out);
        assertTrue(out.contains("-Dhost=host-"), out);
        assertFalse(out.contains("evil.example.com"), out);
        assertFalse(out.contains("server.example.com"), out);
        assertFalse(out.contains("EBMARK-target.example"), out);
        assertFalse(out.contains("EBMARK-target.Example.Com"), out);
        assertFalse(out.contains("printer.LocalDomain"), out);
        assertFalse(out.contains("Server.Example.Com"), out);
        assertFalse(out.contains("Evil.Example.Com"), out);
        assertFalse(out.contains("Server.Local"), out);
        assertFalse(out.contains("host.Network"), out);
        assertFalse(out.contains("server.Example"), out);
        assertFalse(out.contains("SERVER.EXAMPLE.COM"), out);
        assertFalse(out.contains("lan.example"), out);
        assertTrue(out.contains("icapserver.service"), out);
        assertTrue(out.contains("netty.allocator.numDirectArenas=8"), out);
    }

    private static Map<String, byte[]> readZip(byte[] report) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        Path zipFile = Files.createTempFile("fqdn-check", ".zip");
        try {
            Files.write(zipFile, report);
            try (ZipFile zip = new ZipFile(zipFile.toFile(), StandardCharsets.UTF_8)) {
                Enumeration<? extends ZipEntry> enumeration = zip.entries();
                while (enumeration.hasMoreElements()) {
                    ZipEntry entry = enumeration.nextElement();
                    if (entry.isDirectory()) {
                        continue;
                    }
                    try (InputStream in = zip.getInputStream(entry)) {
                        entries.put(entry.getName(), in.readAllBytes());
                    }
                }
            }
        } finally {
            Files.deleteIfExists(zipFile);
        }
        return entries;
    }
}
