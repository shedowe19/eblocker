package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.crypto.CryptoService;
import org.eblocker.crypto.CryptoServiceFactory;
import org.eblocker.crypto.json.JsonEncryptionModule;
import org.eblocker.server.common.data.wireguard.WireGuardProviderDnsMode;
import org.eblocker.server.common.data.wireguard.WireGuardProviderPeer;
import org.eblocker.server.common.data.wireguard.WireGuardProviderProfile;
import org.eblocker.server.common.data.wireguard.WireGuardProviderRoutingMode;
import org.eblocker.server.http.model.WireGuardProviderFieldError;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardProviderValidatorTest {

    private static final String PRIVATE_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PUBLIC_KEY = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
    private static final String PRESHARED_KEY = "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC=";
    private static final String PEER_PUBLIC_KEY = "DDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDDD=";
    private static final byte[] SALT = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};

    private WireGuardProviderValidator validator;

    @BeforeEach
    void setUp() {
        validator = new WireGuardProviderValidator();
    }

    private static String minimalJson(String extra) {
        return "{\"name\":\"Work\",\"addresses\":[\"10.99.0.2/32\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_PUBLIC_KEY + "\","
                + "\"endpoint\":\"vpn.example.com\",\"port\":51820}]"
                + (extra == null || extra.isEmpty() ? "" : "," + extra) + "}";
    }

    private String errorCodes(List<WireGuardProviderFieldError> errors) {
        StringBuilder sb = new StringBuilder();
        for (WireGuardProviderFieldError error : errors) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(error.getCode());
        }
        return sb.toString();
    }

    private List<WireGuardProviderFieldError> errorsFor(String json, WireGuardProviderProfile existing) {
        try {
            validator.parseProfileJson(json.getBytes(StandardCharsets.UTF_8), existing);
            return List.of();
        } catch (WireGuardProviderValidationException e) {
            return e.getErrors();
        }
    }

    @Test
    void privateAndPresharedKeysAreEncryptedAtRestAndRoundTrip() throws Exception {
        CryptoService cryptoService = CryptoServiceFactory.getInstance()
                .setSaltedPassword("test-password".toCharArray(), SALT).build();
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JsonEncryptionModule(mapper, cryptoService));

        WireGuardProviderProfile profile = new WireGuardProviderProfile();
        profile.setId(3);
        profile.setName("Work");
        profile.setPrivateKey(PRIVATE_KEY);
        profile.setPublicKey(PUBLIC_KEY);
        profile.setAddresses(List.of("10.99.0.2/32"));
        profile.setDnsMode(WireGuardProviderDnsMode.DEFAULT);
        WireGuardProviderPeer peer = new WireGuardProviderPeer();
        peer.setPublicKey(PEER_PUBLIC_KEY);
        peer.setPresharedKey(PRESHARED_KEY);
        peer.setEndpoint("vpn.example.com");
        peer.setPort(51820);
        peer.setPersistentKeepalive(25);
        profile.setPeers(List.of(peer));

        String json = mapper.writeValueAsString(profile);
        assertFalse(json.contains(PRIVATE_KEY));
        assertFalse(json.contains(PRESHARED_KEY));
        assertTrue(json.contains(PUBLIC_KEY));
        assertTrue(json.contains(PEER_PUBLIC_KEY));

        WireGuardProviderProfile restored = mapper.readValue(json, WireGuardProviderProfile.class);
        assertEquals(3, restored.getId());
        assertEquals(PRIVATE_KEY, restored.getPrivateKey());
        assertEquals(PUBLIC_KEY, restored.getPublicKey());
        assertEquals(PRESHARED_KEY, restored.getPeers().get(0).getPresharedKey());
        assertEquals("vpn.example.com", restored.getPeers().get(0).getEndpoint());
        assertEquals(51820, restored.getPeers().get(0).getPort());
    }

    @Test
    void secretPropertiesAreAnnotatedForJsonEncryptionAudit() throws Exception {
        java.lang.reflect.Method profilePrivateKey = WireGuardProviderProfile.class.getMethod("getPrivateKey");
        java.lang.reflect.Method peerPresharedKey = WireGuardProviderPeer.class.getMethod("getPresharedKey");
        assertTrue(profilePrivateKey.isAnnotationPresent(org.eblocker.crypto.json.JsonEncrypt.class));
        assertTrue(peerPresharedKey.isAnnotationPresent(org.eblocker.crypto.json.JsonEncrypt.class));
        assertTrue(profilePrivateKey.isAnnotationPresent(com.fasterxml.jackson.annotation.JsonProperty.class));
        assertTrue(peerPresharedKey.isAnnotationPresent(com.fasterxml.jackson.annotation.JsonProperty.class));
        assertTrue(WireGuardProviderProfile.class.getMethod("getPublicKey")
                .getAnnotation(org.eblocker.crypto.json.JsonEncrypt.class) == null);
    }

    @Test
    void minimalJsonParseCanonicalizesDefaultsAndDerivesEffectiveRouting() {
        WireGuardProviderValidator.ParsedProfile parsed = validator.parseProfileJson(
                minimalJson("").getBytes(StandardCharsets.UTF_8), null);
        WireGuardProviderProfile profile = parsed.getProfile();
        assertFalse(parsed.isForce());
        assertEquals("Work", profile.getName());
        assertNull(profile.getPrivateKey());
        assertEquals(List.of("10.99.0.2/32"), profile.getAddresses());
        assertEquals(WireGuardProviderDnsMode.DEFAULT, profile.getDnsMode());
        assertEquals(WireGuardProviderRoutingMode.FULL_TUNNEL, profile.getRoutingMode());
        assertEquals(25, profile.getPeers().get(0).getPersistentKeepalive());
        assertEquals(1420, WireGuardProviderValidator.effectiveMtu(profile));
        assertEquals(List.of("0.0.0.0/0"), WireGuardProviderValidator.effectiveAllowedIps(profile));
        assertEquals(List.of("0.0.0.0/0"), WireGuardProviderValidator.effectiveIpv4AllowedIps(profile));
        assertFalse(WireGuardProviderValidator.hasIpv6RuntimeRequirement(profile));
    }

    @Test
    void canonicalizesKeysAddressesDnsMtuAndForceFlag() {
        String json = "{\"name\":\"  Work  \",\"privateKey\":\"" + PRIVATE_KEY + "\",\"force\":true,"
                + "\"addresses\":[\"10.0.0.2/32\",\"fd00:0:0:0::2/128\",\"10.0.0.2/32\"],"
                + "\"dnsServers\":[\"1.1.1.1\",\"2606:4700:4700::1111\",\"1.1.1.1\"],"
                + "\"dnsMode\":\"profile\",\"mtu\":1380,\"routingMode\":\"full_tunnel\","
                + "\"killSwitch\":false,\"acceptDnsLeak\":true,"
                + "\"peers\":[{\"publicKey\":\"" + PEER_PUBLIC_KEY + "\",\"presharedKey\":\""
                + PRESHARED_KEY + "\",\"endpoint\":\"[2001:DB8::1]\",\"port\":51820,"
                + "\"persistentKeepalive\":0}]}";
        WireGuardProviderValidator.ParsedProfile parsed = validator.parseProfileJson(
                json.getBytes(StandardCharsets.UTF_8), null);
        WireGuardProviderProfile profile = parsed.getProfile();
        assertTrue(parsed.isForce());
        assertEquals("Work", profile.getName());
        assertEquals(List.of("10.0.0.2/32", "fd00::2/128"), profile.getAddresses());
        assertEquals(List.of("1.1.1.1", "2606:4700:4700::1111"), profile.getDnsServers());
        assertEquals(WireGuardProviderDnsMode.PROFILE, profile.getDnsMode());
        assertEquals(1380, profile.getMtu());
        assertFalse(profile.isKillSwitch());
        assertTrue(profile.isAcceptDnsLeak());
        assertEquals("2001:db8::1", profile.getPeers().get(0).getEndpoint());
        assertEquals(List.of("0.0.0.0/0", "::/0"), WireGuardProviderValidator.effectiveAllowedIps(profile));
        assertEquals(1280, WireGuardProviderValidator.effectiveMtu(new WireGuardProviderProfile() {{
            setAddresses(List.of("fd00::2/128"));
            setPeers(profile.getPeers());
        }}));
    }

    @Test
    void rejectsUnknownAndDuplicateJsonKeysAndOversizedBodies() {
        assertTrue(errorCodes(errorsFor(minimalJson("\"bogus\":1"), null)).contains("unknown_field"));
        assertTrue(errorCodes(errorsFor("{\"name\":\"a\",\"name\":\"b\",\"peers\":[]}", null))
                .contains("invalid_json"));
        String oversized = "{\"name\":\"" + "x".repeat(WireGuardProviderValidator.MAX_BODY_BYTES) + "\"}";
        assertTrue(errorCodes(errorsFor(oversized, null)).contains("body_too_large"));
        assertTrue(errorCodes(errorsFor("not json", null)).contains("invalid_json"));
        assertTrue(errorCodes(errorsFor("[]", null)).contains("invalid_json"));
    }

    @Test
    void rejectsTrailingTokensAfterProfileJson() {
        assertTrue(errorCodes(errorsFor(minimalJson("") + " trailing", null)).contains("invalid_json"));
        assertTrue(errorCodes(errorsFor(minimalJson("") + "{}", null)).contains("invalid_json"));
        assertTrue(errorCodes(errorsFor("{\"name\":\"Work\"} trailing", null)).contains("invalid_json"));
    }

    @Test
    void rejectsInvalidNamesAddressesDnsMtuRoutingAndLimits() {
        assertTrue(errorCodes(errorsFor("{\"name\":\" \",\"addresses\":[\"10.0.0.2/32\"],\"peers\":[{\"publicKey\":\""
                + PEER_PUBLIC_KEY + "\",\"endpoint\":\"a.example\",\"port\":1}]}", null))
                .contains("name_required"));
        assertTrue(errorCodes(errorsFor(minimalJson("\"description\":\"" + "x".repeat(300) + "\""), null))
                .contains("description_too_long"));

        String nonHost = "{\"name\":\"W\",\"addresses\":[\"10.0.0.0/24\"],\"peers\":[{\"publicKey\":\""
                + PEER_PUBLIC_KEY + "\",\"endpoint\":\"a.example\",\"port\":1}]}";
        assertTrue(errorCodes(errorsFor(nonHost, null)).contains("host_prefix_required"));
        String badAddr = "{\"name\":\"W\",\"addresses\":[\"0.0.0.0/32\"],\"peers\":[{\"publicKey\":\""
                + PEER_PUBLIC_KEY + "\",\"endpoint\":\"a.example\",\"port\":1}]}";
        assertTrue(errorCodes(errorsFor(badAddr, null)).contains("unsupported_address"));
        String badV6 = "{\"name\":\"W\",\"addresses\":[\"fe80::1/128\"],\"peers\":[{\"publicKey\":\""
                + PEER_PUBLIC_KEY + "\",\"endpoint\":\"a.example\",\"port\":1}]}";
        assertTrue(errorCodes(errorsFor(badV6, null)).contains("unsupported_address"));
        String missingAddr = "{\"name\":\"W\",\"peers\":[{\"publicKey\":\""
                + PEER_PUBLIC_KEY + "\",\"endpoint\":\"a.example\",\"port\":1}]}";
        assertTrue(errorCodes(errorsFor(missingAddr, null)).contains("addresses_required"));

        String tooManyDns = minimalJson("\"dnsServers\":[\"1.1.1.1\",\"8.8.8.8\",\"9.9.9.9\",\"4.4.4.4\",\"1.0.0.1\"]");
        assertTrue(errorCodes(errorsFor(tooManyDns, null)).contains("dns_servers_too_many"));
        String badDns = minimalJson("\"dnsServers\":[\"fe80::1%eth0\"]");
        assertTrue(errorCodes(errorsFor(badDns, null)).contains("invalid_dns_server"));
        String profileNoServers = minimalJson("\"dnsMode\":\"PROFILE\"");
        assertTrue(errorCodes(errorsFor(profileNoServers, null)).contains("dns_servers_required"));
        String defaultWithServers = minimalJson("\"dnsMode\":\"DEFAULT\",\"dnsServers\":[\"1.1.1.1\"]");
        assertTrue(errorCodes(errorsFor(defaultWithServers, null)).contains("dns_mode_inconsistent"));

        assertTrue(errorCodes(errorsFor(minimalJson("\"mtu\":1279"), null)).contains("mtu_out_of_range"));
        assertTrue(errorCodes(errorsFor(minimalJson("\"mtu\":1501"), null)).contains("mtu_out_of_range"));
        assertTrue(errorCodes(errorsFor(minimalJson("\"routingMode\":\"BOGUS\""), null))
                .contains("invalid_routing_mode"));
        assertTrue(errorCodes(errorsFor(minimalJson("\"customAllowedIps\":[\"10.0.0.0/8\"]"), null))
                .contains("custom_routes_not_allowed"));
        assertTrue(errorCodes(errorsFor(minimalJson("\"routingMode\":\"CUSTOM\",\"customAllowedIps\":[]"), null))
                .contains("custom_routes_required"));
        assertTrue(errorCodes(errorsFor(minimalJson("\"routingMode\":\"CUSTOM\",\"customAllowedIps\":[\"10.0.0.0/8\",\"0.0.0.0/0\"]"), null))
                .contains("ambiguous_full_tunnel"));
        assertTrue(errorCodes(errorsFor(minimalJson("\"routingMode\":\"CUSTOM\",\"customAllowedIps\":[\"bad\"]"), null))
                .contains("invalid_cidr"));
        StringBuilder tooMany = new StringBuilder("\"routingMode\":\"CUSTOM\",\"customAllowedIps\":[");
        for (int i = 0; i < 65; i++) {
            if (i > 0) {
                tooMany.append(',');
            }
            tooMany.append("\"10.0.").append(i).append(".0/24\"");
        }
        tooMany.append(']');
        assertTrue(errorCodes(errorsFor(minimalJson(tooMany.toString()), null))
                .contains("custom_routes_too_many"));
    }

    @Test
    void rejectsInvalidPeersAndEndpointPortKeepalive() {
        String zeroPeers = "{\"name\":\"W\",\"addresses\":[\"10.0.0.2/32\"],\"peers\":[]}";
        assertTrue(errorCodes(errorsFor(zeroPeers, null)).contains("peer_count_invalid"));
        String badKey = "{\"name\":\"W\",\"addresses\":[\"10.0.0.2/32\"],\"peers\":[{\"publicKey\":\"bad\","
                + "\"endpoint\":\"a.example\",\"port\":51820}]}";
        assertTrue(errorCodes(errorsFor(badKey, null)).contains("invalid_key"));
        String duplicatePeer = "{\"name\":\"W\",\"addresses\":[\"10.0.0.2/32\"],\"peers\":["
                + "{\"publicKey\":\"" + PEER_PUBLIC_KEY + "\",\"endpoint\":\"a.example\",\"port\":1},"
                + "{\"publicKey\":\"" + PEER_PUBLIC_KEY + "\",\"endpoint\":\"b.example\",\"port\":1}]}";
        assertTrue(errorCodes(errorsFor(duplicatePeer, null)).contains("duplicate_public_key"));
        String badEndpoint = "{\"name\":\"W\",\"addresses\":[\"10.0.0.2/32\"],\"peers\":[{\"publicKey\":\""
                + PEER_PUBLIC_KEY + "\",\"endpoint\":\"https://a.example/path\",\"port\":51820}]}";
        assertTrue(errorCodes(errorsFor(badEndpoint, null)).contains("invalid_endpoint"));
        String badPort = "{\"name\":\"W\",\"addresses\":[\"10.0.0.2/32\"],\"peers\":[{\"publicKey\":\""
                + PEER_PUBLIC_KEY + "\",\"endpoint\":\"a.example\",\"port\":0}]}";
        assertTrue(errorCodes(errorsFor(badPort, null)).contains("invalid_port"));
        String missingPort = "{\"name\":\"W\",\"addresses\":[\"10.0.0.2/32\"],\"peers\":[{\"publicKey\":\""
                + PEER_PUBLIC_KEY + "\",\"endpoint\":\"a.example\"}]}";
        assertTrue(errorCodes(errorsFor(missingPort, null)).contains("invalid_port"));
        String badKeepalive = minimalJson("\"peers\":[{\"publicKey\":\"" + PEER_PUBLIC_KEY
                + "\",\"endpoint\":\"a.example\",\"port\":51820,\"persistentKeepalive\":70000}]");
        // duplicate peers key rejected as duplicate json
        assertTrue(errorCodes(errorsFor(badKeepalive, null)).contains("invalid_json"));
        String keepalive = "{\"name\":\"W\",\"addresses\":[\"10.0.0.2/32\"],\"peers\":[{\"publicKey\":\""
                + PEER_PUBLIC_KEY + "\",\"endpoint\":\"a.example\",\"port\":51820,\"persistentKeepalive\":70000}]}";
        assertTrue(errorCodes(errorsFor(keepalive, null)).contains("invalid_keepalive"));
        String peerUnknown = "{\"name\":\"W\",\"addresses\":[\"10.0.0.2/32\"],\"peers\":[{\"publicKey\":\""
                + PEER_PUBLIC_KEY + "\",\"endpoint\":\"a.example\",\"port\":51820,\"AllowedIPs\":[\"0.0.0.0/0\"]}]}";
        assertTrue(errorCodes(errorsFor(peerUnknown, null)).contains("unknown_field"));
    }

    @Test
    void secretsMaskOmittedKeepExistingNewReplacesAndClearPskRemoves() {
        WireGuardProviderProfile existing = new WireGuardProviderProfile();
        existing.setId(5);
        existing.setName("Old");
        existing.setPrivateKey(PRIVATE_KEY);
        existing.setPublicKey(PUBLIC_KEY);
        existing.setAddresses(List.of("10.0.0.2/32"));
        existing.setDnsMode(WireGuardProviderDnsMode.DEFAULT);
        existing.setRoutingMode(WireGuardProviderRoutingMode.FULL_TUNNEL);
        WireGuardProviderPeer existingPeer = new WireGuardProviderPeer();
        existingPeer.setPublicKey(PEER_PUBLIC_KEY);
        existingPeer.setPresharedKey(PRESHARED_KEY);
        existingPeer.setEndpoint("a.example");
        existingPeer.setPort(51820);
        existingPeer.setPersistentKeepalive(25);
        existing.setPeers(List.of(existingPeer));

        String masked = "{\"name\":\"Old\",\"privateKey\":\"************\","
                + "\"addresses\":[\"10.0.0.2/32\"],\"peers\":[{\"publicKey\":\"" + PEER_PUBLIC_KEY
                + "\",\"presharedKey\":\"************\",\"endpoint\":\"a.example\",\"port\":51820}]}";
        WireGuardProviderProfile kept = validator.parseProfileJson(masked.getBytes(StandardCharsets.UTF_8), existing)
                .getProfile();
        assertEquals(PRIVATE_KEY, kept.getPrivateKey());
        assertEquals(PUBLIC_KEY, kept.getPublicKey());
        assertEquals(PRESHARED_KEY, kept.getPeers().get(0).getPresharedKey());
        assertEquals(5, kept.getId());

        String omitted = "{\"name\":\"Old\",\"addresses\":[\"10.0.0.2/32\"],\"peers\":[{\"publicKey\":\""
                + PEER_PUBLIC_KEY + "\",\"endpoint\":\"a.example\",\"port\":51820}]}";
        WireGuardProviderProfile omittedProfile = validator.parseProfileJson(
                omitted.getBytes(StandardCharsets.UTF_8), existing).getProfile();
        assertEquals(PRIVATE_KEY, omittedProfile.getPrivateKey());
        assertEquals(PRESHARED_KEY, omittedProfile.getPeers().get(0).getPresharedKey());

        String cleared = "{\"name\":\"Old\",\"clearPresharedKey\":true,\"addresses\":[\"10.0.0.2/32\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_PUBLIC_KEY + "\",\"endpoint\":\"a.example\",\"port\":51820}]}";
        WireGuardProviderProfile clearedProfile = validator.parseProfileJson(
                cleared.getBytes(StandardCharsets.UTF_8), existing).getProfile();
        assertEquals(PRIVATE_KEY, clearedProfile.getPrivateKey());
        assertNull(clearedProfile.getPeers().get(0).getPresharedKey());

        String newSecret = "{\"name\":\"Old\",\"privateKey\":\"" + PUBLIC_KEY + "\","
                + "\"addresses\":[\"10.0.0.2/32\"],\"peers\":[{\"publicKey\":\"" + PEER_PUBLIC_KEY
                + "\",\"presharedKey\":\"" + PRIVATE_KEY + "\",\"endpoint\":\"a.example\",\"port\":51820}]}";
        WireGuardProviderProfile replaced = validator.parseProfileJson(
                newSecret.getBytes(StandardCharsets.UTF_8), existing).getProfile();
        assertEquals(PUBLIC_KEY, replaced.getPrivateKey());
        assertNull(replaced.getPublicKey());
        assertEquals(PRIVATE_KEY, replaced.getPeers().get(0).getPresharedKey());

        String maskedCreate = "{\"name\":\"New\",\"privateKey\":\"************\","
                + "\"addresses\":[\"10.0.0.2/32\"],\"peers\":[{\"publicKey\":\"" + PEER_PUBLIC_KEY
                + "\",\"endpoint\":\"a.example\",\"port\":51820}]}";
        assertTrue(errorCodes(errorsFor(maskedCreate, null)).contains("masked_secret_without_existing"));

        String conflicting = "{\"name\":\"Old\",\"addresses\":[\"10.0.0.2/32\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_PUBLIC_KEY + "\",\"presharedKey\":\"" + PRIVATE_KEY
                + "\",\"clearPresharedKey\":true,\"endpoint\":\"a.example\",\"port\":51820}]}";
        assertTrue(errorCodes(errorsFor(conflicting, existing)).contains("conflicting_secret_clear"));
    }

    @Test
    void maskedPresharedKeyWithoutExistingPskIsRejectedOnCreateAndNewPeer() {
        String createMaskedPsk = "{\"name\":\"Work\",\"addresses\":[\"10.0.0.2/32\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_PUBLIC_KEY + "\",\"presharedKey\":\"************\","
                + "\"endpoint\":\"a.example\",\"port\":51820}]}";
        assertTrue(errorCodes(errorsFor(createMaskedPsk, null)).contains("masked_secret_without_existing"));

        WireGuardProviderProfile existing = new WireGuardProviderProfile();
        existing.setId(5);
        existing.setName("Old");
        existing.setPrivateKey(PRIVATE_KEY);
        existing.setPublicKey(PUBLIC_KEY);
        existing.setAddresses(List.of("10.0.0.2/32"));
        existing.setDnsMode(WireGuardProviderDnsMode.DEFAULT);
        existing.setRoutingMode(WireGuardProviderRoutingMode.FULL_TUNNEL);
        WireGuardProviderPeer existingPeer = new WireGuardProviderPeer();
        existingPeer.setPublicKey(PEER_PUBLIC_KEY);
        existingPeer.setPresharedKey(PRESHARED_KEY);
        existingPeer.setEndpoint("a.example");
        existingPeer.setPort(51820);
        existingPeer.setPersistentKeepalive(25);
        existing.setPeers(List.of(existingPeer));

        String changedKey = "E".repeat(43) + "=";
        String changedPeerMaskedPsk = "{\"name\":\"Old\",\"addresses\":[\"10.0.0.2/32\"],"
                + "\"peers\":[{\"publicKey\":\"" + changedKey + "\","
                + "\"presharedKey\":\"************\",\"endpoint\":\"a.example\",\"port\":51820}]}";
        assertTrue(errorCodes(errorsFor(changedPeerMaskedPsk, existing))
                .contains("masked_secret_without_existing"));

        WireGuardProviderProfile existingNoPsk = new WireGuardProviderProfile();
        existingNoPsk.setId(6);
        existingNoPsk.setName("Old");
        existingNoPsk.setPrivateKey(PRIVATE_KEY);
        existingNoPsk.setPublicKey(PUBLIC_KEY);
        existingNoPsk.setAddresses(List.of("10.0.0.2/32"));
        existingNoPsk.setDnsMode(WireGuardProviderDnsMode.DEFAULT);
        existingNoPsk.setRoutingMode(WireGuardProviderRoutingMode.FULL_TUNNEL);
        WireGuardProviderPeer noPskPeer = new WireGuardProviderPeer();
        noPskPeer.setPublicKey(PEER_PUBLIC_KEY);
        noPskPeer.setEndpoint("a.example");
        noPskPeer.setPort(51820);
        noPskPeer.setPersistentKeepalive(25);
        existingNoPsk.setPeers(List.of(noPskPeer));
        String maskedOnNoPsk = "{\"name\":\"Old\",\"addresses\":[\"10.0.0.2/32\"],"
                + "\"peers\":[{\"publicKey\":\"" + PEER_PUBLIC_KEY + "\",\"presharedKey\":\"************\","
                + "\"endpoint\":\"a.example\",\"port\":51820}]}";
        assertTrue(errorCodes(errorsFor(maskedOnNoPsk, existingNoPsk))
                .contains("masked_secret_without_existing"));
    }

    @Test
    void effectiveRoutingModesAndDeviceIdsValidation() {
        WireGuardProviderProfile profile = new WireGuardProviderProfile();
        profile.setAddresses(List.of("10.0.0.2/32"));
        profile.setRoutingMode(WireGuardProviderRoutingMode.LAN_ONLY);
        assertEquals(List.of("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "169.254.0.0/16"),
                WireGuardProviderValidator.effectiveAllowedIps(profile));
        profile.setAddresses(List.of("10.0.0.2/32", "fd00::2/128"));
        assertEquals(List.of("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "169.254.0.0/16",
                        "fc00::/7", "fe80::/10"),
                WireGuardProviderValidator.effectiveAllowedIps(profile));
        profile.setRoutingMode(WireGuardProviderRoutingMode.CUSTOM);
        profile.setCustomAllowedIps(List.of("10.0.0.0/8", "fd00::/8"));
        assertEquals(List.of("10.0.0.0/8", "fd00::/8"),
                WireGuardProviderValidator.effectiveAllowedIps(profile));
        assertTrue(WireGuardProviderValidator.hasIpv6RuntimeRequirement(profile));

        String devices = minimalJson("\"deviceIds\":[\" dev1 \",\"dev1\",\"dev2\"]");
        WireGuardProviderProfile parsed = validator.parseProfileJson(
                devices.getBytes(StandardCharsets.UTF_8), null).getProfile();
        assertEquals(Set.of("dev1", "dev2"), parsed.getDeviceIds());
        String emptyDevice = minimalJson("\"deviceIds\":[\"\"]");
        assertTrue(errorCodes(errorsFor(emptyDevice, null)).contains("invalid_device_id"));

        List<String> ninePeers = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            String key = String.format("%043d=", i).replace('0', 'A');
            // build unique valid 43-char base64ish keys
            char[] chars = new char[43];
            java.util.Arrays.fill(chars, 'A');
            chars[42] = (char) ('A' + i);
            String unique = new String(chars) + "=";
            ninePeers.add("{\"publicKey\":\"" + unique + "\",\"endpoint\":\"a.example\",\"port\":51820}");
        }
        String json = "{\"name\":\"W\",\"addresses\":[\"10.0.0.2/32\"],\"peers\":[" + String.join(",", ninePeers) + "]}";
        assertTrue(errorCodes(errorsFor(json, null)).contains("peer_count_invalid"));
    }
}
