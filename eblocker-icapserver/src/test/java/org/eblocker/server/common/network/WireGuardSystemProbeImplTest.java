package org.eblocker.server.common.network;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardSystemProbeImplTest {

    @TempDir
    Path tempDir;

    @Test
    void readsHostFactsUlaPrefixAndDnsReachability() throws Exception {
        Path route = tempDir.resolve("route");
        Files.writeString(route, "Iface\tDestination\tGateway\tFlags\neth0\t00000000\t0100000A\t0003\n",
                StandardCharsets.US_ASCII);
        Path forwarding = tempDir.resolve("forwarding");
        Files.writeString(forwarding, "1\n", StandardCharsets.US_ASCII);
        Path ip6tables = tempDir.resolve("ip6names");
        Files.writeString(ip6tables, "filter\nnat\n", StandardCharsets.US_ASCII);
        Path wgDir = tempDir.resolve("wireguard");
        Files.createDirectories(wgDir);

        try (ServerSocket listener = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))) {
            WireGuardSystemProbeImpl probe = new WireGuardSystemProbeImpl(route, forwarding,
                    ip6tables, wgDir, listener.getLocalPort());
            assertTrue(probe.isIpv4DefaultRoutePresent());
            assertTrue(probe.isIpv6ForwardingEnabled());
            assertTrue(probe.isIp6TablesNatAvailable());
            assertTrue(probe.isWireGuardConfigDirPresent());
            assertTrue(probe.isLocalDnsListenerReachable());
        }

        WireGuardSystemProbeImpl probeAfterClose = new WireGuardSystemProbeImpl(route, forwarding,
                ip6tables, wgDir, 1);
        assertFalse(probeAfterClose.isLocalDnsListenerReachable());
    }
}
