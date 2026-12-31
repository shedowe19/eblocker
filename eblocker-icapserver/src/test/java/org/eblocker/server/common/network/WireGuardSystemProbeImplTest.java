package org.eblocker.server.common.network;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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
        Path wg6 = wgDir.resolve("wg0.ip6");
        Files.writeString(wg6, "fd12:3456:789a:1::/64\n", StandardCharsets.US_ASCII);

        try (ServerSocket listener = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))) {
            WireGuardSystemProbeImpl probe = new WireGuardSystemProbeImpl(route, forwarding,
                    ip6tables, wgDir, wg6, listener.getLocalPort());
            assertTrue(probe.isIpv4DefaultRoutePresent());
            assertTrue(probe.isIpv6ForwardingEnabled());
            assertTrue(probe.isIp6TablesNatAvailable());
            assertTrue(probe.isWireGuardConfigDirPresent());
            assertEquals("fd12:3456:789a:1::/64", probe.readWireGuardIpv6Prefix());
            assertTrue(probe.isLocalDnsListenerReachable());
        }

        WireGuardSystemProbeImpl probeAfterClose = new WireGuardSystemProbeImpl(route, forwarding,
                ip6tables, wgDir, wg6, 1);
        assertFalse(probeAfterClose.isLocalDnsListenerReachable());

        Files.delete(wg6);
        assertNull(probeAfterClose.readWireGuardIpv6Prefix());
        Files.writeString(wg6, "   \n", StandardCharsets.US_ASCII);
        assertNull(probeAfterClose.readWireGuardIpv6Prefix());
    }
}
