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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SslExceptionPackagingTest {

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
    void squidReconfigureCopiesAndPrunesSslExceptionArtifacts() throws Exception {
        Path tempDir = Files.createTempDirectory("ssl-exception-squid-copy-test");
        try {
            Path src = Files.createDirectory(tempDir.resolve("network"));
            Path dst = Files.createDirectory(tempDir.resolve("etc-squid"));
            Files.writeString(src.resolve("sslexactexceptions"), "^api\\.example\\.com$\n", StandardCharsets.UTF_8);
            Files.writeString(src.resolve("sslexactips"), "203.0.113.7\n", StandardCharsets.UTF_8);
            Path tempSrc = Files.createDirectory(src.resolve("ssl-temp-exceptions"));
            Files.writeString(tempSrc.resolve("ssl-temp-exceptions.conf"),
                    "acl ssl_tmp_host_1 ssl::server_name_regex \"/etc/squid/ssl-tmp-host-1\"\n",
                    StandardCharsets.UTF_8);
            Files.writeString(tempSrc.resolve("ssl-tmp-host-1"), "^temp\\.example\\.com$\n", StandardCharsets.UTF_8);
            Files.writeString(tempSrc.resolve("ssl-tmp-dev-1"), "192.168.1.50\n", StandardCharsets.UTF_8);
            Files.writeString(dst.resolve("ssl-tmp-old"), "stale\n", StandardCharsets.UTF_8);
            Files.writeString(dst.resolve("ssl-temp-exceptions.conf"), "old\n", StandardCharsets.UTF_8);
            Files.writeString(dst.resolve("squid.conf"), "# keep\n", StandardCharsets.UTF_8);
            String shell = "source <(sed -n '/^copy_ssl_exception_artifacts()/,/^}/p' "
                    + script("squid_reconfigure") + "); "
                    + "SSLEXACTEXCEPTIONS_SRC=\"$1/sslexactexceptions\"; SSLEXACTEXCEPTIONS_DST=\"$2/sslexactexceptions\"; "
                    + "SSLEXACTIPS_SRC=\"$1/sslexactips\"; SSLEXACTIPS_DST=\"$2/sslexactips\"; "
                    + "SSL_TEMP_EXCEPTIONS_SRC=\"$1/ssl-temp-exceptions\"; SSL_TEMP_EXCEPTIONS_DST=\"$2\"; "
                    + "copy_ssl_exception_artifacts";
            Result result = run("bash", "-c", shell, "wgtest", src.toString(), dst.toString());
            assertEquals(0, result.exitCode, result.output);
            assertEquals("^api\\.example\\.com$\n", Files.readString(dst.resolve("sslexactexceptions")));
            assertEquals("203.0.113.7\n", Files.readString(dst.resolve("sslexactips")));
            assertTrue(Files.exists(dst.resolve("ssl-temp-exceptions.conf")));
            assertTrue(Files.readString(dst.resolve("ssl-temp-exceptions.conf")).contains("ssl_tmp_host_1"));
            assertEquals("^temp\\.example\\.com$\n", Files.readString(dst.resolve("ssl-tmp-host-1")));
            assertEquals("192.168.1.50\n", Files.readString(dst.resolve("ssl-tmp-dev-1")));
            assertFalse(Files.exists(dst.resolve("ssl-tmp-old")));
            assertTrue(Files.exists(dst.resolve("squid.conf")));

            // Missing source file aborts without copying or pruning installed artifacts.
            Files.delete(src.resolve("sslexactips"));
            Files.writeString(dst.resolve("ssl-tmp-stale2"), "keep\n", StandardCharsets.UTF_8);
            Files.writeString(dst.resolve("sslexactexceptions"), "previous\n", StandardCharsets.UTF_8);
            Result missing = run("bash", "-c", shell, "wgtest", src.toString(), dst.toString());
            assertNotEquals(0, missing.exitCode, missing.output);
            assertEquals("previous\n", Files.readString(dst.resolve("sslexactexceptions")));
            assertTrue(Files.exists(dst.resolve("ssl-tmp-stale2")));
        } finally {
            deleteTree(tempDir);
        }
    }

    @Test
    void factoryResetAndTemplateCoverSslExceptionArtifacts() throws IOException {
        String reset = readProjectFile("eblocker-icapserver/src/main/package/scripts/factory_reset");
        assertTrue(reset.contains("rm -f /etc/squid/sslexactexceptions"));
        assertTrue(reset.contains("rm -f /etc/squid/ssl-temp-exceptions.conf"));
        assertTrue(reset.contains("rm -f /etc/squid/ssl-tmp-*"));
        assertTrue(reset.contains("touch /etc/squid/sslexactexceptions"));
        String template = readProjectFile("eblocker-icapserver/src/main/package/conf/squid.ssl.template");
        assertTrue(template.contains("acl sslexactexceptions ssl::server_name_regex \"/etc/squid/sslexactexceptions\""));
        assertTrue(template.contains("acl sslexactips dst \"/etc/squid/sslexactips\""));
        assertTrue(template.contains("include /etc/squid/ssl-temp-exceptions.conf"));
        int whitelist = template.indexOf("ssl_bump splice sslwhitelist parentalcontrolfilter !domainblacklist");
        int exact = template.indexOf("ssl_bump splice sslexactexceptions !parentalcontrolfilter");
        int include = template.indexOf("include /etc/squid/ssl-temp-exceptions.conf");
        int bump = template.indexOf("ssl_bump bump");
        assertTrue(whitelist >= 0 && exact > whitelist && include > exact && include < bump);
        String reconfigure = readProjectFile("eblocker-icapserver/src/main/package/scripts/squid_reconfigure");
        assertTrue(reconfigure.contains("copy_ssl_exception_artifacts"));
        assertTrue(reconfigure.contains("sslexactexceptions"));
        assertTrue(reconfigure.contains("ssl-temp-exceptions"));
    }

    @Test
    void changedScriptsPassSyntaxChecks() throws Exception {
        Result squid = run("bash", "-n", script("squid_reconfigure").toString());
        assertEquals(0, squid.exitCode, squid.output);
        Result reset = run("bash", "-n", script("factory_reset").toString());
        assertEquals(0, reset.exitCode, reset.output);
    }

    private void deleteTree(Path root) throws IOException {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (var stream = Files.walk(root)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                }
            });
        }
    }
}
