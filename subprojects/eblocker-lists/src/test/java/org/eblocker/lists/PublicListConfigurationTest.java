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
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.lists;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.lists.tools.ResourceInputStream;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PublicListConfigurationTest {

    private static final String HAGEZI_PRO_DOMAINS_URL =
            "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/pro-onlydomains.txt";

    @Test
    public void testParentalControlConfigHasOnlyPublicProviders() throws IOException {
        ObjectMapper objectMapper = new ObjectMapper();
        JsonNode config;
        try (InputStream in = ResourceInputStream.get("parentalcontrol-filter-config.json")) {
            config = objectMapper.readTree(in);
        }

        assertEquals(14, config.size());
        Set<Integer> ids = new HashSet<>();
        Set<Integer> idsUsingHageziProDomains = new HashSet<>();
        Set<String> providers = new HashSet<>();
        Set<String> urls = new HashSet<>();
        Set<String> resources = new HashSet<>();
        for (JsonNode filter : config) {
            int id = filter.get("id").asInt();
            ids.add(id);
            JsonNode providerList = filter.path("providerParameters").path("providers");
            for (JsonNode provider : providerList) {
                providers.add(provider.get("provider").asText());
                String url = provider.path("sourceParameters").path("url").asText("");
                if (!url.isEmpty()) {
                    urls.add(url);
                    if (HAGEZI_PRO_DOMAINS_URL.equals(url)) {
                        idsUsingHageziProDomains.add(id);
                    }
                }
                String resource = provider.path("sourceParameters").path("resource").asText("");
                if (!resource.isEmpty()) {
                    resources.add(resource);
                }
            }
        }

        assertEquals(new HashSet<>(Arrays.asList(0, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 15)), ids);
        assertFalse(ids.contains(14));
        assertFalse(providers.contains("bpjm"));
        assertFalse(providers.contains("malwarepatrol"));
        assertFalse(providers.contains("urlhaus"));
        assertTrue(providers.contains("phishtank"));
        assertTrue(providers.contains("disconnect.me"));
        assertTrue(urls.contains("https://raw.githubusercontent.com/disconnectme/disconnect-tracking-protection/master/services.json"));
        assertTrue(urls.contains(HAGEZI_PRO_DOMAINS_URL));
        assertEquals(new HashSet<>(Arrays.asList(8, 9)), idsUsingHageziProDomains);
        assertTrue(urls.stream().anyMatch(u -> u.endsWith("/wildcard/gambling.mini-onlydomains.txt")));
        assertTrue(urls.stream().anyMatch(u -> u.endsWith("/wildcard/nsfw-onlydomains.txt")));
        assertTrue(urls.stream().anyMatch(u -> u.endsWith("/wildcard/anti.piracy-onlydomains.txt")));
        assertTrue(urls.stream().anyMatch(u -> u.endsWith("/wildcard/tif.mini-onlydomains.txt")));
        assertTrue(urls.contains("https://phishing.army/download/phishing_army_blocklist_extended.txt"));
        assertTrue(urls.contains("https://raw.githubusercontent.com/blocklistproject/Lists/main/phishing.txt"));
        assertTrue(urls.contains("https://raw.githubusercontent.com/Spam404/lists/master/main-blacklist.txt"));
        assertTrue(urls.contains("https://raw.githubusercontent.com/blocklistproject/Lists/main/scam.txt"));
        assertFalse(urls.stream().anyMatch(u -> u.contains("justdomains")));
        assertFalse(urls.stream().anyMatch(u -> u.endsWith("/wildcard/popupads-onlydomains.txt")));
        assertFalse(resources.stream().anyMatch(r -> r.contains("umbrella-")));
    }

    @Test
    public void testPatternListConfigIncludesPublicLists() throws IOException {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(Paths.get("src/main/resources/lists.properties"))) {
            properties.load(in);
        }
        List<String> lists = Arrays.asList(properties.getProperty("list.all").split("\\s+"));
        assertTrue(lists.containsAll(Arrays.asList(
                "adguard-base", "adguard-german", "adguard-annoyances",
                "ubofilters-badware", "ubofilters-privacy", "peterlowe", "hagezi-fake")));
        assertFalse(lists.contains("hagezi-pro"));
        assertFalse(lists.contains("hagezi-tif-mini"));
        for (String list : Arrays.asList(
                "adguard-base", "adguard-german", "adguard-annoyances",
                "ubofilters-badware", "ubofilters-privacy", "peterlowe", "hagezi-fake")) {
            assertTrue(properties.getProperty("list." + list + ".url").startsWith("https://"));
            assertTrue(properties.getProperty("list." + list + ".filename").endsWith(".txt_src"));
            assertEquals("false", properties.getProperty("list." + list + ".has_checksum"));
        }
        assertEquals("https://pgl.yoyo.org/adservers/serverlist.php?hostformat=adblockplus&showintro=0&mimetype=plaintext",
                properties.getProperty("list.peterlowe.url"));
        assertEquals("peterlowe.txt_src", properties.getProperty("list.peterlowe.filename"));
        assertEquals("0", properties.getProperty("list.peterlowe.minimum_bytes_json"));
        assertEquals("3650", properties.getProperty("list.peterlowe.max_age_days"));
        assertEquals("false", properties.getProperty("list.peterlowe.has_checksum"));
        assertEquals("https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/fake.txt",
                properties.getProperty("list.hagezi-fake.url"));
        assertEquals("hagezi-fake.txt_src", properties.getProperty("list.hagezi-fake.filename"));
        assertEquals("0", properties.getProperty("list.hagezi-fake.minimum_bytes_json"));
        assertEquals("3650", properties.getProperty("list.hagezi-fake.max_age_days"));
        assertEquals("false", properties.getProperty("list.hagezi-fake.has_checksum"));
        assertNull(properties.getProperty("list.hagezi-pro.url"));
        assertNull(properties.getProperty("list.hagezi-tif-mini.url"));
    }

    @Test
    public void testPatternFilterConfigUsesHaGeZiLists() throws IOException {
        ObjectMapper objectMapper = new ObjectMapper();
        JsonNode config;
        try (InputStream in = Files.newInputStream(Paths.get("../../eblocker-icapserver/src/main/resources/patternfilters.json"))) {
            config = objectMapper.readTree(in);
        }
        Map<Integer, JsonNode> groupsById = new HashMap<>();
        for (JsonNode group : config) {
            groupsById.put(group.get("id").asInt(), group);
        }

        JsonNode adBlocker = groupsById.get(3);
        assertEquals("Ad Blocker", adBlocker.get("name").asText());
        assertEquals(4, adBlocker.get("version").asInt());
        Set<String> adResources = new HashSet<>();
        adBlocker.get("resources").forEach(node -> adResources.add(node.asText()));
        assertTrue(adResources.contains("/opt/eblocker-icap/conf/easylist/peterlowe.txt"));
        assertFalse(adResources.stream().anyMatch(r -> r.endsWith("/hagezi-pro.txt")));
        assertTrue(adResources.containsAll(Arrays.asList(
                "/opt/eblocker-icap/conf/easylist/easylist.txt",
                "/opt/eblocker-icap/conf/easylist/easylistgermany.txt",
                "/opt/eblocker-icap/conf/easylist/adguard-base.txt",
                "/opt/eblocker-icap/conf/easylist/adguard-german.txt")));

        JsonNode malware = groupsById.get(7);
        assertEquals("Malware & Badware", malware.get("name").asText());
        assertEquals(3, malware.get("version").asInt());
        Set<String> malwareResources = new HashSet<>();
        malware.get("resources").forEach(node -> malwareResources.add(node.asText()));
        assertTrue(malwareResources.contains("/opt/eblocker-icap/conf/easylist/ubofilters-badware.txt"));
        assertTrue(malwareResources.contains("/opt/eblocker-icap/conf/easylist/hagezi-fake.txt"));
        assertFalse(malwareResources.stream().anyMatch(r -> r.endsWith("/hagezi-tif-mini.txt")));
    }

    @Test
    public void testMalwareConfigUsesOnlyPublicSources() throws IOException {
        String content;
        try (InputStream in = ResourceInputStream.get("malware.properties")) {
            content = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        assertFalse(content.toLowerCase().contains("malwarepatrol"));
        assertFalse(content.toLowerCase().contains("urlhaus"));
        assertFalse(content.toLowerCase().contains("bpjm"));
        assertTrue(content.contains("provider.freeurls.openphish.url = https://openphish.com/feed.txt"));
        assertTrue(content.contains("provider.freeurls.openphish.prefix = Phishing: OpenPhish"));
        assertTrue(content.contains("provider.freeurls.threatintel.url = https://raw.githubusercontent.com/davidonzo/Threat-Intel/master/lists/latesturls.txt"));
        assertTrue(content.contains("provider.freeurls.threatintel.prefix = Malware: Threat-Intel"));
        assertTrue(content.contains("provider.phishtank.url = https://data.phishtank.com/data/online-valid.json.gz"));
    }
}
