package org.eblocker.server.common.data.dns;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalDnsZoneSerializationTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void serializesLocalDnsZonesInDnsServerConfig() throws Exception {
        DnsServerConfig config = new DnsServerConfig();
        config.setDefaultResolver("custom");
        LocalDnsZone zone = new LocalDnsZone();
        zone.setEnabled(true);
        zone.setZone("fritz.box.");
        zone.setTargetAddress("192.168.1.1");
        zone.setPort(53);
        zone.setDescription("Router");
        zone.setInterfaceName(null);
        zone.setAllowTor(true);
        zone.setAllowVpn(false);
        config.setLocalDnsZones(List.of(zone));

        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(config));
        JsonNode zones = json.get("localDnsZones");
        assertNotNull(zones);
        assertEquals(1, zones.size());
        JsonNode node = zones.get(0);
        assertTrue(node.get("enabled").asBoolean());
        assertEquals("fritz.box.", node.get("zone").asText());
        assertEquals("192.168.1.1", node.get("targetAddress").asText());
        assertEquals(53, node.get("port").asInt());
        assertEquals("Router", node.get("description").asText());
        assertTrue(node.get("allowTor").asBoolean());
        assertFalse(node.get("allowVpn").asBoolean());
    }

    @Test
    void deserializesExistingConfigWithoutLocalDnsZones() throws Exception {
        DnsServerConfig config = objectMapper.readValue(
                "{\"defaultResolver\":\"dhcp\",\"resolverConfigs\":{\"custom\":{\"nameServers\":[],\"options\":{}}}}",
                DnsServerConfig.class);
        assertEquals("dhcp", config.getDefaultResolver());
        assertNotNull(config.getLocalDnsZones());
        assertTrue(config.getLocalDnsZones().isEmpty());
    }

    @Test
    void deserializesLegacyLocalDnsZoneWithDefaults() throws Exception {
        LocalDnsZone zone = objectMapper.readValue(
                "{\"zone\":\"fritz.box\",\"targetAddress\":\"192.168.1.1\"}", LocalDnsZone.class);
        assertFalse(zone.isEnabled());
        assertEquals(53, zone.getPort());
        assertFalse(zone.isAllowTor());
        assertFalse(zone.isAllowVpn());
    }

    @Test
    void serverConfigDeserializesLocalDnsZones() throws Exception {
        DnsServerConfig config = objectMapper.readValue(
                "{\"localDnsZones\":[{\"enabled\":true,\"zone\":\"fritz.box.\",\"targetAddress\":\"192.168.1.1\",\"port\":53}]}",
                DnsServerConfig.class);
        assertEquals(1, config.getLocalDnsZones().size());
        assertEquals("fritz.box.", config.getLocalDnsZones().get(0).getZone());
        assertTrue(config.getLocalDnsZones().get(0).isEnabled());
    }
}
