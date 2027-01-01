package org.eblocker.server.common.data.wireguard;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.UserModule;
import org.eblocker.crypto.CryptoService;
import org.eblocker.crypto.CryptoServiceFactory;
import org.eblocker.crypto.json.JsonEncryptionModule;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardDataModelTest {

    private static final String PRIVATE_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PUBLIC_KEY = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
    private static final String PRESHARED_KEY = "CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC=";
    private static final byte[] SALT = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};

    @Test
    void peerDefaultsAndTunnelModeMigration() {
        WireGuardPeer peer = new WireGuardPeer();
        peer.setTunnelMode(null);
        assertEquals(WireGuardTunnelMode.FULL_TUNNEL, peer.getTunnelMode());
        assertFalse(peer.isAllowLanAccess());
        assertTrue(peer.getCustomAllowedIps().isEmpty());
        assertEquals(WireGuardTunnelMode.FULL_TUNNEL, WireGuardTunnelMode.valueOf("FULL_TUNNEL"));
    }

    @Test
    void experimentModeParsingIsCaseInsensitiveAndRejectsInvalid() {
        assertEquals(WireGuardExperimentMode.LITE, WireGuardExperimentMode.parse(" lite "));
        assertEquals(WireGuardExperimentMode.AUS, WireGuardExperimentMode.parse("AUS"));
        assertEquals(WireGuardExperimentMode.FULL, WireGuardExperimentMode.parse("full"));
        assertThrows(IllegalArgumentException.class, () -> WireGuardExperimentMode.parse(null));
        assertThrows(IllegalArgumentException.class, () -> WireGuardExperimentMode.parse(" "));
        assertThrows(IllegalArgumentException.class, () -> WireGuardExperimentMode.parse("WIREGUARD"));
    }

    @Test
    void tunnelModeParsingIsCaseInsensitiveAndRejectsInvalid() {
        assertEquals(WireGuardTunnelMode.LAN_ONLY, WireGuardTunnelMode.parse(" lan_only "));
        assertEquals(WireGuardTunnelMode.FULL_TUNNEL, WireGuardTunnelMode.parse("FULL_TUNNEL"));
        assertEquals(WireGuardTunnelMode.CUSTOM, WireGuardTunnelMode.parse("custom"));
        assertThrows(IllegalArgumentException.class, () -> WireGuardTunnelMode.parse(null));
        assertThrows(IllegalArgumentException.class, () -> WireGuardTunnelMode.parse(" "));
        assertThrows(IllegalArgumentException.class, () -> WireGuardTunnelMode.parse("LAN"));
    }

    @Test
    void phaseOnePeerJsonWithoutRoutingFieldsMigratesToFullTunnelAndEmptyCustom() throws Exception {
        String legacyJson = "{\"id\":7,\"name\":\"Phone\",\"allowedIp\":\"10.13.13.2/32\","
                + "\"publicKey\":\"" + PUBLIC_KEY + "\",\"allowLanAccess\":false}";
        ObjectMapper mapper = new ObjectMapper();
        WireGuardPeer restored = mapper.readValue(legacyJson, WireGuardPeer.class);
        assertEquals(WireGuardTunnelMode.FULL_TUNNEL, restored.getTunnelMode());
        assertTrue(restored.getCustomAllowedIps().isEmpty());

        String nullJson = "{\"id\":8,\"name\":\"Null\",\"tunnelMode\":null,\"customAllowedIps\":null}";
        WireGuardPeer restoredNull = mapper.readValue(nullJson, WireGuardPeer.class);
        assertEquals(WireGuardTunnelMode.FULL_TUNNEL, restoredNull.getTunnelMode());
        assertTrue(restoredNull.getCustomAllowedIps().isEmpty());
    }

    @Test
    void privateAndPresharedKeysAreEncryptedAtRestAndRoundTrip() throws Exception {
        CryptoService cryptoService = CryptoServiceFactory.getInstance()
                .setSaltedPassword("test-password".toCharArray(), SALT).build();
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JsonEncryptionModule(mapper, cryptoService));

        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(7);
        peer.setName("Phone");
        peer.setAllowedIp("10.13.13.2/32");
        peer.setPrivateKey(PRIVATE_KEY);
        peer.setPublicKey(PUBLIC_KEY);
        peer.setPresharedKey(PRESHARED_KEY);

        String json = mapper.writeValueAsString(peer);
        assertFalse(json.contains(PRIVATE_KEY));
        assertFalse(json.contains(PRESHARED_KEY));
        assertTrue(json.contains(PUBLIC_KEY));
        assertTrue(json.contains("10.13.13.2/32"));

        WireGuardPeer restored = mapper.readValue(json, WireGuardPeer.class);
        assertEquals(7, restored.getId());
        assertEquals("Phone", restored.getName());
        assertEquals("10.13.13.2/32", restored.getAllowedIp());
        assertEquals(PUBLIC_KEY, restored.getPublicKey());
        assertEquals(PRIVATE_KEY, restored.getPrivateKey());
        assertEquals(PRESHARED_KEY, restored.getPresharedKey());
        assertNotNull(restored.getTunnelMode());
    }

    @Test
    void legacyDeviceAndUserJsonDefaultsWireGuardAuthorizationToDisabled() throws Exception {
        ObjectMapper mapper = new ObjectMapper()
                .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        Device legacyDevice = mapper.readValue("{\"id\":\"device:001122334455\"}", Device.class);
        assertFalse(legacyDevice.isWireGuardEnabled());
        Device enabledDevice = new Device();
        enabledDevice.setId("device:001122334455");
        enabledDevice.setWireGuardEnabled(true);
        String deviceJson = mapper.writeValueAsString(enabledDevice);
        assertTrue(mapper.readValue(deviceJson, Device.class).isWireGuardEnabled());

        UserModule legacyUser = mapper.readValue("{\"id\":20,\"name\":\"Alice\"}", UserModule.class);
        assertFalse(legacyUser.isWireGuardEnabled());
        legacyUser.setWireGuardEnabled(true);
        String userJson = mapper.writeValueAsString(legacyUser);
        assertTrue(mapper.readValue(userJson, UserModule.class).isWireGuardEnabled());
    }

    @Test
    void endpointModelRoundTripsWithoutSecrets() throws Exception {
        WireGuardEndpointConfig config = new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "203.0.113.42");
        ObjectMapper mapper = new ObjectMapper();
        WireGuardEndpointConfig restored = mapper.readValue(mapper.writeValueAsString(config),
                WireGuardEndpointConfig.class);
        assertEquals(WireGuardEndpointType.FIXED_IP, restored.getType());
        assertEquals("203.0.113.42", restored.getHost());
    }
}
