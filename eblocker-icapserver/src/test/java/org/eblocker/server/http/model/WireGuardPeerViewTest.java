package org.eblocker.server.http.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardPeerViewTest {

    @Test
    void viewSanitizesStoredPolicyAndCarriesResolvedAllowedIps() {
        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(7);
        peer.setName("Phone");
        peer.setAllowedIp("10.13.13.2/32");
        peer.setAllowedIp6("fd12:3456:789a:1::2/128");
        peer.setPrivateKey("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        peer.setPresharedKey("BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=");
        peer.setTunnelMode(WireGuardTunnelMode.CUSTOM);
        peer.setCustomAllowedIps(List.of("10.1.2.3/8", "fd00::/8"));

        WireGuardPeerView view = WireGuardPeerView.fromPeer(peer, List.of("10.0.0.0/8"));
        assertEquals(WireGuardTunnelMode.CUSTOM, view.getTunnelMode());
        assertEquals(List.of("10.0.0.0/8", "fd00::/8"), view.getCustomAllowedIps());
        assertEquals(List.of("10.0.0.0/8"), view.getResolvedAllowedIps());
        assertEquals("10.13.13.2/32", view.getAllowedIp());
        assertEquals("fd12:3456:789a:1::2/128", view.getAllowedIp6());
    }

    @Test
    void invalidLegacyStoredRoutingReadsAsFullTunnel() {
        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(8);
        peer.setTunnelMode(WireGuardTunnelMode.CUSTOM);
        peer.setCustomAllowedIps(List.of("garbage"));
        WireGuardPeerView view = WireGuardPeerView.fromPeer(peer, List.of("0.0.0.0/0"));
        assertEquals(WireGuardTunnelMode.FULL_TUNNEL, view.getTunnelMode());
        assertTrue(view.getCustomAllowedIps().isEmpty());
        assertEquals(List.of("0.0.0.0/0"), view.getResolvedAllowedIps());

        WireGuardPeer defaultPeer = new WireGuardPeer();
        defaultPeer.setId(9);
        WireGuardPeerView defaultView = WireGuardPeerView.fromPeer(defaultPeer);
        assertEquals(WireGuardTunnelMode.FULL_TUNNEL, defaultView.getTunnelMode());
        assertTrue(defaultView.getCustomAllowedIps().isEmpty());
        assertEquals(List.of("0.0.0.0/0", "::/0"), defaultView.getResolvedAllowedIps());
    }

    @Test
    void viewSerializationNeverContainsSecrets() throws Exception {
        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(7);
        peer.setName("Phone");
        peer.setAllowedIp("10.13.13.2/32");
        peer.setAllowedIp6("fd12:3456:789a:1::2/128");
        peer.setPrivateKey("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        peer.setPresharedKey("BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=");
        peer.setPublicKey("CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC=");
        String json = new ObjectMapper().writeValueAsString(WireGuardPeerView.fromPeer(peer));
        assertFalse(json.contains("privateKey"));
        assertFalse(json.contains("presharedKey"));
        assertFalse(json.contains("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="));
        assertFalse(json.contains("BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB="));
        assertTrue(json.contains("resolvedAllowedIps"));
        assertTrue(json.contains("tunnelMode"));
    }
}
