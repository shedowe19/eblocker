package org.eblocker.server.http.service;

import org.eblocker.server.common.data.wireguard.WireGuardProviderDnsMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderProfile;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRoutingMode;
import org.eblocker.server.http.model.WireGuardProviderFieldError;
import org.eblocker.server.http.model.WireGuardProviderImportWarning;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardProviderConfParserTest {

    private static final String PRIVATE_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PEER_KEY = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
    private static final String PEER_KEY_2 = "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC=";
    private static final String PSK = "DDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDD=";

    private WireGuardProviderConfParser parser;

    @BeforeEach
    void setUp() {
        parser = new WireGuardProviderConfParser(new WireGuardProviderValidator());
    }

    private WireGuardProviderConfParser.ParsedConf parse(String text) {
        return parser.parse(text.getBytes(StandardCharsets.UTF_8), null);
    }

    private String errorCodes(List<WireGuardProviderFieldError> errors) {
        StringBuilder sb = new StringBuilder();
        for (WireGuardProviderFieldError error : errors) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(error.getCode());
            if (error.getLine() != null) {
                sb.append('@').append(error.getLine());
            }
        }
        return sb.toString();
    }

    private String validConf(String allowedIps) {
        return "# comment\n"
                + "[Interface]\n"
                + "PrivateKey = " + PRIVATE_KEY + "\n"
                + "Address = 10.99.0.2/32\n"
                + "DNS = 1.1.1.1, 2606:4700:4700::1111\n"
                + "MTU = 1380\n"
                + "ListenPort = 51820\n"
                + "\n"
                + "[Peer]\n"
                + "PublicKey = " + PEER_KEY + "\n"
                + "PresharedKey = " + PSK + "\n"
                + "Endpoint = vpn.example.com:51820\n"
                + "AllowedIPs = " + allowedIps + "\n"
                + "PersistentKeepalive = 25\n";
    }

    @Test
    void parsesCanonicalConfWithListenPortWarningAndSecretSafeDraft() {
        WireGuardProviderConfParser.ParsedConf parsed = parse(validConf("0.0.0.0/0"));
        assertTrue(parsed.isValid(), parsed.getErrors().stream().map(WireGuardProviderFieldError::getCode).toList().toString());
        WireGuardProviderProfile profile = parsed.getProfile();
        assertNotNull(profile);
        assertEquals("Imported WireGuard profile", profile.getName());
        assertEquals(PRIVATE_KEY, profile.getPrivateKey());
        assertEquals(List.of("10.99.0.2/32"), profile.getAddresses());
        assertEquals(List.of("1.1.1.1", "2606:4700:4700::1111"), profile.getDnsServers());
        assertEquals(WireGuardProviderDnsMode.PROFILE, profile.getDnsMode());
        assertEquals(1380, profile.getMtu());
        assertEquals(WireGuardProviderRoutingMode.FULL_TUNNEL, profile.getRoutingMode());
        assertEquals(1, profile.getPeers().size());
        assertEquals("vpn.example.com", profile.getPeers().get(0).getEndpoint());
        assertEquals(51820, profile.getPeers().get(0).getPort());
        assertEquals(25, profile.getPeers().get(0).getPersistentKeepalive());
        assertEquals(PSK, profile.getPeers().get(0).getPresharedKey());
        assertTrue(parsed.getWarnings().stream()
                .anyMatch(w -> "listen_port_ignored".equals(w.getCode()) && Integer.valueOf(7).equals(w.getLine())));
    }

    @Test
    void rejectsHooksSetupAndUnknownKeysWithLineNumbers() {
        String[] rejectedKeys = {"PreUp = echo hi", "PostUp = /bin/true", "PreDown = x", "PostDown = y",
                "Table = off", "SaveConfig = true", "FwMark = 0x1234", "Bogus = 1"};
        for (String key : rejectedKeys) {
            String conf = "[Interface]\nPrivateKey = " + PRIVATE_KEY + "\nAddress = 10.99.0.2/32\n"
                    + key + "\n[Peer]\nPublicKey = " + PEER_KEY
                    + "\nEndpoint = a.example:51820\nAllowedIPs = 0.0.0.0/0\n";
            WireGuardProviderConfParser.ParsedConf parsed = parse(conf);
            assertFalse(parsed.isValid(), key);
            assertTrue(errorCodes(parsed.getErrors()).contains("unsupported_key@4"), key + " -> " + errorCodes(parsed.getErrors()));
        }
    }

    @Test
    void rejectsNonHostAddressDifferingAllowedIpsAndAmbiguousFullTunnel() {
        String nonHost = "[Interface]\nPrivateKey = " + PRIVATE_KEY + "\nAddress = 10.99.0.0/24\n"
                + "[Peer]\nPublicKey = " + PEER_KEY + "\nEndpoint = a.example:51820\nAllowedIPs = 0.0.0.0/0\n";
        assertTrue(errorCodes(parse(nonHost).getErrors()).contains("host_prefix_required"));

        String differing = "[Interface]\nPrivateKey = " + PRIVATE_KEY + "\nAddress = 10.99.0.2/32\n"
                + "[Peer]\nPublicKey = " + PEER_KEY + "\nEndpoint = a.example:51820\nAllowedIPs = 0.0.0.0/0\n"
                + "[Peer]\nPublicKey = " + PEER_KEY_2 + "\nEndpoint = b.example:51820\nAllowedIPs = 10.0.0.0/8\n";
        assertTrue(errorCodes(parse(differing).getErrors()).contains("inconsistent_allowed_ips"));

        String ambiguous = "[Interface]\nPrivateKey = " + PRIVATE_KEY + "\nAddress = 10.99.0.2/32\n"
                + "[Peer]\nPublicKey = " + PEER_KEY + "\nEndpoint = a.example:51820\n"
                + "AllowedIPs = 0.0.0.0/0, 10.0.0.0/8\n";
        assertTrue(errorCodes(parse(ambiguous).getErrors()).contains("ambiguous_full_tunnel"));
    }

    @Test
    void infersLanOnlyAndCustomAndWarnsOnAbsentKeepalive() {
        String lan = "[Interface]\nPrivateKey = " + PRIVATE_KEY + "\nAddress = 10.99.0.2/32\n"
                + "[Peer]\nPublicKey = " + PEER_KEY + "\nEndpoint = a.example:51820\n"
                + "AllowedIPs = 10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16, 169.254.0.0/16\n";
        WireGuardProviderConfParser.ParsedConf parsedLan = parse(lan);
        assertTrue(parsedLan.isValid());
        assertEquals(WireGuardProviderRoutingMode.LAN_ONLY, parsedLan.getProfile().getRoutingMode());
        assertTrue(parsedLan.getProfile().getCustomAllowedIps().isEmpty());
        assertEquals(0, parsedLan.getProfile().getPeers().get(0).getPersistentKeepalive());
        assertTrue(parsedLan.getWarnings().stream().anyMatch(w -> "persistent_keepalive_zero".equals(w.getCode())));

        String custom = "[Interface]\nPrivateKey = " + PRIVATE_KEY
                + "\nAddress = 10.99.0.2/32, fd00::2/128\n"
                + "[Peer]\nPublicKey = " + PEER_KEY + "\nEndpoint = 203.0.113.5:51820\n"
                + "AllowedIPs = 10.20.0.0/16, fd00:1::/64, 10.20.0.0/16\n";
        WireGuardProviderConfParser.ParsedConf parsedCustom = parse(custom);
        assertTrue(parsedCustom.isValid());
        assertEquals(WireGuardProviderRoutingMode.CUSTOM, parsedCustom.getProfile().getRoutingMode());
        assertEquals(List.of("10.20.0.0/16", "fd00:1::/64"), parsedCustom.getProfile().getCustomAllowedIps());
    }

    @Test
    void rejectsDuplicateKeysSectionsControlCharsLineLimitAndBadEndpoints() {
        String duplicateKey = "[Interface]\nPrivateKey = " + PRIVATE_KEY + "\nAddress = 10.99.0.2/32\n"
                + "MTU = 1400\nMTU = 1400\n[Peer]\nPublicKey = " + PEER_KEY
                + "\nEndpoint = a.example:51820\nAllowedIPs = 0.0.0.0/0\n";
        assertTrue(errorCodes(parse(duplicateKey).getErrors()).contains("duplicate_key@5"));

        String duplicateSection = "[Interface]\nPrivateKey = " + PRIVATE_KEY + "\nAddress = 10.99.0.2/32\n"
                + "[Interface]\n[Peer]\nPublicKey = " + PEER_KEY
                + "\nEndpoint = a.example:51820\nAllowedIPs = 0.0.0.0/0\n";
        assertTrue(errorCodes(parse(duplicateSection).getErrors()).contains("duplicate_section@4"));

        String unknownSection = "[Interface]\nPrivateKey = " + PRIVATE_KEY + "\nAddress = 10.99.0.2/32\n"
                + "[Bogus]\n[Peer]\nPublicKey = " + PEER_KEY
                + "\nEndpoint = a.example:51820\nAllowedIPs = 0.0.0.0/0\n";
        assertTrue(errorCodes(parse(unknownSection).getErrors()).contains("unknown_section@4"));

        String control = "[Interface]\nPrivateKey = " + PRIVATE_KEY + "\u0000\nAddress = 10.99.0.2/32\n";
        assertTrue(errorCodes(parse(control).getErrors()).contains("control_character@2"));

        String badEndpoint = "[Interface]\nPrivateKey = " + PRIVATE_KEY + "\nAddress = 10.99.0.2/32\n"
                + "[Peer]\nPublicKey = " + PEER_KEY + "\nEndpoint = 2001:db8::1:51820\nAllowedIPs = 0.0.0.0/0\n";
        assertTrue(errorCodes(parse(badEndpoint).getErrors()).contains("invalid_endpoint@6"));

        String bracketed = "[Interface]\nPrivateKey = " + PRIVATE_KEY + "\nAddress = 10.99.0.2/32\n"
                + "[Peer]\nPublicKey = " + PEER_KEY + "\nEndpoint = [2001:DB8::1]:51820\nAllowedIPs = 0.0.0.0/0\n";
        WireGuardProviderConfParser.ParsedConf bracketedParsed = parse(bracketed);
        assertTrue(bracketedParsed.isValid());
        assertEquals("2001:db8::1", bracketedParsed.getProfile().getPeers().get(0).getEndpoint());
        assertEquals(List.of("0.0.0.0/0"),
                WireGuardProviderValidator.effectiveAllowedIps(bracketedParsed.getProfile()));

        StringBuilder lines = new StringBuilder();
        for (int i = 0; i < 501; i++) {
            lines.append("# line\n");
        }
        assertTrue(errorCodes(parse(lines.toString()).getErrors()).contains("too_many_lines"));

        byte[] oversized = new byte[WireGuardProviderConfParser.MAX_CONF_BYTES + 1];
        java.util.Arrays.fill(oversized, (byte) '#');
        WireGuardProviderConfParser.ParsedConf tooLarge = parser.parse(oversized, null);
        assertTrue(errorCodes(tooLarge.getErrors()).contains("body_too_large"));

        String missingKey = "[Interface]\nAddress = 10.99.0.2/32\n[Peer]\nPublicKey = "
                + PEER_KEY + "\nEndpoint = a.example:51820\nAllowedIPs = 0.0.0.0/0\n";
        assertTrue(errorCodes(parse(missingKey).getErrors()).contains("private_key_required"));
        assertTrue(errorCodes(parse("").getErrors()).contains("body_empty"));
        assertTrue(errorCodes(parse("[Interface]\nPrivateKey = bad\nAddress = 10.0.0.2/32\n").getErrors())
                .contains("invalid_key@2"));
    }

    @Test
    void rejectsIpv4OnlyAddressWithIpv6DefaultRouteAndAcceptsDualStackImport() {
        WireGuardProviderConfParser.ParsedConf rejected = parse(validConf("0.0.0.0/0, ::/0"));
        assertFalse(rejected.isValid());
        assertTrue(errorCodes(rejected.getErrors()).contains("ipv6_address_required@13"),
                errorCodes(rejected.getErrors()));

        String dualStack = "[Interface]\nPrivateKey = " + PRIVATE_KEY
                + "\nAddress = 10.99.0.2/32, fd00::2/128\n"
                + "[Peer]\nPublicKey = " + PEER_KEY + "\nEndpoint = vpn.example.com:51820\n"
                + "AllowedIPs = 0.0.0.0/0, ::/0\nPersistentKeepalive = 25\n";
        WireGuardProviderConfParser.ParsedConf parsed = parse(dualStack);
        assertTrue(parsed.isValid(), parsed.getErrors().stream()
                .map(WireGuardProviderFieldError::getCode).toList().toString());
        assertEquals(WireGuardProviderRoutingMode.FULL_TUNNEL, parsed.getProfile().getRoutingMode());
        assertEquals(List.of("0.0.0.0/0", "::/0"),
                WireGuardProviderValidator.effectiveAllowedIps(parsed.getProfile()));
        assertTrue(WireGuardProviderValidator.hasIpv6RuntimeRequirement(parsed.getProfile()));
    }

    @Test
    void rejectsDualStackLanOnlyAllowedIpsWithIpv4OnlyAddress() {
        String lanIps = "10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16, 169.254.0.0/16, fc00::/7, fe80::/10";
        String ipv4Only = "[Interface]\nPrivateKey = " + PRIVATE_KEY
                + "\nAddress = 10.99.0.2/32\n"
                + "[Peer]\nPublicKey = " + PEER_KEY + "\nEndpoint = vpn.example.com:51820\n"
                + "AllowedIPs = " + lanIps + "\nPersistentKeepalive = 25\n";
        WireGuardProviderConfParser.ParsedConf rejected = parse(ipv4Only);
        assertFalse(rejected.isValid());
        assertTrue(errorCodes(rejected.getErrors()).contains("ipv6_address_required@7"),
                errorCodes(rejected.getErrors()));

        String dualStack = "[Interface]\nPrivateKey = " + PRIVATE_KEY
                + "\nAddress = 10.99.0.2/32, fd00::2/128\n"
                + "[Peer]\nPublicKey = " + PEER_KEY + "\nEndpoint = vpn.example.com:51820\n"
                + "AllowedIPs = " + lanIps + "\nPersistentKeepalive = 25\n";
        WireGuardProviderConfParser.ParsedConf parsed = parse(dualStack);
        assertTrue(parsed.isValid(), parsed.getErrors().stream()
                .map(WireGuardProviderFieldError::getCode).toList().toString());
        assertEquals(WireGuardProviderRoutingMode.LAN_ONLY, parsed.getProfile().getRoutingMode());
        assertEquals(List.of("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "169.254.0.0/16",
                        "fc00::/7", "fe80::/10"),
                WireGuardProviderValidator.effectiveAllowedIps(parsed.getProfile()));
        assertTrue(WireGuardProviderValidator.hasIpv6RuntimeRequirement(parsed.getProfile()));
    }

    @Test
    void canonicalConfigRenderIncludesSecretsAndDerivedAllowedIpsWithoutSecretsInPreviewFlags() {
        WireGuardProviderConfParser.ParsedConf parsed = parse(validConf("10.0.0.0/8, 192.168.0.0/16"));
        assertTrue(parsed.isValid());
        WireGuardProviderProfile profile = parsed.getProfile();
        // CUSTOM with only two CIDRs
        assertEquals(WireGuardProviderRoutingMode.CUSTOM, profile.getRoutingMode());
        String rendered = WireGuardProviderConfParser.renderCanonicalConfig(profile);
        assertTrue(rendered.contains("PrivateKey = " + PRIVATE_KEY));
        assertTrue(rendered.contains("PresharedKey = " + PSK));
        assertTrue(rendered.contains("Address = 10.99.0.2/32"));
        assertTrue(rendered.contains("DNS = 1.1.1.1, 2606:4700:4700::1111"));
        assertTrue(rendered.contains("MTU = 1380"));
        assertTrue(rendered.contains("AllowedIPs = 10.0.0.0/8, 192.168.0.0/16"));
        assertTrue(rendered.contains("PersistentKeepalive = 25"));
    }
}
