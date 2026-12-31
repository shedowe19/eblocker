package org.eblocker.server.http.service;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.Result;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointType;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardClientConfigurationServiceTest {

    private static final String PRIVATE_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PRESHARED_KEY = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
    private static final String SERVER_PUBLIC_KEY = "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC=";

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
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(peer(7, "10.13.13.7/32"));
        Mockito.when(dataSource.get(WireGuardEndpointConfig.class))
                .thenReturn(new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "203.0.113.42"));
        Mockito.when(dataSource.save(Mockito.any(WireGuardEndpointConfig.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void rendersIpv4FullTunnelConfigWithoutDnsOrIpv6() {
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
        assertFalse(config.contains("::/0"));
        assertFalse(config.contains("YOUR_DDNS_OR_IP"));
        assertEquals(WireGuardTunnelMode.FULL_TUNNEL, peer(7, "10.13.13.7/32").getTunnelMode());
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
    void fullRendersLanOnlyIpv4RoutesOnly() {
        WireGuardClientConfigurationService full = fullService();
        WireGuardPeer peer = peer(7, "10.13.13.7/32");
        peer.setTunnelMode(WireGuardTunnelMode.LAN_ONLY);
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(peer);

        String config = full.renderClientConfig(7);
        assertTrue(config.contains(
                "AllowedIPs = 192.168.0.0/16, 172.16.0.0/12, 10.0.0.0/8, 169.254.0.0/16\n"));
        assertFalse(config.contains("fc00::/7"));
        assertFalse(config.contains("fe80::/10"));
        assertFalse(config.contains("::/0"));
        assertFalse(config.contains("DNS ="));
        assertEquals(java.util.List.of("192.168.0.0/16", "172.16.0.0/12", "10.0.0.0/8", "169.254.0.0/16"),
                full.resolveAllowedIps(peer));
    }

    @Test
    void fullRendersCustomMixedCanonicalIpv4RoutesAndDeduplicates() {
        WireGuardClientConfigurationService full = fullService();
        WireGuardPeer peer = peer(7, "10.13.13.7/32");
        peer.setTunnelMode(WireGuardTunnelMode.CUSTOM);
        peer.setCustomAllowedIps(java.util.List.of(
                "10.1.2.3/8", "fd00:0:0:1::5/64", "10.0.0.0/8", "192.168.1.0/24"));
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(peer);

        String config = full.renderClientConfig(7);
        assertTrue(config.contains("AllowedIPs = 10.0.0.0/8, 192.168.1.0/24\n"));
        assertFalse(config.contains("fd00:"));
        assertFalse(config.contains("::/64"));
        assertFalse(config.contains("DNS ="));
        assertEquals(java.util.List.of("10.0.0.0/8", "192.168.1.0/24"), full.resolveAllowedIps(peer));
    }

    @Test
    void fullTunnelRendersIpv4OnlyInPhaseTwoAAndFallsBackForInvalidStoredPolicy() {
        WireGuardClientConfigurationService full = fullService();
        WireGuardPeer peer = peer(7, "10.13.13.7/32");
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(peer);
        String config = full.renderClientConfig(7);
        assertTrue(config.contains("AllowedIPs = 0.0.0.0/0\n"));
        assertFalse(config.contains("::/0"));
        assertEquals(java.util.List.of("0.0.0.0/0"), full.resolveAllowedIps(peer));

        peer.setTunnelMode(WireGuardTunnelMode.CUSTOM);
        peer.setCustomAllowedIps(java.util.List.of("not-a-cidr"));
        String fallback = full.renderClientConfig(7);
        assertTrue(fallback.contains("AllowedIPs = 0.0.0.0/0\n"));
        assertEquals(java.util.List.of("0.0.0.0/0"), full.resolveAllowedIps(peer));
    }

    @Test
    void fullCustomWithIpv6OnlyIsUnusableAndFallsBackToFullTunnel() {
        WireGuardClientConfigurationService full = fullService();
        WireGuardPeer peer = peer(7, "10.13.13.7/32");
        peer.setTunnelMode(WireGuardTunnelMode.CUSTOM);
        peer.setCustomAllowedIps(java.util.List.of("fd00::/8"));
        Mockito.when(dataSource.get(WireGuardPeer.class, 7)).thenReturn(peer);
        assertEquals(java.util.List.of("0.0.0.0/0"), full.resolveAllowedIps(peer));
        assertTrue(full.renderClientConfig(7).contains("AllowedIPs = 0.0.0.0/0\n"));
    }

    @Test
    void effectiveMtuAndDnsPushArePreparedForPhaseTwoBButInactive() {
        assertEquals(1420, service.getEffectiveMtu());
        assertEquals(1420, fullService().getEffectiveMtu());
        assertFalse(service.isDnsPushActive());
        assertFalse(fullService().isDnsPushActive());
    }

    private WireGuardClientConfigurationService fullService() {
        return new WireGuardClientConfigurationService(dataSource, dynDnsService, controlService,
                () -> org.eblocker.server.common.data.wireguard.WireGuardExperimentMode.FULL);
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
    }

    @Test
    void rejectsIpv6EndpointPortSchemePathAndMissingType() {
        assertThrows(IllegalArgumentException.class, () -> service.setEndpointConfig(
                new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "2001:db8::1")));
        assertThrows(IllegalArgumentException.class, () -> service.setEndpointConfig(
                new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "[2001:db8::1]")));
        assertThrows(IllegalArgumentException.class, () -> service.setEndpointConfig(
                new WireGuardEndpointConfig(WireGuardEndpointType.DYN_DNS, "vpn.example.org:51820")));
        assertThrows(IllegalArgumentException.class, () -> service.setEndpointConfig(
                new WireGuardEndpointConfig(WireGuardEndpointType.DYN_DNS, "https://vpn.example.org")));
        assertThrows(IllegalArgumentException.class, () -> service.setEndpointConfig(
                new WireGuardEndpointConfig(WireGuardEndpointType.DYN_DNS, "vpn.example.org/path")));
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
        peer.setPrivateKey(PRIVATE_KEY);
        peer.setPublicKey(PRESHARED_KEY);
        peer.setPresharedKey(PRESHARED_KEY);
        return peer;
    }
}
