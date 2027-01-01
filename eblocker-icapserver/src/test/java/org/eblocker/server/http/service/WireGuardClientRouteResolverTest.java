package org.eblocker.server.http.service;

import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardClientRouteResolverTest {

    @Test
    void fullTunnelResolvesIpv4OnlyInPhaseTwoAAndDualStackWhenIpv6Activates() {
        assertEquals(List.of("0.0.0.0/0"),
                WireGuardClientRouteResolver.resolveAllowedIps(WireGuardTunnelMode.FULL_TUNNEL, List.of()));
        assertEquals(List.of("0.0.0.0/0"),
                WireGuardClientRouteResolver.resolveAllowedIps(WireGuardTunnelMode.FULL_TUNNEL, List.of(), false));
        assertEquals(List.of("0.0.0.0/0", "::/0"),
                WireGuardClientRouteResolver.resolveAllowedIps(WireGuardTunnelMode.FULL_TUNNEL, List.of(), true));
    }

    @Test
    void lanOnlyResolvesStaticPrivateAndLinkLocalRoutes() {
        List<String> ipv4 = WireGuardClientRouteResolver.resolveAllowedIps(WireGuardTunnelMode.LAN_ONLY, List.of());
        assertEquals(List.of("192.168.0.0/16", "172.16.0.0/12", "10.0.0.0/8", "169.254.0.0/16"), ipv4);

        List<String> dualStack = WireGuardClientRouteResolver.resolveAllowedIps(
                WireGuardTunnelMode.LAN_ONLY, List.of(), true);
        assertEquals(List.of("192.168.0.0/16", "172.16.0.0/12", "10.0.0.0/8", "169.254.0.0/16",
                "fc00::/7", "fe80::/10"), dualStack);
        assertFalse(dualStack.contains("2000::/3"));
        assertTrue(dualStack.stream().noneMatch(route -> route.startsWith("2000:")));
        assertEquals(dualStack.subList(4, 6), WireGuardClientRouteResolver.lanOnlyIpv6Routes());
    }

    @Test
    void customResolvesCanonicalMixedCidrsActiveOnlyWhenIpv6IsOn() {
        List<String> stored = List.of("10.1.2.3/8", "fd00:0:0:1::5/64", "10.0.0.0/8", "192.168.1.42/24");
        assertEquals(List.of("10.0.0.0/8", "192.168.1.0/24"),
                WireGuardClientRouteResolver.resolveAllowedIps(WireGuardTunnelMode.CUSTOM, stored));
        assertEquals(List.of("10.0.0.0/8", "fd00:0:0:1::/64", "192.168.1.0/24"),
                WireGuardClientRouteResolver.resolveAllowedIps(WireGuardTunnelMode.CUSTOM, stored, true));
    }

    @Test
    void customAcceptsExplicitFullTunnelCidrs() {
        assertEquals(List.of("0.0.0.0/0", "::/0"), WireGuardClientRouteResolver.resolveAllowedIps(
                WireGuardTunnelMode.CUSTOM, List.of("0.0.0.0/0", "::/0"), true));
        assertEquals(List.of("0.0.0.0/0"), WireGuardClientRouteResolver.resolveAllowedIps(
                WireGuardTunnelMode.CUSTOM, List.of("0.0.0.0/0", "::/0")));
    }

    @Test
    void invalidLegacyStoredPolicyFallsBackToFullTunnel() {
        assertEquals(WireGuardTunnelMode.FULL_TUNNEL, WireGuardClientRouteResolver.effectiveMode(
                WireGuardTunnelMode.CUSTOM, List.of()));
        assertEquals(WireGuardTunnelMode.FULL_TUNNEL, WireGuardClientRouteResolver.effectiveMode(
                WireGuardTunnelMode.CUSTOM, List.of("garbage")));
        assertEquals(WireGuardTunnelMode.CUSTOM, WireGuardClientRouteResolver.effectiveMode(
                WireGuardTunnelMode.CUSTOM, List.of("fd00::/8")));
        assertEquals(List.of("fd00::/8"), WireGuardClientRouteResolver.resolveAllowedIps(
                WireGuardTunnelMode.CUSTOM, List.of("fd00::/8"), true));
        assertEquals(List.of("0.0.0.0/0"), WireGuardClientRouteResolver.resolveAllowedIps(
                WireGuardTunnelMode.CUSTOM, List.of("fd00::/8"), false));
        assertEquals(WireGuardTunnelMode.FULL_TUNNEL, WireGuardClientRouteResolver.effectiveMode(
                WireGuardTunnelMode.LAN_ONLY, List.of("10.0.0.0/8")));
        assertEquals(List.of("0.0.0.0/0"), WireGuardClientRouteResolver.resolveAllowedIps(
                WireGuardTunnelMode.CUSTOM, List.of("garbage")));
        assertTrue(WireGuardClientRouteResolver.effectiveCustomAllowedIps(
                WireGuardTunnelMode.CUSTOM, List.of("garbage")).isEmpty());
        assertEquals(List.of(), WireGuardClientRouteResolver.effectiveCustomAllowedIps(
                WireGuardTunnelMode.FULL_TUNNEL, List.of()));
    }

    @Test
    void storedPeerPolicyIsSanitizedAndLiteForcesFullTunnel() {
        WireGuardPeer peer = new WireGuardPeer();
        peer.setTunnelMode(WireGuardTunnelMode.CUSTOM);
        peer.setCustomAllowedIps(List.of("10.1.2.3/8", "fd00::1/8"));
        assertEquals(WireGuardTunnelMode.CUSTOM, WireGuardClientRouteResolver.effectiveMode(
                peer.getTunnelMode(), peer.getCustomAllowedIps()));
        assertEquals(List.of("10.0.0.0/8", "fd00::/8"),
                WireGuardClientRouteResolver.resolveAllowedIpsForPeer(peer, true));
        assertEquals(List.of("10.0.0.0/8"),
                WireGuardClientRouteResolver.resolveAllowedIpsForPeer(peer, true, false));
        assertEquals(List.of("10.0.0.0/8", "fd00::/8"),
                WireGuardClientRouteResolver.resolveAllowedIpsForPeer(peer, true, true));

        assertEquals(List.of("0.0.0.0/0"), WireGuardClientRouteResolver.resolveAllowedIpsForPeer(peer, false));
        assertEquals(List.of("0.0.0.0/0"), WireGuardClientRouteResolver.resolveAllowedIpsForPeer(peer, false, true));
        assertEquals(List.of("10.0.0.0/8", "fd00::/8"), WireGuardClientRouteResolver.effectiveCustomAllowedIps(
                peer.getTunnelMode(), peer.getCustomAllowedIps()));
    }

    @Test
    void liteAllowedIpsAreIpv4FullTunnel() {
        assertEquals(List.of("0.0.0.0/0"), WireGuardClientRouteResolver.liteAllowedIps());
    }
}
