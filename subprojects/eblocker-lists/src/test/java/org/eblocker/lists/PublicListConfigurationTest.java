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
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PublicListConfigurationTest {

    @Test
    public void testParentalControlConfigHasOnlyPublicProviders() throws IOException {
        ObjectMapper objectMapper = new ObjectMapper();
        JsonNode config;
        try (InputStream in = ResourceInputStream.get("parentalcontrol-filter-config.json")) {
            config = objectMapper.readTree(in);
        }

        assertEquals(14, config.size());
        Set<Integer> ids = new HashSet<>();
        Set<String> providers = new HashSet<>();
        Set<String> urls = new HashSet<>();
        for (JsonNode filter : config) {
            ids.add(filter.get("id").asInt());
            JsonNode providerList = filter.path("providerParameters").path("providers");
            for (JsonNode provider : providerList) {
                providers.add(provider.get("provider").asText());
                String url = provider.path("sourceParameters").path("url").asText("");
                if (!url.isEmpty()) {
                    urls.add(url);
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
        assertTrue(urls.stream().anyMatch(u -> u.endsWith("/wildcard/gambling.mini-onlydomains.txt")));
        assertTrue(urls.stream().anyMatch(u -> u.endsWith("/wildcard/nsfw-onlydomains.txt")));
        assertTrue(urls.stream().anyMatch(u -> u.endsWith("/wildcard/popupads-onlydomains.txt")));
        assertTrue(urls.stream().anyMatch(u -> u.endsWith("/wildcard/anti.piracy-onlydomains.txt")));
        assertTrue(urls.stream().anyMatch(u -> u.endsWith("/wildcard/tif.mini-onlydomains.txt")));
        assertTrue(urls.contains("https://phishing.army/download/phishing_army_blocklist_extended.txt"));
        assertTrue(urls.contains("https://raw.githubusercontent.com/blocklistproject/Lists/main/phishing.txt"));
        assertTrue(urls.contains("https://raw.githubusercontent.com/Spam404/lists/master/main-blacklist.txt"));
        assertTrue(urls.contains("https://raw.githubusercontent.com/blocklistproject/Lists/main/scam.txt"));
    }

    @Test
    public void testPatternListConfigIncludesPublicLists() throws IOException {
        Properties properties = new Properties();
        try (InputStream in = java.nio.file.Files.newInputStream(java.nio.file.Paths.get("src/main/resources/lists.properties"))) {
            properties.load(in);
        }
        List<String> lists = Arrays.asList(properties.getProperty("list.all").split("\\s+"));
        assertTrue(lists.containsAll(Arrays.asList(
                "adguard-base", "adguard-german", "adguard-annoyances",
                "ubofilters-badware", "ubofilters-privacy", "peterlowe")));
        for (String list : Arrays.asList(
                "adguard-base", "adguard-german", "adguard-annoyances",
                "ubofilters-badware", "ubofilters-privacy", "peterlowe")) {
            assertTrue(properties.getProperty("list." + list + ".url").startsWith("https://"));
            assertTrue(properties.getProperty("list." + list + ".filename").endsWith(".txt_src"));
            assertEquals("false", properties.getProperty("list." + list + ".has_checksum"));
        }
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
