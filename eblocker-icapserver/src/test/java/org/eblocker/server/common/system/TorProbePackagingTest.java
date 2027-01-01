package org.eblocker.server.common.system;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TorProbePackagingTest {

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

    private static Path script() {
        return projectRoot().resolve("eblocker-icapserver/src/main/package/scripts/eblocker-tor-probe");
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
    void helperScriptIsPackagedExecutableAndHasValidShellSyntax() throws Exception {
        Path script = script();
        assertTrue(Files.isRegularFile(script));
        Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(script);
        assertTrue(permissions.contains(PosixFilePermission.OWNER_EXECUTE));
        assertTrue(permissions.contains(PosixFilePermission.GROUP_EXECUTE));
        assertTrue(permissions.contains(PosixFilePermission.OTHERS_EXECUTE));
        assertEquals(0, run("bash", "-n", script.toString()).exitCode);

        String source = Files.readString(script, StandardCharsets.UTF_8);
        assertTrue(source.startsWith("#!/bin/bash"));
        assertTrue(source.contains("set -euo pipefail"));
        assertTrue(source.contains("NETNS=\"eb-tor-probe\""));
        assertTrue(source.contains("HOST_LINK=\"ebtorp0\""));
        assertTrue(source.contains("NS_LINK=\"ebtorp1\""));
        assertTrue(source.contains("cmd_setup"));
        assertTrue(source.contains("probe-v4"));
        assertTrue(source.contains("probe-v6"));
        assertTrue(source.contains("teardown"));
        assertTrue(source.contains("validate_ipv4"));
        assertTrue(source.contains("validate_ipv6"));
        assertTrue(source.contains("validate_port"));
        assertTrue(source.contains("validate_timeout"));
        assertTrue(source.contains("validate_mode"));
        assertTrue(source.contains("ipv4.eblocker.org"));
        assertTrue(source.contains("ipv6.eblocker.org"));
        assertTrue(source.contains("\"connected\""));
        assertTrue(source.contains("\"refused_dns\""));
        assertTrue(source.contains("\"servfail\""));
        assertTrue(source.contains("\"timeout_dns\""));
        assertTrue(source.contains("ip netns exec") || source.contains("\"$IP_BIN\" netns exec"));
        assertFalse(source.contains("tcpdump"));
        assertFalse(source.contains("tshark"));
        assertFalse(source.contains("pcap"));
        assertFalse(source.contains("eval "));
        assertFalse(source.contains("nslookup"));
        assertFalse(source.contains("curl "));
        assertFalse(source.contains("wget "));
    }

    @Test
    void helperRejectsInvalidArgumentsBeforeTouchingNetworkState() throws Exception {
        Path script = script();
        Result badSource = run("bash", script.toString(), "probe-v4", "bad", "192.168.1.1", "53", "100", "tcp");
        assertEquals(2, badSource.exitCode, badSource.output);
        assertTrue(badSource.output.contains("\"error\":\"invalid_source\""), badSource.output);

        Result badPort = run("bash", script.toString(), "probe-v4", "192.168.1.5", "192.168.1.1",
                "0", "100", "tcp");
        assertEquals(2, badPort.exitCode, badPort.output);
        assertTrue(badPort.output.contains("\"error\":\"invalid_port\""), badPort.output);

        Result badTimeout = run("bash", script.toString(), "probe-v4", "192.168.1.5", "192.168.1.1",
                "53", "99999", "tcp");
        assertEquals(2, badTimeout.exitCode, badTimeout.output);
        assertTrue(badTimeout.output.contains("\"error\":\"invalid_timeout\""), badTimeout.output);

        Result badMode = run("bash", script.toString(), "probe-v4", "192.168.1.5", "192.168.1.1",
                "53", "100", "udp");
        assertEquals(2, badMode.exitCode, badMode.output);
        assertTrue(badMode.output.contains("\"error\":\"invalid_mode\""), badMode.output);

        Result badArgs = run("bash", script.toString(), "probe-v4", "192.168.1.5");
        assertEquals(2, badArgs.exitCode, badArgs.output);
        assertTrue(badArgs.output.contains("\"error\":\"invalid_arguments\""), badArgs.output);

        Result badCommand = run("bash", script.toString(), "probe-v5");
        assertEquals(2, badCommand.exitCode, badCommand.output);
        assertTrue(badCommand.output.contains("\"error\":\"invalid_command\""), badCommand.output);

        Result setupExtra = run("bash", script.toString(), "setup", "extra");
        assertEquals(2, setupExtra.exitCode, setupExtra.output);
        assertTrue(setupExtra.output.contains("\"error\":\"invalid_arguments\""), setupExtra.output);
    }

    @Test
    void helperIsInScriptWrapperWhitelistAndPackagedIntoScriptsDirectory() throws IOException {
        String pom = readProjectFile("eblocker-icapserver/pom.xml");
        assertTrue(pom.contains("<directory>src/main/package/scripts</directory>"));
        assertTrue(pom.contains("<outputDirectory>${project.build.directory}/package/scripts</outputDirectory>"));
        assertTrue(pom.contains("<prefix>/opt/eblocker-icap/scripts</prefix>"));
        assertTrue(pom.contains("<filemode>755</filemode>"));

        String wrapper = readProjectFile("subprojects/eblocker-network-tools/script_wrapper.c");
        assertTrue(wrapper.contains("const char* basepath = \"/opt/eblocker-icap/scripts/\";"));
        assertTrue(wrapper.contains("realpath(path_input, path_real)"));
        assertTrue(wrapper.contains("strncmp(path_input, path_real, PATH_MAX)"));

        String client = readProjectFile(
                "eblocker-icapserver/src/main/java/org/eblocker/server/common/tor/TorDeviceProbeService.java");
        assertTrue(client.contains("SCRIPT_NAME = \"eblocker-tor-probe\""));
        assertTrue(client.contains("SCRIPT_NAME"));
        assertTrue(Files.isRegularFile(script()));
        assertFalse(script().getFileName().toString().contains("/"));
    }
}
