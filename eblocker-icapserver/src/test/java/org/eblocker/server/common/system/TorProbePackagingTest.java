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
        assertTrue(source.contains("\"send_failed\""));
        assertTrue(source.contains("\"unexpected_answer\""));
        assertTrue(source.contains("\"unexpected_response\""));
        assertTrue(source.contains("unshare"));
        assertTrue(source.contains("nsenter"));
        assertTrue(source.contains("start_holder"));
        assertTrue(source.contains("try_start_userns_holder"));
        assertTrue(source.contains("uid_map"));
        assertTrue(source.contains("gid_map"));
        assertTrue(source.contains("-Un"));
        assertTrue(source.contains("nsenter"));
        assertTrue(source.contains("PID_FILE"));
        assertTrue(source.contains("holder_alive"));
        assertTrue(source.contains("holder_cmd"));
        assertFalse(source.contains("ip netns add"));
        assertFalse(source.contains("netns exec"));
        assertTrue(source.contains("check_caller"));
        assertTrue(source.contains("unauthorized_caller"));
        assertTrue(source.contains("source_not_allowed"));
        assertTrue(source.contains("destination_not_allowed"));
        assertTrue(source.contains("source_route_conflict"));
        assertTrue(source.contains("source_neighbor_conflict"));
        assertTrue(source.contains("TARGETS_FILE"));
        assertTrue(source.contains("STRICT_STATE_FILE"));
        assertTrue(source.contains("flock"));
        assertTrue(source.contains("STATE_FILE"));
        assertTrue(source.contains("cleanup_from_state_file"));
        assertTrue(source.contains("start_watchdog"));
        assertFalse(source.contains("local end=$((SECONDS"));
        assertTrue(source.contains("end=$((SECONDS + timeout_s))"));
        assertTrue(source.contains("OWNER_FILE=\"/run/eblocker-tor-probe.owner\""));
        assertTrue(source.contains("read_owner_generation"));
        assertTrue(source.contains("bump_owner_generation"));
        assertTrue(source.contains("start_watchdog \"$timeout_ms\" \"$probe_generation\""));
        assertTrue(source.contains("flock -n 7"));
        assertTrue(source.contains("current_generation=\"$(read_owner_generation)\""));
        assertTrue(source.contains("expected_generation"));
        assertTrue(source.contains("2>/dev/null 9>&- <<'PY' &"));
        assertTrue(source.contains("cleanup_runtime_artifacts"));
        assertTrue(source.contains("stop_holder"));
        assertTrue(source.contains("kill -TERM"));
        assertTrue(source.contains("rm -f \"$STATE_FILE\" \"$PID_FILE\""));
        assertTrue(source.contains("route add"));
        assertTrue(source.contains("question_matches"));
        assertTrue(source.contains("sock.connect"));
        assertFalse(source.contains("tcpdump"));
        assertFalse(source.contains("tshark"));
        assertFalse(source.contains("pcap"));
        assertFalse(source.contains("eval "));
        assertFalse(source.contains("nslookup"));
        assertFalse(source.contains("curl "));
        assertFalse(source.contains("wget "));
    }

    @Test
    void watchdogOwnershipSmokeTestIsExecutableAndWiredIntoCi() throws Exception {
        Path smoke = projectRoot().resolve("tests/ci/test-tor-probe-watchdog.sh");
        assertTrue(Files.isRegularFile(smoke));
        assertTrue(Files.isExecutable(smoke));
        assertEquals(0, run("bash", "-n", smoke.toString()).exitCode);
        String source = Files.readString(smoke, StandardCharsets.UTF_8);
        assertTrue(source.startsWith("#!/usr/bin/env bash"));
        assertTrue(source.contains("stale watchdog left live new holder/veth/state intact"));
        assertTrue(source.contains("stale watchdog left new holder/veth intact without an active probe"));
        assertTrue(source.contains("stale watchdog cleaned dead-probe holder/veth/route/state residue"));
        assertTrue(source.contains("kill -KILL \"$OLD_PROBE_PID\""));
        String verify = readProjectFile(".github/workflows/verify.yml");
        assertTrue(verify.contains("sudo bash tests/ci/test-tor-probe-watchdog.sh"));
    }

    @Test
    void probeIngressFirewallSmokeTestIsExecutableAndWiredIntoCi() throws Exception {
        Path smoke = projectRoot().resolve("tests/ci/test-tor-probe-ingress.sh");
        assertTrue(Files.isRegularFile(smoke));
        assertTrue(Files.isExecutable(smoke));
        assertEquals(0, run("bash", "-n", smoke.toString()).exitCode);
        String source = Files.readString(smoke, StandardCharsets.UTF_8);
        assertTrue(source.startsWith("#!/usr/bin/env bash"));
        assertTrue(source.contains("active device_dns reaches eBlocker DNS"));
        assertTrue(source.contains("active device_tcp follows Tor DNAT"));
        assertTrue(source.contains("ebtorp0 ingress is per-device scoped and fails closed"));
        assertTrue(source.contains("outage device_dns still reaches CoreDNS"));
        assertTrue(source.contains("-i ebtorp0"));
        String verify = readProjectFile(".github/workflows/verify.yml");
        assertTrue(verify.contains("sudo bash tests/ci/test-tor-probe-ingress.sh"));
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

    private static String extractProbePython(String source) {
        String marker = "<<'PY' &\n";
        int start = source.indexOf(marker);
        assertTrue(start >= 0, "probe python marker missing");
        start += marker.length();
        int end = source.indexOf("\nPY\n", start);
        assertTrue(end > start, "probe python terminator missing");
        return source.substring(start, end);
    }

    private static byte[] dnsQuestion(byte[] query) {
        int offset = 12;
        while (offset < query.length) {
            int length = query[offset] & 0xff;
            offset += 1;
            if (length == 0) {
                break;
            }
            offset += length;
        }
        return java.util.Arrays.copyOfRange(query, 12, Math.min(query.length, offset + 4));
    }

    private static byte[] dnsResponse(byte[] query, int rcode, boolean answerA, boolean wrongTid) {
        byte[] question = dnsQuestion(query);
        boolean withAnswer = answerA && rcode == 0;
        java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate(12 + question.length + (withAnswer ? 16 : 0));
        int tid = ((query[0] & 0xff) << 8) | (query[1] & 0xff);
        if (wrongTid) {
            tid ^= 0x0001;
        }
        buffer.putShort((short) tid);
        buffer.putShort((short) (0x8180 | (rcode & 0x0f)));
        buffer.putShort((short) 1);
        buffer.putShort((short) (withAnswer ? 1 : 0));
        buffer.putShort((short) 0);
        buffer.putShort((short) 0);
        buffer.put(question);
        if (withAnswer) {
            buffer.put((byte) 0xc0).put((byte) 0x0c);
            buffer.putShort((short) 1);
            buffer.putShort((short) 1);
            buffer.putInt(60);
            buffer.putShort((short) 4);
            buffer.put((byte) 192).put((byte) 0).put((byte) 2).put((byte) 10);
        }
        return buffer.array();
    }

    private static Result runDnsProbe(Path pythonFile, int port, java.util.function.Function<byte[], byte[]> responder)
            throws Exception {
        try (java.net.DatagramSocket server = new java.net.DatagramSocket(0, java.net.InetAddress.getByName("127.0.0.1"))) {
            int listenPort = server.getLocalPort();
            server.setSoTimeout(3000);
            Thread thread = new Thread(() -> {
                try {
                    byte[] buf = new byte[512];
                    java.net.DatagramPacket packet = new java.net.DatagramPacket(buf, buf.length);
                    server.receive(packet);
                    byte[] query = java.util.Arrays.copyOf(packet.getData(), packet.getLength());
                    byte[] response = responder.apply(query);
                    server.send(new java.net.DatagramPacket(response, response.length,
                            packet.getAddress(), packet.getPort()));
                } catch (Exception ignored) {
                    // probe assertions report failure
                }
            }, "fake-dns-server");
            thread.setDaemon(true);
            thread.start();
            Result result = run("python3", pythonFile.toString(), "v4", "127.0.0.1", "127.0.0.1",
                    Integer.toString(listenPort), "250", "dns");
            thread.join(2000);
            return result;
        }
    }

    @Test
    void embeddedDnsProbeValidatesTransactionQuestionAndClassifiesAnswers() throws Exception {
        String source = Files.readString(script(), StandardCharsets.UTF_8);
        Path dir = Files.createTempDirectory("tor-probe-python");
        Path pythonFile = dir.resolve("probe.py");
        Files.writeString(pythonFile, extractProbePython(source));

        Result answer = runDnsProbe(pythonFile, 0, query -> dnsResponse(query, 0, true, false));
        assertEquals(0, answer.exitCode, answer.output);
        assertTrue(answer.output.contains("\"result\":\"answer\""), answer.output);
        assertTrue(answer.output.contains("\"addresses\":[\"192.0.2.10\"]"), answer.output);

        Result refused = runDnsProbe(pythonFile, 0, query -> dnsResponse(query, 5, false, false));
        assertEquals(0, refused.exitCode, refused.output);
        assertTrue(refused.output.contains("\"result\":\"refused_dns\""), refused.output);

        Result emptyNoError = runDnsProbe(pythonFile, 0, query -> dnsResponse(query, 0, false, false));
        assertEquals(0, emptyNoError.exitCode, emptyNoError.output);
        assertTrue(emptyNoError.output.contains("\"result\":\"unexpected_answer\""), emptyNoError.output);

        Result nxdomain = runDnsProbe(pythonFile, 0, query -> dnsResponse(query, 3, false, false));
        assertEquals(0, nxdomain.exitCode, nxdomain.output);
        assertTrue(nxdomain.output.contains("\"result\":\"unexpected_answer\""), nxdomain.output);

        Result wrongTid = runDnsProbe(pythonFile, 0, query -> dnsResponse(query, 5, false, true));
        assertEquals(0, wrongTid.exitCode, wrongTid.output);
        assertTrue(wrongTid.output.contains("\"result\":\"unexpected_response\""), wrongTid.output);

        Result wrongQuestion = runDnsProbe(pythonFile, 0, query -> {
            byte[] response = dnsResponse(query, 5, false, false);
            response[13] = (byte) (response[13] ^ 0x01);
            return response;
        });
        assertEquals(0, wrongQuestion.exitCode, wrongQuestion.output);
        assertTrue(wrongQuestion.output.contains("\"result\":\"unexpected_response\""), wrongQuestion.output);
    }


    @Test
    void packagedTorTemplateEnablesLoopbackHttpTunnelPortForProbe() throws IOException {
        String template = readProjectFile("eblocker-icapserver/src/main/package/conf/torrc.template");
        assertTrue(template.contains("TransPort 0.0.0.0:12346"));
        assertTrue(template.contains("HTTPTunnelPort 127.0.0.1:12347"));
        assertTrue(template.contains("DNSPort 0.0.0.0:9053"));
    }


    @Test
    void coreDnsPackageBumpAndPluginSourcesAreWiredForStrictRefuseAndCacheBins() throws IOException {
        String changelog = readProjectFile("subprojects/eblocker-coredns/debian/changelog");
        String firstLine = changelog.split("\\R", 2)[0];
        assertTrue(firstLine.startsWith("eblocker-coredns (0.9-14)"), firstLine);
        String makefile = readProjectFile("subprojects/eblocker-coredns/Makefile");
        assertTrue(makefile.contains("strictrefuse/setup.go"));
        assertTrue(makefile.contains("cachestats/setup.go"));
        assertTrue(makefile.contains("cachestats/cachestats.go"));
        String mainGo = readProjectFile("subprojects/eblocker-coredns/eblocker-coredns.go");
        assertTrue(mainGo.contains("eblocker-coredns/strictrefuse"));
        assertTrue(mainGo.contains("eblocker-coredns/cachestats"));
        String rpi = readProjectFile("tools/rpi/build-rpi-image.sh");
        assertTrue(rpi.contains("EXPECTED_COREDNS_VERSION=\"${EBLOCKER_EXPECTED_COREDNS_VERSION-0.9-14}\""));
    }

}
