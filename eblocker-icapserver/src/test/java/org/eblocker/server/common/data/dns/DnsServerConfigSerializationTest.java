/*
 * Copyright 2026 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.common.data.dns;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DnsServerConfigSerializationTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void serializesSecureDnsContractExpectedByCoreDns() throws Exception {
        SecureDnsConfig secureDns = new SecureDnsConfig();
        secureDns.setTransport("doh");
        secureDns.setProvider("quad9");
        secureDns.setValidateDnssec(true);
        secureDns.setPlainServers(Arrays.asList("9.9.9.9", "2620:fe::fe"));
        secureDns.setPlainMode("round_robin");
        secureDns.setDotServers(Arrays.asList("9.9.9.9|dns.quad9.net"));
        secureDns.setDotMode("random");
        secureDns.setDohServers(Arrays.asList("https://9.9.9.9/dns-query|dns.quad9.net"));
        secureDns.setDohMode("default");
        DnsServerConfig config = new DnsServerConfig();
        config.setDefaultResolver("doh");
        config.setSecureDns(secureDns);

        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(config));
        assertEquals("doh", json.get("defaultResolver").asText());
        JsonNode secure = json.get("secureDns");
        assertEquals("doh", secure.get("transport").asText());
        assertEquals("quad9", secure.get("provider").asText());
        assertTrue(secure.get("validateDnssec").asBoolean());
        assertEquals("9.9.9.9", secure.get("plainServers").get(0).asText());
        assertEquals("2620:fe::fe", secure.get("plainServers").get(1).asText());
        assertEquals("round_robin", secure.get("plainMode").asText());
        assertEquals("9.9.9.9|dns.quad9.net", secure.get("dotServers").get(0).asText());
        assertEquals("random", secure.get("dotMode").asText());
        assertEquals("https://9.9.9.9/dns-query|dns.quad9.net", secure.get("dohServers").get(0).asText());
        assertEquals("default", secure.get("dohMode").asText());
        assertFalse(secure.has("validateDNSSEC"));
        assertFalse(json.has("secureDNS"));
    }

    @Test
    void serializesStrictTorBlockedIpsAndDefaultsLegacyConfigToEmpty() throws Exception {
        DnsServerConfig config = new DnsServerConfig();
        config.setStrictTorBlockedIps(Arrays.asList("192.168.1.50", "2a00:1111::50"));
        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(config));
        assertEquals("192.168.1.50", json.get("strictTorBlockedIps").get(0).asText());
        assertEquals("2a00:1111::50", json.get("strictTorBlockedIps").get(1).asText());

        DnsServerConfig legacy = objectMapper.readValue("{\"defaultResolver\":\"tor\"}", DnsServerConfig.class);
        assertTrue(legacy.getStrictTorBlockedIps().isEmpty());
    }

    @Test
    void deserializesExistingConfigurationWithoutSecureDns() throws Exception {
        DnsServerConfig config = objectMapper.readValue(
                "{\"defaultResolver\":\"dhcp\",\"resolverConfigs\":{\"custom\":{\"nameServers\":[],\"options\":{}}}}",
                DnsServerConfig.class);
        assertEquals("dhcp", config.getDefaultResolver());
        assertNull(config.getSecureDns());
        assertTrue(config.getResolverConfigs().containsKey("custom"));
    }

    @Test
    void deserializesLegacySecureConfigurationAndDefaultsNewLists() throws Exception {
        DnsServerConfig config = objectMapper.readValue(
                "{\"defaultResolver\":\"secure\",\"secureDns\":{\"transport\":\"dot\",\"provider\":\"quad9\",\"validateDnssec\":true}}",
                DnsServerConfig.class);
        assertEquals("secure", config.getDefaultResolver());
        assertEquals("dot", config.getSecureDns().getTransport());
        assertEquals("quad9", config.getSecureDns().getProvider());
        assertTrue(config.getSecureDns().isValidateDnssec());
        assertTrue(config.getSecureDns().getPlainServers().isEmpty());
        assertTrue(config.getSecureDns().getDotServers().isEmpty());
        assertTrue(config.getSecureDns().getDohServers().isEmpty());
        assertEquals("default", config.getSecureDns().getPlainMode());
        assertEquals("default", config.getSecureDns().getDotMode());
        assertEquals("default", config.getSecureDns().getDohMode());
    }
}
