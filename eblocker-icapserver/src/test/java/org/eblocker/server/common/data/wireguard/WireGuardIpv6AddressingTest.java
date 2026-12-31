package org.eblocker.server.common.data.wireguard;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardIpv6AddressingTest {

    private static final String ULA = "fd12:3456:789a:1::/64";

    @Test
    void validatesAndCanonicalizesLocalUseUla64Prefixes() {
        assertEquals(ULA, WireGuardIpv6Addressing.canonicalUlaPrefix("FD12:3456:789A:0001:0000:0000:0000:0000/64"));
        assertTrue(WireGuardIpv6Addressing.isValidUlaPrefix(ULA));
        assertTrue(WireGuardIpv6Addressing.isValidUlaPrefix("fd00:1:2:3::/64"));
        assertFalse(WireGuardIpv6Addressing.isValidUlaPrefix("fc00::/64"));
        assertFalse(WireGuardIpv6Addressing.isValidUlaPrefix("fd12:3456:789a:1::/48"));
        assertFalse(WireGuardIpv6Addressing.isValidUlaPrefix("fd12:3456:789a:1::1/64"));
        assertFalse(WireGuardIpv6Addressing.isValidUlaPrefix("fe80::/64"));
        assertFalse(WireGuardIpv6Addressing.isValidUlaPrefix("2001:db8::/64"));
        assertFalse(WireGuardIpv6Addressing.isValidUlaPrefix("fd12:3456:789a:1::/64%eth0"));
        assertFalse(WireGuardIpv6Addressing.isValidUlaPrefix(" " + ULA));
        assertFalse(WireGuardIpv6Addressing.isValidUlaPrefix(null));
        assertThrows(IllegalArgumentException.class, () -> WireGuardIpv6Addressing.parseUlaPrefix("fc00::/64"));
    }

    @Test
    void derivesServerAndPeerAddressesWithMatchingIpv4HostNumber() {
        assertEquals("fd12:3456:789a:1::1", WireGuardIpv6Addressing.serverAddress(ULA));
        assertEquals("fd12:3456:789a:1::1/64", WireGuardIpv6Addressing.serverAddressCidr(ULA));
        assertEquals("fd12:3456:789a:1::2", WireGuardIpv6Addressing.peerAddress(ULA, 2));
        assertEquals("fd12:3456:789a:1::a", WireGuardIpv6Addressing.peerAddress(ULA, 10));
        assertEquals("fd12:3456:789a:1::fe", WireGuardIpv6Addressing.peerAddress(ULA, 254));
        assertEquals("fd12:3456:789a:1::a/128", WireGuardIpv6Addressing.peerAddressCidr(ULA, 10));
        assertThrows(IllegalArgumentException.class, () -> WireGuardIpv6Addressing.peerAddress(ULA, 1));
        assertThrows(IllegalArgumentException.class, () -> WireGuardIpv6Addressing.peerAddress(ULA, 0));
        assertThrows(IllegalArgumentException.class, () -> WireGuardIpv6Addressing.peerAddress(ULA, 255));
    }

    @Test
    void validatesPeerIpv6AgainstUlaAndIpv4Host() {
        assertEquals(2, WireGuardIpv6Addressing.ipv4PeerHost("10.13.13.2/32"));
        assertEquals(254, WireGuardIpv6Addressing.ipv4PeerHost("10.13.13.254/32"));
        assertEquals(-1, WireGuardIpv6Addressing.ipv4PeerHost("10.13.13.1/32"));
        assertEquals(-1, WireGuardIpv6Addressing.ipv4PeerHost("10.13.13.255/32"));
        assertEquals(-1, WireGuardIpv6Addressing.ipv4PeerHost("10.13.13.02/32"));
        assertEquals(-1, WireGuardIpv6Addressing.ipv4PeerHost("10.13.13.2/24"));
        assertEquals(-1, WireGuardIpv6Addressing.ipv4PeerHost(" 10.13.13.2/32"));

        assertTrue(WireGuardIpv6Addressing.isPeerIpv6ForIpv4(
                "fd12:3456:789a:1::a/128", ULA, "10.13.13.10/32"));
        assertFalse(WireGuardIpv6Addressing.isPeerIpv6ForIpv4(
                "fd12:3456:789a:1::10/128", ULA, "10.13.13.10/32"));
        assertFalse(WireGuardIpv6Addressing.isPeerIpv6ForIpv4(
                "fd12:3456:789a:2::a/128", ULA, "10.13.13.10/32"));
        assertFalse(WireGuardIpv6Addressing.isPeerIpv6ForIpv4(null, ULA, "10.13.13.10/32"));
        assertFalse(WireGuardIpv6Addressing.isPeerIpv6ForIpv4(
                "fd12:3456:789a:1::a/128", "fc00::/64", "10.13.13.10/32"));
    }

    @Test
    void extractsUlaPrefixFromPeerCidrAndChecksOverlap() {
        assertEquals(ULA, WireGuardIpv6Addressing.ulaPrefixFromPeerCidr("fd12:3456:789a:1::fe/128"));
        assertThrows(IllegalArgumentException.class,
                () -> WireGuardIpv6Addressing.ulaPrefixFromPeerCidr("fd12:3456:789a:1::1/64"));

        Ipv6Cidr ula = Ipv6Cidr.parse(ULA);
        assertTrue(ula.overlaps(Ipv6Cidr.parse("fd12:3456:789a:1::/64")));
        assertTrue(ula.overlaps(Ipv6Cidr.parse("fd12:3456:789a:0::/63")));
        assertTrue(ula.overlaps(Ipv6Cidr.parse("fd00::/8")));
        assertFalse(ula.overlaps(Ipv6Cidr.parse("fd12:3456:789b::/64")));
        assertFalse(ula.overlaps(Ipv6Cidr.parse("2a00:1111::/64")));
        assertFalse(ula.overlaps(null));
    }
}
