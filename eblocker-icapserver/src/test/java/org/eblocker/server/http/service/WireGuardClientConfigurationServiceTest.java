package org.eblocker.server.http.service;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.Result;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointType;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardClientConfigurationServiceTest {

    private static final String PRIVATE_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PRESHARED_KEY = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
    private static final String SERVER_PUBLIC_KEY = "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC=";
    private static final String ULA = "fd12:3456:789a:1::/64";
    private static final String PEER_ULA_7 = "fd12:3456:789a:1::7/128";

    private DataSource dataSource;
    private DynDnsService dynDnsService;
    private WireGuardServerControlService controlService;
    private WireGuardClientConfigurationService service;

    @BeforeEach
    void setUp() {
        dataSource = Mockito.mock(DataSource.class);
        dynDnsService = Mockito.mock(DynDnsService.class);
        controlService = Mockito.mock(WireGuardServerControlService.class);
        service = new WireGuardClientConfigurationService(dataSource, dynDnsService, controlService);
        Mockito.when(controlService.getPublicKey()).thenReturn(SERVER_PUBLIC_KEY);
        Mockito.when(controlService.getUlaPrefix()).thenReturn(ULA);
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(peer(7, "10.13.13.7/32"));
        Mockito.when(dataSource.get(WireGuardEndpointConfig.class))
                .thenReturn(new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "203.0.113.42"));
        Mockito.when(dataSource.save(Mockito.any(WireGuardEndpointConfig.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void liteRendersIpv4FullTunnelConfigWithoutDnsOrIpv6() {
        String config = service.renderClientConfig(7);
        assertEquals("[Interface]\n"
                + "PrivateKey = " + PRIVATE_KEY + "\n"
                + "Address = 10.13.13.7/32\n"
                + "\n"
                + "[Peer]\n"
                + "PublicKey = " + SERVER_PUBLIC_KEY + "\n"
                + "PresharedKey = " + PRESHARED_KEY + "\n"
                + "Endpoint = 203.0.113.42:51820\n"
                + "AllowedIPs = 0.0.0.0/0\n"
                + "PersistentKeepalive = 25\n", config);
        assertFalse(config.contains("DNS ="));
        assertFalse(config.contains("MTU ="));
        assertFalse(config.contains("::/0"));
        assertFalse(config.contains("fd12:3456"));
        assertFalse(config.contains("YOUR_DDNS_OR_IP"));
        assertEquals(WireGuardTunnelMode.FULL_TUNNEL, peer(7, "10.13.13.7/32").getTunnelMode());
    }

    @Test
    void fullFullTunnelRendersDualStackDnsAndMtu1280() {
        WireGuardClientConfigurationService full = fullService(() -> true);
        String config = full.renderClientConfig(7);
        assertEquals("[Interface]\n"
                + "PrivateKey = " + PRIVATE_KEY + "\n"
                + "Address = 10.13.13.7/32, " + PEER_ULA_7 + "\n"
                + "DNS = fd12:3456:789a:1::1, 10.13.13.1\n"
                + "MTU = 1280\n"
                + "\n"
                + "[Peer]\n"
                + "PublicKey = " + SERVER_PUBLIC_KEY + "\n"
                + "PresharedKey = " + PRESHARED_KEY + "\n"
                + "Endpoint = 203.0.113.42:51820\n"
                + "AllowedIPs = 0.0.0.0/0, ::/0\n"
                + "PersistentKeepalive = 25\n", config);
    }

    @Test
    void fullOmitDnsWhenDnsServerDisabledButKeepsIpv6AndMtu() {
        WireGuardClientConfigurationService full = fullService(() -> false);
        String config = full.renderClientConfig(7);
        assertFalse(config.contains("DNS ="));
        assertTrue(config.contains("Address = 10.13.13.7/32, " + PEER_ULA_7 + "\n"));
        assertTrue(config.contains("MTU = 1280\n"));
        assertTrue(config.contains("AllowedIPs = 0.0.0.0/0, ::/0\n"));
        assertFalse(full.isDnsPushActive());
    }

    @Test
    void qrPngContainsExactCanonicalClientConfig() throws Exception {
        String expected = service.renderClientConfig(7);
        byte[] png = service.renderClientConfigQrPng(7);
        assertTrue(png.length > 8);
        assertEquals((byte) 0x89, png[0]);
        assertEquals((byte) 0x50, png[1]);
        assertEquals((byte) 0x4e, png[2]);
        assertEquals((byte) 0x47, png[3]);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
        assertTrue(image != null);
        BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(
                new BufferedImageLuminanceSource(image)));
        Result decoded = new MultiFormatReader().decode(bitmap);
        assertEquals(expected, decoded.getText());
        assertFalse(decoded.getText().contains("DNS ="));
        assertFalse(decoded.getText().contains("::/0"));
    }

    @Test
    void rendersConfiguredHostnameEndpoint() {
        Mockito.when(dataSource.get(WireGuardEndpointConfig.class))
                .thenReturn(new WireGuardEndpointConfig(WireGuardEndpointType.DYN_DNS, "VPN.Example.org"));
        String config = service.renderClientConfig(7);
        assertTrue(config.contains("Endpoint = vpn.example.org:51820"));
    }

    @Test
    void rendersIpv6EndpointInBracketsForLiteAndFull() {
        Mockito.when(dataSource.get(WireGuardEndpointConfig.class))
                .thenReturn(new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "2001:db8::42"));
        assertTrue(service.renderClientConfig(7).contains("Endpoint = [2001:db8::42]:51820\n"));
        assertTrue(fullService(() -> true).renderClientConfig(7)
                .contains("Endpoint = [2001:db8::42]:51820\n"));

        WireGuardEndpointConfig normalized = service.setEndpointConfig(
                new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "[2001:0db8:0:0:0:0:0:42]"));
        assertEquals("2001:db8::42", normalized.getHost());
    }

    @Test
    void rendersEblockerDynDnsEndpoint() {
        Mockito.when(dataSource.get(WireGuardEndpointConfig.class))
                .thenReturn(new WireGuardEndpointConfig(WireGuardEndpointType.EBLOCKER_DYN_DNS, null));
        Mockito.when(dynDnsService.isEnabled()).thenReturn(true);
        Mockito.when(dynDnsService.getHostname()).thenReturn("test.eblocker.org");
        String config = service.renderClientConfig(7);
        assertTrue(config.contains("Endpoint = test.eblocker.org:51820"));
    }

    @Test
    void failsWhenEblockerDynDnsIsUnavailable() {
        Mockito.when(dataSource.get(WireGuardEndpointConfig.class))
                .thenReturn(new WireGuardEndpointConfig(WireGuardEndpointType.EBLOCKER_DYN_DNS, null));
        Mockito.when(dynDnsService.isEnabled()).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> service.renderClientConfig(7));
    }

    @Test
    void failsWhenEndpointConfigMissingOrInvalid() {
        Mockito.when(dataSource.get(WireGuardEndpointConfig.class)).thenReturn(null);
        assertThrows(IllegalStateException.class, () -> service.renderClientConfig(7));

        Mockito.when(dataSource.get(WireGuardEndpointConfig.class))
                .thenReturn(new WireGuardEndpointConfig(WireGuardEndpointType.DYN_DNS, "bad host!"));
        assertThrows(IllegalStateException.class, () -> service.renderClientConfig(7));
    }

    @Test
    void validatesPeerBeforeRendering() {
        WireGuardPeer invalidKey = peer(7, "10.13.13.7/32");
        invalidKey.setPrivateKey("invalid");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(invalidKey);
        assertThrows(IllegalStateException.class, () -> service.renderClientConfig(7));

        WireGuardPeer invalidAddress = peer(7, "10.13.13.1/32");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(invalidAddress);
        assertThrows(IllegalStateException.class, () -> service.renderClientConfig(7));

        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(null);
        assertThrows(IllegalArgumentException.class, () -> service.renderClientConfig(7));
    }

    @Test
    void fullRejectsMissingOrMismatchedPeerIpv6Address() {
        WireGuardPeer missing = peer(7, "10.13.13.7/32");
        missing.setAllowedIp6(null);
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(missing);
        assertThrows(IllegalStateException.class, () -> fullService(() -> true).renderClientConfig(7));

        WireGuardPeer wrongHost = peer(7, "10.13.13.7/32");
        wrongHost.setAllowedIp6("fd12:3456:789a:1::8/128");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(wrongHost);
        assertThrows(IllegalStateException.class, () -> fullService(() -> true).renderClientConfig(7));

        WireGuardPeer wrongUla = peer(7, "10.13.13.7/32");
        wrongUla.setAllowedIp6("fd12:3456:789a:2::7/128");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(wrongUla);
        assertThrows(IllegalStateException.class, () -> fullService(() -> true).renderClientConfig(7));
    }

    @Test
    void fullFailsClosedWhenAuthoritativeHelperUlaIsMissingOrThrows() {
        WireGuardClientConfigurationService full = fullService(() -> true);
        Mockito.doReturn(null).when(controlService).getUlaPrefix();
        assertThrows(IllegalStateException.class, () -> full.renderClientConfig(7));
        // Lite remains IPv4-only and does not need a helper ULA.
        assertTrue(service.renderClientConfig(7).contains("AllowedIPs = 0.0.0.0/0\n"));

        Mockito.doThrow(new IllegalStateException("helper failed")).when(controlService).getUlaPrefix();
        assertThrows(IllegalStateException.class, () -> full.renderClientConfig(7));
        assertTrue(service.renderClientConfig(7).contains("Address = 10.13.13.7/32\n"));

        // Invalid helper ULA also fails closed instead of deriving it from the peer.
        Mockito.doThrow(new IllegalArgumentException("invalid ULA")).when(controlService).getUlaPrefix();
        assertThrows(IllegalStateException.class, () -> full.renderClientConfig(7));
    }

    @Test
    void fullFailsClosedWhenPeerIpv6DoesNotMatchServerUla() {
        WireGuardClientConfigurationService full = fullService(() -> true);
        Mockito.doReturn("fd12:3456:789a:2::/64").when(controlService).getUlaPrefix();
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> full.renderClientConfig(7));
        assertTrue(exception.getMessage().contains("does not match"));
        Mockito.verify(controlService, Mockito.atLeastOnce()).getUlaPrefix();
    }

    @Test
    void liteRendersIpv4FullTunnelForStoredPolicyWhileKeepingStoredFields() {
        WireGuardPeer lanOnly = peer(7, "10.13.13.7/32");
        lanOnly.setTunnelMode(WireGuardTunnelMode.LAN_ONLY);
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(lanOnly);
        String lanConfig = service.renderClientConfig(7);
        assertTrue(lanConfig.contains("AllowedIPs = 0.0.0.0/0\n"));
        assertFalse(lanConfig.contains("192.168.0.0/16"));
        assertEquals(WireGuardTunnelMode.LAN_ONLY, lanOnly.getTunnelMode());

        WireGuardPeer custom = peer(7, "10.13.13.7/32");
        custom.setTunnelMode(WireGuardTunnelMode.CUSTOM);
        custom.setCustomAllowedIps(java.util.List.of("10.0.0.0/8", "fd00::/8"));
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(custom);
        String customConfig = service.renderClientConfig(7);
        assertTrue(customConfig.contains("AllowedIPs = 0.0.0.0/0\n"));
        assertEquals(java.util.List.of("10.0.0.0/8", "fd00::/8"), custom.getCustomAllowedIps());
        assertEquals(WireGuardTunnelMode.CUSTOM, custom.getTunnelMode());
    }

    @Test
    void fullRendersLanOnlyDualStackRoutesWithoutDns() {
        WireGuardClientConfigurationService full = fullService(() -> true);
        WireGuardPeer peer = peer(7, "10.13.13.7/32");
        peer.setTunnelMode(WireGuardTunnelMode.LAN_ONLY);
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(peer);

        String config = full.renderClientConfig(7);
        assertTrue(config.contains(
                "AllowedIPs = 192.168.0.0/16, 172.16.0.0/12, 10.0.0.0/8, 169.254.0.0/16, fc00::/7, fe80::/10\n"));
        assertFalse(config.contains("DNS ="));
        assertTrue(config.contains("MTU = 1280\n"));
        assertEquals(java.util.List.of("192.168.0.0/16", "172.16.0.0/12", "10.0.0.0/8",
                        "169.254.0.0/16", "fc00::/7", "fe80::/10"),
                full.resolveAllowedIps(peer));
    }

    @Test
    void fullRendersCustomMixedCanonicalRoutesAndDeduplicates() {
        WireGuardClientConfigurationService full = fullService(() -> true);
        WireGuardPeer peer = peer(7, "10.13.13.7/32");
        peer.setTunnelMode(WireGuardTunnelMode.CUSTOM);
        peer.setCustomAllowedIps(java.util.List.of(
                "10.1.2.3/8", "fd00:0:0:1::5/64", "10.0.0.0/8", "192.168.1.0/24"));
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(peer);

        String config = full.renderClientConfig(7);
        assertTrue(config.contains(
                "AllowedIPs = 10.0.0.0/8, fd00:0:0:1::/64, 192.168.1.0/24\n"));
        assertFalse(config.contains("DNS ="));
        assertEquals(java.util.List.of("10.0.0.0/8", "fd00:0:0:1::/64", "192.168.1.0/24"),
                full.resolveAllowedIps(peer));
    }

    @Test
    void fullAcceptsIpv6OnlyCustomRoutes() {
        WireGuardClientConfigurationService full = fullService(() -> true);
        WireGuardPeer peer = peer(7, "10.13.13.7/32");
        peer.setTunnelMode(WireGuardTunnelMode.CUSTOM);
        peer.setCustomAllowedIps(java.util.List.of("fd00:0:0:1::5/64", "2001:db8::/32"));
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(peer);

        String config = full.renderClientConfig(7);
        assertTrue(config.contains("AllowedIPs = fd00:0:0:1::/64, 2001:db8::/32\n"));
        assertEquals(java.util.List.of("fd00:0:0:1::/64", "2001:db8::/32"),
                full.resolveAllowedIps(peer));
    }

    @Test
    void fullTunnelFallsBackForInvalidStoredPolicy() {
        WireGuardClientConfigurationService full = fullService(() -> true);
        WireGuardPeer peer = peer(7, "10.13.13.7/32");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(peer);
        String config = full.renderClientConfig(7);
        assertTrue(config.contains("AllowedIPs = 0.0.0.0/0, ::/0\n"));
        assertTrue(config.contains("DNS = "));
        assertEquals(java.util.List.of("0.0.0.0/0", "::/0"), full.resolveAllowedIps(peer));

        peer.setTunnelMode(WireGuardTunnelMode.CUSTOM);
        peer.setCustomAllowedIps(java.util.List.of("not-a-cidr"));
        String fallback = full.renderClientConfig(7);
        assertTrue(fallback.contains("AllowedIPs = 0.0.0.0/0, ::/0\n"));
        assertEquals(java.util.List.of("0.0.0.0/0", "::/0"), full.resolveAllowedIps(peer));
    }

    @Test
    void effectiveMtuAndDnsPushPerMode() {
        assertEquals(1420, service.getEffectiveMtu());
        assertFalse(service.isDnsPushActive());
        assertEquals(1280, fullService(() -> true).getEffectiveMtu());
        assertTrue(fullService(() -> true).isDnsPushActive());
        assertFalse(fullService(() -> false).isDnsPushActive());
    }

    private WireGuardClientConfigurationService fullService(java.util.function.BooleanSupplier dnsEnabled) {
        return new WireGuardClientConfigurationService(dataSource, dynDnsService, controlService,
                () -> WireGuardExperimentMode.FULL, dnsEnabled);
    }

    @Test
    void endpointValidationNormalizesAndSaves() {
        WireGuardEndpointConfig saved = service.setEndpointConfig(
                new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "203.0.113.42"));
        assertEquals(WireGuardEndpointType.FIXED_IP, saved.getType());
        assertEquals("203.0.113.42", saved.getHost());
        ArgumentCaptor<WireGuardEndpointConfig> captor = ArgumentCaptor.forClass(WireGuardEndpointConfig.class);
        Mockito.verify(dataSource).save(captor.capture());
        assertEquals("203.0.113.42", captor.getValue().getHost());

        WireGuardEndpointConfig dynDns = service.setEndpointConfig(
                new WireGuardEndpointConfig(WireGuardEndpointType.DYN_DNS, "VPN.Example.org"));
        assertEquals("vpn.example.org", dynDns.getHost());

        WireGuardEndpointConfig eblocker = service.setEndpointConfig(
                new WireGuardEndpointConfig(WireGuardEndpointType.EBLOCKER_DYN_DNS, "ignored"));
        assertEquals(WireGuardEndpointType.EBLOCKER_DYN_DNS, eblocker.getType());
        assertEquals(null, eblocker.getHost());

        WireGuardEndpointConfig ipv6 = service.setEndpointConfig(
                new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "2001:DB8::1"));
        assertEquals("2001:db8::1", ipv6.getHost());
        WireGuardEndpointConfig bracketed = service.setEndpointConfig(
                new WireGuardEndpointConfig(WireGuardEndpointType.DYN_DNS, "[fd00::42]"));
        assertEquals("fd00::42", bracketed.getHost());
    }

    @Test
    void rejectsInvalidEndpointPortSchemePathZoneAndMissingType() {
        for (String invalid : List.of("vpn.example.org:51820", "https://vpn.example.org",
                "vpn.example.org/path", "[2001:db8::1", "2001:db8::1]", "fe80::1%eth0",
                "2001:db8::zz", "bad host!")) {
            assertThrows(IllegalArgumentException.class, () -> service.setEndpointConfig(
                    new WireGuardEndpointConfig(WireGuardEndpointType.DYN_DNS, invalid)), invalid);
            assertThrows(IllegalArgumentException.class, () -> service.setEndpointConfig(
                    new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, invalid)), invalid);
        }
        assertThrows(IllegalArgumentException.class, () -> service.setEndpointConfig(
                new WireGuardEndpointConfig(null, "203.0.113.42")));
        assertThrows(IllegalArgumentException.class, () -> service.setEndpointConfig(null));
    }

    @Test
    void rejectsEndpointWhenPersistenceFails() {
        Mockito.when(dataSource.save(Mockito.any(WireGuardEndpointConfig.class))).thenReturn(null);
        assertThrows(IllegalStateException.class, () -> service.setEndpointConfig(
                new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "203.0.113.42")));

        Mockito.when(dataSource.save(Mockito.any(WireGuardEndpointConfig.class)))
                .thenThrow(new IllegalStateException("redis down"));
        assertThrows(IllegalStateException.class, () -> service.setEndpointConfig(
                new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "203.0.113.42")));
    }

    @Test
    void getEndpointConfigReturnsEmptyModelWhenUnset() {
        Mockito.when(dataSource.get(WireGuardEndpointConfig.class)).thenReturn(null);
        WireGuardEndpointConfig config = service.getEndpointConfig();
        assertEquals(null, config.getType());
        assertEquals(null, config.getHost());
    }

    private WireGuardPeer peer(int id, String allowedIp) {
        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(id);
        peer.setName("Peer " + id);
        peer.setAllowedIp(allowedIp);
        peer.setAllowedIp6(PEER_ULA_7);
        peer.setPrivateKey(PRIVATE_KEY);
        peer.setPublicKey(PRESHARED_KEY);
        peer.setPresharedKey(PRESHARED_KEY);
        return peer;
    }
}
