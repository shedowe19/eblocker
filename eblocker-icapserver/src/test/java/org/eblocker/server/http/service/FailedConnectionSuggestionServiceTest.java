/*
 * Copyright 2021 eBlocker Open Source UG (haftungsbeschraenkt)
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
package org.eblocker.server.http.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.google.common.collect.Sets;
import org.eblocker.server.common.data.ssl.SslExactException;
import org.eblocker.server.http.model.CentralDomainRule;
import org.eblocker.server.http.model.CentralDomainRuleView;
import org.eblocker.server.http.ssl.SslActiveTest;
import org.eblocker.server.http.ssl.SslDomainSuggestion;
import org.eblocker.server.http.ssl.SslExistingRule;
import org.eblocker.server.http.ssl.SslModuleSuggestion;
import org.eblocker.server.common.TestClock;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.squid.FailedConnection;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.http.ssl.AppWhitelistModule;
import org.eblocker.server.http.ssl.Suggestions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static java.util.Arrays.asList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

public class FailedConnectionSuggestionServiceTest {

    private AppModuleService appModuleService;
    private DeviceService deviceService;
    private SquidWarningService squidWarningService;
    private FailedConnectionSuggestionService failedConnectionSuggestionService;
    private int autoSSLAppModuleId = 9997;
    private SslExceptionService sslExceptionService;
    private CentralDomainRuleService centralDomainRuleService;

    private TestClock clock;

    @BeforeEach
    public void setup() {
        appModuleService = Mockito.mock(AppModuleService.class);
        deviceService = Mockito.mock(DeviceService.class);
        squidWarningService = Mockito.mock(SquidWarningService.class);

        sslExceptionService = Mockito.mock(SslExceptionService.class);
        centralDomainRuleService = Mockito.mock(CentralDomainRuleService.class);
        Mockito.when(sslExceptionService.getEnabledExactExceptions()).thenReturn(List.of());
        Mockito.when(centralDomainRuleService.listRules()).thenReturn(List.of());
        Mockito.when(centralDomainRuleService.findLocalAllows(Mockito.anyString(), Mockito.any())).thenReturn(List.of());
        failedConnectionSuggestionService = new FailedConnectionSuggestionService(squidWarningService, appModuleService, deviceService);
        failedConnectionSuggestionService.setSslExceptionService(sslExceptionService);
        failedConnectionSuggestionService.setCentralDomainRuleService(centralDomainRuleService);

        clock = new TestClock(ZonedDateTime.of(2018, 1, 15, 16, 40, 0, 0, ZoneId.systemDefault()));
    }

    @Test
    public void testSuggestions() {
        when(deviceService.getDeviceById("device:000000000000")).thenReturn(createDevice("device:000000000000", false, false, true));
        when(deviceService.getDeviceById("device:000000000001")).thenReturn(createDevice("device:000000000001", false, true, true));
        when(deviceService.getDeviceById("device:000000000002")).thenReturn(createDevice("device:000000000002", true, false, true));
        when(deviceService.getDeviceById("device:000000000003")).thenReturn(createDevice("device:000000000003", true, true, true));
        when(deviceService.getDeviceById("device:000000000013")).thenReturn(createDevice("device:000000000013", true, true, true));

        when(squidWarningService.updatedFailedConnections()).thenReturn(new ArrayList<>(asList(
                new FailedConnection(asList("device:000000000000", "device:000000000001", "device:000000000002", "device:000000000003"), asList("test.com"), asList("error:0"),
                        ZonedDateTime.of(2018, 1, 14, 1, 0, 0, 0, ZoneId.systemDefault()).toInstant()),
                new FailedConnection(asList("device:000000000003"), asList("global0.com"), asList("error:0"), ZonedDateTime.of(2018, 1, 14, 1, 0, 0, 0, ZoneId.systemDefault()).toInstant()),
                new FailedConnection(asList("device:000000000003"), asList("global1.com"), asList("error:1"), ZonedDateTime.of(2018, 1, 14, 2, 0, 0, 0, ZoneId.systemDefault()).toInstant()),
                new FailedConnection(asList("device:000000000003"), asList("global2.com"), asList("error:2"), ZonedDateTime.of(2018, 1, 14, 3, 0, 0, 0, ZoneId.systemDefault()).toInstant()),
                new FailedConnection(asList("device:000000000003"), asList("global3.com"), asList("error:3"), ZonedDateTime.of(2018, 1, 14, 4, 0, 0, 0, ZoneId.systemDefault()).toInstant()),
                new FailedConnection(asList("device:000000000003"), asList("global4.com"), asList("error:4"), ZonedDateTime.of(2018, 1, 14, 5, 0, 0, 0, ZoneId.systemDefault()).toInstant()),
                new FailedConnection(asList("device:000000000013"), asList("api.global0.com"), asList("error:1"), ZonedDateTime.of(2018, 1, 14, 12, 0, 0, 0, ZoneId.systemDefault()).toInstant()),
                new FailedConnection(asList("device:000000000013"), asList("shared-cdn.com", "shared-cdn2.com"), asList("error:5"), ZonedDateTime.of(2018, 1, 12, 3, 0, 0, 0, ZoneId.systemDefault()).toInstant()),
                new FailedConnection(asList("device:000000000003"), asList("test.com"), asList("error:10"), ZonedDateTime.of(2018, 4, 13, 9, 5, 0, 0, ZoneId.systemDefault()).toInstant()),
                new FailedConnection(asList("device:000000000013"), asList("fancy-pants.com"), asList("error:11"), ZonedDateTime.of(2018, 4, 13, 10, 35, 0, 0, ZoneId.systemDefault()).toInstant()),
                new FailedConnection(asList("device:000000000013"), asList("fancy.com", "pants.com", "fancy-pants.com"), asList("error:10"), ZonedDateTime.of(2018, 4, 13, 9, 5, 0, 0, ZoneId.systemDefault()).toInstant()),
                new FailedConnection(asList("device:000000000003"), asList("pants.com"), asList("error:12"), ZonedDateTime.of(2018, 4, 13, 9, 5, 0, 0, ZoneId.systemDefault()).toInstant()))));

        // note: app modules use "name" as key instead of id :/
        AppWhitelistModule autoSsl = createAppModule(9997, "Auto-SSL-Test", false, false);
        when(appModuleService.getAll()).thenReturn(asList(
                createAppModule(0, "app0", false, false, "global0.com", "shared-cdn.com"),
                createAppModule(1, "app1", false, true, "global1.com"),
                createAppModule(2, "app2", true, false, "global2.com", "shared-cdn.com"),
                createAppModule(3, "app3", true, true, "global3.com"),
                createAppModule(4, "app4", false, false, "global4.com"),
                autoSsl));
        when(appModuleService.getAutoSslAppModule()).thenReturn(autoSsl);

        clock.setZonedDateTime(ZonedDateTime.of(2018, 1, 15, 0, 0, 0, 0, ZoneId.systemDefault()));
        Suggestions suggestions = failedConnectionSuggestionService.getFailedConnectionsByAppModules();

        assertEquals(4, suggestions.getDomains().size());
        assertNotNull(suggestions.getDomains().get("test.com"));
        assertEquals(asList("test.com"), suggestions.getDomains().get("test.com").getDomains());
        assertEquals(asList("device:000000000003"), suggestions.getDomains().get("test.com").getDeviceIds());
        assertEquals(Sets.newHashSet("error:0", "error:10"), new HashSet<>(suggestions.getDomains().get("test.com").getErrors()));
        assertEquals(ZonedDateTime.of(2018, 4, 13, 9, 5, 0, 0, ZoneId.systemDefault()).toInstant(), suggestions.getDomains().get("test.com").getLastOccurrence());

        assertEquals(asList("fancy.com"), suggestions.getDomains().get("fancy.com").getDomains());
        assertEquals(asList("device:000000000013"), suggestions.getDomains().get("fancy.com").getDeviceIds());
        assertEquals(asList("error:10"), suggestions.getDomains().get("fancy.com").getErrors());
        assertEquals(ZonedDateTime.of(2018, 4, 13, 9, 5, 0, 0, ZoneId.systemDefault()).toInstant(), suggestions.getDomains().get("fancy.com").getLastOccurrence());

        assertEquals(asList("pants.com"), suggestions.getDomains().get("pants.com").getDomains());
        assertEquals(Sets.newHashSet("device:000000000003", "device:000000000013"), new HashSet<>(suggestions.getDomains().get("pants.com").getDeviceIds()));
        assertEquals(Sets.newHashSet("error:10", "error:12"), new HashSet<>(suggestions.getDomains().get("pants.com").getErrors()));
        assertEquals(ZonedDateTime.of(2018, 4, 13, 9, 5, 0, 0, ZoneId.systemDefault()).toInstant(), suggestions.getDomains().get("pants.com").getLastOccurrence());

        assertEquals(asList("fancy-pants.com"), suggestions.getDomains().get("fancy-pants.com").getDomains());
        assertEquals(asList("device:000000000013"), suggestions.getDomains().get("fancy-pants.com").getDeviceIds());
        assertEquals(Sets.newHashSet("error:10", "error:11"), new HashSet<>(suggestions.getDomains().get("fancy-pants.com").getErrors()));
        assertEquals(ZonedDateTime.of(2018, 4, 13, 10, 35, 0, 0, ZoneId.systemDefault()).toInstant(), suggestions.getDomains().get("fancy-pants.com").getLastOccurrence());

        assertEquals(2, suggestions.getModules().size());
        assertNotNull(suggestions.getModules().get(0));
        assertEquals(Sets.newHashSet("api.global0.com", "global0.com", "shared-cdn.com", "shared-cdn2.com"), Sets.newHashSet(suggestions.getModules().get(0).getDomains()));
        assertEquals(Sets.newHashSet("device:000000000003", "device:000000000013"), Sets.newHashSet(suggestions.getModules().get(0).getDeviceIds()));
        assertEquals(Sets.newHashSet("error:0", "error:1", "error:5"), Sets.newHashSet(suggestions.getModules().get(0).getErrors()));
        assertEquals(ZonedDateTime.of(2018, 1, 14, 12, 0, 0, 0, ZoneId.systemDefault()).toInstant(), suggestions.getModules().get(0).getLastOccurrence());

        assertNotNull(suggestions.getModules().get(4));
        assertEquals(asList("global4.com"), suggestions.getModules().get(4).getDomains());
        assertEquals(asList("device:000000000003"), suggestions.getModules().get(4).getDeviceIds());
        assertEquals(asList("error:4"), suggestions.getModules().get(4).getErrors());
        assertEquals(ZonedDateTime.of(2018, 1, 14, 5, 0, 0, 0, ZoneId.systemDefault()).toInstant(), suggestions.getModules().get(4).getLastOccurrence());
    }

    @Test
    public void testSuggestionsWithSSLErrorCollectingApp() {
        when(deviceService.getDeviceById("device:000000000003")).thenReturn(createDevice("device:000000000003", true, true, true));

        List<FailedConnection> failedConnections = asList(
                new FailedConnection(asList("device:000000000003"), asList("global0.com"), asList("error:0"), ZonedDateTime.of(2018, 1, 14, 1, 0, 0, 0, ZoneId.systemDefault()).toInstant()),
                new FailedConnection(asList("device:000000000003"), asList("global4.com"), asList("error:4"), ZonedDateTime.of(2018, 1, 14, 5, 0, 0, 0, ZoneId.systemDefault()).toInstant()),
                new FailedConnection(asList("device:000000000003"), asList("test.com"), asList("error:10"), ZonedDateTime.of(2018, 4, 13, 9, 5, 0, 0, ZoneId.systemDefault()).toInstant()));
        when(squidWarningService.updatedFailedConnections()).thenReturn(new ArrayList<>(failedConnections));

        String[] allDomains = failedConnections.stream().map(FailedConnection::getDomains).flatMap(List::stream).toArray(String[]::new);

        // note: app modules use "name" as key instead of id :/
        AppWhitelistModule sslErrorCollectingApp = createAppModule(autoSSLAppModuleId, "SSL collector", false, false,
                allDomains);
        when(appModuleService.getAll()).thenReturn(asList(
                createAppModule(0, "app0", false, false, "global0.com", "shared-cdn.com"),
                createAppModule(4, "app4", false, false, "global4.com"),
                sslErrorCollectingApp));

        when(appModuleService.getAutoSslAppModule()).thenReturn(sslErrorCollectingApp);

        clock.setZonedDateTime(ZonedDateTime.of(2018, 1, 15, 0, 0, 0, 0, ZoneId.systemDefault()));
        Suggestions suggestions = failedConnectionSuggestionService.getFailedConnectionsByAppModules();

        assertEquals(1, suggestions.getDomains().size());
        assertNotNull(suggestions.getDomains().get("test.com"));
        assertEquals(asList("test.com"), suggestions.getDomains().get("test.com").getDomains());

        assertEquals(3, suggestions.getModules().size());
        assertNotNull(suggestions.getModules().get(0));
        assertEquals(Sets.newHashSet("global0.com"), Sets.newHashSet(suggestions.getModules().get(0).getDomains()));

        assertNotNull(suggestions.getModules().get(4));
        assertEquals(asList("global4.com"), suggestions.getModules().get(4).getDomains());

        assertNotNull(suggestions.getModules().get(autoSSLAppModuleId));
        assertEquals(asList(allDomains), suggestions.getModules().get(autoSSLAppModuleId).getDomains());
    }

    @Test
    public void testSuggestionMetadataOccurrencesRulesDismissalAndErrorMapping() throws Exception {
        Device laptop = createDevice("device:000000000001", true, true, true);
        laptop.setName("Laptop");
        Device phone = createDevice("device:000000000002", true, true, true);
        phone.setName("Phone");
        when(deviceService.getDeviceById("device:000000000001")).thenReturn(laptop);
        when(deviceService.getDeviceById("device:000000000002")).thenReturn(phone);

        Instant t1 = Instant.ofEpochSecond(1_700_000_000L);
        Instant t2 = Instant.ofEpochSecond(1_700_000_100L);
        Instant t3 = Instant.ofEpochSecond(1_700_000_200L);
        String certError = "crtvd:27:X509_V_ERR_CERT_UNTRUSTED";
        String resetError = "SQUID_TLS_ERR_ACCEPT+TLS_IO_ERR=5+errno=104:system call failure";
        when(squidWarningService.updatedFailedConnections()).thenReturn(new ArrayList<>(asList(
                new FailedConnection(List.of("device:000000000001"), List.of("api.example-app.com"),
                        List.of(certError), t2, List.of(t1, t2), 20, t1),
                new FailedConnection(List.of("device:000000000002"), List.of("api.example-app.com"),
                        List.of(resetError), t3, List.of(t3), 5, t3),
                new FailedConnection(List.of("device:000000000001"), List.of("203.0.113.5"),
                        List.of("other-error"), t2, List.of(t1), 2, t1),
                new FailedConnection(List.of("device:000000000001"), List.of("198.51.100.9"),
                        List.of(certError), t2, List.of(t1), 1, t1))));

        AppWhitelistModule autoSsl = createAppModule(9997, "Auto-SSL-Test", false, false);
        AppWhitelistModule ipApp = new AppWhitelistModule(12, "IP App", null, List.of(), List.of(),
                List.of("203.0.113.5"), null, null, true, null, null, null, null, false);
        AppWhitelistModule trusted = new AppWhitelistModule(9998, "Trusted websites", null, List.of(), List.of(),
                List.of("198.51.100.9"), null, null, true, null, null, null, null, false);
        when(appModuleService.getAll()).thenReturn(asList(autoSsl, ipApp, trusted));
        when(appModuleService.getAutoSslAppModule()).thenReturn(autoSsl);
        when(appModuleService.getUserAppModuleId()).thenReturn(9998);

        SslExactException exact = new SslExactException();
        exact.setId("exact-1");
        exact.setHost("api.example-app.com");
        exact.setLabel("Exact App");
        exact.setEnabled(true);
        SslExactException exactIp = new SslExactException();
        exactIp.setId("exact-2");
        exactIp.setHost("203.0.113.5");
        exactIp.setEnabled(true);
        when(sslExceptionService.getEnabledExactExceptions()).thenReturn(List.of(exact, exactIp));

        CentralDomainRule centralRule = new CentralDomainRule(7, "api.example-app.com",
                CentralDomainRule.Action.ALLOW, false, CentralDomainRule.Scope.DEVICE,
                "device:000000000001", null, "2026-12-31T00:00:00Z");
        CentralDomainRuleView centralView = new CentralDomainRuleView(centralRule, List.of(), List.of(), false);
        when(centralDomainRuleService.listRules()).thenReturn(List.of(centralView));
        when(centralDomainRuleService.findLocalAllows(Mockito.eq("api.example-app.com"), Mockito.any()))
                .thenReturn(List.of(new CentralDomainRuleService.LocalAllowMatch("api.example-app.com", 3,
                        "Alice", 42, List.of("device:000000000001"))));

        SslActiveTest activeTest = new SslActiveTest();
        activeTest.setId("tmp-7");
        activeTest.setExpiresAt(t3.plusSeconds(600));
        activeTest.setDeviceIds(List.of("device:000000000001"));
        when(sslExceptionService.getActiveTestForHost("api.example-app.com")).thenReturn(activeTest);
        when(sslExceptionService.isDismissed("api.example-app.com", t3)).thenReturn(true);
        when(sslExceptionService.isDismissed("203.0.113.5", t2)).thenReturn(false);

        Suggestions suggestions = failedConnectionSuggestionService.getFailedConnectionsByAppModules();

        SslDomainSuggestion domain = (SslDomainSuggestion) suggestions.getDomains().get("api.example-app.com");
        assertNotNull(domain);
        assertEquals("HOST", domain.getKind());
        assertEquals("api.example-app.com", domain.getDomain());
        assertEquals(7, domain.getWindowDays());
        assertEquals(25, domain.getTotalCount());
        assertEquals(25, domain.getOccurrenceCount());
        assertEquals(List.of(t1, t2, t3), domain.getOccurrences());
        assertEquals(t1, domain.getFirstOccurrence());
        assertEquals(t3, domain.getLastOccurrence());
        assertEquals(List.of("device:000000000001", "device:000000000002"), domain.getDeviceIds());
        assertEquals(2, domain.getDevices().size());
        assertEquals("Laptop", domain.getDevices().get(0).getName());
        assertTrue(domain.getDevices().get(0).isSslEnabled());
        assertEquals(List.of("CERT_ERROR", "TLS_RESET"), domain.getErrorCategories());
        assertEquals(Sets.newHashSet(certError, resetError), new java.util.HashSet<>(domain.getRawErrors()));
        assertEquals(activeTest.getId(), domain.getActiveTest().getId());
        assertTrue(domain.isDismissed());
        Set<String> ruleTypes = new java.util.HashSet<>();
        for (SslExistingRule rule : domain.getExistingRules()) {
            ruleTypes.add(rule.getType());
        }
        assertTrue(ruleTypes.containsAll(List.of(SslExistingRule.HTTPS_EXACT,
                SslExistingRule.DNS_CENTRAL_ALLOW, SslExistingRule.DNS_LOCAL_ALLOW)), ruleTypes.toString());

        SslDomainSuggestion ip = (SslDomainSuggestion) suggestions.getDomains().get("203.0.113.5");
        assertNotNull(ip);
        assertEquals("IP", ip.getKind());
        Set<String> ipRuleTypes = new java.util.HashSet<>();
        for (SslExistingRule rule : ip.getExistingRules()) {
            ipRuleTypes.add(rule.getType());
        }
        assertTrue(ipRuleTypes.contains(SslExistingRule.HTTPS_APP), ipRuleTypes.toString());
        assertTrue(ipRuleTypes.contains(SslExistingRule.HTTPS_EXACT), ipRuleTypes.toString());
        SslDomainSuggestion trustedDomain = (SslDomainSuggestion) suggestions.getDomains().get("198.51.100.9");
        assertTrue(trustedDomain.getExistingRules().stream()
                .anyMatch(r -> SslExistingRule.HTTPS_TRUSTED_WEBSITE.equals(r.getType())));

        // JSON shape keeps legacy fields and exposes mapped errors + rawErrors + metadata.
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.enable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        JsonNode json = mapper.readTree(mapper.writeValueAsString(domain));
        assertEquals("api.example-app.com", json.get("domain").asText());
        assertEquals("HOST", json.get("kind").asText());
        assertEquals("CERT_ERROR", json.get("errors").get(0).asText());
        assertEquals("TLS_RESET", json.get("errors").get(1).asText());
        Set<String> rawJsonErrors = new java.util.HashSet<>();
        json.get("rawErrors").forEach(node -> rawJsonErrors.add(node.asText()));
        assertEquals(Set.of(certError, resetError), rawJsonErrors);
        assertEquals(25, json.get("totalCount").asInt());
        assertEquals(25, json.get("occurrenceCount").asInt());
        assertEquals(7, json.get("windowDays").asInt());
        assertTrue(json.get("occurrences").isArray());
        assertTrue(json.get("deviceIds").isArray());
        assertTrue(json.get("devices").get(0).has("sslEnabled"));
        assertEquals("tmp-7", json.get("activeTest").get("id").asText());
        assertTrue(json.get("dismissed").asBoolean());
        assertTrue(json.get("existingRules").isArray());
    }

    @Test
    public void testModuleSuggestionMetadataAndJsonShape() throws Exception {
        Device laptop = createDevice("device:000000000001", true, true, true);
        laptop.setName("Laptop");
        when(deviceService.getDeviceById("device:000000000001")).thenReturn(laptop);
        Instant t1 = Instant.ofEpochSecond(1_700_000_000L);
        Instant t2 = Instant.ofEpochSecond(1_700_000_100L);
        when(squidWarningService.updatedFailedConnections()).thenReturn(new ArrayList<>(List.of(
                new FailedConnection(List.of("device:000000000001"), List.of("module.example.com"),
                        List.of("SQUID_TLS_ERR_ACCEPT+TLS_IO_ERR=5:system call failure"), t2,
                        List.of(t1, t2), 9, t1))));
        AppWhitelistModule autoSsl = createAppModule(9997, "Auto-SSL-Test", false, false);
        AppWhitelistModule app = createAppModule(12, "Module App", false, false, "module.example.com");
        when(appModuleService.getAll()).thenReturn(asList(autoSsl, app));
        when(appModuleService.getAutoSslAppModule()).thenReturn(autoSsl);
        when(sslExceptionService.isDismissed("module:12", t2)).thenReturn(true);

        Suggestions suggestions = failedConnectionSuggestionService.getFailedConnectionsByAppModules();
        SslModuleSuggestion module = (SslModuleSuggestion) suggestions.getModules().get(12);
        assertNotNull(module);
        assertEquals(12, module.getId());
        assertEquals("Module App", module.getName());
        assertFalse(module.isEnabled());
        assertEquals(9, module.getTotalCount());
        assertEquals(9, module.getOccurrenceCount());
        assertEquals(List.of(t1, t2), module.getOccurrences());
        assertEquals(t1, module.getFirstOccurrence());
        assertEquals(t2, module.getLastOccurrence());
        assertEquals(1, module.getDevices().size());
        assertEquals(List.of("TLS_RESET"), module.getErrorCategories());
        assertEquals(List.of("SQUID_TLS_ERR_ACCEPT+TLS_IO_ERR=5:system call failure"),
                module.getRawErrors());
        assertTrue(module.isDismissed());

        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.enable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        JsonNode json = mapper.readTree(mapper.writeValueAsString(module));
        assertEquals(12, json.get("id").asInt());
        assertEquals("Module App", json.get("name").asText());
        assertEquals("TLS_RESET", json.get("errors").get(0).asText());
        assertEquals(9, json.get("occurrenceCount").asInt());
        assertEquals(9, json.get("totalCount").asInt());
        assertTrue(json.get("existingRules").isArray());
        assertTrue(json.get("domains").isArray());
        assertTrue(json.get("devices").isArray());
    }

    @Test
    public void testFailedConnectionJsonDefaultsAndOccurrenceCap() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.enable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        FailedConnection legacy = mapper.readValue("{\"deviceIds\":[\"d1\"],\"domains\":[\"example.com\"],"
                + "\"errors\":[\"err\"],\"lastOccurrence\":1700000100,"
                + "\"occurrences\":[1700000000,1700000100]}", FailedConnection.class);
        assertEquals(2, legacy.getTotalCount());
        assertEquals(Instant.ofEpochSecond(1_700_000_100L), legacy.getFirstOccurrence());
        assertEquals(Instant.ofEpochSecond(1_700_000_100L), legacy.getLastOccurrence());
        assertNotNull(legacy.getOccurrences());

        List<Instant> many = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            many.add(Instant.ofEpochSecond(1_700_000_000L + i));
        }
        java.util.Collections.reverse(many);
        FailedConnection capped = new FailedConnection(List.of("d1"), List.of("example.com"),
                List.of("err"), Instant.ofEpochSecond(1_700_000_039L), many, 40,
                Instant.ofEpochSecond(1_700_000_000L));
        assertEquals(32, capped.getOccurrences().size());
        assertEquals(Instant.ofEpochSecond(1_700_000_008L), capped.getOccurrences().get(0));
        assertEquals(Instant.ofEpochSecond(1_700_000_039L), capped.getOccurrences().get(31));
        assertEquals(40, capped.getTotalCount());
        assertEquals(Instant.ofEpochSecond(1_700_000_000L), capped.getFirstOccurrence());
    }

    private AppWhitelistModule createAppModule(int id, String name, boolean enabled, boolean hidden, String... domains) {
        return new AppWhitelistModule(id, name, null, asList(domains), null, null, null, null, enabled, null, null, null, null, hidden);
    }

    private Device createDevice(String id, boolean enabled, boolean sslEnabled, boolean sslRecordErrorsEnabled) {
        Device device = new Device();
        device.setId(id);
        device.setEnabled(enabled);
        device.setSslEnabled(sslEnabled);
        device.setSslRecordErrorsEnabled(sslRecordErrorsEnabled);
        return device;
    }
}
